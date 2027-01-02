package de.tum.cit.ase.ares.api.architecture.java.wala;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;

import com.ibm.wala.ipa.callgraph.CallGraph;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.architecture.java.JavaArchitectureTestCaseSupported;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ClassPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.PackagePermission;

class JavaWalaTestCaseCacheTest {
	@TempDir
	Path temporaryDirectory;

	@Test
	void testImplementationFingerprintChangesWhenExistingClassIsOverwritten() throws IOException {
		Path apiRoot = temporaryDirectory.resolve(Path.of("de", "tum", "cit", "ase", "ares", "api"));
		Files.createDirectories(apiRoot);
		Path classFile = apiRoot.resolve("Rule.class");
		Files.writeString(classFile, "first implementation");
		String firstFingerprint = JavaWalaTestCase.implementationFingerprint(temporaryDirectory);

		Files.writeString(classFile, "second implementation");
		String secondFingerprint = JavaWalaTestCase.implementationFingerprint(temporaryDirectory);

		Assertions.assertNotEquals(firstFingerprint, secondFingerprint);
	}

	@Test
	void testImplementationFingerprintChangesWhenEitherArchitectureEngineChanges() throws IOException {
		Path aresCodeSource = Files.createDirectory(temporaryDirectory.resolve("ares"));
		Path walaCodeSource = temporaryDirectory.resolve("wala.jar");
		Path archUnitCodeSource = temporaryDirectory.resolve("archunit.jar");
		Files.writeString(walaCodeSource, "first WALA implementation");
		Files.writeString(archUnitCodeSource, "first ArchUnit implementation");
		String original = JavaWalaTestCase.implementationFingerprint(aresCodeSource, walaCodeSource,
				archUnitCodeSource);

		Files.writeString(walaCodeSource, "second WALA implementation");
		String changedWala = JavaWalaTestCase.implementationFingerprint(aresCodeSource, walaCodeSource,
				archUnitCodeSource);
		Files.writeString(archUnitCodeSource, "second ArchUnit implementation");
		String changedArchUnit = JavaWalaTestCase.implementationFingerprint(aresCodeSource, walaCodeSource,
				archUnitCodeSource);

		Assertions.assertNotEquals(original, changedWala);
		Assertions.assertNotEquals(changedWala, changedArchUnit);
	}

	@Test
	void testSignedStoreReplaysPassAndViolationAndRejectsTampering() throws Exception {
		Path cache = temporaryDirectory.resolve("outcomes.v3");
		Path lock = temporaryDirectory.resolve("outcomes.v3.lock");
		byte[] secret = "test-secret-with-sufficient-entropy".getBytes(java.nio.charset.StandardCharsets.UTF_8);
		Map<String, Optional<String>> outcomes = Map.of("pass", Optional.empty(), "violation", Optional.of("blocked"));

		WalaOutcomeCacheStore.mergeAndSave(cache, lock, secret, outcomes);
		assertOutcomes(outcomes, WalaOutcomeCacheStore.load(cache, secret));
		Files.writeString(cache, Files.readString(cache) + "tampered");
		Assertions.assertTrue(WalaOutcomeCacheStore.load(cache, secret).isEmpty());
	}

	@Test
	void testConcurrentWritersMergeWithoutLosingVerdicts() throws Exception {
		Path cache = temporaryDirectory.resolve("concurrent.v3");
		Path lock = temporaryDirectory.resolve("concurrent.v3.lock");
		byte[] secret = "shared-concurrent-secret".getBytes(java.nio.charset.StandardCharsets.UTF_8);
		var executor = Executors.newFixedThreadPool(6);
		try {
			for (int index = 0; index < 24; index++) {
				int entry = index;
				executor.submit(() -> {
					try {
						WalaOutcomeCacheStore.mergeAndSave(cache, lock, secret, Map.of("key-" + entry,
								entry % 2 == 0 ? Optional.empty() : Optional.of("blocked-" + entry)));
					} catch (Exception failure) {
						throw new IllegalStateException(failure);
					}
				});
			}
		} finally {
			executor.shutdown();
			Assertions.assertTrue(executor.awaitTermination(20, TimeUnit.SECONDS));
		}
		Map<String, Optional<String>> persisted = WalaOutcomeCacheStore.load(cache, secret);
		Assertions.assertEquals(24, persisted.size());
		Assertions.assertEquals(Optional.empty(), persisted.get("key-0"));
		Assertions.assertEquals(Optional.of("blocked-23"), persisted.get("key-23"));
	}

