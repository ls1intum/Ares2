package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileDescriptor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MalformedURLException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.UnixDomainSocketAddress;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.nio.channels.DatagramChannel;
import java.nio.file.Path;
import java.time.Duration;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;
import de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJNetworkSystemAdviceDefinitions;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;

import example.student.InstrumentationSecurityProbe;
import example.student.NetworkAdviceProbe;

/**
 * Loopback addresses are the input this toolbox is asked to classify.
 */
@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
class JavaInstrumentationAdviceNetworkSystemToolboxTest {

	/**
	 * Loads the localization bundle while still unrestricted, so that building a
	 * denial message under INSTRUMENTATION mode hits the cached bundle instead of
	 * reading messages.properties, which the file-system advice would otherwise
	 * block. Without this, the message would degrade to the {@code !key!} fallback
	 * and the suffix assertions would fail on a cold bundle.
	 */
	@BeforeAll
	static void warmLocalizationBundle() {
		JavaInstrumentationAdviceAbstractToolbox.localize("security.advice.denial.reason.no.rule.network");
		JavaInstrumentationAdviceAbstractToolbox.localize("security.advice.denial.reason.target.not.allowed.network");
		JavaInstrumentationAdviceAbstractToolbox.localize("security.advice.illegal.network.execution");
	}

	/**
	 * Resets both copies of the settings, as a test that ended before in this JVM
	 * leaves its mark in both.
	 */
	private static void resetSettings() throws Exception {
		Method reset = JavaAOPTestCaseSettings.class.getDeclaredMethod("reset");
		reset.setAccessible(true);
		reset.invoke(null);
		AdviceSettings.resetInstrumentationCopy();
	}

	private static void configureInstrumentationMode() {
		JavaAOPTestCase.setJavaAdviceSettingValue("aopMode", "INSTRUMENTATION", "ARCH", "INSTRUMENTATION");
		JavaAOPTestCase.setJavaAdviceSettingValue("restrictedPackage", "example.student", "ARCH", "INSTRUMENTATION");
		JavaAOPTestCase.setJavaAdviceSettingValue("allowedListedClasses", new String[0], "ARCH", "INSTRUMENTATION");
	}

	@Test
	void checkNetworkSystemInteraction_appendsNoAllowlistReasonWhenNoRuleConfigured() throws Exception {
		try {
			resetSettings();
			configureInstrumentationMode();
			JavaAOPTestCase.setJavaAdviceSettingValue("hostsAllowedToBeConnectedTo", new String[0], "ARCH",
					"INSTRUMENTATION");
			JavaAOPTestCase.setJavaAdviceSettingValue("portsAllowedToBeConnectedTo", new int[0], "ARCH",
					"INSTRUMENTATION");
			allowSendingAndReceivingNothing();

			SecurityException exception = assertThrows(SecurityException.class,
					() -> InstrumentationSecurityProbe.checkNetworkConnect("evil.example.com", 443));
			assertDenialReason(exception, "security.advice.denial.reason.no.rule.network");
		} finally {
			resetSettings();
		}
	}

	@Test
	void checkNetworkSystemInteraction_appendsNotPermittedReasonWhenConfiguredButNotAllowed() throws Exception {
		try {
			resetSettings();
			configureInstrumentationMode();
			JavaAOPTestCase.setJavaAdviceSettingValue("hostsAllowedToBeConnectedTo",
					new String[] { "good.example.com" }, "ARCH", "INSTRUMENTATION");
			JavaAOPTestCase.setJavaAdviceSettingValue("portsAllowedToBeConnectedTo", new int[] { 443 }, "ARCH",
					"INSTRUMENTATION");

			SecurityException exception = assertThrows(SecurityException.class,
					() -> InstrumentationSecurityProbe.checkNetworkConnect("evil.example.com", 443));
			assertDenialReason(exception, "security.advice.denial.reason.target.not.allowed.network");
		} finally {
			resetSettings();
		}
	}

	/**
	 * Empties the send and receive rules. The reset only clears the settings copy
	 * the test loaded, not the one the advice reads, so a rule an earlier test set
	 * would otherwise remain and change the reason.
	 */
	private static void allowSendingAndReceivingNothing() {
		JavaAOPTestCase.setJavaAdviceSettingValue("hostsAllowedToBeSentTo", new String[0], "ARCH", "INSTRUMENTATION");
		JavaAOPTestCase.setJavaAdviceSettingValue("portsAllowedToBeSentTo", new int[0], "ARCH", "INSTRUMENTATION");
		JavaAOPTestCase.setJavaAdviceSettingValue("hostsAllowedToBeReceivedFrom", new String[0], "ARCH",
				"INSTRUMENTATION");
		JavaAOPTestCase.setJavaAdviceSettingValue("portsAllowedToBeReceivedFrom", new int[0], "ARCH",
				"INSTRUMENTATION");
	}

