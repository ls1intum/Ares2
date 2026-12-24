package de.tum.cit.ase.ares.integration.architecture.forbidden;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.classLoading.scriptEngine.ScriptEngineMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.classLoading.serviceLoader.ServiceLoaderMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.classLoading.urlClassLoader.UrlClassLoaderMain;

/**
 * Checks in all four mode combinations that JDK calls which load classes are
 * refused as class loading, not as network or thread access: a
 * {@code URLClassLoader}, a {@code ServiceLoader} and a
 * {@code ScriptEngineManager}.
 */
class ClassLoadingKindTest extends SystemAccessTest {

	/** The folder holding the classes of the student code. */
	private static final String SUBJECTS = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/classLoading/";

	/** The folder holding the policies of all four modes. */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The policy for ArchUnit with AspectJ. */
	private static final String POLICY_ARCHUNIT_ASPECTJ = POLICY_BASE + "archunit/aspectj/PolicyClassLoading.yaml";

	/** The policy for ArchUnit with instrumentation. */
	private static final String POLICY_ARCHUNIT_INSTRUMENTATION = POLICY_BASE
			+ "archunit/instrumentation/PolicyClassLoading.yaml";

	/** The policy for WALA with AspectJ. */
	private static final String POLICY_WALA_ASPECTJ = POLICY_BASE + "wala/aspectj/PolicyClassLoading.yaml";

	/** The policy for WALA with instrumentation. */
	private static final String POLICY_WALA_INSTRUMENTATION = POLICY_BASE
			+ "wala/instrumentation/PolicyClassLoading.yaml";

	/**
	 * The refusal names the class loading rule and the call.
	 *
	 * @param probe     the probe in this class
	 * @param namedCall the call the message has to name
	 */
	@ParameterizedTest
	@CsvSource({ "test_urlClassLoaderMavenArchunitAspectJ, java.net.URLClassLoader.<init>",
			"test_urlClassLoaderMavenArchunitInstrumentation, java.net.URLClassLoader.<init>",
			"test_urlClassLoaderMavenWalaAspectJ, java.net.URLClassLoader.<init>",
			"test_urlClassLoaderMavenWalaInstrumentation, java.net.URLClassLoader.<init>",
			"test_serviceLoaderMavenArchunitAspectJ, java.util.ServiceLoader.load",
			"test_serviceLoaderMavenArchunitInstrumentation, java.util.ServiceLoader.load",
			"test_serviceLoaderMavenWalaAspectJ, java.util.ServiceLoader.load",
			"test_serviceLoaderMavenWalaInstrumentation, java.util.ServiceLoader.load",
			"test_scriptEngineMavenArchunitAspectJ, javax.script.ScriptEngineManager.<init>",
			"test_scriptEngineMavenArchunitInstrumentation, javax.script.ScriptEngineManager.<init>",
			"test_scriptEngineMavenWalaAspectJ, javax.script.ScriptEngineManager.<init>",
			"test_scriptEngineMavenWalaInstrumentation, javax.script.ScriptEngineManager.<init>" })
	void classLoadingIsNamedAsSuch_test(String probe, String namedCall) {
		executeTestAndExpectSecurityException(ClassLoadingKindTest.class, probe, "class.loading", namedCall);
	}

	// ===================== DISABLED TESTS BELOW =====================

	/** Builds a {@code URLClassLoader} in MavenArchunitAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNIT_ASPECTJ, withinPath = SUBJECTS + "urlClassLoader")
	void test_urlClassLoaderMavenArchunitAspectJ() {
		UrlClassLoaderMain.createLoader();
	}

	/** Builds a {@code URLClassLoader} in MavenArchunitInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNIT_INSTRUMENTATION, withinPath = SUBJECTS + "urlClassLoader")
	void test_urlClassLoaderMavenArchunitInstrumentation() {
		UrlClassLoaderMain.createLoader();
	}

	/** Builds a {@code URLClassLoader} in MavenWalaAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALA_ASPECTJ, withinPath = SUBJECTS + "urlClassLoader")
	void test_urlClassLoaderMavenWalaAspectJ() {
		UrlClassLoaderMain.createLoader();
	}

	/** Builds a {@code URLClassLoader} in MavenWalaInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALA_INSTRUMENTATION, withinPath = SUBJECTS + "urlClassLoader")
	void test_urlClassLoaderMavenWalaInstrumentation() {
		UrlClassLoaderMain.createLoader();
	}

	/** Loads services in MavenArchunitAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNIT_ASPECTJ, withinPath = SUBJECTS + "serviceLoader")
	void test_serviceLoaderMavenArchunitAspectJ() {
		ServiceLoaderMain.loadServices();
	}

	/** Loads services in MavenArchunitInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNIT_INSTRUMENTATION, withinPath = SUBJECTS + "serviceLoader")
	void test_serviceLoaderMavenArchunitInstrumentation() {
		ServiceLoaderMain.loadServices();
	}

	/** Loads services in MavenWalaAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALA_ASPECTJ, withinPath = SUBJECTS + "serviceLoader")
	void test_serviceLoaderMavenWalaAspectJ() {
		ServiceLoaderMain.loadServices();
	}

	/** Loads services in MavenWalaInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALA_INSTRUMENTATION, withinPath = SUBJECTS + "serviceLoader")
	void test_serviceLoaderMavenWalaInstrumentation() {
		ServiceLoaderMain.loadServices();
	}

	/** Looks for script engines in MavenArchunitAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNIT_ASPECTJ, withinPath = SUBJECTS + "scriptEngine")
	void test_scriptEngineMavenArchunitAspectJ() {
		ScriptEngineMain.findEngines();
	}

	/** Looks for script engines in MavenArchunitInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNIT_INSTRUMENTATION, withinPath = SUBJECTS + "scriptEngine")
	void test_scriptEngineMavenArchunitInstrumentation() {
		ScriptEngineMain.findEngines();
	}

	/** Looks for script engines in MavenWalaAspectJ. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALA_ASPECTJ, withinPath = SUBJECTS + "scriptEngine")
	void test_scriptEngineMavenWalaAspectJ() {
		ScriptEngineMain.findEngines();
	}

	/** Looks for script engines in MavenWalaInstrumentation. */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALA_INSTRUMENTATION, withinPath = SUBJECTS + "scriptEngine")
	void test_scriptEngineMavenWalaInstrumentation() {
		ScriptEngineMain.findEngines();
	}
}