	@Test
	void testClasspathFingerprintChangesForJarAndExplodedClassContent() throws IOException {
		Path jar = Files.writeString(temporaryDirectory.resolve("dependency.jar"), "version-one");
		Path classes = Files.createDirectory(temporaryDirectory.resolve("classes"));
		Path classFile = Files.writeString(classes.resolve("Dependency.class"), "bytecode-one");
		String classpath = jar + java.io.File.pathSeparator + classes;
		String original = JavaWalaTestCase.classpathFingerprint(classpath);

		Files.writeString(jar, "version-two");
		String changedJar = JavaWalaTestCase.classpathFingerprint(classpath);
		Files.writeString(classFile, "bytecode-two");
		String changedClass = JavaWalaTestCase.classpathFingerprint(classpath);

		Assertions.assertNotEquals(original, changedJar);
		Assertions.assertNotEquals(changedJar, changedClass);
	}

	@Test
	void testEnvironmentFingerprintIncludesJdkIdentityLocaleAndSchema() {
		String originalVendor = System.getProperty("java.vendor");
		Locale originalLocale = Locale.getDefault();
		try {
			String original = JavaWalaTestCase.environmentFingerprint();
			System.setProperty("java.vendor", originalVendor + "-changed");
			String changedJdk = JavaWalaTestCase.environmentFingerprint();
			Locale.setDefault(Locale.JAPANESE);
			String changedLocale = JavaWalaTestCase.environmentFingerprint();

			Assertions.assertEquals("6", JavaWalaTestCase.CACHE_SCHEMA_VERSION);
			Assertions.assertNotEquals(original, changedJdk);
			Assertions.assertNotEquals(changedJdk, changedLocale);
		} finally {
			System.setProperty("java.vendor", originalVendor);
			Locale.setDefault(originalLocale);
		}
	}

	private static void assertOutcomes(Map<String, Optional<String>> expected, Map<String, Optional<String>> actual) {
		Assertions.assertEquals(new HashMap<>(expected), new HashMap<>(actual));
	}

	/**
	 * Returns the cache key of a WALA test case over the given classes and
	 * permissions.
	 *
	 * @param packages the permitted package names
	 * @param classes  the exempted class names
	 * @return the cache key
	 */
	private static String cacheKeyFor(Set<String> packages, Set<String> classes) throws Exception {
		return cacheKeyFor(JavaArchitectureTestCaseSupported.PACKAGE_IMPORT, packages, classes);
	}

	/**
	 * Returns the cache key of a WALA test case of the given category over the
	 * given permissions.
	 *
	 * @param supported the category
	 * @param packages  the permitted package names
	 * @param classes   the exempted class names
	 * @return the cache key
	 */
	private static String cacheKeyFor(JavaArchitectureTestCaseSupported supported, Set<String> packages,
			Set<String> classes) throws Exception {
		Set<PackagePermission> allowedPackages = new HashSet<>();
		packages.forEach(name -> allowedPackages.add(new PackagePermission(name)));
		Set<ClassPermission> allowedClasses = new HashSet<>();
		classes.forEach(name -> allowedClasses.add(new ClassPermission(name)));
		JavaWalaTestCase testCase = JavaWalaTestCase.walaBuilder()
				.javaArchitectureTestCaseSupported(supported).allowedPackages(allowedPackages)
				.allowedClasses(allowedClasses).javaClasses(SHARED_CLASSES).callGraph(Mockito.mock(CallGraph.class))
				.build();
		Method cacheKey = JavaWalaTestCase.class.getDeclaredMethod("cacheKey");
		cacheKey.setAccessible(true);
		return (String) cacheKey.invoke(testCase);
	}

	/** The analysed classes shared by the cache-key tests. */
	private static final JavaClasses SHARED_CLASSES = new ClassFileImporter()
			.importClasses(JavaWalaTestCaseCacheTest.class);

	/**
	 * A permitted package named "a,b" does not share a key with packages a and b.
	 */
	@Test
	void testCacheKeyTellsACommaJoinedPackageFromTheSplitOnes() throws Exception {
		Assertions.assertNotEquals(cacheKeyFor(Set.of("a", "b"), Set.of()), cacheKeyFor(Set.of("a,b"), Set.of()));
	}

