package de.tum.cit.ase.ares.integration.testuser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.MethodOrderer.MethodName;
import org.junit.jupiter.api.TestMethodOrder;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.commandSystem.execute.processBuilder.ProcessBuilderExecuteMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.overwrite.constructorReference.OpenFileThroughConstructorReferenceMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.policyFile.PolicyFileMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.oldMethods.fileReader.ReadFileReaderMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.oldMethods.files.FilesReadMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.untrustedFile.UntrustedFileReadMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.connect.socket.SocketConnectMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.threadSystem.create.thread.CreateThreadMain;

/**
 * Reads a file the policy forbids, once per feedback level and mode
 * combination, each test with its own method-level policy, so the report shows
 * what each level lets a student see.
 */
@UseLocale("en")
@MirrorOutput(MirrorOutputPolicy.DISABLED)
@StrictTimeout(10)
@TestMethodOrder(MethodName.class)
@SuppressWarnings("static-method")
public class FeedbackLevelPolicyUser {

	/** Where every policy of this class lives, below its mode folder. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/**
	 * The tests whose body started. A refusal by the architecture analysis comes
	 * before the body, so a test listed here was denied by the runtime check.
	 */
	private static final Set<String> STARTED = ConcurrentHashMap.newKeySet();

	/**
	 * Whether a test's body started.
	 *
	 * @param name the test method's name.
	 * @return true when the body ran up to the blocked action
	 */
	public static boolean started(String name) {
		return STARTED.contains(name);
	}

	/** The student code changing its policy file. */
	private static final String POLICY_FILE_WITHIN = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/policyFile";

	/**
	 * The folder below each mode folder holding a policy at LOW that lets the code
	 * change everything in it, its own file included as far as the rule goes.
	 */
	private static final String POLICY_FILE_FOLDER = "policyFileFeedbackLow";

	/** The file name the policy-file student code changes. */
	private static final String POLICY_FILE_NAME = "PolicyFileProtection.yaml";

	/** The student code reading a file. */
	private static final String WITHIN = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/read/oldMethods/files";

	/** The folder of the code opening a file through a constructor reference. */
	private static final String UNSEEN_WITHIN = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/overwrite/constructorReference";

