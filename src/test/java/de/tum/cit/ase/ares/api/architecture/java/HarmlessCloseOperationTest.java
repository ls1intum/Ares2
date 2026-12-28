package de.tum.cit.ase.ares.api.architecture.java;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.ibm.wala.ipa.callgraph.CallGraph;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitTestCaseCollection;
import de.tum.cit.ase.ares.api.architecture.java.wala.CustomCallgraphBuilder;
import de.tum.cit.ase.ares.api.architecture.java.wala.JavaWalaTestCaseCollection;
import de.tum.cit.ase.ares.testutilities.JavacFixtures;

/**
 * Checks which ways to set the close operation of a window the JVM termination
 * rule accepts: only the constants that cannot end the program. Each way is
 * compiled while the test runs and handed to the ArchUnit rule and to both
 * passes of the WALA rule. No window is ever created.
 */
class HarmlessCloseOperationTest {

	/** The name of the call this test is about. */
	private static final String CALL = "setDefaultCloseOperation(int)";

	/** Folder the fixtures are compiled into. */
	@TempDir
	Path temporaryDirectory;

	/**
	 * Doing nothing, hiding and disposing pass, on a frame, in a subclass and in a
	 * lambda, by name and by number.
	 *
	 * @param body the member of the fixture class
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = {
			"public static void call(JFrame f) { f.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE); }",
			"public static void call(JFrame f) { f.setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE); }",
			"public static void call(JFrame f) { f.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE); }",
			"public static void call(JFrame f) { f.setDefaultCloseOperation(2); f.setDefaultCloseOperation(1); }",
			"public static class Own extends JFrame { public void set() { setDefaultCloseOperation(DISPOSE_ON_CLOSE); } }",
			"public static Runnable call(JFrame f) { return () -> f.setDefaultCloseOperation(2); }" })
	void aHarmlessConstantPasses(String body) throws IOException {
		Path classFolder = compileFixture(body);
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);
		CallGraph callGraph = callGraphOf(classFolder);
		assertThat(classes).isNotEmpty();
		assertThatCode(() -> JavaArchunitTestCaseCollection.NO_CLASS_MUST_TERMINATE_JVM.check(classes))
				.doesNotThrowAnyException();
		assertThatCode(() -> JavaWalaTestCaseCollection.NO_CLASS_MUST_TERMINATE_JVM.checkDirectAccesses(classes,
				Set.of(), callGraph.getClassHierarchy())).doesNotThrowAnyException();
		assertThatCode(() -> JavaWalaTestCaseCollection.NO_CLASS_MUST_TERMINATE_JVM.check(callGraph))
				.doesNotThrowAnyException();
	}

	/**
	 * Every value that may end the program is refused by ArchUnit and by both
	 * passes of WALA: the constant for it, a parameter, a field, a choice, a sum, a
	 * variable, and one such call beside an accepted one.
	 *
	 * @param body the member of the fixture class
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "public static void call(JFrame f) { f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE); }",
			"public static void call(JFrame f, int operation) { f.setDefaultCloseOperation(operation); }",
			"static int kept = 3; public static void call(JFrame f) { f.setDefaultCloseOperation(kept); }",
			"public static void call(JFrame f, boolean b) { f.setDefaultCloseOperation(b ? 3 : 1); }",
			"public static void call(JFrame f, boolean b) { f.setDefaultCloseOperation(b ? 1 : 3); }",
			"public static void call(JFrame f, int one) { f.setDefaultCloseOperation(one + 2); }",
			"public static void call(JFrame f) { int operation = 3; f.setDefaultCloseOperation(operation); }",
			"public static void call(JFrame f) { f.setDefaultCloseOperation(-1); }",
			"public static void call(JFrame f) { f.setDefaultCloseOperation(2); f.setDefaultCloseOperation(3); }" })
	void aValueThatMayEndTheProgramIsRefused(String body) throws IOException {
		Path classFolder = compileFixture(body);
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);
		CallGraph callGraph = callGraphOf(classFolder);
		assertRefusedDirectly(classes);
		assertThatThrownBy(() -> JavaWalaTestCaseCollection.NO_CLASS_MUST_TERMINATE_JVM.check(callGraph))
				.isInstanceOf(AssertionError.class).hasMessageContaining(CALL);
	}

	/**
	 * A method reference, an override that passes its value on, and a harmful call
	 * in a helper class whose method is named like a generated one are refused by
	 * ArchUnit and by the direct pass of WALA.
	 *
	 * @param body the member of the fixture class
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = {
			"public static java.util.function.IntConsumer call(JFrame f) { f.setDefaultCloseOperation(2); return f::setDefaultCloseOperation; }",
			"public static void call(Own f) { f.setDefaultCloseOperation(2); } public static class Own extends JFrame { @Override public void setDefaultCloseOperation(int o) { super.setDefaultCloseOperation(o + 1); } }",
			"public static void call(JFrame f) { f.setDefaultCloseOperation(2); Helper.access$000(f); } static class Helper { static void access$000(JFrame f) { f.setDefaultCloseOperation(3); } }",
			"public static java.util.function.Consumer<JFrame> call(JFrame f) { f.setDefaultCloseOperation(2); return Helper::lambda$run$0; } static class Helper { static void lambda$run$0(JFrame f) { f.setDefaultCloseOperation(3); } }" })
	void aHiddenHarmfulCallIsRefused(String body) throws IOException {
		assertRefusedDirectly(new ClassFileImporter().importPath(compileFixture(body)));
	}

	/**
	 * Expects ArchUnit and the direct pass of WALA to refuse the classes, naming
	 * the call.
	 *
	 * @param classes the compiled fixture
	 */
	private static void assertRefusedDirectly(JavaClasses classes) {
		assertThatThrownBy(() -> JavaArchunitTestCaseCollection.NO_CLASS_MUST_TERMINATE_JVM.check(classes))
				.isInstanceOf(AssertionError.class).hasMessageContaining(CALL);
		assertThatThrownBy(
				() -> JavaWalaTestCaseCollection.NO_CLASS_MUST_TERMINATE_JVM.checkDirectAccesses(classes, Set.of()))
						.isInstanceOf(AssertionError.class).hasMessageContaining(CALL);
	}

	/**
	 * Builds the call graph of a compiled fixture.
	 *
	 * @param classFolder the folder holding the class files
	 * @return the call graph
	 */
	private static CallGraph callGraphOf(Path classFolder) {
		String classPath = classFolder.toString();
		return new CustomCallgraphBuilder(classPath).buildCallGraph(classPath);
	}

	/**
	 * Compiles a fixture class with the given members, failing the test if the
	 * compiler reports an error.
	 *
	 * @param body the members of the class
	 * @return the folder holding the class files
	 * @throws IOException if the fixture cannot be written
	 */
	private Path compileFixture(String body) throws IOException {
		return JavacFixtures.compileSourceTexts(temporaryDirectory, Map.of("student/window/Closing.java",
				"package student.window; import javax.swing.*; public final class Closing { " + body + " }"));
	}
}