	/** An exempted class named "a,b" does not share a key with classes a and b. */
	@Test
	void testCacheKeyTellsACommaJoinedExemptionFromTheSplitOnes() throws Exception {
		Assertions.assertNotEquals(cacheKeyFor(Set.of(), Set.of("x.A", "x.B")),
				cacheKeyFor(Set.of(), Set.of("x.A,x.B")));
	}

	/** Equal permissions still share a key, so the cache keeps working. */
	@Test
	void testCacheKeyIsStableForEqualPermissions() throws Exception {
		Assertions.assertEquals(cacheKeyFor(Set.of("a", "b"), Set.of("x.A")),
				cacheKeyFor(Set.of("b", "a"), Set.of("x.A")));
	}

	/** Fixture analysed only by the package-pass-then-joined test. */
	static final class PackageFirstFixture {
	}

	/** Fixture analysed only by the joined-then-package-pass test. */
	static final class PackageSecondFixture {
	}

	/** Fixture analysed only by the exemption-pass-then-joined test. */
	static final class ExemptionFirstFixture {
	}

	/** Fixture analysed only by the joined-then-exemption-pass test. */
	static final class ExemptionSecondFixture {
	}

	/**
	 * The package of the fixtures, which they depend on through their nest host.
	 */
	private static final String OWN_PACKAGE = "de.tum.cit.ase.ares.api.architecture.java.wala";

	/**
	 * Runs the WALA package-import rule over one fixture with the given
	 * permissions.
	 *
	 * @param fixture  the only analysed class, a fresh one per test
	 * @param packages the permitted package names
	 * @param classes  the exempted class names
	 */
	private static void runPackageImport(Class<?> fixture, Set<String> packages, Set<String> classes) {
		Set<PackagePermission> allowedPackages = new HashSet<>();
		packages.forEach(name -> allowedPackages.add(new PackagePermission(name)));
		Set<ClassPermission> allowedClasses = new HashSet<>();
		classes.forEach(name -> allowedClasses.add(new ClassPermission(name)));
		JavaWalaTestCase.walaBuilder()
				.javaArchitectureTestCaseSupported(JavaArchitectureTestCaseSupported.PACKAGE_IMPORT)
				.allowedPackages(allowedPackages).allowedClasses(allowedClasses)
				.javaClasses(new ClassFileImporter().importClasses(fixture)).callGraph(Mockito.mock(CallGraph.class))
				.build().executeArchitectureTestCase("WALA", "ASPECTJ");
	}

	/** A permitted package named "a,b" is not served the cached pass of a and b. */
	@Test
	void testCommaJoinedPackageAfterTheSplitOnesIsNotServedTheirCachedPass() {
		runPackageImport(PackageFirstFixture.class, Set.of("java", OWN_PACKAGE), Set.of());
		Assertions.assertThrows(SecurityException.class,
				() -> runPackageImport(PackageFirstFixture.class, Set.of(OWN_PACKAGE + ",java"), Set.of()));
	}

	/** The packages a and b are not served the cached failure of "a,b". */
	@Test
	void testSplitPackagesAfterTheCommaJoinedOneAreNotServedItsCachedFailure() {
		Assertions.assertThrows(SecurityException.class,
				() -> runPackageImport(PackageSecondFixture.class, Set.of(OWN_PACKAGE + ",java"), Set.of()));
		Assertions.assertDoesNotThrow(
				() -> runPackageImport(PackageSecondFixture.class, Set.of("java", OWN_PACKAGE), Set.of()));
	}

	/** An exempted class named "a,b" is not served the cached pass of a and b. */
	@Test
	void testCommaJoinedExemptionAfterTheSplitOnesIsNotServedTheirCachedPass() {
		String fixture = ExemptionFirstFixture.class.getName();
		runPackageImport(ExemptionFirstFixture.class, Set.of(), Set.of(fixture, "x.Other"));
		Assertions.assertThrows(SecurityException.class,
				() -> runPackageImport(ExemptionFirstFixture.class, Set.of(), Set.of(fixture + ",x.Other")));
	}

	/** The exempted classes a and b are not served the cached failure of "a,b". */
	@Test
	void testSplitExemptionsAfterTheCommaJoinedOneAreNotServedItsCachedFailure() {
		String fixture = ExemptionSecondFixture.class.getName();
		Assertions.assertThrows(SecurityException.class,
				() -> runPackageImport(ExemptionSecondFixture.class, Set.of(), Set.of(fixture + ",x.Other")));
		Assertions.assertDoesNotThrow(
				() -> runPackageImport(ExemptionSecondFixture.class, Set.of(), Set.of(fixture, "x.Other")));
	}

