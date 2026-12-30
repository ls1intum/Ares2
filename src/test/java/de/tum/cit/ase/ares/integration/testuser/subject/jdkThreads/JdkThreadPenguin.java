package de.tum.cit.ase.ares.integration.testuser.subject.jdkThreads;

import java.io.IOException;
import java.nio.channels.AsynchronousSocketChannel;

/** Student code whose calls make the JDK start threads of its own. */
public final class JdkThreadPenguin {

	/** Prevents creating instances. */
	private JdkThreadPenguin() {
	}

	/**
	 * Opens an asynchronous channel, for which the JDK starts its own threads the
	 * first time.
	 *
	 * @return whether the channel is open
	 * @throws IOException if it cannot be opened
	 */
	public static boolean opensAChannel() throws IOException {
		try (AsynchronousSocketChannel channel = AsynchronousSocketChannel.open()) {
			return channel.isOpen();
		}
	}
}
