package de.tum.cit.ase.ares.testutilities;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.function.Function;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.Store;
import org.mockito.invocation.InvocationOnMock;

/**
 * Builds stand-ins for the JUnit context of one test method, so a test can hand
 * an extension the method it would run without starting JUnit.
 */
public final class MethodContexts {

	/** Prevents creating instances of this helper. */
	private MethodContexts() {
	}

	/**
	 * Builds a context for a method of a fixture class, without an outer context,
	 * so it is its own root, as the top context of a JUnit run is.
	 *
	 * @param fixture    the class that declares the method
	 * @param methodName the name of the method, which takes no parameters
	 * @return the context
	 * @throws NoSuchMethodException if there is no such method
	 */
	public static ExtensionContext contextFor(Class<?> fixture, String methodName) throws NoSuchMethodException {
		Method method = fixture.getDeclaredMethod(methodName);
		ExtensionContext context = mock(ExtensionContext.class);
		when(context.getTestMethod()).thenReturn(Optional.of(method));
		when(context.getTestClass()).thenReturn(Optional.of(fixture));
		when(context.getParent()).thenReturn(Optional.empty());
		when(context.getRoot()).thenReturn(context);
		when(context.getDisplayName()).thenReturn(methodName);
		Store store = mock(Store.class);
		when(store.computeIfAbsent(any(), any(), any())).thenAnswer(MethodContexts::computeValue);
		when(context.getStore(any())).thenReturn(store);
		return context;
	}

	/**
	 * Computes a store value afresh, as a store that has none yet would.
	 *
	 * @param call the store call: key, function and value type.
	 * @return the value the function gives for the key
	 */
	@SuppressWarnings("unchecked")
	private static Object computeValue(InvocationOnMock call) {
		return call.<Function<Object, Object>>getArgument(1).apply(call.getArgument(0));
	}
}
