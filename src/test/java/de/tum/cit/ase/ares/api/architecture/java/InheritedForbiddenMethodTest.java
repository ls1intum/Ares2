package de.tum.cit.ase.ares.api.architecture.java;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import javax.swing.JFrame;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.ibm.wala.ipa.callgraph.CallGraph;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitTestCaseCollection;
import de.tum.cit.ase.ares.api.architecture.java.wala.CustomCallgraphBuilder;
import de.tum.cit.ase.ares.api.architecture.java.wala.JavaWalaTestCaseCollection;
import de.tum.cit.ase.ares.api.architecture.java.wala.WalaRule;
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
	 * interface, a reference, a parent interface, an inherited class, an abstract
	 * class a test may extend, a pool, a call through {@code super}, and for an
	 * entry that names no parameters.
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
			TERMINATE_JVM | interface Closer { void setDefaultCloseOperation(int o); } static abstract class Base extends javax.swing.JFrame implements Closer { } public static void call(Closer c) { c.setDefaultCloseOperation(3); }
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
			TERMINATE_JVM | interface Closer { void setDefaultCloseOperation(int o); } static abstract class Base extends javax.swing.JFrame implements Closer { public abstract void setDefaultCloseOperation(int o); } static class Frame extends Base { int kept; public void setDefaultCloseOperation(int o) { kept = o; } } public static void call(Base f) { Closer c = f; c.setDefaultCloseOperation(3); }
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
	 * The same holds for an entry that names a class of the JDK and no method, but
	 * only for a method that class has. Any other call stays allowed.
	 *
	 * @throws IOException if the fixture cannot be written or changed
	 */
	@Test
	void aMissingSuperclassIsNotTakenAsHarmlessForAWholeClass() throws IOException {
		Path classFolder = compileFixture("interface Reader { Object readObject() throws Exception; int size(); } "
				+ "static class Base extends java.io.ObjectInputStream { Base() throws java.io.IOException { } "
				+ "public int size() { return 0; } } static class In extends Base implements Reader { "
				+ "In() throws java.io.IOException { } } static class Reading { "
				+ "static Object call(Reader r) throws Exception { return r.readObject(); } } "
				+ "static class Sizing { static int call(Reader r) { return r.size(); } }");
		Files.delete(classFolder.resolve("student/inherit/Calling$Base.class"));
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);

		assertThatThrownBy(() -> checkWithArchunit(JavaArchitectureTestCaseSupported.SERIALIZATION, classes))
				.isInstanceOf(SecurityException.class).hasMessageContaining("Calling$In");
		Files.delete(classFolder.resolve("student/inherit/Calling$Reading.class"));
		JavaClasses withoutReading = new ClassFileImporter().importPath(classFolder);
		assertThatCode(() -> checkWithArchunit(JavaArchitectureTestCaseSupported.SERIALIZATION, withoutReading))
				.doesNotThrowAnyException();
	}

	/**
	 * With an unknown superclass, an entry that names a package, a class or an
	 * abstract method is decided by the methods the JDK has there, in classes it
	 * can extend. Any other method is allowed, and so is an entry for another Java
	 * version.
	 *
	 * @param entry   the forbidden entry
	 * @param method  the method the unknown superclass brings
	 * @param call    how it is called
	 * @param refused whether the call is refused
	 * @throws IOException if the fixture cannot be written or changed
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			javax.net.ssl | String[] getDefaultCipherSuites() | getDefaultCipherSuites() | true
			javax.net.ssl | int harmless() | harmless() | false
			java.util.prefs.Preferences.get | String get(String key, String other) | get("", "") | true
			java.util.prefs.Preferences.get | String getOther(String key, String other) | getOther("", "") | false
			java.util.concurrent.Executor | void execute(Runnable task) | execute(null) | true
			java.util.concurrent.ThreadPoolExecutor | void rejectedExecution(Runnable r, java.util.concurrent.ThreadPoolExecutor e) | rejectedExecution(null, null) | true
			java.lang.reflect | String toString() | toString() | false
			java.lang.invoke.MethodHandle | java.util.Optional describeConstable() | describeConstable() | false
			java.lang.reflect.Executable | int getModifiers() | getModifiers() | false
			java.net.URLConnection | String getContentType() | getContentType() | true
			java.lang.missing.Version.method | int harmless() | harmless() | false
			java.lang.missing | int harmless() | harmless() | false
			""")
	void anUnknownSuperclassIsDecidedByWhatTheEntryNames(String entry, String method, String call, boolean refused)
			throws IOException {
		Path classFolder = compileFixture("interface Asked { " + method + "; } static class Base { public " + method
				+ " { throw new IllegalStateException(); } } static class In extends Base implements Asked { } "
				+ "public static void call(Asked a) { a." + call + "; }");
		Files.delete(classFolder.resolve("student/inherit/Calling$Base.class"));
		JavaAccess<?> access = callOnAsked(classFolder);

		if (refused) {
			assertThatThrownBy(() -> ForbiddenMethodMatcher.matchesInheritedImplementation(access, List.of(entry)))
					.isInstanceOf(SecurityException.class).hasMessageContaining("Calling$In");
		} else {
			assertThat(ForbiddenMethodMatcher.matchesInheritedImplementation(access, List.of(entry))).isFalse();
		}
	}

	/**
	 * An entry names the abstract method, and a class of the JDK below it has the
	 * body the student's class inherits. The call is refused, whether the class
	 * extends that one directly or through a superclass only WALA knows.
	 *
	 * @throws IOException if the fixture cannot be written or changed
	 */
	@Test
	void anEntryForTheAbstractMethodCoversItsBody() throws IOException {
		Path classFolder = compileFixture("interface Asked { String get(String key, String other); } "
				+ "static abstract class Base extends java.util.prefs.AbstractPreferences { Base() { super(null, \"\"); } } "
				+ "static class In extends Base implements Asked { protected void putSpi(String k, String v) { } "
				+ "protected String getSpi(String k) { return null; } protected void removeSpi(String k) { } "
				+ "protected void removeNodeSpi() { } protected String[] keysSpi() { return null; } "
				+ "protected String[] childrenNamesSpi() { return null; } protected void syncSpi() { } "
				+ "protected void flushSpi() { } protected java.util.prefs.AbstractPreferences childSpi(String n) { "
				+ "return null; } } public static void call(Asked a) { a.get(\"\", \"\"); }");
		List<String> entry = List.of("java.util.prefs.Preferences.get");
		var hierarchy = callGraphOf(classFolder).getClassHierarchy();

		assertThat(ForbiddenMethodMatcher.matchesInheritedImplementation(callOnAsked(classFolder), entry)).isTrue();
		Files.delete(classFolder.resolve("student/inherit/Calling$Base.class"));
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);
		assertThatThrownBy(
				() -> new WalaRule("preferences", Set.copyOf(entry)).checkDirectAccesses(classes, Set.of(), hierarchy))
						.isInstanceOf(AssertionError.class).hasMessageContaining("Calling.call(");
	}

	/**
	 * A class of the student declares the method again as abstract, so no class
	 * below it can run the body of the JDK. The call is allowed, whether the class
	 * was imported or only WALA knows it.
	 *
	 * @throws IOException if the fixture cannot be written or changed
	 */
	@Test
	void aMethodMadeAbstractAgainHidesTheBodyOfTheJdk() throws IOException {
		Path classFolder = compileFixture("static abstract class Base extends java.util.prefs.AbstractPreferences { "
				+ "Base() { super(null, \"\"); } public abstract String get(String key, String other); } "
				+ "static abstract class Asked extends Base { } public static void call(Asked a) { a.get(\"\", \"\"); }");
		List<String> entry = List.of("java.util.prefs.Preferences.get");
		var hierarchy = callGraphOf(classFolder).getClassHierarchy();

		assertThat(ForbiddenMethodMatcher.matchesInheritedImplementation(callOnAsked(classFolder), entry)).isFalse();
		Files.delete(classFolder.resolve("student/inherit/Calling$Base.class"));
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);
		assertThatCode(
				() -> new WalaRule("preferences", Set.copyOf(entry)).checkDirectAccesses(classes, Set.of(), hierarchy))
						.doesNotThrowAnyException();
	}

	/**
	 * A superclass nobody knows matters only for a call that could be forbidden.
	 * WALA refuses that one and accepts any other.
	 *
	 * @throws IOException if the fixture cannot be written or changed
	 */
	@Test
	void aSuperclassUnknownToWalaMattersOnlyForAForbiddenCall() throws IOException {
		var hierarchy = callGraphOf(compileFixture("public static void call() { }")).getClassHierarchy();
		Path classFolder = compileFixture("interface Asked { int harmless(); void setDefaultCloseOperation(int o); } "
				+ "static class Base { public int harmless() { return 0; } public void setDefaultCloseOperation(int o) { "
				+ "} } static class In extends Base implements Asked { } static class Harmless { static int call(Asked a) "
				+ "{ return a.harmless(); } } static class Closing { static void call(Asked a) { "
				+ "a.setDefaultCloseOperation(3); } }");
		Files.delete(classFolder.resolve("student/inherit/Calling$Base.class"));
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);
		WalaRule rule = JavaWalaTestCaseCollection.NO_CLASS_MUST_TERMINATE_JVM;

		assertThatCode(() -> rule.checkDirectAccesses(classes.that(JavaClass.Predicates.simpleName("Harmless")),
				Set.of(), hierarchy)).doesNotThrowAnyException();
		assertThatThrownBy(() -> rule.checkDirectAccesses(classes.that(JavaClass.Predicates.simpleName("Closing")),
				Set.of(), hierarchy)).isInstanceOf(SecurityException.class).hasMessageContaining("Calling$In");
	}

	/**
	 * A superclass only WALA knows is looked up there. The call is refused if that
	 * class inherits the forbidden method, and accepted if it has nothing to do
	 * with it or overrides it.
	 *
	 * @param rule    the rule that checks the call
	 * @param method  the method the interface declares
	 * @param call    how it is called
	 * @param base    what the superclass extends and declares
	 * @param refused whether the call is refused
	 * @throws IOException if the fixture cannot be written or changed
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			TERMINATE_JVM | void setDefaultCloseOperation(int o) | setDefaultCloseOperation(3) | { public void setDefaultCloseOperation(int o) { } } | false
			TERMINATE_JVM | void setDefaultCloseOperation(int o) | setDefaultCloseOperation(3) | extends javax.swing.JFrame { public void setDefaultCloseOperation(int o) { } } | false
			TERMINATE_JVM | void setDefaultCloseOperation(int o) | setDefaultCloseOperation(3) | extends javax.swing.JFrame { public void setDefaultCloseOperation(long o) { } } | true
			SERIALIZATION | void close() throws java.io.IOException | close() | extends java.io.ObjectInputStream { Base() throws java.io.IOException { } public void close() { } } | false
			SERIALIZATION | void close() throws java.io.IOException | close() | extends java.io.ObjectInputStream { Base() throws java.io.IOException { } } | true
			""")
	void aSuperclassOnlyWalaKnowsIsLookedUpThere(JavaArchitectureTestCaseSupported rule, String method, String call,
			String base, boolean refused) throws IOException {
		Path classFolder = compileFixture("interface Closer { " + method + "; } static class Base " + base
				+ " static class Frame extends Base implements Closer { Frame() throws java.io.IOException { } } "
				+ "public static void call(Frame f) throws java.io.IOException { Closer c = f; c." + call + "; }");
		var hierarchy = callGraphOf(classFolder).getClassHierarchy();
		Files.delete(classFolder.resolve("student/inherit/Calling$Base.class"));
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);

		var check = assertThatCode(() -> walaRuleOf(rule).checkDirectAccesses(classes, Set.of(), hierarchy));
		if (refused) {
			check.isInstanceOf(AssertionError.class).hasMessageContaining("Calling.call(");
		} else {
			check.doesNotThrowAnyException();
		}
	}

	/** A window of a library, whose method is harmless. */
	static class LibraryWindow extends JFrame {

		/** Ignores the value. */
		@Override
		public void setDefaultCloseOperation(int operation) {
			setName("library");
		}
	}

	/**
	 * A superclass only WALA knows can inherit its method from a library the
	 * running Java knows as well. Only a body of the JDK counts as forbidden.
	 *
	 * @throws IOException if the fixture cannot be written or changed
	 */
	@Test
	void aBodyFromALibraryIsNotTakenForOneOfTheJdk() throws IOException {
		Path classFolder = compileFixture("interface Asked { void setDefaultCloseOperation(int o); } "
				+ "static class Base extends javax.swing.JFrame { } static class Frame extends Base implements Asked { } "
				+ "public static void call(Asked a) { a.setDefaultCloseOperation(3); }");
		Files.delete(classFolder.resolve("student/inherit/Calling$Base.class"));
		JavaAccess<?> access = callOnAsked(classFolder);
		List<String> entry = List.of("javax.swing.JFrame.setDefaultCloseOperation(int)");

		assertThat(ForbiddenMethodMatcher.matchesInheritedImplementation(access, entry,
				windowWithTheBodyOf(LibraryWindow.class))).isFalse();
		assertThat(
				ForbiddenMethodMatcher.matchesInheritedImplementation(access, entry, windowWithTheBodyOf(JFrame.class)))
						.isTrue();
	}

	/**
	 * Answers like WALA for a window whose method another class implements.
	 *
	 * @param implementing the class with the body
	 * @return the answers
	 */
	private static ForbiddenMethodMatcher.UnknownClasses windowWithTheBodyOf(Class<?> implementing) {
		return new ForbiddenMethodMatcher.UnknownClasses() {

			/** Every class asked about is a window. */
			@Override
			public boolean inherits(String className, String ancestor) {
				return true;
			}

			/** Always names the same class. */
			@Override
			public Optional<String> implementingClass(String className, String method) {
				return Optional.of(implementing.getName());
			}
		};
	}

	/**
	 * If the class of the JDK was read as well, its method is still not taken for
	 * one the student wrote. The student's own override stays allowed.
	 *
	 * @param override the student's method, if any
	 * @param refused  whether the call is refused
	 * @throws IOException if the fixture cannot be written
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			'' | true
			@Override public void setDefaultCloseOperation(int o) { } | false
			""")
	void anImportedClassOfTheJdkIsNotTheStudents(String override, boolean refused) throws IOException {
		Path classFolder = compileFixture("interface Closer { void setDefaultCloseOperation(int o); } "
				+ "static class Frame extends javax.swing.JFrame implements Closer { " + override + " } "
				+ "public static void call(Frame f) { Closer c = f; c.setDefaultCloseOperation(3); }");
		URL window = JFrame.class.getResource("JFrame.class");
		JavaClasses imported = new ClassFileImporter().importUrls(List.of(classFolder.toUri().toURL(), window));

		assertThat(imported.get(JFrame.class).isFullyImported()).isTrue();
		JavaClasses checked = imported.that(JavaClass.Predicates.resideInAPackage("student.."));
		var check = assertThatCode(() -> checkWithArchunit(JavaArchitectureTestCaseSupported.TERMINATE_JVM, checked));
		if (refused) {
			check.isInstanceOf(AssertionError.class).hasMessageContaining("Calling.call(");
		} else {
			check.doesNotThrowAnyException();
		}
	}

	/**
	 * Finds the call on the fixture's interface.
	 *
	 * @param classFolder the folder holding the class files
	 * @return the call
	 */
	private static JavaAccess<?> callOnAsked(Path classFolder) {
		return new ClassFileImporter().importPath(classFolder).get("student.inherit.Calling").getAccessesFromSelf()
				.stream().filter(made -> made.getTargetOwner().getName().equals("student.inherit.Calling$Asked"))
				.findFirst().orElseThrow();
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
		WalaRule walaRule = walaRuleOf(rule);
		walaRule.checkDirectAccesses(classes, Set.of(), callGraph.getClassHierarchy());
		walaRule.check(callGraph);
	}

	/**
	 * Returns the WALA rule of a category.
	 *
	 * @param rule the category
	 * @return its rule
	 */
	private static WalaRule walaRuleOf(JavaArchitectureTestCaseSupported rule) {
		return switch (rule) {
		case TERMINATE_JVM -> JavaWalaTestCaseCollection.NO_CLASS_MUST_TERMINATE_JVM;
		case THREAD_CREATION -> JavaWalaTestCaseCollection.NO_CLASS_MUST_CREATE_THREADS;
		case SERIALIZATION -> JavaWalaTestCaseCollection.NO_CLASS_MUST_SERIALIZE;
		default -> throw new IllegalArgumentException(rule.name());
		};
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
