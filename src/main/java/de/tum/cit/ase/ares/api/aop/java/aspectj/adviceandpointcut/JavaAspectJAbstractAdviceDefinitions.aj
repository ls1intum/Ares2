package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

//<editor-fold desc="imports">
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.Signature;
import org.aspectj.lang.reflect.CodeSignature;
import org.aspectj.lang.reflect.MethodSignature;
//</editor-fold>

public abstract aspect JavaAspectJAbstractAdviceDefinitions {

	// <editor-fold desc="Constants">
	@Nonnull
	protected static final List<String> IGNORE_CALLSTACK = List.of("java.lang.ClassLoader", "de.tum.cit.ase.ares.api.",
			"com.intellij.rt.debugger.", "jdk.internal.loader.", "jdk.internal.reflect.");

	/**
	 * Cached StackWalker shared by the call-stack inspectors below. The default
	 * options (no RETAIN_CLASS_REFERENCE) are deliberate: the inspectors only read
	 * className/methodName strings, so materialising Class objects would add JNI
	 * work on every walked frame. The walker also avoids the Throwable allocation
	 * and full StackTraceElement[] materialisation that
	 * Thread.currentThread().getStackTrace() pays on every intercepted call, and it
	 * stops walking as soon as a matching frame is found.
	 */
	@Nonnull
	private static final StackWalker STACK_WALKER = StackWalker.getInstance();

	/**
	 * Lazily resolved Class&lt;?&gt; reference for the AOP settings holder, cached
	 * so the reflective lookup runs once per JVM rather than on every advice call.
	 */
	@Nullable
	private static volatile Class<?> SETTINGS_CLASS_CACHE = null;

	/**
	 * Cache of resolved Field handles keyed by field name so getDeclaredField and
	 * setAccessible run once per JVM, not per advice call.
	 */
	@Nonnull
	private static final ConcurrentHashMap<String, Field> SETTINGS_FIELD_CACHE = new ConcurrentHashMap<>();

	/**
	 * The policy rule lists of each resource type that has more than one action,
	 * read only to choose the reason a denial message gives. Commands and threads
	 * are missing on purpose because each has one rule list.
	 */
	@Nonnull
	private static final Map<String, List<String>> RULE_SETTINGS_BY_RESOURCE_TYPE = Map.of("file",
			List.of("pathsAllowedToBeRead", "pathsAllowedToBeOverwritten", "pathsAllowedToBeCreated",
					"pathsAllowedToBeExecuted", "pathsAllowedToBeDeleted"),
			"network", List.of("hostsAllowedToBeConnectedTo", "hostsAllowedToBeSentTo", "hostsAllowedToBeReceivedFrom",
					"portsAllowedToBeReached", "portsAllowedToBeListenedOn"));

	/**
	 * The primitive element types of JVM array names, such as {@code I} in
	 * {@code [I}, mapped to their Java source names for denial messages.
	 */
	@Nonnull
	private static final Map<String, String> PRIMITIVE_DESCRIPTORS = Map.of("Z", "boolean", "B", "byte", "C", "char",
			"S", "short", "I", "int", "J", "long", "F", "float", "D", "double");

	/**
	 * Single canonical settings lock, cached once so every caller synchronises on
	 * the same monitor.
	 */
	@Nullable
	private static volatile Object SETTINGS_LOCK_CACHE = null;
	// </editor-fold>

	// <editor-fold desc="Tools methods">

	/**
	 * Retrieves the value of a specified static field from the settings class.
	 * <p>
	 * Description: Uses reflection to access a static field in
	 * JavaAOPTestCaseSettings, allowing retrieval of security-related configuration
	 * values for instrumentation and tests.
	 *
	 * @param fieldName the name of the field to retrieve
	 * @param <T>       the type of the field's value
	 * @return the value of the specified field
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@SuppressWarnings("unchecked")
	@Nullable
	static <T> T getValueFromSettings(@Nonnull String fieldName) {
		try {
			Objects.requireNonNull(fieldName, "fieldName must not be null");
			@Nonnull
			Field field = resolveSettingsField(fieldName);
			@Nullable
			T value = (T) field.get(null);
			return value;
		} catch (LinkageError e) {
			throw new SecurityException(
					localize("security.advice.linkage.exception", fieldName), e);
		} catch (ClassNotFoundException e) {
			throw new SecurityException(
					localize("security.advice.class.not.found.exception", fieldName),
					e);
		} catch (NoSuchFieldException e) {
			throw new SecurityException(
					localize("security.advice.no.such.field.exception", fieldName),
					e);
		} catch (NullPointerException e) {
			throw new SecurityException(
					localize("security.advice.null.pointer.exception", fieldName),
					e);
		} catch (InaccessibleObjectException e) {
			throw new SecurityException(localize("security.advice.inaccessible.object.exception", fieldName), e);
		} catch (IllegalAccessException e) {
			throw new SecurityException(
					localize("security.advice.illegal.access.exception", fieldName),
					e);
		} catch (IllegalArgumentException e) {
			throw new SecurityException(localize("security.advice.illegal.argument.exception", fieldName), e);
		}
	}

	/**
	 * Resolves the static settings Field for the given name once and caches the
	 * resulting Field handle plus the owning Class&lt;?&gt; reference, so the
	 * reflective lookup (Class.forName + getDeclaredField + setAccessible) runs once
	 * per JVM rather than on every advice call. The cached field stays accessible
	 * for the JVM lifetime.
	 *
	 * @param fieldName the name of the JavaAOPTestCaseSettings field to resolve
	 * @return the resolved accessible Field
	 * @throws ClassNotFoundException if the settings class cannot be located
	 * @throws NoSuchFieldException   if the requested field does not exist
	 */
	@Nonnull
	private static Field resolveSettingsField(@Nonnull String fieldName)
			throws ClassNotFoundException, NoSuchFieldException {
		Field cachedField = SETTINGS_FIELD_CACHE.get(fieldName);
		if (cachedField != null) {
			return cachedField;
		}
		Class<?> settingsClass = SETTINGS_CLASS_CACHE;
		if (settingsClass == null) {
			// Take standard class loader as class loader in order to get the
			// JavaAOPTestCaseSettings class at compile time for aspectj
			settingsClass = Objects.requireNonNull(
					Class.forName("de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings"),
					"adviceSettingsClass must not be null");
			SETTINGS_CLASS_CACHE = settingsClass;
		}
		Field field = Objects.requireNonNull(settingsClass.getDeclaredField(fieldName), "field must not be null");
		field.setAccessible(true);
		Field existing = SETTINGS_FIELD_CACHE.putIfAbsent(fieldName, field);
		return existing != null ? existing : field;
	}

	/**
	 * Sets the value of a specified static field in the settings class.
	 * <p>
	 * Description: Uses reflection to modify a static field in
	 * JavaAOPTestCaseSettings, allowing updates to security-related configuration
	 * values for instrumentation and tests.
	 *
	 * @param fieldName the name of the field to modify
	 * @param newValue  the new value to assign to the field
	 * @param <T>       the type of the field's value
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	// Package-private (was protected): the only caller is checkAndDecrementSettingsArrayValue
	// in this aspect. Narrowing the visibility removes a trivially-reachable write entry
	// point into the security settings. (Defence in depth only; the authoritative
	// protection against student tampering is the architecture-analysis layer.)
	private static <T> void setValueToSettings(@Nonnull String fieldName, @Nullable T newValue) {
		try {
			Objects.requireNonNull(fieldName, "fieldName must not be null");
			@Nonnull
			Field field = resolveSettingsField(fieldName);
			field.set(null, newValue);
		} catch (LinkageError e) {
			throw new SecurityException(
					localize("security.advice.linkage.exception", fieldName), e);
		} catch (ClassNotFoundException e) {
			throw new SecurityException(
					localize("security.advice.class.not.found.exception", fieldName),
					e);
		} catch (NoSuchFieldException e) {
			throw new SecurityException(
					localize("security.advice.no.such.field.exception", fieldName),
					e);
		} catch (NullPointerException e) {
			throw new SecurityException(
					localize("security.advice.null.pointer.exception", fieldName),
					e);
		} catch (InaccessibleObjectException e) {
			throw new SecurityException(localize("security.advice.inaccessible.object.exception", fieldName), e);
		} catch (IllegalAccessException e) {
			throw new SecurityException(
					localize("security.advice.illegal.access.exception", fieldName),
					e);
		} catch (IllegalArgumentException e) {
			throw new SecurityException(localize("security.advice.illegal.argument.exception", fieldName), e);
		}
	}

	/**
	 * Retrieves the settings lock object for synchronization.
	 * <p>
	 * Description: Uses reflection to get the SETTINGS_LOCK from
	 * JavaAOPTestCaseSettings, allowing synchronized access to settings for
	 * thread-safe operations.
	 *
	 * @return the settings lock object
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Nonnull
	private static Object getSettingsLock() {
		@Nullable
		Object cached = SETTINGS_LOCK_CACHE;
		if (cached != null) {
			return cached;
		}
		try {
			// Take standard class loader as class loader in order to get the
			// JavaAOPTestCaseSettings class at compile time for aspectj
			@Nonnull
			Class<?> adviceSettingsClass = Objects.requireNonNull(
					Class.forName("de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings"),
					"adviceSettingsClass must not be null");
			@Nonnull
			Method getLockMethod = adviceSettingsClass.getDeclaredMethod("getSettingsLock");
			@Nonnull
			Object lock = Objects.requireNonNull(getLockMethod.invoke(null), "lock must not be null");
			SETTINGS_LOCK_CACHE = lock;
			return lock;
		} catch (Exception e) {
			// Fail closed: never fall back to a DIFFERENT monitor (e.g. the Class object).
			// Two threads synchronising on different monitors would make the quota
			// check-and-decrement non-atomic, so a lock-resolution failure must abort.
			throw new SecurityException(localize("security.advice.class.not.found.exception", "JavaAOPTestCaseSettings"), e);
		}
	}

	/**
	 * Atomically checks if the value at a specified index in an integer array
	 * setting is positive, and if so, decrements it.
	 * <p>
	 * Description: This method combines the check and decrement into a single
	 * atomic operation to prevent race conditions where multiple threads could pass
	 * the check simultaneously.
	 *
	 * @param settingsArray the name of the array field in settings
	 * @param position      the index position of the value to check and decrement
	 * @return true if the value was positive and successfully decremented, false if
	 *         the quota is exhausted
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	static boolean checkAndDecrementSettingsArrayValue(@Nonnull String settingsArray, int position) {
		synchronized (getSettingsLock()) {
			@Nullable
			int[] array = getValueFromSettings(settingsArray);
			if (array == null || position < 0 || position >= array.length) {
				return false;
			}
			if (array[position] <= 0) {
				return false;
			}
			@Nonnull
			int[] clone = array.clone();
			clone[position]--;
			setValueToSettings(settingsArray, clone);
			return true;
		}
	}

	/**
	 * Raises one number of an array setting by one again, in one step with the
	 * check in {@link #checkAndDecrementSettingsArrayValue}.
	 *
	 * @param settingsArray the name of the array field in settings
	 * @param position      the position of the number
	 */
	static void giveBackSettingsArrayValue(@Nonnull String settingsArray, int position) {
		synchronized (getSettingsLock()) {
			@Nullable
			int[] array = getValueFromSettings(settingsArray);
			if (array != null && position < array.length) {
				@Nonnull
				int[] clone = array.clone();
				clone[position]++;
				setValueToSettings(settingsArray, clone);
			}
		}
	}

	/**
	 * Gives the next test the thread numbers of the policy again, in one step with
	 * the check in {@link #checkAndDecrementSettingsArrayValue}. The class list is
	 * replaced by a copy too, so a count of an earlier test is not given back to this
	 * one, see {@code CountedOverride}. Only generated settings keep the numbers.
	 */
	static void renewThreadNumbers() {
		synchronized (getSettingsLock()) {
			String[] classes = getValueFromSettings("threadClassAllowedToBeCreated");
			setValueToSettings("threadClassAllowedToBeCreated", classes == null ? null : classes.clone());
			int[] numbers = getValueFromSettings("THREAD_NUMBERS_OF_THE_POLICY");
			setValueToSettings("threadNumberAllowedToBeCreated", numbers == null ? null : numbers.clone());
		}
	}

	/**
	 * Gives the text for a key in the active language. A key without a text, or
	 * without the class holding the texts, stands for itself.
	 *
	 * @param key  the localization key identifying the message
	 * @param args optional arguments to format the localized message
	 * @return the text, or the key itself if there is none
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Nonnull
	public static String localize(@Nonnull String key, @Nullable Object... args) {
		return localizeFrom(messagesLoader(), key, args);
	}

	/**
	 * Gives the class loader the message texts come from: the one that loaded these
	 * checks, or the application's where that is the boot loader. Never the current
	 * thread's, which student code can replace and which would then run during a
	 * check.
	 *
	 * @return the class loader of the message texts
	 */
	@Nonnull
	static ClassLoader messagesLoader() {
		ClassLoader own = JavaAspectJAbstractAdviceDefinitions.class.getClassLoader();
		return own != null ? own : ClassLoader.getSystemClassLoader();
	}

	/**
	 * Does what {@link #localize} does with the texts one class loader finds. An
	 * answer that is no text yields a fixed key. Asking {@code localize} for that
	 * text instead could repeat until the stack overflows.
	 *
	 * @param loader the class loader to find the texts with
	 * @param key    the localization key identifying the message
	 * @param args   optional arguments to format the localized message
	 * @return the text, or a key if there is none
	 */
	@Nonnull
	private static String localizeFrom(@Nonnull ClassLoader loader, @Nonnull String key, @Nullable Object... args) {
		try {
			@Nonnull
			Class<?> messagesClass = Class.forName("de.tum.cit.ase.ares.api.localization.Messages", true, loader);
			@Nonnull
			Method localized = messagesClass.getDeclaredMethod("localized", String.class, Object[].class);
			@Nullable
			Object result = localized.invoke(null, key, args);
			return result instanceof String str ? str : "security.localization.method.return.type";
		} catch (ClassNotFoundException | NoSuchMethodException | InvocationTargetException
				| IllegalAccessException e) {
			return key;
		}
	}

	/**
	 * Says why an access was denied, as a lower-case clause in the active language
	 * that the denial sentence ends with. It tells apart three cases: the policy
	 * has no rule of this resource type at all, it has rules of this type but none
	 * for this action, or it has a rule for this action that does not cover the
	 * target. Only the message uses this; the decision is already made.
	 *
	 * @param resourceType          {@code file}, {@code command}, {@code network}
	 *                              or {@code thread}
	 * @param action                the raw action name that was checked
	 * @param noAllowRuleForAction  {@code true} if the policy allows this action
	 *                              for no target at all
	 * @return the reason clause, without a final full stop
	 */
	@Nonnull
	static String buildDenialReason(@Nonnull String resourceType, @Nonnull String action,
			boolean noAllowRuleForAction) {
		if (noAllowRuleForAction && getValueFromSettings("supervisionEndedOnThread") != null
				&& getValueFromSettings("pathsAllowedToBeRead") == null) {
			return localize("security.advice.denial.reason.test.ended");
		}
		if (!noAllowRuleForAction) {
			return localize("security.advice.denial.reason.target.not.allowed." + resourceType);
		}
		if (hasAnyRuleForResourceType(resourceType)) {
			return localize("security.advice.denial.reason.no.action.rule." + resourceType, localizeAction(action));
		}
		return localize("security.advice.denial.reason.no.rule." + resourceType);
	}

	/**
	 * Tells whether the policy allows any action at all for a resource type that
	 * has more than one action, files and network access. Commands and threads have
	 * one rule list each, so for them this is always {@code false}, which makes
	 * "no rule for this action" read as "no rule for this type".
	 *
	 * @param resourceType the resource type of the denied access
	 * @return {@code true} if at least one rule list of that type is not empty
	 */
	private static boolean hasAnyRuleForResourceType(@Nonnull String resourceType) {
		for (@Nonnull
		String settingsField : RULE_SETTINGS_BY_RESOURCE_TYPE.getOrDefault(resourceType, List.of())) {
			@Nullable
			Object rules = getValueFromSettings(settingsField);
			if (rules != null && Array.getLength(rules) > 0) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Writes a method signature for a denial message as Java source would: array
	 * types such as {@code [Ljava.lang.String;} become {@code java.lang.String[]},
	 * and the parameter types are separated by a comma and one space. A text with
	 * no parameter list is returned unchanged. Only the message uses this.
	 *
	 * @param signature the signature as the advice sees it
	 * @return the signature in Java source notation
	 */
	@Nonnull
	static String describeSignature(@Nonnull String signature) {
		int open = signature.indexOf('(');
		int close = signature.lastIndexOf(')');
		if (open < 0 || close < open) {
			return signature;
		}
		@Nonnull
		String parameters = signature.substring(open + 1, close);
		@Nonnull
		StringJoiner sourceParameters = new StringJoiner(", ");
		if (!parameters.isBlank()) {
			for (@Nonnull
			String parameter : parameters.split(",")) {
				sourceParameters.add(describeTypeName(parameter.trim()));
			}
		}
		return signature.substring(0, open + 1) + sourceParameters + signature.substring(close);
	}

	/**
	 * Writes one type name as Java source would, turning a JVM array name such as
	 * {@code [[I} into {@code int[][]}. Any other name is returned unchanged.
	 *
	 * @param typeName the type name as {@link Class#getName()} returns it
	 * @return the type name in Java source notation
	 */
	@Nonnull
	static String describeTypeName(@Nonnull String typeName) {
		int dimensions = 0;
		while (dimensions < typeName.length() && typeName.charAt(dimensions) == '[') {
			dimensions++;
		}
		if (dimensions == 0) {
			return typeName;
		}
		@Nonnull
		String element = typeName.substring(dimensions);
		@Nullable
		String elementType = element.length() > 2 && element.charAt(0) == 'L' && element.endsWith(";")
				? element.substring(1, element.length() - 1)
				: PRIMITIVE_DESCRIPTORS.get(element);
		return elementType == null ? typeName : elementType + "[]".repeat(dimensions);
	}

	/**
	 * Translates an action name such as "read" into the active language, for a
	 * violation message only. Enforcement keeps comparing the raw name, so this must
	 * never feed a decision. An unknown action is returned unchanged.
	 *
	 * @param action the raw action name used by enforcement
	 * @return the translated action, or the raw name when no translation exists
	 */
	@Nonnull
	static String localizeAction(@Nonnull String action) {
		return switch (action) {
		case "read", "overwrite", "create", "delete", "execute", "inspect", "connect", "send", "receive", "manipulate" ->
			localize("security.advice.action." + action);
		default -> action;
		};
	}

	/**
	 * Returns a path as a refusal shows it: one inside the project folder is given
	 * relative to it, so students do not see where the build machine keeps the
	 * project. Any other path, one with a {@code ..} after the project folder and
	 * text that is no path stay as they are.
	 *
	 * @param path the refused path, or {@code null}
	 * @return the text for the message, {@code .} for the project folder itself
	 */
	@Nullable
	static String shownPath(@Nullable String path) {
		if (path == null) {
			return null;
		}
		try {
			Path project = Path.of("").toAbsolutePath();
			Path refused = Path.of(path);
			int depth = project.getNameCount();
			if (depth == 0 || !refused.startsWith(project)) {
				return path;
			}
			if (refused.getNameCount() == depth) {
				return ".";
			}
			Path inside = refused.subpath(depth, refused.getNameCount());
			for (Path step : inside) {
				if ("..".equals(step.toString())) {
					return path;
				}
			}
			return inside.toString();
		} catch (InvalidPathException unreadable) {
			return path;
		}
	}

	/**
	 * Names the student method that called the blocked operation, in the active
	 * language, for appending to a violation message. If the last call-stack check
	 * found this caller, the note names the one to show for it instead.
	 *
	 * @param studentCalledMethod the calling student method, or {@code null} if unknown
	 * @return the caller note with a leading space, or an empty text when unknown
	 */
	@Nonnull
	static String describeCaller(@Nullable String studentCalledMethod) {
		if (studentCalledMethod == null) {
			return "";
		}
		String[] inspection = LAST_CALLSTACK_INSPECTION.get();
		String shown = inspection != null && studentCalledMethod.equals(inspection[1]) ? inspection[2]
				: studentCalledMethod;
		return shown == null ? "" : " " + localize("security.advice.called.by", shown);
	}

	/**
	 * Returns {@code true} when the current call stack is inside the JVM's
	 * class-loading machinery, i.e. a class loader is reading a {@code .class} file
	 * to define a class. Such a read is the JVM loading bytecode in order to
	 * execute it, not student code reading a file as data, so it must not be
	 * treated as an illegal file-system access. The signal is precise and cannot be
	 * spoofed: a student opening a {@code .class} file directly (e.g. via
	 * {@code new FileInputStream("Secret.class")}) has no class-loader frame
	 * between their own code and the read, so such an access stays blocked. An
	 * explicit iterator is used (rather than {@code Stream.anyMatch}) to mirror the
	 * existing call-stack inspectors.
	 *
	 * @return {@code true} if a class-loader frame is present on the current stack
	 */
	static boolean isClassLoadingInProgress() {
		return STACK_WALKER.walk(frames -> {
			Iterator<StackWalker.StackFrame> iterator = frames.iterator();
			while (iterator.hasNext()) {
				String className = iterator.next().getClassName();
				if (className.startsWith("jdk.internal.loader.") || className.equals("java.lang.ClassLoader")
						|| className.equals("java.security.SecureClassLoader")
						|| className.equals("java.net.URLClassLoader")) {
					return Boolean.TRUE;
				}
			}
			return Boolean.FALSE;
		});
	}

	/**
	 * Whether Ares itself reads one of its support files through a trusted utility
	 * such as {@code FileTools}, for structural and architecture setup. See
	 * {@link #isTrustedUtilityReadForAres} for the rule.
	 *
	 * @return {@code true} if an Ares utility performs the access for Ares
	 */
	static boolean isProjectSourcesFinderInProgress() {
		@Nullable
		String restrictedPackage = getValueFromSettings("restrictedPackage");
		return STACK_WALKER.walk(frames -> Boolean.valueOf(isTrustedUtilityReadForAres(
				frames.map(StackWalker.StackFrame::getClassName).iterator(), restrictedPackage)));
	}

	/**
	 * Reads a call stack, newest frame first, as a read by a trusted Ares utility
	 * that Ares code called: the first frame after the utility frames must be Ares
	 * code. A student frame before any utility frame means the student is reading,
	 * so the walk stops there and its cost does not grow with the depth of a
	 * student recursion.
	 *
	 * @param classNames        the class of each frame, newest first
	 * @param restrictedPackage the package holding the student code
	 * @return {@code true} for such a read
	 */
	static boolean isTrustedUtilityReadForAres(@Nonnull Iterator<String> classNames,
			@Nullable String restrictedPackage) {
		boolean trustedSeen = false;
		while (classNames.hasNext()) {
			String className = classNames.next();
			if (isTrustedSetupUtility(className)) {
				trustedSeen = true;
			} else if (trustedSeen) {
				return className.startsWith("de.tum.cit.ase.ares.api.");
			} else if (isStudentFrame(className, restrictedPackage)) {
				return false;
			}
		}
		return false;
	}

	/**
	 * Tells whether a frame's class belongs to the student code: inside the
	 * restricted package and not one of the trusted prefixes in
	 * {@link #IGNORE_CALLSTACK}.
	 *
	 * @param className         the frame's class
	 * @param restrictedPackage the package holding the student code
	 * @return {@code true} for a student frame
	 */
	static boolean isStudentFrame(@Nonnull String className, @Nullable String restrictedPackage) {
		if (restrictedPackage == null || restrictedPackage.isBlank() || !className.startsWith(restrictedPackage)) {
			return false;
		}
		for (String trustedPrefix : IGNORE_CALLSTACK) {
			if (className.startsWith(trustedPrefix)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Returns true when {@code className} is one of Ares' trusted setup utilities
	 * that legitimately read framework support files during structural and
	 * architecture test setup.
	 */
	private static boolean isTrustedSetupUtility(@Nonnull String className) {
		return className.equals("de.tum.cit.ase.ares.api.util.ProjectSourcesFinder")
				|| className.equals("de.tum.cit.ase.ares.api.structural.testutils.ClassNameScanner")
				|| className.equals("de.tum.cit.ase.ares.api.util.FileTools")
				|| className.equals("de.tum.cit.ase.ares.api.architecture.java.wala.CustomCallgraphBuilder");
	}
	// </editor-fold>

	// <editor-fold desc="Callstack criteria methods">

	/**
	 * Finds the first student frame on the call stack that is not an allowed
	 * class, skipping the frames in {@link #IGNORE_CALLSTACK}. Nothing is checked
	 * on a thread {@link #isUncheckedOutsideASupervisedTest} lets pass.
	 *
	 * @param restrictedPackage the package holding the student code
	 * @param allowedClasses    the classes allowed by exact name
	 * @param declaringTypeName the class of the intercepted method
	 * @param methodName        the intercepted method
	 * @return the student method found, or {@code null} for none
	 */
	@Nullable
	static String checkIfCallstackCriteriaIsViolated(String restrictedPackage, String[] allowedClasses,
			String declaringTypeName, String methodName) {
		if (isUncheckedOutsideASupervisedTest()) {
			CALLSTACK_INSPECTION_CACHE.remove();
			return null;
		}
		String[] allowedPackages = getValueFromSettings("allowedListedPackages");
		String[] inspection = inspectCallstackOnce(restrictedPackage, allowedPackages, allowedClasses);
		LAST_CALLSTACK_INSPECTION.set(inspection);
		if (inspection != null) {
			CALLSTACK_INSPECTION_CACHE.set(inspection);
		} else {
			CALLSTACK_INSPECTION_CACHE.remove();
		}
		return inspection == null ? null : inspection[0];
	}

	/**
	 * How the name of a method starts that the agent adds to a woven class to check
	 * a method reference. The name of the student's method and a number follow.
	 */
	@Nonnull
	private static final String REFERENCE_METHOD_PREFIX = "lambda$ares$";

	/**
	 * Returns the student's method a reference stands in, from the name of the
	 * method the agent added for it. A refusal names that one if nothing else of the
	 * student's code is on the call stack.
	 *
	 * @param addedMethod the name of the added method
	 * @return the name of the student's method
	 */
	@Nonnull
	private static String methodHoldingReference(@Nonnull String addedMethod) {
		int end = addedMethod.lastIndexOf('$');
		String holder = end <= REFERENCE_METHOD_PREFIX.length() ? addedMethod
				: addedMethod.substring(REFERENCE_METHOD_PREFIX.length(), end);
		return switch (holder) {
		case "new" -> "<init>";
		case "static" -> "<clinit>";
		default -> holder;
		};
	}

	/**
	 * Whether the current thread goes unchecked outside a supervised test: the
	 * thread that ended the last test, which runs JUnit and Ares, with each thread
	 * it created since, until the next test is armed. While Ares guards nothing,
	 * such as during a deactivated policy, every other thread goes unchecked too,
	 * unless a supervised phase left it over.
	 *
	 * @return {@code true} if the current thread is not checked
	 */
	static boolean isUncheckedOutsideASupervisedTest() {
		Thread endedOnThread = getValueFromSettings("supervisionEndedOnThread");
		InheritableThreadLocal<Object> inheritedEndMark = getValueFromSettings("INHERITED_END_MARK");
		Object endMark = getValueFromSettings("supervisionEndMark");
		if (endedOnThread != null
				&& (endedOnThread == Thread.currentThread() || endMark != null && inheritedEndMark.get() == endMark)) {
			return true;
		}
		return Boolean.TRUE.equals(getValueFromSettings("supervisionSuspended")) && !isLeftOverThread();
	}

	/**
	 * The field in which the JDK keeps the number of a thread, or {@code null} if
	 * the JVM does not open it. {@code Thread.getId} can be overridden.
	 */
	@Nullable
	private static final Field THREAD_NUMBER = findThreadNumber();

	/**
	 * Finds the field of a thread's number.
	 *
	 * @return the field, or {@code null} without {@code --add-opens} for
	 *         {@code java.lang}
	 */
	@Nullable
	private static Field findThreadNumber() {
		try {
			Field number = Thread.class.getDeclaredField("tid");
			number.setAccessible(true);
			return number;
		} catch (@SuppressWarnings("unused") NoSuchFieldException | InaccessibleObjectException closed) {
			return null;
		}
	}

	/**
	 * Whether the current thread was made during a supervised phase, inherits from
	 * such a thread, or armed a phase that another thread closed. Its mark or its
	 * number tells when it was made. One whose number cannot be read counts as left
	 * over. The common pool does not, since every test shares it.
	 *
	 * @return {@code true} if it is left over
	 */
	private static boolean isLeftOverThread() {
		if (isWorkerOfTheCommonPool(Thread.currentThread())) {
			return false;
		}
		InheritableThreadLocal<Object> mark = getValueFromSettings("PHASE_MARK");
		Object leftOver = getValueFromSettings("LEFT_OVER");
		return mark.get() == leftOver || isLeftOverHost(Thread.currentThread())
				|| wasMadeInAPhase(Thread.currentThread());
	}

	/**
	 * Whether a thread armed a supervised phase that another thread closed, as a
	 * set-up does that ignores its time limit.
	 *
	 * @param thread the thread
	 * @return {@code true} if it did
	 */
	private static boolean isLeftOverHost(@Nonnull Thread thread) {
		Thread[] leftOverHosts = getValueFromSettings("leftOverHosts");
		for (Thread host : leftOverHosts) {
			if (host == thread) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether a thread is a worker of the JDK's common pool. Only a class of the
	 * JDK counts, as a class of the student could claim another pool.
	 *
	 * @param thread the thread
	 * @return {@code true} if it is one
	 */
	private static boolean isWorkerOfTheCommonPool(@Nonnull Thread thread) {
		return thread instanceof ForkJoinWorkerThread worker && worker.getClass().getClassLoader() == null
				&& worker.getPool() == ForkJoinPool.commonPool();
	}

	/**
	 * Whether the number of a thread lies within a closed supervised phase.
	 *
	 * @param thread the thread
	 * @return {@code true} if it does, or if the number cannot be read
	 */
	private static boolean wasMadeInAPhase(@Nonnull Thread thread) {
		if (THREAD_NUMBER == null) {
			return true;
		}
		try {
			long number = THREAD_NUMBER.getLong(thread);
			long[] phases = getValueFromSettings("closedPhases");
			for (int i = 0; i < phases.length; i += 2) {
				if (phases[i] < number && number < phases[i + 1]) {
					return true;
				}
			}
			return false;
		} catch (@SuppressWarnings("unused") IllegalAccessException closed) {
			return true;
		}
	}

	/**
	 * Walks the stack once. It finds the first student frame that is no allowed
	 * class, and the first frame above the first student frame, allowed or not, as
	 * {@link #findFirstMethodOutsideOfRestrictedPackage} does. A message names other
	 * frames if AspectJ made the ones found.
	 *
	 * @return {@code null} if no frame is refused, otherwise the student method to
	 *         name, the caller to check and the caller to name, where a caller is
	 *         {@code null} if there is none
	 */
	@Nullable
	private static String[] inspectCallstackOnce(String restrictedPackage, String[] allowedPackages, String[] allowedClasses) {
		// Normalise a null settings-derived allow-list to empty so the per-frame
		// allowed-class check below cannot throw an NPE before the security decision.
		@Nonnull
		String[] safeAllowedClasses = allowedClasses == null ? new String[0] : allowedClasses;
		return STACK_WALKER.walk(frames -> {
			Iterator<StackWalker.StackFrame> iterator = frames.iterator();
			String violation = null;
			String violationInReference = null;
			boolean restrictedSeen = false;
			String callerAbove = null;
			String shownViolation = null;
			String shownCaller = null;
			while (iterator.hasNext()) {
				StackWalker.StackFrame frame = iterator.next();
				String className = frame.getClassName();
				boolean ignorable = false;
				for (@Nonnull
				String ignore : IGNORE_CALLSTACK) {
					if (className.startsWith(ignore)) {
						ignorable = true;
						break;
					}
				}
				if (ignorable) {
					continue;
				}
				boolean inReference = frame.getMethodName().startsWith(REFERENCE_METHOD_PREFIX);
				if (shownViolation != null && shownCaller == null && isWovenFrameOf(className, shownViolation)) {
					shownViolation = className + "." + frame.getMethodName();
				} else if (restrictedSeen && shownCaller == null && !inReference) {
					shownCaller = className + "." + frame.getMethodName();
				}
				boolean inRestricted = className.startsWith(restrictedPackage);
				// First non-ignored frame above the first restricted frame is the
				// student-called method; computed independently of the allowed-class
				// check so it matches findFirstMethodOutsideOfRestrictedPackage.
				if (restrictedSeen && callerAbove == null && !inReference) {
					callerAbove = className + "." + frame.getMethodName();
				}
				if (!restrictedSeen && inRestricted && !inReference) {
					restrictedSeen = true;
				}
				// First restricted, non-allowed frame is the violation.
				if (violation == null && inRestricted) {
					boolean allowed = startsWithAny(className, allowedPackages);
						for (@Nonnull
						String allowedClass : safeAllowedClasses) {
							if (className.equals(allowedClass)) {
								allowed = true;
								break;
							}
						}
					if (!allowed && inReference) {
						violationInReference = className + "." + methodHoldingReference(frame.getMethodName());
					} else if (!allowed) {
						violation = className + "." + frame.getMethodName();
						shownViolation = violation;
					}
				}
				if (violation != null && shownCaller != null) {
					break;
				}
			}
			return violation == null && violationInReference == null ? null
					: new String[] { violation == null ? violationInReference : shownViolation, callerAbove, shownCaller };
		});
	}

	/**
	 * Tells whether a frame found so far is a method AspectJ made for an around
	 * advice in the given class. The next frame of that class is then nearer to the
	 * method the student wrote, so a refusal names that one. Only the names in the
	 * message change. Every check uses the caller found without this step.
	 *
	 * @param className the class of the next frame
	 * @param found     the class and method of the frame found so far
	 * @return whether the next frame is the one to name
	 */
	private static boolean isWovenFrameOf(@Nonnull String className, @Nonnull String found) {
		int methodStart = found.lastIndexOf('.') + 1;
		return found.startsWith(className + ".") && methodStart == className.length() + 1
				&& found.indexOf(WOVEN_METHOD_INFIX, methodStart) >= 0;
	}

	/** Part of the name of each method AspectJ makes for an around advice. */
	private static final String WOVEN_METHOD_INFIX = "_aroundBody";

	private static boolean startsWithAny(String className, String[] prefixes) {
		if (prefixes == null) {
			return false;
		}
		for (String prefix : prefixes) {
			// '.'-boundary match: an allowed package "com.foo" must not also match the
			// unrelated sibling package "com.foobar" (I-105). Allowed classes,
			// by contrast, match by exact name only, as ClassPermission.isAllowedClass
			// does against the trusted nest listing.
			if (prefix != null && (className.equals(prefix) || className.startsWith(prefix + "."))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Per-thread one-shot cache of the last inspectCallstackOnce result. Populated
	 * by {@link #checkIfCallstackCriteriaIsViolated} and consumed by the
	 * immediately following {@link #findFirstMethodOutsideOfRestrictedPackage} call
	 * so the combined check+caller-lookup costs only one walk instead of two.
	 */
	@Nonnull
	private static final ThreadLocal<String[]> CALLSTACK_INSPECTION_CACHE = new ThreadLocal<>();

	/**
	 * What the last call-stack check of each thread found. Only
	 * {@link #describeCaller} reads it, to name the caller in a message.
	 */
	@Nonnull
	private static final ThreadLocal<String[]> LAST_CALLSTACK_INSPECTION = new ThreadLocal<>();

	/**
	 * Per-thread re-entrancy guard for the AspectJ advice. The advice body performs
	 * file-system work (path canonicalisation, settings/localisation reads) and
	 * stack walks; under load-time weaving those operations are themselves woven and
	 * re-enter the advice on the same thread. Without a guard the advice recurses on
	 * its own internal operations, producing unbounded redundant work (and, during
	 * JDK class loading, a {@link ClassCircularityError}). {@link #enterAdvice()}
	 * returns {@code false} when the advice is already executing on this thread so the
	 * nested invocation returns immediately; the outermost invocation clears the flag
	 * in a {@code finally} via {@link #exitAdvice()}. Skipping nested invocations is
	 * correct because the advice itself is trusted Ares code, not student code.
	 */
	@Nonnull
	private static final ThreadLocal<Boolean> ADVICE_IN_PROGRESS = ThreadLocal.withInitial(() -> Boolean.FALSE);

	/**
	 * Marks entry into an advice body for the current thread.
	 *
	 * @return {@code true} if this is the outermost (non-re-entrant) invocation and
	 *         the caller should proceed; {@code false} if the advice is already
	 *         executing on this thread and the caller must return immediately.
	 */
	protected static boolean enterAdvice() {
		if (Boolean.TRUE.equals(ADVICE_IN_PROGRESS.get())) {
			return false;
		}
		ADVICE_IN_PROGRESS.set(Boolean.TRUE);
		return true;
	}

	/**
	 * Tells whether an advice body is already executing on the current thread,
	 * without entering one.
	 *
	 * @return {@code true} inside an advice body on this thread
	 */
	protected static boolean isAdviceInProgress() {
		return Boolean.TRUE.equals(ADVICE_IN_PROGRESS.get());
	}

	/**
	 * Clears the per-thread advice re-entrancy flag. Must be called from a
	 * {@code finally} paired with an {@link #enterAdvice()} that returned
	 * {@code true}.
	 */
	protected static void exitAdvice() {
		ADVICE_IN_PROGRESS.set(Boolean.FALSE);
	}

	/**
	 * Verifies that {@code value}'s runtime class is JDK-origin before the advice
	 * invokes any overridable method on it. The advice runs inside the re-entrancy
	 * guard ({@link #enterAdvice()}); if it called an overridable method (e.g.
	 * {@code toString()}, {@code intValue()}, {@code iterator()}) on an
	 * attacker-supplied subclass, that student code would execute while the guard is
	 * active and any forbidden operation it performs would be silently skipped. Only
	 * the bootstrap and platform class loaders load JDK classes; student/user code is
	 * loaded by the application class loader (or a child). A JDK-origin instance is
	 * safe to call overridable methods on, and trusting the loader correctly allows
	 * legitimate JDK subclasses (e.g. {@code sun.security.ssl.SSLSocketImpl extends
	 * java.net.Socket}) that an exact-class check would wrongly reject. An untrusted
	 * subtype is treated as a violation (fail-closed) and blocked, because Ares
	 * cannot inspect it without running untrusted code. {@link Class#getClassLoader()}
	 * is final and cannot be spoofed.
	 *
	 * @param value the attacker-controlled argument about to be inspected
	 */
	protected static void requireTrustedRuntimeType(@Nonnull Object value) {
		ClassLoader loader = value.getClass().getClassLoader();
		if (loader != null && loader != ClassLoader.getPlatformClassLoader()) {
			String typeName = value.getClass().getName();
			throw AresSecurityViolation.create(UNINSPECTABLE, "inspect", typeName,
					"Ares Security Error (Reason: Student-Code; Stage: Execution): The supervised code passed an"
							+ " argument of the type " + describeTypeName(value.getClass().getName())
							+ ", which is not a JDK type, so Ares cannot inspect it safely and blocked the call.");
		}
	}

	/**
	 * The kind of a blocked action whose argument Ares refused to inspect, which no
	 * policy entry can allow.
	 */
	protected static final String UNINSPECTABLE = "uninspectable";

	/**
	 * Finds the caller directly above the first method on the current call stack
	 * that belongs to the given restricted package.
	 * <p>
	 * Description: Iterates the stack trace, skipping frames in
	 * {@link #IGNORE_CALLSTACK}. When the first frame whose class starts with the
	 * provided restricted package is found, this method returns the fully qualified
	 * method name (className.methodName) of the next non-ignored frame above it
	 * (i.e., its caller). Returns null if none is found or if
	 * {@code restrictedPackage} is null.
	 *
	 * @param restrictedPackage the package prefix to search for
	 * @return the fully qualified method name of the caller above the first
	 *         restricted frame, or null if none
	 * @since 2.0.2
	 */
	@Nullable
	static String findFirstMethodOutsideOfRestrictedPackage(@Nullable String restrictedPackage) {
		if (restrictedPackage == null) {
			return null;
		}
		// Fast path: read the cached inspection populated by the preceding
		// checkIfCallstackCriteriaIsViolated call on this thread; clear it after
		// consumption so it cannot leak across unrelated advice invocations.
		String[] cached = CALLSTACK_INSPECTION_CACHE.get();
		if (cached != null) {
			CALLSTACK_INSPECTION_CACHE.remove();
			return cached[1];
		}
		// Slow path: callsite did not run checkIfCallstackCriteriaIsViolated first.
		// Materialise only the non-ignorable frames lazily; stop iterating as soon as
		// we have located the first restricted frame and the first non-ignored caller
		// above it.
		return STACK_WALKER.walk(frames -> {
			boolean restrictedSeen = false;
			Iterator<StackWalker.StackFrame> iterator = frames.iterator();
			while (iterator.hasNext()) {
				StackWalker.StackFrame frame = iterator.next();
				String className = frame.getClassName();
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
				if (!restrictedSeen) {
					if (className.startsWith(restrictedPackage)
							&& !className.startsWith("de.tum.cit.ase.ares.api.aop.java.aspectj")) {
						restrictedSeen = true;
					}
					continue;
				}
				return className + "." + frame.getMethodName();
			}
			return null;
		});
	}
	// </editor-fold>

	// <editor-fold desc="Signature handling (AspectJ-only)">

	/**
	 * Appends the resolved runtime declaration of a denied call to its static
	 * signature, when the two differ.
	 * <p>
	 * The AspectJ backend weaves {@code call(...)} join points, so its signature
	 * names the <em>static</em> receiver type at the call site, whereas the
	 * Instrumentation backend advises the implementation whose bytecode runs and
	 * reports that class through {@code @Advice.Origin("#t")}. The same blocked
	 * operation therefore appears as {@code java.nio.channels.DatagramChannel} in
	 * one backend and {@code sun.nio.ch.DatagramChannelImpl} in the other. This
	 * helper reports both, so a denial message carries the call-site identity that
	 * only AspectJ observes as well as the implementation identity that only
	 * Instrumentation observes.
	 * <p>
	 * This is best-effort diagnostic normalisation for ordinary public virtual
	 * calls on platform classes, <em>not</em> a reconstruction of dispatch.
	 * {@code super.method()}, bridge methods, private or package-private hiding and
	 * null receivers all fall back to the static signature.
	 * <p>
	 * Two restrictions are deliberate and security-relevant. First, resolution
	 * happens only for targets defined by the bootstrap or platform loader, so this
	 * never runs student-controlled class loading while {@code ADVICE_IN_PROGRESS}
	 * is set. Second, the result is used solely to render the message; every
	 * enforcement key keeps using the unchanged static
	 * {@code fullMethodSignature}, because those keys drive the ignore maps (for
	 * example {@code java.io.File.delete}) and a dynamically resolved subclass name
	 * would silently change which parameters and fields get inspected.
	 *
	 * @param joinPoint           the join point of the denied call
	 * @param fullMethodSignature the static signature already used for enforcement
	 * @return the static signature, optionally followed by the resolved runtime
	 *         declaration, both in Java source notation
	 */
	@Nonnull
	protected static String describeDeniedCall(@Nonnull JoinPoint joinPoint, @Nonnull String fullMethodSignature) {
		@Nullable
		String runtimeDeclaration = resolveRuntimeDeclaration(joinPoint);
		if (runtimeDeclaration == null || runtimeDeclaration.equals(fullMethodSignature)) {
			return describeSignature(fullMethodSignature);
		}
		return describeSignature(fullMethodSignature) + " "
				+ localize("security.advice.resolved.runtime.declaration", describeSignature(runtimeDeclaration));
	}

	/**
	 * Describes a denied call and the method that made it, for a violation message:
	 * the text of {@link #describeDeniedCall}, then the note of
	 * {@link #describeCaller}. The text is for the message only. No check may use it
	 * instead of the signature.
	 *
	 * @param joinPoint           the join point of the denied call
	 * @param fullMethodSignature the signature the checks use
	 * @param studentCalledMethod the calling method, or {@code null} if unknown
	 * @return the call, followed by its caller if known
	 */
	@Nonnull
	static String describeDeniedCallWithCaller(@Nonnull JoinPoint joinPoint, @Nonnull String fullMethodSignature,
			@Nullable String studentCalledMethod) {
		return describeDeniedCall(joinPoint, fullMethodSignature) + describeCaller(studentCalledMethod);
	}

	/**
	 * Resolves the class declaring the method implementation that virtual dispatch
	 * selects for this join point's receiver, or {@code null} when it cannot be
	 * established cheaply and safely.
	 */
	@Nullable
	private static String resolveRuntimeDeclaration(@Nonnull JoinPoint joinPoint) {
		if (!(joinPoint.getSignature() instanceof MethodSignature methodSignature)) {
			// Constructor and field join points already name the concrete type.
			return null;
		}
		@Nullable
		Object target = joinPoint.getTarget();
		if (target == null) {
			// Static call, or a receiver AspectJ cannot bind. Both legitimately keep the
			// static declaration; a null receiver is about to raise NullPointerException.
			return null;
		}
		@Nonnull
		Class<?> runtimeType = target.getClass();
		@Nullable
		ClassLoader definingLoader = runtimeType.getClassLoader();
		if (definingLoader != null && definingLoader != ClassLoader.getPlatformClassLoader()) {
			// Never reflect over application- or student-loaded classes here: resolving
			// their members can trigger their own class loading, which would run while
			// the advice guard suppresses nested interception.
			return null;
		}
		try {
			@Nonnull
			Method dispatched = runtimeType.getMethod(methodSignature.getName(), methodSignature.getParameterTypes());
			@Nonnull
			Class<?> declaring = dispatched.getDeclaringClass();
			if (declaring.getName().equals(methodSignature.getDeclaringTypeName())) {
				return null;
			}
			return formatSignature(methodSignature, declaring.getName());
		} catch (NoSuchMethodException | RuntimeException | LinkageError unresolvableDeclaration) {
			// Diagnostics must never turn a denial into a different failure.
			return null;
		}
	}

	/**
	 * Formats a join-point signature in the same shape produced by the Byte Buddy /
	 * Instrumentation advice:
	 * {@code <declaringType>.<methodName>(<paramType1>,<paramType2>,...)}.
	 * <p>
	 * AspectJ's {@link org.aspectj.lang.Signature#toLongString()} prepends Java
	 * modifiers (e.g. {@code "public transient "}) and, for constructors, omits
	 * {@code .<init>} altogether
	 * ({@code "java.lang.ProcessBuilder(java.lang.String[])"}). The Instrumentation
	 * side and the JSON expectation files use {@code <init>}-style signatures, so
	 * this helper converts AspectJ's join-point shape to that form.
	 *
	 * @param sig the AspectJ {@link org.aspectj.lang.Signature} from the join point
	 * @return normalized signature string with no leading modifiers and an explicit
	 *         {@code <init>} marker for constructors
	 */
	@Nonnull
	protected static String formatSignature(@Nonnull Signature sig) {
		return formatSignature(sig, sig.getDeclaringTypeName());
	}

	@Nonnull
	private static String formatSignature(@Nonnull Signature sig, @Nonnull String declaringTypeName) {
		@Nonnull
		String declaring = declaringTypeName;
		@Nonnull
		String name = sig.getName();
		@Nonnull
		StringBuilder params = new StringBuilder("(");
		if (sig instanceof CodeSignature codeSig) {
			@Nullable
			Class<?>[] parameterTypes = codeSig.getParameterTypes();
			if (parameterTypes != null) {
				for (int i = 0; i < parameterTypes.length; i++) {
					if (i > 0) {
						params.append(",");
					}
					params.append(parameterTypes[i].getName());
				}
			}
		}
		params.append(")");
		return declaring + "." + name + params;
	}

	/**
	 * Extracts the method name without access modifiers from a full method
	 * signature.
	 * <p>
	 * Description: Removes access modifiers (public, private, protected, static,
	 * final, etc.) from the method signature and extracts only the
	 * package.class.method part.
	 *
	 * @param fullMethodSignature the complete method signature from toLongString()
	 * @return the method name without access modifiers (e.g.,
	 *         "java.lang.Runtime.exec")
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Nonnull
	protected static String extractMethodNameWithoutModifiers(@Nonnull String fullMethodSignature) {
		// Split by opening parenthesis to get method declaration part
		String methodDeclaration = fullMethodSignature.split("\\(")[0];

		// Find the last space before the method name to remove access modifiers
		int lastSpaceIndex = methodDeclaration.lastIndexOf(' ');
		if (lastSpaceIndex != -1) {
			return methodDeclaration.substring(lastSpaceIndex + 1);
		}

		// If no space found, return the whole declaration (shouldn't happen in normal
		// cases)
		return methodDeclaration;
	}
	// </editor-fold>

	// <editor-fold desc="Fields in name order">

	/** Orders fields by name, the order the file and command aspects read a receiver's fields in. */
	@Nonnull
	private static final Comparator<Field> FIELD_NAME_ORDER = Comparator.comparing(Field::getName);

	/**
	 * Lists the fields a class declares, sorted by name.
	 * <p>
	 * Java lists declared fields in no fixed order, but a field kept by its place
	 * (the aspects' {@code findFieldIndex}) must be at the same place on every
	 * call. The file and command aspects read a receiver's fields through this.
	 *
	 * @param type the class whose own fields are listed
	 * @return its declared fields, sorted by name
	 */
	@Nonnull
	static Field[] declaredFieldsInNameOrder(@Nonnull Class<?> type) {
		Field[] fields = type.getDeclaredFields();
		Arrays.sort(fields, FIELD_NAME_ORDER);
		return fields;
	}
	// </editor-fold>

	// <editor-fold desc="Filter variables">

	/**
	 * Filters variables based on the IgnoreValues criteria.
	 * <p>
	 * Description: Returns a new array of variables, excluding those that match the
	 * ignore criteria. If all variables are ignored, returns an empty array. If all
	 * except one variable is ignored, returns an array with only that variable.
	 *
	 * @param variables       the original array of variables
	 * @param ignoreVariables criteria determining which variables to skip
	 * @return a filtered array of variables
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Nonnull
	static Object[] filterVariables(@Nonnull Object[] variables, @Nonnull IgnoreValues ignoreVariables) {
		@Nonnull
		ArrayList<Object> newVariables = new ArrayList<>(Arrays.asList(variables.clone()));
		switch (ignoreVariables.getType()) {
		// No variable is ignored
		case "NONE":
			break;
		// All variables are ignored
		case "ALL":
			newVariables.clear();
			break;
		// All variables except the one at the given index are ignored
		case "ALL_EXCEPT":
			if (ignoreVariables.getIndex() < 0 || ignoreVariables.getIndex() >= newVariables.size()) {
				throw new SecurityException(localize(
						"security.instrumentation.ignore.values.index.invalid", ignoreVariables.getIndex(),
						newVariables.size()));
			}
			@Nonnull
			Object toKeep = newVariables.get(ignoreVariables.getIndex());
			newVariables.clear();
			newVariables.add(toKeep);
			break;
		case "NONE_EXCEPT":
			if (ignoreVariables.getIndex() < 0 || ignoreVariables.getIndex() >= newVariables.size()) {
				throw new SecurityException(localize(
						"security.instrumentation.ignore.values.index.invalid", ignoreVariables.getIndex(),
						newVariables.size()));
			}
			newVariables.remove(ignoreVariables.getIndex());
			break;
		default:
			throw new IllegalArgumentException(
					localize("aop.ignore.unknown.type", ignoreVariables.getType()));
		}
		return newVariables.toArray();
	}
	// </editor-fold>
}
