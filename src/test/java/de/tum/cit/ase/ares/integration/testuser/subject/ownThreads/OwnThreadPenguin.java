package de.tum.cit.ase.ares.integration.testuser.subject.ownThreads;

import java.io.IOException;
import java.nio.channels.AsynchronousChannelGroup;
import java.nio.channels.AsynchronousSocketChannel;
import java.util.concurrent.ThreadFactory;

/** Student code that wants the JDK to use threads the student makes. */
public final class OwnThreadPenguin {

	/** Prevents creating instances. */
	private OwnThreadPenguin() {
	}

	/**
	 * Opens a channel in the JDK's own group.
	 *
	 * @throws IOException if it cannot be opened
	 */
	public static void opensAChannel() throws IOException {
		AsynchronousSocketChannel.open().close();
	}

	/**
	 * Opens a channel in a group whose threads this class makes.
	 *
	 * @throws IOException if the group cannot be made
	 */
	public static void opensAGroupOfItsOwn() throws IOException {
		AsynchronousSocketChannel.open(AsynchronousChannelGroup.withFixedThreadPool(1, Thread::new)).close();
	}

	/**
	 * Makes the threads the JDK's own group asks for, if the JVM is told so, but
	 * gives them a task of its own.
	 */
	public static final class OwnTaskFactory implements ThreadFactory {

		/** Creates the factory; the JDK calls this. */
		public OwnTaskFactory() {
			// Nothing to set up.
		}

		@Override
		public Thread newThread(Runnable ignored) {
			return new Thread(() -> System.out.println("OWN TASK RAN"));
		}
	}
}
