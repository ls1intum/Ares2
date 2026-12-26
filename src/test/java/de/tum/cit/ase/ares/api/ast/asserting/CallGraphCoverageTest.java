package de.tum.cit.ase.ares.api.ast.asserting;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ParserConfiguration.LanguageLevel;
import com.github.javaparser.StaticJavaParser;

import de.tum.cit.ase.ares.api.ast.AstSourceFiles;

/**
 * Checks that the recursion check sees recursion through method references,
 * constructors, records, field initialisers and the implicit super() call, and
 * that common honest code with such constructs still passes without an error.
 */
class CallGraphCoverageTest {

	/**
	 * The language level of every check here.
	 */
	private static final LanguageLevel LEVEL = LanguageLevel.JAVA_17;

	/**
	 * A fresh folder for the files of one test.
	 */
	@TempDir
	Path directory;

	/**
	 * Writes a file of package {@code p}.
	 *
	 * @param name   the file name without folder
	 * @param source the source after the package line
	 * @throws IOException if the file cannot be written
	 */
	private void write(String name, String source) throws IOException {
		AstSourceFiles.write(directory, "p/" + name, "package p;\nimport java.util.*;\nimport java.util.function.*;\n"
				+ "import java.util.stream.*;\n" + source);
	}

	/**
	 * Asserts that the folder has unwanted recursion and that the message names the
	 * given method or constructor.
	 *
	 * @param named a part of the message
	 */
	private void assertRecursion(String named) {
		assertThatThrownBy(
				() -> UnwantedRecursionAssert.assertThatSourcesIn(directory).withLanguageLevel(LEVEL).hasNoRecursion())
						.isInstanceOf(AssertionError.class).hasMessageContaining(localized("ast.method.has_no"))
						.hasMessageContaining(named);
	}

	/**
	 * Asserts that the folder passes the check for unwanted recursion.
	 */
	private void assertNoRecursion() {
		assertThatCode(
				() -> UnwantedRecursionAssert.assertThatSourcesIn(directory).withLanguageLevel(LEVEL).hasNoRecursion())
						.doesNotThrowAnyException();
	}

