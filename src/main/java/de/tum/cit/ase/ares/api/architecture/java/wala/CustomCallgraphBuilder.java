package de.tum.cit.ase.ares.api.architecture.java.wala;

import java.io.File;
import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.ibm.wala.classLoader.CallSiteReference;
import com.ibm.wala.classLoader.IClass;
import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.classLoader.Language;
import com.ibm.wala.classLoader.NewSiteReference;
import com.ibm.wala.core.java11.Java9AnalysisScopeReader;
import com.ibm.wala.ipa.callgraph.AnalysisCacheImpl;
import com.ibm.wala.ipa.callgraph.AnalysisOptions;
import com.ibm.wala.ipa.callgraph.AnalysisScope;
import com.ibm.wala.ipa.callgraph.CGNode;
import com.ibm.wala.ipa.callgraph.CallGraph;
import com.ibm.wala.ipa.callgraph.CallGraphBuilder;
import com.ibm.wala.ipa.callgraph.ClassTargetSelector;
import com.ibm.wala.ipa.callgraph.MethodTargetSelector;
import com.ibm.wala.ipa.callgraph.impl.DefaultEntrypoint;
import com.ibm.wala.ipa.callgraph.impl.Util;
import com.ibm.wala.ipa.cha.ClassHierarchy;
import com.ibm.wala.ipa.cha.ClassHierarchyException;
import com.ibm.wala.ipa.cha.ClassHierarchyFactory;
import com.ibm.wala.ipa.summaries.MethodSummary;
import com.ibm.wala.ipa.summaries.SummarizedMethod;
import com.ibm.wala.types.ClassLoaderReference;
import com.ibm.wala.types.MethodReference;
import com.ibm.wala.types.TypeReference;
import com.tngtech.archunit.ArchConfiguration;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.Source;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.architecture.java.ForbiddenMethodMatcher;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.util.FileTools;
import de.tum.cit.ase.ares.api.util.LruCache;

/**
 * Utility to build a call graph for Java binaries using WALA framework.
 * <p>
 * Every builder owns one isolated WALA analysis session. WALA class hierarchies
 * are mutable while a call graph is built, so scopes, hierarchies, analysis
 * caches, entry points, and graphs must never be shared between policy
 * executions in the same JVM. A second request for the same analysed classpath
 * may reuse the graph inside this builder only.
 *
 * @since 2.0.0
 * @author Sarp Sahinalp
 * @version 2.0.0
 */
public class CustomCallgraphBuilder {

	/**
	 * Canonical code-source locations of the concrete framework artefacts that Ares
	 * always ships. Trust is an origin decision: filenames and directory fragments
	 * are entirely student-controlled and must never remove an entry from WALA's
	 * scope.
	 * <p>
	 * Every entry here comes from a compile-scope dependency, so the class literals
	 * are guaranteed to resolve in any consumer and keep their compile-time
	 * checking. Optional frameworks must never be added to this list; see
	 * {@link #OPTIONAL_FRAMEWORK_CANDIDATE_CODE_SOURCES}.
	 */
	private static final Set<Path> REQUIRED_TRUSTED_FRAMEWORK_CODE_SOURCES = trustedFrameworkCodeSources(
			CustomCallgraphBuilder.class, CallGraph.class, JavaClasses.class, org.apiguardian.api.API.class,
			org.aspectj.lang.JoinPoint.class, org.assertj.core.api.Assertions.class, org.hamcrest.Matcher.class,
			org.junit.Test.class, org.junit.jupiter.api.Test.class, org.junit.jupiter.params.ParameterizedTest.class,
			org.junit.jupiter.engine.JupiterTestEngine.class, org.junit.platform.commons.JUnitException.class,
			org.junit.platform.engine.TestDescriptor.class, org.junit.platform.launcher.Launcher.class,
			org.junit.platform.testkit.engine.EngineTestKit.class, org.mockito.Mockito.class,
			org.opentest4j.AssertionFailedError.class, net.bytebuddy.ByteBuddy.class,
			net.bytebuddy.agent.ByteBuddyAgent.class);

	/**
	 * Fully qualified names of the optional framework classes whose origins may be
	 * trusted when they are present.
	 * <p>
	 * No framework is optional today, so this list is empty. A framework added here
	 * is resolved by name, never through a class literal, because a missing class
	 * would raise a {@link NoClassDefFoundError} while the argument array is built
	 * and escape the defensive handling in
	 * {@link #trustedFrameworkCodeSources(Class...)}.
	 */
	private static final List<String> OPTIONAL_FRAMEWORK_CLASS_NAMES = List.of();

	/**
	 * Candidate code-source locations of the optional frameworks. These are
	 * candidates, not trusted origins: they become effective only after
	 * {@link #effectiveTrustedFrameworkCodeSources(String)} has proven that none of
	 * them lies inside the supervised project, and only ever as a complete set.
	 */
	private static final Set<Path> OPTIONAL_FRAMEWORK_CANDIDATE_CODE_SOURCES = optionalFrameworkCandidateCodeSources();

	/**
	 * The largest number of imported dependency class files kept. All 62 policies
	 * of the SCORE Reproducibility Package reach 42 in one JVM; 1024 leaves room
	 * for large exercises, and an evicted class is only imported again.
	 */
	private static final int MAX_IMPORTED_CLASS_FILES = 1024;

	/**
	 * Dependency class files already imported in this JVM, keyed by the class name,
	 * the file's address and the SHA-256 of its bytes. A class file replaced behind
	 * the same address therefore gets a new key and is imported afresh. Both
	 * callers import with a plain {@link ClassFileImporter}, so the key needs no
	 * importer options.
	 */
	private static final Map<String, JavaClass> IMPORTED_CLASS_FILES = LruCache
			.synchronizedCache(MAX_IMPORTED_CLASS_FILES);

	/**
	 * Trusted framework origins effective for this analysis session, derived from
	 * the unfiltered classpath handed to the constructor.
	 */
	private final Set<Path> trustedFrameworkCodeSources;

	/**
	 * The filtered classpath this builder's scope, hierarchy and trust boundary
	 * were derived from. A builder cannot analyse anything else.
	 */
	private final String constructionClassPath;

	private final ClassFileImporter classFileImporter;
	private final AnalysisScope scope;
	private final ClassHierarchy classHierarchy;
	private CallGraph callGraph;

