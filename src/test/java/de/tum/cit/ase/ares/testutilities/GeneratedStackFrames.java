package de.tum.cit.ase.ares.testutilities;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Assertions;

/**
 * Stand-in classes whose names the thread-creation check recognises, compiled
 * into a temporary folder so they never shadow the real generated hook on the
 * test class path. A test runs code "inside" one of their methods, so that
 * method's frame is on the stack the check walks.
 */
public final class GeneratedStackFrames {

	/** The generated precompile timeout's name, which the check exempts. */
	public static final String GENERATED_HOOK = "de.tum.cit.ase.ares.generated.GeneratedStrictTimeout";

	/** The generated timeout's thread factory, a nested class the check skips. */
	public static final String GENERATED_HOOK_FACTORY = GENERATED_HOOK + "$WorkerFactory";

	/** The generated failure reporting's name, whose copying worker is exempt. */
	public static final String GENERATED_REPORTING = "de.tum.cit.ase.ares.generated.GeneratedFailureReporting";

	/** The generated hooks' package, as a student package covering it. */
	public static final String GENERATED_PACKAGE = "de.tum.cit.ase.ares.generated";

	/** A student class with a method named like the reporting's exempt one. */
	public static final String STUDENT_REPORTING_LOOKALIKE = "com.example.student.StudentReporting";

	/** Another class in the reserved package, which the check does not exempt. */
	public static final String OTHER_GENERATED_CLASS = "de.tum.cit.ase.ares.generated.OtherHook";

	/** A student class with a method named like the exempt one. */
	public static final String STUDENT_LOOKALIKE = "com.example.student.StudentTimeout";

	/** A student class running code on the student's behalf. */
	public static final String STUDENT_CODE = "com.example.student.StudentCode";

	/** The student package the student classes live in. */
	public static final String STUDENT_PACKAGE = "com.example.student";

	/**
	 * The localisation class a precompile run copies beside the generated hooks.
	 */
	public static final String COPIED_MESSAGES = "com.example.ares.api.localization.Messages";

	/** The package prefix of those copied checks. */
	public static final String COPIED_CHECKS_PREFIX = "com.example.";

	/** Each stand-in's source, by fully qualified name. */
	private static final Map<String, String> SOURCES = Map.of(COPIED_MESSAGES, """
			package com.example.ares.api.localization;

			public final class Messages {
			}
			""", GENERATED_HOOK,
			"""
					package de.tum.cit.ase.ares.generated;

					public final class GeneratedStrictTimeout {
						public static Object executeWithTimeout(java.util.concurrent.Callable<?> body) throws Exception {
							return body.call();
						}

						/** Named like the method AspectJ moves a checked call into. */
						public static Object submit_aroundBody1$advice(java.util.concurrent.Callable<?> body) throws Exception {
							return body.call();
						}

						/** Registers this class with a backend from its own code, as the generated hook does. */
						public static void register(Class<?> backend, String prefix) throws Exception {
							java.lang.reflect.Method register = backend.getDeclaredMethod("registerGeneratedHookLoader", Class.class,
									String.class);
							register.setAccessible(true);
							register.invoke(null, GeneratedStrictTimeout.class, prefix);
						}

						public static Object bounded(java.util.concurrent.Callable<?> body) throws Exception {
							return body.call();
						}

						public static Object call(java.util.concurrent.Callable<?> body) throws Exception {
							return body.call();
						}

						public static final class WorkerFactory {
							public static Object newThread(java.util.concurrent.Callable<?> body) throws Exception {
								return body.call();
							}
						}
					}
					""",
			GENERATED_REPORTING, """
					package de.tum.cit.ase.ares.generated;

					public final class GeneratedFailureReporting {
						public static Object bounded(java.util.concurrent.Callable<?> body) throws Exception {
							return body.call();
						}

						public static Object call(java.util.concurrent.Callable<?> body) throws Exception {
							return body.call();
						}
					}
					""", STUDENT_REPORTING_LOOKALIKE, """
					package com.example.student;

					public final class StudentReporting {
						public static Object bounded(java.util.concurrent.Callable<?> body) throws Exception {
							return body.call();
						}
					}
					""", OTHER_GENERATED_CLASS,
			"""
					package de.tum.cit.ase.ares.generated;

					public final class OtherHook {
						public static Object executeWithTimeout(java.util.concurrent.Callable<?> body) throws Exception {
							return body.call();
						}
					}
					""",
			STUDENT_LOOKALIKE,
			"""
					package com.example.student;

					public final class StudentTimeout {
						public static Object executeWithTimeout(java.util.concurrent.Callable<?> body) throws Exception {
							return body.call();
						}
					}
					""",
			STUDENT_CODE, """
					package com.example.student;

					public final class StudentCode {
						public static Object run(java.util.concurrent.Callable<?> body) throws Exception {
							return body.call();
						}
					}
					""");

