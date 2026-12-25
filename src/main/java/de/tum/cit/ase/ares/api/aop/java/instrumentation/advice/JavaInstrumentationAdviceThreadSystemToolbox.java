package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ForkJoinTask;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Utility class for Java instrumentation thread system security advice.
 * <p>
 * Description: Provides static methods to enforce thread system security
 * policies at runtime by checking thread system interactions (create) against
 * allowed classes and thread counts, call stack criteria, and variable
 * criteria. Uses reflection to interact with test case settings and
 * localisation utilities. Designed to prevent unauthorised thread system
 * operations during Java application execution, especially in test and
 * instrumentation scenarios.
 * <p>
 * Design Rationale: Centralizes thread system security checks for Java
 * instrumentation advice, ensuring consistent enforcement of security policies.
 * Uses static utility methods and a private constructor to prevent
 * instantiation. Reflection is used to decouple the toolbox from direct
 * dependencies on settings and localisation classes, supporting flexible and
 * dynamic test setups.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @version 2.0.0
 */
public final class JavaInstrumentationAdviceThreadSystemToolbox extends JavaInstrumentationAdviceAbstractToolbox {

	// <editor-fold desc="Constants">

	/**
	 * Sentinel class name used when a thread-task carrier exists but its task class
	 * cannot be read (reflection and Unsafe both failed). It matches no allow-list
	 * entry, so the creation is denied (fail closed) instead of silently allowed.
	 */
	@Nonnull
	private static final String UNRESOLVED_THREAD_CLASS = "<unresolved-thread-class>";

	/**
	 * The generated precompile timeout, whose worker thread is exempt like
	 * {@code TimeoutUtils}'s. Split so precompile copying, which rewrites every
	 * "de.tum.cit.ase" in this file to the exercise package, leaves it intact.
	 */
	@Nonnull
	private static final String GENERATED_STRICT_TIMEOUT = "de.tum.cit." + "ase.ares.generated.GeneratedStrictTimeout";

	/**
	 * The generated precompile failure reporting, whose bounded copying worker is
	 * exempt like the generated timeout's. Split for the same reason.
	 */
	@Nonnull
	private static final String GENERATED_FAILURE_REPORTING = "de.tum.cit."
			+ "ase.ares.generated.GeneratedFailureReporting";

	/**
	 * The loader the first generated hook registered, from its static initialiser
	 * before any test runs. Checks on the boot class path use it to find the hooks
	 * when the exercise's tests come from a child loader, as under Gradle.
	 */
	@Nonnull
	private static final java.util.concurrent.atomic.AtomicReference<ClassLoader> GENERATED_HOOK_LOADER = new java.util.concurrent.atomic.AtomicReference<>();

	/**
	 * Whether two different loaders registered a generated hook. Only one loader
	 * can hold the real hooks, so a second one means one of them is forged, and
	 * from then on no generated hook is trusted.
	 */
	@Nonnull
	private static final java.util.concurrent.atomic.AtomicBoolean CONFLICTING_HOOK_REGISTRATION = new java.util.concurrent.atomic.AtomicBoolean();

	/**
	 * Prefix for synthetic allow-list entries representing operations which create
	 * or use threads without exposing a task object to the intercepted method.
	 */
	@Nonnull
	private static final String IMPLICIT_THREAD_OPERATION_PREFIX = "<implicit-thread-op:";

	// </editor-fold>

	// <editor-fold desc="Constructor">

	/**
	 * Private constructor to prevent instantiation of this utility class.
	 * <p>
	 * Description: Throws a SecurityException if instantiation is attempted,
	 * enforcing the utility class pattern.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	private JavaInstrumentationAdviceThreadSystemToolbox() {
		throw new SecurityException(localize("security.instrumentation.utility.initialization",
				"JavaInstrumentationAdviceThreadSystemToolbox"));
	}
	// </editor-fold>

	// <editor-fold desc="Thread system methods">

	// <editor-fold desc="Command execution bypass">

	/**
	 * Checks if the current thread creation is triggered by ProcessBuilder or
	 * Runtime.exec.
	 * <p>
	 * Description: When ProcessBuilder.start() or Runtime.exec() is called, they
	 * internally create threads for process I/O handling. These thread creations
	 * should not be blocked by the Thread subsystem because the Command/Execute
	 * subsystem handles these operations. This method scans the call stack to
	 * detect if the thread creation originates from these command execution
	 * methods.
	 *
	 * @return true if thread creation is from ProcessBuilder or Runtime.exec, false
	 *         otherwise
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	private static boolean isThreadCreationFromCommandExecution() {
		// Use StackWalker for the fast lazy path; the helper short-circuits as soon as
		// a ProcessBuilder.start/startPipeline or Runtime.exec frame is observed and
		// avoids materializing the entire StackTraceElement[] array per intercepted
		// thread creation.
		return java.lang.StackWalker.getInstance().walk(frames -> frames.anyMatch(frame -> {
			String className = frame.getClassName();
			String methodName = frame.getMethodName();
			if ("java.lang.ProcessBuilder".equals(className)
					&& ("start".equals(methodName) || "startPipeline".equals(methodName))) {
				return true;
			}
			return "java.lang.Runtime".equals(className) && "exec".equals(methodName);
		}));
	}

	/**
	 * Whether Ares's own timeout or failure reporting created this thread. The
	 * newest matching frame decides: {@code TimeoutUtils} (checked before other
	 * Ares frames are skipped) and the exact generated timeout grant it only in
	 * {@code executeWithTimeout}, the exact generated failure reporting only in
	 * {@code bounded}; a student frame or the end of the stack refuses it.
	 *
	 * @param restrictedPackage the restricted (student) package prefix
	 * @return {@code true} if Ares's timeout created the thread
	 */
	private static boolean isThreadCreationFromAresTimeout(@Nullable String restrictedPackage) {
		return isThreadCreationFromAresTimeout(restrictedPackage, copiedChecksPrefix(), trustedLoader());
	}

