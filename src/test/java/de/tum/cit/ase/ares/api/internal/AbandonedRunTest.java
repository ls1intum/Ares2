package de.tum.cit.ase.ares.api.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Checks when a run is abandoned, what later tests are told, and when the JVM
 * would end. Ending it is only recorded here.
 */
class AbandonedRunTest {

	/** How long a run still lives in these tests once it is abandoned. */
	private static final Duration LAST_RESULTS = Duration.ofMillis(300);

	/** The grace period in these tests. */
	private static final long GRACE = TimeUnit.MILLISECONDS.toNanos(100);

	/** A grace period that code which does stop never uses up. */
	private static final long LONG_GRACE = TimeUnit.SECONDS.toNanos(30);

	/** The exit code the run asked for. */
	private final CompletableFuture<Integer> exitCode = new CompletableFuture<>();

	/** How often every permission was taken. */
	private final AtomicInteger removals = new AtomicInteger();

	/** The run under test. */
	private final AbandonedRun run = new AbandonedRun(exitCode::complete, removals::incrementAndGet,
			LAST_RESULTS.toNanos());

	/** Lets every thread a test left running end. */
	private final CountDownLatch release = new CountDownLatch(1);

	/** Ends what the test left running. */
	@AfterEach
	void releaseThreads() {
		release.countDown();
	}

	/** Starts a daemon thread that ends only when the test is over. */
	private void startHangingThread() {
		Thread hanging = new Thread(() -> {
			while (release.getCount() > 0) {
				Thread.onSpinWait();
			}
		});
		hanging.setDaemon(true);
		hanging.start();
	}

	/** Streams are put back only as long as the run goes on. */
	@Test
	void anAbandonedRunPutsNoStreamBack() {
		PrintStream stream = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
		assertThat(run.streamToRestore(stream)).isSameAs(stream);
		run.stop(() -> {
		}, () -> false, LiveThreads.now(), GRACE, Optional.of("loops"));
		assertThat(run.streamToRestore(stream)).isNotSameAs(stream);
	}

	/** Code that ended lifts the deadline, and later tests may run. */
	@Test
	void codeThatStoppedEndsNothing() {
		run.stop(() -> {
		}, () -> true, LiveThreads.now(), LONG_GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isFalse();
		assertThat(removals).hasValue(0);
		assertThatCode(run::refuseLaterTests).doesNotThrowAnyException();
		assertThatThrownBy(() -> exitCode.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
	}

	/**
	 * Code that keeps running takes every permission, refuses later tests with the
	 * name of the test, and ends the JVM with code 124.
	 *
	 * @throws Exception if the JVM would not end
	 */
	@Test
	void codeThatKeepsRunningEndsTheJvm() throws Exception {
		run.stop(() -> {
		}, () -> false, LiveThreads.now(), GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
		assertThat(removals).hasValue(1);
		assertThatThrownBy(run::refuseLaterTests).isInstanceOf(SecurityException.class).hasMessageContaining("loops");
		assertThat(exitCode.get(10, TimeUnit.SECONDS)).isEqualTo(124);
	}

	/** A hidden test is not named to later tests. */
	@Test
	void aHiddenTestIsNotNamed() {
		run.stop(() -> {
		}, () -> false, LiveThreads.now(), GRACE, Optional.empty());
		assertThatThrownBy(run::refuseLaterTests).isInstanceOf(SecurityException.class).hasMessageContaining(
				de.tum.cit.ase.ares.api.localization.Messages.localized("timeout.run.abandoned.unnamed"));
	}

	/** A thread the test started and left running counts as code still running. */
	@Test
	void aThreadLeftRunningAbandonsTheRun() {
		LiveThreads before = LiveThreads.now();
		startHangingThread();
		run.stop(() -> {
		}, () -> true, before, GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
	}

	/** A thread that ran before the test does not count. */
	@Test
	void anEarlierThreadDoesNotCount() {
		startHangingThread();
		run.stop(() -> {
		}, () -> true, LiveThreads.now(), LONG_GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isFalse();
	}

	/**
	 * An interruption that never returns, as code of the test can make it, holds up
	 * neither the caller nor the end of the JVM.
	 *
	 * @throws Exception if the JVM would not end
	 */
	@Test
	void anInterruptionThatHangsHoldsNothingUp() throws Exception {
		run.stop(() -> {
			while (release.getCount() > 0) {
				Thread.onSpinWait();
			}
		}, () -> true, LiveThreads.now(), GRACE, Optional.of("loops"));
		assertThat(run.isAbandoned()).isTrue();
		assertThat(exitCode.get(10, TimeUnit.SECONDS)).isEqualTo(124);
	}

	/** If the permissions cannot be taken, the JVM ends at once. */
	@Test
	void aFailedRemovalEndsTheJvmAtOnce() {
		AbandonedRun failing = new AbandonedRun(exitCode::complete, () -> {
			throw new IllegalStateException("no settings");
		}, TimeUnit.MINUTES.toNanos(5));
		failing.stop(() -> {
		}, () -> false, LiveThreads.now(), GRACE, Optional.of("loops"));
		assertThat(exitCode).isCompletedWithValue(124);
	}

	/** A caller that was interrupted stays interrupted and still waits. */
	@Test
	void anInterruptedCallerStillWaits() {
		Thread.currentThread().interrupt();
		run.stop(() -> {
		}, () -> true, LiveThreads.now(), LONG_GRACE, Optional.of("loops"));
		assertThat(Thread.interrupted()).isTrue();
		assertThat(run.isAbandoned()).isFalse();
	}
}
