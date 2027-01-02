package de.tum.cit.ase.ares.api.architecture.java.wala;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.ibm.wala.ipa.callgraph.CallGraph;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCaseSupported;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ClassPermission;

/**
 * Checks when the rules of one check share what they read of the dependencies,
 * and that a change in between is refused.
 */
class SharedDependencyFingerprintTest {

	/** The rules whose verdict depends on other class files. */
	private static final List<JavaArchitectureTestCaseSupported> DEPENDENT_RULES = List.of(
			JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION,
			JavaArchitectureTestCaseSupported.NETWORK_CONNECTION, JavaArchitectureTestCaseSupported.COMMAND_EXECUTION,
			JavaArchitectureTestCaseSupported.THREAD_CREATION, JavaArchitectureTestCaseSupported.REFLECTION,
			JavaArchitectureTestCaseSupported.TERMINATE_JVM, JavaArchitectureTestCaseSupported.SERIALIZATION,
			JavaArchitectureTestCaseSupported.CLASS_LOADING);

	/** The checked classes. */
	private final JavaClasses classes = new ClassFileImporter().importClasses(SharedDependencyFingerprintTest.class);

	/** An exemption no other test uses, so that no verdict of theirs applies. */
	private final ClassPermission unique = new ClassPermission(
			"unique" + UUID.randomUUID().toString().replace("-", ""));

	/** How often a rule asked for the call graph, which means that it ran. */
	private final AtomicInteger rulesRun = new AtomicInteger();

	/** What the next readings return; {@code unreadable} makes one fail. */
	private final Deque<String> readings = new ArrayDeque<>();

	/** The readings of the check under test. */
	private final SharedDependencyFingerprint shared = new SharedDependencyFingerprint(ignored -> next());

	/**
	 * Returns the next prepared reading.
	 *
	 * @return the reading
	 */
	private String next() {
		String reading = readings.remove();
		if ("unreadable".equals(reading)) {
			throw new SecurityException(reading);
		}
		return reading;
	}

	/**
	 * Builds the test case of the given rule.
	 *
	 * @param rule the rule
	 * @return the test case
	 */
	private JavaWalaTestCase testCase(JavaArchitectureTestCaseSupported rule) {
		CallGraph withoutEntryPoints = Mockito.mock(CallGraph.class);
		return new JavaWalaTestCase(rule, Set.of(), classes, () -> {
			rulesRun.incrementAndGet();
			return withoutEntryPoints;
		}, Set.of(unique), Set.of(), "student.pkg", false);
	}

	/**
	 * Runs the given rule with the shared readings.
	 *
	 * @param rule the rule
	 */
	private void run(JavaArchitectureTestCaseSupported rule) {
		testCase(rule).executeWalaTestCase("WALA", "ASPECTJ", shared);
	}

	/**
	 * Returns the verdicts filed in memory.
	 *
	 * @return the verdicts by key
	 * @throws ReflectiveOperationException if the field is missing
	 */
	@SuppressWarnings("unchecked")
	private static Map<String, Object> verdicts() throws ReflectiveOperationException {
		Field field = JavaWalaTestCase.class.getDeclaredField("RULE_OUTCOME_CACHE");
		field.setAccessible(true);
		return (Map<String, Object>) field.get(null);
	}

	/**
	 * Returns the key of the given rule's verdict for the given reading.
	 *
	 * @param rule    the rule
	 * @param reading the reading of the dependencies
	 * @return the key
	 * @throws ReflectiveOperationException if the method is missing
	 */
	private String keyOf(JavaArchitectureTestCaseSupported rule, String reading) throws ReflectiveOperationException {
		Method cacheKey = JavaWalaTestCase.class.getDeclaredMethod("cacheKey", String.class);
		cacheKey.setAccessible(true);
		return (String) cacheKey.invoke(testCase(rule), reading);
	}

	/**
	 * Files a verdict for the given rule and reading, as an earlier run would have.
	 *
	 * @param rule    the rule
	 * @param reading the reading of the dependencies
	 * @param refusal the text of the refusal, or {@code null} for a pass
	 * @throws ReflectiveOperationException if a member is missing
	 */
	private void file(JavaArchitectureTestCaseSupported rule, String reading, String refusal)
			throws ReflectiveOperationException {
		Constructor<?> outcome = Class.forName(JavaWalaTestCase.class.getName() + "$CachedOutcome")
				.getDeclaredConstructor(String.class);
		outcome.setAccessible(true);
		verdicts().put(keyOf(rule, reading), outcome.newInstance(refusal));
	}

	/**
	 * Requires that the given step is refused because the files changed.
	 *
	 * @param step the step
	 */
	private static void assertChangeRefused(org.junit.jupiter.api.function.Executable step) {
		assertEquals(Messages.localized("security.architecture.wala.dependency.changed"),
				assertThrows(SecurityException.class, step).getMessage());
	}

