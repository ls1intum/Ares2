package de.tum.cit.ase.ares.api.io;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Objects;

final class TestInStream extends InputStream {

	/** The package of the streams that pass the question on to this one. */
	private static final String OWN_PACKAGE = TestInStream.class.getPackageName();

	/** Looks at the calls that lead to this stream. */
	private static final StackWalker CALLS = StackWalker.getInstance();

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
	 * waiting. It looks only as far up the calls as it has to, since code may ask
	 * once per line and from deep within its own calls.
	 *
	 * @return whether it is such a reader
	 */
	private static boolean askedByAReadOfTheJdk() {
		return CALLS.walk(frames -> leadsToAReadOfTheJdk(
				frames.dropWhile(frame -> frame.getClassName().startsWith(OWN_PACKAGE)).iterator()));
	}

	/**
	 * Tells whether the calls lead to a reader of the JDK. Other streams or readers
	 * in between, whoever wrote them, only pass its question on. Code in between
	 * that the JDK called to read, and not to answer that question, asks for
	 * itself.
	 *
	 * @param calls the calls, the latest first
	 * @return whether they do
	 */
	private static boolean leadsToAReadOfTheJdk(Iterator<StackWalker.StackFrame> calls) {
		StackWalker.StackFrame calledByTheJdk = null;
		while (calls.hasNext()) {
			StackWalker.StackFrame call = calls.next();
			if (!isOfTheJdk(call.getClassName())) {
				calledByTheJdk = call;
			} else if (call.getMethodName().startsWith("read") && !"ready".equals(call.getMethodName())) { //$NON-NLS-1$ //$NON-NLS-2$
				return calledByTheJdk == null || asksWhatIsWaiting(calledByTheJdk.getMethodName());
			}
		}
		return false;
	}

	/**
	 * Tells whether a method is one that asks how much is waiting, going by its
	 * name.
	 *
	 * @param method the name of the method
	 * @return whether it is
	 */
	private static boolean asksWhatIsWaiting(String method) {
		return "available".equals(method) || "ready".equals(method); //$NON-NLS-1$ //$NON-NLS-2$
	}

	/**
	 * Tells whether a class belongs to the JDK, going by its name.
	 *
	 * @param className the name of the class
	 * @return whether it does
	 */
	private static boolean isOfTheJdk(String className) {
		return className.startsWith("java.") || className.startsWith("jdk.") || className.startsWith("sun."); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	@Override
	public int read(byte[] b, int off, int len) throws IOException {
		Objects.checkFromIndexSize(off, len, b.length);
		if (len == 0) {
			return 0;
		}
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
