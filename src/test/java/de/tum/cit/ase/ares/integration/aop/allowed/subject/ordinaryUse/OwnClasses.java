package de.tum.cit.ase.ares.integration.aop.allowed.subject.ordinaryUse;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FilterWriter;
import java.io.IOException;
import java.io.PrintStream;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.util.Properties;

/**
 * Student classes that extend a stream, reader, writer or {@code Properties} of
 * the JDK and hold text that only looks like the name of a file.
 */
public final class OwnClasses {

	/** Not instantiable, as it only holds the student's calls. */
	private OwnClasses() {
	}

	/** A reader over text it is given. */
	private static class TextReader extends Reader {

		/** The text. */
		private final String text;

		/** The next character. */
		private int next;

		/**
		 * Makes the reader.
		 *
		 * @param text the text
		 */
		TextReader(String text) {
			super();
			this.text = text;
		}

		@Override
		public int read(char[] buffer, int offset, int length) {
			if (next == text.length()) {
				return -1;
			}
			buffer[offset] = text.charAt(next);
			next++;
			return 1;
		}

		@Override
		public void close() {
			next = text.length();
		}
	}

	/** A reader that opens the file it is given itself. */
	private static final class OpeningReader extends TextReader {

		/**
		 * Reads the file.
		 *
		 * @param file the file
		 * @throws IOException if it cannot be read
		 */
		OpeningReader(String file) throws IOException {
			super(read(file));
		}

		/**
		 * Reads a file.
		 *
		 * @param file the file
		 * @return its text
		 * @throws IOException if it cannot be read
		 */
		private static String read(String file) throws IOException {
			try (FileInputStream stream = new FileInputStream(file)) {
				return new String(stream.readAllBytes());
			}
		}
	}

	/** A writer that puts a text before what is written. */
	private static final class PrefixWriter extends FilterWriter {

		/**
		 * Makes the writer.
		 *
		 * @param out    where to write
		 * @param prefix the text put first
		 * @throws IOException if writing fails
		 */
		PrefixWriter(Writer out, String prefix) throws IOException {
			super(out);
			out.write(prefix);
		}
	}

	/** A string reader of its own. */
	private static final class OwnStringReader extends StringReader {

		/**
		 * Makes the reader.
		 *
		 * @param text the text
		 */
		OwnStringReader(String text) {
			super(text);
		}
	}

	/** A print stream with a name. */
	private static final class NamedStream extends PrintStream {

		/** The name. */
		private final String name;

		/**
		 * Makes the stream.
		 *
		 * @param name the name
		 */
		NamedStream(String name) {
			super(new ByteArrayOutputStream());
			this.name = name;
		}
	}

	/** Properties that remember a name and can be filled from text. */
	private static final class NamedProperties extends Properties {

		/** The number the serialisation asks for. */
		private static final long serialVersionUID = 1L;

		/** The name, which is no file. */
		private final String name;

		/**
		 * Makes the properties.
		 *
		 * @param name the name
		 */
		NamedProperties(String name) {
			this.name = name;
		}

		/**
		 * Fills them from text, which only shares its name with the JDK's methods.
		 *
		 * @param text the text
		 * @throws IOException if the text cannot be read
		 */
		void load(String text) throws IOException {
			load(new StringReader(text));
		}
	}

	/**
	 * Uses every class with the given text.
	 *
	 * @param text the text
	 * @return the text as the classes give it back
	 * @throws IOException if one of them fails
	 */
	public static String useAll(String text) throws IOException {
		StringWriter written = new StringWriter();
		try (Writer writer = new PrefixWriter(written, text)) {
			new TextReader(text).transferTo(writer);
			new OwnStringReader(text).transferTo(writer);
		}
		NamedStream stream = new NamedStream(text);
		stream.close();
		NamedProperties properties = new NamedProperties(text);
		properties.load(new StringReader("key=value"));
		properties.load("other=" + text);
		properties.store(new StringWriter(), "comment");
		return written + stream.name + properties.getProperty("other") + properties.name;
	}

	/**
	 * Makes the reader that opens a file itself.
	 *
	 * @param file the file
	 * @return what it reads first
	 * @throws IOException if it cannot be read
	 */
	public static int openThroughOwnReader(String file) throws IOException {
		return new OpeningReader(file).read();
	}

	/**
	 * Fills properties of an own class from a file.
	 *
	 * @param file the file
	 * @throws IOException if it cannot be read
	 */
	public static void loadFromFile(String file) throws IOException {
		try (FileInputStream stream = new FileInputStream(file)) {
			new NamedProperties("name").load(stream);
		}
	}
}
