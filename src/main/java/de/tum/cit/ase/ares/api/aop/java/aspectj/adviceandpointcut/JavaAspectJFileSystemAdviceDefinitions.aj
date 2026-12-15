package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

//<editor-fold desc="imports">
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.lang.reflect.Array;
import java.lang.reflect.InaccessibleObjectException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.channels.Channel;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.jar.JarFile;

import javax.annotation.Nullable;
import javax.annotation.Nonnull;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
//</editor-fold>

@SuppressWarnings("AopLanguageInspection")
public aspect JavaAspectJFileSystemAdviceDefinitions extends JavaAspectJAbstractAdviceDefinitions {

	// <editor-fold desc="Constants">

	/**
	 * Gives the place of a named field among the declared fields sorted by name,
	 * the order the advice reads them in. Looking the place up by name avoids
	 * fixed numbers that shift across JDK versions. A missing field is refused
	 * rather than read as place 0, which would check the wrong field.
	 */
	private static int findFieldIndex(Class<?> clazz, String fieldName) {
		java.lang.reflect.Field[] fields = declaredFieldsInNameOrder(clazz);
		for (int i = 0; i < fields.length; i++) {
			if (fieldName.equals(fields[i].getName())) {
				return i;
			}
		}
		throw new SecurityException(localize("security.instrumentation.field.not.found", fieldName, clazz.getName()));
	}

	/**
	 * Map of methods with attribute index exceptions for file system ignore logic.
	 * <p>
	 * Description: Specifies for certain methods which attribute index should be
	 * exempted from ignore rules during file system checks. Entries cover
	 * {@link java.io.File} mutating methods (delete, deleteOnExit, createNewFile)
	 * where only the {@code path} field is relevant, and
	 * {@link ProcessBuilder#start()} / {@link ProcessBuilder#startPipeline()} where
	 * only the {@code command} field carries the executable path.
	 */
	@Nonnull
	private static final Map<String, IgnoreValues> FILE_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT = Map.ofEntries(
			Map.entry("java.io.File.delete", IgnoreValues.allExcept(findFieldIndex(java.io.File.class, "path"))),
			Map.entry("java.io.File.deleteOnExit", IgnoreValues.allExcept(findFieldIndex(java.io.File.class, "path"))),
			Map.entry("java.io.File.createNewFile", IgnoreValues.allExcept(findFieldIndex(java.io.File.class, "path"))),
			// ProcessBuilder.start - only check command field, resolved by name
			Map.entry("java.lang.ProcessBuilder.start",
					IgnoreValues.allExcept(findFieldIndex(ProcessBuilder.class, "command"))),
			Map.entry("java.lang.ProcessBuilder.startPipeline",
					IgnoreValues.allExcept(findFieldIndex(ProcessBuilder.class, "command"))));

	/**
	 * Map of methods with parameter index exceptions for file system ignore logic.
	 * <p>
	 * Description: Specifies for certain methods which parameter index should be
	 * exempted from ignore rules during file system checks. For a method like
	 * Files.writeString, only the first parameter (the Path) should be checked, not
	 * the content.
	 */
	@Nonnull
	private static final Map<String, IgnoreValues> FILE_SYSTEM_IGNORE_PARAMETERS_EXCEPT = Map.ofEntries(
			// createTempFile is absent on purpose: its overloads put a directory or a
			// name prefix at the same index, so checkTempFileCreationSpecialCase decides.
			// Files.writeString(Path path, CharSequence csq, OpenOption...) - only check
			// path (index 0)
			Map.entry("java.nio.file.Files.writeString", IgnoreValues.allExcept(0)),
			// Files.write(Path path, byte[] bytes, OpenOption...) - only check path (index
			// 0)
			Map.entry("java.nio.file.Files.write", IgnoreValues.allExcept(0)),
			// Files.readString(Path path, Charset cs) - only check path (index 0)
			Map.entry("java.nio.file.Files.readString", IgnoreValues.allExcept(0)),
			// Files.newDirectoryStream(Path dir, String glob) / (Path,
			// DirectoryStream.Filter) - only check dir (index 0); the glob/filter is not
			// a path and must not be treated as one.
			Map.entry("java.nio.file.Files.newDirectoryStream", IgnoreValues.allExcept(0)),
			// Runtime.exec(String[]) - only check command (index 0), not flags like "-c"
			Map.entry("java.lang.Runtime.exec", IgnoreValues.allExcept(0)),
			// RandomAccessFile(File|String file, String mode) - only check the file
			// (index 0); the mode string ("r"/"rw"/...) is not a path.
			Map.entry("java.io.RandomAccessFile.<init>", IgnoreValues.allExcept(0)),
			// DataOutputStream.writeUTF/writeChars/writeBytes(String) - the argument is
			// payload written to the wrapped stream, never a path.
			Map.entry("java.io.DataOutputStream.writeUTF", IgnoreValues.ALL),
			Map.entry("java.io.DataOutputStream.writeChars", IgnoreValues.ALL),
			Map.entry("java.io.DataOutputStream.writeBytes", IgnoreValues.ALL),
			// PrintStream(OutputStream|File|String, [boolean], [String charset]) - keep
			// only index 0 (the sink); a charset name like "UTF-8" is not a path.
			Map.entry("java.io.PrintStream.<init>", IgnoreValues.allExcept(0)),
			// Properties.store/storeToXML(OutputStream|Writer, String comments, [String
			// encoding]) - only the stream or writer (index 0) is written to; the comment
			// and the encoding are text, never a path.
			Map.entry("java.util.Properties.store", IgnoreValues.allExcept(0)),
			Map.entry("java.util.Properties.storeToXML", IgnoreValues.allExcept(0)),
			// FileSystemView.getChild(File dir, String name) and isParent(File dir, File
			// file) list dir; only dir is checked, the name is not a path and the file is
			// not listed.
			Map.entry("javax.swing.filechooser.FileSystemView.getChild", IgnoreValues.allExcept(0)),
			Map.entry("javax.swing.filechooser.FileSystemView.isParent", IgnoreValues.allExcept(0)));

	/**
	 * The JDK class whose subclasses share its argument rules. A call on a
	 * subclass of it, a student's own included, that has no rule of its own is
	 * read with the rule of the method it inherits, so a child name is never taken
	 * for a path.
	 */
	@Nonnull
	private static final String FILE_SYSTEM_VIEW = "javax.swing.filechooser.FileSystemView";

	/**
	 * The DataOutput methods whose only argument is text written into the output,
	 * never a path, on any class that implements DataOutput. The file written to is
	 * still checked through the receiver.
	 */
	@Nonnull
	private static final Set<String> DATA_OUTPUT_PAYLOAD_METHODS = Set.of("writeUTF", "writeChars", "writeBytes");

	/**
	 * Returns which arguments of a call are checked as paths. The exact rule wins;
	 * the text written by a DataOutput is never one; a receiver whose class
	 * extends FileSystemView falls back to that class's rule, found by comparing
	 * class names, so no desktop class is loaded.
	 *
	 * @param methodKey  the called method as declaring type and name
	 * @param methodName the called method's name
	 * @param instance   the receiver, or {@code null} for a static call
	 * @return the rule for the call's arguments
	 */
	@Nonnull
	private static IgnoreValues parameterIgnoreValues(@Nonnull String methodKey, @Nonnull String methodName,
			@Nullable Object instance) {
		@Nullable
		IgnoreValues exact = FILE_SYSTEM_IGNORE_PARAMETERS_EXCEPT.get(methodKey);
		if (exact != null) {
			return exact;
		}
		if (DATA_OUTPUT_PAYLOAD_METHODS.contains(methodName) && implementsByName(instance, "java.io.DataOutput")) {
			return IgnoreValues.ALL;
		}
		if (instance == null || !extendsFileSystemView(instance.getClass())) {
			return IgnoreValues.NONE;
		}
		return FILE_SYSTEM_IGNORE_PARAMETERS_EXCEPT.getOrDefault(FILE_SYSTEM_VIEW + "." + methodName,
				IgnoreValues.NONE);
	}

	/**
	 * Tells whether a class is FileSystemView or extends it, by name, walking up
	 * the superclasses.
	 *
	 * @param type the receiver's class
	 * @return whether FileSystemView is among its classes
	 */
	private static boolean extendsFileSystemView(@Nonnull Class<?> type) {
		for (Class<?> current = type; current != null; current = current.getSuperclass()) {
			if (FILE_SYSTEM_VIEW.equals(current.getName())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Stand-in shown in the denial message for a {@code java.util.prefs.Preferences}
	 * operation, which has no path to report because the OS fixes the store's
	 * location.
	 */
	@Nonnull
	private static final String PREFERENCES_BACKING_STORE = "<java.util.prefs backing store>";

	/** Stands for a log file's generation number, a character no real path holds. */
	private static final char LOG_GENERATION = '\uE000';

	/** Stands for the unique number a log file pattern places with {@code %u}. */
	private static final char LOG_UNIQUE = '\uE001';

	/**
	 * Stands for the unique number the JDK adds after a dot where the pattern
	 * places none, which it leaves out while the number is zero.
	 */
	private static final char LOG_UNIQUE_SUFFIX = '\uE002';

	/** What the JDK adds to a log file's name to name its lock file. */
	@Nonnull
	private static final String LOG_LOCK_SUFFIX = ".lck";

	/** The most log files a handler may keep for Ares to check each one. */
	private static final int MAX_LOG_FILES_CHECKED = 1000;

	/** The most streams, writers and channels followed from one destination. */
	private static final int MAX_WRAPPERS_FOLLOWED = 32;

	/**
	 * Returns whether the intercepted call targets the Java Preferences API. Its
	 * backing store sits where the operating system puts it, so the student passes
	 * no path and the key and value arguments must not be checked as paths. No
	 * policy can scope that store to a directory, so only an allow-list of all
	 * paths ("*") permits it.
	 *
	 * @param declaringTypeName the fully qualified type the called method belongs to
	 * @return true for any {@code java.util.prefs} type
	 */
	private static boolean isPreferencesBackingStore(@Nullable String declaringTypeName) {
		return declaringTypeName != null && declaringTypeName.startsWith("java.util.prefs.");
	}

	/**
	 * Returns whether the allow-list authorises every path, the only rule under
	 * which the unscopable Preferences backing store may be touched.
	 *
	 * @param allowedPaths the configured allow-list for the action, may be null
	 * @return true if the list contains the {@code "*"} wildcard
	 */
	private static boolean allowsAllPaths(@Nullable String[] allowedPaths) {
		if (allowedPaths == null) {
			return false;
		}
		for (String allowedPath : allowedPaths) {
			if ("*".equals(allowedPath)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Native-library file suffixes whose loads under {@code java.home} are JVM
	 * infrastructure rather than student file access.
	 */
	@Nonnull
	private static final List<String> NATIVE_LIBRARY_SUFFIXES = List.of(".dylib", ".jnilib", ".so", ".dll");

	/**
	 * The JDK class whose public static methods return the system properties as the
	 * JVM recorded them at start-up. Reading it needs the JVM argument
	 * {@code --add-exports java.base/jdk.internal.misc=ALL-UNNAMED}, and no agent.
	 */
	@Nonnull
	private static final String START_UP_PROPERTIES_CLASS = "jdk.internal.misc.VM";

	/**
	 * The JDK class that keeps the directory {@code File.createTempFile} writes to
	 * when no directory is given. On JDK 17 it copies {@code java.io.tmpdir} when
	 * first used, so Ares reads the copy rather than the property.
	 */
	@Nonnull
	private static final String JDK_FILE_TEMP_DIRECTORY_HOLDER = "java.io.File$TempDirectory";

	/**
	 * The system properties as this JVM started with them, which a later
	 * {@code System.setProperty} cannot change, or {@code null} if this JVM does not
	 * let Ares read them.
	 */
	@Nullable
	private static final Map<String, String> START_UP_PROPERTIES = readStartUpPropertiesOrNull();

	/**
	 * The Java installation as the JVM started with it, so changing
	 * {@code java.home} later cannot turn a student folder into a trusted one.
	 */
	@Nullable
	private static final String TRUSTED_JAVA_HOME = startUpProperty("java.home");

	/**
	 * The Maven repository as the JVM started with it, from {@code maven.repo.local}
	 * or else {@code ~/.m2/repository}. A value set after start-up is not trusted.
	 */
	@Nullable
	private static final String TRUSTED_MAVEN_REPOSITORY = resolveTrustedMavenRepository();

	/**
	 * The default temp directory as the JVM started with it, with links followed
	 * once when this aspect is first used and never again, so a link changed later
	 * cannot move it. {@code null} if it could not be determined.
	 */
	@Nullable
	private static final Path TRUSTED_DEFAULT_TEMP_DIRECTORY = resolveRealDirectory(startUpProperty("java.io.tmpdir"));

	/**
	 * The most links to nothing one path may lead through before Ares stops
	 * resolving it and refuses it, as a loop of links would never end.
	 */
	private static final int MAX_LINKS_FOLLOWED = 40;

	// </editor-fold>

	// <editor-fold desc="File system methods">

	// <editor-fold desc="Variable criteria methods">

	// <editor-fold desc="Forbidden handling">

	/**
	 * Tells whether a path lies outside every allowed path. No allow-list allows
	 * nothing; {@code *} allows everything. Links are followed before any
	 * {@code ..}, and a path that cannot be resolved is forbidden.
	 *
	 * @param target                              the path to test
	 * @param allowedPathsAsStrings               the allowed paths, or null
	 * @param allowNonExistingPathsToBeConsidered whether a missing path is checked
	 * @return true if the path is forbidden
	 */
	private static boolean checkIfPathIsForbidden(@Nullable FileTarget target, @Nullable String[] allowedPathsAsStrings,
			boolean allowNonExistingPathsToBeConsidered) {
		if (target == null || target.path() == null) {
			return false;
		}
		Path actualPath = target.path();
		if (allowedPathsAsStrings == null || allowedPathsAsStrings.length == 0) {
			return true;
		}
		for (String allowedPath : allowedPathsAsStrings) {
			if ("*".equals(allowedPath)) {
				return false;
			}
		}

		@Nullable
		Path candidate;
		boolean actualExists = Files.exists(actualPath, LinkOption.NOFOLLOW_LINKS);

		if (actualExists) {
			try {
				candidate = actualPath.toRealPath();
			} catch (IOException e) {
				if (!allowNonExistingPathsToBeConsidered) {
					return true;
				}
				candidate = realPathForComparison(actualPath);
			}
		} else {
			candidate = realPathForComparison(actualPath);
		}
		if (candidate == null) {
			return true;
		}

		boolean hasAllowedPrefix = false;
		for (String allowedPathsAsString : allowedPathsAsStrings) {
			@Nullable
			Path allowedPath = variableToPath(allowedPathsAsString, true);
			if (allowedPath == null) {
				continue;
			}

			if (pathMatches(candidate, allowedPath, allowNonExistingPathsToBeConsidered)) {
				hasAllowedPrefix = true;
				break;
			}
		}

		return !hasAllowedPrefix;
	}

	/**
	 * Tells whether an allowed path, with its links followed, covers a resolved
	 * candidate. An allowed path that exists but cannot be resolved covers nothing
	 * unless missing paths are checked.
	 *
	 * @param candidate                           the resolved candidate
	 * @param allowedPath                         the allowed path
	 * @param allowNonExistingPathsToBeConsidered whether missing paths are checked
	 * @return whether the allowed path covers the candidate
	 */
	private static boolean pathMatches(@Nonnull Path candidate, @Nonnull Path allowedPath,
			boolean allowNonExistingPathsToBeConsidered) {
		@Nullable
		Path normalizedAllowedPath;
		boolean allowedExists = Files.exists(allowedPath, LinkOption.NOFOLLOW_LINKS);

		if (allowedExists) {
			try {
				normalizedAllowedPath = allowedPath.toRealPath();
			} catch (IOException e) {
				if (!allowNonExistingPathsToBeConsidered) {
					return false;
				}
				normalizedAllowedPath = realPathForComparison(allowedPath);
			}
		} else {
			normalizedAllowedPath = realPathForComparison(allowedPath);
		}

		return normalizedAllowedPath != null && candidate.startsWith(normalizedAllowedPath);
	}
	// </editor-fold>

	// <editor-fold desc="Conversion handling">
	/**
	 * Turns a {@code Path}, {@code URI}, {@code URL}, {@code String},
	 * {@code File} or file channel into an absolute, normalised path.
	 *
	 * @param variableValue                       the value to turn into a path
	 * @param allowNonExistingPathsToBeConsidered unused, as
	 *                                            {@code checkIfPathIsForbidden}
	 *                                            decides about missing paths
	 * @return the path, or null if the value names none
	 */
	@SuppressWarnings("unused")
	@Nullable
	private static Path variableToPath(@Nullable Object variableValue, boolean allowNonExistingPathsToBeConsidered) {
		@Nullable
		Path givenPath = variableToGivenPath(variableValue);
		return givenPath == null ? null : givenPath.normalize().toAbsolutePath();
	}

	/**
	 * Turns a path, URI, URL, string or file into the path it names, exactly as
	 * given: possibly relative and with any {@code ..} still in it. A path or file
	 * is only used when the JDK implements it, as other code could run anything
	 * when called. A URI or URL that is no file, an invalid path and any other value
	 * give {@code null}; an empty string is refused. A path that does not exist yet
	 * is still returned, so that it is checked too.
	 */
	@Nullable
	private static Path variableToGivenPath(@Nullable Object variableValue) {
		try {
			return givenPathOf(variableValue);
		} catch (InvalidPathException | URISyntaxException ignored) {
			return null;
		}
	}

	/**
	 * Turns a value into the path it names as {@code variableToGivenPath} does,
	 * but refuses a string, URI or URL that is no valid path. The check that
	 * protects the policy files uses it, so such a value is never taken for no
	 * path.
	 */
	@Nullable
	private static Path variableToCheckedGivenPath(@Nullable Object variableValue) {
		try {
			return givenPathOf(variableValue);
		} catch (InvalidPathException | URISyntaxException invalid) {
			throw new SecurityException(localize("security.instrumentation.invalid.path", variableValue), invalid);
		}
	}

	/**
	 * The path a value names, by the rules of {@code variableToGivenPath}, which
	 * leaves an invalid path to the caller as an exception.
	 */
	@Nullable
	private static Path givenPathOf(@Nullable Object variableValue) throws URISyntaxException {
		if (variableValue == null) {
			return null;
		} else if (variableValue instanceof Path) {
			requireTrustedRuntimeType(variableValue);
			return (Path) variableValue;
		} else if (variableValue instanceof URI uri) {
			return "file".equalsIgnoreCase(uri.getScheme()) ? Path.of(uri) : null;
		} else if (variableValue instanceof URL url) {
			return "file".equalsIgnoreCase(url.getProtocol()) ? Path.of(url.toURI()) : null;
		} else if (variableValue instanceof String) {
			if (variableValue.equals("")) {
				throw new SecurityException(localize("security.instrumentation.invalid.path", variableValue));
			}
			return Path.of((String) variableValue);
		} else if (variableValue instanceof File) {
			requireTrustedRuntimeType(variableValue);
			return Path.of(((File) variableValue).toURI());
		} else {
			return null;
		}
	}

	/**
	 * Converts a variable value to a {@link FileTarget} if possible: the path as
	 * given, made absolute, with any {@code ..} still in it. The check then follows
	 * links before it applies {@code ..}, and a refusal names the path the code
	 * gave.
	 *
	 * @param variableValue the variable to convert
	 * @return a {@link FileTarget}, or {@code null} if conversion fails
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Nullable
	private static FileTarget variableToTarget(@Nullable Object variableValue) {
		@Nullable
		Path givenPath = variableToGivenPath(variableValue);
		return givenPath == null ? null : new FileTarget(givenPath.toAbsolutePath());
	}
	// </editor-fold>

	// <editor-fold desc="Violation analysis">
	/**
	 * Analyses a variable to determine if it violates allowed paths.
	 * <p>
	 * Description: Recursively checks if the variable or its elements (if an array
	 * or List) are in violation of the allowed paths. Returns true if any element
	 * is forbidden.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param observedVariable the variable to analyse
	 * @param allowedPaths     the allowed paths; null or empty allows nothing
	 * @return true if a violation is found, false otherwise
	 */
	private static boolean analyseViolation(@Nullable Object observedVariable, @Nullable String[] allowedPaths,
			boolean allowNonExistingPathsToBeConsidered) {
		if (observedVariable == null || observedVariable instanceof byte[] || observedVariable instanceof Byte[]) {
			return false;
		} else if (observedVariable.getClass().isArray()) {
			for (int i = 0; i < Array.getLength(observedVariable); i++) {
				Object element = Array.get(observedVariable, i);
				boolean violation = analyseViolation(element, allowedPaths, allowNonExistingPathsToBeConsidered);
				if (violation) {
					return true;
				}
			}
			return false;
		} else if (observedVariable instanceof List<?>) {
			for (Object element : (List<?>) observedVariable) {
				boolean violation = analyseViolation(element, allowedPaths, allowNonExistingPathsToBeConsidered);
				if (violation) {
					return true;
				}
			}
			return false;
		} else {
			FileTarget target = variableToTarget(observedVariable);
			return checkIfPathIsForbidden(target, allowedPaths, allowNonExistingPathsToBeConsidered);
		}
	}

	/**
	 * Returns the first path in a value, or in the elements of an array or list,
	 * that no allowed path covers.
	 *
	 * @param observedVariable                    the value to inspect
	 * @param allowedPaths                        the allowed paths
	 * @param allowNonExistingPathsToBeConsidered whether missing paths are checked
	 * @return the first forbidden path, or null if there is none
	 */
	@Nullable
	private static String extractViolationPath(@Nullable Object observedVariable, @Nullable String[] allowedPaths,
			boolean allowNonExistingPathsToBeConsidered) {
		if (observedVariable == null || observedVariable instanceof byte[] || observedVariable instanceof Byte[]) {
			return null;
		} else if (observedVariable.getClass().isArray()) {
			for (int i = 0; i < Array.getLength(observedVariable); i++) {
				Object element = Array.get(observedVariable, i);
				String violationPath = extractViolationPath(element, allowedPaths, allowNonExistingPathsToBeConsidered);
				if (violationPath != null) {
					return violationPath;
				}
			}
			return null;
		} else if (observedVariable instanceof List<?>) {
			for (Object element : (List<?>) observedVariable) {
				String violationPath = extractViolationPath(element, allowedPaths, allowNonExistingPathsToBeConsidered);
				if (violationPath != null) {
					return violationPath;
				}
			}
			return null;
		} else {
			FileTarget target = variableToTarget(observedVariable);
			if (checkIfPathIsForbidden(target, allowedPaths, allowNonExistingPathsToBeConsidered)) {
				return target.toDisplayString();
			}
		}
		return null;
	}

	/**
	 * Returns the first forbidden path among a call's values, skipping those the
	 * ignore rule names. Arrays and lists are searched; byte arrays are skipped.
	 *
	 * @param observedVariables                   the values to check
	 * @param allowedPaths                        the allowed paths
	 * @param ignoreVariables                     which values to skip
	 * @param allowNonExistingPathsToBeConsidered whether missing paths are checked
	 * @return the first forbidden path, or null
	 */
	private static String checkIfVariableCriteriaIsViolated(@Nonnull Object[] observedVariables,
			@Nullable String[] allowedPaths, @Nonnull IgnoreValues ignoreVariables,
			boolean allowNonExistingPathsToBeConsidered) {
		for (@Nullable
		Object observedVariable : filterVariables(observedVariables, ignoreVariables)) {
			if (analyseViolation(observedVariable, allowedPaths, allowNonExistingPathsToBeConsidered)) {
				return extractViolationPath(observedVariable, allowedPaths, allowNonExistingPathsToBeConsidered);
			}
		}
		return null;
	}
	// </editor-fold>
	// </editor-fold>


	// <editor-fold desc="Protected path handling">
	/**
	 * Whether the object's class, or a class or interface above it, is the named
	 * interface. It compares names of classes already loaded, because a type test
	 * in the code would load the interface here, which can fail while the JVM is
	 * loading another class.
	 *
	 * @param instance      the object, or null
	 * @param interfaceName the fully qualified name of the interface
	 * @return whether the object implements it
	 */
	private static boolean implementsByName(@Nullable Object instance, @Nonnull String interfaceName) {
		if (instance == null) {
			return false;
		}
		Deque<Class<?>> types = new ArrayDeque<>();
		for (Class<?> type = instance.getClass(); type != null; type = type.getSuperclass()) {
			types.add(type);
		}
		while (!types.isEmpty()) {
			Class<?> type = types.poll();
			if (interfaceName.equals(type.getName())) {
				return true;
			}
			types.addAll(Arrays.asList(type.getInterfaces()));
		}
		return false;
	}

	/**
	 * Refuses a call on a secure directory stream that names a file by a relative
	 * path, or names no file and so acts on the folder the stream holds open. Ares
	 * cannot read which folder that is, so neither the policy-file protection nor
	 * the allow-list could tell where the call leads. An absolute path is checked
	 * as usual.
	 */
	private static void refuseDirectoryRelativePath(@Nonnull String action, @Nullable Object[] parameters,
			@Nullable Object instance, @Nonnull String fileSystemMethodToCheck, @Nonnull JoinPoint thisJoinPoint,
			@Nonnull String fullMethodSignature, @Nullable String studentCalledMethod) {
		if (parameters == null || !implementsByName(instance, "java.nio.file.SecureDirectoryStream")) {
			return;
		}
		@Nullable
		String refusedPath = null;
		@Nonnull
		String reasonKey = "security.advice.denial.reason.directory.relative.path";
		if (parameters.length == 1 && parameters[0] instanceof Class<?>) {
			refusedPath = ".";
			reasonKey = "security.advice.denial.reason.directory.opened.folder";
		}
		for (Object parameter : parameters) {
			if (refusedPath == null && parameter instanceof Path path) {
				requireTrustedRuntimeType(path);
				refusedPath = path.isAbsolute() ? null : path.toString();
			}
		}
		if (refusedPath != null) {
			throw new SecurityException(localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
					localizeAction(action), refusedPath, describeDeniedCall(thisJoinPoint, fullMethodSignature) + describeCaller(studentCalledMethod), localize(reasonKey)));
		}
	}

	/**
	 * Refuses a change to a policy file of the test run or the way to it,
	 * whatever the policy allows, so no test can choose the rules of a later one.
	 * For overwrite and delete, a folder above the file counts too. Reads and
	 * executions pass, and so do the Preferences store and new temporary files,
	 * whose arguments are not the paths they change.
	 */
	private static void refuseChangeOfProtectedPath(@Nonnull List<Map.Entry<String, Boolean>> effectiveActions,
			@Nonnull String declaringTypeName, @Nonnull String methodName, @Nonnull String fullMethodSignature,
			@Nullable Object[] attributes, @Nullable Object[] parameters, @Nullable Object instance,
			@Nonnull String fileSystemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull JoinPoint thisJoinPoint) {
		@Nullable
		String action = firstChangingAction(effectiveActions);
		if (action == null || isPreferencesBackingStore(declaringTypeName)
				|| isTempFileCreation(declaringTypeName, methodName)) {
			return;
		}
		@Nullable
		final String[] protectedPaths = getValueFromSettings("pathsProtectedFromChange");
		if (protectedPaths == null || protectedPaths.length == 0) {
			return;
		}
		boolean foldersAboveCount = changesAFolderAbove(effectiveActions);
		@Nullable
		boolean logHandler = isLogFileHandlerCreation(declaringTypeName, methodName);
		@Nullable
		Object[] changeTargets = logHandler ? new Object[0]
				: changeTargetsOf(declaringTypeName, methodName, parameters, instance);
		@Nullable
		String touchedPath;
		if (logHandler) {
			touchedPath = findProtectedLogFile(parameters, protectedPaths);
		} else if (changeTargets != null) {
			touchedPath = findProtectedPathInTargets(changeTargets, protectedPaths, foldersAboveCount);
		} else if (isCopyOfAFile(declaringTypeName, methodName, instance)) {
			touchedPath = findProtectedPathInTargets(isolateParameter(parameters, 1), protectedPaths,
					foldersAboveCount);
		} else {
			touchedPath = parameters == null ? null
					: findProtectedPath(parameters,
							protectedPathIgnoreValues(declaringTypeName, methodName, parameters, instance,
									parameterIgnoreValues(extractMethodNameWithoutModifiers(fullMethodSignature), methodName, instance)),
							protectedPaths, foldersAboveCount);
		}
		if (touchedPath == null && changeTargets == null && instance != null) {
			touchedPath = findProtectedPath(new Object[] { instance }, IgnoreValues.NONE, protectedPaths,
					foldersAboveCount);
		}
		if (touchedPath == null && changeTargets == null && attributes != null) {
			touchedPath = findProtectedPath(attributes,
					FILE_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT.getOrDefault(extractMethodNameWithoutModifiers(fullMethodSignature), IgnoreValues.NONE),
					protectedPaths, false);
		}
		if (touchedPath != null) {
			throw AresSecurityViolation.create("protected", action, touchedPath, localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
					localizeAction(action), touchedPath, describeDeniedCall(thisJoinPoint, fullMethodSignature) + describeCaller(studentCalledMethod),
					localize("security.advice.denial.reason.policy.file.protected")));
		}
	}

	/**
	 * Which arguments the policy-file check reads as paths. It refuses an invalid
	 * path, so it skips the attribute name and value of {@code setAttribute} on
	 * {@code Files} or a JDK file system, and the attribute name a JDK user-defined
	 * attribute view writes, each only for the JDK's own parameter types. Every
	 * other call, a look-alike of other code included, keeps the rule the
	 * allow-list uses, given as {@code allowListRule}.
	 */
	@Nonnull
	private static IgnoreValues protectedPathIgnoreValues(@Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull Object[] parameters, @Nullable Object instance,
			@Nonnull IgnoreValues allowListRule) {
		if (isJdkAttributeSetting(declaringTypeName, methodName, parameters, instance)) {
			return IgnoreValues.allExcept(0);
		}
		if ("write".equals(methodName) && instance instanceof java.nio.file.attribute.UserDefinedFileAttributeView
				&& instance.getClass().getClassLoader() == null && parameters.length == 2
				&& parameters[0] instanceof String && parameters[1] instanceof java.nio.ByteBuffer) {
			return IgnoreValues.ALL;
		}
		return allowListRule;
	}

	/**
	 * Whether the call is {@code setAttribute(Path, String, Object, LinkOption...)}
	 * of {@code Files} or of a file system provider of the JDK.
	 */
	private static boolean isJdkAttributeSetting(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nonnull Object[] parameters, @Nullable Object instance) {
		boolean jdkOwner = "java.nio.file.Files".equals(declaringTypeName)
				|| instance instanceof java.nio.file.spi.FileSystemProvider
						&& instance.getClass().getClassLoader() == null;
		return "setAttribute".equals(methodName) && jdkOwner && parameters.length == 4
				&& parameters[0] instanceof Path && parameters[1] instanceof String
				&& parameters[3] instanceof LinkOption[];
	}

	/**
	 * The values a call changes, where its other arguments are no paths it changes:
	 * the receiver of {@code transferFrom}, the channel {@code transferTo} writes
	 * to, the stream or writer {@code Properties} stores into. {@code null} means
	 * every argument, the receiver and its fields count.
	 */
	@Nullable
	private static Object[] changeTargetsOf(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nullable Object instance) {
		@Nonnull
		String methodKey = declaringTypeName + "." + methodName;
		if ("java.nio.channels.FileChannel.transferFrom".equals(methodKey)) {
			return instance == null ? new Object[0] : new Object[] { instance };
		}
		if ("java.nio.channels.FileChannel.transferTo".equals(methodKey)) {
			return isolateParameter(parameters, 2);
		}
		if ("java.util.Properties.store".equals(methodKey) || "java.util.Properties.storeToXML".equals(methodKey)) {
			return isolateParameter(parameters, 0);
		}
		return null;
	}

	/**
	 * Returns the first changed value that names a protected path, read as a path
	 * or, for a stream, writer or channel, as the file it writes to, or
	 * {@code null}.
	 */
	@Nullable
	private static String findProtectedPathInTargets(@Nonnull Object[] changeTargets, @Nonnull String[] protectedPaths,
			boolean foldersAboveCount) {
		for (@Nullable
		Object changeTarget : changeTargets) {
			@Nullable
			String touchedPath = findProtectedPathIn(changeTarget, protectedPaths, foldersAboveCount);
			if (touchedPath == null && (changeTarget instanceof OutputStream || changeTarget instanceof Writer
					|| changeTarget instanceof Channel)) {
				touchedPath = findProtectedDestination(changeTarget, protectedPaths);
			}
			if (touchedPath != null) {
				return touchedPath;
			}
		}
		return null;
	}

	/**
	 * Returns a protected file a stream, writer or channel writes to, found by
	 * following what it wraps, or {@code null}.
	 */
	@Nullable
	private static String findProtectedDestination(@Nonnull Object destination, @Nonnull String[] protectedPaths) {
		for (@Nonnull
		Path file : destinationFilesOf(destination)) {
			if (namesProtectedPath(file, protectedPaths, false)) {
				return file.toAbsolutePath().toString();
			}
		}
		return null;
	}

	/**
	 * The files a stream, writer or channel writes to, found by following the
	 * streams, writers and channels it wraps, each once. A chain longer than
	 * {@link #MAX_WRAPPERS_FOLLOWED} is refused, as Ares could not tell its end.
	 */
	@Nonnull
	private static List<Path> destinationFilesOf(@Nonnull Object destination) {
		@Nonnull
		List<Path> files = new ArrayList<>();
		@Nonnull
		List<Object> followed = new ArrayList<>();
		@Nonnull
		Deque<Object> pending = new ArrayDeque<>();
		pending.add(destination);
		while (!pending.isEmpty()) {
			@Nonnull
			Object current = pending.removeFirst();
			if (!holdsSameObject(followed, current)) {
				if (followed.size() == MAX_WRAPPERS_FOLLOWED) {
					throw new SecurityException(localize("security.advice.file.system.unknown.action", "stream target"));
				}
				followed.add(current);
				collectDestination(current, files, pending);
			}
		}
		return files;
	}

	/**
	 * Whether the list holds this very object. It compares identities, as a
	 * stream's own {@code equals} could run code of the student.
	 */
	private static boolean holdsSameObject(@Nonnull List<Object> objects, @Nonnull Object candidate) {
		for (@Nonnull
		Object object : objects) {
			if (object == candidate) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Notes the file a JDK file channel or a file stream writes to, and queues what
	 * any other stream, writer or channel wraps. A file channel of the JDK wraps
	 * nothing further. Besides JDK classes, Ares follows only the stream it
	 * captures the console output with; any other class is refused, as Ares cannot
	 * follow it.
	 */
	private static void collectDestination(@Nonnull Object current, @Nonnull List<Path> files,
			@Nonnull Deque<Object> pending) {
		if (!isFollowableJdkClass(current.getClass()) && !isAresOutputCapture(current)) {
			throw new SecurityException(
					localize("security.advice.file.system.unfollowable.destination", current.getClass().getName()));
		}
		if (current instanceof FileChannel && current.getClass().getClassLoader() == null) {
			addPathField(current.getClass(), current, files);
			return;
		}
		if (current instanceof FileOutputStream) {
			addPathField(FileOutputStream.class, current, files);
		}
		queueWrappedDestinations(current, pending);
	}

	/**
	 * Whether the object is of the class of the stream Ares captures the console
	 * output with, as trusted Ares code handed it over, compared by identity so a
	 * class of the same name from another loader does not count. Its fields, the
	 * stream it mirrors to included, are followed like those of a JDK class, except
	 * a console Ares found before it first guarded a test.
	 */
	private static boolean isAresOutputCapture(@Nonnull Object current) {
		@Nullable
		Class<?> captureClass = getValueFromSettings("outputCaptureClass");
		return captureClass != null && current.getClass() == captureClass;
	}

	/**
	 * Whether Ares can follow an object of this class to where it writes: a class
	 * of the JDK's boot class loader that is no proxy. A proxy hands every call to
	 * code Ares does not read.
	 */
	private static boolean isFollowableJdkClass(@Nonnull Class<?> type) {
		return type.getClassLoader() == null && !java.lang.reflect.Proxy.isProxyClass(type);
	}

	/**
	 * Adds the file named in the {@code path} field the given JDK class declares.
	 * Without a path the object writes to a file descriptor, whose file Ares cannot
	 * tell, so the call is refused unless that is the standard output or error. A
	 * field Ares cannot read refuses the call too.
	 */
	private static void addPathField(@Nonnull Class<?> owner, @Nonnull Object holder, @Nonnull List<Path> files) {
		boolean standardOutput;
		try {
			@Nonnull
			java.lang.reflect.Field pathField = owner.getDeclaredField("path");
			pathField.setAccessible(true);
			if (pathField.get(holder) instanceof String path) {
				files.add(Path.of(path));
				return;
			}
			standardOutput = writesToStandardOutput(owner, holder);
		} catch (NoSuchFieldException | IllegalAccessException | InaccessibleObjectException | SecurityException
				| InvalidPathException unreadable) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "stream target"),
					unreadable);
		}
		if (!standardOutput) {
			throw new SecurityException(
					localize("security.advice.file.system.unnamed.descriptor", holder.getClass().getName()));
		}
	}

	/**
	 * Whether the file descriptor in the {@code fd} field the given JDK class
	 * declares is the JVM's standard output or error: the very descriptor the JDK
	 * keeps for it, or one with its number while that one is open.
	 */
	private static boolean writesToStandardOutput(@Nonnull Class<?> owner, @Nonnull Object holder)
			throws NoSuchFieldException, IllegalAccessException {
		@Nonnull
		java.lang.reflect.Field descriptorField = owner.getDeclaredField("fd");
		descriptorField.setAccessible(true);
		@Nullable
		Object descriptor = descriptorField.get(holder);
		return descriptor == FileDescriptor.out || descriptor == FileDescriptor.err
				|| descriptor instanceof FileDescriptor given && (sameDescriptorNumber(given, FileDescriptor.out)
						|| sameDescriptorNumber(given, FileDescriptor.err));
	}

	/**
	 * Whether two file descriptors hold the same open number, or on Windows the
	 * same open handle. A closed or unused one holds -1 and matches nothing.
	 */
	private static boolean sameDescriptorNumber(@Nonnull FileDescriptor given, @Nonnull FileDescriptor standard)
			throws NoSuchFieldException, IllegalAccessException {
		@Nonnull
		java.lang.reflect.Field number = FileDescriptor.class.getDeclaredField("fd");
		number.setAccessible(true);
		@Nonnull
		java.lang.reflect.Field handle = FileDescriptor.class.getDeclaredField("handle");
		handle.setAccessible(true);
		int givenNumber = number.getInt(given);
		long givenHandle = handle.getLong(given);
		return givenNumber != -1 && givenNumber == number.getInt(standard)
				|| givenHandle != -1 && givenHandle == handle.getLong(standard);
	}

	/**
	 * Queues the streams, writers and channels held in the fields that JDK classes
	 * or Ares's console capture declare for the object, a writer's lock included.
	 * Fields of other classes are not read, as reading them could load further
	 * classes. The console the capture copies to is left out when it is one Ares
	 * found before it first guarded a test.
	 */
	private static void queueWrappedDestinations(@Nonnull Object current, @Nonnull Deque<Object> pending) {
		for (@Nullable
		Class<?> type = current.getClass(); type != null; type = type.getSuperclass()) {
			if (type.getClassLoader() == null || type == getValueFromSettings("outputCaptureClass")) {
				for (@Nonnull
				java.lang.reflect.Field field : declaredFieldsInNameOrder(type)) {
					@Nullable
					Object value = leadsToDestination(field) ? readDestinationField(field, current) : null;
					if ((value instanceof OutputStream || value instanceof Writer || value instanceof Channel)
							&& !isConsoleFoundFirstMirroredByCapture(type, value)) {
						pending.add(value);
					}
				}
			}
		}
	}

	/**
	 * Whether the value sits in a field of Ares's console capture and is the very
	 * standard output or error Ares found before it first guarded a test. That is
	 * the console of the build tool, so it is not followed. Any other stream the
	 * capture copies to is followed as usual.
	 */
	private static boolean isConsoleFoundFirstMirroredByCapture(@Nonnull Class<?> owner, @Nonnull Object value) {
		@Nullable
		Object[] consoles = getValueFromSettings("consoleStreamsFoundFirst");
		if (consoles == null || owner != getValueFromSettings("outputCaptureClass")) {
			return false;
		}
		for (@Nullable
		Object console : consoles) {
			if (console == value) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether an instance field can hold where its object writes to: a stream,
	 * writer or channel, or a writer's lock. The encoder of an
	 * {@code OutputStreamWriter} is left out: it writes to the stream that is the
	 * writer's lock, and the JDK does not open its fields.
	 */
	private static boolean leadsToDestination(@Nonnull java.lang.reflect.Field field) {
		if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
			return false;
		}
		@Nonnull
		String owner = field.getDeclaringClass().getName();
		if ("java.io.OutputStreamWriter".equals(owner) && "se".equals(field.getName())) {
			return false;
		}
		@Nonnull
		Class<?> type = field.getType();
		return OutputStream.class.isAssignableFrom(type) || Writer.class.isAssignableFrom(type)
				|| Channel.class.isAssignableFrom(type) || "java.io.Writer".equals(owner) && "lock".equals(field.getName());
	}

	/**
	 * Reads a field a JDK class declares. A field Ares cannot read refuses the
	 * call, as what it holds could be a protected file.
	 */
	@Nullable
	private static Object readDestinationField(@Nonnull java.lang.reflect.Field field, @Nonnull Object holder) {
		try {
			field.setAccessible(true);
			return field.get(holder);
		} catch (InaccessibleObjectException | IllegalAccessException | SecurityException
				| IllegalArgumentException unreadable) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "stream target"),
					unreadable);
		}
	}

	/**
	 * Whether the call makes a JDK log handler, whose first argument is a pattern
	 * for file names rather than a path.
	 */
	private static boolean isLogFileHandlerCreation(@Nonnull String declaringTypeName, @Nonnull String methodName) {
		return "java.util.logging.FileHandler".equals(declaringTypeName) && "<init>".equals(methodName);
	}

	/**
	 * The file names a log handler's pattern can give, as a path with markers for
	 * the numbers, or {@code null} for a pattern the JDK refuses itself. A handler
	 * without arguments is refused, as its pattern comes from the logging setup,
	 * which Ares cannot read safely before the handler is made.
	 */
	@Nullable
	private static Path logFileTemplate(@Nullable Object[] parameters) {
		if (parameters == null || parameters.length == 0) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "log file pattern"));
		}
		if (!(parameters[0] instanceof String pattern) || pattern.isEmpty()) {
			return null;
		}
		refuseLogMarkers(pattern);
		try {
			return expandLogFilePattern(Path.of(pattern), logFileCount(parameters));
		} catch (InvalidPathException invalid) {
			return null;
		}
	}

	/** How many log files the handler keeps: its third argument, or one. */
	private static int logFileCount(@Nullable Object[] parameters) {
		return parameters != null && parameters.length >= 3 && parameters[2] instanceof Integer count
				? Math.max(count, 1)
				: 1;
	}

	/**
	 * Builds a log file name from a pattern the way the JDK's handler does, part
	 * by part, but leaves markers for the numbers, including those the JDK adds
	 * after a dot where the pattern places none.
	 */
	@Nonnull
	private static Path expandLogFilePattern(@Nonnull Path pattern, int count) {
		@Nullable
		Path result = null;
		@Nonnull
		StringBuilder word = new StringBuilder();
		@Nullable
		Path previous = null;
		@Nonnull
		boolean[] numbersPlaced = new boolean[2];
		for (@Nonnull
		Path element : pattern) {
			if (previous != null) {
				previous = previous.resolveSibling(word.toString());
				result = result == null ? previous : result.resolve(previous);
			}
			word.setLength(0);
			@Nullable
			Path restart = appendLogWord(element.toString(), word, numbersPlaced);
			result = restart == null ? result : restart;
			previous = element;
		}
		if (count > 1 && !numbersPlaced[0]) {
			word.append('.').append(LOG_GENERATION);
		}
		if (!numbersPlaced[1]) {
			word.append(LOG_UNIQUE_SUFFIX);
		}
		@Nonnull
		Path last = previous == null ? Path.of(word.toString()) : previous.resolveSibling(word.toString());
		@Nonnull
		Path joined = result == null ? last : result.resolve(last);
		@Nullable
		Path root = pattern.getRoot();
		return root == null ? joined : root.resolve(joined);
	}

	/**
	 * Adds one part of a log file pattern to the word: {@code %g} and {@code %u}
	 * as markers, {@code %%} as a percent sign. Returns the folder the last
	 * {@code %t} or {@code %h} starts the name again at, or {@code null}.
	 */
	@Nullable
	private static Path appendLogWord(@Nonnull String part, @Nonnull StringBuilder word,
			@Nonnull boolean[] numbersPlaced) {
		@Nullable
		Path restart = null;
		int index = 0;
		while (index < part.length()) {
			char character = part.charAt(index);
			index++;
			char token = index < part.length() ? Character.toLowerCase(part.charAt(index)) : ' ';
			if (character != '%' || "tghu%".indexOf(token) < 0) {
				word.append(character);
			} else {
				index++;
				if (token == 't' || token == 'h') {
					restart = logRestartFolder(token);
					word.setLength(0);
				} else if (token == 'g') {
					word.append(LOG_GENERATION);
					numbersPlaced[0] = true;
				} else if (token == 'u') {
					word.append(LOG_UNIQUE);
					numbersPlaced[1] = true;
				} else {
					word.append('%');
				}
			}
		}
		return restart;
	}

	/**
	 * The folder {@code %t} or {@code %h} starts a log file name at, read as the
	 * JDK reads it when the handler is made.
	 */
	@Nonnull
	private static Path logRestartFolder(char token) {
		@Nullable
		String folder = token == 't' ? System.getProperty("java.io.tmpdir") : null;
		if (folder == null) {
			folder = System.getProperty("user.home");
		}
		if (folder == null) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "log file pattern"));
		}
		refuseLogMarkers(folder);
		return Path.of(folder);
	}

	/**
	 * Returns a protected path a log handler could change, or {@code null}: a
	 * protected file or folder one of its file names can be, or an entry of such
	 * a name that is a link to one. A folder that cannot be told is refused.
	 */
	@Nullable
	private static String findProtectedLogFile(@Nullable Object[] parameters, @Nonnull String[] protectedPaths) {
		@Nullable
		Path template = logFileTemplate(parameters);
		if (template == null) {
			return null;
		}
		if (!template.isAbsolute()) {
			refuseLogMarkers(Path.of("").toAbsolutePath().toString());
		}
		@Nonnull
		Path absolute = template.toAbsolutePath();
		@Nullable
		Path name = absolute.getFileName();
		if (name == null) {
			return absolute.toString();
		}
		int count = checkedLogFileCount(parameters);
		for (@Nonnull
		Path folder : logFolders(absolute, count)) {
			@Nullable
			Path realFolder = realPathForComparison(folder);
			if (realFolder == null) {
				return folder.toString();
			}
			@Nullable
			String touchedPath = findProtectedLogFileIn(realFolder, name.toString(), count, protectedPaths);
			if (touchedPath != null) {
				return touchedPath;
			}
		}
		return null;
	}

	/**
	 * The folders a log file name can lie in: each part of the way as written, or,
	 * where a part holds a number, every existing entry there whose name fits.
	 */
	@Nonnull
	private static List<Path> logFolders(@Nonnull Path absolute, int count) {
		@Nonnull
		List<Path> folders = new ArrayList<>();
		folders.add(absolute.getRoot());
		for (int i = 0; i < absolute.getNameCount() - 1; i++) {
			@Nonnull
			String part = absolute.getName(i).toString();
			@Nonnull
			List<Path> next = new ArrayList<>();
			for (@Nonnull
			Path folder : folders) {
				if (holdsLogNumber(part)) {
					next.addAll(entriesNamedLike(folder, part, count));
				} else {
					next.add(folder.resolve(part));
				}
			}
			folders = next;
		}
		return folders;
	}

	/**
	 * Refuses a log file pattern, or a folder its names start at, that holds a
	 * character Ares uses as a marker for a number, so that no such character is
	 * taken for a number.
	 */
	private static void refuseLogMarkers(@Nonnull String text) {
		if (holdsLogNumber(text)) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "log file pattern"));
		}
	}

	/** Whether a part of a log file name holds a marker for a number. */
	private static boolean holdsLogNumber(@Nonnull String part) {
		return part.indexOf(LOG_GENERATION) >= 0 || part.indexOf(LOG_UNIQUE) >= 0
				|| part.indexOf(LOG_UNIQUE_SUFFIX) >= 0;
	}

	/**
	 * The entries of a folder whose names fit a log file name or its lock file,
	 * none when it is no folder. A folder Ares cannot list is refused, as an
	 * entry in it could be a link.
	 */
	@Nonnull
	private static List<Path> entriesNamedLike(@Nonnull Path folder, @Nonnull String template, int count) {
		@Nonnull
		List<Path> entries = new ArrayList<>();
		if (!Files.isDirectory(folder)) {
			return entries;
		}
		try (DirectoryStream<Path> listing = Files.newDirectoryStream(folder)) {
			for (@Nonnull
			Path entry : listing) {
				@Nullable
				Path entryName = entry.getFileName();
				if (entryName != null && fitsLogFileName(template, entryName.toString(), count)) {
					entries.add(entry);
				}
			}
		} catch (IOException | DirectoryIteratorException unreadable) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "log file folder"),
					unreadable);
		}
		return entries;
	}

	/**
	 * Returns a protected path a log file in this folder could change, or
	 * {@code null}: a protected file or a folder above one, lying right here under
	 * a fitting name, or an entry of a fitting name that leads to either.
	 */
	@Nullable
	private static String findProtectedLogFileIn(@Nonnull Path realFolder, @Nonnull String template, int count,
			@Nonnull String[] protectedPaths) {
		for (@Nonnull
		String protectedPath : protectedPaths) {
			for (@Nullable
			Path above = Path.of(protectedPath); above != null; above = above.getParent()) {
				@Nullable
				Path aboveName = above.getFileName();
				if (aboveName != null && realFolder.equals(above.getParent())
						&& fitsLogFileName(template, aboveName.toString(), count)) {
					return above.toString();
				}
			}
		}
		for (@Nonnull
		Path entry : entriesNamedLike(realFolder, template, count)) {
			if (namesProtectedPath(entry, protectedPaths, true)) {
				return entry.toAbsolutePath().toString();
			}
		}
		return null;
	}

	/**
	 * Whether a name fits a log file name, or the lock file the JDK names after the
	 * first generation only.
	 */
	private static boolean fitsLogFileName(@Nonnull String template, @Nonnull String name, int count) {
		int stem = name.length() - LOG_LOCK_SUFFIX.length();
		return fitsLogName(template, name, count) || stem > 0
				&& name.regionMatches(true, stem, LOG_LOCK_SUFFIX, 0, LOG_LOCK_SUFFIX.length())
				&& fitsLogName(template, name.substring(0, stem), 1);
	}

	/**
	 * Whether a name fits the template. It walks the template one character at a
	 * time, keeping every place in the name it can stand at, so its work grows
	 * with the two lengths, never with the ways to split a run of digits.
	 */
	private static boolean fitsLogName(@Nonnull String template, @Nonnull String name, int count) {
		@Nonnull
		boolean[] reached = new boolean[name.length() + 1];
		reached[0] = true;
		for (int from = 0; from < template.length(); from++) {
			@Nonnull
			boolean[] next = new boolean[name.length() + 1];
			boolean anyReached = false;
			for (int at = 0; at <= name.length(); at++) {
				boolean stepped = reached[at] && stepLogName(template.charAt(from), name, at, count, next);
				anyReached = anyReached || stepped;
			}
			if (!anyReached) {
				return false;
			}
			reached = next;
		}
		return reached[name.length()];
	}

	/**
	 * Marks in {@code next} each place in the name one template character leads
	 * to from {@code at}, and says whether it marked one. Letters match regardless
	 * of case, as a file system may treat them, and a marker takes a number.
	 */
	private static boolean stepLogName(char expected, @Nonnull String name, int at, int count,
			@Nonnull boolean[] next) {
		if (expected == LOG_GENERATION || expected == LOG_UNIQUE) {
			return markLogNumber(name, at, expected == LOG_GENERATION ? count : Integer.MAX_VALUE, next);
		}
		if (expected == LOG_UNIQUE_SUFFIX) {
			next[at] = true;
			if (at < name.length() && name.charAt(at) == '.') {
				markLogNumber(name, at + 1, Integer.MAX_VALUE, next);
			}
			return true;
		}
		if (at < name.length() && sameLetter(expected, name.charAt(at))) {
			next[at + 1] = true;
			return true;
		}
		return false;
	}

	/**
	 * Marks the end of each number below the limit that starts the name at
	 * {@code at}, written without leading zeros as the JDK writes it, and says
	 * whether there was one.
	 */
	private static boolean markLogNumber(@Nonnull String name, int at, long limit, @Nonnull boolean[] next) {
		boolean marked = false;
		long value = 0;
		for (int end = at; end < name.length() && name.charAt(end) >= '0' && name.charAt(end) <= '9'; end++) {
			value = value * 10 + name.charAt(end) - '0';
			if (value >= limit || end > at && name.charAt(at) == '0') {
				return marked;
			}
			next[end + 1] = true;
			marked = true;
		}
		return marked;
	}

	/** Whether two characters are the same letter, regardless of case. */
	private static boolean sameLetter(char expected, char actual) {
		return expected == actual || Character.toLowerCase(expected) == Character.toLowerCase(actual)
				|| Character.toUpperCase(expected) == Character.toUpperCase(actual);
	}

	/**
	 * The files a log handler can write, for the allow-list: each numbered file it
	 * keeps and its lock file, with the unique number zero, and for each generation
	 * the folder holding the names a higher unique number gives, as the JDK counts
	 * that number up while another handler holds the lock. Any other call keeps
	 * its arguments. A handler keeping more than {@link #MAX_LOG_FILES_CHECKED}
	 * files is refused.
	 */
	@Nullable
	private static Object[] logFilesToCheck(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object[] parameters) {
		if (!isLogFileHandlerCreation(declaringTypeName, methodName)) {
			return parameters;
		}
		@Nullable
		Path template = logFileTemplate(parameters);
		if (template == null) {
			return parameters;
		}
		int count = checkedLogFileCount(parameters);
		@Nonnull
		String text = template.toString();
		@Nonnull
		Object[] files = new Object[2 * count + 1];
		for (int generation = 0; generation < count; generation++) {
			files[generation] = Path.of(logFileName(text, generation));
			files[count + 1 + generation] = uniqueNumberFolder(text, generation);
		}
		files[count] = Path.of(logFileName(text, 0) + LOG_LOCK_SUFFIX);
		return files;
	}

	/**
	 * How many log files the handler keeps, refused above
	 * {@link #MAX_LOG_FILES_CHECKED} before any file or folder is looked at.
	 */
	private static int checkedLogFileCount(@Nullable Object[] parameters) {
		int count = logFileCount(parameters);
		if (count > MAX_LOG_FILES_CHECKED) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "log file count"));
		}
		return count;
	}

	/**
	 * The folder holding every name a log file of this generation takes with a
	 * unique number above zero: the folder above the first part of its name that
	 * holds that number. Only a rule covering this folder covers them all.
	 */
	@Nonnull
	private static Path uniqueNumberFolder(@Nonnull String template, int generation) {
		@Nonnull
		Path named = Path.of(template.replace(String.valueOf(LOG_GENERATION), String.valueOf(generation)));
		@Nullable
		Path root = named.getRoot();
		@Nonnull
		Path folder = root == null ? Path.of("") : root;
		for (@Nonnull
		Path part : named) {
			if (holdsLogNumber(part.toString())) {
				return folder;
			}
			folder = folder.resolve(part);
		}
		return folder;
	}

	/**
	 * The name a log file template gives for the generation and the unique number
	 * zero, which the JDK does not add where the pattern places no {@code %u}.
	 */
	@Nonnull
	private static String logFileName(@Nonnull String template, int generation) {
		return template.replace(String.valueOf(LOG_GENERATION), String.valueOf(generation))
				.replace(String.valueOf(LOG_UNIQUE), "0").replace(String.valueOf(LOG_UNIQUE_SUFFIX), "");
	}

	/**
	 * Returns the first of the actions that changes a file, overwrite, create or
	 * delete, or {@code null} if the call only reads or executes.
	 */
	@Nullable
	private static String firstChangingAction(@Nonnull List<Map.Entry<String, Boolean>> effectiveActions) {
		for (Map.Entry<String, Boolean> effectiveAction : effectiveActions) {
			String action = effectiveAction.getKey();
			if ("overwrite".equals(action) || "create".equals(action) || "delete".equals(action)) {
				return action;
			}
		}
		return null;
	}

	/**
	 * Tells whether the actions overwrite or delete, for which a folder above the
	 * protected file counts as changing it, as it could be moved or deleted.
	 */
	private static boolean changesAFolderAbove(@Nonnull List<Map.Entry<String, Boolean>> effectiveActions) {
		for (Map.Entry<String, Boolean> effectiveAction : effectiveActions) {
			String action = effectiveAction.getKey();
			if ("overwrite".equals(action) || "delete".equals(action)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Tells whether the call is {@code Files.copy} or the copy of a file system the
	 * JDK provides, which only read their first argument and change only their
	 * second, so copying the policy file elsewhere stays allowed. A provider of
	 * other code does not count, as its copy may do anything.
	 */
	private static boolean isCopyOfAFile(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object instance) {
		if (!"copy".equals(methodName)) {
			return false;
		}
		return "java.nio.file.Files".equals(declaringTypeName)
				|| instance instanceof java.nio.file.spi.FileSystemProvider && instance.getClass().getClassLoader() == null;
	}

	/**
	 * Returns the first value, skipping the ignored ones, that names a protected
	 * path, as the refusal shows it, or {@code null} if none does.
	 */
	@Nullable
	private static String findProtectedPath(@Nonnull Object[] observedVariables, @Nonnull IgnoreValues ignoreVariables,
			@Nonnull String[] protectedPaths, boolean foldersAboveCount) {
		for (@Nullable
		Object observedVariable : filterVariables(observedVariables, ignoreVariables)) {
			@Nullable
			String touchedPath = findProtectedPathIn(observedVariable, protectedPaths, foldersAboveCount);
			if (touchedPath != null) {
				return touchedPath;
			}
		}
		return null;
	}

	/**
	 * Looks for a protected path in one value, entering arrays and trusted lists the
	 * same way the allow-list check does.
	 */
	@Nullable
	private static String findProtectedPathIn(@Nullable Object observedVariable, @Nonnull String[] protectedPaths,
			boolean foldersAboveCount) {
		if (observedVariable == null || observedVariable instanceof byte[] || observedVariable instanceof Byte[]) {
			return null;
		}
		if (observedVariable.getClass().isArray()) {
			for (int i = 0; i < Array.getLength(observedVariable); i++) {
				@Nullable
				String touchedPath = findProtectedPathIn(Array.get(observedVariable, i), protectedPaths,
						foldersAboveCount);
				if (touchedPath != null) {
					return touchedPath;
				}
			}
			return null;
		}
		if (observedVariable instanceof List<?> observedList) {
			requireTrustedRuntimeType(observedVariable);
			for (Object element : observedList) {
				@Nullable
				String touchedPath = findProtectedPathIn(element, protectedPaths, foldersAboveCount);
				if (touchedPath != null) {
					return touchedPath;
				}
			}
			return null;
		}
		@Nullable
		Path givenPath = variableToCheckedGivenPath(observedVariable);
		if (givenPath == null || !namesProtectedPath(givenPath, protectedPaths, foldersAboveCount)) {
			return null;
		}
		return givenPath.toAbsolutePath().toString();
	}

	/**
	 * Tells whether a path as given, with its links resolved before any {@code ..}
	 * is applied, is a protected path or, when folders above count, a folder above
	 * one.
	 */
	private static boolean namesProtectedPath(@Nullable Path path, @Nonnull String[] protectedPaths,
			boolean foldersAboveCount) {
		if (path == null) {
			return false;
		}
		@Nullable
		Path candidate = realPathForComparison(path);
		if (candidate == null) {
			return true;
		}
		for (@Nonnull
		String protectedPath : protectedPaths) {
			@Nonnull
			Path protectedRealPath = Path.of(protectedPath);
			if (protectedRealPath.equals(candidate) || foldersAboveCount && protectedRealPath.startsWith(candidate)
					|| isSameExistingFile(candidate, protectedRealPath)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Tells whether an existing path is the protected file under another name, as
	 * a hard link is, which no resolving of links reveals. A missing file is no
	 * other file's name; any other failure to compare counts as the protected file.
	 */
	private static boolean isSameExistingFile(@Nonnull Path candidate, @Nonnull Path protectedRealPath) {
		try {
			return Files.isSameFile(candidate, protectedRealPath);
		} catch (NoSuchFileException missing) {
			return false;
		} catch (IOException uncomparable) {
			return true;
		}
	}

	/**
	 * Resolves a path as given to where the file system takes it: its deepest part
	 * that exists and resolves, with every link followed, then the rest. Removing
	 * {@code ..} first would be wrong, as {@code link/..} is the folder above the
	 * link's target, not the folder holding the link. A link to nothing is followed
	 * to its target, since writing through it creates that target. {@code null}
	 * means where the path leads cannot be told, so the caller must refuse it.
	 */
	@Nullable
	private static Path realPathForComparison(@Nonnull Path path) {
		return realPathForComparison(path.toAbsolutePath(), 0);
	}

	/**
	 * Resolves an absolute path like {@link #realPathForComparison(Path)}, after
	 * the given number of links to nothing were already followed.
	 */
	@Nullable
	private static Path realPathForComparison(@Nonnull Path absolute, int linksFollowed) {
		for (@Nullable
		Path existing = absolute; existing != null; existing = existing.getParent()) {
			if (Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
				@Nullable
				Path realExisting = realPathOrNull(existing);
				if (realExisting == null) {
					return followLinkToNothing(existing, absolute, linksFollowed);
				}
				return existing.getNameCount() == absolute.getNameCount() ? realExisting
						: realExisting.resolve(absolute.subpath(existing.getNameCount(), absolute.getNameCount()))
								.normalize();
			}
		}
		return absolute.normalize();
	}

	/**
	 * Continues resolving at the target of an existing part of the path that does
	 * not resolve, which is a link to nothing, followed by the rest of the path. A
	 * relative target counts from the link's folder. Anything else, or a link
	 * beyond the limit, as in a loop, gives {@code null}.
	 */
	@Nullable
	private static Path followLinkToNothing(@Nonnull Path link, @Nonnull Path absolute, int linksFollowed) {
		@Nullable
		Path folder = link.getParent();
		if (linksFollowed >= MAX_LINKS_FOLLOWED || folder == null || !Files.isSymbolicLink(link)) {
			return null;
		}
		try {
			@Nonnull
			Path target = folder.resolve(Files.readSymbolicLink(link));
			return realPathForComparison(link.getNameCount() == absolute.getNameCount() ? target
					: target.resolve(absolute.subpath(link.getNameCount(), absolute.getNameCount())), linksFollowed + 1);
		} catch (IOException | UnsupportedOperationException | SecurityException | InvalidPathException unreadable) {
			return null;
		}
	}

	/**
	 * The real location of an existing path, with every link followed, or
	 * {@code null} if it cannot be resolved, as for a link to nothing.
	 */
	@Nullable
	private static Path realPathOrNull(@Nonnull Path existing) {
		try {
			return existing.toRealPath();
		} catch (IOException unresolvable) {
			return null;
		}
	}
	// </editor-fold>

	// <editor-fold desc="Check methods">
	/**
	 * Map of class names to the parameter index containing the append boolean.
	 * <p>
	 * Description: For classes that use a boolean append parameter in their
	 * constructors, this map specifies which parameter index holds the append flag.
	 * When append is false, the operation should be treated as "overwrite" rather
	 * than "create" for existing files.
	 * </p>
	 */
	@Nonnull
	private static final Map<String, Integer> APPEND_PARAMETER_INDEX = Map.ofEntries(
			Map.entry("java.io.FileWriter", -1), // Variable position, check all booleans
			Map.entry("java.io.FileOutputStream", -1), // Variable position, check all booleans
			Map.entry("java.io.PrintWriter", -1) // Variable position, check all booleans
	);

	/**
	 * Checks if the parameters contain an append=false boolean, indicating
	 * overwrite behaviour.
	 * <p>
	 * Description: For legacy I/O classes like FileWriter and FileOutputStream, the
	 * append behaviour is controlled by a boolean parameter. When this parameter is
	 * false, the file is truncated/overwritten rather than appended to, which
	 * should be reported as "overwrite" instead of "create".
	 * </p>
	 *
	 * @param declaringTypeName the fully qualified class name being invoked
	 * @param parameters        the constructor/method parameters
	 * @return true if append=false was found, indicating overwrite behaviour
	 * @since 2.0.0
	 */
	private static boolean hasAppendFalseParameter(@Nonnull String declaringTypeName, @Nullable Object[] parameters) {
		if (parameters == null || parameters.length == 0) {
			return false;
		}

		Integer appendIndex = APPEND_PARAMETER_INDEX.get(declaringTypeName);
		if (appendIndex == null) {
			return false;
		}

		// For variable position (-1), check all boolean parameters
		// The append parameter is typically the last boolean in the constructor
		if (appendIndex == -1) {
			for (int i = parameters.length - 1; i >= 0; i--) {
				Object param = parameters[i];
				if (param instanceof Boolean) {
					// Found a boolean parameter - if it's false, this indicates non-append mode
					return Boolean.FALSE.equals(param);
				}
			}
			return false;
		}

		// For fixed position, check the specific index
		if (appendIndex < parameters.length) {
			Object param = parameters[appendIndex];
			if (param instanceof Boolean) {
				return Boolean.FALSE.equals(param);
			}
		}
		return false;
	}

	/**
	 * Determines the effective action for RandomAccessFile based on its mode string
	 * and context.
	 * <p>
	 * Description: RandomAccessFile uses mode strings ("r", "rw", "rws", "rwd")
	 * instead of boolean parameters. This method maps the mode to the appropriate
	 * action, respecting the pointcut context (defaultAction):
	 * <ul>
	 * <li>"r" - read-only mode → "read" action</li>
	 * <li>"rw", "rws", "rwd" - read-write modes:
	 * <ul>
	 * <li>If defaultAction is "create" → "create" action (user intends to create a
	 * file)</li>
	 * <li>If defaultAction is "delete" → "delete" action (user intends to delete
	 * after use)</li>
	 * <li>Otherwise → "overwrite" action (default for write modes)</li>
	 * </ul>
	 * </li>
	 * </ul>
	 * </p>
	 *
	 * @param parameters    the constructor parameters (File/String, mode)
	 * @param defaultAction the action from the pointcut context
	 * @return the effective action based on the mode and context, or null if no
	 *         mode string found
	 */
	@Nullable
	private static String getRandomAccessFileModeAction(@Nullable Object[] parameters, @Nonnull String defaultAction) {
		if (parameters == null || parameters.length < 2) {
			return null;
		}
		// RandomAccessFile constructor: (File/String file, String mode)
		// The mode is always the second parameter
		Object modeParam = parameters[1];
		if (modeParam instanceof String) {
			String mode = (String) modeParam;
			if ("r".equals(mode)) {
				return "read";
			} else if ("rw".equals(mode) || "rws".equals(mode) || "rwd".equals(mode)) {
				// Write modes always map to "overwrite". The pointcut context (create/read/etc.)
				// is irrelevant for the action classification — what matters is the mode string
				// that the caller explicitly passed. allowNonExisting is set to true in the
				// caller (deriveActionChecks) so that non-existing paths are also enforced.
				return "overwrite";
			}
		}
		return null;
	}

	// <editor-fold desc="Copy/transfer per-parameter role special case (I-114)">

	/**
	 * Checks {@code Files.copy}, {@code FileChannel.transferTo} and
	 * {@code transferFrom} side by side: the copy reads its source and writes its
	 * target, a transfer reads or writes its receiver, and the channel
	 * {@code transferTo} writes to counts as overwritten through its file. The
	 * source of {@code transferFrom} is left to the check made when it was opened.
	 * Each method fires once per action, and {@code true} means the call is
	 * handled.
	 *
	 * @return {@code true} if the call was one of these methods and is handled
	 */
	private boolean checkCopyOrTransferSpecialCase(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nullable Object instance,
			@Nonnull String systemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature, @Nonnull JoinPoint thisJoinPoint) {
		if ("java.nio.file.Files".equals(declaringTypeName) && "copy".equals(methodName)) {
			if ("read".equals(action)) {
				// source (index 0). The other overloads' index-0 argument
				// (InputStream) is not Path-shaped and resolves to no target, so this
				// is a safe no-op for them.
				checkSinglePathRole("read", "pathsAllowedToBeRead", isolateParameter(parameters, 0), false,
						systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			} else if ("overwrite".equals(action)) {
				// destination (index 1): create or overwrite depending on REPLACE_EXISTING.
				boolean replaceExisting = hasReplaceExisting(parameters);
				String resolvedAction = replaceExisting ? "overwrite" : "create";
				String settingKey = replaceExisting ? "pathsAllowedToBeOverwritten" : "pathsAllowedToBeCreated";
				checkSinglePathRole(resolvedAction, settingKey, isolateParameter(parameters, 1), true,
						systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			} else {
				throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
			}
			return true;
		}
		if ("java.nio.channels.FileChannel".equals(declaringTypeName) && "transferTo".equals(methodName)) {
			if ("read".equals(action)) {
				@Nullable
				Path sourcePath = transferChannelPath(instance == null ? new Object[0] : new Object[] { instance });
				if (sourcePath == null) {
					throw new SecurityException(localize("security.advice.file.system.unknown.action", "transfer source"));
				}
				checkSinglePathRole("read", "pathsAllowedToBeRead", new Object[] { sourcePath }, false,
						systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			} else if ("overwrite".equals(action)) {
				@Nullable
				Path targetPath = transferChannelPath(isolateParameter(parameters, 2));
				if (targetPath == null) {
					throw new SecurityException(localize("security.advice.file.system.unknown.action", "transfer target"));
				}
				checkSinglePathRole("overwrite", "pathsAllowedToBeOverwritten", new Object[] { targetPath }, false,
						systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			} else {
				throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
			}
			return true;
		}
		if ("java.nio.channels.FileChannel".equals(declaringTypeName) && "transferFrom".equals(methodName)) {
			if ("overwrite".equals(action)) {
				// receiver (the channel being written TO); the src argument (index 0) is
				// itself a channel and is not checked here — see class-level Javadoc above.
				checkSinglePathRole("overwrite", "pathsAllowedToBeOverwritten",
						instance == null ? new Object[0] : new Object[] { instance }, false, systemMethodToCheck,
						studentCalledMethod, fullMethodSignature, thisJoinPoint);
			} else {
				throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
			}
			return true;
		}
		return false;
	}

	/**
	 * Checks one side of a student's file copy or transfer against one allow-list
	 * and throws a {@code SecurityException} on a violation. No exemption applies:
	 * the student names both paths, so neither is Ares or the JDK at work.
	 */
	private void checkSinglePathRole(@Nonnull String actionLabel, @Nonnull String allowedPathsSettingKey,
			@Nonnull Object[] candidates, boolean allowNonExistingPaths, @Nonnull String systemMethodToCheck,
			@Nullable String studentCalledMethod, @Nonnull String fullMethodSignature,
			@Nonnull JoinPoint thisJoinPoint) {
		if (candidates.length == 0) {
			return;
		}
		@Nullable
		String[] allowedPaths = getValueFromSettings(allowedPathsSettingKey);
		boolean noAllowRuleConfigured = allowedPaths == null || allowedPaths.length == 0;
		@Nullable
		String violation = checkIfVariableCriteriaIsViolated(candidates, allowedPaths, IgnoreValues.NONE,
				allowNonExistingPaths);
		if (violation == null) {
			return;
		}
		throw AresSecurityViolation.create("file", actionLabel, violation, localize("security.advice.illegal.file.execution", systemMethodToCheck,
				localizeAction(actionLabel), violation, describeDeniedCall(thisJoinPoint, fullMethodSignature)
						+ describeCaller(studentCalledMethod),
						buildDenialReason("file", actionLabel, noAllowRuleConfigured)));
	}

	/**
	 * Returns {@code true} if {@code parameters} contains
	 * {@link StandardCopyOption#REPLACE_EXISTING}, scanning into varargs arrays
	 * the same way {@link #collectStandardOpenOptions} does for
	 * {@link StandardOpenOption}.
	 */
	private static boolean hasReplaceExisting(@Nullable Object[] parameters) {
		if (parameters == null) {
			return false;
		}
		for (Object parameter : parameters) {
			if (containsReplaceExisting(parameter)) {
				return true;
			}
		}
		return false;
	}

	private static boolean containsReplaceExisting(@Nullable Object candidate) {
		if (candidate == null) {
			return false;
		}
		if (candidate == StandardCopyOption.REPLACE_EXISTING) {
			return true;
		}
		if (candidate.getClass().isArray()) {
			int length = Array.getLength(candidate);
			for (int i = 0; i < length; i++) {
				if (containsReplaceExisting(Array.get(candidate, i))) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * The file a channel that {@code transferTo} reads from or writes to was
	 * opened on, or {@code null} when it is no file channel of the JDK or its file
	 * cannot be told, in which case the transfer is refused.
	 */
	@Nullable
	private static Path transferChannelPath(@Nonnull Object[] channel) {
		if (channel.length == 0 || !(channel[0] instanceof FileChannel fileChannel)
				|| fileChannel.getClass().getClassLoader() != null) {
			return null;
		}
		return fileChannelPath(fileChannel);
	}

	/**
	 * The path a JDK file channel was opened on, read from its {@code path} field,
	 * exactly as stored, or {@code null} when the channel has none or it cannot be
	 * read.
	 */
	@Nullable
	private static Path fileChannelPath(@Nonnull FileChannel fileChannel) {
		Class<?> currentType = fileChannel.getClass();
		while (currentType != null) {
			try {
				java.lang.reflect.Field pathField = currentType.getDeclaredField("path");
				pathField.setAccessible(true);
				Object path = pathField.get(fileChannel);
				return path instanceof String ? Path.of((String) path) : null;
			} catch (NoSuchFieldException missing) {
				currentType = currentType.getSuperclass();
			} catch (IllegalAccessException | InaccessibleObjectException inaccessible) {
				return null;
			}
		}
		return null;
	}

	/**
	 * Isolates a single parameter into its own one-element array so
	 * {@link #checkIfVariableCriteriaIsViolated} validates only that argument, or
	 * an empty array if {@code index} is out of bounds (e.g. an overload that
	 * doesn't have a parameter at that position).
	 */
	@Nonnull
	private static Object[] isolateParameter(@Nullable Object[] parameters, int index) {
		return (parameters != null && parameters.length > index) ? new Object[] { parameters[index] } : new Object[0];
	}

	/**
	 * Decides a {@code createTempFile} call on its own, since its overloads put a
	 * directory or a name prefix at the same position. The directory the JDK will
	 * really write to, named or default, needs a {@code pathsAllowedToBeCreated}
	 * entry or must be the default temp directory the JVM started with.
	 *
	 * @return {@code true} if the call was {@code createTempFile} and is allowed,
	 *         {@code false} for any other call
	 * @throws SecurityException if the call is not allowed or fits no overload
	 */
	private static boolean checkTempFileCreationSpecialCase(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nonnull String systemMethodToCheck,
			@Nullable String studentCalledMethod, @Nonnull String fullMethodSignature,
			@Nonnull JoinPoint thisJoinPoint) {
		if (!isTempFileCreation(declaringTypeName, methodName)) {
			return false;
		}
		if (!"create".equals(action)) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
		}
		@Nullable
		Object explicitDirectory = resolveExplicitTempDirectory(declaringTypeName, parameters, systemMethodToCheck,
				fullMethodSignature);
		@Nonnull
		Object effectiveDirectory = explicitDirectory != null ? explicitDirectory
				: resolveDefaultTempDirectory(declaringTypeName);
		requireDirectoryAllowedForTempFiles(effectiveDirectory, systemMethodToCheck, studentCalledMethod,
				fullMethodSignature, thisJoinPoint);
		return true;
	}

	/**
	 * Tells whether a call is {@code Files.createTempFile} or
	 * {@code File.createTempFile}.
	 *
	 * @param declaringTypeName the class that declares the called method
	 * @param methodName        the called method
	 * @return {@code true} for either of the two methods
	 */
	private static boolean isTempFileCreation(@Nonnull String declaringTypeName, @Nonnull String methodName) {
		return "createTempFile".equals(methodName)
				&& ("java.nio.file.Files".equals(declaringTypeName) || "java.io.File".equals(declaringTypeName));
	}

	/**
	 * Returns the directory a {@code createTempFile} call names, or {@code null}
	 * when it names none. {@code Files.createTempFile} takes three arguments, or
	 * four with the directory first; {@code File.createTempFile} takes two, or
	 * three with the directory last, where {@code null} means the default one.
	 *
	 * @return the directory argument, or {@code null} for the default directory
	 * @throws SecurityException if the arguments fit neither overload
	 */
	@Nullable
	private static Object resolveExplicitTempDirectory(@Nonnull String declaringTypeName,
			@Nullable Object[] parameters, @Nonnull String systemMethodToCheck, @Nonnull String fullMethodSignature) {
		boolean isFilesMethod = "java.nio.file.Files".equals(declaringTypeName);
		int count = parameters == null ? -1 : parameters.length;
		if ((isFilesMethod && count == 3) || (!isFilesMethod && count == 2)) {
			return null;
		}
		if (isFilesMethod && count == 4 && parameters[0] instanceof Path) {
			return parameters[0];
		}
		if (!isFilesMethod && count == 3 && (parameters[2] == null || parameters[2] instanceof File)) {
			return parameters[2];
		}
		throw AresSecurityViolation.create(UNINSPECTABLE, "create", fullMethodSignature,
				localize("security.advice.file.system.malformed.temp.file.creation", systemMethodToCheck,
						fullMethodSignature));
	}

	/**
	 * Returns the directory a {@code createTempFile} call without one writes to.
	 * {@code Files} uses the {@code java.io.tmpdir} the JVM started with, as a path
	 * that is not followed until the file is created; {@code File} uses the JDK's
	 * own copy, which on JDK 17 is taken from the property when first used.
	 *
	 * @param declaringTypeName the class that declares the called method
	 * @return the directory the JDK will write to
	 * @throws SecurityException if Ares cannot find out which directory that is
	 */
	@Nonnull
	private static Object resolveDefaultTempDirectory(@Nonnull String declaringTypeName) {
		if ("java.io.File".equals(declaringTypeName)) {
			return readJdkFileTempDirectory();
		}
		requireStartUpProperties();
		@Nullable
		String startUpDirectory = startUpProperty("java.io.tmpdir");
		if (startUpDirectory == null) {
			throw new SecurityException(localize("security.advice.startup.properties.unavailable"));
		}
		return Path.of(startUpDirectory);
	}

	/**
	 * Prepares the JDK class behind {@code File.createTempFile}'s default directory
	 * before this advice's guard is entered. Preparing it creates a
	 * {@code SecureRandom}, which can run student code such as a provider, and that
	 * code must stay checked. A failure is left to the later read, which refuses.
	 *
	 * @param thisJoinPoint the intercepted call
	 */
	private static void initialiseJdkFileTempDirectoryBeforeTheGuard(@Nonnull JoinPoint thisJoinPoint) {
		if (!"java.io.File".equals(thisJoinPoint.getSignature().getDeclaringTypeName())
				|| !"createTempFile".equals(thisJoinPoint.getSignature().getName())) {
			return;
		}
		try {
			Class.forName(JDK_FILE_TEMP_DIRECTORY_HOLDER, true, null);
		} catch (ClassNotFoundException | LinkageError unprepared) {
			return;
		}
	}

	/**
	 * Reads the directory {@code File.createTempFile} without a directory writes
	 * to, from the JDK class that keeps it, which was prepared before the guard.
	 * That class must hold exactly one static {@code File}. Needs the JVM argument
	 * {@code --add-opens java.base/java.io=ALL-UNNAMED}.
	 *
	 * @return the directory the JDK will write to
	 * @throws SecurityException if the directory cannot be read
	 */
	@Nonnull
	private static File readJdkFileTempDirectory() {
		@Nullable
		Object directory;
		try {
			@Nullable
			java.lang.reflect.Field holderField = findSingleStaticFileField(
					Class.forName(JDK_FILE_TEMP_DIRECTORY_HOLDER, false, null));
			if (holderField == null) {
				throw new SecurityException(localize("security.advice.temp.directory.holder.unreadable"));
			}
			holderField.setAccessible(true);
			directory = holderField.get(null);
		} catch (ReflectiveOperationException | InaccessibleObjectException | LinkageError unreadable) {
			throw new SecurityException(localize("security.advice.temp.directory.holder.unreadable"), unreadable);
		}
		if (directory instanceof File file) {
			return file;
		}
		throw new SecurityException(localize("security.advice.temp.directory.holder.unreadable"));
	}

	/**
	 * Returns the only static field of type {@code File} a class declares, or
	 * {@code null} if it declares none or more than one.
	 *
	 * @param holder the class to search
	 * @return the field, or {@code null}
	 */
	@Nullable
	private static java.lang.reflect.Field findSingleStaticFileField(@Nonnull Class<?> holder) {
		@Nullable
		java.lang.reflect.Field found = null;
		for (java.lang.reflect.Field field : holder.getDeclaredFields()) {
			if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) && field.getType() == File.class) {
				if (found != null) {
					return null;
				}
				found = field;
			}
		}
		return found;
	}

	/**
	 * Allows a {@code createTempFile} directory that {@code pathsAllowedToBeCreated}
	 * covers, or that is exactly the default temp directory the JVM started with.
	 * Ares's own internal file names grant nothing here, since a student can name a
	 * directory after them.
	 *
	 * @throws SecurityException if neither holds
	 */
	private static void requireDirectoryAllowedForTempFiles(@Nonnull Object explicitDirectory,
			@Nonnull String systemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature, @Nonnull JoinPoint thisJoinPoint) {
		@Nullable
		String[] allowedPaths = getValueFromSettings("pathsAllowedToBeCreated");
		@Nullable
		String violation = checkIfVariableCriteriaIsViolated(new Object[] { explicitDirectory }, allowedPaths,
				IgnoreValues.NONE, true);
		if (violation == null || isTrustedDefaultTempDirectory(explicitDirectory)) {
			return;
		}
		boolean noAllowRuleConfigured = allowedPaths == null || allowedPaths.length == 0;
		throw AresSecurityViolation.create("file", "create", violation, localize("security.advice.illegal.file.execution", systemMethodToCheck,
				localizeAction("create"), violation, describeDeniedCall(thisJoinPoint, fullMethodSignature)
						+ describeCaller(studentCalledMethod),
						buildDenialReason("file", "create", noAllowRuleConfigured)));
	}

	/**
	 * Tells whether a directory, with links followed before any {@code ..}, is
	 * exactly the default temporary directory the JVM started with. A
	 * subdirectory, a link leading elsewhere or a directory that does not resolve
	 * does not count.
	 *
	 * @param explicitDirectory the directory, a {@code Path} or a {@code File}
	 * @return true only for that directory itself
	 * @throws SecurityException if the start-up values cannot be read
	 */
	private static boolean isTrustedDefaultTempDirectory(@Nonnull Object explicitDirectory) {
		requireStartUpProperties();
		if (TRUSTED_DEFAULT_TEMP_DIRECTORY == null) {
			return false;
		}
		try {
			@Nullable
			Path candidate = variableToGivenPath(explicitDirectory);
			return candidate != null && candidate.toRealPath().equals(TRUSTED_DEFAULT_TEMP_DIRECTORY);
		} catch (IOException | InvalidPathException unresolvable) {
			return false;
		}
	}

	// </editor-fold>

	/**
	 * Lists what a file call is checked for: from its open options, map mode,
	 * {@code RandomAccessFile} mode or append flag, else the pointcut's action. A
	 * read-pointcut call that opens for reading is always checked for read. Options
	 * naming no action use the pointcut's action; a create pointcut then checks
	 * nothing.
	 *
	 * @param defaultAction     the pointcut's action
	 * @param declaringTypeName called class
	 * @param parameters        call arguments
	 * @return action and allow-missing-path pairs
	 */
	private static List<Map.Entry<String, Boolean>> deriveActionChecks(@Nonnull String defaultAction,
			@Nonnull String declaringTypeName, @Nullable Object[] parameters) {
		Set<StandardOpenOption> options = extractStandardOpenOptions(parameters);
		Map<String, Boolean> actions = new LinkedHashMap<>();

		// Check for FileChannel.MapMode first - this handles FileChannel.map() calls
		FileChannel.MapMode mapMode = extractMapMode(parameters);
		if (mapMode != null) {
			if (mapMode == FileChannel.MapMode.READ_ONLY) {
				// READ_ONLY mapping is just a read operation
				actions.put("read", false);
			} else {
				// READ_WRITE or PRIVATE mapping can modify the file
				actions.put("overwrite", false);
			}
			List<Map.Entry<String, Boolean>> result = new ArrayList<>(actions.size());
			actions.forEach((act, allowNonExisting) -> result.add(Map.entry(act, allowNonExisting)));
			return result;
		}

		boolean hasDeleteOnClose = options.contains(StandardOpenOption.DELETE_ON_CLOSE);

		if (hasDeleteOnClose) {
			actions.put("delete", false);
		} else {
			boolean hasCreateNew = options.contains(StandardOpenOption.CREATE_NEW);
			boolean hasWrite = options.contains(StandardOpenOption.WRITE)
					|| options.contains(StandardOpenOption.APPEND)
					|| options.contains(StandardOpenOption.TRUNCATE_EXISTING);

			if (hasCreateNew && hasWrite) {
				// Primary intent is file creation; WRITE is just an implementation detail
				actions.put("create", true);
			} else {
				// Standard processing for other option combinations
				for (StandardOpenOption option : options) {
					switch (option) {
					case CREATE:
					case CREATE_NEW:
						actions.merge("create", true, Boolean::logicalOr);
						break;
					case WRITE:
					case APPEND:
					case TRUNCATE_EXISTING:
						actions.merge("overwrite", false, Boolean::logicalOr);
						break;
					case READ:
						// Validate read against the read allow-list even when write options are
						// also present: a READ+WRITE channel can read the file's contents, so a
						// file that is overwrite-allowed but not read-allowed must not be
						// readable through it. The "overwrite" check is added separately above.
						actions.merge("read", false, Boolean::logicalOr);
						break;
					case DELETE_ON_CLOSE:
						actions.merge("delete", false, Boolean::logicalOr);
						break;
					default:
						break;
					}
				}
			}
		}

		if ("read".equals(defaultAction) && !options.isEmpty() && opensForReading(options)) {
			actions.merge("read", false, Boolean::logicalOr);
		}

		// Semantic rule 1: when both "create" (from CREATE option) and "overwrite" (from WRITE option)
		// are present, the primary intent is "write to file, creating if not exists" = overwrite.
		// Merge into a single "overwrite" check with allowNonExisting=true so that non-existing
		// paths are also validated.
		if (actions.containsKey("create") && actions.containsKey("overwrite")) {
			Boolean createAllows = actions.get("create");
			Boolean overwriteAllows = actions.get("overwrite");
			actions.remove("create");
			actions.put("overwrite",
					(createAllows != null && createAllows) || (overwriteAllows != null && overwriteAllows));
		}

		// Semantic rule 2: when the method is in the "overwrite" pointcut (defaultAction="overwrite")
		// but OpenOptions only produced "create" (e.g. Files.writeString(path, s, CREATE) — no WRITE
		// option), the operation is still semantically "write data to file" = overwrite.
		// Exception: CREATE_NEW genuinely means "create a new file; fail if it already exists".
		if ("overwrite".equals(defaultAction) && actions.size() == 1 && actions.containsKey("create")
				&& !options.contains(StandardOpenOption.CREATE_NEW)) {
			Boolean allowNonExisting = actions.get("create");
			actions.remove("create");
			actions.put("overwrite", allowNonExisting);
		}

		if (actions.isEmpty()) {
			if (!options.isEmpty() && "create".equals(defaultAction)) {
				return Collections.emptyList();
			}
			// Check for RandomAccessFile mode string first
			if ("java.io.RandomAccessFile".equals(declaringTypeName)) {
				String modeAction = getRandomAccessFileModeAction(parameters, defaultAction);
				if (modeAction != null) {
					// RandomAccessFile write modes can create files that don't exist yet,
					// so always check the path even when the file is absent.
					boolean allowNonExisting = !"read".equals(modeAction);
					actions.put(modeAction, allowNonExisting);
				} else {
					actions.put(defaultAction, shouldAllowNonExistingByDefault(defaultAction));
				}
			}
			// Check for legacy I/O classes with boolean append parameter
			// If append=false is detected, change "create" to "overwrite" since the file
			// will be truncated
			else {
				String effectiveAction = defaultAction;
				if ("create".equals(defaultAction) && hasAppendFalseParameter(declaringTypeName, parameters)) {
					effectiveAction = "overwrite";
				}
				actions.put(effectiveAction, shouldAllowNonExistingByDefault(effectiveAction));
			}
		}

		List<Map.Entry<String, Boolean>> result = new ArrayList<>(actions.size());
		actions.forEach((act, allowNonExistingPathsToBeConsidered) -> result.add(Map.entry(act, allowNonExistingPathsToBeConsidered)));
		return result;
	}

	/**
	 * Tells whether the Java runtime opens a file for reading with these options:
	 * when {@code READ} is given, or when neither {@code WRITE} nor {@code APPEND}
	 * is.
	 *
	 * @param options open options of the call
	 * @return {@code true} if the opened channel can read the file
	 */
	private static boolean opensForReading(@Nonnull Set<StandardOpenOption> options) {
		return options.contains(StandardOpenOption.READ)
				|| !(options.contains(StandardOpenOption.WRITE) || options.contains(StandardOpenOption.APPEND));
	}

	/**
	 * Determines whether the default action allows paths that do not yet exist.
	 * <p>
	 * Description: The create action is the only one that implicitly authorises
	 * interactions with non-existing paths. All other actions require the path to
	 * be present.
	 * </p>
	 *
	 * @param action action identifier to evaluate
	 * @return {@code true} if paths may be missing, {@code false} otherwise
	 * @since 2.0.0
	 */
	private static boolean shouldAllowNonExistingByDefault(@Nonnull String action) {
		return "create".equals(action) || "delete".equals(action);
	}

	/**
	 * Extracts all {@link StandardOpenOption}s from the provided method arguments.
	 * <p>
	 * Description: Traverses arrays, collections, and nested option containers to
	 * normalise the input into an {@link EnumSet} of distinct
	 * {@link StandardOpenOption} values.
	 * </p>
	 *
	 * @param parameters intercepted method arguments
	 * @return set of discovered {@link StandardOpenOption}s (empty if none found)
	 * @since 2.0.0
	 */
	private static Set<StandardOpenOption> extractStandardOpenOptions(@Nullable Object[] parameters) {
		EnumSet<StandardOpenOption> collectedOptions = EnumSet.noneOf(StandardOpenOption.class);
		if (parameters == null) {
			return collectedOptions;
		}
		for (@Nullable
		Object parameter : parameters) {
			collectStandardOpenOptions(parameter, collectedOptions);
		}
		return collectedOptions;
	}

	/**
	 * Extracts a {@link FileChannel.MapMode} from method parameters if present.
	 * <p>
	 * Description: Scans parameters looking for a MapMode instance, which indicates
	 * whether a FileChannel.map() operation is read-only or read-write.
	 * </p>
	 *
	 * @param parameters intercepted method arguments
	 * @return the MapMode if found, or null if not present
	 * @since 2.0.0
	 */
	@Nullable
	private static FileChannel.MapMode extractMapMode(@Nullable Object[] parameters) {
		if (parameters == null) {
			return null;
		}
		for (Object parameter : parameters) {
			if (parameter instanceof FileChannel.MapMode) {
				return (FileChannel.MapMode) parameter;
			}
		}
		return null;
	}

	/**
	 * Collects {@link StandardOpenOption}s from a single candidate object.
	 * <p>
	 * Description: Supports direct {@link StandardOpenOption} instances, the wider
	 * {@link OpenOption} abstraction, arrays, and {@link Collection} containers,
	 * recursing into nested structures where required.
	 * </p>
	 *
	 * @param candidate potential holder of {@link StandardOpenOption}s
	 * @param target    accumulation set for discovered options
	 * @since 2.0.0
	 */
	private static void collectStandardOpenOptions(@Nullable Object candidate,
			@Nonnull EnumSet<StandardOpenOption> target) {
		if (candidate == null) {
			return;
		}
		if (candidate instanceof StandardOpenOption) {
			target.add((StandardOpenOption) candidate);
		} else if (candidate instanceof OpenOption) {
			if (candidate instanceof StandardOpenOption) {
				target.add((StandardOpenOption) candidate);
			}
		} else if (candidate instanceof Collection<?>) {
			Collection<?> collection = (Collection<?>) candidate;
			for (Object element : collection) {
				collectStandardOpenOptions(element, target);
			}
		} else if (candidate.getClass().isArray()) {
			Class<?> componentType = candidate.getClass().getComponentType();
			if (componentType != null && OpenOption.class.isAssignableFrom(componentType)) {
				int length = Array.getLength(candidate);
				for (int i = 0; i < length; i++) {
					collectStandardOpenOptions(Array.get(candidate, i), target);
				}
			}
		}
	}

	/**
	 * Tells whether a read is of a {@code .jar} inside the Maven repository or the
	 * Java installation the JVM started with, which is allowed whoever reads it. The
	 * repository is matched as a directory, so a student's own
	 * {@code .m2/repository} folder elsewhere does not count.
	 *
	 * @param path the already-resolved path under inspection
	 * @return true for such a {@code .jar} read
	 * @throws SecurityException if the JVM's start-up values cannot be read
	 */
	private static boolean isSystemJarReadExempt(@Nonnull String path) {
		if (!path.endsWith(".jar")) {
			return false;
		}
		requireStartUpProperties();
		return isPathWithin(path, TRUSTED_MAVEN_REPOSITORY) || isPathWithin(path, TRUSTED_JAVA_HOME);
	}

	/**
	 * Resolves the Maven local repository root from the start-up value of
	 * {@code maven.repo.local}, with the conventional {@code ~/.m2/repository}
	 * fallback. Returns {@code null} when neither can be determined.
	 *
	 * @return the Maven repository root, or {@code null}
	 */
	@Nullable
	private static String resolveTrustedMavenRepository() {
		String mavenRepository = startUpProperty("maven.repo.local");
		if (mavenRepository == null || mavenRepository.isEmpty()) {
			String userHome = startUpProperty("user.home");
			if (userHome == null) {
				return null;
			}
			mavenRepository = userHome + File.separator + ".m2" + File.separator + "repository";
		}
		return mavenRepository;
	}

	/**
	 * Reads the system properties as this JVM started with them, or returns
	 * {@code null} if this JVM does not let Ares read them.
	 *
	 * @return the start-up properties, or {@code null}
	 */
	@Nullable
	private static Map<String, String> readStartUpPropertiesOrNull() {
		try {
			return readStartUpProperties();
		} catch (ReflectiveOperationException | RuntimeException | LinkageError unreadable) {
			return null;
		}
	}

	/**
	 * Copies the system properties as this JVM started with them from the JDK's own
	 * record, which {@code System.setProperty} does not change. The JDK hands out a
	 * view of a mutable map, so only a copy stays fixed.
	 *
	 * @return a copy of the start-up properties
	 * @throws ReflectiveOperationException if the JDK does not let Ares read them
	 */
	@SuppressWarnings("unchecked")
	@Nonnull
	private static Map<String, String> readStartUpProperties() throws ReflectiveOperationException {
		return Map.copyOf((Map<String, String>) Map.class.cast(
				Class.forName(START_UP_PROPERTIES_CLASS).getMethod("getSavedProperties").invoke(null)));
	}

	/**
	 * Returns one system property as this JVM started with it, or {@code null} if
	 * it was not set or the start-up properties cannot be read.
	 *
	 * @param key the property name
	 * @return the start-up value, or {@code null}
	 */
	@Nullable
	private static String startUpProperty(@Nonnull String key) {
		return START_UP_PROPERTIES == null ? null : START_UP_PROPERTIES.get(key);
	}

	/**
	 * Refuses the current check when it depends on the JVM's start-up values and
	 * Ares cannot read them, naming the JVM argument that would let it, with the
	 * JDK's own reason attached.
	 *
	 * @throws SecurityException if the start-up properties cannot be read
	 */
	private static void requireStartUpProperties() {
		if (START_UP_PROPERTIES != null) {
			return;
		}
		try {
			readStartUpProperties();
		} catch (ReflectiveOperationException | RuntimeException | LinkageError unreadable) {
			throw new SecurityException(localize("security.advice.startup.properties.unavailable"), unreadable);
		}
		throw new SecurityException(localize("security.advice.startup.properties.unavailable"));
	}

	/**
	 * Resolves a directory to its real location with links followed, or returns
	 * {@code null} if there is no directory name or it does not resolve.
	 *
	 * @param directory the directory name, or {@code null}
	 * @return the real directory, or {@code null}
	 */
	@Nullable
	private static Path resolveRealDirectory(@Nullable String directory) {
		if (directory == null) {
			return null;
		}
		try {
			return Path.of(directory).toRealPath();
		} catch (IOException | InvalidPathException | SecurityException unresolvable) {
			return null;
		}
	}

	/**
	 * Tells whether a path lies at or below a directory, comparing whole path
	 * elements, so {@code /opt/jdk-17-evil} is not below {@code /opt/jdk-17}. A
	 * path without {@code ..} is compared as written; one with {@code ..} where
	 * the file system takes it, with links followed on both sides.
	 *
	 * @param path      the path, as given
	 * @param directory the directory, or null
	 * @return true if the path is within the directory
	 */
	private static boolean isPathWithin(@Nonnull String path, @Nullable String directory) {
		if (directory == null || directory.isBlank()) {
			return false;
		}
		try {
			Path candidate = Path.of(path).toAbsolutePath();
			if (hasParentStep(candidate)) {
				@Nullable
				Path realCandidate = realPathForComparison(candidate);
				@Nullable
				Path realDirectory = realPathForComparison(Path.of(directory));
				return realCandidate != null && realDirectory != null && realCandidate.startsWith(realDirectory);
			}
			Path base = Path.of(directory).toAbsolutePath().normalize();
			return candidate.normalize().startsWith(base);
		} catch (InvalidPathException ignored) {
			return false;
		}
	}

	/**
	 * Tells whether a path has a {@code ..} element, whose meaning depends on the
	 * links before it.
	 *
	 * @param path the path as given
	 * @return true if one of its elements is {@code ..}
	 */
	private static boolean hasParentStep(@Nonnull Path path) {
		for (Path element : path) {
			if ("..".equals(element.toString())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Tells whether an access is the JVM's own: a read under the Java installation
	 * the JVM started with, or a load of a native library there, by its
	 * path. Other actions are never exempt.
	 *
	 * @param action the file-system action under inspection
	 * @param path   the already-resolved path under inspection
	 * @return true if the access is exempt
	 * @throws SecurityException if the JVM's start-up values cannot be read
	 */
	private static boolean isExemptSystemFileAccess(@Nonnull String action, @Nonnull String path) {
		if (!"read".equals(action) && !"execute".equals(action)) {
			return false;
		}
		requireStartUpProperties();
		if (!isPathWithin(path, TRUSTED_JAVA_HOME)) {
			return false;
		}
		if ("read".equals(action)) {
			return true;
		}
		if ("execute".equals(action)) {
			for (String suffix : NATIVE_LIBRARY_SUFFIXES) {
				if (path.endsWith(suffix)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Validates a file system interaction against security policies.
	 * <p>
	 * Description: Verifies that the specified action (read, overwrite, create,
	 * execute, delete) complies with allowed paths and call stack criteria. Throws
	 * SecurityException if a policy violation is detected.
	 *
	 * @param action        the file system action being performed
	 * @param thisJoinPoint the join point of the method being executed
	 * @throws SecurityException if unauthorised access is detected
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	public void checkFileSystemInteraction(@Nonnull String action, @Nonnull JoinPoint thisJoinPoint) {
		// Re-entrancy guard: under load-time weaving the advice body's own file-system
		// and stack-walk work is itself woven and re-enters this advice on the same
		// thread, causing unbounded recursion (and ClassCircularityError during class
		// loading). Skip nested invocations (trusted Ares internals); enforce only the
		// outermost one.
		if (isAdviceInProgress()) {
			return;
		}
		initialiseJdkFileTempDirectoryBeforeTheGuard(thisJoinPoint);
		if (!enterAdvice()) {
			return;
		}
		try {
			checkFileSystemInteractionImpl(action, thisJoinPoint);
		} finally {
			exitAdvice();
		}
	}

	/**
	 * Accepts archives loaded by a trusted JDK loader. A student subclass could
	 * override {@code size()} and run code while the advice guard is active.
	 *
	 * @param instance          the receiver
	 * @param declaringTypeName the intercepted method's owner
	 * @return whether the receiver fits the archive method's owner
	 * @throws SecurityException if a student loader owns the receiver
	 */
	private static boolean isJdkArchiveReceiver(@Nullable Object instance, @Nonnull String declaringTypeName) {
		if (!(instance instanceof ZipFile)
				|| !("java.util.jar.JarFile".equals(declaringTypeName) && instance instanceof JarFile
						|| "java.util.zip.ZipFile".equals(declaringTypeName))) {
			return false;
		}
		requireTrustedRuntimeType(instance);
		return true;
	}

	/**
	 * Tells whether the call reads an entry of a {@code JarFile} or
	 * {@code ZipFile} that is already open. Opening the archive is still checked
	 * against the policy, and the entry call names no file of its own, so the
	 * entry read is allowed, exactly as on the instrumentation backend.
	 *
	 * @param action            the file-system action being checked
	 * @param declaringTypeName the class of the intercepted method
	 * @param thisJoinPoint     the intercepted call
	 * @return {@code true} for a read of an entry, never for opening the archive
	 */
	private static boolean isEntryReadOnOpenArchive(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull JoinPoint thisJoinPoint) {
		if (!"read".equals(action) || !(thisJoinPoint.getSignature() instanceof MethodSignature signature)
				|| !(thisJoinPoint.getTarget() instanceof ZipFile archive)
				|| !isJdkArchiveReceiver(archive, declaringTypeName)) {
			return false;
		}
		Object[] arguments = thisJoinPoint.getArgs();
		Class<?>[] parameterTypes = signature.getParameterTypes();
		boolean entryCall = "entries".equals(signature.getName())
				&& parameterTypes != null && parameterTypes.length == 0 && arguments != null && arguments.length == 0;
		boolean streamCall = "getInputStream".equals(signature.getName())
				&& parameterTypes != null && parameterTypes.length == 1 && ZipEntry.class.equals(parameterTypes[0]) && arguments != null
				&& arguments.length == 1 && arguments[0] instanceof ZipEntry;
		if (!entryCall && !streamCall) {
			return false;
		}
		try {
			archive.size();
			return true;
		} catch (IllegalStateException closed) {
			return false;
		}
	}

	/**
	 * Performs the file check behind {@link #checkFileSystemInteraction}, which calls it
	 * only for the outermost advice on a thread. Throws a {@link SecurityException}
	 * naming the blocked file operation when the policy forbids it.
	 *
	 * @param action the raw action name, which drives every decision
	 * @param thisJoinPoint the join point of the intercepted call
	 */
	private void checkFileSystemInteractionImpl(@Nonnull String action, @Nonnull JoinPoint thisJoinPoint) {
		@Nullable
		final String aopMode = getValueFromSettings("aopMode");
		if (aopMode == null || !aopMode.equals("ASPECTJ")) {
			return;
		}
		@Nullable
		final String restrictedPackage = getValueFromSettings("restrictedPackage");
		if (isProjectSourcesFinderInProgress()) {
			return;
		}
		@Nullable
		final String[] allowedClasses = getValueFromSettings("allowedListedClasses");
		@Nonnull
		Object[] parameters = thisJoinPoint.getArgs();
		@Nullable
		Object instance = thisJoinPoint.getTarget();
		@Nonnull
		String methodName;
		@Nonnull
		String declaringTypeName;
		@Nonnull
		String fullMethodSignature;
		try {
			methodName = thisJoinPoint.getSignature().getName();
			declaringTypeName = thisJoinPoint.getSignature().getDeclaringTypeName();
			fullMethodSignature = formatSignature(thisJoinPoint.getSignature());
		} catch (RuntimeException malformed) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "malformed method"), malformed);
		}
		if (methodName == null || methodName.isBlank() || declaringTypeName == null || declaringTypeName.isBlank()) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "malformed method"));
		}
		@Nonnull
		Object[] attributes = new Object[0];
		if (instance != null) {
			try {
				@Nonnull
				java.lang.reflect.Field[] fields = declaredFieldsInNameOrder(instance.getClass());
				attributes = new Object[fields.length];
				for (int i = 0; i < fields.length; i++) {
					if (java.lang.reflect.Modifier.isStatic(fields[i].getModifiers())) {
						continue;
					}
					try {
						fields[i].setAccessible(true);
						attributes[i] = fields[i].get(instance);
					} catch (InaccessibleObjectException | IllegalAccessException | SecurityException
							| IllegalArgumentException | NullPointerException | ExceptionInInitializerError e) {
						continue;
					}
				}
			} catch (SecurityException e) {
				throw e;
			}
		}
		@Nullable
		String systemMethodToCheck = (restrictedPackage == null) ? null
				: checkIfCallstackCriteriaIsViolated(restrictedPackage, allowedClasses, declaringTypeName, methodName);
		if (systemMethodToCheck == null) {
			return;
		}
		if (("java.util.jar.JarFile".equals(declaringTypeName) || "java.util.zip.ZipFile".equals(declaringTypeName))
				&& ("entries".equals(methodName) || "getInputStream".equals(methodName))
				&& !isJdkArchiveReceiver(instance, declaringTypeName)) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "archive receiver"));
		}
		@Nullable
		String studentCalledMethod = findFirstMethodOutsideOfRestrictedPackage(restrictedPackage);
		List<Map.Entry<String, Boolean>> actionsToValidate = deriveActionChecks(action, declaringTypeName, parameters);
		refuseDirectoryRelativePath(action, parameters, instance, systemMethodToCheck, thisJoinPoint,
				fullMethodSignature, studentCalledMethod);
		refuseChangeOfProtectedPath(actionsToValidate, declaringTypeName, methodName, fullMethodSignature, attributes,
				parameters, instance, systemMethodToCheck, studentCalledMethod, thisJoinPoint);
		if (checkCopyOrTransferSpecialCase(action, declaringTypeName, methodName, parameters, instance,
				systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint)) {
			return;
		}
		if (checkTempFileCreationSpecialCase(action, declaringTypeName, methodName, parameters, systemMethodToCheck,
				studentCalledMethod, fullMethodSignature, thisJoinPoint)) {
			return;
		}
		if (isPreferencesBackingStore(declaringTypeName)) {
			@Nullable
			final String[] allowedPreferencePaths = getValueFromSettings(switch (action) {
			case "read" -> "pathsAllowedToBeRead";
			case "overwrite" -> "pathsAllowedToBeOverwritten";
			case "create" -> "pathsAllowedToBeCreated";
			case "execute" -> "pathsAllowedToBeExecuted";
			case "delete" -> "pathsAllowedToBeDeleted";
			default -> throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
			});
			if (!allowsAllPaths(allowedPreferencePaths)) {
				throw AresSecurityViolation.create("file", action, PREFERENCES_BACKING_STORE, localize("security.advice.illegal.file.execution", systemMethodToCheck,
						localizeAction(action), PREFERENCES_BACKING_STORE,
						describeDeniedCall(thisJoinPoint, fullMethodSignature) + describeCaller(studentCalledMethod),
						buildDenialReason("file", action, allowedPreferencePaths == null || allowedPreferencePaths.length == 0)));
			}
			return;
		}
		if (isEntryReadOnOpenArchive(action, declaringTypeName, thisJoinPoint)) {
			return;
		}
		@Nullable
		Object[] checkedParameters = logFilesToCheck(declaringTypeName, methodName, parameters);
		for (Map.Entry<String, Boolean> actionCheck : actionsToValidate) {
			String actionToCheck = actionCheck.getKey();
			boolean allowNonExistingPaths = Boolean.TRUE.equals(actionCheck.getValue());
			boolean isWriteAliasedAsCreate = "create".equals(actionToCheck)
					&& ("java.io.FileOutputStream".equals(declaringTypeName)
							|| "java.io.FileWriter".equals(declaringTypeName)
							|| "java.io.PrintWriter".equals(declaringTypeName)
							|| ("java.nio.file.Files".equals(declaringTypeName)
									&& ("newBufferedWriter".equals(methodName)
											|| "newOutputStream".equals(methodName))));
			String messageAction = isWriteAliasedAsCreate ? "overwrite" : actionToCheck;
			@Nullable
			final String[] allowedPaths = getValueFromSettings(switch (actionToCheck) {
			case "read" -> "pathsAllowedToBeRead";
			case "overwrite" -> "pathsAllowedToBeOverwritten";
			case "create" -> "pathsAllowedToBeCreated";
			case "execute" -> "pathsAllowedToBeExecuted";
			case "delete" -> "pathsAllowedToBeDeleted";
			default -> throw new SecurityException(localize("security.advice.file.system.unknown.action", actionToCheck));
			});
			boolean noAllowRuleConfigured = allowedPaths == null || allowedPaths.length == 0;
			@Nullable
			String illegallyInteractedThroughParameter = (checkedParameters == null || checkedParameters.length == 0) ? null
					: checkIfVariableCriteriaIsViolated(checkedParameters, allowedPaths,
							parameterIgnoreValues(extractMethodNameWithoutModifiers(fullMethodSignature), methodName,
									instance),
							allowNonExistingPaths);
			if (illegallyInteractedThroughParameter != null) {
				boolean isClassLoaderAccess = illegallyInteractedThroughParameter.endsWith(".class")
						&& (isClassLoadingInProgress()
								|| (studentCalledMethod != null
										&& (studentCalledMethod.startsWith("java.lang.Class.forName")
												|| studentCalledMethod.startsWith("java.lang.ClassLoader")
												|| studentCalledMethod.startsWith("jdk.internal.loader"))));
				boolean isSystemJarRead = !isClassLoaderAccess && "read".equals(actionToCheck)
						&& isSystemJarReadExempt(illegallyInteractedThroughParameter);
				boolean isExemptSystemFileAccess = !isClassLoaderAccess && !isSystemJarRead
						&& isExemptSystemFileAccess(actionToCheck, illegallyInteractedThroughParameter);
				if (!isClassLoaderAccess && !isSystemJarRead && !isExemptSystemFileAccess) {
					throw AresSecurityViolation.create("file", actionToCheck, illegallyInteractedThroughParameter, localize(
							"security.advice.illegal.file.execution", systemMethodToCheck, localizeAction(messageAction),
							illegallyInteractedThroughParameter,
							describeDeniedCall(thisJoinPoint, fullMethodSignature)
									+ describeCaller(studentCalledMethod),
									buildDenialReason("file", actionToCheck, noAllowRuleConfigured)));
				}
			}
			@Nullable
			String illegallyInteractedThroughReceiver = instance == null ? null
					: checkIfVariableCriteriaIsViolated(new Object[] { instance }, allowedPaths, IgnoreValues.NONE,
							allowNonExistingPaths);
			if (illegallyInteractedThroughReceiver != null) {
				boolean isInternalAllowed = illegallyInteractedThroughReceiver.endsWith(".class")
						&& isClassLoadingInProgress();

				if (!isInternalAllowed && "read".equals(actionToCheck)
						&& isSystemJarReadExempt(illegallyInteractedThroughReceiver)) {
					isInternalAllowed = true;
				}
				if (!isInternalAllowed && isExemptSystemFileAccess(actionToCheck, illegallyInteractedThroughReceiver)) {
					isInternalAllowed = true;
				}

				if (!isInternalAllowed) {
					throw AresSecurityViolation.create("file", actionToCheck, illegallyInteractedThroughReceiver, localize(
							"security.advice.illegal.file.execution", systemMethodToCheck, localizeAction(messageAction),
							illegallyInteractedThroughReceiver,
							describeDeniedCall(thisJoinPoint, fullMethodSignature)
									+ describeCaller(studentCalledMethod),
									buildDenialReason("file", actionToCheck, noAllowRuleConfigured)));
				}
			}
			@Nullable
			String illegallyInteractedThroughAttribute = (attributes == null || attributes.length == 0) ? null
					: checkIfVariableCriteriaIsViolated(attributes, allowedPaths,
							FILE_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT.getOrDefault(
									extractMethodNameWithoutModifiers(fullMethodSignature), IgnoreValues.NONE),
							allowNonExistingPaths);
			if (illegallyInteractedThroughAttribute != null) {
				boolean isInternalAllowed = illegallyInteractedThroughAttribute.equals("/");
				if (!isInternalAllowed && illegallyInteractedThroughAttribute.endsWith(".class")
						&& (isClassLoadingInProgress()
								|| (studentCalledMethod != null
										&& (studentCalledMethod.startsWith("java.lang.Class.forName")
												|| studentCalledMethod.startsWith("java.lang.ClassLoader")
												|| studentCalledMethod.startsWith("jdk.internal.loader"))))) {
					isInternalAllowed = true;
				}

				if (!isInternalAllowed && "read".equals(actionToCheck)
						&& isSystemJarReadExempt(illegallyInteractedThroughAttribute)) {
					isInternalAllowed = true;
				}
				if (!isInternalAllowed && isExemptSystemFileAccess(actionToCheck, illegallyInteractedThroughAttribute)) {
					isInternalAllowed = true;
				}

				if (!isInternalAllowed) {
					throw AresSecurityViolation.create("file", actionToCheck, illegallyInteractedThroughAttribute, localize(
							"security.advice.illegal.file.execution", systemMethodToCheck, localizeAction(messageAction),
							illegallyInteractedThroughAttribute,
							describeDeniedCall(thisJoinPoint, fullMethodSignature)
									+ describeCaller(studentCalledMethod),
									buildDenialReason("file", actionToCheck, noAllowRuleConfigured)));
				}
			}
		}
	}

	before():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileReadMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.filesReadMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileInputStreamInitMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileChannelReadMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.midiSystemMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileSystemsReadMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileSystemProviderReadMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.scannerInitMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.randomAccessFileInitMethods() {
		checkFileSystemInteraction("read", thisJoinPoint);
	}

	before():
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileWriteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.filesWriteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileOutputStreamInitMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileChannelWriteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.writerMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileHandlerMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileSystemProviderWriteMethods() {
		checkFileSystemInteraction("overwrite", thisJoinPoint);
	}

	before():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileCreateMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.filesCreateMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileSystemProviderCreateMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileChannelCreateMethods() {
		checkFileSystemInteraction("create", thisJoinPoint);
	}

	before():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileExecuteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.filesExecuteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileSystemExecuteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileChannelExecuteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.objectStreamClassMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileSystemProviderExecuteMethods() {
		checkFileSystemInteraction("execute", thisJoinPoint);
	}

	before():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileDeleteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.filesDeleteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileSystemProviderDeleteMethods() {
		checkFileSystemInteraction("delete", thisJoinPoint);
	}

}
