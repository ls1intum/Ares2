package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;
import de.tum.cit.ase.ares.testutilities.CommandSystemContract;

/** Runs the shared command rules against this backend. */
class JavaAspectJCommandSystemContractTest extends CommandSystemContract {

	/** Selects this backend. */
	@Override
	protected AOPMode commandMode() {
		return AOPMode.ASPECTJ;
	}

	/**
	 * A class without the named field is refused rather than read at a guessed
	 * place.
	 */
	@Test
	void aMissingFieldIsRefused() {
		Class<?>[] types = new Class<?>[] { Class.class, String.class };
		assertThatThrownBy(() -> AdviceSettings.call(JavaAspectJCommandSystemAdviceDefinitions.class, "findFieldIndex",
				types, Object.class, "noSuchField")).isInstanceOf(SecurityException.class)
						.hasMessageContaining("noSuchField");
		assertThat((Integer) AdviceSettings.call(JavaAspectJCommandSystemAdviceDefinitions.class, "findFieldIndex",
				types, ProcessBuilder.class, "command")).isNotNegative();
	}
}