	/**
	 * Eight rules with known verdicts read the files once, and the final check once
	 * more.
	 *
	 * @throws ReflectiveOperationException if a verdict cannot be filed
	 */
	@Test
	void rulesWithKnownVerdictsReadOnceAndTheEndOnceMore() throws ReflectiveOperationException {
		for (JavaArchitectureTestCaseSupported rule : DEPENDENT_RULES) {
			file(rule, "A", null);
		}
		readings.addAll(List.of("A", "A", "left over"));

		DEPENDENT_RULES.forEach(this::run);
		assertEquals(2, readings.size());
		shared.requireUnchanged();

		assertEquals(List.of("left over"), List.copyOf(readings));
		assertEquals(0, rulesRun.get());
	}

	/**
	 * A known refusal still refuses when its rule uses the shared reading.
	 *
	 * @throws ReflectiveOperationException if a verdict cannot be filed
	 */
	@Test
	void aKnownRefusalStillRefuses() throws ReflectiveOperationException {
		file(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, "A", null);
		file(JavaArchitectureTestCaseSupported.NETWORK_CONNECTION, "A", "\u0001refused");
		readings.add("A");

		run(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION);

		assertEquals("refused",
				assertThrows(SecurityException.class, () -> run(JavaArchitectureTestCaseSupported.NETWORK_CONNECTION))
						.getMessage());
	}

	/**
	 * Files that changed before a known verdict was used are refused at the end.
	 *
	 * @throws ReflectiveOperationException if a verdict cannot be filed
	 */
	@Test
	void aChangeBeforeAKnownVerdictIsRefusedAtTheEnd() throws ReflectiveOperationException {
		file(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, "A", null);
		file(JavaArchitectureTestCaseSupported.NETWORK_CONNECTION, "A", null);
		readings.addAll(List.of("A", "B"));

		run(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION);
		run(JavaArchitectureTestCaseSupported.NETWORK_CONNECTION);

		assertChangeRefused(shared::requireUnchanged);
	}

	/**
	 * Files that changed before a rule without a verdict are refused before that
	 * rule runs or files anything, even if the change would be undone later.
	 *
	 * @throws ReflectiveOperationException if a verdict cannot be filed
	 */
	@Test
	void aChangeBeforeARuleThatHasToRunIsRefusedAtOnce() throws ReflectiveOperationException {
		file(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, "A", null);
		file(JavaArchitectureTestCaseSupported.NETWORK_CONNECTION, "A", null);
		readings.addAll(List.of("A", "B", "A"));
		run(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION);
		run(JavaArchitectureTestCaseSupported.NETWORK_CONNECTION);

		assertChangeRefused(() -> run(JavaArchitectureTestCaseSupported.COMMAND_EXECUTION));

		assertEquals(0, rulesRun.get());
		assertFalse(verdicts().containsKey(keyOf(JavaArchitectureTestCaseSupported.COMMAND_EXECUTION, "A")));
		assertFalse(verdicts().containsKey(keyOf(JavaArchitectureTestCaseSupported.COMMAND_EXECUTION, "B")));
	}

	/**
	 * Every rule without a verdict reads the files itself and files its verdict
	 * under that reading; nothing is left to confirm at the end.
	 *
	 * @throws ReflectiveOperationException if the verdicts cannot be read
	 */
	@Test
	void rulesWithoutAVerdictEachReadAfresh() throws ReflectiveOperationException {
		readings.addAll(List.of("A", "A"));

		assertThrows(SecurityException.class, () -> run(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION));
		assertThrows(SecurityException.class, () -> run(JavaArchitectureTestCaseSupported.NETWORK_CONNECTION));
		shared.requireUnchanged();

		assertTrue(readings.isEmpty());
		assertEquals(2, rulesRun.get());
		assertTrue(verdicts().containsKey(keyOf(JavaArchitectureTestCaseSupported.NETWORK_CONNECTION, "A")));
	}

	/**
	 * A failed reading refuses, also after a rule already used the shared one, and
	 * is not kept, so a later attempt can succeed.
	 *
	 * @throws ReflectiveOperationException if a verdict cannot be filed
	 */
	@Test
	void aFailedReadingRefusesAndIsNotKept() throws ReflectiveOperationException {
		file(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, "A", null);
		file(JavaArchitectureTestCaseSupported.NETWORK_CONNECTION, "A", null);
		readings.addAll(List.of("unreadable", "A", "unreadable", "unreadable", "A"));

		assertEquals("unreadable", assertThrows(SecurityException.class,
				() -> run(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION)).getMessage());
		run(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION);
		run(JavaArchitectureTestCaseSupported.NETWORK_CONNECTION);
		assertEquals("unreadable",
				assertThrows(SecurityException.class, () -> run(JavaArchitectureTestCaseSupported.COMMAND_EXECUTION))
						.getMessage());
		assertEquals("unreadable", assertThrows(SecurityException.class, shared::requireUnchanged).getMessage());

		assertDoesNotThrow(shared::requireUnchanged);
		assertEquals(0, rulesRun.get());
	}

	/** The package-import rule does not depend on other files and reads none. */
	@Test
	void thePackageImportRuleReadsNothing() {
		assertThrows(SecurityException.class, () -> run(JavaArchitectureTestCaseSupported.PACKAGE_IMPORT));

		assertDoesNotThrow(shared::requireUnchanged);
	}
}
