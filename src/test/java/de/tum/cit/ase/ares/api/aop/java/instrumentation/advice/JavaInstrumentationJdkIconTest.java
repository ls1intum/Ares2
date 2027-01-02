package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationImageDisposerSetUpTest.frameIn;
import static org.assertj.core.api.Assertions.assertThat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Arrays;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;

/**
 * Checks which call stacks count as the JDK making an icon it ships itself,
 * which Ares then loads without a thread. The stacks are built by hand, newest
 * frame first, so the tests run on every system.
 */
class JavaInstrumentationJdkIconTest {

	/** Ares' own frame, the newest of every stack. */
	private static final StackWalker.StackFrame ARES = frameIn(
			"de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceThreadSystemToolbox",
			"loadsJdkIconOnThisThread", JavaInstrumentationJdkIconTest.class);

	/** The JDK's method that takes an image to load. */
	private static final StackWalker.StackFrame FETCHER = jdk("sun.awt.image.ImageFetcher", "add");

	/** The part of every icon that loads its image. */
	private static final StackWalker.StackFrame IMAGE_ICON = jdk("javax.swing.ImageIcon", "<init>");

	/** The icon the JDK makes from bytes it has read already. */
	private static final StackWalker.StackFrame OWN_ICON = jdk("sun.swing.ImageIconUIResource", "<init>");

	/** The JDK code that reads those bytes and makes the icon. */
	private static final StackWalker.StackFrame ICON_MAKER = jdk("sun.swing.SwingUtilities2", "lambda$makeIcon$1");

	/** The lookup of an icon by its name. */
	private static final StackWalker.StackFrame LOOKUP = jdk("javax.swing.UIManager", "getIcon");

	/** The student code. */
	private static final StackWalker.StackFrame STUDENT = other("de.tum.cit.ase.ares.integration.student.Student");

	/**
	 * Builds a frame of a JDK class.
	 *
	 * @param className  the class
	 * @param methodName the method
	 * @return the frame
	 */
	private static StackWalker.StackFrame jdk(String className, String methodName) {
		return frameIn(className, methodName, Object.class);
	}

	/**
	 * Builds a frame of a class outside the JDK.
	 *
	 * @param className the class
	 * @return the frame
	 */
	private static StackWalker.StackFrame other(String className) {
		return frameIn(className, "make", JavaInstrumentationJdkIconTest.class);
	}

	/**
	 * Reads a hand-made stack as the JDK making its own icon.
	 *
	 * @param stack the stack, newest first
	 * @return what the toolbox says
	 */
	private static boolean readsAsJdkIcon(StackWalker.StackFrame... stack) {
		return JavaInstrumentationAdviceThreadSystemToolbox.isJdkMakingItsOwnIcon(Arrays.asList(stack).iterator());
	}

	/** The icon the first file icon request makes on Linux. */
	@Test
	void iconOfTheJdkIsRecognised() {
		assertThat(readsAsJdkIcon(ARES, FETCHER, IMAGE_ICON, OWN_ICON, ICON_MAKER, LOOKUP, STUDENT)).isTrue();
	}

	/** An image the student loads is left to the JDK and its checks. */
	@Test
	void imageOfTheStudentIsNone() {
		assertThat(readsAsJdkIcon(ARES, FETCHER, IMAGE_ICON, STUDENT)).isFalse();
	}

	/** An icon the JDK's icon maker did not make itself is left to the JDK. */
	@Test
	void iconWithoutTheIconMakerIsNone() {
		assertThat(readsAsJdkIcon(ARES, FETCHER, IMAGE_ICON, OWN_ICON, LOOKUP, ICON_MAKER, STUDENT)).isFalse();
		assertThat(readsAsJdkIcon(ARES, FETCHER, IMAGE_ICON, OWN_ICON)).isFalse();
	}

	/** Student code between the image and the icon maker is not passed over. */
	@Test
	void studentCodeInBetweenIsNone() {
		assertThat(readsAsJdkIcon(ARES, FETCHER, STUDENT, IMAGE_ICON, OWN_ICON, ICON_MAKER, LOOKUP)).isFalse();
		assertThat(readsAsJdkIcon(ARES, FETCHER, IMAGE_ICON, OWN_ICON, STUDENT, ICON_MAKER, LOOKUP)).isFalse();
	}

	/** Classes outside the JDK that only take its names are none. */
	@Test
	void namesOutsideTheJdkAreNone() {
		assertThat(readsAsJdkIcon(ARES, FETCHER, IMAGE_ICON, other("sun.swing.ImageIconUIResource"), ICON_MAKER))
				.isFalse();
		assertThat(readsAsJdkIcon(ARES, FETCHER, IMAGE_ICON, OWN_ICON, other("sun.swing.SwingUtilities2"))).isFalse();
	}

	/** A GIF that waits or repeats is left to the JDK, a still one is not. */
	@Test
	void onlyAStillImageIsLoaded() {
		assertThat(readsAsAnimation("474946383961 21F904 01 0000 00 00 2C 3B")).isFalse();
		assertThat(readsAsAnimation("474946383961 21F904 01 0A00 00 00 2C 3B")).isTrue();
		assertThat(readsAsAnimation("474946383961 21F904 01 0001 00 00 2C 3B")).isTrue();
		assertThat(readsAsAnimation("474946383961 21FF0B 4E45545343415045322E30 03 01 0000 00 2C 3B")).isTrue();
		assertThat(readsAsAnimation("474946383961 21")).isFalse();
		assertThat(readsAsAnimation("474946383961 21F904 01 00")).isFalse();
	}

	/**
	 * Asks the toolbox about an image.
	 *
	 * @param hex the bytes of the image, with spaces for the reader
	 * @return whether it may be animated
	 */
	private static boolean readsAsAnimation(String hex) {
		return JavaInstrumentationAdviceThreadSystemToolbox.mayAnimate(HexFormat.of().parseHex(hex.replace(" ", "")));
	}

	/**
	 * Changes the thread as the JDK may do while it loads an image.
	 */
	static void actAsTheJdk() {
		Thread.currentThread().setPriority(Thread.MIN_PRIORITY);
		Thread.currentThread().interrupt();
	}

	/** Loading leaves no trace on the thread that asked. */
	@Test
	void threadKeepsItsPriorityAndInterrupt() throws ReflectiveOperationException {
		MethodHandle load = MethodHandles.dropArguments(MethodHandles.lookup()
				.findStatic(JavaInstrumentationJdkIconTest.class, "actAsTheJdk", MethodType.methodType(void.class)), 0,
				Object.class);
		Thread thread = Thread.currentThread();
		int priority = thread.getPriority();

		JavaInstrumentationAdviceThreadSystemToolbox.loadOnThisThread(load, new Object());

		assertThat(Thread.interrupted()).isFalse();
		assertThat(thread.getPriority()).isEqualTo(priority);
	}
}
