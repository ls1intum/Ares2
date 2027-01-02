package de.tum.cit.ase.ares.api.architecture.java.wala;

//<editor-fold desc="Imports">

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ibm.wala.ipa.callgraph.CallGraph;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;

import de.tum.cit.ase.ares.api.architecture.java.FileHandlerConstants;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCase;
import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCaseSupported;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ClassPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission;
import de.tum.cit.ase.ares.api.util.FileTools;
//</editor-fold>

/**
 * Architecture test case for the Java programming language using WALA and
 * concrete product of the abstract factory design pattern.
 *
 * @author Sarp Sahinalp
 * @version 2.0.0
 * @see <a href=
 *      "https://refactoring.guru/design-patterns/abstract-factory">Abstract
 *      Factory Design Pattern</a>
 * @since 2.0.0
 */
public class JavaWalaTestCase extends JavaArchitectureTestCase {

	/**
	 * One shared source of randomness; a fresh SecureRandom per call reseeds
	 * needlessly.
	 */
	private static final java.security.SecureRandom SECURE_RANDOM = new java.security.SecureRandom();

	// <editor-fold desc="Disk-backed rule outcome cache">

	/**
	 * In-memory mirror of the disk cache: maps a content fingerprint + rule name to
	 * the cached outcome of running that WALA rule. WALA call-graph construction
	 * dominates the cost of the test modes, and each test fork runs in a separate
	 * JVM, so the disk-backed cache lets a later fork short-circuit rule checks
	 * whose outcome was already computed.
	 */
	private static final class CachedOutcome {
		/**
		 * The refusal as {@link #cachedFormOfRefusal} wrote it, or {@code null} when
		 * the rule passed.
		 */
		@Nullable
		final String violationMessage;

		CachedOutcome(@Nullable String violationMessage) {
			this.violationMessage = violationMessage;
		}
	}

	@Nonnull
	private static final ConcurrentHashMap<String, CachedOutcome> RULE_OUTCOME_CACHE = new ConcurrentHashMap<>();

	/**
	 * In-flight evaluations, ensuring one call-graph rule evaluation per cache key.
	 */
	@Nonnull
	private static final ConcurrentHashMap<String, FutureTask<CachedOutcome>> RULE_EVALUATIONS = new ConcurrentHashMap<>();

	/** The format of the cache keys; raised when what a key holds changes. */
	static final String CACHE_SCHEMA_VERSION = "6";

	/**
	 * Per-user private cache directory (POSIX 0700) under the system temp dir, so a
	 * co-tenant on a shared host cannot read, write, or poison the verdict cache.
	 * {@code null} disables the disk cache (the in-memory map still works within
	 * one JVM).
	 */
	@Nullable
	private static final Path CACHE_DIR = resolveCacheDir();

	/**
	 * Per-user secret (0600) used to HMAC the cache payload. The first process
	 * creates it; same-user forks reuse it, so cross-fork sharing still works while
	 * a co-tenant - who cannot read the 0700 dir - cannot forge a valid MAC.
	 * {@code null} disables the disk cache.
	 */
	@Nullable
	private static final byte[] CACHE_SECRET = loadOrCreateSecret();

	/**
	 * Persistent cache file inside the private cache directory; {@code null} when
	 * the directory could not be created.
	 */
	@Nullable
	private static final Path CACHE_FILE = CACHE_DIR == null ? null : CACHE_DIR.resolve("outcomes.v3");

	@Nullable
	private static final Path CACHE_LOCK_FILE = CACHE_DIR == null ? null : CACHE_DIR.resolve("outcomes.v3.lock");

	/**
	 * Content identity of Ares and both architecture engines used for cache keys.
	 */
	@Nonnull
	private static final String IMPLEMENTATION_FINGERPRINT = implementationFingerprint();

	@Nonnull
	private static final String CLASSPATH_FINGERPRINT = classpathFingerprint(System.getProperty("java.class.path", ""));

	static {
		loadCacheFromDisk();
		Runtime.getRuntime().addShutdownHook(new Thread(JavaWalaTestCase::saveCacheToDisk, "ares-wala-outcomes-saver"));
	}

