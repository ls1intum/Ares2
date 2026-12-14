package de.tum.cit.ase.ares.api.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.annotation.Testable;

import de.tum.cit.ase.ares.api.ActivateHiddenBefore;
import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.ExtendedDeadline;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.jupiter.Hidden;
import de.tum.cit.ase.ares.api.jupiter.HiddenTest;
import de.tum.cit.ase.ares.api.jupiter.JupiterContext;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;

/**
 * Checks how a hidden test's schedule and type are resolved: the method
 * annotation first, then the class annotation, then the active policy. Uses
 * real policy files whose list names this class's own fixtures, most of them
 * written before the tests from {@link #LIST_POLICIES}. Runs in English, since
 * several checks compare refusal text.
 */
@UseLocale("en")
class ConfigurationUtilsHiddenTestsTest {

	/** Where the hidden-test policy fixtures live. */
	private static final String FIXTURES = "src/test/resources/de/tum/cit/ase/ares/api/internal/hiddenTests/";

	/** The policy with every field set and a list naming the fixtures. */
	private static final String FULL = FIXTURES + "PolicyHiddenTestsFull.yaml";

	/**
	 * Where {@link #writeListPolicies()} writes the policies that differ from each
	 * other only in their visibility lists.
	 */
	private static final String LISTS = "target/hidden-tests-policies/";

	/**
	 * The visibility lists of each written policy, by file name. Each entry names a
	 * fixture of this class, written without the class prefix.
	 */
	private static final Map<String, Lists> LIST_POLICIES = Map.ofEntries(
			Map.entry("PolicyHiddenTestsContradictingClass", new Lists(false, List.of("PublicClass"), List.of())),
			Map.entry("PolicyHiddenTestsHiddenChildOfPublic",
					new Lists(false, List.of("HiddenChildOfPublic"), List.of())),
			Map.entry("PolicyHiddenTestsPublicChildOfHidden",
					new Lists(false, List.of("PublicChildOfHidden"), List.of())),
			Map.entry("PolicyHiddenTestsContradictingMethod",
					new Lists(false, List.of("ListedWithPublicMethod"), List.of())),
			Map.entry("PolicyHiddenTestsInheritedInterface",
					new Lists(false,
							List.of("InheritsInterfaceDefaults#interfaceDefault",
									"InheritsInterfaceDefaults#grandparentDefault"),
							List.of())),
			Map.entry("PolicyHiddenTestsInheritedUnsupervised",
					new Lists(false, List.of("InheritingUnsupervisedTest#test"), List.of())),
			Map.entry("PolicyHiddenTestsNotATest", new Lists(false, List.of("Helpers#helper"), List.of("NoTests"))),
			Map.entry("PolicyHiddenTestsOverriddenTest",
					new Lists(false, List.of(), List.of("OverridingSupervised#test"))),
			Map.entry("PolicyHiddenTestsSupervisedByClass",
					new Lists(false, List.of("SupervisedByClass#test"), List.of())),
			Map.entry("PolicyHiddenTestsUnlistedHidden",
					new Lists(true, List.of(), List.of("UnlistedHidden#publicMethod"))),
			Map.entry("PolicyHiddenTestsUnmatchedClass", new Lists(false, List.of("NoSuchClass"), List.of())),
			Map.entry("PolicyHiddenTestsUnmatchedMethod", new Lists(false, List.of("Methods#noSuchMethod"), List.of())),
			Map.entry("PolicyHiddenTestsUnmatchedPublic",
					new Lists(false, List.of(), List.of("Methods#noSuchPublicMethod"))),
			Map.entry("PolicyHiddenTestsUnsupervisedClass", new Lists(false, List.of("UnsupervisedClass"), List.of())),
			Map.entry("PolicyHiddenTestsUnsupervisedMethod",
					new Lists(false, List.of("UnsupervisedMethod#test"), List.of())));

	/**
	 * Writes every policy of {@link #LIST_POLICIES}, each with the deadline
	 * 2000-01-01 and the lists it names, before any test reads one.
	 *
	 * @throws IOException when a policy cannot be written
	 */
	@BeforeAll
	static void writeListPolicies() throws IOException {
		Files.createDirectories(Path.of(LISTS));
		for (Map.Entry<String, Lists> policy : LIST_POLICIES.entrySet()) {
			Files.writeString(Path.of(LISTS + policy.getKey() + ".yaml"), policy.getValue().policyText());
		}
	}

