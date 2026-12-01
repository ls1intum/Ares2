package de.tum.cit.ase.ares.testutilities;

import java.lang.reflect.Modifier;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.aspectj.runtime.reflect.Factory;

/**
 * Builds the join point an AspectJ advice receives for a method call, so that a
 * test can hand it to an aspect's check directly. The method need not exist
 * with that signature: the join point only records the names, the receiver and
 * the arguments.
 */
public final class AspectJJoinPoints {

	/** Prevents creating instances of this helper. */
	private AspectJJoinPoints() {
	}

	/**
	 * Builds the join point of a call to a method.
	 *
	 * @param caller         the class making the call, recorded as the source
	 *                       location
	 * @param owner          the class that declares the called method
	 * @param method         the name of the called method
	 * @param parameterTypes the parameter types of the called method
	 * @param instance       the receiver of the call, or null for a static method
	 * @param arguments      the arguments of the call
	 * @return the join point
	 */
	public static JoinPoint methodCall(Class<?> caller, Class<?> owner, String method, Class<?>[] parameterTypes,
			Object instance, Object... arguments) {
		Factory factory = new Factory(caller.getSimpleName() + ".java", caller);
		MethodSignature signature = factory.makeMethodSig(Modifier.PUBLIC, method, owner, parameterTypes,
				new String[parameterTypes.length], new Class<?>[0], void.class);
		return Factory.makeJP(factory.makeSJP(JoinPoint.METHOD_CALL, signature, 1), null, instance, arguments);
	}
}
