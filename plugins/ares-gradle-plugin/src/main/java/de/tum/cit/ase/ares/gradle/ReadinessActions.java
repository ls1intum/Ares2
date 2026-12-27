package de.tum.cit.ase.ares.gradle;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipFile;

import org.gradle.api.Action;
import org.gradle.api.Task;
import org.gradle.api.logging.Logger;
import org.gradle.api.tasks.testing.Test;
import org.gradle.api.tasks.testing.TestDescriptor;
import org.gradle.api.tasks.testing.TestOutputEvent;
import org.gradle.api.tasks.testing.TestOutputListener;
import org.gradle.process.CommandLineArgumentProvider;

import de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionExtension;
import de.tum.cit.ase.ares.api.jupiter.ReadinessConsole;

/**
 * The steps the plugin adds to the start of every test task: refusing an Ares
 * agent the build attaches by hand or a class path without Ares, printing the
 * plugin's readiness line, and passing Ares's own readiness lines from the
 * tests on to the build log.
 */
final class ReadinessActions {

	/** Not to be created. */
	private ReadinessActions() {
	}

	/**
	 * Prints one fixed readiness line into the build log when the task starts. A
	 * class rather than a record, since the configuration cache of Gradle 8.14
	 * cannot restore a record.
	 */
	static final class PrintLine implements Action<Task> {

		/** The line, made while the build was configured. */
		private final String line;

		/**
		 * Keeps the line to print.
		 *
		 * @param line the line
		 */
		PrintLine(String line) {
			this.line = line;
		}

		/**
		 * Prints the line at the level Gradle always shows.
		 *
		 * @param task the starting test task
		 */
		@Override
		public void execute(Task task) {
			task.getLogger().lifecycle(line);
		}
	}

	/**
	 * Passes Ares's readiness lines from the tests on to the build log, unless the
	 * build already shows everything the tests print.
	 */
	static final class ForwardLines implements Action<Task> {

		/**
		 * Starts forwarding for this run of the task.
		 *
		 * @param task the starting test task
		 */
		@Override
		public void execute(Task task) {
			Test test = (Test) task;
			if (!test.getTestLogging().getShowStandardStreams()) {
				test.addTestOutputListener(new Forwarder(test.getLogger()));
			}
		}
	}

	/**
	 * Hands every printed line that starts like a readiness line to the build log.
	 *
	 * @param logger the test task's logger
	 */
	record Forwarder(Logger logger) implements TestOutputListener {

		/**
		 * Forwards one printed piece of output if it is a readiness line.
		 *
		 * @param descriptor the test that printed it
		 * @param event      what it printed
		 */
		@Override
		public void onOutput(TestDescriptor descriptor, TestOutputEvent event) {
			String message = event.getMessage().strip();
			if (message.startsWith(ReadinessConsole.PREFIX)) {
				logger.lifecycle(message);
			}
		}
	}

	/**
	 * Stops a test task whose own arguments attach an Ares agent, as the manual
	 * setup does, since two agents and two Ares versions would meet in one test
	 * process.
	 */
	static final class RefuseManualAgent implements Action<Task> {

		/**
		 * Checks the arguments the build itself gives the task.
		 *
		 * @param task the starting test task
		 */
		@Override
		public void execute(Task task) {
			Test test = (Test) task;
			for (String argument : argumentsOtherThanAres(test)) {
				if (isAresAgent(argument)) {
					throw AresMessages.refusal("ares.gradle.manual.agent", test.getPath(), argument);
				}
			}
		}

		/** Collects the task's arguments, leaving out those the plugin itself adds. */
		private static List<String> argumentsOtherThanAres(Test test) {
			List<String> arguments = new ArrayList<>(test.getJvmArgs());
			for (CommandLineArgumentProvider provider : test.getJvmArgumentProviders()) {
				if (!(provider instanceof AresJvmArguments) && !(provider instanceof AresSystemProperties)) {
					provider.asArguments().forEach(arguments::add);
				}
			}
			return arguments;
		}

		/** Whether an argument attaches an agent from an ares JAR. */
		private static boolean isAresAgent(String argument) {
			if (!argument.startsWith("-javaagent:")) {
				return false;
			}
			String name = new File(argument.substring("-javaagent:".length()).split("=", 2)[0]).getName()
					.toLowerCase(Locale.ROOT);
			return name.startsWith("ares-") && name.contains("agent");
		}
	}

	/**
	 * Stops a supervised test task whose class path cannot load Ares, as a custom
	 * task with a class path of its own can, since no test in it would then run
	 * under Ares while the build still looks set up.
	 */
	static final class RefuseMissingAres implements Action<Task> {

		/**
		 * The path, inside a JAR or folder, of the class through which Ares joins every
		 * test.
		 */
		private static final String ENTRY = AresAutoInjectionExtension.class.getName().replace('.', '/') + ".class";

		/**
		 * Checks the class path the task runs its tests on.
		 *
		 * @param task the starting test task
		 */
		@Override
		public void execute(Task task) {
			Test test = (Test) task;
			if (test.getClasspath().getFiles().stream().noneMatch(RefuseMissingAres::holdsAres)) {
				throw AresMessages.refusal("ares.gradle.runtime.missing", test.getPath());
			}
		}

		/**
		 * Whether one class path entry, a folder or a JAR, holds the class.
		 *
		 * @param entry the entry
		 * @return whether it holds the class
		 */
		static boolean holdsAres(File entry) {
			if (entry.isDirectory()) {
				return new File(entry, ENTRY).isFile();
			}
			if (!entry.isFile()) {
				return false;
			}
			try (ZipFile jar = new ZipFile(entry)) {
				return jar.getEntry(ENTRY) != null;
			} catch (IOException unreadable) {
				return false;
			}
		}
	}
}
