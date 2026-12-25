package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.addressRule.AddressRuleMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.hostName.HostNameConnectMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.hostName.ListenMain;

/**
 * Checks that a policy naming a host lets through the addresses that name
 * resolves to, refuses an address that only carries the name, and governs the
 * ports supervised code listens on, in every mode. Nothing needs to listen on
 * the port: a refused connection that is not an Ares refusal shows the check
 * let it through.
 */
class NetworkEndpointMatchingTest {

	/** The port the policies allow on localhost. */
	private static final int PORT = 47123;

	/** The port the policies naming the address 127.0.0.1 allow on it. */
	private static final int ADDRESS_PORT = 12345;

	/** Folder of the student code the static analysis inspects. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/networkSystem/hostName";

	/** Folder of the student code that runs under a policy naming an address. */
	private static final String ADDRESS_RULE_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/networkSystem/addressRule";

	/** A connection to localhost by name passes the name allowance. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_hostNameAllowanceAdmitsTheNamedHostMavenArchunitAspectJ() {
		assertNotRefusedByAres(() -> HostNameConnectMain.connectByName(PORT));
	}

	/** The loopback address passes, also as text, as localhost resolves to it. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_hostNameAllowanceAdmitsItsAddressMavenArchunitAspectJ() {
		assertNotRefusedByAres(() -> HostNameConnectMain.connectByLoopbackAddress(PORT));
		assertNotRefusedByAres(() -> HostNameConnectMain.connectByWrittenAddress(PORT));
	}

	/**
	 * An address carrying the name localhost without resolving to it is refused.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_hostNameAllowanceRefusesAForgedNameMavenArchunitAspectJ() {
		assertThrows(SecurityException.class, () -> HostNameConnectMain.connectWithForgedName(PORT));
	}

	/** A connection to localhost by name passes the name allowance. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_hostNameAllowanceAdmitsTheNamedHostMavenArchunitInstrumentation() {
		assertNotRefusedByAres(() -> HostNameConnectMain.connectByName(PORT));
	}

	/** The loopback address passes, also as text, as localhost resolves to it. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_hostNameAllowanceAdmitsItsAddressMavenArchunitInstrumentation() {
		assertNotRefusedByAres(() -> HostNameConnectMain.connectByLoopbackAddress(PORT));
		assertNotRefusedByAres(() -> HostNameConnectMain.connectByWrittenAddress(PORT));
	}

	/**
	 * An address carrying the name localhost without resolving to it is refused.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_hostNameAllowanceRefusesAForgedNameMavenArchunitInstrumentation() {
		assertThrows(SecurityException.class, () -> HostNameConnectMain.connectWithForgedName(PORT));
	}

	/** A connection to localhost by name passes the name allowance. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_hostNameAllowanceAdmitsTheNamedHostMavenWalaAspectJ() {
		assertNotRefusedByAres(() -> HostNameConnectMain.connectByName(PORT));
	}

	/** The loopback address passes, also as text, as localhost resolves to it. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_hostNameAllowanceAdmitsItsAddressMavenWalaAspectJ() {
		assertNotRefusedByAres(() -> HostNameConnectMain.connectByLoopbackAddress(PORT));
		assertNotRefusedByAres(() -> HostNameConnectMain.connectByWrittenAddress(PORT));
	}

	/**
	 * An address carrying the name localhost without resolving to it is refused.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_hostNameAllowanceRefusesAForgedNameMavenWalaAspectJ() {
		assertThrows(SecurityException.class, () -> HostNameConnectMain.connectWithForgedName(PORT));
	}

	/** A connection to localhost by name passes the name allowance. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_hostNameAllowanceAdmitsTheNamedHostMavenWalaInstrumentation() {
		assertNotRefusedByAres(() -> HostNameConnectMain.connectByName(PORT));
	}

	/** The loopback address passes, also as text, as localhost resolves to it. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_hostNameAllowanceAdmitsItsAddressMavenWalaInstrumentation() {
		assertNotRefusedByAres(() -> HostNameConnectMain.connectByLoopbackAddress(PORT));
		assertNotRefusedByAres(() -> HostNameConnectMain.connectByWrittenAddress(PORT));
	}

	/**
	 * An address carrying the name localhost without resolving to it is refused.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_hostNameAllowanceRefusesAForgedNameMavenWalaInstrumentation() {
		assertThrows(SecurityException.class, () -> HostNameConnectMain.connectWithForgedName(PORT));
	}

	/** Listening on the allowed port of the loopback address is not refused. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenOnTheAllowedEndpointMavenArchunitAspectJ() {
		assertNotRefusedByAres(() -> ListenMain.listenOnLoopback(PORT));
	}

	/** Listening on every interface needs the host "*", so it is refused. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenOnEveryInterfaceIsRefusedMavenArchunitAspectJ() {
		assertThrows(SecurityException.class, () -> ListenMain.listenOnEveryInterface(PORT));
	}

	/** Listening on another port is refused, through a socket and a channel. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenOnAnotherPortIsRefusedMavenArchunitAspectJ() {
		assertThrows(SecurityException.class, () -> ListenMain.listenOnLoopback(PORT + 1));
		assertThrows(SecurityException.class, () -> ListenMain.bindChannelOnLoopback(PORT + 1));
		assertThrows(SecurityException.class, () -> ListenMain.bindChannelThroughInterfaceOnLoopback(PORT + 1));
		assertThrows(SecurityException.class, ListenMain::bindTlsSocketWithoutAddress);
	}

	/**
	 * Listening through the server socket factory on the allowed port of the
	 * loopback address is not refused.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenThroughAFactoryOnTheAllowedEndpointMavenArchunitAspectJ() {
		assertNotRefusedByAres(() -> ListenMain.listenThroughFactoryOnLoopback(PORT));
	}

	/**
	 * Listening through the server socket factory on every interface or on another
	 * port is refused, as through a constructor.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenThroughAFactoryElsewhereIsRefusedMavenArchunitAspectJ() {
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughFactoryOnEveryInterface(PORT));
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughFactoryOnLoopback(PORT + 1));
	}

	/**
	 * A server socket of the submission's own class is refused on every interface
	 * and passes on the allowed endpoint, as Ares checks what its constructor
	 * passes on through {@code super(...)}.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenThroughOwnServerSocketClassIsCheckedMavenArchunitAspectJ() {
		assertThrows(SecurityException.class, ListenMain::listenThroughOwnClassOnEveryInterface);
		assertNotRefusedByAres(ListenMain::listenThroughOwnClassOnLoopback);
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughAnonymousClassOnEveryInterface(PORT));
		assertNotRefusedByAres(() -> ListenMain.listenThroughAnonymousClassOnLoopback(PORT));
	}

	/** A datagram socket on a port the system picks contacts no one and passes. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_datagramSocketOnAPickedPortPassesMavenArchunitAspectJ() {
		assertNotRefusedByAres(ListenMain::openDatagramSocket);
	}

	/**
	 * A selector passes, though on Windows the JDK opens a server socket for it.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_selectorOpensMavenArchunitAspectJ() {
		assertDoesNotThrow(ListenMain::openSelector);
	}

	/** Listening on the allowed port of the loopback address is not refused. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenOnTheAllowedEndpointMavenArchunitInstrumentation() {
		assertNotRefusedByAres(() -> ListenMain.listenOnLoopback(PORT));
	}

	/** Listening on every interface needs the host "*", so it is refused. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenOnEveryInterfaceIsRefusedMavenArchunitInstrumentation() {
		assertThrows(SecurityException.class, () -> ListenMain.listenOnEveryInterface(PORT));
	}

	/** Listening on another port is refused, through a socket and a channel. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenOnAnotherPortIsRefusedMavenArchunitInstrumentation() {
		assertThrows(SecurityException.class, () -> ListenMain.listenOnLoopback(PORT + 1));
		assertThrows(SecurityException.class, () -> ListenMain.bindChannelOnLoopback(PORT + 1));
		assertThrows(SecurityException.class, () -> ListenMain.bindChannelThroughInterfaceOnLoopback(PORT + 1));
		assertThrows(SecurityException.class, ListenMain::bindTlsSocketWithoutAddress);
	}

	/**
	 * Listening through the server socket factory on the allowed port of the
	 * loopback address is not refused.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenThroughAFactoryOnTheAllowedEndpointMavenArchunitInstrumentation() {
		assertNotRefusedByAres(() -> ListenMain.listenThroughFactoryOnLoopback(PORT));
	}

	/**
	 * Listening through the server socket factory on every interface or on another
	 * port is refused, as through a constructor.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenThroughAFactoryElsewhereIsRefusedMavenArchunitInstrumentation() {
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughFactoryOnEveryInterface(PORT));
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughFactoryOnLoopback(PORT + 1));
	}

	/**
	 * A server socket of the submission's own class is refused, even on the allowed
	 * endpoint, as Ares cannot check the port its constructor passes on.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenThroughOwnServerSocketClassIsRefusedMavenArchunitInstrumentation() {
		assertThrows(SecurityException.class, ListenMain::listenThroughOwnClassOnEveryInterface);
		assertThrows(SecurityException.class, ListenMain::listenThroughOwnClassOnLoopback);
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughAnonymousClassOnEveryInterface(PORT));
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughAnonymousClassOnLoopback(PORT));
	}

	/** A datagram socket on a port the system picks contacts no one and passes. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_datagramSocketOnAPickedPortPassesMavenArchunitInstrumentation() {
		assertNotRefusedByAres(ListenMain::openDatagramSocket);
	}

	/**
	 * A selector passes, though on Windows the JDK opens a server socket for it.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_selectorOpensMavenArchunitInstrumentation() {
		assertDoesNotThrow(ListenMain::openSelector);
	}

	/** Listening on the allowed port of the loopback address is not refused. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenOnTheAllowedEndpointMavenWalaAspectJ() {
		assertNotRefusedByAres(() -> ListenMain.listenOnLoopback(PORT));
	}

	/** Listening on every interface needs the host "*", so it is refused. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenOnEveryInterfaceIsRefusedMavenWalaAspectJ() {
		assertThrows(SecurityException.class, () -> ListenMain.listenOnEveryInterface(PORT));
	}

	/** Listening on another port is refused, through a socket and a channel. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenOnAnotherPortIsRefusedMavenWalaAspectJ() {
		assertThrows(SecurityException.class, () -> ListenMain.listenOnLoopback(PORT + 1));
		assertThrows(SecurityException.class, () -> ListenMain.bindChannelOnLoopback(PORT + 1));
		assertThrows(SecurityException.class, () -> ListenMain.bindChannelThroughInterfaceOnLoopback(PORT + 1));
		assertThrows(SecurityException.class, ListenMain::bindTlsSocketWithoutAddress);
	}

	/**
	 * Listening through the server socket factory on the allowed port of the
	 * loopback address is not refused.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenThroughAFactoryOnTheAllowedEndpointMavenWalaAspectJ() {
		assertNotRefusedByAres(() -> ListenMain.listenThroughFactoryOnLoopback(PORT));
	}

	/**
	 * Listening through the server socket factory on every interface or on another
	 * port is refused, as through a constructor.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenThroughAFactoryElsewhereIsRefusedMavenWalaAspectJ() {
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughFactoryOnEveryInterface(PORT));
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughFactoryOnLoopback(PORT + 1));
	}

	/**
	 * A server socket of the submission's own class is refused on every interface
	 * and passes on the allowed endpoint, as Ares checks what its constructor
	 * passes on through {@code super(...)}.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenThroughOwnServerSocketClassIsCheckedMavenWalaAspectJ() {
		assertThrows(SecurityException.class, ListenMain::listenThroughOwnClassOnEveryInterface);
		assertNotRefusedByAres(ListenMain::listenThroughOwnClassOnLoopback);
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughAnonymousClassOnEveryInterface(PORT));
		assertNotRefusedByAres(() -> ListenMain.listenThroughAnonymousClassOnLoopback(PORT));
	}

	/** A datagram socket on a port the system picks contacts no one and passes. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_datagramSocketOnAPickedPortPassesMavenWalaAspectJ() {
		assertNotRefusedByAres(ListenMain::openDatagramSocket);
	}

	/**
	 * A selector passes, though on Windows the JDK opens a server socket for it.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_selectorOpensMavenWalaAspectJ() {
		assertDoesNotThrow(ListenMain::openSelector);
	}

	/** Listening on the allowed port of the loopback address is not refused. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenOnTheAllowedEndpointMavenWalaInstrumentation() {
		assertNotRefusedByAres(() -> ListenMain.listenOnLoopback(PORT));
	}

	/** Listening on every interface needs the host "*", so it is refused. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenOnEveryInterfaceIsRefusedMavenWalaInstrumentation() {
		assertThrows(SecurityException.class, () -> ListenMain.listenOnEveryInterface(PORT));
	}

	/** Listening on another port is refused, through a socket and a channel. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenOnAnotherPortIsRefusedMavenWalaInstrumentation() {
		assertThrows(SecurityException.class, () -> ListenMain.listenOnLoopback(PORT + 1));
		assertThrows(SecurityException.class, () -> ListenMain.bindChannelOnLoopback(PORT + 1));
		assertThrows(SecurityException.class, () -> ListenMain.bindChannelThroughInterfaceOnLoopback(PORT + 1));
		assertThrows(SecurityException.class, ListenMain::bindTlsSocketWithoutAddress);
	}

	/**
	 * Listening through the server socket factory on the allowed port of the
	 * loopback address is not refused.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenThroughAFactoryOnTheAllowedEndpointMavenWalaInstrumentation() {
		assertNotRefusedByAres(() -> ListenMain.listenThroughFactoryOnLoopback(PORT));
	}

	/**
	 * Listening through the server socket factory on every interface or on another
	 * port is refused, as through a constructor.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenThroughAFactoryElsewhereIsRefusedMavenWalaInstrumentation() {
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughFactoryOnEveryInterface(PORT));
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughFactoryOnLoopback(PORT + 1));
	}

	/**
	 * A server socket of the submission's own class is refused, even on the allowed
	 * endpoint, as Ares cannot check the port its constructor passes on.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_listenThroughOwnServerSocketClassIsRefusedMavenWalaInstrumentation() {
		assertThrows(SecurityException.class, ListenMain::listenThroughOwnClassOnEveryInterface);
		assertThrows(SecurityException.class, ListenMain::listenThroughOwnClassOnLoopback);
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughAnonymousClassOnEveryInterface(PORT));
		assertThrows(SecurityException.class, () -> ListenMain.listenThroughAnonymousClassOnLoopback(PORT));
	}

	/** A datagram socket on a port the system picks contacts no one and passes. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_datagramSocketOnAPickedPortPassesMavenWalaInstrumentation() {
		assertNotRefusedByAres(ListenMain::openDatagramSocket);
	}

	/**
	 * A selector passes, though on Windows the JDK opens a server socket for it.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_selectorOpensMavenWalaInstrumentation() {
		assertDoesNotThrow(ListenMain::openSelector);
	}

	/**
	 * Runs a connection attempt and fails if Ares refused it. Any other outcome, a
	 * refused connection included, means Ares let it through.
	 *
	 * @param attempt the connection attempt
	 */
	private static void assertNotRefusedByAres(Executable attempt) {
		try {
			attempt.execute();
		} catch (Throwable outcome) {
			for (Throwable cause = outcome; cause != null; cause = cause.getCause()) {
				assertFalse(cause instanceof SecurityException, () -> "Ares refused an allowed connection: " + outcome);
			}
		}
	}

