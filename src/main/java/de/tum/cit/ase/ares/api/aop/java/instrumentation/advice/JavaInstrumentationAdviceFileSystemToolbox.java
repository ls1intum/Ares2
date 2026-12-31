package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.channels.Channel;
import java.nio.channels.FileChannel;
import java.nio.channels.NetworkChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Checks the file-system calls of supervised code against the policy at run
 * time, for the instrumentation backend: reading, creating, overwriting,
 * executing and deleting files. It reads the settings and the messages by
 * reflection, so it needs no direct link to those classes, and cannot be
 * instantiated.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @version 2.0.0
 */
public final class JavaInstrumentationAdviceFileSystemToolbox extends JavaInstrumentationAdviceAbstractToolbox {

	// <editor-fold desc="Constants">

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
					IgnoreValues.allExcept(findFieldIndex(ProcessBuilder.class, "command"))),
			// ProcessBuilder.redirectOutput/redirectError/redirectInput(File) - only the
			// File argument names the file; the command strings are not paths.
			Map.entry("java.lang.ProcessBuilder.redirectOutput", IgnoreValues.ALL),
			Map.entry("java.lang.ProcessBuilder.redirectError", IgnoreValues.ALL),
			Map.entry("java.lang.ProcessBuilder.redirectInput", IgnoreValues.ALL));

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
			// The same three on a RandomAccessFile write to the file it has open.
			Map.entry("java.io.RandomAccessFile.writeUTF", IgnoreValues.ALL),
			Map.entry("java.io.RandomAccessFile.writeChars", IgnoreValues.ALL),
			Map.entry("java.io.RandomAccessFile.writeBytes", IgnoreValues.ALL),
			// Scanner(String) scans that text, Scanner(InputStream) a stream. A File or
			// Path is checked where the Scanner opens the stream underneath, so no
			// argument here is read as a path.
			Map.entry("java.util.Scanner.<init>", IgnoreValues.ALL),
			// StringReader(String) - the argument is the text it reads, never a path.
			Map.entry("java.io.StringReader.<init>", IgnoreValues.ALL),
			// InputStreamReader(InputStream, String charset) and OutputStreamWriter(
			// OutputStream, String charset) wrap an open stream; the charset name is not a
			// path.
			Map.entry("java.io.InputStreamReader.<init>", IgnoreValues.ALL),
			Map.entry("java.io.OutputStreamWriter.<init>", IgnoreValues.ALL),
			// Properties.store/storeToXML write to an open stream; the comment and the
			// charset name are not paths.
			Map.entry("java.util.Properties.store", IgnoreValues.ALL),
			Map.entry("java.util.Properties.storeToXML", IgnoreValues.ALL),
			// PrintStream(OutputStream|File|String, [boolean], [String charset]) - keep
			// only index 0 (the sink); a charset name like "UTF-8" passed when wrapping a
			// socket/stream is not a path. File/String-named PrintStreams still validate
			// their path at index 0.
			Map.entry("java.io.PrintStream.<init>", IgnoreValues.allExcept(0)),
			// PrintWriter(String|File, String charset) and Formatter(String|File, String
			// charset, [Locale]) - only the file (index 0); the charset name is not a path.
			Map.entry("java.io.PrintWriter.<init>", IgnoreValues.allExcept(0)),
			Map.entry("java.util.Formatter.<init>", IgnoreValues.allExcept(0)),
			// ImageIO.write(RenderedImage, String format, File|stream) - only the target
			// (index 2); a format name like "png" is not a path.
			Map.entry("javax.imageio.ImageIO.write", IgnoreValues.allExcept(2)),
			// FileSystemView.getChild(File dir, String name) and isParent(File dir, File
			// file) list dir; only dir is checked, the name is not a path and the file is
			// not listed.
			Map.entry("javax.swing.filechooser.FileSystemView.getChild", IgnoreValues.allExcept(0)),
			Map.entry("javax.swing.filechooser.FileSystemView.isParent", IgnoreValues.allExcept(0)),
			// getSystemIcon(File, int, int): only the file, the two sizes are not paths
			Map.entry("javax.swing.filechooser.FileSystemView.getSystemIcon", IgnoreValues.allExcept(0)),
			// readAttributes, getAttribute, getFileAttributeView: the path first, then
			// only an attribute name such as "basic:size", a class or link options
			Map.entry("java.nio.file.Files.readAttributes", IgnoreValues.allExcept(0)),
			Map.entry("java.nio.file.Files.getAttribute", IgnoreValues.allExcept(0)),
			Map.entry("java.nio.file.Files.getFileAttributeView", IgnoreValues.allExcept(0)),
			Map.entry("java.nio.file.spi.FileSystemProvider.readAttributes", IgnoreValues.allExcept(0)),
			Map.entry("java.nio.file.spi.FileSystemProvider.readAttributesIfExists", IgnoreValues.allExcept(0)),
			Map.entry("java.nio.file.spi.FileSystemProvider.getFileAttributeView", IgnoreValues.allExcept(0)),
			// parse(InputStream, String) and parse(InputStream, handler, String): the last
			// text is the address other files are looked up from, not a file to open
			Map.entry("javax.xml.parsers.DocumentBuilder.parse", IgnoreValues.allExcept(0)),
			Map.entry("javax.xml.parsers.SAXParser.parse", IgnoreValues.allExcept(0)));

	/**
	 * The JDK classes whose subclasses share their argument rules. A call on a
	 * subclass of one, a student's own included, that has no rule of its own is
	 * read with the rule of the method it inherits, so an attribute, child name or
	 * comment is never taken for a path.
	 */
	@Nonnull
	private static final List<String> CLASSES_SHARING_ARGUMENT_RULES = List.of("javax.swing.filechooser.FileSystemView",
			"java.nio.file.spi.FileSystemProvider", "java.util.Properties", "javax.xml.parsers.DocumentBuilder",
			"javax.xml.parsers.SAXParser");

	/**
	 * The prefix of the JDK's own nested readers, such as the one
	 * {@code Reader.of(CharSequence)} returns and Java 25 builds a StringReader on.
	 * Their constructors take text or a stream, never a path.
	 */
	@Nonnull
	private static final String JDK_NESTED_READER_PREFIX = "java.io.Reader$";

	/**
	 * The DataOutput methods whose only argument is text written into the output,
	 * never a path, on any class that implements DataOutput. The file written to is
	 * still checked through the receiver.
	 */
	@Nonnull
	private static final Set<String> DATA_OUTPUT_PAYLOAD_METHODS = Set.of("writeUTF", "writeChars", "writeBytes");

	/**
	 * Returns which arguments of a call are checked as paths. The exact rule wins;
	 * the text written by a DataOutput is never one; no argument of a JDK nested
	 * reader's constructor is a path; a receiver whose class extends one of
	 * {@link #CLASSES_SHARING_ARGUMENT_RULES} falls back to that class's rule,
	 * found by comparing class names, so no desktop class is loaded.
	 *
	 * @param methodKey  the called method as declaring type and name
	 * @param methodName the called method's name
	 * @param parameters the call arguments
	 * @param instance   the receiver, or {@code null} for a static call
	 * @return the rule for the call's arguments
	 */
	@Nonnull
	private static IgnoreValues parameterIgnoreValues(@Nonnull String methodKey, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nullable Object instance) {
		if (namesAFileForTheJdk(methodKey, methodName, instance)) {
			return onlyTheNamedFile(parameters);
		}
		@Nullable
		IgnoreValues exact = FILE_SYSTEM_IGNORE_PARAMETERS_EXCEPT.get(methodKey);
		if (exact != null) {
			return exact;
		}
		if (isTempFolderCreation(methodKey)) {
			return parameters != null && parameters.length == 2 ? IgnoreValues.ALL : IgnoreValues.allExcept(0);
		}
		@Nullable
		IgnoreValues attributeRule = parameters == null ? null
				: jdkAttributeIgnoreValues(methodKey, methodName, parameters, instance);
		if (attributeRule != null) {
			return attributeRule;
		}
		if (DATA_OUTPUT_PAYLOAD_METHODS.contains(methodName) && implementsByName(instance, "java.io.DataOutput")) {
			return IgnoreValues.ALL;
		}
		if (methodKey.startsWith(JDK_NESTED_READER_PREFIX) && methodKey.endsWith(".<init>")) {
			return IgnoreValues.ALL;
		}
		@Nullable
		String sharingClass = instance == null ? null : classSharingArgumentRules(instance.getClass());
		if (sharingClass == null) {
			return IgnoreValues.NONE;
		}
		return FILE_SYSTEM_IGNORE_PARAMETERS_EXCEPT.getOrDefault(sharingClass + "." + methodName, IgnoreValues.NONE);
	}

	/**
	 * Names the class of {@link #CLASSES_SHARING_ARGUMENT_RULES} a class is or
	 * extends, by name, walking up the superclasses.
	 *
	 * @param type the receiver's class
	 * @return that class's name, or {@code null} if it extends none of them
	 */
	@Nullable
	private static String classSharingArgumentRules(@Nonnull Class<?> type) {
		for (Class<?> current = type; current != null; current = current.getSuperclass()) {
			if (CLASSES_SHARING_ARGUMENT_RULES.contains(current.getName())) {
				return current.getName();
			}
		}
		return null;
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
	 * Stands for a log file's generation number, a character no real path holds.
	 */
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
	 * The devices the JDK reads random seed bytes from. A read of one is allowed
	 * only while the JDK's own random-number code is doing it, never because of the
	 * name alone.
	 */
	@Nonnull
	private static final Set<String> ENTROPY_SOURCE_PATHS = Set.of("/dev/urandom", "/dev/random");

	/**
	 * The {@code Files} methods the JDK calls to create a temp file:
	 * {@code createFile}, which opens it through {@code newByteChannel} of
	 * {@code Files} and then of the provider; on Linux the provider goes on to its
	 * {@code newFileChannel}. Creating a temp directory goes through
	 * {@code createDirectory} and is not listed.
	 */
	@Nonnull
	private static final Set<String> JDK_TEMP_FILE_STEPS = Set.of("createFile", "newByteChannel", "newFileChannel");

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
	 * The most links one path may pass through before it counts as a loop, as on
	 * Linux.
	 */
	private static final int MAX_LINK_HOPS = 40;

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
	 * Tells whether a path lies outside every allowed path, pinned already. No list
	 * or an empty one allows nothing, {@code *} everything. Links are followed
	 * first; a path whose real place cannot be found is forbidden. A path of a type
	 * outside the JDK is refused before it is touched.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param target                the path to test
	 * @param allowedPathsAsStrings the allowed paths, or null
	 * @return true if the path is forbidden
	 */
	private static boolean checkIfPathIsForbidden(@Nullable FileTarget target,
			@Nullable String[] allowedPathsAsStrings) {
		if (target == null || target.path() == null) {
			return false;
		}
		Path actualPath = target.path();
		requireTrustedRuntimeType(actualPath);
		if (target.archive() != null) {
			return checkIfPathIsForbidden(new FileTarget(actualPath, target.entry()),
					pathsAllowedForArchive(target.archive(), allowedPathsAsStrings));
		}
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
				candidate = target.entry() ? entryPlace(actualPath.toAbsolutePath()) : placeLinksFollowed(actualPath);
			} catch (IOException unresolvable) {
				return true;
			}
		} else {
			// For non-existing targets, resolve symlinks in the deepest existing ancestor
			// (usually the parent directory) and re-append the remaining segments, so a
			// symlinked parent cannot redirect a create/overwrite outside the allow-list.
			candidate = resolveExistingAncestorRealPath(actualPath.toAbsolutePath());
		}
		if (candidate == null) {
			return true;
		}

		boolean hasAllowedPrefix = false;
		for (String allowedPathsAsString : allowedPathsAsStrings) {
			@Nullable
			Path pinnedGrant = variableToPath(allowedPathsAsString, true);
			if (pinnedGrant != null && candidate.startsWith(pinnedGrant)) {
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
	 * Tells whether a copy or move replaces a link at its destination: one with
	 * {@code REPLACE_EXISTING}, or a move of a secure directory stream, which
	 * replaces whatever stands at its target without that option. The JDK then
	 * replaces the link itself and does not follow it.
	 *
	 * @param parameters      the call arguments
	 * @param destination     the destination, isolated from them
	 * @param secureDirectory whether a secure directory stream moves
	 * @return whether the call replaces a link
	 */
	private static boolean replacesALink(@Nullable Object[] parameters, @Nonnull Object[] destination,
			boolean secureDirectory) {
		if (destination.length != 1 || !secureDirectory && !hasReplaceExisting(parameters)) {
			return false;
		}
		FileTarget target = variableToTarget(destination[0], true);
		return target != null && Files.isSymbolicLink(target.path());
	}

	/**
	 * The real place of a path whose last part may not exist yet: its deepest
	 * existing folder is resolved by the file system, links before {@code ..}, and
	 * the rest is added as written, so a linked folder cannot redirect a create.
	 *
	 * @param absolute the absolute path, as passed, not normalised
	 * @return the real place, or {@code null} if that folder cannot be resolved or
	 *         a {@code ..} follows a name that does not exist yet
	 */
	@Nullable
	private static Path resolveExistingAncestorRealPath(@Nonnull Path absolute) {
		Path ancestor = absolute;
		while (ancestor != null && !Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS)) {
			ancestor = ancestor.getParent();
		}
		if (ancestor == null) {
			return null;
		}
		if (ancestor.getNameCount() == absolute.getNameCount()) {
			return realPathOrNull(ancestor);
		}
		Path rest = absolute.subpath(ancestor.getNameCount(), absolute.getNameCount());
		for (Path name : rest) {
			if ("..".equals(name.toString())) {
				return null;
			}
		}
		@Nullable
		Path real = realPathOrNull(ancestor);
		return real == null ? null : real.resolve(rest.toString());
	}

	/**
	 * The real place of an entry itself: its folder resolved by the file system,
	 * then its own name, so a link there is not followed, as a delete or a move
	 * onto it does not follow it.
	 *
	 * @param absolute the absolute path, not normalised
	 * @return the entry's place, or {@code null} if its folder cannot be resolved
	 */
	@Nullable
	private static Path entryPlace(@Nonnull Path absolute) {
		@Nullable
		Path parent = absolute.getParent();
		@Nullable
		Path name = absolute.getFileName();
		if (parent == null || name == null || ".".equals(name.toString()) || "..".equals(name.toString())) {
			return realPathOrNull(absolute);
		}
		@Nullable
		Path folder = resolveExistingAncestorRealPath(parent);
		return folder == null ? null : folder.resolve(name.toString());
	}

	/**
	 * The values as entries: each one naming a local file becomes a target whose
	 * last name is not followed. Anything else, and arrays and lists, stay as they
	 * are and are checked with every link followed.
	 *
	 * @param values the values, or {@code null}
	 * @return the values, as entries where possible, or {@code null}
	 */
	@Nullable
	private static Object[] asEntries(@Nullable Object[] values) {
		if (values == null) {
			return null;
		}
		Object[] entries = new Object[values.length];
		for (int i = 0; i < values.length; i++) {
			entries[i] = asEntry(values[i]);
		}
		return entries;
	}

	/**
	 * One value as an entry, see {@link #asEntries}.
	 *
	 * @param value the value, or {@code null}
	 * @return the entry, or the value itself
	 */
	@Nullable
	private static Object asEntry(@Nullable Object value) {
		if (value == null || value instanceof FileTarget || value.getClass().isArray() || value instanceof List<?>) {
			return value;
		}
		@Nullable
		Path path = variableToPath(value, true);
		return path == null ? value : new FileTarget(path, true, archiveHolding(value));
	}

	/**
	 * Checks the values an action reads. Values acted on as entries, see
	 * {@link #actsOnEntries}, have their last link not followed, but only after the
	 * ignored values are dropped, since an ignored value such as written text names
	 * no file. A symbolic link the policy names for this very action is not checked
	 * as an entry. Other values follow every link.
	 *
	 * @param onEntries             whether the values are checked as entries
	 * @param namedLinks            the links named for this action, or {@code null}
	 * @param values                the values
	 * @param allowedPaths          the allowed paths; null or empty allows nothing
	 * @param ignore                the values to skip
	 * @param allowNonExistingPaths whether missing paths are checked too
	 * @return the first path that is not allowed, or null if none is
	 */
	@Nullable
	private static String checkValuesOfAction(boolean onEntries, @Nullable String[] namedLinks,
			@Nonnull Object[] values, @Nullable String[] allowedPaths, @Nonnull IgnoreValues ignore,
			boolean allowNonExistingPaths) {
		if (onEntries) {
			return checkIfVariableCriteriaIsViolated(
					withoutNamedLinks(asEntries(filterVariables(values, ignore)), namedLinks), allowedPaths,
					IgnoreValues.NONE, allowNonExistingPaths);
		}
		return checkIfVariableCriteriaIsViolated(values, allowedPaths, ignore, allowNonExistingPaths);
	}

	/**
	 * The symbolic links the policy names for an action whose list is the one
	 * given. They count only while they were installed with that very list, so a
	 * list and links of different installations never combine.
	 *
	 * @param action       the action
	 * @param allowedPaths the list read for the action
	 * @return the links' places, or {@code null}
	 */
	@Nullable
	private static String[] namedLinksOf(@Nonnull String action, @Nullable String[] allowedPaths) {
		@Nullable
		String setting = switch (action) {
		case "overwrite" -> "linkEntriesAllowedToBeOverwritten";
		case "create" -> "linkEntriesAllowedToBeCreated";
		case "delete" -> "linkEntriesAllowedToBeDeleted";
		default -> null;
		};
		if (setting == null || allowedPaths == null) {
			return null;
		}
		@Nullable
		Object[] installed = getValueFromSettings(setting);
		return installed != null && installed.length == 2 && installed[0] == allowedPaths
				&& installed[1] instanceof String[] links ? links : null;
	}

	/**
	 * The entries without the symbolic links the policy names, each still a link.
	 *
	 * @param entries    the entries, or {@code null}
	 * @param namedLinks the named links' places, or {@code null}
	 * @return the entries left
	 */
	@Nonnull
	private static Object[] withoutNamedLinks(@Nullable Object[] entries, @Nullable String[] namedLinks) {
		if (entries == null) {
			return new Object[0];
		}
		if (namedLinks == null || namedLinks.length == 0) {
			return entries;
		}
		List<Object> left = new ArrayList<>();
		for (@Nullable
		Object entry : entries) {
			if (!isNamedLink(entry, namedLinks)) {
				left.add(entry);
			}
		}
		return left.toArray();
	}

	/**
	 * Tells whether an entry is a symbolic link, now, at a place the policy names,
	 * both spelt as the file system spells them.
	 *
	 * @param entry      the entry
	 * @param namedLinks the named links' places
	 * @return true for a named link
	 */
	private static boolean isNamedLink(@Nullable Object entry, @Nonnull String[] namedLinks) {
		if (!(entry instanceof FileTarget target) || target.path() == null) {
			return false;
		}
		Path path = target.path();
		requireTrustedRuntimeType(path);
		if (!Files.isSymbolicLink(path)) {
			return false;
		}
		@Nullable
		Path place = entryPlace(path.toAbsolutePath());
		try {
			return place != null
					&& List.of(namedLinks).contains(place.toRealPath(LinkOption.NOFOLLOW_LINKS).toString());
		} catch (IOException unreadable) {
			return false;
		}
	}

	/**
	 * Tells whether an action works on a path's entry rather than on what a link
	 * there points to: a delete, the create or overwrite of a move or rename, which
	 * move or replace the link itself, even one that points nowhere, and taking an
	 * attribute view that does not follow links.
	 *
	 * @param action            the action
	 * @param declaringTypeName the class
	 * @param methodName        the method
	 * @param parameters        the arguments
	 * @param instance          the receiver, or {@code null}
	 * @return true if the values are checked as entries
	 */
	private static boolean actsOnEntries(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nullable Object instance) {
		return "delete".equals(action) || (("overwrite".equals(action) || "create".equals(action))
				&& (isMoveOrRename(declaringTypeName, methodName, instance)
						|| isAttributeViewOfTheLinkItself(declaringTypeName, methodName, parameters, instance)));
	}

	/**
	 * Tells whether a call takes an attribute view that does not follow links, so
	 * the view changes a link itself. Not following is the only {@link LinkOption}
	 * there is, so any option counts. Its value is not read, as other code could
	 * change it after the check.
	 *
	 * @param declaringTypeName the class
	 * @param methodName        the method
	 * @param parameters        the arguments
	 * @param instance          the receiver, or {@code null}
	 * @return true for a view that does not follow links
	 */
	private static boolean isAttributeViewOfTheLinkItself(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nullable Object instance) {
		return "getFileAttributeView".equals(methodName)
				&& (isFilesOrProvider(declaringTypeName, instance)
						|| instance instanceof java.nio.file.SecureDirectoryStream)
				&& parameterAt(parameters, 2) instanceof LinkOption[] options && options.length > 0;
	}

	/**
	 * Tells whether a call is {@code Files.move}, {@code File.renameTo}, or the
	 * {@code move} of a file system provider or a secure directory stream.
	 *
	 * @param declaringTypeName the class
	 * @param methodName        the method
	 * @param instance          the receiver, or {@code null}
	 * @return true for a move or a rename
	 */
	private static boolean isMoveOrRename(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object instance) {
		return ("move".equals(methodName) && (isFilesOrProvider(declaringTypeName, instance)
				|| instance instanceof java.nio.file.SecureDirectoryStream))
				|| ("renameTo".equals(methodName) && "java.io.File".equals(declaringTypeName));
	}

	/**
	 * Tells whether a call goes to {@code Files} or to a file system provider. A
	 * provider is also known by its receiver, since the instrumentation names the
	 * provider's own class rather than {@code FileSystemProvider}.
	 *
	 * @param declaringTypeName the class
	 * @param instance          the receiver, or {@code null}
	 * @return true for {@code Files} or a provider
	 */
	private static boolean isFilesOrProvider(@Nonnull String declaringTypeName, @Nullable Object instance) {
		return "java.nio.file.Files".equals(declaringTypeName)
				|| "java.nio.file.spi.FileSystemProvider".equals(declaringTypeName)
				|| instance instanceof java.nio.file.spi.FileSystemProvider;
	}

	/**
	 * The moved file as the access guard checks it, with its links followed. A
	 * moved link that points nowhere stays a link, and reading through it is
	 * checked where it will point, so the guard checks the link's own place.
	 *
	 * @param original the moved file, in a one-element array or empty
	 * @return the values to check
	 */
	@Nonnull
	private static Object[] movedEntry(@Nonnull Object[] original) {
		@Nullable
		Path path = original.length == 0 ? null : variableToPath(original[0], true);
		return path != null && Files.isSymbolicLink(path) && realPathOrNull(path) == null ? asEntries(original)
				: original;
	}

	/**
	 * Where an existing path leads, its links followed. A symbolic link whose
	 * target is missing leads where the operating system would create that target,
	 * see {@link #resolveInSystemOrder}, unless a {@code ..} comes on the way,
	 * which systems apply in different orders.
	 *
	 * @param path the existing path
	 * @return its place, or {@code null} if a link there cannot be followed
	 * @throws IOException if the path cannot be resolved and is no link
	 */
	@Nullable
	private static Path placeLinksFollowed(@Nonnull Path path) throws IOException {
		try {
			return path.toRealPath();
		} catch (IOException unresolvable) {
			if (Files.isSymbolicLink(path)) {
				return resolveWithoutParentSteps(path.toAbsolutePath());
			}
			throw unresolvable;
		}
	}

	/**
	 * The real place of an existing path, links followed.
	 *
	 * @param path the path
	 * @return its real place, or {@code null} if it cannot be resolved
	 */
	@Nullable
	private static Path realPathOrNull(@Nonnull Path path) {
		try {
			return path.toRealPath();
		} catch (IOException unresolvable) {
			return null;
		}
	}

	// </editor-fold>

	// <editor-fold desc="Conversion handling">
	/**
	 * Turns a value naming a local file into an absolute path for the checks. It is
	 * not normalised, so {@code ..} stays for the file system to apply after the
	 * links before it, as the operating system does.
	 *
	 * @param variableValue                       the value to turn into a path
	 * @param allowNonExistingPathsToBeConsidered unused, as
	 *                                            {@code checkIfPathIsForbidden}
	 *                                            decides about missing paths
	 * @return the absolute path, or null if the value names no local file
	 */
	@SuppressWarnings("unused")
	@Nullable
	private static Path variableToPath(@Nullable Object variableValue, boolean allowNonExistingPathsToBeConsidered) {
		@Nullable
		Path givenPath = variableToGivenPath(variableValue);
		return givenPath == null ? null : givenPath.toAbsolutePath();
	}

	/**
	 * Turns a path, URI, URL, string, file or file channel into the path it names,
	 * exactly as given: possibly relative and with any {@code ..} still in it. A
	 * path or file is only used when the JDK implements it, as other code could run
	 * anything when called. A URI or URL that is no file, an invalid path and any
	 * other value give {@code null}; an empty string is refused. A path that does
	 * not exist yet is still returned, so that it is checked too.
	 */
	@Nullable
	private static Path variableToGivenPath(@Nullable Object variableValue) {
		try {
			return givenPathOf(variableValue);
		} catch (IllegalArgumentException | URISyntaxException ignored) {
			return null;
		}
	}

	/**
	 * Turns a value into the path it names as {@code variableToGivenPath} does, but
	 * refuses a string, URI or URL that is no valid path. The check that protects
	 * the policy files uses it, so such a value is never taken for no path.
	 */
	@Nullable
	private static Path variableToCheckedGivenPath(@Nullable Object variableValue) {
		try {
			return givenPathOf(variableValue);
		} catch (IllegalArgumentException | URISyntaxException invalid) {
			throw new SecurityException(localize("security.instrumentation.invalid.path", shownText(variableValue)),
					invalid);
		}
	}

	/**
	 * Finds the file the JDK opens for a {@code file:} URL. Some JDK classes open
	 * the URL itself and others the text it gives, so both have to name the same
	 * file, and the handler that writes the text has to be the JDK's own.
	 *
	 * @param address the URL
	 * @return the file
	 * @throws IllegalArgumentException if it names none, or not surely one
	 */
	@Nonnull
	private static Path fileOpenedAt(@Nonnull URL address) {
		if (!hasTheFileHandlerOfTheJdk(address)) {
			throw new IllegalArgumentException(address.getPath());
		}
		Path file = fileNamedByThePartsOf(address);
		try {
			if (file.equals(fileNamedByThePartsOf(new URL(address.toExternalForm())))) {
				return file;
			}
		} catch (MalformedURLException unreadable) {
			throw new IllegalArgumentException(address.getPath(), unreadable);
		}
		throw new IllegalArgumentException(address.getPath());
	}

	/**
	 * Tells whether the JDK's own handler for files serves a URL. A handler made by
	 * the code under test could give another address at every question. One Ares
	 * cannot read counts as such.
	 *
	 * @param address the URL
	 * @return {@code true} if it is the JDK's own
	 */
	private static boolean hasTheFileHandlerOfTheJdk(@Nonnull URL address) {
		try {
			Field field = URL.class.getDeclaredField("handler");
			field.setAccessible(true);
			Object handler = field.get(address);
			return handler != null && handler.getClass().getClassLoader() == null
					&& "sun.net.www.protocol.file.Handler".equals(handler.getClass().getName());
		} catch (NoSuchFieldException | IllegalAccessException | InaccessibleObjectException unreadable) {
			return false;
		}
	}

	/**
	 * Builds the file name from the parts of a {@code file:} URL as the JDK does.
	 * It takes them less strictly than those of a URI: a space may stand for
	 * itself, the name may be relative, and the host may be this machine. Windows
	 * keeps what follows a question mark, and takes another host for a network
	 * share.
	 *
	 * @param address the URL
	 * @return the file
	 * @throws IllegalArgumentException if it names none
	 */
	@Nonnull
	private static Path fileNamedByThePartsOf(@Nonnull URL address) {
		boolean onWindows = File.separatorChar == '\\';
		String host = address.getHost();
		boolean onThisMachine = host == null || host.isEmpty() || "~".equals(host)
				|| "localhost".equalsIgnoreCase(host);
		if (!onThisMachine && !onWindows) {
			throw new IllegalArgumentException(host);
		}
		String name = URLDecoder.decode((onWindows ? address.getFile() : address.getPath()).replace("+", "%2B"),
				StandardCharsets.UTF_8);
		if (onWindows) {
			name = (onThisMachine ? "" : "\\\\" + host) + name.replace('|', ':');
		}
		return new File(name).toPath();
	}

	/**
	 * The path a value names, by the rules of {@code variableToGivenPath}, which
	 * leaves an invalid path to the caller as an exception. A path inside an open
	 * archive names the archive.
	 */
	@Nullable
	private static Path givenPathOf(@Nullable Object variableValue) throws URISyntaxException {
		if (variableValue == null) {
			return null;
		} else if (variableValue instanceof Path) {
			requireTrustedRuntimeType(variableValue);
			@Nullable
			FileSystem archive = archiveHolding(variableValue);
			if (archive != null) {
				synchronized (HANDLES_CREATED_UNDER_CHECK) {
					return ARCHIVES_OPENED_UNDER_CHECK.get(archive);
				}
			}
			return (Path) variableValue;
		} else if (variableValue instanceof URI uri) {
			return "file".equalsIgnoreCase(uri.getScheme()) ? Path.of(uri) : null;
		} else if (variableValue instanceof URL url) {
			return "file".equalsIgnoreCase(url.getProtocol()) ? fileOpenedAt(url) : null;
		} else if (variableValue instanceof String) {
			if ("".equals(variableValue)) {
				throw new SecurityException(localize("security.instrumentation.invalid.path", variableValue));
			}
			return Path.of((String) variableValue);
		} else if (variableValue instanceof File) {
			requireTrustedRuntimeType(variableValue);
			return Path.of(((File) variableValue).toURI());
		} else if (variableValue instanceof FileChannel fileChannel) {
			requireTrustedRuntimeType(variableValue);
			return fileChannelPath(fileChannel);
		} else {
			return null;
		}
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
				Field pathField = currentType.getDeclaredField("path");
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
	 * Turns a value into a file for the check that protects the policy files, or
	 * {@code null} if it names none. An invalid path is refused, see
	 * {@link #variableToCheckedGivenPath}.
	 *
	 * @param variableValue the value
	 * @return the file, its path made absolute, or {@code null}
	 */
	@Nullable
	private static FileTarget variableToCheckedTarget(@Nullable Object variableValue) {
		@Nullable
		Path givenPath = variableToCheckedGivenPath(variableValue);
		return givenPath == null ? null
				: new FileTarget(givenPath.toAbsolutePath(), false, archiveHolding(variableValue));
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
		return path == null ? null : new FileTarget(path, false, archiveHolding(variableValue));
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
			// List is an interface; a student impl could run code in iterator(). Only
			// iterate trusted JDK collections (JDK-origin classes only).
			requireTrustedRuntimeType(observedVariable);
			for (Object element : (List<?>) observedVariable) {
				boolean violation = analyseViolation(element, allowedPaths, allowNonExistingPathsToBeConsidered);
				if (violation) {
					return true;
				}
			}
			return false;
		} else if (observedVariable instanceof FileTarget given) {
			return checkIfPathIsForbidden(given, allowedPaths);
		} else {
			FileTarget target = variableToTarget(observedVariable, allowNonExistingPathsToBeConsidered);
			return checkIfPathIsForbidden(target, allowedPaths);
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
			// List is an interface; a student impl could run code in iterator(). Only
			// iterate trusted JDK collections (JDK-origin classes only).
			requireTrustedRuntimeType(observedVariable);
			for (Object element : (List<?>) observedVariable) {
				String violationPath = extractViolationPath(element, allowedPaths, allowNonExistingPathsToBeConsidered);
				if (violationPath != null) {
					return violationPath;
				}
			}
			return null;
		} else {
			FileTarget target = observedVariable instanceof FileTarget given ? given
					: variableToTarget(observedVariable, allowNonExistingPathsToBeConsidered);
			if (target != null && checkIfPathIsForbidden(target, allowedPaths)) {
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
	 * as usual, and a call that changes no protected file passes where the policy
	 * allows its action for every path.
	 */
	private static void refuseDirectoryRelativePath(@Nonnull String action,
			@Nonnull List<Map.Entry<String, Boolean>> effectiveActions, @Nullable Object[] parameters,
			@Nullable Object instance, @Nonnull String fileSystemMethodToCheck, @Nonnull String fullMethodSignature,
			@Nullable String studentCalledMethod) {
		if (parameters == null || !implementsByName(instance, "java.nio.file.SecureDirectoryStream")
				|| isHarmlessForEveryPath(effectiveActions)) {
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
					localizeAction(action), shownPath(refusedPath),
					describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod), localize(reasonKey)));
		}
	}

	/**
	 * Tells whether the policy allows all the actions for every path and none of
	 * them could change a protected file, so it does not matter where they lead.
	 */
	private static boolean isHarmlessForEveryPath(@Nonnull List<Map.Entry<String, Boolean>> effectiveActions) {
		@Nullable
		final String[] protectedPaths = getValueFromSettings("pathsProtectedFromChange");
		if (firstChangingAction(effectiveActions) != null && protectedPaths != null && protectedPaths.length > 0) {
			return false;
		}
		return effectiveActions.stream().map(Map.Entry::getKey)
				.flatMap(action -> WRITE_ACTION.equals(action) ? java.util.stream.Stream.of("overwrite", "create")
						: java.util.stream.Stream.of(action))
				.allMatch(action -> allowsAllPaths(getValueFromSettings(settingKeyOf(action))));
	}

	/**
	 * Tells whether a call makes a folder that is already there, itself or through
	 * a link. Such a call changes nothing, whatever the folder holds.
	 *
	 * @param declaringTypeName the class
	 * @param methodName        the method
	 * @param parameters        the arguments
	 * @param instance          the receiver, or {@code null}
	 * @return true if the folder exists
	 */
	private static boolean makesAnExistingFolder(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nullable Object instance) {
		boolean onFile = "java.io.File".equals(declaringTypeName)
				&& ("mkdir".equals(methodName) || "mkdirs".equals(methodName));
		boolean onPath = isFilesOrProvider(declaringTypeName, instance)
				&& ("createDirectory".equals(methodName) || "createDirectories".equals(methodName));
		if (!onFile && !onPath) {
			return false;
		}
		@Nullable
		FileTarget folder = variableToCheckedTarget(onFile ? instance : parameterAt(parameters, 0));
		return folder != null && folder.path() != null && Files.isDirectory(folder.path());
	}

	/**
	 * Refuses a change to a policy file of the test run or the way to it, whatever
	 * the policy allows, so no test can choose the rules of a later one. For
	 * overwrite and delete, a folder above the file counts too. Reads and
	 * executions pass, and so do the Preferences store and new temporary files,
	 * whose arguments are not the paths they change, and making a folder that
	 * exists.
	 */
	private static void refuseChangeOfProtectedPath(@Nonnull String calledAction,
			@Nonnull List<Map.Entry<String, Boolean>> effectiveActions, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull String fullMethodSignature, @Nullable Object[] attributes,
			@Nullable Object[] parameters, @Nullable Object instance, @Nonnull String fileSystemMethodToCheck,
			@Nullable String studentCalledMethod) {
		@Nullable
		String action = firstChangingAction(effectiveActions);
		if (action == null || isPreferencesBackingStore(declaringTypeName)
				|| isTempFileCreation(declaringTypeName, methodName)) {
			return;
		}
		@Nullable
		final String[] protectedPaths = getValueFromSettings("pathsProtectedFromChange");
		if (protectedPaths == null || protectedPaths.length == 0
				|| makesAnExistingFolder(declaringTypeName, methodName, parameters, instance)) {
			return;
		}
		boolean foldersAboveCount = changesAFolderAbove(effectiveActions);
		boolean onEntries = actsOnEntries(calledAction, declaringTypeName, methodName, parameters, instance);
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
			touchedPath = parameters == null || parameters.length == 0 ? null
					: findProtectedPathOf(onEntries, parameters,
							parameterIgnoreValues(declaringTypeName + "." + methodName, methodName, parameters,
									instance),
							protectedPaths, foldersAboveCount);
		}
		if (touchedPath == null && changeTargets == null && instance != null) {
			touchedPath = findProtectedPathOf(onEntries, new Object[] { instance }, IgnoreValues.NONE, protectedPaths,
					foldersAboveCount);
		}
		if (touchedPath == null && changeTargets == null && attributes != null) {
			touchedPath = findProtectedPathOf(onEntries, attributes, FILE_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT
					.getOrDefault(declaringTypeName + "." + methodName, IgnoreValues.NONE), protectedPaths, false);
		}
		if (touchedPath == null) {
			touchedPath = findProtectedLinkTarget(declaringTypeName, methodName, parameters, instance, protectedPaths);
		}
		if (touchedPath != null) {
			throw AresSecurityViolation.create("protected", action, touchedPath,
					localize("security.advice.illegal.file.execution", fileSystemMethodToCheck, localizeAction(action),
							shownPath(touchedPath),
							describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
							localize("security.advice.denial.reason.policy.file.protected")));
		}
	}

	/**
	 * Returns the target of a symbolic link being created if it is a protected path
	 * or a folder above one, read from the link's folder as the system reads it. A
	 * later link swap could otherwise lead a call Ares has already checked there.
	 *
	 * @param declaringTypeName the class
	 * @param methodName        the method
	 * @param parameters        the arguments
	 * @param instance          the receiver, or {@code null}
	 * @param protectedPaths    the protected paths
	 * @return the target as the refusal shows it, or {@code null}
	 */
	@Nullable
	private static String findProtectedLinkTarget(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nullable Object instance, @Nonnull String[] protectedPaths) {
		if (!"createSymbolicLink".equals(methodName) || !isFilesOrProvider(declaringTypeName, instance)
				|| !(parameterAt(parameters, 1) instanceof Path target)) {
			return null;
		}
		return findProtectedPathIn(linkTargetAsTheSystemReadsIt(parameterAt(parameters, 0), target), protectedPaths,
				true);
	}

	/**
	 * Which arguments of the JDK's own attribute calls are paths: only the file of
	 * {@code setAttribute}, and none for a user-defined attribute view. A
	 * look-alike of other code keeps the usual rule.
	 *
	 * @param methodKey  the declaring type and name
	 * @param methodName the name
	 * @param parameters the arguments
	 * @param instance   the receiver, or {@code null}
	 * @return the rule, or {@code null} for any other call
	 */
	@Nullable
	private static IgnoreValues jdkAttributeIgnoreValues(@Nonnull String methodKey, @Nonnull String methodName,
			@Nonnull Object[] parameters, @Nullable Object instance) {
		if (isJdkAttributeSetting(methodKey, methodName, parameters, instance)) {
			return IgnoreValues.allExcept(0);
		}
		if ("write".equals(methodName) && instance instanceof java.nio.file.attribute.UserDefinedFileAttributeView
				&& instance.getClass().getClassLoader() == null && parameters.length > 1
				&& parameters[0] instanceof String) {
			return IgnoreValues.ALL;
		}
		return null;
	}

	/**
	 * Whether the call is {@code setAttribute(Path, String, Object, LinkOption...)}
	 * of {@code Files} or of a file system provider of the JDK.
	 */
	private static boolean isJdkAttributeSetting(@Nonnull String methodKey, @Nonnull String methodName,
			@Nonnull Object[] parameters, @Nullable Object instance) {
		boolean jdkOwner = "java.nio.file.Files.setAttribute".equals(methodKey)
				|| instance instanceof java.nio.file.spi.FileSystemProvider
						&& instance.getClass().getClassLoader() == null;
		return "setAttribute".equals(methodName) && jdkOwner && parameters.length == 4 && parameters[0] instanceof Path
				&& parameters[1] instanceof String && parameters[3] instanceof LinkOption[];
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
		boolean fileChannel = "java.nio.channels.FileChannel".equals(declaringTypeName)
				|| instance instanceof FileChannel;
		if (fileChannel && "transferFrom".equals(methodName)) {
			return instance == null ? new Object[0] : new Object[] { instance };
		}
		if (fileChannel && "transferTo".equals(methodName)) {
			return isolateParameter(parameters, 2);
		}
		boolean properties = "java.util.Properties".equals(declaringTypeName)
				|| instance instanceof java.util.Properties;
		if (properties && ("store".equals(methodName) || "storeToXML".equals(methodName))) {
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
			if (namesProtectedPath(new FileTarget(file), protectedPaths, false)) {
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
					throw new SecurityException(
							localize("security.advice.file.system.unknown.action", "stream target"));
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
	 * nothing further. Besides JDK classes, Ares follows only its own streams for
	 * the console output; any other class is refused, as Ares cannot follow it.
	 */
	private static void collectDestination(@Nonnull Object current, @Nonnull List<Path> files,
			@Nonnull Deque<Object> pending) {
		if (isPartOfAZipFileSystem(current.getClass())) {
			return;
		}
		if (!isFollowableJdkClass(current.getClass()) && !isAresOutputStream(current.getClass())) {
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
	 * Whether the class belongs to the JDK's ZIP file system. Its streams write
	 * into their archive only, so they lead to no other file.
	 */
	private static boolean isPartOfAZipFileSystem(@Nonnull Class<?> type) {
		return type.getClassLoader() == ClassLoader.getPlatformClassLoader()
				&& type.getName().startsWith("jdk.nio.zipfs.");
	}

	/**
	 * Whether the class is one of the streams Ares puts between the standard output
	 * and the console, as trusted Ares code handed them over, compared by identity
	 * so a class of the same name from another loader does not count. Its fields,
	 * the stream it writes on to included, are followed like those of a JDK class,
	 * except a console Ares found before it first guarded a test.
	 */
	private static boolean isAresOutputStream(@Nonnull Class<?> type) {
		@Nullable
		Class<?>[] streamClasses = getValueFromSettings("aresOutputStreamClasses");
		if (streamClasses == null) {
			return false;
		}
		for (@Nullable
		Class<?> streamClass : streamClasses) {
			if (streamClass == type) {
				return true;
			}
		}
		return false;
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
			Field pathField = owner.getDeclaredField("path");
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
		Field descriptorField = owner.getDeclaredField("fd");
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
		Field number = FileDescriptor.class.getDeclaredField("fd");
		number.setAccessible(true);
		@Nonnull
		Field handle = FileDescriptor.class.getDeclaredField("handle");
		handle.setAccessible(true);
		int givenNumber = number.getInt(given);
		long givenHandle = handle.getLong(given);
		return givenNumber != -1 && givenNumber == number.getInt(standard)
				|| givenHandle != -1 && givenHandle == handle.getLong(standard);
	}

	/**
	 * Queues the streams, writers and channels held in the fields that JDK classes
	 * or Ares's own output streams declare for the object, a writer's lock
	 * included. Fields of other classes are not read, as reading them could load
	 * further classes. The console an Ares stream writes to is left out when it is
	 * one Ares found before it first guarded a test.
	 */
	private static void queueWrappedDestinations(@Nonnull Object current, @Nonnull Deque<Object> pending) {
		for (@Nullable
		Class<?> type = current.getClass(); type != null; type = type.getSuperclass()) {
			if (type.getClassLoader() == null || isAresOutputStream(type)) {
				for (@Nonnull
				Field field : declaredFieldsInNameOrder(type)) {
					@Nullable
					Object value = leadsToDestination(field) ? readDestinationField(field, current) : null;
					if ((value instanceof OutputStream || value instanceof Writer || value instanceof Channel)
							&& !isConsoleFoundFirstBehindAnAresStream(type, value)) {
						pending.add(value);
					}
				}
			}
		}
	}

	/**
	 * Whether the value sits in a field of one of Ares's own output streams and is
	 * the very standard output or error Ares found before it first guarded a test.
	 * That is the console of the build tool, so it is not followed. Any other
	 * stream they write to is followed as usual.
	 */
	private static boolean isConsoleFoundFirstBehindAnAresStream(@Nonnull Class<?> owner, @Nonnull Object value) {
		@Nullable
		Object[] consoles = getValueFromSettings("consoleStreamsFoundFirst");
		if (consoles == null || !isAresOutputStream(owner)) {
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
	private static boolean leadsToDestination(@Nonnull Field field) {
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
				|| Channel.class.isAssignableFrom(type)
				|| "java.io.Writer".equals(owner) && "lock".equals(field.getName());
	}

	/**
	 * Reads a field a JDK class declares. A field Ares cannot read refuses the
	 * call, as what it holds could be a protected file.
	 */
	@Nullable
	private static Object readDestinationField(@Nonnull Field field, @Nonnull Object holder) {
		try {
			field.setAccessible(true);
			return field.get(holder);
		} catch (InaccessibleObjectException | IllegalAccessException | SecurityException
				| IllegalArgumentException unreadable) {
			throw new SecurityException(
					localize("security.advice.file.system.unfollowable.destination", holder.getClass().getName()),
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
	 * Builds a log file name from a pattern the way the JDK's handler does, part by
	 * part, but leaves markers for the numbers, including those the JDK adds after
	 * a dot where the pattern places none.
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
	 * Adds one part of a log file pattern to the word: {@code %g} and {@code %u} as
	 * markers, {@code %%} as a percent sign. Returns the folder the last {@code %t}
	 * or {@code %h} starts the name again at, or {@code null}.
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
	 * protected file or folder one of its file names can be, or an entry of such a
	 * name that is a link to one. A folder that cannot be told is refused.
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
	 * none when it is no folder. A folder Ares cannot list is refused, as an entry
	 * in it could be a link.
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
			if (namesProtectedPath(new FileTarget(entry), protectedPaths, true)) {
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
		return fitsLogName(template, name, count)
				|| stem > 0 && name.regionMatches(true, stem, LOG_LOCK_SUFFIX, 0, LOG_LOCK_SUFFIX.length())
						&& fitsLogName(template, name.substring(0, stem), 1);
	}

	/**
	 * Whether a name fits the template. It walks the template one character at a
	 * time, keeping every place in the name it can stand at, so its work grows with
	 * the two lengths, never with the ways to split a run of digits.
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
	 * Marks in {@code next} each place in the name one template character leads to
	 * from {@code at}, and says whether it marked one. Letters match regardless of
	 * case, as a file system may treat them, and a marker takes a number.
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
	 * The files a log handler can create, or those it can overwrite: each file it
	 * keeps and its lock file with the unique number zero, every existing entry of
	 * a fitting name, and for new files the folder of the names a higher unique
	 * number gives, as the JDK counts it up while another handler holds the lock. A
	 * handler that writes to its files again needs both rules for all of them. Any
	 * other call keeps its arguments. Too many files are refused.
	 */
	@Nullable
	private static Object[] logFilesToCheck(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters) {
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
		List<Object> files = new ArrayList<>();
		boolean reuses = reusesItsLogFiles(parameters);
		boolean creates = "create".equals(action);
		@Nonnull
		List<Path> named = entriesNamedLikeLogFiles(template.toAbsolutePath(), count);
		named.add(Path.of(logFileName(text, 0) + LOG_LOCK_SUFFIX));
		for (int generation = 0; generation < count; generation++) {
			named.add(Path.of(logFileName(text, generation)));
			if (creates || reuses) {
				files.add(uniqueNumberFolder(text, generation));
			}
		}
		named.stream().filter(file -> reuses || creates != Files.exists(file)).forEach(files::add);
		return files.toArray();
	}

	/**
	 * Whether a log handler may write to a file again that it made itself: it keeps
	 * several files and renames them, or starts over at a size limit.
	 */
	private static boolean reusesItsLogFiles(@Nullable Object[] parameters) {
		return logFileCount(parameters) > 1 || parameters != null && parameters.length >= 3
				&& parameters[1] instanceof Number limit && limit.longValue() > 0;
	}

	/**
	 * The entries already standing where a log handler could write: a file, lock
	 * file or link under any number it can take, and a folder whose name holds a
	 * number. Writing through a link changes the file it leads to, which a rule for
	 * the folder holding the link does not cover.
	 *
	 * @param template the log file name with markers for the numbers, absolute
	 * @param count    how many files the handler keeps
	 * @return the entries and the folders to check
	 */
	@Nonnull
	private static List<Path> entriesNamedLikeLogFiles(@Nonnull Path template, int count) {
		@Nonnull
		List<Path> entries = new ArrayList<>();
		@Nullable
		Path name = template.getFileName();
		@Nullable
		Path parent = template.getParent();
		if (name == null || parent == null) {
			return entries;
		}
		for (@Nonnull
		Path folder : logFolders(template, count)) {
			if (holdsLogNumber(parent.toString())) {
				entries.add(folder);
			}
			entries.addAll(entriesNamedLike(folder, name.toString(), count));
		}
		return entries;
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
	 * delete, or {@code null} if the call only reads or executes. Opening for
	 * writing counts as overwrite.
	 */
	@Nullable
	private static String firstChangingAction(@Nonnull List<Map.Entry<String, Boolean>> effectiveActions) {
		for (Map.Entry<String, Boolean> effectiveAction : effectiveActions) {
			String action = WRITE_ACTION.equals(effectiveAction.getKey()) ? "overwrite" : effectiveAction.getKey();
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
			String action = WRITE_ACTION.equals(effectiveAction.getKey()) ? "overwrite" : effectiveAction.getKey();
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
				|| instance instanceof java.nio.file.spi.FileSystemProvider
						&& instance.getClass().getClassLoader() == null;
	}

	/**
	 * Returns the first value, skipping the ignored ones, that names a protected
	 * path, taking the values as entries where the action works on entries, see
	 * {@link #actsOnEntries}.
	 *
	 * @param onEntries         whether the values are taken as entries
	 * @param values            the values
	 * @param ignore            the values to skip
	 * @param protectedPaths    the protected paths
	 * @param foldersAboveCount whether a folder above a protected path counts
	 * @return the value as the refusal shows it, or {@code null}
	 */
	@Nullable
	private static String findProtectedPathOf(boolean onEntries, @Nonnull Object[] values, @Nonnull IgnoreValues ignore,
			@Nonnull String[] protectedPaths, boolean foldersAboveCount) {
		if (!onEntries) {
			return findProtectedPath(values, ignore, protectedPaths, foldersAboveCount);
		}
		@Nullable
		Object[] entries = asEntries(filterVariables(values, ignore));
		return findProtectedPath(entries == null ? new Object[0] : entries, IgnoreValues.NONE, protectedPaths,
				foldersAboveCount);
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
	 * Looks for a protected path in one value, entering arrays and trusted lists
	 * the same way the allow-list check does.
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
		FileTarget target = observedVariable instanceof FileTarget given ? given
				: variableToCheckedTarget(observedVariable);
		if (target == null || !namesProtectedPath(target, protectedPaths, foldersAboveCount)) {
			return null;
		}
		return target.toDisplayString();
	}

	/**
	 * Tells whether a value names a protected path or, when folders above count, a
	 * folder above one. A symbolic link taken as an entry is compared at its own
	 * place, anything else at its real place, with its links resolved as the
	 * allow-list check resolves them. A place that cannot be found counts as one,
	 * so it is refused, but a link leading nowhere may be removed itself.
	 *
	 * @param target            the value
	 * @param protectedPaths    the protected paths
	 * @param foldersAboveCount whether a folder above a protected path counts
	 * @return true if it names one
	 */
	private static boolean namesProtectedPath(@Nonnull FileTarget target, @Nonnull String[] protectedPaths,
			boolean foldersAboveCount) {
		@Nullable
		Path path = target.path();
		if (path == null) {
			return false;
		}
		requireTrustedRuntimeType(path);
		boolean linkItself = target.entry() && Files.isSymbolicLink(path);
		@Nullable
		Path candidate = linkItself ? entryPlace(path.toAbsolutePath()) : realPathForComparison(path);
		if (candidate == null) {
			return true;
		}
		boolean leadsToAFile = !linkItself || realPathOrNull(path) != null;
		for (@Nonnull
		String protectedPath : protectedPaths) {
			@Nonnull
			Path protectedRealPath = Path.of(protectedPath);
			if (protectedRealPath.equals(candidate) || foldersAboveCount && protectedRealPath.startsWith(candidate)
					|| (leadsToAFile ? isSameExistingFile(candidate, protectedRealPath)
							: isSameEntry(candidate, protectedRealPath))
					|| isMissingPathInOtherLetters(candidate, protectedRealPath, foldersAboveCount)) {
				return true;
			}
		}
		return foldersAboveCount && isFolderAbove(candidate, protectedPaths);
	}

	/**
	 * Tells whether a link leading nowhere has the protected name, in any letters,
	 * in the same folder, which can be mounted under a second name.
	 */
	private static boolean isSameEntry(@Nonnull Path link, @Nonnull Path protectedRealPath) {
		@Nullable
		Path folder = link.getParent();
		@Nullable
		Path protectedFolder = protectedRealPath.getParent();
		return folder != null && protectedFolder != null
				&& sameLetters(folder.relativize(link), protectedFolder.relativize(protectedRealPath))
				&& isSameExistingFile(folder, protectedFolder);
	}

	/**
	 * Tells whether a path is a folder above a protected file under another name,
	 * as a file system can be mounted under a second one, by comparing it once with
	 * each folder above the files.
	 */
	private static boolean isFolderAbove(@Nonnull Path candidate, @Nonnull String[] protectedPaths) {
		if (!Files.isDirectory(candidate, LinkOption.NOFOLLOW_LINKS)) {
			return false;
		}
		@Nonnull
		Set<Path> compared = new HashSet<>();
		for (@Nonnull
		String protectedPath : protectedPaths) {
			@Nullable
			Path folder = Path.of(protectedPath).getParent();
			while (folder != null && compared.add(folder)) {
				if (isSameExistingFile(candidate, folder)) {
					return true;
				}
				folder = folder.getParent();
			}
		}
		return false;
	}

	/**
	 * Tells whether an existing path is the protected file under another name, as a
	 * hard link is, which no resolving of links reveals. A missing file is no other
	 * file's name; any other failure to compare counts as the protected file.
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
	 * Tells whether a missing path is the protected file, or counts as a folder
	 * above it, written with other upper and lower case letters or another Unicode
	 * form. Many file systems take both for one name, and no file is there yet to
	 * compare. Ares does not ask which kind it is, so such a name is refused
	 * everywhere. The folder holding it is compared as a file, as it can be mounted
	 * under a second name.
	 *
	 * @param candidate         the resolved path
	 * @param protectedPath     the protected path
	 * @param foldersAboveCount whether a folder above the protected path counts
	 * @return true if only the letters differ, or if that cannot be told
	 */
	private static boolean isMissingPathInOtherLetters(@Nonnull Path candidate, @Nonnull Path protectedPath,
			boolean foldersAboveCount) {
		@Nullable
		Path existing = protectedPath;
		while (existing != null && Files.notExists(existing, LinkOption.NOFOLLOW_LINKS)) {
			existing = existing.getParent();
		}
		if (existing == null || existing.equals(protectedPath) || Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
			return false;
		}
		if (realPathOrNull(existing) == null) {
			return true;
		}
		int depth = candidate.getNameCount();
		int existingDepth = existing.getNameCount();
		int missingNames = protectedPath.getNameCount() - existingDepth;
		@Nonnull
		Path folder = candidate;
		for (int names = 1; names <= missingNames && names <= depth; names++) {
			folder = folder.getParent();
			if ((foldersAboveCount || names == missingNames)
					&& sameLetters(candidate.subpath(depth - names, depth),
							protectedPath.subpath(existingDepth, existingDepth + names))
					&& isSameExistingFile(folder, existing)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Tells whether two relative paths are the same but for the case of their
	 * letters and their Unicode form.
	 *
	 * @param first  a path
	 * @param second another path
	 * @return true if they are
	 */
	private static boolean sameLetters(@Nonnull Path first, @Nonnull Path second) {
		return Normalizer.normalize(first.toString(), Normalizer.Form.NFD)
				.equalsIgnoreCase(Normalizer.normalize(second.toString(), Normalizer.Form.NFD));
	}

	/**
	 * Resolves a path as given to where the file system takes it: its deepest part
	 * that exists and resolves, with every link followed, then the rest. Removing
	 * {@code ..} first would be wrong, as {@code link/..} is the folder above the
	 * link's target. A link to nothing is followed, since writing through it
	 * creates its target, but nothing below such a link can be told.
	 *
	 * @param path the path
	 * @return the real location, or {@code null} if it cannot be told, so the
	 *         caller must refuse the path
	 */
	@Nullable
	private static Path realPathForComparison(@Nonnull Path path) {
		@Nonnull
		Path absolute = path.toAbsolutePath();
		for (@Nullable
		Path existing = absolute; existing != null; existing = existing.getParent()) {
			if (Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
				@Nullable
				Path realExisting = realPathOrNull(existing);
				boolean whole = existing.getNameCount() == absolute.getNameCount();
				if (realExisting == null) {
					return whole ? resolveWithoutParentSteps(absolute) : null;
				}
				return whole ? realExisting
						: realExisting.resolve(absolute.subpath(existing.getNameCount(), absolute.getNameCount()))
								.normalize();
			}
		}
		return absolute.normalize();
	}
	// </editor-fold>

	// <editor-fold desc="Check methods">
	/**
	 * The methods that always open their file for writing. Given no options they
	 * create a missing file or empty an existing one; given options, the JDK adds
	 * {@code WRITE} to them.
	 */
	@Nonnull
	private static final Set<String> WRITE_OPENING_METHODS = Set.of("java.nio.file.Files.write",
			"javax.imageio.ImageIO.write", "java.nio.file.Files.writeString", "java.nio.file.Files.newOutputStream",
			"java.nio.file.Files.newBufferedWriter", "java.nio.file.spi.FileSystemProvider.newOutputStream");

	/**
	 * The methods that open a file for reading, writing or both, decided by the
	 * options alone. Without {@code WRITE} or {@code APPEND} the JDK opens the file
	 * for reading, so an option such as {@code DELETE_ON_CLOSE} never replaces the
	 * read check.
	 */
	@Nonnull
	private static final Set<String> CHANNEL_OPENING_METHODS = Set.of("java.nio.file.Files.newByteChannel",
			"java.nio.file.Files.newInputStream", "java.nio.channels.FileChannel.open",
			"java.nio.channels.AsynchronousFileChannel.open", "java.nio.file.spi.FileSystemProvider.newInputStream",
			"java.nio.file.spi.FileSystemProvider.newByteChannel",
			"java.nio.file.spi.FileSystemProvider.newFileChannel",
			"java.nio.file.spi.FileSystemProvider.newAsynchronousFileChannel",
			"java.nio.file.SecureDirectoryStream.newByteChannel");

	/**
	 * The class every file system provider extends. Its methods open, copy and move
	 * files directly, without going through {@code Files}.
	 */
	@Nonnull
	private static final String FILE_SYSTEM_PROVIDER = "java.nio.file.spi.FileSystemProvider";

	/**
	 * Tells whether a call is made on a file system provider. The instrumented
	 * method belongs to the provider class that runs it, so the receiver decides.
	 *
	 * @param declaringTypeName the called method's class
	 * @param instance          the receiver, or {@code null} for a static call
	 * @return whether the call is a provider method
	 */
	private static boolean isFileSystemProviderCall(@Nonnull String declaringTypeName, @Nullable Object instance) {
		return FILE_SYSTEM_PROVIDER.equals(declaringTypeName)
				|| instance instanceof java.nio.file.spi.FileSystemProvider;
	}

	/**
	 * Returns the called method as class and name, naming a provider method after
	 * {@code FileSystemProvider} whichever provider class runs it, so the opening
	 * rules above apply to every provider.
	 *
	 * @param declaringTypeName the called method's class
	 * @param methodName        the called method
	 * @param instance          the receiver, or {@code null} for a static call
	 * @return the key the opening rules are looked up by
	 */
	@Nonnull
	private static String openingMethodKey(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object instance) {
		if (isFileSystemProviderCall(declaringTypeName, instance)) {
			return FILE_SYSTEM_PROVIDER + "." + methodName;
		}
		if (instance instanceof java.nio.file.SecureDirectoryStream) {
			return SECURE_DIRECTORY_STREAM + "." + methodName;
		}
		return declaringTypeName + "." + methodName;
	}

	/**
	 * The interface of a directory stream whose methods open, move and delete files
	 * by a path relative to its directory.
	 */
	@Nonnull
	private static final String SECURE_DIRECTORY_STREAM = "java.nio.file.SecureDirectoryStream";

	/**
	 * The methods that open the file they are given for reading and writing, as
	 * {@code RandomAccessFile} in mode {@code "rw"} does.
	 */
	@Nonnull
	private static final Set<String> READ_WRITE_OPENING_METHODS = Set
			.of("javax.imageio.ImageIO.createImageOutputStream", "javax.imageio.stream.FileImageOutputStream.<init>");

	/**
	 * Returns the actions of opening a file for reading and writing: the write
	 * action, and a read when the file exists already, or when its name is
	 * unreadable, since a new file holds nothing to read.
	 *
	 * @param file the file being opened
	 * @return each action with whether a missing path is checked
	 */
	@Nonnull
	private static List<Map.Entry<String, Boolean>> readWriteOpeningActions(@Nullable Object file) {
		if (unreadableName(file, true) != null
				|| "overwrite".equals(resolveWriteAction(new Object[] { file }, IgnoreValues.NONE))) {
			return List.of(Map.entry(WRITE_ACTION, true), Map.entry("read", false));
		}
		return List.of(Map.entry(WRITE_ACTION, true));
	}

	/**
	 * The JDK methods that open the file they are given for reading somewhere
	 * inside the JDK, or on another thread later. Only the file among their
	 * arguments is a path, and no field of the receiver is.
	 */
	@Nonnull
	private static final Set<String> NAMED_FILE_READERS = Set.of(
			"com.sun.net.httpserver.SimpleFileServer.createFileHandler",
			"com.sun.net.httpserver.SimpleFileServer.createFileServer", "java.awt.color.ICC_Profile.getInstance",
			"java.lang.classfile.ClassFile.parse", "java.lang.classfile.ClassFile.verify",
			"java.net.http.HttpRequest.BodyPublishers.ofFile", "java.security.KeyStore.Builder.newInstance",
			"java.security.KeyStore.getInstance", "javax.sound.SoundClip.createSoundClip",
			"javax.sound.midi.MidiSystem.getMidiFileFormat", "javax.sound.midi.MidiSystem.getSequence",
			"javax.sound.sampled.AudioSystem.getAudioFileFormat", "javax.swing.ImageIcon.<init>",
			"javax.xml.catalog.CatalogManager.catalog", "javax.xml.catalog.CatalogManager.catalogResolver",
			"javax.xml.transform.stream.StreamSource.<init>", "javax.xml.transform.stream.StreamSource.setSystemId",
			"javax.xml.validation.SchemaFactory.newSchema", "jdk.jfr.Configuration.create",
			"jdk.jfr.consumer.EventStream.openFile", "jdk.jfr.consumer.EventStream.openRepository",
			"jdk.jfr.consumer.RecordingFile.<init>", "jdk.jfr.consumer.RecordingFile.readAllEvents");

	/**
	 * The JDK methods that write the file they are given, creating it if it is
	 * missing. Only the file among their arguments is a path, and no field of the
	 * receiver is. A transformation is given none: its source and result name the
	 * files, and its settings are no paths.
	 */
	@Nonnull
	private static final Set<String> NAMED_FILE_WRITERS = Set.of("com.sun.management.HotSpotDiagnosticMXBean.dumpHeap",
			"com.sun.management.HotSpotDiagnosticMXBean.dumpThreads", "java.awt.color.ICC_Profile.write",
			"java.lang.classfile.ClassFile.buildModuleTo", "java.lang.classfile.ClassFile.buildTo",
			"java.net.http.HttpResponse.BodyHandlers.ofFile", "java.net.http.HttpResponse.BodySubscribers.ofFile",
			"javax.sound.midi.MidiSystem.write", "javax.sound.sampled.AudioSystem.write",
			"javax.xml.transform.Transformer.transform", "javax.xml.transform.stream.StreamResult.<init>",
			"javax.xml.transform.stream.StreamResult.setSystemId", "jdk.jfr.Recording.dump",
			"jdk.jfr.Recording.setDestination", "jdk.jfr.consumer.RecordingFile.write",
			"jdk.jfr.consumer.RecordingStream.dump", "jdk.management.jfr.RemoteRecordingStream.dump");

	/**
	 * The JDK methods that are given a folder and write files of names the code
	 * does not choose into it, so the folder itself is checked.
	 */
	@Nonnull
	private static final Set<String> NAMED_FOLDER_WRITERS = Set.of(
			"java.net.http.HttpResponse.BodyHandlers.ofFileDownload",
			"jdk.management.jfr.RemoteRecordingStream.<init>");

	/**
	 * Tells whether a call is one of these methods, named by the class at the call
	 * or by a class or interface of the receiver.
	 *
	 * @param methods    the methods to look among
	 * @param methodKey  the called method as declaring type and name
	 * @param methodName the called method's name
	 * @param instance   the receiver, or {@code null}
	 * @return whether the call is among them
	 */
	private static boolean isAmong(@Nonnull Set<String> methods, @Nonnull String methodKey, @Nonnull String methodName,
			@Nullable Object instance) {
		if (methods.contains(methodKey.replace('$', '.'))) {
			return true;
		}
		String suffix = "." + methodName;
		if (instance == null || methods.stream().noneMatch(method -> method.endsWith(suffix))) {
			return false;
		}
		for (Class<?> type = instance.getClass(); type != null; type = type.getSuperclass()) {
			if (methods.contains(type.getName().replace('$', '.') + suffix)) {
				return true;
			}
			for (Class<?> implemented : type.getInterfaces()) {
				if (methods.contains(implemented.getName().replace('$', '.') + suffix)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Tells whether a call hands the JDK a file or folder that the JDK opens by
	 * itself.
	 *
	 * @param methodKey  the called method as declaring type and name
	 * @param methodName the called method's name
	 * @param instance   the receiver, or {@code null}
	 * @return whether only the named file of the call is a path
	 */
	private static boolean namesAFileForTheJdk(@Nonnull String methodKey, @Nonnull String methodName,
			@Nullable Object instance) {
		return isAmong(NAMED_FILE_READERS, methodKey, methodName, instance)
				|| isAmong(NAMED_FILE_WRITERS, methodKey, methodName, instance)
				|| isAmong(NAMED_FOLDER_WRITERS, methodKey, methodName, instance);
	}

	/**
	 * Selects the file among the arguments of such a call: the first {@code File}
	 * or {@code Path} or list of addresses, otherwise a file name or address in
	 * first place. A type, a description or an open stream is no path.
	 *
	 * @param parameters the call arguments
	 * @return the rule that keeps only the file
	 */
	@Nonnull
	private static IgnoreValues onlyTheNamedFile(@Nullable Object[] parameters) {
		if (parameters == null || parameters.length == 0) {
			return IgnoreValues.ALL;
		}
		for (int i = 0; i < parameters.length; i++) {
			if (parameters[i] instanceof File || parameters[i] instanceof Path || parameters[i] instanceof URI[]) {
				return IgnoreValues.allExcept(i);
			}
		}
		return parameters[0] instanceof String || parameters[0] instanceof URL ? IgnoreValues.allExcept(0)
				: IgnoreValues.ALL;
	}

	/**
	 * Returns the actions of writing files into a folder: a create, an overwrite,
	 * or both, as the options say. Without options both are checked.
	 *
	 * @param options the options the files are opened with
	 * @return the actions to check on the folder
	 */
	@Nonnull
	private static List<Map.Entry<String, Boolean>> folderWritingActions(@Nonnull Set<StandardOpenOption> options) {
		if (options.contains(StandardOpenOption.CREATE_NEW)) {
			return List.of(Map.entry("create", true));
		}
		if (options.isEmpty() || options.contains(StandardOpenOption.CREATE)) {
			return List.of(Map.entry("create", true), Map.entry("overwrite", false));
		}
		return List.of(Map.entry("overwrite", false));
	}

	/**
	 * The process redirects that send a process's output to a file, creating it if
	 * it is missing. They are checked like any other opening for writing; the JDK
	 * opens the file only when the process starts, natively on Windows.
	 */
	@Nonnull
	private static final Set<String> REDIRECT_TARGET_METHODS = Set.of("java.lang.ProcessBuilder.redirectOutput",
			"java.lang.ProcessBuilder.redirectError", "java.lang.ProcessBuilder$Redirect.to",
			"java.lang.ProcessBuilder$Redirect.appendTo", "java.lang.ProcessBuilder.Redirect.to",
			"java.lang.ProcessBuilder.Redirect.appendTo");

	/**
	 * The classes whose constructors open a named file for writing, creating it if
	 * it is missing. A constructor that is given a stream instead names no file, so
	 * nothing is checked for it.
	 */
	@Nonnull
	private static final Set<String> WRITE_OPENING_CONSTRUCTORS = Set.of("java.io.FileOutputStream",
			"java.io.FileWriter", "java.io.PrintWriter", "java.io.PrintStream", "java.util.Formatter");

	/**
	 * The action that stands for opening a file for writing. It is checked as
	 * {@code overwrite} when the file exists and as {@code create} when it does
	 * not, so the policy decides by what the call really does to the file.
	 */
	@Nonnull
	private static final String WRITE_ACTION = "write";

	/**
	 * Returns the actions a {@code RandomAccessFile} constructor stands for: a read
	 * for mode {@code "r"}, and for the {@code "rw"} modes an opening for writing
	 * plus a read when the file exists, see {@link #readWriteOpeningActions}.
	 *
	 * @param parameters the constructor arguments, the mode second
	 * @return each action with whether a missing path is checked, or {@code null}
	 *         without a known mode
	 */
	@Nullable
	private static List<Map.Entry<String, Boolean>> getRandomAccessFileModeActions(@Nullable Object[] parameters) {
		if (parameters == null || parameters.length < 2 || !(parameters[1] instanceof String mode)) {
			return null;
		}
		if ("r".equals(mode)) {
			return List.of(Map.entry("read", false));
		}
		return "rw".equals(mode) || "rws".equals(mode) || "rwd".equals(mode) ? readWriteOpeningActions(parameters[0])
				: null;
	}

	/**
	 * Returns the options a call really opens its file with, as the JDK sets them.
	 * The write methods add {@code WRITE}, or use create, truncate and write when
	 * given none; a channel opened without a write option is opened for reading.
	 *
	 * @param methodKey the called method as declaring type and name
	 * @param options   the options found among the arguments
	 * @return the options the file is opened with
	 */
	@Nonnull
	private static Set<StandardOpenOption> effectiveOpenOptions(@Nonnull String methodKey,
			@Nonnull Set<StandardOpenOption> options) {
		EnumSet<StandardOpenOption> effective = options.isEmpty() ? EnumSet.noneOf(StandardOpenOption.class)
				: EnumSet.copyOf(options);
		if (WRITE_OPENING_METHODS.contains(methodKey)) {
			if (effective.isEmpty()) {
				effective.add(StandardOpenOption.CREATE);
				effective.add(StandardOpenOption.TRUNCATE_EXISTING);
			}
			effective.add(StandardOpenOption.WRITE);
		} else if (!effective.contains(StandardOpenOption.WRITE) && !effective.contains(StandardOpenOption.APPEND)) {
			effective.add(StandardOpenOption.READ);
		}
		return effective;
	}

	/**
	 * Turns the options a file is opened with into the actions to check. Writing
	 * with {@code CREATE_NEW} is a create, with {@code CREATE} an opening for
	 * writing decided by whether the file exists, and without either an overwrite.
	 *
	 * @param options the options the file is opened with
	 * @return the actions to check, each with whether a missing path is checked
	 */
	@Nonnull
	private static List<Map.Entry<String, Boolean>> openOptionActions(@Nonnull Set<StandardOpenOption> options) {
		List<Map.Entry<String, Boolean>> actions = new ArrayList<>();
		if (options.contains(StandardOpenOption.DELETE_ON_CLOSE)) {
			actions.add(Map.entry("delete", false));
		}
		if (options.contains(StandardOpenOption.READ)) {
			actions.add(Map.entry("read", false));
		}
		if (options.contains(StandardOpenOption.WRITE) || options.contains(StandardOpenOption.APPEND)) {
			if (options.contains(StandardOpenOption.CREATE_NEW)) {
				actions.add(Map.entry("create", true));
			} else if (options.contains(StandardOpenOption.CREATE)) {
				actions.add(Map.entry(WRITE_ACTION, true));
			} else {
				actions.add(Map.entry("overwrite", false));
			}
		}
		return actions;
	}

	/**
	 * Decides how an opening for writing is checked: as an overwrite when the first
	 * checked argument that names a path names an existing file, otherwise as a
	 * create. A call without arguments, such as {@code new Formatter()}, names no
	 * path.
	 *
	 * @param parameters      the call arguments
	 * @param ignoreVariables which arguments are not paths
	 * @return {@code overwrite} or {@code create}
	 */
	@Nonnull
	private static String resolveWriteAction(@Nullable Object[] parameters, @Nonnull IgnoreValues ignoreVariables) {
		if (parameters == null || parameters.length == 0) {
			return "create";
		}
		for (Object parameter : filterVariables(parameters, ignoreVariables)) {
			FileTarget target = variableToTarget(parameter, true);
			if (target != null) {
				return Files.exists(target.path()) ? "overwrite" : "create";
			}
		}
		return "create";
	}

	/**
	 * Tells whether a call writes through a file the code already opened: a file
	 * channel, a {@code RandomAccessFile} or a log handler. Such a write is allowed
	 * where the policy lets the file be overwritten, or where a checked opening of
	 * the code created the file under a create rule.
	 *
	 * @param action   the action being checked
	 * @param instance the receiver of the call
	 * @return whether the call writes through an open file
	 */
	private static boolean isWriteThroughOpenFile(@Nonnull String action, @Nullable Object instance) {
		return "overwrite".equals(action)
				&& (instance instanceof FileChannel || instance instanceof java.nio.channels.AsynchronousFileChannel
						|| instance instanceof java.io.RandomAccessFile || isLogHandlerOfTheJdk(instance));
	}

	/**
	 * Tells whether an object is the JDK's own log handler for files.
	 *
	 * @param object the object, or {@code null}
	 * @return whether it is one
	 */
	private static boolean isLogHandlerOfTheJdk(@Nullable Object object) {
		return isJdkObject(object) && "java.util.logging.FileHandler".equals(object.getClass().getName());
	}

	/**
	 * The new file whose opening Ares allowed on this thread, by its real absolute
	 * path, until that opening returns or fails.
	 */
	@Nonnull
	private static final ThreadLocal<String> ALLOWED_CREATION = new ThreadLocal<>();

	/**
	 * Set while a log handler the code makes itself is being opened, once Ares
	 * allowed that opening.
	 */
	@Nonnull
	private static final ThreadLocal<Boolean> LOG_HANDLER_BEING_OPENED = new ThreadLocal<>();

	/**
	 * The open files whose opening Ares allowed as the creation of a new file, held
	 * weakly. Only such a handle gets the create allowance for a write through it,
	 * so a handle the test class opened needs the overwrite rule. Only objects of
	 * classes the JDK's boot loader defined go in or are looked up, so the map
	 * never calls a {@code hashCode} the student wrote.
	 */
	@Nonnull
	private static final Map<Object, Boolean> HANDLES_CREATED_UNDER_CHECK = new WeakHashMap<>();

	/**
	 * The create rules the remembered handles belong to. Arming a policy or
	 * resetting it sets new rules, and the handles are then forgotten.
	 */
	@Nullable
	private static Object handlesPolicy;

	/**
	 * The archive whose opening Ares allowed on this thread, by its place, and
	 * whether it did not exist yet, until the opening returns.
	 */
	@Nonnull
	private static final ThreadLocal<Map.Entry<Path, Boolean>> ARCHIVE_BEING_OPENED = new ThreadLocal<>();

	/**
	 * The ZIP file systems that a checked call opened, held weakly, with the place
	 * of their archive. A path inside any other file system stays unknown to Ares.
	 */
	@Nonnull
	private static final Map<FileSystem, Path> ARCHIVES_OPENED_UNDER_CHECK = new WeakHashMap<>();

	/**
	 * Returns the arguments of an opening with the archive's path in place of a
	 * {@code jar:} address, so an archive opened by its address is checked like one
	 * opened by its path. Any other call keeps its arguments, and so does an
	 * address that names no file or that a provider from outside the JDK reads.
	 *
	 * @param methodName the called method
	 * @param parameters its arguments
	 * @param instance   the provider, or {@code null}
	 * @return the arguments to check
	 */
	@Nullable
	private static Object[] withArchiveAsPath(@Nonnull String methodName, @Nullable Object[] parameters,
			@Nullable Object instance) {
		if (!"newFileSystem".equals(methodName) || !(parameterAt(parameters, 0) instanceof URI address)
				|| !"jar".equalsIgnoreCase(address.getScheme()) || instance != null && !isFromTheJdk(instance)) {
			return parameters;
		}
		@Nullable
		Path archive = archiveAt(address);
		if (archive == null) {
			return parameters;
		}
		Object[] converted = parameters.clone();
		converted[0] = archive;
		return converted;
	}

	/**
	 * Reads a {@code jar:} address exactly as the JDK does when it opens the
	 * archive: up to the first {@code !/}, without decoding it first. Only a
	 * {@code file:} address inside it names a file.
	 *
	 * @param address the address
	 * @return the archive, or {@code null} if the address names no file
	 */
	@Nullable
	private static Path archiveAt(@Nonnull URI address) {
		String file = address.getRawSchemeSpecificPart();
		int entry = file.indexOf("!/");
		try {
			URI archive = new URI(entry < 0 ? file : file.substring(0, entry));
			return "file".equalsIgnoreCase(archive.getScheme()) ? Path.of(archive).toAbsolutePath() : null;
		} catch (URISyntaxException | IllegalArgumentException unreadable) {
			return null;
		}
	}

	/**
	 * Notes the archive that an allowed {@code newFileSystem} call is about to
	 * open. A link, an archive inside another one, and a call that lets a provider
	 * or class loader from outside the JDK take part are not noted, so their inside
	 * stays refused.
	 *
	 * @param methodName the called method
	 * @param parameters its arguments
	 * @param instance   the provider, or {@code null}
	 */
	private static void noteArchiveOpening(@Nonnull String methodName, @Nullable Object[] parameters,
			@Nullable Object instance) {
		if (!"newFileSystem".equals(methodName)) {
			return;
		}
		ARCHIVE_BEING_OPENED.remove();
		if (!(parameterAt(parameters, 0) instanceof Path file) || instance != null && !isFromTheJdk(instance)
				|| Arrays.stream(parameters).anyMatch(ClassLoader.class::isInstance)) {
			return;
		}
		requireTrustedRuntimeType(file);
		if (!FileSystems.getDefault().equals(file.getFileSystem()) || Files.isSymbolicLink(file)) {
			return;
		}
		@Nullable
		Path place = entryPlace(file.toAbsolutePath());
		if (place != null) {
			ARCHIVE_BEING_OPENED.set(Map.entry(place, !Files.exists(file, LinkOption.NOFOLLOW_LINKS)));
		}
	}

	/**
	 * Remembers a ZIP file system that a noted opening returned, if it is the one
	 * of the noted archive. The note ends with the opening, also when that fails.
	 * An opening inside another one ends both notes, so nothing is remembered under
	 * the wrong archive.
	 *
	 * @param opened what the call returned, or {@code null}
	 * @param failed whether the call threw
	 */
	private static void rememberArchive(@Nullable Object opened, boolean failed) {
		Map.Entry<Path, Boolean> noted = ARCHIVE_BEING_OPENED.get();
		if (failed || opened instanceof FileSystem) {
			ARCHIVE_BEING_OPENED.remove();
		}
		if (noted == null || failed || !isZipFileSystem(opened)
				|| !noted.getKey().equals(entryPlace(Path.of(opened.toString()).toAbsolutePath()))) {
			return;
		}
		synchronized (HANDLES_CREATED_UNDER_CHECK) {
			ARCHIVES_OPENED_UNDER_CHECK.put((FileSystem) opened, noted.getKey());
			if (noted.getValue()) {
				forgetHandlesOfAnotherPolicy();
				HANDLES_CREATED_UNDER_CHECK.put(opened, Boolean.TRUE);
			}
		}
	}

	/**
	 * Returns the ZIP file system a path is in, if a checked call opened it.
	 *
	 * @param value the path, of a JDK type
	 * @return the file system, or {@code null}
	 */
	@Nullable
	private static FileSystem archiveHolding(@Nullable Object value) {
		if (!(value instanceof Path path) || !isFromTheJdk(value) || !isZipFileSystem(path.getFileSystem())) {
			return null;
		}
		synchronized (HANDLES_CREATED_UNDER_CHECK) {
			return ARCHIVES_OPENED_UNDER_CHECK.containsKey(path.getFileSystem()) ? path.getFileSystem() : null;
		}
	}

	/**
	 * Returns the paths that decide about the inside of an archive. Reading needs
	 * the read rule of the archive. Anything else changes the archive, so it needs
	 * the overwrite rule, or the create rule if the checked opening made it.
	 *
	 * @param archive      the ZIP file system
	 * @param allowedPaths the paths for the action, as for an ordinary file
	 * @return the paths, or {@code null} if no rule applies
	 */
	@Nullable
	private static String[] pathsAllowedForArchive(@Nonnull FileSystem archive, @Nullable String[] allowedPaths) {
		@Nullable
		Object readable = getValueFromSettings("pathsAllowedToBeRead");
		@Nullable
		Object executable = getValueFromSettings("pathsAllowedToBeExecuted");
		if (allowedPaths == readable) {
			return allowedPaths;
		}
		return allowedPaths != null && allowedPaths == executable ? null : pathsAllowedForWriteThrough(archive);
	}

	/**
	 * Tells whether an object is the JDK's own ZIP file system.
	 *
	 * @param object the object, or {@code null}
	 * @return whether it is one
	 */
	private static boolean isZipFileSystem(@Nullable Object object) {
		return object instanceof FileSystem && isFromTheJdk(object)
				&& "jdk.nio.zipfs.ZipFileSystem".equals(object.getClass().getName());
	}

	/**
	 * Tells whether a class loader of the JDK defined an object's class.
	 *
	 * @param object the object
	 * @return whether it did
	 */
	private static boolean isFromTheJdk(@Nonnull Object object) {
		ClassLoader loader = object.getClass().getClassLoader();
		return loader == null || loader == ClassLoader.getPlatformClassLoader();
	}

	/**
	 * Notes the file an allowed opening is about to create: the first path argument
	 * that names nothing yet, not even a link.
	 *
	 * @param parameters      the call arguments
	 * @param ignoreVariables the arguments that name no file
	 */
	static void noteAllowedCreation(@Nullable Object[] parameters, @Nonnull IgnoreValues ignoreVariables) {
		if (parameters == null || parameters.length == 0) {
			return;
		}
		for (Object parameter : filterVariables(parameters, ignoreVariables)) {
			FileTarget target = variableToTarget(parameter, true);
			if (target != null && !Files.exists(target.path(), LinkOption.NOFOLLOW_LINKS)) {
				@Nullable
				Path created = resolveExistingAncestorRealPath(target.path().toAbsolutePath());
				if (created != null) {
					ALLOWED_CREATION.set(created.toString());
				}
				return;
			}
		}
	}

	/**
	 * Remembers the handle an opening returned, if Ares allowed that opening on
	 * this thread to create the very file the handle has open. A failed opening
	 * only drops the note, so it grants nothing.
	 *
	 * @param handle the returned handle or the new object, or {@code null}
	 * @param failed whether the opening threw
	 */
	public static void rememberCreatedHandle(@Nullable Object handle, boolean failed) {
		rememberLogHandler(handle);
		@Nullable
		String created = ALLOWED_CREATION.get();
		if (created == null && ARCHIVE_BEING_OPENED.get() == null || !enterAdvice()) {
			return;
		}
		try {
			rememberArchive(handle, failed);
			if (created == null) {
				return;
			}
			ALLOWED_CREATION.remove();
			if (failed || !isFileHandle(handle) || !isJdkObject(handle)) {
				return;
			}
			Path handlePath = openFilePath(handle);
			if (handlePath == null || !created.equals(String.valueOf(realPathOrNull(handlePath)))) {
				return;
			}
			synchronized (HANDLES_CREATED_UNDER_CHECK) {
				forgetHandlesOfAnotherPolicy();
				HANDLES_CREATED_UNDER_CHECK.put(handle, Boolean.TRUE);
			}
		} finally {
			exitAdvice();
		}
	}

	/**
	 * Remembers a log handler of the JDK whose opening Ares allowed on this thread.
	 * The check of that opening covered every file the handler writes to.
	 *
	 * @param handler the new object, or {@code null}
	 */
	private static void rememberLogHandler(@Nullable Object handler) {
		if (!isLogHandlerOfTheJdk(handler) || LOG_HANDLER_BEING_OPENED.get() == null) {
			return;
		}
		LOG_HANDLER_BEING_OPENED.remove();
		synchronized (HANDLES_CREATED_UNDER_CHECK) {
			forgetHandlesOfAnotherPolicy();
			HANDLES_CREATED_UNDER_CHECK.put(handler, Boolean.TRUE);
		}
	}

	/**
	 * Tells whether an object is a handle a file can be written through: a file
	 * channel, an asynchronous one, a {@code RandomAccessFile} or a
	 * {@code FileOutputStream}, whose channel shares its file.
	 *
	 * @param handle the object
	 * @return whether it is such a handle
	 */
	private static boolean isFileHandle(@Nullable Object handle) {
		return handle instanceof FileChannel || handle instanceof java.nio.channels.AsynchronousFileChannel
				|| handle instanceof java.io.RandomAccessFile || handle instanceof java.io.FileOutputStream;
	}

	/**
	 * Returns the file a handle has open, from its {@code path} field, or
	 * {@code null} if the handle does not say.
	 *
	 * @param handle the handle
	 * @return the file's absolute path, or {@code null}
	 */
	@Nullable
	private static Path openFilePath(@Nonnull Object handle) {
		Object path = declaredFieldValue(handle, "path");
		return path instanceof String text ? Path.of(text).toAbsolutePath() : null;
	}

	/**
	 * Reads a field of an object, looking in its class and the classes above it.
	 *
	 * @param instance the object
	 * @param name     the field name
	 * @return the value, or {@code null} if there is no such field or it cannot be
	 *         read
	 */
	@Nullable
	private static Object declaredFieldValue(@Nonnull Object instance, @Nonnull String name) {
		Class<?> currentType = instance.getClass();
		while (currentType != null) {
			try {
				java.lang.reflect.Field field = currentType.getDeclaredField(name);
				field.setAccessible(true);
				return field.get(instance);
			} catch (NoSuchFieldException missing) {
				currentType = currentType.getSuperclass();
			} catch (IllegalAccessException | InaccessibleObjectException | SecurityException inaccessible) {
				return null;
			}
		}
		return null;
	}

	/**
	 * Forgets every remembered handle once the create rules differ from those the
	 * handles were remembered under. The caller holds the lock on the handles.
	 */
	private static void forgetHandlesOfAnotherPolicy() {
		Object current = getValueFromSettings("pathsAllowedToBeCreated");
		if (current != handlesPolicy) {
			HANDLES_CREATED_UNDER_CHECK.clear();
			handlesPolicy = current;
		}
	}

	/**
	 * Tells whether a handle, or the stream a file channel belongs to, was
	 * remembered by {@link #rememberCreatedHandle}.
	 *
	 * @param handle the handle written through
	 * @return whether its opening created the file under a checked create rule
	 */
	static boolean isHandleCreatedUnderCheck(@Nullable Object handle) {
		if (!isJdkObject(handle) && !isZipFileSystem(handle)) {
			return false;
		}
		Object parent = handle instanceof FileChannel ? declaredFieldValue(handle, "parent") : null;
		synchronized (HANDLES_CREATED_UNDER_CHECK) {
			forgetHandlesOfAnotherPolicy();
			return HANDLES_CREATED_UNDER_CHECK.containsKey(handle)
					|| isJdkObject(parent) && HANDLES_CREATED_UNDER_CHECK.containsKey(parent);
		}
	}

	/**
	 * One entry for each running call during which the JDK may run code of the
	 * caller before it opens the file: the create rules the call began under, and
	 * the file, or {@code null} while every change counts. The entries count for
	 * every thread, since that code can hand work to another one. A call that never
	 * ends counts only for its own policy.
	 */
	@Nonnull
	private static final Set<Object[]> OPENINGS_THAT_MAY_RUN_OTHER_CODE = ConcurrentHashMap.newKeySet();

	/**
	 * Tells whether the JDK can run code from outside the JDK when it asks an
	 * argument for its content before it opens the file. A text of another class of
	 * the JDK can stand for a text of the caller.
	 *
	 * @param value the argument
	 * @return whether it can
	 */
	private static boolean mayRunOtherCodeWhenAsked(@Nullable Object value) {
		if (value instanceof Object[] values) {
			return Arrays.stream(values).anyMatch(JavaInstrumentationAdviceFileSystemToolbox::mayRunOtherCodeWhenAsked);
		}
		return value instanceof FileAttribute && !isFromTheJdk(value);
	}

	/**
	 * Checks a call that opens or makes a file, and holds that file in place from
	 * before the check if the JDK may run code of the caller first. A refused call
	 * holds nothing.
	 *
	 * @param action            the file-system action
	 * @param declaringTypeName the method's class
	 * @param methodName        the called method
	 * @param methodSignature   its parameter list
	 * @param attributes        the receiver's fields
	 * @param parameters        the call arguments
	 * @param instance          the receiver, or {@code null}
	 * @return the entry to release after the call, or {@code null}
	 * @throws SecurityException if the call is forbidden
	 */
	@Nullable
	public static Object[] checkAndHoldTheTarget(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull String methodSignature, @Nullable Object[] attributes,
			@Nonnull Object[] parameters, @Nullable Object instance) {
		boolean isActive = "INSTRUMENTATION".equals(getValueFromSettings("aopMode"));
		Object[] held = isActive && mayRunOtherCodeWhenAsked(parameters) ? holdTheTargetOf(parameters, instance) : null;
		boolean allowed = false;
		try {
			checkFileSystemInteraction(action, declaringTypeName, methodName, methodSignature, attributes, parameters,
					instance);
			allowed = true;
			return held;
		} finally {
			if (!allowed) {
				releaseTheTarget(held);
			}
		}
	}

	/**
	 * Ends what {@link #checkAndHoldTheTarget} began.
	 *
	 * @param held the entry, or {@code null}
	 */
	public static void releaseTheTarget(@Nullable Object[] held) {
		if (held != null) {
			OPENINGS_THAT_MAY_RUN_OTHER_CODE.remove(held);
		}
	}

	/**
	 * Tells whether a call can change which file a path leads to: it makes a link,
	 * or it moves, deletes or replaces an entry of a folder.
	 *
	 * @param action     the raw action of the call
	 * @param methodName the called method's name
	 * @param parameters the call arguments
	 * @return whether it can
	 */
	private static boolean changesWhereAPathLeads(@Nonnull String action, @Nonnull String methodName,
			@Nullable Object[] parameters) {
		if ("delete".equals(action) || Set.of("createSymbolicLink", "createLink", "renameTo").contains(methodName)) {
			return true;
		}
		return "copy".equals(methodName) && parameterAt(parameters, 2) instanceof Object[] options
				&& (Arrays.asList(options).contains(StandardCopyOption.REPLACE_EXISTING)
						|| Arrays.asList(options).contains(LinkOption.NOFOLLOW_LINKS));
	}

	/**
	 * Holds the file of a call, first against every change, then only against
	 * changes on the way to it where that way is plain. Holds nothing if this
	 * fails.
	 *
	 * @param parameters the call arguments
	 * @param instance   the receiver, or {@code null}
	 * @return the entry to release after the call
	 */
	@Nonnull
	private static Object[] holdTheTargetOf(@Nonnull Object[] parameters, @Nullable Object instance) {
		Object[] held = { getValueFromSettings("pathsAllowedToBeCreated"), null };
		OPENINGS_THAT_MAY_RUN_OTHER_CODE.add(held);
		boolean isHeld = false;
		try {
			if (enterAdvice()) {
				try {
					held[1] = plainWayToTheTargetOf(filesNamedBy(parameters, instance));
				} finally {
					exitAdvice();
				}
			}
			isHeld = true;
			return held;
		} finally {
			if (!isHeld) {
				releaseTheTarget(held);
			}
		}
	}

	/**
	 * Returns what a call names files with: files, paths, and open folders, to
	 * which a relative path beside them belongs.
	 *
	 * @param parameters the call arguments, or {@code null}
	 * @param instance   the receiver, or {@code null}
	 * @return those among the arguments and the receiver
	 */
	@Nonnull
	private static List<Object> filesNamedBy(@Nullable Object[] parameters, @Nullable Object instance) {
		List<Object> named = new ArrayList<>(Arrays.asList(parameters == null ? new Object[0] : parameters));
		named.add(instance);
		named.removeIf(value -> !(value instanceof File || value instanceof Path
				|| value instanceof java.nio.file.SecureDirectoryStream));
		return named;
	}

	/**
	 * Returns the only file a call names, if no link and no {@code ..} is on the
	 * way to it, so that only its own name and the folders above it lead there.
	 *
	 * @param files what the call names files with
	 * @return the file as an absolute path, or {@code null}
	 */
	@Nullable
	private static Path plainWayToTheTargetOf(@Nonnull List<Object> files) {
		Path file = files.size() == 1 ? plainPath(files.get(0)) : null;
		Path existing = file;
		while (existing != null && Files.notExists(existing, LinkOption.NOFOLLOW_LINKS)) {
			existing = existing.getParent();
		}
		return existing != null && existing.equals(realPathOrNull(existing)) ? file : null;
	}

	/**
	 * Returns a file of the computer as an absolute path in which no name ends with
	 * a dot, as {@code ..} does. Windows drops such a dot from a name.
	 *
	 * @param value the file, path or open folder
	 * @return the path, or {@code null} if it is no such path of the JDK
	 */
	@Nullable
	private static Path plainPath(@Nonnull Object value) {
		if (value instanceof java.nio.file.SecureDirectoryStream || !isFromTheJdk(value)) {
			return null;
		}
		try {
			Path path = (value instanceof File file ? file.toPath() : (Path) value).toAbsolutePath();
			return path.getFileSystem() == FileSystems.getDefault()
					&& !(path + File.separator).contains("." + File.separator) ? path : null;
		} catch (InvalidPathException unusable) {
			return null;
		}
	}

	/**
	 * Tells whether two names in one folder can mean the same file. Some disks
	 * ignore the case of letters and know some letters by two spellings, so names
	 * with letters outside ASCII count as the same.
	 *
	 * @param first  a name
	 * @param second another name
	 * @return whether they can
	 */
	private static boolean canBeTheSameName(@Nonnull Path first, @Nonnull Path second) {
		return first.toString().equalsIgnoreCase(second.toString())
				|| (first.toString() + second).chars().anyMatch(letter -> letter > 127);
	}

	/**
	 * Tells whether changing a file or link can make the way to a held file lead
	 * elsewhere: it is that file or a folder above it, by whatever name. What
	 * cannot be told counts as yes.
	 *
	 * @param changed the changed file or link
	 * @param file    the held file, its way plain
	 * @return whether it can
	 */
	private static boolean isOnTheWayTo(@Nullable Path changed, @Nonnull Path file) {
		Path folder = changed == null ? null : changed.getParent();
		Path name = changed == null ? null : changed.getFileName();
		if (folder == null || name == null) {
			return true;
		}
		try {
			Path part = file;
			Path above = part.getParent();
			while (above != null) {
				Path partName = part.getFileName();
				if (partName == null
						|| Files.exists(part, LinkOption.NOFOLLOW_LINKS)
								&& Files.exists(changed, LinkOption.NOFOLLOW_LINKS) && Files.isSameFile(part, changed)
						|| canBeTheSameName(partName, name) && Files.exists(above) && Files.isSameFile(above, folder)) {
					return true;
				}
				part = above;
				above = part.getParent();
			}
			return false;
		} catch (IOException unknown) {
			return true;
		}
	}

	/**
	 * Returns the places a call changes: for a copy only its target, for a symbolic
	 * link only the new link, for every other call all files it names. The file a
	 * hard link leads to stays among them although it is not changed, since the
	 * link gives the code a second way to it.
	 *
	 * @param methodName the method
	 * @param parameters the arguments, or {@code null}
	 * @param instance   the receiver, or {@code null}
	 * @return what names those places
	 */
	@Nonnull
	private static List<Object> placesChangedBy(@Nonnull String methodName, @Nullable Object[] parameters,
			@Nullable Object instance) {
		return switch (methodName) {
		case "copy" -> filesNamedBy(new Object[] { parameterAt(parameters, 1) }, null);
		case "createSymbolicLink" -> filesNamedBy(new Object[] { parameterAt(parameters, 0) }, null);
		default -> filesNamedBy(parameters, instance);
		};
	}

	/**
	 * Tells whether a change must wait: the JDK is running a call that may run code
	 * of the caller before it opens a file, the change can make the way to that
	 * file lead elsewhere, and the policy does not allow the same for every file.
	 *
	 * @param methodName the method that makes the change
	 * @param parameters the arguments of the change
	 * @param instance   its receiver, or {@code null}
	 * @return whether it must
	 */
	private static boolean changesAHeldWay(@Nonnull String methodName, @Nullable Object[] parameters,
			@Nullable Object instance) {
		Object current = getValueFromSettings("pathsAllowedToBeCreated");
		List<Object[]> held = OPENINGS_THAT_MAY_RUN_OTHER_CODE.stream().filter(entry -> entry[0] == current).toList();
		if (held.isEmpty() || allowsAllPaths(getValueFromSettings("pathsAllowedToBeCreated"))
				&& allowsAllPaths(getValueFromSettings("pathsAllowedToBeOverwritten"))
				&& allowsAllPaths(getValueFromSettings("pathsAllowedToBeRead"))) {
			return false;
		}
		List<Object> changed = placesChangedBy(methodName, parameters, instance);
		return changed.isEmpty() || held.stream().anyMatch(entry -> !(entry[1] instanceof Path file)
				|| changed.stream().anyMatch(value -> isOnTheWayTo(plainPath(value), file)));
	}

	/**
	 * Refuses a call that changes where a path leads while the JDK may be running
	 * code of the caller before it opens a file. The file was checked before that
	 * code ran, so the path must still lead to it.
	 *
	 * @param action                  the raw action
	 * @param methodName              the method
	 * @param parameters              the call arguments
	 * @param instance                the receiver, or {@code null}
	 * @param fileSystemMethodToCheck the calling method
	 * @param studentCalledMethod     the called method, or {@code null}
	 * @param fullMethodSignature     the call's signature
	 */
	private static void refuseChangeWhileATargetIsHeld(@Nonnull String action, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nullable Object instance, @Nonnull String fileSystemMethodToCheck,
			@Nullable String studentCalledMethod, @Nonnull String fullMethodSignature) {
		if (!changesWhereAPathLeads(action, methodName, parameters)
				|| !changesAHeldWay(methodName, parameters, instance)) {
			return;
		}
		FileTarget target = variableToTarget(instance instanceof File ? instance : parameterAt(parameters, 0), true);
		String changed = target == null ? methodName : target.path().toString();
		throw AresSecurityViolation.create("file", action, changed,
				localize("security.advice.illegal.file.execution", fileSystemMethodToCheck, localizeAction(action),
						shownPath(changed),
						describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
						localize("security.advice.denial.reason.target.held")));
	}

	/**
	 * Tells whether an object's class was defined by the JDK's boot loader, so its
	 * {@code hashCode} and {@code equals} are the JDK's own.
	 *
	 * @param object the object, or {@code null}
	 * @return whether it is such an object
	 */
	private static boolean isJdkObject(@Nullable Object object) {
		return object != null && object.getClass().getClassLoader() == null;
	}

	/**
	 * Returns the paths a write through an open file may reach: those the policy
	 * lets be overwritten, and those it lets be created when the handle's own
	 * opening created the file under that rule.
	 *
	 * @param handle the handle written through
	 * @return the paths, or {@code null} if no rule applies
	 */
	@Nullable
	private static String[] pathsAllowedForWriteThrough(@Nullable Object handle) {
		@Nullable
		String[] overwrite = getValueFromSettings("pathsAllowedToBeOverwritten");
		@Nullable
		String[] create = getValueFromSettings("pathsAllowedToBeCreated");
		if (create == null || !isHandleCreatedUnderCheck(handle)) {
			return overwrite;
		}
		if (overwrite == null) {
			return create;
		}
		String[] both = new String[overwrite.length + create.length];
		System.arraycopy(overwrite, 0, both, 0, overwrite.length);
		System.arraycopy(create, 0, both, overwrite.length, create.length);
		return both;
	}

	// <editor-fold desc="Copy/transfer per-parameter role special case (I-114)">

	/**
	 * Checks a copy, move, rename or channel transfer side by side, since each side
	 * needs its own permission: the source is read, and deleted by a move, and the
	 * target is written. Each firing checks the sides its action stands for, see
	 * {@link #checkMoveRole} and {@link #checkTransferRole}.
	 *
	 * @return {@code true} if the call was one of these methods and is fully
	 *         handled
	 */
	private static boolean checkCopyOrTransferSpecialCase(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nullable Object instance,
			@Nonnull String fileSystemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature) {
		boolean filesOrProvider = "java.nio.file.Files".equals(declaringTypeName)
				|| isFileSystemProviderCall(declaringTypeName, instance);
		boolean secureDirectory = instance instanceof java.nio.file.SecureDirectoryStream;
		if ((filesOrProvider || secureDirectory) && "move".equals(methodName)) {
			checkMoveRole(action, parameters, secureDirectory ? 2 : 1, secureDirectory, fileSystemMethodToCheck,
					studentCalledMethod, fullMethodSignature);
			return true;
		}
		if (instance instanceof File && "renameTo".equals(methodName)) {
			if ("overwrite".equals(action) || !isStepOfThePreferencesStore()) {
				checkMoveRole(action,
						new Object[] { instance, parameterAt(parameters, 0), StandardCopyOption.REPLACE_EXISTING }, 1,
						false, fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
			}
			return true;
		}
		if (filesOrProvider && "copy".equals(methodName)) {
			if ("read".equals(action)) {
				// source (index 0). The other overloads' index-0 argument (InputStream) is
				// not Path-shaped and resolves to no target, so this is a safe no-op for them.
				checkSinglePathRole("read", getValueFromSettings("pathsAllowedToBeRead"),
						isolateParameter(parameters, 0), false, fileSystemMethodToCheck, studentCalledMethod,
						fullMethodSignature);
			} else if ("overwrite".equals(action)) {
				// destination (index 1): an existing file is overwritten only with
				// REPLACE_EXISTING; any other destination is created.
				Object[] destination = isolateParameter(parameters, 1);
				boolean replacesLink = replacesALink(parameters, destination, false);
				boolean overwritesExisting = replacesLink || hasReplaceExisting(parameters)
						&& "overwrite".equals(resolveWriteAction(destination, IgnoreValues.NONE));
				String resolvedAction = overwritesExisting ? "overwrite" : "create";
				String settingKey = overwritesExisting ? "pathsAllowedToBeOverwritten" : "pathsAllowedToBeCreated";
				checkSinglePathRole(resolvedAction, getValueFromSettings(settingKey), destination, true, replacesLink,
						fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
			}
			return true;
		}
		if (("java.nio.channels.FileChannel".equals(declaringTypeName) || instance instanceof FileChannel)
				&& ("transferTo".equals(methodName) || "transferFrom".equals(methodName))) {
			checkTransferRole(action, "transferTo".equals(methodName), declaringTypeName, methodName, parameters,
					instance, fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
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
	 * Tells whether a call is {@code Files.createTempDirectory}. Its first argument
	 * is the folder to make it in or, without one, only the start of a name.
	 *
	 * @param methodKey the called method as declaring type and name
	 * @return whether it is that method
	 */
	private static boolean isTempFolderCreation(@Nonnull String methodKey) {
		return "java.nio.file.Files.createTempDirectory".equals(methodKey);
	}

	/**
	 * Decides a {@code Files.createTempDirectory} call on the folder the JDK makes
	 * the new one in, the named or the default one. That folder needs a
	 * {@code pathsAllowedToBeCreated} entry, also when it is the default.
	 *
	 * @return {@code true} if the call was that method and is allowed,
	 *         {@code false} for any other call
	 * @throws SecurityException if the call is not allowed or fits no overload
	 */
	private static boolean checkTempFolderCreationSpecialCase(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nonnull String fileSystemMethodToCheck,
			@Nullable String studentCalledMethod, @Nonnull String fullMethodSignature) {
		if (!isTempFolderCreation(declaringTypeName + "." + methodName)) {
			return false;
		}
		if (!"create".equals(action)) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
		}
		int count = parameters == null ? -1 : parameters.length;
		if (count != 2 && !(count == 3 && parameters[0] instanceof Path)) {
			throw AresSecurityViolation.create(UNINSPECTABLE, "create", fullMethodSignature,
					localize("security.advice.file.system.malformed.temp.file.creation", fileSystemMethodToCheck,
							fullMethodSignature));
		}
		Object folder = count == 3 ? parameters[0] : requireFrozenDefaultTempDirectory();
		checkSinglePathRole("create", getValueFromSettings("pathsAllowedToBeCreated"), new Object[] { folder }, true,
				fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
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
		throw AresSecurityViolation.create(UNINSPECTABLE, "create", fullMethodSignature,
				localize("security.advice.file.system.malformed.temp.file.creation", fileSystemMethodToCheck,
						fullMethodSignature));
	}

	/**
	 * Allows a {@code createTempFile} call without a directory only if the trusted
	 * start-up fixed the default temp directory. Otherwise Ares cannot tell which
	 * directory the JDK will write to, so the call is refused whatever the policy
	 * lists, with the same message as any access without trusted start-up.
	 *
	 * @return that directory
	 * @throws SecurityException if no default temp directory was fixed
	 */
	@Nonnull
	private static String requireFrozenDefaultTempDirectory() {
		@Nullable
		String directory = frozenDefaultTempDirectory();
		if (directory == null) {
			throw new SecurityException(localize("security.advice.trusted.startup.missing"));
		}
		return directory;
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
		throw AresSecurityViolation.create("file", "create", violation,
				localize("security.advice.illegal.file.execution", fileSystemMethodToCheck, localizeAction("create"),
						shownPath(violation),
						describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
						buildDenialReason("file", "create", noAllowRuleConfigured)));
	}

	/**
	 * Tells whether a directory, with links followed before any {@code ..}, is
	 * exactly the default temporary directory fixed at start-up. A subdirectory, a
	 * link leading elsewhere or any failure does not count. Following links reads
	 * the file system, which is safe inside the advice's guard.
	 *
	 * @param explicitDirectory the directory, a {@code Path} or a {@code File}
	 * @return true only for that directory itself
	 */
	private static boolean isFrozenDefaultTempDirectory(@Nonnull Object explicitDirectory) {
		@Nullable
		String frozenDirectory = frozenDefaultTempDirectory();
		if (frozenDirectory == null) {
			return false;
		}
		try {
			@Nullable
			Path candidate = variableToGivenPath(explicitDirectory);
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
	 * Checks one side of a move: reading or deleting the source, or writing the
	 * target. The move acts on the entries, so a link is deleted or replaced at its
	 * own place, and only a read follows it, see {@link #movedEntry}.
	 *
	 * @param action                  the action
	 * @param parameters              the arguments
	 * @param targetIndex             the target's index
	 * @param secureDirectory         whether a secure directory moves
	 * @param fileSystemMethodToCheck the refused method
	 * @param studentCalledMethod     the caller
	 * @param fullMethodSignature     the signature
	 * @throws SecurityException if forbidden
	 */
	private static void checkMoveRole(@Nonnull String action, @Nullable Object[] parameters, int targetIndex,
			boolean secureDirectory, @Nonnull String fileSystemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature) {
		Object[] source = isolateParameter(parameters, 0);
		if (secureDirectory) {
			refuseRelativeSecureDirectoryPaths(action, parameters, fileSystemMethodToCheck, studentCalledMethod,
					fullMethodSignature);
		}
		switch (action) {
		case "read" -> checkSinglePathRole("read", getValueFromSettings("pathsAllowedToBeRead"), movedEntry(source),
				false, fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
		case "delete" -> checkSinglePathRole("delete", getValueFromSettings("pathsAllowedToBeDeleted"), source, true,
				fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
		case "overwrite" -> {
			Object[] target = isolateParameter(parameters, targetIndex);
			boolean replacesLink = replacesALink(parameters, target, secureDirectory);
			String targetAction = replacesLink ? "overwrite" : resolveWriteAction(target, IgnoreValues.NONE);
			String settingKey = "overwrite".equals(targetAction) ? "pathsAllowedToBeOverwritten"
					: "pathsAllowedToBeCreated";
			checkSinglePathRole(targetAction, getValueFromSettings(settingKey), target, true, true,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
		}
		default -> throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
		}
	}

	/**
	 * Checks the sides of a channel transfer that the firing action stands for.
	 * {@code transferTo} reads its own file and writes the target channel: the read
	 * firing checks the read and a network target, the overwrite firing a file
	 * target. {@code transferFrom} fires as an overwrite only and checks its own
	 * file, a file source for reading and a network source.
	 *
	 * @param action                  the firing action: read or overwrite
	 * @param transferTo              whether the call is {@code transferTo}
	 * @param declaringTypeName       the intercepted method's class
	 * @param methodName              the intercepted method
	 * @param parameters              the call's arguments
	 * @param instance                the file channel the call is made on
	 * @param fileSystemMethodToCheck the method named in a refusal
	 * @param studentCalledMethod     the student method that made the call
	 * @param fullMethodSignature     the called method's signature
	 * @throws SecurityException if the policy forbids a side
	 */
	private static void checkTransferRole(@Nonnull String action, boolean transferTo, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nullable Object instance,
			@Nonnull String fileSystemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature) {
		Object[] receiver = instance == null ? new Object[0] : new Object[] { instance };
		Object other = parameterAt(parameters, transferTo ? 2 : 0);
		Object[] otherFile = other instanceof FileChannel ? new Object[] { other } : new Object[0];
		if (transferTo && "read".equals(action)) {
			checkSinglePathRole("read", getValueFromSettings("pathsAllowedToBeRead"), receiver, false,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
			checkNetworkPeer("send", other, declaringTypeName, methodName, fullMethodSignature);
		} else if (transferTo && "overwrite".equals(action)) {
			checkSinglePathRole("overwrite", pathsAllowedForWriteThrough(other), otherFile, false,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
		} else if (!transferTo && "overwrite".equals(action)) {
			checkSinglePathRole("overwrite", pathsAllowedForWriteThrough(instance), receiver, false,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
			checkSinglePathRole("read", getValueFromSettings("pathsAllowedToBeRead"), otherFile, false,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
			checkNetworkPeer("receive", other, declaringTypeName, methodName, fullMethodSignature);
		} else {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
		}
	}

	/**
	 * Checks a network channel on the other side of a transfer against the network
	 * permissions. Anything else is left alone.
	 *
	 * @param action              {@code send} or {@code receive}
	 * @param other               the other side of the transfer
	 * @param declaringTypeName   the intercepted method's class
	 * @param methodName          the intercepted method
	 * @param fullMethodSignature the called method's signature
	 * @throws SecurityException if the policy forbids that peer
	 */
	private static void checkNetworkPeer(@Nonnull String action, @Nullable Object other,
			@Nonnull String declaringTypeName, @Nonnull String methodName, @Nonnull String fullMethodSignature) {
		if (other instanceof NetworkChannel) {
			JavaInstrumentationAdviceNetworkSystemToolbox.checkNetworkSystemInteractionWithinAdvice(action,
					declaringTypeName, methodName, fullMethodSignature, null, null, other);
		}
	}

	/**
	 * Gives the reason a file access is refused. For an attribute view it adds how
	 * to read attributes without one, since the refusal names overwriting even to
	 * code that only reads.
	 *
	 * @param action              the refused action
	 * @param noAllowRule         whether no rule allows the action at all
	 * @param fullMethodSignature the called method's signature
	 * @return the reason clause
	 */
	@Nonnull
	private static String fileDenialReason(@Nonnull String action, boolean noAllowRule,
			@Nonnull String fullMethodSignature) {
		String reason = buildDenialReason("file", action, noAllowRule);
		return fullMethodSignature.contains(".getFileAttributeView(")
				? localize("security.advice.denial.reason.attribute.view", reason)
				: reason;
	}

	/**
	 * Refuses a relative path given to a secure directory stream, unless the action
	 * is allowed for every path. Such a path names a file inside the stream's
	 * directory, which Ares cannot see, so it cannot be checked. A path of a type
	 * outside the JDK is refused before it is asked anything, since its own code
	 * would run unchecked here.
	 *
	 * @param action                  the action being checked
	 * @param parameters              the call's arguments
	 * @param fileSystemMethodToCheck the method named in a refusal
	 * @param studentCalledMethod     the student method that made the call
	 * @param fullMethodSignature     the called method's signature
	 * @throws SecurityException for a relative path
	 */
	private static void refuseRelativeSecureDirectoryPaths(@Nonnull String action, @Nullable Object[] parameters,
			@Nonnull String fileSystemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature) {
		@Nullable
		String[] allowedPaths = getValueFromSettings(settingKeyOf(action));
		if (parameters == null || allowsAllPaths(allowedPaths)) {
			return;
		}
		for (Object parameter : parameters) {
			if (parameter instanceof Path path) {
				requireTrustedRuntimeType(path);
				if (!path.isAbsolute()) {
					throw AresSecurityViolation.create("file", action, path, localize(
							"security.advice.illegal.file.execution", fileSystemMethodToCheck, localizeAction(action),
							shownPath(path.toString()),
							describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
							buildDenialReason("file", action, allowedPaths == null || allowedPaths.length == 0)));
				}
			}
		}
	}

	/**
	 * Returns the setting that lists the paths allowed for an action.
	 *
	 * @param action read, overwrite, create, execute or delete
	 * @return the setting's name
	 * @throws SecurityException for any other action
	 */
	@Nonnull
	private static String settingKeyOf(@Nonnull String action) {
		return switch (action) {
		case "read" -> "pathsAllowedToBeRead";
		case "overwrite" -> "pathsAllowedToBeOverwritten";
		case "create" -> "pathsAllowedToBeCreated";
		case "execute" -> "pathsAllowedToBeExecuted";
		case "delete" -> "pathsAllowedToBeDeleted";
		default -> throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
		};
	}

	/**
	 * Checks one side of a student's file copy or transfer against the given
	 * allow-list and throws a {@code SecurityException} on a violation. No
	 * exemption applies: the student names both paths, so neither is Ares or the
	 * JDK at work.
	 */
	private static void checkSinglePathRole(@Nonnull String actionLabel, @Nullable String[] allowedPaths,
			@Nonnull Object[] candidates, boolean allowNonExistingPaths, @Nonnull String fileSystemMethodToCheck,
			@Nullable String studentCalledMethod, @Nonnull String fullMethodSignature) {
		checkSinglePathRole(actionLabel, allowedPaths, candidates, allowNonExistingPaths, "delete".equals(actionLabel),
				fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
	}

	/**
	 * Checks one side of a call against the given allow-list, as the overload
	 * without {@code onEntries} does, and says whether the call acts on the
	 * candidates' entries, so a link among them counts at its own place.
	 */
	private static void checkSinglePathRole(@Nonnull String actionLabel, @Nullable String[] allowedPaths,
			@Nonnull Object[] candidates, boolean allowNonExistingPaths, boolean onEntries,
			@Nonnull String fileSystemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature) {
		if (candidates.length == 0) {
			return;
		}
		boolean noAllowRuleConfigured = allowedPaths == null || allowedPaths.length == 0;
		@Nullable
		String violation = checkValuesOfAction(onEntries, namedLinksOf(actionLabel, allowedPaths), candidates,
				allowedPaths, IgnoreValues.NONE, allowNonExistingPaths);
		if (violation == null) {
			return;
		}
		refusePathRole(actionLabel, noAllowRuleConfigured, violation, fileSystemMethodToCheck, studentCalledMethod,
				fullMethodSignature);
	}

	/**
	 * Refuses one path of a call. The text is built only here, once the call is
	 * refused.
	 *
	 * @param actionLabel             the refused action
	 * @param noAllowRuleConfigured   whether the policy lists nothing for it
	 * @param violation               the refused path, as shown
	 * @param fileSystemMethodToCheck the method named in the refusal
	 * @param studentCalledMethod     the student method
	 * @param fullMethodSignature     the signature
	 * @throws SecurityException always
	 */
	private static void refusePathRole(@Nonnull String actionLabel, boolean noAllowRuleConfigured,
			@Nonnull String violation, @Nonnull String fileSystemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature) {
		throw AresSecurityViolation.create("file", actionLabel, violation,
				localize("security.advice.illegal.file.execution", fileSystemMethodToCheck, localizeAction(actionLabel),
						shownPath(violation),
						describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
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
	 * Checks a link: a symbolic link needs create on name and target, a hard link
	 * create on its name and overwrite on the original.
	 *
	 * @param action              the action
	 * @param declaringTypeName   the class
	 * @param methodName          the method
	 * @param parameters          the arguments
	 * @param instance            the receiver, or {@code null}
	 * @param methodToCheck       named in a refusal
	 * @param studentCalledMethod the student method
	 * @param fullMethodSignature the signature
	 * @return whether it was a link
	 */
	private static boolean checkLinkSpecialCase(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nullable Object instance,
			@Nonnull String methodToCheck, @Nullable String studentCalledMethod, @Nonnull String fullMethodSignature) {
		if (!"create".equals(action) || !isFilesOrProvider(declaringTypeName, instance)) {
			return false;
		}
		if ("createSymbolicLink".equals(methodName)) {
			checkSinglePathRole("create", getValueFromSettings("pathsAllowedToBeCreated"),
					isolateParameter(parameters, 0), true, methodToCheck, studentCalledMethod, fullMethodSignature);
			@Nullable
			Object target = parameterAt(parameters, 1);
			@Nullable
			Object where = target instanceof Path ? linkTargetAsTheSystemReadsIt(parameterAt(parameters, 0), target)
					: target;
			if (target instanceof Path && where == null) {
				@Nullable
				String[] created = getValueFromSettings("pathsAllowedToBeCreated");
				refusePathRole("create", created == null || created.length == 0, target.toString(), methodToCheck,
						studentCalledMethod, fullMethodSignature);
			}
			checkSinglePathRole("create", getValueFromSettings("pathsAllowedToBeCreated"),
					where == null ? new Object[0] : new Object[] { where }, true, methodToCheck, studentCalledMethod,
					fullMethodSignature);
			return true;
		}
		if ("createLink".equals(methodName)) {
			checkSinglePathRole("create", getValueFromSettings("pathsAllowedToBeCreated"),
					isolateParameter(parameters, 0), true, methodToCheck, studentCalledMethod, fullMethodSignature);
			checkSinglePathRole("overwrite", getValueFromSettings("pathsAllowedToBeOverwritten"),
					isolateParameter(parameters, 1), false, methodToCheck, studentCalledMethod, fullMethodSignature);
			checkNameAddsNoAccess(isolateParameter(parameters, 0), isolateParameter(parameters, 1), methodToCheck,
					studentCalledMethod, fullMethodSignature);
			return true;
		}
		return false;
	}

	/**
	 * Where a symbolic link's target lies, as the operating system reads it: a
	 * relative target from the link's folder, the working directory for a bare
	 * name, walked as {@link #resolveInSystemOrder} walks it.
	 *
	 * @param link   the link's path, as passed
	 * @param target the target, a trusted path
	 * @return the target's real place, or {@code null} when it cannot be told
	 */
	@Nullable
	private static Path linkTargetAsTheSystemReadsIt(@Nullable Object link, @Nonnull Object target) {
		requireTrustedRuntimeType(target);
		Path targetPath = (Path) target;
		if (targetPath.isAbsolute()) {
			return resolveInSystemOrder(targetPath);
		}
		@Nullable
		Path folder = null;
		if (link instanceof Path) {
			requireTrustedRuntimeType(link);
			folder = ((Path) link).toAbsolutePath().getParent();
		}
		return resolveInSystemOrder((folder == null ? Path.of("").toAbsolutePath() : folder).resolve(targetPath));
	}

	/**
	 * Where a path lies as the operating system walks it: name by name from its
	 * root, so a link is followed before a later {@code ..} applies. Names from the
	 * first missing one on are kept as written.
	 *
	 * @param absolute the absolute path, not normalised
	 * @return the real place, or {@code null} for a loop of links, an unreadable
	 *         name or a {@code ..} after a missing name
	 */
	@Nullable
	private static Path resolveInSystemOrder(@Nonnull Path absolute) {
		return walkInSystemOrder(absolute, false);
	}

	/**
	 * Where a path lies, walked as {@link #resolveInSystemOrder} walks it, but with
	 * no {@code ..} on the way: Windows applies {@code ..} before it follows the
	 * links before it, other systems after, so a path with one cannot be told.
	 *
	 * @param absolute the absolute path, not normalised
	 * @return the real place, or {@code null} where {@link #resolveInSystemOrder}
	 *         gives none or a {@code ..} comes on the way
	 */
	@Nullable
	private static Path resolveWithoutParentSteps(@Nonnull Path absolute) {
		return walkInSystemOrder(absolute, true);
	}

	/**
	 * Walks a path name by name, see {@link #resolveInSystemOrder}.
	 *
	 * @param absolute          the absolute path, not normalised
	 * @param refuseParentSteps whether a {@code ..} on the way gives {@code null}
	 * @return the real place, or {@code null}
	 */
	@Nullable
	private static Path walkInSystemOrder(@Nonnull Path absolute, boolean refuseParentSteps) {
		@Nullable
		Path current = absolute.getRoot();
		List<Path> pending = namesOf(absolute);
		boolean missing = false;
		int hops = 0;
		try {
			while (current != null && !pending.isEmpty()) {
				String name = pending.remove(0).toString();
				Path next = current.resolve(name);
				if ("..".equals(name)) {
					current = missing || refuseParentSteps ? null : parentOrRoot(current);
				} else if (".".equals(name)) {
					continue;
				} else if (missing || isSurelyMissing(next)) {
					missing = true;
					current = next;
				} else if (Files.isSymbolicLink(next)) {
					hops++;
					current = hops > MAX_LINK_HOPS ? null : followStoredLink(current, next, pending);
				} else {
					current = next.toRealPath();
				}
			}
			return current;
		} catch (IOException | SecurityException | UnsupportedOperationException unreadable) {
			return null;
		}
	}

	/**
	 * Tells whether a name surely does not exist. A name whose existence cannot be
	 * told, as in a folder that may not be searched, is not missing.
	 *
	 * @param path the path to the name
	 * @return true if it does not exist
	 * @throws IOException if its existence cannot be told
	 */
	private static boolean isSurelyMissing(@Nonnull Path path) throws IOException {
		try {
			Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
			return false;
		} catch (NoSuchFileException absent) {
			return true;
		}
	}

	/**
	 * Puts the names a link stores in front of the names still to walk.
	 *
	 * @param folder  the real folder holding the link
	 * @param link    the link
	 * @param pending the names still to walk
	 * @return where the walk goes on: the link's folder, or the root of an absolute
	 *         link
	 * @throws IOException if the link cannot be read
	 */
	@Nullable
	private static Path followStoredLink(@Nonnull Path folder, @Nonnull Path link, @Nonnull List<Path> pending)
			throws IOException {
		Path stored = Files.readSymbolicLink(link);
		pending.addAll(0, namesOf(stored));
		return stored.isAbsolute() ? stored.getRoot() : folder;
	}

	/**
	 * The names of a path, in order, without its root.
	 *
	 * @param path the path
	 * @return its names
	 */
	@Nonnull
	private static List<Path> namesOf(@Nonnull Path path) {
		List<Path> names = new ArrayList<>();
		for (int i = 0; i < path.getNameCount(); i++) {
			names.add(path.getName(i));
		}
		return names;
	}

	/**
	 * A path's parent, or the path itself at its root, as {@code ..} at the root
	 * stays there.
	 *
	 * @param path the path
	 * @return its parent or itself
	 */
	@Nonnull
	private static Path parentOrRoot(@Nonnull Path path) {
		@Nullable
		Path parent = path.getParent();
		return parent == null ? path : parent;
	}

	/**
	 * Refuses a new name for a file, by a hard link or a move, that may be read or
	 * run where the file may not, since both names reach the same file.
	 *
	 * @param newName             the new name
	 * @param original            the file, as given for a hard link, through
	 *                            {@link #movedEntry} for a move
	 * @param methodToCheck       named in a refusal
	 * @param studentCalledMethod the student method
	 * @param fullMethodSignature the signature
	 * @throws SecurityException if refused
	 */
	private static void checkNameAddsNoAccess(@Nonnull Object[] newName, @Nonnull Object[] original,
			@Nonnull String methodToCheck, @Nullable String studentCalledMethod, @Nonnull String fullMethodSignature) {
		for (String[] access : new String[][] { { "read", "pathsAllowedToBeRead" },
				{ "execute", "pathsAllowedToBeExecuted" } }) {
			if (checkIfVariableCriteriaIsViolated(asEntries(newName), getValueFromSettings(access[1]),
					IgnoreValues.NONE, true) == null) {
				checkSinglePathRole(access[0], getValueFromSettings(access[1]), original, false, methodToCheck,
						studentCalledMethod, fullMethodSignature);
			}
		}
	}

	/**
	 * Refuses a move whose destination may be read or run where the moved file may
	 * not.
	 *
	 * @param action              the action
	 * @param declaringTypeName   the class
	 * @param methodName          the method
	 * @param parameters          the arguments
	 * @param instance            the moved file for renameTo
	 * @param methodToCheck       named in a refusal
	 * @param studentCalledMethod the student method
	 * @param fullMethodSignature the signature
	 */
	private static void checkMoveAddsNoAccess(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nullable Object instance,
			@Nonnull String methodToCheck, @Nullable String studentCalledMethod, @Nonnull String fullMethodSignature) {
		if (!"overwrite".equals(action)) {
			return;
		}
		boolean secureDirectory = instance instanceof java.nio.file.SecureDirectoryStream;
		if ("move".equals(methodName) && (secureDirectory || isFilesOrProvider(declaringTypeName, instance))) {
			if (secureDirectory) {
				refuseRelativeNamesThatMayAddAccess(parameters, methodToCheck, studentCalledMethod,
						fullMethodSignature);
			}
			Object[] moved = isolateParameter(parameters, 0);
			Object[] newName = isolateParameter(parameters, secureDirectory ? 2 : 1);
			checkNameAddsNoAccess(newName, movedEntry(moved), methodToCheck, studentCalledMethod, fullMethodSignature);
			checkMovedFolderAddsNoAccess(newName, moved, methodToCheck, studentCalledMethod, fullMethodSignature);
		} else if ("renameTo".equals(methodName) && "java.io.File".equals(declaringTypeName) && instance != null) {
			checkNameAddsNoAccess(isolateParameter(parameters, 0), movedEntry(new Object[] { instance }), methodToCheck,
					studentCalledMethod, fullMethodSignature);
			checkMovedFolderAddsNoAccess(isolateParameter(parameters, 0), new Object[] { instance }, methodToCheck,
					studentCalledMethod, fullMethodSignature);
		}
	}

	/**
	 * Refuses a move of a secure directory stream between relative names where the
	 * policy lets some files be read or run, but not all, since Ares cannot see
	 * whether the new name then adds that access.
	 *
	 * @param parameters          the arguments
	 * @param methodToCheck       named in a refusal
	 * @param studentCalledMethod the student method
	 * @param fullMethodSignature the signature
	 * @throws SecurityException if refused
	 */
	private static void refuseRelativeNamesThatMayAddAccess(@Nullable Object[] parameters,
			@Nonnull String methodToCheck, @Nullable String studentCalledMethod, @Nonnull String fullMethodSignature) {
		refuseRelativeSecureDirectoryPaths("overwrite", parameters, methodToCheck, studentCalledMethod,
				fullMethodSignature);
		for (String action : new String[] { "read", "execute" }) {
			@Nullable
			String[] allowedPaths = getValueFromSettings(settingKeyOf(action));
			if (allowedPaths != null && allowedPaths.length > 0) {
				refuseRelativeSecureDirectoryPaths(action, parameters, methodToCheck, studentCalledMethod,
						fullMethodSignature);
			}
		}
	}

	/**
	 * Refuses moving a folder onto a place where a permission names something
	 * inside it, unless the file that lands there may already be read or run at its
	 * old place. A file the folder surely does not hold adds no access and is not
	 * checked; one whose presence cannot be told, as in a folder that may not be
	 * searched, is checked as if it were there.
	 *
	 * @param newName             the new name
	 * @param original            the folder
	 * @param methodToCheck       named in a refusal
	 * @param studentCalledMethod the student method
	 * @param fullMethodSignature the signature
	 * @throws SecurityException if refused
	 */
	private static void checkMovedFolderAddsNoAccess(@Nonnull Object[] newName, @Nonnull Object[] original,
			@Nonnull String methodToCheck, @Nullable String studentCalledMethod, @Nonnull String fullMethodSignature) {
		@Nullable
		Path folder = original.length == 0 ? null : variableToPath(original[0], true);
		@Nullable
		Path destination = newName.length == 0 ? null : variableToPath(newName[0], true);
		if (folder == null || destination == null || !Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
			return;
		}
		@Nullable
		Path place = entryPlace(destination);
		for (String[] access : new String[][] { { "read", "pathsAllowedToBeRead" },
				{ "execute", "pathsAllowedToBeExecuted" } }) {
			for (Path inside : grantsInside(place, getValueFromSettings(access[1]))) {
				Path source = folder.resolve(place.relativize(inside).toString());
				if (!Files.notExists(source, LinkOption.NOFOLLOW_LINKS)) {
					checkSinglePathRole(access[0], getValueFromSettings(access[1]), movedEntry(new Object[] { source }),
							false, methodToCheck, studentCalledMethod, fullMethodSignature);
				}
			}
		}
	}

	/**
	 * The pinned permissions that name something strictly inside a place.
	 *
	 * @param place  the place, or {@code null} when it cannot be told
	 * @param grants the pinned permissions, or {@code null}
	 * @return those inside the place
	 */
	@Nonnull
	private static List<Path> grantsInside(@Nullable Path place, @Nullable String[] grants) {
		List<Path> inside = new ArrayList<>();
		if (place == null || grants == null) {
			return inside;
		}
		for (String grant : grants) {
			@Nullable
			Path granted = grant == null || "*".equals(grant) ? null : variableToPath(grant, true);
			if (granted != null && granted.startsWith(place) && !granted.equals(place)) {
				inside.add(granted);
			}
		}
		return inside;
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
	 * Returns the parameter types named in a method's signature as the advice
	 * renders it, such as {@code (java.nio.file.Path,[Ljava.nio.file.OpenOption;)},
	 * or none for a signature of any other shape.
	 *
	 * @param methodSignature the signature
	 * @return the type names
	 */
	@Nonnull
	private static String[] parameterTypeNames(@Nullable String methodSignature) {
		int end = methodSignature == null ? -1 : methodSignature.indexOf(')');
		if (end < 1 || methodSignature.charAt(0) != '(' || end == 1) {
			return new String[0];
		}
		return methodSignature.substring(1, end).split(",", -1);
	}

	/**
	 * Derives the file actions to check for one call: options where a method takes
	 * them, the mode for {@code RandomAccessFile}, the pointcut's action otherwise.
	 * Opening for writing yields {@link #WRITE_ACTION}.
	 *
	 * @param defaultAction     the pointcut's action
	 * @param declaringTypeName the method's class
	 * @param methodName        the method
	 * @param parameters        the arguments
	 * @param parameterTypes    their declared types, as the JVM names them
	 * @param instance          the receiver, or {@code null}
	 * @return each action, with whether a missing path is checked
	 */
	private static List<Map.Entry<String, Boolean>> deriveActionChecks(@Nonnull String defaultAction,
			@Nonnull String declaringTypeName, @Nonnull String methodName, @Nullable Object[] parameters,
			@Nonnull String[] parameterTypes, @Nullable Object instance) {
		if ("newFileSystem".equals(methodName)) {
			FileTarget archive = variableToTarget(parameterAt(parameters, 0), true);
			return archive == null || Files.exists(archive.path(), LinkOption.NOFOLLOW_LINKS)
					? List.of(Map.entry("read", false))
					: List.of(Map.entry("create", true), Map.entry("read", true));
		}
		FileChannel.MapMode mapMode = extractMapMode(parameters);
		if (mapMode != null) {
			return List.of(Map.entry("READ_ONLY".equals(mapMode.toString()) ? "read" : "overwrite", false));
		}
		String methodKey = openingMethodKey(declaringTypeName, methodName, instance);
		Set<StandardOpenOption> options = extractStandardOpenOptions(parameters, methodName, parameterTypes);
		if (WRITE_OPENING_METHODS.contains(methodKey) || CHANNEL_OPENING_METHODS.contains(methodKey)) {
			return openOptionActions(effectiveOpenOptions(methodKey, options));
		}
		if (isAmong(NAMED_FOLDER_WRITERS, methodKey, methodName, instance)) {
			return folderWritingActions(options);
		}
		List<Map.Entry<String, Boolean>> optionActions = openOptionActions(options);
		if (!optionActions.isEmpty()) {
			return optionActions;
		}
		if (REDIRECT_TARGET_METHODS.contains(methodKey)
				|| isAmong(NAMED_FILE_WRITERS, methodKey, methodName, instance)) {
			return List.of(Map.entry(WRITE_ACTION, true));
		}
		if (READ_WRITE_OPENING_METHODS.contains(methodKey) && parameters != null && parameters.length > 0
				&& parameters[0] instanceof File) {
			return readWriteOpeningActions(parameters[0]);
		}
		if ("java.io.RandomAccessFile".equals(declaringTypeName)) {
			List<Map.Entry<String, Boolean>> modeActions = getRandomAccessFileModeActions(parameters);
			if (modeActions != null) {
				return modeActions;
			}
		} else if ("<init>".equals(methodName) && WRITE_OPENING_CONSTRUCTORS.contains(declaringTypeName)) {
			return List.of(Map.entry(WRITE_ACTION, true));
		}
		return List.of(Map.entry(defaultAction, shouldAllowNonExistingByDefault(defaultAction)));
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
	 * The names of the methods that open a file with their options as a set, given
	 * as their second argument: the provider's, the secure directory stream's, and
	 * those of {@code Files}, {@code FileChannel} and
	 * {@code AsynchronousFileChannel}.
	 */
	@Nonnull
	private static final Set<String> OPTION_SET_OPENING_NAMES = Set.of("newByteChannel", "newFileChannel",
			"newAsynchronousFileChannel", "open");

	/**
	 * The declared types, as the JVM names them, of a parameter that holds open
	 * options as an array.
	 */
	@Nonnull
	private static final Set<String> OPTION_ARRAY_TYPES = Set.of("[Ljava.nio.file.OpenOption;",
			"[Ljava.nio.file.StandardOpenOption;", "[Ljava.nio.file.LinkOption;");

	/**
	 * Collects the standard open options of a call from its option parameter alone:
	 * an array of options, or the option set of an opening. No other argument is
	 * read, so the check walks no collection the code made, such as the lines of
	 * {@code Files.write}.
	 *
	 * @param parameters     the call arguments
	 * @param methodName     the called method
	 * @param parameterTypes the declared parameter types, as the JVM names them
	 * @return the standard options found, empty if none
	 */
	private static Set<StandardOpenOption> extractStandardOpenOptions(@Nullable Object[] parameters,
			@Nonnull String methodName, @Nonnull String[] parameterTypes) {
		EnumSet<StandardOpenOption> collectedOptions = EnumSet.noneOf(StandardOpenOption.class);
		if (parameters == null) {
			return collectedOptions;
		}
		for (int i = 0; i < parameters.length && i < parameterTypes.length; i++) {
			if (OPTION_ARRAY_TYPES.contains(parameterTypes[i]) && parameters[i] instanceof Object[] array) {
				addStandardOpenOptions(Arrays.asList(array), collectedOptions);
			} else if (i == 1 && "java.util.Set".equals(parameterTypes[i])
					&& OPTION_SET_OPENING_NAMES.contains(methodName)) {
				addStandardOpenOptions(optionSetToRead(parameters[i]), collectedOptions);
			}
		}
		return collectedOptions;
	}

	/**
	 * Returns the option set of an opening if walking it runs no code of the
	 * supervised code: a set of exactly the class {@code HashSet}, as the copy Ares
	 * hands the JDK is, or an {@code EnumSet}. Any other set means an opening whose
	 * options were not copied, and is refused.
	 *
	 * @param options the option set, or {@code null}
	 * @return the set, or an empty list for {@code null}
	 * @throws SecurityException for any other set
	 */
	@Nonnull
	private static Iterable<?> optionSetToRead(@Nullable Object options) {
		if (options == null) {
			return List.of();
		}
		if (options.getClass() == HashSet.class || options instanceof EnumSet<?>) {
			return (Set<?>) options;
		}
		throw new SecurityException(localize("security.advice.file.system.unknown.action", "option set"));
	}

	/**
	 * Adds the elements that are standard open options, without looking into any
	 * other element.
	 *
	 * @param options the elements
	 * @param target  the set the options are added to
	 */
	private static void addStandardOpenOptions(@Nonnull Iterable<?> options,
			@Nonnull EnumSet<StandardOpenOption> target) {
		for (Object option : options) {
			if (option instanceof StandardOpenOption standardOption) {
				target.add(standardOption);
			}
		}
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
	 * Tells whether a path lies at or below a directory, comparing whole path
	 * elements, so {@code /opt/jdk-17-evil} is not below {@code /opt/jdk-17}. A
	 * path without {@code ..} is compared as written; one with {@code ..} where the
	 * file system takes it, with links followed on both sides.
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
	 * {@code Files.createTempFile} without a directory, in {@code Files} or in the
	 * provider below it. A temp directory does not count, and any student code
	 * between that JDK code and this check, such as a file attribute's method,
	 * makes it student access.
	 *
	 * @param action            the file-system action being checked
	 * @param declaringTypeName the class of the intercepted method
	 * @param methodName        the intercepted method
	 * @param instance          the receiver, or {@code null} for a static call
	 * @param path              the path being created
	 * @return {@code true} only for that inner step
	 */
	private static boolean isJdkTempFileCreation(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object instance, @Nullable String path) {
		boolean filesOrProvider = "java.nio.file.Files".equals(declaringTypeName)
				|| isFileSystemProviderCall(declaringTypeName, instance);
		if (!("create".equals(action) || "overwrite".equals(action)) || path == null || !filesOrProvider
				|| !JDK_TEMP_FILE_STEPS.contains(methodName)) {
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
	 * once the directory part, as given, is resolved to its real location, with
	 * links followed before any {@code ..}. Any failure counts as "not inside".
	 *
	 * @param path      the path to test
	 * @param directory the directory, already resolved to its real location
	 * @return {@code true} if the path's parent is exactly that directory
	 */
	private static boolean isDirectlyInside(@Nonnull String path, @Nonnull String directory) {
		try {
			@Nullable
			Path parent = Path.of(path).toAbsolutePath().getParent();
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
		final String[] allowedPaths = isWriteThroughOpenFile(action, instance) ? pathsAllowedForWriteThrough(instance)
				: getValueFromSettings(switch (action) {
				case "read" -> "pathsAllowedToBeRead";
				case "overwrite" -> "pathsAllowedToBeOverwritten";
				case "create" -> "pathsAllowedToBeCreated";
				case "execute" -> "pathsAllowedToBeExecuted";
				case "delete" -> "pathsAllowedToBeDeleted";
				default -> throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
				});
		boolean noAllowRuleConfigured = allowedPaths == null || allowedPaths.length == 0;
		if (instance instanceof java.nio.file.SecureDirectoryStream) {
			refuseRelativeSecureDirectoryPaths(action, parameters, fileSystemMethodToCheck, studentCalledMethod,
					fullMethodSignature);
		}
		@Nullable
		final String[] namedLinks = namedLinksOf(action, allowedPaths);
		if (isPreferencesBackingStore(declaringTypeName) && !allowsAllPaths(allowedPaths)) {
			throw AresSecurityViolation.create("file", action, PREFERENCES_BACKING_STORE,
					localize("security.advice.illegal.file.execution", fileSystemMethodToCheck, localizeAction(action),
							PREFERENCES_BACKING_STORE,
							describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
							buildDenialReason("file", action, noAllowRuleConfigured)));
		}
		if (isPreferencesBackingStore(declaringTypeName)) {
			return;
		}
		@Nullable
		String pathIllegallyInteractedThroughParameter = (parameters == null || parameters.length == 0) ? null
				: checkValuesOfAction(actsOnEntries(action, declaringTypeName, methodName, parameters, instance),
						namedLinks, parameters, allowedPaths,
						parameterIgnoreValues(declaringTypeName + "." + methodName, methodName, parameters, instance),
						allowNonExistingPathsToBeConsidered);
		String messageAction = action;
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
			boolean isJdkTempFileCreation = isJdkTempFileCreation(action, declaringTypeName, methodName, instance,
					pathIllegallyInteractedThroughParameter);
			if (!isClassLoaderAccess && !isSystemJarRead && !isExemptSystemFileAccess && !isJarResourceRead
					&& !isEntropySourceRead && !isJdkTempFileCreation
					&& !isJdkMimeTableRead(action, pathIllegallyInteractedThroughParameter)) {
				throw AresSecurityViolation.create("file", action, pathIllegallyInteractedThroughParameter,
						localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
								localizeAction(messageAction), shownPath(pathIllegallyInteractedThroughParameter),
								describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
								fileDenialReason(action, noAllowRuleConfigured, fullMethodSignature)));
			}
		}
		@Nullable
		String pathIllegallyInteractedThroughReceiver = instance == null ? null
				: checkValuesOfAction(actsOnEntries(action, declaringTypeName, methodName, parameters, instance),
						namedLinks, new Object[] { instance }, allowedPaths, IgnoreValues.NONE,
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
			if (!isInternalAllowed && isJdkMimeTableRead(action, pathIllegallyInteractedThroughReceiver)) {
				isInternalAllowed = true;
			}

			if (!isInternalAllowed) {
				throw AresSecurityViolation.create("file", action, pathIllegallyInteractedThroughReceiver,
						localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
								localizeAction(messageAction), shownPath(pathIllegallyInteractedThroughReceiver),
								describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
								buildDenialReason("file", action, noAllowRuleConfigured)));
			}
		}
		@Nullable
		String pathIllegallyInteractedThroughAttribute = (attributes == null || attributes.length == 0) ? null
				: checkValuesOfAction(actsOnEntries(action, declaringTypeName, methodName, parameters, instance),
						namedLinks, attributes, allowedPaths, FILE_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT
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
			if (!isInternalAllowed && isJdkMimeTableRead(action, pathIllegallyInteractedThroughAttribute)) {
				isInternalAllowed = true;
			}

			if (!isInternalAllowed) {
				throw AresSecurityViolation.create("file", action, pathIllegallyInteractedThroughAttribute,
						localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
								localizeAction(messageAction), shownPath(pathIllegallyInteractedThroughAttribute),
								describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
								buildDenialReason("file", action, noAllowRuleConfigured)));
			}
		}
	}

	/**
	 * The parsers whose text argument is an address, such as {@code file:/a.xml},
	 * and not the plain name of a file.
	 */
	@Nonnull
	private static final Set<String> ADDRESS_READERS = Set.of("javax.xml.parsers.DocumentBuilder",
			"javax.xml.parsers.SAXParser");

	/**
	 * Returns the arguments of a call with an address in place of the text that
	 * holds it, where an XML parser is given the address as text. Any other call
	 * keeps its arguments.
	 *
	 * @param methodName the called method's name
	 * @param parameters the call arguments
	 * @param instance   the receiver, or {@code null}
	 * @return the arguments to check
	 */
	@Nullable
	private static Object[] withTextAsAddress(@Nonnull String methodName, @Nullable Object[] parameters,
			@Nullable Object instance) {
		if (!"parse".equals(methodName) || instance == null
				|| !(parameterAt(parameters, 0) instanceof String address)) {
			return parameters;
		}
		@Nullable
		String parser = classSharingArgumentRules(instance.getClass());
		if (parser == null || !ADDRESS_READERS.contains(parser)) {
			return parameters;
		}
		Object[] converted = parameters.clone();
		converted[0] = addressIn(address);
		return converted;
	}

	/**
	 * Reads a text as an XML parser does: a {@code file:} address names that file.
	 * One Ares cannot read gets a NUL character, which no path can hold, so it
	 * stays an unreadable name and needs the rule for every path. A network address
	 * that is no valid file name is no file. Any other text stays as it is.
	 *
	 * @param text the text, as given to the parser
	 * @return the address, or the text, with a NUL character if it is unreadable
	 */
	@Nonnull
	private static Object addressIn(@Nonnull String text) {
		boolean onTheNetwork = text.matches("(?is)(https?|ftp):.*") && unreadableName(text, true) != null;
		boolean namesAFile = text.matches("(?is)[\\x00-\\x20]*(url:)?file:.*");
		if (!onTheNetwork && !namesAFile) {
			return text;
		}
		try {
			return namesAFile ? fileAddressIn(text) : new URI(text.replace(" ", "%20"));
		} catch (MalformedURLException | URISyntaxException unreadable) {
			return text + "\0";
		}
	}

	/**
	 * Reads a {@code file:} address from a text as the JDK does, which skips blanks
	 * and {@code url:} in front. Whether a blank at the end belongs to the name
	 * depends on the rest of the text, so Ares does not read such a text.
	 *
	 * @param text the text
	 * @return the address
	 * @throws MalformedURLException if Ares cannot read it
	 */
	@Nonnull
	private static URL fileAddressIn(@Nonnull String text) throws MalformedURLException {
		if (text.charAt(text.length() - 1) <= ' ') {
			throw new MalformedURLException(text);
		}
		return new URL(text);
	}

	/**
	 * Writes a refused value as text for a message. A URL is written from its
	 * parts, since its own text comes from its handler, which the code under test
	 * may have made and which would run unchecked here.
	 *
	 * @param value the value
	 * @return the text
	 */
	@Nonnull
	private static String shownText(@Nullable Object value) {
		return value instanceof URL url ? url.getProtocol() + ":" + url.getPath() : String.valueOf(value);
	}

	/**
	 * Finds a name that Java cannot turn into a path, such as one with a NUL
	 * character, or on Windows one with a second colon. The system may still open a
	 * file under it, so it must not count as naming no file.
	 *
	 * @param value       the value, or an array or list of values
	 * @param textIsAName whether a text among them names a file
	 * @return the first such name, or {@code null} for none
	 */
	@Nullable
	private static String unreadableName(@Nullable Object value, boolean textIsAName) {
		if (value instanceof Object[] values) {
			return firstUnreadableName(Arrays.asList(values), textIsAName);
		}
		if (value instanceof List<?> values) {
			requireTrustedRuntimeType(values);
			return firstUnreadableName(values, textIsAName);
		}
		if (value instanceof String text && (!textIsAName || text.isEmpty())) {
			return null;
		}
		try {
			givenPathOf(value);
			return null;
		} catch (IllegalArgumentException | URISyntaxException unreadable) {
			return shownText(value);
		}
	}

	/**
	 * Finds the first name among several that {@link #unreadableName} finds.
	 *
	 * @param values      the values
	 * @param textIsAName whether a text among them names a file
	 * @return that name, or {@code null} for none
	 */
	@Nullable
	private static String firstUnreadableName(@Nonnull List<?> values, boolean textIsAName) {
		for (Object value : values) {
			@Nullable
			String name = unreadableName(value, textIsAName);
			if (name != null) {
				return name;
			}
		}
		return null;
	}

	/**
	 * Returns the actions a call on an unreadable name needs. Ares cannot tell
	 * whether the file exists, so a write needs both overwrite and create.
	 *
	 * @param effectiveActions the actions derived for the call
	 * @return the actions, each once
	 */
	@Nonnull
	private static List<String> actionsOnAnUnreadableName(@Nonnull List<Map.Entry<String, Boolean>> effectiveActions) {
		return effectiveActions.stream().map(Map.Entry::getKey)
				.flatMap(action -> WRITE_ACTION.equals(action) || "overwrite".equals(action)
						? java.util.stream.Stream.of("overwrite", "create")
						: java.util.stream.Stream.of(action))
				.distinct().toList();
	}

	/**
	 * Writes a name for a message on one line, with a code in place of each control
	 * character and line break.
	 *
	 * @param name the name
	 * @return the name to show
	 */
	@Nonnull
	private static String shownOnOneLine(@Nonnull String name) {
		StringBuilder shown = new StringBuilder();
		for (char character : name.toCharArray()) {
			if (Character.isISOControl(character) || character == '\u2028' || character == '\u2029') {
				shown.append(String.format("\\u%04x", (int) character));
			} else {
				shown.append(character);
			}
		}
		return shown.toString();
	}

	/**
	 * Tells whether a text given to a call can name a file. The name of a resource
	 * and the parts of a temporary file's name are none, nor is a text given to a
	 * constructor outside the JDK: the JDK constructor that opens the file is
	 * checked itself.
	 *
	 * @param declaringTypeName the method's class
	 * @param methodName        the method
	 * @return whether it can
	 */
	private static boolean takesTextAsAFileName(@Nonnull String declaringTypeName, @Nonnull String methodName) {
		if ("<init>".equals(methodName)) {
			return declaringTypeName.startsWith("java.") || declaringTypeName.startsWith("javax.");
		}
		return !"getResourceAsStream".equals(methodName) && !isTempFileCreation(declaringTypeName, methodName);
	}

	/**
	 * Refuses a call on a name that is no path, unless each action is allowed for
	 * every path.
	 *
	 * @param effectiveActions    its actions
	 * @param declaringTypeName   the class
	 * @param methodName          the method
	 * @param parameters          the arguments
	 * @param instance            the receiver, or {@code null}
	 * @param methodToCheck       named if refused
	 * @param studentCalledMethod the student method
	 * @param fullMethodSignature the signature
	 * @throws SecurityException if refused
	 */
	private static void refuseUnreadableNames(@Nonnull List<Map.Entry<String, Boolean>> effectiveActions,
			@Nonnull String declaringTypeName, @Nonnull String methodName, @Nullable Object[] parameters,
			@Nullable Object instance, @Nonnull String methodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature) {
		if (isPreferencesBackingStore(declaringTypeName)) {
			return;
		}
		@Nullable
		String name = unreadableName(instance, true);
		if (name == null && parameters != null && parameters.length > 0) {
			name = unreadableName(filterVariables(parameters,
					parameterIgnoreValues(declaringTypeName + "." + methodName, methodName, parameters, instance)),
					takesTextAsAFileName(declaringTypeName, methodName));
		}
		if (name == null) {
			return;
		}
		for (String action : actionsOnAnUnreadableName(effectiveActions)) {
			refuseUnreadableName(action, name, getValueFromSettings(settingKeyOf(action)), methodToCheck,
					studentCalledMethod, fullMethodSignature);
		}
	}

	/**
	 * Refuses one action on an unreadable name, unless the action is allowed for
	 * every path.
	 *
	 * @param action              the action
	 * @param name                the name
	 * @param allowedPaths        the allowed paths, or {@code null}
	 * @param methodToCheck       named in a refusal
	 * @param studentCalledMethod the student method
	 * @param fullMethodSignature the signature
	 * @throws SecurityException if refused
	 */
	private static void refuseUnreadableName(@Nonnull String action, @Nonnull String name,
			@Nullable String[] allowedPaths, @Nonnull String methodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature) {
		if (allowsAllPaths(allowedPaths)) {
			return;
		}
		throw AresSecurityViolation.create("file", action, name,
				localize("security.advice.illegal.file.execution", methodToCheck, localizeAction(action),
						shownOnOneLine(name),
						describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
						buildDenialReason("file", action, allowedPaths == null || allowedPaths.length == 0)));
	}

	/**
	 * The settings holding the paths each file rule permits. A question about a
	 * file is permitted below any of them, whichever action the rule permits.
	 */
	@Nonnull
	private static final List<String> FILE_RULE_SETTINGS = List.of("pathsAllowedToBeRead",
			"pathsAllowedToBeOverwritten", "pathsAllowedToBeCreated", "pathsAllowedToBeExecuted",
			"pathsAllowedToBeDeleted");

	/**
	 * The step of the JDK that reads its own catalogue of XML document types, from
	 * Java 23 on, when a parser first meets a document type. Its address is fixed.
	 */
	@Nonnull
	private static final Set<String> XML_CATALOG_LOADERS = Set
			.of("jdk.xml.internal.JdkXmlConfig$CatalogHolder.<clinit>");

	/**
	 * The JDK method that reads the table of file types behind
	 * {@code Files.probeContentType}.
	 */
	@Nonnull
	private static final Set<String> MIME_TABLE_READERS = Set.of("sun.nio.fs.MimeTypesFileTypeDetector.loadMimeTypes");

	/**
	 * Tells whether the JDK reads its own table of file types, such as
	 * {@code ~/.mime.types}, to answer {@code Files.probeContentType}. The JDK
	 * fixes that path when it starts; the student code learns only which type a
	 * file ending stands for.
	 *
	 * @param action the action
	 * @param path   the path read
	 * @return whether this is that read
	 */
	private static boolean isJdkMimeTableRead(@Nonnull String action, @Nonnull String path) {
		return "read".equals(action) && path.endsWith("mime.types")
				&& isJdkMethodActingWithoutStudentCode(getValueFromSettings("restrictedPackage"), MIME_TABLE_READERS);
	}

	/**
	 * The JDK methods that ask about the folders above the one they create.
	 */
	@Nonnull
	private static final Set<String> CREATE_DIRECTORIES_METHODS = Set.of("java.nio.file.Files.createDirectories",
			"java.io.File.mkdirs");

	/**
	 * The JDK methods that look for a class to load it. While one of them runs, the
	 * JVM asks whether class files and archives exist.
	 */
	@Nonnull
	private static final Set<String> CLASS_LOADING_METHODS = Set.of("java.lang.ClassLoader.loadClass",
			"jdk.internal.loader.BuiltinClassLoader.loadClassOrNull",
			"jdk.internal.loader.BuiltinClassLoader.findClassOnClassPathOrNull");

	/**
	 * The JDK methods that look a file up on the application's class path, for one
	 * hit or for all. Only the JDK's own class loaders run them, so a class loader
	 * the code builds for another folder does not count.
	 */
	@Nonnull
	private static final Set<String> CLASS_PATH_LOOKUPS = Set.of(
			"jdk.internal.loader.BuiltinClassLoader.findResourceOnClassPath",
			"jdk.internal.loader.BuiltinClassLoader$1.hasNext");

	/**
	 * The JDK method that asks on Linux whether the JDK has stored its list of
	 * fonts, when a program draws or measures text for the first time.
	 */
	@Nonnull
	private static final Set<String> FONT_LIST_READERS = Set.of("sun.font.FcFontConfiguration.readFcInfo");

	/**
	 * The JDK method that looks for the file of a colour profile.
	 */
	@Nonnull
	private static final Set<String> COLOUR_PROFILE_FINDERS = Set.of("java.awt.color.ICC_Profile.getProfileFile");

	/**
	 * The names of the colour profiles the JDK holds itself.
	 */
	@Nonnull
	private static final Set<String> COLOUR_PROFILES = Set.of("CIEXYZ.pf", "GRAY.pf", "LINEAR_RGB.pf", "PYCC.pf",
			"sRGB.pf");

	/**
	 * The folder in which the JDK stores its list of fonts, taken when this class
	 * loads, before student code runs, so changing {@code user.home} later does not
	 * move it.
	 */
	@Nonnull
	private static final String TRUSTED_FONT_LIST_FOLDER = System.getProperty("user.home", "") + "/.java/fonts";

	/**
	 * Collects every path any file rule of the policy names.
	 *
	 * @return the paths, empty when the policy has no file rule
	 */
	@Nonnull
	private static String[] inspectablePaths() {
		List<String> paths = new ArrayList<>();
		for (String setting : FILE_RULE_SETTINGS) {
			@Nullable
			String[] permitted = getValueFromSettings(setting);
			if (permitted != null) {
				Collections.addAll(paths, permitted);
			}
		}
		return paths.toArray(new String[0]);
	}

	/**
	 * Checks a question about a file, such as whether it exists, against every path
	 * a file rule names. Each argument and the receiver are checked on their own,
	 * so a permitted one cannot hide a forbidden one, and a path inside an open
	 * archive by the archive. A question another Ares check asks is not judged at
	 * all, so a rule entry that names no valid path cannot replace that check's own
	 * answer.
	 *
	 * @param declaringTypeName       the class
	 * @param methodName              the method
	 * @param parameters              the arguments
	 * @param instance                the receiver
	 * @param restrictedPackage       the student package
	 * @param fileSystemMethodToCheck the student method
	 * @param studentCalledMethod     its callee
	 * @param fullMethodSignature     the signature
	 */
	private static void checkInspection(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nullable Object instance, @Nonnull String restrictedPackage,
			@Nonnull String fileSystemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature) {
		if (isAnotherAresCheckAsking(restrictedPackage)) {
			return;
		}
		String[] inspectablePaths = inspectablePaths();
		List<Object> observed = new ArrayList<>();
		if (parameters != null) {
			Collections.addAll(observed, filterVariables(parameters,
					parameterIgnoreValues(declaringTypeName + "." + methodName, methodName, parameters, instance)));
		}
		if (instance != null) {
			observed.add(instance);
		}
		for (Object variable : observed) {
			@Nullable
			String name = unreadableName(variable, true);
			if (name != null && !isJdkMethodActingWithoutStudentCode(restrictedPackage, CLASS_PATH_LOOKUPS)
					&& !isCheckedFileSystemViewAskingWithoutStudentCode()) {
				refuseUnreadableName("inspect", name, inspectablePaths, fileSystemMethodToCheck, studentCalledMethod,
						fullMethodSignature);
			}
			@Nullable
			Object asked = archiveHolding(variable) == null ? variable : variableToPath(variable, true);
			@Nullable
			String violation = extractViolationPath(asked, inspectablePaths, false);
			if (violation != null && !isExemptInspection(violation, inspectablePaths, restrictedPackage)) {
				throw AresSecurityViolation.create("file", "inspect", violation,
						localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
								localizeAction("inspect"), shownPath(violation),
								describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
								buildDenialReason("file", "inspect", inspectablePaths.length == 0)));
			}
		}
	}

	/**
	 * Tells whether a question about a path no rule names is still allowed: the
	 * JDK's files, Maven archives, a temporary file the JDK makes beside an open
	 * archive, or, with no student code above the JDK, one asked for a checked
	 * {@code FileSystemView} method, a folder above a permitted path being created,
	 * a class file or archive while a class loads or is rewritten, a file looked up
	 * on the class path, the JDK's stored font list, or a step of the JDK's search
	 * for a colour profile.
	 *
	 * @param path              the path asked about
	 * @param inspectablePaths  the paths the rules name
	 * @param restrictedPackage the student package
	 * @return whether it is allowed
	 */
	private static boolean isExemptInspection(@Nonnull String path, @Nonnull String[] inspectablePaths,
			@Nonnull String restrictedPackage) {
		return isPathWithin(path, TRUSTED_JAVA_HOME) || isSystemJarReadExempt(path)
				|| isCheckedFileSystemViewAskingWithoutStudentCode()
				|| isOwnStepOfZipFileSystem() && isChangeableArchive(Path.of(path))
				|| (isStrictAncestorOfAny(path, inspectablePaths)
						&& isJdkMethodActingWithoutStudentCode(restrictedPackage, CREATE_DIRECTORIES_METHODS))
				|| ((path.endsWith(".class") || path.endsWith(".jar"))
						&& (isJdkMethodActingWithoutStudentCode(restrictedPackage, CLASS_LOADING_METHODS)
								|| JavaInstrumentationAdviceAbstractToolbox.isByteBuddyTransformationInProgress()))
				|| isJdkMethodActingWithoutStudentCode(restrictedPackage, CLASS_PATH_LOOKUPS)
				|| (isJdkMethodActingWithoutStudentCode(restrictedPackage, FONT_LIST_READERS)
						&& isStrictAncestorOfAny(TRUSTED_FONT_LIST_FOLDER, new String[] { path }))
				|| (isJdkMethodActingWithoutStudentCode(restrictedPackage, COLOUR_PROFILE_FINDERS)
						&& isStepOfColourProfileSearch(path));
	}

	/**
	 * Tells whether the JDK may look at this path in its search for a colour
	 * profile, first in the working folder and then in the folders of two
	 * properties. It may for a name it holds itself, and where no file lies at this
	 * place but at another one of the search, whose own check then decides. A name
	 * with {@code ..} could ask about any folder, so only one without such parts
	 * may.
	 *
	 * @param path the path asked about
	 * @return whether it may
	 */
	private static boolean isStepOfColourProfileSearch(@Nonnull String path) {
		Path asked = Path.of(path);
		List<Path> profileFolders = foldersOfProperty("java.iccprofile.path");
		List<Path> classPathFolders = foldersOfProperty("java.class.path");
		List<Path> places = new ArrayList<>(List.of(Path.of("").toAbsolutePath()));
		places.addAll(profileFolders);
		places.addAll(classPathFolders);
		for (Path place : places) {
			if (!asked.startsWith(place) || asked.equals(place)) {
				continue;
			}
			Path name = asked.subpath(place.getNameCount(), asked.getNameCount());
			if (COLOUR_PROFILES.contains(name.toString())) {
				return true;
			}
			if (name.equals(name.normalize()) && !name.startsWith("..") && !Files.isRegularFile(asked)
					&& (holdsFile(profileFolders, name, true) || holdsFile(classPathFolders, name, false))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Lists the folders a system property names, without those that are no valid
	 * path.
	 *
	 * @param property the name of the property
	 * @return the absolute paths
	 */
	@Nonnull
	private static List<Path> foldersOfProperty(@Nonnull String property) {
		List<Path> folders = new ArrayList<>();
		for (String folder : System.getProperty(property, "").split(File.pathSeparator)) {
			try {
				if (!folder.isEmpty()) {
					folders.add(Path.of(folder).toAbsolutePath());
				}
			} catch (InvalidPathException invalid) {
				continue;
			}
		}
		return folders;
	}

	/**
	 * Tells whether one of the folders holds a file of this name.
	 *
	 * @param folders     the folders
	 * @param name        the name
	 * @param mustBeBelow whether the file must really lie below its folder, with
	 *                    links followed, as the JDK asks for the folders of
	 *                    {@code java.iccprofile.path}
	 * @return whether there is such a file
	 */
	private static boolean holdsFile(@Nonnull List<Path> folders, @Nonnull Path name, boolean mustBeBelow) {
		for (Path folder : folders) {
			Path file = folder.resolve(name);
			try {
				if (Files.isRegularFile(file) && (!mustBeBelow || file.toRealPath().startsWith(folder.toRealPath()))) {
					return true;
				}
			} catch (IOException unresolvable) {
				continue;
			}
		}
		return false;
	}

	/**
	 * Tells whether a path is a folder above one of the given paths, after links in
	 * both are followed.
	 *
	 * @param path  the path asked about
	 * @param paths the paths a file rule names
	 * @return whether it lies strictly above one of them
	 */
	private static boolean isStrictAncestorOfAny(@Nonnull String path, @Nonnull String[] paths) {
		try {
			@Nullable
			Path candidate = resolveExistingAncestorRealPath(Path.of(path).toAbsolutePath());
			if (candidate == null) {
				return false;
			}
			for (String permitted : paths) {
				@Nullable
				Path permittedPath = variableToPath(permitted, true);
				if (permittedPath == null) {
					continue;
				}
				@Nullable
				Path resolved = resolveExistingAncestorRealPath(permittedPath);
				if (resolved != null && !resolved.equals(candidate) && resolved.startsWith(candidate)) {
					return true;
				}
			}
			return false;
		} catch (InvalidPathException invalid) {
			return false;
		}
	}

	/**
	 * Whether Byte Buddy is reading the bytecode of a class it is instrumenting,
	 * for instance from a JAR on the boot class path, the first time a student
	 * class of another package loads. Refusing that read fails the transformation
	 * and stops all enforcement, and no student code runs inside the transformer.
	 *
	 * @param action the file action being checked
	 * @return {@code true} for such a read
	 */
	private static boolean isTransformerReadingBytecode(@Nonnull String action) {
		return "read".equals(action) && isByteBuddyTransformationInProgress();
	}

	/**
	 * Whether the JDK deletes the socket file of the pipe it builds for a selector
	 * on Windows, with only JDK code between that pipe and this check. The file is
	 * named by the JDK in the temp folder, so the student chooses nothing about it.
	 *
	 * @param action the file-system action
	 * @return whether this is that clean-up
	 */
	private static boolean isJdkPipeSocketCleanUp(@Nonnull String action) {
		return "delete".equals(action) && isJdkPipeSetUpWithoutStudentCode();
	}

	/**
	 * Tells whether the JDK's store for {@code Preferences} on Linux renames its
	 * own file. The call on the store was checked with its own rule already.
	 *
	 * @return {@code true} for such a step
	 */
	private static boolean isStepOfThePreferencesStore() {
		return isOwnStepOfJdkMethod(frame -> isMethod(frame, "java.io.File", "renameTo"),
				frame -> "java.util.prefs.FileSystemPreferences".equals(frame.getClassName()));
	}

	/**
	 * Tells whether a JDK log handler tidies up files of its own: it deletes its
	 * lock file when it is closed, or deletes and renames its numbered files when
	 * it starts the next one. The rules it was opened with allow that. The file
	 * names come from the pattern Ares checked at the opening.
	 *
	 * @param methodName the called method
	 * @param parameters its arguments
	 * @param instance   the receiver, or {@code null}
	 * @return {@code true} for a step that needs no further check
	 */
	private static boolean isLogHandlerTidyingUp(@Nonnull String methodName, @Nullable Object[] parameters,
			@Nullable Object instance) {
		boolean deletes = "delete".equals(methodName);
		if (!(instance instanceof File file) || !deletes && !"renameTo".equals(methodName)) {
			return false;
		}
		if (deletes && file.getPath().endsWith(LOG_LOCK_SUFFIX) && isStepOfLogHandler(methodName, "close")) {
			return isEntryAllowedFor("create", file) || isEntryAllowedFor("overwrite", file);
		}
		return isStepOfLogHandler(methodName, "rotate") && isEntryAllowedFor("overwrite", file)
				&& (deletes || isEntryAllowedFor("overwrite", parameterAt(parameters, 0)));
	}

	/**
	 * Tells whether a method of the JDK's log handler called a method of
	 * {@code File} itself.
	 *
	 * @param fileMethod    the called method
	 * @param handlerMethod the method of the handler
	 * @return whether it did
	 */
	private static boolean isStepOfLogHandler(@Nonnull String fileMethod, @Nonnull String handlerMethod) {
		return isOwnStepOfJdkMethod(frame -> isMethod(frame, "java.io.File", fileMethod),
				frame -> isMethod(frame, "java.util.logging.FileHandler", handlerMethod));
	}

	/**
	 * Tells whether a rule covers a file at its own place, without following a link
	 * lying there.
	 *
	 * @param action the action of the rule
	 * @param file   the file, or {@code null}
	 * @return whether the rule covers it
	 */
	private static boolean isEntryAllowedFor(@Nonnull String action, @Nullable Object file) {
		@Nullable
		String[] allowedPaths = getValueFromSettings(settingKeyOf(action));
		return file != null && checkValuesOfAction(true, namedLinksOf(action, allowedPaths), new Object[] { file },
				allowedPaths, IgnoreValues.NONE, true) == null;
	}

	/**
	 * Tells whether {@code File.mkdirs} or {@code Files.createDirectories} makes a
	 * missing folder above one the policy lets the code create. The call itself was
	 * checked; without that folder the permitted one could not be made. A call of
	 * the code for such a folder is checked as before.
	 *
	 * @param action     the action
	 * @param methodName the called method
	 * @param parameters its arguments
	 * @param instance   the receiver, or {@code null}
	 * @return {@code true} for a step that needs no further check
	 */
	private static boolean isCreationOfAMissingParent(@Nonnull String action, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nullable Object instance) {
		if (!"create".equals(action)) {
			return false;
		}
		boolean madeByTheJdk = switch (methodName) {
		case "mkdir" -> isOwnStepOfJdkMethod(frame -> isMethod(frame, "java.io.File", "mkdir"),
				frame -> isMethod(frame, "java.io.File", "mkdirs"));
		case "mkdirs" -> isJdkMethodCalledDirectlyBy("java.io.File", "mkdirs", "mkdirs");
		case "createDirectory" -> isOwnStepOfJdkMethod(
				frame -> Set.of("createDirectory", "createAndCheckIsDirectory").contains(frame.getMethodName()),
				frame -> isMethod(frame, "java.nio.file.Files", "createDirectories"));
		default -> false;
		};
		@Nullable
		String[] allowedPaths = getValueFromSettings("pathsAllowedToBeCreated");
		@Nullable
		FileTarget folder = madeByTheJdk && allowedPaths != null
				? variableToTarget(instance instanceof File ? instance : parameterAt(parameters, 0), true)
				: null;
		return folder != null && isStrictAncestorOfAny(folder.path().toString(), allowedPaths);
	}

	/**
	 * Tells whether the JDK opens the null device for a command whose output is
	 * thrown away with {@code Redirect.DISCARD}. The JDK holds that file itself and
	 * nothing written to it is kept.
	 *
	 * @param declaringTypeName the called method's class
	 * @param methodName        the called method
	 * @param parameters        its arguments
	 * @return {@code true} for such an opening
	 */
	private static boolean isOpeningForDiscardedOutput(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object[] parameters) {
		return "java.io.FileOutputStream".equals(declaringTypeName) && "<init>".equals(methodName)
				&& parameterAt(parameters, 0) == ProcessBuilder.Redirect.DISCARD.file()
				&& isOwnStepOfJdkMethod(
						frame -> isMethod(frame, "java.io.FileOutputStream", "<init>")
								|| isMethod(frame, "java.lang.ProcessImpl", "newFileOutputStream"),
						frame -> isMethod(frame, "java.lang.ProcessImpl", "start"));
	}

	/**
	 * Tells whether the code itself declares the called method and no library class
	 * above it has a method it could stand for. Such a method only shares a name
	 * with one that uses files; what it does inside is checked on its own.
	 *
	 * @param type              the class the method is called on
	 * @param methodName        the called method
	 * @param parameterTypes    its parameter types by JVM name
	 * @param restrictedPackage the package holding the student code
	 * @return whether the call itself needs no check
	 */
	private static boolean isMethodOfOwnNameOnly(@Nonnull Class<?> type, @Nonnull String methodName,
			@Nonnull String[] parameterTypes, @Nullable String restrictedPackage) {
		try {
			for (Class<?> current = type; current != null
					&& isStudentFrame(current.getName(), restrictedPackage); current = current.getSuperclass()) {
				for (Method declared : current.getDeclaredMethods()) {
					if (declared.getName().equals(methodName) && Arrays.equals(parameterTypes,
							Arrays.stream(declared.getParameterTypes()).map(Class::getName).toArray())) {
						return !isDeclaredByALibraryAbove(type, declared, restrictedPackage);
					}
				}
			}
			return false;
		} catch (LinkageError | SecurityException unreadable) {
			return false;
		}
	}

	/**
	 * Tells whether a class or interface outside the code, at or above a type, has
	 * a method the given one could stand for: the same name, as many parameters,
	 * and each of them at least as wide.
	 *
	 * @param type              the type to start at, or {@code null}
	 * @param own               the method of the code
	 * @param restrictedPackage the package holding the student code
	 * @return whether there is one
	 */
	private static boolean isDeclaredByALibraryAbove(@Nullable Class<?> type, @Nonnull Method own,
			@Nullable String restrictedPackage) {
		if (type == null) {
			return false;
		}
		return !isStudentFrame(type.getName(), restrictedPackage)
				&& Arrays.stream(type.getDeclaredMethods()).anyMatch(method -> couldBeOverriddenBy(method, own))
				|| isDeclaredByALibraryAbove(type.getSuperclass(), own, restrictedPackage)
				|| Arrays.stream(type.getInterfaces())
						.anyMatch(above -> isDeclaredByALibraryAbove(above, own, restrictedPackage));
	}

	/**
	 * Tells whether a method has the name of another one and as many parameters,
	 * each at least as wide.
	 *
	 * @param method the method of a library
	 * @param own    the method of the code
	 * @return whether the second could stand for the first
	 */
	private static boolean couldBeOverriddenBy(@Nonnull Method method, @Nonnull Method own) {
		Class<?>[] wide = method.getParameterTypes();
		Class<?>[] narrow = own.getParameterTypes();
		if (!method.getName().equals(own.getName()) || wide.length != narrow.length) {
			return false;
		}
		for (int i = 0; i < wide.length; i++) {
			if (!wide[i].isAssignableFrom(narrow[i])) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Checks one file-system call against the policy. A call without a method or
	 * class name is refused.
	 *
	 * @param action            the action
	 * @param declaringTypeName the method's class
	 * @param methodName        the method
	 * @param methodSignature   its parameter list
	 * @param attributes        the receiver's fields
	 * @param parameters        the arguments
	 * @param instance          the receiver, or null
	 * @throws SecurityException if the call is forbidden
	 */
	public static void checkFileSystemInteraction(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull String methodSignature, @Nullable Object[] attributes,
			@Nullable Object[] parameters, @Nullable Object instance) {
		if (!enterAdvice()) {
			return;
		}
		try {
			@Nullable
			final String aopMode = getValueFromSettings("aopMode");
			if (aopMode == null || aopMode.isEmpty() || !"INSTRUMENTATION".equals(aopMode)) {
				return;
			}
			@Nullable
			final String restrictedPackage = getValueFromSettings("restrictedPackage");
			if (restrictedPackage == null || restrictedPackage.isEmpty() || isUncheckedOutsideASupervisedTest()) {
				return;
			}
			if (isProjectSourcesFinderInProgress() || isTransformerReadingBytecode(action)
					|| isJdkPipeSocketCleanUp(action)
					|| isJdkMethodActingWithoutStudentCode(restrictedPackage, XML_CATALOG_LOADERS)) {
				return;
			}
			if (methodName == null || methodName.isBlank() || declaringTypeName == null
					|| declaringTypeName.isBlank()) {
				throw new SecurityException(localize("security.advice.file.system.unknown.action", "malformed method"));
			}
			@Nullable
			final String[] allowedClasses = getValueFromSettings("allowedListedClasses");
			@Nonnull
			final String fullMethodSignature = declaringTypeName + "." + methodName + methodSignature;
			@Nullable
			String fileSystemMethodToCheck = (restrictedPackage == null) ? null
					: checkIfCallstackCriteriaIsViolated(restrictedPackage, allowedClasses, declaringTypeName,
							methodName);
			if (fileSystemMethodToCheck == null) {
				ALLOWED_CREATION.remove();
				ARCHIVE_BEING_OPENED.remove();
				LOG_HANDLER_BEING_OPENED.remove();
				return;
			}
			if (("java.util.jar.JarFile".equals(declaringTypeName) || "java.util.zip.ZipFile".equals(declaringTypeName))
					&& ("entries".equals(methodName) || "getInputStream".equals(methodName))
					&& !isJdkArchiveReceiver(instance, declaringTypeName)) {
				throw new SecurityException(localize("security.advice.file.system.unknown.action", "archive receiver"));
			}
			if (isStudentFrame(declaringTypeName, restrictedPackage)
					&& ("<init>".equals(methodName) || instance != null && isMethodOfOwnNameOnly(instance.getClass(),
							methodName, parameterTypeNames(methodSignature), restrictedPackage))) {
				return;
			}
			@Nullable
			String studentCalledMethod = findFirstMethodOutsideOfRestrictedPackage(restrictedPackage);

			if ("inspect".equals(action)
					|| "getFileAttributeView".equals(methodName) && isJdkTakingAnAttributeViewForItself()) {
				checkInspection(declaringTypeName, methodName, parameters, instance, restrictedPackage,
						fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
				return;
			}
			if ("getResourceAsStream".equals(methodName)) {
				instance = null;
				attributes = new Object[0];
			}
			if (instance != null && isStudentFrame(instance.getClass().getName(), restrictedPackage)) {
				attributes = new Object[0];
			}
			if (namesAFileForTheJdk(declaringTypeName + "." + methodName, methodName, instance)) {
				attributes = new Object[0];
			}
			parameters = withTextAsAddress(methodName, parameters, instance);
			parameters = withArchiveAsPath(methodName, parameters, instance);
			List<Map.Entry<String, Boolean>> actionsToValidate = deriveActionChecks(action, declaringTypeName,
					methodName, parameters, parameterTypeNames(methodSignature), instance);
			refuseDirectoryRelativePath(action, actionsToValidate, parameters, instance, fileSystemMethodToCheck,
					fullMethodSignature, studentCalledMethod);
			refuseUnreadableNames(actionsToValidate, declaringTypeName, methodName, parameters, instance,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
			refuseChangeOfProtectedPath(action, actionsToValidate, declaringTypeName, methodName, fullMethodSignature,
					attributes, parameters, instance, fileSystemMethodToCheck, studentCalledMethod);
			refuseChangeWhileATargetIsHeld(action, methodName, parameters, instance, fileSystemMethodToCheck,
					studentCalledMethod, fullMethodSignature);
			if (isStepOfWritingAnArchive(methodName, parameters)
					|| isCreationOfAMissingParent(action, methodName, parameters, instance)
					|| isOpeningForDiscardedOutput(declaringTypeName, methodName, parameters)
					|| isAllowedStepOfCopyingBetweenFileSystems(declaringTypeName, methodName, parameters)) {
				return;
			}
			checkMoveAddsNoAccess(action, declaringTypeName, methodName, parameters, instance, fileSystemMethodToCheck,
					studentCalledMethod, fullMethodSignature);
			if (isLogHandlerTidyingUp(methodName, parameters, instance)) {
				return;
			}
			if (checkLinkSpecialCase(action, declaringTypeName, methodName, parameters, instance,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature)) {
				return;
			}
			if (checkCopyOrTransferSpecialCase(action, declaringTypeName, methodName, parameters, instance,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature)) {
				return;
			}
			if (checkTempFileCreationSpecialCase(action, declaringTypeName, methodName, parameters,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature)
					|| checkTempFolderCreationSpecialCase(action, declaringTypeName, methodName, parameters,
							fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature)) {
				return;
			}
			if (isStepOnOwnPictureCache(declaringTypeName, methodName, instance)) {
				return;
			}
			checkLinkReplacedByPicture(declaringTypeName, methodName, parameters, fileSystemMethodToCheck,
					studentCalledMethod, fullMethodSignature);
			boolean logHandler = isLogFileHandlerCreation(declaringTypeName, methodName);
			if (logHandler) {
				actionsToValidate = List.of(Map.entry("overwrite", true), Map.entry("create", true));
			}
			IgnoreValues ignoredParameters = parameterIgnoreValues(declaringTypeName + "." + methodName, methodName,
					parameters, instance);
			boolean createsAFile = false;
			for (Map.Entry<String, Boolean> actionCheck : actionsToValidate) {
				String actionToCheck = WRITE_ACTION.equals(actionCheck.getKey())
						? resolveWriteAction(parameters, ignoredParameters)
						: actionCheck.getKey();
				if (isAllowedStepOfReplacingAFile(actionToCheck, parameters, instance)) {
					continue;
				}
				checkFileSystemInteractionForAction(actionToCheck, Boolean.TRUE.equals(actionCheck.getValue()),
						declaringTypeName, methodName, methodSignature, attributes,
						logFilesToCheck(actionToCheck, declaringTypeName, methodName, parameters), instance,
						fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
				createsAFile |= !logHandler && "create".equals(actionToCheck);
			}
			if (opensOnTheJdkDefaultIocp(declaringTypeName, methodName, parameters, instance)) {
				JavaInstrumentationAdviceThreadSystemToolbox.checkThreadTheJdkStartsFor(IOCP_THREAD_TASK,
						declaringTypeName, methodName, methodSignature);
			}
			if (createsAFile) {
				noteAllowedCreation(parameters, ignoredParameters);
			}
			if (logHandler) {
				LOG_HANDLER_BEING_OPENED.set(Boolean.TRUE);
			}
			noteArchiveOpening(methodName, parameters, instance);
		} finally {
			exitAdvice();
		}
	}

	/**
	 * The JDK methods through which {@code Files.copy} deletes its target and makes
	 * it anew, in {@code Files}, in the provider and in the JDK's own providers.
	 */
	@Nonnull
	private static final Set<String> STEPS_OF_COPYING_A_STREAM = Set.of("deleteIfExists", "implDelete",
			"newOutputStream", "newByteChannel", "newFileChannel");

	/**
	 * The JDK methods through which {@code ImageIO.write} deletes its file and
	 * makes it anew.
	 */
	@Nonnull
	private static final Set<String> STEPS_OF_WRITING_A_PICTURE = Set.of("java.io.File.delete",
			"javax.imageio.ImageIO.createImageOutputStream",
			"com.sun.imageio.spi.FileImageOutputStreamSpi.createOutputStreamInstance",
			"javax.imageio.stream.FileImageOutputStream.<init>", "java.io.RandomAccessFile.<init>");

	/**
	 * The JDK classes that keep a picture in a temporary file of their own. The
	 * file is private to them.
	 */
	@Nonnull
	private static final Set<String> PICTURE_CACHES = Set.of("javax.imageio.stream.FileCacheImageOutputStream",
			"javax.imageio.stream.FileCacheImageInputStream",
			"javax.imageio.stream.FileCacheImageInputStream$StreamDisposerRecord");

	/**
	 * Tells whether the JDK deletes the target of a checked {@code Files.copy} or
	 * {@code ImageIO.write}, or makes it anew. Both methods pass on only their own
	 * target, so an unbroken chain of their steps names that file. The overwrite
	 * rule allows both steps. Deleting a missing file changes nothing.
	 *
	 * @param action     the resolved action of the step
	 * @param parameters its arguments, the file first
	 * @param instance   its receiver, or {@code null}
	 * @return {@code true} for a step that needs no further check
	 */
	private static boolean isAllowedStepOfReplacingAFile(@Nonnull String action, @Nullable Object[] parameters,
			@Nullable Object instance) {
		boolean deletes = "delete".equals(action);
		if (!deletes && !"create".equals(action)
				|| !isOwnStepOfJdkMethod(JavaInstrumentationAdviceFileSystemToolbox::isStepOfCopyingAStream,
						frame -> isMethod(frame, "java.nio.file.Files", "copy") || isCopyBetweenFileSystems(frame))
						&& !isOwnStepOfJdkMethod(
								frame -> STEPS_OF_WRITING_A_PICTURE
										.contains(frame.getClassName() + "." + frame.getMethodName()),
								frame -> isMethod(frame, "javax.imageio.ImageIO", "write"))) {
			return false;
		}
		@Nullable
		Object file = instance instanceof File ? instance : parameterAt(parameters, 0);
		@Nullable
		FileTarget target = variableToTarget(file, true);
		if (target == null) {
			return false;
		}
		if (deletes && !Files.exists(target.path(), LinkOption.NOFOLLOW_LINKS)) {
			return true;
		}
		@Nullable
		String[] allowedPaths = getValueFromSettings("pathsAllowedToBeOverwritten");
		return checkValuesOfAction(deletes, namedLinksOf("overwrite", allowedPaths), new Object[] { file },
				allowedPaths, IgnoreValues.NONE, true) == null;
	}

	/**
	 * Tells whether a frame is the JDK method that copies a file from one file
	 * system to another for {@code Files.copy} or {@code Files.move}. It works on
	 * the source and target of that call only.
	 *
	 * @param frame the frame
	 * @return {@code true} for that method
	 */
	private static boolean isCopyBetweenFileSystems(@Nonnull StackWalker.StackFrame frame) {
		return isMethod(frame, "java.nio.file.CopyMoveHelper", "copyToForeignTarget");
	}

	/**
	 * Tells whether the JDK, having deleted the target of a checked copy between
	 * two file systems, fills it again from the source's stream. The overwrite rule
	 * allows that step.
	 *
	 * @param declaringTypeName the called method's class
	 * @param methodName        the called method
	 * @param parameters        its arguments
	 * @return {@code true} for a step that needs no further check
	 */
	private static boolean isAllowedStepOfCopyingBetweenFileSystems(@Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters) {
		return "java.nio.file.Files".equals(declaringTypeName) && "copy".equals(methodName)
				&& isOwnStepOfJdkMethod(frame -> isMethod(frame, "java.nio.file.Files", "copy"),
						JavaInstrumentationAdviceFileSystemToolbox::isCopyBetweenFileSystems)
				&& !checkIfPathIsForbidden(variableToTarget(parameterAt(parameters, 1), true),
						getValueFromSettings("pathsAllowedToBeOverwritten"));
	}

	/**
	 * Tells whether a frame is a step of {@code Files.copy} on its target.
	 *
	 * @param frame the frame, of a class the JVM loaded itself
	 * @return {@code true} for such a step
	 */
	private static boolean isStepOfCopyingAStream(@Nonnull StackWalker.StackFrame frame) {
		String className = frame.getClassName();
		return STEPS_OF_COPYING_A_STREAM.contains(frame.getMethodName())
				&& ("java.nio.file.Files".equals(className) || "java.nio.file.spi.FileSystemProvider".equals(className)
						|| className.startsWith("sun.nio.fs.") && className.endsWith("FileSystemProvider"));
	}

	/**
	 * Tells whether the JDK's ZIP file system itself writes back an archive that a
	 * checked call opened: it makes a temporary file of its own beside the archive,
	 * deletes the archive and moves that file there. The rules that allow changing
	 * the inside of the archive allow this too. A channel on a file inside works on
	 * a temporary copy, for which reading the archive is enough. Any other file is
	 * checked.
	 *
	 * @param methodName the called method
	 * @param parameters its arguments
	 * @return {@code true} for a step that needs no further check
	 */
	private static boolean isStepOfWritingAnArchive(@Nonnull String methodName, @Nullable Object[] parameters) {
		if (parameters == null || !isOwnStepOfZipFileSystem()) {
			return false;
		}
		if ("createTempFile".equals(methodName)) {
			return parameterAt(parameters, 0) instanceof Path folder
					&& isChangeableArchive(folder.resolve("zipfstmp.tmp"));
		}
		return Arrays.stream(parameters).filter(Path.class::isInstance)
				.allMatch(file -> isChangeableArchive((Path) file));
	}

	/**
	 * Tells whether a file is an archive a checked call opened and the policy lets
	 * the code change, or is named as the JDK names its temporary files beside one.
	 * Unless the JDK is writing the archive back, such a temporary file only needs
	 * the read rule: Ares has checked the call on the inside already.
	 *
	 * @param file the file, of a JDK type
	 * @return whether it is one
	 */
	private static boolean isChangeableArchive(@Nonnull Path file) {
		requireTrustedRuntimeType(file);
		@Nullable
		Path place = entryPlace(file.toAbsolutePath());
		if (place == null) {
			return false;
		}
		String name = String.valueOf(place.getFileName());
		boolean temporary = name.startsWith("zipfstmp") && name.endsWith(".tmp");
		Map<FileSystem, Path> archives;
		synchronized (HANDLES_CREATED_UNDER_CHECK) {
			archives = new HashMap<>(ARCHIVES_OPENED_UNDER_CHECK);
		}
		String rule = temporary && !isZipFileSystemWritingBack() ? "pathsAllowedToBeRead"
				: "pathsAllowedToBeOverwritten";
		return archives.entrySet().stream()
				.filter(archive -> archive.getValue().equals(place)
						|| temporary && archive.getValue().resolveSibling(name).equals(place))
				.anyMatch(archive -> !checkIfPathIsForbidden(new FileTarget(archive.getValue(), true, archive.getKey()),
						getValueFromSettings(rule)));
	}

	/**
	 * Tells whether a call works on the temporary file in which the JDK keeps a
	 * picture going to or coming from a stream: a call of the JDK's own stream
	 * object, or one that object makes on its file. The JDK makes that file itself,
	 * which Ares checks, and shows it to no other code. The constructor is checked,
	 * since it is given a folder.
	 *
	 * @param declaringTypeName the called method's class
	 * @param methodName        the called method
	 * @param instance          the receiver, or {@code null}
	 * @return {@code true} for such a call
	 */
	private static boolean isStepOnOwnPictureCache(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object instance) {
		if (instance != null && instance.getClass().getClassLoader() == null
				&& PICTURE_CACHES.contains(instance.getClass().getName())) {
			return !"<init>".equals(methodName);
		}
		return (instance instanceof java.io.RandomAccessFile || "java.io.RandomAccessFile".equals(declaringTypeName)
				|| "java.io.File".equals(declaringTypeName) && "delete".equals(methodName))
				&& isOwnStepOfJdkMethod(
						frame -> "java.io.RandomAccessFile".equals(frame.getClassName())
								|| isMethod(frame, "java.io.File", "delete"),
						frame -> PICTURE_CACHES.contains(frame.getClassName()));
	}

	/**
	 * Checks the place of a link that {@code ImageIO.write} is given as its file.
	 * The JDK deletes the link and makes a new file there, so the link itself is
	 * overwritten. The file it leads to is checked as well, since the JDK writes to
	 * it when it cannot delete the link.
	 */
	private static void checkLinkReplacedByPicture(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nonnull String fileSystemMethodToCheck,
			@Nullable String studentCalledMethod, @Nonnull String fullMethodSignature) {
		if (!"javax.imageio.ImageIO".equals(declaringTypeName) || !"write".equals(methodName)
				|| !(parameterAt(parameters, 2) instanceof File file)) {
			return;
		}
		FileTarget target = variableToTarget(file, true);
		if (target != null && Files.isSymbolicLink(target.path())) {
			checkSinglePathRole("overwrite", getValueFromSettings("pathsAllowedToBeOverwritten"), new Object[] { file },
					true, true, fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
		}
	}

	/**
	 * The task of the shared threads that the JDK on Windows starts once per run,
	 * the first time an asynchronous file channel is opened without an executor.
	 */
	@Nonnull
	private static final String IOCP_THREAD_TASK = "sun.nio.ch.Iocp$EventHandlerTask";

	/**
	 * Tells whether a call opens an asynchronous file channel through the JDK's
	 * Windows provider without an executor. The JDK then starts its shared threads
	 * while setting up a class, which a refusal would break for the whole run, so
	 * the thread is checked before the call.
	 *
	 * @param declaringTypeName the called method's class
	 * @param methodName        the called method
	 * @param parameters        its arguments
	 * @param instance          the receiver, or {@code null}
	 * @return {@code true} for such an opening
	 */
	private static boolean opensOnTheJdkDefaultIocp(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nullable Object instance) {
		if (parameters == null || parameters.length == 0 || !isJdkWindowsPath(parameters[0])
				|| (parameters.length >= 3 && parameters[2] != null)) {
			return false;
		}
		return ("java.nio.channels.AsynchronousFileChannel".equals(declaringTypeName) && "open".equals(methodName))
				|| ("newAsynchronousFileChannel".equals(methodName) && instance != null
						&& "sun.nio.fs.WindowsFileSystemProvider".equals(instance.getClass().getName()));
	}

	/**
	 * Tells whether a value is a path of the JDK's Windows file system, including
	 * the JDK's subclass a directory listing returns.
	 *
	 * @param value the value
	 * @return {@code true} for such a path
	 */
	private static boolean isJdkWindowsPath(@Nullable Object value) {
		for (Class<?> type = value == null ? null : value.getClass(); type != null; type = type.getSuperclass()) {
			if ("sun.nio.fs.WindowsPath".equals(type.getName()) && type.getClassLoader() == null) {
				return true;
			}
		}
		return false;
	}
	// </editor-fold>

	// <editor-fold desc="Openings with an option set">

	/**
	 * Copies the option set of an opening, walking the code's own set once. The
	 * advice calls this outside the check, so any code the set runs is supervised
	 * like other code.
	 *
	 * @param options the set the call was given, or {@code null}
	 * @return a new set with the same elements, or {@code null}
	 */
	@Nullable
	public static Set<Object> snapshotOfOpenOptions(@Nullable Object options) {
		return options == null ? null : new HashSet<>((Collection<?>) options);
	}

	/**
	 * Adds {@code CREATE_NEW} to a copied option set where the opening would create
	 * a missing file that the policy lets the supervised code create but not
	 * overwrite. Nothing is added for a call outside the supervised code or inside
	 * a running check.
	 *
	 * @param path              the file
	 * @param snapshot          the copied options, changed in place
	 * @param declaringTypeName the called method's class
	 * @param methodName        the called method
	 * @return whether {@code CREATE_NEW} was added
	 */
	public static boolean addCreateNewWhereOnlyCreationIsAllowed(@Nullable Object path, @Nullable Set<Object> snapshot,
			@Nonnull String declaringTypeName, @Nonnull String methodName) {
		if (snapshot == null || !(path instanceof Path file) || !createsAMissingFile(standardOptions(snapshot))) {
			return false;
		}
		if (!enterAdvice()) {
			return false;
		}
		boolean onlyCreation;
		try {
			onlyCreation = onlyCreationIsAllowed(file, declaringTypeName, methodName);
		} finally {
			exitAdvice();
		}
		if (onlyCreation) {
			snapshot.add(StandardOpenOption.CREATE_NEW);
		}
		return onlyCreation;
	}

	/**
	 * Returns the arguments of a call with its option set replaced by the standard
	 * options of the copy, so the check walks nothing the code made.
	 *
	 * @param parameters the arguments as the call made them
	 * @param snapshot   the copied options, or {@code null}
	 * @return the arguments the check is given
	 */
	@Nonnull
	public static Object[] withStandardOpenOptions(@Nullable Object[] parameters, @Nullable Set<Object> snapshot) {
		Object[] checked = parameters == null ? new Object[0] : parameters.clone();
		if (checked.length > 1) {
			checked[1] = snapshot == null ? null : standardOptions(snapshot);
		}
		return checked;
	}

	/**
	 * Reads the receiver's fields in name order, for the check. A field it cannot
	 * read stays empty, so a JDK limit on reflection does not refuse legal code.
	 *
	 * @param instance the receiver, or {@code null}
	 * @return the field values, empty without a receiver
	 */
	@Nonnull
	public static Object[] receiverAttributes(@Nullable Object instance) {
		if (instance == null) {
			return new Object[0];
		}
		Field[] fields = declaredFieldsInNameOrder(instance.getClass());
		Object[] attributes = new Object[fields.length];
		for (int i = 0; i < fields.length; i++) {
			attributes[i] = instanceFieldValueOrNull(fields[i], instance);
		}
		return attributes;
	}

	/**
	 * Returns the value of an instance field, or {@code null} for a static field or
	 * one the JDK does not let Ares read.
	 *
	 * @param field    the field
	 * @param instance the object holding it
	 * @return the value, or {@code null}
	 */
	@Nullable
	private static Object instanceFieldValueOrNull(@Nonnull Field field, @Nonnull Object instance) {
		if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
			return null;
		}
		try {
			field.setAccessible(true);
			return field.get(instance);
		} catch (InaccessibleObjectException | IllegalAccessException | SecurityException | IllegalArgumentException
				| NullPointerException | ExceptionInInitializerError unreadable) {
			return null;
		}
	}

	/**
	 * Returns what an opening with an added {@code CREATE_NEW} throws to the code:
	 * the overwrite refusal where the JDK found the file already there, which the
	 * opening would otherwise have replaced, and what it threw otherwise.
	 *
	 * @param thrown            what the opening threw
	 * @param path              the file
	 * @param declaringTypeName the called method's class
	 * @param methodName        the called method
	 * @param methodSignature   its parameter types
	 * @return the exception to throw
	 */
	@Nonnull
	public static Throwable replacementRefusalOr(@Nonnull Throwable thrown, @Nullable Object path,
			@Nonnull String declaringTypeName, @Nonnull String methodName, @Nonnull String methodSignature) {
		if (!(thrown instanceof java.nio.file.FileAlreadyExistsException) || !enterAdvice()) {
			return thrown;
		}
		try {
			@Nullable
			String restrictedPackage = getValueFromSettings("restrictedPackage");
			@Nullable
			String[] overwrite = getValueFromSettings("pathsAllowedToBeOverwritten");
			@Nullable
			String methodToCheck = checkIfCallstackCriteriaIsViolated(restrictedPackage,
					getValueFromSettings("allowedListedClasses"), declaringTypeName, methodName);
			FileTarget target = variableToTarget(path, true);
			return AresSecurityViolation.create("file", "overwrite", target == null ? path : target.path(),
					localize("security.advice.illegal.file.execution",
							methodToCheck == null ? declaringTypeName + "." + methodName : methodToCheck,
							localizeAction("overwrite"),
							shownPath(target == null ? String.valueOf(path) : target.path().toString()),
							describeSignature(declaringTypeName + "." + methodName + methodSignature)
									+ describeCaller(findFirstMethodOutsideOfRestrictedPackage(restrictedPackage)),
							buildDenialReason("file", "overwrite", overwrite == null || overwrite.length == 0)));
		} finally {
			exitAdvice();
		}
	}

	/**
	 * Tells whether standard options make the JDK create a missing file and write
	 * it, without {@code CREATE_NEW} already making it refuse an existing one.
	 *
	 * @param options the standard options of the opening
	 * @return whether the opening creates a missing file
	 */
	private static boolean createsAMissingFile(@Nonnull Set<StandardOpenOption> options) {
		boolean writes = options.contains(StandardOpenOption.WRITE) || options.contains(StandardOpenOption.APPEND);
		return writes && options.contains(StandardOpenOption.CREATE)
				&& !options.contains(StandardOpenOption.CREATE_NEW);
	}

	/**
	 * Tells whether Ares supervises the run, the call comes from the supervised
	 * code, and the policy lets that code create the missing file but not overwrite
	 * it. Runs inside the check's guard.
	 *
	 * @param file              the file
	 * @param declaringTypeName the called method's class
	 * @param methodName        the called method
	 * @return whether only its creation is allowed
	 */
	private static boolean onlyCreationIsAllowed(@Nonnull Path file, @Nonnull String declaringTypeName,
			@Nonnull String methodName) {
		@Nullable
		String aopMode = getValueFromSettings("aopMode");
		@Nullable
		String restrictedPackage = getValueFromSettings("restrictedPackage");
		if (!"INSTRUMENTATION".equals(aopMode) || restrictedPackage == null || restrictedPackage.isEmpty()
				|| isProjectSourcesFinderInProgress()) {
			return false;
		}
		FileTarget target = variableToTarget(file, true);
		if (target == null || Files.exists(target.path(), LinkOption.NOFOLLOW_LINKS)
				|| checkIfPathIsForbidden(target, getValueFromSettings("pathsAllowedToBeCreated"))
				|| !checkIfPathIsForbidden(target, getValueFromSettings("pathsAllowedToBeOverwritten"))) {
			return false;
		}
		return checkIfCallstackCriteriaIsViolated(restrictedPackage, getValueFromSettings("allowedListedClasses"),
				declaringTypeName, methodName) != null;
	}

	/**
	 * Picks the standard options out of a copied option set, its own elements only.
	 *
	 * @param options the options
	 * @return the standard ones among them
	 */
	@Nonnull
	private static EnumSet<StandardOpenOption> standardOptions(@Nonnull Iterable<?> options) {
		EnumSet<StandardOpenOption> standard = EnumSet.noneOf(StandardOpenOption.class);
		addStandardOpenOptions(options, standard);
		return standard;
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
					|| restrictedPackage.isEmpty() || isUncheckedOutsideASupervisedTest()
					|| isProjectSourcesFinderInProgress()) {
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
					localizeAction("execute"), shownPath(libraryName.replace("\0", "\\0")),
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
