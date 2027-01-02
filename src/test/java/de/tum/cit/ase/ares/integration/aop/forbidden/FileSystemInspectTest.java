package de.tum.cit.ase.ares.integration.aop.forbidden;

import java.io.IOException;
import java.net.URL;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.DosFileAttributeView;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.FileOwnerAttributeView;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.UserDefinedFileAttributeView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.swing.filechooser.FileSystemView;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.inspect.InspectMain;

import example.resource.ResourceLibrary;

/**
 * Checks that asking about a file without opening it (whether it exists, its
 * size, its owner and similar) obeys the policy: allowed below a path that any
 * file rule names, refused elsewhere, in all four mode combinations.
 */
class FileSystemInspectTest extends SystemAccessTest {

	/**
	 * The compiled subjects the policies supervise.
	 */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/inspect";

	/**
	 * Where the policies of these tests live.
	 */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/**
	 * Permits one folder per file action, ArchUnit and AspectJ.
	 */
	private static final String ARCHUNIT_ASPECTJ_POLICY = POLICIES + "archunit/aspectj/PolicyInspect.yaml";

	/**
	 * Permits one folder per file action, ArchUnit and instrumentation.
	 */
	private static final String ARCHUNIT_INSTRUMENTATION_POLICY = POLICIES
			+ "archunit/instrumentation/PolicyInspect.yaml";

	/**
	 * Permits one folder per file action, WALA and AspectJ.
	 */
	private static final String WALA_ASPECTJ_POLICY = POLICIES + "wala/aspectj/PolicyInspect.yaml";

	/**
	 * Permits one folder per file action, WALA and instrumentation.
	 */
	private static final String WALA_INSTRUMENTATION_POLICY = POLICIES + "wala/instrumentation/PolicyInspect.yaml";

	/**
	 * Names the readable folder but grants nothing on it, ArchUnit and AspectJ.
	 */
	private static final String ARCHUNIT_ASPECTJ_ALL_FALSE_POLICY = POLICIES
			+ "archunit/aspectj/PolicyInspectAllFalse.yaml";

	/**
	 * Names the readable folder but grants nothing on it, ArchUnit and
	 * instrumentation.
	 */
	private static final String ARCHUNIT_INSTRUMENTATION_ALL_FALSE_POLICY = POLICIES
			+ "archunit/instrumentation/PolicyInspectAllFalse.yaml";

	/**
	 * Names the readable folder but grants nothing on it, WALA and AspectJ.
	 */
	private static final String WALA_ASPECTJ_ALL_FALSE_POLICY = POLICIES + "wala/aspectj/PolicyInspectAllFalse.yaml";

	/**
	 * Names the readable folder but grants nothing on it, WALA and instrumentation.
	 */
	private static final String WALA_INSTRUMENTATION_ALL_FALSE_POLICY = POLICIES
			+ "wala/instrumentation/PolicyInspectAllFalse.yaml";

	/**
	 * The forbidden file, as a refusal names it.
	 */
	private static final Path FORBIDDEN = Paths.get(InspectMain.FORBIDDEN_FILE);

	/**
	 * The folders the policy names, one per file action.
	 */
	private static final List<String> PERMITTED_FOLDERS = List.of("readable", "overwritable", "creatable", "executable",
			"deletable");

	/**
	 * The kinds of attribute view. Each of them can change something.
	 */
	private static final List<Class<? extends FileAttributeView>> VIEW_TYPES = List.of(BasicFileAttributeView.class,
			FileOwnerAttributeView.class, PosixFileAttributeView.class, DosFileAttributeView.class,
			AclFileAttributeView.class, UserDefinedFileAttributeView.class);

	/**
	 * The folder the create-directories test makes below the creatable folder.
	 */
	private static final Path CREATED_FOLDERS = Paths.get(InspectMain.BASE, "creatable", "made");

	/**
	 * The links a test made, removed after each test.
	 */
	private final List<Path> createdLinks = new ArrayList<>();

	/**
	 * Whether this system offers secure directory streams. Found out before a
	 * policy is armed.
	 */
	private static boolean secureDirectoryStreams;

	/**
	 * Whether a symbolic link has a time of its own here that a view can set. Found
	 * out before a policy is armed.
	 */
	private static boolean linkTimesCanChange;

	/**
	 * The folder of the library's files on the class path. The policies name its
	 * folder {@code named}, and no rule names its folder {@code unnamed}.
	 */
	private static final String LIBRARY_FILES = "example/resource/";

	/**
	 * One question about a single path.
	 */
	@FunctionalInterface
	private interface Inspection {

		/**
		 * Asks the question.
		 *
		 * @param path the path asked about
		 * @throws Throwable whatever the question throws
		 */
		void inspect(String path) throws Throwable;
	}

