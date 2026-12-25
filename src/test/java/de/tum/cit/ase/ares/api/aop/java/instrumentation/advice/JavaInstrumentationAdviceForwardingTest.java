package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import java.lang.reflect.InaccessibleObjectException;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.MockedStatic.Verification;

import de.tum.cit.ase.ares.testutilities.NameOrderFixture;

/**
 * Checks that every instrumentation advice calls the right toolbox check with
 * the expected arguments, and lets that check's refusal through. The toolboxes
 * are mocked, so no security decision is made here; only the hand-over is
 * checked.
 */
class JavaInstrumentationAdviceForwardingTest {

	/** Name of the intercepted class, as the advice receives it. */
	private static final String TYPE = "example.student.Intercepted";

	/** Name of the intercepted method, as the advice receives it. */
	private static final String METHOD = "intercepted";

	/** Signature of the intercepted method, as the advice receives it. */
	private static final String SIGNATURE = "(java.lang.String)";

	/** Descriptor of the intercepted method, for the advices that receive one. */
	private static final String DESCRIPTOR = "(Ljava/lang/String;)V";

	/** Name a constructor advice reports as the method name. */
	private static final String CONSTRUCTOR = "<init>";

	/** Arguments of the intercepted call. */
	private static final Object[] PARAMETERS = { "first", "second" };

	/** Object whose fields a method advice reads. */
	private static final Fixture FIXTURE = new Fixture("value of a private field");

	/**
	 * A receiver with a private field, which an advice can only read after making
	 * it accessible, and a static field, which an advice must skip.
	 *
	 * @param secret the value of the private field
	 */
	private record Fixture(String secret) {

		/** A static value that must not appear among the read field values. */
		static final String STATIC_SENTINEL = "value of a static field";
	}

	/** Calls a method advice's entry point. */
	@FunctionalInterface
	private interface MethodAdviceCall {

		/**
		 * Enters the advice.
		 *
		 * @param type       intercepted class name
		 * @param method     intercepted method name
		 * @param signature  intercepted method signature
		 * @param instance   receiver of the intercepted call, or null
		 * @param parameters arguments of the intercepted call
		 */
		void enter(String type, String method, String signature, Object instance, Object[] parameters);
	}

	/** Calls a constructor advice's entry point. */
	@FunctionalInterface
	private interface ConstructorAdviceCall {

		/**
		 * Enters the advice.
		 *
		 * @param type       intercepted class name
		 * @param parameters arguments of the intercepted constructor
		 */
		void enter(String type, Object[] parameters);
	}

	/** Calls a toolbox check with its seven arguments in order, unchanged. */
	@FunctionalInterface
	private interface ToolboxCall {

		/**
		 * Calls the check.
		 *
		 * @param first      first argument
		 * @param second     second argument
		 * @param third      third argument
		 * @param fourth     fourth argument
		 * @param attributes field values of the receiver
		 * @param parameters arguments of the intercepted call
		 * @param instance   receiver of the intercepted call, or null
		 */
		void check(String first, String second, String third, String fourth, Object[] attributes, Object[] parameters,
				Object instance);
	}

	/**
	 * One method advice and the toolbox check it must call.
	 *
	 * @param toolbox the toolbox class to mock
	 * @param advice  calls the advice
	 * @param check   calls the expected toolbox check
	 * @param leading the four string arguments the check must receive first
	 */
	private record MethodAdvice(Class<?> toolbox, MethodAdviceCall advice, ToolboxCall check, List<String> leading) {
	}

	/**
	 * One constructor advice and the toolbox check it must call.
	 *
	 * @param toolbox the toolbox class to mock
	 * @param advice  calls the advice
	 * @param check   calls the expected toolbox check
	 * @param action  the action word the check must receive
	 */
	private record ConstructorAdvice(Class<?> toolbox, ConstructorAdviceCall advice, ToolboxCall check, String action) {
	}

