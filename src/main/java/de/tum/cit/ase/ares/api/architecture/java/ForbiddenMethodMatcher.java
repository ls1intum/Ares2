package de.tum.cit.ase.ares.api.architecture.java;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.util.FileTools;

/**
 * Loads and matches the shared ArchUnit/WALA forbidden-method policy.
 * <p>
 * Both engines consume the union of their two versioned resource files. This
 * prevents a method covered by one engine from silently being permitted by the
 * other while still allowing each resource tree to retain its native signature
 * notation. All signatures are canonicalised before comparison.
 * </p>
 */
public final class ForbiddenMethodMatcher {

	public static final String POLICY_SCHEMA_VERSION = "2";

	/**
	 * JDK calls the secure baseline allows without a policy entry: a temp file
	 * without a named directory, which always lands in the default temp directory,
	 * and creating an array of a class known only at run time. The WALA analysis
	 * treats a call to one as allowed and does not look inside it; ArchUnit's
	 * transitive check keeps the same calls in its own copy.
	 */
	private static final Set<String> STANDARD_ALLOWED_CALLS = Set.of(
			canonicalise("java.io.File.createTempFile(java.lang.String, java.lang.String)"),
			canonicalise("java.nio.file.Files.createTempFile(java.lang.String, java.lang.String, "
					+ "java.nio.file.attribute.FileAttribute[])"),
			canonicalise("java.lang.reflect.Array.newInstance(java.lang.Class, int)"),
			canonicalise("java.lang.reflect.Array.newInstance(java.lang.Class, int[])"));

	/**
	 * The first successful read of each pair of lists, keyed by the pair's ArchUnit
	 * member, kept for as long as this class is loaded. Both engines, every verdict
	 * key and every reuse of an analysis therefore check the same methods, and a
	 * list edited meanwhile takes effect only once this class is loaded again,
	 * normally in a new Java virtual machine.
	 */
	private static final Map<Path, Set<String>> READ_LISTS = new ConcurrentHashMap<>();

	/** How the address of a class file starts that comes with Java itself. */
	private static final String JDK_SCHEME = "jrt";

	/**
	 * The modifiers of which a JDK class or constructor a student can use has one.
	 */
	private static final int USABLE = Modifier.PUBLIC | Modifier.PROTECTED;

	private ForbiddenMethodMatcher() {
		throw new SecurityException(
				Messages.localized("security.general.utility.initialization", "ForbiddenMethodMatcher"));
	}

	/**
	 * Returns the validated, canonical union for either member of a resource pair,
	 * as first read for that pair. A pair that fails to read is not kept and is
	 * read again.
	 *
	 * @param methodsPath either list of a pair
	 * @return the forbidden methods of both lists
	 */
	@Nonnull
	public static Set<String> effectiveMethods(@Nonnull Path methodsPath) {
		return READ_LISTS.computeIfAbsent(archunitMemberOf(methodsPath), ForbiddenMethodMatcher::readEffectiveMethods);
	}

	/**
	 * Returns the ArchUnit member of the pair a list belongs to, or the list itself
	 * when it lies in neither engine's folder, so both members share one key
	 * wherever {@link #counterpartOf} maps a member back to itself.
	 *
	 * @param methodsPath either list of a pair
	 * @return the pair's key
	 */
	@Nonnull
	private static Path archunitMemberOf(@Nonnull Path methodsPath) {
		String separator = methodsPath.getFileSystem().getSeparator();
		String value = methodsPath.toString();
		boolean walaMember = !value.contains(separator + "archunit" + separator)
				&& value.contains(separator + "wala" + separator);
		return walaMember ? counterpartOf(methodsPath) : methodsPath;
	}

	/**
	 * Reads the validated, canonical union for either member of a resource pair.
	 *
	 * @param methodsPath either list of a pair
	 * @return the forbidden methods of both lists
	 */
	@Nonnull
	private static Set<String> readEffectiveMethods(@Nonnull Path methodsPath) {
		Path counterpart = counterpartOf(methodsPath);
		LinkedHashSet<String> effective = new LinkedHashSet<>();
		effective.addAll(loadValidated(methodsPath));
		if (!counterpart.equals(methodsPath)) {
			effective.addAll(loadValidated(counterpart));
		}
		return Set.copyOf(effective);
	}

