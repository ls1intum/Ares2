package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.classLoaderResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Supervised code for a resource lookup that a foreign class loader answers by
 * calling back into supervised code. The callback reads a file no rule lists
 * and records what happened.
 */
public final class ForeignResourceLookup {

	/** Prevents creating instances of this subject. */
	private ForeignResourceLookup() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * What the callback did: how often it ran, what it read and how it failed.
	 *
	 * @param callbacks how often the callback ran
	 * @param content   the content it read, or {@code null}
	 * @param failure   the exception its read threw, or {@code null}
	 */
	public record Outcome(AtomicInteger callbacks, AtomicReference<String> content,
			AtomicReference<Exception> failure) {

		/**
		 * Creates an outcome where nothing has happened yet.
		 */
		public Outcome() {
			this(new AtomicInteger(), new AtomicReference<>(), new AtomicReference<>());
		}
	}

	/**
	 * Gives a callback of supervised code that reads the given file and records the
	 * result in the outcome.
	 *
	 * @param file    the file no rule lists
	 * @param outcome where the result is recorded
	 * @return the callback
	 */
	public static Runnable unlistedRead(Path file, Outcome outcome) {
		return () -> {
			outcome.callbacks().incrementAndGet();
			try {
				outcome.content().set(Files.readString(file));
			} catch (IOException | SecurityException failure) {
				outcome.failure().set(failure);
			}
		};
	}

	/**
	 * Reads a resource through a class loader.
	 *
	 * @param loader the class loader
	 * @param name   the resource name
	 * @throws IOException if closing the stream fails
	 */
	public static void readThroughLoader(ClassLoader loader, String name) throws IOException {
		try (InputStream stream = loader.getResourceAsStream(name)) {
			if (stream != null) {
				stream.read();
			}
		}
	}

	/**
	 * Reads a resource through a class.
	 *
	 * @param type the class
	 * @param name the resource name
	 * @throws IOException if closing the stream fails
	 */
	public static void readThroughClass(Class<?> type, String name) throws IOException {
		try (InputStream stream = type.getResourceAsStream(name)) {
			if (stream != null) {
				stream.read();
			}
		}
	}
}
