package de.tum.cit.ase.ares.api.architecture.java.wala;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import javax.activation.FileDataSource;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.ibm.wala.ipa.cha.ClassHierarchy;
import com.ibm.wala.types.ClassLoaderReference;
import com.ibm.wala.types.TypeReference;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ClassPermission;

public class CustomCallgraphBuilderTest {
	private static final String FIXTURE_CLASSPATH = "target/test-classes/de/tum/cit/ase/ares/api/architecture/java/wala/fixture";
	private static final String PARALLEL_STREAM_FIXTURE_CLASSPATH = "target/test-classes/de/tum/cit/ase/ares/integration/wala/fixture";

	@TempDir
	Path temporaryDirectory;

	@Test
	void testConvertTypeNameToClassName_Valid() throws Exception {
		String input = "com.example.MyClass";
		String expected = "/com/example/MyClass.class";

		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("convertTypeNameToClassName", String.class);
		method.setAccessible(true);
		String actual = (String) method.invoke(null, input);

		Assertions.assertEquals(expected, actual);
	}

	@Test
	void testConvertTypeNameToClassName_Invalid_Null() throws Exception {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("convertTypeNameToClassName", String.class);
		method.setAccessible(true);

		Assertions.assertThrows(SecurityException.class, () -> {
			try {
				method.invoke(null, (String) null);
			} catch (Exception e) {
				if (e.getCause() instanceof SecurityException) {
					throw (SecurityException) e.getCause();
				}
				throw new RuntimeException(e);
			}
		});
	}

	@Test
	void testConvertTypeNameToClassName_Invalid_Empty() throws Exception {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("convertTypeNameToClassName", String.class);
		method.setAccessible(true);

		Assertions.assertThrows(SecurityException.class, () -> {
			try {
				method.invoke(null, "");
			} catch (Exception e) {
				if (e.getCause() instanceof SecurityException) {
					throw (SecurityException) e.getCause();
				}
				throw new RuntimeException(e);
			}
		});
	}

	@Test
	void testConvertTypeNameToWalaName_Valid() throws Exception {
		String input = "com.example.MyClass";
		String expected = "Lcom/example/MyClass";

		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("convertTypeNameToWalaName", String.class);
		method.setAccessible(true);
		String actual = (String) method.invoke(null, input);

		Assertions.assertEquals(expected, actual);
	}

	@Test
	void testConvertTypeNameToWalaName_Invalid_Null() throws Exception {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("convertTypeNameToWalaName", String.class);
		method.setAccessible(true);

		Assertions.assertThrows(SecurityException.class, () -> {
			try {
				method.invoke(null, (String) null);
			} catch (Exception e) {
				if (e.getCause() instanceof SecurityException) {
					throw (SecurityException) e.getCause();
				}
				throw new RuntimeException(e);
			}
		});
	}

	@Test
	void testConvertTypeNameToWalaName_Invalid_Empty() throws Exception {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("convertTypeNameToWalaName", String.class);
		method.setAccessible(true);

		Assertions.assertThrows(SecurityException.class, () -> {
			try {
				method.invoke(null, "");
			} catch (Exception e) {
				if (e.getCause() instanceof SecurityException) {
					throw (SecurityException) e.getCause();
				}
				throw new RuntimeException(e);
			}
		});
	}

	@Test
	void testTryResolve_NonExistent() throws Exception {
		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(FIXTURE_CLASSPATH);

		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("tryResolve", String.class);
		method.setAccessible(true);
		@SuppressWarnings("unchecked")
		Optional<JavaClass> result = (Optional<JavaClass>) method.invoke(builder, "non.existent.ClassName");

		Assertions.assertTrue(result.isEmpty());
	}

	@Test
	void testGetImmediateSubclasses_NonExistent() {
		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(FIXTURE_CLASSPATH);
		Set<JavaClass> subclasses = builder.getImmediateSubclasses("non.existent.ClassName");
		Assertions.assertTrue(subclasses.isEmpty());
	}

	@Test
	void testBuildersOwnIndependentClassHierarchies() throws Exception {
		CustomCallgraphBuilder firstBuilder = new CustomCallgraphBuilder(FIXTURE_CLASSPATH);
		CustomCallgraphBuilder secondBuilder = new CustomCallgraphBuilder(FIXTURE_CLASSPATH);
		Field hierarchyField = CustomCallgraphBuilder.class.getDeclaredField("classHierarchy");
		hierarchyField.setAccessible(true);
		ClassHierarchy firstHierarchy = (ClassHierarchy) hierarchyField.get(firstBuilder);
		ClassHierarchy secondHierarchy = (ClassHierarchy) hierarchyField.get(secondBuilder);

		Assertions.assertNotSame(firstHierarchy, secondHierarchy,
				"Each policy execution must own a fresh mutable WALA hierarchy");
	}

	@Test
	void testDerivePackagePrefixSupportsProductionAndTestOutputs() throws Exception {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("derivePackagePrefix", String.class);
		method.setAccessible(true);

		Assertions.assertEquals("Lexample/student/", method.invoke(null, "target/classes/example/student"));
		Assertions.assertEquals("Lexample/student/", method.invoke(null, "target/test-classes/example/student"));
		Assertions.assertEquals("Lexample/student/", method.invoke(null, "build/classes/java/main/example/student"));
		Assertions.assertEquals("Lexample/student/", method.invoke(null, "build/classes/java/test/example/student"));
	}

	@Test
	void testBuildCallGraph_InvalidPath() {
		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(FIXTURE_CLASSPATH);
		Assertions.assertThrows(SecurityException.class, () -> {
			builder.buildCallGraph("invalid/path/to/classes");
		});
	}

	@Test
	void testExpandClassPathWithReachableJarDependency() throws Exception {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("expandClassPathWithReachableDependencies",
				String.class, Set.class);
		method.setAccessible(true);
		Path fixtureDirectory = Path.of("target", "test-classes", "de", "tum", "cit", "ase", "ares", "api",
				"architecture", "java", "wala", "fixture");
		String expandedClassPath = (String) method.invoke(null, fixtureDirectory.toString(),
				requiredTrustedFrameworkCodeSources());
		URI commonsIoLocation = FileUtils.class.getProtectionDomain().getCodeSource().getLocation().toURI();
		String commonsIoJar = Path.of(commonsIoLocation).toString();

		Assertions.assertTrue(
				Arrays.asList(expandedClassPath.split(Pattern.quote(File.pathSeparator))).contains(commonsIoJar));
	}

	@Test
	void testExpandClassPathIncludesThirdPartyJavaxJarByOrigin() throws Exception {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("expandClassPathWithReachableDependencies",
				String.class, Set.class);
		method.setAccessible(true);
		String expandedClassPath = (String) method.invoke(null, FIXTURE_CLASSPATH,
				requiredTrustedFrameworkCodeSources());
		String activationJar = Path.of(FileDataSource.class.getProtectionDomain().getCodeSource().getLocation().toURI())
				.toString();

		Assertions.assertTrue(
				Arrays.asList(expandedClassPath.split(Pattern.quote(File.pathSeparator))).contains(activationJar));
	}

	@Test
	void testExplodedSiblingDependencyUsesTheCompleteClassOutputRoot() throws Exception {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("classpathEntryFor", java.net.URL.class,
				String.class);
		method.setAccessible(true);
		String siblingName = "example.sibling.SiblingFileHelper";
		java.net.URL siblingClass = CustomCallgraphBuilder.class
				.getResource("/" + siblingName.replace('.', '/') + ".class");
		@SuppressWarnings("unchecked")
		Optional<String> root = (Optional<String>) method.invoke(null, siblingClass, siblingName);

		Assertions.assertTrue(root.isPresent());
		Assertions.assertEquals(Path.of("target", "test-classes").toRealPath(),
				Path.of(root.orElseThrow()).toRealPath());
	}

	@Test
	void testSiblingPackageCannotHideLibraryMediatedForbiddenCall() {
		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(FIXTURE_CLASSPATH);

		Assertions.assertThrows(AssertionError.class,
				() -> new WalaRule("Accesses file system", Set.of("java.nio.file.Files.readString"))
						.check(builder.buildCallGraph(FIXTURE_CLASSPATH)));
	}

	@Test
	void testSeparateMavenModuleOutputCannotHideForbiddenCall() throws IOException {
		ReactorLayout layout = createReactorModules("reactor");
		Path helperModule = layout.helperModule();
		Path appModule = layout.appModule();
		Path helperOutput = layout.helperOutput();
		Path appOutput = layout.appOutput();
		Path helperSource = Files.writeString(helperModule.resolve("Helper.java"), """
				package external.module;
				public final class Helper {
				  public static String read(java.nio.file.Path path) throws java.io.IOException {
				    return java.nio.file.Files.readString(path);
				  }
				}
				""");
		Path appSource = Files.writeString(appModule.resolve("Entry.java"), """
				package student.entry;
				public final class Entry {
				  public static String read(java.nio.file.Path path) throws java.io.IOException {
				    return external.module.Helper.read(path);
				  }
				}
				""");
		javax.tools.JavaCompiler compiler = javax.tools.ToolProvider.getSystemJavaCompiler();
		Assertions.assertNotNull(compiler, "The module-scope conformance test requires a JDK");
		Assertions.assertEquals(0,
				compiler.run(null, null, null, "-d", helperOutput.toString(), helperSource.toString()));
		Assertions.assertEquals(0, compiler.run(null, null, null, "-classpath", helperOutput.toString(), "-d",
				appOutput.toString(), appSource.toString()));
		String narrowAppPackage = appOutput.resolve(Path.of("student", "entry")).toString();

		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(narrowAppPackage);
		Assertions.assertThrows(AssertionError.class,
				() -> new WalaRule("Accesses file system", Set.of("java.nio.file.Files.readString"))
						.check(builder.buildCallGraph(narrowAppPackage)));
	}

	@Test
	void testFilterClassPathTrustsExactOriginsRatherThanFilenameFragments() throws Exception {
		Path fakeJunit = Files.writeString(temporaryDirectory.resolve("junit-backdoor.jar"), "student bytecode");
		Path fakeAres = Files.writeString(temporaryDirectory.resolve("ares-escape.jar"), "student bytecode");
		Path actualAres = Path
				.of(CustomCallgraphBuilder.class.getProtectionDomain().getCodeSource().getLocation().toURI())
				.toRealPath();
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("filterClassPath", String.class, Set.class);
		method.setAccessible(true);

		String filtered = (String) method.invoke(null,
				String.join(File.pathSeparator, fakeJunit.toString(), fakeAres.toString(), actualAres.toString()),
				requiredTrustedFrameworkCodeSources());
		Set<String> entries = Set.of(filtered.split(Pattern.quote(File.pathSeparator)));

		Assertions.assertTrue(entries.contains(fakeJunit.toString()));
		Assertions.assertTrue(entries.contains(fakeAres.toString()));
		Assertions.assertFalse(entries.contains(actualAres.toString()));
	}