	/**
	 * The same check, with the package prefix the copied checks live below given
	 * explicitly, so a generated hook counts only when it was loaded from where
	 * those copies are.
	 *
	 * @param restrictedPackage  the configured restricted (student) package prefix
	 * @param copiedChecksPrefix the prefix of this class's package, up to
	 *                           {@code ares.api.}
	 * @param trustedLoader      the loader the copied checks were loaded by
	 * @return {@code true} if the thread creation belongs to Ares' timeout
	 *         machinery, {@code false} otherwise
	 */
	private static boolean isThreadCreationFromAresTimeout(@Nullable String restrictedPackage,
			@Nonnull String copiedChecksPrefix, @Nonnull ClassLoader trustedLoader) {
		return java.lang.StackWalker.getInstance(java.lang.StackWalker.Option.RETAIN_CLASS_REFERENCE).walk(frames -> {
			java.util.Iterator<java.lang.StackWalker.StackFrame> iterator = frames.iterator();
			while (iterator.hasNext()) {
				java.lang.StackWalker.StackFrame frame = iterator.next();
				String className = frame.getClassName();
				if ("de.tum.cit.ase.ares.api.internal.TimeoutUtils".equals(className)) {
					return Boolean.valueOf("executeWithTimeout".equals(frame.getMethodName()));
				}
				String hook = generatedHookOf(className);
				if (hook != null) {
					if (!isTheGeneratedHook(frame.getDeclaringClass(), hook, copiedChecksPrefix, trustedLoader)) {
						return Boolean.FALSE;
					}
					if (hook.equals(className)) {
						return Boolean.valueOf(workerMethodOf(hook).equals(frame.getMethodName()));
					}
					continue;
				}
				// Ares's own infrastructure frames (this advice, internals) are never student
				// code, even when restrictedPackage is a broad prefix that nominally covers
				// them (e.g. the "de.tum.cit.ase" scope Ares' own self-tests run under).
				// Skipping them lets the walk reach the TimeoutUtils frame that legitimately
				// owns this @StrictTimeout worker.
				if (className.startsWith("de.tum.cit.ase.ares.api.")) {
					continue;
				}
				if (restrictedPackage != null && !restrictedPackage.isEmpty()
						&& className.startsWith(restrictedPackage)) {
					return Boolean.FALSE;
				}
			}
			return Boolean.FALSE;
		});
	}

	/**
	 * The package prefix this class lives below, up to {@code ares.api.}: Ares's
	 * own in Ares itself, the exercise's in a copy a precompile run made.
	 *
	 * @return the prefix, ending in a dot
	 */
	@Nonnull
	private static String copiedChecksPrefix() {
		return copiedChecksPrefix(JavaInstrumentationAdviceThreadSystemToolbox.class.getName());
	}

	/**
	 * The package prefix of a copied check's class name: everything before the
	 * checks' own fixed {@code ares.api.aop.java.} part, so an exercise package
	 * that itself contains {@code ares.api.} keeps its whole name.
	 *
	 * @param className the check's fully qualified class name.
	 * @return the prefix, ending in a dot
	 */
	@Nonnull
	static String copiedChecksPrefix(@Nonnull String className) {
		return className.substring(0, className.lastIndexOf("ares.api.aop.java."));
	}

	/**
	 * Records the loader of a generated hook, so the identity and location checks
	 * can find the hooks from the boot class path. Only the hook itself may
	 * register, from its own code, and only when it is the very hook its loader
	 * finds beside the copied checks. The first registration wins; one from another
	 * loader makes no generated hook trusted any more.
	 *
	 * @param hook the generated hook registering itself.
	 */
	public static void registerGeneratedHookLoader(@Nullable Class<?> hook) {
		acceptRegistration(hook,
				java.lang.StackWalker.getInstance(java.lang.StackWalker.Option.RETAIN_CLASS_REFERENCE).getCallerClass(),
				copiedChecksPrefix());
	}

	/**
	 * The same registration, with the package prefix the copied checks live below
	 * given explicitly, so a test can stand in for a copy a precompile run made.
	 *
	 * @param hook               the generated hook registering itself.
	 * @param copiedChecksPrefix the prefix of the copied checks' package, up to
	 *                           {@code ares.api.}
	 */
	static void registerGeneratedHookLoader(@Nullable Class<?> hook, @Nonnull String copiedChecksPrefix) {
		acceptRegistration(hook,
				java.lang.StackWalker.getInstance(java.lang.StackWalker.Option.RETAIN_CLASS_REFERENCE).getCallerClass(),
				copiedChecksPrefix);
	}

	/**
	 * Keeps a hook's loader when the hook registers itself, is a generated hook by
	 * name and is the very class its own loader finds beside the copied checks, so
	 * code that merely holds a class of that name gets nothing. A hook from a
	 * second, different loader ends all trust in generated hooks.
	 *
	 * @param hook               the class to register.
	 * @param caller             the class that called the registration.
	 * @param copiedChecksPrefix the copied checks' package prefix.
	 */
	private static void acceptRegistration(@Nullable Class<?> hook, @Nonnull Class<?> caller,
			@Nonnull String copiedChecksPrefix) {
		if (hook != null && hook == caller && hook.getClassLoader() != null
				&& hook.getName().equals(generatedHookOf(hook.getName()))
				&& isTheGeneratedHook(hook, hook.getName(), copiedChecksPrefix, hook.getClassLoader())
				&& !GENERATED_HOOK_LOADER.compareAndSet(null, hook.getClassLoader())
				&& GENERATED_HOOK_LOADER.get() != hook.getClassLoader()) {
			CONFLICTING_HOOK_REGISTRATION.set(true);
		}
	}

