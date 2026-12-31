package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

//<editor-fold desc="imports">
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Writer;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.jar.JarFile;

import javax.annotation.Nullable;
import javax.annotation.Nonnull;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.reflect.CodeSignature;
import org.aspectj.lang.reflect.MethodSignature;
import org.xml.sax.ContentHandler;
import org.xml.sax.DTDHandler;
import org.xml.sax.DocumentHandler;
import org.xml.sax.EntityResolver;
import org.xml.sax.ErrorHandler;
import org.xml.sax.HandlerBase;
import org.xml.sax.InputSource;
import org.xml.sax.Parser;
import org.xml.sax.SAXException;
import org.xml.sax.SAXNotRecognizedException;
import org.xml.sax.SAXNotSupportedException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.EntityResolver2;
import org.xml.sax.helpers.DefaultHandler;
import org.xml.sax.helpers.ParserAdapter;
import org.xml.sax.helpers.XMLFilterImpl;
import org.xml.sax.helpers.XMLReaderAdapter;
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
			// (index 0); the mode string ("r"/"rw"/...) is not a path.
			Map.entry("java.io.RandomAccessFile.<init>", IgnoreValues.allExcept(0)),
			// DataOutputStream.writeUTF/writeChars/writeBytes(String) - the argument is
			// payload written to the wrapped stream, never a path.
			Map.entry("java.io.DataOutputStream.writeUTF", IgnoreValues.ALL),
			Map.entry("java.io.DataOutputStream.writeChars", IgnoreValues.ALL),
			Map.entry("java.io.DataOutputStream.writeBytes", IgnoreValues.ALL),
			// The same three called through the DataOutput interface, which AspectJ names as
			// the method's type.
			Map.entry("java.io.DataOutput.writeUTF", IgnoreValues.ALL),
			Map.entry("java.io.DataOutput.writeChars", IgnoreValues.ALL),
			Map.entry("java.io.DataOutput.writeBytes", IgnoreValues.ALL),
			// The same three on a RandomAccessFile write to the file it has open.
			Map.entry("java.io.RandomAccessFile.writeUTF", IgnoreValues.ALL),
			Map.entry("java.io.RandomAccessFile.writeChars", IgnoreValues.ALL),
			Map.entry("java.io.RandomAccessFile.writeBytes", IgnoreValues.ALL),
			// PrintStream(OutputStream|File|String, [boolean], [String charset]) - keep
			// only index 0 (the sink); a charset name like "UTF-8" is not a path.
			Map.entry("java.io.PrintStream.<init>", IgnoreValues.allExcept(0)),
			// PrintWriter(String|File, String charset) and Formatter(String|File, String
			// charset, [Locale]) - only the file (index 0); the charset name is not a path.
			Map.entry("java.io.PrintWriter.<init>", IgnoreValues.allExcept(0)),
			Map.entry("java.util.Formatter.<init>", IgnoreValues.allExcept(0)),
			// Scanner(File|Path, [String charset]) - only the file (index 0); a charset
			// name like "UTF-8" is not a path.
			Map.entry("java.util.Scanner.<init>", IgnoreValues.allExcept(0)),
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
	 * read with the rule of the method it inherits, so an attribute, child name
	 * or comment is never taken for a path.
	 */
	@Nonnull
	private static final List<String> CLASSES_SHARING_ARGUMENT_RULES = List.of("javax.swing.filechooser.FileSystemView",
			"java.nio.file.spi.FileSystemProvider", "java.util.Properties", "javax.xml.parsers.DocumentBuilder",
			"javax.xml.parsers.SAXParser");

	/**
	 * The DataOutput methods whose only argument is text written into the output,
	 * never a path, on any class that implements DataOutput. The file written to is
	 * still checked through the receiver.
	 */
	@Nonnull
	private static final Set<String> DATA_OUTPUT_PAYLOAD_METHODS = Set.of("writeUTF", "writeChars", "writeBytes");

	/**
	 * Returns which arguments of a call are checked as paths. The exact rule wins;
	 * the text written by a DataOutput is never one; a receiver whose class extends one of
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
	 * What the check sees when a string is handed to an XML parser. It counts as a
	 * file in the working folder, so a rule for that folder permits the call.
	 */
	@Nonnull
	private static final String XML_TEXT = "XML text";

	/**
	 * Tells whether one of the arguments is a {@code StringReader} or a JDK reader
	 * wrapped around one.
	 *
	 * @param arguments the arguments of the intercepted call
	 * @return whether the call hands over text the code holds as a string
	 */
	private static boolean handsOverText(@Nonnull Object[] arguments) {
		for (Object argument : arguments) {
			if (argument instanceof java.io.Reader reader && readsText(reader)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Tells whether a reader is a {@code StringReader} or wraps one. A JDK wrapper
	 * uses the wrapped reader as its lock. If the lock cannot be read, a wrapper
	 * counts as reading text.
	 *
	 * @param reader the reader
	 * @return whether the characters come from a string
	 */
	private static boolean readsText(@Nonnull java.io.Reader reader) {
		if (reader instanceof java.io.StringReader) {
			return true;
		}
		if (!(reader instanceof java.io.BufferedReader) && !(reader instanceof java.io.FilterReader)) {
			return false;
		}
		try {
			java.lang.reflect.Field lock = java.io.Reader.class.getDeclaredField("lock");
			lock.setAccessible(true);
			return lock.get(reader) instanceof java.io.Reader wrapped && wrapped != reader && readsText(wrapped);
		} catch (ReflectiveOperationException | InaccessibleObjectException unreadable) {
			return true;
		}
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

	// </editor-fold>

	// <editor-fold desc="File system methods">

	// <editor-fold desc="Variable criteria methods">

	// <editor-fold desc="Forbidden handling">

	/**
	 * Tells whether a path lies outside every allowed path, pinned already. No list
	 * or an empty one allows nothing, {@code *} everything. Links are followed
	 * first; a path whose real place cannot be found is forbidden.
	 * A path of a type outside the JDK is refused before it is touched.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param target the path to test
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
			return checkIfVariableCriteriaIsViolated(withoutNamedLinks(asEntries(filterVariables(values, ignore)),
					namedLinks), allowedPaths, IgnoreValues.NONE, allowNonExistingPaths);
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
	 * the view changes a link itself. Not following is the only
	 * {@link LinkOption} there is, so any option counts. Its value is not read, as
	 * other code could change it after the check.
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
	 * Tells whether a call is {@code Files.move}, {@code File.renameTo}, the rename
	 * of a file chooser's model, or the {@code move} of a file system provider or a
	 * secure directory stream.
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
				|| ("renameTo".equals(methodName) && "java.io.File".equals(declaringTypeName))
				|| isDirectoryModelRename(declaringTypeName, methodName, instance);
	}

	/**
	 * The method that renames a file for a file chooser. It does so inside the JDK,
	 * which AspectJ does not weave, so the call itself is checked.
	 */
	@Nonnull
	private static final Set<String> DIRECTORY_MODEL_RENAMES = Set
			.of("javax.swing.plaf.basic.BasicDirectoryModel.renameFile");

	/**
	 * Tells whether a call is {@code BasicDirectoryModel.renameFile}, also through
	 * a class of its own.
	 *
	 * @param declaringTypeName the class
	 * @param methodName        the method
	 * @param instance          the receiver, or {@code null}
	 * @return true for that rename
	 */
	private static boolean isDirectoryModelRename(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object instance) {
		return isAmong(DIRECTORY_MODEL_RENAMES, declaringTypeName + "." + methodName, methodName, instance);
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
		} catch (IllegalArgumentException | URISyntaxException ignored) {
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
		} catch (IllegalArgumentException | URISyntaxException invalid) {
			throw new SecurityException(localize("security.instrumentation.invalid.path", shownText(variableValue)), invalid);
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
	 * Builds the file name from the parts of a {@code file:} URL as the JDK does. It
	 * takes them less strictly than those of a URI: a space may stand for itself,
	 * the name may be relative, and the host may be this machine. Windows keeps what
	 * follows a question mark, and takes another host for a network share.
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
			if (variableValue.equals("")) {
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
		return givenPath == null ? null : new FileTarget(givenPath.toAbsolutePath(), false, archiveHolding(variableValue));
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
			if (checkIfPathIsForbidden(target, allowedPaths)) {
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
			@Nullable Object instance, @Nonnull String fileSystemMethodToCheck, @Nonnull JoinPoint thisJoinPoint,
			@Nonnull String fullMethodSignature, @Nullable String studentCalledMethod) {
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
					localizeAction(action), shownPath(refusedPath), describeDeniedCall(thisJoinPoint, fullMethodSignature) + describeCaller(studentCalledMethod), localize(reasonKey)));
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
	 * Refuses a change to a policy file of the test run or the way to it,
	 * whatever the policy allows, so no test can choose the rules of a later one.
	 * For overwrite and delete, a folder above the file counts too. Reads and
	 * executions pass, and so do the Preferences store and new temporary files,
	 * whose arguments are not the paths they change, and making a folder that
	 * exists.
	 */
	private static void refuseChangeOfProtectedPath(@Nonnull String calledAction,
			@Nonnull List<Map.Entry<String, Boolean>> effectiveActions, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull String fullMethodSignature, @Nullable Object[] attributes,
			@Nullable Object[] parameters, @Nullable Object instance,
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
							parameterIgnoreValues(extractMethodNameWithoutModifiers(fullMethodSignature), methodName,
									parameters, instance),
							protectedPaths, foldersAboveCount);
		}
		if (touchedPath == null && changeTargets == null && instance != null) {
			touchedPath = findProtectedPathOf(onEntries, new Object[] { instance }, IgnoreValues.NONE, protectedPaths,
					foldersAboveCount);
		}
		if (touchedPath == null && changeTargets == null && attributes != null) {
			touchedPath = findProtectedPathOf(onEntries, attributes,
					FILE_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT.getOrDefault(extractMethodNameWithoutModifiers(fullMethodSignature), IgnoreValues.NONE),
					protectedPaths, false);
		}
		if (touchedPath == null) {
			touchedPath = findProtectedLinkTarget(declaringTypeName, methodName, parameters, instance, protectedPaths);
		}
		if (touchedPath != null) {
			throw AresSecurityViolation.create("protected", action, touchedPath, localize("security.advice.illegal.file.execution", fileSystemMethodToCheck,
					localizeAction(action), shownPath(touchedPath), describeDeniedCall(thisJoinPoint, fullMethodSignature) + describeCaller(studentCalledMethod),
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
	 * {@code setAttribute}, and none for a user-defined attribute view. A look-alike
	 * of other code keeps the usual rule.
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
		boolean fileChannel = "java.nio.channels.FileChannel".equals(declaringTypeName)
				|| instance instanceof FileChannel;
		if (fileChannel && "transferFrom".equals(methodName)) {
			return instance == null ? new Object[0] : new Object[] { instance };
		}
		if (fileChannel && "transferTo".equals(methodName)) {
			return isolateParameter(parameters, 2);
		}
		boolean properties = "java.util.Properties".equals(declaringTypeName) || instance instanceof java.util.Properties;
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
	 * nothing further. Besides JDK classes, Ares follows only its own streams
	 * for the console output; any other class is refused, as Ares cannot follow it.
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
	 * Whether the class belongs to the JDK's ZIP file system. Its streams write into
	 * their archive only, so they lead to no other file.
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
	 * or Ares's own output streams declare for the object, a writer's lock included.
	 * Fields of other classes are not read, as reading them could load further
	 * classes. The console an Ares stream writes to is left out when it is one Ares
	 * found before it first guarded a test.
	 */
	private static void queueWrappedDestinations(@Nonnull Object current, @Nonnull Deque<Object> pending) {
		for (@Nullable
		Class<?> type = current.getClass(); type != null; type = type.getSuperclass()) {
			if (type.getClassLoader() == null || isAresOutputStream(type)) {
				for (@Nonnull
				java.lang.reflect.Field field : declaredFieldsInNameOrder(type)) {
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
	 * That is the console of the build tool, so it is not followed. Any other stream
	 * they write to is followed as usual.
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
	 * The files a log handler can create, or those it can overwrite: each file it
	 * keeps and its lock file with the unique number zero, every existing entry of
	 * a fitting name, and for new files the folder of the names a higher unique
	 * number gives, as the JDK counts it up while another handler holds the lock.
	 * A handler that writes to its files again needs both rules for all of them.
	 * Any other call keeps its arguments. Too many files are refused.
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
				|| instance instanceof java.nio.file.spi.FileSystemProvider && instance.getClass().getClassLoader() == null;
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
	private static String findProtectedPathOf(boolean onEntries, @Nonnull Object[] values,
			@Nonnull IgnoreValues ignore, @Nonnull String[] protectedPaths, boolean foldersAboveCount) {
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
	 * Tells whether a path is a folder above a protected file under another name, as
	 * a file system can be mounted under a second one, by comparing it once with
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
		if (existing == null || existing.equals(protectedPath)
				|| Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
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
	 * The methods that always open their file for writing. Given no
	 * options they create a missing file or empty an existing one; given options,
	 * the JDK adds {@code WRITE} to them.
	 */
	@Nonnull
	private static final Set<String> WRITE_OPENING_METHODS = Set.of("java.nio.file.Files.write",
			"javax.imageio.ImageIO.write",
			"java.nio.file.Files.writeString", "java.nio.file.Files.newOutputStream",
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
			"java.nio.file.spi.FileSystemProvider.newByteChannel", "java.nio.file.spi.FileSystemProvider.newFileChannel",
			"java.nio.file.spi.FileSystemProvider.newAsynchronousFileChannel",
			"java.nio.file.SecureDirectoryStream.newByteChannel");

	/**
	 * The class every file system provider extends. Its methods open, copy and move
	 * files directly, without going through {@code Files}.
	 */
	@Nonnull
	private static final String FILE_SYSTEM_PROVIDER = "java.nio.file.spi.FileSystemProvider";

	/**
	 * Tells whether a call is made on a file system provider, by the class named at
	 * the call or by the receiver.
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
	 * The interface of a directory stream whose methods open, move and delete
	 * files by a path relative to its directory.
	 */
	@Nonnull
	private static final String SECURE_DIRECTORY_STREAM = "java.nio.file.SecureDirectoryStream";

	/**
	 * The methods that open the file they are given for reading and writing, as
	 * {@code RandomAccessFile} in mode {@code "rw"} does.
	 */
	@Nonnull
	private static final Set<String> READ_WRITE_OPENING_METHODS = Set.of("javax.imageio.ImageIO.createImageOutputStream",
			"javax.imageio.stream.FileImageOutputStream.<init>");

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
	private static final Set<String> NAMED_FILE_READERS = Set.of("com.sun.net.httpserver.SimpleFileServer.createFileHandler",
			"com.sun.net.httpserver.SimpleFileServer.createFileServer", "java.awt.color.ICC_Profile.getInstance",
			"java.lang.classfile.ClassFile.parse", "java.lang.classfile.ClassFile.verify",
			"java.net.http.HttpRequest.BodyPublishers.ofFile", "java.security.KeyStore.Builder.newInstance",
			"java.security.KeyStore.getInstance", "javax.sound.SoundClip.createSoundClip",
			"javax.sound.midi.MidiSystem.getMidiFileFormat", "javax.sound.midi.MidiSystem.getSequence",
			"javax.sound.sampled.AudioSystem.getAudioFileFormat",
			"javax.sound.midi.spi.MidiFileReader.getMidiFileFormat", "javax.sound.midi.spi.MidiFileReader.getSequence",
			"javax.sound.midi.spi.SoundbankReader.getSoundbank",
			"javax.sound.sampled.spi.AudioFileReader.getAudioFileFormat",
			"javax.sound.sampled.spi.AudioFileReader.getAudioInputStream", "javax.swing.ImageIcon.<init>", "javax.xml.catalog.CatalogManager.catalog",
			"javax.xml.catalog.CatalogManager.catalogResolver",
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
	private static final Set<String> NAMED_FILE_WRITERS = Set.of(
			"com.sun.management.HotSpotDiagnosticMXBean.dumpHeap",
			"com.sun.management.HotSpotDiagnosticMXBean.dumpThreads", "java.awt.color.ICC_Profile.write",
			"java.lang.classfile.ClassFile.buildModuleTo", "java.lang.classfile.ClassFile.buildTo",
			"java.net.http.HttpResponse.BodyHandlers.ofFile", "java.net.http.HttpResponse.BodySubscribers.ofFile",
			"javax.sound.midi.MidiSystem.write", "javax.sound.midi.spi.MidiFileWriter.write",
			"javax.sound.sampled.AudioSystem.write", "javax.sound.sampled.spi.AudioFileWriter.write",
			"javax.xml.transform.Transformer.transform", "org.w3c.dom.ls.LSSerializer.writeToURI",
			"jdk.management.jfr.FlightRecorderMXBean.copyTo",
			"javax.xml.transform.stream.StreamResult.<init>", "javax.xml.transform.stream.StreamResult.setSystemId",
			"jdk.jfr.Recording.dump", "jdk.jfr.Recording.setDestination", "jdk.jfr.consumer.RecordingFile.write",
			"jdk.jfr.consumer.RecordingStream.dump", "jdk.management.jfr.RemoteRecordingStream.dump");

	/**
	 * The names of the colour profiles the JDK holds itself.
	 */
	@Nonnull
	private static final Set<String> COLOUR_PROFILES = Set.of("CIEXYZ.pf", "GRAY.pf", "LINEAR_RGB.pf", "PYCC.pf",
			"sRGB.pf");

	/**
	 * The JDK methods that are given a folder and write files of names the code does
	 * not choose into it, so the folder itself is checked.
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
	 * The writers that ask their content something before they open the file. The
	 * others open it first, or take its name and open it after the call.
	 */
	@Nonnull
	private static final Set<String> CONTENT_READING_WRITERS = Set.of("java.lang.classfile.ClassFile.buildModuleTo",
			"java.lang.classfile.ClassFile.buildTo", "javax.sound.midi.MidiSystem.write",
			"javax.sound.sampled.AudioSystem.write", "javax.sound.sampled.spi.AudioFileWriter.write",
			"org.w3c.dom.ls.LSSerializer.writeToURI");

	/**
	 * Tells whether code from outside the JDK can run inside a call before the JDK
	 * opens the file to write, or opens it a second time. That code can put another
	 * file there after the check, so the call needs the overwrite rule even for a
	 * new file.
	 *
	 * @param methodKey  the called method as declaring type and name
	 * @param methodName the called method's name
	 * @param parameters the call arguments
	 * @param instance   the receiver, or {@code null}
	 * @return whether it can
	 */
	private static boolean mayRunOtherCodeBeforeWriting(@Nonnull String methodKey, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nullable Object instance) {
		if (parameters == null || !isAmong(CONTENT_READING_WRITERS, methodKey, methodName, instance)) {
			return false;
		}
		return methodKey.startsWith("java.lang.classfile.ClassFile") || Arrays.stream(parameters)
				.anyMatch(value -> value != null && (!isFromTheJdk(value) || isUnusualSound(value)));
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
			return Arrays.stream(values).anyMatch(JavaAspectJFileSystemAdviceDefinitions::mayRunOtherCodeWhenAsked);
		}
		if (value instanceof CharSequence) {
			return !(value instanceof String || value instanceof StringBuilder || value instanceof StringBuffer);
		}
		if (value instanceof java.awt.image.RenderedImage) {
			return value.getClass() != java.awt.image.BufferedImage.class
					|| ((java.awt.image.BufferedImage) value).getType() == java.awt.image.BufferedImage.TYPE_CUSTOM;
		}
		return (value instanceof java.nio.charset.Charset || value instanceof java.nio.file.attribute.FileAttribute)
				&& !isFromTheJdk(value);
	}

	/**
	 * Begins to hold the file of a call in place if the JDK may run code of the
	 * caller before it opens that file. It does nothing unless Ares enforces a
	 * policy with AspectJ: this code is woven into the caller's class in every
	 * mode, and the instrumentation would take its look at the files for the
	 * caller's.
	 *
	 * @param joinPoint the intercepted call
	 * @return the entry to release after the call, or {@code null}
	 */
	@Nullable
	static Object[] holdTheTarget(@Nonnull JoinPoint joinPoint) {
		if (!"ASPECTJ".equals(getValueFromSettings("aopMode"))) {
			return null;
		}
		String methodName = joinPoint.getSignature().getName();
		Object[] parameters = joinPoint.getArgs();
		if (!mayRunOtherCodeWhenAsked(parameters) && !mayRunOtherCodeBeforeWriting(
				joinPoint.getSignature().getDeclaringTypeName() + "." + methodName, methodName, parameters,
				joinPoint.getTarget())) {
			return null;
		}
		return holdTheTargetOf(parameters, joinPoint.getTarget());
	}

	/**
	 * Ends what {@link #holdTheTarget} began.
	 *
	 * @param held the entry, or {@code null}
	 */
	static void releaseTheTarget(@Nullable Object[] held) {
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
	 * changes on the way to it where that way is plain. Holds nothing if this fails.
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
	 * Returns what a call names files with: files, paths, and open folders, to which
	 * a relative path beside them belongs.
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
	 * ignore the case of letters and know some letters by two spellings, so names with letters
	 * outside ASCII count as the same.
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
	 * elsewhere: it is that file or a folder above it, by whatever name. What cannot
	 * be told counts as yes.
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
						|| canBeTheSameName(partName, name) && Files.exists(above)
								&& Files.isSameFile(above, folder)) {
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
	 * of the caller before it opens a file, the change can make the way to that file
	 * lead elsewhere, and the policy does not allow the same for every file.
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
	 * @param systemMethodToCheck     the calling method
	 * @param studentCalledMethod     the called method, or {@code null}
	 * @param fullMethodSignature     the call's signature
	 * @param thisJoinPoint           the intercepted call
	 */
	private void refuseChangeWhileATargetIsHeld(@Nonnull String action, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nullable Object instance, @Nonnull String systemMethodToCheck,
			@Nullable String studentCalledMethod, @Nonnull String fullMethodSignature,
			@Nonnull JoinPoint thisJoinPoint) {
		if (!changesWhereAPathLeads(action, methodName, parameters)
				|| !changesAHeldWay(methodName, parameters, instance)) {
			return;
		}
		FileTarget target = variableToTarget(instance instanceof File ? instance : parameterAt(parameters, 0), true);
		String changed = target == null ? methodName : target.path().toString();
		throw AresSecurityViolation.create("file", action, changed, localize("security.advice.illegal.file.execution", systemMethodToCheck,
				localizeAction(action), shownPath(changed), describeDeniedCall(thisJoinPoint, fullMethodSignature)
						+ describeCaller(studentCalledMethod),
						localize("security.advice.denial.reason.target.held")));
	}

	/**
	 * Tells whether an argument is a sound whose format has a class from outside
	 * the JDK, or whose length is unknown or very large. The JDK opens the file for
	 * a sound of unknown length again at the end, to write the length. It computes
	 * the size as an {@code int}, which can overflow to the value for an unknown
	 * length. The divisor leaves room for the AIFF writer, which can double the
	 * size, and for the header.
	 *
	 * @param value the argument, of a class of the JDK
	 * @return whether it is
	 */
	private static boolean isUnusualSound(@Nonnull Object value) {
		if (!(value instanceof javax.sound.sampled.AudioInputStream sound)) {
			return false;
		}
		int frameSize = sound.getFormat().getClass() == javax.sound.sampled.AudioFormat.class
				? sound.getFormat().getFrameSize()
				: 0;
		return frameSize <= 0 || sound.getFrameLength() < 0
				|| sound.getFrameLength() > Integer.MAX_VALUE / 4 / frameSize;
	}

	/**
	 * Returns the arguments of a call with a file in place of the text that names
	 * it, for the methods whose text is not their first argument.
	 *
	 * @param methodKey  the called method as declaring type and name
	 * @param methodName the called method's name
	 * @param parameters the call arguments
	 * @param instance   the receiver, or {@code null}
	 * @return the arguments to check
	 */
	@Nonnull
	private static Object[] withNamedFile(@Nonnull String methodKey, @Nonnull String methodName,
			@Nonnull Object[] parameters, @Nullable Object instance) {
		if ("java.awt.color.ICC_Profile.getInstance".equals(methodKey)
				&& parameterAt(parameters, 0) instanceof String profile) {
			File found = colourProfileFile(profile);
			if (found == null && COLOUR_PROFILES.contains(profile)) {
				return new Object[0];
			}
			return found == null ? parameters : new Object[] { found };
		}
		if (!(parameterAt(parameters, 1) instanceof String name)) {
			return parameters;
		}
		if (isAmong(Set.of("jdk.management.jfr.FlightRecorderMXBean.copyTo"), methodKey, methodName, instance)) {
			return new Object[] { new File(name) };
		}
		if (isAmong(Set.of("org.w3c.dom.ls.LSSerializer.writeToURI"), methodKey, methodName, instance)) {
			return new Object[] { fileAtAddress(name, instance != null && isFromTheJdk(instance)) };
		}
		return parameters;
	}

	/**
	 * Returns the file the JDK's XML serializer opens for a text address, a plain
	 * name or a {@code file:} address. The JDK writes a space as {@code %20}, never
	 * decodes, and drops what follows a {@code ?} or {@code #}. Where the text could
	 * be read in another way, the root of the file system stands for it. The policy
	 * file lies below that root, so no policy allows such a call.
	 *
	 * @param address      the address
	 * @param readByTheJdk whether the serializer is one of the JDK
	 * @return the file, or {@code null} for an address on the network
	 */
	@Nullable
	private static File fileAtAddress(@Nonnull String address, boolean readByTheJdk) {
		if (address.matches("(?is)(https?|ftp):.+")) {
			return null;
		}
		boolean hasScheme = address.startsWith("file:") && address.length() > "file:".length();
		String text = hasScheme ? address.substring("file:".length()).replaceFirst("^///", "/") : address;
		String shown = text.replace('\\', '/');
		if (File.separatorChar == '\\') {
			shown = shown.replaceFirst("^/?[A-Za-z]:(?=/)", "");
		}
		if (shown.matches(hasScheme ? "(?s)//.*|.*:.*" : "(?s)[^/]*:.*")
				|| shown.matches("(?is).*(\\p{Cntrl}|%(2[ef]|5c)).*")
				|| !readByTheJdk && text.matches("(?s).*[%?#\\\\ ].*")) {
			return new File(File.separator).getAbsoluteFile();
		}
		return new File(new File(text).getAbsolutePath().replace(" ", "%20").replace('\\', '/').replaceFirst("(?s)[?#].*",
				""));
	}

	/**
	 * The table of the system properties when this aspect was first used. The code
	 * can put a table of its own in its place, which then answers the JDK.
	 */
	@Nonnull
	private static final Object SYSTEM_PROPERTIES = System.getProperties();

	/**
	 * Returns the file the JDK reads a colour profile from: the named one, or else
	 * the first of that name below the folders of {@code java.iccprofile.path} and
	 * then of {@code java.class.path}. Where the table of the properties was
	 * replaced, the root of the file system stands for it, so only a policy that
	 * allows every file allows the call.
	 *
	 * @param name the name given to the JDK
	 * @return the file, or {@code null} if the JDK finds none
	 */
	@Nullable
	private static File colourProfileFile(@Nonnull String name) {
		File named = new File(name);
		if (named.isAbsolute() || named.isFile()) {
			return named;
		}
		if (System.getProperties() != SYSTEM_PROPERTIES) {
			return new File(File.separator).getAbsoluteFile();
		}
		for (String property : List.of("java.iccprofile.path", "java.class.path")) {
			for (String folder : System.getProperty(property, "").split(File.pathSeparator)) {
				File candidate = new File(folder + File.separator + name);
				if (!folder.isEmpty() && candidate.isFile()
						&& ("java.class.path".equals(property) || isBelow(candidate, folder))) {
					return candidate;
				}
			}
		}
		return null;
	}

	/**
	 * Tells whether a file really lies below a folder, with links followed, as the
	 * JDK asks for a colour profile.
	 *
	 * @param file   the file
	 * @param folder the folder
	 * @return whether it does
	 */
	private static boolean isBelow(@Nonnull File file, @Nonnull String folder) {
		try {
			String real = new File(folder).getCanonicalPath();
			return file.getCanonicalPath().startsWith(real.endsWith(File.separator) ? real : real + File.separator);
		} catch (IOException unresolvable) {
			return false;
		}
	}

	/**
	 * Selects the file among the arguments of such a call: the first {@code File}
	 * or {@code Path} or list of addresses, otherwise a file name or address in first
	 * place. A type, a
	 * description or an open stream is no path.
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
	 * Returns the actions of writing files into a folder: a create, an overwrite, or
	 * both, as the options say. Without options both are checked.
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
	 * The process redirects that send a process's output to a file, creating it
	 * if it is missing. They are checked like any other opening for writing; the
	 * JDK opens the file only when the process starts, natively on Windows.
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
	 * channel or a {@code RandomAccessFile}. Such a write is allowed where the
	 * policy lets the file be overwritten, or where a checked opening of the code
	 * created the file under a create rule.
	 *
	 * @param action   the action being checked
	 * @param instance the receiver of the call
	 * @return whether the call writes through an open file
	 */
	private static boolean isWriteThroughOpenFile(@Nonnull String action, @Nullable Object instance) {
		return "overwrite".equals(action) && (instance instanceof FileChannel
				|| instance instanceof java.nio.channels.AsynchronousFileChannel
				|| instance instanceof java.io.RandomAccessFile);
	}

	/**
	 * The new file whose opening Ares allowed on this thread, by its real absolute
	 * path, until that opening returns or fails.
	 */
	@Nonnull
	private static final ThreadLocal<String> ALLOWED_CREATION = new ThreadLocal<>();

	/**
	 * The open files whose opening Ares allowed as the creation of a new file, held
	 * weakly. Only such a handle gets the create allowance for a write through it,
	 * so a handle the test class opened needs the overwrite rule. Only objects of
	 * classes the JDK's boot loader defined go in or are looked up, so the map never
	 * calls a {@code hashCode} the student wrote.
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
	 * The map classes of the JDK that answer a look-up of a text without running
	 * code of their keys or values. A class of the code that extends one is not
	 * among them.
	 */
	@Nonnull
	private static final Set<Class<?>> PLAIN_MAPS = Set.of(HashMap.class, LinkedHashMap.class,
			Collections.emptyMap().getClass(), Collections.singletonMap("", "").getClass(), Map.of().getClass(),
			Map.of("", "").getClass());

	/**
	 * The character sets that the JDK finds without asking a provider.
	 */
	@Nonnull
	private static final Set<String> PLAIN_ENCODINGS = Set.of("UTF-8", "US-ASCII", "ISO-8859-1");

	/**
	 * Tells whether the JDK can read the settings of an opening without running code
	 * from outside the JDK: a plain map from texts to texts, numbers or booleans,
	 * whose encoding, if any, is one the JDK always has.
	 *
	 * @param settings the second argument of the opening, or {@code null}
	 * @return whether they are plain
	 */
	private static boolean areSettingsPlain(@Nullable Object settings) {
		if (settings == null) {
			return true;
		}
		if (!PLAIN_MAPS.contains(settings.getClass())) {
			return false;
		}
		for (Map.Entry<?, ?> setting : ((Map<?, ?>) settings).entrySet()) {
			@Nullable
			Object value = setting.getValue();
			boolean isText = value instanceof String;
			if (!(setting.getKey() instanceof String name)
					|| !isText && ("encoding".equals(name) || !(value instanceof Boolean || value instanceof Integer))
					|| "encoding".equals(name) && !PLAIN_ENCODINGS.contains(value)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Returns the arguments of an opening with the archive's path in place of a
	 * {@code jar:} address, so an archive opened by its address is checked like one
	 * opened by its path. Any other call keeps its arguments, and so does an address
	 * that names no file or that a provider from outside the JDK reads.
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
	 * Notes the archive that an allowed {@code newFileSystem} call is about to open.
	 * A link, an archive inside another one, and a call that lets a provider, a
	 * class loader or settings from outside the JDK take part are not noted, so
	 * their inside stays refused.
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
				|| Arrays.stream(parameters).anyMatch(ClassLoader.class::isInstance)
				|| !areSettingsPlain(parameterAt(parameters, 1))) {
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
	 * Tells whether a class loader of the JDK defined an object's class, and the
	 * class is no proxy, which runs the code of whoever made it.
	 *
	 * @param object the object
	 * @return whether it did
	 */
	private static boolean isFromTheJdk(@Nonnull Object object) {
		ClassLoader loader = object.getClass().getClassLoader();
		return (loader == null || loader == ClassLoader.getPlatformClassLoader())
				&& !java.lang.reflect.Proxy.isProxyClass(object.getClass());
	}

	/**
	 * Tells whether a file system provider comes from outside the JDK. A call that
	 * names no provider asks them all, and such a provider can return the file
	 * system of another archive than the one named. Its inside then stays refused.
	 *
	 * @param providers the installed providers
	 * @return whether one of them is not the JDK's own
	 */
	private static boolean isAnyFromOutsideTheJdk(@Nonnull List<?> providers) {
		return !providers.stream().allMatch(provider -> isFromTheJdk(provider));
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
	 * Remembers the handle an opening returned, if Ares allowed that opening on this
	 * thread to create the very file the handle has open. A failed opening only
	 * drops the note, so it grants nothing.
	 *
	 * @param handle the returned handle or the new object, or {@code null}
	 * @param failed whether the opening threw
	 */
	static void rememberCreatedHandle(@Nullable Object handle, boolean failed) {
		@Nullable
		String created = ALLOWED_CREATION.get();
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
	}

	/**
	 * Remembers what an opening returned, see {@link #rememberCreatedHandle}. A
	 * call that names no provider asks them all, so with one from outside the JDK
	 * the archive is not remembered.
	 *
	 * @param result     what the call returned
	 * @param withObject whether it was called on an object, such as a provider
	 */
	static void rememberOpened(@Nullable Object result, boolean withObject) {
		if (result instanceof FileSystem && !withObject
				&& isAnyFromOutsideTheJdk(java.nio.file.spi.FileSystemProvider.installedProviders())) {
			ARCHIVE_BEING_OPENED.remove();
		}
		rememberCreatedHandle(result, false);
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
	private boolean checkCopyOrTransferSpecialCase(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nullable Object instance,
			@Nonnull String systemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature, @Nonnull JoinPoint thisJoinPoint) {
		boolean filesOrProvider = isFilesOrProvider(declaringTypeName, instance);
		boolean secureDirectory = instance instanceof java.nio.file.SecureDirectoryStream;
		if ((filesOrProvider || secureDirectory) && "move".equals(methodName)) {
			checkMoveRole(action, parameters, secureDirectory ? 2 : 1, secureDirectory, systemMethodToCheck,
					studentCalledMethod, fullMethodSignature, thisJoinPoint);
			return true;
		}
		if (instance instanceof File && "renameTo".equals(methodName)) {
			checkMoveRole(action,
					new Object[] { instance, parameterAt(parameters, 0), StandardCopyOption.REPLACE_EXISTING }, 1, false,
					systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			return true;
		}
		if (filesOrProvider && "copy".equals(methodName)) {
			if ("read".equals(action)) {
				// source (index 0). The other overloads' index-0 argument
				// (InputStream) is not Path-shaped and resolves to no target, so this
				// is a safe no-op for them.
				checkSinglePathRole("read", getValueFromSettings("pathsAllowedToBeRead"),
						isolateParameter(parameters, 0), false, systemMethodToCheck, studentCalledMethod,
						fullMethodSignature, thisJoinPoint);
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
						systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			} else {
				throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
			}
			return true;
		}
		if (("java.nio.channels.FileChannel".equals(declaringTypeName) || instance instanceof FileChannel)
				&& ("transferTo".equals(methodName) || "transferFrom".equals(methodName))) {
			checkTransferRole(action, "transferTo".equals(methodName), parameters, instance, systemMethodToCheck,
					studentCalledMethod, fullMethodSignature, thisJoinPoint);
			return true;
		}
		return false;
	}

	/**
	 * Checks one side of a move: reading or deleting the source, or writing the
	 * target. The move acts on the entries, so a link is deleted or replaced at its
	 * own place, and only a read follows it, see {@link #movedEntry}.
	 *
	 * @param action              the action
	 * @param parameters          the arguments
	 * @param targetIndex         the target's index
	 * @param secureDirectory     whether a secure directory moves
	 * @param systemMethodToCheck the refused method
	 * @param studentCalledMethod the caller
	 * @param fullMethodSignature the signature
	 * @param thisJoinPoint       the call
	 * @throws SecurityException if forbidden
	 */
	private void checkMoveRole(@Nonnull String action, @Nullable Object[] parameters, int targetIndex,
			boolean secureDirectory, @Nonnull String systemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature, @Nonnull JoinPoint thisJoinPoint) {
		Object[] source = isolateParameter(parameters, 0);
		if (secureDirectory) {
			refuseRelativeSecureDirectoryPaths(action, parameters, systemMethodToCheck, studentCalledMethod,
					fullMethodSignature, thisJoinPoint);
		}
		switch (action) {
		case "read" -> checkSinglePathRole("read", getValueFromSettings("pathsAllowedToBeRead"), movedEntry(source), false,
				systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
		case "delete" -> checkSinglePathRole("delete", getValueFromSettings("pathsAllowedToBeDeleted"), source, true,
				systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
		case "overwrite" -> {
			Object[] target = isolateParameter(parameters, targetIndex);
			boolean replacesLink = replacesALink(parameters, target, secureDirectory);
			String targetAction = replacesLink ? "overwrite" : resolveWriteAction(target, IgnoreValues.NONE);
			String settingKey = "overwrite".equals(targetAction) ? "pathsAllowedToBeOverwritten"
					: "pathsAllowedToBeCreated";
			checkSinglePathRole(targetAction, getValueFromSettings(settingKey), target, true, true,
					systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
		}
		default -> throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
		}
	}

	/**
	 * Checks the sides of a channel transfer that the firing action stands for.
	 * {@code transferTo} reads its own file and writes the target channel:
	 * the read firing checks the read and a network target, the overwrite firing
	 * a file target. {@code transferFrom} fires as an overwrite only and checks
	 * its own file, a file source for reading and a network source.
	 *
	 * @param action              the firing action: read or overwrite
	 * @param transferTo          whether the call is {@code transferTo}
	 * @param parameters          the call's arguments
	 * @param instance            the file channel the call is made on
	 * @param systemMethodToCheck the method named in a refusal
	 * @param studentCalledMethod the student method that made the call
	 * @param fullMethodSignature the called method's signature
	 * @param thisJoinPoint       the intercepted call
	 * @throws SecurityException if the policy forbids a side
	 */
	private void checkTransferRole(@Nonnull String action, boolean transferTo, @Nullable Object[] parameters,
			@Nullable Object instance, @Nonnull String systemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature, @Nonnull JoinPoint thisJoinPoint) {
		Object[] receiver = instance == null ? new Object[0] : new Object[] { instance };
		Object[] other = isolateParameter(parameters, transferTo ? 2 : 0);
		Object[] otherFile = other.length == 1 && other[0] instanceof FileChannel ? other : new Object[0];
		if (transferTo && "read".equals(action)) {
			checkSinglePathRole("read", getValueFromSettings("pathsAllowedToBeRead"), receiver, false,
					systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			checkNetworkPeer("send", other, systemMethodToCheck, studentCalledMethod, thisJoinPoint);
		} else if (transferTo && "overwrite".equals(action)) {
			checkSinglePathRole("overwrite", pathsAllowedForWriteThrough(other.length == 1 ? other[0] : null), otherFile, false,
					systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
		} else if (!transferTo && "overwrite".equals(action)) {
			checkSinglePathRole("overwrite", pathsAllowedForWriteThrough(instance), receiver, false,
					systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			checkSinglePathRole("read", getValueFromSettings("pathsAllowedToBeRead"), otherFile, false,
					systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			checkNetworkPeer("receive", other, systemMethodToCheck, studentCalledMethod, thisJoinPoint);
		} else {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
		}
	}

	/**
	 * Checks a network channel on the other side of a transfer against the
	 * network permissions. Anything else is left alone.
	 *
	 * @param action              {@code send} or {@code receive}
	 * @param other               the other side, as a one-element array or empty
	 * @param systemMethodToCheck the method named in a refusal
	 * @param studentCalledMethod the student method that made the call
	 * @param thisJoinPoint       the intercepted call
	 * @throws SecurityException if the policy forbids that peer
	 */
	private static void checkNetworkPeer(@Nonnull String action, @Nonnull Object[] other,
			@Nonnull String systemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull JoinPoint thisJoinPoint) {
		if (other.length == 1 && other[0] instanceof java.nio.channels.NetworkChannel) {
			JavaAspectJNetworkSystemAdviceDefinitions.checkChannelPeerWithinAdvice(action, other[0], thisJoinPoint,
					systemMethodToCheck, studentCalledMethod);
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
	 * @param action              the action being checked
	 * @param parameters          the call's arguments
	 * @param systemMethodToCheck the method named in a refusal
	 * @param studentCalledMethod the student method that made the call
	 * @param fullMethodSignature the called method's signature
	 * @param thisJoinPoint       the intercepted call
	 * @throws SecurityException for a relative path
	 */
	private static void refuseRelativeSecureDirectoryPaths(@Nonnull String action, @Nullable Object[] parameters,
			@Nonnull String systemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature, @Nonnull JoinPoint thisJoinPoint) {
		@Nullable
		String[] allowedPaths = getValueFromSettings(settingKeyOf(action));
		if (parameters == null || allowsAllPaths(allowedPaths)) {
			return;
		}
		for (Object parameter : parameters) {
			if (parameter instanceof Path path) {
				requireTrustedRuntimeType(path);
				if (!path.isAbsolute()) {
					throw AresSecurityViolation.create("file", action, path, localize("security.advice.illegal.file.execution",
							systemMethodToCheck, localizeAction(action), shownPath(path.toString()),
							describeDeniedCall(thisJoinPoint, fullMethodSignature)
									+ describeCaller(studentCalledMethod),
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
	private void checkSinglePathRole(@Nonnull String actionLabel, @Nullable String[] allowedPaths,
			@Nonnull Object[] candidates, boolean allowNonExistingPaths, @Nonnull String systemMethodToCheck,
			@Nullable String studentCalledMethod, @Nonnull String fullMethodSignature,
			@Nonnull JoinPoint thisJoinPoint) {
		checkSinglePathRole(actionLabel, allowedPaths, candidates, allowNonExistingPaths, "delete".equals(actionLabel),
				systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
	}

	/**
	 * Checks one side of a call against the given allow-list, as the overload
	 * without {@code onEntries} does, and says whether the call acts on the
	 * candidates' entries, so a link among them counts at its own place.
	 */
	private void checkSinglePathRole(@Nonnull String actionLabel, @Nullable String[] allowedPaths,
			@Nonnull Object[] candidates, boolean allowNonExistingPaths, boolean onEntries,
			@Nonnull String systemMethodToCheck,
			@Nullable String studentCalledMethod, @Nonnull String fullMethodSignature,
			@Nonnull JoinPoint thisJoinPoint) {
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
		refusePathRole(actionLabel, noAllowRuleConfigured, violation, systemMethodToCheck, studentCalledMethod,
				fullMethodSignature, thisJoinPoint);
	}

	/**
	 * Checks the place of a link that {@code ImageIO.write} is given as its file.
	 * The JDK deletes the link and makes a new file there, so the link itself is
	 * overwritten. The file it leads to is checked as well, since the JDK writes to
	 * it when it cannot delete the link.
	 */
	private void checkLinkReplacedByPicture(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nonnull String systemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature,
			@Nonnull JoinPoint thisJoinPoint) {
		if (!"javax.imageio.ImageIO".equals(declaringTypeName) || !"write".equals(methodName)
				|| !(parameterAt(parameters, 2) instanceof File file)) {
			return;
		}
		FileTarget target = variableToTarget(file, true);
		if (target != null && Files.isSymbolicLink(target.path())) {
			checkSinglePathRole("overwrite", getValueFromSettings("pathsAllowedToBeOverwritten"), new Object[] { file },
					true, true, systemMethodToCheck, studentCalledMethod, fullMethodSignature,
					thisJoinPoint);
		}
	}

	/**
	 * Refuses one path of a call. The text is built only here, once the call is
	 * refused.
	 *
	 * @param actionLabel           the refused action
	 * @param noAllowRuleConfigured whether the policy lists nothing for it
	 * @param violation             the refused path, as shown
	 * @param systemMethodToCheck   the method named in the refusal
	 * @param studentCalledMethod   the student method
	 * @param fullMethodSignature   the signature
	 * @param thisJoinPoint         the join point
	 * @throws SecurityException always
	 */
	private void refusePathRole(@Nonnull String actionLabel, boolean noAllowRuleConfigured,
			@Nonnull String violation, @Nonnull String systemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature, @Nonnull JoinPoint thisJoinPoint) {
		throw AresSecurityViolation.create("file", actionLabel, violation, localize("security.advice.illegal.file.execution", systemMethodToCheck,
				localizeAction(actionLabel), shownPath(violation), describeDeniedCall(thisJoinPoint, fullMethodSignature)
						+ describeCaller(studentCalledMethod),
						buildDenialReason("file", actionLabel, noAllowRuleConfigured)));
	}

	/**
	 * Returns {@code true} if {@code parameters} contains
	 * {@link StandardCopyOption#REPLACE_EXISTING}, scanning into varargs arrays.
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
	 * Checks a link: a symbolic link needs create on name and target, a hard link
	 * create on its name and overwrite on the original.
	 *
	 * @param action the action
	 * @param declaringTypeName the class
	 * @param methodName the method
	 * @param parameters the arguments
	 * @param instance the receiver, or {@code null}
	 * @param methodToCheck named in a refusal
	 * @param studentCalledMethod the student method
	 * @param fullMethodSignature the signature
	 * @param thisJoinPoint the join point
	 * @return whether it was a link
	 */
	private boolean checkLinkSpecialCase(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nullable Object instance,
			@Nonnull String methodToCheck, @Nullable String studentCalledMethod, @Nonnull String fullMethodSignature,
			@Nonnull JoinPoint thisJoinPoint) {
		if (!"create".equals(action) || !isFilesOrProvider(declaringTypeName, instance)) {
			return false;
		}
		if ("createSymbolicLink".equals(methodName)) {
			checkSinglePathRole("create", getValueFromSettings("pathsAllowedToBeCreated"), isolateParameter(parameters, 0), true,
					methodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			@Nullable
			Object target = parameterAt(parameters, 1);
			@Nullable
			Object where = target instanceof Path ? linkTargetAsTheSystemReadsIt(parameterAt(parameters, 0), target)
					: target;
			if (target instanceof Path && where == null) {
				@Nullable
				String[] created = getValueFromSettings("pathsAllowedToBeCreated");
				refusePathRole("create", created == null || created.length == 0, target.toString(), methodToCheck,
						studentCalledMethod, fullMethodSignature, thisJoinPoint);
			}
			checkSinglePathRole("create", getValueFromSettings("pathsAllowedToBeCreated"), where == null ? new Object[0] : new Object[] { where },
					true, methodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			return true;
		}
		if ("createLink".equals(methodName)) {
			checkSinglePathRole("create", getValueFromSettings("pathsAllowedToBeCreated"), isolateParameter(parameters, 0), true,
					methodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			checkSinglePathRole("overwrite", getValueFromSettings("pathsAllowedToBeOverwritten"), isolateParameter(parameters, 1), false,
					methodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			checkNameAddsNoAccess(isolateParameter(parameters, 0), isolateParameter(parameters, 1), methodToCheck,
					studentCalledMethod, fullMethodSignature, thisJoinPoint);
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
	 * The most links one path may pass through before it counts as a loop, as on
	 * Linux.
	 */
	private static final int MAX_LINK_HOPS = 40;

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
	 * @param absolute           the absolute path, not normalised
	 * @param refuseParentSteps  whether a {@code ..} on the way gives {@code null}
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
	 * @return where the walk goes on: the link's folder, or the root of an
	 *         absolute link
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
	 * @param newName the new name
	 * @param original the file, as given for a hard link, through {@link #movedEntry} for a move
	 * @param methodToCheck named in a refusal
	 * @param studentCalledMethod the student method
	 * @param fullMethodSignature the signature
	 * @param thisJoinPoint the join point
	 * @throws SecurityException if refused
	 */
	private void checkNameAddsNoAccess(@Nonnull Object[] newName, @Nonnull Object[] original,
			@Nonnull String methodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature,
			@Nonnull JoinPoint thisJoinPoint) {
		for (String[] access : new String[][] { { "read", "pathsAllowedToBeRead" },
				{ "execute", "pathsAllowedToBeExecuted" } }) {
			if (checkIfVariableCriteriaIsViolated(asEntries(newName), getValueFromSettings(access[1]),
					IgnoreValues.NONE, true) == null) {
				checkSinglePathRole(access[0], getValueFromSettings(access[1]), original, false, methodToCheck, studentCalledMethod,
						fullMethodSignature, thisJoinPoint);
			}
		}
	}

	/**
	 * Refuses a move whose destination may be read or run where the moved file may
	 * not.
	 *
	 * @param action the action
	 * @param declaringTypeName the class
	 * @param methodName the method
	 * @param parameters the arguments
	 * @param instance the moved file for renameTo
	 * @param methodToCheck named in a refusal
	 * @param studentCalledMethod the student method
	 * @param fullMethodSignature the signature
	 * @param thisJoinPoint the join point
	 */
	private void checkMoveAddsNoAccess(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nullable Object instance,
			@Nonnull String methodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature,
			@Nonnull JoinPoint thisJoinPoint) {
		if (!"overwrite".equals(action)) {
			return;
		}
		boolean secureDirectory = instance instanceof java.nio.file.SecureDirectoryStream;
		if (isDirectoryModelRename(declaringTypeName, methodName, instance)
				|| "move".equals(methodName) && (secureDirectory || isFilesOrProvider(declaringTypeName, instance))) {
			if (secureDirectory) {
				refuseRelativeNamesThatMayAddAccess(parameters, methodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			}
			Object[] moved = isolateParameter(parameters, 0);
			Object[] newName = isolateParameter(parameters, secureDirectory ? 2 : 1);
			checkNameAddsNoAccess(newName, movedEntry(moved), methodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			checkMovedFolderAddsNoAccess(newName, moved, methodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
		} else if ("renameTo".equals(methodName) && "java.io.File".equals(declaringTypeName) && instance != null) {
			checkNameAddsNoAccess(isolateParameter(parameters, 0), movedEntry(new Object[] { instance }),
					methodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			checkMovedFolderAddsNoAccess(isolateParameter(parameters, 0), new Object[] { instance }, methodToCheck,
					studentCalledMethod, fullMethodSignature, thisJoinPoint);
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
	 * @param thisJoinPoint       the join point
	 * @throws SecurityException if refused
	 */
	private void refuseRelativeNamesThatMayAddAccess(@Nullable Object[] parameters,
			@Nonnull String methodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature,
			@Nonnull JoinPoint thisJoinPoint) {
		refuseRelativeSecureDirectoryPaths("overwrite", parameters, methodToCheck, studentCalledMethod,
				fullMethodSignature, thisJoinPoint);
		for (String action : new String[] { "read", "execute" }) {
			@Nullable
			String[] allowedPaths = getValueFromSettings(settingKeyOf(action));
			if (allowedPaths != null && allowedPaths.length > 0) {
				refuseRelativeSecureDirectoryPaths(action, parameters, methodToCheck, studentCalledMethod,
						fullMethodSignature, thisJoinPoint);
			}
		}
	}

	/**
	 * Refuses moving a folder onto a place where a permission names something
	 * inside it, unless the file that lands there may already be read or run at
	 * its old place. A file the folder surely does not hold adds no access and is
	 * not checked; one whose presence cannot be told, as in a folder that may not
	 * be searched, is checked as if it were there.
	 *
	 * @param newName             the new name
	 * @param original            the folder
	 * @param methodToCheck       named in a refusal
	 * @param studentCalledMethod the student method
	 * @param fullMethodSignature the signature
	 * @param thisJoinPoint       the join point
	 * @throws SecurityException if refused
	 */
	private void checkMovedFolderAddsNoAccess(@Nonnull Object[] newName, @Nonnull Object[] original,
			@Nonnull String methodToCheck, @Nullable String studentCalledMethod, @Nonnull String fullMethodSignature,
			@Nonnull JoinPoint thisJoinPoint) {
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
					checkSinglePathRole(access[0], getValueFromSettings(access[1]), movedEntry(new Object[] { source }), false, methodToCheck,
							studentCalledMethod, fullMethodSignature, thisJoinPoint);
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
	 * Returns an argument, or {@code null} when the call has none at that place.
	 *
	 * @param parameters the arguments
	 * @param index      the place
	 * @return the argument, or {@code null}
	 */
	@Nullable
	private static Object parameterAt(@Nullable Object[] parameters, int index) {
		return parameters == null || index < 0 || index >= parameters.length ? null : parameters[index];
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
	private boolean checkTempFolderCreationSpecialCase(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object[] parameters, @Nonnull String systemMethodToCheck,
			@Nullable String studentCalledMethod, @Nonnull String fullMethodSignature, @Nonnull JoinPoint thisJoinPoint) {
		if (!isTempFolderCreation(declaringTypeName + "." + methodName)) {
			return false;
		}
		if (!"create".equals(action)) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", action));
		}
		int count = parameters == null ? -1 : parameters.length;
		if (count != 2 && !(count == 3 && parameters[0] instanceof Path)) {
			throw AresSecurityViolation.create(UNINSPECTABLE, "create", fullMethodSignature,
					localize("security.advice.file.system.malformed.temp.file.creation", systemMethodToCheck,
							fullMethodSignature));
		}
		Object folder = count == 3 ? parameters[0] : resolveDefaultTempDirectory(declaringTypeName);
		checkSinglePathRole("create", getValueFromSettings("pathsAllowedToBeCreated"), new Object[] { folder }, true,
				systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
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
				localizeAction("create"), shownPath(violation), describeDeniedCall(thisJoinPoint, fullMethodSignature)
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
	 * Returns the declared parameter types of the intercepted method or
	 * constructor, as the JVM names them, or none for any other join point.
	 *
	 * @param signature the signature of the join point
	 * @return the type names
	 */
	@Nonnull
	private static String[] parameterTypeNames(@Nonnull org.aspectj.lang.Signature signature) {
		if (!(signature instanceof CodeSignature code) || code.getParameterTypes() == null) {
			return new String[0];
		}
		Class<?>[] types = code.getParameterTypes();
		String[] names = new String[types.length];
		for (int i = 0; i < types.length; i++) {
			names[i] = types[i].getName();
		}
		return names;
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
			return List.of(Map.entry(mapMode == FileChannel.MapMode.READ_ONLY ? "read" : "overwrite", false));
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
	 * Collects the standard open options of a call from its option parameter
	 * alone: an array of options, or the option set of an opening. No other
	 * argument is read, so the check walks no collection the code made, such as
	 * the lines of {@code Files.write}.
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
	 * Returns the option set of an opening as the JDK gets it: the copy the around
	 * advice below made of this very set, or a set whose walking runs no code of
	 * the supervised code, exactly a {@code HashSet} or an {@code EnumSet}. Any
	 * other set means an opening whose options were not copied, and is refused.
	 *
	 * @param options the option set the call was given, or {@code null}
	 * @return the set to read, or an empty list for {@code null}
	 * @throws SecurityException for any other set
	 */
	@Nonnull
	private static Iterable<?> optionSetToRead(@Nullable Object options) {
		if (options == null) {
			return List.of();
		}
		@Nullable
		Object[] copy = OPTION_SET_COPY.get();
		if (copy != null && copy[0] == options) {
			return (Set<?>) copy[1];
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
		checkFileSystemInteraction(action, thisJoinPoint, thisJoinPoint.getArgs());
	}

	/**
	 * Checks a call like {@link #checkFileSystemInteraction(String, JoinPoint)},
	 * with other values in place of its arguments.
	 *
	 * @param action        the raw action name, which drives every decision
	 * @param thisJoinPoint the join point of the intercepted call
	 * @param parameters    the values to check as the arguments
	 */
	private void checkFileSystemInteraction(@Nonnull String action, @Nonnull JoinPoint thisJoinPoint,
			@Nonnull Object[] parameters) {
		// Re-entrancy guard: under load-time weaving the advice body's own file-system
		// and stack-walk work is itself woven and re-enters this advice on the same
		// thread, causing unbounded recursion (and ClassCircularityError during class
		// loading). Skip nested invocations (trusted Ares internals); enforce only the
		// outermost one.
		if (JavaAspectJRewrittenClasses.isConstructorOf(thisJoinPoint.getSignature())) {
			return;
		}
		checkOutermostInteraction(action, thisJoinPoint, parameters);
	}

	/**
	 * Checks a file unless a check already runs on this thread.
	 *
	 * @param action        the raw action name
	 * @param thisJoinPoint the join point that led to the file
	 * @param parameters    the values to check
	 */
	private void checkOutermostInteraction(@Nonnull String action, @Nonnull JoinPoint thisJoinPoint,
			@Nonnull Object[] parameters) {
		if (isAdviceInProgress()) {
			return;
		}
		initialiseJdkFileTempDirectoryBeforeTheGuard(thisJoinPoint);
		if (!enterAdvice()) {
			return;
		}
		try {
			checkFileSystemInteractionImpl(action, thisJoinPoint, parameters);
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
	 * One Ares cannot read gets a NUL character, which no path can hold, so it stays
	 * an unreadable name and needs the rule for every path. A network address that is no valid file name
	 * is no file. Any other text stays as it is.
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
	 * Writes a refused value as text for a message. A URL is written from its parts,
	 * since its own text comes from its handler, which the code under test may have
	 * made and which would run unchecked here.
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
	private static List<String> actionsOnAnUnreadableName(
			@Nonnull List<Map.Entry<String, Boolean>> effectiveActions) {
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
	 * The JDK classes whose constructors open the file a text names. AspectJ sees
	 * only the outermost constructor of a class built on one of them.
	 */
	@Nonnull
	private static final Set<String> CLASSES_OPENING_A_NAMED_FILE = Set.of("java.io.FileInputStream",
			"java.io.FileOutputStream", "java.io.FileReader", "java.io.FileWriter", "java.io.PrintStream",
			"java.io.PrintWriter", "java.io.RandomAccessFile", "java.util.Formatter",
			"java.util.logging.FileHandler", "java.util.zip.ZipFile", "java.util.jar.JarFile",
			"javax.imageio.stream.FileImageInputStream", "javax.imageio.stream.FileImageOutputStream");

	/**
	 * Tells whether a text given to a call can name a file. The name of a resource
	 * and the parts of a temporary file's name are none, nor is a text given to the
	 * constructor of a class built on a JDK class that opens no file by name.
	 *
	 * @param declaringType the method's class
	 * @param methodName    the method
	 * @return whether it can
	 */
	private static boolean takesTextAsAFileName(@Nonnull Class<?> declaringType, @Nonnull String methodName) {
		if (!"<init>".equals(methodName)) {
			return !"getResourceAsStream".equals(methodName)
					&& !isTempFileCreation(declaringType.getName(), methodName);
		}
		Class<?> jdkClass = declaringType;
		while (jdkClass.getClassLoader() != null
				&& jdkClass.getClassLoader() != ClassLoader.getPlatformClassLoader()) {
			jdkClass = jdkClass.getSuperclass();
		}
		return jdkClass == declaringType || CLASSES_OPENING_A_NAMED_FILE.contains(jdkClass.getName());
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
			@Nonnull String fullMethodSignature, @Nonnull JoinPoint thisJoinPoint) {
		if (isPreferencesBackingStore(declaringTypeName)) {
			return;
		}
		@Nullable
		String name = unreadableName(instance, true);
		if (name == null && parameters != null && parameters.length > 0) {
			name = unreadableName(
					filterVariables(parameters,
							parameterIgnoreValues(extractMethodNameWithoutModifiers(fullMethodSignature), methodName,
									parameters, instance)),
					takesTextAsAFileName(thisJoinPoint.getSignature().getDeclaringType(), methodName));
		}
		if (name == null) {
			return;
		}
		for (String action : actionsOnAnUnreadableName(effectiveActions)) {
			refuseUnreadableName(action, name, getValueFromSettings(settingKeyOf(action)), methodToCheck,
					studentCalledMethod, fullMethodSignature, thisJoinPoint);
		}
	}

	/**
	 * Refuses one action on an unreadable name, or on what a catalogue leads to,
	 * unless the action is allowed for every path.
	 *
	 * @param action              the action
	 * @param name                the name
	 * @param allowedPaths        the allowed paths, or {@code null}
	 * @param methodToCheck       named in a refusal
	 * @param studentCalledMethod the student method
	 * @param fullMethodSignature the signature
	 * @param thisJoinPoint       the join point
	 * @throws SecurityException if refused
	 */
	private static void refuseUnreadableName(@Nonnull String action, @Nonnull String name,
			@Nullable String[] allowedPaths, @Nonnull String methodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature, @Nonnull JoinPoint thisJoinPoint) {
		if (allowsAllPaths(allowedPaths)) {
			return;
		}
		throw AresSecurityViolation.create("file", action, name,
				localize("security.advice.illegal.file.execution", methodToCheck, localizeAction(action),
						shownOnOneLine(name),
						describeDeniedCall(thisJoinPoint, fullMethodSignature) + describeCaller(studentCalledMethod),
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
	 * Checks a question about a file, such as whether it exists, against every
	 * path a file rule names. Each argument and the receiver are checked on their
	 * own, a path inside an open archive by the archive. The JDK's own files and the Maven archives stay answerable.
	 *
	 * @param methodName          the method
	 * @param parameters          the arguments
	 * @param instance            the receiver
	 * @param systemMethodToCheck the student method
	 * @param studentCalledMethod the method it called
	 * @param fullMethodSignature the full signature
	 * @param thisJoinPoint       the join point
	 */
	private static void checkInspection(@Nonnull String methodName, @Nonnull Object[] parameters,
			@Nullable Object instance, @Nonnull String systemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature, @Nonnull JoinPoint thisJoinPoint) {
		String[] inspectablePaths = inspectablePaths();
		List<Object> observed = new ArrayList<>();
		Collections.addAll(observed, filterVariables(parameters,
				parameterIgnoreValues(extractMethodNameWithoutModifiers(fullMethodSignature), methodName, parameters, instance)));
		if (instance != null) {
			observed.add(instance);
		}
		for (Object variable : observed) {
			@Nullable
			String name = unreadableName(variable, true);
			if (name != null) {
				refuseUnreadableName("inspect", name, inspectablePaths, systemMethodToCheck, studentCalledMethod,
						fullMethodSignature, thisJoinPoint);
			}
			@Nullable
			Object asked = archiveHolding(variable) == null ? variable : variableToPath(variable, true);
			@Nullable
			String violation = extractViolationPath(asked, inspectablePaths, false);
			if (violation != null && !isPathWithin(violation, TRUSTED_JAVA_HOME) && !isSystemJarReadExempt(violation)) {
				throw AresSecurityViolation.create("file", "inspect", violation,
						localize("security.advice.illegal.file.execution", systemMethodToCheck,
								localizeAction("inspect"), shownPath(violation),
								describeDeniedCall(thisJoinPoint, fullMethodSignature)
										+ describeCaller(studentCalledMethod),
								buildDenialReason("file", "inspect", inspectablePaths.length == 0)));
			}
		}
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
	 * Performs the file check behind {@link #checkFileSystemInteraction}, which calls it
	 * only for the outermost advice on a thread. Throws a {@link SecurityException}
	 * naming the blocked file operation when the policy forbids it.
	 *
	 * @param action the raw action name, which drives every decision
	 * @param thisJoinPoint the join point of the intercepted call
	 * @param parameters the values to check as the arguments
	 */
	private void checkFileSystemInteractionImpl(@Nonnull String action, @Nonnull JoinPoint thisJoinPoint,
			@Nonnull Object[] parameters) {
		@Nullable
		final String aopMode = getValueFromSettings("aopMode");
		if (aopMode == null || !aopMode.equals("ASPECTJ")) {
			return;
		}
		@Nullable
		final String restrictedPackage = getValueFromSettings("restrictedPackage");
		if (isUncheckedOutsideASupervisedTest() || isProjectSourcesFinderInProgress()) {
			return;
		}
		@Nullable
		final String[] allowedClasses = getValueFromSettings("allowedListedClasses");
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
			ALLOWED_CREATION.remove();
			ARCHIVE_BEING_OPENED.remove();
			return;
		}
		if (("java.util.jar.JarFile".equals(declaringTypeName) || "java.util.zip.ZipFile".equals(declaringTypeName))
				&& ("entries".equals(methodName) || "getInputStream".equals(methodName))
				&& !isJdkArchiveReceiver(instance, declaringTypeName)) {
			throw new SecurityException(localize("security.advice.file.system.unknown.action", "archive receiver"));
		}
		if (instance != null && thisJoinPoint.getSignature() instanceof MethodSignature called
				&& isStudentFrame(declaringTypeName, restrictedPackage) && isMethodOfOwnNameOnly(
						called.getDeclaringType(), methodName, parameterTypeNames(called), restrictedPackage)) {
			return;
		}
		@Nullable
		String studentCalledMethod = findFirstMethodOutsideOfRestrictedPackage(restrictedPackage);
		if (parameters.length == 1 && parameters[0] == CATALOGUE_FILES) {
			refuseUnreadableName(action, CATALOGUE_FILES, getValueFromSettings(settingKeyOf(action)),
					systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
			return;
		}
		if ("inspect".equals(action)) {
			checkInspection(methodName, parameters, instance, systemMethodToCheck, studentCalledMethod,
					fullMethodSignature, thisJoinPoint);
			return;
		}
		if ("getResourceAsStream".equals(methodName)) {
			instance = null;
			attributes = new Object[0];
		}
		if (instance != null && isStudentFrame(instance.getClass().getName(), restrictedPackage)) {
			attributes = new Object[0];
		}
		boolean mayRunOtherCode = mayRunOtherCodeBeforeWriting(declaringTypeName + "." + methodName, methodName,
				parameters, instance);
		if (namesAFileForTheJdk(declaringTypeName + "." + methodName, methodName, instance)) {
			attributes = new Object[0];
			parameters = withNamedFile(declaringTypeName + "." + methodName, methodName, parameters, instance);
		}
		parameters = withTextAsAddress(methodName, parameters, instance);
		parameters = withArchiveAsPath(methodName, parameters, instance);
		List<Map.Entry<String, Boolean>> actionsToValidate = deriveActionChecks(action, declaringTypeName, methodName,
				parameters, parameterTypeNames(thisJoinPoint.getSignature()), instance);
		refuseDirectoryRelativePath(action, actionsToValidate, parameters, instance, systemMethodToCheck, thisJoinPoint,
				fullMethodSignature, studentCalledMethod);
		refuseUnreadableNames(actionsToValidate, declaringTypeName, methodName, parameters, instance,
				systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint);
		refuseChangeOfProtectedPath(action, actionsToValidate, declaringTypeName, methodName, fullMethodSignature, attributes,
				parameters, instance, systemMethodToCheck, studentCalledMethod, thisJoinPoint);
		refuseChangeWhileATargetIsHeld(action, methodName, parameters, instance, systemMethodToCheck,
				studentCalledMethod, fullMethodSignature, thisJoinPoint);
		checkMoveAddsNoAccess(action, declaringTypeName, methodName, parameters, instance, systemMethodToCheck,
				studentCalledMethod, fullMethodSignature, thisJoinPoint);
		if (checkLinkSpecialCase(action, declaringTypeName, methodName, parameters, instance, systemMethodToCheck,
				studentCalledMethod, fullMethodSignature, thisJoinPoint)) {
			return;
		}
		if (checkCopyOrTransferSpecialCase(action, declaringTypeName, methodName, parameters, instance,
				systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint)) {
			return;
		}
		if (checkTempFileCreationSpecialCase(action, declaringTypeName, methodName, parameters, systemMethodToCheck,
				studentCalledMethod, fullMethodSignature, thisJoinPoint)
				|| checkTempFolderCreationSpecialCase(action, declaringTypeName, methodName, parameters,
						systemMethodToCheck, studentCalledMethod, fullMethodSignature, thisJoinPoint)) {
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
		checkLinkReplacedByPicture(declaringTypeName, methodName, parameters, systemMethodToCheck, studentCalledMethod,
				fullMethodSignature, thisJoinPoint);
		if (mayRunOtherCode) {
			actionsToValidate = List.of(Map.entry(WRITE_ACTION, true), Map.entry("overwrite", true));
		}
		boolean logHandler = isLogFileHandlerCreation(declaringTypeName, methodName);
		if (logHandler) {
			actionsToValidate = List.of(Map.entry("overwrite", true), Map.entry("create", true));
		}
		@Nonnull
		IgnoreValues ignoredParameters = parameterIgnoreValues(extractMethodNameWithoutModifiers(fullMethodSignature),
				methodName, parameters, instance);
		boolean createsAFile = false;
		for (Map.Entry<String, Boolean> actionCheck : actionsToValidate) {
			String actionToCheck = WRITE_ACTION.equals(actionCheck.getKey())
					? resolveWriteAction(parameters, ignoredParameters)
					: actionCheck.getKey();
			createsAFile |= !logHandler && "create".equals(actionToCheck);
			@Nullable
			Object[] checkedParameters = logFilesToCheck(actionToCheck, declaringTypeName, methodName, parameters);
			boolean allowNonExistingPaths = Boolean.TRUE.equals(actionCheck.getValue());
			@Nullable
			final String[] allowedPaths = isWriteThroughOpenFile(actionToCheck, instance)
					? pathsAllowedForWriteThrough(instance)
					: getValueFromSettings(switch (actionToCheck) {
					case "read" -> "pathsAllowedToBeRead";
					case "overwrite" -> "pathsAllowedToBeOverwritten";
					case "create" -> "pathsAllowedToBeCreated";
					case "execute" -> "pathsAllowedToBeExecuted";
					case "delete" -> "pathsAllowedToBeDeleted";
					default -> throw new SecurityException(
							localize("security.advice.file.system.unknown.action", actionToCheck));
					});
			boolean noAllowRuleConfigured = allowedPaths == null || allowedPaths.length == 0;
			@Nullable
			final String[] namedLinks = namedLinksOf(actionToCheck, allowedPaths);
			final boolean onEntries = actsOnEntries(actionToCheck, declaringTypeName, methodName, parameters, instance);
			if (instance instanceof java.nio.file.SecureDirectoryStream) {
				refuseRelativeSecureDirectoryPaths(actionToCheck, parameters, systemMethodToCheck,
						studentCalledMethod, fullMethodSignature, thisJoinPoint);
			}
			@Nullable
			String illegallyInteractedThroughParameter = (checkedParameters == null || checkedParameters.length == 0) ? null
					: checkValuesOfAction(onEntries, namedLinks, checkedParameters, allowedPaths, ignoredParameters,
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
							"security.advice.illegal.file.execution", systemMethodToCheck, localizeAction(actionToCheck),
							shownPath(illegallyInteractedThroughParameter),
							describeDeniedCall(thisJoinPoint, fullMethodSignature)
									+ describeCaller(studentCalledMethod),
									mayRunOtherCode && "overwrite".equals(actionCheck.getKey())
											? localize("security.advice.denial.reason.other.code.before.writing.file")
											: fileDenialReason(actionToCheck, noAllowRuleConfigured, fullMethodSignature)));
				}
			}
			@Nullable
			String illegallyInteractedThroughReceiver = instance == null ? null
					: checkValuesOfAction(onEntries, namedLinks, new Object[] { instance }, allowedPaths, IgnoreValues.NONE,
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
							"security.advice.illegal.file.execution", systemMethodToCheck, localizeAction(actionToCheck),
							shownPath(illegallyInteractedThroughReceiver),
							describeDeniedCall(thisJoinPoint, fullMethodSignature)
									+ describeCaller(studentCalledMethod),
									buildDenialReason("file", actionToCheck, noAllowRuleConfigured)));
				}
			}
			@Nullable
			String illegallyInteractedThroughAttribute = (attributes == null || attributes.length == 0) ? null
					: checkValuesOfAction(onEntries, namedLinks, attributes, allowedPaths,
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
							"security.advice.illegal.file.execution", systemMethodToCheck, localizeAction(actionToCheck),
							shownPath(illegallyInteractedThroughAttribute),
							describeDeniedCall(thisJoinPoint, fullMethodSignature)
									+ describeCaller(studentCalledMethod),
									buildDenialReason("file", actionToCheck, noAllowRuleConfigured)));
				}
			}
		}
		if (createsAFile) {
			noteAllowedCreation(parameters, ignoredParameters);
		}
		noteArchiveOpening(methodName, parameters, instance);
	}

	/**
	 * The names of the methods that always open their file for writing, whatever
	 * class declares them.
	 */
	@Nonnull
	private static final Set<String> WRITE_OPENING_METHOD_NAMES = Set.of("write", "writeString", "newOutputStream",
			"newBufferedWriter");

	/**
	 * The option set of the opening being checked on this thread, paired with the
	 * copy the around advice hands the JDK in its place. The check reads the
	 * arguments of the call as the code made them, so it takes the copy from here.
	 */
	@Nonnull
	private static final ThreadLocal<Object[]> OPTION_SET_COPY = new ThreadLocal<>();

	/**
	 * Notes the copy of an option set for the check of the call, and returns the
	 * note it replaces, so a nested opening cannot leave its own behind.
	 *
	 * @param options  the set the call was given
	 * @param snapshot its copy
	 * @return the note replaced, or {@code null}
	 */
	@Nullable
	static Object[] noteOptionSetCopy(@Nullable Object options, @Nullable Object snapshot) {
		@Nullable
		Object[] previous = OPTION_SET_COPY.get();
		OPTION_SET_COPY.set(new Object[] { options, snapshot });
		return previous;
	}

	/**
	 * Puts back the note an opening replaced once that opening has returned.
	 *
	 * @param previous the note replaced, or {@code null}
	 */
	static void restoreOptionSetCopy(@Nullable Object[] previous) {
		if (previous == null) {
			OPTION_SET_COPY.remove();
		} else {
			OPTION_SET_COPY.set(previous);
		}
	}

	/**
	 * Copies the options of an opening before its check, so the JDK gets the very
	 * options the check saw and the code's own set is walked once, outside the
	 * check: an array is cloned, a set copied into a new {@code HashSet}. Anything
	 * else, {@code null} included, comes back as it is.
	 *
	 * @param options the options of the call
	 * @return the copy to run with
	 */
	@Nullable
	static Object optionSnapshot(@Nullable Object options) {
		if (options instanceof OpenOption[] array) {
			return array.clone();
		}
		if (options instanceof Set<?> set) {
			return new HashSet<Object>(set);
		}
		return options;
	}

	/**
	 * Tells whether the around advices below copy the options of an opening: only
	 * while Ares enforces a policy with AspectJ. Otherwise they leave the call and
	 * its options alone, so the woven call behaves as an unwoven one.
	 *
	 * @return whether the options are copied
	 */
	static boolean optionsAreCopied() {
		return "ASPECTJ".equals(getValueFromSettings("aopMode"));
	}

	/**
	 * Tells whether an opening, by the copy of its options, would create a missing
	 * file that the policy lets the supervised code create but not overwrite, so
	 * the copy should also say {@code CREATE_NEW}.
	 *
	 * @param joinPoint the intercepted call
	 * @param path      the file the call opens
	 * @param snapshot  the copied options
	 * @return whether {@code CREATE_NEW} is to be added
	 */
	static boolean needsAtomicCreation(@Nonnull JoinPoint joinPoint, @Nullable Object path,
			@Nullable Object snapshot) {
		boolean writeMethod = false;
		Set<StandardOpenOption> standard;
		if (snapshot instanceof OpenOption[] array) {
			writeMethod = WRITE_OPENING_METHOD_NAMES.contains(joinPoint.getSignature().getName());
			standard = standardOptions(Arrays.asList(array));
		} else if (snapshot instanceof Set<?> set) {
			standard = standardOptions(set);
		} else {
			return false;
		}
		return createsAMissingFile(writeMethod, standard) && onlyCreationIsAllowed(path, joinPoint);
	}

	/**
	 * Returns the copied options with {@code CREATE_NEW} added: a longer array of
	 * options, or the same copied set with one more element.
	 *
	 * @param snapshot the copied options, an array or a set
	 * @return the options to run with
	 */
	@Nonnull
	@SuppressWarnings("unchecked")
	static Object withCreateNew(@Nonnull Object snapshot) {
		if (snapshot instanceof OpenOption[] array) {
			OpenOption[] atomic = Arrays.copyOf(array, array.length + 1, OpenOption[].class);
			atomic[array.length] = StandardOpenOption.CREATE_NEW;
			return atomic;
		}
		((Set<Object>) snapshot).add(StandardOpenOption.CREATE_NEW);
		return snapshot;
	}

	/**
	 * Turns what an opening with added {@code CREATE_NEW} threw into what the
	 * code gets: a refusal where the JDK found the file already there, the thrown
	 * exception itself otherwise.
	 *
	 * @param thrown    what the opening threw
	 * @param path      the file
	 * @param joinPoint the intercepted call
	 * @param caller    the code that made the call
	 * @return the refusal, if the file was already there
	 */
	@Nonnull
	static RuntimeException replacementRefusal(@Nonnull Throwable thrown, @Nullable Object path,
			@Nonnull JoinPoint joinPoint, @Nonnull JoinPoint.StaticPart caller) {
		if (thrown instanceof java.nio.file.FileAlreadyExistsException) {
			return refusedReplacement(path, joinPoint,
					caller.getSignature().getDeclaringTypeName() + "." + caller.getSignature().getName());
		}
		throw JavaAspectJFileSystemAdviceDefinitions.<RuntimeException>rethrow(thrown);
	}

	/**
	 * Throws an exception unchanged, checked or not, so the code sees what the
	 * JDK threw.
	 *
	 * @param <T>    the type the compiler takes it for
	 * @param thrown the exception
	 * @return never
	 * @throws T always
	 */
	@SuppressWarnings("unchecked")
	private static <T extends Throwable> T rethrow(@Nonnull Throwable thrown) throws T {
		throw (T) thrown;
	}

	/**
	 * Picks the standard options out of the options of a call.
	 *
	 * @param options the options
	 * @return the standard ones among them
	 */
	@Nonnull
	private static Set<StandardOpenOption> standardOptions(@Nonnull Iterable<?> options) {
		EnumSet<StandardOpenOption> standard = EnumSet.noneOf(StandardOpenOption.class);
		for (Object option : options) {
			if (option instanceof StandardOpenOption standardOption) {
				standard.add(standardOption);
			}
		}
		return standard;
	}

	/**
	 * Tells whether options make the JDK create a missing file and write it,
	 * without {@code CREATE_NEW} already making it refuse an existing one.
	 *
	 * @param writeMethod whether the method always opens for writing
	 * @param options     the standard options of the call
	 * @return whether the opening creates a missing file
	 */
	private static boolean createsAMissingFile(boolean writeMethod, @Nonnull Set<StandardOpenOption> options) {
		if (options.contains(StandardOpenOption.CREATE_NEW)) {
			return false;
		}
		if (writeMethod && options.isEmpty()) {
			return true;
		}
		boolean writes = writeMethod || options.contains(StandardOpenOption.WRITE)
				|| options.contains(StandardOpenOption.APPEND);
		return writes && options.contains(StandardOpenOption.CREATE);
	}

	/**
	 * Tells whether Ares supervises the run, the call comes from the supervised
	 * code outside any running check, and the policy lets that code create the
	 * missing file but not overwrite it.
	 *
	 * @param path      the file
	 * @param joinPoint the intercepted call
	 * @return whether only its creation is allowed
	 */
	private static boolean onlyCreationIsAllowed(@Nullable Object path, @Nonnull JoinPoint joinPoint) {
		@Nullable
		String aopMode = getValueFromSettings("aopMode");
		@Nullable
		String restrictedPackage = getValueFromSettings("restrictedPackage");
		if (!"ASPECTJ".equals(aopMode) || restrictedPackage == null || restrictedPackage.isEmpty()
				|| !(path instanceof Path) || isAdviceInProgress() || isProjectSourcesFinderInProgress()) {
			return false;
		}
		FileTarget target = variableToTarget(path, true);
		if (target == null || Files.exists(target.path(), LinkOption.NOFOLLOW_LINKS)
				|| checkIfPathIsForbidden(target, getValueFromSettings("pathsAllowedToBeCreated"))
				|| !checkIfPathIsForbidden(target, getValueFromSettings("pathsAllowedToBeOverwritten"))) {
			return false;
		}
		return checkIfCallstackCriteriaIsViolated(restrictedPackage, getValueFromSettings("allowedListedClasses"),
				joinPoint.getSignature().getDeclaringTypeName(), joinPoint.getSignature().getName()) != null;
	}

	/**
	 * Builds the refusal of an opening that found a file where the check had found
	 * none, which it would have replaced although the policy forbids that.
	 *
	 * @param path      the file
	 * @param joinPoint the intercepted call
	 * @param caller    the code that made the call
	 * @return the refusal
	 */
	@Nonnull
	static SecurityException refusedReplacement(@Nullable Object path, @Nonnull JoinPoint joinPoint,
			@Nonnull String caller) {
		@Nullable
		String[] overwrite = getValueFromSettings("pathsAllowedToBeOverwritten");
		FileTarget target = variableToTarget(path, true);
		String fullMethodSignature = formatSignature(joinPoint.getSignature());
		return AresSecurityViolation.create("file", "overwrite", target == null ? path : target.path(), localize("security.advice.illegal.file.execution",
				caller, localizeAction("overwrite"), shownPath(target == null ? String.valueOf(path) : target.path().toString()),
				describeDeniedCall(joinPoint, fullMethodSignature) + describeCaller(null),
				buildDenialReason("file", "overwrite", overwrite == null || overwrite.length == 0)));
	}

	/**
	 * Refuses an opening through a method reference that ran with an added
	 * {@code CREATE_NEW} and found the file already there.
	 *
	 * @param thrown    what the opening threw
	 * @param joinPoint the call of the referenced method
	 */
	static void refuseReplacementThroughReference(@Nonnull Throwable thrown, @Nonnull JoinPoint joinPoint) {
		if (thrown instanceof java.nio.file.FileAlreadyExistsException) {
			String caller = checkIfCallstackCriteriaIsViolated(getValueFromSettings("restrictedPackage"),
					getValueFromSettings("allowedListedClasses"), joinPoint.getSignature().getDeclaringTypeName(),
					joinPoint.getSignature().getName());
			throw refusedReplacement(joinPoint.getArgs()[0], joinPoint, String.valueOf(caller));
		}
	}

	/**
	 * Holds the file of a call in place while the JDK may run code of the caller
	 * before it opens that file. It stands before the advice below, so the file is
	 * held before it is checked.
	 */
	Object around():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.openingsThatMayRunOtherCode() {
		Object[] held = holdTheTarget(thisJoinPoint);
		try {
			return proceed();
		} finally {
			releaseTheTarget(held);
		}
	}

	/**
	 * Lets an opening with an option array run with a copy of its options, taken
	 * before the check, and with {@code CREATE_NEW} added where it may only create
	 * its file. The JDK then gets the options the check saw, and refuses a file
	 * that appears after the check. Its body calls only helpers of this aspect,
	 * since it is woven into the code's own class and must not name packages the
	 * policy does not let that class use.
	 */
	Object around(Object path, Object options):
			(call(* java.nio.file.Files.write(java.nio.file.Path, .., java.nio.file.OpenOption...)) ||
					call(* java.nio.file.Files.writeString(java.nio.file.Path, .., java.nio.file.OpenOption...)) ||
					call(* java.nio.file.Files.newOutputStream(java.nio.file.Path, java.nio.file.OpenOption...)) ||
					call(* java.nio.file.Files.newBufferedWriter(java.nio.file.Path, .., java.nio.file.OpenOption...)) ||
					call(* java.nio.file.Files.newByteChannel(java.nio.file.Path, java.nio.file.OpenOption...)) ||
					call(* java.nio.channels.FileChannel.open(java.nio.file.Path, java.nio.file.OpenOption...)) ||
					call(* java.nio.channels.AsynchronousFileChannel.open(java.nio.file.Path, java.nio.file.OpenOption...)) ||
					call(* java.nio.file.spi.FileSystemProvider+.newOutputStream(java.nio.file.Path, java.nio.file.OpenOption...)))
			&& args(path, .., options) {
		if (!optionsAreCopied()) {
			return proceed(path, options);
		}
		Object snapshot = optionSnapshot(options);
		if (!needsAtomicCreation(thisJoinPoint, path, snapshot)) {
			return proceed(path, snapshot);
		}
		try {
			return proceed(path, withCreateNew(snapshot));
		} catch (Throwable thrown) {
			throw replacementRefusal(thrown, path, thisJoinPoint, thisEnclosingJoinPointStaticPart);
		}
	}

	/**
	 * Lets an opening with an option set, the secure directory stream's included,
	 * run with a copy of its options, as the advice above does for an option array.
	 * The check reads the call's own arguments, so the copy is noted for it.
	 */
	Object around(Object path, Object options):
			(call(* java.nio.file.Files.newByteChannel(java.nio.file.Path, java.util.Set, ..)) ||
					call(* java.nio.channels.FileChannel+.open(java.nio.file.Path, java.util.Set, ..)) ||
					call(* java.nio.channels.AsynchronousFileChannel+.open(java.nio.file.Path, java.util.Set, ..)) ||
					call(* java.nio.file.spi.FileSystemProvider+.newByteChannel(java.nio.file.Path, java.util.Set, ..)) ||
					call(* java.nio.file.spi.FileSystemProvider+.newFileChannel(java.nio.file.Path, java.util.Set, ..)) ||
					call(* java.nio.file.spi.FileSystemProvider+.newAsynchronousFileChannel(java.nio.file.Path, java.util.Set, ..)) ||
					call(* java.nio.file.SecureDirectoryStream+.newByteChannel(*, java.util.Set, ..)))
			&& args(path, options, ..) {
		if (!optionsAreCopied()) {
			return proceed(path, options);
		}
		Object snapshot = optionSnapshot(options);
		Object[] previous = noteOptionSetCopy(options, snapshot);
		try {
			if (!needsAtomicCreation(thisJoinPoint, path, snapshot)) {
				return proceed(path, snapshot);
			}
			try {
				return proceed(path, withCreateNew(snapshot));
			} catch (Throwable thrown) {
				throw replacementRefusal(thrown, path, thisJoinPoint, thisEnclosingJoinPointStaticPart);
			}
		} finally {
			restoreOptionSetCopy(previous);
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
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.randomAccessFileInitMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.processBuilderRedirectReadMethods() {
		checkFileSystemInteraction("read", thisJoinPoint);
	}

	// <editor-fold desc="Files an XML document names">

	/**
	 * The resolver each parser without a way to ask for it was given last.
	 */
	@Nonnull
	private static final Map<Object, EntityResolver> CHOSEN_RESOLVERS = Collections.synchronizedMap(new WeakHashMap<>());

	/** The source the running call hands to its parser. */
	@Nonnull
	private static final ThreadLocal<CopiedSource> COPIED = new ThreadLocal<>();

	/**
	 * A copy a parser gets instead of the source of the code.
	 *
	 * @param call the call of the parser
	 * @param copy the copy
	 */
	private record CopiedSource(@Nonnull JoinPoint call, @Nonnull InputSource copy) {
	}

	/** The name of the method that gives a parser its resolver. */
	@Nonnull
	private static final String SET_RESOLVER = "setEntityResolver";

	/** The name of the method that asks a reader for its resolver. */
	@Nonnull
	private static final String GET_RESOLVER = "getEntityResolver";

	/** The setting that names catalogues, which give files other addresses. */
	@Nonnull
	private static final String CATALOGUES = "javax.xml.catalog.files";

	/**
	 * Stands for whatever a catalogue leads to. Files can lie on several drives, so
	 * only a rule for {@code "*"} covers it.
	 */
	@Nonnull
	private static final String CATALOGUE_FILES = "<any file an XML catalogue names>";

	/**
	 * Checks each file an XML parser is about to open because a document names it.
	 * It asks the resolver of the code first and checks its answer instead.
	 */
	private static final class CheckingEntityResolver implements EntityResolver2 {

		/** The resolver of the code, or {@code null} for none. */
		@Nullable
		private final EntityResolver chosen;

		/** The call that uses this resolver, for the refusal. */
		@Nonnull
		private final JoinPoint call;

		/** The address of the document, or {@code null} if it has none. */
		@Nullable
		private final String document;

		/**
		 * Wraps the resolver of the code.
		 *
		 * @param chosen   that resolver, or {@code null}
		 * @param call     the call that uses this resolver
		 * @param document the address of the document, or {@code null}
		 */
		private CheckingEntityResolver(@Nullable EntityResolver chosen, @Nonnull JoinPoint call,
				@Nullable String document) {
			this.chosen = chosen;
			this.call = call;
			this.document = document;
		}

		/** Checks the document type the code adds, if any. */
		@Override
		public InputSource getExternalSubset(String name, String baseUri) throws SAXException, IOException {
			InputSource answer = chosen instanceof EntityResolver2 extended ? extended.getExternalSubset(name, baseUri)
					: null;
			return answer == null ? null : checkedAnswer(answer, baseUri);
		}

		/** Checks the named file, for a parser that gives its full address. */
		@Override
		public InputSource resolveEntity(String publicId, String systemId) throws SAXException, IOException {
			InputSource answer = chosen == null ? null : chosen.resolveEntity(publicId, systemId);
			return answer == null ? checkedDefault(systemId) : checkedAnswer(answer, document);
		}

		/** Checks the named file, for a parser that gives its address as written. */
		@Override
		public InputSource resolveEntity(String name, String publicId, String baseUri, String systemId)
				throws SAXException, IOException {
			String address = systemId == null ? null : fullAddress(systemId, baseUri);
			InputSource answer = chosen == null ? null
					: chosen instanceof EntityResolver2 extended
							? extended.resolveEntity(name, publicId, baseUri, systemId)
							: chosen.resolveEntity(publicId, address);
			return answer == null ? checkedDefault(address) : checkedAnswer(answer, baseUri);
		}

		/**
		 * Checks the file the parser opens if the code gives no other source.
		 *
		 * @param address the full address, or {@code null}
		 * @return {@code null}, so the parser opens it
		 */
		@Nullable
		private InputSource checkedDefault(@Nullable String address) {
			checkCatalogue(System.getProperty(CATALOGUES), call);
			checkNamedFile(address, call);
			return null;
		}

		/**
		 * Copies the answer of the code, so the parser opens what was checked.
		 *
		 * @param answer the answer
		 * @param base   the address a relative one starts from, or {@code null}
		 * @return the copy
		 * @throws SAXException if its address cannot be made complete
		 */
		@Nonnull
		private InputSource checkedAnswer(@Nonnull InputSource answer, @Nullable String base) throws SAXException {
			InputSource copy = copyOf(answer);
			if (namesItsDocument(copy)) {
				copy.setSystemId(fullAddress(copy.getSystemId(), base));
				checkNamedFile(copy.getSystemId(), call);
			}
			return copy;
		}
	}

	/**
	 * Stands before a reader wherever only the JDK uses it for a class of the code.
	 * The JDK may give the reader any resolver, and the check still comes first.
	 */
	private static final class GuardedReader implements XMLReader {

		/** The reader that does the work. */
		@Nonnull
		private final XMLReader reader;

		/** The call that led to it, for the refusal. */
		@Nonnull
		private final JoinPoint call;

		/**
		 * Stands before a reader.
		 *
		 * @param reader the reader
		 * @param call   the call that led to it
		 */
		private GuardedReader(@Nonnull XMLReader reader, @Nonnull JoinPoint call) {
			this.reader = reader;
			this.call = call;
		}

		/** Reads a document and checks each file it names. */
		@Override
		public void parse(InputSource source) throws IOException, SAXException {
			guardResolver(reader, call, documentOf(new Object[] { source }));
			reader.parse(source);
		}

		/** Reads a document and checks each file it names. */
		@Override
		public void parse(String address) throws IOException, SAXException {
			parse(new InputSource(address));
		}

		/** Hands the resolver on, with the check around it. */
		@Override
		public void setEntityResolver(EntityResolver resolver) {
			if (!isOnlyCheck(resolver)) {
				reader.setEntityResolver(guarded(resolver, call, null));
			}
		}

		/** Returns the resolver the code chose. */
		@Override
		public EntityResolver getEntityResolver() {
			return (EntityResolver) chosenResolver(reader.getEntityResolver());
		}

		/** Asks the reader. */
		@Override
		public boolean getFeature(String name) throws SAXNotRecognizedException, SAXNotSupportedException {
			return reader.getFeature(name);
		}

		/** Hands the setting on. */
		@Override
		public void setFeature(String name, boolean value) throws SAXNotRecognizedException, SAXNotSupportedException {
			reader.setFeature(name, value);
		}

		/** Asks the reader. */
		@Override
		public Object getProperty(String name) throws SAXNotRecognizedException, SAXNotSupportedException {
			return reader.getProperty(name);
		}

		/** Hands the setting on. */
		@Override
		public void setProperty(String name, Object value) throws SAXNotRecognizedException, SAXNotSupportedException {
			reader.setProperty(name, value);
		}

		/** Hands the handler on. */
		@Override
		public void setDTDHandler(DTDHandler handler) {
			reader.setDTDHandler(handler);
		}

		/** Asks the reader. */
		@Override
		public DTDHandler getDTDHandler() {
			return reader.getDTDHandler();
		}

		/** Hands the handler on. */
		@Override
		public void setContentHandler(ContentHandler handler) {
			reader.setContentHandler(handler);
		}

		/** Asks the reader. */
		@Override
		public ContentHandler getContentHandler() {
			return reader.getContentHandler();
		}

		/** Hands the handler on. */
		@Override
		public void setErrorHandler(ErrorHandler handler) {
			reader.setErrorHandler(handler);
		}

		/** Asks the reader. */
		@Override
		public ErrorHandler getErrorHandler() {
			return reader.getErrorHandler();
		}
	}

	/** Does the same as {@link GuardedReader} for the older kind of parser. */
	private static final class GuardedParser implements Parser {

		/** The parser that does the work. */
		@Nonnull
		private final Parser parser;

		/** The call that led to it, for the refusal. */
		@Nonnull
		private final JoinPoint call;

		/**
		 * Stands before a parser.
		 *
		 * @param parser the parser
		 * @param call   the call that led to it
		 */
		private GuardedParser(@Nonnull Parser parser, @Nonnull JoinPoint call) {
			this.parser = parser;
			this.call = call;
		}

		/** Reads a document and checks each file it names. */
		@Override
		public void parse(InputSource source) throws SAXException, IOException {
			guardResolver(parser, call, documentOf(new Object[] { source }));
			parser.parse(source);
		}

		/** Reads a document and checks each file it names. */
		@Override
		public void parse(String address) throws SAXException, IOException {
			parse(new InputSource(address));
		}

		/** Hands the resolver on, with the check around it. */
		@Override
		public void setEntityResolver(EntityResolver resolver) {
			if (!isOnlyCheck(resolver)) {
				noteChoice(parser, resolver);
				parser.setEntityResolver(guarded(resolver, call, null));
			}
		}

		/** Hands the language on. */
		@Override
		public void setLocale(Locale locale) throws SAXException {
			parser.setLocale(locale);
		}

		/** Hands the handler on. */
		@Override
		public void setDTDHandler(DTDHandler handler) {
			parser.setDTDHandler(handler);
		}

		/** Hands the handler on. */
		@Override
		public void setDocumentHandler(DocumentHandler handler) {
			parser.setDocumentHandler(handler);
		}

		/** Hands the handler on. */
		@Override
		public void setErrorHandler(ErrorHandler handler) {
			parser.setErrorHandler(handler);
		}
	}

	/**
	 * Copies a source, so that a class of the code cannot answer differently when
	 * the parser asks again.
	 *
	 * @param source the source
	 * @return the copy
	 */
	@Nonnull
	private static InputSource copyOf(@Nonnull InputSource source) {
		InputSource copy = new InputSource(source.getSystemId());
		copy.setPublicId(source.getPublicId());
		copy.setEncoding(source.getEncoding());
		copy.setByteStream(source.getByteStream());
		copy.setCharacterStream(source.getCharacterStream());
		return copy;
	}

	/**
	 * Tells whether a source gives only the address of its document, which the
	 * parser then opens itself.
	 *
	 * @param source the source
	 * @return whether it does
	 */
	private static boolean namesItsDocument(@Nonnull InputSource source) {
		return source.getByteStream() == null && source.getCharacterStream() == null && source.getSystemId() != null;
	}

	/**
	 * Makes an address complete. A parser of the JDK does it, since its rules are
	 * its own: it reads a small document that names the address and reports what it
	 * would open.
	 *
	 * @param address the address or the path of a file
	 * @param base    the address it starts from, or {@code null} for the working
	 *                folder
	 * @return the full address
	 * @throws SAXException if the parser finds none
	 */
	@Nonnull
	private static String fullAddress(@Nonnull String address, @Nullable String base) throws SAXException {
		if (!StandardCharsets.UTF_8.newEncoder().canEncode(address)) {
			throw new SAXException("The address of an XML document holds half a character: " + address);
		}
		List<String> reported = new ArrayList<>();
		String quote = address.indexOf('"') < 0 ? "\"" : "'";
		String named = "'".equals(quote) ? address.replace("'", "%27") : address;
		String document = "<!DOCTYPE a SYSTEM " + quote + named + quote + "><a/>";
		InputSource source = new InputSource(new ByteArrayInputStream(document.getBytes(StandardCharsets.UTF_8)));
		source.setSystemId(base);
		try {
			XMLReader reader = SAXParserFactory.newDefaultInstance().newSAXParser().getXMLReader();
			allowDocumentTypes(reader);
			reader.setErrorHandler(new DefaultHandler());
			reader.setEntityResolver((publicId, systemId) -> {
				reported.add(systemId);
				return new InputSource(new ByteArrayInputStream(new byte[0]));
			});
			reader.parse(source);
		} catch (IOException | ParserConfigurationException unusable) {
			throw new SAXException(unusable);
		}
		if (reported.isEmpty()) {
			throw new SAXException("The address of a file named in an XML document cannot be found: " + address);
		}
		return reported.get(0);
	}

	/**
	 * Lets a reader read a document type even if this JVM is set to refuse them.
	 *
	 * @param reader the reader
	 * @return whether it knows the setting, which older JDKs do not have
	 * @throws SAXException if it refuses the setting
	 */
	private static boolean allowDocumentTypes(@Nonnull XMLReader reader) throws SAXException {
		try {
			reader.setProperty("jdk.xml.dtd.support", "allow");
			return true;
		} catch (SAXNotRecognizedException olderJdk) {
			return false;
		}
	}

	/**
	 * Refuses a file the policy does not let the code read. An address that leads
	 * to another host is checked when the parser connects.
	 *
	 * @param address the full address, or {@code null}
	 * @param call    the call that led to it
	 * @throws SecurityException if reading is not allowed
	 */
	private static void checkNamedFile(@Nullable String address, @Nonnull JoinPoint call) {
		File file = address == null ? null : fileAt(address);
		if (file != null) {
			aspectOf().checkOutermostInteraction("read", call, new Object[] { file });
		}
	}

	/**
	 * Refuses a catalogue unless a rule for {@code "*"} lets the code read every
	 * file, since it can lead a parser to any file under another name.
	 *
	 * @param catalogue the addresses of catalogues, or {@code null} for none
	 * @param call      the call that led to it
	 * @throws SecurityException if reading every file is not allowed
	 */
	private static void checkCatalogue(@Nullable Object catalogue, @Nonnull JoinPoint call) {
		if (catalogue != null && !catalogue.toString().isEmpty()) {
			aspectOf().checkOutermostInteraction("read", call, new Object[] { CATALOGUE_FILES });
		}
	}

	/**
	 * Finds the file the JDK opens for an address, for one inside an archive the
	 * archive.
	 *
	 * @param address the full address
	 * @return the file, or {@code null} if it leads to none
	 * @throws IllegalArgumentException if it is wrongly encoded, as in the JDK
	 */
	@Nullable
	private static File fileAt(@Nonnull String address) {
		try {
			URL url = new URL(address);
			if ("jar".equals(url.getProtocol())) {
				String inside = url.getFile();
				int end = inside.indexOf("!/");
				return fileAt(end < 0 ? inside : inside.substring(0, end));
			}
			if (!"file".equals(url.getProtocol())) {
				return null;
			}
			boolean share = File.separatorChar == '\\' && !url.getHost().isEmpty()
					&& !"localhost".equalsIgnoreCase(url.getHost());
			String path = URLDecoder.decode(url.getPath().replace("+", "%2B"), StandardCharsets.UTF_8);
			return new File(share ? "//" + url.getHost() + path : path);
		} catch (MalformedURLException unusable) {
			return null;
		}
	}

	/**
	 * Has a parser ask Ares before it opens a file a document names, and checks the
	 * document itself if the call gives only its address. A {@code parse} the code
	 * wrote is left alone, since the parsers it uses are checked.
	 *
	 * @param call the call of the parser
	 */
	private static void guardXmlParsing(@Nonnull JoinPoint call) {
		if (!optionsAreCopied() || call.getArgs().length == 0 || call.getTarget() == null) {
			return;
		}
		Object[] arguments = call.getArgs().clone();
		CopiedSource copied = COPIED.get();
		if (copied != null && copied.call() == call) {
			arguments[0] = copied.copy();
		}
		if (arguments[0] instanceof InputSource && !isThroughSuper(call)
				&& isOwnParsing(call.getTarget().getClass(), parametersOf(call))) {
			return;
		}
		String document = documentOf(arguments);
		if (arguments[0] instanceof InputSource source ? namesItsDocument(source)
				: !(arguments[0] instanceof InputStream)) {
			checkNamedFile(document, call);
		}
		guardResolver(call.getTarget(), call, document);
	}

	/**
	 * Tells whether a call goes through {@code super}.
	 *
	 * @param call the call
	 * @return whether it does
	 */
	private static boolean isThroughSuper(@Nonnull JoinPoint call) {
		return JavaAspectJRewrittenClasses.SUPER_CALL.equals(call.getKind())
				|| call.getKind().startsWith(JavaAspectJRewrittenClasses.OVERRIDDEN_CALL);
	}

	/**
	 * Returns the parameter types of the method a call names.
	 *
	 * @param call the call
	 * @return the types
	 */
	@Nonnull
	private static Class<?>[] parametersOf(@Nonnull JoinPoint call) {
		return ((MethodSignature) call.getSignature()).getParameterTypes();
	}

	/**
	 * Puts the checking resolver back after a call that may have removed it.
	 *
	 * @param call the call
	 */
	static void guardAgain(@Nonnull JoinPoint call) {
		if (optionsAreCopied()) {
			guardResolver(call.getTarget(), call, null);
		}
	}

	/**
	 * Finds the address of the document a parser is given.
	 *
	 * @param arguments the arguments of the call
	 * @return the full address, or {@code null} if the call names none
	 */
	@Nullable
	private static String documentOf(@Nonnull Object[] arguments) {
		Object last = arguments[arguments.length - 1];
		Object given = arguments[0] instanceof InputSource source ? source.getSystemId()
				: arguments[0] instanceof InputStream ? last : arguments[0];
		try {
			return given instanceof File file ? file.toURI().toString()
					: given instanceof String address ? fullAddress(address, null) : null;
		} catch (SAXException unusable) {
			throw JavaAspectJFileSystemAdviceDefinitions.<RuntimeException>rethrow(unusable);
		}
	}

	/**
	 * Puts the checking resolver around the one a parser has.
	 *
	 * @param parser   the parser, or a {@code SAXParser} holding it
	 * @param call     the call that uses the resolver
	 * @param document the address of the document, or {@code null}
	 */
	private static void guardResolver(@Nullable Object parser, @Nonnull JoinPoint call, @Nullable String document) {
		if (parser instanceof SAXParser holder) {
			if (!choosesReaders(holder)) {
				guardResolver(readerOf(holder), call, document);
			}
		} else if (parser instanceof XMLReader reader) {
			guardReader(reader, call, document);
		} else if (parser instanceof DocumentBuilder builder) {
			if (!isOwnParsing(builder.getClass(), InputSource.class)) {
				builder.setEntityResolver(guarded(CHOSEN_RESOLVERS.get(builder), call, document));
			}
		} else if (parser instanceof Parser old) {
			guardOldParser(old, call, document);
		}
	}

	/**
	 * Puts the checking resolver around the one a reader has. A filter only uses
	 * another reader, so Ares stands before that one instead.
	 *
	 * @param reader   the reader
	 * @param call     the call that uses the resolver
	 * @param document the address of the document, or {@code null}
	 */
	private static void guardReader(@Nonnull XMLReader reader, @Nonnull JoinPoint call, @Nullable String document) {
		if (reader instanceof GuardedReader guard) {
			guardResolver(guard.reader, call, document);
		} else if (reader instanceof XMLFilterImpl filter) {
			Object parent = callInherited(filter, XMLFilterImpl.class, "getParent", XMLReader.class);
			Object guard = standBefore(usedObject(parent), call, XMLReader.class);
			if (guard != parent) {
				callInherited(filter, XMLFilterImpl.class, "setParent", void.class, guard);
			}
		} else if (reader instanceof ParserAdapter adapter) {
			Object resolver = callInherited(adapter, ParserAdapter.class, GET_RESOLVER, EntityResolver.class);
			callInherited(adapter, ParserAdapter.class, SET_RESOLVER, void.class,
					guarded((EntityResolver) resolver, call, document));
		} else if (!isOwnParsing(reader.getClass(), InputSource.class)) {
			reader.setEntityResolver(guarded(reader.getEntityResolver(), call, document));
		}
	}

	/**
	 * Puts the checking resolver around the one an older parser has.
	 *
	 * @param old      the parser
	 * @param call     the call that uses the resolver
	 * @param document the address of the document, or {@code null}
	 */
	private static void guardOldParser(@Nonnull Parser old, @Nonnull JoinPoint call, @Nullable String document) {
		EntityResolver checking = guarded(CHOSEN_RESOLVERS.get(old), call, document);
		if (old instanceof GuardedParser guard) {
			guardResolver(guard.parser, call, document);
		} else if (old instanceof XMLReaderAdapter adapter) {
			callInherited(adapter, XMLReaderAdapter.class, SET_RESOLVER, void.class, checking);
		} else if (!isOwnParsing(old.getClass(), InputSource.class)) {
			old.setEntityResolver(checking);
		}
	}

	/**
	 * Puts Ares before a reader or parser only the JDK uses. A filter gets Ares
	 * before the reader inside it. A {@code parse} the code wrote needs none, since
	 * the parsers it uses are checked.
	 *
	 * @param used the reader or parser, or {@code null}
	 * @param call the call that led to it
	 * @param type the type the JDK expects
	 * @return what the JDK is to use, the same if no guard fits the type
	 */
	@Nullable
	private static Object standBefore(@Nullable Object used, @Nonnull JoinPoint call, @Nonnull Class<?> type) {
		if (used == null || !optionsAreCopied() || usedObject(used) != used) {
			return used;
		}
		if (used instanceof XMLFilterImpl filter) {
			guardReader(filter, call, null);
			return filter;
		}
		if (isOwnParsing(used.getClass(), InputSource.class)) {
			return used;
		}
		if (used instanceof XMLReader reader && type.isAssignableFrom(GuardedReader.class)) {
			return new GuardedReader(reader, call);
		}
		return used instanceof Parser parser && type.isAssignableFrom(GuardedParser.class)
				? new GuardedParser(parser, call)
				: used;
	}

	/**
	 * Puts Ares before the reader an adapter is given.
	 *
	 * @param reader the reader, or {@code null}
	 * @param call   the call that creates the adapter
	 * @return the reader the adapter is to use
	 */
	@Nullable
	static XMLReader guardedReader(@Nullable XMLReader reader, @Nonnull JoinPoint call) {
		return (XMLReader) standBefore(reader, call, XMLReader.class);
	}

	/**
	 * Puts Ares before the older kind of parser an adapter is given.
	 *
	 * @param parser the parser, or {@code null}
	 * @param call   the call that creates the adapter
	 * @return the parser the adapter is to use
	 */
	@Nullable
	static Parser guardedParser(@Nullable Parser parser, @Nonnull JoinPoint call) {
		return (Parser) standBefore(parser, call, Parser.class);
	}

	/**
	 * Gives the JDK what a parser of the code returns, with Ares before it if the
	 * return type allows that.
	 *
	 * @param returned what the code returns, or {@code null}
	 * @param call     the running method of the code
	 * @return what the JDK gets
	 */
	@Nullable
	static Object guardedAnswer(@Nullable Object returned, @Nonnull JoinPoint call) {
		Object guard = standBefore(returned, call, ((MethodSignature) call.getSignature()).getReturnType());
		if (guard == returned && optionsAreCopied()) {
			guardResolver(returned, call, null);
		}
		return guard;
	}

	/**
	 * Gives the code its own reader or parser instead of the guard before it.
	 *
	 * @param used what the JDK uses, or {@code null}
	 * @return the object of the code
	 */
	@Nullable
	static Object usedObject(@Nullable Object used) {
		return used instanceof GuardedReader guard ? guard.reader
				: used instanceof GuardedParser guard ? guard.parser : used;
	}

	/**
	 * Tells whether a resolver only checks and holds none of the code. A guard does
	 * not hand it on, so the parser behind it keeps the resolver the code gave it.
	 *
	 * @param resolver the resolver, or {@code null}
	 * @return whether it does
	 */
	private static boolean isOnlyCheck(@Nullable EntityResolver resolver) {
		return resolver instanceof CheckingEntityResolver checking && checking.chosen == null;
	}

	/**
	 * Remembers the resolver the code gives a parser that cannot be asked for it.
	 *
	 * @param parser   the parser
	 * @param resolver the resolver, or {@code null} for none
	 */
	static void noteChoice(@Nonnull Object parser, @Nullable Object resolver) {
		if (chosenResolver(resolver) instanceof EntityResolver chosen) {
			CHOSEN_RESOLVERS.put(parser, chosen);
		} else {
			CHOSEN_RESOLVERS.remove(parser);
		}
	}

	/**
	 * Tells whether the code wrote how a {@code SAXParser} gets its readers. The
	 * JDK may then use another one each time it asks.
	 *
	 * @param parser the parser
	 * @return whether it did
	 */
	private static boolean choosesReaders(@Nonnull SAXParser parser) {
		return isOwnMethod(parser.getClass(), "getXMLReader") || isOwnMethod(parser.getClass(), "getParser");
	}

	/**
	 * Calls a method as the JDK wrote it, even if a class of the code overrides it.
	 *
	 * @param target    the object
	 * @param declaring the JDK class with the method
	 * @param name      the method name
	 * @param result    its return type
	 * @param argument  its argument, if it has one
	 * @return what it returns
	 */
	@Nullable
	private static Object callInherited(@Nonnull Object target, @Nonnull Class<?> declaring, @Nonnull String name,
			@Nonnull Class<?> result, @Nonnull Object... argument) {
		Class<?> own = null;
		for (Class<?> type = target.getClass(); isStudentFrame(type.getName(),
				getValueFromSettings("restrictedPackage")); type = type.getSuperclass()) {
			own = type;
		}
		try {
			MethodType types = argument.length == 0 ? MethodType.methodType(result)
					: MethodType.methodType(result, SET_RESOLVER.equals(name) ? EntityResolver.class : XMLReader.class);
			MethodHandle method = own == null ? MethodHandles.publicLookup().findVirtual(declaring, name, types)
					: MethodHandles.privateLookupIn(own, MethodHandles.lookup()).findSpecial(declaring, name, types,
							own);
			return method.bindTo(target).invokeWithArguments(argument);
		} catch (Throwable failure) {
			throw JavaAspectJFileSystemAdviceDefinitions.<RuntimeException>rethrow(failure);
		}
	}

	/**
	 * Wraps a resolver, but never a checking one again.
	 *
	 * @param resolver the resolver, or {@code null}
	 * @param call     the call that uses it
	 * @param document the address of the document, or {@code null}
	 * @return the checking resolver
	 */
	@Nonnull
	private static EntityResolver guarded(@Nullable EntityResolver resolver, @Nonnull JoinPoint call,
			@Nullable String document) {
		EntityResolver chosen = resolver instanceof CheckingEntityResolver checking ? checking.chosen : resolver;
		return new CheckingEntityResolver(chosen, call, document);
	}

	/**
	 * Returns the reader a {@code SAXParser} works with.
	 *
	 * @param parser the parser
	 * @return its reader
	 */
	@Nonnull
	private static XMLReader readerOf(@Nonnull SAXParser parser) {
		try {
			return parser.getXMLReader();
		} catch (SAXException unusable) {
			throw JavaAspectJFileSystemAdviceDefinitions.<RuntimeException>rethrow(unusable);
		}
	}

	/**
	 * Tells whether a call of a parser reaches a {@code parse} the student code
	 * wrote. Inside it AspectJ checks the calls to other parsers.
	 *
	 * @param parser the class of the parser
	 * @param called the parameter types of the call, a handler as the second
	 * @return whether it does
	 */
	private static boolean reachesOwnParsing(@Nonnull Class<?> parser, @Nonnull Class<?>[] called) {
		return isOwnParsing(parser, called) || isOwnParsing(parser, InputSource.class, called[1]);
	}

	/**
	 * Tells whether the student code wrote the {@code parse} a parser runs. The
	 * JDK hands every kind of document on to the one for an {@code InputSource}. Its
	 * own ones are public, so any other is one of the code.
	 *
	 * @param parser     the class of the parser
	 * @param parameters the parameter types
	 * @return whether it did
	 */
	private static boolean isOwnParsing(@Nonnull Class<?> parser, @Nonnull Class<?>... parameters) {
		return isOwnMethod(parser, "parse", parameters);
	}

	/**
	 * Tells whether the student code wrote a method a parser runs.
	 *
	 * @param parser     the class of the parser
	 * @param name       the method name
	 * @param parameters the parameter types
	 * @return whether it did, also if the method is not public
	 */
	private static boolean isOwnMethod(@Nonnull Class<?> parser, @Nonnull String name,
			@Nonnull Class<?>... parameters) {
		try {
			return isStudentFrame(parser.getMethod(name, parameters).getDeclaringClass().getName(),
					getValueFromSettings("restrictedPackage"));
		} catch (NoSuchMethodException missing) {
			return true;
		}
	}

	/**
	 * Copies the source a parser of the JDK is given, so that the code can no longer
	 * change what is checked. A {@code parse} the code wrote gets the source itself,
	 * and its own calls of parsers are checked instead.
	 *
	 * @param parser       the parser, or {@code null}
	 * @param parameters   the parameter types of the called {@code parse}
	 * @param throughSuper whether the call goes through {@code super}
	 * @param source       what the parser is given
	 * @return the copy, or the same if there is nothing to copy
	 */
	@Nullable
	static Object sourceFor(@Nullable Object parser, @Nonnull Class<?>[] parameters, boolean throughSuper,
			@Nullable Object source) {
		if (!(source instanceof InputSource given) || parser == null || !optionsAreCopied()
				|| !throughSuper && isOwnParsing(parser.getClass(), parameters)) {
			return source;
		}
		return copyOf(given);
	}

	/**
	 * Copies the source of a direct call and notes the copy for the check.
	 *
	 * @param call   the call of the parser
	 * @param source what it is given
	 * @return the copy, or the same if there is nothing to copy
	 */
	@Nullable
	static Object notedSource(@Nonnull JoinPoint call, @Nullable Object source) {
		Object handedOver = sourceFor(call.getTarget(), parametersOf(call), false, source);
		if (handedOver != source && handedOver instanceof InputSource copy) {
			COPIED.set(new CopiedSource(call, copy));
		}
		return handedOver;
	}

	/**
	 * Returns the copy the call around this one noted.
	 *
	 * @return its note, or {@code null} for none
	 */
	@Nullable
	static Object notedCopy() {
		return COPIED.get();
	}

	/**
	 * Ends what {@link #notedSource} noted about the running call.
	 *
	 * @param outer the note of the call around it, or {@code null}
	 */
	static void restoreCopy(@Nullable Object outer) {
		if (outer instanceof CopiedSource copied) {
			COPIED.set(copied);
		} else {
			COPIED.remove();
		}
	}

	/**
	 * Gives the code the resolver it chose instead of the checking one around it.
	 *
	 * @param resolver the resolver of a reader, or {@code null}
	 * @return the resolver the code chose, or {@code null} for none
	 */
	@Nullable
	static Object chosenResolver(@Nullable Object resolver) {
		return resolver instanceof CheckingEntityResolver checking ? checking.chosen : resolver;
	}

	/**
	 * Hands a handler to the reader of a {@code SAXParser}, as the JDK does at the
	 * start of parsing. Without a handler the JDK then keeps the resolver of the
	 * reader. A parser with a {@code parse} or readers of the student code gets the
	 * handler.
	 *
	 * @param target     the parser
	 * @param parameters the parameter types of the call
	 * @param handler    the handler, or {@code null}
	 * @return the handler still to be passed on, or {@code null}
	 */
	@Nullable
	static Object handedToReader(@Nullable Object target, @Nonnull Class<?>[] parameters, @Nullable Object handler) {
		if (!(target instanceof SAXParser parser) || !optionsAreCopied()
				|| reachesOwnParsing(parser.getClass(), parameters) || choosesReaders(parser)) {
			return handler;
		}
		XMLReader reader = readerOf(parser);
		if (handler instanceof DefaultHandler events) {
			if (reader instanceof Parser old) {
				old.setDocumentHandler(null);
			}
			reader.setContentHandler(events);
			reader.setEntityResolver(events);
			reader.setErrorHandler(events);
			reader.setDTDHandler(events);
			return null;
		}
		if (handler instanceof HandlerBase events && reader instanceof Parser old) {
			old.setDocumentHandler(events);
			reader.setEntityResolver(events);
			reader.setErrorHandler(events);
			reader.setDTDHandler(events);
			reader.setContentHandler(null);
			return null;
		}
		return handler;
	}

	/** Gives a parser a copy of its source. */
	Object around(Object source):
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.xmlParsingMethods()
					&& args(source, ..) && !within(JavaAspectJFileSystemAdviceDefinitions) {
		Object outer = notedCopy();
		try {
			return proceed(notedSource(thisJoinPoint, source));
		} finally {
			restoreCopy(outer);
		}
	}

	/** Hides the checking resolver from the code. */
	Object around():
			call(org.xml.sax.EntityResolver org.xml.sax.XMLReader+.getEntityResolver())
					&& !within(JavaAspectJFileSystemAdviceDefinitions) {
		return chosenResolver(proceed());
	}

	/**
	 * Lets a parser get its handler through its reader, so that Ares can check the
	 * files the handler does not resolve. It stands before the advice below, which
	 * then finds the handler in the reader.
	 */
	Object around(Object handler):
			(call(* javax.xml.parsers.SAXParser+.parse(*, org.xml.sax.helpers.DefaultHandler, ..)) ||
					call(* javax.xml.parsers.SAXParser+.parse(*, org.xml.sax.HandlerBase, ..)))
			&& args(*, handler, ..) {
		return proceed(handedToReader(thisJoinPoint.getTarget(), parametersOf(thisJoinPoint), handler));
	}

	before():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.xmlParsingMethods()
					&& !within(JavaAspectJFileSystemAdviceDefinitions) {
		guardXmlParsing(thisJoinPoint);
	}

	/**
	 * Remembers the resolver the code gives a parser that cannot be asked for it.
	 */
	before():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.xmlResolverChoices()
					&& !within(JavaAspectJFileSystemAdviceDefinitions) {
		noteChoice(thisJoinPoint.getTarget(), thisJoinPoint.getArgs()[0]);
	}

	/** Hides the guards from the code. */
	Object around():
			(call(org.xml.sax.XMLReader+ javax.xml.parsers.SAXParser+.getXMLReader()) ||
					call(org.xml.sax.Parser+ javax.xml.parsers.SAXParser+.getParser()) ||
					call(org.xml.sax.XMLReader+ org.xml.sax.XMLFilter+.getParent()))
			&& !within(JavaAspectJFileSystemAdviceDefinitions) {
		return usedObject(proceed());
	}

	/** Puts Ares before the readers a parser of the code gives the JDK. */
	Object around():
			(execution(org.xml.sax.XMLReader+ javax.xml.parsers.SAXParser+.getXMLReader()) ||
					execution(org.xml.sax.Parser+ javax.xml.parsers.SAXParser+.getParser())) {
		return guardedAnswer(proceed(), thisJoinPoint);
	}

	/** Puts Ares before the reader inside a new filter of the code. */
	after(Object filter) returning:
			execution(org.xml.sax.helpers.XMLFilterImpl+.new(..)) && this(filter) {
		if (optionsAreCopied()) {
			guardResolver(filter, thisJoinPoint, null);
		}
	}

	/** Puts Ares before the reader inside a filter the code hands over. */
	before():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.xmlReaderChoices()
					&& !within(JavaAspectJFileSystemAdviceDefinitions) {
		if (optionsAreCopied()) {
			guardResolver(thisJoinPoint.getArgs()[0], thisJoinPoint, null);
		}
	}

	/** Puts Ares before the new reader inside a filter. */
	after() returning:
			(de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.xmlReaderChoices() ||
					execution(void org.xml.sax.helpers.XMLFilterImpl+.setParent(org.xml.sax.XMLReader)))
			&& !within(JavaAspectJFileSystemAdviceDefinitions) {
		guardAgain(thisJoinPoint);
	}

	/** Puts Ares before the reader inside an adapter. */
	Object around(org.xml.sax.XMLReader reader):
			call(org.xml.sax.helpers.XMLReaderAdapter.new(org.xml.sax.XMLReader)) && args(reader) {
		return proceed(guardedReader(reader, thisJoinPoint));
	}

	/** Puts Ares before the parser inside an adapter. */
	Object around(org.xml.sax.Parser parser):
			call(org.xml.sax.helpers.ParserAdapter.new(org.xml.sax.Parser)) && args(parser) {
		return proceed(guardedParser(parser, thisJoinPoint));
	}

	/** Keeps the check if the code changes the resolver while a parser runs. */
	after() returning:
			(de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.xmlResolverChoices() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.xmlParserSettings() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.xmlParserResets())
					&& !within(JavaAspectJFileSystemAdviceDefinitions) {
		guardAgain(thisJoinPoint);
	}

	before():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.xmlParserResets() {
		CHOSEN_RESOLVERS.remove(thisJoinPoint.getTarget());
	}

	/** Checks a catalogue the code names, which could hide the opened file. */
	before():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.xmlCatalogueChoices() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.xmlParserSettings() {
		if (CATALOGUES.equals(thisJoinPoint.getArgs()[0])) {
			checkCatalogue(thisJoinPoint.getArgs()[1], thisJoinPoint);
		}
	}

	// </editor-fold>

	before():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.xmlTextMethods() {
		if (handsOverText(thisJoinPoint.getArgs())) {
			checkFileSystemInteraction("read", thisJoinPoint, new Object[] { XML_TEXT });
		}
	}

	before():
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileWriteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.filesWriteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileOutputStreamInitMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileChannelWriteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.writerMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileHandlerMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileSystemProviderWriteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.processBuilderRedirectWriteMethods() {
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
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileInspectMethods() {
		checkFileSystemInteraction("inspect", thisJoinPoint);
	}

	before():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileDeleteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.filesDeleteMethods() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileSystemProviderDeleteMethods() {
		checkFileSystemInteraction("delete", thisJoinPoint);
	}

	/**
	 * The calls the read, overwrite and create advice above check, which include
	 * every call that opens a file.
	 */
	pointcut fileOpeningCalls():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileReadMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.filesReadMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileInputStreamInitMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileChannelReadMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.midiSystemMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileSystemsReadMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileSystemProviderReadMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.scannerInitMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.randomAccessFileInitMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.processBuilderRedirectReadMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileWriteMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.filesWriteMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileOutputStreamInitMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileChannelWriteMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.writerMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileHandlerMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileSystemProviderWriteMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.processBuilderRedirectWriteMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileCreateMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.filesCreateMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileSystemProviderCreateMethods() ||
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemPointcutDefinitions.fileChannelCreateMethods();

	/**
	 * Remembers the handle a call returned, or the object a constructor made, if
	 * Ares allowed the call to create the file that handle has open.
	 */
	after() returning(Object result): fileOpeningCalls() {
		rememberOpened(result, thisJoinPoint.getTarget() != null);
	}

	/**
	 * Drops the note of an allowed creation when the call throws, so a failed
	 * opening grants nothing.
	 */
	after() throwing: fileOpeningCalls() {
		rememberCreatedHandle(null, true);
	}

}