	/**
	 * The start of the WALA class name every entry point of {@link #callGraph} has,
	 * such as {@code Lde/tum/exercise/}, or {@code null} when the entry points were
	 * not narrowed. The cached graph is handed out again only for the same start.
	 */
	private String callGraphEntryPrefix;

	/**
	 * Creates a call-graph builder for an application classpath. A class whose
	 * superclass the analysis leaves out, such as {@code java.util.ArrayList}, is
	 * kept and placed directly below {@code Object}. Dropping it would hide what
	 * its methods call.
	 *
	 * @param classPath the classpath to analyse
	 */
	public CustomCallgraphBuilder(String classPath) {
		this.classFileImporter = new ClassFileImporter();
		this.trustedFrameworkCodeSources = effectiveTrustedFrameworkCodeSources(classPath);
		String filteredClassPath = filterClassPath(classPath, trustedFrameworkCodeSources);
		this.constructionClassPath = filteredClassPath;
		String expandedClassPath = expandClassPathWithReachableDependencies(filteredClassPath,
				trustedFrameworkCodeSources);
		try {
			this.scope = Java9AnalysisScopeReader.instance.makeJavaBinaryAnalysisScope(expandedClassPath,
					FileTools.readFile(FileTools.resolveFileOnSourceDirectory("templates", "architecture", "java",
							"exclusions.txt")));
			this.classHierarchy = ClassHierarchyFactory.makeWithRoot(scope);
		} catch (ClassHierarchyException | IOException e) {
			throw new SecurityException(Messages.localized("security.architecture.class.hierarchy.error"), e);
		}
	}

	/**
	 * Adds the bytecode locations of application classes referenced by the narrowly
	 * supervised package. Entry points remain restricted to that original package,
	 * but WALA can follow calls into helpers and third-party classes outside it.
	 * <p>
	 * Each referenced class adds the whole classpath root it was found in, such as
	 * {@code build/classes/java/main}, so its supertypes and helpers resolve too.
	 */
	private static String expandClassPathWithReachableDependencies(String classPath, Set<Path> trustedCodeSources) {
		LinkedHashSet<String> entries = Arrays.stream(classPath.split(File.pathSeparator))
				.filter(entry -> !entry.isBlank()).collect(Collectors.toCollection(LinkedHashSet::new));
		Set<Path> projectClassRoots = discoverProjectClassRoots(entries);
		Deque<JavaClass> pending = new ArrayDeque<>();
		ClassFileImporter importer = new ClassFileImporter();

		for (String entry : entries) {
			File entryFile = new File(entry);
			if (!entryFile.isDirectory()) {
				continue;
			}
			try {
				pending.addAll(importer.importPath(entryFile.toPath()));
			} catch (RuntimeException exception) {
				throw new SecurityException(
						Messages.localized("security.architecture.wala.classpath.import.failed", entry), exception);
			}
		}

		addReachableDependencies(entries, pending, importer, projectClassRoots, trustedCodeSources);
		return String.join(File.pathSeparator, entries);
	}

	/**
	 * Hashes every non-platform, non-framework bytecode location reachable from the
	 * imported application classes. This is the same dependency expansion used for
	 * the WALA scope and therefore invalidates cached verdicts when a reachable JAR
	 * or class directory is replaced at the same path.
	 * <p>
	 * The project class roots are rediscovered from the analysed classes' own
	 * source locations, the same roots the call graph uses, so a sibling-module
	 * class that the graph reaches is located and hashed here too. Only required
	 * framework origins are excluded. Excluding less is always safe for a cache
	 * key; excluding too much is not.
	 */
	static String dependencyFingerprint(JavaClasses applicationClasses) {
		LinkedHashSet<String> entries = new LinkedHashSet<>();
		Deque<JavaClass> pending = new ArrayDeque<>(applicationClasses);
		addReachableDependencies(entries, pending, new ClassFileImporter(),
				projectClassRootsOfClasses(applicationClasses), REQUIRED_TRUSTED_FRAMEWORK_CODE_SOURCES);
		return fingerprintAnalysisEntries(entries);
	}

	/**
	 * The project class output roots rediscovered from the analysed classes' own
	 * file locations. Each class file path maps to the same roots the call graph
	 * derives from the classpath, so the fingerprint locates and hashes the
	 * sibling-module classes the graph reaches. A class without a readable file
	 * origin adds no root.
	 *
	 * @param applicationClasses the analysed classes
	 * @return the discovered project class roots, empty if none can be derived
	 */
	private static Set<Path> projectClassRootsOfClasses(JavaClasses applicationClasses) {
		LinkedHashSet<String> classFiles = applicationClasses.stream().map(JavaClass::getSource)
				.flatMap(Optional::stream).map(Source::getUri).filter(uri -> "file".equals(uri.getScheme()))
				.map(uri -> Path.of(uri).toString()).collect(Collectors.toCollection(LinkedHashSet::new));
		return classFiles.isEmpty() ? Set.of() : discoverProjectClassRoots(classFiles);
	}

