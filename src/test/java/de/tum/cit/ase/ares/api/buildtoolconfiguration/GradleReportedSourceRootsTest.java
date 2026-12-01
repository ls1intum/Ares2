package de.tum.cit.ase.ares.api.buildtoolconfiguration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * How Ares reads the source-root report that {@code GradleSourceRoots.gradle}
 * hands a test run: which reports it takes, and which it refuses.
 */
class GradleReportedSourceRootsTest {

	/** The project the reports are read for. */
	@TempDir
	Path temporaryDirectory;

	/** The canonical project root. */
	private Path root;

	/**
	 * Canonicalises the project root, as {@code ProjectSourcesFinder} does.
	 */
	@BeforeEach
	void canonicaliseTheRoot() {
		root = BuildToolConfiguration.canonicalise(temporaryDirectory);
	}

	/**
	 * A value as the snippet writes it.
	 *
	 * @param value the plain value
	 * @return the percent-encoded value
	 */
	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	/**
	 * A complete valid report for this project, with test folder {@code checks} and
	 * main folder {@code assignment}.
	 *
	 * @return the report as start-up values
	 */
	private Map<String, String> validReport() {
		Map<String, String> values = new HashMap<>();
		values.put("ares.gradle.sourceRoots.version", "1");
		values.put("ares.gradle.projectDir", encode(root.toString()));
		values.put("ares.gradle.testSet", "test");
		values.put("ares.gradle.testSourceRoots", encode(root.resolve("checks").toString()));
		values.put("ares.gradle.testOutputRoot", encode(root.resolve("build/classes/java/test").toString()));
		values.put("ares.gradle.mainSourceRoots", encode(root.resolve("assignment").toString()));
		values.put("ares.gradle.mainOutputRoot", encode(root.resolve("build/classes/java/main").toString()));
		return values;
	}

	/**
	 * Without any report the outcome is absent, and a run without a policy is
	 * refused with the snippet to apply.
	 */
	@Test
	void refusesARunWithoutAReport() {
		GradleReportedSourceRoots.Report report = GradleReportedSourceRoots.parse(Map.of("java.version", "17"), root);

		assertEquals(GradleReportedSourceRoots.Outcome.ABSENT, report.outcome());
		SecurityException refusal = assertThrows(SecurityException.class, () -> report.requireValid(root));
		assertTrue(refusal.getMessage().contains("GradleSourceRoots.gradle"), refusal.getMessage());
	}

	/**
	 * A valid report gives exactly the folders Gradle reported that exist, the
	 * outputs as reported, and main as complete.
	 *
	 * @throws IOException if the folders cannot be created
	 */
	@Test
	void takesTheReportedFolders() throws IOException {
		Files.createDirectories(root.resolve("checks"));
		Files.createDirectories(root.resolve("assignment"));
		Map<String, String> values = validReport();
		values.put("ares.gradle.testSourceRoots",
				encode(root.resolve("checks").toString()) + "," + encode(root.resolve("src/test/java").toString()));

		GradleReportedSourceRoots.Report report = GradleReportedSourceRoots.parse(values, root);
		BuildToolConfiguration configuration = report.toConfiguration(root);

		assertTrue(report.isValid());
		assertEquals(List.of(root.resolve("checks")), configuration.testSourceRoots());
		assertEquals(List.of(root.resolve("assignment")), configuration.productionSourceRoots());
		assertEquals(root.resolve("build/classes/java/test"), configuration.testOutputRoot());
		assertTrue(configuration.productionRootsComplete());
	}

	/**
	 * A folder whose name holds a comma, a plus, a percent sign, a space and a
	 * non-ASCII letter stays one folder, since the list is split before it is
	 * decoded.
	 *
	 * @throws IOException if the folder cannot be created
	 */
	@Test
	void keepsSpecialCharactersInsideOneFolder() throws IOException {
		Path odd = Files.createDirectories(root.resolve("odd dir+%,\u00e4"));
		Map<String, String> values = validReport();
		values.put("ares.gradle.testSourceRoots", encode(odd.toString()) + "," + encode(odd.toString()));

		GradleReportedSourceRoots.Report report = GradleReportedSourceRoots.parse(values, root);

		assertEquals(List.of(odd, odd), report.testSources());
	}

	/**
	 * A colon, which Unix allows in a folder name, stays inside it too.
	 *
	 * @throws IOException if the folder cannot be created
	 */
	@Test
	@DisabledOnOs(OS.WINDOWS)
	void keepsAColonInsideOneFolder() throws IOException {
		Path odd = Files.createDirectories(root.resolve("x:y"));
		Map<String, String> values = validReport();
		values.put("ares.gradle.testSourceRoots", encode(odd.toString()));

		GradleReportedSourceRoots.Report report = GradleReportedSourceRoots.parse(values, root);

		assertEquals(List.of(odd), report.testSources());
	}

