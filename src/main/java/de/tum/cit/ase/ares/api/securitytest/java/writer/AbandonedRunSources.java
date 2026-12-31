package de.tum.cit.ase.ares.api.securitytest.java.writer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;

import de.tum.cit.ase.ares.api.internal.AbandonedRun;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Derives what ends a run whose code does not stop, for a precompile exercise,
 * from the classes Ares uses itself, whose sources lie in its JAR. So both
 * modes act alike, and nothing has to be kept in step by hand.
 *
 * @since 2.3.0
 * @author Markus Paulsen
 */
final class AbandonedRunSources {

	/** Simple name of the generated class that ends the JVM. */
	static final String RUN = "GeneratedAbandonedRun";

	/** Simple name of the generated class that tells which threads a test left. */
	static final String THREADS = "GeneratedLiveThreads";

	/** The thread checks that can look into a pool, inside Ares. */
	private static final String TOOLBOX = "JavaInstrumentationAdviceThreadSystemToolbox";

	/** The package of the thread checks, below the exercise's or Ares's own. */
	private static final String TOOLBOX_PACKAGE = ".ares.api.aop.java.instrumentation.advice.";

	/** Prevents instantiation: this class only holds source texts. */
	private AbandonedRunSources() {
		throw new IllegalStateException("AbandonedRunSources is a utility class and should not be instantiated");
	}

	/**
	 * The statements with which another generated hook replaces the standard
	 * streams by its variables {@code out} and {@code err}. With a strict timeout
	 * they do nothing once the run is abandoned.
	 *
	 * @param timeoutGenerated whether the strict timeout is generated.
	 * @return the statements
	 */
	@Nonnull
	static String replacingStreams(boolean timeoutGenerated) {
		return timeoutGenerated ? RUN + ".replaceStreams(out, err);" : "System.setOut(out);\nSystem.setErr(err);";
	}

	/**
	 * The source of the class that ends the JVM. A generated exercise has no
	 * permanent streams, so the standard streams themselves are replaced, in one
	 * step with the check whether they still may be. Tests running at the same time
	 * are not asked for left-over threads.
	 *
	 * @param packageName the exercise package the copied Ares classes live in.
	 * @return the source text
	 */
	@Nonnull
	static String run(@Nonnull String packageName) {
		String source = derived("AbandonedRun", packageName);
		source = replaced(source, "import de.tum.cit.ase.ares.api.io.PermanentConsoleStreams;\n", "");
		source = replaced(source, "PermanentConsoleStreams.behind(System.err)", "System.err");
		source = replaced(source, "PermanentConsoleStreams.discardFromNowOn(discarding());",
				"synchronized (STREAMS) {\n\t\t\tSystem.setOut(discarding());\n\t\t\tSystem.setErr(discarding());\n\t\t}");
		source = replaced(source, "\"de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings\"",
				"\"" + packageName + ".ares.api.aop.java.JavaAOPTestCaseSettings\"");
		source = replaced(source, "!before.hasNewOnesBut(own)", "(before == null || !before.hasNewOnesBut(own))");
		return (source.substring(0, source.lastIndexOf('}')) + """

					/** Held while the standard streams are replaced. */
					private static final Object STREAMS = new Object();

					/**
					 * Replaces the standard streams, unless code of a test did not stop. Since then
					 * they discard everything, and nothing may undo that.
					 */
					static void replaceStreams(PrintStream out, PrintStream err) {
						synchronized (STREAMS) {
							if (!isThisJvmAbandoned()) {
								System.setOut(out);
								System.setErr(err);
							}
						}
					}
				}
				""").replace("\n", System.lineSeparator());
	}