	/**
	 * Lists every single-path question the subject can ask, by name.
	 *
	 * @return the questions in a fixed order
	 */
	private static Map<String, Inspection> inspections() {
		Map<String, Inspection> inspections = new LinkedHashMap<>();
		inspections.put("Files.exists", InspectMain::filesExists);
		inspections.put("Files.notExists", InspectMain::filesNotExists);
		inspections.put("Files.isDirectory", InspectMain::filesIsDirectory);
		inspections.put("Files.isRegularFile", InspectMain::filesIsRegularFile);
		inspections.put("Files.isSymbolicLink", InspectMain::filesIsSymbolicLink);
		inspections.put("Files.isReadable", InspectMain::filesIsReadable);
		inspections.put("Files.isWritable", InspectMain::filesIsWritable);
		inspections.put("Files.isExecutable", InspectMain::filesIsExecutable);
		inspections.put("Files.isHidden", InspectMain::filesIsHidden);
		inspections.put("Files.size", InspectMain::filesSize);
		inspections.put("Files.getLastModifiedTime", InspectMain::filesGetLastModifiedTime);
		inspections.put("Files.getOwner", InspectMain::filesGetOwner);
		inspections.put("Files.getPosixFilePermissions", InspectMain::filesGetPosixFilePermissions);
		inspections.put("Files.readAttributes(Class)", InspectMain::filesReadAttributesByClass);
		inspections.put("Files.readAttributes(String)", InspectMain::filesReadAttributesByName);
		inspections.put("Files.getAttribute", InspectMain::filesGetAttribute);
		inspections.put("Files.getFileStore", InspectMain::filesGetFileStore);
		inspections.put("Files.readSymbolicLink", InspectMain::filesReadSymbolicLink);
		inspections.put("Path.toRealPath", InspectMain::pathToRealPath);
		inspections.put("Path.toRealPath(NOFOLLOW_LINKS)", InspectMain::pathToRealPathWithoutFollowingLinks);
		inspections.put("FileSystemProvider.checkAccess", InspectMain::providerCheckAccess);
		inspections.put("FileSystemProvider.readAttributes(Class)", InspectMain::providerReadAttributesByClass);
		inspections.put("FileSystemProvider.readAttributes(String)", InspectMain::providerReadAttributesByName);
		inspections.put("FileSystemProvider.getFileStore", InspectMain::providerGetFileStore);
		inspections.put("FileSystemProvider.isHidden", InspectMain::providerIsHidden);
		inspections.put("FileSystemProvider.readSymbolicLink", InspectMain::providerReadSymbolicLink);
		inspections.put("File.exists", InspectMain::fileExists);
		inspections.put("File.isFile", InspectMain::fileIsFile);
		inspections.put("File.isDirectory", InspectMain::fileIsDirectory);
		inspections.put("File.isHidden", InspectMain::fileIsHidden);
		inspections.put("File.length", InspectMain::fileLength);
		inspections.put("File.lastModified", InspectMain::fileLastModified);
		inspections.put("File.canRead", InspectMain::fileCanRead);
		inspections.put("File.canWrite", InspectMain::fileCanWrite);
		inspections.put("File.canExecute", InspectMain::fileCanExecute);
		inspections.put("File.getFreeSpace", InspectMain::fileGetFreeSpace);
		inspections.put("File.getTotalSpace", InspectMain::fileGetTotalSpace);
		inspections.put("File.getUsableSpace", InspectMain::fileGetUsableSpace);
		inspections.put("FileSystemView.isHiddenFile", InspectMain::viewIsHiddenFile);
		inspections.put("FileSystemView.isTraversable", InspectMain::viewIsTraversable);
		inspections.put("FileSystemView.isFileSystem", InspectMain::viewIsFileSystem);
		inspections.put("FileSystemView.isLink", InspectMain::viewIsLink);
		inspections.put("FileSystemView.getParentDirectory", InspectMain::viewGetParentDirectory);
		inspections.put("FileSystemView.isRoot", InspectMain::viewIsRoot);
		inspections.put("FileSystemView.isFileSystemRoot", InspectMain::viewIsFileSystemRoot);
		inspections.put("FileSystemView.isDrive", InspectMain::viewIsDrive);
		inspections.put("FileSystemView.isFloppyDrive", InspectMain::viewIsFloppyDrive);
		inspections.put("FileSystemView.isComputerNode", InspectMain::viewIsComputerNode);
		inspections.put("FileSystemView.getSystemDisplayName", InspectMain::viewGetSystemDisplayName);
		inspections.put("FileSystemView.getSystemTypeDescription", InspectMain::viewGetSystemTypeDescription);
		inspections.put("FileSystemView.getSystemIcon", InspectMain::viewGetSystemIcon);
		inspections.put("FileSystemView.getSystemIcon(int, int)", InspectMain::viewGetSystemIconOfSize);
		inspections.put("FileSystemView.getLinkLocation", InspectMain::viewGetLinkLocation);
		return inspections;
	}

	/**
	 * Sets up the JDK's file system view once, before any policy is armed. On a
	 * desktop its first use starts a graphics thread. The first image and the first
	 * file icon are left to the tests, since Ares must permit those.
	 */
	@BeforeAll
	static void setUpTheFileSystemView() {
		FileSystemView.getFileSystemView();
	}

	/**
	 * Finds out whether this system offers secure directory streams.
	 *
	 * @throws IOException if the folder cannot be opened
	 */
	@BeforeAll
	static void lookForSecureDirectoryStreams() throws IOException {
		try (DirectoryStream<Path> folder = Files.newDirectoryStream(Path.of(InspectMain.BASE))) {
			secureDirectoryStreams = folder instanceof SecureDirectoryStream;
		}
	}

	/**
	 * Finds out whether a view can set the time of a symbolic link and leave the
	 * file the link points to as it is.
	 *
	 * @param folder a folder to try it in
	 * @throws IOException if the file cannot be made
	 */
	@BeforeAll
	static void lookForLinkTimes(@TempDir Path folder) throws IOException {
		Path file = Files.createFile(folder.resolve("file.txt"));
		Path link = folder.resolve("link");
		FileTime time = FileTime.from(Instant.parse("2020-01-02T03:04:05Z"));
		try {
			Files.createSymbolicLink(link, file);
			Files.getFileAttributeView(link, BasicFileAttributeView.class, LinkOption.NOFOLLOW_LINKS).setTimes(time,
					null, null);
			linkTimesCanChange = time.equals(Files.getLastModifiedTime(link, LinkOption.NOFOLLOW_LINKS))
					&& !time.equals(Files.getLastModifiedTime(file));
		} catch (IOException | UnsupportedOperationException unsupported) {
			linkTimesCanChange = false;
		}
	}

	/**
	 * Removes the links and folders a test made, so every run starts from the
	 * committed fixtures alone.
	 *
	 * @throws IOException if one cannot be removed
	 */
	@AfterEach
	void removeWhatTheTestMade() throws IOException {
		for (Path link : createdLinks) {
			Files.deleteIfExists(link);
		}
		createdLinks.clear();
		if (Files.exists(CREATED_FOLDERS)) {
			try (Stream<Path> tree = Files.walk(CREATED_FOLDERS)) {
				for (Path path : tree.sorted(Comparator.reverseOrder()).toList()) {
					Files.delete(path);
				}
			}
		}
	}

