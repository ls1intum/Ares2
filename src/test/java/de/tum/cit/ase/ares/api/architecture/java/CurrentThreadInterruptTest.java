package de.tum.cit.ase.ares.api.architecture.java;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.ibm.wala.ipa.callgraph.CallGraph;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;

import de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitTestCaseCollection;
import de.tum.cit.ase.ares.api.architecture.java.archunit.TransitivelyAccessesMethodsCondition;
import de.tum.cit.ase.ares.api.architecture.java.wala.CustomCallgraphBuilder;
import de.tum.cit.ase.ares.api.architecture.java.wala.JavaWalaTestCaseCollection;
import de.tum.cit.ase.ares.api.architecture.java.wala.WalaRule;

/**
 * Checks which ways to write an interruption the static thread rule accepts:
 * only {@code Thread.currentThread().interrupt()}, where no other thread can be
 * meant. Each way is compiled while the test runs and handed to the ArchUnit
 * rule and to both passes of the WALA rule.
 */
class CurrentThreadInterruptTest {

	/** The package of every compiled fixture. */
	private static final String FIXTURE_PACKAGE = "student.interrupt";

	/** The call this test is about, as both engines report it. */
	private static final String INTERRUPT = "java.lang.Thread.interrupt()";

	/** Folder the fixtures are compiled into. */
	@TempDir
	Path temporaryDirectory;