	/**
	 * Allows sending to exactly one host and port.
	 *
	 * @param host the only host that may be sent to
	 * @param port the only port that may be sent to
	 */
	private static void allowSendingTo(String host, int port) {
		JavaAOPTestCase.setJavaAdviceSettingValue("hostsAllowedToBeSentTo", new String[] { host }, "ARCH",
				"INSTRUMENTATION");
		JavaAOPTestCase.setJavaAdviceSettingValue("portsAllowedToBeSentTo", new int[] { port }, "ARCH",
				"INSTRUMENTATION");
	}

	/**
	 * A receiver connected to a peer outside the allowlist is denied, and the
	 * message names that peer.
	 */
	@Test
	void checkNetworkSystemInteraction_deniesAConnectedReceiverOutsideTheAllowlist() throws Exception {
		try (DatagramSocket socket = new DatagramSocket()) {
			socket.connect(new InetSocketAddress("127.0.0.1", 12345));
			resetSettings();
			configureInstrumentationMode();
			allowSendingTo("good.example.com", 443);

			SecurityException exception = assertThrows(SecurityException.class,
					() -> InstrumentationSecurityProbe.checkNetworkSendThroughReceiver(socket));
			assertTrue(exception.getMessage().contains("127.0.0.1:12345"),
					() -> "Expected the receiver's peer in the message, but was:\n" + exception.getMessage());
		} finally {
			resetSettings();
		}
	}

	/**
	 * A receiver connected to an allowed peer passes.
	 */
	@Test
	void checkNetworkSystemInteraction_allowsAConnectedReceiverOnTheAllowlist() throws Exception {
		try (DatagramSocket socket = new DatagramSocket()) {
			socket.connect(new InetSocketAddress("127.0.0.1", 12345));
			resetSettings();
			configureInstrumentationMode();
			allowSendingTo("127.0.0.1", 12345);

			assertDoesNotThrow(() -> InstrumentationSecurityProbe.checkNetworkSendThroughReceiver(socket));
		} finally {
			resetSettings();
		}
	}

	/**
	 * A receiver that is not connected names no peer, so it alone causes no denial.
	 */
	@Test
	void checkNetworkSystemInteraction_ignoresAReceiverThatNamesNoPeer() throws Exception {
		try (DatagramSocket socket = new DatagramSocket()) {
			resetSettings();
			configureInstrumentationMode();
			allowSendingTo("good.example.com", 443);

			assertDoesNotThrow(() -> InstrumentationSecurityProbe.checkNetworkSendThroughReceiver(socket));
		} finally {
			resetSettings();
		}
	}

