package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.aspectj.lang.Signature;

/**
 * Remembers the woven classes the agent prepared while they loaded. In such a
 * class each checked method reference, call through {@code super} and
 * {@code super(...)} asks the Ares aspects before it runs. Only this package
 * can add a class, so student code cannot claim one is prepared.
 */
final class JavaAspectJRewrittenClasses {

	/** The kind of join point that stands for a call through {@code super}. */
	static final String SUPER_CALL = "super-call";

	/** The prepared classes, each as its class loader's identity and its name. */
	@Nonnull
	private static final Set<String> KEYS = ConcurrentHashMap.newKeySet();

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
	 * @param loader the class loader
	 * @param name   the binary name
	 */
	static void add(@Nullable ClassLoader loader, @Nonnull String name) {
		KEYS.add(key(loader, name));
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
		return "<init>".equals(signature.getName()) && contains(signature.getDeclaringType());
	}
}
