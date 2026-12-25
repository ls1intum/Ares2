package de.tum.cit.ase.ares.api.io;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

import de.tum.cit.ase.ares.api.internal.AbandonedRun;

/**
 * Class for testing console input and output of programs.
 * <p>
 * <b>Thread Safety:</b> All static methods ({@link #isInstalled()},
 * {@link #installNew(boolean, long)}, {@link #uninstallCurrent()}) are
 * synchronized and thread-safe. Instance methods should only be called after
 * installation and before uninstallation.
 *
 * @author Christian Femers
 * @since 0.1.0
 * @version 1.0.2
 */
@API(status = Status.STABLE)
public final class IOTester {

	static final String LINE_SEPARATOR = "\n"; //$NON-NLS-1$

	private static IOTester instance;

	/**
	 * Monitors guarding the installation state. They are private on purpose: an
	 * IOTester is handed to a test method as a parameter, so student code holds a
	 * reference to the instance and can reach the class, and synchronising on
	 * {@code this} or on {@code IOTester.class} would let it take the very monitor
	 * that install, uninstall and reset need. Holding that monitor would stall the
	 * capture of the system streams. A lock that no one outside this class can name
	 * cannot be taken by student code.
	 */
	private static final Object INSTALLATION_LOCK = new Object();

	/**
	 * The standard output and error as {@link #consoleStreamsFoundFirst()} first
	 * found them, kept for the rest of the JVM; {@code null} until then.
	 */
	private static PrintStream[] consoleStreamsFoundFirst;

	private final InputStream oldIn;
	private final PrintStream oldOut;
	private final PrintStream oldErr;

	private final TestInStream in;
	private final TestOutStream out;
	private final TestOutStream err;

	private final InputTester inTester;
	private final OutputTester outTester;
	private final OutputTester errTester;

	/**
	 * Flag indicating whether this IOTester instance is currently installed. Marked
	 * volatile to ensure visibility across threads when accessed from the static
	 * synchronized methods.
	 */
	private volatile boolean isInstalled;

	private IOTester(boolean mirrorOutput, long maxChars) {
		// backup
		oldIn = System.in;
		oldOut = System.out;
		oldErr = System.err;

		// initialize expected input/output management
		inTester = new InputTester();
		outTester = new OutputTester();
		errTester = new OutputTester();

		// initialize test streams
		in = new TestInStream(inTester);
		out = new TestOutStream(outTester, mirrorOutput ? oldOut : null, maxChars);
		err = new TestOutStream(errTester, mirrorOutput ? oldErr : null, maxChars,
				"output_tester.error_output_maxExceeded"); //$NON-NLS-1$
	}

	public void install() {
		synchronized (INSTALLATION_LOCK) {
			if (instance != this) {
				throw new IllegalStateException(localized("io_tester.not_current_instance")); //$NON-NLS-1$
			}
			if (isInstalled) {
				throw new IllegalStateException(localized("io_tester.already_installed")); //$NON-NLS-1$
			}
			// check permission already here, we need to be allowed to set system IO
			// set test streams
			System.setIn(in);
			System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
			System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));

