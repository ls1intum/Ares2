package de.tum.cit.ase.ares.api.securitytest.java;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Set;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.Extension;
import org.junit.platform.engine.ConfigurationParameters;
import org.junit.platform.engine.DiscoverySelector;
import org.junit.platform.engine.TestEngine;
import org.junit.platform.engine.discovery.ClassSelector;
import org.junit.platform.engine.discovery.ClasspathRootSelector;
import org.junit.platform.engine.discovery.MethodSelector;
import org.junit.platform.engine.discovery.NestedClassSelector;
import org.junit.platform.engine.discovery.NestedMethodSelector;
import org.junit.platform.engine.discovery.UniqueIdSelector;
import org.junit.platform.launcher.LauncherDiscoveryListener;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

import com.tngtech.archunit.core.domain.JavaClasses;

import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;
import de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitSupervisedClasses;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Stops a Precompile exercise before its first test when Ares would not enforce
 * the policy: the runtime checks are missing, or a generated architecture check
 * fails. Precompile copies this class into the exercise and registers it with
 * JUnit, which calls it once when a test run starts. Postcompile never uses it.
 * <p>
 * Each literal {@code de.tum.cit.ase} below is rewritten by that copy step to
 * the exercise package.
 */
public final class PrecompileGuard implements LauncherSessionListener {

	/** The package the generated checks supervise, as the copy step rewrites it. */
	private static final String SUPERVISED_PACKAGE = "de.tum.cit.ase";

	/** The generated ArchUnit test class, present when ArchUnit was chosen. */
	private static final String ARCHUNIT_CHECKS = "de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitTestCase";

	/** The generated WALA test class, present when WALA was chosen. */
	private static final String WALA_CHECKS = "de.tum.cit.ase.ares.api.architecture.java.wala.JavaWalaTestCase";

	/** The copied agent, present when instrumentation was chosen. */
	private static final String AGENT = "de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent";

	/** The copied weaving check, present when AspectJ was chosen. */
	private static final String WEAVING_CHECK = "de.tum.cit.ase.ares.api.aop.java.aspectj.JavaAspectJWeavingCheck";

	/**
	 * The package of the classes Precompile generates. It is written in two pieces,
	 * so the copy step does not rewrite it.
	 */
	private static final String GENERATED_PACKAGE = "de.tum." + "cit.ase.ares.generated.";

	/** The generated hook that lets every test of a refused exercise fail. */
	private static final String GATE = GENERATED_PACKAGE + "GeneratedTestGate";

	/** The only test engine whose tests that hook can refuse. */
	private static final String JUPITER_ENGINE = "org.junit.jupiter.engine.JupiterTestEngine";

	/**
	 * What lets that hook refuse a parameterised class; JUnit has it since 5.13.
	 */
	private static final String CLASS_TEMPLATES = "org.junit.jupiter.api.extension.ClassTemplateInvocationContextProvider";

	/** The settings that name a class JUnit runs before a single test can fail. */
	private static final List<String> EARLY_CLASSES = List.of("junit.jupiter.displayname.generator.default",
			"junit.jupiter.testmethod.order.default", "junit.jupiter.testclass.order.default",
			"junit.jupiter.tempdir.factory.default", "junit.jupiter.tempdir.deletion.strategy.default",
			"junit.jupiter.execution.parallel.config.custom.class");

	/** JUnit's settings for loading extensions, up to their last word. */
	private static final String AUTODETECTION = "junit.jupiter.extensions.autodetection.";

	/**
	 * Why no test may run, or null when the student's code passed. Once set it
	 * stays, since a second session must not lift it while its checks still run.
	 */
	private static volatile SecurityException refusedCode = null;

	/** Creates the guard; JUnit calls this when it reads the registration. */
	public PrecompileGuard() {
		super();
	}

