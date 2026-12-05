package de.tum.cit.ase.ares.api.structural.testutils;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.AresConfiguration;
import de.tum.cit.ase.ares.api.structural.ScannedProject;

/**
 * Checks what the class name scanner of the structural check reports for a
 * small project on disk: the expected class in the right place, in the wrong
 * place, several times, with wrong case, with a typo, or not at all.
 */
class ClassNameScannerProjectTest {

	/**
	 * A fixed modification time, in whole seconds so every file system keeps it.
	 */
	private static final long FIRST_TIME = 1_000_000_000_000L;

	/** A second fixed modification time, well apart from the first. */
	private static final long SECOND_TIME = 1_000_000_100_000L;

	/** The folder the scanned project is written to. */
	@TempDir
	Path root;

	/**
	 * Scans a project made of the given files for the expected class.
	 *
	 * @param files       the files, by path below the source folder
	 * @param className   the expected class name
	 * @param packageName the expected package name
	 * @return the scan result
	 * @throws IOException if the project cannot be written
	 */
	private ScanResult scan(Map<String, String> files, String className, String packageName) throws IOException {
		try (var ignored = ScannedProject.open(root, files)) {
			return new ClassNameScanner(className, packageName).getScanResult();
		}
	}

	/**
	 * Scans a project made of one file declaring one class.
	 *
	 * @param path        the file's path below the source folder
	 * @param declared    the class the file declares
	 * @param className   the expected class name
	 * @param packageName the expected package name
	 * @return the scan result
	 * @throws IOException if the project cannot be written
	 */
	private ScanResult scanOne(String path, String declared, String className, String packageName) throws IOException {
		return scan(Map.of(path, "class " + declared + " {}"), className, packageName);
	}

	/**
	 * Asserts a scan result type and message.
	 *
	 * @param result  the scan result
	 * @param type    the expected type
	 * @param message the expected message
	 */
	private static void assertResult(ScanResult result, ScanResultType type, String message) {
		assertThat(result.getResult()).isEqualTo(type);
		assertThat(result.getMessage()).isEqualTo(message);
	}

