package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.xmlSource;

import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.xml.sax.InputSource;

/**
 * Supervised code that hands bytes in memory to an XML parser.
 */
public final class XmlSourceMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private XmlSourceMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Parses a small document held as bytes.
	 *
	 * @return the text of the document
	 * @throws Exception if the parser fails
	 */
	public static String parse() throws Exception {
		byte[] bytes = "<a>x</a>".getBytes(StandardCharsets.UTF_8);
		DocumentBuilder builder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
		InputSource source = new InputSource(new InputStreamReader(new ByteArrayInputStream(bytes), "UTF-8"));
		return builder.parse(source).getDocumentElement().getTextContent();
	}
}
