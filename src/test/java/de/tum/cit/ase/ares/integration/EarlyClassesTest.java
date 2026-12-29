package de.tum.cit.ase.ares.integration;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent;
import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;
import de.tum.cit.ase.ares.integration.testuser.EarlyClassesUser;
import de.tum.cit.ase.ares.testutilities.FreshJvm;
import de.tum.cit.ase.ares.testutilities.JavacFixtures;

/**
 * Checks in a fresh JVM that instrumentation also watches student classes that
 * Java loads together with the test class, before any policy applies.
 */
class EarlyClassesTest {

	/** How the JVM reports that it loaded a class. */
	private static final String LOADED = " source: ";

	/**
	 * Every student class is loaded before Ares reads the policy, and Ares still
	 * refuses what it does.
	 *
	 * @param method    the test to run
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@ParameterizedTest
	@ValueSource(strings = { "theClassesAreCheckedArchunitInstrumentation", "theClassesAreCheckedWalaInstrumentation" })
	void classesLoadedWithTheTestClassAreWatched(String method, @TempDir Path directory) throws Exception {
		String output = PresetFirstUseTest.runAlone(EarlyClassesUser.class, method, directory,
				"-Xlog:class+load:stdout");

		int policy = output.indexOf(SecurityPolicyReaderAndDirector.class.getName() + LOADED);
		assertTrue(policy >= 0);
		for (String name : EarlyClassesUser.STUDENT_CLASSES) {
			int loaded = output.indexOf("subject.earlyClasses." + name + LOADED);
			assertTrue(loaded >= 0 && loaded < policy, name);
		}
		assertTrue(output.contains("PRESET_EVIDENCE succeeded=1 failed=0"), () -> output.lines()
				.filter(line -> !line.contains("[class,load]") && !line.startsWith("[")).toList().toString());
	}

	/**
	 * A student class from a JAR is refused only if it was loaded before its
	 * package was known and holds a call that has to be rewritten. From a folder,
	 * no class is refused. Neither is a class of another package.
	 *
	 * @param className the student class
	 * @param place     where it comes from
	 * @param moment    when it is loaded
	 * @param outcome   how naming the package ends
	 * @param directory a folder for the classes and the output
	 * @throws Exception if compiling fails or the JVM cannot be started
	 */
	@ParameterizedTest
	@CsvSource({ "early.Waker, jar, before, REFUSED early.Waker", "early.Waking, jar, before, REFUSED early.Waking",
			"early.Quiet, jar, before, ACCEPTED", "early.Waker, jar, after, ACCEPTED",
			"early.Waker, folder, before, ACCEPTED", "early.Waking, folder, before, ACCEPTED",
			"other.Waker, jar, before, ACCEPTED" })
	void onlyAnUnpreparedClassIsRefused(String className, String place, String moment, String outcome,
			@TempDir Path directory) throws Exception {
		Path sources = Files.createDirectories(directory.resolve("sources"));
		Path classes = Files.createDirectories(directory.resolve("classes"));
		JavacFixtures.compileSources(classes.toString(), classes, List.of(
				Files.writeString(sources.resolve("Waker.java"),
						"package early; public class Waker { void wake() { notifyAll(); } }"),
				Files.writeString(sources.resolve("Waking.java"),
						"package early; public interface Waking { default void wake() { notifyAll(); } }"),
				Files.writeString(sources.resolve("Quiet.java"),
						"package early; public class Quiet { public String toString() { return super.toString(); } }"),
				Files.writeString(Files.createDirectories(sources.resolve("other")).resolve("Waker.java"),
						"package other; public class Waker { void wake() { notifyAll(); } }")));
		Path origin = "jar".equals(place) ? pack(classes, directory.resolve("classes.jar")) : classes;

		String output = FreshJvm.run(directory, true, EarlyClassesTest.class.getName(), origin.toUri().toString(),
				className, moment);

		assertTrue(output.contains("OUTCOME " + outcome), output);
	}

	/**
	 * Packs a folder into a JAR.
	 *
	 * @param folder the folder
	 * @param jar    the JAR to write
	 * @return the JAR
	 * @throws Exception if a file cannot be read or written
	 */
	private static Path pack(Path folder, Path jar) throws Exception {
		try (OutputStream output = Files.newOutputStream(jar);
				JarOutputStream archive = new JarOutputStream(output);
				Stream<Path> files = Files.walk(folder).filter(Files::isRegularFile)) {
			for (Path file : files.toList()) {
				archive.putNextEntry(new JarEntry(folder.relativize(file).toString().replace('\\', '/')));
				Files.copy(file, archive);
			}
		}
		return jar;
	}

	/**
	 * Loads a class before or after naming its package, names the package twice, as
	 * two tests do, and prints how that ended.
	 *
	 * @param arguments the place of the class, its name and when to load it
	 * @throws Exception if the class cannot be loaded
	 */
	public static void main(String[] arguments) throws Exception {
		try (URLClassLoader loader = new URLClassLoader(new URL[] { new URL(arguments[0]) })) {
			if ("before".equals(arguments[2])) {
				loader.loadClass(arguments[1]);
			}
			String outcome = register();
			loader.loadClass(arguments[1]);
			System.out.println(outcome.equals(register()) ? "OUTCOME " + outcome : "INCONSISTENT");
		}
	}

	/**
	 * Names the student package.
	 *
	 * @return whether Ares accepted it, or the class it refused
	 */
	private static String register() {
		try {
			JavaInstrumentationAgent.registerThreadMonitorRestrictedPackage("early");
			return "ACCEPTED";
		} catch (SecurityException refusal) {
			return "REFUSED " + refusal.getMessage().replaceAll("^.*'(early[^']*)'.*$", "$1");
		}
	}
}
