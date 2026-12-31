package de.tum.cit.ase.ares.api.aop.java.aspectj;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionService;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountedCompleter;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RecursiveAction;
import java.util.concurrent.RecursiveTask;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.SubmissionPublisher;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.stream.Collectors;

import org.aspectj.lang.annotation.Pointcut;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSupported;

/** Checks that every call the aspects watch is read from their pointcuts. */
class JavaAspectJCheckedCallsTest {

	/**
	 * The methods of Java's pools, tasks, publishers and futures that no pointcut
	 * watches, with the reasons.
	 */
	private static final String UNWATCHED = "unwatchedThreadMethods.txt";

	/**
	 * No {@code call(...)} of a pointcut is written in a way the reader skips,
	 * since a reference to a skipped method would go unchecked.
	 *
	 * @param aspect the start of the aspect's name
	 */
	@ParameterizedTest
	@ValueSource(strings = { "FileSystem", "NetworkSystem", "CommandSystem", "ThreadSystem" })
	void everyCallOfAPointcutIsRead(String aspect) throws ClassNotFoundException {
		int read = 0;
		for (Method method : Class.forName("de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJ"
				+ aspect + "PointcutDefinitions").getDeclaredMethods()) {
			Pointcut pointcut = method.getAnnotation(Pointcut.class);
			if (pointcut == null) {
				continue;
			}
			String rest = JavaAspectJCheckedCalls.CALL.matcher(pointcut.value()).replaceAll("");
			assertFalse(rest.contains("call(") || rest.contains("target("), method.getName() + ": " + rest);
			read += (int) JavaAspectJCheckedCalls.CALL.matcher(pointcut.value()).results().count();
		}
		assertTrue(read > 0);
	}

	/** Two dots in a pointcut stand for any parameters, also beside named ones. */
	@Test
	void twoDotsStandForAnyParameters() {
		List<String> file = List.of("java.io.File");
		List<String> fileAndText = List.of("java.io.File", "java.lang.String");
		assertTrue(JavaAspectJCheckedCalls.matches(List.of(".."), List.of()));
		assertTrue(JavaAspectJCheckedCalls.matches(List.of(".."), fileAndText));
		assertTrue(JavaAspectJCheckedCalls.matches(List.of("java.io.File", ".."), file));
		assertTrue(JavaAspectJCheckedCalls.matches(List.of("java.io.File", ".."), fileAndText));
		assertTrue(JavaAspectJCheckedCalls.matches(List.of("..", "java.lang.String"), fileAndText));
		assertFalse(JavaAspectJCheckedCalls.matches(List.of("java.lang.String", ".."), fileAndText));
		assertFalse(JavaAspectJCheckedCalls.matches(List.of("java.io.File", ".."), List.of()));
		assertFalse(JavaAspectJCheckedCalls.matches(List.of("..", "java.io.File"), fileAndText));
	}

	/**
	 * A pointcut that names a variable number of arguments covers the method taking
	 * them as an array.
	 */
	@Test
	void variableArgumentsOfAPointcutAreAnArray() {
		JavaAspectJCheckedCalls held = JavaAspectJCheckedCalls
				.ofPointcuts(JavaAOPTestCaseSupported.FILESYSTEM_INTERACTION, Set.of("openingsThatMayRunOtherCode"));
		assertTrue(held.contains("java.nio.file.Files", "newByteChannel",
				List.of("java.nio.file.Path", "java.util.Set", "[Ljava.nio.file.attribute.FileAttribute;"),
				type -> false));
		assertFalse(held.contains("java.nio.file.Files", "newByteChannel",
				List.of("java.nio.file.Path", "[Ljava.nio.file.OpenOption;"), type -> true));
	}

	/** Parameter types and receiver types a pointcut names are respected. */
	@Test
	void parametersAndReceiversOfAPointcutCount() {
		JavaAspectJCheckedCalls threads = JavaAspectJCheckedCalls.of(Set.of(JavaAOPTestCaseSupported.THREAD_CREATION));
		assertTrue(threads.contains("java.lang.Thread", "start", List.of(), type -> false));
		assertFalse(threads.contains("java.lang.Thread", "start", List.of("int"), type -> true));
		assertTrue(threads.contains("java.lang.Object", "wait", List.of("long", "int"), "java.lang.Thread"::equals));
		assertFalse(threads.contains("java.lang.Object", "wait", List.of("long", "int"), type -> false));
		assertFalse(threads.hasName("java.nio.file.Files", "readString"));
		assertTrue(threads.contains("java.util.stream.StreamSupport", "intStream", List.of("int"), type -> false));
		assertFalse(threads.hasName("java.util.stream.IntStream", "intStream"));
		assertFalse(threads.contains("java.util.stream.StreamSupport", "<init>", List.of(), type -> true));
	}

	/**
	 * Every public method of the JDK's pools, tasks, publishers and futures is
	 * watched or listed with a reason, by class and parameter types. A newer JDK
	 * that adds a method makes this fail, so that somebody decides about it.
	 *
	 * @param type one of the JDK's classes
	 * @throws IOException if the list cannot be read
	 */
	@ParameterizedTest
	@ValueSource(classes = { Executor.class, ExecutorService.class, ScheduledExecutorService.class,
			AbstractExecutorService.class, ThreadPoolExecutor.class, ScheduledThreadPoolExecutor.class,
			ForkJoinPool.class, ForkJoinTask.class, RecursiveAction.class, RecursiveTask.class, CountedCompleter.class,
			FutureTask.class, SubmissionPublisher.class, CompletionStage.class, CompletableFuture.class,
			CompletionService.class, ExecutorCompletionService.class, Executors.class })
	void everyMethodThatHandsOverATaskIsWatched(Class<?> type) throws IOException {
		JavaAspectJCheckedCalls threads = JavaAspectJCheckedCalls.of(Set.of(JavaAOPTestCaseSupported.THREAD_CREATION));
		List<String> undecided = Arrays.stream(type.getDeclaredMethods())
				.filter(method -> Modifier.isPublic(method.getModifiers()) && !method.isBridge())
				.filter(method -> !threads.matches(type, method.getName(),
						Arrays.stream(method.getParameterTypes()).map(Class::getName).toList(), receiver -> true))
				.map(JavaAspectJCheckedCallsTest::describe).collect(Collectors.toCollection(ArrayList::new));
		try (InputStream list = JavaAspectJCheckedCallsTest.class.getResourceAsStream(UNWATCHED)) {
			undecided.removeAll(new String(list.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
		}
		assertEquals(List.of(), undecided);
	}

	/**
	 * Writes a method as the list does.
	 *
	 * @param method the method
	 * @return its class, name and parameter types, without packages
	 */
	private static String describe(Method method) {
		return method.getDeclaringClass().getSimpleName() + "." + method.getName()
				+ Arrays.stream(method.getParameterTypes()).map(Class::getSimpleName)
						.collect(Collectors.joining(",", "(", ")"));
	}
}