	/**
	 * Tells whether a call is one the secure baseline allows without a policy
	 * entry, whatever notation the analysis reports it in.
	 *
	 * @param signature the called method, as ArchUnit or WALA names it
	 * @return {@code true} for a standard-allowed call
	 */
	public static boolean isStandardAllowed(@Nullable String signature) {
		return signature != null && STANDARD_ALLOWED_CALLS.contains(canonicalise(signature));
	}

	/**
	 * Matches exactly, or on an explicit class/package/method boundary when the
	 * policy entry intentionally omits a parameter list.
	 */
	public static boolean matches(@Nullable String actualSignature, @Nullable String forbiddenSignature) {
		if (actualSignature == null || forbiddenSignature == null) {
			return false;
		}
		String actual = canonicalise(actualSignature);
		String forbidden = canonicalise(forbiddenSignature);
		if (forbidden.indexOf('(') >= 0) {
			return actual.equals(forbidden);
		}
		return actual.equals(forbidden) || actual.startsWith(forbidden + ".") || actual.startsWith(forbidden + "$")
				|| actual.startsWith(forbidden + "(");
	}

	/**
	 * Tells whether an access reaches a forbidden method through a subclass or
	 * subinterface of the forbidden method's class, going by the imported and the
	 * running classes.
	 *
	 * @param access    the access to check
	 * @param forbidden the forbidden method's full name
	 * @return {@code true} if the access reaches the forbidden method
	 * @throws SecurityException if the target's class hierarchy cannot be
	 *                           classified
	 */
	public static boolean matchesInheritedTarget(JavaAccess<?> access, String forbidden) {
		return matchesInheritedTarget(access, forbidden, usingPartlyImportedTypesOf(access.getTargetOwner()));
	}

	/**
	 * Decides for a class the running Java does not know, going by those of its
	 * supertypes it does know.
	 *
	 * @param targetOwner the class
	 * @return the decision, which fails if the supertypes cannot settle it
	 */
	private static BiPredicate<String, String> usingPartlyImportedTypesOf(JavaClass targetOwner) {
		return (targetName,
				forbiddenOwner) -> matchesUsingPartlyImportedTypes(importedTypesOf(targetOwner), forbiddenOwner)
						.orElseThrow(() -> new SecurityException(
								Messages.localized("security.architecture.wala.inherited.target.hierarchy.incomplete",
										targetName, forbiddenOwner)))
						.booleanValue();
	}

	/**
	 * Tells whether a call on a type the student wrote can run a forbidden method
	 * that a class behind that type inherits. Such a class may take the method from
	 * a class of the JDK, although the type itself has nothing to do with it.
	 *
	 * @param access           the access to check
	 * @param forbiddenMethods the forbidden methods, with or without parameters
	 * @return {@code true} if one of these classes inherits a forbidden method
	 * @throws SecurityException if a class hierarchy cannot be classified
	 */
	public static boolean matchesInheritedImplementation(JavaAccess<?> access, Collection<String> forbiddenMethods) {
		return matchesInheritedImplementation(access, forbiddenMethods, null);
	}

	/**
	 * Knows the superclasses that neither the import nor the running Java knows.
	 */
	public interface UnknownClasses {

		/**
		 * Tells whether a class inherits from the class of a forbidden method.
		 *
		 * @param className      the class
		 * @param forbiddenOwner the class of the forbidden method
		 * @return {@code true} if it does
		 * @throws SecurityException if the hierarchy cannot tell
		 */
		boolean inherits(String className, String forbiddenOwner);

		/**
		 * Finds the class whose method runs when it is called on a class.
		 *
		 * @param className the class
		 * @param method    the method name and its parameter types in parentheses
		 * @return the class with the body of the method, or empty if there is none
		 * @throws SecurityException if the hierarchy cannot tell
		 */
		Optional<String> implementingClass(String className, String method);
	}

