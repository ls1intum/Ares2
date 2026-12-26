package de.tum.cit.ase.ares.api.securitytest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.architecture.java.wala.WalaPathClassification;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Verifies the reserved-package guard rejects exactly the trusted
 * infrastructure namespaces and leaves legitimate supervised packages
 * (including Ares' own integration-test subjects under
 * {@code de.tum.cit.ase.ares.integration.*} and the pinned
 * {@code de.tum.cit.ase.ares}) untouched.
 */
class ReservedPackageGuardTest {

	@Test
	void rejectsTrustedInfrastructurePrefixes() {
		assertThat(ReservedPackageGuard.reservedPrefixOf("de.tum.cit.ase.ares.api.evil"))
				.isEqualTo("de.tum.cit.ase.ares.api.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("org.aspectj.weaver")).isEqualTo("org.aspectj.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("net.bytebuddy.dynamic")).isEqualTo("net.bytebuddy.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("com.ibm.wala.ipa")).isEqualTo("com.ibm.wala.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("com.tngtech.archunit.core"))
				.isEqualTo("com.tngtech.archunit.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("jdk.internal.misc")).isEqualTo("jdk.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("javax.activation")).isEqualTo("javax.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("com.sun.example")).isEqualTo("com.sun.");
	}

	/**
	 * Version 3 restores the Ares 1 breadth: the test harness and Ares' other
	 * non-shaded dependencies are reserved again, so a submission cannot shadow the
	 * classes that run or judge it.
	 */
	@Test
	void rejectsTheRestoredHarnessAndDependencyPrefixes() {
		assertThat(ReservedPackageGuard.reservedPrefixOf("org.junit.jupiter.api.Assertions")).isEqualTo("org.junit.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("junit.framework.TestCase")).isEqualTo("junit.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("org.opentest4j.AssertionFailedError"))
				.isEqualTo("org.opentest4j.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("org.assertj.core.api.Assertions")).isEqualTo("org.assertj.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("com.fasterxml.jackson.databind.ObjectMapper"))
				.isEqualTo("com.fasterxml.jackson.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("org.yaml.snakeyaml.Yaml")).isEqualTo("org.yaml.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("org.apache.commons.io.FileUtils")).isEqualTo("org.apache.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("de.tum.in.test.api.Deadline"))
				.isEqualTo("de.tum.in.test.api.");
		assertThat(ReservedPackageGuard.reservedPrefixOf("worker.org.gradle.process.internal.worker.GradleWorkerMain"))
				.isEqualTo("worker.org.gradle.");
	}

	/**
	 * A derived scope broad enough to contain a newly reserved dependency now
	 * reports it, so JavaCreator refuses that derived permission.
	 */
	@Test
	void reportsARestoredNamespaceLyingBelowAPackage() {
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("com.github")).isEqualTo("com.github.javaparser.");
	}

	/**
	 * Every canonical reserved prefix is refused, not only the ones sampled in the
	 * tests above, so widening the list cannot leave an addition unenforced by the
	 * guard.
	 */
	@Test
	void reservesEveryCanonicalPrefix() {
		for (String prefix : WalaPathClassification.RESERVED_PACKAGE_PREFIXES) {
			assertThat(ReservedPackageGuard.reservedPrefixOf(prefix + "Example"))
					.as("prefix %s must be reserved", prefix).isEqualTo(prefix);
		}
	}

	/** The package precompile writes its own code into is reserved too. */
	@Test
	void rejectsTheGeneratedPackage() {
		assertThat(ReservedPackageGuard.reservedPrefixOf("de.tum.cit.ase.ares.generated.Fake"))
				.isEqualTo("de.tum.cit.ase.ares.generated.");
		assertThatThrownBy(() -> ReservedPackageGuard.validatePackage("de.tum.cit.ase.ares.generated"))
				.isInstanceOf(SecurityException.class);
	}

	@Test
	void allowsLegitimateAndHarnessPackages() {
		// The harness subjects and the pinned package must NOT be reserved.
		assertThat(ReservedPackageGuard.reservedPrefixOf("de.tum.cit.ase.ares.integration.testuser.subject")).isNull();
		assertThat(ReservedPackageGuard.reservedPrefixOf("de.tum.cit.ase.ares")).isNull();
		assertThat(ReservedPackageGuard.reservedPrefixOf("com.example.student")).isNull();
		assertThat(ReservedPackageGuard.reservedPrefixOf("org.example.classloadingsystem")).isNull();
		assertThat(ReservedPackageGuard.reservedPrefixOf(null)).isNull();
		assertThat(ReservedPackageGuard.reservedPrefixOf("")).isNull();
	}

	@Test
	void validatePackageThrowsOnlyForReserved() {
		assertThatThrownBy(() -> ReservedPackageGuard.validatePackage("de.tum.cit.ase.ares.api.evil"))
				.isInstanceOf(SecurityException.class);
		assertThatCode(() -> ReservedPackageGuard.validatePackage("de.tum.cit.ase.ares.integration.testuser.subject"))
				.doesNotThrowAnyException();
	}

	@Test
	void validateClassNamesThrowsOnReservedDeclaringPackage() {
		assertThatThrownBy(
				() -> ReservedPackageGuard.validateClassNames(List.of("de.tum.cit.ase.ares.api.evil.Smuggled")))
						.isInstanceOf(SecurityException.class);
		assertThatCode(() -> ReservedPackageGuard
				.validateClassNames(List.of("de.tum.cit.ase.ares.integration.testuser.subject.helloWorld.Penguin")))
						.doesNotThrowAnyException();
	}

	/**
	 * The complement of the guard above, and the one a package permission needs.
	 * Permissions are matched as prefixes, so permitting a package permits
	 * everything below it: a derived scope of de.tum.cit is refused by neither the
	 * reserved check nor the coverage check, yet it carries Ares' own namespace
	 * with it.
	 */
	@Test
	void reportsTheReservedNamespaceLyingBelowAPackage() {
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("de.tum.cit")).isEqualTo("de.tum.cit.ase.ares.api.");
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("de.tum.cit.ase.ares"))
				.isEqualTo("de.tum.cit.ase.ares.api.");
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("de")).isEqualTo("de.tum.cit.ase.ares.api.");
	}

	@Test
	void leavesAPackageWithNothingReservedBelowItAlone() {
		// The assignment package and its neighbours contain no trusted namespace, so
		// permitting them grants only the project's own code.
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("de.tum.cit.aet")).isNull();
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("de.tum.cit.ase.ares.integration.testuser")).isNull();
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("assignment")).isNull();
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix(null)).isNull();
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("  ")).isNull();
	}

	@Test
	void comparesOnSegmentBoundariesRatherThanOnText() {
		// de.tum.cit.aetevil merely begins with the letters of de.tum.cit.aet, and
		// de.tum.citadel with those of de.tum.cit; neither contains a reserved
		// namespace, and a bare text comparison would say otherwise.
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("de.tum.citadel")).isNull();
		// A package equal to a reserved prefix is inside it rather than above it, which
		// is the other guard's business and must not be reported here as well.
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("de.tum.cit.ase.ares.api")).isNull();
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("de.tum.cit.ase.ares.api.")).isNull();
	}

	@Test
	void normalisesTheTrailingDotAtBothEnds() {
		// Reserved prefixes carry a trailing dot and package names do not, so both ends
		// are normalised before comparing. "com" is not reserved itself, but com.sun.
		// lies below it, so permitting it would permit that namespace too.
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("com")).isEqualTo("com.sun.");
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("com.")).isEqualTo("com.sun.");
	}

	@Test
	void doesNotReportAPackageThatIsItselfReserved() {
		// "java" normalises to the reserved prefix "java." exactly, so it is inside a
		// trusted namespace rather than above one. That is reservedPrefixOf's business,
		// and reporting it here as well would give one package two different reasons
		// for refusal and a diagnostic that names the wrong problem.
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("java")).isNull();
		assertThat(ReservedPackageGuard.reservedPrefixOf("java")).isEqualTo("java.");
		assertThat(ReservedPackageGuard.ancestorOfReservedPrefix("jdk")).isNull();
		assertThat(ReservedPackageGuard.reservedPrefixOf("jdk")).isEqualTo("jdk.");
	}

	/**
	 * Ordinary helper-package names an exercise may choose are not reserved, so no
	 * project is refused for naming its helpers like this.
	 */
	@Test
	void doesNotReserveOrdinaryHelperPackageNames() {
		assertThat(ReservedPackageGuard.reservedPrefixOf("org.example.helpers.Helper")).isNull();
		assertThat(ReservedPackageGuard.reservedPrefixOf("helpers.Foo")).isNull();
		assertThat(ReservedPackageGuard.reservedPrefixOf("helpers")).isNull();
	}

	/**
	 * A missing list of class names is accepted, since there is nothing to check.
	 */
	@Test
	void validateClassNamesAcceptsNothing() {
		assertThatCode(() -> ReservedPackageGuard.validateClassNames(null)).doesNotThrowAnyException();
	}

	/**
	 * A null entry is skipped and the names after it are still checked: an allowed
	 * one passes and a reserved one is refused with the reserved-package message.
	 */
	@Test
	void validateClassNamesSkipsANullName() {
		assertThatCode(() -> ReservedPackageGuard.validateClassNames(Arrays.asList(null, "com.example.Main")))
				.doesNotThrowAnyException();
		assertThatThrownBy(
				() -> ReservedPackageGuard.validateClassNames(Arrays.asList(null, "de.tum.cit.ase.ares.api.evil.X")))
						.isInstanceOf(SecurityException.class)
						.hasMessage(Messages.localized("security.policy.reserved.package",
								"de.tum.cit.ase.ares.api.evil", "de.tum.cit.ase.ares.api."));
	}

	/**
	 * A class in the default package has no package to check and is accepted.
	 */
	@Test
	void validateClassNamesAcceptsAClassWithoutAPackage() {
		assertThatCode(() -> ReservedPackageGuard.validateClassNames(List.of("Main"))).doesNotThrowAnyException();
	}

	/**
	 * A package written with a trailing dot is reserved exactly like the same
	 * package without it.
	 */
	@Test
	void reservedPrefixOfAcceptsATrailingDot() {
		assertThat(ReservedPackageGuard.reservedPrefixOf("jdk.")).isNotNull()
				.isEqualTo(ReservedPackageGuard.reservedPrefixOf("jdk"));
	}

	/**
	 * A supervised package a policy names may lie above Ares' own packages, but not
	 * above those of a library, whose frames would count as student code.
	 */
	@Test
	void validateNoLibraryBelowRefusesOnlyALibrary() {
		assertThatThrownBy(() -> ReservedPackageGuard.validateNoLibraryBelow("org"))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.policy.package.above.library", "org", "org.aspectj"));
		assertThatThrownBy(() -> ReservedPackageGuard.validateNoLibraryBelow("com"))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.policy.package.above.library", "com", "com.sun"));
		for (String allowed : Arrays.asList(null, "", "org.example", "organisation", "de", "de.tum.cit",
				"de.tum.cit.ase.ares")) {
			assertThatCode(() -> ReservedPackageGuard.validateNoLibraryBelow(allowed)).doesNotThrowAnyException();
		}
	}

	/**
	 * The utility class refuses to be built.
	 *
	 * @throws ReflectiveOperationException if the constructor is missing
	 */
	@Test
	void refusesToBeInstantiated() throws ReflectiveOperationException {
		Constructor<ReservedPackageGuard> constructor = ReservedPackageGuard.class.getDeclaredConstructor();
		constructor.setAccessible(true);
		assertThatThrownBy(constructor::newInstance).isInstanceOf(InvocationTargetException.class).cause()
				.isInstanceOf(IllegalStateException.class)
				.hasMessage(Messages.localized("security.general.utility.initialization", "ReservedPackageGuard"));
	}
}