	/**
	 * The loader these checks were loaded by. On the boot class path, where a
	 * precompile exercise's own classes are not, it is the loader the first
	 * generated hook registered, else the application loader.
	 *
	 * @return the loader the copied checks and the generated hooks share
	 */
	@Nonnull
	private static ClassLoader trustedLoader() {
		return trustedLoader(JavaInstrumentationAdviceThreadSystemToolbox.class.getClassLoader());
	}

	/**
	 * The same choice for a given own loader: that loader, or, for the boot class
	 * path, the registered hook loader, else the application loader.
	 *
	 * @param own the checks' own loader; null on the boot class path.
	 * @return the loader the copied checks and the generated hooks share
	 */
	@Nonnull
	private static ClassLoader trustedLoader(@Nullable ClassLoader own) {
		if (own != null) {
			return own;
		}
		ClassLoader registered = GENERATED_HOOK_LOADER.get();
		return registered != null ? registered : ClassLoader.getSystemClassLoader();
	}

	/**
	 * The generated hook a class is, or is nested in, by name: the timeout or the
	 * failure reporting, the only two whose worker threads are exempt.
	 *
	 * @param className the class on the stack.
	 * @return the hook's name, or null for any other class
	 */
	@Nullable
	private static String generatedHookOf(@Nonnull String className) {
		for (String hook : new String[] { GENERATED_STRICT_TIMEOUT, GENERATED_FAILURE_REPORTING }) {
			if (hook.equals(className) || className.startsWith(hook + "$")) {
				return hook;
			}
		}
		return null;
	}

	/**
	 * The one method of a generated hook that starts its worker thread.
	 *
	 * @param hook the hook's name.
	 * @return the method's name
	 */
	@Nonnull
	private static String workerMethodOf(@Nonnull String hook) {
		return GENERATED_STRICT_TIMEOUT.equals(hook) ? "executeWithTimeout" : "bounded";
	}

	/**
	 * Whether a frame's class is, or is nested in, the very class the trusted
	 * loader finds under the hook's name, loaded beside the copied checks. A
	 * same-named class elsewhere, a failed lookup, or any class once two loaders
	 * registered a hook, before or during this check, gets nothing.
	 *
	 * @param type               the class on the stack.
	 * @param hook               the generated hook's name.
	 * @param copiedChecksPrefix the copied checks' package prefix.
	 * @param trustedLoader      the copied checks' loader.
	 * @return true only for that generated hook
	 */
	private static boolean isTheGeneratedHook(@Nonnull Class<?> type, @Nonnull String hook,
			@Nonnull String copiedChecksPrefix, @Nonnull ClassLoader trustedLoader) {
		if (CONFLICTING_HOOK_REGISTRATION.get()) {
			return false;
		}
		try {
			return outermostOf(type) == Class.forName(hook, false, trustedLoader)
					&& isBesideTheCopiedChecks(type, copiedChecksPrefix, trustedLoader)
					&& !CONFLICTING_HOOK_REGISTRATION.get();
		} catch (ClassNotFoundException | LinkageError | RuntimeException unknown) {
			return false;
		}
	}

	/**
	 * The top-level class a class is nested in, or the class itself.
	 *
	 * @param type the class.
	 * @return its outermost enclosing class
	 */
	@Nonnull
	private static Class<?> outermostOf(@Nonnull Class<?> type) {
		Class<?> outermost = type;
		while (outermost.getEnclosingClass() != null) {
			outermost = outermost.getEnclosingClass();
		}
		return outermost;
	}

	/**
	 * Whether a class sits beside the copied checks, found through the trusted
	 * loader, never the candidate's: same loader and code source location as the
	 * copied {@code Messages}, or, when that copy is on the boot class path as in
	 * the Gradle recipe, the trusted loader and a location holding the test-output
	 * copy of {@code Messages.class}.
	 *
	 * @param type               the class on the stack.
	 * @param copiedChecksPrefix the copied checks' package prefix.
	 * @param trustedLoader      the copied checks' loader.
	 * @return true when the class sits beside the copied checks
	 */
	private static boolean isBesideTheCopiedChecks(@Nonnull Class<?> type, @Nonnull String copiedChecksPrefix,
			@Nonnull ClassLoader trustedLoader) {
		try {
			String messagesName = copiedChecksPrefix + "ares.api.localization.Messages";
			Class<?> messages = Class.forName(messagesName, false, trustedLoader);
			java.security.CodeSource source = type.getProtectionDomain().getCodeSource();
			if (source == null || source.getLocation() == null) {
				return false;
			}
			if (messages.getClassLoader() == null) {
				String resource = messagesName.replace('.', '/') + ".class";
				return type.getClassLoader() == trustedLoader
						&& holdsTheCopiedChecks(trustedLoader.getResources(resource), source.getLocation(), resource);
			}
			java.security.CodeSource copied = messages.getProtectionDomain().getCodeSource();
			return type.getClassLoader() == messages.getClassLoader() && copied != null && copied.getLocation() != null
					&& source.getLocation().toExternalForm().equals(copied.getLocation().toExternalForm());
		} catch (ClassNotFoundException | java.io.IOException | LinkageError | RuntimeException unknown) {
			return false;
		}
	}

	/**
	 * Whether one of the copies a loader lists of a class file lies exactly in the
	 * given folder or JAR, so a class from there sits beside that copy.
	 *
	 * @param copies   every URL the loader lists for the class file.
	 * @param location the folder or JAR of the class on the stack.
	 * @param resource the class file's path, such as {@code a/b/C.class}.
	 * @return true when a copy lies directly in that location
	 */
	static boolean holdsTheCopiedChecks(@Nonnull java.util.Enumeration<java.net.URL> copies,
			@Nonnull java.net.URL location, @Nonnull String resource) {
		String base = location.toExternalForm();
		String expected = base.endsWith("/") ? base + resource : "jar:" + base + "!/" + resource;
		while (copies.hasMoreElements()) {
			if (copies.nextElement().toExternalForm().equals(expected)) {
				return true;
			}
		}
		return false;
	}

