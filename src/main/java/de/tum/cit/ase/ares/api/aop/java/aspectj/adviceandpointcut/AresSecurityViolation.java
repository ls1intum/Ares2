package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.Supplier;

/**
 * The error Ares throws when it blocks an action of student code. Besides the
 * full message it keeps the kind, action and target separately, so the report
 * can show less, or add the policy entry that would allow the action. Only
 * Ares's own checks in this package can create one; any other caller receives a
 * plain {@link SecurityException}. Each checking package holds its own copy,
 * because generated exercises copy each package separately.
 *
 * @since 2.3.0
 * @author Luka Petrovic
 */
public final class AresSecurityViolation extends SecurityException {

	/** Serialisation version. */
	private static final long serialVersionUID = 1L;

	/**
	 * What was reached for: file, network, command, thread or architecture, or
	 * uninspectable or protected where no policy entry can allow the action.
	 */
	private final String kind;

	/** What was attempted, such as read or create. */
	private final String action;

	/** What the action targeted, such as a path or host. */
	private final String target;

	/**
	 * Creates a violation; only {@link #create} calls this.
	 *
	 * @param kind    what was reached for.
	 * @param action  what was attempted.
	 * @param target  what the action targeted.
	 * @param message the full message.
	 */
	private AresSecurityViolation(String kind, String action, String target, String message) {
		super(message);
		this.kind = kind;
		this.action = action;
		this.target = target;
	}

	/**
	 * Creates a violation when called by a class of this package, which only Ares
	 * can define; any other caller receives a plain {@link SecurityException}
	 * carrying the same message, so a forged one gains nothing.
	 *
	 * @param kind    what was reached for.
	 * @param action  what was attempted.
	 * @param target  what the action targeted.
	 * @param message the full message.
	 * @return the exception to throw.
	 */
	public static SecurityException create(String kind, Object action, Object target, String message) {
		Class<?> caller = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).getCallerClass();
		if (caller == AresSecurityViolation.class || !caller.getPackageName().equals(packageName())
				|| caller.getClassLoader() != AresSecurityViolation.class.getClassLoader()) {
			return new SecurityException(message);
		}
		AresSecurityViolation violation = new AresSecurityViolation(kind, String.valueOf(action),
				String.valueOf(target), message);
		note(violation.kind, violation.action, violation.target, message);
		return violation;
	}

	/**
	 * Adds a refusal to the sink of the test this thread belongs to, unless the
	 * sink holds it already or is full, so a refusal that is caught can still be
	 * shown. Without a sink, as in a generated exercise, nothing is kept.
	 *
	 * @param refusal the kind, action, target and message.
	 */
	private static void note(String... refusal) {
		AtomicReferenceArray<String[]> sink = sinkOfThisThread();
		for (int i = 0; sink != null && i < sink.length(); i++) {
			if (sink.compareAndSet(i, null, refusal)
					|| Arrays.equals(sink.get(i), 0, refusal.length, refusal, 0, refusal.length)) {
				return;
			}
		}
	}

	/**
	 * Reads the sink from the settings the checks of this package use. If it cannot
	 * be read, only the note is lost: the action is refused either way.
	 *
	 * @return the sink, or {@code null} if nothing is collected.
	 */
	@SuppressWarnings("unchecked")
	private static AtomicReferenceArray<String[]> sinkOfThisThread() {
		try {
			Field sinks = Class.forName("de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings")
					.getDeclaredField("refusalSinks");
			sinks.setAccessible(true);
			Object ofEachThread = sinks.get(null);
			return ofEachThread == null ? null : ((Supplier<AtomicReferenceArray<String[]>>) ofEachThread).get();
		} catch (@SuppressWarnings("unused") ReflectiveOperationException unreadable) {
			return null;
		}
	}

	/**
	 * Returns this class's package name.
	 *
	 * @return the package name.
	 */
	private static String packageName() {
		return AresSecurityViolation.class.getPackageName();
	}

	/**
	 * Returns what was reached for.
	 *
	 * @return file, network, command, thread, architecture, uninspectable or
	 *         protected.
	 */
	public String kind() {
		return kind;
	}

	/**
	 * Returns what was attempted.
	 *
	 * @return the action.
	 */
	public String action() {
		return action;
	}

	/**
	 * Returns what the action targeted.
	 *
	 * @return the target.
	 */
	public String target() {
		return target;
	}
}
