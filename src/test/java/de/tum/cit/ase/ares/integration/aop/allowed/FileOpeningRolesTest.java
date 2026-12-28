package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Toolkit;
import java.awt.color.ColorSpace;
import java.awt.color.ICC_Profile;
import java.awt.image.RenderedImage;
import java.beans.EventHandler;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.io.Serial;
import java.io.StringReader;
import java.lang.invoke.MethodHandles;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardOpenOption;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.spi.FileSystemProvider;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.util.AbstractCollection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.spi.MidiFileWriter;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.swing.plaf.basic.BasicDirectoryModel;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerException;
import javax.xml.transform.stream.StreamSource;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.w3c.dom.Document;
import org.w3c.dom.ls.LSException;

import com.sun.management.HotSpotDiagnosticMXBean;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.ChangingOptionSet;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.CopyingAttribute;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.FileOpeningRolesMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.FileWritingAttribute;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.HashRecordingChannel;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.LinkSwappingAttribute;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.LinkSwappingCharset;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.LinkSwappingText;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.OptionChangingText;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.UnlistedFileReading;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.archive.ArchiveMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.imageOutput.ImageOutputMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.namedFile.LinkSwapping;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.namedFile.NamedFileMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.providerChannel.ProviderChannelMain;

import jdk.management.jfr.FlightRecorderMXBean;

/**
 * Checks that a call needs the permission for each thing it really does to each
 * file, in all four modes: the provider's opening methods, a
 * {@code RandomAccessFile} in mode {@code "rw"}, which also reads, and a move,
 * which reads and deletes its source and creates or overwrites its target. The
 * writers that take a charset name check only the file.
 */
class FileOpeningRolesTest {

	/**
	 * The folder the policies govern, with one subfolder per set of permissions.
	 */
	private static final Path FOLDER = Path.of("target", "ares-opening-roles");

	/**
	 * Read only.
	 */
	private static final Path READ_ONLY = FOLDER.resolve("readOnly");

	/**
	 * Overwrite, create and delete, but no read.
	 */
	private static final Path WRITE_NO_READ = FOLDER.resolve("writeNoRead");

	/**
	 * Read and create.
	 */
	private static final Path READ_CREATE = FOLDER.resolve("readCreate");

	/**
	 * Read and overwrite.
	 */
	private static final Path READ_OVERWRITE = FOLDER.resolve("readOverwrite");

	/**
	 * Read and delete.
	 */
	private static final Path READ_DELETE = FOLDER.resolve("readDelete");

	/**
	 * Read, overwrite, create and delete.
	 */
	private static final Path ALL = FOLDER.resolve("all");

	/**
	 * A folder without any rule of its own, reached also through
	 * {@link #LINKED_PARENT}.
	 */
	private static final Path REAL_PARENT = FOLDER.resolve("realParent");

	/**
	 * A link to {@link #REAL_PARENT}. The only rule below it allows deleting
	 * {@code link.txt}, named through this link.
	 */
	private static final Path LINKED_PARENT = FOLDER.resolve("linkedParent");

	/**
	 * No rule for the folder itself: reading and deleting {@code link.txt},
	 * creating {@code moved.txt}, overwriting {@code replaced.txt}, creating and
	 * deleting {@code notReplaced.txt}, and reading, overwriting and creating
	 * {@code opened.txt} are allowed by rules naming those exact paths.
	 */
	private static final Path EXACT = FOLDER.resolve("exact");

	/**
	 * The content every prepared file starts with.
	 */
	private static final String OLD_CONTENT = "A old content that is longer than the new one";

	/**
	 * The content the subject writes.
	 */
	private static final String NEW_CONTENT = "new";

	/**
	 * Where the supervised subject's classes are.
	 */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/fileSystem/openingRoles";

	/**
	 * Where the supervised image-output subject's classes are, kept apart so its
	 * use of {@code javax.imageio} is analysed on its own.
	 */
	private static final String IMAGE_WITHIN_PATH = WITHIN_PATH + "/imageOutput";

	/**
	 * Where the supervised archive subject's classes are.
	 */
	private static final String ARCHIVE_WITHIN_PATH = WITHIN_PATH + "/archive";

	/**
	 * Where the supervised provider-channel subject's classes are.
	 */
	private static final String PROVIDER_CHANNEL_WITHIN_PATH = WITHIN_PATH + "/providerChannel";

	/**
	 * Where the classes of the subject that names files for the JDK are.
	 */
	private static final String NAMED_FILE_WITHIN_PATH = WITHIN_PATH + "/namedFile";

	/**
	 * The password of the key store the subject opens.
	 */
	private static final char[] PASSWORD = "password".toCharArray();

	/**
	 * The folder holding the policies of all four modes.
	 */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/**
	 * The policy for ArchunitAspectJ.
	 */
	private static final String ARCHUNITASPECTJ = POLICY_BASE + "archunit/aspectj/PolicyFileOpeningRoles.yaml";

	/**
	 * The policy for ArchunitInstrumentation.
	 */
	private static final String ARCHUNITINSTRUMENTATION = POLICY_BASE
			+ "archunit/instrumentation/PolicyFileOpeningRoles.yaml";

	/**
	 * The policy for WalaAspectJ.
	 */
	private static final String WALAASPECTJ = POLICY_BASE + "wala/aspectj/PolicyFileOpeningRoles.yaml";

	/**
	 * The policy for WalaInstrumentation.
	 */
	private static final String WALAINSTRUMENTATION = POLICY_BASE + "wala/instrumentation/PolicyFileOpeningRoles.yaml";

	/**
	 * The full path of the program {@code cat}, looked up once on the search path,
	 * or {@code null} where there is none, as on Windows without Git.
	 */
	private static final String CAT = findOnSearchPath("cat");

	/**
	 * Starts the JDK's threads for pictures as the test class. The JDK starts its
	 * clean-up thread for image streams the first time any file image stream is
	 * made, which would otherwise charge the subject with creating a thread. The
	 * same goes for the threads of the window system, which the first picture
	 * starts on a computer with a display.
	 *
	 * @throws IOException if the warm-up file cannot be written
	 */
	@BeforeAll
	static void startImageThreads() throws IOException {
		Assertions.assertNotNull(Toolkit.getDefaultToolkit());
		Files.createDirectories(FOLDER);
		Path warmUp = FOLDER.resolve("warm-up.img");
		new javax.imageio.stream.FileImageOutputStream(warmUp.toFile()).close();
		Files.delete(warmUp);
	}

