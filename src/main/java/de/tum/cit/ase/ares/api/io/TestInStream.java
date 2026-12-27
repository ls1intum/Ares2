package de.tum.cit.ase.ares.api.io;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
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
	 * Tells whether a reader of the JDK that is filling its buffer asks how much is
	 * waiting. Other streams or readers in between, whoever wrote them, only pass
	 * its question on. Code in between that the JDK called to read, and not to
	 * answer that question, asks for itself.
	 *
	 * @return whether it is such a reader
	 */
	private static boolean askedByAReadOfTheJdk() {
		String calledByTheJdk = "available"; //$NON-NLS-1$
		for (StackWalker.StackFrame frame : callers()) {
			String method = frame.getMethodName();
			if (!frame.getClassName().matches("(java|jdk|sun)\\..*")) { //$NON-NLS-1$
				calledByTheJdk = method;
			} else if (method.startsWith("read") && !"ready".equals(method)) { //$NON-NLS-1$ //$NON-NLS-2$
				return "available".equals(calledByTheJdk) || "ready".equals(calledByTheJdk); //$NON-NLS-1$ //$NON-NLS-2$
			}
		}
		return false;
	}

	/**
	 * Gives the calls that led here, the latest first, without those of the Ares
	 * streams themselves.
	 *
	 * @return the calls
	 */
	private static List<StackWalker.StackFrame> callers() {
		return StackWalker.getInstance()
				.walk(frames -> frames.dropWhile(frame -> frame.getClassName().startsWith(OWN_PACKAGE)).toList());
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