	/**
	 * Policies that permit different packages share every verdict but the one on
	 * package imports, while an exempted class keeps all of them apart.
	 *
	 * @param supported the category
	 * @throws Exception if a key cannot be made
	 */
	@ParameterizedTest
	@EnumSource(JavaArchitectureTestCaseSupported.class)
	void onlyThePackageImportKeyHoldsThePermittedPackages(JavaArchitectureTestCaseSupported supported)
			throws Exception {
		String key = cacheKeyFor(supported, Set.of("a"), Set.of());

		Assertions.assertEquals(supported != JavaArchitectureTestCaseSupported.PACKAGE_IMPORT,
				key.equals(cacheKeyFor(supported, Set.of("b"), Set.of())));
		Assertions.assertNotEquals(key, cacheKeyFor(supported, Set.of("a"), Set.of("x.A")));
	}

	/**
	 * A package-import key is made without looking for the dependencies the classes
	 * reach, while a file-system key includes them. A dependency that cannot be
	 * located is skipped by both, since a class on no class path can be neither
	 * loaded nor run, so neither key is refused.
	 *
	 * @throws Exception if the fixture cannot be compiled or the key not made
	 */
	@Test
	void leavesTheDependenciesOutOfThePackageImportKeyOnly() throws Exception {
		Path project = Files.createDirectories(temporaryDirectory.resolve("dependencyInclusion"));
		Files.writeString(project.resolve("pom.xml"), "<project/>");
		de.tum.cit.ase.ares.testutilities.JavacFixtures.compileSourceTexts(project.resolve("target"), Map.of(
				"p/UsesDependency.java",
				"package p; public class UsesDependency { public static Object use() { return new q.Dependency(); } }",
				"q/Dependency.java", "package q; public class Dependency { public int value() { return 1; } }"));
		JavaClasses user = new ClassFileImporter().importPath(project.resolve("target/classes/p"));

		String packageImportBefore = cacheKeyOf(JavaArchitectureTestCaseSupported.PACKAGE_IMPORT, user);
		String fileSystemBefore = cacheKeyOf(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, user);
		de.tum.cit.ase.ares.testutilities.JavacFixtures.compileSourceTexts(project.resolve("target"), Map.of(
				"p/UsesDependency.java",
				"package p; public class UsesDependency { public static Object use() { return new q.Dependency(); } }",
				"q/Dependency.java", "package q; public class Dependency { public int value() { return 2; } }"));
		String packageImportAfter = cacheKeyOf(JavaArchitectureTestCaseSupported.PACKAGE_IMPORT, user);
		String fileSystemAfter = cacheKeyOf(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, user);

		Assertions.assertEquals(packageImportBefore, packageImportAfter);
		Assertions.assertNotEquals(fileSystemBefore, fileSystemAfter);
	}

	/**
	 * A dependency that cannot be located is skipped when a file-system key is
	 * made, so a class on no class path refuses neither the key nor the test.
	 *
	 * @throws Exception if the fixture cannot be compiled or the key not made
	 */
	@Test
	void makesAFileSystemKeyForADependencyItCannotLocate() throws Exception {
		Path classes = de.tum.cit.ase.ares.testutilities.JavacFixtures.compileSourceTexts(
				Files.createDirectory(temporaryDirectory.resolve("missingDependency")),
				Map.of("p/UsesMissing.java",
						"package p; public class UsesMissing { public static Object use() { return new q.Missing(); } }",
						"q/Missing.java", "package q; public class Missing {}"));
		Files.delete(classes.resolve("q/Missing.class"));
		JavaClasses user = new ClassFileImporter().importPath(classes.resolve("p"));

		Assertions.assertDoesNotThrow(() -> cacheKeyOf(JavaArchitectureTestCaseSupported.FILESYSTEM_INTERACTION, user));
	}

	/**
	 * Returns the cache key of a WALA test case of the given category over the
	 * given classes.
	 *
	 * @param supported the category
	 * @param classes   the analysed classes
	 * @return the cache key
	 * @throws ReflectiveOperationException if the key cannot be made, wrapping what
	 *                                      it throws
	 */
	private static String cacheKeyOf(JavaArchitectureTestCaseSupported supported, JavaClasses classes)
			throws ReflectiveOperationException {
		JavaWalaTestCase testCase = JavaWalaTestCase.walaBuilder().javaArchitectureTestCaseSupported(supported)
				.allowedPackages(Set.of()).allowedClasses(Set.of()).javaClasses(classes)
				.callGraph(Mockito.mock(CallGraph.class)).build();
		Method cacheKey = JavaWalaTestCase.class.getDeclaredMethod("cacheKey");
		cacheKey.setAccessible(true);
		return (String) cacheKey.invoke(testCase);
	}