	/**
	 * The expected class in the expected package is found there.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void correctNameInTheCorrectPlace() throws IOException {
		assertResult(scanOne("a/b/Alpha.java", "Alpha", "Alpha", "a.b"), ScanResultType.CORRECT_NAME_CORRECT_PLACE,
				localized("structural.scan.correctNameCorrectPlace", "Alpha"));
	}

	/**
	 * The expected class in another package is reported as misplaced.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void correctNameInTheWrongPlace() throws IOException {
		assertResult(scanOne("x/Alpha.java", "Alpha", "Alpha", "a.b"), ScanResultType.CORRECT_NAME_MISPLACED,
				localized("structural.scan.correctNameMisplaced", "Alpha", "[x]"));
	}

	/**
	 * The expected class in two packages is reported as present several times.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void correctNameSeveralTimes() throws IOException {
		var result = scan(Map.of("x/Alpha.java", "class Alpha {}", "y/Alpha.java", "class Alpha {}"), "Alpha", "a.b");
		assertThat(result.getResult()).isEqualTo(ScanResultType.CORRECT_NAME_MULTIPLE);
		assertThat(result.getMessage()).isIn(localized("structural.scan.correctNameMultiple", "Alpha", "[x, y]"),
				localized("structural.scan.correctNameMultiple", "Alpha", "[y, x]"));
	}

	/**
	 * A class differing only in case is reported as having the wrong case.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void wrongCaseInTheCorrectPlace() throws IOException {
		assertResult(scanOne("a/b/ALPHA.java", "ALPHA", "Alpha", "a.b"), ScanResultType.WRONG_CASE_CORRECT_PLACE,
				localized("structural.scan.wrongCaseCorrectPlace", "Alpha", "ALPHA"));
	}

	/**
	 * A class with the wrong case in another package is reported as both.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void wrongCaseInTheWrongPlace() throws IOException {
		assertResult(scanOne("x/ALPHA.java", "ALPHA", "Alpha", "a.b"), ScanResultType.WRONG_CASE_MISPLACED,
				localized("structural.scan.wrongCaseMisplaced", "Alpha", "a.b", "ALPHA", "[x]"));
	}

	/**
	 * A class with the wrong case in two packages is reported as present several
	 * times.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void wrongCaseSeveralTimes() throws IOException {
		var result = scan(Map.of("x/ALPHA.java", "class ALPHA {}", "y/ALPHA.java", "class ALPHA {}"), "Alpha", "a.b");
		assertThat(result.getResult()).isEqualTo(ScanResultType.WRONG_CASE_MULTIPLE);
		assertThat(result.getMessage()).isIn(
				localized("structural.scan.wrongCaseMultiple", "Alpha", "a.b", "ALPHA", "[x, y]"),
				localized("structural.scan.wrongCaseMultiple", "Alpha", "a.b", "ALPHA", "[y, x]"));
	}

	/**
	 * A class with a typo in its name is reported as misspelled.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void typoInTheCorrectPlace() throws IOException {
		assertResult(scanOne("a/b/Alpah.java", "Alpah", "Alpha", "a.b"), ScanResultType.TYPOS_CORRECT_PLACE,
				localized("structural.scan.typosCorrectPlace", "Alpha", "Alpah"));
	}

	/**
	 * A class with a typo in another package is reported as both.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void typoInTheWrongPlace() throws IOException {
		assertResult(scanOne("x/Alpah.java", "Alpah", "Alpha", "a.b"), ScanResultType.TYPOS_MISPLACED,
				localized("structural.scan.typosMisplaced", "Alpha", "a.b", "Alpah", "[x]"));
	}

	/**
	 * A class with a typo in two packages is reported as present several times.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void typoSeveralTimes() throws IOException {
		var result = scan(Map.of("x/Alpah.java", "class Alpah {}", "y/Alpah.java", "class Alpah {}"), "Alpha", "a.b");
		assertThat(result.getResult()).isEqualTo(ScanResultType.TYPOS_MULTIPLE);
		assertThat(result.getMessage()).isIn(
				localized("structural.scan.typosMultiple", "Alpha", "a.b", "Alpah", "[x, y]"),
				localized("structural.scan.typosMultiple", "Alpha", "a.b", "Alpah", "[y, x]"));
	}

	/**
	 * A class with an unrelated name is not found, and an empty expected package is
	 * described as the default package.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void unrelatedNameIsNotFound() throws IOException {
		assertResult(scanOne("a/b/Zebra.java", "Zebra", "Alpha", ""), ScanResultType.NOTFOUND,
				localized("structural.scan.notFound", "Alpha", localized("structural.scan.defaultPackage")));
	}

	/**
	 * A Kotlin file counts as a class named after the file.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void kotlinFileIsNamedAfterTheFile() throws IOException {
		assertThat(scan(Map.of("a/Beta.kt", "class Beta"), "Beta", "a").getResult())
				.isEqualTo(ScanResultType.CORRECT_NAME_CORRECT_PLACE);
	}

	/**
	 * A nested class is found under its name joined to its enclosing class.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void nestedClassIsFoundUnderItsJoinedName() throws IOException {
		assertThat(
				scan(Map.of("a/Outer.java", "class Outer { static class Inner {} }"), "Outer.Inner", "a").getResult())
						.isEqualTo(ScanResultType.CORRECT_NAME_CORRECT_PLACE);
	}

	/**
	 * A file that cannot be parsed at all counts as a class named after the file,
	 * not after the class it tries to declare.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void unparsableFileIsNamedAfterTheFile() throws IOException {
		assertThat(
				scan(Map.of("a/Broken.java", "class Other { String s = \"unterminated; }"), "Broken", "a").getResult())
						.isEqualTo(ScanResultType.CORRECT_NAME_CORRECT_PLACE);
	}

	/**
	 * An unchanged modification time is served from the cache, and a new one makes
	 * the scanner read the file again. This checks the cache key, not that names
	 * from an edited file with its old time are right.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void modificationTimeDecidesWhetherTheFileIsReadAgain() throws IOException {
		var file = root.resolve("src/a/Alpha.java");
		try (var ignored = ScannedProject.open(root, Map.of("a/Alpha.java", "class Alpha {}"))) {
			setModificationTime(file, FIRST_TIME);
			assertThat(new ClassNameScanner("Alpha", "a").getScanResult().getResult())
					.isEqualTo(ScanResultType.CORRECT_NAME_CORRECT_PLACE);
			Files.writeString(file, "class Zebra {}", StandardCharsets.UTF_8);
			setModificationTime(file, FIRST_TIME);
			assertThat(new ClassNameScanner("Alpha", "a").getScanResult().getResult())
					.isEqualTo(ScanResultType.CORRECT_NAME_CORRECT_PLACE);
			setModificationTime(file, SECOND_TIME);
			assertThat(new ClassNameScanner("Alpha", "a").getScanResult().getResult())
					.isEqualTo(ScanResultType.NOTFOUND);
			assertThat(new ClassNameScanner("Zebra", "a").getScanResult().getResult())
					.isEqualTo(ScanResultType.CORRECT_NAME_CORRECT_PLACE);
		}
	}

	/**
	 * Sets a file's modification time and checks the file system kept it exactly.
	 *
	 * @param file   the file
	 * @param millis the modification time
	 */
	private static void setModificationTime(Path file, long millis) {
		assertThat(file.toFile().setLastModified(millis)).isTrue();
		assertThat(file.toFile().lastModified()).isEqualTo(millis);
	}

