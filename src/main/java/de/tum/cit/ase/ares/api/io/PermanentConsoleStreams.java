package de.tum.cit.ase.ares.api.io;

import java.io.InputStream;
import java.io.PrintStream;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

import de.tum.cit.ase.ares.api.security.SecurityConstants;

/**
 * Holds the streams Ares sets as {@code System.in}, {@code System.out} and
 * {@code System.err} at its first call and keeps for good. A test only switches
 * where they read from and write to, so a reference kept at any time uses the
 * input and the capture of the test running when it is used. Other software may
 * set {@code System.out} to something else in between; Ares then uses that
 * stream as the console while a test runs and sets it back afterwards.
 */
@API(status = Status.INTERNAL)
public final class PermanentConsoleStreams {

	/** Guards the creation of the streams. */
	private static final Object LOCK = new Object();

	/** The permanent standard input, null until the first installation. */
	private static SwitchableInputStream in;

	/** The permanent standard output, null until the first installation. */
	private static SwitchablePrintStream out;

	/** The permanent error output, null until the first installation. */
	private static SwitchablePrintStream err;

	/** Whether the run was abandoned, so no console is put back any more. */
	private static boolean discarding;

	/** Not to be created. */
	private PermanentConsoleStreams() {
	}

	/**
	 * Makes the permanent streams {@code System.in}, {@code System.out} and
	 * {@code System.err} if they do not exist yet. A stream other software set
	 * since then stays in place.
	 */
	public static void create() {
		synchronized (LOCK) {
			if (out == null) {
				install();
			}
		}
	}

	/**
	 * Makes the permanent streams {@code System.in}, {@code System.out} and
	 * {@code System.err}. The first call takes the streams in place as the console.
	 * A later call takes a stream that replaced a permanent one, such as a launcher
	 * capturing the output, as the console until {@link #restore()}, unless the run
	 * was abandoned. Text such a console writes back into a permanent stream at
	 * once, on the same thread, goes to the fallback console of that stream.
	 */
	public static void install() {
		synchronized (LOCK) {
			if (out == null) {
				keepLoggingOnTheConsole();
				in = new SwitchableInputStream(System.in);
				out = new SwitchablePrintStream(System.out);
				err = new SwitchablePrintStream(System.err);
			} else if (!discarding) {
				if (System.in != null && System.in != in) {
					in.adopt(System.in);
				}
				takeAsConsole(out, System.out);
				takeAsConsole(err, System.err);
			}
			set(in, out, err);
		}
	}

	/**
	 * Sets {@code System.in}, {@code System.out} and {@code System.err} back to
	 * what they were before {@link #install()}: the stream of other software it
	 * took as the console, or else the permanent stream. Used when a test ends, so
	 * a stream the test set does not outlive it and one set around the tests can be
	 * taken away again.
	 */
	static void restore() {
		synchronized (LOCK) {
			set(in.handConsoleBack(), out.handConsoleBack(), err.handConsoleBack());
		}
	}

	/**
	 * Sets {@code System.in}, {@code System.out} and {@code System.err} where they
	 * differ from the given streams.
	 *
	 * @param newIn  the standard input
	 * @param newOut the standard output
	 * @param newErr the error output
	 */
	private static void set(InputStream newIn, PrintStream newOut, PrintStream newErr) {
		if (System.in != newIn) {
			System.setIn(newIn);
		}
		if (System.out != newOut) {
			System.setOut(newOut);
		}
		if (System.err != newErr) {
			System.setErr(newErr);
		}
	}

	/**
	 * Makes the given stream the console of the given permanent stream, unless it
	 * is missing or is itself a permanent stream.
	 *
	 * @param permanent the permanent stream
	 * @param current   the stream now set in its place
	 */
	private static void takeAsConsole(SwitchablePrintStream permanent, PrintStream current) {
		if (current != null && !isPermanent(current)) {
			permanent.adopt(current);
		}
	}

	/**
	 * Lets the Ares log configuration take note of the console before Ares replaces
	 * {@code System.err}, so Ares' own log lines never land in a test's capture.
	 */
	private static void keepLoggingOnTheConsole() {
		try {
			Class.forName(SecurityConstants.class.getName(), true, SecurityConstants.class.getClassLoader());
		} catch (ClassNotFoundException impossible) {
			throw new IllegalStateException(impossible);
		}
	}

