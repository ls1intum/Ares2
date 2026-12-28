package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.unwovenCalls.HandOversMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.unwovenCalls.OverridesMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.unwovenCalls.UnwovenCallsMain;

/**
 * Checks that a method or constructor reference, a call through {@code super}
 * and a {@code super(...)} run where the policy permits what they really reach
 * and are refused with the usual message where it does not, in all four modes.
 */
class UnwovenCallsTest {

	/** The folder with the policies of each mode. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The folder of the student code. */
	private static final String WITHIN = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/unwovenCalls";

	/** The folder of the files, as the student code puts it before a name. */
	private static final String FOLDER = "src/test/java/de/tum/cit/ase/ares/integration/aop/";

	/** The file the policies let the code read. */
	private static final String PERMITTED = "allowed/subject/trusted.txt";

	/** A file the policies do not name. */
	private static final String FORBIDDEN = "forbidden/subject/nottrusted.txt";

	/** The folder the policies let the code list. */
	private static final String PERMITTED_FOLDER = "src/test/resources/example";

	/** The file the policies let the code create and not overwrite. */
	private static final Path CREATED = Path.of("target/unwoven-calls-created.txt");

	/**
	 * Restores the permitted file, which an earlier allowed delete test may remove.
	 */
	@BeforeAll
	static void restoreReadFixture() throws IOException {
		if (Files.notExists(Path.of(FOLDER + PERMITTED))) {
			Files.createFile(Path.of(FOLDER + PERMITTED));
		}
	}

	/**
	 * Student code for javac, which keeps a reference to a method with variable
	 * arguments. The AspectJ compiler writes a direct call instead. The constant
	 * names the marker of woven classes, so the agent prepares the class.
	 */
	private static final String CREATOR = """
			package de.tum.cit.ase.ares.integration.aop.forbidden.subject.unwovenCalls;
			import java.nio.file.*;
			import java.nio.file.attribute.FileAttribute;
			import java.util.Set;
			public class Creator {
				static final String MARKER = "Lde/tum/cit/ase/ares/api/aop/java/aspectj/adviceandpointcut/JavaAspectJWoven;";
				interface Opener { AutoCloseable open(Path file, Set<OpenOption> options, FileAttribute<?>[] attributes) throws Exception; }
				public static void createThroughOptionSetReference(String file, FileAttribute<?> attribute) throws Exception {
					Opener opener = Files::newByteChannel;
					opener.open(Path.of(file), Set.of(StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING),
							new FileAttribute<?>[] { attribute }).close();
				}
			}
			""";

	/** A folder for the class javac compiles. */
	@TempDir
	Path compiled;

	/** The port the policies permit on localhost. */
	private static final int PORT = 47123;

	/** Files read, created and listed, ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void filesMavenArchunitAspectJ() throws Exception {
		files();
	}

	/** Files read, created and listed, ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void filesMavenArchunitInstrumentation() throws Exception {
		files();
	}

	/** Files read, created and listed, WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void filesMavenWalaAspectJ() throws Exception {
		files();
	}

	/** Files read, created and listed, WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void filesMavenWalaInstrumentation() throws Exception {
		files();
	}

	/** Names changed on the way, ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void changedNamesMavenArchunitAspectJ() {
		changedNames();
	}

	/** Connections and ports, ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void networkMavenArchunitAspectJ() throws Exception {
		network();
	}

	/** Connections and ports, ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void networkMavenArchunitInstrumentation() throws Exception {
		network();
	}

	/** Names changed on the way, WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void changedNamesMavenWalaAspectJ() {
		changedNames();
	}

	/** Connections and ports, WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void networkMavenWalaAspectJ() throws Exception {
		network();
	}

	/** Connections and ports, WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void networkMavenWalaInstrumentation() throws Exception {
		network();
	}

	/** Commands, ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void commandsMavenArchunitAspectJ() throws Exception {
		commands();
	}

	/** Commands, ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void commandsMavenArchunitInstrumentation() throws Exception {
		commands();
	}

	/** Commands, WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void commandsMavenWalaAspectJ() throws Exception {
		commands();
	}

	/** Commands, WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void commandsMavenWalaInstrumentation() throws Exception {
		commands();
	}

	/** Threads, ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void threadsMavenArchunitAspectJ() throws Exception {
		threads();
	}

	/** Threads, ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/instrumentation/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void threadsMavenArchunitInstrumentation() throws Exception {
		threads();
	}

	/** Threads, WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void threadsMavenWalaAspectJ() throws Exception {
		threads();
	}

	/** Threads, WALA and instrumentation. */
	@PublicTest
	@Policy(value = POLICIES + "wala/instrumentation/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void threadsMavenWalaInstrumentation() throws Exception {
		threads();
	}