	@Nullable
	private static String implicitThreadOperationToken(@Nullable String declaringTypeName,
			@Nullable String methodName) {
		if (methodName == null) {
			return null;
		}
		switch (methodName) {
		case "parallelStream":
		case "parallel":
			return IMPLICIT_THREAD_OPERATION_PREFIX + methodName + ">";
		case "submit":
		case "offer":
			return "java.util.concurrent.SubmissionPublisher".equals(declaringTypeName)
					? IMPLICIT_THREAD_OPERATION_PREFIX + "SubmissionPublisher." + methodName + ">"
					: null;
		default:
			return null;
		}
	}

	private static boolean isImmediateCallerWithinRestrictedPackage(@Nullable String restrictedPackage) {
		if (restrictedPackage == null || restrictedPackage.isEmpty() || isUncheckedOutsideASupervisedTest()) {
			return false;
		}
		return java.lang.StackWalker.getInstance().walk(frames -> frames
				.map(java.lang.StackWalker.StackFrame::getClassName)
				.filter(className -> !className.startsWith("java.") && !className.startsWith("javax.")
						&& !className.startsWith("jdk.") && !className.startsWith("sun.")
						&& !className.startsWith("com.sun.") && !className.startsWith("de.tum.cit.ase.ares.api."))
				.filter(className -> IGNORE_CALLSTACK.stream().noneMatch(className::startsWith)).findFirst()
				.map(className -> className.startsWith(restrictedPackage)).orElse(Boolean.FALSE));
	}
	// </editor-fold>

	// <editor-fold desc="Variable criteria methods">

	// <editor-fold desc="Forbidden handling">

	/**
	 * Checks whether the thread limit for the class at the specified index is still
	 * available. If the count at that index is greater than zero, this method
	 * atomically decrements it and returns <code>false</code> (indicating it was
	 * allowed). If the count is zero or below, it returns <code>true</code>
	 * (indicating the class is disallowed because the quota is exhausted).
	 * <p>
	 * This method uses atomic check-and-decrement to prevent race conditions where
	 * multiple threads could pass the check simultaneously and exceed the
	 * configured thread limit.
	 *
	 * @param allowedThreadNumbers An array of permissible thread counts, parallel
	 *                             to the class array that determines which classes
	 *                             can create threads.
	 * @param index                The index corresponding to the class being
	 *                             checked.
	 * @return <code>true</code> if no more threads can be created (disallowed), or
	 *         <code>false</code> if the class is allowed to create another thread
	 *         and the count was decremented.
	 */
	private static boolean handleFoundClassIsForbidden(@Nullable int[] allowedThreadNumbers, int index) {
		if (allowedThreadNumbers == null) {
			return true;
		}
		// Use atomic check-and-decrement to prevent race conditions
		boolean successfullyDecremented = checkAndDecrementSettingsArrayValue("threadNumberAllowedToBeCreated", index);
		return !successfullyDecremented;
	}

	/**
	 * Checks if a class name is outside of the allowed paths whitelist.
	 * <p>
	 * Description: Returns true if allowedPaths not null or if the given path does
	 * not match one of the allowedPatterns.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param actualClassname      the class name of the thread being requested
	 * @param allowedThreadClasses the thread classes that are allowed to be created
	 * @param allowedThreadNumbers the number of threads allowed to be created
	 * @return true if path is forbidden; false otherwise
	 */
	private static boolean checkIfThreadIsForbidden(@Nullable ThreadTarget target,
			@Nullable String[] allowedThreadClasses, @Nullable int[] allowedThreadNumbers, boolean decrementQuota) {
		if (target == null || target.className() == null) {
			return false;
		}
		String actualClassname = target.className();
		if (allowedThreadClasses == null || allowedThreadClasses.length == 0 || allowedThreadNumbers == null
				|| allowedThreadNumbers.length == 0) {
			return true;
		}
		boolean isImplicitOperation = actualClassname.startsWith(IMPLICIT_THREAD_OPERATION_PREFIX);
		int starIndex = -1;
		for (int i = 0; i < allowedThreadClasses.length; i++) {
			@Nonnull
			String allowedClassName = allowedThreadClasses[i];
			if ("*".equals(allowedClassName)) {
				if (!isImplicitOperation) {
					starIndex = i;
				}
				continue;
			}
			boolean matches = isImplicitOperation ? actualClassname.equals(allowedClassName)
					: threadClassMatches(actualClassname, allowedClassName);
			if (matches) {
				return decrementQuota && handleFoundClassIsForbidden(allowedThreadNumbers, i);
			}
		}
		if (starIndex != -1) {
			return decrementQuota && handleFoundClassIsForbidden(allowedThreadNumbers, starIndex);
		}
		return true;
	}