	/** Loads the stand-ins compiled beside the copied checks. */
	private final ClassLoader loader;

	/**
	 * Loads a copy of the generated timeout from a student's output first, with the
	 * copied checks still reachable, as a planted class would be.
	 */
	private final ClassLoader plantedLoader;

	/**
	 * A loader a student made, which defines both the generated timeout and a copy
	 * of the localisation class from one place of its own.
	 */
	private final ClassLoader forgedLoader;

	/**
	 * A second loader on the very folder of the stand-ins: the same name and the
	 * same code source as the generated timeout, but a different class.
	 */
	private final ClassLoader siblingLoader;

	/**
	 * Holds the loaders of the compiled stand-ins.
	 *
	 * @param loader        the loader of the stand-ins beside the copied checks.
	 * @param plantedLoader the loader that finds a planted copy first.
	 * @param forgedLoader  the loader that brings its own copy of both classes.
	 * @param siblingLoader another loader on the stand-ins' own folder.
	 */
	private GeneratedStackFrames(ClassLoader loader, ClassLoader plantedLoader, ClassLoader forgedLoader,
			ClassLoader siblingLoader) {
		this.loader = loader;
		this.plantedLoader = plantedLoader;
		this.forgedLoader = forgedLoader;
		this.siblingLoader = siblingLoader;
	}

	/**
	 * Compiles the stand-ins into a folder, and a second copy of the generated
	 * timeout into a folder of its own, standing for the student's output.
	 *
	 * @param folder an empty folder.
	 * @return the stand-ins, ready to run code inside
	 * @throws IOException if a source cannot be written or the compiler fails
	 */
	public static GeneratedStackFrames compile(Path folder) throws IOException {
		Path trusted = Files.createDirectories(folder.resolve("trusted"));
		Path planted = Files.createDirectories(folder.resolve("planted"));
		Path forged = Files.createDirectories(folder.resolve("forged"));
		compileInto(trusted, SOURCES);
		compileInto(planted, Map.of(GENERATED_HOOK, SOURCES.get(GENERATED_HOOK), GENERATED_REPORTING,
				SOURCES.get(GENERATED_REPORTING)));
		compileInto(forged, SOURCES);
		URL trustedUrl = trusted.toUri().toURL();
		ClassLoader parent = GeneratedStackFrames.class.getClassLoader();
		return new GeneratedStackFrames(new URLClassLoader(new URL[] { trustedUrl }, parent),
				new URLClassLoader(new URL[] { planted.toUri().toURL(), trustedUrl }, parent),
				new URLClassLoader(new URL[] { forged.toUri().toURL() }, parent),
				new URLClassLoader(new URL[] { trustedUrl }, parent));
	}

	/**
	 * Compiles sources into a folder.
	 *
	 * @param folder  the output folder.
	 * @param sources the sources, by fully qualified name.
	 * @throws IOException if a source cannot be written or the compiler fails
	 */
	private static void compileInto(Path folder, Map<String, String> sources) throws IOException {
		List<String> arguments = new ArrayList<>(List.of("-d", folder.toString(), "-proc:none"));
		for (Map.Entry<String, String> source : sources.entrySet()) {
			Path file = folder.resolveSibling(folder.getFileName() + "-src")
					.resolve(source.getKey().replace('.', '/') + ".java");
			Files.createDirectories(file.getParent());
			Files.writeString(file, source.getValue());
			arguments.add(file.toString());
		}
		JavaCompiler compiler = Optional.ofNullable(ToolProvider.getSystemJavaCompiler())
				.orElseThrow(() -> new IllegalStateException("No Java compiler available"));
		if (compiler.run(null, null, null, arguments.toArray(String[]::new)) != 0) {
			throw new IOException("Compiling the stand-in classes failed");
		}
	}