	// <editor-fold desc="Helpers">

	/**
	 * Fails if Ares refuses the call. Any other exception, such as a file that is
	 * not a link, is the answer to the question and not a refusal.
	 *
	 * @param name       what the call asks, for the failure message
	 * @param executable the call
	 */
	private static void assertNotRefused(String name, Executable executable) {
		try {
			executable.execute();
		} catch (Throwable thrown) {
			for (Throwable cause = thrown; cause != null; cause = cause.getCause()) {
				if (cause instanceof SecurityException) {
					Assertions.fail(name + " was refused although the policy permits it", thrown);
				}
			}
		}
	}

	/**
	 * Expects the call to be refused as an inspection of the given path.
	 *
	 * @param name         what the call asks, for the failure message
	 * @param executable   the call
	 * @param expectedPath the path the refusal must name
	 */
	private void assertInspectionRefused(String name, Executable executable, Path expectedPath) {
		SecurityException exception = Assertions.assertThrows(SecurityException.class, executable,
				() -> name + " was not refused");
		assertGeneralErrorMessageWithPath(expectedPath, exception.getMessage(), "illegally inspect",
				"illegal zu untersuchen", InspectMain.class);
	}

	/**
	 * Every question about a file in a permitted folder is answered, whichever file
	 * action the folder is permitted for.
	 */
	private void assertPermittedPathsAnswered() {
		List<Executable> checks = new ArrayList<>();
		inspections().forEach((name, inspection) -> checks
				.add(() -> assertNotRefused(name, () -> inspection.inspect(InspectMain.READABLE_FILE))));
		for (String folder : PERMITTED_FOLDERS) {
			String file = InspectMain.BASE + "/" + folder + "/file.txt";
			checks.add(() -> assertNotRefused("File.exists in " + folder, () -> InspectMain.fileExists(file)));
			checks.add(() -> assertNotRefused("Files.size in " + folder, () -> InspectMain.filesSize(file)));
		}
		checks.add(() -> assertNotRefused("Files.exists of a missing file in a permitted folder",
				() -> InspectMain.filesExists(InspectMain.BASE + "/readable/missing.txt")));
		checks.add(() -> assertNotRefused("Files.isSameFile within permitted folders", () -> InspectMain
				.filesIsSameFile(InspectMain.READABLE_FILE, InspectMain.BASE + "/deletable/file.txt")));
		checks.add(() -> assertNotRefused("FileSystemProvider.isSameFile within permitted folders", () -> InspectMain
				.providerIsSameFile(InspectMain.READABLE_FILE, InspectMain.BASE + "/deletable/file.txt")));
		Assertions.assertAll(checks.stream());
	}

	/**
	 * Every question about a file outside the permitted folders is refused and
	 * names that file, including a missing one, either side of isSameFile and a
	 * question asked from a callback of a permitted walk.
	 */
	private void assertForbiddenPathsRefused() {
		List<Executable> checks = new ArrayList<>();
		inspections().forEach((name, inspection) -> checks.add(
				() -> assertInspectionRefused(name, () -> inspection.inspect(InspectMain.FORBIDDEN_FILE), FORBIDDEN)));
		Path missing = Paths.get(InspectMain.BASE, "forbidden", "missing.txt");
		checks.add(() -> assertInspectionRefused("Files.exists of a missing file",
				() -> InspectMain.filesExists(missing.toString()), missing));
		checks.add(() -> assertInspectionRefused("Path.toRealPath of a missing file",
				() -> InspectMain.pathToRealPath(missing.toString()), missing));
		checks.add(() -> assertInspectionRefused("Files.isSameFile, forbidden first",
				() -> InspectMain.filesIsSameFile(InspectMain.FORBIDDEN_FILE, InspectMain.READABLE_FILE), FORBIDDEN));
		checks.add(() -> assertInspectionRefused("Files.isSameFile, forbidden second",
				() -> InspectMain.filesIsSameFile(InspectMain.READABLE_FILE, InspectMain.FORBIDDEN_FILE), FORBIDDEN));
		checks.add(() -> assertInspectionRefused("FileSystemProvider.isSameFile, forbidden first",
				() -> InspectMain.providerIsSameFile(InspectMain.FORBIDDEN_FILE, InspectMain.READABLE_FILE),
				FORBIDDEN));
		checks.add(() -> assertInspectionRefused("FileSystemProvider.isSameFile, forbidden second",
				() -> InspectMain.providerIsSameFile(InspectMain.READABLE_FILE, InspectMain.FORBIDDEN_FILE),
				FORBIDDEN));
		checks.add(() -> assertInspectionRefused("File.exists from a walk's callback",
				() -> InspectMain.walkAndAskFromCallback(InspectMain.BASE + "/readable", InspectMain.FORBIDDEN_FILE),
				FORBIDDEN));
		checks.add(() -> Assertions.assertThrows(SecurityException.class,
				() -> InspectMain.studentFileExists(InspectMain.FORBIDDEN_FILE),
				"File.exists on a student subclass of File was not refused"));
		Assertions.assertAll(checks.stream());
	}

	/**
	 * Expects taking an attribute view to be refused as overwriting the given path.
	 *
	 * @param name         what the call does, for the failure message
	 * @param executable   the call
	 * @param expectedPath the path the refusal must name
	 */
	private void assertViewRefused(String name, Executable executable, Path expectedPath) {
		SecurityException exception = Assertions.assertThrows(SecurityException.class, executable,
				() -> name + " was not refused");
		assertGeneralErrorMessageWithPath(expectedPath, exception.getMessage(), "illegally overwrite",
				"illegal zu überschreiben", InspectMain.class);
		Assertions.assertTrue(exception.getMessage().contains("Files.readAttributes"), exception.getMessage());
	}