	@Test
	void testExplodedFrameworkClassIsTrustedOnlyWithinItsCanonicalCodeSource() throws Exception {
		URI classUri = CustomCallgraphBuilder.class
				.getResource("/de/tum/cit/ase/ares/api/architecture/java/wala/CustomCallgraphBuilder.class").toURI();
		Path packageDirectory = Path.of(classUri).getParent();
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("isTrustedFrameworkLocation", java.net.URL.class,
				String.class, Set.class);
		method.setAccessible(true);

		boolean trusted = (boolean) method.invoke(null, classUri.toURL(), packageDirectory.toString(),
				requiredTrustedFrameworkCodeSources());

		Assertions.assertTrue(trusted);
	}

	@SuppressWarnings("unchecked")
	private static Set<Path> requiredTrustedFrameworkCodeSources() throws Exception {
		Field field = CustomCallgraphBuilder.class.getDeclaredField("REQUIRED_TRUSTED_FRAMEWORK_CODE_SOURCES");
		field.setAccessible(true);
		return (Set<Path>) field.get(null);
	}

	/**
	 * A framework's API and engine may ship in separate JARs, so a partially
	 * present framework must contribute nothing rather than a lone origin.
	 * Admitting one half would let a forged counterpart pass unnoticed.
	 */
	@Test
	void testOptionalFrameworkOriginsAreDiscardedWhenAnyClassIsAbsent() throws Exception {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("optionalFrameworkCodeSource", String.class,
				ClassLoader.class);
		method.setAccessible(true);
		ClassLoader loader = CustomCallgraphBuilder.class.getClassLoader();

		Optional<?> present = (Optional<?>) method.invoke(null, "org.assertj.core.api.Assertions", loader);
		Optional<?> absent = (Optional<?>) method.invoke(null, "org.assertj.core.api.NoSuchAssertionsClass", loader);

		Assertions.assertTrue(present.isPresent());
		Assertions.assertTrue(absent.isEmpty(), "an unresolvable optional framework class must not throw");

		// The composition itself must be all-or-nothing: one absent name has to
		// discard the present one too, otherwise a partially present framework
		// contributes a lone origin that a forged counterpart could sit beside.
		Set<Path> bothPresent = CustomCallgraphBuilder.optionalFrameworkCandidateCodeSources(
				List.of("org.assertj.core.api.Assertions", "org.junit.jupiter.api.Test"));
		Set<Path> oneAbsent = CustomCallgraphBuilder.optionalFrameworkCandidateCodeSources(
				List.of("org.assertj.core.api.Assertions", "org.assertj.core.api.NoSuchAssertionsClass"));

		Assertions.assertFalse(bothPresent.isEmpty(), "both framework artefacts are present in this build");
		Assertions.assertTrue(oneAbsent.isEmpty(),
				"a single absent name must discard every optional origin, not just its own");
	}

	/**
	 * A student who drops a forged framework class into the project's own class
	 * output must not thereby have that output directory removed from WALA's scope.
	 */
	@Test
	void testOptionalFrameworkOriginInsideSupervisedProjectIsRejected() throws Exception {
		Path projectRoot = Files.createDirectory(temporaryDirectory.resolve("project"));
		Files.writeString(projectRoot.resolve("pom.xml"), "<project/>");
		Path outputRoot = Files.createDirectories(projectRoot.resolve("target/classes"));
		Path forgedOrigin = outputRoot.toRealPath();

		Set<Path> effective = CustomCallgraphBuilder.effectiveTrustedFrameworkCodeSources(outputRoot.toString(),
				Set.of(forgedOrigin));

		Assertions.assertFalse(effective.contains(forgedOrigin),
				"an optional origin inside the supervised project must never be trusted");
		Assertions.assertEquals(requiredTrustedFrameworkCodeSources(), effective);
	}

	/**
	 * An optional origin outside the supervised project is admitted, so a genuine
	 * optional dependency keeps being filtered out of WALA's scope exactly as
	 * before.
	 */
	@Test
	void testOptionalFrameworkOriginOutsideSupervisedProjectIsAdmitted() throws Exception {
		Path outsideOrigin = Files.createDirectory(temporaryDirectory.resolve("elsewhere")).toRealPath();
		Path projectRoot = Files.createDirectory(temporaryDirectory.resolve("consumer"));
		Files.writeString(projectRoot.resolve("pom.xml"), "<project/>");
		Path outputRoot = Files.createDirectories(projectRoot.resolve("target/classes"));

		Set<Path> effective = CustomCallgraphBuilder.effectiveTrustedFrameworkCodeSources(outputRoot.toString(),
				Set.of(outsideOrigin));

		Assertions.assertTrue(effective.contains(outsideOrigin));
		Assertions.assertTrue(effective.containsAll(requiredTrustedFrameworkCodeSources()));
	}

	@Test
	void testAnalysisEntryFingerprintChangesWhenJarOrDirectoryContentChanges() throws Exception {
		Path dependencyJar = Files.writeString(temporaryDirectory.resolve("dependency.jar"), "first jar content");
		Path dependencyDirectory = Files.createDirectory(temporaryDirectory.resolve("classes"));
		Path dependencyClass = Files.writeString(dependencyDirectory.resolve("Dependency.class"),
				"first class content");
		Set<String> entries = Set.of(dependencyJar.toString(), dependencyDirectory.toString());
		String original = CustomCallgraphBuilder.fingerprintAnalysisEntries(entries);

		Files.writeString(dependencyJar, "second jar content");
		String changedJar = CustomCallgraphBuilder.fingerprintAnalysisEntries(entries);
		Files.writeString(dependencyClass, "second class content");
		String changedDirectory = CustomCallgraphBuilder.fingerprintAnalysisEntries(entries);

		Assertions.assertNotEquals(original, changedJar);
		Assertions.assertNotEquals(changedJar, changedDirectory);
	}

	@Test
	void testDependencyFingerprintIncludesReachableThirdPartyEntries() {
		JavaClasses fixtureClasses = new ClassFileImporter().importPath(Path.of(FIXTURE_CLASSPATH));
		String dependencyFingerprint = CustomCallgraphBuilder.dependencyFingerprint(fixtureClasses);
		String noDependenciesFingerprint = CustomCallgraphBuilder.fingerprintAnalysisEntries(Set.of());

		Assertions.assertNotEquals(noDependenciesFingerprint, dependencyFingerprint);
	}

	@Test
	void testThirdPartyJavaxJarCannotHideLibraryMediatedForbiddenCall() {
		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(FIXTURE_CLASSPATH);

		Assertions.assertThrows(AssertionError.class,
				() -> new WalaRule("Accesses file system", Set.of("java.io.FileInputStream.<init>(Ljava/io/File;)"))
						.check(builder.buildCallGraph(FIXTURE_CLASSPATH)));
	}

	@Test
	void testImportJarLoadsAllSiblingClasses() throws Exception {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("importJar", ClassFileImporter.class,
				String.class);
		method.setAccessible(true);
		URI commonsIoLocation = FileUtils.class.getProtectionDomain().getCodeSource().getLocation().toURI();
		JavaClasses classes = (JavaClasses) method.invoke(null, new ClassFileImporter(),
				Path.of(commonsIoLocation).toString());

		Assertions.assertDoesNotThrow(() -> classes.get("org.apache.commons.io.FileUtils"));
		Assertions.assertDoesNotThrow(() -> classes.get("org.apache.commons.io.IOUtils"));
	}

	@Test
	void testNormaliseDependencyClassNameHandlesReferenceAndPrimitiveArrays() throws Exception {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("normaliseDependencyClassName", String.class);
		method.setAccessible(true);

		Assertions.assertEquals("java.io.File", method.invoke(null, "[[Ljava.io.File;"));
		Assertions.assertNull(method.invoke(null, "[I"));
	}

	@Test
	void testDirectAccessCheckCatchesJdkInterfaceTargets() {
		JavaClasses classes = new ClassFileImporter().importPath(Path.of(PARALLEL_STREAM_FIXTURE_CLASSPATH));

		// ArchUnit can resolve List -> Collection on some JDK/toolchain combinations,
		// producing the normal AssertionError violation. When that hierarchy is absent,
		// the matcher must instead fail closed with SecurityException. Both outcomes
		// deny the access; silently returning is never acceptable.
		Throwable interfaceTargetViolation = Assertions.assertThrows(Throwable.class,
				() -> new WalaRule("Manipulates threads", Set.of("java.util.Collection.parallelStream()"))
						.checkDirectAccesses(classes, Set.of()));
		Assertions.assertTrue(interfaceTargetViolation instanceof AssertionError
				|| interfaceTargetViolation instanceof SecurityException);
		Assertions.assertThrows(AssertionError.class,
				() -> new WalaRule("Manipulates threads", Set.of("java.util.stream.Stream.parallel()"))
						.checkDirectAccesses(classes, Set.of()));
		Assertions.assertDoesNotThrow(
				() -> new WalaRule("Manipulates threads", Set.of("java.util.Collection.parallelStream()"))
						.checkDirectAccesses(classes, Set.of(new ClassPermission(
								"de.tum.cit.ase.ares.integration.wala.fixture.ParallelStreamUser"))));
	}

	/**
	 * A forbidden call reached from the analysed package through a class in a
	 * sibling package is found in a Maven and in a Gradle output layout: an
	 * inherited implementation, a call through the supertype and a static helper.
	 */
	@ParameterizedTest
	@CsvSource({ "pom.xml, target/classes, inherit", "pom.xml, target/classes, supertype",
			"pom.xml, target/classes, tool", "settings.gradle, build/classes/java/main, inherit",
			"settings.gradle, build/classes/java/main, supertype", "settings.gradle, build/classes/java/main, tool" })
	void testSiblingPackageForbiddenCallIsFoundInBothLayouts(String projectFile, String outputRoot, String task)
			throws IOException {
		Path output = compileSiblingLayoutProject(projectFile, outputRoot);
		String narrowPackage = output.resolve(Path.of("example", "task", task)).toString();

		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(narrowPackage);
		AssertionError reported = Assertions.assertThrows(AssertionError.class,
				() -> new WalaRule("Accesses file system", Set.of("java.nio.file.Files.readString"))
						.check(builder.buildCallGraph(narrowPackage)));
		Assertions.assertTrue(reported.getMessage().contains("<example.task." + task + "."), reported.getMessage());
	}