	/**
	 * Lists the method advices that read the receiver's fields.
	 *
	 * @return one named row per advice
	 */
	static Stream<Named<MethodAdvice>> methodAdvices() {
		return Stream.of(
				Named.of("create path", new MethodAdvice(JavaInstrumentationAdviceFileSystemToolbox.class,
						(type, method, signature, instance, arguments) -> JavaInstrumentationCreatePathMethodAdvice
								.onEnter(type, method, signature, instance, null, arguments),
						JavaInstrumentationAdviceFileSystemToolbox::checkAndHoldTheTarget,
						List.of("create", TYPE, METHOD, SIGNATURE))),
				Named.of("read path",
						new MethodAdvice(JavaInstrumentationAdviceFileSystemToolbox.class,
								JavaInstrumentationReadPathMethodAdvice::onEnter,
								JavaInstrumentationAdviceFileSystemToolbox::checkFileSystemInteraction,
								List.of("read", TYPE, METHOD, SIGNATURE))),
				Named.of("overwrite path",
						new MethodAdvice(JavaInstrumentationAdviceFileSystemToolbox.class,
								JavaInstrumentationOverwritePathMethodAdvice::onEnter,
								JavaInstrumentationAdviceFileSystemToolbox::checkFileSystemInteraction,
								List.of("overwrite", TYPE, METHOD, SIGNATURE))),
				Named.of("delete path",
						new MethodAdvice(JavaInstrumentationAdviceFileSystemToolbox.class,
								JavaInstrumentationDeletePathMethodAdvice::onEnter,
								JavaInstrumentationAdviceFileSystemToolbox::checkFileSystemInteraction,
								List.of("delete", TYPE, METHOD, SIGNATURE))),
				Named.of("execute path", new MethodAdvice(JavaInstrumentationAdviceFileSystemToolbox.class,
						(type, method, signature, instance, parameters) -> JavaInstrumentationExecutePathMethodAdvice
								.onEnter(type, method, signature, DESCRIPTOR, instance, parameters),
						JavaInstrumentationAdviceFileSystemToolbox::checkExecuteInteraction,
						List.of(TYPE, METHOD, SIGNATURE, DESCRIPTOR))),
				Named.of("create thread",
						new MethodAdvice(JavaInstrumentationAdviceThreadSystemToolbox.class,
								JavaInstrumentationCreateThreadMethodAdvice::onEnter,
								JavaInstrumentationAdviceThreadSystemToolbox::checkThreadSystemInteractionOpeningScope,
								List.of("create", TYPE, METHOD, SIGNATURE))),
				Named.of("execute command",
						new MethodAdvice(JavaInstrumentationAdviceCommandSystemToolbox.class,
								JavaInstrumentationExecuteCommandMethodAdvice::onEnter,
								JavaInstrumentationAdviceCommandSystemToolbox::checkCommandSystemInteraction,
								List.of("execute", TYPE, METHOD, SIGNATURE))),
				Named.of("connect network",
						new MethodAdvice(JavaInstrumentationAdviceNetworkSystemToolbox.class,
								JavaInstrumentationConnectNetworkMethodAdvice::onEnter,
								JavaInstrumentationAdviceNetworkSystemToolbox::checkNetworkSystemInteraction,
								List.of("connect", TYPE, METHOD, SIGNATURE))),
				Named.of("send network",
						new MethodAdvice(JavaInstrumentationAdviceNetworkSystemToolbox.class,
								JavaInstrumentationSendNetworkMethodAdvice::onEnter,
								JavaInstrumentationAdviceNetworkSystemToolbox::checkNetworkSystemInteraction,
								List.of("send", TYPE, METHOD, SIGNATURE))),
				Named.of("receive network",
						new MethodAdvice(JavaInstrumentationAdviceNetworkSystemToolbox.class,
								JavaInstrumentationReceiveNetworkMethodAdvice::onEnter,
								JavaInstrumentationAdviceNetworkSystemToolbox::checkNetworkSystemInteraction,
								List.of("receive", TYPE, METHOD, SIGNATURE))));
	}

	/**
	 * Lists the constructor advices.
	 *
	 * @return one named row per advice
	 */
	static Stream<Named<ConstructorAdvice>> constructorAdvices() {
		return Stream.of(
				Named.of("create path",
						new ConstructorAdvice(JavaInstrumentationAdviceFileSystemToolbox.class,
								JavaInstrumentationCreatePathConstructorAdvice::onEnter,
								JavaInstrumentationAdviceFileSystemToolbox::checkFileSystemInteraction, "create")),
				Named.of("read path",
						new ConstructorAdvice(JavaInstrumentationAdviceFileSystemToolbox.class,
								JavaInstrumentationReadPathConstructorAdvice::onEnter,
								JavaInstrumentationAdviceFileSystemToolbox::checkFileSystemInteraction, "read")),
				Named.of("overwrite path",
						new ConstructorAdvice(JavaInstrumentationAdviceFileSystemToolbox.class,
								JavaInstrumentationOverwritePathConstructorAdvice::onEnter,
								JavaInstrumentationAdviceFileSystemToolbox::checkFileSystemInteraction, "overwrite")),
				Named.of("delete path",
						new ConstructorAdvice(JavaInstrumentationAdviceFileSystemToolbox.class,
								JavaInstrumentationDeletePathConstructorAdvice::onEnter,
								JavaInstrumentationAdviceFileSystemToolbox::checkFileSystemInteraction, "delete")),
				Named.of("execute path",
						new ConstructorAdvice(JavaInstrumentationAdviceFileSystemToolbox.class,
								JavaInstrumentationExecutePathConstructorAdvice::onEnter,
								JavaInstrumentationAdviceFileSystemToolbox::checkFileSystemInteraction, "execute")),
				Named.of("create thread",
						new ConstructorAdvice(JavaInstrumentationAdviceThreadSystemToolbox.class,
								JavaInstrumentationCreateThreadConstructorAdvice::onEnter,
								JavaInstrumentationAdviceThreadSystemToolbox::checkThreadSystemInteraction, "create")),
				Named.of("execute command", new ConstructorAdvice(JavaInstrumentationAdviceCommandSystemToolbox.class,
						JavaInstrumentationExecuteCommandConstructorAdvice::onEnter,
						JavaInstrumentationAdviceCommandSystemToolbox::checkCommandSystemInteraction, "execute")),
				Named.of("connect network", new ConstructorAdvice(JavaInstrumentationAdviceNetworkSystemToolbox.class,
						JavaInstrumentationConnectNetworkConstructorAdvice::onEnter,
						JavaInstrumentationAdviceNetworkSystemToolbox::checkNetworkSystemInteraction, "connect")),
				Named.of("send network",
						new ConstructorAdvice(JavaInstrumentationAdviceNetworkSystemToolbox.class,
								JavaInstrumentationSendNetworkConstructorAdvice::onEnter,
								JavaInstrumentationAdviceNetworkSystemToolbox::checkNetworkSystemInteraction, "send")),
				Named.of("receive network", new ConstructorAdvice(JavaInstrumentationAdviceNetworkSystemToolbox.class,
						JavaInstrumentationReceiveNetworkConstructorAdvice::onEnter,
						JavaInstrumentationAdviceNetworkSystemToolbox::checkNetworkSystemInteraction, "receive")));
	}

