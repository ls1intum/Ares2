package de.tum.cit.ase.ares.api.securitytest.java.writer;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.StrictTimeoutConfiguration;
import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;

/**
 * Checks what the strict-timeout writer generates for a precompile exercise,
 * and that it removes exactly that again.
 */
class StrictTimeoutWriterTest extends GeneratedHookFilesTest.Project {

	/** Without the setting, nothing is generated or registered. */
	@Test
	void writesNothingWithoutTheSetting() {
		GeneratedHookFiles.Contribution generated = writer(null).write(TestBehaviorConfiguration.builder().build(),
				PACKAGE, testFolder);

		assertThat(generated.written()).isEmpty();
		assertThat(generated.jupiterHooks()).isEmpty();
		assertThat(source(StrictTimeoutSources.JUPITER_HOOK)).doesNotExist();
	}

	/**
	 * With the setting, the JUnit interceptor and its sentinel are written and
	 * registered.
	 *
	 * @throws IOException if a written file cannot be read
	 */
	@Test
	void writesTheJupiterInterceptor() throws IOException {
		GeneratedHookFiles.Contribution generated = writer(null).write(configured(), PACKAGE, testFolder);

		assertThat(generated.jupiterHooks()).containsExactly(StrictTimeoutSources.JUPITER_HOOK);
		assertThat(source(StrictTimeoutSources.JUPITER_HOOK)).content()
				.contains("public final class GeneratedStrictTimeout implements InvocationInterceptor")
				.contains("private static <T> T executeWithTimeout(")
				.contains("future.get(timeoutNanos, TimeUnit.NANOSECONDS)")
				.contains("com.example.ares.api.localization.Messages.localized(\"timeout.failure_message\"").contains(
						"de.tum.cit.ase.ares.generated.GeneratedTestBehaviorSettings.REGARDING_THE_STRICT_TIMEOUT_THE_STRICT_TIMEOUT_NANOS");
		assertThat(source(StrictTimeoutSources.JUPITER_SENTINEL)).content()
				.contains("class GeneratedStrictTimeoutSentinelTest");
	}

	/**
	 * Generating twice writes the same files, and the hook registers its loader
	 * with the copied thread checks of both backends.
	 *
	 * @throws IOException if a written file cannot be read
	 */
	@Test
	void aSecondRunWritesTheSameFiles() throws IOException {
		writer(null).write(configured(), PACKAGE, testFolder);
		String hook = Files.readString(source(StrictTimeoutSources.JUPITER_HOOK));
		assertThat(hook).contains("registerGeneratedHookLoader").contains("generated.hook.registration.failed")
				.contains(PACKAGE
						+ ".ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemAdviceDefinitions");

		writer(null).write(configured(), PACKAGE, testFolder);

		assertThat(Files.readString(source(StrictTimeoutSources.JUPITER_HOOK))).isEqualTo(hook);
	}

	/**
	 * Removing the setting removes the hooks, source and compiled.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void removingTheSettingRemovesTheHooks() throws IOException {
		BuildToolConfiguration layout = mavenLayout();
		writer(layout).write(configured(), PACKAGE, testFolder);
		Path compiled = projectRoot
				.resolve("target/test-classes/de/tum/cit/ase/ares/generated/GeneratedStrictTimeout.class");
		Files.createDirectories(compiled.getParent());
		Files.write(compiled, new byte[] { (byte) 0xCA, (byte) 0xFE });

		writer(layout).write(TestBehaviorConfiguration.builder().build(), PACKAGE, testFolder);

		assertThat(source(StrictTimeoutSources.JUPITER_HOOK)).doesNotExist();
		assertThat(source(StrictTimeoutSources.JUPITER_SENTINEL)).doesNotExist();
		assertThat(compiled).doesNotExist();
	}

	/**
	 * The writer for this test's exercise, confining nothing.
	 *
	 * @param layout the build layout, or null.
	 * @return the writer
	 */
	private StrictTimeoutWriter writer(BuildToolConfiguration layout) {
		return new StrictTimeoutWriter(new GeneratedHookFiles(projectRoot, layout, UnaryOperator.identity()));
	}

	/**
	 * A configuration with a strict timeout.
	 *
	 * @return the configuration
	 */
	private static TestBehaviorConfiguration configured() {
		return TestBehaviorConfiguration.builder().regardingTheStrictTimeoutForTheTestCases(
				StrictTimeoutConfiguration.builder().theStrictTimeoutIs("2 SECONDS").build()).build();
	}
}
