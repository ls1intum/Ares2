package de.tum.cit.ase.ares.testutilities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.Toolkit;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.CharArrayWriter;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.io.StringWriter;
import java.io.Writer;
import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.FileChannel.MapMode;
import java.nio.channels.Pipe;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.WritableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchService;
import java.nio.file.Watchable;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserDefinedFileAttributeView;
import java.nio.file.spi.FileSystemProvider;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Formatter;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;
import java.util.jar.JarFile;
import java.util.logging.FileHandler;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import javax.imageio.stream.FileImageInputStream;
import javax.imageio.stream.FileImageOutputStream;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.dynamic.scaffold.subclass.ConstructorStrategy;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;
import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemAdviceDefinitions;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceFileSystemToolbox;
import de.tum.cit.ase.ares.api.io.IOTester;
import de.tum.cit.ase.ares.api.io.PermanentConsoleStreams;
import de.tum.cit.ase.ares.api.localization.Messages;

import example.student.BaselineAdviceProbe;
import example.student.BaselineAdviceProbe.Call;
import example.student.StudentFile;
import example.student.StudentFileSystemView;
import example.student.StudentTextReader;
import example.student.StudentTextWriter;

/**
 * Runs the same file rules against both runtime backends: which allow-list a
 * call's open options and mode ask, where a path is found in a call, and how a
 * path is matched against a list. A call is only ever allowed under lists that
 * cover everything the real call would do; the probe enters each backend's
 * check without touching the file.
 */
public abstract class FileSystemContract {

	/**
	 * The parameter types of the hidden helper that derives the checks of a call.
	 */
	private static final Class<?>[] DERIVE_ACTION_CHECKS = { String.class, String.class, String.class, Object[].class,
			String[].class, Object.class };

	/**
	 * How the JVM names a parameter declared as an array of open options.
	 */
	private static final String OPTION_ARRAY = "[Ljava.nio.file.OpenOption;";

	/**
	 * The parameter types of an opening with an option set, as the JVM names them.
	 */
	private static final String[] OPTION_SET_OPENING = { "java.nio.file.Path", "java.util.Set",
			"[Ljava.nio.file.attribute.FileAttribute;" };

	/**
	 * A collection that fails the test whenever it is walked, so a check that walks
	 * it inside its guard shows.
	 */
	private static final class UnwalkableCollection extends java.util.AbstractCollection<Object> {

		/**
		 * Fails the test.
		 *
		 * @return never
		 */
		@Override
		public java.util.Iterator<Object> iterator() {
			throw new AssertionError("the check walked a collection the code made");
		}

		/**
		 * Returns a size without walking.
		 *
		 * @return one
		 */
		@Override
		public int size() {
			return 1;
		}
	}

	/**
	 * A class loader that fails the test whenever it is asked for a resource, so a
	 * check that asks it inside its guard shows. It hands out class files, which
	 * the agent reads when the JVM defines a class, if an earlier test started it.
	 */
	private static final class UnaskedLoader extends ClassLoader {

		/**
		 * Creates the loader above the one of this test.
		 */
		private UnaskedLoader() {
			super(FileSystemContract.class.getClassLoader());
		}

		/**
		 * Fails the test.
		 *
		 * @param name the resource name
		 * @return never
		 */
		@Override
		public java.net.URL getResource(String name) {
			throw new AssertionError("the check asked a class loader for " + name);
		}

		/**
		 * Fails the test.
		 *
		 * @param name the resource name
		 * @return never
		 */
		@Override
		protected java.net.URL findResource(String name) {
			throw new AssertionError("the check asked a class loader to find " + name);
		}

		/**
		 * Fails the test, except for a class file.
		 *
		 * @param name the resource name
		 * @return the class file
		 */
		@Override
		public java.io.InputStream getResourceAsStream(String name) {
			if (name.endsWith(".class")) {
				return getParent().getResourceAsStream(name);
			}
			throw new AssertionError("the check opened a resource through a class loader: " + name);
		}
	}

	/** The five file actions, in the order of their allow-lists. */
	private static final String[] ACTIONS = { "read", "overwrite", "create", "execute", "delete" };

	/** A marker no message contains, used to cut a message into its parts. */
	private static final String MARKER = String.valueOf((char) 1);

	/**
	 * Selects the backend the concrete test class checks.
	 *
	 * @return the backend
	 */
	protected abstract AOPMode fileSystemMode();

	/** Loads the message texts while nothing is enforced yet. */
	@BeforeAll
	static void warmMessages() {
		Messages.localized("security.advice.illegal.file.execution");
	}

	/**
	 * Starts the threads of the window system before the first test. On a computer
	 * with a display, the first use of a file chooser view starts them, which would
	 * otherwise count as threads that test leaves behind.
	 */
	@BeforeAll
	static void startWindowSystem() {
		assertThat(Toolkit.getDefaultToolkit()).isNotNull();
	}

	/** Starts every test with the backend under test enforcing and no file rule. */
	@BeforeEach
	void enforce() {
		AOPMode.ASPECTJ.reset();
		set("aopMode", fileSystemMode().name());
		set("restrictedPackage", "example.student");
		set("allowedListedClasses", new String[0]);
	}

	/** Clears the settings again, also after a failed test. */
	@AfterEach
	void restoreSettings() {
		AOPMode.ASPECTJ.reset();
	}

