package de.tum.cit.ase.ares.api.util;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks how Ares copies its template files into an exercise and fills them in:
 * which files are formatted, how placeholders are replaced, and how each kind
 * of failure is reported.
 */
class FileToolsCopyAndFormatTest {

	/** The folder for the source files and the copies. */
	@TempDir
	Path directory;

	// <editor-fold desc="Copy">

	/**
	 * Files are copied into folders that do not exist yet, and an existing copy is
	 * replaced.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	void copiesIntoNewFoldersAndReplacesExistingCopies() throws IOException {
		Path first = write("first.txt", "one");
		Path second = write("second.txt", "two");
		Path firstCopy = directory.resolve("out/deep/first.txt");
		Path secondCopy = Files.writeString(directory.resolve("second-copy.txt"), "old");

		List<Path> copies = FileTools.copyFiles(List.of(first, second), List.of(firstCopy, secondCopy));

		assertEquals(List.of(firstCopy, secondCopy), copies);
		assertEquals("one", Files.readString(firstCopy));
		assertEquals("two", Files.readString(secondCopy));
	}

	/** A source file that is not there is reported as a failed copy. */
	@Test
	void reportsASourceFileThatIsNotThere() {
		SecurityException refused = assertThrows(SecurityException.class, () -> FileTools
				.copyFiles(List.of(directory.resolve("absent.txt")), List.of(directory.resolve("copy.txt"))));
		assertEquals(
				"Ares Security Error (Reason: Ares-Code; Stage: Creation): An I/O error occurred while copying a file.",
				refused.getMessage());
	}

	/**
	 * A target folder that is a link to nothing is reported as something already
	 * standing where the copy should go.
	 *
	 * @throws IOException if the source file cannot be written
	 */
	@Test
	void reportsATargetFolderThatIsABrokenLink() throws IOException {
		Path source = write("source.txt", "content");
		Path brokenLink = directory.resolve("broken");
		try {
			Files.createSymbolicLink(brokenLink, directory.resolve("nowhere"));
		} catch (IOException | UnsupportedOperationException unsupported) {
			assumeTrue(false, "this file system cannot create a symbolic link: " + unsupported);
		}

		SecurityException refused = assertThrows(SecurityException.class,
				() -> FileTools.copyFiles(List.of(source), List.of(brokenLink.resolve("copy.txt"))));
		assertEquals(
				"Ares Security Error (Reason: Ares-Code; Stage: Creation): A file already exists at the target location.",
				refused.getMessage());
	}

	// </editor-fold>

	// <editor-fold desc="Format the file system templates">