	/**
	 * Makes the given streams of a test the targets of the permanent streams.
	 *
	 * @param newIn  the standard input from now on
	 * @param newOut where the standard output goes from now on
	 * @param newErr where the error output goes from now on
	 */
	static void switchTo(InputStream newIn, PrintStream newOut, PrintStream newErr) {
		synchronized (LOCK) {
			in.switchTo(newIn);
			out.switchTo(newOut);
			err.switchTo(newErr);
		}
	}

	/** Makes the console the target of all permanent streams again. */
	static void switchToConsole() {
		synchronized (LOCK) {
			in.switchToConsole();
			out.switchToConsole();
			err.switchToConsole();
		}
	}

	/**
	 * Gives the standard output console, which a mirrored test also writes to.
	 *
	 * @return the console, after {@link #install()}
	 */
	static PrintStream consoleOut() {
		synchronized (LOCK) {
			return out.console();
		}
	}

	/**
	 * Gives the error output console, which a mirrored test also writes to.
	 *
	 * @return the console, after {@link #install()}
	 */
	static PrintStream consoleErr() {
		synchronized (LOCK) {
			return err.console();
		}
	}

	/**
	 * Replaces both output consoles. Only tests use this, after {@link #install()},
	 * to read what reaches the console, and they put the old consoles back
	 * afterwards.
	 *
	 * @param newOut the new standard output console
	 * @param newErr the new error output console
	 */
	static void replaceConsole(PrintStream newOut, PrintStream newErr) {
		synchronized (LOCK) {
			out.replaceConsole(newOut);
			err.replaceConsole(newErr);
		}
	}

	/**
	 * Makes both permanent output streams write to the given stream instead of the
	 * console until the returned action runs. A test's capture that is in place
	 * stays. Used while a hidden test runs, so a stored reference shows nothing of
	 * it either.
	 *
	 * @param sink where the output goes meanwhile
	 * @return the action that puts the consoles and the streams in place back
	 */
	public static Runnable redirectConsoleTo(PrintStream sink) {
		synchronized (LOCK) {
			create();
			InPlace before = new InPlace(System.in, System.out, System.err, in.consoles(), out.consoles(),
					err.consoles());
			install();
			replaceConsole(sink, sink);
			return () -> putBack(before);
		}
	}

	/**
	 * Puts back what was in place before a redirection. Once the run was abandoned,
	 * the consoles stay discarded and the permanent streams in place.
	 *
	 * @param before what was in place
	 */
	private static void putBack(InPlace before) {
		synchronized (LOCK) {
			if (discarding) {
				set(in, out, err);
			} else {
				in.putConsolesBack(before.inConsoles());
				out.putConsolesBack(before.outConsoles());
				err.putConsolesBack(before.errConsoles());
				set(before.systemIn(), before.systemOut(), before.systemErr());
			}
		}
	}

	/**
	 * What a redirection finds and puts back, so it neither ends nor keeps the use
	 * of a stream of other software that a running test took as its console.
	 *
	 * @param systemIn    the standard input
	 * @param systemOut   the standard output
	 * @param systemErr   the error output
	 * @param inConsoles  the consoles of the permanent standard input
	 * @param outConsoles the consoles of the permanent standard output
	 * @param errConsoles the consoles of the permanent error output
	 */
	private record InPlace(InputStream systemIn, PrintStream systemOut, PrintStream systemErr,
			SwitchableInputStream.Consoles inConsoles, SwitchablePrintStream.Consoles outConsoles,
			SwitchablePrintStream.Consoles errConsoles) {
	}

	/**
	 * Discards for good what is written outside a capture, also through a stored
	 * reference, and takes a capture in place away. Used once a run is abandoned,
	 * so code that prints without end cannot fill the build log.
	 *
	 * @param sink the stream that discards everything
	 */
	public static void discardFromNowOn(PrintStream sink) {
		synchronized (LOCK) {
			discarding = true;
			install();
			replaceConsole(sink, sink);
			switchToConsole();
		}
	}

	/**
	 * Gives the stream that output to the given stream reaches between tests: the
	 * console behind a permanent stream, or the given stream itself.
	 *
	 * @param stream the stream, such as {@code System.err}
	 * @return the console behind it
	 */
	public static PrintStream behind(PrintStream stream) {
		synchronized (LOCK) {
			return stream instanceof SwitchablePrintStream permanent && isPermanent(permanent) ? permanent.console()
					: stream;
		}
	}

	/**
	 * Tells whether the given stream is one of the two permanent output streams.
	 *
	 * @param stream the stream to check
	 * @return true if it is a permanent stream
	 */
	static boolean isPermanent(PrintStream stream) {
		synchronized (LOCK) {
			return stream != null && (stream == out || stream == err);
		}
	}
}
