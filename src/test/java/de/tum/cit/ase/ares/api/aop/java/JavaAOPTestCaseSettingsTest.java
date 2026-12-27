package de.tum.cit.ase.ares.api.aop.java;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Test suite for JavaAOPTestCaseSettings utility class.
 * <p>
 * Description: This class contains unit tests that verify the
 * non-instantiability of the JavaAOPTestCaseSettings utility class, the private
 * static structure of all configuration fields, and the correct resetting of
 * those fields.
 * <p>
 * Design Rationale: Enforcing the utility class pattern, verifying that all
 * configuration fields are private and static, and ensuring complete reset
 * functionality prevents improper usage and maintains configuration integrity.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @version 2.0.0
 */
public class JavaAOPTestCaseSettingsTest {

	/**
	 * Verifies the utility class structure and constructor behavior.
	 * <p>
	 * Description: Confirms that JavaAOPTestCaseSettings has no public
	 * constructors, exactly one private constructor, and that invoking it via
	 * reflection throws a SecurityException with the appropriate message.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Test
	public void testClassStructureAndConstructor() {
		Class<JavaAOPTestCaseSettings> clazz = JavaAOPTestCaseSettings.class;
		Constructor<?>[] publicConstructors = clazz.getConstructors();
		Constructor<?>[] declaredConstructors = clazz.getDeclaredConstructors();

		Assertions.assertAll("class structure",
				() -> Assertions.assertEquals(0, publicConstructors.length, "There must be no public constructors"),
				() -> Assertions.assertEquals(1, declaredConstructors.length,
						"There must be exactly one declared constructor"),
				() -> Assertions.assertTrue(Modifier.isPrivate(declaredConstructors[0].getModifiers()),
						"The declared constructor must be private"));

		Constructor<?> constructor = declaredConstructors[0];
		constructor.setAccessible(true);
		InvocationTargetException thrown = Assertions.assertThrows(InvocationTargetException.class,
				constructor::newInstance, "Invoking private constructor must throw SecurityException");
		constructor.setAccessible(false);
		String msg = thrown.getTargetException().getMessage();
		Assertions.assertNotNull(msg, "Exception message should not be null");
		Assertions.assertTrue(msg.contains("Ares Security Error") || msg.contains("Ares Sicherheitsfehler"));
	}

	/**
	 * Verifies that all configuration fields are private and static.
	 * <p>
	 * Description: Uses reflection to inspect each declared field in
	 * JavaAOPTestCaseSettings and asserts that it is declared private and static.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Test
	public void testAllFieldsArePrivateStatic() {
		Field[] fields = JavaAOPTestCaseSettings.class.getDeclaredFields();
		Assertions.assertAll("field modifiers", () -> {
			for (Field f : fields) {
				Assertions.assertTrue(Modifier.isPrivate(f.getModifiers()), f.getName() + " must be private");
				Assertions.assertTrue(Modifier.isStatic(f.getModifiers()), f.getName() + " must be static");
			}
		});
	}

	/**
	 * Validates that the reset method clears all static configuration fields.
	 * <p>
	 * Description: Sets each static field to a non-null sample value via
	 * reflection, invokes the private reset method, and asserts that each field is
	 * reset to null.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Test
	public void testResetResetsAllFields() throws Exception {
		Class<JavaAOPTestCaseSettings> clazz = JavaAOPTestCaseSettings.class;
		Map<String, Object> samples = Map.ofEntries(Map.entry("buildMode", "Maven"),
				Map.entry("architectureMode", "Archunit"), Map.entry("aopMode", "Aspectj"),
				Map.entry("restrictedPackage", "de.tum.cit.ase"), Map.entry("mainClass", "Main"),
				Map.entry("allowedListedPackages", new String[] { "pkg1" }),
				Map.entry("allowedListedClasses", new String[] { "Cls1" }),
				Map.entry("pathsAllowedToBeRead", new String[] { "/read" }),
				Map.entry("pathsAllowedToBeOverwritten", new String[] { "/overwrite" }),
				Map.entry("pathsAllowedToBeExecuted", new String[] { "/exec" }),
				Map.entry("pathsAllowedToBeDeleted", new String[] { "/delete" }),
				Map.entry("hostsAllowedToBeConnectedTo", new String[] { "host" }),
				Map.entry("portsAllowedToBeConnectedTo", new int[] { 8080 }),
				Map.entry("hostsAllowedToBeSentTo", new String[] { "sendHost" }),
				Map.entry("portsAllowedToBeSentTo", new int[] { 443 }),
				Map.entry("hostsAllowedToBeReceivedFrom", new String[] { "recvHost" }),
				Map.entry("portsAllowedToBeReceivedFrom", new int[] { 22 }),
				Map.entry("commandsAllowedToBeExecuted", new String[] { "cmd" }),
				Map.entry("argumentsAllowedToBePassed", new String[][] { { "arg1" } }),
				Map.entry("threadClassAllowedToBeCreated", new String[] { "ThreadCls" }),
				Map.entry("threadNumberAllowedToBeCreated", new int[] { 5 }));

		// set and verify each field
		for (Map.Entry<String, Object> entry : samples.entrySet()) {
			Field field = clazz.getDeclaredField(entry.getKey());
			setAndTestField(field, entry.getValue());
		}

		// invoke reset()
		Method resetMethod = clazz.getDeclaredMethod("reset");
		resetMethod.setAccessible(true);
		resetMethod.invoke(null);
		resetMethod.setAccessible(false);

		// verify reset
		for (String name : samples.keySet()) {
			Field field = clazz.getDeclaredField(name);
			getAndTestField(field, name);
		}
	}

	/**
	 * Utility to set a private static field to a sample value and assert it was set
	 * correctly.
	 * <p>
	 * Description: Uses reflection to modify and verify private static fields, then
	 * restores their accessibility.
	 *
	 * @param field       target static field
	 * @param sampleValue value to set for testing
	 * @throws IllegalAccessException if reflection fails
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	private void setAndTestField(Field field, Object sampleValue) throws IllegalAccessException {
		field.setAccessible(true);
		field.set(null, sampleValue);
		Object actual = field.get(null);
		if (field.getType().isArray()) {
			Class<?> comp = field.getType().getComponentType();
			if (comp.isPrimitive() && comp == int.class) {
				Assertions.assertArrayEquals((int[]) sampleValue, (int[]) actual,
						field.getName() + " array not set correctly");
			} else {
				Assertions.assertArrayEquals((Object[]) sampleValue, (Object[]) actual,
						field.getName() + " array not set correctly");
			}
		} else {
			Assertions.assertEquals(sampleValue, actual, field.getName() + " not set correctly");
		}
		field.setAccessible(false);
	}

	/**
	 * Utility to assert that a private static field is reset to null.
	 * <p>
	 * Description: Uses reflection to verify that private static fields are null
	 * after reset, then restores their accessibility.
	 *
	 * @param field target static field
	 * @param name  name of the field for assertion message
	 * @throws IllegalAccessException if reflection fails
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	private void getAndTestField(Field field, String name) throws IllegalAccessException {
		field.setAccessible(true);
		Assertions.assertNull(field.get(null), name + " must be reset to null");
		field.setAccessible(false);
	}

	/**
	 * Stress test for I-032 (scoped): concurrent
	 * {@link JavaAOPTestCaseSettings#reset()} and
	 * {@link JavaAOPTestCase#setJavaAdviceSettingValue} calls must not throw and
	 * must not leave the settings lock itself in a broken state usable by later
	 * tests.
	 * <p>
	 * Description: This does <strong>not</strong> prove the absence of every
	 * possible race — concurrency is inherently hard to assert deterministically,
	 * and this fix is deliberately scoped to synchronising {@code reset()} and each
	 * individual field write against each other (not full multi-field read
	 * atomicity, which is a larger, deferred follow-up — see
	 * {@link JavaAOPTestCaseSettings#reset()}'s Javadoc). What this test does
	 * verify: many threads concurrently calling {@code reset()} and
	 * {@code setJavaAdviceSettingValue} on the same field, repeatedly, never throw
	 * (e.g. a reflection failure from the lock-resolution indirection added by this
	 * fix). The test deliberately makes no claim about which concurrent writer
	 * wins.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Test
	void concurrentResetAndSettingWritesDoNotThrowOrCorruptState() throws Exception {
		int writerThreads = 4;
		int resetterThreads = 4;
		int iterationsPerThread = 200;
		AtomicBoolean failed = new AtomicBoolean(false);
		AtomicReference<Throwable> firstFailure = new AtomicReference<>();

		ExecutorService executor = Executors.newFixedThreadPool(writerThreads + resetterThreads);
		try {
			List<Future<?>> futures = new ArrayList<>();
			for (int t = 0; t < writerThreads; t++) {
				int threadId = t;
				futures.add(executor.submit(() -> {
					for (int i = 0; i < iterationsPerThread; i++) {
						try {
							JavaAOPTestCase.setJavaAdviceSettingValue("restrictedPackage",
									"stress-writer-" + threadId + "-" + i, "ARCH", "INSTRUMENTATION");
						} catch (Throwable failure) {
							failed.set(true);
							firstFailure.compareAndSet(null, failure);
						}
					}
				}));
			}
			for (int t = 0; t < resetterThreads; t++) {
				futures.add(executor.submit(() -> {
					for (int i = 0; i < iterationsPerThread; i++) {
						try {
							JavaAOPTestCaseSettings.reset();
						} catch (Throwable failure) {
							failed.set(true);
							firstFailure.compareAndSet(null, failure);
						}
					}
				}));
			}
			for (Future<?> future : futures) {
				future.get(30, TimeUnit.SECONDS);
			}
		} finally {
			executor.shutdownNow();
			JavaAOPTestCaseSettings.reset();
		}

		Assertions.assertFalse(failed.get(),
				() -> "Concurrent reset()/setJavaAdviceSettingValue calls must not throw, but: " + firstFailure.get());
	}

	/**
	 * Once the run is abandoned, nothing is allowed, and no reset, suspension, end
	 * of a test or late policy changes that.
	 *
	 * @throws ReflectiveOperationException if a field cannot be read
	 */
	@Test
	void anAbandonedRunStaysChecked() throws ReflectiveOperationException {
		Field abandoned = settingsField("supervisionAbandoned");
		Field restrictedPackage = settingsField("restrictedPackage");
		try {
			restrictedPackage.set(null, "org.example");
			for (Field allowance : allowances()) {
				allowance.set(null, Array.newInstance(allowance.getType().getComponentType(), 1));
			}
			JavaAOPTestCaseSettings.abandonSupervision();
			JavaAOPTestCaseSettings.reset();
			JavaAOPTestCaseSettings.suspendSupervision();
			JavaAOPTestCaseSettings.endSupervision();
			JavaAOPTestCaseSettings.pauseSupervision();
			JavaAOPTestCaseSettings.liftSuspension();
			JavaAOPTestCaseSettings.moveExemptionToCallingThread();
			JavaAOPTestCase.setJavaAdviceSettingValue("pathsAllowedToBeRead", new String[] { "notes.txt" }, "ARCHUNIT",
					"ASPECTJ");
			for (Field allowance : allowances()) {
				Assertions.assertNull(allowance.get(null), allowance.getName());
			}
			Assertions.assertEquals("org.example", restrictedPackage.get(null));
			Assertions.assertEquals(Boolean.FALSE, settingsField("supervisionSuspended").get(null));
			Assertions.assertNull(settingsField("supervisionEndedOnThread").get(null));
		} finally {
			abandoned.set(null, false);
			JavaAOPTestCaseSettings.reset();
		}
	}

