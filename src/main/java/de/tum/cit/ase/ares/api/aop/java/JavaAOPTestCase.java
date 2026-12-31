package de.tum.cit.ase.ares.api.aop.java;

//<editor-fold desc="Imports">

import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.IllegalFormatException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.aop.AOPTestCase;
import de.tum.cit.ase.ares.api.aop.commandSystem.java.JavaCommandSystemExtractor;
import de.tum.cit.ase.ares.api.aop.fileSystem.java.JavaFileSystemExtractor;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceAbstractToolbox;
import de.tum.cit.ase.ares.api.aop.java.javaAOPTestCaseToolbox.JavaAOPAdviceSettingTriple;
import de.tum.cit.ase.ares.api.aop.java.javaAOPTestCaseToolbox.JavaAOPTestCaseToolbox;
import de.tum.cit.ase.ares.api.aop.networkSystem.java.JavaNetworkSystemExtractor;
import de.tum.cit.ase.ares.api.aop.threadSystem.java.JavaThreadSystemExtractor;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ClassPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.CommandPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkConnectionPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkListenerPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ThreadPermission;
//</editor-fold>

/**
 * Configures Java instrumentation based on a security policy. Implements the
 * AOPTestCase interface for managing aspect configurations.
 */
public class JavaAOPTestCase extends AOPTestCase {

	// <editor-fold desc="Attributes">

	/**
	 * The supplier for the resource accesses permitted as defined in the security
	 * policy.
	 */
	@Nonnull
	private final Supplier<List<?>> resourceAccessSupplier;

	/**
	 * The list of allowed classes in the restricted package.
	 */
	@Nonnull
	private final Set<ClassPermission> allowedClasses;
	// </editor-fold>

	// <editor-fold desc="Constructor">

	/**
	 * Initializes the configuration with the given support type and resource
	 * accesses.
	 *
	 * @param javaTestCaseSupported  the type of security test case being supported,
	 *                               must not be null.
	 * @param resourceAccessSupplier the resource accesses permitted as defined in
	 *                               the security policy, must not be null.
	 */
	public JavaAOPTestCase(@Nonnull JavaAOPTestCaseSupported javaTestCaseSupported,
			@Nonnull Supplier<List<?>> resourceAccessSupplier, @Nonnull Set<ClassPermission> allowedClasses) {
		super(javaTestCaseSupported, new JavaFileSystemExtractor(resourceAccessSupplier),
				new JavaNetworkSystemExtractor(resourceAccessSupplier),
				new JavaCommandSystemExtractor(resourceAccessSupplier),
				new JavaThreadSystemExtractor(resourceAccessSupplier));
		this.resourceAccessSupplier = resourceAccessSupplier;
		this.allowedClasses = allowedClasses;
	}
	// </editor-fold>

	// <editor-fold desc="Getter">

	@Nonnull
	public Supplier<List<?>> getResourceAccessSupplier() {
		return resourceAccessSupplier;
	}

	@Nonnull
	public Set<ClassPermission> getAllowedClasses() {
		return allowedClasses;
	}
	// </editor-fold>

	// <editor-fold desc="Tool methods">

	/**
	 * Generates a formatted advice setting string with its corresponding values.
	 * <p>
	 * This method creates a static field in a Java aspect configuration file based
	 * on the specified data type, advice setting name, and its corresponding value.
	 * Supports multiple data types like String, String[], String[][], and int[].
	 * </p>
	 *
	 * @param dataType      the data type of the advice setting (e.g., "String",
	 *                      "String[]"), must not be null.
	 * @param adviceSetting the name of the advice setting to generate, must not be
	 *                      null.
	 * @param value         the value to be assigned to the advice setting, can be
	 *                      null.
	 * @return a formatted string representing the advice setting definition.
	 * @throws SecurityException if the value does not match the expected data type
	 *                           or formatting errors occur.
	 */
	@Nonnull
	private static String generateAdviceSettingValue(@Nonnull String dataType, @Nonnull String adviceSetting,
			@Nullable Object value) {
		try {
			if (value == null) {
				return String.format("private static %s %s = null;%n", dataType, adviceSetting);
			}
			return switch (dataType) {
			case "String" -> JavaAOPTestCaseToolbox.getStringAssignment(adviceSetting, value);
			case "String[]" -> JavaAOPTestCaseToolbox.getStringOneDArrayAssignment(adviceSetting, value);
			case "String[][]" -> JavaAOPTestCaseToolbox.getStringTwoDArrayAssignment(adviceSetting, value);
			case "int", "Integer" -> JavaAOPTestCaseToolbox.getIntegerAssignment(adviceSetting, value);
			case "int[]", "Integer[]" -> JavaAOPTestCaseToolbox.getIntegerOneDArrayAssignment(adviceSetting, value);
			case "int[][]", "Integer[][]" -> JavaAOPTestCaseToolbox.getIntegerTwoDArrayAssignment(adviceSetting, value);
			default -> throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.advice.settings.data.type.unknown", value, dataType, adviceSetting));
			};
		} catch (IllegalFormatException e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.advice.invalid.format", value, dataType, adviceSetting));
		}
	}