	/**
	 * Adds the class path entry of every dependency the project's classes reach,
	 * skipping JDK classes, trusted framework code, and dependencies that cannot be
	 * located, since a class on no class path can be neither loaded nor run.
	 *
	 * @param entries            the entries found so far, extended in place
	 * @param pending            the classes still to follow
	 * @param importer           the class importer
	 * @param projectClassRoots  the project's class output folders
	 * @param trustedCodeSources framework locations left out
	 * @throws SecurityException if a dependency cannot be read or sits at an
	 *                           unsupported location
	 */
	private static void addReachableDependencies(LinkedHashSet<String> entries, Deque<JavaClass> pending,
			ClassFileImporter importer, Set<Path> projectClassRoots, Set<Path> trustedCodeSources) {
		Set<String> visitedClasses = new HashSet<>();
		Set<String> failedLookups = new HashSet<>();
		Map<String, JavaClasses> importedJars = new HashMap<>();
		while (!pending.isEmpty()) {
			JavaClass source = pending.removeFirst();
			if (!visitedClasses.add(source.getName())) {
				continue;
			}
			for (Dependency dependency : source.getDirectDependenciesFromSelf()) {
				String targetName = normaliseDependencyClassName(dependency.getTargetClass().getName());
				if (targetName == null) {
					continue;
				}
				if (visitedClasses.contains(targetName)) {
					continue;
				}
				if (failedLookups.contains(targetName)) {
					continue;
				}
				URL location = locateClass(targetName, projectClassRoots);
				if (location == null) {
					failedLookups.add(targetName);
					continue;
				}
				if ("jrt".equals(location.getProtocol())) { //$NON-NLS-1$
					// Platform ownership is established by the module-image origin, not by a
					// package prefix. Third-party file:/jar: classes may legally use javax.* or
					// com.sun.* and must remain visible to the analysis.
					visitedClasses.add(targetName);
					continue;
				}
				if (!("file".equals(location.getProtocol()) || "jar".equals(location.getProtocol()))) {
					throw new SecurityException(Messages.localized(
							"security.architecture.wala.dependency.location.unsupported", targetName, location));
				}
				Optional<String> classpathEntry = classpathEntryFor(location, targetName);
				if (classpathEntry.isEmpty()) {
					throw new SecurityException(Messages
							.localized("security.architecture.wala.dependency.classpath.entry.missing", targetName));
				}
				if (isTrustedFrameworkLocation(location, classpathEntry.get(), trustedCodeSources)) {
					visitedClasses.add(targetName);
					continue;
				}
				entries.add(classpathEntry.get());
				try {
					JavaClass resolved;
					if ("jar".equals(location.getProtocol())) {
						JavaClasses jarClasses = importedJars.computeIfAbsent(classpathEntry.get(),
								ignored -> importJar(importer, classpathEntry.get()));
						resolved = jarClasses.get(targetName);
					} else {
						resolved = importClassFile(importer, location, targetName);
					}
					pending.addLast(resolved);
				} catch (RuntimeException exception) {
					throw new SecurityException(
							Messages.localized("security.architecture.wala.dependency.resolve.failed", targetName),
							exception);
				}
			}
		}
	}

	/**
	 * Imports one dependency class file, reusing an earlier import of the same
	 * bytes. The file is read once and a new import is made from a private copy of
	 * exactly those bytes. Nothing is kept if ArchUnit's configuration lets it read
	 * further class files, checked before and after the import.
	 *
	 * @param importer   the class importer
	 * @param location   the class file's address, a {@code file:} URL
	 * @param targetName the binary class name
	 * @return the imported class
	 */
	private static JavaClass importClassFile(ClassFileImporter importer, URL location, String targetName) {
		if (importReadsFurtherClassFiles()) {
			return importer.importUrl(location).get(targetName);
		}
		byte[] classFile = readClassFile(location);
		String key = targetName + "\0" + location + "\0" + sha256Hex(classFile); //$NON-NLS-1$ //$NON-NLS-2$
		JavaClass known = IMPORTED_CLASS_FILES.get(key);
		if (known != null) {
			return known;
		}
		JavaClass imported = importCopy(importer, classFile, targetName);
		if (!importReadsFurtherClassFiles()) {
			IMPORTED_CLASS_FILES.putIfAbsent(key, imported);
		}
		return imported;
	}

	/**
	 * Imports a class from given class file bytes through a private copy, which is
	 * deleted again afterwards. The copy is read back after the import, so an
	 * import of anything but these bytes is refused rather than kept.
	 *
	 * @param importer   the class importer
	 * @param classFile  the class file bytes
	 * @param targetName the binary class name
	 * @return the imported class
	 * @throws java.io.UncheckedIOException if the copy cannot be written or read
	 * @throws IllegalStateException        if the copy changed during the import
	 */
	private static JavaClass importCopy(ClassFileImporter importer, byte[] classFile, String targetName) {
		try {
			Path folder = Files.createTempDirectory("ares-class-import"); //$NON-NLS-1$
			Path copy = folder.resolve(targetName.substring(targetName.lastIndexOf('.') + 1) + ".class"); //$NON-NLS-1$
			try {
				Files.write(copy, classFile);
				JavaClass imported = importer.importUrl(copy.toUri().toURL()).get(targetName);
				if (!Arrays.equals(classFile, Files.readAllBytes(copy))) {
					throw new IllegalStateException("The private copy of " + targetName + " changed during its import"); //$NON-NLS-1$ //$NON-NLS-2$
				}
				return imported;
			} finally {
				Files.deleteIfExists(copy);
				Files.deleteIfExists(folder);
			}
		} catch (IOException unwritableCopy) {
			throw new java.io.UncheckedIOException(unwritableCopy);
		}
	}

	/**
	 * Tells whether ArchUnit, as configured, reads further class files to complete
	 * an import, from the class path or through a class resolver. An import then
	 * depends on more than the bytes of its own file, for example on the default
	 * values of an annotation type, so it is not kept.
	 *
	 * @return whether an import reads further class files
	 */
	private static boolean importReadsFurtherClassFiles() {
		ArchConfiguration configuration = ArchConfiguration.get();
		return configuration.resolveMissingDependenciesFromClassPath() || configuration.getClassResolver().isPresent();
	}

	/**
	 * Reads the bytes of a class file.
	 *
	 * @param location the class file's address, a {@code file:} URL
	 * @return its bytes
	 * @throws java.io.UncheckedIOException if the file cannot be read
	 * @throws IllegalArgumentException     if the address is no valid URI
	 */
	private static byte[] readClassFile(URL location) {
		try {
			return Files.readAllBytes(Path.of(location.toURI()));
		} catch (IOException unreadableClassFile) {
			throw new java.io.UncheckedIOException(unreadableClassFile);
		} catch (java.net.URISyntaxException malformedAddress) {
			throw new IllegalArgumentException(malformedAddress);
		}
	}

