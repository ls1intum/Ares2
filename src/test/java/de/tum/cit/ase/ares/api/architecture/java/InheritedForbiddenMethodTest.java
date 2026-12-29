package de.tum.cit.ase.ares.api.architecture.java;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.ibm.wala.ipa.callgraph.CallGraph;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitTestCaseCollection;
import de.tum.cit.ase.ares.api.architecture.java.wala.CustomCallgraphBuilder;
import de.tum.cit.ase.ares.api.architecture.java.wala.JavaWalaTestCaseCollection;
import de.tum.cit.ase.ares.testutilities.JavacFixtures;

/**
 * Checks calls on a type the student wrote that run a method of the JDK, since
 * a class behind that type inherits it. ArchUnit and WALA must decide alike.
 * Each fixture is compiled while the test runs and is never executed.
 */
class InheritedForbiddenMethodTest {

	/** A window and an interface that declares one of its methods. */
	private static final String WINDOW = "interface Closer { void setDefaultCloseOperation(int o); } "
			+ "static class Frame extends javax.swing.JFrame implements Closer { } ";

	/** An object reader and an interface that declares its method. */
	private static final String READER = "interface Reader { Object readObject() throws Exception; } "
			+ "static class In extends java.io.ObjectInputStream implements Reader { In() throws java.io.IOException { } } ";

	/** Folder the fixtures are compiled into. */
	@TempDir
	Path temporaryDirectory;

	/**
	 * A call that runs an inherited forbidden method is refused: through an
	 * interface, a reference, a parent interface, an inherited class, a pool, a
	 * call through {@code super}, and for an entry that names no parameters.
	 *
	 * @param rule    the rule that refuses the call
	 * @param members the members of the fixture class
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			TERMINATE_JVM | WINDOW public static void call(Frame f) { Closer c = f; c.setDefaultCloseOperation(3); }
			TERMINATE_JVM | WINDOW public static void call(Frame f, int o) { Closer c = f; java.util.function.IntConsumer s = c::setDefaultCloseOperation; s.accept(o); }
			TERMINATE_JVM | WINDOW interface Named extends Closer { } static class Other extends javax.swing.JFrame implements Named { } public static void call(Other f) { Closer c = f; c.setDefaultCloseOperation(3); }
			TERMINATE_JVM | interface Closer { void setDefaultCloseOperation(int o); } static class Base extends javax.swing.JFrame { } static class Frame extends Base implements Closer { } public static void call(Frame f) { Closer c = f; c.setDefaultCloseOperation(3); }
			THREAD_CREATION | interface Runner { void execute(Runnable task); } static class Pool extends java.util.concurrent.ScheduledThreadPoolExecutor implements Runner { Pool() { super(1); } } public static void call(Pool p) { Runner r = p; r.execute(null); }
			SERIALIZATION | READER public static Object call(In in) throws Exception { Reader r = in; return r.readObject(); }
			SERIALIZATION | READER public static Object call(In in) throws Exception { return in.readObject(); }
			SERIALIZATION | interface Filling { int read(byte[] b, int o, int l) throws java.io.IOException; } static class In extends java.io.ObjectInputStream implements Filling { In() throws java.io.IOException { } } public static int call(In in) throws java.io.IOException { Filling f = in; return f.read(new byte[1], 0, 1); }
			SERIALIZATION | READER static class Loud extends In { Loud() throws java.io.IOException { } Object call(int n) throws Exception { return super.readObject(); } }
			""")
	void anInheritedForbiddenMethodIsRefused(JavaArchitectureTestCaseSupported rule, String members)
			throws IOException {
		Path classFolder = compileFixture(members);
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);

		assertThatThrownBy(() -> checkWithArchunit(rule, classes)).isInstanceOf(AssertionError.class)
				.hasMessageContaining(".call(");
		assertThatThrownBy(() -> checkWithWala(rule, classes, callGraphOf(classFolder)))
				.isInstanceOf(AssertionError.class);
	}

	/**
	 * A call that cannot run the forbidden method is allowed: a harmless value, a
	 * method the student overrides, another parameter list, a static method of the
	 * same name, and an interface no such class implements.
	 *
	 * @param rule    the rule that must accept the call
	 * @param members the members of the fixture class
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			TERMINATE_JVM | WINDOW public static void call(Frame f) { Closer c = f; c.setDefaultCloseOperation(2); }
			TERMINATE_JVM | interface Closer { void setDefaultCloseOperation(int o); } static class Frame extends javax.swing.JFrame implements Closer { int kept; @Override public void setDefaultCloseOperation(int o) { kept = o; } } public static void call(Frame f) { Closer c = f; c.setDefaultCloseOperation(3); }
			TERMINATE_JVM | interface Closer { void setDefaultCloseOperation(long o); } static class Frame extends javax.swing.JFrame implements Closer { long kept; public void setDefaultCloseOperation(long o) { kept = o; } } public static void call(Frame f) { Closer c = f; c.setDefaultCloseOperation(3L); }
			TERMINATE_JVM | interface Closer { static void setDefaultCloseOperation(int o) { } } static class Frame extends javax.swing.JFrame implements Closer { } public static void call(Frame f) { Closer.setDefaultCloseOperation(3); }
			TERMINATE_JVM | interface Closer { void setDefaultCloseOperation(int o); } static class Frame extends javax.swing.JFrame { } static class Door implements Closer { int kept; public void setDefaultCloseOperation(int o) { kept = o; } } public static void call(Door d, Frame f) { Closer c = d; c.setDefaultCloseOperation(3); }
			THREAD_CREATION | interface Sized { int size(); } static class Texts extends java.util.ArrayList<String> implements Sized { } public static int call(Texts t) { Sized s = t; return s.size(); }
			""")
	void aCallThatCannotRunTheForbiddenMethodIsAllowed(JavaArchitectureTestCaseSupported rule, String members)
			throws IOException {
		Path classFolder = compileFixture(members);
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);

		assertThat(classes).isNotEmpty();
		assertThatCode(() -> checkWithArchunit(rule, classes)).doesNotThrowAnyException();
		assertThatCode(() -> checkWithWala(rule, classes, callGraphOf(classFolder))).doesNotThrowAnyException();
	}

	/**
	 * A generic interface reaches the inherited method through a method the
	 * compiler adds to the class. That method is refused, whoever calls it.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void aMethodAddedForAGenericInterfaceIsRefused() throws IOException {
		Path classFolder = compileFixture("interface Runner<T> { void execute(T task); } static class Pool extends "
				+ "java.util.concurrent.ScheduledThreadPoolExecutor implements Runner<Runnable> { Pool() { super(1); } } "
				+ "public static void call(Pool p) { Runner<Runnable> r = p; r.execute(null); }");
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);

		assertThatThrownBy(() -> checkWithArchunit(JavaArchitectureTestCaseSupported.THREAD_CREATION, classes))
				.isInstanceOf(AssertionError.class).hasMessageContaining("Pool.execute(java.lang.Object)");
		assertThatThrownBy(() -> checkWithWala(JavaArchitectureTestCaseSupported.THREAD_CREATION, classes,
				callGraphOf(classFolder))).isInstanceOf(AssertionError.class);
	}

	/**
	 * A superclass that cannot be found may bring the forbidden method, so the call
	 * is refused rather than accepted.
	 *
	 * @throws IOException if the fixture cannot be written or changed
	 */
	@Test
	void aMissingSuperclassIsNotTakenAsHarmless() throws IOException {
		Path classFolder = compileFixture("interface Closer { void setDefaultCloseOperation(int o); } "
				+ "static class Base extends javax.swing.JFrame { } static class Frame extends Base implements Closer { } "
				+ "public static void call(Closer c) { c.setDefaultCloseOperation(3); }");
		Files.delete(classFolder.resolve("student/inherit/Calling$Base.class"));
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);

