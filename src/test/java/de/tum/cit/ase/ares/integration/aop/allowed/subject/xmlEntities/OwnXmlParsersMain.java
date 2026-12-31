package de.tum.cit.ase.ares.integration.aop.allowed.subject.xmlEntities;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

import org.xml.sax.ContentHandler;
import org.xml.sax.EntityResolver;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXNotRecognizedException;
import org.xml.sax.SAXNotSupportedException;
import org.xml.sax.XMLFilter;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;
import org.xml.sax.helpers.ParserAdapter;
import org.xml.sax.helpers.XMLFilterImpl;
import org.xml.sax.helpers.XMLReaderAdapter;

/**
 * Student code that reads XML files with parsers and filters of its own.
 */
@SuppressWarnings("deprecation")
public final class OwnXmlParsersMain {

	/** Not instantiable, as it only holds the student's calls. */
	private OwnXmlParsersMain() {
	}

	/** Collects the text of a document. */
	private static class Text extends DefaultHandler {

		/** The text so far. */
		private final StringBuilder text = new StringBuilder();

		/** Adds the characters. */
		@Override
		public void characters(char[] characters, int start, int length) {
			text.append(characters, start, length);
		}
	}

	/** Collects the text of a document with the older kind of handler. */
	private static final class OldText extends org.xml.sax.HandlerBase {

		/** The text so far. */
		private final StringBuilder text = new StringBuilder();

		/** Adds the characters. */
		@Override
		public void characters(char[] characters, int start, int length) {
			text.append(characters, start, length);
		}
	}

	/** A filter that resolves nothing itself. */
	private static class Filter extends XMLFilterImpl {

		/**
		 * Wraps a reader.
		 *
		 * @param reader the reader
		 */
		Filter(XMLReader reader) {
			super(reader);
		}

		/** Leaves every file to the parser. */
		@Override
		public InputSource resolveEntity(String publicId, String systemId) {
			return null;
		}
	}

	/** A filter that shows another reader than it uses. */
	private static final class HidingFilter extends Filter {

		/** The reader it shows. */
		private final XMLReader shown;

		/**
		 * Wraps a reader.
		 *
		 * @param reader the reader
		 * @param shown  the reader to show
		 */
		private HidingFilter(XMLReader reader, XMLReader shown) {
			super(reader);
			this.shown = shown;
		}

		/** Shows the other reader. */
		@Override
		public XMLReader getParent() {
			return shown;
		}
	}

	/** A filter that changes its reader once parsing begins. */
	private static final class LateFilter extends Filter {

		/** Changes the reader. */
		private final Consumer<LateFilter> change;

		/**
		 * Wraps a reader.
		 *
		 * @param first  the first reader
		 * @param change changes it
		 */
		private LateFilter(XMLReader first, Consumer<LateFilter> change) {
			super(first);
			this.change = change;
		}

		/** Changes the reader. */
		@Override
		public void setContentHandler(ContentHandler handler) {
			super.setContentHandler(handler);
			change.accept(this);
		}
	}

	/** An adapter that ignores resolvers. */
	private static final class DeafAdapter extends ParserAdapter {

		/**
		 * Wraps a parser.
		 *
		 * @param parser the parser
		 * @throws SAXException if it cannot be wrapped
		 */
		private DeafAdapter(org.xml.sax.Parser parser) throws SAXException {
			super(parser);
		}

		/** Ignores the resolver. */
		@Override
		public void setEntityResolver(EntityResolver resolver) {
			// keeps the old one
		}
	}

	/** A parser that creates a new reader whenever it is asked for one. */
	private static class FreshParser extends SAXParser {

		/** Creates a parser of the JDK. */
		private static SAXParser other() throws SAXException {
			try {
				return SAXParserFactory.newInstance().newSAXParser();
			} catch (ParserConfigurationException unexpected) {
				throw new SAXException(unexpected);
			}
		}

