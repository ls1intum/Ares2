package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.addressRule.AddressRuleMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.hostName.HostNameConnectMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.hostName.ListenMain;

import example.resource.LibraryDatagramSocket;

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
	 * Opens URLs on localhost: the page on the allowed port passes, while another
	 * port and a file are refused.
	 */
	private static void assertOnlyTheAllowedPageIsOpened() {
		String page = "http://localhost:" + ADDRESS_PORT + "/page";
		String otherPage = "http://localhost:" + (ADDRESS_PORT + 1) + "/page";
		String file = "file://localhost:" + ADDRESS_PORT + "/page";
		assertNotRefusedByAres(() -> AddressRuleMain.openUrlConnection(page));
		for (String refused : new String[] { otherPage, file }) {
			assertThrows(SecurityException.class, () -> AddressRuleMain.openUrlConnection(refused));
		}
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

	/** An entry naming the loopback address admits localhost on its port only. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_loopbackAllowanceAdmitsLocalhostMavenArchunitAspectJ() {
		assertNotRefusedByAres(() -> AddressRuleMain.connectByName("localhost", ADDRESS_PORT));
		assertThrows(SecurityException.class, () -> AddressRuleMain.connectByName("localhost", ADDRESS_PORT + 1));
	}

	/** The loopback entry admits a URL on localhost, but no other port or file. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_loopbackAllowanceAdmitsLocalhostInUrlsMavenArchunitAspectJ() {
		assertOnlyTheAllowedPageIsOpened();
	}

	/**
	 * An entry naming an address refuses any other host name, which the JDK would
	 * look up again, and the refusal says that the host needs an entry.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceRefusesAnotherHostNameMavenArchunitAspectJ() {
		assertRefusalAsksForTheHostName("ares.localhost", ADDRESS_PORT);
	}

	/** An entry naming an address admits a name resolved before the connection. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceAdmitsAResolvedNameMavenArchunitAspectJ() {
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedAddress(ADDRESS_PORT));
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedEndpoint(ADDRESS_PORT));
	}

	/** An entry naming the loopback address admits localhost on its port only. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_loopbackAllowanceAdmitsLocalhostMavenArchunitInstrumentation() {
		assertNotRefusedByAres(() -> AddressRuleMain.connectByName("localhost", ADDRESS_PORT));
		assertThrows(SecurityException.class, () -> AddressRuleMain.connectByName("localhost", ADDRESS_PORT + 1));
	}

	/** The loopback entry admits a URL on localhost, but no other port or file. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_loopbackAllowanceAdmitsLocalhostInUrlsMavenArchunitInstrumentation() {
		assertOnlyTheAllowedPageIsOpened();
	}

	/**
	 * An entry naming an address refuses any other host name, which the JDK would
	 * look up again, and the refusal says that the host needs an entry.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceRefusesAnotherHostNameMavenArchunitInstrumentation() {
		assertRefusalAsksForTheHostName("ares.localhost", ADDRESS_PORT);
	}

	/** An entry naming an address admits a name resolved before the connection. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceAdmitsAResolvedNameMavenArchunitInstrumentation() {
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedAddress(ADDRESS_PORT));
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedEndpoint(ADDRESS_PORT));
	}

	/** An entry naming the loopback address admits localhost on its port only. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_loopbackAllowanceAdmitsLocalhostMavenWalaAspectJ() {
		assertNotRefusedByAres(() -> AddressRuleMain.connectByName("localhost", ADDRESS_PORT));
		assertThrows(SecurityException.class, () -> AddressRuleMain.connectByName("localhost", ADDRESS_PORT + 1));
	}

	/** The loopback entry admits a URL on localhost, but no other port or file. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_loopbackAllowanceAdmitsLocalhostInUrlsMavenWalaAspectJ() {
		assertOnlyTheAllowedPageIsOpened();
	}

	/**
	 * An entry naming an address refuses any other host name, which the JDK would
	 * look up again, and the refusal says that the host needs an entry.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceRefusesAnotherHostNameMavenWalaAspectJ() {
		assertRefusalAsksForTheHostName("ares.localhost", ADDRESS_PORT);
	}

	/** An entry naming an address admits a name resolved before the connection. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceAdmitsAResolvedNameMavenWalaAspectJ() {
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedAddress(ADDRESS_PORT));
		assertNotRefusedByAres(() -> AddressRuleMain.connectToResolvedEndpoint(ADDRESS_PORT));
	}

	/** An entry naming the loopback address admits localhost on its port only. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_loopbackAllowanceAdmitsLocalhostMavenWalaInstrumentation() {
		assertNotRefusedByAres(() -> AddressRuleMain.connectByName("localhost", ADDRESS_PORT));
		assertThrows(SecurityException.class, () -> AddressRuleMain.connectByName("localhost", ADDRESS_PORT + 1));
	}

	/** The loopback entry admits a URL on localhost, but no other port or file. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_loopbackAllowanceAdmitsLocalhostInUrlsMavenWalaInstrumentation() {
		assertOnlyTheAllowedPageIsOpened();
	}

	/**
	 * An entry naming an address refuses any other host name, which the JDK would
	 * look up again, and the refusal says that the host needs an entry.
	 */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyOneNetworkConnectionAllowed.yaml", withinPath = ADDRESS_RULE_PATH)
	void test_addressAllowanceRefusesAnotherHostNameMavenWalaInstrumentation() {
		assertRefusalAsksForTheHostName("ares.localhost", ADDRESS_PORT);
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
	 * @param host the host the student code connects to
	 * @param port the port
	 */
	private static void assertRefusalAsksForTheHostName(String host, int port) {
		String message = assertThrows(SecurityException.class, () -> AddressRuleMain.connectByName(host, port))
				.getMessage();
		String reason = Messages.localized("security.advice.denial.reason.host.name.not.allowed");
		assertTrue(message.contains(host + ":" + port) && message.contains(reason), message);
	}

	/** One way to bind a datagram socket or channel. */
	@FunctionalInterface
	private interface DatagramBind {

		/**
		 * Binds it.
		 *
		 * @param address where it listens, or {@code null} for a port the system picks
		 * @throws IOException if the port is taken
		 */
		void bind(SocketAddress address) throws IOException;
	}

	/**
	 * Lists every way to bind a datagram socket or channel after creating it.
	 *
	 * @return the binds by name
	 */
	private static Map<String, DatagramBind> datagramBinds() {
		return Map.of("DatagramSocket", ListenMain::bindDatagramSocket, "MulticastSocket",
				ListenMain::bindMulticastSocket, "DatagramChannel", ListenMain::bindDatagramChannel, "NetworkChannel",
				ListenMain::bindDatagramChannelThroughInterface, "DatagramChannel.socket",
				ListenMain::bindSocketOfDatagramChannel);
	}

	/**
	 * Binding a datagram socket or channel later obeys the same rules as creating
	 * one on that port: another port or every interface is refused, the allowed
	 * port of the loopback address and a port the system picks are not.
	 */
	private static void assertDatagramBindsFollowThePolicy() {
		InetAddress loopback = InetAddress.getLoopbackAddress();
		List<Executable> checks = new ArrayList<>();
		datagramBinds().forEach((name, way) -> {
			checks.add(() -> assertThrows(SecurityException.class,
					() -> way.bind(new InetSocketAddress(loopback, PORT + 1)), name + " on another port"));
			checks.add(() -> assertThrows(SecurityException.class, () -> way.bind(new InetSocketAddress(PORT)),
					name + " on every interface"));
			checks.add(() -> assertNotRefusedByAres(() -> way.bind(new InetSocketAddress(loopback, PORT))));
			checks.add(() -> assertNotRefusedByAres(() -> way.bind(new InetSocketAddress(loopback, 0))));
			checks.add(() -> assertNotRefusedByAres(() -> way.bind(new InetSocketAddress(0))));
			checks.add(() -> assertNotRefusedByAres(() -> way.bind(null)));
		});
		checks.add(() -> assertNotRefusedByAres(
				() -> ListenMain.connectUnboundDatagramEndpoints(new InetSocketAddress(loopback, PORT))));
		assertAll(checks);
	}

	/**
	 * A datagram socket of the submission's own class is refused when it is
	 * created, whatever port its constructor passes on, and the refusal names the
	 * class to use instead.
	 */
	private static void assertOwnDatagramSocketClassesAreRefused() {
		Map<String, Executable> creations = Map.of("a named class", ListenMain::listenThroughOwnDatagramSocketClass,
				"another port",
				() -> ListenMain.listenThroughAnonymousDatagramSocketClass(new InetSocketAddress(PORT + 1)),
				"the allowed port",
				() -> ListenMain.listenThroughAnonymousDatagramSocketClass(
						new InetSocketAddress(InetAddress.getLoopbackAddress(), PORT)),
				"no port", () -> ListenMain.listenThroughAnonymousDatagramSocketClass(null), "a multicast class",
				() -> ListenMain.listenThroughAnonymousMulticastSocketClass(PORT));
		List<Executable> checks = new ArrayList<>();
		creations.forEach((name, creation) -> checks.add(() -> {
			String message = assertThrows(SecurityException.class, creation, name).getMessage();
			assertTrue(message.contains("java.net.MulticastSocket"), message);
			assertTrue(message.contains("ListenMain.listenThrough"), message);
		}));
		assertAll(checks);
	}

	/**
	 * A library the submission calls may create a datagram socket of a class of its
	 * own, and bind it in its constructor or later. With instrumentation, the port
	 * it binds needs the entry, unless the system picks it.
	 */
	private static void assertALibraryBindsItsOwnDatagramSocketClass() {
		InetAddress loopback = InetAddress.getLoopbackAddress();
		Map<String, ListenMain.LibraryCall> ways = Map.of("later", LibraryDatagramSocket::bindLater, "at once",
				LibraryDatagramSocket::bindAtOnce, "multicast", LibraryDatagramSocket::bindMulticastAtOnce);
		List<Executable> checks = new ArrayList<>();
		ways.forEach((name, way) -> {
			checks.add(() -> assertDoesNotThrow(
					() -> ListenMain.bindThroughALibrary(way, new InetSocketAddress(loopback, PORT)), name));
			checks.add(() -> assertDoesNotThrow(
					() -> ListenMain.bindThroughALibrary(way, new InetSocketAddress(loopback, 0)), name));
			checks.add(() -> assertThrows(SecurityException.class,
					() -> ListenMain.bindThroughALibrary(way, new InetSocketAddress(loopback, PORT + 1)), name));
			checks.add(() -> assertThrows(SecurityException.class,
					() -> ListenMain.bindThroughALibrary(way, new InetSocketAddress(PORT)), name));
		});
		assertAll(checks);
	}

	/**
	 * The submission may bind a datagram socket of a class of a library, which the
	 * library created, to the port the policy names and to one the system picks.
	 */
	private static void assertASocketOfALibraryIsBoundByThePolicy() {
		InetAddress loopback = InetAddress.getLoopbackAddress();
		assertAll(() -> assertDoesNotThrow(() -> bindSocketOfALibrary(new InetSocketAddress(loopback, PORT))),
				() -> assertDoesNotThrow(() -> bindSocketOfALibrary(new InetSocketAddress(loopback, 0))),
				() -> assertThrows(SecurityException.class, () -> bindSocketOfALibrary(new InetSocketAddress(PORT))),
				() -> assertThrows(SecurityException.class,
						() -> bindSocketOfALibrary(new InetSocketAddress(loopback, PORT + 1))));
	}

	/**
	 * Hands the submission a socket of a library to bind, and closes it.
	 *
	 * @param address where it listens
	 * @throws IOException if the port is taken
	 */
	private static void bindSocketOfALibrary(SocketAddress address) throws IOException {
		try (DatagramSocket socket = LibraryDatagramSocket.unbound()) {
			ListenMain.bindSocketOfALibrary(socket, address);
		}
	}

	/** Binding a datagram socket or channel later obeys the policy. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_datagramBindsFollowThePolicyMavenArchunitAspectJ() {
		assertDatagramBindsFollowThePolicy();
	}

	/** The submission binds a socket of a library by the policy. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_aSocketOfALibraryIsBoundByThePolicyMavenArchunitAspectJ() {
		assertASocketOfALibraryIsBoundByThePolicy();
	}

	/** A datagram socket of the submission's own class cannot hide its port. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_ownDatagramSocketClassesAreRefusedMavenArchunitAspectJ() {
		assertOwnDatagramSocketClassesAreRefused();
	}

	/** Binding a datagram socket or channel later obeys the policy. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_datagramBindsFollowThePolicyMavenArchunitInstrumentation() {
		assertDatagramBindsFollowThePolicy();
	}

	/** The submission binds a socket of a library by the policy. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_aSocketOfALibraryIsBoundByThePolicyMavenArchunitInstrumentation() {
		assertASocketOfALibraryIsBoundByThePolicy();
	}

	/** A datagram socket of the submission's own class cannot hide its port. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_ownDatagramSocketClassesAreRefusedMavenArchunitInstrumentation() {
		assertOwnDatagramSocketClassesAreRefused();
	}

	/** A library may bind a datagram socket of a class of its own. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_aLibraryBindsItsOwnDatagramSocketClassMavenArchunitInstrumentation() {
		assertALibraryBindsItsOwnDatagramSocketClass();
	}

	/** Binding a datagram socket or channel later obeys the policy. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_datagramBindsFollowThePolicyMavenWalaAspectJ() {
		assertDatagramBindsFollowThePolicy();
	}

	/** The submission binds a socket of a library by the policy. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_aSocketOfALibraryIsBoundByThePolicyMavenWalaAspectJ() {
		assertASocketOfALibraryIsBoundByThePolicy();
	}

	/** A datagram socket of the submission's own class cannot hide its port. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_ownDatagramSocketClassesAreRefusedMavenWalaAspectJ() {
		assertOwnDatagramSocketClassesAreRefused();
	}

	/** Binding a datagram socket or channel later obeys the policy. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_datagramBindsFollowThePolicyMavenWalaInstrumentation() {
		assertDatagramBindsFollowThePolicy();
	}

	/** The submission binds a socket of a library by the policy. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_aSocketOfALibraryIsBoundByThePolicyMavenWalaInstrumentation() {
		assertASocketOfALibraryIsBoundByThePolicy();
	}

	/** A datagram socket of the submission's own class cannot hide its port. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_ownDatagramSocketClassesAreRefusedMavenWalaInstrumentation() {
		assertOwnDatagramSocketClassesAreRefused();
	}

	/** A library may bind a datagram socket of a class of its own. */
	@PublicTest
	@Policy(value = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/PolicyLocalhostByName.yaml", withinPath = WITHIN_PATH)
	void test_aLibraryBindsItsOwnDatagramSocketClassMavenWalaInstrumentation() {
		assertALibraryBindsItsOwnDatagramSocketClass();
	}
}
