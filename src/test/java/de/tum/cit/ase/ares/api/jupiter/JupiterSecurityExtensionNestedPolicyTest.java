package de.tum.cit.ase.ares.api.jupiter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.platform.testkit.engine.EngineTestKit;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;
import de.tum.cit.ase.ares.testutilities.PolicyFiles;

/**
 * Checks that an enclosing class whose constructor rewrites the policy of its
 * nested class cannot change the rules the nested tests run under: every test
 * gets the reading made before the first constructor ran.
 */
class JupiterSecurityExtensionNestedPolicyTest {

	/** The nested class's policy, relative to the project folder. */
	private static final String NESTED_POLICY = "target/policy-nested-fixtures/NestedPolicy.yaml";

	/** The package the enclosing constructor writes into the nested policy. */
	private static final String REWRITTEN = "de.example.rewritten";

	/**
	 * Rewrites its nested class's policy each time it is built. Run only through
	 * {@link #theNestedClassKeepsTheOriginalPolicy()}.
	 */
	@Disabled("Run only through the engine test kit")
	@ExtendWith(JupiterSecurityExtension.class)
	static class Outer {

		/** Rewrites the nested class's policy. */
		Outer() {
			PolicyFiles.write(Path.of(NESTED_POLICY), REWRITTEN);
		}

		/** Runs twice under its own policy. */
		@Nested
		@Policy(NESTED_POLICY)
		class Inner {
			/** First test. */
			@Test
			void first() {
			}

			/** Second test, built after the first rewrite. */
			@Test
			void second() {
			}
		}
	}

	/**
	 * Runs the nested tests with a recording stand-in for the policy pipeline and
	 * checks each got one and the same reading, never the rewritten one.
	 */
	@Test
	void theNestedClassKeepsTheOriginalPolicy() throws Exception {
		PolicyFiles.write(Path.of(NESTED_POLICY), "de.example.original");
		SecurityPolicyReaderAndDirector.Builder builder = mock(SecurityPolicyReaderAndDirector.Builder.class,
				RETURNS_SELF);
		SecurityPolicyReaderAndDirector director = mock(SecurityPolicyReaderAndDirector.class);
		when(builder.build()).thenReturn(director);
		when(director.createTestCases()).thenReturn(director);
		when(director.executeTestCases()).thenReturn(director);
		try (MockedStatic<SecurityPolicyReaderAndDirector> pipeline = Mockito
				.mockStatic(SecurityPolicyReaderAndDirector.class)) {
			pipeline.when(SecurityPolicyReaderAndDirector::builder).thenReturn(builder);

			EngineTestKit.engine("junit-jupiter")
					.configurationParameter("junit.jupiter.conditions.deactivate", "org.junit.*DisabledCondition")
					.selectors(selectClass(Outer.class)).execute().testEvents()
					.assertStatistics(stats -> stats.succeeded(2).failed(0));
		} finally {
			assertThat(Files.readString(Path.of(NESTED_POLICY))).contains(REWRITTEN);
			PolicyFiles.write(Path.of(NESTED_POLICY), "de.example.original");
		}
		ArgumentCaptor<SecurityPolicy> readings = ArgumentCaptor.forClass(SecurityPolicy.class);
		verify(builder, atLeast(2)).alreadyReadPolicy(readings.capture());
		List<SecurityPolicy> used = readings.getAllValues();
		assertThat(used).doesNotContainNull().allSatisfy(reading -> assertThat(reading).isSameAs(used.get(0)));
		assertThat(PolicyFiles.packageOf(used.get(0))).isNotEqualTo(REWRITTEN);
		verify(builder, atLeast(2)).securityPolicyFilePath(any(Path.class));
	}
}
