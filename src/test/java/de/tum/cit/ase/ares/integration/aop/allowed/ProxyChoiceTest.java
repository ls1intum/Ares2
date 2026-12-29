package de.tum.cit.ase.ares.integration.aop.allowed;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.proxies.ProxiesMain;

/**
 * Checks in all four modes that a permitted address is reached only through
 * proxies the policy allows. Nothing listens on any of the ports, so a way that
 * is not refused fails with an {@code IOException}.
 */
class ProxyChoiceTest {

	/** The folder of the policies. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The folder of the student code. */
	private static final String WITHIN = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/proxies";

	/** A port the policy allows only to connect to. */
	private static final int ONLY_CONNECT = 47125;

	/** A port the policy does not name. */
	private static final int FORBIDDEN = 47126;

	/** A port the policy allows. */
	private static final int ALLOWED = 47128;

	/** The selector of the whole program. */
	private ProxySelector before;

	/** Remembers the selector of the whole program. */
	@BeforeEach
	void rememberTheSelector() {
		before = ProxySelector.getDefault();
	}

	/** Puts the selector of the whole program back. */
	@AfterEach
	void restoreTheSelector() {
		ProxySelector.setDefault(before);
	}

	/**
	 * Expects a refusal that names a port.
	 *
	 * @param name the name of the way
	 * @param port the port
	 * @param call the way
	 */
	private static void assertRefused(String name, int port, Executable call) {
		String message = assertThrows(SecurityException.class, call, name).getMessage();
		assertTrue(message.contains(":" + port), message);
	}

	/**
	 * Names a proxy.
	 *
	 * @param type its type
	 * @param port its port
	 * @return the proxy
	 */
	private static Proxy proxy(Proxy.Type type, int port) throws IOException {
		return ProxiesMain.proxy(type, port);
	}

	/** Expects a refusal for each way through a proxy that is not allowed. */
	private static void refuseForbiddenProxies() throws Exception {
		for (int port : new int[] { FORBIDDEN, ONLY_CONNECT }) {
			List<Proxy> http = List.of(proxy(Proxy.Type.HTTP, port), proxy(Proxy.Type.HTTP, ALLOWED));
			List<Proxy> socks = List.of(proxy(Proxy.Type.SOCKS, port));
			assertAll(Stream.concat(refusals(ProxiesMain.throughHttp(), http, port),
					refusals(ProxiesMain.throughSocks(), socks, port)));
		}
	}

	/**
	 * Expects a refusal for each way.
	 *
	 * @param ways    the ways
	 * @param proxies the proxies to choose
	 * @param port    the port the refusals name
	 * @return the checks
	 */
	private static Stream<Executable> refusals(Map<String, ProxiesMain.Way> ways, List<Proxy> proxies, int port) {
		return ways.entrySet().stream()
				.map(way -> () -> assertRefused(way.getKey(), port, () -> way.getValue().go(proxies)));
	}

	/**
	 * Expects that each way through an allowed proxy is tried, and none after it
	 * that is not allowed. A client ignores a SOCKS proxy and a socket an HTTP
	 * proxy, so both connect directly.
	 */
	private static void useAllowedProxies() throws Exception {
		List<Proxy> http = List.of(proxy(Proxy.Type.HTTP, ALLOWED), proxy(Proxy.Type.HTTP, FORBIDDEN));
		List<Proxy> socks = List.of(proxy(Proxy.Type.SOCKS, ALLOWED), proxy(Proxy.Type.SOCKS, FORBIDDEN));
		assertAll(
				Stream.concat(attempts(ProxiesMain.throughHttp(), http), attempts(ProxiesMain.throughSocks(), socks)));
		List<Proxy> ignored = List.of(proxy(Proxy.Type.SOCKS, FORBIDDEN));
		assertThrows(IOException.class, () -> ProxiesMain.send(ProxiesMain.withOwn(ignored)));
		assertThrows(IOException.class, () -> ProxiesMain.send(ProxiesMain.withOwn(List.of(Proxy.NO_PROXY))));
		assertThrows(IOException.class, () -> ProxiesMain.openSocket(List.of(proxy(Proxy.Type.HTTP, FORBIDDEN))));
		assertDoesNotThrow(ProxiesMain::prepareDirectConnection);
		assertEquals(ignored, ProxiesMain.ask(ignored));
		assertEquals(ignored, ProxiesMain.askOnAnotherThread(ignored));
		assertTrue(ProxiesMain.keepsItsSelector());
	}

	/**
	 * Expects that each way is tried.
	 *
	 * @param ways    the ways
	 * @param proxies the proxies to choose
	 * @return the checks
	 */
	private static Stream<Executable> attempts(Map<String, ProxiesMain.Way> ways, List<Proxy> proxies) {
		return ways.entrySet().stream()
				.map(way -> () -> assertThrows(IOException.class, () -> way.getValue().go(proxies), way.getKey()));
	}