	/**
	 * Runs code inside a static method of one of the stand-ins, so that method's
	 * frame lies below the code on the stack.
	 *
	 * @param from       the loader the stand-in comes from.
	 * @param className  the stand-in's binary name.
	 * @param methodName the method to run inside.
	 * @param body       the code to run.
	 * @return what the code returned
	 * @throws Exception whatever the code threw
	 */
	private static Object inside(ClassLoader from, String className, String methodName, Callable<?> body)
			throws Exception {
		Method method = from.loadClass(className).getMethod(methodName, Callable.class);
		try {
			return method.invoke(null, body);
		} catch (InvocationTargetException thrown) {
			if (thrown.getCause() instanceof Exception failure) {
				throw failure;
			}
			throw thrown;
		}
	}

	/**
	 * Checks every rule of the generated timeout's thread exemption against one
	 * backend's check: its own submission is exempt, also through its thread
	 * factory, but only when it was loaded beside the copied checks; Ares's own
	 * check never exempts it; the student's body inside it, a planted copy and
	 * everything else are not exempt.
	 *
	 * @param backend the class holding the backend's
	 *                {@code isThreadCreationFromAresTimeout}.
	 * @throws Exception if a call fails
	 */
	public void verifyTimeoutExemption(Class<?> backend) throws Exception {
		Method copied = backend.getDeclaredMethod("isThreadCreationFromAresTimeout", String.class, String.class,
				ClassLoader.class);
		Method own = backend.getDeclaredMethod("isThreadCreationFromAresTimeout", String.class);
		copied.setAccessible(true);
		own.setAccessible(true);
		String nothing = "de.tum.cit.matches.nothing";
		Assertions.assertTrue(exempted(copied, loader, nothing, GENERATED_HOOK, "executeWithTimeout"),
				"the generated timeout's own submission must be exempt");
		Assertions.assertTrue(exempted(copied, loader, nothing, GENERATED_HOOK, "executeWithTimeout",
				GENERATED_HOOK_FACTORY, "newThread"), "its thread factory's frame must be skipped");
		Assertions
				.assertTrue(
						exempted(copied, loader, GENERATED_PACKAGE, GENERATED_HOOK, "executeWithTimeout",
								GENERATED_HOOK, "submit_aroundBody1$advice"),
						"the method AspectJ moves the submission into must be skipped");
		Assertions.assertFalse(
				exempted(copied, loader, nothing, GENERATED_HOOK, "call", GENERATED_HOOK, "submit_aroundBody1$advice"),
				"that method alone must not make another method exempt");
		Assertions.assertFalse(exempted(copied, plantedLoader, nothing, GENERATED_HOOK, "executeWithTimeout"),
				"a planted copy loaded from the student's output must not be exempt");
		Assertions.assertFalse(exempted(copied, forgedLoader, nothing, GENERATED_HOOK, "executeWithTimeout"),
				"a loader that brings its own copy of both classes must not be exempt");
		Assertions.assertFalse(exempted(copied, siblingLoader, nothing, GENERATED_HOOK, "executeWithTimeout"),
				"a same-named class from the same place but another loader must not be exempt");
		Assertions.assertFalse(exempted(own, loader, nothing, GENERATED_HOOK, "executeWithTimeout"),
				"Ares's own check must never exempt a generated class");
		Assertions.assertFalse(
				exempted(copied, loader, nothing, GENERATED_HOOK, "executeWithTimeout", GENERATED_HOOK, "call"),
				"the student's body inside the generated timeout must not be exempt");
		Assertions.assertFalse(exempted(copied, loader, nothing, OTHER_GENERATED_CLASS, "executeWithTimeout"),
				"another class in the reserved package must not be exempt");
		Assertions.assertFalse(exempted(copied, loader, STUDENT_PACKAGE, STUDENT_LOOKALIKE, "executeWithTimeout"),
				"a student class with that method name must not be exempt");
		Assertions.assertFalse(exempted(copied, loader, nothing, STUDENT_LOOKALIKE, "executeWithTimeout"),
				"a student look-alike must not be exempt even when the student package matches nothing");
		Assertions.assertFalse(
				exempted(copied, loader, STUDENT_PACKAGE, GENERATED_HOOK, "executeWithTimeout", STUDENT_CODE, "run"),
				"student code above the generated timeout must not be exempt");
	}

