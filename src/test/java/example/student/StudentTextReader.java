package example.student;

import java.io.StringReader;

/** A reader of the student's own that takes the text to read. */
public final class StudentTextReader extends StringReader {

	/**
	 * Creates the reader.
	 *
	 * @param text the text to read, not the name of a file
	 */
	public StudentTextReader(String text) {
		super(text);
	}
}
