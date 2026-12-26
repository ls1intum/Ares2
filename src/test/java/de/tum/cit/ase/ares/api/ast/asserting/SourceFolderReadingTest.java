package de.tum.cit.ase.ares.api.ast.asserting;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.github.javaparser.ParserConfiguration.LanguageLevel;

import de.tum.cit.ase.ares.api.ast.AstSourceFiles;
import de.tum.cit.ase.ares.api.ast.type.LoopType;

/**
 * Checks which files both abstract syntax tree checks read: only the Java files
 * the build compiles, in hidden, oddly named and linked folders too, each once,
 * and that a Java file they cannot parse makes them fail instead of pass.
 */
class SourceFolderReadingTest {

	/**
	 * The language level of every check here.
	 */
	private static final LanguageLevel LEVEL = LanguageLevel.JAVA_17;

	/**
	 * Class {@code p.A} without loops and without recursion.
	 */
	private static final String CLEAN = "package p;\nclass A {\n  void a() { }\n}\n";

	/**
	 * Class {@code p.A} with a loop and a method calling itself.
	 */
	private static final String LOOP_AND_RECURSION = "package p;\nclass A {\n  void a() { for (;;) { a(); } }\n}\n";

	/**
	 * Bytes that are not text in any encoding the build reads sources in.
	 */
	private static final byte[] BINARY = { (byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, (byte) 0xFF };

	/**
	 * A fresh folder for the files of one test.
	 */
	@TempDir
	Path directory;

	/**
	 * Runs the loop check on a folder.
	 *
	 * @param folder the folder
	 * @return the check, for chaining
	 */
	private static UnwantedNodesAssert loops(Path folder) {
		return UnwantedNodesAssert.assertThatSourcesIn(folder).withLanguageLevel(LEVEL).hasNo(LoopType.ANY);
	}

	/**
	 * Runs the check for unwanted recursion on a folder.
	 *
	 * @param folder the folder
	 */
	private static void noRecursion(Path folder) {
		UnwantedRecursionAssert.assertThatSourcesIn(folder).withLanguageLevel(LEVEL).hasNoRecursion();
	}

	/**
	 * Creates a symbolic link, or skips the test where the file system cannot.
	 *
	 * @param link   the link to create
	 * @param target what it points to
	 */
	private static void link(Path link, Path target) {
		try {
			Files.createDirectories(link.getParent());
			Files.createSymbolicLink(link, target);
		} catch (IOException | UnsupportedOperationException e) {
			Assumptions.abort("symbolic links cannot be created here: " + e);
		}
	}

	/**
	 * Files that are no Java sources, and Java-named files the build never
	 * compiles, are never read, so they cannot break either check.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void ignoresEverythingTheBuildDoesNotCompile() throws IOException {
		AstSourceFiles.write(directory, "p/A.java", CLEAN);
		AstSourceFiles.write(directory, "p/notes.txt", "for (;;) { } and a() calling a()");
		AstSourceFiles.write(directory, "README.md", "# for (;;) { }");
		AstSourceFiles.write(directory, "p/A.java.bak", "class { for");
		Files.write(directory.resolve("p/A.class"), BINARY);
		Files.write(directory.resolve("p/image.png"), BINARY);
		Files.write(directory.resolve("p/._A.java"), BINARY);
		Files.write(directory.resolve("p/.#A.java"), BINARY);
		Files.createDirectories(directory.resolve("p/Folder.java"));
		Files.createDirectories(directory.resolve(".git/objects"));
		Files.write(directory.resolve(".git/objects/B.java"), BINARY);

		assertThatCode(() -> loops(directory)).doesNotThrowAnyException();
		assertThatCode(() -> noRecursion(directory)).doesNotThrowAnyException();
	}

	/**
	 * A package description and a module description are read and pass.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void acceptsPackageAndModuleDescriptions() throws IOException {
		AstSourceFiles.write(directory, "p/A.java", CLEAN);
		AstSourceFiles.write(directory, "p/package-info.java", "/** A package. */\npackage p;\n");
		AstSourceFiles.write(directory, "module-info.java", "module m {\n  exports p;\n}\n");

		assertThatCode(() -> loops(directory)).doesNotThrowAnyException();
		assertThatCode(() -> noRecursion(directory)).doesNotThrowAnyException();
	}

