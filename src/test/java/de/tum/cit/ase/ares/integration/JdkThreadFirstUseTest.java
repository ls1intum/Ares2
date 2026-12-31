package de.tum.cit.ase.ares.integration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.integration.testuser.JdkThreadFirstUseUser;
import de.tum.cit.ase.ares.integration.testuser.subject.ownThreads.OwnThreadPenguin;

/**
 * The JDK starts some threads of its own the first time a class is used. They
 * need no thread permission, while threads of the student still do. An earlier
 * test in the same JVM would hide the start, so every run gets a JVM of its
 * own.
 */
class JdkThreadFirstUseTest {

	/** What a run prints when its test passed. */
	private static final String PASSED = "PRESET_EVIDENCE succeeded=1 failed=0";

	/** What a run prints when its test failed. */
	private static final String FAILED = "PRESET_EVIDENCE succeeded=0 failed=1";

	/**
	 * A permitted channel opens although no rule permits a thread.
	 *
	 * @param method    the evidence method
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "opensArchunitInstrumentation", "opensWalaInstrumentation" })
	void aPermittedChannelOpens(String method, @TempDir Path directory) throws Exception {
		String output = PresetFirstUseTest.runAlone(JdkThreadFirstUseUser.class, method, directory);
		assertTrue(output.contains(PASSED), output);
	}

	/**
	 * A channel group whose threads the student makes stays refused.
	 *
	 * @param method    the evidence method
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "groupsArchunitInstrumentation", "groupsWalaInstrumentation" })
	void aGroupOfTheStudentIsRefused(String method, @TempDir Path directory) throws Exception {
		String output = PresetFirstUseTest.runAlone(JdkThreadFirstUseUser.class, method, directory);
		assertTrue(output.contains(FAILED) && output.contains("tried to illegally create the thread"), output);
	}

	/**
	 * A thread that student code hands the JDK for its own group is refused, since
	 * it runs a task of the student.
	 *
	 * @param method    the evidence method
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "handsArchunitInstrumentation", "handsWalaInstrumentation" })
	void aThreadHandedToTheJdkIsRefused(String method, @TempDir Path directory) throws Exception {
		String output = PresetFirstUseTest.runAlone(JdkThreadFirstUseUser.class, method, directory,
				"-Djava.nio.channels.DefaultThreadPool.threadFactory="
						+ OwnThreadPenguin.OwnTaskFactory.class.getName(),
				"-Djava.nio.channels.DefaultThreadPool.initialSize=1");
		assertTrue(output.contains(FAILED) && output.contains("tried to illegally create the thread"), output);
		assertFalse(output.contains("OWN TASK RAN"), output);
	}
}
