package de.tum.cit.ase.ares.integration.testuser.subject.presets.specificFileReads;

import java.nio.file.Files;
import java.nio.file.Path;

/** Student code for the SPECIFIC_FILE_READS preset. */
public final class SpecificFileReadsPenguin {

	/** Not instantiable. */
	private SpecificFileReadsPenguin() {
	}

	/**
	 * Uses the library the way an exercise does.
	 *
	 * @return a value derived from it.
	 * @throws Exception if the library fails.
	 */
	public static String use() throws Exception {
		return Files.readString(Path.of(
				"src/test/java/de/tum/cit/ase/ares/integration/testuser/subject/presets/specificFileReads/data.txt"));
	}
}
