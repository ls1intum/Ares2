package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.function.Executable;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceAbstractToolbox;
import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;

/**
 * Checks how the security extension reads the policy annotation of a test and
 * starts reading the policy, without arming anything: the policy reader is
 * replaced by a stand-in that only records its calls.
 */
class JupiterSecurityExtensionPreparationTest {

	/** A policy file that exists, relative to the project folder. */
	private static final String EXISTING_POLICY = "pom.xml";

	/** Holds the test methods the contexts point at. */
	static class PolicyFixtures {
		/** Switches Ares off. */
		@Policy(activated = false)
		void deactivated() {
		}

		/** Has no policy. */
		void withoutPolicy() {
		}

		/** Names a policy file and the folder of the compiled code. */
		@Policy(value = EXISTING_POLICY, withinPath = "classes/example")
		void full() {
		}

		/** Is active and names the folder of the compiled code, but no file. */
		@Policy(withinPath = "classes/example")
		void withoutFile() {
		}
	}

	/** A class without policy, for a context without a test method. */
	static class PlainClass {
	}

	/** A class with a policy, for a context without a test method. */
	@Policy(EXISTING_POLICY)
	static class PolicyClass {
	}

	/** A class with a policy file and a method whose policy names none. */
	@Policy(EXISTING_POLICY)
	static class PolicyClassWithBlankMethod {

		/** Is active and names the folder of the compiled code, but no file. */
		@Policy(withinPath = "classes/example")
		void withoutFile() {
		}
	}

	/** A switched-off policy reads nothing. */
	@Test
	void deactivatedPolicyReadsNothing() throws Exception {
		assertNoPolicyIsRead(context(PolicyFixtures.class, method("deactivated")));
	}

	/** Without a test method and without a policy nothing is read. */
	@Test
	void classWithoutPolicyReadsNothing() {
		assertNoPolicyIsRead(context(PlainClass.class, null));
	}

	/**
	 * A test method without a policy still reads one, with no policy file and the
	 * whole project as the place of the code.
	 */
	@Test
	void testMethodWithoutPolicyReadsTheDefault() throws Exception {
		assertPolicyIsRead(context(PolicyFixtures.class, method("withoutPolicy")), null, Path.of(""));
	}

	/** A full policy is read with its file and the folder it names. */
	@Test
	void fullPolicyIsReadWithItsFileAndFolder() throws Exception {
		assertPolicyIsRead(context(PolicyFixtures.class, method("full")), Path.of(EXISTING_POLICY),
				Path.of("classes/example"));
	}

	/** A policy on the class is read even without a test method. */
	@Test
	void classPolicyIsReadWithoutTestMethod() {
		assertPolicyIsRead(context(PolicyClass.class, null), Path.of(EXISTING_POLICY), Path.of(""));
	}

	/**
	 * An active policy that names no file and hides no farther one is read as the
	 * default, with the folder it names.
	 */
	@Test
	void activePolicyWithoutFileAndNothingFartherReadsTheDefault() throws Exception {
		assertPolicyIsRead(context(PolicyFixtures.class, method("withoutFile")), null, Path.of("classes/example"));
	}

	/**
	 * An active method policy that names no file but hides the class's policy file
	 * is refused before any policy is read.
	 */
	@Test
	void activePolicyWithoutFileHidingTheClassFileIsRefusedBeforeReading() throws Exception {
		ExtensionContext context = context(PolicyClassWithBlankMethod.class,
				PolicyClassWithBlankMethod.class.getDeclaredMethod("withoutFile"));
		try (MockedStatic<SecurityPolicyReaderAndDirector> reader = Mockito
				.mockStatic(SecurityPolicyReaderAndDirector.class)) {
			assertRefusal(() -> new JupiterSecurityExtension().prepareSecurity(context),
					JavaInstrumentationAdviceAbstractToolbox.localize("security.policy.blank.hides.policy.file",
							PolicyClassWithBlankMethod.class.getName() + "#withoutFile", EXISTING_POLICY,
							PolicyClassWithBlankMethod.class.getName()));

			reader.verify(SecurityPolicyReaderAndDirector::builder, never());
		}
	}

	/** A blank policy path is refused with its own message. */
	@Test
	void blankPolicyPathIsRefused() {
		assertRefusal(() -> JupiterSecurityExtension.testAndGetPolicyValue(policy(" ", "")),
				JavaInstrumentationAdviceAbstractToolbox.localize("security.policy.reader.path.blank"));
	}

	/** A policy path to a missing file is refused, naming the path. */
	@Test
	void missingPolicyFileIsRefused() {
		assertRefusal(() -> JupiterSecurityExtension.testAndGetPolicyValue(policy("missing-policy.yaml", "")),
				JavaInstrumentationAdviceAbstractToolbox.localize("security.policy.reader.path.not.exists",
						Path.of("missing-policy.yaml")));
	}

