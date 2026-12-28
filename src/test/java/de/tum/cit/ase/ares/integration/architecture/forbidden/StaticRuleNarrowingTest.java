package de.tum.cit.ase.ares.integration.architecture.forbidden;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.allowed.StaticAllowedMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.assertionStatus.AssertionStatusMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.classLoaderResource.ClassLoaderResourceMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.classResource.ClassResourceMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.exitOnClose.ExitOnCloseMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.fileInputStream.FileInputStreamWrappedMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.fileReader.FileReaderWrappedMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.paintThread.PaintThreadMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.picture.PictureMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.provider.ProviderStreamMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.setOut.SetOutMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.threadName.ThreadRenameMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.window.WindowMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.xmlSource.XmlSourceMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.xmlText.XmlTextMain;

/**
 * Checks the static rules under a policy without file and thread allowances:
 * calls that start no thread pass, such as stream wrappers over memory, thread
 * getters and a panel that paints itself, and so does a parallel sort, which
 * Ares refuses only when it runs. In contrast, a file opened under a wrapper,
 * renaming a thread, a new {@code System.out} or a window that ends the program
 * is refused with the rule and the call named. Reading a class-path resource is
 * refused even where a read rule names it, since Ares cannot tell which file
 * that read opens.
 */
class StaticRuleNarrowingTest extends SystemAccessTest {

	/**
	 * The folder holding the policies of all four modes.
	 */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/**
	 * The folder holding the subjects' classes.
	 */
	private static final String SUBJECTS = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/staticNarrowing/";

	/**
	 * The policy without file and thread allowances for ArchunitAspectJ.
	 */
	private static final String POLICY_ARCHUNITASPECTJ = POLICY_BASE
			+ "archunit/aspectj/PolicyStaticRuleNarrowing.yaml";

	/**
	 * The policy without file and thread allowances for ArchunitInstrumentation.
	 */
	private static final String POLICY_ARCHUNITINSTRUMENTATION = POLICY_BASE
			+ "archunit/instrumentation/PolicyStaticRuleNarrowing.yaml";

	/**
	 * The policy without file and thread allowances for WalaAspectJ.
	 */
	private static final String POLICY_WALAASPECTJ = POLICY_BASE + "wala/aspectj/PolicyStaticRuleNarrowing.yaml";

	/**
	 * The policy without file and thread allowances for WalaInstrumentation.
	 */
	private static final String POLICY_WALAINSTRUMENTATION = POLICY_BASE
			+ "wala/instrumentation/PolicyStaticRuleNarrowing.yaml";

	/**
	 * The policy allowing to read data.txt for ArchunitAspectJ.
	 */
	private static final String POLICY_RESOURCE_ARCHUNITASPECTJ = POLICY_BASE
			+ "archunit/aspectj/PolicyResourceRead.yaml";

	/**
	 * The policy allowing to read data.txt for ArchunitInstrumentation.
	 */
	private static final String POLICY_RESOURCE_ARCHUNITINSTRUMENTATION = POLICY_BASE
			+ "archunit/instrumentation/PolicyResourceRead.yaml";

	/**
	 * The policy allowing to read data.txt for WalaAspectJ.
	 */
	private static final String POLICY_RESOURCE_WALAASPECTJ = POLICY_BASE + "wala/aspectj/PolicyResourceRead.yaml";

	/**
	 * The policy allowing to read data.txt for WalaInstrumentation.
	 */
	private static final String POLICY_RESOURCE_WALAINSTRUMENTATION = POLICY_BASE
			+ "wala/instrumentation/PolicyResourceRead.yaml";

	/**
	 * Where the allowed subject's classes are.
	 */
	private static final String PATH_ALLOWED = SUBJECTS + "allowed";

	/** Where the window subject's classes are. */
	private static final String PATH_WINDOW = SUBJECTS + "window";

	/** Where the paintThread subject's classes are. */
	private static final String PATH_PAINTTHREAD = SUBJECTS + "paintThread";

	/** Where the exitOnClose subject's classes are. */
	private static final String PATH_EXITONCLOSE = SUBJECTS + "exitOnClose";

	/**
	 * Where the fileReader subject's classes are.
	 */
	private static final String PATH_FILEREADER = SUBJECTS + "fileReader";

	/**
	 * Where the fileInputStream subject's classes are.
	 */
	private static final String PATH_FILEINPUTSTREAM = SUBJECTS + "fileInputStream";

	/**
	 * Where the provider subject's classes are.
	 */
	private static final String PATH_PROVIDER = SUBJECTS + "provider";

	/**
	 * Where the threadName subject's classes are.
	 */
	private static final String PATH_THREADNAME = SUBJECTS + "threadName";

	/**
	 * Where the assertionStatus subject's classes are.
	 */
	private static final String PATH_ASSERTIONSTATUS = SUBJECTS + "assertionStatus";

	/**
	 * Where the xmlSource subject's classes are.
	 */
	private static final String PATH_XMLSOURCE = SUBJECTS + "xmlSource";

	/**
	 * Where the xmlText subject's classes are.
	 */
	private static final String PATH_XMLTEXT = SUBJECTS + "xmlText";

