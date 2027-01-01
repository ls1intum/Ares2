package de.tum.cit.ase.ares.api.jupiter;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.Extension;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.Extensions;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.extension.TestInstances;
import org.junit.platform.commons.support.AnnotationSupport;
import org.junit.platform.commons.support.HierarchyTraversalMode;
import org.junit.platform.commons.support.ReflectionSupport;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Finds the Ares extensions a test registers itself, besides those the mark of
 * a build plugin registers. JUnit runs the very same extension class once, but
 * one from a field or a subclass runs a second time, so a test that has one is
 * refused.
 */
final class OwnAresRegistrations {

	/** The extensions the mark registers, in its order. */
	private static final List<Class<? extends Extension>> OF_THE_MARK = List.of(JupiterTestGuard.class,
			JupiterIOExtension.class, JupiterSecurityExtension.class, JupiterStrictTimeoutExtension.class);

	/** Not to be created. */
	private OwnAresRegistrations() {
	}

	/**
	 * Refuses a test class that names an Ares extension in a way that runs it
	 * twice. It judges declared types only and reads no field, since that would run
	 * code of the test class before the run.
	 *
	 * @param testClass the class
	 * @throws SecurityException naming the first such place
	 */
	static void refuseDeclared(Class<?> testClass) {
		withEnclosing(testClass).forEach(type -> {
			refuseSubclasses(type, type.getName());
			for (Method method : ReflectionSupport.findMethods(type, method -> true, HierarchyTraversalMode.TOP_DOWN)) {
				refuseSubclasses(method, type.getName() + "." + method.getName()); //$NON-NLS-1$
				refuseSubclassesOfParameters(method.getParameters(), type.getName() + "." + method.getName()); //$NON-NLS-1$
			}
			Stream.of(type.getDeclaredConstructors())
					.forEach(constructor -> refuseSubclassesOfParameters(constructor.getParameters(), type.getName()));
			for (Field field : ReflectionSupport.findFields(type, field -> true, HierarchyTraversalMode.TOP_DOWN)) {
				refuseSubclasses(field, nameOf(field));
				if (AnnotationSupport.isAnnotated(field, RegisterExtension.class)) {
					refuseType(field.getType(), nameOf(field));
				}
			}
		});
	}

	/**
	 * Refuses a class whose static fields register an Ares extension their declared
	 * type hides, once JUnit has set the class up.
	 *
	 * @param context the context of the class
	 * @throws SecurityException naming the first such field
	 */
	static void refuseInStaticFields(ExtensionContext context) {
		context.getTestClass().ifPresent(type -> refuseValues(type, null));
	}

	/**
	 * Refuses a test whose instance fields, or those of the objects around it,
	 * register an Ares extension their declared type hides.
	 *
	 * @param context the context of the test
	 * @throws SecurityException naming the first such field
	 */
	static void refuseInInstanceFields(ExtensionContext context) {
		context.getTestInstances().map(TestInstances::getAllInstances).orElse(List.of())
				.forEach(instance -> refuseValues(instance.getClass(), instance));
	}

	/**
	 * Whether a test asked for a console extension itself, by an Ares annotation or
	 * by naming exactly this class on the test, its class, or a field or parameter
	 * there. Naming a subclass asks for the subclass only.
	 *
	 * @param console the class of the console extension
	 * @param context the context of the test
	 * @return whether it did
	 */
	static boolean askForTheConsole(Class<?> console, ExtensionContext context) {
		return Stream
				.concat(context.getTestMethod().stream()
						.flatMap(test -> Stream.concat(Stream.of(test), Stream.of(test.getParameters()))),
						classesAround(context).flatMap(OwnAresRegistrations::whereAClassRegisters))
				.anyMatch(element -> namesTheConsole(console, element, new HashSet<>()));
	}

	/**
	 * The classes a test belongs to: its own, those JUnit found it through, such as
	 * a subclass that inherits a nested test, and the classes around each.
	 *
	 * @param context the context of the test
	 * @return the classes
	 */
	private static Stream<Class<?>> classesAround(ExtensionContext context) {
		return Stream
				.iterate(Optional.of(context), Optional::isPresent, outer -> outer.flatMap(ExtensionContext::getParent))
				.flatMap(outer -> outer.flatMap(ExtensionContext::getTestClass).stream())
				.flatMap(OwnAresRegistrations::withEnclosing).distinct();
	}

	/**
	 * Every place where JUnit reads an {@link ExtendWith} for all tests of a class:
	 * the class, its fields, and the parameters of its constructors and of the
	 * methods that run around its tests.
	 *
	 * @param type the class
	 * @return the places
	 */
	private static Stream<AnnotatedElement> whereAClassRegisters(Class<?> type) {
		Stream<Field> fields = ReflectionSupport.findFields(type, field -> true, HierarchyTraversalMode.TOP_DOWN)
				.stream();
		Stream<Executable> executables = Stream.concat(Stream.of(type.getDeclaredConstructors()), ReflectionSupport
				.findMethods(type, OwnAresRegistrations::runsAroundTests, HierarchyTraversalMode.TOP_DOWN).stream());
		return Stream.of(Stream.of(type), fields, executables.flatMap(run -> Stream.of(run.getParameters())))
				.flatMap(places -> places);
	}

	/**
	 * Whether JUnit runs a method before or after tests.
	 *
	 * @param method the method
	 * @return whether it is such a method
	 */
	private static boolean runsAroundTests(Method method) {
		return Stream.of(BeforeAll.class, BeforeEach.class, AfterEach.class, AfterAll.class)
				.anyMatch(phase -> AnnotationSupport.isAnnotated(method, phase));
	}

