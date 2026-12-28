package de.tum.cit.ase.ares.integration.aop.allowed.subject.commandPipeline;

import java.io.IOException;
import java.util.List;

/**
 * Student code that runs commands in a row, alone in its package, so that its
 * policy needs no entry for threads.
 */
public final class CommandPipelineMain {

	/** Not instantiable, as it only holds the student's call. */
	private CommandPipelineMain() {
	}

	/**
	 * Hands the output of one command to another.
	 *
	 * @param first  the first command and its arguments
	 * @param second the second command and its arguments
	 * @return what the second one writes
	 * @throws IOException if they cannot be started
	 */
	public static String runInARow(List<String> first, List<String> second) throws IOException {
		List<Process> processes = ProcessBuilder
				.startPipeline(List.of(new ProcessBuilder(first), new ProcessBuilder(second)));
		return new String(processes.get(1).getInputStream().readAllBytes()).trim();
	}
}