	/**
	 * Enters a method advice with a mocked toolbox, checks that the toolbox was
	 * called exactly once with the expected arguments, and returns the field values
	 * the advice passed on.
	 *
	 * @param row      the advice under test
	 * @param instance the receiver to hand to the advice, or null
	 * @return the field values the toolbox received
	 */
	private static Object[] forwardedAttributes(MethodAdvice row, Object instance) {
		ArgumentCaptor<Object[]> attributes = ArgumentCaptor.forClass(Object[].class);
		List<String> leading = row.leading();
		try (MockedStatic<?> toolbox = mockStatic(row.toolbox())) {
			row.advice().enter(TYPE, METHOD, SIGNATURE, instance, PARAMETERS);
			toolbox.verify(() -> row.check().check(eq(leading.get(0)), eq(leading.get(1)), eq(leading.get(2)),
					eq(leading.get(3)), attributes.capture(), aryEq(PARAMETERS), same(instance)));
			toolbox.verifyNoMoreInteractions();
		}
		return attributes.getValue();
	}

	/**
	 * Makes the mocked toolbox refuse and checks that the advice throws exactly
	 * that refusal, neither swallowing nor replacing it.
	 *
	 * @param toolboxClass the toolbox class to mock
	 * @param anyCall      a call of the check with any arguments, to stub
	 * @param adviceCall   enters the advice
	 */
	private static void assertRefusalPassesThrough(Class<?> toolboxClass, Verification anyCall,
			ThrowingCallable adviceCall) {
		SecurityException refusal = new SecurityException("refused by the mocked toolbox");
		try (MockedStatic<?> toolbox = mockStatic(toolboxClass)) {
			toolbox.when(anyCall).thenThrow(refusal);
			assertThatThrownBy(adviceCall).isSameAs(refusal);
		}
	}

	/**
	 * A method advice passes its leading values (the action, or for execute path
	 * the descriptor), the call's names and arguments, the receiver and the
	 * receiver's private field value to its toolbox, and leaves the values of
	 * static fields out.
	 *
	 * @param row the advice under test
	 */
	@ParameterizedTest
	@MethodSource("methodAdvices")
	void methodAdviceForwardsTheCallAndTheReceiverFields(MethodAdvice row) {
		Object[] attributes = forwardedAttributes(row, FIXTURE);
		assertThat(attributes).hasSize(Fixture.class.getDeclaredFields().length).contains(FIXTURE.secret())
				.doesNotContain(Fixture.STATIC_SENTINEL);
	}

	/**
	 * Lists the method advices whose toolbox keeps one receiver field by its place,
	 * the file and command advices.
	 *
	 * @return one named row per advice
	 */
	static Stream<Named<MethodAdvice>> placeKeepingAdvices() {
		return methodAdvices()
				.filter(row -> row.getPayload().toolbox() == JavaInstrumentationAdviceFileSystemToolbox.class
						|| row.getPayload().toolbox() == JavaInstrumentationAdviceCommandSystemToolbox.class);
	}

