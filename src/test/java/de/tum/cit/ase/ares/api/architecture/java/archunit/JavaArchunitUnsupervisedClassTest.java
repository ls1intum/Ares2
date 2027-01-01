package de.tum.cit.ase.ares.api.architecture.java.archunit;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Which compiled production classes a Precompile exercise accepts: only the
 * file names count, so the files here hold no real bytecode.
 */
class JavaArchunitUnsupervisedClassTest {

	/** The supervised package. */
	private static final String SCOPE = "de.tum.cit.aet.scope";

	/** The build folder of a made-up exercise. */
	@TempDir
	private Path build;

	/**
	 * Writes a stand-in for a class file.
	 *
	 * @param output  the output folder, below the build folder
	 * @param file    the file below it
	 * @param content the content
	 * @throws IOException if it cannot be written
	 */
	private void put(String output, String file, String content) throws IOException {
		Path target = build.resolve(output).resolve(file);
		Files.createDirectories(target.getParent());
		Files.writeString(target, content);
	}

	/**
	 * Runs the check on the output of Java in the build folder.
	 *
	 * @param output   the output of Java, below the build folder
	 * @param exempted the exempted classes
	 */
	private void check(String output, String... exempted) {
		JavaArchunitSupervisedClasses.requireEveryClassSupervised(build.resolve(output), SCOPE, List.of(exempted));
	}

	/**
	 * Classes of the package and below, descriptors, exempted classes and files
	 * that are no classes pass, and so does a missing output.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void acceptsSupervisedClassesDescriptorsAndExemptedClasses() throws IOException {
		assertThatCode(() -> check("classes")).doesNotThrowAnyException();
		put("classes", "de/tum/cit/aet/scope/Main.class", "a");
		put("classes", "de/tum/cit/aet/scope/below/Helper$Inner.class", "a");
		put("classes", "module-info.class", "a");
		put("classes", "other/package-info.class", "a");
		put("classes", "other/ExemptedTest.class", "a");
		put("classes", "other/readme.txt", "a");

		assertThatCode(() -> check("classes", "other.ExemptedTest")).doesNotThrowAnyException();
	}

	/**
	 * A class elsewhere is refused by name: in another package, in one whose name
	 * only starts like the supervised one, in the default package, or with an
	 * unusual ending.
	 *
	 * @param file the class file
	 * @throws IOException if a file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "other/Outside.class", "de/tum/cit/aet/scopes/Outside.class", "Outside.class",
			"other/Outside.CLASS", "de/tum/cit/ase/ares/api/Outside.class" })
	void refusesAClassOutsideThePackage(String file) throws IOException {
		put("classes", "de/tum/cit/aet/scope/Main.class", "a");
		put("classes", file, "a");
		String name = file.substring(0, file.length() - ".class".length()).replace('/', '.');

		assertThatThrownBy(() -> check("classes")).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.policy.scope.class.unsupervised", name, SCOPE));
	}

	/**
	 * With Gradle the outputs of other languages and the resources count too, even
	 * when the output of Java is missing.
	 *
	 * @param output the further output folder
	 * @throws IOException if a file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "classes/kotlin/main", "resources/main" })
	void refusesAClassOutsideThePackageInAFurtherGradleOutput(String output) throws IOException {
		put(output, "other/Outside.class", "a");

		assertThatThrownBy(() -> check("classes/java/main")).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.policy.scope.class.unsupervised", "other.Outside", SCOPE));
	}

	/**
	 * A class of the package among the resources passes only as an equal copy of
	 * the compiled one. Another language's own class of the package passes.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void acceptsOnlyAnEqualCopyAmongTheResources() throws IOException {
		put("classes/java/main", "de/tum/cit/aet/scope/Main.class", "a");
		put("classes/kotlin/main", "de/tum/cit/aet/scope/Other.class", "a");
		put("resources/main", "de/tum/cit/aet/scope/Main.class", "a");
		assertThatCode(() -> check("classes/java/main")).doesNotThrowAnyException();

		put("resources/main", "de/tum/cit/aet/scope/Main.class", "b");
		assertThatThrownBy(() -> check("classes/java/main")).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.policy.scope.class.further.output", SCOPE + ".Main", SCOPE,
						build.resolve("resources/main")));
	}

	/**
	 * A link inside the output may lead to classes elsewhere, so it is refused.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	@DisabledOnOs(OS.WINDOWS)
	void refusesALinkInTheOutput() throws IOException {
		put("elsewhere", "Outside.class", "a");
		put("classes", "de/tum/cit/aet/scope/Main.class", "a");
		Files.createSymbolicLink(build.resolve("classes/other"), build.resolve("elsewhere"));

		assertThatThrownBy(() -> check("classes")).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.scope.output.unreadable", build.resolve("classes")));
	}
}
