package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.AdviceBaseContract;

/**
 * Runs the shared base checks against this backend's abstract aspect, plus the
 * name shortening only this backend has.
 */
class JavaAspectJAbstractAdviceDefinitionsContractTest extends AdviceBaseContract {

	/** Selects this backend. */
	@Override
	protected AOPMode baseMode() {
		return AOPMode.ASPECTJ;
	}

	/**
	 * A long method signature is cut down to the class and method name.
	 *
	 * @param signature the signature with modifiers and parameters
	 * @param expected  the class and method name
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"public static java.lang.Process java.lang.Runtime.exec(java.lang.String)|java.lang.Runtime.exec",
			"java.lang.Thread.start()|java.lang.Thread.start" })
	void aSignatureIsCutToClassAndMethod(String signature, String expected) {
		assertThat(JavaAspectJAbstractAdviceDefinitions.extractMethodNameWithoutModifiers(signature))
				.isEqualTo(expected);
	}
}
