package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.assertj.core.api.Assertions.assertThatCode;

import java.net.URI;
import java.net.URL;
import java.net.URLConnection;
import java.util.List;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.testutilities.NetworkSystemContract;

/** Runs the shared network rules against this backend. */
class JavaAspectJNetworkSystemContractTest extends NetworkSystemContract {

	/** Selects this backend. */
	@Override
	protected AOPMode networkMode() {
		return AOPMode.ASPECTJ;
	}

	/**
	 * The ways to ask a web address for a part of its answer that take arguments.
	 *
	 * @param url the web address
	 * @return the calls, to run inside an assertion
	 * @throws Exception if the connection object cannot be built
	 */
	private List<ThrowingCallable> askingForAPart(URL url) throws Exception {
		URLConnection connection = url.openConnection();
		Class<?>[] types = { Class[].class };
		Class<?>[] wanted = { String.class };
		return List.of(
				call("receive", URLConnection.class, "getHeaderFieldInt", new Class<?>[] { String.class, int.class },
						connection, "Content-Length", 0),
				call("receive", URLConnection.class, "getHeaderFieldLong", new Class<?>[] { String.class, long.class },
						connection, "Content-Length", 0L),
				call("receive", URLConnection.class, "getHeaderFieldDate", new Class<?>[] { String.class, long.class },
						connection, "Date", 0L),
				call("receive", URLConnection.class, "getHeaderField", new Class<?>[] { String.class }, connection,
						"evil.example.org:80"),
				call("receive", URLConnection.class, "getContent", types, connection, (Object) wanted),
				call("connect", URL.class, "getContent", types, url, (Object) wanted));
	}

	/**
	 * Asking for a part of a web answer is judged by the web address alone. A
	 * header name and its default value name no peer.
	 *
	 * @throws Exception if the connection object cannot be built
	 */
	@Test
	void aHeaderNameAndItsDefaultAreNoPeer() throws Exception {
		allow(new String[] { "good.example.org" }, new int[] { 80 });
		for (ThrowingCallable asking : askingForAPart(URI.create("http://good.example.org/").toURL())) {
			assertThatCode(asking).doesNotThrowAnyException();
		}
	}

	/**
	 * Asking for a part of a web answer needs the right to send, and an entry for
	 * the host of the web address.
	 *
	 * @throws Exception if the connection object cannot be built
	 */
	@Test
	void askingForAPartOfAWebAnswerNeedsSendAndTheHost() throws Exception {
		allow(new String[] { "good.example.org" }, new int[] { 80 });
		for (ThrowingCallable asking : askingForAPart(URI.create("http://evil.example.org/").toURL())) {
			assertRefused(asking, "evil.example.org:80", "security.advice.denial.reason.target.not.allowed.network");
		}
		set("hostsAllowedToBeSentTo", new String[0]);
		set("portsAllowedToBeSentTo", new int[0]);
		for (ThrowingCallable asking : askingForAPart(URI.create("http://good.example.org/").toURL())) {
			assertRefused(asking, "good.example.org:80", "security.advice.denial.reason.no.action.rule.network",
					Messages.localized("security.advice.action.send"));
		}
	}
}
