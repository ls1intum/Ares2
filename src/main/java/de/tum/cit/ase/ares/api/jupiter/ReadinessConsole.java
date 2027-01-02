package de.tum.cit.ase.ares.api.jupiter;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.extension.ExtensionContext;

import de.tum.cit.ase.ares.api.io.PermanentConsoleStreams;

/**
 * Prints the readiness line that tells whoever reads the build log whether Ares
 * really started: {@code [Ares] readiness v1 <status>} and then fixed fields.
 * The build plugins print {@code CONFIGURED} or {@code DISABLED}; Ares prints
 * {@code INITIALIZED} or {@code FAILED} once per line and test run. Any
 * {@code FAILED} line means not ready; no line means not confirmed.
 */
@API(status = Status.INTERNAL)
public final class ReadinessConsole {

	/** The start of every readiness line, with the format version. */
	public static final String PREFIX = "[Ares] readiness v1 ";

	/** Why Ares could not start. */
	public enum FailureCode {
		/** The policy file could not be read or turned into security test cases. */
		POLICY_UNREADABLE,
		/** The backend the policy needs is not set up in this build. */
		BACKEND_UNAVAILABLE
	}

	/** Namespace of the kept console in the root store of a test run. */
	private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace
			.create(ReadinessConsole.class);

	/** Stands for a value that does not exist, such as the hash of no file. */
	private static final String NONE = "-";

	/**
	 * The console a test run prints to, and the lines it already printed.
	 *
	 * @param console the stream in place before any test could replace it
	 * @param printed the lines printed so far, so each appears once
	 */
	private record Kept(PrintStream console, Set<String> printed) {
	}

	/** Not instantiable. */
	private ReadinessConsole() {
	}

	/**
	 * The plugin's line when Ares is set up for the tests.
	 *
	 * @param buildTool {@code GRADLE} or {@code MAVEN}
	 * @return the line, without a line break
	 */
	@Nonnull
	public static String configuredLine(@Nonnull String buildTool) {
		return PREFIX + "CONFIGURED buildTool=" + encoded(buildTool) + " aresVersion=" + aresVersion();
	}

	/**
	 * The plugin's line when the exercise switched Ares off.
	 *
	 * @param buildTool {@code GRADLE} or {@code MAVEN}
	 * @return the line, without a line break
	 */
	@Nonnull
	public static String disabledLine(@Nonnull String buildTool) {
		return PREFIX + "DISABLED buildTool=" + encoded(buildTool) + " aresVersion=" + aresVersion();
	}

	/**
	 * Ares's line when a policy was read and its checks can be armed. A null policy
	 * file means Ares's built-in strict policy, shown as {@code default}.
	 *
	 * @param policyFile       the policy file, or null for the built-in policy
	 * @param projectDirectory the folder the shown path is relative to
	 * @param configuration    the name of the modes the policy runs
	 * @return the line, without a line break
	 */
	@Nonnull
	public static String initializedLine(@Nullable Path policyFile, @Nonnull Path projectDirectory,
			@Nonnull String configuration) {
		String policy = policyFile == null ? "default" : encoded(shownPath(policyFile, projectDirectory));
		String hash = policyFile == null ? NONE : sha256Of(policyFile);
		return PREFIX + "INITIALIZED policy=" + policy + " sha256=" + hash + " configuration=" + encoded(configuration)
				+ " aresVersion=" + aresVersion();
	}

	/**
	 * Ares's line when preparing a test failed. The message stays readable: it is
	 * not encoded, only its line breaks become spaces, and it is always last.
	 *
	 * @param code    why Ares could not start
	 * @param message the failure's own message, or null if it has none
	 * @return the line, without a line break
	 */
	@Nonnull
	public static String failedLine(@Nonnull FailureCode code, @Nullable String message) {
		String shownMessage = message == null ? NONE : message.replaceAll("\\R", " ");
		return PREFIX + "FAILED code=" + code.name() + " aresVersion=" + aresVersion() + " message=" + shownMessage;
	}

	/**
	 * Keeps the given stream as the console of the test run, unless one is kept
	 * already. Call it before any test could replace {@code System.out}, so hidden
	 * test capture cannot swallow a readiness line.
	 *
	 * @param context any context of the test run
	 * @param console the stream to print to
	 */
	public static void keepConsole(@Nonnull ExtensionContext context, @Nonnull PrintStream console) {
		Objects.requireNonNull(console, "console must not be null");
		kept(context, console);
	}

	/**
	 * Prints a line to the kept console once per test run, after a line break, so
	 * it starts a line of its own even when earlier output ended without one.
	 * Without a kept console it keeps and uses the console behind
	 * {@code System.out}.
	 *
	 * @param context any context of the test run
	 * @param line    the line to print
	 */
	public static void print(@Nonnull ExtensionContext context, @Nonnull String line) {
		Kept kept = kept(context, PermanentConsoleStreams.behind(System.out));
		synchronized (kept.printed()) {
			if (kept.printed().add(line)) {
				kept.console().println();
				kept.console().println(line);
				kept.console().flush();
			}
		}
	}

	/** Returns the run's kept console, keeping the given one if there is none. */
	private static Kept kept(ExtensionContext context, PrintStream console) {
		return context.getRoot().getStore(NAMESPACE).computeIfAbsent(Kept.class,
				type -> new Kept(console, Collections.synchronizedSet(new HashSet<>())), Kept.class);
	}

	/**
	 * Writes a percent sign as {@code %25}, a space as {@code %20}, a tab as
	 * {@code %09}, a carriage return as {@code %0D} and a line feed as {@code %0A},
	 * so a field never splits the line.
	 */
	static String encoded(String value) {
		return value.replace("%", "%25").replace(" ", "%20").replace("\t", "%09").replace("\r", "%0D").replace("\n",
				"%0A");
	}

	/** The policy path relative to the project, with forward slashes. */
	static String shownPath(Path policyFile, Path projectDirectory) {
		Path absolute = policyFile.toAbsolutePath().normalize();
		Path shown = absolute.startsWith(projectDirectory) ? projectDirectory.relativize(absolute) : absolute;
		return shown.toString().replace('\\', '/');
	}

	/**
	 * The SHA-256 of the policy file, so a reader can check it is current, or
	 * {@code -} if the file cannot be read any more.
	 */
	static String sha256Of(Path file) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
		} catch (IOException | NoSuchAlgorithmException exception) {
			return NONE;
		}
	}

	/** The version of this Ares JAR, or {@code unknown} outside a packaged JAR. */
	private static String aresVersion() {
		String version = ReadinessConsole.class.getPackage().getImplementationVersion();
		return version == null ? "unknown" : version;
	}
}