	/**
	 * Finds where a class is loaded from: first the running class path, then the
	 * project's class output folders.
	 *
	 * @param targetName        the binary class name
	 * @param projectClassRoots the project's class output folders
	 * @return the class file's location, or {@code null} if none holds it
	 * @throws SecurityException if a found class file has no usable URL
	 */
	private static URL locateClass(String targetName, Set<Path> projectClassRoots) {
		URL runtimeLocation = CustomCallgraphBuilder.class.getResource(convertTypeNameToClassName(targetName));
		if (runtimeLocation != null) {
			return runtimeLocation;
		}
		Path relativeClass = Path.of(targetName.replace('.', File.separatorChar) + ".class"); //$NON-NLS-1$
		for (Path classRoot : projectClassRoots) {
			Path candidate = classRoot.resolve(relativeClass);
			if (Files.isRegularFile(candidate)) {
				try {
					return candidate.toUri().toURL();
				} catch (IOException malformedUrl) {
					throw new SecurityException(
							Messages.localized("security.architecture.wala.project.class.address.failed", targetName),
							malformedUrl);
				}
			}
		}
		return null;
	}

	/**
	 * Discovers conventional Maven and Gradle class-output roots in the current
	 * reactor/project. Roots are resolution candidates only: they enter WALA's
	 * scope when a class is actually reachable from the supervised package. Each
	 * project is searched once, however many entries lie in it.
	 *
	 * @param classpathEntries the class path entries or class files to start from
	 * @return the class output folders
	 * @throws SecurityException if a project folder cannot be read
	 */
	private static Set<Path> discoverProjectClassRoots(Set<String> classpathEntries) {
		LinkedHashSet<Path> roots = new LinkedHashSet<>();
		Set<Path> searchedProjects = new HashSet<>();
		for (String entry : classpathEntries) {
			Path supplied = Path.of(entry).toAbsolutePath().normalize();
			Path outputRoot = outputRootOf(supplied);
			if (outputRoot == null) {
				continue;
			}
			roots.add(outputRoot);
			Path projectRoot = containingProjectRoot(outputRoot);
			if (!searchedProjects.add(projectRoot)) {
				continue;
			}
			try (Stream<Path> candidates = Files.walk(projectRoot, 8)) {
				candidates.filter(Files::isDirectory).filter(CustomCallgraphBuilder::isConventionalClassRoot)
						.map(Path::toAbsolutePath).map(Path::normalize).forEach(roots::add);
			} catch (IOException unreadableProject) {
				throw new SecurityException(
						Messages.localized("security.architecture.wala.class.roots.discovery.failed", projectRoot),
						unreadableProject);
			}
		}
		return Set.copyOf(roots);
	}

	/**
	 * Finds the outermost project around a class output folder. Without a project
	 * file above it, as in a Gradle build that has only a build.gradle, the project
	 * is the module itself, so the search never covers the whole file system.
	 *
	 * @param outputRoot the class output folder
	 * @return the project's folder
	 */
	private static Path containingProjectRoot(Path outputRoot) {
		Path candidate = outputRoot;
		while (candidate != null && !isProjectDirectory(candidate)) {
			candidate = candidate.getParent();
		}
		if (candidate == null) {
			return moduleFolderOf(outputRoot);
		}
		while (candidate.getParent() != null && isProjectDirectory(candidate.getParent())) {
			candidate = candidate.getParent();
		}
		return candidate;
	}

	/**
	 * Returns the module a class output folder belongs to: two folders above
	 * Maven's target/classes, four above Gradle's build/classes/java/main.
	 *
	 * @param outputRoot the class output folder, as {@link #outputRootOf} finds it
	 * @return the module's folder
	 */
	private static Path moduleFolderOf(Path outputRoot) {
		Path mavenModule = outputRoot.resolve("../..").normalize();
		return outputRoot.getParent().endsWith("target") ? mavenModule : mavenModule.resolve("../..").normalize();
	}

	private static boolean isProjectDirectory(Path path) {
		return Files.isRegularFile(path.resolve("pom.xml")) || Files.isRegularFile(path.resolve("settings.gradle"))
				|| Files.isRegularFile(path.resolve("settings.gradle.kts"));
	}

	private static Path outputRootOf(Path path) {
		String normalized = path.toString().replace(File.separatorChar, '/');
		int bestIndex = Integer.MAX_VALUE;
		String bestMarker = null;
		for (String marker : List.of("/target/test-classes", "/target/classes", "/build/classes/java/main",
				"/build/classes/java/test")) {
			int index = firstBoundedIndex(normalized, marker);
			if (index >= 0 && (index < bestIndex || (index == bestIndex && marker.length() > bestMarker.length()))) {
				bestIndex = index;
				bestMarker = marker;
			}
		}
		return bestMarker == null ? null : Path.of(normalized.substring(0, bestIndex + bestMarker.length()));
	}

	private static int firstBoundedIndex(String text, String marker) {
		for (int from = 0; from <= text.length() - marker.length();) {
			int index = text.indexOf(marker, from);
			if (index < 0) {
				return -1;
			}
			int after = index + marker.length();
			if (after == text.length() || text.charAt(after) == '/') {
				return index;
			}
			from = index + 1;
		}
		return -1;
	}

	private static boolean isConventionalClassRoot(Path path) {
		String normalized = path.toString().replace(File.separatorChar, '/');
		return normalized.endsWith("/target/classes") || normalized.endsWith("/target/test-classes")
				|| normalized.endsWith("/build/classes/java/main") || normalized.endsWith("/build/classes/java/test");
	}

	private static String normaliseDependencyClassName(String className) {
		int componentStart = 0;
		while (componentStart < className.length() && className.charAt(componentStart) == '[') {
			componentStart++;
		}
		if (componentStart == 0) {
			return className;
		}
		if (componentStart >= className.length() || className.charAt(componentStart) != 'L'
				|| !className.endsWith(";")) { //$NON-NLS-1$
			return null;
		}
		return className.substring(componentStart + 1, className.length() - 1).replace('/', '.');
	}

	/**
	 * Imports all classes of a dependency JAR.
	 *
	 * @param importer the importer to use
	 * @param jarPath  the JAR's path
	 * @return the imported classes
	 * @throws SecurityException if the JAR's path has no usable URL
	 */
	private static JavaClasses importJar(ClassFileImporter importer, String jarPath) {
		try {
			return importer.importUrl(Path.of(jarPath).toUri().toURL());
		} catch (IOException exception) {
			throw new SecurityException(
					Messages.localized("security.architecture.wala.dependency.jar.url.failed", jarPath), exception);
		}
	}

	private static boolean isTrustedFrameworkLocation(String classpathEntry, Set<Path> trustedCodeSources) {
		try {
			return trustedCodeSources.contains(Path.of(classpathEntry).toRealPath());
		} catch (IOException | RuntimeException unavailableLocation) {
			return false;
		}
	}

