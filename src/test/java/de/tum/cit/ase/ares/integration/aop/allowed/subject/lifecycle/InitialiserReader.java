package de.tum.cit.ase.ares.integration.aop.allowed.subject.lifecycle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Student classes whose static initialiser reads a class file through a method
 * named like one AspectJ makes. An initialiser runs once, so each runtime mode
 * needs a class of its own.
 */
public final class InitialiserReader {

	/** A class file no policy here allows to be read. */
	public static final String CLASS_FILE = "target/test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/lifecycle/ProviderReader.class";

	/** Not to be created. */
	private InitialiserReader() {
	}

	/** The initialiser to run under AspectJ. */
	public static final class UnderAspectJ {

		/** What the initialiser's read gave. */
		public static final String OUTCOME = read_aroundBody0();

		/** Not to be created. */
		private UnderAspectJ() {
		}

		/**
		 * Reads the class file.
		 *
		 * @return {@code read}, or why it was refused or failed
		 */
		private static String read_aroundBody0() {
			try {
				Files.readAllBytes(Path.of(CLASS_FILE));
				return "read";
			} catch (SecurityException refusal) {
				return "refused: " + refusal.getMessage();
			} catch (IOException failure) {
				return "failed: " + failure;
			}
		}
	}

	/** The initialiser to run under instrumentation. */
	public static final class UnderInstrumentation {

		/** What the initialiser's read gave. */
		public static final String OUTCOME = read_aroundBody0();

		/** Not to be created. */
		private UnderInstrumentation() {
		}

		/**
		 * Reads the class file.
		 *
		 * @return {@code read}, or why it was refused or failed
		 */
		private static String read_aroundBody0() {
			try {
				Files.readAllBytes(Path.of(CLASS_FILE));
				return "read";
			} catch (SecurityException refusal) {
				return "refused: " + refusal.getMessage();
			} catch (IOException failure) {
				return "failed: " + failure;
			}
		}
	}
}
