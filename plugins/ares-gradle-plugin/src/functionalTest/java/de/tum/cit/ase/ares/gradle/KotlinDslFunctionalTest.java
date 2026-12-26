package de.tum.cit.ase.ares.gradle;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The plugin in a Kotlin DSL build, with the settings as extra properties. */
class KotlinDslFunctionalTest {

	/** The fixture's folder. */
	@TempDir
	Path folder;

	/** The forbidden read fails and the allowed one passes. */
	@Test
	void kotlinBuildBlocksForbiddenAndAllowsAllowed() {
		Fixture fixture = new Fixture(folder)
				.write("src/test/resources/SecurityPolicy.yaml",
						Fixture.policyText("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ"))
				.kotlin()
				.head("plugins {\n    java\n    id(\"de.tum.cit.ase.ares\")\n}\n\nrepositories {\n    mavenCentral()\n}\n\n")
				.line("extra[\"" + Keys.POLICY + "\"] = \"src/test/resources/SecurityPolicy.yaml\"");
		fixture.fail("test");
		String report = fixture.report("test", Keys.TEST_CLASS);
		assertTrue(Fixture.blocked(report, "readsForbidden()"), report);
		assertTrue(Fixture.passed(report, "readsAllowed()"), report);
	}
}