	/**
	 * Runs every check of {@link #verify()} when JUnit opens a test run, before any
	 * student code starts. Refused student code lets every test fail with the
	 * reason where the generated hook can do that; anything else that fails, or a
	 * missing hook, stops the whole run.
	 *
	 * @param session the test run JUnit opens
	 * @throws SecurityException if the run must stop
	 */
	@Override
	public void launcherSessionOpened(@Nonnull LauncherSession session) {
		SecurityException refused = refusalOfTheCode();
		if (refused == null) {
			return;
		}
		if (!canRefuseEachTest()) {
			throw refused;
		}
		refuseEachTest(refused);
		session.getLauncher().registerLauncherDiscoveryListeners(new LauncherDiscoveryListener() {
			@Override
			public void launcherDiscoveryStarted(LauncherDiscoveryRequest request) {
				if (!loadsTheGate(request.getConfigurationParameters())
						|| namesEarlyClass(request.getConfigurationParameters())
						|| !request.getSelectorsByType(DiscoverySelector.class).stream()
								.allMatch(PrecompileGuard::selectsFromAFolder)) {
					throw refused;
				}
			}
		});
	}

	/**
	 * Remembers why no test may run.
	 *
	 * @param refused the refusal
	 */
	private static void refuseEachTest(@Nonnull SecurityException refused) {
		refusedCode = refused;
	}

	/**
	 * Why no test may run, for the generated hook that lets each test fail with it.
	 *
	 * @return the refusal, or null when the student's code passed
	 */
	public static SecurityException refusedCode() {
		return refusedCode;
	}

	/**
	 * Whether the generated hook can let each test fail: it was generated beside
	 * this class, is registered with JUnit, covers every kind of test, and neither
	 * another test engine nor code of the tests could run past it.
	 *
	 * @return true when it can
	 */
	private static boolean canRefuseEachTest() {
		try {
			Class<?> gate = Class.forName(GATE, false, PrecompileGuard.class.getClassLoader());
			return locationOf(gate) != null && locationOf(gate).equals(locationOf(PrecompileGuard.class))
					&& coversClassTemplates(gate) && onlyGeneratedExtensions(gate)
					&& ServiceLoader.load(TestEngine.class).stream()
							.allMatch(provider -> JUPITER_ENGINE.equals(provider.type().getName()))
					&& !PrecompileEarlyTestCode.mayExist();
		} catch (ClassNotFoundException | LinkageError | RuntimeException unusable) {
			return false;
		}
	}

	/**
	 * Whether the hook can refuse a parameterised class before its arguments are
	 * made, or the running JUnit knows none. The generator leaves this out when the
	 * build file does not tell the JUnit version.
	 *
	 * @param gate the generated hook
	 * @return true when no such class runs past it
	 */
	private static boolean coversClassTemplates(@Nonnull Class<?> gate) {
		try {
			return Class.forName(CLASS_TEMPLATES, false, gate.getClassLoader()).isAssignableFrom(gate);
		} catch (ClassNotFoundException unknown) {
			return true;
		}
	}

	/**
	 * Whether the hook is registered with JUnit and every other registered
	 * extension was generated beside it, since any other one could run first.
	 *
	 * @param gate the generated hook
	 * @return true when only generated extensions are registered
	 */
	private static boolean onlyGeneratedExtensions(@Nonnull Class<?> gate) {
		List<Class<? extends Extension>> registered = new ArrayList<>();
		ServiceLoader.load(Extension.class).stream().forEach(provider -> registered.add(provider.type()));
		return registered.contains(gate) && registered.stream().allMatch(
				type -> type.getName().startsWith(GENERATED_PACKAGE) && locationOf(gate).equals(locationOf(type)));
	}

	/**
	 * The folder or archive a class was loaded from.
	 *
	 * @param type the class
	 * @return its place as text, or null if it is not known
	 */
	private static String locationOf(@Nonnull Class<?> type) {
		CodeSource source = type.getProtectionDomain().getCodeSource();
		return source == null || source.getLocation() == null ? null : source.getLocation().toExternalForm();
	}

	/**
	 * Whether a run's settings make JUnit load the generated hook: extensions are
	 * detected, none is excluded, and the hook is among those included. An empty
	 * list includes none.
	 *
	 * @param settings the settings of the run
	 * @return true when JUnit loads it
	 */
	private static boolean loadsTheGate(@Nonnull ConfigurationParameters settings) {
		String included = settings.get(AUTODETECTION + "include").orElse("*");
		return settings.getBoolean(AUTODETECTION + "enabled").orElse(false)
				&& settings.get(AUTODETECTION + "exclude").orElse("").isBlank() && Arrays.stream(included.split(","))
						.map(String::strip).anyMatch(name -> "*".equals(name) || GATE.equals(name));
	}

