package de.tum.cit.ase.ares.testutilities;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.util.Optional;

import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * Mocked JUnit extension contexts for one test method, for tests that look up
 * the annotations around a test without running it.
 */
public final class MockContexts {

	/** Not to be created. */
	private MockContexts() {
	}

	/**
	 * A mocked context of one declared test method, without a parent or an
	 * instance.
	 *
	 * @param testClass  the class declaring the method.
	 * @param methodName the method's name.
	 * @return the context.
	 * @throws NoSuchMethodException if the class declares no such method.
	 */
	public static ExtensionContext forMethod(Class<?> testClass, String methodName) throws NoSuchMethodException {
		Method method = testClass.getDeclaredMethod(methodName);
		ExtensionContext context = mock(ExtensionContext.class);
		when(context.getTestMethod()).thenReturn(Optional.of(method));
		when(context.getTestClass()).thenReturn(Optional.of(testClass));
		when(context.getElement()).thenReturn(Optional.<AnnotatedElement>of(method));
		when(context.getParent()).thenReturn(Optional.empty());
		when(context.getTestInstance()).thenReturn(Optional.empty());
		return context;
	}
}
