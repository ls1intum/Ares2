package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.logging.FileHandler;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.commandPipeline.CommandPipelineMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.ordinaryUse.OrdinaryUseMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.ordinaryUse.OwnClasses;

/**
 * Checks in all four modes that ordinary uses of files and commands work where
 * the policy allows what they do, and that the same call on a place or command
 * beside it is refused.
 */
class OrdinaryUseTest {

	/** The folder of the policies. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The folder of the student code. */
	private static final String WITHIN = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/ordinaryUse";

	/** The folder of the student code that runs commands in a row. */
	private static final String PIPELINE = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/commandPipeline";

	/** The folder of all files used here. */
	private static final Path ROOT = Path.of("target/ares-ordinary-use");

	/** A file no rule names. */
	private static final Path FORBIDDEN = ROOT.resolve("forbidden.txt");

	/** Makes the files and folders afresh. */
	@BeforeEach
	void writeTheFiles() throws IOException {
		removeTheFiles();
		for (String folder : List.of("temp", "newLogs", "logs", "from", "kept", "to")) {
			Files.createDirectories(ROOT.resolve(folder));
		}
		for (String file : List.of("forbidden.txt", "touched.txt", "from/file.txt", "kept/file.txt",
				"to/existing.txt")) {
			Files.writeString(ROOT.resolve(file), "text");
		}
		Files.writeString(ROOT.resolve("data.xml"), "<a>x</a>");
		Files.writeString(ROOT.resolve("forbidden.xml"), "<a>x</a>");
	}

	/** Removes the files and folders. */
	@AfterEach
	void removeTheFiles() throws IOException {
		if (Files.exists(ROOT)) {
			remove(ROOT.toFile());
		}
	}

	/**
	 * Deletes a file or a folder with all it holds.
	 *
	 * @param file the file
	 */
	private static void remove(File file) throws IOException {
		File[] inside = file.listFiles();
		if (inside != null) {
			for (File entry : inside) {
				remove(entry);
			}
		}
		Files.delete(file.toPath());
	}

	/**
	 * Expects a refusal that names a text.
	 *
	 * @param text the text
	 * @param call the call
	 */
	private static void assertRefused(String text, Executable call) {
		String message = assertThrows(SecurityException.class, call).getMessage();
		assertTrue(message.contains(text), message);
	}