	/**
	 * Checks whether an actual thread class name matches an allowed class name.
	 * <p>
	 * Description: Handles lambda expressions as a special case (both must be
	 * lambdas to match). For regular classes, uses {@code Class.forName} and
	 * {@code isAssignableFrom} to support class hierarchy matching. Falls back to
	 * exact string comparison when classes cannot be loaded (e.g. JDK internal
	 * classes).
	 *
	 * @param actualClassname  the class name from the intercepted call
	 * @param allowedClassName the class name from the security policy
	 * @return {@code true} if the actual class is covered by the allowed class
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	private static boolean threadClassMatches(@Nonnull String actualClassname, @Nonnull String allowedClassName) {
		boolean actualIsLambda = "Lambda-Expression".equals(actualClassname);
		boolean allowedIsLambda = "Lambda-Expression".equals(allowedClassName);

		if (allowedIsLambda && actualIsLambda) {
			return true;
		}
		if (allowedIsLambda || actualIsLambda) {
			return false;
		}

		try {
			// initialize=false: an assignability check does not require running the
			// classes' static initialisers, and initialising a student-controlled class
			// during a security decision would execute arbitrary code at an unexpected
			// point (and risk advice re-entrancy).
			Class<?> allowedClass = Class.forName(allowedClassName, false, ClassLoader.getSystemClassLoader());
			Class<?> actualClass = Class.forName(actualClassname, false, ClassLoader.getSystemClassLoader());
			return allowedClass.isAssignableFrom(actualClass);
		} catch (ClassNotFoundException e) {
			// Class not found via system classloader (e.g. JDK internal classes like
			// sun.nio.ch.AsynchronousChannelGroupImpl$1) - fall back to string comparison
			return allowedClassName.equals(actualClassname);
		} catch (IllegalStateException | NullPointerException e) {
			// Unexpected error during class loading - log and continue
			// Fail secure: if we can't verify the class, continue to next check
			return false;
		}
	}
	// </editor-fold>

	// <editor-fold desc="Conversion handling">

	/**
	 * Checks if a variable is a lambda expression.
	 * <p>
	 * Description: Determines if the provided variable is a lambda expression by
	 * checking if its class is synthetic and has a writeReplace() method that
	 * returns a SerializedLambda.
	 *
	 * @param variableClass the class of the variable to check
	 * @return true if the variable is a lambda expression, false otherwise
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	private static boolean isReallyLambda(@Nonnull Class<?> variableClass) {
		// Step 1: check if the class is synthetic
		if (!variableClass.isSynthetic()) {
			return false;
		}
		String className = variableClass.getName();

		// Check for common lambda patterns
		return className.contains("$$Lambda") || className.contains("$Lambda$")
				|| className.matches(".*\\$\\$Lambda\\$.*");
	}

	/**
	 * Checks if a variable is an instance of Thread.FieldHolder using reflection.
	 * <p>
	 * Description: Uses reflection to safely check if the variable is an instance
	 * of Thread.FieldHolder, avoiding direct instanceof checks that might fail in
	 * instrumentation contexts.
	 *
	 * @param variableValue the variable to check
	 * @return true if the variable is a Thread.FieldHolder instance, false
	 *         otherwise
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	private static boolean isThreadFieldHolder(@Nullable Object variableValue) {
		if (variableValue == null) {
			return false;
		}

		try {
			@Nonnull
			Class<?> variableClass = variableValue.getClass();
			@Nonnull
			String className = variableClass.getName();

			// Check if the class name matches Thread.FieldHolder pattern
			return "java.lang.Thread$FieldHolder".equals(className)
					|| className.endsWith("$FieldHolder") && className.startsWith("java.lang.Thread");
		} catch (Exception e) {
			return false;
		}
	}

	/**
	 * Extracts the task field value from a Thread.FieldHolder instance using
	 * reflection.
	 * <p>
	 * Description: Uses reflection to safely access the task field from a
	 * Thread.FieldHolder instance. First attempts standard reflection, then falls
	 * back to sun.misc.Unsafe if necessary (e.g., when strong encapsulation
	 * prevents access).
	 *
	 * @param threadFieldHolder the Thread.FieldHolder instance
	 * @return the task class name, or {@code null} when the task field is genuinely
	 *         null (a Thread subclass with an overridden {@code run()} and no
	 *         Runnable)
	 * @throws SecurityException if the task field exists but cannot be read
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Nullable
	private static String getTaskFromThreadFieldHolder(@Nonnull Object threadFieldHolder) {
		@Nonnull
		Class<?> fieldHolderClass = threadFieldHolder.getClass();

		// First, try standard reflection (preferred approach)
		try {
			Field taskField = fieldHolderClass.getDeclaredField("task");
			taskField.setAccessible(true);
			@Nullable
			Object taskValue = taskField.get(threadFieldHolder);
			if (taskValue == null) {
				// Genuinely no Runnable task: not a read failure. Return null so the caller
				// can fall back to the thread's own class instead of denying outright.
				return null;
			}
			@Nonnull
			Class<?> taskClass = taskValue.getClass();
			return isReallyLambda(taskClass) ? "Lambda-Expression" : taskClass.getName();
		} catch (NoSuchFieldException e) {
			throw new SecurityException(localize("security.advice.thread.task.reflection.error", threadFieldHolder), e);
		} catch (IllegalAccessException | InaccessibleObjectException | SecurityException e) {
			// Standard reflection failed (access restriction, or SecurityException from
			// setAccessible); try the Unsafe fallback instead of letting it escape to the
			// sentinel path and over-block an otherwise allowed thread.
		}

		// Fallback to sun.misc.Unsafe for Java versions with strong encapsulation
		try {
			Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
			Field unsafeField = unsafeClass.getDeclaredField("theUnsafe");
			unsafeField.setAccessible(true);
			Object unsafe = unsafeField.get(null);
			Method objectFieldOffsetMethod = unsafeClass.getMethod("objectFieldOffset", Field.class);
			Field taskField = fieldHolderClass.getDeclaredField("task");
			long offset = (Long) objectFieldOffsetMethod.invoke(unsafe, taskField);
			Method getObjectMethod = unsafeClass.getMethod("getObject", Object.class, long.class);
			@Nullable
			Object taskValue = getObjectMethod.invoke(unsafe, threadFieldHolder, offset);
			if (taskValue == null) {
				// Genuinely no Runnable task: not a read failure. Return null so the caller
				// can fall back to the thread's own class instead of denying outright.
				return null;
			}
			@Nonnull
			Class<?> taskClass = taskValue.getClass();
			return isReallyLambda(taskClass) ? "Lambda-Expression" : taskClass.getName();
		} catch (ClassNotFoundException e) {
			// sun.misc.Unsafe not available (restricted JVM or future Java version)
			throw new SecurityException(localize("security.advice.thread.task.reflection.error", threadFieldHolder), e);
		} catch (NoSuchFieldException | IllegalAccessException | NullPointerException | InaccessibleObjectException e) {
			throw new SecurityException(localize("security.advice.thread.task.reflection.error", threadFieldHolder), e);
		} catch (InvocationTargetException | NoSuchMethodException e) {
			throw new SecurityException(localize("security.advice.transform.path.unexpected.error"), e);
		}
	}

	/**
	 * Names a denied thread for the denial message. A lambda task is named as a
	 * lambda requested by the student method that made the denied call; the lambda
	 * itself may be written elsewhere. Any other thread keeps its class name. Only
	 * the message uses this.
	 *
	 * @param threadClassName           the thread class name enforcement checked
	 * @param threadSystemMethodToCheck the student method that made the denied call
	 * @return the thread as the message names it
	 */
	@Nonnull
	private static String describeThreadTarget(@Nonnull String threadClassName,
			@Nonnull String threadSystemMethodToCheck) {
		if ("Lambda-Expression".equals(threadClassName)) {
			return localize("security.advice.thread.lambda", threadSystemMethodToCheck);
		}
		return threadClassName;
	}