	/**
	 * Tells whether a call on a type the student wrote can run a forbidden method
	 * that a class behind that type inherits.
	 *
	 * @param access           the access to check
	 * @param forbiddenMethods the forbidden methods, with or without parameters
	 * @param unknownClasses   looks up a class the running Java does not know, or
	 *                         {@code null} if nothing else knows it
	 * @return {@code true} if one of these classes inherits a forbidden method
	 * @throws SecurityException if a class hierarchy cannot be classified
	 */
	public static boolean matchesInheritedImplementation(JavaAccess<?> access, Collection<String> forbiddenMethods,
			@Nullable UnknownClasses unknownClasses) {
		JavaClass type = access.getTargetOwner();
		if (!(access.getTarget() instanceof AccessTarget.CodeUnitAccessTarget target)
				|| target instanceof AccessTarget.ConstructorCallTarget
				|| target instanceof AccessTarget.ConstructorReferenceTarget || forbiddenMethods.isEmpty()
				|| type == null || !isWrittenByTheStudent(type)) {
			return false;
		}
		String name = target.getName();
		List<String> parameters = target.getRawParameterTypes().stream().map(JavaClass::getName).toList();
		if (type.getMethods().stream().anyMatch(method -> isCalledBy(method, name, parameters)
				&& (isStatic(method) || method.getModifiers().contains(JavaModifier.PRIVATE)))) {
			return false;
		}
		return Stream
				.concat(Stream.of(type),
						type.getAllSubclasses().stream()
								.filter(subtype -> !subtype.getModifiers().contains(JavaModifier.ABSTRACT)))
				.anyMatch(receiver -> inheritsForbiddenMethod(receiver, name, parameters, forbiddenMethods,
						unknownClasses));
	}

	/**
	 * Tells whether an access reaches a forbidden method through a subclass or
	 * subinterface of the forbidden method's class.
	 *
	 * @param access                    the access to check
	 * @param forbidden                 the forbidden method's full name
	 * @param targetUnknownToTheRuntime decides for the names of the target's and
	 *                                  the forbidden method's class, where the
	 *                                  running Java does not know the target
	 * @return {@code true} if the access reaches the forbidden method
	 * @throws SecurityException if the target's class hierarchy cannot be
	 *                           classified
	 */
	public static boolean matchesInheritedTarget(JavaAccess<?> access, String forbidden,
			BiPredicate<String, String> targetUnknownToTheRuntime) {
		String target = access.getTarget().getFullName();
		int targetParenthesis = target.indexOf('(');
		int forbiddenParenthesis = forbidden.indexOf('(');
		if (targetParenthesis < 0 || forbiddenParenthesis < 0) {
			return false;
		}
		int targetMethodSeparator = target.lastIndexOf('.', targetParenthesis);
		int forbiddenMethodSeparator = forbidden.lastIndexOf('.', forbiddenParenthesis);
		if (targetMethodSeparator < 0 || forbiddenMethodSeparator < 0) {
			return false;
		}
		String forbiddenOwner = forbidden.substring(0, forbiddenMethodSeparator);
		String forbiddenMethod = forbidden.substring(forbiddenMethodSeparator);
		String targetMethod = target.substring(targetMethodSeparator);
		if (forbiddenMethod.startsWith(".<init>") //$NON-NLS-1$
				|| !matches(forbiddenOwner + targetMethod, forbidden)) {
			return false;
		}
		return inheritsFrom(access.getTargetOwner(), forbiddenOwner, targetUnknownToTheRuntime);
	}

	/**
	 * Tells whether a class is the class of a forbidden method or inherits from it.
	 *
	 * @param targetOwner               the class to check
	 * @param forbiddenOwner            the name of the forbidden method's class
	 * @param targetUnknownToTheRuntime decides for both names, where the running
	 *                                  Java does not know the class
	 * @return {@code true} if it inherits from it
	 * @throws SecurityException if the class hierarchy cannot be classified
	 */
	private static boolean inheritsFrom(JavaClass targetOwner, String forbiddenOwner,
			BiPredicate<String, String> targetUnknownToTheRuntime) {
		if (forbiddenOwner.equals(targetOwner.getFullName())) {
			return true;
		}
		Set<JavaClass> assignableTypes = importedTypesOf(targetOwner);
		if (assignableTypes.stream().map(JavaClass::getFullName).anyMatch(forbiddenOwner::equals)) {
			return true;
		}
		if (targetOwner.isFullyImported() && assignableTypes.stream().allMatch(JavaClass::isFullyImported)) {
			return false;
		}
		return matchesUsingRuntimeHierarchy(targetOwner.getFullName(), forbiddenOwner)
				.orElseGet(() -> targetUnknownToTheRuntime.test(targetOwner.getFullName(), forbiddenOwner));
	}

	/**
	 * Tells whether a class was read from the student's code. A class of the JDK is
	 * not, even if the import read it as well.
	 *
	 * @param type the class
	 * @return {@code true} if it was
	 */
	private static boolean isWrittenByTheStudent(JavaClass type) {
		return type.isFullyImported()
				&& type.getSource().filter(source -> JDK_SCHEME.equals(source.getUri().getScheme())).isEmpty();
	}

