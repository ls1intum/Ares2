package de.tum.cit.ase.ares.api.ast.model;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.nio.file.Path;

import org.apiguardian.api.API;

/**
 * Says that an abstract syntax tree check refused to read a student's file,
 * because reading it could show the check something other than what the Java
 * compiler builds. The check then fails with this message instead of passing.
 */
@API(status = API.Status.INTERNAL)
public final class SourceFileRejectedException extends RuntimeException {

	/**
	 * The version of the serialised form of this exception.
	 */
	private static final long serialVersionUID = 1L;

	/**
	 * Creates the refusal with its finished, localised message.
	 *
	 * @param message the localised message naming the file and the reason
	 */
	public SourceFileRejectedException(String message) {
		super(message);
	}

	/**
	 * Creates the refusal for a place in a file, named by line and column in the
	 * file as written.
	 *
	 * @param file   the file as the check reached it
	 * @param source the text of the file
	 * @param offset the index in the text of the place the check could not read
	 * @param key    the message key, which takes the file, the line and the column
	 * @return the refusal
	 */
	static SourceFileRejectedException at(Path file, String source, int offset, String key) {
		int line = 1;
		int lineStart = 0;
		for (int index = 0; index < offset && index < source.length(); index++) {
			char character = source.charAt(index);
			boolean crlf = character == '\r' && index + 1 < source.length() && source.charAt(index + 1) == '\n';
			if (character == '\n' || character == '\r' && !crlf) {
				line++;
				lineStart = index + 1;
			}
		}
		return new SourceFileRejectedException(localized(key, file, line, offset - lineStart + 1));
	}
}