		assertThatThrownBy(() -> checkWithArchunit(JavaArchitectureTestCaseSupported.TERMINATE_JVM, classes))
				.isInstanceOf(SecurityException.class).hasMessageContaining("Calling$Frame");
	}

	/**
	 * Checks classes with the ArchUnit rule of a category.
	 *
	 * @param rule    the category
	 * @param classes the classes
	 */
	private static void checkWithArchunit(JavaArchitectureTestCaseSupported rule, JavaClasses classes) {
		JavaArchunitTestCaseCollection.allowAwareRuleFor(rule, Set.of(), Set.of()).check(classes);
	}

	/**
	 * Checks classes with both passes of the WALA rule of a category.
	 *
	 * @param rule      the category
	 * @param classes   the classes
	 * @param callGraph their call graph
	 */
	private static void checkWithWala(JavaArchitectureTestCaseSupported rule, JavaClasses classes,
			CallGraph callGraph) {
		var walaRule = switch (rule) {
		case TERMINATE_JVM -> JavaWalaTestCaseCollection.NO_CLASS_MUST_TERMINATE_JVM;
		case THREAD_CREATION -> JavaWalaTestCaseCollection.NO_CLASS_MUST_CREATE_THREADS;
		case SERIALIZATION -> JavaWalaTestCaseCollection.NO_CLASS_MUST_SERIALIZE;
		default -> throw new IllegalArgumentException(rule.name());
		};
		walaRule.checkDirectAccesses(classes, Set.of(), callGraph.getClassHierarchy());
		walaRule.check(callGraph);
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
	 * Compiles a fixture class, failing the test if the compiler reports an error.
	 * The folders look like a Maven project, where WALA finds the nested classes.
	 *
	 * @param members the members of the class, where a word in capitals at the
	 *                start stands for the shared types of that name
	 * @return the folder holding the class files
	 * @throws IOException if the fixture cannot be written
	 */
	private Path compileFixture(String members) throws IOException {
		String body = members.replaceFirst("^WINDOW ", WINDOW).replaceFirst("^READER ", READER);
		Files.writeString(temporaryDirectory.resolve("pom.xml"), "<project/>");
		return JavacFixtures.compileSourceTexts(temporaryDirectory.resolve("target"),
				Map.of("student/inherit/Calling.java",
						"package student.inherit; public final class Calling { " + body + " }"));
	}
}
