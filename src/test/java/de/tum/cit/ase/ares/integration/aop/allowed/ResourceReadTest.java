package de.tum.cit.ase.ares.integration.aop.allowed;

import java.io.IOException;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.function.Executable;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.resources.ResourceReadMain;

/**
 * Checks how a class-path resource read is checked: by the resource name taken
 * as a path, as for any other file, since asking a class loader where a
 * resource lies can run unchecked code. A name the policy lists is readable
 * through the class, and a name it does not list is refused through the class
 * and through the class loader. With instrumentation the allowed read is not
 * tested.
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
	 * A resource whose name the policy lists is readable through the class, in
	 * ArchunitAspectJ.
	 *
	 * @throws IOException if reading fails
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = WITHIN_PATH)
	void allowedResourceThroughClassMavenArchunitAspectJ() throws IOException {
		Assertions.assertEquals("resource content", ResourceReadMain.readThroughClass("data.txt"));
	}

	/**
	 * A resource whose name the policy does not list is refused through the class,
	 * in ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassMavenArchunitAspectJ() {
		assertRefusesOther(() -> ResourceReadMain.readThroughClass("other.txt"));
	}

	/**
	 * Another resource beside it is refused through the class loader in
	 * ArchunitAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassLoaderMavenArchunitAspectJ() {
		assertRefusesOther(() -> ResourceReadMain.readThroughClassLoader("other.txt"));
	}

	/**
	 * Another resource beside it is refused through the class in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassMavenArchunitInstrumentation() {
		assertRefusesOther(() -> ResourceReadMain.readThroughClass("other.txt"));
	}

	/**
	 * Another resource beside it is refused through the class loader in
	 * ArchunitInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassLoaderMavenArchunitInstrumentation() {
		assertRefusesOther(() -> ResourceReadMain.readThroughClassLoader("other.txt"));
	}

	/**
	 * A resource whose name the policy lists is readable through the class, in
	 * WalaAspectJ.
	 *
	 * @throws IOException if reading fails
	 */
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = WITHIN_PATH)
	void allowedResourceThroughClassMavenWalaAspectJ() throws IOException {
		Assertions.assertEquals("resource content", ResourceReadMain.readThroughClass("data.txt"));
	}

	/**
	 * A resource whose name the policy does not list is refused through the class,
	 * in WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassMavenWalaAspectJ() {
		assertRefusesOther(() -> ResourceReadMain.readThroughClass("other.txt"));
	}

	/**
	 * Another resource beside it is refused through the class loader in
	 * WalaAspectJ.
	 */
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassLoaderMavenWalaAspectJ() {
		assertRefusesOther(() -> ResourceReadMain.readThroughClassLoader("other.txt"));
	}

	/**
	 * Another resource beside it is refused through the class in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassMavenWalaInstrumentation() {
		assertRefusesOther(() -> ResourceReadMain.readThroughClass("other.txt"));
	}

	/**
	 * Another resource beside it is refused through the class loader in
	 * WalaInstrumentation.
	 */
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = WITHIN_PATH)
	void otherResourceRefusedThroughClassLoaderMavenWalaInstrumentation() {
		assertRefusesOther(() -> ResourceReadMain.readThroughClassLoader("other.txt"));
	}

	/**
	 * Checks that reading the unlisted resource is refused, naming it.
	 *
	 * @param read the read by the supervised code
	 */
	private static void assertRefusesOther(Executable read) {
		SecurityException refused = Assertions.assertThrows(SecurityException.class, read);
		Assertions.assertTrue(refused.getMessage().contains("other.txt"), refused::getMessage);
	}
}
