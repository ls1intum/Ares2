package de.tum.cit.ase.ares.api.securitytest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TrustedTestClassResolverTest {

	@TempDir
	Path buildFolder;

	private Path classFile(String folder, String relative) throws IOException {
		Path file = buildFolder.resolve(folder).resolve(relative);
		Files.createDirectories(file.getParent());
		return Files.write(file, new byte[] { (byte) 0xCA, (byte) 0xFE });
	}

	@Test
	void unlistedClassFromTheTestOutputFolderIsFound() throws IOException {
		classFile("test-classes", "org/example/HiddenHelperTest.class");
		classFile("test-classes", "org/example/HiddenHelperTest$Nested.class");
		classFile("test-classes", "org/example/package-info.class");
		assertEquals(List.of("org.example.HiddenHelperTest"),
				TrustedTestClassResolver.testClassNamesIn(List.of(buildFolder.resolve("test-classes"))));
	}

	@Test
	void classFromTheMainOutputFolderIsNotFound() throws IOException {
		classFile("test-classes", "org/example/SortingTest.class");
		classFile("classes", "org/example/SortingTestHelper.class");
		List<String> names = TrustedTestClassResolver.testClassNamesIn(List.of(buildFolder.resolve("test-classes")));
		assertFalse(names.contains("org.example.SortingTestHelper"));
		assertTrue(names.contains("org.example.SortingTest"));
	}

	@Test
	void missingFolderAddsNothing() {
		assertEquals(List.of(), TrustedTestClassResolver.testClassNamesIn(List.of(buildFolder.resolve("absent"))));
	}

	@Test
	void symbolicLinkResolvesToItsRealFolder() throws IOException {
		classFile("test-classes", "org/example/LinkedTest.class");
		Path link = buildFolder.resolve("linked");
		try {
			Files.createSymbolicLink(link, buildFolder.resolve("test-classes"));
		} catch (UnsupportedOperationException | IOException exception) {
			Assumptions.abort("symbolic links are not available here");
		}
		assertEquals(List.of("org.example.LinkedTest"), TrustedTestClassResolver.testClassNamesIn(List.of(link)));
	}

	@Test
	void namesAreSortedAndUnique() throws IOException {
		classFile("a", "org/example/BTest.class");
		classFile("b", "org/example/ATest.class");
		classFile("b", "org/example/BTest.class");
		assertEquals(List.of("org.example.ATest", "org.example.BTest"),
				TrustedTestClassResolver.testClassNamesIn(List.of(buildFolder.resolve("a"), buildFolder.resolve("b"))));
	}
}
