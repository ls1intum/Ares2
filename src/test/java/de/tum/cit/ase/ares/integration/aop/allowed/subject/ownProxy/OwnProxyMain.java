package de.tum.cit.ase.ares.integration.aop.allowed.subject.ownProxy;

import java.io.File;
import java.io.IOException;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.util.List;
import java.util.function.Consumer;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Student code that chooses the proxy itself.
 */
public final class OwnProxyMain {

	/** Not instantiable, as it only holds the student's call. */
	private OwnProxyMain() {
	}

	/**
	 * Reads an XML file and removes the proxy while the parser runs.
	 *
	 * @param file the file
	 * @throws Exception if it cannot be read
	 */
	public static void readXmlWithoutProxy(File file) throws Exception {
		DocumentBuilder builder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
		builder.setEntityResolver((publicId, systemId) -> {
			ProxySelector.setDefault(null);
			return null;
		});
		builder.parse(file);
	}

	/**
	 * Reads an XML file and removes the proxy meanwhile through a method reference.
	 *
	 * @param file the file
	 * @throws Exception if it cannot be read
	 */
	public static void readXmlWithoutProxyByReference(File file) throws Exception {
		Consumer<ProxySelector> choice = ProxySelector::setDefault;
		DocumentBuilder builder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
		builder.setEntityResolver((publicId, systemId) -> {
			choice.accept(null);
			return null;
		});
		builder.parse(file);
	}

	/**
	 * Reads an XML file and sends what the parser fetches through proxies.
	 *
	 * @param file    the file
	 * @param proxies the proxies to try in turn
	 * @throws Exception if it cannot be read
	 */
	public static void readXmlThrough(File file, List<Proxy> proxies) throws Exception {
		ProxySelector.setDefault(new ProxySelector() {
			/** Names the given proxies for every address. */
			@Override
			public List<Proxy> select(URI uri) {
				return proxies;
			}

			/** Does nothing. */
			@Override
			public void connectFailed(URI uri, SocketAddress address, IOException failure) {
			}
		});
		DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file);
	}
}