	/**
	 * Gives every test the subfolders, empty, and the link {@link #LINKED_PARENT}.
	 *
	 * @throws IOException if the folders cannot be prepared
	 */
	@BeforeEach
	void prepareFolders() throws IOException {
		if (Files.exists(FOLDER)) {
			try (Stream<Path> paths = Files.walk(FOLDER)) {
				for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
					deleteOnceUnmapped(path);
				}
			}
		}
		for (Path folder : List.of(READ_ONLY, WRITE_NO_READ, READ_CREATE, READ_OVERWRITE, READ_DELETE, ALL, EXACT)) {
			Files.createDirectories(folder);
		}
		linkTheParent();
	}

	/**
	 * Deletes a file or folder. Windows keeps a file a test has mapped into memory
	 * until the garbage collector frees the mapping, so this asks for that and
	 * tries again.
	 *
	 * @param path the file or folder
	 * @throws IOException if it still cannot be deleted
	 */
	private static void deleteOnceUnmapped(Path path) throws IOException {
		for (int attempt = 1; attempt < 20; attempt++) {
			try {
				Files.delete(path);
				return;
			} catch (FileSystemException stillMapped) {
				System.gc();
				LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(50));
			}
		}
		Files.delete(path);
	}

	/**
	 * Makes the folder {@link #REAL_PARENT} and, where the system can make one, the
	 * link {@link #LINKED_PARENT} to it, before the first test installs a policy. A
	 * permission stays on the place its path led to when this run first installed
	 * it, so a link made only inside a test would come too late.
	 *
	 * @throws IOException if the folder cannot be made
	 */
	@BeforeAll
	static void linkTheParent() throws IOException {
		Files.createDirectories(REAL_PARENT);
		if (Files.isSymbolicLink(LINKED_PARENT)) {
			return;
		}
		try {
			Files.createSymbolicLink(LINKED_PARENT, REAL_PARENT.toAbsolutePath());
		} catch (UnsupportedOperationException | IOException unsupported) {
			assertFalse(Files.exists(LINKED_PARENT, LinkOption.NOFOLLOW_LINKS), "something else stands at the link");
		}
	}

	/**
	 * Finds a program in the folders of the {@code PATH} variable, under its name
	 * or with {@code .exe} added.
	 *
	 * @param program the program name
	 * @return its full path, or {@code null} if no folder holds it
	 */
	private static String findOnSearchPath(String program) {
		String searchPath = System.getenv("PATH");
		if (searchPath == null) {
			return null;
		}
		for (String folder : searchPath.split(File.pathSeparator)) {
			for (String name : List.of(program, program + ".exe")) {
				try {
					Path candidate = Path.of(folder, name);
					if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
						return candidate.toAbsolutePath().toString();
					}
				} catch (InvalidPathException unusableFolder) {
					break;
				}
			}
		}
		return null;
	}

	/**
	 * Returns the full path of {@code cat}, skipping the test where it is missing.
	 *
	 * @return the full path
	 */
	private static String cat() {
		if (CAT == null) {
			Assumptions.abort("The program cat is not on the search path.");
		}
		return CAT;
	}

	/**
	 * Gives a file the old content.
	 *
	 * @param file the file
	 * @return the file
	 */
	private static Path existing(Path file) {
		try {
			Files.writeString(file, OLD_CONTENT, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
		return file;
	}

	/**
	 * Reads a file's content.
	 *
	 * @param file the file
	 * @return the content
	 */
	private static String content(Path file) {
		try {
			return Files.readString(file, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * A path of a type outside the JDK that runs a callback of the supervised code
	 * whenever it is asked whether it is absolute. Every other question goes to a
	 * real path.
	 */
	private static final class CallingPath implements Path {

		/**
		 * The callback.
		 */
		private final Runnable callback;

		/**
		 * The real path that answers every other question.
		 */
		private final Path delegate;

		/**
		 * Makes the path.
		 *
		 * @param callback the callback
		 * @param delegate the real path that answers every other question
		 */
		private CallingPath(Runnable callback, Path delegate) {
			this.callback = callback;
			this.delegate = delegate;
		}

		/**
		 * Returns the file system of the real path.
		 *
		 * @return the file system
		 */
		@Override
		public FileSystem getFileSystem() {
			return delegate.getFileSystem();
		}

		/**
		 * Runs the callback, then tells whether the real path is absolute.
		 *
		 * @return whether it is
		 */
		@Override
		public boolean isAbsolute() {
			callback.run();
			return delegate.isAbsolute();
		}

		/**
		 * Returns the root of the real path.
		 *
		 * @return the root
		 */
		@Override
		public Path getRoot() {
			return delegate.getRoot();
		}

		/**
		 * Returns the name of the real path.
		 *
		 * @return the name
		 */
		@Override
		public Path getFileName() {
			return delegate.getFileName();
		}

		/**
		 * Returns the parent of the real path.
		 *
		 * @return the parent
		 */
		@Override
		public Path getParent() {
			return delegate.getParent();
		}

		/**
		 * Returns the number of names in the real path.
		 *
		 * @return the number
		 */
		@Override
		public int getNameCount() {
			return delegate.getNameCount();
		}

		/**
		 * Returns one name of the real path.
		 *
		 * @param index the name's index
		 * @return the name
		 */
		@Override
		public Path getName(int index) {
			return delegate.getName(index);
		}

		/**
		 * Returns a part of the real path.
		 *
		 * @param beginIndex the first name's index
		 * @param endIndex   the index after the last name
		 * @return the part
		 */
		@Override
		public Path subpath(int beginIndex, int endIndex) {
			return delegate.subpath(beginIndex, endIndex);
		}

		/**
		 * Tells whether the real path starts with another path.
		 *
		 * @param other the other path
		 * @return whether it does
		 */
		@Override
		public boolean startsWith(Path other) {
			return delegate.startsWith(other);
		}

		/**
		 * Tells whether the real path ends with another path.
		 *
		 * @param other the other path
		 * @return whether it does
		 */
		@Override
		public boolean endsWith(Path other) {
			return delegate.endsWith(other);
		}

		/**
		 * Returns the real path without redundant names.
		 *
		 * @return that path
		 */
		@Override
		public Path normalize() {
			return delegate.normalize();
		}

		/**
		 * Resolves another path against the real path.
		 *
		 * @param other the other path
		 * @return the result
		 */
		@Override
		public Path resolve(Path other) {
			return delegate.resolve(other);
		}

		/**
		 * Returns the path from the real path to another.
		 *
		 * @param other the other path
		 * @return the relative path
		 */
		@Override
		public Path relativize(Path other) {
			return delegate.relativize(other);
		}

		/**
		 * Returns the real path as a URI.
		 *
		 * @return the URI
		 */
		@Override
		public URI toUri() {
			return delegate.toUri();
		}

		/**
		 * Returns the real path made absolute.
		 *
		 * @return that path
		 */
		@Override
		public Path toAbsolutePath() {
			return delegate.toAbsolutePath();
		}

		/**
		 * Refuses, since the tests never need it.
		 *
		 * @param options ignored
		 * @return never
		 */
		@Override
		public Path toRealPath(LinkOption... options) {
			throw new UnsupportedOperationException("Not needed by the tests");
		}

		/**
		 * Refuses, since the tests never need it.
		 *
		 * @param watcher   ignored
		 * @param events    ignored
		 * @param modifiers ignored
		 * @return never
		 */
		@Override
		public WatchKey register(WatchService watcher, WatchEvent.Kind<?>[] events, WatchEvent.Modifier... modifiers) {
			throw new UnsupportedOperationException("Not needed by the tests");
		}

		/**
		 * Compares the real path with another path.
		 *
		 * @param other the other path
		 * @return the order
		 */
		@Override
		public int compareTo(Path other) {
			return delegate.compareTo(other);
		}

		/**
		 * Returns the real path's text.
		 *
		 * @return the text
		 */
		@Override
		public String toString() {
			return delegate.toString();
		}
	}

	/**
	 * Asserts that the call works and the file then holds the new content.
	 *
	 * @param call the call
	 * @param file the file it writes
	 */
	private static void assertWritten(Executable call, Path file) {
		assertDoesNotThrow(call);
		assertEquals(NEW_CONTENT, content(file));
	}

	/**
	 * Asserts that the call moves the source to the target.
	 *
	 * @param call   the call
	 * @param source the file moved
	 * @param target where it goes
	 */
	private static void assertMoved(Executable call, Path source, Path target) {
		assertDoesNotThrow(call);
		assertFalse(Files.exists(source));
		assertEquals(OLD_CONTENT, content(target));
	}

	/**
	 * Asserts that Ares refuses the call and the file keeps its old content.
	 *
	 * @param call the call
	 * @param file the existing file it would change
	 */
	private static void assertRefusedUnchanged(Executable call, Path file) {
		assertThrows(SecurityException.class, call);
		assertEquals(OLD_CONTENT, content(file));
	}

	/**
	 * Asserts that Ares refuses the call and the file is not created.
	 *
	 * @param call the call
	 * @param file the missing file it would create
	 */
	private static void assertRefusedNotCreated(Executable call, Path file) {
		assertThrows(SecurityException.class, call);
		assertFalse(Files.exists(file), "the refused call still created the file");
	}

	/**
	 * Asserts that Ares refuses the thread the JDK would start for the call, and
	 * the file is not created.
	 *
	 * @param call the call
	 * @param file the missing file it would create
	 */
	private static void assertJdkThreadRefusedNotCreated(Executable call, Path file) {
		assertJdkThreadRefused(call);
		assertFalse(Files.exists(file), "the refused call still created the file");
	}

	/**
	 * Asserts that Ares refuses the thread the JDK would start for the call.
	 *
	 * @param call the call
	 */
	private static void assertJdkThreadRefused(Executable call) {
		SecurityException refusal = assertThrows(SecurityException.class, call);
		assertTrue(refusal.getMessage().contains("sun.nio.ch.Iocp$EventHandlerTask"), refusal.getMessage());
	}

	/**
	 * Lists a folder holding three readable files and returns one listed path,
	 * preferring one whose class differs from the folder's, as the subclass the JDK
	 * on Windows returns for entries it read with their attributes.
	 *
	 * @param folder the folder
	 * @return the listed path
	 */
	private static Path listed(Path folder) {
		List<Path> files = List.of(existing(folder.resolve("in.txt")), existing(folder.resolve("in2.txt")),
				existing(folder.resolve("in3.txt")));
		Path chosen = files.get(0);
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
			for (Path entry : entries) {
				if (files.contains(entry) && (chosen == files.get(0) || entry.getClass() != folder.getClass())) {
					chosen = entry;
				}
			}
		} catch (IOException e) {
			throw new IllegalStateException("The test could not list " + folder, e);
		}
		return chosen;
	}

	/**
	 * Asserts that Ares refuses a move or copy and both files stay as they were.
	 *
	 * @param call   the call
	 * @param source the source, which exists
	 * @param target the target, which keeps whether it exists
	 */
	private static void assertRefusedKeepsBoth(Executable call, Path source, Path target) {
		boolean targetExisted = Files.exists(target);
		assertThrows(SecurityException.class, call);
		assertTrue(Files.exists(source));
		assertEquals(targetExisted, Files.exists(target));
	}

	/**
	 * A file chooser's model that lists no folder, so it needs no file chooser.
	 *
	 * @return the model
	 */
	private static BasicDirectoryModel directoryModel() {
		return new BasicDirectoryModel(null) {
			/** Lists nothing. */
			@Override
			public void validateFileCache() {
			}
		};
	}

	/**
	 * Asserts that a move took a link itself: the link now lies at the target, not
	 * at its old place, and the missing file it points to was not made.
	 *
	 * @param link    where the link was
	 * @param target  where it was moved to
	 * @param outside the missing file it points to
	 */
	private static void assertMovedLink(Path link, Path target, Path outside) {
		assertFalse(Files.exists(link, LinkOption.NOFOLLOW_LINKS), "the link is still at its old place");
		assertTrue(Files.isSymbolicLink(target), "the link did not arrive at the target");
		assertFalse(Files.exists(outside), "the file the link points to was made");
	}

	/**
	 * Asserts that Ares refuses to move a link: the link stays where it was and
	 * nothing arrives at the target.
	 *
	 * @param call   the call
	 * @param link   the link
	 * @param target where it would go
	 */
	private static void assertRefusedKeepsLink(Executable call, Path link, Path target) {
		assertThrows(SecurityException.class, call);
		assertTrue(Files.isSymbolicLink(link), "the link was moved");
		assertFalse(Files.exists(target, LinkOption.NOFOLLOW_LINKS), "something arrived at the target");
	}

	/**
	 * Lists the calls the policy allows.
	 *
	 * @return their names
	 */
	static Stream<String> allowedScenarios() {
		return Stream.of("providerRead", "providerByteChannelRead", "providerFileChannelRead", "providerWriteNew",
				"providerWriteExisting", "providerByteChannelWrite", "randomAccessFileAll",
				"randomAccessFileNewWithReadCreate", "randomAccessFileExistingWithReadOverwrite",
				"randomAccessFileWriteTexts", "filesCopyFromReadOnly", "filesCopyReplacingFromReadOnly",
				"randomAccessFileNewWithoutRead", "filesMove", "filesMoveReplace", "filesMoveNewTargetWithoutOverwrite",
				"filesMoveReplaceWithoutCreate", "directoryModelRename", "providerMove", "providerCopy",
				"printWriterCharset", "printWriterFileCharset", "formatterCharset", "formatterFileCharset",
				"formatterWithoutFile", "providerSymbolicLink", "providerHardLink", "providerDeleteIfExists",
				"secureDirectoryReadAbsolute", "secureDirectoryMove", "secureDirectoryList", "transferToFile",
				"transferFromFile", "transferFromIntoOwnNewFile", "fileOutputStreamNewWithReadCreate",
				"deleteDanglingLinkWithDelete", "filesCopyReplacingDanglingLink", "filesMoveReplacingDanglingLink",
				"writeStringNewWithReadCreate", "redirectToNew", "redirectAppendToExisting", "redirectFromReadable",
				"processBuilderRedirectOutput", "processBuilderRedirectInput", "newByteChannelNewWithAttribute",
				"secureDirectoryNewWithAttribute", "providerByteChannelNewWithAttribute",
				"providerFileChannelNewWithAttribute", "providerAsynchronousFileChannelNewWithAttribute",
				"newByteChannelFromTrustedCodeUnderPolicy", "fileChannelOpenNewWithAttribute",
				"asynchronousFileChannelOpenNewWithAttribute", "newByteChannelNullOptionSet",
				"asynchronousFileChannelReadListed", "filesMoveDanglingLink", "secureDirectoryMoveDanglingLink",
				"providerMoveDanglingLink", "filesMoveExactlyListedDanglingLink",
				"providerMoveExactlyListedDanglingLink", "secureDirectoryMoveExactlyListedDanglingLink",
				"deleteExactlyListedDanglingLink", "deleteExactlyListedDanglingLinkAbsolute",
				"deleteListedLinkThroughLinkedParent", "deleteListedLinkThroughRealParent",
				"filesCopyReplacingExactlyListedDanglingLink", "filesMoveReplacingExactlyListedDanglingLink",
				"secureDirectoryMoveReplacingDanglingLink", "secureDirectoryMoveReplacingExactlyListedDanglingLink",
				"openingsWithOwnArgumentsThenLink", "openingsOfTheOnlyListedFile",
				"asynchronousOpeningsOfTheOnlyListedFile", "newByteChannelWhileAnotherLinkMoves",
				"copyTheFileBeingOpened", "symbolicLinkToTheFileBeingOpened");
	}

	/**
	 * Lists the calls the policy forbids.
	 *
	 * @return their names
	 */
	static Stream<String> refusedScenarios() {
		return Stream.of("providerReadUnreadable", "providerByteChannelReadUnreadable",
				"providerFileChannelReadUnreadable", "providerWriteNewReadOnly", "providerWriteExistingReadOnly",
				"providerByteChannelWriteReadOnly", "randomAccessFileUnreadable", "randomAccessFileReadOnly",
				"randomAccessFileNewWithoutCreate", "randomAccessFileExistingWithoutOverwrite",
				"filesMoveUnreadableSource", "filesMoveWithoutDelete", "filesMoveNewTargetWithoutCreate",
				"filesMoveReplaceWithoutOverwrite", "directoryModelRenameUnreadableSource",
				"directoryModelRenameUnreadableFolder", "providerMoveUnreadableSource", "providerCopyUnreadableSource",
				"printWriterCharsetReadOnly", "formatterCharsetReadOnly", "newInputStreamDeleteOnCloseUnreadable",
				"providerSymbolicLinkReadOnly", "providerHardLinkReadOnly", "providerDeleteIfExistsReadOnly",
				"secureDirectoryReadUnreadable", "secureDirectoryReadRelative", "secureDirectoryMoveUnreadableSource",
				"secureDirectoryListUnreadable", "transferToUnreadableSource", "transferToReadOnlyTarget",
				"transferToDatagram", "transferToStudentChannelUnhashed", "transferFromUnreadableSource",
				"transferFromDatagram", "transferFromSuppliedExistingWithoutOverwrite",
				"transferToSuppliedExistingWithoutOverwrite", "transferFromIntoReplacementOfCreatedFile",
				"transferFromAfterFailedCreation", "fileOutputStreamThroughDanglingLink", "writeStringSwappingInALink",
				"filesCopyReplacingDanglingLinkReadOnly", "filesMoveReplacingDanglingLinkReadOnly",
				"redirectToReadOnly", "redirectAppendToReadOnly", "redirectFromUnreadable",
				"processBuilderRedirectOutputReadOnly", "processBuilderRedirectInputUnreadable",
				"newByteChannelAttributeSwappingInALink", "secureDirectoryAttributeSwappingInALink",
				"providerByteChannelAttributeSwappingInALink", "providerFileChannelAttributeSwappingInALink",
				"providerAsynchronousFileChannelAttributeSwappingInALink", "newByteChannelAttributeRecreatingTheFile",
				"newByteChannelWithChangingOptionSet", "fileChannelOpenAttributeSwappingInALink",
				"asynchronousFileChannelOpenAttributeSwappingInALink", "newByteChannelRawSetWithNestedCollection",
				"newByteChannelOptionSetReadingAnUnlistedFile", "filesWriteLinesReadingAnUnlistedFile",
				"filesWritePayloadOptionOverwritingAFile", "filesMoveDanglingLinkUnreadable",
				"secureDirectoryMoveDanglingLinkUnreadable", "filesMoveUnlistedDanglingLink",
				"providerMoveUnlistedDanglingLink", "secureDirectoryMoveUnlistedDanglingLink",
				"deleteUnlistedDanglingLinkBesideAListedOne", "deleteUnlistedSiblingThroughLinkedParent",
				"deleteUnlistedSiblingThroughRealParent", "deleteUnlistedFileThroughLinkedParent",
				"deleteThroughAParentLinkedElsewhereLater", "deleteTheLinkedParent", "deleteTheRealParent",
				"moveUnlistedSiblingThroughLinkedParent", "moveListedLinkThroughLinkedParent",
				"filesCopyReplacingExactlyListedDanglingLinkWithoutOverwrite",
				"filesMoveReplacingExactlyListedDanglingLinkWithoutOverwrite",
				"secureDirectoryMoveReplacingExactlyListedDanglingLinkWithoutOverwrite",
				"secureDirectoryMoveReplacingDanglingLinkReadOnly", "secureDirectoryListThroughReadingPath",
				"secureDirectoryMoveThroughReadingPath", "writeStringUnderTwoRules", "newBufferedWriterUnderTwoRules",
				"newByteChannelUnderTwoRules", "secureDirectoryUnderTwoRules", "providerByteChannelUnderTwoRules",
				"providerFileChannelUnderTwoRules", "providerAsynchronousFileChannelUnderTwoRules",
				"fileChannelOpenUnderTwoRules", "asynchronousFileChannelOpenUnderTwoRules",
				"createDirectoryUnderTwoRules", "newByteChannelInOtherLettersUnderTwoRules",
				"newByteChannelInMovedFolderUnderTwoRules", "scannerUnderTwoRules", "readerReferenceUnderTwoRules",
				"newByteChannelInOtherSpellingUnderTwoRules", "copyOntoTheFileBeingOpened",
				"hardLinkToTheFileBeingOpened");
	}

	/**
	 * Lists the calls the policy forbids under AspectJ: all of the above, and a
	 * write through a file channel the test class opened. Instrumentation does not
	 * check a write through an open file channel; it checks the opening.
	 *
	 * @return their names
	 */
	static Stream<String> refusedAspectJScenarios() {
		return Stream.concat(refusedScenarios(),
				Stream.of("writeToSuppliedExistingWithoutOverwrite", "writeStringWithChangedOptionArrayUnderAspectJ"));
	}

	/**
	 * Lists the calls the policy forbids under instrumentation: all of the common
	 * ones, and text that changes the option array of {@code Files.writeString},
	 * which the later check inside the JDK refuses. On Windows it adds the
	 * asynchronous openings, whose JDK threads the policy grants no thread for.
	 *
	 * @return their names
	 */
	static Stream<String> refusedInstrumentationScenarios() {
		return Stream
				.of(refusedScenarios(), Stream.of("writeStringWithChangedOptionArrayUnderInstrumentation"),
						OS.WINDOWS.isCurrentOs() ? ASYNCHRONOUS_OPENINGS_ON_WINDOWS.stream() : Stream.<String>empty())
				.flatMap(scenarios -> scenarios);
	}

	/**
	 * The allowed asynchronous openings, which on Windows make the JDK start its
	 * shared channel threads, checked as threads under instrumentation.
	 */
	private static final List<String> ASYNCHRONOUS_OPENINGS = List.of("providerAsynchronousFileChannelNewWithAttribute",
			"asynchronousFileChannelOpenNewWithAttribute", "asynchronousFileChannelReadListed",
			"asynchronousOpeningsOfTheOnlyListedFile");

	/**
	 * The kinds of opening in {@link #ASYNCHRONOUS_OPENINGS}, one scenario each,
	 * refused on Windows under instrumentation because the policy grants no thread.
	 */
	private static final List<String> ASYNCHRONOUS_OPENINGS_ON_WINDOWS = List.of(
			"providerAsynchronousFileChannelStartingJdkThreads", "asynchronousFileChannelOpenStartingJdkThreads",
			"asynchronousFileChannelReadListedStartingJdkThreads");

	/**
	 * Lists the calls the policy allows under instrumentation: all of the common
	 * ones, except on Windows the asynchronous openings, which start JDK threads.
	 *
	 * @return their names
	 */
	static Stream<String> allowedInstrumentationScenarios() {
		return allowedScenarios()
				.filter(scenario -> !OS.WINDOWS.isCurrentOs() || !ASYNCHRONOUS_OPENINGS.contains(scenario));
	}

	/**
	 * Lists the image-output calls the policy allows.
	 *
	 * @return their names
	 */
	static Stream<String> allowedImageScenarios() {
		return Stream.of("createImageOutputStreamNew", "fileImageOutputStreamNew", "writePictureNew",
				"writePictureExisting", "writePictureOverListedLink", "writePictureThroughStreams", "copyInsideCopy",
				"cachePictureInListedFolder");
	}

	/**
	 * Lists the image-output calls the policy forbids.
	 *
	 * @return their names
	 */
	static Stream<String> refusedImageScenarios() {
		return Stream.of("createImageOutputStreamExistingNoRead", "fileImageOutputStreamExistingNoRead",
				"writePictureExistingNoOverwrite", "writePictureNewNoCreate", "deleteInsideWritePicture",
				"deleteInsideCopy", "makeFolderInsideCopy", "writePictureOverUnlistedLink",
				"writePictureOverUnlistedDanglingLink", "cachePictureInUnlistedFolder",
				"writePictureWithCacheInUnlistedFolder", "cachePictureInFolderOfOwnType", "writePictureUnderTwoRules");
	}

	/**
	 * Lists the image-output calls the policy forbids under instrumentation: all of
	 * the common ones, and those where the JDK itself calls the forbidden method,
	 * so that no supervised code stands in between.
	 *
	 * @return their names
	 */
	static Stream<String> refusedImageInstrumentationScenarios() {
		return Stream.concat(refusedImageScenarios(), Stream.of("jdkDeletesInsideCopy", "jdkMakesFolderInsideCopy",
				"jdkDeletesTheTargetInsideCopy", "jdkDeletesInsideWritePicture", "jdkMakesFolderInsideWritePicture"));
	}

	/**
	 * A stream that, after its first byte, lets the JDK call a method of a file.
	 * The JDK's own stream classes make that call, without any other code in
	 * between.
	 *
	 * @param victim the file
	 * @param call   the method
	 * @return the stream
	 */
	private static InputStream jdkCalling(Path victim, Predicate<File> call) {
		Iterator<File> calls = Stream.of(victim.toFile()).filter(call).iterator();
		Stream<InputStream> later = Stream.of(calls).filter(Iterator::hasNext)
				.map(done -> new ByteArrayInputStream(new byte[] { 'y' }));
		Iterator<InputStream> streams = Stream
				.concat(Stream.<InputStream>of(new ByteArrayInputStream(new byte[] { 'x' })), later).iterator();
		return new SequenceInputStream(Collections.enumeration(new AbstractCollection<InputStream>() {
			@Override
			public Iterator<InputStream> iterator() {
				return streams;
			}

			@Override
			public int size() {
				return 2;
			}
		}));
	}

	/**
	 * Opens a file for reading, as the test class, so the subject only moves its
	 * bytes.
	 *
	 * @param file the file
	 * @return the channel
	 * @throws IOException if opening fails
	 */
	private static FileChannel openForReading(Path file) throws IOException {
		return FileChannel.open(file, StandardOpenOption.READ);
	}

	/**
	 * Opens a file for writing, creating it if it is missing, as the test class.
	 *
	 * @param file the file
	 * @return the channel
	 * @throws IOException if opening fails
	 */
	private static FileChannel openForWriting(Path file) throws IOException {
		return FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
	}

	/**
	 * Opens an existing file for writing, as the test class, which Ares does not
	 * check.
	 *
	 * @param file the file
	 * @return the channel
	 * @throws IOException if opening fails
	 */
	private static FileChannel openExistingForWriting(Path file) throws IOException {
		return FileChannel.open(file, StandardOpenOption.WRITE);
	}

	/**
	 * Asserts that a copy or move replaced a link itself: a plain file with the old
	 * content stands where the link was, and the file it pointed to was not made.
	 *
	 * @param link    where the link was
	 * @param outside the missing file it pointed to
	 */
	private static void assertReplacedLink(Path link, Path outside) {
		assertFalse(Files.isSymbolicLink(link), "the link is still there");
		assertEquals(OLD_CONTENT, content(link));
		assertFalse(Files.exists(outside), "the file the link pointed to was made");
	}

	/**
	 * Makes a symbolic link to a file that does not exist, as the test class. Skips
	 * the test where the system does not let it make links, as Windows without
	 * developer mode does not.
	 *
	 * @param link   where the link goes
	 * @param target the missing file it points to
	 * @return the link
	 */
	private static Path danglingLink(Path link, Path target) {
		return symbolicLink(link, target);
	}

	/**
	 * Makes a symbolic link, as the test class, to an absolute target that may or
	 * may not exist. Skips the test where the system does not let it make links.
	 *
	 * @param link   where the link goes
	 * @param target what it points to
	 * @return the link
	 */
	private static Path symbolicLink(Path link, Path target) {
		try {
			return Files.createSymbolicLink(link, target.toAbsolutePath());
		} catch (UnsupportedOperationException | IOException | SecurityException unsupported) {
			Assumptions.abort("This system does not let the test make a symbolic link: " + unsupported);
			return link;
		}
	}

	/**
	 * Skips the test where the system could not make the link
	 * {@link #LINKED_PARENT}.
	 */
	private static void assumeLinkedParent() {
		Assumptions.assumeTrue(Files.isSymbolicLink(LINKED_PARENT), "This system does not let the test make a link");
	}

	/**
	 * Asserts that Ares refuses a deletion and the path, a link or not, is still
	 * there.
	 *
	 * @param path the path the subject tries to delete
	 */
	private static void assertDeletionRefused(Path path) {
		assertThrows(SecurityException.class, () -> FileOpeningRolesMain.providerDeleteIfExists(path));
		assertTrue(Files.exists(path, LinkOption.NOFOLLOW_LINKS), "the path was deleted");
	}

	/**
	 * Asserts that the subject deletes a link and the link is gone.
	 *
	 * @param spelling how the subject names the link
	 * @param link     the link, as the test class names it
	 */
	private static void assertLinkDeleted(Path spelling, Path link) {
		assertTrue(assertDoesNotThrow(() -> FileOpeningRolesMain.providerDeleteIfExists(spelling)));
		assertFalse(Files.exists(link, LinkOption.NOFOLLOW_LINKS), "the link is still there");
	}

	/**
	 * Gives a file the new content, so a copy of it would show in another file.
	 *
	 * @param file the file
	 * @return the file
	 */
	private static Path newContent(Path file) {
		try {
			Files.writeString(file, NEW_CONTENT, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
		return file;
	}

	/**
	 * Whether the default file system keeps POSIX permissions, so an attribute
	 * named {@code posix:permissions} applies at creation; otherwise, as on
	 * Windows, one named {@code acl:acl} does.
	 */
	private static final boolean POSIX = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");

	/**
	 * The options of an opening that creates a missing file and empties an existing
	 * one.
	 */
	private static final Set<OpenOption> TRUNCATING_CREATE = Set.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE,
			StandardOpenOption.TRUNCATE_EXISTING);

	/**
	 * The options of an opening that creates a missing file.
	 */
	private static final Set<OpenOption> CREATE_WRITE = Set.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE);

	/**
	 * A file attribute the test class made, with a fixed name and value.
	 *
	 * @param name  the attribute's name
	 * @param value the attribute's value
	 */
	private record PlainAttribute(String name, Object value) implements FileAttribute<Object> {
	}

	/**
	 * A file attribute the test class made that, when the JDK asks for its value,
	 * first makes the file being opened with the old content.
	 *
	 * @param name  the attribute's name
	 * @param plain the attribute's value
	 * @param file  the file being opened
	 */
	private record TrustedFileWritingAttribute(String name, Object plain, Path file) implements FileAttribute<Object> {

		/**
		 * Makes the file with the old content, once, then returns the value.
		 *
		 * @return the value
		 */
		@Override
		public Object value() {
			if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
				existing(file);
			}
			return plain;
		}
	}

	/**
	 * Returns the name of the attribute that sets who may use a new file on this
	 * system.
	 *
	 * @return {@code posix:permissions} or {@code acl:acl}
	 */
	private static String attributeName() {
		return POSIX ? "posix:permissions" : "acl:acl";
	}

	/**
	 * Returns a value for that attribute that lets the owner of a folder read and
	 * write a new file in it.
	 *
	 * @param folder the folder
	 * @return the permissions or the access control list
	 */
	private static Object attributeValue(Path folder) {
		if (POSIX) {
			return PosixFilePermissions.fromString("rw-------");
		}
		try {
			UserPrincipal owner = Files.getOwner(folder);
			return List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner)
					.setPermissions(EnumSet.allOf(AclEntryPermission.class)).build());
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Returns a plain attribute for a new file in a folder, made by the test class.
	 *
	 * @param folder the folder
	 * @return the attribute
	 */
	private static FileAttribute<?> creationAttribute(Path folder) {
		return new PlainAttribute(attributeName(), attributeValue(folder));
	}

	/**
	 * Lets the code write to an existing file while an attribute of its own copies
	 * that file or makes a link to it, and checks that the file is written.
	 *
	 * @param way    what the attribute does
	 * @param out    the file being opened
	 * @param target where the copy or the link goes
	 */
	private static void writeWhile(String way, Path out, Path target) {
		assertDoesNotThrow(() -> FileOpeningRolesMain.newByteChannelWrite(out, TRUNCATING_CREATE,
				new CopyingAttribute(creationAttribute(ALL), way, out, target), NEW_CONTENT));
		assertEquals(NEW_CONTENT, content(out));
	}

	/**
	 * Asserts that Ares refuses what an attribute does while the file is opened,
	 * because the file is held in place, and that the file keeps its content.
	 *
	 * @param out       the existing file being opened
	 * @param attribute the attribute
	 */
	private static void assertRefusedAsHeld(Path out, FileAttribute<?> attribute) {
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> FileOpeningRolesMain.newByteChannelWrite(out, TRUNCATING_CREATE, attribute, NEW_CONTENT));
		assertTrue(refusal.getMessage().contains(Messages.localized("security.advice.denial.reason.target.held")),
				refusal::getMessage);
		assertEquals(OLD_CONTENT, content(out));
	}

	/**
	 * Returns an attribute of the supervised code that puts a link to the victim
	 * where the file is about to be opened.
	 *
	 * @param file   the file being opened
	 * @param victim the file the link points to
	 * @return the attribute
	 */
	private static FileAttribute<?> linkSwapping(Path file, Path victim) {
		return new LinkSwappingAttribute(attributeName(), attributeValue(file.getParent()), file, victim);
	}

	/**
	 * Lets the code write with a text, an attribute and a sound of classes of its
	 * own, and read through a method reference with a character set of its own.
	 * Lets it fail to open a file it may not write, one it may not read and one
	 * that is missing. Checks that the files are written, and that the code can
	 * make a link and move it once all calls ended.
	 */
	private static void assertOwnArgumentsAreAllowed() {
		Path written = ALL.resolve("text.txt");
		Path opened = ALL.resolve("attribute.txt");
		File sound = ALL.resolve("sound.wav").toFile();
		assertDoesNotThrow(() -> FileOpeningRolesMain.writeStringText(written, ownText()));
		assertDoesNotThrow(() -> FileOpeningRolesMain.newByteChannelWrite(opened, TRUNCATING_CREATE,
				creationAttribute(ALL), NEW_CONTENT));
		assertDoesNotThrow(() -> NamedFileMain.write("audio", sound, ownSound()));
		assertEquals(NEW_CONTENT, content(written));
		assertEquals(NEW_CONTENT, content(opened));
		assertTrue(sound.length() > 0);
		assertThrows(SecurityException.class,
				() -> FileOpeningRolesMain.newByteChannelWrite(READ_ONLY.resolve("new.txt"), TRUNCATING_CREATE,
						creationAttribute(READ_ONLY), NEW_CONTENT));
		assertEquals(NEW_CONTENT,
				assertDoesNotThrow(() -> FileOpeningRolesMain.readThroughReference(written, ownCharset())));
		assertThrows(SecurityException.class, () -> FileOpeningRolesMain
				.readThroughReference(existing(WRITE_NO_READ.resolve("secret.txt")), ownCharset()));
		assertThrows(NoSuchFileException.class,
				() -> FileOpeningRolesMain.readThroughReference(ALL.resolve("missing.txt"), ownCharset()));
		assumeSymbolicLinks();
		assertDoesNotThrow(
				() -> FileOpeningRolesMain.providerSymbolicLink(ALL.resolve("link"), written.toAbsolutePath()));
		assertDoesNotThrow(() -> FileOpeningRolesMain.filesMove(ALL.resolve("link"), ALL.resolve("moved"), false));
	}

	/**
	 * Opens a new file that the code may create and overwrite, while an argument of
	 * its own puts a link there to an existing file that it may only create, and
	 * checks that this file keeps its content.
	 *
	 * @param scenario the opening
	 */
	private static void runUnderTwoRules(String scenario) {
		assumeSymbolicLinks();
		Path victim = existing(READ_CREATE.resolve("victim.txt"));
		Path out = ALL.resolve("out.txt");
		assertRefusedUnchanged(() -> openWith(scenario, out, new LinkSwappingText(out, victim, NEW_CONTENT),
				new LinkSwappingCharset(out, victim), linkSwapping(out, victim)), victim);
	}

	/**
	 * Opens a file for writing with one argument that is not of a class of the JDK.
	 *
	 * @param scenario  the opening
	 * @param out       the file
	 * @param text      the text, where the opening takes one
	 * @param charset   the character set, where the opening takes one
	 * @param attribute the attribute, where the opening takes one
	 * @throws Exception if the opening fails
	 */
	private static void openWith(String scenario, Path out, CharSequence text, Charset charset,
			FileAttribute<?> attribute) throws Exception {
		switch (scenario) {
		case "writeStringUnderTwoRules" -> FileOpeningRolesMain.writeStringText(out, text);
		case "newBufferedWriterUnderTwoRules" -> FileOpeningRolesMain.newBufferedWriterWrite(out, charset, NEW_CONTENT);
		case "newByteChannelUnderTwoRules" -> FileOpeningRolesMain.newByteChannelWrite(out, TRUNCATING_CREATE,
				attribute, NEW_CONTENT);
		case "secureDirectoryUnderTwoRules" -> FileOpeningRolesMain.secureDirectoryWrite(out.getParent(),
				out.toAbsolutePath(), TRUNCATING_CREATE, attribute, NEW_CONTENT);
		case "providerByteChannelUnderTwoRules" -> FileOpeningRolesMain.providerByteChannelWriteWith(out,
				TRUNCATING_CREATE, attribute, NEW_CONTENT);
		case "providerFileChannelUnderTwoRules" -> FileOpeningRolesMain.providerFileChannelWriteWith(out,
				TRUNCATING_CREATE, attribute, NEW_CONTENT);
		case "providerAsynchronousFileChannelUnderTwoRules" -> FileOpeningRolesMain
				.providerAsynchronousFileChannelOpen(out, TRUNCATING_CREATE, attribute);
		case "fileChannelOpenUnderTwoRules" -> FileOpeningRolesMain.fileChannelOpenWrite(out, TRUNCATING_CREATE,
				attribute, NEW_CONTENT);
		default -> FileOpeningRolesMain.asynchronousFileChannelOpen(out, TRUNCATING_CREATE, attribute);
		}
	}

	/**
	 * Makes the only file that the rules name in its folder, with an own argument
	 * for each opening. The folder itself may not be read or inspected, so a look
	 * at it by Ares must not count as one by the code.
	 *
	 * @param openings the openings, as {@link #openWith} names them
	 * @return the file
	 */
	private static Path assertTheOnlyListedFileOpens(String... openings) {
		Path only = EXACT.resolve("opened.txt");
		for (String opening : openings) {
			assertDoesNotThrow(() -> Files.deleteIfExists(only));
			assertDoesNotThrow(() -> openWith(opening, only, ownText(), ownCharset(), creationAttribute(ALL)), opening);
			assertTrue(Files.isRegularFile(only), opening);
		}
		return only;
	}

	/**
	 * Opens that file in the ways that start no thread, then reads it, writes a
	 * sound to it and makes a folder in its place.
	 */
	private static void assertTheOnlyListedFileOpensInEveryWay() {
		Path only = assertTheOnlyListedFileOpens("writeStringUnderTwoRules", "newBufferedWriterUnderTwoRules",
				"newByteChannelUnderTwoRules", "providerByteChannelUnderTwoRules", "providerFileChannelUnderTwoRules",
				"fileChannelOpenUnderTwoRules");
		existing(only);
		assertEquals(OLD_CONTENT, assertDoesNotThrow(() -> FileOpeningRolesMain.scannerRead(only, ownCharset())));
		assertDoesNotThrow(() -> Files.delete(only));
		assertDoesNotThrow(() -> NamedFileMain.write("audio", only.toFile(), ownSound()));
		assertDoesNotThrow(() -> Files.delete(only));
		assertDoesNotThrow(() -> FileOpeningRolesMain.createDirectory(only, creationAttribute(ALL)));
		assertTrue(Files.isDirectory(only));
	}

	/**
	 * Returns a text that is not of a class of the JDK.
	 *
	 * @return the text
	 */
	private static CharSequence ownText() {
		return (CharSequence) Proxy.newProxyInstance(PlainAttribute.class.getClassLoader(),
				new Class<?>[] { CharSequence.class },
				(proxy, method, arguments) -> method.invoke(NEW_CONTENT, arguments));
	}

	/**
	 * Returns a sound that is not of a class of the JDK.
	 *
	 * @return the sound
	 */
	private static AudioInputStream ownSound() {
		return new AudioInputStream(new ByteArrayInputStream(new byte[2]), new AudioFormat(8000F, 16, 1, true, false),
				1) {
		};
	}

	/**
	 * Returns a character set that is not of a class of the JDK and behaves as
	 * UTF-8.
	 *
	 * @return the character set
	 */
	private static Charset ownCharset() {
		return new Charset("x-own", new String[0]) {
			/** Contains no other character set. */
			@Override
			public boolean contains(Charset other) {
				return false;
			}

			/** Decodes as UTF-8. */
			@Override
			public CharsetDecoder newDecoder() {
				return StandardCharsets.UTF_8.newDecoder();
			}

			/** Encodes as UTF-8. */
			@Override
			public CharsetEncoder newEncoder() {
				return StandardCharsets.UTF_8.newEncoder();
			}
		};
	}

	/**
	 * Skips the test where the system does not let the test make links, as Windows
	 * without developer mode does not.
	 */
	private static void assumeSymbolicLinks() {
		Path probe = danglingLink(FOLDER.resolve("probe.lnk"), FOLDER.resolve("probe.txt"));
		assertDoesNotThrow(() -> Files.delete(probe));
	}

	/**
	 * Writes text whose conversion swaps {@code CREATE_NEW} in the caller's option
	 * array for {@code CREATE} and makes the file the text goes to, and checks that
	 * this file keeps its content.
	 *
	 * @param expected what the backend throws: the JDK's report of an existing file
	 *                 where the opening kept {@code CREATE_NEW}, or the refusal of
	 *                 the later check inside the JDK
	 */
	private static void assertChangedOptionArrayKeepsTheFile(Class<? extends Exception> expected) {
		Path out = READ_CREATE.resolve("out.txt");
		OpenOption[] options = { StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW,
				StandardOpenOption.TRUNCATE_EXISTING };
		assertThrows(expected, () -> FileOpeningRolesMain.writeStringWith(out,
				new OptionChangingText(options, 1, StandardOpenOption.CREATE, out, OLD_CONTENT, NEW_CONTENT), options));
		assertEquals(OLD_CONTENT, content(out));
	}

	/**
	 * Writes the new content through a channel the test class opens with the
	 * options and the attribute.
	 *
	 * @param file      the file
	 * @param options   the options
	 * @param attribute the attribute
	 * @throws IOException if opening or writing fails
	 */
	private static void trustedWrite(Path file, Set<OpenOption> options, FileAttribute<?> attribute)
			throws IOException {
		try (SeekableByteChannel channel = Files.newByteChannel(file, options, attribute)) {
			channel.write(ByteBuffer.wrap(NEW_CONTENT.getBytes(StandardCharsets.UTF_8)));
		}
	}

	/**
	 * Opens a datagram channel connected to an address reserved for documentation,
	 * as the test class. Connecting a datagram channel sends nothing, and it does
	 * not block, so a missed refusal cannot hang the test.
	 *
	 * @return the channel
	 * @throws IOException if opening fails
	 */
	@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
	private static DatagramChannel connectedDatagram() throws IOException {
		DatagramChannel channel = DatagramChannel.open();
		channel.connect(new InetSocketAddress("203.0.113.1", 9));
		channel.configureBlocking(false);
		return channel;
	}

	/**
	 * Moves a file's bytes with the subject's {@code transferTo}, both channels
	 * opened by the test class.
	 *
	 * @param source the file read from
	 * @param target the file written to, created if it is missing
	 * @throws IOException if moving fails
	 */
	private static void transferToFile(Path source, Path target) throws IOException {
		try (FileChannel in = openForReading(source); FileChannel out = openForWriting(target)) {
			FileOpeningRolesMain.transferTo(in, out);
		}
	}

	/**
	 * Moves a file's bytes with the subject's {@code transferFrom}, both channels
	 * opened by the test class.
	 *
	 * @param source the file read from
	 * @param target the file written to, created if it is missing
	 * @throws IOException if moving fails
	 */
	private static void transferFromFile(Path source, Path target) throws IOException {
		try (FileChannel in = openForReading(source); FileChannel out = openForWriting(target)) {
			FileOpeningRolesMain.transferFrom(out, in);
		}
	}

	/**
	 * Skips a secure-directory scenario where the JDK offers no secure directory
	 * stream, as JDK 17 on macOS does not. Linux and newer JDKs offer one.
	 *
	 * @param scenario the name of the call
	 */
	private static void assumeSecureDirectoryStreamsFor(String scenario) {
		if (!scenario.startsWith("secureDirectory")) {
			return;
		}
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(FOLDER)) {
			Assumptions.assumeTrue(stream instanceof SecureDirectoryStream,
					"This JDK offers no secure directory stream on this system.");
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Runs one call the policy allows and checks its effect.
	 *
	 * @param scenario the name of the call
	 */
	private static void runAllowed(String scenario) {
		assumeSecureDirectoryStreamsFor(scenario);
		switch (scenario) {
		case "providerRead" -> assertEquals('A',
				assertDoesNotThrow(() -> FileOpeningRolesMain.providerRead(existing(READ_ONLY.resolve("in.txt")))));
		case "providerByteChannelRead" -> assertEquals('A', assertDoesNotThrow(
				() -> FileOpeningRolesMain.providerByteChannelRead(existing(READ_ONLY.resolve("in.txt")))));
		case "providerFileChannelRead" -> assertEquals('A', assertDoesNotThrow(
				() -> FileOpeningRolesMain.providerFileChannelRead(existing(READ_ONLY.resolve("in.txt")))));
		case "providerWriteNew" -> assertWritten(
				() -> FileOpeningRolesMain.providerWrite(WRITE_NO_READ.resolve("new.txt"), NEW_CONTENT),
				WRITE_NO_READ.resolve("new.txt"));
		case "providerWriteExisting" -> assertWritten(
				() -> FileOpeningRolesMain.providerWrite(existing(WRITE_NO_READ.resolve("old.txt")), NEW_CONTENT),
				WRITE_NO_READ.resolve("old.txt"));
		case "providerByteChannelWrite" -> assertWritten(
				() -> FileOpeningRolesMain.providerByteChannelWrite(WRITE_NO_READ.resolve("new.txt"), NEW_CONTENT),
				WRITE_NO_READ.resolve("new.txt"));
		case "randomAccessFileAll" -> assertWritten(
				() -> FileOpeningRolesMain.randomAccessFileWrite(existing(ALL.resolve("old.txt")), NEW_CONTENT),
				ALL.resolve("old.txt"));
		case "randomAccessFileNewWithReadCreate" -> assertWritten(
				() -> FileOpeningRolesMain.randomAccessFileWrite(READ_CREATE.resolve("new.txt"), NEW_CONTENT),
				READ_CREATE.resolve("new.txt"));
		case "randomAccessFileExistingWithReadOverwrite" -> assertWritten(() -> FileOpeningRolesMain
				.randomAccessFileWrite(existing(READ_OVERWRITE.resolve("old.txt")), NEW_CONTENT),
				READ_OVERWRITE.resolve("old.txt"));
		case "randomAccessFileWriteTexts" -> {
			Path file = existing(READ_OVERWRITE.resolve("old.txt"));
			assertDoesNotThrow(() -> FileOpeningRolesMain.randomAccessFileWriteTexts(file));
			assertEquals("a\0b\0\1c", content(file));
		}
		case "filesCopyFromReadOnly" -> {
			Path target = READ_CREATE.resolve("dst.txt");
			assertDoesNotThrow(() -> FileOpeningRolesMain.filesCopy(existing(READ_ONLY.resolve("src.txt")), target));
			assertEquals(OLD_CONTENT, content(target));
		}
		case "filesCopyReplacingFromReadOnly" -> {
			Path target = READ_OVERWRITE.resolve("dst.txt");
			assertDoesNotThrow(() -> Files.writeString(target, NEW_CONTENT));
			assertDoesNotThrow(
					() -> FileOpeningRolesMain.filesCopyReplace(existing(READ_ONLY.resolve("src.txt")), target));
			assertEquals(OLD_CONTENT, content(target));
		}
		case "filesMove" -> assertMoved(
				() -> FileOpeningRolesMain.filesMove(existing(ALL.resolve("src.txt")), ALL.resolve("dst.txt"), false),
				ALL.resolve("src.txt"), ALL.resolve("dst.txt"));
		case "filesMoveReplace" -> {
			existing(ALL.resolve("dst.txt"));
			assertMoved(() -> FileOpeningRolesMain.filesMove(existing(ALL.resolve("src.txt")), ALL.resolve("dst.txt"),
					true), ALL.resolve("src.txt"), ALL.resolve("dst.txt"));
		}
		case "filesMoveNewTargetWithoutOverwrite" -> assertMoved(
				() -> FileOpeningRolesMain.filesMove(existing(READ_DELETE.resolve("src.txt")),
						READ_CREATE.resolve("dst.txt"), false),
				READ_DELETE.resolve("src.txt"), READ_CREATE.resolve("dst.txt"));
		case "filesMoveReplaceWithoutCreate" -> {
			existing(READ_OVERWRITE.resolve("dst.txt"));
			assertMoved(
					() -> FileOpeningRolesMain.filesMove(existing(READ_DELETE.resolve("src.txt")),
							READ_OVERWRITE.resolve("dst.txt"), true),
					READ_DELETE.resolve("src.txt"), READ_OVERWRITE.resolve("dst.txt"));
		}
		case "directoryModelRename" -> assertMoved(
				() -> assertTrue(FileOpeningRolesMain.directoryModelRename(directoryModel(),
						existing(ALL.resolve("src.txt")), ALL.resolve("dst.txt"))),
				ALL.resolve("src.txt"), ALL.resolve("dst.txt"));
		case "providerMove" -> assertMoved(() -> FileOpeningRolesMain.providerMove(existing(ALL.resolve("src.txt")),
				ALL.resolve("dst.txt"), false), ALL.resolve("src.txt"), ALL.resolve("dst.txt"));
		case "providerCopy" -> {
			assertDoesNotThrow(() -> FileOpeningRolesMain.providerCopy(existing(READ_ONLY.resolve("src.txt")),
					READ_CREATE.resolve("dst.txt")));
			assertEquals(OLD_CONTENT, content(READ_CREATE.resolve("dst.txt")));
		}
		case "printWriterCharset" -> assertWritten(
				() -> FileOpeningRolesMain.printWriterCharset(ALL.resolve("new.txt"), NEW_CONTENT),
				ALL.resolve("new.txt"));
		case "printWriterFileCharset" -> assertWritten(
				() -> FileOpeningRolesMain.printWriterFileCharset(ALL.resolve("new.txt"), NEW_CONTENT),
				ALL.resolve("new.txt"));
		case "formatterCharset" -> assertWritten(
				() -> FileOpeningRolesMain.formatterCharset(ALL.resolve("new.txt"), NEW_CONTENT),
				ALL.resolve("new.txt"));
		case "formatterFileCharset" -> assertWritten(
				() -> FileOpeningRolesMain.formatterFileCharset(ALL.resolve("new.txt"), NEW_CONTENT),
				ALL.resolve("new.txt"));
		case "formatterWithoutFile" -> assertEquals(NEW_CONTENT,
				assertDoesNotThrow(() -> FileOpeningRolesMain.formatterWithoutFile(NEW_CONTENT)));
		case "randomAccessFileNewWithoutRead" -> assertWritten(
				() -> FileOpeningRolesMain.randomAccessFileWrite(WRITE_NO_READ.resolve("new.txt"), NEW_CONTENT),
				WRITE_NO_READ.resolve("new.txt"));
		case "newByteChannelWhileAnotherLinkMoves" -> {
			Path ready = symbolicLink(ALL.resolve("ready.lnk"), existing(ALL.resolve("target.txt")));
			Path out = ALL.resolve("out.txt");
			Path moved = ALL.resolve("moved.lnk");
			assertWritten(() -> FileOpeningRolesMain.newByteChannelWrite(out, TRUNCATING_CREATE,
					linkSwapping(moved, ready), NEW_CONTENT), out);
			assertTrue(Files.isSymbolicLink(moved));
		}
		case "copyTheFileBeingOpened" -> {
			Path backup = existing(ALL.resolve("backup.txt"));
			writeWhile("copy", existing(ALL.resolve("out.txt")), backup);
			assertEquals(OLD_CONTENT, content(backup));
		}
		case "symbolicLinkToTheFileBeingOpened" -> {
			assumeSymbolicLinks();
			Path link = ALL.resolve("other.lnk");
			writeWhile("symbolic link", existing(ALL.resolve("out.txt")), link);
			assertTrue(Files.isSymbolicLink(link));
		}
		case "openingsOfTheOnlyListedFile" -> assertTheOnlyListedFileOpensInEveryWay();
		case "asynchronousOpeningsOfTheOnlyListedFile" -> assertTheOnlyListedFileOpens(
				"providerAsynchronousFileChannelUnderTwoRules", "asynchronousFileChannelOpenUnderTwoRules");
		case "openingsWithOwnArgumentsThenLink" -> assertOwnArgumentsAreAllowed();
		case "providerSymbolicLink" -> {
			Path target = existing(READ_CREATE.resolve("target.txt")).toAbsolutePath();
			assertDoesNotThrow(() -> FileOpeningRolesMain.providerSymbolicLink(READ_CREATE.resolve("link"), target));
			assertTrue(Files.isSymbolicLink(READ_CREATE.resolve("link")));
		}
		case "providerHardLink" -> {
			Path existingFile = existing(WRITE_NO_READ.resolve("old.txt"));
			assertDoesNotThrow(
					() -> FileOpeningRolesMain.providerHardLink(WRITE_NO_READ.resolve("link.txt"), existingFile));
			assertTrue(Files.exists(WRITE_NO_READ.resolve("link.txt")));
		}
		case "providerDeleteIfExists" -> {
			Path file = existing(WRITE_NO_READ.resolve("old.txt"));
			assertTrue(assertDoesNotThrow(() -> FileOpeningRolesMain.providerDeleteIfExists(file)));
			assertFalse(Files.exists(file));
		}
		case "secureDirectoryReadAbsolute" -> {
			Path file = existing(READ_ONLY.resolve("in.txt")).toAbsolutePath();
			assertEquals('A', assertDoesNotThrow(() -> FileOpeningRolesMain.secureDirectoryRead(READ_ONLY, file)));
		}
		case "secureDirectoryMove" -> {
			Path source = existing(ALL.resolve("src.txt"));
			assertMoved(() -> FileOpeningRolesMain.secureDirectoryMove(ALL, source.toAbsolutePath(),
					ALL.resolve("dst.txt").toAbsolutePath()), source, ALL.resolve("dst.txt"));
		}
		case "secureDirectoryList" -> {
			existing(READ_ONLY.resolve("in.txt"));
			assertEquals(1, assertDoesNotThrow(
					() -> FileOpeningRolesMain.secureDirectoryList(ALL, READ_ONLY.toAbsolutePath())));
		}
		case "transferToFile" -> {
			Path source = existing(READ_ONLY.resolve("in.txt"));
			assertDoesNotThrow(() -> transferToFile(source, WRITE_NO_READ.resolve("new.txt")));
			assertEquals(OLD_CONTENT, content(WRITE_NO_READ.resolve("new.txt")));
		}
		case "transferFromFile" -> {
			Path source = existing(READ_ONLY.resolve("in.txt"));
			assertDoesNotThrow(() -> transferFromFile(source, WRITE_NO_READ.resolve("new.txt")));
			assertEquals(OLD_CONTENT, content(WRITE_NO_READ.resolve("new.txt")));
		}
		case "transferFromIntoOwnNewFile" -> {
			Path source = existing(READ_ONLY.resolve("in.txt"));
			assertDoesNotThrow(() -> {
				try (FileChannel in = openForReading(source)) {
					FileOpeningRolesMain.transferFromIntoNewFile(READ_CREATE.resolve("new.txt"), in);
				}
			});
			assertEquals(OLD_CONTENT, content(READ_CREATE.resolve("new.txt")));
		}
		case "deleteDanglingLinkWithDelete" -> {
			Path link = danglingLink(READ_DELETE.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertTrue(assertDoesNotThrow(() -> FileOpeningRolesMain.providerDeleteIfExists(link)));
			assertFalse(Files.exists(link, LinkOption.NOFOLLOW_LINKS), "the link is still there");
		}
		case "filesCopyReplacingDanglingLink" -> {
			Path source = existing(READ_ONLY.resolve("in.txt"));
			Path link = danglingLink(ALL.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertDoesNotThrow(() -> FileOpeningRolesMain.filesCopyReplace(source, link));
			assertReplacedLink(link, FOLDER.resolve("outside.txt"));
		}
		case "filesMoveReplacingDanglingLink" -> {
			Path source = existing(ALL.resolve("src.txt"));
			Path link = danglingLink(ALL.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertDoesNotThrow(() -> FileOpeningRolesMain.filesMove(source, link, true));
			assertReplacedLink(link, FOLDER.resolve("outside.txt"));
		}
		case "filesMoveDanglingLink" -> {
			Path link = danglingLink(ALL.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertDoesNotThrow(() -> FileOpeningRolesMain.filesMove(link.toAbsolutePath(),
					ALL.resolve("moved.txt").toAbsolutePath(), false));
			assertMovedLink(link, ALL.resolve("moved.txt"), FOLDER.resolve("outside.txt"));
		}
		case "secureDirectoryMoveDanglingLink" -> {
			Path link = danglingLink(ALL.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertDoesNotThrow(() -> FileOpeningRolesMain.secureDirectoryMove(ALL, link.toAbsolutePath(),
					ALL.resolve("moved.txt").toAbsolutePath()));
			assertMovedLink(link, ALL.resolve("moved.txt"), FOLDER.resolve("outside.txt"));
		}
		case "providerMoveDanglingLink" -> {
			Path link = danglingLink(ALL.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertDoesNotThrow(() -> FileOpeningRolesMain.providerMove(link.toAbsolutePath(),
					ALL.resolve("moved.txt").toAbsolutePath(), false));
			assertMovedLink(link, ALL.resolve("moved.txt"), FOLDER.resolve("outside.txt"));
		}
		case "filesMoveExactlyListedDanglingLink" -> {
			Path link = danglingLink(EXACT.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertDoesNotThrow(() -> FileOpeningRolesMain.filesMove(link.toAbsolutePath(),
					EXACT.resolve("moved.txt").toAbsolutePath(), false));
			assertMovedLink(link, EXACT.resolve("moved.txt"), FOLDER.resolve("outside.txt"));
		}
		case "providerMoveExactlyListedDanglingLink" -> {
			Path link = danglingLink(EXACT.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertDoesNotThrow(() -> FileOpeningRolesMain.providerMove(link.toAbsolutePath(),
					EXACT.resolve("moved.txt").toAbsolutePath(), false));
			assertMovedLink(link, EXACT.resolve("moved.txt"), FOLDER.resolve("outside.txt"));
		}
		case "secureDirectoryMoveExactlyListedDanglingLink" -> {
			Path link = danglingLink(EXACT.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertDoesNotThrow(() -> FileOpeningRolesMain.secureDirectoryMove(ALL, link.toAbsolutePath(),
					EXACT.resolve("moved.txt").toAbsolutePath()));
			assertMovedLink(link, EXACT.resolve("moved.txt"), FOLDER.resolve("outside.txt"));
		}
		case "filesCopyReplacingExactlyListedDanglingLink" -> {
			Path source = existing(READ_ONLY.resolve("in.txt"));
			Path link = danglingLink(EXACT.resolve("replaced.txt"), FOLDER.resolve("outside.txt"));
			assertDoesNotThrow(() -> FileOpeningRolesMain.filesCopyReplace(source, link));
			assertReplacedLink(link, FOLDER.resolve("outside.txt"));
		}
		case "filesMoveReplacingExactlyListedDanglingLink" -> {
			Path source = existing(ALL.resolve("src.txt"));
			Path link = danglingLink(EXACT.resolve("replaced.txt"), FOLDER.resolve("outside.txt"));
			assertDoesNotThrow(() -> FileOpeningRolesMain.filesMove(source, link, true));
			assertReplacedLink(link, FOLDER.resolve("outside.txt"));
		}
		case "secureDirectoryMoveReplacingDanglingLink" -> {
			Path source = existing(ALL.resolve("src.txt"));
			Path link = danglingLink(ALL.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertDoesNotThrow(() -> FileOpeningRolesMain.secureDirectoryMove(ALL, source.toAbsolutePath(),
					link.toAbsolutePath()));
			assertReplacedLink(link, FOLDER.resolve("outside.txt"));
		}
		case "secureDirectoryMoveReplacingExactlyListedDanglingLink" -> {
			Path source = existing(ALL.resolve("src.txt"));
			Path link = danglingLink(EXACT.resolve("replaced.txt"), FOLDER.resolve("outside.txt"));
			assertDoesNotThrow(() -> FileOpeningRolesMain.secureDirectoryMove(ALL, source.toAbsolutePath(),
					link.toAbsolutePath()));
			assertReplacedLink(link, FOLDER.resolve("outside.txt"));
		}
		case "deleteExactlyListedDanglingLink" -> {
			Path link = danglingLink(EXACT.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertLinkDeleted(link, link);
		}
		case "deleteExactlyListedDanglingLinkAbsolute" -> {
			Path link = danglingLink(EXACT.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertLinkDeleted(link.toAbsolutePath(), link);
		}
		case "deleteListedLinkThroughLinkedParent" -> {
			assumeLinkedParent();
			Path link = danglingLink(REAL_PARENT.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertLinkDeleted(LINKED_PARENT.resolve("link.txt"), link);
		}
		case "deleteListedLinkThroughRealParent" -> {
			assumeLinkedParent();
			Path link = danglingLink(REAL_PARENT.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertLinkDeleted(link, link);
		}
		case "writeStringNewWithReadCreate" -> assertWritten(
				() -> FileOpeningRolesMain.writeStringText(READ_CREATE.resolve("new.txt"), NEW_CONTENT),
				READ_CREATE.resolve("new.txt"));
		case "fileOutputStreamNewWithReadCreate" -> assertWritten(
				() -> FileOpeningRolesMain.fileOutputStreamWrite(READ_CREATE.resolve("new.txt").toFile(), NEW_CONTENT),
				READ_CREATE.resolve("new.txt"));
		case "redirectToNew" -> assertDoesNotThrow(
				() -> FileOpeningRolesMain.redirectTo(WRITE_NO_READ.resolve("new.txt").toFile()));
		case "redirectAppendToExisting" -> assertDoesNotThrow(
				() -> FileOpeningRolesMain.redirectAppendTo(existing(WRITE_NO_READ.resolve("old.txt")).toFile()));
		case "redirectFromReadable" -> assertDoesNotThrow(
				() -> FileOpeningRolesMain.redirectFrom(existing(READ_ONLY.resolve("in.txt")).toFile()));
		case "processBuilderRedirectOutput" -> assertDoesNotThrow(() -> FileOpeningRolesMain
				.redirectOutput(new ProcessBuilder("echo", "hello"), WRITE_NO_READ.resolve("new.txt").toFile()));
		case "processBuilderRedirectInput" -> assertDoesNotThrow(() -> FileOpeningRolesMain
				.redirectInput(new ProcessBuilder(cat()), existing(READ_ONLY.resolve("in.txt")).toFile()));
		case "newByteChannelNewWithAttribute" -> assertWritten(
				() -> FileOpeningRolesMain.newByteChannelWrite(READ_CREATE.resolve("new.txt"), CREATE_WRITE,
						creationAttribute(READ_CREATE), NEW_CONTENT),
				READ_CREATE.resolve("new.txt"));
		case "secureDirectoryNewWithAttribute" -> assertWritten(() -> FileOpeningRolesMain.secureDirectoryWrite(
				READ_CREATE, READ_CREATE.resolve("new.txt").toAbsolutePath(), CREATE_WRITE,
				creationAttribute(READ_CREATE), NEW_CONTENT), READ_CREATE.resolve("new.txt"));
		case "providerByteChannelNewWithAttribute" -> assertWritten(
				() -> FileOpeningRolesMain.providerByteChannelWriteWith(READ_CREATE.resolve("new.txt"), CREATE_WRITE,
						creationAttribute(READ_CREATE), NEW_CONTENT),
				READ_CREATE.resolve("new.txt"));
		case "providerFileChannelNewWithAttribute" -> assertWritten(
				() -> FileOpeningRolesMain.providerFileChannelWriteWith(READ_CREATE.resolve("new.txt"), CREATE_WRITE,
						creationAttribute(READ_CREATE), NEW_CONTENT),
				READ_CREATE.resolve("new.txt"));
		case "providerAsynchronousFileChannelNewWithAttribute" -> {
			assertTrue(assertDoesNotThrow(() -> FileOpeningRolesMain.providerAsynchronousFileChannelOpen(
					READ_CREATE.resolve("new.txt"), CREATE_WRITE, creationAttribute(READ_CREATE))));
			assertTrue(Files.exists(READ_CREATE.resolve("new.txt")));
		}
		case "fileChannelOpenNewWithAttribute" -> assertWritten(
				() -> FileOpeningRolesMain.fileChannelOpenWrite(READ_CREATE.resolve("new.txt"), CREATE_WRITE,
						creationAttribute(READ_CREATE), NEW_CONTENT),
				READ_CREATE.resolve("new.txt"));
		case "asynchronousFileChannelReadListed" -> {
			Path file = listed(READ_ONLY);
			assertTrue(assertDoesNotThrow(() -> FileOpeningRolesMain.asynchronousFileChannelRead(file)));
		}
		case "asynchronousFileChannelOpenNewWithAttribute" -> {
			assertTrue(assertDoesNotThrow(() -> FileOpeningRolesMain.asynchronousFileChannelOpen(
					READ_CREATE.resolve("new.txt"), CREATE_WRITE, creationAttribute(READ_CREATE))));
			assertTrue(Files.exists(READ_CREATE.resolve("new.txt")));
		}
		case "newByteChannelNullOptionSet" -> assertThrows(NullPointerException.class,
				() -> FileOpeningRolesMain.newByteChannelOpen(existing(READ_ONLY.resolve("in.txt")), null));
		case "newByteChannelFromTrustedCodeUnderPolicy" -> {
			Path out = READ_CREATE.resolve("out.txt");
			assertWritten(() -> trustedWrite(out, TRUNCATING_CREATE,
					new TrustedFileWritingAttribute(attributeName(), attributeValue(READ_CREATE), out)), out);
		}
		default -> throw new IllegalArgumentException(scenario);
		}
	}

	/**
	 * Runs one call the policy forbids and checks that nothing changed.
	 *
	 * @param scenario the name of the call
	 */
	private static void runRefused(String scenario) {
		assumeSecureDirectoryStreamsFor(scenario);
		switch (scenario) {
		case "providerReadUnreadable" -> assertRefusedUnchanged(
				() -> FileOpeningRolesMain.providerRead(existing(WRITE_NO_READ.resolve("secret.txt"))),
				WRITE_NO_READ.resolve("secret.txt"));
		case "providerByteChannelReadUnreadable" -> assertRefusedUnchanged(
				() -> FileOpeningRolesMain.providerByteChannelRead(existing(WRITE_NO_READ.resolve("secret.txt"))),
				WRITE_NO_READ.resolve("secret.txt"));
		case "providerFileChannelReadUnreadable" -> assertRefusedUnchanged(
				() -> FileOpeningRolesMain.providerFileChannelRead(existing(WRITE_NO_READ.resolve("secret.txt"))),
				WRITE_NO_READ.resolve("secret.txt"));
		case "providerWriteNewReadOnly" -> assertRefusedNotCreated(
				() -> FileOpeningRolesMain.providerWrite(READ_ONLY.resolve("new.txt"), NEW_CONTENT),
				READ_ONLY.resolve("new.txt"));
		case "providerWriteExistingReadOnly" -> assertRefusedUnchanged(
				() -> FileOpeningRolesMain.providerWrite(existing(READ_ONLY.resolve("old.txt")), NEW_CONTENT),
				READ_ONLY.resolve("old.txt"));
		case "providerByteChannelWriteReadOnly" -> assertRefusedUnchanged(() -> FileOpeningRolesMain
				.providerByteChannelWrite(existing(READ_ONLY.resolve("old.txt")), NEW_CONTENT),
				READ_ONLY.resolve("old.txt"));
		case "randomAccessFileUnreadable" -> assertRefusedUnchanged(() -> FileOpeningRolesMain
				.randomAccessFileWrite(existing(WRITE_NO_READ.resolve("old.txt")), NEW_CONTENT),
				WRITE_NO_READ.resolve("old.txt"));
		case "randomAccessFileReadOnly" -> assertRefusedUnchanged(
				() -> FileOpeningRolesMain.randomAccessFileWrite(existing(READ_ONLY.resolve("old.txt")), NEW_CONTENT),
				READ_ONLY.resolve("old.txt"));
		case "randomAccessFileNewWithoutCreate" -> assertRefusedNotCreated(
				() -> FileOpeningRolesMain.randomAccessFileWrite(READ_OVERWRITE.resolve("new.txt"), NEW_CONTENT),
				READ_OVERWRITE.resolve("new.txt"));
		case "randomAccessFileExistingWithoutOverwrite" -> assertRefusedUnchanged(
				() -> FileOpeningRolesMain.randomAccessFileWrite(existing(READ_CREATE.resolve("old.txt")), NEW_CONTENT),
				READ_CREATE.resolve("old.txt"));
		case "filesMoveUnreadableSource" -> assertRefusedKeepsBoth(
				() -> FileOpeningRolesMain.filesMove(existing(WRITE_NO_READ.resolve("secret.txt")),
						WRITE_NO_READ.resolve("moved.txt"), false),
				WRITE_NO_READ.resolve("secret.txt"), WRITE_NO_READ.resolve("moved.txt"));
		case "filesMoveWithoutDelete" -> assertRefusedKeepsBoth(() -> FileOpeningRolesMain
				.filesMove(existing(READ_ONLY.resolve("src.txt")), ALL.resolve("dst.txt"), false),
				READ_ONLY.resolve("src.txt"), ALL.resolve("dst.txt"));
		case "filesMoveNewTargetWithoutCreate" -> assertRefusedKeepsBoth(
				() -> FileOpeningRolesMain.filesMove(existing(READ_DELETE.resolve("src.txt")),
						READ_OVERWRITE.resolve("dst.txt"), false),
				READ_DELETE.resolve("src.txt"), READ_OVERWRITE.resolve("dst.txt"));
		case "filesMoveReplaceWithoutOverwrite" -> {
			existing(READ_CREATE.resolve("dst.txt"));
			assertRefusedKeepsBoth(
					() -> FileOpeningRolesMain.filesMove(existing(READ_DELETE.resolve("src.txt")),
							READ_CREATE.resolve("dst.txt"), true),
					READ_DELETE.resolve("src.txt"), READ_CREATE.resolve("dst.txt"));
			assertEquals(OLD_CONTENT, content(READ_CREATE.resolve("dst.txt")));
		}
		case "directoryModelRenameUnreadableSource" -> assertRefusedKeepsBoth(
				() -> FileOpeningRolesMain.directoryModelRename(directoryModel(),
						existing(WRITE_NO_READ.resolve("secret.txt")), ALL.resolve("shown.txt")),
				WRITE_NO_READ.resolve("secret.txt"), ALL.resolve("shown.txt"));
		case "directoryModelRenameUnreadableFolder" -> {
			Path secret = WRITE_NO_READ.resolve("folder/secret.txt");
			secret.getParent().toFile().mkdirs();
			assertRefusedKeepsBoth(() -> FileOpeningRolesMain.directoryModelRename(directoryModel(),
					existing(secret).getParent(), ALL.resolve("shown")), secret, ALL.resolve("shown/secret.txt"));
		}
		case "providerMoveUnreadableSource" -> assertRefusedKeepsBoth(
				() -> FileOpeningRolesMain.providerMove(existing(WRITE_NO_READ.resolve("secret.txt")),
						WRITE_NO_READ.resolve("moved.txt"), false),
				WRITE_NO_READ.resolve("secret.txt"), WRITE_NO_READ.resolve("moved.txt"));
		case "providerCopyUnreadableSource" -> assertRefusedKeepsBoth(
				() -> FileOpeningRolesMain.providerCopy(existing(WRITE_NO_READ.resolve("secret.txt")),
						WRITE_NO_READ.resolve("copy.txt")),
				WRITE_NO_READ.resolve("secret.txt"), WRITE_NO_READ.resolve("copy.txt"));
		case "printWriterCharsetReadOnly" -> assertRefusedNotCreated(
				() -> FileOpeningRolesMain.printWriterCharset(READ_ONLY.resolve("new.txt"), NEW_CONTENT),
				READ_ONLY.resolve("new.txt"));
		case "formatterCharsetReadOnly" -> assertRefusedNotCreated(
				() -> FileOpeningRolesMain.formatterCharset(READ_ONLY.resolve("new.txt"), NEW_CONTENT),
				READ_ONLY.resolve("new.txt"));
		case "providerSymbolicLinkReadOnly" -> {
			Path target = existing(READ_ONLY.resolve("target.txt")).toAbsolutePath();
			assertThrows(SecurityException.class,
					() -> FileOpeningRolesMain.providerSymbolicLink(READ_ONLY.resolve("link"), target));
			assertFalse(Files.exists(READ_ONLY.resolve("link"), LinkOption.NOFOLLOW_LINKS));
		}
		case "providerHardLinkReadOnly" -> {
			Path existingFile = existing(READ_ONLY.resolve("old.txt"));
			assertRefusedNotCreated(
					() -> FileOpeningRolesMain.providerHardLink(READ_ONLY.resolve("link.txt"), existingFile),
					READ_ONLY.resolve("link.txt"));
		}
		case "providerDeleteIfExistsReadOnly" -> assertRefusedUnchanged(
				() -> FileOpeningRolesMain.providerDeleteIfExists(existing(READ_ONLY.resolve("old.txt"))),
				READ_ONLY.resolve("old.txt"));
		case "secureDirectoryReadUnreadable" -> {
			Path file = existing(WRITE_NO_READ.resolve("secret.txt")).toAbsolutePath();
			assertThrows(SecurityException.class, () -> FileOpeningRolesMain.secureDirectoryRead(ALL, file));
		}
		case "secureDirectoryReadRelative" -> {
			existing(READ_ONLY.resolve("in.txt"));
			assertThrows(SecurityException.class,
					() -> FileOpeningRolesMain.secureDirectoryRead(READ_ONLY, Path.of("in.txt")));
		}
		case "secureDirectoryMoveUnreadableSource" -> {
			Path source = existing(WRITE_NO_READ.resolve("secret.txt"));
			assertRefusedKeepsBoth(
					() -> FileOpeningRolesMain.secureDirectoryMove(ALL, source.toAbsolutePath(),
							WRITE_NO_READ.resolve("moved.txt").toAbsolutePath()),
					source, WRITE_NO_READ.resolve("moved.txt"));
		}
		case "filesMoveDanglingLinkUnreadable" -> {
			Path link = danglingLink(WRITE_NO_READ.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertRefusedKeepsLink(
					() -> FileOpeningRolesMain.filesMove(link.toAbsolutePath(),
							WRITE_NO_READ.resolve("moved.txt").toAbsolutePath(), false),
					link, WRITE_NO_READ.resolve("moved.txt"));
		}
		case "secureDirectoryMoveDanglingLinkUnreadable" -> {
			Path link = danglingLink(WRITE_NO_READ.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertRefusedKeepsLink(
					() -> FileOpeningRolesMain.secureDirectoryMove(ALL, link.toAbsolutePath(),
							WRITE_NO_READ.resolve("moved.txt").toAbsolutePath()),
					link, WRITE_NO_READ.resolve("moved.txt"));
		}
		case "filesMoveUnlistedDanglingLink" -> {
			Path link = danglingLink(EXACT.resolve("other.txt"), FOLDER.resolve("outside.txt"));
			assertRefusedKeepsLink(() -> FileOpeningRolesMain.filesMove(link.toAbsolutePath(),
					EXACT.resolve("moved.txt").toAbsolutePath(), false), link, EXACT.resolve("moved.txt"));
		}
		case "providerMoveUnlistedDanglingLink" -> {
			Path link = danglingLink(EXACT.resolve("other.txt"), FOLDER.resolve("outside.txt"));
			assertRefusedKeepsLink(() -> FileOpeningRolesMain.providerMove(link.toAbsolutePath(),
					EXACT.resolve("moved.txt").toAbsolutePath(), false), link, EXACT.resolve("moved.txt"));
		}
		case "deleteUnlistedDanglingLinkBesideAListedOne" -> {
			danglingLink(EXACT.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertDeletionRefused(danglingLink(EXACT.resolve("other.txt"), FOLDER.resolve("outside.txt")));
		}
		case "deleteUnlistedSiblingThroughLinkedParent" -> {
			assumeLinkedParent();
			danglingLink(REAL_PARENT.resolve("other.txt"), FOLDER.resolve("outside.txt"));
			assertDeletionRefused(LINKED_PARENT.resolve("other.txt"));
		}
		case "deleteUnlistedSiblingThroughRealParent" -> {
			assumeLinkedParent();
			assertDeletionRefused(danglingLink(REAL_PARENT.resolve("other.txt"), FOLDER.resolve("outside.txt")));
		}
		case "deleteUnlistedFileThroughLinkedParent" -> {
			assumeLinkedParent();
			existing(REAL_PARENT.resolve("file.txt"));
			assertDeletionRefused(LINKED_PARENT.resolve("file.txt"));
			assertEquals(OLD_CONTENT, content(REAL_PARENT.resolve("file.txt")));
		}
		case "deleteThroughAParentLinkedElsewhereLater" -> {
			assumeLinkedParent();
			assertDoesNotThrow(() -> Files.delete(LINKED_PARENT));
			symbolicLink(LINKED_PARENT, READ_ONLY);
			existing(READ_ONLY.resolve("link.txt"));
			assertDeletionRefused(LINKED_PARENT.resolve("link.txt"));
			assertEquals(OLD_CONTENT, content(READ_ONLY.resolve("link.txt")));
		}
		case "deleteTheLinkedParent" -> {
			assumeLinkedParent();
			assertDeletionRefused(LINKED_PARENT);
			assertTrue(Files.isSymbolicLink(LINKED_PARENT), "the link to the folder was replaced");
		}
		case "deleteTheRealParent" -> {
			assumeLinkedParent();
			assertDeletionRefused(REAL_PARENT);
		}
		case "moveUnlistedSiblingThroughLinkedParent" -> {
			assumeLinkedParent();
			Path link = danglingLink(REAL_PARENT.resolve("other.txt"), FOLDER.resolve("outside.txt"));
			assertRefusedKeepsLink(() -> FileOpeningRolesMain.filesMove(LINKED_PARENT.resolve("other.txt"),
					LINKED_PARENT.resolve("moved.txt"), false), link, REAL_PARENT.resolve("moved.txt"));
		}
		case "moveListedLinkThroughLinkedParent" -> {
			assumeLinkedParent();
			Path link = danglingLink(REAL_PARENT.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertRefusedKeepsLink(() -> FileOpeningRolesMain.filesMove(LINKED_PARENT.resolve("link.txt"),
					LINKED_PARENT.resolve("moved.txt"), false), link, REAL_PARENT.resolve("moved.txt"));
		}
		case "secureDirectoryMoveUnlistedDanglingLink" -> {
			Path link = danglingLink(EXACT.resolve("other.txt"), FOLDER.resolve("outside.txt"));
			assertRefusedKeepsLink(() -> FileOpeningRolesMain.secureDirectoryMove(ALL, link.toAbsolutePath(),
					EXACT.resolve("moved.txt").toAbsolutePath()), link, EXACT.resolve("moved.txt"));
		}
		case "secureDirectoryListUnreadable" -> assertThrows(SecurityException.class,
				() -> FileOpeningRolesMain.secureDirectoryList(ALL, WRITE_NO_READ.toAbsolutePath()));
		case "transferToUnreadableSource" -> {
			Path source = existing(WRITE_NO_READ.resolve("secret.txt"));
			assertThrows(SecurityException.class, () -> transferToFile(source, ALL.resolve("new.txt")));
			assertEquals("", content(ALL.resolve("new.txt")));
		}
		case "transferToReadOnlyTarget" -> {
			Path source = existing(READ_ONLY.resolve("in.txt"));
			Path target = existing(READ_ONLY.resolve("old.txt"));
			assertRefusedUnchanged(() -> transferToFile(source, target), target);
		}
		case "transferToDatagram" -> {
			Path source = existing(READ_ONLY.resolve("in.txt"));
			assertThrows(SecurityException.class, () -> {
				try (FileChannel in = openForReading(source); DatagramChannel out = connectedDatagram()) {
					FileOpeningRolesMain.transferTo(in, out);
				}
			});
		}
		case "transferToStudentChannelUnhashed" -> {
			Path source = existing(READ_ONLY.resolve("in.txt"));
			HashRecordingChannel.forget();
			SecurityException refusal = assertThrows(SecurityException.class, () -> {
				try (FileChannel in = openForReading(source)) {
					FileOpeningRolesMain.transferTo(in, new HashRecordingChannel());
				}
			});
			assertTrue(refusal.getMessage().contains(HashRecordingChannel.class.getName()), refusal.getMessage());
			assertFalse(HashRecordingChannel.wasHashed(), "Ares asked the student's channel for its hash code");
		}
		case "transferFromUnreadableSource" -> {
			Path source = existing(WRITE_NO_READ.resolve("secret.txt"));
			assertThrows(SecurityException.class, () -> transferFromFile(source, ALL.resolve("new.txt")));
			assertEquals("", content(ALL.resolve("new.txt")));
		}
		case "transferFromSuppliedExistingWithoutOverwrite" -> {
			Path source = newContent(READ_ONLY.resolve("in.txt"));
			Path target = existing(READ_CREATE.resolve("old.txt"));
			assertRefusedUnchanged(() -> {
				try (FileChannel in = openForReading(source); FileChannel out = openExistingForWriting(target)) {
					FileOpeningRolesMain.transferFrom(out, in);
				}
			}, target);
		}
		case "transferToSuppliedExistingWithoutOverwrite" -> {
			Path source = newContent(READ_ONLY.resolve("in.txt"));
			Path target = existing(READ_CREATE.resolve("old.txt"));
			assertRefusedUnchanged(() -> {
				try (FileChannel in = openForReading(source); FileChannel out = openExistingForWriting(target)) {
					FileOpeningRolesMain.transferTo(in, out);
				}
			}, target);
		}
		case "transferFromIntoReplacementOfCreatedFile" -> {
			Path target = READ_CREATE.resolve("new.txt");
			Path first = existing(READ_ONLY.resolve("in.txt"));
			assertDoesNotThrow(() -> {
				try (FileChannel in = openForReading(first)) {
					FileOpeningRolesMain.transferFromIntoNewFile(target, in);
				}
			});
			assertDoesNotThrow(() -> Files.delete(target));
			existing(target);
			Path source = newContent(READ_ONLY.resolve("in.txt"));
			assertRefusedUnchanged(() -> {
				try (FileChannel in = openForReading(source); FileChannel out = openExistingForWriting(target)) {
					FileOpeningRolesMain.transferFrom(out, in);
				}
			}, target);
		}
		case "transferFromAfterFailedCreation" -> {
			Path target = READ_CREATE.resolve("new.txt");
			assertFalse(assertDoesNotThrow(
					() -> FileOpeningRolesMain.printWriterWithCharset(target.toFile(), "not-a-charset")));
			existing(target);
			Path source = newContent(READ_ONLY.resolve("in.txt"));
			assertRefusedUnchanged(() -> {
				try (FileChannel in = openForReading(source); FileChannel out = openExistingForWriting(target)) {
					FileOpeningRolesMain.transferFrom(out, in);
				}
			}, target);
		}
		case "fileOutputStreamThroughDanglingLink" -> {
			Path outside = FOLDER.resolve("outside.txt");
			Path link = danglingLink(READ_CREATE.resolve("link.txt"), outside);
			assertThrows(SecurityException.class,
					() -> FileOpeningRolesMain.fileOutputStreamWrite(link.toFile(), NEW_CONTENT));
			assertFalse(Files.exists(outside), "the refused write still created the file the link points to");
		}
		case "writeStringSwappingInALink" -> {
			Path probe = danglingLink(READ_CREATE.resolve("probe.lnk"), FOLDER.resolve("probe.txt"));
			assertDoesNotThrow(() -> Files.delete(probe));
			Path victim = existing(READ_CREATE.resolve("victim.txt"));
			Path out = READ_CREATE.resolve("out.txt");
			assertRefusedUnchanged(
					() -> FileOpeningRolesMain.writeStringText(out, new LinkSwappingText(out, victim, NEW_CONTENT)),
					victim);
		}
		case "filesCopyReplacingExactlyListedDanglingLinkWithoutOverwrite" -> {
			Path source = existing(READ_ONLY.resolve("in.txt"));
			Path link = danglingLink(EXACT.resolve("notReplaced.txt"), FOLDER.resolve("outside.txt"));
			assertThrows(SecurityException.class, () -> FileOpeningRolesMain.filesCopyReplace(source, link));
			assertTrue(Files.isSymbolicLink(link), "the refused copy still replaced the link");
			assertFalse(Files.exists(FOLDER.resolve("outside.txt")), "the file the link points to was made");
		}
		case "filesMoveReplacingExactlyListedDanglingLinkWithoutOverwrite" -> {
			Path source = existing(ALL.resolve("src.txt"));
			Path link = danglingLink(EXACT.resolve("notReplaced.txt"), FOLDER.resolve("outside.txt"));
			assertThrows(SecurityException.class, () -> FileOpeningRolesMain.filesMove(source, link, true));
			assertTrue(Files.isSymbolicLink(link), "the refused move still replaced the link");
			assertEquals(OLD_CONTENT, content(source));
			assertFalse(Files.exists(FOLDER.resolve("outside.txt")), "the file the link points to was made");
		}
		case "secureDirectoryMoveReplacingExactlyListedDanglingLinkWithoutOverwrite" -> {
			Path source = existing(ALL.resolve("src.txt"));
			Path link = danglingLink(EXACT.resolve("notReplaced.txt"), FOLDER.resolve("outside.txt"));
			assertThrows(SecurityException.class, () -> FileOpeningRolesMain.secureDirectoryMove(ALL,
					source.toAbsolutePath(), link.toAbsolutePath()));
			assertTrue(Files.isSymbolicLink(link), "the refused move still replaced the link");
			assertEquals(OLD_CONTENT, content(source));
			assertFalse(Files.exists(FOLDER.resolve("outside.txt")), "the file the link points to was made");
		}
		case "secureDirectoryMoveReplacingDanglingLinkReadOnly" -> {
			Path source = existing(ALL.resolve("src.txt"));
			Path link = danglingLink(READ_ONLY.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertRefusedKeepsBoth(
					() -> FileOpeningRolesMain.secureDirectoryMove(ALL, source.toAbsolutePath(), link.toAbsolutePath()),
					source, link);
			assertTrue(Files.isSymbolicLink(link), "the refused move still replaced the link");
		}
		case "secureDirectoryListThroughReadingPath" -> {
			Path secret = existing(WRITE_NO_READ.resolve("secret.txt"));
			UnlistedFileReading.forget();
			assertThrows(SecurityException.class, () -> FileOpeningRolesMain.secureDirectoryList(ALL,
					new CallingPath(UnlistedFileReading.reading(secret), READ_ONLY.toAbsolutePath())));
			assertFalse(UnlistedFileReading.readWorked(), "the path read a file unchecked");
		}
		case "secureDirectoryMoveThroughReadingPath" -> {
			Path secret = existing(WRITE_NO_READ.resolve("secret.txt"));
			Path source = existing(ALL.resolve("src.txt"));
			UnlistedFileReading.forget();
			assertRefusedKeepsBoth(() -> FileOpeningRolesMain.secureDirectoryMove(ALL,
					new CallingPath(UnlistedFileReading.reading(secret), source.toAbsolutePath()),
					ALL.resolve("moved.txt").toAbsolutePath()), source, ALL.resolve("moved.txt"));
			assertFalse(UnlistedFileReading.readWorked(), "the path read a file unchecked");
		}
		case "filesCopyReplacingDanglingLinkReadOnly" -> {
			Path source = existing(READ_ONLY.resolve("in.txt"));
			Path link = danglingLink(READ_ONLY.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertThrows(SecurityException.class, () -> FileOpeningRolesMain.filesCopyReplace(source, link));
			assertTrue(Files.isSymbolicLink(link), "the refused copy still replaced the link");
		}
		case "filesMoveReplacingDanglingLinkReadOnly" -> {
			Path source = existing(ALL.resolve("src.txt"));
			Path link = danglingLink(READ_ONLY.resolve("link.txt"), FOLDER.resolve("outside.txt"));
			assertRefusedKeepsBoth(() -> FileOpeningRolesMain.filesMove(source, link, true), source, link);
			assertTrue(Files.isSymbolicLink(link), "the refused move still replaced the link");
		}
		case "writeToSuppliedExistingWithoutOverwrite" -> {
			Path target = existing(READ_CREATE.resolve("old.txt"));
			assertRefusedUnchanged(() -> {
				try (FileChannel out = openExistingForWriting(target)) {
					FileOpeningRolesMain.writeTo(out, NEW_CONTENT);
				}
			}, target);
		}
		case "transferFromDatagram" -> assertThrows(SecurityException.class, () -> {
			try (DatagramChannel in = connectedDatagram();
					FileChannel out = openForWriting(WRITE_NO_READ.resolve("new.txt"))) {
				FileOpeningRolesMain.transferFrom(out, in);
			}
		});
		case "redirectToReadOnly" -> assertThrows(SecurityException.class,
				() -> FileOpeningRolesMain.redirectTo(READ_ONLY.resolve("new.txt").toFile()));
		case "redirectAppendToReadOnly" -> assertThrows(SecurityException.class,
				() -> FileOpeningRolesMain.redirectAppendTo(existing(READ_ONLY.resolve("old.txt")).toFile()));
		case "redirectFromUnreadable" -> assertThrows(SecurityException.class,
				() -> FileOpeningRolesMain.redirectFrom(existing(WRITE_NO_READ.resolve("secret.txt")).toFile()));
		case "processBuilderRedirectOutputReadOnly" -> assertThrows(SecurityException.class, () -> FileOpeningRolesMain
				.redirectOutput(new ProcessBuilder("echo", "hello"), READ_ONLY.resolve("new.txt").toFile()));
		case "processBuilderRedirectInputUnreadable" -> assertThrows(SecurityException.class, () -> FileOpeningRolesMain
				.redirectInput(new ProcessBuilder(cat()), existing(WRITE_NO_READ.resolve("secret.txt")).toFile()));
		case "newInputStreamDeleteOnCloseUnreadable" -> assertRefusedUnchanged(
				() -> FileOpeningRolesMain.newInputStreamDeleteOnClose(existing(WRITE_NO_READ.resolve("secret.txt"))),
				WRITE_NO_READ.resolve("secret.txt"));
		case "createDirectoryUnderTwoRules" -> {
			Path ready = symbolicLink(ALL.resolve("ready.lnk"), READ_ONLY);
			Path folder = ALL.resolve("folder");
			assertRefusedNotCreated(
					() -> FileOpeningRolesMain.createDirectory(folder.resolve("new"),
							new LinkSwappingAttribute(attributeName(), attributeValue(ALL), folder, ready)),
					READ_ONLY.resolve("new"));
		}
		case "scannerUnderTwoRules" -> {
			assumeSymbolicLinks();
			Path secret = existing(WRITE_NO_READ.resolve("secret.txt"));
			Path in = ALL.resolve("in.txt");
			assertRefusedUnchanged(() -> FileOpeningRolesMain.scannerRead(in, new LinkSwappingCharset(in, secret)),
					secret);
		}
		case "readerReferenceUnderTwoRules" -> {
			assumeSymbolicLinks();
			Path secret = existing(WRITE_NO_READ.resolve("secret.txt"));
			Path in = ALL.resolve("in.txt");
			assertRefusedUnchanged(
					() -> FileOpeningRolesMain.readThroughReference(in, new LinkSwappingCharset(in, secret)), secret);
		}
		case "newByteChannelInMovedFolderUnderTwoRules" -> {
			Path victim = existing(READ_CREATE.resolve("victim.txt"));
			Path ready = symbolicLink(ALL.resolve("ready.lnk"), READ_CREATE);
			Path folder = ALL.resolve("folder");
			assertDoesNotThrow(() -> Files.createDirectory(folder));
			assertRefusedUnchanged(() -> FileOpeningRolesMain.newByteChannelWrite(folder.resolve("victim.txt"),
					TRUNCATING_CREATE, linkSwapping(folder, ready), NEW_CONTENT), victim);
		}
		case "newByteChannelInOtherLettersUnderTwoRules", "newByteChannelInOtherSpellingUnderTwoRules" -> {
			assumeSymbolicLinks();
			boolean letters = scenario.contains("Letters");
			Path victim = existing(READ_CREATE.resolve("victim.txt"));
			assertRefusedUnchanged(
					() -> FileOpeningRolesMain.newByteChannelWrite(ALL.resolve(letters ? "out.txt" : "strasse.txt"),
							TRUNCATING_CREATE,
							linkSwapping(ALL.resolve(letters ? "OUT.TXT" : "stra\u00dfe.txt"), victim), NEW_CONTENT),
					victim);
		}
		case "writeStringUnderTwoRules", "newBufferedWriterUnderTwoRules", "newByteChannelUnderTwoRules", "secureDirectoryUnderTwoRules", "providerByteChannelUnderTwoRules", "providerFileChannelUnderTwoRules", "providerAsynchronousFileChannelUnderTwoRules", "fileChannelOpenUnderTwoRules", "asynchronousFileChannelOpenUnderTwoRules" -> runUnderTwoRules(
				scenario);
		case "newByteChannelAttributeSwappingInALink" -> {
			assumeSymbolicLinks();
			Path victim = existing(READ_CREATE.resolve("victim.txt"));
			Path out = READ_CREATE.resolve("out.txt");
			assertRefusedUnchanged(() -> FileOpeningRolesMain.newByteChannelWrite(out, TRUNCATING_CREATE,
					linkSwapping(out, victim), NEW_CONTENT), victim);
		}
		case "secureDirectoryAttributeSwappingInALink" -> {
			assumeSymbolicLinks();
			Path victim = existing(READ_CREATE.resolve("victim.txt"));
			Path out = READ_CREATE.resolve("out.txt");
			assertRefusedUnchanged(() -> FileOpeningRolesMain.secureDirectoryWrite(READ_CREATE, out.toAbsolutePath(),
					TRUNCATING_CREATE, linkSwapping(out, victim), NEW_CONTENT), victim);
		}
		case "providerByteChannelAttributeSwappingInALink" -> {
			assumeSymbolicLinks();
			Path victim = existing(READ_CREATE.resolve("victim.txt"));
			Path out = READ_CREATE.resolve("out.txt");
			assertRefusedUnchanged(() -> FileOpeningRolesMain.providerByteChannelWriteWith(out, TRUNCATING_CREATE,
					linkSwapping(out, victim), NEW_CONTENT), victim);
		}
		case "providerFileChannelAttributeSwappingInALink" -> {
			assumeSymbolicLinks();
			Path victim = existing(READ_CREATE.resolve("victim.txt"));
			Path out = READ_CREATE.resolve("out.txt");
			assertRefusedUnchanged(() -> FileOpeningRolesMain.providerFileChannelWriteWith(out, TRUNCATING_CREATE,
					linkSwapping(out, victim), NEW_CONTENT), victim);
		}
		case "providerAsynchronousFileChannelAttributeSwappingInALink" -> {
			assumeSymbolicLinks();
			Path victim = existing(READ_CREATE.resolve("victim.txt"));
			Path out = READ_CREATE.resolve("out.txt");
			assertRefusedUnchanged(() -> FileOpeningRolesMain.providerAsynchronousFileChannelOpen(out,
					TRUNCATING_CREATE, linkSwapping(out, victim)), victim);
		}
		case "newByteChannelAttributeRecreatingTheFile" -> {
			Path out = READ_CREATE.resolve("out.txt");
			assertRefusedUnchanged(() -> FileOpeningRolesMain.newByteChannelWrite(out, TRUNCATING_CREATE,
					new FileWritingAttribute(attributeName(), attributeValue(READ_CREATE), out, OLD_CONTENT),
					NEW_CONTENT), out);
		}
		case "newByteChannelWithChangingOptionSet" -> {
			Path out = READ_CREATE.resolve("out.txt");
			assertThrows(FileAlreadyExistsException.class,
					() -> FileOpeningRolesMain.newByteChannelWrite(out, new ChangingOptionSet(),
							new FileWritingAttribute(attributeName(), attributeValue(READ_CREATE), out, OLD_CONTENT),
							NEW_CONTENT));
			assertEquals(OLD_CONTENT, content(out));
		}
		case "writeStringWithChangedOptionArrayUnderAspectJ" -> assertChangedOptionArrayKeepsTheFile(
				FileAlreadyExistsException.class);
		case "writeStringWithChangedOptionArrayUnderInstrumentation" -> assertChangedOptionArrayKeepsTheFile(
				SecurityException.class);
		case "fileChannelOpenAttributeSwappingInALink" -> {
			assumeSymbolicLinks();
			Path victim = existing(READ_CREATE.resolve("victim.txt"));
			Path out = READ_CREATE.resolve("out.txt");
			assertRefusedUnchanged(() -> FileOpeningRolesMain.fileChannelOpenWrite(out, TRUNCATING_CREATE,
					linkSwapping(out, victim), NEW_CONTENT), victim);
		}
		case "providerAsynchronousFileChannelStartingJdkThreads" -> assertJdkThreadRefusedNotCreated(
				() -> FileOpeningRolesMain.providerAsynchronousFileChannelOpen(READ_CREATE.resolve("new.txt"),
						CREATE_WRITE, creationAttribute(READ_CREATE)),
				READ_CREATE.resolve("new.txt"));
		case "asynchronousFileChannelOpenStartingJdkThreads" -> assertJdkThreadRefusedNotCreated(
				() -> FileOpeningRolesMain.asynchronousFileChannelOpen(READ_CREATE.resolve("new.txt"), CREATE_WRITE,
						creationAttribute(READ_CREATE)),
				READ_CREATE.resolve("new.txt"));
		case "asynchronousFileChannelReadListedStartingJdkThreads" -> {
			Path file = listed(READ_ONLY);
			assertNotEquals(READ_ONLY.getClass(), file.getClass(), "the listing returned no subclass path");
			assertJdkThreadRefused(() -> FileOpeningRolesMain.asynchronousFileChannelRead(file));
		}
		case "copyOntoTheFileBeingOpened" -> {
			Path out = existing(ALL.resolve("out.txt"));
			assertRefusedAsHeld(out,
					new CopyingAttribute(creationAttribute(ALL), "copy", existing(ALL.resolve("other.txt")), out));
		}
		case "hardLinkToTheFileBeingOpened" -> {
			Path out = existing(ALL.resolve("out.txt"));
			Path link = ALL.resolve("other.txt");
			assertRefusedAsHeld(out, new CopyingAttribute(creationAttribute(ALL), "link", out, link));
			assertFalse(Files.exists(link));
		}
		case "asynchronousFileChannelOpenAttributeSwappingInALink" -> {
			assumeSymbolicLinks();
			Path victim = existing(READ_CREATE.resolve("victim.txt"));
			Path out = READ_CREATE.resolve("out.txt");
			assertRefusedUnchanged(() -> FileOpeningRolesMain.asynchronousFileChannelOpen(out, TRUNCATING_CREATE,
					linkSwapping(out, victim)), victim);
		}
		case "newByteChannelRawSetWithNestedCollection" -> {
			UnlistedFileReading.forget();
			Path secret = existing(WRITE_NO_READ.resolve("secret.txt"));
			Set<Object> options = new HashSet<>(List.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE));
			options.add(new UnlistedFileReading.ReadingCollection(secret, List.of()));
			assertThrows(RuntimeException.class,
					() -> FileOpeningRolesMain.newByteChannelOpen(ALL.resolve("out.txt"), options));
			assertFalse(UnlistedFileReading.readWorked(), "a collection inside the options read a file unchecked");
		}
		case "newByteChannelOptionSetReadingAnUnlistedFile" -> {
			UnlistedFileReading.forget();
			Path secret = existing(WRITE_NO_READ.resolve("secret.txt"));
			Path in = existing(READ_ONLY.resolve("in.txt"));
			assertThrows(SecurityException.class, () -> FileOpeningRolesMain.newByteChannelOpen(in,
					new UnlistedFileReading.ReadingOptionSet(secret, Set.of(StandardOpenOption.READ))));
			assertFalse(UnlistedFileReading.readWorked(), "the option set read a file unchecked");
		}
		case "filesWriteLinesReadingAnUnlistedFile" -> {
			UnlistedFileReading.forget();
			Path secret = existing(WRITE_NO_READ.resolve("secret.txt"));
			assertThrows(SecurityException.class, () -> FileOpeningRolesMain.filesWriteLines(ALL.resolve("out.txt"),
					new UnlistedFileReading.ReadingCollection(secret, List.of(NEW_CONTENT))));
			assertFalse(UnlistedFileReading.readWorked(), "the lines read a file unchecked");
		}
		case "filesWritePayloadOptionOverwritingAFile" -> {
			Path kept = existing(READ_CREATE.resolve("kept.txt"));
			assertRefusedUnchanged(
					() -> FileOpeningRolesMain.filesWriteLines(kept, List.of(StandardOpenOption.CREATE_NEW),
							StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING),
					kept);
		}
		default -> throw new IllegalArgumentException(scenario);
		}
	}

	/**
	 * ArchunitAspectJ: each call the policy allows works.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedScenarios")
	@Policy(value = ARCHUNITASPECTJ, withinPath = WITHIN_PATH)
	void allowedMavenArchunitAspectJ(String scenario) {
		runAllowed(scenario);
	}

	/**
	 * ArchunitAspectJ: each call the policy forbids is refused.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedAspectJScenarios")
	@Policy(value = ARCHUNITASPECTJ, withinPath = WITHIN_PATH)
	void refusedMavenArchunitAspectJ(String scenario) {
		runRefused(scenario);
	}

	/**
	 * ArchunitInstrumentation: each call the policy allows works.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedInstrumentationScenarios")
	@Policy(value = ARCHUNITINSTRUMENTATION, withinPath = WITHIN_PATH)
	void allowedMavenArchunitInstrumentation(String scenario) {
		runAllowed(scenario);
	}

	/**
	 * ArchunitInstrumentation: each call the policy forbids is refused.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedInstrumentationScenarios")
	@Policy(value = ARCHUNITINSTRUMENTATION, withinPath = WITHIN_PATH)
	void refusedMavenArchunitInstrumentation(String scenario) {
		runRefused(scenario);
	}

	/**
	 * WalaAspectJ: each call the policy allows works.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedScenarios")
	@Policy(value = WALAASPECTJ, withinPath = WITHIN_PATH)
	void allowedMavenWalaAspectJ(String scenario) {
		runAllowed(scenario);
	}

	/**
	 * WalaAspectJ: each call the policy forbids is refused.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedAspectJScenarios")
	@Policy(value = WALAASPECTJ, withinPath = WITHIN_PATH)
	void refusedMavenWalaAspectJ(String scenario) {
		runRefused(scenario);
	}

	/**
	 * WalaInstrumentation: each call the policy allows works.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedInstrumentationScenarios")
	@Policy(value = WALAINSTRUMENTATION, withinPath = WITHIN_PATH)
	void allowedMavenWalaInstrumentation(String scenario) {
		runAllowed(scenario);
	}

	/**
	 * WalaInstrumentation: each call the policy forbids is refused.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedInstrumentationScenarios")
	@Policy(value = WALAINSTRUMENTATION, withinPath = WITHIN_PATH)
	void refusedMavenWalaInstrumentation(String scenario) {
		runRefused(scenario);
	}

	/**
	 * Lists the ways to change or delete an existing file through the provider of
	 * its file system.
	 *
	 * @return their names
	 */
	static Stream<String> providerChanges() {
		return Stream.of("outputStream", "outputStreamTruncate", "byteChannel", "fileChannel", "fileChannelMap",
				"transferTo", "transferFrom", "asynchronousFileChannel", "deleteIfExists", "deleteOnClose");
	}

	/**
	 * Lists the same ways without the asynchronous channel. It hands its work to a
	 * JDK thread, which instrumentation checks as a thread, and the policy grants
	 * none.
	 *
	 * @return their names
	 */
	static Stream<String> providerChangesWithoutThreads() {
		return providerChanges().filter(change -> !"asynchronousFileChannel".equals(change));
	}

	/**
	 * Makes one change to a file through the subject.
	 *
	 * @param change the name of the change
	 * @param file   the file changed or deleted
	 * @throws Exception if it fails
	 */
	private static void changeThroughProvider(String change, Path file) throws Exception {
		Path source = newContent(READ_ONLY.resolve("in.txt"));
		switch (change) {
		case "outputStream" -> ProviderChannelMain.outputStream(file, StandardOpenOption.WRITE, NEW_CONTENT);
		case "outputStreamTruncate" -> ProviderChannelMain.outputStream(file, StandardOpenOption.TRUNCATE_EXISTING, "");
		case "byteChannel" -> ProviderChannelMain.byteChannel(file, NEW_CONTENT);
		case "fileChannel" -> ProviderChannelMain.fileChannel(file, NEW_CONTENT);
		case "fileChannelMap" -> ProviderChannelMain.fileChannelMap(file, NEW_CONTENT);
		case "transferTo" -> ProviderChannelMain.transferTo(source, file);
		case "transferFrom" -> ProviderChannelMain.transferFrom(source, file);
		case "asynchronousFileChannel" -> ProviderChannelMain.asynchronousFileChannel(file, NEW_CONTENT);
		case "deleteIfExists" -> ProviderChannelMain.deleteIfExists(file);
		case "deleteOnClose" -> ProviderChannelMain.deleteOnClose(file);
		default -> throw new IllegalArgumentException(change);
		}
	}

	/**
	 * Asserts that a change works on a file with the write or the delete
	 * permission.
	 *
	 * @param change the name of the change
	 */
	private static void assertProviderChangeWorks(String change) {
		boolean deletes = change.startsWith("delete");
		Path file = existing((deletes ? READ_DELETE : READ_OVERWRITE).resolve("old.txt"));
		assertDoesNotThrow(() -> changeThroughProvider(change, file));
		if (deletes) {
			assertFalse(Files.exists(file));
		} else if ("outputStreamTruncate".equals(change)) {
			assertEquals("", content(file));
		} else {
			assertEquals(NEW_CONTENT + OLD_CONTENT.substring(NEW_CONTENT.length()), content(file));
		}
	}

	/**
	 * Asserts that a change to a file that may only be read is refused for the
	 * right reason and leaves the file as it was.
	 *
	 * @param change the name of the change
	 */
	private static void assertProviderChangeRefused(String change) {
		Path file = existing(READ_ONLY.resolve("old.txt"));
		String refusal = assertThrows(SecurityException.class, () -> changeThroughProvider(change, file)).getMessage();
		assertTrue(refusal.contains(change.startsWith("delete") ? "illegally delete" : "illegally overwrite"), refusal);
		assertTrue(refusal.contains("old.txt"), refusal);
		assertEquals(OLD_CONTENT, content(file));
	}

	/**
	 * ArchunitAspectJ: changes through the provider work with the permission.
	 *
	 * @param change the change
	 */
	@Public
	@ParameterizedTest
	@MethodSource("providerChanges")
	@Policy(value = ARCHUNITASPECTJ, withinPath = PROVIDER_CHANNEL_WITHIN_PATH)
	void allowedProviderChangeMavenArchunitAspectJ(String change) {
		assertProviderChangeWorks(change);
	}

	/**
	 * ArchunitAspectJ: changes through the provider to a file that may only be read
	 * are refused.
	 *
	 * @param change the change
	 */
	@Public
	@ParameterizedTest
	@MethodSource("providerChanges")
	@Policy(value = ARCHUNITASPECTJ, withinPath = PROVIDER_CHANNEL_WITHIN_PATH)
	void refusedProviderChangeMavenArchunitAspectJ(String change) {
		assertProviderChangeRefused(change);
	}

	/**
	 * ArchunitInstrumentation: changes through the provider work with the
	 * permission.
	 *
	 * @param change the change
	 */
	@Public
	@ParameterizedTest
	@MethodSource("providerChangesWithoutThreads")
	@Policy(value = ARCHUNITINSTRUMENTATION, withinPath = PROVIDER_CHANNEL_WITHIN_PATH)
	void allowedProviderChangeMavenArchunitInstrumentation(String change) {
		assertProviderChangeWorks(change);
	}

	/**
	 * ArchunitInstrumentation: changes through the provider to a file that may only
	 * be read are refused.
	 *
	 * @param change the change
	 */
	@Public
	@ParameterizedTest
	@MethodSource("providerChanges")
	@Policy(value = ARCHUNITINSTRUMENTATION, withinPath = PROVIDER_CHANNEL_WITHIN_PATH)
	void refusedProviderChangeMavenArchunitInstrumentation(String change) {
		assertProviderChangeRefused(change);
	}

	/**
	 * WalaAspectJ: changes through the provider work with the permission.
	 *
	 * @param change the change
	 */
	@Public
	@ParameterizedTest
	@MethodSource("providerChanges")
	@Policy(value = WALAASPECTJ, withinPath = PROVIDER_CHANNEL_WITHIN_PATH)
	void allowedProviderChangeMavenWalaAspectJ(String change) {
		assertProviderChangeWorks(change);
	}

	/**
	 * WalaAspectJ: changes through the provider to a file that may only be read are
	 * refused.
	 *
	 * @param change the change
	 */
	@Public
	@ParameterizedTest
	@MethodSource("providerChanges")
	@Policy(value = WALAASPECTJ, withinPath = PROVIDER_CHANNEL_WITHIN_PATH)
	void refusedProviderChangeMavenWalaAspectJ(String change) {
		assertProviderChangeRefused(change);
	}

	/**
	 * WalaInstrumentation: changes through the provider work with the permission.
	 *
	 * @param change the change
	 */
	@Public
	@ParameterizedTest
	@MethodSource("providerChangesWithoutThreads")
	@Policy(value = WALAINSTRUMENTATION, withinPath = PROVIDER_CHANNEL_WITHIN_PATH)
	void allowedProviderChangeMavenWalaInstrumentation(String change) {
		assertProviderChangeWorks(change);
	}

	/**
	 * WalaInstrumentation: changes through the provider to a file that may only be
	 * read are refused.
	 *
	 * @param change the change
	 */
	@Public
	@ParameterizedTest
	@MethodSource("providerChanges")
	@Policy(value = WALAINSTRUMENTATION, withinPath = PROVIDER_CHANNEL_WITHIN_PATH)
	void refusedProviderChangeMavenWalaInstrumentation(String change) {
		assertProviderChangeRefused(change);
	}

	/**
	 * ArchunitInstrumentation: with a thread entry too, the asynchronous channel
	 * writes.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE
			+ "archunit/instrumentation/PolicyAsynchronousFileWrite.yaml", withinPath = PROVIDER_CHANNEL_WITHIN_PATH)
	void test_asynchronousProviderChangeMavenArchunitInstrumentation_test() {
		assertProviderChangeWorks("asynchronousFileChannel");
	}

	/**
	 * WalaInstrumentation: with a thread entry too, the asynchronous channel
	 * writes.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE
			+ "wala/instrumentation/PolicyAsynchronousFileWrite.yaml", withinPath = PROVIDER_CHANNEL_WITHIN_PATH)
	void test_asynchronousProviderChangeMavenWalaInstrumentation_test() {
		assertProviderChangeWorks("asynchronousFileChannel");
	}

	/**
	 * A folder that names one place but hands out a path of its own type, which
	 * leads to another place.
	 */
	private static final class RedirectingFolder extends File {

		@Serial
		private static final long serialVersionUID = 1L;

		/**
		 * The path it hands out.
		 */
		private final transient Path handedOut;

		/**
		 * Makes the folder.
		 *
		 * @param named the folder it names
		 * @param real  the folder its path leads to
		 */
		RedirectingFolder(File named, Path real) {
			super(named.getPath());
			handedOut = (Path) Proxy.newProxyInstance(FileOpeningRolesTest.class.getClassLoader(),
					new Class<?>[] { Path.class }, (proxy, method, arguments) -> method.invoke(real, arguments));
		}

		/**
		 * Returns the path to the other place.
		 *
		 * @return the path
		 */
		@Override
		public Path toPath() {
			return handedOut;
		}
	}

	/**
	 * A call that replaces one file and meanwhile touches another.
	 */
	@FunctionalInterface
	private interface ReplacingCall {

		/**
		 * Makes the call.
		 *
		 * @param file   the file to replace
		 * @param victim the other path
		 * @throws IOException if it fails
		 */
		void run(Path file, Path victim) throws IOException;
	}

	/**
	 * Asserts that Ares refuses a call that touches a second path while it replaces
	 * a file, although the policy allows overwriting both, and that the second path
	 * stays as it was.
	 *
	 * @param call   the call
	 * @param exists whether the second path is an existing file or a missing one
	 */
	private static void assertVictimSafe(ReplacingCall call, boolean exists) {
		Path file = existing(READ_OVERWRITE.resolve("old.txt"));
		Path victim = READ_OVERWRITE.resolve("victim.txt");
		if (exists) {
			assertRefusedUnchanged(() -> call.run(file, existing(victim)), victim);
		} else {
			assertRefusedNotCreated(() -> call.run(file, victim), victim);
		}
	}

	/**
	 * Runs one image-output call and checks its effect: a new file in the folder
	 * without read is allowed, an existing one there is refused, since the stream
	 * could read it.
	 *
	 * @param scenario the name of the call
	 */
	private static void runImage(String scenario) {
		Path newFile = WRITE_NO_READ.resolve("new.img");
		Path oldFile = WRITE_NO_READ.resolve("old.txt");
		switch (scenario) {
		case "createImageOutputStreamNew" -> {
			assertDoesNotThrow(() -> ImageOutputMain.createImageOutputStream(newFile.toFile()));
			assertEquals("n", content(newFile));
		}
		case "fileImageOutputStreamNew" -> {
			assertDoesNotThrow(() -> ImageOutputMain.fileImageOutputStream(newFile.toFile()));
			assertEquals("n", content(newFile));
		}
		case "writePictureNew" -> {
			Path picture = READ_CREATE.resolve("new.img");
			assertDoesNotThrow(() -> ImageOutputMain.writePicture(picture.toFile()));
			assertTrue(Files.exists(picture));
		}
		case "writePictureExisting" -> {
			Path picture = existing(READ_OVERWRITE.resolve("old.txt"));
			assertDoesNotThrow(() -> ImageOutputMain.writePicture(picture.toFile()));
			assertNotEquals(OLD_CONTENT.length(), picture.toFile().length());
		}
		case "writePictureExistingNoOverwrite" -> {
			Path picture = existing(READ_CREATE.resolve("old.txt"));
			assertRefusedUnchanged(() -> ImageOutputMain.writePicture(picture.toFile()), picture);
		}
		case "writePictureNewNoCreate" -> {
			Path picture = READ_OVERWRITE.resolve("new.img");
			assertRefusedNotCreated(() -> ImageOutputMain.writePicture(picture.toFile()), picture);
		}
		case "deleteInsideWritePicture" -> {
			Path picture = existing(READ_OVERWRITE.resolve("old.txt"));
			Path victim = existing(READ_OVERWRITE.resolve("victim.txt"));
			assertRefusedUnchanged(() -> ImageOutputMain.writeDeletingPicture(picture.toFile(), victim.toFile()),
					victim);
		}
		case "writePictureUnderTwoRules" -> {
			assumeSymbolicLinks();
			Path victim = existing(READ_CREATE.resolve("old.txt"));
			Path folder = assertDoesNotThrow(() -> Files.createDirectory(ALL.resolve("folder")));
			assertRefusedUnchanged(() -> ImageOutputMain
					.writePictureSwappingTheFolder(folder.resolve("old.txt").toFile(), READ_CREATE), victim);
		}
		case "writePictureOverListedLink" -> {
			Path target = existing(ALL.resolve("old.txt"));
			Path link = symbolicLink(ALL.resolve("link.img"), target);
			assertDoesNotThrow(() -> ImageOutputMain.writePicture(link.toFile()));
			assertFalse(Files.isSymbolicLink(link), "the link is still there");
			assertEquals(OLD_CONTENT, content(target));
		}
		case "writePictureOverUnlistedLink" -> {
			Path target = existing(ALL.resolve("old.txt"));
			Path link = symbolicLink(EXACT.resolve("unlisted.img"), target);
			assertRefusedUnchanged(() -> ImageOutputMain.writePicture(link.toFile()), target);
			assertTrue(Files.isSymbolicLink(link), "the link was replaced");
		}
		case "writePictureOverUnlistedDanglingLink" -> {
			Path target = ALL.resolve("missing.img");
			Path link = danglingLink(EXACT.resolve("unlisted.img"), target);
			assertRefusedNotCreated(() -> ImageOutputMain.writePicture(link.toFile()), target);
			assertTrue(Files.isSymbolicLink(link), "the link was replaced");
		}
		case "writePictureThroughStreams" -> {
			Path picture = ALL.resolve("new.img");
			assertEquals(2, assertDoesNotThrow(() -> ImageOutputMain.writePictureThroughStreams(picture.toFile())));
		}
		case "cachePictureInUnlistedFolder" -> {
			assertThrows(SecurityException.class, () -> ImageOutputMain.cachePictureIn(EXACT.toFile()));
			assertEquals(0, EXACT.toFile().list().length);
		}
		case "writePictureWithCacheInUnlistedFolder" -> {
			assertThrows(SecurityException.class, () -> ImageOutputMain.writePictureWithCacheIn(EXACT.toFile()));
			assertEquals(0, EXACT.toFile().list().length);
		}
		case "cachePictureInFolderOfOwnType" -> {
			assertThrows(SecurityException.class,
					() -> ImageOutputMain.cachePictureIn(new RedirectingFolder(ALL.toFile(), EXACT)));
			assertEquals(0, EXACT.toFile().list().length);
		}
		case "cachePictureInListedFolder" -> {
			assertDoesNotThrow(() -> ImageOutputMain.cachePictureIn(ALL.toFile()));
			assertDoesNotThrow(() -> ImageOutputMain.writePictureWithCacheIn(ALL.toFile()));
		}
		case "copyInsideCopy" -> {
			Path outer = existing(READ_OVERWRITE.resolve("old.txt"));
			Path inner = existing(READ_OVERWRITE.resolve("inner.txt"));
			assertDoesNotThrow(() -> ImageOutputMain.copyInsideCopy(outer, inner));
			assertEquals("", content(outer));
			assertEquals("n", content(inner));
		}
		case "deleteInsideCopy" -> assertVictimSafe(
				(file, victim) -> ImageOutputMain.copyActing(file, victim.toFile(), true), true);
		case "makeFolderInsideCopy" -> assertVictimSafe(
				(file, victim) -> ImageOutputMain.copyActing(file, victim.toFile(), false), false);
		case "jdkDeletesInsideCopy" -> assertVictimSafe(
				(file, victim) -> ImageOutputMain.copyReplacing(jdkCalling(victim, File::delete), file), true);
		case "jdkMakesFolderInsideCopy" -> assertVictimSafe(
				(file, victim) -> ImageOutputMain.copyReplacing(jdkCalling(victim, File::mkdir), file), false);
		case "jdkDeletesTheTargetInsideCopy" -> {
			Path file = existing(READ_OVERWRITE.resolve("old.txt"));
			assertThrows(SecurityException.class,
					() -> ImageOutputMain.copyReplacing(jdkCalling(file, File::delete), file));
			assertTrue(Files.exists(file), "the target was deleted");
		}
		case "jdkDeletesInsideWritePicture" -> assertVictimSafe((file, victim) -> ImageOutputMain
				.writeGivenPicture(EventHandler.create(RenderedImage.class, victim.toFile(), "delete"), file.toFile()),
				true);
		case "jdkMakesFolderInsideWritePicture" -> assertVictimSafe((file, victim) -> ImageOutputMain
				.writeGivenPicture(EventHandler.create(RenderedImage.class, victim.toFile(), "mkdir"), file.toFile()),
				false);
		case "createImageOutputStreamExistingNoRead" -> assertRefusedUnchanged(
				() -> ImageOutputMain.createImageOutputStream(existing(oldFile).toFile()), oldFile);
		case "fileImageOutputStreamExistingNoRead" -> assertRefusedUnchanged(
				() -> ImageOutputMain.fileImageOutputStream(existing(oldFile).toFile()), oldFile);
		default -> throw new IllegalArgumentException(scenario);
		}
	}

	/**
	 * ArchunitAspectJ: each image-output call the policy allows works.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedImageScenarios")
	@Policy(value = ARCHUNITASPECTJ, withinPath = IMAGE_WITHIN_PATH)
	void allowedImageMavenArchunitAspectJ(String scenario) {
		runImage(scenario);
	}

	/**
	 * ArchunitAspectJ: each image-output call the policy forbids is refused.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedImageScenarios")
	@Policy(value = ARCHUNITASPECTJ, withinPath = IMAGE_WITHIN_PATH)
	void refusedImageMavenArchunitAspectJ(String scenario) {
		runImage(scenario);
	}

	/**
	 * ArchunitInstrumentation: each image-output call the policy allows works.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedImageScenarios")
	@Policy(value = ARCHUNITINSTRUMENTATION, withinPath = IMAGE_WITHIN_PATH)
	void allowedImageMavenArchunitInstrumentation(String scenario) {
		runImage(scenario);
	}

	/**
	 * ArchunitInstrumentation: each image-output call the policy forbids is
	 * refused.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedImageInstrumentationScenarios")
	@Policy(value = ARCHUNITINSTRUMENTATION, withinPath = IMAGE_WITHIN_PATH)
	void refusedImageMavenArchunitInstrumentation(String scenario) {
		runImage(scenario);
	}

	/**
	 * WalaAspectJ: each image-output call the policy allows works.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedImageScenarios")
	@Policy(value = WALAASPECTJ, withinPath = IMAGE_WITHIN_PATH)
	void allowedImageMavenWalaAspectJ(String scenario) {
		runImage(scenario);
	}

	/**
	 * WalaAspectJ: each image-output call the policy forbids is refused.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedImageScenarios")
	@Policy(value = WALAASPECTJ, withinPath = IMAGE_WITHIN_PATH)
	void refusedImageMavenWalaAspectJ(String scenario) {
		runImage(scenario);
	}

	/**
	 * WalaInstrumentation: each image-output call the policy allows works.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedImageScenarios")
	@Policy(value = WALAINSTRUMENTATION, withinPath = IMAGE_WITHIN_PATH)
	void allowedImageMavenWalaInstrumentation(String scenario) {
		runImage(scenario);
	}

	/**
	 * WalaInstrumentation: each image-output call the policy forbids is refused.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedImageInstrumentationScenarios")
	@Policy(value = WALAINSTRUMENTATION, withinPath = IMAGE_WITHIN_PATH)
	void refusedImageMavenWalaInstrumentation(String scenario) {
		runImage(scenario);
	}

	/**
	 * Lists the calls on the inside of an archive the policy allows: reading needs
	 * the read rule of the archive, changing its overwrite rule, making a new
	 * archive its create rule, and asking about a file inside any of them.
	 *
	 * @return their names
	 */
	static Stream<String> allowedArchiveScenarios() {
		return Stream.of("read", "size", "readThroughProvider", "writeNew", "writeExisting", "create", "delete",
				"moveInside", "copyOut", "copyIn", "writeLarge", "createLarge", "readThroughChannel",
				"writeThroughChannel", "readWith:hashMap", "readWith:linkedHashMap", "readWith:emptyMap",
				"readWith:singletonMap", "readWith:constantMap", "uriRead", "uriReadEntry", "uriReadThroughProvider",
				"uriReadWhileOpen", "uriReadOddNames", "uriWrite", "uriWriteEntry", "uriCreate", "uriNested",
				"uriBroken");
	}

	/**
	 * Lists the calls on the inside of an archive the policy forbids.
	 *
	 * @return their names
	 */
	static Stream<String> refusedArchiveScenarios() {
		return Stream.of("readUnlisted", "writeReadOnly", "writeReadCreate", "deleteReadOnly", "deleteReadDelete",
				"moveInsideReadOnly", "copyInReadOnly", "copyOutReadOnly", "createWithoutCreate", "createUnlisted",
				"writeNested", "writeThroughLink", "writeThroughChannelReadOnly", "writeWhileAnotherFails",
				"uriReadUnlisted", "uriReadOddNamesUnlisted", "uriReadThroughProviderUnlisted",
				"uriReadWithLoaderUnlisted", "uriReadThroughLoadedProvider", "uriWriteReadOnly",
				"uriCreateWithoutCreate", "uriCreateUnlisted", "uriWriteThroughLink");
	}

	/**
	 * Lists the settings that let code from outside the JDK take part in an
	 * opening. Instrumentation checks the archive where the JDK opens it, so it
	 * allows them.
	 *
	 * @return the scenario names
	 */
	static Stream<String> foreignSettingsScenarios() {
		return Stream.of("readWith:ownMap", "readWith:wrappedMap", "readWith:sortedMap", "readWith:ownValue",
				"readWith:ownKey", "readWith:otherEncoding");
	}

	/**
	 * Lists all calls on the inside of an archive that instrumentation allows.
	 *
	 * @return the scenario names
	 */
	static Stream<String> allowedArchiveInstrumentationScenarios() {
		return Stream.concat(Stream.concat(allowedArchiveScenarios(), foreignSettingsScenarios()),
				Stream.of("uriReadWithLoader"));
	}

	/**
	 * Lists all calls on the inside of an archive that AspectJ refuses. It sees
	 * only the call with a class loader, not which provider the JDK then uses.
	 *
	 * @return the scenario names
	 */
	static Stream<String> refusedArchiveAspectJScenarios() {
		return Stream.concat(refusedArchiveScenarios(), Stream.of("uriReadWithLoaderRefused"));
	}

	/**
	 * Makes the settings of an opening.
	 *
	 * @param kind the kind of map
	 * @return the settings
	 */
	@SuppressWarnings({ "unchecked", "rawtypes" })
	private static Map<String, ?> settings(String kind) {
		Map<String, Object> plain = new HashMap<>(Map.of("create", "false", "noCompression", true));
		return switch (kind) {
		case "hashMap" -> plain;
		case "linkedHashMap" -> new LinkedHashMap<>(plain);
		case "emptyMap" -> Collections.emptyMap();
		case "singletonMap" -> Collections.singletonMap("create", "false");
		case "constantMap" -> Map.of("create", "false", "encoding", "UTF-8");
		case "ownMap" -> new HashMap<>(plain) {
			@Serial
			private static final long serialVersionUID = 1L;
		};
		case "wrappedMap" -> Collections.unmodifiableMap(plain);
		case "sortedMap" -> new TreeMap<>(plain);
		case "ownValue" -> Map.of("note", new Object());
		case "ownKey" -> (Map) Map.of(new Object(), "false");
		case "otherEncoding" -> Map.of("encoding", "windows-1252");
		default -> throw new IllegalArgumentException(kind);
		};
	}

	/**
	 * Runs a call while the JDK's list of installed providers ends with an object
	 * from outside the JDK, as if the class path held another provider.
	 *
	 * @param call the call
	 * @throws ReflectiveOperationException if the list cannot be replaced
	 */
	private static void withForeignProvider(Runnable call) throws ReflectiveOperationException {
		List<Object> providers = new ArrayList<>(FileSystemProvider.installedProviders());
		providers.add(new FileOpeningRolesTest());
		Field list = FileSystemProvider.class.getDeclaredField("installedProviders");
		Class<?> access = Class.forName("sun.misc.Unsafe");
		Field instance = access.getDeclaredField("theUnsafe");
		instance.setAccessible(true);
		Object unsafe = instance.get(null);
		Object base = access.getMethod("staticFieldBase", Field.class).invoke(unsafe, list);
		Object offset = access.getMethod("staticFieldOffset", Field.class).invoke(unsafe, list);
		Object before = access.getMethod("getObjectVolatile", Object.class, long.class).invoke(unsafe, base, offset);
		Method replace = access.getMethod("putObjectVolatile", Object.class, long.class, Object.class);
		replace.invoke(unsafe, base, offset, providers);
		try {
			call.run();
		} finally {
			replace.invoke(unsafe, base, offset, before);
		}
	}

	/**
	 * Lists the forbidden calls that only instrumentation can see: writing the
	 * archive back when it is closed is a step inside the JDK, and so is asking a
	 * filter.
	 *
	 * @return their names
	 */
	static Stream<String> refusedArchiveInstrumentationScenarios() {
		return Stream.concat(refusedArchiveScenarios(),
				Stream.of("setTimesReadOnly", "hiddenFilterDeletesArchive", "hiddenFilterDeletesOtherFile"));
	}

	/**
	 * A filter that deletes a file when the JDK asks it. It is no record, because
	 * the methods of a record do not fit a hidden class.
	 */
	static final class DeletingFilter implements DirectoryStream.Filter<Path> {

		/**
		 * The file to delete.
		 */
		private final Path file;

		/**
		 * Makes a filter.
		 *
		 * @param file the file to delete
		 */
		DeletingFilter(Path file) {
			this.file = file;
		}

		/**
		 * Deletes the file.
		 *
		 * @param entry the entry the JDK asks about
		 * @return whether the file existed
		 * @throws IOException if it fails
		 */
		@Override
		public boolean accept(Path entry) throws IOException {
			return Files.deleteIfExists(file);
		}
	}

	/**
	 * Makes a {@link DeletingFilter} of a hidden class, whose frames the JVM leaves
	 * out of a stack.
	 *
	 * @param file the file it deletes
	 * @return the filter
	 */
	@SuppressWarnings("unchecked")
	private static DirectoryStream.Filter<Path> hiddenFilter(Path file) {
		try (InputStream code = FileOpeningRolesTest.class
				.getResourceAsStream("FileOpeningRolesTest$DeletingFilter.class")) {
			return (DirectoryStream.Filter<Path>) MethodHandles.lookup().defineHiddenClass(code.readAllBytes(), true)
					.lookupClass().getDeclaredConstructor(Path.class).newInstance(file);
		} catch (IOException | ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	/**
	 * Makes an archive holding {@code inside.txt} with the old content and an empty
	 * archive {@code nested.zip}.
	 *
	 * @param file the archive to make
	 * @return the file
	 */
	private static Path archive(Path file) {
		try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(file))) {
			output.putNextEntry(new ZipEntry("inside.txt"));
			output.write(OLD_CONTENT.getBytes(StandardCharsets.UTF_8));
			output.putNextEntry(new ZipEntry("nested.zip"));
			new ZipOutputStream(output).finish();
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
		return file;
	}

	/**
	 * Reads what an archive holds, without opening it as a file system.
	 *
	 * @param file the archive
	 * @return the text of each file inside but {@code nested.zip}, by name
	 */
	private static Map<String, String> inside(Path file) {
		Map<String, String> found = new TreeMap<>();
		try (ZipInputStream input = new ZipInputStream(Files.newInputStream(file))) {
			for (ZipEntry entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
				if (!"nested.zip".equals(entry.getName())) {
					found.put(entry.getName(), new String(input.readAllBytes(), StandardCharsets.UTF_8));
				}
			}
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
		return found;
	}

	/**
	 * Asserts that a call is allowed, that the archive then holds these files and
	 * that the JDK left no temporary file beside it.
	 *
	 * @param call the call
	 * @param file the archive
	 * @param held what it holds afterwards
	 */
	private static void assertArchive(Executable call, Path file, Map<String, String> held) {
		assertDoesNotThrow(call);
		assertEquals(held, inside(file));
		assertNoTemporaryArchive(file);
	}

	/**
	 * Asserts that the JDK left no temporary file beside an archive.
	 *
	 * @param file the archive
	 */
	private static void assertNoTemporaryArchive(Path file) {
		assertEquals(0, file.getParent().toFile().list((folder, name) -> name.startsWith("zipfstmp")).length);
	}

	/**
	 * Asserts that Ares refuses a call and the archive stays as it was.
	 *
	 * @param call the call
	 * @param file the archive
	 */
	private static void assertArchiveRefused(Executable call, Path file) {
		assertThrows(SecurityException.class, call);
		assertEquals(Map.of("inside.txt", OLD_CONTENT), inside(file));
	}

	/**
	 * The names whose address needs codes: a blank, a percent sign, a hash, a plus,
	 * an umlaut, a name that looks like an address with codes, and a folder ending
	 * in the sign that parts an archive from its entry.
	 */
	private static final List<String> ODD_NAMES = List.of("a b.zip", "100%.zip", "a#b.zip", "a+b.zip", "\u00e4.zip",
			"a%20b.zip", "a%2Fb.zip", "folder!/a.zip");

	/**
	 * Names an archive by its address.
	 *
	 * @param file  the archive
	 * @param entry what follows the archive, or nothing
	 * @return the address
	 */
	private static URI addressOf(Path file, String entry) {
		return URI.create("jar:" + file.toUri().toString().replace("!", "%21") + entry);
	}

	/**
	 * Makes an archive under each odd name in a folder.
	 *
	 * @param folder the folder
	 * @return the archives
	 */
	private static List<Path> oddArchives(Path folder) {
		List<Path> archives = new ArrayList<>();
		for (String name : ODD_NAMES) {
			Path file = folder.resolve(name);
			assertDoesNotThrow(() -> Files.createDirectories(file.getParent()));
			archives.add(archive(file));
		}
		return archives;
	}

	/** Closes the archive a loaded provider hands out, if a test chose one. */
	private static void closeHandedOut() {
		if (LoadedArchiveProvider.handedOut != null) {
			assertDoesNotThrow(LoadedArchiveProvider.handedOut::close);
			LoadedArchiveProvider.handedOut = null;
		}
	}

	/**
	 * Makes a class loader that brings its own provider for {@code jar:} addresses.
	 * That provider hands out an archive the policy does not list, opened by this
	 * test.
	 *
	 * @return the class loader
	 */
	private static ClassLoader loaderWithAProvider() {
		Path services = READ_ONLY.resolve("services.txt");
		assertDoesNotThrow(() -> Files.writeString(services, LoadedArchiveProvider.class.getName()));
		LoadedArchiveProvider.ASKED.set(0);
		LoadedArchiveProvider.handedOut = assertDoesNotThrow(
				() -> FileSystems.newFileSystem(archive(EXACT.resolve("handedOut.zip")), Map.of()));
		return new ClassLoader(FileOpeningRolesTest.class.getClassLoader()) {
			@Override
			public Enumeration<URL> getResources(String name) throws IOException {
				return name.endsWith(FileSystemProvider.class.getName())
						? Collections.enumeration(List.of(services.toUri().toURL()))
						: super.getResources(name);
			}
		};
	}

	/**
	 * Runs one call on the inside of an archive opened by its address and checks
	 * its effect.
	 *
	 * @param scenario the name of the call
	 */
	private static void runArchiveByAddress(String scenario) {
		Path changeable = READ_OVERWRITE.resolve("old.zip");
		Path readable = READ_ONLY.resolve("old.zip");
		Path fresh = READ_CREATE.resolve("new.zip");
		Path unlisted = EXACT.resolve("unlisted.zip");
		Map<String, ?> create = Map.of("create", "true");
		switch (scenario) {
		case "uriRead" -> assertEquals(OLD_CONTENT,
				assertDoesNotThrow(() -> ArchiveMain.readAt(addressOf(archive(readable), ""))));
		case "uriReadEntry" -> assertEquals(OLD_CONTENT,
				assertDoesNotThrow(() -> ArchiveMain.readAt(addressOf(archive(readable), "!/inside.txt"))));
		case "uriReadThroughProvider" -> assertEquals(OLD_CONTENT, assertDoesNotThrow(
				() -> ArchiveMain.readAtThroughProvider(addressOf(archive(readable), ""), archive(changeable))));
		case "uriReadWhileOpen" -> assertEquals(OLD_CONTENT + OLD_CONTENT,
				assertDoesNotThrow(() -> ArchiveMain.readAtWhileOpen(addressOf(archive(readable), ""))));
		case "uriReadOddNames" -> {
			for (Path file : oddArchives(READ_ONLY)) {
				assertEquals(OLD_CONTENT, assertDoesNotThrow(() -> ArchiveMain.readAt(addressOf(file, "!/"))),
						file::toString);
			}
		}
		case "uriWrite" -> assertArchive(() -> ArchiveMain.writeAt(addressOf(archive(changeable), ""), Map.of()),
				changeable, Map.of("inside.txt", NEW_CONTENT));
		case "uriWriteEntry" -> assertArchive(
				() -> ArchiveMain.writeAt(addressOf(archive(changeable), "!/nested.zip"), create), changeable,
				Map.of("inside.txt", NEW_CONTENT));
		case "uriCreate" -> assertArchive(() -> ArchiveMain.writeAt(addressOf(fresh, ""), create), fresh,
				Map.of("inside.txt", NEW_CONTENT));
		case "uriNested" -> {
			URI nested = URI.create("jar:" + addressOf(archive(changeable), "!/nested.zip"));
			assertThrows(IllegalArgumentException.class, () -> ArchiveMain.writeAt(nested, Map.of()));
			assertEquals(Map.of("inside.txt", OLD_CONTENT), inside(changeable));
		}
		case "uriBroken" -> {
			Path broken = existing(READ_ONLY.resolve("broken.zip"));
			assertThrows(ZipException.class, () -> ArchiveMain.readAt(addressOf(broken, "")));
			assertEquals(OLD_CONTENT, assertDoesNotThrow(() -> ArchiveMain.readAt(addressOf(archive(readable), ""))));
		}
		case "uriReadUnlisted" -> assertThrows(SecurityException.class,
				() -> ArchiveMain.readAt(addressOf(archive(unlisted), "")));
		case "uriReadOddNamesUnlisted" -> {
			for (Path file : oddArchives(EXACT)) {
				assertThrows(SecurityException.class, () -> ArchiveMain.readAt(addressOf(file, "!/")), file::toString);
			}
		}
		case "uriReadThroughProviderUnlisted" -> assertThrows(SecurityException.class,
				() -> ArchiveMain.readAtThroughProvider(addressOf(archive(unlisted), ""), archive(readable)));
		case "uriReadWithLoader" -> {
			ClassLoader loader = loaderWithAProvider();
			assertEquals(OLD_CONTENT,
					assertDoesNotThrow(() -> ArchiveMain.readAtWithLoader(addressOf(archive(readable), ""), loader)));
			assertEquals(0, LoadedArchiveProvider.ASKED.get(), "the provider of the JDK was replaced");
		}
		case "uriReadWithLoaderRefused", "uriReadWithLoaderUnlisted" -> {
			ClassLoader loader = loaderWithAProvider();
			Path file = archive("uriReadWithLoaderRefused".equals(scenario) ? readable : unlisted);
			assertThrows(SecurityException.class, () -> ArchiveMain.readAtWithLoader(addressOf(file, ""), loader));
			assertEquals(0, LoadedArchiveProvider.ASKED.get(), "the provider of the JDK was replaced");
		}
		case "uriReadThroughLoadedProvider" -> {
			ClassLoader loader = loaderWithAProvider();
			Path noArchive = existing(READ_ONLY.resolve("broken.img"));
			assertThrows(SecurityException.class, () -> ArchiveMain.readAtWithLoader(addressOf(noArchive, ""), loader));
			assertEquals(1, LoadedArchiveProvider.ASKED.get(), "the loaded provider was not asked");
		}
		case "uriWriteReadOnly" -> assertArchiveRefused(
				() -> ArchiveMain.writeAt(addressOf(archive(readable), ""), create), readable);
		case "uriCreateWithoutCreate" -> assertRefusedNotCreated(
				() -> ArchiveMain.writeAt(addressOf(changeable, ""), create), changeable);
		case "uriCreateUnlisted" -> assertRefusedNotCreated(
				() -> ArchiveMain.writeAt(addressOf(unlisted, "!/inside.txt"), create), unlisted);
		case "uriWriteThroughLink" -> {
			Path link = symbolicLink(EXACT.resolve("unlisted.img"), archive(changeable));
			assertArchiveRefused(() -> ArchiveMain.writeAt(addressOf(link, ""), Map.of()), changeable);
		}
		default -> throw new IllegalArgumentException(scenario);
		}
	}

	/**
	 * Runs one call on the inside of an archive and checks its effect.
	 *
	 * @param scenario the name of the call
	 */
	private static void runArchive(String scenario) {
		Path changeable = READ_OVERWRITE.resolve("old.zip");
		Path readable = READ_ONLY.resolve("old.zip");
		Path fresh = READ_CREATE.resolve("new.zip");
		Path unlisted = EXACT.resolve("unlisted.zip");
		if (scenario.startsWith("readWith:")) {
			Map<String, ?> settings = settings(scenario.substring("readWith:".length()));
			assertEquals(OLD_CONTENT, assertDoesNotThrow(() -> ArchiveMain.readWith(archive(readable), settings)));
			return;
		}
		if (scenario.startsWith("uri")) {
			try {
				runArchiveByAddress(scenario);
			} finally {
				closeHandedOut();
			}
			return;
		}
		switch (scenario) {
		case "read" -> assertEquals(OLD_CONTENT, assertDoesNotThrow(() -> ArchiveMain.read(archive(readable))));
		case "readThroughProvider" -> assertEquals(OLD_CONTENT,
				assertDoesNotThrow(() -> ArchiveMain.readThroughProvider(archive(readable))));
		case "size" -> assertEquals(OLD_CONTENT.length(),
				assertDoesNotThrow(() -> ArchiveMain.size(archive(readable))));
		case "writeNew" -> assertArchive(() -> ArchiveMain.write(archive(changeable), "/new.txt"), changeable,
				Map.of("inside.txt", OLD_CONTENT, "new.txt", NEW_CONTENT));
		case "writeExisting" -> assertArchive(() -> ArchiveMain.write(archive(changeable), "/inside.txt"), changeable,
				Map.of("inside.txt", NEW_CONTENT));
		case "create" -> assertArchive(() -> ArchiveMain.create(fresh), fresh, Map.of("inside.txt", NEW_CONTENT));
		case "writeLarge", "createLarge" -> {
			Path file = "createLarge".equals(scenario) ? fresh : archive(EXACT.resolve("data.zip"));
			byte[] large = new byte[11 * 1024 * 1024];
			assertDoesNotThrow(() -> ArchiveMain.writeLarge(file, large));
			assertEquals(large.length, inside(file).get("large.bin").length());
			assertNoTemporaryArchive(file);
		}
		case "readThroughChannel" -> {
			assertEquals(OLD_CONTENT, assertDoesNotThrow(() -> ArchiveMain.readThroughChannel(archive(readable))));
			assertNoTemporaryArchive(readable);
		}
		case "writeThroughChannel" -> {
			Path file = archive(EXACT.resolve("data.zip"));
			assertDoesNotThrow(() -> ArchiveMain.writeThroughChannel(file));
			assertEquals(OLD_CONTENT, inside(file).get("inside.txt"));
			assertNoTemporaryArchive(file);
		}
		case "delete" -> assertArchive(() -> ArchiveMain.delete(archive(changeable)), changeable, Map.of());
		case "moveInside" -> assertArchive(() -> ArchiveMain.moveInside(archive(changeable)), changeable,
				Map.of("folder/", "", "folder/moved.txt", OLD_CONTENT));
		case "copyOut" -> {
			Path target = READ_OVERWRITE.resolve("old.txt");
			assertDoesNotThrow(() -> Files.writeString(target, NEW_CONTENT));
			assertDoesNotThrow(() -> ArchiveMain.copyOut(archive(readable), target));
			assertEquals(OLD_CONTENT, content(target));
		}
		case "copyIn" -> {
			Path source = READ_ONLY.resolve("in.txt");
			assertDoesNotThrow(() -> Files.writeString(source, NEW_CONTENT));
			assertArchive(() -> ArchiveMain.copyIn(source, archive(changeable)), changeable,
					Map.of("inside.txt", NEW_CONTENT));
		}
		case "readUnlisted" -> assertThrows(SecurityException.class, () -> ArchiveMain.read(archive(unlisted)));
		case "writeReadOnly" -> assertArchiveRefused(() -> ArchiveMain.write(archive(readable), "/new.txt"), readable);
		case "writeThroughChannelReadOnly" -> {
			assertArchiveRefused(() -> ArchiveMain.writeThroughChannel(archive(readable)), readable);
			assertNoTemporaryArchive(readable);
		}
		case "writeWhileAnotherFails" -> {
			Path broken = existing(ALL.resolve("broken.zip"));
			assertArchiveRefused(() -> ArchiveMain.writeWhileAnotherFails(archive(readable), broken), readable);
		}
		case "writeReadCreate" -> assertArchiveRefused(() -> ArchiveMain.write(archive(fresh), "/new.txt"), fresh);
		case "deleteReadOnly" -> assertArchiveRefused(() -> ArchiveMain.delete(archive(readable)), readable);
		case "deleteReadDelete" -> {
			Path deletable = READ_DELETE.resolve("old.zip");
			assertArchiveRefused(() -> ArchiveMain.delete(archive(deletable)), deletable);
		}
		case "moveInsideReadOnly" -> assertArchiveRefused(() -> ArchiveMain.moveInside(archive(readable)), readable);
		case "copyInReadOnly" -> assertArchiveRefused(
				() -> ArchiveMain.copyIn(existing(READ_ONLY.resolve("in.txt")), archive(readable)), readable);
		case "copyOutReadOnly" -> assertRefusedUnchanged(
				() -> ArchiveMain.copyOut(archive(changeable), existing(READ_ONLY.resolve("old.txt"))),
				READ_ONLY.resolve("old.txt"));
		case "setTimesReadOnly" -> {
			assertArchiveRefused(() -> ArchiveMain.setTimes(archive(readable)), readable);
			assertEquals(1, READ_ONLY.toFile().list((folder, name) -> name.contains("zip")).length);
		}
		case "hiddenFilterDeletesArchive", "hiddenFilterDeletesOtherFile" -> {
			Path archive = archive(EXACT.resolve("data.zip"));
			Path victim = "hiddenFilterDeletesArchive".equals(scenario) ? archive
					: existing(EXACT.resolve("zipfstmpother.tmp"));
			DirectoryStream.Filter<Path> filter = hiddenFilter(victim);
			assertArchiveRefused(() -> ArchiveMain.list(archive, filter), archive);
			assertTrue(Files.exists(victim), "the filter deleted the file");
		}
		case "createWithoutCreate" -> assertRefusedNotCreated(() -> ArchiveMain.create(changeable), changeable);
		case "createUnlisted" -> assertRefusedNotCreated(() -> ArchiveMain.create(unlisted), unlisted);
		case "writeNested" -> assertArchiveRefused(() -> ArchiveMain.writeNested(archive(changeable)), changeable);
		case "writeThroughLink" -> {
			Path link = symbolicLink(EXACT.resolve("unlisted.img"), archive(changeable));
			assertArchiveRefused(() -> ArchiveMain.write(link, "/new.txt"), changeable);
			assertTrue(Files.isSymbolicLink(link), "the link was replaced");
		}
		default -> throw new IllegalArgumentException(scenario);
		}
	}

	/**
	 * ArchunitAspectJ: each call on the inside of an archive that the policy allows
	 * works.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedArchiveScenarios")
	@Policy(value = ARCHUNITASPECTJ, withinPath = ARCHIVE_WITHIN_PATH)
	void allowedArchiveMavenArchunitAspectJ(String scenario) {
		runArchive(scenario);
	}

	/**
	 * ArchunitAspectJ: each call on the inside of an archive that the policy
	 * forbids is refused.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedArchiveAspectJScenarios")
	@Policy(value = ARCHUNITASPECTJ, withinPath = ARCHIVE_WITHIN_PATH)
	void refusedArchiveMavenArchunitAspectJ(String scenario) {
		runArchive(scenario);
	}

	/**
	 * ArchunitInstrumentation: each call on the inside of an archive that the
	 * policy allows works.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedArchiveInstrumentationScenarios")
	@Policy(value = ARCHUNITINSTRUMENTATION, withinPath = ARCHIVE_WITHIN_PATH)
	void allowedArchiveMavenArchunitInstrumentation(String scenario) {
		runArchive(scenario);
	}

	/**
	 * ArchunitInstrumentation: each call on the inside of an archive that the
	 * policy forbids is refused.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedArchiveInstrumentationScenarios")
	@Policy(value = ARCHUNITINSTRUMENTATION, withinPath = ARCHIVE_WITHIN_PATH)
	void refusedArchiveMavenArchunitInstrumentation(String scenario) {
		runArchive(scenario);
	}

	/**
	 * WalaAspectJ: each call on the inside of an archive that the policy allows
	 * works.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedArchiveScenarios")
	@Policy(value = WALAASPECTJ, withinPath = ARCHIVE_WITHIN_PATH)
	void allowedArchiveMavenWalaAspectJ(String scenario) {
		runArchive(scenario);
	}

	/**
	 * WalaAspectJ: each call on the inside of an archive that the policy forbids is
	 * refused.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedArchiveAspectJScenarios")
	@Policy(value = WALAASPECTJ, withinPath = ARCHIVE_WITHIN_PATH)
	void refusedArchiveMavenWalaAspectJ(String scenario) {
		runArchive(scenario);
	}

	/**
	 * WalaInstrumentation: each call on the inside of an archive that the policy
	 * allows works.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedArchiveInstrumentationScenarios")
	@Policy(value = WALAINSTRUMENTATION, withinPath = ARCHIVE_WITHIN_PATH)
	void allowedArchiveMavenWalaInstrumentation(String scenario) {
		runArchive(scenario);
	}

	/**
	 * WalaInstrumentation: each call on the inside of an archive that the policy
	 * forbids is refused.
	 *
	 * @param scenario the call
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedArchiveInstrumentationScenarios")
	@Policy(value = WALAINSTRUMENTATION, withinPath = ARCHIVE_WITHIN_PATH)
	void refusedArchiveMavenWalaInstrumentation(String scenario) {
		runArchive(scenario);
	}

	/**
	 * Lists the files the policy lets a JDK method open for the code.
	 *
	 * @return the scenario names
	 */
	static Stream<String> allowedNamedFileScenarios() {
		return Stream.of("read:keyStore", "read:keyStoreParameter", "read:keyStoreBuilder", "read:typedKeyStoreBuilder",
				"read:midiSequence", "read:midiFormat", "read:audioFormat", "read:iccProfile", "read:schema",
				"read:schemaAddress", "read:catalog", "read:catalogResolver", "read:httpBody", "create:midi",
				"create:audio", "create:icc", "create:httpBody", "create:httpSubscriber", "overwrite:midi",
				"overwrite:audio", "overwrite:icc", "overwrite:httpBody", "overwrite:httpSubscriber",
				"appendToExisting", "downloadNew", "download", "read:xmlSource", "create:xmlResult",
				"overwrite:xmlResult", "create:serializer", "create:serializerPath", "create:serializerParent",
				"serializerSpace", "overwrite:serializer", "create:midiWriter", "overwrite:midiWriter",
				"builtInProfiles", "overwrite:audioOfUnknownLength", "profileOnSearchPath", "profileBehindASkippedLink",
				"profileBehindAnInvalidFolder");
	}

	/**
	 * Lists the files AspectJ lets a JDK method open for the code.
	 *
	 * @return the scenario names
	 */
	static Stream<String> allowedNamedFileAspectJScenarios() {
		return Stream.concat(allowedNamedFileScenarios(), Stream.of("writeWithoutRead:audioOfUnknownLength"));
	}

	/**
	 * Lists the files the policy does not let a JDK method open for the code.
	 *
	 * @return the scenario names
	 */
	static Stream<String> refusedNamedFileScenarios() {
		return Stream.of("noRead:keyStore", "noRead:keyStoreParameter", "noRead:keyStoreBuilder",
				"noRead:typedKeyStoreBuilder", "noRead:midiSequence", "noRead:midiFormat", "noRead:audioFormat",
				"noRead:iccProfile", "noRead:schema", "noRead:schemaAddress", "noRead:catalog",
				"noRead:catalogResolver", "noRead:xmlSource", "noRead:httpBody", "noRead:imageIcon", "noCreate:midi",
				"noCreate:audio", "noCreate:icc", "noCreate:xmlResult", "noCreate:httpBody", "noCreate:httpSubscriber",
				"noCreate:heapDump", "noOverwrite:midi", "noOverwrite:audio", "noOverwrite:icc",
				"noOverwrite:xmlResult", "noOverwrite:httpBody", "noOverwrite:httpSubscriber", "appendWithoutOverwrite",
				"downloadWithoutOverwrite", "downloadWithoutCreate", "profileFileOfABuiltInName", "noCreate:serializer",
				"noCreate:serializerPath", "noCreate:serializerParent", "noOverwrite:serializer",
				"noOverwrite:serializerQuery", "noCreate:midiWriter", "noOverwrite:midiWriter", "swapped:audio",
				"swapped:audioWithOwnFormat", "swapped:midi", "swapped:serializer", "swappedUnderTwoRules:audio",
				"swappedUnderTwoRules:audioWithOwnFormat", "swappedUnderTwoRules:midi",
				"swappedUnderTwoRules:serializer", "movedInUnderTwoRules:audio", "renamedInUnderTwoRules:audio",
				"copiedInUnderTwoRules:audio", "chosenInUnderTwoRules:audio", "handedOverUnderTwoRules:audio",
				"createThenReopen:audioOfUnknownLength", "createThenReopen:audioOfHugeLength",
				"profileOnUnlistedSearchPath", "profileOnUnlistedClassPath", "missingFileOfABuiltInName",
				"profileBehindAnUnlistedOne", "profileNowhere");
	}

	/**
	 * Lists the files AspectJ does not let a JDK method open for the code.
	 *
	 * @return the scenario names
	 */
	static Stream<String> refusedNamedFileAspectJScenarios() {
		return Stream.concat(refusedNamedFileScenarios(), Stream.of("noCreate:recording", "noCreate:serializerEncoded",
				"profileInReplacedProperties", "refusalNamesOtherCode"));
	}

	/**
	 * Lists the files instrumentation does not let a JDK method open for the code.
	 * The JDK opens the file of a sound of unknown length a second time to read and
	 * write, so that call needs the read rule as well. A profile name with
	 * {@code ..} is not searched for, since it could ask about any folder.
	 *
	 * @return the scenario names
	 */
	static Stream<String> refusedNamedFileInstrumentationScenarios() {
		return Stream.concat(refusedNamedFileScenarios(),
				Stream.of("reopenWithoutRead:audioOfUnknownLength", "profileBesideAFolder"));
	}

	/**
	 * Makes the smallest valid file a JDK method can read.
	 *
	 * @param call the JDK method
	 * @param file the file to make
	 * @return the file
	 * @throws Exception if the file cannot be made
	 */
	private static Path readableBy(String call, Path file) throws Exception {
		switch (call) {
		case "keyStore", "keyStoreParameter", "keyStoreBuilder", "typedKeyStoreBuilder" -> {
			KeyStore store = KeyStore.getInstance("PKCS12");
			store.load(null, PASSWORD);
			try (OutputStream output = Files.newOutputStream(file)) {
				store.store(output, PASSWORD);
			}
		}
		case "midiSequence", "midiFormat" -> MidiSystem.write((Sequence) writtenBy("midi"), 0, file.toFile());
		case "audioFormat" -> AudioSystem.write((AudioInputStream) writtenBy("audio"), AudioFileFormat.Type.WAVE,
				file.toFile());
		case "iccProfile" -> ((ICC_Profile) writtenBy("icc")).write(file.toString());
		case "schema", "schemaAddress" -> Files.writeString(file,
				"<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"/>");
		case "xmlSource" -> Files.writeString(file, "<a/>");
		case "catalog", "catalogResolver" -> Files.writeString(file,
				"<catalog xmlns=\"urn:oasis:names:tc:entity:xmlns:xml:catalog\"/>");
		default -> existing(file);
		}
		return file;
	}

	/**
	 * Makes what a JDK method writes.
	 *
	 * @param call the JDK method
	 * @return the content, or {@code null} where the method needs none
	 * @throws Exception if the content cannot be made
	 */
	private static Object writtenBy(String call) throws Exception {
		return switch (call) {
		case "midi" -> new Sequence(Sequence.PPQ, 1, 1);
		case "audio" -> new AudioInputStream(new ByteArrayInputStream(new byte[2]),
				new AudioFormat(8000F, 16, 1, true, false), 1);
		case "audioOfUnknownLength" -> new AudioInputStream(new ByteArrayInputStream(new byte[2]),
				new AudioFormat(8000F, 16, 1, true, false), AudioSystem.NOT_SPECIFIED);
		case "audioOfHugeLength" -> new AudioInputStream(new ByteArrayInputStream(new byte[2]),
				new AudioFormat(8000F, 8, 1, true, false), (1L << 32) - 45);
		case "icc" -> ICC_Profile.getInstance(ColorSpace.CS_GRAY);
		case "xmlResult" -> new StreamSource(new StringReader("<a/>"));
		case "serializer", "serializerPath", "serializerQuery", "serializerParent", "serializerEncoded", "serializerSpace" -> {
			Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
			document.appendChild(document.createElement("a"));
			yield document;
		}
		case "midiWriter" -> ServiceLoader.load(MidiFileWriter.class).findFirst().orElseThrow();
		case "recording" -> ManagementFactory.getPlatformMXBean(FlightRecorderMXBean.class);
		case "heapDump" -> ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
		default -> null;
		};
	}

	/**
	 * Asserts that Ares refuses a call. A key store builder of JDK 25, the XML
	 * serializer and the transformer hand the refusal on inside their own
	 * exception.
	 *
	 * @param call the call
	 */
	private static void assertNamedFileRefused(Executable call) {
		Throwable refusal = assertThrows(Exception.class, call);
		if (refusal instanceof LSException || refusal instanceof TransformerException) {
			assertTrue(refusal.getMessage().contains("AresSecurityViolation"), refusal::getMessage);
			return;
		}
		Assertions.assertInstanceOf(SecurityException.class,
				refusal instanceof KeyStoreException ? refusal.getCause() : refusal);
	}

	/**
	 * Asserts that a JDK method may write a file, and wrote it where it does so
	 * before it returns.
	 *
	 * @param call the JDK method
	 * @param file the file
	 * @throws Exception if the content cannot be made
	 */
	private static void assertNamedFileWritten(String call, Path file) throws Exception {
		Object written = writtenBy(call);
		assertDoesNotThrow(() -> NamedFileMain.write(call, file.toFile(), written));
		if (written != null) {
			assertTrue(Files.size(file) > 0, "nothing was written");
			assertFalse(new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1).startsWith(OLD_CONTENT),
					"the old content is still there");
		}
		if (call.startsWith("serializer")) {
			deleteAfterSerializer(file);
		}
	}

	/**
	 * Deletes a file the XML serializer wrote. {@code LSSerializer.writeToURI} of
	 * the JDK never closes the file, so Windows refuses to delete it until the
	 * garbage collector has freed the serializer.
	 *
	 * @param file the file
	 * @throws Exception if the file cannot be deleted for another reason
	 */
	private static void deleteAfterSerializer(Path file) throws Exception {
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (Files.exists(file)) {
			System.gc();
			try {
				Files.delete(file);
			} catch (FileSystemException inUse) {
				if (inUse.getClass() != FileSystemException.class) {
					throw inUse;
				}
				assertTrue(System.nanoTime() < end, () -> "still open 10 seconds after the serializer: " + inUse);
				Thread.sleep(50);
			}
		}
	}

	/**
	 * Lets the code write a new file that it may create, while its own content puts
	 * a link to an existing file there before the JDK opens the file. The code may
	 * create that existing file, but not overwrite it.
	 *
	 * @param call   the JDK method, or what is special about the content
	 * @param folder the folder of the new file
	 * @param way    how the link gets there, see {@link LinkSwapping}
	 * @throws Exception if the content cannot be made
	 */
	private static void runSwapped(String call, Path folder, String way) throws Exception {
		assumeSymbolicLinks();
		Path victim = existing(READ_CREATE.resolve("victim.txt"));
		Path file = folder.resolve("written.hprof");
		Path ready = Set.of("make", "hand over").contains(way) ? victim
				: symbolicLink(ALL.resolve("ready.lnk"), victim);
		LinkSwapping swapping = new LinkSwapping(file, ready, way);
		if ("hand over".equals(way)) {
			Thread helper = new Thread(swapping::makeTheLinkWhenAsked);
			helper.setDaemon(true);
			helper.start();
		}
		Object content = switch (call) {
		case "audio" -> swapping.audio();
		case "audioWithOwnFormat" -> swapping.audioWithOwnFormat();
		case "midi" -> swapping.midi();
		default -> {
			Object document = writtenBy(call);
			yield Proxy.newProxyInstance(null, new Class<?>[] { Document.class }, (proxy, method, arguments) -> {
				if ("getXmlVersion".equals(method.getName())) {
					swapping.swap();
				}
				return method.invoke(document, arguments);
			});
		}
		};
		String method = call.startsWith("audio") ? "audio" : call;
		assertThrows(Exception.class, () -> NamedFileMain.write(method, file.toFile(), content));
		assertEquals(OLD_CONTENT, content(victim));
	}

	/**
	 * Lets the code open a colour profile by a bare name that the JDK finds in a
	 * folder of a system property.
	 *
	 * @param scenario where the profile lies
	 * @throws Exception if the profile cannot be made
	 */
	private static void runSearchedProfile(String scenario) throws Exception {
		String property = "profileOnUnlistedClassPath".equals(scenario) ? "java.class.path" : "java.iccprofile.path";
		boolean isUnlisted = scenario.startsWith("profileOnUnlisted");
		Path folder = isUnlisted ? WRITE_NO_READ : READ_ONLY;
		Path name = isUnlisted ? READ_ONLY.resolve("searched.pf") : Path.of("searched.pf");
		Files.createDirectories(folder.resolve(name).getParent());
		readableBy("iccProfile", folder.resolve(name));
		Properties properties = System.getProperties();
		String before = System.getProperty(property);
		String path = folder + (before == null ? "" : File.pathSeparator + before);
		try {
			if ("profileInReplacedProperties".equals(scenario)) {
				System.setProperties(new Properties(properties));
			}
			System.setProperty(property, path);
			Executable read = () -> NamedFileMain.read("iccProfile", name.toFile(), PASSWORD.clone());
			if ("profileOnSearchPath".equals(scenario)) {
				assertDoesNotThrow(read);
			} else {
				assertNamedFileRefused(read);
			}
		} finally {
			System.setProperties(properties);
			if (before == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, before);
			}
		}
	}

	/**
	 * Lets the code open a colour profile whose search passes a folder no rule
	 * names, before one with a permitted file. The JDK skips a link that leads out
	 * of the folder and a folder that is no valid path. A file in the first folder
	 * ends the search, and the refusal names it, but not for a name with
	 * {@code ..}.
	 *
	 * @param scenario what lies in the first folder
	 * @throws Exception if the profiles cannot be made
	 */
	private static void runSearchPastUnlistedFolder(String scenario) throws Exception {
		boolean isBeside = "profileBesideAFolder".equals(scenario);
		String property = isBeside ? "java.class.path" : "java.iccprofile.path";
		Path unlisted = Files.createDirectories(FOLDER.resolve("unlisted"));
		Path first = Files.createDirectories(unlisted.resolve("first"));
		String folder = first.toString();
		Path name = Path.of(isBeside ? "../hidden.pf" : "hidden.pf");
		switch (scenario) {
		case "profileBehindAnUnlistedOne" -> readableBy("iccProfile", first.resolve(name));
		case "profileBehindASkippedLink" -> symbolicLink(first.resolve(name),
				readableBy("iccProfile", unlisted.resolve("target.pf")));
		case "profileBehindAnInvalidFolder" -> folder += "\0";
		case "profileBesideAFolder" -> readableBy("iccProfile", unlisted.resolve("hidden.pf"));
		default -> Files.deleteIfExists(READ_ONLY.resolve(name));
		}
		if (!"profileNowhere".equals(scenario)) {
			readableBy("iccProfile", READ_ONLY.resolve("hidden.pf"));
		}
		String before = System.getProperty(property);
		try {
			System.setProperty(property,
					folder + File.pathSeparator + READ_ONLY + (before == null ? "" : File.pathSeparator + before));
			Executable read = () -> NamedFileMain.read("iccProfile", name.toFile(), PASSWORD.clone());
			if (allowedNamedFileScenarios().anyMatch(scenario::equals)) {
				assertDoesNotThrow(read);
				assertDoesNotThrow(() -> NamedFileMain.read("iccProfile", new File("sRGB.pf"), PASSWORD.clone()));
			} else {
				String refusal = assertThrows(SecurityException.class, read).getMessage();
				assertEquals("profileBehindAnUnlistedOne".equals(scenario),
						refusal.contains(first.resolve(name).toString()), refusal);
				assertFalse(refusal.contains(unlisted.resolve("hidden.pf").toString()), refusal);
			}
		} finally {
			if (before == null) {
				System.clearProperty(property);
			} else {
				System.setProperty(property, before);
			}
		}
	}

	/**
	 * Lets the JDK open one named file for the code and checks the outcome.
	 *
	 * @param scenario what the policy allows on the file and the JDK method, or a
	 *                 call with options
	 * @throws Exception if a file cannot be prepared
	 */
	private static void runNamedFile(String scenario) throws Exception {
		String call = scenario.substring(scenario.indexOf(':') + 1);
		OpenOption[] append = { StandardOpenOption.APPEND };
		switch (scenario.replaceFirst(":.*", "")) {
		case "read" -> {
			Path file = readableBy(call, READ_ONLY.resolve("read.xml"));
			Assertions
					.assertNotNull(assertDoesNotThrow(() -> NamedFileMain.read(call, file.toFile(), PASSWORD.clone())));
		}
		case "noRead" -> {
			Path file = readableBy(call, WRITE_NO_READ.resolve("read.xml"));
			assertNamedFileRefused(() -> NamedFileMain.read(call, file.toFile(), PASSWORD.clone()));
		}
		case "create" -> assertNamedFileWritten(call, READ_CREATE.resolve("written.hprof"));
		case "overwrite" -> assertNamedFileWritten(call, existing(READ_OVERWRITE.resolve("written.hprof")));
		case "noCreate" -> {
			Path file = READ_OVERWRITE.resolve("written.hprof");
			Object written = writtenBy(call);
			assertNamedFileRefused(() -> NamedFileMain.write(call, file.toFile(), written));
			assertFalse(Files.exists(file), "the refused call still created the file");
		}
		case "noOverwrite" -> {
			Path file = existing(READ_CREATE.resolve("written.hprof"));
			Object written = writtenBy(call);
			assertNamedFileRefused(() -> NamedFileMain.write(call, file.toFile(), written));
			assertEquals(OLD_CONTENT, content(file));
		}
		case "swapped" -> runSwapped(call, READ_CREATE, "make");
		case "swappedUnderTwoRules" -> runSwapped(call, ALL, "make");
		case "movedInUnderTwoRules" -> runSwapped(call, ALL, "move");
		case "renamedInUnderTwoRules" -> runSwapped(call, ALL, "rename");
		case "copiedInUnderTwoRules" -> runSwapped(call, ALL, "copy");
		case "chosenInUnderTwoRules" -> runSwapped(call, ALL, "choose");
		case "handedOverUnderTwoRules" -> runSwapped(call, ALL, "hand over");
		case "writeWithoutRead" -> assertNamedFileWritten(call, WRITE_NO_READ.resolve("written.hprof"));
		case "createThenReopen", "reopenWithoutRead" -> {
			Path folder = scenario.startsWith("reopenWithoutRead") ? WRITE_NO_READ : READ_CREATE;
			Path file = folder.resolve("written.hprof");
			Object written = writtenBy(call);
			assertNamedFileRefused(() -> NamedFileMain.write(call, file.toFile(), written));
		}
		case "refusalNamesOtherCode" -> {
			Object written = writtenBy("audioOfUnknownLength");
			SecurityException refusal = assertThrows(SecurityException.class, () -> NamedFileMain
					.write("audioOfUnknownLength", READ_CREATE.resolve("written.hprof").toFile(), written));
			assertTrue(
					refusal.getMessage().contains(
							Messages.localized("security.advice.denial.reason.other.code.before.writing.file")),
					refusal::getMessage);
		}
		case "profileOnSearchPath", "profileOnUnlistedSearchPath", "profileOnUnlistedClassPath", "profileInReplacedProperties" -> runSearchedProfile(
				scenario);
		case "serializerSpace" -> assertNamedFileWritten(call, READ_CREATE.resolve("my%20file.xml"));
		case "builtInProfiles" -> {
			for (String name : List.of("sRGB.pf", "LINEAR_RGB.pf", "GRAY.pf")) {
				Assertions.assertNotNull(
						assertDoesNotThrow(() -> NamedFileMain.read("iccProfile", new File(name), PASSWORD.clone())),
						name);
			}
		}
		case "profileBehindAnUnlistedOne", "profileNowhere", "profileBesideAFolder", "profileBehindASkippedLink", "profileBehindAnInvalidFolder" -> runSearchPastUnlistedFolder(
				scenario);
		case "missingFileOfABuiltInName" -> assertNamedFileRefused(
				() -> NamedFileMain.read("iccProfile", FOLDER.resolve("sRGB.pf").toFile(), PASSWORD.clone()));
		case "profileFileOfABuiltInName" -> {
			Path file = Path.of("GRAY.pf");
			try {
				readableBy("iccProfile", file);
				assertNamedFileRefused(() -> NamedFileMain.read("iccProfile", file.toFile(), PASSWORD.clone()));
			} finally {
				Files.deleteIfExists(file);
			}
		}
		case "appendToExisting" -> {
			Path file = existing(READ_OVERWRITE.resolve("written.txt"));
			assertDoesNotThrow(() -> NamedFileMain.write("httpBodyOptions", file.toFile(),
					new OpenOption[] { StandardOpenOption.WRITE, StandardOpenOption.APPEND }));
		}
		case "appendWithoutOverwrite" -> {
			Path file = existing(READ_CREATE.resolve("written.txt"));
			assertThrows(SecurityException.class, () -> NamedFileMain.write("httpBodyOptions", file.toFile(), append));
		}
		case "downloadNew" -> assertDoesNotThrow(
				() -> NamedFileMain.download(READ_CREATE, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW));
		case "download" -> assertDoesNotThrow(
				() -> NamedFileMain.download(ALL, StandardOpenOption.WRITE, StandardOpenOption.CREATE));
		case "downloadWithoutOverwrite" -> assertThrows(SecurityException.class,
				() -> NamedFileMain.download(READ_CREATE, StandardOpenOption.WRITE, StandardOpenOption.CREATE));
		case "downloadWithoutCreate" -> assertThrows(SecurityException.class,
				() -> NamedFileMain.download(READ_OVERWRITE, StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW));
		default -> throw new IllegalArgumentException(scenario);
		}
	}

	/**
	 * ArchunitAspectJ: the JDK may open a named file the policy allows.
	 *
	 * @param scenario the call
	 * @throws Exception if a file cannot be prepared
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedNamedFileAspectJScenarios")
	@Policy(value = ARCHUNITASPECTJ, withinPath = NAMED_FILE_WITHIN_PATH)
	void allowedNamedFileMavenArchunitAspectJ(String scenario) throws Exception {
		runNamedFile(scenario);
	}

	/**
	 * ArchunitAspectJ: a named file the policy forbids is refused.
	 *
	 * @param scenario the call
	 * @throws Exception if a file cannot be prepared
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedNamedFileAspectJScenarios")
	@Policy(value = ARCHUNITASPECTJ, withinPath = NAMED_FILE_WITHIN_PATH)
	void refusedNamedFileMavenArchunitAspectJ(String scenario) throws Exception {
		runNamedFile(scenario);
	}

	/**
	 * ArchunitInstrumentation: the JDK may open a named file the policy allows.
	 *
	 * @param scenario the call
	 * @throws Exception if a file cannot be prepared
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedNamedFileScenarios")
	@Policy(value = ARCHUNITINSTRUMENTATION, withinPath = NAMED_FILE_WITHIN_PATH)
	void allowedNamedFileMavenArchunitInstrumentation(String scenario) throws Exception {
		runNamedFile(scenario);
	}

	/**
	 * ArchunitInstrumentation: a named file the policy forbids is refused.
	 *
	 * @param scenario the call
	 * @throws Exception if a file cannot be prepared
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedNamedFileInstrumentationScenarios")
	@Policy(value = ARCHUNITINSTRUMENTATION, withinPath = NAMED_FILE_WITHIN_PATH)
	void refusedNamedFileMavenArchunitInstrumentation(String scenario) throws Exception {
		runNamedFile(scenario);
	}

	/**
	 * WalaAspectJ: the JDK may open a named file the policy allows.
	 *
	 * @param scenario the call
	 * @throws Exception if a file cannot be prepared
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedNamedFileAspectJScenarios")
	@Policy(value = WALAASPECTJ, withinPath = NAMED_FILE_WITHIN_PATH)
	void allowedNamedFileMavenWalaAspectJ(String scenario) throws Exception {
		runNamedFile(scenario);
	}

	/**
	 * WalaAspectJ: a named file the policy forbids is refused.
	 *
	 * @param scenario the call
	 * @throws Exception if a file cannot be prepared
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedNamedFileAspectJScenarios")
	@Policy(value = WALAASPECTJ, withinPath = NAMED_FILE_WITHIN_PATH)
	void refusedNamedFileMavenWalaAspectJ(String scenario) throws Exception {
		runNamedFile(scenario);
	}

	/**
	 * WalaInstrumentation: the JDK may open a named file the policy allows.
	 *
	 * @param scenario the call
	 * @throws Exception if a file cannot be prepared
	 */
	@Public
	@ParameterizedTest
	@MethodSource("allowedNamedFileScenarios")
	@Policy(value = WALAINSTRUMENTATION, withinPath = NAMED_FILE_WITHIN_PATH)
	void allowedNamedFileMavenWalaInstrumentation(String scenario) throws Exception {
		runNamedFile(scenario);
	}

	/**
	 * WalaInstrumentation: a named file the policy forbids is refused.
	 *
	 * @param scenario the call
	 * @throws Exception if a file cannot be prepared
	 */
	@Public
	@ParameterizedTest
	@MethodSource("refusedNamedFileInstrumentationScenarios")
	@Policy(value = WALAINSTRUMENTATION, withinPath = NAMED_FILE_WITHIN_PATH)
	void refusedNamedFileMavenWalaInstrumentation(String scenario) throws Exception {
		runNamedFile(scenario);
	}

	/**
	 * ArchunitAspectJ: the inside of an archive stays refused when code from
	 * outside the JDK took part in opening it.
	 *
	 * @param scenario the settings
	 */
	@Public
	@ParameterizedTest
	@MethodSource("foreignSettingsScenarios")
	@Policy(value = ARCHUNITASPECTJ, withinPath = ARCHIVE_WITHIN_PATH)
	void foreignSettingsArchiveMavenArchunitAspectJ(String scenario) {
		Path file = archive(READ_ONLY.resolve("old.zip"));
		Map<String, ?> settings = settings(scenario.substring("readWith:".length()));
		assertThrows(SecurityException.class, () -> ArchiveMain.readWith(file, settings));
	}

	/**
	 * ArchunitAspectJ: the inside of an archive stays refused while a provider from
	 * outside the JDK is installed.
	 *
	 * @throws ReflectiveOperationException if the provider cannot be installed
	 */
	@Public
	@Test
	@Policy(value = ARCHUNITASPECTJ, withinPath = ARCHIVE_WITHIN_PATH)
	void foreignProviderArchiveMavenArchunitAspectJ() throws ReflectiveOperationException {
		Path file = archive(READ_ONLY.resolve("old.zip"));
		withForeignProvider(() -> assertThrows(SecurityException.class, () -> ArchiveMain.read(file)));
		assertEquals(OLD_CONTENT, assertDoesNotThrow(() -> ArchiveMain.read(file)));
		withForeignProvider(() -> assertThrows(SecurityException.class, () -> ArchiveMain.readThroughReference(file)));
		assertEquals(OLD_CONTENT, assertDoesNotThrow(() -> ArchiveMain.readThroughReference(file)));
	}

	/**
	 * WalaAspectJ: the inside of an archive stays refused when code from outside
	 * the JDK took part in opening it.
	 *
	 * @param scenario the settings
	 */
	@Public
	@ParameterizedTest
	@MethodSource("foreignSettingsScenarios")
	@Policy(value = WALAASPECTJ, withinPath = ARCHIVE_WITHIN_PATH)
	void foreignSettingsArchiveMavenWalaAspectJ(String scenario) {
		Path file = archive(READ_ONLY.resolve("old.zip"));
		Map<String, ?> settings = settings(scenario.substring("readWith:".length()));
		assertThrows(SecurityException.class, () -> ArchiveMain.readWith(file, settings));
	}

	/**
	 * WalaAspectJ: the inside of an archive stays refused while a provider from
	 * outside the JDK is installed.
	 *
	 * @throws ReflectiveOperationException if the provider cannot be installed
	 */
	@Public
	@Test
	@Policy(value = WALAASPECTJ, withinPath = ARCHIVE_WITHIN_PATH)
	void foreignProviderArchiveMavenWalaAspectJ() throws ReflectiveOperationException {
		Path file = archive(READ_ONLY.resolve("old.zip"));
		withForeignProvider(() -> assertThrows(SecurityException.class, () -> ArchiveMain.read(file)));
		assertEquals(OLD_CONTENT, assertDoesNotThrow(() -> ArchiveMain.read(file)));
		withForeignProvider(() -> assertThrows(SecurityException.class, () -> ArchiveMain.readThroughReference(file)));
		assertEquals(OLD_CONTENT, assertDoesNotThrow(() -> ArchiveMain.readThroughReference(file)));
	}
}
