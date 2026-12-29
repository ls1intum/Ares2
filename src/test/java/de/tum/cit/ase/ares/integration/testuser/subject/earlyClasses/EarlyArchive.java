package de.tum.cit.ase.ares.integration.testuser.subject.earlyClasses;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * An archive of the student that answers for itself, so only the prepared call
 * can refuse it.
 */
public class EarlyArchive extends ZipFile {

	/**
	 * Opens the archive.
	 *
	 * @param file the file
	 * @throws IOException if it cannot be opened
	 */
	public EarlyArchive(File file) throws IOException {
		super(file);
	}

	/**
	 * Names no entry.
	 *
	 * @return an empty list of entries
	 */
	@Override
	public Enumeration<? extends ZipEntry> entries() {
		return Collections.emptyEnumeration();
	}

	/**
	 * Lists the entries of an archive.
	 *
	 * @param archive the archive
	 */
	public static void list(ZipFile archive) {
		archive.entries();
	}
}
