package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.allowed;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.CharArrayReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.lang.reflect.Array;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.logging.ConsoleHandler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Supervised code that only uses calls the static rules permit under a policy
 * without file and thread allowances: stream wrappers over memory, thread
 * getters, loggers, looking up a resource's address and the line separator,
 * creating arrays, and a parallel sort, which Ares checks while it runs.
 */
public final class StaticAllowedMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private StaticAllowedMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Reads and writes through wrappers over memory, loads and stores properties,
	 * asks the current thread about itself and logs one line.
	 *
	 * @return a summary of what was read, so nothing is optimised away
	 * @throws IOException never, the streams are in memory
	 */
	public static String useWrappers() throws IOException {
		byte[] bytes = "a=b".getBytes(StandardCharsets.UTF_8);
		InputStream input = new BufferedInputStream(new ByteArrayInputStream(bytes));
		int first = input.read();
		byte[] rest = input.readAllBytes();
		Reader reader = new InputStreamReader(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8);
		int character = reader.read();
		int fromArray = new CharArrayReader(new char[] { 'x' }).read();
		Writer writer = new BufferedWriter(new OutputStreamWriter(new ByteArrayOutputStream(), StandardCharsets.UTF_8));
		writer.write("hello");
		writer.flush();
		new BufferedOutputStream(new ByteArrayOutputStream()).write(1);
		Properties properties = new Properties();
		properties.load(new StringReader("key=value"));
		properties.store(new StringWriter(), "a comment");
		int named = new InputStreamReader(new ByteArrayInputStream(bytes), "UTF-8").read();
		new OutputStreamWriter(new ByteArrayOutputStream(), "UTF-8").write(named);
		Logger.getAnonymousLogger().addHandler(new ConsoleHandler());
		Thread current = Thread.currentThread();
		Logger.getLogger(StaticAllowedMain.class.getName()).info("wrappers used");
		return first + ":" + rest.length + ":" + character + ":" + fromArray + ":" + properties.getProperty("key") + ":"
				+ current.getName().isEmpty() + ":" + current.isInterrupted() + ":"
				+ (current.getState() == Thread.State.RUNNABLE) + ":" + named + ":"
				+ (StaticAllowedMain.class.getClassLoader() != null);
	}

	/**
	 * Uses calls that start no thread and reach no other one: a value kept per
	 * thread, a formatted line, a short wait on an object of its own, a log record
	 * and the sum of two finished futures.
	 *
	 * @return a summary of what the calls returned
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static String useCallsWithoutThreads() throws InterruptedException {
		ThreadLocal<String> value = new ThreadLocal<>();
		value.set("kept");
		String kept = value.get();
		value.remove();
		System.out.format("%s%n", kept);
		Object lock = new Object();
		synchronized (lock) {
			lock.wait(1);
		}
		String logged = new LogRecord(Level.INFO, "logged").getMessage();
		int sum = CompletableFuture.completedFuture(1).thenCombine(CompletableFuture.completedFuture(2), Integer::sum)
				.join();
		return kept + ":" + value.get() + ":" + logged + ":" + sum;
	}

	/**
	 * Asks for a logger of the platform, for the address of a class file, for the
	 * line separator and for new arrays of a class given at run time.
	 *
	 * @return a summary of what was found, so nothing is optimised away
	 */
	public static String useLookups() {
		System.Logger logger = System.getLogger(StaticAllowedMain.class.getName());
		boolean found = StaticAllowedMain.class.getResource("StaticAllowedMain.class") != null;
		Integer[] numbers = (Integer[]) Array.newInstance(Integer.class, 2);
		int[][] table = (int[][]) Array.newInstance(int.class, 2, 3);
		return (logger != null) + ":" + found + ":" + System.lineSeparator().isBlank() + ":" + numbers.length + ":"
				+ table[1].length;
	}

	/**
	 * Sorts two numbers in parallel. Java sorts so few on the calling thread.
	 *
	 * @return the smaller number
	 */
	public static int sortInParallel() {
		int[] numbers = { 3, 1 };
		Arrays.parallelSort(numbers);
		return numbers[0];
	}
}