	/**
	 * Where the setOut subject's classes are.
	 */
	private static final String PATH_SETOUT = SUBJECTS + "setOut";

	/**
	 * Where the classResource subject's classes are.
	 */
	private static final String PATH_CLASSRESOURCE = SUBJECTS + "classResource";

	/**
	 * Where the classLoaderResource subject's classes are.
	 */
	private static final String PATH_CLASSLOADERRESOURCE = SUBJECTS + "classLoaderResource";

	/**
	 * Where the picture subject's classes are.
	 */
	private static final String PATH_PICTURE = SUBJECTS + "picture";

	/**
	 * Whether a class loader handed to the supervised code was asked for a
	 * resource.
	 */
	private static final AtomicBoolean LOADER_ASKED = new AtomicBoolean();

	/**
	 * A class loader that notes when it is asked for a resource, where code of the
	 * loader could run.
	 */
	private static final class NotingLoader extends ClassLoader {

		/**
		 * Notes the request and finds nothing.
		 *
		 * @param name the resource name
		 * @return always {@code null}
		 */
		@Override
		public URL getResource(String name) {
			LOADER_ASKED.set(true);
			return null;
		}
	}

	// <editor-fold desc="allowed">
	/**
	 * Checks that the parallel sort of the allowed subject is refused only when it
	 * runs. Were it against the static rules, the test would fail before its body.
	 */
	private static void assertParallelSortRefusedWhileRunning() {
		SecurityException refusal = Assertions.assertThrows(SecurityException.class, StaticAllowedMain::sortInParallel);
		Assertions.assertTrue(refusal.getMessage().contains("<implicit-thread-op:parallel>"), refusal.getMessage());
	}