	/**
	 * Returns the class name of the Runnable task carried by a {@link Thread}, or
	 * {@code null} when the thread has no task (an overridden {@code run()}). An
	 * unreadable task fails closed. Lambda tasks resolve to
	 * {@code "Lambda-Expression"}. Reading the task directly from the receiver
	 * makes the thread check self-sufficient, so it does not depend on the
	 * FieldHolder attribute being separately readable (that field read may be
	 * skipped under strong encapsulation).
	 *
	 * @param thread the thread receiver to inspect
	 * @return the task class name, or {@code null} if there is no task
	 * @throws SecurityException if the task cannot be read
	 */
	@Nullable
	private static String threadTaskClassName(@Nonnull Thread thread) {
		Object task = readThreadTask(thread);
		if (task == null) {
			return null;
		}
		Class<?> taskClass = task.getClass();
		return isReallyLambda(taskClass) ? "Lambda-Expression" : taskClass.getName();
	}

	/**
	 * Reads the Runnable task object from a {@link Thread}, trying the modern
	 * {@code holder.task} layout first and the legacy {@code target} field as a
	 * fallback, each via reflection then Unsafe. Returns {@code null} only if the
	 * task field was read successfully and contains no task.
	 *
	 * @param thread the thread receiver to inspect
	 * @return the task object, or {@code null} if the task field is empty
	 * @throws SecurityException if no supported layout can be read
	 */
	@Nullable
	private static Object readThreadTask(@Nonnull Thread thread) {
		// Modern layout: Thread.holder.task.
		try {
			Field holderField = Thread.class.getDeclaredField("holder");
			Object holder = readField(holderField, thread);
			if (holder != null) {
				Field taskField = holder.getClass().getDeclaredField("task");
				return readField(taskField, holder);
			}
		} catch (NoSuchFieldException ignored) {
			// Not the modern layout; try the legacy field below.
		}
		// Legacy layout: Thread.target.
		try {
			Field targetField = Thread.class.getDeclaredField("target");
			return readField(targetField, thread);
		} catch (NoSuchFieldException e) {
			throw new SecurityException(localize("security.advice.thread.task.reflection.error", thread), e);
		}
	}

	/**
	 * Reads an object field via standard reflection, falling back to
	 * {@code sun.misc.Unsafe} when strong encapsulation blocks reflective access,
	 * so the overridden-run() detection still works on a locked-down runtime.
	 * Returns {@code null} only when a successful read yields null. Failure of both
	 * mechanisms is denied rather than being confused with an empty field.
	 *
	 * @param field the field to read
	 * @param owner the instance to read it from
	 * @return the field value, or {@code null} if the field contains null
	 * @throws SecurityException if neither access mechanism can read the field
	 */
	@Nullable
	private static Object readField(@Nonnull Field field, @Nonnull Object owner) {
		try {
			field.setAccessible(true);
			return field.get(owner);
		} catch (IllegalAccessException | InaccessibleObjectException | SecurityException ignored) {
			// Fall back to Unsafe below (a SecurityException from setAccessible must not
			// escape and turn into an over-block of an otherwise allowed thread).
		}
		try {
			Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
			Field theUnsafe = unsafeClass.getDeclaredField("theUnsafe");
			theUnsafe.setAccessible(true);
			Object unsafe = theUnsafe.get(null);
			Method objectFieldOffset = unsafeClass.getMethod("objectFieldOffset", Field.class);
			long offset = (Long) objectFieldOffset.invoke(unsafe, field);
			Method getObject = unsafeClass.getMethod("getObject", Object.class, long.class);
			return getObject.invoke(unsafe, owner, offset);
		} catch (ClassNotFoundException | NoSuchFieldException | NoSuchMethodException | IllegalAccessException
				| InvocationTargetException | InaccessibleObjectException | NullPointerException e) {
			throw new SecurityException(localize("security.advice.thread.task.reflection.error", owner), e);
		}
	}