	/**
	 * Interrupting the current thread passes in a catch block, over two lines,
	 * twice in one method, in a lambda and through another method.
	 *
	 * @param body the member of the fixture class
	 * @throws Exception if the fixture cannot be written or compiled
	 */
	@ParameterizedTest
	@ValueSource(strings = {
			"public static void call(Object o) { try { o.hashCode(); } catch (RuntimeException e) { Thread.currentThread().interrupt(); } }",
			"public static void call(Object o) { Thread\n.currentThread()\n.interrupt(); }",
			"public static void call(Object o) { if (o == null) { Thread.currentThread().interrupt(); } Thread.currentThread().interrupt(); }",
			"public static void call(Object o) { Runnable r = () -> Thread.currentThread().interrupt(); r.run(); }",
			"public static void call(Object o) { restore(); } static void restore() { Thread.currentThread().interrupt(); }" })
	void interruptingTheCurrentThreadPasses(String body) throws Exception {
		Path classFolder = compileFixture(body);
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);
		CallGraph callGraph = callGraphOf(classFolder);
		assertThat(classes).isNotEmpty();
		assertThatCode(() -> JavaArchunitTestCaseCollection.NO_CLASS_MUST_CREATE_THREADS.check(classes))
				.doesNotThrowAnyException();
		assertThatCode(() -> JavaWalaTestCaseCollection.NO_CLASS_MUST_CREATE_THREADS.checkDirectAccesses(classes,
				Set.of(), callGraph.getClassHierarchy())).doesNotThrowAnyException();
		assertThatCode(() -> JavaWalaTestCaseCollection.NO_CLASS_MUST_CREATE_THREADS.check(callGraph))
				.doesNotThrowAnyException();
	}

	/**
	 * Every way that may reach another thread is refused by both engines: a thread
	 * handed in, one kept in a field, a choice between two threads, a method
	 * reference, and one such call beside the accepted one, also in a helper class
	 * whose method is named like a generated one.
	 *
	 * @param body the member of the fixture class
	 * @throws Exception if the fixture cannot be written or compiled
	 */
	@ParameterizedTest
	@ValueSource(strings = { "public static void call(Thread other) { other.interrupt(); }",
			"static Thread kept = Thread.currentThread(); public static void call(Object o) { kept.interrupt(); }",
			"public static void call(Thread other) { (other == null ? Thread.currentThread() : other).interrupt(); }",
			"public static void call(Thread other) { (other != null ? other : Thread.currentThread()).interrupt(); }",
			"public static void call(Thread other) { (switch (other.getName()) { case \"a\" -> other; default -> Thread.currentThread(); }).interrupt(); }",
			"public static Runnable call(Object o) { return Thread.currentThread()::interrupt; }",
			"public static java.util.function.Consumer<Thread> call(Object o) { return Thread::interrupt; }",
			"public static void call(Thread other) { Thread.currentThread().interrupt(); other.interrupt(); }",
			"public static void call(Thread other) { Thread.currentThread(); other.interrupt(); }",
			"public static void call(Thread other) { Thread.currentThread().interrupt(); Helper.access$000(other); } static class Helper { static void access$000(Thread other) { other.interrupt(); } }",
			"public static java.util.function.Consumer<Thread> call(Object o) { Thread.currentThread().interrupt(); return Helper::lambda$run$0; } static class Helper { static void lambda$run$0(Thread other) { other.interrupt(); } }",
			"public static void call(Thread other) { Thread.currentThread().interrupt(); Sub.access$000(other); } static class Sub extends Helper { } static class Helper { static void access$000(Thread other) { other.interrupt(); } }" })
	void interruptingAThreadThatMayBeAnotherIsRefused(String body) throws Exception {
		Path classFolder = compileFixture(body);
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);
		assertThatThrownBy(() -> JavaArchunitTestCaseCollection.NO_CLASS_MUST_CREATE_THREADS.check(classes))
				.isInstanceOf(AssertionError.class).hasMessageContaining(INTERRUPT);
		assertThatThrownBy(
				() -> JavaWalaTestCaseCollection.NO_CLASS_MUST_CREATE_THREADS.checkDirectAccesses(classes, Set.of()))
						.isInstanceOf(AssertionError.class).hasMessageContaining(INTERRUPT);
	}

	/**
	 * {@code super.interrupt()} is refused, since the object may be any thread. The
	 * rules look for this call alone, because the constructor of the subclass
	 * breaks the full thread rule too.
	 *
	 * @throws Exception if the fixture cannot be written or compiled
	 */
	@Test
	void superInterruptIsRefused() throws Exception {
		JavaClasses classes = new ClassFileImporter().importPath(compileFixture(
				"static class Own extends Thread { @Override public void interrupt() { super.interrupt(); } }"));
		DescribedPredicate<JavaAccess<?>> interrupts = DescribedPredicate.describe("interrupts",
				access -> INTERRUPT.equals(access.getTarget().getFullName()));
		assertThatThrownBy(() -> ArchRuleDefinition.noClasses()
				.should(new TransitivelyAccessesMethodsCondition(interrupts)).check(classes))
						.isInstanceOf(AssertionError.class).hasMessageContaining(INTERRUPT);
		assertThatThrownBy(() -> new WalaRule("rule", Set.of(INTERRUPT)).checkDirectAccesses(classes, Set.of()))
				.isInstanceOf(AssertionError.class).hasMessageContaining(INTERRUPT);
	}

	/**
	 * The call-graph pass of WALA alone also refuses a method that interrupts a
	 * thread it created or got as a subclass, beside the accepted call.
	 *
	 * @param body the member of the fixture class
	 * @throws Exception if the fixture cannot be written or compiled
	 */
	@ParameterizedTest
	@ValueSource(strings = {
			"public static void call(Object o) { Thread other = new Thread(); Thread.currentThread().interrupt(); other.interrupt(); }",
			"public static void call(java.util.concurrent.ForkJoinWorkerThread other) { Thread.currentThread().interrupt(); other.interrupt(); }" })
	void theCallGraphPassRefusesAnotherThread(String body) throws Exception {
		CallGraph callGraph = callGraphOf(compileFixture(body));
		assertThatThrownBy(() -> new WalaRule("rule", Set.of(INTERRUPT)).check(callGraph))
				.isInstanceOf(AssertionError.class);
	}

	/**
	 * Builds the call graph of a compiled fixture.
	 *
	 * @param classFolder the folder holding the compiled package
	 * @return the call graph
	 */
	private static CallGraph callGraphOf(Path classFolder) {
		String classPath = classFolder.getParent().getParent().toString();
		return new CustomCallgraphBuilder(classPath).buildCallGraph(classPath);
	}

	/**
	 * Writes and compiles a fixture class with the given members, failing the test
	 * if the compiler reports an error.
	 *
	 * @param body the members of the class
	 * @return the folder holding the compiled package
	 * @throws Exception if the fixture cannot be written
	 */
	private Path compileFixture(String body) throws Exception {
		Path sourceDirectory = Files.createDirectories(temporaryDirectory.resolve("src"));
		Path outputDirectory = Files.createDirectories(temporaryDirectory.resolve("classes"));
		Path source = Files.writeString(sourceDirectory.resolve("Interrupting.java"),
				"package " + FIXTURE_PACKAGE + ";\npublic final class Interrupting {\n" + body + "\n}\n");
		JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
		assertThat(compiler).as("compiling the fixtures needs a JDK").isNotNull();
		ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
		int result = compiler.run(null, null, new PrintStream(diagnostics, true, StandardCharsets.UTF_8), "--release",
				"17", "-g", "-proc:none", "-d", outputDirectory.toString(), source.toString());
		assertThat(result).as(diagnostics.toString(StandardCharsets.UTF_8)).isZero();
		return outputDirectory.resolve(FIXTURE_PACKAGE.replace('.', '/'));
	}
}
