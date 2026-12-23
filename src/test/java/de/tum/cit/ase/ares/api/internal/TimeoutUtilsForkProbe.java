package de.tum.cit.ase.ares.api.internal;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.context.TestType;

/**
 * Child-process fixture that must be terminated: without an argument by
 * {@link TimeoutUtils}, with {@code message} or {@code lock} by
 * {@link ReportingUtils}, whose failure it cannot finish reading because its
 * own getMessage loops for ever or student code keeps its lock.
 */
public final class TimeoutUtilsForkProbe {
	private TimeoutUtilsForkProbe() {
	}

	/**
	 * Provokes the hanging code and then keeps the JVM open, so only Ares can end
	 * it.
	 *
	 * @param arguments none, {@code message} or {@code lock}.
	 * @throws Throwable if the probe cannot be set up
	 */
	public static void main(String[] arguments) throws Throwable {
		if (arguments.length > 0 && "heap".equals(arguments[0])) { //$NON-NLS-1$
			fillTheHeapPastTheTimeout();
		} else if (arguments.length > 0) {
			reportUnreadableFailure(arguments[0]);
		} else {
			runIntoTheTimeout();
		}
		Thread.sleep(Long.MAX_VALUE);
	}

	/**
	 * Runs a loop that ignores its interruption past a strict timeout.
	 *
	 * @throws Throwable if the timeout is not reported
	 */
	private static void runIntoTheTimeout() throws Throwable {
		Method method = TimeoutUtilsForkProbe.class.getDeclaredMethod("strictTimeoutTarget"); //$NON-NLS-1$
		TestContext context = new ProbeContext(method);
		try {
			TimeoutUtils.performTimeoutExecution(() -> {
				while (true) {
					Thread.onSpinWait();
				}
			}, context);
		} catch (SecurityException timeout) {
			System.out.println(timeout.getMessage());
		}
	}

	/**
	 * Fills the memory past a strict timeout and ignores every failure, so the
	 * waiting thread may not be able to go on.
	 *
	 * @throws Exception if the probe cannot be set up
	 */
	@SuppressWarnings({ "PMD.AvoidCatchingThrowable", "PMD.EmptyCatchBlock" })
	private static void fillTheHeapPastTheTimeout() throws Exception {
		TestContext context = new ProbeContext(TimeoutUtilsForkProbe.class.getDeclaredMethod("fullHeapTarget")); //$NON-NLS-1$
		try {
			TimeoutUtils.performTimeoutExecution(() -> {
				fillTheHeapForEver();
				return null;
			}, context);
		} catch (Throwable ignored) {
			Thread.interrupted();
		}
	}

	/** Fills the memory for ever and ignores every failure. */
	@SuppressWarnings({ "PMD.AvoidCatchingThrowable", "PMD.EmptyCatchBlock" })
	private static void fillTheHeapForEver() {
		List<Object> kept = new ArrayList<>();
		while (true) {
			try {
				kept.add(new byte[64]);
			} catch (Throwable ignored) {
				Thread.interrupted();
			}
		}
	}

	/** A failure whose message fills the memory. */
	private static final class FullHeapMessageException extends RuntimeException {
		private static final long serialVersionUID = 1L;

		/**
		 * Never returns.
		 *
		 * @return never.
		 */
		@Override
		public String getMessage() {
			fillTheHeapForEver();
			return ""; //$NON-NLS-1$
		}
	}

	/** The test method of the memory probe. */
	@StrictTimeout(2)
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	private static void fullHeapTarget() {
	}

	@StrictTimeout(value = 20, unit = TimeUnit.MILLISECONDS)
	private static void strictTimeoutTarget() {
	}

	/**
	 * Reports the failure the argument names, outside any policy.
	 *
	 * @param kind {@code message}, {@code lock} or {@code fullHeapMessage}.
	 * @throws Exception if the probe cannot be set up
	 */
	private static void reportUnreadableFailure(String kind) throws Exception {
		Method method = TimeoutUtilsForkProbe.class.getDeclaredMethod("unsupervisedTarget"); //$NON-NLS-1$
		Throwable failure = switch (kind) {
		case "lock" -> lockedForEver(); //$NON-NLS-1$
		case "fullHeapMessage" -> new FullHeapMessageException(); //$NON-NLS-1$
		default -> new EndlessMessageException();
		};
		try {
			ReportingUtils.processThrowable(failure, new ProbeContext(method));
		} catch (OutOfMemoryError ignored) {
			Thread.interrupted();
		}
	}

	/**
	 * A failure whose lock a daemon thread holds until the run ends.
	 *
	 * @return the locked failure.
	 * @throws InterruptedException if interrupted while waiting for the lock
	 */
	private static Throwable lockedForEver() throws InterruptedException {
		RuntimeException failure = new RuntimeException("locked"); //$NON-NLS-1$
		CountDownLatch locked = new CountDownLatch(1);
		Thread holder = new Thread(() -> holdForEver(failure, locked));
		holder.setDaemon(true);
		holder.start();
		locked.await();
		return failure;
	}

	/**
	 * Holds a failure's lock without ever releasing it, as student code could.
	 *
	 * @param failure the failure to lock.
	 * @param locked  counted down once the lock is held.
	 */
	private static void holdForEver(Throwable failure, CountDownLatch locked) {
		synchronized (failure) {
			locked.countDown();
			while (true) {
				Thread.onSpinWait();
			}
		}
	}

	/** The test method of the reporting probe; it carries no policy. */
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	private static void unsupervisedTarget() {
	}

	/**
	 * A student exception whose own getMessage never returns, even when
	 * interrupted.
	 */
	private static final class EndlessMessageException extends RuntimeException {

		/** Serialisation version. */
		private static final long serialVersionUID = 1L;

		/**
		 * Loops for ever, ignoring interruption, as a hostile override could.
		 *
		 * @return never.
		 */
		@Override
		public String getMessage() {
			while (true) {
				Thread.onSpinWait();
			}
		}
	}

	/**
	 * A test context for one method of a child-process probe, with no test type.
	 */
	static final class ProbeContext extends TestContext {
		private final Method method;

		ProbeContext(Method method) {
			this.method = method;
		}

		@Override
		public Optional<Method> testMethod() {
			return Optional.of(method);
		}

		@Override
		public Optional<Class<?>> testClass() {
			return Optional.of(TimeoutUtilsForkProbe.class);
		}

		@Override
		public Optional<Object> testInstance() {
			return Optional.empty();
		}

		@Override
		public Optional<String> displayName() {
			return Optional.of("timeout fork probe"); //$NON-NLS-1$
		}

		@Override
		public Optional<AnnotatedElement> annotatedElement() {
			return Optional.of(method);
		}

		@Override
		public Optional<TestType> findTestType() {
			return Optional.empty();
		}
	}
}
