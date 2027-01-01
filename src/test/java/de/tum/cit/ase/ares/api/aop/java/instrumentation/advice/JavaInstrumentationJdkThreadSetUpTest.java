package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationImageDisposerSetUpTest.application;
import static de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationImageDisposerSetUpTest.frameIn;
import static de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationImageDisposerSetUpTest.jdk;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Checks which call stacks count as the JDK starting its threads for random
 * numbers and for asynchronous channels. The stacks are built by hand, newest
 * frame first, so the names used on every operating system are checked on each.
 */
class JavaInstrumentationJdkThreadSetUpTest {

	/** The student class at the bottom of every stack. */
	private static final String STUDENT = "de.tum.cit.ase.ares.integration.student.Student";

	/** Ares' thread check, the newest frame of every stack. */
	private static final String ARES_CHECK = "de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceThreadSystemToolbox";

	/** The JDK class that gathers random numbers with a thread. */
	private static final String SEEDS = "sun.security.provider.SeedGenerator$ThreadedSeedGenerator";

	/** The start of a thread. */
	private static final StackWalker.StackFrame START = frameIn("java.lang.Thread", "start", Object.class);

	/**
	 * Reads a hand-made stack as the set-up for random numbers.
	 *
	 * @param stack the stack, newest first
	 * @return what the toolbox says
	 */
	private static boolean readsAsSeeds(StackWalker.StackFrame... stack) {
		return JavaInstrumentationAdviceThreadSystemToolbox.isJdkSeedGeneratorSetUp(Arrays.asList(stack).iterator());
	}

	/**
	 * Reads a hand-made stack as the set-up for channels.
	 *
	 * @param stack the stack, newest first
	 * @return what the toolbox says
	 */
	private static boolean readsAsChannels(StackWalker.StackFrame... stack) {
		return JavaInstrumentationAdviceThreadSystemToolbox.isJdkChannelGroupSetUp(Arrays.asList(stack).iterator());
	}

	/** Only the JDK's own class, reached without student code, counts. */
	@Test
	void onlyTheJdkGathersRandomNumbers() {
		assertTrue(readsAsSeeds(jdk(ARES_CHECK), START, jdk(SEEDS), jdk("java.security.SecureRandom"),
				application(STUDENT)));
		assertFalse(readsAsSeeds(jdk(ARES_CHECK), START, application(STUDENT), jdk(SEEDS)));
		assertFalse(readsAsSeeds(jdk(ARES_CHECK), START, application(SEEDS)));
		assertFalse(readsAsSeeds(jdk(ARES_CHECK), START, jdk("java.security.SecureRandom"), application(STUDENT)));
	}

	/**
	 * The provider of each system counts in its own method, but not under student
	 * code, and not a class outside the JDK that takes its name.
	 *
	 * @param provider the provider's simple name
	 * @param method   the method that sets up the group
	 */
	@ParameterizedTest
	@CsvSource({ "LinuxAsynchronousChannelProvider, defaultEventPort",
			"BsdAsynchronousChannelProvider, defaultEventPort", "WindowsAsynchronousChannelProvider, defaultIocp" })
	void theProviderOfEachSystemSetsUpTheGroup(String provider, String method) {
		String name = "sun.nio.ch." + provider;

		assertTrue(readsAsChannels(jdk(ARES_CHECK), START, frameIn(name, method, Object.class), application(STUDENT)));
		assertFalse(readsAsChannels(jdk(ARES_CHECK), START, frameIn("x.Other", "run", getClass()),
				frameIn(name, method, Object.class)));
		assertFalse(readsAsChannels(jdk(ARES_CHECK), START, frameIn(name, method, getClass())));
	}

	/** A group the student builds, and the Windows file channel, do not count. */
	@Test
	void otherGroupsAreNoSetUp() {
		assertFalse(readsAsChannels(jdk(ARES_CHECK), START,
				frameIn("sun.nio.ch.LinuxAsynchronousChannelProvider", "openAsynchronousChannelGroup", Object.class),
				frameIn(STUDENT, "run", getClass())));
		assertFalse(readsAsChannels(jdk(ARES_CHECK), START,
				frameIn("sun.nio.ch.WindowsAsynchronousFileChannelImpl$DefaultIocpHolder", "defaultIocp", Object.class),
				frameIn(STUDENT, "run", getClass())));
	}
}
