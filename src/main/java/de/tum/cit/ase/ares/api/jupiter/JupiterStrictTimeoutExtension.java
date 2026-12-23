package de.tum.cit.ase.ares.api.jupiter;

import static de.tum.cit.ase.ares.api.internal.TimeoutUtils.performTimeoutExecution;

import java.lang.reflect.Constructor;
import java.time.Duration;
import java.util.Optional;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.extension.*;

import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.internal.AbandonedRun;
import de.tum.cit.ase.ares.api.internal.LiveThreads;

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
public class JupiterStrictTimeoutExtension implements UnifiedInvocationInterceptor {

	/** Where the threads alive before a test are kept. */
	private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace
			.create(JupiterStrictTimeoutExtension.class);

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

	/**
	 * Runs one phase of a test under a time limit. A thread that appeared since the
	 * last phase ended does not count: JUnit's own {@code @Timeout} starts one
	 * there. It does count if the test had left a thread that still worked.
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
		ExtensionContext.Store store = test.getStore(NAMESPACE);
		String endKey = END_OF_THE_PHASE_KEY + test.getUniqueId();
		LiveThreads before = store.getOrComputeIfAbsent(test.getUniqueId(), first -> LiveThreads.now(),
				LiveThreads.class);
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
}