	/**
	 * An empty list is a list of no folders, not a malformed report.
	 */
	@Test
	void readsAnEmptyListAsNoFolders() {
		Map<String, String> values = validReport();
		values.put("ares.gradle.testSourceRoots", "");

		GradleReportedSourceRoots.Report report = GradleReportedSourceRoots.parse(values, root);

		assertTrue(report.isValid());
		assertEquals(List.of(), report.testSources());
	}

	/**
	 * A problem Gradle reports is refused with its reason, decoded.
	 */
	@Test
	void refusesTheProblemGradleReports() {
		Map<String, String> values = new HashMap<>(
				Map.of("ares.gradle.sourceRoots.version", "1", "ares.gradle.projectDir", encode(root.toString()),
						"ares.gradle.sourceRoots.problem", encode("main keeps classes outside its Java output")));

		GradleReportedSourceRoots.Report report = GradleReportedSourceRoots.parse(values, root);

		assertEquals(GradleReportedSourceRoots.Outcome.PROBLEM, report.outcome());
		SecurityException refusal = assertThrows(SecurityException.class, () -> report.requireValid(root));
		assertTrue(refusal.getMessage().contains("main keeps classes outside its Java output"), refusal.getMessage());
	}

	/**
	 * A report for another project never stands for this one.
	 *
	 * @throws IOException if the other project cannot be created
	 */
	@Test
	void refusesTheReportOfAnotherProject() throws IOException {
		Path other = Files.createDirectories(root.resolve("other"));
		Map<String, String> values = validReport();
		values.put("ares.gradle.projectDir", encode(other.toString()));

		GradleReportedSourceRoots.Report report = GradleReportedSourceRoots.parse(values, root);

		assertEquals(GradleReportedSourceRoots.Outcome.FOREIGN, report.outcome());
		assertFalse(report.isValid());
	}

	/**
	 * An unknown version, a missing value, a relative path, a broken escape, a
	 * report without its version, bytes that are not UTF-8, a value that was never
	 * encoded and an escape in non-ASCII digits are each malformed and refused.
	 */
	@Test
	void refusesMalformedReports() {
		Map<String, String> unknownVersion = validReport();
		unknownVersion.put("ares.gradle.sourceRoots.version", "2");
		Map<String, String> missingValue = validReport();
		missingValue.remove("ares.gradle.testSet");
		Map<String, String> relativePath = validReport();
		relativePath.put("ares.gradle.testSourceRoots", "checks");
		Map<String, String> brokenEscape = validReport();
		brokenEscape.put("ares.gradle.mainSourceRoots", "%zz");
		Map<String, String> withoutVersion = validReport();
		withoutVersion.remove("ares.gradle.sourceRoots.version");
		Map<String, String> brokenUtf8InAList = validReport();
		brokenUtf8InAList.put("ares.gradle.mainSourceRoots", encode(root.toString()) + "%2Fa%FF");
		Map<String, String> brokenUtf8InAValue = validReport();
		brokenUtf8InAValue.put("ares.gradle.testOutputRoot", encode(root.toString()) + "%2F%C3");
		Map<String, String> notEncoded = validReport();
		notEncoded.put("ares.gradle.testSet", "t\u00e4st");
		Map<String, String> wideDigits = validReport();
		wideDigits.put("ares.gradle.testSet", "%\uff14\uff11");

		for (Map<String, String> values : List.of(unknownVersion, missingValue, relativePath, brokenEscape,
				withoutVersion, brokenUtf8InAList, brokenUtf8InAValue, notEncoded, wideDigits)) {
			GradleReportedSourceRoots.Report report = GradleReportedSourceRoots.parse(values, root);

			assertEquals(GradleReportedSourceRoots.Outcome.MALFORMED, report.outcome(), values.toString());
			assertThrows(SecurityException.class, () -> report.requireValid(root));
		}
	}

