package de.tum.cit.ase.ares.api.dynamic;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.text.SimpleDateFormat;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;

/**
 * Checks how a dynamic field, the helper a test uses to read and write a field
 * it only knows by name, finds the field, reads and writes it, and reports what
 * went wrong.
 */
class DynamicFieldAccessTest {

	/** The field name of {@link SimpleDateFormat} the access tests use. */
	private static final String CLOSED_FIELD = "serialVersionOnStream";

	/** A class with instance, static and final fields. */
	static final class Counter {

		/** A static field only {@link #setStaticWritesTheField()} changes. */
		static int total;

		/** A static final field, which cannot be written. */
		static final int MAX = 3;

		/**
		 * An instance field that can be written. It is private, so the helper has to
		 * make it accessible first. PMD does not see the test reach it.
		 */
		@SuppressWarnings("PMD.UnusedPrivateField")
		private int count;

		/** An instance field that is final. */
		final String name;

		/**
		 * Creates a counter.
		 *
		 * @param name the name
		 */
		Counter(String name) {
			this.name = name;
		}
	}

	/** An interface with a constant, implemented twice by {@link Diamond}. */
	interface Shared {

		/** The constant both ways up from {@link Diamond} lead to. */
		int SHARED = 7;

		/**
		 * Gives the interface a method, so it describes a type rather than only holding
		 * a constant.
		 *
		 * @return the constant
		 */
		default int shared() {
			return SHARED;
		}
	}

	/** Implements {@link Shared} for the first time. */
	static class DiamondBase implements Shared {
	}

	/** Implements {@link Shared} again, so the lookup meets it twice. */
	static final class Diamond extends DiamondBase implements Shared {
	}

	/**
	 * A field looked up while ignoring case is found under another case, either way
	 * round.
	 */
	@Test
	void ignoringCaseFindsTheFieldUnderAnotherCase() {
		var counter = new Counter("a");
		counter.count = 5;
		var owner = DynamicClass.toDynamic(Counter.class);
		assertThat(new DynamicField<>(owner, int.class, true, "COUNT").getOf(counter)).isEqualTo(5);
		assertThat(new DynamicField<>(owner, int.class, true, "max").getStatic()).isEqualTo(3);
		assertThat(new DynamicField<>(owner, int.class, false, "max").exists()).isFalse();
	}

	/** A constant reached through two ways up the hierarchy is found. */
	@Test
	void constantReachedTwiceIsFound() {
		assertThat(DynamicClass.toDynamic(Diamond.class).field(int.class, "SHARED").getStatic()).isEqualTo(7);
	}

	/**
	 * Reading a field the module system keeps closed is reported as not accessible.
	 * The field belongs to the documented serialised form of
	 * {@link SimpleDateFormat}, and its package is not opened to the tests; if the
	 * build ever opens it, pick another one.
	 */
	@Test
	void readingAClosedFieldIsReportedAsNotAccessible() {
		var owner = DynamicClass.toDynamic(SimpleDateFormat.class);
		var field = owner.field(int.class, CLOSED_FIELD);
		assertThatThrownBy(() -> field.getOf(new SimpleDateFormat())).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.field.access", List.of(CLOSED_FIELD), owner))
				.hasCauseInstanceOf(IllegalAccessException.class);
	}

	/**
	 * Writing a field the module system keeps closed is reported as not accessible.
	 */
	@Test
	void writingAClosedFieldIsReportedAsNotAccessible() {
		var owner = DynamicClass.toDynamic(SimpleDateFormat.class);
		var field = owner.field(int.class, CLOSED_FIELD);
		assertThatThrownBy(() -> field.setOf(new SimpleDateFormat(), 1)).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.field.access", List.of(CLOSED_FIELD), owner))
				.hasCauseInstanceOf(IllegalAccessException.class);
	}

	/** Writing a final field is refused. */
	@Test
	void writingAFinalFieldIsRefused() {
		var owner = DynamicClass.toDynamic(Counter.class);
		var field = owner.field(String.class, "name");
		assertThatThrownBy(() -> field.setOf(new Counter("a"), "b")).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.field.final", List.of("name"), owner));
	}

	/** Writing a value of the wrong type names the type of the value. */
	@Test
	@SuppressWarnings({ "unchecked", "rawtypes" })
	void writingAValueOfTheWrongTypeNamesItsType() {
		var owner = DynamicClass.toDynamic(Counter.class);
		DynamicField raw = owner.field(int.class, "count");
		assertThatThrownBy(() -> raw.setOf(new Counter("a"), "text")).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.field.cast_set", List.of("count"), owner, "int", String.class));
	}

	/** Reading a field from an object of another class is reported. */
	@Test
	void readingFromAWrongObjectIsReported() {
		var owner = DynamicClass.toDynamic(Counter.class);
		var field = owner.field(int.class, "count");
		assertThatThrownBy(() -> field.getOf("not a counter")).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.field.target", List.of("count"), owner));
	}

	/** Reading an instance field without an object is reported as not static. */
	@Test
	void readingAnInstanceFieldStaticallyIsReported() {
		var owner = DynamicClass.toDynamic(Counter.class);
		var field = owner.field(int.class, "count");
		assertThatThrownBy(field::getStatic).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.field.static", List.of("count"), owner));
	}

	/** Writing an instance field without an object is reported as not static. */
	@Test
	void writingAnInstanceFieldStaticallyIsReported() {
		var owner = DynamicClass.toDynamic(Counter.class);
		var field = owner.field(int.class, "count");
		assertThatThrownBy(() -> field.setStatic(1)).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.field.static", List.of("count"), owner));
	}

	/** Writing a static final field is refused. */
	@Test
	void writingAStaticFinalFieldIsRefused() {
		var owner = DynamicClass.toDynamic(Counter.class);
		var field = owner.field(int.class, "MAX");
		assertThatThrownBy(() -> field.setStatic(4)).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.field.final", List.of("MAX"), owner));
	}

	/**
	 * A static field is written and read back; the old value is restored
	 * afterwards.
	 */
	@Test
	void setStaticWritesTheField() {
		var field = DynamicClass.toDynamic(Counter.class).field(int.class, "total");
		int before = Counter.total;
		try {
			field.setStatic(before + 9);
			assertThat(field.getStatic()).isEqualTo(before + 9);
			assertThat(Counter.total).isEqualTo(before + 9);
		} finally {
			Counter.total = before;
		}
	}

	/** A field that is not declared cannot be looked up. */
	@Test
	void missingFieldIsReported() {
		var field = DynamicClass.toDynamic(Counter.class).field(int.class, "absent");
		assertThatThrownBy(field::toField).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.field.not_found", List.of("absent")));
	}

	/** The text of a field is its class and the names it was looked up by. */
	@Test
	void toStringNamesClassAndNames() {
		var owner = DynamicClass.toDynamic(Counter.class);
		assertThat(owner.field(int.class, "count")).hasToString(owner + ".[count]");
	}

	/** A field passes a modifier check it meets and fails one it does not. */
	@Test
	void checkComparesTheModifiersOfTheField() {
		var field = DynamicClass.toDynamic(Counter.class).field(int.class, "count");
		assertThatCode(() -> field.check(Check.NOT_STATIC)).doesNotThrowAnyException();
		assertThatThrownBy(() -> field.check(Check.STATIC)).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.check.not_static", localized("dynamics.field.name", field)));
	}
}
