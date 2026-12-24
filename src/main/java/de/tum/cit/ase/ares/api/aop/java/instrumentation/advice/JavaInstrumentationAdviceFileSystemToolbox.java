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
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.channels.Channel;
import java.nio.channels.FileChannel;
import java.nio.channels.NetworkChannel;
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
import java.nio.file.attribute.BasicFileAttributes;
import java.text.Normalizer;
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
	 * The JDK class whose subclasses share its argument rules. A call on a subclass
	 * of it, a student's own included, that has no rule of its own is read with the
	 * rule of the method it inherits, so a child name is never taken for a path.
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
	 * the text written by a DataOutput is never one; a receiver whose class extends
	 * FileSystemView falls back to that class's rule, found by comparing class
	 * names, so no desktop class is loaded.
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
		return path == null ? value : new FileTarget(path, true);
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
	 * there points to: a delete, and the create or overwrite of a move or rename,
	 * which move or replace the link itself, even one that points nowhere.
	 *
	 * @param action            the action
	 * @param declaringTypeName the class
	 * @param methodName        the method
	 * @param instance          the receiver, or {@code null}
	 * @return true if the values are checked as entries
	 */
	private static boolean actsOnEntries(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object instance) {
		return "delete".equals(action) || (("overwrite".equals(action) || "create".equals(action))
				&& isMoveOrRename(declaringTypeName, methodName, instance));
	}

	/**
	 * Tells whether a call is {@code Files.move}, {@code FileSystemProvider.move}
	 * or {@code File.renameTo}.
	 *
	 * @param declaringTypeName the class
	 * @param methodName        the method
	 * @param instance          the receiver, or {@code null}
	 * @return true for a move or a rename
	 */
	private static boolean isMoveOrRename(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object instance) {
		return ("move".equals(methodName) && isFilesOrProvider(declaringTypeName, instance))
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
		} catch (InvalidPathException | URISyntaxException ignored) {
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
	 * The file a channel that {@code transferTo} reads from or writes to was opened
	 * on, or {@code null} when it is no file channel of the JDK or its file cannot
	 * be told, in which case the transfer is refused.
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
		return givenPath == null ? null : new FileTarget(givenPath.toAbsolutePath());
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
	 * as usual.
	 */
	private static void refuseDirectoryRelativePath(@Nonnull String action, @Nullable Object[] parameters,
			@Nullable Object instance, @Nonnull String fileSystemMethodToCheck, @Nonnull String fullMethodSignature,
			@Nullable String studentCalledMethod) {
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
					localizeAction(action), refusedPath,
					describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod), localize(reasonKey)));
		}
	}

	/**
	 * Refuses a change to a policy file of the test run or the way to it, whatever
	 * the policy allows, so no test can choose the rules of a later one. For
	 * overwrite and delete, a folder above the file counts too. Reads and
	 * executions pass, and so do the Preferences store and new temporary files,
	 * whose arguments are not the paths they change.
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
		if (protectedPaths == null || protectedPaths.length == 0) {
			return;
		}
		boolean foldersAboveCount = changesAFolderAbove(effectiveActions);
		boolean onEntries = actsOnEntries(calledAction, declaringTypeName, methodName, instance);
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
					: findProtectedPathOf(onEntries, parameters,
							protectedPathIgnoreValues(declaringTypeName, methodName, parameters, instance,
									parameterIgnoreValues(declaringTypeName + "." + methodName, methodName, instance)),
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
		if (touchedPath != null) {
			throw AresSecurityViolation.create("protected", action, touchedPath,
					localize("security.advice.illegal.file.execution", fileSystemMethodToCheck, localizeAction(action),
							touchedPath, describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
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
	private static IgnoreValues protectedPathIgnoreValues(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nonnull Object[] parameters, @Nullable Object instance, @Nonnull IgnoreValues allowListRule) {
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
	 * nothing further. Besides JDK classes, Ares follows only the stream it
	 * captures the console output with; any other class is refused, as Ares cannot
	 * follow it.
	 */
	private static void collectDestination(@Nonnull Object current, @Nonnull List<Path> files,
			@Nonnull Deque<Object> pending) {
		if (isPartOfAZipFileSystem(current.getClass())) {
			return;
		}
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
	 * Whether the class belongs to the JDK's ZIP file system. Its streams write
	 * into their archive only, so they lead to no other file.
	 */
	private static boolean isPartOfAZipFileSystem(@Nonnull Class<?> type) {
		return type.getClassLoader() == ClassLoader.getPlatformClassLoader()
				&& type.getName().startsWith("jdk.nio.zipfs.");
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
				Field field : declaredFieldsInNameOrder(type)) {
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
	 * The files a log handler can write, for the allow-list: each numbered file it
	 * keeps and its lock file, with the unique number zero, for each generation the
	 * folder holding the names a higher unique number gives, as the JDK counts that
	 * number up while another handler holds the lock, and every link under such a
	 * name. Any other call keeps its arguments. A handler keeping more than
	 * {@link #MAX_LOG_FILES_CHECKED} files is refused.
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
		List<Object> files = new ArrayList<>();
		for (int generation = 0; generation < count; generation++) {
			files.add(Path.of(logFileName(text, generation)));
			files.add(uniqueNumberFolder(text, generation));
		}
		files.add(Path.of(logFileName(text, 0) + LOG_LOCK_SUFFIX));
		files.addAll(linksNamedLikeLogFiles(template.toAbsolutePath(), count));
		return files.toArray();
	}

	/**
	 * The links already standing where a log handler could write: a file or lock
	 * file under any number it can take, and a folder whose name holds a number.
	 * Writing through one changes the file it leads to, which a rule for the folder
	 * holding the link does not cover.
	 *
	 * @param template the log file name with markers for the numbers, absolute
	 * @param count    how many files the handler keeps
	 * @return the links and the folders to check
	 */
	@Nonnull
	private static List<Path> linksNamedLikeLogFiles(@Nonnull Path template, int count) {
		@Nonnull
		List<Path> links = new ArrayList<>();
		@Nullable
		Path name = template.getFileName();
		@Nullable
		Path parent = template.getParent();
		if (name == null || parent == null) {
			return links;
		}
		for (@Nonnull
		Path folder : logFolders(template, count)) {
			if (holdsLogNumber(parent.toString())) {
				links.add(folder);
			}
			for (@Nonnull
			Path entry : entriesNamedLike(folder, name.toString(), count)) {
				if (Files.isSymbolicLink(entry)) {
					links.add(entry);
				}
			}
		}
		return links;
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
			if (protectedRealPath.equals(candidate) || foldersAboveCount && isFolderAbove(candidate, protectedRealPath)
					|| (leadsToAFile ? isSameExistingFile(candidate, protectedRealPath)
							: isSameEntry(candidate, protectedRealPath))
					|| isMissingPathInOtherLetters(candidate, protectedRealPath, foldersAboveCount)) {
				return true;
			}
		}
		return false;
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
	 * Tells whether a path is a folder above the protected file, by its text or, as
	 * a file system can be mounted under a second name, by comparing it with each
	 * folder above the file.
	 */
	private static boolean isFolderAbove(@Nonnull Path candidate, @Nonnull Path protectedRealPath) {
		if (protectedRealPath.startsWith(candidate)) {
			return true;
		}
		if (!Files.isDirectory(candidate, LinkOption.NOFOLLOW_LINKS)) {
			return false;
		}
		for (@Nullable
		Path folder = protectedRealPath.getParent(); folder != null; folder = folder.getParent()) {
			if (isSameExistingFile(candidate, folder)) {
				return true;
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
	 * Checks {@code Files.copy}, {@code FileChannel.transferTo} and
	 * {@code transferFrom} side by side: the copy reads its source and writes its
	 * target, a transfer reads or writes its receiver, and the channel
	 * {@code transferTo} writes to counts as overwritten through its file. The
	 * source of {@code transferFrom} is left to the check made when it was opened.
	 * The agent leaves out the JDK's own file channel, so a transfer of that one
	 * does not get here. {@code true} means the call is handled.
	 *
	 * @return {@code true} if the call was one of these methods and is handled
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
				@Nullable
				Path sourcePath = transferChannelPath(instance == null ? new Object[0] : new Object[] { instance });
				if (sourcePath == null) {
					throw new SecurityException(
							localize("security.advice.file.system.unknown.action", "transfer source"));
				}
				checkSinglePathRole("read", "pathsAllowedToBeRead", new Object[] { sourcePath }, false,
						fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
				Object target = parameterAt(parameters, 2);
				if (target instanceof NetworkChannel) {
					JavaInstrumentationAdviceNetworkSystemToolbox.checkNetworkSystemInteractionWithinAdvice("send",
							declaringTypeName, methodName, fullMethodSignature, null, null, target);
				}
			} else if ("overwrite".equals(action)) {
				if (!(parameterAt(parameters, 2) instanceof FileChannel)) {
					return true;
				}
				@Nullable
				Path targetPath = transferChannelPath(isolateParameter(parameters, 2));
				if (targetPath == null) {
					throw new SecurityException(
							localize("security.advice.file.system.unknown.action", "transfer target"));
				}
				checkSinglePathRole("overwrite", "pathsAllowedToBeOverwritten", new Object[] { targetPath }, false,
						fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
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
		throw AresSecurityViolation.create("file", "create", violation,
				localize("security.advice.illegal.file.execution", fileSystemMethodToCheck, localizeAction("create"),
						violation, describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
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
			checkSinglePathRole("create", "pathsAllowedToBeCreated", isolateParameter(parameters, 0), true,
					methodToCheck, studentCalledMethod, fullMethodSignature);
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
			checkSinglePathRole("create", "pathsAllowedToBeCreated",
					where == null ? new Object[0] : new Object[] { where }, true, methodToCheck, studentCalledMethod,
					fullMethodSignature);
			return true;
		}
		if ("createLink".equals(methodName)) {
			checkSinglePathRole("create", "pathsAllowedToBeCreated", isolateParameter(parameters, 0), true,
					methodToCheck, studentCalledMethod, fullMethodSignature);
			checkSinglePathRole("overwrite", "pathsAllowedToBeOverwritten", isolateParameter(parameters, 1), false,
					methodToCheck, studentCalledMethod, fullMethodSignature);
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
				checkSinglePathRole(access[0], access[1], original, false, methodToCheck, studentCalledMethod,
						fullMethodSignature);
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
		if ("move".equals(methodName) && isFilesOrProvider(declaringTypeName, instance)) {
			checkNameAddsNoAccess(isolateParameter(parameters, 1), movedEntry(isolateParameter(parameters, 0)),
					methodToCheck, studentCalledMethod, fullMethodSignature);
			checkMovedFolderAddsNoAccess(isolateParameter(parameters, 1), isolateParameter(parameters, 0),
					methodToCheck, studentCalledMethod, fullMethodSignature);
		} else if ("renameTo".equals(methodName) && "java.io.File".equals(declaringTypeName) && instance != null) {
			checkNameAddsNoAccess(isolateParameter(parameters, 0), movedEntry(new Object[] { instance }), methodToCheck,
					studentCalledMethod, fullMethodSignature);
			checkMovedFolderAddsNoAccess(isolateParameter(parameters, 0), new Object[] { instance }, methodToCheck,
					studentCalledMethod, fullMethodSignature);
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
					checkSinglePathRole(access[0], access[1], movedEntry(new Object[] { source }), false, methodToCheck,
							studentCalledMethod, fullMethodSignature);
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
	 * @since 2.0.0
	 */
	private static List<Map.Entry<String, Boolean>> deriveActionChecks(@Nonnull String defaultAction,
			@Nonnull String declaringTypeName, @Nullable Object[] parameters) {
		Set<StandardOpenOption> options = extractStandardOpenOptions(parameters);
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
		final String[] allowedPaths = getValueFromSettings(switch (action) {
		case "read" -> "pathsAllowedToBeRead";
		case "overwrite" -> "pathsAllowedToBeOverwritten";
		case "create" -> "pathsAllowedToBeCreated";
		case "execute" -> "pathsAllowedToBeExecuted";
		case "delete" -> "pathsAllowedToBeDeleted";
		default -> throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
		});
		boolean noAllowRuleConfigured = allowedPaths == null || allowedPaths.length == 0;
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
				: checkValuesOfAction(actsOnEntries(action, declaringTypeName, methodName, instance), namedLinks,
						parameters, allowedPaths,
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
				throw AresSecurityViolation.create("file", action, pathIllegallyInteractedThroughParameter,
						localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
								localizeAction(messageAction), pathIllegallyInteractedThroughParameter,
								describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
								buildDenialReason("file", action, noAllowRuleConfigured)));
			}
		}
		@Nullable
		String pathIllegallyInteractedThroughReceiver = instance == null ? null
				: checkValuesOfAction(actsOnEntries(action, declaringTypeName, methodName, instance), namedLinks,
						new Object[] { instance }, allowedPaths, IgnoreValues.NONE,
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
				throw AresSecurityViolation.create("file", action, pathIllegallyInteractedThroughReceiver,
						localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
								localizeAction(messageAction), pathIllegallyInteractedThroughReceiver,
								describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
								buildDenialReason("file", action, noAllowRuleConfigured)));
			}
		}
		@Nullable
		String pathIllegallyInteractedThroughAttribute = (attributes == null || attributes.length == 0) ? null
				: checkValuesOfAction(actsOnEntries(action, declaringTypeName, methodName, instance), namedLinks,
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
				throw AresSecurityViolation.create("file", action, pathIllegallyInteractedThroughAttribute,
						localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
								localizeAction(messageAction), pathIllegallyInteractedThroughAttribute,
								describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
								buildDenialReason("file", action, noAllowRuleConfigured)));
			}
		}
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
			if (restrictedPackage == null || restrictedPackage.isEmpty()) {
				return;
			}
			if (isProjectSourcesFinderInProgress() || isJdkPipeSocketCleanUp(action)) {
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
				return;
			}
			if (("java.util.jar.JarFile".equals(declaringTypeName) || "java.util.zip.ZipFile".equals(declaringTypeName))
					&& ("entries".equals(methodName) || "getInputStream".equals(methodName))
					&& !isJdkArchiveReceiver(instance, declaringTypeName)) {
				throw new SecurityException(localize("security.advice.file.system.unknown.action", "archive receiver"));
			}
			@Nullable
			String studentCalledMethod = findFirstMethodOutsideOfRestrictedPackage(restrictedPackage);

			List<Map.Entry<String, Boolean>> actionsToValidate = deriveActionChecks(action, declaringTypeName,
					parameters);
			refuseDirectoryRelativePath(action, parameters, instance, fileSystemMethodToCheck, fullMethodSignature,
					studentCalledMethod);
			refuseChangeOfProtectedPath(action, actionsToValidate, declaringTypeName, methodName, fullMethodSignature,
					attributes, parameters, instance, fileSystemMethodToCheck, studentCalledMethod);
			checkMoveAddsNoAccess(action, declaringTypeName, methodName, parameters, instance, fileSystemMethodToCheck,
					studentCalledMethod, fullMethodSignature);
			if (checkLinkSpecialCase(action, declaringTypeName, methodName, parameters, instance,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature)) {
				return;
			}
			if (checkCopyOrTransferSpecialCase(action, declaringTypeName, methodName, parameters, instance,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature)) {
				return;
			}
			if (checkTempFileCreationSpecialCase(action, declaringTypeName, methodName, parameters,
					fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature)) {
				return;
			}
			@Nullable
			Object[] checkedParameters = logFilesToCheck(declaringTypeName, methodName, parameters);
			for (Map.Entry<String, Boolean> actionCheck : actionsToValidate) {
				checkFileSystemInteractionForAction(actionCheck.getKey(), Boolean.TRUE.equals(actionCheck.getValue()),
						declaringTypeName, methodName, methodSignature, attributes, checkedParameters, instance,
						fileSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
			}
		} finally {
			exitAdvice();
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