	/**
	 * One written policy's visibility settings.
	 *
	 * @param unlistedHidden whether tests not listed are hidden.
	 * @param hidden         the hidden entries, without the class prefix.
	 * @param shown          the public entries, without the class prefix.
	 */
	private record Lists(boolean unlistedHidden, List<String> hidden, List<String> shown) {

		/** The prefix every entry of the lists shares: this class's name and a dot. */
		private static final String PREFIX = ConfigurationUtilsHiddenTestsTest.class.getName() + ".";

		/**
		 * The policy text with these settings.
		 *
		 * @return the YAML text.
		 */
		String policyText() {
			return """
					thisPolicyFileCompliesToThePolicyVersion: 2
					regardingTheSupervisedCode:
					  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
					  theSupervisedCodeUsesTheFollowingPackage: "de.tum.cit.ase.ares.integration.testuser.subject"
					  theMainClassInsideThisPackageIs: "Main"
					  theFollowingClassesAreTestClasses: [ ]
					  theFollowingResourceAccessesArePermitted:
					    regardingFileSystemInteractions: [ ]
					    regardingNetworkConnections: [ ]
					    regardingCommandExecutions: [ ]
					    regardingThreadCreations: [ ]
					    regardingPackageImports: [ ]
					    regardingTimeouts: [ ]
					  theFollowingTestBehaviorIsConfigured:
					    regardingTheVisibilityAndScheduleOfTheTestCases:
					      theDeadlineIs: "2000-01-01 00:00 UTC"
					      testsNotListedHereAreHidden: %s
					""".formatted(unlistedHidden) + list("theFollowingTestsAreHidden", hidden)
					+ list("theFollowingTestsArePublic", shown);
		}

		/**
		 * One visibility list in YAML, or nothing when it is empty.
		 *
		 * @param field   the list's field name.
		 * @param entries the entries, without the class prefix.
		 * @return the YAML lines.
		 */
		private static String list(String field, List<String> entries) {
			if (entries.isEmpty()) {
				return "";
			}
			StringBuilder yaml = new StringBuilder("      ").append(field).append(":\n");
			for (String entry : entries) {
				yaml.append("        - \"").append(PREFIX).append(entry).append("\"\n");
			}
			return yaml.toString();
		}
	}

	/** The policy's deadline plus its one-day extension. */
	private static final ZonedDateTime POLICY_DEADLINE = ZonedDateTime.parse("2000-01-02T00:00Z[UTC]");

	/** Without annotations, the policy's deadline and extension apply. */
	@Test
	void thePolicyDeadlineAppliesWithoutAnnotations() throws Exception {
		assertThat(TestGuardUtils.extractDeadline(context(PolicyOnly.class, "test"))).isEqualTo(POLICY_DEADLINE);
	}

	/** Class and method extensions add to the policy's deadline. */
	@Test
	void extensionsAddToThePolicyDeadline() throws Exception {
		assertThat(TestGuardUtils.extractDeadline(context(ClassExtension.class, "test")))
				.isEqualTo(POLICY_DEADLINE.plusDays(2));
	}

	/** A class deadline replaces the policy's, extension included. */
	@Test
	void aClassDeadlineWinsOverThePolicy() throws Exception {
		assertThat(TestGuardUtils.extractDeadline(context(ClassDeadline.class, "test")))
				.isEqualTo(ZonedDateTime.parse("2010-01-01T00:00Z[UTC]"));
	}

	/** A method deadline wins over the class and the policy. */
	@Test
	void aMethodDeadlineWinsOverEverything() throws Exception {
		assertThat(TestGuardUtils.extractDeadline(context(ClassDeadline.class, "methodDeadline")))
				.isEqualTo(ZonedDateTime.parse("2020-01-01T00:00Z[UTC]"));
	}

	/** Without annotations, the policy's always-run-before date applies. */
	@Test
	void thePolicyAlwaysRunBeforeApplies() throws Exception {
		assertThat(TestGuardUtils.extractActivationBefore(context(PolicyOnly.class, "test")))
				.contains(ZonedDateTime.parse("1990-01-01T00:00Z[UTC]"));
	}

	/** A class {@code @ActivateHiddenBefore} wins over the policy's date. */
	@Test
	void aClassActivationWinsOverThePolicy() throws Exception {
		assertThat(TestGuardUtils.extractActivationBefore(context(ClassActivation.class, "test")))
				.contains(ZonedDateTime.parse("1995-01-01T00:00Z[UTC]"));
	}

