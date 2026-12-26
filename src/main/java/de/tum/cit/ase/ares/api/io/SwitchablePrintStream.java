package de.tum.cit.ase.ares.api.io;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Formatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The stream Ares keeps as {@code System.out} or {@code System.err} for good.
 * It passes everything to its current target: the console between tests, the
 * capture of the running test during one. A reference to it kept earlier
 * therefore writes where {@code System.out} writes now. It encodes bytes of its
 * own as UTF-8, like a capture, while a console it passes text on to keeps its
 * own encoding, and it formats text itself. Closing it never closes the
 * console. Text that comes back into it on the same thread while it passes text
 * on goes to the fallback console.
 */
final class SwitchablePrintStream extends PrintStream {

	/**
	 * The streams written to when no test captures the output. They are held apart
	 * from the target, since the policy-file protection follows each stream in a
	 * field of this class, and only the target is written to by a direct call.
	 */
	private volatile Consoles consoles;

	/** The stream everything is written to right now. */
	private volatile PrintStream target;

	/**
	 * How deep the current thread is in passing text on: 0 not at all, 1 to the
	 * target, 2 to the fallback console.
	 */
	private final ThreadLocal<int[]> depth = ThreadLocal.withInitial(() -> new int[1]);

	/** The buffer of the formatting call the current thread is in, if any. */
	private final ThreadLocal<FormatBuffer> formatting = new ThreadLocal<>();

	/**
	 * The streams written to when no test captures the output.
	 *
	 * @param console  the stream written to between tests
	 * @param fallback the console for text that comes back into this stream while
	 *                 it passes text on: the first console or one Ares set, never
	 *                 one taken over from other software, since such a stream may
	 *                 write back here
	 */
	record Consoles(PrintStream console, PrintStream fallback) {
	}

	/**
	 * Creates the stream with the console as its target.
	 *
	 * @param console the stream written to when no test captures the output
	 */
	SwitchablePrintStream(PrintStream console) {
		super(new Forwarder(), false, StandardCharsets.UTF_8);
		((Forwarder) out).owner = this;
		this.consoles = new Consoles(console, console);
		this.target = console;
	}

	/**
	 * Gives the stream written to when no test captures the output.
	 *
	 * @return the console
	 */
	PrintStream console() {
		return consoles.console();
	}

	/**
	 * Replaces the console and the fallback console. If the old console is the
	 * target, the new one becomes the target.
	 *
	 * @param newConsole the new console
	 */
	void replaceConsole(PrintStream newConsole) {
		putConsolesBack(new Consoles(newConsole, newConsole));
	}

	/**
	 * Gives the streams written to when no test captures the output.
	 *
	 * @return both consoles
	 */
	Consoles consoles() {
		return consoles;
	}

	/**
	 * Uses the given consoles from now on. If the old console is the target, the
	 * new one becomes the target.
	 *
	 * @param newConsoles the consoles to use
	 */
	void putConsolesBack(Consoles newConsoles) {
		if (target == consoles.console()) {
			target = newConsoles.console();
		}
		consoles = newConsoles;
	}

	/**
	 * Takes a stream other software set as {@code System.out} as the console,
	 * keeping the fallback console, since that stream may write back here. If the
	 * old console is the target, the new one becomes the target.
	 *
	 * @param newConsole the new console
	 */
	void adopt(PrintStream newConsole) {
		putConsolesBack(new Consoles(newConsole, consoles.fallback()));
	}

	/**
	 * Gives a console taken with {@link #adopt(PrintStream)} back and uses the
	 * fallback console instead.
	 *
	 * @return the stream taken from other software, or this stream if there is none
	 */
	PrintStream handConsoleBack() {
		Consoles current = consoles;
		if (current.console() == current.fallback()) {
			return this;
		}
		replaceConsole(current.fallback());
		return current.console();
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
		target = consoles.console();
	}

	/**
	 * Passes text on to the target. Text that comes back while this thread passes
	 * text on goes to the fallback console, and text that comes back from there is
	 * dropped. A console writing back at once on the same thread thus never loops
	 * or counts twice against an output limit; text it keeps and writes back later
	 * is not recognised. Text this thread has formatted so far goes first, so
	 * output printed by code that formats itself keeps its place.
	 *
	 * @param action what to do with the stream the text goes to
	 */
	private void pass(Consumer<PrintStream> action) {
		int[] level = depth.get();
		if (level[0] > 1) {
			return;
		}
		PrintStream destination = level[0] == 0 ? target : consoles.fallback();
		FormatBuffer formatted = level[0] == 0 ? formatting.get() : null;
		level[0]++;
		try {
			if (formatted != null) {
				destination.print(formatted.takeAll());
			}
			action.accept(destination);
		} finally {
			level[0]--;
		}
	}

	/** {@inheritDoc} */
	@Override
	public void write(int b) {
		pass(destination -> destination.write(b));
	}

