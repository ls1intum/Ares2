package de.tum.cit.ase.ares.integration.architecture.forbidden;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.lazyImage.LazyImageMain;

/**
 * Checks that the static analysis counts a lazy value of Swing as reflection,
 * since the JDK creates an object of any class it names.
 */
class LazyImageStaticTest extends SystemAccessTest {

	/** The folder of the policies. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The folder of the student code. */
	private static final String WITHIN = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/lazyImage";

	/** Expects the refusal in MavenArchunitAspectJ. */
	@Test
	void test_lazyImageMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(LazyImageStaticTest.class, "test_lazyImageMavenArchunitAspectJ",
				"reflection.uses", "ProxyLazyValue");
	}

	/** Expects the refusal in MavenArchunitInstrumentation. */
	@Test
	void test_lazyImageMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(LazyImageStaticTest.class, "test_lazyImageMavenArchunitInstrumentation",
				"reflection.uses", "ProxyLazyValue");
	}

	/** Expects the refusal in MavenWalaAspectJ. */
	@Test
	void test_lazyImageMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(LazyImageStaticTest.class, "test_lazyImageMavenWalaAspectJ",
				"reflection.uses", "ProxyLazyValue");
	}

	/** Expects the refusal in MavenWalaInstrumentation. */
	@Test
	void test_lazyImageMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(LazyImageStaticTest.class, "test_lazyImageMavenWalaInstrumentation",
				"reflection.uses", "ProxyLazyValue");
	}

	/** Creates the lazy value in MavenArchunitAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_lazyImageMavenArchunitAspectJ() {
		LazyImageMain.createIcon();
	}

	/** Creates the lazy value in MavenArchunitInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_lazyImageMavenArchunitInstrumentation() {
		LazyImageMain.createIcon();
	}

	/** Creates the lazy value in MavenWalaAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_lazyImageMavenWalaAspectJ() {
		LazyImageMain.createIcon();
	}

	/** Creates the lazy value in MavenWalaInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyImageAddresses.yaml", withinPath = WITHIN)
	void test_lazyImageMavenWalaInstrumentation() {
		LazyImageMain.createIcon();
	}
}
