package de.tum.cit.ase.ares.api.securitytest.java.writer;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;

import de.tum.cit.ase.ares.api.policy.policySubComponents.TestBehaviorConfiguration;

/**
 * Writes the generated hook that prepares every test, see
 * {@link TestGateSources}. It goes with every other generated hook.
 *
 * @since 2.3.0
 * @author Markus Paulsen
 */
final class TestGateWriter {

	/** The shared generated-file handling of this exercise. */
	@Nonnull
	private final GeneratedHookFiles hookFiles;

	/**
	 * Creates the writer for one exercise.
	 *
	 * @param hookFiles the shared generated-file handling.
	 */
	TestGateWriter(@Nonnull GeneratedHookFiles hookFiles) {
		this.hookFiles = Objects.requireNonNull(hookFiles, "hookFiles must not be null");
	}

	/**
	 * Writes the hook, or removes it when no hook is generated at all.
	 *
	 * @param wanted         whether other hooks are generated.
	 * @param configuration  the policy's behaviour configuration.
	 * @param packageName    the exercise package the copied Ares classes live in.
	 * @param testFolderPath the test source root.
	 * @return what was written and which hook to register
	 */
	@Nonnull
	GeneratedHookFiles.Contribution write(boolean wanted, @Nonnull TestBehaviorConfiguration configuration,
			@Nonnull String packageName, @Nonnull Path testFolderPath) {
		if (!wanted) {
			hookFiles.deleteGenerated(testFolderPath, TestGateSources.JUPITER_HOOK);
			return GeneratedHookFiles.Contribution.NONE;
		}
		return new GeneratedHookFiles.Contribution(
				List.of(hookFiles.writeSource(testFolderPath, TestGateSources.JUPITER_HOOK,
						TestGateSources.jupiterHook(packageName + ".ares.api.localization.Messages",
								HiddenTestsWriter.contributes(configuration),
								StrictTimeoutWriter.contributes(configuration), hookFiles.knowsClassTemplates()))),
				List.of(TestGateSources.JUPITER_HOOK));
	}
}
