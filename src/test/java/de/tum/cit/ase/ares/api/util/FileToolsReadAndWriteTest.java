package de.tum.cit.ase.ares.api.util;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import de.tum.cit.ase.ares.testutilities.AdviceSettings;
import de.tum.cit.ase.ares.testutilities.PrivateConstructors;

/**
 * Checks how Ares reads its own resources, also from inside a JAR file, and how
 * each failure to read or write a file is reported.
 */
class FileToolsReadAndWriteTest {

	/** The start of every message FileTools gives for a failure of its own. */
	private static final String ARES_CODE = "Ares Security Error (Reason: Ares-Code; Stage: Creation): ";

	/** The parameter types of the private method that writes a file. */
	private static final Class<?>[] WRITE_FILE = { Path.class, String.class, OpenOption[].class };

	/** The folder for the files of a test. */
	@TempDir
	Path directory;

	/** The class only offers static methods and refuses to be created. */
	@Test
	void refusesToBeCreated() {
		Throwable refused = PrivateConstructors.failureOf(FileTools.class);

		assertInstanceOf(UnsupportedOperationException.class, refused);
		assertEquals("FileTools is a utility class and should not be instantiated", refused.getMessage());
	}

	// <editor-fold desc="Read from a JAR file">

	/**
	 * An entry of a JAR file is copied into a temporary file whose name keeps a
	 * safe form of the entry's name and its extension, so tools that look at the
	 * extension still recognise it.
	 *
	 * @throws IOException if the JAR file cannot be written or a copy read
	 */
	@Test
	void extractsAJarEntryUnderASafeVersionOfItsName() throws IOException {
		Path jar = jarWith("config/policy.yml", "abc.txt", "ab.yml", ".hidden", "dir/noext", "we ird.yml");

		assertExtracted(jar, "config/policy.yml", "policy_", ".yml");
		assertExtracted(jar, "abc.txt", "abc_", ".txt");
		assertExtracted(jar, "ab.yml", "ares_", ".yml");
		assertExtracted(jar, ".hidden", "ares_", ".hidden");
		assertExtracted(jar, "dir/noext", "noext_", "");
		assertExtracted(jar, "we ird.yml", "we_ird_", ".yml");
	}

	/**
	 * A YAML file inside a JAR file is read like one on disk.
	 *
	 * @throws IOException if the JAR file cannot be written or the YAML read
	 */
	@Test
	void readsYamlFromInsideAJarFile() throws IOException {
		Path jar = jarWith("config/policy.yml");

		assertEquals("config/policy.yml", FileTools
				.readYamlTree(jar.resolve("config/policy.yml").toFile(), new ObjectMapper(new YAMLFactory()), directory)
				.get("name").asText());
	}

	/** A JAR file that is not there is reported as a failed read. */
	@Test
	void reportsAJarFileThatIsNotThere() {
		SecurityException refused = assertThrows(SecurityException.class,
				() -> FileTools.readFile(directory.resolve("absent.jar").resolve("entry.txt")));

		assertEquals(ARES_CODE + "An I/O error occurred while reading the file.", refused.getMessage());
	}

	// </editor-fold>

	// <editor-fold desc="Read failures">

	/** A missing path is reported as a null pointer met while reading. */
	@Test
	void reportsAMissingPath() {
		SecurityException refused = assertThrows(SecurityException.class, () -> FileTools.readFile(null));

		assertEquals(ARES_CODE + "A null pointer was encountered while reading the file.", refused.getMessage());
	}

	/**
	 * A path of a file system that has no files on disk, such as the inside of a
	 * ZIP file, is reported as an unsupported operation.
	 *
	 * @throws IOException if the ZIP file system cannot be opened
	 */
	@Test
	void reportsAPathWithoutAFileOnDisk() throws IOException {
		try (FileSystem zip = zipFileSystem()) {
			Path inside = zip.getPath("/inside.txt");

			SecurityException refused = assertThrows(SecurityException.class, () -> FileTools.readFile(inside));

			assertEquals(ARES_CODE + "An unsupported operation occurred while reading the file.", refused.getMessage());
		}
	}

