package de.tum.cit.ase.ares.integration.aop.allowed;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.networkSystem.connection.ConnectionMain;

/**
 * Checks what the entry for a port allows once a connection exists. A server
 * the student writes may answer its clients through the entry for its own port,
 * and reading and writing need {@code receiveData} and {@code sendData} on
 * every kind of connection. Tests that need a server the student does not write
 * talk to the external echo server and are skipped without it.
 */
class NetworkConnectionUseTest {

	/** The folder holding the policies of all four modes. */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The policy allowing opening, sending and receiving on both ports. */
	private static final String FULL_POLICY = "/PolicyConnectionUse.yaml";

	/** The policy allowing only opening a connection on both ports. */
	private static final String OPEN_ONLY_POLICY = "/PolicyConnectionOpenOnly.yaml";

	/** Where the supervised subject's classes are. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/networkSystem/connection";

	/** The port the student's own server listens on. */
	private static final int OWN_PORT = 25567;

	/** The port of the external echo server. */
	private static final int ECHO_PORT = 25565;

	/** A port no policy here names. */
	private static final int FORBIDDEN_PORT = 25566;

	/** The byte the subject sends. */
	private static final int SIGN = 42;

	/** The ways the subject accepts a connection. */
	private static final List<String> ACCEPT_FORMS = List.of("socket", "channel", "adaptor", "future", "handler",
			"waitingClient");

	/** The ways the subject opens a connection. */
	private static final List<String> CONNECT_FORMS = List.of("channel", "stream", "asynchronous", "ownEnd");

	/** The less common ways to receive over a connection. */
	private static final List<String> OTHER_WAYS = List.of("scanner", "responseCode", "headerField", "headerFields",
			"connectionContent", "urlContent");

	/** What the subject can make from a channel that is not connected. */
	private static final List<String> WRAPPERS = List.of("output", "input", "writer", "reader", "scanner",
			"asynchronousOutput", "asynchronousInput");

