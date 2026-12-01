package de.tum.cit.ase.ares.testutilities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.net.URI;
import java.net.URL;
import java.nio.channels.FileChannel;
import java.nio.channels.FileChannel.MapMode;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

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
	 * Creating a new file to write into asks the create list alone; for
	 * {@code Files.newOutputStream} the denial calls it overwriting.
	 *
	 * @param directory the test folder
	 */
	@Test
	void createNewWithWriteAsksOnlyTheCreateList(@TempDir Path directory) {
		Path missing = directory.resolve("new.txt");
		grant(directory, "create");
		assertAllowed("overwrite", open(missing, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE));
		grant(directory, "overwrite");
		assertDenied("overwrite", open(missing, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE), "overwrite",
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
	 * Writing with create-if-missing asks the overwrite list, also for a file that
	 * does not exist yet.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void createWithWriteAsksTheOverwriteList(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Path missing = directory.resolve("new.txt");
		grant(directory, "overwrite");
		assertAllowed("overwrite", open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE));
		grant(directory, "create");
		assertDenied("overwrite", open(missing, StandardOpenOption.CREATE, StandardOpenOption.WRITE), "overwrite",
				missing, missingRule("overwrite"));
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
	 * A write call with only create-if-missing still asks the overwrite list.
	 *
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@Test
	void writeWithOnlyCreateAsksTheOverwriteList(@TempDir Path directory) throws IOException {
		Path file = existing(directory);
		Path missing = directory.resolve("new.txt");
		grant(directory, "overwrite");
		assertAllowed("overwrite", open(file, StandardOpenOption.CREATE));
		grant(directory, "create");
		assertDenied("overwrite", open(missing, StandardOpenOption.CREATE), "overwrite", missing,
				missingRule("overwrite"));
	}

	/**
	 * A write call with only create-new keeps asking the create list, though the
	 * denial calls it overwriting.
	 *
	 * @param directory the test folder
	 */
	@Test
	void writeWithOnlyCreateNewAsksTheCreateList(@TempDir Path directory) {
		Path missing = directory.resolve("new.txt");
		grant(directory, "create");
		assertAllowed("overwrite", open(missing, StandardOpenOption.CREATE_NEW));
		grant(directory, "overwrite");
		assertDenied("overwrite", open(missing, StandardOpenOption.CREATE_NEW), "overwrite", missing,
				missingRule("create"));
	}

	/**
	 * Open options handed over as a set are found as well as an array.
	 *
	 * @param directory the test folder
	 */
	@Test
	void optionsInASetAreFound(@TempDir Path directory) {
		Path missing = directory.resolve("new.txt");
		Set<OpenOption> options = Set.copyOf(EnumSet.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE));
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
	 * Without appending, a stream counts as overwriting; with appending, it stays a
	 * create. Both are named as overwriting the file.
	 *
	 * @param writer    whether to use a file writer instead of a stream
	 * @param directory the test folder
	 * @throws IOException if the test file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void theAppendFlagDecidesTheList(boolean writer, @TempDir Path directory) throws IOException {
		Path file = existing(directory);
		grant(directory, "create");
		assertDenied("create", appending(writer, file, false), "overwrite", file, missingRule("overwrite"));
		grant(directory, "overwrite");
		assertDenied("create", appending(writer, file, true), "overwrite", file, missingRule("create"));
	}

	/**
	 * A create denial of a call that writes names it as overwriting; a plain create
	 * keeps its own name.
	 *
	 * @param method    the method of {@code Files}, or a class name for a
	 *                  constructor
	 * @param directory the test folder
	 */
	@ParameterizedTest
	@ValueSource(strings = { "newOutputStream", "newBufferedWriter", "java.io.PrintWriter", "createFile" })
	void aWritingCreateIsNamedAsOverwriting(String method, @TempDir Path directory) {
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
		assertDenied("create", call, "createFile".equals(method) ? "create" : "overwrite", missing,
				missingRule("create"));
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
		SecurityException refused = refusal("inspect", read(Path.class, Path.of("unused.txt").toAbsolutePath()));
		assertThat(refused.getMessage())
				.isEqualTo(Messages.localized("security.advice.file.system.unknown.action", "inspect"));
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
	 * Sets one advice setting for the backend under test.
	 *
	 * @param name  the setting
	 * @param value its value
	 */
	private void set(String name, Object value) {
		JavaAOPTestCase.setJavaAdviceSettingValue(name, value, "ARCHUNIT", fileSystemMode().name());
	}

	/**
	 * Lists one path for the given actions and leaves the lists of all other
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
		String signature = Arrays.stream(types).map(Class::getTypeName).collect(Collectors.joining(",", "(", ")"));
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
}
