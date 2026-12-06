package de.tum.cit.ase.ares.api.internal.sanitization;

import static de.tum.cit.ase.ares.api.internal.sanitization.ThrowableUtils.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.lang.reflect.*;
import java.util.*;
import java.util.Map.Entry;
import java.util.concurrent.TimeUnit;
import java.util.stream.*;

import org.junit.jupiter.api.Test;
import org.junit.platform.commons.support.ReflectionSupport;

class ThrowableUtilsTest {

	private static final Map<Class<?>, List<Object>> TEST_VALUES = Map.ofEntries( //
			typeEntry(char.class, 'a', 'b', 'c'), //
			typeEntry(int.class, 42, 43, 44), //
			typeEntry(boolean.class, true, false), //
			typeEntry(long.class, 123L, 124L, 125L), //
			typeEntry(float.class, 1234.5f, 1235.0f, 1236.0f), //
			typeEntry(double.class, 1234.5, 1235.0, 1236.0), //
			typeEntry(Object.class, new Object(), new Object(), new Object()), //
			typeEntry(Class.class, Class.class, Object.class, String.class), //
			typeEntry(String.class, "penguin1", "penguin2", "penguin3", "penguin4"), //
			typeEntry(CharSequence.class, "penguinA", "penguinB"), //
			typeEntry(Throwable.class, new Exception(), new Exception(), new Exception()), //
			typeEntry(IOException.class, new IOException()), //
			typeEntry(TimeUnit.class, TimeUnit.DAYS), //
			typeEntry(Object[].class, new Object[] { "a" }, new Object[] { "b" }), //
			typeEntry(Method.class, ReflectionSupport.findMethod(String.class, "length").orElseThrow()) //
	);

	private static final Set<String> FALSE_POSITIVES = Set.of( //
			"junit.framework.AssertionFailedError", // deviation for null message is not an issue
			"java.util.IllformedLocaleException", // we don't need the index attribute itself
			"java.awt.HeadlessException", // CI systems don't like this, but the constructor works
			"org.assertj.core.util.introspection.IntrospectionError" // constructor signature not duplicatable
	);

	private static final Set<Class<?>> SAFE_PROPERTY_TYPES = Set.of(Throwable.class, Throwable[].class);

	@Test
	void testConstructorInstantiation() {
		var duplicationFailures = ThrowableSets.SAFE_TYPES.stream().filter(type -> {
			String typeName = type.getName();
			if (FALSE_POSITIVES.contains(typeName)) {
				return false;
			}
			if (SafeTypeThrowableSanitizer.NON_DUPLICATABLE_SAFE_TYPES.contains(typeName)) {
				return false;
			}
			if (SafeTypeThrowableSanitizer.SPECIFIC_CREATORS.containsKey(typeName)) {
				return false;
			}

			var preferredConstructor = findPreferredConstructor(type);
			return !validate(type, preferredConstructor);
		}).sorted(Comparator.comparing(Object::toString)).collect(Collectors.toList());
		// Use string-based assertion to avoid assertj IntrospectionError when
		// displaying failing types
		assertThat(duplicationFailures.stream().map(Class::getName).collect(Collectors.toList()))
				.as("the default Throwable duplication works for all SAFE_TYPE classes that are not specially handeled")
				.isEmpty();
	}

	@Test
	void testSpecificCreatorInstantiation() {
		var duplicationFailures = ThrowableSets.SAFE_TYPES.stream().filter(type -> {
			String typeName = type.getName();
			if (FALSE_POSITIVES.contains(typeName)) {
				return false;
			}
			var specificCreator = SafeTypeThrowableSanitizer.SPECIFIC_CREATORS.get(typeName);
			if (specificCreator == null) {
				return false;
			}

			return !validate(type, specificCreator);
		}).sorted(Comparator.comparing(Object::toString)).collect(Collectors.toList());
		assertThat(duplicationFailures)
				.as("the Throwable duplication works for all SAFE_TYPE classes that have a designated creator")
				.isEmpty();
	}