	@Nullable
	private static Path resolveCacheDir() {
		try {
			String tmp = System.getProperty("java.io.tmpdir");
			if (tmp == null) {
				return null;
			}
			String user = System.getProperty("user.name", "anon");
			Path dir = Paths.get(tmp, "ares-wala-cache-" + Integer.toHexString(user.hashCode()));
			try {
				// Create atomically with 0700 so there is no window in which the directory
				// exists with looser permissions.
				Files.createDirectory(dir, java.nio.file.attribute.PosixFilePermissions
						.asFileAttribute(java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")));
			} catch (java.nio.file.FileAlreadyExistsException existing) {
				// Pre-existing directory: validated below before it is trusted.
			} catch (UnsupportedOperationException nonPosix) {
				// Non-POSIX filesystem: best-effort create; rely on per-user temp ACLs.
				Files.createDirectories(dir);
			}
			// Trust the directory only if it is a real (non-symlink) directory owned by the
			// current user with no group/other access; otherwise a co-tenant could have
			// pre-created it (and a pre-seeded secret) to feed us forged "pass" verdicts.
			if (!isTrustworthyOwnerOnly(dir, true)) {
				return null;
			}
			return dir;
		} catch (Exception ignored) {
			return null;
		}
	}

	/**
	 * Returns {@code true} only when {@code path} is a non-symlink owned by the
	 * current user with no group or other permission bits. On non-POSIX file
	 * systems it returns {@code true} and relies on the per-user temp ACLs.
	 */
	private static boolean isTrustworthyOwnerOnly(@Nonnull Path path, boolean directory) {
		try {
			if (Files.isSymbolicLink(path)) {
				return false;
			}
			if (directory && !Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
				return false;
			}
			java.nio.file.attribute.PosixFileAttributes attributes;
			try {
				attributes = Files.readAttributes(path, java.nio.file.attribute.PosixFileAttributes.class,
						java.nio.file.LinkOption.NOFOLLOW_LINKS);
			} catch (UnsupportedOperationException nonPosix) {
				return true;
			}
			String user = System.getProperty("user.name");
			if (user != null && !user.equals(attributes.owner().getName())) {
				return false;
			}
			for (java.nio.file.attribute.PosixFilePermission permission : attributes.permissions()) {
				switch (permission) {
				case GROUP_READ, GROUP_WRITE, GROUP_EXECUTE, OTHERS_READ, OTHERS_WRITE, OTHERS_EXECUTE -> {
					return false;
				}
				default -> {
					// Owner bits are acceptable.
				}
				}
			}
			return true;
		} catch (IOException ignored) {
			return false;
		}
	}

	/**
	 * Best-effort owner-only restriction (0700 dir / 0600 file) on POSIX file
	 * systems. On non-POSIX systems the per-user temp directory ACLs are relied
	 * upon instead.
	 */
	private static void restrictToOwner(@Nonnull Path path, boolean directory) {
		try {
			Files.setPosixFilePermissions(path,
					java.nio.file.attribute.PosixFilePermissions.fromString(directory ? "rwx------" : "rw-------"));
		} catch (UnsupportedOperationException | IOException ignored) {
			// Non-POSIX filesystem: fall back to default per-user temp permissions.
		}
	}

	@Nullable
	private static byte[] loadOrCreateSecret() {
		if (CACHE_DIR == null) {
			return null;
		}
		Path secretFile = CACHE_DIR.resolve("secret");
		try {
			byte[] secret = new byte[32];
			SECURE_RANDOM.nextBytes(secret);
			try {
				// Create atomically with 0600 so the secret never exists world-readable.
				try {
					Files.createFile(secretFile, java.nio.file.attribute.PosixFilePermissions
							.asFileAttribute(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
				} catch (UnsupportedOperationException nonPosix) {
					Files.createFile(secretFile);
				}
				Files.write(secretFile, secret, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
				return secret;
			} catch (java.nio.file.FileAlreadyExistsException existing) {
				// Another same-user process created it first; reuse it so forks share a
				// secret, but only after confirming it is still owner-only (defence in depth
				// on top of the 0700 directory check).
				if (!isTrustworthyOwnerOnly(secretFile, false)) {
					return null;
				}
				byte[] read = Files.readAllBytes(secretFile);
				return read.length == 0 ? null : read;
			}
		} catch (Exception ignored) {
			return null;
		}
	}

	private static void loadCacheFromDisk() {
		if (CACHE_FILE == null || CACHE_SECRET == null) {
			return;
		}
		WalaOutcomeCacheStore.load(CACHE_FILE, CACHE_SECRET)
				.forEach((key, message) -> RULE_OUTCOME_CACHE.put(key, new CachedOutcome(message.orElse(null))));
	}

	private static void saveCacheToDisk() {
		if (RULE_OUTCOME_CACHE.isEmpty() || CACHE_FILE == null || CACHE_LOCK_FILE == null || CACHE_DIR == null
				|| CACHE_SECRET == null) {
			return;
		}
		try {
			Map<String, Optional<String>> updates = RULE_OUTCOME_CACHE.entrySet().stream().collect(Collectors
					.toMap(Map.Entry::getKey, entry -> Optional.ofNullable(entry.getValue().violationMessage)));
			WalaOutcomeCacheStore.mergeAndSave(CACHE_FILE, CACHE_LOCK_FILE, CACHE_SECRET, updates);
			restrictToOwner(CACHE_FILE, false);
			restrictToOwner(CACHE_LOCK_FILE, false);
		} catch (Exception ignored) {
			// Failure to persist is non-fatal: the next run rebuilds the cache.
		}
	}

	/**
	 * Builds the key of a cached verdict with the dependencies read afresh.
	 *
	 * @return the key
	 */
	@Nonnull
	private String cacheKey() {
		return cacheKey(dependsOnOtherClassFiles() ? dependencyFingerprintOf(javaClasses) : "");
	}

	/**
	 * Tells whether the verdict depends on class files beyond the checked ones.
	 * Only the package-import rule looks at the checked classes alone.
	 *
	 * @return whether the dependencies belong in the key
	 */
	private boolean dependsOnOtherClassFiles() {
		return this.architectureTestCaseSupported != JavaArchitectureTestCaseSupported.PACKAGE_IMPORT;
	}

	/**
	 * Builds the key of a cached verdict from what can change it: the runtime,
	 * Ares's own classes, the rule, the call targets and bytecode of the checked
	 * classes, the exempt and test classes, the method lists, the given fingerprint
	 * and, for package imports only, the permitted packages, which no other rule
	 * reads. Whether the dependencies are still the same is for the caller to make
	 * sure.
	 *
	 * @param dependencyFingerprint the fingerprint of the dependencies, empty for
	 *                              package imports
	 * @return the key
	 */
	@Nonnull
	private String cacheKey(@Nonnull String dependencyFingerprint) {
		JavaArchitectureTestCaseSupported supported = (JavaArchitectureTestCaseSupported) this.architectureTestCaseSupported;
		String environmentFingerprint = environmentFingerprint();
		String structuralFingerprint = javaClasses.stream()
				.map(javaClass -> javaClass.getFullName() + "#" + javaClass.getAccessesFromSelf().stream()
						.map(access -> access.getTarget().getFullName()).sorted().collect(Collectors.joining(",")))
				.sorted().collect(Collectors.joining(";"));
		String bytecodeFingerprint = javaClasses.stream()
				.map(javaClass -> javaClass.getFullName() + "#" + classBytecodeHash(javaClass)).sorted()
				.collect(Collectors.joining(";"));
		String allowedPackagesFingerprint = supported == JavaArchitectureTestCaseSupported.PACKAGE_IMPORT
				? unambiguousSignature(allowedPackages.stream().map(PackagePermission::importTheFollowingPackage))
				: "";
		String allowedClassesFingerprint = unambiguousSignature(
				getAllowedClasses().stream().map(ClassPermission::className));
		String testClassesFingerprint = unambiguousSignature(getTestClassNames().stream());
		String blocklistFingerprint = blocklistFingerprint(supported);
		this.verdictInputs = environmentFingerprint + "|" + dependencyFingerprint + "|" + blocklistFingerprint;
		return CACHE_SCHEMA_VERSION + "|" + environmentFingerprint + "|" + IMPLEMENTATION_FINGERPRINT + "|"
				+ supported.name() + "|"
				+ sha256Hex(structuralFingerprint + "||" + bytecodeFingerprint + "||" + allowedPackagesFingerprint
						+ "||" + allowedClassesFingerprint + "||" + testClassesFingerprint + "||" + blocklistFingerprint
						+ "||" + dependencyFingerprint);
	}

	/**
	 * Tells whether the part of the key this case last looked its verdict up with
	 * that comes neither from the policy nor from the analysed classes is still the
	 * same: the runtime, the content of the dependencies the call graph follows and
	 * the method lists. A case that delegates to ArchUnit never looks a verdict up
	 * and depends on none of them.
	 *
	 * @param dependencyFingerprint the analysed classes' dependency fingerprint,
	 *                              read afresh
	 * @return whether the verdict still has the same inputs
	 */
	@Override
	public boolean verdictInputsUnchanged(@Nonnull String dependencyFingerprint) {
		String used = verdictInputs;
		if (used == null) {
			return !usesVerdictCache((JavaArchitectureTestCaseSupported) this.architectureTestCaseSupported);
		}
		JavaArchitectureTestCaseSupported supported = (JavaArchitectureTestCaseSupported) this.architectureTestCaseSupported;
		return used.equals(environmentFingerprint() + "|"
				+ (supported == JavaArchitectureTestCaseSupported.PACKAGE_IMPORT ? "" : dependencyFingerprint) + "|"
				+ blocklistFingerprint(supported));
	}

	/**
	 * Returns the dependency fingerprint the key of a verdict about these classes
	 * contains, read afresh.
	 *
	 * @param javaClasses the analysed classes
	 * @return the fingerprint
	 */
	@Nonnull
	public static String dependencyFingerprintOf(@Nonnull JavaClasses javaClasses) {
		return CustomCallgraphBuilder.dependencyFingerprint(javaClasses);
	}

	/**
	 * Tells whether a category looks its verdict up in the cache. The five
	 * categories that delegate to ArchUnit do not: what they refuse also depends on
	 * permitted resources, which the key does not contain, so a refusal could be
	 * served to a test that permits the resource.
	 *
	 * @param supported the category
	 * @return whether its verdict is cached
	 */
	private static boolean usesVerdictCache(@Nonnull JavaArchitectureTestCaseSupported supported) {
		return !(supported == JavaArchitectureTestCaseSupported.NATIVE_CODE
				|| supported == JavaArchitectureTestCaseSupported.AGENT_ATTACH
				|| supported == JavaArchitectureTestCaseSupported.ENVIRONMENT_ACCESS
				|| supported == JavaArchitectureTestCaseSupported.MODULE_SYSTEM
				|| supported == JavaArchitectureTestCaseSupported.JNDI_INJECTION);
	}

	@Nonnull
	static String environmentFingerprint() {
		String runtimeIdentity = String.join("|", System.getProperty("java.vendor", ""),
				System.getProperty("java.version", ""), System.getProperty("java.runtime.version", ""),
				System.getProperty("java.vm.name", ""), System.getProperty("java.vm.version", ""),
				System.getProperty("os.name", ""), System.getProperty("os.arch", ""),
				java.util.Locale.getDefault().toLanguageTag(),
				java.util.Locale.getDefault(java.util.Locale.Category.DISPLAY).toLanguageTag(),
				java.util.Locale.getDefault(java.util.Locale.Category.FORMAT).toLanguageTag());
		return sha256Hex(CACHE_SCHEMA_VERSION + "|" + runtimeIdentity + "|" + CLASSPATH_FINGERPRINT);
	}

	@Nonnull
	static String classpathFingerprint(@Nonnull String classpath) {
		Set<String> entries = Stream.of(classpath.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator)))
				.filter(entry -> !entry.isBlank()).filter(entry -> Files.exists(Path.of(entry)))
				.collect(Collectors.toCollection(java.util.LinkedHashSet::new));
		return CustomCallgraphBuilder.fingerprintAnalysisEntries(entries);
	}

	/**
	 * Hashes the forbidden-method list for the analysed category together with the
	 * false-positive exclusion file, so that editing either invalidates the disk
	 * cache even when the Ares code-source mtime does not change.
	 */
	@Nonnull
	private static String blocklistFingerprint(@Nonnull JavaArchitectureTestCaseSupported supported) {
		Path methodsFile = switch (supported) {
		case FILESYSTEM_INTERACTION -> FileHandlerConstants.WALA_FILESYSTEM_METHODS;
		case NETWORK_CONNECTION -> FileHandlerConstants.WALA_NETWORK_METHODS;
		case COMMAND_EXECUTION -> FileHandlerConstants.WALA_COMMAND_EXECUTION_METHODS;
		case THREAD_CREATION -> FileHandlerConstants.WALA_THREAD_MANIPULATION_METHODS;
		case REFLECTION -> FileHandlerConstants.WALA_REFLECTION_METHODS;
		case TERMINATE_JVM -> FileHandlerConstants.WALA_JVM_TERMINATION_METHODS;
		case SERIALIZATION -> FileHandlerConstants.WALA_SERIALIZATION_METHODS;
		case CLASS_LOADING -> FileHandlerConstants.WALA_CLASSLOADER_METHODS;
		default -> null;
		};
		StringBuilder content = new StringBuilder();
		if (methodsFile != null) {
			content.append(de.tum.cit.ase.ares.api.architecture.java.ForbiddenMethodMatcher.POLICY_SCHEMA_VERSION)
					.append("|").append(de.tum.cit.ase.ares.api.architecture.java.ForbiddenMethodMatcher
							.effectiveMethods(methodsFile).stream().sorted().collect(Collectors.joining("\n")));
		}
		content.append("||").append(readFileQuietly(FileHandlerConstants.FALSE_POSITIVES_FILE_SYSTEM_INTERACTIONS));
		return sha256Hex(content.toString());
	}

	@Nonnull
	private static String readFileQuietly(@Nonnull Path path) {
		try {
			return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
		} catch (IOException | RuntimeException unreadable) {
			// A missing/unreadable blocklist contributes an empty component; the key still
			// changes if it later becomes readable with different content.
			return "";
		}
	}

	@Nonnull
	private static String sha256Hex(@Nonnull String value) {
		return sha256Hex(value.getBytes(StandardCharsets.UTF_8));
	}

	@Nonnull
	private static String sha256Hex(@Nonnull byte[] value) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(value);
			StringBuilder hex = new StringBuilder(digest.length * 2);
			for (byte b : digest) {
				hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
			}
			return hex.toString();
		} catch (java.security.NoSuchAlgorithmException neverHappens) {
			// SHA-256 is guaranteed present on every JRE; degrade safely if absent.
			return Integer.toHexString(java.util.Arrays.hashCode(value));
		}
	}

	/**
	 * Hashes the actual compiled bytecode of an analysed class, so two submissions
	 * with the same set of class names and call targets but different bytecode
	 * cannot collide to the same cached verdict. Best-effort: a jar-packaged or
	 * unreadable source contributes an empty component, and the structural
	 * fingerprint still discriminates.
	 */
	@Nonnull
	private static String classBytecodeHash(@Nonnull JavaClass javaClass) {
		return javaClass.getSource().map(source -> {
			try {
				return sha256Hex(Files.readAllBytes(Path.of(source.getUri())));
			} catch (IOException | RuntimeException unreadable) {
				return "";
			}
		}).orElse("");
	}

	// </editor-fold>

	// <editor-fold desc="Constructors">

	/**
	 * Lazy supplier of the WALA call graph used for rule checks.
	 * <p>
	 * When constructed via the eager-CallGraph constructor (kept for backward
	 * compatibility), this is a thunk over the already-resolved instance. When
	 * constructed via the supplier-based constructor (used by {@code JavaCreator}),
	 * the call graph is built only on the first cache miss in
	 * {@link #runRuleAndCapture}, so JVM forks whose rule outcomes are entirely
	 * served from disk never pay the call-graph construction cost.
	 */
	@Nonnull
	private final Supplier<CallGraph> callGraphSupplier;

	/**
	 * The runtime, dependency and method-list part of the key this case last looked
	 * its verdict up with; {@code null} until it did.
	 */
	@Nullable
	private volatile String verdictInputs;

	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull CallGraph callGraph, @Nullable String supervisedPackage, boolean supervisedScopeWasDerived) {
		super(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraph, supervisedPackage,
				supervisedScopeWasDerived);
		this.callGraphSupplier = () -> callGraph;
	}

