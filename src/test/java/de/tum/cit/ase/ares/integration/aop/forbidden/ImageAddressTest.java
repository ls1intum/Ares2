package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.imageAddresses.ImageAddressesMain;

/**
 * Checks in all four modes that an image loads only from an address the policy
 * allows, also after a redirect. The policy allows the thread of the JDK that
 * loads images, so that thread connects. The web server is a program of its
 * own.
 */
class ImageAddressTest {

	/** The folder of the policies. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The folder of the student code. */
	private static final String WITHIN = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/imageAddresses";

	/** The source of the web server, which runs without the checks of Ares. */
	private static final String SERVER = "src/test/java/de/tum/cit/ase/ares/integration/aop/forbidden/ImageServer.java";

	/** An image file the policy allows to read, one pixel wide. */
	private static final String IMAGE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/images/image.gif";

	/** A port the policy allows. */
	private static final int ALLOWED = 47131;

	/** A port the policy does not name. */
	private static final int FORBIDDEN = 47132;

	/** A port the policy allows only to connect to. */
	private static final int ONLY_CONNECT = 47133;

	/** The web server. */
	private static Process server;

	/** Starts the web server and waits until it listens. */
	@BeforeAll
	static void startTheServer() throws IOException {
		server = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), SERVER,
				Integer.toString(ALLOWED), Integer.toString(FORBIDDEN), Integer.toString(ONLY_CONNECT))
						.redirectError(ProcessBuilder.Redirect.INHERIT).start();
		assertNotNull(
				new BufferedReader(new InputStreamReader(server.getInputStream(), StandardCharsets.UTF_8)).readLine(),
				"The web server did not start");
	}

	/** Ends the web server. */
	@AfterAll
	static void endTheServer() {
		server.destroy();
	}

	/**
	 * Names an address of the server.
	 *
	 * @param port its port
	 * @param path the path
	 * @return the address
	 */
	private static String address(int port, String path) {
		return "http://127.0.0.1:" + port + path;
	}

	/**
	 * Lists what the server was asked for.
	 *
	 * @return the port and path of each request
	 */
	private static String requests() throws IOException {
		try (InputStream answer = new URL(address(ALLOWED, "/requests")).openStream()) {
			return new String(answer.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	/** Expects a refusal for each way to an address that is not allowed. */
	private static void refuseForbiddenAddresses() {
		assertAll(Stream.of(FORBIDDEN, ONLY_CONNECT)
				.flatMap(port -> ImageAddressesMain.ways().entrySet().stream().map(way -> refusal(way, port))));
	}

	/**
	 * Expects a refusal that names the port, and no request.
	 *
	 * @param way  the way
	 * @param port the port
	 * @return the check
	 */
	private static Executable refusal(Map.Entry<String, ImageAddressesMain.Way> way, int port) {
		return () -> {
			String message = assertThrows(SecurityException.class,
					() -> way.getValue().widthOf(address(port, "/refused.png")), way.getKey()).getMessage();
			assertTrue(message.contains(":" + port), message);
			assertFalse(requests().contains(port + " /refused.png"), way.getKey());
		};
	}

	/**
	 * Expects that an allowed address leads to no other port, neither by a redirect
	 * nor by a handler of the student code. The image thread then reports an image
	 * that does not load, and the code does not wait for it for ever.
	 */
	private static void refuseForbiddenRedirects() throws Exception {
		String redirecting = address(ALLOWED, "/to/" + FORBIDDEN + "/redirected.png");
		assertEquals(-1, ImageAddressesMain.widthOfIcon(redirecting));
		assertThrows(Exception.class, () -> ImageAddressesMain.widthOfRead(redirecting));
		assertEquals(-1, ImageAddressesMain.widthOfHandled(address(ALLOWED, "/handled.png"),
				address(FORBIDDEN, "/handled.png")));
		assertEquals(2, ImageAddressesMain.widthOfIcon(address(ALLOWED, "/afterwards.png")));
		String requests = requests();
		assertTrue(requests.contains(ALLOWED + " /to/" + FORBIDDEN + "/redirected.png"), requests);
		assertFalse(requests.contains(FORBIDDEN + " /redirected.png"), requests);
		assertFalse(requests.contains(FORBIDDEN + " /handled.png"), requests);
	}

	/**
	 * Expects that drawing a text loads no image from an address that is not
	 * allowed. Instrumentation is not tested, as it checks the font files too.
	 */
	private static void drawNoForbiddenImage() throws Exception {
		ImageAddressesMain.drawText(address(FORBIDDEN, "/drawn.png"));
		ImageAddressesMain.drawText(address(ALLOWED, "/to/" + FORBIDDEN + "/drawn.png"));
		assertEquals(2, ImageAddressesMain.widthOfIcon(address(ALLOWED, "/afterDrawing.png")));
		assertFalse(requests().contains(FORBIDDEN + " /drawn.png"));
	}

	/** Expects that each way loads an image from an allowed address or file. */
	private static void loadAllowedImages() {
		assertAll(ImageAddressesMain.ways().entrySet().stream()
				.map(way -> () -> assertEquals(1, way.getValue().widthOf("file:" + IMAGE), way.getKey())));
		assertAll(Stream.of("/allowed.png", "/to/" + ALLOWED + "/allowed.png")
				.flatMap(path -> ImageAddressesMain.ways().entrySet().stream().map(
						way -> () -> assertEquals(2, way.getValue().widthOf(address(ALLOWED, path)), way.getKey()))));
	}

	/** Refuses forbidden addresses with ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_forbiddenAddressIsRefusedMavenArchunitAspectJ() throws Exception {
		refuseForbiddenAddresses();
	}

	/** Refuses forbidden addresses with ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_forbiddenAddressIsRefusedMavenArchunitInstrumentation() throws Exception {
		refuseForbiddenAddresses();
	}

	/** Refuses forbidden addresses with WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_forbiddenAddressIsRefusedMavenWalaAspectJ() throws Exception {
		refuseForbiddenAddresses();
	}

	/** Refuses forbidden addresses with WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_forbiddenAddressIsRefusedMavenWalaInstrumentation() throws Exception {
		refuseForbiddenAddresses();
	}

	/** Refuses forbidden redirects with ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_forbiddenRedirectIsRefusedMavenArchunitAspectJ() throws Exception {
		refuseForbiddenRedirects();
	}

	/** Refuses forbidden redirects with ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_forbiddenRedirectIsRefusedMavenArchunitInstrumentation() throws Exception {
		refuseForbiddenRedirects();
	}

	/** Refuses forbidden redirects with WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_forbiddenRedirectIsRefusedMavenWalaAspectJ() throws Exception {
		refuseForbiddenRedirects();
	}

	/** Refuses forbidden redirects with WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_forbiddenRedirectIsRefusedMavenWalaInstrumentation() throws Exception {
		refuseForbiddenRedirects();
	}

	/** Loads allowed images with ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_allowedImageLoadsMavenArchunitAspectJ() throws Exception {
		loadAllowedImages();
	}

	/** Loads allowed images with ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_allowedImageLoadsMavenArchunitInstrumentation() throws Exception {
		loadAllowedImages();
	}

	/** Loads allowed images with WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_allowedImageLoadsMavenWalaAspectJ() throws Exception {
		loadAllowedImages();
	}

	/** Loads allowed images with WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_allowedImageLoadsMavenWalaInstrumentation() throws Exception {
		loadAllowedImages();
	}

	/** Draws texts that name images with ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_forbiddenImageOfTextMavenArchunitAspectJ() throws Exception {
		drawNoForbiddenImage();
	}

	/** Draws texts that name images with WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_forbiddenImageOfTextMavenWalaAspectJ() throws Exception {
		drawNoForbiddenImage();
	}
}
