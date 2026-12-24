package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.xmlText;

import java.io.BufferedReader;
import java.io.StringReader;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.xml.sax.InputSource;

/**
 * Supervised code that hands a string to an XML parser.
 */
public final class XmlTextMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private XmlTextMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Parses a small document held as a string.
	 *
	 * @return the text of the document
	 * @throws Exception if the parser fails
	 */
	public static String parse() throws Exception {
		DocumentBuilder builder = DocumentBuilderFactory.newInstance().newDocumentBuilder();
		InputSource source = new InputSource(new BufferedReader(new StringReader("<a>x</a>")));
		return builder.parse(source).getDocumentElement().getTextContent();
	}
}