	/** Without a policy, only annotations count, so a bare hidden test has none. */
	@Test
	void noPolicyMeansAnnotationsOnly() throws Exception {
		assertThatThrownBy(() -> TestGuardUtils.extractDeadline(context(NoPolicy.class, "test")))
				.isInstanceOf(SecurityException.class);
	}

	/** A deactivated policy contributes nothing. */
	@Test
	void deactivatedPolicyMeansAnnotationsOnly() throws Exception {
		assertThatThrownBy(() -> TestGuardUtils.extractDeadline(context(DeactivatedPolicy.class, "test")))
				.isInstanceOf(SecurityException.class);
	}

	/** A policy without the category contributes nothing. */
	@Test
	void aPolicyWithoutTheCategoryContributesNothing() throws Exception {
		assertThat(ConfigurationUtils.findPolicyVisibilityAndSchedule(context(WithoutCategory.class, "test")))
				.isEmpty();
	}

	/**
	 * A listed class's tests are hidden. They carry {@code @HiddenTest}, as every
	 * test a list names must, so the list and the annotation agree.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void aListedClassMakesItsTestsHidden() throws Exception {
		assertThat(jupiterContext(ListedClass.class, "test").findTestType()).contains(TestType.HIDDEN);
	}

	/** A listed class covers its nested classes. */
	@Test
	void aListedClassCoversItsNestedClasses() throws Exception {
		assertThat(jupiterContext(ListedClass.Inner.class, "test").findTestType()).contains(TestType.HIDDEN);
	}

	/**
	 * A listed method is hidden; another, unannotated and unlisted method of its
	 * class has no type.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void onlyTheListedMethodIsHidden() throws Exception {
		assertThat(jupiterContext(Methods.class, "listedMethod").findTestType()).contains(TestType.HIDDEN);
		assertThat(jupiterContext(Methods.class, "otherMethod").findTestType()).isEmpty();
	}

	/**
	 * A hidden-list entry naming a class marked {@code @Public} is refused as a
	 * {@link SecurityException} naming the entry and the annotation.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void anEntryContradictingAClassAnnotationIsRefused() throws Exception {
		assertThatThrownBy(() -> ConfigurationUtils.findPolicyVisibilityAndSchedule(context(PublicClass.class, "test")))
				.isInstanceOf(SecurityException.class).hasMessageContaining("PublicClass")
				.hasMessageContaining("contradicts the annotation @Public ");
	}

	/**
	 * An inherited test is judged by the class annotation of the class it runs in,
	 * not of the class around its declaration: a hidden entry agreeing with a
	 * {@code @Hidden} subclass is accepted, and one contradicting a {@code @Public}
	 * subclass is refused, whatever the declaring class sits in.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void anInheritedTestIsJudgedByTheClassItRunsIn() throws Exception {
		Method inherited = PublicOuter.Base.class.getDeclaredMethod("inheritedTest");
		assertThat(ConfigurationUtils
				.findPolicyVisibilityAndSchedule(inheritedContext(HiddenChildOfPublic.class, inherited))).isPresent();
		assertThatThrownBy(() -> ConfigurationUtils.findPolicyVisibilityAndSchedule(
				inheritedContext(PublicChildOfHidden.class, HiddenOuter.Base.class.getDeclaredMethod("inheritedTest"))))
						.isInstanceOf(SecurityException.class)
						.hasMessageContaining("contradicts the annotation @Public ")
						.hasMessageContaining("PublicChildOfHidden#inheritedTest");
	}

	/**
	 * A mocked context for a test a class inherits.
	 *
	 * @param type   the class running the test.
	 * @param method the inherited test method.
	 * @return the context
	 */
	private static TestContext inheritedContext(Class<?> type, Method method) {
		TestContext context = mock(TestContext.class);
		when(context.testMethod()).thenReturn(Optional.of(method));
		when(context.testClass()).thenReturn(Optional.of(type));
		when(context.displayName()).thenReturn(Optional.of(method.getName()));
		return context;
	}

