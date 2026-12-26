package de.tum.cit.ase.ares.api.aop.java.aspectj;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import javax.annotation.Nonnull;

import org.aspectj.lang.annotation.Pointcut;

import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSupported;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * The calls the Ares aspects check while the code runs, read from the pointcuts
 * of the aspects themselves. The AspectJ compiler keeps the text of each
 * pointcut in an annotation, so a pointcut added to an aspect counts here
 * without a second list to maintain.
 */
public final class JavaAspectJCheckedCalls {

	/** One {@code call(...)} of a pointcut and the receiver types it asks for. */
	@Nonnull
	static final Pattern CALL = Pattern.compile("call\\((?:\\S+ )?([\\w.$]+)\\+?\\.(\\w+|\\*)\\(([\\w.$, ]*)\\)\\)"
			+ "((?: (?:&&|\\|\\|) \\(?target\\([\\w.$+]+\\)\\)?)*)");

	/** One receiver type a pointcut asks for. */
	@Nonnull
	private static final Pattern TARGET = Pattern.compile("target\\(([\\w.$]+)\\+?\\)");

	/** The name of the method the AspectJ compiler keeps a pointcut in. */
	@Nonnull
	private static final Pattern POINTCUT_METHOD = Pattern.compile("^ajc\\$pointcut\\$+(\\w+)\\$[0-9a-f]+$");

	/** The calls checked in the chosen areas. */
	@Nonnull
	private final List<CheckedCall> calls;

	/**
	 * One call a pointcut names.
	 *
	 * @param type           the class whose method, or whose subclass's method, it
	 *                       is
	 * @param name           the method name, {@code <init>} for a constructor,
	 *                       {@code *} for every method
	 * @param parameterTypes the parameter types, {@code ..} standing for any number
	 *                       of any type, variable arguments as an array
	 * @param targets        the receiver types it asks for, empty for any
	 */
	private record CheckedCall(@Nonnull String type, @Nonnull String name, @Nonnull List<String> parameterTypes,
			@Nonnull Set<String> targets) {

		/**
		 * Whether a method called on a type has the name this call asks for.
		 *
		 * @param typeName   the binary name of the type
		 * @param methodName the method name
		 * @return {@code true} if it has
		 */
		boolean names(@Nonnull String typeName, @Nonnull String methodName) {
			return name.equals(methodName) || "*".equals(name) && type.equals(typeName) && !"<init>".equals(methodName);
		}
	}

	/**
	 * Keeps the calls.
	 *
	 * @param calls the calls checked in the chosen areas
	 */
	private JavaAspectJCheckedCalls(@Nonnull List<CheckedCall> calls) {
		this.calls = calls;
	}

	/**
	 * Reads the calls the aspects of the given areas check.
	 *
	 * @param areas the areas
	 * @return the checked calls
	 * @throws SecurityException if the pointcuts of an area cannot be read
	 */
	@Nonnull
	public static JavaAspectJCheckedCalls of(@Nonnull Collection<JavaAOPTestCaseSupported> areas) {
		return new JavaAspectJCheckedCalls(
				areas.stream().flatMap(area -> callsOf(area, any -> true).stream()).toList());
	}

	/**
	 * Reads the calls some pointcuts of one area name.
	 *
	 * @param area      the area
	 * @param pointcuts the names of the pointcuts
	 * @return the checked calls
	 * @throws SecurityException if the pointcuts cannot be read
	 */
	@Nonnull
	public static JavaAspectJCheckedCalls ofPointcuts(@Nonnull JavaAOPTestCaseSupported area,
			@Nonnull Set<String> pointcuts) {
		return new JavaAspectJCheckedCalls(callsOf(area, pointcuts::contains));
	}

	/**
	 * Reads the calls the aspect of one area checks. An aspect without a readable
	 * call would leave the area unprotected, so it refuses the run.
	 *
	 * @param area   the area
	 * @param wanted tells by its name whether to read a pointcut
	 * @return its checked calls
	 * @throws SecurityException if there are none
	 */
	@Nonnull
	private static List<CheckedCall> callsOf(@Nonnull JavaAOPTestCaseSupported area,
			@Nonnull Predicate<String> wanted) {
		String aspectName = JavaAspectJCheckedCalls.class.getPackageName() + ".adviceandpointcut.JavaAspectJ"
				+ switch (area) {
				case FILESYSTEM_INTERACTION -> "FileSystem";
				case NETWORK_CONNECTION -> "NetworkSystem";
				case COMMAND_EXECUTION -> "CommandSystem";
				case THREAD_CREATION -> "ThreadSystem";
				} + "PointcutDefinitions";
		List<CheckedCall> calls = new ArrayList<>();
		try {
			Class<?> aspect = Class.forName(aspectName, false, JavaAspectJCheckedCalls.class.getClassLoader());
			for (Method method : aspect.getDeclaredMethods()) {
				Pointcut pointcut = method.getAnnotation(Pointcut.class);
				if (pointcut != null && wanted.test(POINTCUT_METHOD.matcher(method.getName()).replaceFirst("$1"))) {
					calls.addAll(callsIn(pointcut.value()));
				}
			}
		} catch (ClassNotFoundException | LinkageError unreadable) {
			throw new SecurityException(Messages.localized("security.architecture.class.file.missing", aspectName),
					unreadable);
		}
		if (calls.isEmpty()) {
			throw new SecurityException(Messages.localized("security.architecture.class.file.missing", aspectName));
		}
		return calls;
	}

