package de.tum.cit.ase.ares.testutilities;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.Optional;

import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Builds stand-ins for the JUnit context of one test method, so a test can hand
 * an extension the method it would run without starting JUnit.
 */
public final class MethodContexts {

	/** Prevents creating instances of this helper. */
	private MethodContexts() {
	}

	/**
	 * Builds a context for a method of a fixture class, without an outer context.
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
		when(context.getDisplayName()).thenReturn(methodName);
		return context;
	}
}
