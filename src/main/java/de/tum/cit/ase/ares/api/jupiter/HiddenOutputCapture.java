package de.tum.cit.ase.ares.api.jupiter;

import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import de.tum.cit.ase.ares.api.io.PermanentConsoleStreams;

/** Discards hidden-test output until the enclosing Jupiter phase completes. */
final class HiddenOutputCapture implements AutoCloseable {

	/** The private sink the output goes to instead of the console. */
	private final PrintStream sink;
	/** Puts the console back that was in place before capture. */
	private final Runnable putConsoleBack;

	/** Sends the output to the sink, also what a stored reference writes. */
	private HiddenOutputCapture() {
		sink = new PrintStream(OutputStream.nullOutputStream(), true, StandardCharsets.UTF_8);
		putConsoleBack = PermanentConsoleStreams.redirectConsoleTo(sink);
	}

	/** Starts a new capture for one hidden Jupiter phase. */
	static HiddenOutputCapture start() {
		return new HiddenOutputCapture();
	}

	/**
	 * Restores the console that surrounded this capture, unless the run was
	 * abandoned meanwhile.
	 */
	@Override
	public void close() {
		putConsoleBack.run();
		sink.close();
	}
}
