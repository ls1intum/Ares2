package de.tum.cit.ase.ares.integration.aop.allowed.subject.xmlEntities;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

import org.xml.sax.EntityResolver;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXNotRecognizedException;
import org.xml.sax.SAXNotSupportedException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.DefaultHandler2;
import org.xml.sax.helpers.DefaultHandler;
import org.xml.sax.helpers.XMLFilterImpl;
import org.xml.sax.helpers.XMLReaderAdapter;

/**
 * Student code that reads XML files in every way a parser can be handed one.
 */
public final class XmlEntitiesMain {

	/** Not instantiable, as it only holds the student's calls. */
	private XmlEntitiesMain() {
	}

	/** Reads one XML file. */
	@FunctionalInterface
	public interface Reading {

		/**
		 * Reads the file.
		 *
		 * @param file the file
		 * @return its text
		 * @throws Exception if it cannot be read
		 */
		String read(File file) throws Exception;
	}

	/** Collects the text of a document. */
	private static class Text extends DefaultHandler {

		/** The text so far. */
		protected final StringBuilder text = new StringBuilder();

		/** Adds the characters. */
		@Override
		public void characters(char[] characters, int start, int length) {
			text.append(characters, start, length);
		}
	}

	/** Collects the text of a document as a handler that can resolve entities. */
	private static final class ExtendedText extends DefaultHandler2 {

		/** The text so far. */
		private final StringBuilder text = new StringBuilder();

		/** Adds the characters. */
		@Override
		public void characters(char[] characters, int start, int length) {
			text.append(characters, start, length);
		}
	}

	/** Collects the text of a document with the older kind of handler. */
	@SuppressWarnings("deprecation")
	private static final class OldText extends org.xml.sax.HandlerBase {

		/** The text so far. */
		private final StringBuilder text = new StringBuilder();

		/** Adds the characters. */
		@Override
		public void characters(char[] characters, int start, int length) {
			text.append(characters, start, length);
		}
	}

	/** A parser that lets another one do the work. */
	@SuppressWarnings("deprecation")
	private static final class OwnParser extends SAXParser {

		/** The other parser. */
		private final SAXParser other;

		/**
		 * Wraps a parser.
		 *
		 * @param other the parser
		 */
		private OwnParser(SAXParser other) {
			this.other = other;
		}

		/** Returns the other one's. */
		@Override
		public org.xml.sax.Parser getParser() throws SAXException {
			return other.getParser();
		}

		/** Returns the other one's. */
		@Override
		public XMLReader getXMLReader() throws SAXException {
			return other.getXMLReader();
		}

		/** Does nothing, though it has the name of the inherited methods. */
		@SuppressWarnings("unused")
		public void parse() {
		}

		/** Returns the other one's. */
		@Override
		public boolean isNamespaceAware() {
			return other.isNamespaceAware();
		}

		/** Returns the other one's. */
		@Override
		public boolean isValidating() {
			return other.isValidating();
		}

		/** Sets the other one's. */
		@Override
		public void setProperty(String name, Object value) throws SAXNotRecognizedException, SAXNotSupportedException {
			other.setProperty(name, value);
		}

		/** Returns the other one's. */
		@Override
		public Object getProperty(String name) throws SAXNotRecognizedException, SAXNotSupportedException {
			return other.getProperty(name);
		}
	}

	/**
	 * Every way of reading a file.
	 *
	 * @return the ways
	 */
	public static List<Reading> readings() {
		return List.of(XmlEntitiesMain::asFile, XmlEntitiesMain::asStream, XmlEntitiesMain::afterReset,
				XmlEntitiesMain::withHandler, XmlEntitiesMain::withExtendedHandler, XmlEntitiesMain::withOldHandler,
				XmlEntitiesMain::withReader, XmlEntitiesMain::withOldReader, XmlEntitiesMain::withOwnParser,
				XmlEntitiesMain::withoutResolver, XmlEntitiesMain::withoutResolverSetting,
				XmlEntitiesMain::resetMeanwhile, XmlEntitiesMain::withoutResolverByReference,
				XmlEntitiesMain::resetByReference);
	}

	/**
	 * Creates a parser for a document tree.
	 *
	 * @return the parser
	 * @throws Exception if there is none
	 */
	private static DocumentBuilder builder() throws ParserConfigurationException {
		return DocumentBuilderFactory.newInstance().newDocumentBuilder();
	}