	/**
	 * Tells whether a class runs a forbidden method it did not get from the
	 * student's code.
	 *
	 * @param receiver         the class of the object
	 * @param name             the method name
	 * @param parameters       the binary names of the parameter types
	 * @param forbiddenMethods the forbidden methods, with or without parameters
	 * @param unknownClasses   looks up a class the running Java does not know, or
	 *                         {@code null} if nothing else knows it
	 * @return {@code true} if the method it runs is forbidden
	 * @throws SecurityException if the class hierarchy cannot be classified
	 */
	private static boolean inheritsForbiddenMethod(JavaClass receiver, String name, List<String> parameters,
			Collection<String> forbiddenMethods, @Nullable UnknownClasses unknownClasses) {
		Optional<JavaClass> foreign = foreignSuperclass(receiver, name, parameters);
		if (foreign.isEmpty()) {
			return false;
		}
		BiPredicate<String, String> unknownClass = unknownClasses == null ? usingPartlyImportedTypesOf(receiver)
				: unknownClasses::inherits;
		String method = name + "(" + String.join(", ", parameters) + ")";
		Optional<Class<?>> known = loadRuntimeClass(foreign.get().getName());
		if (known.isEmpty()) {
			return forbiddenMethods.stream().flatMap(forbidden -> ownersNamedBy(forbidden, name, parameters))
					.anyMatch(owner -> inheritsFrom(receiver, owner, unknownClass) && (unknownClasses == null
							|| unknownClasses.implementingClass(foreign.get().getName(), method)
									.flatMap(ForbiddenMethodMatcher::loadRuntimeClass).isPresent()));
		}
		if (!hasABodyInTheJdk(known.get(), name, parameters)) {
			return false;
		}
		Set<String> inherited = importedTypesOf(receiver).stream().filter(type -> !isWrittenByTheStudent(type))
				.flatMap(type -> loadRuntimeClass(type.getName()).stream()).flatMap(type -> supertypesOf(type).stream())
				.filter(type -> names(type, name, parameters)).map(type -> type.getName() + "." + method)
				.collect(Collectors.toSet());
		return forbiddenMethods.stream()
				.anyMatch(forbidden -> ownerOf(forbidden, "." + method)
						.map(owner -> inheritsFrom(receiver, owner, unknownClass))
						.orElseGet(() -> inherited.stream().anyMatch(call -> matches(call, forbidden))));
	}

	/**
	 * Reads the class of a forbidden entry with parameters, if the entry is for the
	 * called method.
	 *
	 * @param forbidden the entry
	 * @param call      a dot, the method name and its parameter types in
	 *                  parentheses
	 * @return the class, or empty for another method or an entry without parameters
	 */
	private static Optional<String> ownerOf(String forbidden, String call) {
		int parenthesis = forbidden.indexOf('(');
		if (parenthesis < 0) {
			return Optional.empty();
		}
		String owner = forbidden.substring(0, forbidden.lastIndexOf('.', parenthesis));
		return matches(owner + call, forbidden) ? Optional.of(owner) : Optional.empty();
	}

	/**
	 * Lists the classes a student's class can inherit from whose version of a
	 * called method an entry forbids.
	 *
	 * @param forbidden  the entry, with or without parameters
	 * @param name       the name of the called method
	 * @param parameters the binary names of its parameter types
	 * @return the names of the classes, none if the entry is for other methods
	 */
	private static Stream<String> ownersNamedBy(String forbidden, String name, List<String> parameters) {
		String call = "." + name + "(" + String.join(", ", parameters) + ")";
		return forbidden.indexOf('(') >= 0 ? ownerOf(forbidden, call).stream()
				: classesNamedBy(forbidden).filter(type -> (type.getModifiers() & USABLE) != 0)
						.filter(type -> names(type, name, parameters) && matches(type.getName() + call, forbidden))
						.filter(ForbiddenMethodMatcher::canBeInheritedFrom).map(Class::getName);
	}