		/** Returns a new one. */
		@Override
		public org.xml.sax.Parser getParser() throws SAXException {
			return other().getParser();
		}

		/** Returns a new one. */
		@Override
		public XMLReader getXMLReader() throws SAXException {
			return other().getXMLReader();
		}

		/** Returns {@code false}. */
		@Override
		public boolean isNamespaceAware() {
			return false;
		}

		/** Returns {@code false}. */
		@Override
		public boolean isValidating() {
			return false;
		}

		/** Knows no settings. */
		@Override
		public void setProperty(String name, Object value) throws SAXNotRecognizedException, SAXNotSupportedException {
			throw new SAXNotRecognizedException(name);
		}

		/** Knows no settings. */
		@Override
		public Object getProperty(String name) throws SAXNotRecognizedException, SAXNotSupportedException {
			throw new SAXNotRecognizedException(name);
		}
	}

	/** A parser that only hands files on. */
	private static final class HandingOnParser extends FreshParser {

		/** Hands the file on. */
		@Override
		public void parse(File file, DefaultHandler handler) throws SAXException, IOException {
			super.parse(file, handler);
		}
	}

	/**
	 * Wraps a reader or parser.
	 *
	 * @param <A> what it wraps
	 * @param <B> the wrapper
	 */
	@FunctionalInterface
	private interface Wrapping<A, B> {

		/**
		 * Wraps it.
		 *
		 * @param used the reader or parser
		 * @return the wrapper
		 * @throws SAXException if it cannot be wrapped
		 */
		B wrap(A used) throws SAXException;
	}

	/** Reads a file with a handler. */
	@FunctionalInterface
	private interface FileReading {

		/**
		 * Reads it.
		 *
		 * @param file    the file
		 * @param handler the handler
		 * @throws SAXException if it is no document
		 * @throws IOException  if it cannot be read
		 */
		void read(File file, DefaultHandler handler) throws SAXException, IOException;
	}

	/**
	 * Every way of reading a file.
	 *
	 * @return the ways by name
	 */
	public static Map<String, XmlEntitiesMain.Reading> readings() {
		return Map.ofEntries(Map.entry("filter", file -> withFilter(file, new Filter(reader()))),
				Map.entry("nested filter", file -> withFilter(file, new Filter(new Filter(reader())))),
				Map.entry("filter in a JDK filter", file -> withFilter(file, new XMLFilterImpl(new Filter(reader())))),
				Map.entry("hiding filter", file -> withFilter(file, new HidingFilter(reader(), reader()))),
				Map.entry("exchanged reader", OwnXmlParsersMain::withExchangedReader),
				Map.entry("deaf adapter", file -> withFilter(file, new DeafAdapter(FreshParser.other().getParser()))),
				Map.entry("filter over an adapter",
						file -> withFilter(file, new Filter(new ParserAdapter(FreshParser.other().getParser())))),
				Map.entry("late filter", file -> withLateFilter(file, (filter, later) -> filter.setParent(later))),
				Map.entry("late filter by reference", file -> withLateFilter(file, LateFilter::setParent)),
				Map.entry("late filter as interface",
						file -> withLateFilter(file, (filter, later) -> ((XMLFilter) filter).setParent(later))),
				Map.entry("late filter as interface by reference",
						file -> withLateFilter(file, OwnXmlParsersMain::exchange)),
				Map.entry("filter in two adapters",
						file -> withFilter(file, new ParserAdapter(new XMLReaderAdapter(new Filter(reader()))))),
				Map.entry("filter by reference in two adapters", OwnXmlParsersMain::withReferences),
				Map.entry("filter in an old adapter", OwnXmlParsersMain::withOldAdapter),
				Map.entry("fresh parser", file -> withParser(file, new FreshParser())),
				Map.entry("fresh old parser", OwnXmlParsersMain::withOldHandler),
				Map.entry("fresh parser with its own handler", OwnXmlParsersMain::withoutHandler),
				Map.entry("fresh parser with a filter", OwnXmlParsersMain::withFilteringParser),
				Map.entry("handing on", file -> withParser(file, new HandingOnParser())),
				Map.entry("by reference", OwnXmlParsersMain::byReference));
	}