	/**
	 * Reads the calls one pointcut names.
	 *
	 * @param pointcut the text of the pointcut
	 * @return the calls
	 */
	@Nonnull
	private static List<CheckedCall> callsIn(@Nonnull String pointcut) {
		List<CheckedCall> calls = new ArrayList<>();
		Matcher call = CALL.matcher(pointcut);
		while (call.find()) {
			String parameters = call.group(3);
			calls.add(new CheckedCall(call.group(1), "new".equals(call.group(2)) ? "<init>" : call.group(2),
					Pattern.compile(",").splitAsStream(parameters).map(String::strip).filter(type -> !type.isEmpty())
							.map(type -> type.endsWith("...") ? "[L" + type.replace("...", ";") : type).toList(),
					TARGET.matcher(call.group(4)).results().map(target -> target.group(1))
							.collect(Collectors.toUnmodifiableSet())));
		}
		return calls;
	}

	/**
	 * Whether the parameter types of a method are those a pointcut names.
	 *
	 * @param wanted         the types the pointcut names, {@code ..} standing for
	 *                       any number of any type
	 * @param parameterTypes the binary names of the method's parameter types
	 * @return {@code true} if they are
	 */
	static boolean matches(@Nonnull List<String> wanted, @Nonnull List<String> parameterTypes) {
		int any = wanted.indexOf("..");
		if (any < 0) {
			return wanted.equals(parameterTypes);
		}
		if (parameterTypes.size() < any || !wanted.subList(0, any).equals(parameterTypes.subList(0, any))) {
			return false;
		}
		List<String> rest = wanted.subList(any + 1, wanted.size());
		return IntStream.rangeClosed(any, parameterTypes.size())
				.anyMatch(start -> matches(rest, parameterTypes.subList(start, parameterTypes.size())));
	}

	/**
	 * Whether any checked call has the given method name. A pointcut for every
	 * method of a type counts for that type alone.
	 *
	 * @param typeName the binary name of the class the code names
	 * @param name     the method name, {@code <init>} for a constructor
	 * @return {@code true} if one has
	 */
	public boolean hasName(@Nonnull String typeName, @Nonnull String name) {
		return calls.stream().anyMatch(call -> call.names(typeName, name));
	}

	/**
	 * Whether a pointcut names a method of a loaded class or of any type above it.
	 *
	 * @param owner          the class a call names
	 * @param name           the method name, {@code <init>} for a constructor
	 * @param parameterTypes the binary names of the parameter types
	 * @param receiver       tells whether the object it is called on is of the
	 *                       given type
	 * @return {@code true} if a direct call would be checked
	 */
	public boolean matches(@Nonnull Class<?> owner, @Nonnull String name, @Nonnull List<String> parameterTypes,
			@Nonnull Predicate<String> receiver) {
		return contains(owner.getName(), name, parameterTypes, receiver)
				|| owner.getSuperclass() != null && matches(owner.getSuperclass(), name, parameterTypes, receiver)
				|| Arrays.stream(owner.getInterfaces())
						.anyMatch(above -> matches(above, name, parameterTypes, receiver));
	}

	/**
	 * Whether a pointcut names this method of this very type.
	 *
	 * @param typeName       the binary name of the type
	 * @param name           the method name, {@code <init>} for a constructor
	 * @param parameterTypes the binary names of the parameter types
	 * @param receiver       tells whether an object the code calls the method on
	 *                       can be of the given type
	 * @return {@code true} if a direct call would be checked
	 */
	boolean contains(@Nonnull String typeName, @Nonnull String name, @Nonnull List<String> parameterTypes,
			@Nonnull Predicate<String> receiver) {
		return calls.stream()
				.anyMatch(call -> call.type().equals(typeName) && call.names(typeName, name)
						&& matches(call.parameterTypes(), parameterTypes)
						&& (call.targets().isEmpty() || call.targets().stream().anyMatch(receiver)));
	}
}