	/**
	 * A phase opens once, and a pause, an end or a suspension closes it. A reset
	 * forgets every phase.
	 *
	 * @throws ReflectiveOperationException if a field cannot be read
	 */
	@Test
	void aPhaseIsClosedByWhateverFollowsIt() throws ReflectiveOperationException {
		Field openedAt = settingsField("phaseOpenedAt");
		Field closed = settingsField("closedPhases");
		JavaAOPTestCaseSettings.reset();
		try {
			List<Runnable> closings = List.of(JavaAOPTestCaseSettings::pauseSupervision,
					JavaAOPTestCaseSettings::endSupervision, JavaAOPTestCaseSettings::suspendSupervision,
					JavaAOPTestCaseSettings::liftSuspension);
			for (int i = 0; i < closings.size(); i++) {
				JavaAOPTestCaseSettings.openPhase();
				long first = openedAt.getLong(null);
				JavaAOPTestCaseSettings.openPhase();
				Assertions.assertEquals(first, openedAt.getLong(null));
				closings.get(i).run();
				closings.get(i).run();
				Assertions.assertEquals(-1, openedAt.getLong(null));
				long[] phases = (long[]) closed.get(null);
				Assertions.assertEquals(2 * (i + 1), phases.length);
				Assertions.assertEquals(first, phases[2 * i]);
				Assertions.assertTrue(first < phases[2 * i + 1]);
			}
			JavaAOPTestCaseSettings.openPhase();
			JavaAOPTestCaseSettings.reset();
			Assertions.assertEquals(-1, openedAt.getLong(null));
			Assertions.assertEquals(0, ((long[]) closed.get(null)).length);
		} finally {
			JavaAOPTestCaseSettings.reset();
		}
	}