	/**
	 * A Java file that does not parse, or uses a construct the chosen language
	 * level lacks, fails every check with its file and place, never with the
	 * parser's text, which could quote the file.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void failsEveryCheckOnAFileThatDoesNotParse() throws IOException {
		AstSourceFiles.write(directory, "broken/p/A.java", CLEAN);
		Path broken = AstSourceFiles.write(directory, "broken/p/B.java",
				"package p;\nclass B {\n  int x = SECRET_TOKEN +;\n}\n");
		AstSourceFiles.write(directory, "record/p/R.java", "package p;\nrecord R(int a) { }\n");

		List<Runnable> checks = List.of(() -> loops(directory.resolve("broken")),
				() -> noRecursion(directory.resolve("broken")), () -> UnwantedRecursionAssert
						.assertThatSourcesIn(directory.resolve("broken")).withLanguageLevel(LEVEL).hasRecursion());
		for (Runnable check : checks) {
			assertThatThrownBy(check::run).isInstanceOf(AssertionError.class)
					.hasMessageContaining(localized("ast.source.rejected")).hasMessageContaining(broken.toString())
					.hasMessageNotContaining("SECRET_TOKEN");
		}
		assertThatThrownBy(() -> UnwantedRecursionAssert.assertThatSourcesIn(directory.resolve("record"))
				.withLanguageLevel(LanguageLevel.JAVA_11).hasNoRecursion()).isInstanceOf(AssertionError.class)
						.hasMessageContaining(localized("ast.source.rejected"));
	}

	/**
	 * Hidden folders and folders whose names are no Java names are read by both
	 * checks, and a call into a class in such a folder is followed.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void readsHiddenAndOddlyNamedFolders() throws IOException {
		AstSourceFiles.write(directory, "hidden/.x/p/A.java", LOOP_AND_RECURSION);
		AstSourceFiles.write(directory, "odd/helper-x/p/A.java", LOOP_AND_RECURSION);
		AstSourceFiles.write(directory, "across/p/A.java", "package p;\nclass A {\n  static void a() { H.h(); }\n}\n");
		AstSourceFiles.write(directory, "across/helper-x/H.java",
				"package p;\nclass H {\n  static void h() { A.a(); }\n}\n");

		for (String folder : List.of("hidden", "odd")) {
			assertThatThrownBy(() -> loops(directory.resolve(folder))).isInstanceOf(AssertionError.class)
					.hasMessageContaining(localized("ast.method.has_no"));
			assertThatThrownBy(() -> noRecursion(directory.resolve(folder))).isInstanceOf(AssertionError.class)
					.hasMessageContaining(localized("ast.method.has_no"));
		}
		assertThatThrownBy(() -> noRecursion(directory.resolve("across"))).isInstanceOf(AssertionError.class)
				.hasMessageContaining(localized("ast.method.has_no"));
	}

	/**
	 * Two files declaring the same type fail the recursion check, so neither can
	 * stand in for the other when calls are looked up.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void failsOnTwoFilesDeclaringTheSameType() throws IOException {
		AstSourceFiles.write(directory, "p/A.java", CLEAN);
		AstSourceFiles.write(directory, "copy/A.java", CLEAN);

		assertThatThrownBy(() -> noRecursion(directory)).isInstanceOf(AssertionError.class)
				.hasMessageContaining(localized("ast.source.rejected")).hasMessageContaining("p.A");
	}

	/**
	 * A linked folder and a linked file are read, and a file inside the checked
	 * folder is reported under its own path, once, even if a link also reaches it.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void followsLinksAndReadsEachFileOnce() throws IOException {
		Path root = Files.createDirectories(directory.resolve("root"));
		Path outside = AstSourceFiles.write(directory, "outside/p/A.java", LOOP_AND_RECURSION);
		link(root.resolve("lib"), outside.getParent().getParent());
		assertThatThrownBy(() -> loops(root)).isInstanceOf(AssertionError.class)
				.hasMessageContaining(root.resolve("lib").resolve("p").resolve("A.java").toString());

		Path files = Files.createDirectories(directory.resolve("files"));
		link(files.resolve("A.java"), outside);
		assertThatThrownBy(() -> loops(files)).isInstanceOf(AssertionError.class)
				.hasMessageContaining(files.resolve("A.java").toString());

		Path twice = Files.createDirectories(directory.resolve("twice"));
		Path own = AstSourceFiles.write(twice, "z/A.java", LOOP_AND_RECURSION);
		link(twice.resolve("a/link"), twice.resolve("z"));
		Throwable failure = catchThrowable(() -> loops(twice));
		assertThat(failure).hasMessageContaining(own.toString());
		assertThat(failure.getMessage().split("A\\.java", -1)).hasSize(2);
	}

	/**
	 * A link back to a folder above it and a broken link end the search instead of
	 * looping or failing.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void endsOnLinkLoopsAndBrokenLinks() throws IOException {
		AstSourceFiles.write(directory, "p/A.java", CLEAN);
		link(directory.resolve("p/up"), directory);
		link(directory.resolve("p/gone.java"), directory.resolve("missing.java"));

		assertThatCode(() -> loops(directory)).doesNotThrowAnyException();
		assertThatCode(() -> noRecursion(directory)).doesNotThrowAnyException();
	}
}