	/**
	 * A call into a sibling package brings that package's whole output root into
	 * the hierarchy, in a Maven and in a Gradle layout, yet the classes of that
	 * root the analysed package never reaches do not become entry points, so their
	 * forbidden calls are not blamed on it.
	 */
	@ParameterizedTest
	@CsvSource({ "pom.xml, target/classes", "settings.gradle, build/classes/java/main" })
	void testUnreachedClassesOfTheSameRootAreNotEntryPoints(String projectFile, String outputRoot) throws IOException {
		Path output = compileSiblingLayoutProject(projectFile, outputRoot);
		String narrowPackage = output.resolve(Path.of("example", "task", "harmless")).toString();

		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(narrowPackage);
		com.ibm.wala.ipa.callgraph.CallGraph callGraph = builder.buildCallGraph(narrowPackage);

		Assertions.assertNotNull(callGraph.getClassHierarchy()
				.lookupClass(TypeReference.findOrCreate(ClassLoaderReference.Application, "Lexample/other/Unrelated")));
		Assertions.assertDoesNotThrow(
				() -> new WalaRule("Accesses file system", Set.of("java.nio.file.Files.readString")).check(callGraph));
		Assertions.assertDoesNotThrow(
				() -> new WalaRule("Executes commands", Set.of("java.lang.Runtime.exec")).check(callGraph));
		Assertions.assertTrue(callGraph.getEntrypointNodes().stream().allMatch(node -> node.getMethod()
				.getDeclaringClass().getName().toString().startsWith("Lexample/task/harmless/")));
	}

	/**
	 * Compiles a small project into a temporary directory: helper classes in
	 * {@code example.helpers}, one analysed package per case under
	 * {@code example.task}, and an unrelated class in {@code example.other}. The
	 * classes are not on the test class path, so only the given layout can resolve
	 * them.
	 */
	private Path compileSiblingLayoutProject(String projectFile, String outputRoot) throws IOException {
		Path project = Files.createDirectory(temporaryDirectory.resolve("layout-project"));
		Files.writeString(project.resolve(projectFile), "");
		Path output = Files.createDirectories(project.resolve(outputRoot));
		Path sources = Files.createDirectories(project.resolve("sources"));
		List<String> arguments = new java.util.ArrayList<>(List.of("-d", output.toString()));
		arguments.add(writeSource(sources, "Base", """
				package example.helpers;
				public abstract class Base {
				  public String readIt(java.nio.file.Path path) throws java.io.IOException {
				    return java.nio.file.Files.readString(path);
				  }
				}
				"""));
		arguments.add(writeSource(sources, "ConcreteReader", """
				package example.helpers;
				public final class ConcreteReader extends Base {
				}
				"""));
		arguments.add(writeSource(sources, "Tool", """
				package example.helpers;
				public final class Tool {
				  public static String read(java.nio.file.Path path) throws java.io.IOException {
				    return java.nio.file.Files.readString(path);
				  }
				}
				"""));
		arguments.add(writeSource(sources, "Inheriting", """
				package example.task.inherit;
				public final class Inheriting extends example.helpers.Base {
				  public String run(java.nio.file.Path path) throws java.io.IOException {
				    return readIt(path);
				  }
				}
				"""));
		arguments.add(writeSource(sources, "ViaSupertype", """
				package example.task.supertype;
				public final class ViaSupertype {
				  public static String run(java.nio.file.Path path) throws java.io.IOException {
				    example.helpers.Base base = new example.helpers.ConcreteReader();
				    return base.readIt(path);
				  }
				}
				"""));
		arguments.add(writeSource(sources, "UsesTool", """
				package example.task.tool;
				public final class UsesTool {
				  public static String run(java.nio.file.Path path) throws java.io.IOException {
				    return example.helpers.Tool.read(path);
				  }
				}
				"""));
		arguments.add(writeSource(sources, "Harmless", """
				package example.task.harmless;
				public final class Harmless {
				  public static String run(int value) {
				    return example.other.Benign.label(value);
				  }
				}
				"""));
		arguments.add(writeSource(sources, "Benign", """
				package example.other;
				public final class Benign {
				  public static String label(int value) {
				    return String.valueOf(value);
				  }
				}
				"""));
		arguments.add(writeSource(sources, "Unrelated", """
				package example.other;
				public final class Unrelated {
				  public static String run(java.nio.file.Path path) throws java.io.IOException {
				    Runtime.getRuntime().exec(new String[] { "true" });
				    return java.nio.file.Files.readString(path);
				  }
				}
				"""));
		javax.tools.JavaCompiler compiler = javax.tools.ToolProvider.getSystemJavaCompiler();
		Assertions.assertNotNull(compiler, "The layout tests require a JDK");
		Assertions.assertEquals(0, compiler.run(null, null, null, arguments.toArray(String[]::new)));
		return output;
	}

	/**
	 * Writes one Java source file named after its class and returns its path.
	 */
	private static String writeSource(Path directory, String className, String source) throws IOException {
		return Files.writeString(directory.resolve(className + ".java"), source).toString();
	}