	/**
	 * Checks the loader a backend's checks use from the boot class path: the
	 * application loader until a generated hook registers itself, then the first
	 * hook's loader, so a hook from a child loader is exempt; a hook registered by
	 * other code, a planted copy away from the copied checks, a later lookalike, a
	 * class that is not a hook and a null class change nothing.
	 *
	 * @param backend the class holding the backend's check.
	 * @throws Exception if a call fails
	 */
	public void verifyRegisteredHookLoader(Class<?> backend) throws Exception {
		Method trusted = backend.getDeclaredMethod("trustedLoader", ClassLoader.class);
		Method register = backend.getDeclaredMethod("registerGeneratedHookLoader", Class.class);
		Method copied = backend.getDeclaredMethod("isThreadCreationFromAresTimeout", String.class, String.class,
				ClassLoader.class);
		trusted.setAccessible(true);
		copied.setAccessible(true);
		Field registered = backend.getDeclaredField("GENERATED_HOOK_LOADER");
		registered.setAccessible(true);
		java.util.concurrent.atomic.AtomicReference<?> slot = (java.util.concurrent.atomic.AtomicReference<?>) registered
				.get(null);
		Object before = slot.get();
		slot.set(null);
		try {
			Assertions.assertSame(ClassLoader.getSystemClassLoader(), trusted.invoke(null, (Object) null),
					"without a registration the boot path falls back to the application loader");
			register.invoke(null, (Object) null);
			register.invoke(null, loader.loadClass(COPIED_MESSAGES));
			Assertions.assertSame(ClassLoader.getSystemClassLoader(), trusted.invoke(null, (Object) null),
					"a null class or a class that is not a hook must not register");
			register.invoke(null, loader.loadClass(GENERATED_HOOK));
			Assertions.assertSame(ClassLoader.getSystemClassLoader(), trusted.invoke(null, (Object) null),
					"code other than the hook itself must not register the hook's loader");
			registerItself(plantedLoader, backend);
			Assertions.assertSame(ClassLoader.getSystemClassLoader(), trusted.invoke(null, (Object) null),
					"a planted copy away from the copied checks must not register its loader");
			registerItself(loader, backend);
			registerItself(loader, backend);
			ClassLoader chosen = (ClassLoader) trusted.invoke(null, (Object) null);
			Assertions.assertSame(loader, chosen, "the hook's loader must be registered");
			Assertions.assertTrue(
					exempted(copied, chosen, "de.tum.cit.matches.nothing", GENERATED_HOOK, "executeWithTimeout"),
					"a hook from a child loader must be exempt through the registered loader, also after registering twice");
		} finally {
			@SuppressWarnings("unchecked")
			java.util.concurrent.atomic.AtomicReference<Object> restore = (java.util.concurrent.atomic.AtomicReference<Object>) slot;
			restore.set(before);
		}
	}