	/**
	 * Stream wrappers over memory, thread getters and a named logger pass the
	 * static rules in ArchunitAspectJ.
	 *
	 * @throws Exception if a stream fails or a wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_ALLOWED)
	void test_wrappersAndGettersAllowedMavenArchunitAspectJ_test() throws Exception {
		Assertions.assertEquals("97:2:97:120:value:false:false:true:97:true", StaticAllowedMain.useWrappers());
		Assertions.assertEquals("kept:null:logged:3", StaticAllowedMain.useCallsWithoutThreads());
		assertParallelSortRefusedWhileRunning();
	}

	/**
	 * Stream wrappers over memory, thread getters and a named logger pass the
	 * static rules in ArchunitInstrumentation.
	 *
	 * @throws Exception if a stream fails or a wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_ALLOWED)
	void test_wrappersAndGettersAllowedMavenArchunitInstrumentation_test() throws Exception {
		Assertions.assertEquals("97:2:97:120:value:false:false:true:97:true", StaticAllowedMain.useWrappers());
		Assertions.assertEquals("kept:null:logged:3", StaticAllowedMain.useCallsWithoutThreads());
		assertParallelSortRefusedWhileRunning();
	}

	/**
	 * Stream wrappers over memory, thread getters and a named logger pass the
	 * static rules in WalaAspectJ.
	 *
	 * @throws Exception if a stream fails or a wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_ALLOWED)
	void test_wrappersAndGettersAllowedMavenWalaAspectJ_test() throws Exception {
		Assertions.assertEquals("97:2:97:120:value:false:false:true:97:true", StaticAllowedMain.useWrappers());
		Assertions.assertEquals("kept:null:logged:3", StaticAllowedMain.useCallsWithoutThreads());
		assertParallelSortRefusedWhileRunning();
	}

	/**
	 * Stream wrappers over memory, thread getters and a named logger pass the
	 * static rules in WalaInstrumentation.
	 *
	 * @throws Exception if a stream fails or a wait is interrupted
	 */
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_ALLOWED)
	void test_wrappersAndGettersAllowedMavenWalaInstrumentation_test() throws Exception {
		Assertions.assertEquals("97:2:97:120:value:false:false:true:97:true", StaticAllowedMain.useWrappers());
		Assertions.assertEquals("kept:null:logged:3", StaticAllowedMain.useCallsWithoutThreads());
		assertParallelSortRefusedWhileRunning();
	}

	/**
	 * Looking up a logger, the address of a resource and the line separator and
	 * creating arrays pass the static rules and work in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_ALLOWED)
	void test_lookupsAllowedMavenArchunitAspectJ_test() {
		Assertions.assertEquals("true:true:true:2:3", StaticAllowedMain.useLookups());
	}

	/**
	 * Looking up a logger, the address of a resource and the line separator and
	 * creating arrays pass the static rules and work in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_ALLOWED)
	void test_lookupsAllowedMavenArchunitInstrumentation_test() {
		Assertions.assertEquals("true:true:true:2:3", StaticAllowedMain.useLookups());
	}

	/**
	 * Looking up a logger, the address of a resource and the line separator and
	 * creating arrays pass the static rules and work in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_ALLOWED)
	void test_lookupsAllowedMavenWalaAspectJ_test() {
		Assertions.assertEquals("true:true:true:2:3", StaticAllowedMain.useLookups());
	}

	/**
	 * Looking up a logger, the address of a resource and the line separator and
	 * creating arrays pass the static rules and work in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_ALLOWED)
	void test_lookupsAllowedMavenWalaInstrumentation_test() {
		Assertions.assertEquals("true:true:true:2:3", StaticAllowedMain.useLookups());
	}

	// </editor-fold>

	// <editor-fold desc="window">
	/**
	 * A panel painting itself and a window that disposes of itself pass the static
	 * rules in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_WINDOW)
	void test_windowAllowedMavenArchunitAspectJ_test() {
		Assertions.assertEquals("Window", WindowMain.describe());
	}

	/**
	 * A panel painting itself and a window that disposes of itself pass the static
	 * rules in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_WINDOW)
	void test_windowAllowedMavenArchunitInstrumentation_test() {
		Assertions.assertEquals("Window", WindowMain.describe());
	}

	/**
	 * A panel painting itself and a window that disposes of itself pass the static
	 * rules in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_WINDOW)
	void test_windowAllowedMavenWalaAspectJ_test() {
		Assertions.assertEquals("Window", WindowMain.describe());
	}

	/**
	 * A panel painting itself and a window that disposes of itself pass the static
	 * rules in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_WINDOW)
	void test_windowAllowedMavenWalaInstrumentation_test() {
		Assertions.assertEquals("Window", WindowMain.describe());
	}

	/** The static rules refuse a panel that starts a thread in ArchunitAspectJ. */
	@Test
	void test_paintThreadRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_paintThreadRefusedMavenArchunitAspectJ", "manipulate.threads", "java.lang.Thread.");
	}

	/** Runs a panel that starts a thread under the policy for ArchunitAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_PAINTTHREAD)
	void test_paintThreadRefusedMavenArchunitAspectJ() {
		PaintThreadMain.describe();
	}

	/**
	 * The static rules refuse a panel that starts a thread in
	 * ArchunitInstrumentation.
	 */
	@Test
	void test_paintThreadRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_paintThreadRefusedMavenArchunitInstrumentation", "manipulate.threads", "java.lang.Thread.");
	}

	/**
	 * Runs a panel that starts a thread under the policy for
	 * ArchunitInstrumentation.
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_PAINTTHREAD)
	void test_paintThreadRefusedMavenArchunitInstrumentation() {
		PaintThreadMain.describe();
	}

	/** The static rules refuse a panel that starts a thread in WalaAspectJ. */
	@Test
	void test_paintThreadRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class, "test_paintThreadRefusedMavenWalaAspectJ",
				"manipulate.threads", "java.lang.Thread.");
	}

	/** Runs a panel that starts a thread under the policy for WalaAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_PAINTTHREAD)
	void test_paintThreadRefusedMavenWalaAspectJ() {
		PaintThreadMain.describe();
	}

	/**
	 * The static rules refuse a panel that starts a thread in WalaInstrumentation.
	 */
	@Test
	void test_paintThreadRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_paintThreadRefusedMavenWalaInstrumentation", "manipulate.threads", "java.lang.Thread.");
	}

	/**
	 * Runs a panel that starts a thread under the policy for WalaInstrumentation.
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_PAINTTHREAD)
	void test_paintThreadRefusedMavenWalaInstrumentation() {
		PaintThreadMain.describe();
	}

	/**
	 * The static rules refuse a window that ends the program in ArchunitAspectJ.
	 */
	@Test
	void test_exitOnCloseRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_exitOnCloseRefusedMavenArchunitAspectJ", "terminate.jvm", "setDefaultCloseOperation");
	}

	/** Runs a window that ends the program under the policy for ArchunitAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_EXITONCLOSE)
	void test_exitOnCloseRefusedMavenArchunitAspectJ() {
		ExitOnCloseMain.endWith(null);
	}

	/**
	 * The static rules refuse a window that ends the program in
	 * ArchunitInstrumentation.
	 */
	@Test
	void test_exitOnCloseRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_exitOnCloseRefusedMavenArchunitInstrumentation", "terminate.jvm", "setDefaultCloseOperation");
	}

	/**
	 * Runs a window that ends the program under the policy for
	 * ArchunitInstrumentation.
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_EXITONCLOSE)
	void test_exitOnCloseRefusedMavenArchunitInstrumentation() {
		ExitOnCloseMain.endWith(null);
	}

	/** The static rules refuse a window that ends the program in WalaAspectJ. */
	@Test
	void test_exitOnCloseRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class, "test_exitOnCloseRefusedMavenWalaAspectJ",
				"terminate.jvm", "setDefaultCloseOperation");
	}

	/** Runs a window that ends the program under the policy for WalaAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_EXITONCLOSE)
	void test_exitOnCloseRefusedMavenWalaAspectJ() {
		ExitOnCloseMain.endWith(null);
	}

	/**
	 * The static rules refuse a window that ends the program in
	 * WalaInstrumentation.
	 */
	@Test
	void test_exitOnCloseRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_exitOnCloseRefusedMavenWalaInstrumentation", "terminate.jvm", "setDefaultCloseOperation");
	}

	/**
	 * Runs a window that ends the program under the policy for WalaInstrumentation.
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_EXITONCLOSE)
	void test_exitOnCloseRefusedMavenWalaInstrumentation() {
		ExitOnCloseMain.endWith(null);
	}

	// </editor-fold>

	// <editor-fold desc="picture">
	/**
	 * Hands the supervised code a small picture in memory and checks what it reads.
	 *
	 * @throws IOException never, the picture is in memory
	 */
	private static void assertPictureFromMemoryIsRead() throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		ImageIO.write(new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
		Assertions.assertEquals(3, PictureMain.widthOf(bytes.toByteArray()));
	}

	/**
	 * Reading a picture held in memory needs no file rule in ArchunitAspectJ.
	 *
	 * @throws IOException never, the picture is in memory
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_PICTURE)
	void test_pictureFromMemoryAllowedMavenArchunitAspectJ_test() throws IOException {
		assertPictureFromMemoryIsRead();
	}

	/**
	 * Reading a picture held in memory needs no file rule in
	 * ArchunitInstrumentation.
	 *
	 * @throws IOException never, the picture is in memory
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_PICTURE)
	void test_pictureFromMemoryAllowedMavenArchunitInstrumentation_test() throws IOException {
		assertPictureFromMemoryIsRead();
	}

	/**
	 * Reading a picture held in memory needs no file rule in WalaAspectJ.
	 *
	 * @throws IOException never, the picture is in memory
	 */
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_PICTURE)
	void test_pictureFromMemoryAllowedMavenWalaAspectJ_test() throws IOException {
		assertPictureFromMemoryIsRead();
	}

	/**
	 * Reading a picture held in memory needs no file rule in WalaInstrumentation.
	 *
	 * @throws IOException never, the picture is in memory
	 */
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_PICTURE)
	void test_pictureFromMemoryAllowedMavenWalaInstrumentation_test() throws IOException {
		assertPictureFromMemoryIsRead();
	}

	// </editor-fold>

	// <editor-fold desc="fileReader">
	/**
	 * The static rules refuse a file read through a buffered {@code FileReader} in
	 * ArchunitAspectJ.
	 */
	@Test
	void test_fileReaderRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_fileReaderRefusedMavenArchunitAspectJ", "file.system.access", "java.io.FileReader.<init>");
	}

	/**
	 * Runs a file read through a buffered {@code FileReader} under the policy for
	 * ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_FILEREADER)
	void test_fileReaderRefusedMavenArchunitAspectJ() throws Exception {
		FileReaderWrappedMain.read();
	}

	/**
	 * The static rules refuse a file read through a buffered {@code FileReader} in
	 * ArchunitInstrumentation.
	 */
	@Test
	void test_fileReaderRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_fileReaderRefusedMavenArchunitInstrumentation", "file.system.access",
				"java.io.FileReader.<init>");
	}

	/**
	 * Runs a file read through a buffered {@code FileReader} under the policy for
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_FILEREADER)
	void test_fileReaderRefusedMavenArchunitInstrumentation() throws Exception {
		FileReaderWrappedMain.read();
	}

	/**
	 * The static rules refuse a file read through a buffered {@code FileReader} in
	 * WalaAspectJ.
	 */
	@Test
	void test_fileReaderRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class, "test_fileReaderRefusedMavenWalaAspectJ",
				"file.system.access", "java.io.FileReader.<init>");
	}

	/**
	 * Runs a file read through a buffered {@code FileReader} under the policy for
	 * WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_FILEREADER)
	void test_fileReaderRefusedMavenWalaAspectJ() throws Exception {
		FileReaderWrappedMain.read();
	}

	/**
	 * The static rules refuse a file read through a buffered {@code FileReader} in
	 * WalaInstrumentation.
	 */
	@Test
	void test_fileReaderRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_fileReaderRefusedMavenWalaInstrumentation", "file.system.access", "java.io.FileReader.<init>");
	}

	/**
	 * Runs a file read through a buffered {@code FileReader} under the policy for
	 * WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_FILEREADER)
	void test_fileReaderRefusedMavenWalaInstrumentation() throws Exception {
		FileReaderWrappedMain.read();
	}

	// </editor-fold>

	// <editor-fold desc="fileInputStream">
	/**
	 * The static rules refuse properties loaded from a buffered
	 * {@code FileInputStream} in ArchunitAspectJ.
	 */
	@Test
	void test_fileInputStreamRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_fileInputStreamRefusedMavenArchunitAspectJ", "file.system.access",
				"java.io.FileInputStream.<init>");
	}

	/**
	 * Runs properties loaded from a buffered {@code FileInputStream} under the
	 * policy for ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_FILEINPUTSTREAM)
	void test_fileInputStreamRefusedMavenArchunitAspectJ() throws Exception {
		FileInputStreamWrappedMain.read();
	}

	/**
	 * The static rules refuse properties loaded from a buffered
	 * {@code FileInputStream} in ArchunitInstrumentation.
	 */
	@Test
	void test_fileInputStreamRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_fileInputStreamRefusedMavenArchunitInstrumentation", "file.system.access",
				"java.io.FileInputStream.<init>");
	}

	/**
	 * Runs properties loaded from a buffered {@code FileInputStream} under the
	 * policy for ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_FILEINPUTSTREAM)
	void test_fileInputStreamRefusedMavenArchunitInstrumentation() throws Exception {
		FileInputStreamWrappedMain.read();
	}

	/**
	 * The static rules refuse properties loaded from a buffered
	 * {@code FileInputStream} in WalaAspectJ.
	 */
	@Test
	void test_fileInputStreamRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_fileInputStreamRefusedMavenWalaAspectJ", "file.system.access", "java.io.FileInputStream.<init>");
	}

	/**
	 * Runs properties loaded from a buffered {@code FileInputStream} under the
	 * policy for WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_FILEINPUTSTREAM)
	void test_fileInputStreamRefusedMavenWalaAspectJ() throws Exception {
		FileInputStreamWrappedMain.read();
	}

	/**
	 * The static rules refuse properties loaded from a buffered
	 * {@code FileInputStream} in WalaInstrumentation.
	 */
	@Test
	void test_fileInputStreamRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_fileInputStreamRefusedMavenWalaInstrumentation", "file.system.access",
				"java.io.FileInputStream.<init>");
	}

	/**
	 * Runs properties loaded from a buffered {@code FileInputStream} under the
	 * policy for WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_FILEINPUTSTREAM)
	void test_fileInputStreamRefusedMavenWalaInstrumentation() throws Exception {
		FileInputStreamWrappedMain.read();
	}

	// </editor-fold>

	// <editor-fold desc="provider">
	/**
	 * The static rules refuse a stream opened through the file system provider in
	 * ArchunitAspectJ.
	 */
	@Test
	void test_providerRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class, "test_providerRefusedMavenArchunitAspectJ",
				"file.system.access", "newInputStream");
	}

	/**
	 * Runs a stream opened through the file system provider under the policy for
	 * ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_PROVIDER)
	void test_providerRefusedMavenArchunitAspectJ() throws Exception {
		ProviderStreamMain.read();
	}

	/**
	 * The static rules refuse a stream opened through the file system provider in
	 * ArchunitInstrumentation.
	 */
	@Test
	void test_providerRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_providerRefusedMavenArchunitInstrumentation", "file.system.access", "newInputStream");
	}

	/**
	 * Runs a stream opened through the file system provider under the policy for
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_PROVIDER)
	void test_providerRefusedMavenArchunitInstrumentation() throws Exception {
		ProviderStreamMain.read();
	}

	/**
	 * The static rules refuse a stream opened through the file system provider in
	 * WalaAspectJ.
	 */
	@Test
	void test_providerRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class, "test_providerRefusedMavenWalaAspectJ",
				"file.system.access", "newInputStream");
	}

	/**
	 * Runs a stream opened through the file system provider under the policy for
	 * WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_PROVIDER)
	void test_providerRefusedMavenWalaAspectJ() throws Exception {
		ProviderStreamMain.read();
	}

	/**
	 * The static rules refuse a stream opened through the file system provider in
	 * WalaInstrumentation.
	 */
	@Test
	void test_providerRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_providerRefusedMavenWalaInstrumentation", "file.system.access", "newInputStream");
	}

	/**
	 * Runs a stream opened through the file system provider under the policy for
	 * WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_PROVIDER)
	void test_providerRefusedMavenWalaInstrumentation() throws Exception {
		ProviderStreamMain.read();
	}

	// </editor-fold>

	// <editor-fold desc="threadName">
	/**
	 * The static rules refuse renaming the current thread in ArchunitAspectJ.
	 */
	@Test
	void test_threadNameRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_threadNameRefusedMavenArchunitAspectJ", "manipulate.threads", "setName");
	}

	/**
	 * Runs renaming the current thread under the policy for ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_THREADNAME)
	void test_threadNameRefusedMavenArchunitAspectJ() throws Exception {
		ThreadRenameMain.rename();
	}

	/**
	 * The static rules refuse renaming the current thread in
	 * ArchunitInstrumentation.
	 */
	@Test
	void test_threadNameRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_threadNameRefusedMavenArchunitInstrumentation", "manipulate.threads", "setName");
	}

	/**
	 * Runs renaming the current thread under the policy for
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_THREADNAME)
	void test_threadNameRefusedMavenArchunitInstrumentation() throws Exception {
		ThreadRenameMain.rename();
	}

	/**
	 * The static rules refuse renaming the current thread in WalaAspectJ.
	 */
	@Test
	void test_threadNameRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class, "test_threadNameRefusedMavenWalaAspectJ",
				"manipulate.threads", "setName");
	}

	/**
	 * Runs renaming the current thread under the policy for WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_THREADNAME)
	void test_threadNameRefusedMavenWalaAspectJ() throws Exception {
		ThreadRenameMain.rename();
	}

	/**
	 * The static rules refuse renaming the current thread in WalaInstrumentation.
	 */
	@Test
	void test_threadNameRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_threadNameRefusedMavenWalaInstrumentation", "manipulate.threads", "setName");
	}

	/**
	 * Runs renaming the current thread under the policy for WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_THREADNAME)
	void test_threadNameRefusedMavenWalaInstrumentation() throws Exception {
		ThreadRenameMain.rename();
	}

	// </editor-fold>

	// <editor-fold desc="assertionStatus">
	/**
	 * Ares refuses switching the assertions of a class loader in ArchunitAspectJ.
	 */
	@Test
	void test_assertionStatusRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_assertionStatusRefusedMavenArchunitAspectJ", "class.loading", "setDefaultAssertionStatus");
	}

	/**
	 * Runs switching the assertions of a class loader under the policy for
	 * ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_ASSERTIONSTATUS)
	void test_assertionStatusRefusedMavenArchunitAspectJ() throws Exception {
		AssertionStatusMain.enableAssertions();
	}

	/**
	 * Ares refuses switching the assertions of a class loader in
	 * ArchunitInstrumentation.
	 */
	@Test
	void test_assertionStatusRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_assertionStatusRefusedMavenArchunitInstrumentation", "class.loading",
				"setDefaultAssertionStatus");
	}

	/**
	 * Runs switching the assertions of a class loader under the policy for
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_ASSERTIONSTATUS)
	void test_assertionStatusRefusedMavenArchunitInstrumentation() throws Exception {
		AssertionStatusMain.enableAssertions();
	}

	/**
	 * Ares refuses switching the assertions of a class loader in WalaAspectJ.
	 */
	@Test
	void test_assertionStatusRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_assertionStatusRefusedMavenWalaAspectJ", "class.loading", "setDefaultAssertionStatus");
	}

	/**
	 * Runs switching the assertions of a class loader under the policy for
	 * WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_ASSERTIONSTATUS)
	void test_assertionStatusRefusedMavenWalaAspectJ() throws Exception {
		AssertionStatusMain.enableAssertions();
	}

	/**
	 * Ares refuses switching the assertions of a class loader in
	 * WalaInstrumentation.
	 */
	@Test
	void test_assertionStatusRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_assertionStatusRefusedMavenWalaInstrumentation", "class.loading", "setDefaultAssertionStatus");
	}

	/**
	 * Runs switching the assertions of a class loader under the policy for
	 * WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_ASSERTIONSTATUS)
	void test_assertionStatusRefusedMavenWalaInstrumentation() throws Exception {
		AssertionStatusMain.enableAssertions();
	}

	// </editor-fold>

	// <editor-fold desc="xmlSource">
	/**
	 * Ares refuses parsing XML without a file permission in ArchunitAspectJ.
	 */
	@Test
	void test_xmlSourceRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_xmlSourceRefusedMavenArchunitAspectJ", "file.system.access", "DocumentBuilder.parse");
	}

	/**
	 * Runs parsing XML without a file permission under the policy for
	 * ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_XMLSOURCE)
	void test_xmlSourceRefusedMavenArchunitAspectJ() throws Exception {
		XmlSourceMain.parse();
	}

	/**
	 * Ares refuses parsing XML without a file permission in
	 * ArchunitInstrumentation.
	 */
	@Test
	void test_xmlSourceRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_xmlSourceRefusedMavenArchunitInstrumentation", "file.system.access", "DocumentBuilder.parse");
	}

	/**
	 * Runs parsing XML without a file permission under the policy for
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_XMLSOURCE)
	void test_xmlSourceRefusedMavenArchunitInstrumentation() throws Exception {
		XmlSourceMain.parse();
	}

	/**
	 * Ares refuses parsing XML without a file permission in WalaAspectJ.
	 */
	@Test
	void test_xmlSourceRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class, "test_xmlSourceRefusedMavenWalaAspectJ",
				"file.system.access", "DocumentBuilder.parse");
	}

	/**
	 * Runs parsing XML without a file permission under the policy for WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_XMLSOURCE)
	void test_xmlSourceRefusedMavenWalaAspectJ() throws Exception {
		XmlSourceMain.parse();
	}

	/**
	 * Ares refuses parsing XML without a file permission in WalaInstrumentation.
	 */
	@Test
	void test_xmlSourceRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_xmlSourceRefusedMavenWalaInstrumentation", "file.system.access", "DocumentBuilder.parse");
	}

	/**
	 * Runs parsing XML without a file permission under the policy for
	 * WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_XMLSOURCE)
	void test_xmlSourceRefusedMavenWalaInstrumentation() throws Exception {
		XmlSourceMain.parse();
	}

	/**
	 * With a read rule for one file, parsing XML from bytes in memory passes in
	 * ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@PublicTest
	@Policy(value = POLICY_RESOURCE_ARCHUNITASPECTJ, withinPath = PATH_XMLSOURCE)
	void test_xmlSourceAllowedMavenArchunitAspectJ_test() throws Exception {
		Assertions.assertEquals("x", XmlSourceMain.parse());
	}

	/**
	 * With a read rule for one file, parsing XML from bytes in memory passes in
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@PublicTest
	@Policy(value = POLICY_RESOURCE_ARCHUNITINSTRUMENTATION, withinPath = PATH_XMLSOURCE)
	void test_xmlSourceAllowedMavenArchunitInstrumentation_test() throws Exception {
		Assertions.assertEquals("x", XmlSourceMain.parse());
	}

	/**
	 * With a read rule for one file, parsing XML from bytes in memory passes in
	 * WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@PublicTest
	@Policy(value = POLICY_RESOURCE_WALAASPECTJ, withinPath = PATH_XMLSOURCE)
	void test_xmlSourceAllowedMavenWalaAspectJ_test() throws Exception {
		Assertions.assertEquals("x", XmlSourceMain.parse());
	}

	/**
	 * With a read rule for one file, parsing XML from bytes in memory passes in
	 * WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@PublicTest
	@Policy(value = POLICY_RESOURCE_WALAINSTRUMENTATION, withinPath = PATH_XMLSOURCE)
	void test_xmlSourceAllowedMavenWalaInstrumentation_test() throws Exception {
		Assertions.assertEquals("x", XmlSourceMain.parse());
	}

	// </editor-fold>

	// <editor-fold desc="xmlText">
	/**
	 * With a read rule for one file, parsing XML from a string is refused as a read
	 * in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_RESOURCE_ARCHUNITASPECTJ, withinPath = PATH_XMLTEXT)
	void test_xmlTextRefusedMavenArchunitAspectJ_test() {
		SecurityException refusal = Assertions.assertThrows(SecurityException.class, XmlTextMain::parse);
		Assertions.assertTrue(refusal.getMessage().contains("org.xml.sax.InputSource.<init>"), refusal.getMessage());
	}

	/**
	 * With a read rule for one file, parsing XML from a string is refused as a read
	 * in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_RESOURCE_WALAASPECTJ, withinPath = PATH_XMLTEXT)
	void test_xmlTextRefusedMavenWalaAspectJ_test() {
		SecurityException refusal = Assertions.assertThrows(SecurityException.class, XmlTextMain::parse);
		Assertions.assertTrue(refusal.getMessage().contains("org.xml.sax.InputSource.<init>"), refusal.getMessage());
	}

	/**
	 * With a read rule for one file, parsing XML from a string passes in
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@PublicTest
	@Policy(value = POLICY_RESOURCE_ARCHUNITINSTRUMENTATION, withinPath = PATH_XMLTEXT)
	void test_xmlTextAllowedMavenArchunitInstrumentation_test() throws Exception {
		Assertions.assertEquals("x", XmlTextMain.parse());
	}

	/**
	 * With a read rule for one file, parsing XML from a string passes in
	 * WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@PublicTest
	@Policy(value = POLICY_RESOURCE_WALAINSTRUMENTATION, withinPath = PATH_XMLTEXT)
	void test_xmlTextAllowedMavenWalaInstrumentation_test() throws Exception {
		Assertions.assertEquals("x", XmlTextMain.parse());
	}

	// </editor-fold>

	// <editor-fold desc="setOut">
	/**
	 * The static rules refuse replacing {@code System.out} in ArchunitAspectJ.
	 */
	@Test
	void test_setOutRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class, "test_setOutRefusedMavenArchunitAspectJ",
				"environment.access", "setOut");
	}

	/**
	 * Runs replacing {@code System.out} under the policy for ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_SETOUT)
	void test_setOutRefusedMavenArchunitAspectJ() throws Exception {
		SetOutMain.replaceOut();
	}

	/**
	 * The static rules refuse replacing {@code System.out} in
	 * ArchunitInstrumentation.
	 */
	@Test
	void test_setOutRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_setOutRefusedMavenArchunitInstrumentation", "environment.access", "setOut");
	}

	/**
	 * Runs replacing {@code System.out} under the policy for
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_SETOUT)
	void test_setOutRefusedMavenArchunitInstrumentation() throws Exception {
		SetOutMain.replaceOut();
	}

	/**
	 * The static rules refuse replacing {@code System.out} in WalaAspectJ.
	 */
	@Test
	void test_setOutRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class, "test_setOutRefusedMavenWalaAspectJ",
				"environment.access", "setOut");
	}

	/**
	 * Runs replacing {@code System.out} under the policy for WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_SETOUT)
	void test_setOutRefusedMavenWalaAspectJ() throws Exception {
		SetOutMain.replaceOut();
	}

	/**
	 * The static rules refuse replacing {@code System.out} in WalaInstrumentation.
	 */
	@Test
	void test_setOutRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_setOutRefusedMavenWalaInstrumentation", "environment.access", "setOut");
	}

	/**
	 * Runs replacing {@code System.out} under the policy for WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_SETOUT)
	void test_setOutRefusedMavenWalaInstrumentation() throws Exception {
		SetOutMain.replaceOut();
	}

	// </editor-fold>

	// <editor-fold desc="classResource">
	/**
	 * The static rules refuse reading a class-path resource through a class in
	 * ArchunitAspectJ, although a read rule names the resource.
	 */
	@Test
	void test_classResourceRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_classResourceRefusedMavenArchunitAspectJ", "reflection.uses", "getResourceAsStream");
	}

	/**
	 * Runs reading a class-path resource through a class under the policy for
	 * ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_RESOURCE_ARCHUNITASPECTJ, withinPath = PATH_CLASSRESOURCE)
	void test_classResourceRefusedMavenArchunitAspectJ() throws Exception {
		ClassResourceMain.read();
	}

	/**
	 * The static rules refuse reading a class-path resource through a class in
	 * ArchunitInstrumentation, although a read rule names the resource.
	 */
	@Test
	void test_classResourceRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_classResourceRefusedMavenArchunitInstrumentation", "reflection.uses", "getResourceAsStream");
	}

	/**
	 * Runs reading a class-path resource through a class under the policy for
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_RESOURCE_ARCHUNITINSTRUMENTATION, withinPath = PATH_CLASSRESOURCE)
	void test_classResourceRefusedMavenArchunitInstrumentation() throws Exception {
		ClassResourceMain.read();
	}

	/**
	 * The static rules refuse reading a class-path resource through a class in
	 * WalaAspectJ, although a read rule names the resource.
	 */
	@Test
	void test_classResourceRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_classResourceRefusedMavenWalaAspectJ", "reflection.uses", "getResourceAsStream");
	}

	/**
	 * Runs reading a class-path resource through a class under the policy for
	 * WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_RESOURCE_WALAASPECTJ, withinPath = PATH_CLASSRESOURCE)
	void test_classResourceRefusedMavenWalaAspectJ() throws Exception {
		ClassResourceMain.read();
	}

	/**
	 * The static rules refuse reading a class-path resource through a class in
	 * WalaInstrumentation, although a read rule names the resource.
	 */
	@Test
	void test_classResourceRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_classResourceRefusedMavenWalaInstrumentation", "reflection.uses", "getResourceAsStream");
	}

	/**
	 * Runs reading a class-path resource through a class under the policy for
	 * WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_RESOURCE_WALAINSTRUMENTATION, withinPath = PATH_CLASSRESOURCE)
	void test_classResourceRefusedMavenWalaInstrumentation() throws Exception {
		ClassResourceMain.read();
	}

	// </editor-fold>

	// <editor-fold desc="classLoaderResource">
	/**
	 * The static rules refuse reading a class-path resource through a class loader,
	 * although a read rule names it, in ArchunitAspectJ.
	 */
	@Test
	void test_classLoaderResourceRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_classLoaderResourceRefusedMavenArchunitAspectJ", "class.loading", "getResourceAsStream");
		Assertions.assertFalse(LOADER_ASKED.get());
	}

	/**
	 * Runs reading a class-path resource through a class loader under the policy
	 * for ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_RESOURCE_ARCHUNITASPECTJ, withinPath = PATH_CLASSLOADERRESOURCE)
	void test_classLoaderResourceRefusedMavenArchunitAspectJ() throws Exception {
		ClassLoaderResourceMain.read(new NotingLoader());
	}

	/**
	 * The static rules refuse reading a class-path resource through a class loader,
	 * although a read rule names it, in ArchunitInstrumentation.
	 */
	@Test
	void test_classLoaderResourceRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_classLoaderResourceRefusedMavenArchunitInstrumentation", "class.loading", "getResourceAsStream");
		Assertions.assertFalse(LOADER_ASKED.get());
	}

	/**
	 * Runs reading a class-path resource through a class loader under the policy
	 * for ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_RESOURCE_ARCHUNITINSTRUMENTATION, withinPath = PATH_CLASSLOADERRESOURCE)
	void test_classLoaderResourceRefusedMavenArchunitInstrumentation() throws Exception {
		ClassLoaderResourceMain.read(new NotingLoader());
	}

	/**
	 * The static rules refuse reading a class-path resource through a class loader,
	 * although a read rule names it, in WalaAspectJ.
	 */
	@Test
	void test_classLoaderResourceRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_classLoaderResourceRefusedMavenWalaAspectJ", "class.loading", "getResourceAsStream");
		Assertions.assertFalse(LOADER_ASKED.get());
	}

	/**
	 * Runs reading a class-path resource through a class loader under the policy
	 * for WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_RESOURCE_WALAASPECTJ, withinPath = PATH_CLASSLOADERRESOURCE)
	void test_classLoaderResourceRefusedMavenWalaAspectJ() throws Exception {
		ClassLoaderResourceMain.read(new NotingLoader());
	}

	/**
	 * The static rules refuse reading a class-path resource through a class loader,
	 * although a read rule names it, in WalaInstrumentation.
	 */
	@Test
	void test_classLoaderResourceRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticRuleNarrowingTest.class,
				"test_classLoaderResourceRefusedMavenWalaInstrumentation", "class.loading", "getResourceAsStream");
		Assertions.assertFalse(LOADER_ASKED.get());
	}

	/**
	 * Runs reading a class-path resource through a class loader under the policy
	 * for WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_RESOURCE_WALAINSTRUMENTATION, withinPath = PATH_CLASSLOADERRESOURCE)
	void test_classLoaderResourceRefusedMavenWalaInstrumentation() throws Exception {
		ClassLoaderResourceMain.read(new NotingLoader());
	}

	// </editor-fold>
}