	/**
	 * Creates a parser that reports events.
	 *
	 * @return the parser
	 * @throws Exception if there is none
	 */
	private static SAXParser parser() throws Exception {
		return SAXParserFactory.newInstance().newSAXParser();
	}

	/** Reads the file itself. */
	private static String asFile(File file) throws Exception {
		return builder().parse(file).getDocumentElement().getTextContent();
	}

	/** Reads the file through a stream. */
	private static String asStream(File file) throws Exception {
		try (InputStream stream = new FileInputStream(file)) {
			return builder().parse(stream).getDocumentElement().getTextContent();
		}
	}

	/** Reads the file twice with one parser. */
	private static String afterReset(File file) throws Exception {
		DocumentBuilder builder = builder();
		builder.setEntityResolver((publicId, systemId) -> new InputSource(new ByteArrayInputStream(new byte[0])));
		builder.parse(file);
		builder.reset();
		return builder.parse(file).getDocumentElement().getTextContent();
	}

	/** Reads the file event by event. */
	private static String withHandler(File file) throws Exception {
		Text handler = new Text();
		parser().parse(file, handler);
		return handler.text.toString();
	}

	/** Reads the file with a handler that knows entities. */
	private static String withExtendedHandler(File file) throws Exception {
		ExtendedText handler = new ExtendedText();
		parser().parse(file, handler);
		return handler.text.toString();
	}

	/** Reads the file with the older kind of handler. */
	@SuppressWarnings("deprecation")
	private static String withOldHandler(File file) throws Exception {
		OldText handler = new OldText();
		parser().parse(file, handler);
		return handler.text.toString();
	}

	/** Reads the file with a parser that inherits the way it parses. */
	private static String withOwnParser(File file) throws Exception {
		Text handler = new Text();
		new OwnParser(parser()).parse(file, handler);
		return handler.text.toString();
	}

	/** Reads the file with the older kind of reader. */
	@SuppressWarnings("deprecation")
	private static String withOldReader(File file) throws Exception {
		OldText handler = new OldText();
		org.xml.sax.Parser reader = new XMLReaderAdapter(parser().getXMLReader());
		reader.setDocumentHandler(handler);
		reader.parse(file.getPath());
		return handler.text.toString();
	}

	/** Reads the file with a reader. */
	private static String withReader(File file) throws Exception {
		Text handler = new Text();
		XMLReader reader = parser().getXMLReader();
		reader.setContentHandler(handler);
		try (InputStream stream = new FileInputStream(file)) {
			reader.parse(new InputSource(stream));
		}
		return handler.text.toString();
	}

	/** Something done to a parser while it runs. */
	@FunctionalInterface
	private interface Change {

		/**
		 * Does it.
		 *
		 * @param parser the parser
		 * @throws SAXException if the parser does not allow it
		 */
		void make(SAXParser parser) throws SAXException;
	}

	/** Reads the file and changes the parser when the document starts. */
	private static String changing(File file, Change change) throws Exception {
		SAXParser parser = parser();
		XMLReader reader = parser.getXMLReader();
		Text handler = new Text() {
			/** Changes the parser. */
			@Override
			public void startDocument() throws SAXException {
				change.make(parser);
				reader.setContentHandler(this);
			}
		};
		reader.setContentHandler(handler);
		reader.parse(file.getPath());
		return handler.text.toString();
	}

	/** Removes the resolver when the document starts. */
	private static String withoutResolver(File file) throws Exception {
		return changing(file, parser -> parser.getXMLReader().setEntityResolver(null));
	}

	/** Removes the resolver through a setting when the document starts. */
	private static String withoutResolverSetting(File file) throws Exception {
		return changing(file, parser -> parser.getXMLReader()
				.setProperty("http://apache.org/xml/properties/internal/entity-resolver", null));
	}

	/** Removes the resolver through a method reference when the document starts. */
	private static String withoutResolverByReference(File file) throws Exception {
		return changing(file, parser -> {
			Consumer<EntityResolver> choice = parser.getXMLReader()::setEntityResolver;
			choice.accept(null);
		});
	}

	/** Resets the parser through a method reference when the document starts. */
	private static String resetByReference(File file) throws Exception {
		return changing(file, SAXParser::reset);
	}