	/**
	 * Checks that two loaders registering a hook end all trust, in either order: a
	 * class loader that defines its own copy of both the hook and {@code Messages}
	 * passes every check the copied checks can make, so a second registration
	 * leaves no hook exempt, the real one included. A forged loader that registers
	 * alone is still trusted; creating one stays listed among the fixed rules, a
	 * membership checked here, and {@code PrecompileStaticDenialTest} checks that
	 * the generated architecture tests refuse it.
	 *
	 * @param backend the class holding the backend's check.
	 * @throws Exception if a call fails
	 */
	public void verifyConflictingRegistrationIsRefused(Class<?> backend) throws Exception {
		Assertions.assertTrue(de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCaseSupported.CLASS_LOADING
				.getStatic()
				.contains(de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCaseSupported.CLASS_LOADING),
				"creating a class loader must stay listed among the fixed rules");
		Method trusted = backend.getDeclaredMethod("trustedLoader", ClassLoader.class);
		Method copied = backend.getDeclaredMethod("isThreadCreationFromAresTimeout", String.class, String.class,
				ClassLoader.class);
		trusted.setAccessible(true);
		copied.setAccessible(true);
		Field registered = backend.getDeclaredField("GENERATED_HOOK_LOADER");
		Field conflicting = backend.getDeclaredField("CONFLICTING_HOOK_REGISTRATION");
		registered.setAccessible(true);
		conflicting.setAccessible(true);
		@SuppressWarnings("unchecked")
		java.util.concurrent.atomic.AtomicReference<Object> slot = (java.util.concurrent.atomic.AtomicReference<Object>) registered
				.get(null);
		java.util.concurrent.atomic.AtomicBoolean conflict = (java.util.concurrent.atomic.AtomicBoolean) conflicting
				.get(null);
		Object before = slot.get();
		boolean conflictBefore = conflict.get();
		try {
			for (ClassLoader[] order : new ClassLoader[][] { { forgedLoader, loader }, { loader, forgedLoader } }) {
				slot.set(null);
				conflict.set(false);
				registerItself(order[0], backend);
				Assertions.assertSame(order[0], trusted.invoke(null, (Object) null),
						"a single registration must be kept");
				registerItself(order[1], backend);
				Assertions.assertSame(order[0], trusted.invoke(null, (Object) null),
						"a later registration must not replace the first");
				Assertions.assertFalse(exemptedThrough(copied, loader, loader),
						"once two loaders registered, the real hook must not be exempt");
				Assertions.assertFalse(exemptedThrough(copied, forgedLoader, forgedLoader),
						"once two loaders registered, the forged hook must not be exempt");
			}
		} finally {
			slot.set(before);
			conflict.set(conflictBefore);
		}
	}

	/**
	 * Whether the generated timeout of a loader is exempt when the checks trust the
	 * given loader.
	 *
	 * @param classifier    the backend's check, taking the trusted loader.
	 * @param from          the loader the timeout stand-in comes from.
	 * @param trustedLoader the loader the check trusts.
	 * @return true when the stand-in's thread would be exempt
	 * @throws Exception if a call fails
	 */
	private static boolean exemptedThrough(Method classifier, ClassLoader from, ClassLoader trustedLoader)
			throws Exception {
		return (Boolean) inside(from, GENERATED_HOOK, "executeWithTimeout",
				() -> classifier.invoke(null, "de.tum.cit.matches.nothing", COPIED_CHECKS_PREFIX, trustedLoader));
	}

	/**
	 * Lets the generated timeout stand-in of a loader register itself with a
	 * backend, as the generated hook does from its static initialiser.
	 *
	 * @param from    the loader the stand-in comes from.
	 * @param backend the class holding the backend's registration.
	 * @throws Exception if the call fails
	 */
	private static void registerItself(ClassLoader from, Class<?> backend) throws Exception {
		from.loadClass(GENERATED_HOOK).getMethod("register", Class.class, String.class).invoke(null, backend,
				COPIED_CHECKS_PREFIX);
	}