	/**
	 * Generates a formatted advice setting string with its corresponding values.
	 * <p>
	 * This method creates a static field in a Java aspect configuration file based
	 * on the specified data type, advice setting name, and its corresponding value.
	 * Supports multiple data types like String, String[], String[][], and int[].
	 * </p>
	 *
	 * @param adviceSettingTriple the advice setting triple to generate, must not be
	 *                            null.
	 * @return a formatted string representing the advice setting definition.
	 * @throws SecurityException if the value does not match the expected data type
	 *                           or formatting errors occur.
	 */
	@Nonnull
	private static String generateAdviceSettingValue(@Nonnull JavaAOPAdviceSettingTriple adviceSettingTriple) {
		return generateAdviceSettingValue(adviceSettingTriple.dataTyp(), adviceSettingTriple.adviceSetting(),
				adviceSettingTriple.value());
	}

	/**
	 * The settings that list file permission paths. Every value written to one of
	 * them is pinned to its real place, so no caller can install a path the checks
	 * would compare in another spelling.
	 */
	private static final Set<String> PATH_LIST_SETTINGS = Set.of("pathsAllowedToBeRead", "pathsAllowedToBeOverwritten",
			"pathsAllowedToBeCreated", "pathsAllowedToBeExecuted", "pathsAllowedToBeDeleted");

	/**
	 * The file permission lists whose named symbolic links may themselves be
	 * removed or replaced, mapped to the setting that keeps those links with the
	 * list, see {@link JavaAOPTestCaseSettings#linkEntriesOf}.
	 */
	private static final Map<String, String> LINK_ENTRY_SETTINGS = Map.of("pathsAllowedToBeOverwritten",
			"linkEntriesAllowedToBeOverwritten", "pathsAllowedToBeCreated", "linkEntriesAllowedToBeCreated",
			"pathsAllowedToBeDeleted", "linkEntriesAllowedToBeDeleted");

	/**
	 * Pins a file permission list to the real places its paths name, once per run,
	 * so a link made later cannot move a permission and a short or linked spelling
	 * of a folder still matches. Any other setting is returned unchanged.
	 *
	 * @param adviceSetting the setting name
	 * @param value         the value to store
	 * @return the value to store, pinned if it is a file permission list
	 */
	@Nullable
	private static Object pinnedIfAPathList(@Nonnull String adviceSetting, @Nullable Object value) {
		return PATH_LIST_SETTINGS.contains(adviceSetting) && value instanceof String[] paths
				? JavaAOPTestCaseSettings.pinnedPaths(paths)
				: value;
	}