	private static boolean isTrustedFrameworkLocation(URL classResource, String classpathEntry,
			Set<Path> trustedCodeSources) {
		if (isTrustedFrameworkLocation(classpathEntry, trustedCodeSources)) {
			return true;
		}
		if (!"file".equals(classResource.getProtocol())) { //$NON-NLS-1$
			return false;
		}
		try {
			Path classFile = Path.of(classResource.toURI()).toRealPath();
			return trustedCodeSources.stream().filter(Files::isDirectory).anyMatch(classFile::startsWith);
		} catch (IOException | java.net.URISyntaxException | RuntimeException unavailableLocation) {
			return false;
		}
	}

	/**
	 * Resolves the trusted framework origins effective for one analysis session.
	 * <p>
	 * Required origins are always trusted. Optional origins are admitted only as a
	 * complete set, and only once every candidate has been proven to lie outside
	 * the supervised project. A student who places a forged framework class in the
	 * project's own output tree therefore cannot have that output tree dropped from
	 * WALA's scope. This cannot authenticate an unsigned artefact that a student
	 * supplies from elsewhere on the classpath; that requires the reserved-package
	 * boundary to cover every framework namespace.
	 *
	 * @param rawClassPath the unfiltered classpath handed to this analysis
	 * @return the effective trusted origins, never {@code null}
	 */
	private static Set<Path> effectiveTrustedFrameworkCodeSources(String rawClassPath) {
		return effectiveTrustedFrameworkCodeSources(rawClassPath, OPTIONAL_FRAMEWORK_CANDIDATE_CODE_SOURCES);
	}

	static Set<Path> effectiveTrustedFrameworkCodeSources(String rawClassPath, Set<Path> optionalCandidates) {
		if (optionalCandidates.isEmpty()) {
			return REQUIRED_TRUSTED_FRAMEWORK_CODE_SOURCES;
		}
		Set<Path> supervisedRoots = supervisedOriginRoots(rawClassPath);
		for (Path candidate : optionalCandidates) {
			if (isBeneathAny(candidate, supervisedRoots)) {
				// All-or-nothing: one candidate inside the supervised project discards
				// every optional origin rather than admitting a partially forged set.
				return REQUIRED_TRUSTED_FRAMEWORK_CODE_SOURCES;
			}
		}
		LinkedHashSet<Path> effective = new LinkedHashSet<>(REQUIRED_TRUSTED_FRAMEWORK_CODE_SOURCES);
		effective.addAll(optionalCandidates);
		return Set.copyOf(effective);
	}

	/**
	 * Derives the supervised project boundary from the original, unfiltered
	 * classpath entries. Both the conventional class-output roots and the project
	 * roots containing them are returned, so a candidate anywhere in the project
	 * tree is recognised.
	 */
	private static Set<Path> supervisedOriginRoots(String rawClassPath) {
		LinkedHashSet<String> entries = Arrays.stream(rawClassPath.split(File.pathSeparator))
				.filter(entry -> !entry.isBlank()).collect(Collectors.toCollection(LinkedHashSet::new));
		LinkedHashSet<Path> roots = new LinkedHashSet<>();
		for (Path outputRoot : discoverProjectClassRoots(entries)) {
			canonicalOrigin(outputRoot).ifPresent(roots::add);
			canonicalOrigin(containingProjectRoot(outputRoot)).ifPresent(roots::add);
		}
		return Set.copyOf(roots);
	}

	private static boolean isBeneathAny(Path candidate, Set<Path> roots) {
		return roots.stream().anyMatch(root -> candidate.equals(root) || candidate.startsWith(root));
	}

	private static Optional<Path> canonicalOrigin(Path path) {
		try {
			return Optional.of(path.toRealPath());
		} catch (IOException | RuntimeException unavailableLocation) {
			return Optional.empty();
		}
	}

	/**
	 * Resolves the code sources of the optional frameworks, all of them or none.
	 * <p>
	 * Every name is probed with the loader that defined this class and without
	 * running the framework's static initialisers. A single unresolvable name, an
	 * unprovable origin, or any linkage failure yields an empty set, so a partially
	 * present framework can never contribute a lone trusted origin.
	 */
	private static Set<Path> optionalFrameworkCandidateCodeSources() {
		return optionalFrameworkCandidateCodeSources(OPTIONAL_FRAMEWORK_CLASS_NAMES);
	}

	static Set<Path> optionalFrameworkCandidateCodeSources(List<String> optionalFrameworkClassNames) {
		ClassLoader definingLoader = CustomCallgraphBuilder.class.getClassLoader();
		LinkedHashSet<Path> candidates = new LinkedHashSet<>();
		for (String frameworkClassName : optionalFrameworkClassNames) {
			Optional<Path> codeSource = optionalFrameworkCodeSource(frameworkClassName, definingLoader);
			if (codeSource.isEmpty()) {
				return Set.of();
			}
			candidates.add(codeSource.get());
		}
		return Set.copyOf(candidates);
	}

	private static Optional<Path> optionalFrameworkCodeSource(String frameworkClassName, ClassLoader definingLoader) {
		try {
			Class<?> frameworkClass = Class.forName(frameworkClassName, false, definingLoader);
			var codeSource = frameworkClass.getProtectionDomain().getCodeSource();
			if (codeSource == null || codeSource.getLocation() == null) {
				return Optional.empty();
			}
			return Optional.of(Path.of(codeSource.getLocation().toURI()).toRealPath());
		} catch (ClassNotFoundException | IOException | java.net.URISyntaxException | RuntimeException
				| LinkageError unavailableLocation) {
			// If an origin cannot be proven, do not trust it and leave it in the scope.
			return Optional.empty();
		}
	}

	private static Set<Path> trustedFrameworkCodeSources(Class<?>... frameworkClasses) {
		LinkedHashSet<Path> locations = new LinkedHashSet<>();
		for (Class<?> frameworkClass : frameworkClasses) {
			try {
				var codeSource = frameworkClass.getProtectionDomain().getCodeSource();
				if (codeSource != null && codeSource.getLocation() != null) {
					locations.add(Path.of(codeSource.getLocation().toURI()).toRealPath());
				}
			} catch (IOException | java.net.URISyntaxException | RuntimeException unavailableLocation) {
				// If an origin cannot be proven, do not trust it and leave it in the scope.
			}
		}
		return Set.copyOf(locations);
	}

