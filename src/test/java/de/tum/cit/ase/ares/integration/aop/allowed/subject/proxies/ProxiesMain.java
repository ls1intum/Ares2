package de.tum.cit.ase.ares.integration.aop.allowed.subject.proxies;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Student code that reaches a permitted address through proxies it chooses.
 */
public final class ProxiesMain {

	/** The permitted address, where nothing listens. */
	private static final URI TARGET = URI.create("http://127.0.0.1:47124/a");

	/** A way to reach the address. */
	@FunctionalInterface
	public interface Way {

		/**
		 * Goes it.
		 *
		 * @param proxies the proxies to choose
		 * @throws Exception if the address cannot be reached
		 */
		void go(List<Proxy> proxies) throws Exception;
	}

	/**
	 * A selector the student wrote.
	 */
	public static final class Own extends ProxySelector {

		/** The proxies it names. */
		private final List<Proxy> proxies;

		/**
		 * Creates it.
		 *
		 * @param proxies the proxies it names
		 */
		public Own(List<Proxy> proxies) {
			this.proxies = proxies;
		}

		/** Names the proxies for every address. */
		@Override
		public List<Proxy> select(URI uri) {
			return proxies;
		}

		/** Does nothing. */
		@Override
		public void connectFailed(URI uri, SocketAddress address, IOException failure) {
		}
	}

	/**
	 * Changes the default selector again and again.
	 *
	 * @param proxies the proxies each one names
	 */
	public static void changeTheDefaultOften(List<Proxy> proxies) {
		Consumer<ProxySelector> reference = ProxySelector::setDefault;
		for (int i = 0; i < 2000; i++) {
			ProxySelector.setDefault(new Own(proxies));
			reference.accept(new Own(proxies));
		}
	}

	/** A selector class with a method named like the one of the JDK. */
	private abstract static class Naming extends ProxySelector {

		/** What the method was given last. */
		private static ProxySelector given;

		/**
		 * Only keeps the selector.
		 *
		 * @param selector the selector
		 */
		public static void setDefault(ProxySelector selector) {
			given = selector;
		}
	}

	/**
	 * Whether a method named like the one of the JDK gets the very object.
	 *
	 * @param proxies the proxies the selector names
	 * @return whether it does through a reference
	 */
	public static boolean keepsItsOwnMethod(List<Proxy> proxies) {
		ProxySelector own = new Own(proxies);
		Consumer<ProxySelector> reference = Naming::setDefault;
		reference.accept(own);
		return Naming.given == own;
	}

	/** Not instantiable, as it only holds the student's calls. */
	private ProxiesMain() {
	}

