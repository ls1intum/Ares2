package de.tum.cit.ase.ares.api.io;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Formatter;
import java.util.Locale;

/**
 * The stream Ares keeps as {@code System.out} or {@code System.err} for good.
 * Everything written to it goes to its current target: the console between
 * tests, the capture of the running test during one. A reference to it that
 * code kept earlier therefore always writes where {@code System.out} writes
 * now. It encodes text as UTF-8, like the capture. Closing it never closes the
 * console.
 */
final class SwitchablePrintStream extends PrintStream {

	/** The stream written to when no test captures the output. */
	private volatile PrintStream console;

	/** The stream everything is written to right now. */
	private volatile PrintStream target;

	/**
	 * Set on a thread while it checks whether another stream writes into this one;
	 * a flush of this stream on that thread marks it.
	 */
	private final ThreadLocal<boolean[]> flushSeen = new ThreadLocal<>();

	/**
	 * Creates the stream with the console as its target.
	 *
	 * @param console the stream written to when no test captures the output
	 */
	SwitchablePrintStream(PrintStream console) {
		super(new Forwarder(), false, StandardCharsets.UTF_8);
		((Forwarder) out).owner = this;
		this.console = console;
		this.target = console;
	}

	/**
	 * Gives the stream written to when no test captures the output.
	 *
	 * @return the console
	 */
	PrintStream console() {
		return console;
	}

	/**
	 * Replaces the console, when other software set a new {@code System.out} or
	 * when a test reads what reaches the console. If the old console is the target,
	 * the new one becomes the target.
	 *
	 * @param newConsole the new console
	 */
	void replaceConsole(PrintStream newConsole) {
		if (target == console) {
			target = newConsole;
		}
		console = newConsole;
	}

	/**
	 * Gives the stream everything is written to right now.
	 *
	 * @return the target
	 */
	PrintStream target() {
		return target;
	}

	/**
	 * Makes the given stream the target.
	 *
	 * @param newTarget the stream to write to from now on
	 */
	void switchTo(PrintStream newTarget) {
		target = newTarget;
	}

	/** Makes the console the target again. */
	void switchToConsole() {
		target = console;
	}

	/**
	 * Tells whether the given stream writes into this one, by flushing it and
	 * watching for a flush of this stream on the same thread. Such a stream must
	 * never become the console, as the two would then write into each other.
	 *
	 * @param other the stream to check
	 * @return true if flushing the other stream flushed this one
	 */
	boolean isWrittenToBy(PrintStream other) {
		boolean[] seen = new boolean[1];
		flushSeen.set(seen);
		try {
			other.flush();
		} finally {
			flushSeen.remove();
		}
		return seen[0];
	}

	/** {@inheritDoc} */
	@Override
	public void write(int b) {
		target.write(b);
	}

	/** {@inheritDoc} */
	@Override
	public void write(byte[] buf, int off, int len) {
		target.write(buf, off, len);
	}

	/** {@inheritDoc} */
	@Override
	public void write(byte[] buf) throws IOException {
		target.write(buf);
	}

	/** {@inheritDoc} */
	@Override
	public void writeBytes(byte[] buf) {
		target.writeBytes(buf);
	}

	/**
	 * Flushes the target, and marks the flush for {@link #isWrittenToBy} if this
	 * thread is checking another stream.
	 */
	@Override
	public void flush() {
		boolean[] seen = flushSeen.get();
		if (seen != null) {
			seen[0] = true;
		}
		target.flush();
	}

	/**
	 * Closes the capture of the running test, like a direct call would. When the
	 * console is the target, it is only flushed, so no code can close the console
	 * of the whole test run.
	 */
	@Override
	public void close() {
		PrintStream current = target;
		if (current == console) {
			current.flush();
		} else {
			current.close();
		}
	}

	/** {@inheritDoc} */
	@Override
	public boolean checkError() {
		return target.checkError();
	}

	/** {@inheritDoc} */
	@Override
	public void print(boolean b) {
		target.print(b);
	}