	/**
	 * Whether a run's settings name a class outside JUnit that JUnit runs before a
	 * single test can fail.
	 *
	 * @param settings the settings of the run
	 * @return true when one does
	 */
	private static boolean namesEarlyClass(@Nonnull ConfigurationParameters settings) {
		return EARLY_CLASSES.stream().anyMatch(
				setting -> settings.get(setting).filter(name -> !name.strip().startsWith("org.junit.")).isPresent());
	}

	/**
	 * Whether a run looks for tests only in the folders whose classes were searched
	 * for early code, not in a library. A way of selecting tests that does not name
	 * its class or folder counts as a no.
	 *
	 * @param selector what the run selects
	 * @return true when it names a class or folder outside any archive
	 */
	private static boolean selectsFromAFolder(@Nonnull DiscoverySelector selector) {
		if (selector instanceof ClassSelector type) {
			return liesInAFolder(type.getClassName());
		}
		if (selector instanceof MethodSelector method) {
			return liesInAFolder(method.getClassName());
		}
		if (selector instanceof NestedClassSelector nested) {
			return nested.getEnclosingClassNames().stream().allMatch(PrecompileGuard::liesInAFolder);
		}
		if (selector instanceof NestedMethodSelector nested) {
			return nested.getEnclosingClassNames().stream().allMatch(PrecompileGuard::liesInAFolder);
		}
		if (selector instanceof UniqueIdSelector unique) {
			return unique.getUniqueId().getSegments().stream().filter(segment -> segment.getType().startsWith("class"))
					.allMatch(segment -> liesInAFolder(segment.getValue()));
		}
		return selector instanceof ClasspathRootSelector root && Files.isDirectory(Path.of(root.getClasspathRoot()));
	}

	/**
	 * Whether the class path holds a class as a plain file rather than in an
	 * archive.
	 *
	 * @param name the class
	 * @return true for a plain file
	 */
	private static boolean liesInAFolder(@Nonnull String name) {
		URL file = PrecompileGuard.class.getClassLoader().getResource(name.replace('.', '/') + ".class");
		return file != null && "file".equals(file.getProtocol());
	}

	/**
	 * Checks that every production class lies in the supervised package, that the
	 * tests take classes from known folders only, and that the runtime checks the
	 * policy chose are in place, then runs each generated architecture check once.
	 * With no compiled supervised class, as in an empty submission, there is
	 * nothing those checks could judge, so they are skipped and the tests give
	 * their feedback.
	 *
	 * @throws SecurityException naming the first check that failed
	 */
	public static void verify() {
		SecurityException refused = refusalOfTheCode();
		if (refused != null) {
			throw refused;
		}
	}

	/**
	 * Runs every check of {@link #verify()} and returns a refusal of the student's
	 * code instead of throwing it.
	 *
	 * @return the refusal of a class outside the supervised package, else of the
	 *         first failed architecture check, or null when the code passed
	 * @throws SecurityException if Ares itself is not in place or the tests take
	 *                           classes from an unknown folder, naming a class
	 *                           outside the package first
	 */
	private static SecurityException refusalOfTheCode() {
		String aopMode = generatedAopMode();
		SecurityException unsupervised = unsupervisedClass();
		if (unsupervised == null) {
			OutputFolderCheck.requireKnownFolders();
		}
		try {
			requireRuntimeEnforcement(aopMode);
		} catch (SecurityException notInPlace) {
			throw unsupervised != null ? unsupervised : notInPlace;
		}
		Class<?> checks = architectureChecks();
		if (unsupervised != null || !JavaArchunitSupervisedClasses.pinned(SUPERVISED_PACKAGE).iterator().hasNext()) {
			return unsupervised;
		}
		return failedArchitectureCheck(checks);
	}

	/**
	 * The refusal of a production class outside the supervised package.
	 *
	 * @return the refusal, or null when every class is supervised
	 */
	private static SecurityException unsupervisedClass() {
		try {
			JavaArchunitSupervisedClasses.requireEveryClassSupervised(SUPERVISED_PACKAGE, exemptedClasses());
			return null;
		} catch (SecurityException unsupervised) {
			return unsupervised;
		}
	}

	/**
	 * Reads the runtime checks the generated settings name: INSTRUMENTATION or
	 * ASPECTJ.
	 *
	 * @return the name the generated settings hold
	 * @throws SecurityException if the settings cannot be read
	 */
	@Nonnull
	static String generatedAopMode() {
		if (generatedSetting("aopMode") instanceof String mode) {
			return mode;
		}
		throw refusal("security.precompile.guard.settings.unreadable", null, JavaAOPTestCaseSettings.class.getName());
	}