	/**
	 * Runs a step on a thread and waits for it.
	 *
	 * @param thread the thread, a pool of one
	 * @param step   the step
	 * @throws Exception if the step fails
	 */
	private static void on(ExecutorService thread, Runnable step) throws Exception {
		thread.submit(step).get();
	}

	/**
	 * Whether a thread counts as left over because another one closed its phase.
	 *
	 * @param thread the thread, a pool of one
	 * @return {@code true} if it does
	 * @throws Exception if the settings cannot be read
	 */
	private static boolean isLeftOver(ExecutorService thread) throws Exception {
		Field hosts = settingsField("leftOverHosts");
		return thread.submit(() -> Arrays.asList((Thread[]) hosts.get(null)).contains(Thread.currentThread())).get();
	}

	/**
	 * Whichever thread opened a phase is left over once an unrelated one closes it,
	 * and what it makes is left over too. The thread that made the closing one is
	 * not, and none is that calls Ares again.
	 *
	 * @throws Exception if a step fails
	 */
	@Test
	void onlyAThreadWhosePhaseAnotherOneClosedIsLeftOver() throws Exception {
		JavaAOPTestCaseSettings.reset();
		JavaAOPTestCaseSettings.pauseSupervision();
		ExecutorService setUp = Executors.newSingleThreadExecutor();
		ExecutorService cleanUp = Executors.newSingleThreadExecutor();
		try {
			Field hosts = settingsField("leftOverHosts");
			on(setUp, JavaAOPTestCaseSettings::openPhase);
			on(cleanUp, JavaAOPTestCaseSettings::pauseSupervision);
			Assertions.assertTrue(isLeftOver(setUp));
			Assertions.assertFalse(isLeftOver(cleanUp));

			Field mark = settingsField("PHASE_MARK");
			Object inherited = setUp.submit(() -> {
				FutureTask<Object> made = new FutureTask<>(() -> ((ThreadLocal<?>) mark.get(null)).get());
				new Thread(made).start();
				return made.get();
			}).get();
			Assertions.assertSame(settingsField("LEFT_OVER").get(null), inherited);

			on(setUp, JavaAOPTestCaseSettings::openPhase);
			Assertions.assertFalse(isLeftOver(setUp));
			on(setUp, JavaAOPTestCaseSettings::endSupervision);
			Assertions.assertFalse(isLeftOver(setUp));

			JavaAOPTestCaseSettings.openPhase();
			on(cleanUp, JavaAOPTestCaseSettings::openPhase);
			on(cleanUp, JavaAOPTestCaseSettings::endSupervision);
			Assertions.assertEquals(0, ((Thread[]) hosts.get(null)).length);

			on(cleanUp, JavaAOPTestCaseSettings::openPhase);
			JavaAOPTestCaseSettings.suspendSupervision();
			Assertions.assertTrue(isLeftOver(cleanUp));
			JavaAOPTestCaseSettings.reset();
			Assertions.assertFalse(isLeftOver(cleanUp));
		} finally {
			setUp.shutdownNow();
			cleanUp.shutdownNow();
			JavaAOPTestCaseSettings.reset();
		}
	}

