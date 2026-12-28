package de.tum.cit.ase.ares.api.architecture.java;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;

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
		return matchesInheritedTarget(access, forbidden,
				(targetOwner,
						forbiddenOwner) -> matchesUsingPartlyImportedTypes(importedTypesOf(access.getTargetOwner()),
								forbiddenOwner)
										.orElseThrow(() -> new SecurityException(Messages.localized(
												"security.architecture.wala.inherited.target.hierarchy.incomplete",
												targetOwner, forbiddenOwner)))
										.booleanValue());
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
		JavaClass targetOwner = access.getTargetOwner();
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
		Deque<Class<?>> pending = new ArrayDeque<>();
		Set<Class<?>> visited = new HashSet<>();
		pending.add(targetClass);
		while (!pending.isEmpty()) {
			Class<?> current = pending.removeFirst();
			if (!visited.add(current)) {
				continue;
			}
			if (forbiddenOwner.equals(current.getName())) {
				return true;
			}
			Class<?> superclass = current.getSuperclass();
			if (superclass != null) {
				pending.addLast(superclass);
			}
			pending.addAll(List.of(current.getInterfaces()));
		}
		return false;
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