	/**
	 * Builds one SHA-256 fingerprint over the content of the given analysis
	 * entries, so a changed file or JAR gives a different fingerprint.
	 *
	 * @param classpathEntries the class path entries the analysis reads
	 * @return the fingerprint as hexadecimal text
	 * @throws SecurityException if an entry cannot be read or is neither a file nor
	 *                           a folder
	 */
	static String fingerprintAnalysisEntries(Set<String> classpathEntries) {
		try {
			String contentIdentity = classpathEntries.stream().map(CustomCallgraphBuilder::canonicalAnalysisEntry)
					.sorted().map(CustomCallgraphBuilder::analysisEntryFingerprint).collect(Collectors.joining(";")); //$NON-NLS-1$
			return sha256Hex(contentIdentity.getBytes(StandardCharsets.UTF_8));
		} catch (RuntimeException unreadableEntry) {
			if (unreadableEntry.getCause() instanceof IOException ioException) {
				throw new SecurityException(Messages.localized("security.architecture.wala.fingerprint.failed"),
						ioException);
			}
			throw unreadableEntry;
		}
	}

	private static Path canonicalAnalysisEntry(String classpathEntry) {
		try {
			return Path.of(classpathEntry).toRealPath();
		} catch (IOException unreadableEntry) {
			throw new java.io.UncheckedIOException(unreadableEntry);
		}
	}

	/**
	 * Fingerprints one analysis entry: a file by its bytes, a folder by the bytes
	 * of every file inside it.
	 *
	 * @param entry the canonical entry
	 * @return the entry's fingerprint text
	 * @throws SecurityException if the entry is neither a file nor a folder
	 */
	private static String analysisEntryFingerprint(Path entry) {
		try {
			if (Files.isRegularFile(entry)) {
				return "file#" + entry + "#" + sha256Hex(Files.readAllBytes(entry)); //$NON-NLS-1$ //$NON-NLS-2$
			}
			if (!Files.isDirectory(entry)) {
				throw new SecurityException(
						Messages.localized("security.architecture.wala.analysis.entry.invalid", entry));
			}
			try (Stream<Path> files = Files.walk(entry)) {
				String directoryIdentity = files.filter(Files::isRegularFile).sorted()
						.map(path -> entry.relativize(path) + "#" + hashAnalysisFile(path)) //$NON-NLS-1$
						.collect(Collectors.joining(";")); //$NON-NLS-1$
				return "directory#" + entry + "#" + sha256Hex(directoryIdentity.getBytes(StandardCharsets.UTF_8)); //$NON-NLS-1$ //$NON-NLS-2$
			}
		} catch (IOException unreadableEntry) {
			throw new java.io.UncheckedIOException(unreadableEntry);
		}
	}

	private static String hashAnalysisFile(Path path) {
		try {
			return sha256Hex(Files.readAllBytes(path));
		} catch (IOException unreadableFile) {
			throw new java.io.UncheckedIOException(unreadableFile);
		}
	}