	/**
	 * Copied templates are filled in with their values, except properties files and
	 * anything under a localization folder, which are copied unchanged.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	void formatsEveryCopyButPropertiesAndLocalizationFiles() throws IOException {
		Path template = write("Greeting.java", "Hello %s");
		Path properties = write("messages.properties", "value %s");
		Path localized = write("Text.java", "text %s");
		Path templateCopy = directory.resolve("out/Greeting.java");
		Path propertiesCopy = directory.resolve("out/messages.properties");
		Path localizedCopy = directory.resolve("out/localization/Text.java");

		List<Path> copies = FileTools.copyAndFormatFSFiles(List.of(template, properties, localized),
				List.of(templateCopy, propertiesCopy, localizedCopy), List.<String[]>of(new String[] { "World" }));

		assertEquals(List.of(templateCopy, propertiesCopy, localizedCopy), copies);
		assertEquals("Hello World", Files.readString(templateCopy));
		assertEquals("value %s", Files.readString(propertiesCopy));
		assertEquals("text %s", Files.readString(localizedCopy));
	}

	// </editor-fold>

	// <editor-fold desc="Format the other templates">

	/**
	 * Placeholders are replaced in the files that have them, and a file without
	 * placeholders or values is copied unchanged.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	void replacesPlaceholdersOnlyInTheFilesThatHaveThem() throws IOException {
		Path named = write("named.txt", "Hi NAME, NAME");
		Path plain = write("plain.txt", "Hi NAME");
		Path namedCopy = directory.resolve("copies/named.txt");
		Path plainCopy = directory.resolve("copies/plain.txt");

		List<Path> copies = FileTools.copyAndFormatNonFSFiles(List.of(named, plain), List.of(namedCopy, plainCopy),
				List.<String[]>of(new String[] { "NAME" }), List.<String[]>of(new String[] { "Ada" }));

		assertEquals(List.of(namedCopy, plainCopy), copies);
		assertEquals("Hi Ada, Ada", Files.readString(namedCopy));
		assertEquals("Hi NAME", Files.readString(plainCopy));
	}

	/**
	 * An empty or missing placeholder is passed over, together with its value.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	void passesOverEmptyAndMissingPlaceholders() throws IOException {
		Path source = write("source.txt", "A B");
		Path copy = directory.resolve("copy.txt");

		FileTools.copyAndFormatNonFSFiles(List.of(source), List.of(copy),
				List.<String[]>of(new String[] { null, "", "B" }),
				List.<String[]>of(new String[] { "first", "second", "third" }));

		assertEquals("A third", Files.readString(copy));
	}

	/**
	 * Placeholders without as many values are refused, whether the values are
	 * missing for the file or missing altogether, and the copy is not filled in.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	void refusesPlaceholdersWithoutAsManyValues() throws IOException {
		Path source = write("source.txt", "Hi NAME");
		Path copy = directory.resolve("copy.txt");
		List<String[]> placeholders = List.<String[]>of(new String[] { "NAME" });
		String mismatch = localized("file.tools.placeholder.count.mismatch", copy);

		SecurityException noValues = assertThrows(SecurityException.class,
				() -> FileTools.copyAndFormatNonFSFiles(List.of(source), List.of(copy), placeholders, null));
		SecurityException nullValues = assertThrows(SecurityException.class,
				() -> FileTools.copyAndFormatNonFSFiles(List.of(source), List.of(copy), placeholders,
						Collections.<String[]>singletonList(null)));

		assertEquals(mismatch, noValues.getMessage());
		assertEquals(mismatch, nullValues.getMessage());
		assertEquals("Hi NAME", Files.readString(copy));
	}

	// </editor-fold>

	// <editor-fold desc="Three parted files">

	/**
	 * A header that cannot be read is reported as a file that could not be read, or
	 * as a file that could not be formatted, depending on the method used.
	 */
	@Test
	void reportsAHeaderThatCannotBeRead() {
		Path absent = directory.resolve("absent.txt");
		Path target = directory.resolve("Settings.java");

		SecurityException plain = assertThrows(SecurityException.class,
				() -> FileTools.createThreePartedFile(absent, "body", absent, target));
		SecurityException formatted = assertThrows(SecurityException.class,
				() -> FileTools.createThreePartedFormatStringFile(absent, "body", absent, target, new String[0]));

		assertEquals(localized("security.file-tools.read.content.failure"), plain.getMessage());
		assertEquals(localized("file.tools.create.format.file.failed", target), formatted.getMessage());
	}

	/**
	 * A header, a body and a footer are joined by line breaks into a new folder.
	 *
	 * @throws IOException if a file cannot be written or read
	 */
	@Test
	void joinsTheThreePartsIntoANewFolder() throws IOException {
		Path header = write("Header.txt", "head");
		Path footer = write("Footer.txt", "foot");
		Path target = directory.resolve("new/folder/Settings.java");

		Path written = FileTools.createThreePartedFile(header, "body", footer, target);

		assertEquals(target, written);
		assertEquals("head\nbody\nfoot", Files.readString(target));
	}

	/**
	 * A target folder that cannot be created, because a file stands in its way, is
	 * reported by name.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void reportsATargetFolderThatCannotBeCreated() throws IOException {
		Path header = write("Header.txt", "head");
		Path blocker = write("blocker.txt", "in the way");
		Path folder = blocker.resolve("sub");

		SecurityException refused = assertThrows(SecurityException.class,
				() -> FileTools.createThreePartedFile(header, "body", header, folder.resolve("Settings.java")));

		assertEquals(localized("security.file-tools.create.target.directory.failed", folder), refused.getMessage());
	}

	// </editor-fold>

	// <editor-fold desc="Phobos configuration">

	/**
	 * Each line of a configuration file is split into its three parts, and blank
	 * lines are passed over.
	 *
	 * @throws IOException if the file cannot be written or read
	 */
	@Test
	void readsAConfigurationFileLineByLine() throws IOException {
		Path configuration = write("phobos.cfg", "a b c\n\n   \n  d\te   f  \n");

		assertEquals(List.of(List.of("a", "b", "c"), List.of("d", "e", "f")), FileTools.readCFGFile(configuration));
	}

	/**
	 * A line without exactly three parts is refused.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void refusesAConfigurationLineWithoutThreeParts() throws IOException {
		Path configuration = write("phobos.cfg", "a b c\nd e\n");

		IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
				() -> FileTools.readCFGFile(configuration));
		assertEquals("Invalid cfg format (expected exactly 3 tokens per line): [d, e]", refused.getMessage());
	}

	// </editor-fold>

	/**
	 * Writes a file into the folder.
	 *
	 * @param name    the file name
	 * @param content the content
	 * @return the file
	 * @throws IOException if the file cannot be written
	 */
	private Path write(String name, String content) throws IOException {
		return Files.writeString(directory.resolve(name), content, StandardCharsets.UTF_8);
	}
}