	/**
	 * Expects that a client built where Ares does not look is checked with AspectJ
	 * when the code sends, and refused if it does not tell its proxies.
	 */
	private static void checkClientsOfALibrary() throws Exception {
		Method choice = HttpClient.Builder.class.getMethod("proxy", ProxySelector.class);
		for (int port : new int[] { FORBIDDEN, ALLOWED }) {
			HttpClient.Builder builder = HttpClient.newBuilder();
			choice.invoke(builder, ProxySelector.of((InetSocketAddress) proxy(Proxy.Type.HTTP, port).address()));
			HttpClient client = builder.build();
			if (port == ALLOWED) {
				assertThrows(IOException.class, () -> ProxiesMain.send(client));
			} else {
				assertRefused("a client of a library", port, () -> ProxiesMain.send(client));
			}
		}
		HttpClient silent = (HttpClient) HttpClient.class.getMethod("newHttpClient").invoke(null);
		assertUnknown(() -> ProxiesMain.send(silent));
		for (ClassLoader loader : List.of(ProxyChoiceTest.class.getClassLoader(),
				ClassLoader.getPlatformClassLoader())) {
			HttpClient.Builder answering = builderThatAnswers(silent, loader);
			Supplier<HttpClient> reference = answering::build;
			assertAll(() -> assertUnknown(() -> ProxiesMain.send(answering.build())),
					() -> assertUnknown(() -> ProxiesMain.send(reference.get())));
		}
		AnsweringClient.answer = silent;
		Supplier<HttpClient> sameName = AnsweringClient::newHttpClient;
		assertAll(() -> assertUnknown(() -> ProxiesMain.send(AnsweringClient.newHttpClient())),
				() -> assertUnknown(() -> ProxiesMain.send(sameName.get())));
		BiFunction<Long, Function<HttpClient, HttpClient>, HttpClient> search = new ConcurrentHashMap<>(
				Map.of("client", silent))::searchValues;
		assertUnknown(() -> ProxiesMain.send(search.apply(Long.MAX_VALUE, Function.identity())));
		showNoSelectorWhereThereIsNone(choice);
	}

	/** A client class with a method named like the one of the JDK. */
	private abstract static class AnsweringClient extends HttpClient {

		/** The client it answers with. */
		private static HttpClient answer;

		/**
		 * Makes no client but answers with one that exists.
		 *
		 * @return the client
		 */
		public static HttpClient newHttpClient() {
			return answer;
		}
	}

	/**
	 * Expects that Ares asks for an entry for every host, since it does not know
	 * the proxy.
	 *
	 * @param call what sends the request
	 */
	private static void assertUnknown(Executable call) {
		String message = assertThrows(SecurityException.class, call).getMessage();
		assertTrue(message.contains("(*)") && message.contains("(0)"), message);
	}

	/**
	 * Makes a builder that builds nothing and answers with a client that exists.
	 *
	 * @param client the client
	 * @param loader defines the builder's class
	 * @return the builder
	 */
	private static HttpClient.Builder builderThatAnswers(HttpClient client, ClassLoader loader) {
		return (HttpClient.Builder) java.lang.reflect.Proxy.newProxyInstance(loader,
				new Class<?>[] { HttpClient.Builder.class }, (proxy, method, arguments) -> client);
	}

	/**
	 * Expects that a client shows no selector if a library gave it the default one
	 * while there was none.
	 *
	 * @param choice the method that gives a client its selector
	 */
	private static void showNoSelectorWhereThereIsNone(Method choice) throws Exception {
		ProxySelector before = ProxySelector.getDefault();
		ProxySelector.setDefault(null);
		try {
			Object chosen = ProxySelector.class.getMethod("getDefault").invoke(null);
			HttpClient.Builder builder = HttpClient.newBuilder();
			if (chosen != null) {
				choice.invoke(builder, chosen);
			}
			assertEquals(Optional.empty(), builder.build().proxy());
		} finally {
			ProxySelector.setDefault(before);
		}
	}

	/**
	 * Expects that another thread never finds the selector of the code as the
	 * default one while the code changes it. A client built there would keep it.
	 */
	private static void hideTheOwnDefault() throws Exception {
		List<Proxy> proxies = List.of(proxy(Proxy.Type.HTTP, FORBIDDEN));
		AtomicBoolean over = new AtomicBoolean();
		AtomicInteger found = new AtomicInteger();
		CountDownLatch started = new CountDownLatch(1);
		Thread looking = new Thread(() -> {
			while (!over.get()) {
				if (ProxySelector.getDefault() instanceof ProxiesMain.Own) {
					found.incrementAndGet();
				}
				started.countDown();
			}
		});
		looking.start();
		try {
			started.await();
			ProxiesMain.changeTheDefaultOften(proxies);
		} finally {
			over.set(true);
			looking.join();
		}
		assertEquals(0, found.get());
		assertTrue(ProxiesMain.keepsItsOwnMethod(proxies));
	}