	/**
	 * A read-only mapping of a channel asks the read list; the path comes from the
	 * channel's own field, as in a real call.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written or opened
	 */
	@Test
	void aReadOnlyMappingAsksTheReadList(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
			grant(directory, "overwrite");
			assertDenied("read", map(channel, MapMode.READ_ONLY), "read", file, missingRule("read"));
			grant(directory, "read");
			assertAllowed("read", map(channel, MapMode.READ_ONLY));
		}
	}

	/**
	 * A writable or private mapping asks the overwrite list, even through the read
	 * advice.
	 *
	 * @param mode      the mapping mode's name
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written or opened
	 */
	@ParameterizedTest
	@ValueSource(strings = { "READ_WRITE", "PRIVATE" })
	void aWritableMappingAsksTheOverwriteList(String mode, @TempDir Path directory) throws IOException {
		Path file = existing(directory);
		try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
			grant(directory, "read");
			MapMode mapMode = "PRIVATE".equals(mode) ? MapMode.PRIVATE : MapMode.READ_WRITE;
			assertDenied("read", map(channel, mapMode), "overwrite", file, missingRule("overwrite"));
		}
	}

	/**
	 * Creating a new file to write into asks the create list alone, and a denial
	 * names it as creating.
	 *
	 * @param directory the test folder
	 */
	@Test
	void createNewWithWriteAsksOnlyTheCreateList(@TempDir Path directory) {
		Path missing = directory.resolve("new.txt");
		grant(directory, "create");
		assertAllowed("overwrite", open(missing, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE));
		grant(directory, "overwrite");
		assertDenied("overwrite", open(missing, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE), "create",
				missing, missingRule("create"));
	}

	/**
	 * Deleting the file on close asks the delete list, whatever else is granted.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void deleteOnCloseAsksTheDeleteList(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		grant(directory, "read", "overwrite");
		assertDenied("overwrite", open(file, StandardOpenOption.WRITE, StandardOpenOption.DELETE_ON_CLOSE), "delete",
				file, missingRule("delete"));
	}

	/**
	 * Writing with create-if-missing asks the overwrite list for a file that exists
	 * and the create list for a file that does not exist yet.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void createWithWriteAsksByWhetherTheFileExists(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Path missing = directory.resolve("new.txt");
		grant(directory, "overwrite");
		assertAllowed("overwrite", open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE));
		assertDenied("overwrite", open(missing, StandardOpenOption.CREATE, StandardOpenOption.WRITE), "create", missing,
				missingRule("create"));
		grant(directory, "create");
		assertAllowed("overwrite", open(missing, StandardOpenOption.CREATE, StandardOpenOption.WRITE));
		assertDenied("overwrite", open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE), "overwrite", file,
				missingRule("overwrite"));
	}

	/**
	 * A channel that can both read and write asks both lists.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void readAndWriteAsksBothLists(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Call call = byteChannel(file, StandardOpenOption.READ, StandardOpenOption.WRITE);
		grant(directory, "read");
		assertDenied("read", call, "overwrite", file, missingRule("overwrite"));
		grant(directory, "overwrite");
		assertDenied("read", call, "read", file, missingRule("read"));
		grant(directory, "read", "overwrite");
		assertAllowed("read", call);
	}

	/**
	 * Appending and truncating ask the overwrite list.
	 *
	 * @param truncate  whether to truncate instead of append
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void appendAndTruncateAskTheOverwriteList(boolean truncate, @TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Call call = truncate ? open(file, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
				: open(file, StandardOpenOption.APPEND);
		grant(directory, "read");
		assertDenied("overwrite", call, "overwrite", file, missingRule("overwrite"));
		grant(directory, "overwrite");
		assertAllowed("overwrite", call);
	}

	/**
	 * A write call with only create-if-missing, to which the JDK adds writing, asks
	 * the overwrite list for a file that exists and the create list for a file that
	 * does not exist yet.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void writeWithOnlyCreateAsksByWhetherTheFileExists(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Path missing = directory.resolve("new.txt");
		grant(directory, "overwrite");
		assertAllowed("overwrite", open(file, StandardOpenOption.CREATE));
		assertDenied("overwrite", open(missing, StandardOpenOption.CREATE), "create", missing, missingRule("create"));
		grant(directory, "create");
		assertAllowed("overwrite", open(missing, StandardOpenOption.CREATE));
		assertDenied("overwrite", open(file, StandardOpenOption.CREATE), "overwrite", file, missingRule("overwrite"));
	}

	/**
	 * A write call with only create-new asks the create list, and a denial names it
	 * as creating.
	 *
	 * @param directory the test folder
	 */
	@Test
	void writeWithOnlyCreateNewAsksTheCreateList(@TempDir Path directory) {
		Path missing = directory.resolve("new.txt");
		grant(directory, "create");
		assertAllowed("overwrite", open(missing, StandardOpenOption.CREATE_NEW));
		grant(directory, "overwrite");
		assertDenied("overwrite", open(missing, StandardOpenOption.CREATE_NEW), "create", missing,
				missingRule("create"));
	}

	/**
	 * Open options handed over as a set, in the plain copy Ares hands the JDK, are
	 * found as well as an array.
	 *
	 * @param directory the test folder
	 */
	@Test
	void optionsInASetAreFound(@TempDir Path directory) {
		Path missing = directory.resolve("new.txt");
		Set<OpenOption> options = new java.util.HashSet<>(
				EnumSet.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE));
		Call call = method(Files.class, "newByteChannel",
				new Class<?>[] { Path.class, Set.class, FileAttribute[].class }, null, missing, options,
				new FileAttribute<?>[0]);
		grant(directory, "create");
		assertAllowed("read", call);
		grant(directory, "overwrite");
		assertDenied("read", call, "create", missing, missingRule("create"));
	}

	/**
	 * Opening a random-access file for reading asks the read list, and the mode is
	 * never taken for a path.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void randomAccessReadModeAsksTheReadList(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		grant(directory, "overwrite");
		assertDenied("read", randomAccess(file, "r"), "read", file, missingRule("read"));
		grant(directory, "read");
		assertAllowed("read", randomAccess(file, "r"));
	}

	/**
	 * Opening a random-access file for writing asks the overwrite list, also where
	 * the read advice saw the call.
	 *
	 * @param mode      the write mode
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "rw", "rws", "rwd" })
	void randomAccessWriteModesAskTheOverwriteList(String mode, @TempDir Path directory) throws IOException {
		Path file = existing(directory);
		grant(directory, "read");
		assertDenied("read", randomAccess(file, mode), "overwrite", file, missingRule("overwrite"));
		grant(directory, "read", "overwrite");
		assertAllowed("read", randomAccess(file, mode));
	}

	/**
	 * A mode the class does not know leaves the call's own action in place.
	 *
	 * @param directory the test folder
	 */
	@Test
	void randomAccessUnknownModeKeepsTheCallsAction(@TempDir Path directory) {
		Path missing = directory.resolve("new.txt");
		grant(directory, "read");
		assertDenied("create", randomAccess(missing, "x"), "create", missing, missingRule("create"));
		grant(directory, "create");
		assertAllowed("create", randomAccess(missing, "x"));
	}

	/**
	 * A stream or writer constructor asks the overwrite list for a file that exists
	 * and the create list for a file that does not exist yet, whether it appends or
	 * not.
	 *
	 * @param writer    whether to use a file writer instead of a stream
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void aWriteConstructorAsksByWhetherTheFileExists(boolean writer, @TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Path missing = directory.resolve("new.txt");
		for (boolean append : new boolean[] { false, true }) {
			grant(directory, "create");
			assertDenied("create", appending(writer, file, append), "overwrite", file, missingRule("overwrite"));
			assertAllowed("create", appending(writer, missing, append));
			grant(directory, "overwrite");
			assertAllowed("create", appending(writer, file, append));
			assertDenied("create", appending(writer, missing, append), "create", missing, missingRule("create"));
		}
	}

	/**
	 * A call that writes a new file asks the create list, and a denial names it as
	 * creating, as for a plain create.
	 *
	 * @param method    the method of {@code Files}, or a class name for a
	 *                  constructor
	 * @param directory the test folder
	 */
	@ParameterizedTest
	@ValueSource(strings = { "newOutputStream", "newBufferedWriter", "java.io.PrintWriter", "createFile" })
	void aWritingCreateIsNamedAsCreating(String method, @TempDir Path directory) {
		Path missing = directory.resolve("new.txt");
		Call call = switch (method) {
		case "java.io.PrintWriter" -> constructor(PrintWriter.class, new Class<?>[] { String.class },
				missing.toString());
		case "createFile" -> method(Files.class, method, new Class<?>[] { Path.class, FileAttribute[].class }, null,
				missing, new FileAttribute<?>[0]);
		default -> method(Files.class, method, new Class<?>[] { Path.class, OpenOption[].class }, null, missing,
				new OpenOption[0]);
		};
		grant(directory, "overwrite");
		assertDenied("create", call, "create", missing, missingRule("create"));
		grant(directory, "create");
		assertAllowed("create", call);
	}

	/**
	 * Every path inside a list or an array argument is checked, and the first one
	 * outside the list is named.
	 *
	 * @param array     whether to hand the paths over as an array
	 * @param directory the test folder
	 * @throws IOException if the test folders cannot be created
	 */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void everyPathInAListOrArrayIsChecked(boolean array, @TempDir Path directory) throws IOException {
		Path listed = Files.createDirectory(directory.resolve("listed"));
		Path first = directory.resolve("first.txt");
		Path second = directory.resolve("second.txt");
		List<Path> paths = List.of(listed.resolve("inside.txt"), first, second);
		Object argument = array ? paths.toArray(new Path[0]) : paths;
		Call call = read(array ? Path[].class : List.class, argument);
		grant(listed, "read");
		assertDenied("read", call, "read", first, notListed());
		grant(directory, "read");
		assertAllowed("read", call);
	}

	/**
	 * A file named by a {@code file:} URI or URL is checked like a path.
	 *
	 * @param url       whether to name the file by a URL instead of a URI
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void aFileUriOrUrlIsChecked(boolean url, @TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Call call = url ? read(URL.class, file.toUri().toURL()) : read(URI.class, file.toUri());
		grant(directory.resolve("other"), "read");
		assertDenied("read", call, "read", file, notListed());
		grant(directory, "read");
		assertAllowed("read", call);
	}

	/** An empty path is refused, even where every path is allowed. */
	@Test
	void anEmptyPathIsRefused() {
		set("pathsAllowedToBeRead", new String[] { "*" });
		SecurityException refused = refusal("read", read(String.class, ""));
		assertThat(refused.getMessage()).isEqualTo(Messages.localized("security.instrumentation.invalid.path", ""));
	}

	/**
	 * A file name of a class the student wrote is refused before any of its methods
	 * runs, even where every path is allowed.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aStudentFileClassIsRefused(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		set("pathsAllowedToBeRead", new String[] { "*" });
		SecurityException refused = refusal("read", read(File.class, new StudentFile(file.toString())));
		assertThat(refused.getMessage()).contains("not a JDK type").contains(StudentFile.class.getSimpleName());
	}

	/**
	 * Only the path of {@code Files.writeString} is checked, not the text written.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test folders cannot be created
	 */
	@Test
	void writtenTextIsNotAPath(@TempDir Path directory) throws IOException {
		Path listed = Files.createDirectory(directory.resolve("listed"));
		Path file = existing(listed);
		Path outside = existing(Files.createDirectory(directory.resolve("outside")));
		grant(listed, "overwrite");
		assertAllowed("overwrite", writeString(file, outside.toString()));
		assertDenied("overwrite", writeString(outside, file.toString()), "overwrite", outside, notListed());
	}

	/**
	 * Only the file of a print stream is checked, not the name of its character
	 * set.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aCharacterSetNameIsNotAPath(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Call call = constructor(PrintStream.class, new Class<?>[] { String.class, String.class }, file.toString(),
				"UTF-8");
		grant(directory.resolve("other"), "overwrite");
		assertDenied("overwrite", call, "overwrite", file, notListed());
		grant(directory, "overwrite");
		assertAllowed("overwrite", call);
	}

	/**
	 * A file chooser view the student wrote follows the rules of the view it
	 * extends: the folder is checked, the child's name is not.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test folder cannot be created
	 */
	@Test
	void aStudentFileChooserViewUsesTheRulesOfItsParent(@TempDir Path directory) throws IOException {
		Path folder = Files.createDirectory(directory.resolve("folder"));
		Call call = method(StudentFileSystemView.class, "getChild", new Class<?>[] { File.class, String.class },
				new StudentFileSystemView(), folder.toFile(), "child.txt");
		grant(directory.resolve("other"), "read");
		assertDenied("read", call, "read", folder, notListed());
		grant(folder, "read");
		assertAllowed("read", call);
	}

	/**
	 * An attribute view taken from a secure directory stream is judged by an
	 * absolute path. A relative path, and the view of the stream's own folder, are
	 * refused, since the check cannot see which folder the stream has open. While
	 * there is a policy file to protect, not even a rule for every path helps.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aViewFromASecureDirectoryStreamNeedsAnAbsolutePath(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Path relative = file.getFileName();
		grant(directory, "read");
		assertDenied("overwrite", attributeView(file), "overwrite", file,
				Messages.localized("security.advice.denial.reason.attribute.view", missingRule("overwrite")));
		grant(Path.of("").toAbsolutePath(), "overwrite");
		assertThat(refusal("overwrite", attributeView(relative))).hasMessageContaining(" " + relative + " ")
				.hasMessageContaining(Messages.localized("security.advice.denial.reason.directory.relative.path"));
		grant(directory, "overwrite");
		assertAllowed("overwrite", attributeView(file));
		assertThat(refusal("overwrite", attributeView()))
				.hasMessageContaining(Messages.localized("security.advice.denial.reason.directory.opened.folder"));
		set(settingOf("overwrite"), new String[] { "*" });
		assertAllowed("overwrite", attributeView(relative));
		assertAllowed("overwrite", attributeView());
		set("pathsProtectedFromChange", new String[] { directory.resolve("policy.yaml").toString() });
		refusal("overwrite", attributeView(relative));
		refusal("overwrite", attributeView());
		assertAllowed("overwrite", attributeView(file));
	}

	/**
	 * An attribute view that does not follow links changes the link itself, so it
	 * is judged by the link's place, one that follows them by the file the link
	 * points to. A link named by the policy may change, a protected one may not.
	 *
	 * @param directory the test folder
	 * @throws IOException if a test file cannot be written
	 */
	@Test
	void aViewThatDoesNotFollowLinksIsJudgedByTheLink(@TempDir Path directory) throws IOException {
		Path links = Files.createDirectory(directory.resolve("links"));
		Path files = Files.createDirectory(directory.resolve("files"));
		Path file = existing(files);
		Path link = link(links.resolve("link"), file.toAbsolutePath());
		Path dangling = link(links.resolve("dangling"), files.resolve("missing").toAbsolutePath());
		String refused = Messages.localized("security.advice.denial.reason.attribute.view", notListed());
		grant(files, "overwrite");
		attributeViews(link, LinkOption.NOFOLLOW_LINKS)
				.forEach(view -> assertDenied("overwrite", view, "overwrite", link, refused));
		attributeViews(dangling, LinkOption.NOFOLLOW_LINKS)
				.forEach(view -> assertDenied("overwrite", view, "overwrite", dangling, refused));
		attributeViews(link).forEach(view -> assertAllowed("overwrite", view));
		attributeViews(file, LinkOption.NOFOLLOW_LINKS).forEach(view -> assertAllowed("overwrite", view));
		grant(links, "overwrite");
		attributeViews(link, LinkOption.NOFOLLOW_LINKS).forEach(view -> assertAllowed("overwrite", view));
		attributeViews(dangling, LinkOption.NOFOLLOW_LINKS).forEach(view -> assertAllowed("overwrite", view));
		attributeViews(link).forEach(view -> assertDenied("overwrite", view, "overwrite", link, refused));
		grant(link, "overwrite");
		attributeViews(link, LinkOption.NOFOLLOW_LINKS).forEach(view -> assertAllowed("overwrite", view));
		grantEverything();
		set("pathsProtectedFromChange", new String[] { links.toRealPath().resolve(dangling.getFileName()).toString() });
		attributeViews(dangling, LinkOption.NOFOLLOW_LINKS)
				.forEach(view -> assertThat(refusal("overwrite", view)).hasMessageContaining(protectedFile()));
	}

	/**
	 * Deleting a file through its {@code File} object asks the delete list.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void deletingAFileObjectAsksTheDeleteList(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Call call = method(File.class, "delete", new Class<?>[0], file.toFile());
		grant(directory, "read");
		assertDenied("delete", call, "delete", file, missingRule("delete"));
		grant(directory, "delete");
		assertAllowed("delete", call);
	}

	/**
	 * Creating a file through its {@code File} object asks the create list.
	 *
	 * @param directory the test folder
	 */
	@Test
	void creatingAFileObjectAsksTheCreateList(@TempDir Path directory) {
		Path missing = directory.resolve("new.txt");
		Call call = method(File.class, "createNewFile", new Class<?>[0], missing.toFile());
		grant(directory, "read");
		assertDenied("create", call, "create", missing, missingRule("create"));
		grant(directory, "create");
		assertAllowed("create", call);
	}

	/**
	 * The receiver's fields are checked in the order of their names, not in the
	 * order the JVM happens to list them, so the first refused file is the first by
	 * name.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void receiverFieldsAreCheckedInNameOrder(@TempDir Path directory) throws IOException {
		Path zulu = Files.writeString(directory.resolve("zulu.txt"), "zulu");
		Path alpha = Files.writeString(directory.resolve("alpha.txt"), "alpha");
		grant(directory.resolve("elsewhere"), "read");
		Call call = method(NameOrderFixture.class, "run", new Class<?>[0], new NameOrderFixture(zulu, alpha));
		assertThat(refusal("read", call).getMessage()).contains(alpha.toString()).doesNotContain(zulu.toString());
	}

	/**
	 * A listed file that does not exist yet may be created; its neighbour may not.
	 *
	 * @param directory the test folder
	 */
	@Test
	void aListedFileThatDoesNotExistYetMayBeCreated(@TempDir Path directory) {
		Path missing = directory.resolve("new.txt");
		Path neighbour = directory.resolve("other.txt");
		grant(missing, "create");
		assertAllowed("create", createFile(missing));
		assertDenied("create", createFile(neighbour), "create", neighbour, notListed());
	}

	/**
	 * A folder whose name only starts with a listed folder's name is not inside it.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test folders cannot be created
	 */
	@Test
	void aFolderSharingOnlyANamePrefixIsNotListed(@TempDir Path directory) throws IOException {
		Path listed = Files.createDirectory(directory.resolve("allowed"));
		Path file = existing(Files.createDirectory(directory.resolve("allowed-evil")));
		grant(listed, "read");
		assertDenied("read", read(Path.class, file), "read", file, notListed());
	}

	/**
	 * A folder listed through a link covers the files in the folder it leads to.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test folders cannot be created
	 */
	@Test
	void aFolderListedThroughALinkCoversItsTarget(@TempDir Path directory) throws IOException {
		Path real = Files.createDirectory(directory.resolve("real"));
		Path link = link(directory.resolve("link"), real);
		Path file = existing(real);
		grant(link, "read");
		assertAllowed("read", read(Path.class, file));
		assertAllowed("read", read(Path.class, link.resolve(file.getFileName())));
	}

	/**
	 * A new file behind a link that leads out of the listed folder is outside it.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test folders cannot be created
	 */
	@Test
	void aNewFileBehindALinkLeadingOutIsNotListed(@TempDir Path directory) throws IOException {
		Path listed = Files.createDirectory(directory.resolve("listed"));
		Path outside = Files.createDirectory(directory.resolve("outside"));
		Path missing = link(listed.resolve("escape"), outside).resolve("new.txt");
		grant(listed, "create");
		assertDenied("create", createFile(missing), "create", missing, notListed());
	}

	/** An action the file check does not know is refused. */
	@Test
	void anUnknownActionIsRefused() {
		SecurityException refused = refusal("rename", read(Path.class, Path.of("unused.txt").toAbsolutePath()));
		assertThat(refused.getMessage())
				.isEqualTo(Messages.localized("security.advice.file.system.unknown.action", "rename"));
	}

	/**
	 * A temp file creation reported as anything but creating is refused.
	 *
	 * @param action the wrong action
	 */
	@ParameterizedTest
	@ValueSource(strings = { "read", "overwrite" })
	void aTempFileCreationUnderAnotherActionIsRefused(String action) {
		Call call = method(Files.class, "createTempFile",
				new Class<?>[] { String.class, String.class, FileAttribute[].class }, null, "prefix", ".tmp",
				new FileAttribute<?>[0]);
		SecurityException refused = refusal(action, call);
		assertThat(refused.getMessage())
				.isEqualTo(Messages.localized("security.advice.file.system.unknown.action", action));
	}

	/**
	 * The backend under test denies a call while it is the selected one; once the
	 * other backend is selected, that one denies the call and this one leaves it to
	 * it.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void onlyTheSelectedBackendChecks(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		grant(directory, "overwrite");
		assertDenied("read", read(Path.class, file), "read", file, missingRule("read"));
		AOPMode other = fileSystemMode() == AOPMode.ASPECTJ ? AOPMode.INSTRUMENTATION : AOPMode.ASPECTJ;
		set("aopMode", other.name());
		assertDeniedBy(other, "read", read(Path.class, file), "read", file, missingRule("read"));
		assertAllowed("read", read(Path.class, file));
	}

	/**
	 * A list holding every path lets any file through.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aWildcardListAllowsEveryPath(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		grant(directory.resolve("other"), "overwrite");
		set("pathsAllowedToBeRead", new String[] { "*" });
		assertAllowed("read", read(Path.class, file));
	}

	/**
	 * A protected file may be read but not written, even where every path may be
	 * written.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aProtectedFileIsRefusedEvenWhereEveryPathMayChange(@TempDir Path directory) throws IOException {
		Path policy = protectedPolicy(directory);
		grantEverything();
		assertThat(refusal("overwrite", writeString(policy, "rewritten")).getMessage()).contains(protectedFile());
		assertAllowed("read", read(Path.class, policy));
	}

	/**
	 * A folder above a protected file, or the place of a missing one, reached under
	 * a second mount name is refused, while other folders stay allowed. Only macOS
	 * gives every folder such a name without administrator rights.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void aProtectedFileUnderASecondMountNameIsRefused(@TempDir Path directory) throws IOException {
		Path folder = Files.createDirectories(directory.toRealPath().resolve("outer/inner"));
		Path other = Files.createDirectory(folder.resolveSibling("other"));
		Path mount = Path.of("/System/Volumes/Data");
		Assumptions.assumeTrue(Files.isDirectory(mount.resolve(folder.getRoot().relativize(folder))),
				"this system has no second mount name for the test folder");
		Path mounted = mount.resolve(folder.getRoot().relativize(folder));
		protectedPolicy(folder);
		grantEverything();
		for (Path above : List.of(mounted, mounted.getParent())) {
			Call delete = method(File.class, "delete", new Class<?>[0], above.toFile());
			assertThat(refusal("delete", delete).getMessage()).contains(protectedFile());
		}
		assertAllowed("delete",
				method(File.class, "delete", new Class<?>[0], mounted.resolveSibling("other").toFile()));
		set("pathsProtectedFromChange", new String[] { other.resolve("rules/missing.yaml").toString() });
		Path mountedRules = mounted.resolveSibling("other").resolve("rules");
		Call delete = method(File.class, "delete", new Class<?>[0], mountedRules.toFile());
		assertThat(refusal("delete", delete).getMessage()).contains(protectedFile());
		assertThat(refusal("overwrite", writeString(mountedRules.resolve("missing.yaml"), "new")).getMessage())
				.contains(protectedFile());
		assertAllowed("overwrite", writeString(mountedRules.resolve("free.yaml"), "new"));
	}

	/**
	 * A protected link that leads nowhere may not be deleted under another name of
	 * the same link either: in other letters, or under a second mount name.
	 *
	 * @param directory the test folder
	 * @throws IOException if the link cannot be created
	 */
	@Test
	void aProtectedLinkLeadingNowhereIsRefusedUnderItsOtherNames(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path dangling = link(folder.resolve("dangling"), folder.resolve("missing"));
		link(folder.resolve("other"), folder.resolve("missing"));
		Path mounted = Path.of("/System/Volumes/Data").resolve(folder.getRoot().relativize(folder));
		List<Path> names = Stream.of(dangling, folder.resolve("DANGLING"), mounted.resolve("dangling"))
				.filter(Files::isSymbolicLink).toList();
		grantEverything();
		set("pathsProtectedFromChange", new String[] { dangling.toString() });
		for (Path name : names) {
			Call delete = method(File.class, "delete", new Class<?>[0], name.toFile());
			assertThat(refusal("delete", delete).getMessage()).as(name.toString()).contains(protectedFile());
		}
		assertAllowed("delete", method(File.class, "delete", new Class<?>[0], folder.resolve("other").toFile()));
	}

	/**
	 * A path inside an open archive counts as the archive, so nothing inside a
	 * protected archive may change, while reading it stays allowed.
	 *
	 * @param directory the test folder
	 * @throws IOException if the archive cannot be written or opened
	 */
	@Test
	void theInsideOfAProtectedArchiveIsProtected(@TempDir Path directory) throws IOException {
		Path archive = directory.resolve("data.zip");
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
			zip.putNextEntry(new ZipEntry("inside.txt"));
			zip.closeEntry();
		}
		grantEverything();
		try (FileSystem open = FileSystems.newFileSystem(archive, Map.of())) {
			assertAllowed("read", method(FileSystems.class, "newFileSystem", new Class<?>[] { Path.class, Map.class },
					null, archive, Map.of()));
			fileHelper("rememberCreatedHandle", new Class<?>[] { Object.class, boolean.class }, open, false);
			Path inside = open.getPath("/inside.txt");
			assertAllowed("overwrite", writeString(inside, "text"));
			set("pathsProtectedFromChange", new String[] { archive.toRealPath().toString() });
			assertThat(refusal("overwrite", writeString(inside, "text")).getMessage()).contains(protectedFile());
			assertThat(refusal("create", createFile(open.getPath("/new.txt"))).getMessage()).contains(protectedFile());
			assertAllowed("read", read(Path.class, inside));
		}
	}

	/**
	 * An opening by a {@code jar:} address is checked against the archive it names,
	 * and only then its inside counts as that archive. A class loader keeps the
	 * inside refused, and so does a provider from outside the JDK.
	 *
	 * @param directory the test folder
	 * @throws IOException if the archive cannot be written or opened
	 */
	@Test
	void anArchiveOpenedByItsAddressIsCheckedAsThatFile(@TempDir Path directory) throws IOException {
		Path archive = directory.resolve("a b%20.zip");
		new ZipOutputStream(Files.newOutputStream(archive)).close();
		URI address = URI.create("jar:" + archive.toUri() + "!/entry");
		Class<?>[] types = { URI.class, Map.class, ClassLoader.class };
		Call opening = method(FileSystems.class, "newFileSystem", new Class<?>[] { URI.class, Map.class }, null,
				address, Map.of());
		grant(directory.resolve("other"), "read");
		assertDenied("read", opening, "read", archive, notListed());
		assertDenied("read", method(FileSystems.class, "newFileSystem", types, null, address, Map.of(), null), "read",
				archive, notListed());
		grant(archive, "read", "overwrite");
		Class<?>[] opened = { Object.class, boolean.class };
		try (FileSystem open = FileSystems.newFileSystem(archive, Map.of())) {
			assertAllowed("read", method(FileSystems.class, "newFileSystem", types, null, address, Map.of(),
					getClass().getClassLoader()));
			fileHelper("rememberCreatedHandle", opened, open, false);
			refusal("overwrite", writeString(open.getPath("/entry"), "text"));
			assertAllowed("read", opening);
			fileHelper("rememberCreatedHandle", opened, null, true);
			fileHelper("rememberCreatedHandle", opened, open, false);
			refusal("overwrite", writeString(open.getPath("/entry"), "text"));
			assertAllowed("read", opening);
			fileHelper("rememberCreatedHandle", opened, open, false);
			assertAllowed("overwrite", writeString(open.getPath("/entry"), "text"));
		}
	}

	/**
	 * Making an archive by its address needs the create rule, and an address the
	 * JDK cannot turn into an archive is left to the JDK, which refuses it.
	 *
	 * @param directory the test folder
	 */
	@Test
	void anAddressNamesAnArchiveAsTheJdkReadsIt(@TempDir Path directory) {
		Path archive = directory.resolve("new.zip");
		grant(directory, "read");
		assertDenied("read", openingAt("jar:" + archive.toUri()), "create", archive, missingRule("create"));
		assertDenied("read", openingAt("JAR:" + archive.toUri().toString().replaceFirst("file", "FILE")), "create",
				archive, missingRule("create"));
		grant(directory, "read", "create");
		assertAllowed("read", openingAt("jar:" + archive.toUri()));
		grant(directory.resolve("other"), "read");
		for (String unreadable : List.of("jar:jar:" + archive.toUri() + "!/nested.zip", "jar:file:a.zip",
				"jar:http://example.org/a.zip", "jar:a.zip", "jar:file:/a%00.zip", "jar:file:///a.zip?b")) {
			assertAllowed("read", openingAt(unreadable));
		}
	}

	/**
	 * Describes the opening of an archive by its address.
	 *
	 * @param address the address
	 * @return the call
	 */
	private static Call openingAt(String address) {
		return method(FileSystems.class, "newFileSystem", new Class<?>[] { URI.class, Map.class }, null,
				URI.create(address), Map.of("create", "true"));
	}

	/**
	 * Only the file system of the archive whose opening was checked counts as that
	 * archive: another one, or one returned after a failed opening, stays refused.
	 *
	 * @param directory the test folder
	 * @throws IOException if an archive cannot be written or opened
	 */
	@Test
	void onlyTheOpenedArchiveIsRemembered(@TempDir Path directory) throws IOException {
		Path named = directory.resolve("named.zip");
		Path other = directory.resolve("other.zip");
		for (Path archive : List.of(named, other)) {
			new ZipOutputStream(Files.newOutputStream(archive)).close();
		}
		grantEverything();
		Class<?>[] types = { Object.class, boolean.class };
		try (FileSystem openNamed = FileSystems.newFileSystem(named, Map.of());
				FileSystem openOther = FileSystems.newFileSystem(other, Map.of())) {
			set(settingOf("overwrite"), new String[] { named.toRealPath().toString() });
			set(settingOf("create"), new String[] { named.toRealPath().toString() });
			Call opening = method(FileSystems.class, "newFileSystem", new Class<?>[] { Path.class, Map.class }, null,
					named, Map.of());
			assertAllowed("read", opening);
			fileHelper("rememberCreatedHandle", types, null, true);
			fileHelper("rememberCreatedHandle", types, openNamed, false);
			refusal("overwrite", writeString(openNamed.getPath("/inside.txt"), "text"));
			assertAllowed("read", opening);
			fileHelper("rememberCreatedHandle", types, openOther, false);
			refusal("overwrite", writeString(openOther.getPath("/inside.txt"), "text"));
			assertAllowed("read", opening);
			fileHelper("rememberCreatedHandle", types, openNamed, false);
			assertAllowed("overwrite", writeString(openNamed.getPath("/inside.txt"), "text"));
		}
	}

	/**
	 * Without a protected file, a write allowed by the lists stays allowed.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void nothingIsProtectedWithoutAProtectedFile(@TempDir Path directory) throws IOException {
		Path policy = existing(directory);
		grantEverything();
		set("pathsProtectedFromChange", new String[0]);
		assertAllowed("overwrite", writeString(policy, "rewritten"));
	}

	/**
	 * A link to a protected file, or a linked folder above it, leads to the same
	 * file and is refused as well.
	 *
	 * @param viaFolder whether the folder above the file is the link
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void aProtectedFileReachedThroughALinkIsRefused(boolean viaFolder, @TempDir Path directory) throws IOException {
		Path real = Files.createDirectory(directory.resolve("real"));
		Path policy = protectedPolicy(real);
		Path linked = viaFolder ? link(directory.resolve("linked"), real).resolve(policy.getFileName())
				: link(directory.resolve("linked.txt"), policy);
		grantEverything();
		assertThat(refusal("overwrite", writeString(linked, "rewritten")).getMessage()).contains(protectedFile());
	}

	/**
	 * Making a folder again that holds a protected file, through a protected link
	 * to it, changes nothing and is allowed. The link itself stays protected, and
	 * so does a protected link that leads to no folder yet.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void anExistingFolderBehindAProtectedLinkMayBeMadeAgain(@TempDir Path directory) throws IOException {
		Path folder = Files.createDirectory(directory.toRealPath().resolve("real"));
		Path linked = link(folder.resolveSibling("linked"), folder);
		Path missing = folder.resolveSibling("missing");
		Path dangling = link(folder.resolveSibling("dangling"), missing);
		grantEverything();
		set("pathsProtectedFromChange", new String[] { existing(folder).toString(), linked.toString(),
				dangling.toString(), missing.toString() });
		for (Path made : List.of(folder, linked)) {
			for (Call call : foldersMade(made)) {
				assertAllowed("create", call);
			}
		}
		for (Call call : foldersMade(dangling)) {
			assertThat(refusal("create", call).getMessage()).contains(protectedFile());
		}
		assertThat(refusal("create", createFile(linked)).getMessage()).contains(protectedFile());
		assertThat(refusal("delete", method(File.class, "delete", new Class<?>[0], linked.toFile())).getMessage())
				.contains(protectedFile());
	}

	/**
	 * Every call of the JDK that makes one folder.
	 *
	 * @param folder the folder
	 * @return the calls
	 */
	private static List<Call> foldersMade(Path folder) {
		Class<?>[] types = { Path.class, FileAttribute[].class };
		FileAttribute<?>[] none = new FileAttribute<?>[0];
		FileSystemProvider provider = folder.getFileSystem().provider();
		return List.of(method(Files.class, "createDirectories", types, null, folder, none),
				method(Files.class, "createDirectory", types, null, folder, none),
				method(provider.getClass(), "createDirectory", types, provider, folder, none),
				method(File.class, "mkdir", new Class<?>[0], folder.toFile()),
				method(File.class, "mkdirs", new Class<?>[0], folder.toFile()));
	}

	/**
	 * A path below a link that leads nowhere cannot be resolved, so Ares refuses it
	 * as it refuses a protected file rather than failing inside the check, while a
	 * write elsewhere stays allowed.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void aPathBelowALinkThatLeadsNowhereIsRefused(@TempDir Path directory) throws IOException {
		protectedPolicy(directory);
		Path child = link(directory.resolve("dangling"), directory.resolve("missing")).resolve("child.txt");
		grantEverything();
		assertThat(refusal("overwrite", writeString(child, "text")).getMessage()).contains(protectedFile());
		assertThat(refusal("create", createFile(child)).getMessage()).contains(protectedFile());
		assertAllowed("overwrite", writeString(directory.resolve("other.txt"), "text"));
	}

	/**
	 * A hard link made before the run is the protected file under another name and
	 * is refused, while copying the protected file elsewhere only reads it and is
	 * allowed.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void aHardLinkIsRefusedButACopyElsewhereIsAllowed(@TempDir Path directory) throws IOException {
		Path policy = protectedPolicy(directory);
		Path hardLink = hardLink(directory.resolve("alias.txt"), policy);
		grantEverything();
		assertThat(refusal("overwrite", writeString(hardLink, "rewritten")).getMessage()).contains(protectedFile());
		assertAllowed("overwrite", copy(policy, directory.resolve("copy.txt")));
	}

	/**
	 * Creates a hard link, or skips the test where hard links cannot be made. A
	 * refusal by Ares is no missing support and fails the test.
	 *
	 * @param link   where the link goes
	 * @param target the existing file
	 * @return the link
	 */
	private static Path hardLink(Path link, Path target) {
		try {
			return Files.createLink(link, target);
		} catch (IOException | UnsupportedOperationException unsupported) {
			return Assumptions.abort("hard links cannot be created here: " + unsupported);
		}
	}

	/**
	 * The folder holding a protected file may not be deleted, but asking to create
	 * it again, which changes nothing, is allowed.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void theFolderAboveAProtectedFileMayNotBeDeleted(@TempDir Path directory) throws IOException {
		Path folder = Files.createDirectory(directory.resolve("folder"));
		protectedPolicy(folder);
		grantEverything();
		Call delete = method(File.class, "delete", new Class<?>[0], folder.toFile());
		assertThat(refusal("delete", delete).getMessage()).contains(protectedFile());
		assertAllowed("create", method(File.class, "mkdir", new Class<?>[0], folder.toFile()));
	}

	/**
	 * A stream or writer class outside the JDK around a stream on a protected file
	 * is refused for a store and a copy, as Ares cannot follow it to that file.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void anOwnStreamAroundAProtectedFileIsRefused(@TempDir Path directory) throws IOException {
		Path policy = protectedPolicy(directory);
		Path source = Files.writeString(directory.resolve("source.txt"), "source");
		grantEverything();
		try (FileOutputStream policyStream = new FileOutputStream(policy.toFile(), true)) {
			OwnStream ownStream = new OwnStream(policyStream);
			OwnWriter ownWriter = new OwnWriter(new OutputStreamWriter(policyStream, StandardCharsets.UTF_8));
			assertUnfollowable(store(OutputStream.class, ownStream), OwnStream.class);
			assertUnfollowable(copyInto(source, ownStream), OwnStream.class);
			assertUnfollowable(store(Writer.class, ownWriter), OwnWriter.class);
		}
	}

	/**
	 * A stream class outside the JDK is refused even where it holds nothing
	 * harmful, and so is a stream of the JDK around it or around a proxy channel.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void anyOwnStreamIsRefusedAlsoInsideAJdkStream(@TempDir Path directory) throws IOException {
		protectedPolicy(directory);
		Path source = Files.writeString(directory.resolve("source.txt"), "source");
		grantEverything();
		OwnStream harmless = new OwnStream(new ByteArrayOutputStream());
		assertUnfollowable(store(OutputStream.class, harmless), OwnStream.class);
		assertUnfollowable(copyInto(source, new BufferedOutputStream(harmless)), OwnStream.class);
		WritableByteChannel proxy = (WritableByteChannel) Proxy.newProxyInstance(null,
				new Class<?>[] { WritableByteChannel.class }, (self, called, arguments) -> null);
		assertUnfollowable(store(OutputStream.class, Channels.newOutputStream(proxy)), proxy.getClass());
	}

	/**
	 * A writer of the JDK whose fields Ares may not read is refused with a message
	 * that names its class, as Ares cannot tell where it writes.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void aJdkWriterAresCannotLookIntoIsNamedInTheRefusal(@TempDir Path directory) throws IOException {
		protectedPolicy(directory);
		grantEverything();
		try (FileChannel channel = FileChannel.open(directory.resolve("other.txt"), StandardOpenOption.CREATE,
				StandardOpenOption.WRITE)) {
			Writer writer = Channels.newWriter(channel, StandardCharsets.UTF_8);
			assertUnfollowable(store(Writer.class, writer), writer.getClass());
		}
	}

	/**
	 * A stream into a ZIP archive opened as a file system stays an allowed target,
	 * also inside another stream of the JDK, as it writes to that archive only.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void aStreamIntoAnArchiveStaysAllowed(@TempDir Path directory) throws IOException {
		protectedPolicy(directory);
		Path source = Files.writeString(directory.resolve("source.txt"), "source");
		grantEverything();
		try (FileSystem archive = FileSystems.newFileSystem(directory.resolve("archive.zip"), Map.of("create", "true"));
				OutputStream entry = Files.newOutputStream(archive.getPath("/entry.properties"))) {
			assertAllowed("overwrite", store(OutputStream.class, entry));
			assertAllowed("overwrite", copyInto(source, new BufferedOutputStream(entry)));
		}
	}

	/**
	 * The JVM's own standard output, streams and writers in memory and a JDK stream
	 * on another file stay allowed targets, while a JDK stream on the protected
	 * file is refused.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void standardMemoryAndOtherFileTargetsStayAllowed(@TempDir Path directory) throws IOException {
		Path policy = protectedPolicy(directory);
		Path source = Files.writeString(directory.resolve("source.txt"), "source");
		grantEverything();
		PrintStream standardOutput = new PrintStream(new FileOutputStream(FileDescriptor.out), true,
				StandardCharsets.UTF_8);
		for (OutputStream target : List.of(standardOutput, new ByteArrayOutputStream(),
				new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8))) {
			assertAllowed("overwrite", store(OutputStream.class, target));
			assertAllowed("overwrite", copyInto(source, target));
		}
		for (Writer target : List.of(new StringWriter(), new CharArrayWriter(), new PrintWriter(new StringWriter()))) {
			assertAllowed("overwrite", store(Writer.class, target));
		}
		try (OutputStream other = new BufferedOutputStream(
				new FileOutputStream(directory.resolve("other.txt").toFile()));
				OutputStream onPolicy = new BufferedOutputStream(new FileOutputStream(policy.toFile(), true))) {
			assertAllowed("overwrite", copyInto(source, other));
			assertThat(refusal("overwrite", store(OutputStream.class, onPolicy)).getMessage())
					.contains(protectedFile());
		}
	}

	/**
	 * A file stream or channel of the JDK made on a file descriptor rather than a
	 * path is refused, as Ares cannot tell its file: here one on the descriptor of
	 * a stream on the protected file. The standard output and error stay allowed.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void aStreamOnAFileDescriptorIsRefusedExceptTheStandardOutputs(@TempDir Path directory) throws IOException {
		Path policy = protectedPolicy(directory);
		Path source = Files.writeString(directory.resolve("source.txt"), "source");
		grantEverything();
		byte[] before = Files.readAllBytes(policy);
		try (FileOutputStream onPolicy = new FileOutputStream(policy.toFile(), true);
				FileOutputStream alias = new FileOutputStream(onPolicy.getFD());
				FileChannel reading = FileChannel.open(source, StandardOpenOption.READ)) {
			assertUnnamedDescriptor(store(OutputStream.class, alias), FileOutputStream.class);
			assertUnnamedDescriptor(copyInto(source, new BufferedOutputStream(alias)), FileOutputStream.class);
			FileChannel aliasChannel = alias.getChannel();
			assertUnnamedDescriptor(method(FileChannel.class, "transferTo",
					new Class<?>[] { long.class, long.class, WritableByteChannel.class }, reading, 0L, 1L,
					aliasChannel), aliasChannel.getClass());
		}
		assertThat(Files.readAllBytes(policy)).isEqualTo(before);
		for (FileDescriptor standard : List.of(FileDescriptor.out, FileDescriptor.err)) {
			OutputStream target = new PrintStream(new FileOutputStream(standard), true, StandardCharsets.UTF_8);
			assertAllowed("overwrite", store(OutputStream.class, target));
			assertAllowed("overwrite", copyInto(source, target));
		}
	}

	/**
	 * Asserts the call is refused as writing, through an object of the given class,
	 * to a file descriptor whose file Ares cannot tell.
	 *
	 * @param call the call
	 * @param type the class of the object writing to the descriptor
	 */
	private void assertUnnamedDescriptor(Call call, Class<?> type) {
		assertThat(refusal("overwrite", call).getMessage())
				.isEqualTo(Messages.localized("security.advice.file.system.unnamed.descriptor", type.getName()));
	}

	/**
	 * The standard output Ares captures while a test runs stays an allowed target,
	 * but a standard output the code replaced with its own stream class is refused.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void onlyTheCapturedStandardOutputIsExempt(@TempDir Path directory) throws IOException {
		protectedPolicy(directory);
		grantEverything();
		set("aresOutputStreamClasses", IOTester.outputStreamClasses());
		IOTester.installNew(false, 10_000);
		try {
			assertAllowed("overwrite", store(OutputStream.class, System.out));
			assertAllowed("overwrite", store(OutputStream.class, System.err));
			PrintStream captured = System.out;
			System.setOut(new PrintStream(new OwnStream(new ByteArrayOutputStream()), true, StandardCharsets.UTF_8));
			try {
				assertUnfollowable(store(OutputStream.class, System.out), OwnStream.class);
			} finally {
				System.setOut(captured);
			}
		} finally {
			IOTester.uninstallCurrent();
		}
	}

	/**
	 * The capture stream counts only as the class trusted Ares code handed over:
	 * without it, the capture is a class Ares cannot follow and is refused.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void theCaptureStreamIsRecognisedOnlyByTheHandedOverClass(@TempDir Path directory) throws IOException {
		protectedPolicy(directory);
		grantEverything();
		IOTester.installNew(false, 10_000);
		try {
			assertUnfollowable(store(OutputStream.class, System.out), System.out.getClass());
		} finally {
			IOTester.uninstallCurrent();
		}
	}

	/**
	 * The stream the capture mirrors to is followed: a mirror on the protected file
	 * or of a class Ares cannot follow is refused, while the JVM's own standard
	 * output as mirror stays allowed.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void theStreamTheCaptureMirrorsToIsFollowed(@TempDir Path directory) throws IOException {
		Path policy = protectedPolicy(directory);
		grantEverything();
		set("aresOutputStreamClasses", IOTester.outputStreamClasses());
		try (FileOutputStream onPolicy = new FileOutputStream(policy.toFile(), true)) {
			whileTheCaptureMirrorsTo(new PrintStream(onPolicy),
					store -> assertThat(refusal("overwrite", store).getMessage()).contains(protectedFile()));
		}
		whileTheCaptureMirrorsTo(new PrintStream(new OwnStream(new ByteArrayOutputStream())),
				store -> assertUnfollowable(store, OwnStream.class));
		whileTheCaptureMirrorsTo(new PrintStream(new FileOutputStream(FileDescriptor.out), true),
				store -> assertAllowed("overwrite", store));
	}

	/**
	 * The console Ares found before it first guarded a test is accepted as the
	 * stream the capture copies to, even of a class Ares cannot follow. Another
	 * stream of that class as the copy target, a direct store into that console,
	 * and a copy target on the protected file all stay refused.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void theConsoleFoundFirstIsAcceptedOnlyAsTheCaptureMirror(@TempDir Path directory) throws IOException {
		Path policy = protectedPolicy(directory);
		grantEverything();
		set("aresOutputStreamClasses", IOTester.outputStreamClasses());
		OwnPrintStream console = new OwnPrintStream(new ByteArrayOutputStream());
		set("consoleStreamsFoundFirst", new Object[] { console, System.err });
		whileTheCaptureMirrorsTo(console, store -> assertAllowed("overwrite", store));
		whileTheCaptureMirrorsTo(new OwnPrintStream(new ByteArrayOutputStream()),
				store -> assertUnfollowable(store, OwnPrintStream.class));
		assertUnfollowable(store(OutputStream.class, console), OwnPrintStream.class);
		try (FileOutputStream onPolicy = new FileOutputStream(policy.toFile(), true)) {
			whileTheCaptureMirrorsTo(new PrintStream(onPolicy),
					store -> assertThat(refusal("overwrite", store).getMessage()).contains(protectedFile()));
		}
	}

	/**
	 * A console Ares cannot follow does not matter while a test's capture that does
	 * not copy to it is in place, since nothing then reaches that console.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void aConsoleTheCaptureDoesNotCopyToIsNotFollowed(@TempDir Path directory) throws IOException {
		protectedPolicy(directory);
		grantEverything();
		set("aresOutputStreamClasses", IOTester.outputStreamClasses());
		Runnable putConsoleBack = PermanentConsoleStreams
				.redirectConsoleTo(new OwnPrintStream(new ByteArrayOutputStream()));
		try {
			assertUnfollowable(store(OutputStream.class, System.out), OwnPrintStream.class);
			IOTester.installNew(false, 10_000);
			try {
				assertAllowed("overwrite", store(OutputStream.class, System.out));
			} finally {
				IOTester.uninstallCurrent();
			}
		} finally {
			putConsoleBack.run();
		}
	}

	/**
	 * Installs Ares's console capture mirroring to the given stream, checks a store
	 * into the captured standard output, and uninstalls the capture again.
	 *
	 * @param mirror the stream the capture mirrors to
	 * @param check  what to check about the store while the capture is in place
	 */
	private static void whileTheCaptureMirrorsTo(PrintStream mirror, Consumer<Call> check) {
		Runnable putConsoleBack = PermanentConsoleStreams.redirectConsoleTo(mirror);
		try {
			IOTester.installNew(true, 10_000);
			try {
				check.accept(store(OutputStream.class, System.out));
			} finally {
				IOTester.uninstallCurrent();
			}
		} finally {
			putConsoleBack.run();
		}
	}

	/**
	 * A protected file that does not exist is no other name of an existing file, so
	 * writing the existing file stays allowed.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aMissingProtectedFileLeavesOtherFilesAlone(@TempDir Path directory) throws IOException {
		Path other = existing(directory);
		grantEverything();
		set("pathsProtectedFromChange", new String[] { directory.toRealPath().resolve("missing.yaml").toString() });
		assertAllowed("overwrite", writeString(other, "rewritten"));
	}

	/**
	 * A protected file that does not exist yet cannot be created in other letters
	 * or another Unicode form, nor can a missing folder above it be replaced, as
	 * many file systems take these for the same name. Names that differ in more
	 * than that, and an existing file, stay allowed.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void aMissingProtectedFileIsRecognisedInOtherLetters(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		grantEverything();
		set("pathsProtectedFromChange", new String[] { folder.resolve("rules/l\u00e4ter.yaml").toString() });
		for (String name : List.of("rules/l\u00e4ter.yaml", "Rules/L\u00c4TER.YAML", "rules/la\u0308ter.yaml")) {
			assertThat(refusal("overwrite", writeString(directory.resolve(name), "new")).getMessage()).as(name)
					.contains(protectedFile());
		}
		Call delete = method(File.class, "delete", new Class<?>[0], directory.resolve("RULES").toFile());
		assertThat(refusal("delete", delete).getMessage()).contains(protectedFile());
		assertAllowed("create", method(File.class, "mkdir", new Class<?>[0], directory.resolve("RULES").toFile()));
		for (String name : List.of("rules/later.yaml", "rules/l\u00e4ter.yaml/below", "other.yaml")) {
			assertAllowed("overwrite", writeString(directory.resolve(name), "new"));
		}
		Path existing = Files.createDirectories(folder.resolve("RULES")).resolve("other.yaml");
		assertAllowed("overwrite", writeString(Files.writeString(existing, "old"), "new"));
	}

	/**
	 * Where Ares cannot tell whether a file is the protected file under another
	 * name, as the folder holding the protected file may not be searched, the write
	 * is refused.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void aFileThatCannotBeComparedWithTheProtectedFileIsRefused(@TempDir Path directory) throws IOException {
		Path locked = Files.createDirectory(directory.resolve("locked"));
		protectedPolicy(locked);
		Path other = existing(directory);
		grantEverything();
		Set<PosixFilePermission> before = posixPermissions(locked);
		Files.setPosixFilePermissions(locked, Set.of());
		try {
			Assumptions.assumeFalse(Files.exists(locked.resolve("data.txt")),
					"this user can search a folder without permissions");
			assertThat(refusal("overwrite", writeString(other, "rewritten")).getMessage()).contains(protectedFile());
		} finally {
			Files.setPosixFilePermissions(locked, before);
		}
	}

	/**
	 * Reads a folder's POSIX permissions, or skips the test where the file system
	 * has none.
	 *
	 * @param folder the folder
	 * @return its permissions
	 * @throws IOException if they cannot be read
	 */
	private static Set<PosixFilePermission> posixPermissions(Path folder) throws IOException {
		try {
			return Files.getPosixFilePermissions(folder);
		} catch (UnsupportedOperationException unsupported) {
			return Assumptions.abort("this file system has no POSIX permissions: " + unsupported);
		}
	}

	/**
	 * A string that is no valid path is refused by the policy-file protection,
	 * while without a protected file the same call is checked as before.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void anInvalidPathIsRefusedWhilePolicyFilesAreProtected(@TempDir Path directory) throws IOException {
		protectedPolicy(directory);
		grantEverything();
		String invalid = directory.resolve("data.txt") + "\0";
		Call open = constructor(FileOutputStream.class, new Class<?>[] { String.class }, invalid);
		assertThat(refusal("overwrite", open).getMessage())
				.isEqualTo(Messages.localized("security.instrumentation.invalid.path", invalid));
		set("pathsProtectedFromChange", new String[0]);
		assertAllowed("overwrite", open);
	}

	/**
	 * An attribute name is no path, so the policy-file check does not refuse one
	 * that would be an invalid path, while the file the attribute is set on is
	 * still checked.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void anAttributeNameIsNoPathForThePolicyFileCheck(@TempDir Path directory) throws IOException {
		Path policy = protectedPolicy(directory);
		Path other = Files.writeString(directory.resolve("other.txt"), "other");
		grantEverything();
		Class<?>[] types = { Path.class, String.class, Object.class, LinkOption[].class };
		assertAllowed("overwrite", method(Files.class, "setAttribute", types, null, other, "basic:\0name", Boolean.TRUE,
				new LinkOption[0]));
		assertThat(refusal("overwrite", method(Files.class, "setAttribute", types, null, policy, "basic:\0name",
				Boolean.TRUE, new LinkOption[0])).getMessage()).contains(protectedFile());
		UserDefinedFileAttributeView view = Files.getFileAttributeView(other, UserDefinedFileAttributeView.class);
		Assumptions.assumeTrue(view != null, "this file system has no user-defined attributes");
		assertAllowed("overwrite", method(UserDefinedFileAttributeView.class, "write",
				new Class<?>[] { String.class, ByteBuffer.class }, view, "user\0name", ByteBuffer.allocate(0)));
	}

	/**
	 * Only the JDK's own attribute calls have their attribute arguments skipped: a
	 * look-alike {@code write} of other code that takes a path still has that path
	 * checked, and one leading to the protected file is refused.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aLookAlikeAttributeWriteStillHasItsPathChecked(@TempDir Path directory) throws IOException {
		Path policy = protectedPolicy(directory);
		grantEverything();
		Call write = method(OwnAttributeView.class, "write", new Class<?>[] { Path.class, ByteBuffer.class },
				new OwnAttributeView(), policy, ByteBuffer.allocate(0));
		assertThat(refusal("overwrite", write).getMessage()).contains(protectedFile());
	}

	/**
	 * A formatter made without arguments, as every formatted message makes one,
	 * names no file and stays allowed while policy files are protected.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aFormatterWithoutArgumentsStaysAllowed(@TempDir Path directory) throws IOException {
		protectedPolicy(directory);
		grantEverything();
		assertAllowed("overwrite", constructor(Formatter.class, new Class<?>[0]));
	}

	/**
	 * Requires a refusal because Ares cannot follow the given class to its file.
	 *
	 * @param call       the call
	 * @param unfollowed the class the refusal names
	 */
	private void assertUnfollowable(Call call, Class<?> unfollowed) {
		assertThat(refusal("overwrite", call).getMessage()).isEqualTo(
				Messages.localized("security.advice.file.system.unfollowable.destination", unfollowed.getName()));
	}

	/**
	 * A call of {@code Properties.store} into a stream or writer.
	 *
	 * @param type   the parameter type, {@code OutputStream} or {@code Writer}
	 * @param target the stream or writer
	 * @return the call
	 */
	private static Call store(Class<?> type, Object target) {
		return method(Properties.class, "store", new Class<?>[] { type, String.class }, new Properties(), target,
				"comment");
	}

	/**
	 * A call of {@code Files.copy} from a file into a stream.
	 *
	 * @param source the file
	 * @param target the stream
	 * @return the call
	 */
	private static Call copyInto(Path source, OutputStream target) {
		return method(Files.class, "copy", new Class<?>[] { Path.class, OutputStream.class }, null, source, target);
	}

	/** A print stream class outside the JDK, as a build tool's console can be. */
	private static final class OwnPrintStream extends PrintStream {

		/**
		 * Wraps a stream.
		 *
		 * @param wrapped where the bytes go
		 */
		OwnPrintStream(OutputStream wrapped) {
			super(wrapped, true, StandardCharsets.UTF_8);
		}
	}

	/** A stream class of the code under test that passes its bytes on. */
	private static final class OwnStream extends OutputStream {

		/** Where the bytes go. */
		private final OutputStream wrapped;

		/**
		 * Wraps a stream.
		 *
		 * @param wrapped where the bytes go
		 */
		OwnStream(OutputStream wrapped) {
			this.wrapped = wrapped;
		}

		/** {@inheritDoc} */
		@Override
		public void write(int b) throws IOException {
			wrapped.write(b);
		}
	}

	/**
	 * A user-defined attribute view of the code under test with a {@code write}
	 * that takes a path, which only resembles the JDK's.
	 */
	private static final class OwnAttributeView implements UserDefinedFileAttributeView {

		/** {@inheritDoc} */
		@Override
		public String name() {
			return "user";
		}

		/** {@inheritDoc} */
		@Override
		public List<String> list() {
			return List.of();
		}

		/** {@inheritDoc} */
		@Override
		public int size(String name) {
			return 0;
		}

		/** {@inheritDoc} */
		@Override
		public int read(String name, ByteBuffer buffer) {
			return 0;
		}

		/** {@inheritDoc} */
		@Override
		public int write(String name, ByteBuffer buffer) {
			return 0;
		}

		/**
		 * Would write the bytes into the given file.
		 *
		 * @param target the file
		 * @param buffer the bytes
		 * @return the number of bytes
		 */
		public int write(Path target, ByteBuffer buffer) {
			return buffer.remaining();
		}

		/** {@inheritDoc} */
		@Override
		public void delete(String name) {
			throw new UnsupportedOperationException(name);
		}
	}

	/** A writer class of the code under test that passes its characters on. */
	private static final class OwnWriter extends Writer {

		/** Where the characters go. */
		private final Writer wrapped;

		/**
		 * Wraps a writer.
		 *
		 * @param wrapped where the characters go
		 */
		OwnWriter(Writer wrapped) {
			this.wrapped = wrapped;
		}

		/** {@inheritDoc} */
		@Override
		public void write(char[] buffer, int offset, int length) throws IOException {
			wrapped.write(buffer, offset, length);
		}

		/** {@inheritDoc} */
		@Override
		public void flush() throws IOException {
			wrapped.flush();
		}

		/** {@inheritDoc} */
		@Override
		public void close() throws IOException {
			wrapped.close();
		}
	}

	/**
	 * Reading a resource asks the read list for the resource's name as it is
	 * written, through a class and through a class loader. The class loader, which
	 * supervised code can write itself, is never asked where the resource is.
	 */
	@Test
	void aResourceIsComparedByItsNameWithoutAskingItsLoader() {
		UnaskedLoader loader = new UnaskedLoader();
		Class<?> type = java.lang.reflect.Proxy
				.newProxyInstance(loader, new Class<?>[] { Runnable.class }, (proxy, called, arguments) -> null)
				.getClass();
		assertThat(type.getClassLoader()).isSameAs(loader);
		grant(Path.of("data.txt"), "read");
		assertAllowed("read", resource(ClassLoader.class, loader, "data.txt"));
		assertAllowed("read", resource(Class.class, type, "data.txt"));
		assertThat(refusal("read", resource(ClassLoader.class, loader, "other.txt")).getMessage())
				.contains("other.txt");
		assertThat(refusal("read", resource(Class.class, type, "other.txt")).getMessage()).contains("other.txt");
	}

	/**
	 * A read of a class-path resource.
	 *
	 * @param owner    {@link Class} or {@link ClassLoader}
	 * @param receiver the class or class loader asked
	 * @param name     the resource name
	 * @return the call
	 */
	private static Call resource(Class<?> owner, Object receiver, String name) {
		return method(owner, "getResourceAsStream", new Class<?>[] { String.class }, receiver, name);
	}

	/**
	 * Writes a file into a folder and protects it from change.
	 *
	 * @param folder the folder
	 * @return the protected file
	 * @throws IOException if it cannot be written or resolved
	 */
	private Path protectedPolicy(Path folder) throws IOException {
		Path policy = existing(folder);
		set("pathsProtectedFromChange", new String[] { policy.toRealPath().toString() });
		return policy;
	}

	/** Lets every action touch every path. */
	private void grantEverything() {
		for (String action : ACTIONS) {
			set(settingOf(action), new String[] { "*" });
		}
	}

	/**
	 * The reason given for a change to a protected file.
	 *
	 * @return the reason, in the active language
	 */
	private static String protectedFile() {
		return Messages.localized("security.advice.denial.reason.policy.file.protected");
	}

	/**
	 * Sets one advice setting for the backend under test.
	 *
	 * @param name  the setting
	 * @param value its value
	 */
	private void set(String name, Object value) {
		JavaAOPTestCase.setJavaAdviceSettingValue(name, value, "ARCHUNIT", fileSystemMode().name());
	}

	/**
	 * Lists one path for the given actions, as written, so the setter pins it to
	 * its real place as installing a policy does, and leaves the lists of all other
	 * actions empty, so a denial says which list was asked.
	 *
	 * @param path    the listed path
	 * @param actions the actions that may touch it
	 */
	private void grant(Path path, String... actions) {
		List<String> granted = List.of(actions);
		for (String action : ACTIONS) {
			set(settingOf(action), granted.contains(action) ? new String[] { path.toString() } : new String[0]);
		}
	}

	/**
	 * Names the allow-list of one action.
	 *
	 * @param action the action
	 * @return the setting holding its list
	 */
	private static String settingOf(String action) {
		return switch (action) {
		case "read" -> "pathsAllowedToBeRead";
		case "overwrite" -> "pathsAllowedToBeOverwritten";
		case "create" -> "pathsAllowedToBeCreated";
		case "execute" -> "pathsAllowedToBeExecuted";
		default -> "pathsAllowedToBeDeleted";
		};
	}

	/**
	 * Requires the backend under test to let a call through.
	 *
	 * @param action the action the call counts as
	 * @param call   the call
	 */
	private void assertAllowed(String action, Call call) {
		assertThatCode(() -> BaselineAdviceProbe.check(fileSystemMode(), action, call)).doesNotThrowAnyException();
	}

	/**
	 * Requires the backend under test to refuse a call.
	 *
	 * @param action the action the call counts as
	 * @param call   the call
	 * @return the refusal
	 */
	private SecurityException refusal(String action, Call call) {
		return assertThrows(SecurityException.class, () -> BaselineAdviceProbe.check(fileSystemMode(), action, call));
	}

	/**
	 * Requires a file denial that names the action and the file and gives the
	 * reason.
	 *
	 * @param action the action the call counts as
	 * @param call   the call
	 * @param named  the action the message names
	 * @param target the file the message names
	 * @param reason the reason the message gives
	 */
	private void assertDenied(String action, Call call, String named, Path target, String reason) {
		assertDeniedBy(fileSystemMode(), action, call, named, target, reason);
	}

	/**
	 * Requires the given backend to refuse a call with a file denial that names the
	 * action and the file and gives the reason.
	 *
	 * @param mode   the backend
	 * @param action the action the call counts as
	 * @param call   the call
	 * @param named  the action the message names
	 * @param target the file the message names
	 * @param reason the reason the message gives
	 */
	private static void assertDeniedBy(AOPMode mode, String action, Call call, String named, Path target,
			String reason) {
		String message = assertThrows(SecurityException.class, () -> BaselineAdviceProbe.check(mode, action, call))
				.getMessage();
		String[] parts = deniedAction(named, target);
		assertThat(message).contains(parts[1]).contains(parts[2]).contains(reason);
	}

	/**
	 * The file denial in the active language, cut where the caller, the call and
	 * the reason go. Between them the two middle parts hold the action and the
	 * file, in whatever order the language puts them. A file of the project is
	 * named relative to the project folder.
	 *
	 * @param named  the action
	 * @param target the file
	 * @return the parts of the message
	 */
	private static String[] deniedAction(String named, Path target) {
		Path project = Path.of("").toAbsolutePath();
		Path file = target.toAbsolutePath().normalize();
		Path shown = file.startsWith(project) ? project.relativize(file) : file;
		return Messages.localized("security.advice.illegal.file.execution", MARKER,
				Messages.localized("security.advice.action." + named), shown, MARKER, MARKER).split(MARKER, -1);
	}

	/**
	 * The reason given when the policy lists files but none for this action.
	 *
	 * @param asked the action whose list is empty
	 * @return the reason, in the active language
	 */
	private static String missingRule(String asked) {
		return Messages.localized("security.advice.denial.reason.no.action.rule.file",
				Messages.localized("security.advice.action." + asked));
	}

	/**
	 * The reason given when the action's list does not cover the file.
	 *
	 * @return the reason, in the active language
	 */
	private static String notListed() {
		return Messages.localized("security.advice.denial.reason.target.not.allowed.file");
	}

	/**
	 * Writes a file into a folder.
	 *
	 * @param folder the folder
	 * @return the file
	 * @throws IOException if it cannot be written
	 */
	private static Path existing(Path folder) throws IOException {
		return Files.writeString(folder.resolve("data.txt"), "data");
	}

	/**
	 * Creates a symbolic link, or skips the test where links cannot be made. A
	 * refusal by Ares is no missing support and fails the test.
	 *
	 * @param link   where the link goes
	 * @param target what it leads to
	 * @return the link
	 */
	private static Path link(Path link, Path target) {
		try {
			return Files.createSymbolicLink(link, target);
		} catch (IOException | UnsupportedOperationException unsupported) {
			return Assumptions.abort("symbolic links cannot be created here: " + unsupported);
		}
	}

	/**
	 * A call of a method.
	 *
	 * @param owner     the class declaring it
	 * @param name      its name
	 * @param types     its parameter types
	 * @param instance  the receiver, or {@code null}
	 * @param arguments the arguments
	 * @return the call
	 */
	private static Call method(Class<?> owner, String name, Class<?>[] types, Object instance, Object... arguments) {
		String signature = Arrays.stream(types).map(Class::getName).collect(Collectors.joining(",", "(", ")"));
		return new Call(owner, name, signature, types, arguments, instance);
	}

	/**
	 * A call of a constructor, handed over the way the constructor advice does:
	 * without a receiver and without a signature.
	 *
	 * @param owner     the class
	 * @param types     the parameter types
	 * @param arguments the arguments
	 * @return the call
	 */
	private static Call constructor(Class<?> owner, Class<?>[] types, Object... arguments) {
		return new Call(owner, "<init>", "", types, arguments, null);
	}

	/**
	 * A read of whatever one argument names.
	 *
	 * @param type     the parameter type
	 * @param argument the argument
	 * @return the call
	 */
	private static Call read(Class<?> type, Object argument) {
		return method(Files.class, "readAllBytes", new Class<?>[] { type }, null, new Object[] { argument });
	}

	/**
	 * A call of {@code Files.newOutputStream} with the given options.
	 *
	 * @param path    the file
	 * @param options the options
	 * @return the call
	 */
	private static Call open(Path path, OpenOption... options) {
		return method(Files.class, "newOutputStream", new Class<?>[] { Path.class, OpenOption[].class }, null, path,
				options);
	}

	/**
	 * A call of {@code Files.newByteChannel} with the given options.
	 *
	 * @param path    the file
	 * @param options the options
	 * @return the call
	 */
	private static Call byteChannel(Path path, OpenOption... options) {
		return method(Files.class, "newByteChannel", new Class<?>[] { Path.class, OpenOption[].class }, null, path,
				options);
	}

	/**
	 * Stands in for a secure directory stream, since not every system has one.
	 *
	 * @return the stand-in
	 */
	private static Object secureDirectoryStream() {
		return Proxy.newProxyInstance(FileSystemContract.class.getClassLoader(),
				new Class<?>[] { SecureDirectoryStream.class }, (proxy, called, arguments) -> null);
	}

	/**
	 * A call that takes a file's attribute view from a secure directory stream.
	 *
	 * @param file    the file, as given to the stream
	 * @param options whether to follow links
	 * @return the call
	 */
	private static Call attributeView(Path file, LinkOption... options) {
		return method(SecureDirectoryStream.class, "getFileAttributeView",
				new Class<?>[] { Object.class, Class.class, LinkOption[].class }, secureDirectoryStream(), file,
				BasicFileAttributeView.class, options);
	}

	/**
	 * The calls that take a file's attribute view: from {@code Files}, from the
	 * file's provider and from a secure directory stream.
	 *
	 * @param file    the file
	 * @param options whether to follow links
	 * @return the calls
	 */
	private static List<Call> attributeViews(Path file, LinkOption... options) {
		Class<?>[] types = { Path.class, Class.class, LinkOption[].class };
		return List.of(
				method(Files.class, "getFileAttributeView", types, null, file, BasicFileAttributeView.class, options),
				method(FileSystemProvider.class, "getFileAttributeView", types, file.getFileSystem().provider(), file,
						BasicFileAttributeView.class, options),
				attributeView(file, options));
	}

	/**
	 * A call that takes the attribute view of the folder a secure directory stream
	 * has open.
	 *
	 * @return the call
	 */
	private static Call attributeView() {
		return method(SecureDirectoryStream.class, "getFileAttributeView", new Class<?>[] { Class.class },
				secureDirectoryStream(), BasicFileAttributeView.class);
	}

	/**
	 * A call of {@code FileChannel.map} on an open channel.
	 *
	 * @param channel the channel
	 * @param mode    the mapping mode
	 * @return the call
	 */
	private static Call map(FileChannel channel, MapMode mode) {
		return method(FileChannel.class, "map", new Class<?>[] { MapMode.class, long.class, long.class }, channel, mode,
				0L, 1L);
	}

	/**
	 * A call of the {@code RandomAccessFile} constructor.
	 *
	 * @param path the file
	 * @param mode the mode
	 * @return the call
	 */
	private static Call randomAccess(Path path, String mode) {
		return constructor(RandomAccessFile.class, new Class<?>[] { String.class, String.class }, path.toString(),
				mode);
	}

	/**
	 * A call of a stream or writer constructor with an append flag.
	 *
	 * @param writer whether to use {@code FileWriter} instead of
	 *               {@code FileOutputStream}
	 * @param path   the file
	 * @param append the append flag
	 * @return the call
	 */
	private static Call appending(boolean writer, Path path, boolean append) {
		return writer
				? constructor(FileWriter.class, new Class<?>[] { String.class, boolean.class }, path.toString(), append)
				: constructor(FileOutputStream.class, new Class<?>[] { File.class, boolean.class }, path.toFile(),
						append);
	}

	/**
	 * A call of {@code Files.writeString} with the given text.
	 *
	 * @param path the file
	 * @param text the text
	 * @return the call
	 */
	private static Call writeString(Path path, String text) {
		return method(Files.class, "writeString", new Class<?>[] { Path.class, CharSequence.class, OpenOption[].class },
				null, path, text, new OpenOption[0]);
	}

	/**
	 * A call of {@code Files.createFile}.
	 *
	 * @param path the file
	 * @return the call
	 */
	private static Call createFile(Path path) {
		return method(Files.class, "createFile", new Class<?>[] { Path.class, FileAttribute[].class }, null, path,
				new FileAttribute<?>[0]);
	}

	/**
	 * Names the class that holds the file helpers of the backend under test.
	 *
	 * @return the helper class
	 */
	private Class<?> fileHelpers() {
		return fileSystemMode() == AOPMode.ASPECTJ ? JavaAspectJFileSystemAdviceDefinitions.class
				: JavaInstrumentationAdviceFileSystemToolbox.class;
	}

	/**
	 * Calls a hidden file helper of the backend under test.
	 *
	 * @param name      the helper
	 * @param types     its parameter types
	 * @param arguments the arguments
	 * @param <T>       the type of the result
	 * @return the result
	 */
	private <T> T fileHelper(String name, Class<?>[] types, Object... arguments) {
		return AdviceSettings.call(fileHelpers(), name, types, arguments);
	}

	/**
	 * Names the backend's own type describing a file to check.
	 *
	 * @return the type
	 * @throws ClassNotFoundException if the type is missing
	 */
	private Class<?> fileTargetType() throws ClassNotFoundException {
		return Class.forName(fileHelpers().getPackageName() + ".FileTarget", false, fileHelpers().getClassLoader());
	}

	/**
	 * A refusal names a file inside the project folder relative to it, so it does
	 * not show where the build machine keeps the project. Everything else is shown
	 * as it is, also a way out of the project folder.
	 *
	 * @param outside a folder outside the project
	 */
	@Test
	void aRefusalShowsPathsInsideTheProjectRelativeToIt(@TempDir Path outside) {
		Path project = Path.of("").toAbsolutePath();
		String inside = Path.of("data", "secret.txt").toString();
		assertThat(shown(project.resolve(inside).toString())).isEqualTo(inside);
		assertThat(shown(project.toString())).isEqualTo(".");
		String wayOut = project.resolve("..").resolve("secret.txt").toString();
		String sibling = project.resolveSibling(project.getFileName() + "-other").toString();
		String noPath = project + "\0secret.txt";
		String behindALink = project.resolve("link").resolve("..").resolve("secret.txt").toString();
		for (String unchanged : List.of(outside.toString(), wayOut, behindALink, sibling, noPath, "secret.txt", "")) {
			assertThat(shown(unchanged)).isEqualTo(unchanged);
		}
		assertThat(shown(null)).isNull();
	}

	/**
	 * A refused file inside the project is named without the project folder, while
	 * the refusal still keeps its full path for the entry it can suggest.
	 *
	 * @throws ReflectiveOperationException if the refusal keeps no target
	 */
	@Test
	void aRefusedProjectFileIsNamedWithoutTheProjectFolder() throws ReflectiveOperationException {
		Path file = Path.of("pom.xml").toAbsolutePath();
		SecurityException refused = refusal("read", read(Path.class, file));
		assertThat(refused.getMessage()).contains(" pom.xml ").doesNotContain(file.toString());
		assertThat(refused.getClass().getMethod("target").invoke(refused)).isEqualTo(file.toString());
	}

	/**
	 * Asks the backend how a refusal shows a path.
	 *
	 * @param path the path, or null
	 * @return the text for the message
	 */
	private String shown(String path) {
		return AdviceSettings.call(fileHelpers().getSuperclass(), "shownPath", new Class<?>[] { String.class }, path);
	}

	/**
	 * Asks the backend whether a path is refused under a list.
	 *
	 * @param path    the path, or null for a target without one
	 * @param allowed the allowed paths
	 * @return whether it is refused
	 * @throws ReflectiveOperationException if the target type is missing
	 */
	private boolean pathForbidden(Path path, String[] allowed) throws ReflectiveOperationException {
		Constructor<?> constructor = fileTargetType().getDeclaredConstructor(Path.class);
		constructor.setAccessible(true);
		return fileHelper("checkIfPathIsForbidden", new Class<?>[] { fileTargetType(), String[].class },
				constructor.newInstance(path), allowed);
	}

	/**
	 * Turns a value into the path the backend checks.
	 *
	 * @param value the value
	 * @return the path, or null if the value names no local file
	 */
	private Path pathOf(Object value) {
		return fileHelper("variableToPath", new Class<?>[] { Object.class, boolean.class }, value, true);
	}

	/**
	 * Creates a link that points to a file that does not exist, or skips the test
	 * where this system cannot create links.
	 *
	 * @param directory the folder to create the link in
	 * @return the link
	 */
	private static Path danglingLink(Path directory) {
		try {
			return Files.createSymbolicLink(directory.resolve("dangling"), directory.resolve("missing"));
		} catch (IOException | UnsupportedOperationException unsupported) {
			Assumptions.abort("this system cannot create a symbolic link: " + unsupported);
			return null;
		}
	}

	/**
	 * A name below a link whose target is missing has no real place, so it is
	 * refused even inside an allowed folder. The link itself is judged where its
	 * target would be made, and a missing file in a real folder by where it lies.
	 *
	 * @param directory the test folder
	 * @throws IOException                  if the folder cannot be resolved
	 * @throws ReflectiveOperationException if the target type is missing
	 */
	@Test
	void aPathBelowALinkThatPointsNowhereIsRefused(@TempDir Path directory)
			throws IOException, ReflectiveOperationException {
		Path folder = directory.toRealPath();
		Path link = danglingLink(folder);
		String[] allowed = new String[] { folder.toString() };
		assertThat(pathForbidden(link, allowed)).isFalse();
		assertThat(pathForbidden(link, new String[] { folder.resolve("other").toString() })).isTrue();
		assertThat(pathForbidden(link.resolve("child"), allowed)).isTrue();
		assertThat(pathForbidden(folder.resolve("missing-file"), allowed)).isFalse();
		assertThat(pathForbidden(folder.resolve("missing-file"), new String[] { folder.resolve("other").toString() }))
				.isTrue();
	}

	/**
	 * A link in an allowed folder whose missing target lies outside it is judged
	 * where the target lies, as writing through it would create a file there. One
	 * that leads out by a {@code ..} is refused under every list, as is a path
	 * below either.
	 *
	 * @param directory the test folder
	 * @throws IOException                  if the folders cannot be made
	 * @throws ReflectiveOperationException if the target type is missing
	 */
	@Test
	void aDanglingLinkLeadingOutIsJudgedWhereItLeads(@TempDir Path directory)
			throws IOException, ReflectiveOperationException {
		Path folder = directory.toRealPath();
		Path allowed = Files.createDirectories(folder.resolve("allowed"));
		Path outside = Files.createDirectories(folder.resolve("outside"));
		Path absolute = link(allowed.resolve("absolute"), outside.resolve("missing.txt"));
		Path relative = link(allowed.resolve("relative"), Path.of("..", "outside", "missing.txt"));
		String[] allowList = new String[] { allowed.toString() };
		String[] outsideList = new String[] { outside.toString() };
		for (Path dangling : new Path[] { absolute, relative }) {
			assertThat(pathForbidden(dangling, allowList)).isTrue();
			assertThat(pathForbidden(dangling.resolve("child"), allowList)).isTrue();
			assertThat(pathForbidden(dangling.resolve("child"), outsideList)).isTrue();
		}
		assertThat(pathForbidden(absolute, outsideList)).isFalse();
		assertThat(pathForbidden(relative, outsideList)).isTrue();
	}

	/**
	 * A loop of links leads nowhere, so a path through it is refused under every
	 * list, as where it leads cannot be told.
	 *
	 * @param directory the test folder
	 * @throws IOException                  if the folder cannot be resolved
	 * @throws ReflectiveOperationException if the target type is missing
	 */
	@Test
	void aLoopOfLinksIsRefused(@TempDir Path directory) throws IOException, ReflectiveOperationException {
		Path folder = directory.toRealPath();
		Path first = link(folder.resolve("first"), folder.resolve("second"));
		link(folder.resolve("second"), first);
		String[] allowed = new String[] { folder.toString() };
		assertThat(pathForbidden(first, allowed)).isTrue();
		assertThat(pathForbidden(first.resolve("child"), allowed)).isTrue();
	}

	/**
	 * A {@code ..} after a linked folder is applied after the link, as the
	 * operating system applies it, so a path that reads as inside an allowed folder
	 * but lies outside it is refused, existing or not; a {@code ..} after a missing
	 * name is refused. Skipped where the system applies {@code ..} first.
	 *
	 * @param directory the test folder
	 * @throws IOException                  if a folder cannot be made
	 * @throws ReflectiveOperationException if the target type is missing
	 */
	@Test
	void aParentStepAfterALinkedFolderIsAppliedAfterTheLink(@TempDir Path directory)
			throws IOException, ReflectiveOperationException {
		Path folder = directory.toRealPath();
		Path deep = Files.createDirectories(folder.resolve("outside/deep"));
		Files.writeString(folder.resolve("outside/secret"), "secret");
		Path allowed = Files.createDirectory(folder.resolve("allowed"));
		try {
			Files.createSymbolicLink(allowed.resolve("pivot"), deep);
		} catch (IOException | UnsupportedOperationException unsupported) {
			Assumptions.abort("this system cannot create a symbolic link: " + unsupported);
		}
		Assumptions.assumeTrue(Files.isDirectory(allowed.resolve("pivot/../deep")),
				"this system applies .. before it follows a link");
		String[] granted = new String[] { allowed.toString() };
		assertThat(pathForbidden(allowed.resolve("pivot/../secret"), granted)).isTrue();
		assertThat(pathForbidden(allowed.resolve("pivot/../new"), granted)).isTrue();
		assertThat(pathForbidden(allowed.resolve("missing/../new"), granted)).isTrue();
		assertThat(pathForbidden(allowed.resolve("pivot/new"), new String[] { deep.toString() })).isFalse();
		assertThat(pathForbidden(allowed.resolve("new"), granted)).isFalse();
	}

	/**
	 * A listed link whose target is missing is dropped when it is pinned, so it
	 * allows nothing, now or once its target appears; another entry of the list
	 * still counts.
	 *
	 * @param directory the test folder
	 * @throws IOException                  if the folder cannot be resolved
	 * @throws ReflectiveOperationException if the target type is missing
	 */
	@Test
	void aListedDanglingLinkAllowsNothing(@TempDir Path directory) throws IOException, ReflectiveOperationException {
		Path folder = directory.toRealPath();
		Path link = danglingLink(folder);
		Path other = Files.createDirectory(folder.resolve("other"));
		String[] pinned = JavaAOPTestCaseSettings.pinnedPaths(new String[] { link.toString(), other.toString() });
		assertThat(pinned).containsExactly(other.toString());
		assertThat(pathForbidden(link.resolve("child"), pinned)).isTrue();
		assertThat(pathForbidden(other.resolve("child"), pinned)).isFalse();
		Files.createDirectory(folder.resolve("missing"));
		assertThat(JavaAOPTestCaseSettings.pinnedPaths(new String[] { link.toString() })).isEmpty();
	}

	/**
	 * A {@code ..} right after a link leads to the folder above the link's target,
	 * so a path through it is judged there, for files that exist and files that do
	 * not yet, also when deciding whether it lies in a trusted folder. Skips where
	 * {@code ..} is applied before links, as on Windows.
	 *
	 * @param directory the test folder
	 * @throws IOException                  if the test files cannot be written
	 * @throws ReflectiveOperationException if the target type is missing
	 */
	@Test
	void aParentStepAfterALinkIsJudgedWhereItLeads(@TempDir Path directory)
			throws IOException, ReflectiveOperationException {
		Path folder = directory.toRealPath();
		Path allowed = Files.createDirectories(folder.resolve("allowed"));
		Path target = Files.createDirectories(folder.resolve("outside").resolve("target"));
		Files.writeString(folder.resolve("outside").resolve("secret.txt"), "secret");
		Path link = link(allowed.resolve("link"), target);
		Assumptions.assumeTrue(Files.isRegularFile(link.resolve("..").resolve("secret.txt")),
				"this system applies .. before it follows a link");
		String[] allowList = new String[] { allowed.toString() };
		assertThat(pathForbidden(link.resolve("..").resolve("secret.txt"), allowList)).isTrue();
		assertThat(pathForbidden(link.resolve("..").resolve("missing.txt"), allowList)).isTrue();
		assertThat(pathForbidden(allowed.resolve("link").resolve("..").resolve("link"), allowList)).isTrue();
		Class<?>[] types = new Class<?>[] { String.class, String.class };
		assertThat((Boolean) fileHelper("isPathWithin", types, link.resolve("..").resolve("secret.txt").toString(),
				allowed.toString())).isFalse();
		assertThat((Boolean) fileHelper("isPathWithin", types, target.resolve("..").resolve("secret.txt").toString(),
				folder.resolve("outside").toString())).isTrue();
	}

	/**
	 * An empty entry in the list is skipped, and a target without a path is never
	 * refused.
	 *
	 * @param directory the test folder
	 * @throws IOException                  if the test file cannot be written
	 * @throws ReflectiveOperationException if the target type is missing
	 */
	@Test
	void anEmptyListEntryIsSkipped(@TempDir Path directory) throws IOException, ReflectiveOperationException {
		Path file = existing(directory);
		String granted = directory.toRealPath().toString();
		assertThat(pathForbidden(file, new String[] { null, granted })).isFalse();
		assertThat(pathForbidden(file, new String[] { null })).isTrue();
		assertThat(pathForbidden(null, new String[] { granted })).isFalse();
		assertThat(pathForbidden(file, null)).isTrue();
	}

	/**
	 * Only values that name a local file become a path, made absolute, so on
	 * Windows it gains the current drive: no value, a web address and an unreadable
	 * path name do not.
	 *
	 * @throws IOException if an address cannot be built
	 */
	@Test
	void onlyLocalFilesBecomePaths() throws IOException {
		assertThat(pathOf(null)).isNull();
		assertThat(pathOf(URI.create("https://example.org/data.txt"))).isNull();
		assertThat(pathOf(URI.create("https://example.org/data.txt").toURL())).isNull();
		assertThat(pathOf(new URL("file:/a b/c.txt"))).isEqualTo(Path.of("/a b/c.txt").toAbsolutePath());
		assertThat(pathOf("bad\u0000name")).isNull();
		assertThat(pathOf(42)).isNull();
		assertThat(pathOf(URI.create("file:///tmp/data.txt")))
				.isEqualTo(Path.of(URI.create("file:///tmp/data.txt")).toAbsolutePath());
	}

	/**
	 * Nothing, bytes and lists without a refused path name no refused path, while a
	 * list or array holding one names it.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void onlyARefusedEntryIsNamed(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		String[] none = new String[] { directory.toRealPath().resolve("other").toString() };
		String[] all = new String[] { directory.toRealPath().toString() };
		Class<?>[] types = new Class<?>[] { Object.class, String[].class, boolean.class };
		assertThat((String) fileHelper("extractViolationPath", types, null, none, true)).isNull();
		assertThat((String) fileHelper("extractViolationPath", types, new byte[] { 1 }, none, true)).isNull();
		assertThat((String) fileHelper("extractViolationPath", types, new Byte[] { 1 }, none, true)).isNull();
		assertThat((String) fileHelper("extractViolationPath", types, new Object[] { file }, all, true)).isNull();
		assertThat((String) fileHelper("extractViolationPath", types, List.of(file), all, true)).isNull();
		assertThat((String) fileHelper("extractViolationPath", types, List.of(file), none, true))
				.isEqualTo(file.toString());
		assertThat((Boolean) fileHelper("analyseViolation", types, new Byte[] { 1 }, none, true)).isFalse();
		assertThat((Boolean) fileHelper("analyseViolation", types, List.of(file), all, true)).isFalse();
	}

	/**
	 * A writer or stream constructor stands for opening its file for writing,
	 * whatever its append flag says, and the constructor of another class keeps the
	 * action of the call.
	 */
	@Test
	void aWriteConstructorOpensForWritingWhateverItsFlag() {
		Map.Entry<String, Boolean> write = Map.entry("write", true);
		assertThat(constructorChecks("java.io.FileWriter", null)).containsExactly(write);
		assertThat(constructorChecks("java.io.FileWriter", new Object[] { "f", true, false })).containsExactly(write);
		assertThat(constructorChecks("java.io.FileOutputStream", new Object[] { "f", false, true }))
				.containsExactly(write);
		assertThat(constructorChecks("java.io.FileWriter", new Object[] { "f" })).containsExactly(write);
		assertThat(constructorChecks("java.io.Reader", new Object[] { false }))
				.containsExactly(Map.entry("read", false));
	}

	/**
	 * Asks the backend which checks a constructor call stands for, seen by the read
	 * advice.
	 *
	 * @param owner     the class of the constructor
	 * @param arguments the constructor arguments
	 * @return each action with whether a missing path is checked
	 */
	private List<Map.Entry<String, Boolean>> constructorChecks(String owner, Object[] arguments) {
		return fileHelper("deriveActionChecks", DERIVE_ACTION_CHECKS, "read", owner, "<init>", arguments, new String[0],
				null);
	}

	/** Missing arguments and options other than replacing hold no replace flag. */
	@Test
	void onlyAReplaceOptionCountsAsReplacing() {
		Class<?>[] many = new Class<?>[] { Object[].class };
		Class<?>[] one = new Class<?>[] { Object.class };
		assertThat((Boolean) fileHelper("hasReplaceExisting", many, (Object) null)).isFalse();
		assertThat((Boolean) fileHelper("hasReplaceExisting", many, (Object) new Object[] { "a", null })).isFalse();
		assertThat((Boolean) fileHelper("containsReplaceExisting", one, (Object) null)).isFalse();
		assertThat((Boolean) fileHelper("containsReplaceExisting", one,
				(Object) new CopyOption[] { StandardCopyOption.ATOMIC_MOVE })).isFalse();
		assertThat((Boolean) fileHelper("hasReplaceExisting", many,
				(Object) new Object[] { new CopyOption[] { StandardCopyOption.REPLACE_EXISTING } })).isTrue();
	}

	/** Picking an argument outside the call gives no argument at all. */
	@Test
	void anArgumentOutsideTheCallIsNotPicked() {
		Class<?>[] types = new Class<?>[] { Object[].class, int.class };
		assertThat((Object[]) fileHelper("isolateParameter", types, null, 0)).isEmpty();
		assertThat((Object[]) fileHelper("isolateParameter", types, new Object[] { "a" }, 1)).isEmpty();
		assertThat((Object[]) fileHelper("isolateParameter", types, new Object[] { "a" }, 0)).containsExactly("a");
	}

	/**
	 * Missing arguments give no options and no mapping mode. Only a parameter
	 * declared as an option array is read, and an option that is not a standard
	 * open option is left out.
	 */
	@Test
	void onlyStandardOpenOptionsAreCollected() {
		Class<?>[] many = new Class<?>[] { Object[].class };
		assertThat(options(null, "write")).isEmpty();
		assertThat((MapMode) fileHelper("extractMapMode", many, (Object) null)).isNull();
		assertThat(options(
				new Object[] { null, StandardOpenOption.READ,
						new OpenOption[] { LinkOption.NOFOLLOW_LINKS, StandardOpenOption.APPEND } },
				"write", "java.lang.Object", "java.nio.file.StandardOpenOption", OPTION_ARRAY))
						.containsExactly(StandardOpenOption.APPEND);
	}

	/**
	 * The text of {@code Files.write} is never read for options, so an option put
	 * among the lines does not make the call a create, and lines the code made are
	 * not walked inside the check, not even through a JDK wrapper.
	 */
	@Test
	void theLinesOfAWriteAreNoOptions() {
		Object[] arguments = { Path.of("x"), List.of(StandardOpenOption.CREATE_NEW),
				new OpenOption[] { StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING } };
		assertThat(options(arguments, "write", "java.nio.file.Path", "java.lang.Iterable", OPTION_ARRAY))
				.containsExactlyInAnyOrder(StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
		Object[] wrapped = { Path.of("x"), java.util.Collections.unmodifiableCollection(new UnwalkableCollection()),
				new OpenOption[0] };
		assertThatCode(() -> options(wrapped, "write", "java.nio.file.Path", "java.lang.Iterable", OPTION_ARRAY))
				.doesNotThrowAnyException();
	}

	/**
	 * The option set of an opening is read from the copy Ares makes, a plain
	 * {@code HashSet} or an {@code EnumSet}, by its own elements only. Any other
	 * set is refused rather than read as no options.
	 */
	@Test
	void anOptionSetIsReadOnlyFromTheCopy() {
		java.util.HashSet<Object> copy = new java.util.HashSet<>(
				List.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE, new UnwalkableCollection()));
		assertThat(options(new Object[] { Path.of("x"), copy, new FileAttribute<?>[0] }, "newByteChannel",
				OPTION_SET_OPENING)).containsExactlyInAnyOrder(StandardOpenOption.WRITE, StandardOpenOption.CREATE);
		assertThat(options(new Object[] { Path.of("x"), EnumSet.of(StandardOpenOption.READ), null }, "open",
				OPTION_SET_OPENING)).containsExactly(StandardOpenOption.READ);
		assertThat(options(new Object[] { Path.of("x"), null, null }, "newFileChannel", OPTION_SET_OPENING)).isEmpty();
		Object[] own = { Path.of("x"), new java.util.LinkedHashSet<>(List.of(StandardOpenOption.READ)), null };
		assertThrows(SecurityException.class, () -> options(own, "newByteChannel", OPTION_SET_OPENING));
		Object[] other = { Path.of("x"), new java.util.LinkedHashSet<>(List.of(StandardOpenOption.WRITE)) };
		assertThat(options(other, "setPosixFilePermissions", "java.nio.file.Path", "java.util.Set")).isEmpty();
	}

	/**
	 * Asks the backend for the standard options of a call.
	 *
	 * @param arguments  the call arguments
	 * @param methodName the called method
	 * @param types      the declared parameter types, as the JVM names them
	 * @return the options found
	 */
	@SuppressWarnings("unchecked")
	private Set<Object> options(Object[] arguments, String methodName, String... types) {
		return fileHelper("extractStandardOpenOptions", new Class<?>[] { Object[].class, String.class, String[].class },
				arguments, methodName, types);
	}

	/**
	 * Delete-on-close adds a delete check to opening a file, beside the read or
	 * overwrite check the other options ask for.
	 */
	@Test
	void deleteOnCloseAddsADeleteCheck() {
		String[] parameterTypes = { "java.nio.file.Path", OPTION_ARRAY };
		List<Map.Entry<String, Boolean>> read = fileHelper("deriveActionChecks", DERIVE_ACTION_CHECKS, "read",
				"java.nio.file.Files", "newByteChannel",
				new Object[] { Path.of("x"), new OpenOption[] { StandardOpenOption.DELETE_ON_CLOSE } }, parameterTypes,
				null);
		assertThat(read).containsExactly(Map.entry("delete", false), Map.entry("read", false));
		List<Map.Entry<String, Boolean>> write = fileHelper("deriveActionChecks", DERIVE_ACTION_CHECKS, "read",
				"java.nio.file.Files", "newByteChannel",
				new Object[] { Path.of("x"),
						new OpenOption[] { StandardOpenOption.WRITE, StandardOpenOption.DELETE_ON_CLOSE } },
				parameterTypes, null);
		assertThat(write).containsExactly(Map.entry("delete", false), Map.entry("overwrite", false));
	}

	/**
	 * A file of the running JDK may be read without a rule, through the object that
	 * names it, but not overwritten.
	 *
	 * @param directory the test folder
	 */
	@Test
	void aJdkFileMayOnlyBeRead(@TempDir Path directory) {
		File release = Path.of(System.getProperty("java.home"), "release").toFile();
		Assumptions.assumeTrue(release.isFile(), "this JDK has no release file");
		grant(directory, "read", "overwrite");
		assertAllowed("read", method(File.class, "length", new Class<?>[0], release));
		assertThrows(SecurityException.class, () -> BaselineAdviceProbe.check(fileSystemMode(), "overwrite",
				method(File.class, "setLastModified", new Class<?>[] { long.class }, release, 0L)));
	}

	/**
	 * An archive in the local Maven repository may be read without a rule, through
	 * the object that names it, as the build reads its libraries.
	 *
	 * @param directory the test folder
	 * @throws URISyntaxException if the location of the library cannot be read
	 */
	@Test
	void aLibraryArchiveMayBeRead(@TempDir Path directory) throws URISyntaxException {
		File library = new File(Test.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		Path repository = Path.of(System.getProperty("user.home"), ".m2", "repository");
		Assumptions.assumeTrue(library.getName().endsWith(".jar") && library.toPath().startsWith(repository),
				"the test library does not come from the local Maven repository");
		grant(directory, "read");
		assertAllowed("read", method(File.class, "length", new Class<?>[0], library));
	}

	/**
	 * Moving data between channels counts as reading the source or overwriting the
	 * target: {@code transferTo} is checked for both, {@code transferFrom} for
	 * overwriting alone. Any other action on such a call is refused.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written or opened
	 */
	@Test
	void aChannelTransferUnderAnotherActionIsRefused(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		grant(directory, ACTIONS);
		try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
			Call transferTo = method(FileChannel.class, "transferTo",
					new Class<?>[] { long.class, long.class, WritableByteChannel.class }, channel, 0L, 1L, channel);
			Call transferFrom = method(FileChannel.class, "transferFrom",
					new Class<?>[] { ReadableByteChannel.class, long.class, long.class }, channel, channel, 0L, 1L);
			assertAllowed("read", transferTo);
			assertAllowed("overwrite", transferTo);
			assertAllowed("overwrite", transferFrom);
			assertThat(refusal("create", transferTo)).hasMessageContaining("create");
			assertThat(refusal("read", transferFrom)).hasMessageContaining("read");
		}
	}

	/**
	 * The channel {@code transferTo} writes to counts as overwritten: one on a file
	 * in the listed folder is allowed, one on a file outside it is refused. A
	 * channel that is no file, as a pipe or one into memory, is allowed, and so is
	 * one on a file descriptor, whose file the lists cannot tell.
	 *
	 * @param directory the listed folder
	 * @param outside   a folder no rule lists
	 * @throws IOException if the test files cannot be written or opened
	 */
	@Test
	void theTargetOfAChannelTransferIsCheckedAsOverwritten(@TempDir Path directory, @TempDir Path outside)
			throws IOException {
		Path source = existing(directory);
		Path inside = Files.writeString(directory.resolve("inside.txt"), "inside");
		Path forbidden = Files.writeString(outside.resolve("forbidden.txt"), "forbidden");
		grant(directory, ACTIONS);
		Pipe pipe = Pipe.open();
		try (Pipe.SinkChannel sink = pipe.sink();
				Pipe.SourceChannel unused = pipe.source();
				FileChannel reading = FileChannel.open(source, StandardOpenOption.READ);
				FileChannel allowed = FileChannel.open(inside, StandardOpenOption.WRITE);
				FileChannel refused = FileChannel.open(forbidden, StandardOpenOption.WRITE);
				RandomAccessFile file = new RandomAccessFile(inside.toFile(), "rw");
				FileOutputStream byDescriptor = new FileOutputStream(file.getFD());
				FileChannel unknown = byDescriptor.getChannel()) {
			Class<?>[] types = { long.class, long.class, WritableByteChannel.class };
			assertAllowed("overwrite", method(FileChannel.class, "transferTo", types, reading, 0L, 1L, allowed));
			for (WritableByteChannel unnamed : List.of(sink, Channels.newChannel(new ByteArrayOutputStream()),
					unknown)) {
				assertAllowed("overwrite", method(FileChannel.class, "transferTo", types, reading, 0L, 1L, unnamed));
			}
			assertThat(refusal("overwrite", method(FileChannel.class, "transferTo", types, reading, 0L, 1L, refused)))
					.hasMessageContaining("forbidden.txt");
		}
	}

	/**
	 * While a policy file is protected, {@code transferTo} into a channel around a
	 * stream is followed to its file: one that leads to the protected file is
	 * refused, a pipe and one into memory are allowed.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written or opened
	 */
	@Test
	void aTransferIntoAWrappedStreamIsFollowedToItsFile(@TempDir Path directory) throws IOException {
		Path policy = protectedPolicy(directory);
		Path source = Files.writeString(directory.resolve("source.txt"), "source");
		grantEverything();
		Class<?>[] types = { long.class, long.class, WritableByteChannel.class };
		Pipe pipe = Pipe.open();
		try (Pipe.SinkChannel sink = pipe.sink();
				Pipe.SourceChannel unused = pipe.source();
				FileChannel reading = FileChannel.open(source, StandardOpenOption.READ);
				OutputStream onPolicy = new BufferedOutputStream(new FileOutputStream(policy.toFile(), true))) {
			for (WritableByteChannel noFile : List.of(sink, Channels.newChannel(new ByteArrayOutputStream()))) {
				assertAllowed("overwrite", method(FileChannel.class, "transferTo", types, reading, 0L, 1L, noFile));
			}
			Call intoPolicy = method(FileChannel.class, "transferTo", types, reading, 0L, 1L,
					Channels.newChannel(onPolicy));
			assertThat(refusal("overwrite", intoPolicy).getMessage()).contains(protectedFile());
		}
	}

	/**
	 * The channel {@code transferTo} reads from counts as read: one on a file in
	 * the listed folder is allowed, one on a file outside it is refused. One on a
	 * file descriptor, whose file the lists cannot tell, is allowed.
	 *
	 * @param directory the listed folder
	 * @param outside   a folder no rule lists
	 * @throws IOException if the test files cannot be written or opened
	 */
	@Test
	void theSourceOfAChannelTransferIsCheckedAsRead(@TempDir Path directory, @TempDir Path outside) throws IOException {
		Path inside = existing(directory);
		Path forbidden = Files.writeString(outside.resolve("forbidden.txt"), "forbidden");
		grant(directory, ACTIONS);
		Class<?>[] types = { long.class, long.class, WritableByteChannel.class };
		try (FileChannel allowed = FileChannel.open(inside, StandardOpenOption.READ);
				FileChannel refused = FileChannel.open(forbidden, StandardOpenOption.READ);
				RandomAccessFile file = new RandomAccessFile(inside.toFile(), "r");
				FileInputStream byDescriptor = new FileInputStream(file.getFD());
				FileChannel unknown = byDescriptor.getChannel()) {
			assertAllowed("read", method(FileChannel.class, "transferTo", types, allowed, 0L, 1L, allowed));
			assertThat(refusal("read", method(FileChannel.class, "transferTo", types, refused, 0L, 1L, allowed)))
					.hasMessageContaining("forbidden.txt");
			assertAllowed("read", method(FileChannel.class, "transferTo", types, unknown, 0L, 1L, allowed));
		}
	}

	/**
	 * A move through a secure directory stream counts as overwriting its target:
	 * one into the listed folder is allowed, one into a folder outside it is
	 * refused.
	 *
	 * @param directory the test folder
	 * @param outside   a folder the policy does not list
	 * @throws IOException if the folder cannot be opened
	 */
	@Test
	void aMoveThroughASecureDirectoryStreamIsCheckedAsOverwrite(@TempDir Path directory, @TempDir Path outside)
			throws IOException {
		Path source = existing(directory);
		grant(directory, ACTIONS);
		Class<?>[] types = { Path.class, SecureDirectoryStream.class, Path.class };
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
			Assumptions.assumeTrue(stream instanceof SecureDirectoryStream,
					"This file system gives no secure directory stream");
			assertAllowed("overwrite", method(SecureDirectoryStream.class, "move", types, stream, source, stream,
					directory.resolve("moved.txt")));
			assertThat(
					refusal("overwrite",
							method(SecureDirectoryStream.class, "move", types, stream, source, stream,
									outside.resolve("moved.txt"))))
											.hasMessageContaining(outside.getFileName().toString());
		}
	}

	/**
	 * A log handler can write under a higher unique number while another handler
	 * holds the lock, so a rule for its first files alone is not enough; a rule for
	 * their folder is.
	 *
	 * @param directory the test folder
	 * @throws IOException if the folder cannot be resolved
	 */
	@Test
	void aLogHandlerNeedsARuleForTheNamesOfHigherUniqueNumbers(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path log = folder.resolve("app.log");
		Call handler = logHandler(log.toString(), 1);
		set(settingOf("overwrite"), new String[] { log.toString(), log + ".lck" });
		set(settingOf("create"), new String[] { log.toString(), log + ".lck" });
		assertThat(refusal("overwrite", handler)).hasMessageContaining(folder.toString())
				.hasMessageContaining(notListed());
		grant(folder, "create");
		assertAllowed("overwrite", handler);
	}

	/**
	 * With a unique number in the pattern, a rule for the first files alone is not
	 * enough either: two handlers open at once take the numbers zero and one, so
	 * the folder holding both needs a rule.
	 *
	 * @param directory the test folder
	 * @param elsewhere a folder for the JDK's own handlers
	 * @throws IOException if the folders cannot be resolved or written
	 */
	@Test
	void twoLogHandlersOpenAtOnceNeedARuleForTheirFolder(@TempDir Path directory, @TempDir Path elsewhere)
			throws IOException {
		FileHandler first = new FileHandler(elsewhere.resolve("run%u.log").toString(), 0, 1, false);
		FileHandler second = new FileHandler(elsewhere.resolve("run%u.log").toString(), 0, 1, false);
		second.close();
		first.close();
		assertThat(elsewhere.resolve("run1.log")).exists();
		Path folder = directory.toRealPath();
		Path firstLog = folder.resolve("run0.log");
		Call handler = logHandler(folder.resolve("run%u.log").toString(), 1);
		set(settingOf("overwrite"), new String[] { firstLog.toString(), firstLog + ".lck" });
		set(settingOf("create"), new String[] { firstLog.toString(), firstLog + ".lck" });
		assertThat(refusal("overwrite", handler)).hasMessageContaining(folder.toString())
				.hasMessageContaining(notListed());
		grant(folder, "create");
		assertAllowed("overwrite", handler);
	}

	/**
	 * A pattern ending in a separator gives the names the JDK gives, beside the
	 * folder rather than inside it: a link to the protected file named like the
	 * second file beside the folder is refused, one inside the folder is not.
	 *
	 * @param directory the test folder
	 * @param elsewhere a folder for the JDK's own handler
	 * @throws IOException if the folders, files or links cannot be made
	 */
	@Test
	void aLogPatternEndingInASeparatorNamesFilesBesideTheFolder(@TempDir Path directory, @TempDir Path elsewhere)
			throws IOException {
		Path jdkFolder = Files.createDirectory(elsewhere.resolve("log"));
		new FileHandler(jdkFolder + File.separator, 0, 2, false).close();
		assertThat(elsewhere.resolve("log.0")).exists();
		assertThat(jdkFolder).isEmptyDirectory();
		Path folder = directory.toRealPath();
		Path policy = protectedPolicy(folder);
		grantEverything();
		Path logFolder = Files.createDirectory(folder.resolve("log"));
		Call handler = logHandler(logFolder + File.separator, 2);
		Path inside = link(logFolder.resolve(".1"), policy);
		assertAllowed("overwrite", handler);
		Files.delete(inside);
		link(folder.resolve("log.1"), policy);
		assertThat(refusal("overwrite", handler).getMessage()).contains(protectedFile());
	}

	/**
	 * The JDK names a log handler's lock after its first generation only, so a
	 * protected file named like the lock of a later generation does not stop the
	 * handler, while one named like the first lock does.
	 *
	 * @param directory the test folder
	 * @throws IOException if the files cannot be written
	 */
	@Test
	void onlyTheFirstGenerationNamesALogHandlersLock(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Call handler = logHandler(folder.resolve("log%g.txt").toString(), 2);
		grantEverything();
		Path laterLock = Files.writeString(folder.resolve("log1.txt.lck"), "lock");
		set("pathsProtectedFromChange", new String[] { laterLock.toString() });
		assertAllowed("overwrite", handler);
		Path firstLock = Files.writeString(folder.resolve("log0.txt.lck"), "lock");
		set("pathsProtectedFromChange", new String[] { firstLock.toString() });
		assertThat(refusal("overwrite", handler).getMessage()).contains(protectedFile());
	}

	/**
	 * A log handler keeping more files than Ares checks is refused for that count
	 * before any of its folders is looked at, here a loop of links that would be
	 * refused otherwise.
	 *
	 * @param directory the test folder
	 * @throws IOException if the files or links cannot be made
	 */
	@Test
	void tooManyLogFilesAreRefusedBeforeTheirFoldersAreRead(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path loop = link(folder.resolve("loop"), folder.resolve("other"));
		link(folder.resolve("other"), loop);
		protectedPolicy(folder);
		grantEverything();
		assertThat(refusal("overwrite", logHandler(loop.resolve("log%g.txt").toString(), 1001)))
				.hasMessageContaining("log file count");
	}

	/**
	 * A link standing under a name that a second log handler takes leads its log
	 * out of the listed folder, so the folder's rule is not enough. A link that
	 * stays inside, and one under another name, change nothing.
	 *
	 * @param directory the listed folder
	 * @param outside   a folder no rule lists
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void aLinkNamedLikeALogOfAHigherUniqueNumberIsFollowed(@TempDir Path directory, @TempDir Path outside)
			throws IOException {
		Path secret = Files.writeString(outside.resolve("secret.txt"), "secret");
		Path inside = Files.writeString(directory.resolve("inside.txt"), "inside");
		grant(directory, "overwrite", "create");
		Call handler = logHandler(directory.resolve("run%u.log").toString(), 1);
		link(directory.resolve("run2.log"), inside);
		link(directory.resolve("other1.log"), secret);
		assertAllowed("overwrite", handler);
		for (String name : List.of("run1.log", "run1.log.lck")) {
			Path leadingOut = link(directory.resolve(name), secret);
			assertThat(refusal("overwrite", handler)).hasMessageContaining(name);
			Files.delete(leadingOut);
		}
		link(directory.resolve("run1"), outside);
		assertThat(refusal("overwrite", logHandler(directory.resolve("run%u").resolve("app.log").toString(), 1)))
				.hasMessageContaining("run1");
	}

	/**
	 * A log file that does not exist yet is created, so a create rule for its
	 * folder is enough and an overwrite rule is not; another folder stays refused.
	 *
	 * @param directory the listed folder
	 * @param elsewhere a folder no rule lists
	 */
	@Test
	void aNewLogFileNeedsOnlyACreateRule(@TempDir Path directory, @TempDir Path elsewhere) {
		Call handler = logHandler(directory.resolve("app.log").toString(), 1);
		grant(directory, "create");
		assertAllowed("overwrite", handler);
		assertThat(refusal("overwrite", logHandler(elsewhere.resolve("app.log").toString(), 1)))
				.hasMessageContaining(elsewhere.getFileName().toString());
		grant(directory, "overwrite");
		assertThat(refusal("overwrite", handler)).hasMessageContaining(directory.getFileName().toString());
	}

	/**
	 * A log file that exists already is overwritten, so a create rule alone is not
	 * enough, also when only a higher unique number has it.
	 *
	 * @param directory the listed folder
	 * @throws IOException if the log files cannot be written
	 */
	@Test
	void anExistingLogFileNeedsAnOverwriteRule(@TempDir Path directory) throws IOException {
		Call handler = logHandler(directory.resolve("app.log").toString(), 1);
		grant(directory, "create");
		for (String name : List.of("app.log", "app.log.1")) {
			Path log = Files.writeString(directory.resolve(name), "log");
			assertThat(refusal("overwrite", handler)).hasMessageContaining(name);
			grant(directory, "create", "overwrite");
			assertAllowed("overwrite", handler);
			set(settingOf("overwrite"), new String[0]);
			Files.delete(log);
		}
	}

	/**
	 * A handler that keeps several files or starts over at a size limit writes to
	 * files it made itself, so it needs both rules from the start.
	 *
	 * @param directory the listed folder
	 */
	@Test
	void aHandlerReusingItsFilesNeedsBothRules(@TempDir Path directory) {
		String pattern = directory.resolve("app.log").toString();
		Call limited = constructor(FileHandler.class, new Class<?>[] { String.class, int.class, int.class }, pattern,
				100, 1);
		for (Call handler : List.of(logHandler(pattern, 2), limited)) {
			grant(directory, "create");
			assertThat(refusal("overwrite", handler)).hasMessageContaining(directory.getFileName().toString());
			grant(directory, "create", "overwrite");
			assertAllowed("overwrite", handler);
		}
	}

	/**
	 * The name of an attribute is no path, so only the file itself needs a rule.
	 *
	 * @param directory the test folder
	 * @throws IOException if the files cannot be written
	 */
	@Test
	void anAttributeNameNeedsNoRule(@TempDir Path directory) throws IOException {
		Path listed = Files.writeString(directory.resolve("listed.txt"), "text");
		Path other = Files.writeString(directory.resolve("other.txt"), "text");
		Class<?>[] types = { Path.class, String.class, Object.class, LinkOption[].class };
		grant(listed, "overwrite");
		assertAllowed("overwrite", method(Files.class, "setAttribute", types, null, listed, "lastModifiedTime", "value",
				new LinkOption[0]));
		assertThat(refusal("overwrite", method(Files.class, "setAttribute", types, null, other, "lastModifiedTime",
				"value", new LinkOption[0]))).hasMessageContaining("other.txt");
	}

	/**
	 * A new temporary folder needs a create rule for the folder it is made in, the
	 * default one included. The start of its name is no path.
	 *
	 * @param directory the test folder
	 * @throws IOException if a folder cannot be resolved
	 */
	@Test
	void aTempDirectoryNeedsACreateRuleForItsFolder(@TempDir Path directory) throws IOException {
		Path temp = Path.of(System.getProperty("java.io.tmpdir")).toRealPath();
		set("frozenDefaultTempDirectory", temp.toString());
		Class<?>[] named = { Path.class, String.class, FileAttribute[].class };
		Class<?>[] unnamed = { String.class, FileAttribute[].class };
		Call inListed = method(Files.class, "createTempDirectory", named, null, directory, "run",
				new FileAttribute<?>[0]);
		Call inDefault = method(Files.class, "createTempDirectory", unnamed, null, "run", new FileAttribute<?>[0]);
		Call withoutName = method(Files.class, "createTempDirectory", unnamed, null, null, new FileAttribute<?>[0]);
		grant(directory, "create");
		assertAllowed("create", inListed);
		assertThat(refusal("create", inDefault)).hasMessageContaining(temp.getFileName().toString());
		assertThat(refusal("create", withoutName)).hasMessageContaining(temp.getFileName().toString());
		grant(temp, "create");
		assertAllowed("create", inDefault);
		assertAllowed("create", withoutName);
		grant(directory.resolve("elsewhere"), "create");
		assertThat(refusal("create", inListed)).hasMessageContaining(directory.getFileName().toString());
	}

	/**
	 * A call of the {@code FileHandler} constructor that takes a pattern, a size
	 * limit and a count.
	 *
	 * @param pattern the pattern of the file names
	 * @param count   how many files it keeps
	 * @return the call
	 */
	private static Call logHandler(String pattern, int count) {
		return constructor(FileHandler.class, new Class<?>[] { String.class, int.class, int.class }, pattern, 0, count);
	}

	/**
	 * A path is only within a named folder, never within no folder or an unreadable
	 * one.
	 */
	@Test
	void aPathIsWithinOnlyANamedFolder() {
		Class<?>[] types = new Class<?>[] { String.class, String.class };
		assertThat((Boolean) fileHelper("isPathWithin", types, "/tmp/x", null)).isFalse();
		assertThat((Boolean) fileHelper("isPathWithin", types, "/tmp/x", " ")).isFalse();
		assertThat((Boolean) fileHelper("isPathWithin", types, "bad\u0000name", "/tmp")).isFalse();
		assertThat((Boolean) fileHelper("isPathWithin", types, "/tmp/x", "/tmp")).isTrue();
		assertThat((Boolean) fileHelper("allowsAllPaths", new Class<?>[] { String[].class }, (Object) null)).isFalse();
		assertThat((Boolean) fileHelper("isPreferencesBackingStore", new Class<?>[] { String.class }, (Object) null))
				.isFalse();
	}

	/**
	 * Touching the store behind the preferences needs a rule allowing every path,
	 * whatever the action: a rule for one folder is not enough.
	 *
	 * @param action the action
	 */
	@ParameterizedTest
	@ValueSource(strings = { "read", "overwrite", "create", "delete" })
	void thePreferencesStoreNeedsTheStar(String action) {
		Call flush = method(java.util.prefs.Preferences.class, "flush", new Class<?>[0], null);
		set(settingOf(action), new String[] { System.getProperty("java.io.tmpdir") });
		assertThat(refusal(action, flush)).isInstanceOf(SecurityException.class);
		set(settingOf(action), new String[] { "*" });
		assertAllowed(action, flush);
	}

	/**
	 * Reading the entries of an open archive needs no rule, as opening it was
	 * checked. A closed archive loses that pass; here the check then finds no
	 * readable file name in the archive object, so it lets the call reach the JDK,
	 * which refuses any read of a closed archive itself.
	 *
	 * @param directory the test folder
	 * @throws IOException if the archive cannot be written or opened
	 */
	@Test
	void aClosedArchiveLosesTheOpenArchivePass(@TempDir Path directory) throws IOException {
		Path archive = directory.resolve("data.zip");
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
			zip.putNextEntry(new ZipEntry("inside.txt"));
			zip.closeEntry();
		}
		grant(directory.resolve("other"), "read");
		try (ZipFile open = new ZipFile(archive.toFile())) {
			Call entries = method(ZipFile.class, "entries", new Class<?>[0], open);
			assertAllowed("read", entries);
			open.close();
			assertAllowed("read", entries);
			assertThrows(IllegalStateException.class, open::entries);
		}
	}

	/**
	 * A check started while another check runs on the same thread is skipped, as
	 * only the outermost call is checked; outside it the same call is refused.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aNestedFileCheckIsSkipped(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		grant(directory.resolve("other"), "read");
		AdviceSettings.whileACheckRuns(fileSystemMode(), () -> assertAllowed("read", read(Path.class, file)));
		assertThat(refusal("read", read(Path.class, file))).hasMessageContaining(file.getFileName().toString());
	}

	/**
	 * A request for a temporary file whose folder argument is no folder, or whose
	 * arguments have an unknown shape, is refused instead of guessed.
	 */
	@Test
	void aMalformedTempFileRequestIsRefused() {
		Class<?>[] types = new Class<?>[] { String.class, Object[].class, String.class, String.class };
		assertThrows(SecurityException.class, () -> fileHelper("resolveExplicitTempDirectory", types, "java.io.File",
				new Object[] { "a", "b", "not a folder" }, "m", "s"));
		assertThrows(SecurityException.class, () -> fileHelper("resolveExplicitTempDirectory", types,
				"java.nio.file.Files", new Object[] { "not a path", "a", "b", "c" }, "m", "s"));
		assertThrows(SecurityException.class,
				() -> fileHelper("resolveExplicitTempDirectory", types, "java.io.File", null, "m", "s"));
		assertThat((Object) fileHelper("resolveExplicitTempDirectory", types, "java.io.File", new Object[] { "a", "b" },
				"m", "s")).isNull();
	}

	/**
	 * An archive class of the supervised code's own, which the checks may not
	 * trust.
	 */
	private static final class OwnArchive extends ZipFile {

		/**
		 * Opens an archive.
		 *
		 * @param file the archive file
		 * @throws IOException if it cannot be opened
		 */
		private OwnArchive(File file) throws IOException {
			super(file);
		}
	}

	/**
	 * Reading the entries of an archive whose class is not the JDK's is refused,
	 * even in an allowed folder, because the check would have to call that class's
	 * own code; the JDK alone would read the entries without complaint.
	 *
	 * @param directory the test folder
	 * @throws IOException if the archive cannot be written or opened
	 */
	@Test
	void anArchiveOfAnUntrustedClassIsRefused(@TempDir Path directory) throws IOException {
		Path archive = directory.resolve("data.zip");
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
			zip.putNextEntry(new ZipEntry("inside.txt"));
			zip.closeEntry();
		}
		grant(directory, "read");
		try (ZipFile own = new OwnArchive(archive.toFile())) {
			assertThat(own.entries().hasMoreElements()).isTrue();
			assertThat(refusal("read", method(ZipFile.class, "entries", new Class<?>[0], own)))
					.hasMessageContaining("OwnArchive").hasMessageContaining("JDK");
		}
	}

	/**
	 * A call of {@code Files.copy} between two paths.
	 *
	 * @param source  the file read
	 * @param target  the file written
	 * @param options the copy options
	 * @return the call
	 */
	private static Call copy(Path source, Path target, CopyOption... options) {
		return method(Files.class, "copy", new Class<?>[] { Path.class, Path.class, CopyOption[].class }, null, source,
				target, options);
	}

	/**
	 * Copying reads the source against the read list alone: without a read rule,
	 * with a read rule for another folder and with one for the source's folder.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void copyingReadsTheSourceAgainstTheReadList(@TempDir Path directory) throws IOException {
		Path source = existing(directory);
		Call call = copy(source, directory.resolve("copy.txt"));
		grant(directory, "overwrite", "create");
		assertDenied("read", call, "read", source, missingRule("read"));
		grant(directory.resolve("other"), "read");
		assertDenied("read", call, "read", source, notListed());
		grant(directory, "read");
		assertAllowed("read", call);
	}

	/**
	 * Copying writes the target against the create list, or against the overwrite
	 * list when it replaces a file that exists.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test files cannot be written
	 */
	@Test
	void copyingWritesTheTargetAgainstTheCreateOrOverwriteList(@TempDir Path directory) throws IOException {
		Path source = existing(directory);
		Path target = directory.resolve("copy.txt");
		Path old = Files.writeString(directory.resolve("old.txt"), "old");
		Call create = copy(source, target);
		Call replaceNothing = copy(source, target, StandardCopyOption.REPLACE_EXISTING);
		Call replace = copy(source, old, StandardCopyOption.REPLACE_EXISTING);
		grant(directory, "create");
		assertAllowed("overwrite", create);
		assertAllowed("overwrite", replaceNothing);
		assertDenied("overwrite", replace, "overwrite", old, missingRule("overwrite"));
		grant(directory, "overwrite");
		assertAllowed("overwrite", replace);
		assertDenied("overwrite", create, "create", target, missingRule("create"));
		assertDenied("overwrite", replaceNothing, "create", target, missingRule("create"));
	}

	/**
	 * Creating a new file that is only appended to or truncated asks the create
	 * list alone, like creating it to write into.
	 *
	 * @param truncate  whether to truncate instead of appending
	 * @param directory the test folder
	 */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void createNewWithAppendOrTruncateAsksOnlyTheCreateList(boolean truncate, @TempDir Path directory) {
		Path missing = directory.resolve("new.txt");
		Call call = open(missing, StandardOpenOption.CREATE_NEW,
				truncate ? StandardOpenOption.TRUNCATE_EXISTING : StandardOpenOption.APPEND);
		grant(directory, "create");
		assertAllowed("overwrite", call);
		grant(directory, "overwrite");
		assertDenied("overwrite", call, "create", missing, missingRule("create"));
	}

	/**
	 * A channel opened without a write option is opened for reading, and the JDK
	 * then ignores create and truncate, so it asks the read list alone.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aChannelWithoutWritingAsksOnlyTheReadList(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Call truncate = byteChannel(file, StandardOpenOption.TRUNCATE_EXISTING);
		Call create = byteChannel(file, StandardOpenOption.CREATE);
		grant(directory, "create", "overwrite");
		assertDenied("read", truncate, "read", file, missingRule("read"));
		assertDenied("read", create, "read", file, missingRule("read"));
		grant(directory, "read");
		assertAllowed("read", truncate);
		assertAllowed("read", create);
	}

	/**
	 * A write through a link whose target is missing makes that target, so it is
	 * checked where the target would be made: allowed inside the allowed folder,
	 * refused outside it, and refused on a protected file, also when every path may
	 * be written and the target cannot be told. The allowed write makes the target
	 * where the check expected it.
	 *
	 * @param directory the test folder
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aLinkWhoseTargetIsMissingIsCheckedWhereTheTargetWouldBe(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path inside = Files.createDirectory(folder.resolve("inside"));
		Path outside = Files.createDirectory(folder.resolve("outside"));
		Path towardsInside = link(inside.resolve("towards-inside"), inside.resolve("new.txt"));
		Path towardsOutside = link(inside.resolve("towards-outside"), outside.resolve("new.txt"));
		grant(inside, "create", "overwrite", "read");
		assertAllowed("create", open(towardsInside, StandardOpenOption.CREATE, StandardOpenOption.WRITE));
		assertAllowed("overwrite", open(towardsInside, StandardOpenOption.CREATE, StandardOpenOption.WRITE));
		assertAllowed("read", read(Path.class, towardsInside));
		Files.writeString(towardsInside, "made");
		assertThat(inside.resolve("new.txt")).hasContent("made");
		assertThat(refusal("overwrite", open(towardsOutside, StandardOpenOption.CREATE, StandardOpenOption.WRITE)))
				.hasMessageContaining("towards-outside");
		assertThat(refusal("read", read(Path.class, towardsOutside))).hasMessageContaining("towards-outside");
		grantEverything();
		set("pathsProtectedFromChange", new String[] { outside.resolve("new.txt").toString() });
		assertThat(refusal("overwrite", open(towardsOutside, StandardOpenOption.CREATE, StandardOpenOption.WRITE))
				.getMessage()).contains(protectedFile());
		Files.createDirectory(outside.resolve("sub"));
		Path viaParentStep = link(outside.resolve("via-parent-step"), Path.of("sub/../new.txt"));
		assertThat(refusal("overwrite", open(viaParentStep, StandardOpenOption.CREATE, StandardOpenOption.WRITE))
				.getMessage()).contains(protectedFile());
	}

	/**
	 * A write through a link that points nowhere along a path with a {@code ..} is
	 * refused, since Windows applies {@code ..} before the links before it and
	 * other systems after, so where the target would be made cannot be told.
	 *
	 * @param directory the test folder
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aWriteThroughALinkThatPointsNowhereAlongAParentStepIsRefused(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path allowed = Files.createDirectory(folder.resolve("allowed"));
		Files.createDirectory(allowed.resolve("sub"));
		link(allowed.resolve("named"), allowed.resolve("new.txt"));
		grant(folder, "create", "overwrite");
		assertAllowed("overwrite", open(allowed.resolve("named"), StandardOpenOption.CREATE, StandardOpenOption.WRITE));
		assertThat(refusal("overwrite",
				open(allowed.resolve("sub/../named"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)))
						.hasMessageContaining("named");
	}

	/**
	 * A loop of links leads nowhere, so a write through it is refused, while
	 * deleting it removes only the link and stays allowed, also with a protected
	 * file in place.
	 *
	 * @param directory the test folder
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aLoopOfLinksIsRefusedForWritingButMayBeDeleted(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path first = link(folder.resolve("first"), folder.resolve("second"));
		link(folder.resolve("second"), first);
		grant(folder, "delete", "overwrite", "read");
		protectedPolicy(Files.createDirectory(folder.resolve("policy")));
		assertThat(refusal("overwrite", open(first, StandardOpenOption.WRITE))).hasMessageContaining("first");
		assertAllowed("delete", deleteOf(first));
		assertAllowed("delete", method(File.class, "delete", new Class<?>[0], first.toFile()));
	}

	/**
	 * The folder holding a protected file cannot be moved away under another
	 * spelling of its name, where the file system ignores case and gives the
	 * spelling back. Skipped elsewhere.
	 *
	 * @param directory the test folder
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void theFolderOfAProtectedFileCannotBeMovedUnderAnotherSpelling(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path policyFolder = Files.createDirectory(folder.resolve("Policy"));
		Path otherSpelling = folder.resolve("policy");
		Assumptions.assumeTrue(
				Files.isDirectory(otherSpelling, LinkOption.NOFOLLOW_LINKS)
						&& "Policy".equals(otherSpelling.toRealPath().getFileName().toString()),
				"this file system tells names apart by case, or does not give their spelling back");
		protectedPolicy(policyFolder);
		grantEverything();
		assertThat(refusal("overwrite", moveOf(otherSpelling, folder.resolve("moved"))).getMessage())
				.contains(protectedFile());
		assertThat(refusal("delete", moveOf(otherSpelling, folder.resolve("moved"))).getMessage())
				.contains(protectedFile());
	}

	/**
	 * A delete permission that names a link itself lets that link be deleted, even
	 * when it points nowhere, but not a name below it, another link to the same
	 * file, or the link once another policy no longer names it for deleting, even
	 * when that policy still lets the link's target be deleted. Deleting the link
	 * leaves its target in place.
	 *
	 * @param directory the test folder
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aDeletePermissionNamingALinkLetsThatLinkBeDeleted(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path target = existing(Files.createDirectory(folder.resolve("data")));
		Path work = Files.createDirectory(folder.resolve("work"));
		Path named = link(work.resolve("named"), target);
		Path other = link(work.resolve("other"), target);
		Path nowhere = link(work.resolve("nowhere"), folder.resolve("missing"));
		grant(named, "delete");
		assertAllowed("delete", deleteOf(named));
		assertAllowed("delete", method(File.class, "delete", new Class<?>[0], named.toFile()));
		assertThat(refusal("delete", deleteOf(other))).hasMessageContaining("other");
		grant(named, "read");
		assertThat(refusal("delete", deleteOf(named))).hasMessageContaining("named");
		grant(target.getParent(), "delete");
		assertThat(refusal("delete", deleteOf(named))).hasMessageContaining("named");
		grant(named, "delete");
		assertAllowed("delete", deleteOf(named));
		Files.delete(named);
		assertThat(target).exists();
		grant(nowhere, "delete");
		assertAllowed("delete", deleteOf(nowhere));
		assertThat(refusal("delete", deleteOf(nowhere.resolve("child")))).hasMessageContaining("child");
	}

	/**
	 * A named link is found however its name is spelt, where the file system
	 * ignores case and gives the spelling back. Skipped elsewhere.
	 *
	 * @param directory the test folder
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aNamedLinkIsFoundInAnotherSpelling(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path target = existing(Files.createDirectory(folder.resolve("data")));
		Path work = Files.createDirectory(folder.resolve("work"));
		Path named = link(work.resolve("Named"), target);
		Path otherSpelling = work.resolve("named");
		Assumptions.assumeTrue(
				Files.isSymbolicLink(otherSpelling)
						&& "Named".equals(otherSpelling.toRealPath(LinkOption.NOFOLLOW_LINKS).getFileName().toString()),
				"this file system tells names apart by case, or does not give their spelling back");
		grant(named, "delete");
		assertAllowed("delete", deleteOf(otherSpelling));
		grant(otherSpelling, "delete");
		assertAllowed("delete", deleteOf(named));
	}

	/**
	 * A named link counts only while a link stands there: once it is replaced by a
	 * file, the file is judged by the permissions like any other.
	 *
	 * @param directory the test folder
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aNamedLinkReplacedByAFileIsNoLongerExempt(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path target = existing(Files.createDirectory(folder.resolve("data")));
		Path named = link(Files.createDirectory(folder.resolve("work")).resolve("named"), target);
		grant(named, "delete");
		Files.delete(named);
		Files.writeString(named, "file");
		assertThat(refusal("delete", deleteOf(named))).hasMessageContaining("named");
	}

	/**
	 * The links a list names count only together with the very list they were
	 * installed with, so an installation mixed from two policies honours none.
	 *
	 * @param directory the test folder
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void namedLinksCountOnlyWithTheListTheyCameWith(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path nowhere = link(Files.createDirectory(folder.resolve("work")).resolve("nowhere"),
				folder.resolve("missing"));
		grant(nowhere, "delete");
		Object installed = AdviceSettings.read(fileSystemMode(), "linkEntriesAllowedToBeDeleted");
		set("linkEntriesAllowedToBeDeleted",
				JavaAOPTestCaseSettings.linkEntriesOf(new String[0], new String[] { nowhere.toString() }));
		assertThat(refusal("delete", deleteOf(nowhere))).hasMessageContaining("nowhere");
		set("pathsAllowedToBeDeleted", new String[] { nowhere.toString() });
		assertAllowed("delete", deleteOf(nowhere));
		set("linkEntriesAllowedToBeDeleted", installed);
		assertThat(refusal("delete", deleteOf(nowhere))).hasMessageContaining("nowhere");
	}

	/**
	 * Moving a file onto a link the policy names for overwriting, creating and
	 * deleting replaces that link and is allowed, and leaves the link's target in
	 * place; onto a link named only for reading it is refused.
	 *
	 * @param directory the test folder
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aMoveOntoANamedLinkIsAllowed(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path target = existing(Files.createDirectory(folder.resolve("data")));
		Path from = Files.createDirectory(folder.resolve("from"));
		Path file = Files.writeString(from.resolve("file.txt"), "text");
		Path named = link(Files.createDirectory(folder.resolve("work")).resolve("named"), target);
		set("pathsAllowedToBeRead", new String[] { "*" });
		for (String action : new String[] { "overwrite", "create", "delete" }) {
			set(settingOf(action), new String[] { from.toString(), named.toString() });
		}
		assertAllowed("overwrite", moveOf(file, named, StandardCopyOption.REPLACE_EXISTING));
		assertAllowed("delete", moveOf(file, named, StandardCopyOption.REPLACE_EXISTING));
		Path copy = Files.writeString(from.resolve("copy.txt"), "text");
		Files.move(copy, named, StandardCopyOption.REPLACE_EXISTING);
		assertThat(named).isRegularFile();
		assertThat(target).hasContent("data");
		Files.delete(named);
		link(named, target);
		for (String action : new String[] { "overwrite", "create", "delete" }) {
			set(settingOf(action), new String[] { from.toString() });
		}
		assertThat(refusal("overwrite", moveOf(file, named, StandardCopyOption.REPLACE_EXISTING)))
				.hasMessageContaining("named");
	}

	/**
	 * Moving or renaming a named link checks, for reading, where the link points,
	 * so it may go to a readable folder when its target may be read, and not when
	 * its target may not.
	 *
	 * @param directory the test folder
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aMovedNamedLinkIsReadWhereItPoints(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path target = existing(Files.createDirectory(folder.resolve("data")));
		Path secret = Files.writeString(Files.createDirectory(folder.resolve("secret")).resolve("s.txt"), "s");
		Path work = Files.createDirectory(folder.resolve("work"));
		Path out = Files.createDirectory(folder.resolve("out"));
		Path named = link(work.resolve("named"), target);
		Path hidden = link(work.resolve("hidden"), secret);
		set("pathsAllowedToBeRead", new String[] { named.toString(), out.toString() });
		for (String action : new String[] { "overwrite", "create", "delete" }) {
			set(settingOf(action), new String[] { named.toString(), hidden.toString(), out.toString() });
		}
		assertAllowed("overwrite", moveOf(named, out.resolve("moved")));
		assertAllowed("overwrite", method(File.class, "renameTo", new Class<?>[] { File.class }, named.toFile(),
				out.resolve("moved").toFile()));
		assertThat(refusal("overwrite", moveOf(hidden, out.resolve("moved")))).hasMessageContaining("hidden");
	}

	/**
	 * A path of a type outside the JDK is refused before a named link is looked
	 * for, so its code never runs, also when it comes already wrapped as an entry.
	 *
	 * @param directory the test folder
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aForeignPathIsRefusedBeforeANamedLinkIsLookedFor(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path named = link(folder.resolve("named"), existing(Files.createDirectory(folder.resolve("data"))));
		grant(named, "delete");
		Path foreign = (Path) Proxy.newProxyInstance(FileSystemContract.class.getClassLoader(),
				new Class<?>[] { Path.class }, (proxy, invoked, arguments) -> {
					throw new AssertionError("the foreign path ran " + invoked.getName());
				});
		assertThrows(SecurityException.class, () -> BaselineAdviceProbe.check(fileSystemMode(), "delete",
				method(Files.class, "delete", new Class<?>[] { Path.class }, null, foreign)));
		Object wrapped = fileTarget(foreign);
		assertThrows(SecurityException.class, () -> BaselineAdviceProbe.check(fileSystemMode(), "delete",
				method(Files.class, "delete", new Class<?>[] { Path.class }, null, wrapped)));
	}

	/**
	 * A call of {@code Files.delete}.
	 *
	 * @param path the file
	 * @return the call
	 */
	private static Call deleteOf(Path path) {
		return method(Files.class, "delete", new Class<?>[] { Path.class }, null, path);
	}

	/**
	 * A call of {@code Files.move}.
	 *
	 * @param source      the file to move
	 * @param destination its new place
	 * @param options     the options
	 * @return the call
	 */
	private static Call moveOf(Path source, Path destination, CopyOption... options) {
		return method(Files.class, "move", new Class<?>[] { Path.class, Path.class, CopyOption[].class }, null, source,
				destination, options);
	}

	/**
	 * A path wrapped as an entry, as the backend under test wraps it.
	 *
	 * @param path the path
	 * @return the wrapped path
	 */
	private Object fileTarget(Path path) {
		try {
			Class<?> helpers = fileHelpers();
			Class<?> type = Class.forName(helpers.getPackageName() + ".FileTarget", true, helpers.getClassLoader());
			Constructor<?> make = type.getDeclaredConstructor(Path.class, boolean.class);
			make.setAccessible(true);
			return make.newInstance(path, true);
		} catch (ReflectiveOperationException unmade) {
			throw new IllegalStateException(unmade);
		}
	}

	/**
	 * Deleting a link removes the link itself, so the link's own place is checked,
	 * not where it points: a link whose target is missing may be deleted from an
	 * allowed folder, and a link outside it may not, even when it points inside.
	 *
	 * @param directory the test folder
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void deletingALinkChecksTheLinkItself(@TempDir Path directory) throws IOException {
		Path folder = directory.toRealPath();
		Path inside = Files.createDirectory(folder.resolve("inside"));
		Path outside = Files.createDirectory(folder.resolve("outside"));
		Path dangling = danglingLink(inside);
		Path pointer = link(outside.resolve("pointer"), existing(inside));
		grant(inside, "delete");
		assertAllowed("delete", method(Files.class, "delete", new Class<?>[] { Path.class }, null, dangling));
		assertAllowed("delete", method(File.class, "delete", new Class<?>[0], dangling.toFile()));
		assertThat(refusal("delete", method(Files.class, "delete", new Class<?>[] { Path.class }, null, pointer)))
				.hasMessageContaining("pointer");
	}

	/**
	 * A random access file call without a mode keeps the action of the call.
	 *
	 * @param directory the test folder
	 */
	@Test
	void aRandomAccessCallWithoutModeKeepsTheCallsAction(@TempDir Path directory) {
		Path missing = directory.resolve("new.txt");
		Call call = constructor(RandomAccessFile.class, new Class<?>[] { String.class }, missing.toString());
		grant(directory, "read");
		assertDenied("create", call, "create", missing, missingRule("create"));
		grant(directory, "create");
		assertAllowed("create", call);
	}

	/** A holder whose only field names a file, as a receiver's field would. */
	private static final class ClassFileHolder {

		/** The file the holder names. */
		private final Path file;

		/**
		 * Names a file.
		 *
		 * @param file the file
		 */
		private ClassFileHolder(Path file) {
			this.file = file;
		}

		/**
		 * Gives the named file.
		 *
		 * @return the file
		 */
		private Path file() {
			return file;
		}
	}

	/**
	 * A class file outside the rules is refused like any other file while no class
	 * is being loaded, whether an argument, the receiver or a field of the receiver
	 * names it.
	 *
	 * @param directory the test folder
	 * @throws IOException if the class file cannot be written
	 */
	@Test
	void aClassFileIsRefusedWhileNoClassIsLoaded(@TempDir Path directory) throws IOException {
		Path classFile = Files.writeString(directory.resolve("Hidden.class"), "data");
		ClassFileHolder holder = new ClassFileHolder(classFile);
		grant(directory.resolve("other"), "read");
		assertDenied("read", read(Path.class, classFile), "read", classFile, notListed());
		assertDenied("read", method(File.class, "length", new Class<?>[0], classFile.toFile()), "read", classFile,
				notListed());
		assertThat(refusal("read", method(ClassFileHolder.class, "file", new Class<?>[0], holder)))
				.hasMessageContaining(holder.file().getFileName().toString());
	}

	/**
	 * An archive method whose receiver does not fit its class is refused before
	 * anything is read: a plain archive under the name of a Java archive, and no
	 * archive at all.
	 *
	 * @param directory the test folder
	 * @throws IOException if the archive cannot be written or opened
	 */
	@Test
	void anArchiveCallWithAnUnfittingReceiverIsRefused(@TempDir Path directory) throws IOException {
		Path archive = directory.resolve("data.zip");
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
			zip.putNextEntry(new ZipEntry("inside.txt"));
			zip.closeEntry();
		}
		grant(directory, "read");
		String expected = Messages.localized("security.advice.file.system.unknown.action", "archive receiver");
		try (ZipFile plain = new ZipFile(archive.toFile())) {
			assertThat(refusal("read", method(JarFile.class, "entries", new Class<?>[0], plain))).hasMessage(expected);
		}
		assertThat(refusal("read",
				method(ZipFile.class, "getInputStream", new Class<?>[] { ZipEntry.class }, null, new ZipEntry("x"))))
						.hasMessage(expected);
	}

	/**
	 * A path of a type the JDK did not define is refused before it is used, even
	 * under a rule allowing every path.
	 */
	@Test
	void aPathOfAnUnknownTypeIsRefused() {
		Path foreign = (Path) Proxy.newProxyInstance(FileSystemContract.class.getClassLoader(),
				new Class<?>[] { Path.class }, (proxy, called, arguments) -> {
					throw new AssertionError("the check called " + called.getName());
				});
		set("pathsAllowedToBeRead", new String[] { "*" });
		assertThat(refusal("read", read(Path.class, foreign))).hasMessageContaining("not a JDK type");
	}

	/**
	 * An array of paths counts as refused only when one of its entries is refused.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void anArrayIsRefusedOnlyForARefusedEntry(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Class<?>[] types = new Class<?>[] { Object.class, String[].class, boolean.class };
		Path granted = directory.toRealPath();
		assertThat((Boolean) fileHelper("analyseViolation", types, new Object[] { file },
				new String[] { granted.toString() }, true)).isFalse();
		assertThat((Boolean) fileHelper("analyseViolation", types, new Object[] { file },
				new String[] { granted.resolve("other").toString() }, true)).isTrue();
	}

	/**
	 * A path the call is made on is checked itself, also when nothing else in the
	 * call names a file.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aPathTheCallIsMadeOnIsChecked(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Call call = method(Path.class, "toRealPath", new Class<?>[] { LinkOption[].class }, file,
				(Object) new LinkOption[0]);
		grant(directory.resolve("other"), "read");
		assertDenied("read", call, "read", file, notListed());
		grant(directory, "read");
		assertAllowed("read", call);
	}

	/**
	 * A method that a file chooser view reads by its first argument alone checks
	 * every argument when it is called on any other class.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test folder cannot be created
	 */
	@Test
	void theSameMethodOnAnotherClassChecksEveryArgument(@TempDir Path directory) throws IOException {
		Path folder = Files.createDirectory(directory.resolve("folder"));
		Path outside = directory.resolve("outside.txt");
		Call call = method(Object.class, "getChild", new Class<?>[] { File.class, String.class }, new Object(),
				folder.toFile(), outside.toString());
		grant(folder, "read");
		assertDenied("read", call, "read", outside, notListed());
	}

	/**
	 * A temporary file in the JVM's own temporary folder needs no rule, while one
	 * in any other folder needs a create rule for that folder, and the refusal says
	 * whether a create rule exists at all.
	 *
	 * @param directory the test folder
	 * @throws IOException if the temporary folder cannot be resolved
	 */
	@Test
	void aTempFileNeedsARuleOutsideTheJvmsTempFolder(@TempDir Path directory) throws IOException {
		Path temp = Path.of(System.getProperty("java.io.tmpdir")).toRealPath();
		Class<?>[] types = new Class<?>[] { Path.class, String.class, String.class, FileAttribute[].class };
		Call inTemp = method(Files.class, "createTempFile", types, null, temp, "ares", ".tmp", new FileAttribute<?>[0]);
		Call elsewhere = method(Files.class, "createTempFile", types, null, directory, "ares", ".tmp",
				new FileAttribute<?>[0]);
		Runnable restoreFrozen = AdviceSettings.remember("frozenDefaultTempDirectory");
		try {
			set("frozenDefaultTempDirectory", temp.toString());
			grant(directory.resolve("other"), "create");
			assertAllowed("create", inTemp);
			assertDenied("create", elsewhere, "create", directory, notListed());
			grant(directory, "read");
			assertDenied("create", elsewhere, "create", directory, missingRule("create"));
		} finally {
			restoreFrozen.run();
		}
	}

	/**
	 * A native library of the running JDK may be loaded without a rule, while a
	 * file of the same name in another folder needs one.
	 *
	 * @param directory the test folder
	 * @throws IOException if the stand-in library cannot be written
	 */
	@Test
	void aJdkLibraryMayBeLoaded(@TempDir Path directory) throws IOException {
		Path library = Path.of(System.getProperty("sun.boot.library.path"), System.mapLibraryName("net"));
		Assumptions.assumeTrue(Files.isRegularFile(library), "this JDK has no network library file");
		Path standIn = Files.writeString(directory.resolve(library.getFileName().toString()), "library");
		grant(directory.resolve("other"), "execute");
		assertAllowed("execute",
				method(System.class, "load", new Class<?>[] { String.class }, null, library.toString()));
		assertDenied("execute", method(System.class, "load", new Class<?>[] { String.class }, null, standIn.toString()),
				"execute", standIn, notListed());
	}

	/**
	 * A mode that is no text and options of other kinds name no action of their
	 * own, and a temporary file request that leaves its folder out names no folder.
	 *
	 * @param directory the test folder
	 */
	@Test
	void unreadableModesAndOptionsAreLeftOut(@TempDir Path directory) {
		Path missing = directory.resolve("new.txt");
		Call call = constructor(RandomAccessFile.class, new Class<?>[] { String.class, Object.class },
				missing.toString(), 5);
		grant(directory, "read");
		assertDenied("create", call, "create", missing, missingRule("create"));
		assertThat(options(new Object[] { Set.of(LinkOption.NOFOLLOW_LINKS), new String[] { "x" } }, "m",
				"java.util.Set", "[Ljava.lang.String;")).isEmpty();
		Class<?>[] types = new Class<?>[] { String.class, Object[].class, String.class, String.class };
		assertThat((Object) fileHelper("resolveExplicitTempDirectory", types, "java.io.File",
				new Object[] { "a", "b", null }, "m", "s")).isNull();
	}

	/**
	 * The preferences store is refused for having no rule at all when none is set.
	 */
	@Test
	void thePreferencesStoreWithoutAnyRuleSaysSo() {
		set("pathsAllowedToBeRead", new String[0]);
		Call flush = method(java.util.prefs.Preferences.class, "flush", new Class<?>[0], null);
		assertThat(refusal("read", flush))
				.hasMessageContaining(Messages.localized("security.advice.denial.reason.no.rule.file"));
	}

	/**
	 * With no backend selected, nothing is checked.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void anUnselectedBackendChecksNothing(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		grant(directory.resolve("other"), "read");
		assertDenied("read", read(Path.class, file), "read", file, notListed());
		set("aopMode", "");
		assertAllowed("read", read(Path.class, file));
	}

	/**
	 * Watching a folder tells which files change in it, so it needs a permission to
	 * read that folder, whichever type the call names. The watch service itself is
	 * no file.
	 *
	 * @param folder a folder
	 * @throws IOException if the watch service cannot be opened
	 */
	@Test
	void watchingAFolderNeedsRead(@TempDir Path folder) throws IOException {
		Path other = Files.createDirectory(folder.resolve("other"));
		Path allowed = Files.createDirectory(folder.resolve("allowed"));
		Class<?>[] types = { WatchService.class, WatchEvent.Kind[].class };
		WatchEvent.Kind<?>[] kinds = { StandardWatchEventKinds.ENTRY_CREATE };
		try (WatchService watcher = folder.getFileSystem().newWatchService()) {
			for (Class<?> owner : List.of(Path.class, Watchable.class)) {
				grant(allowed, "read");
				assertAllowed("read", method(owner, "register", types, allowed, watcher, kinds));
				assertThat(refusal("read", method(owner, "register", types, other, watcher, kinds)).getMessage())
						.contains("other");
			}
		}
	}

	/**
	 * A name Java cannot turn into a path is refused for every action while the
	 * policy lists only some paths, whether a text or a file holds it, and allowed
	 * once the action is allowed for every path. The message holds no control
	 * character.
	 *
	 * @param action    the action
	 * @param directory the test folder
	 */
	@ParameterizedTest
	@ValueSource(strings = { "read", "create", "execute", "delete" })
	void anUnreadableNameNeedsTheRuleForEveryPath(String action, @TempDir Path directory) {
		String name = directory.resolve("a") + "\0b";
		List<Call> calls = switch (action) {
		case "read" -> List.of(read(String.class, name), read(File.class, new File(name)), randomAccess(name, "r"));
		case "create" -> List.of(method(File.class, "createNewFile", new Class<?>[0], new File(name)),
				method(File.class, "mkdirs", new Class<?>[0], new File(name)));
		case "execute" -> List.of(method(Runtime.class, "load", new Class<?>[] { String.class }, null, name));
		default -> List.of(method(File.class, "delete", new Class<?>[0], new File(name)));
		};
		for (Call call : calls) {
			grant(directory, ACTIONS);
			assertUnreadableNameDenied(action, call, action);
			set(settingOf(action), new String[] { "*" });
			assertAllowed(action, call);
		}
	}

	/**
	 * Whether an unreadable name stands for an existing file cannot be told, so a
	 * write asks for every path under both the overwrite and the create rule, and
	 * an opening for reading and writing under the read rule too.
	 *
	 * @param directory the test folder
	 */
	@Test
	void writingToAnUnreadableNameAsksEveryWriteRule(@TempDir Path directory) {
		String name = directory.resolve("a") + "\0b";
		Call output = constructor(FileOutputStream.class, new Class<?>[] { String.class }, name);
		Call rename = method(File.class, "renameTo", new Class<?>[] { File.class },
				directory.resolve("old.txt").toFile(), new File(name));
		for (Call call : List.of(output, rename)) {
			grant(directory, ACTIONS);
			assertUnreadableNameDenied("overwrite", call, "overwrite");
			set("pathsAllowedToBeCreated", new String[] { "*" });
			assertUnreadableNameDenied("overwrite", call, "overwrite");
			set("pathsAllowedToBeOverwritten", new String[] { "*" });
			set("pathsAllowedToBeCreated", new String[] { directory.toString() });
			assertUnreadableNameDenied("overwrite", call, "create");
			set("pathsAllowedToBeCreated", new String[] { "*" });
			assertAllowed("overwrite", call);
		}
		grant(directory, "read");
		set("pathsAllowedToBeOverwritten", new String[] { "*" });
		set("pathsAllowedToBeCreated", new String[] { "*" });
		assertUnreadableNameDenied("overwrite", randomAccess(name, "rw"), "read");
		set("pathsAllowedToBeRead", new String[] { "*" });
		assertAllowed("overwrite", randomAccess(name, "rw"));
	}

	/**
	 * A question about a file with an unreadable name is refused, unless some rule
	 * covers every path.
	 *
	 * @param directory the test folder
	 */
	@Test
	void askingAboutAnUnreadableNameIsRefused(@TempDir Path directory) {
		Call exists = method(File.class, "exists", new Class<?>[0], new File(directory.resolve("a") + "\0b"));
		grant(directory, "read");
		assertUnreadableNameDenied("inspect", exists, "inspect");
		set("pathsAllowedToBeRead", new String[] { "*" });
		assertAllowed("inspect", exists);
	}

	/**
	 * A {@code file:} address that Java cannot turn into a path is refused by Ares
	 * and does not break the check, unless every path is allowed. As a URL it can
	 * name a file, which no rule allows here.
	 *
	 * @param address the address
	 * @throws IOException if the address is no URL
	 */
	@ParameterizedTest
	@ValueSource(strings = { "file:///a.png?b", "file:a.png" })
	void aFileUrlThatIsNoPathIsRefused(String address) throws IOException {
		assertAddressRefused(address);
	}

	/**
	 * A {@code file:} URL with a host is refused like one that names no path. On
	 * Windows it names a network share, which is an ordinary path there.
	 *
	 * @throws IOException if the address is no URL
	 */
	@Test
	@DisabledOnOs(OS.WINDOWS)
	void aFileUrlWithAHostIsRefused() throws IOException {
		assertAddressRefused("file://example.invalid/a.png");
	}

	/**
	 * Requires an address to be refused as URL and as URI, unless every path may be
	 * read.
	 *
	 * @param address the address
	 * @throws IOException if the address is no URL
	 */
	private void assertAddressRefused(String address) throws IOException {
		URI uri = URI.create(address);
		for (Call call : List.of(read(URL.class, uri.toURL()), read(URI.class, uri))) {
			set("pathsAllowedToBeRead", new String[0]);
			assertUnreadableNameDenied("read", call, "read");
			set("pathsAllowedToBeRead", new String[] { "*" });
			assertAllowed("read", call);
		}
	}

	/**
	 * Text that names no file is not refused for being no valid path: the name and
	 * the value of an attribute, the name of a resource, the parts of a temporary
	 * file's name, and what the code gives its own reader.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void textThatNamesNoFileMayBeUnreadable(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		grant(directory, ACTIONS);
		Class<?>[] attribute = { Path.class, String.class, Object.class, LinkOption[].class };
		assertAllowed("overwrite",
				method(Files.class, "setAttribute", attribute, null, file, "basic:\0name", "v\0", new LinkOption[0]));
		assertAllowed("overwrite",
				method(Files.class, "setAttribute", attribute, null, file, "dos:hidden", "yes", new LinkOption[0]));
		assertAllowed("read", resource(ClassLoader.class, getClass().getClassLoader(), "a\0b"));
		assertAllowed("create", method(File.class, "createTempFile",
				new Class<?>[] { String.class, String.class, File.class }, null, "a\0b", ".t\0", directory.toFile()));
		assertAllowed("read", constructor(StudentTextReader.class, new Class<?>[] { String.class }, "a\0b"));
		UserDefinedFileAttributeView view = Files.getFileAttributeView(file, UserDefinedFileAttributeView.class);
		Assumptions.assumeTrue(view != null, "this file system has no user-defined attributes");
		assertAllowed("overwrite", method(UserDefinedFileAttributeView.class, "write",
				new Class<?>[] { String.class, ByteBuffer.class }, view, "user\0name", ByteBuffer.allocate(0)));
	}

	/**
	 * The view of the JDK hands the name of an attribute on to a {@code write} of
	 * its own that takes a memory address, which instrumentation sees as well. The
	 * name is no path there either.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void anAttributeNameTheJdkHandsOnIsNoPath(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		grant(directory, ACTIONS);
		UserDefinedFileAttributeView view = Files.getFileAttributeView(file, UserDefinedFileAttributeView.class);
		Assumptions.assumeTrue(view != null, "this file system has no user-defined attributes");
		assertAllowed("overwrite", method(view.getClass(), "write",
				new Class<?>[] { String.class, long.class, int.class }, view, "tag", 0L, 0));
	}

	/**
	 * An XML parser given a {@code file:} address as text is checked against the
	 * file it names, a space or a code in it included, and not against a file of
	 * that odd name in the working folder. An address that names no file is
	 * refused.
	 *
	 * @param directory the test folder
	 * @throws Exception if the test file or the parser cannot be made
	 */
	@Test
	void anXmlAddressIsCheckedAsTheFileItNames(@TempDir Path directory) throws Exception {
		Path file = existing(Files.createDirectory(directory.resolve("with space")));
		String address = file.toUri().toString();
		for (String text : List.of(address, address.replace("%20", " "))) {
			grant(directory, "read");
			assertAllowed("read", parse(text));
			grant(Path.of("").toAbsolutePath(), "read");
			assertDenied("read", parse(text), "read", file, notListed());
		}
		assertUnreadableNameDenied("read", parse("file:///a.xml?b"), "read");
		assertUnreadableNameDenied("read", parse("file:/%zz.xml"), "read");
	}

	/**
	 * The JDK skips blanks and {@code url:} in front of an XML address, and takes
	 * {@code localhost} for this machine, so such an address is checked as the file
	 * it opens. A blank at its end leaves the name unclear, so it is refused.
	 *
	 * @param directory the test folder
	 * @throws Exception if the test file or the parser cannot be made
	 */
	@Test
	void anXmlAddressIsReadAsTheJdkReadsIt(@TempDir Path directory) throws Exception {
		Path file = existing(directory);
		String address = file.toUri().toString();
		String onThisMachine = address.replaceFirst("file:/+", "file://localhost/");
		for (String text : List.of(" " + address, "\t" + address, "\n " + address, "url:" + address, "URL:" + address,
				" \u0001uRl:" + address.replaceFirst("file", "FILE"), onThisMachine)) {
			grant(directory, "read");
			assertAllowed("read", parse(text));
			grant(Path.of("").toAbsolutePath(), "read");
			assertDenied("read", parse(text), "read", file, notListed());
		}
		for (Path granted : List.of(directory, file.getRoot())) {
			grant(granted, "read");
			assertUnreadableNameDenied("read", parse(address + " "), "read");
		}
		grant(file.getRoot(), "read");
		assertAllowed("read", parse(address));
	}

	/**
	 * A URL can name a file in ways a URI cannot: with a space, by a relative name,
	 * with {@code localhost} or with a part after a hash. It is checked as the file
	 * the JDK opens, and so is the same address given to an XML parser.
	 *
	 * @param directory the test folder
	 * @throws Exception if the test file or the parser cannot be made
	 */
	@Test
	void aFileUrlIsCheckedAsTheFileTheJdkOpens(@TempDir Path directory) throws Exception {
		Path file = existing(Files.createDirectory(directory.resolve("with space+")));
		String address = file.toUri().toString();
		for (String text : List.of(address.replace("%20", " "), address, address + "#part",
				address.replaceFirst("file:/+", "file://LocalHost/"))) {
			for (Call call : List.of(read(URL.class, new URL(text)), parse(text))) {
				grant(directory, "read");
				assertAllowed("read", call);
				grant(directory.resolve("other"), "read");
				assertDenied("read", call, "read", file, notListed());
			}
		}
		Path relative = Path.of("pom.xml").toAbsolutePath();
		for (Call call : List.of(read(URL.class, new URL("file:pom.xml")), parse("file:pom.xml"))) {
			grant(relative, "read");
			assertAllowed("read", call);
			grant(directory, "read");
			assertDenied("read", call, "read", relative, notListed());
		}
	}

	/**
	 * Some JDK classes open a URL by the text it gives. One whose text names
	 * another file than its parts, or whose handler the code made, cannot be
	 * judged, so only a rule for every path allows it.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void aFileUrlWhoseTextNamesAnotherFileIsRefused(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		String path = file.toUri().getPath();
		URLStreamHandler ownHandler = new URLStreamHandler() {
			@Override
			protected URLConnection openConnection(URL address) {
				return null;
			}

			@Override
			protected String toExternalForm(URL address) {
				throw new IllegalStateException("The check ran code of the submission");
			}
		};
		for (URL address : List.of(new URL(null, file.toUri().toString(), ownHandler),
				new URL("file", "", path + "?a?b"), new URL("file", "", "//localhost" + path))) {
			grant(directory, "read");
			assertUnreadableNameDenied("read", read(URL.class, address), "read");
		}
		assertAllowed("read", read(URL.class, new URL("file", "", path)));
	}

	/**
	 * What follows a question mark in a {@code file:} URL is no part of the file's
	 * name, except on Windows, where no name can hold a question mark.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	@DisabledOnOs(OS.WINDOWS)
	void theQueryOfAFileUrlIsNoPartOfTheName(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Call call = read(URL.class, new URL(file.toUri() + "?query"));
		grant(file, "read");
		assertAllowed("read", call);
		grant(directory.resolve("other"), "read");
		assertDenied("read", call, "read", file, notListed());
	}

	/**
	 * While the policy files are protected, as in every run with a policy, no
	 * change under an unreadable name is allowed, even with a rule for every path,
	 * since it could reach them. Reading stays allowed, and so do a change under an
	 * ordinary name and a text given to a class of the code, which names no file.
	 *
	 * @param directory the test folder
	 * @throws IOException if the policy file cannot be written
	 */
	@Test
	void noChangeUnderAnUnreadableNameWhilePolicyFilesAreProtected(@TempDir Path directory) throws IOException {
		String name = directory.resolve("a") + "\0b";
		Call write = constructor(FileOutputStream.class, new Class<?>[] { String.class }, name);
		Call delete = method(File.class, "delete", new Class<?>[0], new File(name));
		Call text = constructor(StudentTextWriter.class, new Class<?>[] { String.class }, "a\0b");
		grantEverything();
		assertAllowed("overwrite", write);
		assertAllowed("delete", delete);
		assertAllowed("create", text);
		protectedPolicy(directory);
		refusal("overwrite", write);
		refusal("delete", delete);
		assertAllowed("create", text);
		assertAllowed("read", read(String.class, name));
		assertAllowed("create", constructor(StudentTextWriter.class, new Class<?>[] { String.class }, "text"));
		assertAllowed("overwrite", constructor(FileOutputStream.class, new Class<?>[] { String.class },
				directory.resolve("other.txt").toString()));
	}

	/**
	 * A class of the code built on an image stream of the JDK opens the file its
	 * text names, so an unreadable name is refused there too. The classes are made
	 * here, so Ares did not prepare their {@code super(...)} call. Instrumentation
	 * refuses the opening inside the JDK class instead.
	 *
	 * @param directory the test folder
	 */
	@Test
	void anImageStreamOfTheCodeOpensANamedFile(@TempDir Path directory) {
		Map.of("read", FileImageInputStream.class, "overwrite", FileImageOutputStream.class)
				.forEach((action, parent) -> {
					Class<?> type = new ByteBuddy().subclass(parent, ConstructorStrategy.Default.NO_CONSTRUCTORS).make()
							.load(getClass().getClassLoader()).getLoaded();
					grant(directory, ACTIONS);
					assertAllowed(action,
							constructor(type, new Class<?>[] { String.class }, directory.resolve("a.png").toString()));
					String name = directory.resolve("a.png") + "\0";
					assertUnreadableNameDenied(action,
							fileSystemMode() == AOPMode.ASPECTJ
									? constructor(type, new Class<?>[] { String.class }, name)
									: constructor(RandomAccessFile.class, new Class<?>[] { File.class, String.class },
											new File(name), "read".equals(action) ? "r" : "rw"),
							action);
				});
	}

	/**
	 * The address an XML parser looks other files up from is not opened, so it is
	 * no path.
	 *
	 * @param directory the test folder
	 * @throws Exception if the parser cannot be made
	 */
	@Test
	void theBaseAddressOfAnXmlDocumentIsNoPath(@TempDir Path directory) throws Exception {
		grant(directory, "read");
		assertAllowed("read",
				method(DocumentBuilder.class, "parse", new Class<?>[] { InputStream.class, String.class },
						DocumentBuilderFactory.newInstance().newDocumentBuilder(), InputStream.nullInputStream(),
						"http://example.org/a\0.xml"));
	}

	/**
	 * On Windows a second colon opens the text of an existing file under a name
	 * Java cannot turn into a path. Reading and overwriting it that way are
	 * refused, and so is a name with a wildcard.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	@EnabledOnOs(OS.WINDOWS)
	void aWindowsStreamNameIsRefused(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		for (String name : List.of(file + "::$DATA", file + "?", file + " ")) {
			grant(directory, ACTIONS);
			assertThat(refusal("read", read(String.class, name))).hasMessageContaining(name);
			set("pathsAllowedToBeCreated", new String[] { "*" });
			assertThat(refusal("overwrite", constructor(FileOutputStream.class, new Class<?>[] { String.class }, name)))
					.hasMessageContaining(name);
		}
	}

	/**
	 * Requires a refusal of an unreadable name: it names the action, comes from
	 * Ares's own check and shows no control character.
	 *
	 * @param action the action the call counts as
	 * @param call   the call
	 * @param named  the action the message names
	 */
	private void assertUnreadableNameDenied(String action, Call call, String named) {
		SecurityException refused = refusal(action, call);
		assertThat(refused.getClass().getSimpleName()).isEqualTo("AresSecurityViolation");
		assertThat(refused.getMessage()).contains(Messages.localized("security.advice.action." + named));
		assertThat(refused.getMessage().chars().filter(Character::isISOControl).count()).isZero();
	}

	/**
	 * Describes an opening of a random access file by the text that names it.
	 *
	 * @param name the name
	 * @param mode the mode
	 * @return the call
	 */
	private static Call randomAccess(String name, String mode) {
		return constructor(RandomAccessFile.class, new Class<?>[] { String.class, String.class }, name, mode);
	}

	/**
	 * Describes the parsing of a document by the text that says where it is.
	 *
	 * @param address the text
	 * @return the call
	 * @throws ParserConfigurationException if the JDK has no parser
	 */
	private static Call parse(String address) throws ParserConfigurationException {
		return method(DocumentBuilder.class, "parse", new Class<?>[] { String.class },
				DocumentBuilderFactory.newInstance().newDocumentBuilder(), address);
	}
}
