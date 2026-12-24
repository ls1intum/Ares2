package de.tum.cit.ase.ares.api.dynamic;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.function.IntSupplier;

import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;

/**
 * Checks how a dynamic class, the helper a test uses to reach a class it only
 * knows by name, finds, compares and casts, and how it scans a class for
 * members that should not be visible.
 */
class DynamicClassLookupTest {

	/** The binary name of {@link Nested}, as a test would write it. */
	private static final String NESTED_BINARY_NAME = DynamicClassLookupTest.class.getName() + "$Nested";

	/** A nested class, whose binary and canonical names differ. */
	static final class Nested {

		/** The value the member lookups find. */
		int value;

		/**
		 * The method the member lookups find.
		 *
		 * @return the value
		 */
		int value() {
			return value;
		}
	}

	/** Declares a public static helper next to a package-private method. */
	static final class PublicHelperFixture {

		/**
		 * The public helper a scan reports unless it is listed as allowed.
		 *
		 * @return one
		 */
		public static int helper() {
			return 1;
		}

		/**
		 * A package-private method, which a scan counts without reporting. Its lambda
		 * makes the compiler add a hidden method, which a scan skips.
		 *
		 * @return the helper's value plus one
		 */
		int internal() {
			IntSupplier next = () -> helper() + 1;
			return next.getAsInt();
		}
	}

	/** Overrides only a public method of {@link Object}. */
	static final class ToStringFixture {

		/** {@inheritDoc} */
		@Override
		public String toString() {
			return "fixture";
		}
	}

	/** Declares a protected method. */
	static class ProtectedFixture {

		/**
		 * The protected method a scan reports unless it is listed as allowed.
		 *
		 * @return one
		 */
		protected int guarded() {
			return 1;
		}
	}

	/** Declares only private final fields, and uses an assertion. */
	static final class SealedFieldsFixture {

		/** The first private final field. */
		private final int first;

		/** The second private final field. */
		private final String second;

		/**
		 * Sets both fields.
		 *
		 * @param first  the number
		 * @param second the text
		 */
		SealedFieldsFixture(int first, String second) {
			this.first = first;
			this.second = second;
		}

		/**
		 * Reads both fields behind an assertion, which makes the compiler add a hidden
		 * field the scans skip.
		 *
		 * @return the number plus the length of the text
		 */
		int read() {
			assert first >= 0;
			return first + second.length();
		}
	}

	/** Declares a package-private field. */
	static final class OpenFieldFixture {

		/** The field that is not private. */
		int open;
	}

	/** Declares a private field that is not final. */
	static final class MutableFieldFixture {

		/** The field that is not final. */
		private int mutable;

		/**
		 * Changes the field.
		 *
		 * @return the new value
		 */
		int next() {
			return ++mutable;
		}
	}

	/**
	 * A class known only by name is named by the given name before it is loaded,
	 * and that name loads the class. What the name becomes after loading is left
	 * open on purpose.
	 */
	@Test
	void nameIsTheGivenNameBeforeTheClassIsLoaded() {
		var dynamic = new DynamicClass<Nested>(NESTED_BINARY_NAME);
		assertThat(dynamic.getName()).isEqualTo(NESTED_BINARY_NAME);
		assertThat(dynamic.toClass()).isEqualTo(Nested.class);
	}

	/** An existing class exists, a missing one does not and cannot be loaded. */
	@Test
	void existsOnlyForALoadableClass() {
		assertThat(new DynamicClass<>("java.lang.String").exists()).isTrue();
		assertThat(new DynamicClass<>("no.such.Type").exists()).isFalse();
		assertThatThrownBy(() -> new DynamicClass<>("no.such.Type").toClass()).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.class.not_found", "no.such.Type"));
	}

	/** A class name given as text is compared with the name. */
	@Test
	void isClassComparesANameWithTheName() {
		var dynamic = DynamicClass.toDynamic(String.class);
		assertThat(dynamic.isClass("java.lang.String")).isTrue();
		assertThat(dynamic.isClass("java.lang.Object")).isFalse();
	}

