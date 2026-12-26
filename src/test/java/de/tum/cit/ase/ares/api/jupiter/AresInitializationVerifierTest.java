package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent;
import de.tum.cit.ase.ares.testutilities.LocalizedRefusal;

class AresInitializationVerifierTest {

	private static AresAutoInjectionSettings settings(boolean agent, boolean weaver) {
		Path project = Path.of("").toAbsolutePath();
		return new AresAutoInjectionSettings(true, true, "", agent, weaver, project, List.of());
	}

	@Test
	void aspectjSwitchedOffIsRefusedNamingTheSetting() {
		LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> AresInitializationVerifier.verify(AOPMode.ASPECTJ, settings(true, false)),
				"security.autoinjection.backend.unavailable", "AspectJ", AresAutoInjectionSettings.WEAVER_ENABLED);
	}

	@Test
	void instrumentationSwitchedOffIsRefusedNamingTheSetting() {
		LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> AresInitializationVerifier.verify(AOPMode.INSTRUMENTATION, settings(false, true)),
				"security.autoinjection.backend.unavailable", "instrumentation",
				AresAutoInjectionSettings.AGENT_ENABLED);
	}

	@Test
	void presentBackendsPass() {
		assumeTrue(JavaInstrumentationAgent.isAttached(), "the test JVM runs with the Ares agent attached");
		assertDoesNotThrow(() -> AresInitializationVerifier.verify(AOPMode.ASPECTJ, settings(true, true)));
		assertDoesNotThrow(() -> AresInitializationVerifier.verify(AOPMode.INSTRUMENTATION, settings(true, true)));
	}

	@Test
	void aspectjRuntimeIsFoundOnTheTestClassPath() {
		assumeTrue(AresInitializationVerifier.aspectjRuntimePresent());
		assertDoesNotThrow(() -> Class.forName(AresInitializationVerifier.ASPECTJ_RUNTIME_CLASS));
	}
}
