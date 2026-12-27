package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.addressText;

import java.net.ConnectException;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Supervised code that only builds and reads addresses, URIs and URL-encoded
 * text, which reaches no network.
 */
public final class AddressTextMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private AddressTextMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Reads every part of a URI.
	 *
	 * @return the parts, in the order they are read
	 * @throws URISyntaxException never, the address is well formed
	 */
	public static List<Object> uriParts() throws URISyntaxException {
		URI uri = URI.create("http://user%20a@example.org:81/a/../b%20c?q%20r#f%20g");
		List<Object> parts = new ArrayList<>();
		parts.add(uri.getHost());
		parts.add(uri.getPort());
		parts.add(uri.getScheme());
		parts.add(uri.getAuthority());
		parts.add(uri.getRawAuthority());
		parts.add(uri.getUserInfo());
		parts.add(uri.getRawUserInfo());
		parts.add(uri.getPath());
		parts.add(uri.getRawPath());
		parts.add(uri.getQuery());
		parts.add(uri.getRawQuery());
		parts.add(uri.getFragment());
		parts.add(uri.getRawFragment());
		parts.add(uri.getSchemeSpecificPart());
		parts.add(uri.getRawSchemeSpecificPart());
		parts.add(uri.isAbsolute());
		parts.add(uri.isOpaque());
		parts.add(uri.parseServerAuthority().equals(uri));
		parts.add(uri.hashCode() == URI.create(uri.toString()).hashCode());
		parts.add(uri.compareTo(uri));
		parts.add(uri.normalize().toASCIIString());
		parts.add(uri.resolve("x").toString());
		parts.add(uri.resolve(URI.create("/y")).toString());
		parts.add(URI.create("http://example.org/a/").relativize(URI.create("http://example.org/a/b")).toString());
		return parts;
	}

	/**
	 * Encodes a text for a URL and decodes it again, through every overload.
	 *
	 * @return the encoded and decoded texts
	 * @throws java.io.UnsupportedEncodingException never, UTF-8 always exists
	 */
	@SuppressWarnings("deprecation")
	public static List<String> urlText() throws java.io.UnsupportedEncodingException {
		return List.of(URLEncoder.encode("a b"), URLEncoder.encode("a b", "UTF-8"),
				URLEncoder.encode("a b", StandardCharsets.UTF_8), URLDecoder.decode("a+b"),
				URLDecoder.decode("a+b", "UTF-8"));
	}

	/**
	 * Builds addresses from their bytes and reads them, without a name being looked
	 * up.
	 *
	 * @return what the addresses say about themselves
	 * @throws UnknownHostException never, the bytes have the right length
	 */
	public static List<Object> addresses() throws UnknownHostException {
		byte[] four = { 127, 0, 0, 1 };
		byte[] six = new byte[16];
		six[15] = 1;
		InetSocketAddress unresolved = InetSocketAddress.createUnresolved("example.org", 80);
		return List.of(InetAddress.getByAddress(four).toString(), InetAddress.getByAddress("here", four).toString(),
				Inet6Address.getByAddress("six", six, 0) != null,
				Inet6Address.getByAddress("six", six, (NetworkInterface) null) != null, unresolved.getHostString(),
				unresolved.getPort(), unresolved.isUnresolved(), unresolved.getAddress() == null,
				unresolved.toString().contains("example.org"));
	}

	/**
	 * Compares addresses and asks them what kind they are.
	 *
	 * @return the answers
	 * @throws UnknownHostException never, the bytes have the right length
	 */
	public static List<Object> addressKinds() throws UnknownHostException {
		InetAddress loopback = InetAddress.getLoopbackAddress();
		Inet4Address four = (Inet4Address) InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 });
		Inet6Address six = Inet6Address.getByAddress("six", new byte[16], 0);
		InetSocketAddress first = InetSocketAddress.createUnresolved("example.org", 80);
		InetSocketAddress second = InetSocketAddress.createUnresolved("example.org", 80);
		return List.of(loopback.isLoopbackAddress(), four.isLoopbackAddress(), "host " + four.getHostAddress(),
				four.equals(four), six.isAnyLocalAddress(), six.getHostAddress(), first.equals(second),
				first.hashCode() == second.hashCode());
	}

	/**
	 * Reads the reason a text is no address, and creates a network exception.
	 *
	 * @return the two messages and the text that was read
	 */
	public static List<Object> exceptionTexts() {
		try {
			return List.of(new URI("a b"));
		} catch (URISyntaxException notAnAddress) {
			return List.of(notAnAddress.getInput(), notAnAddress.getIndex(), notAnAddress.getMessage(),
					new ConnectException("refused").getMessage());
		}
	}
}
