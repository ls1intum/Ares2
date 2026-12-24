package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.net.UnixDomainSocketAddress;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * Regression tests for I-110's fix on the AspectJ backend:
 * {@code variableToTarget} (reflected here as it is a private, JoinPoint-free
 * pure conversion method, unlike the JoinPoint-taking advice entry points) must
 * no longer return {@code null} for a recognised but unparseable
 * {@link SocketAddress}, which previously caused {@code analyseViolation} to
 * fail open.
 */
class JavaAspectJNetworkSystemAdviceDefinitionsTest {

	@Test
	void variableToTarget_resolvesUnixDomainSocketAddressAsPathWithNoPort() throws Exception {
		Method variableToTarget = JavaAspectJNetworkSystemAdviceDefinitions.class.getDeclaredMethod("variableToTarget",
				Object.class);
		variableToTarget.setAccessible(true);

		Object target = variableToTarget.invoke(null, UnixDomainSocketAddress.of("/tmp/ares-audit.sock"));
		assertNotNull(target);

		Method toDisplayString = target.getClass().getDeclaredMethod("toDisplayString");
		toDisplayString.setAccessible(true);
		assertEquals(Path.of("/tmp/ares-audit.sock") + ":-1", toDisplayString.invoke(target));
	}

	@Test
	void variableToTarget_failsClosedForUntrustedSocketAddress() throws Exception {
		Method variableToTarget = JavaAspectJNetworkSystemAdviceDefinitions.class.getDeclaredMethod("variableToTarget",
				Object.class);
		variableToTarget.setAccessible(true);

		SocketAddress unparseable = new SocketAddress() {
			@Override
			public String toString() {
				return "no-colon-here";
			}
		};
		InvocationTargetException exception = assertThrows(InvocationTargetException.class,
				() -> variableToTarget.invoke(null, unparseable));
		assertInstanceOf(SecurityException.class, exception.getCause());
	}

	/**
	 * A denial raised while the advice resolves the connection must reach the code
	 * under test, instead of leaving no target and skipping the receiver check.
	 */
	@Test
	void urlOfConnection_letsADenialThrough() throws Exception {
		URLConnection denying = new UrlConnectionThatFails(new SecurityException("Ares denied this connection"));

		Method urlOfConnection = JavaAspectJNetworkSystemAdviceDefinitions.class.getDeclaredMethod("urlOfConnection",
				URLConnection.class);
		urlOfConnection.setAccessible(true);

		InvocationTargetException exception = assertThrows(InvocationTargetException.class,
				() -> urlOfConnection.invoke(null, denying));
		assertInstanceOf(SecurityException.class, exception.getCause(),
				"A denial raised while resolving the connection must propagate, because swallowing it"
						+ " would leave no target and skip the receiver check");
	}

	/**
	 * A connection that cannot report its URL yet must yield no URL, rather than
	 * letting its own failure surface as a fault of the code under test.
	 */
	@Test
	void urlOfConnection_yieldsNoUrlWhenTheConnectionCannotReportOneYet() throws Exception {
		URLConnection notReadyYet = new UrlConnectionThatFails(new NullPointerException("delegate is null"));

		Method urlOfConnection = JavaAspectJNetworkSystemAdviceDefinitions.class.getDeclaredMethod("urlOfConnection",
				URLConnection.class);
		urlOfConnection.setAccessible(true);

		assertNull(urlOfConnection.invoke(null, notReadyYet),
				"A connection that cannot report its URL yet must not let its own failure escape into"
						+ " the code under test");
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
	 * Only a host the JDK parses itself counts as a written address. The JDK asks a
	 * resolver for one that starts with a dot or holds a space.
	 *
	 * @throws Exception if the check cannot be called
	 */
	@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
	@Test
	void writtenAddress_takesOnlyWhatTheJdkParsesItself() throws Exception {
		Method writtenAddress = JavaAspectJNetworkSystemAdviceDefinitions.class.getDeclaredMethod("writtenAddress",
				String.class);
		writtenAddress.setAccessible(true);
		Method isAddressLiteral = JavaAspectJNetworkSystemAdviceDefinitions.class.getDeclaredMethod("isAddressLiteral",
				String.class);
		isAddressLiteral.setAccessible(true);

		assertNotNull(writtenAddress.invoke(null, "127.0.0.1"));
		assertNotNull(writtenAddress.invoke(null, "::1"));
		assertNotNull(writtenAddress.invoke(null, "[::1]"));
		assertEquals(false, isAddressLiteral.invoke(null, ".:1"));
		assertNull(writtenAddress.invoke(null, ".:1"));
		assertNull(writtenAddress.invoke(null, "127.0.0.1 "));
		assertNull(writtenAddress.invoke(null, "localhost"));
	}
}