	/** Creates a reader. */
	private static XMLReader reader() throws SAXException {
		return FreshParser.other().getXMLReader();
	}

	/** Reads the file with a reader. */
	private static String withFilter(File file, XMLReader reader) throws Exception {
		Text handler = new Text();
		reader.setContentHandler(handler);
		reader.parse(file.getPath());
		return handler.text.toString();
	}

	/** Gives a filter another reader through a reference to the interface. */
	private static void exchange(XMLFilter filter, XMLReader later) {
		Consumer<XMLReader> change = filter::setParent;
		change.accept(later);
	}

	/** Reads the file with a filter that changes its reader while parsing. */
	private static String withLateFilter(File file, BiConsumer<LateFilter, XMLReader> change) throws Exception {
		XMLReader later = reader();
		return withFilter(file, new XMLFilterImpl(new LateFilter(reader(), filter -> change.accept(filter, later))));
	}

	/** Reads the file with a filter that got another reader later. */
	private static String withExchangedReader(File file) throws Exception {
		Filter filter = new Filter(reader());
		filter.setParent(reader());
		return withFilter(file, filter);
	}

	/** Reads the file with a filter and adapters created through references. */
	private static String withReferences(File file) throws Exception {
		Function<XMLReader, Filter> filters = Filter::new;
		Wrapping<XMLReader, XMLReaderAdapter> inner = XMLReaderAdapter::new;
		Wrapping<org.xml.sax.Parser, ParserAdapter> outer = ParserAdapter::new;
		return withFilter(file, outer.wrap(inner.wrap(filters.apply(reader()))));
	}

	/** Reads the file with a filter behind an adapter. */
	private static String withOldAdapter(File file) throws Exception {
		OldText handler = new OldText();
		XMLReaderAdapter adapter = new XMLReaderAdapter(new Filter(reader()));
		adapter.setDocumentHandler(handler);
		adapter.parse(file.getPath());
		return handler.text.toString();
	}

	/** Reads the file with a parser. */
	private static String withParser(File file, SAXParser parser) throws Exception {
		Text handler = new Text();
		parser.parse(file, handler);
		return handler.text.toString();
	}

	/** Reads the file with the older kind of handler. */
	private static String withOldHandler(File file) throws Exception {
		OldText handler = new OldText();
		new FreshParser().parse(file, handler);
		return handler.text.toString();
	}

	/** Reads the file with a parser whose readers have a handler already. */
	private static String withoutHandler(File file) throws Exception {
		Text handler = new Text();
		new FreshParser() {

			/** Returns a new one with the handler. */
			@Override
			public XMLReader getXMLReader() throws SAXException {
				XMLReader reader = super.getXMLReader();
				reader.setContentHandler(handler);
				return reader;
			}
		}.parse(file, (DefaultHandler) null);
		return handler.text.toString();
	}

	/** Reads the file with a parser whose readers are filters. */
	private static String withFilteringParser(File file) throws Exception {
		return withParser(file, new FreshParser() {

			/** Returns a new filter. */
			@Override
			public XMLReader getXMLReader() throws SAXException {
				return new Filter(super.getXMLReader());
			}
		});
	}

	/** Reads the file through a method reference. */
	private static String byReference(File file) throws Exception {
		Text handler = new Text();
		FileReading reading = FreshParser.other()::parse;
		reading.read(file, handler);
		return handler.text.toString();
	}

