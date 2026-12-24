package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;

import de.tum.cit.ase.ares.api.context.TestType;

/**
 * Checks how the JUnit test context is read: a value missing in the innermost
 * context is taken from the closest outer context that has it.
 */
class JupiterContextTest {

	/** Holds the test method the outer context points at. */
	static class Fixtures {
		/** A hidden test, only read through reflection. */
		@HiddenTest
		void hidden() {
		}
	}

	/** Values missing in the inner context come from the outer one. */
	@Test
	void missingValuesComeFromTheOuterContext() throws NoSuchMethodException {
		Method method = Fixtures.class.getDeclaredMethod("hidden");
		Object instance = new Fixtures();
		ExtensionContext outer = mock(ExtensionContext.class);
		when(outer.getTestMethod()).thenReturn(Optional.of(method));
		when(outer.getTestClass()).thenReturn(Optional.of(Fixtures.class));
		when(outer.getTestInstance()).thenReturn(Optional.of(instance));
		when(outer.getElement()).thenReturn(Optional.<AnnotatedElement>of(method));
		when(outer.getParent()).thenReturn(Optional.empty());
		ExtensionContext inner = mock(ExtensionContext.class);
		when(inner.getParent()).thenReturn(Optional.of(outer));
		when(inner.getDisplayName()).thenReturn("inner name");

		JupiterContext context = JupiterContext.of(inner);

		assertEquals(Optional.of(method), context.testMethod());
		assertEquals(Optional.of(Fixtures.class), context.testClass());
		assertEquals(Optional.of(instance), context.testInstance());
		assertEquals(Optional.of(method), context.annotatedElement());
		assertEquals(Optional.of("inner name"), context.displayName());
		assertEquals(Optional.of(TestType.HIDDEN), context.findTestType());
		assertSame(inner, context.getExtensionContext());
	}

	/** A value that no context has stays missing. */
	@Test
	void valueNoContextHasStaysMissing() {
		ExtensionContext only = mock(ExtensionContext.class);
		when(only.getParent()).thenReturn(Optional.empty());

		JupiterContext context = JupiterContext.of(only);

		assertEquals(Optional.empty(), context.testInstance());
		assertEquals(Optional.empty(), context.annotatedElement());
		assertEquals(Optional.empty(), context.findTestType());
	}
}
