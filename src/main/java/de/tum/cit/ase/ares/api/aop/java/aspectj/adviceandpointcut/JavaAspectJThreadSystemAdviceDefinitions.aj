package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

//<editor-fold desc="imports">

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.AbstractCollection;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.SubmissionPublisher;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

import javax.annotation.Nullable;
import javax.annotation.Nonnull;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.Signature;
import org.aspectj.lang.reflect.CodeSignature;
import org.aspectj.lang.reflect.ConstructorSignature;
import org.aspectj.lang.reflect.MethodSignature;
import org.aspectj.runtime.reflect.Factory;
//</editor-fold>

@SuppressWarnings("AopLanguageInspection")
public aspect JavaAspectJThreadSystemAdviceDefinitions extends JavaAspectJAbstractAdviceDefinitions {

	// <editor-fold desc="Constants">



	/**
	 * Sentinel class name used when a thread-task carrier exists but its task class
	 * cannot be read (reflection and Unsafe both failed). It matches no allow-list
	 * entry, so the creation is denied (fail closed) instead of silently allowed.
	 */
	@Nonnull
	private static final String UNRESOLVED_THREAD_CLASS = "<unresolved-thread-class>";

	/**
	 * The generated hook that prepares every test, the only class that may renew
	 * the thread numbers. The name is split so the copy step does not rewrite it.
	 */
	private static final String GENERATED_TEST_GATE = "de.tum.cit." + "ase.ares.generated.GeneratedTestGate";

	/**
	 * The generated class that ends the test JVM when code of a timed-out test
	 * keeps running. Its own threads are exempt. The name is split like the others.
	 */
	private static final String GENERATED_ABANDONED_RUN = "de.tum.cit."
			+ "ase.ares.generated.GeneratedAbandonedRun";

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
	private static final String GENERATED_FAILURE_REPORTING = "de.tum.cit." + "ase.ares.generated.GeneratedFailureReporting";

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
	 * Weak identity map from admitted Thread receivers to their effective task class.
	 * The recorded class survives Thread.exit() clearing the task field and is
	 * revalidated against every active policy rather than preserving stale permission.
	 */
	private static final ReferenceQueue<Thread> ALLOWED_THREAD_CLASSES_QUEUE = new ReferenceQueue<>();
	private static final Map<WeakReference<Thread>, String> ALLOWED_THREAD_CLASSES = new HashMap<>();
	// </editor-fold>

	private static String getRecordedThreadClass(Thread thread) {
		synchronized (ALLOWED_THREAD_CLASSES) {
			removeClearedThreadEntries();
			for (Map.Entry<WeakReference<Thread>, String> entry : ALLOWED_THREAD_CLASSES.entrySet()) {
				if (entry.getKey().get() == thread) {
					return entry.getValue();
				}
			}
			return null;
		}
	}

	private static void recordAllowedThread(Thread thread, String threadClassName) {
		if (threadClassName == null) {
			return;
		}
		synchronized (ALLOWED_THREAD_CLASSES) {
			removeClearedThreadEntries();
			Iterator<WeakReference<Thread>> iterator = ALLOWED_THREAD_CLASSES.keySet().iterator();
			while (iterator.hasNext()) {
				if (iterator.next().get() == thread) {
					iterator.remove();
				}
			}
			ALLOWED_THREAD_CLASSES.put(new WeakReference<>(thread, ALLOWED_THREAD_CLASSES_QUEUE), threadClassName);
		}
	}

	private static void removeClearedThreadEntries() {
		Reference<? extends Thread> clearedReference;
		while ((clearedReference = ALLOWED_THREAD_CLASSES_QUEUE.poll()) != null) {
			ALLOWED_THREAD_CLASSES.remove(clearedReference);
		}
	}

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
		// thread creation. Mirrors JavaInstrumentationAdviceThreadSystemToolbox.
		return java.lang.StackWalker.getInstance().walk(frames -> frames.anyMatch(frame -> {
			String className = frame.getClassName();
			String methodName = frame.getMethodName();
			// Check for ProcessBuilder.start() and ProcessBuilder.startPipeline()
			if ("java.lang.ProcessBuilder".equals(className)
					&& ("start".equals(methodName) || "startPipeline".equals(methodName))) {
				return true;
			}
			// Check for Runtime.exec()
			return "java.lang.Runtime".equals(className) && "exec".equals(methodName);
		}));
	}

	/**
	 * Whether Ares's own timeout or failure reporting created this thread. The
	 * newest matching frame decides: {@code TimeoutUtils} (checked before other
	 * Ares frames are skipped) and the exact generated timeout grant it only in
	 * {@code executeWithTimeout}, the exact generated failure reporting only in
	 * {@code bounded}; a student frame or the end of the stack refuses it. Ares's
	 * own frames are never student code, even when a broad restricted package covers
	 * them, as in Ares's own tests, so they are passed over to reach the frame that
	 * decides.
	 *
	 * @param restrictedPackage the restricted (student) package prefix
	 * @return {@code true} if Ares's timeout created the thread
	 */
	private static boolean isThreadCreationFromAresTimeout(@Nullable String restrictedPackage) {
		return isThreadCreationFromAresTimeout(restrictedPackage, copiedChecksPrefix(), trustedLoader());
	}

	/**
	 * The same check, with the package prefix the copied checks live below given
	 * explicitly, so a generated hook counts only when it was loaded from
	 * where those copies are.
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
				if ("de.tum.cit.ase.ares.api.internal.AbandonedRun".equals(className)
						&& "startOwnThread".equals(frame.getMethodName())) {
					return Boolean.TRUE;
				}
				if ("de.tum.cit.ase.ares.api.internal.TimeoutUtils".equals(className)
						&& !frame.getMethodName().contains("_aroundBody")) {
					return Boolean.valueOf("executeWithTimeout".equals(frame.getMethodName()));
				}
				String hook = generatedHookOf(className);
				if (hook != null) {
					if (!isTheGeneratedHook(frame.getDeclaringClass(), hook, copiedChecksPrefix, trustedLoader)) {
						return Boolean.FALSE;
					}
					if (hook.equals(className) && !frame.getMethodName().contains("_aroundBody")) {
						return Boolean.valueOf(workerMethodOf(hook).equals(frame.getMethodName()));
					}
					continue;
				}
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
		return copiedChecksPrefix(JavaAspectJThreadSystemAdviceDefinitions.class.getName());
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
	 * finds beside the copied checks. The first registration wins; one from
	 * another loader makes no generated hook trusted any more.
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
				&& (GENERATED_TEST_GATE.equals(hook.getName())
						|| hook.getName().equals(generatedHookOf(hook.getName())))
				&& isTheGeneratedHook(hook, hook.getName(), copiedChecksPrefix, hook.getClassLoader())
				&& !GENERATED_HOOK_LOADER.compareAndSet(null, hook.getClassLoader())
				&& GENERATED_HOOK_LOADER.get() != hook.getClassLoader()) {
			CONFLICTING_HOOK_REGISTRATION.set(true);
		}
	}

	/**
	 * Gives the next test the policy's thread numbers again. Only the generated
	 * hook that prepares the tests may ask, from its own code; any other caller
	 * changes nothing.
	 */
	public static void renewThreadNumbersForTheNextTest() {
		Class<?> caller = java.lang.StackWalker.getInstance(java.lang.StackWalker.Option.RETAIN_CLASS_REFERENCE)
				.getCallerClass();
		if (GENERATED_TEST_GATE.equals(caller.getName())
				&& isTheGeneratedHook(caller, GENERATED_TEST_GATE, copiedChecksPrefix(), trustedLoader())) {
			renewThreadNumbers();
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
		return trustedLoader(JavaAspectJThreadSystemAdviceDefinitions.class.getClassLoader());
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
	 * The generated class a class is, or is nested in, by name: the timeout, the
	 * failure reporting or the abandoned run, the only ones whose threads are
	 * exempt.
	 *
	 * @param className the class on the stack.
	 * @return the hook's name, or null for any other class
	 */
	@Nullable
	private static String generatedHookOf(@Nonnull String className) {
		for (String hook : new String[] { GENERATED_STRICT_TIMEOUT, GENERATED_FAILURE_REPORTING,
				GENERATED_ABANDONED_RUN }) {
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
		if (GENERATED_ABANDONED_RUN.equals(hook)) {
			return "startOwnThread";
		}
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
	 * the Gradle recipe, the trusted loader and a location holding the
	 * test-output copy of {@code Messages.class}.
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
			return type.getClassLoader() == messages.getClassLoader() && copied != null
					&& copied.getLocation() != null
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

	/**
	 * Prefix marking the synthetic thread-class token of an implicit thread
	 * operation (one that performs thread-system work without passing an explicit
	 * thread-task class). Such tokens are governed by the normal allow-list/quota
	 * check, but are never matched by the {@code "*"} wildcard, so a broad
	 * allow-list cannot silently permit them.
	 */
	private static final String IMPLICIT_THREAD_OPERATION_PREFIX = "<implicit-thread-op:";

	/**
	 * The class whose parallel array operations run on the common fork-join pool.
	 */
	private static final String ARRAYS_CLASS = "java.util.Arrays";

	/**
	 * The JDK collections that hold their own elements, so iterating one runs no
	 * other code. Ares searches only these for tasks: any other collection, such as
	 * a wrapper from {@code Collections.unmodifiableList}, a {@code subList} or a
	 * {@code TreeSet}, whose range views compare with the comparator of the
	 * supervised code, could hand the iteration to that code while the check is in
	 * progress.
	 */
	private static final Set<String> PLAIN_COLLECTION_CLASSES = Set.of("java.util.ArrayList", "java.util.LinkedList",
			"java.util.ArrayDeque", "java.util.Vector", "java.util.PriorityQueue", "java.util.HashSet",
			"java.util.LinkedHashSet", "java.util.Arrays$ArrayList",
			"java.util.ImmutableCollections$List12", "java.util.ImmutableCollections$ListN",
			"java.util.ImmutableCollections$Set12", "java.util.ImmutableCollections$SetN",
			"java.util.Collections$EmptyList", "java.util.Collections$EmptySet", "java.util.Collections$SingletonList",
			"java.util.Collections$SingletonSet", "java.util.concurrent.CopyOnWriteArrayList",
			"java.util.concurrent.CopyOnWriteArraySet", "java.util.concurrent.ConcurrentLinkedQueue",
			"java.util.concurrent.ConcurrentLinkedDeque", "java.util.concurrent.ArrayBlockingQueue",
			"java.util.concurrent.LinkedBlockingQueue", "java.util.concurrent.LinkedBlockingDeque");

	/**
	 * Tells whether a collection is one of {@link #PLAIN_COLLECTION_CLASSES}, by its
	 * exact class, which the JVM's own class loader defined, or the batch Ares
	 * itself handed a pool, which code that forwards it passes on.
	 *
	 * @param collection the collection
	 * @return whether iterating it runs only that JDK class or Ares' own
	 */
	private static boolean isPlainCollection(@Nonnull Object collection) {
		Class<?> type = collection.getClass();
		return type == GuardedBatch.class
				|| type.getClassLoader() == null && PLAIN_COLLECTION_CLASSES.contains(type.getName());
	}

	/**
	 * The pool methods that take a collection of tasks to run. Only their arguments
	 * are read as a collection of tasks, each task counting once; in other calls
	 * only a plain list is searched, so a set such as the result value of
	 * {@code submit} stays a plain value.
	 */
	private static final Set<String> TASK_COLLECTION_OPERATIONS = Set.of("invokeAll", "invokeAny",
			"invokeAllUninterruptibly");

	/**
	 * The class whose methods make a stream from a {@code Spliterator}. With their
	 * last argument {@code true} the stream runs in parallel, which counts as the
	 * {@code <implicit-thread-op:parallel>} operation; otherwise they start no
	 * thread.
	 */
	private static final String STREAM_SUPPORT_CLASS = "java.util.stream.StreamSupport";

	/**
	 * Tells whether a call makes a stream without starting a thread: through
	 * {@link #STREAM_SUPPORT_CLASS} a sequential one, or through {@code concat} one
	 * of two streams of the JDK. If such a stream is parallel, it was checked when
	 * it became so. A stream class of the supervised code could claim to be
	 * parallel, so joining one is checked.
	 *
	 * @param declaringTypeName the method's class
	 * @param methodName        its name
	 * @param parameters        the call arguments, or {@code null}
	 * @return whether the call needs no check
	 */
	private static boolean makesAStreamWithoutThreads(@Nullable String declaringTypeName, @Nullable String methodName,
			@Nullable Object[] parameters) {
		if (declaringTypeName == null || !declaringTypeName.startsWith("java.util.stream.")) {
			return false;
		}
		if ("concat".equals(methodName)) {
			for (Object stream : parameters == null ? new Object[0] : parameters) {
				if (stream != null && !isStreamOfTheJdk(stream.getClass())) {
					return false;
				}
			}
			return true;
		}
		return STREAM_SUPPORT_CLASS.equals(declaringTypeName) && (parameters == null || parameters.length == 0
				|| !Boolean.TRUE.equals(parameters[parameters.length - 1]));
	}

	/**
	 * Tells whether a class is one of the JDK's own streams. A proxy class runs code
	 * of whoever made it, even if it is in the JDK's package.
	 *
	 * @param type the class of a stream
	 * @return whether the JDK wrote it
	 */
	private static boolean isStreamOfTheJdk(@Nonnull Class<?> type) {
		return type.getClassLoader() == null && "java.util.stream".equals(type.getPackageName())
				&& !java.lang.reflect.Proxy.isProxyClass(type);
	}

	/**
	 * Tells whether a thread is a virtual thread of the JDK, matched by its exact
	 * class, since Java 17 knows none.
	 *
	 * @param thread the thread
	 * @return whether it is one
	 */
	private static boolean isJdkVirtualThread(@Nullable Object thread) {
		return thread != null && thread.getClass().getClassLoader() == null
				&& VIRTUAL_THREAD_CLASS.equals(thread.getClass().getName());
	}

	/** The JDK's class of virtual threads. */
	private static final String VIRTUAL_THREAD_CLASS = "java.lang.VirtualThread";

	/**
	 * Reads the task of a virtual thread, which keeps it inside its continuation
	 * rather than where a platform thread does.
	 *
	 * @param thread the virtual thread
	 * @return its task
	 * @throws NoSuchFieldException if this JDK keeps the task elsewhere
	 * @throws SecurityException    if a field cannot be read
	 */
	@Nullable
	private static Object readVirtualThreadTask(@Nonnull Thread thread) throws NoSuchFieldException {
		Object continuation = readField(thread.getClass().getDeclaredField("cont"), thread);
		Object body = readField(continuation.getClass().getSuperclass().getDeclaredField("target"), continuation);
		return readField(body.getClass().getDeclaredField("val$task"), body);
	}

	/**
	 * The {@code CompletableFuture} steps that run a function on another thread,
	 * each with the position of that function among the arguments. The function's
	 * class counts, never the future's.
	 */
	private static final Map<String, Integer> COMPLETION_STEPS = Map.ofEntries(Map.entry("completeAsync", 0),
			Map.entry("thenAcceptAsync", 0), Map.entry("thenRunAsync", 0), Map.entry("thenComposeAsync", 0),
			Map.entry("whenCompleteAsync", 0), Map.entry("handleAsync", 0), Map.entry("exceptionallyAsync", 0),
			Map.entry("exceptionallyComposeAsync", 0), Map.entry("thenAcceptBothAsync", 1),
			Map.entry("runAfterBothAsync", 1), Map.entry("applyToEitherAsync", 1), Map.entry("acceptEitherAsync", 1),
			Map.entry("runAfterEitherAsync", 1));

	/**
	 * The {@code CompletableFuture} methods that wait on the JDK's timer thread,
	 * each with the class of the task the JDK gives that thread.
	 */
	private static final Map<String, String> COMPLETION_TIMERS = Map.of("orTimeout",
			"java.util.concurrent.CompletableFuture$Timeout", "completeOnTimeout",
			"java.util.concurrent.CompletableFuture$DelayedCompleter");

	/**
	 * Tells whether a call is one of {@link #COMPLETION_STEPS} or
	 * {@link #COMPLETION_TIMERS}.
	 *
	 * @param methodName the method
	 * @param instance   the receiver, or {@code null}
	 * @return whether it is one
	 */
	private static boolean isCompletionStep(@Nonnull String methodName, @Nullable Object instance) {
		return instance instanceof CompletionStage<?>
				&& (COMPLETION_STEPS.containsKey(methodName) || COMPLETION_TIMERS.containsKey(methodName));
	}

	/**
	 * Returns the function a completion step runs.
	 *
	 * @param methodName the step
	 * @param parameters its arguments, or {@code null}
	 * @return the function, or {@code null} for a timer or a call the JDK will
	 *         reject for lack of one
	 */
	@Nullable
	private static Object functionOfStep(@Nonnull String methodName, @Nullable Object[] parameters) {
		Integer position = COMPLETION_STEPS.get(methodName);
		return position == null || parameters == null || parameters.length <= position ? null : parameters[position];
	}

	/**
	 * The functions of counted steps that the code may hand to a pool, one entry for
	 * each step, held weakly and compared by identity. The entry of a step that is
	 * never handed over stays, but each used up a unit of the policy, which limits
	 * them.
	 */
	private static final List<WeakReference<Object>> WAITING_STEP_FUNCTIONS = new ArrayList<>();

	/**
	 * Remembers the function of a counted step that gets an executor, since that may
	 * hand the step to a pool, which must not count it again.
	 *
	 * @param methodName the step
	 * @param parameters its arguments, or {@code null}
	 */
	private static void rememberWaitingFunction(@Nonnull String methodName, @Nullable Object[] parameters) {
		Object function = functionOfStep(methodName, parameters);
		if (function != null && parameters[parameters.length - 1] instanceof Executor) {
			synchronized (WAITING_STEP_FUNCTIONS) {
				WAITING_STEP_FUNCTIONS.add(new WeakReference<>(function));
			}
		}
	}

	/**
	 * Tells whether the code hands a counted step to a pool, which uses up the entry
	 * of that step. Only the JDK's own step classes are looked at, so the code
	 * cannot hand over the function itself this way.
	 *
	 * @param methodName the called method
	 * @param parameters its arguments
	 * @return whether this is such a step, so it was counted
	 */
	private static boolean handsOverACountedStep(@Nonnull String methodName, @Nonnull Object[] parameters) {
		if (!"execute".equals(methodName) || parameters.length != 1 || parameters[0] == null
				|| !parameters[0].getClass().getName().startsWith(COMPLETABLE_FUTURE_STEP_PREFIX)) {
			return false;
		}
		Object function = unwrapExact(parameters[0], parameters[0].getClass().getName(), "fn");
		synchronized (WAITING_STEP_FUNCTIONS) {
			WAITING_STEP_FUNCTIONS.removeIf(waiting -> waiting.get() == null);
			for (int i = 0; function != null && i < WAITING_STEP_FUNCTIONS.size(); i++) {
				if (WAITING_STEP_FUNCTIONS.get(i).get() == function) {
					WAITING_STEP_FUNCTIONS.remove(i);
					return true;
				}
			}
			return false;
		}
	}

	/**
	 * Names the class a completion step counts by: that of its function, whatever
	 * kind of function it is, or that of the timer task.
	 *
	 * @param methodName the step
	 * @param parameters its arguments, or {@code null}
	 * @return the class, or {@code null} for a step without a function
	 */
	@Nullable
	private static String completionStepClass(@Nonnull String methodName, @Nullable Object[] parameters) {
		if (COMPLETION_TIMERS.containsKey(methodName)) {
			return COMPLETION_TIMERS.get(methodName);
		}
		Object function = functionOfStep(methodName, parameters);
		if (function == null) {
			return null;
		}
		return isReallyLambda(function.getClass()) ? "Lambda-Expression" : function.getClass().getName();
	}

	/**
	 * Tells whether a call is a bulk operation of a {@code ConcurrentHashMap}, such
	 * as {@code forEach}, {@code searchKeys} or {@code reduceValuesToLong}.
	 *
	 * @param methodName the method
	 * @param instance   the receiver, or {@code null}
	 * @return whether it is one
	 */
	private static boolean isConcurrentMapOperation(@Nonnull String methodName, @Nullable Object instance) {
		return instance instanceof ConcurrentHashMap<?, ?> && (methodName.startsWith("forEach")
				|| methodName.startsWith("search") || methodName.startsWith("reduce"));
	}

	/**
	 * Tells whether a bulk operation of a {@code ConcurrentHashMap} stays on the
	 * calling thread: it takes no threshold, or the largest one, which no map
	 * reaches.
	 *
	 * @param methodName the method
	 * @param parameters its arguments, or {@code null}
	 * @param instance   the receiver, or {@code null}
	 * @return whether it starts no thread
	 */
	private static boolean isSequentialMapOperation(@Nonnull String methodName, @Nullable Object[] parameters,
			@Nullable Object instance) {
		return isConcurrentMapOperation(methodName, instance) && (parameters == null || parameters.length == 0
				|| !(parameters[0] instanceof Long threshold) || threshold == Long.MAX_VALUE);
	}

	/**
	 * The {@code Arrays} methods that may run on several threads. They count as the
	 * {@code <implicit-thread-op:parallel>} operation, like {@code Stream.parallel},
	 * so a policy allows them with the same token.
	 */
	private static final Set<String> PARALLEL_ARRAY_OPERATIONS = Set.of("parallelSort", "parallelPrefix",
			"parallelSetAll");

	/**
	 * The class of the thread a {@code java.util.Timer} starts when it is built. A
	 * new timer counts as one thread of this class, as instrumentation sees that
	 * thread start; the tasks scheduled on it start no thread.
	 */
	private static final String TIMER_THREAD_CLASS = "java.util.TimerThread";

	/**
	 * The thread class a new {@code java.net.http.HttpClient} counts as. Each
	 * client starts one selector thread when it is built, which instrumentation
	 * sees under this name too.
	 */
	private static final String HTTP_CLIENT_CLASS = "java.net.http.HttpClient";

	/**
	 * Tells whether a join point builds a JDK {@code HttpClient}, through
	 * {@code HttpClient.newHttpClient()} or the build of a JDK client builder.
	 *
	 * @param joinPoint the intercepted call
	 * @return whether it builds such a client
	 */
	private static boolean isHttpClientCreation(@Nonnull JoinPoint joinPoint) {
		String methodName = joinPoint.getSignature().getName();
		if ("newHttpClient".equals(methodName)) {
			return HTTP_CLIENT_CLASS.equals(joinPoint.getSignature().getDeclaringTypeName());
		}
		Object builder = joinPoint.getTarget();
		return "build".equals(methodName) && builder != null
				&& "java.net.http".equals(builder.getClass().getModule().getName());
	}

	/**
	 * Tells whether a join point builds a {@code java.util.Timer} or a subclass,
	 * which starts the timer's thread at once.
	 *
	 * @param joinPoint the intercepted call
	 * @return whether it builds a timer
	 */
	private static boolean isTimerConstruction(@Nonnull JoinPoint joinPoint) {
		return joinPoint.getSignature() instanceof ConstructorSignature constructor
				&& java.util.Timer.class.isAssignableFrom(constructor.getDeclaringType());
	}


	/**
	 * Returns the per-operation sentinel token for an implicit thread operation
	 * intercepted with no resolvable thread-task class
	 * ({@code Collection.parallelStream}, {@code BaseStream.parallel},
	 * {@code SubmissionPublisher.submit/offer}), or
	 * {@code null} if the intercepted method is not such an operation.
	 *
	 * @param declaringTypeName the declaring type of the intercepted method
	 * @param methodName the intercepted method name
	 * @return the sentinel token, or {@code null}
	 */
	@Nullable
	private static String implicitThreadOperationToken(@Nullable String declaringTypeName, @Nullable String methodName) {
		if (methodName == null) {
			return null;
		}
		if (STREAM_SUPPORT_CLASS.equals(declaringTypeName)) {
			return IMPLICIT_THREAD_OPERATION_PREFIX + "parallel>";
		}
		if (ARRAYS_CLASS.equals(declaringTypeName)) {
			return PARALLEL_ARRAY_OPERATIONS.contains(methodName) ? IMPLICIT_THREAD_OPERATION_PREFIX + "parallel>"
					: null;
		}
		switch (methodName) {
		case "concat":
			return IMPLICIT_THREAD_OPERATION_PREFIX + "parallel>";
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

	/**
	 * Tells whether a call publishes an item: it names {@code SubmissionPublisher}
	 * itself, or one of its methods on a class below it. An override with narrower
	 * types is not such a method, but what it publishes through {@code super} is.
	 *
	 * @param called the called method
	 * @return whether it publishes an item
	 */
	private static boolean isPublication(@Nonnull Signature called) {
		if (!(called instanceof MethodSignature method)
				|| !SubmissionPublisher.class.isAssignableFrom(called.getDeclaringType())) {
			return false;
		}
		return called.getDeclaringType() == SubmissionPublisher.class || Arrays
				.stream(SubmissionPublisher.class.getMethods())
				.anyMatch(published -> published.getName().equals(method.getName())
						&& Arrays.equals(published.getParameterTypes(), method.getParameterTypes()));
	}

	/**
	 * Tells whether a call names a {@code submit} or {@code offer} the supervised
	 * code wrote in a publisher class. Neither the publisher nor its fields are work
	 * such a call starts; what its body publishes is checked there. A publisher that
	 * is an executor or a completion service as well can start its argument, so it
	 * does not count here.
	 *
	 * @param called the called method
	 * @return whether it is such a method
	 */
	private static boolean isOwnPublisherMethod(@Nonnull Signature called) {
		Class<?> type = called.getDeclaringType();
		return ("submit".equals(called.getName()) || "offer".equals(called.getName()))
				&& SubmissionPublisher.class.isAssignableFrom(type) && !isPublication(called)
				&& !java.util.concurrent.Executor.class.isAssignableFrom(type)
				&& !java.util.concurrent.CompletionService.class.isAssignableFrom(type);
	}

	/**
	 * Returns {@code true} when the first non-infrastructure frame on the current
	 * stack is restricted-package (student) code. Used to attribute an implicit
	 * thread operation to the student only when the student invoked it directly: a
	 * woven harness or JDK helper that itself performs the operation while running
	 * under student code is the immediate caller and is therefore not blamed on the
	 * student. JDK, Ares-infrastructure and ignored frames are skipped because
	 * student code can never declare those namespaces.
	 *
	 * @param restrictedPackage the configured restricted (student) package prefix
	 * @return {@code true} if the immediate non-infrastructure caller is student code
	 */
	private static boolean isImmediateCallerWithinRestrictedPackage(@Nullable String restrictedPackage) {
		if (restrictedPackage == null || restrictedPackage.isEmpty()) {
			return false;
		}
		return java.lang.StackWalker.getInstance().walk(frames -> {
			java.util.Iterator<java.lang.StackWalker.StackFrame> iterator = frames.iterator();
			while (iterator.hasNext()) {
				String className = iterator.next().getClassName();
				if (className.startsWith("java.") || className.startsWith("javax.") || className.startsWith("jdk.")
						|| className.startsWith("sun.") || className.startsWith("com.sun.")
						|| className.startsWith("de.tum.cit.ase.ares.api.")) {
					continue;
				}
				boolean ignorable = false;
				for (String ignore : IGNORE_CALLSTACK) {
					if (className.startsWith(ignore)) {
						ignorable = true;
						break;
					}
				}
				if (ignorable) {
					continue;
				}
				return className.startsWith(restrictedPackage);
			}
			return Boolean.FALSE;
		});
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
		if (successfullyDecremented) {
			COUNTED_NOW.get().add(index);
		}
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
	 * @param decrementQuota       {@code true} to consume the per-class creation quota
	 *                             on a match (creation); {@code false} to check
	 *                             membership only without decrementing (manipulation
	 *                             such as notify/wait, which is not a creation and so
	 *                             must not exhaust the creation quota)
	 * @return true if path is forbidden; false otherwise
	 */
	private static boolean checkIfThreadIsForbidden(@Nullable ThreadTarget target, @Nullable String[] allowedThreadClasses, @Nullable int[] allowedThreadNumbers, boolean decrementQuota) {
		if (target == null || target.className() == null) {
			return false;
		}
		String actualClassname = target.className();
		if (allowedThreadClasses == null || allowedThreadClasses.length == 0 || allowedThreadNumbers == null || allowedThreadNumbers.length == 0) {
			return true;
		}
		int index = allowanceIndex(actualClassname, allowedThreadClasses);
		return index < 0 || decrementQuota && handleFoundClassIsForbidden(allowedThreadNumbers, index);
	}

	/**
	 * Finds the policy entry a thread class counts as: the first one that names it,
	 * otherwise the wildcard {@code *}. An operation that starts threads unseen
	 * counts only by its own entry, which the wildcard never replaces.
	 *
	 * @param actualClassname      the class or operation
	 * @param allowedThreadClasses the classes the policy names
	 * @return the position of the entry, or -1 if there is none
	 */
	private static int allowanceIndex(@Nonnull String actualClassname, @Nonnull String[] allowedThreadClasses) {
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
				return i;
			}
		}
		return starIndex;
	}

	/**
	 * Tells whether the policy still allows a thread of a class.
	 *
	 * @param actualClassname      the class
	 * @param allowedThreadClasses the classes the policy names, or {@code null}
	 * @param allowedThreadNumbers how many are left of each, or {@code null}
	 * @return whether its entry has a unit left
	 */
	private static boolean hasUnitLeft(@Nonnull String actualClassname, @Nullable String[] allowedThreadClasses,
			@Nullable int[] allowedThreadNumbers) {
		if (allowedThreadClasses == null || allowedThreadNumbers == null) {
			return false;
		}
		int index = allowanceIndex(actualClassname, allowedThreadClasses);
		return index >= 0 && allowedThreadNumbers[index] > 0;
	}

	/**
	 * Lists the thread classes in the fields of a publisher, such as the thread
	 * that subscribed first, if the policy has a unit left for each. Publishing
	 * then counts by them, so policies that name these classes instead of the
	 * publishing method keep working.
	 *
	 * @param attributes           the field values
	 * @param allowedThreadClasses the classes the policy names, or {@code null}
	 * @param allowedThreadNumbers how many are left of each, or {@code null}
	 * @return the classes, or none if one of them has no unit left
	 */
	@Nonnull
	private static Set<String> payingFieldClasses(@Nonnull Object[] attributes, @Nullable String[] allowedThreadClasses,
			@Nullable int[] allowedThreadNumbers) {
		Set<String> classNames = new LinkedHashSet<>();
		for (Object attribute : attributes) {
			collectThreadClassNames(attribute, classNames);
		}
		return classNames.stream().allMatch(name -> hasUnitLeft(name, allowedThreadClasses, allowedThreadNumbers))
				? classNames
				: Set.of();
	}

	/**
	 * Checks whether an actual thread class name matches an allowed class name.
	 * <p>
	 * Description: Handles lambda expressions as a special case (both must be
	 * lambdas to match). For regular classes, uses {@code Class.forName} and
	 * {@code isAssignableFrom} to support class hierarchy matching. Falls back
	 * to exact string comparison when classes cannot be loaded.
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
			return allowedClassName.equals(actualClassname);
		} catch (IllegalStateException | NullPointerException e) {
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
		return className.contains("$$Lambda") ||
				className.contains("$Lambda$") ||
				className.matches(".*\\$\\$Lambda\\$.*");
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
			return className.equals("java.lang.Thread$FieldHolder") ||
					className.endsWith("$FieldHolder") && className.startsWith("java.lang.Thread");
		} catch (Exception e) {
			return false;
		}
	}

	/**
	 * Extracts the task field value from a Thread.FieldHolder instance using
	 * reflection.
	 * <p>
	 * Description: Uses reflection to safely access the task field from a
	 * Thread.FieldHolder instance, handling potential access restrictions.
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

		// First, try standard reflection (preferred; avoids Unsafe where possible).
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
			Class<?> taskClass = countedTaskClass(taskValue);
			return isReallyLambda(taskClass) ? "Lambda-Expression" : taskClass.getName();
		} catch (NoSuchFieldException e) {
			throw new SecurityException(localize("security.advice.transform.path.exception.detail", threadFieldHolder), e);
		} catch (IllegalAccessException | InaccessibleObjectException | SecurityException e) {
			// Standard reflection failed (access restriction, or SecurityException from
			// setAccessible); try the Unsafe fallback instead of letting it escape to the
			// sentinel path and over-block an otherwise allowed thread.
		}

		// Fallback to sun.misc.Unsafe for runtimes with strong encapsulation.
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
				return null;
			}
			@Nonnull
			Class<?> taskClass = countedTaskClass(taskValue);
			return isReallyLambda(taskClass) ? "Lambda-Expression" : taskClass.getName();
		} catch (NoSuchFieldException | IllegalAccessException | NullPointerException
				| InaccessibleObjectException e) {
			throw new SecurityException(localize("security.advice.transform.path.exception.detail", threadFieldHolder), e);
		} catch (ClassNotFoundException | InvocationTargetException | NoSuchMethodException e) {
			throw new SecurityException(localize("security.advice.transform.path.unexpected.error"), e);
		}
	}

	/**
	 * The prefix of the JDK's own {@code CompletableFuture} steps, each of which
	 * runs one function it was given.
	 */
	private static final String COMPLETABLE_FUTURE_STEP_PREFIX = "java.util.concurrent.CompletableFuture$";

	/** How the JDK names the tasks {@code ForkJoinTask.adapt} wraps others in. */
	private static final String ADAPTED_TASK_PREFIX = "java.util.concurrent.ForkJoinTask$Adapted";

	/** The fields in which such a task keeps the one it wraps. */
	private static final Set<String> ADAPTED_TASK_FIELDS = Set.of("runnable", "callable");

	/**
	 * Reads the task inside one that {@code ForkJoinTask.adapt} or
	 * {@code adaptInterruptible} made.
	 *
	 * @param adapted the wrapping task
	 * @return the task it runs
	 * @throws SecurityException if it cannot be read
	 */
	@Nonnull
	private static Object adaptedTask(@Nonnull Object adapted) {
		for (Field field : adapted.getClass().getDeclaredFields()) {
			Object task = ADAPTED_TASK_FIELDS.contains(field.getName()) ? readField(field, adapted) : null;
			if (task != null) {
				return task;
			}
		}
		throw new SecurityException(localize("security.advice.thread.task.reflection.error", adapted.getClass()));
	}

	/**
	 * Returns the class a task counts by: its own, or, for one of the JDK's
	 * {@code CompletableFuture} steps, the class of the function the step runs, so
	 * the policy names the class the supervised code wrote. A step without such a
	 * function counts by its own class. An adapted fork-join task counts by the
	 * task it wraps.
	 *
	 * @param task the task
	 * @return the class to look up in the policy
	 */
	@Nonnull
	private static Class<?> countedTaskClass(@Nonnull Object task) {
		String className = task.getClass().getName();
		if (className.startsWith(ADAPTED_TASK_PREFIX) && task.getClass().getClassLoader() == null) {
			return countedTaskClass(adaptedTask(task));
		}
		Object function = className.startsWith(COMPLETABLE_FUTURE_STEP_PREFIX)
				? unwrapExact(task, className, "fn")
				: null;
		return function == null ? task.getClass() : function.getClass();
	}

	/**
	 * Builds the reason of a refused thread. When an entry of the policy covers the
	 * thread, only its number can have refused it, so the reason says that its
	 * limit is used up instead of that no entry exists.
	 *
	 * @param threadClassName       the refused thread class
	 * @param action                the raw action
	 * @param allowedThreadClasses  the classes the policy allows
	 * @param allowedThreadNumbers  how many more of each it allows
	 * @param noAllowRuleConfigured whether the policy has no entry for threads
	 * @return the reason
	 */
	@Nonnull
	private static String denialReasonOf(@Nonnull String threadClassName, @Nonnull String action,
			@Nullable String[] allowedThreadClasses, @Nullable int[] allowedThreadNumbers,
			boolean noAllowRuleConfigured) {
		return checkIfThreadIsForbidden(new ThreadTarget(threadClassName), allowedThreadClasses, allowedThreadNumbers,
				false) ? buildDenialReason("thread", action, noAllowRuleConfigured)
						: localize("security.advice.denial.reason.limit.used.up.thread");
	}

	/**
	 * Names a denied thread for the denial message. A lambda task is named as a
	 * lambda requested by the student method that made the denied call; the lambda
	 * itself may be written elsewhere. Any other thread keeps its class name. Only
	 * the message uses this.
	 *
	 * @param threadClassName     the thread class name enforcement checked
	 * @param systemMethodToCheck the student method that made the denied call
	 * @return the thread as the message names it
	 */
	@Nonnull
	private static String describeThreadTarget(@Nonnull String threadClassName, @Nonnull String systemMethodToCheck) {
		if ("Lambda-Expression".equals(threadClassName)) {
			return localize("security.advice.thread.lambda", systemMethodToCheck);
		}
		return threadClassName;
	}

	/**
	 * Returns the class name of the Runnable task carried by a {@link Thread}, or
	 * {@code null} when the thread has no task (an overridden {@code run()}). An
	 * unreadable task fails closed. Lambda tasks resolve to
	 * {@code "Lambda-Expression"}.
	 * Reading the task directly from the receiver makes the thread check
	 * self-sufficient, so it does not depend on the FieldHolder attribute being
	 * separately readable (that field read may be skipped under strong
	 * encapsulation).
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
		Class<?> taskClass = countedTaskClass(task);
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
			if (isJdkVirtualThread(thread)) {
				return readVirtualThreadTask(thread);
			}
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
			throw new SecurityException(localize("security.advice.transform.path.exception.detail", thread), e);
		}
	}

	/**
	 * Reads an object field via standard reflection, falling back to
	 * {@code sun.misc.Unsafe} when strong encapsulation blocks reflective access, so
	 * the overridden-run() detection still works on a locked-down runtime. Returns
	 * {@code null} only when a successful read yields null. Failure of both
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
			throw new SecurityException(localize("security.advice.transform.path.exception.detail", owner), e);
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
			} else if (variableValue instanceof Runnable || variableValue instanceof Callable<?> || variableValue instanceof ForkJoinTask<?> || variableValue instanceof CompletableFuture<?> || variableValue instanceof Supplier<?> || variableValue instanceof Function<?, ?> || variableValue instanceof BiFunction<?, ?, ?> || variableValue instanceof CompletionStage<?>) {
				@Nonnull
				Class<?> variableClass = countedTaskClass(variableValue);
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

	// </editor-fold>

	// <editor-fold desc="Violation analysis">

	/**
	 * Tells whether the fields of a receiver say nothing about what a call starts:
	 * a thread runs its own class or the task it was given, an executor gets its
	 * task as an argument, and an operation with a policy entry of its own runs no
	 * task from a field. Any other receiver may keep the task it starts, also a
	 * thread that was given a task and overrides {@code run}.
	 *
	 * @param instance      the receiver, or {@code null}
	 * @param implicitToken the policy entry the operation counts as, or
	 *                      {@code null}
	 * @return whether its fields are not searched for tasks
	 */
	private static boolean fieldsNameNoStartedThread(@Nullable Object instance, @Nullable String implicitToken) {
		if (instance instanceof Thread thread) {
			return !overridesRun(thread) || threadTaskClassName(thread) == null;
		}
		return implicitToken != null || instance instanceof java.util.concurrent.Executor;
	}

	/**
	 * Tells whether a thread's class has a {@code run} of its own, which need not
	 * run the task the thread was given.
	 *
	 * @param thread the thread
	 * @return whether {@code run} is not one of the JDK's, or cannot be found
	 */
	private static boolean overridesRun(@Nonnull Thread thread) {
		try {
			return thread.getClass().getMethod("run").getDeclaringClass().getClassLoader() != null;
		} catch (NoSuchMethodException unknown) {
			return true;
		}
	}

	/**
	 * Lists each distinct thread class once, and a class among the tasks of
	 * {@code invokeAll} or {@code invokeAny} once per such task, so every task of a
	 * batch uses one allowance of its class.
	 *
	 * @param distinct        the distinct classes found
	 * @param taskOccurrences the class of each task in the batch, repeats included
	 * @return the classes to check, in order
	 */
	private static List<String> withEachTaskOccurrence(@Nonnull Set<String> distinct,
			@Nonnull List<String> taskOccurrences) {
		List<String> checked = new ArrayList<>();
		for (String className : distinct) {
			int occurrences = Math.max(1, Collections.frequency(taskOccurrences, className));
			for (int i = 0; i < occurrences; i++) {
				checked.add(className);
			}
		}
		return checked;
	}

	/**
	 * Collects the thread-class names a value resolves to. A value that is itself a
	 * task counts as one and is not searched further, even if it is a list or set;
	 * arrays and plain JDK lists are searched for tasks, any other list is skipped.
	 *
	 * @param observedVariable the value to resolve
	 * @param out              the class names found so far, one per task in a batch
	 */
	private static void collectThreadClassNames(@Nullable Object observedVariable, @Nonnull Collection<String> out) {
		if (observedVariable == null || observedVariable instanceof byte[] || observedVariable instanceof Byte[]) {
			return;
		}
		if (observedVariable.getClass().isArray()) {
			for (int i = 0; i < Array.getLength(observedVariable); i++) {
				collectThreadClassNames(Array.get(observedVariable, i), out);
			}
			return;
		}
		String className = variableToClassname(observedVariable);
		if (className != null) {
			out.add(className);
			return;
		}
		if (observedVariable instanceof List<?> list && isPlainCollection(list)) {
			for (Object element : list) {
				collectThreadClassNames(element, out);
			}
		}
	}

	/**
	 * Collects the tasks of one argument of {@code invokeAll} or {@code invokeAny},
	 * one entry per task. A collection of tasks is read only if it is a plain JDK
	 * collection, and refused otherwise, since iterating it could run code of the
	 * supervised code while the check is in progress; each task in it counts by its
	 * own class.
	 *
	 * @param argument the argument
	 * @param out      the class of each task found so far
	 * @param caller   the supervised method that made the call, for the refusal
	 * @param call     the call, for the refusal
	 */
	private static void collectTaskBatch(@Nullable Object argument, @Nonnull Collection<String> out,
			@Nonnull String caller, @Nonnull String call) {
		if (!(argument instanceof Collection<?> tasks)) {
			collectThreadClassNames(argument, out);
			return;
		}
		if (!isPlainCollection(tasks)) {
			String collection = tasks.getClass().getName();
			throw AresSecurityViolation.create(UNINSPECTABLE, "inspect", collection,
					localize("security.advice.thread.collection.not.plain", caller, call, collection));
		}
		for (Object task : tasks) {
			collectThreadClassNames(task, out);
		}
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Stable task hand-over">

	/**
	 * The tasks validated for the pool calls of the supervised code this thread is
	 * in, newest first, by identity with how often each may still be handed on.
	 */
	private static final ThreadLocal<Deque<IdentityHashMap<Object, int[]>>> TASK_SCOPES = ThreadLocal
			.withInitial(ArrayDeque::new);

	/**
	 * The tasks handed to the pool for an {@code invokeAll} or {@code invokeAny}
	 * call: exactly the ones the check validated, read from its copy. Each time the
	 * pool takes the next task, the given collection's own iterator, read alongside,
	 * must still yield the same task at that place, or the call is refused. A
	 * collection whose iterator reads a snapshot shows no later change.
	 */
	private static final class GuardedBatch extends AbstractCollection<Object> {

		/** The collection the supervised code handed over, a plain JDK one. */
		private final Collection<?> given;

		/** The tasks the check validated, in the order it read them. */
		private final Object[] validated;

		/**
		 * Builds the batch.
		 *
		 * @param given     the collection the supervised code handed over
		 * @param validated the tasks the check validated
		 */
		private GuardedBatch(@Nonnull Collection<?> given, @Nonnull Object[] validated) {
			this.given = given;
			this.validated = validated;
		}

		/**
		 * Hands out the validated tasks, each only while the given collection's own
		 * iterator still yields it at that place.
		 *
		 * @return an iterator over the validated tasks
		 */
		@Override
		public Iterator<Object> iterator() {
			return new Iterator<>() {

				/** The place of the next task. */
				private int next;

				/** The given collection, read alongside the validated tasks. */
				private final Iterator<?> live = given.iterator();

				/**
				 * Tells whether a task is left.
				 *
				 * @return whether a task is left
				 */
				@Override
				public boolean hasNext() {
					return next < validated.length;
				}

				/**
				 * Hands out the next validated task.
				 *
				 * @return the task
				 */
				@Override
				public Object next() {
					if (!hasNext()) {
						throw new NoSuchElementException();
					}
					requireUnchanged(live, validated[next]);
					return validated[next++];
				}
			};
		}

		/**
		 * Counts the validated tasks.
		 *
		 * @return how many there are
		 */
		@Override
		public int size() {
			return validated.length;
		}

		/**
		 * Refuses the call when the given collection's iterator does not yield the
		 * validated task next, or reports that the collection was changed.
		 *
		 * @param live     the iterator over the given collection
		 * @param expected the validated task at this place
		 */
		private static void requireUnchanged(@Nonnull Iterator<?> live, @Nonnull Object expected) {
			try {
				if (!live.hasNext() || live.next() != expected) {
					throw changedBatch(null);
				}
			} catch (ConcurrentModificationException changed) {
				throw changedBatch(changed);
			}
		}

		/**
		 * Builds the refusal of a batch that changed after it was checked, reported
		 * like any other task Ares could not inspect.
		 *
		 * @param cause what the collection reported, or {@code null}
		 * @return the refusal
		 */
		@Nonnull
		private static SecurityException changedBatch(@Nullable Throwable cause) {
			SecurityException refusal = AresSecurityViolation.create(UNINSPECTABLE, "inspect", "invokeAll or invokeAny",
					localize("security.advice.thread.batch.changed"));
			if (cause != null) {
				refusal.initCause(cause);
			}
			return refusal;
		}
	}

	/**
	 * Copies each plain JDK collection among the arguments once, so the check and
	 * the pool see the same tasks. Any other argument is kept as it is.
	 *
	 * @param parameters the arguments
	 * @return the arguments with each plain collection replaced by its copy
	 */
	@Nonnull
	private static Object[] snapshotTaskCollections(@Nonnull Object[] parameters) {
		Object[] snapshot = parameters.clone();
		for (int i = 0; i < snapshot.length; i++) {
			if (snapshot[i] instanceof Collection<?> tasks && isPlainCollection(tasks)) {
				snapshot[i] = new ArrayList<Object>(tasks);
			}
		}
		return snapshot;
	}

	/**
	 * Counts the tasks a check validated, by identity: the entries of the copied
	 * collections of {@code invokeAll} or {@code invokeAny}, or else each argument
	 * that is itself a task.
	 *
	 * @param parameters              the arguments the check read
	 * @param taskCollectionOperation whether the call is {@code invokeAll} or
	 *                                {@code invokeAny}
	 * @return each validated task with how often it was validated
	 */
	@Nonnull
	private static IdentityHashMap<Object, int[]> validatedTasks(@Nonnull Object[] parameters,
			boolean taskCollectionOperation) {
		IdentityHashMap<Object, int[]> validated = new IdentityHashMap<>();
		for (Object parameter : parameters) {
			if (taskCollectionOperation && parameter instanceof Collection<?> tasks && isPlainCollection(tasks)) {
				tasks.forEach(task -> countValidated(validated, task));
			} else if (!taskCollectionOperation && variableToClassname(parameter) != null) {
				countValidated(validated, parameter);
			}
		}
		return validated;
	}

	/**
	 * Adds one validated occurrence of a task.
	 *
	 * @param validated the validated tasks so far
	 * @param task      the task
	 */
	private static void countValidated(@Nonnull IdentityHashMap<Object, int[]> validated, @Nullable Object task) {
		if (task != null) {
			validated.computeIfAbsent(task, ignored -> new int[1])[0]++;
		}
	}

	/**
	 * Uses up one hand-over of a task validated for the innermost pool call of this
	 * thread.
	 *
	 * @param task the task the pool is given
	 * @return whether it was validated and not yet handed on as often
	 */
	private static boolean consumeHandOver(@Nullable Object task) {
		IdentityHashMap<Object, int[]> remaining = TASK_SCOPES.get().peek();
		int[] count = remaining == null || task == null ? null : remaining.get(task);
		if (count == null || count[0] == 0) {
			return false;
		}
		count[0]--;
		return true;
	}

	/**
	 * Removes the JDK's own wrappers around a task, a {@code FutureTask} and a
	 * {@code RunnableAdapter}, each matched by its exact class and read without
	 * running any code of the value; anything else is returned as it is.
	 *
	 * @param value the value a pool hook returned
	 * @return the task inside the wrappers, or the value itself
	 */
	@Nullable
	private static Object unwrapJdkTaskWrappers(@Nullable Object value) {
		Object task = unwrapExact(value, "java.util.concurrent.FutureTask", "callable");
		return unwrapExact(task, "java.util.concurrent.Executors$RunnableAdapter", "task");
	}

	/**
	 * Reads the wrapped value of a JDK wrapper of exactly the given class, or
	 * returns the value as it is when it is of another class.
	 *
	 * @param value     the value
	 * @param className the exact class of the wrapper
	 * @param fieldName the field that holds the wrapped value
	 * @return the wrapped value, the value itself, or {@code null} if unreadable
	 */
	@Nullable
	private static Object unwrapExact(@Nullable Object value, @Nonnull String className, @Nonnull String fieldName) {
		if (value == null || value.getClass().getClassLoader() != null || !className.equals(value.getClass().getName())) {
			return value;
		}
		try {
			return readField(value.getClass().getDeclaredField(fieldName), value);
		} catch (NoSuchFieldException | SecurityException e) {
			return null;
		}
	}

	/**
	 * Marks, in a task scope, a JDK {@code FutureTask} a pool hook already returned
	 * for a validated task, so a hook that only passes it on does not use up a
	 * second hand-over.
	 */
	private static final int[] HANDED_OVER = new int[1];

	/**
	 * Tells whether a hook returned this JDK {@code FutureTask} already in the
	 * innermost pool call of this thread. A {@code FutureTask} runs once, however
	 * often it is handed on.
	 *
	 * @param returned the task a pool hook returned
	 * @return whether it was handed over before
	 */
	private static boolean wasHandedOver(@Nullable Object returned) {
		IdentityHashMap<Object, int[]> remaining = TASK_SCOPES.get().peek();
		return remaining != null && returned != null && remaining.get(returned) == HANDED_OVER;
	}

	/**
	 * Records a JDK {@code FutureTask}, matched by its exact class, that a hook
	 * returned for a validated task in the innermost pool call of this thread.
	 *
	 * @param returned the task the hook returned
	 */
	private static void rememberHandOver(@Nullable Object returned) {
		IdentityHashMap<Object, int[]> remaining = TASK_SCOPES.get().peek();
		if (remaining != null && returned != null && returned.getClass().getClassLoader() == null
				&& "java.util.concurrent.FutureTask".equals(returned.getClass().getName())) {
			remaining.putIfAbsent(returned, HANDED_OVER);
		}
	}

	/**
	 * Checks the task a pool hook of the supervised code returned. It passes when it
	 * is the JDK's own task, a JDK {@code FutureTask} a hook already returned in the
	 * pool call this thread is in, as when one hook delegates to another, or wraps a
	 * task validated for that call, using up one hand-over of it; otherwise it is
	 * checked like any other thread creation.
	 *
	 * @param thisJoinPoint the execution of the hook
	 * @param returned      the task the hook returned
	 * @param given         the JDK's own task the hook was given, or {@code null}
	 */
	public void checkHandedOverTask(@Nonnull JoinPoint thisJoinPoint, @Nullable Object returned,
			@Nullable Object given) {
		if (given != null && returned == given || wasHandedOver(returned)) {
			return;
		}
		if (consumeHandOver(unwrapJdkTaskWrappers(returned))) {
			rememberHandOver(returned);
			return;
		}
		if (!enterAdvice()) {
			return;
		}
		try {
			checkThreadSystemInteractionImpl("create", thisJoinPoint, true, new Object[] { returned }, false, null);
		} finally {
			exitAdvice();
		}
	}

	/**
	 * Checks a pool call of the supervised code that hands over tasks, and returns
	 * the tasks it validated, or {@code null} when the check did not run to the end.
	 *
	 * @param thisJoinPoint the call
	 * @param parameters    the arguments the check reads
	 * @return the validated tasks by identity, or {@code null}
	 */
	@Nullable
	private IdentityHashMap<Object, int[]> checkTaskHandOver(@Nonnull JoinPoint thisJoinPoint,
			@Nonnull Object[] parameters) {
		if (!enterAdvice()) {
			return null;
		}
		try {
			Object[] outcome = new Object[1];
			checkThreadSystemInteractionImpl("create", thisJoinPoint, true, parameters, true, outcome);
			@SuppressWarnings("unchecked")
			IdentityHashMap<Object, int[]> validated = (IdentityHashMap<Object, int[]>) outcome[0];
			return validated;
		} finally {
			exitAdvice();
		}
	}

	/**
	 * Checks an {@code invokeAll} or {@code invokeAny} call of the supervised code
	 * on a copy of its tasks. When the check passes, opens the call's task scope,
	 * which {@link #closeTaskScope()} closes, and returns the tasks the pool is to
	 * run; otherwise returns the given collection.
	 *
	 * @param thisJoinPoint the call
	 * @param tasks         the collection the supervised code handed over
	 * @return the validated tasks, guarded against changes, or {@code tasks}
	 */
	@Nonnull
	public Collection<?> checkTaskBatch(@Nonnull JoinPoint thisJoinPoint, @Nonnull Collection<?> tasks) {
		Object[] checked = snapshotTaskCollections(thisJoinPoint.getArgs());
		IdentityHashMap<Object, int[]> validated = checkTaskHandOver(thisJoinPoint, checked);
		if (validated == null || !(checked[0] instanceof List<?> copy) || checked[0] == tasks) {
			return tasks;
		}
		TASK_SCOPES.get().push(validated);
		return new GuardedBatch(tasks, copy.toArray());
	}

	/**
	 * Checks a pool call of the supervised code that hands over one task. When the
	 * check passes, opens the call's task scope, which {@link #closeTaskScope()}
	 * closes.
	 *
	 * @param thisJoinPoint the call
	 * @return whether a scope was opened
	 */
	public boolean checkSingleTaskHandOver(@Nonnull JoinPoint thisJoinPoint) {
		Object[] tasks = thisJoinPoint.getArgs();
		IdentityHashMap<Object, int[]> validated = handsOverACountedStep(
				thisJoinPoint.getSignature().getName(), tasks)
				? validatedTasks(tasks, false)
				: checkTaskHandOver(thisJoinPoint, tasks);
		if (validated == null) {
			return false;
		}
		TASK_SCOPES.get().push(validated);
		return true;
	}

	/** The methods that run a fork-join task at once, without handing it over. */
	private static final Set<String> RUNNING_AT_ONCE = Set.of("invoke", "quietlyInvoke");

	/**
	 * Tells whether a call hands tasks to a fork-join pool from outside of a task
	 * that counted already. Such a task may split without counting its parts. A
	 * static method of the supervised code that only shares the name hands over
	 * nothing.
	 *
	 * @param thisJoinPoint the call
	 * @return whether its tasks count
	 */
	private static boolean forksFromOutside(@Nonnull JoinPoint thisJoinPoint) {
		Method called = ((MethodSignature) thisJoinPoint.getSignature()).getMethod();
		return (called == null || called.getDeclaringClass() == ForkJoinTask.class) && !isInsideHandedOverTask();
	}

	/**
	 * Tells whether the current code runs inside a fork-join task that was handed
	 * over. The stack decides, not the thread: a thread that waits for a task helps
	 * to run it, and JUnit may run a whole test on a thread of a pool. A task run
	 * with {@code invoke} was not handed over.
	 *
	 * @return whether it does
	 */
	private static boolean isInsideHandedOverTask() {
		return StackWalker.getInstance().walk(frames -> {
			boolean runByTheFrameBefore = false;
			for (Iterator<StackWalker.StackFrame> rest = frames.iterator(); rest.hasNext();) {
				StackWalker.StackFrame frame = rest.next();
				boolean ofATask = ForkJoinTask.class.getName().equals(frame.getClassName());
				if (runByTheFrameBefore && !(ofATask && RUNNING_AT_ONCE.contains(frame.getMethodName()))) {
					return true;
				}
				if (frame.getClassName().startsWith("org.junit.")) {
					return false;
				}
				runByTheFrameBefore = ofATask && "doExec".equals(frame.getMethodName());
			}
			return false;
		});
	}

	/**
	 * Checks tasks handed to a fork-join pool that the call does not name. Each
	 * counts by its class, while what it keeps in its fields does not count.
	 *
	 * @param thisJoinPoint the call
	 * @param tasks         the tasks, or one array or collection of them
	 */
	private void checkForkedTasks(@Nonnull JoinPoint thisJoinPoint, @Nonnull Object... tasks) {
		if (!forksFromOutside(thisJoinPoint) || !enterAdvice()) {
			return;
		}
		try {
			checkThreadSystemInteractionImpl("create", thisJoinPoint, true, tasks, false, null);
		} finally {
			exitAdvice();
		}
	}

	/**
	 * Checks an array or a collection of tasks handed to a fork-join pool that the
	 * call does not name, on a copy the JDK is to run.
	 *
	 * @param thisJoinPoint the call
	 * @param tasks         the array or collection
	 * @return the copy, or {@code tasks} where they need no check
	 */
	@Nullable
	public Object checkForkedBatch(@Nonnull JoinPoint thisJoinPoint, @Nullable Object tasks) {
		if (tasks == null || !forksFromOutside(thisJoinPoint)) {
			return tasks;
		}
		Object copy = tasks instanceof ForkJoinTask<?>[] array ? array.clone()
				: snapshotTaskCollections(new Object[] { tasks })[0];
		checkForkedTasks(thisJoinPoint, copy);
		return copy;
	}

	/**
	 * Closes the newest task scope of this thread, when its pool call returns or
	 * throws.
	 */
	public static void closeTaskScope() {
		TASK_SCOPES.get().pop();
	}
	// </editor-fold>

	// <editor-fold desc="Threads a pool makes">

	/**
	 * How the kind of join point starts that stands for a thread a factory made. The
	 * method that gave the pool the factory follows.
	 */
	private static final String THREAD_OF_FACTORY = "thread-of-factory ";

	/** The calls of this thread that can start threads without a task. */
	@Nonnull
	private static final ThreadLocal<Deque<JoinPoint>> STARTING_WORKERS = ThreadLocal.withInitial(ArrayDeque::new);

	/**
	 * Stands before the thread factory of a pool. A factory of the supervised code
	 * can make a thread that does something else than the work of the pool. Such a
	 * thread is checked like one the code starts itself.
	 */
	private static final class CheckingThreadFactory
			implements ThreadFactory, ForkJoinPool.ForkJoinWorkerThreadFactory {

		/** The factory the code chose. */
		@Nonnull
		private final Object chosen;

		/** The supervised method that chose it, or {@code null} if none did. */
		@Nullable
		private final String chooser;

		/** The pool, once it is known. It never changes to another one. */
		@Nullable
		private Object pool;

		/**
		 * Creates the factory.
		 *
		 * @param chosen  the factory the code chose
		 * @param chooser the supervised method that chose it, or {@code null}
		 * @param pool    the pool, or {@code null} while it is not known
		 */
		CheckingThreadFactory(@Nonnull Object chosen, @Nullable String chooser, @Nullable Object pool) {
			this.chosen = chosen;
			this.chooser = chooser;
			this.pool = pool;
		}

		/**
		 * Whether the factory works for a pool. One without a pool takes this one.
		 *
		 * @param asking the pool
		 * @return {@code false} if it works for another pool
		 */
		private synchronized boolean worksFor(@Nonnull Object asking) {
			if (pool == null) {
				pool = asking;
			}
			return pool == asking;
		}

		/**
		 * Names the pool.
		 *
		 * @return the pool, or {@code null} while it is not known
		 */
		@Nullable
		private synchronized Object knownPool() {
			return pool;
		}

		/**
		 * Has the chosen factory make a thread. One that does something else than the
		 * work of the pool counts by its task or class, unless the factory is left alone.
		 * Any other one counts only if the pool starts it without a task.
		 *
		 * @param work the work of the pool
		 * @return the thread, or {@code null}
		 */
		@Override
		@Nullable
		public Thread newThread(@Nonnull Runnable work) {
			Thread made = ((ThreadFactory) chosen).newThread(work);
			if (made != null && !isLeftAlone() && !runsOnly(made, work)) {
				checkThreadOfFactory(made, supervisedChooser());
			} else if (made != null) {
				countStartedWorker(knownPool(), work);
			}
			return made;
		}

		/**
		 * Has the chosen factory make a worker. One of a class outside the JDK counts
		 * by that class.
		 *
		 * @param pool the pool it works for
		 * @return the worker, or {@code null}
		 */
		@Override
		@Nullable
		public ForkJoinWorkerThread newThread(@Nonnull ForkJoinPool pool) {
			ForkJoinWorkerThread made = ((ForkJoinPool.ForkJoinWorkerThreadFactory) chosen).newThread(pool);
			if (made != null && made.getClass().getClassLoader() != null && !isLeftAlone()) {
				checkThreadOfFactory(made, supervisedChooser());
			}
			return made;
		}

		/**
		 * Whether the factory belongs to the JDK, the tests or Ares.
		 *
		 * @return {@code true} if its threads are not looked at
		 */
		private boolean isLeftAlone() {
			return isOfTheJdk(chosen.getClass()) || supervisedChooser() == null;
		}

		/**
		 * Names the supervised code behind the factory, for the check and the message.
		 *
		 * @return the method that chose it or its own one, or {@code null} for none
		 */
		@Nullable
		private String supervisedChooser() {
			String className = chosen.getClass().getName().replaceFirst("\\$\\$Lambda.*", "");
			if (isOfAnAllowedClass(className)) {
				return null;
			}
			return chooser == null && isStudentFrame(className, getValueFromSettings("restrictedPackage"))
					? className + ".newThread"
					: chooser;
		}
	}

	/**
	 * Whether a class belongs to the JDK. A proxy class does not, since it runs the
	 * code of its handler.
	 *
	 * @param type the class
	 * @return {@code true} if it does
	 */
	private static boolean isOfTheJdk(@Nonnull Class<?> type) {
		return !java.lang.reflect.Proxy.isProxyClass(type) && (type.getClassLoader() == null
				|| type.getClassLoader() == ClassLoader.getPlatformClassLoader());
	}

	/**
	 * Whether the policy names a class, or its package, as one that is not
	 * supervised, such as a test class.
	 *
	 * @param className the binary name
	 * @return {@code true} if it does
	 */
	private static boolean isOfAnAllowedClass(@Nonnull String className) {
		String[] classes = getValueFromSettings("allowedListedClasses");
		String[] packages = getValueFromSettings("allowedListedPackages");
		return classes != null && Arrays.asList(classes).contains(className) || packages != null
				&& Arrays.stream(packages).anyMatch(name -> name != null && className.startsWith(name + "."));
	}

	/**
	 * Whether a thread does nothing but the work it was made for. A class that adds
	 * a name, for example, changes nothing about that.
	 *
	 * @param thread the thread
	 * @param work   the work of the pool
	 * @return {@code false} also if its task cannot be read
	 */
	private static boolean runsOnly(@Nonnull Thread thread, @Nullable Runnable work) {
		try {
			return !overridesRun(thread) && readThreadTask(thread) == work;
		} catch (SecurityException unreadable) {
			return false;
		}
	}

	/**
	 * Puts the factory of Ares before one a pool is about to get, unless a policy
	 * for instrumentation is in force, which watches the threads themselves. Each
	 * pool gets one of its own, so that Ares knows which pool asks for a thread.
	 *
	 * @param chosen the factory, or {@code null}
	 * @param pool   the pool, or {@code null} if it does not exist yet
	 * @return the factory of Ares, or {@code null} for none
	 */
	@Nullable
	static Object checkingFactory(@Nullable Object chosen, @Nullable Object pool) {
		if (chosen instanceof CheckingThreadFactory checking) {
			return pool == null || checking.worksFor(pool) ? checking
					: new CheckingThreadFactory(checking.chosen, checking.chooser, pool);
		}
		return chosen == null || "INSTRUMENTATION".equals(getValueFromSettings("aopMode")) ? chosen
				: new CheckingThreadFactory(chosen, supervisedCaller(), pool);
	}

	/**
	 * The same for a pool that exists. An override of the supervised code gets the
	 * factory as it is, since its own call of the overridden method leads here again.
	 *
	 * @param chosen the factory, or {@code null}
	 * @param pool   the pool
	 * @param called the class at which the search for the method starts
	 * @return what to hand on
	 */
	@Nullable
	static Object checkingFactoryFor(@Nullable Object chosen, @Nonnull Object pool, @Nonnull Class<?> called) {
		try {
			return JavaAspectJRewrittenClasses.contains(
					called.getMethod("setThreadFactory", ThreadFactory.class).getDeclaringClass()) ? chosen
							: checkingFactory(chosen, pool);
		} catch (NoSuchMethodException hidden) {
			return checkingFactory(chosen, pool);
		}
	}

	/**
	 * Takes the factory of Ares away.
	 *
	 * @param used the factory a pool returned
	 * @return the one the code chose
	 */
	@Nullable
	static Object chosenFactory(@Nullable Object used) {
		return used instanceof CheckingThreadFactory checking ? checking.chosen : used;
	}

	/**
	 * Finds the supervised method that is running.
	 *
	 * @return the method, or {@code null} for none
	 */
	@Nullable
	private static String supervisedCaller() {
		String restrictedPackage = getValueFromSettings("restrictedPackage");
		if (restrictedPackage == null || !"ASPECTJ".equals(getValueFromSettings("aopMode")) || !enterAdvice()) {
			return null;
		}
		try {
			return checkIfCallstackCriteriaIsViolated(restrictedPackage, getValueFromSettings("allowedListedClasses"),
					ThreadFactory.class.getName(), "newThread");
		} finally {
			exitAdvice();
		}
	}

	/**
	 * Notes that a call may make its pool start threads without a task, until
	 * {@link #endStartingWorkers}. The pool gets the factory of Ares before.
	 *
	 * @param call the call
	 * @throws SecurityException if the pool does not take that factory
	 */
	static void beginStartingWorkers(@Nonnull JoinPoint call) {
		ThreadPoolExecutor pool = (ThreadPoolExecutor) call.getTarget();
		ThreadFactory used = pool.getThreadFactory();
		ThreadFactory own = (ThreadFactory) checkingFactory(used, pool);
		if (own != used) {
			pool.setThreadFactory(own);
			used = pool.getThreadFactory();
		}
		if (!(used instanceof CheckingThreadFactory checking) || !checking.worksFor(pool)) {
			throw new SecurityException(
					localize("security.advice.thread.task.reflection.error", pool.getClass().getName()));
		}
		STARTING_WORKERS.get().push(call);
	}

	/** Ends what {@link #beginStartingWorkers} began. */
	static void endStartingWorkers() {
		STARTING_WORKERS.get().pop();
	}

	/**
	 * Counts a thread a pool starts without a task.
	 *
	 * @param pool the pool, or {@code null} if it is not known
	 * @param work the work of the pool
	 */
	private static void countStartedWorker(@Nullable Object pool, @Nullable Runnable work) {
		for (JoinPoint call : STARTING_WORKERS.get()) {
			if (call.getTarget() == pool && enterAdvice()) {
				try {
					aspectOf().checkThreadSystemInteractionImpl("create", call, true, new Object[] { work }, false,
							null);
				} finally {
					exitAdvice();
				}
				return;
			}
		}
	}

	/**
	 * Checks a thread a factory of the supervised code made, as if that code started
	 * it.
	 *
	 * @param thread  the thread
	 * @param chooser the supervised method the message names
	 */
	private static void checkThreadOfFactory(@Nonnull Thread thread, @Nonnull String chooser) {
		if (isUncheckedOutsideASupervisedTest() || !enterAdvice()) {
			return;
		}
		try {
			Factory factory = new Factory("Thread.java", Thread.class);
			Signature start = factory.makeMethodSig(java.lang.reflect.Modifier.PUBLIC, "start", Thread.class,
					new Class<?>[0], new String[0], new Class<?>[0], void.class);
			aspectOf().checkThreadSystemInteractionImpl("create",
					Factory.makeJP(factory.makeSJP(THREAD_OF_FACTORY + chooser, start, 0), null, thread), true,
					new Object[0], true, null);
		} finally {
			exitAdvice();
		}
	}
	// </editor-fold>

	// <editor-fold desc="Check methods">

	/**
	 * Validates a thread system interaction against security policies.
	 * <p>
	 * Description: Verifies that the specified action (create)
	 * complies with allowed threads and call stack criteria. Throws SecurityException
	 * if a policy violation is detected.
	 *
	 * @param action the thread system action being performed
	 * @param thisJoinPoint the join point representing the method call
	 * @param decrementQuota whether a matched allowed class consumes the creation
	 *                       quota ({@code true} for creation) or is checked for
	 *                       membership only without decrementing ({@code false} for
	 *                       manipulation such as notify/wait, which is not a creation)
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	public void checkThreadSystemInteraction(
			@Nonnull String action,
			@Nonnull JoinPoint thisJoinPoint,
			boolean decrementQuota
	) {
		// Re-entrancy guard: the advice body's own file-system and stack-walk work is
		// woven and re-enters this advice on the same thread, causing unbounded
		// recursion (and ClassCircularityError during class loading). Skip nested
		// invocations (trusted Ares internals); enforce only the outermost one.
		if (makesAStreamWithoutThreads(thisJoinPoint.getSignature().getDeclaringTypeName(),
				thisJoinPoint.getSignature().getName(), thisJoinPoint.getArgs())
				|| isSequentialMapOperation(thisJoinPoint.getSignature().getName(), thisJoinPoint.getArgs(),
						thisJoinPoint.getTarget())
				|| JavaAspectJRewrittenClasses.isConstructorOf(thisJoinPoint.getSignature()) || !enterAdvice()) {
			return;
		}
		try {
			checkThreadSystemInteractionImpl(action, thisJoinPoint, decrementQuota, thisJoinPoint.getArgs(), true, null);
		} finally {
			exitAdvice();
		}
	}

	/** The positions of the thread numbers the running check has lowered. */
	@Nonnull
	private static final ThreadLocal<List<Integer>> COUNTED_NOW = ThreadLocal.withInitial(ArrayList::new);

	/** How many calls of overrides one thread keeps in mind at a time. */
	private static final int COUNTED_OVERRIDES_KEPT = 32;

	/** The counted calls that lead to a checked override, the latest first. */
	@Nonnull
	private static final ThreadLocal<Deque<CountedOverride>> COUNTED_OVERRIDES = ThreadLocal.withInitial(ArrayDeque::new);

	/**
	 * A counted call that may run an override with a checked call through
	 * {@code super}.
	 *
	 * @param instance the object
	 * @param method   the method name and parameter types
	 * @param policy   the thread classes of the policy it was counted under
	 * @param counted  the positions of the lowered thread numbers
	 * @param tasks    the tasks validated for the call, or {@code null}
	 */
	private record CountedOverride(@Nonnull Object instance, @Nonnull String method, @Nonnull Object policy,
			@Nonnull List<Integer> counted, @Nullable IdentityHashMap<Object, int[]> tasks) {

		/**
		 * Whether this is the call that led to the given one through {@code super}.
		 *
		 * @param instance the object
		 * @param method   the method name and parameter types
		 * @param policy   the thread classes of the current policy
		 * @return {@code true} if it is
		 */
		boolean ledTo(@Nullable Object instance, @Nonnull String method, @Nullable Object policy) {
			return this.instance == instance && this.method.equals(method) && this.policy == policy;
		}
	}

	/**
	 * Returns the name and parameter types of the called method.
	 *
	 * @param joinPoint the call
	 * @return the name with the types
	 */
	@Nonnull
	private static String calledMethod(@Nonnull JoinPoint joinPoint) {
		return joinPoint.getSignature().getName() + Arrays
				.stream(((CodeSignature) joinPoint.getSignature()).getParameterTypes()).map(Class::getName).toList();
	}

	/**
	 * Notes that a counted call reaches a method, such as an override, whose call of
	 * one of the same name through {@code super} is checked too. That call counts
	 * then and this one does not, so that one thread counts once. A call through
	 * {@code super} starts at the class it names, any other one at the class of the
	 * object.
	 *
	 * @param instance  the object
	 * @param joinPoint the call
	 * @param policy    the thread classes of the current policy
	 * @param tasks     the tasks validated for the call, or {@code null}
	 */
	private static void noteCountOfOverride(@Nullable Object instance, @Nonnull JoinPoint joinPoint,
			@Nullable Object policy, @Nullable IdentityHashMap<Object, int[]> tasks) {
		if (instance == null || policy == null || COUNTED_NOW.get().isEmpty()) {
			return;
		}
		boolean throughSuper = JavaAspectJRewrittenClasses.SUPER_CALL.equals(joinPoint.getKind())
				|| joinPoint.getKind().startsWith(JavaAspectJRewrittenClasses.OVERRIDDEN_CALL);
		String override = JavaAspectJRewrittenClasses.checkedOverride(
				throughSuper ? joinPoint.getSignature().getDeclaringType() : instance.getClass(),
				calledMethod(joinPoint));
		if (override == null) {
			return;
		}
		Deque<CountedOverride> overrides = COUNTED_OVERRIDES.get();
		overrides.push(new CountedOverride(instance, override, policy, List.copyOf(COUNTED_NOW.get()), tasks));
		if (overrides.size() > COUNTED_OVERRIDES_KEPT) {
			overrides.removeLast();
		}
	}

	/**
	 * Gives back, once, what the call of an override was counted as, right before
	 * the call through {@code super} it leads to is counted. Its tasks count as
	 * validated no longer, so a hook of the pool cannot hand them on uncounted.
	 *
	 * @param instance  the object
	 * @param joinPoint the call through {@code super}
	 * @param policy    the thread classes of the current policy
	 */
	private static void giveBackCountOfOverride(@Nullable Object instance, @Nonnull JoinPoint joinPoint,
			@Nullable Object policy) {
		String method = joinPoint.getKind().substring(JavaAspectJRewrittenClasses.OVERRIDDEN_CALL.length());
		Iterator<CountedOverride> overrides = COUNTED_OVERRIDES.get().iterator();
		while (overrides.hasNext()) {
			CountedOverride override = overrides.next();
			if (override.ledTo(instance, method, policy)) {
				overrides.remove();
				override.counted().forEach(index -> giveBackSettingsArrayValue("threadNumberAllowedToBeCreated", index));
				if (override.tasks() != null) {
					override.tasks().clear();
				}
				return;
			}
		}
	}

	/**
	 * Performs the thread check behind {@link #checkThreadSystemInteraction}, which calls it
	 * only for the outermost advice on a thread. Throws a {@link SecurityException}
	 * naming the blocked thread operation when the policy forbids it.
	 *
	 * @param action the raw action name, which drives every decision
	 * @param thisJoinPoint the join point of the intercepted call
	 * @param decrementQuota whether an allowed creation uses up one of the permitted threads
	 * @param parameters the arguments to check
	 * @param readReceiver whether the receiver and its fields are checked as well
	 * @param outcome receives the validated tasks when the check passes, or {@code null}
	 */
	private void checkThreadSystemInteractionImpl(
			@Nonnull String action,
			@Nonnull JoinPoint thisJoinPoint,
			boolean decrementQuota,
			@Nonnull Object[] parameters,
			boolean readReceiver,
			@Nullable Object[] outcome
	) {
		// <editor-fold desc="Get information from settings">
		@Nullable
		final String aopMode = getValueFromSettings("aopMode");
		if (aopMode == null || !aopMode.equals("ASPECTJ")) {
			return;
		}
		@Nullable
		final String restrictedPackage = getValueFromSettings("restrictedPackage");
		@Nullable
		final String[] allowedClasses = getValueFromSettings("allowedListedClasses");
		@Nullable
		String[] allowedThreadClasses = getValueFromSettings("threadClassAllowedToBeCreated");
		int allowedThreadClassesSize = allowedThreadClasses == null ? 0 : allowedThreadClasses.length;
		@Nullable
		int[] allowedThreadNumbers = getValueFromSettings("threadNumberAllowedToBeCreated");
		int allowedThreadNumbersSize = allowedThreadNumbers == null ? 0 : allowedThreadNumbers.length;
		if (allowedThreadNumbersSize != allowedThreadClassesSize) {
			throw new SecurityException(localize("security.advice.thread.allowed.size", allowedThreadNumbersSize, allowedThreadClassesSize));
		}
		// </editor-fold>
		// <editor-fold desc="Get information from join point">
		@Nullable
		Object instance = readReceiver ? thisJoinPoint.getTarget() : null;
		@Nonnull
		final String fullMethodSignature = formatSignature(thisJoinPoint.getSignature());
		@Nonnull
		final String declaringTypeName = thisJoinPoint.getSignature().getDeclaringTypeName();
		@Nonnull
		final String methodName = thisJoinPoint.getSignature().getName();
		// </editor-fold>
		// <editor-fold desc="Extract attributes from object instance">
		// Reading an instance's declared fields is best-effort: when the JVM refuses
		// access to a field (e.g. a JDK-internal field such as the Cleaner.Cleanable in
		// Executors$AutoShutdownDelegatedExecutorService reached via Ares's own timeout
		// executor), skip that field instead of turning a JDK-side reflection limit into
		// an Ares-Code SecurityException that would abort otherwise legal student code.
		// The security check still runs over the parameters and the accessible fields.
		// Mirrors the instrumentation backend and the network AspectJ advice.
		// A call that publishes an item reads the fields of the JDK's publisher, whose
		// thread can pay for it, whichever class the supervised code wrote below it.
		boolean publication = isPublication(thisJoinPoint.getSignature());
		boolean publisherMethod = publication || isOwnPublisherMethod(thisJoinPoint.getSignature());
		@Nonnull
		Object[] attributes = new Object[0];
		if (instance != null) {
			@Nonnull
			Field[] fields = (publication ? SubmissionPublisher.class : instance.getClass()).getDeclaredFields();
			attributes = new Object[fields.length];
			for (int i = 0; i < fields.length; i++) {
				if (java.lang.reflect.Modifier.isStatic(fields[i].getModifiers())) {
					continue;
				}
				try {
					fields[i].setAccessible(true);
					attributes[i] = fields[i].get(instance);
				} catch (InaccessibleObjectException
						| IllegalAccessException
						| SecurityException
						| IllegalArgumentException
						| NullPointerException
						| ExceptionInInitializerError ignored) {
					attributes[i] = null;
				}
			}
		}
		// </editor-fold>
		// <editor-fold desc="Skip if thread creation is triggered by ProcessBuilder or Runtime.exec">
		// When ProcessBuilder.start() or Runtime.exec() is called, they internally create threads
		// for process I/O handling. These threads should not be blocked by the Thread subsystem
		// because the Command/Execute subsystem will check these operations.
		boolean ofFactory = thisJoinPoint.getKind().startsWith(THREAD_OF_FACTORY);
		if (!ofFactory && (isThreadCreationFromCommandExecution() || isThreadCreationFromAresTimeout(restrictedPackage))) {
			return;
		}
		// </editor-fold>
		// <editor-fold desc="Check callstack">
		@Nullable
		String systemMethodToCheck = ofFactory ? thisJoinPoint.getKind().substring(THREAD_OF_FACTORY.length())
				: (restrictedPackage == null) ? null : checkIfCallstackCriteriaIsViolated(restrictedPackage, allowedClasses, declaringTypeName, methodName);
		if (systemMethodToCheck == null) {
			return;
		}
		// </editor-fold>
		@Nullable
		String studentCalledMethod = findFirstMethodOutsideOfRestrictedPackage(restrictedPackage);
		boolean noAllowRuleConfigured = allowedThreadClasses == null || allowedThreadClasses.length == 0 || allowedThreadNumbers == null || allowedThreadNumbers.length == 0;
		// <editor-fold desc="Check thread targets (quota counted once per distinct class, and per task of a batch)">
		// Resolve every thread-class candidate from the parameters, the receiver, and the
		// receiver's attributes into a single de-duplicated set, then check each distinct
		// class exactly once. De-duplication keeps the thread-number quota correct: the
		// previous design scanned parameters and attributes separately, so a task reached
		// through both decremented the quota twice. A call that creates no thread resolves
		// no class and therefore consumes nothing. Both thread ignore maps are empty, so no
		// per-method ignore filtering applies here.
		@Nonnull
		Set<String> threadClassNames = new LinkedHashSet<>();
		String recordedThreadClass = !decrementQuota && instance instanceof Thread
				? getRecordedThreadClass((Thread) instance)
				: null;
		boolean concurrentMapOperation = isConcurrentMapOperation(methodName, instance);
		String implicitToken = concurrentMapOperation ? IMPLICIT_THREAD_OPERATION_PREFIX + "parallel>"
				: implicitThreadOperationToken(
						publication ? SubmissionPublisher.class.getName() : declaringTypeName, methodName);
		boolean completionStep = isCompletionStep(methodName, instance);
		boolean parallelOperation = ARRAYS_CLASS.equals(declaringTypeName)
				|| implicitToken != null && implicitToken.startsWith(IMPLICIT_THREAD_OPERATION_PREFIX + "parallel");
		boolean taskCollectionOperation = TASK_COLLECTION_OPERATIONS.contains(methodName);
		List<String> taskOccurrences = new ArrayList<>();
		String stepClass = completionStep ? completionStepClass(methodName, parameters) : null;
		if (stepClass != null) {
			threadClassNames.add(stepClass);
		}
		if (parameters != null && !parallelOperation && !completionStep) {
			for (Object parameter : parameters) {
				if (taskCollectionOperation) {
					collectTaskBatch(parameter, taskOccurrences, systemMethodToCheck,
							describeDeniedCall(thisJoinPoint, fullMethodSignature));
				} else {
					collectThreadClassNames(parameter, threadClassNames);
				}
			}
		}
		threadClassNames.addAll(taskOccurrences);
		if (recordedThreadClass != null) {
			threadClassNames.add(recordedThreadClass);
		} else if (!parallelOperation && !completionStep && !publisherMethod) {
			collectThreadClassNames(instance, threadClassNames);
		}
		// Before the publisher's thread is asked whether it can still pay. The numbers
		// read above do not contain what is given back.
		if (thisJoinPoint.getKind().startsWith(JavaAspectJRewrittenClasses.OVERRIDDEN_CALL)) {
			giveBackCountOfOverride(instance, thisJoinPoint, allowedThreadClasses);
			allowedThreadNumbers = getValueFromSettings("threadNumberAllowedToBeCreated");
		}
		String fallbackToken = null;
		if (attributes != null && !parallelOperation && !completionStep
				&& !publisherMethod && !fieldsNameNoStartedThread(instance, implicitToken)) {
			for (Object attribute : attributes) {
				collectThreadClassNames(attribute, threadClassNames);
			}
		} else if (attributes != null && !parallelOperation && implicitToken != null && threadClassNames
				.addAll(payingFieldClasses(attributes, allowedThreadClasses, allowedThreadNumbers))) {
			fallbackToken = implicitToken;
		}
		// An implicit thread operation (parallelStream/parallel/SubmissionPublisher.submit/
		// offer) carries no thread-task class, so the resolution above found nothing. Represent it by a
		// per-operation sentinel so the existing allow-list/quota check governs it, but only when the
		// student invoked it directly (the first non-infrastructure caller is restricted-package code), so
		// a woven harness or JDK helper that performs the operation under student code is not blamed on the
		// student.
		if (isTimerConstruction(thisJoinPoint)) {
			threadClassNames.clear();
			threadClassNames.add(TIMER_THREAD_CLASS);
		}
		if (isHttpClientCreation(thisJoinPoint)) {
			threadClassNames.clear();
			threadClassNames.add(HTTP_CLIENT_CLASS);
		}
		if (threadClassNames.isEmpty()) {
			if (implicitToken != null && isImmediateCallerWithinRestrictedPackage(restrictedPackage)) {
				threadClassNames.add(implicitToken);
			}
		}
		COUNTED_NOW.get().clear();
		for (String threadClassName : withEachTaskOccurrence(threadClassNames, taskOccurrences)) {
			if (checkIfThreadIsForbidden(new ThreadTarget(threadClassName), allowedThreadClasses, allowedThreadNumbers, decrementQuota)
					&& (fallbackToken == null || checkIfThreadIsForbidden(new ThreadTarget(fallbackToken),
							allowedThreadClasses, allowedThreadNumbers, decrementQuota))) {
				throw AresSecurityViolation.create("thread", action, threadClassName, localize(
						"security.advice.illegal.thread.execution", systemMethodToCheck, localizeAction(action),
						describeThreadTarget(threadClassName, systemMethodToCheck),
						describeDeniedCall(thisJoinPoint, fullMethodSignature) + describeCaller(studentCalledMethod),
						denialReasonOf(threadClassName, action, allowedThreadClasses, allowedThreadNumbers,
								noAllowRuleConfigured)));
			}
		}
		if (completionStep) {
			rememberWaitingFunction(methodName, parameters);
		}
		IdentityHashMap<Object, int[]> validated = outcome == null ? null
				: validatedTasks(parameters, taskCollectionOperation);
		if (decrementQuota) {
			noteCountOfOverride(instance, thisJoinPoint, allowedThreadClasses, validated);
		}
		if (outcome != null) {
			outcome[0] = validated;
		}
		if (decrementQuota && instance instanceof Thread) {
			String resolvedThreadClass = variableToClassname(instance);
			recordAllowedThread((Thread) instance, resolvedThreadClass);
		}
		// </editor-fold>
	}
	// </editor-fold>

	// </editor-fold>

	before():
			(de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.threadCreateMethodsWithParameters()
					&& !de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.taskBatchCalls()
					&& !de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.taskHandingCalls()) ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.threadCreateMethodsWithoutParameters() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.timerCreateConstructors() ||
					de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.httpClientCreateMethods() {
		checkThreadSystemInteraction("create", thisJoinPoint, true);
	}

	Object around(Collection tasks):
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.taskBatchCalls() && args(tasks, ..) {
		Collection<?> handedOver = checkTaskBatch(thisJoinPoint, tasks);
		if (handedOver == tasks) {
			return proceed(tasks);
		}
		try {
			return proceed(handedOver);
		} finally {
			closeTaskScope();
		}
	}

	Object around():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.taskHandingCalls() {
		if (!checkSingleTaskHandOver(thisJoinPoint)) {
			return proceed();
		}
		try {
			return proceed();
		} finally {
			closeTaskScope();
		}
	}

	Object around(Object factory): de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.firstValueIsFactory() && args(factory) {
		return proceed(checkingFactory(factory, null));
	}

	Object around(Object factory): de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.secondValueIsFactory() && args(*, factory, ..) {
		return proceed(checkingFactory(factory, null));
	}

	Object around(Object factory): de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.sixthValueIsFactory() && args(*, *, *, *, *, factory, ..) {
		return proceed(checkingFactory(factory, null));
	}

	Object around(ThreadPoolExecutor pool, Object factory): de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.factoryChanges()
			&& target(pool) && args(factory) && !within(JavaAspectJThreadSystemAdviceDefinitions) {
		return proceed(pool, checkingFactoryFor(factory, pool, pool.getClass()));
	}

	ThreadFactory around(ThreadPoolExecutor pool): de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.factoryAnsweringHooks() && this(pool) {
		return (ThreadFactory) checkingFactory(proceed(pool), pool);
	}

	/** Hides the factory of Ares from the code. */
	Object around():
			(call(* java.util.concurrent.ThreadPoolExecutor+.getThreadFactory()) ||
					call(* java.util.concurrent.ForkJoinPool+.getFactory()))
			&& !within(JavaAspectJThreadSystemAdviceDefinitions) {
		return chosenFactory(proceed());
	}

	Object around(): de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.workerStartingCalls() {
		if (!"ASPECTJ".equals(getValueFromSettings("aopMode"))) {
			return proceed();
		}
		beginStartingWorkers(thisJoinPoint);
		try {
			return proceed();
		} finally {
			endStartingWorkers();
		}
	}

	before(): de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.forkingCalls() {
		if (thisJoinPoint.getTarget() == null) {
			checkForkedTasks(thisJoinPoint, new Object[] { thisJoinPoint.getArgs() });
		} else {
			checkForkedTasks(thisJoinPoint, thisJoinPoint.getTarget());
		}
	}

	Object around(Object tasks): de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.forkingBatchCalls() && args(tasks) {
		Object handedOver = checkForkedBatch(thisJoinPoint, tasks);
		Object returned = proceed(handedOver);
		return returned == handedOver ? tasks : returned;
	}

	after() returning(Object returned):
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.taskWrappingHooks() {
		checkHandedOverTask(thisJoinPoint, returned, null);
	}

	after(Object given) returning(Object returned):
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.scheduledTaskDecorationHooks(given) {
		checkHandedOverTask(thisJoinPoint, returned, given);
	}

	// Thread manipulation (notify/notifyAll/wait on a Thread receiver): membership-only
	// check, so it does not consume the creation quota. Instrumentation implements the
	// same semantics through application call-site substitution.
	before():
			de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJThreadSystemPointcutDefinitions.threadManipulateMethods() {
		checkThreadSystemInteraction("manipulate", thisJoinPoint, false);
	}

}