	/**
	 * Tells whether a class from outside the JDK can inherit from a JDK class or
	 * interface, directly or through another JDK class. It never can from a final
	 * class. A sealed class, or one without a constructor for others, leaves only
	 * the way through its subclasses.
	 *
	 * @param type the JDK class or interface
	 * @return {@code true} if it can
	 * @throws SecurityException if the classes of its package cannot be listed
	 */
	private static boolean canBeInheritedFrom(Class<?> type) {
		if (Modifier.isFinal(type.getModifiers())) {
			return false;
		}
		if (type.isSealed()) {
			return Arrays.stream(type.getPermittedSubclasses()).anyMatch(ForbiddenMethodMatcher::canBeInheritedFrom);
		}
		return type.isInterface()
				|| (type.getModifiers() & USABLE) != 0 && Arrays.stream(type.getDeclaredConstructors())
						.anyMatch(constructor -> (constructor.getModifiers() & USABLE) != 0)
				|| classesOfPackage(type.getPackageName()).stream()
						.anyMatch(subclass -> subclass.getSuperclass() == type && canBeInheritedFrom(subclass));
	}

	/**
	 * Finds the first superclass outside the student's code, from which a class
	 * takes a method. Default methods need no search, since the compiler makes the
	 * student write the method if another interface only declares it. An abstract
	 * method counts as written, since every class below it needs a body of its own.
	 *
	 * @param receiver   the class of the object
	 * @param name       the method name
	 * @param parameters the binary names of the parameter types
	 * @return the superclass, or empty if the student wrote the method or there is
	 *         none
	 */
	private static Optional<JavaClass> foreignSuperclass(JavaClass receiver, String name, List<String> parameters) {
		Optional<JavaClass> current = Optional.of(receiver);
		while (current.isPresent() && isWrittenByTheStudent(current.get())) {
			if (declares(current.get(), name, parameters)) {
				return Optional.empty();
			}
			current = current.get().getRawSuperclass();
		}
		return current;
	}

	/**
	 * Tells whether a class takes the body of a method from the JDK. A library's
	 * own body is not forbidden. An abstract method hides the bodies above it.
	 *
	 * @param type       the class that has the method
	 * @param name       the method name
	 * @param parameters the binary names of the parameter types
	 * @return {@code true} if it does
	 */
	private static boolean hasABodyInTheJdk(Class<?> type, String name, List<String> parameters) {
		Class<?> current = type;
		while (current != null && !names(current, name, parameters)) {
			current = current.getSuperclass();
		}
		return current != null && declares(current, name, parameters) && (current.getClassLoader() == null
				|| current.getClassLoader() == ClassLoader.getPlatformClassLoader());
	}

	/**
	 * Lists the classes of the running Java a forbidden entry without parameters is
	 * about: the class it names, the class of the method it names, or every class
	 * of the package it names, each with its nested classes. An entry for another
	 * Java version names none.
	 *
	 * @param forbidden the entry
	 * @return the classes
	 * @throws SecurityException if the classes of a package cannot be listed
	 */
	private static Stream<Class<?>> classesNamedBy(String forbidden) {
		int member = Math.max(0, forbidden.lastIndexOf('.'));
		return loadRuntimeClass(forbidden).or(() -> loadRuntimeClass(forbidden.substring(0, member)))
				.map(ForbiddenMethodMatcher::withNestedClasses).orElseGet(() -> classesOfPackage(forbidden).stream());
	}

	/**
	 * Lists a class and all classes nested in it.
	 *
	 * @param type the class
	 * @return the classes
	 */
	private static Stream<Class<?>> withNestedClasses(Class<?> type) {
		return Stream.concat(Stream.of(type),
				Arrays.stream(type.getDeclaredClasses()).flatMap(ForbiddenMethodMatcher::withNestedClasses));
	}

	/**
	 * Lists the classes the JDK has in a package and in the packages below it.
	 *
	 * @param packageName the package
	 * @return the classes, none if this Java version has no such package
	 * @throws SecurityException if they cannot be listed
	 */
	private static List<Class<?>> classesOfPackage(String packageName) {
		Path modules = FileSystems.getFileSystem(URI.create(JDK_SCHEME + ":/")).getPath("/modules");
		try (Stream<Path> folders = Files.list(modules)) {
			List<Class<?>> classes = new ArrayList<>();
			for (Path module : folders.toList()) {
				Path folder = module.resolve(packageName.replace('.', '/'));
				if (Files.isDirectory(folder)) {
					try (Stream<Path> files = Files.walk(folder)) {
						files.map(file -> module.relativize(file).toString()).filter(file -> file.endsWith(".class"))
								.map(file -> file.substring(0, file.length() - ".class".length()).replace('/', '.'))
								.flatMap(name -> loadRuntimeClass(name).stream()).forEach(classes::add);
					}
				}
			}
			return classes;
		} catch (IOException unreadable) {
			throw new SecurityException(
					Messages.localized("security.architecture.wala.inherited.target.unclassifiable", packageName),
					unreadable);
		}
	}

