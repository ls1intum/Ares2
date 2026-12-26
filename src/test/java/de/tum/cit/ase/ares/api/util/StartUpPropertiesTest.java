package de.tum.cit.ase.ares.api.util;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.testutilities.FreshCopyLoader;
import de.tum.cit.ase.ares.testutilities.PrivateConstructors;

/**
 * Checks the copy of the start-up values of the JVM, which Ares keeps so that a
 * value changed later by student code cannot change what Ares reads.
 */
class StartUpPropertiesTest {

	/** The class only offers static methods and refuses to be created. */
	@Test
	void refusesToBeCreated() {
		Throwable refused = PrivateConstructors.failureOf(StartUpProperties.class);

		assertInstanceOf(SecurityException.class, refused);
		assertEquals(localized("security.general.utility.initialization", "StartUpProperties"), refused.getMessage());
	}

	/** A copy that could be read answers with its values, and only with those. */
	@Test
	void aReadCopyAnswersWithItsValues() {
		StartUpProperties.Snapshot snapshot = new StartUpProperties.Snapshot(Map.of("key", "value"), null);

		assertEquals(Optional.of("value"), snapshot.get("key"));
		assertEquals(Optional.empty(), snapshot.get("absent"));
		assertNull(snapshot.unreadable());
	}

	/** A copy that could not be read answers with nothing and says why. */
	@Test
	void anUnreadCopyAnswersWithNothing() {
		StartUpProperties.Snapshot snapshot = new StartUpProperties.Snapshot(null, "the reason");

		assertEquals(Optional.empty(), snapshot.get("java.home"));
		assertEquals("the reason", snapshot.unreadable());
	}

	/**
	 * The copy of this JVM holds the Java home folder it started with, where the
	 * JVM lets Ares read its start-up values at all.
	 */
	@Test
	void theCopyOfThisJvmHoldsItsJavaHome() {
		StartUpProperties.Snapshot snapshot = StartUpProperties.snapshot();
		assumeTrue(snapshot.unreadable() == null,
				() -> "the start-up values are not readable: " + snapshot.unreadable());

		assertEquals(System.getProperty("java.home"), snapshot.values().get("java.home"));
		assertEquals(Optional.of(System.getProperty("java.home")), snapshot.get("java.home"));
	}

	/**
	 * A copy taken after a property was changed still holds the value the property
	 * had when the JVM started. The property is put back afterwards.
	 *
	 * @throws ReflectiveOperationException if the fresh copy cannot be used
	 */
	@Test
	void keepsTheStartUpValueOfAPropertyChangedLater() throws ReflectiveOperationException {
		String key = "java.vm.specification.vendor";
		String atStartUp = System.getProperty(key);
		assumeTrue(atStartUp != null && StartUpProperties.snapshot().unreadable() == null,
				"the start-up values are not readable here");
		try {
			System.setProperty(key, "changed by a test");
			Class<?> fresh = Class.forName(StartUpProperties.class.getName(), true,
					new FreshCopyLoader(StartUpProperties.class.getName()));
			Object snapshot = fresh.getMethod("snapshot").invoke(null);

			assertEquals(Optional.of(atStartUp),
					snapshot.getClass().getMethod("get", String.class).invoke(snapshot, key));
		} finally {
			System.setProperty(key, atStartUp);
		}
	}
}
