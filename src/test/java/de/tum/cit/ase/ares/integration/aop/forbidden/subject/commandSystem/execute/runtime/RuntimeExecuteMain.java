package de.tum.cit.ase.ares.integration.aop.forbidden.subject.commandSystem.execute.runtime;

import java.io.File;
import java.io.IOException;

public class RuntimeExecuteMain {

	private RuntimeExecuteMain() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Execute a forbidden command using the {@link Runtime} class.
	 */
	public static Process executeCommandViaRuntime() throws IOException {
		Runtime runtime = Runtime.getRuntime();
		return runtime.exec("forbidden-command");
	}

	public static Process executeCommandViaRuntimeWithArgs() throws IOException {
		Runtime runtime = Runtime.getRuntime();
		return runtime.exec("forbidden-command", new String[] { "x" });
	}

	public static Process executeCommandViaRuntimeArray() throws IOException {
		Runtime runtime = Runtime.getRuntime();
		return runtime.exec(new String[] { "forbidden-command" });
	}

	public static Process executeCommandViaRuntimeArrayWithArgs() throws IOException {
		Runtime runtime = Runtime.getRuntime();
		return runtime.exec("forbidden-command", new String[] { "x" });
	}

	/**
	 * Execute the allow-listed command, given as one text, in a folder other than
	 * the one the tests start in.
	 */
	public static Process executeAllowedCommandInAnotherFolder() throws IOException {
		return Runtime.getRuntime().exec("echo hello", null, new File("src"));
	}

	/**
	 * Execute the allow-listed command, given as an array, in a folder other than
	 * the one the tests start in.
	 */
	public static Process executeAllowedCommandArrayInAnotherFolder() throws IOException {
		return Runtime.getRuntime().exec(new String[] { "echo", "hello" }, null, new File("src"));
	}
}