	/**
	 * An entry naming an address refuses a host name, which the JDK would look up
	 * again, and the refusal says that the host needs an entry.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceRefusesAHostNameMavenArchunitAspectJ() {
		assertRefusalAsksForTheHostName(() -> AddressRuleMain.connectByName(ADDRESS_PORT));
	}

	/** An entry naming an address admits a name resolved before the connection. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceAdmitsAResolvedNameMavenArchunitAspectJ() {
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedAddress(ADDRESS_PORT));
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedEndpoint(ADDRESS_PORT));
	}

	/**
	 * An entry naming an address refuses a host name, which the JDK would look up
	 * again, and the refusal says that the host needs an entry.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceRefusesAHostNameMavenArchunitInstrumentation() {
		assertRefusalAsksForTheHostName(() -> AddressRuleMain.connectByName(ADDRESS_PORT));
	}

	/** An entry naming an address admits a name resolved before the connection. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceAdmitsAResolvedNameMavenArchunitInstrumentation() {
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedAddress(ADDRESS_PORT));
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedEndpoint(ADDRESS_PORT));
	}

	/**
	 * An entry naming an address refuses a host name, which the JDK would look up
	 * again, and the refusal says that the host needs an entry.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceRefusesAHostNameMavenWalaAspectJ() {
		assertRefusalAsksForTheHostName(() -> AddressRuleMain.connectByName(ADDRESS_PORT));
	}

	/** An entry naming an address admits a name resolved before the connection. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceAdmitsAResolvedNameMavenWalaAspectJ() {
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedAddress(ADDRESS_PORT));
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedEndpoint(ADDRESS_PORT));
	}

	/**
	 * An entry naming an address refuses a host name, which the JDK would look up
	 * again, and the refusal says that the host needs an entry.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceRefusesAHostNameMavenWalaInstrumentation() {
		assertRefusalAsksForTheHostName(() -> AddressRuleMain.connectByName(ADDRESS_PORT));
	}

	/** An entry naming an address admits a name resolved before the connection. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceAdmitsAResolvedNameMavenWalaInstrumentation() {
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedAddress(ADDRESS_PORT));
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedEndpoint(ADDRESS_PORT));
	}

	/**
	 * Expects a refusal that names the host and says the policy has to name it.
	 *
	 * @param connection the student code
	 */
	private static void assertRefusalAsksForTheHostName(Executable connection) {
		String message = assertThrows(SecurityException.class, connection).getMessage();
		String reason = Messages.localized("security.advice.denial.reason.host.name.not.allowed");
		assertTrue(message.contains("localhost:" + ADDRESS_PORT) && message.contains(reason), message);
	}
}
