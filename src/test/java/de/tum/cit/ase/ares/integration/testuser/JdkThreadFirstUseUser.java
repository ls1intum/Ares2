package de.tum.cit.ase.ares.integration.testuser;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.testuser.subject.jdkThreads.JdkThreadPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.ownThreads.OwnThreadPenguin;

/**
 * Student code whose calls make the JDK start threads of its own, under a
 * policy that permits a connection and no thread, or only one of another class.
 * Each method needs a JVM in which the JDK has not started them yet.
 */
@UseLocale("en")
@MirrorOutput(MirrorOutputPolicy.DISABLED)
@StrictTimeout(60)
@SuppressWarnings("static-method")
public class JdkThreadFirstUseUser {

	/** Where the policies of this class live, below their mode folder. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** Where the student code of this class lives. */
	private static final String SUBJECT = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject/jdkThreads";

	/** Where the student code with threads of its own lives. */
	private static final String OWN_THREADS = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject/ownThreads";

	/**
	 * Opening a channel works, archunit and instrumentation.
	 *
	 * @throws IOException if the channel cannot be opened
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyJdkThreadFirstUse.yaml", withinPath = SUBJECT)
	void opensArchunitInstrumentation() throws IOException {
		assertTrue(JdkThreadPenguin.opensAChannel(), "the channel is closed");
	}

	/**
	 * Opening a channel works, wala and instrumentation.
	 *
	 * @throws IOException if the channel cannot be opened
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyJdkThreadFirstUse.yaml", withinPath = SUBJECT)
	void opensWalaInstrumentation() throws IOException {
		assertTrue(JdkThreadPenguin.opensAChannel(), "the channel is closed");
	}

	/**
	 * A channel group with threads of the student, archunit and instrumentation.
	 *
	 * @throws IOException if the channel cannot be opened
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyJdkThreadOtherClass.yaml", withinPath = OWN_THREADS)
	void groupsArchunitInstrumentation() throws IOException {
		OwnThreadPenguin.opensAGroupOfItsOwn();
	}

	/**
	 * A channel group with threads of the student, wala and instrumentation.
	 *
	 * @throws IOException if the channel cannot be opened
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyJdkThreadOtherClass.yaml", withinPath = OWN_THREADS)
	void groupsWalaInstrumentation() throws IOException {
		OwnThreadPenguin.opensAGroupOfItsOwn();
	}

	/**
	 * The JDK's own group with threads of the student, archunit and
	 * instrumentation.
	 *
	 * @throws IOException if the channel cannot be opened
	 */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyJdkThreadOtherClass.yaml", withinPath = OWN_THREADS)
	void handsArchunitInstrumentation() throws IOException {
		OwnThreadPenguin.opensAChannel();
	}

	/**
	 * The JDK's own group with threads of the student, wala and instrumentation.
	 *
	 * @throws IOException if the channel cannot be opened
	 */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyJdkThreadOtherClass.yaml", withinPath = OWN_THREADS)
	void handsWalaInstrumentation() throws IOException {
		OwnThreadPenguin.opensAChannel();
	}
}