	/**
	 * Stores one advice setting in the boot copy of the settings and in the copy of
	 * the current thread's class loader. A file permission list is pinned to its
	 * real places first, and the links an overwrite, create or delete list names
	 * are stored after it, together with that very list.
	 *
	 * @param adviceSetting    the setting name
	 * @param value            the value, possibly null
	 * @param architectureMode the architecture mode
	 * @param aopMode          the AOP mode
	 * @throws SecurityException if the setting cannot be stored
	 */
	public static void setJavaAdviceSettingValue(@Nonnull String adviceSetting, @Nullable Object value,
			@Nonnull String architectureMode, @Nonnull String aopMode) {
		try {
			// JavaAOPTestCaseSettings exists as TWO separate classes at runtime:
			// - one loaded by the BOOTSTRAP classloader (read by Byte Buddy /
			// Instrumentation
			// advice, since JDK-rewritten classes can only see bootstrap-loaded classes)
			// - one loaded by the APPLICATION classloader (read by AspectJ aspects, which
			// resolve their own classes through the same loader that loaded the aspect)
			// Each AOP mode reads its own copy. To keep both modes coherent, the central
			// writer
			// updates BOTH copies for every configuration change. Resolution order is
			// bootstrap
			// first, then application; either may be absent in a given mode (e.g.
			// application
			// loader has no JavaAOPTestCaseSettings if Byte Buddy didn't inject the class),
			// and
			// missing copies are silently skipped.
			@Nullable
			String[] links = LINK_ENTRY_SETTINGS.containsKey(adviceSetting) && value instanceof String[] paths
					? JavaAOPTestCaseSettings.linkEntries(paths)
					: null;
			Object stored = pinnedIfAPathList(adviceSetting, value);
			setSettingFieldOnLoader(adviceSetting, stored, null);
			setSettingFieldOnLoader(adviceSetting, stored, Thread.currentThread().getContextClassLoader());
			storeLinkEntries(adviceSetting, stored, links);
			return;
		} catch (LinkageError e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.creation.advice.linkage.exception", adviceSetting), e);
		} catch (ClassNotFoundException e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.creation.advice.class.not.found.exception", adviceSetting), e);
		} catch (NoSuchFieldException e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.creation.advice.no.such.field.exception", adviceSetting), e);
		} catch (NullPointerException e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.creation.advice.null.pointer.exception", adviceSetting), e);
		} catch (IllegalAccessException e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.creation.advice.illegal.access.exception", adviceSetting), e);
		} catch (IllegalArgumentException e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.creation.advice.illegal.argument.exception", adviceSetting, value), e);
		} catch (InaccessibleObjectException e) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.creation.advice.inaccessible.object.exception", adviceSetting), e);
		}
	}

	/**
	 * Begins a supervised phase in the boot copy of the settings and in the copy of
	 * the current thread's class loader, see
	 * {@link JavaAOPTestCaseSettings#openPhase}. A missing copy is skipped.
	 *
	 * @throws SecurityException if a copy cannot begin it
	 */
	public static void openPhase() {
		openPhaseOnLoader(null);
		openPhaseOnLoader(Thread.currentThread().getContextClassLoader());
	}

	/**
	 * Begins a supervised phase in one copy of the settings.
	 *
	 * @param loader the class loader of the copy, {@code null} for the boot one
	 * @throws SecurityException if the copy cannot begin it
	 */
	private static void openPhaseOnLoader(@Nullable ClassLoader loader) {
		Class<?> settings;
		try {
			settings = Class.forName("de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings", true, loader);
		} catch (@SuppressWarnings("unused") ClassNotFoundException missing) {
			return;
		}
		try {
			settings.getMethod("openPhase").invoke(null);
		} catch (ReflectiveOperationException failure) {
			throw new SecurityException(
					JavaInstrumentationAdviceAbstractToolbox.localize("security.settings.error.within.method"),
					failure);
		}
	}

	/**
	 * Stores the links a permission list names, together with that very list, in
	 * both copies of the settings, after the list itself.
	 *
	 * @param adviceSetting the setting name of the list
	 * @param stored        the list as stored
	 * @param links         the links it names, or {@code null}
	 * @throws ClassNotFoundException if a settings copy cannot be loaded
	 * @throws NoSuchFieldException   if a settings copy lacks the field
	 * @throws IllegalAccessException if the field cannot be written
	 */
	private static void storeLinkEntries(@Nonnull String adviceSetting, @Nullable Object stored,
			@Nullable String[] links) throws ClassNotFoundException, NoSuchFieldException, IllegalAccessException {
		@Nullable
		String setting = LINK_ENTRY_SETTINGS.get(adviceSetting);
		if (setting == null) {
			return;
		}
		@Nullable
		Object[] entries = stored instanceof String[] pinned ? JavaAOPTestCaseSettings.linkEntriesOf(pinned, links)
				: null;
		setSettingFieldOnLoader(setting, entries, null);
		setSettingFieldOnLoader(setting, entries, Thread.currentThread().getContextClassLoader());
	}

	/**
	 * Sets a single static field of JavaAOPTestCaseSettings as resolved by the
	 * given classloader.
	 * <p>
	 * Updates exactly the copy of JavaAOPTestCaseSettings reachable from
	 * {@code loader}. When {@code loader} is {@code null}, the bootstrap
	 * classloader's copy is targeted (read by Byte Buddy / Instrumentation advice).
	 * When {@code loader} is the application classloader, the AspectJ-visible copy
	 * is targeted. If the requested copy does not exist in this loader (e.g.
	 * AspectJ-only run with no Byte Buddy injection, or vice versa) the call
	 * silently returns rather than failing. Once the run is abandoned, no setting
	 * changes any more.
	 *
	 * @param adviceSetting field name to update
	 * @param value         new value (may be null)
	 * @param loader        the classloader that should resolve
	 *                      JavaAOPTestCaseSettings; null = bootstrap
	 */
	private static void setSettingFieldOnLoader(@Nonnull String adviceSetting, @Nullable Object value,
			@Nullable ClassLoader loader) throws ClassNotFoundException, NoSuchFieldException, IllegalAccessException {
		Class<?> adviceSettingsClass;
		try {
			adviceSettingsClass = Class.forName("de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings", true,
					loader);
		} catch (ClassNotFoundException missing) {
			// This loader does not see JavaAOPTestCaseSettings — that AOP mode is inactive
			// in
			// the current run, so there is nothing to update. Bail out silently.
			return;
		}
		Field field = adviceSettingsClass.getDeclaredField(adviceSetting);
		field.setAccessible(true);
		Field abandoned = adviceSettingsClass.getDeclaredField("supervisionAbandoned");
		abandoned.setAccessible(true);
		// I-032 (scoped): synchronise each individual field write on the same lock
		// JavaAOPTestCaseSettings.reset() now uses, so a reset() cannot interleave
		// with a concurrent settings write. This is a bootstrap-classloader-safe way
		// to reach the lock: JavaAOPTestCaseSettings.getSettingsLock() is called on
		// the SAME resolved class (whichever loader owns it), not the caller's own
		// static import, so this still works when this write targets the bootstrap
		// loader's copy from application code. See JavaAOPTestCaseSettings.reset()'s
		// Javadoc for why this does not by itself make a multi-field settings batch
		// atomic from a reader's perspective (a larger, deferred follow-up).
		try {
			Method getSettingsLock = adviceSettingsClass.getDeclaredMethod("getSettingsLock");
			Object lock = getSettingsLock.invoke(null);
			synchronized (lock) {
				if (!abandoned.getBoolean(null)) {
					field.set(null, value);
				}
			}
		} catch (NoSuchMethodException | InvocationTargetException reflectionFailure) {
			throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
					.localize("security.creation.advice.settings.lock.exception", adviceSetting), reflectionFailure);
		} finally {
			field.setAccessible(false);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Write security test case methods">

	/**
	 * Writes the settings of this test case's own permission domain, the same ones
	 * {@link #executeAOPTestCase} sets. The AOP mode, the supervised package and
	 * the exemptions belong to the whole settings file, which
	 * {@link #writeAOPTestCaseFile} writes, so they are not written here.
	 *
	 * @param architectureMode the architecture mode, not needed for writing
	 * @param aopMode          the AOP mode, not needed for writing
	 * @return this test case's settings as Java source
	 */
	@Override
	@Nonnull
	public String writeAOPTestCase(@Nonnull String architectureMode, @Nonnull String aopMode) {
		Objects.requireNonNull(architectureMode, "architectureMode must not be null");
		Objects.requireNonNull(aopMode, "aopMode must not be null");
		List<?> permissions = resourceAccessSupplier.get();
		Stream<JavaAOPAdviceSettingTriple> settings = switch ((JavaAOPTestCaseSupported) aopTestCaseSupported) {
		case FILESYSTEM_INTERACTION -> fileSettings(permissions.stream().map(FilePermission.class::cast).toList());
		case NETWORK_CONNECTION -> Stream.concat(
				networkSettings(JavaNetworkSystemExtractor.entriesOf(permissions, NetworkPermission.class)),
				versionTwoSettings(JavaNetworkSystemExtractor.entriesOf(permissions, NetworkConnectionPermission.class),
						JavaNetworkSystemExtractor.entriesOf(permissions, NetworkListenerPermission.class)));
		case COMMAND_EXECUTION -> commandSettings(permissions.stream().map(CommandPermission.class::cast).toList());
		case THREAD_CREATION -> threadSettings(permissions.stream().map(ThreadPermission.class::cast).toList());
		default -> throw new SecurityException(
				Messages.localized("security.aop.testcase.unsupported", aopTestCaseSupported));
		};
		StringBuilder content = new StringBuilder();
		settings.map(JavaAOPTestCase::generateAdviceSettingValue).forEach(content::append);
		return content.toString();
	}
	// </editor-fold>

	// <editor-fold desc="Write security test case file methods">

	/**
	 * Writes the settings file without exempted packages, as the signature released
	 * before packages became a setting of their own.
	 *
	 * @param aopMode              the AOP mode
	 * @param restrictedPackage    supervised package
	 * @param allowedListedClasses exempted classes
	 * @param filePermissions      file rules
	 * @param networkPermissions   network rules
	 * @param commandPermissions   command rules
	 * @param threadPermissions    thread rules
	 * @return the content
	 */
	@Nonnull
	public static String writeAOPTestCaseFile(@Nonnull String aopMode, @Nonnull String restrictedPackage,
			@Nonnull List<String> allowedListedClasses, @Nonnull List<FilePermission> filePermissions,
			@Nonnull List<NetworkPermission> networkPermissions, @Nonnull List<CommandPermission> commandPermissions,
			@Nonnull List<ThreadPermission> threadPermissions) {
		return writeAOPTestCaseFile(aopMode, restrictedPackage, List.of(), allowedListedClasses, filePermissions,
				networkPermissions, commandPermissions, threadPermissions);
	}

	/**
	 * Writes the settings file, enabling settings last, so a read during
	 * initialisation finds the policy off.
	 *
	 * @param aopMode               the AOP mode
	 * @param restrictedPackage     supervised package
	 * @param allowedListedPackages exempted packages
	 * @param allowedListedClasses  exempted classes
	 * @param filePermissions       file rules
	 * @param networkPermissions    network rules
	 * @param commandPermissions    command rules
	 * @param threadPermissions     thread rules
	 * @return the content
	 */
	@Nonnull
	public static String writeAOPTestCaseFile(@Nonnull String aopMode, @Nonnull String restrictedPackage,
			@Nonnull List<String> allowedListedPackages, @Nonnull List<String> allowedListedClasses,
			@Nonnull List<FilePermission> filePermissions, @Nonnull List<NetworkPermission> networkPermissions,
			@Nonnull List<CommandPermission> commandPermissions, @Nonnull List<ThreadPermission> threadPermissions) {
		return writeAOPTestCaseFile(aopMode, restrictedPackage, allowedListedPackages, allowedListedClasses,
				filePermissions, networkPermissions, commandPermissions, threadPermissions, List.of(), List.of());
	}

	/**
	 * Writes the settings file with the network rules of both policy versions.
	 *
	 * @param aopMode               the AOP mode
	 * @param restrictedPackage     supervised package
	 * @param allowedListedPackages exempted packages
	 * @param allowedListedClasses  exempted classes
	 * @param filePermissions       file rules
	 * @param networkPermissions    network rules of version 1
	 * @param commandPermissions    command rules
	 * @param threadPermissions     thread rules
	 * @param connectionTargets     computers to connect to, version 2
	 * @param listeners             ports to wait on, version 2
	 * @return the content
	 */
	@Nonnull
	public static String writeAOPTestCaseFile(@Nonnull String aopMode, @Nonnull String restrictedPackage,
			@Nonnull List<String> allowedListedPackages, @Nonnull List<String> allowedListedClasses,
			@Nonnull List<FilePermission> filePermissions, @Nonnull List<NetworkPermission> networkPermissions,
			@Nonnull List<CommandPermission> commandPermissions, @Nonnull List<ThreadPermission> threadPermissions,
			@Nonnull List<NetworkConnectionPermission> connectionTargets,
			@Nonnull List<NetworkListenerPermission> listeners) {
		@Nonnull
		StringBuilder fileContentBuilder = new StringBuilder();
		Stream.of(
				Stream.of(new JavaAOPAdviceSettingTriple("String[]", " allowedListedPackages", allowedListedPackages),
						new JavaAOPAdviceSettingTriple("String[]", " allowedListedClasses", allowedListedClasses)),
				fileSettings(filePermissions), networkSettings(networkPermissions),
				versionTwoSettings(connectionTargets, listeners), commandSettings(commandPermissions),
				threadSettings(threadPermissions),
				Stream.of(new JavaAOPAdviceSettingTriple("String", " aopMode", aopMode),
						new JavaAOPAdviceSettingTriple("String", " restrictedPackage", restrictedPackage)))
				.flatMap(settings -> settings).map(JavaAOPTestCase::generateAdviceSettingValue)
				.forEach(fileContentBuilder::append);
		return fileContentBuilder.toString();
	}

	/**
	 * Returns the file settings for the given file permissions.
	 *
	 * @param filePermissions the file rules
	 * @return the settings for reading, overwriting, creating, executing and
	 *         deleting
	 */
	@Nonnull
	private static Stream<JavaAOPAdviceSettingTriple> fileSettings(@Nonnull List<FilePermission> filePermissions) {
		return Stream.of(
				new JavaAOPAdviceSettingTriple("String[]", " pathsAllowedToBeRead",
						JavaFileSystemExtractor.extractPaths(filePermissions, FilePermission::readAllFiles)),
				new JavaAOPAdviceSettingTriple("String[]", " pathsAllowedToBeOverwritten",
						JavaFileSystemExtractor.extractPaths(filePermissions, FilePermission::overwriteAllFiles)),
				new JavaAOPAdviceSettingTriple("String[]", " pathsAllowedToBeCreated",
						JavaFileSystemExtractor.extractPaths(filePermissions, FilePermission::createAllFiles)),
				new JavaAOPAdviceSettingTriple("String[]", " pathsAllowedToBeExecuted",
						JavaFileSystemExtractor.extractPaths(filePermissions, FilePermission::executeAllFiles)),
				new JavaAOPAdviceSettingTriple("String[]", " pathsAllowedToBeDeleted",
						JavaFileSystemExtractor.extractPaths(filePermissions, FilePermission::deleteAllFiles)));
	}

	/**
	 * Returns the network settings for the given network permissions.
	 *
	 * @param networkPermissions the network rules
	 * @return the host and port settings for connecting, sending and receiving
	 */
	@Nonnull
	private static Stream<JavaAOPAdviceSettingTriple> networkSettings(
			@Nonnull List<NetworkPermission> networkPermissions) {
		return Stream.of(
				new JavaAOPAdviceSettingTriple("String[]", " hostsAllowedToBeConnectedTo",
						JavaNetworkSystemExtractor.extractHosts(networkPermissions,
								NetworkPermission::openConnections)),
				new JavaAOPAdviceSettingTriple("int[]", " portsAllowedToBeConnectedTo",
						JavaNetworkSystemExtractor.extractPorts(networkPermissions,
								NetworkPermission::openConnections)),
				new JavaAOPAdviceSettingTriple("String[]", " hostsAllowedToBeSentTo",
						JavaNetworkSystemExtractor.extractHosts(networkPermissions, NetworkPermission::sendData)),
				new JavaAOPAdviceSettingTriple("int[]", " portsAllowedToBeSentTo",
						JavaNetworkSystemExtractor.extractPorts(networkPermissions, NetworkPermission::sendData)),
				new JavaAOPAdviceSettingTriple("String[]", " hostsAllowedToBeReceivedFrom",
						JavaNetworkSystemExtractor.extractHosts(networkPermissions, NetworkPermission::receiveData)),
				new JavaAOPAdviceSettingTriple("int[]", " portsAllowedToBeReceivedFrom",
						JavaNetworkSystemExtractor.extractPorts(networkPermissions, NetworkPermission::receiveData)));
	}

	/**
	 * Returns the network settings of policy version 2.
	 *
	 * @param connectionTargets the computers to connect to
	 * @param listeners         the ports to wait on
	 * @return the settings, written even when empty
	 */
	@Nonnull
	private static Stream<JavaAOPAdviceSettingTriple> versionTwoSettings(
			@Nonnull List<NetworkConnectionPermission> connectionTargets,
			@Nonnull List<NetworkListenerPermission> listeners) {
		return JavaNetworkSystemExtractor.settingsOf(connectionTargets, listeners).entrySet().stream()
				.map(setting -> setting.getValue() instanceof int[] ports
						? new JavaAOPAdviceSettingTriple("int[]", " " + setting.getKey(),
								Arrays.stream(ports).mapToObj(String::valueOf).toList())
						: new JavaAOPAdviceSettingTriple("String[]", " " + setting.getKey(),
								List.of((String[]) setting.getValue())));
	}

	/**
	 * Returns the command settings for the given command permissions.
	 *
	 * @param commandPermissions the command rules
	 * @return the settings for allowed commands and their arguments
	 */
	@Nonnull
	private static Stream<JavaAOPAdviceSettingTriple> commandSettings(
			@Nonnull List<CommandPermission> commandPermissions) {
		return Stream.of(
				new JavaAOPAdviceSettingTriple("String[]", " commandsAllowedToBeExecuted",
						JavaCommandSystemExtractor.extractCommands(commandPermissions)),
				new JavaAOPAdviceSettingTriple("String[][]", " argumentsAllowedToBePassed",
						JavaCommandSystemExtractor.extractArguments(commandPermissions)));
	}

	/**
	 * Returns the thread settings for the given thread permissions.
	 *
	 * @param threadPermissions the thread rules
	 * @return the settings for allowed thread numbers and classes
	 */
	@Nonnull
	private static Stream<JavaAOPAdviceSettingTriple> threadSettings(
			@Nonnull List<ThreadPermission> threadPermissions) {
		return Stream.of(
				new JavaAOPAdviceSettingTriple("int[]", " threadNumberAllowedToBeCreated",
						JavaThreadSystemExtractor.extractThreadNumbers(threadPermissions)),
				new JavaAOPAdviceSettingTriple("String[]", " threadClassAllowedToBeCreated",
						JavaThreadSystemExtractor.extractThreadClasses(threadPermissions)));
	}
	// </editor-fold>

	// <editor-fold desc="Execute security test case methods">

	/**
	 * Executes the AOP security test case by setting Java advice settings.
	 */
	@Override
	public void executeAOPTestCase(@Nonnull String architectureMode, @Nonnull String aopMode) {
		switch ((JavaAOPTestCaseSupported) aopTestCaseSupported) {
		case FILESYSTEM_INTERACTION -> Map.of("pathsAllowedToBeRead",
				fileSystemExtractor.getPermittedFilePaths("read").toArray(String[]::new), "pathsAllowedToBeOverwritten",
				fileSystemExtractor.getPermittedFilePaths("overwrite").toArray(String[]::new),
				"pathsAllowedToBeCreated", fileSystemExtractor.getPermittedFilePaths("create").toArray(String[]::new),
				"pathsAllowedToBeExecuted", fileSystemExtractor.getPermittedFilePaths("execute").toArray(String[]::new),
				"pathsAllowedToBeDeleted", fileSystemExtractor.getPermittedFilePaths("delete").toArray(String[]::new))
				.forEach((k, v) -> JavaAOPTestCase.setJavaAdviceSettingValue(k, v, architectureMode, aopMode));
		case NETWORK_CONNECTION -> {
			Map.of("hostsAllowedToBeConnectedTo",
					networkConnectionExtractor.getPermittedNetworkHosts("connect").toArray(String[]::new),
					"portsAllowedToBeConnectedTo",
					networkConnectionExtractor.getPermittedNetworkPorts("connect").stream().mapToInt(Integer::intValue)
							.toArray(),
					"hostsAllowedToBeSentTo",
					networkConnectionExtractor.getPermittedNetworkHosts("send").toArray(String[]::new),
					"portsAllowedToBeSentTo",
					networkConnectionExtractor.getPermittedNetworkPorts("send").stream().mapToInt(Integer::intValue)
							.toArray(),
					"hostsAllowedToBeReceivedFrom",
					networkConnectionExtractor.getPermittedNetworkHosts("receive").toArray(String[]::new),
					"portsAllowedToBeReceivedFrom",
					networkConnectionExtractor.getPermittedNetworkPorts("receive").stream().mapToInt(Integer::intValue)
							.toArray())
					.forEach((k, v) -> JavaAOPTestCase.setJavaAdviceSettingValue(k, v, architectureMode, aopMode));
			networkConnectionExtractor.getVersionTwoSettings()
					.forEach((k, v) -> JavaAOPTestCase.setJavaAdviceSettingValue(k, v, architectureMode, aopMode));
		}
		case COMMAND_EXECUTION -> Map
				.of("commandsAllowedToBeExecuted",
						commandExecutionExtractor.getPermittedCommands().toArray(String[]::new),
						"argumentsAllowedToBePassed",
						commandExecutionExtractor.getPermittedArguments().stream()
								.map(innerList -> innerList.toArray(new String[0])).toArray(String[][]::new))
				.forEach((k, v) -> JavaAOPTestCase.setJavaAdviceSettingValue(k, v, architectureMode, aopMode));
		case THREAD_CREATION -> Map
				.of("threadNumberAllowedToBeCreated",
						threadCreationExtractor.getPermittedNumberOfThreads().stream().mapToInt(Integer::intValue)
								.toArray(),
						"threadClassAllowedToBeCreated",
						threadCreationExtractor.getPermittedThreadClasses().toArray(String[]::new))
				.forEach((k, v) -> JavaAOPTestCase.setJavaAdviceSettingValue(k, v, architectureMode, aopMode));
		// The cases above are exhaustive over JavaAOPTestCaseSupported today, so this
		// branch is only reachable once a new kind of test case is added. Failing here
		// rather than silently applying no advice settings keeps that mistake loud: a
		// test case whose settings were never written would run unguarded.
		default -> throw new IllegalStateException(
				"Ares Security Error (Reason: Ares-Code; Stage: Execution): No advice settings are defined for the security test case "
						+ aopTestCaseSupported + ".");
		}
	}
	// </editor-fold>

	// <editor-fold desc="Builder">

	/**
	 * Starts the builder for the Java architecture test case.
	 */
	public static JavaAOPTestCase.Builder builder() {
		return new JavaAOPTestCase.Builder();
	}

	/**
	 * Builder for the Java architecture test case.
	 */
	public static class Builder {
		private JavaAOPTestCaseSupported javaAOPTestCaseSupported;
		private Supplier<List<?>> resourceAccessSupplier;
		private Set<ClassPermission> allowedClasses;

		/**
		 * Sets which kind of AOP test case to build.
		 *
		 * @param javaAOPTestCaseSupported the kind of test case, never {@code null}
		 * @return this builder
		 */
		public JavaAOPTestCase.Builder javaAOPTestCaseSupported(JavaAOPTestCaseSupported javaAOPTestCaseSupported) {
			if (javaAOPTestCaseSupported == null) {
				throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
						.localize("security.common.not.null", "javaAOPTestCaseSupported", "JavaAOPTestCase.Builder"));
			}
			this.javaAOPTestCaseSupported = javaAOPTestCaseSupported;
			return this;
		}

		/**
		 * Sets the classes that are exempt from the checks.
		 *
		 * @param allowedClasses the exempt classes, never {@code null}
		 * @return this builder
		 */
		public JavaAOPTestCase.Builder allowedClasses(Set<ClassPermission> allowedClasses) {
			if (allowedClasses == null) {
				throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
						.localize("security.common.not.null", "allowedClasses", "JavaAOPTestCase.Builder"));
			}
			this.allowedClasses = allowedClasses;
			return this;
		}

		/**
		 * Sets where the permitted resource accesses come from.
		 *
		 * @param resourceAccessSupplier the source of permitted accesses, never
		 *                               {@code null}
		 * @return this builder
		 */
		public JavaAOPTestCase.Builder resourceAccessSupplier(Supplier<List<?>> resourceAccessSupplier) {
			if (resourceAccessSupplier == null) {
				throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
						.localize("security.common.not.null", "resourceAccessSupplier", "JavaAOPTestCase.Builder"));
			}
			this.resourceAccessSupplier = resourceAccessSupplier;
			return this;
		}

		public JavaAOPTestCase build() {
			if (javaAOPTestCaseSupported == null) {
				throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
						.localize("security.common.not.null", "javaAOPTestCaseSupported", "JavaAOPTestCase.Builder"));
			}
			if (resourceAccessSupplier == null) {
				throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
						.localize("security.common.not.null", "resourceAccessSupplier", "JavaAOPTestCase.Builder"));
			}
			if (allowedClasses == null) {
				throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
						.localize("security.common.not.null", "allowedClasses", "JavaAOPTestCase.Builder"));
			}
			return new JavaAOPTestCase(javaAOPTestCaseSupported, resourceAccessSupplier, allowedClasses);
		}
	}
	// </editor-fold>
}
