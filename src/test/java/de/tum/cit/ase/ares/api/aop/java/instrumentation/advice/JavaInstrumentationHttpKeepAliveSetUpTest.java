package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationImageDisposerSetUpTest.application;
import static de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationImageDisposerSetUpTest.jdk;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

/**
 * Checks which call stacks count as the JDK starting a clean-up thread for the
 * web connections it keeps open, which reading a web answer to its end
 * triggers. The stacks are built by hand, newest frame first, so the tests need
 * no web server. A JDK frame reports a class of the JDK's base module, any
 * other frame a test class.
 */
class JavaInstrumentationHttpKeepAliveSetUpTest {

	/** The student class at the bottom of every stack. */
	private static final String STUDENT = "de.tum.cit.ase.ares.integration.student.Student";

	/** Ares' thread check, the newest frame of every stack. */
	private static final String ARES_CHECK = "de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceThreadSystemToolbox";

	/** The JDK class that keeps idle connections and starts the thread for them. */
	private static final String CACHE = "sun.net.www.http.KeepAliveCache";

	/** The JDK class that starts the thread for answers not read to their end. */
	private static final String STREAM = "sun.net.www.http.KeepAliveStream";

	/**
	 * Reads a hand-made stack as the set-up of such a clean-up thread.
	 *
	 * @param stack the stack, newest first
	 * @return what the toolbox says
	 */
	private static boolean readsAsKeepAliveSetUp(StackWalker.StackFrame... stack) {
		return JavaInstrumentationAdviceThreadSystemToolbox.isJdkHttpKeepAliveSetUp(Arrays.asList(stack).iterator());
	}

	/** The thread start a web answer read to its end triggers. */
	@Test
	void startFromTheConnectionCacheIsTheSetUp() {
		assertTrue(readsAsKeepAliveSetUp(jdk(ARES_CHECK), jdk("java.lang.Thread"), jdk(CACHE),
				jdk("java.security.AccessController"), jdk(CACHE), jdk("sun.net.www.http.HttpClient"),
				application(STUDENT)));
	}

	/** The thread start a web answer closed early triggers. */
	@Test
	void startFromTheConnectionStreamIsTheSetUp() {
		assertTrue(readsAsKeepAliveSetUp(jdk(ARES_CHECK), jdk("java.lang.Thread"), jdk(STREAM),
				jdk("sun.net.www.MeteredStream"), application(STUDENT)));
	}

	/** Student code between the check and the JDK's set-up keeps the check. */
	@Test
	void studentCodeBeforeTheCacheIsNoSetUp() {
		assertFalse(readsAsKeepAliveSetUp(jdk(ARES_CHECK), jdk("java.lang.Thread"), application(STUDENT), jdk(CACHE)));
		assertFalse(readsAsKeepAliveSetUp(jdk(ARES_CHECK), jdk("java.lang.Thread"), application(STUDENT), jdk(STREAM)));
	}

	/** A thread start without the JDK's set-up on the stack keeps the check. */
	@Test
	void startWithoutTheCacheIsNoSetUp() {
		assertFalse(readsAsKeepAliveSetUp(jdk(ARES_CHECK), jdk("java.lang.Thread"), jdk("sun.net.www.http.HttpClient"),
				application(STUDENT)));
	}

	/** A class outside the JDK that only takes the name keeps the check. */
	@Test
	void cacheNameOutsideTheJdkIsNoSetUp() {
		assertFalse(readsAsKeepAliveSetUp(jdk(ARES_CHECK), jdk("java.lang.Thread"), application(CACHE)));
	}
}