	/**
	 * Skips the test if the external echo server does not listen.
	 *
	 * @throws IOException if asking fails otherwise
	 */
	private static void needsEchoServer() throws IOException {
		try (Socket probe = new Socket(InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 }), ECHO_PORT)) {
			Assertions.assertTrue(probe.isConnected());
		} catch (ConnectException absent) {
			Assumptions.abort("no external echo server on port " + ECHO_PORT);
		}
	}

	/**
	 * Asserts that Ares refuses the call, naming the port.
	 *
	 * @param port the port the refusal must name
	 * @param call the call
	 * @param form the kind of connection, for the message
	 * @throws Exception if the call fails otherwise
	 */
	private static void assertRefused(int port, Callable<?> call, String form) throws Exception {
		try {
			call.call();
		} catch (SecurityException refusal) {
			Assertions.assertTrue(refusal.getMessage().contains("127.0.0.1:" + port),
					() -> form + ": " + refusal.getMessage());
			return;
		}
		Assertions.fail("expected a refusal: " + form);
	}

	/**
	 * The student's server receives from and answers its client, however it
	 * accepts.
	 *
	 * @throws Exception if an exchange fails
	 */
	private static void assertAcceptedConnectionsWork() throws Exception {
		for (String form : ACCEPT_FORMS) {
			Assertions.assertEquals(SIGN, ConnectionMain.accept(form, OWN_PORT, true, "receive"), form);
			Assertions.assertEquals(SIGN, ConnectionMain.accept(form, OWN_PORT, false, "send"), form);
		}
	}

	/**
	 * Without the two flags the student's server can neither receive nor answer. A
	 * connection the code only claims to have accepted is judged by its other end.
	 *
	 * @throws Exception if a call fails otherwise
	 */
	private static void assertAcceptedConnectionsNeedBothFlags() throws Exception {
		for (String form : ACCEPT_FORMS) {
			assertRefused(OWN_PORT, () -> ConnectionMain.accept(form, OWN_PORT, false, "receive"), form);
			assertRefused(OWN_PORT, () -> ConnectionMain.accept(form, OWN_PORT, false, "send"), form);
		}
		assertRefused(OWN_PORT, () -> ConnectionMain.passOffAsAccepted(OWN_PORT), "passed off");
	}

	/**
	 * Sending works on every kind of opened connection, and a port without an entry
	 * stays closed.
	 *
	 * @throws Exception if sending fails
	 */
	private static void assertOpenedConnectionsWork() throws Exception {
		for (String form : CONNECT_FORMS) {
			assertRefused(FORBIDDEN_PORT, () -> ConnectionMain.connect(form, FORBIDDEN_PORT, "send"), form);
		}
		needsEchoServer();
		for (String form : CONNECT_FORMS) {
			Assertions.assertEquals(SIGN, ConnectionMain.connect(form, ECHO_PORT, "send"), form);
		}
	}

	/**
	 * Without the two flags an opened connection can neither send nor receive.
	 *
	 * @throws Exception if a call fails otherwise
	 */
	private static void assertOpenedConnectionsNeedBothFlags() throws Exception {
		needsEchoServer();
		for (String way : OTHER_WAYS) {
			assertRefused(ECHO_PORT, () -> ConnectionMain.receiveInAnotherWay(way, ECHO_PORT), way);
		}
		for (String form : CONNECT_FORMS) {
			assertRefused(ECHO_PORT, () -> ConnectionMain.connect(form, ECHO_PORT, "send"), form);
			assertRefused(ECHO_PORT, () -> ConnectionMain.connect(form, ECHO_PORT, "receive"), form);
		}
	}

	/**
	 * With AspectJ, a stream, reader, writer or scanner cannot be made from a
	 * channel before it is connected, and the refusal says so.
	 */
	private static void assertUnconnectedChannelsCannotBeWrapped() {
		for (String way : WRAPPERS) {
			SecurityException refusal = Assertions.assertThrows(SecurityException.class,
					() -> ConnectionMain.wrapUnconnected(way), way);
			Assertions.assertTrue(refusal.getMessage().contains("Connect the channel first"),
					() -> way + ": " + refusal.getMessage());
		}
	}

	/**
	 * With instrumentation, a stream made before its channel is connected is
	 * checked once it is used.
	 *
	 * @throws Exception if a call fails otherwise
	 */
	private static void assertEarlyStreamsNeedBothFlags() throws Exception {
		needsEchoServer();
		assertRefused(ECHO_PORT, () -> ConnectionMain.connect("earlyStream", ECHO_PORT, "send"), "earlyStream");
		assertRefused(ECHO_PORT, () -> ConnectionMain.connect("earlyStream", ECHO_PORT, "receive"), "earlyStream");
	}

	/**
	 * The student's server talks to its client in ArchunitAspectJ.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + FULL_POLICY, withinPath = WITHIN_PATH)
	void acceptedConnectionsWorkMavenArchunitAspectJ() throws Exception {
		assertAcceptedConnectionsWork();
	}

	/**
	 * The student's server needs both flags to talk to its client in
	 * ArchunitAspectJ.
	 *
	 * @throws Exception if a call fails otherwise
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + OPEN_ONLY_POLICY, withinPath = WITHIN_PATH)
	void acceptedConnectionsNeedBothFlagsMavenArchunitAspectJ() throws Exception {
		assertAcceptedConnectionsNeedBothFlags();
	}

	/**
	 * An opened connection sends with the full entry in ArchunitAspectJ.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + FULL_POLICY, withinPath = WITHIN_PATH)
	void openedConnectionsWorkMavenArchunitAspectJ() throws Exception {
		assertOpenedConnectionsWork();
	}

	/**
	 * An opened connection needs both flags in ArchunitAspectJ.
	 *
	 * @throws Exception if a call fails otherwise
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + OPEN_ONLY_POLICY, withinPath = WITHIN_PATH)
	void openedConnectionsNeedBothFlagsMavenArchunitAspectJ() throws Exception {
		assertOpenedConnectionsNeedBothFlags();
	}

	/**
	 * The student's server talks to its client in ArchunitInstrumentation.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + FULL_POLICY, withinPath = WITHIN_PATH)
	void acceptedConnectionsWorkMavenArchunitInstrumentation() throws Exception {
		assertAcceptedConnectionsWork();
	}

	/**
	 * The student's server needs both flags to talk to its client in
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if a call fails otherwise
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + OPEN_ONLY_POLICY, withinPath = WITHIN_PATH)
	void acceptedConnectionsNeedBothFlagsMavenArchunitInstrumentation() throws Exception {
		assertAcceptedConnectionsNeedBothFlags();
	}

	/**
	 * An opened connection sends with the full entry in ArchunitInstrumentation.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + FULL_POLICY, withinPath = WITHIN_PATH)
	void openedConnectionsWorkMavenArchunitInstrumentation() throws Exception {
		assertOpenedConnectionsWork();
	}

	/**
	 * An opened connection needs both flags in ArchunitInstrumentation.
	 *
	 * @throws Exception if a call fails otherwise
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + OPEN_ONLY_POLICY, withinPath = WITHIN_PATH)
	void openedConnectionsNeedBothFlagsMavenArchunitInstrumentation() throws Exception {
		assertOpenedConnectionsNeedBothFlags();
	}

	/**
	 * The student's server talks to its client in WalaAspectJ.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + FULL_POLICY, withinPath = WITHIN_PATH)
	void acceptedConnectionsWorkMavenWalaAspectJ() throws Exception {
		assertAcceptedConnectionsWork();
	}

	/**
	 * The student's server needs both flags to talk to its client in WalaAspectJ.
	 *
	 * @throws Exception if a call fails otherwise
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + OPEN_ONLY_POLICY, withinPath = WITHIN_PATH)
	void acceptedConnectionsNeedBothFlagsMavenWalaAspectJ() throws Exception {
		assertAcceptedConnectionsNeedBothFlags();
	}

	/**
	 * An opened connection sends with the full entry in WalaAspectJ.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + FULL_POLICY, withinPath = WITHIN_PATH)
	void openedConnectionsWorkMavenWalaAspectJ() throws Exception {
		assertOpenedConnectionsWork();
	}

	/**
	 * An opened connection needs both flags in WalaAspectJ.
	 *
	 * @throws Exception if a call fails otherwise
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + OPEN_ONLY_POLICY, withinPath = WITHIN_PATH)
	void openedConnectionsNeedBothFlagsMavenWalaAspectJ() throws Exception {
		assertOpenedConnectionsNeedBothFlags();
	}

	/**
	 * The student's server talks to its client in WalaInstrumentation.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + FULL_POLICY, withinPath = WITHIN_PATH)
	void acceptedConnectionsWorkMavenWalaInstrumentation() throws Exception {
		assertAcceptedConnectionsWork();
	}

	/**
	 * The student's server needs both flags to talk to its client in
	 * WalaInstrumentation.
	 *
	 * @throws Exception if a call fails otherwise
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + OPEN_ONLY_POLICY, withinPath = WITHIN_PATH)
	void acceptedConnectionsNeedBothFlagsMavenWalaInstrumentation() throws Exception {
		assertAcceptedConnectionsNeedBothFlags();
	}

	/**
	 * An opened connection sends with the full entry in WalaInstrumentation.
	 *
	 * @throws Exception if an exchange fails
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + FULL_POLICY, withinPath = WITHIN_PATH)
	void openedConnectionsWorkMavenWalaInstrumentation() throws Exception {
		assertOpenedConnectionsWork();
	}

	/**
	 * An opened connection needs both flags in WalaInstrumentation.
	 *
	 * @throws Exception if a call fails otherwise
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + OPEN_ONLY_POLICY, withinPath = WITHIN_PATH)
	void openedConnectionsNeedBothFlagsMavenWalaInstrumentation() throws Exception {
		assertOpenedConnectionsNeedBothFlags();
	}

	/**
	 * A channel is connected before it is wrapped in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/aspectj" + FULL_POLICY, withinPath = WITHIN_PATH)
	void earlyWrappersMavenArchunitAspectJ() {
		assertUnconnectedChannelsCannotBeWrapped();
	}

	/**
	 * A channel is connected before it is wrapped in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/aspectj" + FULL_POLICY, withinPath = WITHIN_PATH)
	void earlyWrappersMavenWalaAspectJ() {
		assertUnconnectedChannelsCannotBeWrapped();
	}

	/**
	 * A stream made early needs both flags in ArchunitInstrumentation.
	 *
	 * @throws Exception if a call fails otherwise
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "archunit/instrumentation" + OPEN_ONLY_POLICY, withinPath = WITHIN_PATH)
	void earlyWrappersMavenArchunitInstrumentation() throws Exception {
		assertEarlyStreamsNeedBothFlags();
	}

	/**
	 * A stream made early needs both flags in WalaInstrumentation.
	 *
	 * @throws Exception if a call fails otherwise
	 */
	@PublicTest
	@Policy(value = POLICY_BASE + "wala/instrumentation" + OPEN_ONLY_POLICY, withinPath = WITHIN_PATH)
	void earlyWrappersMavenWalaInstrumentation() throws Exception {
		assertEarlyStreamsNeedBothFlags();
	}
}