	/** {@inheritDoc} */
	@Override
	public void print(char c) {
		target.print(c);
	}

	/** {@inheritDoc} */
	@Override
	public void print(int i) {
		target.print(i);
	}

	/** {@inheritDoc} */
	@Override
	public void print(long l) {
		target.print(l);
	}

	/** {@inheritDoc} */
	@Override
	public void print(float f) {
		target.print(f);
	}

	/** {@inheritDoc} */
	@Override
	public void print(double d) {
		target.print(d);
	}

	/** {@inheritDoc} */
	@Override
	public void print(char[] s) {
		target.print(s);
	}

	/** {@inheritDoc} */
	@Override
	public void print(String s) {
		target.print(s);
	}

	/** {@inheritDoc} */
	@Override
	public void print(Object obj) {
		target.print(obj);
	}

	/** {@inheritDoc} */
	@Override
	public void println() {
		target.println();
	}

	/** {@inheritDoc} */
	@Override
	public void println(boolean x) {
		target.println(x);
	}

	/** {@inheritDoc} */
	@Override
	public void println(char x) {
		target.println(x);
	}

	/** {@inheritDoc} */
	@Override
	public void println(int x) {
		target.println(x);
	}

	/** {@inheritDoc} */
	@Override
	public void println(long x) {
		target.println(x);
	}

	/** {@inheritDoc} */
	@Override
	public void println(float x) {
		target.println(x);
	}

	/** {@inheritDoc} */
	@Override
	public void println(double x) {
		target.println(x);
	}

	/** {@inheritDoc} */
	@Override
	public void println(char[] x) {
		target.println(x);
	}

	/** {@inheritDoc} */
	@Override
	public void println(String x) {
		target.println(x);
	}

	/** {@inheritDoc} */
	@Override
	public void println(Object x) {
		target.println(x);
	}

	/** Formats like {@link #format(Locale, String, Object...)}. */
	@Override
	public PrintStream printf(String format, Object... args) {
		return format(format, args);
	}

	/** Formats like {@link #format(Locale, String, Object...)}. */
	@Override
	public PrintStream printf(Locale l, String format, Object... args) {
		return format(l, format, args);
	}

	/**
	 * Formats with the default format locale, like
	 * {@link #format(Locale, String, Object...)}.
	 */
	@Override
	public PrintStream format(String format, Object... args) {
		return format(Locale.getDefault(Locale.Category.FORMAT), format, args);
	}

	/**
	 * Formats into this stream, never into the target, so a value that formats
	 * itself is only ever given this stream as its destination. Keeping that
	 * destination therefore always writes where {@code System.out} writes now. No
	 * lock is held while the values format themselves.
	 */
	@Override
	public PrintStream format(Locale l, String format, Object... args) {
		new Formatter((Appendable) this, l).format(format, args);
		return this;
	}

	/** {@inheritDoc} */
	@Override
	public PrintStream append(CharSequence csq) {
		target.append(csq);
		return this;
	}

	/** {@inheritDoc} */
	@Override
	public PrintStream append(CharSequence csq, int start, int end) {
		target.append(csq, start, end);
		return this;
	}

	/** {@inheritDoc} */
	@Override
	public PrintStream append(char c) {
		target.append(c);
		return this;
	}

	/**
	 * The byte stream below the print stream. It also writes to the current target,
	 * so a method of a newer Java version that is not forwarded above still ends up
	 * there.
	 */
	private static final class Forwarder extends OutputStream {

		/** The print stream whose target is written to, set right after creation. */
		private SwitchablePrintStream owner;

		/** {@inheritDoc} */
		@Override
		public void write(int b) {
			owner.target.write(b);
		}

		/** {@inheritDoc} */
		@Override
		public void write(byte[] b, int off, int len) {
			owner.target.write(b, off, len);
		}

		/** {@inheritDoc} */
		@Override
		public void flush() {
			owner.target.flush();
		}
	}
}