	/**
	 * Converts a variable value to its class name.
	 * <p>
	 * Description: Returns null when the value is null or cannot be resolved. If
	 * the variable is a lambda expression, returns "Lambda-Expression". Otherwise,
	 * returns the class name of the variable.
	 */
	@Nullable
	private static String variableToClassname(@Nullable Object variableValue) {
		try {
			if (variableValue == null) {
				return null;
			} else if (isThreadFieldHolder(variableValue)) {
				return getTaskFromThreadFieldHolder(variableValue);
			} else if (variableValue instanceof Thread thread) {
				// Resolve the thread's effective class from the receiver itself so the check
				// does not depend on the FieldHolder attribute being separately readable. When
				// the thread carries a Runnable task, that task's class identifies it;
				// otherwise the thread's own class does (an overridden run()). The FieldHolder
				// attribute resolves to the same task class and is de-duplicated, so the quota
				// is consumed once. Must precede the Runnable branch because Thread implements
				// Runnable.
				String taskClassName = threadTaskClassName(thread);
				return taskClassName != null ? taskClassName : thread.getClass().getName();
			} else if (variableValue instanceof Runnable || variableValue instanceof Callable<?>
					|| variableValue instanceof ForkJoinTask<?> || variableValue instanceof CompletableFuture<?>
					|| variableValue instanceof Supplier<?> || variableValue instanceof Function<?, ?>
					|| variableValue instanceof BiFunction<?, ?, ?> || variableValue instanceof CompletionStage<?>) {
				@Nonnull
				Class<?> variableClass = variableValue.getClass();
				return isReallyLambda(variableClass) ? "Lambda-Expression" : variableClass.getName();
			} else {
				return null;
			}
		} catch (SecurityException ignored) {
			// A thread-task carrier whose task class could not be read must not pass
			// silently; return a sentinel that matches no allow-list entry so the creation
			// is denied (fail closed).
			return UNRESOLVED_THREAD_CLASS;
		}
	}

	@Nullable
	static String resolveThreadClass(@Nonnull Thread thread) {
		return variableToClassname(thread);
	}

	// </editor-fold>

	// <editor-fold desc="Violation analysis">

