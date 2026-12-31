package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

//<editor-fold desc="imports">

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.DatagramSocket;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
//</editor-fold>

public abstract class JavaInstrumentationAdviceAbstractToolbox {

	JavaInstrumentationAdviceAbstractToolbox() {
		throw new SecurityException(localize("security.instrumentation.utility.initialization",
				"JavaInstrumentationAdviceAbstractToolbox"));
	}

	// <editor-fold desc="Constants">
	@Nonnull
	public static final List<String> IGNORE_CALLSTACK = List.of("java.lang.ClassLoader", "de.tum.cit.ase.ares.api.",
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

	/** The Byte Buddy class that runs a class transformation. */
	@Nonnull
	private static final String BYTE_BUDDY_EXECUTING_TRANSFORMER = "net.bytebuddy.agent.builder.AgentBuilder$Default$ExecutingTransformer";

	/**
	 * A stack walker that also reports each frame's class, so a trusted-looking
	 * frame can be checked for having been loaded by the JVM itself. Kept apart
	 * from {@link #STACK_WALKER} because this is slower and needed only for the
	 * random-seed, temp-file and Windows shell-folder exemptions.
	 */
	@Nonnull
	private static final StackWalker STACK_WALKER_WITH_CLASS_REFERENCE = StackWalker
			.getInstance(Set.of(StackWalker.Option.RETAIN_CLASS_REFERENCE));

	/**
	 * A stack walker that also reports the frames the JVM hides, such as those of a
	 * hidden class, so that nothing stands unseen between two JDK methods.
	 */
	@Nonnull
	private static final StackWalker STACK_WALKER_WITH_HIDDEN_FRAMES = StackWalker
			.getInstance(Set.of(StackWalker.Option.RETAIN_CLASS_REFERENCE, StackWalker.Option.SHOW_HIDDEN_FRAMES));

	/**
	 * The feature release of the running JDK, such as 21, read once at start-up.
	 */
	private static final int RUNNING_FEATURE_RELEASE = Runtime.version().feature();

	/**
	 * The JDK feature releases whose Windows shell-folder code was audited for the
	 * hand-off exemption, together with {@link #AUDITED_SHELL_FOLDER_PRODUCERS}.
	 */
	@Nonnull
	private static final Set<Integer> SHELL_FOLDER_AUDITED_FEATURE_RELEASES = Set.of(17, 21, 25);

	/**
	 * The JDK's private executor that runs Windows shell-folder tasks on its own
	 * COM thread and waits for the result.
	 */
	@Nonnull
	private static final String SHELL_FOLDER_COM_INVOKER = "sun.awt.shell.Win32ShellFolderManager2$ComInvoker";

	/**
	 * The JDK class that builds the pipe of a selector and of {@code Pipe.open()};
	 * on Windows it binds and connects a loopback socket of its own.
	 */
	@Nonnull
	private static final String PIPE_IMPL = "sun.nio.ch.PipeImpl";

	/**
	 * The JDK classes that open the sockets of its DNS client, the first in newer
	 * and the second in older versions of the JDK.
	 */
	@Nonnull
	private static final Set<String> DNS_SOCKET_FACTORIES = Set.of("com.sun.jndi.dns.DNSDatagramChannelFactory",
			"com.sun.jndi.dns.DNSDatagramSocketFactory");

	/**
	 * The JDK methods that take an attribute view for their own work and keep it to
	 * themselves, each as class name, a dot and the method name.
	 */
	@Nonnull
	private static final Set<String> JDK_METHODS_KEEPING_AN_ATTRIBUTE_VIEW = Set.of("java.nio.file.Files.getOwner",
			"java.nio.file.Files.setLastModifiedTime", "java.nio.file.Files.setOwner",
			"java.nio.file.Files.setPosixFilePermissions", "java.nio.file.CopyMoveHelper.copyToForeignTarget",
			"jdk.internal.jrtfs.JrtPath.copyToTarget", "jdk.nio.zipfs.ZipFileSystem.getPosixAttributes",
			"jdk.nio.zipfs.ZipFileSystem.initGroup");

	/**
	 * The methods of the JDK's file systems in {@code sun.nio.fs} that take an
	 * attribute view for their own work and keep it to themselves.
	 */
	@Nonnull
	private static final Set<String> FILE_SYSTEM_METHODS_KEEPING_AN_ATTRIBUTE_VIEW = Set.of("readAttributes",
			"readAttributesIfExists", "setAttribute");

	/**
	 * The JDK class whose {@code invoke} methods pass a shell-folder task on to
	 * {@link #SHELL_FOLDER_COM_INVOKER}.
	 */
	@Nonnull
	private static final String SHELL_FOLDER = "sun.awt.shell.ShellFolder";

	/**
	 * The JDK's Windows shell-folder class, which builds the tasks handed to the
	 * COM thread.
	 */
	@Nonnull
	private static final String WIN32_SHELL_FOLDER = "sun.awt.shell.Win32ShellFolder2";

	/**
	 * The methods of {@link #WIN32_SHELL_FOLDER} whose tasks were audited to use
	 * only JDK objects, strings and numbers. The sorting methods are left out on
	 * purpose: their tasks call methods of files a student can hand in.
	 */
	@Nonnull
	private static final Set<String> AUDITED_SHELL_FOLDER_PRODUCERS = Set.of("<init>", "getFileSystemPath",
			"parseDisplayName", "createShellFolder", "getIShellFolder", "hasAttribute", "pidlsEqual", "listFiles",
			"getChildByPath", "getLinkLocation", "getLibraries", "getDisplayName", "getFolderType", "getIcon");

	/**
	 * The JDK class whose file methods in {@link #CHECKED_FILE_SYSTEM_VIEW_ENTRIES}
	 * Ares already checks, as a read of their folder or a question about their
	 * file.
	 */
	@Nonnull
	private static final String FILE_SYSTEM_VIEW = "javax.swing.filechooser.FileSystemView";

	/**
	 * The JDK's Windows subclass of {@link #FILE_SYSTEM_VIEW}. Ares checks its
	 * overrides of the checked methods too, since it checks subclasses.
	 */
	@Nonnull
	private static final String WINDOWS_FILE_SYSTEM_VIEW = "javax.swing.filechooser.WindowsFileSystemView";

	/**
	 * The methods of {@link #FILE_SYSTEM_VIEW} whose file argument Ares checks
	 * before the JDK reaches its shell folders: the reads, then the questions. Keep
	 * it equal to that class's read and question pointcuts.
	 */
	@Nonnull
	private static final Set<String> CHECKED_FILE_SYSTEM_VIEW_ENTRIES = Set.of("getFiles", "getChild", "isParent",
			"isRoot", "isTraversable", "getSystemDisplayName", "getSystemTypeDescription", "getSystemIcon",
			"isFileSystem", "isHiddenFile", "isFileSystemRoot", "isDrive", "isFloppyDrive", "isComputerNode",
			"getParentDirectory", "isLink", "getLinkLocation");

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
			throw new SecurityException(localize("security.advice.linkage.exception", fieldName), e);
		} catch (ClassNotFoundException e) {
			throw new SecurityException(localize("security.advice.class.not.found.exception", fieldName), e);
		} catch (NoSuchFieldException e) {
			throw new SecurityException(localize("security.advice.no.such.field.exception", fieldName), e);
		} catch (NullPointerException e) {
			throw new SecurityException(localize("security.advice.null.pointer.exception", fieldName), e);
		} catch (InaccessibleObjectException e) {
			throw new SecurityException(localize("security.advice.inaccessible.object.exception", fieldName), e);
		} catch (IllegalAccessException e) {
			throw new SecurityException(localize("security.advice.illegal.access.exception", fieldName), e);
		} catch (IllegalArgumentException e) {
			throw new SecurityException(localize("security.advice.illegal.argument.exception", fieldName), e);
		}
	}

	/**
	 * Resolves the static settings Field for the given name once and caches the
	 * resulting Field handle plus the owning Class&lt;?&gt; reference, so the
	 * reflective lookup (Class.forName + getDeclaredField + setAccessible) runs
	 * once per JVM rather than on every advice call. The cached field stays
	 * accessible for the JVM lifetime.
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
			// Use null as ClassLoader to explicitly load from Bootstrap ClassLoader
			// Use false to avoid class initialisation which could trigger file system
			// operations.
			settingsClass = Objects.requireNonNull(
					Class.forName("de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings", false, null),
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
	// Private (was public): the only caller is checkAndDecrementSettingsArrayValue
	// in
	// this class, so the write entry point into the security settings is not
	// reachable
	// from any other class. (Defence in depth only; the authoritative protection
	// against student tampering is the architecture-analysis layer, which forbids
	// student references to these classes.)
	private static <T> void setValueToSettings(@Nonnull String fieldName, @Nullable T newValue) {
		try {
			Objects.requireNonNull(fieldName, "fieldName must not be null");
			@Nonnull
			Field field = resolveSettingsField(fieldName);
			field.set(null, newValue);
		} catch (LinkageError e) {
			throw new SecurityException(localize("security.advice.linkage.exception", fieldName), e);
		} catch (ClassNotFoundException e) {
			throw new SecurityException(localize("security.advice.class.not.found.exception", fieldName), e);
		} catch (NoSuchFieldException e) {
			throw new SecurityException(localize("security.advice.no.such.field.exception", fieldName), e);
		} catch (NullPointerException e) {
			throw new SecurityException(localize("security.advice.null.pointer.exception", fieldName), e);
		} catch (InaccessibleObjectException e) {
			throw new SecurityException(localize("security.advice.inaccessible.object.exception", fieldName), e);
		} catch (IllegalAccessException e) {
			throw new SecurityException(localize("security.advice.illegal.access.exception", fieldName), e);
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
			// Use null as ClassLoader to explicitly load from Bootstrap ClassLoader
			// Use false to avoid class initialisation which could trigger file system
			// operations
			@Nonnull
			Class<?> adviceSettingsClass = Objects.requireNonNull(
					Class.forName("de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings", false, null),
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
			throw new SecurityException(
					localize("security.advice.class.not.found.exception", "JavaAOPTestCaseSettings"), e);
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
	 * Gives the next test the thread numbers of the policy again, in one step with
	 * the check in {@link #checkAndDecrementSettingsArrayValue}. The class list is
	 * replaced by a copy too, so the place of an earlier test's pool worker does
	 * not count for this one. Only generated settings keep the numbers.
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
		ClassLoader own = JavaInstrumentationAdviceAbstractToolbox.class.getClassLoader();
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
	 * @param resourceType         {@code file}, {@code command}, {@code network} or
	 *                             {@code thread}
	 * @param action               the raw action name that was checked
	 * @param noAllowRuleForAction {@code true} if the policy allows this action for
	 *                             no target at all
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
	 * one rule list each, so for them this is always {@code false}, which makes "no
	 * rule for this action" read as "no rule for this type".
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
	 * violation message only. Enforcement keeps comparing the raw name, so this
	 * must never feed a decision. An unknown action is returned unchanged.
	 *
	 * @param action the raw action name used by enforcement
	 * @return the translated action, or the raw name when no translation exists
	 */
	@Nonnull
	static String localizeAction(@Nonnull String action) {
		return switch (action) {
		case "read", "overwrite", "create", "delete", "execute", "inspect", "connect", "send", "receive", "manipulate" -> localize(
				"security.advice.action." + action);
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
	 * @param studentCalledMethod the calling student method, or {@code null} if
	 *                            unknown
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
				if (className.startsWith("jdk.internal.loader.") || "java.lang.ClassLoader".equals(className)
						|| "java.security.SecureClassLoader".equals(className)
						|| "java.net.URLClassLoader".equals(className)) {
					return Boolean.TRUE;
				}
			}
			return Boolean.FALSE;
		});
	}

	/**
	 * Tells whether a JDK seed implementation is acting without an intervening
	 * student callback. Other security providers can invoke student code, so their
	 * frames cannot grant the entropy-device exemption.
	 *
	 * @return {@code true} if the JDK is seeding a random-number generator
	 */
	static boolean isSecureRandomSeedingInProgress() {
		String restrictedPackage = getValueFromSettings("restrictedPackage");
		return STACK_WALKER_WITH_CLASS_REFERENCE.walk(frames -> {
			Iterator<StackWalker.StackFrame> iterator = frames.iterator();
			while (iterator.hasNext()) {
				StackWalker.StackFrame frame = iterator.next();
				String className = frame.getClassName();
				if (isStudentFrame(className, restrictedPackage)) {
					return Boolean.FALSE;
				}
				if ((className.startsWith("sun.security.provider.NativePRNG$")
						|| className.startsWith("sun.security.provider.SeedGenerator$"))
						&& frame.getDeclaringClass().getClassLoader() == null) {
					return Boolean.TRUE;
				}
			}
			return Boolean.FALSE;
		});
	}

	/**
	 * Tells whether the JDK's own temp-file code
	 * ({@code java.nio.file.TempFileHelper}, loaded by the JVM itself) is on the
	 * call stack with no student code between it and this check. Student code
	 * further down, the caller of the temp-file method, is expected; student code
	 * above it means a callback is acting.
	 *
	 * @param restrictedPackage the package holding the student code
	 * @return {@code true} if the JDK's temp-file code itself is acting
	 */
	static boolean isJdkTempFileHelperCallingWithoutStudentCode(@Nullable String restrictedPackage) {
		return STACK_WALKER_WITH_CLASS_REFERENCE.walk(frames -> {
			Iterator<StackWalker.StackFrame> iterator = frames.iterator();
			while (iterator.hasNext()) {
				StackWalker.StackFrame frame = iterator.next();
				String className = frame.getClassName();
				if ("java.nio.file.TempFileHelper".equals(className)
						&& frame.getDeclaringClass().getClassLoader() == null) {
					return Boolean.TRUE;
				}
				if (isStudentFrame(className, restrictedPackage)) {
					return Boolean.FALSE;
				}
			}
			return Boolean.FALSE;
		});
	}

	/**
	 * Tells whether the topmost call of a method of a JDK class came directly from
	 * another method of that class. Both frames must belong to the class the JVM
	 * itself loaded, so a student class of the same name cannot pass for it.
	 *
	 * @param className    the JDK class
	 * @param calleeMethod the method whose topmost call is looked at
	 * @param callerMethod the method that must have called it
	 * @return {@code true} if it did
	 */
	static boolean isJdkMethodCalledDirectlyBy(@Nonnull String className, @Nonnull String calleeMethod,
			@Nonnull String callerMethod) {
		return STACK_WALKER_WITH_CLASS_REFERENCE.walk(frames -> {
			Iterator<StackWalker.StackFrame> iterator = frames.iterator();
			while (iterator.hasNext()) {
				if (isJdkFrame(iterator.next(), className, calleeMethod)) {
					return Boolean.valueOf(iterator.hasNext() && isJdkFrame(iterator.next(), className, callerMethod));
				}
			}
			return Boolean.FALSE;
		});
	}

	/**
	 * Tells whether a JDK method made the call being checked itself, step by step
	 * and with nothing else in between: the frames from this check up to that
	 * method are only JDK methods named as its steps. A callback, even one that
	 * runs a JDK method directly, always has another frame there.
	 *
	 * @param steps  the JDK methods that may stand in between
	 * @param origin the JDK method that has to be reached
	 * @return {@code true} for such a call
	 */
	static boolean isOwnStepOfJdkMethod(@Nonnull Predicate<StackWalker.StackFrame> steps,
			@Nonnull Predicate<StackWalker.StackFrame> origin) {
		return STACK_WALKER_WITH_CLASS_REFERENCE.walk(frames -> {
			Iterator<StackWalker.StackFrame> iterator = frames
					.dropWhile(frame -> frame.getClassName()
							.startsWith(JavaInstrumentationAdviceAbstractToolbox.class.getPackageName() + "."))
					.iterator();
			StackWalker.StackFrame frame = nextJvmFrame(iterator);
			while (frame != null && steps.test(frame)) {
				frame = nextJvmFrame(iterator);
			}
			return Boolean.valueOf(frame != null && origin.test(frame));
		});
	}

	/**
	 * The package of the advice and toolbox classes.
	 */
	@Nonnull
	private static final String ADVICE_PACKAGE = "de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.";

	/**
	 * Tells whether the checked JDK call was made by another Ares check, as when a
	 * toolbox copy loaded beside the student code asks whether a path exists. That
	 * copy has its own re-entry guard, so this one cannot see it. This check's own
	 * frames come first and are skipped; a student frame found before another
	 * advice frame ends the walk.
	 *
	 * @param restrictedPackage the package holding the student code
	 * @return {@code true} if Ares asked, not the student code
	 */
	static boolean isAnotherAresCheckAsking(@Nullable String restrictedPackage) {
		return STACK_WALKER.walk(frames -> {
			Iterator<StackWalker.StackFrame> iterator = frames.iterator();
			boolean ownFramesPassed = false;
			while (iterator.hasNext()) {
				String className = iterator.next().getClassName();
				boolean adviceFrame = className.startsWith(ADVICE_PACKAGE);
				if (!ownFramesPassed) {
					ownFramesPassed = !adviceFrame;
				} else if (adviceFrame) {
					return Boolean.TRUE;
				} else if (isStudentFrame(className, restrictedPackage)) {
					return Boolean.FALSE;
				}
			}
			return Boolean.FALSE;
		});
	}

	/**
	 * Tells whether one of the given JDK methods is running with no student code
	 * between it and this check. Student code further down, which called the JDK
	 * method, is expected; student code above it means a callback is acting.
	 *
	 * @param restrictedPackage the package holding the student code
	 * @param jdkMethods        the methods, each as class name, a dot and the
	 *                          method name
	 * @return {@code true} if one of them is acting for itself
	 */
	static boolean isJdkMethodActingWithoutStudentCode(@Nullable String restrictedPackage,
			@Nonnull Set<String> jdkMethods) {
		return STACK_WALKER_WITH_CLASS_REFERENCE.walk(frames -> {
			Iterator<StackWalker.StackFrame> iterator = frames.iterator();
			while (iterator.hasNext()) {
				StackWalker.StackFrame frame = iterator.next();
				String className = frame.getClassName();
				if (isStudentFrame(className, restrictedPackage)) {
					return Boolean.FALSE;
				}
				if (jdkMethods.contains(className + "." + frame.getMethodName())
						&& frame.getDeclaringClass().getClassLoader() == null) {
					return Boolean.TRUE;
				}
			}
			return Boolean.FALSE;
		});
	}

	/**
	 * Tells whether a frame runs the given method of the given class, and that
	 * class was loaded by the JVM itself.
	 *
	 * @param frame      the frame to look at
	 * @param className  the expected class
	 * @param methodName the expected method
	 * @return {@code true} if the frame matches and its class is the JDK's own
	 */
	private static boolean isJdkFrame(@Nonnull StackWalker.StackFrame frame, @Nonnull String className,
			@Nonnull String methodName) {
		return className.equals(frame.getClassName()) && methodName.equals(frame.getMethodName())
				&& frame.getDeclaringClass().getClassLoader() == null;
	}

	/**
	 * The JDK's ZIP file system. Its nested classes write large files inside.
	 */
	@Nonnull
	private static final String ZIP_FILE_SYSTEM = "jdk.nio.zipfs.ZipFileSystem";

	/**
	 * Tells whether the JDK's ZIP file system is writing its archive back, which it
	 * does when it is closed.
	 *
	 * @return {@code true} while it does
	 */
	static boolean isZipFileSystemWritingBack() {
		return STACK_WALKER_WITH_CLASS_REFERENCE.walk(frames -> Boolean.valueOf(frames.anyMatch(
				frame -> ZIP_FILE_SYSTEM.equals(frame.getClassName()) && "sync".equals(frame.getMethodName()))));
	}

	/**
	 * Tells whether the JDK's ZIP file system made the call being checked itself:
	 * only the JDK's file classes stand between it and this check, hidden frames
	 * included. Its constructor does not count, since it opens the archive the code
	 * named.
	 *
	 * @return {@code true} for such a call
	 */
	static boolean isOwnStepOfZipFileSystem() {
		return STACK_WALKER_WITH_HIDDEN_FRAMES.walk(frames -> Boolean.valueOf(frames
				.dropWhile(frame -> frame.getClassName()
						.startsWith(JavaInstrumentationAdviceAbstractToolbox.class.getPackageName() + "."))
				.dropWhile(frame -> frame.getDeclaringClass().getClassLoader() == null
						&& (frame.getClassName().startsWith("java.nio.file.")
								|| frame.getClassName().startsWith("sun.nio.fs.")))
				.findFirst()
				.filter(frame -> (ZIP_FILE_SYSTEM.equals(frame.getClassName())
						|| frame.getClassName().startsWith(ZIP_FILE_SYSTEM + "$"))
						&& frame.getDeclaringClass().getClassLoader() == ClassLoader.getPlatformClassLoader()
						&& !"<init>".equals(frame.getMethodName()) && !frame.getMethodName().startsWith("lambda$new$"))
				.isPresent()));
	}

	/**
	 * Tells whether the JDK is building the pipe of a selector or of
	 * {@code Pipe.open()} itself, with only JDK code between it and this check. On
	 * Windows that pipe binds and connects a socket of its own on the loopback, so
	 * the network check lets exactly that pass.
	 *
	 * @return {@code true} for such a pipe set-up
	 */
	static boolean isJdkPipeSetUpWithoutStudentCode() {
		return STACK_WALKER_WITH_CLASS_REFERENCE.walk(frames -> Boolean.valueOf(isJdkPipeSetUp(frames.iterator())));
	}

	/**
	 * Reads a call stack, newest frame first, as the JDK's pipe set-up: after Ares'
	 * own frames, JDK frames only, up to a frame of {@code sun.nio.ch.PipeImpl} or
	 * a class nested in it. Any other frame first means {@code false}.
	 *
	 * @param frames the stack, newest first
	 * @return {@code true} for exactly that shape
	 */
	static boolean isJdkPipeSetUp(@Nonnull Iterator<StackWalker.StackFrame> frames) {
		boolean jdkFrameSeen = false;
		while (frames.hasNext()) {
			StackWalker.StackFrame frame = frames.next();
			String className = frame.getClassName();
			if (!jdkFrameSeen && className.startsWith("de.tum.cit.ase.ares.api.")) {
				continue;
			}
			if (jdkModuleName(frame.getDeclaringClass()) == null) {
				return false;
			}
			if (PIPE_IMPL.equals(className) || className.startsWith(PIPE_IMPL + "$")) {
				return true;
			}
			jdkFrameSeen = true;
		}
		return false;
	}

	/**
	 * Tells whether the JDK's DNS client is binding a socket of its own, with only
	 * the JDK's socket classes between it and this check. It picks a random port
	 * for that, which the student code neither chooses nor receives from.
	 *
	 * @return {@code true} for such a socket
	 */
	static boolean isJdkDnsClientBindingItsSocket() {
		return STACK_WALKER_WITH_CLASS_REFERENCE
				.walk(frames -> Boolean.valueOf(isJdkDnsClientBinding(frames.iterator())));
	}

	/**
	 * Reads a call stack, newest frame first, as the DNS client binding a socket:
	 * after Ares' own frames, only the JVM's own socket classes, down to the method
	 * that picks a random port.
	 *
	 * @param frames the stack, newest first
	 * @return {@code true} for exactly that shape
	 */
	static boolean isJdkDnsClientBinding(@Nonnull Iterator<StackWalker.StackFrame> frames) {
		StackWalker.StackFrame frame = nextFrameOutsideAres(frames);
		while (frame != null && frame.getDeclaringClass().getClassLoader() == null
				&& (frame.getClassName().startsWith("java.net.") || frame.getClassName().startsWith("sun.nio.ch."))) {
			frame = frames.hasNext() ? frames.next() : null;
		}
		return frame != null && DNS_SOCKET_FACTORIES.contains(frame.getClassName())
				&& "openRandom".equals(frame.getMethodName()) && jdkModuleName(frame.getDeclaringClass()) != null;
	}

	/**
	 * Tells whether the JDK takes the attribute view being checked for its own
	 * work, such as reading or setting attributes in a call that is checked itself.
	 * The student code never gets such a view.
	 *
	 * @return {@code true} for such a view
	 */
	static boolean isJdkTakingAnAttributeViewForItself() {
		return STACK_WALKER_WITH_CLASS_REFERENCE
				.walk(frames -> Boolean.valueOf(isJdkTakingAnAttributeView(frames.iterator())));
	}

	/**
	 * Reads a call stack, newest frame first, as the JDK taking an attribute view
	 * for itself: after Ares' own frames, only the JDK's
	 * {@code getFileAttributeView} methods, and right behind them a JDK method that
	 * keeps the view.
	 *
	 * @param frames the stack, newest first
	 * @return {@code true} for exactly that shape
	 */
	static boolean isJdkTakingAnAttributeView(@Nonnull Iterator<StackWalker.StackFrame> frames) {
		StackWalker.StackFrame frame = nextFrameOutsideAres(frames);
		while (frame != null && "getFileAttributeView".equals(frame.getMethodName())
				&& jdkModuleName(frame.getDeclaringClass()) != null) {
			frame = frames.hasNext() ? frames.next() : null;
		}
		return frame != null && jdkModuleName(frame.getDeclaringClass()) != null
				&& (JDK_METHODS_KEEPING_AN_ATTRIBUTE_VIEW.contains(frame.getClassName() + "." + frame.getMethodName())
						|| frame.getClassName().startsWith("sun.nio.fs.")
								&& FILE_SYSTEM_METHODS_KEEPING_AN_ATTRIBUTE_VIEW.contains(frame.getMethodName()));
	}

	/**
	 * Finds the class of the datagram socket the student code is creating, if that
	 * class comes from outside the JDK.
	 *
	 * @param restrictedPackage the package holding the student code
	 * @param allowedClasses    the exempt classes, or {@code null}
	 * @return the name of the class and the student method that creates the socket,
	 *         {@code null} in its place if there is none, or {@code null}
	 */
	@Nullable
	static String[] datagramSocketSubclassBeingCreated(@Nonnull String restrictedPackage,
			@Nullable String[] allowedClasses) {
		String[] allowedPackages = getValueFromSettings("allowedListedPackages");
		return STACK_WALKER_WITH_CLASS_REFERENCE.walk(frames -> datagramSocketSubclassBeingCreated(frames.iterator(),
				className -> isStudentFrame(className, restrictedPackage)
						&& !isAllowListed(className, allowedPackages, allowedClasses)));
	}

	/**
	 * Reads a call stack, newest frame first, as the creation of a datagram socket
	 * whose class comes from outside the JDK. The constructors of a socket stand
	 * together on the stack, the one of its own class last. Only a class of the
	 * student code counts, or one whose object the student code creates itself: a
	 * library may create sockets of its own classes.
	 *
	 * @param frames    the stack, newest first
	 * @param isStudent tells whether a class belongs to the student code
	 * @return the name of the class and the student method that creates the socket,
	 *         {@code null} in its place if there is none, or {@code null} for any
	 *         other stack
	 */
	@Nullable
	static String[] datagramSocketSubclassBeingCreated(@Nonnull Iterator<StackWalker.StackFrame> frames,
			@Nonnull Predicate<String> isStudent) {
		String created = null;
		StackWalker.StackFrame frame = nextFrameOutsideAres(frames);
		while (frame != null && "<init>".equals(frame.getMethodName())
				&& DatagramSocket.class.isAssignableFrom(frame.getDeclaringClass())) {
			created = jdkModuleName(frame.getDeclaringClass()) == null ? frame.getClassName() : null;
			frame = frames.hasNext() ? frames.next() : null;
		}
		String creator = frame != null && isStudent.test(frame.getClassName())
				? frame.getClassName() + "." + frame.getMethodName()
				: null;
		return created != null && (creator != null || isStudent.test(created)) ? new String[] { created, creator }
				: null;
	}

	/**
	 * Tells whether the constructor being checked belongs to a datagram socket
	 * class from outside the JDK. It hands the address on to the JDK's constructor,
	 * which is checked with the address the socket really binds.
	 *
	 * @return {@code true} for such a constructor
	 */
	static boolean isDatagramSocketSubclassConstructor() {
		return STACK_WALKER_WITH_CLASS_REFERENCE.walk(frames -> {
			StackWalker.StackFrame frame = nextFrameOutsideAres(frames.iterator());
			return Boolean.valueOf(frame != null && "<init>".equals(frame.getMethodName())
					&& DatagramSocket.class.isAssignableFrom(frame.getDeclaringClass())
					&& jdkModuleName(frame.getDeclaringClass()) == null);
		});
	}

	/**
	 * Names the JDK class that called the method being checked.
	 *
	 * @return the class, or {@code null} if other code called it
	 */
	@Nullable
	static String jdkClassCallingTheCheckedMethod() {
		String advice = JavaInstrumentationAdviceAbstractToolbox.class.getPackageName() + ".";
		return STACK_WALKER_WITH_CLASS_REFERENCE
				.walk(frames -> frames.dropWhile(frame -> frame.getClassName().startsWith(advice)).skip(1).findFirst()
						.map(StackWalker.StackFrame::getDeclaringClass).filter(caller -> jdkModuleName(caller) != null)
						.map(Class::getName).orElse(null));
	}

	/**
	 * Skips the frames of this check at the top of a call stack.
	 *
	 * @param frames the stack, newest first
	 * @return the first other frame, or {@code null} if there is none
	 */
	@Nullable
	private static StackWalker.StackFrame nextFrameOutsideAres(@Nonnull Iterator<StackWalker.StackFrame> frames) {
		while (frames.hasNext()) {
			StackWalker.StackFrame frame = frames.next();
			if (!frame.getClassName().startsWith(ADVICE_PACKAGE)) {
				return frame;
			}
		}
		return null;
	}

	/**
	 * Names the JDK module of a class the JVM's own class loaders defined.
	 *
	 * @param type the class of a frame
	 * @return the module name, or {@code null} for a class outside the JDK
	 */
	@Nullable
	static String jdkModuleName(@Nonnull Class<?> type) {
		ClassLoader loader = type.getClassLoader();
		String moduleName = type.getModule().getName();
		boolean jdkLoader = loader == null || loader == ClassLoader.getPlatformClassLoader();
		return jdkLoader && moduleName != null && (moduleName.startsWith("java.") || moduleName.startsWith("jdk."))
				? moduleName
				: null;
	}

	/**
	 * Tells whether the JDK on Windows is handing one of its own shell-folder tasks
	 * to its COM thread, for a {@code FileSystemView} method Ares already checks as
	 * a file read, with only JDK code on the way. The thread check lets exactly
	 * that hand-off pass, because the student starts no thread of their own.
	 *
	 * @return {@code true} for such a hand-off
	 */
	static boolean isJdkShellFolderHandOffWithoutStudentCode() {
		return STACK_WALKER_WITH_CLASS_REFERENCE
				.walk(frames -> Boolean.valueOf(isJdkShellFolderHandOff(frames.iterator(), RUNNING_FEATURE_RELEASE)));
	}

	/**
	 * Reads a call stack, newest frame first, as that hand-off: JDK frames to
	 * {@code ComInvoker.invoke}, then {@code ShellFolder.invoke}, one audited
	 * {@code Win32ShellFolder2} method and JDK frames to a checked
	 * {@code FileSystemView} method. A frame before it that the JVM did not load
	 * itself means {@code false}.
	 *
	 * @param frames         the stack, newest first
	 * @param featureRelease the JDK's feature release
	 * @return {@code true} for exactly that shape
	 */
	static boolean isJdkShellFolderHandOff(@Nonnull Iterator<StackWalker.StackFrame> frames, int featureRelease) {
		if (!SHELL_FOLDER_AUDITED_FEATURE_RELEASES.contains(featureRelease)
				|| nextJvmFrameMatching(frames, frame -> isMethod(frame, SHELL_FOLDER_COM_INVOKER, "invoke")) == null) {
			return false;
		}
		StackWalker.StackFrame forwarder = nextJvmFrame(frames);
		if (forwarder == null || !isMethod(forwarder, SHELL_FOLDER, "invoke")) {
			return false;
		}
		StackWalker.StackFrame producer = nextJvmFrameMatching(frames,
				frame -> !isMethod(frame, SHELL_FOLDER, "invoke"));
		if (producer == null || !WIN32_SHELL_FOLDER.equals(producer.getClassName())
				|| !AUDITED_SHELL_FOLDER_PRODUCERS.contains(producer.getMethodName())) {
			return false;
		}
		return nextJvmFrameMatching(frames,
				JavaInstrumentationAdviceAbstractToolbox::isCheckedFileSystemViewEntry) != null;
	}

	/**
	 * Tells whether the JDK itself asks about a file while it answers a checked
	 * {@code FileSystemView} method, as Windows does for the desktop folder while
	 * listing a permitted one. The file the student named was checked on entry.
	 *
	 * @return {@code true} if only JDK code lies between that method and the
	 *         question
	 */
	static boolean isCheckedFileSystemViewAskingWithoutStudentCode() {
		return STACK_WALKER_WITH_CLASS_REFERENCE
				.walk(frames -> Boolean.valueOf(isCheckedFileSystemViewAsking(frames.iterator())));
	}

	/**
	 * Reads a call stack, newest frame first, as Ares' advice frames, the method
	 * asked about, then only frames the JVM loaded itself down to a checked
	 * {@code FileSystemView} method. The asked method is skipped so that a checked
	 * method never exempts its own check.
	 *
	 * @param frames the stack, newest first
	 * @return {@code true} for exactly that shape
	 */
	static boolean isCheckedFileSystemViewAsking(@Nonnull Iterator<StackWalker.StackFrame> frames) {
		StackWalker.StackFrame asked = nextJvmFrameMatching(frames,
				frame -> !frame.getClassName().startsWith(ADVICE_PACKAGE));
		return asked != null && nextJvmFrameMatching(frames,
				JavaInstrumentationAdviceAbstractToolbox::isCheckedFileSystemViewEntry) != null;
	}

	/**
	 * Tells whether a frame runs one of {@link #CHECKED_FILE_SYSTEM_VIEW_ENTRIES}.
	 *
	 * @param frame the frame
	 * @return {@code true} for such a method of {@link #FILE_SYSTEM_VIEW} or
	 *         {@link #WINDOWS_FILE_SYSTEM_VIEW}
	 */
	private static boolean isCheckedFileSystemViewEntry(@Nonnull StackWalker.StackFrame frame) {
		return (FILE_SYSTEM_VIEW.equals(frame.getClassName()) || WINDOWS_FILE_SYSTEM_VIEW.equals(frame.getClassName()))
				&& CHECKED_FILE_SYSTEM_VIEW_ENTRIES.contains(frame.getMethodName());
	}

	/**
	 * Takes the next frame of a call stack if the JVM itself loaded its class.
	 *
	 * @param frames the rest of the call stack
	 * @return that frame, or {@code null} at the end of the stack or for a frame of
	 *         any other class loader
	 */
	@Nullable
	private static StackWalker.StackFrame nextJvmFrame(@Nonnull Iterator<StackWalker.StackFrame> frames) {
		if (!frames.hasNext()) {
			return null;
		}
		StackWalker.StackFrame frame = frames.next();
		return frame.getDeclaringClass().getClassLoader() == null ? frame : null;
	}

	/**
	 * Takes frames loaded by the JVM itself until one is wanted.
	 *
	 * @param frames the rest of the call stack
	 * @param wanted the frame to stop at
	 * @return the wanted frame, or {@code null} if the stack ends or a frame of
	 *         another class loader comes first
	 */
	@Nullable
	private static StackWalker.StackFrame nextJvmFrameMatching(@Nonnull Iterator<StackWalker.StackFrame> frames,
			@Nonnull Predicate<StackWalker.StackFrame> wanted) {
		StackWalker.StackFrame frame = nextJvmFrame(frames);
		while (frame != null && !wanted.test(frame)) {
			frame = nextJvmFrame(frames);
		}
		return frame;
	}

	/**
	 * Tells whether a frame runs a given method of a given class.
	 *
	 * @param frame      the frame
	 * @param className  the class, by its binary name
	 * @param methodName the method
	 * @return {@code true} for exactly that method
	 */
	static boolean isMethod(@Nonnull StackWalker.StackFrame frame, @Nonnull String className,
			@Nonnull String methodName) {
		return className.equals(frame.getClassName()) && methodName.equals(frame.getMethodName());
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
	 * Returns whether the current call is Byte Buddy resolving bytecode for a class
	 * it transforms, through {@code ClassLoader.getResourceAsStream}. Refusing that
	 * lookup aborts the transformer. It counts only if every frame between the call
	 * and the transformer is the JDK, Byte Buddy or the Ares agent, so a student
	 * class loader or URL handler in between keeps the call checked.
	 *
	 * @return {@code true} for such a lookup
	 */
	static boolean isByteBuddyTransformationInProgress() {
		return STACK_WALKER_WITH_CLASS_REFERENCE.walk(frames -> {
			Iterator<StackWalker.StackFrame> iterator = frames.iterator();
			while (iterator.hasNext()) {
				Class<?> declaringClass = iterator.next().getDeclaringClass();
				if (declaringClass.getName().startsWith(BYTE_BUDDY_EXECUTING_TRANSFORMER)) {
					return isOnSystemClassLoader(declaringClass);
				}
				if (!isTrustedTransformationFrame(declaringClass)) {
					return Boolean.FALSE;
				}
			}
			return Boolean.FALSE;
		});
	}

	/**
	 * Whether a class may stand between a checked call and the Byte Buddy
	 * transformer: a JDK class, or a Byte Buddy or Ares agent class of the system
	 * class loader.
	 *
	 * @param declaringClass the class of the frame
	 * @return {@code true} if it may
	 */
	private static boolean isTrustedTransformationFrame(@Nonnull Class<?> declaringClass) {
		ClassLoader loader = declaringClass.getClassLoader();
		String className = declaringClass.getName();
		return loader == null || loader == ClassLoader.getPlatformClassLoader()
				|| isOnSystemClassLoader(declaringClass) && (className.startsWith("net.bytebuddy.")
						|| className.startsWith("de.tum.cit.ase.ares.api.aop.java.instrumentation."));
	}

	/**
	 * Whether a class was loaded by the system class loader, not by a loader the
	 * supervised code created.
	 *
	 * @param declaringClass the class
	 * @return {@code true} if the system class loader loaded it
	 */
	private static boolean isOnSystemClassLoader(@Nonnull Class<?> declaringClass) {
		return declaringClass.getClassLoader() == ClassLoader.getSystemClassLoader();
	}

	/**
	 * Returns true when {@code className} is one of Ares' trusted setup utilities
	 * that legitimately read framework support files during structural and
	 * architecture test setup.
	 */
	private static boolean isTrustedSetupUtility(@Nonnull String className) {
		return "de.tum.cit.ase.ares.api.util.ProjectSourcesFinder".equals(className)
				|| "de.tum.cit.ase.ares.api.structural.testutils.ClassNameScanner".equals(className)
				|| "de.tum.cit.ase.ares.api.util.FileTools".equals(className)
				|| "de.tum.cit.ase.ares.api.architecture.java.wala.CustomCallgraphBuilder".equals(className);
	}
	// </editor-fold>

	// <editor-fold desc="Callstack criteria methods">

	/**
	 * Finds the first student frame on the call stack that is not an allowed class,
	 * skipping the frames in {@link #IGNORE_CALLSTACK}. Nothing is checked on a
	 * thread {@link #isUncheckedOutsideASupervisedTest} lets pass.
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
	 * method the agent added for it. A refusal names that one if nothing else of
	 * the student's code is on the call stack.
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
	 * {@link #findFirstMethodOutsideOfRestrictedPackage} does. A message names
	 * other frames if AspectJ made the ones found.
	 *
	 * @return {@code null} if no frame is refused, otherwise the student method to
	 *         name, the caller to check and the caller to name, where a caller is
	 *         {@code null} if there is none
	 */
	@Nullable
	private static String[] inspectCallstackOnce(String restrictedPackage, String[] allowedPackages,
			String[] allowedClasses) {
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
				if (violation == null && inRestricted && !isAllowListed(className, allowedPackages, allowedClasses)) {
					if (inReference) {
						violationInReference = className + "." + methodHoldingReference(frame.getMethodName());
					} else {
						violation = className + "." + frame.getMethodName();
						shownViolation = violation;
					}
				}
				if (violation != null && shownCaller != null) {
					break;
				}
			}
			return violation == null && violationInReference == null ? null
					: new String[] { violation == null ? violationInReference : shownViolation, callerAbove,
							shownCaller };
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

	/**
	 * Tells whether the policy exempts a class of the restricted package. The
	 * classes may be missing while the settings of a test are only partly written;
	 * then nothing is exempt, as with an empty list.
	 *
	 * @param className       the class
	 * @param allowedPackages the exempt packages, or {@code null}
	 * @param allowedClasses  the exempt classes, or {@code null}
	 * @return {@code true} for an exempt class
	 */
	private static boolean isAllowListed(@Nonnull String className, @Nullable String[] allowedPackages,
			@Nullable String[] allowedClasses) {
		return startsWithAny(className, allowedPackages)
				|| allowedClasses != null && Arrays.asList(allowedClasses).contains(className);
	}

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
	 * Per-thread re-entrancy guard for the instrumentation advice. The advice's own
	 * body performs file-system work (reading settings, localisation bundles,
	 * building messages) and walks the stack, which can lazily load JDK classes
	 * such as {@code sun.nio.fs.UnixException}. Loading those classes re-enters the
	 * file-system advice on the same thread; without a guard that re-entry runs the
	 * full check again while the class is still being defined, producing a
	 * {@link ClassCircularityError}. {@link #enterAdvice()} returns {@code false}
	 * when the advice is already executing on this thread so the nested invocation
	 * returns immediately; the outermost invocation always clears the flag in a
	 * {@code finally} via {@link #exitAdvice()}. Skipping nested invocations is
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
	static boolean enterAdvice() {
		if (Boolean.TRUE.equals(ADVICE_IN_PROGRESS.get())) {
			return false;
		}
		ADVICE_IN_PROGRESS.set(Boolean.TRUE);
		return true;
	}

	/**
	 * Clears the per-thread advice re-entrancy flag. Must be called from a
	 * {@code finally} block paired with a {@link #enterAdvice()} that returned
	 * {@code true}.
	 */
	static void exitAdvice() {
		ADVICE_IN_PROGRESS.set(Boolean.FALSE);
	}

	/**
	 * Verifies that {@code value} originates from the JDK before the advice invokes
	 * any overridable method on it. The check is loader-based: a class loaded by
	 * the bootstrap or platform class loader can only be a JDK class, and
	 * {@link Class#getClassLoader()} is {@code final} and cannot be spoofed, so
	 * this is a reliable trust check. It therefore also trusts legitimate JDK
	 * subclasses, which an exact-class comparison would wrongly reject.
	 * <p>
	 * The advice runs inside the re-entrancy guard ({@link #enterAdvice()}); if it
	 * invoked an overridable method (e.g. {@code toString()}, {@code intValue()})
	 * on an attacker-supplied subclass, that student code would execute while the
	 * guard is active and any forbidden operation it performs would be silently
	 * skipped. To keep that impossible, a value from any other class loader is
	 * treated as a violation (fail-closed) and blocked, because Ares cannot inspect
	 * it without running untrusted code.
	 *
	 * @param value the attacker-controlled argument about to be inspected
	 */
	static void requireTrustedRuntimeType(@Nonnull Object value) {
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
	static final String UNINSPECTABLE = "uninspectable";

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
			String callerAboveRestrictedPackage = null;
			Iterator<StackWalker.StackFrame> iterator = frames.iterator();
			while (callerAboveRestrictedPackage == null && iterator.hasNext()) {
				StackWalker.StackFrame frame = iterator.next();
				String className = frame.getClassName();
				boolean ignorable = false;
				for (String ignore : IGNORE_CALLSTACK) {
					if (className.startsWith(ignore)) {
						ignorable = true;
						break;
					}
				}
				if (!ignorable) {
					if (restrictedSeen) {
						callerAboveRestrictedPackage = className + "." + frame.getMethodName();
					} else if (className.startsWith(restrictedPackage)
							&& !className.startsWith("de.tum.cit.ase.ares.api.aop.java.instrumentation")) {
						restrictedSeen = true;
					}
				}
			}
			return callerAboveRestrictedPackage;
		});
	}
	// </editor-fold>

	// <editor-fold desc="Field index lookup (Instrumentation-only)">

	/**
	 * Orders fields by name, the order the file and command advice read a
	 * receiver's fields in.
	 */
	@Nonnull
	private static final Comparator<Field> FIELD_NAME_ORDER = Comparator.comparing(Field::getName);

	/**
	 * Lists the fields a class declares, sorted by name.
	 * <p>
	 * Java lists declared fields in no fixed order, but a field kept by its place
	 * (see {@link #findFieldIndex}) must be at the same place on every call. The
	 * file and command advice read a receiver's fields through this.
	 *
	 * @param type the class whose own fields are listed
	 * @return its declared fields, sorted by name
	 */
	@Nonnull
	public static Field[] declaredFieldsInNameOrder(@Nonnull Class<?> type) {
		Field[] fields = type.getDeclaredFields();
		Arrays.sort(fields, FIELD_NAME_ORDER);
		return fields;
	}

	/**
	 * Gives the place of a named field among the declared fields sorted by name,
	 * the order the advice reads them in. Looking the place up by name avoids fixed
	 * numbers that shift across JDK versions.
	 *
	 * @param clazz     the class
	 * @param fieldName the field's name
	 * @return its place, counting from zero
	 * @throws SecurityException if no field has that name
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	static int findFieldIndex(@Nonnull Class<?> clazz, @Nonnull String fieldName) {
		Field[] fields = declaredFieldsInNameOrder(clazz);
		for (int i = 0; i < fields.length; i++) {
			if (fieldName.equals(fields[i].getName())) {
				return i;
			}
		}
		throw new SecurityException(localize("security.instrumentation.field.not.found", fieldName, clazz.getName()));
	}
	// </editor-fold>

	// <editor-fold desc="Read a field of a JDK object">

	/**
	 * Reads one field of a JDK object without running any of its code: by
	 * reflection, or through {@code sun.misc.Unsafe} where the module system
	 * refuses reflection. Only an object of exactly the named class, defined by the
	 * JVM's own class loader, is read, so a subclass the supervised code wrote
	 * never is.
	 *
	 * @param owner     the object
	 * @param className the exact binary name of its class
	 * @param fieldName a field that class declares
	 * @return the value, or {@code null} for another class or an unreadable field
	 */
	@Nullable
	static Object readFieldOfExactJdkClass(@Nullable Object owner, @Nonnull String className,
			@Nonnull String fieldName) {
		if (owner == null || owner.getClass().getClassLoader() != null
				|| !className.equals(owner.getClass().getName())) {
			return null;
		}
		Field field;
		try {
			field = owner.getClass().getDeclaredField(fieldName);
		} catch (NoSuchFieldException e) {
			return null;
		}
		try {
			field.setAccessible(true);
			return field.get(owner);
		} catch (IllegalAccessException | InaccessibleObjectException | SecurityException e) {
			return readFieldThroughUnsafe(owner, field);
		}
	}

	/**
	 * Reads a field through {@code sun.misc.Unsafe}, for a JDK field the module
	 * system keeps closed to reflection. It can only read an object: a number read
	 * as one would crash the JVM.
	 *
	 * @param owner the object
	 * @param field the field
	 * @return the value, or {@code null} for a primitive field or if {@code Unsafe}
	 *         cannot read it either
	 */
	@Nullable
	private static Object readFieldThroughUnsafe(@Nonnull Object owner, @Nonnull Field field) {
		if (field.getType().isPrimitive()) {
			return null;
		}
		try {
			Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
			Field theUnsafe = unsafeClass.getDeclaredField("theUnsafe");
			theUnsafe.setAccessible(true);
			Object unsafe = theUnsafe.get(null);
			Object offset = unsafeClass.getMethod("objectFieldOffset", Field.class).invoke(unsafe, field);
			return unsafeClass.getMethod("getObject", Object.class, long.class).invoke(unsafe, owner, offset);
		} catch (ReflectiveOperationException | InaccessibleObjectException | SecurityException e) {
			return null;
		}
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
				throw new SecurityException(localize("security.instrumentation.ignore.values.index.invalid",
						ignoreVariables.getIndex(), newVariables.size()));
			}
			@Nonnull
			Object toKeep = newVariables.get(ignoreVariables.getIndex());
			newVariables.clear();
			newVariables.add(toKeep);
			break;
		case "NONE_EXCEPT":
			if (ignoreVariables.getIndex() < 0 || ignoreVariables.getIndex() >= newVariables.size()) {
				throw new SecurityException(localize("security.instrumentation.ignore.values.index.invalid",
						ignoreVariables.getIndex(), newVariables.size()));
			}
			newVariables.remove(ignoreVariables.getIndex());
			break;
		default:
			throw new IllegalArgumentException(localize("aop.ignore.unknown.type", ignoreVariables.getType()));
		}
		return newVariables.toArray();
	}
	// </editor-fold>
}