	/**
	 * The project points Ares back at the earlier build files when it is closed,
	 * also when the work inside it failed.
	 *
	 * @throws IOException if the project cannot be written
	 */
	@Test
	void projectRestoresTheBuildFilesAresUsedBefore() throws IOException {
		var pom = AresConfiguration.getPomXmlPath();
		var gradle = AresConfiguration.getBuildGradlePath();
		try (var ignored = ScannedProject.open(root.resolve("normal"), Map.of())) {
			assertThat(AresConfiguration.getPomXmlPath()).isNotEqualTo(pom);
		}
		assertThat(AresConfiguration.getPomXmlPath()).isEqualTo(pom);
		assertThat(AresConfiguration.getBuildGradlePath()).isEqualTo(gradle);
		assertThatThrownBy(() -> {
			try (var ignored = ScannedProject.open(root.resolve("failing"), Map.of())) {
				throw new IllegalStateException("inside");
			}
		}).hasMessage("inside");
		assertThat(AresConfiguration.getPomXmlPath()).isEqualTo(pom);
		assertThat(AresConfiguration.getBuildGradlePath()).isEqualTo(gradle);
	}

	/** The deprecated accessors read and write the build file paths Ares uses. */
	@Test
	@SuppressWarnings("deprecation")
	void deprecatedAccessorsUseTheConfiguration() {
		var pom = AresConfiguration.getPomXmlPath();
		var gradle = AresConfiguration.getBuildGradlePath();
		try {
			ClassNameScanner.setPomXmlPath("other-pom.xml");
			ClassNameScanner.setBuildGradlePath("other.gradle");
			assertThat(AresConfiguration.getPomXmlPath()).isEqualTo("other-pom.xml");
			assertThat(ClassNameScanner.getPomXmlPath()).isEqualTo("other-pom.xml");
			assertThat(AresConfiguration.getBuildGradlePath()).isEqualTo("other.gradle");
			assertThat(ClassNameScanner.getBuildGradlePath()).isEqualTo("other.gradle");
		} finally {
			AresConfiguration.setPomXmlPath(pom);
			AresConfiguration.setBuildGradlePath(gradle);
		}
	}

	/**
	 * A missing or blank package is described as the default package, others by
	 * name.
	 */
	@Test
	void packageDescriptionNamesTheDefaultPackage() {
		var defaultPackage = localized("structural.scan.defaultPackage");
		assertThat(ClassNameScanner.describePackageNameLocalized(null)).isEqualTo(defaultPackage);
		assertThat(ClassNameScanner.describePackageNameLocalized("")).isEqualTo(defaultPackage);
		assertThat(ClassNameScanner.describePackageNameLocalized(" ")).isEqualTo(defaultPackage);
		assertThat(ClassNameScanner.describePackageNameLocalized("a.b")).isEqualTo("a.b");
	}

	/** A length difference of exactly two is still checked, three is not. */
	@Test
	void lengthDifferenceOfTwoIsStillAMisspelling() {
		assertThat(ClassNameScanner.isMisspelledWithHighProbability("Account", "Accountxx")).isTrue();
		assertThat(ClassNameScanner.isMisspelledWithHighProbability("Account", "Accountxxx")).isFalse();
	}

	/**
	 * One edit is a typo once the longer name has three characters, not with two,
	 * even where the similarity scores alone would say otherwise.
	 */
	@Test
	void oneEditIsATypoFromThreeCharacters() {
		assertThat(ClassNameScanner.isMisspelledWithHighProbability("abc", "abd")).isTrue();
		assertThat(ClassNameScanner.isMisspelledWithHighProbability("ab", "ac")).isFalse();
	}

	/**
	 * A normalised Levenshtein similarity of exactly 0.9 is not enough. The two
	 * names differ in two places and have a Jaro-Winkler similarity below 0.9.
	 */
	@Test
	void levenshteinSimilarityOfExactlyNineTenthsIsNotEnough() {
		assertThat(ClassNameScanner.isMisspelledWithHighProbability("baaaaaababaabbbaabaa", "cabaaaababaabbbaabaa"))
				.isFalse();
	}
}