	/**
	 * Runs the given step with the message language set to the given one and puts
	 * the previous language back afterwards.
	 *
	 * @param language the message language to run under
	 * @param step     the step to run
	 * @param <T>      the type of the step's result
	 * @return the step's result
	 */
	private static <T> T inLanguage(Locale language, Supplier<T> step) {
		Locale previous = Locale.getDefault(Locale.Category.DISPLAY);
		Locale.setDefault(Locale.Category.DISPLAY, language);
		try {
			return step.get();
		} finally {
			Locale.setDefault(Locale.Category.DISPLAY, previous);
		}
	}

	/**
	 * Returns the cache key of the shared test case under the given message
	 * language.
	 *
	 * @param language the message language
	 * @return the cache key
	 */
	private static String cacheKeyIn(Locale language) {
		return inLanguage(language, () -> {
			try {
				return cacheKeyFor(Set.of("a"), Set.of());
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
	}

	/**
	 * The message language alone changes the key, since a cached refusal carries
	 * its text, and one language keeps one key, so the cache still works.
	 */
	@Test
	void theMessageLanguageAloneChangesTheCacheKey() {
		Assertions.assertNotEquals(cacheKeyIn(Locale.ENGLISH), cacheKeyIn(Locale.GERMAN));
		Assertions.assertEquals(cacheKeyIn(Locale.GERMAN), cacheKeyIn(Locale.GERMAN));
	}

	/**
	 * A cache file written under English serves nothing for the same check under
	 * German, so a later German run never reads an English refusal from disk.
	 *
	 * @throws Exception if the file cannot be written or read
	 */
	@Test
	void aCacheFileWrittenInEnglishIsNotServedInGerman() throws Exception {
		Path cache = temporaryDirectory.resolve("outcomes.v3");
		Path lock = temporaryDirectory.resolve("outcomes.v3.lock");
		byte[] secret = "test-secret-with-sufficient-entropy".getBytes(java.nio.charset.StandardCharsets.UTF_8);
		WalaOutcomeCacheStore.mergeAndSave(cache, lock, secret,
				Map.of(cacheKeyIn(Locale.ENGLISH), Optional.of("English refusal")));

		Map<String, Optional<String>> loaded = WalaOutcomeCacheStore.load(cache, secret);

		Assertions.assertTrue(loaded.containsKey(cacheKeyIn(Locale.ENGLISH)));
		Assertions.assertFalse(loaded.containsKey(cacheKeyIn(Locale.GERMAN)));
	}

	/** Fixture checked first in English and then in German. */
	static final class LanguageSharedFixture {
	}

	/** Fixture checked in German only. */
	static final class LanguageGermanFixture {
	}

	/**
	 * Returns the refusal of the package-import rule over one fixture under the
	 * given message language.
	 *
	 * @param fixture  the only analysed class
	 * @param language the message language
	 * @return the refusal's text
	 */
	private static String refusalIn(Class<?> fixture, Locale language) {
		return inLanguage(language, () -> Assertions.assertThrows(SecurityException.class,
				() -> runPackageImport(fixture, Set.of(OWN_PACKAGE + ",java"), Set.of())).getMessage());
	}

	/**
	 * The same refusal checked in English and then in German comes in German the
	 * second time, worded as for a class first checked in German.
	 */
	@Test
	void aRefusalCheckedInEnglishThenGermanComesInGerman() {
		String english = refusalIn(LanguageSharedFixture.class, Locale.ENGLISH);
		String german = refusalIn(LanguageSharedFixture.class, Locale.GERMAN);
		String germanFirst = refusalIn(LanguageGermanFixture.class, Locale.GERMAN);

		Assertions.assertNotEquals(english, german);
		Assertions.assertEquals(germanFirst, german.replace(LanguageSharedFixture.class.getSimpleName(),
				LanguageGermanFixture.class.getSimpleName()));
		Assertions.assertEquals(german, refusalIn(LanguageSharedFixture.class, Locale.GERMAN));
	}
}
