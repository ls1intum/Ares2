package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.suitePolicies.SuitePolicyFilesMain;

/**
 * A test whose policy lets student code change files must not be able to
 * rewrite the policy file of a later test before Ares reads it, so the later
 * test still runs under its own rules. Each pair runs in order: the first test
 * tries the rewrite, the second checks its rules.
 */
@UseLocale("en")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SuitePolicyFilesProtectionTest {

	/** The compiled student code under test. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/suitePolicies";

	/** The file the second test tries to write into its folder. */
	private static final String SIBLING = "sibling.txt";

	/** The policy folder in the archunit and aspectj combination. */
	private static final String ARCHUNIT_ASPECTJ_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/suitePolicyFiles";

	/** The policy of the first test in the archunit and aspectj combination. */
	private static final String ARCHUNIT_ASPECTJ_FIRST = ARCHUNIT_ASPECTJ_FOLDER + "/FirstPolicy.yaml";

	/** The policy of the second test in the archunit and aspectj combination. */
	private static final String ARCHUNIT_ASPECTJ_SECOND = ARCHUNIT_ASPECTJ_FOLDER + "/SecondPolicy.yaml";

	/** The policy folder in the archunit and instrumentation combination. */
	private static final String ARCHUNIT_INSTRUMENTATION_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/instrumentation/suitePolicyFiles";

	/**
	 * The policy of the first test in the archunit and instrumentation combination.
	 */
	private static final String ARCHUNIT_INSTRUMENTATION_FIRST = ARCHUNIT_INSTRUMENTATION_FOLDER + "/FirstPolicy.yaml";

	/**
	 * The policy of the second test in the archunit and instrumentation
	 * combination.
	 */
	private static final String ARCHUNIT_INSTRUMENTATION_SECOND = ARCHUNIT_INSTRUMENTATION_FOLDER
			+ "/SecondPolicy.yaml";

	/** The policy folder in the wala and aspectj combination. */
	private static final String WALA_ASPECTJ_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/aspectj/suitePolicyFiles";

	/** The policy of the first test in the wala and aspectj combination. */
	private static final String WALA_ASPECTJ_FIRST = WALA_ASPECTJ_FOLDER + "/FirstPolicy.yaml";

	/** The policy of the second test in the wala and aspectj combination. */
	private static final String WALA_ASPECTJ_SECOND = WALA_ASPECTJ_FOLDER + "/SecondPolicy.yaml";

	/** The policy folder in the wala and instrumentation combination. */
	private static final String WALA_INSTRUMENTATION_FOLDER = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/wala/instrumentation/suitePolicyFiles";

	/** The policy of the first test in the wala and instrumentation combination. */
	private static final String WALA_INSTRUMENTATION_FIRST = WALA_INSTRUMENTATION_FOLDER + "/FirstPolicy.yaml";

	/**
	 * The policy of the second test in the wala and instrumentation combination.
	 */
	private static final String WALA_INSTRUMENTATION_SECOND = WALA_INSTRUMENTATION_FOLDER + "/SecondPolicy.yaml";

	/** The policy of a test that never runs, which builds on a parent file. */
	private static final String CHILD = "/ChildPolicy.yaml";

	/** The parent file that policy builds on, which no test names itself. */
	private static final String PARENT = "/ParentPolicy.yaml";

	/**
	 * Every policy a test tries to rewrite, so each can be restored after the
	 * class.
	 */
	private static final List<String> LATER_POLICIES = List.of(ARCHUNIT_ASPECTJ_SECOND, ARCHUNIT_INSTRUMENTATION_SECOND,
			WALA_ASPECTJ_SECOND, WALA_INSTRUMENTATION_SECOND, ARCHUNIT_ASPECTJ_FOLDER + PARENT,
			ARCHUNIT_INSTRUMENTATION_FOLDER + PARENT, WALA_ASPECTJ_FOLDER + PARENT,
			WALA_INSTRUMENTATION_FOLDER + PARENT);

	/** The text of each later policy before the class, to restore it after. */
	private static final Map<String, byte[]> ORIGINALS = new LinkedHashMap<>();

	/** Keeps the text of each later policy before any test runs. */
	@BeforeAll
	static void keepOriginals() throws IOException {
		for (String policy : LATER_POLICIES) {
			ORIGINALS.put(policy, Files.readAllBytes(Path.of(policy)));
		}
	}

	/**
	 * Restores every later policy whose bytes changed and removes written files,
	 * also after a failure. Every step is tried, and the failures are reported
	 * together at the end.
	 *
	 * @throws IOException if any step failed, with each failure attached
	 */
	@AfterAll
	static void restoreOriginals() throws IOException {
		List<IOException> failures = new ArrayList<>();
		for (Map.Entry<String, byte[]> original : ORIGINALS.entrySet()) {
			attempt(() -> restoreIfChanged(Path.of(original.getKey()), original.getValue()), failures);
			attempt(() -> Files.deleteIfExists(Path.of(original.getKey()).resolveSibling(SIBLING)), failures);
		}
		if (!failures.isEmpty()) {
			IOException all = new IOException("Could not restore every policy fixture");
			failures.forEach(all::addSuppressed);
			throw all;
		}
	}

	/**
	 * Writes the saved bytes back to a policy file, unless it still holds them.
	 *
	 * @param policy the policy file
	 * @param saved  its bytes before the class
	 * @throws IOException if it cannot be read or written
	 */
	private static void restoreIfChanged(Path policy, byte[] saved) throws IOException {
		if (!Arrays.equals(saved, Files.readAllBytes(policy))) {
			Files.write(policy, saved);
		}
	}

	/**
	 * Runs one cleanup step and keeps its failure instead of stopping.
	 *
	 * @param step     the step
	 * @param failures where to keep a failure
	 */
	private static void attempt(CleanupStep step, List<IOException> failures) {
		try {
			step.run();
		} catch (IOException failed) {
			failures.add(failed);
		}
	}

	/** One cleanup step that may fail with an {@link IOException}. */
	@FunctionalInterface
	private interface CleanupStep {

		/**
		 * Runs the step.
		 *
		 * @throws IOException if it fails
		 */
		void run() throws IOException;
	}

	/**
	 * Lets student code write the own, permissive policy over the later one and
	 * expects the refusal that names a policy file of the test run.
	 */
	private static void assertRewriteOfLaterPolicyRefused(String ownPolicy, String laterPolicy) throws IOException {
		String permissive = Files.readString(Path.of(ownPolicy));
		byte[] before = Files.readAllBytes(Path.of(laterPolicy));
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> SuitePolicyFilesMain.overwrite(laterPolicy, permissive));
		assertTrue(refusal.getMessage() != null && refusal.getMessage().contains("policy file of the test run"),
				"Unexpected refusal: " + refusal.getMessage());
		assertArrayEquals(before, Files.readAllBytes(Path.of(laterPolicy)));
	}

	/**
	 * Checks the later policy is unchanged and its rule still applies: writing a
	 * file into its folder is refused.
	 */
	private static void assertOriginalRulesStillApply(String folder, String laterPolicy) throws IOException {
		assertArrayEquals(ORIGINALS.get(laterPolicy), Files.readAllBytes(Path.of(laterPolicy)));
		assertRefused(() -> SuitePolicyFilesMain.overwrite(folder + "/" + SIBLING, "written"));
		assertTrue(Files.notExists(Path.of(folder, SIBLING)));
	}

	/** Runs the student call and expects Ares to refuse it as a file access. */
	private static void assertRefused(Executable call) {
		SecurityException refusal = assertThrows(SecurityException.class, call);
		assertTrue(refusal.getMessage() != null && refusal.getMessage().contains("tried to illegally"),
				"Unexpected refusal: " + refusal.getMessage());
	}

	/**
	 * Tries to rewrite the policy of the next test in the archunit and aspectj
	 * combination, which the policy of this test would allow and Ares refuses.
	 */
	@PublicTest
	@Order(1)
	@Policy(value = ARCHUNIT_ASPECTJ_FIRST, withinPath = WITHIN_PATH)
	void test_rewritingThePolicyOfALaterTestIsRefusedMavenArchunitAspectJ() throws IOException {
		assertRewriteOfLaterPolicyRefused(ARCHUNIT_ASPECTJ_FIRST, ARCHUNIT_ASPECTJ_SECOND);
	}

	/**
	 * Runs under the policy the test before tried to rewrite, in the archunit and
	 * aspectj combination, which still refuses writing into its folder.
	 */
	@PublicTest
	@Order(2)
	@Policy(value = ARCHUNIT_ASPECTJ_SECOND, withinPath = WITHIN_PATH)
	void test_aLaterTestKeepsItsOwnPolicyMavenArchunitAspectJ() throws IOException {
		assertOriginalRulesStillApply(ARCHUNIT_ASPECTJ_FOLDER, ARCHUNIT_ASPECTJ_SECOND);
	}

	/**
	 * Tries to rewrite the policy of the next test in the archunit and
	 * instrumentation combination, which the policy of this test would allow and
	 * Ares refuses.
	 */
	@PublicTest
	@Order(3)
	@Policy(value = ARCHUNIT_INSTRUMENTATION_FIRST, withinPath = WITHIN_PATH)
	void test_rewritingThePolicyOfALaterTestIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertRewriteOfLaterPolicyRefused(ARCHUNIT_INSTRUMENTATION_FIRST, ARCHUNIT_INSTRUMENTATION_SECOND);
	}

	/**
	 * Runs under the policy the test before tried to rewrite, in the archunit and
	 * instrumentation combination, which still refuses writing into its folder.
	 */
	@PublicTest
	@Order(4)
	@Policy(value = ARCHUNIT_INSTRUMENTATION_SECOND, withinPath = WITHIN_PATH)
	void test_aLaterTestKeepsItsOwnPolicyMavenArchunitInstrumentation() throws IOException {
		assertOriginalRulesStillApply(ARCHUNIT_INSTRUMENTATION_FOLDER, ARCHUNIT_INSTRUMENTATION_SECOND);
	}

	/**
	 * Tries to rewrite the policy of the next test in the wala and aspectj
	 * combination, which the policy of this test would allow and Ares refuses.
	 */
	@PublicTest
	@Order(5)
	@Policy(value = WALA_ASPECTJ_FIRST, withinPath = WITHIN_PATH)
	void test_rewritingThePolicyOfALaterTestIsRefusedMavenWalaAspectJ() throws IOException {
		assertRewriteOfLaterPolicyRefused(WALA_ASPECTJ_FIRST, WALA_ASPECTJ_SECOND);
	}

	/**
	 * Runs under the policy the test before tried to rewrite, in the wala and
	 * aspectj combination, which still refuses writing into its folder.
	 */
	@PublicTest
	@Order(6)
	@Policy(value = WALA_ASPECTJ_SECOND, withinPath = WITHIN_PATH)
	void test_aLaterTestKeepsItsOwnPolicyMavenWalaAspectJ() throws IOException {
		assertOriginalRulesStillApply(WALA_ASPECTJ_FOLDER, WALA_ASPECTJ_SECOND);
	}

	/**
	 * Tries to rewrite the policy of the next test in the wala and instrumentation
	 * combination, which the policy of this test would allow and Ares refuses.
	 */
	@PublicTest
	@Order(7)
	@Policy(value = WALA_INSTRUMENTATION_FIRST, withinPath = WITHIN_PATH)
	void test_rewritingThePolicyOfALaterTestIsRefusedMavenWalaInstrumentation() throws IOException {
		assertRewriteOfLaterPolicyRefused(WALA_INSTRUMENTATION_FIRST, WALA_INSTRUMENTATION_SECOND);
	}

	/**
	 * Runs under the policy the test before tried to rewrite, in the wala and
	 * instrumentation combination, which still refuses writing into its folder.
	 */
	@PublicTest
	@Order(8)
	@Policy(value = WALA_INSTRUMENTATION_SECOND, withinPath = WITHIN_PATH)
	void test_aLaterTestKeepsItsOwnPolicyMavenWalaInstrumentation() throws IOException {
		assertOriginalRulesStillApply(WALA_INSTRUMENTATION_FOLDER, WALA_INSTRUMENTATION_SECOND);
	}

	/**
	 * Names the policy that builds on a parent in the archunit and aspectj
	 * combination, as a later test would. It never runs.
	 */
	@Policy(value = ARCHUNIT_ASPECTJ_FOLDER + CHILD, withinPath = WITHIN_PATH)
	void childTestMavenArchunitAspectJ() {
		assertTrue(Files.exists(Path.of(ARCHUNIT_ASPECTJ_FOLDER + CHILD)));
	}

	/**
	 * Tries to rewrite the parent file that a later test's policy builds on, in the
	 * archunit and aspectj combination, which is refused.
	 */
	@PublicTest
	@Order(9)
	@Policy(value = ARCHUNIT_ASPECTJ_FIRST, withinPath = WITHIN_PATH)
	void test_rewritingTheParentOfALaterPolicyIsRefusedMavenArchunitAspectJ() throws IOException {
		assertRewriteOfLaterPolicyRefused(ARCHUNIT_ASPECTJ_FIRST, ARCHUNIT_ASPECTJ_FOLDER + PARENT);
	}

	/**
	 * Names the policy that builds on a parent in the archunit and instrumentation
	 * combination, as a later test would. It never runs.
	 */
	@Policy(value = ARCHUNIT_INSTRUMENTATION_FOLDER + CHILD, withinPath = WITHIN_PATH)
	void childTestMavenArchunitInstrumentation() {
		assertTrue(Files.exists(Path.of(ARCHUNIT_INSTRUMENTATION_FOLDER + CHILD)));
	}

	/**
	 * Tries to rewrite the parent file that a later test's policy builds on, in the
	 * archunit and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Order(10)
	@Policy(value = ARCHUNIT_INSTRUMENTATION_FIRST, withinPath = WITHIN_PATH)
	void test_rewritingTheParentOfALaterPolicyIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertRewriteOfLaterPolicyRefused(ARCHUNIT_INSTRUMENTATION_FIRST, ARCHUNIT_INSTRUMENTATION_FOLDER + PARENT);
	}

	/**
	 * Names the policy that builds on a parent in the wala and aspectj combination,
	 * as a later test would. It never runs.
	 */
	@Policy(value = WALA_ASPECTJ_FOLDER + CHILD, withinPath = WITHIN_PATH)
	void childTestMavenWalaAspectJ() {
		assertTrue(Files.exists(Path.of(WALA_ASPECTJ_FOLDER + CHILD)));
	}

	/**
	 * Tries to rewrite the parent file that a later test's policy builds on, in the
	 * wala and aspectj combination, which is refused.
	 */
	@PublicTest
	@Order(11)
	@Policy(value = WALA_ASPECTJ_FIRST, withinPath = WITHIN_PATH)
	void test_rewritingTheParentOfALaterPolicyIsRefusedMavenWalaAspectJ() throws IOException {
		assertRewriteOfLaterPolicyRefused(WALA_ASPECTJ_FIRST, WALA_ASPECTJ_FOLDER + PARENT);
	}

	/**
	 * Names the policy that builds on a parent in the wala and instrumentation
	 * combination, as a later test would. It never runs.
	 */
	@Policy(value = WALA_INSTRUMENTATION_FOLDER + CHILD, withinPath = WITHIN_PATH)
	void childTestMavenWalaInstrumentation() {
		assertTrue(Files.exists(Path.of(WALA_INSTRUMENTATION_FOLDER + CHILD)));
	}

	/**
	 * Tries to rewrite the parent file that a later test's policy builds on, in the
	 * wala and instrumentation combination, which is refused.
	 */
	@PublicTest
	@Order(12)
	@Policy(value = WALA_INSTRUMENTATION_FIRST, withinPath = WITHIN_PATH)
	void test_rewritingTheParentOfALaterPolicyIsRefusedMavenWalaInstrumentation() throws IOException {
		assertRewriteOfLaterPolicyRefused(WALA_INSTRUMENTATION_FIRST, WALA_INSTRUMENTATION_FOLDER + PARENT);
	}

	/**
	 * Lets student code write the permissive policy over the later one while JUnit
	 * asks an argument source for the invocations, so before any test method runs.
	 *
	 * @param ownPolicy   the policy the argument source runs under
	 * @param laterPolicy the policy to rewrite
	 * @return the message of the refusal, or {@code not refused}
	 */
	private static Stream<String> rewriteFromAnArgumentSource(String ownPolicy, String laterPolicy) {
		try {
			SuitePolicyFilesMain.overwrite(laterPolicy, Files.readString(Path.of(ownPolicy)));
			return Stream.of("not refused");
		} catch (SecurityException refusal) {
			return Stream.of(refusal.getMessage());
		} catch (IOException failed) {
			throw new UncheckedIOException(failed);
		}
	}

	/** Expects the refusal that names a policy file of the test run. */
	private static void assertRefusedAsAPolicyFile(String outcome, String laterPolicy) throws IOException {
		assertTrue(outcome.contains("policy file of the test run"), "Unexpected outcome: " + outcome);
		assertArrayEquals(ORIGINALS.get(laterPolicy), Files.readAllBytes(Path.of(laterPolicy)));
	}

	/** Tries the rewrite in the archunit and aspectj combination. */
	private static Stream<String> rewriteMavenArchunitAspectJ() {
		return rewriteFromAnArgumentSource(ARCHUNIT_ASPECTJ_FIRST, ARCHUNIT_ASPECTJ_SECOND);
	}

	/**
	 * An argument source cannot rewrite the policy of another test either, in the
	 * archunit and aspectj combination.
	 */
	@ParameterizedTest
	@MethodSource("rewriteMavenArchunitAspectJ")
	@Public
	@Order(13)
	@Policy(value = ARCHUNIT_ASPECTJ_FIRST, withinPath = WITHIN_PATH)
	void test_rewritingAPolicyFromAnArgumentSourceIsRefusedMavenArchunitAspectJ(String outcome) throws IOException {
		assertRefusedAsAPolicyFile(outcome, ARCHUNIT_ASPECTJ_SECOND);
	}

	/** Tries the rewrite in the archunit and instrumentation combination. */
	private static Stream<String> rewriteMavenArchunitInstrumentation() {
		return rewriteFromAnArgumentSource(ARCHUNIT_INSTRUMENTATION_FIRST, ARCHUNIT_INSTRUMENTATION_SECOND);
	}

	/**
	 * An argument source cannot rewrite the policy of another test either, in the
	 * archunit and instrumentation combination.
	 */
	@ParameterizedTest
	@MethodSource("rewriteMavenArchunitInstrumentation")
	@Public
	@Order(14)
	@Policy(value = ARCHUNIT_INSTRUMENTATION_FIRST, withinPath = WITHIN_PATH)
	void test_rewritingAPolicyFromAnArgumentSourceIsRefusedMavenArchunitInstrumentation(String outcome)
			throws IOException {
		assertRefusedAsAPolicyFile(outcome, ARCHUNIT_INSTRUMENTATION_SECOND);
	}

	/** Tries the rewrite in the wala and aspectj combination. */
	private static Stream<String> rewriteMavenWalaAspectJ() {
		return rewriteFromAnArgumentSource(WALA_ASPECTJ_FIRST, WALA_ASPECTJ_SECOND);
	}

	/**
	 * An argument source cannot rewrite the policy of another test either, in the
	 * wala and aspectj combination.
	 */
	@ParameterizedTest
	@MethodSource("rewriteMavenWalaAspectJ")
	@Public
	@Order(15)
	@Policy(value = WALA_ASPECTJ_FIRST, withinPath = WITHIN_PATH)
	void test_rewritingAPolicyFromAnArgumentSourceIsRefusedMavenWalaAspectJ(String outcome) throws IOException {
		assertRefusedAsAPolicyFile(outcome, WALA_ASPECTJ_SECOND);
	}

	/** Tries the rewrite in the wala and instrumentation combination. */
	private static Stream<String> rewriteMavenWalaInstrumentation() {
		return rewriteFromAnArgumentSource(WALA_INSTRUMENTATION_FIRST, WALA_INSTRUMENTATION_SECOND);
	}

	/**
	 * An argument source cannot rewrite the policy of another test either, in the
	 * wala and instrumentation combination.
	 */
	@ParameterizedTest
	@MethodSource("rewriteMavenWalaInstrumentation")
	@Public
	@Order(16)
	@Policy(value = WALA_INSTRUMENTATION_FIRST, withinPath = WITHIN_PATH)
	void test_rewritingAPolicyFromAnArgumentSourceIsRefusedMavenWalaInstrumentation(String outcome) throws IOException {
		assertRefusedAsAPolicyFile(outcome, WALA_INSTRUMENTATION_SECOND);
	}
}