	/**
	 * A thread that makes others without a pause while another one ends its phase
	 * never makes one without a mark that was also made after the phase.
	 *
	 * @throws Exception if a step fails
	 */
	@Test
	void noThreadGoesWithoutAMarkWhileAPhaseEnds() throws Exception {
		ThreadLocal<?> mark = (ThreadLocal<?>) settingsField("PHASE_MARK").get(null);
		Object leftOver = settingsField("LEFT_OVER").get(null);
		ExecutorService setUp = Executors.newSingleThreadExecutor();
		try {
			for (int run = 0; run < 300; run++) {
				JavaAOPTestCaseSettings.reset();
				on(setUp, JavaAOPTestCaseSettings::openPhase);
				AtomicBoolean ended = new AtomicBoolean();
				CountDownLatch making = new CountDownLatch(1);
				Future<List<Thread>> made = setUp.submit(() -> {
					List<Thread> threads = new ArrayList<>();
					while (!ended.get()) {
						threads.add(new Thread() {
							@Override
							public void run() {
								setName(mark.get() == leftOver ? "marked" : "unmarked");
							}
						});
						making.countDown();
					}
					return threads;
				});
				making.await();
				JavaAOPTestCaseSettings.endSupervision();
				ended.set(true);
				long[] phases = (long[]) settingsField("closedPhases").get(null);
				for (Thread thread : made.get()) {
					if (thread.getId() > phases[phases.length - 1]) {
						thread.start();
						thread.join();
						Assertions.assertEquals("marked", thread.getName());
					}
				}
			}
		} finally {
			setUp.shutdownNow();
			JavaAOPTestCaseSettings.reset();
		}
	}