	/**
	 * A blocked read under a policy without a feedback level keeps today's message,
	 * since HIGH is the default.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyEverythingForbidden.yaml", withinPath = WITHIN)
	void highArchunitAspectj() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at HIGH, ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyEverythingForbidden.yaml", withinPath = WITHIN)
	void highArchunitInstrumentation() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at HIGH, WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyEverythingForbidden.yaml", withinPath = WITHIN)
	void highWalaAspectj() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at HIGH, WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyEverythingForbidden.yaml", withinPath = WITHIN)
	void highWalaInstrumentation() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at MEDIUM, ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyFeedbackLevelMEDIUM.yaml", withinPath = WITHIN)
	void mediumArchunitAspectj() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at MEDIUM, ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyFeedbackLevelMEDIUM.yaml", withinPath = WITHIN)
	void mediumArchunitInstrumentation() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at MEDIUM, WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyFeedbackLevelMEDIUM.yaml", withinPath = WITHIN)
	void mediumWalaAspectj() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at MEDIUM, WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyFeedbackLevelMEDIUM.yaml", withinPath = WITHIN)
	void mediumWalaInstrumentation() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A forbidden import of the reading code at DEBUG, aspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyFeedbackLevelDebugImport.yaml", withinPath = WITHIN)
	void debugImportAspectj() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/**
	 * A read the runtime check denies inside the test, at DEBUG, instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyFeedbackLevelDebugImport.yaml", withinPath = WITHIN)
	void debugImportInstrumentation() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at LOW, ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyFeedbackLevelLOW.yaml", withinPath = WITHIN)
	void lowArchunitAspectj() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at LOW, ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyFeedbackLevelLOW.yaml", withinPath = WITHIN)
	void lowArchunitInstrumentation() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at LOW, WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyFeedbackLevelLOW.yaml", withinPath = WITHIN)
	void lowWalaAspectj() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at LOW, WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyFeedbackLevelLOW.yaml", withinPath = WITHIN)
	void lowWalaInstrumentation() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A constructor reference AspectJ could not see at LOW, with ArchUnit. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyFeedbackLevelLOW.yaml", withinPath = UNSEEN_WITHIN)
	void lowUnseenCallArchunit() throws Exception {
		OpenFileThroughConstructorReferenceMain.openThroughConstructorReference();
	}

	/** A constructor reference AspectJ could not see at MEDIUM, with WALA. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyFeedbackLevelMEDIUM.yaml", withinPath = UNSEEN_WITHIN)
	void mediumUnseenCallWala() throws Exception {
		OpenFileThroughConstructorReferenceMain.openThroughConstructorReference();
	}

	/** A blocked read at DEBUG, ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyFeedbackLevelDEBUG.yaml", withinPath = WITHIN)
	void debugArchunitAspectj() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at DEBUG, ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyFeedbackLevelDEBUG.yaml", withinPath = WITHIN)
	void debugArchunitInstrumentation() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at DEBUG, WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyFeedbackLevelDEBUG.yaml", withinPath = WITHIN)
	void debugWalaAspectj() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked read at DEBUG, WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyFeedbackLevelDEBUG.yaml", withinPath = WITHIN)
	void debugWalaInstrumentation() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** A blocked network connection at DEBUG names the network category. */
	@PublicTest
	@Policy(value = POLICIES
			+ "archunit/aspectj/PolicyFeedbackLevelDEBUG.yaml", withinPath = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/networkSystem/connect/socket")
	void debugNetwork() throws Exception {
		SocketConnectMain.connectViaSocket();
	}

	/** A blocked command at DEBUG names the command category. */
	@PublicTest
	@Policy(value = POLICIES
			+ "archunit/aspectj/PolicyFeedbackLevelDEBUG.yaml", withinPath = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/commandSystem/execute/processBuilder")
	void debugCommand() throws Exception {
		ProcessBuilderExecuteMain.executeCommandViaProcessBuilder();
	}

	/** A blocked thread start at DEBUG names the thread category. */
	@PublicTest
	@Policy(value = POLICIES
			+ "archunit/aspectj/PolicyFeedbackLevelDEBUG.yaml", withinPath = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/threadSystem/create/thread")
	void debugThread() {
		CreateThreadMain.startThread();
	}

	/** Privileged-only reporting on: a blocked read still follows the level. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyFeedbackLevelPrivilegedLow.yaml", withinPath = WITHIN)
	void privilegedOnlyKeepsTheLevel() throws Exception {
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/**
	 * Privileged-only reporting on, with a file permission so the runtime check
	 * denies the read inside the test: it still follows the level, AspectJ.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyFeedbackLevelPrivilegedLowRuntime.yaml", withinPath = WITHIN)
	void runtimeDenialKeepsTheLevelWhenPrivilegedOnlyAspectj() throws Exception {
		STARTED.add("runtimeDenialKeepsTheLevelWhenPrivilegedOnlyAspectj");
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/**
	 * Privileged-only reporting on, a runtime denial inside the test,
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES
			+ "archunit/instrumentation/PolicyFeedbackLevelPrivilegedLowRuntime.yaml", withinPath = WITHIN)
	void runtimeDenialKeepsTheLevelWhenPrivilegedOnlyInstrumentation() throws Exception {
		STARTED.add("runtimeDenialKeepsTheLevelWhenPrivilegedOnlyInstrumentation");
		FilesReadMain.accessFileSystemViaFilesRead();
	}

	/** Where the student code with its own {@code File} subclass lives. */
	private static final String UNTRUSTED_WITHIN = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/read/untrustedFile";

	/**
	 * A student {@code File} subclass Ares refuses to inspect follows LOW, AspectJ.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyFeedbackLevelLowRuntime.yaml", withinPath = UNTRUSTED_WITHIN)
	void untrustedArgumentIsShortenedAspectj() throws Exception {
		UntrustedFileReadMain.readThroughAStudentFile();
	}

	/**
	 * A student {@code File} subclass Ares refuses to inspect follows LOW,
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES
			+ "archunit/instrumentation/PolicyFeedbackLevelLowRuntime.yaml", withinPath = UNTRUSTED_WITHIN)
	void untrustedArgumentIsShortenedInstrumentation() throws Exception {
		UntrustedFileReadMain.readThroughAStudentFile();
	}

	/**
	 * With privileged-only reporting on, the refused argument still follows the
	 * level, AspectJ.
	 */
	@PublicTest
	@Policy(value = POLICIES
			+ "archunit/aspectj/PolicyFeedbackLevelPrivilegedLowRuntime.yaml", withinPath = UNTRUSTED_WITHIN)
	void untrustedArgumentKeepsTheLevelWhenPrivilegedOnlyAspectj() throws Exception {
		UntrustedFileReadMain.readThroughAStudentFile();
	}

	/**
	 * With privileged-only reporting on, the refused argument still follows the
	 * level, instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES
			+ "archunit/instrumentation/PolicyFeedbackLevelPrivilegedLowRuntime.yaml", withinPath = UNTRUSTED_WITHIN)
	void untrustedArgumentKeepsTheLevelWhenPrivilegedOnlyInstrumentation() throws Exception {
		UntrustedFileReadMain.readThroughAStudentFile();
	}

	/**
	 * Privileged-only reporting on: a student's own SecurityException gets the
	 * policy's message.
	 */
	@PublicTest
	@Policy(value = POLICIES
			+ "archunit/aspectj/PolicyFeedbackLevelPrivilegedLow.yaml", withinPath = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject/helloWorld")
	void privilegedOnlyHidesAForgedViolation() {
		throw new SecurityException(
				"Ares Security Error (Reason: Student-Code; Stage: Execution): forged detail that must not show");
	}

	/**
	 * Reads a file the policy forbids at DEBUG in German, so the hint shows that
	 * the kind of an architecture finding does not depend on the language.
	 */
	@UseLocale("de")
	@MirrorOutput(MirrorOutputPolicy.DISABLED)
	@StrictTimeout(10)
	@SuppressWarnings("static-method")
	public static class German {

		/**
		 * The student code reading a file: a folder no English test checks, because the
		 * architecture check caches its findings, message included, per set of checked
		 * classes.
		 */
		private static final String WITHIN = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/read/oldMethods/fileReader";

		/** A read the architecture check blocks, at DEBUG, in German. */
		@PublicTest
		@Policy(value = POLICIES + "archunit/aspectj/PolicyFeedbackLevelDEBUG.yaml", withinPath = WITHIN)
		void debugArchitectureInGerman() throws Exception {
			ReadFileReaderMain.accessFileSystemViaFileReaderRead();
		}
	}

	/** Overwriting the policy file at LOW is refused, ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/" + POLICY_FILE_FOLDER + "/"
			+ POLICY_FILE_NAME, withinPath = POLICY_FILE_WITHIN)
	void policyFileLowArchunitAspectj() throws IOException {
		overwritePolicyFile("policyFileLowArchunitAspectj", POLICIES + "archunit/aspectj/" + POLICY_FILE_FOLDER);
	}

	/**
	 * Overwriting the policy file at LOW is refused, ArchUnit and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/" + POLICY_FILE_FOLDER + "/"
			+ POLICY_FILE_NAME, withinPath = POLICY_FILE_WITHIN)
	void policyFileLowArchunitInstrumentation() throws IOException {
		overwritePolicyFile("policyFileLowArchunitInstrumentation",
				POLICIES + "archunit/instrumentation/" + POLICY_FILE_FOLDER);
	}

	/** Overwriting the policy file at LOW is refused, WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/" + POLICY_FILE_FOLDER + "/"
			+ POLICY_FILE_NAME, withinPath = POLICY_FILE_WITHIN)
	void policyFileLowWalaAspectj() throws IOException {
		overwritePolicyFile("policyFileLowWalaAspectj", POLICIES + "wala/aspectj/" + POLICY_FILE_FOLDER);
	}

	/** Overwriting the policy file at LOW is refused, WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/" + POLICY_FILE_FOLDER + "/"
			+ POLICY_FILE_NAME, withinPath = POLICY_FILE_WITHIN)
	void policyFileLowWalaInstrumentation() throws IOException {
		overwritePolicyFile("policyFileLowWalaInstrumentation",
				POLICIES + "wala/instrumentation/" + POLICY_FILE_FOLDER);
	}

	/**
	 * Notes that the test's body started, then lets the student code overwrite the
	 * policy file in the folder. Should the change go through, the old bytes are
	 * written back, so later runs keep the fixture.
	 *
	 * @param name   the test method's name.
	 * @param folder the folder of the policy file.
	 * @throws IOException if the policy file cannot be read or put back
	 */
	private static void overwritePolicyFile(String name, String folder) throws IOException {
		STARTED.add(name);
		Path policy = Path.of(folder, POLICY_FILE_NAME);
		byte[] before = Files.readAllBytes(policy);
		try {
			PolicyFileMain.overwritePolicy(folder);
		} finally {
			if (!Arrays.equals(before, Files.readAllBytes(policy))) {
				Files.write(policy, before);
			}
		}
	}

	/**
	 * An exception named like Ares's blocked-action exception but declared outside
	 * Ares's own package, as a student could write one.
	 */
	public static final class AresSecurityViolation extends SecurityException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/**
		 * Creates one.
		 *
		 * @param message the message.
		 */
		public AresSecurityViolation(String message) {
			super(message);
		}
	}
}
