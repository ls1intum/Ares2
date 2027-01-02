package de.tum.cit.ase.ares.api.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.JupiterContext;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks that a policy's test behaviour is read once per file and test class,
 * so changing the file while tests run changes nothing, and that a method-level
 * policy keeps its own settings.
 */
class ConfigurationUtilsTestBehaviorCacheTest {

	/** The class-level policy, rewritten by the tests. */
	private static final String CLASS_POLICY = "target/test-behavior-cache/ClassPolicy.yaml";

	/** The method-level policy, with a different timeout. */
	private static final String METHOD_POLICY = "target/test-behavior-cache/MethodPolicy.yaml";

	/** A policy only one test writes, with a timeout that cannot be read. */
	private static final String BROKEN_POLICY = "target/test-behavior-cache/BrokenPolicy.yaml";

	/** The policy naming a custom I/O manager. */
	private static final String MANAGER_POLICY = "target/test-behavior-cache/ManagerPolicy.yaml";

	/** The custom manager the policy names, accepted under the test loader. */
	private static final String MANAGER = IOManagerReferenceTest.class.getCanonicalName() + ".RecordingManager";

	/** Writes the policies before each test. */
	@BeforeEach
	void writePolicies() throws IOException {
		write(CLASS_POLICY, "2 SECONDS");
		write(METHOD_POLICY, "7 SECONDS");
		writeManagerPolicy();
	}

	/**
	 * A test class of another loader that shares the policy gets the manager
	 * checked against its own loader, not the one the first class was given.
	 */
	@Test
	void theCustomManagerIsCheckedForEachLoader() throws Exception {
		ExtensionContext classContext = classContext();
		JupiterContext first = JupiterContext.of(methodContext(classContext, "managerPolicyTest"));
		JupiterContext foreign = JupiterContext
				.of(methodContext(classContext, "managerPolicyTest", foreignFixtureClass()));

		assertThat(ConfigurationUtils.findPolicyCustomIOManager(first))
				.contains(IOManagerReferenceTest.RecordingManager.class);
		assertThatThrownBy(() -> ConfigurationUtils.findPolicyCustomIOManager(foreign))
				.isInstanceOf(SecurityException.class).hasMessageContaining(MANAGER);
		assertThatThrownBy(() -> ConfigurationUtils.findPolicyCustomIOManager(foreign))
				.isInstanceOf(SecurityException.class).hasMessageContaining(MANAGER);
		assertThat(ConfigurationUtils.findPolicyCustomIOManager(first))
				.contains(IOManagerReferenceTest.RecordingManager.class);
	}

	/** The same loader keeps the manager it was given, also for a later test. */
	@Test
	void theSameLoaderKeepsItsManager() throws Exception {
		ExtensionContext classContext = classContext();
		JupiterContext first = JupiterContext.of(methodContext(classContext, "managerPolicyTest"));
		JupiterContext second = JupiterContext.of(methodContext(classContext, "managerPolicyTest"));

		assertThat(ConfigurationUtils.findPolicyCustomIOManager(first))
				.isEqualTo(ConfigurationUtils.findPolicyCustomIOManager(second))
				.contains(IOManagerReferenceTest.RecordingManager.class);
	}

	/** A rewrite after the first read changes nothing for the same class. */
	@Test
	void aRewriteAfterTheFirstReadChangesNothing() throws Exception {
		ExtensionContext classContext = classContext();
		JupiterContext context = JupiterContext.of(methodContext(classContext, "classPolicyTest"));

		ConfigurationUtils.prepareTestBehavior(context);
		write(CLASS_POLICY, "9 SECONDS");

		assertThat(ConfigurationUtils.findPolicyStrictTimeout(context).orElseThrow().timeout())
				.isEqualTo(Duration.ofSeconds(2));
	}

	/** Another run in the same JVM keeps the first reading of the file too. */
	@Test
	void anotherRunInTheSameJvmKeepsTheFirstReading() throws Exception {
		ConfigurationUtils.prepareTestBehavior(JupiterContext.of(methodContext(classContext(), "classPolicyTest")));
		write(CLASS_POLICY, "9 SECONDS");

		JupiterContext other = JupiterContext.of(methodContext(classContext(), "classPolicyTest"));
		assertThat(ConfigurationUtils.findPolicyStrictTimeout(other).orElseThrow().timeout())
				.isEqualTo(Duration.ofSeconds(2));
	}