	/**
	 * This tests that {@link ThrowableUtils#PROPERTY_SANITIZER} can sanitize
	 * everything. Adjust the linked sanitizer if this fails, as well as the safe
	 * property type set {@link #SAFE_PROPERTY_TYPES}.
	 */
	@Test
	void checkProperties() {
		Set<Class<?>> potentiallyUnsafeProperties = ThrowableSets.SAFE_TYPES.stream()
				.map(ThrowableUtils::getPropertiesWithMethods).flatMap(Set::stream).map(Map.Entry::getValue)
				.map(Method::getReturnType).distinct().filter(type -> {
					Class<?> containedType;
					if (type.isArray()) {
						containedType = Stream.<Class<?>>iterate(type, Class::getComponentType)
								.takeWhile(Objects::nonNull).reduce(null, (a, b) -> b);
					} else {
						containedType = type;
					}
					if (containedType.isPrimitive()) {
						return false;
					}
					if (Modifier.isFinal(containedType.getModifiers())) {
						return false;
					}
					return SAFE_PROPERTY_TYPES.stream().noneMatch(safeType -> safeType.isAssignableFrom(containedType));
				}).collect(Collectors.toSet());
		assertThat(potentiallyUnsafeProperties).as("property types are all safe or sanitizable").isEmpty();
	}

	static boolean validate(Class<? extends Throwable> type, Constructor<? extends Throwable> constructor) {
		if (constructor == null) {
			return false;
		}
		return validate(type, getThrowableCreatorFor(type, constructor));
	}

	static boolean validate(Class<? extends Throwable> type, ThrowableCreator creator) {
		if (creator == null) {
			return false;
		}
		@SuppressWarnings("unchecked")
		var allConstructors = (Constructor<? extends Throwable>[]) type.getConstructors();
		var propertiesWithMethods = getRelevantPropertiesWithMethods(type, IGNORE_PROPERTIES);
		for (var constructorToCheck : allConstructors) {
			try {
				var arguments = provideArguments(constructorToCheck, TEST_VALUES);
				var originalInstance = constructorToCheck.newInstance(arguments);
				var originalProperties = retrievePropertyValues(originalInstance, propertiesWithMethods);

				var copyInstance = creator.create(ThrowableInfo.of(type, originalProperties));
				copyThrowableAttributesIfNecessary(originalInstance, copyInstance);
				var propertiesOfCopy = retrievePropertyValues(copyInstance, propertiesWithMethods);

				var propertiesEqual = deepEquals(propertiesOfCopy, originalProperties);
				var toStringEqual = copyInstance.toString().equals(originalInstance.toString());
				var everythingOk = propertiesEqual && toStringEqual;
				if (!everythingOk) {
					return false;
				}
			} catch (@SuppressWarnings("unused") Exception e) {
				return false;
			}
		}
		return true;
	}

	private static void copyThrowableAttributesIfNecessary(Throwable from, Throwable to) {
		if (to.getCause() != from.getCause()) {
			to.initCause(from.getCause());
		}
		to.setStackTrace(from.getStackTrace());
	}

	@SafeVarargs
	static <T> Entry<Class<T>, List<Object>> typeEntry(Class<T> clazz, T... instances) {
		return Map.entry(clazz, List.of(instances));
	}