	/** {@inheritDoc} */
	@Override
	public void write(byte[] buf, int off, int len) {
		pass(destination -> destination.write(buf, off, len));
	}

	/** {@inheritDoc} */
	@Override
	public void write(byte[] buf) throws IOException {
		pass(destination -> destination.write(buf, 0, buf.length));
	}

	/** {@inheritDoc} */
	@Override
	public void writeBytes(byte[] buf) {
		pass(destination -> destination.writeBytes(buf));
	}

	/** {@inheritDoc} */
	@Override
	public void flush() {
		pass(PrintStream::flush);
	}

	/**
	 * Closes the capture of the running test, like a direct call would. A console
	 * is only flushed, so no code can close the console of the whole test run.
	 */
	@Override
	public void close() {
		pass(this::closeUnlessConsole);
	}

	/**
	 * Closes the given stream if it is a capture, and only flushes it if it is a
	 * console.
	 *
	 * @param destination the stream to close
	 */
	private void closeUnlessConsole(PrintStream destination) {
		Consoles current = consoles;
		if (destination == current.console() || destination == current.fallback()) {
			destination.flush();
		} else {
			destination.close();
		}
	}

	/** {@inheritDoc} */
	@Override
	public boolean checkError() {
		boolean[] error = new boolean[1];
		pass(destination -> error[0] = destination.checkError());
		return error[0];
	}

	/** {@inheritDoc} */
	@Override
	public void print(boolean b) {
		pass(destination -> destination.print(b));
	}

	/** {@inheritDoc} */
	@Override
	public void print(char c) {
		pass(destination -> destination.print(c));
	}

	/** {@inheritDoc} */
	@Override
	public void print(int i) {
		pass(destination -> destination.print(i));
	}

	/** {@inheritDoc} */
	@Override
	public void print(long l) {
		pass(destination -> destination.print(l));
	}

	/** {@inheritDoc} */
	@Override
	public void print(float f) {
		pass(destination -> destination.print(f));
	}

	/** {@inheritDoc} */
	@Override
	public void print(double d) {
		pass(destination -> destination.print(d));
	}

	/** {@inheritDoc} */
	@Override
	public void print(char[] s) {
		pass(destination -> destination.print(s));
	}

	/** {@inheritDoc} */
	@Override
	public void print(String s) {
		pass(destination -> destination.print(s));
	}

	/**
	 * Prints the text of the object. The text is made before it is passed on, so
	 * output printed while making it is passed on as usual.
	 */
	@Override
	public void print(Object obj) {
		String text = String.valueOf(obj);
		pass(destination -> destination.print(text));
	}

	/** {@inheritDoc} */
	@Override
	public void println() {
		pass(PrintStream::println);
	}

	/** {@inheritDoc} */
	@Override
	public void println(boolean x) {
		pass(destination -> destination.println(x));
	}

	/** {@inheritDoc} */
	@Override
	public void println(char x) {
		pass(destination -> destination.println(x));
	}

	/** {@inheritDoc} */
	@Override
	public void println(int x) {
		pass(destination -> destination.println(x));
	}

	/** {@inheritDoc} */
	@Override
	public void println(long x) {
		pass(destination -> destination.println(x));
	}

	/** {@inheritDoc} */
	@Override
	public void println(float x) {
		pass(destination -> destination.println(x));
	}

	/** {@inheritDoc} */
	@Override
	public void println(double x) {
		pass(destination -> destination.println(x));
	}

	/** {@inheritDoc} */
	@Override
	public void println(char[] x) {
		pass(destination -> destination.println(x));
	}

	/** {@inheritDoc} */
	@Override
	public void println(String x) {
		pass(destination -> destination.println(x));
	}

	/**
	 * Prints the text of the object and ends the line. The text is made before it
	 * is passed on, so output printed while making it is passed on as usual.
	 */
	@Override
	public void println(Object x) {
		String text = String.valueOf(x);
		pass(destination -> destination.println(text));
	}

	/** {@inheritDoc} */
	@Override
	public PrintStream format(String format, Object... args) {
		return format(Locale.getDefault(Locale.Category.FORMAT), format, args);
	}

	/**
	 * Formats the text into a new buffer and passes it on in one piece, so it is
	 * written as a whole without holding a lock while code that formats itself
	 * runs. If such code prints, the text before it is passed on first. A longer
	 * text is passed on in parts once the buffer would hold
	 * {@link FormatBuffer#CAPACITY} characters, so an output limit stops endless
	 * formatting. Text formatted before a failure is passed on too. Such code gets
	 * only the buffer, never a stream, and closing its formatter does not stop
	 * later formatting.
	 */
	@Override
	public PrintStream format(Locale l, String format, Object... args) {
		FormatBuffer enclosing = formatting.get();
		FormatBuffer buffer = new FormatBuffer(this, enclosing);
		formatting.set(buffer);
		try {
			new Formatter(buffer, l).format(format, args);
		} finally {
			if (enclosing == null) {
				formatting.remove();
			} else {
				formatting.set(enclosing);
			}
			String rest = buffer.end();
			pass(destination -> destination.print(rest));
		}
		return this;
	}

