package de.tum.cit.ase.ares.api.securitytest.java;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URL;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks which places on the class path are searched for early test code.
 */
class PrecompileEarlyTestCodeTest {

	/**
	 * Java 17 names an archive for several Java versions among the folders, as
	 * JUnit 6 brings one. It is left out, and the folders stay.
	 *
	 * @param folder a folder of the test's own
	 * @throws Exception if an address is malformed
	 */
	@Test
	void onlyFoldersAreSearched(@TempDir Path folder) throws Exception {
		URL archive = new URL("jar:" + folder.resolve("library.jar").toUri() + "!/META-INF/versions/9/");

		assertThat(PrecompileEarlyTestCode.foldersAmong(List.of(archive, folder.toUri().toURL())))
				.containsExactly(folder);
	}
}
