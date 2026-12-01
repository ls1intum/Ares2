package example.student;

import java.io.File;
import java.net.URI;

/**
 * A file name of a class the student wrote, so not a type of the JDK. The file
 * check must refuse it without calling its methods; the one the check would
 * call fails loudly if it ever runs.
 */
public class StudentFile extends File {

	/** Keeps the serialised form of this file name stable. */
	private static final long serialVersionUID = 1L;

	/**
	 * Names a file.
	 *
	 * @param pathname the file's path
	 */
	public StudentFile(String pathname) {
		super(pathname);
	}

	/**
	 * Fails, since the file check must never get as far as asking a student class
	 * for its location.
	 *
	 * @return never
	 */
	@Override
	public URI toURI() {
		throw new IllegalStateException("the file check called a student method");
	}
}
