package de.tum.cit.ase.ares.integration.aop.allowed;

import org.junit.jupiter.api.Assertions;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.resources.ResourceReadMain;

/**
 * Checks that reading a class-path resource by a name that no rule lists is
 * refused through the class loader in every mode, and through the class where
 * that call is intercepted. A resource is checked by its name as a path, as for
 * any other file; Ares does not ask a class loader where a resource lies, since
 * that question can run unchecked code. Allowed resource reads are not covered.
 */
class ResourceReadTest {

	/**
	 * The folder holding the policies of all four modes.
	 */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/**
	 * Where the supervised subject's classes are.
	 */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/fileSystem/resources";

	/**
	 * The policy allowing to read data.txt for ArchunitAspectJ.
	 */
	private static final String POLICY_ARCHUNITASPECTJ = POLICY_BASE + "archunit/aspectj/PolicyResourceRead.yaml";

	/**
	 * The policy allowing to read data.txt for ArchunitInstrumentation.
	 */
	private static final String POLICY_ARCHUNITINSTRUMENTATION = POLICY_BASE
			+ "archunit/instrumentation/PolicyResourceRead.yaml";

	/**
	 * The policy allowing to read data.txt for WalaAspectJ.
	 */
	private static final String POLICY_WALAASPECTJ = POLICY_BASE + "wala/aspectj/PolicyResourceRead.yaml";

	/**
	 * The policy allowing to read data.txt for WalaInstrumentation.
	 */
	private static final String POLICY_WALAINSTRUMENTATION = POLICY_BASE
			+ "wala/instrumentation/PolicyResourceRead.yaml";

	/**
	 * Another resource beside it is refused through the class loader in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassLoaderMavenArchunitAspectJ() {
		Assertions.assertThrows(SecurityException.class, () -> ResourceReadMain.readThroughClassLoader("other.txt"));
	}

	/**
	 * Another resource beside it is refused through the class in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassMavenArchunitInstrumentation() {
		Assertions.assertThrows(SecurityException.class, () -> ResourceReadMain.readThroughClass("other.txt"));
	}

	/**
	 * Another resource beside it is refused through the class loader in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassLoaderMavenArchunitInstrumentation() {
		Assertions.assertThrows(SecurityException.class, () -> ResourceReadMain.readThroughClassLoader("other.txt"));
	}

	/**
	 * Another resource beside it is refused through the class loader in
	 * WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassLoaderMavenWalaAspectJ() {
		Assertions.assertThrows(SecurityException.class, () -> ResourceReadMain.readThroughClassLoader("other.txt"));
	}

	/**
	 * Another resource beside it is refused through the class in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassMavenWalaInstrumentation() {
		Assertions.assertThrows(SecurityException.class, () -> ResourceReadMain.readThroughClass("other.txt"));
	}

	/**
	 * Another resource beside it is refused through the class loader in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassLoaderMavenWalaInstrumentation() {
		Assertions.assertThrows(SecurityException.class, () -> ResourceReadMain.readThroughClassLoader("other.txt"));
	}
}