	static boolean deepEquals(Map<String, Object> m1, Map<String, Object> m2) {
		if (!m1.keySet().equals(m2.keySet())) {
			return false;
		}
		for (var entry : m1.entrySet()) {
			var key = entry.getKey();
			var v1 = entry.getValue();
			var v2 = m2.get(key);
			if (v1 == v2) {
				continue;
			}
			if (v1 == null || v2 == null) {
				return false;
			}
			if (v1.getClass().isArray() && v2.getClass().isArray() && Arrays.equals((Object[]) v1, (Object[]) v2)) {
				continue;
			}
			if (!v1.equals(v2)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * An exception whose extra detail, the zone, sorts after its message by name.
	 */
	public static class ZoneFailure extends Exception {

		/** Serial version of this test failure. */
		private static final long serialVersionUID = 1L;

		/** The extra detail. */
		private final String zone;

		/**
		 * Creates the failure.
		 *
		 * @param zone    the extra detail
		 * @param message the message
		 */
		ZoneFailure(String zone, String message) {
			super(message);
			this.zone = zone;
		}

		/**
		 * Gives the extra detail.
		 *
		 * @return the zone
		 */
		public String getZone() {
			return zone;
		}
	}

	/** An exception whose only constructor always throws. */
	public static class ThrowingFailure extends RuntimeException {

		/** Serial version of this test failure. */
		private static final long serialVersionUID = 1L;

		/**
		 * Refuses to be created.
		 *
		 * @param message the message
		 */
		ThrowingFailure(String message) {
			super(message);
			throw new IllegalArgumentException("refused");
		}
	}

	/** An exception that cannot be created because it is abstract. */
	public abstract static class AbstractFailure extends RuntimeException {

		/** Serial version of this test failure. */
		private static final long serialVersionUID = 1L;

		/**
		 * Creates the failure in a subclass.
		 *
		 * @param message the message
		 */
		AbstractFailure(String message) {
			super(message);
		}
	}

	/** An exception without a public constructor. */
	static final class HiddenConstructorFailure extends RuntimeException {

		/** Serial version of this test failure. */
		private static final long serialVersionUID = 1L;

		/** Creates the failure, from this class only. */
		private HiddenConstructorFailure() {
			super();
		}
	}

	/**
	 * An exception that narrows the type of its cause, which adds a bridge method.
	 */
	public static class CovariantFailure extends RuntimeException {

		/** Serial version of this test failure. */
		private static final long serialVersionUID = 1L;

		/**
		 * Gives no cause, with a narrower type.
		 *
		 * @return always {@code null}
		 */
		@Override
		public synchronized IllegalStateException getCause() {
			return null;
		}
	}

	/** A class with methods of every shape the property reader has to judge. */
	public static class PropertyShapes {

		/**
		 * A getter named only "get".
		 *
		 * @return a fixed text
		 */
		public String get() {
			return "get";
		}

		/**
		 * A getter without an upper-case letter after "get".
		 *
		 * @return a fixed text
		 */
		public String getfoo() {
			return "foo";
		}

		/** A method without a result. */
		public void getNothing() {
			getfoo();
		}

		/**
		 * A method with a parameter.
		 *
		 * @param value any text
		 * @return the text
		 */
		public String getWith(String value) {
			return value;
		}

		/**
		 * A getter for the property x that has no value.
		 *
		 * @return always {@code null}
		 */
		public String getX() {
			return null;
		}

		/**
		 * A second reader for the property x that has a value.
		 *
		 * @return a fixed text
		 */
		public String x() {
			return "value";
		}
	}

	/**
	 * The property cleaner leaves nothing and plain values alone and cleans single
	 * failures and arrays of failures.
	 */
	@Test
	void propertySanitizerCleansFailuresOnly() {
		IllegalStateException failure = new IllegalStateException("single");

		Object single = PROPERTY_SANITIZER.apply("cause", failure);
		Object many = PROPERTY_SANITIZER.apply("suppressed", new Throwable[] { failure });

		assertNull(PROPERTY_SANITIZER.apply("nothing", null));
		assertEquals("text", PROPERTY_SANITIZER.apply("plain", "text"));
		assertNotSame(failure, single);
		assertEquals("single", ((Throwable) single).getMessage());
		assertSame(Throwable[].class, many.getClass());
		assertNotSame(failure, ((Throwable[]) many)[0]);
		assertEquals("single", ((Throwable[]) many)[0].getMessage());
	}

	/**
	 * Values of the same type go to the constructor in order of relevance: own
	 * details before the standard ones, so zone and message do not swap.
	 */
	@Test
	void ownDetailsComeBeforeStandardDetails() throws NoSuchMethodException {
		ZoneFailure original = new ZoneFailure("Europe/Berlin", "message text");
		var properties = getRelevantPropertiesWithMethods(ZoneFailure.class, IGNORE_PROPERTIES);
		var info = ThrowableInfo.of(ZoneFailure.class, retrievePropertyValues(original, properties));

		ZoneFailure copy = (ZoneFailure) getThrowableCreatorFor(ZoneFailure.class,
				ZoneFailure.class.getDeclaredConstructor(String.class, String.class)).create(info);

		assertEquals("Europe/Berlin", copy.getZone());
		assertEquals("message text", copy.getMessage());
	}

	/** A constructor that throws gives a cleaning error with what it threw. */
	@Test
	void throwingConstructorGivesSanitizationException() throws NoSuchMethodException {
		ThrowableCreator creator = getThrowableCreatorFor(ThrowingFailure.class,
				ThrowingFailure.class.getDeclaredConstructor(String.class));

		SanitizationException failure = assertThrows(SanitizationException.class,
				() -> creator.create(minimalInfo(ThrowingFailure.class)));

		assertSame(ThrowingFailure.class, failure.getOriginClass());
		assertEquals("refused", failure.getUnsafeCause().getMessage());
	}

	/** A class that cannot be created gives a cleaning error. */
	@Test
	void abstractClassGivesSanitizationException() throws NoSuchMethodException {
		ThrowableCreator creator = getThrowableCreatorFor(AbstractFailure.class,
				AbstractFailure.class.getDeclaredConstructor(String.class));

		SanitizationException failure = assertThrows(SanitizationException.class,
				() -> creator.create(minimalInfo(AbstractFailure.class)));

		assertSame(AbstractFailure.class, failure.getOriginClass());
		assertSame(InstantiationException.class, failure.getUnsafeCause().getClass());
	}

	/** A class without a public constructor has no preferred constructor. */
	@Test
	void noPublicConstructorMeansNoPreferredConstructor() {
		assertNull(findPreferredConstructor(HiddenConstructorFailure.class));
	}

	/**
	 * Only methods without parameters, with a result and not made by the compiler
	 * count as properties; "get" alone and "getfoo" keep their full name.
	 */
	@Test
	void extractPropertyJudgesEveryMethodShape() throws NoSuchMethodException {
		Method bridge = Stream.of(CovariantFailure.class.getMethods())
				.filter(method -> "getCause".equals(method.getName()) && method.isBridge()).findFirst().orElseThrow();

		assertNull(extractProperty(bridge));
		assertEquals("cause", extractProperty(CovariantFailure.class.getMethod("getCause")));
		assertEquals("get", extractProperty(PropertyShapes.class.getMethod("get")));
		assertEquals("getfoo", extractProperty(PropertyShapes.class.getMethod("getfoo")));
		assertNull(extractProperty(PropertyShapes.class.getMethod("getNothing")));
		assertNull(extractProperty(PropertyShapes.class.getMethod("getWith", String.class)));
		assertEquals("x", extractProperty(PropertyShapes.class.getMethod("getX")));
	}

	/**
	 * Every public reader of a class becomes a property, and of two readers for the
	 * same property the one with a value wins.
	 */
	@Test
	void propertiesOfAClassAndTheirValues() {
		var properties = getPropertiesWithMethods(PropertyShapes.class);
		var ownProperties = properties.stream()
				.filter(property -> PropertyShapes.class.equals(property.getValue().getDeclaringClass()))
				.map(Map.Entry::getKey).collect(Collectors.toList());

		Map<String, Object> values = retrievePropertyValues(new PropertyShapes(), properties);

		assertEquals(Set.of("get", "getfoo", "x"), Set.copyOf(ownProperties));
		assertEquals(4, ownProperties.size());
		assertEquals("value", values.get("x"));
	}

	/**
	 * Builds the details of a failure with only a message.
	 *
	 * @param type the type of the failure
	 * @return the details
	 */
	private static ThrowableInfo minimalInfo(Class<? extends Throwable> type) {
		return ThrowableInfo.of(type, "message", null, new StackTraceElement[0], new Throwable[0], Map.of());
	}
}