			isInstalled = true;
		}
	}

	public void uninstall() {
		synchronized (INSTALLATION_LOCK) {
			if (instance != this || !isInstalled) {
				throw new IllegalStateException(localized("io_tester.not_current_instance")); //$NON-NLS-1$
			}
			// set original streams
			System.setIn(oldIn);
			System.setOut(AbandonedRun.streamAfterATest(oldOut));
			System.setErr(AbandonedRun.streamAfterATest(oldErr));

			isInstalled = false;
		}
	}

	public void reset() {
		synchronized (INSTALLATION_LOCK) {
			if (instance != this || !isInstalled) {
				throw new IllegalStateException(localized("io_tester.not_current_instance")); //$NON-NLS-1$
			}
			inTester.resetInput();
			outTester.resetOutput();
			errTester.resetOutput();

			in.resetInternalState();
			out.resetInternalState();
			err.resetInternalState();
		}
	}

	public IOTester provideInputLines(String... givenInputLines) {
		inTester.addLinesToInput(givenInputLines);
		return this;
	}

	/**
	 * Returns all standard output as lines
	 *
	 * @return a list of all standard output lines
	 * @deprecated See {@link OutputTester#getOutput()}, use
	 *             <code>out().getLines()</code> instead. (With
	 *             <code>OutputTestOptions.DONT_IGNORE_LAST_EMPTY_LINE</code> if
	 *             testing for the last empty line is desired.)
	 */
	@Deprecated(since = "1.3.2")
	public List<Line> getOutput() {
		return outTester.getOutput();
	}

	/**
	 * Returns all error output as lines
	 *
	 * @return a list of all error output lines
	 * @deprecated See {@link OutputTester#getOutput()} use
	 *             <code>err().getLines()</code> instead. (With
	 *             <code>OutputTestOptions.DONT_IGNORE_LAST_EMPTY_LINE</code> if
	 *             testing for the last empty line is desired.)
	 */
	@Deprecated(since = "1.3.2")
	public List<Line> getErrorOutput() {
		return errTester.getOutput();
	}

	/**
	 * Returns all standard output as single string.
	 *
	 * @return all standard output lines as single string.
	 * @deprecated See {@link OutputTester#getOutput()}, use
	 *             <code>out().getOutputAsString()</code> instead. (With
	 *             <code>OutputTestOptions.DONT_IGNORE_LAST_EMPTY_LINE</code> if
	 *             testing for the last empty line is desired)
	 */
	@Deprecated(since = "1.3.2")
	public String getOutputAsString() {
		return Line.joinLinesToString(getOutput(), LINE_SEPARATOR);
	}

	/**
	 * Returns all error output as single string.
	 *
	 * @return all error output lines as single string.
	 * @deprecated See {@link OutputTester#getOutput()}, use
	 *             <code>err().getOutputAsString()</code> instead. (With
	 *             <code>OutputTestOptions.DONT_IGNORE_LAST_EMPTY_LINE</code> if
	 *             testing for the last empty line is desired)
	 */
	@Deprecated(since = "1.3.2")
	public String getErrorOutputAsString() {
		return Line.joinLinesToString(getErrorOutput(), LINE_SEPARATOR);
	}

	public InputTester getInTester() {
		return inTester;
	}

	public OutputTester getOutTester() {
		return outTester;
	}

	public OutputTester getErrTester() {
		return errTester;
	}

	/**
	 * Testing counterpart to {@link System#in}.
	 * <p>
	 * Returns the input tester.
	 *
	 * @return the {@link InputTester} for {@link System#in}
	 */
	public InputTester in() {
		return getInTester();
	}

	/**
	 * Testing counterpart to {@link System#out}.
	 * <p>
	 * Returns the standard output tester.
	 *
	 * @return the {@link OutputTester} for {@link System#out}
	 */
	public OutputTester out() {
		return getOutTester();
	}

	/**
	 * Testing counterpart to {@link System#err}.
	 * <p>
	 * Returns the error output tester.
	 *
	 * @return the {@link OutputTester} for {@link System#err}
	 */
	public OutputTester err() {
		return getErrTester();
	}

	/**
	 * The class of the stream that captures the console output while an
	 * {@code IOTester} is installed, for Ares to recognise it.
	 *
	 * @return the class of the capture stream
	 */
	@API(status = Status.INTERNAL)
	public static Class<? extends OutputStream> captureStreamClass() {
		return TestOutStream.class;
	}

	/**
	 * Returns the standard output and error as found on the first call in this JVM,
	 * and the same two streams on every later call. Ares calls it before it first
	 * guards a test, so no student code has replaced them yet.
	 *
	 * @return a copy holding the standard output, then the standard error
	 */
	@API(status = Status.INTERNAL)
	public static PrintStream[] consoleStreamsFoundFirst() {
		synchronized (INSTALLATION_LOCK) {
			if (consoleStreamsFoundFirst == null) {
				consoleStreamsFoundFirst = new PrintStream[] { System.out, System.err };
			}
			return consoleStreamsFoundFirst.clone();
		}
	}

	public static boolean isInstalled() {
		synchronized (INSTALLATION_LOCK) {
			return instance != null && instance.isInstalled;
		}
	}

	public static IOTester installNew(boolean mirrorOutput, long maxChars) {
		synchronized (INSTALLATION_LOCK) {
			if (isInstalled()) {
				throw new IllegalStateException(localized("io_tester.already_installed")); //$NON-NLS-1$
			}
			instance = new IOTester(mirrorOutput, maxChars);
			instance.install();
			return instance;
		}
	}

	public static void uninstallCurrent() {
		synchronized (INSTALLATION_LOCK) {
			if (!isInstalled()) {
				throw new IllegalStateException(localized("io_tester.not_installed")); //$NON-NLS-1$
			}
			instance.uninstall();
			instance = null;
		}
	}
}
