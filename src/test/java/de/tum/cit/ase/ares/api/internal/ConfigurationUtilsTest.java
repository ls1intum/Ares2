package de.tum.cit.ase.ares.api.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.PrivilegedExceptionsOnly;
import de.tum.cit.ase.ares.api.context.TestContext;

/**
 * Checks how the settings for copying console output and for privileged-only
 * reporting are read from the annotations of a test.
 */
class ConfigurationUtilsTest {

	/** Holds the methods the test contexts point at. */
	static class Fixtures {
		/** Copies output, up to 42 characters. */
		@MirrorOutput(maxCharCount = 42)
		void mirrored() {
		}

		/** Names output copying but switches it off. */
		@MirrorOutput(MirrorOutputPolicy.DISABLED)
		void notMirrored() {
		}

		/** Shows only privileged failures. */
		@PrivilegedExceptionsOnly("instructor text")
		void privileged() {
		}

		/** Has no settings. */
		void plain() {
		}
	}

	/** Copying is on with its limit when the annotation switches it on. */
	@Test
	void enabledMirrorOutputIsReadWithItsLimit() throws Exception {
		TestContext context = TestContextFixtures.of(Fixtures.class, "mirrored");

		assertTrue(ConfigurationUtils.shouldMirrorOutput(context));
		assertEquals(42, ConfigurationUtils.getMaxStandardOutput(context));
	}

	/** Copying is off when the annotation switches it off. */
	@Test
	void disabledMirrorOutputIsOff() throws Exception {
		TestContext context = TestContextFixtures.of(Fixtures.class, "notMirrored");

		assertFalse(ConfigurationUtils.shouldMirrorOutput(context));
		assertEquals(MirrorOutput.DEFAULT_MAX_STD_OUT, ConfigurationUtils.getMaxStandardOutput(context));
	}

	/**
	 * Without annotations copying is off, the default limit applies and there is no
	 * instructor text.
	 */
	@Test
	void withoutAnnotationsTheDefaultsApply() throws Exception {
		TestContext context = TestContextFixtures.of(Fixtures.class, "plain");

		assertFalse(ConfigurationUtils.shouldMirrorOutput(context));
		assertEquals(MirrorOutput.DEFAULT_MAX_STD_OUT, ConfigurationUtils.getMaxStandardOutput(context));
		assertEquals(Optional.empty(), ConfigurationUtils.getNonprivilegedFailureMessage(context));
	}

	/** The instructor text of privileged-only reporting is read. */
	@Test
	void privilegedOnlyTextIsRead() throws Exception {
		TestContext context = TestContextFixtures.of(Fixtures.class, "privileged");

		assertEquals(Optional.of("instructor text"), ConfigurationUtils.getNonprivilegedFailureMessage(context));
	}
}