	/**
	 * A file or command advice passes the receiver's field values in the order of
	 * the field names, with an empty place for a static field.
	 *
	 * @param row the advice under test
	 */
	@ParameterizedTest
	@MethodSource("placeKeepingAdvices")
	void methodAdviceForwardsTheReceiverFieldsInNameOrder(MethodAdvice row) {
		Object[] attributes = forwardedAttributes(row, new NameOrderFixture("zulu", "alpha"));
		assertThat(attributes).containsExactly(null, "alpha", "zulu");
	}

	/**
	 * A method advice called without a receiver, as for a static method, passes no
	 * field values and no receiver.
	 *
	 * @param row the advice under test
	 */
	@ParameterizedTest
	@MethodSource("methodAdvices")
	void methodAdviceWithoutReceiverForwardsNoFields(MethodAdvice row) {
		assertThat(forwardedAttributes(row, null)).isEmpty();
	}

	/**
	 * A receiver field the advice cannot open does not stop the check: the toolbox
	 * is still called, with no value for that field. {@code java.time} is not
	 * opened to the tests, so the fields of {@link LocalDate} cannot be read.
	 *
	 * @param row the advice under test
	 */
	@ParameterizedTest
	@MethodSource("methodAdvices")
	void methodAdviceStillChecksWhenAFieldCannotBeRead(MethodAdvice row) {
		assertThatThrownBy(() -> LocalDate.class.getDeclaredField("year").setAccessible(true))
				.isInstanceOf(InaccessibleObjectException.class);
		Object[] attributes = forwardedAttributes(row, LocalDate.of(2026, 1, 1));
		assertThat(attributes).hasSize(LocalDate.class.getDeclaredFields().length).containsOnlyNulls();
	}

	/**
	 * A method advice lets its toolbox's refusal through unchanged.
	 *
	 * @param row the advice under test
	 */
	@ParameterizedTest
	@MethodSource("methodAdvices")
	void methodAdvicePassesTheRefusalOn(MethodAdvice row) {
		assertRefusalPassesThrough(row.toolbox(),
				() -> row.check().check(any(), any(), any(), any(), any(), any(), any()),
				() -> row.advice().enter(TYPE, METHOD, SIGNATURE, FIXTURE, PARAMETERS));
	}

	/**
	 * A constructor advice passes the action, the class name, the constructor
	 * marker and the arguments to its toolbox, with no fields and no receiver.
	 *
	 * @param row the advice under test
	 */
	@ParameterizedTest
	@MethodSource("constructorAdvices")
	void constructorAdviceForwardsTheCall(ConstructorAdvice row) {
		try (MockedStatic<?> toolbox = mockStatic(row.toolbox())) {
			row.advice().enter(TYPE, PARAMETERS);
			toolbox.verify(() -> row.check().check(eq(row.action()), eq(TYPE), eq(CONSTRUCTOR), eq(""),
					aryEq(new Object[0]), aryEq(PARAMETERS), isNull()));
			toolbox.verifyNoMoreInteractions();
		}
	}

	/**
	 * A constructor advice lets its toolbox's refusal through unchanged.
	 *
	 * @param row the advice under test
	 */
	@ParameterizedTest
	@MethodSource("constructorAdvices")
	void constructorAdvicePassesTheRefusalOn(ConstructorAdvice row) {
		assertRefusalPassesThrough(row.toolbox(),
				() -> row.check().check(any(), any(), any(), any(), any(), any(), any()),
				() -> row.advice().enter(TYPE, PARAMETERS));
	}

	/**
	 * The library-load advice passes the call's names and descriptor, the
	 * requesting class and the library name to the file toolbox.
	 */
	@Test
	void libraryLoadAdviceForwardsTheCall() {
		try (MockedStatic<JavaInstrumentationAdviceFileSystemToolbox> toolbox = mockStatic(
				JavaInstrumentationAdviceFileSystemToolbox.class)) {
			JavaInstrumentationLoadLibraryMethodAdvice.onEnter(TYPE, METHOD, SIGNATURE, DESCRIPTOR, String.class,
					"library");
			toolbox.verify(() -> JavaInstrumentationAdviceFileSystemToolbox.checkLibraryLoad0(TYPE, METHOD, SIGNATURE,
					DESCRIPTOR, String.class, "library"));
			toolbox.verifyNoMoreInteractions();
		}
	}

	/**
	 * The library-load advice lets the file toolbox's refusal through unchanged.
	 */
	@Test
	void libraryLoadAdvicePassesTheRefusalOn() {
		assertRefusalPassesThrough(JavaInstrumentationAdviceFileSystemToolbox.class,
				() -> JavaInstrumentationAdviceFileSystemToolbox.checkLibraryLoad0(any(), any(), any(), any(), any(),
						any()),
				() -> JavaInstrumentationLoadLibraryMethodAdvice.onEnter(TYPE, METHOD, SIGNATURE, DESCRIPTOR,
						String.class, "library"));
	}
}
