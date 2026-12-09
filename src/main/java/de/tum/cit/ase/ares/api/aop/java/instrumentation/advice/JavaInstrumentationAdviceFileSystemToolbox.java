package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.channels.FileChannel;
import java.nio.channels.NetworkChannel;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Utility class for Java instrumentation file system security advice.
 * <p>
 * Description: Provides static methods to enforce file system security policies
 * at runtime by checking file system interactions (read, create, overwrite,
 * execute, delete) against allowed paths, call stack criteria, and variable
 * criteria. Uses reflection to interact with test case settings and
 * localisation utilities. Designed to prevent unauthorised file system
 * operations during Java application execution, especially in test and
 * instrumentation scenarios.
 * <p>
 * Design Rationale: Centralizes file system security checks for Java
 * instrumentation advice, ensuring consistent enforcement of security policies.
 * Uses static utility methods and a private constructor to prevent
 * instantiation. Reflection is used to decouple the toolbox from direct
 * dependencies on settings and localization classes, supporting flexible and
 * dynamic test setups.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @version 2.0.0
 */
public final class JavaInstrumentationAdviceFileSystemToolbox extends JavaInstrumentationAdviceAbstractToolbox {

	// <editor-fold desc="Constants">

	/**
	 * The methods that take a set of open options, the only methods whose
	 * collection arguments are read as options.
	 */
	private static final Set<String> OPTION_SET_METHODS = Set.of("newByteChannel", "newFileChannel",
			"newAsynchronousFileChannel", "open");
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
			// (index 0); the mode string ("r"/"rw"/...) is not a path and must not be
			// treated as one.
			Map.entry("java.io.RandomAccessFile.<init>", IgnoreValues.allExcept(0)),
			// DataOutputStream.writeUTF/writeChars/writeBytes(String) - the argument is
			// payload written to the wrapped stream, never a path. The underlying file is
			// validated where the FileOutputStream is opened, so ignore all arguments here.
			Map.entry("java.io.DataOutputStream.writeUTF", IgnoreValues.ALL),
			Map.entry("java.io.DataOutputStream.writeChars", IgnoreValues.ALL),
			Map.entry("java.io.DataOutputStream.writeBytes", IgnoreValues.ALL),
			// PrintStream(OutputStream|File|String, [boolean], [String charset]) - keep
			// only index 0 (the sink); a charset name like "UTF-8" passed when wrapping a
			// socket/stream is not a path. File/String-named PrintStreams still validate
			// their path at index 0.
			Map.entry("java.io.PrintStream.<init>", IgnoreValues.allExcept(0)),
			// FileSystemView.getChild(File dir, String name) and isParent(File dir, File
			// file) list dir; only dir is checked, the name is not a path and the file is
			// not listed.
			Map.entry("javax.swing.filechooser.FileSystemView.getChild", IgnoreValues.allExcept(0)),
			Map.entry("javax.swing.filechooser.FileSystemView.isParent", IgnoreValues.allExcept(0)));

	/**
	 * The JDK class whose subclasses share its argument rules. A call on a subclass
	 * of it, a student's own included, that has no rule of its own is read with the
	 * rule of the method it inherits, so a child name is never taken for a path.
	 */
	@Nonnull
	private static final String FILE_SYSTEM_VIEW = "javax.swing.filechooser.FileSystemView";

	/**
	 * The most dangling links Ares follows for one path before it refuses it, as
	 * the operating system gives up on a loop of links.
	 */
	private static final int MAXIMUM_DANGLING_LINK_HOPS = 40;

	/**
	 * Returns which arguments of a call are checked as paths. The exact rule wins;
	 * a receiver whose class extends FileSystemView falls back to that class's
	 * rule, found by comparing class names, so no desktop class is loaded.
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

	private static final Set<String> NATIVE_LIBRARY_SUFFIXES = Set.of(".dylib", ".jnilib", ".so", ".dll");

	/**
	 * Stand-in shown in the denial message for a
	 * {@code java.util.prefs.Preferences} operation, which has no path to report
	 * because the OS fixes the store's location.
	 */
	@Nonnull
	private static final String PREFERENCES_BACKING_STORE = "<java.util.prefs backing store>";

	/**
	 * The devices the JDK reads random seed bytes from. A read of one is allowed
	 * only while the JDK's own random-number code is doing it, never because of the
	 * name alone.
	 */
	@Nonnull
	private static final Set<String> ENTROPY_SOURCE_PATHS = Set.of("/dev/urandom", "/dev/random");

	/**
	 * The {@code Files} methods the JDK calls to create a temp file:
	 * {@code createFile}, which opens it through {@code newByteChannel}. Creating a
	 * temp directory goes through {@code createDirectory} and is not listed.
	 */
	@Nonnull
	private static final Set<String> JDK_TEMP_FILE_STEPS = Set.of("createFile", "newByteChannel");

	/**
	 * Trusted JVM home captured at class-initialisation time, before student code
	 * runs, so a later {@code System.setProperty("java.home", ...)} cannot widen
	 * the system-file access exemption into a fail-open read/execute bypass.
	 */
	@Nullable
	private static final String TRUSTED_JAVA_HOME = System.getProperty("java.home");

	/**
	 * Trusted Maven repository root captured at class-initialisation time for the
	 * same reason, resolved from {@code maven.repo.local} with the conventional
	 * {@code ~/.m2/repository} fallback.
	 */
	@Nullable
	private static final String TRUSTED_MAVEN_REPOSITORY = resolveTrustedMavenRepository();

	/**
	 * The folder the JVM loads its own native libraries from, read once at start-up
	 * before student code runs. It is {@code null} unless that value names exactly
	 * one absolute folder inside {@link #TRUSTED_JAVA_HOME}, and then no library
	 * load counts as the JDK's own.
	 */
	@Nullable
	private static final Path TRUSTED_BOOT_LIBRARY_DIRECTORY = trustedBootLibraryDirectory(TRUSTED_JAVA_HOME,
			System.getProperty("sun.boot.library.path"), File.pathSeparator);

	/**
	 * The feature release of the running JDK, such as 21, read once at start-up.
	 */
	private static final int RUNNING_FEATURE_RELEASE = Runtime.version().feature();

	/**
	 * The JDK feature releases whose public {@code loadLibrary} methods were
	 * checked to pass every call on to {@code Runtime.loadLibrary0}.
	 */
	@Nonnull
	private static final Set<Integer> AUDITED_FEATURE_RELEASES = Set.of(17, 21, 25);

	/**
	 * The JVM descriptor of {@code System.loadLibrary} and
	 * {@code Runtime.loadLibrary}: one {@code String}, no result.
	 */
	@Nonnull
	private static final String LOAD_LIBRARY_DESCRIPTOR = "(Ljava/lang/String;)V";

	// </editor-fold>

	// <editor-fold desc="Constructor">
	/**
	 * Private constructor to prevent instantiation of this utility class.
	 * <p>
	 * Description: Throws a SecurityException if instantiation is attempted,
	 * enforcing the utility class pattern.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	private JavaInstrumentationAdviceFileSystemToolbox() {
		throw new SecurityException(localize("security.instrumentation.utility.initialization",
				"JavaInstrumentationAdviceFileSystemToolbox"));
	}
	// </editor-fold>

	// <editor-fold desc="File system methods">

	// <editor-fold desc="Variable criteria methods">

	// <editor-fold desc="Forbidden handling">

	/**
	 * Tells whether a path lies outside every allowed path. A missing or empty
	 * allow-list allows nothing, so every path is forbidden; a {@code *} entry
	 * allows everything. Links are resolved first, so a link cannot lead out of an
	 * allowed folder.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param target                              the path to test
	 * @param allowedPathsAsStrings               the allowed paths, possibly null
	 * @param allowNonExistingPathsToBeConsidered whether a path that does not exist
	 *                                            yet is still checked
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

		// SECURITY: Resolve symlinks FIRST to get the canonical path before any checks.
		// This prevents TOCTOU attacks where symlinks could be manipulated between
		// check and use.
		Path candidate;
		boolean actualExists = Files.exists(actualPath, LinkOption.NOFOLLOW_LINKS);

		if (actualExists) {
			try {
				// Resolve ALL symlinks to get the true canonical path
				// Do NOT use NOFOLLOW_LINKS here - we want to follow symlinks to see the real
				// target
				candidate = actualPath.toRealPath();
			} catch (IOException e) {
				// If we can't resolve the real path for an existing file, fail secure
				if (!allowNonExistingPathsToBeConsidered) {
					return true;
				}
				// Fall back to normalized absolute path if real path resolution fails
				candidate = actualPath.normalize().toAbsolutePath();
			}
		} else {
			// For non-existing targets, resolve symlinks in the deepest existing ancestor
			// (usually the parent directory) and re-append the remaining segments, so a
			// symlinked parent cannot redirect a create/overwrite outside the allow-list.
			candidate = resolveExistingAncestorRealPath(actualPath.normalize().toAbsolutePath());
		}

		boolean hasAllowedPrefix = false;
		for (String allowedPathsAsString : allowedPathsAsStrings) {
			// Always resolve policy-entry paths even when they do not exist yet,
			// so that a rule such as "allow protected/file.txt" is not silently
			// skipped just because the file has not been created yet.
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

		// A candidate that matches no allowed prefix is a violation regardless of
		// whether it currently exists. A non-existing wrong target must not silently
		// bypass the allowlist: doing so would leak file existence and let a
		// not-yet-created path slip through the rule (TOCTOU).
		return !hasAllowedPrefix;
	}

	/**
	 * Resolves symlinks in the deepest existing ancestor of a (possibly
	 * non-existing) absolute path and re-appends the remaining segments. This
	 * prevents a symlinked parent directory from redirecting a create/overwrite of
	 * a not-yet-existing leaf outside the allow-list. Falls back to the input path
	 * if no ancestor exists or the real path cannot be resolved.
	 *
	 * @param absolute the normalised absolute path whose leaf does not exist
	 * @return the canonicalised path with symlinks in the existing prefix resolved
	 */
	@Nonnull
	private static Path resolveExistingAncestorRealPath(@Nonnull Path absolute) {
		Path ancestor = absolute;
		while (ancestor != null && !Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) {
			ancestor = ancestor.getParent();
		}
		if (ancestor == null) {
			return absolute;
		}
		try {
			Path realAncestor = ancestor.toRealPath();
			Path relative = ancestor.relativize(absolute);
			return realAncestor.resolve(relative);
		} catch (IOException ignored) {
			return absolute;
		}
	}

	/**
	 * Checks whether an actual (already resolved) path matches an allowed path.
	 * <p>
	 * Description: Resolves symlinks in the allowed path to its canonical form,
	 * then checks whether the candidate path starts with the resolved allowed path.
	 * Returns {@code false} if the allowed path does not exist and non-existing
	 * paths are not permitted.
	 *
	 * @param candidate                           the resolved candidate path
	 * @param allowedPath                         the allowed path to compare
	 *                                            against
	 * @param allowNonExistingPathsToBeConsidered whether non-existing paths are
	 *                                            permitted
	 * @return {@code true} if the candidate path is covered by the allowed path
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	private static boolean pathMatches(@Nonnull Path candidate, @Nonnull Path allowedPath,
			boolean allowNonExistingPathsToBeConsidered) {
		// SECURITY: Also resolve symlinks in allowed paths to canonical form
		Path normalizedAllowedPath;
		boolean allowedExists = Files.exists(allowedPath, LinkOption.NOFOLLOW_LINKS);

		if (allowedExists) {
			try {
				// Resolve ALL symlinks in allowed path too
				normalizedAllowedPath = allowedPath.toRealPath();
			} catch (IOException e) {
				if (!allowNonExistingPathsToBeConsidered) {
					return false;
				}
				normalizedAllowedPath = allowedPath.normalize().toAbsolutePath();
			}
		} else {
			// Policy entries for non-existing paths must still be honoured. Resolve
			// symlinks in the allowed path's deepest existing ancestor too, so it matches a
			// candidate whose own ancestor symlinks were already resolved; otherwise a
			// policy entry like /tmp/link/new.txt would never match the canonicalised
			// candidate /real/dir/new.txt.
			normalizedAllowedPath = resolveExistingAncestorRealPath(allowedPath.normalize().toAbsolutePath());
		}

		return candidate.startsWith(normalizedAllowedPath);
	}
	// </editor-fold>

	// <editor-fold desc="Conversion handling">
	/**
	 * Transforms variable values into a normalized absolute path.
	 * <p>
	 * Description: Converts the provided variable (Path, URI, URL, String, or File)
	 * into an absolute normalized Path for security checks, validating existence.
	 *
	 * @param variableValue the variable to transform into a Path
	 * @return the normalized absolute Path
	 * @throws InvalidPathException if transformation fails
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	// allowNonExistingPathsToBeConsidered is retained for call-site signature
	// symmetry
	// with variableToTarget; existence is now decided uniformly in
	// checkIfPathIsForbidden.
	@SuppressWarnings("unused")
	@Nullable
	private static Path variableToPath(@Nullable Object variableValue, boolean allowNonExistingPathsToBeConsidered) {
		try {
			if (variableValue == null) {
				return null;
			} else if (variableValue instanceof Path) {
				// Path is an interface; a student implementation could run code in
				// normalize()/toAbsolutePath(). Only call into trusted JDK path impls.
				requireTrustedRuntimeType(variableValue);
				return ((Path) variableValue).normalize().toAbsolutePath();
			} else if (variableValue instanceof URI uri) {
				if (!"file".equalsIgnoreCase(uri.getScheme())) {
					return null;
				}
				// Return the resolved path even when it does not exist yet: the allow-list
				// decision (including the non-existing case) is made uniformly in
				// checkIfPathIsForbidden. Returning null here would silently allow a
				// non-existing (e.g. TOCTOU) target.
				return Path.of(uri).normalize().toAbsolutePath();
			} else if (variableValue instanceof URL url) {
				if (!"file".equalsIgnoreCase(url.getProtocol())) {
					return null;
				}
				return Path.of(url.toURI()).normalize().toAbsolutePath();
			} else if (variableValue instanceof String) {
				// Empty string is not a valid path
				if ("".equals(variableValue)) {
					throw new SecurityException(localize("security.instrumentation.invalid.path", variableValue));
				}
				// "/" is the root directory and is a valid path - let it be processed normally
				return Path.of((String) variableValue).normalize().toAbsolutePath();
			} else if (variableValue instanceof File) {
				// File is not final; a student subclass could run code in toURI().
				requireTrustedRuntimeType(variableValue);
				return Path.of(((File) variableValue).toURI()).normalize().toAbsolutePath();
			} else if (variableValue instanceof FileChannel fileChannel) {
				requireTrustedRuntimeType(variableValue);
				return fileChannelPath(fileChannel);
			} else {
				return null;
			}
		} catch (InvalidPathException | URISyntaxException ignored) {
			return null;
		}
	}

	@Nullable
	private static Path fileChannelPath(@Nonnull FileChannel fileChannel) {
		Class<?> currentType = fileChannel.getClass();
		while (currentType != null) {
			try {
				Field pathField = currentType.getDeclaredField("path");
				pathField.setAccessible(true);
				Object path = pathField.get(fileChannel);
				return path instanceof String ? Path.of((String) path).normalize().toAbsolutePath() : null;
			} catch (NoSuchFieldException missing) {
				currentType = currentType.getSuperclass();
			} catch (IllegalAccessException | InaccessibleObjectException inaccessible) {
				return null;
			}
		}
		return null;
	}

	/**
	 * Converts a variable value to a {@link FileTarget} if possible.
	 * <p>
	 * Description: Delegates to {@link #variableToPath} and wraps the result.
	 *
	 * @param variableValue                       the variable to convert
	 * @param allowNonExistingPathsToBeConsidered whether to allow non-existing
	 *                                            paths
	 * @return a {@link FileTarget}, or {@code null} if conversion fails
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Nullable
	private static FileTarget variableToTarget(@Nullable Object variableValue,
			boolean allowNonExistingPathsToBeConsidered) {
		Path path = variableToPath(variableValue, allowNonExistingPathsToBeConsidered);
		return path == null ? null : new FileTarget(path);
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
			requireSelfContainedJdkCollection(observedVariable);
			for (Object element : (List<?>) observedVariable) {
				boolean violation = analyseViolation(element, allowedPaths, allowNonExistingPathsToBeConsidered);
				if (violation) {
					return true;
				}
			}
			return false;
		} else {
			FileTarget target = variableToTarget(observedVariable, allowNonExistingPathsToBeConsidered);
			return checkIfPathIsForbidden(target, allowedPaths, allowNonExistingPathsToBeConsidered);
		}
	}

	/**
	 * Extracts and returns the first violating path string from an array or list
	 * variable.
	 * <p>
	 * Description: Iterates through the variable’s elements (array or List),
	 * converts each to a Path if possible, and returns the string of the first path
	 * that does not satisfy the allowedPaths whitelist.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param observedVariable the array or List to inspect
	 * @param allowedPaths     whitelist of allowed path strings
	 * @return the first violating path as a String, or null if none found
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
			requireSelfContainedJdkCollection(observedVariable);
			for (Object element : (List<?>) observedVariable) {
				String violationPath = extractViolationPath(element, allowedPaths, allowNonExistingPathsToBeConsidered);
				if (violationPath != null) {
					return violationPath;
				}
			}
			return null;
		} else {
			FileTarget target = variableToTarget(observedVariable, allowNonExistingPathsToBeConsidered);
			if (target != null && checkIfPathIsForbidden(target, allowedPaths, allowNonExistingPathsToBeConsidered)) {
				return target.toDisplayString();
			}
		}
		return null;
	}

	/**
	 * Checks an array of observedVariables against allowed file system paths.
	 * <p>
	 * Description: Iterates through the filtered observedVariables (excluding those
	 * matching ignoreVariables). For each non-null variable, if it is an array or a
	 * List (excluding byte[]/Byte[]), each element is converted to a Path and
	 * tested against allowedPaths. Otherwise, the variable itself is converted to a
	 * Path and tested. The first violating path found is returned.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param observedVariables array of values to validate
	 * @param allowedPaths      the allowed paths; null or empty allows nothing
	 * @param ignoreVariables   criteria determining which observedVariables to skip
	 * @return the first path (as String) that is not allowed, or null if none
	 *         violate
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
	 * Determines the effective action for RandomAccessFile based on its mode
	 * string.
	 * <p>
	 * Description: RandomAccessFile uses mode strings ("r", "rw", "rws", "rwd")
	 * instead of boolean parameters. This method maps the mode to the appropriate
	 * action:
	 * <ul>
	 * <li>"r" - read-only mode → "read" action</li>
	 * <li>"rw", "rws", "rwd" - read-write modes → "overwrite" action
	 * <p>
	 * Note: RandomAccessFile with write modes is primarily used for modifying
	 * existing files. While it CAN create a file if it doesn't exist, the semantic
	 * intent when opening with "rw" mode is typically to write/modify content, not
	 * to create a new file. The "create" action is reserved for APIs specifically
	 * designed for file creation (like File.createNewFile, Files.createFile, etc.).
	 * </p>
	 * </li>
	 * </ul>
	 * </p>
	 *
	 * @param parameters the constructor parameters (File/String, mode)
	 * @return the effective action based on the mode, or null if no mode string
	 *         found
	 * @since 2.0.0
	 */
	@Nullable
	private static String getRandomAccessFileModeAction(@Nullable Object[] parameters) {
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
				// Write modes always result in "overwrite" action.
				// The mode parameter takes priority over the pointcut context because
				// it explicitly declares the user's intent at runtime.
				return "overwrite";
			}
		}
		return null;
	}

	// <editor-fold desc="Copy/transfer per-parameter role special case (I-114)">

	/**
	 * Special-cases {@code java.nio.file.Files.copy} and
	 * {@code FileChannel.transferTo}/{@code transferFrom}, which the generic
	 * {@link #deriveActionChecks} path would otherwise validate as ONE uniform
	 * action applied to the whole parameters array. That would let a policy
	 * granting only {@code pathsAllowedToBeOverwritten} authorise reading the
	 * SOURCE side too, since {@code copy}'s source path was checked against the
	 * OVERWRITE allow-list instead of READ (I-114/TD-063) — a real
	 * privilege-escalation path, not just a misclassification.
	 * <p>
	 * Each of these methods is registered in both
	 * {@code METHODS_WHICH_CAN_READ_FILES} and
	 * {@code METHODS_WHICH_CAN_OVERWRITE_FILES}, so this advice fires once per
	 * action; this method independently checks only the parameter/receiver relevant
	 * to the currently-firing action, and reports {@code true} once it has fully
	 * handled the call (the caller must not additionally run the generic path).
	 * <p>
	 * A destination that is itself a channel (not a {@link Path}/{@link File}) is
	 * not resolvable to a checkable path with the existing machinery (the same
	 * limitation the generic "receiver instance" check already has for any
	 * channel-typed value) — that side is intentionally left unchecked here, since
	 * a channel obtained via {@code FileChannel.open(path, ...)} was already
	 * subject to a create/overwrite check at the point it was opened.
	 *
	 * @return {@code true} if the call was one of the special-cased methods and has
	 *         been fully handled (the generic path must be skipped)
	 */
	private static boolean checkCopyOrTransferSpecialCase(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nullable Object instance,
			@Nonnull String fileSystemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature) {
		if ("java.nio.file.Files".equals(declaringTypeName) && "copy".equals(methodName)) {
			if ("read".equals(action)) {
				// source (index 0). The other overloads' index-0 argument (InputStream) is
				// not Path-shaped and resolves to no target, so this is a safe no-op for them.
				checkSinglePathRole("read", "pathsAllowedToBeRead", isolateParameter(parameters, 0), false,
						fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
			} else if ("overwrite".equals(action)) {
				// destination (index 1): create or overwrite depending on REPLACE_EXISTING.
				boolean replaceExisting = hasReplaceExisting(parameters);
				String resolvedAction = replaceExisting ? "overwrite" : "create";
				String settingKey = replaceExisting ? "pathsAllowedToBeOverwritten" : "pathsAllowedToBeCreated";
				checkSinglePathRole(resolvedAction, settingKey, isolateParameter(parameters, 1), true,
						fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
			}
			return true;
		}
		if ("java.nio.channels.FileChannel".equals(declaringTypeName) && "transferTo".equals(methodName)) {
			if ("read".equals(action)) {
				// receiver (the channel being read FROM); the target argument (index 2) is
				// itself a channel and is not checked here — see class-level Javadoc above.
				checkSinglePathRole("read", "pathsAllowedToBeRead",
						instance == null ? new Object[0] : new Object[] { instance }, false, fileSystemMethodToCheck,
						studentCalledMethod, fullMethodSignature);
				Object target = parameterAt(parameters, 2);
				if (target instanceof NetworkChannel) {
					JavaInstrumentationAdviceNetworkSystemToolbox.checkNetworkSystemInteractionWithinAdvice("send",
							declaringTypeName, methodName, fullMethodSignature, null, null, target);
				}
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
						instance == null ? new Object[0] : new Object[] { instance }, false, fileSystemMethodToCheck,
						studentCalledMethod, fullMethodSignature);
				Object source = parameterAt(parameters, 0);
				if (source instanceof NetworkChannel) {
					JavaInstrumentationAdviceNetworkSystemToolbox.checkNetworkSystemInteractionWithinAdvice("receive",
							declaringTypeName, methodName, fullMethodSignature, null, null, source);
				}
			} else {
				throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
			}
			return true;
		}
		return false;
	}

	@Nullable
	private static Object parameterAt(@Nullable Object[] parameters, int index) {
		return parameters == null || index < 0 || index >= parameters.length ? null : parameters[index];
	}

	/**
	 * Decides a {@code createTempFile} call on its own, since its overloads put a
	 * directory or a name prefix at the same position. Without a directory it is
	 * allowed once Ares fixed the default temp directory at start-up; with one it
	 * needs that directory or a {@code pathsAllowedToBeCreated} entry.
	 *
	 * @return {@code true} if the call was {@code createTempFile} and is allowed,
	 *         {@code false} for any other call
	 * @throws SecurityException if the call is not allowed or fits no overload
	 */
	private static boolean checkTempFileCreationSpecialCase(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nonnull String fileSystemMethodToCheck,
			@Nullable String studentCalledMethod, @Nonnull String fullMethodSignature) {
		if (!isTempFileCreation(declaringTypeName, methodName)) {
			return false;
		}
		if (!"create".equals(action)) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
		}
		@Nullable
		Object explicitDirectory = resolveExplicitTempDirectory(declaringTypeName, parameters, fileSystemMethodToCheck,
				fullMethodSignature);
		if (explicitDirectory == null) {
			requireFrozenDefaultTempDirectory();
		} else {
			requireDirectoryAllowedForTempFiles(explicitDirectory, fileSystemMethodToCheck, studentCalledMethod,
					fullMethodSignature);
		}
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
	private static Object resolveExplicitTempDirectory(@Nonnull String declaringTypeName, @Nullable Object[] parameters,
			@Nonnull String fileSystemMethodToCheck, @Nonnull String fullMethodSignature) {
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
		throw new SecurityException(localize("security.advice.file.system.malformed.temp.file.creation",
				fileSystemMethodToCheck, fullMethodSignature));
	}

	/**
	 * Allows a {@code createTempFile} call without a directory only if the trusted
	 * start-up fixed the default temp directory. Otherwise Ares cannot tell which
	 * directory the JDK will write to, so the call is refused whatever the policy
	 * lists, with the same message as any access without trusted start-up.
	 *
	 * @throws SecurityException if no default temp directory was fixed
	 */
	private static void requireFrozenDefaultTempDirectory() {
		if (frozenDefaultTempDirectory() == null) {
			throw new SecurityException(localize("security.advice.trusted.startup.missing"));
		}
	}

	/**
	 * Allows a {@code createTempFile} directory that is exactly the default temp
	 * directory fixed at start-up, or that {@code pathsAllowedToBeCreated} covers.
	 * Ares's own internal file names grant nothing here, since a student can name a
	 * directory after them.
	 *
	 * @throws SecurityException if neither holds
	 */
	private static void requireDirectoryAllowedForTempFiles(@Nonnull Object explicitDirectory,
			@Nonnull String fileSystemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature) {
		@Nullable
		String[] allowedPaths = getValueFromSettings("pathsAllowedToBeCreated");
		@Nullable
		String violation = checkIfVariableCriteriaIsViolated(new Object[] { explicitDirectory }, allowedPaths,
				IgnoreValues.NONE, true);
		if (violation == null || isFrozenDefaultTempDirectory(explicitDirectory)) {
			return;
		}
		boolean noAllowRuleConfigured = allowedPaths == null || allowedPaths.length == 0;
		throw new SecurityException(
				localize("security.advice.illegal.file.execution", fileSystemMethodToCheck, localizeAction("create"),
						violation, describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
						buildDenialReason("file", "create", noAllowRuleConfigured)));
	}

	/**
	 * Tells whether a directory is exactly the default temp directory fixed at
	 * start-up once symbolic links are followed, so a subdirectory or a link
	 * leading elsewhere does not count. Following links reads the file system,
	 * which is safe because this runs inside the advice's guard against calling
	 * itself. Any failure counts as "not the same directory".
	 *
	 * @param explicitDirectory the directory argument, a {@code Path} or a
	 *                          {@code File}
	 * @return {@code true} only for the fixed default temp directory itself
	 */
	private static boolean isFrozenDefaultTempDirectory(@Nonnull Object explicitDirectory) {
		@Nullable
		String frozenDirectory = frozenDefaultTempDirectory();
		if (frozenDirectory == null) {
			return false;
		}
		try {
			@Nullable
			Path candidate = variableToPath(explicitDirectory, true);
			return candidate != null && candidate.toRealPath().equals(Path.of(frozenDirectory));
		} catch (IOException | InvalidPathException unresolvable) {
			return false;
		}
	}

	/**
	 * Returns the default temp directory that trusted Ares code fixed at start-up,
	 * already resolved to its real location, or {@code null} if nothing fixed it.
	 *
	 * @return the fixed directory, or {@code null}
	 */
	@Nullable
	private static String frozenDefaultTempDirectory() {
		return getValueFromSettings("frozenDefaultTempDirectory");
	}

	/**
	 * Checks one side of a student's file copy or transfer against one allow-list
	 * and throws a {@code SecurityException} on a violation. No exemption applies:
	 * the student names both paths, so neither is Ares or the JDK at work.
	 */
	private static void checkSinglePathRole(@Nonnull String actionLabel, @Nonnull String allowedPathsSettingKey,
			@Nonnull Object[] candidates, boolean allowNonExistingPaths, @Nonnull String fileSystemMethodToCheck,
			@Nullable String studentCalledMethod, @Nonnull String fullMethodSignature) {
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
		throw new SecurityException(
				localize("security.advice.illegal.file.execution", fileSystemMethodToCheck, localizeAction(actionLabel),
						violation, describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
						buildDenialReason("file", actionLabel, noAllowRuleConfigured)));
	}

	/**
	 * Returns {@code true} if {@code parameters} contains
	 * {@link StandardCopyOption#REPLACE_EXISTING}, scanning into varargs arrays the
	 * same way {@link #collectStandardOpenOptions} does for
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
	 * Isolates a single parameter into its own one-element array so
	 * {@link #checkIfVariableCriteriaIsViolated} validates only that argument, or
	 * an empty array if {@code index} is out of bounds (e.g. an overload that
	 * doesn't have a parameter at that position).
	 */
	@Nonnull
	private static Object[] isolateParameter(@Nullable Object[] parameters, int index) {
		return (parameters != null && parameters.length > index) ? new Object[] { parameters[index] } : new Object[0];
	}

	// </editor-fold>

	/**
	 * Lists what a file call is checked for: from its open options, map mode,
	 * {@code RandomAccessFile} mode or append flag, else the pointcut's action. A
	 * read-pointcut call that opens for reading is always checked for read. Options
	 * naming no action use the pointcut's action; a create pointcut then checks
	 * nothing.
	 *
	 * @return action and allow-missing-path pairs
	 * @since 2.0.0
	 */
	private static List<Map.Entry<String, Boolean>> deriveActionChecks(@Nonnull String defaultAction,
			@Nonnull String declaringTypeName, @Nonnull String methodName, @Nullable Object[] parameters) {
		Set<StandardOpenOption> options = extractStandardOpenOptions(methodName, parameters);
		if (options == null) {
			return everyChannelAction();
		}
		Map<String, Boolean> actions = new LinkedHashMap<>();

		// Check for FileChannel.MapMode first - this handles FileChannel.map() calls
		// Note: Using string comparison to avoid creating additional class references
		// that may not be in the agent JAR
		java.nio.channels.FileChannel.MapMode mapMode = extractMapMode(parameters);
		if (mapMode != null) {
			// Compare using the name() method to avoid switch on enum which creates
			// synthetic classes
			String mapModeName = mapMode.toString();
			if ("READ_ONLY".equals(mapModeName)) {
				// READ_ONLY mapping is just a read operation
				actions.put("read", false);
			} else {
				// READ_WRITE or PRIVATE mapping can modify the file
				actions.put("overwrite", false);
			}
			List<Map.Entry<String, Boolean>> result = new ArrayList<>(actions.size());
			for (Map.Entry<String, Boolean> entry : actions.entrySet()) {
				result.add(Map.entry(entry.getKey(), entry.getValue()));
			}
			return result;
		}

		boolean hasDeleteOnClose = options.contains(StandardOpenOption.DELETE_ON_CLOSE);

		if (hasDeleteOnClose) {
			actions.put("delete", false);
		} else {
			boolean hasCreateNew = options.contains(StandardOpenOption.CREATE_NEW);
			boolean hasWrite = options.contains(StandardOpenOption.WRITE) || options.contains(StandardOpenOption.APPEND)
					|| options.contains(StandardOpenOption.TRUNCATE_EXISTING);

			if (hasCreateNew && hasWrite) {
				// Primary intent is file creation; WRITE is just an implementation detail
				actions.put("create", true);
			} else {
				// Standard processing for other option combinations
				// Note: Using if-else chain instead of switch on enum to avoid creating
				// synthetic SwitchMap inner classes that may not be in the agent JAR

				for (StandardOpenOption option : options) {
					String optionName = option.name();
					if ("CREATE".equals(optionName) || "CREATE_NEW".equals(optionName)) {
						mergeBoolean(actions, "create", true);
					} else if ("WRITE".equals(optionName) || "APPEND".equals(optionName)
							|| "TRUNCATE_EXISTING".equals(optionName)) {
						mergeBoolean(actions, "overwrite", false);
					} else if ("READ".equals(optionName)) {
						// Validate read against the read allow-list even when write options are
						// also present: a READ+WRITE channel can read the file's contents, so a
						// file that is overwrite-allowed but not read-allowed must not be
						// readable through it. The "overwrite" check above is added separately.
						mergeBoolean(actions, "read", false);
					} else if ("DELETE_ON_CLOSE".equals(optionName)) {
						mergeBoolean(actions, "delete", false);
					}
					// Ignore other options like SYNC, DSYNC, SPARSE, NOFOLLOW_LINKS
				}
			}
		}

		if ("read".equals(defaultAction) && !options.isEmpty() && opensForReading(options)) {
			mergeBoolean(actions, "read", false);
		}

		// Semantic rule 1: when both "create" (from CREATE option) and "overwrite"
		// (from WRITE option)
		// are present, the primary intent is "write to file, creating if not exists" =
		// overwrite.
		// Merge into a single "overwrite" check with allowNonExisting=true so that
		// non-existing
		// paths are also validated (they will be created-by-write, not truly "created"
		// as a new
		// entity). This prevents spurious "illegal create" messages on write-open
		// calls.
		if (actions.containsKey("create") && actions.containsKey("overwrite")) {
			Boolean createAllows = actions.get("create");
			Boolean overwriteAllows = actions.get("overwrite");
			actions.remove("create");
			// Keep allowNonExisting=true from "create" so non-existing paths are checked
			actions.put("overwrite",
					(createAllows != null && createAllows) || (overwriteAllows != null && overwriteAllows));
		}

		// Semantic rule 2: when the method is in the "overwrite" pointcut
		// (defaultAction="overwrite")
		// but OpenOptions only produced "create" (e.g. Files.writeString(path, s,
		// CREATE) — no WRITE
		// option), the operation is still semantically "write data to file" =
		// overwrite.
		// Exception: CREATE_NEW genuinely means "create a new file; fail if it already
		// exists", so
		// we leave that as "create". Only plain CREATE (create-if-absent) is
		// reclassified.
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
				String modeAction = getRandomAccessFileModeAction(parameters);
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

		// Convert the LinkedHashMap entries to a list
		// Note: Avoid using lambda expressions here as they create anonymous inner
		// classes
		// that may not be included in the agent JAR and cause NoClassDefFoundError at
		// runtime
		List<Map.Entry<String, Boolean>> result = new ArrayList<>(actions.size());
		for (Map.Entry<String, Boolean> entry : actions.entrySet()) {
			result.add(Map.entry(entry.getKey(), entry.getValue()));
		}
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
	 * Merge a boolean value into the actions map using logical OR.
	 * <p>
	 * Description: This helper method replaces Map.merge with Boolean::logicalOr to
	 * avoid creating lambda/method-reference inner classes that may not be included
	 * in the agent JAR and cause NoClassDefFoundError at runtime.
	 * </p>
	 *
	 * @param actions the map to update
	 * @param key     the key to merge
	 * @param value   the value to merge (true = allow non-existing paths)
	 * @since 2.0.0
	 */
	private static void mergeBoolean(Map<String, Boolean> actions, String key, Boolean value) {
		Boolean existing = actions.get(key);
		if (existing == null) {
			actions.put(key, value);
		} else {
			// Logical OR: if either existing or new value is true, result is true
			actions.put(key, existing || value);
		}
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
	 * Extracts the {@link StandardOpenOption}s of a call. Collections are read only
	 * for a method taking an option set, and only when iterating them runs JDK code
	 * alone; see {@link #collectStandardOpenOptions}.
	 *
	 * @param methodName the called method
	 * @param parameters intercepted method arguments
	 * @return the options found, or {@code null} if an option set could not be read
	 */
	@Nullable
	private static Set<StandardOpenOption> extractStandardOpenOptions(@Nonnull String methodName,
			@Nullable Object[] parameters) {
		EnumSet<StandardOpenOption> collectedOptions = EnumSet.noneOf(StandardOpenOption.class);
		if (parameters == null) {
			return collectedOptions;
		}
		boolean readCollections = OPTION_SET_METHODS.contains(methodName);
		for (@Nullable
		Object parameter : parameters) {
			if (!collectStandardOpenOptions(parameter, collectedOptions, readCollections)) {
				return null;
			}
		}
		return collectedOptions;
	}

	/**
	 * What a call is checked for when its option set cannot be read: every action
	 * an opened channel could take, so the call needs every grant.
	 *
	 * @return the read, overwrite, create and delete checks
	 */
	private static List<Map.Entry<String, Boolean>> everyChannelAction() {
		return List.of(Map.entry("read", false), Map.entry("overwrite", true), Map.entry("create", true),
				Map.entry("delete", false));
	}

	/**
	 * Extracts a {@link java.nio.channels.FileChannel.MapMode} from method
	 * parameters if present.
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
	private static java.nio.channels.FileChannel.MapMode extractMapMode(@Nullable Object[] parameters) {
		if (parameters == null) {
			return null;
		}
		for (Object parameter : parameters) {
			if (parameter instanceof java.nio.channels.FileChannel.MapMode) {
				return (java.nio.channels.FileChannel.MapMode) parameter;
			}
		}
		return null;
	}

	/**
	 * Collects the {@link StandardOpenOption}s of one argument: an option, an
	 * option array, or, for a method taking an option set, a self-contained JDK
	 * collection. Another collection is never iterated, so the tested code's own
	 * collection cannot run inside the check.
	 *
	 * @return {@code false} if a collection could not be read without running it
	 */
	private static boolean collectStandardOpenOptions(@Nullable Object candidate,
			@Nonnull EnumSet<StandardOpenOption> target, boolean readCollections) {
		if (candidate == null) {
			return true;
		}
		if (candidate instanceof StandardOpenOption) {
			target.add((StandardOpenOption) candidate);
		} else if (candidate instanceof OpenOption) {
			if (candidate instanceof StandardOpenOption) {
				target.add((StandardOpenOption) candidate);
			}
		} else if (candidate instanceof Collection<?>) {
			if (!readCollections) {
				return true;
			}
			if (!isSelfContainedJdkCollection(candidate)) {
				return false;
			}
			for (Object element : (Collection<?>) candidate) {
				if (!collectStandardOpenOptions(element, target, true)) {
					return false;
				}
			}
		} else if (candidate.getClass().isArray()) {
			Class<?> componentType = candidate.getClass().getComponentType();
			if (componentType != null && OpenOption.class.isAssignableFrom(componentType)) {
				int length = Array.getLength(candidate);
				for (int i = 0; i < length; i++) {
					if (!collectStandardOpenOptions(Array.get(candidate, i), target, readCollections)) {
						return false;
					}
				}
			}
		}
		return true;
	}

	/**
	 * Returns {@code true} when {@code path} points at a .jar inside the system
	 * infrastructure (the Maven local repository or the JDK installation). Such
	 * reads are triggered by JUnit / ServiceLoader during class loading, never by
	 * student code accessing project files, so they are exempt from the read
	 * policy. The Maven repository is anchored to {@code maven.repo.local} (or
	 * {@code ~/.m2/repository}) rather than matched as a loose substring, so a
	 * student cannot bypass the read policy by reading from a self-made
	 * ".m2/repository" directory.
	 *
	 * @param path the already-resolved path string under inspection
	 * @return true if the path is a system-infrastructure .jar read
	 */
	private static boolean isSystemJarReadExempt(@Nonnull String path) {
		if (!path.endsWith(".jar")) {
			return false;
		}
		return isPathWithin(path, TRUSTED_MAVEN_REPOSITORY) || isPathWithin(path, TRUSTED_JAVA_HOME);
	}

	/**
	 * Resolves the Maven local repository root from {@code maven.repo.local}, with
	 * the conventional {@code ~/.m2/repository} fallback. Returns {@code null} when
	 * neither can be determined.
	 *
	 * @return the Maven repository root, or {@code null}
	 */
	@Nullable
	private static String resolveTrustedMavenRepository() {
		String mavenRepository = System.getProperty("maven.repo.local");
		if (mavenRepository == null || mavenRepository.isEmpty()) {
			String userHome = System.getProperty("user.home");
			if (userHome == null) {
				return null;
			}
			mavenRepository = userHome + java.io.File.separator + ".m2" + java.io.File.separator + "repository";
		}
		return mavenRepository;
	}

	/**
	 * Returns {@code true} when {@code path} resolves to a location at or below
	 * {@code directory}, using path-element boundaries rather than a raw string
	 * prefix so that a sibling such as {@code /opt/jdk-17-evil} is not treated as
	 * being under {@code /opt/jdk-17}. Comparison is purely lexical (no filesystem
	 * access) to avoid re-entering the interceptors.
	 *
	 * @param path      the already-resolved path string under inspection
	 * @param directory the trusted directory root, or {@code null}
	 * @return true if {@code path} is within {@code directory}
	 */
	private static boolean isPathWithin(@Nonnull String path, @Nullable String directory) {
		if (directory == null || directory.isBlank()) {
			return false;
		}
		try {
			Path base = Path.of(directory).toAbsolutePath().normalize();
			Path candidate = Path.of(path).toAbsolutePath().normalize();
			return candidate.startsWith(base);
		} catch (InvalidPathException ignored) {
			return false;
		}
	}

	/**
	 * Determines whether a file-system access targets JVM infrastructure under
	 * {@code java.home} that must never be treated as student file access.
	 * <p>
	 * Description: JDK-internal reads under {@code java.home} (e.g. the
	 * conf/security crypto-policy files read by {@code javax.crypto.JceSecurity}'s
	 * static initialiser) are JVM infrastructure, not student file access, and must
	 * not be blocked. Native-library loads ({@code .dylib}/{@code .jnilib}/
	 * {@code .so}/{@code .dll}) under {@code java.home} are exempt for the
	 * {@code execute} action for the same reason.
	 *
	 * @param action the concrete file-system action under inspection
	 * @param path   the already-resolved path string under inspection
	 * @return true if the access is exempt JVM-infrastructure access
	 */
	private static boolean isExemptSystemFileAccess(@Nonnull String action, @Nonnull String path) {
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
	 * Tells whether a read of a random-seed device such as {@code /dev/urandom} is
	 * done by the JDK's own random-number code rather than by student code opening
	 * the device itself.
	 *
	 * @param action the file-system action being checked
	 * @param path   the path being read
	 * @return {@code true} only for a seed device read by the JDK's own seeding
	 */
	private static boolean isEntropySourceRead(@Nonnull String action, @Nullable String path) {
		if (!"read".equals(action) || path == null || !ENTROPY_SOURCE_PATHS.contains(path)) {
			return false;
		}
		return isSecureRandomSeedingInProgress();
	}

	/**
	 * Tells whether the JDK's own temp-file code is creating a file directly in the
	 * default temp directory fixed at start-up, as the inner steps of
	 * {@code Files.createTempFile} without a directory. A temp directory does not
	 * count, and any student code between that JDK code and this check, such as a
	 * file attribute's method, makes it student access.
	 *
	 * @param action            the file-system action being checked
	 * @param declaringTypeName the class of the intercepted method
	 * @param methodName        the intercepted method
	 * @param path              the path being created
	 * @return {@code true} only for that inner step
	 */
	private static boolean isJdkTempFileCreation(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable String path) {
		if (!("create".equals(action) || "overwrite".equals(action)) || path == null
				|| !"java.nio.file.Files".equals(declaringTypeName) || !JDK_TEMP_FILE_STEPS.contains(methodName)) {
			return false;
		}
		@Nullable
		String frozenDirectory = frozenDefaultTempDirectory();
		if (frozenDirectory == null || !isDirectlyInside(path, frozenDirectory)) {
			return false;
		}
		return isJdkTempFileHelperCallingWithoutStudentCode(getValueFromSettings("restrictedPackage"));
	}

	/**
	 * Tells whether a path names an entry directly inside a directory, not deeper,
	 * once the directory part is resolved to its real location. Any failure counts
	 * as "not inside".
	 *
	 * @param path      the path to test
	 * @param directory the directory, already resolved to its real location
	 * @return {@code true} if the path's parent is exactly that directory
	 */
	private static boolean isDirectlyInside(@Nonnull String path, @Nonnull String directory) {
		try {
			@Nullable
			Path parent = Path.of(path).toAbsolutePath().normalize().getParent();
			return parent != null && parent.toRealPath().equals(Path.of(directory));
		} catch (IOException | InvalidPathException unresolvable) {
			return false;
		}
	}

	/**
	 * Returns whether the intercepted call targets the Java Preferences API. Its
	 * backing store sits where the operating system puts it, so the student passes
	 * no path and the key and value arguments must not be checked as paths. No
	 * policy can scope that store to a directory, so only an allow-list of all
	 * paths ("*") permits it.
	 *
	 * @param declaringTypeName the fully qualified type the called method belongs
	 *                          to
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
	 * Accepts archive receivers loaded by the JDK. A student subclass could
	 * override {@code size()} and run code while the advice guard is active.
	 *
	 * @param instance          the receiver
	 * @param declaringTypeName the intercepted method's owner
	 * @return whether the receiver fits the archive method's owner
	 * @throws SecurityException if a student loader owns the receiver
	 */
	private static boolean isJdkArchiveReceiver(@Nullable Object instance, @Nonnull String declaringTypeName) {
		if (!(instance instanceof java.util.zip.ZipFile)
				|| !("java.util.jar.JarFile".equals(declaringTypeName) && instance instanceof java.util.jar.JarFile
						|| "java.util.zip.ZipFile".equals(declaringTypeName))) {
			return false;
		}
		requireTrustedRuntimeType(instance);
		return true;
	}

	/**
	 * Tells whether the call reads an entry of a {@code JarFile} or {@code ZipFile}
	 * that is already open. Opening it was checked against the policy, and an entry
	 * names no file of its own.
	 *
	 * @param action            the file-system action
	 * @param declaringTypeName the called method's class
	 * @param methodName        the called method
	 * @param methodSignature   its parameter list, such as {@code ()}
	 * @param parameters        the call arguments
	 * @param instance          the archive
	 * @return whether the call is such an entry read
	 */
	private static boolean isEntryReadOnOpenArchive(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nullable String methodName, @Nullable String methodSignature, @Nullable Object[] parameters,
			@Nullable Object instance) {
		if (!"read".equals(action) || !(instance instanceof java.util.zip.ZipFile archive)
				|| !isJdkArchiveReceiver(archive, declaringTypeName) || parameters == null) {
			return false;
		}
		boolean entryCall = "entries".equals(methodName) && "()".equals(methodSignature) && parameters.length == 0;
		boolean streamCall = "getInputStream".equals(methodName) && "(java.util.zip.ZipEntry)".equals(methodSignature)
				&& parameters.length == 1 && parameters[0] instanceof java.util.zip.ZipEntry;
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
	 * Checks actual path parameters, receivers and attributes for one filesystem
	 * action.
	 */
	private static void checkFileSystemInteractionForAction(@Nonnull String action,
			boolean allowNonExistingPathsToBeConsidered, @Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nonnull String methodSignature, @Nullable Object[] attributes, @Nullable Object[] parameters,
			@Nullable Object instance, @Nonnull String fileSystemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature) {
		@Nullable
		final String[] allowedPaths = getValueFromSettings(switch (action) {
		case "read" -> "pathsAllowedToBeRead";
		case "overwrite" -> "pathsAllowedToBeOverwritten";
		case "create" -> "pathsAllowedToBeCreated";
		case "execute" -> "pathsAllowedToBeExecuted";
		case "delete" -> "pathsAllowedToBeDeleted";
		default -> throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
		});
		boolean noAllowRuleConfigured = allowedPaths == null || allowedPaths.length == 0;
		if (isPreferencesBackingStore(declaringTypeName) && !allowsAllPaths(allowedPaths)) {
			throw new SecurityException(localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
					localizeAction(action), PREFERENCES_BACKING_STORE,
					describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
					buildDenialReason("file", action, noAllowRuleConfigured)));
		}
		if (isPreferencesBackingStore(declaringTypeName)) {
			return;
		}
		@Nullable
		String pathIllegallyInteractedThroughParameter = (parameters == null || parameters.length == 0) ? null
				: checkIfVariableCriteriaIsViolated(parameters, allowedPaths,
						parameterIgnoreValues(declaringTypeName + "." + methodName, methodName, instance),
						allowNonExistingPathsToBeConsidered);
		boolean isWriteAliasedAsCreate = "create".equals(action)
				&& ("java.io.FileOutputStream".equals(declaringTypeName)
						|| "java.io.FileWriter".equals(declaringTypeName)
						|| "java.io.PrintWriter".equals(declaringTypeName)
						|| ("java.nio.file.Files".equals(declaringTypeName)
								&& ("newBufferedWriter".equals(methodName) || "newOutputStream".equals(methodName))));
		String messageAction = isWriteAliasedAsCreate ? "overwrite" : action;
		boolean isJarResourceRead = isEntryReadOnOpenArchive(action, declaringTypeName, methodName, methodSignature,
				parameters, instance);
		if (pathIllegallyInteractedThroughParameter != null) {
			boolean isClassLoaderAccess = pathIllegallyInteractedThroughParameter.endsWith(".class")
					&& (isClassLoadingInProgress() || (studentCalledMethod != null
							&& (studentCalledMethod.startsWith("java.lang.Class.forName")
									|| studentCalledMethod.startsWith("java.lang.ClassLoader")
									|| studentCalledMethod.startsWith("jdk.internal.loader"))));
			boolean isSystemJarRead = "read".equals(action)
					&& isSystemJarReadExempt(pathIllegallyInteractedThroughParameter);
			boolean isExemptSystemFileAccess = isExemptSystemFileAccess(action,
					pathIllegallyInteractedThroughParameter);
			boolean isEntropySourceRead = isEntropySourceRead(action, pathIllegallyInteractedThroughParameter);
			boolean isJdkTempFileCreation = isJdkTempFileCreation(action, declaringTypeName, methodName,
					pathIllegallyInteractedThroughParameter);
			if (!isClassLoaderAccess && !isSystemJarRead && !isExemptSystemFileAccess && !isJarResourceRead
					&& !isEntropySourceRead && !isJdkTempFileCreation) {
				throw new SecurityException(localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
						localizeAction(messageAction), pathIllegallyInteractedThroughParameter,
						describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
						buildDenialReason("file", action, noAllowRuleConfigured)));
			}
		}
		@Nullable
		String pathIllegallyInteractedThroughReceiver = instance == null ? null
				: checkIfVariableCriteriaIsViolated(new Object[] { instance }, allowedPaths, IgnoreValues.NONE,
						allowNonExistingPathsToBeConsidered);
		if (pathIllegallyInteractedThroughReceiver != null) {
			boolean isInternalAllowed = pathIllegallyInteractedThroughReceiver.endsWith(".class")
					&& isClassLoadingInProgress();

			if (!isInternalAllowed && "read".equals(action)
					&& isSystemJarReadExempt(pathIllegallyInteractedThroughReceiver)) {
				isInternalAllowed = true;
			}
			if (!isInternalAllowed && isExemptSystemFileAccess(action, pathIllegallyInteractedThroughReceiver)) {
				isInternalAllowed = true;
			}
			if (!isInternalAllowed && isJarResourceRead) {
				isInternalAllowed = true;
			}

			if (!isInternalAllowed && isEntropySourceRead(action, pathIllegallyInteractedThroughReceiver)) {
				isInternalAllowed = true;
			}

			if (!isInternalAllowed) {
				throw new SecurityException(localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
						localizeAction(messageAction), pathIllegallyInteractedThroughReceiver,
						describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
						buildDenialReason("file", action, noAllowRuleConfigured)));
			}
		}
		@Nullable
		String pathIllegallyInteractedThroughAttribute = (attributes == null || attributes.length == 0) ? null
				: checkIfVariableCriteriaIsViolated(
						attributes, allowedPaths, FILE_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT
								.getOrDefault(declaringTypeName + "." + methodName, IgnoreValues.NONE),
						allowNonExistingPathsToBeConsidered);
		if (pathIllegallyInteractedThroughAttribute != null) {
			boolean isInternalAllowed = false;
			if ("/".equals(pathIllegallyInteractedThroughAttribute)) {
				isInternalAllowed = true;
			}
			if (pathIllegallyInteractedThroughAttribute.endsWith(".class") && (isClassLoadingInProgress()
					|| (studentCalledMethod != null && (studentCalledMethod.startsWith("java.lang.Class.forName")
							|| studentCalledMethod.startsWith("java.lang.ClassLoader")
							|| studentCalledMethod.startsWith("jdk.internal.loader"))))) {
				isInternalAllowed = true;
			}
			if (!isInternalAllowed && "read".equals(action)
					&& isSystemJarReadExempt(pathIllegallyInteractedThroughAttribute)) {
				isInternalAllowed = true;
			}
			if (!isInternalAllowed && isExemptSystemFileAccess(action, pathIllegallyInteractedThroughAttribute)) {
				isInternalAllowed = true;
			}
			if (!isInternalAllowed && isJarResourceRead) {
				isInternalAllowed = true;
			}

			if (!isInternalAllowed && isEntropySourceRead(action, pathIllegallyInteractedThroughAttribute)) {
				isInternalAllowed = true;
			}

			if (!isInternalAllowed) {
				throw new SecurityException(localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
						localizeAction(messageAction), pathIllegallyInteractedThroughAttribute,
						describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
						buildDenialReason("file", action, noAllowRuleConfigured)));
			}
		}
	}

	/**
	 * Checks one file-system call against the policy. A call without a method or
	 * class name is refused.
	 *
	 * @param action            the file-system action
	 * @param declaringTypeName the method's class
	 * @param methodName        the called method
	 * @param methodSignature   its parameter list, such as {@code ()}
	 * @param attributes        the receiver's fields
	 * @param parameters        the call arguments
	 * @param instance          the receiver, or {@code null}
	 * @throws SecurityException if the call is forbidden
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	public static void checkFileSystemInteraction(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull String methodSignature, @Nullable Object[] attributes,
			@Nullable Object[] parameters, @Nullable Object instance) {
		// Re-entrancy guard: the body below performs file-system work and stack walks
		// that can lazily load JDK classes (e.g. sun.nio.fs.UnixException). Loading
		// those re-enters this advice on the same thread; running the full check during
		// class definition triggers a ClassCircularityError. Skip nested invocations.
		if (!enterAdvice()) {
			return;
		}
		try {
			// <editor-fold desc="Check instrumentation mode early">
			@Nullable
			final String aopMode = getValueFromSettings("aopMode");
			if (aopMode == null || aopMode.isEmpty() || !"INSTRUMENTATION".equals(aopMode)) {
				return;
			}
			@Nullable
			final String restrictedPackage = getValueFromSettings("restrictedPackage");
			if (restrictedPackage == null || restrictedPackage.isEmpty()) {
				return;
			}
			if (isProjectSourcesFinderInProgress()) {
				return;
			}
			if (methodName == null || methodName.isBlank() || declaringTypeName == null
					|| declaringTypeName.isBlank()) {
				throw new SecurityException(localize("security.advice.file.system.unknown.action", "malformed method"));
			}
			@Nullable
			final String[] allowedClasses = getValueFromSettings("allowedListedClasses");
			// </editor-fold>
			// <editor-fold desc="Get information from attributes">
			@Nonnull
			final String fullMethodSignature = declaringTypeName + "." + methodName + methodSignature;
			// </editor-fold>
			// <editor-fold desc="Check callstack">
			@Nullable
			String fileSystemMethodToCheck = (restrictedPackage == null) ? null
					: checkIfCallstackCriteriaIsViolated(restrictedPackage, allowedClasses, declaringTypeName,
							methodName);
			if (fileSystemMethodToCheck == null) {
				return;
			}
			if (("java.util.jar.JarFile".equals(declaringTypeName) || "java.util.zip.ZipFile".equals(declaringTypeName))
					&& ("entries".equals(methodName) || "getInputStream".equals(methodName))
					&& !isJdkArchiveReceiver(instance, declaringTypeName)) {
				throw new SecurityException(localize("security.advice.file.system.unknown.action", "archive receiver"));
			}
			@Nullable
			String studentCalledMethod = findFirstMethodOutsideOfRestrictedPackage(restrictedPackage);
			// </editor-fold>

			List<Map.Entry<String, Boolean>> actionsToValidate = deriveActionChecks(action, declaringTypeName,
					methodName, parameters);
			checkPolicyFileProtection(action, declaringTypeName, methodName, parameters, instance, actionsToValidate,
					fileSystemMethodToCheck, fullMethodSignature, studentCalledMethod);
			if (checkCopyOrTransferSpecialCase(action, declaringTypeName, methodName, parameters, instance,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature)) {
				return;
			}
			if (checkTempFileCreationSpecialCase(action, declaringTypeName, methodName, parameters,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature)) {
				return;
			}
			for (Map.Entry<String, Boolean> actionCheck : actionsToValidate) {
				checkFileSystemInteractionForAction(actionCheck.getKey(), Boolean.TRUE.equals(actionCheck.getValue()),
						declaringTypeName, methodName, methodSignature, attributes, parameters, instance,
						fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
			}
		} finally {
			exitAdvice();
		}
	}
	// </editor-fold>

	// <editor-fold desc="Policy file protection">

	/**
	 * Refuses a write to a policy file of the test run whatever the grants say, so
	 * a {@code *} grant cannot let the tested code change its own rules. Runs
	 * before the grant check. The refusal text is built only on a refusal: looking
	 * up messages loads classes, and a class load here can re-enter this check.
	 *
	 * @throws SecurityException if the call may write a protected policy file, or
	 *                           writes while the protected files were never set
	 */
	private static void checkPolicyFileProtection(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nullable Object instance,
			@Nonnull List<Map.Entry<String, Boolean>> actionsToValidate, @Nonnull String fileSystemMethodToCheck,
			@Nonnull String fullMethodSignature, @Nullable String studentCalledMethod) {
		List<Object> targets = writeTargets(action, declaringTypeName, methodName, parameters, instance,
				actionsToValidate);
		if (targets.isEmpty()) {
			return;
		}
		@Nullable
		final String[] protectedFiles = getValueFromSettings("pathsProtectedFromWriting");
		if (protectedFiles == null) {
			throw new SecurityException(
					localize("security.advice.file.system.unknown.action", "policy file protection not installed"));
		}
		if (protectedFiles.length == 0) {
			return;
		}
		boolean moves = isMove(declaringTypeName, methodName);
		for (Object candidate : targets) {
			requireTrustedIfPath(candidate);
			@Nullable
			String hit = instance instanceof SecureDirectoryStream<?> && candidate instanceof Path name
					&& !name.isAbsolute() ? protectedFileNamed(name, protectedFiles)
							: protectedFileReachedBy(candidate, protectedFiles, moves);
			if (hit != null) {
				throw new SecurityException(localize("security.advice.policy.file.protected", fileSystemMethodToCheck,
						localizeAction(action), hit,
						describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod)));
			}
		}
	}

	/**
	 * Refuses a path of a type outside the JDK before any of its methods runs,
	 * since code of the tested program would run while nested checks are skipped.
	 *
	 * @param candidate a value the call may write
	 * @throws SecurityException if it is a path of an untrusted type
	 */
	private static void requireTrustedIfPath(@Nullable Object candidate) {
		if (candidate instanceof Path) {
			requireTrustedRuntimeType(candidate);
		}
	}

	/**
	 * What a call may write: the destination of a copy, otherwise every path
	 * argument and the receiver, if there is one. Content is skipped: text given to
	 * {@code Files} and arguments the method's rule ignores, such as
	 * {@code writeUTF} text. A constructor has no receiver yet, so a call such as
	 * {@code new Formatter()} without a path argument writes no file.
	 *
	 * @return the values to compare
	 */
	@Nonnull
	private static List<Object> writeTargets(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nullable Object instance,
			@Nonnull List<Map.Entry<String, Boolean>> actionsToValidate) {
		List<Object> targets = new ArrayList<>();
		if (isFilesOrProvider(declaringTypeName) && "copy".equals(methodName)) {
			if ("overwrite".equals(action) && parameters != null && parameters.length > 1) {
				targets.add(parameters[1]);
			}
			return targets;
		}
		if (!writes(actionsToValidate)) {
			return targets;
		}
		if (parameters != null) {
			for (Object parameter : filterVariables(parameters,
					parameterIgnoreValues(declaringTypeName + "." + methodName, methodName, instance))) {
				if (isPathArgument(declaringTypeName, parameter)) {
					targets.add(parameter);
				}
			}
		}
		if (instance != null) {
			targets.add(instance);
		}
		return targets;
	}

	/**
	 * Returns the protected file a name given to a directory stream may delete. The
	 * name is read inside the stream's folder, which Ares cannot see, so any
	 * protected file with the same last name counts as reached.
	 *
	 * @param name           a relative name
	 * @param protectedFiles the real locations of the protected files
	 * @return the protected file reached, or {@code null}
	 * @throws SecurityException if the name has no last name to compare
	 */
	@Nullable
	private static String protectedFileNamed(@Nonnull Path name, @Nonnull String[] protectedFiles) {
		@Nullable
		Path last = name.normalize().getFileName();
		if (last == null || last.toString().isEmpty() || "..".equals(last.toString())) {
			throw unresolvableWriteTarget(null);
		}
		for (String protectedFile : protectedFiles) {
			if (last.toString().equals(String.valueOf(Path.of(protectedFile).getFileName()))) {
				return protectedFile;
			}
		}
		return null;
	}

	/**
	 * The refusal for a write whose target Ares cannot place, so that the policy
	 * files stay protected when a path cannot be read.
	 *
	 * @param cause why the target cannot be placed, or {@code null}
	 * @return the refusal
	 */
	@Nonnull
	private static SecurityException unresolvableWriteTarget(@Nullable Exception cause) {
		return new SecurityException(localize("security.advice.file.system.unknown.action", "unresolvable path"),
				cause);
	}

	/**
	 * Tells whether a class is {@code Files} or a file-system provider, whose text
	 * arguments are content rather than paths.
	 *
	 * @param declaringTypeName the method's class
	 * @return true for {@code Files} and {@code FileSystemProvider}
	 */
	private static boolean isFilesOrProvider(@Nonnull String declaringTypeName) {
		return "java.nio.file.Files".equals(declaringTypeName)
				|| "java.nio.file.spi.FileSystemProvider".equals(declaringTypeName);
	}

	/**
	 * Tells whether an argument names a file: a path, file, URI or URL, or text
	 * outside {@code Files}, where text is content.
	 *
	 * @param declaringTypeName the method's class
	 * @param argument          the argument
	 * @return true if it may name a file
	 */
	private static boolean isPathArgument(@Nonnull String declaringTypeName, @Nullable Object argument) {
		if (argument instanceof String) {
			return !isFilesOrProvider(declaringTypeName);
		}
		return argument instanceof Path || argument instanceof File || argument instanceof URI
				|| argument instanceof URL || argument instanceof FileChannel;
	}

	/**
	 * Tells whether a call moves or renames, so that a folder holding a protected
	 * file counts as the file.
	 *
	 * @param declaringTypeName the method's class
	 * @param methodName        the called method
	 * @return true for a move or rename
	 */
	private static boolean isMove(@Nonnull String declaringTypeName, @Nonnull String methodName) {
		return isFilesOrProvider(declaringTypeName) && "move".equals(methodName)
				|| "java.io.File".equals(declaringTypeName) && "renameTo".equals(methodName);
	}

	/**
	 * Tells whether a call overwrites, creates or deletes, judged by the actions
	 * the grant check derives from its open options.
	 *
	 * @param actionsToValidate what the call does, as the grant check reads it
	 * @return true if it writes
	 */
	private static boolean writes(@Nonnull List<Map.Entry<String, Boolean>> actionsToValidate) {
		for (Map.Entry<String, Boolean> derived : actionsToValidate) {
			String key = derived.getKey();
			if ("overwrite".equals(key) || "create".equals(key) || "delete".equals(key)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Returns the protected file a value leads to, its links followed before any
	 * {@code ..} is applied, or {@code null}. For a move, a folder holding a
	 * protected file counts as reaching it.
	 *
	 * @return the protected file reached, or {@code null}
	 * @throws SecurityException if Ares cannot tell where the value leads
	 */
	@Nullable
	private static String protectedFileReachedBy(@Nullable Object value, @Nonnull String[] protectedFiles,
			boolean moves) {
		@Nullable
		Path path = asWrittenAbsolute(value);
		if (path == null) {
			return null;
		}
		Path reached = realLocation(path);
		for (String protectedFile : protectedFiles) {
			Path protectedPath = Path.of(protectedFile);
			if (protectedPath.equals(reached) || moves && protectedPath.startsWith(reached)) {
				return protectedFile;
			}
		}
		return null;
	}

	/**
	 * Returns a value as an absolute path with its {@code ..} parts kept, so links
	 * are followed before them as the file system does. A file channel gives its
	 * file, since trusted code may have opened it; streams give {@code null}.
	 *
	 * @param value a path, file, URI, URL, text, stream or channel
	 * @return the path; {@code null} for a value naming no local file
	 * @throws SecurityException if a path, file, URI or text cannot be read
	 */
	@Nullable
	private static Path asWrittenAbsolute(@Nullable Object value) {
		try {
			if (value instanceof Path path) {
				requireTrustedRuntimeType(path);
				return path.toAbsolutePath();
			} else if (value instanceof File file) {
				requireTrustedRuntimeType(file);
				return Path.of(file.getPath()).toAbsolutePath();
			} else if (value instanceof String text) {
				return Path.of(text).toAbsolutePath();
			} else if (value instanceof URI uri) {
				return "file".equalsIgnoreCase(uri.getScheme()) ? Path.of(uri).toAbsolutePath() : null;
			} else if (value instanceof URL url) {
				return "file".equalsIgnoreCase(url.getProtocol()) ? Path.of(url.toURI()).toAbsolutePath() : null;
			} else if (value instanceof FileChannel channel) {
				requireTrustedRuntimeType(channel);
				return fileChannelPath(channel);
			}
			return null;
		} catch (IllegalArgumentException | URISyntaxException unreadable) {
			throw unresolvableWriteTarget(unreadable);
		}
	}

	/**
	 * Where a path really leads: its nearest existing ancestor, the path itself
	 * when it exists, with every link followed, plus the rest. Links are resolved
	 * before {@code ..} is applied.
	 *
	 * @param path an absolute path, {@code ..} parts kept
	 * @return the real location
	 * @throws SecurityException if an existing part cannot be resolved
	 */
	@Nonnull
	private static Path realLocation(@Nonnull Path path) {
		return realLocation(path, 0);
	}

	/**
	 * Where a path really leads, as {@link #realLocation(Path)}. A dangling link,
	 * whose target does not exist yet, leads where the operating system would
	 * create through it.
	 *
	 * @param path an absolute path, {@code ..} parts kept
	 * @param hops the dangling links followed so far
	 * @return the real location
	 * @throws SecurityException if an existing part cannot be resolved, or after
	 *                           {@link #MAXIMUM_DANGLING_LINK_HOPS} links
	 */
	@Nonnull
	private static Path realLocation(@Nonnull Path path, int hops) {
		Path ancestor = path;
		while (ancestor != null && !Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) {
			ancestor = ancestor.getParent();
		}
		if (ancestor == null) {
			return path.normalize();
		}
		try {
			return ancestor.toRealPath().resolve(ancestor.relativize(path)).normalize();
		} catch (NoSuchFileException dangling) {
			return realLocation(throughDanglingLink(ancestor, hops, dangling).resolve(ancestor.relativize(path)),
					hops + 1);
		} catch (IOException | RuntimeException unresolvable) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "unresolvable path"),
					unresolvable);
		}
	}

	/**
	 * Where a dangling link points, resolved against its folder as the operating
	 * system does.
	 *
	 * @param link    an existing link whose target does not exist
	 * @param hops    the dangling links followed so far
	 * @param failure why the link could not be resolved
	 * @return the absolute target
	 * @throws SecurityException if it is no link, cannot be read, or the hop limit
	 *                           is reached
	 */
	@Nonnull
	private static Path throughDanglingLink(@Nonnull Path link, int hops, @Nonnull IOException failure) {
		if (hops >= MAXIMUM_DANGLING_LINK_HOPS || !Files.isSymbolicLink(link)) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "unresolvable path"),
					failure);
		}
		try {
			Path target = Files.readSymbolicLink(link);
			Path folder = link.getParent();
			return (folder == null ? target : folder.resolve(target)).toAbsolutePath();
		} catch (IOException | RuntimeException unreadable) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "unresolvable path"),
					unreadable);
		}
	}

	// </editor-fold>

	// <editor-fold desc="Native library loads">

	/**
	 * Checks a call of an execute method. A public {@code loadLibrary} call may be
	 * left to the check in {@code Runtime.loadLibrary0}, see
	 * {@link #shouldDeferToLoadLibrary0}.
	 *
	 * @param declaringTypeName the class
	 * @param methodName        the method
	 * @param methodSignature   for messages
	 * @param methodDescriptor  JVM descriptor
	 * @param attributes        receiver fields
	 * @param parameters        arguments
	 * @param instance          receiver
	 * @throws SecurityException if forbidden
	 */
	public static void checkExecuteInteraction(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nonnull String methodSignature, @Nullable String methodDescriptor, @Nullable Object[] attributes,
			@Nullable Object[] parameters, @Nullable Object instance) {
		if (isPublicLoadLibrary(declaringTypeName, methodName, methodDescriptor) && shouldDeferToLoadLibrary0(
				RUNNING_FEATURE_RELEASE, JavaInstrumentationLibraryLoadWeaveRecord.INSTALLATION.isWoven())) {
			return;
		}
		checkFileSystemInteraction("execute", declaringTypeName, methodName, methodSignature, attributes, parameters,
				instance);
	}

	/**
	 * Checks a load at {@code Runtime.loadLibrary0}. The JDK's own load passes; any
	 * other is checked as running that name. A name that is no path is refused only
	 * for student code under an instrumentation policy without a {@code *} execute
	 * rule.
	 *
	 * @param declaringTypeName the class
	 * @param methodName        the method
	 * @param methodSignature   for messages
	 * @param methodDescriptor  JVM descriptor
	 * @param fromClass         the caller the JDK names
	 * @param libraryName       the name
	 * @throws SecurityException if forbidden
	 */
	public static void checkLibraryLoad0(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nonnull String methodSignature, @Nullable String methodDescriptor, @Nullable Class<?> fromClass,
			@Nullable String libraryName) {
		if (isJdkOwnLibraryLoadWithinGuard(declaringTypeName, methodName, methodDescriptor, fromClass, libraryName)) {
			return;
		}
		if (isUnreadableAsPath(libraryName)) {
			refuseUnreadableLibraryName(declaringTypeName, methodName, methodSignature, libraryName);
			return;
		}
		checkFileSystemInteraction("execute", declaringTypeName, methodName, methodSignature, new Object[0],
				new Object[] { libraryName }, null);
	}

	/**
	 * Runs {@link #isJdkOwnLibraryLoad} inside the advice's guard against calling
	 * itself, since looking for the library file reads the file system. A nested
	 * call counts as not exempt; the check it then reaches skips nested calls too.
	 *
	 * @return {@code true} only for the JDK loading its own library
	 */
	private static boolean isJdkOwnLibraryLoadWithinGuard(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable String methodDescriptor, @Nullable Class<?> fromClass, @Nullable String libraryName) {
		if (!enterAdvice()) {
			return false;
		}
		try {
			return isJdkOwnLibraryLoad(declaringTypeName, methodName, methodDescriptor, fromClass, libraryName,
					TRUSTED_BOOT_LIBRARY_DIRECTORY);
		} finally {
			exitAdvice();
		}
	}

	/**
	 * Tells whether a call of {@code Runtime.loadLibrary0} is the JDK loading its
	 * own library. Sound because a JDK caller's loader skips its own search, so the
	 * JDK's folder is searched first. The public methods name the real caller; deep
	 * reflection on this one can name any class, but still only a plain name whose
	 * file lies directly in the JDK's library folder is exempt.
	 *
	 * @param bootLibraryDirectory the JDK's own library folder, or {@code null}
	 * @return {@code true} only if every condition holds
	 */
	static boolean isJdkOwnLibraryLoad(@Nullable String declaringTypeName, @Nullable String methodName,
			@Nullable String methodDescriptor, @Nullable Class<?> fromClass, @Nullable String libraryName,
			@Nullable Path bootLibraryDirectory) {
		return isLoadLibrary0(declaringTypeName, methodName, methodDescriptor) && isJdkCaller(fromClass)
				&& isPlainLibraryName(libraryName) && isBootLibraryFile(bootLibraryDirectory, libraryName);
	}

	/**
	 * Tells whether a method is exactly
	 * {@code java.lang.Runtime.loadLibrary0(Class, String)}, compared by its JVM
	 * descriptor.
	 *
	 * @return {@code true} only for that method
	 */
	static boolean isLoadLibrary0(@Nullable String declaringTypeName, @Nullable String methodName,
			@Nullable String methodDescriptor) {
		return JavaInstrumentationLibraryLoadWeaveRecord.DECLARING_TYPE.equals(declaringTypeName)
				&& JavaInstrumentationLibraryLoadWeaveRecord.METHOD_NAME.equals(methodName)
				&& JavaInstrumentationLibraryLoadWeaveRecord.METHOD_DESCRIPTOR.equals(methodDescriptor);
	}

	/**
	 * Tells whether the JVM's own loader or the platform loader defined a class, so
	 * that it is part of the JDK. {@code getClassLoader} cannot be overridden.
	 *
	 * @param fromClass the class the JDK says asked for the library
	 * @return {@code true} for a JDK class, {@code false} for any other or none
	 */
	static boolean isJdkCaller(@Nullable Class<?> fromClass) {
		if (fromClass == null) {
			return false;
		}
		ClassLoader loader = fromClass.getClassLoader();
		return loader == null || loader == ClassLoader.getPlatformClassLoader();
	}

	/**
	 * Tells whether a library name is a plain name: not empty, and without
	 * {@code /}, {@code \}, {@code .} or a NUL character. The name is checked as
	 * passed, without cutting anything off.
	 *
	 * @param libraryName the library name
	 * @return {@code true} for a plain name
	 */
	static boolean isPlainLibraryName(@Nullable String libraryName) {
		return libraryName != null && !libraryName.isEmpty() && libraryName.indexOf('/') < 0
				&& libraryName.indexOf('\\') < 0 && libraryName.indexOf('.') < 0 && libraryName.indexOf('\0') < 0;
	}

	/**
	 * Tells whether the JDK's library folder directly holds a regular file for the
	 * library, under the name the JVM gives it, such as {@code libnet.so}. A name
	 * that leads into another folder, such as a Windows drive-relative
	 * {@code C:evil}, never counts.
	 *
	 * @param bootLibraryDirectory the JDK's own library folder, or {@code null}
	 * @param libraryName          the library name
	 * @return {@code true} if that file exists directly there
	 */
	static boolean isBootLibraryFile(@Nullable Path bootLibraryDirectory, @Nonnull String libraryName) {
		if (bootLibraryDirectory == null) {
			return false;
		}
		try {
			Path candidate = bootLibraryDirectory.resolve(System.mapLibraryName(libraryName)).normalize();
			return bootLibraryDirectory.normalize().equals(candidate.getParent()) && Files.isRegularFile(candidate);
		} catch (InvalidPathException unreadable) {
			return false;
		}
	}

	/**
	 * Works out the JDK's own library folder from the value of
	 * {@code sun.boot.library.path}: {@code lib} on Linux and macOS, {@code bin} on
	 * Windows. It is accepted only as exactly one absolute folder inside the Java
	 * home.
	 *
	 * @param javaHome        the trusted Java home, or {@code null}
	 * @param bootLibraryPath the property's value, or {@code null}
	 * @param pathSeparator   the separator between several folders
	 * @return the folder, or {@code null} if the value is not accepted
	 */
	@Nullable
	static Path trustedBootLibraryDirectory(@Nullable String javaHome, @Nullable String bootLibraryPath,
			@Nonnull String pathSeparator) {
		if (javaHome == null || javaHome.isBlank() || bootLibraryPath == null || bootLibraryPath.isEmpty()
				|| bootLibraryPath.contains(pathSeparator)) {
			return null;
		}
		try {
			Path directory = Path.of(bootLibraryPath);
			if (!directory.isAbsolute()) {
				return null;
			}
			Path normalised = directory.normalize();
			return normalised.startsWith(Path.of(javaHome).toAbsolutePath().normalize()) ? normalised : null;
		} catch (InvalidPathException unreadable) {
			return null;
		}
	}

	/**
	 * Tells whether a method is one of the two public {@code loadLibrary} methods,
	 * compared by its JVM descriptor.
	 *
	 * @return {@code true} for {@code System.loadLibrary(String)} and
	 *         {@code Runtime.loadLibrary(String)}
	 */
	static boolean isPublicLoadLibrary(@Nullable String declaringTypeName, @Nullable String methodName,
			@Nullable String methodDescriptor) {
		return ("java.lang.System".equals(declaringTypeName) || "java.lang.Runtime".equals(declaringTypeName))
				&& "loadLibrary".equals(methodName) && LOAD_LIBRARY_DESCRIPTOR.equals(methodDescriptor);
	}

	/**
	 * Tells whether a JDK feature release is one whose public {@code loadLibrary}
	 * methods were checked to call {@code Runtime.loadLibrary0}.
	 *
	 * @param featureRelease the feature release, such as 21
	 * @return {@code true} for 17, 21 and 25 only
	 */
	static boolean isAuditedFeatureRelease(int featureRelease) {
		return AUDITED_FEATURE_RELEASES.contains(featureRelease);
	}

	/**
	 * Tells whether a public {@code loadLibrary} check may leave the call to the
	 * check in {@code Runtime.loadLibrary0}: only if that check was really woven in
	 * and the JDK is an audited release. Otherwise the public method is checked
	 * itself, so a missing check one step deeper never lets a load through.
	 *
	 * @param featureRelease the running JDK's feature release
	 * @param woven          whether the sealed record says the check was woven
	 * @return {@code true} if the public check may do nothing
	 */
	static boolean shouldDeferToLoadLibrary0(int featureRelease, boolean woven) {
		return woven && isAuditedFeatureRelease(featureRelease);
	}

	/**
	 * Tells whether the file check cannot read a name as a path, for example
	 * because it holds a NUL character. Such a name would pass that check unseen.
	 *
	 * @param libraryName the library name, or {@code null}
	 * @return {@code true} if the name is not {@code null} and not a valid path
	 */
	static boolean isUnreadableAsPath(@Nullable String libraryName) {
		if (libraryName == null) {
			return false;
		}
		try {
			Path.of(libraryName);
			return false;
		} catch (InvalidPathException unreadable) {
			return true;
		}
	}

	/**
	 * Refuses a library load whose name cannot be read as a path, in the cases the
	 * file check would refuse a readable one: instrumentation is active, student
	 * code is on the call stack and the execute allow-list does not allow every
	 * path. The message is the file check's own.
	 *
	 * @throws SecurityException in those cases
	 */
	private static void refuseUnreadableLibraryName(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nonnull String methodSignature, @Nonnull String libraryName) {
		if (!enterAdvice()) {
			return;
		}
		try {
			@Nullable
			String restrictedPackage = getValueFromSettings("restrictedPackage");
			if (!"INSTRUMENTATION".equals(getValueFromSettings("aopMode")) || restrictedPackage == null
					|| restrictedPackage.isEmpty() || isProjectSourcesFinderInProgress()) {
				return;
			}
			@Nullable
			String violatingMethod = checkIfCallstackCriteriaIsViolated(restrictedPackage,
					getValueFromSettings("allowedListedClasses"), declaringTypeName, methodName);
			@Nullable
			String[] allowedPaths = getValueFromSettings("pathsAllowedToBeExecuted");
			if (violatingMethod == null || allowsEveryPath(allowedPaths)) {
				return;
			}
			@Nullable
			String studentCalledMethod = findFirstMethodOutsideOfRestrictedPackage(restrictedPackage);
			throw new SecurityException(localize("security.advice.illegal.file.execution", violatingMethod,
					localizeAction("execute"), libraryName.replace("\0", "\\0"),
					describeSignature(declaringTypeName + "." + methodName + methodSignature)
							+ describeCaller(studentCalledMethod),
					buildDenialReason("file", "execute", allowedPaths == null || allowedPaths.length == 0)));
		} finally {
			exitAdvice();
		}
	}

	/**
	 * Tells whether an allow-list holds the {@code *} entry, which allows every
	 * path.
	 *
	 * @param allowedPaths the allow-list, possibly {@code null}
	 * @return {@code true} if it allows every path
	 */
	private static boolean allowsEveryPath(@Nullable String[] allowedPaths) {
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
	// </editor-fold>
}