	/**
	 * A method that calls itself through a reference to itself is recursive.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void seesRecursionThroughAMethodReference() throws IOException {
		write("A.java", "class A {\n  int fact(int n) {\n    IntUnaryOperator f = this::fact;\n"
				+ "    return n <= 1 ? 1 : n * f.applyAsInt(n - 1);\n  }\n}\n");

		assertRecursion("p.A.fact(int)");
	}

	/**
	 * A reference to another method is no recursion.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void acceptsAReferenceToAnotherMethod() throws IOException {
		write("A.java", "class A {\n  int twice(int n) { return 2 * n; }\n"
				+ "  List<Integer> all(List<Integer> l) { return l.stream().map(this::twice).collect(Collectors.toList()); }\n}\n");

		assertNoRecursion();
	}

	/**
	 * A constructor that creates an object of its own class is recursive, and the
	 * message names the constructor.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void seesRecursionThroughAConstructor() throws IOException {
		write("Node.java", "class Node {\n  Node next;\n  Node(int n) { if (n > 0) { next = new Node(n - 1); } }\n}\n");

		assertRecursion("p.Node.Node(int)");
	}

	/**
	 * A field initialiser that builds another object of its class is recursive,
	 * since every constructor runs it.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void seesRecursionThroughAFieldInitialiser() throws IOException {
		write("Chain.java",
				"class Chain {\n  Chain next = make();\n  static Chain make() { return new Chain(); }\n}\n");

		assertRecursion("p.Chain.make()");
	}

	/**
	 * An empty subclass whose implicit super() call reaches a constructor that
	 * creates the subclass is recursive.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void seesRecursionThroughTheImplicitSuperCall() throws IOException {
		write("W.java", "class W {\n  W() { new Sub(); }\n}\n");
		write("Sub.java", "class Sub extends W {\n}\n");

		assertRecursion("p.W.W()");
	}

	/**
	 * Compact record constructors that create each other across files are
	 * recursive.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void seesRecursionThroughCompactRecordConstructors() throws IOException {
		write("R.java", "record R(int a) {\n  R { if (a > 0) { new S(a - 1); } }\n}\n");
		write("S.java", "record S(int b) {\n  S { new R(b); }\n}\n");

		assertRecursion("p.R.R(int)");
	}

	/**
	 * A constructor call the parser finds ambiguous, because of overloads taking
	 * lambdas, still counts: it links to every constructor that takes its
	 * arguments.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void seesRecursionThroughAnAmbiguousConstructorCall() throws IOException {
		write("Node.java",
				"class Node {\n  Node(int d, IntUnaryOperator f) { if (d > 0) { new Node(d - 1, x -> x); } }\n"
						+ "  Node(int d, Supplier<Node> s) { }\n}\n");

		assertRecursion("p.Node.Node(int, java.util.function.IntUnaryOperator)");
	}

	/**
	 * Common honest code with constructor references, array constructor references,
	 * records, enums, builders, lambdas in field initialisers and ambiguous
	 * overloads passes without an error.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void acceptsHonestIdioms() throws IOException {
		write("Person.java", "record Person(String name) {\n"
				+ "  Person(String first, String last) { this(first + \" \" + last); }\n}\n");
		write("Temperature.java", "record Temperature(double celsius) {\n"
				+ "  Temperature(String text) { this(Double.parseDouble(text)); }\n}\n");
		write("Colour.java",
				"enum Colour {\n  RED, GREEN;\n  Colour other() { return this == RED ? GREEN : RED; }\n}\n");
		write("Idioms.java", "class Idioms {\n"
				+ "  private final PriorityQueue<int[]> queue = new PriorityQueue<>((x, y) -> Integer.compare(x[0], y[0]));\n"
				+ "  private final Comparator<Person> order = Comparator.comparing(Person::name).thenComparing(Person::name);\n"
				+ "  private final Map<String, List<Integer>> map = new HashMap<>();\n"
				+ "  Idioms() { map.computeIfAbsent(\"k\", x -> new ArrayList<>()).add(1); }\n"
				+ "  String[] names(List<String> l) { return l.toArray(String[]::new); }\n"
				+ "  List<Person> people(List<String> l) { return l.stream().map(Person::new).collect(Collectors.toList()); }\n"
				+ "  String fallback(Optional<String> o) { return o.orElseGet(String::new); }\n"
				+ "  static Builder builder() { return new Builder(); }\n"
				+ "  static final class Builder {\n    private String name;\n"
				+ "    Builder name(String n) { this.name = n; return this; }\n"
				+ "    Person build() { return new Person(name); }\n  }\n}\n");
		write("Box.java", "class Box {\n  Box(int d, IntUnaryOperator f) { }\n  Box(int d, IntSupplier s) { }\n"
				+ "  static Box make() { return new Box(1, () -> 1); }\n}\n");

		assertThatCode(() -> UnwantedRecursionAssert.assertThatSourcesIn(directory).withLanguageLevel(LEVEL)
				.withinPackage("p").hasNoRecursion()).doesNotThrowAnyException();
	}

	/**
	 * A call the parser finds ambiguous on this falls back to the methods of the
	 * class and its superclasses, so an inherited method still counts.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void seesRecursionThroughAnAmbiguousCallToAnInheritedMethod() throws IOException {
		write("Base.java", "class Base {\n  void h(Function<String, String> f) { new Sub(); }\n"
				+ "  void h(Supplier<String> s) { }\n}\n");
		write("Sub.java", "class Sub extends Base {\n  Sub() { this.h(String::valueOf); }\n}\n");

		assertRecursion("p.Sub.Sub()");
	}

	/**
	 * An ambiguous call without a receiver falls back to the methods of its own
	 * class, not to a method of the same name in an unrelated class.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void keepsAnAmbiguousCallWithoutReceiverInsideItsClass() throws IOException {
		write("A.java", "class A {\n  A() { h(String::valueOf); }\n  void h(Function<String, String> f) { }\n"
				+ "  void h(Supplier<String> s) { }\n}\n");
		write("B.java", "class B {\n  void h(Function<String, String> f) { new A(); }\n}\n");

		assertNoRecursion();
	}

	/**
	 * An instance initialiser block and an explicit super(...) call count for the
	 * constructors that run them.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void seesRecursionThroughInitialiserBlocksAndSuperCalls() throws IOException {
		write("Block.java", "class Block {\n  { make(); }\n  static Block make() { return new Block(); }\n}\n");
		assertRecursion("p.Block.make()");

		write("Block.java", "class Block {\n}\n");
		write("Parent.java", "class Parent {\n  Parent(int x) { new Child(); }\n}\n");
		write("Child.java", "class Child extends Parent {\n  Child() { super(1); }\n}\n");
		assertRecursion("p.Parent.Parent(int)");
	}

	/**
	 * A constructor reference and an implicit super() call reach only the
	 * constructor Java picks: the one the interface's method fits, and a fixed one
	 * before a varargs one.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void picksTheConstructorJavaPicks() throws IOException {
		write("Box.java", "class Box {\n  Box() { }\n  Box(int n) { Supplier<Box> f = Box::new; }\n}\n");
		write("P.java", "class P {\n  P() { }\n  P(String... xs) { new C(); }\n}\n");
		write("C.java", "class C extends P {\n}\n");
		assertNoRecursion();

		write("Box.java", "class Box {\n  Box() { }\n  Box(int n) { Function<Integer, Box> f = Box::new; }\n}\n");
		assertRecursion("p.Box.Box(int)");
	}

	/**
	 * Among constructors that all take the arguments, only the most specific one
	 * counts, and a varargs constructor taking an array counts as a fixed one.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void picksTheMostSpecificConstructor() throws IOException {
		write("C.java", "class C {\n  C(String s) { }\n  C(Object o) { Function<String, C> f = C::new; }\n}\n");
		assertNoRecursion();

		write("C.java", "class C {\n  C(Object o) { }\n"
				+ "  C(String... xs) { Function<String[], C> f = C::new; f.apply(xs); }\n}\n");
		assertRecursion("p.C.C(java.lang.String...)");
	}

	/**
	 * Java's choice holds for primitive widening, unboxing and varargs too: an int
	 * or Integer goes to the long constructor before the double one, no arguments
	 * go to String varargs before Object varargs, and an int to int varargs.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void picksTheMostSpecificConstructorForWideningAndVarargs() throws IOException {
		write("C.java", "class C {\n  C(long n) { }\n  C(double n) { IntFunction<C> f = C::new; }\n}\n");
		write("P.java", "class P {\n  P(Object... xs) { new Q(); }\n  P(String... xs) { }\n}\n");
		write("Q.java", "class Q extends P {\n}\n");
		write("D.java", "class D {\n  D(long n) { }\n  D(double n) { Function<Integer, D> f = D::new; }\n}\n");
		write("E.java", "class E {\n  E(int... xs) { }\n  E(long... xs) { IntFunction<E> f = E::new; }\n}\n");
		write("F.java", "class F {\n  F(long... xs) { }\n  F(double... xs) { Function<Integer, F> f = F::new; }\n}\n");

		assertNoRecursion();
	}

	/**
	 * A boxed argument reaches a constructor taking a supertype of its wrapper,
	 * such as Number for an int, or a type variable, before one taking Object.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void seesRecursionThroughABoxedArgument() throws IOException {
		write("C.java", "class C {\n  C(Object o) { }\n  C(Number n) { IntFunction<C> f = C::new; f.apply(1); }\n}\n");
		assertRecursion("p.C.C(java.lang.Number)");

		write("C.java",
				"class C {\n  C(Object o) { }\n  <T extends Number> C(T n) { IntFunction<C> f = C::new; f.apply(1); }\n}\n");
		assertRecursion("p.C.C(T)");
	}

	/**
	 * A private constructor the call site cannot reach does not hide the one Java
	 * then calls, even if the private one would be more specific.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void ignoresConstructorsTheCallSiteCannotReach() throws IOException {
		write("C.java", "class C {\n  private C(String s) { }\n  C(Object o) { new Maker(); }\n}\n");
		write("Maker.java", "class Maker {\n  Maker() { Function<String, C> f = C::new; f.apply(\"x\"); }\n}\n");

		assertRecursion("p.C.C(java.lang.Object)");
	}

	/**
	 * The recursion check looks at calls written in the source, not at calls that
	 * run: a method that only refers to itself counts as recursive.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void countsAReferenceThatIsNeverCalled() throws IOException {
		write("A.java", "class A {\n  void f() { Runnable r = this::f; }\n}\n");

		assertThatCode(
				() -> UnwantedRecursionAssert.assertThatSourcesIn(directory).withLanguageLevel(LEVEL).hasRecursion())
						.doesNotThrowAnyException();
	}

	/**
	 * A reference to another method of the same name, or to another constructor, is
	 * no recursion where the parser cannot tell which one it stands for.
	 *
	 * @param body the body of a class {@code A}
	 * @throws IOException if a file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = {
			"static IntUnaryOperator u; static int f(int n) { return n; }"
					+ " void f() { new Object() { void go() { u = A::f; } }; }",
			"IntUnaryOperator u; int f(int n) { return n; } void f() { u = this::f; }",
			"IntUnaryOperator u; int f(int n) { return n; } int f(String s) { u = this::f; return u.applyAsInt(1); }",
			"static ToIntFunction<A> u; int f() { return 1; } static int f(String s) { u = A::f; return 0; }",
			"static int by(A a, A b) { return 0; } int v() { return 1; } static List<A> by(List<A> l, boolean d) {"
					+ " Comparator<A> c = d ? A::by : Comparator.comparing(A::v); l.sort(c); return l; }",
			"static int add(int a, int b) { return a + b; } static int add(int[] n) {"
					+ " Map<String, IntBinaryOperator> m = Map.of(\"+\", A::add); return m.get(\"+\").applyAsInt(n[0], 1); }",
			"int f(int n) { return n; } Supplier<IntUnaryOperator> f() { return () -> this::f; }",
			"A(int n) { } A(boolean b) { IntFunction<A> f = b ? A::new : i -> null; }",
			"A(int n) { } A(int n, int m) { } static Map<String, IntFunction<A>> all = Map.of(\"a\", A::new);",
			"int f(int n) { return n; } Supplier<IntUnaryOperator> f() { return () -> { return this::f; }; }",
			"int f(int n) { return n; } void f() { IntUnaryOperator[] a = { this::f }; a[0].applyAsInt(1); }",
			"void f(Integer n) { } void f(Collection<? extends Integer> c) { c.forEach(this::f); }",
			"int f(int n) { return n; } void f() { List<IntUnaryOperator> l = new ArrayList<>(List.of(this::f)); }",
			"static class Q { Q(IntUnaryOperator g) { } } int f(int n) { return n; } void f(String s) { new Q(this::f); }",
			"int f(int n) { return n; } void f(String s) { IntUnaryOperator g = switch (s) { case \"a\" -> this::f;"
					+ " default -> { yield this::f; } }; g.applyAsInt(1); }",
			"int f(int n) { return n; } A() { var g = (IntUnaryOperator) this::f; g.applyAsInt(1); }",
			"int f(int n) { return n; } { var g = (IntUnaryOperator) this::f; g.applyAsInt(1); }" })
	void acceptsAReferenceToAnOverload(String body) throws IOException {
		write("A.java", "class A {\n" + body + "\n}\n");

		assertNoRecursion();
	}

	/**
	 * A reference to a method of the same name on another object, or to the one
	 * element version of a generic method, is no recursion.
	 *
	 * @param body the body of a generic class {@code A}
	 * @throws IOException if a file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "B A = new B(); Runnable r; void start() { r = A::start; r.run(); }",
			"B b = new B(); Runnable r; void start() { r = b::start; r.run(); }",
			"B b = new B(); void start() { Runnable r = b != null ? b::start : null; r.run(); }",
			"Consumer<String> c; void add(List<String> l, String s) { } void add(String s) { List<String> l = null; c = l::add; }",
			"Consumer<String> c; void println(String s) { c = System.out::println; c.accept(s); }",
			"Function<String, Integer> g; Map<String, Integer> m; Integer get(String s) { g = m::get; return g.apply(s); }",
			"Consumer<String> c; void add(String s) { c = Unknown.list::add; }",
			"Predicate<E> p; boolean contains(E e) { return true; }"
					+ " boolean contains(Collection<E> c) { p = this::contains; return c.stream().allMatch(p); }",
			"void add(E e) { } void add(List<E> c) { Consumer<E> k; k = this::add; c.forEach(k); }",
			"Function<E, A<E>> f; A(E e) { } A(List<E> l) { f = A::new; }" })
	void acceptsAReferenceToAnotherObjectOrElement(String body) throws IOException {
		write("A.java", "class A<E> {\n" + body + "\n}\nclass B {\nvoid start() { }\n}\n");

		assertNoRecursion();
	}

	/**
	 * A reference to the method or constructor that holds it counts although there
	 * are others of the name, where the code around it tells the interface.
	 *
	 * @param body      the body of a class {@code A}
	 * @param recursive the one that calls itself
	 * @throws IOException if a file cannot be written
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"int f(String s) { return 0; } int f(int n) { u = this::f; return u.applyAsInt(n - 1); } | p.A.f(int)",
			"int f(String s) { return 0; } int f(int n) { u = n > 1 ? (this::f) : null; return 0; } | p.A.f(int)",
			"int f() { return 0; } int f(int n) { var g = (IntUnaryOperator) this::f; return 0; } | p.A.f(int)",
			"Object f(String s) { return s; } IntFunction<Object> f(int n) { return this::f; } | p.A.f(int)",
			"int f(int n) { var g = (IntUnaryOperator) this::f; return 0; } | p.A.f(int)",
			"static int f() { return 0; } static int f(int n) { var g = (IntUnaryOperator) A::f; return 0; } | p.A.f(int)",
			"int f() { return 0; } int f(int n) { var g = (IntUnaryOperator & java.io.Serializable) this::f; return 0; } | p.A.f(int)",
			"A a; int f(String s) { return 0; } int f(int n) { u = a::f; return u.applyAsInt(n - 1); } | p.A.f(int)",
			"int f(String s) { return 0; } int f() { v = A::f; return v.applyAsInt(this); } | p.A.f()",
			"A(int n) { } A(int n, int m) { } Map<String, IntFunction<A>> all = Map.of(\"a\", A::new); | p.A.A(int)",
			"int f(String s) { return 0; } int f(int n) { Map<String, IntUnaryOperator> m = Map.of(\"f\", this::f); return 0; } | p.A.f(int)",
			"<T, R> R apply(Function<T, R> g, T t) { return g.apply(t); } int f(String s) { return 0; }"
					+ " int f(int n) { return apply(this::f, n); } | p.A.f(int)",
			"int f(String s) { return 0; } int f(int n) { IntUnaryOperator[] a = { this::f }; return 0; } | p.A.f(int)",
			"A(String s) { } A(int n) { w = A::new; w.apply(n - 1); } | p.A.A(int)" })
	void seesRecursionThroughAReferenceAmongOverloads(String body, String recursive) throws IOException {
		write("A.java",
				"class A {\nIntUnaryOperator u; ToIntFunction<A> v; static IntFunction<A> w;\n" + body + "\n}\n");

		assertRecursion(recursive);
	}

	/**
	 * A private method of another class does not hide the method Java picks: the
	 * reference reaches the public one, which calls back.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void seesRecursionPastAPrivateOverloadOfAnotherClass() throws IOException {
		write("A.java", "class A {\n  Consumer<String> c;\n  void go(B b) { c = b::f; c.accept(\"\"); }\n}\n");
		write("B.java",
				"class B {\n  private void f(String s) { }\n  public void f(Object o) { new A().go(this); }\n}\n");

		assertRecursion("p.B.f(java.lang.Object)");
	}

	/**
	 * A protected method of an unrelated class in another package does not hide the
	 * public one, nor does one of a superclass on an object of another subclass.
	 *
	 * @param heading the start of the class that holds the reference
	 * @throws IOException if a file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "public class A", "public class A extends q.B" })
	void seesRecursionPastAProtectedOverloadOfAnotherPackage(String heading) throws IOException {
		write("A.java", heading + " {\n  public void go(q.B b) { Supplier<Consumer<String>> s = () -> b::f; }\n}\n");
		AstSourceFiles.write(directory, "q/B.java", "package q;\nimport p.A;\npublic class B {\n"
				+ "  protected void f(String s) { }\n  public void f(Object o) { new A().go(this); }\n}\n");

		assertRecursion("q.B.f(java.lang.Object)");
	}

	/**
	 * An anonymous subclass in another package reaches a protected method through
	 * itself only, not through another object of the superclass.
	 *
	 * @param receiver what stands before the {@code ::}
	 * @param named    the method that takes part in the recursion
	 * @throws IOException if a file cannot be written
	 */
	@ParameterizedTest
	@CsvSource({ "b, q.B.f(java.lang.Object)", "this, q.B.f(java.lang.String)", "super, q.B.f(java.lang.String)" })
	void appliesProtectedAccessInAnAnonymousSubclass(String receiver, String named) throws IOException {
		write("A.java", "public class A {\n  public void go(q.B b) { new q.B() {\n"
				+ "    void run() { Supplier<Consumer<String>> s = () -> " + receiver + "::f; }\n  }; }\n}\n");
		String back = "new A().go(this);";
		boolean open = named.contains("Object");
		AstSourceFiles.write(directory, "q/B.java",
				"package q;\nimport p.A;\npublic class B {\n  protected void f(String s) { " + (open ? "" : back)
						+ " }\n  public void f(Object o) { " + (open ? back : "") + " }\n}\n");

		assertRecursion(named);
	}