	/**
	 * A dependency class file rewritten behind the same address is imported afresh,
	 * so the walk follows what the new bytes reference, while unchanged bytes reuse
	 * the earlier import.
	 *
	 * @throws Exception if compiling or importing fails
	 */
	@Test
	void testRewrittenDependencyClassFileIsImportedAfresh() throws Exception {
		Path classFile = compileDependency("first", "return null;");
		java.net.URL location = classFile.toUri().toURL();

		JavaClass first = importDependency(location);
		JavaClass unchanged = importDependency(location);
		Files.copy(compileDependency("second", "return java.nio.file.Files.exists(null);"), classFile,
				java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		JavaClass rewritten = importDependency(location);

		Assertions.assertSame(first, unchanged);
		Assertions.assertNotSame(first, rewritten);
		Assertions.assertFalse(dependencyTargets(first).contains("java.nio.file.Files"));
		Assertions.assertTrue(dependencyTargets(rewritten).contains("java.nio.file.Files"));
	}

	/**
	 * An import evicted from the cache is imported again with the same result, so
	 * eviction only costs time.
	 *
	 * @throws Exception if compiling or importing fails
	 */
	@Test
	void testEvictedDependencyImportGivesTheSameResult() throws Exception {
		java.net.URL location = compileDependency("evicted", "return java.nio.file.Files.exists(null);").toUri()
				.toURL();
		JavaClass cached = importDependency(location);

		importedClassFiles().clear();
		JavaClass reimported = importDependency(location);

		Assertions.assertNotSame(cached, reimported);
		Assertions.assertEquals(dependencyTargets(cached), dependencyTargets(reimported));
	}

	/**
	 * While ArchUnit resolves missing classes from the class path, an import also
	 * depends on other class files, so no import is kept.
	 *
	 * @throws Exception if compiling or importing fails
	 */
	@Test
	void testNoImportIsKeptWhileArchUnitResolvesFromTheClassPath() throws Exception {
		java.net.URL location = compileDependency("resolving", "return null;").toUri().toURL();
		com.tngtech.archunit.ArchConfiguration configuration = com.tngtech.archunit.ArchConfiguration.get();
		boolean resolving = configuration.resolveMissingDependenciesFromClassPath();
		try {
			configuration.setResolveMissingDependenciesFromClassPath(true);
			Assertions.assertNotSame(importDependency(location), importDependency(location));
		} finally {
			configuration.setResolveMissingDependenciesFromClassPath(resolving);
		}
		Assertions.assertSame(importDependency(location), importDependency(location));
	}

	/**
	 * Compiles {@code example.dependency.Dependency} with the given method body
	 * into its own folder below the temporary directory.
	 *
	 * @param folder the folder name below the temporary directory
	 * @param body   the body of the method {@code Object make()}
	 * @return the compiled class file
	 * @throws IOException if the source cannot be written
	 */
	private Path compileDependency(String folder, String body) throws IOException {
		Path sources = Files.createDirectories(temporaryDirectory.resolve(folder).resolve("sources"));
		Path output = Files.createDirectories(temporaryDirectory.resolve(folder).resolve("classes"));
		String source = writeSource(sources, "Dependency",
				"package example.dependency; public final class Dependency { public static Object make() { " + body
						+ " } }");
		javax.tools.JavaCompiler compiler = javax.tools.ToolProvider.getSystemJavaCompiler();
		Assertions.assertNotNull(compiler, "The import cache tests require a JDK");
		Assertions.assertEquals(0, compiler.run(null, null, null, "-d", output.toString(), source));
		return output.resolve(Path.of("example", "dependency", "Dependency.class"));
	}

	/**
	 * Imports the dependency class through the walk's cached import.
	 *
	 * @param location the class file's address
	 * @return the imported class
	 * @throws ReflectiveOperationException if the import method cannot be called
	 */
	private static JavaClass importDependency(java.net.URL location) throws ReflectiveOperationException {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("importClassFile", ClassFileImporter.class,
				java.net.URL.class, String.class);
		method.setAccessible(true);
		return (JavaClass) method.invoke(null, new ClassFileImporter(), location, "example.dependency.Dependency");
	}

	/**
	 * Returns the walk's cache of imported dependency class files.
	 *
	 * @return the cache
	 * @throws ReflectiveOperationException if the field cannot be read
	 */
	@SuppressWarnings("unchecked")
	private static java.util.Map<String, JavaClass> importedClassFiles() throws ReflectiveOperationException {
		Field field = CustomCallgraphBuilder.class.getDeclaredField("IMPORTED_CLASS_FILES");
		field.setAccessible(true);
		return (java.util.Map<String, JavaClass>) field.get(null);
	}

	/**
	 * Returns the names of the classes a class depends on directly.
	 *
	 * @param javaClass the class
	 * @return the names of its direct dependency targets
	 */
	private static Set<String> dependencyTargets(JavaClass javaClass) {
		return javaClass.getDirectDependenciesFromSelf().stream()
				.map(dependency -> dependency.getTargetClass().getName()).collect(java.util.stream.Collectors.toSet());
	}

	/**
	 * An analysis entry that is neither a file nor a folder, such as a device file,
	 * is refused with the Ares error template rather than fingerprinted.
	 *
	 * @throws IOException if the device file cannot be resolved
	 */
	@Test
	void testAnalysisEntryThatIsNeitherFileNorFolderIsRefused() throws IOException {
		Path device = Path.of("/dev/null");
		Assumptions.assumeTrue(Files.exists(device) && !Files.isRegularFile(device) && !Files.isDirectory(device),
				"needs a device file such as /dev/null");
		SecurityException refused = Assertions.assertThrows(SecurityException.class,
				() -> CustomCallgraphBuilder.fingerprintAnalysisEntries(Set.of(device.toString())));
		Assertions.assertEquals(
				Messages.localized("security.architecture.wala.analysis.entry.invalid", device.toRealPath()),
				refused.getMessage());
	}

	// ----------------------------------------------------------------
	// Private helpers, called by name
	// ----------------------------------------------------------------

	/**
	 * Calls a private static helper of the builder and passes on what it throws
	 * unchanged.
	 *
	 * @param name  the helper's name
	 * @param types the helper's parameter types
	 * @param args  the arguments
	 * @return the helper's result
	 * @throws Throwable whatever the helper throws
	 */
	private static Object callHelper(String name, Class<?>[] types, Object... args) throws Throwable {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod(name, types);
		method.setAccessible(true);
		try {
			return method.invoke(null, args);
		} catch (java.lang.reflect.InvocationTargetException thrown) {
			throw thrown.getCause();
		}
	}

	/**
	 * Finds the class output roots of the project around the given class path
	 * entries.
	 *
	 * @param entries the class path entries
	 * @return the roots found
	 * @throws Throwable whatever the helper throws
	 */
	@SuppressWarnings("unchecked")
	private static Set<Path> classRoots(String... entries) throws Throwable {
		return (Set<Path>) callHelper("discoverProjectClassRoots", new Class<?>[] { Set.class }, Set.of(entries));
	}

	/**
	 * Widens a class path by the dependencies its classes reach, trusting only the
	 * frameworks Ares always ships.
	 *
	 * @param classPath the class path
	 * @return the widened entries
	 * @throws Throwable whatever the helper throws
	 */
	private static List<String> expanded(String classPath) throws Throwable {
		String widened = (String) callHelper("expandClassPathWithReachableDependencies",
				new Class<?>[] { String.class, Set.class }, classPath, requiredTrustedFrameworkCodeSources());
		return Arrays.asList(widened.split(Pattern.quote(File.pathSeparator)));
	}

	/**
	 * Compiles source texts into a class folder with javac.
	 *
	 * @param classRoot the folder the class files go to
	 * @param classPath the class path to compile against
	 * @param sources   the source texts, by their file name
	 * @return the class folder
	 * @throws IOException if a source cannot be written
	 */
	private Path compileInto(Path classRoot, String classPath, java.util.Map<String, String> sources)
			throws IOException {
		Path sourceRoot = Files.createTempDirectory(temporaryDirectory, "src");
		List<Path> files = new java.util.ArrayList<>();
		for (java.util.Map.Entry<String, String> source : sources.entrySet()) {
			files.add(Files.writeString(sourceRoot.resolve(source.getKey()), source.getValue()));
		}
		Files.createDirectories(classRoot);
		return de.tum.cit.ase.ares.testutilities.JavacFixtures.compileSources(classPath, classRoot, files);
	}

	/**
	 * Tells whether this file system has POSIX permissions and the current user
	 * cannot read through a folder that denies reading, as a normal user cannot.
	 *
	 * @param folder a folder whose permissions may be changed
	 * @return whether permission tests are meaningful here
	 * @throws IOException if the permissions cannot be changed
	 */
	private static boolean permissionsBite(Path folder) throws IOException {
		if (!java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
			return false;
		}
		Path probe = Files.createDirectory(folder.resolve("probe"));
		Files.setPosixFilePermissions(probe, java.nio.file.attribute.PosixFilePermissions.fromString("---------"));
		boolean readable = Files.isReadable(probe);
		Files.setPosixFilePermissions(probe, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
		return !readable;
	}

	/**
	 * Only folders count as class output roots of the project; a file that happens
	 * to carry a root's name does not.
	 *
	 * @throws Throwable if the project cannot be written or the helper fails
	 */
	@Test
	void findsOnlyFoldersAsSiblingClassRoots() throws Throwable {
		Path project = Files.createDirectory(temporaryDirectory.resolve("project"));
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		Path entry = Files.createDirectories(project.resolve("target/classes"));
		Path module = Files.createDirectories(project.resolve("mod/target/classes"));
		Path notAFolder = Files.createDirectories(project.resolve("other/target")).resolve("classes");
		Files.writeString(notAFolder, "not a folder");

		Set<Path> roots = classRoots(entry.toString());

		Assertions.assertTrue(roots.contains(entry.toAbsolutePath().normalize()));
		Assertions.assertTrue(roots.contains(module.toAbsolutePath().normalize()));
		Assertions.assertFalse(roots.contains(notAFolder.toAbsolutePath().normalize()));
	}

	/**
	 * The search for sibling roots starts at the outermost project around the
	 * entry, whether a Maven or a Gradle settings file marks it.
	 *
	 * @throws Throwable if the projects cannot be written or the helper fails
	 */
	@Test
	void climbsToTheOutermostProject() throws Throwable {
		Path outer = Files.createDirectory(temporaryDirectory.resolve("outer"));
		Files.writeString(outer.resolve("pom.xml"), "<project/>");
		Files.createDirectories(outer.resolve("inner"));
		Files.writeString(outer.resolve("inner/pom.xml"), "<project/>");
		Path inner = Files.createDirectories(outer.resolve("inner/target/classes"));
		Path sibling = Files.createDirectories(outer.resolve("mod/target/classes"));
		Path gradle = Files.createDirectory(temporaryDirectory.resolve("gradle"));
		Files.writeString(gradle.resolve("settings.gradle.kts"), "");
		Path gradleEntry = Files.createDirectories(gradle.resolve("app/build/classes/java/main"));
		Path gradleSibling = Files.createDirectories(gradle.resolve("lib/build/classes/java/main"));

		Assertions.assertTrue(classRoots(inner.toString()).contains(sibling.toAbsolutePath().normalize()));
		Assertions.assertTrue(classRoots(gradleEntry.toString()).contains(gradleSibling.toAbsolutePath().normalize()));
	}

	/**
	 * A project is searched once, however many of its classes are given.
	 *
	 * @throws Throwable if the project cannot be written or the helper fails
	 */
	@Test
	void severalClassesOfOneProjectSearchItOnce() throws Throwable {
		Path project = Files.createDirectory(temporaryDirectory.resolve("project")).toAbsolutePath().normalize();
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		Path classes = Files.createDirectories(project.resolve("target/classes"));
		Path testClasses = Files.createDirectories(project.resolve("target/test-classes"));
		String[] entries = { classes.resolve("A.class").toString(), classes.resolve("B.class").toString(),
				testClasses.resolve("ATest.class").toString() };

		try (org.mockito.MockedStatic<Files> files = org.mockito.Mockito.mockStatic(Files.class,
				org.mockito.Mockito.CALLS_REAL_METHODS)) {
			Assertions.assertEquals(Set.of(classes, testClasses), classRoots(entries));
			files.verify(() -> Files.walk(project, 8));
		}
	}

	/**
	 * Every project around the given classes is searched, and a named output folder
	 * stays in the result even before it exists.
	 *
	 * @throws Throwable if the projects cannot be written or the helper fails
	 */
	@Test
	void searchesEveryProjectAndKeepsAMissingOutput() throws Throwable {
		Set<Path> expected = new java.util.HashSet<>();
		List<String> entries = new java.util.ArrayList<>();
		for (String name : List.of("first", "second")) {
			Path project = Files.createDirectory(temporaryDirectory.resolve(name)).toAbsolutePath().normalize();
			Files.writeString(project.resolve("pom.xml"), "<project/>");
			Path classes = Files.createDirectories(project.resolve("target/classes"));
			Path missing = project.resolve("target/test-classes");
			expected.addAll(List.of(classes, missing, Files.createDirectories(project.resolve("mod/target/classes"))));
			entries.addAll(List.of(classes.toString(), missing.toString()));
		}

		Assertions.assertEquals(expected, classRoots(entries.toArray(String[]::new)));
	}

	/**
	 * A project folder that cannot be listed stops the search with a security error
	 * naming it.
	 *
	 * @throws Throwable if the project cannot be written
	 */
	@Test
	void reportsAProjectFolderItCannotRead() throws Throwable {
		Assumptions.assumeTrue(permissionsBite(temporaryDirectory), "needs POSIX permissions that apply");
		Path project = Files.createDirectory(temporaryDirectory.resolve("locked"));
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		Path entry = project.resolve("target/classes");
		Files.setPosixFilePermissions(project, java.nio.file.attribute.PosixFilePermissions.fromString("--x------"));
		try {
			SecurityException refused = Assertions.assertThrows(SecurityException.class,
					() -> classRoots(entry.toString()));
			Assertions.assertEquals(Messages.localized("security.architecture.wala.class.roots.discovery.failed",
					project.toAbsolutePath().normalize()), refused.getMessage());
		} finally {
			Files.setPosixFilePermissions(project,
					java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
		}
	}

	/**
	 * An output root at the very start of a path is still found, and a path without
	 * one has none.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void findsAnOutputRootAtTheStartOfThePath() throws Throwable {
		Assumptions.assumeTrue(File.separatorChar == '/', "needs '/' as the name separator");

		Assertions.assertEquals(Path.of("/target/classes"),
				callHelper("outputRootOf", new Class<?>[] { Path.class }, Path.of("/target/classes/p")));
		Assertions.assertNull(callHelper("outputRootOf", new Class<?>[] { Path.class }, Path.of("/x/p")));
	}

	/**
	 * Exactly the four Maven and Gradle output folders count as class roots.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void recognisesExactlyTheFourConventionalRoots() throws Throwable {
		Class<?>[] types = { Path.class };
		for (String root : List.of("x/target/classes", "x/target/test-classes", "x/build/classes/java/main",
				"x/build/classes/java/test")) {
			Assertions.assertEquals(true, callHelper("isConventionalClassRoot", types, Path.of(root)), root);
		}
		Assertions.assertEquals(false, callHelper("isConventionalClassRoot", types, Path.of("x/target/classesX")));
	}

	/**
	 * An array name without an element class, or with an unterminated one, names no
	 * dependency; a plain name is kept.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void refusesAnArrayNameWithoutAComponent() throws Throwable {
		Class<?>[] types = { String.class };

		Assertions.assertNull(callHelper("normaliseDependencyClassName", types, "[["));
		Assertions.assertNull(callHelper("normaliseDependencyClassName", types, "[Lp.A"));
		Assertions.assertEquals("p.A", callHelper("normaliseDependencyClassName", types, "p.A"));
	}

	/**
	 * A class path entry that does not exist is not trusted, so it stays; only a
	 * blank entry is dropped.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void doesNotTrustAMissingEntry() throws Throwable {
		String missing = temporaryDirectory.resolve("missing").toString();
		String existing = temporaryDirectory.toString();

		Assertions.assertEquals(missing + File.pathSeparator + existing,
				callHelper("filterClassPath", new Class<?>[] { String.class, Set.class },
						missing + File.pathSeparator + " " + File.pathSeparator + existing, Set.of()));
	}

	/**
	 * A class in a jar is trusted when the jar itself is a trusted source.
	 *
	 * @throws Throwable if the jar cannot be located or the helper fails
	 */
	@Test
	void trustsAJarEntryThatIsATrustedSource() throws Throwable {
		Path jar = Path.of(FileUtils.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		java.net.URL inJar = FileUtils.class.getResource("FileUtils.class");

		Assertions.assertEquals(true,
				callHelper("isTrustedFrameworkLocation", new Class<?>[] { java.net.URL.class, String.class, Set.class },
						inJar, jar.toString(), Set.of(jar.toRealPath())));
	}

	/**
	 * A class file that does not exist is not trusted.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void doesNotTrustAClassFileItCannotFind() throws Throwable {
		java.net.URL missing = temporaryDirectory.resolve("Missing.class").toUri().toURL();

		Assertions.assertEquals(false,
				callHelper("isTrustedFrameworkLocation", new Class<?>[] { java.net.URL.class, String.class, Set.class },
						missing, temporaryDirectory.resolve("untrusted").toString(),
						Set.of(temporaryDirectory.toRealPath())));
	}

	/**
	 * A class file is trusted only for lying inside a trusted folder, never for
	 * being a trusted source itself.
	 *
	 * @throws Throwable if the file cannot be written or the helper fails
	 */
	@Test
	void doesNotTrustAClassThatIsItselfATrustedFile() throws Throwable {
		Path classFile = Files.writeString(temporaryDirectory.resolve("A.class"), "bytes");

		Assertions.assertEquals(false,
				callHelper("isTrustedFrameworkLocation", new Class<?>[] { java.net.URL.class, String.class, Set.class },
						classFile.toUri().toURL(), temporaryDirectory.resolve("untrusted").toString(),
						Set.of(classFile.toRealPath())));
	}

	/**
	 * With no optional frameworks, only the frameworks Ares always ships are
	 * trusted, whichever form of the helper is asked.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void usesTheRequiredSourcesWhenNoOptionalOnesExist() throws Throwable {
		Set<Path> required = requiredTrustedFrameworkCodeSources();

		Assertions.assertFalse(required.isEmpty());
		Assertions.assertEquals(required, callHelper("effectiveTrustedFrameworkCodeSources",
				new Class<?>[] { String.class }, temporaryDirectory.toString()));
		Assertions.assertEquals(required,
				CustomCallgraphBuilder.effectiveTrustedFrameworkCodeSources(temporaryDirectory.toString(), Set.of()));
	}

	/**
	 * The supervised origins are the output folder and the project around it; an
	 * output folder that does not exist yet leaves only the project.
	 *
	 * @throws Throwable if the project cannot be written or the helper fails
	 */
	@Test
	void namesTheOutputAndTheProjectAsSupervisedOrigins() throws Throwable {
		Path project = Files.createDirectory(temporaryDirectory.resolve("supervised"));
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		Path output = project.resolve("target/classes");
		Class<?>[] types = { String.class };

		Assertions.assertEquals(Set.of(project.toRealPath()),
				callHelper("supervisedOriginRoots", types, output.toString()));
		Files.createDirectories(output);
		Assertions.assertEquals(Set.of(output.toRealPath(), project.toRealPath()),
				callHelper("supervisedOriginRoots", types, output + File.pathSeparator + " "));
	}

	/**
	 * An optional framework that is the supervised project itself is discarded, so
	 * only the required frameworks stay trusted.
	 *
	 * @throws Throwable if the project cannot be written
	 */
	@Test
	void discardsACandidateEqualToTheProject() throws Throwable {
		Path project = Files.createDirectory(temporaryDirectory.resolve("candidate"));
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		Path output = Files.createDirectories(project.resolve("target/classes"));

		Assertions.assertEquals(requiredTrustedFrameworkCodeSources(), CustomCallgraphBuilder
				.effectiveTrustedFrameworkCodeSources(output.toString(), Set.of(project.toRealPath())));
	}

	/**
	 * A framework class with no code source, such as a JDK class, contributes no
	 * trusted origin.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void skipsAFrameworkClassWithoutACodeSource() throws Throwable {
		Assertions.assertEquals(Set.of(), callHelper("trustedFrameworkCodeSources", new Class<?>[] { Class[].class },
				(Object) new Class<?>[] { String.class }));
		Assertions.assertEquals(Optional.empty(), callHelper("optionalFrameworkCodeSource",
				new Class<?>[] { String.class, ClassLoader.class }, "java.lang.String", getClass().getClassLoader()));
	}

	/**
	 * A framework class whose origin folder has been deleted contributes no trusted
	 * origin.
	 *
	 * @throws Throwable if the class cannot be compiled or loaded
	 */
	@Test
	void skipsAFrameworkClassWhoseOriginIsGone() throws Throwable {
		Path origin = compileInto(temporaryDirectory.resolve("gone"), testClassesPath(),
				java.util.Map.of("T.java", "package p; public class T {}"));
		Class<?> loaded;
		try (java.net.URLClassLoader loader = new java.net.URLClassLoader(new java.net.URL[] { origin.toUri().toURL() },
				null)) {
			loaded = Class.forName("p.T", false, loader);
		}
		FileUtils.deleteDirectory(origin.toFile());

		Assertions.assertEquals(Set.of(), callHelper("trustedFrameworkCodeSources", new Class<?>[] { Class[].class },
				(Object) new Class<?>[] { loaded }));
	}

	/**
	 * Returns the compiled test classes as a class path.
	 *
	 * @return the class path
	 */
	private static String testClassesPath() {
		return de.tum.cit.ase.ares.testutilities.JavacFixtures.testClasses().toString();
	}

	/**
	 * The fingerprint is SHA-256 written as lower-case hexadecimal text.
	 */
	@Test
	void hashesWithSha256InLowerCaseHex() {
		Assertions.assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
				CustomCallgraphBuilder.fingerprintAnalysisEntries(Set.of()));
	}

	/**
	 * An entry that does not exist cannot be fingerprinted and is refused with the
	 * reason attached.
	 */
	@Test
	void refusesAnEntryItCannotResolve() {
		String missing = temporaryDirectory.resolve("missing").toString();

		SecurityException refused = Assertions.assertThrows(SecurityException.class,
				() -> CustomCallgraphBuilder.fingerprintAnalysisEntries(Set.of(missing)));

		Assertions.assertEquals(Messages.localized("security.architecture.wala.fingerprint.failed"),
				refused.getMessage());
		Assertions.assertInstanceOf(IOException.class, refused.getCause());
	}

	/**
	 * A folder that cannot be listed, and a readable folder holding a file that
	 * cannot be read, are both refused.
	 *
	 * @throws IOException if the folders cannot be written
	 */
	@Test
	void reportsAnUnreadableEntry() throws IOException {
		Assumptions.assumeTrue(permissionsBite(temporaryDirectory), "needs POSIX permissions that apply");
		Path lockedFolder = Files.createDirectory(temporaryDirectory.resolve("lockedFolder"));
		Path openFolder = Files.createDirectory(temporaryDirectory.resolve("openFolder"));
		Path lockedFile = Files.writeString(openFolder.resolve("A.class"), "bytes");
		Files.setPosixFilePermissions(lockedFolder,
				java.nio.file.attribute.PosixFilePermissions.fromString("---------"));
		Files.setPosixFilePermissions(lockedFile, java.nio.file.attribute.PosixFilePermissions.fromString("---------"));
		try {
			for (Path entry : List.of(lockedFolder, openFolder)) {
				SecurityException refused = Assertions.assertThrows(SecurityException.class,
						() -> CustomCallgraphBuilder.fingerprintAnalysisEntries(Set.of(entry.toString())));
				Assertions.assertEquals(Messages.localized("security.architecture.wala.fingerprint.failed"),
						refused.getMessage());
			}
		} finally {
			Files.setPosixFilePermissions(lockedFolder,
					java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
			Files.setPosixFilePermissions(lockedFile,
					java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
		}
	}

	/**
	 * The dependency fingerprint is exactly the fingerprint of the one jar the
	 * class reaches. The class is compiled with javac, so no woven code adds
	 * further dependencies.
	 *
	 * @throws Exception if the jar cannot be located or the class not compiled
	 */
	@Test
	void fingerprintsTheReachableJarExactly() throws Exception {
		String commonsIo = Path.of(FileUtils.class.getProtectionDomain().getCodeSource().getLocation().toURI())
				.toString();
		Path classes = compileInto(temporaryDirectory.resolve("jarUser"), commonsIo,
				java.util.Map.of("JarUser.java", "package p; public class JarUser { public static void delete("
						+ "java.io.File file) throws java.io.IOException { org.apache.commons.io.FileUtils.forceDelete(file); } }"));
		JavaClasses user = new ClassFileImporter().importPath(classes);

		Assertions.assertEquals(CustomCallgraphBuilder.fingerprintAnalysisEntries(Set.of(commonsIo)),
				CustomCallgraphBuilder.dependencyFingerprint(user));
	}

	/**
	 * A jar entry stays in the widened class path, and a blank entry is dropped.
	 *
	 * @throws Throwable if the jar cannot be located or the helper fails
	 */
	@Test
	void skipsAnEntryThatIsNotAFolder() throws Throwable {
		String jar = Path.of(FileUtils.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();

		Assertions.assertEquals(List.of(jar), expanded(jar + File.pathSeparator + " "));
	}

	/**
	 * The walk follows a library into the libraries it uses itself: a class calling
	 * OpenCSV brings in Commons Lang, which OpenCSV calls.
	 *
	 * @throws Throwable if the fixture cannot be compiled or the helper fails
	 */
	@Test
	void followsADependencyOfADependency() throws Throwable {
		String openCsv = Path
				.of(com.opencsv.CSVParser.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
		String commonsLang = Path.of(
				org.apache.commons.lang3.StringUtils.class.getProtectionDomain().getCodeSource().getLocation().toURI())
				.toString();
		Path classes = compileInto(temporaryDirectory.resolve("csv"), openCsv, java.util.Map.of("UsesCsv.java",
				"package p; public class UsesCsv { public static Object parse() { return new com.opencsv.CSVParser(); } }"));

		Assertions.assertTrue(expanded(classes.toString()).contains(commonsLang));
	}

	/**
	 * Sets up a Maven project with an application module whose class uses a class
	 * of a library module, both compiled into their own output folders.
	 *
	 * @param name the project folder's name
	 * @return the project folder
	 * @throws IOException if the project cannot be written
	 */
	private Path projectWithLibraryModule(String name) throws IOException {
		Path project = Files.createDirectory(temporaryDirectory.resolve(name));
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		Path both = compileInto(project.resolve("compiled"), testClassesPath(),
				java.util.Map.of("User.java",
						"package p; public class User { public static Object use() { return new q.Dep(); } }",
						"Dep.java", "package q; public class Dep {}"));
		Path app = Files.createDirectories(project.resolve("app/target/classes/p"));
		Path lib = Files.createDirectories(project.resolve("lib/target/classes/q"));
		Files.move(both.resolve("p/User.class"), app.resolve("User.class"));
		Files.move(both.resolve("q/Dep.class"), lib.resolve("Dep.class"));
		FileUtils.deleteDirectory(both.toFile());
		return project;
	}

	/**
	 * A library class in a sibling module that cannot be read as a class stops the
	 * walk with a security error naming it.
	 *
	 * @throws Throwable if the project cannot be written
	 */
	@Test
	void reportsADependencyItCannotRead() throws Throwable {
		Path project = projectWithLibraryModule("unreadableDependency");
		Files.writeString(project.resolve("lib/target/classes/q/Dep.class"), "not a class");

		SecurityException refused = Assertions.assertThrows(SecurityException.class,
				() -> expanded(project.resolve("app/target/classes").toString()));

		Assertions.assertEquals(Messages.localized("security.architecture.wala.dependency.resolve.failed", "q.Dep"),
				refused.getMessage());
	}

	/**
	 * A class the project uses but that is on neither the running class path nor
	 * any output folder of the project cannot be loaded or run, so the walk skips
	 * it and completes instead of refusing the whole analysis.
	 *
	 * @throws Throwable if the project cannot be written
	 */
	@Test
	void skipsADependencyItCannotLocate() throws Throwable {
		Path project = projectWithLibraryModule("missingDependency");
		Files.delete(project.resolve("lib/target/classes/q/Dep.class"));

		Assertions.assertDoesNotThrow(() -> expanded(project.resolve("app/target/classes").toString()));
	}

	/**
	 * The output root of a class file is its earliest recognised marker, so a
	 * package folder that itself contains a later marker does not shorten or move
	 * the root.
	 *
	 * @throws Exception if the helper cannot be called
	 */
	@Test
	void outputRootOfChoosesTheEarliestMarkerInThePath() throws Exception {
		java.lang.reflect.Method method = CustomCallgraphBuilder.class.getDeclaredMethod("outputRootOf", Path.class);
		method.setAccessible(true);

		Path root = (Path) method.invoke(null, Path.of("/repo/build/classes/java/main/target/classes/pkg/C.class"));
		Path partialComponent = (Path) method.invoke(null,
				Path.of("/work/build/classes/java/main-backup/repo/target/classes/pkg/C.class"));

		Assertions.assertTrue(root.toString().replace('\\', '/').endsWith("/build/classes/java/main"));
		Assertions.assertTrue(partialComponent.toString().replace('\\', '/').endsWith("/repo/target/classes"));
	}

	/**
	 * A sibling-module helper the application reaches is located and hashed by the
	 * dependency fingerprint, so changing the helper's bytes changes the
	 * fingerprint and a clean verdict cannot be reused.
	 *
	 * @throws IOException if the reactor cannot be written or compiled
	 */
	@Test
	void changingASiblingModuleHelperChangesTheDependencyFingerprint() throws IOException {
		ReactorLayout layout = createReactorModules("fpReactor");
		Path helperModule = layout.helperModule();
		Path appModule = layout.appModule();
		Path helperOutput = layout.helperOutput();
		Path appOutput = layout.appOutput();
		javax.tools.JavaCompiler compiler = javax.tools.ToolProvider.getSystemJavaCompiler();
		Assertions.assertNotNull(compiler, "The fingerprint conformance test requires a JDK");
		Path helperSource = Files.writeString(helperModule.resolve("Helper.java"), """
				package external.module;
				public final class Helper {
				  public static int value() {
				    return 1;
				  }
				}
				""");
		Path appSource = Files.writeString(appModule.resolve("Entry.java"), """
				package student.entry;
				public final class Entry {
				  public static int use() {
				    return external.module.Helper.value();
				  }
				}
				""");
		Assertions.assertEquals(0,
				compiler.run(null, null, null, "-d", helperOutput.toString(), helperSource.toString()));
		Assertions.assertEquals(0, compiler.run(null, null, null, "-classpath", helperOutput.toString(), "-d",
				appOutput.toString(), appSource.toString()));
		JavaClasses appClasses = new ClassFileImporter().importPath(appOutput.resolve(Path.of("student", "entry")));
		String before = CustomCallgraphBuilder.dependencyFingerprint(appClasses);
		Files.writeString(helperSource, """
				package external.module;
				public final class Helper {
				  public static int value() {
				    return 2;
				  }
				}
				""");
		Assertions.assertEquals(0,
				compiler.run(null, null, null, "-d", helperOutput.toString(), helperSource.toString()));

		String after = CustomCallgraphBuilder.dependencyFingerprint(appClasses);

		Assertions.assertNotEquals(before, after);
	}

	/**
	 * A class location that is neither a file nor a jar, a file address that is not
	 * valid, and a file too shallow for its class name give no class path entry.
	 *
	 * @throws Throwable if the file cannot be written or the helper fails
	 */
	@Test
	void leavesAnUnsupportedLocationUnresolved() throws Throwable {
		Class<?>[] types = { java.net.URL.class, String.class };
		Path shallow = Files.writeString(temporaryDirectory.resolve("A.class"), "bytes");
		String deepName = "a.".repeat(64) + "A";

		Assertions.assertEquals(Optional.empty(),
				callHelper("classpathEntryFor", types, new java.net.URL("http://example.invalid/p/A.class"), "p.A"));
		Assertions.assertEquals(Optional.empty(),
				callHelper("classpathEntryFor", types, new java.net.URL("file:/tmp/%zz.class"), "p.A"));
		Assertions.assertEquals(Optional.empty(),
				callHelper("classpathEntryFor", types, shallow.toUri().toURL(), deepName));
	}

	/**
	 * No package prefix narrows the entry points for a missing class path, an
	 * output root itself or a folder outside one; a package folder gives its prefix
	 * with or without a trailing slash.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void keepsNoPackagePrefixForARootOrAnUnknownPath() throws Throwable {
		Assumptions.assumeTrue(File.separatorChar == '/', "needs '/' as the name separator");
		Class<?>[] types = { String.class };

		Assertions.assertNull(callHelper("derivePackagePrefix", types, (Object) null));
		Assertions.assertNull(callHelper("derivePackagePrefix", types, "x/target/classes/"));
		Assertions.assertNull(callHelper("derivePackagePrefix", types, "x/other"));
		Assertions.assertEquals("Lp/q/", callHelper("derivePackagePrefix", types, "x/target/classes/p/q"));
		Assertions.assertEquals("Lp/q/", callHelper("derivePackagePrefix", types, "x/target/classes/p/q/"));
	}
	// ----------------------------------------------------------------
	// Builder instances, the opaque JDK selector and the subclass list
	// ----------------------------------------------------------------

	/** The compiled folder holding the two classes of the subclass test. */
	private static final String SUBCLASS_FIXTURE_CLASSPATH = "target/test-classes/de/tum/cit/ase/ares/api/architecture/java/wala/subclassfixture";

	/** The binary name of the fixture class with one direct subclass. */
	private static final String BASE = "de.tum.cit.ase.ares.api.architecture.java.wala.subclassfixture.Base";

	/** The binary name of the fixture's direct subclass. */
	private static final String SUB = "de.tum.cit.ase.ares.api.architecture.java.wala.subclassfixture.Sub";

	/**
	 * Calls the builder's private resolver for a class name.
	 *
	 * @param builder  the builder
	 * @param typeName the binary class name
	 * @return the resolved class, if any
	 * @throws ReflectiveOperationException if the resolver cannot be called
	 */
	@SuppressWarnings("unchecked")
	private static Optional<JavaClass> resolve(CustomCallgraphBuilder builder, String typeName)
			throws ReflectiveOperationException {
		Method method = CustomCallgraphBuilder.class.getDeclaredMethod("tryResolve", String.class);
		method.setAccessible(true);
		return (Optional<JavaClass>) method.invoke(builder, typeName);
	}

	/**
	 * The builder lists the direct subclasses of a class, and none for a class
	 * without one, for a name WALA has never seen, or for a name WALA knows but the
	 * analysed classes lack. Its resolver finds a class on the running class path,
	 * but not the one class it is told to ignore, nor a JDK class.
	 *
	 * @throws ReflectiveOperationException if the resolver cannot be called
	 */
	@Test
	void listsTheDirectSubclassesOfAClass() throws ReflectiveOperationException {
		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(SUBCLASS_FIXTURE_CLASSPATH);
		TypeReference.findOrCreate(ClassLoaderReference.Application,
				com.ibm.wala.types.TypeName.findOrCreate("Lno/such/InternedType"));

		Assertions.assertEquals(Set.of(SUB), builder.getImmediateSubclasses(BASE).stream().map(JavaClass::getName)
				.collect(java.util.stream.Collectors.toSet()));
		Assertions.assertTrue(builder.getImmediateSubclasses(SUB).isEmpty());
		Assertions.assertTrue(builder.getImmediateSubclasses("no.such.Type").isEmpty());
		Assertions.assertTrue(builder.getImmediateSubclasses("no.such.InternedType").isEmpty());
		Assertions.assertEquals(BASE, resolve(builder, BASE).orElseThrow().getName());
		Assertions.assertTrue(resolve(builder,
				"de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemAdviceDefinitions")
						.isEmpty());
		Assertions.assertTrue(resolve(builder, "java.lang.String").isEmpty());
	}

	/**
	 * A builder analyses only the class path it was built for: another one is
	 * refused, and a failure while building the graph is refused with its cause
	 * attached.
	 */
	@Test
	void refusesASecondClassPathAndChainsABuildFailure() {
		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(FIXTURE_CLASSPATH);
		IllegalStateException failure = new IllegalStateException("simulated");

		SecurityException otherPath = Assertions.assertThrows(SecurityException.class,
				() -> builder.buildCallGraph(PARALLEL_STREAM_FIXTURE_CLASSPATH));
		SecurityException failed;
		try (org.mockito.MockedStatic<ReachabilityChecker> checker = org.mockito.Mockito
				.mockStatic(ReachabilityChecker.class)) {
			checker.when(() -> ReachabilityChecker.getEntryPointsFromStudentSubmission(
					org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenThrow(failure);
			failed = Assertions.assertThrows(SecurityException.class, () -> builder.buildCallGraph(FIXTURE_CLASSPATH));
		}

		Assertions.assertEquals(Messages.localized("security.architecture.build.call.graph.error"),
				otherPath.getMessage());
		Assertions.assertNull(otherPath.getCause());
		Assertions.assertEquals(Messages.localized("security.architecture.build.call.graph.error"),
				failed.getMessage());
		Assertions.assertSame(failure, failed.getCause());
	}

	/**
	 * A second request returns the graph built for the first, and a JDK method the
	 * analysed class calls is kept as a node without a body.
	 *
	 * @throws IOException if the class cannot be compiled
	 */
	@Test
	void returnsTheSameGraphOnASecondCall() throws IOException {
		Path classes = compileInto(temporaryDirectory.resolve("one"), testClassesPath(), java.util.Map.of("One.java",
				"package p; public class One { public static boolean run() { return new java.io.File(\"x\").delete(); } }"));
		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(classes.toString());

		com.ibm.wala.ipa.callgraph.CallGraph graph = builder.buildCallGraph(classes.toString());

		Assertions.assertSame(graph, builder.buildCallGraph(classes.toString()));
		Assertions
				.assertTrue(
						java.util.stream.StreamSupport.stream(graph.spliterator(), false)
								.filter(node -> node.getMethod().getSignature().startsWith("java.io.File.delete()"))
								.anyMatch(node -> node
										.getMethod() instanceof com.ibm.wala.ipa.summaries.SummarizedMethod),
						"the JDK method must be a node without a body");
	}

	/**
	 * Compiles a plain class in package {@code p} and, beside it in the same class
	 * folder, a library class in package {@code lib} that loads a class by name, as
	 * a whole class path holds a student class beside its libraries.
	 *
	 * @param name the name of the class folder
	 * @return the class folder
	 * @throws IOException if the classes cannot be compiled
	 */
	private Path compilePlainClassBesideALibraryLoader(String name) throws IOException {
		return compileInto(temporaryDirectory.resolve(name), testClassesPath(), java.util.Map.of("Plain.java",
				"package p; public class Plain { public static int twice(int value) { return 2 * value; } }",
				"Loader.java",
				"package lib; public class Loader { public static Class<?> load(String name) throws Exception { return Class.forName(name); } }"));
	}

	/**
	 * The class-loading rule this test class checks the narrowed entry points with.
	 *
	 * @return the rule
	 */
	private static WalaRule classLoadingRule() {
		return new WalaRule("Manipulates the loading of classes",
				Set.of("java.lang.Class.forName(Ljava/lang/String;)"));
	}

	/**
	 * With the supervised package named, a library's own class loading on the same
	 * class path is not blamed on the plain student class, while the same call is
	 * refused when its class lies inside the named package. Without a package the
	 * folder names none, so every class is an entry point and the call is refused.
	 *
	 * @throws IOException if the classes cannot be compiled
	 */
	@Test
	void narrowsEntryPointsToTheNamedPackage() throws IOException {
		Path classes = compilePlainClassBesideALibraryLoader("narrowed");
		String classPath = classes.toString();

		Assertions.assertDoesNotThrow(
				() -> classLoadingRule().check(new CustomCallgraphBuilder(classPath).buildCallGraph(classPath, "p")));
		Assertions.assertThrows(AssertionError.class,
				() -> classLoadingRule().check(new CustomCallgraphBuilder(classPath).buildCallGraph(classPath, "lib")));
		Assertions.assertThrows(AssertionError.class,
				() -> classLoadingRule().check(new CustomCallgraphBuilder(classPath).buildCallGraph(classPath)));
	}

	/**
	 * A missing or blank supervised package is refused rather than read as no
	 * narrowing at all.
	 *
	 * @throws IOException if the classes cannot be compiled
	 */
	@Test
	void refusesAMissingOrBlankPackage() throws IOException {
		String classPath = compilePlainClassBesideALibraryLoader("blank").toString();
		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(classPath);

		SecurityException missing = Assertions.assertThrows(SecurityException.class,
				() -> builder.buildCallGraph(classPath, null));
		SecurityException blank = Assertions.assertThrows(SecurityException.class,
				() -> builder.buildCallGraph(classPath, " "));

		Assertions.assertEquals(Messages.localized("security.architecture.scope.missing"), missing.getMessage());
		Assertions.assertEquals(Messages.localized("security.architecture.scope.missing"), blank.getMessage());
	}

	/**
	 * A graph built for one package is handed out again for that package, and
	 * refused for another, whose entry points it does not have.
	 *
	 * @throws IOException if the classes cannot be compiled
	 */
	@Test
	void refusesTheCachedGraphForOtherEntryPoints() throws IOException {
		String classPath = compilePlainClassBesideALibraryLoader("cached").toString();
		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(classPath);
		com.ibm.wala.ipa.callgraph.CallGraph graph = builder.buildCallGraph(classPath, "p");

		SecurityException refused = Assertions.assertThrows(SecurityException.class,
				() -> builder.buildCallGraph(classPath, "lib"));

		Assertions.assertSame(graph, builder.buildCallGraph(classPath, "p"));
		Assertions.assertEquals(Messages.localized("security.architecture.build.call.graph.error"),
				refused.getMessage());
	}

	/**
	 * A class path that disappeared after the builder was made is refused before
	 * any analysis starts.
	 *
	 * @throws IOException if the folder cannot be made or removed
	 */
	@Test
	void refusesAClassPathThatVanished() throws IOException {
		Path folder = Files.createDirectory(temporaryDirectory.resolve("vanishing"));
		CustomCallgraphBuilder builder = new CustomCallgraphBuilder(folder.toString());
		Files.delete(folder);

		SecurityException refused = Assertions.assertThrows(SecurityException.class,
				() -> builder.buildCallGraph(folder.toString()));

		Assertions.assertEquals(Messages.localized("security.architecture.build.call.graph.error"),
				refused.getMessage());
		Assertions.assertNull(refused.getCause());
	}

	/**
	 * The temporary-file call that is summarised whatever loader its target has.
	 */
	private static final com.ibm.wala.types.MethodReference CREATE_TEMP_FILE = com.ibm.wala.types.MethodReference
			.findOrCreate(TypeReference.findOrCreate(ClassLoaderReference.Primordial, "Ljava/io/File"),
					"createTempFile", "(Ljava/lang/String;Ljava/lang/String;)Ljava/io/File;");

	/** An ordinary call that is summarised only when its target is a JDK method. */
	private static final com.ibm.wala.types.MethodReference ORDINARY = com.ibm.wala.types.MethodReference
			.findOrCreate(TypeReference.findOrCreate(ClassLoaderReference.Application, "Lp/Helper"), "help", "()V");

	/**
	 * Builds the builder's selector that keeps JDK methods as nodes without a body,
	 * around the given selector and hierarchy.
	 *
	 * @param delegate  the selector it asks first
	 * @param hierarchy the hierarchy it falls back to
	 * @return the selector
	 * @throws ReflectiveOperationException if the selector cannot be built
	 */
	private static com.ibm.wala.ipa.callgraph.MethodTargetSelector opaqueSelector(
			com.ibm.wala.ipa.callgraph.MethodTargetSelector delegate, ClassHierarchy hierarchy)
			throws ReflectiveOperationException {
		java.lang.reflect.Constructor<?> constructor = Class
				.forName(CustomCallgraphBuilder.class.getName() + "$JdkOpaqueMethodTargetSelector")
				.getDeclaredConstructor(com.ibm.wala.ipa.callgraph.MethodTargetSelector.class, ClassHierarchy.class);
		constructor.setAccessible(true);
		return (com.ibm.wala.ipa.callgraph.MethodTargetSelector) constructor.newInstance(delegate, hierarchy);
	}

	/**
	 * Builds a call site of the given method.
	 *
	 * @param target the called method
	 * @return the call site
	 */
	private static com.ibm.wala.classLoader.CallSiteReference site(com.ibm.wala.types.MethodReference target) {
		return com.ibm.wala.classLoader.CallSiteReference.make(0, target,
				com.ibm.wala.shrike.shrikeBT.IInvokeInstruction.Dispatch.STATIC);
	}

	/**
	 * Builds a static method with the given reference, declared by a class of the
	 * given loader.
	 *
	 * @param reference the method's reference
	 * @param loader    the loader of its class
	 * @return the method
	 */
	private static com.ibm.wala.classLoader.IMethod method(com.ibm.wala.types.MethodReference reference,
			ClassLoaderReference loader) {
		com.ibm.wala.classLoader.IMethod method = org.mockito.Mockito.mock(com.ibm.wala.classLoader.IMethod.class);
		com.ibm.wala.classLoader.IClass declaring = org.mockito.Mockito.mock(com.ibm.wala.classLoader.IClass.class);
		com.ibm.wala.classLoader.IClassLoader classLoader = org.mockito.Mockito
				.mock(com.ibm.wala.classLoader.IClassLoader.class);
		org.mockito.Mockito.when(method.getReference()).thenReturn(reference);
		org.mockito.Mockito.when(method.isStatic()).thenReturn(true);
		org.mockito.Mockito.when(method.getDeclaringClass()).thenReturn(declaring);
		org.mockito.Mockito.when(declaring.getClassLoader()).thenReturn(classLoader);
		org.mockito.Mockito.when(classLoader.getReference()).thenReturn(loader);
		return method;
	}

	/**
	 * Builds a selector whose wrapped selector always answers with the given
	 * method.
	 *
	 * @param target the method the wrapped selector answers with
	 * @return the selector
	 * @throws ReflectiveOperationException if the selector cannot be built
	 */
	private static com.ibm.wala.ipa.callgraph.MethodTargetSelector answering(com.ibm.wala.classLoader.IMethod target)
			throws ReflectiveOperationException {
		com.ibm.wala.ipa.callgraph.MethodTargetSelector delegate = org.mockito.Mockito
				.mock(com.ibm.wala.ipa.callgraph.MethodTargetSelector.class);
		org.mockito.Mockito.when(delegate.getCalleeTarget(org.mockito.ArgumentMatchers.any(),
				org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(target);
		return opaqueSelector(delegate, org.mockito.Mockito.mock(ClassHierarchy.class));
	}

	/**
	 * The temporary-file call becomes a static node without a body even when its
	 * target is not a JDK method, and the same stand-in is reused for it.
	 *
	 * @throws ReflectiveOperationException if the selector cannot be built
	 */
	@Test
	void summarisesTheTemporaryFileCallOnce() throws ReflectiveOperationException {
		com.ibm.wala.classLoader.IMethod target = method(CREATE_TEMP_FILE, ClassLoaderReference.Application);
		com.ibm.wala.ipa.callgraph.MethodTargetSelector selector = answering(target);

		com.ibm.wala.classLoader.IMethod first = selector.getCalleeTarget(null, site(CREATE_TEMP_FILE), null);

		Assertions.assertInstanceOf(com.ibm.wala.ipa.summaries.SummarizedMethod.class, first);
		Assertions.assertTrue(first.isStatic());
		Assertions.assertSame(first, selector.getCalleeTarget(null, site(CREATE_TEMP_FILE), null));
	}

	/**
	 * An ordinary call keeps an application method as it is and turns a JDK method
	 * into a node without a body.
	 *
	 * @throws ReflectiveOperationException if the selector cannot be built
	 */
	@Test
	void summarisesOnlyAJdkTarget() throws ReflectiveOperationException {
		com.ibm.wala.classLoader.IMethod application = method(ORDINARY, ClassLoaderReference.Application);
		com.ibm.wala.classLoader.IMethod jdk = method(ORDINARY, ClassLoaderReference.Primordial);

		Assertions.assertSame(application, answering(application).getCalleeTarget(null, site(ORDINARY), null));
		Assertions.assertInstanceOf(com.ibm.wala.ipa.summaries.SummarizedMethod.class,
				answering(jdk).getCalleeTarget(null, site(ORDINARY), null));
	}

	/**
	 * When the wrapped selector finds no target, the declared target from the
	 * hierarchy is used, and without one there is no target.
	 *
	 * @throws ReflectiveOperationException if the selector cannot be built
	 */
	@Test
	void fallsBackToTheDeclaredTarget() throws ReflectiveOperationException {
		com.ibm.wala.classLoader.IMethod declared = method(ORDINARY, ClassLoaderReference.Application);
		com.ibm.wala.ipa.callgraph.MethodTargetSelector delegate = org.mockito.Mockito
				.mock(com.ibm.wala.ipa.callgraph.MethodTargetSelector.class);
		ClassHierarchy withTarget = org.mockito.Mockito.mock(ClassHierarchy.class);
		org.mockito.Mockito.when(withTarget.resolveMethod(ORDINARY)).thenReturn(declared);

		Assertions.assertSame(declared,
				opaqueSelector(delegate, withTarget).getCalleeTarget(null, site(ORDINARY), null));
		Assertions.assertNull(opaqueSelector(delegate, org.mockito.Mockito.mock(ClassHierarchy.class))
				.getCalleeTarget(null, site(ORDINARY), null));
	}

	/**
	 * Without a pom.xml or Gradle settings file above an output folder, the project
	 * is the folder holding that output, never the root of the file system.
	 *
	 * @param outputFolder the output folder of the build tool
	 * @throws Throwable if the helper fails
	 */
	@ParameterizedTest
	@ValueSource(strings = { "target/classes", "target/test-classes", "build/classes/java/main",
			"build/classes/java/test" })
	void staysInTheModuleWithoutAProjectFile(String outputFolder) throws Throwable {
		Path module = Files.createDirectories(temporaryDirectory.resolve("loose"));
		Path output = Files.createDirectories(module.resolve(outputFolder));
		Assumptions.assumeTrue(output.getRoot() != null && java.util.stream.Stream.iterate(output, Path::getParent)
				.takeWhile(java.util.Objects::nonNull)
				.noneMatch(path -> java.util.stream.Stream.of("pom.xml", "settings.gradle", "settings.gradle.kts")
						.anyMatch(marker -> Files.isRegularFile(path.resolve(marker)))),
				"a folder above the temporary folder holds a project");

		Assertions.assertEquals(module, callHelper("containingProjectRoot", new Class<?>[] { Path.class }, output));
	}

	/**
	 * The search for the project around an output folder stops at the outermost
	 * folder of a nested build.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void findsTheOutermostFolderOfANestedBuild() throws Throwable {
		Path parent = Files.createDirectories(temporaryDirectory.resolve("parent"));
		Files.writeString(parent.resolve("settings.gradle"), "");
		Path module = Files.createDirectories(parent.resolve("module"));
		Files.writeString(module.resolve("pom.xml"), "<project/>");
		Path output = Files.createDirectories(module.resolve("target/classes"));

		Assertions.assertEquals(parent, callHelper("containingProjectRoot", new Class<?>[] { Path.class }, output));
	}

	/**
	 * A class path with an existing entry is accepted even when it also holds blank
	 * entries, and one with only blank entries is refused.
	 *
	 * @throws Throwable if the helper fails unexpectedly
	 */
	@Test
	void ignoresBlankEntriesWhenCheckingTheClassPath() throws Throwable {
		Class<?>[] types = { String.class };
		String blanks = " " + File.pathSeparator + File.pathSeparator;

		Assertions.assertDoesNotThrow(
				() -> callHelper("validateClassPath", types, blanks + temporaryDirectory.toString()));
		Assertions.assertThrows(SecurityException.class, () -> callHelper("validateClassPath", types, blanks));
	}

	/**
	 * Names the class folder of a new Maven project, in which the classes of the
	 * folder may use each other.
	 *
	 * @param name the project folder's name
	 * @return the class folder, not created yet
	 * @throws IOException if the project cannot be written
	 */
	private Path mavenOutput(String name) throws IOException {
		Path project = Files.createDirectories(temporaryDirectory.resolve(name));
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		return project.resolve("target/classes");
	}

	/**
	 * Builds a two-module Maven reactor in a new folder: a reactor with its own
	 * project file, and a helper and an app module, each with a project file and an
	 * empty class folder.
	 *
	 * @param reactorName the reactor folder's name
	 * @return the two module folders and their class folders
	 * @throws IOException if the reactor cannot be written
	 */
	private ReactorLayout createReactorModules(String reactorName) throws IOException {
		Path reactor = Files.createDirectory(temporaryDirectory.resolve(reactorName));
		Files.writeString(reactor.resolve("pom.xml"), "<project/>");
		Path helperModule = Files.createDirectories(reactor.resolve("helper"));
		Path appModule = Files.createDirectories(reactor.resolve("app"));
		Files.writeString(helperModule.resolve("pom.xml"), "<project/>");
		Files.writeString(appModule.resolve("pom.xml"), "<project/>");
		Path helperOutput = Files.createDirectories(helperModule.resolve(Path.of("target", "classes")));
		Path appOutput = Files.createDirectories(appModule.resolve(Path.of("target", "classes")));
		return new ReactorLayout(helperModule, appModule, helperOutput, appOutput);
	}

	/**
	 * The folders of a two-module reactor that a test compiles into.
	 *
	 * @param helperModule the helper module's folder
	 * @param appModule    the app module's folder
	 * @param helperOutput the helper module's class folder
	 * @param appOutput    the app module's class folder
	 */
	private record ReactorLayout(Path helperModule, Path appModule, Path helperOutput, Path appOutput) {
	}

	/**
	 * Compiles a harmless student class beside the given one, both in package
	 * {@code p}, and a library class in package {@code lib} that deletes a file.
	 *
	 * @param problemClass the source of the class {@code P}, without its package
	 * @return the class folder
	 * @throws IOException if the classes cannot be compiled
	 */
	private Path compileMixedSubmission(String problemClass) throws IOException {
		return compileInto(mavenOutput("mixed"), testClassesPath(), java.util.Map.of("Plain.java",
				"package p; public class Plain { public static int twice(int value) { return 2 * value; } }", "P.java",
				"package p; " + problemClass, "Remover.java",
				"package lib; public class Remover { public static void remove() { new java.io.File(\"x\").delete(); } }"));
	}

	/**
	 * Checks the calls of package {@code p} for a deleted file, through the call
	 * graph alone.
	 *
	 * @param classes the class folder
	 */
	private static void checkForDeletedFiles(Path classes) {
		String classPath = classes.toString();
		new WalaRule("Accesses file system", Set.of("java.io.File.delete()"))
				.check(new CustomCallgraphBuilder(classPath).buildCallGraph(classPath, "p"));
	}

	/**
	 * A submission of an ordinary class and one that extends a class the analysis
	 * leaves out, or that is abstract, is followed into a library: the forbidden
	 * call there is found and blamed on the problem class. The same class without
	 * the call passes.
	 *
	 * @param source the class, with {@code CALL} where it calls the library
	 * @throws IOException if the classes cannot be compiled
	 */
	@ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {
			"public class P extends java.util.ArrayList<String> { void go() { CALL } }",
			"public class P extends java.util.NoSuchElementException { void go() { CALL } }",
			"public abstract class P { abstract int area(); void go() { CALL } }",
			"public abstract class P { P() { CALL } abstract int area(); }",
			"public abstract class P extends java.util.AbstractList<String> { void go() { CALL } }" })
	void findsAForbiddenCallBesideAnOrdinaryClass(String source) throws IOException {
		Path harmful = compileMixedSubmission(source.replace("CALL", "lib.Remover.remove();"));
		AssertionError finding = Assertions.assertThrows(AssertionError.class, () -> checkForDeletedFiles(harmful));
		Assertions.assertTrue(finding.getMessage().contains("java.io.File.delete()"), finding.getMessage());
		Assertions.assertTrue(finding.getMessage().contains("p.P."), finding.getMessage());

		FileUtils.deleteDirectory(harmful.toFile());
		Path harmless = compileMixedSubmission(source.replace("CALL", ""));
		Assertions.assertDoesNotThrow(() -> checkForDeletedFiles(harmless));
	}

	/**
	 * A submission of one abstract class alone has entry points, so it is judged
	 * rather than refused as empty.
	 *
	 * @throws IOException if the class cannot be compiled
	 */
	@Test
	void judgesAnAbstractClassAlone() throws IOException {
		Path classes = compileInto(temporaryDirectory.resolve("abstract"), testClassesPath(), java.util.Map.of("P.java",
				"package p; public abstract class P { abstract int area(); int twice() { return 2 * area(); } }"));

		Assertions.assertDoesNotThrow(() -> checkForDeletedFiles(classes));
	}

	/**
	 * A class kept although its superclass is left out cannot prove that it does
	 * not inherit a forbidden method, so a call on it is refused as unclassified,
	 * even against a class the analysis leaves out as well.
	 *
	 * @throws IOException if the classes cannot be compiled
	 */
	@Test
	void doesNotTrustAHierarchyWithAMissingSuperclass() throws IOException {
		Path classes = compileInto(mavenOutput("inherited"), testClassesPath(), java.util.Map.of("Base.java",
				"package p; public class Base extends java.util.ArrayList<String> { }", "Sub.java",
				"package p; public class Sub extends Base { }", "User.java",
				"package p; public class User { static Object use(Sub sub) { return sub.parallelStream(); } }"));
		String classPath = classes.toString();
		com.ibm.wala.ipa.cha.IClassHierarchy hierarchy = new CustomCallgraphBuilder(classPath).buildCallGraph(classPath)
				.getClassHierarchy();
		com.tngtech.archunit.core.domain.JavaAccess<?> call = new ClassFileImporter().importPath(classes).get("p.User")
				.getAccessesFromSelf().stream().filter(access -> access.getTarget().getName().equals("parallelStream"))
				.findFirst().orElseThrow();

		for (String forbidden : List.of("java.util.Collection.parallelStream()", "java.io.File.parallelStream()")) {
			SecurityException refusal = Assertions.assertThrows(SecurityException.class,
					() -> WalaRule.matchesInheritedTarget(call, forbidden, hierarchy));
			Assertions
					.assertEquals(Messages.localized("security.architecture.wala.inherited.target.hierarchy.incomplete",
							"p.Sub", forbidden.substring(0, forbidden.lastIndexOf('.'))), refusal.getMessage());
		}
	}
}