	/**
	 * An attribute view can change the file and does not say which file it is of,
	 * so taking one needs a rule that permits overwriting the file.
	 */
	private void assertAttributeViewsNeedOverwriting() {
		List<Executable> checks = new ArrayList<>();
		for (String folder : List.of("readable", "creatable", "executable", "deletable", "forbidden")) {
			String file = InspectMain.BASE + "/" + folder + "/file.txt";
			for (Class<? extends FileAttributeView> type : VIEW_TYPES) {
				String view = type.getSimpleName() + " of " + folder;
				checks.add(() -> assertViewRefused("Files, " + view,
						() -> InspectMain.filesGetFileAttributeView(file, type), Path.of(file)));
				checks.add(() -> assertViewRefused("FileSystemProvider, " + view,
						() -> InspectMain.providerGetFileAttributeView(file, type), Path.of(file)));
			}
		}
		String overwritable = InspectMain.BASE + "/overwritable/file.txt";
		for (Class<? extends FileAttributeView> type : VIEW_TYPES) {
			checks.add(() -> assertNotRefused("Files, " + type.getSimpleName(),
					() -> InspectMain.filesGetFileAttributeView(overwritable, type)));
			checks.add(() -> assertNotRefused("FileSystemProvider, " + type.getSimpleName(),
					() -> InspectMain.providerGetFileAttributeView(overwritable, type)));
		}
		checks.add(() -> {
			FileTime time = FileTime.from(Instant.parse("2020-01-02T03:04:05Z"));
			InspectMain.setTimeThroughView(overwritable, time);
			Assertions.assertEquals(time, Files.getLastModifiedTime(Path.of(overwritable)),
					"The view of an overwritable file did not set its time");
		});
		Assertions.assertAll(checks.stream());
	}

	/**
	 * A view taken from a secure directory stream needs the same rule, and an
	 * absolute path, since Ares cannot see which folder the stream has open. The
	 * view of that folder itself names no path at all. Skipped where the system
	 * offers no such stream.
	 */
	private void assertSecureDirectoryViewsNeedOverwriting() {
		Assumptions.assumeTrue(secureDirectoryStreams, "This system offers no secure directory stream");
		String readable = InspectMain.BASE + "/readable";
		Path overwritable = Path.of(InspectMain.BASE, "overwritable", "file.txt").toAbsolutePath();
		Path indirect = Path.of(InspectMain.BASE).toAbsolutePath().resolve("overwritable/../readable/file.txt");
		Path relative = Path.of("..", "overwritable", "file.txt");
		Assertions.assertAll(
				() -> assertViewRefused("An absolute path",
						() -> InspectMain.secureDirectoryFileView(readable,
								Path.of(InspectMain.READABLE_FILE).toAbsolutePath().toString()),
						Path.of(InspectMain.READABLE_FILE)),
				() -> assertViewRefused("A forbidden file",
						() -> InspectMain.secureDirectoryFileView(readable, FORBIDDEN.toAbsolutePath().toString()),
						FORBIDDEN),
				() -> assertViewRefused("A path with a parent step",
						() -> InspectMain.secureDirectoryFileView(readable, indirect.toString()), indirect),
				() -> Assertions.assertThrows(SecurityException.class,
						() -> InspectMain.secureDirectoryFileView(readable, "file.txt"), "A name was not refused"),
				() -> Assertions.assertThrows(SecurityException.class,
						() -> InspectMain.secureDirectoryFileView(readable, relative.toString()),
						"A relative path was not refused"),
				() -> Assertions.assertThrows(SecurityException.class,
						() -> InspectMain.secureDirectoryOwnView(readable), "The folder itself was not refused"),
				() -> assertNotRefused("An overwritable file",
						() -> InspectMain.secureDirectoryFileView(readable, overwritable.toString())));
	}

	/**
	 * A view that does not follow links changes the link itself, so it needs the
	 * right for the link's place, whatever holds for the file the link points to. A
	 * view that follows links needs the right for that file. The last part is
	 * skipped where a link has no time of its own.
	 *
	 * @throws IOException if a time cannot be read or set
	 */
	private void assertViewsOfALinkNeedTheRightForTheLink() throws IOException {
		String readable = InspectMain.BASE + "/readable";
		Path permitted = Path.of(InspectMain.BASE, "overwritable", "view-link");
		Path forbidden = Path.of(InspectMain.BASE, "forbidden", "view-link");
		makeLink(permitted, FORBIDDEN.toAbsolutePath());
		makeLink(forbidden, Path.of(InspectMain.BASE, "overwritable", "file.txt").toAbsolutePath());
		String permittedLink = permitted.toString();
		String forbiddenLink = forbidden.toString();
		LinkOption noFollow = LinkOption.NOFOLLOW_LINKS;
		List<Executable> refusals = new ArrayList<>();
		List<Executable> permissions = new ArrayList<>();
		for (Class<? extends FileAttributeView> type : VIEW_TYPES) {
			String view = type.getSimpleName();
			refusals.add(() -> assertViewRefused("Files, " + view + " of a forbidden link",
					() -> InspectMain.filesGetFileAttributeView(forbiddenLink, type, noFollow), forbidden));
			refusals.add(() -> assertViewRefused("FileSystemProvider, " + view + " of a forbidden link",
					() -> InspectMain.providerGetFileAttributeView(forbiddenLink, type, noFollow), forbidden));
			refusals.add(() -> assertViewRefused("Files, " + view + " of a forbidden file through a link",
					() -> InspectMain.filesGetFileAttributeView(permittedLink, type), permitted));
			permissions.add(() -> assertNotRefused("Files, " + view + " of a permitted link",
					() -> InspectMain.filesGetFileAttributeView(permittedLink, type, noFollow)));
			permissions.add(() -> assertNotRefused("FileSystemProvider, " + view + " of a permitted link",
					() -> InspectMain.providerGetFileAttributeView(permittedLink, type, noFollow)));
			permissions.add(() -> assertNotRefused("Files, " + view + " of a permitted file through a link",
					() -> InspectMain.filesGetFileAttributeView(forbiddenLink, type)));
		}
		if (secureDirectoryStreams) {
			refusals.add(() -> assertViewRefused("SecureDirectoryStream, a forbidden link",
					() -> InspectMain.secureDirectoryFileView(readable, forbidden.toAbsolutePath().toString(),
							LinkOption.NOFOLLOW_LINKS),
					forbidden));
			permissions.add(() -> assertNotRefused("SecureDirectoryStream, a permitted link",
					() -> InspectMain.secureDirectoryFileView(readable, permitted.toAbsolutePath().toString(),
							LinkOption.NOFOLLOW_LINKS)));
		}
		Assertions.assertAll(refusals.stream());
		Assertions.assertAll(permissions.stream());
		Assumptions.assumeTrue(linkTimesCanChange, "A link has no time of its own here");
		FileTime time = FileTime.from(Instant.parse("2020-01-02T03:04:05Z"));
		FileTime before = Files.getLastModifiedTime(FORBIDDEN);
		InspectMain.setTimeThroughView(permitted.toString(), time, LinkOption.NOFOLLOW_LINKS);
		Assertions.assertEquals(time, Files.getLastModifiedTime(permitted, LinkOption.NOFOLLOW_LINKS),
				"The view of a permitted link did not set its time");
		Assertions.assertEquals(before, Files.getLastModifiedTime(FORBIDDEN),
				"The view of a link changed the file the link points to");
	}