	/**
	 * An abandoned run opens no phase.
	 *
	 * @throws ReflectiveOperationException if a field cannot be read
	 */
	@Test
	void anAbandonedRunOpensNoPhase() throws ReflectiveOperationException {
		JavaAOPTestCaseSettings.reset();
		try {
			JavaAOPTestCaseSettings.abandonSupervision();
			JavaAOPTestCaseSettings.openPhase();
			Assertions.assertEquals(-1, settingsField("phaseOpenedAt").getLong(null));
		} finally {
			settingsField("supervisionAbandoned").set(null, false);
			JavaAOPTestCaseSettings.reset();
		}
	}

	/**
	 * Lists every setting that allows something.
	 *
	 * @return their fields
	 */
	private static List<Field> allowances() {
		List<Field> found = new ArrayList<>();
		for (Field field : JavaAOPTestCaseSettings.class.getDeclaredFields()) {
			if (field.getName().contains("AllowedToBe") && field.getType().isArray()) {
				field.setAccessible(true);
				found.add(field);
			}
		}
		Assertions.assertFalse(found.isEmpty());
		return found;
	}

	/**
	 * Opens a field of the settings.
	 *
	 * @param name its name
	 * @return the field
	 * @throws NoSuchFieldException if there is none
	 */
	private static Field settingsField(String name) throws NoSuchFieldException {
		Field field = JavaAOPTestCaseSettings.class.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}
}
