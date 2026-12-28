package de.tum.cit.ase.ares.integration.testuser;

import org.junit.jupiter.api.BeforeAll;
import org.mockito.Mockito;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.StrictTimeout;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.mockito.MockitoPenguin;
import de.tum.cit.ase.ares.integration.testuser.subject.presets.outside.BuildFilePenguin;

/**
 * Creates a first mock in the test class, before any student code runs, as the
 * documentation of the MOCKITO preset asks for. Mockito then prepares itself
 * outside the student code.
 */
@UseLocale("en")
@MirrorOutput(MirrorOutputPolicy.DISABLED)
@StrictTimeout(30)
@SuppressWarnings("static-method")
public class MockitoFirstUseUser {

	/** Where every policy of this class lives, below its mode folder. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** Where the student code of this class lives. */
	private static final String SUBJECTS = "test-classes/de/tum/cit/ase/ares/integration/testuser/subject/presets/";

	/** Lets Mockito prepare itself before the student code uses it. */
	@BeforeAll
	static void prepareMockito() {
		Mockito.mock(Object.class);
	}

	/** Student code mocks an interface, ArchunitAspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "mockito", presets = { SecurityPolicyPreset.MOCKITO })
	void mocksArchunitAspectj() throws Exception {
		MockitoPenguin.use();
	}

	/** Reading the build file stays denied, ArchunitAspectj. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "outside", presets = { SecurityPolicyPreset.MOCKITO })
	void stopsAtItsEdgeArchunitAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** Student code mocks an interface, ArchunitInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "mockito", presets = { SecurityPolicyPreset.MOCKITO })
	void mocksArchunitInstrumentation() throws Exception {
		MockitoPenguin.use();
	}

	/** Reading the build file stays denied, ArchunitInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "outside", presets = { SecurityPolicyPreset.MOCKITO })
	void stopsAtItsEdgeArchunitInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** Student code mocks an interface, WalaAspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "mockito", presets = { SecurityPolicyPreset.MOCKITO })
	void mocksWalaAspectj() throws Exception {
		MockitoPenguin.use();
	}

	/** Reading the build file stays denied, WalaAspectj. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "outside", presets = { SecurityPolicyPreset.MOCKITO })
	void stopsAtItsEdgeWalaAspectj() throws Exception {
		BuildFilePenguin.readBuildFile();
	}

	/** Student code mocks an interface, WalaInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "mockito", presets = { SecurityPolicyPreset.MOCKITO })
	void mocksWalaInstrumentation() throws Exception {
		MockitoPenguin.use();
	}

	/** Reading the build file stays denied, WalaInstrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyPresetEvidenceUser.yaml", withinPath = SUBJECTS
			+ "outside", presets = { SecurityPolicyPreset.MOCKITO })
	void stopsAtItsEdgeWalaInstrumentation() throws Exception {
		BuildFilePenguin.readBuildFile();
	}
}