	/**
	 * A hidden-list entry naming a class with a {@code @PublicTest} method is
	 * refused, naming that method.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void anEntryContradictingAMethodAnnotationIsRefused() throws Exception {
		assertThatThrownBy(() -> ConfigurationUtils
				.findPolicyVisibilityAndSchedule(context(ListedWithPublicMethod.class, "publicTest")))
						.isInstanceOf(SecurityException.class)
						.hasMessageContaining("contradicts the annotation @PublicTest")
						.hasMessageContaining("ListedWithPublicMethod#publicTest");
	}

	/** An entry naming no loadable class fails a public test, naming the entry. */
	@Test
	void anUnmatchedClassFailsAPublicTest() throws Exception {
		TestContext context = context(UnmatchedClass.class, "test");
		when(context.findTestType()).thenReturn(Optional.of(TestType.PUBLIC));

		assertThatThrownBy(() -> TestGuardUtils.checkForHidden(context)).isInstanceOf(SecurityException.class)
				.hasMessageContaining("NoSuchClass");
	}

	/** An entry naming a method its class lacks fails a hidden test, naming it. */
	@Test
	void anUnmatchedMethodFailsAHiddenTest() throws Exception {
		TestContext context = context(UnmatchedMethod.class, "test");
		when(context.findTestType()).thenReturn(Optional.of(TestType.HIDDEN));

		assertThatThrownBy(() -> TestGuardUtils.checkForHidden(context)).isInstanceOf(SecurityException.class)
				.hasMessageContaining("Methods#noSuchMethod");
	}

	/**
	 * A method entry naming a helper that is not a test, and a class entry naming a
	 * class without tests, fail every test, naming the entry, because neither could
	 * ever apply to a test.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void anEntryNamingNoTestFailsEveryTest() throws Exception {
		for (TestType type : TestType.values()) {
			TestContext context = context(Helpers.class, "test");
			when(context.findTestType()).thenReturn(Optional.of(type));

			assertThatThrownBy(() -> TestGuardUtils.checkForHidden(context)).isInstanceOf(SecurityException.class)
					.hasMessageContaining("Helpers#helper").hasMessageContaining("names no test");
		}
	}

	/**
	 * Under a policy that hides unlisted tests, an unannotated, unlisted test is
	 * hidden, a public entry makes its test public, and a class annotation still
	 * wins over both.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void theUnlistedSwitchComesLast() throws Exception {
		assertThat(jupiterContext(UnlistedHidden.class, "unlistedMethod").findTestType()).contains(TestType.HIDDEN);
		assertThat(jupiterContext(UnlistedHidden.class, "publicMethod").findTestType()).contains(TestType.PUBLIC);
		assertThat(jupiterContext(UnlistedHiddenButPublicClass.class, "test").findTestType()).contains(TestType.PUBLIC);
	}

	/**
	 * An unmatched public entry fails a public and a hidden test, naming the list
	 * and the entry.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void anUnmatchedPublicEntryFailsEveryTest() throws Exception {
		for (TestType type : TestType.values()) {
			TestContext context = context(UnmatchedPublic.class, "test");
			when(context.findTestType()).thenReturn(Optional.of(type));

			assertThatThrownBy(() -> TestGuardUtils.checkForHidden(context)).isInstanceOf(SecurityException.class)
					.hasMessageContaining("theFollowingTestsArePublic")
					.hasMessageContaining("Methods#noSuchPublicMethod");
		}
	}

	/**
	 * Entries naming interface default methods, directly or through another
	 * interface, by the class that inherits them are valid: a public test of that
	 * class still runs.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void interfaceDefaultMethodsListedThroughTheirClassAreValid() throws Exception {
		TestContext context = context(InheritsInterfaceDefaults.class, "test");
		when(context.findTestType()).thenReturn(Optional.of(TestType.PUBLIC));

		assertThatCode(() -> TestGuardUtils.checkForHidden(context)).doesNotThrowAnyException();
	}

	/**
	 * An interface default method listed through the class inheriting it is hidden
	 * when JUnit runs it for that class.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void anInheritedInterfaceDefaultMethodIsHidden() throws Exception {
		Method inherited = DefaultTests.class.getDeclaredMethod("interfaceDefault");

		assertThat(jupiterContext(InheritsInterfaceDefaults.class, inherited).findTestType()).contains(TestType.HIDDEN);
	}

	/**
	 * An entry naming a test Ares does not supervise fails every test, naming the
	 * entry: a method entry for an unannotated test, and a class entry for a class
	 * whose tests carry no Ares annotation, since a list cannot hide such a test.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void anEntryNamingAnUnsupervisedTestFailsEveryTest() throws Exception {
		for (Class<?> fixture : java.util.List.of(UnsupervisedMethod.class, UnsupervisedClass.class)) {
			for (TestType type : TestType.values()) {
				TestContext context = context(fixture, "test");
				when(context.findTestType()).thenReturn(Optional.of(type));

				assertThatThrownBy(() -> TestGuardUtils.checkForHidden(context)).isInstanceOf(SecurityException.class)
						.hasMessageContaining("Unsupervised").hasMessageContaining("does not supervise");
			}
		}
	}

	/**
	 * A hidden-list entry naming an unannotated test of a class marked
	 * {@code @Hidden} is accepted, since the class annotation puts the test under
	 * Ares and agrees with the list.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void anEntryNamingATestSupervisedThroughItsClassIsAccepted() throws Exception {
		TestContext context = context(SupervisedByClass.class, "test");
		when(context.findTestType()).thenReturn(Optional.of(TestType.HIDDEN));

		assertThatCode(() -> TestGuardUtils.checkForHidden(context)).doesNotThrowAnyException();
	}

	/**
	 * A public-list entry naming a {@code @PublicTest} method that overrides an
	 * unannotated test of its superclass is accepted, since JUnit runs only the
	 * overriding method and Ares supervises it.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void anEntryNamingAnOverridingSupervisedTestIsAccepted() throws Exception {
		TestContext context = context(OverridingSupervised.class, "test");
		when(context.findTestType()).thenReturn(Optional.of(TestType.PUBLIC));

		assertThatCode(() -> TestGuardUtils.checkForHidden(context)).doesNotThrowAnyException();
	}

	/**
	 * A hidden-list entry naming an unannotated test a class inherits and does not
	 * override is still refused, since JUnit runs that test outside Ares.
	 *
	 * @throws Exception if the fixture cannot be read
	 */
	@Test
	void anEntryNamingAnInheritedUnsupervisedTestFailsEveryTest() throws Exception {
		TestContext context = mock(TestContext.class);
		when(context.testMethod()).thenReturn(Optional.of(UnsupervisedBase.class.getDeclaredMethod("test")));
		when(context.testClass()).thenReturn(Optional.of(InheritingUnsupervisedTest.class));
		when(context.displayName()).thenReturn(Optional.of("test"));
		when(context.findTestType()).thenReturn(Optional.of(TestType.HIDDEN));

		assertThatThrownBy(() -> TestGuardUtils.checkForHidden(context)).isInstanceOf(SecurityException.class)
				.hasMessageContaining("InheritingUnsupervisedTest#test").hasMessageContaining("does not supervise");
	}

