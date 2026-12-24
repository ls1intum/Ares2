package de.tum.cit.ase.ares.testutilities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.Toolkit;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.channels.FileChannel;
import java.nio.channels.FileChannel.MapMode;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.WritableByteChannel;
import java.nio.file.CopyOption;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.FileAttribute;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;
import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJFileSystemAdviceDefinitions;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceFileSystemToolbox;
import de.tum.cit.ase.ares.api.localization.Messages;

import example.student.BaselineAdviceProbe;
import example.student.BaselineAdviceProbe.Call;
import example.student.StudentFile;
import example.student.StudentFileSystemView;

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
	 * check that asks it inside its guard shows.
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
		 * Fails the test.
		 *
		 * @param name the resource name
		 * @return never
		 */
		@Override
		public java.io.InputStream getResourceAsStream(String name) {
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
	 * refused unless every path may be overwritten, since the check cannot see
	 * which folder the stream has open.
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
				.hasMessageContaining("Files.readAttributes");
		refusal("overwrite", attributeView());
		grant(directory, "overwrite");
		assertAllowed("overwrite", attributeView(file));
		refusal("overwrite", attributeView());
		set(settingOf("overwrite"), new String[] { "*" });
		assertAllowed("overwrite", attributeView(relative));
		assertAllowed("overwrite", attributeView());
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
	 * Creates a hard link, or skips the test where hard links cannot be made.
	 *
	 * @param link   where the link goes
	 * @param target the existing file
	 * @return the link
	 */
	private static Path hardLink(Path link, Path target) {
		try {
			return Files.createLink(link, target);
		} catch (IOException | UnsupportedOperationException | SecurityException unsupported) {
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
	 * file, in whatever order the language puts them.
	 *
	 * @param named  the action
	 * @param target the file
	 * @return the parts of the message
	 */
	private static String[] deniedAction(String named, Path target) {
		return Messages.localized("security.advice.illegal.file.execution", MARKER,
				Messages.localized("security.advice.action." + named), target.toAbsolutePath().normalize(), MARKER,
				MARKER).split(MARKER, -1);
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
	 * Creates a symbolic link, or skips the test where links cannot be made.
	 *
	 * @param link   where the link goes
	 * @param target what it leads to
	 * @return the link
	 */
	private static Path link(Path link, Path target) {
		try {
			return Files.createSymbolicLink(link, target);
		} catch (IOException | UnsupportedOperationException | SecurityException unsupported) {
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
	 * @param file the file, as given to the stream
	 * @return the call
	 */
	private static Call attributeView(Path file) {
		return method(SecureDirectoryStream.class, "getFileAttributeView",
				new Class<?>[] { Object.class, Class.class, LinkOption[].class }, secureDirectoryStream(), file,
				BasicFileAttributeView.class, new LinkOption[0]);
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
		assertThat(pathOf(new URL("file:/a b/c.txt"))).isNull();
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
}