	/** A class object is compared by name while the class is not loaded yet. */
	@Test
	void isClassComparesAClassByNameBeforeLoading() {
		assertThat(new DynamicClass<>("java.lang.String").isClass(String.class)).isTrue();
		assertThat(new DynamicClass<>("java.lang.String").isClass(Object.class)).isFalse();
	}

	/** A loaded class equals its own class object and no other. */
	@Test
	void isClassComparesAClassWithTheLoadedClass() {
		var dynamic = DynamicClass.toDynamic(String.class);
		assertThat(dynamic.isClass(String.class)).isTrue();
		assertThat(dynamic.isClass(Object.class)).isFalse();
	}

	/** Another dynamic class is compared by its name. */
	@Test
	void isClassComparesADynamicClassByName() {
		var dynamic = new DynamicClass<>("java.lang.String");
		assertThat(dynamic.isClass(new DynamicClass<>("java.lang.String"))).isTrue();
		assertThat(dynamic.isClass(new DynamicClass<>("java.lang.Object"))).isFalse();
	}

	/**
	 * A dynamic class handed in is returned as it is, names and classes are
	 * wrapped.
	 */
	@Test
	void toDynamicWrapsNamesAndClassesAndKeepsDynamicClasses() {
		var dynamic = new DynamicClass<>("java.lang.String");
		assertThat(DynamicClass.toDynamic((Object) dynamic)).isSameAs(dynamic);
		assertThat(DynamicClass.toDynamic((Object) "java.lang.Integer").getName()).isEqualTo("java.lang.Integer");
		assertThat(DynamicClass.toDynamic((Object) Long.class).toClass()).isEqualTo(Long.class);
		var all = DynamicClass.toDynamic(new Object[] { String.class, "java.lang.Integer", dynamic });
		assertThat(all).hasSize(3);
		assertThat(all[0].toClass()).isEqualTo(String.class);
		assertThat(all[1].getName()).isEqualTo("java.lang.Integer");
		assertThat(all[2]).isSameAs(dynamic);
	}

	/** All dynamic classes are loaded in their order. */
	@Test
	void resolveAllLoadsEveryClassInOrder() {
		var classes = DynamicClass.resolveAll(new DynamicClass<?>[] { DynamicClass.toDynamic(String.class),
				new DynamicClass<>("java.lang.Integer") });
		assertThat(classes).containsExactly(String.class, Integer.class);
	}

	/** The text of a dynamic class is its name. */
	@Test
	void toStringIsTheName() {
		assertThat(new DynamicClass<>("a.B")).hasToString("a.B");
	}

	/** Null is the only value of the void class, and other values are refused. */
	@Test
	void castToVoidAcceptsOnlyNull() {
		var voidClass = DynamicClass.toDynamic(void.class);
		assertThat(voidClass.cast(null)).isNull();
		assertThatThrownBy(() -> voidClass.cast("x")).isInstanceOf(ClassCastException.class);
	}

	/** A primitive class accepts its wrapper and refuses another type. */
	@Test
	void castToAPrimitiveAcceptsOnlyItsWrapper() {
		var intClass = DynamicClass.toDynamic(int.class);
		assertThat(intClass.cast(5)).isEqualTo(5);
		assertThatThrownBy(() -> intClass.cast("x")).isInstanceOf(ClassCastException.class);
	}

	/** A reference class returns the value it casts. */
	@Test
	void castToAReferenceClassReturnsTheValue() {
		assertThat(DynamicClass.toDynamic(String.class).cast("x")).isEqualTo("x");
	}

	/**
	 * The helpers for a constructor, a method and a field find the member, whether
	 * the type is given as a class or as a dynamic class.
	 *
	 * @throws NoSuchMethodException never, the members exist
	 */
	@Test
	void memberHelpersFindTheirMembers() throws NoSuchMethodException {
		var dynamic = DynamicClass.toDynamic(Nested.class);
		var intType = DynamicClass.toDynamic(int.class);
		var nested = new Nested();
		nested.value = 4;
		assertThat(dynamic.constructor().toConstructor()).isEqualTo(Nested.class.getDeclaredConstructor());
		assertThat(dynamic.method(int.class, "value").invokeOn(nested)).isEqualTo(4);
		assertThat(dynamic.method(intType, "value").invokeOn(nested)).isEqualTo(4);
		assertThat(dynamic.field(int.class, "value").getOf(nested)).isEqualTo(4);
		assertThat(dynamic.field(intType, "value").getOf(nested)).isEqualTo(4);
	}

