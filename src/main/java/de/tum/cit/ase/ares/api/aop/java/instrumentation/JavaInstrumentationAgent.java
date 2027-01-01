package de.tum.cit.ase.ares.api.aop.java.instrumentation;

import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.MemberSubstitution;
import net.bytebuddy.description.method.MethodDescription;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.dynamic.ClassFileLocator;
import net.bytebuddy.dynamic.DynamicType;
import net.bytebuddy.dynamic.loading.ClassInjector;
import net.bytebuddy.dynamic.loading.ClassInjector.UsingUnsafe.Factory;
import net.bytebuddy.matcher.ElementMatcher;
import net.bytebuddy.matcher.ElementMatchers;
import net.bytebuddy.utility.JavaModule;

import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.AresSecurityViolation;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.CommandTarget;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.FileTarget;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.IgnoreValues;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceAbstractToolbox;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceCommandSystemToolbox;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceFileSystemToolbox;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceNetworkSystemToolbox;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceThreadSystemToolbox;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationArchiveCallSite;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationLibraryLoadWeaveRecord;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationThreadSystemCallSite;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.NetworkTarget;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.ThreadTarget;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.pointcut.JavaInstrumentationBindingDefinitions;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.pointcut.JavaInstrumentationPointcutDefinitions;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * This class is the entry point for the Java instrumentation agent. It installs
 * the agent builder for the different types of file operations.
 */
public final class JavaInstrumentationAgent {
	/** The instrumentation handle supplied by JVM startup. */
	private static volatile Instrumentation instrumentation;
	private static volatile Factory classInjectorFactory;
	/** Packages whose application call sites are rewritten. */
	private static final Set<String> INSTRUMENTED_CALL_SITE_PACKAGES = ConcurrentHashMap.newKeySet();
	/** Rewrites the calls of application classes from the start of the JVM on. */
	private static volatile CallSiteTransformer callSiteTransformer;
	private static final AtomicReference<TransformationFailure> TRANSFORMATION_FAILURE = new AtomicReference<>();
	/**
	 * The classes the pointcut transformers have rewritten, each as its name and
	 * its class loader, so a check can prove that no watched class was left out.
	 */
	private static final Set<String> TRANSFORMED_TYPES = ConcurrentHashMap.newKeySet();
	/**
	 * Records every class the pointcut transformers rewrote, for
	 * {@link #wasTransformed(Class)}.
	 */
	private static final AgentBuilder.Listener TRANSFORMATION_RECORDER = new AgentBuilder.Listener.Adapter() {
		/**
		 * Notes the rewritten class with its class loader.
		 */
		@Override
		public void onTransformation(TypeDescription typeDescription, ClassLoader classLoader, JavaModule module,
				boolean loaded, DynamicType dynamicType) {
			TRANSFORMED_TYPES.add(transformedTypeKey(typeDescription.getName(), classLoader));
		}
	};
	/**
	 * Records the first class a transformer failed on, for
	 * {@link #throwIfTransformationFailed()}.
	 */
	private static final AgentBuilder.Listener TRANSFORMATION_FAILURE_LISTENER = new AgentBuilder.Listener.Adapter() {
		/**
		 * Keeps the failure unless an earlier one is still unreported.
		 */
		@Override
		public void onError(String typeName, ClassLoader classLoader, JavaModule module, boolean loaded,
				Throwable throwable) {
			recordFailure(new TransformationFailure(typeName, throwable));
		}
	};
	/**
	 * Records a batch of already loaded classes the JVM refused to retransform.
	 * Byte Buddy otherwise drops such a failure silently, and the batch would stay
	 * unguarded.
	 */
	private static final AgentBuilder.RedefinitionStrategy.Listener RETRANSFORMATION_FAILURE_LISTENER = new AgentBuilder.RedefinitionStrategy.Listener.Adapter() {
		/**
		 * Records the refused batch and does not retry it.
		 */
		@Override
		public Iterable<? extends List<Class<?>>> onError(int index, List<Class<?>> batch, Throwable throwable,
				List<Class<?>> types) {
			recordFailure(new TransformationFailure(
					batch.stream().map(Class::getName).collect(Collectors.joining(", ")), throwable));
			return List.of();
		}
	};
	/**
	 * The first transformation failure of this JVM, kept for good. Unlike the
	 * per-test report, no test consumes it, so every later activation and test
	 * constructor still refuses to run next to a class left untransformed.
	 */
	private static final AtomicReference<TransformationFailure> PERMANENT_FAILURE = new AtomicReference<>();
	/**
	 * Guards the one-time installation of the transformers.
	 */
	private static final Object ACTIVATION_LOCK = new Object();
	/**
	 * Whether the transformers are installed. It is set only after the step that
	 * seals the library-load weave record, so a caller that sees it true never
	 * reads that record before the seal. Once true, it stays true.
	 */
	private static volatile boolean activated;
	/**
	 * The failure of the first installation attempt, including a class it could not
	 * transform, rethrown by every later attempt, so that no test runs unguarded
	 * after it and no transformer is installed twice.
	 */
	private static volatile SecurityException activationFailure;

	/**
	 * The settings class the advice of both backends reads, named as a string so
	 * the bootstrap copy and the application copy can each be looked up.
	 */
	private static final String SETTINGS_CLASS_NAME = "de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings";

	/**
	 * The JDK classes that remember the default temp directory on first use.
	 * Loading them at start-up makes the JDK keep the start-up value.
	 */
	private static final List<String> JDK_TEMP_DIRECTORY_HOLDERS = List.of("java.io.File$TempDirectory",
			"java.nio.file.TempFileHelper");