	/**
	 * Checks how a backend finds the copied checks when their {@code Messages} is
	 * on the boot class path, as in the Gradle recipe: a hook folder or JAR counts
	 * only when the loader lists the test-output copy of {@code Messages.class}
	 * directly inside it, never a copy in a folder whose name merely starts the
	 * same, a copy below another path, or no copy at all.
	 *
	 * @param backend the class holding the backend's check.
	 * @throws Exception if a call fails
	 */
	public void verifyCopiedChecksOnTheBootPath(Class<?> backend) throws Exception {
		Method holds = backend.getDeclaredMethod("holdsTheCopiedChecks", java.util.Enumeration.class,
				java.net.URL.class, String.class);
		holds.setAccessible(true);
		String resource = COPIED_MESSAGES.replace('.', '/') + ".class";
		java.net.URL folder = java.net.URI.create("file:/exercise/build/classes/java/test/").toURL();
		java.net.URL jar = java.net.URI.create("file:/exercise/build/libs/tests.jar").toURL();
		java.net.URL bootCopy = java.net.URI.create("jar:file:/exercise/build/libs/instrboot.jar!/" + resource).toURL();
		java.net.URL folderCopy = java.net.URI.create(folder + resource).toURL();
		java.net.URL jarCopy = java.net.URI.create("jar:" + jar + "!/" + resource).toURL();
		java.net.URL lookalikeCopy = java.net.URI.create("file:/exercise/build/classes/java/test2/" + resource).toURL();
		java.net.URL nestedCopy = java.net.URI.create(folder + "nested/" + resource).toURL();
		Assertions.assertEquals(true, holds.invoke(null, copies(bootCopy, folderCopy), folder, resource),
				"a hook in the test output beside the copied Messages must count");
		Assertions.assertEquals(true, holds.invoke(null, copies(bootCopy, jarCopy), jar, resource),
				"a hook in a JAR holding the copied Messages must count");
		Assertions.assertEquals(false, holds.invoke(null, copies(bootCopy), folder, resource),
				"a folder without the copied Messages must not count");
		Assertions.assertEquals(false,
				holds.invoke(null, copies(bootCopy, lookalikeCopy),
						java.net.URI.create("file:/exercise/build/classes/java/test").toURL(), resource),
				"a folder whose name only starts like the copy's must not count");
		Assertions.assertEquals(false, holds.invoke(null, copies(bootCopy, nestedCopy), folder, resource),
				"a copy below another path of the folder must not count");
		Assertions.assertEquals(false, holds.invoke(null, copies(), folder, resource), "no copy at all must not count");
	}

	/**
	 * The URLs a loader would list for one class file.
	 *
	 * @param urls the URLs, in the loader's order.
	 * @return them as the enumeration {@link ClassLoader#getResources} returns
	 */
	private static java.util.Enumeration<java.net.URL> copies(java.net.URL... urls) {
		return java.util.Collections.enumeration(java.util.List.of(urls));
	}

	/**
	 * Checks the generated failure reporting's thread exemption against one
	 * backend's check: its bounded copying worker is exempt only when loaded beside
	 * the copied checks, also when the student package covers the generated
	 * package; a planted, forged or sibling copy, its other methods, student code
	 * above it and a student look-alike are not.
	 *
	 * @param backend the class holding the backend's check.
	 * @throws Exception if a call fails
	 */
	public void verifyReportingExemption(Class<?> backend) throws Exception {
		Method copied = backend.getDeclaredMethod("isThreadCreationFromAresTimeout", String.class, String.class,
				ClassLoader.class);
		Method own = backend.getDeclaredMethod("isThreadCreationFromAresTimeout", String.class);
		copied.setAccessible(true);
		own.setAccessible(true);
		String nothing = "de.tum.cit.matches.nothing";
		Assertions.assertTrue(exempted(copied, loader, nothing, GENERATED_REPORTING, "bounded"),
				"the generated failure reporting's copying worker must be exempt");
		Assertions.assertTrue(exempted(copied, loader, GENERATED_PACKAGE, GENERATED_REPORTING, "bounded"),
				"it must stay exempt when the student package covers the generated package");
		Assertions.assertFalse(exempted(copied, plantedLoader, nothing, GENERATED_REPORTING, "bounded"),
				"a planted copy loaded from the student's output must not be exempt");
		Assertions.assertFalse(exempted(copied, forgedLoader, nothing, GENERATED_REPORTING, "bounded"),
				"a loader that brings its own copy of both classes must not be exempt");
		Assertions.assertFalse(exempted(copied, siblingLoader, nothing, GENERATED_REPORTING, "bounded"),
				"a same-named class from the same place but another loader must not be exempt");
		Assertions.assertFalse(exempted(own, loader, nothing, GENERATED_REPORTING, "bounded"),
				"Ares's own check must never exempt a generated class");
		Assertions.assertFalse(exempted(copied, loader, nothing, GENERATED_REPORTING, "call"),
				"another method of the failure reporting must not be exempt");
		Assertions.assertFalse(exempted(copied, loader, nothing, GENERATED_HOOK, "bounded"),
				"the timeout's frame must not gain the reporting's method");
		Assertions.assertFalse(exempted(copied, loader, STUDENT_PACKAGE, STUDENT_REPORTING_LOOKALIKE, "bounded"),
				"a student class with that method name must not be exempt");
		Assertions.assertFalse(
				exempted(copied, loader, STUDENT_PACKAGE, GENERATED_REPORTING, "bounded", STUDENT_CODE, "run"),
				"student code above the failure reporting must not be exempt");
		Assertions.assertFalse(exempted(copied, loader, GENERATED_PACKAGE, OTHER_GENERATED_CLASS, "executeWithTimeout"),
				"another class in the covered package must stay denied");
	}

