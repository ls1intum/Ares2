package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks that no instrumentation advice class can be created: each one only
 * holds a static entry point, and its hidden constructor refuses with a
 * localised error.
 */
class JavaInstrumentationAdviceInstantiationTest {

	/** Message key the hidden constructors use. */
	private static final String REFUSAL_KEY = "security.instrumentation.utility.initialization";

	/**
	 * Runs the hidden constructor of one advice class and expects the localised
	 * refusal naming that class.
	 *
	 * @param advice the advice class
	 * @throws ReflectiveOperationException if the class has no constructor without
	 *                                      parameters
	 */
	@ParameterizedTest
	@ValueSource(classes = { JavaInstrumentationCreatePathMethodAdvice.class,
			JavaInstrumentationReadPathMethodAdvice.class, JavaInstrumentationOpenWithOptionSetMethodAdvice.class,
			JavaInstrumentationOverwritePathMethodAdvice.class, JavaInstrumentationDeletePathMethodAdvice.class,
			JavaInstrumentationExecutePathMethodAdvice.class, JavaInstrumentationCreateThreadMethodAdvice.class,
			JavaInstrumentationExecuteCommandMethodAdvice.class, JavaInstrumentationConnectNetworkMethodAdvice.class,
			JavaInstrumentationSendNetworkMethodAdvice.class, JavaInstrumentationReceiveNetworkMethodAdvice.class,
			JavaInstrumentationLoadLibraryMethodAdvice.class, JavaInstrumentationCreatePathConstructorAdvice.class,
			JavaInstrumentationReadPathConstructorAdvice.class, JavaInstrumentationOverwritePathConstructorAdvice.class,
			JavaInstrumentationDeletePathConstructorAdvice.class, JavaInstrumentationExecutePathConstructorAdvice.class,
			JavaInstrumentationCreateThreadConstructorAdvice.class,
			JavaInstrumentationExecuteCommandConstructorAdvice.class,
			JavaInstrumentationAcceptNetworkMethodAdvice.class, JavaInstrumentationChooseProxyMethodAdvice.class,
			JavaInstrumentationFinishWorkerMethodAdvice.class, JavaInstrumentationLoadImageMethodAdvice.class,
			JavaInstrumentationConnectNetworkConstructorAdvice.class,
			JavaInstrumentationSendNetworkConstructorAdvice.class,
			JavaInstrumentationReceiveNetworkConstructorAdvice.class, JavaInstrumentationThreadSystemCallSite.class,
			JavaInstrumentationArchiveCallSite.class })
	void hiddenConstructorRefuses(Class<?> advice) throws ReflectiveOperationException {
		Constructor<?> hidden = advice.getDeclaredConstructor();
		hidden.setAccessible(true);
		InvocationTargetException wrapper = assertThrows(InvocationTargetException.class, hidden::newInstance);
		assertThat(wrapper.getCause()).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized(REFUSAL_KEY, advice.getSimpleName()))
				.hasMessageContaining(advice.getSimpleName());
	}

	/**
	 * Runs the hidden constructor of one toolbox. Each toolbox extends the shared
	 * base, whose own constructor refuses first, so the refusal names the base.
	 *
	 * @param toolbox the toolbox class
	 * @throws ReflectiveOperationException if the class has no constructor without
	 *                                      parameters
	 */
	@ParameterizedTest
	@ValueSource(classes = { JavaInstrumentationAdviceFileSystemToolbox.class,
			JavaInstrumentationAdviceNetworkSystemToolbox.class, JavaInstrumentationAdviceCommandSystemToolbox.class,
			JavaInstrumentationAdviceThreadSystemToolbox.class })
	void aToolboxIsRefusedByItsBase(Class<?> toolbox) throws ReflectiveOperationException {
		Constructor<?> hidden = toolbox.getDeclaredConstructor();
		hidden.setAccessible(true);
		InvocationTargetException wrapper = assertThrows(InvocationTargetException.class, hidden::newInstance);
		assertThat(wrapper.getCause()).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized(REFUSAL_KEY, "JavaInstrumentationAdviceAbstractToolbox"));
	}
}
