package de.tum.cit.ase.ares.integration.testuser;

import static org.junit.jupiter.api.Assertions.assertTrue;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.testuser.subject.fonts.FontPenguin;

/**
 * Student code that uses fonts under a policy that permits reading the system's
 * fonts and nothing else in the file system. Each method needs a JVM in which
 * no font was used before.
 */
@UseLocale("en")
@MirrorOutput(MirrorOutputPolicy.DISABLED)
@StrictTimeout(60)
@SuppressWarnings("static-method")
public class FontFirstUseUser {

	/** Where the policies of this class live, below their mode folder. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** Where the student code of this class lives. */
	private static final String SUBJECT = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject/fonts";

	/**
	 * Drawing text works, archunit and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyFontFirstUse.yaml", withinPath = SUBJECT)
	void drawsArchunitInstrumentation() {
		assertTrue(FontPenguin.drawText(), "nothing was drawn");
	}

	/**
	 * Drawing text works, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyFontFirstUse.yaml", withinPath = SUBJECT)
	void drawsWalaInstrumentation() {
		assertTrue(FontPenguin.drawText(), "nothing was drawn");
	}

	/**
	 * Asking about the folder of the font list, archunit and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyFontFirstUse.yaml", withinPath = SUBJECT)
	void asksArchunitInstrumentation() {
		FontPenguin.asksForTheFontFolder(System.getProperty("user.home"));
	}

	/**
	 * Asking about the folder of the font list, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyFontFirstUse.yaml", withinPath = SUBJECT)
	void asksWalaInstrumentation() {
		FontPenguin.asksForTheFontFolder(System.getProperty("user.home"));
	}
}
