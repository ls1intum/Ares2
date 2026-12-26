package de.tum.cit.ase.ares.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

/** Tests the Java arguments the plugin adds to the test JVM. */
class AresArgLineTest {

	/** A stand-in agent JAR. */
	private static final Path AGENT = Path.of("/repo/ares-2.2.2-agent.jar");

	/** A stand-in AspectJ runtime JAR. */
	private static final Path RUNTIME = Path.of("/repo/aspectjrt-1.9.27.jar");

	/**
	 * The arguments come after the project's own argLine, which stays as it was.
	 */
	@Test
	void appendsToAnExistingArgLine() {
		String argLine = AresArgLine.appendTo(" @{argLine} -Xmx1g ", AresArgLine.aresArguments(AGENT, RUNTIME, true));
		assertTrue(argLine.startsWith("@{argLine} -Xmx1g \"-javaagent:"), argLine);
	}

	/**
	 * Without an argLine of its own, the project keeps the late argLine property,
	 * for JaCoCo.
	 */
	@Test
	void startsWithTheLateArgLineWhenNoneIsConfigured() {
		assertTrue(AresArgLine.appendTo(null, List.of("-x")).startsWith(AresArgLine.LATE_ARG_LINE + " "));
	}

	/**
	 * With the agent off, no agent is attached, but the AspectJ runtime still is.
	 */
	@Test
	void attachesNoAgentWhenItIsOff() {
		List<String> arguments = AresArgLine.aresArguments(AGENT, RUNTIME, false);
		assertFalse(String.join(" ", arguments).contains("-javaagent"));
		assertTrue(arguments.get(0).startsWith("\"-Xbootclasspath/a:"));
	}

	/**
	 * The opened JDK internals match the manual setup on the Maven page, in order.
	 */
	@Test
	void moduleArgumentsMatchTheManualSetup() throws IOException {
		Path page = Path.of(System.getProperty("ares.root"),
				"documentation/docs/instructor/protect-a-java-project/postcompile/maven.md");
		List<String> manual = Files.readAllLines(page).stream().map(String::strip)
				.filter(line -> line.startsWith("--add-")).distinct().toList();
		assertEquals(manual, AresArgLine.MODULE_ARGUMENTS);
	}

	/** An Ares agent the project attaches itself is found, quoted or not. */
	@Test
	void findsAManualAresAgent() {
		assertEquals("-javaagent:${project.build.directory}/ares/ares-agent.jar", AresArgLine
				.manualAresAgent("@{argLine} \"-javaagent:${project.build.directory}/ares/ares-agent.jar\""));
		assertEquals("-javaagent:C:\\m2\\ares-2.2.2-agent.jar",
				AresArgLine.manualAresAgent("-javaagent:C:\\m2\\ares-2.2.2-agent.jar"));
	}

	/** Another agent, such as JaCoCo's, is no reason to refuse. */
	@Test
	void ignoresOtherAgents() {
		assertNull(AresArgLine.manualAresAgent("-javaagent:/m2/org/jacoco/jacocoagent.jar=destfile=x"));
		assertNull(AresArgLine.manualAresAgent(null));
	}
}
