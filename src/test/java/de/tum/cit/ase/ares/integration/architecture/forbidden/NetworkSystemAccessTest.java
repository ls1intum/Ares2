package de.tum.cit.ase.ares.integration.architecture.forbidden;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.ownServerSocket.OwnServerSocketMain;

/** Checks the network accesses Ares refuses before a test runs. */
class NetworkSystemAccessTest extends SystemAccessTest {

	/** Folder of the student code with server sockets of its own classes. */
	private static final String OWN_SERVER_SOCKET_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/networkSystem/ownServerSocket";

	/**
	 * Under AspectJ, a server socket of the submission's own class is refused
	 * before the test runs, even on the allowed endpoint, as AspectJ could not
	 * check the port its constructor passes on.
	 */
	@Test
	void test_ownServerSocketClassMavenArchunitAspectJ_test() {
		executeTestAndExpectRefusalOfUnseenCall(NetworkSystemAccessTest.class,
				"test_ownServerSocketClassMavenArchunitAspectJ", "super.constructor",
				"java.net.ServerSocket.<init>(int");
	}

	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = OWN_SERVER_SOCKET_PATH)
	void test_ownServerSocketClassMavenArchunitAspectJ() throws java.io.IOException {
		OwnServerSocketMain.listenThroughOwnClassOnLoopback();
	}

	/**
	 * Under AspectJ, a server socket of the submission's own class is refused
	 * before the test runs, even on the allowed endpoint, as AspectJ could not
	 * check the port its constructor passes on.
	 */
	@Test
	void test_ownServerSocketClassMavenWalaAspectJ_test() {
		executeTestAndExpectRefusalOfUnseenCall(NetworkSystemAccessTest.class,
				"test_ownServerSocketClassMavenWalaAspectJ", "super.constructor", "java.net.ServerSocket.<init>(int");
	}

	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = OWN_SERVER_SOCKET_PATH)
	void test_ownServerSocketClassMavenWalaAspectJ() throws java.io.IOException {
		OwnServerSocketMain.listenThroughOwnClassOnLoopback();
	}
}
