package de.tum.cit.ase.ares.api.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCase;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.context.TestType;
import de.tum.cit.ase.ares.api.internal.SecurityViolationFeedback.Violation;

/** Checks how refusals are collected for one test and written as lines. */
class RefusalSinkTest {

	/** The folder of the policies the fixtures name. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/";

	/** The language before the test. */
	private final Locale before = Locale.getDefault();

	/** Methods the contexts point at. */
	static class Fixtures {

		/** A test without a feedback level. */
		void high() {
		}

		/** A test whose policy names only the kind of action. */
		@Policy(POLICIES + "PolicyFeedbackLevelMEDIUM.yaml")
		void medium() {
		}

		/** A test whose policy names nothing. */
		@Policy(POLICIES + "PolicyFeedbackLevelLOW.yaml")
		void low() {
		}

		/** A test whose policy adds the entry that would allow the action. */
		@Policy(POLICIES + "PolicyFeedbackLevelDEBUG.yaml")
		void debug() {
		}

		/** A test that shows privileged failures only, at DEBUG otherwise. */
		@Policy(POLICIES + "PolicyFeedbackLevelPrivilegedDebug.yaml")
		void privilegedOnly() {
		}
	}

	/** Reads the messages in English. */
	@BeforeEach
	void useEnglish() {
		Locale.setDefault(Locale.ENGLISH);
	}

	/** Sets the language back. */
	@AfterEach
	void setTheLanguageBack() {
		Locale.setDefault(before);
	}

	/**
	 * A refused read.
	 *
	 * @param file the file
	 * @return the refusal
	 */
	private static Violation readOf(String file) {
		return new Violation("file", "read", file, "refused " + file);
	}

	/**
	 * Adds a refused read to the sink of the calling thread, as a check does.
	 *
	 * @param file the file
	 */
	private static void note(String file) {
		AtomicReferenceArray<String[]> sink = RefusalSink.ofTheThread().get();
		for (int i = 0; i < sink.length(); i++) {
			if (sink.compareAndSet(i, null, new String[] { "file", "read", file, "refused " + file })) {
				return;
			}
		}
	}

	/**
	 * Writes the lines for a fixture method.
	 *
	 * @param method   the method
	 * @param refusals the refusals
	 * @return the lines
	 * @throws NoSuchMethodException if there is no such method
	 */
	private static List<String> linesFor(String method, Violation... refusals) throws NoSuchMethodException {
		Method test = Fixtures.class.getDeclaredMethod(method);
		TestContext context = mock(TestContext.class);
		when(context.testMethod()).thenReturn(Optional.of(test));
		when(context.testClass()).thenReturn(Optional.of(Fixtures.class));
		when(context.annotatedElement()).thenReturn(Optional.of(test));
		when(context.findTestType()).thenReturn(Optional.of(TestType.PUBLIC));
		return ReportingUtils.linesOfCaughtRefusals(List.of(refusals), context);
	}

	/** An inner sink is used until it closes, then the outer one again. */
	@Test
	void anInnerSinkGivesTheOuterOneBack() {
		RefusalSink outer = new RefusalSink();
		outer.use();
		note("first");
		RefusalSink inner = new RefusalSink();
		inner.use();
		note("second");
		assertEquals(List.of(readOf("second")), inner.close());
		note("third");
		assertEquals(List.of(readOf("first"), readOf("third")), outer.close());
		assertNull(RefusalSink.ofTheThread().get());
	}

	/**
	 * A sink closed on another thread takes nothing more, and that thread keeps its
	 * own sink.
	 */
	@Test
	void aSinkIsClosedForEveryThread() throws InterruptedException {
		RefusalSink own = new RefusalSink();
		own.use();
		AtomicReferenceArray<String[]> ofThisThread = RefusalSink.ofTheThread().get();
		RefusalSink[] other = new RefusalSink[1];
		Thread test = new Thread(() -> {
			other[0] = new RefusalSink();
			other[0].use();
			note("caught");
			waitFor(ofThisThread);
			note("too late");
		});
		test.start();
		while (test.getState() != Thread.State.WAITING) {
			Thread.onSpinWait();
		}
		assertEquals(List.of(readOf("caught")), other[0].close());
		assertSame(ofThisThread, RefusalSink.ofTheThread().get());
		synchronized (ofThisThread) {
			ofThisThread.notifyAll();
		}
		test.join();
		assertEquals(List.of(), other[0].close());
		assertEquals(List.of(), own.close());
	}