	/**
	 * A mocked context for a fixture method.
	 *
	 * @param type       the fixture class.
	 * @param methodName the fixture method.
	 * @return the context
	 * @throws NoSuchMethodException if the method does not exist
	 */
	private static TestContext context(Class<?> type, String methodName) throws NoSuchMethodException {
		Method method = type.getDeclaredMethod(methodName);
		TestContext context = mock(TestContext.class);
		when(context.testMethod()).thenReturn(Optional.of(method));
		when(context.testClass()).thenReturn(Optional.of(type));
		when(context.displayName()).thenReturn(Optional.of(methodName));
		return context;
	}

	/**
	 * A Jupiter context over a mocked extension context for a fixture method.
	 *
	 * @param type       the fixture class.
	 * @param methodName the fixture method.
	 * @return the context
	 * @throws NoSuchMethodException if the method does not exist
	 */
	private static JupiterContext jupiterContext(Class<?> type, String methodName) throws NoSuchMethodException {
		return jupiterContext(type, type.getDeclaredMethod(methodName));
	}

	/**
	 * A Jupiter context over a mocked extension context for a test method JUnit
	 * runs for a class, which may be inherited from elsewhere.
	 *
	 * @param type   the class JUnit runs the test for.
	 * @param method the test method.
	 * @return the context
	 */
	private static JupiterContext jupiterContext(Class<?> type, Method method) {
		ExtensionContext extensionContext = mock(ExtensionContext.class);
		when(extensionContext.getTestMethod()).thenReturn(Optional.of(method));
		when(extensionContext.getTestClass()).thenReturn(Optional.of(type));
		when(extensionContext.getElement()).thenReturn(Optional.of(method));
		when(extensionContext.getParent()).thenReturn(Optional.empty());
		ExtensionContext.Store store = mock(ExtensionContext.Store.class);
		when(store.getOrComputeIfAbsent(any(), any(), any())).thenAnswer(
				call -> call.<java.util.function.Function<Object, Object>>getArgument(1).apply(call.getArgument(0)));
		when(extensionContext.getStore(any())).thenReturn(store);
		when(extensionContext.getRoot()).thenReturn(extensionContext);
		return JupiterContext.of(extensionContext);
	}

