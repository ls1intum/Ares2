package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;

import example.student.AdviceBaseProbe;

/**
 * Checks the two places the instrumentation backend puts in front of some JDK
 * calls: reading an archive's entries, and waiting on or waking a thread. Each
 * runs the check, then the JDK call itself, so an allowed call behaves as
 * before and a forbidden one is refused before it happens.
 */
class JavaInstrumentationCallSiteTest {

	/** The name of the one entry in the test archive. */
	private static final String ENTRY = "inside.txt";

	/** The text of that entry. */
	private static final String TEXT = "archived";

	/** How long a coordinated step may take before the test gives up, in ms. */
	private static final long PATIENCE = 10_000L;

	/** A waiting action on a monitor, which may be interrupted. */
	@FunctionalInterface
	private interface WaitOn {

		/**
		 * Waits on the monitor, which the caller holds.
		 *
		 * @param lock the monitor
		 * @throws InterruptedException if the wait is interrupted
		 */
		void on(Object lock) throws InterruptedException;
	}

	/** A waking action on a monitor. */
	@FunctionalInterface
	private interface WakeOn {

		/**
		 * Wakes waiters of the monitor, which the caller holds.
		 *
		 * @param lock the monitor
		 */
		void on(Object lock);
	}

	/**
	 * An archive class of the supervised code's own, which the check may not trust.
	 */
	private static final class OwnArchive extends ZipFile {

		/**
		 * Opens an archive.
		 *
		 * @param file the archive file
		 * @throws IOException if it cannot be opened
		 */
		private OwnArchive(File file) throws IOException {
			super(file);
		}
	}

	/** A task of its own named class that notes when it ran. */
	private static final class Task implements Runnable {

		/** Whether the task ran. */
		private final AtomicBoolean ran = new AtomicBoolean();

		/** Notes that the task ran. */
		@Override
		public void run() {
			ran.set(true);
		}
	}

	/** Loads the message texts while nothing is enforced yet. */
	@BeforeAll
	static void warmMessages() {
		Messages.localized("security.advice.illegal.file.execution");
		Messages.localized("security.advice.denial.reason.no.rule.file");
		Messages.localized("security.advice.denial.reason.no.rule.thread");
	}

