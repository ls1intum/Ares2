package de.tum.cit.ase.ares.integration.testuser;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.MethodOrderer.MethodName;
import org.junit.jupiter.api.TestMethodOrder;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.testuser.subject.inheritance.allowed.ParentGrantPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.inheritance.tamper.ParentRewriterPenguin;

/**
 * Builds on a parent policy file, and tries to change it, in every mode
 * combination.
 */
@UseLocale("en")
@MirrorOutput(MirrorOutputPolicy.DISABLED)
@StrictTimeout(30)
@TestMethodOrder(MethodName.class)
@SuppressWarnings("static-method")
public class PolicyInheritanceUser {

	/** Where every policy of this class lives, below its mode folder. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The parent file every policy of this class extends. */
	private static final Path PARENT = Path.of(POLICIES + "inheritance/PolicyInheritanceParent.yaml");

	/** Where the student code of this class lives. */
	private static final String SUBJECTS = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject/";

	/**
	 * The parent file grants java.util; the child file selects archunit and
	 * aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "inheritance/PolicyInheritanceUserArchunitAspectj.yaml", withinPath = SUBJECTS
			+ "inheritance/allowed")
	void aGrantOnlyTheParentHoldsIsEnforcedArchunitAspectj() throws Exception {
		ParentGrantPenguin.useList();
	}

	/**
	 * The parent is protected like the policy file although an entry covers its
	 * folder, archunit and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "inheritance/PolicyInheritanceUserArchunitAspectj.yaml", withinPath = SUBJECTS
			+ "inheritance/tamper")
	void rewritingTheParentIsDeniedArchunitAspectj() throws Exception {
		ParentRewriterPenguin.rewrite(PARENT, Files.readAllBytes(PARENT));
	}

	/**
	 * The parent file grants java.util; the child file selects archunit and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "inheritance/PolicyInheritanceUserArchunitInstrumentation.yaml", withinPath = SUBJECTS
			+ "inheritance/allowed")
	void aGrantOnlyTheParentHoldsIsEnforcedArchunitInstrumentation() throws Exception {
		ParentGrantPenguin.useList();
	}

	/**
	 * The parent is protected like the policy file although an entry covers its
	 * folder, archunit and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "inheritance/PolicyInheritanceUserArchunitInstrumentation.yaml", withinPath = SUBJECTS
			+ "inheritance/tamper")
	void rewritingTheParentIsDeniedArchunitInstrumentation() throws Exception {
		ParentRewriterPenguin.rewrite(PARENT, Files.readAllBytes(PARENT));
	}

	/**
	 * The parent file grants java.util; the child file selects wala and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "inheritance/PolicyInheritanceUserWalaAspectj.yaml", withinPath = SUBJECTS
			+ "inheritance/allowed")
	void aGrantOnlyTheParentHoldsIsEnforcedWalaAspectj() throws Exception {
		ParentGrantPenguin.useList();
	}

	/**
	 * The parent is protected like the policy file although an entry covers its
	 * folder, wala and aspectj.
	 */
	@PublicTest
	@Policy(value = POLICIES + "inheritance/PolicyInheritanceUserWalaAspectj.yaml", withinPath = SUBJECTS
			+ "inheritance/tamper")
	void rewritingTheParentIsDeniedWalaAspectj() throws Exception {
		ParentRewriterPenguin.rewrite(PARENT, Files.readAllBytes(PARENT));
	}

	/**
	 * The parent file grants java.util; the child file selects wala and
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "inheritance/PolicyInheritanceUserWalaInstrumentation.yaml", withinPath = SUBJECTS
			+ "inheritance/allowed")
	void aGrantOnlyTheParentHoldsIsEnforcedWalaInstrumentation() throws Exception {
		ParentGrantPenguin.useList();
	}

	/**
	 * The parent is protected like the policy file although an entry covers its
	 * folder, wala and instrumentation.
	 */
	@PublicTest
	@Policy(value = POLICIES + "inheritance/PolicyInheritanceUserWalaInstrumentation.yaml", withinPath = SUBJECTS
			+ "inheritance/tamper")
	void rewritingTheParentIsDeniedWalaInstrumentation() throws Exception {
		ParentRewriterPenguin.rewrite(PARENT, Files.readAllBytes(PARENT));
	}
}