	/** A class under the full policy without annotations. */
	@Policy(FULL)
	static class PolicyOnly {
		/** Read reflectively. */
		@Testable
		void test() {
		}
	}

	/** A class extending the policy's deadline at class and method level. */
	@Policy(FULL)
	@ExtendedDeadline("1d")
	static class ClassExtension {
		/** Read reflectively. */
		@Testable
		@ExtendedDeadline("1d")
		void test() {
		}
	}

	/** A class with its own deadline under the full policy. */
	@Policy(FULL)
	@Deadline("2010-01-01 00:00 UTC")
	static class ClassDeadline {
		/** Read reflectively. */
		@Testable
		void test() {
		}

		/** Read reflectively. */
		@Testable
		@Deadline("2020-01-01 00:00 UTC")
		void methodDeadline() {
		}
	}

	/** A class with its own always-run-before date under the full policy. */
	@Policy(FULL)
	@ActivateHiddenBefore("1995-01-01 00:00 UTC")
	static class ClassActivation {
		/** Read reflectively. */
		@Testable
		void test() {
		}
	}

	/** A class without a policy. */
	static class NoPolicy {
		/** Read reflectively. */
		@Testable
		void test() {
		}
	}

	/** A class under the full policy, deactivated. */
	@Policy(value = FULL, activated = false)
	static class DeactivatedPolicy {
		/** Read reflectively. */
		@Testable
		void test() {
		}
	}

	/** A class under a policy without the behaviour category. */
	@Policy(FIXTURES + "PolicyWithoutTestBehavior.yaml")
	static class WithoutCategory {
		/** Read reflectively. */
		@Testable
		void test() {
		}
	}

	/** A class the full policy lists. */
	@Policy(FULL)
	static class ListedClass {
		/** Read reflectively. */
		@HiddenTest
		void test() {
		}

		/** A nested class inside the listed one. */
		class Inner {
			/** Read reflectively. */
			@HiddenTest
			void test() {
			}
		}
	}

	/** A class one of whose methods the full policy lists. */
	@Policy(FULL)
	static class Methods {
		/** Read reflectively. */
		@HiddenTest
		void listedMethod() {
		}

		/** Read reflectively. */
		@Testable
		void otherMethod() {
		}
	}

	/** A public class a policy lists as hidden. */
	@Policy(LISTS + "PolicyHiddenTestsContradictingClass.yaml")
	@Public
	static class PublicClass {
		/** Read reflectively. */
		@Testable
		void test() {
		}
	}

	/** A public class around a class declaring a test only subclasses run. */
	@Public
	static class PublicOuter {
		/** Declares a test its hidden subclass runs. */
		static class Base {
			/** Read reflectively. */
			@Testable
			void inheritedTest() {
			}
		}
	}

	/** A hidden class a policy lists as hidden, inheriting a test. */
	@Hidden
	@Policy(LISTS + "PolicyHiddenTestsHiddenChildOfPublic.yaml")
	static class HiddenChildOfPublic extends PublicOuter.Base {
	}

	/** A hidden class around a class declaring a test only subclasses run. */
	@Hidden
	static class HiddenOuter {
		/** Declares a test its public subclass runs. */
		static class Base {
			/** Read reflectively. */
			@Testable
			void inheritedTest() {
			}
		}
	}

	/** A public class a policy lists as hidden, inheriting a test. */
	@Public
	@Policy(LISTS + "PolicyHiddenTestsPublicChildOfHidden.yaml")
	static class PublicChildOfHidden extends HiddenOuter.Base {
	}

	/** A class a policy lists as hidden, one of whose tests is public. */
	@Policy(LISTS + "PolicyHiddenTestsContradictingMethod.yaml")
	static class ListedWithPublicMethod {
		/** Read reflectively. */
		@HiddenTest
		void test() {
		}

		/** Read reflectively. */
		@PublicTest
		void publicTest() {
		}
	}