	/**
	 * Reads the classes the generated settings exempt from supervision: the test
	 * classes and those Ares needs.
	 *
	 * @return their names
	 * @throws SecurityException if the settings cannot be read
	 */
	@Nonnull
	private static List<String> exemptedClasses() {
		if (generatedSetting("allowedListedClasses") instanceof String[] names) {
			return List.of(names);
		}
		return List.of();
	}

	/**
	 * Reads one value of the generated settings.
	 *
	 * @param name the name of the setting
	 * @return its value, or null if it is not set
	 * @throws SecurityException if the settings cannot be read
	 */
	private static Object generatedSetting(@Nonnull String name) {
		try {
			Field setting = JavaAOPTestCaseSettings.class.getDeclaredField(name);
			setting.setAccessible(true);
			return setting.get(null);
		} catch (ReflectiveOperationException | RuntimeException unreadable) {
			throw refusal("security.precompile.guard.settings.unreadable", unreadable,
					JavaAOPTestCaseSettings.class.getName());
		}
	}

	/**
	 * Refuses unless the runtime checks are in place: for instrumentation the agent
	 * must be attached, for AspectJ every supervised class must carry the aspects.
	 *
	 * @param aopMode the runtime checks the generated settings name
	 * @throws SecurityException if they are not in place
	 */
	static void requireRuntimeEnforcement(@Nonnull String aopMode) {
		switch (aopMode) {
		case "INSTRUMENTATION" -> invokeStatic(AGENT, "activate", new Class<?>[0]);
		case "ASPECTJ" -> requireWoven(JavaArchunitSupervisedClasses.pinned(SUPERVISED_PACKAGE));
		default -> throw refusal("security.precompile.guard.settings.unreadable", null,
				JavaAOPTestCaseSettings.class.getName());
		}
	}

	/**
	 * Refuses when a supervised class was compiled without the generated aspects.
	 *
	 * @param supervisedClasses the compiled supervised classes
	 * @throws SecurityException naming the first class without them
	 */
	private static void requireWoven(@Nonnull JavaClasses supervisedClasses) {
		Object unwoven = invokeStatic(WEAVING_CHECK, "unwovenClassNames",
				new Class<?>[] { JavaClasses.class, java.util.Collection.class }, supervisedClasses, Set.of());
		if (unwoven instanceof List<?> names && !names.isEmpty()) {
			throw refusal("security.precompile.guard.aspectj.not.woven", null, names.size(), names.get(0));
		}
	}

	/**
	 * Returns the generated architecture test class. Exactly one of the two is
	 * generated, so finding none or both means the exercise is incomplete.
	 *
	 * @return the generated test class
	 * @throws SecurityException if not exactly one is present
	 */
	@Nonnull
	static Class<?> architectureChecks() {
		List<Class<?>> present = new ArrayList<>();
		for (String name : List.of(ARCHUNIT_CHECKS, WALA_CHECKS)) {
			try {
				present.add(Class.forName(name));
			} catch (ClassNotFoundException absent) {
				continue;
			}
		}
		if (present.size() != 1) {
			throw refusal("security.precompile.guard.incomplete", null, ARCHUNIT_CHECKS + ", " + WALA_CHECKS);
		}
		return present.get(0);
	}

	/**
	 * Runs each test method of the generated class, in name order and each on a new
	 * instance, and stops at the first one that fails.
	 *
	 * @param checks the generated test class
	 * @throws SecurityException naming the failed check and its message
	 */
	static void runArchitectureChecks(@Nonnull Class<?> checks) {
		SecurityException failed = failedArchitectureCheck(checks);
		if (failed != null) {
			throw failed;
		}
	}

