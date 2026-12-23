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

	/** The key of the threads alive before the last test instance was built. */
	private static final String INSTANCE_KEY = "threads-before-instance"; //$NON-NLS-1$

	@Override
	public <T> T interceptGenericInvocation(Invocation<T> invocation, ExtensionContext extensionContext,
			Optional<ReflectiveInvocationContext<?>> invocationContext) throws Throwable {
		return performTimeoutExecution(invocation::proceed, JupiterContext.of(extensionContext),
				threadsBefore(extensionContext));
	}

	/**
	 * Notes the threads before a test instance is built, so one its constructor
	 * starts belongs to the test that follows.
	 */
	@Override
	public <T> T interceptTestClassConstructor(Invocation<T> invocation,
			ReflectiveInvocationContext<Constructor<T>> invocationContext, ExtensionContext extensionContext)
			throws Throwable {
		LiveThreads before = LiveThreads.now();
		extensionContext.getStore(NAMESPACE).put(INSTANCE_KEY, before);
		return performTimeoutExecution(invocation::proceed, JupiterContext.of(extensionContext), before);
	}

	/**
	 * The threads alive before the test of a context: before its instance was
	 * built, or else before its first setup method.
	 *
	 * @param extensionContext the context of the test
	 * @return those threads
	 */
	private static LiveThreads threadsBefore(ExtensionContext extensionContext) {
		return extensionContext.getStore(NAMESPACE).getOrComputeIfAbsent(extensionContext.getUniqueId(), test -> {
			LiveThreads beforeInstance = extensionContext.getStore(NAMESPACE).get(INSTANCE_KEY, LiveThreads.class);
			return beforeInstance != null ? beforeInstance : LiveThreads.now();
		}, LiveThreads.class);
	}
}
