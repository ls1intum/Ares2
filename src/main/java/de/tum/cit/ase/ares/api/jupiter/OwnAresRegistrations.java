package de.tum.cit.ase.ares.api.jupiter;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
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
	 * Whether a test asked for Ares's console part itself, by an Ares annotation or
	 * by naming the extension, rather than only carrying the mark.
	 *
	 * @param context the context of the test
	 * @return whether it did
	 */
	static boolean askForTheConsole(ExtensionContext context) {
		return Stream
				.concat(context.getTestMethod().stream(),
						context.getTestClass().stream().flatMap(OwnAresRegistrations::withEnclosing))
				.anyMatch(element -> namesTheConsole(element, new HashSet<>()));
	}

	/**
	 * Whether an element names the console extension, directly, through another
	 * annotation, or for a class through what it extends and implements. The mark
	 * itself does not count.
	 *
	 * @param element the element
	 * @param visited what was searched already, against cycles
	 * @return whether it does
	 */
	private static boolean namesTheConsole(AnnotatedElement element, Set<AnnotatedElement> visited) {
		if (element == AresInjectedTest.class || element == AresInjected.class || !visited.add(element)) {
			return false;
		}
		Stream<AnnotatedElement> above = element instanceof Class<?> type
				? Stream.concat(Stream.ofNullable(type.getSuperclass()), Stream.of(type.getInterfaces()))
				: Stream.empty();
		return Stream.of(element.getDeclaredAnnotations()).flatMap(OwnAresRegistrations::namedBy)
				.anyMatch(JupiterIOExtension.class::isAssignableFrom)
				|| Stream.concat(Stream.of(element.getDeclaredAnnotations()).map(Annotation::annotationType), above)
						.anyMatch(next -> namesTheConsole(next, visited));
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