	/**
	 * Waits until another thread notifies.
	 *
	 * @param monitor what to wait on
	 */
	private static void waitFor(Object monitor) {
		synchronized (monitor) {
			try {
				monitor.wait();
			} catch (InterruptedException stopped) {
				Thread.currentThread().interrupt();
			}
		}
	}

	/** A refusal shown as the failure is left out, and so is one beyond the cap. */
	@Test
	void theFailureAndWhatIsBeyondTheCapAreLeftOut() {
		RefusalSink sink = new RefusalSink();
		sink.use();
		IntStream.range(0, 25).forEach(i -> note("file" + i));
		RefusalSink.markAsFailure(readOf("file3"));
		RefusalSink.markAsFailure(readOf("unknown"));
		List<Violation> caught = sink.close();
		assertEquals(19, caught.size());
		assertEquals(List.of(), caught.stream().filter(readOf("file3")::equals).toList());
		RefusalSink.markAsFailure(readOf("no sink"));
	}

	/**
	 * Code outside the checks cannot add a line, in either copy of the settings.
	 *
	 * @param mode the kind of runtime check
	 */
	@ParameterizedTest
	@ValueSource(strings = { "ASPECTJ", "INSTRUMENTATION" })
	void aForeignCallerAddsNothing(String mode) {
		RefusalSink sink = new RefusalSink();
		sink.use();
		JavaAOPTestCase.setJavaAdviceSettingValue("refusalSinks", RefusalSink.ofTheThread(), "ARCHUNIT", mode);
		try {
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.AresSecurityViolation.create("file", "read",
					"forged", "forged");
			de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.AresSecurityViolation.create("file", "read",
					"forged", "forged");
		} finally {
			JavaAOPTestCase.setJavaAdviceSettingValue("refusalSinks", null, "ARCHUNIT", mode);
		}
		assertEquals(List.of(), sink.close());
	}

	/** Each level shows what a failure would, and equal lines appear once. */
	@Test
	void theLinesFollowTheFeedbackLevel() throws NoSuchMethodException {
		String start = "Ares note on Fixtures.%s: this action was refused, but the refusal is not the reported failure of the test: ";
		assertEquals(List.of(start.formatted("high") + "refused a.txt", start.formatted("high") + "refused b.txt"),
				linesFor("high", readOf("a.txt"), readOf("b.txt")));
		String kind = "Ares Security Error (Reason: Student-Code; Stage: Execution): Supervised code tried to illegally read a File, but was blocked by Ares.";
		assertEquals(List.of(start.formatted("medium") + kind), linesFor("medium", readOf("a.txt"), readOf("b.txt")));
		assertEquals(List.of(start.formatted("privilegedOnly") + kind), linesFor("privilegedOnly", readOf("a.txt")));
		assertEquals(List.of(start.formatted("low") + kind.replace("read a File", "violate a policy")),
				linesFor("low", readOf("a.txt")));
		List<String> debug = linesFor("debug", readOf("a.txt"));
		assertEquals(1, debug.size());
		assertEquals(1, debug.get(0).lines().count());
		assertEquals(true, debug.get(0).contains("readAllFiles: true"), debug.get(0));
	}

	/** No character of a name can start a line or hide text, and lines end. */
	@Test
	void aLineStaysOneLine() throws NoSuchMethodException {
		String line = linesFor("high", readOf("a\nb\rc\u2028d\u202ee\u001b[2K")).get(0);
		assertEquals(true, line.endsWith("refused a\\nb\\u000dc\\u2028d\\u202ee\\u001b[2K"), line);
		assertEquals(true, linesFor("high", readOf("x".repeat(100_000))).get(0).length() < 4_200);
	}
}