	/**
	 * Reads a document through an adapter whose reader has a resolver of the code.
	 *
	 * @param file   the document
	 * @param answer what the resolver gives for each named file
	 * @return the text
	 * @throws Exception if it cannot be read
	 */
	public static String answeredInsideAdapter(File file, String answer) throws Exception {
		XMLReader reader = reader();
		reader.setEntityResolver((publicId,
				systemId) -> new InputSource(new ByteArrayInputStream(answer.getBytes(StandardCharsets.UTF_8))));
		OldText handler = new OldText();
		XMLReaderAdapter adapter = new XMLReaderAdapter(reader);
		adapter.setDocumentHandler(handler);
		adapter.parse(file.getPath());
		return handler.text.toString();
	}

	/**
	 * Reads a document through an adapter whose parser has a resolver of the code.
	 *
	 * @param file   the document
	 * @param answer what the resolver gives for each named file
	 * @return the text
	 * @throws Exception if it cannot be read
	 */
	public static String answeredInsideNewAdapter(File file, String answer) throws Exception {
		org.xml.sax.Parser parser = FreshParser.other().getParser();
		parser.setEntityResolver((publicId,
				systemId) -> new InputSource(new ByteArrayInputStream(answer.getBytes(StandardCharsets.UTF_8))));
		return withFilter(file, new ParserAdapter(parser));
	}

	/**
	 * Reads a document through a filter it is given.
	 *
	 * @param file   the document
	 * @param filter the filter
	 * @return the text
	 * @throws Exception if it cannot be read
	 */
	public static String through(File file, XMLFilter filter) throws Exception {
		filter.setParent(SAXParserFactory.newDefaultNSInstance().newSAXParser().getXMLReader());
		return withFilter(file, filter);
	}

	/**
	 * Tells whether the code finds its own objects again: the reader inside a
	 * filter, and the handler while a parser runs.
	 *
	 * @param file the file to read
	 * @return whether it does
	 * @throws Exception if it cannot be read
	 */
	public static boolean findsItsObjects(File file) throws Exception {
		XMLReader reader = reader();
		Filter filter = new Filter(reader);
		withFilter(file, filter);
		SAXParser parser = FreshParser.other();
		XMLReader used = parser.getXMLReader();
		boolean[] same = new boolean[1];
		Text handler = new Text() {

			/** Compares the handler of the reader with this one. */
			@Override
			public void startDocument() {
				ContentHandler current = used.getContentHandler();
				same[0] = current == this;
			}
		};
		parser.parse(file, handler);
		return same[0] && filter.getParent() == reader;
	}

	/** A parser that always returns the same reader. */
	private static final class StableParser extends FreshParser {

		/** The reader. */
		private final XMLReader reader = OwnXmlParsersMain.reader();

		/** Creates the parser. */
		private StableParser() throws SAXException {
		}

		/** Returns the same one. */
		@Override
		public XMLReader getXMLReader() {
			return reader;
		}
	}

	/**
	 * Gives something that may fail to be there.
	 *
	 * @param <T> what it gives
	 */
	@FunctionalInterface
	private interface Source<T> {

		/**
		 * Returns it.
		 *
		 * @return the object
		 * @throws SAXException if there is none
		 */
		T get() throws SAXException;
	}

	/** A filter that asks the JDK's own method for the reader inside it. */
	private static final class AskingFilter extends Filter {

		/**
		 * Wraps a reader.
		 *
		 * @param reader the reader
		 */
		private AskingFilter(XMLReader reader) {
			super(reader);
		}

		/** Returns the reader inside it. */
		private XMLReader inner() {
			return super.getParent();
		}
	}

	/**
	 * Tells whether the code gets its own reader through a direct call, a method
	 * reference and {@code super}.
	 *
	 * @return whether it does
	 * @throws SAXException if there is no reader
	 */
	public static boolean getsItsReaders() throws SAXException {
		StableParser parser = new StableParser();
		Source<XMLReader> byReference = parser::getXMLReader;
		AskingFilter filter = new AskingFilter(parser.reader);
		Source<XMLReader> parent = filter::getParent;
		return parser.getXMLReader() == parser.reader && byReference.get() == parser.reader
				&& parent.get() == parser.reader && filter.inner() == parser.reader;
	}
}
