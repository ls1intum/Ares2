package de.tum.cit.ase.ares.api.io;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

final class TestInStream extends InputStream {

	/** The package of the streams that pass the question on to this one. */
	private static final String OWN_PACKAGE = TestInStream.class.getPackageName();

	private final LineProvider lineProvider;

	private ByteArrayInputStream input;

	TestInStream(LineProvider lineProvider) {
		this.lineProvider = Objects.requireNonNull(lineProvider);
	}

	@Override
	public int read() throws IOException {
		if (input == null) {
			tryLoadNextLine();
		}
		int res = input.read();
		if (input.available() == 0) {
			input = null;
		}
		return res;
	}

	/**
	 * Gives how many bytes of the current or the next line are waiting. A reader of
	 * the JDK that asks while it reads is told 0 after each line. It would
	 * otherwise read all lines ahead, so the next reader would find none.
	 *
	 * @return the number of bytes, 0 if no line is left
	 */
	@Override
	public int available() throws IOException {
		if (input != null) {
			return input.available();
		}
		return lineProvider.hasNextLine() && !askedByAReadOfTheJdk() ? bytesOf(lineProvider.peekNextLine()).length : 0;
	}

	/**
	 * Tells whether a read method of a JDK class, such as the one that decodes text
	 * for a scanner, asks how much is waiting, rather than the code using it. The
	 * method {@code ready} only passes on the question of that code, and so do the
	 * {@code available} methods of streams put around this one, whoever wrote them.
	 *
	 * @return whether it is such a method
	 */
	private static boolean askedByAReadOfTheJdk() {
		return StackWalker.getInstance()
				.walk(frames -> frames
						.dropWhile(frame -> frame.getClassName().startsWith(OWN_PACKAGE)
								|| frame.getMethodName().equals("available")) //$NON-NLS-1$
						.takeWhile(frame -> frame.getClassName().startsWith("java.") //$NON-NLS-1$
								|| frame.getClassName().startsWith("sun.")) //$NON-NLS-1$
						.map(StackWalker.StackFrame::getMethodName)
						.anyMatch(name -> name.startsWith("read") && !name.equals("ready"))); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Override
	public int read(byte[] b, int off, int len) throws IOException {
		if (input == null) {
			tryLoadNextLine();
		}
		int res = input.read(b, off, len);
		if (input.available() == 0) {
			input = null;
		}
		return res;
	}

	void resetInternalState() {
		input = null;
	}

	private void tryLoadNextLine() {
		input = new ByteArrayInputStream(bytesOf(lineProvider.getNextLine()));
	}

	/**
	 * Gives a line as the bytes that are read for it, line end included.
	 *
	 * @param line the line
	 * @return its bytes in UTF-8
	 */
	private static byte[] bytesOf(Line line) {
		return line.text().concat(IOTester.LINE_SEPARATOR).getBytes(StandardCharsets.UTF_8);
	}
}
