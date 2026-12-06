package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.DynamicTestInvocationContext;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor.Invocation;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;

/**
 * Checks that every kind of JUnit call is handed to the one shared method with
 * the call, its context and the details of the call, and that a result comes
 * back unchanged.
 */
class UnifiedInvocationInterceptorTest {

	/** Records what the shared method was given and runs the call. */
	static final class Recording implements UnifiedInvocationInterceptor {

		/** The call the shared method was given last. */
		private Invocation<?> invocation;

		/** The context the shared method was given last. */
		private ExtensionContext extensionContext;

		/** The call details the shared method was given last. */
		private Optional<ReflectiveInvocationContext<?>> invocationContext;

		/**
		 * Records its arguments and runs the call.
		 *
		 * @param <T>               the result type
		 * @param invocation        the call
		 * @param extensionContext  the context
		 * @param invocationContext the details of the call
		 * @return the result of the call
		 * @throws Throwable what the call throws
		 */
		@Override
		public <T> T interceptGenericInvocation(Invocation<T> invocation, ExtensionContext extensionContext,
				Optional<ReflectiveInvocationContext<?>> invocationContext) throws Throwable {
			this.invocation = invocation;
			this.extensionContext = extensionContext;
			this.invocationContext = invocationContext;
			return invocation.proceed();
		}
	}

	/** The interceptor under test. */
	private final Recording recording = new Recording();

	/** The context handed to every call. */
	private final ExtensionContext extensionContext = mock(ExtensionContext.class);

	/** Building the test instance hands back the new instance. */
	@Test
	@SuppressWarnings("unchecked")
	void constructorCallGivesItsResult() throws Throwable {
		ReflectiveInvocationContext<Constructor<Object>> details = mock(ReflectiveInvocationContext.class);
		Invocation<Object> call = () -> "instance";

		assertEquals("instance", recording.interceptTestClassConstructor(call, details, extensionContext));
		assertRecorded(call, details);
	}

	/** A test factory hands back what it built. */
	@Test
	@SuppressWarnings("unchecked")
	void testFactoryCallGivesItsResult() throws Throwable {
		ReflectiveInvocationContext<Method> details = mock(ReflectiveInvocationContext.class);
		Invocation<Object> call = () -> "dynamic tests";

		assertEquals("dynamic tests", recording.interceptTestFactoryMethod(call, details, extensionContext));
		assertRecorded(call, details);
	}

	/** A JUnit call without a result, as the interceptor receives it. */
	@FunctionalInterface
	interface CallWithoutResult {
		/**
		 * Hands a call over to the interceptor.
		 *
		 * @param call             the call
		 * @param details          the details of the call
		 * @param extensionContext the context
		 * @throws Throwable what the interceptor throws
		 */
		void intercept(Invocation<Void> call, ReflectiveInvocationContext<Method> details,
				ExtensionContext extensionContext) throws Throwable;
	}

	/** Every method call without a result is handed over with its details. */
	@Test
	void callsWithoutResultAreHandedOver() throws Throwable {
		assertHandedOver(recording::interceptBeforeAllMethod);
		assertHandedOver(recording::interceptBeforeEachMethod);
		assertHandedOver(recording::interceptTestMethod);
		assertHandedOver(recording::interceptTestTemplateMethod);
		assertHandedOver(recording::interceptAfterEachMethod);
		assertHandedOver(recording::interceptAfterAllMethod);
	}

	/**
	 * Forgets what the interceptor recorded, hands it a new call with new details,
	 * and checks that exactly these reached the shared method and the call ran.
	 *
	 * @param kind the kind of call
	 * @throws Throwable what the interceptor throws
	 */
	@SuppressWarnings("unchecked")
	private void assertHandedOver(CallWithoutResult kind) throws Throwable {
		ReflectiveInvocationContext<Method> details = mock(ReflectiveInvocationContext.class);
		AtomicBoolean ran = new AtomicBoolean();
		Invocation<Void> call = () -> {
			ran.set(true);
			return null;
		};
		recording.invocation = null;
		recording.extensionContext = null;
		recording.invocationContext = null;

		kind.intercept(call, details, extensionContext);

		assertTrue(ran.get());
		assertRecorded(call, details);
	}

	/** A dynamic test has no call details. */
	@Test
	void dynamicTestHasNoDetails() throws Throwable {
		Invocation<Void> call = () -> null;

		recording.interceptDynamicTest(call, mock(DynamicTestInvocationContext.class), extensionContext);

		assertSame(call, recording.invocation);
		assertSame(extensionContext, recording.extensionContext);
		assertEquals(Optional.empty(), recording.invocationContext);
	}

	/**
	 * Checks that the shared method got this call, the shared context and these
	 * details.
	 *
	 * @param call    the call
	 * @param details the details of the call
	 */
	private void assertRecorded(Invocation<?> call, ReflectiveInvocationContext<?> details) {
		assertSame(call, recording.invocation);
		assertSame(extensionContext, recording.extensionContext);
		assertSame(details, recording.invocationContext.orElseThrow());
	}
}