	/** A policy path that is not a valid path is refused, naming the value. */
	@Test
	void invalidPolicyPathIsRefused() {
		assertRefusal(() -> JupiterSecurityExtension.testAndGetPolicyValue(policy("bad\0path", "")),
				JavaInstrumentationAdviceAbstractToolbox.localize("security.policy.reader.path.invalid", "bad\0path"));
	}

	/** A policy path to an existing file is returned as a path. */
	@Test
	void existingPolicyFileIsReturned() {
		assertEquals(Path.of(EXISTING_POLICY),
				JupiterSecurityExtension.testAndGetPolicyValue(policy(EXISTING_POLICY, "")));
	}

	/** A folder of compiled code that is not a valid path is refused. */
	@Test
	void invalidWithinPathIsRefused() {
		assertRefusal(() -> JupiterSecurityExtension.testAndGetPolicyWithinPath(policy("", "classes\0bad")),
				JavaInstrumentationAdviceAbstractToolbox.localize("security.policy.within.path.invalid",
						"classes\0bad"));
	}

	/**
	 * Prepares the given context with a recording stand-in for the policy reader
	 * and checks the reader was never started.
	 *
	 * @param context the context to prepare
	 */
	private static void assertNoPolicyIsRead(ExtensionContext context) {
		try (MockedStatic<SecurityPolicyReaderAndDirector> reader = Mockito
				.mockStatic(SecurityPolicyReaderAndDirector.class)) {
			new JupiterSecurityExtension().prepareSecurity(context);

			reader.verify(SecurityPolicyReaderAndDirector::builder, never());
		}
	}

	/**
	 * Prepares the given context with a recording stand-in for the policy reader
	 * and checks it was started once with the given paths and run to the end.
	 *
	 * @param context    the context to prepare
	 * @param policyPath the expected policy file, or {@code null}
	 * @param withinPath the expected folder of the compiled code
	 */
	private static void assertPolicyIsRead(ExtensionContext context, Path policyPath, Path withinPath) {
		SecurityPolicyReaderAndDirector.Builder builder = mock(SecurityPolicyReaderAndDirector.Builder.class,
				RETURNS_SELF);
		SecurityPolicyReaderAndDirector director = mock(SecurityPolicyReaderAndDirector.class);
		when(builder.build()).thenReturn(director);
		when(director.createTestCases()).thenReturn(director);
		when(director.executeTestCases()).thenReturn(director);
		try (MockedStatic<SecurityPolicyReaderAndDirector> reader = Mockito
				.mockStatic(SecurityPolicyReaderAndDirector.class)) {
			reader.when(SecurityPolicyReaderAndDirector::builder).thenReturn(builder);

			new JupiterSecurityExtension().prepareSecurity(context);

			reader.verify(SecurityPolicyReaderAndDirector::builder);
			verify(builder).securityPolicyFilePath(policyPath);
			verify(builder).projectFolderPath(Path.of("").toAbsolutePath());
			verify(builder).withinPath(withinPath);
			verify(director).createTestCases();
			verify(director).executeTestCases();
		}
	}

	/**
	 * Checks that a step is refused with exactly the given message.
	 *
	 * @param step    the step
	 * @param message the expected message
	 */
	private static void assertRefusal(Executable step, String message) {
		assertEquals(message, assertThrows(SecurityException.class, step).getMessage());
	}

	/**
	 * Builds a stand-in policy annotation with the given file and folder.
	 *
	 * @param value      the policy file
	 * @param withinPath the folder of the compiled code
	 * @return the annotation
	 */
	private static Policy policy(String value, String withinPath) {
		Policy policy = mock(Policy.class);
		when(policy.value()).thenReturn(value);
		when(policy.withinPath()).thenReturn(withinPath);
		return policy;
	}

	/**
	 * Looks up a fixture method.
	 *
	 * @param name the method name
	 * @return the method
	 * @throws NoSuchMethodException if there is no such method
	 */
	private static Method method(String name) throws NoSuchMethodException {
		return PolicyFixtures.class.getDeclaredMethod(name);
	}

	/**
	 * Builds a context for the given test class and method without a parent.
	 *
	 * @param testClass  the test class
	 * @param testMethod the test method, or {@code null} for none
	 * @return the context
	 */
	private static ExtensionContext context(Class<?> testClass, Method testMethod) {
		ExtensionContext context = mock(ExtensionContext.class);
		when(context.getTestClass()).thenReturn(Optional.of(testClass));
		when(context.getTestMethod()).thenReturn(Optional.ofNullable(testMethod));
		when(context.getParent()).thenReturn(Optional.empty());
		return context;
	}
}
