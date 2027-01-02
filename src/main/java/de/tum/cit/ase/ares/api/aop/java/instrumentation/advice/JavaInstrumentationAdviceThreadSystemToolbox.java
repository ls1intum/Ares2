package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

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
	 * The generated hook that prepares every test, the only class that may renew
	 * the thread numbers. The name is split so the copy step does not rewrite it.
	 */
	private static final String GENERATED_TEST_GATE = "de.tum.cit." + "ase.ares.generated.GeneratedTestGate";

	/**
	 * The generated class that ends the test JVM when code of a timed-out test
	 * keeps running. Its own threads are exempt. The name is split like the others.
	 */
	private static final String GENERATED_ABANDONED_RUN = "de.tum.cit." + "ase.ares.generated.GeneratedAbandonedRun";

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
			"java.util.LinkedHashSet", "java.util.Arrays$ArrayList", "java.util.ImmutableCollections$List12",
			"java.util.ImmutableCollections$ListN", "java.util.ImmutableCollections$Set12",
			"java.util.ImmutableCollections$SetN", "java.util.Collections$EmptyList", "java.util.Collections$EmptySet",
			"java.util.Collections$SingletonList", "java.util.Collections$SingletonSet",
			"java.util.concurrent.CopyOnWriteArrayList", "java.util.concurrent.CopyOnWriteArraySet",
			"java.util.concurrent.ConcurrentLinkedQueue", "java.util.concurrent.ConcurrentLinkedDeque",
			"java.util.concurrent.ArrayBlockingQueue", "java.util.concurrent.LinkedBlockingQueue",
			"java.util.concurrent.LinkedBlockingDeque");

	/**
	 * Tells whether a collection is one of {@link #PLAIN_COLLECTION_CLASSES}, by
	 * its exact class, which the JVM's own class loader defined.
	 *
	 * @param collection the collection
	 * @return whether iterating it runs only that JDK class
	 */
	private static boolean isPlainCollection(@Nonnull Object collection) {
		Class<?> type = collection.getClass();
		return type.getClassLoader() == null && PLAIN_COLLECTION_CLASSES.contains(type.getName());
	}

	/**
	 * The pool methods that take a collection of tasks to run. Only their arguments
	 * are read as a collection of tasks, each task counting once; in other calls
	 * only a plain list is searched, so a set such as the result value of
	 * {@code submit} stays a plain value.
	 */
	private static final Set<String> TASK_COLLECTION_OPERATIONS = Set.of("invokeAll", "invokeAny");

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
	 * Tells whether a class is one of the JDK's own streams. A proxy class runs
	 * code of whoever made it, even if it is in the JDK's package.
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
	 * Lists the virtual threads alive now, as the JDK keeps them, including those
	 * that wait. Only the copy of this class on the boot class loader may ask for
	 * them, and only where the agent is attached. It takes no lock and stops no
	 * thread.
	 *
	 * @return the virtual threads
	 * @throws ReflectiveOperationException if this JDK keeps no such list
	 */
	@Nonnull
	static List<Thread> virtualThreads() throws ReflectiveOperationException {
		Class<?> container = Class.forName("jdk.internal.vm.ThreadContainer");
		Method threads = container.getMethod("threads");
		Method children = container.getMethod("children");
		List<Thread> found = new ArrayList<>();
		Deque<Object> open = new ArrayDeque<>();
		open.add(Class.forName("jdk.internal.vm.ThreadContainers").getMethod("root").invoke(null));
		while (!open.isEmpty()) {
			Object next = open.poll();
			((Stream<?>) threads.invoke(next)).filter(JavaInstrumentationAdviceThreadSystemToolbox::isJdkVirtualThread)
					.forEach(thread -> found.add((Thread) thread));
			((Stream<?>) children.invoke(next)).forEach(open::add);
		}
		return found;
	}

	/**
	 * Tells whether a thread belongs to a pool that runs planned tasks and has none
	 * now, so a wait with a time limit is only the wait for a new one. The queue
	 * keeps its next task first in an array. Ares reads that array, since asking
	 * the queue takes a lock that code of a task may hold.
	 *
	 * @param worker the thread
	 * @return whether it is a thread of such a pool with an empty queue
	 */
	public static boolean hasNoPlannedTask(@Nonnull Thread worker) {
		Object pool = readFieldOfExactJdkClass(taskOrNull(worker), POOL_WORKER_TASK_CLASS, "this$0");
		if (pool == null) {
			return false;
		}
		try {
			Object queue = readField(ThreadPoolExecutor.class.getDeclaredField("workQueue"), pool);
			Object planned = readFieldOfExactJdkClass(queue,
					"java.util.concurrent.ScheduledThreadPoolExecutor$DelayedWorkQueue", "queue");
			if (planned == null) {
				planned = readFieldOfExactJdkClass(
						readFieldOfExactJdkClass(queue, "java.util.concurrent.DelayQueue", "q"),
						"java.util.PriorityQueue", "queue");
			}
			return planned instanceof Object[] tasks && tasks[0] == null;
		} catch (NoSuchFieldException | SecurityException unreadable) {
			return false;
		}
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
	 * {@code <implicit-thread-op:parallel>} operation, like
	 * {@code Stream.parallel}, so a policy allows them with the same token.
	 */
	private static final Set<String> PARALLEL_ARRAY_OPERATIONS = Set.of("parallelSort", "parallelPrefix",
			"parallelSetAll");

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
	 * The thread operations, as class and method, whose own check counts the task
	 * the code hands over. A thread the JDK starts while running one of them only
	 * runs that task, so it is not counted a second time. AspectJ sees only these
	 * calls, so both modes count the same thing.
	 */
	private static final Set<String> COUNTED_THREAD_OPERATIONS = Set.of(
			"java.util.concurrent.AbstractExecutorService.submit",
			"java.util.concurrent.AbstractExecutorService.invokeAll",
			"java.util.concurrent.AbstractExecutorService.invokeAny", "java.util.concurrent.ThreadPoolExecutor.execute",
			"java.util.concurrent.ThreadPoolExecutor.submit",
			"java.util.concurrent.ScheduledThreadPoolExecutor.execute",
			"java.util.concurrent.ScheduledThreadPoolExecutor.submit",
			"java.util.concurrent.ScheduledThreadPoolExecutor.schedule",
			"java.util.concurrent.ScheduledThreadPoolExecutor.scheduleAtFixedRate",
			"java.util.concurrent.ScheduledThreadPoolExecutor.scheduleWithFixedDelay",
			"java.util.concurrent.ForkJoinPool.execute", "java.util.concurrent.ForkJoinPool.submit",
			"java.util.concurrent.ForkJoinPool.invokeAll", "java.util.concurrent.ForkJoinPool.invokeAny",
			"java.util.concurrent.CompletableFuture.runAsync", "java.util.concurrent.CompletableFuture.supplyAsync",
			"java.util.concurrent.CompletableFuture.thenApplyAsync",
			"java.util.concurrent.CompletableFuture.thenCombineAsync",
			"java.util.concurrent.Executors$DelegatedExecutorService.submit",
			"java.util.concurrent.Executors$DelegatedExecutorService.invokeAll",
			"java.util.concurrent.Executors$DelegatedExecutorService.invokeAny",
			"java.util.concurrent.Executors$DelegatedExecutorService.execute",
			"java.util.concurrent.ExecutorCompletionService.submit", "java.util.concurrent.SubmissionPublisher.submit",
			"java.util.concurrent.SubmissionPublisher.offer", "java.util.Arrays.parallelSort",
			"java.util.Arrays.parallelPrefix", "java.util.Arrays.parallelSetAll",
			"java.util.concurrent.CompletableFuture$ThreadPerTaskExecutor.execute",
			"java.lang.ThreadBuilders$PlatformThreadBuilder.start",
			"java.lang.ThreadBuilders$VirtualThreadBuilder.start", "java.lang.Thread.startVirtualThread",
			"java.util.concurrent.ThreadPerTaskExecutor.submit", "java.util.concurrent.ThreadPerTaskExecutor.execute",
			"java.util.concurrent.ThreadPerTaskExecutor.invokeAll");

	/**
	 * Tells whether a method is one of {@link #COUNTED_THREAD_OPERATIONS}, a step
	 * or timer of a {@code CompletableFuture} or a bulk operation of a
	 * {@code ConcurrentHashMap}, all of which count by their own check.
	 *
	 * @param className  the method's class
	 * @param methodName its name
	 * @return whether it is one
	 */
	private static boolean isCountedThreadOperation(@Nonnull String className, @Nonnull String methodName) {
		return COUNTED_THREAD_OPERATIONS.contains(className + "." + methodName)
				|| "java.util.concurrent.CompletableFuture".equals(className)
						&& (COMPLETION_STEPS.containsKey(methodName) || COMPLETION_TIMERS.containsKey(methodName))
				|| "java.util.concurrent.ConcurrentHashMap".equals(className) && (methodName.startsWith("forEach")
						|| methodName.startsWith("search") || methodName.startsWith("reduce"));
	}

	/**
	 * Tells whether the JDK requests a completion step for work of its own, such as
	 * {@code Process.onExit}. The requesting class has to be one of
	 * {@code java.lang} or of the JDK's internals and to have written the function
	 * itself, since the JDK also requests steps in the name of the code, and
	 * {@code Consumer.andThen} wraps the code's functions into one of the JDK.
	 *
	 * @param methodName the step
	 * @param parameters its arguments, or {@code null}
	 * @return whether the step is the JDK's own
	 */
	private static boolean isStepOfTheJdk(@Nonnull String methodName, @Nullable Object[] parameters) {
		Object function = functionOfStep(methodName, parameters);
		return function != null && jdkModuleName(function.getClass()) != null
				&& CLASS_STACK_WALKER.walk(
						frames -> frames.dropWhile(frame -> frame.getClassName().startsWith("de.tum.cit.ase.ares.api."))
								.skip(1).findFirst().filter(frame -> requestsOwnSteps(frame.getDeclaringClass()))
								.filter(frame -> function.getClass().getName().startsWith(frame.getClassName() + "$"))
								.isPresent());
	}

	/**
	 * Tells whether a class is part of the JDK and of a package whose classes
	 * request completion steps for themselves.
	 *
	 * @param type the class
	 * @return whether it is
	 */
	private static boolean requestsOwnSteps(@Nonnull Class<?> type) {
		return jdkModuleName(type) != null
				&& ("java.lang".equals(type.getPackageName()) || type.getPackageName().startsWith("jdk.internal."));
	}

	/**
	 * Counts the function of a completion step as validated once, so an executor of
	 * the supervised code may be handed it once.
	 *
	 * @param function the function, or {@code null}
	 * @return the validated tasks
	 */
	@Nonnull
	private static IdentityHashMap<Object, int[]> validatedFunction(@Nullable Object function) {
		IdentityHashMap<Object, int[]> validated = new IdentityHashMap<>();
		countValidated(validated, function);
		return validated;
	}

	/**
	 * The counted operations that wrap each task they are given in a JDK future and
	 * hand that future to {@code execute}. Inside one of them, such a future passes
	 * only if it wraps a task the operation's check validated, each validated task
	 * as often as it was validated.
	 */
	private static final Set<String> WRAPPING_THREAD_OPERATIONS = Set.of(
			"java.util.concurrent.AbstractExecutorService.submit",
			"java.util.concurrent.AbstractExecutorService.invokeAll",
			"java.util.concurrent.AbstractExecutorService.invokeAny",
			"java.util.concurrent.Executors$DelegatedExecutorService.submit",
			"java.util.concurrent.Executors$DelegatedExecutorService.invokeAll",
			"java.util.concurrent.Executors$DelegatedExecutorService.invokeAny",
			"java.util.concurrent.ExecutorCompletionService.submit");

	/**
	 * The counted operations that start one thread for each task and give it that
	 * task itself, not a worker of a pool. Inside one of them, a plain thread
	 * passes only if its task is one the operation's check validated.
	 */
	private static final Set<String> THREAD_PER_TASK_OPERATIONS = Set.of(
			"java.util.concurrent.CompletableFuture$ThreadPerTaskExecutor.execute",
			"java.lang.ThreadBuilders$PlatformThreadBuilder.start", "java.util.concurrent.ThreadPerTaskExecutor.submit",
			"java.util.concurrent.ThreadPerTaskExecutor.execute",
			"java.util.concurrent.ThreadPerTaskExecutor.invokeAll");

	/**
	 * The methods that take tasks and that a pool of the supervised code may
	 * override and pass on to the method it overrides.
	 */
	private static final Set<String> OVERRIDABLE_TASK_OPERATIONS = Set.of("execute", "submit", "invokeAll",
			"invokeAny");

	/**
	 * The pool methods through which a subclass could give the JDK another task
	 * than the one it was handed. Inside a counted operation of a pool the
	 * supervised code wrote that overrides one of them, nothing is exempt from its
	 * own check.
	 */
	private static final Set<String> TASK_SUBSTITUTING_HOOKS = Set.of("newTaskFor", "decorateTask");

	/**
	 * The thread with which a fork-join pool waits until delayed tasks are due. The
	 * pool starts it for the first one, from Java 25 on.
	 */
	private static final String POOL_DELAY_THREAD_CLASS = "java.util.concurrent.DelayScheduler";

	/**
	 * The task a {@code ThreadPoolExecutor} gives each thread it asks its thread
	 * factory for.
	 */
	private static final String POOL_WORKER_TASK_CLASS = "java.util.concurrent.ThreadPoolExecutor$Worker";

	/**
	 * The prefix of the JDK's own {@code CompletableFuture} steps, which it runs on
	 * a thread of its own when the common pool has too few threads.
	 */
	private static final String COMPLETABLE_FUTURE_STEP_PREFIX = "java.util.concurrent.CompletableFuture$";

	/**
	 * Index, in a counted operation scope, of whether no pool on the way overrides
	 * a task substituting hook. A scope is an array, not a class of its own, since
	 * the agent places only this class's own code where the JDK can reach it.
	 */
	private static final int SCOPE_HOOKS_INTACT = 0;

	/**
	 * Index, in a counted operation scope, of whether the operation hands its tasks
	 * to {@code execute} in JDK futures.
	 */
	private static final int SCOPE_WRAPS_TASKS = 1;

	/**
	 * Index, in a counted operation scope, of the validated tasks by identity, with
	 * how often each may still be handed over, or {@code null} for none.
	 */
	private static final int SCOPE_REMAINING = 2;

	/**
	 * The functions of counted steps whose future is not done yet, one entry for
	 * each step. They are held weakly and compared by identity. The entry of a step
	 * that never runs stays, but each used up a unit of the policy, which limits
	 * them.
	 */
	private static final List<WeakReference<Object>> WAITING_STEP_FUNCTIONS = new ArrayList<>();

	/**
	 * Index, in a counted operation scope, of whether the operation starts one
	 * thread for each task.
	 */
	private static final int SCOPE_STARTS_A_THREAD_PER_TASK = 3;

	/**
	 * Index, in a counted operation scope, of the pool or thread of the supervised
	 * code whose overriding method opened it, or {@code null} for an operation of
	 * the JDK.
	 */
	private static final int SCOPE_OWN_RECEIVER = 4;

	/**
	 * Index, in a counted operation scope, of the operation, as class and method.
	 */
	private static final int SCOPE_OPERATION = 5;

	/**
	 * Index, in a counted operation scope, of the classes the operation was counted
	 * by, or {@code null} if it was exempt.
	 */
	private static final int SCOPE_COUNTED = 6;

	/** Index, in a check outcome, of whether the call was exempt. */
	private static final int OUTCOME_EXEMPTED = 0;

	/**
	 * Index, in a check outcome, of the tasks the check validated, or {@code null}.
	 */
	private static final int OUTCOME_VALIDATED = 1;

	/** Index, in a check outcome, of the classes counted, or {@code null}. */
	private static final int OUTCOME_COUNTED = 2;

	/**
	 * The counted operations this thread is in, newest first, each opened when its
	 * check passed or when it was exempt as part of an enclosing one, and closed
	 * when it returns or throws.
	 */
	private static final ThreadLocal<Deque<Object[]>> COUNTED_OPERATION_SCOPES = ThreadLocal
			.withInitial(ArrayDeque::new);

	/**
	 * The scopes every copy of this class uses, or {@code null} until they are
	 * found: those of the copy on the boot class loader.
	 */
	private static volatile ThreadLocal<Deque<Object[]>> sharedScopes = null;

	/**
	 * Returns the counted operations this thread is in. The JDK's methods use the
	 * copy of this class on the boot class loader, while a pool the supervised code
	 * wrote may use another one, and both have to see the same scopes.
	 *
	 * @return the scopes, newest first
	 */
	@SuppressWarnings("unchecked")
	private static Deque<Object[]> countedOperationScopes() {
		ThreadLocal<Deque<Object[]>> shared = sharedScopes;
		if (shared == null) {
			try {
				Field scopes = Class.forName(JavaInstrumentationAdviceThreadSystemToolbox.class.getName(), true, null)
						.getDeclaredField("COUNTED_OPERATION_SCOPES");
				scopes.setAccessible(true);
				shared = (ThreadLocal<Deque<Object[]>>) scopes.get(null);
				sharedScopes = shared;
			} catch (ReflectiveOperationException noAgent) {
				return COUNTED_OPERATION_SCOPES.get();
			}
		}
		return shared.get();
	}

	/**
	 * Uses up one hand-over of a validated task of a scope.
	 *
	 * @param scope the counted operation scope
	 * @param task  the task handed over
	 * @return whether it was validated and not yet handed over as often
	 */
	@SuppressWarnings("unchecked")
	private static boolean consumeExactHandOver(@Nonnull Object[] scope, @Nullable Object task) {
		IdentityHashMap<Object, int[]> remaining = (IdentityHashMap<Object, int[]>) scope[SCOPE_REMAINING];
		int[] count = remaining == null || task == null ? null : remaining.get(task);
		if (count == null || count[0] == 0) {
			return false;
		}
		count[0]--;
		return true;
	}

	/**
	 * Uses up one hand-over of the task a value is or wraps. Each layer is looked
	 * at, from the outside in, since the code may itself hand over a value of a
	 * class the JDK also wraps with, such as a {@code FutureTask}.
	 *
	 * @param scope the counted operation scope
	 * @param value the value handed over
	 * @return the validated task, or {@code null} if there is none left
	 */
	@Nullable
	private static Object consumeHandOver(@Nonnull Object[] scope, @Nullable Object value) {
		Object layer = value;
		while (layer != null) {
			if (consumeExactHandOver(scope, layer)) {
				return layer;
			}
			Object inner = unwrapJdkTaskWrapper(layer);
			if (inner == layer) {
				return null;
			}
			layer = inner;
		}
		return null;
	}

	/**
	 * Tells whether the JDK reached this thread operation while running another one
	 * whose check already counted the code's task. Only JDK methods between this
	 * operation and the first supervised or other non-JDK method count, so a thread
	 * that supervised code starts itself, even from a callback, is still checked.
	 * The frame of a method reference such as {@code pool::execute} is hidden from
	 * an ordinary stack walk.
	 *
	 * @param walker       the walker, which decides whether hidden frames count
	 * @param ownOperation whether this operation is itself a method of the
	 *                     supervised code, such as an {@code execute} of its own
	 *                     pool, which the JDK then has to have called directly
	 * @return whether an enclosing counted operation exists
	 */
	private static boolean isInsideCountedThreadOperation(@Nonnull StackWalker walker, boolean ownOperation) {
		return walker.walk(frames -> {
			java.util.Iterator<java.lang.StackWalker.StackFrame> iterator = frames.iterator();
			boolean operationFrameSeen = false;
			while (iterator.hasNext()) {
				java.lang.StackWalker.StackFrame frame = iterator.next();
				String className = frame.getClassName();
				if (!operationFrameSeen && className.startsWith("de.tum.cit.ase.ares.api.")) {
					continue;
				}
				if (!isJdkClassName(className) && (operationFrameSeen || !ownOperation)) {
					return Boolean.FALSE;
				}
				if (operationFrameSeen && isCountedThreadOperation(className, frame.getMethodName())) {
					return Boolean.TRUE;
				}
				operationFrameSeen = true;
			}
			return Boolean.FALSE;
		});
	}

	/**
	 * Tells whether this thread operation is part of a counted operation whose own
	 * check counted the task, so it is not counted again. It never is under a pool
	 * that overrides a task substituting hook, nor for a thread a factory may have
	 * replaced. A task that a wrapping operation or a future's step hands to {@code
	 * execute}, or that a pool of the code gets, must be validated, which this uses
	 * up. A map's bulk operation passes only for its workers. A pool may ask a
	 * factory for a thread: none starts yet.
	 *
	 * @param declaringTypeName the class of the operation
	 * @param methodName        its name
	 * @param parameters        its arguments, or {@code null}
	 * @param instance          the receiver, or {@code null}
	 * @param outcome           receives the task whose hand-over was used up, which
	 *                          the operation may hand on once, or {@code null}
	 * @return whether the operation needs no check of its own
	 */
	private static boolean takeCountedOperationExemption(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nullable Object instance, @Nullable Object[] outcome) {
		Object[] scope = countedOperationScopes().peek();
		if (scope == null || !Boolean.TRUE.equals(scope[SCOPE_HOOKS_INTACT])) {
			return false;
		}
		if (callsTheOverriddenOperation(scope, declaringTypeName, methodName, instance)) {
			if (isStartOfAThread(methodName, instance)) {
				return true;
			}
			return TASK_COLLECTION_OPERATIONS.contains(methodName) ? passesOnAValidatedBatch(scope, parameters, outcome)
					: passesOnAValidatedTask(scope, parameters, outcome);
		}
		boolean ownExecute = "execute".equals(methodName) && !isJdkClassName(declaringTypeName);
		boolean ownFactory = "newThread".equals(methodName) && !isJdkClassName(declaringTypeName) && parameters != null
				&& parameters.length == 1 && isPoolWorkerTask(parameters[0]);
		if (!isInsideCountedThreadOperation(ownFactory ? StackWalker.getInstance() : HIDDEN_FRAME_WALKER,
				ownExecute || ownFactory)) {
			return "execute".equals(methodName) && isInsideCountedThreadOperation(StackWalker.getInstance(), ownExecute)
					&& passesOnAValidatedTask(scope, parameters, outcome);
		}
		if (ownFactory) {
			return true;
		}
		if (isJdkVirtualThread(instance)) {
			Object task = taskOrNull((Thread) instance);
			return isPoolWorkerTask(task) || consumeHandOver(scope, task) != null;
		}
		if (instance instanceof Thread thread && !runsOnlyPoolWork(thread)) {
			boolean runsAValidatedTask = Boolean.TRUE.equals(scope[SCOPE_STARTS_A_THREAD_PER_TASK])
					&& thread.getClass() == Thread.class && consumeHandOver(scope, taskOrNull(thread)) != null;
			if (runsAValidatedTask) {
				JavaInstrumentationThreadSystemCallSite.recordAllowedThread(thread, variableToClassname(thread));
			}
			return runsAValidatedTask;
		}
		if (ownExecute || "execute".equals(methodName)
				&& (Boolean.TRUE.equals(scope[SCOPE_WRAPS_TASKS]) || isCompletionScope(scope))) {
			return passesOnAValidatedTask(scope, parameters, outcome);
		}
		return instance instanceof ForkJoinWorkerThread
				|| !((String) scope[SCOPE_OPERATION]).startsWith(CONCURRENT_MAP_PREFIX);
	}

	/**
	 * Uses up one hand-over of the task an operation is given as its first argument
	 * and lets that operation hand it on once.
	 *
	 * @param scope      the counted operation scope
	 * @param parameters the operation's arguments, or {@code null}
	 * @param outcome    receives the task, or {@code null}
	 * @return whether the task was validated and not yet handed over as often
	 */
	private static boolean passesOnAValidatedTask(@Nonnull Object[] scope, @Nullable Object[] parameters,
			@Nullable Object[] outcome) {
		Object task = parameters == null || parameters.length == 0 ? null : consumeHandOver(scope, parameters[0]);
		if (task != null && outcome != null) {
			outcome[OUTCOME_VALIDATED] = validatedFunction(task);
		}
		return task != null;
	}

	/**
	 * Uses up one hand-over of each task of the batch an operation is given as its
	 * first argument and lets that operation hand each on once. A batch that is no
	 * plain JDK collection, or that holds any other task, uses up nothing, so the
	 * operation is checked as a whole.
	 *
	 * @param scope      the counted operation scope
	 * @param parameters the operation's arguments, or {@code null}
	 * @param outcome    receives the tasks, or {@code null}
	 * @return whether every task was validated and not yet handed over as often
	 */
	@SuppressWarnings("unchecked")
	private static boolean passesOnAValidatedBatch(@Nonnull Object[] scope, @Nullable Object[] parameters,
			@Nullable Object[] outcome) {
		if (parameters == null || parameters.length == 0 || !(parameters[0] instanceof Collection<?> batch)
				|| !isPlainCollection(batch)) {
			return false;
		}
		List<Object> handedOver = new ArrayList<>();
		for (Object given : new ArrayList<Object>(batch)) {
			Object task = consumeHandOver(scope, given);
			if (task == null) {
				IdentityHashMap<Object, int[]> remaining = (IdentityHashMap<Object, int[]>) scope[SCOPE_REMAINING];
				handedOver.forEach(taken -> remaining.get(taken)[0]++);
				return false;
			}
			handedOver.add(task);
		}
		if (outcome != null) {
			outcome[OUTCOME_VALIDATED] = validatedTasks(new Object[] { handedOver }, true);
		}
		return true;
	}

	/**
	 * Tells whether a call starts a thread through the thread's own {@code start}.
	 *
	 * @param methodName the method called
	 * @param instance   the receiver, or {@code null}
	 * @return whether it is such a call
	 */
	private static boolean isStartOfAThread(@Nonnull String methodName, @Nullable Object instance) {
		return instance instanceof Thread && "start".equals(methodName);
	}

	/**
	 * Tells whether a method of a pool or thread the supervised code wrote calls
	 * the method of the same name it overrides, on the same pool or thread. AspectJ
	 * does not count such a call through {@code super} again, since the task or
	 * thread was already counted. No thread can start twice.
	 *
	 * @param scope             the newest counted operation scope
	 * @param declaringTypeName the class of the operation called
	 * @param methodName        its name
	 * @param instance          the receiver, or {@code null}
	 * @return whether it is such a call
	 */
	private static boolean callsTheOverriddenOperation(@Nonnull Object[] scope, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nullable Object instance) {
		String overriding = (String) scope[SCOPE_OPERATION];
		return instance != null && scope[SCOPE_OWN_RECEIVER] == instance && overriding.endsWith("." + methodName)
				&& !(declaringTypeName + "." + methodName).equals(overriding);
	}

	/**
	 * Tells whether a task is the JDK's own worker of a {@code ThreadPoolExecutor},
	 * which runs only tasks handed to its pool.
	 *
	 * @param task the task, or {@code null}
	 * @return whether it is one
	 */
	private static boolean isPoolWorkerTask(@Nullable Object task) {
		return task != null && task.getClass().getClassLoader() == null
				&& POOL_WORKER_TASK_CLASS.equals(task.getClass().getName());
	}

	/**
	 * Reads the task of a thread, or {@code null} when it cannot be read, so the
	 * thread is then checked on its own.
	 *
	 * @param thread the thread
	 * @return its task, or {@code null}
	 */
	@Nullable
	private static Object taskOrNull(@Nonnull Thread thread) {
		try {
			return readThreadTask(thread);
		} catch (SecurityException unreadable) {
			return null;
		}
	}

	/**
	 * Tells whether the JDK's own virtual thread code reached this operation, with
	 * only JDK code between: it sets up the threads that carry virtual threads or
	 * wait for the network for them, passes a start on, or hands a started or woken
	 * virtual thread to a carrier. The operation itself is not looked at, so a
	 * start is still checked once, and what runs on such a thread is no such code.
	 *
	 * @return whether the JDK only runs virtual threads that were checked
	 */
	private static boolean isInsideVirtualThreadCode() {
		return CLASS_STACK_WALKER.walk(frames -> Boolean.valueOf(isBelowJdkFramesOnly(frames.iterator(), true,
				frame -> runsVirtualThreads(frame.getClassName()) && !"run".equals(frame.getMethodName()))));
	}

	/**
	 * Tells whether a class is one the JDK runs virtual threads with: the threads
	 * themselves, the ones that carry them, and the ones that wait for the network
	 * for them.
	 *
	 * @param className the name of a class of the JDK
	 * @return whether it is one
	 */
	private static boolean runsVirtualThreads(@Nonnull String className) {
		return VIRTUAL_THREAD_CLASS.equals(className) || "jdk.internal.misc.CarrierThread".equals(className)
				|| className.startsWith("sun.nio.ch.Poller");
	}

	/**
	 * The allowed thread classes of the running test when it last took a parallel
	 * operation, compared by identity: each test gets an array of its own, and
	 * using up an allowance replaces only the array of the numbers.
	 */
	private static volatile String[] allowancesOfAParallelOperation = null;

	/**
	 * Tells whether the JDK starts a worker of a fork-join pool, one without a task
	 * of its own, to evaluate a stream, with only JDK code between, after the
	 * policy allowed the running test a parallel operation. That operation was
	 * counted, so its workers are not.
	 *
	 * @param instance             the receiver, or {@code null}
	 * @param allowedThreadClasses the current thread allowances, or {@code null}
	 * @return whether it is such a worker
	 */
	private static boolean isWorkerOfAnAllowedParallelStream(@Nullable Object instance,
			@Nullable String[] allowedThreadClasses) {
		return allowedThreadClasses != null && allowedThreadClasses == allowancesOfAParallelOperation
				&& instance instanceof ForkJoinWorkerThread worker && runsOnlyPoolWork(worker)
				&& CLASS_STACK_WALKER.walk(frames -> Boolean.valueOf(isBelowJdkFramesOnly(frames.iterator(), false,
						frame -> "java.util.stream.AbstractPipeline".equals(frame.getClassName()))));
	}

	/** The JDK class that publishes items to subscribers. */
	private static final String PUBLISHER_CLASS = "java.util.concurrent.SubmissionPublisher";

	/** The task with which a publisher hands its items to one subscriber. */
	private static final String PUBLISHER_DELIVERY_CLASS = PUBLISHER_CLASS + "$ConsumerTask";

	/**
	 * Tells whether a publisher of the JDK hands the task that delivers its items
	 * to a pool or thread of the JDK, with only JDK code between. An executor of
	 * the supervised code is still checked for what it starts itself.
	 *
	 * @param instance   the receiver, or {@code null}
	 * @param parameters the arguments, or {@code null}
	 * @return whether it is such a delivery
	 */
	private static boolean isDeliveryOfAPublisher(@Nullable Object instance, @Nullable Object[] parameters) {
		Object argument = parameters == null || parameters.length == 0 ? null : parameters[0];
		Object task = instance instanceof Thread thread && thread.getClass().getClassLoader() == null
				? taskOrNull(thread)
				: argument;
		return task != null && task.getClass().getClassLoader() == null
				&& PUBLISHER_DELIVERY_CLASS.equals(task.getClass().getName())
				&& isBelowPublisher(frame -> PUBLISHER_CLASS.equals(frame.getClassName())
						|| frame.getClassName().startsWith(PUBLISHER_CLASS + "$"));
	}

	/**
	 * Tells whether only JDK code lies between this operation and a wanted method
	 * of a publisher.
	 *
	 * @param wanted the method looked for
	 * @return whether it was reached that way
	 */
	private static boolean isBelowPublisher(
			@Nonnull java.util.function.Predicate<java.lang.StackWalker.StackFrame> wanted) {
		return CLASS_STACK_WALKER
				.walk(frames -> Boolean.valueOf(isBelowJdkFramesOnly(frames.iterator(), false, wanted)));
	}

	/**
	 * Tells whether a delivery belongs to a {@code submit} or {@code offer} of the
	 * supervised code, which was counted, so the delivery is not. The conditions
	 * are those under which such a call counts. A policy that names the class of
	 * the delivery counts each one by that entry instead.
	 *
	 * @param allowedThreadClasses the current thread allowances, or {@code null}
	 * @param restrictedPackage    the package of the supervised code
	 * @return whether the publishing call was counted already
	 */
	private static boolean isPartOfACountedPublication(@Nullable String[] allowedThreadClasses,
			@Nonnull String restrictedPackage) {
		return publisherToken(allowedThreadClasses, null) != null
				&& allowanceIndex(PUBLISHER_DELIVERY_CLASS, allowedThreadClasses) < 0
				&& isBelowPublisher(frame -> PUBLISHER_CLASS.equals(frame.getClassName())
						&& ("submit".equals(frame.getMethodName()) || "offer".equals(frame.getMethodName())))
				&& !isPartOfAParallelOperation() && isImmediateCallerWithinRestrictedPackage(restrictedPackage);
	}

	/**
	 * Finds the policy entry a delivery outside {@code submit} and {@code offer}
	 * counts as, such as the one that greets a new subscriber: the first publisher
	 * entry with a unit left, otherwise the last one.
	 *
	 * @param allowedThreadClasses the current thread allowances, or {@code null}
	 * @param allowedThreadNumbers how many are left of each, or {@code null}
	 * @return the entry, or {@code null} if the policy names none
	 */
	@Nullable
	private static String publisherToken(@Nullable String[] allowedThreadClasses,
			@Nullable int[] allowedThreadNumbers) {
		String token = null;
		for (int i = 0; allowedThreadClasses != null && i < allowedThreadClasses.length; i++) {
			if (allowedThreadClasses[i].startsWith(IMPLICIT_THREAD_OPERATION_PREFIX + "SubmissionPublisher.")) {
				token = allowedThreadClasses[i];
				if (allowedThreadNumbers != null && allowedThreadNumbers[i] > 0) {
					return token;
				}
			}
		}
		return token;
	}

	/**
	 * Tells whether the JDK itself called this parallel operation from another one,
	 * from {@code concat}, or while it evaluates a parallel stream, as to sort it.
	 * Only the direct caller counts, since the JDK may also call a method the
	 * supervised code handed it. That operation was checked, so this one is not.
	 *
	 * @return whether this operation is part of one that was checked
	 */
	private static boolean isPartOfAParallelOperation() {
		return CLASS_STACK_WALKER.walk(frames -> frames
				.dropWhile(frame -> frame.getClassName().startsWith("de.tum.cit.ase.ares.api.")).skip(1).findFirst()
				.filter(JavaInstrumentationAdviceThreadSystemToolbox::isParallelOperation).isPresent());
	}

	/**
	 * Tells whether a frame is a JDK method that makes a stream parallel, joins two
	 * streams or evaluates a step of a parallel stream.
	 *
	 * @param frame the frame
	 * @return whether it is one
	 */
	private static boolean isParallelOperation(@Nonnull java.lang.StackWalker.StackFrame frame) {
		if (jdkModuleName(frame.getDeclaringClass()) == null) {
			return false;
		}
		return switch (frame.getMethodName()) {
		case "parallelStream" -> java.util.Collection.class.isAssignableFrom(frame.getDeclaringClass());
		case "parallel", "concat", "opEvaluateParallel", "opEvaluateParallelLazy" -> java.util.stream.BaseStream.class
				.isAssignableFrom(frame.getDeclaringClass());
		default -> false;
		};
	}

	/**
	 * Reads a call stack, newest frame first: after Ares' own frames, JDK frames
	 * only, up to one that matches. Any other frame first means {@code false}.
	 *
	 * @param frames        the stack, newest first
	 * @param skipOperation whether the first JDK frame, the operation itself, is
	 *                      passed over
	 * @param wanted        the frame looked for
	 * @return {@code true} for exactly that shape
	 */
	static boolean isBelowJdkFramesOnly(@Nonnull java.util.Iterator<java.lang.StackWalker.StackFrame> frames,
			boolean skipOperation, @Nonnull java.util.function.Predicate<java.lang.StackWalker.StackFrame> wanted) {
		boolean jdkFrameSeen = false;
		while (frames.hasNext()) {
			java.lang.StackWalker.StackFrame frame = frames.next();
			if (!jdkFrameSeen && frame.getClassName().startsWith("de.tum.cit.ase.ares.api.")) {
				continue;
			}
			if (jdkModuleName(frame.getDeclaringClass()) == null) {
				return false;
			}
			if ((jdkFrameSeen || !skipOperation) && wanted.test(frame)) {
				return true;
			}
			jdkFrameSeen = true;
		}
		return false;
	}

	/**
	 * Tells whether a thread a pool starts runs only the pool's own work, since a
	 * thread factory, which the supervised code may write, can return any thread.
	 * It must be a JDK class without a task, the fork-join worker or the thread
	 * that waits for delays, or a plain {@code Thread} whose task is a pool's
	 * worker, matched exactly, or a {@code CompletableFuture} step, matched by its
	 * name prefix.
	 *
	 * @param thread the thread about to start
	 * @return whether it runs only what the pool was handed
	 */
	private static boolean runsOnlyPoolWork(@Nonnull Thread thread) {
		if (thread.getClass().getClassLoader() != null) {
			return false;
		}
		try {
			Object task = readThreadTask(thread);
			if (task == null) {
				return thread instanceof ForkJoinWorkerThread
						|| POOL_DELAY_THREAD_CLASS.equals(thread.getClass().getName());
			}
			return thread.getClass() == Thread.class
					&& (isPoolWorkerTask(task) || task.getClass().getClassLoader() == null
							&& task.getClass().getName().startsWith(COMPLETABLE_FUTURE_STEP_PREFIX));
		} catch (SecurityException unreadable) {
			return false;
		}
	}

	/**
	 * Tells whether a pool overrides none of {@link #TASK_SUBSTITUTING_HOOKS} in a
	 * class the supervised code or another non-JDK loader defined, read from the
	 * declared methods without running any of its code.
	 *
	 * @param instance the pool, or {@code null}
	 * @return whether its task wrapping is the JDK's own
	 */
	private static boolean hasIntactHooks(@Nullable Object instance) {
		for (Class<?> type = instance == null ? null : instance.getClass(); type != null
				&& type.getClassLoader() != null; type = type.getSuperclass()) {
			for (Method method : type.getDeclaredMethods()) {
				if (TASK_SUBSTITUTING_HOOKS.contains(method.getName())) {
					return false;
				}
			}
		}
		return true;
	}

	/** The method with which a fork-join pool starts a worker. */
	private static final String CREATE_WORKER = "createWorker";

	/**
	 * What stops a worker a pool wants on its own. The pool takes back what it
	 * counted for that worker, then the agent drops the exception, so nobody sees
	 * it.
	 */
	private static final SecurityException WORKER_WITHHELD = new SecurityException(CREATE_WORKER);

	/**
	 * The fork-join pools the supervised code made start a counted worker, or one
	 * whose class the policy names, compared by identity and held weakly. A later
	 * test limits them too, apart from the common pool, which all code of the JVM
	 * shares.
	 */
	private static final List<WeakReference<Object>> POOLS_WITH_COUNTED_WORKERS = new ArrayList<>();

	/**
	 * The places the running test's counted workers take, each with a weak
	 * reference to the pool, one to the worker, and the class it counted by. A
	 * place whose worker ended is free. This list is also the lock for the pools
	 * and {@link #allowancesOfCountedWorkers}.
	 */
	private static final List<Object[]> COUNTED_WORKERS = new ArrayList<>();

	/**
	 * The allowed thread classes of the test that {@link #COUNTED_WORKERS} belongs
	 * to, compared by identity: each test gets an array of its own.
	 */
	private static String[] allowancesOfCountedWorkers = null;

	/**
	 * The workers of limited pools that Ares let start, each with a weak reference
	 * to the worker, one to the pool that started it, and whether another took over
	 * from it while it was ending. Workers of an earlier test stay in it.
	 * {@link #COUNTED_WORKERS} is its lock too.
	 */
	private static final List<Object[]> KNOWN_WORKERS = new ArrayList<>();

	/** The pool that is creating a worker on this thread. */
	private static final ThreadLocal<Object> CREATING_POOL = new ThreadLocal<>();

	/**
	 * Remembers the pool that is creating a worker on this thread, or that none is
	 * any more.
	 *
	 * @param pool the pool, or {@code null}
	 * @return what was remembered before, or {@code null}
	 */
	@Nullable
	public static Object swapCreatingPool(@Nullable Object pool) {
		Object before = CREATING_POOL.get();
		if (pool == null) {
			CREATING_POOL.remove();
		} else {
			CREATING_POOL.set(pool);
		}
		return before;
	}

	/**
	 * Returns the pool that starts a worker. Its factory may have returned a worker
	 * of another pool, which still counts for the pool that starts it.
	 *
	 * @param worker the worker
	 * @return the pool
	 */
	@Nonnull
	private static Object startingPoolOf(@Nonnull ForkJoinWorkerThread worker) {
		Object creating = CREATING_POOL.get();
		return creating == null ? poolOf(worker) : creating;
	}

	/**
	 * Lets the only worker of a pool start without a unit, so that the tasks of the
	 * pool run. Any worker that has not ended counts, even if the pool has given it
	 * up, so there is never more than one such worker at a time.
	 *
	 * @param pool   the pool that starts the worker
	 * @param worker the new worker
	 * @param ending a worker that is about to end, or {@code null}
	 * @return whether it is the only one
	 */
	private static boolean startsAsTheOnlyOne(@Nonnull Object pool, @Nonnull ForkJoinWorkerThread worker,
			@Nullable Thread ending) {
		synchronized (COUNTED_WORKERS) {
			if (livingWorkersOf(pool).anyMatch(known -> ((WeakReference<?>) known[0]).get() != ending)) {
				return false;
			}
			rememberKnownWorker(pool, worker);
			return true;
		}
	}

	/**
	 * Lists the known workers of a pool that have not ended. The caller holds the
	 * lock.
	 *
	 * @param pool the pool
	 * @return their entries
	 */
	@Nonnull
	private static Stream<Object[]> livingWorkersOf(@Nonnull Object pool) {
		return KNOWN_WORKERS.stream().filter(known -> ((WeakReference<?>) known[1]).get() == pool
				&& ((WeakReference<?>) known[0]).get() instanceof Thread worker && !hasEnded(worker));
	}

	/**
	 * Remembers a worker that Ares lets start. If it belongs to another pool than
	 * the one that starts it, that pool is limited from now on as well.
	 *
	 * @param pool   the pool that starts it
	 * @param worker the worker
	 */
	private static void rememberKnownWorker(@Nonnull Object pool, @Nonnull ForkJoinWorkerThread worker) {
		synchronized (COUNTED_WORKERS) {
			KNOWN_WORKERS.removeIf(known -> !(((WeakReference<?>) known[0]).get() instanceof Thread other)
					|| other == worker || hasEnded(other));
			KNOWN_WORKERS.add(new Object[] { new WeakReference<Thread>(worker), new WeakReference<>(pool), false });
			limitFromNowOn(pool);
			limitFromNowOn(poolOf(worker));
		}
	}

	/**
	 * Limits the workers of a pool. The caller holds the lock.
	 *
	 * @param pool the pool
	 */
	private static void limitFromNowOn(@Nonnull Object pool) {
		POOLS_WITH_COUNTED_WORKERS.removeIf(limited -> limited.get() == null || limited.get() == pool);
		POOLS_WITH_COUNTED_WORKERS.add(new WeakReference<>(pool));
	}

	/**
	 * Returns the worker that is about to end and asks its pool for another one.
	 * Its thread may live on, since the supervised code can handle what ended it.
	 * So nobody takes over from it while an earlier one that was replaced lives,
	 * nor if another pool started it, since it then leaves no gap in this one.
	 *
	 * @param pool the pool that starts the new worker
	 * @return the worker, or {@code null} if none may be replaced
	 */
	@Nullable
	private static Thread replaceableWorkerOf(@Nonnull Object pool) {
		if (!(Thread.currentThread() instanceof ForkJoinWorkerThread ending)
				|| !isStartedByItsPool("deregisterWorker")) {
			return null;
		}
		synchronized (COUNTED_WORKERS) {
			boolean leavesNoGap = KNOWN_WORKERS.stream().anyMatch(known -> ((WeakReference<?>) known[0]).get() == ending
					&& ((WeakReference<?>) known[1]).get() != pool);
			return leavesNoGap || livingWorkersOf(pool).anyMatch(known -> Boolean.TRUE.equals(known[2])) ? null
					: ending;
		}
	}

	/**
	 * Remembers that another worker took over from one that was ending.
	 *
	 * @param pool   the pool
	 * @param ending the worker, or {@code null} if there was none
	 */
	private static void rememberReplacement(@Nonnull Object pool, @Nullable Thread ending) {
		if (ending == null) {
			return;
		}
		synchronized (COUNTED_WORKERS) {
			KNOWN_WORKERS.removeIf(known -> ((WeakReference<?>) known[0]).get() == ending);
			KNOWN_WORKERS.add(new Object[] { new WeakReference<>(ending), new WeakReference<>(pool), true });
		}
	}

	/**
	 * Tells from the thread's own state whether it ended, since the supervised code
	 * may override the method that tells it. From Java 19 on, the state is in the
	 * field {@code holder}. It is read before {@code isAlive()}, otherwise a thread
	 * that starts in between would seem to have ended.
	 *
	 * @param thread the thread
	 * @return whether it ended
	 */
	private static boolean hasEnded(@Nonnull Thread thread) {
		boolean inHolder = Arrays.stream(Thread.class.getDeclaredFields())
				.anyMatch(field -> "holder".equals(field.getName()));
		Object owner = inHolder ? readJdkField(Thread.class, "holder", thread) : thread;
		boolean started = !Integer.valueOf(0)
				.equals(readJdkField(inHolder ? owner.getClass() : Thread.class, "threadStatus", owner));
		return started && !thread.isAlive();
	}

	/**
	 * Reads a field of a JDK class.
	 *
	 * @param type  the class that declares it
	 * @param name  its name
	 * @param owner the object
	 * @return its value
	 */
	private static Object readJdkField(@Nonnull Class<?> type, @Nonnull String name, @Nonnull Object owner) {
		try {
			return readField(type.getDeclaredField(name), owner);
		} catch (NoSuchFieldException e) {
			throw new SecurityException(localize("security.advice.thread.task.reflection.error", owner), e);
		}
	}

	/**
	 * Tells whether an exception only withholds a worker from a fork-join pool.
	 *
	 * @param thrown the exception, or {@code null}
	 * @return whether it does
	 */
	public static boolean isWorkerWithheld(@Nullable Throwable thrown) {
		return thrown == WORKER_WITHHELD;
	}

	/**
	 * Returns the pool of a worker from its field, since the supervised code may
	 * override the method that names it.
	 *
	 * @param worker the worker
	 * @return its pool
	 */
	@Nonnull
	private static Object poolOf(@Nonnull ForkJoinWorkerThread worker) {
		return readJdkField(ForkJoinWorkerThread.class, "pool", worker);
	}

	/**
	 * Forgets the workers counted in an earlier test, and that the common pool had
	 * one. The caller holds the lock.
	 *
	 * @param allowedThreadClasses the current thread allowances
	 */
	private static void keepOnlyWorkersOf(@Nullable String[] allowedThreadClasses) {
		if (allowancesOfCountedWorkers != allowedThreadClasses) {
			COUNTED_WORKERS.clear();
			POOLS_WITH_COUNTED_WORKERS.removeIf(limited -> limited.get() == ForkJoinPool.commonPool());
			allowancesOfCountedWorkers = allowedThreadClasses;
		}
	}

	/**
	 * Remembers a worker the policy counted, and that its pool is limited from now
	 * on.
	 *
	 * @param worker               the worker
	 * @param allowedThreadClasses the current thread allowances
	 */
	private static void rememberCountedWorker(@Nonnull ForkJoinWorkerThread worker,
			@Nullable String[] allowedThreadClasses) {
		Object pool = startingPoolOf(worker);
		String workerClass = variableToClassname(worker);
		synchronized (COUNTED_WORKERS) {
			keepOnlyWorkersOf(allowedThreadClasses);
			COUNTED_WORKERS
					.add(new Object[] { new WeakReference<>(pool), new WeakReference<Thread>(worker), workerClass });
			rememberKnownWorker(pool, worker);
		}
	}

	/**
	 * Gives a new worker the place of one of the same pool and class that ended or
	 * is the thread given, so it needs no unit of its own.
	 *
	 * @param worker               the new worker
	 * @param ending               a worker that is about to end, or {@code null}
	 * @param allowedThreadClasses the current thread allowances
	 * @return whether there was such a place
	 */
	private static boolean takesAFreePlace(@Nonnull ForkJoinWorkerThread worker, @Nullable Thread ending,
			@Nullable String[] allowedThreadClasses) {
		Object pool = startingPoolOf(worker);
		String workerClass = variableToClassname(worker);
		synchronized (COUNTED_WORKERS) {
			keepOnlyWorkersOf(allowedThreadClasses);
			for (Object[] place : COUNTED_WORKERS) {
				Thread owner = (Thread) ((WeakReference<?>) place[1]).get();
				boolean free = owner == null || owner == ending || hasEnded(owner);
				if (free && ((WeakReference<?>) place[0]).get() == pool && workerClass.equals(place[2])) {
					place[1] = new WeakReference<Thread>(worker);
					rememberKnownWorker(pool, worker);
					rememberReplacement(pool, owner == ending ? ending : null);
					return true;
				}
			}
			return false;
		}
	}

	/**
	 * Tells whether a pool has had a worker the policy counted.
	 *
	 * @param pool                 the pool
	 * @param allowedThreadClasses the current thread allowances
	 * @return whether its workers are limited
	 */
	private static boolean isLimited(@Nonnull Object pool, @Nullable String[] allowedThreadClasses) {
		synchronized (COUNTED_WORKERS) {
			keepOnlyWorkersOf(allowedThreadClasses);
			return POOLS_WITH_COUNTED_WORKERS.stream().anyMatch(limited -> limited.get() == pool);
		}
	}

	/**
	 * Tells whether only the JDK is behind the start of a worker: a worker of the
	 * same pool asks for it, or no other code is on the call stack.
	 *
	 * @param pool the pool of the new worker
	 * @return whether the pool wants the worker on its own
	 */
	private static boolean isWantedByThePoolItself(@Nonnull Object pool) {
		return Thread.currentThread() instanceof ForkJoinWorkerThread asking && poolOf(asking) == pool
				|| CLASS_STACK_WALKER.walk(
						frames -> frames.dropWhile(frame -> frame.getClassName().startsWith("de.tum.cit.ase.ares.api."))
								.allMatch(frame -> jdkModuleName(frame.getDeclaringClass()) != null));
	}

	/**
	 * Tells whether a worker's pool wants another worker while the first looks for
	 * tasks or ends. A worker class may override {@code run()}, so supervised code
	 * can be further down the call stack without asking for anything. A refusal
	 * would end the worker, and the task it has just taken would be lost.
	 *
	 * @param methodName the method that starts the thread
	 * @param instance   the thread, or {@code null}
	 * @return whether only the pool asks
	 */
	private static boolean isWantedFromInsideAWorker(@Nonnull String methodName, @Nullable Object instance) {
		return isStartOfAThread(methodName, instance) && instance instanceof ForkJoinWorkerThread worker
				&& isStartedByItsPool(CREATE_WORKER) && Thread.currentThread() instanceof ForkJoinWorkerThread asking
				&& poolOf(asking) == startingPoolOf(worker)
				&& (isStartedByItsPool("runWorker") || isStartedByItsPool("deregisterWorker"));
	}

	/**
	 * Limits the pool of a worker that needs no unit, since the task handed over
	 * with {@code submit} or {@code execute} was counted for it. This holds only if
	 * the policy names a thread class it belongs to, and then says how many more
	 * the pool may start itself. An entry such as {@code *} or {@code Runnable}
	 * does not count here, since it is for tasks too, and those workers would use
	 * up their units.
	 *
	 * @param methodName           the method that starts the thread
	 * @param instance             the thread, or {@code null}
	 * @param allowedThreadClasses the current thread allowances
	 */
	private static void limitThePoolOfACoveredWorker(@Nonnull String methodName, @Nullable Object instance,
			@Nullable String[] allowedThreadClasses) {
		if (allowedThreadClasses == null || !isStartOfAThread(methodName, instance)
				|| !(instance instanceof ForkJoinWorkerThread worker) || !isStartedByItsPool(CREATE_WORKER)) {
			return;
		}
		int entry = allowanceIndex(variableToClassname(worker), allowedThreadClasses);
		if (entry < 0 || !threadClassMatches(allowedThreadClasses[entry], "java.lang.Thread")) {
			return;
		}
		synchronized (COUNTED_WORKERS) {
			keepOnlyWorkersOf(allowedThreadClasses);
			rememberKnownWorker(startingPoolOf(worker), worker);
		}
	}

	/**
	 * Limits a worker that a fork-join pool starts without the supervised code on
	 * the call stack, once that pool is limited. It takes the place of one that
	 * ended, otherwise a unit. With neither, the pool goes on with the workers it
	 * has, and only a pool without any gets one, so that its tasks run. The
	 * replacement of an uncounted worker that ends needs no unit, since the pool
	 * does not grow. A worker of another pool always needs a place or a unit.
	 *
	 * @param methodName           the method that starts the thread
	 * @param instance             the thread, or {@code null}
	 * @param allowedThreadClasses the current thread allowances
	 * @param allowedThreadNumbers how many are left of each
	 * @throws SecurityException if the pool gets no further worker, which ends
	 *                           inside the pool
	 */
	private static void limitAWorkerThePoolWants(@Nonnull String methodName, @Nullable Object instance,
			@Nullable String[] allowedThreadClasses, @Nullable int[] allowedThreadNumbers) {
		if (!isStartOfAThread(methodName, instance) || !(instance instanceof ForkJoinWorkerThread worker)
				|| !isStartedByItsPool(CREATE_WORKER)) {
			return;
		}
		Object pool = startingPoolOf(worker);
		if (!isLimited(pool, allowedThreadClasses)) {
			return;
		}
		if (!isWantedByThePoolItself(pool)) {
			rememberKnownWorker(pool, worker);
			return;
		}
		long start = System.nanoTime();
		while (!mayStartForItsPool(worker, pool, allowedThreadClasses, allowedThreadNumbers)) {
			if (hasAWorkingWorker(pool) || System.nanoTime() - start > WAIT_FOR_ENDING_WORKER_NANOS) {
				throw WORKER_WITHHELD;
			}
			java.util.concurrent.locks.LockSupport.parkNanos(1_000_000);
		}
	}

	/** How long Ares waits for the last worker of a pool to end: half a second. */
	private static final long WAIT_FOR_ENDING_WORKER_NANOS = 500_000_000;

	/**
	 * Tells whether a worker still works for a pool: the one that asks for another,
	 * or one Ares knows. A pool gives a worker up a moment before it takes the
	 * worker off its list, so Ares looks twice, unless a worker asks.
	 *
	 * @param pool the pool
	 * @return whether one does
	 */
	private static boolean hasAWorkingWorker(@Nonnull Object pool) {
		if (Thread.currentThread() instanceof ForkJoinWorkerThread asking && isListed(pool, asking)) {
			return true;
		}
		if (!listsAKnownWorker(pool)) {
			return false;
		}
		java.util.concurrent.locks.LockSupport.parkNanos(100_000);
		return listsAKnownWorker(pool);
	}

	/**
	 * Tells whether a pool lists one of the workers Ares knows.
	 *
	 * @param pool the pool
	 * @return whether it does
	 */
	private static boolean listsAKnownWorker(@Nonnull Object pool) {
		synchronized (COUNTED_WORKERS) {
			return livingWorkersOf(pool)
					.anyMatch(known -> ((WeakReference<?>) known[0]).get() instanceof ForkJoinWorkerThread worker
							&& isListed(pool, worker));
		}
	}

	/**
	 * Tells whether a pool lists the queue of a worker, which it does until it has
	 * given the worker up. The size of the pool does not tell, since it includes
	 * the workers that other threads are just asking for.
	 *
	 * @param pool   the pool
	 * @param worker the worker
	 * @return whether it does
	 */
	private static boolean isListed(@Nonnull Object pool, @Nonnull ForkJoinWorkerThread worker) {
		Object[] queues = (Object[]) readJdkField(ForkJoinPool.class, "queues", pool);
		Object queue = readJdkField(ForkJoinWorkerThread.class, "workQueue", worker);
		return queues != null && queue != null && Arrays.stream(queues).anyMatch(listed -> listed == queue);
	}

	/**
	 * Decides whether a worker that a limited pool wants may start, and remembers
	 * it if so. See {@link #limitAWorkerThePoolWants} for the rules.
	 *
	 * @param worker               the new worker
	 * @param pool                 the pool that starts it
	 * @param allowedThreadClasses the current thread allowances
	 * @param allowedThreadNumbers how many are left of each
	 * @return whether it may start
	 */
	private static boolean mayStartForItsPool(@Nonnull ForkJoinWorkerThread worker, @Nonnull Object pool,
			@Nullable String[] allowedThreadClasses, @Nullable int[] allowedThreadNumbers) {
		String workerClass = variableToClassname(worker);
		Thread ending = replaceableWorkerOf(pool);
		if (takesAFreePlace(worker, ending, allowedThreadClasses)) {
			return true;
		}
		boolean isItsOwn = poolOf(worker) == pool;
		if (isItsOwn && ending != null && workerClass.equals(variableToClassname(ending))) {
			rememberKnownWorker(pool, worker);
			rememberReplacement(pool, ending);
			return true;
		}
		if (checkIfThreadIsForbidden(new ThreadTarget(workerClass), allowedThreadClasses, allowedThreadNumbers, true)) {
			if (isItsOwn && startsAsTheOnlyOne(pool, worker, ending)) {
				rememberReplacement(pool, ending);
				return true;
			}
			return false;
		}
		rememberCountedWorker(worker, allowedThreadClasses);
		return true;
	}

	/**
	 * Tells whether a method of {@code ForkJoinPool} led to this thread start, with
	 * only JDK code between.
	 *
	 * @param methodName the method
	 * @return whether it did
	 */
	private static boolean isStartedByItsPool(@Nonnull String methodName) {
		return CLASS_STACK_WALKER.walk(frames -> Boolean.valueOf(isBelowJdkFramesOnly(frames.iterator(), true,
				frame -> frame.getDeclaringClass() == ForkJoinPool.class && methodName.equals(frame.getMethodName()))));
	}

	/**
	 * Removes the tasks waiting in a fork-join pool whose first worker is refused.
	 * The pool queues a task before it starts a worker. Left there, the task would
	 * run once a later worker is allowed, or keep the pool from starting one for
	 * later tasks. Only classes of the JDK are asked, so no supervised code runs.
	 *
	 * @param methodName the refused method
	 * @param refused    the thread it was called on, or {@code null}
	 */
	private static void dropTasksOfARefusedWorker(@Nonnull String methodName, @Nullable Object refused) {
		if (!"start".equals(methodName) || !(refused instanceof ForkJoinWorkerThread worker)
				|| jdkModuleName(worker.getClass()) == null || worker.getState() != Thread.State.NEW) {
			return;
		}
		ForkJoinPool pool = worker.getPool();
		if (pool.getClass() != ForkJoinPool.class || pool.getPoolSize() > 1) {
			return;
		}
		try {
			Method drain = ForkJoinPool.class.getDeclaredMethod("drainTasksTo", Collection.class);
			drain.setAccessible(true);
			drain.invoke(pool, new ArrayList<>());
		} catch (ReflectiveOperationException | InaccessibleObjectException closedToAres) {
			return;
		}
	}

	/**
	 * The classes the JDK wraps a task in, each with the field that holds the task.
	 */
	private static final java.util.Map<String, String> JDK_TASK_WRAPPERS = java.util.Map.ofEntries(
			java.util.Map.entry("java.util.concurrent.ThreadPerTaskExecutor$TaskRunner", "task"),
			java.util.Map.entry("java.util.concurrent.ExecutorCompletionService$QueueingFuture", "task"),
			java.util.Map.entry("java.util.concurrent.FutureTask", "callable"),
			java.util.Map.entry("java.util.concurrent.Executors$RunnableAdapter", "task"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$AsyncSupply", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$AsyncRun", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$UniApply", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$BiApply", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$UniAccept", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$UniRun", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$UniWhenComplete", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$UniHandle", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$UniExceptionally", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$UniCompose", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$UniComposeExceptionally", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$BiAccept", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$BiRun", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$OrApply", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$OrAccept", "fn"),
			java.util.Map.entry("java.util.concurrent.CompletableFuture$OrRun", "fn"));

	/**
	 * Removes one of the JDK's own wrappers around a task. Each is matched by its
	 * exact class and read without running any code of the value.
	 *
	 * @param value the value handed to the pool
	 * @return the value inside the wrapper, or the value itself if it is none
	 */
	@Nullable
	private static Object unwrapJdkTaskWrapper(@Nonnull Object value) {
		if (value.getClass().getClassLoader() != null) {
			return value;
		}
		String className = value.getClass().getName();
		if (THREAD_BOUND_FUTURE_CLASS.equals(className)) {
			return unwrapThreadBoundFuture(value);
		}
		String fieldName = JDK_TASK_WRAPPERS.get(className);
		return fieldName == null ? value : readFieldOfExactJdkClass(value, className, fieldName);
	}

	/**
	 * Reads the task inside the future a pool with one thread per task makes, which
	 * keeps it in the field it inherits from {@code FutureTask}.
	 *
	 * @param value the future
	 * @return the task, or the future itself if it cannot be read
	 */
	@Nullable
	private static Object unwrapThreadBoundFuture(@Nonnull Object value) {
		try {
			return readField(java.util.concurrent.FutureTask.class.getDeclaredField("callable"), value);
		} catch (NoSuchFieldException | SecurityException unreadable) {
			return value;
		}
	}

	/**
	 * The future a pool with one thread per task makes for each task.
	 */
	private static final String THREAD_BOUND_FUTURE_CLASS = "java.util.concurrent.ThreadPerTaskExecutor$ThreadBoundFuture";

	/**
	 * Copies each plain JDK collection among the arguments of {@code invokeAll} or
	 * {@code invokeAny} once, so the classes, the allowances and the tasks recorded
	 * for the call all come from the same reading, even if another thread changes
	 * the collection meanwhile. Any other argument is kept as it is.
	 *
	 * @param parameters the arguments, or {@code null}
	 * @return the arguments with each plain collection replaced by its copy
	 */
	@Nullable
	static Object[] snapshotTaskCollections(@Nullable Object[] parameters) {
		if (parameters == null) {
			return null;
		}
		Object[] snapshot = parameters.clone();
		for (int i = 0; i < snapshot.length; i++) {
			if (snapshot[i] instanceof Collection<?> tasks && isPlainCollection(tasks)) {
				snapshot[i] = new ArrayList<Object>(tasks);
			}
		}
		return snapshot;
	}

	/**
	 * Counts the tasks a check validated, by identity: the entries of the copies of
	 * the collections given to {@code invokeAll} or {@code invokeAny} that the
	 * check read, or else each argument that is itself a task.
	 *
	 * @param parameters              the arguments
	 * @param taskCollectionOperation whether the call is {@code invokeAll} or
	 *                                {@code invokeAny}
	 * @return each validated task with how often it was validated
	 */
	@Nonnull
	static IdentityHashMap<Object, int[]> validatedTasks(@Nullable Object[] parameters,
			boolean taskCollectionOperation) {
		IdentityHashMap<Object, int[]> validated = new IdentityHashMap<>();
		for (Object parameter : parameters == null ? new Object[0] : parameters) {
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
	 * Opens the scope of a counted operation whose check passed or which was
	 * exempt, so the JDK's work inside it is judged against that scope. One of
	 * {@link #OVERRIDABLE_TASK_OPERATIONS} of a pool the supervised code wrote gets
	 * one as well, and so does {@code start} of a thread it wrote, for the call to
	 * the method each overrides.
	 *
	 * @param declaringTypeName the class of the operation
	 * @param methodName        its name
	 * @param instance          the receiver, or {@code null}
	 * @param outcome           what the check found out, indexed by
	 *                          {@code OUTCOME_*}
	 * @return whether a scope was opened, which the call's end must close
	 */
	@SuppressWarnings("unchecked")
	private static boolean openCountedOperationScope(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object instance, @Nonnull Object[] outcome) {
		String operation = declaringTypeName + "." + methodName;
		boolean exempted = Boolean.TRUE.equals(outcome[OUTCOME_EXEMPTED]);
		boolean ownReceiver = !isJdkClassName(declaringTypeName)
				&& (isStartOfAThread(methodName, instance) || instance instanceof java.util.concurrent.Executor
						&& OVERRIDABLE_TASK_OPERATIONS.contains(methodName));
		if (!ownReceiver && !isCountedThreadOperation(declaringTypeName, methodName)
				|| !exempted && outcome[OUTCOME_VALIDATED] == null) {
			return false;
		}
		Deque<Object[]> scopes = countedOperationScopes();
		Object[] parent = scopes.peek();
		boolean inherits = exempted && parent != null;
		boolean hooksIntact = hasIntactHooks(instance)
				&& (!inherits || Boolean.TRUE.equals(parent[SCOPE_HOOKS_INTACT]));
		scopes.push(
				new Object[] { hooksIntact, WRAPPING_THREAD_OPERATIONS.contains(operation),
						inherits && outcome[OUTCOME_VALIDATED] == null ? parent[SCOPE_REMAINING]
								: outcome[OUTCOME_VALIDATED],
						THREAD_PER_TASK_OPERATIONS.contains(operation), ownReceiver ? instance : null, operation,
						outcome[OUTCOME_COUNTED] });
		if (!exempted && isCompletionScope(scopes.peek())) {
			rememberWaitingFunctions((IdentityHashMap<Object, int[]>) scopes.peek()[SCOPE_REMAINING]);
		}
		return true;
	}

	/**
	 * Lists the classes the {@code start} a thread overrides was counted by. The
	 * call to the method it overrides counts only what the thread got since.
	 *
	 * @param instance the thread
	 * @return the classes, or {@code null} if this is no such call
	 */
	@Nullable
	@SuppressWarnings("unchecked")
	private static Set<String> classesCountedByOwnStart(@Nullable Object instance) {
		Object[] scope = countedOperationScopes().peek();
		return scope == null || instance == null || scope[SCOPE_OWN_RECEIVER] != instance ? null
				: (Set<String>) scope[SCOPE_COUNTED];
	}

	/**
	 * Closes the newest counted operation scope of this thread, when its call
	 * returns or throws.
	 */
	public static void closeCountedOperationScope() {
		Object[] scope = countedOperationScopes().poll();
		if (scope != null && isCompletionScope(scope)) {
			forgetHandedOverFunctions(scope);
		}
	}

	/**
	 * Tells whether a scope belongs to a counted operation of a
	 * {@code CompletableFuture}.
	 *
	 * @param scope the counted operation scope
	 * @return whether it does
	 */
	private static boolean isCompletionScope(@Nonnull Object[] scope) {
		return ((String) scope[SCOPE_OPERATION]).startsWith(COMPLETABLE_FUTURE_PREFIX);
	}

	/**
	 * Remembers the counted functions of a step before the JDK requests it, since
	 * its future may not be done yet. Whoever completes the future, even at once on
	 * another thread, hands the function over, and that must not count it again.
	 *
	 * @param functions the validated functions, or {@code null}
	 */
	private static void rememberWaitingFunctions(@Nullable IdentityHashMap<Object, int[]> functions) {
		if (functions == null) {
			return;
		}
		synchronized (WAITING_STEP_FUNCTIONS) {
			functions.keySet().forEach(function -> WAITING_STEP_FUNCTIONS.add(new WeakReference<>(function)));
		}
	}

	/**
	 * Forgets the functions a step handed over before its call returned, as no
	 * later hand-over follows.
	 *
	 * @param scope the scope of the step
	 */
	@SuppressWarnings("unchecked")
	private static void forgetHandedOverFunctions(@Nonnull Object[] scope) {
		IdentityHashMap<Object, int[]> remaining = (IdentityHashMap<Object, int[]>) scope[SCOPE_REMAINING];
		if (remaining != null) {
			remaining.forEach((function, count) -> {
				if (count[0] == 0) {
					forgetWaitingFunction(function);
				}
			});
		}
	}

	/**
	 * Forgets one waiting step of a function.
	 *
	 * @param function the function
	 * @return whether a step of it was waiting
	 */
	private static boolean forgetWaitingFunction(@Nonnull Object function) {
		synchronized (WAITING_STEP_FUNCTIONS) {
			WAITING_STEP_FUNCTIONS.removeIf(waiting -> waiting.get() == null);
			for (int i = 0; i < WAITING_STEP_FUNCTIONS.size(); i++) {
				if (WAITING_STEP_FUNCTIONS.get(i).get() == function) {
					WAITING_STEP_FUNCTIONS.remove(i);
					return true;
				}
			}
			return false;
		}
	}

	/**
	 * Takes the function of a waiting step the JDK now hands to a pool, if its step
	 * was counted. Only the JDK's own step classes are looked at, so the code
	 * cannot hand over the function itself this way.
	 *
	 * @param methodName the called method
	 * @param parameters its arguments, or {@code null}
	 * @return the function, or {@code null} if this is no such step
	 */
	@Nullable
	private static Object takeWaitingFunction(@Nonnull String methodName, @Nullable Object[] parameters) {
		if (!"execute".equals(methodName) || parameters == null || parameters.length != 1 || parameters[0] == null
				|| !parameters[0].getClass().getName().startsWith("java.util.concurrent.CompletableFuture$")) {
			return null;
		}
		Object function = unwrapJdkTaskWrapper(parameters[0]);
		return function != null && forgetWaitingFunction(function) ? function : null;
	}

	/**
	 * The JDK module of {@code java.net.http.HttpClient} and its implementation.
	 */
	private static final String HTTP_CLIENT_MODULE = "java.net.http";

	/**
	 * The thread class a new {@code HttpClient} counts as. Each client starts one
	 * selector thread of its own when it is built, so building one counts as one
	 * thread of this class, as in the AspectJ backend.
	 */
	private static final String HTTP_CLIENT_CLASS = "java.net.http.HttpClient";

	/**
	 * Tells whether a thread belongs to the JDK's {@code HttpClient} itself, such
	 * as the selector thread every client starts when it is built.
	 *
	 * @param instance the receiver of the thread operation
	 * @return whether it is such a thread
	 */
	private static boolean isHttpClientOwnThread(@Nullable Object instance) {
		return instance instanceof Thread && HTTP_CLIENT_MODULE.equals(jdkModuleName(instance.getClass()));
	}

	/**
	 * Reports the class of each frame, so its module and class loader can be read,
	 * which code outside the JDK cannot fake the way it can a class name.
	 */
	private static final StackWalker CLASS_STACK_WALKER = StackWalker
			.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

	/**
	 * Also reports the frames of lambda expressions and method references, which
	 * the JDK calls as if they were its own code.
	 */
	private static final StackWalker HIDDEN_FRAME_WALKER = StackWalker
			.getInstance(StackWalker.Option.SHOW_HIDDEN_FRAMES);

	/** How the operations of a {@code CompletableFuture} start. */
	private static final String COMPLETABLE_FUTURE_PREFIX = "java.util.concurrent.CompletableFuture.";

	/** How the operations of a {@code ConcurrentHashMap} start. */
	private static final String CONCURRENT_MAP_PREFIX = "java.util.concurrent.ConcurrentHashMap.";

	/**
	 * Tells whether the JDK's {@code HttpClient} hands a task over or starts a
	 * thread itself, with only JDK code between it and this check, such as a task
	 * for its pool. AspectJ does not see these, so neither mode counts them; the
	 * caller still counts the selector thread, as the client's creation. Student
	 * code in between, such as a student executor, means {@code false}.
	 *
	 * @return whether the HTTP client itself acts
	 */
	private static boolean isHttpClientOwnThreadOperation() {
		return CLASS_STACK_WALKER.walk(frames -> {
			java.util.Iterator<java.lang.StackWalker.StackFrame> iterator = frames.iterator();
			boolean jdkFrameSeen = false;
			while (iterator.hasNext()) {
				java.lang.StackWalker.StackFrame frame = iterator.next();
				if (!jdkFrameSeen && frame.getClassName().startsWith("de.tum.cit.ase.ares.api.")) {
					continue;
				}
				String moduleName = jdkModuleName(frame.getDeclaringClass());
				if (HTTP_CLIENT_MODULE.equals(moduleName)) {
					return Boolean.TRUE;
				}
				if (moduleName == null) {
					return Boolean.FALSE;
				}
				jdkFrameSeen = true;
			}
			return Boolean.FALSE;
		});
	}

	/**
	 * The JDK class that starts one clean-up thread for image streams and native
	 * graphics resources the first time any of them is made.
	 */
	private static final String JDK_IMAGE_DISPOSER_CLASS = "sun.java2d.Disposer";

	/**
	 * Tells whether the JDK sets up its image clean-up thread, with only JDK code
	 * between that set-up and this check. The first {@code ImageIO} or image stream
	 * a student makes triggers it, but the thread is the JDK's own. Student code in
	 * between means {@code false}.
	 *
	 * @return whether the JDK's image clean-up set-up acts
	 */
	private static boolean isJdkImageDisposerSetUp() {
		return CLASS_STACK_WALKER.walk(frames -> Boolean.valueOf(isJdkImageDisposerSetUp(frames.iterator())));
	}

	/**
	 * Reads a call stack, newest frame first, as the JDK's image clean-up set-up:
	 * after Ares' own frames, JDK frames only, up to a frame of
	 * {@code sun.java2d.Disposer}. Any other frame first means {@code false}.
	 *
	 * @param frames the stack, newest first
	 * @return {@code true} for exactly that shape
	 */
	static boolean isJdkImageDisposerSetUp(@Nonnull java.util.Iterator<java.lang.StackWalker.StackFrame> frames) {
		return isBelowJdkFramesOnly(frames, false, frame -> JDK_IMAGE_DISPOSER_CLASS.equals(frame.getClassName()));
	}

	/**
	 * The JDK class for icons made from bytes the JDK has read already.
	 */
	private static final String JDK_ICON_CLASS = "sun.swing.ImageIconUIResource";

	/**
	 * The JDK class that reads the bytes of such an icon and then makes it.
	 */
	private static final String JDK_ICON_MAKER_CLASS = "sun.swing.SwingUtilities2";

	/**
	 * Loads a still icon the JDK made from bytes it has read already on the thread
	 * that asked for it, while a policy is active. Loading it then opens nothing
	 * and needs no thread, so the policy need not permit one. Any other image is
	 * left to the JDK and its checks.
	 *
	 * @param imageFetcher the JDK's own access to its image classes
	 * @param image        the image to load
	 * @return whether the image was loaded, so the JDK needs no thread for it
	 */
	public static boolean loadsJdkIconOnThisThread(@Nonnull MethodHandles.Lookup imageFetcher, @Nonnull Object image) {
		if (!enterAdvice()) {
			return false;
		}
		MethodHandle load;
		try {
			if (!"INSTRUMENTATION".equals(getValueFromSettings("aopMode")) || !isJdkMakingItsOwnIcon() || mayAnimate(
					(byte[]) imageFetcher.findVarHandle(image.getClass(), "imagedata", byte[].class).get(image))) {
				return false;
			}
			load = imageFetcher.findVirtual(image.getClass(), "doFetch", MethodType.methodType(void.class));
		} catch (@SuppressWarnings("unused") ReflectiveOperationException unknownJdk) {
			return false;
		} finally {
			exitAdvice();
		}
		loadOnThisThread(load, image);
		return true;
	}

	/**
	 * Loads an image and then gives the thread back its priority and its interrupt,
	 * both of which the JDK may change because it expects a thread of its own.
	 *
	 * @param load  the JDK's method that loads the image
	 * @param image the image
	 */
	static void loadOnThisThread(@Nonnull MethodHandle load, @Nonnull Object image) {
		Thread thread = Thread.currentThread();
		int priority = thread.getPriority();
		boolean interrupted = Thread.interrupted();
		try {
			load.invoke(image);
		} catch (RuntimeException | Error failure) {
			throw failure;
		} catch (Throwable impossible) {
			throw new IllegalStateException(impossible);
		} finally {
			thread.setPriority(priority);
			Thread.interrupted();
			if (interrupted) {
				thread.interrupt();
			}
		}
	}

	/**
	 * Tells whether the JDK may show an image as an animation. Loading one waits
	 * between its pictures and may never end, so it needs a thread of its own. The
	 * JDK animates a GIF only for a block with a waiting time or one of an
	 * application, and every such block starts with the bytes looked for here.
	 * Other bytes may look the same, and then the JDK just keeps the image.
	 *
	 * @param image the bytes of the image
	 * @return whether the image may be animated
	 */
	static boolean mayAnimate(@Nonnull byte[] image) {
		for (int i = 0; i + 1 < image.length; i++) {
			if (image[i] == 0x21 && (image[i + 1] == (byte) 0xFF || isWaitingBlock(image, i))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Tells whether a GIF block starts here that makes the JDK wait before it shows
	 * the next picture.
	 *
	 * @param image the bytes of the image
	 * @param start where the block starts
	 * @return whether it has a waiting time
	 */
	private static boolean isWaitingBlock(@Nonnull byte[] image, int start) {
		return start + 5 < image.length && image[start + 1] == (byte) 0xF9
				&& (image[start + 4] != 0 || image[start + 5] != 0);
	}

	/**
	 * Tells whether the JDK asks for an icon whose bytes it has read already: one
	 * it ships itself, or one from {@code LookAndFeel.makeIcon}, which takes the
	 * same way. Loading either opens no file or web address.
	 *
	 * @return whether the JDK makes such an icon
	 */
	private static boolean isJdkMakingItsOwnIcon() {
		return CLASS_STACK_WALKER.walk(frames -> Boolean.valueOf(isJdkMakingItsOwnIcon(frames.iterator())));
	}

	/**
	 * Reads a call stack, newest frame first, as that request: after Ares' own
	 * frames, JDK frames only, up to {@link #JDK_ICON_CLASS}, made directly by
	 * {@link #JDK_ICON_MAKER_CLASS}. Student code in between means {@code false}.
	 *
	 * @param frames the stack, newest first
	 * @return {@code true} for exactly that shape
	 */
	static boolean isJdkMakingItsOwnIcon(@Nonnull java.util.Iterator<java.lang.StackWalker.StackFrame> frames) {
		return isBelowJdkFramesOnly(frames, false, frame -> JDK_ICON_CLASS.equals(frame.getClassName()))
				&& frames.hasNext() && isJdkIconMaker(frames.next());
	}

	/**
	 * Tells whether a frame runs the JDK's code that makes such icons.
	 *
	 * @param frame the frame
	 * @return whether it does
	 */
	private static boolean isJdkIconMaker(@Nonnull java.lang.StackWalker.StackFrame frame) {
		return JDK_ICON_MAKER_CLASS.equals(frame.getClassName()) && jdkModuleName(frame.getDeclaringClass()) != null;
	}

	/**
	 * The JDK classes that keep finished web connections open for the next request
	 * and start one clean-up thread each for them.
	 */
	@Nonnull
	private static final Set<String> JDK_HTTP_KEEP_ALIVE_CLASSES = Set.of("sun.net.www.http.KeepAliveCache",
			"sun.net.www.http.KeepAliveStream");

	/**
	 * Tells whether the JDK sets up a clean-up thread for web connections it keeps
	 * open, with only JDK code between that set-up and this check. Reading a web
	 * answer to its end triggers it, but the thread is the JDK's own. Student code
	 * in between means {@code false}.
	 *
	 * @return whether the JDK's web connection clean-up set-up acts
	 */
	private static boolean isJdkHttpKeepAliveSetUp() {
		return CLASS_STACK_WALKER.walk(frames -> Boolean.valueOf(isJdkHttpKeepAliveSetUp(frames.iterator())));
	}

	/**
	 * Reads a call stack, newest frame first, as the set-up of a clean-up thread
	 * for web connections: after Ares' own frames, JDK frames only, up to a frame
	 * of one of {@link #JDK_HTTP_KEEP_ALIVE_CLASSES}.
	 *
	 * @param frames the stack, newest first
	 * @return {@code true} for exactly that shape
	 */
	static boolean isJdkHttpKeepAliveSetUp(@Nonnull java.util.Iterator<java.lang.StackWalker.StackFrame> frames) {
		return isBelowJdkFramesOnly(frames, false, frame -> JDK_HTTP_KEEP_ALIVE_CLASSES.contains(frame.getClassName()));
	}

	/**
	 * The JDK class that gathers random numbers with a thread of its own where the
	 * system's source of them cannot be read.
	 */
	private static final String JDK_SEED_GENERATOR_CLASS = "sun.security.provider.SeedGenerator$ThreadedSeedGenerator";

	/**
	 * Tells whether the JDK starts its thread that gathers random numbers, with
	 * only JDK code between that start and this check. The first random number a
	 * student asks for may trigger it, but the thread is the JDK's own.
	 *
	 * @return whether the JDK's random number set-up acts
	 */
	private static boolean isJdkSeedGeneratorSetUp() {
		return CLASS_STACK_WALKER.walk(frames -> Boolean.valueOf(isJdkSeedGeneratorSetUp(frames.iterator())));
	}

	/**
	 * Reads a call stack, newest frame first, as that set-up: after Ares' own
	 * frames, JDK frames only, up to a frame of {@link #JDK_SEED_GENERATOR_CLASS}.
	 *
	 * @param frames the stack, newest first
	 * @return {@code true} for exactly that shape
	 */
	static boolean isJdkSeedGeneratorSetUp(@Nonnull java.util.Iterator<java.lang.StackWalker.StackFrame> frames) {
		return isBelowJdkFramesOnly(frames, false, frame -> JDK_SEED_GENERATOR_CLASS.equals(frame.getClassName()));
	}

	/**
	 * The methods of the JDK's channel providers that set up the one group of
	 * threads all asynchronous channels without a group share, on Linux and macOS
	 * and on Windows.
	 */
	@Nonnull
	private static final Set<String> JDK_CHANNEL_GROUP_METHODS = Set.of("defaultEventPort", "defaultIocp");

	/**
	 * Tells whether the JDK sets up its shared group of channel threads, with only
	 * JDK code between that set-up and this check. The first asynchronous channel a
	 * student opens triggers it. A thread must also run only the JDK's work, since
	 * the JVM can be told to take the threads from a factory of the student.
	 *
	 * @param instance the object the checked call is made on, or {@code null}
	 * @return whether the JDK's channel set-up acts
	 */
	private static boolean isJdkChannelGroupSetUp(@Nullable Object instance) {
		return CLASS_STACK_WALKER.walk(frames -> Boolean.valueOf(isJdkChannelGroupSetUp(frames.iterator())))
				&& (!(instance instanceof Thread thread) || runsJdkChannelWork(thread));
	}

	/**
	 * Reads a call stack, newest frame first, as that set-up: after Ares' own
	 * frames, JDK frames only, up to one of {@link #JDK_CHANNEL_GROUP_METHODS} of a
	 * channel provider.
	 *
	 * @param frames the stack, newest first
	 * @return {@code true} for exactly that shape
	 */
	static boolean isJdkChannelGroupSetUp(@Nonnull java.util.Iterator<java.lang.StackWalker.StackFrame> frames) {
		return isBelowJdkFramesOnly(frames, false,
				frame -> frame.getClassName().startsWith("sun.nio.ch.")
						&& frame.getClassName().endsWith("AsynchronousChannelProvider")
						&& JDK_CHANNEL_GROUP_METHODS.contains(frame.getMethodName()));
	}

	/**
	 * Tells whether a thread is of a JDK class, possibly one of its own subclasses,
	 * and its task is a pool's worker or one of the JDK's own channel classes.
	 * Student code cannot create the latter, and a worker runs only tasks handed to
	 * its pool, which are checked there.
	 *
	 * @param thread the thread about to start
	 * @return whether it runs only the JDK's channel work
	 */
	private static boolean runsJdkChannelWork(@Nonnull Thread thread) {
		if (thread.getClass().getClassLoader() != null) {
			return false;
		}
		try {
			Object task = readThreadTask(thread);
			return isPoolWorkerTask(task) || task != null && task.getClass().getClassLoader() == null
					&& task.getClass().getName().startsWith("sun.nio.ch.");
		} catch (SecurityException unreadable) {
			return false;
		}
	}

	/**
	 * Tells whether a class name belongs to the JDK.
	 *
	 * @param className the binary class name
	 * @return whether it is in a JDK package
	 */
	private static boolean isJdkClassName(@Nonnull String className) {
		return className.startsWith("java.") || className.startsWith("javax.") || className.startsWith("jdk.")
				|| className.startsWith("sun.") || className.startsWith("com.sun.");
	}

	/**
	 * Whether Ares's own timeout or failure reporting created this thread. The
	 * newest matching frame decides: {@code TimeoutUtils} (checked before other
	 * Ares frames are skipped) and the exact generated timeout grant it only in
	 * {@code executeWithTimeout}, the exact generated failure reporting only in
	 * {@code bounded}; a student frame or the end of the stack refuses it. Ares's
	 * own frames are never student code, even when a broad restricted package
	 * covers them, as in Ares's own tests, so they are passed over to reach the
	 * frame that decides.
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

	/**
	 * Names the policy entry an operation counts as that starts threads for no task
	 * of its own: a parallel stream, a parallel array operation or a publisher.
	 *
	 * @param declaringTypeName the method's class, or {@code null}
	 * @param methodName        its name, or {@code null}
	 * @return the entry, or {@code null} for any other operation
	 */
	@Nullable
	private static String implicitThreadOperationToken(@Nullable String declaringTypeName,
			@Nullable String methodName) {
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
			return PUBLISHER_CLASS.equals(declaringTypeName)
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
			Class<?> taskClass = countedTaskClass(taskValue);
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
			Class<?> taskClass = countedTaskClass(taskValue);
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
	 * Returns the class a task counts by: its own, or, for one of the JDK's
	 * {@code CompletableFuture} steps, the class of the function the step runs, so
	 * the policy names the class the supervised code wrote. A step without such a
	 * function counts by its own class.
	 *
	 * @param task the task
	 * @return the class to look up in the policy
	 */
	@Nonnull
	private static Class<?> countedTaskClass(@Nonnull Object task) {
		String className = task.getClass().getName();
		Object function = className.startsWith(COMPLETABLE_FUTURE_STEP_PREFIX)
				? readFieldOfExactJdkClass(task, className, "fn")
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
			throw new SecurityException(localize("security.advice.thread.task.reflection.error", thread), e);
		}
	}

	/**
	 * Reads a field via standard reflection, falling back to
	 * {@code sun.misc.Unsafe} when strong encapsulation blocks reflective access,
	 * so the overridden-run() detection still works on a locked-down runtime.
	 * Returns {@code null} only when a successful read yields null. Failure of both
	 * mechanisms is denied rather than being confused with an empty field.
	 *
	 * @param field the field to read, of type {@code int} or an object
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
			Class<?> type = field.getType();
			Method get = unsafeClass.getMethod(type == int.class ? "getInt" : "getObject", Object.class, long.class);
			return get.invoke(unsafe, owner, offset);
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

	@Nullable
	static String resolveThreadClass(@Nonnull Thread thread) {
		return variableToClassname(thread);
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
					parameters, instance, null, null);
		} finally {
			exitAdvice();
		}
	}

	/**
	 * Runs {@link #checkThreadSystemInteraction} and, when the call is a counted
	 * operation that may go ahead, opens its scope for the JDK's work inside it,
	 * which {@link #closeCountedOperationScope()} closes.
	 *
	 * @param action            the thread system action being performed
	 * @param declaringTypeName the method's class
	 * @param methodName        its name
	 * @param methodSignature   its signature
	 * @param attributes        receiver fields, or {@code null}
	 * @param parameters        call arguments, or {@code null}
	 * @param instance          the receiver, or {@code null}
	 * @return whether a scope was opened, so the call's end must close it
	 * @throws SecurityException if the policy forbids the call
	 */
	public static boolean checkThreadSystemInteractionOpeningScope(@Nonnull String action,
			@Nonnull String declaringTypeName, @Nonnull String methodName, @Nonnull String methodSignature,
			@Nullable Object[] attributes, @Nullable Object[] parameters, @Nullable Object instance) {
		if (makesAStreamWithoutThreads(declaringTypeName, methodName, parameters)
				|| isSequentialMapOperation(methodName, parameters, instance) || !enterAdvice()) {
			return false;
		}
		try {
			Object[] outcome = new Object[3];
			checkThreadSystemInteractionImpl(action, declaringTypeName, methodName, methodSignature, attributes,
					parameters, instance, outcome, null);
			return openCountedOperationScope(declaringTypeName, methodName, instance, outcome);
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
				null, threadClassName);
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
	 * @param outcome            receives whether the call was exempt and which
	 *                           tasks were validated, or {@code null}
	 * @param threadTheJdkStarts the task class of a thread the JDK will start, or
	 *                           {@code null} to find the threads in the arguments
	 */
	private static void checkThreadSystemInteractionImpl(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull String methodSignature, @Nullable Object[] attributes,
			@Nullable Object[] parameters, @Nullable Object instance, @Nullable Object[] outcome,
			@Nullable String threadTheJdkStarts) {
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
				|| isJdkShellFolderHandOffWithoutStudentCode()
				|| isHttpClientOwnThreadOperation() && !isHttpClientOwnThread(instance) || isJdkImageDisposerSetUp()
				|| isJdkHttpKeepAliveSetUp() || isJdkSeedGeneratorSetUp() || isJdkChannelGroupSetUp(instance)
				|| isInsideVirtualThreadCode()
				|| isWorkerOfAnAllowedParallelStream(instance, threadClassAllowedToBeCreated)) {
			return;
		}
		if (isCompletionStep(methodName, instance)
				&& (!isJdkClassName(declaringTypeName) || isStepOfTheJdk(methodName, parameters))) {
			return;
		}
		boolean startCountedAlready = false;
		boolean delivery = threadTheJdkStarts == null && isDeliveryOfAPublisher(instance, parameters);
		if (threadTheJdkStarts == null
				&& (takeCountedOperationExemption(declaringTypeName, methodName, parameters, instance, outcome)
						|| delivery && isPartOfACountedPublication(threadClassAllowedToBeCreated, restrictedPackage))) {
			if (outcome != null) {
				outcome[OUTCOME_EXEMPTED] = Boolean.TRUE;
			}
			if (!isStartOfAThread(methodName, instance) || fieldsNameNoStartedThread(instance, null)) {
				limitThePoolOfACoveredWorker(methodName, instance, threadClassAllowedToBeCreated);
				return;
			}
			startCountedAlready = true;
		}
		Object waitingFunction = outcome == null ? null : takeWaitingFunction(methodName, parameters);
		if (waitingFunction != null) {
			outcome[OUTCOME_VALIDATED] = validatedFunction(waitingFunction);
			return;
		}
		// </editor-fold>
		// <editor-fold desc="Check callstack">
		@Nullable
		String threadSystemMethodToCheck = (restrictedPackage == null) ? null
				: checkIfCallstackCriteriaIsViolated(restrictedPackage, allowedClasses, declaringTypeName, methodName);
		if (threadSystemMethodToCheck == null || isWantedFromInsideAWorker(methodName, instance)) {
			limitAWorkerThePoolWants(methodName, instance, threadClassAllowedToBeCreated,
					threadNumberAllowedToBeCreated);
			return;
		}
		boolean startOfAWorker = threadTheJdkStarts == null && !startCountedAlready
				&& isStartOfAThread(methodName, instance) && isJdkClassName(declaringTypeName)
				&& instance instanceof ForkJoinWorkerThread;
		if (startOfAWorker && takesAFreePlace((ForkJoinWorkerThread) instance, null, threadClassAllowedToBeCreated)) {
			return;
		}
		@Nullable
		String studentCalledMethod = findFirstMethodOutsideOfRestrictedPackage(restrictedPackage);
		boolean noAllowRuleConfigured = threadClassAllowedToBeCreated == null
				|| threadClassAllowedToBeCreated.length == 0 || threadNumberAllowedToBeCreated == null
				|| threadNumberAllowedToBeCreated.length == 0;
		boolean decrementQuota = threadTheJdkStarts == null && !startCountedAlready && !"manipulate".equals(action);
		// </editor-fold>
		// <editor-fold desc="Check thread targets (quota counted once per distinct
		// class, and per task of a batch)">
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
		boolean concurrentMapOperation = isConcurrentMapOperation(methodName, instance);
		String implicitToken = concurrentMapOperation ? IMPLICIT_THREAD_OPERATION_PREFIX + "parallel>"
				: implicitThreadOperationToken(declaringTypeName, methodName);
		boolean completionStep = isCompletionStep(methodName, instance);
		boolean parallelOperation = ARRAYS_CLASS.equals(declaringTypeName)
				|| implicitToken != null && implicitToken.startsWith(IMPLICIT_THREAD_OPERATION_PREFIX + "parallel");
		boolean taskCollectionOperation = TASK_COLLECTION_OPERATIONS.contains(methodName);
		List<String> taskOccurrences = new ArrayList<>();
		Object[] checkedParameters = taskCollectionOperation ? snapshotTaskCollections(parameters) : parameters;
		String stepClass = completionStep ? completionStepClass(methodName, parameters) : null;
		if (stepClass != null) {
			threadClassNames.add(stepClass);
		}
		if (checkedParameters != null && !parallelOperation && !completionStep) {
			for (Object parameter : checkedParameters) {
				if (taskCollectionOperation) {
					collectTaskBatch(parameter, taskOccurrences, threadSystemMethodToCheck,
							describeSignature(fullMethodSignature));
				} else {
					collectThreadClassNames(parameter, threadClassNames);
				}
			}
		}
		threadClassNames.addAll(taskOccurrences);
		if (recordedThreadClass != null) {
			threadClassNames.add(recordedThreadClass);
		} else if (!parallelOperation && !completionStep) {
			collectThreadClassNames(instance, threadClassNames);
		}
		String fallbackToken = null;
		if (attributes != null && !parallelOperation && !completionStep
				&& !fieldsNameNoStartedThread(instance, implicitToken)) {
			for (Object attribute : attributes) {
				collectThreadClassNames(attribute, threadClassNames);
			}
		} else if (attributes != null && !parallelOperation && implicitToken != null && threadClassNames.addAll(
				payingFieldClasses(attributes, threadClassAllowedToBeCreated, threadNumberAllowedToBeCreated))) {
			fallbackToken = implicitToken;
		}
		if (isHttpClientOwnThread(instance)) {
			threadClassNames.clear();
			threadClassNames.add(HTTP_CLIENT_CLASS);
		}
		if (delivery) {
			String deliveryToken = publisherToken(threadClassAllowedToBeCreated, threadNumberAllowedToBeCreated);
			if (hasUnitLeft(PUBLISHER_DELIVERY_CLASS, threadClassAllowedToBeCreated, threadNumberAllowedToBeCreated)) {
				fallbackToken = deliveryToken;
			} else if (deliveryToken != null) {
				threadClassNames.clear();
				threadClassNames.add(deliveryToken);
			}
		}
		if (threadClassNames.isEmpty() && implicitToken != null && !isPartOfAParallelOperation()
				&& isImmediateCallerWithinRestrictedPackage(restrictedPackage)) {
			threadClassNames.add(implicitToken);
		}
		boolean takesAParallelOperation = threadClassNames.contains(IMPLICIT_THREAD_OPERATION_PREFIX + "parallel>")
				|| threadClassNames.contains(IMPLICIT_THREAD_OPERATION_PREFIX + "parallelStream>");
		Set<String> countedBefore = startCountedAlready ? classesCountedByOwnStart(instance) : null;
		for (String threadClassName : withEachTaskOccurrence(threadClassNames, taskOccurrences)) {
			boolean counts = decrementQuota || countedBefore != null && !countedBefore.contains(threadClassName);
			if (checkIfThreadIsForbidden(new ThreadTarget(threadClassName), threadClassAllowedToBeCreated,
					threadNumberAllowedToBeCreated, counts)
					&& (fallbackToken == null || checkIfThreadIsForbidden(new ThreadTarget(fallbackToken),
							threadClassAllowedToBeCreated, threadNumberAllowedToBeCreated, counts))) {
				dropTasksOfARefusedWorker(methodName, instance);
				throw AresSecurityViolation.create("thread", action, threadClassName,
						localize("security.advice.illegal.thread.execution", threadSystemMethodToCheck,
								localizeAction(action),
								describeThreadTarget(threadClassName, threadSystemMethodToCheck),
								describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
								denialReasonOf(threadClassName, action, threadClassAllowedToBeCreated,
										threadNumberAllowedToBeCreated, noAllowRuleConfigured)));
			}
		}
		if (startCountedAlready) {
			limitThePoolOfACoveredWorker(methodName, instance, threadClassAllowedToBeCreated);
		}
		if (startOfAWorker) {
			rememberCountedWorker((ForkJoinWorkerThread) instance, threadClassAllowedToBeCreated);
		}
		if (takesAParallelOperation) {
			allowancesOfAParallelOperation = threadClassAllowedToBeCreated;
		}
		if (outcome != null) {
			outcome[OUTCOME_VALIDATED] = completionStep ? validatedFunction(functionOfStep(methodName, parameters))
					: validatedTasks(checkedParameters, taskCollectionOperation);
			if (countedBefore != null) {
				threadClassNames.addAll(countedBefore);
			}
			outcome[OUTCOME_COUNTED] = decrementQuota || countedBefore != null ? threadClassNames : null;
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