	/**
	 * Eager variant that also carries the allow-listed (exempt) classes.
	 */
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull CallGraph callGraph, @Nonnull Set<ClassPermission> allowedClasses,
			@Nullable String supervisedPackage, boolean supervisedScopeWasDerived) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraph, allowedClasses, Set.of(),
				supervisedPackage, supervisedScopeWasDerived);
	}

	/**
	 * Eager variant that also knows the test classes, which the package-import rule
	 * keeps the supervised code away from.
	 *
	 * @param javaArchitectureTestCaseSupported the category
	 * @param allowedPackages                   the permitted packages
	 * @param javaClasses                       the classes to check
	 * @param callGraph                         the call graph
	 * @param allowedClasses                    the exempt classes
	 * @param testClassNames                    the test class names
	 * @param supervisedPackage                 the scope, or {@code null}
	 * @param supervisedScopeWasDerived         whether it was derived
	 */
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull CallGraph callGraph, @Nonnull Set<ClassPermission> allowedClasses,
			@Nonnull Set<String> testClassNames, @Nullable String supervisedPackage,
			boolean supervisedScopeWasDerived) {
		super(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraph, null, allowedClasses,
				testClassNames, supervisedPackage, supervisedScopeWasDerived);
		this.callGraphSupplier = () -> callGraph;
	}

	/**
	 * Lazy variant: defer call-graph construction until the rule outcome is
	 * actually needed. Used by {@code JavaCreator.javaCreate} so that disk-cached
	 * rule outcomes can short-circuit before WALA touches the bytecode.
	 */
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull Supplier<CallGraph> callGraphSupplier, @Nullable String supervisedPackage,
			boolean supervisedScopeWasDerived) {
		super(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, /* callGraph */ null, supervisedPackage,
				supervisedScopeWasDerived);
		this.callGraphSupplier = callGraphSupplier;
	}

	/**
	 * Lazy variant that also carries the allow-listed (exempt) classes, used by the
	 * runtime execution path.
	 */
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull Supplier<CallGraph> callGraphSupplier, @Nonnull Set<ClassPermission> allowedClasses,
			@Nullable String supervisedPackage, boolean supervisedScopeWasDerived) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraphSupplier, allowedClasses,
				Set.of(), supervisedPackage, supervisedScopeWasDerived);
	}

	/**
	 * Lazy variant that also knows the test classes.
	 *
	 * @param javaArchitectureTestCaseSupported the category
	 * @param allowedPackages                   the permitted packages
	 * @param javaClasses                       the classes to check
	 * @param callGraphSupplier                 the lazy call graph
	 * @param allowedClasses                    the exempt classes
	 * @param testClassNames                    the test class names
	 * @param supervisedPackage                 the scope, or {@code null}
	 * @param supervisedScopeWasDerived         whether it was derived
	 */
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull Supplier<CallGraph> callGraphSupplier, @Nonnull Set<ClassPermission> allowedClasses,
			@Nonnull Set<String> testClassNames, @Nullable String supervisedPackage,
			boolean supervisedScopeWasDerived) {
		super(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, null, null, allowedClasses,
				testClassNames, supervisedPackage, supervisedScopeWasDerived);
		this.callGraphSupplier = callGraphSupplier;
	}

	/**
	 * The signature released in 2.1.2, kept so that a client compiled against it
	 * still links.
	 * <p>
	 * A test case built this way carries no supervised scope. It can be executed,
	 * but it refuses to write a generated file, because a file with no scope
	 * analyses nothing and every rule in it passes. Supply the scope through the
	 * builder or through the scope-aware constructor beside this one.
	 *
	 * @param javaArchitectureTestCaseSupported the supported architecture test case
	 * @param allowedPackages                   the permitted package imports
	 * @param javaClasses                       the classes to analyse
	 * @param callGraph                         the eagerly resolved call graph
	 * @deprecated supply the supervised scope, which this overload cannot express
	 */
	@Deprecated(forRemoval = true)
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull CallGraph callGraph) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraph, (String) null, false);
	}

	/**
	 * The signature released in 2.1.2, kept so that a client compiled against it
	 * still links.
	 * <p>
	 * A test case built this way carries no supervised scope. It can be executed,
	 * but it refuses to write a generated file, because a file with no scope
	 * analyses nothing and every rule in it passes. Supply the scope through the
	 * builder or through the scope-aware constructor beside this one.
	 *
	 * @param javaArchitectureTestCaseSupported the supported architecture test case
	 * @param allowedPackages                   the permitted package imports
	 * @param javaClasses                       the classes to analyse
	 * @param callGraph                         the eagerly resolved call graph
	 * @param allowedClasses                    the classes exempt from the rules
	 * @deprecated supply the supervised scope, which this overload cannot express
	 */
	@Deprecated(forRemoval = true)
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull CallGraph callGraph, @Nonnull Set<ClassPermission> allowedClasses) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraph, allowedClasses, (String) null,
				false);
	}

	/**
	 * The signature released in 2.1.2, kept so that a client compiled against it
	 * still links.
	 * <p>
	 * A test case built this way carries no supervised scope. It can be executed,
	 * but it refuses to write a generated file, because a file with no scope
	 * analyses nothing and every rule in it passes. Supply the scope through the
	 * builder or through the scope-aware constructor beside this one.
	 *
	 * @param javaArchitectureTestCaseSupported the supported architecture test case
	 * @param allowedPackages                   the permitted package imports
	 * @param javaClasses                       the classes to analyse
	 * @param callGraphSupplier                 the lazy call graph
	 * @deprecated supply the supervised scope, which this overload cannot express
	 */
	@Deprecated(forRemoval = true)
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull Supplier<CallGraph> callGraphSupplier) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraphSupplier, (String) null, false);
	}

	/**
	 * The signature released in 2.1.2, kept so that a client compiled against it
	 * still links.
	 * <p>
	 * A test case built this way carries no supervised scope. It can be executed,
	 * but it refuses to write a generated file, because a file with no scope
	 * analyses nothing and every rule in it passes. Supply the scope through the
	 * builder or through the scope-aware constructor beside this one.
	 *
	 * @param javaArchitectureTestCaseSupported the supported architecture test case
	 * @param allowedPackages                   the permitted package imports
	 * @param javaClasses                       the classes to analyse
	 * @param callGraphSupplier                 the lazy call graph
	 * @param allowedClasses                    the classes exempt from the rules
	 * @deprecated supply the supervised scope, which this overload cannot express
	 */
	@Deprecated(forRemoval = true)
	public JavaWalaTestCase(@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported,
			@Nonnull Set<PackagePermission> allowedPackages, @Nonnull JavaClasses javaClasses,
			@Nonnull Supplier<CallGraph> callGraphSupplier, @Nonnull Set<ClassPermission> allowedClasses) {
		this(javaArchitectureTestCaseSupported, allowedPackages, javaClasses, callGraphSupplier, allowedClasses,
				(String) null, false);
	}

	// </editor-fold>

	// <editor-fold desc="Write security test case methods">

	/**
	 * Formats the permitted packages for the generated test, as
	 * {@link #allowedPackagesAsCopiedCode()} describes.
	 */
	private String allowedPackagesAsCode() {
		return allowedPackagesAsCopiedCode();
	}

	/**
	 * Formats the JavaClasses structure as a Java-literal
	 * ClassFileImporter.importPackages(...) String.
	 * <p>
	 * Mirrors the ArchUnit emission and for the same reason: the packages observed
	 * when the file was written are empty during precompile, so this used to emit
	 * {@code importPackages()} with no arguments and every rule then checked
	 * nothing.
	 */
	private String javaClassesAsCode() {
		String scope = getSupervisedPackage();
		if (scope == null || scope.isBlank()) {
			throw new SecurityException(Messages.localized("security.architecture.scope.missing"));
		}
		String entryPoint = isSupervisedScopeWasDerived() ? "validated" : "pinned";
		return "JavaArchunitSupervisedClasses." + entryPoint + "(\"" + scope + "\")";
	}

	/**
	 * Asks the generated WALA test for the call graph of the supervised package,
	 * which it builds once from the compiled supervised classes and shares between
	 * its checks.
	 */
	private String callGraphAsCode() {
		return "supervisedCallGraph(\"" + getSupervisedPackage() + "\")";
	}

	/**
	 * Returns the content of the architecture test case file in the Java
	 * programming language.
	 * <p>
	 * A derived supervised package is refused before any template is read: a
	 * generated file is only written in Precompile, which verifies nothing before
	 * the generated runtime checks use the package.
	 *
	 * @throws SecurityException if the supervised package was derived
	 */
	@Override
	@Nonnull
	public String writeArchitectureTestCase(@Nonnull String architectureMode, @Nonnull String aopMode) {
		if (isSupervisedScopeWasDerived()) {
			throw new SecurityException(
					Messages.localized("security.precompile.scope.derived", getSupervisedPackage()));
		}
		try {
			String testWithPlaceholders = FileTools
					.readRuleFile(FileTools.readFile(FileTools.resolveFileOnSourceDirectory("templates", "architecture",
							"java", "wala", "rules",
							((JavaArchitectureTestCaseSupported) this.architectureTestCaseSupported).name() + ".txt")))
					.stream().reduce("", (acc, line) -> acc + line + "\n");
			return testWithPlaceholders.replace("${allowedPackages}", allowedPackagesAsCode())
					.replace("${testClassNames}", testClassNamesAsCode()).replace("${javaClasses}", javaClassesAsCode())
					.replace("${callGraph}", callGraphAsCode());
		} catch (AssertionError | IOException e) {
			throw new SecurityException(Messages.localized("architecture.illegal.statement", e.getMessage()));
		}
	}
	// </editor-fold>

	// <editor-fold desc="Execute security test case methods">

	/**
	 * Where a verdict is filed and the verdict found there.
	 *
	 * @param key     the key
	 * @param outcome the verdict, or {@code null} if none is filed yet
	 */
	private record Lookup(@Nonnull String key, @Nullable CachedOutcome outcome) {
	}

	/**
	 * Looks the verdict up. A verdict already filed under the first reading of the
	 * dependencies is used without reading them again, which the caller has to
	 * confirm at the end with
	 * {@link SharedDependencyFingerprint#requireUnchanged()}. A rule that still has
	 * to run always gets a fresh reading.
	 *
	 * @param shared the readings of this check, or {@code null} to always read
	 *               afresh
	 * @return the key and the verdict, if there is one
	 */
	@Nonnull
	private Lookup lookUp(@Nullable SharedDependencyFingerprint shared) {
		if (shared == null || !dependsOnOtherClassFiles()) {
			return lookUpUnder(cacheKey());
		}
		String firstReading = shared.firstReading(javaClasses);
		if (firstReading != null) {
			Lookup known = lookUpUnder(cacheKey(firstReading));
			if (known.outcome() != null) {
				shared.relyOnFirstReading(javaClasses);
				return known;
			}
		}
		return lookUpUnder(cacheKey(shared.readAgain(javaClasses)));
	}

	/**
	 * Looks the verdict filed under the given key up.
	 *
	 * @param key the key
	 * @return the key and the verdict, if there is one
	 */
	@Nonnull
	private static Lookup lookUpUnder(@Nonnull String key) {
		return new Lookup(key, RULE_OUTCOME_CACHE.get(key));
	}

	/**
	 * Executes the architecture test case and reads the dependencies afresh for it.
	 */
	@Override
	public void executeArchitectureTestCase(@Nonnull String architectureMode, @Nonnull String aopMode) {
		executeWalaTestCase(architectureMode, aopMode, null);
	}

	/**
	 * Checks the rule, or uses the verdict an earlier run filed for the same rule
	 * and the same class files, also one from another JVM.
	 *
	 * @param architectureMode the architecture mode
	 * @param aopMode          the AOP mode
	 * @param shared           the readings of the dependencies shared by the rules
	 *                         of this check, or {@code null} to read them afresh
	 */
	public void executeWalaTestCase(@Nonnull String architectureMode, @Nonnull String aopMode,
			@Nullable SharedDependencyFingerprint shared) {
		JavaArchitectureTestCaseSupported supported = (JavaArchitectureTestCaseSupported) this.architectureTestCaseSupported;
		if (!usesVerdictCache(supported)) {
			runRuleAndCapture(architectureMode, aopMode).ifPresent(e -> {
				throw e;
			});
			return;
		}
		Lookup lookup = lookUp(shared);
		String key = lookup.key();
		CachedOutcome cached = lookup.outcome();
		if (cached != null) {
			if (cached.violationMessage != null) {
				throw refusalFromCache(cached.violationMessage);
			}
			return;
		}
		FutureTask<CachedOutcome> candidate = new FutureTask<>(() -> evaluateAndCache(key, architectureMode, aopMode));
		FutureTask<CachedOutcome> evaluation = RULE_EVALUATIONS.putIfAbsent(key, candidate);
		boolean ownsEvaluation = evaluation == null;
		if (ownsEvaluation) {
			evaluation = candidate;
			evaluation.run();
		}
		try {
			CachedOutcome outcome = evaluation.get();
			if (outcome.violationMessage != null) {
				throw refusalFromCache(outcome.violationMessage);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new SecurityException(Messages.localized("security.architecture.rule.evaluation.interrupted"), e);
		} catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof RuntimeException runtimeException) {
				throw runtimeException;
			}
			if (cause instanceof Error error) {
				throw error;
			}
			throw new SecurityException(Messages.localized("security.architecture.rule.evaluation.failed"), cause);
		} finally {
			if (ownsEvaluation) {
				RULE_EVALUATIONS.remove(key, candidate);
			}
		}
	}

	@Nonnull
	private CachedOutcome evaluateAndCache(@Nonnull String key, @Nonnull String architectureMode,
			@Nonnull String aopMode) {
		Optional<SecurityException> result = runRuleAndCapture(architectureMode, aopMode);
		CachedOutcome outcome = new CachedOutcome(result.map(JavaWalaTestCase::cachedFormOfRefusal).orElse(null));
		RULE_OUTCOME_CACHE.put(key, outcome);
		return outcome;
	}

	/**
	 * Tells whether classes were found but none of them holds any code, as with
	 * interfaces that only declare methods. They can call nothing, and WALA finds
	 * no entry point in them. No class at all is not meant: the scope may then be
	 * wrong.
	 *
	 * @param classes the analysed classes
	 * @return whether there are classes, all without code
	 */
	private static boolean declaresOnly(@Nonnull JavaClasses classes) {
		return !classes.isEmpty() && classes.stream().flatMap(javaClass -> javaClass.getCodeUnits().stream())
				.allMatch(codeUnit -> codeUnit.getModifiers().contains(JavaModifier.ABSTRACT));
	}

	/**
	 * Builds the call graph a rule needs, or returns {@code null} for the rules
	 * that work on the classes alone or hand over to ArchUnit. It runs before any
	 * outcome is captured, so a graph that cannot be built fails this run and is
	 * never cached as a verdict on the submission.
	 *
	 * @param supported the rule
	 * @return the call graph, or {@code null}
	 */
	@Nullable
	private CallGraph callGraphFor(@Nonnull JavaArchitectureTestCaseSupported supported) {
		return needsCallGraph(supported) ? callGraphSupplier.get() : null;
	}

	/**
	 * Tells whether a rule follows calls through WALA's call graph.
	 *
	 * @param supported the rule
	 * @return whether it needs the call graph
	 */
	private static boolean needsCallGraph(@Nonnull JavaArchitectureTestCaseSupported supported) {
		return !(supported == JavaArchitectureTestCaseSupported.PACKAGE_IMPORT
				|| supported == JavaArchitectureTestCaseSupported.NATIVE_CODE
				|| supported == JavaArchitectureTestCaseSupported.AGENT_ATTACH
				|| supported == JavaArchitectureTestCaseSupported.ENVIRONMENT_ACCESS
				|| supported == JavaArchitectureTestCaseSupported.MODULE_SYSTEM
				|| supported == JavaArchitectureTestCaseSupported.JNDI_INJECTION);
	}

	/**
	 * Marks a cached refusal that was a plain {@link SecurityException} rather than
	 * a blocked action, such as an error in Ares itself, so it is rebuilt as a
	 * plain one and never shortened like a student's blocked action.
	 */
	private static final char PLAIN_REFUSAL = '\u0001';

	/**
	 * The text a refusal is cached as: a blocked action in the form
	 * {@link JavaArchitectureTestCase#cachedFormOf} writes, any other refusal
	 * marked as plain, with an empty text for none.
	 *
	 * @param refusal the refusal the rule raised.
	 * @return the cached text
	 */
	@Nonnull
	private static String cachedFormOfRefusal(@Nonnull SecurityException refusal) {
		return JavaArchitectureTestCase.cachedFormOf(refusal)
				.orElseGet(() -> PLAIN_REFUSAL + Objects.toString(refusal.getMessage(), ""));
	}

	/**
	 * Rebuilds a cached refusal: a plain {@link SecurityException} for one cached
	 * as plain, otherwise the blocked action with its action and target.
	 *
	 * @param cached the text {@link #cachedFormOfRefusal} wrote.
	 * @return the refusal to throw
	 */
	@Nonnull
	private static SecurityException refusalFromCache(@Nonnull String cached) {
		if (!cached.isEmpty() && cached.charAt(0) == PLAIN_REFUSAL) {
			return new SecurityException(cached.substring(1));
		}
		return JavaArchitectureTestCase.violationFromMessage(cached);
	}

	/**
	 * Run the WALA rule for this case and translate the AssertionError outcome (if
	 * any) into a {@link SecurityException} so it can be cached uniformly. A rule
	 * that follows calls passes classes without any code.
	 */
	@Nonnull
	private Optional<SecurityException> runRuleAndCapture(@Nonnull String architectureMode, @Nonnull String aopMode) {
		JavaArchitectureTestCaseSupported supported = (JavaArchitectureTestCaseSupported) this.architectureTestCaseSupported;
		if (needsCallGraph(supported) && declaresOnly(javaClasses)) {
			return Optional.empty();
		}
		CallGraph cg = callGraphFor(supported);
		try {
			Set<ClassPermission> exemptClasses = getAllowedClasses();
			switch (supported) {
			case FILESYSTEM_INTERACTION -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_ACCESS_FILE_SYSTEM,
					cg, exemptClasses);
			case NETWORK_CONNECTION -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_ACCESS_NETWORK, cg,
					exemptClasses);
			case COMMAND_EXECUTION -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_EXECUTE_COMMANDS, cg,
					exemptClasses);
			case THREAD_CREATION -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_CREATE_THREADS, cg,
					exemptClasses);
			case PACKAGE_IMPORT -> JavaWalaTestCaseCollection
					.noClassMustImportForbiddenPackages(
							de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitTestCaseCollection
									.withOwnPackages(allowedPackages, javaClasses, exemptClasses),
							exemptClasses, getTestClassNames())
					.check(javaClasses);
			case REFLECTION -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_USE_REFLECTION, cg,
					exemptClasses);
			case TERMINATE_JVM -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_TERMINATE_JVM, cg,
					exemptClasses);
			case SERIALIZATION -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_SERIALIZE, cg, exemptClasses);
			case CLASS_LOADING -> checkWalaRule(JavaWalaTestCaseCollection.NO_CLASS_MUST_USE_CLASSLOADERS, cg,
					exemptClasses);
			case NATIVE_CODE, AGENT_ATTACH, ENVIRONMENT_ACCESS, MODULE_SYSTEM, JNDI_INJECTION ->
				// WALA's call-graph approach needs JDK methods inside the analysis scope to
				// trace a path from student code to a forbidden API. For these categories the
				// forbidden APIs (Runtime.load, ManagementFactory, java.lang.Module,
				// javax.naming, …) live in JDK packages outside the application analysis
				// scope. ArchUnit's class-level scan does see them — delegate.
				de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitTestCase.archunitBuilder()
						.javaArchitectureTestCaseSupported(
								(JavaArchitectureTestCaseSupported) this.architectureTestCaseSupported)
						.javaClasses(this.javaClasses).allowedPackages(this.allowedPackages)
						.allowedClasses(exemptClasses).testClassNames(getTestClassNames())
						.supervisedPackage(getSupervisedPackage())
						.supervisedScopeWasDerived(isSupervisedScopeWasDerived()).build()
						.executeArchitectureTestCase(architectureMode, aopMode);
			default -> throw new SecurityException(
					Messages.localized("security.common.unsupported.operation", this.architectureTestCaseSupported));
			}
			return Optional.empty();
		} catch (AssertionError ae) {
			try {
				JavaArchitectureTestCase.parseErrorMessage(ae, getTestClassNames());
			} catch (SecurityException parsed) {
				return Optional.of(parsed);
			}
			// A WALA rule raises an AssertionError only for a detected violation. If
			// parseErrorMessage did not re-throw it as a SecurityException, fail closed by
			// surfacing the violation rather than silently treating it as a clean pass.
			return Optional.of(new SecurityException(ae.getMessage(), ae));
		} catch (SecurityException sec) {
			// The NATIVE_CODE/etc. branch delegates to ArchUnit which throws
			// SecurityException
			// directly. Preserve and cache.
			return Optional.of(sec);
		}
	}

	/**
	 * Hashes the complete Ares, WALA and ArchUnit code sources. A verdict depends
	 * on all three implementations, so changing either analysis engine must
	 * invalidate a PASS produced by an older engine. Directory modification times
	 * are insufficient because recompilation overwrites existing class files
	 * without necessarily changing the directory entry. If a code source cannot be
	 * read, a process-local random value safely disables cross-process verdict
	 * reuse.
	 */
	@Nonnull
	private static String implementationFingerprint() {
		try {
			return implementationFingerprint(codeSourceOf(JavaWalaTestCase.class),
					codeSourceOf(com.ibm.wala.ipa.callgraph.CallGraph.class),
					codeSourceOf(com.tngtech.archunit.core.domain.JavaClasses.class));
		} catch (Exception unreadableCodeSource) {
			byte[] random = new byte[32];
			SECURE_RANDOM.nextBytes(random);
			return sha256Hex(random);
		}
	}

	@Nonnull
	private static Path codeSourceOf(@Nonnull Class<?> implementationClass) throws java.net.URISyntaxException {
		return Paths.get(implementationClass.getProtectionDomain().getCodeSource().getLocation().toURI());
	}

	@Nonnull
	static String implementationFingerprint(@Nonnull Path... codeSources) throws IOException {
		StringBuilder combinedFingerprint = new StringBuilder();
		for (int index = 0; index < codeSources.length; index++) {
			combinedFingerprint.append(index).append('#').append(codeSourceFingerprint(codeSources[index])).append(';');
		}
		return sha256Hex(combinedFingerprint.toString());
	}

	@Nonnull
	private static String codeSourceFingerprint(@Nonnull Path codeSource) throws IOException {
		if (Files.isRegularFile(codeSource)) {
			return sha256Hex(Files.readAllBytes(codeSource));
		}
		try (Stream<Path> compiledClasses = Files.walk(codeSource)) {
			String contentIdentity = compiledClasses.filter(Files::isRegularFile)
					.filter(path -> path.getFileName().toString().endsWith(".class")) //$NON-NLS-1$
					.sorted().map(path -> codeSource.relativize(path) + "#" + hashFile(path)) //$NON-NLS-1$
					.collect(Collectors.joining(";")); //$NON-NLS-1$
			return sha256Hex(contentIdentity);
		}
	}

	/**
	 * Hashes one compiled Ares class file with SHA-256.
	 *
	 * @param path the class file
	 * @return the digest as hexadecimal text
	 * @throws SecurityException if the file cannot be read
	 */
	@Nonnull
	private static String hashFile(@Nonnull Path path) {
		try {
			return sha256Hex(Files.readAllBytes(path));
		} catch (IOException unreadableClass) {
			throw new SecurityException(
					Messages.localized("security.architecture.wala.ares.class.fingerprint.failed", path),
					unreadableClass);
		}
	}

	private void checkWalaRule(WalaRule rule, CallGraph callGraph, Set<ClassPermission> exemptClasses) {
		rule.checkDirectAccesses(javaClasses, exemptClasses, callGraph.getClassHierarchy());
		rule.check(callGraph, exemptClasses);
	}
	// </editor-fold>

	// <editor-fold desc="Builder">

	/**
	 * Creates a new builder instance for constructing JavaArchitectureTestCase
	 * objects.
	 *
	 * @since 2.0.0
	 * @author Sarp Sahinalp
	 * @return A new Builder instance
	 */
	@Nonnull
	public static JavaWalaTestCase.Builder walaBuilder() {
		return new JavaWalaTestCase.Builder();
	}

	/**
	 * Builder for the Java architecture test case.
	 */
	public static class Builder {
		@Nullable
		private JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported;
		@Nullable
		private JavaClasses javaClasses;
		@Nullable
		private CallGraph callGraph;
		@Nullable
		private Set<PackagePermission> allowedPackages;
		@Nonnull
		private Set<ClassPermission> allowedClasses = Set.of();
		/** The binary names of the test classes; empty unless set. */
		@Nonnull
		private Set<String> testClassNames = Set.of();
		@Nullable
		private String supervisedPackage;
		private boolean supervisedScopeWasDerived;

		/**
		 * Records the test classes the supervised code may not depend on.
		 *
		 * @param testClassNames the binary names of the test classes
		 * @return this builder
		 */
		@Nonnull
		public JavaWalaTestCase.Builder testClassNames(@Nonnull Set<String> testClassNames) {
			this.testClassNames = Objects.requireNonNull(testClassNames, "testClassNames must not be null");
			return this;
		}

		/**
		 * Records the scope the generated test asks for at runtime.
		 *
		 * @param supervisedPackage the supervised scope
		 * @return this builder
		 */
		@Nonnull
		public JavaWalaTestCase.Builder supervisedPackage(@Nullable String supervisedPackage) {
			this.supervisedPackage = supervisedPackage;
			return this;
		}

		/**
		 * Records whether that scope was derived rather than pinned, which decides
		 * whether the generated test checks it against the whole compiled output.
		 *
		 * @param supervisedScopeWasDerived whether the scope was derived
		 * @return this builder
		 */
		@Nonnull
		public JavaWalaTestCase.Builder supervisedScopeWasDerived(boolean supervisedScopeWasDerived) {
			this.supervisedScopeWasDerived = supervisedScopeWasDerived;
			return this;
		}

		/**
		 * Sets the architecture test case type supported by this instance.
		 *
		 * @since 2.0.0
		 * @author Sarp Sahinalp
		 * @param javaArchitectureTestCaseSupported The type of architecture test case
		 *                                          to support
		 * @return This builder instance for method chaining
		 * @throws SecurityException if the parameter is null
		 */
		@Nonnull
		public JavaWalaTestCase.Builder javaArchitectureTestCaseSupported(
				@Nonnull JavaArchitectureTestCaseSupported javaArchitectureTestCaseSupported) {
			this.javaArchitectureTestCaseSupported = Objects.requireNonNull(javaArchitectureTestCaseSupported,
					"javaArchitecturalTestCaseSupported must not be null");
			return this;
		}

		/**
		 * Sets the Java classes to be analysed by this architecture test case.
		 *
		 * @since 2.0.0
		 * @author Sarp Sahinalp
		 * @param javaClasses Collection of Java classes for analysis
		 * @return This builder instance for method chaining
		 */
		@Nonnull
		public JavaWalaTestCase.Builder javaClasses(@Nonnull JavaClasses javaClasses) {
			this.javaClasses = Objects.requireNonNull(javaClasses, "javaClasses must not be null");
			return this;
		}

		/**
		 * Sets the call graph to be used for analysis. Required for WALA mode but not
		 * for ARCHUNIT mode.
		 *
		 * @since 2.0.0
		 * @author Sarp Sahinalp
		 * @param callGraph Call graph representing method relationships
		 * @return This builder instance for method chaining
		 */
		@Nonnull
		public JavaWalaTestCase.Builder callGraph(@Nullable CallGraph callGraph) {
			this.callGraph = callGraph;
			return this;
		}

		/**
		 * Sets the allowed package permissions.
		 *
		 * @since 2.0.0
		 * @author Sarp Sahinalp
		 * @param allowedPackages Set of package permissions that should be allowed
		 * @return This builder instance for method chaining
		 */
		@Nonnull
		public JavaWalaTestCase.Builder allowedPackages(@Nonnull Set<PackagePermission> allowedPackages) {
			this.allowedPackages = Objects.requireNonNull(allowedPackages, "allowedPackages must not be null");
			return this;
		}

		/**
		 * Sets the allowed (exempt) class permissions.
		 *
		 * @since 2.0.0
		 * @author Markus Paulsen
		 * @param allowedClasses Set of class permissions exempt from the rules
		 * @return This builder instance for method chaining
		 */
		@Nonnull
		public JavaWalaTestCase.Builder allowedClasses(@Nonnull Set<ClassPermission> allowedClasses) {
			this.allowedClasses = Objects.requireNonNull(allowedClasses, "allowedClasses must not be null");
			return this;
		}

		/**
		 * Builds and returns a new JavaArchitectureTestCase instance with the
		 * configured properties.
		 *
		 * @since 2.0.0
		 * @author Sarp Sahinalp
		 * @return A new JavaArchitectureTestCase instance
		 * @throws SecurityException if required parameters are missing
		 */
		@Nonnull
		public JavaWalaTestCase build() {
			return new JavaWalaTestCase(
					Objects.requireNonNull(javaArchitectureTestCaseSupported,
							"javaArchitecturalTestCaseSupported must not be null"),
					Objects.requireNonNull(allowedPackages, "allowedPackages must not be null"),
					Objects.requireNonNull(javaClasses, "javaClasses must not be null"),
					Objects.requireNonNull(callGraph, "callGraph must not be null"), allowedClasses, testClassNames,
					supervisedPackage, supervisedScopeWasDerived);
		}
	}
	// </editor-fold>
}