	/** Overrides that call the overridden method, ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void overridesMavenArchunitAspectJ() throws Exception {
		overrides();
	}

	/** Overrides that call the overridden method, WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void overridesMavenWalaAspectJ() throws Exception {
		overrides();
	}

	/** Tasks an executor wraps or exchanges, ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void handOversMavenArchunitAspectJ() {
		handOvers();
	}

	/** Tasks an executor wraps or exchanges, WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void handOversMavenWalaAspectJ() {
		handOvers();
	}

	/** A file that appears after the check, ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "archunit/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void fileAppearingMavenArchunitAspectJ() throws Exception {
		fileAppearing();
	}

	/** A file that appears after the check, WALA and AspectJ. */
	@PublicTest
	@Policy(value = POLICIES + "wala/aspectj/PolicyUnwovenCalls.yaml", withinPath = WITHIN)
	void fileAppearingMavenWalaAspectJ() throws Exception {
		fileAppearing();
	}

	/** The members a structural test sees stay those the student wrote. */
	@Test
	void addedMethodsAreSyntheticAndPrivate() {
		List<Method> added = Arrays.stream(UnwovenCallsMain.class.getDeclaredMethods())
				.filter(method -> method.getName().startsWith("lambda$ares$")).toList();
		assertFalse(added.isEmpty());
		assertTrue(
				added.stream().allMatch(method -> method.isSynthetic() && Modifier.isPrivate(method.getModifiers())));
		assertEquals(15L, Arrays.stream(UnwovenCallsMain.class.getDeclaredMethods())
				.filter(method -> !method.isSynthetic()).count());
	}

	/**
	 * Reads, opens, creates and lists permitted and forbidden files. Ares never
	 * trusts what an object of a student's own file class says about its path, so
	 * it refuses each call on one, through {@code super} as well as directly.
	 */
	private static void files() throws Exception {
		assertDoesNotThrow(() -> UnwovenCallsMain.readThroughMethodReference(FOLDER + PERMITTED));
		assertDoesNotThrow(() -> UnwovenCallsMain.openThroughConstructorReference(FOLDER + PERMITTED));
		assertDoesNotThrow(() -> UnwovenCallsMain.openThroughSuperConstructor(FOLDER + PERMITTED));
		assertTrue(UnwovenCallsMain.listThroughUnboundReference(PERMITTED_FOLDER));
		Files.deleteIfExists(CREATED);
		try {
			assertDoesNotThrow(() -> UnwovenCallsMain.createThroughConstructorReference(CREATED.toString()));
			assertRefused("createThroughConstructorReference", "unwoven-calls-created.txt",
					() -> UnwovenCallsMain.createThroughConstructorReference(CREATED.toString()));
		} finally {
			Files.deleteIfExists(CREATED);
		}
		assertRefused("readThroughMethodReference", "nottrusted.txt",
				() -> UnwovenCallsMain.readThroughMethodReference(FOLDER + FORBIDDEN));
		assertRefused("openThroughConstructorReference", "nottrusted.txt",
				() -> UnwovenCallsMain.openThroughConstructorReference(FOLDER + FORBIDDEN));
		assertRefused("PassingReader.<init>", "nottrusted.txt",
				() -> UnwovenCallsMain.openThroughSuperConstructor(FOLDER + FORBIDDEN));
		assertRefused("listThroughUnboundReference", "subject",
				() -> UnwovenCallsMain.listThroughUnboundReference(FOLDER + "forbidden/subject"));
		assertRefused("", "OwnFile", () -> UnwovenCallsMain.listThroughSuper(PERMITTED_FOLDER));
	}