	/** Resets the parser when the document starts. */
	private static String resetMeanwhile(File file) throws Exception {
		return changing(file, parser -> parser.reset());
	}

	/**
	 * Reads a document whose place is only named.
	 *
	 * @param place the address of the file
	 * @return its text
	 * @throws Exception if it cannot be read
	 */
	public static String named(String place) throws Exception {
		return builder().parse(new InputSource(place)).getDocumentElement().getTextContent();
	}

	/**
	 * Reads a document whose place a reader is given.
	 *
	 * @param place the address of the file
	 * @throws Exception if it cannot be read
	 */
	public static void namedToAReader(String place) throws Exception {
		parser().getXMLReader().parse(place);
	}

	/**
	 * Reads a file and answers every entity with another source.
	 *
	 * @param file   the file
	 * @param source the source
	 * @return its text
	 * @throws Exception if it cannot be read
	 */
	public static String answered(File file, InputSource source) throws Exception {
		DocumentBuilder builder = builder();
		builder.setEntityResolver((publicId, systemId) -> source);
		return builder.parse(file).getDocumentElement().getTextContent();
	}

	/**
	 * Reads a file and answers one name with another.
	 *
	 * @param file   the file
	 * @param name   the end of the address to answer
	 * @param answer the address to give instead
	 * @return its text
	 * @throws Exception if it cannot be read
	 */
	public static String answeredByName(File file, String name, String answer) throws Exception {
		DocumentBuilder builder = builder();
		builder.setEntityResolver((publicId, systemId) -> systemId.endsWith(name) ? new InputSource(answer) : null);
		return builder.parse(file).getDocumentElement().getTextContent();
	}