	/**
	 * The check's verdict when called from inside the given stand-in frames.
	 *
	 * @param classifier        the backend's check, with one or three parameters.
	 * @param from              the loader the stand-ins come from.
	 * @param restrictedPackage the student package the check is given.
	 * @param path              the stand-in methods to nest, outermost first, as
	 *                          class and method name pairs.
	 * @return whether the check exempts the thread creation
	 * @throws Exception if a call fails
	 */
	private boolean exempted(Method classifier, ClassLoader from, String restrictedPackage, String... path)
			throws Exception {
		Object[] arguments = classifier.getParameterCount() == 3
				? new Object[] { restrictedPackage, COPIED_CHECKS_PREFIX, loader }
				: new Object[] { restrictedPackage };
		Callable<?> body = () -> classifier.invoke(null, arguments);
		for (int index = path.length - 2; index >= 0; index -= 2) {
			Callable<?> inner = body;
			String className = path[index];
			String methodName = path[index + 1];
			body = () -> inside(from, className, methodName, inner);
		}
		return (Boolean) body.call();
	}

	/**
	 * Checks that the watchdog's own way to start a thread needs no allowance, and
	 * that a method of the same name in another class does.
	 *
	 * @param backend the checks to ask, in either mode.
	 * @throws Exception if a call fails
	 */
	public static void verifyWatchdogExemption(Class<?> backend) throws Exception {
		Method check = backend.getDeclaredMethod("isThreadCreationFromAresTimeout", String.class);
		check.setAccessible(true);
		AskingThread asking = new AskingThread(check);
		Method start = Class.forName("de.tum.cit.ase.ares.api.internal.AbandonedRun")
				.getDeclaredMethod("startOwnThread", Thread.class);
		start.setAccessible(true);
		start.invoke(null, asking);
		Assertions.assertEquals(Boolean.TRUE, asking.answer, "the watchdog's own thread");
		startOwnThread(asking);
		Assertions.assertEquals(Boolean.FALSE, asking.answer, "a method of the same name elsewhere");
	}

	/**
	 * Has the name of the watchdog's method, but not its class.
	 *
	 * @param thread the thread to start.
	 */
	private static void startOwnThread(Thread thread) {
		thread.start();
	}

	/** A thread that asks the check when it should start, and never runs. */
	private static final class AskingThread extends Thread {

		/** The check to ask. */
		private final Method check;

		/** What the check said last. */
		private Object answer;

		/**
		 * Creates it.
		 *
		 * @param check the check to ask.
		 */
		private AskingThread(Method check) {
			this.check = check;
		}

		/** Asks the check instead of starting. */
		@Override
		public synchronized void start() {
			try {
				answer = check.invoke(null, "de.tum.cit.matches.nothing");
			} catch (ReflectiveOperationException broken) {
				throw new IllegalStateException(broken);
			}
		}
	}
}
