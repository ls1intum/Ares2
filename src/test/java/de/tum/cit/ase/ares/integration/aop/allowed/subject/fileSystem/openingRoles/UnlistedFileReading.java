package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.util.AbstractCollection;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Collections the supervised code wrote itself that read a file each time they
 * are walked through, and a callback that reads it once. They record whether
 * such a read ever worked. The policy does not let the code read that file, so
 * a read that worked ran unchecked.
 */
public final class UnlistedFileReading {

	/**
	 * Whether any read worked.
	 */
	private static volatile boolean readWorked;

	/**
	 * Hidden constructor of a utility class.
	 */
	private UnlistedFileReading() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Forgets earlier reads.
	 */
	public static void forget() {
		readWorked = false;
	}

	/**
	 * Tells whether any read worked.
	 *
	 * @return whether one did
	 */
	public static boolean readWorked() {
		return readWorked;
	}

	/**
	 * Reads the file and records that the read worked.
	 *
	 * @param file the file
	 */
	private static void read(Path file) {
		try {
			Files.readString(file, StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		readWorked = true;
	}

	/**
	 * Returns a callback that reads the file and records whether that worked.
	 *
	 * @param file the file
	 * @return the callback
	 */
	public static Runnable reading(Path file) {
		return () -> read(file);
	}

	/**
	 * An option set that reads the file whenever it is walked through.
	 */
	public static final class ReadingOptionSet extends AbstractSet<OpenOption> {

		/**
		 * The file read.
		 */
		private final Path file;

		/**
		 * The options the set holds.
		 */
		private final Set<OpenOption> options;

		/**
		 * Makes the set.
		 *
		 * @param file    the file read
		 * @param options the options the set holds
		 */
		public ReadingOptionSet(Path file, Set<OpenOption> options) {
			this.file = file;
			this.options = options;
		}

		/**
		 * Reads the file, then returns the options.
		 *
		 * @return the options
		 */
		@Override
		public Iterator<OpenOption> iterator() {
			read(file);
			return options.iterator();
		}

		/**
		 * Returns the number of options, without reading.
		 *
		 * @return the number
		 */
		@Override
		public int size() {
			return options.size();
		}
	}

	/**
	 * A collection that reads the file whenever it is walked through. It keeps the
	 * identity's hash code, so putting it into a set reads nothing.
	 */
	public static final class ReadingCollection extends AbstractCollection<Object> {

		/**
		 * The file read.
		 */
		private final Path file;

		/**
		 * The elements the collection holds.
		 */
		private final List<?> elements;

		/**
		 * Makes the collection.
		 *
		 * @param file     the file read
		 * @param elements the elements the collection holds
		 */
		public ReadingCollection(Path file, List<?> elements) {
			this.file = file;
			this.elements = elements;
		}

		/**
		 * Reads the file, then returns the elements.
		 *
		 * @return the elements
		 */
		@Override
		@SuppressWarnings("unchecked")
		public Iterator<Object> iterator() {
			read(file);
			return (Iterator<Object>) elements.iterator();
		}

		/**
		 * Returns the number of elements, without reading.
		 *
		 * @return the number
		 */
		@Override
		public int size() {
			return elements.size();
		}
	}
}