	/**
	 * Collects the resolved thread-class names from a variable, recursing into
	 * arrays and Lists. Used to de-duplicate candidates across parameters, the
	 * receiver, and attributes so the thread-number quota is consumed at most once
	 * per distinct class per interception.
	 *
	 * @param observedVariable the variable to resolve
	 * @param out              the accumulator of distinct class names
	 */
	private static void collectThreadClassNames(@Nullable Object observedVariable, @Nonnull Set<String> out) {
		if (observedVariable == null || observedVariable instanceof byte[] || observedVariable instanceof Byte[]) {
			return;
		} else if (observedVariable.getClass().isArray()) {
			for (int i = 0; i < Array.getLength(observedVariable); i++) {
				collectThreadClassNames(Array.get(observedVariable, i), out);
			}
		} else if (observedVariable instanceof List<?>) {
			// List is an interface; only iterate trusted JDK lists.
			requireTrustedRuntimeType(observedVariable);
			for (Object element : (List<?>) observedVariable) {
				collectThreadClassNames(element, out);
			}
		} else {
			String className = variableToClassname(observedVariable);
			if (className != null) {
				out.add(className);
			}
		}
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Check methods">

	/**
	 * Validates a thread system interaction against security policies.
	 * <p>
	 * Description: Verifies that the specified action (create) complies with
	 * allowed threads and call stack criteria. Throws SecurityException if a policy
	 * violation is detected.
	 *
	 * @param action            the thread system action being performed
	 * @param declaringTypeName the fully qualified class name of the caller
	 * @param methodName        the name of the method invoked
	 * @param methodSignature   the method signature descriptor
	 * @param attributes        optional method attributes
	 * @param parameters        optional method parameters
	 * @param instance          the receiver object of the intercepted call; may be
	 *                          null
	 * @throws SecurityException if unauthorised access is detected
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	public static void checkThreadSystemInteraction(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull String methodSignature, @Nullable Object[] attributes,
			@Nullable Object[] parameters, @Nullable Object instance) {
		// Re-entrancy guard: the advice body performs file work and stack walks that
		// lazily load JDK classes; loading those re-enters the advice on the same
		// thread, causing ClassCircularityError and unbounded recursion. Skip nested
		// invocations (trusted Ares internals); enforce only the outermost one.
		if (!enterAdvice()) {
			return;
		}
		try {
			checkThreadSystemInteractionImpl(action, declaringTypeName, methodName, methodSignature, attributes,
					parameters, instance, null);
		} finally {
			exitAdvice();
		}
	}

	/**
	 * Checks a thread the JDK will start for a file method, before the call.
	 * Without a grant, Ares refuses before a JDK class is set up. A grant can still
	 * fail a later thread check and break that class. This check uses no quota. The
	 * caller holds the advice guard.
	 *
	 * @param threadClassName   the class of the thread's task
	 * @param declaringTypeName the file method's class
	 * @param methodName        the file method
	 * @param methodSignature   its signature
	 * @throws SecurityException if the policy forbids that thread
	 */
	static void checkThreadTheJdkStartsFor(@Nonnull String threadClassName, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull String methodSignature) {
		checkThreadSystemInteractionImpl("create", declaringTypeName, methodName, methodSignature, null, null, null,
				threadClassName);
	}

	/**
	 * Performs the thread check behind {@link #checkThreadSystemInteraction}.
	 *
	 * @param action             the raw action
	 * @param declaringTypeName  the method's class
	 * @param methodName         its name
	 * @param methodSignature    its signature
	 * @param attributes         receiver fields, or {@code null}
	 * @param parameters         call arguments, or {@code null}
	 * @param instance           the receiver, or {@code null}
	 * @param threadTheJdkStarts the task class of a thread the JDK will start, or
	 *                           {@code null} to find the threads in the arguments
	 */
	private static void checkThreadSystemInteractionImpl(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull String methodSignature, @Nullable Object[] attributes,
			@Nullable Object[] parameters, @Nullable Object instance, @Nullable String threadTheJdkStarts) {
		// <editor-fold desc="Get information from settings">
		@Nullable
		final String aopMode = getValueFromSettings("aopMode");
		if (aopMode == null || aopMode.isEmpty() || !"INSTRUMENTATION".equals(aopMode)) {
			return;
		}
		@Nullable
		final String restrictedPackage = getValueFromSettings("restrictedPackage");
		if (restrictedPackage == null || restrictedPackage.isEmpty() || isUncheckedOutsideASupervisedTest()) {
			return;
		}
		@Nullable
		final String[] allowedClasses = getValueFromSettings("allowedListedClasses");

		@Nullable
		final String[] threadClassAllowedToBeCreated = getValueFromSettings("threadClassAllowedToBeCreated");
		int threadClassAllowedToBeCreatedSize = threadClassAllowedToBeCreated == null ? 0
				: threadClassAllowedToBeCreated.length;
		@Nullable
		final int[] threadNumberAllowedToBeCreated = getValueFromSettings("threadNumberAllowedToBeCreated");
		int threadNumberAllowedToBeCreatedSize = threadNumberAllowedToBeCreated == null ? 0
				: threadNumberAllowedToBeCreated.length;

		if (threadNumberAllowedToBeCreatedSize != threadClassAllowedToBeCreatedSize) {
			throw new SecurityException(localize("security.advice.thread.allowed.size",
					threadNumberAllowedToBeCreatedSize, threadClassAllowedToBeCreatedSize));
		}
		// </editor-fold>
		// <editor-fold desc="Get information from attributes">
		@Nonnull
		final String fullMethodSignature = declaringTypeName + "." + methodName + methodSignature;
		// </editor-fold>
		// <editor-fold desc="Skip if thread creation is triggered by ProcessBuilder or
		// Runtime.exec">
		// When ProcessBuilder.start() or Runtime.exec() is called, they internally
		// create threads
		// for process I/O handling. These threads should not be blocked by the Thread
		// subsystem
		// because the Command/Execute subsystem will check these operations.
		if (isThreadCreationFromCommandExecution() || isThreadCreationFromAresTimeout(restrictedPackage)
				|| isJdkShellFolderHandOffWithoutStudentCode()) {
			return;
		}
		// </editor-fold>
		// <editor-fold desc="Check callstack">
		@Nullable
		String threadSystemMethodToCheck = (restrictedPackage == null) ? null
				: checkIfCallstackCriteriaIsViolated(restrictedPackage, allowedClasses, declaringTypeName, methodName);
		if (threadSystemMethodToCheck == null) {
			return;
		}
		@Nullable
		String studentCalledMethod = findFirstMethodOutsideOfRestrictedPackage(restrictedPackage);
		boolean noAllowRuleConfigured = threadClassAllowedToBeCreated == null
				|| threadClassAllowedToBeCreated.length == 0 || threadNumberAllowedToBeCreated == null
				|| threadNumberAllowedToBeCreated.length == 0;
		boolean decrementQuota = threadTheJdkStarts == null && !"manipulate".equals(action);
		// </editor-fold>
		// <editor-fold desc="Check thread targets (quota counted once per distinct
		// class)">
		// Resolve every thread-class candidate from the parameters, the receiver, and
		// the
		// receiver's attributes into a single de-duplicated set, then check each
		// distinct
		// class exactly once. De-duplication keeps the thread-number quota correct: the
		// previous design scanned parameters and attributes separately, so a task
		// reached
		// through both decremented the quota twice. A call that creates no thread
		// resolves
		// no class and therefore consumes nothing. Both thread ignore maps are empty,
		// so no
		// per-method ignore filtering applies here.
		@Nonnull
		Set<String> threadClassNames = new LinkedHashSet<>();
		if (threadTheJdkStarts != null) {
			threadClassNames.add(threadTheJdkStarts);
		}
		String recordedThreadClass = !decrementQuota && instance instanceof Thread
				? JavaInstrumentationThreadSystemCallSite.getRecordedThreadClass((Thread) instance)
				: null;
		if (parameters != null) {
			for (Object parameter : parameters) {
				collectThreadClassNames(parameter, threadClassNames);
			}
		}
		if (recordedThreadClass != null) {
			threadClassNames.add(recordedThreadClass);
		} else {
			collectThreadClassNames(instance, threadClassNames);
		}
		if (attributes != null) {
			for (Object attribute : attributes) {
				collectThreadClassNames(attribute, threadClassNames);
			}
		}
		if (threadClassNames.isEmpty()) {
			@Nullable
			String implicitOperationToken = implicitThreadOperationToken(declaringTypeName, methodName);
			if (implicitOperationToken != null && isImmediateCallerWithinRestrictedPackage(restrictedPackage)) {
				threadClassNames.add(implicitOperationToken);
			}
		}
		for (String threadClassName : threadClassNames) {
			if (checkIfThreadIsForbidden(new ThreadTarget(threadClassName), threadClassAllowedToBeCreated,
					threadNumberAllowedToBeCreated, decrementQuota)) {
				throw AresSecurityViolation.create("thread", action, threadClassName,
						localize("security.advice.illegal.thread.execution", threadSystemMethodToCheck,
								localizeAction(action),
								describeThreadTarget(threadClassName, threadSystemMethodToCheck),
								describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
								buildDenialReason("thread", action, noAllowRuleConfigured)));
			}
		}
		if (decrementQuota && instance instanceof Thread) {
			JavaInstrumentationThreadSystemCallSite.recordAllowedThread((Thread) instance,
					variableToClassname(instance));
		}
		// </editor-fold>
	}
	// </editor-fold>

	// </editor-fold>
}