	/** Uses single files, and expects refusals for files beside them. */
	private static void useFiles() throws Exception {
		assertTrue(Files.isDirectory(OrdinaryUseMain.makeTempFolder(ROOT.resolve("temp"))));
		assertRefused("newLogs2", () -> OrdinaryUseMain.makeTempFolder(ROOT.resolve("newLogs2")));
		OrdinaryUseMain.touch(ROOT.resolve("touched.txt"));
		assertEquals(FileTime.fromMillis(0), Files.getLastModifiedTime(ROOT.resolve("touched.txt")));
		assertRefused("forbidden.txt", () -> OrdinaryUseMain.touch(FORBIDDEN));
		assertRefused("existing.txt", () -> OrdinaryUseMain.rename(ROOT.resolve("from/file.txt").toFile(),
				ROOT.resolve("to/existing.txt").toFile()));
		assertRefused("kept", () -> OrdinaryUseMain.rename(ROOT.resolve("kept/file.txt").toFile(),
				ROOT.resolve("to/kept.txt").toFile()));
		assertTrue(
				OrdinaryUseMain.rename(ROOT.resolve("from/file.txt").toFile(), ROOT.resolve("to/moved.txt").toFile()));
		assertEquals("x", OrdinaryUseMain.readXml(ROOT.resolve("data.xml").toFile()));
		assertRefused("forbidden.xml", () -> OrdinaryUseMain.readXml(ROOT.resolve("forbidden.xml").toFile()));
		ByteArrayOutputStream picture = new ByteArrayOutputStream();
		ImageIO.write(new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB), "png", picture);
		assertEquals(3, OrdinaryUseMain.widthOf(picture.toByteArray()));
		assertRefused("forbidden.txt", () -> OrdinaryUseMain.widthOf(FORBIDDEN.toFile()));
	}

	/** Writes logs, and expects refusals where a rule is missing. */
	private static void writeLogs() throws Exception {
		OrdinaryUseMain.log(ROOT.resolve("newLogs/app.log").toString());
		assertTrue(Files.readString(ROOT.resolve("newLogs/app.log")).contains("message 4"));
		assertTrue(Files.notExists(ROOT.resolve("newLogs/app.log.lck")));
		assertRefused("app.log", () -> OrdinaryUseMain.log(ROOT.resolve("newLogs/app.log").toString()));
		assertRefused("newLogs", () -> OrdinaryUseMain.logInTurns(ROOT.resolve("newLogs/turns%g.log").toString()));
		Files.writeString(ROOT.resolve("newLogs/mine.lck"), "text");
		assertRefused("mine.lck", () -> OrdinaryUseMain.delete(ROOT.resolve("newLogs/mine.lck").toFile()));
		OrdinaryUseMain.log(ROOT.resolve("logs/app.log").toString());
		OrdinaryUseMain.log(ROOT.resolve("logs/app.log").toString());
		OrdinaryUseMain.logInTurns(ROOT.resolve("logs/turns%g.log").toString());
		OrdinaryUseMain.logInTurns(ROOT.resolve("logs/turns%g.log").toString());
		assertTrue(Files.exists(ROOT.resolve("logs/turns2.log")));
		assertRefused("turns2.log", () -> OrdinaryUseMain.delete(ROOT.resolve("logs/turns2.log").toFile()));
	}

	/**
	 * Expects that a create rule does not let the code write through a log handler
	 * the test opened. Only the instrumentation sees which files a handler has.
	 */
	private static void useGivenLogHandler() throws Exception {
		FileHandler given = new FileHandler(ROOT.resolve("newLogs/given.log").toString());
		try {
			assertRefused("given.log", () -> OrdinaryUseMain.publishAndClose(given));
		} finally {
			given.close();
		}
	}

	/** Makes folders, and expects refusals for those only above or beside them. */
	private static void makeFolders() throws Exception {
		assertRefused("made", () -> OrdinaryUseMain.makeOneFolder(ROOT.resolve("made")));
		assertRefused("made", () -> OrdinaryUseMain.makeFolders(ROOT.resolve("made/deep").toFile()));
		assertRefused("made", () -> OrdinaryUseMain.makeFolders(ROOT.resolve("made/deep")));
		assertTrue(Files.notExists(ROOT.resolve("made")));
		assertTrue(OrdinaryUseMain.makeFolders(ROOT.resolve("made/deep/folder").toFile()));
		remove(ROOT.resolve("made").toFile());
		OrdinaryUseMain.makeFolders(ROOT.resolve("made/deep/folder/below"));
		assertTrue(Files.isDirectory(ROOT.resolve("made/deep/folder/below")));
		assertRefused("other", () -> OrdinaryUseMain.makeFolders(ROOT.resolve("made/deep/other").toFile()));
		assertRefused("other", () -> OrdinaryUseMain.makeFolders(ROOT.resolve("made/deep/other")));
	}

	/** Runs commands, and expects refusals for others. */
	private static void runCommands() throws Exception {
		assumeFalse(OS.WINDOWS.isCurrentOs());
		assertEquals(0, OrdinaryUseMain.runQuietly("echo", "hello"));
		assertEquals(0, OrdinaryUseMain.runStepByStep("echo", "hello"));
		assertRefused("other", () -> OrdinaryUseMain.runQuietly("echo", "other"));
		assertRefused("other", () -> OrdinaryUseMain.runStepByStep("echo", "other"));
		assertRefused("/dev/null", () -> OrdinaryUseMain.openForWriting("/dev/null"));
	}

	/**
	 * Runs commands in a row without a thread entry, and expects a refusal for
	 * another argument.
	 */
	private static void runCommandsInARow() throws Exception {
		assumeFalse(OS.WINDOWS.isCurrentOs());
		assertEquals("hello", CommandPipelineMain.runInARow(List.of("echo", "hello"), List.of("cat", "-")));
		assertRefused("other", () -> CommandPipelineMain.runInARow(List.of("echo", "hello"), List.of("cat", "other")));
	}

	/** Uses own classes, and expects refusals where they open a file. */
	private static void useOwnClasses() throws Exception {
		String text = FORBIDDEN.toString().replace('\\', '/');
		assertEquals(text.repeat(6), OwnClasses.useAll(text));
		assertRefused("forbidden.txt", () -> OwnClasses.openThroughOwnReader(text));
		assertRefused("forbidden.txt", () -> OwnClasses.loadFromFile(text));
	}

	/**
	 * Checks temporary folders, attributes, renaming, XML and pictures in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_filesAreUsedMavenArchunitAspectJ() throws Exception {
		useFiles();
	}

	/**
	 * Checks temporary folders, attributes, renaming, XML and pictures in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_filesAreUsedMavenArchunitInstrumentation() throws Exception {
		useFiles();
	}

	/**
	 * Checks temporary folders, attributes, renaming, XML and pictures in
	 * WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_filesAreUsedMavenWalaAspectJ() throws Exception {
		useFiles();
	}

	/**
	 * Checks temporary folders, attributes, renaming, XML and pictures in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_filesAreUsedMavenWalaInstrumentation() throws Exception {
		useFiles();
	}

	/** Checks log handlers in ArchunitAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_logsAreWrittenMavenArchunitAspectJ() throws Exception {
		writeLogs();
	}

	/** Checks log handlers in ArchunitInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_logsAreWrittenMavenArchunitInstrumentation() throws Exception {
		writeLogs();
		useGivenLogHandler();
	}

	/** Checks log handlers in WalaAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_logsAreWrittenMavenWalaAspectJ() throws Exception {
		writeLogs();
	}

	/** Checks log handlers in WalaInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_logsAreWrittenMavenWalaInstrumentation() throws Exception {
		writeLogs();
		useGivenLogHandler();
	}

	/** Checks missing folders above a permitted one in ArchunitAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_foldersAreMadeMavenArchunitAspectJ() throws Exception {
		makeFolders();
	}

	/** Checks missing folders above a permitted one in ArchunitInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_foldersAreMadeMavenArchunitInstrumentation() throws Exception {
		makeFolders();
	}

	/** Checks missing folders above a permitted one in WalaAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_foldersAreMadeMavenWalaAspectJ() throws Exception {
		makeFolders();
	}

	/** Checks missing folders above a permitted one in WalaInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_foldersAreMadeMavenWalaInstrumentation() throws Exception {
		makeFolders();
	}

	/** Checks commands in ArchunitAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_commandsAreRunMavenArchunitAspectJ() throws Exception {
		runCommands();
	}

	/** Checks commands in ArchunitInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_commandsAreRunMavenArchunitInstrumentation() throws Exception {
		runCommands();
	}

	/** Checks commands in WalaAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_commandsAreRunMavenWalaAspectJ() throws Exception {
		runCommands();
	}

	/** Checks commands in WalaInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_commandsAreRunMavenWalaInstrumentation() throws Exception {
		runCommands();
	}

	/** Checks own streams, readers and properties in ArchunitAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_ownClassesHoldTextMavenArchunitAspectJ() throws Exception {
		useOwnClasses();
	}

	/** Checks own streams, readers and properties in ArchunitInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_ownClassesHoldTextMavenArchunitInstrumentation() throws Exception {
		useOwnClasses();
	}

	/** Checks own streams, readers and properties in WalaAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_ownClassesHoldTextMavenWalaAspectJ() throws Exception {
		useOwnClasses();
	}

	/** Checks own streams, readers and properties in WalaInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_ownClassesHoldTextMavenWalaInstrumentation() throws Exception {
		useOwnClasses();
	}

	/** Checks commands in a row in ArchunitAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyCommandPipeline.yaml", withinPath = PIPELINE)
	void test_commandsAreRunInARowMavenArchunitAspectJ() throws Exception {
		runCommandsInARow();
	}

	/** Checks commands in a row in ArchunitInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyCommandPipeline.yaml", withinPath = PIPELINE)
	void test_commandsAreRunInARowMavenArchunitInstrumentation() throws Exception {
		runCommandsInARow();
	}

	/** Checks commands in a row in WalaAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyCommandPipeline.yaml", withinPath = PIPELINE)
	void test_commandsAreRunInARowMavenWalaAspectJ() throws Exception {
		runCommandsInARow();
	}

	/** Checks commands in a row in WalaInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyCommandPipeline.yaml", withinPath = PIPELINE)
	void test_commandsAreRunInARowMavenWalaInstrumentation() throws Exception {
		runCommandsInARow();
	}
}
