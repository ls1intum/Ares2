package de.tum.cit.ase.ares.maven;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Java arguments Surefire passes to the test JVM so Ares can watch it: the
 * agent, the AspectJ runtime on the boot class path, and the opened JDK
 * internals Ares inspects. They are added after the project's own arguments.
 */
final class AresArgLine {

	/** The JDK internals Ares inspects, the same list as the manual setup's. */
	static final List<String> MODULE_ARGUMENTS = List.of("--add-exports java.base/java.lang=ALL-UNNAMED",
			"--add-exports java.base/jdk.internal.misc=ALL-UNNAMED", "--add-opens java.base/java.io=ALL-UNNAMED",
			"--add-opens java.base/java.lang=ALL-UNNAMED", "--add-opens java.base/java.lang.reflect=ALL-UNNAMED",
			"--add-opens java.base/java.net=ALL-UNNAMED", "--add-opens java.base/java.nio=ALL-UNNAMED",
			"--add-opens java.base/java.nio.channels=ALL-UNNAMED", "--add-opens java.base/java.util=ALL-UNNAMED",
			"--add-opens java.base/java.util.concurrent=ALL-UNNAMED",
			"--add-opens java.base/java.util.concurrent.atomic=ALL-UNNAMED",
			"--add-opens java.base/java.util.concurrent.locks=ALL-UNNAMED",
			"--add-opens java.base/jdk.internal.misc=ALL-UNNAMED",
			"--add-opens java.base/sun.net.www.protocol.http=ALL-UNNAMED",
			"--add-opens java.base/sun.net.www.protocol.https=ALL-UNNAMED",
			"--add-opens java.base/sun.nio.ch=ALL-UNNAMED", "--add-opens jdk.unsupported/sun.misc=ALL-UNNAMED");

	/**
	 * The placeholder Surefire fills with the argLine property while the tests
	 * start.
	 */
	static final String LATE_ARG_LINE = "@{argLine}";

	/** A -javaagent argument, with the JAR it names. */
	private static final Pattern AGENT = Pattern.compile("-javaagent:\"?([^\\s\"=]+)");

	/** Not to be created. */
	private AresArgLine() {
	}

	/**
	 * The arguments Ares adds, in order, each path quoted so a folder with a space
	 * in its name still works.
	 *
	 * @param agentJar     the Ares agent JAR
	 * @param aspectjRtJar the AspectJ runtime JAR
	 * @param agentEnabled whether the agent is attached
	 * @return the arguments
	 */
	static List<String> aresArguments(Path agentJar, Path aspectjRtJar, boolean agentEnabled) {
		List<String> arguments = new ArrayList<>();
		if (agentEnabled) {
			arguments.add("\"-javaagent:" + agentJar.toAbsolutePath() + "\"");
		}
		arguments.add("\"-Xbootclasspath/a:" + aspectjRtJar.toAbsolutePath() + "\"");
		arguments.addAll(MODULE_ARGUMENTS);
		return arguments;
	}

	/**
	 * Adds the Ares arguments after the project's own argLine, or after the
	 * placeholder Surefire fills with the argLine property when the project
	 * configures none, so a JaCoCo agent keeps working.
	 *
	 * @param existing      the project's configured argLine, or null
	 * @param aresArguments the arguments Ares adds
	 * @return the new argLine
	 */
	static String appendTo(String existing, List<String> aresArguments) {
		String start = existing == null || existing.isBlank() ? LATE_ARG_LINE : existing.strip();
		return start + " " + String.join(" ", aresArguments);
	}

	/**
	 * Finds an Ares agent the project attaches itself, as the manual setup does.
	 *
	 * @param argLine an argLine or argLine property, or null
	 * @return the agent argument, or null if there is none
	 */
	static String manualAresAgent(String argLine) {
		if (argLine == null) {
			return null;
		}
		Matcher matcher = AGENT.matcher(argLine);
		while (matcher.find()) {
			String path = matcher.group(1);
			String jar = path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1)
					.toLowerCase(Locale.ROOT);
			if (jar.contains("ares")) {
				return matcher.group();
			}
		}
		return null;
	}
}