	/**
	 * A YAML file whose content binds to nothing is refused.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void refusesYamlThatBindsToNothing() throws IOException {
		File yaml = Files.writeString(directory.resolve("policy.yml"), "name: x\n").toFile();

		JsonMappingException refused = assertThrows(JsonMappingException.class,
				() -> FileTools.readYamlFile(yaml, Void.class));

		assertTrue(refused.getMessage().contains("deserialized to null for type java.lang.Void"), refused::getMessage);
	}

	/** A methods file that is not there is reported as a failed read. */
	@Test
	void reportsAMethodsFileThatIsNotThere() {
		SecurityException refused = assertThrows(SecurityException.class,
				() -> FileTools.readMethodsFile(directory.resolve("absent.txt").toFile()));

		assertEquals(localized("security.file-tools.read.content.failure"), refused.getMessage());
	}

	// </editor-fold>

	// <editor-fold desc="Write failures">

	/** Each failure of the private write step is reported by its kind. */
	@Test
	void reportsEachKindOfWriteFailure() throws IOException {
		Path file = directory.resolve("file.txt");

		assertWriteFailure("An illegal argument was given for writing the target file.", file, "x",
				StandardOpenOption.READ);
		assertWriteFailure("An I/O error occurred while writing the target file.", directory, "x");
		assertWriteFailure("A null pointer was encountered while writing the target file.", file, null);
		try (FileSystem zip = zipFileSystem()) {
			assertWriteFailure("An unsupported operation occurred while writing the target file.",
					zip.getPath("/inside.txt"), "x");
		}
	}

	// </editor-fold>

	// <editor-fold desc="Helpers">

	/**
	 * Calls the private write step and checks the message it fails with.
	 *
	 * @param reason  the end of the expected message
	 * @param target  the file to write
	 * @param content the content
	 * @param options the options for writing
	 */
	private static void assertWriteFailure(String reason, Path target, String content, OpenOption... options) {
		SecurityException refused = assertThrows(SecurityException.class,
				() -> AdviceSettings.call(FileTools.class, "writeFile", WRITE_FILE, target, content, options));

		assertEquals(ARES_CODE + reason, refused.getMessage());
	}

	/**
	 * Extracts an entry of a JAR file and checks the name and the content of the
	 * temporary copy, which it deletes afterwards.
	 *
	 * @param jar    the JAR file
	 * @param entry  the entry
	 * @param start  the expected start of the copy's name
	 * @param suffix the expected end of the copy's name
	 * @throws IOException if the copy cannot be read or deleted
	 */
	private static void assertExtracted(Path jar, String entry, String start, String suffix) throws IOException {
		Path copy = FileTools.readFile(jar.resolve(entry)).toPath();
		try {
			String name = copy.getFileName().toString();
			assertTrue(name.startsWith(start) && name.endsWith(suffix), name);
			assertEquals(name.length() - start.length() - suffix.length(),
					name.substring(start.length(), name.length() - suffix.length()).replaceAll("\\D", "").length(),
					name);
			assertEquals("name: " + entry + "\n", Files.readString(copy, StandardCharsets.UTF_8));
		} finally {
			Files.deleteIfExists(copy);
		}
	}

	/**
	 * Writes a JAR file whose entries each hold a YAML line naming the entry.
	 *
	 * @param entries the entry names
	 * @return the JAR file
	 * @throws IOException if the JAR file cannot be written
	 */
	private Path jarWith(String... entries) throws IOException {
		Path jar = directory.resolve("resources.jar");
		try (OutputStream file = Files.newOutputStream(jar); JarOutputStream out = new JarOutputStream(file)) {
			for (String entry : entries) {
				out.putNextEntry(new JarEntry(entry));
				out.write(("name: " + entry + "\n").getBytes(StandardCharsets.UTF_8));
				out.closeEntry();
			}
		}
		return jar;
	}

	/**
	 * Opens a new, empty ZIP file as a file system.
	 *
	 * @return the file system, to be closed by the caller
	 * @throws IOException if it cannot be opened
	 */
	private FileSystem zipFileSystem() throws IOException {
		return FileSystems.newFileSystem(directory.resolve("archive.zip"), Map.of("create", "true"));
	}

	// </editor-fold>
}