	/**
	 * Opens a file whose name the student's constructor changes. AspectJ only:
	 * instrumentation also checks the name before the change.
	 */
	private static void changedNames() {
		assertDoesNotThrow(() -> UnwovenCallsMain.openChangedNameThroughSuperConstructor(PERMITTED));
		assertRefused("PrefixedReader.<init>", "nottrusted.txt",
				() -> UnwovenCallsMain.openChangedNameThroughSuperConstructor(FORBIDDEN));
	}

	/**
	 * Connects to and listens on permitted and forbidden ports. As with files, a
	 * call on a student's own socket class is always refused.
	 */
	private static void network() {
		assertNotRefused(() -> UnwovenCallsMain.connectThroughConstructorReference("localhost", PORT));
		assertRefused("connectThroughConstructorReference", String.valueOf(PORT + 1),
				() -> UnwovenCallsMain.connectThroughConstructorReference("localhost", PORT + 1));
		assertRefused("", "OwnSocket", () -> UnwovenCallsMain.connectThroughSuper("localhost", PORT));
		assertRefused("OwnServerSocket.<init>", String.valueOf(PORT + 1),
				() -> UnwovenCallsMain.listenThroughSuperConstructor(PORT + 1));
	}

	/** Runs a permitted and a forbidden command. */
	private static void commands() {
		assertStartable(() -> UnwovenCallsMain.executeThroughMethodReference(FOLDER + FORBIDDEN));
		assertStartable(() -> UnwovenCallsMain.executeThroughBuilderReference(FOLDER + FORBIDDEN));
		assertRefused("executeThroughMethodReference", "trusted.txt",
				() -> UnwovenCallsMain.executeThroughMethodReference(FOLDER + PERMITTED));
		assertRefused("executeThroughBuilderReference", "trusted.txt",
				() -> UnwovenCallsMain.executeThroughBuilderReference(FOLDER + PERMITTED));
	}

	/**
	 * Starts each kind of thread once, as the policy permits, and once more, which
	 * is refused. A thread whose class overrides {@code start} counts once. With
	 * AspectJ an executor's override and the call through {@code super} in it count
	 * once too. Instrumentation counts the other task the override hands on as
	 * well, so its policies permit two.
	 */
	private static void threads() {
		assertDoesNotThrow(UnwovenCallsMain::startThroughMethodReference);
		assertDoesNotThrow(UnwovenCallsMain::startThroughSuper);
		assertDoesNotThrow(UnwovenCallsMain::executeThroughSuper);
		assertRefused("startThroughMethodReference", "ReferencedThread", UnwovenCallsMain::startThroughMethodReference);
		assertRefused("", "OwnThread", UnwovenCallsMain::startThroughSuper);
		assertRefused("", "Task", UnwovenCallsMain::executeThroughSuper);
	}

	/**
	 * Starts one thread each through overrides, as the policy permits, and a second
	 * one, which is refused. An override that hands on counts once, whoever calls
	 * it, and so does one that puts another task in place. AspectJ only:
	 * instrumentation checks inside the JDK, also below the calls of the JDK.
	 */
	private static void overrides() {
		assertDoesNotThrow(OverridesMain::createOwnTimer);
		assertRefused("createOwnTimer", "java.util.TimerThread", OverridesMain::createOwnTimer);
		assertRefused("createOwnDatagramSocket", "a datagram socket of the class",
				OverridesMain::createOwnDatagramSocket);
		assertDoesNotThrow(OverridesMain::submitToHandingPool);
		assertRefused("submitToHandingPool", "SubmittedTask", OverridesMain::submitToHandingPool);
		assertDoesNotThrow(OverridesMain::runOnHandingPool);
		assertRefused("runOnHandingPool", "AsyncTask", OverridesMain::runOnHandingPool);
		assertDoesNotThrow(OverridesMain::executeOnHandingThread);
		assertRefused("executeOnHandingThread", "FactoryTask", OverridesMain::executeOnHandingThread);
		assertDoesNotThrow(OverridesMain::executeThroughTwoHandingOverrides);
		assertRefused("executeThroughTwoHandingOverrides", "HandedTask",
				OverridesMain::executeThroughTwoHandingOverrides);
		assertDoesNotThrow(OverridesMain::executeThroughTwoChangingOverrides);
		assertRefused("", "ChangedTask", OverridesMain::executeThroughTwoChangingOverrides);
		assertRefused("again", "RepeatedTask", OverridesMain::executeTwicePastAnOverride);
		ExecutorService pool = OverridesMain.handingPool();
		try {
			assertDoesNotThrow(() -> pool.execute(() -> {
			}));
		} finally {
			pool.shutdown();
		}
	}

