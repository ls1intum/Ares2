package de.tum.cit.ase.ares.gradle;

import java.util.ArrayList;
import java.util.List;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * The extra arguments of the Java process that runs the tests: the Ares agent,
 * the AspectJ runtime on the boot class path, and the module openings Ares
 * needs to look inside the JDK. Computed when the tests start, so resolving the
 * JARs never happens while the build is configured.
 */
public abstract class AresJvmArguments implements CommandLineArgumentProvider {

	/**
	 * The module openings and exports Ares needs, as in the manual Gradle setup.
	 */
	static final List<String> MODULE_ARGUMENTS = List.of("--add-exports", "java.base/java.lang=ALL-UNNAMED",
			"--add-exports", "java.base/jdk.internal.misc=ALL-UNNAMED", "--add-opens", "java.base/java.io=ALL-UNNAMED",
			"--add-opens", "java.base/java.lang=ALL-UNNAMED", "--add-opens", "java.base/java.lang.reflect=ALL-UNNAMED",
			"--add-opens", "java.base/java.net=ALL-UNNAMED", "--add-opens", "java.base/java.nio=ALL-UNNAMED",
			"--add-opens", "java.base/java.nio.channels=ALL-UNNAMED", "--add-opens", "java.base/java.util=ALL-UNNAMED",
			"--add-opens", "java.base/java.util.concurrent=ALL-UNNAMED", "--add-opens",
			"java.base/java.util.concurrent.atomic=ALL-UNNAMED", "--add-opens",
			"java.base/java.util.concurrent.locks=ALL-UNNAMED", "--add-opens",
			"java.base/jdk.internal.misc=ALL-UNNAMED", "--add-opens", "java.base/sun.net.www.protocol.http=ALL-UNNAMED",
			"--add-opens", "java.base/sun.net.www.protocol.https=ALL-UNNAMED", "--add-opens",
			"java.base/sun.nio.ch=ALL-UNNAMED", "--add-opens", "jdk.unsupported/sun.misc=ALL-UNNAMED");

	/** Creates the object; Gradle fills in its properties. */
	public AresJvmArguments() {
		super();
	}

	/**
	 * The Ares agent JAR, exactly one file.
	 *
	 * @return the agent JAR
	 */
	@InputFiles
	@PathSensitive(PathSensitivity.NONE)
	public abstract ConfigurableFileCollection getAgentJar();

	/**
	 * The AspectJ runtime JAR, exactly one file.
	 *
	 * @return the AspectJ runtime JAR
	 */
	@InputFiles
	@PathSensitive(PathSensitivity.NONE)
	public abstract ConfigurableFileCollection getAspectjRuntimeJar();

	/**
	 * Whether the agent is attached; false leaves out only the agent.
	 *
	 * @return the switch
	 */
	@Input
	public abstract Property<Boolean> getAgentEnabled();

	/**
	 * Returns the arguments, in the order the manual setup gives them.
	 *
	 * @return the arguments
	 */
	@Override
	public Iterable<String> asArguments() {
		List<String> arguments = new ArrayList<>();
		if (getAgentEnabled().get()) {
			arguments.add("-javaagent:" + getAgentJar().getSingleFile().getAbsolutePath());
		}
		arguments.add("-Xbootclasspath/a:" + getAspectjRuntimeJar().getSingleFile().getAbsolutePath());
		arguments.addAll(MODULE_ARGUMENTS);
		return arguments;
	}
}
