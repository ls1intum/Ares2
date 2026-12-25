package de.tum.cit.ase.ares.integration.aop.forbidden.subject.unwovenCalls;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Student code that reaches files, hosts, commands and threads through method
 * and constructor references, {@code super} and {@code super(...)}.
 */
public final class UnwovenCallsMain {

	/** The folder {@link PrefixedReader} puts before each name. */
	private static final String FOLDER = "src/test/java/de/tum/cit/ase/ares/integration/aop/";

	/** Prevents creating instances of this utility class. */
	private UnwovenCallsMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * A function that may throw.
	 *
	 * @param <A> the type of its argument
	 * @param <R> the type of its result
	 */
	private interface Function<A, R> {

		/**
		 * Applies it.
		 *
		 * @param argument the argument
		 * @return the result
		 * @throws IOException if it fails
		 */
		R apply(A argument) throws IOException;
	}

	/** Opens a connection. */
	private interface Connector {

		/**
		 * Opens it.
		 *
		 * @param host the host
		 * @param port the port
		 * @return the connection
		 * @throws IOException if it fails
		 */
		Socket connect(String host, int port) throws IOException;
	}

	/** Opens a file with a set of options. */
	private interface ChannelOpener {

		/**
		 * Opens it.
		 *
		 * @param file       the file
		 * @param options    the options
		 * @param attributes the attributes of a new file
		 * @return the open file
		 * @throws IOException if it fails
		 */
		SeekableByteChannel open(Path file, Set<? extends OpenOption> options, FileAttribute<?>[] attributes)
				throws IOException;
	}