	/**
	 * Appends the text of the character sequence. The text is made before it is
	 * passed on, so output printed while making it is passed on as usual.
	 */
	@Override
	public PrintStream append(CharSequence csq) {
		String text = String.valueOf(csq);
		pass(destination -> destination.print(text));
		return this;
	}

	/**
	 * Appends the text of part of the character sequence, made before it is passed
	 * on, like {@link #append(CharSequence)}.
	 */
	@Override
	public PrintStream append(CharSequence csq, int start, int end) {
		CharSequence chars = csq == null ? "null" : csq;
		String text = chars.subSequence(start, end).toString();
		pass(destination -> destination.print(text));
		return this;
	}

	/** {@inheritDoc} */
	@Override
	public PrintStream append(char c) {
		pass(destination -> destination.print(c));
		return this;
	}

	/**
	 * The buffer one formatting call writes into. It turns each appended part into
	 * a string first and passes the buffer and the part on once together they reach
	 * {@link #CAPACITY} characters, so it never holds that many. It drops what is
	 * appended after the call ended, so code that kept it reaches no stream.
	 */
	private static final class FormatBuffer implements Appendable {

		/** How many characters the buffer holds before it passes them on. */
		private static final int CAPACITY = 8192;

		/** The print stream the text is passed on through. */
		private final SwitchablePrintStream owner;

		/** The buffer of the formatting call around this one, or {@code null}. */
		private final FormatBuffer enclosing;

		/** The text not yet passed on. */
		private final StringBuilder text = new StringBuilder();

		/** Whether the formatting call still runs, so appended text is kept. */
		private boolean open = true;

		/**
		 * Creates an empty buffer for one formatting call.
		 *
		 * @param owner     the print stream the text is passed on through
		 * @param enclosing the buffer of the formatting call around this one, or
		 *                  {@code null}
		 */
		FormatBuffer(SwitchablePrintStream owner, FormatBuffer enclosing) {
			this.owner = owner;
			this.enclosing = enclosing;
		}

		/** {@inheritDoc} */
		@Override
		public Appendable append(CharSequence csq) {
			add(String.valueOf(csq));
			return this;
		}

		/** {@inheritDoc} */
		@Override
		public Appendable append(CharSequence csq, int start, int end) {
			CharSequence chars = csq == null ? "null" : csq;
			add(chars.subSequence(start, end));
			return this;
		}

		/** {@inheritDoc} */
		@Override
		public Appendable append(char c) {
			add(String.valueOf(c));
			return this;
		}

		/**
		 * Keeps the text, or passes the buffer and the text on once the buffer would be
		 * full.
		 *
		 * @param part the text to append
		 */
		private void add(CharSequence part) {
			for (String full : keep(part.toString())) {
				owner.pass(destination -> destination.print(full));
			}
		}

		/**
		 * Appends the text while the call runs, unless the buffer would then be full.
		 *
		 * @param part the text to append
		 * @return the texts to pass on in order: none, or the buffer and the part
		 */
		private synchronized List<String> keep(String part) {
			if (!open) {
				return List.of();
			}
			if (part.length() < CAPACITY - text.length()) {
				text.append(part);
				return List.of();
			}
			return List.of(take(), part);
		}

		/**
		 * Ends the call, so later text is dropped, and takes what is left.
		 *
		 * @return the text not yet passed on
		 */
		synchronized String end() {
			open = false;
			return take();
		}

		/**
		 * Takes the text out of this buffer and of those around it.
		 *
		 * @return the texts in the order they were formatted
		 */
		String takeAll() {
			String before = enclosing == null ? "" : enclosing.takeAll();
			return before + take();
		}

		/**
		 * Takes the text out of the buffer.
		 *
		 * @return the text the buffer held
		 */
		private synchronized String take() {
			String taken = text.toString();
			text.setLength(0);
			return taken;
		}
	}

	/**
	 * The byte stream below the print stream. It also passes everything to the
	 * current target, so a method of a newer Java version that is not forwarded
	 * above still ends up there.
	 */
	static final class Forwarder extends OutputStream {

		/** The print stream whose target is written to, set right after creation. */
		private SwitchablePrintStream owner;

		/** {@inheritDoc} */
		@Override
		public void write(int b) {
			owner.pass(destination -> destination.write(b));
		}

		/** {@inheritDoc} */
		@Override
		public void write(byte[] b, int off, int len) {
			owner.pass(destination -> destination.write(b, off, len));
		}

		/** {@inheritDoc} */
		@Override
		public void flush() {
			owner.pass(PrintStream::flush);
		}
	}
}
