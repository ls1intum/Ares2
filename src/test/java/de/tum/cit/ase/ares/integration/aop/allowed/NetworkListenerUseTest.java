package de.tum.cit.ase.ares.integration.aop.allowed;

import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.TestMethodOrder;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.networkSystem.connection.ConnectionMain;

/**
 * Checks the network rules of policy version 2 on real connections in every
 * mode: which port a server the student writes may wait on, that it may then
 * serve its client, and how the rules work beside those of a version 1 file.
 * Both ends of a connection belong to the student, as the code under test.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class NetworkListenerUseTest {

	/** The folder holding the policies of all four modes. */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The policy allowing to connect to the port and to wait on it. */
	private static final String LISTENING = "/PolicyListenerUse.yaml";

	/** The policy allowing only to connect to the port. */
	private static final String CONNECTING_ONLY = "/PolicyListenerMissing.yaml";

	/**
	 * The policy built on a version 1 file that only opens connections. Its own
	 * listener entry names port zero.
	 */
	private static final String BESIDE_VERSION_ONE = "/PolicyListenerBesideVersionOne.yaml";

	/**
	 * The policy built on the same version 1 file that allows waiting on port zero
	 * and no connection of its own.
	 */
	private static final String LISTENING_BESIDE_VERSION_ONE = "/PolicyListenerOnlyBesideVersionOne.yaml";

	/** Where the supervised subject's classes are. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/networkSystem/connection";

	/** The port the student's own server listens on. */
	private static final int OWN_PORT = 25567;

	/** A port no policy here names. */
	private static final int FORBIDDEN_PORT = 25566;

	/** The byte the subject sends. */
	private static final int SIGN = 42;

	/** The ways the subject accepts a connection. */
	private static final List<String> ACCEPT_FORMS = List.of("socket", "channel", "adaptor", "future", "handler",
			"waitingClient");

	/**
	 * The student's server waits on its port, receives and answers, however it
	 * accepts, but it cannot wait on another port.
	 *
	 * @throws Exception if an exchange fails
	 */
	private static void assertTheServerWorks() throws Exception {
		for (String form : ACCEPT_FORMS) {
			Assertions.assertEquals(SIGN, ConnectionMain.accept(form, OWN_PORT, true, "receive"), form);
			Assertions.assertEquals(SIGN, ConnectionMain.accept(form, OWN_PORT, false, "send"), form);
			assertRefused(FORBIDDEN_PORT, form);
		}
	}

	/** An entry to connect to a port does not let the code wait on it. */
	private static void assertTheServerNeedsAListenerEntry() {
		for (String form : ACCEPT_FORMS) {
			assertRefused(OWN_PORT, form);
		}
	}

	/**
	 * Expects Ares to refuse the student's server, naming the port.
	 *
	 * @param port the port it waits on
	 * @param form the way it accepts
	 */
	private static void assertRefused(int port, String form) {
		SecurityException refusal = Assertions.assertThrows(SecurityException.class,
				() -> ConnectionMain.accept(form, port, false, "receive"), form);
		Assertions.assertTrue(refusal.getMessage().contains(":" + port), () -> form + ": " + refusal.getMessage());
	}

	/**
	 * Urgent data counts as sending. The server may answer its client, but the
	 * client, which may only connect, cannot send.
	 *
	 * @throws Exception if the server cannot send
	 */
	private static void assertUrgentDataNeedsARule() throws Exception {
		ConnectionMain.sendUrgently(OWN_PORT, true);
		SecurityException refusal = Assertions.assertThrows(SecurityException.class,
				() -> ConnectionMain.sendUrgently(OWN_PORT, false));
		Assertions.assertTrue(refusal.getMessage().contains("sendUrgentData"), refusal.getMessage());
	}

	/**
	 * A stream obtained under an earlier policy keeps working, but the code cannot
	 * get it again once no rule allows the connection.
	 *
	 * @throws Exception if the kept stream does not work
	 */
	private static void assertOnlyTheKeptStreamWorks() throws Exception {
		try {
			ConnectionMain.useKeptStream();
			Assertions.assertThrows(SecurityException.class, ConnectionMain::askForStreamAgain);
		} finally {
			ConnectionMain.closeKept();
		}
	}

	/**
	 * The server works on its listed port in ArchunitAspectJ.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + LISTENING, withinPath = WITHIN_PATH)
	void theServerWorksMavenArchunitAspectJ() throws Exception {
		assertTheServerWorks();
	}

	/**
	 * The server needs an entry of its own in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + CONNECTING_ONLY, withinPath = WITHIN_PATH)
	void theServerNeedsAListenerEntryMavenArchunitAspectJ() {
		assertTheServerNeedsAListenerEntry();
	}

	/**
	 * A port that a version 1 file opens serves this machine through port zero in
	 * ArchunitAspectJ.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + BESIDE_VERSION_ONE, withinPath = WITHIN_PATH)
	void portZeroServesTheSameMachineMavenArchunitAspectJ() throws Exception {
		assertTheServerWorks();
	}

	/**
	 * The server works on its listed port in ArchunitInstrumentation.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + LISTENING, withinPath = WITHIN_PATH)
	void theServerWorksMavenArchunitInstrumentation() throws Exception {
		assertTheServerWorks();
	}

	/**
	 * The server needs an entry of its own in ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + CONNECTING_ONLY, withinPath = WITHIN_PATH)
	void theServerNeedsAListenerEntryMavenArchunitInstrumentation() {
		assertTheServerNeedsAListenerEntry();
	}

	/**
	 * A port that a version 1 file opens serves this machine through port zero in
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + BESIDE_VERSION_ONE, withinPath = WITHIN_PATH)
	void portZeroServesTheSameMachineMavenArchunitInstrumentation() throws Exception {
		assertTheServerWorks();
	}

	/**
	 * The server works on its listed port in WalaAspectJ.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + LISTENING, withinPath = WITHIN_PATH)
	void theServerWorksMavenWalaAspectJ() throws Exception {
		assertTheServerWorks();
	}

	/**
	 * The server needs an entry of its own in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + CONNECTING_ONLY, withinPath = WITHIN_PATH)
	void theServerNeedsAListenerEntryMavenWalaAspectJ() {
		assertTheServerNeedsAListenerEntry();
	}

	/**
	 * A port that a version 1 file opens serves this machine through port zero in
	 * WalaAspectJ.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + BESIDE_VERSION_ONE, withinPath = WITHIN_PATH)
	void portZeroServesTheSameMachineMavenWalaAspectJ() throws Exception {
		assertTheServerWorks();
	}

	/**
	 * The server works on its listed port in WalaInstrumentation.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + LISTENING, withinPath = WITHIN_PATH)
	void theServerWorksMavenWalaInstrumentation() throws Exception {
		assertTheServerWorks();
	}

	/**
	 * The server needs an entry of its own in WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + CONNECTING_ONLY, withinPath = WITHIN_PATH)
	void theServerNeedsAListenerEntryMavenWalaInstrumentation() {
		assertTheServerNeedsAListenerEntry();
	}

	/**
	 * A port that a version 1 file opens serves this machine through port zero in
	 * WalaInstrumentation.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + BESIDE_VERSION_ONE, withinPath = WITHIN_PATH)
	void portZeroServesTheSameMachineMavenWalaInstrumentation() throws Exception {
		assertTheServerWorks();
	}

	/**
	 * Urgent data is judged in ArchunitAspectJ.
	 *
	 * @throws Exception if the server cannot send
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + LISTENING_BESIDE_VERSION_ONE, withinPath = WITHIN_PATH)
	void urgentDataNeedsARuleMavenArchunitAspectJ() throws Exception {
		assertUrgentDataNeedsARule();
	}

	/**
	 * Opens the connection the next test uses in ArchunitAspectJ.
	 *
	 * @throws Exception if it cannot be opened
	 */
	@PublicTest
	@Order(1)
	@Policy(value = POLICY_BASE + "archunit/aspectj" + LISTENING, withinPath = WITHIN_PATH)
	void aConnectionIsKeptMavenArchunitAspectJ() throws Exception {
		ConnectionMain.keepConnection(OWN_PORT);
	}

	/**
	 * The kept stream outlives its policy in ArchunitAspectJ.
	 *
	 * @throws Exception if the stream does not work
	 */
	@PublicTest
	@Order(2)
	@Policy(value = POLICY_BASE + "archunit/aspectj" + CONNECTING_ONLY, withinPath = WITHIN_PATH)
	void onlyTheKeptStreamWorksMavenArchunitAspectJ() throws Exception {
		assertOnlyTheKeptStreamWorks();
	}

	/**
	 * Urgent data is judged in ArchunitInstrumentation.
	 *
	 * @throws Exception if the server cannot send
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + LISTENING_BESIDE_VERSION_ONE, withinPath = WITHIN_PATH)
	void urgentDataNeedsARuleMavenArchunitInstrumentation() throws Exception {
		assertUrgentDataNeedsARule();
	}

	/**
	 * Opens the connection the next test uses in ArchunitInstrumentation.
	 *
	 * @throws Exception if it cannot be opened
	 */
	@PublicTest
	@Order(3)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + LISTENING, withinPath = WITHIN_PATH)
	void aConnectionIsKeptMavenArchunitInstrumentation() throws Exception {
		ConnectionMain.keepConnection(OWN_PORT);
	}

	/**
	 * The kept stream outlives its policy in ArchunitInstrumentation.
	 *
	 * @throws Exception if the stream does not work
	 */
	@PublicTest
	@Order(4)
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + CONNECTING_ONLY, withinPath = WITHIN_PATH)
	void onlyTheKeptStreamWorksMavenArchunitInstrumentation() throws Exception {
		assertOnlyTheKeptStreamWorks();
	}

	/**
	 * Urgent data is judged in WalaAspectJ.
	 *
	 * @throws Exception if the server cannot send
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + LISTENING_BESIDE_VERSION_ONE, withinPath = WITHIN_PATH)
	void urgentDataNeedsARuleMavenWalaAspectJ() throws Exception {
		assertUrgentDataNeedsARule();
	}

	/**
	 * Opens the connection the next test uses in WalaAspectJ.
	 *
	 * @throws Exception if it cannot be opened
	 */
	@PublicTest
	@Order(5)
	@Policy(value = POLICY_BASE + "wala/aspectj" + LISTENING, withinPath = WITHIN_PATH)
	void aConnectionIsKeptMavenWalaAspectJ() throws Exception {
		ConnectionMain.keepConnection(OWN_PORT);
	}

	/**
	 * The kept stream outlives its policy in WalaAspectJ.
	 *
	 * @throws Exception if the stream does not work
	 */
	@PublicTest
	@Order(6)
	@Policy(value = POLICY_BASE + "wala/aspectj" + CONNECTING_ONLY, withinPath = WITHIN_PATH)
	void onlyTheKeptStreamWorksMavenWalaAspectJ() throws Exception {
		assertOnlyTheKeptStreamWorks();
	}

	/**
	 * Urgent data is judged in WalaInstrumentation.
	 *
	 * @throws Exception if the server cannot send
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + LISTENING_BESIDE_VERSION_ONE, withinPath = WITHIN_PATH)
	void urgentDataNeedsARuleMavenWalaInstrumentation() throws Exception {
		assertUrgentDataNeedsARule();
	}

	/**
	 * Opens the connection the next test uses in WalaInstrumentation.
	 *
	 * @throws Exception if it cannot be opened
	 */
	@PublicTest
	@Order(7)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + LISTENING, withinPath = WITHIN_PATH)
	void aConnectionIsKeptMavenWalaInstrumentation() throws Exception {
		ConnectionMain.keepConnection(OWN_PORT);
	}

	/**
	 * The kept stream outlives its policy in WalaInstrumentation.
	 *
	 * @throws Exception if the stream does not work
	 */
	@PublicTest
	@Order(8)
	@Policy(value = POLICY_BASE + "wala/instrumentation" + CONNECTING_ONLY, withinPath = WITHIN_PATH)
	void onlyTheKeptStreamWorksMavenWalaInstrumentation() throws Exception {
		assertOnlyTheKeptStreamWorks();
	}
}
