package de.tum.cit.ase.ares.api.architecture.java.wala;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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

	/** The analysed classes shared by the cache-key tests. */
	private static final JavaClasses SHARED_CLASSES = new ClassFileImporter()
			.importClasses(JavaWalaTestCaseCacheTest.class);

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