	/**
	 * Runs the test methods of the generated class as
	 * {@link #runArchitectureChecks} does, and returns the first failure.
	 *
	 * @param checks the generated test class
	 * @return the refusal naming the failed check, or null when all passed
	 * @throws SecurityException if a check cannot be run
	 */
	private static SecurityException failedArchitectureCheck(@Nonnull Class<?> checks) {
		List<Method> tests = new ArrayList<>();
		for (Method method : checks.getDeclaredMethods()) {
			if (method.isAnnotationPresent(Test.class)) {
				tests.add(method);
			}
		}
		tests.sort(Comparator.comparing(Method::getName));
		for (Method test : tests) {
			try {
				test.invoke(checks.getDeclaredConstructor().newInstance());
			} catch (InvocationTargetException failed) {
				return failedCheck(test.getName(), failed.getCause(), feedbackLevel());
			} catch (ReflectiveOperationException | RuntimeException unusable) {
				throw refusal("security.precompile.guard.incomplete", unusable, checks.getName());
			}
		}
		return null;
	}

	/**
	 * Reads the feedback level of the policy. Precompile writes the class holding
	 * it only when the policy sets a test behaviour, and the level only when the
	 * policy configures the failure feedback.
	 *
	 * @return the level, {@code HIGH} when the policy sets none
	 * @throws SecurityException if the class is there but cannot be read
	 */
	@Nonnull
	static String feedbackLevel() {
		try {
			return String.valueOf(Class.forName(GENERATED_PACKAGE + "GeneratedTestBehaviorSettings")
					.getField("REGARDING_THE_FAILURE_FEEDBACK_THE_SECURITY_VIOLATION_FEEDBACK_LEVEL").get(null));
		} catch (ClassNotFoundException | NoSuchFieldException noneSet) {
			return "HIGH";
		} catch (ReflectiveOperationException | RuntimeException | LinkageError unreadable) {
			throw refusal("security.precompile.guard.settings.unreadable", unreadable,
					GENERATED_PACKAGE + "GeneratedTestBehaviorSettings");
		}
	}

	/**
	 * Builds the refusal for a failed architecture check at the feedback level. The
	 * generated failure reporting words it, so the guard says no more than the test
	 * itself would. Without that class, only that something was blocked is said.
	 *
	 * @param check   the name of the check
	 * @param failure why it failed
	 * @param level   the feedback level
	 * @return the refusal to throw
	 */
	@Nonnull
	static SecurityException failedCheck(@Nonnull String check, @Nonnull Throwable failure, @Nonnull String level) {
		Throwable shown = "HIGH".equals(level) ? failure : reportedFailure(check, failure);
		if (shown == failure || "DEBUG".equals(level) && shown != null) {
			return refusal("security.precompile.guard.check.failed", shown, check, String.valueOf(shown.getMessage()));
		}
		return refusal("reporting.security.violation.low", null);
	}

	/**
	 * Asks the generated failure reporting how a failed check is shown.
	 *
	 * @param check   the name of the check
	 * @param failure why it failed
	 * @return the failure to show, or null if the reporting cannot be used
	 */
	private static Throwable reportedFailure(@Nonnull String check, @Nonnull Throwable failure) {
		try {
			return (Throwable) Class.forName(GENERATED_PACKAGE + "GeneratedFailureReporting")
					.getMethod("failedCheck", String.class, Throwable.class).invoke(null, check, failure);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError unusable) {
			return null;
		}
	}

	/**
	 * Calls a public static method of a copied class by name, since which classes
	 * are copied depends on the policy. A failure inside it is rethrown as it is
	 * when it is a security error.
	 *
	 * @param className  the copied class
	 * @param methodName the method
	 * @param types      its parameter types
	 * @param arguments  its arguments
	 * @return what the method returned
	 * @throws SecurityException if the method refused or cannot be called
	 */
	private static Object invokeStatic(@Nonnull String className, @Nonnull String methodName, @Nonnull Class<?>[] types,
			Object... arguments) {
		try {
			return Class.forName(className).getMethod(methodName, types).invoke(null, arguments);
		} catch (InvocationTargetException failed) {
			if (failed.getCause() instanceof SecurityException refused) {
				throw refused;
			}
			throw refusal("security.precompile.guard.incomplete", failed.getCause(), className);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError unusable) {
			throw refusal("security.precompile.guard.incomplete", unusable, className);
		}
	}

	/**
	 * Builds the refusal for a message key.
	 *
	 * @param key       the message key
	 * @param cause     what went wrong underneath, or null
	 * @param arguments the values the message names
	 * @return the refusal to throw
	 */
	@Nonnull
	private static SecurityException refusal(@Nonnull String key, Throwable cause, Object... arguments) {
		return new SecurityException(Messages.localized(key, arguments), cause);
	}
}
