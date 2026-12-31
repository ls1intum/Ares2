package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import java.net.DatagramSocket;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.aspectj.lang.Signature;
import org.aspectj.lang.reflect.ConstructorSignature;

/**
 * Remembers the woven classes the agent prepared while they loaded. In such a
 * class each checked method reference, call through {@code super} and
 * {@code super(...)} asks the Ares aspects before it runs. Only this package
 * can add a class, so student code cannot claim one is prepared.
 */
final class JavaAspectJRewrittenClasses {

	/** The kind of join point that stands for a call through {@code super}. */
	static final String SUPER_CALL = "super-call";

	/**
	 * How the kind of join point starts that stands for the call of a method
	 * through {@code super} in one of the same name, such as its override. The name
	 * and parameter types of that one follow.
	 */
	static final String OVERRIDDEN_CALL = "overridden-call ";

	/** The prepared classes, each as its class loader's identity and its name. */
	@Nonnull
	private static final Set<String> KEYS = ConcurrentHashMap.newKeySet();

	/**
	 * The overrides whose call of the overridden method is checked, each as the key
	 * of its class followed by its name and parameter types.
	 */
	@Nonnull
	private static final Set<String> CHECKED_OVERRIDES = ConcurrentHashMap.newKeySet();

	/**
	 * The override each bridge method of the compiler calls, both by name and
	 * parameter types, the bridge after the key of its class.
	 */
	@Nonnull
	private static final Map<String, String> BRIDGES = new ConcurrentHashMap<>();

	/** Prevents creating instances of this utility class. */
	private JavaAspectJRewrittenClasses() {
	}

	/**
	 * Returns the key of a class.
	 *
	 * @param loader the class loader
	 * @param name   the binary name
	 * @return the key
	 */
	@Nonnull
	private static String key(@Nullable ClassLoader loader, @Nonnull String name) {
		return System.identityHashCode(loader) + ":" + name;
	}

	/**
	 * Remembers a class.
	 *
	 * @param loader           the class loader
	 * @param name             the binary name
	 * @param checkedOverrides the names and parameter types of its overrides whose
	 *                         call of the overridden method is checked
	 * @param bridges          the bridge methods of the compiler and the override
	 *                         each one calls
	 */
	static void add(@Nullable ClassLoader loader, @Nonnull String name, @Nonnull Set<String> checkedOverrides,
			@Nonnull Map<String, String> bridges) {
		bridges.forEach((bridge, override) -> BRIDGES.put(key(loader, name) + " " + bridge, override));
		checkedOverrides.forEach(override -> CHECKED_OVERRIDES.add(key(loader, name) + " " + override));
		KEYS.add(key(loader, name));
	}

	/**
	 * Finds the override a call can reach whose call of the overridden method is
	 * checked, in a class or in one above it. The types of the override can be
	 * narrower than those of the call, as {@code submit(String)} is for
	 * {@code submit(Object)}.
	 *
	 * @param type   the class
	 * @param method the name and parameter types of the called method
	 * @return the name and parameter types of the override, or {@code null}
	 */
	@Nullable
	static String checkedOverride(@Nonnull Class<?> type, @Nonnull String method) {
		String reached = method;
		for (Class<?> above = type; above != null; above = above.getSuperclass()) {
			String aboveKey = key(above.getClassLoader(), above.getName()) + " ";
			reached = BRIDGES.getOrDefault(aboveKey + reached, reached);
			if (CHECKED_OVERRIDES.contains(aboveKey + reached)) {
				return reached;
			}
		}
		return null;
	}

	/**
	 * Whether the agent prepared a class.
	 *
	 * @param type the class
	 * @return {@code true} if it did
	 */
	static boolean contains(@Nonnull Class<?> type) {
		return KEYS.contains(key(type.getClassLoader(), type.getName()));
	}

	/**
	 * Whether a call creates an object of a prepared class. Its {@code super(...)}
	 * call is checked with the values the library class really gets, so the values
	 * given to the student's own constructor need no check.
	 *
	 * @param signature the signature of the intercepted call
	 * @return {@code true} for a constructor of a prepared class
	 */
	static boolean isConstructorOf(@Nonnull Signature signature) {
		return signature instanceof ConstructorSignature && checksItsConstruction(signature.getDeclaringType());
	}

	/**
	 * Whether the {@code super(...)} call of a prepared class is all there is to
	 * check when an object of it is created. A datagram socket of an own class
	 * stays refused, since its methods can give Ares other answers than the JDK.
	 *
	 * @param type the class
	 * @return {@code true} if it is
	 */
	static boolean checksItsConstruction(@Nonnull Class<?> type) {
		return contains(type) && !DatagramSocket.class.isAssignableFrom(type);
	}
}