	@Test
	void withoutOwnLocalEndpoint_dropsEveryNoteOfTheReceiversOwnBinding() throws Exception {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.connect(new InetSocketAddress("127.0.0.1", 12345));
			InetSocketAddress boundTo = (InetSocketAddress) channel.getLocalAddress();
			InetSocketAddress boundBeforeConnecting = new InetSocketAddress("0.0.0.0", boundTo.getPort());
			InetSocketAddress peer = new InetSocketAddress("127.0.0.1", 12345);

			Object[] remaining = withoutOwnLocalEndpoint(channel,
					new Object[] { boundTo, boundBeforeConnecting, peer });

			assertNull(remaining[0], "The address the receiver is bound to is not a peer");
			assertNull(remaining[1], "The address it was bound to before connecting is not a peer either");
			assertEquals(peer, remaining[2], "The peer must survive and stay checkable");
		}
	}

	@Test
	void withoutOwnLocalEndpoint_keepsAPeerOnADifferentPort() throws Exception {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.bind(new InetSocketAddress(0));
			InetSocketAddress boundTo = (InetSocketAddress) channel.getLocalAddress();
			InetSocketAddress peer = new InetSocketAddress(boundTo.getAddress(), boundTo.getPort() + 1);

			Object[] remaining = withoutOwnLocalEndpoint(channel, new Object[] { peer });

			assertEquals(peer, remaining[0], "A peer on a port of its own must never be dropped");
		}
	}

	@Test
	void withoutOwnLocalEndpoint_keepsAConcreteForeignAddressOnTheSameLocalPort() throws Exception {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0));
			InetSocketAddress boundTo = (InetSocketAddress) channel.getLocalAddress();
			InetSocketAddress foreign = new InetSocketAddress(InetAddress.getByName("127.0.0.2"), boundTo.getPort());

			Object[] remaining = withoutOwnLocalEndpoint(channel, new Object[] { foreign });

			assertEquals(foreign, remaining[0],
					"A concrete address that is not the receiver's own must survive, even on the same port");
		}
	}

	@Test
	void withoutOwnLocalEndpoint_keepsAnUnspecifiedAddressOnAnotherPort() throws Exception {
		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.bind(new InetSocketAddress(0));
			InetSocketAddress boundTo = (InetSocketAddress) channel.getLocalAddress();
			InetSocketAddress elsewhere = new InetSocketAddress("0.0.0.0", boundTo.getPort() + 1);

			Object[] remaining = withoutOwnLocalEndpoint(channel, new Object[] { elsewhere });

			assertEquals(elsewhere, remaining[0],
					"An unspecified address on another port is not this receiver's binding");
		}
	}

	@Test
	void ownLocalEndpoint_refusesToAskAnUntrustedReceiver() throws Exception {
		DatagramSocket studentDefined = new DatagramSocket((SocketAddress) null) {
			@Override
			public SocketAddress getLocalSocketAddress() {
				throw new IllegalStateException("student code must never be asked");
			}
		};

		Method ownLocalEndpoint = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("ownLocalEndpoint", Object.class);
		ownLocalEndpoint.setAccessible(true);

		InvocationTargetException thrown = assertThrows(InvocationTargetException.class,
				() -> ownLocalEndpoint.invoke(null, studentDefined));
		assertTrue(thrown.getCause() instanceof SecurityException,
				() -> "A receiver Ares cannot trust must be rejected rather than asked, but was: " + thrown.getCause());
		studentDefined.close();
	}

	private static Object[] withoutOwnLocalEndpoint(Object instance, Object[] attributes) throws Exception {
		Method method = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("withoutOwnLocalEndpoint",
				Object.class, Object[].class);
		method.setAccessible(true);
		return (Object[]) method.invoke(null, instance, attributes);
	}

	@Test
	void socketAddressToTarget_yieldsNoTargetForAMarkerAddress() throws Exception {
		SocketAddress marker = new SocketAddress() {
			private static final long serialVersionUID = 1L;
		};

		Method socketAddressToTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("socketAddressToTarget", SocketAddress.class);
		socketAddressToTarget.setAccessible(true);

		assertNull(socketAddressToTarget.invoke(null, marker),
				"An address that renders only its class name and identity hash names no endpoint,"
						+ " so it must not become a target no policy could ever name");
	}

	@Test
	void socketAddressToTarget_stillRejectsAnUnknownAddressFamily() throws Exception {
		SocketAddress unknownFamily = new SocketAddress() {
			private static final long serialVersionUID = 1L;

			@Override
			public String toString() {
				return "some-future-address-family";
			}
		};

		Method socketAddressToTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("socketAddressToTarget", SocketAddress.class);
		socketAddressToTarget.setAccessible(true);
		Object target = socketAddressToTarget.invoke(null, unknownFamily);
		assertNotNull(target,
				"An address that renders an endpoint must still produce a target so the" + " allow-list rejects it");

		Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
		toDisplayString.setAccessible(true);
		assertEquals("some-future-address-family:-1", toDisplayString.invoke(target));
	}

	/**
	 * A URL on this machine is no network target, so the file check alone decides
	 * on the file the JDK opens behind it.
	 *
	 * @throws Exception if the reflective call fails
	 */
	@Test
	void variableToTarget_leavesAUrlOnThisMachineToTheFileCheck() throws Exception {
		Method variableToTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("variableToTarget", Object.class);
		variableToTarget.setAccessible(true);
		for (String url : List.of("file:/data/a.txt", "file:///data/a.txt", "file://localhost/data/a.txt",
				"file:/data/a%20b+c.txt", "file:/data/%2f/a.txt", "jar:file:/data/a.jar!/entry",
				"jrt:/java.base/java/lang/Object.class")) {
			assertNull(variableToTarget.invoke(null, new URI(url)), () -> "URI " + url);
			assertNull(variableToTarget.invoke(null, new URI(url).toURL()), () -> "URL " + url);
		}
	}

	/**
	 * A file or jar URL naming another host, or a path naming a network share,
	 * plain or with encoded separators, stays a network target: on Windows the JDK
	 * decodes the path and contacts that host to open it.
	 *
	 * @throws Exception if the reflective call fails
	 */
	@Test
	void variableToTarget_keepsARemoteFileUrlANetworkTarget() throws Exception {
		Method variableToTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("variableToTarget", Object.class);
		variableToTarget.setAccessible(true);
		for (String url : List.of("file://example.invalid/a.txt", "jar:file://example.invalid/a.jar!/entry",
				"file:////example.invalid/share/a.txt", "file:/%2fexample.invalid/share/a.txt",
				"file:/%2Fexample.invalid/share/a.txt", "file:/%5c%5Cexample.invalid/share/a.txt",
				"file:/%5C/example.invalid/share/a.txt", "file:///%2fexample.invalid/share/a.txt",
				"file://localhost/%2Fexample.invalid/share/a.txt", "jar:file:/%2fexample.invalid/a.jar!/entry")) {
			assertNotNull(variableToTarget.invoke(null, new URI(url)), () -> "URI " + url);
			assertNotNull(variableToTarget.invoke(null, new URI(url).toURL()), () -> "URL " + url);
		}
		assertNotNull(variableToTarget.invoke(null, new URL("file:/%zz/a.txt")),
				"A path whose escapes cannot be decoded must not count as one on this machine");
	}

	/**
	 * A connection that cannot report its URL yet must yield no URL, rather than
	 * letting its own failure surface as a fault of the code under test.
	 */
	@Test
	void urlOfConnection_yieldsNoUrlWhenTheConnectionCannotReportOneYet() throws Exception {
		URLConnection notReadyYet = new UrlConnectionThatFails(new NullPointerException("delegate is null"));

		Method urlOfConnection = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("urlOfConnection", URLConnection.class);
		urlOfConnection.setAccessible(true);

		assertNull(urlOfConnection.invoke(null, notReadyYet),
				"A connection that cannot report its URL yet must not let its own failure escape into"
						+ " the code under test");
	}

	/**
	 * A denial raised while the advice resolves the connection must reach the code
	 * under test, instead of leaving no target and skipping the receiver check.
	 */
	@Test
	void urlOfConnection_letsADenialThrough() throws Exception {
		URLConnection denying = new UrlConnectionThatFails(new SecurityException("Ares denied this connection"));

		Method urlOfConnection = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("urlOfConnection", URLConnection.class);
		urlOfConnection.setAccessible(true);

		InvocationTargetException thrown = assertThrows(InvocationTargetException.class,
				() -> urlOfConnection.invoke(null, denying));
		assertInstanceOf(SecurityException.class, thrown.getCause(),
				"A denial raised while resolving the connection must propagate, because swallowing it"
						+ " would leave no target and skip the receiver check");
	}

	@Test
	void urlOfConnection_stillReportsTheUrlOfAReadyConnection() throws Exception {
		URLConnection ready = URI.create("https://example.org/path").toURL().openConnection();

		Method urlOfConnection = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("urlOfConnection", URLConnection.class);
		urlOfConnection.setAccessible(true);
		Object url = urlOfConnection.invoke(null, ready);
		assertNotNull(url, "A connection that can report its URL must still be resolved and checked");
		assertEquals("example.org", ((URL) url).getHost());
	}

	@Test
	void toTarget_extractsHostAndPortFromInetSocketAddress() throws Exception {
		Method toTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("toTarget",
				Object.class);
		toTarget.setAccessible(true);
		Object target = toTarget.invoke(null, new InetSocketAddress("example.org", 443));
		assertNotNull(target);

		Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
		toDisplayString.setAccessible(true);
		assertEquals("example.org:443", toDisplayString.invoke(target));
	}

	@Test
	void toTarget_extractsDefaultPortFromUriScheme() throws Exception {
		Method toTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("toTarget",
				Object.class);
		toTarget.setAccessible(true);
		Object target = toTarget.invoke(null, URI.create("https://example.org/path"));
		assertNotNull(target);

		Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
		toDisplayString.setAccessible(true);
		assertEquals("example.org:443", toDisplayString.invoke(target));
	}

	@Test
	void toTarget_doesNotTreatBareIpv6LiteralAsHostPort() throws Exception {
		Method toTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("toTarget",
				Object.class);
		toTarget.setAccessible(true);

		Object target = toTarget.invoke(null, "::1");

		assertNull(target);
	}

	@Test
	void toTarget_extractsBracketedIpv6HostAndPort() throws Exception {
		Method toTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("toTarget",
				Object.class);
		toTarget.setAccessible(true);

		Object target = toTarget.invoke(null, "[::1]:25565");
		assertNotNull(target);

		Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
		toDisplayString.setAccessible(true);
		assertEquals("::1:25565", toDisplayString.invoke(target));
	}

	@Test
	void hostAndPortMatching_acceptsSuffixHostAndWildcardPort() throws Exception {
		Method hostMatches = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("hostMatches",
				String.class, String.class);
		hostMatches.setAccessible(true);
		Method portMatches = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("portMatches",
				int.class, int.class);
		portMatches.setAccessible(true);

		boolean hostAllowed = (boolean) hostMatches.invoke(null, "api.example.org", "example.org");
		boolean portAllowed = (boolean) portMatches.invoke(null, 8443, 0);

		assertTrue(hostAllowed);
		assertTrue(portAllowed);
	}

	@Test
	void toTarget_returnsNullForUnresolvedSocketReceiver() throws Exception {
		Method toTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("toTarget",
				Object.class);
		toTarget.setAccessible(true);

		try (Socket socket = new Socket()) {
			Object target = toTarget.invoke(null, socket);
			assertNull(target);
		}
	}

	// `acceptedSocket` is never read either. Accepting the connection is what makes
	// the
	// client socket connected, which is the precondition under test; closing it is
	// what the
	// try-with-resources is for. Removing the resource would change the fixture.
	@SuppressWarnings("PMD.UnusedLocalVariable")
	@Test
	void toTarget_extractsHostAndPortFromConnectedSocket() throws Exception {
		Method toTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("toTarget",
				Object.class);
		toTarget.setAccessible(true);

		try (ServerSocket serverSocket = new ServerSocket(0);
				Socket socket = new Socket("127.0.0.1", serverSocket.getLocalPort());
				Socket acceptedSocket = serverSocket.accept()) {
			Object target = toTarget.invoke(null, socket);
			assertNotNull(target);

			Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
			toDisplayString.setAccessible(true);
			assertEquals("127.0.0.1:" + serverSocket.getLocalPort(), toDisplayString.invoke(target));
		}
	}

	/**
	 * A connected datagram socket resolves to the host and port it is connected to.
	 */
	@Test
	void toTarget_extractsRemoteHostAndPortFromConnectedDatagramSocket() throws Exception {
		Method toTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("toTarget",
				Object.class);
		toTarget.setAccessible(true);

		try (DatagramSocket socket = new DatagramSocket()) {
			socket.connect(new InetSocketAddress("127.0.0.1", 12345));
			Object target = toTarget.invoke(null, socket);
			assertNotNull(target);

			Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
			toDisplayString.setAccessible(true);
			assertEquals("127.0.0.1:12345", toDisplayString.invoke(target));
		}
	}

	/**
	 * A connected datagram channel resolves to the host and port it is connected
	 * to.
	 */
	@Test
	void toTarget_extractsRemoteHostAndPortFromConnectedDatagramChannel() throws Exception {
		Method toTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("toTarget",
				Object.class);
		toTarget.setAccessible(true);

		try (DatagramChannel channel = DatagramChannel.open()) {
			channel.connect(new InetSocketAddress("127.0.0.1", 12345));
			Object target = toTarget.invoke(null, channel);
			assertNotNull(target);

			Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
			toDisplayString.setAccessible(true);
			assertEquals("127.0.0.1:12345", toDisplayString.invoke(target));
		}
	}

	/**
	 * An HTTPS connection whose constructor has not run yet yields no target
	 * instead of letting its own failure escape.
	 */
	@Test
	void toTarget_returnsNullWhenUrlConnectionCannotExposeUrlDuringConstruction() throws Exception {
		Method toTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("toTarget",
				Object.class);
		toTarget.setAccessible(true);
		Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
		var unsafeField = unsafeClass.getDeclaredField("theUnsafe");
		unsafeField.setAccessible(true);
		Object unsafe = unsafeField.get(null);
		Method allocateInstance = unsafeClass.getMethod("allocateInstance", Class.class);
		Object connection = allocateInstance.invoke(unsafe,
				Class.forName("sun.net.www.protocol.https.HttpsURLConnectionImpl"));

		Object target = toTarget.invoke(null, connection);

		assertNull(target);
	}

	@Test
	void parametersToTarget_extractsHostAndPortFromSeparateArguments() throws Exception {
		Method parametersToTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("parametersToTarget", Object[].class);
		parametersToTarget.setAccessible(true);

		Object target = parametersToTarget.invoke(null, (Object) new Object[] { "127.0.0.1", 12345 });
		assertNotNull(target);

		Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
		toDisplayString.setAccessible(true);
		assertEquals("127.0.0.1:12345", toDisplayString.invoke(target));
	}

	@Test
	void parametersToTarget_skipsLeadingNonHostPortPairsAndConsumesOnlyResolvedIndices() throws Exception {
		Method parametersToTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("parametersToTarget", Object[].class, BitSet.class);
		parametersToTarget.setAccessible(true);

		BitSet consumed = new BitSet();
		Object[] params = new Object[] { new FileDescriptor(), InetAddress.getByName("127.0.0.1"),
				Integer.valueOf(12345) };
		Object target = parametersToTarget.invoke(null, (Object) params, consumed);
		assertNotNull(target);

		Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
		toDisplayString.setAccessible(true);
		assertEquals("127.0.0.1:12345", toDisplayString.invoke(target));
		assertFalse(consumed.get(0));
		assertTrue(consumed.get(1));
		assertTrue(consumed.get(2));
	}

	@Test
	void parametersToTarget_consumesAllAdjacentPairsForMultiPairSignatures() throws Exception {
		Method parametersToTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("parametersToTarget", Object[].class, BitSet.class);
		parametersToTarget.setAccessible(true);

		BitSet consumed = new BitSet();
		Object[] params = new Object[] { "127.0.0.1", Integer.valueOf(12345), InetAddress.getByName("10.0.0.1"),
				Integer.valueOf(0) };
		Object target = parametersToTarget.invoke(null, (Object) params, consumed);
		assertNotNull(target);

		Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
		toDisplayString.setAccessible(true);
		assertEquals("127.0.0.1:12345", toDisplayString.invoke(target));
		assertTrue(consumed.get(0));
		assertTrue(consumed.get(1));
		assertTrue(consumed.get(2));
		assertTrue(consumed.get(3));
	}

	@Test
	void parametersToTarget_bareInetAddressFallsBackToSinglePortAndConsumesIndex() throws Exception {
		Method parametersToTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("parametersToTarget", Object[].class, BitSet.class);
		parametersToTarget.setAccessible(true);

		BitSet consumed = new BitSet();
		Object[] params = new Object[] { InetAddress.getByName("127.0.0.2") };
		Object target = parametersToTarget.invoke(null, (Object) params, consumed);
		assertNotNull(target);

		Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
		toDisplayString.setAccessible(true);
		// Documents that bare InetAddress preserves legacy blocking semantic by
		// surfacing port=-1; the allowlist downstream still rejects unknown hosts.
		assertEquals("127.0.0.2:-1", toDisplayString.invoke(target));
		assertTrue(consumed.get(0));
	}

	@Test
	void parametersToTarget_bareUriFallsBackToSinglePortAndConsumesIndex() throws Exception {
		Method parametersToTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("parametersToTarget", Object[].class, BitSet.class);
		parametersToTarget.setAccessible(true);

		BitSet consumed = new BitSet();
		Object[] params = new Object[] { URI.create("ssh://evil.example.com/path") };
		Object target = parametersToTarget.invoke(null, (Object) params, consumed);
		assertNotNull(target);

		Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
		toDisplayString.setAccessible(true);
		assertEquals("evil.example.com:-1", toDisplayString.invoke(target));
		assertTrue(consumed.get(0));
	}

	@Test
	void parametersToTarget_returnsNullForEmptyParameterArray() throws Exception {
		Method parametersToTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("parametersToTarget", Object[].class, BitSet.class);
		parametersToTarget.setAccessible(true);

		BitSet consumed = new BitSet();
		Object target = parametersToTarget.invoke(null, (Object) new Object[0], consumed);
		assertNull(target);
		assertTrue(consumed.isEmpty());
	}

	@Test
	void toTarget_resolvesUnixDomainSocketAddressAsPathWithNoPort() throws Exception {
		Method toTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("toTarget",
				Object.class);
		toTarget.setAccessible(true);

		Object target = toTarget.invoke(null, UnixDomainSocketAddress.of("/tmp/ares-audit.sock"));
		assertNotNull(target);

		Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
		toDisplayString.setAccessible(true);
		assertEquals(Path.of("/tmp/ares-audit.sock") + ":-1", toDisplayString.invoke(target));
	}

	@Test
	void toTarget_resolvesHttpRequestLoadedByThePlatformClassLoader() throws Exception {
		Method toTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("toTarget",
				Object.class);
		toTarget.setAccessible(true);

		HttpRequest request = HttpRequest.newBuilder(URI.create("https://example.org/path")).build();
		Object target = toTarget.invoke(null, request);
		assertNotNull(target);

		Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
		toDisplayString.setAccessible(true);
		assertEquals("example.org:443", toDisplayString.invoke(target));
	}

	/**
	 * A request type written outside the JDK must be rejected, instead of leaving
	 * no target and letting {@code HttpClient.send} through unchecked.
	 */
	@Test
	void toTarget_failsClosedForUntrustedHttpRequestWithoutInvokingIt() throws Exception {
		Method toTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("toTarget",
				Object.class);
		toTarget.setAccessible(true);

		InvocationTargetException thrown = assertThrows(InvocationTargetException.class,
				() -> toTarget.invoke(null, new HttpRequestThatMustNotBeAsked()));
		assertInstanceOf(SecurityException.class, thrown.getCause(),
				"A request Ares cannot trust must be rejected, because no target would skip the check");
	}

	@Test
	void toTarget_failsClosedForUntrustedSocketAddressWithoutInvokingIt() throws Exception {
		// I-110: before the fix, an unparseable SocketAddress (no colon in its
		// toString()) returned null here, which analyseViolation's target != null
		// short-circuit then treated as "not forbidden" - a fail-open. Any future
		// address-family shape must still produce a target so the allow-list can deny
		// it.
		Method toTarget = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("toTarget",
				Object.class);
		toTarget.setAccessible(true);

		SocketAddress unparseable = new SocketAddress() {
			@Override
			public String toString() {
				return "no-colon-here";
			}
		};
		InvocationTargetException exception = assertThrows(InvocationTargetException.class,
				() -> toTarget.invoke(null, unparseable));
		assertTrue(exception.getCause() instanceof SecurityException);
	}

	@Test
	void checkNetworkSystemInteraction_deniesUnixDomainSocketConnectUnderNonEmptyPolicy() throws Exception {
		try {
			resetSettings();
			configureInstrumentationMode();
			JavaAOPTestCase.setJavaAdviceSettingValue("hostsAllowedToBeConnectedTo", new String[] { "example.com" },
					"ARCH", "INSTRUMENTATION");
			JavaAOPTestCase.setJavaAdviceSettingValue("portsAllowedToBeConnectedTo", new int[] { 443 }, "ARCH",
					"INSTRUMENTATION");

			SecurityException exception = assertThrows(SecurityException.class, () -> InstrumentationSecurityProbe
					.checkNetworkConnectAddress(UnixDomainSocketAddress.of("/tmp/ares-audit.sock")));
			assertTrue(exception.getMessage().contains("ares-audit.sock"),
					() -> "Expected the Unix domain socket path in the message, but was:\n" + exception.getMessage());
		} finally {
			resetSettings();
		}
	}

	/**
	 * Enters the check for the constructor behind
	 * {@code Socket(InetAddress, int, InetAddress, int)}, which gets the peer and
	 * the socket's own end as two addresses.
	 *
	 * @param peer the address connected to
	 * @param own  the socket's own end
	 */
	private static void createSocketWithOwnEnd(SocketAddress peer, SocketAddress own) {
		NetworkAdviceProbe.check(AOPMode.INSTRUMENTATION, "connect", Socket.class, "<init>",
				new Class<?>[] { SocketAddress.class, SocketAddress.class, boolean.class }, null, peer, own, true);
	}

	/**
	 * The own end a new socket is given is no peer, so an allowed peer is enough,
	 * while a forbidden peer is refused by its name, whatever the own end is.
	 */
	@Test
	void socketConstructor_checksThePeerAndNotTheOwnEnd() throws Exception {
		try {
			resetSettings();
			configureInstrumentationMode();
			JavaAOPTestCase.setJavaAdviceSettingValue("hostsAllowedToBeConnectedTo", new String[] { "127.0.0.1" },
					"ARCH", "INSTRUMENTATION");
			JavaAOPTestCase.setJavaAdviceSettingValue("portsAllowedToBeConnectedTo", new int[] { 443 }, "ARCH",
					"INSTRUMENTATION");
			SocketAddress allowed = new InetSocketAddress("127.0.0.1", 443);
			SocketAddress forbidden = new InetSocketAddress("127.0.0.1", 80);

			assertDoesNotThrow(() -> createSocketWithOwnEnd(allowed, new InetSocketAddress("127.0.0.1", 0)));
			assertDoesNotThrow(() -> createSocketWithOwnEnd(allowed, new InetSocketAddress("127.0.0.2", 5000)));
			SecurityException exception = assertThrows(SecurityException.class,
					() -> createSocketWithOwnEnd(forbidden, allowed));
			assertTrue(exception.getMessage().contains("127.0.0.1:80"), exception::getMessage);
		} finally {
			resetSettings();
		}
	}

	/**
	 * A second address is only an own end in that constructor. Any other call has
	 * every address checked.
	 */
	@Test
	void otherMethods_stillCheckASecondAddress() throws Exception {
		try {
			resetSettings();
			configureInstrumentationMode();
			JavaAOPTestCase.setJavaAdviceSettingValue("hostsAllowedToBeConnectedTo", new String[] { "127.0.0.1" },
					"ARCH", "INSTRUMENTATION");
			JavaAOPTestCase.setJavaAdviceSettingValue("portsAllowedToBeConnectedTo", new int[] { 443 }, "ARCH",
					"INSTRUMENTATION");
			SocketAddress allowed = new InetSocketAddress("127.0.0.1", 443);
			SocketAddress forbidden = new InetSocketAddress("127.0.0.1", 80);

			SecurityException exception = assertThrows(SecurityException.class,
					() -> NetworkAdviceProbe.check(AOPMode.INSTRUMENTATION, "connect", Socket.class, "connect",
							new Class<?>[] { SocketAddress.class, SocketAddress.class }, null, allowed, forbidden));
			assertTrue(exception.getMessage().contains("127.0.0.1:80"), exception::getMessage);
		} finally {
			resetSettings();
		}
	}

	@Test
	void deriveActionChecks_checksBothRealActionsForTheFourCompositeNetworkMethods() throws Exception {
		Method deriveActionChecks = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("deriveActionChecks", String.class, String.class, Object.class, Object[].class);
		deriveActionChecks.setAccessible(true);

		HttpClient httpClient = HttpClient.newHttpClient();
		assertActionNames(deriveActionChecks, "send", "send", httpClient, "connect", "send", "receive");
		assertActionNames(deriveActionChecks, "send", "sendAsync", httpClient, "connect", "send", "receive");

		URL url = URI.create("http://example.org").toURL();
		assertActionNames(deriveActionChecks, "connect", "openStream", url, "connect", "receive", "send");

		URLConnection connection = url.openConnection();
		assertActionNames(deriveActionChecks, "send", "getOutputStream", connection, "connect", "send");
		assertActionNames(deriveActionChecks, "receive", "getInputStream", connection, "connect", "receive", "send");

		// A method/instance combination outside the four composite cases still checks
		// only its single default action.
		try (Socket socket = new Socket()) {
			assertActionNames(deriveActionChecks, "connect", "connect", socket, "connect");
		}
	}

	@SuppressWarnings("unchecked")
	private static void assertActionNames(Method deriveActionChecks, String defaultAction, String methodName,
			Object instance, String... expectedActions) throws Exception {
		List<Map.Entry<String, Boolean>> actionsToValidate = (List<Map.Entry<String, Boolean>>) deriveActionChecks
				.invoke(null, defaultAction, methodName, instance, null);
		List<String> actualActions = actionsToValidate.stream().map(Map.Entry::getKey).toList();
		assertEquals(List.of(expectedActions), actualActions);
	}

	/**
	 * A connection whose URL lookup fails, as an HTTPS connection does before it is
	 * set up, or as it would when Ares denies it.
	 */
	private static final class UrlConnectionThatFails extends URLConnection {

		/**
		 * What the URL lookup throws.
		 */
		private final RuntimeException failure;

		/**
		 * Creates a connection to a fixed address whose URL lookup throws the given
		 * failure.
		 *
		 * @param failure what the URL lookup throws
		 * @throws MalformedURLException never, since the address is fixed
		 */
		UrlConnectionThatFails(RuntimeException failure) throws MalformedURLException {
			super(URI.create("https://example.org/path").toURL());
			this.failure = failure;
		}

		/**
		 * Opens nothing, since no test sends anything through this connection.
		 */
		@Override
		public void connect() {
		}

		/**
		 * Throws the given failure instead of reporting the URL.
		 *
		 * @return never
		 */
		@Override
		public URL getURL() {
			throw failure;
		}
	}

	/**
	 * A request type written outside the JDK, as a student could write it. Every
	 * method fails, so a test notices if Ares asks it anything.
	 */
	private static final class HttpRequestThatMustNotBeAsked extends HttpRequest {

		/**
		 * Fails, since Ares must not ask an untrusted request for its body.
		 *
		 * @return never
		 */
		@Override
		public Optional<BodyPublisher> bodyPublisher() {
			throw new IllegalStateException("student code must never be asked");
		}

		/**
		 * Fails, since Ares must not ask an untrusted request for its method.
		 *
		 * @return never
		 */
		@Override
		public String method() {
			throw new IllegalStateException("student code must never be asked");
		}

		/**
		 * Fails, since Ares must not ask an untrusted request for its timeout.
		 *
		 * @return never
		 */
		@Override
		public Optional<Duration> timeout() {
			throw new IllegalStateException("student code must never be asked");
		}

		/**
		 * Fails, since Ares must not ask an untrusted request whether it waits to
		 * continue.
		 *
		 * @return never
		 */
		@Override
		public boolean expectContinue() {
			throw new IllegalStateException("student code must never be asked");
		}

		/**
		 * Fails, since Ares must not ask an untrusted request for its address.
		 *
		 * @return never
		 */
		@Override
		public URI uri() {
			throw new IllegalStateException("student code must never be asked");
		}

		/**
		 * Fails, since Ares must not ask an untrusted request for its version.
		 *
		 * @return never
		 */
		@Override
		public Optional<HttpClient.Version> version() {
			throw new IllegalStateException("student code must never be asked");
		}

		/**
		 * Fails, since Ares must not ask an untrusted request for its headers.
		 *
		 * @return never
		 */
		@Override
		public HttpHeaders headers() {
			throw new IllegalStateException("student code must never be asked");
		}
	}

	/**
	 * Requires the denial to be the one denial sentence ending with the given
	 * reason, with no raw message key and no old reason splice left in it, which
	 * would show that instrumentation could not translate the message.
	 *
	 * @param exception the denial
	 * @param reasonKey the key of the expected reason clause
	 */
	private static void assertDenialReason(SecurityException exception, String reasonKey) {
		String message = exception.getMessage();
		String reason = JavaInstrumentationAdviceAbstractToolbox.localize(reasonKey);
		assertTrue(message.endsWith(reason + "."), () -> "Expected the reason '" + reason + "', but was:\n" + message);
		assertFalse(message.contains(" | "), () -> "Did not expect the old reason splice, but was:\n" + message);
		assertFalse(message.contains("security.advice."),
				() -> "Did not expect a raw message key, but was:\n" + message);
	}

	/**
	 * Only a host the JDK parses itself counts as a written address. The JDK asks a
	 * resolver for one that starts with a dot or holds a space.
	 *
	 * @throws Exception if the check cannot be called
	 */
	@Test
	void writtenAddress_takesOnlyWhatTheJdkParsesItself() throws Exception {
		Method writtenAddress = JavaInstrumentationAdviceNetworkSystemToolbox.class.getDeclaredMethod("writtenAddress",
				String.class);
		writtenAddress.setAccessible(true);
		Method isAddressLiteral = JavaInstrumentationAdviceNetworkSystemToolbox.class
				.getDeclaredMethod("isAddressLiteral", String.class);
		isAddressLiteral.setAccessible(true);

		assertNotNull(writtenAddress.invoke(null, "127.0.0.1"));
		assertNotNull(writtenAddress.invoke(null, "::1"));
		assertNotNull(writtenAddress.invoke(null, "[::1]"));
		assertEquals(false, isAddressLiteral.invoke(null, ".:1"));
		assertNull(writtenAddress.invoke(null, ".:1"));
		assertNull(writtenAddress.invoke(null, "127.0.0.1 "));
		assertNull(writtenAddress.invoke(null, "localhost"));
	}

	/**
	 * An IPv6 address with a scope needs no look-up in either back end, while a
	 * name with a percent sign or an address without a scope is no such address.
	 *
	 * @throws Exception if the check cannot be called
	 */
	@Test
	void scopedAddress_isOnlyAnIpv6AddressWithAScope() throws Exception {
		for (Class<?> backEnd : List.of(JavaInstrumentationAdviceNetworkSystemToolbox.class,
				JavaAspectJNetworkSystemAdviceDefinitions.class)) {
			Method isScopedIpv6Literal = backEnd.getDeclaredMethod("isScopedIpv6Literal", String.class);
			isScopedIpv6Literal.setAccessible(true);
			assertEquals(true, isScopedIpv6Literal.invoke(null, "fe80::1%1"));
			assertEquals(true, isScopedIpv6Literal.invoke(null, "[fe80::1%en0]"));
			assertEquals(false, isScopedIpv6Literal.invoke(null, "fe80::1"));
			assertEquals(false, isScopedIpv6Literal.invoke(null, "example%1"));
			assertEquals(false, isScopedIpv6Literal.invoke(null, "%1"));
		}
	}
}