	/**
	 * Creates or empties a file through a method reference with a set of options.
	 *
	 * @param file      the file
	 * @param attribute an attribute the JDK reads right before it opens the file
	 * @throws IOException if it cannot be opened
	 */
	public static void createThroughOptionSetReference(String file, FileAttribute<?> attribute) throws IOException {
		ChannelOpener opener = Files::newByteChannel;
		opener.open(Path.of(file),
				Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING),
				new FileAttribute<?>[] { attribute }).close();
	}

	/**
	 * Reads a file through a method reference.
	 *
	 * @param file the file
	 * @return its text
	 * @throws IOException if it cannot be read
	 */
	public static String readThroughMethodReference(String file) throws IOException {
		Function<Path, String> reader = Files::readString;
		return reader.apply(Path.of(file));
	}

	/**
	 * Lists a folder through a reference to a method of an object given later,
	 * which a stream calls.
	 *
	 * @param folder the folder
	 * @return whether it has entries
	 */
	public static boolean listThroughUnboundReference(String folder) {
		return Stream.of(new File(folder)).map(File::list).filter(names -> names != null).count() > 0;
	}

	/**
	 * Opens a file through a constructor reference.
	 *
	 * @param file the file
	 * @throws IOException if it cannot be opened
	 */
	public static void openThroughConstructorReference(String file) throws IOException {
		Function<String, FileReader> opener = FileReader::new;
		opener.apply(file).close();
	}

	/**
	 * Creates a file through a constructor reference and writes to it.
	 *
	 * @param file the file
	 * @throws IOException if it cannot be written
	 */
	public static void createThroughConstructorReference(String file) throws IOException {
		Function<String, FileOutputStream> opener = FileOutputStream::new;
		try (FileOutputStream created = opener.apply(file)) {
			created.write(1);
		}
	}

	/**
	 * Lists a folder through {@code super}.
	 *
	 * @param folder the folder
	 * @return whether it has entries
	 */
	public static boolean listThroughSuper(String folder) {
		return new OwnFile(folder).hasEntries();
	}

	/**
	 * Opens a file whose name goes to {@code super(...)} unchanged.
	 *
	 * @param file the file
	 * @throws IOException if it cannot be opened
	 */
	public static void openThroughSuperConstructor(String file) throws IOException {
		new PassingReader(file).close();
	}

	/**
	 * Opens a file whose name is changed before it goes to {@code super(...)}.
	 *
	 * @param name the name below {@link #FOLDER}
	 * @throws IOException if it cannot be opened
	 */
	public static void openChangedNameThroughSuperConstructor(String name) throws IOException {
		new PrefixedReader(name).close();
	}

	/**
	 * Connects through a constructor reference.
	 *
	 * @param host the host
	 * @param port the port
	 * @throws IOException if it cannot connect
	 */
	public static void connectThroughConstructorReference(String host, int port) throws IOException {
		Connector connector = Socket::new;
		connector.connect(host, port).close();
	}

	/**
	 * Connects through {@code super}.
	 *
	 * @param host the host
	 * @param port the port
	 * @throws IOException if it cannot connect
	 */
	public static void connectThroughSuper(String host, int port) throws IOException {
		try (OwnSocket socket = new OwnSocket()) {
			socket.open(new InetSocketAddress(host, port));
		}
	}

	/**
	 * Listens on a port that goes to {@code super(...)}.
	 *
	 * @param port the port
	 * @throws IOException if it cannot listen
	 */
	public static void listenThroughSuperConstructor(int port) throws IOException {
		new OwnServerSocket(port).close();
	}

	/**
	 * Runs a command through a method reference bound to an object.
	 *
	 * @param command the command
	 * @throws IOException if it cannot run
	 */
	public static void executeThroughMethodReference(String command) throws IOException {
		Function<String[], Process> runner = Runtime.getRuntime()::exec;
		runner.apply(new String[] { command });
	}

	/**
	 * Runs a command through a reference to the start of its builder.
	 *
	 * @param command the command
	 * @throws IOException if it cannot run
	 */
	public static void executeThroughBuilderReference(String command) throws IOException {
		Function<ProcessBuilder, Process> runner = ProcessBuilder::start;
		runner.apply(new ProcessBuilder(command));
	}

	/** Starts a thread through a method reference. */
	public static void startThroughMethodReference() {
		Thread thread = new ReferencedThread();
		Runnable starter = thread::start;
		starter.run();
	}

	/** Starts a thread whose class overrides start and calls {@code super}. */
	public static void startThroughSuper() {
		new OwnThread().start();
	}

	/** Runs a task whose executor wraps it before it calls {@code super}. */
	public static void executeThroughSuper() {
		OwnPool pool = new OwnPool();
		pool.execute(new Task());
		pool.shutdown();
	}

	/** A file that lists itself through {@code super}. */
	private static final class OwnFile extends File {

		/**
		 * Creates it.
		 *
		 * @param name the file
		 */
		OwnFile(String name) {
			super(name);
		}

		/**
		 * Lists the folder.
		 *
		 * @return whether it has entries
		 */
		boolean hasEntries() {
			String[] names = super.list();
			return names != null && names.length > 0;
		}
	}

	/** A reader that passes its file on. */
	private static final class PassingReader extends FileReader {

		/**
		 * Opens the file.
		 *
		 * @param file the file
		 * @throws IOException if it cannot be opened
		 */
		PassingReader(String file) throws IOException {
			super(file);
		}
	}

	/** A reader that puts a folder before the name it is given. */
	private static final class PrefixedReader extends FileReader {

		/**
		 * Opens the file.
		 *
		 * @param name the name
		 * @throws IOException if it cannot be opened
		 */
		PrefixedReader(String name) throws IOException {
			super(name == null ? FOLDER : FOLDER + name);
		}
	}

	/** A socket that connects through {@code super}. */
	private static final class OwnSocket extends Socket {

		/**
		 * Connects.
		 *
		 * @param address the address
		 * @throws IOException if it fails
		 */
		void open(SocketAddress address) throws IOException {
			super.connect(address);
		}
	}

	/** A server socket that hands its port on. */
	private static final class OwnServerSocket extends ServerSocket {

		/**
		 * Listens.
		 *
		 * @param port the port
		 * @throws IOException if it fails
		 */
		OwnServerSocket(int port) throws IOException {
			super(port);
		}
	}

	/** A thread that does nothing. */
	private static final class ReferencedThread extends Thread {
	}

	/** A thread that notes its start. */
	private static final class OwnThread extends Thread {

		/** Whether it was started. */
		private boolean started;

		@Override
		public synchronized void start() {
			if (!started) {
				super.start();
			}
			started = true;
		}
	}

	/** An executor that puts every task into another one. */
	private static final class OwnPool extends java.util.concurrent.ThreadPoolExecutor {

		/** Creates an executor with one thread. */
		OwnPool() {
			super(1, 1, 0, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<>());
		}

		@Override
		public void execute(Runnable command) {
			super.execute(new Task());
		}
	}

	/** A task that does nothing. */
	private static final class Task implements Runnable {

		@Override
		public void run() {
		}
	}
}
