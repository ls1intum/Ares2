package de.tum.cit.ase.ares.api.jupiter;

import static de.tum.cit.ase.ares.api.internal.TimeoutUtils.performTimeoutExecution;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Optional;
import java.util.stream.Stream;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.extension.*;

import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.internal.AbandonedRun;
import de.tum.cit.ase.ares.api.internal.CallerTimeLimit;
import de.tum.cit.ase.ares.api.internal.LiveThreads;
import de.tum.cit.ase.ares.api.internal.TimeoutUtils;

/**
 * This class manages the {@link StrictTimeout} annotation and how it is
 * processed, similar to
 * {@link Assertions#assertTimeoutPreemptively(Duration, org.junit.jupiter.api.function.ThrowingSupplier)}
 * <p>
 * Use <code>@ExtendWith(JupiterStrictTimeoutExtension.class)</code> only on
 * test methods or classes that are not marked {@link Public} or {@link Hidden}
 * to use {@link StrictTimeout}. <b>Doing otherwise will break the tests
 * completely because the extension will get registered and executed twice!</b>
 *
 * @author Christian Femers
 */
@API(status = Status.MAINTAINED)
public class JupiterStrictTimeoutExtension implements UnifiedInvocationInterceptor, ExecutionCondition,
		TestTemplateInvocationContextProvider, ClassTemplateInvocationContextProvider, AfterEachCallback,
		BeforeClassTemplateInvocationCallback, AfterClassTemplateInvocationCallback {

	/** Where the threads alive before a test are kept. */
	private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace
			.create(JupiterStrictTimeoutExtension.class);

	/**
	 * The key of the limit for what JUnit runs between a template's invocations.
	 */
	private static final String BETWEEN_INVOCATIONS_KEY = "between-invocations"; //$NON-NLS-1$

	/** The key of what starts that limit again after an invocation. */
	private static final String AFTER_THE_INVOCATION_KEY = "after-the-invocation"; //$NON-NLS-1$

	/** Starts the key of the threads alive when a phase of a test ended. */
	private static final String END_OF_THE_PHASE_KEY = "end-of-the-phase-of-"; //$NON-NLS-1$

	/**
	 * Gives the constructor the context of the test it serves, so a thread it
	 * starts belongs to that test.
	 */
	@Override
	public ExtensionContextScope getTestInstantiationExtensionContextScope(ExtensionContext rootContext) {
		return ExtensionContextScope.TEST_METHOD;
	}

	@Override
	public <T> T interceptGenericInvocation(Invocation<T> invocation, ExtensionContext extensionContext,
			Optional<ReflectiveInvocationContext<?>> invocationContext) throws Throwable {
		return timed(invocation, extensionContext, extensionContext);
	}

	/** Gives the constructor of a class the time limit of that class. */
	@Override
	public <T> T interceptTestClassConstructor(Invocation<T> invocation,
			ReflectiveInvocationContext<Constructor<T>> invocationContext, ExtensionContext extensionContext)
			throws Throwable {
		return timed(invocation, extensionContext,
				contextOf(invocationContext.getExecutable().getDeclaringClass(), extensionContext));
	}

	/** Limits each step of reading the tests of a factory, too. */
	@Override
	public <T> T interceptTestFactoryMethod(Invocation<T> invocation,
			ReflectiveInvocationContext<Method> invocationContext, ExtensionContext extensionContext) throws Throwable {
		T tests = timed(invocation, extensionContext, extensionContext);
		if (TimeoutUtils.findTimeout(JupiterContext.of(extensionContext)).isEmpty()) {
			return tests;
		}
		return TimedFactoryTests.of(tests, new TimedFactoryTests.Timer() {
			@Override
			public <V> V run(Invocation<V> step) throws Throwable {
				return timed(step, extensionContext, extensionContext);
			}
		});
	}

	/**
	 * Limits what JUnit runs for a template test before its first invocation, such
	 * as an argument source.
	 *
	 * @return {@code false}, as Ares provides no invocations
	 */
	@Override
	public boolean supportsTestTemplate(ExtensionContext extensionContext) {
		limitBetweenInvocations(extensionContext);
		return false;
	}

	/** Never called, as {@link #supportsTestTemplate} supports no template. */
	@Override
	public Stream<TestTemplateInvocationContext> provideTestTemplateInvocationContexts(
			ExtensionContext extensionContext) {
		return Stream.empty();
	}

	/**
	 * Limits what JUnit runs for a template class, as {@link #supportsTestTemplate}
	 * does for a template test.
	 *
	 * @return {@code false}, as Ares provides no invocations
	 */
	@Override
	public boolean supportsClassTemplate(ExtensionContext extensionContext) {
		limitBetweenInvocations(extensionContext);
		return false;
	}

	/** Never called, as {@link #supportsClassTemplate} supports no template. */
	@Override
	public Stream<ClassTemplateInvocationContext> provideClassTemplateInvocationContexts(
			ExtensionContext extensionContext) {
		return Stream.empty();
	}

	/**
	 * Ends the limit when an invocation of a template test starts, whose phases
	 * have their own, and starts it again once JUnit has left the invocation. It
	 * never disables a test.
	 */
	@Override
	public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext extensionContext) {
		if (isInvocation(extensionContext)) {
			betweenInvocations(extensionContext).ifPresent(limit -> {
				limit.end();
				extensionContext.getStore(NAMESPACE).put(AFTER_THE_INVOCATION_KEY, (AutoCloseable) limit::begin);
			});
		}
		return ConditionEvaluationResult.enabled("Ares limits what JUnit runs between the invocations"); //$NON-NLS-1$
	}

	/** Starts the limit before JUnit closes the arguments of an invocation. */
	@Override
	public void afterEach(ExtensionContext extensionContext) {
		if (isInvocation(extensionContext)) {
			betweenInvocations(extensionContext).ifPresent(BetweenInvocations::begin);
		}
	}

	/** Ends the limit when an invocation of a template class starts. */
	@Override
	public void beforeClassTemplateInvocation(ExtensionContext extensionContext) {
		betweenInvocations(extensionContext).ifPresent(BetweenInvocations::end);
	}

	/** Starts the limit again when an invocation of a template class is over. */
	@Override
	public void afterClassTemplateInvocation(ExtensionContext extensionContext) {
		betweenInvocations(extensionContext).ifPresent(BetweenInvocations::begin);
	}

	/**
	 * Starts the limit for a template and ends it when the template closes. A build
	 * plugin that switched Ares off leaves the template without a limit.
	 *
	 * @param template the context of the template test or class
	 */
	private static void limitBetweenInvocations(ExtensionContext template) {
		if (AresAutoInjectionSettings.of(template).switchedOff()) {
			return;
		}
		BetweenInvocations limit = new BetweenInvocations(template);
		template.getStore(NAMESPACE).put(BETWEEN_INVOCATIONS_KEY, limit);
		limit.begin();
	}

	/**
	 * Tells whether Ares limits what JUnit runs between the invocations of the
	 * innermost template around a context, so a test can check that a build plugin
	 * which switched Ares off leaves none.
	 *
	 * @param extensionContext the context
	 * @return whether there is such a limit
	 */
	static boolean limitsBetweenInvocations(ExtensionContext extensionContext) {
		return betweenInvocations(extensionContext).isPresent();
	}

	/**
	 * Finds the limit of the innermost template around a context.
	 *
	 * @param extensionContext the context
	 * @return the limit, if there is a template
	 */
	private static Optional<BetweenInvocations> betweenInvocations(ExtensionContext extensionContext) {
		return Optional.ofNullable(
				extensionContext.getStore(NAMESPACE).get(BETWEEN_INVOCATIONS_KEY, BetweenInvocations.class));
	}

	/**
	 * Tells whether a context is that of one invocation of a template test.
	 *
	 * @param extensionContext the context
	 * @return whether it is
	 */
	private static boolean isInvocation(ExtensionContext extensionContext) {
		return extensionContext.getTestMethod().isPresent()
				&& extensionContext.getParent().flatMap(ExtensionContext::getTestMethod).isPresent();
	}

	/**
	 * Runs one phase of a test under a time limit. A thread that appeared since the
	 * last phase ended does not count: JUnit's own {@code @Timeout} starts one
	 * there. It does count if the test had left a thread that still worked. A build
	 * plugin that switched Ares off runs the phase without a limit.
	 *
	 * @param <T>        the type the phase returns
	 * @param invocation the phase
	 * @param test       the context of the test
	 * @param limited    the context whose time limit applies
	 * @return whatever the phase returned
	 * @throws Throwable whatever the phase threw
	 */
	private static <T> T timed(Invocation<T> invocation, ExtensionContext test, ExtensionContext limited)
			throws Throwable {
		if (AresAutoInjectionSettings.of(test).switchedOff()) {
			return invocation.proceed();
		}
		ExtensionContext.Store store = test.getStore(NAMESPACE);
		String endKey = END_OF_THE_PHASE_KEY + test.getUniqueId();
		LiveThreads before = store.computeIfAbsent(test.getUniqueId(), first -> LiveThreads.now(), LiveThreads.class);
		LiveThreads endOfThePhase = store.get(endKey, LiveThreads.class);
		if (endOfThePhase != null) {
			before.addThoseStartedSince(endOfThePhase);
		}
		try {
			return performTimeoutExecution(invocation::proceed, JupiterContext.of(limited), before);
		} finally {
			store.put(endKey, AbandonedRun.endOfAPhase(before).orElse(null));
		}
	}

	/**
	 * Finds the context of a class around the context of a test.
	 *
	 * @param testClass the class
	 * @param test      the context of the test
	 * @return the context of the class, or that of the test if there is none
	 */
	private static ExtensionContext contextOf(Class<?> testClass, ExtensionContext test) {
		Optional<ExtensionContext> context = Optional.of(test);
		while (context.isPresent()) {
			if (context.get().getTestMethod().isEmpty()
					&& context.get().getTestClass().filter(testClass::equals).isPresent()) {
				return context.get();
			}
			context = context.get().getParent();
		}
		return test;
	}

	/**
	 * Limits what JUnit runs on its own thread between the invocations of one
	 * template. Each stretch gets the time limit afresh. JUnit closes it with the
	 * template, which then fails if a stretch took too long.
	 */
	private static final class BetweenInvocations implements AutoCloseable {

		/** The context of the template. */
		private final ExtensionContext template;

		/** The limit of the current stretch, or empty during an invocation. */
		private Optional<CallerTimeLimit> stretch = Optional.empty();

		/** Whether a stretch took too long. */
		private boolean expired = false;

		/**
		 * Creates it without a running limit.
		 *
		 * @param template the context of the template
		 */
		private BetweenInvocations(ExtensionContext template) {
			this.template = template;
		}

		/** Starts a new stretch. */
		private void begin() {
			end();
			stretch = TimeoutUtils.limitCaller(JupiterContext.of(template));
		}

		/** Ends the current stretch, if any. */
		private void end() {
			expired |= stretch.map(CallerTimeLimit::end).orElse(false);
			stretch = Optional.empty();
		}

		@Override
		public void close() throws Exception {
			end();
			if (!expired) {
				return;
			}
			RuntimeException failure = TimeoutUtils.callerTimeoutFailure(JupiterContext.of(template));
			Throwable reported = template.getTestMethod().isPresent()
					? JupiterTestGuard.invocationFailure(template, failure)
					: JupiterTestGuard.initialiserFailure(template, failure);
			if (reported instanceof Error error) {
				throw error;
			}
			throw (Exception) reported;
		}
	}
}
