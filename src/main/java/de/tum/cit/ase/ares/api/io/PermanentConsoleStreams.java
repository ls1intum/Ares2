package de.tum.cit.ase.ares.api.io;

import java.io.PrintStream;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

import de.tum.cit.ase.ares.api.security.SecurityConstants;

/**
 * Holds the two streams Ares sets as {@code System.out} and {@code System.err}
 * at its first call and keeps for good. A test's capture only switches where
 * they write to, so a reference to them kept at any time writes into the
 * capture of the test running when it is used. Other software may set
 * {@code System.out} to something else in between; Ares sets it back at its
 * next installation.
 */
@API(status = Status.INTERNAL)
public final class PermanentConsoleStreams {

	/** Guards the creation of the two streams. */
	private static final Object LOCK = new Object();

	/** The permanent standard output, null until the first installation. */
	private static SwitchablePrintStream out;

	/** The permanent error output, null until the first installation. */
	private static SwitchablePrintStream err;

	/** Not to be created. */
	private PermanentConsoleStreams() {
	}

	/**
	 * Makes the permanent streams {@code System.out} and {@code System.err}. The
	 * first call takes the streams in place as the console; later calls only set
	 * the permanent streams back if something replaced them.
	 */
	public static void install() {
		synchronized (LOCK) {
			if (out == null) {
				keepLoggingOnTheConsole();
				out = new SwitchablePrintStream(System.out);
				err = new SwitchablePrintStream(System.err);
			}
			if (System.out != out) {
				System.setOut(out);
			}
			if (System.err != err) {
				System.setErr(err);
			}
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
	 * Makes the given capture streams the targets of the permanent streams.
	 *
	 * @param newOut where the standard output goes from now on
	 * @param newErr where the error output goes from now on
	 */
	static void switchTo(PrintStream newOut, PrintStream newErr) {
		synchronized (LOCK) {
			out.switchTo(newOut);
			err.switchTo(newErr);
		}
	}

	/** Makes the console the target of both permanent streams again. */
	static void switchToConsole() {
		synchronized (LOCK) {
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
	 * Replaces both consoles. Only tests use this, after {@link #install()}, to
	 * read what reaches the console, and they put the old consoles back afterwards.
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
	 * Tells whether the given stream is one of the two permanent streams.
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
