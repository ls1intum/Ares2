package de.tum.cit.ase.ares.maven;

import static de.tum.cit.ase.ares.maven.MavenFixture.READINESS;
import static de.tum.cit.ase.ares.maven.MavenFixture.linesStartingWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests, through real Maven builds, the readiness lines Artemis reads. */
class ReadinessIT {

	/** The folder of the exercise. */
	@TempDir
	Path folder;

	/**
	 * The build prints CONFIGURED, then the test run INITIALIZED, each once,
	 * without a workflow field.
	 */
	@Test
	void configuredThenInitializedOnceEach() {
		MavenFixture.Run run = new MavenFixture(folder).policy("JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ").run("test");
		String configured = READINESS + "CONFIGURED buildTool=MAVEN aresVersion=" + MavenFixture.version();
		assertEquals(1, linesStartingWith(run.output(), configured), run.output());
		assertEquals(1, linesStartingWith(run.output(), READINESS + "CONFIGURED"), run.output());
		assertEquals(1, linesStartingWith(run.output(), READINESS + "INITIALIZED"), run.output());
		assertTrue(run.output().indexOf(READINESS + "CONFIGURED") < run.output().indexOf(READINESS + "INITIALIZED"));
		assertFalse(run.output().contains("workflow="), run.output());
	}

	/**
	 * A policy that cannot be read leaves the build check to the test run, which
	 * reports FAILED.
	 */
	@Test
	void failedWhenPolicyIsUnreadable() {
		MavenFixture fixture = new MavenFixture(folder)
				.write("src/test/resources/SecurityPolicy.yaml", "this is: [not a policy")
				.property("ares.the-standard-policy-for-this-exercise-is", "src/test/resources/SecurityPolicy.yaml");
		MavenFixture.Run run = fixture.run("test");
		assertFalse(run.succeeded());
		assertEquals(1, linesStartingWith(run.output(), READINESS + "CONFIGURED"), run.output());
		assertTrue(linesStartingWith(run.output(), READINESS + "FAILED code=POLICY_UNREADABLE") >= 1, run.output());
	}

	/** A reserved-package impostor stops the build before the readiness line. */
	@Test
	void impostorStopsTheBuildBeforeConfigured() {
		MavenFixture fixture = new MavenFixture(folder).write("src/main/java/org/junit/Impostor.java",
				"package org.junit;\n\npublic class Impostor {\n}\n");
		MavenFixture.Run run = fixture.run("test");
		assertFalse(run.succeeded());
		assertTrue(run.output().contains("rejected these files of the student code: [org/junit/Impostor.class]"),
				run.output());
		assertEquals(0, linesStartingWith(run.output(), READINESS), run.output());
	}
}