	/**
	 * Hashes bytes with SHA-256.
	 *
	 * @param value the bytes to hash
	 * @return the digest as lowercase hexadecimal text
	 * @throws SecurityException if the JVM offers no SHA-256
	 */
	private static String sha256Hex(byte[] value) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(value); //$NON-NLS-1$
			StringBuilder hex = new StringBuilder(digest.length * 2);
			for (byte element : digest) {
				hex.append(Character.forDigit((element >> 4) & 0xF, 16)).append(Character.forDigit(element & 0xF, 16));
			}
			return hex.toString();
		} catch (java.security.NoSuchAlgorithmException unavailableAlgorithm) {
			throw new SecurityException(Messages.localized("security.architecture.wala.sha256.unavailable"),
					unavailableAlgorithm);
		}
	}

	private static Optional<String> classpathEntryFor(URL location, String targetClassName) {
		try {
			if ("file".equals(location.getProtocol())) {
				Path classFile = Path.of(location.toURI()).toRealPath();
				Path relativeClassFile = Path.of(targetClassName.replace('.', File.separatorChar) + ".class"); //$NON-NLS-1$
				Path classpathRoot = classFile;
				for (int segment = 0; segment < relativeClassFile.getNameCount(); segment++) {
					classpathRoot = classpathRoot.getParent();
					if (classpathRoot == null) {
						return Optional.empty();
					}
				}
				return Optional.of(classpathRoot.toString());
			}
			if ("jar".equals(location.getProtocol())) {
				JarURLConnection connection = (JarURLConnection) location.openConnection();
				URI jarUri = connection.getJarFileURL().toURI();
				return Optional.of(new File(jarUri).getPath());
			}
		} catch (IOException | java.net.URISyntaxException | ClassCastException ignored) {
			// Unsupported locations remain unresolved and are handled by WALA.
		}
		return Optional.empty();
	}

	/**
	 * Drops classpath entries that belong to the test framework, JaCoCo, the Ares
	 * agent, and the WALA/AspectJ runtime. Student code and any non-test library
	 * dependencies remain in the scope. Library code is reachable on demand via the
	 * analysis: only entries actually referenced from student-code entry points end
	 * up in the call graph.
	 */
	private static String filterClassPath(String classPath, Set<Path> trustedCodeSources) {
		String[] entries = classPath.split(File.pathSeparator);
		LinkedHashSet<String> kept = Arrays.stream(entries).filter(entry -> !entry.isBlank())
				.filter(entry -> !isTrustedFrameworkLocation(entry, trustedCodeSources))
				.collect(Collectors.toCollection(LinkedHashSet::new));
		return String.join(File.pathSeparator, kept);
	}

	private static String convertTypeNameToClassName(String typeName) {
		if (typeName == null || typeName.isEmpty()) {
			throw new SecurityException(Messages.localized("security.architecture.class.type.resolution.error"));
		}
		return "/" + typeName.replace(".", "/") + ".class";
	}

	private static String convertTypeNameToWalaName(String typeName) {
		if (typeName == null || typeName.isEmpty()) {
			throw new SecurityException(Messages.localized("security.architecture.class.type.resolution.error"));
		}
		return "L" + typeName.replace('.', '/');
	}

	private Optional<JavaClass> tryResolve(String typeName) {
		List<String> ignoredTypeNames = List.of(
				"de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemAdviceDefinitions");
		if (ignoredTypeNames.contains(typeName)) {
			return Optional.empty();
		}
		return Optional.ofNullable(CustomCallgraphBuilder.class.getResource(convertTypeNameToClassName(typeName)))
				.map(location -> classFileImporter.withImportOption(loc -> !loc.contains("jrt")).importUrl(location))
				.map(imported -> {
					try {
						return imported.get(typeName);
					} catch (IllegalArgumentException e) {
						return null;
					}
				});
	}

	/**
	 * Lists those direct subclasses of a class that Ares itself can load. A
	 * subclass found only on the analysed class path is left out, and so is every
	 * subclass of a class the analysis does not know.
	 *
	 * @param typeName the binary name of the class, such as {@code p.Base}
	 * @return the direct subclasses, empty if there are none
	 */
	@SuppressWarnings("unused")
	public Set<JavaClass> getImmediateSubclasses(String typeName) {
		TypeReference reference = TypeReference.find(ClassLoaderReference.Application,
				convertTypeNameToWalaName(typeName));
		if (reference == null) {
			return Collections.emptySet();
		}
		IClass clazz = classHierarchy.lookupClass(reference);
		if (clazz == null) {
			return Collections.emptySet();
		}
		return classHierarchy.getImmediateSubclasses(clazz).stream().map(IClass::getName).map(Object::toString)
				.map(walaName -> walaName.substring(1).replace('/', '.')).map(this::tryResolve)
				.filter(Optional::isPresent).map(Optional::get).collect(Collectors.toSet());
	}

	/**
	 * Builds the call graph for the given classpath. Repeated calls on this builder
	 * for the same path return its session-local graph; a builder cannot be reused
	 * for a different analysis target. Entry points are the methods of the
	 * application classes in the widened hierarchy that lie inside the package
	 * being analysed. The widening is what lets a class whose supertype sits
	 * elsewhere into the hierarchy at all. The package is read from the first
	 * classpath entry; when it names none, every application class is an entry
	 * point.
	 *
	 * @param classPathToAnalyze the classpath to analyse
	 * @return the constructed or cached call graph
	 */
	public synchronized CallGraph buildCallGraph(String classPathToAnalyze) {
		return buildNarrowedCallGraph(classPathToAnalyze, derivePackagePrefix(classPathToAnalyze));
	}

	/**
	 * Builds the call graph for the given classpath with entry points only in the
	 * named package and its subpackages. A generated test needs this: it analyses
	 * its whole class path, where every library class would otherwise be an entry
	 * point and a library's own call would be blamed on the student.
	 *
	 * @param classPathToAnalyze the classpath to analyse
	 * @param supervisedPackage  the package of the student code, such as
	 *                           {@code de.tum.exercise}
	 * @return the constructed or cached call graph
	 * @throws SecurityException if the package is missing or blank
	 */
	public synchronized CallGraph buildCallGraph(String classPathToAnalyze, String supervisedPackage) {
		if (supervisedPackage == null || supervisedPackage.isBlank()) {
			throw new SecurityException(Messages.localized("security.architecture.scope.missing"));
		}
		return buildNarrowedCallGraph(classPathToAnalyze, "L" + supervisedPackage.replace('.', '/') + "/");
	}

	/**
	 * Builds the call graph, or hands out the cached one if it was built for the
	 * same entry points, which are the application methods whose class's WALA name
	 * starts with the given prefix, or all of them for {@code null}. Another
	 * classpath than the constructor's is refused even on the first call, since the
	 * hierarchy and trust boundary are fixed then. JDK methods stay opaque: the
	 * call into them is recorded, their bodies are not analysed.
	 *
	 * @param classPathToAnalyze  the classpath to analyse
	 * @param narrowPackagePrefix the start of the WALA class name, or {@code null}
	 * @return the constructed or cached call graph
	 * @throws SecurityException if the classpath or the prefix differs from what
	 *                           this builder was made or used for
	 */
	private CallGraph buildNarrowedCallGraph(String classPathToAnalyze, String narrowPackagePrefix) {
		String filteredClassPathToAnalyse = filterClassPath(classPathToAnalyze, trustedFrameworkCodeSources);
		validateClassPath(filteredClassPathToAnalyse);
		if (!constructionClassPath.equals(filteredClassPathToAnalyse)) {
			throw new SecurityException(Messages.localized("security.architecture.build.call.graph.error"));
		}
		if (callGraph != null) {
			if (!Objects.equals(narrowPackagePrefix, callGraphEntryPrefix)) {
				throw new SecurityException(Messages.localized("security.architecture.build.call.graph.error"));
			}
			return callGraph;
		}
		try {
			List<DefaultEntrypoint> customEntryPoints = ReachabilityChecker
					.getEntryPointsFromStudentSubmission(filteredClassPathToAnalyse, classHierarchy).stream()
					.filter(ep -> narrowPackagePrefix == null
							|| ep.getMethod().getDeclaringClass().getName().toString().startsWith(narrowPackagePrefix))
					.collect(Collectors.toCollection(ArrayList::new));
			AnalysisOptions options = new AnalysisOptions(scope, customEntryPoints);
			CallGraphBuilder<?> builder = Util.makeZeroOneCFABuilder(Language.JAVA, options, new AnalysisCacheImpl(),
					classHierarchy);
			options.setSelector(new JdkOpaqueMethodTargetSelector(options.getMethodTargetSelector(), classHierarchy));
			options.setSelector(new AbstractReceiverSelector(options.getClassTargetSelector(), classHierarchy));
			callGraph = builder.makeCallGraph(options, null);
			callGraphEntryPrefix = narrowPackagePrefix;
			return callGraph;
		} catch (Exception e) {
			throw new SecurityException(Messages.localized("security.architecture.build.call.graph.error"), e);
		}
	}

	private static void validateClassPath(String classPath) {
		boolean hasExistingEntry = Arrays.stream(classPath.split(File.pathSeparator)).filter(entry -> !entry.isBlank())
				.map(File::new).anyMatch(File::exists);
		if (!hasExistingEntry) {
			throw new SecurityException(Messages.localized("security.architecture.build.call.graph.error"));
		}
	}

	/**
	 * Convert a classpath entry like
	 * {@code build/classes/java/main/org/example/bar} into the WALA TypeName prefix
	 * {@code Lorg/example/bar/} so we can keep entry points limited to the test's
	 * package without re-deriving it from the policy. Returns {@code null} if the
	 * path doesn't look like a build-output package directory (in which case no
	 * narrowing is applied).
	 */
	private static String derivePackagePrefix(String classPath) {
		if (classPath == null) {
			return null;
		}
		String first = classPath.split(File.pathSeparator)[0].replace(File.separatorChar, '/');
		String[] markers = { "/build/classes/java/main/", "build/classes/java/main/", "/build/classes/java/test/",
				"build/classes/java/test/", "/target/classes/", "target/classes/", "/target/test-classes/",
				"target/test-classes/" };
		for (String marker : markers) {
			int idx = first.indexOf(marker);
			if (idx >= 0) {
				String pkg = first.substring(idx + marker.length());
				if (pkg.isBlank()) {
					return null;
				}
				if (!pkg.endsWith("/")) {
					pkg = pkg + "/";
				}
				return "L" + pkg;
			}
		}
		return null;
	}

	/**
	 * Lets an abstract class of the application stand for its own instances. WALA
	 * makes up an object for each entry point and each parameter, but makes none of
	 * an abstract class, so the methods written in one would never be analysed.
	 * Interfaces stay without an object, since WALA refuses one.
	 */
	private static final class AbstractReceiverSelector implements ClassTargetSelector {

		/** The selector asked for every other class. */
		private final ClassTargetSelector delegate;

		/** The classes known to the analysis. */
		private final ClassHierarchy classHierarchy;

		/**
		 * Creates the selector.
		 *
		 * @param delegate       the selector asked for every other class
		 * @param classHierarchy the classes known to the analysis
		 */
		AbstractReceiverSelector(ClassTargetSelector delegate, ClassHierarchy classHierarchy) {
			this.delegate = delegate;
			this.classHierarchy = classHierarchy;
		}

		/**
		 * Names the class of a made-up or created object.
		 *
		 * @param caller the method that creates it
		 * @param site   the place it is created at
		 * @return the class, or {@code null} if there is none
		 */
		@Override
		public IClass getAllocatedTarget(CGNode caller, NewSiteReference site) {
			IClass declared = classHierarchy.lookupClass(site.getDeclaredType());
			if (declared != null && !declared.isArrayClass() && declared.isAbstract() && !declared.isInterface()
					&& declared.getClassLoader().getReference().equals(ClassLoaderReference.Application)) {
				return declared;
			}
			return delegate.getAllocatedTarget(caller, site);
		}
	}

	/**
	 * Treats every method declared in a primordial class (the JDK) as opaque:
	 * returns a {@link SummarizedMethod} with an empty {@link MethodSummary} for
	 * primordial targets so WALA records the call edge and creates a CGNode
	 * (preserving the JDK signature for downstream forbidden-call predicates such
	 * as {@code WalaRule.isForbidden}), but does not load or analyse the JDK
	 * method's bytecode. Non-primordial calls are forwarded to the wrapped selector
	 * chain set up by {@link Util#addDefaultSelectors} and
	 * {@link Util#addDefaultBypassLogic} (LambdaMethodTargetSelector →
	 * BypassMethodTargetSelector → ClassHierarchyMethodTargetSelector).
	 * <p>
	 * An earlier revision returned {@code null} for primordial targets, which
	 * removed the CGNode entirely.
	 * {@link de.tum.cit.ase.ares.api.architecture.java.wala.WalaRule#check} relies
	 * on those CGNodes to recognise forbidden JDK calls, so {@code null} silently
	 * disabled blocked-all detection. Returning a SummarizedMethod keeps the node
	 * and edge but skips body analysis. Summaries are cached by
	 * {@link MethodReference} to avoid per-call allocation during propagation.
	 */
	private static final class JdkOpaqueMethodTargetSelector implements MethodTargetSelector {

		private final MethodTargetSelector delegate;
		private final ClassHierarchy classHierarchy;
		private final ConcurrentHashMap<MethodReference, SummarizedMethod> opaqueCache = new ConcurrentHashMap<>();

		JdkOpaqueMethodTargetSelector(MethodTargetSelector delegate, ClassHierarchy classHierarchy) {
			this.delegate = delegate;
			this.classHierarchy = classHierarchy;
		}

		@Override
		public IMethod getCalleeTarget(CGNode caller, CallSiteReference site, IClass receiver) {
			IMethod target = delegate.getCalleeTarget(caller, site, receiver);
			if (target == null) {
				// The delegate could not resolve the call. This happens for interface default
				// methods such as java.util.Collection.parallelStream() invoked on a receiver
				// that does not override them. Fall back to the statically declared target so
				// the JDK sink is recorded as an opaque node when WALA can represent it.
				target = classHierarchy.resolveMethod(site.getDeclaredTarget());
				if (target == null) {
					return null;
				}
			}
			if (ForbiddenMethodMatcher.isStandardAllowed(site.getDeclaredTarget().getSignature())) {
				return opaque(target);
			}
			if (!target.getDeclaringClass().getClassLoader().getReference().equals(ClassLoaderReference.Primordial)) {
				return target;
			}
			return opaque(target);
		}

		/**
		 * Returns a stand-in for a method that keeps its call-graph node but has no
		 * body, so nothing inside it is analysed. Stand-ins are cached per method.
		 *
		 * @param target the method to stand in for
		 * @return the bodiless stand-in
		 */
		private IMethod opaque(IMethod target) {
			MethodReference ref = target.getReference();
			SummarizedMethod cached = opaqueCache.get(ref);
			if (cached != null) {
				return cached;
			}
			IClass declaringClass = target.getDeclaringClass();
			boolean isStatic = target.isStatic();
			SummarizedMethod fresh = opaqueCache.computeIfAbsent(ref, r -> {
				MethodSummary summary = new MethodSummary(r);
				summary.setStatic(isStatic);
				return new SummarizedMethod(r, summary, declaringClass);
			});
			return fresh;
		}
	}
}