	/** A class under a policy listing a class that does not exist. */
	@Policy(LISTS + "PolicyHiddenTestsUnmatchedClass.yaml")
	static class UnmatchedClass {
		/** Read reflectively. */
		@Testable
		void test() {
		}
	}

	/** A class under a policy listing a method that does not exist. */
	@Policy(LISTS + "PolicyHiddenTestsUnmatchedMethod.yaml")
	static class UnmatchedMethod {
		/** Read reflectively. */
		@Testable
		void test() {
		}
	}

	/**
	 * A class under a policy listing its helper method and a class without tests.
	 */
	@Policy(LISTS + "PolicyHiddenTestsNotATest.yaml")
	static class Helpers {
		/** Read reflectively. */
		@Testable
		void test() {
		}

		/**
		 * A helper the policy lists, which JUnit never runs as a test.
		 *
		 * @return a value
		 */
		int helper() {
			return 1;
		}
	}

	/** A class the policy lists, which has no tests. */
	static class NoTests {
	}

	/** An interface whose default method is inherited through another one. */
	interface GrandparentTests {
		/** Read reflectively. */
		@HiddenTest
		default void grandparentDefault() {
		}
	}

	/** An interface with a default test method, as JUnit runs it. */
	interface DefaultTests extends GrandparentTests {
		/** Read reflectively. */
		@HiddenTest
		default void interfaceDefault() {
		}
	}

	/** A class under a policy listing the default methods it inherits. */
	@Policy(LISTS + "PolicyHiddenTestsInheritedInterface.yaml")
	static class InheritsInterfaceDefaults implements DefaultTests {
		/** Read reflectively. */
		@Testable
		void test() {
		}
	}

	/**
	 * A class under a policy that hides unlisted tests, one method listed public.
	 */
	@Policy(LISTS + "PolicyHiddenTestsUnlistedHidden.yaml")
	static class UnlistedHidden {
		/** Read reflectively. */
		@Testable
		void unlistedMethod() {
		}

		/** Read reflectively. */
		@PublicTest
		void publicMethod() {
		}
	}

	/** A public class under a policy that hides unlisted tests. */
	@Policy(LISTS + "PolicyHiddenTestsUnlistedHidden.yaml")
	@Public
	static class UnlistedHiddenButPublicClass {
		/** Read reflectively. */
		@Testable
		void test() {
		}
	}

	/** A class under a policy whose public list names a missing method. */
	@Policy(LISTS + "PolicyHiddenTestsUnmatchedPublic.yaml")
	static class UnmatchedPublic {
		/** Read reflectively. */
		@Testable
		void test() {
		}
	}

	/** A class under a policy whose hidden list names its unannotated test. */
	@Policy(LISTS + "PolicyHiddenTestsUnsupervisedMethod.yaml")
	static class UnsupervisedMethod {
		/** Read reflectively; no Ares annotation puts it under Ares. */
		@Testable
		void test() {
		}
	}

	/**
	 * A class under a policy whose hidden list names it, without Ares annotations.
	 */
	@Policy(LISTS + "PolicyHiddenTestsUnsupervisedClass.yaml")
	static class UnsupervisedClass {
		/** Read reflectively; no Ares annotation puts it under Ares. */
		@Testable
		void test() {
		}
	}

	/**
	 * A hidden class under a policy whose hidden list names its unannotated test.
	 */
	@Policy(LISTS + "PolicyHiddenTestsSupervisedByClass.yaml")
	@Hidden
	static class SupervisedByClass {
		/** Read reflectively; the class annotation puts it under Ares. */
		@Testable
		void test() {
		}
	}

	/** A class under a policy whose hidden list names a test it only inherits. */
	@Policy(LISTS + "PolicyHiddenTestsInheritedUnsupervised.yaml")
	static class InheritingUnsupervisedTest extends UnsupervisedBase {
	}

	/** A class with an unannotated test that a subclass overrides. */
	static class UnsupervisedBase {
		/** Read reflectively; overridden below, so JUnit never runs it. */
		@Testable
		void test() {
		}
	}

	/**
	 * A class under a policy whose public list names its test, which overrides an
	 * unannotated one.
	 */
	@Policy(LISTS + "PolicyHiddenTestsOverriddenTest.yaml")
	static class OverridingSupervised extends UnsupervisedBase {
		/** Read reflectively; its own annotation puts it under Ares. */
		@Override
		@PublicTest
		void test() {
		}
	}
}