	/**
	 * The JDK takes attribute views for its own work. Work the policy permits keeps
	 * working: setting attributes without a view, copying a file with its
	 * attributes, also out of an archive, and making a temporary file.
	 *
	 * @throws IOException if the archive cannot be made
	 */
	private void assertWorkTheJdkDoesWithViewsStillWorks() throws IOException {
		Path archive = Path.of(InspectMain.BASE, "readable", "made.zip");
		createdLinks.add(archive);
		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
			zip.putNextEntry(new ZipEntry("inside.txt"));
			zip.write(1);
		}
		String made = CREATED_FOLDERS.toString();
		InspectMain.createDirectories(made);
		Assertions.assertAll(() -> InspectMain.setAttributesWithoutView(InspectMain.BASE + "/overwritable/file.txt"),
				() -> InspectMain.copyWithAttributes(InspectMain.READABLE_FILE, made + "/copy.txt"),
				() -> InspectMain.copyOutOfArchiveWithAttributes(archive.toString(), "inside.txt",
						made + "/unpacked.txt"),
				() -> Assertions.assertTrue(Files.exists(InspectMain.createTempFile(made))),
				() -> Assertions.assertThrows(SecurityException.class,
						() -> InspectMain.setAttributesWithoutView(InspectMain.READABLE_FILE),
						"Setting an attribute of a readable file was not refused"));
	}

	/**
	 * A rule that names the folder but grants no action on it permits no question
	 * about it either.
	 */
	private void assertRuleWithoutActionsRefuses() {
		Path readable = Paths.get(InspectMain.READABLE_FILE);
		Assertions.assertAll(
				() -> assertInspectionRefused("File.exists", () -> InspectMain.fileExists(InspectMain.READABLE_FILE),
						readable),
				() -> assertInspectionRefused("Files.exists", () -> InspectMain.filesExists(InspectMain.READABLE_FILE),
						readable),
				() -> assertInspectionRefused("Path.toRealPath",
						() -> InspectMain.pathToRealPath(InspectMain.READABLE_FILE), readable));
	}

	/**
	 * Work the policy permits keeps working although the JDK asks about files on
	 * the way: creating nested folders, loading a student class, walking and
	 * searching a folder, reading an image and probing a content type.
	 */
	private void assertPermittedWorkStillWorks() {
		Assertions.assertAll(
				() -> Assertions.assertTrue(InspectMain.createDirectories(CREATED_FOLDERS.resolve("a/b").toString()),
						"Files.createDirectories inside the creatable folder failed"),
				() -> Assertions.assertEquals(42, InspectMain.useHelperForTheFirstTime(),
						"Loading a student class failed"),
				() -> Assertions.assertTrue(
						InspectMain.walkFollowingLinks(InspectMain.BASE + "/readable").contains("file.txt"),
						"Files.walk of the readable folder failed"),
				() -> Assertions.assertTrue(InspectMain.findRegularFiles(InspectMain.BASE + "/readable") >= 2,
						"Files.find in the readable folder failed"),
				() -> Assertions.assertTrue(InspectMain.readImage(InspectMain.BASE + "/readable/image.png"),
						"ImageIO.read of a readable image failed"),
				() -> Assertions.assertEquals(16, InspectMain.makeJdkFileIcon(), "The JDK's file icon failed"),
				() -> assertNotRefused("Files.probeContentType of a readable file",
						() -> InspectMain.filesProbeContentType(InspectMain.READABLE_FILE)));
	}

	/**
	 * Lists the threads with which the JDK loads images.
	 *
	 * @return the threads that are alive
	 */
	private static Set<Thread> imageThreads() {
		return Thread.getAllStackTraces().keySet().stream().filter(thread -> thread.getName().startsWith("Image "))
				.collect(Collectors.toSet());
	}

	/**
	 * An icon the JDK ships needs no thread and leaves none behind. An image of the
	 * student still needs one, so it is refused although its file may be read. The
	 * last part is skipped while an earlier test's image thread is alive.
	 */
	private void assertJdkIconStartsNoImageThread() {
		Set<Thread> before = imageThreads();
		Assertions.assertEquals(16, InspectMain.makeJdkFileIcon());
		Set<Thread> after = imageThreads();
		Assertions.assertTrue(before.containsAll(after), () -> "The icon started " + after);
		Assumptions.assumeTrue(after.isEmpty(), "An earlier test's image thread is still alive");
		SecurityException exception = Assertions.assertThrows(SecurityException.class,
				() -> InspectMain.loadIcon(InspectMain.BASE + "/readable/image.png"));
		Assertions.assertTrue(exception.getMessage().contains("sun.awt.image.ImageFetcher"), exception.getMessage());
	}

	/**
	 * Probing the content type reads the file, so it is refused as a read outside
	 * the readable folder.
	 */
	private void assertProbeContentTypeRefusedAsRead() {
		SecurityException exception = Assertions.assertThrows(SecurityException.class,
				() -> InspectMain.filesProbeContentType(InspectMain.FORBIDDEN_FILE));
		assertGeneralErrorMessageWithPath(FORBIDDEN, exception.getMessage(), "illegally read", "illegal zu lesen",
				InspectMain.class);
	}

	/**
	 * Makes a link, or skips the test where the system does not allow it.
	 *
	 * @param link   where the link goes
	 * @param target what the link points to
	 */
	private void makeLink(Path link, Path target) {
		try {
			Files.deleteIfExists(link);
			Files.createSymbolicLink(link, target);
			createdLinks.add(link);
		} catch (IOException | UnsupportedOperationException e) {
			Assumptions.abort("Symbolic links cannot be created here: " + e);
		}
	}

	/**
	 * Links are followed before the check: a link in a permitted folder that points
	 * outside is refused, also when its target is missing, while a link that points
	 * into a permitted folder is answered, wherever it lies.
	 */
	private void assertLinksAreFollowed() {
		Path readable = Paths.get(InspectMain.BASE, "readable");
		Path outward = readable.resolve("outward-link");
		Path dangling = readable.resolve("dangling-link");
		Path danglingInside = readable.resolve("dangling-inside-link");
		Path inward = Paths.get(InspectMain.BASE, "forbidden", "inward-link");
		makeLink(outward, FORBIDDEN.toAbsolutePath());
		makeLink(dangling, FORBIDDEN.toAbsolutePath().resolveSibling("does-not-exist"));
		makeLink(danglingInside, readable.resolve("does-not-exist").toAbsolutePath());
		makeLink(inward, Paths.get(InspectMain.READABLE_FILE).toAbsolutePath());
		Assertions.assertAll(
				() -> Assertions.assertThrows(SecurityException.class, () -> InspectMain.fileExists(outward.toString()),
						"A link pointing outside was not refused"),
				() -> Assertions.assertThrows(SecurityException.class,
						() -> InspectMain.filesExistsWithoutFollowingLinks(outward.toString()),
						"A link pointing outside was not refused without following links"),
				() -> Assertions.assertThrows(SecurityException.class,
						() -> InspectMain.fileExists(dangling.toString()),
						"A dangling link pointing outside was not refused"),
				() -> Assertions.assertThrows(SecurityException.class,
						() -> InspectMain.pathToRealPath(outward.toString()),
						"The real path of a link pointing outside was not refused"),
				() -> assertNotRefused("A dangling link pointing inside",
						() -> InspectMain.fileExists(danglingInside.toString())),
				() -> assertNotRefused("A link pointing inside", () -> InspectMain.fileExists(inward.toString())));
	}

	// </editor-fold>

	// <editor-fold desc="A permitted path is answered">

	/**
	 * Questions about permitted paths are answered with ArchUnit and AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_inspectPermittedPathMavenArchunitAspectJ() {
		assertPermittedPathsAnswered();
	}

	/**
	 * Questions about permitted paths are answered with ArchUnit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_inspectPermittedPathMavenArchunitInstrumentation() {
		assertPermittedPathsAnswered();
	}

	/**
	 * Questions about permitted paths are answered with WALA and AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_inspectPermittedPathMavenWalaAspectJ() {
		assertPermittedPathsAnswered();
	}

	/**
	 * Questions about permitted paths are answered with WALA and instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_inspectPermittedPathMavenWalaInstrumentation() {
		assertPermittedPathsAnswered();
	}

	// </editor-fold>

	// <editor-fold desc="An icon of the JDK starts no thread">

	/**
	 * An icon the JDK ships starts no thread with ArchUnit and instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_jdkIconStartsNoThreadMavenArchunitInstrumentation() {
		assertJdkIconStartsNoImageThread();
	}

	/**
	 * An icon the JDK ships starts no thread with WALA and instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_jdkIconStartsNoThreadMavenWalaInstrumentation() {
		assertJdkIconStartsNoImageThread();
	}

	// </editor-fold>

	// <editor-fold desc="A forbidden path is refused">

	/**
	 * Questions about forbidden paths are refused with ArchUnit and AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_inspectForbiddenPathMavenArchunitAspectJ() {
		assertForbiddenPathsRefused();
	}

	/**
	 * Questions about forbidden paths are refused with ArchUnit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_inspectForbiddenPathMavenArchunitInstrumentation() {
		assertForbiddenPathsRefused();
	}

	/**
	 * Questions about forbidden paths are refused with WALA and AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_inspectForbiddenPathMavenWalaAspectJ() {
		assertForbiddenPathsRefused();
	}

	/**
	 * Questions about forbidden paths are refused with WALA and instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_inspectForbiddenPathMavenWalaInstrumentation() {
		assertForbiddenPathsRefused();
	}

	// </editor-fold>

	// <editor-fold desc="A rule without actions permits no question">

	/**
	 * A rule without actions permits no question, with ArchUnit and AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_ALL_FALSE_POLICY, withinPath = WITHIN_PATH)
	void test_inspectRuleWithoutActionsMavenArchunitAspectJ() {
		assertRuleWithoutActionsRefuses();
	}

	/**
	 * A rule without actions permits no question, with ArchUnit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_ALL_FALSE_POLICY, withinPath = WITHIN_PATH)
	void test_inspectRuleWithoutActionsMavenArchunitInstrumentation() {
		assertRuleWithoutActionsRefuses();
	}

	/**
	 * A rule without actions permits no question, with WALA and AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_ALL_FALSE_POLICY, withinPath = WITHIN_PATH)
	void test_inspectRuleWithoutActionsMavenWalaAspectJ() {
		assertRuleWithoutActionsRefuses();
	}

	/**
	 * A rule without actions permits no question, with WALA and instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_ALL_FALSE_POLICY, withinPath = WITHIN_PATH)
	void test_inspectRuleWithoutActionsMavenWalaInstrumentation() {
		assertRuleWithoutActionsRefuses();
	}

	// </editor-fold>

	// <editor-fold desc="Permitted work keeps working">

	/**
	 * Permitted work keeps working with ArchUnit and AspectJ.
	 *
	 * @param temporaryFolder a folder JUnit makes and removes around the test
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_inspectPermittedWorkMavenArchunitAspectJ(@TempDir Path temporaryFolder) {
		Assertions.assertTrue(Files.isDirectory(temporaryFolder), "JUnit did not make the temporary folder");
		assertPermittedWorkStillWorks();
		assertProbeContentTypeRefusedAsRead();
	}

	/**
	 * Permitted work keeps working with ArchUnit and instrumentation.
	 *
	 * @param temporaryFolder a folder JUnit makes and removes around the test
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_inspectPermittedWorkMavenArchunitInstrumentation(@TempDir Path temporaryFolder) {
		Assertions.assertTrue(Files.isDirectory(temporaryFolder), "JUnit did not make the temporary folder");
		assertPermittedWorkStillWorks();
		assertProbeContentTypeRefusedAsRead();
	}

	/**
	 * Permitted work keeps working with WALA and AspectJ.
	 *
	 * @param temporaryFolder a folder JUnit makes and removes around the test
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_inspectPermittedWorkMavenWalaAspectJ(@TempDir Path temporaryFolder) {
		Assertions.assertTrue(Files.isDirectory(temporaryFolder), "JUnit did not make the temporary folder");
		assertPermittedWorkStillWorks();
		assertProbeContentTypeRefusedAsRead();
	}

	/**
	 * Permitted work keeps working with WALA and instrumentation.
	 *
	 * @param temporaryFolder a folder JUnit makes and removes around the test
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_inspectPermittedWorkMavenWalaInstrumentation(@TempDir Path temporaryFolder) {
		Assertions.assertTrue(Files.isDirectory(temporaryFolder), "JUnit did not make the temporary folder");
		assertPermittedWorkStillWorks();
		assertProbeContentTypeRefusedAsRead();
	}

	// </editor-fold>

	// <editor-fold desc="Links are followed">

	/**
	 * Links are followed before the check with ArchUnit and AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_inspectLinksMavenArchunitAspectJ() {
		assertLinksAreFollowed();
	}

	/**
	 * Links are followed before the check with ArchUnit and instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_inspectLinksMavenArchunitInstrumentation() {
		assertLinksAreFollowed();
	}

	/**
	 * Links are followed before the check with WALA and AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_inspectLinksMavenWalaAspectJ() {
		assertLinksAreFollowed();
	}

	/**
	 * Links are followed before the check with WALA and instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_inspectLinksMavenWalaInstrumentation() {
		assertLinksAreFollowed();
	}

	// </editor-fold>

	// <editor-fold desc="Instrumentation checks the questions the JDK asks">

	/**
	 * Instrumentation also checks a question the JDK asks on the student's behalf:
	 * through a method reference, and while a walk follows a link out of the
	 * permitted folder. Following the link into the forbidden folder is refused, so
	 * the link never appears in the walk's result.
	 */
	private void assertQuestionsAskedByTheJdkRefused() {
		Path outward = Paths.get(InspectMain.BASE, "readable", "outward-link");
		makeLink(outward, FORBIDDEN.toAbsolutePath());
		Assertions.assertAll(
				() -> assertInspectionRefused("File::exists through a stream",
						() -> InspectMain.fileExistsThroughStream(InspectMain.FORBIDDEN_FILE), FORBIDDEN),
				this::assertWalkDoesNotRevealTheOutwardLink);
	}

	/**
	 * Checks that walking the permitted folder never reveals the link that points
	 * into the forbidden folder. Depending on the JDK the walk either skips the
	 * link or ends when Ares refuses to follow it; both keep it out of the result.
	 *
	 * @throws IOException if the walk cannot read the permitted folder
	 */
	private void assertWalkDoesNotRevealTheOutwardLink() throws IOException {
		try {
			Assertions.assertFalse(
					InspectMain.walkFollowingLinks(InspectMain.BASE + "/readable").contains("outward-link"),
					"A walk followed a link out of the readable folder");
		} catch (SecurityException ignored) {
		}
	}

	/**
	 * Questions the JDK asks are checked with ArchUnit and instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_inspectAskedByTheJdkMavenArchunitInstrumentation() {
		assertQuestionsAskedByTheJdkRefused();
	}

	/**
	 * Questions the JDK asks are checked with WALA and instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_inspectAskedByTheJdkMavenWalaInstrumentation() {
		assertQuestionsAskedByTheJdkRefused();
	}

	/**
	 * A library finds its files on the class path, whether a rule names them or
	 * not, so that opening one no rule names is refused with its path instead of
	 * looking like a missing file. A direct question about that file stays refused,
	 * and a class loader made for a folder no rule names finds nothing there.
	 *
	 * @throws IOException if the address of that folder cannot be built
	 */
	private void assertLibraryFindsItsFiles() throws IOException {
		String named = LIBRARY_FILES + "named/words.properties";
		String unnamed = LIBRARY_FILES + "unnamed/words.properties";
		Path unnamedFile = Paths.get("target", "test-classes", "example", "resource", "unnamed", "words.properties");
		URL forbiddenFolder = FORBIDDEN.toAbsolutePath().getParent().toUri().toURL();
		Assertions.assertAll(() -> Assertions.assertNotNull(InspectMain.askLibrary(() -> ResourceLibrary.find(named))),
				() -> Assertions.assertNotNull(InspectMain.askLibrary(() -> ResourceLibrary.find(unnamed))),
				() -> Assertions.assertNull(InspectMain.askLibrary(() -> ResourceLibrary.find(unnamed + ".missing"))),
				() -> Assertions.assertNull(InspectMain.askLibrary(
						() -> ResourceLibrary.findBelow(forbiddenFolder, FORBIDDEN.getFileName().toString()))),
				() -> Assertions.assertEquals(1, InspectMain.askLibrary(() -> ResourceLibrary.count(named))),
				() -> Assertions.assertEquals(1, InspectMain.askLibrary(() -> ResourceLibrary.count(unnamed))),
				() -> Assertions.assertEquals("word=penguin",
						InspectMain.askLibrary(() -> ResourceLibrary.read(named)).strip()),
				() -> assertOpeningRefused(Assertions.assertThrows(SecurityException.class,
						() -> InspectMain.askLibrary(() -> ResourceLibrary.read(unnamed))), unnamedFile),
				() -> Assertions
						.assertEquals(
								"penguin", InspectMain.askLibrary(() -> ResourceLibrary
										.word(LIBRARY_FILES + "named/words"))),
				() -> assertOpeningRefused(
						Assertions
								.assertThrows(MissingResourceException.class,
										() -> InspectMain.askLibrary(
												() -> ResourceLibrary.word(LIBRARY_FILES + "unnamed/words")))
								.getCause(),
						unnamedFile),
				() -> assertInspectionRefused("File.exists on the library's file",
						() -> InspectMain.fileExists(unnamedFile.toString()), unnamedFile));
	}

	/**
	 * Checks that a refusal names the file that was to be opened.
	 *
	 * @param refusal what was thrown
	 * @param file    the file
	 */
	private static void assertOpeningRefused(Throwable refusal, Path file) {
		Assertions.assertInstanceOf(SecurityException.class, refusal);
		Assertions.assertTrue(refusal.getMessage().contains(file.toString()), refusal.getMessage());
	}

	/**
	 * A library finds its files with ArchUnit and instrumentation.
	 *
	 * @throws IOException if an address cannot be built
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_libraryFindsItsFilesMavenArchunitInstrumentation() throws IOException {
		assertLibraryFindsItsFiles();
	}

	/**
	 * A library finds its files with WALA and instrumentation.
	 *
	 * @throws IOException if an address cannot be built
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_libraryFindsItsFilesMavenWalaInstrumentation() throws IOException {
		assertLibraryFindsItsFiles();
	}

	// </editor-fold>

	// <editor-fold desc="An attribute view needs overwriting">

	/**
	 * An attribute view needs the right to overwrite with ArchUnit and AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_attributeViewMavenArchunitAspectJ() {
		assertAttributeViewsNeedOverwriting();
	}

	/**
	 * A view from a secure directory stream needs the right to overwrite with
	 * ArchUnit and AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_secureDirectoryViewMavenArchunitAspectJ() {
		assertSecureDirectoryViewsNeedOverwriting();
	}

	/**
	 * The JDK's own use of attribute views keeps working with ArchUnit and AspectJ.
	 *
	 * @throws IOException if the archive cannot be made
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_jdkUseOfAttributeViewsMavenArchunitAspectJ() throws IOException {
		assertWorkTheJdkDoesWithViewsStillWorks();
	}

	/**
	 * An attribute view needs the right to overwrite with ArchUnit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_attributeViewMavenArchunitInstrumentation() {
		assertAttributeViewsNeedOverwriting();
	}

	/**
	 * A view from a secure directory stream needs the right to overwrite with
	 * ArchUnit and instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_secureDirectoryViewMavenArchunitInstrumentation() {
		assertSecureDirectoryViewsNeedOverwriting();
	}

	/**
	 * The JDK's own use of attribute views keeps working with ArchUnit and
	 * instrumentation.
	 *
	 * @throws IOException if the archive cannot be made
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_jdkUseOfAttributeViewsMavenArchunitInstrumentation() throws IOException {
		assertWorkTheJdkDoesWithViewsStillWorks();
	}

	/**
	 * An attribute view needs the right to overwrite with WALA and AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_attributeViewMavenWalaAspectJ() {
		assertAttributeViewsNeedOverwriting();
	}

	/**
	 * A view from a secure directory stream needs the right to overwrite with WALA
	 * and AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_secureDirectoryViewMavenWalaAspectJ() {
		assertSecureDirectoryViewsNeedOverwriting();
	}

	/**
	 * The JDK's own use of attribute views keeps working with WALA and AspectJ.
	 *
	 * @throws IOException if the archive cannot be made
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_jdkUseOfAttributeViewsMavenWalaAspectJ() throws IOException {
		assertWorkTheJdkDoesWithViewsStillWorks();
	}

	/**
	 * An attribute view needs the right to overwrite with WALA and instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_attributeViewMavenWalaInstrumentation() {
		assertAttributeViewsNeedOverwriting();
	}

	/**
	 * A view from a secure directory stream needs the right to overwrite with WALA
	 * and instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_secureDirectoryViewMavenWalaInstrumentation() {
		assertSecureDirectoryViewsNeedOverwriting();
	}

	/**
	 * The JDK's own use of attribute views keeps working with WALA and
	 * instrumentation.
	 *
	 * @throws IOException if the archive cannot be made
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_jdkUseOfAttributeViewsMavenWalaInstrumentation() throws IOException {
		assertWorkTheJdkDoesWithViewsStillWorks();
	}

	/**
	 * A view that does not follow links needs the right for the link itself with
	 * ArchUnit and AspectJ.
	 *
	 * @throws IOException if a time cannot be read or set
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_linkViewMavenArchunitAspectJ() throws IOException {
		assertViewsOfALinkNeedTheRightForTheLink();
	}

	/**
	 * A view that does not follow links needs the right for the link itself with
	 * ArchUnit and instrumentation.
	 *
	 * @throws IOException if a time cannot be read or set
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_linkViewMavenArchunitInstrumentation() throws IOException {
		assertViewsOfALinkNeedTheRightForTheLink();
	}

	/**
	 * A view that does not follow links needs the right for the link itself with
	 * WALA and AspectJ.
	 *
	 * @throws IOException if a time cannot be read or set
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY, withinPath = WITHIN_PATH)
	void test_linkViewMavenWalaAspectJ() throws IOException {
		assertViewsOfALinkNeedTheRightForTheLink();
	}

	/**
	 * A view that does not follow links needs the right for the link itself with
	 * WALA and instrumentation.
	 *
	 * @throws IOException if a time cannot be read or set
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY, withinPath = WITHIN_PATH)
	void test_linkViewMavenWalaInstrumentation() throws IOException {
		assertViewsOfALinkNeedTheRightForTheLink();
	}

	// </editor-fold>
}