	/** Starts every test with the instrumentation backend enforcing no rule. */
	@BeforeEach
	void enforce() {
		AOPMode.ASPECTJ.reset();
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "aopMode", AOPMode.INSTRUMENTATION.name());
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "restrictedPackage", "example.student");
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "allowedListedClasses", new String[0]);
	}

	/** Clears the settings again, also after a failed test. */
	@AfterEach
	void restoreSettings() {
		AOPMode.ASPECTJ.reset();
	}

	/**
	 * Writes an archive with one text entry.
	 *
	 * @param directory the folder to write it to
	 * @return the archive
	 * @throws IOException if it cannot be written
	 */
	private static Path archive(Path directory) throws IOException {
		Path archive = directory.resolve("data.jar");
		try (OutputStream file = Files.newOutputStream(archive); ZipOutputStream zip = new ZipOutputStream(file)) {
			zip.putNextEntry(new ZipEntry(ENTRY));
			zip.write(TEXT.getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}
		return archive;
	}

	/**
	 * Reads the one entry of an archive through the call sites, as a supervised
	 * class would.
	 *
	 * @param zip the archive
	 * @param jar the same archive opened as a JAR file
	 * @return the entry names found and the text read, from both
	 */
	private static List<String> readThroughCallSites(ZipFile zip, JarFile jar) {
		return AdviceBaseProbe.outer(() -> {
			try (InputStream fromZip = JavaInstrumentationArchiveCallSite.getInputStream(zip, zip.getEntry(ENTRY));
					InputStream fromJar = JavaInstrumentationArchiveCallSite.getInputStream(jar, jar.getEntry(ENTRY))) {
				return List.of(Collections.list(JavaInstrumentationArchiveCallSite.entries(zip)).get(0).getName(),
						Collections.list(JavaInstrumentationArchiveCallSite.entries(jar)).get(0).getName(),
						new String(fromZip.readAllBytes(), StandardCharsets.UTF_8),
						new String(fromJar.readAllBytes(), StandardCharsets.UTF_8));
			} catch (IOException unreadable) {
				throw new IllegalStateException(unreadable);
			}
		});
	}

	/**
	 * An archive in an allowed folder can be listed and read through the call
	 * sites.
	 *
	 * @param directory the test folder
	 * @throws IOException if the archive cannot be written or opened
	 */
	@Test
	void anAllowedArchiveIsListedAndRead(@TempDir Path directory) throws IOException {
		Path archive = archive(directory);
		try (ZipFile zip = new ZipFile(archive.toFile()); JarFile jar = new JarFile(archive.toFile())) {
			AdviceSettings.set(AOPMode.INSTRUMENTATION, "pathsAllowedToBeRead", new String[] { directory.toString() });
			assertThat(readThroughCallSites(zip, jar)).containsExactly(ENTRY, ENTRY, TEXT, TEXT);
		}
	}

	/**
	 * The entries of an open archive count as read when it was opened, even outside
	 * the allowed folders. A closed archive gets no such pass: depending on whether
	 * the JDK's own archive class is watched in this JVM, the check refuses it, or
	 * the check finds no file and the JDK refuses the closed archive itself.
	 *
	 * @param directory the test folder
	 * @throws IOException if the archive cannot be written or opened
	 */
	@Test
	void anOpenArchiveNeedsNoSecondCheck(@TempDir Path directory) throws IOException {
		Path archive = archive(directory);
		try (ZipFile zip = new ZipFile(archive.toFile()); JarFile jar = new JarFile(archive.toFile())) {
			AdviceSettings.set(AOPMode.INSTRUMENTATION, "pathsAllowedToBeRead",
					new String[] { directory.resolve("other").toString() });
			assertThat(readThroughCallSites(zip, jar)).containsExactly(ENTRY, ENTRY, TEXT, TEXT);
			zip.close();
			jar.close();
			assertThatThrownBy(() -> AdviceBaseProbe.outer(() -> JavaInstrumentationArchiveCallSite.entries(zip)))
					.isInstanceOfAny(SecurityException.class, IllegalStateException.class);
			assertThatThrownBy(() -> AdviceBaseProbe.outer(() -> JavaInstrumentationArchiveCallSite.entries(jar)))
					.isInstanceOfAny(SecurityException.class, IllegalStateException.class);
		}
	}

	/**
	 * An archive whose class is not the JDK's is refused by the call sites, even in
	 * an allowed folder, while the JDK alone reads it without complaint. The
	 * refusal therefore comes from the check, not from the JDK.
	 *
	 * @param directory the test folder
	 * @throws IOException if the archive cannot be written or opened
	 */
	@Test
	void anArchiveOfAnUntrustedClassIsRefused(@TempDir Path directory) throws IOException {
		Path archive = archive(directory);
		try (ZipFile own = new OwnArchive(archive.toFile())) {
			AdviceSettings.set(AOPMode.INSTRUMENTATION, "pathsAllowedToBeRead", new String[] { directory.toString() });
			assertThat(Collections.list(own.entries())).hasSize(1);
			assertThatThrownBy(() -> AdviceBaseProbe.outer(() -> JavaInstrumentationArchiveCallSite.entries(own)))
					.isInstanceOf(SecurityException.class).hasMessageContaining("OwnArchive")
					.hasMessageContaining("JDK");
			ZipEntry entry = own.getEntry(ENTRY);
			assertThatThrownBy(() -> AdviceBaseProbe.outer(() -> {
				try {
					return JavaInstrumentationArchiveCallSite.getInputStream(own, entry);
				} catch (IOException unreadable) {
					throw new IllegalStateException(unreadable);
				}
			})).isInstanceOf(SecurityException.class).hasMessageContaining("OwnArchive");
		}
	}

	/**
	 * Waits until a thread waits on a monitor, or gives up after a while.
	 *
	 * @param thread the thread
	 * @throws InterruptedException if waiting is interrupted
	 */
	private static void awaitWaiting(Thread thread) throws InterruptedException {
		long deadline = System.currentTimeMillis() + PATIENCE;
		while (thread.getState() != Thread.State.WAITING && thread.getState() != Thread.State.TIMED_WAITING
				&& thread.isAlive() && System.currentTimeMillis() < deadline) {
			Thread.sleep(5L);
		}
		assertThat(thread.getState()).isIn(Thread.State.WAITING, Thread.State.TIMED_WAITING);
	}

	/**
	 * Ends a helper thread for sure: wakes it, interrupts it, which also takes
	 * effect when it only starts waiting afterwards, and requires it to end.
	 *
	 * @param lock   the monitor it may wait on
	 * @param thread the helper thread
	 * @throws InterruptedException if waiting for its end is interrupted
	 */
	private static void finish(Object lock, Thread thread) throws InterruptedException {
		synchronized (lock) {
			lock.notifyAll();
		}
		thread.interrupt();
		thread.join(PATIENCE);
		assertThat(thread.getState()).isEqualTo(Thread.State.TERMINATED);
	}

	/**
	 * Requires a wait through a call site to really wait until another thread wakes
	 * it, then return.
	 *
	 * @param waitOn the wait through the call site
	 * @throws InterruptedException if coordinating the threads is interrupted
	 */
	private static void assertWaitsUntilWoken(WaitOn waitOn) throws InterruptedException {
		Object lock = new Object();
		AtomicReference<Throwable> failure = new AtomicReference<>();
		Thread waiter = new Thread(() -> {
			synchronized (lock) {
				try {
					waitOn.on(lock);
				} catch (InterruptedException | RuntimeException unexpected) {
					failure.set(unexpected);
				}
			}
		});
		waiter.start();
		try {
			awaitWaiting(waiter);
			synchronized (lock) {
				lock.notifyAll();
			}
			waiter.join(PATIENCE);
			assertThat(waiter.getState()).isEqualTo(Thread.State.TERMINATED);
			assertThat(failure.get()).isNull();
		} finally {
			finish(lock, waiter);
		}
	}

	/**
	 * Requires a wake through a call site to really wake a thread waiting on the
	 * monitor.
	 *
	 * @param wakeOn the wake through the call site
	 * @throws InterruptedException if coordinating the threads is interrupted
	 */
	private static void assertWakes(WakeOn wakeOn) throws InterruptedException {
		Object lock = new Object();
		AtomicBoolean woken = new AtomicBoolean();
		Thread waiter = new Thread(() -> {
			synchronized (lock) {
				try {
					lock.wait();
					woken.set(true);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				}
			}
		});
		waiter.start();
		try {
			awaitWaiting(waiter);
			synchronized (lock) {
				wakeOn.on(lock);
			}
			waiter.join(PATIENCE);
			assertThat(woken).isTrue();
		} finally {
			finish(lock, waiter);
		}
	}

	/**
	 * Every wait through the call site on an object that is no thread really waits
	 * until it is woken.
	 *
	 * @throws InterruptedException if coordinating the threads is interrupted
	 */
	@Test
	void waitingOnAPlainObjectWaitsUntilWoken() throws InterruptedException {
		assertWaitsUntilWoken(JavaInstrumentationThreadSystemCallSite::wait);
		assertWaitsUntilWoken(lock -> JavaInstrumentationThreadSystemCallSite.wait(lock, PATIENCE));
		assertWaitsUntilWoken(lock -> JavaInstrumentationThreadSystemCallSite.wait(lock, PATIENCE, 0));
	}

	/**
	 * Waking through the call site on an object that is no thread really wakes a
	 * waiting thread, and still needs the monitor.
	 *
	 * @throws InterruptedException if coordinating the threads is interrupted
	 */
	@Test
	void wakingAPlainObjectWakesAWaiter() throws InterruptedException {
		assertWakes(JavaInstrumentationThreadSystemCallSite::notify);
		assertWakes(JavaInstrumentationThreadSystemCallSite::notifyAll);
		Object lock = new Object();
		assertThatThrownBy(() -> JavaInstrumentationThreadSystemCallSite.notify(lock))
				.isInstanceOf(IllegalMonitorStateException.class);
	}

	/** An interrupted thread returns from a wait through the call site at once. */
	@Test
	void anInterruptedWaitReturnsAtOnce() {
		Object lock = new Object();
		try {
			Thread.currentThread().interrupt();
			synchronized (lock) {
				assertThatThrownBy(() -> JavaInstrumentationThreadSystemCallSite.wait(lock))
						.isInstanceOf(InterruptedException.class);
			}
		} finally {
			Thread.interrupted();
		}
	}

	/**
	 * Waiting on a thread by a supervised class counts as manipulating it and needs
	 * a thread rule.
	 */
	@Test
	void waitingOnAThreadBySupervisedCodeIsChecked() {
		Thread thread = new Thread(() -> {
		});
		synchronized (thread) {
			assertThatThrownBy(() -> AdviceBaseProbe.outer(() -> {
				try {
					JavaInstrumentationThreadSystemCallSite.wait(thread, 1L);
					return null;
				} catch (InterruptedException interrupted) {
					throw new IllegalStateException(interrupted);
				}
			})).isInstanceOf(SecurityException.class)
					.hasMessageContaining(Messages.localized("security.advice.denial.reason.no.rule.thread"));
		}
	}

	/**
	 * Starting a thread through the call site really starts it, so its task runs,
	 * and remembers the class of its task.
	 *
	 * @throws ReflectiveOperationException if the remembered classes cannot be read
	 * @throws InterruptedException         if waiting for the thread is interrupted
	 */
	@Test
	void startingAThreadRunsItAndRemembersItsTask() throws ReflectiveOperationException, InterruptedException {
		Task task = new Task();
		Thread thread = new Thread(task);
		try {
			JavaInstrumentationThreadSystemCallSite.start(thread);
			thread.join(PATIENCE);
			assertThat(thread.getState()).isEqualTo(Thread.State.TERMINATED);
			assertThat(task.ran).isTrue();
			assertThat((String) AdviceSettings.call(JavaInstrumentationThreadSystemCallSite.class,
					"getRecordedThreadClass", new Class<?>[] { Thread.class }, thread)).isEqualTo(Task.class.getName());
		} finally {
			forgetRecorded(thread);
		}
	}

	/**
	 * Removes what the call site remembers about a thread, so no test leaves an
	 * entry behind.
	 *
	 * @param thread the thread
	 * @throws ReflectiveOperationException if the remembered classes cannot be read
	 */
	@SuppressWarnings("unchecked")
	private static void forgetRecorded(Thread thread) throws ReflectiveOperationException {
		Field field = JavaInstrumentationThreadSystemCallSite.class.getDeclaredField("ALLOWED_THREAD_CLASSES");
		field.setAccessible(true);
		Map<WeakReference<Thread>, String> recorded = (Map<WeakReference<Thread>, String>) field.get(null);
		synchronized (recorded) {
			recorded.keySet().removeIf(reference -> reference.get() == thread);
		}
	}
}