	private JavaInstrumentationAgent() {
		throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
				.localize("security.instrumentation.utility.initialization", "JavaInstrumentationAgent"));
	}

	/**
	 * Initialises Ares before supervised code. If an instrumentation policy is
	 * compiled in, as Precompile does, it also installs instrumentation and
	 * registers the compiled student package whose calls are rewritten. Unreadable
	 * settings fail start-up. A JVM that cannot change loaded classes can still run
	 * AspectJ policies, so only instrumentation is refused there.
	 *
	 * @param agentArgs The agent arguments.
	 * @param inst      The instrumentation instance.
	 */
	public static void premain(String agentArgs, Instrumentation inst) {
		Messages.init();
		Factory unsafeFactory = Factory.resolve(inst);
		instrumentation = inst;
		classInjectorFactory = unsafeFactory;

		putToolboxOnBootClassLoader(unsafeFactory);
		initializeToolboxes();
		captureTrustedStartupValues();
		openToBootToolbox(inst, "java.net", JavaInstrumentationAdviceNetworkSystemToolbox.class);
		openToBootToolbox(inst, "jdk.internal.vm", JavaInstrumentationAdviceThreadSystemToolbox.class);
		pinBuiltInResolver();
		java.lang.StackWalker walker = java.lang.StackWalker.getInstance();
		walker.walk(stream -> stream.limit(1L).count());
		java.nio.file.Files.exists(java.nio.file.Path.of("."));
		preloadPlatformClass("sun.nio.fs.UnixException");
		preloadPlatformClass("sun.nio.fs.WindowsException");
		installAspectJCallRewriter(inst);
		installCallSiteTransformer(inst, unsafeFactory);

		if (isPolicyCompiledIn()) {
			installTransformersOnce();
			registerCompiledRestrictedPackage();
		}
	}

	/**
	 * Installs the rewriting of application calls, if the JVM can change loaded
	 * classes. Otherwise activating instrumentation fails later on its own.
	 *
	 * @param inst          The instrumentation instance.
	 * @param unsafeFactory Factory for unsafe class injection.
	 */
	private static void installCallSiteTransformer(Instrumentation inst, Factory unsafeFactory) {
		if (inst.isRetransformClassesSupported()) {
			installThreadCallSiteBuilder(inst, unsafeFactory);
		}
	}

	/**
	 * Installs the preparation of woven classes for AspectJ policies. The copy of
	 * this class in a generated exercise comes without that preparation, so it is
	 * looked up by name and left out there.
	 *
	 * @param inst The instrumentation instance.
	 * @throws SecurityException if it is there but cannot be installed
	 */
	private static void installAspectJCallRewriter(Instrumentation inst) {
		try {
			Class.forName(JavaAOPTestCaseSettings.class.getPackageName()
					+ ".aspectj.adviceandpointcut.JavaAspectJCallRewriter").getMethod("install", Instrumentation.class)
					.invoke(null, inst);
		} catch (ClassNotFoundException generatedExercise) {
			return;
		} catch (ReflectiveOperationException failure) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.agent.installation.error", "woven classes"), failure);
		}
	}

	/**
	 * Installs the transformers for the first policy that asks for instrumentation,
	 * before any supervised code of that test runs, and reports any class a
	 * transformer has failed on since. Later calls only report. Safe to call from
	 * several threads at once.
	 *
	 * @throws SecurityException if the agent is not attached, if installing failed
	 *                           now or at an earlier attempt, or if a class could
	 *                           not be transformed
	 */
	public static void activate() {
		if (!activated) {
			installTransformersOnce();
		}
		throwIfActivationFailed();
		throwIfTransformationFailed();
	}

	/**
	 * Installs the pointcut transformers exactly once. A failed attempt, or a class
	 * it could not transform, is kept and rethrown by every later one. The
	 * library-load weave record is open only during this attempt and sealed after
	 * it, whatever its outcome. Only a successful attempt marks the agent as
	 * activated, and only after that seal.
	 *
	 * @throws SecurityException if the agent is not attached or installing failed
	 */
	private static void installTransformersOnce() {
		synchronized (ACTIVATION_LOCK) {
			if (activated) {
				return;
			}
			throwIfActivationFailed();
			Instrumentation currentInstrumentation = instrumentation;
			Factory currentFactory = classInjectorFactory;
			boolean installed = false;
			try {
				if (currentInstrumentation == null || currentFactory == null) {
					throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
							.localize("security.instrumentation.agent.not.attached"));
				}
				loadNestHosts(currentInstrumentation);
				callWeaveRecord(bootWeaveRecord(), "open");
				installAgentBuilder(currentInstrumentation, currentFactory, guardedPointcuts());
				throwIfPermanentFailure();
				installed = true;
			} catch (SecurityException failure) {
				activationFailure = failure;
				throw failure;
			} catch (RuntimeException | LinkageError failure) {
				activationFailure = new SecurityException(JavaInstrumentationAdviceAbstractToolbox
						.localize("security.instrumentation.agent.installation.error", "instrumentation"), failure);
				throw activationFailure;
			} finally {
				sealBootWeaveRecord(installed && wasTransformed(Runtime.class));
			}
			activated = true;
		}
	}

	/**
	 * Loads the class each loaded class is nested in. Byte Buddy asks for it while
	 * it transforms the nested one, and the JVM offers a class loaded at that
	 * moment to no transformer, so it would miss the preparation for AspectJ
	 * policies.
	 *
	 * @param inst The instrumentation instance.
	 */
	private static void loadNestHosts(Instrumentation inst) {
		Arrays.stream(inst.getAllLoadedClasses()).filter(type -> type.getClassLoader() != null)
				.forEach(Class::getNestHost);
	}

	/**
	 * Seals the weave record the advice reads for good, see
	 * {@link #sealWeaveRecord(Object, boolean)}.
	 *
	 * @param runtimeTransformed whether installing succeeded and transformed
	 *                           {@code java.lang.Runtime}
	 */
	private static void sealBootWeaveRecord(boolean runtimeTransformed) {
		sealWeaveRecord(bootWeaveRecord(), runtimeTransformed);
	}

	/**
	 * Seals a weave record for good. If installing failed or did not transform
	 * {@code java.lang.Runtime}, the record is opened once more first, which wipes
	 * any mark, so the public {@code loadLibrary} checks keep checking.
	 *
	 * @param record             the record, or {@code null}
	 * @param runtimeTransformed whether installing succeeded and transformed
	 *                           {@code java.lang.Runtime}
	 */
	static void sealWeaveRecord(Object record, boolean runtimeTransformed) {
		if (!runtimeTransformed) {
			callWeaveRecord(record, "open");
		}
		callWeaveRecord(record, "seal");
	}

	/**
	 * Returns the weave record held by the JVM's own loader, which the advice
	 * reads. This class sees a second copy under the application loader, so the
	 * JVM's copy is reached by reflection.
	 *
	 * @return the record, or {@code null} if it cannot be reached
	 */
	private static Object bootWeaveRecord() {
		try {
			Class<?> recordClass = Class.forName(JavaInstrumentationLibraryLoadWeaveRecord.class.getName(), true, null);
			Field installation = recordClass.getDeclaredField("INSTALLATION");
			installation.setAccessible(true);
			return installation.get(null);
		} catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
			return null;
		}
	}

	/**
	 * Calls a method without arguments on a weave record by reflection, since its
	 * methods are package-private. A failure is ignored: an unmarked or unsealed
	 * record makes no public check defer.
	 *
	 * @param record     the record, or {@code null} to do nothing
	 * @param methodName {@code open} or {@code seal}
	 */
	private static void callWeaveRecord(Object record, String methodName) {
		if (record == null) {
			return;
		}
		try {
			Method method = record.getClass().getDeclaredMethod(methodName);
			method.setAccessible(true);
			method.invoke(record);
		} catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
			return;
		}
	}

	/**
	 * Whether the agent was attached when the JVM started, so the instrumentation
	 * backend can run at all. It says nothing about whether installing the
	 * transformers later succeeds.
	 *
	 * @return true if {@code premain} received an instrumentation instance
	 */
	public static boolean isAttached() {
		return instrumentation != null;
	}

	/**
	 * Rethrows the failure of installing the transformers, or of transforming any
	 * class since, so a caller that otherwise tolerates a failed preparation still
	 * refuses to run code unguarded.
	 *
	 * @throws SecurityException if installing or a transformation failed
	 */
	public static void throwIfActivationFailed() {
		SecurityException failure = activationFailure;
		if (failure != null) {
			throw new SecurityException(failure.getMessage(), failure);
		}
		throwIfPermanentFailure();
	}

	/**
	 * Fails if any class of this JVM could not be transformed, during installation
	 * or after it.
	 *
	 * @throws SecurityException if a transformation has ever failed
	 */
	private static void throwIfPermanentFailure() {
		TransformationFailure failure = PERMANENT_FAILURE.get();
		if (failure != null) {
			throw new SecurityException(
					JavaInstrumentationAdviceAbstractToolbox
							.localize("security.instrumentation.agent.transformation.error", failure.typeName()),
					failure.cause());
		}
	}

	/**
	 * Captures, once and before any supervised code runs, the default temp
	 * directory the instrumentation checks trust: it makes the JDK's own holders
	 * keep it and stores it in both settings copies. The AspectJ checks do not use
	 * it; they read the JVM's start-up values themselves.
	 */
	private static void captureTrustedStartupValues() {
		JDK_TEMP_DIRECTORY_HOLDERS.forEach(holder -> initialiseIfPresent(holder, null));
		String defaultTempDirectory = resolveDefaultTempDirectory();
		if (defaultTempDirectory != null) {
			publishFrozenTempDirectory(defaultTempDirectory, null);
			publishFrozenTempDirectory(defaultTempDirectory, ClassLoader.getSystemClassLoader());
		}
	}

	/**
	 * Returns the default temp directory resolved to its real location, following
	 * symbolic links, or {@code null} if it cannot be resolved, in which case
	 * nothing is stored and temp files without a directory are refused.
	 *
	 * @return the real default temp directory, or {@code null}
	 */
	private static String resolveDefaultTempDirectory() {
		String property = System.getProperty("java.io.tmpdir");
		if (property == null) {
			return null;
		}
		try {
			return Path.of(property).toRealPath().toString();
		} catch (IOException | InvalidPathException unresolvable) {
			return null;
		}
	}

	/**
	 * Stores the default temp directory in one copy of the settings, unless that
	 * copy already holds one. A copy that does not exist, or that lacks the field,
	 * is left alone, and the checks then refuse temp files without a directory.
	 *
	 * @param directory the real default temp directory
	 * @param loader    the loader of the copy, {@code null} for the bootstrap copy
	 */
	private static void publishFrozenTempDirectory(String directory, ClassLoader loader) {
		try {
			Field field = Class.forName(SETTINGS_CLASS_NAME, true, loader)
					.getDeclaredField("frozenDefaultTempDirectory");
			field.setAccessible(true);
			if (field.get(null) == null) {
				field.set(null, directory);
			}
		} catch (ReflectiveOperationException | LinkageError | InaccessibleObjectException | SecurityException
				| IllegalArgumentException absent) {
			return;
		}
	}

	/**
	 * Initialises a class if the loader can find it, so its start-up values are
	 * read now rather than on first use.
	 *
	 * @param className the class to initialise
	 * @param loader    the loader to use, {@code null} for the bootstrap loader
	 */
	private static void initialiseIfPresent(String className, ClassLoader loader) {
		try {
			Class.forName(className, true, loader);
		} catch (ClassNotFoundException | LinkageError absent) {
			return;
		}
	}

	/**
	 * Keeps a transformation failure for the per-test report and for good. It takes
	 * no lock and builds no message, because it runs inside class loading.
	 *
	 * @param failure The class and the cause.
	 */
	private static void recordFailure(TransformationFailure failure) {
		TRANSFORMATION_FAILURE.compareAndSet(null, failure);
		PERMANENT_FAILURE.compareAndSet(null, failure);
	}

	/**
	 * Reports whether compiled settings or unreadable settings require JDK
	 * transformers at startup.
	 *
	 * @return false only if the settings are readable and name no mode or AspectJ
	 */
	private static boolean isPolicyCompiledIn() {
		try {
			Object mode = compiledSetting("aopMode");
			return mode != null && !"ASPECTJ".equals(mode);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError unreadable) {
			return true;
		}
	}

	/**
	 * Reads one field of the settings copy on the boot class loader, which holds
	 * the values Precompile compiled in, if any. Failures reach the caller, so an
	 * unreadable field is never mistaken for an empty one.
	 *
	 * @param name The field name.
	 * @return The value, possibly null.
	 * @throws ReflectiveOperationException If the class or the field cannot be
	 *                                      reached.
	 */
	private static Object compiledSetting(String name) throws ReflectiveOperationException {
		Field field = Class.forName(JavaAOPTestCaseSettings.class.getName(), true, null).getDeclaredField(name);
		field.setAccessible(true);
		return field.get(null);
	}

	/**
	 * Registers the student package of a compiled-in policy, so its monitor, thread
	 * start and archive calls are rewritten; in Precompile nothing else does. If
	 * the mode is unset or AspectJ, it registers nothing. Unreadable settings, or a
	 * compiled mode without a package name, are a damaged policy and fail start-up.
	 *
	 * @throws SecurityException If the mode cannot be read, or a mode is compiled
	 *                           in but the package is missing, blank or unreadable.
	 */
	private static void registerCompiledRestrictedPackage() {
		Object mode;
		try {
			mode = compiledSetting("aopMode");
		} catch (ReflectiveOperationException | RuntimeException | LinkageError unreadable) {
			throw registrationFailure(unreadable);
		}
		if (mode == null || "ASPECTJ".equals(mode)) {
			return;
		}
		Object restrictedPackage;
		try {
			restrictedPackage = compiledSetting("restrictedPackage");
		} catch (ReflectiveOperationException | RuntimeException | LinkageError unreadable) {
			throw registrationFailure(unreadable);
		}
		if (!(restrictedPackage instanceof String packageName) || packageName.isBlank()) {
			throw registrationFailure(null);
		}
		registerThreadMonitorRestrictedPackage(packageName);
	}

	/**
	 * The start-up failure for compiled-in settings whose student package cannot be
	 * registered.
	 *
	 * @param cause Why the mode or the package could not be read, or null if the
	 *              package is missing, blank or not text.
	 * @return The exception to throw.
	 */
	private static SecurityException registrationFailure(Throwable cause) {
		return new SecurityException(JavaInstrumentationAdviceAbstractToolbox
				.localize("security.instrumentation.agent.installation.error", "Object monitor call sites"), cause);
	}

	/**
	 * Tells whether a pointcut transformer has rewritten the given class.
	 *
	 * @param type The loaded class.
	 * @return True if the class was transformed at loading or retransformed.
	 */
	static boolean wasTransformed(Class<?> type) {
		return TRANSFORMED_TYPES.contains(transformedTypeKey(type.getName(), type.getClassLoader()));
	}

	/**
	 * Identifies a class by its name and its class loader, since two loaders may
	 * define classes of the same name.
	 *
	 * @param typeName    The fully qualified class name.
	 * @param classLoader The defining class loader, or null for the boot loader.
	 * @return The key under which the class is recorded.
	 */
	private static String transformedTypeKey(String typeName, ClassLoader classLoader) {
		return typeName + "@" + System.identityHashCode(classLoader);
	}

	/**
	 * Lists every group of method calls the agent intercepts, each paired with the
	 * transformer that rewrites it.
	 *
	 * @return The method and constructor groups for files, threads, commands and
	 *         network.
	 */
	static List<Pointcut> guardedPointcuts() {
		return List.of(
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_READ_FILES,
						JavaInstrumentationBindingDefinitions::createReadPathMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_OPEN_WITH_AN_OPTION_SET,
						JavaInstrumentationBindingDefinitions::createOpenWithOptionSetMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_OVERWRITE_FILES,
						JavaInstrumentationBindingDefinitions::createOverwritePathMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_CREATE_FILES,
						JavaInstrumentationBindingDefinitions::createCreatePathMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_EXECUTE_FILES,
						JavaInstrumentationBindingDefinitions::createExecutePathMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_LOAD_LIBRARIES_FOR_A_CALLER,
						JavaInstrumentationBindingDefinitions::createLoadLibrary0MethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_DELETE_FILES,
						JavaInstrumentationBindingDefinitions::createDeletePathMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_INSPECT_FILES,
						JavaInstrumentationBindingDefinitions::createInspectPathMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_CREATE_THREADS,
						JavaInstrumentationBindingDefinitions::createCreateThreadMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_START_WORKERS,
						JavaInstrumentationBindingDefinitions::createStartWorkerMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_EXECUTE_COMMANDS,
						JavaInstrumentationBindingDefinitions::createExecuteCommandMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_ACCEPT_CONNECTIONS,
						JavaInstrumentationBindingDefinitions::createAcceptNetworkMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_ACCEPT_CONNECTIONS,
						JavaInstrumentationBindingDefinitions::createAcceptNetworkConstructorBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CHOOSE_PROXIES,
						JavaInstrumentationBindingDefinitions::createChooseProxyMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_CONNECT_TO_NETWORK,
						JavaInstrumentationBindingDefinitions::createConnectNetworkMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_SEND_TO_NETWORK,
						JavaInstrumentationBindingDefinitions::createSendNetworkMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_RECEIVE_FROM_NETWORK,
						JavaInstrumentationBindingDefinitions::createReceiveNetworkMethodBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_READ_FILES,
						JavaInstrumentationBindingDefinitions::createReadPathConstructorBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_OVERWRITE_FILES,
						JavaInstrumentationBindingDefinitions::createOverwritePathConstructorBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_CREATE_FILES,
						JavaInstrumentationBindingDefinitions::createCreatePathConstructorBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_EXECUTE_FILES,
						JavaInstrumentationBindingDefinitions::createExecutePathConstructorBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_DELETE_FILES,
						JavaInstrumentationBindingDefinitions::createDeletePathConstructorBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_CREATE_THREADS,
						JavaInstrumentationBindingDefinitions::createCreateThreadConstructorBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_EXECUTE_COMMANDS,
						JavaInstrumentationBindingDefinitions::createExecuteCommandConstructorBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_CONNECT_TO_NETWORK,
						JavaInstrumentationBindingDefinitions::createConnectNetworkConstructorBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_SEND_TO_NETWORK,
						JavaInstrumentationBindingDefinitions::createSendNetworkConstructorBinding),
				new Pointcut(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_RECEIVE_FROM_NETWORK,
						JavaInstrumentationBindingDefinitions::createReceiveNetworkConstructorBinding));
	}

	/**
	 * Initialises the toolboxes injected into the boot class loader before any
	 * transformer is installed. Their static initialisers load guarded JDK classes
	 * such as {@link ProcessBuilder}; a class first loaded inside a running
	 * transformation never reaches any transformer, so it must be loaded now, where
	 * the installation's retransformation pass still covers it.
	 */
	private static void initializeToolboxes() {
		for (Class<?> toolbox : List.of(JavaInstrumentationAdviceAbstractToolbox.class,
				JavaInstrumentationAdviceFileSystemToolbox.class, JavaInstrumentationAdviceThreadSystemToolbox.class,
				JavaInstrumentationThreadSystemCallSite.class, JavaInstrumentationArchiveCallSite.class,
				JavaInstrumentationAdviceNetworkSystemToolbox.class,
				JavaInstrumentationAdviceCommandSystemToolbox.class)) {
			try {
				Class.forName(toolbox.getName(), true, null);
			} catch (ClassNotFoundException e) {
				throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
						.localize("security.instrumentation.agent.toolbox.installation.failed", toolbox.getName()), e);
			}
		}
	}

	/**
	 * Opens a package of the JDK to a toolbox in the boot class loader, without a
	 * JVM argument. The network checks read in {@code java.net} which resolver the
	 * JVM uses for host names, and without it refuse rules that allow a host only
	 * by name. The thread checks list virtual threads through
	 * {@code jdk.internal.vm}. Without that toolbox nothing is opened.
	 *
	 * @param inst            the instrumentation instance
	 * @param packageName     the package of the JDK
	 * @param originalToolbox the toolbox, whose copy in the boot class loader gets
	 *                        access
	 */
	private static void openToBootToolbox(Instrumentation inst, String packageName, Class<?> originalToolbox) {
		Module javaBase = Object.class.getModule();
		Module toolbox;
		try {
			toolbox = Class.forName(originalToolbox.getName(), false, null).getModule();
		} catch (ClassNotFoundException absent) {
			return;
		}
		if (inst.isModifiableModule(javaBase)) {
			inst.redefineModule(javaBase, Set.of(), Map.of(), Map.of(packageName, Set.of(toolbox)), Set.of(), Map.of());
		}
	}

	/**
	 * Makes the JVM choose the JDK's own resolver for host names, unless it chose
	 * one before. It asks for a name while the platform class loader, which shows
	 * no resolver from outside the JDK, is the context loader. On a thread of a
	 * subclass of {@code Thread}, whose methods could run other code, it does
	 * nothing.
	 */
	public static void pinBuiltInResolver() {
		Thread thread = Thread.currentThread();
		if (thread.getClass() != Thread.class) {
			return;
		}
		ClassLoader original = thread.getContextClassLoader();
		thread.setContextClassLoader(ClassLoader.getPlatformClassLoader());
		try {
			InetAddress.getAllByName("localhost");
		} catch (UnknownHostException unresolved) {
			return;
		} finally {
			thread.setContextClassLoader(original);
		}
	}

	private static void preloadPlatformClass(String className) {
		try {
			Class.forName(className, false, null);
		} catch (ClassNotFoundException ignored) {
			// The class belongs to a different operating system's file provider.
		}
	}

	/**
	 * This method is called when the agent is attached to a running JVM. It
	 * installs the agent builder for the different types of file operations.
	 *
	 * @param agentArgs The agent arguments.
	 * @param inst      The instrumentation instance.
	 */
	public static void agentmain(String agentArgs, Instrumentation inst) {
		premain(agentArgs, inst);
	}

	/**
	 * Fails the current security test if Byte Buddy could not transform a matched
	 * class. Byte Buddy reports transformer errors to its listeners instead of
	 * propagating them through the application call that triggered class loading.
	 * Without this explicit check, the affected class would continue uninstrumented
	 * and the sandbox would fail open.
	 *
	 * @throws SecurityException if any installed Ares transformer has failed
	 */
	public static void throwIfTransformationFailed() {
		TransformationFailure failure = TRANSFORMATION_FAILURE.getAndSet(null);
		if (failure != null) {
			throw new SecurityException(
					JavaInstrumentationAdviceAbstractToolbox
							.localize("security.instrumentation.agent.transformation.error", failure.typeName()),
					failure.cause());
		}
	}

	/**
	 * Names the package the current policy governs, so the thread, monitor and
	 * archive calls of its classes are rewritten even if they come from a JAR. A
	 * class that Java loaded before, without rewriting it, cannot be changed any
	 * more, so it is refused.
	 *
	 * @param restrictedPackage package prefix governed by the current policy
	 * @throws SecurityException if such a class is loaded already
	 */
	public static void registerThreadMonitorRestrictedPackage(String restrictedPackage) {
		Instrumentation currentInstrumentation = instrumentation;
		CallSiteTransformer currentTransformer = callSiteTransformer;
		if (currentInstrumentation == null || currentTransformer == null || restrictedPackage == null
				|| restrictedPackage.isBlank()) {
			return;
		}
		INSTRUMENTED_CALL_SITE_PACKAGES.add(restrictedPackage);
		currentTransformer.firstUnprepared(currentInstrumentation.getAllLoadedClasses(), restrictedPackage)
				.ifPresent(JavaInstrumentationAgent::refuseLoadedClass);
	}

	/**
	 * Refuses a student class that was loaded before its calls could be rewritten.
	 *
	 * @param className the class
	 */
	private static void refuseLoadedClass(String className) {
		throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
				.localize("security.instrumentation.agent.class.loaded.early", className));
	}

	/** The class of the thread marks, which the settings class needs beside it. */
	private static final String PHASE_MARK_CLASS_NAME = SETTINGS_CLASS_NAME + "$PhaseMark";

	/**
	 * Loads the class of the thread marks beside the settings class of Ares itself.
	 * This has to happen before the boot copies exist. Otherwise that settings
	 * class would find the boot copy of the marks, which it cannot use.
	 *
	 * @return the class
	 * @throws SecurityException if it is missing
	 */
	private static Class<?> phaseMarkClass() {
		try {
			return Class.forName(PHASE_MARK_CLASS_NAME, false, JavaAOPTestCaseSettings.class.getClassLoader());
		} catch (ClassNotFoundException missing) {
			throw new SecurityException(
					JavaInstrumentationAdviceAbstractToolbox.localize(
							"security.instrumentation.agent.toolbox.installation.failed", PHASE_MARK_CLASS_NAME),
					missing);
		}
	}

	private static void putToolboxOnBootClassLoader(Factory unsafeFactory) {
		try {
			// Fail closed: the toolboxes MUST be injected into the boot class loader so
			// they are visible to the boot-class JDK sinks they guard. The previous
			// fallback to the system class loader left the agent half-wired (toolboxes on
			// the system loader, sinks on the boot loader) and silently weakened the
			// sandbox. A boot-injection failure now propagates to the outer handler, which
			// refuses to install the agent rather than running degraded.
			ClassInjector classInjector = unsafeFactory.make(null, null);
			if (classInjector == null) {
				throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox.localize(
						"security.instrumentation.agent.toolbox.installation.failed", "bootstrap injector is null"));
			}

			// Load classes in dependency order to ensure proper initialisation

			// Step 1: Load fundamental classes
			injectClassesSafely(classInjector, Map.ofEntries(
					Map.entry(IgnoreValues.class.getName(), ClassFileLocator.ForClassLoader.read(IgnoreValues.class)),
					Map.entry(JavaAOPTestCaseSettings.class.getName(),
							ClassFileLocator.ForClassLoader.read(JavaAOPTestCaseSettings.class)),
					Map.entry(PHASE_MARK_CLASS_NAME, ClassFileLocator.ForClassLoader.read(phaseMarkClass())),
					Map.entry(AresSecurityViolation.class.getName(),
							ClassFileLocator.ForClassLoader.read(AresSecurityViolation.class))));

			// Step 2: Load the abstract toolbox (depends on basic classes)
			injectClassesSafely(classInjector,
					Map.ofEntries(Map.entry(JavaInstrumentationAdviceAbstractToolbox.class.getName(),
							ClassFileLocator.ForClassLoader.read(JavaInstrumentationAdviceAbstractToolbox.class))));

			// Step 3: Load target value types (used by concrete toolboxes)
			injectClassesSafely(classInjector, Map.ofEntries(
					Map.entry(JavaInstrumentationLibraryLoadWeaveRecord.class.getName(),
							ClassFileLocator.ForClassLoader.read(JavaInstrumentationLibraryLoadWeaveRecord.class)),
					Map.entry(FileTarget.class.getName(), ClassFileLocator.ForClassLoader.read(FileTarget.class)),
					Map.entry(NetworkTarget.class.getName(), ClassFileLocator.ForClassLoader.read(NetworkTarget.class)),
					Map.entry(ThreadTarget.class.getName(), ClassFileLocator.ForClassLoader.read(ThreadTarget.class)),
					Map.entry(CommandTarget.class.getName(),
							ClassFileLocator.ForClassLoader.read(CommandTarget.class))));

			// Step 4: Load concrete toolbox implementations (depend on abstract toolbox and
			// targets)
			injectClassesSafely(classInjector,
					Map.ofEntries(
							Map.entry(JavaInstrumentationAdviceFileSystemToolbox.class.getName(),
									ClassFileLocator.ForClassLoader
											.read(JavaInstrumentationAdviceFileSystemToolbox.class)),
							Map.entry(JavaInstrumentationAdviceThreadSystemToolbox.class.getName(),
									ClassFileLocator.ForClassLoader
											.read(JavaInstrumentationAdviceThreadSystemToolbox.class)),
							Map.entry(JavaInstrumentationThreadSystemCallSite.class.getName(),
									ClassFileLocator.ForClassLoader
											.read(JavaInstrumentationThreadSystemCallSite.class)),
							Map.entry(JavaInstrumentationArchiveCallSite.class.getName(),
									ClassFileLocator.ForClassLoader.read(JavaInstrumentationArchiveCallSite.class)),
							Map.entry(JavaInstrumentationAdviceNetworkSystemToolbox.class.getName(),
									ClassFileLocator.ForClassLoader
											.read(JavaInstrumentationAdviceNetworkSystemToolbox.class)),
							Map.entry(JavaInstrumentationAdviceCommandSystemToolbox.class.getName(),
									ClassFileLocator.ForClassLoader
											.read(JavaInstrumentationAdviceCommandSystemToolbox.class))));
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox.localize(
					"security.instrumentation.agent.toolbox.installation.failed", String.valueOf(e.getMessage())), e);
		}
	}

	/**
	 * Safely inject classes with retry mechanism and proper error handling.
	 */
	private static void injectClassesSafely(ClassInjector classInjector, Map<String, byte[]> classes) {
		int maxRetries = 3;
		for (int attempt = 1; attempt <= maxRetries; attempt++) {
			try {
				classInjector.injectRaw(classes);
				// Verify classes are loaded by trying to access them
				for (String className : classes.keySet()) {
					Class.forName(className, false, ClassLoader.getSystemClassLoader());
				}
				return; // Success
			} catch (Exception e) {
				if (attempt == maxRetries) {
					throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox.localize(
							"security.instrumentation.agent.class.injection.failure", maxRetries,
							classes.keySet().toString()), e);
				}
				// Wait a bit before retry
				try {
					Thread.sleep(50 * attempt); // Progressive backoff
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
							.localize("security.instrumentation.agent.class.injection.interrupted"), ie);
				}
			}
		}
	}

	/**
	 * Installs one agent builder for every pointcut, so each class is matched once.
	 * Retransformation repeats until no new class appears, since classes loaded
	 * while installing are in neither the first snapshot nor the load hook.
	 *
	 * @param inst          The instrumentation instance.
	 * @param unsafeFactory Factory for unsafe class injection.
	 * @param pointcuts     The method groups to intercept, with their transformers.
	 * @throws SecurityException If installing fails.
	 */
	private static void installAgentBuilder(Instrumentation inst, ClassInjector.UsingUnsafe.Factory unsafeFactory,
			List<Pointcut> pointcuts) {
		try {
			AgentBuilder agentBuilder = new AgentBuilder.Default()
					// Use one combined matcher: AgentBuilder.ignore replaces the previous
					// matcher, so separate calls would accidentally re-enable earlier groups.
					.ignore(ignoredTypes()).with(TRANSFORMATION_FAILURE_LISTENER).with(TRANSFORMATION_RECORDER)
					.with(new AgentBuilder.PoolStrategy.WithTypePoolCache.Simple(new ConcurrentHashMap<>()))
					.with(AgentBuilder.TypeStrategy.Default.REBASE)
					.with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
					.with(AgentBuilder.RedefinitionStrategy.DiscoveryStrategy.Reiterating.INSTANCE)
					.with(RETRANSFORMATION_FAILURE_LISTENER)
					.with(new AgentBuilder.InjectionStrategy.UsingUnsafe.OfFactory(unsafeFactory))
					.disableClassFormatChanges();
			for (Pointcut interception : pointcuts) {
				agentBuilder = agentBuilder
						.type(JavaInstrumentationPointcutDefinitions.getClassesMatcher(interception.methodsMap()))
						.transform(isolated(interception.transformer()));
			}
			agentBuilder.installOn(inst);
		} catch (Exception e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.agent.installation.error", pointcutNames(pointcuts)), e);
		}
	}

	/**
	 * Selects the classes no pointcut transformer may touch: Byte Buddy, Mockito's
	 * advice class (resolving it while Mockito injects its dispatcher fails), the
	 * deepest JDK internals, the stack walking the advice relies on (instrumenting
	 * it causes a ClassCircularityError), and the agent's own classes. The
	 * sun.nio.ch channel implementations and the JDK's HTTP client class stay
	 * watched on purpose: they implement the guarded connect, send and receive
	 * methods.
	 *
	 * @return The matcher of the ignored classes.
	 */
	static ElementMatcher.Junction<TypeDescription> ignoredTypes() {
		return ElementMatchers.nameStartsWith("net.bytebuddy.")
				.or(ElementMatchers.nameStartsWith("org.mockito.internal.creation.bytebuddy.MockMethodAdvice"))
				.or(ElementMatchers.nameStartsWith("jdk.internal.")
						.and(ElementMatchers
								.not(ElementMatchers.named(JavaInstrumentationPointcutDefinitions.HTTP_CLIENT_FACADE))))
				.or(ElementMatchers.nameStartsWith("java.lang.invoke."))
				.or(ElementMatchers.nameStartsWith("java.lang.reflect."))
				.or(ElementMatchers.nameStartsWith("java.lang.StackWalker"))
				.or(ElementMatchers.nameStartsWith("java.lang.StackStreamFactory"))
				.or(ElementMatchers.nameStartsWith("java.lang.StackFrameInfo"))
				.or(ElementMatchers.nameStartsWith("java.lang.LiveStackFrameInfo"))
				.or(ElementMatchers.nameStartsWith("de.tum.cit.ase.ares.api.aop.java.instrumentation."));
	}

	/**
	 * Wraps one pointcut's transformer so that its failure on a class costs only
	 * that pointcut: the failure is recorded for
	 * {@link #throwIfTransformationFailed()}, as a failed class would be, and the
	 * other pointcuts still transform the class.
	 *
	 * @param transformer The pointcut's transformer.
	 * @return The transformer that records its own failure and leaves the class to
	 *         the other pointcuts.
	 */
	private static AgentBuilder.Transformer isolated(AgentBuilder.Transformer transformer) {
		return (builder, typeDescription, classLoader, module, protectionDomain) -> {
			try {
				return transformer.transform(builder, typeDescription, classLoader, module, protectionDomain);
			} catch (RuntimeException | LinkageError failure) {
				recordFailure(new TransformationFailure(typeDescription.getName(), failure));
				return builder;
			}
		};
	}

	/**
	 * Names every class the given pointcuts watch, for the message shown when the
	 * agent cannot be installed.
	 *
	 * @param pointcuts The pointcuts the agent builder was meant to install.
	 * @return The watched class names, without duplicates, joined by commas.
	 */
	private static String pointcutNames(List<Pointcut> pointcuts) {
		return pointcuts.stream().flatMap(interception -> interception.methodsMap().keySet().stream()).distinct()
				.collect(Collectors.joining(", "));
	}

	/**
	 * Rewrites application-side thread, monitor and archive calls. Archive wrappers
	 * check a receiver before virtual dispatch can enter a student override. This
	 * happens at start-up, because Java may load student classes with the test
	 * class, before a policy is read. Without a policy the wrappers check nothing.
	 */
	private static void installThreadCallSiteBuilder(Instrumentation inst,
			ClassInjector.UsingUnsafe.Factory unsafeFactory) {
		try {
			Method startMethod = JavaInstrumentationThreadSystemCallSite.class.getMethod("start", Thread.class);
			Method notifyMethod = JavaInstrumentationThreadSystemCallSite.class.getMethod("notify", Object.class);
			Method notifyAllMethod = JavaInstrumentationThreadSystemCallSite.class.getMethod("notifyAll", Object.class);
			Method waitMethod = JavaInstrumentationThreadSystemCallSite.class.getMethod("wait", Object.class);
			Method timedWaitMethod = JavaInstrumentationThreadSystemCallSite.class.getMethod("wait", Object.class,
					long.class);
			Method preciseWaitMethod = JavaInstrumentationThreadSystemCallSite.class.getMethod("wait", Object.class,
					long.class, int.class);
			Method zipEntriesMethod = JavaInstrumentationArchiveCallSite.class.getMethod("entries", ZipFile.class);
			Method jarEntriesMethod = JavaInstrumentationArchiveCallSite.class.getMethod("entries", JarFile.class);
			Method zipStreamMethod = JavaInstrumentationArchiveCallSite.class.getMethod("getInputStream", ZipFile.class,
					ZipEntry.class);
			Method jarStreamMethod = JavaInstrumentationArchiveCallSite.class.getMethod("getInputStream", JarFile.class,
					ZipEntry.class);

			AgentBuilder rewriting = new AgentBuilder.Default().ignore(ElementMatchers.none())
					.with(AgentBuilder.TypeStrategy.Default.REBASE)
					.with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
					.with(new AgentBuilder.InjectionStrategy.UsingUnsafe.OfFactory(unsafeFactory))
					.disableClassFormatChanges().type(ElementMatchers.any())
					.transform((builder, typeDescription, classLoader, javaModule, protectionDomain) -> builder
							.visit(threadStartSubstitution(startMethod))
							.visit(monitorSubstitution("notify", 0, notifyMethod))
							.visit(monitorSubstitution("notifyAll", 0, notifyAllMethod))
							.visit(monitorSubstitution("wait", 0, waitMethod))
							.visit(monitorSubstitution("wait", 1, timedWaitMethod))
							.visit(monitorSubstitution("wait", 2, preciseWaitMethod))
							.visit(archiveSubstitution(ZipFile.class, "entries", 0, zipEntriesMethod))
							.visit(archiveSubstitution(JarFile.class, "entries", 0, jarEntriesMethod))
							.visit(archiveSubstitution(ZipFile.class, "getInputStream", 1, zipStreamMethod))
							.visit(archiveSubstitution(JarFile.class, "getInputStream", 1, jarStreamMethod)));
			callSiteTransformer = new CallSiteTransformer(rewriting,
					name -> INSTRUMENTED_CALL_SITE_PACKAGES.stream().anyMatch(name::startsWith),
					(name, cause) -> recordFailure(new TransformationFailure(name, cause)));
			inst.addTransformer(callSiteTransformer, true);
		} catch (ReflectiveOperationException e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.instrumentation.agent.installation.error", "Object monitor call sites"), e);
		}
	}

	/**
	 * Rewrites every call to {@code Thread.start()} into a call to the given
	 * replacement, leaving a record's generated methods alone. A call through
	 * {@code super} stays: the replacement would call the override again.
	 *
	 * @param replacement the method each call is redirected to
	 * @return the rewrite, applied to every method of a class
	 */
	static net.bytebuddy.asm.AsmVisitorWrapper.ForDeclaredMethods threadStartSubstitution(Method replacement) {
		net.bytebuddy.matcher.ElementMatcher.Junction<MethodDescription> matcher = ElementMatchers
				.isDeclaredBy(Thread.class).and(ElementMatchers.named("start")).and(ElementMatchers.takesArguments(0));
		return new net.bytebuddy.asm.AsmVisitorWrapper.ForDeclaredMethods().invokable(ElementMatchers.any(),
				new RecordMethodsPassThrough(
						MemberSubstitution.relaxed().method(matcher).onVirtualCall().replaceWith(replacement)));
	}

	/**
	 * Rewrites every call to one of Object's monitor methods ({@code wait},
	 * {@code notify}, {@code notifyAll}) into a call to the given replacement,
	 * leaving a record's generated methods alone.
	 *
	 * @param methodName    the monitor method
	 * @param argumentCount how many arguments that variant takes
	 * @param replacement   the method each call is redirected to
	 * @return the rewrite, applied to every method of a class
	 */
	static net.bytebuddy.asm.AsmVisitorWrapper.ForDeclaredMethods monitorSubstitution(String methodName,
			int argumentCount, Method replacement) {
		net.bytebuddy.matcher.ElementMatcher.Junction<MethodDescription> matcher = ElementMatchers
				.isDeclaredBy(Object.class).and(ElementMatchers.named(methodName))
				.and(ElementMatchers.takesArguments(argumentCount));
		return new net.bytebuddy.asm.AsmVisitorWrapper.ForDeclaredMethods().invokable(ElementMatchers.any(),
				new RecordMethodsPassThrough(MemberSubstitution.relaxed().method(matcher).replaceWith(replacement)));
	}

	/**
	 * Rewrites a JDK archive call to a wrapper that checks its runtime receiver.
	 *
	 * @param owner         the JDK archive type named by the call
	 * @param methodName    the archive entry method
	 * @param argumentCount the method's argument count
	 * @param replacement   the checked wrapper
	 * @return the rewrite for application call sites
	 */
	static net.bytebuddy.asm.AsmVisitorWrapper.ForDeclaredMethods archiveSubstitution(Class<?> owner, String methodName,
			int argumentCount, Method replacement) {
		net.bytebuddy.matcher.ElementMatcher.Junction<MethodDescription> matcher = ElementMatchers.isDeclaredBy(owner)
				.and(ElementMatchers.named(methodName)).and(ElementMatchers.takesArguments(argumentCount));
		return new net.bytebuddy.asm.AsmVisitorWrapper.ForDeclaredMethods().invokable(ElementMatchers.any(),
				new RecordMethodsPassThrough(MemberSubstitution.relaxed().method(matcher).replaceWith(replacement)));
	}

	private record TransformationFailure(String typeName, Throwable cause) {
	}

	/**
	 * One group of method calls the agent intercepts, paired with the transformer
	 * that rewrites them.
	 *
	 * @param methodsMap  The watched classes, each with the names of its methods.
	 * @param transformer The transformer that applies the bytecode modification.
	 */
	record Pointcut(Map<String, List<String>> methodsMap, AgentBuilder.Transformer transformer) {
	}
}