	/**
	 * Tells whether a class of the student declares a method other classes inherit,
	 * with or without a body.
	 *
	 * @param type       the class
	 * @param name       the method name
	 * @param parameters the binary names of the parameter types
	 * @return {@code true} if it does
	 */
	private static boolean declares(JavaClass type, String name, List<String> parameters) {
		return type.getMethods().stream().anyMatch(method -> isCalledBy(method, name, parameters) && !isStatic(method)
				&& !method.getModifiers().contains(JavaModifier.PRIVATE));
	}

	/**
	 * Tells whether a class of the running Java declares a method other classes
	 * inherit, with a body.
	 *
	 * @param type       the class
	 * @param name       the method name
	 * @param parameters the binary names of the parameter types
	 * @return {@code true} if it does
	 * @throws SecurityException if the methods of the class cannot be read
	 */
	private static boolean declares(Class<?> type, String name, List<String> parameters) {
		return methodsCalledBy(type, name, parameters).anyMatch(method -> !Modifier.isAbstract(method.getModifiers()));
	}

	/**
	 * Tells whether a class of the running Java has a method other classes inherit,
	 * with or without a body.
	 *
	 * @param type       the class
	 * @param name       the method name
	 * @param parameters the binary names of the parameter types
	 * @return {@code true} if it does
	 * @throws SecurityException if the methods of the class cannot be read
	 */
	private static boolean names(Class<?> type, String name, List<String> parameters) {
		return methodsCalledBy(type, name, parameters).findAny().isPresent();
	}

	/**
	 * Lists the methods of a class of the running Java that have the name and the
	 * parameters of a call and that other classes inherit.
	 *
	 * @param type       the class
	 * @param name       the method name
	 * @param parameters the binary names of the parameter types
	 * @return the methods
	 * @throws SecurityException if the methods of the class cannot be read
	 */
	private static Stream<Method> methodsCalledBy(Class<?> type, String name, List<String> parameters) {
		try {
			return Arrays.stream(type.getDeclaredMethods()).filter(method -> method.getName().equals(name)
					&& isInherited(method)
					&& Arrays.stream(method.getParameterTypes()).map(Class::getName).toList().equals(parameters));
		} catch (LinkageError invalidRuntimeType) {
			throw new SecurityException(Messages
					.localized("security.architecture.wala.inherited.target.runtime.type.invalid", type.getName()),
					invalidRuntimeType);
		}
	}