	/**
	 * Another test class of the same run keeps the run's first reading, so test
	 * code that rewrites the file cannot change a later class's settings.
	 */
	@Test
	void anotherClassOfTheRunKeepsTheFirstReading() throws Exception {
		ExtensionContext firstClass = classContext();
		ConfigurationUtils.prepareTestBehavior(JupiterContext.of(methodContext(firstClass, "classPolicyTest")));
		write(CLASS_POLICY, "9 SECONDS");

		JupiterContext other = JupiterContext.of(methodContext(classContextIn(firstClass), "classPolicyTest"));
		assertThat(ConfigurationUtils.findPolicyStrictTimeout(other).orElseThrow().timeout())
				.isEqualTo(Duration.ofSeconds(2));
	}

	/** A method-level policy is read up front and keeps its own settings. */
	@Test
	void aMethodLevelPolicyKeepsItsOwnSettings() throws Exception {
		ExtensionContext classContext = classContext();
		ConfigurationUtils.prepareTestBehavior(JupiterContext.of(methodContext(classContext, "classPolicyTest")));
		write(METHOD_POLICY, "9 SECONDS");

		JupiterContext methodPolicy = JupiterContext.of(methodContext(classContext, "methodPolicyTest"));
		assertThat(ConfigurationUtils.findPolicyStrictTimeout(methodPolicy).orElseThrow().timeout())
				.isEqualTo(Duration.ofSeconds(7));
	}

	/**
	 * A policy read up front keeps its settings after its file is deleted, so the
	 * test does not resolve the file again before using what was prepared.
	 */
	@Test
	void aPreparedPolicySurvivesItsFileBeingDeleted() throws Exception {
		ExtensionContext classContext = classContext();
		JupiterContext context = JupiterContext.of(methodContext(classContext, "classPolicyTest"));

		ConfigurationUtils.prepareTestBehavior(context);
		Files.delete(Path.of(CLASS_POLICY));

		assertThat(ConfigurationUtils.findPolicyStrictTimeout(context).orElseThrow().timeout())
				.isEqualTo(Duration.ofSeconds(2));
	}

	/**
	 * A policy that failed to read up front keeps its error after its file is
	 * deleted, rather than reporting the file as missing.
	 */
	@Test
	void aPreparedBrokenPolicyKeepsItsErrorAfterItsFileIsDeleted() throws Exception {
		write(BROKEN_POLICY, "never");
		ExtensionContext classContext = classContext();
		JupiterContext context = JupiterContext.of(methodContext(classContext, "brokenPolicyTest"));
		ConfigurationUtils.prepareTestBehavior(context);
		Throwable original = catchThrowable(() -> ConfigurationUtils
				.findPolicyStrictTimeout(JupiterContext.of(methodContext(classContext, "brokenPolicyTest"))));

		Files.delete(Path.of(BROKEN_POLICY));

		assertThat(original).isInstanceOf(SecurityException.class);
		assertThatThrownBy(() -> ConfigurationUtils.findPolicyStrictTimeout(context)).isSameAs(original);
	}

	/** A deactivated policy contributes no test behaviour. */
	@Test
	void aDeactivatedPolicyContributesNothing() throws Exception {
		JupiterContext context = JupiterContext.of(methodContext(classContext(), "deactivatedPolicyTest"));
		assertThat(ConfigurationUtils.findPolicyStrictTimeout(context)).isEmpty();
	}