	/** A class passes a modifier check it meets and fails one it does not meet. */
	@Test
	void checkComparesTheModifiersOfTheClass() {
		var dynamic = DynamicClass.toDynamic(Nested.class);
		assertThatCode(() -> dynamic.check(Check.FINAL, Check.STATIC)).doesNotThrowAnyException();
		assertThatThrownBy(() -> dynamic.check(Check.PUBLIC)).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.check.not_public", localized("dynamics.class.name", dynamic)));
	}

	/** A public method that is not allowed is reported. */
	@Test
	void unlistedPublicMethodIsReported() {
		var dynamic = DynamicClass.toDynamic(PublicHelperFixture.class);
		assertThatThrownBy(dynamic::checkForPublicOrProtectedMethods).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.class.method_public", "helper()"));
	}

	/** A public method listed as allowed passes, and every method is counted. */
	@Test
	void listedPublicMethodPasses() {
		var dynamic = DynamicClass.toDynamic(PublicHelperFixture.class);
		assertThat(dynamic.checkForPublicOrProtectedMethods(dynamic.method(int.class, "helper"))).isEqualTo(2);
	}

	/** A public method that overrides one of {@link Object} passes. */
	@Test
	void publicObjectMethodPasses() {
		assertThat(DynamicClass.toDynamic(ToStringFixture.class).checkForPublicOrProtectedMethods()).isEqualTo(1);
	}

	/** A protected method that is not allowed is reported. */
	@Test
	void unlistedProtectedMethodIsReported() {
		var dynamic = DynamicClass.toDynamic(ProtectedFixture.class);
		assertThatThrownBy(dynamic::checkForPublicOrProtectedMethods).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.class.method_protected", "guarded()"));
	}

	/** A protected method listed as allowed passes. */
	@Test
	void listedProtectedMethodPasses() {
		var dynamic = DynamicClass.toDynamic(ProtectedFixture.class);
		assertThat(dynamic.checkForPublicOrProtectedMethods(dynamic.method(int.class, "guarded"))).isEqualTo(1);
	}

	/**
	 * Private final fields pass both field scans, and the hidden field is skipped.
	 */
	@Test
	void privateFinalFieldsPassBothFieldScans() {
		var dynamic = DynamicClass.toDynamic(SealedFieldsFixture.class);
		assertThat(new SealedFieldsFixture(1, "ab").read()).isEqualTo(3);
		assertThat(dynamic.checkForNonPrivateFields()).isEqualTo(2);
		assertThat(dynamic.checkForNonFinalFields()).isEqualTo(2);
	}

	/**
	 * A field that is not private is reported.
	 *
	 * @throws NoSuchFieldException never, the field exists
	 */
	@Test
	void fieldThatIsNotPrivateIsReported() throws NoSuchFieldException {
		var field = OpenFieldFixture.class.getDeclaredField("open");
		assertThatThrownBy(DynamicClass.toDynamic(OpenFieldFixture.class)::checkForNonPrivateFields)
				.isInstanceOf(AssertionFailedError.class).hasMessage(localized("dynamics.class.field_private", field));
	}

	/**
	 * A field that is not final is reported, while it passes the private scan.
	 *
	 * @throws NoSuchFieldException never, the field exists
	 */
	@Test
	void fieldThatIsNotFinalIsReported() throws NoSuchFieldException {
		var field = MutableFieldFixture.class.getDeclaredField("mutable");
		var dynamic = DynamicClass.toDynamic(MutableFieldFixture.class);
		assertThat(new MutableFieldFixture().next()).isEqualTo(1);
		assertThat(dynamic.checkForNonPrivateFields()).isEqualTo(1);
		assertThatThrownBy(dynamic::checkForNonFinalFields).isInstanceOf(AssertionFailedError.class)
				.hasMessage(localized("dynamics.class.field_final", field));
	}
}