	/**
	 * The source of the class that knows the threads. The copied thread checks are
	 * asked by name, since an exercise for AspectJ has none of these.
	 *
	 * @param packageName the exercise package the copied Ares classes live in.
	 * @return the source text
	 */
	@Nonnull
	static String threads(@Nonnull String packageName) {
		String toolbox = "\"" + packageName + TOOLBOX_PACKAGE + TOOLBOX + "\"";
		String source = derived("LiveThreads", packageName);
		source = replaced(source, "import de.tum.cit.ase" + TOOLBOX_PACKAGE + TOOLBOX + ";\n", "");
		source = replaced(source, TOOLBOX + ".class.getName()", toolbox);
		source = replaced(source, TOOLBOX + ".hasNoPlannedTask(thread)", "hasNoPlannedTask(thread)");
		return (source.substring(0, source.lastIndexOf('}'))
				+ """

							/**
							 * Asks the copied thread checks whether a pool has no planned task. Without them
							 * it counts as having one.
							 */
							private static boolean hasNoPlannedTask(Thread thread) {
								try {
									return (Boolean) Class.forName(@TOOLBOX@).getMethod("hasNoPlannedTask", Thread.class).invoke(null, thread);
								} catch (ReflectiveOperationException | LinkageError absent) {
									return false;
								}
							}
						}
						"""
						.replace("@TOOLBOX@", toolbox)).replace("\n", System.lineSeparator());
	}

	/**
	 * One of Ares's own sources, moved into the generated package under its
	 * generated name.
	 *
	 * @param simpleName  the class's simple name in Ares.
	 * @param packageName the exercise package the copied Ares classes live in.
	 * @return the source text, with line feeds only
	 */
	@Nonnull
	private static String derived(@Nonnull String simpleName, @Nonnull String packageName) {
		String source = replaced(shipped(simpleName), "package de.tum.cit.ase.ares.api.internal;\n",
				"package " + GeneratedHookFiles.GENERATED_PACKAGE
						+ ";\n\n// Generated by Ares from a class of its own. Do not edit: regenerate instead.\n");
		source = replaced(source, "import org.apiguardian.api.API;\nimport org.apiguardian.api.API.Status;\n", "");
		source = replaced(source, "@API(status = Status.INTERNAL)\n", "");
		source = source.replace("import static de.tum.cit.ase.ares.api.localization.",
				"import static " + packageName + ".ares.api.localization.");
		return named(named(source, "AbandonedRun", RUN), "LiveThreads", THREADS);
	}

	/**
	 * Renames a class wherever its name stands as a word.
	 *
	 * @param source the source text.
	 * @param from   the name.
	 * @param to     the new name.
	 * @return the source text with the new name
	 */
	@Nonnull
	private static String named(@Nonnull String source, @Nonnull String from, @Nonnull String to) {
		return Pattern.compile("\\b" + from + "\\b").matcher(source).replaceAll(Matcher.quoteReplacement(to));
	}

	/**
	 * Replaces a part that must occur exactly once, so a changed source is noticed
	 * and never yields a class that does less.
	 *
	 * @param source the source text.
	 * @param part   the part.
	 * @param by     what stands there instead.
	 * @return the changed source text
	 */
	@Nonnull
	private static String replaced(@Nonnull String source, @Nonnull String part, @Nonnull String by) {
		int first = source.indexOf(part);
		if (first < 0 || source.indexOf(part, first + 1) >= 0) {
			throw new IllegalStateException("Not exactly once in the source to derive from: " + part);
		}
		return source.substring(0, first) + by + source.substring(first + part.length());
	}

	/**
	 * Reads one of Ares's own sources from where Ares was loaded.
	 *
	 * @param simpleName the class's simple name.
	 * @return the source text, with line feeds only
	 */
	@Nonnull
	private static String shipped(@Nonnull String simpleName) {
		try (InputStream source = AbandonedRun.class.getResourceAsStream(simpleName + ".java")) {
			return new String(Objects.requireNonNull(source, simpleName).readAllBytes(), StandardCharsets.UTF_8)
					.replace("\r\n", "\n");
		} catch (IOException failure) {
			throw new SecurityException(Messages.localized("security.file-tools.read.content.failure"), failure);
		}
	}
}
