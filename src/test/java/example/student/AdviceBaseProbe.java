package example.student;

import java.util.function.Supplier;

/**
 * Puts two supervised frames on the call stack, one calling the other, so a
 * test can ask an advice base which method called into a supervised package.
 * The inner frame is a nested class of its own, so a package naming only that
 * class makes the outer method the caller from outside.
 */
public final class AdviceBaseProbe {

	/** Prevents creating probe instances. */
	private AdviceBaseProbe() {
	}

	/**
	 * Calls the question through the nested class, so this method is the frame
	 * directly above it.
	 *
	 * @param question the question to ask with both frames on the stack
	 * @param <T>      the type of the answer
	 * @return the answer
	 */
	public static <T> T outer(Supplier<T> question) {
		return Nested.inner(question);
	}

	/** The supervised frame the outer method calls. */
	public static final class Nested {

		/** Prevents creating instances. */
		private Nested() {
		}

		/**
		 * Asks the question with this frame on the stack.
		 *
		 * @param question the question
		 * @param <T>      the type of the answer
		 * @return the answer
		 */
		public static <T> T inner(Supplier<T> question) {
			return question.get();
		}
	}
}
