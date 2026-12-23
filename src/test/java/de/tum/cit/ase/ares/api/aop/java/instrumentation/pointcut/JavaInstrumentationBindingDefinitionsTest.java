package de.tum.cit.ase.ares.api.aop.java.instrumentation.pointcut;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.security.ProtectionDomain;
import java.util.stream.Stream;

import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import net.bytebuddy.asm.AsmVisitorWrapper;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.dynamic.DynamicType;
import net.bytebuddy.utility.JavaModule;

/**
 * Checks that every binding hands a method visitor wrapper to the class
 * builder, returns the builder that results, and turns a builder failure into a
 * security error. The builder is a stand-in, so nothing is said here about
 * which methods a binding selects.
 */
class JavaInstrumentationBindingDefinitionsTest {

	/** The class the bindings are asked about; no pointcut map lists it. */
	private static final TypeDescription TYPE = TypeDescription.ForLoadedType.of(Object.class);

	/** Calls one binding method. */
	@FunctionalInterface
	private interface Binding {

		/**
		 * Applies the binding.
		 *
		 * @param builder          the class builder
		 * @param typeDescription  the class being built
		 * @param classLoader      the loader of that class
		 * @param module           the module of that class
		 * @param protectionDomain the protection domain of that class
		 * @return the builder after the binding was applied
		 */
		DynamicType.Builder<?> apply(DynamicType.Builder<?> builder, TypeDescription typeDescription,
				ClassLoader classLoader, JavaModule module, ProtectionDomain protectionDomain);
	}

	/**
	 * Lists all binding methods.
	 *
	 * @return one named row per binding
	 */
	static Stream<Named<Binding>> bindings() {
		return Stream.of(
				Named.of("create path method",
						(Binding) JavaInstrumentationBindingDefinitions::createCreatePathMethodBinding),
				Named.of("create path constructor",
						(Binding) JavaInstrumentationBindingDefinitions::createCreatePathConstructorBinding),
				Named.of("read path method",
						(Binding) JavaInstrumentationBindingDefinitions::createReadPathMethodBinding),
				Named.of("read path constructor",
						(Binding) JavaInstrumentationBindingDefinitions::createReadPathConstructorBinding),
				Named.of("overwrite path method",
						(Binding) JavaInstrumentationBindingDefinitions::createOverwritePathMethodBinding),
				Named.of("overwrite path constructor",
						(Binding) JavaInstrumentationBindingDefinitions::createOverwritePathConstructorBinding),
				Named.of("execute path method",
						(Binding) JavaInstrumentationBindingDefinitions::createExecutePathMethodBinding),
				Named.of("execute path constructor",
						(Binding) JavaInstrumentationBindingDefinitions::createExecutePathConstructorBinding),
				Named.of("load library",
						(Binding) JavaInstrumentationBindingDefinitions::createLoadLibrary0MethodBinding),
				Named.of("delete path method",
						(Binding) JavaInstrumentationBindingDefinitions::createDeletePathMethodBinding),
				Named.of("delete path constructor",
						(Binding) JavaInstrumentationBindingDefinitions::createDeletePathConstructorBinding),
				Named.of("create thread method",
						(Binding) JavaInstrumentationBindingDefinitions::createCreateThreadMethodBinding),
				Named.of("create thread constructor",
						(Binding) JavaInstrumentationBindingDefinitions::createCreateThreadConstructorBinding),
				Named.of("execute command method",
						(Binding) JavaInstrumentationBindingDefinitions::createExecuteCommandMethodBinding),
				Named.of("execute command constructor",
						(Binding) JavaInstrumentationBindingDefinitions::createExecuteCommandConstructorBinding),
				Named.of("connect network method",
						(Binding) JavaInstrumentationBindingDefinitions::createConnectNetworkMethodBinding),
				Named.of("connect network constructor",
						(Binding) JavaInstrumentationBindingDefinitions::createConnectNetworkConstructorBinding),
				Named.of("send network method",
						(Binding) JavaInstrumentationBindingDefinitions::createSendNetworkMethodBinding),
				Named.of("send network constructor",
						(Binding) JavaInstrumentationBindingDefinitions::createSendNetworkConstructorBinding),
				Named.of("receive network method",
						(Binding) JavaInstrumentationBindingDefinitions::createReceiveNetworkMethodBinding),
				Named.of("receive network constructor",
						(Binding) JavaInstrumentationBindingDefinitions::createReceiveNetworkConstructorBinding));
	}

	/**
	 * A binding hands one method visitor wrapper, which carries its advice, to the
	 * builder and returns exactly the builder that call gave back.
	 *
	 * @param binding the binding under test
	 */
	@ParameterizedTest
	@MethodSource("bindings")
	void returnsTheBuilderTheVisitReturned(Binding binding) {
		DynamicType.Builder<?> builder = mock(DynamicType.Builder.class);
		DynamicType.Builder<?> visited = mock(DynamicType.Builder.class);
		doReturn(visited).when(builder).visit(any());
		assertThat(binding.apply(builder, TYPE, getClass().getClassLoader(), null, null)).isSameAs(visited);
		verify(builder).visit(any(AsmVisitorWrapper.ForDeclaredMethods.class));
	}

	/**
	 * A builder failure while binding is turned into a security error that keeps
	 * the original failure as its root cause.
	 *
	 * @param binding the binding under test
	 */
	@ParameterizedTest
	@MethodSource("bindings")
	void wrapsAFailingVisitInASecurityError(Binding binding) {
		DynamicType.Builder<?> builder = mock(DynamicType.Builder.class);
		IllegalStateException failure = new IllegalStateException("builder failed");
		doThrow(failure).when(builder).visit(any());
		assertThatThrownBy(() -> binding.apply(builder, TYPE, getClass().getClassLoader(), null, null))
				.isInstanceOf(SecurityException.class).rootCause().isSameAs(failure);
	}
}