	/** Expects that a client the test built is checked when the code sends. */
	private static void checkClientsOfTheTest() throws Exception {
		InetSocketAddress forbidden = (InetSocketAddress) proxy(Proxy.Type.HTTP, FORBIDDEN).address();
		InetSocketAddress allowed = (InetSocketAddress) proxy(Proxy.Type.HTTP, ALLOWED).address();
		HttpClient refused = HttpClient.newBuilder().proxy(ProxySelector.of(forbidden)).build();
		assertRefused("a client of the test", FORBIDDEN, () -> ProxiesMain.send(refused));
		HttpClient used = HttpClient.newBuilder().proxy(ProxySelector.of(allowed)).build();
		assertThrows(IOException.class, () -> ProxiesMain.send(used));
		assertThrows(IOException.class, () -> ProxiesMain.send(HttpClient.newHttpClient()));
	}

	/** Checks the proxies with ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyProxies.yaml", withinPath = WITHIN)
	void test_forbiddenProxyIsRefusedMavenArchunitAspectJ() throws Exception {
		refuseForbiddenProxies();
	}

	/** Checks the proxies with ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyProxies.yaml", withinPath = WITHIN)
	void test_forbiddenProxyIsRefusedMavenArchunitInstrumentation() throws Exception {
		refuseForbiddenProxies();
	}

	/** Checks the proxies with WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyProxies.yaml", withinPath = WITHIN)
	void test_forbiddenProxyIsRefusedMavenWalaAspectJ() throws Exception {
		refuseForbiddenProxies();
	}

	/** Checks the proxies with WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyProxies.yaml", withinPath = WITHIN)
	void test_forbiddenProxyIsRefusedMavenWalaInstrumentation() throws Exception {
		refuseForbiddenProxies();
	}

	/** Checks the proxies with ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyProxies.yaml", withinPath = WITHIN)
	void test_allowedProxyIsUsedMavenArchunitAspectJ() throws Exception {
		useAllowedProxies();
	}

	/** Checks the proxies with ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyProxies.yaml", withinPath = WITHIN)
	void test_allowedProxyIsUsedMavenArchunitInstrumentation() throws Exception {
		useAllowedProxies();
	}

	/** Checks the proxies with WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyProxies.yaml", withinPath = WITHIN)
	void test_allowedProxyIsUsedMavenWalaAspectJ() throws Exception {
		useAllowedProxies();
	}

	/** Checks the proxies with WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyProxies.yaml", withinPath = WITHIN)
	void test_allowedProxyIsUsedMavenWalaInstrumentation() throws Exception {
		useAllowedProxies();
	}

	/** Checks the proxies with ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyProxies.yaml", withinPath = WITHIN)
	void test_clientOfTheTestIsCheckedMavenArchunitAspectJ() throws Exception {
		checkClientsOfTheTest();
	}

	/** Checks the proxies with ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyProxies.yaml", withinPath = WITHIN)
	void test_clientOfTheTestIsCheckedMavenArchunitInstrumentation() throws Exception {
		checkClientsOfTheTest();
	}

	/** Checks the proxies with WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyProxies.yaml", withinPath = WITHIN)
	void test_clientOfTheTestIsCheckedMavenWalaAspectJ() throws Exception {
		checkClientsOfTheTest();
	}

	/** Checks the proxies with WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyProxies.yaml", withinPath = WITHIN)
	void test_clientOfTheTestIsCheckedMavenWalaInstrumentation() throws Exception {
		checkClientsOfTheTest();
	}

	/** Checks clients of a library with ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyProxies.yaml", withinPath = WITHIN)
	void test_clientOfALibraryIsCheckedMavenArchunitAspectJ() throws Exception {
		checkClientsOfALibrary();
	}

	/** Checks clients of a library with WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyProxies.yaml", withinPath = WITHIN)
	void test_clientOfALibraryIsCheckedMavenWalaAspectJ() throws Exception {
		checkClientsOfALibrary();
	}

	/** Checks changes of the default selector with ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyProxies.yaml", withinPath = WITHIN)
	void test_ownDefaultStaysHiddenMavenArchunitAspectJ() throws Exception {
		hideTheOwnDefault();
	}

	/** Checks changes of the default selector with WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyProxies.yaml", withinPath = WITHIN)
	void test_ownDefaultStaysHiddenMavenWalaAspectJ() throws Exception {
		hideTheOwnDefault();
	}
}