	/**
	 * Names a proxy on this computer.
	 *
	 * @param type its type
	 * @param port its port
	 * @return the proxy
	 * @throws IOException never
	 */
	public static Proxy proxy(Proxy.Type type, int port) throws IOException {
		return new Proxy(type, new InetSocketAddress(InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 }), port));
	}

	/**
	 * Lists the ways through an HTTP proxy.
	 *
	 * @return the ways by name
	 */
	public static Map<String, Way> throughHttp() {
		Map<String, Way> ways = new LinkedHashMap<>();
		ways.put("a client with the selector of the JDK", proxies -> send(
				HttpClient.newBuilder().proxy(ProxySelector.of((InetSocketAddress) proxies.get(0).address())).build()));
		ways.put("a client with an own selector", proxies -> send(withOwn(proxies)));
		ways.put("a client that sends later", proxies -> sendLater(withOwn(proxies)));
		ways.put("a new client", proxies -> {
			ProxySelector.setDefault(new Own(proxies));
			send(HttpClient.newHttpClient());
		});
		ways.put("a new client by reference", proxies -> {
			ProxySelector.setDefault(new Own(proxies));
			Supplier<HttpClient> maker = HttpClient::newHttpClient;
			send(maker.get());
		});
		ways.put("a new client by a reference to its builder", proxies -> {
			ProxySelector.setDefault(new Own(proxies));
			Supplier<HttpClient> maker = HttpClient.newBuilder()::build;
			send(maker.get());
		});
		ways.put("a new client by a reference to any builder", proxies -> {
			ProxySelector.setDefault(new Own(proxies));
			Function<HttpClient.Builder, HttpClient> maker = HttpClient.Builder::build;
			send(maker.apply(HttpClient.newBuilder()));
		});
		ways.put("a selector chosen by reference", proxies -> {
			Function<ProxySelector, HttpClient.Builder> choice = HttpClient.newBuilder()::proxy;
			send(choice.apply(new Own(proxies)).build());
		});
		ways.put("a connection with a proxy",
				proxies -> TARGET.toURL().openConnection(proxies.get(0)).getInputStream().close());
		ways.put("a connection without a word about it", proxies -> {
			ProxySelector.setDefault(new Own(proxies));
			TARGET.toURL().openConnection().getInputStream().close();
		});
		ways.put("a stream", proxies -> {
			ProxySelector.setDefault(new Own(proxies));
			TARGET.toURL().openStream().close();
		});
		return ways;
	}

	/**
	 * Lists the ways through a SOCKS proxy.
	 *
	 * @return the ways by name
	 */
	public static Map<String, Way> throughSocks() {
		Map<String, Way> ways = new LinkedHashMap<>();
		ways.put("a socket with a proxy", proxies -> {
			try (Socket socket = new Socket(proxies.get(0))) {
				socket.connect(proxy(Proxy.Type.SOCKS, 47124).address());
			}
		});
		ways.put("a socket", ProxiesMain::openSocket);
		ways.put("a connection with a proxy",
				proxies -> TARGET.toURL().openConnection(proxies.get(0)).getInputStream().close());
		return ways;
	}

	/**
	 * Builds a client with an own selector.
	 *
	 * @param proxies the proxies it names
	 * @return the client
	 */
	public static HttpClient withOwn(List<Proxy> proxies) {
		return HttpClient.newBuilder().proxy(new Own(proxies)).build();
	}

	/**
	 * Whether a client still knows the selector it was given.
	 *
	 * @return {@code true} if it does
	 */
	public static boolean keepsItsSelector() {
		Own own = new Own(List.of());
		HttpClient client = HttpClient.newBuilder().proxy(own).build();
		Supplier<Optional<ProxySelector>> reference = client::proxy;
		return client.proxy().orElseThrow() == own && reference.get().orElseThrow() == own;
	}

	/**
	 * Connects a socket to the permitted address while the default selector names
	 * the proxies.
	 *
	 * @param proxies the proxies it names
	 * @throws IOException since nothing listens
	 */
	public static void openSocket(List<Proxy> proxies) throws IOException {
		ProxySelector.setDefault(new Own(proxies));
		new Socket(InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 }), 47124).close();
	}

	/**
	 * Prepares a connection without a proxy to an address the policy allows only to
	 * connect to.
	 *
	 * @throws IOException if it cannot be prepared
	 */
	public static void prepareDirectConnection() throws IOException {
		URI.create("http://127.0.0.1:47125/a").toURL().openConnection(Proxy.NO_PROXY);
	}

	/**
	 * Asks the default selector itself, without connecting.
	 *
	 * @param proxies the proxies it names
	 * @return its answer
	 */
	public static List<Proxy> ask(List<Proxy> proxies) {
		ProxySelector.setDefault(new Own(proxies));
		return ProxySelector.getDefault().select(TARGET);
	}

	/**
	 * Asks the default selector on a thread of the JDK, without connecting.
	 *
	 * @param proxies the proxies it names
	 * @return its answer
	 */
	public static List<Proxy> askOnAnotherThread(List<Proxy> proxies) {
		ProxySelector.setDefault(new Own(proxies));
		ProxySelector selector = ProxySelector.getDefault();
		return CompletableFuture.supplyAsync(() -> selector.select(TARGET)).join();
	}

	/**
	 * Sends a request.
	 *
	 * @param client the client
	 * @throws Exception if there is no answer
	 */
	public static void send(HttpClient client) throws Exception {
		client.send(HttpRequest.newBuilder(TARGET).build(), BodyHandlers.discarding());
	}

	/**
	 * Sends a request on a thread of the client.
	 *
	 * @param client the client
	 * @throws Exception if there is no answer
	 */
	private static void sendLater(HttpClient client) throws Exception {
		try {
			client.sendAsync(HttpRequest.newBuilder(TARGET).build(), BodyHandlers.discarding()).get();
		} catch (ExecutionException failure) {
			throw (Exception) failure.getCause();
		}
	}
}