	/**
	 * An active method policy that names no file is refused for the timeout, the
	 * output and the I/O manager after reading ahead, not hiding the class policy.
	 */
	@Test
	void aBlankMethodPolicyHidingTheClassPolicyIsRefused() throws Exception {
		JupiterContext context = JupiterContext.of(methodContext(classContext(), "policyWithoutFileTest"));
		String blank = Messages.localized("security.policy.blank.hides.policy.file",
				CacheFixture.class.getName() + "#policyWithoutFileTest", CLASS_POLICY, CacheFixture.class.getName());

		ConfigurationUtils.prepareTestBehavior(context);

		assertThatThrownBy(() -> ConfigurationUtils.findPolicyStrictTimeout(context))
				.isInstanceOf(SecurityException.class).hasMessage(blank);
		assertThatThrownBy(() -> ConfigurationUtils.findPolicyCustomIOManager(context))
				.isInstanceOf(SecurityException.class).hasMessage(blank);
		assertThatThrownBy(() -> ConfigurationUtils.resolveOutputMirroring(context))
				.isInstanceOf(SecurityException.class).hasMessage(blank);
	}

	/**
	 * Writes the policy naming the custom manager, with the test classes and the
	 * student package under which the test loader accepts it.
	 */
	private static void writeManagerPolicy() throws IOException {
		Path file = Path.of(MANAGER_POLICY);
		Files.createDirectories(file.getParent());
		Files.writeString(file, """
				thisPolicyFileCompliesToThePolicyVersion: 2
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
				  theSupervisedCodeUsesTheFollowingPackage: "de.tum.cit.ase.ares.api.policy.policySubComponents"
				  theMainClassInsideThisPackageIs: "PolicyDuration"
				  theFollowingClassesAreTestClasses:
				    - "%s"
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions: []
				    regardingNetworkConnections: []
				    regardingCommandExecutions: []
				    regardingThreadCreations: []
				    regardingPackageImports: []
				    regardingTimeouts: []
				  theFollowingTestBehaviorIsConfigured:
				    regardingTheOutputOfTheTestCases:
				      theInputAndOutputAreManagedBy: CUSTOM
				      theCustomInputAndOutputManagerIs: "%s"
				""".formatted(IOManagerReferenceTest.class.getCanonicalName(), MANAGER));
	}

	/**
	 * The fixture class loaded again by a loader that defines only the fixture, so
	 * the manager cannot be loaded through it. It never defines the manager: a
	 * class whose interface it cannot see would fail the instrumentation agent's
	 * transformation and so every later test of the run.
	 *
	 * @return the fixture class of the other loader.
	 */
	private static Class<?> foreignFixtureClass() throws Exception {
		URL testOutput = CacheFixture.class.getProtectionDomain().getCodeSource().getLocation();
		URLClassLoader foreign = new FixtureOnlyClassLoader(testOutput);
		return Class.forName(CacheFixture.class.getName(), false, foreign);
	}

	/**
	 * Writes a policy with the given strict timeout.
	 *
	 * @param path    where to write it.
	 * @param timeout the timeout.
	 */
	private static void write(String path, String timeout) throws IOException {
		Path file = Path.of(path);
		Files.createDirectories(file.getParent());
		Files.writeString(file, """
				thisPolicyFileCompliesToThePolicyVersion: 2
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
				  theFollowingClassesAreTestClasses: []
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions: []
				    regardingNetworkConnections: []
				    regardingCommandExecutions: []
				    regardingThreadCreations: []
				    regardingPackageImports: []
				    regardingTimeouts: []
				  theFollowingTestBehaviorIsConfigured:
				    regardingTheStrictTimeoutForTheTestCases:
				      theStrictTimeoutIs: "%s"
				""".formatted(timeout));
	}

	/**
	 * A class context of {@link CacheFixture} with a working store, whose lookup
	 * and compute operations share one map, as JUnit's store does.
	 *
	 * @return the context.
	 */
	private static ExtensionContext classContext() {
		ExtensionContext classContext = mock(ExtensionContext.class);
		Map<Object, Object> values = new HashMap<>();
		ExtensionContext.Store store = mock(ExtensionContext.Store.class);
		when(store.getOrComputeIfAbsent(any(), any(), any())).thenAnswer(call -> {
			Function<Object, Object> creator = call.getArgument(1);
			return values.computeIfAbsent(call.getArgument(0), creator);
		});
		when(store.get(any(), any(Class.class))).thenAnswer(call -> {
			Class<?> type = call.getArgument(1);
			return type.cast(values.get(call.getArgument(0)));
		});
		when(classContext.getStore(any())).thenReturn(store);
		when(classContext.getTestClass()).thenReturn(Optional.of(CacheFixture.class));
		when(classContext.getTestMethod()).thenReturn(Optional.empty());
		when(classContext.getElement()).thenReturn(Optional.of(CacheFixture.class));
		when(classContext.getParent()).thenReturn(Optional.empty());
		when(classContext.getRoot()).thenReturn(classContext);
		return classContext;
	}

