package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Constructor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.aspectj.JavaAspectJWeavingCheck;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.testutilities.AdviceBaseContract;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;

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

	/**
	 * The filter rules of this backend take their texts from Ares too, whatever the
	 * class loader of the current thread holds.
	 */
	@Test
	void aRuleTakesItsTextsFromAres() {
		Class<?>[] types = new Class<?>[] { String.class, Object[].class };
		String key = "aop.ignore.index.not.available";
		assertThat((String) withContextLoader(silentMessagesLoader(),
				() -> AdviceSettings.call(IgnoreValues.class, "localize", types, key, new Object[] { "x" })))
						.isEqualTo(Messages.localized(key, "x"));
	}

	/**
	 * Each aspect that only names join points exists once, so it can be woven, and
	 * the helper checking the weaving cannot be created.
	 *
	 * @throws ReflectiveOperationException if the helper has no hidden constructor
	 */
	@Test
	void eachPointcutAspectExistsOnce() throws ReflectiveOperationException {
		assertThat(JavaAspectJFileSystemPointcutDefinitions.aspectOf())
				.isSameAs(JavaAspectJFileSystemPointcutDefinitions.aspectOf());
		assertThat(JavaAspectJNetworkSystemPointcutDefinitions.hasAspect()).isTrue();
		assertThat(JavaAspectJNetworkSystemPointcutDefinitions.aspectOf()).isNotNull();
		assertThat(JavaAspectJCommandSystemPointcutDefinitions.aspectOf()).isNotNull();
		assertThat(JavaAspectJThreadSystemPointcutDefinitions.aspectOf()).isNotNull();
		assertThat(JavaAspectJWovenMarkerDefinitions.aspectOf()).isNotNull();
		Constructor<JavaAspectJWeavingCheck> hidden = JavaAspectJWeavingCheck.class.getDeclaredConstructor();
		hidden.setAccessible(true);
		assertThatThrownBy(hidden::newInstance).cause().isInstanceOf(SecurityException.class)
				.hasMessageContaining("JavaAspectJWeavingCheck");
	}
}
