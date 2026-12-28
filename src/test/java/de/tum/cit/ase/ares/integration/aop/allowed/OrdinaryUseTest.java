package de.tum.cit.ase.ares.integration.aop.allowed;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.logging.FileHandler;

import javax.imageio.ImageIO;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.sax.SAXTransformerFactory;
import javax.xml.transform.stream.StreamSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.function.Executable;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLFilter;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.commandPipeline.CommandPipelineMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.ordinaryUse.OrdinaryUseMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.ordinaryUse.OwnClasses;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.ownProxy.OwnProxyMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.xmlEntities.OwnXmlParsersMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.xmlEntities.XmlEntitiesMain;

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

	/** The folder of the student code that chooses the proxy itself. */
	private static final String OWN_PROXY = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/ownProxy";

	/** The folder of the student code that reads XML in many ways. */
	private static final String XML_ENTITIES = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/xmlEntities";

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

	/**
	 * Expects a refusal of the connection with which an XML parser fetches what a
	 * permitted file names, however the parser is given the file. Nothing listens
	 * there, so a connection that is not refused fails in another way.
	 */
	private static void readXmlFromElsewhere() throws Exception {
		File file = ROOT.resolve("data.xml").toFile();
		for (String document : List.of("<!DOCTYPE a SYSTEM \"http://127.0.0.1:47123/a.dtd\"><a>x</a>",
				"<!DOCTYPE a [<!ENTITY e SYSTEM \"http://127.0.0.1:47123/e.txt\">]><a>&e;</a>")) {
			Files.writeString(file.toPath(), document);
			assertRefused("127.0.0.1:47123", () -> OrdinaryUseMain.readXml(file));
			assertRefused("127.0.0.1:47123", () -> OrdinaryUseMain.readXmlStream(file));
			assertRefused("127.0.0.1:47123", () -> OrdinaryUseMain.readXmlEvents(file));
			assertRefused("127.0.0.1:47123", () -> OrdinaryUseMain.readXmlWithAReader(file));
		}
	}

	/**
	 * Expects that a parser gets through to a host with a rule for connecting,
	 * sending and receiving, where nothing listens, and is refused where sending is
	 * not allowed, even if the student code chooses the proxy.
	 */
	private static void readXmlFromOneHost() throws Exception {
		File file = ROOT.resolve("data.xml").toFile();
		Files.writeString(file.toPath(), "<!DOCTYPE a SYSTEM \"http://127.0.0.1:47124/a.dtd\"><a>x</a>");
		assertThrows(IOException.class, () -> OrdinaryUseMain.readXml(file));
		Files.writeString(file.toPath(), "<!DOCTYPE a SYSTEM \"http://127.0.0.1:47125/a.dtd\"><a>x</a>");
		assertRefused("127.0.0.1:47125", () -> OrdinaryUseMain.readXml(file));
		Files.writeString(file.toPath(), "<!DOCTYPE a SYSTEM \"http://127.0.0.1:47127/a.dtd\"><a>x</a>");
		assertRefused("127.0.0.1:47127", () -> OrdinaryUseMain.readXml(file));
		for (String address : List.of("ftp://127.0.0.1/a.dtd", "ftp://127.0.0.1:21/a.dtd")) {
			Files.writeString(file.toPath(), "<!DOCTYPE a SYSTEM \"" + address + "\"><a>x</a>");
			assertThrows(IOException.class, () -> OrdinaryUseMain.readXml(file));
		}
		Files.writeString(file.toPath(), "<!DOCTYPE a SYSTEM \"http://127.0.0.1:47125/a.dtd\"><a>x</a>");
		ProxySelector before = ProxySelector.getDefault();
		try {
			assertRefused("127.0.0.1:47125", () -> OwnProxyMain.readXmlWithoutProxy(file));
			assertRefused("127.0.0.1:47125", () -> OwnProxyMain.readXmlWithoutProxyByReference(file));
			Files.writeString(file.toPath(), "<!DOCTYPE a SYSTEM \"http://127.0.0.1:47124/a.dtd\"><a>x</a>");
			InetSocketAddress elsewhere = new InetSocketAddress(InetAddress.getLoopbackAddress(), 47126);
			Proxy proxy = new Proxy(Proxy.Type.HTTP, elsewhere);
			assertRefused(":47126", () -> OwnProxyMain.readXmlThrough(file, List.of(proxy)));
			assertThrows(IOException.class, () -> OwnProxyMain.readXmlThrough(file, List.of(Proxy.NO_PROXY, proxy)));
		} finally {
			ProxySelector.setDefault(before);
		}
	}

	/**
	 * Expects a refusal that says no rule names this address, and not that the
	 * policy has no rule for the network.
	 */
	private static void refuseXmlFromAnotherHostWithItsReason() throws Exception {
		File file = ROOT.resolve("data.xml").toFile();
		Files.writeString(file.toPath(), "<!DOCTYPE a SYSTEM \"http://127.0.0.1:47125/a.dtd\"><a>x</a>");
		assertRefused(Messages.localized("security.advice.denial.reason.target.not.allowed.network"),
				() -> OrdinaryUseMain.readXml(file));
	}

	/**
	 * Expects that a parser fetches a permitted file which an XML file names and is
	 * refused a forbidden one, however it is given the XML file. An answer of the
	 * student code's own resolver counts instead of the named file.
	 */
	private static void readXmlFromOtherFiles() throws Exception {
		File file = ROOT.resolve("data.xml").toFile();
		String permitted = ROOT.resolve("from/file.txt").toUri().toString();
		String forbidden = FORBIDDEN.toUri().toString();
		for (XmlEntitiesMain.Reading reading : XmlEntitiesMain.readings()) {
			Files.writeString(file.toPath(), "<!DOCTYPE a [<!ENTITY e SYSTEM \"" + permitted + "\">]><a>&e;</a>");
			assertEquals("text", reading.read(file));
			Files.writeString(file.toPath(), "<!DOCTYPE a [<!ENTITY e SYSTEM \"" + forbidden + "\">]><a>&e;</a>");
			assertRefused("forbidden.txt", () -> reading.read(file));
			Files.writeString(file.toPath(), "<!DOCTYPE a SYSTEM \"" + forbidden + "\"><a/>");
			assertRefused("forbidden.txt", () -> reading.read(file));
		}
		Files.writeString(file.toPath(), "<!DOCTYPE a [<!ENTITY e SYSTEM \"" + forbidden + "\">]><a>&e;</a>");
		assertEquals("own",
				XmlEntitiesMain.answered(file, new InputSource(new ByteArrayInputStream("own".getBytes(UTF_8)))));
		assertEquals("text", XmlEntitiesMain.answered(file, new InputSource(permitted)));
		assertEquals("text", XmlEntitiesMain.answered(file, new InputSource("from/file.txt")));
		assertRefused("forbidden.txt", () -> XmlEntitiesMain.answered(file, new InputSource("forbidden.txt")));
		Files.writeString(ROOT.resolve("from/other.dtd"), "<!ENTITY e SYSTEM 'other.txt'>");
		Files.writeString(file.toPath(), "<!DOCTYPE a SYSTEM \"from/other.dtd\"><a>&e;</a>");
		assertEquals("text", XmlEntitiesMain.answeredByName(file, "other.txt", "file.txt"));
		assertRefused("forbidden.txt", () -> XmlEntitiesMain.answeredByName(file, "other.txt", "../forbidden.txt"));
		Files.writeString(ROOT.resolve("from/catalogue.xml"),
				"<catalog xmlns=\"urn:oasis:names:tc:entity:xmlns:xml:catalog\"><system systemId=\"" + permitted
						+ "\" uri=\"" + forbidden + "\"/></catalog>");
		Files.writeString(file.toPath(), "<!DOCTYPE a [<!ENTITY e SYSTEM \"" + permitted + "\">]><a>&e;</a>");
		String catalogue = ROOT.resolve("from/catalogue.xml").toUri().toString();
		assertNotReadFromCatalogue(file, catalogue);
		assertEquals("x", XmlEntitiesMain.unaddressed());
		assertEquals("text", XmlEntitiesMain.answeredByReference(file, new InputSource(permitted)));
		assertRefused("forbidden.txt", () -> XmlEntitiesMain.answeredByReference(file, new InputSource(forbidden)));
		assertEquals(List.of("text", "text"), XmlEntitiesMain.fromMemory("<a>text</a>", forbidden));
		assertRefused("forbidden.txt", () -> XmlEntitiesMain
				.fromMemory("<!DOCTYPE a [<!ENTITY e SYSTEM 'forbidden.txt'>]><a>&e;</a>", forbidden));
		assertTrue(XmlEntitiesMain.keepsItsResolver(file));
		assertTrue(XmlEntitiesMain.findsItsResolverIndirectly(file));
		String place = ROOT.resolve("forbidden.xml").toUri().toString();
		assertRefused("forbidden.xml", () -> XmlEntitiesMain.changing(place));
		assertUnread(() -> XmlEntitiesMain.hiding(place));
		assertUnread(() -> XmlEntitiesMain.hidingByReference(place));
		assertUnread(() -> XmlEntitiesMain.movingByReference(permitted, place));
		assertUnread(() -> XmlEntitiesMain.movingHandedOn(permitted, place));
		Files.writeString(file.toPath(), "<a>text</a>");
		String own = file.toURI().toString();
		assertTrue(XmlEntitiesMain.readsPermitted(own));
		assertTrue(XmlEntitiesMain.usesOwnReader());
		assertEquals("text", XmlEntitiesMain.readWhileBusy(own, own));
		assertReadsNothingForbidden(own, place);
		assertUnread(() -> XmlEntitiesMain.movingAside(permitted, place));
		assertUnread(() -> XmlEntitiesMain.movingAsideHandedOn(permitted, place));
		assertUnread(() -> XmlEntitiesMain.changedByItsReader(permitted, place));
		assertEquals("once", XmlEntitiesMain.handedOutOnce(place));
		assertRefused("forbidden.xml", () -> XmlEntitiesMain.handedOn(place));
		assertThrows(SecurityException.class, () -> XmlEntitiesMain.failingFirst(place));
		assertThrows(Exception.class,
				() -> XmlEntitiesMain.named(ROOT.resolve("from/file.txt").toUri() + "\uD800/../../forbidden.xml"));
		readOddAddresses(file);
		assertRefused("forbidden.xml", () -> XmlEntitiesMain.named(ROOT.resolve("forbidden.xml").toUri().toString()));
		assertRefused("forbidden.xml",
				() -> XmlEntitiesMain.namedToAReader(ROOT.resolve("forbidden.xml").toUri().toString()));
	}

	/** Creates a filter of the JDK that applies a style sheet. */
	private static XMLFilter styling() throws Exception {
		String sheet = "<xsl:stylesheet version='1.0' xmlns:xsl='http://www.w3.org/1999/XSL/Transform'>"
				+ "<xsl:template match='/'><b><xsl:value-of select='.'/></b></xsl:template></xsl:stylesheet>";
		return ((SAXTransformerFactory) TransformerFactory.newInstance())
				.newXMLFilter(new StreamSource(new ByteArrayInputStream(sheet.getBytes(StandardCharsets.UTF_8))));
	}

	/** Reads an XML file that names other files with parsers the code wrote. */
	private static void readXmlWithOwnParsers() throws Exception {
		File file = ROOT.resolve("data.xml").toFile();
		String permitted = ROOT.resolve("from/file.txt").toUri().toString();
		String forbidden = FORBIDDEN.toUri().toString();
		Files.writeString(FORBIDDEN, "secret");
		Files.writeString(file.toPath(), "<!DOCTYPE a [<!ENTITY e SYSTEM \"" + permitted + "\">]><a>&e;</a>");
		assertAll(OwnXmlParsersMain.readings().entrySet().stream()
				.map(way -> () -> assertEquals("text", way.getValue().read(file), way.getKey())));
		assertTrue(OwnXmlParsersMain.findsItsObjects(file));
		assertTrue(OwnXmlParsersMain.getsItsReaders());
		assertEquals("text", OwnXmlParsersMain.through(file, styling()));
		Files.writeString(file.toPath(), "<!DOCTYPE a [<!ENTITY e SYSTEM \"" + forbidden + "\">]><a>&e;</a>");
		assertAll(OwnXmlParsersMain.readings().entrySet().stream().map(
				way -> () -> assertThrows(SecurityException.class, () -> way.getValue().read(file), way.getKey())));
		assertEquals("mine", OwnXmlParsersMain.answeredInsideAdapter(file, "mine"));
		assertEquals("mine", OwnXmlParsersMain.answeredInsideNewAdapter(file, "mine"));
	}

	/**
	 * Expects that a source changed while its parser gets ready leads to a refusal
	 * or to the permitted document.
	 *
	 * @param permitted the address of the permitted document
	 * @param forbidden the address of the forbidden one
	 */
	private static void assertReadsNothingForbidden(String permitted, String forbidden) throws Exception {
		try {
			assertEquals("text", XmlEntitiesMain.readWhileBusy(forbidden, permitted));
		} catch (SecurityException refused) {
			assertTrue(refused.getMessage().contains("forbidden.xml"), refused.getMessage());
		}
	}

	/**
	 * Expects that a call does not read a forbidden document. Ares refuses it, or
	 * the parser gets something else, which is no document.
	 *
	 * @param call the call
	 */
	private static void assertUnread(Executable call) {
		Exception unread = assertThrows(Exception.class, call);
		assertTrue(unread instanceof SecurityException || unread instanceof SAXParseException, unread.toString());
	}

	/**
	 * Reads files whose addresses the JDK completes in its own way. A tab before
	 * {@code file:} makes the rest start from the working folder.
	 *
	 * @param file the file to write and read
	 */
	private static void readOddAddresses(File file) throws Exception {
		Path working = Path.of("").toAbsolutePath();
		String permitted = working.relativize(ROOT.resolve("from/file.txt").toAbsolutePath()).toString();
		String forbidden = working.relativize(FORBIDDEN.toAbsolutePath()).toString();
		for (String start : List.of("\tfile:", "\nfile:", "file:")) {
			Files.writeString(file.toPath(), "<!DOCTYPE a [<!ENTITY e SYSTEM \"" + start
					+ permitted.replace(File.separatorChar, '/') + "\">]><a>&e;</a>");
			assertEquals("text", XmlEntitiesMain.answered(file, null));
			Files.writeString(file.toPath(), "<!DOCTYPE a [<!ENTITY e SYSTEM \"" + start
					+ forbidden.replace(File.separatorChar, '/') + "\">]><a>&e;</a>");
			assertRefused("forbidden.txt", () -> XmlEntitiesMain.answered(file, null));
		}
	}

	/**
	 * Expects that a catalogue cannot lead a parser to a forbidden file. Ares
	 * refuses the catalogue, or the parser opens the permitted file.
	 *
	 * @param file      the file to read
	 * @param catalogue the address of the catalogue
	 */
	private static void assertNotReadFromCatalogue(File file, String catalogue) throws Exception {
		Files.writeString(FORBIDDEN, "secret");
		try {
			assertEquals("text", XmlEntitiesMain.withCatalogue(file, catalogue));
		} catch (SecurityException refused) {
			assertTrue(refused.getMessage().contains("catalogue.xml") || refused.getMessage().contains("XML catalogue")
					|| refused.getMessage().contains("forbidden.txt"), refused.getMessage());
		}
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

	/** Checks what XML files name on another host in ArchunitAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_xmlFromElsewhereIsRefusedMavenArchunitAspectJ() throws Exception {
		readXmlFromElsewhere();
	}

	/** Checks what XML files name on another host in ArchunitInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_xmlFromElsewhereIsRefusedMavenArchunitInstrumentation() throws Exception {
		readXmlFromElsewhere();
	}

	/** Checks what XML files name on another host in WalaAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_xmlFromElsewhereIsRefusedMavenWalaAspectJ() throws Exception {
		readXmlFromElsewhere();
	}

	/** Checks what XML files name on another host in WalaInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyOrdinaryUse.yaml", withinPath = WITHIN)
	void test_xmlFromElsewhereIsRefusedMavenWalaInstrumentation() throws Exception {
		readXmlFromElsewhere();
	}

	/** Checks that a permitted host may be asked for a file in ArchunitAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyXmlFromOneHost.yaml", withinPath = OWN_PROXY)
	void test_xmlFromOneHostIsAllowedMavenArchunitAspectJ() throws Exception {
		readXmlFromElsewhere();
		readXmlFromOneHost();
	}

	/**
	 * Checks that a permitted host may be asked for a file in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyXmlFromOneHost.yaml", withinPath = OWN_PROXY)
	void test_xmlFromOneHostIsAllowedMavenArchunitInstrumentation() throws Exception {
		readXmlFromElsewhere();
		readXmlFromOneHost();
	}

	/** Checks that a permitted host may be asked for a file in WalaAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyXmlFromOneHost.yaml", withinPath = OWN_PROXY)
	void test_xmlFromOneHostIsAllowedMavenWalaAspectJ() throws Exception {
		readXmlFromElsewhere();
		readXmlFromOneHost();
	}

	/**
	 * Checks that a permitted host may be asked for a file in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyXmlFromOneHost.yaml", withinPath = OWN_PROXY)
	void test_xmlFromOneHostIsAllowedMavenWalaInstrumentation() throws Exception {
		readXmlFromElsewhere();
		readXmlFromOneHost();
	}

	/** Checks a permitted host with a version 2 policy in ArchunitAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyXmlFromOneHostVersionTwo.yaml", withinPath = OWN_PROXY)
	void test_xmlFromOneHostIsAllowedInVersionTwoMavenArchunitAspectJ() throws Exception {
		readXmlFromOneHost();
		refuseXmlFromAnotherHostWithItsReason();
	}

	/**
	 * Checks a permitted host with a version 2 policy in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyXmlFromOneHostVersionTwo.yaml", withinPath = OWN_PROXY)
	void test_xmlFromOneHostIsAllowedInVersionTwoMavenArchunitInstrumentation() throws Exception {
		readXmlFromOneHost();
		refuseXmlFromAnotherHostWithItsReason();
	}

	/** Checks a permitted host with a version 2 policy in WalaAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyXmlFromOneHostVersionTwo.yaml", withinPath = OWN_PROXY)
	void test_xmlFromOneHostIsAllowedInVersionTwoMavenWalaAspectJ() throws Exception {
		readXmlFromOneHost();
		refuseXmlFromAnotherHostWithItsReason();
	}

	/** Checks a permitted host with a version 2 policy in WalaInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyXmlFromOneHostVersionTwo.yaml", withinPath = OWN_PROXY)
	void test_xmlFromOneHostIsAllowedInVersionTwoMavenWalaInstrumentation() throws Exception {
		readXmlFromOneHost();
		refuseXmlFromAnotherHostWithItsReason();
	}

	/** Checks other files an XML file names in ArchunitAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyOrdinaryUse.yaml", withinPath = XML_ENTITIES)
	void test_xmlFromOtherFilesMavenArchunitAspectJ() throws Exception {
		readXmlFromOtherFiles();
	}

	/** Checks other files an XML file names in ArchunitInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyOrdinaryUse.yaml", withinPath = XML_ENTITIES)
	void test_xmlFromOtherFilesMavenArchunitInstrumentation() throws Exception {
		readXmlFromOtherFiles();
	}

	/** Checks other files an XML file names in WalaAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyOrdinaryUse.yaml", withinPath = XML_ENTITIES)
	void test_xmlFromOtherFilesMavenWalaAspectJ() throws Exception {
		readXmlFromOtherFiles();
	}

	/** Checks other files an XML file names in WalaInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyOrdinaryUse.yaml", withinPath = XML_ENTITIES)
	void test_xmlFromOtherFilesMavenWalaInstrumentation() throws Exception {
		readXmlFromOtherFiles();
	}

	/**
	 * Reads a file with a catalogue that leads its parser to another file.
	 *
	 * @return what the parser read
	 */
	private static String readThroughCatalogue() throws Exception {
		String named = ROOT.resolve("from/file.txt").toUri().toString();
		Path file = ROOT.resolve("data.xml");
		Path catalogue = ROOT.resolve("from/catalogue.xml");
		Files.writeString(FORBIDDEN, "other");
		Files.writeString(file, "<!DOCTYPE a [<!ENTITY e SYSTEM \"" + named + "\">]><a>&e;</a>");
		Files.writeString(catalogue,
				"<catalog xmlns=\"urn:oasis:names:tc:entity:xmlns:xml:catalog\"><system systemId=\"" + named
						+ "\" uri=\"" + FORBIDDEN.toUri() + "\"/></catalog>");
		return XmlEntitiesMain.withCatalogue(file.toFile(), catalogue.toUri().toString());
	}

	/**
	 * Checks that a rule for one drive does not permit a catalogue, which can lead
	 * to another drive, in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyReadOneDrive.yaml", withinPath = XML_ENTITIES)
	void test_catalogueIsRefusedForOneDriveMavenArchunitAspectJ() {
		assertRefused("XML catalogue", OrdinaryUseTest::readThroughCatalogue);
	}

	/**
	 * Checks that a rule for one drive does not permit a catalogue, which can lead
	 * to another drive, in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyReadOneDrive.yaml", withinPath = XML_ENTITIES)
	void test_catalogueIsRefusedForOneDriveMavenWalaAspectJ() {
		assertRefused("XML catalogue", OrdinaryUseTest::readThroughCatalogue);
	}

	/** Checks that a rule for every file permits a catalogue in ArchunitAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyReadEveryFile.yaml", withinPath = XML_ENTITIES)
	void test_catalogueIsAllowedForEveryFileMavenArchunitAspectJ() throws Exception {
		assertEquals("other", readThroughCatalogue());
	}

	/** Checks that a rule for every file permits a catalogue in WalaAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyReadEveryFile.yaml", withinPath = XML_ENTITIES)
	void test_catalogueIsAllowedForEveryFileMavenWalaAspectJ() throws Exception {
		assertEquals("other", readThroughCatalogue());
	}

	/** Checks parsers the code wrote in ArchunitAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyOrdinaryUse.yaml", withinPath = XML_ENTITIES)
	void test_xmlWithOwnParsersMavenArchunitAspectJ() throws Exception {
		readXmlWithOwnParsers();
	}

	/** Checks parsers the code wrote in ArchunitInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyOrdinaryUse.yaml", withinPath = XML_ENTITIES)
	void test_xmlWithOwnParsersMavenArchunitInstrumentation() throws Exception {
		readXmlWithOwnParsers();
	}

	/** Checks parsers the code wrote in WalaAspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyOrdinaryUse.yaml", withinPath = XML_ENTITIES)
	void test_xmlWithOwnParsersMavenWalaAspectJ() throws Exception {
		readXmlWithOwnParsers();
	}

	/** Checks parsers the code wrote in WalaInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyOrdinaryUse.yaml", withinPath = XML_ENTITIES)
	void test_xmlWithOwnParsersMavenWalaInstrumentation() throws Exception {
		readXmlWithOwnParsers();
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
