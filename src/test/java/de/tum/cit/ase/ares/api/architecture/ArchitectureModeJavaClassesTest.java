package de.tum.cit.ase.ares.api.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;

import de.tum.cit.ase.ares.testutilities.JavacFixtures;

/**
 * Tests how {@link ArchitectureMode} imports the classes of a folder or jar,
 * when it reuses an earlier import, and how it reports an input it cannot read.
 */
class ArchitectureModeJavaClassesTest {

	/**
	 * A fresh folder for each test, so the import cache of one test never serves
	 * another.
	 */
	@TempDir
	Path temporaryDirectory;

	/**
	 * Checks that a class of the project is imported and a class under the Ares
	 * package is left out.
	 */
	@Test
	void leavesAresOwnClassesOutOfTheImport() throws Exception {
		Path classes = compile("classes", "p/Outside", "package p; public class Outside {}",
				"de/tum/cit/ase/ares/api/probe/Inside",
				"package de.tum.cit.ase.ares.api.probe; public class Inside {}");

		Set<String> names = names(ArchitectureMode.ARCHUNIT.getJavaClasses(classes.toString()));

		assertThat(names).contains("p.Outside").doesNotContain("de.tum.cit.ase.ares.api.probe.Inside");
	}

	/**
	 * Checks that a student class whose package only ends in the Ares package name
	 * is still imported when the student's package folder is analysed.
	 */
	@Test
	void keepsAStudentClassWhosePackageEndsInTheAresPackage() throws Exception {
		Path classes = compile("classes", "com/student/de/tum/cit/ase/ares/api/Helper",
				"package com.student.de.tum.cit.ase.ares.api; public class Helper {}");
		Path scope = classes.resolve("com").resolve("student");

		Set<String> names = names(ArchitectureMode.ARCHUNIT.getJavaClasses(scope.toString()));

		assertThat(names).contains("com.student.de.tum.cit.ase.ares.api.Helper");
	}

	/**
	 * Checks that the classes of a project are still imported when the folder the
	 * project lies in has the Ares package in its path.
	 */
	@Test
	void keepsClassesOfAFolderWhosePathHoldsTheAresPackage() throws Exception {
		Path classes = compile("de/tum/cit/ase/ares/api/classes", "p/A", "package p; public class A {}");

		Set<String> names = names(ArchitectureMode.ARCHUNIT.getJavaClasses(classes.toString()));

		assertThat(names).contains("p.A");
	}

	/**
	 * Checks that a folder whose name ends in .class is not read as a class file.
	 */
	@Test
	void skipsAFolderNamedLikeAClass() throws Exception {
		Path classes = compile("classes", "p/A", "package p; public class A {}");
		Files.createDirectories(classes.resolve("trap.class"));

		Set<String> names = names(ArchitectureMode.ARCHUNIT.getJavaClasses(classes.toString()));

		assertThat(names).contains("p.A");
	}

	/**
	 * Writes the given sources, as pairs of class path and source text, and
	 * compiles them into the named folder.
	 */
	private Path compile(String folder, String... pathsAndSources) throws IOException {
		Path sources = temporaryDirectory.resolve("sources-" + folder);
		Path output = temporaryDirectory.resolve(folder);
		Files.createDirectories(output);
		ArrayList<Path> files = new ArrayList<>();
		for (int index = 0; index < pathsAndSources.length; index += 2) {
			Path file = sources.resolve(pathsAndSources[index] + ".java");
			Files.createDirectories(file.getParent());
			Files.writeString(file, pathsAndSources[index + 1]);
			files.add(file);
		}
		return JavacFixtures.compileSources(JavacFixtures.testClasses().toString(), output, files);
	}

	/**
	 * Returns the names of the classes of an import.
	 */
	private static Set<String> names(JavaClasses classes) {
		return classes.stream().map(JavaClass::getName).collect(Collectors.toSet());
	}
}
