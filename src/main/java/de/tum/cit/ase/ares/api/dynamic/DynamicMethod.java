package de.tum.cit.ase.ares.api.dynamic;

import static de.tum.cit.ase.ares.api.localization.Messages.*;

import java.lang.reflect.*;
import java.util.*;
import java.util.stream.*;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

@API(status = Status.MAINTAINED)
public class DynamicMethod<T> implements Checkable {

	static final Collector<CharSequence, ?, String> JOIN_PARAMS = Collectors.joining(", ", "(", ")"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$

	private final DynamicClass<?> owner;
	private final String name;
	private final DynamicClass<?>[] parameters;
	private final DynamicClass<T> returnType;
	private Method m;

	public DynamicMethod(DynamicClass<?> dClass, Class<T> dynamicableReturn, String mName,
			Object... dynamicableParams) {
		this(dClass, DynamicClass.toDynamic(dynamicableReturn), mName, dynamicableParams);
	}

	public DynamicMethod(DynamicClass<?> dClass, DynamicClass<T> dynamicableReturn, String mName,
			Object... dynamicableParams) {
		this.owner = Objects.requireNonNull(dClass);
		this.name = Objects.requireNonNull(mName);
		this.returnType = Objects.requireNonNull(dynamicableReturn);
		this.parameters = DynamicClass.toDynamic(Objects.requireNonNull(dynamicableParams));
	}

	/**
	 * Finds the declared method. Only one with a fitting return type is kept, so a
	 * wrong one is refused every time.
	 *
	 * @return the method
	 */
	public Method toMethod() {
		if (m == null) {
			try {
				Method found = owner.toClass().getDeclaredMethod(name, DynamicClass.resolveAll(parameters));
				found.trySetAccessible();
				if (!returnType.toClass().isAssignableFrom(found.getReturnType())) {
					throw localizedFailure("dynamics.method.return", this, returnType); //$NON-NLS-1$
				}
				m = found;
			} catch (NoSuchMethodException e) {
				throw localizedFailure(e, "dynamics.method.not_found", returnType, this); //$NON-NLS-1$
			}
		}
		return m;
	}

	/**
	 * Whether the class declares the method with a fitting return type.
	 *
	 * @return true if it does, the same answer every time
	 */
	@Override
	public boolean exists() {
		if (m == null) {
			try {
				Method found = owner.toClass().getDeclaredMethod(name, DynamicClass.resolveAll(parameters));
				found.trySetAccessible();
				if (!returnType.toClass().isAssignableFrom(found.getReturnType())) {
					return false;
				}
				m = found;
			} catch (@SuppressWarnings("unused") Exception e) {
				return false;
			}
		}
		return true;
	}

	public T invokeOn(Object o, Object... params) {
		try {
			return returnType.cast(toMethod().invoke(o, params));
		} catch (NullPointerException e) {
			throw localizedFailure(e, "dynamics.method.null", this); //$NON-NLS-1$
		} catch (IllegalAccessException e) {
			throw localizedFailure(e, "dynamics.method.access", this); //$NON-NLS-1$
		} catch (IllegalArgumentException e) {
			throw localizedFailure(e, "dynamics.method.arguments", this, descArgs(params), //$NON-NLS-1$
					o.getClass().getCanonicalName());
		} catch (InvocationTargetException e) {
			return DynamicClass.rethrowUnchecked(e.getCause());
		} catch (ClassCastException e) {
			throw localizedFailure(e, "dynamics.method.cast", this, returnType); //$NON-NLS-1$
		}
	}

	public T invokeStatic(Object... params) {
		if (!Modifier.isStatic(toMethod().getModifiers())) {
			throw localizedFailure("dynamics.method.static", this); //$NON-NLS-1$
		}
		return invokeOn(null, params);
	}

	@Override
	public String toString() {
		return owner.toString() + "." + signature(); //$NON-NLS-1$
	}

	public String signature() {
		return name + descParams(parameters);
	}

	public static String signatureOf(Method method) {
		return method.getName() + descParams(DynamicClass.toDynamic(method.getParameterTypes()));
	}

	public static String[] signatureOfAll(Method... methods) {
		return Arrays.stream(methods).map(DynamicMethod::signatureOf).toArray(String[]::new);
	}

	public static String[] signatureOfAll(DynamicMethod<?>... methods) {
		return Arrays.stream(methods).map(DynamicMethod::signature).toArray(String[]::new);
	}

	public static String[] signatureOfAll(Collection<Method> methods) {
		return methods.stream().map(DynamicMethod::signatureOf).toArray(String[]::new);
	}

	public static <T extends Object & Collection<DynamicMethod<?>>> String[] signatureOfAll(T methods) {
		return methods.stream().map(DynamicMethod::signature).toArray(String[]::new);
	}

	public static String descArgs(Object... args) {
		return Arrays.stream(args).map(x -> x == null ? null : x.getClass().getCanonicalName()).collect(JOIN_PARAMS);
	}

	public static String descParams(DynamicClass<?>... params) {
		return Arrays.stream(params).map(DynamicClass::getName).collect(JOIN_PARAMS);
	}

	@Override
	public void check(Check... checks) {
		int modifiers = toMethod().getModifiers();
		for (Check check : checks) {
			check.checkModifiers(modifiers, () -> localized("dynamics.method.name", this)); //$NON-NLS-1$
		}
	}
}
