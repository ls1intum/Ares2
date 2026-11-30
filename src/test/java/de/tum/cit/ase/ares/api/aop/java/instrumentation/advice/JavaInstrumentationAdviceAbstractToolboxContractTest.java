package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Field;
import java.util.AbstractMap;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.testutilities.AdviceBaseContract;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;

/**
 * Runs the shared base checks against this backend's toolbox base, plus the
 * field lookup only this backend has.
 */
class JavaInstrumentationAdviceAbstractToolboxContractTest extends AdviceBaseContract {

	/** Parameter types of the field lookup. */
	private static final Class<?>[] FIELD_LOOKUP = new Class<?>[] { Class.class, String.class };

	/** Selects this backend. */
	@Override
	protected AOPMode baseMode() {
		return AOPMode.INSTRUMENTATION;
	}

	/** A field is found at its place among the declared fields. */
	@Test
	void aFieldIsFoundAtItsPlace() {
		int expected = Arrays.stream(AbstractMap.SimpleEntry.class.getDeclaredFields()).map(Field::getName).toList()
				.indexOf("value");
		assertThat((Integer) AdviceSettings.call(JavaInstrumentationAdviceAbstractToolbox.class, "findFieldIndex",
				FIELD_LOOKUP, AbstractMap.SimpleEntry.class, "value")).isEqualTo(expected).isPositive();
	}

	/** Looking for a field the class does not have is refused. */
	@Test
	void aMissingFieldIsRefused() {
		assertThatThrownBy(() -> AdviceSettings.call(JavaInstrumentationAdviceAbstractToolbox.class, "findFieldIndex",
				FIELD_LOOKUP, AbstractMap.SimpleEntry.class, "missing")).isInstanceOf(SecurityException.class)
						.hasMessage(Messages.localized("security.instrumentation.field.not.found", "missing",
								AbstractMap.SimpleEntry.class.getName()));
	}
}
