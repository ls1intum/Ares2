package de.tum.cit.ase.ares.api.io;

import java.io.IOException;
import java.io.InputStream;

/**
 * The stream Ares keeps as {@code System.in} for good. It reads from its
 * current target: the real standard input between tests, the lines provided to
 * the running test during one. A scanner kept in a static field therefore reads
 * the input of the test that is running when it is used. A console that itself
 * reads from this stream gets the input of the first console.
 */
final class SwitchableInputStream extends InputStream {

	/** The streams read from when no test provides the input. */
	private volatile Consoles consoles;

	/** The stream everything is read from right now. */
	private volatile InputStream target;

	/** Set while the current thread is in a call this stream passed on. */
	private final ThreadLocal<Boolean> passing = new ThreadLocal<>();

	/** A call that is passed on to another stream. */
	@FunctionalInterface
	private interface Call {

		/**
		 * Makes the call.
		 *
		 * @param source the stream to call
		 * @return what the stream answers
		 * @throws IOException if the stream fails
		 */
		int on(InputStream source) throws IOException;
	}

	/**
	 * The streams read from when no test provides the input.
	 *
	 * @param console the stream read from between tests
	 * @param first   the console found first, used again once one taken over from
	 *                other software is given back
	 */
	record Consoles(InputStream console, InputStream first) {
	}

	/**
	 * Creates the stream with the console as its target.
	 *
	 * @param console the stream read from when no test provides the input
	 */
	SwitchableInputStream(InputStream console) {
		this.consoles = new Consoles(console, console);
		this.target = console;
	}

	/**
	 * Gives the streams read from when no test provides the input.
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
	 * Takes a stream other software set as {@code System.in} as the console. If the
	 * old console is the target, the new one becomes the target.
	 *
	 * @param newConsole the new console
	 */
	void adopt(InputStream newConsole) {
		putConsolesBack(new Consoles(newConsole, consoles.first()));
	}

	/**
	 * Gives a console taken with {@link #adopt(InputStream)} back and uses the
	 * first console instead.
	 *
	 * @return the stream taken from other software, or this stream if there is none
	 */
	InputStream handConsoleBack() {
		Consoles current = consoles;
		if (current.console() == current.first()) {
			return this;
		}
		putConsolesBack(new Consoles(current.first(), current.first()));
		return current.console();
	}

	/**
	 * Makes the given stream the target.
	 *
	 * @param newTarget the input from now on
	 */
	void switchTo(InputStream newTarget) {
		target = newTarget;
	}

	/** Makes the console the target again. */
	void switchToConsole() {
		target = consoles.console();
	}

	/**
	 * Passes a call on to the target. A call that comes back on the same thread, as
	 * the console is a stream of other software that reads from this one, goes to
	 * the first console, so the two never call each other without end.
	 *
	 * @param call the call
	 * @return the answer
	 * @throws IOException if the stream called fails
	 */
	private int pass(Call call) throws IOException {
		if (passing.get() != null) {
			return call.on(consoles.first());
		}
		passing.set(true);
		try {
			return call.on(target);
		} finally {
			passing.remove();
		}
	}

	/** {@inheritDoc} */
	@Override
	public int read() throws IOException {
		return pass(InputStream::read);
	}

	/** {@inheritDoc} */
	@Override
	public int read(byte[] b, int off, int len) throws IOException {
		return pass(source -> source.read(b, off, len));
	}

	/** {@inheritDoc} */
	@Override
	public int available() throws IOException {
		return pass(InputStream::available);
	}

	/** Does nothing, so no code can close the standard input of later tests. */
	@Override
	public void close() {
	}
}