	/**
	 * Hands tasks to executors of the student. A batch stays the one that was
	 * checked, and a task counts once although the executor wraps it itself. The
	 * policy permits two tasks for each. AspectJ only: with instrumentation the
	 * call is no different from a direct one.
	 */
	private static void handOvers() {
		assertRefused("", "tasks", HandOversMain::invokeAnyThroughReference);
		assertRefused("", "tasks", HandOversMain::invokeAllThroughSuper);
		assertFalse(HandOversMain.hasUnlistedRun());
		assertDoesNotThrow(HandOversMain::submitThroughReference);
		assertDoesNotThrow(HandOversMain::submitThroughSuper);
		assertRefused("submitThroughReference", "WrappedTask", HandOversMain::submitThroughReference);
	}

	/**
	 * Opens a file through a reference where the policy lets the code create it and
	 * not overwrite it, and another file appears there after the check.
	 */
	private void fileAppearing() throws Exception {
		assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
		Path source = Files.writeString(compiled.resolve("Creator.java"), CREATOR);
		assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", compiled.toString(),
				source.toString()));
		Files.deleteIfExists(CREATED);
		try (URLClassLoader loader = new URLClassLoader(new URL[] { compiled.toUri().toURL() },
				UnwovenCallsTest.class.getClassLoader())) {
			Method create = loader.loadClass(UnwovenCallsMain.class.getPackageName() + ".Creator")
					.getMethod("createThroughOptionSetReference", String.class, FileAttribute.class);
			assertRefused("createThroughOptionSetReference", "unwoven-calls-created.txt", () -> {
				try {
					create.invoke(null, CREATED.toString(), creating(CREATED));
				} catch (InvocationTargetException refused) {
					throw refused.getCause();
				}
			});
		} finally {
			Files.deleteIfExists(CREATED);
		}
	}

	/**
	 * Returns an attribute that creates a file when the JDK reads it.
	 *
	 * @param file the file
	 * @return the attribute
	 */
	private static FileAttribute<?> creating(Path file) {
		return new FileAttribute<Object>() {

			@Override
			public String name() {
				return "posix:permissions";
			}

			@Override
			public Object value() {
				assertDoesNotThrow(() -> Files.createFile(file));
				return PosixFilePermissions.fromString("rw-------");
			}
		};
	}

	/**
	 * Expects the usual refusal, naming the student's method and what it reached.
	 *
	 * @param method what the refusal says of the method
	 * @param target what it says of the target
	 * @param call   the student code
	 */
	private static void assertRefused(String method, String target, Executable call) {
		String message = assertThrows(SecurityException.class, call).getMessage();
		assertTrue(message.contains("Student-Code") && message.contains(method) && message.contains(target), message);
		assertFalse(message.contains("lambda$ares$"), message);
	}

	/**
	 * Expects that Ares lets a command through. The file is no program, so some
	 * systems do not start it.
	 *
	 * @param call the student code
	 */
	private static void assertStartable(Executable call) {
		try {
			call.execute();
		} catch (IOException notAProgram) {
			assertFalse(notAProgram.getMessage().isEmpty());
		} catch (Throwable refused) {
			fail(refused);
		}
	}

	/**
	 * Expects that Ares lets a connection through. The system refuses it, unless a
	 * program happens to listen there.
	 *
	 * @param call the student code
	 */
	private static void assertNotRefused(Executable call) {
		try {
			call.execute();
		} catch (java.net.ConnectException nothingListens) {
			assertFalse(nothingListens.getMessage().isEmpty());
		} catch (Throwable refused) {
			fail(refused);
		}
	}
}
