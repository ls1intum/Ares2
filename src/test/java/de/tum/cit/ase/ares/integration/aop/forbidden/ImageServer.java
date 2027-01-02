package de.tum.cit.ase.ares.integration.aop.forbidden;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import javax.imageio.ImageIO;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A web server that runs as a program of its own beside
 * {@link ImageAddressTest} and answers every request with an image.
 */
final class ImageServer {

	/** The port and path of each request. */
	private static final Queue<String> REQUESTS = new ConcurrentLinkedQueue<>();

	/** Not instantiable, as it is only a program. */
	private ImageServer() {
	}

	/**
	 * Listens on some ports until the test ends, and says so.
	 *
	 * @param ports the ports
	 * @throws IOException if a port is taken
	 */
	public static void main(String[] ports) throws IOException {
		for (String port : ports) {
			HttpServer server = HttpServer
					.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), Integer.parseInt(port)), 0);
			server.createContext("/", ImageServer::answer);
			server.start();
		}
		System.out.println("listening");
		while (System.in.read() >= 0) {
			Thread.onSpinWait();
		}
		System.exit(0);
	}

	/**
	 * Answers one request. {@code /requests} lists the requests so far, and
	 * {@code /to/port/path} leads to that port and path.
	 *
	 * @param exchange the request
	 * @throws IOException if the other side is gone
	 */
	private static void answer(HttpExchange exchange) throws IOException {
		String path = exchange.getRequestURI().getPath();
		List<String> parts = List.of(path.split("/", 4));
		if ("/requests".equals(path)) {
			send(exchange, "text/plain", String.join("\n", REQUESTS).getBytes());
			return;
		}
		REQUESTS.add(exchange.getLocalAddress().getPort() + " " + path);
		if ("to".equals(parts.get(1))) {
			exchange.getResponseHeaders().add("Location", "http://127.0.0.1:" + parts.get(2) + "/" + parts.get(3));
			exchange.sendResponseHeaders(302, -1);
			exchange.close();
			return;
		}
		ByteArrayOutputStream image = new ByteArrayOutputStream();
		ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", image);
		send(exchange, "image/png", image.toByteArray());
	}

	/**
	 * Sends an answer.
	 *
	 * @param exchange the request
	 * @param type     the kind of the answer
	 * @param answer   the answer
	 * @throws IOException if the other side is gone
	 */
	private static void send(HttpExchange exchange, String type, byte[] answer) throws IOException {
		exchange.getResponseHeaders().add("Content-Type", type);
		exchange.sendResponseHeaders(200, answer.length == 0 ? -1 : answer.length);
		exchange.getResponseBody().write(answer);
		exchange.close();
	}
}