	/**
	 * Whether a {@link RegisterExtension} field of the test, or of the classes and
	 * objects around it, holds exactly this extension object.
	 *
	 * @param extension the extension object
	 * @param context   the context of the test
	 * @return whether a field registered it
	 */
	static boolean holdInAField(Extension extension, ExtensionContext context) {
		return Stream
				.concat(classesAround(context).flatMap(type -> registeredBy(type, null)),
						context.getTestInstances().map(TestInstances::getAllInstances).orElse(List.of()).stream()
								.flatMap(instance -> registeredBy(instance.getClass(), instance)))
				.anyMatch(value -> value == extension);
	}

	/**
	 * The values of the {@link RegisterExtension} fields of a class.
	 *
	 * @param type     the class
	 * @param instance the object whose fields to read, or null for the static ones
	 * @return the values that could be read
	 */
	private static Stream<Object> registeredBy(Class<?> type, Object instance) {
		return AnnotationSupport.findAnnotatedFields(type, RegisterExtension.class).stream()
				.filter(field -> Modifier.isStatic(field.getModifiers()) == (instance == null))
				.flatMap(field -> ReflectionSupport.tryToReadFieldValue(field, instance).toOptional().stream());
	}

	/**
	 * Whether an element names exactly this console extension, directly, through
	 * another annotation, or for a class through what it extends and implements.
	 * The mark itself does not count.
	 *
	 * @param console the class of the console extension
	 * @param element the element
	 * @param visited what was searched already, against cycles
	 * @return whether it does
	 */
	private static boolean namesTheConsole(Class<?> console, AnnotatedElement element, Set<AnnotatedElement> visited) {
		if (element == AresInjectedTest.class || element == AresInjected.class || !visited.add(element)) {
			return false;
		}
		Stream<AnnotatedElement> above = element instanceof Class<?> type
				? Stream.concat(Stream.ofNullable(type.getSuperclass()), Stream.of(type.getInterfaces()))
				: Stream.empty();
		return Stream.of(element.getDeclaredAnnotations()).flatMap(OwnAresRegistrations::namedBy)
				.anyMatch(console::equals)
				|| Stream.concat(Stream.of(element.getDeclaredAnnotations()).map(Annotation::annotationType), above)
						.anyMatch(next -> namesTheConsole(console, next, visited));
	}

	/**
	 * The extensions one annotation names, none unless it is {@link ExtendWith} or
	 * the container Java puts several of them into.
	 *
	 * @param annotation the annotation
	 * @return the extension classes
	 */
	private static Stream<Class<? extends Extension>> namedBy(Annotation annotation) {
		if (annotation instanceof Extensions several) {
			return Stream.of(several.value()).flatMap(OwnAresRegistrations::namedBy);
		}
		return annotation instanceof ExtendWith one ? Stream.of(one.value()) : Stream.empty();
	}

	/**
	 * Refuses every subclass of an Ares extension the parameters name.
	 *
	 * @param parameters the parameters of a method or constructor
	 * @param place      where they are, for the message
	 */
	private static void refuseSubclassesOfParameters(Parameter[] parameters, String place) {
		Stream.of(parameters).forEach(parameter -> refuseSubclasses(parameter, place));
	}

	/**
	 * Refuses every subclass of an Ares extension an element names through
	 * {@link ExtendWith}. Naming the Ares extension itself is allowed.
	 *
	 * @param element the element
	 * @param place   where it is, for the message
	 */
	private static void refuseSubclasses(AnnotatedElement element, String place) {
		AnnotationSupport.findRepeatableAnnotations(element, ExtendWith.class).stream()
				.flatMap(extendWith -> Stream.of(extendWith.value())).filter(named -> !OF_THE_MARK.contains(named))
				.forEach(named -> refuseType(named, place));
	}

	/**
	 * Refuses each registered field of a class whose value is an Ares extension.
	 *
	 * @param type     the class
	 * @param instance the object whose fields to read, or null for the static ones
	 */
	private static void refuseValues(Class<?> type, Object instance) {
		AnnotationSupport.findAnnotatedFields(type, RegisterExtension.class).stream()
				.filter(field -> Modifier.isStatic(field.getModifiers()) == (instance == null))
				.forEach(field -> ReflectionSupport.tryToReadFieldValue(field, instance).toOptional()
						.ifPresent(value -> refuseType(value.getClass(), nameOf(field))));
	}

	/**
	 * Refuses one registered type if it is an Ares extension or a subclass of one.
	 *
	 * @param registered the type
	 * @param place      where it is registered, for the message
	 */
	private static void refuseType(Class<?> registered, String place) {
		Optional<Class<? extends Extension>> twice = OF_THE_MARK.stream()
				.filter(provided -> provided.isAssignableFrom(registered)).findFirst();
		if (twice.isPresent()) {
			throw new SecurityException(Messages.localized("security.autoinjection.registration.twice", place,
					twice.get().getSimpleName()));
		}
	}

	/**
	 * A class and, for an inner class, the classes around it, whose registrations
	 * JUnit applies to it too.
	 *
	 * @param testClass the class
	 * @return the classes, from the inside out
	 */
	private static Stream<Class<?>> withEnclosing(Class<?> testClass) {
		return Stream.<Class<?>>iterate(testClass, Objects::nonNull,
				type -> Modifier.isStatic(type.getModifiers()) ? null : type.getEnclosingClass());
	}

	/**
	 * Names a field for a message.
	 *
	 * @param field the field
	 * @return its class and name
	 */
	private static String nameOf(Field field) {
		return field.getDeclaringClass().getName() + "." + field.getName(); //$NON-NLS-1$
	}
}