	/**
	 * A reference stands for the overriding method, not for the overridden one of a
	 * superclass, also with a type variable as parameter.
	 *
	 * @param use how the overriding method is used
	 * @throws IOException if a file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "Supplier<Consumer<String>> s = () -> this::f;",
			"Supplier<Consumer<String>> s = () -> new A()::f;" })
	void acceptsAReferenceToAnOverridingMethod(String use) throws IOException {
		write("A.java", "class A extends B<String> {\n  void f(String s) { }\n  void go() { " + use + " }\n}\n");
		write("B.java", "class B<T> {\n  void f(T t) { new A().go(); }\n}\n");

		assertNoRecursion();
	}

	/**
	 * A subclass in another package reaches a protected method through itself.
	 *
	 * @param receiver what stands before the {@code ::}
	 * @throws IOException if a file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "this", "super", "new A()" })
	void seesRecursionThroughAnInheritedProtectedOverload(String receiver) throws IOException {
		write("A.java", "public class A extends q.B {\n  public void go() { Supplier<Consumer<String>> s = () -> "
				+ receiver + "::f; }\n}\n");
		AstSourceFiles.write(directory, "q/B.java", "package q;\nimport p.A;\npublic class B {\n"
				+ "  protected void f(String s) { new A().go(); }\n  public void f(Object o) { }\n}\n");

		assertRecursion("q.B.f(java.lang.String)");
	}

	/**
	 * A reference on an object whose type is a type variable counts for the methods
	 * of its bound.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void seesRecursionThroughAReceiverOfABoundedType() throws IOException {
		write("A.java", "class A<T extends A<T>> {\n  T next;\n  int f(String s) { return 0; }\n"
				+ "  int f(int n) { Supplier<IntUnaryOperator> s = () -> next::f; return 0; }\n}\n");

		assertRecursion("p.A.f(int)");
	}

	/**
	 * An anonymous subclass that overrides a method does not hide the recursion of
	 * the method itself.
	 *
	 * @param body the body of a class {@code A}
	 * @throws IOException if a file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = {
			"A l; IntUnaryOperator u; int f(int n) { u = l::f; return u.applyAsInt(n); }"
					+ " static A leaf() { return new A() { int f(int n) { return 0; } }; }",
			"Supplier<IntUnaryOperator> s; int f(int n) { s = () -> this::f; return 0; }"
					+ " static final A Z = new A() { int f(int n) { return 0; } };" })
	void seesRecursionDespiteAnAnonymousSubclass(String body) throws IOException {
		write("A.java", "class A {\n" + body + "\n}\n");

		assertRecursion("p.A.f(int)");
	}

	/**
	 * The type arguments of a class decide between its overloads, for constructors
	 * and for methods.
	 *
	 * @param body the body of a class {@code C<T>}
	 * @throws IOException if a file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "C(T t) { } C(CharSequence s) { Function<String, C<String>> f = C<String>::new; }",
			"void f(T t) { } void f(CharSequence s) { Supplier<Consumer<String>> c = () -> new C<String>()::f; }" })
	void acceptsAReferenceTheTypeArgumentsDecide(String body) throws IOException {
		write("C.java", "class C<T> {\n" + body + "\n}\n");

		assertNoRecursion();
	}

	/**
	 * A static method of an interface belongs to that interface only, so a
	 * reference on an object of a class that implements it does not reach it.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void countsAStaticMethodOfAnInterfaceForThatInterfaceOnly() throws IOException {
		write("I.java", "interface I {\n  static void f(String s) { new A().go(); }\n}\n");
		write("A.java", "class A implements I {\n  void f(Object o) { }\n"
				+ "  void go() { Supplier<Consumer<String>> s = () -> this::f; }\n}\n");

		assertNoRecursion();

		write("A.java", "class A implements I {\n  void f(Object o) { }\n"
				+ "  void go() { Supplier<Consumer<String>> s = () -> I::f; }\n}\n");

		assertRecursion("p.I.f(java.lang.String)");
	}

	/**
	 * A reference to the only method of a name counts, also where the parser cannot
	 * tell its type.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void seesRecursionThroughAnUnresolvedReferenceToTheOnlyMethod() throws IOException {
		write("A.java",
				"class A {\n  IntUnaryOperator u;\n  int f(int n) { u = this::f; return u.applyAsInt(n); }\n}\n");

		assertRecursion("p.A.f(int)");
	}

	/**
	 * The files are read in the encoding set for the parser, and a file that is no
	 * text in it is refused.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void readsTheFilesInTheEncodingOfTheParser() throws IOException {
		Path file = directory.resolve("A.java");
		Files.write(file, "class A { /* \u00fc */ void f() { } }".getBytes(StandardCharsets.ISO_8859_1));
		assertThatThrownBy(
				() -> UnwantedRecursionAssert.assertThatSourcesIn(directory).withLanguageLevel(LEVEL).hasNoRecursion())
						.isInstanceOf(AssertionError.class).hasMessageContaining("A.java");
		ParserConfiguration settings = StaticJavaParser.getParserConfiguration();
		Charset before = settings.getCharacterEncoding();
		settings.setCharacterEncoding(StandardCharsets.ISO_8859_1);
		try {
			assertNoRecursion();
		} finally {
			settings.setCharacterEncoding(before);
		}
	}
}
