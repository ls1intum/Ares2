package de.tum.cit.ase.ares.api.dynamic;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Modifier;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.opentest4j.AssertionFailedError;

/**
 * Checks each modifier check a test can ask a class, constructor, method or
 * field for: it accepts a member that has the wanted modifiers and fails one
 * that lacks them, naming the member.
 */
class CheckTest {

	/** The member description each check is given. */
	private static final String DESCRIPTION = "the member";

	/**
	 * Every check with modifiers it accepts.
	 *
	 * @return the check and the accepted modifiers
	 */
	static Stream<Arguments> accepted() {
		return Stream.of(Arguments.of(Check.STATIC, Modifier.STATIC), Arguments.of(Check.NOT_STATIC, 0),
				Arguments.of(Check.FINAL, Modifier.FINAL), Arguments.of(Check.NOT_FINAL, 0),
				Arguments.of(Check.PUBLIC, Modifier.PUBLIC), Arguments.of(Check.NOT_PUBLIC, Modifier.PRIVATE),
				Arguments.of(Check.PACKAGE_PRIVATE, 0),
				Arguments.of(Check.PACKAGE_PRIVATE, Modifier.STATIC | Modifier.FINAL));
	}

	/**
	 * Every check with modifiers it refuses and the wording of the refusal.
	 *
	 * @return the check, the refused modifiers and the message key
	 */
	static Stream<Arguments> refused() {
		return Stream.of(Arguments.of(Check.STATIC, 0, "dynamics.check.not_static"),
				Arguments.of(Check.NOT_STATIC, Modifier.STATIC, "dynamics.check.static"),
				Arguments.of(Check.FINAL, 0, "dynamics.check.not_final"),
				Arguments.of(Check.NOT_FINAL, Modifier.FINAL, "dynamics.check.final"),
				Arguments.of(Check.PUBLIC, Modifier.PRIVATE, "dynamics.check.not_public"),
				Arguments.of(Check.NOT_PUBLIC, Modifier.PUBLIC, "dynamics.check.public"),
				Arguments.of(Check.PACKAGE_PRIVATE, Modifier.PUBLIC, "dynamics.check.not_package"),
				Arguments.of(Check.PACKAGE_PRIVATE, Modifier.PRIVATE, "dynamics.check.not_package"),
				Arguments.of(Check.PACKAGE_PRIVATE, Modifier.PROTECTED, "dynamics.check.not_package"));
	}

	/**
	 * A check accepts a member that has the modifiers it asks for.
	 *
	 * @param check     the check
	 * @param modifiers the member's modifiers
	 */
	@ParameterizedTest
	@MethodSource("accepted")
	void acceptsMatchingModifiers(Check check, int modifiers) {
		assertThatCode(() -> check.checkModifiers(modifiers, () -> DESCRIPTION)).doesNotThrowAnyException();
	}

	/**
	 * A check fails a member that lacks the modifiers it asks for, with a message
	 * naming the member.
	 *
	 * @param check     the check
	 * @param modifiers the member's modifiers
	 * @param key       the key of the expected message
	 */
	@ParameterizedTest
	@MethodSource("refused")
	void refusesOtherModifiers(Check check, int modifiers, String key) {
		assertThatThrownBy(() -> check.checkModifiers(modifiers, () -> DESCRIPTION))
				.isInstanceOf(AssertionFailedError.class).hasMessage(localized(key, DESCRIPTION));
	}
}