	/**
	 * Tells whether a class in another package inherits a method.
	 *
	 * @param method the method
	 * @return {@code true} if it does
	 */
	private static boolean isInherited(Method method) {
		int modifiers = method.getModifiers();
		return (Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers)) && !Modifier.isStatic(modifiers);
	}

	/**
	 * Tells whether a method has the name and the parameters of a call.
	 *
	 * @param method     the method
	 * @param name       the method name
	 * @param parameters the binary names of the parameter types
	 * @return {@code true} if both agree
	 */
	private static boolean isCalledBy(JavaMethod method, String name, List<String> parameters) {
		return method.getName().equals(name)
				&& method.getRawParameterTypes().stream().map(JavaClass::getName).toList().equals(parameters);
	}

	/**
	 * Tells whether a method is static, so that no class behind a type replaces it.
	 *
	 * @param method the method
	 * @return {@code true} if it is
	 */
	private static boolean isStatic(JavaMethod method) {
		return method.getModifiers().contains(JavaModifier.STATIC);
	}

	/**
	 * Decides inheritance for a class only the import knows. The import lists every
	 * supertype of a fully imported type, so only the others are asked for in the
	 * running Java.
	 *
	 * @param assignableTypes the class and its supertypes, as far as imported
	 * @param forbiddenOwner  the class of the forbidden method
	 * @return whether one of them inherits from the forbidden class, or empty if
	 *         the runtime does not know one of them and no other one does
	 */
	private static Optional<Boolean> matchesUsingPartlyImportedTypes(Set<JavaClass> assignableTypes,
			String forbiddenOwner) {
		List<Optional<Boolean>> answers = assignableTypes.stream().filter(type -> !type.isFullyImported())
				.map(type -> matchesUsingRuntimeHierarchy(type.getFullName(), forbiddenOwner)).toList();
		if (answers.contains(Optional.of(Boolean.TRUE))) {
			return Optional.of(Boolean.TRUE);
		}
		return answers.contains(Optional.<Boolean>empty()) ? Optional.empty() : Optional.of(Boolean.FALSE);
	}

	/**
	 * Lists a class and its supertypes, as far as they were imported.
	 *
	 * @param targetOwner the class
	 * @return the types it can be assigned to
	 * @throws SecurityException if they cannot be listed
	 */
	private static Set<JavaClass> importedTypesOf(JavaClass targetOwner) {
		try {
			return targetOwner.getAllClassesSelfIsAssignableTo();
		} catch (RuntimeException incompleteHierarchy) {
			throw new SecurityException(Messages.localized("security.architecture.wala.inherited.target.unclassifiable",
					targetOwner.getFullName()), incompleteHierarchy);
		}
	}

	/**
	 * Decides inheritance with the classes of the running Java.
	 *
	 * @param targetOwner    the class the access targets
	 * @param forbiddenOwner the class of the forbidden method
	 * @return whether the target class inherits from the forbidden one, or empty if
	 *         the runtime does not know the target
	 */
	private static Optional<Boolean> matchesUsingRuntimeHierarchy(String targetOwner, String forbiddenOwner) {
		Optional<Class<?>> targetClass = loadRuntimeClass(targetOwner);
		if (targetClass.isEmpty()) {
			return Optional.empty();
		}
		Optional<Class<?>> forbiddenClass = loadRuntimeClass(forbiddenOwner);
		if (forbiddenClass.isPresent()) {
			return Optional.of(forbiddenClass.get().isAssignableFrom(targetClass.get()));
		}
		return Optional.of(hasNamedSupertype(targetClass.get(), forbiddenOwner));
	}

	/**
	 * Loads a class through the system class loader without initialising it.
	 *
	 * @param className the binary class name
	 * @return the class, or empty if the runtime does not know it
	 * @throws SecurityException if the class exists but cannot be linked
	 */
	private static Optional<Class<?>> loadRuntimeClass(String className) {
		try {
			return Optional.of(Class.forName(className, false, ClassLoader.getSystemClassLoader()));
		} catch (ClassNotFoundException unavailableToRuntime) {
			return Optional.empty();
		} catch (LinkageError invalidRuntimeType) {
			throw new SecurityException(
					Messages.localized("security.architecture.wala.inherited.target.runtime.type.invalid", className),
					invalidRuntimeType);
		}
	}

	/**
	 * Looks for a supertype by name, for a class the runtime does not know.
	 *
	 * @param targetClass    the class whose supertypes are read
	 * @param forbiddenOwner the name to look for
	 * @return whether the class or one of its supertypes has that name
	 */
	private static boolean hasNamedSupertype(Class<?> targetClass, String forbiddenOwner) {
		return supertypesOf(targetClass).stream().map(Class::getName).anyMatch(forbiddenOwner::equals);
	}

	/**
	 * Lists a class with all its superclasses and interfaces.
	 *
	 * @param type the class
	 * @return the types an object of the class has
	 */
	private static Set<Class<?>> supertypesOf(Class<?> type) {
		Deque<Class<?>> pending = new ArrayDeque<>(List.of(type));
		Set<Class<?>> visited = new HashSet<>();
		while (!pending.isEmpty()) {
			Class<?> current = pending.removeFirst();
			if (visited.add(current)) {
				Optional.ofNullable(current.getSuperclass()).ifPresent(pending::addLast);
				pending.addAll(List.of(current.getInterfaces()));
			}
		}
		return visited;
	}

	/**
	 * Converts JVM-descriptor and source-form signatures to one source notation.
	 */
	@Nullable
	public static String canonicalise(@Nullable String signature) {
		if (signature == null) {
			return null;
		}
		String stripped = signature.strip();
		int open = stripped.indexOf('(');
		if (open < 0) {
			return stripped;
		}
		int close = stripped.indexOf(')', open + 1);
		if (close < 0) {
			return stripped;
		}
		String parameters = stripped.substring(open + 1, close);
		List<String> canonicalParameters = looksLikeDescriptorSequence(parameters) ? parseDescriptorSequence(parameters)
				: parseSourceParameters(parameters);
		return stripped.substring(0, open) + "(" + String.join(", ", canonicalParameters) + ")";
	}

	@Nonnull
	private static Set<String> loadValidated(@Nonnull Path path) {
		List<String> lines;
		try {
			lines = Files.readAllLines(FileTools.readFile(path).toPath(), StandardCharsets.UTF_8);
		} catch (IOException | SecurityException unreadable) {
			// FileTools.readFile wraps jar-entry read failures in a SecurityException, so
			// both it
			// and the plain IOException are caught here to keep the localized read-failure
			// message.
			// Entry validation runs outside this block so its own malformed/duplicate entry
			// SecurityExceptions keep their specific localized messages instead of being
			// masked.
			throw new SecurityException(Messages.localized("security.file-tools.read.content.failure"), unreadable);
		}
		LinkedHashSet<String> rawEntries = new LinkedHashSet<>();
		LinkedHashSet<String> canonicalEntries = new LinkedHashSet<>();
		for (int lineNumber = 1; lineNumber <= lines.size(); lineNumber++) {
			String entry = lines.get(lineNumber - 1).strip();
			if (entry.isEmpty() || entry.startsWith("#")) {
				continue;
			}
			if (!isStructurallyValid(entry)) {
				throw invalidEntry(path, lineNumber, entry);
			}
			if (!rawEntries.add(entry)) {
				throw new SecurityException(
						Messages.localized("security.architecture.blocklist.duplicate.entry", path, lineNumber, entry));
			}
			canonicalEntries.add(canonicalise(entry));
		}
		return canonicalEntries;
	}

	private static Path counterpartOf(Path path) {
		String value = path.toString();
		String separator = path.getFileSystem().getSeparator();
		String archunit = separator + "archunit" + separator;
		String wala = separator + "wala" + separator;
		if (value.contains(archunit)) {
			return path.getFileSystem().getPath(value.replace(archunit, wala));
		}
		if (value.contains(wala)) {
			return path.getFileSystem().getPath(value.replace(wala, archunit));
		}
		return path;
	}

	private static boolean isStructurallyValid(String entry) {
		if (entry.indexOf('\t') >= 0 || entry.indexOf('.') <= 0) {
			return false;
		}
		int open = entry.indexOf('(');
		int close = entry.indexOf(')');
		return open < 0 && close < 0
				|| open > 0 && close > open && entry.indexOf('(', open + 1) < 0 && entry.indexOf(')', close + 1) < 0;
	}

	private static SecurityException invalidEntry(Path path, int lineNumber, String entry) {
		return new SecurityException(
				Messages.localized("security.architecture.blocklist.malformed.entry", path, lineNumber, entry));
	}

	private static boolean looksLikeDescriptorSequence(String parameters) {
		if (parameters.isEmpty() || parameters.indexOf(',') >= 0) {
			return false;
		}
		return "[LBCDFIJSZV".indexOf(parameters.charAt(0)) >= 0;
	}

	private static List<String> parseSourceParameters(String parameters) {
		if (parameters.isBlank()) {
			return List.of();
		}
		return java.util.Arrays.stream(parameters.split(",")).map(String::strip).map(ForbiddenMethodMatcher::sourceType)
				.toList();
	}

	private static String sourceType(String parameter) {
		if (!parameter.startsWith("[")) {
			return parameter;
		}
		List<String> parsed = parseDescriptorSequence(parameter.replace('.', '/'));
		return parsed.size() == 1 ? parsed.get(0) : parameter;
	}

	private static List<String> parseDescriptorSequence(String descriptor) {
		List<String> parameters = new ArrayList<>();
		int index = 0;
		while (index < descriptor.length()) {
			int dimensions = 0;
			while (index < descriptor.length() && descriptor.charAt(index) == '[') {
				dimensions++;
				index++;
			}
			if (index >= descriptor.length()) {
				break;
			}
			char type = descriptor.charAt(index);
			String name;
			if (type == 'L') {
				int semicolon = descriptor.indexOf(';', index + 1);
				if (semicolon < 0) {
					name = descriptor.substring(index + 1).replace('/', '.');
					index = descriptor.length();
				} else {
					name = descriptor.substring(index + 1, semicolon).replace('/', '.');
					index = semicolon + 1;
				}
			} else {
				name = primitiveName(type);
				index++;
			}
			parameters.add(name + "[]".repeat(dimensions));
		}
		return parameters;
	}

	private static String primitiveName(char descriptor) {
		return switch (descriptor) {
		case 'B' -> "byte";
		case 'C' -> "char";
		case 'D' -> "double";
		case 'F' -> "float";
		case 'I' -> "int";
		case 'J' -> "long";
		case 'S' -> "short";
		case 'Z' -> "boolean";
		case 'V' -> "void";
		default -> String.valueOf(descriptor);
		};
	}
}
