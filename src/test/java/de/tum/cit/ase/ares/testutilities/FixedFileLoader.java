package de.tum.cit.ase.ares.testutilities;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.List;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.javaAOPModeData.JavaFileLoader;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;

/**
 * Stands in for the lists of files Ares copies and edits: every list answers
 * with the same fixed lines, or every list fails with an IO error. Also reads
 * the list reader a class uses now, so a test can put it back afterwards.
 */
public final class FixedFileLoader implements JavaFileLoader {

	/** The lines every list answers with, or null when every list fails. */
	private final List<List<String>> lines;

	/**
	 * Creates the lists.
	 *
	 * @param lines the lines every list answers with, or null to fail
	 */
	private FixedFileLoader(List<List<String>> lines) {
		this.lines = lines;
	}

	/**
	 * Creates lists that all answer with the given lines.
	 *
	 * @param lines the lines, each a list of cells
	 * @return the lists
	 */
	public static FixedFileLoader answering(List<List<String>> lines) {
		return new FixedFileLoader(lines);
	}

	/**
	 * Creates lists that all fail with an IO error.
	 *
	 * @return the lists
	 */
	public static FixedFileLoader failing() {
		return new FixedFileLoader(null);
	}

	/**
	 * Reads the list reader a class keeps in its static field {@code fileLoader}.
	 *
	 * @param owner the class
	 * @return the reader it uses now
	 */
	public static JavaFileLoader currentLoaderOf(Class<?> owner) {
		try {
			Field field = owner.getDeclaredField("fileLoader");
			field.setAccessible(true);
			return (JavaFileLoader) field.get(null);
		} catch (ReflectiveOperationException unreadable) {
			throw new IllegalStateException(unreadable);
		}
	}

	/**
	 * Answers a list.
	 *
	 * @return the fixed lines
	 * @throws IOException if these lists fail
	 */
	private List<List<String>> answer() throws IOException {
		if (lines == null) {
			throw new IOException("unreadable list");
		}
		return lines;
	}

	/** {@inheritDoc} */
	@Override
	public List<List<String>> loadCopyData(ArchitectureMode mode, boolean formatStringFileRequested)
			throws IOException {
		return answer();
	}

	/** {@inheritDoc} */
	@Override
	public List<List<String>> loadCopyData(AOPMode mode, boolean formatStringFileRequested) throws IOException {
		return answer();
	}

	/** {@inheritDoc} */
	@Override
	public List<List<String>> loadLocalisationCopyData() throws IOException {
		return answer();
	}

	/** {@inheritDoc} */
	@Override
	public List<List<String>> loadPhobosCopyData() throws IOException {
		return answer();
	}

	/** {@inheritDoc} */
	@Override
	public List<List<String>> loadEditData(ArchitectureMode mode) throws IOException {
		return answer();
	}

	/** {@inheritDoc} */
	@Override
	public List<List<String>> loadEditData(AOPMode mode) throws IOException {
		return answer();
	}

	/** {@inheritDoc} */
	@Override
	public List<List<String>> loadPhobosEditData() throws IOException {
		return answer();
	}
}
