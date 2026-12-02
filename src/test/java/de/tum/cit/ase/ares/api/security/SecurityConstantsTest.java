package de.tum.cit.ase.ares.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.testutilities.FreshCopyLoader;

/**
 * Checks the packages Ares trusts on the call stack: the fixed list, and the
 * extra packages a system property may add when Ares starts.
 */
class SecurityConstantsTest {

	/** The binary name of the class under test. */
	private static final String CONSTANTS = SecurityConstants.class.getName();

	/**
	 * Extra packages named in the system property are trusted, each one trimmed,
	 * and an empty or blank item adds nothing.
	 *
	 * @throws ReflectiveOperationException if the fresh copy cannot be read
	 */
	@Test
	void trustsTheExtraPackagesOfTheSystemProperty() throws ReflectiveOperationException {
		Set<Object> fixed = trustedPackagesWithProperty(null);
		Set<Object> trusted = trustedPackagesWithProperty(" org.example.one , ,org.example.two,");

		assertThat(trusted).containsAll(fixed).contains("org.example.one", "org.example.two")
				.doesNotContain("", " ", " org.example.one ").hasSize(fixed.size() + 2);
	}

	/**
	 * Without the system property only the fixed list is trusted.
	 *
	 * @throws ReflectiveOperationException if the fresh copy cannot be read
	 */
	@Test
	void trustsOnlyTheFixedPackagesWithoutTheSystemProperty() throws ReflectiveOperationException {
		Set<Object> trusted = trustedPackagesWithProperty(null);

		assertThat(trusted).contains("de.tum.cit.ase.ares.api", "java.").doesNotContain("org.example.one");
	}

	/**
	 * Starts a fresh copy of the class while the system property has the given
	 * value, and reads the packages that copy trusts. The property is restored
	 * afterwards.
	 *
	 * @param value the value of the property, or {@code null} to leave it unset
	 * @return the trusted packages of the fresh copy
	 * @throws ReflectiveOperationException if the fresh copy cannot be read
	 */
	private static Set<Object> trustedPackagesWithProperty(String value) throws ReflectiveOperationException {
		String previous = System.getProperty(AresSystemProperties.ARES_SECURITY_TRUSTED_PACKAGES);
		setProperty(value);
		try {
			Class<?> copy = Class.forName(CONSTANTS, true, new FreshCopyLoader(CONSTANTS));
			Field whitelist = copy.getDeclaredField("STACK_WHITELIST");
			whitelist.setAccessible(true);
			return new HashSet<>((Set<?>) whitelist.get(null));
		} finally {
			setProperty(previous);
		}
	}

	/**
	 * Sets the system property, or removes it for {@code null}.
	 *
	 * @param value the new value
	 */
	private static void setProperty(String value) {
		if (value == null) {
			System.clearProperty(AresSystemProperties.ARES_SECURITY_TRUSTED_PACKAGES);
		} else {
			System.setProperty(AresSystemProperties.ARES_SECURITY_TRUSTED_PACKAGES, value);
		}
	}
}