	/**
	 * A malformed report names its defect through the catalogue, so the detail is
	 * in the language of the run like the message around it.
	 */
	@Test
	void namesTheDefectOfAMalformedReportThroughTheCatalogue() {
		Map<String, String> unknownVersion = validReport();
		unknownVersion.put("ares.gradle.sourceRoots.version", "2");
		Map<String, String> missingValue = validReport();
		missingValue.remove("ares.gradle.testSet");
		Map<String, String> relativePath = validReport();
		relativePath.put("ares.gradle.testSourceRoots", "checks");
		Map<String, String> brokenEscape = validReport();
		brokenEscape.put("ares.gradle.mainSourceRoots", "%zz");
		String notUtf8 = encode(root.toString()) + "%2F%C3";
		Map<String, String> brokenUtf8 = validReport();
		brokenUtf8.put("ares.gradle.testOutputRoot", notUtf8);

		assertEquals(Messages.localized("security.gradle.sourceroots.detail.version", "2"),
				GradleReportedSourceRoots.parse(unknownVersion, root).detail());
		assertEquals(Messages.localized("security.gradle.sourceroots.detail.missing", "ares.gradle.testSet"),
				GradleReportedSourceRoots.parse(missingValue, root).detail());
		assertEquals(Messages.localized("security.gradle.sourceroots.detail.relative", "checks"),
				GradleReportedSourceRoots.parse(relativePath, root).detail());
		assertEquals(Messages.localized("security.gradle.sourceroots.detail.encoding", "%zz"),
				GradleReportedSourceRoots.parse(brokenEscape, root).detail());
		assertEquals(Messages.localized("security.gradle.sourceroots.detail.charset", notUtf8),
				GradleReportedSourceRoots.parse(brokenUtf8, root).detail());
	}

	/**
	 * A report without one of its folder lists is malformed and names the list.
	 */
	@Test
	void refusesAReportWithoutAFolderList() {
		Map<String, String> values = validReport();
		values.remove("ares.gradle.mainSourceRoots");

		GradleReportedSourceRoots.Report report = GradleReportedSourceRoots.parse(values, root);

		assertEquals(GradleReportedSourceRoots.Outcome.MALFORMED, report.outcome());
		assertEquals(Messages.localized("security.gradle.sourceroots.detail.missing", "ares.gradle.mainSourceRoots"),
				report.detail());
	}

	/**
	 * A valid report hands out the main folders and both outputs it was read with.
	 *
	 * @throws IOException if the main folder cannot be created
	 */
	@Test
	void handsOutTheReportedFoldersAndOutputs() throws IOException {
		Files.createDirectories(root.resolve("assignment"));

		GradleReportedSourceRoots.Report report = GradleReportedSourceRoots.parse(validReport(), root);

		assertEquals(List.of(root.resolve("assignment")), report.mainSources());
		assertEquals(root.resolve("build/classes/java/main"), report.mainOutput());
		assertEquals(root.resolve("build/classes/java/test"), report.testOutput());
	}

	/**
	 * Escapes using the first and the last digit and letter of each hexadecimal
	 * range, in both cases, are decoded, and the last ASCII character is kept as
	 * written. The reported problem carries the decoded text.
	 */
	@Test
	void decodesEscapesAtTheEdgesOfEachHexRange() {
		Map<String, String> values = new HashMap<>(
				Map.of("ares.gradle.sourceRoots.version", "1", "ares.gradle.projectDir", encode(root.toString()),
						"ares.gradle.sourceRoots.problem", "%30%39%4a%4f%4A%4F\u007f"));

		GradleReportedSourceRoots.Report report = GradleReportedSourceRoots.parse(values, root);

		assertEquals(GradleReportedSourceRoots.Outcome.PROBLEM, report.outcome());
		assertEquals("09JOJO\u007f", report.detail());
	}

	/**
	 * An escape cut short at the end, an escape with a character just outside a
	 * hexadecimal range, and the first character beyond ASCII are refused as not
	 * encoded.
	 *
	 * @param written the test set value as written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "%", "%4", "a%4", "%4z", "%2/", "%3:", "%6`", "%6g", "%4@", "%4G", "\u0080" })
	void refusesAnIncompleteOrOutOfRangeEscape(String written) {
		Map<String, String> values = validReport();
		values.put("ares.gradle.testSet", written);

		GradleReportedSourceRoots.Report report = GradleReportedSourceRoots.parse(values, root);

		assertEquals(GradleReportedSourceRoots.Outcome.MALFORMED, report.outcome(), written);
		assertEquals(Messages.localized("security.gradle.sourceroots.detail.encoding", written), report.detail());
	}

	/**
	 * The utility class refuses to be built.
	 *
	 * @throws ReflectiveOperationException if the constructor is missing
	 */
	@Test
	void refusesToBeInstantiated() throws ReflectiveOperationException {
		Constructor<GradleReportedSourceRoots> constructor = GradleReportedSourceRoots.class.getDeclaredConstructor();
		constructor.setAccessible(true);
		InvocationTargetException thrown = assertThrows(InvocationTargetException.class, constructor::newInstance);
		SecurityException cause = assertInstanceOf(SecurityException.class, thrown.getCause());
		assertEquals(Messages.localized("security.general.utility.initialization", "GradleReportedSourceRoots"),
				cause.getMessage());
	}
}