	/**
	 * A class context of {@link CacheFixture} in the run of another class context.
	 *
	 * @param sameRun a class context of the run.
	 * @return the context.
	 */
	private static ExtensionContext classContextIn(ExtensionContext sameRun) {
		ExtensionContext classContext = classContext();
		when(classContext.getRoot()).thenReturn(sameRun);
		return classContext;
	}

	/**
	 * A method context below a class context.
	 *
	 * @param classContext the class context.
	 * @param methodName   the fixture method.
	 * @return the context.
	 */
	private static ExtensionContext methodContext(ExtensionContext classContext, String methodName)
			throws NoSuchMethodException {
		return methodContext(classContext, methodName, CacheFixture.class);
	}

	/**
	 * A method context below a class context, reporting the given test class, whose
	 * loader is the one Ares uses for the test.
	 *
	 * @param classContext the class context.
	 * @param methodName   the fixture method.
	 * @param testClass    the test class reported.
	 * @return the context.
	 */
	private static ExtensionContext methodContext(ExtensionContext classContext, String methodName, Class<?> testClass)
			throws NoSuchMethodException {
		Method method = CacheFixture.class.getDeclaredMethod(methodName);
		ExtensionContext methodContext = mock(ExtensionContext.class);
		when(methodContext.getTestClass()).thenReturn(Optional.<Class<?>>of(testClass));
		when(methodContext.getTestMethod()).thenReturn(Optional.of(method));
		when(methodContext.getElement()).thenReturn(Optional.of(method));
		when(methodContext.getParent()).thenReturn(Optional.of(classContext));
		return methodContext;
	}

	/** The test class whose policies are read. */
	@Policy(CLASS_POLICY)
	static final class CacheFixture {

		/** Uses the class policy. */
		void classPolicyTest() {
			// Read through the mocked context only.
		}

		/** Uses its own policy. */
		@Policy(METHOD_POLICY)
		void methodPolicyTest() {
			// Read through the mocked context only.
		}

		/** Uses the policy that cannot be read. */
		@Policy(BROKEN_POLICY)
		void brokenPolicyTest() {
			// Read through the mocked context only.
		}

		/** Uses the policy naming a custom manager. */
		@Policy(MANAGER_POLICY)
		void managerPolicyTest() {
			// Read through the mocked context only.
		}

		/** Uses a deactivated policy. */
		@Policy(value = CLASS_POLICY, activated = false)
		void deactivatedPolicyTest() {
			// Read through the mocked context only.
		}

		/** Uses an active policy that names only the folder of the code, no file. */
		@Policy(withinPath = "classes/example")
		void policyWithoutFileTest() {
			// Read through the mocked context only.
		}
	}

	/**
	 * A loader over the test output that defines the fixture class and nothing else
	 * from it; anything else comes from the platform loader or is not found.
	 */
	private static final class FixtureOnlyClassLoader extends URLClassLoader {

		/**
		 * Creates the loader.
		 *
		 * @param testOutput the test output folder.
		 */
		FixtureOnlyClassLoader(URL testOutput) {
			super(new URL[] { testOutput }, ClassLoader.getPlatformClassLoader());
		}

		/**
		 * Defines the fixture class from the test output and refuses every other one.
		 *
		 * @param name the binary class name.
		 * @return the fixture class.
		 * @throws ClassNotFoundException for any other class.
		 */
		@Override
		protected Class<?> findClass(String name) throws ClassNotFoundException {
			if (!CacheFixture.class.getName().equals(name)) {
				throw new ClassNotFoundException(name);
			}
			return super.findClass(name);
		}
	}
}
