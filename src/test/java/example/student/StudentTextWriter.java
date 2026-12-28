package example.student;

import java.io.StringWriter;

/** A writer of the student's own that takes the text to begin with. */
public final class StudentTextWriter extends StringWriter {

	/**
	 * Creates the writer.
	 *
	 * @param text the text to begin with, not the name of a file
	 */
	public StudentTextWriter(String text) {
		write(text);
	}
}