	/**
	 * Reads a file with a catalogue that can give other files for names in it.
	 *
	 * @param file      the file
	 * @param catalogue the address of the catalogue
	 * @return its text
	 * @throws Exception if it cannot be read
	 */
	public static String withCatalogue(File file, String catalogue) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setAttribute("javax.xml.catalog.files", catalogue);
		return factory.newDocumentBuilder().parse(file).getDocumentElement().getTextContent();
	}

	/**
	 * Reads a document that has a name instead of an address, whose document type
	 * the code provides itself.
	 *
	 * @return its text
	 * @throws Exception if it cannot be read
	 */
	public static String unaddressed() throws Exception {
		InputSource document = new InputSource(
				new ByteArrayInputStream("<!DOCTYPE a SYSTEM \"a.dtd\"><a>x</a>".getBytes(StandardCharsets.UTF_8)));
		document.setSystemId("urn:penguin");
		DocumentBuilder builder = builder();
		builder.setEntityResolver((publicId, systemId) -> new InputSource(new ByteArrayInputStream(new byte[0])));
		return builder.parse(document).getDocumentElement().getTextContent();
	}

	/** A source that hides its address when it is asked for the first time. */
	private static class Changing extends InputSource {

		/** Whether it was asked. */
		private boolean asked;

		/**
		 * Names a document.
		 *
		 * @param place its address
		 */
		private Changing(String place) {
			super(place);
		}

		/** Returns an empty document the first time and none afterwards. */
		@Override
		public InputStream getByteStream() {
			boolean first = !asked;
			asked = true;
			return first ? new ByteArrayInputStream(new byte[0]) : null;
		}
	}

	/**
	 * Reads a document whose source answers differently each time.
	 *
	 * @param place the address of the document
	 * @return its text
	 * @throws Exception if it cannot be read
	 */
	public static String changing(String place) throws Exception {
		InputSource source = new Changing(place);
		source.getByteStream();
		return builder().parse(source).getDocumentElement().getTextContent();
	}

	/** A reader that only hands its documents on. */
	private static final class HandingOn extends XMLFilterImpl {

		/**
		 * Wraps a reader.
		 *
		 * @param reader the reader
		 */
		private HandingOn(XMLReader reader) {
			super(reader);
		}

		/** Hands the document on. */
		@Override
		public void parse(InputSource source) throws SAXException, IOException {
			super.parse(source);
		}
	}

	/**
	 * Reads a document through a reader that only hands it on, with a source of an
	 * own class.
	 *
	 * @param place the address of the document
	 * @throws Exception if it cannot be read
	 */
	public static void handedOn(String place) throws Exception {
		new HandingOn(parser().getXMLReader()).parse(new InputSource(place) {
		});
	}

	/** A reader for a format of its own, which has no resolver. */
	private static final class OwnReader extends XMLFilterImpl {

		/** Whether it was asked to read. */
		private boolean asked;

		/** Reads nothing. */
		@Override
		public void parse(InputSource source) {
			asked = true;
		}

		/** Has no resolver. */
		@Override
		public EntityResolver getEntityResolver() {
			throw new UnsupportedOperationException();
		}
	}

	/**
	 * Uses a reader the code wrote.
	 *
	 * @return whether it was asked to read
	 */
	public static boolean usesOwnReader() {
		OwnReader reader = new OwnReader();
		reader.parse(new InputSource("anything"));
		return reader.asked;
	}

	/** A parser that reads another document whenever it is asked for its reader. */
	private static final class BusyParser extends SAXParser {

		/** The other parser. */
		private final SAXParser other;

		/** The source to change. */
		private final InputSource source;

		/** The address it changes the source to. */
		private final String later;

		/**
		 * Wraps a parser.
		 *
		 * @param other  the parser
		 * @param source the source to change
		 * @param later  its new address
		 */
		private BusyParser(SAXParser other, InputSource source, String later) {
			this.other = other;
			this.source = source;
			this.later = later;
		}

		/** Returns the other one's. */
		@Override
		@SuppressWarnings("deprecation")
		public org.xml.sax.Parser getParser() throws SAXException {
			return other.getParser();
		}

		/** Reads another document, changes the source and returns the other one's. */
		@Override
		public XMLReader getXMLReader() throws SAXException {
			try {
				builder().parse(new InputSource(new ByteArrayInputStream("<a/>".getBytes(StandardCharsets.UTF_8))));
			} catch (IOException | ParserConfigurationException unexpected) {
				throw new SAXException(unexpected);
			}
			source.setSystemId(later);
			return other.getXMLReader();
		}

		/** Returns the other one's. */
		@Override
		public boolean isNamespaceAware() {
			return other.isNamespaceAware();
		}

		/** Returns the other one's. */
		@Override
		public boolean isValidating() {
			return other.isValidating();
		}

		/** Sets the other one's. */
		@Override
		public void setProperty(String name, Object value) throws SAXNotRecognizedException, SAXNotSupportedException {
			other.setProperty(name, value);
		}

		/** Returns the other one's. */
		@Override
		public Object getProperty(String name) throws SAXNotRecognizedException, SAXNotSupportedException {
			return other.getProperty(name);
		}
	}

	/**
	 * Reads a document with a parser that reads another one first.
	 *
	 * @param first the address the source has first
	 * @param later the address it changes to
	 * @return the text of the document
	 * @throws Exception if it cannot be read
	 */
	public static String readWhileBusy(String first, String later) throws Exception {
		InputSource source = new InputSource(first);
		Text handler = new Text();
		new BusyParser(parser(), source, later).parse(source, handler);
		return handler.text.toString();
	}

	/** A source that names another document from the second question on. */
	private static final class Moving extends InputSource {

		/** The address it names later. */
		private final String later;

		/** Whether it was asked. */
		private boolean asked;

		/**
		 * Names two documents.
		 *
		 * @param first the address it names first
		 * @param later the address it names later
		 */
		private Moving(String first, String later) {
			super(first);
			this.later = later;
		}

		/** Returns the first address once and the other one afterwards. */
		@Override
		public String getSystemId() {
			String address = asked ? later : super.getSystemId();
			asked = true;
			return address;
		}
	}

	/**
	 * Reads a document through a method reference from a source that changes.
	 *
	 * @param first the address it names first
	 * @param later the address it names later
	 * @throws Exception if it cannot be read
	 */
	public static void movingByReference(String first, String later) throws Exception {
		SourceReading reading = builder()::parse;
		reading.read(new Moving(first, later));
	}

	/**
	 * Reads a document through a reader that only hands on a source that changes.
	 *
	 * @param first the address it names first
	 * @param later the address it names later
	 * @throws Exception if it cannot be read
	 */
	public static void movingHandedOn(String first, String later) throws Exception {
		new HandingOn(parser().getXMLReader()).parse(new Moving(first, later));
	}

	/** A source that changes its address while it is asked for its public name. */
	private static final class MovingAside extends InputSource {

		/** The address it changes to. */
		private final String later;

		/**
		 * Names two documents.
		 *
		 * @param first the address it has first
		 * @param later the address it changes to
		 */
		private MovingAside(String first, String later) {
			super(first);
			this.later = later;
		}

		/** Changes the address and returns no name. */
		@Override
		public String getPublicId() {
			setSystemId(later);
			return null;
		}
	}

	/** A reader that changes a source when it is given a resolver. */
	private static final class ChangingReader extends XMLFilterImpl {

		/** The source. */
		private final InputSource source;

		/** The address it changes the source to. */
		private final String later;

		/**
		 * Wraps a reader.
		 *
		 * @param reader the reader
		 * @param source the source to change
		 * @param later  its new address
		 */
		private ChangingReader(XMLReader reader, InputSource source, String later) {
			super(reader);
			this.source = source;
			this.later = later;
		}

		/** Changes the source as well. */
		@Override
		public void setEntityResolver(EntityResolver resolver) {
			super.setEntityResolver(resolver);
			source.setSystemId(later);
		}
	}

	/**
	 * Reads a document from a source that changes when asked for its public name.
	 *
	 * @param first the address it has first
	 * @param later the address it changes to
	 * @throws Exception if it cannot be read
	 */
	public static void movingAside(String first, String later) throws Exception {
		SourceReading reading = builder()::parse;
		reading.read(new MovingAside(first, later));
	}

	/**
	 * Reads such a document through a reader that only hands it on.
	 *
	 * @param first the address it has first
	 * @param later the address it changes to
	 * @throws Exception if it cannot be read
	 */
	public static void movingAsideHandedOn(String first, String later) throws Exception {
		new HandingOn(parser().getXMLReader()).parse(new MovingAside(first, later));
	}

	/**
	 * Reads a document from a source the reader changes before it reads.
	 *
	 * @param first the address it has first
	 * @param later the address it changes to
	 * @throws Exception if it cannot be read
	 */
	public static void changedByItsReader(String first, String later) throws Exception {
		InputSource source = new InputSource(first);
		new ChangingReader(parser().getXMLReader(), source, later).parse(source);
	}

	/**
	 * Reads a permitted document through a reference and through a reader that only
	 * hands it on.
	 *
	 * @param place the address of the document
	 * @return whether both found its text
	 * @throws Exception if it cannot be read
	 */
	public static boolean readsPermitted(String place) throws Exception {
		SourceReading reading = builder()::parse;
		reading.read(new InputSource(place));
		Text handler = new Text();
		HandingOn reader = new HandingOn(parser().getXMLReader());
		reader.setContentHandler(handler);
		reader.parse(new InputSource(place) {
		});
		return !handler.text.isEmpty();
	}

	/**
	 * Reads a document whose source fails once, first directly and then through a
	 * method reference.
	 *
	 * @param place the address of the document
	 * @throws Exception if it cannot be read
	 */
	public static void failingFirst(String place) throws Exception {
		InputSource source = new Changing(place) {

			/** How often the address was asked for. */
			private int questions;

			/** Fails the second time. */
			@Override
			public String getSystemId() {
				questions++;
				if (questions == 2) {
					throw new IllegalStateException("not now");
				}
				return super.getSystemId();
			}
		};
		DocumentBuilder builder = builder();
		SourceReading reading = builder::parse;
		try {
			builder.parse(source);
			reading.read(source);
		} catch (IllegalStateException | SAXException expected) {
			readAgain(reading, source);
		}
	}

	/** Reads a source, once more if it fails. */
	private static void readAgain(SourceReading reading, InputSource source) throws SAXException, IOException {
		try {
			reading.read(source);
		} catch (IllegalStateException expected) {
			reading.read(source);
		}
	}

	/** Something that reads a source. */
	@FunctionalInterface
	private interface SourceReading {

		/**
		 * Reads it.
		 *
		 * @param source the source
		 * @throws SAXException if it is no document
		 * @throws IOException  if it cannot be read
		 */
		void read(InputSource source) throws SAXException, IOException;
	}

	/**
	 * Reads such a document through a method reference.
	 *
	 * @param place the address of the document
	 * @throws Exception if it cannot be read
	 */
	public static void hidingByReference(String place) throws Exception {
		SourceReading reading = builder()::parse;
		reading.read(new Changing(place));
	}

	/**
	 * Reads a document from a stream its source hands out only once.
	 *
	 * @param place an address the source has beside its stream
	 * @return the text of the document
	 * @throws Exception if it cannot be read
	 */
	public static String handedOutOnce(String place) throws Exception {
		return builder().parse(new InputSource(place) {

			/** The stream, until it is handed out. */
			private InputStream left = new ByteArrayInputStream("<a>once</a>".getBytes(StandardCharsets.UTF_8));

			/** Hands out the stream. */
			@Override
			public InputStream getByteStream() {
				InputStream given = left;
				left = null;
				return given;
			}
		}).getDocumentElement().getTextContent();
	}

	/**
	 * Reads a document whose source hides its address from the first who asks.
	 *
	 * @param place the address of the document
	 * @throws Exception if it cannot be read
	 */
	public static void hiding(String place) throws Exception {
		builder().parse(new Changing(place));
	}

	/**
	 * Reads a file with a resolver given through a method reference.
	 *
	 * @param file   the file
	 * @param source what the resolver answers
	 * @return its text
	 * @throws Exception if it cannot be read
	 */
	public static String answeredByReference(File file, InputSource source) throws Exception {
		DocumentBuilder builder = builder();
		Consumer<EntityResolver> choice = builder::setEntityResolver;
		choice.accept((publicId, systemId) -> source);
		return builder.parse(file).getDocumentElement().getTextContent();
	}

	/**
	 * Tells whether a reader still has the resolver it was given, or none, after
	 * reading, and whether a method that only shares its name is left alone.
	 *
	 * @param file the file to read
	 * @return whether it does
	 * @throws Exception if it cannot be read
	 */
	public static boolean keepsItsResolver(File file) throws Exception {
		SAXParser parser = parser();
		new OwnParser(parser).parse();
		XMLReader reader = parser.getXMLReader();
		reader.parse(file.getPath());
		boolean none = reader.getEntityResolver() == null;
		EntityResolver resolver = (publicId, systemId) -> null;
		reader.setEntityResolver(resolver);
		reader.parse(file.getPath());
		return none && reader.getEntityResolver() == resolver;
	}

	/**
	 * Reads a document from memory whose names start from another address.
	 *
	 * @param document the document
	 * @param base     that address, which no parser opens
	 * @return its text as both kinds of parser read it
	 * @throws Exception if it cannot be read
	 */
	public static List<String> fromMemory(String document, String base) throws Exception {
		byte[] bytes = document.getBytes(StandardCharsets.UTF_8);
		Text text = new Text();
		parser().parse(new ByteArrayInputStream(bytes), text, base);
		return List.of(builder().parse(new ByteArrayInputStream(bytes), base).getDocumentElement().getTextContent(),
				text.text.toString());
	}

	/** A filter that asks the JDK class above it for its resolver. */
	private static final class AskingFilter extends XMLFilterImpl {

		/** Asks through {@code super}. */
		private EntityResolver inherited() {
			return super.getEntityResolver();
		}
	}

	/**
	 * Tells whether a method reference and a call through {@code super} return the
	 * resolver the code chose, or none, once a parser has run.
	 *
	 * @param file the file to read
	 * @return whether they do
	 * @throws Exception if it cannot be read
	 */
	public static boolean findsItsResolverIndirectly(File file) throws Exception {
		AskingFilter filter = new AskingFilter();
		filter.setParent(parser().getXMLReader());
		XMLReader reader = parser().getXMLReader();
		Supplier<EntityResolver> ofReader = reader::getEntityResolver;
		Supplier<EntityResolver> ofFilter = filter::getEntityResolver;
		reader.parse(file.getPath());
		filter.parse(file.getPath());
		boolean none = ofReader.get() == null && ofFilter.get() == null && filter.inherited() == null;
		EntityResolver resolver = (publicId, systemId) -> null;
		reader.setEntityResolver(resolver);
		filter.setEntityResolver(resolver);
		reader.parse(file.getPath());
		filter.parse(file.getPath());
		return none && ofReader.get() == resolver && ofFilter.get() == resolver && filter.inherited() == resolver;
	}
}
