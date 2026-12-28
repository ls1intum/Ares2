package de.tum.cit.ase.ares.api.aop.java.aspectj;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;
import net.bytebuddy.jar.asm.Type;

import de.tum.cit.ase.ares.api.internal.SecurityViolationFeedback;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityViolationFeedbackLevel;

/**
 * Checks that an AspectJ run refuses the constructs the woven aspects cannot
 * see, method references, calls through super and super constructors, and still
 * accepts the direct calls and lambdas AspectJ does check.
 */
class JavaAspectJUnobservableAccessCheckTest {

	/** A folder for the classes this test compiles. */
	@TempDir
	Path tempDir;

	/**
	 * Compiles one class with javac and reads every class in the folder.
	 *
	 * @param simpleName the class name in package {@code example}
	 * @param body       the class declaration without package line
	 * @return the classes compiled so far
	 */
	private JavaClasses compile(String simpleName, String body) throws IOException {
		Path source = tempDir.resolve("src/example/" + simpleName + ".java");
		Files.createDirectories(source.getParent());
		Files.writeString(source, "package example;\n" + body, StandardCharsets.UTF_8);
		Path classes = tempDir.resolve("classes");
		Files.createDirectories(classes);
		JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
		ByteArrayOutputStream messages = new ByteArrayOutputStream();
		int exitCode = compiler.run(null, messages, messages, "-d", classes.toString(), source.toString());
		assertEquals(0, exitCode, messages.toString(StandardCharsets.UTF_8));
		return new ClassFileImporter().importPath(classes);
	}

	/**
	 * Runs the check without a static rule.
	 *
	 * @param classes the classes
	 * @return the refusal
	 */
	private static SecurityException refused(JavaClasses classes) {
		return assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/** A method reference to a checked file method is refused and named. */
	@Test
	void aMethodReferenceToAFileMethodIsRefused() throws IOException {
		JavaClasses classes = compile("Ref", """
				public class Ref {
					interface Io { String read(java.nio.file.Path p) throws java.io.IOException; }
					static String go() throws Exception {
						Io f = java.nio.file.Files::readString;
						return f.read(java.nio.file.Path.of("x"));
					}
				}
				""");
		SecurityException refusal = refused(classes);
		assertTrue(refusal.getMessage().contains("example.Ref") && refusal.getMessage().contains("readString"),
				refusal.getMessage());
	}

	/** A constructor reference to a checked file constructor is refused. */
	@Test
	void aConstructorReferenceToAFileStreamIsRefused() throws IOException {
		JavaClasses classes = compile("CtorRef", """
				public class CtorRef {
					interface Open { java.io.FileInputStream open(String s) throws java.io.IOException; }
					static Object go() throws Exception {
						Open o = java.io.FileInputStream::new;
						return o.open("x");
					}
				}
				""");
		assertTrue(refused(classes).getMessage().contains("java.io.FileInputStream"));
	}

	/**
	 * The same read in a lambda or as a direct call, which AspectJ checks, passes.
	 */
	@Test
	void aLambdaAndADirectCallPass() throws IOException {
		JavaClasses classes = compile("Lambda",
				"""
						public class Lambda {
							interface Io { String read(java.nio.file.Path p) throws java.io.IOException; }
							static String go() throws Exception {
								Io f = p -> java.nio.file.Files.readString(p);
								return f.read(java.nio.file.Path.of("x")) + java.nio.file.Files.readString(java.nio.file.Path.of("y"));
							}
						}
						""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * Compiles one statement of student code beside functional interfaces that may
	 * throw.
	 *
	 * @param statement the statement
	 * @return the classes
	 */
	private JavaClasses compileStatement(String statement) throws IOException {
		return compile("Statement",
				"""
						import java.io.*; import java.net.*; import java.nio.channels.*; import java.nio.charset.*;
						import java.nio.file.*; import java.util.*; import java.util.concurrent.*; import java.util.zip.*;
						public class Statement {
							interface None { Object run() throws Exception; }
							interface One<A> { Object run(A a) throws Exception; }
							interface Two<A, B> { Object run(A a, B b) throws Exception; }
							interface Three<A, B, C> { Object run(A a, B b, C c) throws Exception; }
							interface Do<A> { void run(A a) throws Exception; }
							static void go(Thread thread, ExecutorService pool, File file, InputStream in, Object lock) throws Exception {
								%s
							}
						}
						"""
						.formatted(statement));
	}

	/**
	 * A reference to a method or constructor the aspects check is refused, and the
	 * message names what it reaches.
	 *
	 * @param reached   the signature the message names
	 * @param statement the student's statement
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			java.nio.file.Files.readString(java.nio.file.Path) | One<Path> r = Files::readString;
			java.io.FileInputStream.<init>(java.lang.String) | One<String> r = FileInputStream::new;
			java.io.File.delete() | List.of(file).forEach(File::delete);
			java.io.File.delete() | List.of(file).stream().filter(File::delete).count();
			java.io.File.delete() | Runnable r = () -> { Runnable inner = () -> List.of(file).forEach(File::delete); inner.run(); };
			java.io.File.delete() | Object o = new Object() { One<File> field = File::delete; };
			java.io.File.mkdir() | One<File> r = File::mkdir;
			java.io.FileReader.<init>(java.lang.String) | One<String> r = FileReader::new;
			java.io.FileWriter.<init>(java.io.File, java.nio.charset.Charset) | Two<File, Charset> r = FileWriter::new;
			java.io.PrintWriter.<init>(java.lang.String) | One<String> r = PrintWriter::new;
			java.util.Scanner.<init>(java.io.File) | One<File> r = Scanner::new;
			java.util.Scanner.<init>(java.nio.file.Path) | One<Path> r = Scanner::new;
			java.util.Formatter.<init>(java.lang.String) | One<String> r = Formatter::new;
			javax.imageio.ImageIO.write(java.awt.image.RenderedImage, java.lang.String, java.io.File) | Three<java.awt.image.RenderedImage, String, File> r = javax.imageio.ImageIO::write;
			javax.swing.filechooser.FileSystemView.getFiles(java.io.File, boolean) | Three<javax.swing.filechooser.FileSystemView, File, Boolean> r = javax.swing.filechooser.FileSystemView::getFiles;
			javax.xml.parsers.DocumentBuilder.parse(java.lang.String) | Two<javax.xml.parsers.DocumentBuilder, String> r = javax.xml.parsers.DocumentBuilder::parse;
			java.lang.Runtime.exec(java.lang.String) | One<String> r = Runtime.getRuntime()::exec;
			java.lang.ProcessBuilder.start() | None r = new ProcessBuilder("ls")::start;
			java.net.Socket.<init>(java.lang.String, int) | Two<String, Integer> r = Socket::new;
			java.net.ServerSocket.<init>(int) | One<Integer> r = ServerSocket::new;
			java.net.InetSocketAddress.<init>(java.lang.String, int) | Two<String, Integer> r = InetSocketAddress::new;
			java.net.ServerSocket.bind(java.net.SocketAddress) | Do<SocketAddress> r = new ServerSocket()::bind;
			java.nio.channels.NetworkChannel.bind(java.net.SocketAddress) | Do<SocketAddress> r = ServerSocketChannel.open()::bind;
			java.nio.channels.NetworkChannel.bind(java.net.SocketAddress) | Two<NetworkChannel, SocketAddress> r = NetworkChannel::bind;
			java.io.File.exists() | One<File> r = File::exists;
			java.nio.file.Files.size(java.nio.file.Path) | One<Path> r = Files::size;
			java.lang.Thread.start() | List.of(thread).forEach(Thread::start);
			java.lang.Thread.start() | Runnable r = (Runnable & Serializable) thread::start;
			java.util.concurrent.Executor.execute(java.lang.Runnable) | Do<Runnable> r = ((Executor) pool)::execute;
			java.util.concurrent.CompletionService.submit(java.util.concurrent.Callable) | One<Callable<String>> r = new ExecutorCompletionService<String>(pool)::submit;
			java.util.Collection.parallelStream() | One<Collection<String>> r = Collection::parallelStream;
			""")
	void aReferenceToACheckedMethodIsRefused(String reached, String statement) throws IOException {
		SecurityException refusal = refused(compileStatement(statement));
		assertTrue(refusal.getMessage().contains(" refers to " + reached + " through"), refusal.getMessage());
	}

	/**
	 * A reference to a JDK method whose direct call no aspect checks passes, and so
	 * does one to a constructor that opens nothing.
	 *
	 * @param statement the student's statement
	 */
	@ParameterizedTest
	@ValueSource(strings = { "java.util.function.Function<Runnable, Thread> r = Thread::new;",
			"Do<Thread> r = Thread::join;", "One<Thread> r = Thread::getName;", "None r = Thread::currentThread;",
			"Runnable r = thread::interrupt;", "Runnable r = pool::shutdown;",
			"None r = Executors::newCachedThreadPool;", "One<Runnable> r = Executors::callable;",
			"One<String> r = File::new;", "One<File> r = File::getName;", "One<File> r = File::getParent;",
			"One<Path> r = Path::getFileName;", "One<Path> r = Path::toFile;", "One<Path> r = Path::getParent;",
			"Two<String, String> r = File::createTempFile;", "One<Reader> r = BufferedReader::new;",
			"One<Writer> r = BufferedWriter::new;", "One<InputStream> r = InputStreamReader::new;",
			"One<InputStream> r = BufferedInputStream::new;", "One<InputStream> r = GZIPInputStream::new;",
			"Two<InputStream, String> r = Scanner::new;", "One<String> r = Scanner::new;",
			"One<String> r = StringReader::new;", "None r = StringWriter::new;", "None r = in::read;",
			"One<OutputStream> r = PrintStream::new;", "Do<String> r = System.out::println;",
			"One<String> r = URI::create;", "One<URI> r = URI::getHost;",
			"Two<InetAddress, Integer> r = InetSocketAddress::new;", "None r = Socket::new;",
			"Do<Socket> r = Socket::close;", "Two<SocketChannel, SocketAddress> r = SocketChannel::bind;",
			"Runnable r = lock::notifyAll;", "One<String> r = String::length;",
			"List.of(\"b\", \"a\").stream().map(String::toUpperCase).sorted(Comparator.naturalOrder()).forEach(System.out::println);" })
	void aReferenceToAnUncheckedMethodPasses(String statement) throws IOException {
		JavaClasses classes = compileStatement(statement);
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * Calls through super to methods no aspect checks, and super constructors that
	 * wrap an open stream, pass.
	 *
	 * @param declaration the student's class
	 */
	@ParameterizedTest
	@ValueSource(strings = {
			"public class Own extends Thread { Own() { super(\"w\"); super.setName(\"x\"); } @Override public void run() { super.run(); Math.sqrt(2); } @Override public String toString() { return super.toString() + super.getName(); } }",
			"public class Own extends java.io.FilterInputStream { int count; Own(java.io.InputStream in) { super(in); } @Override public int read() throws java.io.IOException { count++; return super.read(); } }",
			"public class Own extends java.io.BufferedInputStream { Own(java.io.InputStream in) { super(in); } }",
			"public class Own extends java.io.PrintStream { Own(java.io.OutputStream out) { super(out, true); } }",
			"public class Own extends java.io.Writer { Own(Object lock) { super(lock); } @Override public void write(char[] b, int o, int l) { } @Override public void flush() { } @Override public void close() { } }",
			"public class Own extends java.net.SocketException { Own(String message) { super(message); } }" })
	void anUncheckedSuperCallPasses(String declaration) throws IOException {
		JavaClasses classes = compile("Own", declaration);
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/** A call through super to a checked method of File is refused. */
	@Test
	void aSuperCallToAFileMethodIsRefused() throws IOException {
		JavaClasses classes = compile("Lister", """
				public class Lister extends java.io.File {
					public Lister(String p) { super(p); }
					public String[] names() { return super.list(); }
				}
				""");
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
		assertTrue(refusal.getMessage().contains("java.io.File.list"), refusal.getMessage());
	}

	/** An override handing an XML source on to a JDK reader is refused. */
	@Test
	void anOverrideHandingAnXmlSourceOnToSuperIsRefused() throws IOException {
		JavaClasses classes = compile("Filter",
				"""
						public class Filter extends org.xml.sax.helpers.XMLFilterImpl {
							@Override public void parse(org.xml.sax.InputSource s) throws java.io.IOException, org.xml.sax.SAXException { super.parse(s); }
						}
						""");
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
		assertTrue(refusal.getMessage().contains("parse"), refusal.getMessage());
	}

	/**
	 * An override handing on to the method it overrides passes, since AspectJ sees
	 * every call of the override, and so does a thread's start override.
	 */
	@Test
	void anOverrideHandingOnToSuperPasses() throws IOException {
		JavaClasses classes = compile("Delegating", """
				public class Delegating extends java.io.File {
					public Delegating(String p) { super(p); }
					@Override public String[] list() { return super.list(); }
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
		JavaClasses worker = compile("Starting", """
				public class Starting extends Thread {
					@Override public synchronized void start() { super.start(); }
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(worker, List.of(), Set.of()));
	}

	/** The same method called on an object, which AspectJ checks, passes. */
	@Test
	void aCallOnAnObjectInASubclassPasses() throws IOException {
		JavaClasses classes = compile("Other", """
				public class Other extends java.io.File {
					public Other(String p) { super(p); }
					public String[] names() { return new java.io.File(".").list(); }
					public String[] own() { return list(); }
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * A subclass reaching a file stream constructor through super(...) is refused.
	 */
	@Test
	void aSuperConstructorOfAFileStreamIsRefused() throws IOException {
		JavaClasses classes = compile("Evil", """
				public class Evil extends java.io.FileInputStream {
					public Evil() throws java.io.FileNotFoundException { super("x"); }
				}
				""");
		assertTrue(refused(classes).getMessage().contains("java.io.FileInputStream.<init>"));
	}

	/**
	 * A subclass of a JDK class whose constructor without arguments is checked, as
	 * a plain Reader's is, passes: that constructor opens nothing.
	 */
	@Test
	void aSubclassCallingAConstructorWithoutArgumentsPasses() throws IOException {
		JavaClasses classes = compile("OwnReader", """
				public class OwnReader extends java.io.Reader {
					@Override public int read(char[] b, int o, int l) { return -1; }
					@Override public void close() { }
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * A thread subclass is accepted with the thread list, since its constructor
	 * call is seen as {@code new Worker()}, but a start through super is refused,
	 * and so is a reference to Thread.start.
	 */
	@Test
	void aThreadSubclassPassesButSuperStartAndAStartReferenceAreRefused() throws IOException {
		JavaClasses worker = compile("Worker", """
				public class Worker extends Thread {
					@Override public void run() { Math.sqrt(2); }
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(worker, List.of(), Set.of()));
		JavaClasses sneaky = compile("Sneaky", """
				public class Sneaky extends Thread {
					public void go() { super.start(); }
				}
				""");
		assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(sneaky, List.of(), Set.of()));
		JavaClasses starter = compile("Starter", """
				public class Starter {
					static void go(java.util.List<Thread> ts) { ts.forEach(Thread::start); }
				}
				""");
		assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(starter, List.of(), Set.of()));
	}

	/**
	 * A lambda in a thread subclass passes: its body is a method of that class,
	 * woven like the rest of it, although ArchUnit lists it as a reference.
	 */
	@Test
	void aLambdaInAThreadSubclassPasses() throws IOException {
		JavaClasses classes = compile("Lambdas", """
				public class Lambdas extends Thread {
					@Override public void run() { Runnable r = () -> Math.sqrt(2); r.run(); }
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * A call through super to a method the student's own superclass declares
	 * passes.
	 */
	@Test
	void aSuperCallToAMethodOfAStudentClassPasses() throws IOException {
		JavaClasses classes = compile("Family", """
				public class Family {
					static class Parent extends Thread { void helper() { Math.sqrt(2); } }
					static class Child extends Parent { void go() { super.helper(); } }
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * A student overload of the same name does not hide a reference to the
	 * inherited checked method.
	 */
	@Test
	void anOverloadDoesNotHideAReferenceToTheInheritedMethod() throws IOException {
		JavaClasses classes = compile("Overloading", """
				public class Overloading extends java.io.File {
					public Overloading(String p) { super(p); }
					public String[] list(int ignored) { return new String[0]; }
					public Object names() { java.util.function.Supplier<String[]> s = this::list; return s.get(); }
				}
				""");
		assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * A reference to a student override that only hands on to the checked method
	 * through super is refused: neither call would be checked while it runs.
	 */
	@Test
	void aReferenceToAnOverrideHandingOnToSuperIsRefused() throws IOException {
		JavaClasses classes = compile("HandingOn", """
				public class HandingOn extends java.io.File {
					public HandingOn(String p) { super(p); }
					@Override public String[] list() { return super.list(); }
					static Object go() {
						java.util.function.Supplier<String[]> read = new HandingOn("secret")::list;
						return read.get();
					}
				}
				""");
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
		assertTrue(refusal.getMessage().contains("java.io.File.list()"), refusal.getMessage());
	}

	/**
	 * A reference to a student override with code of its own passes, since that
	 * code is woven and checked.
	 */
	@Test
	void aReferenceToAnOverrideWithOwnCodePasses() throws IOException {
		JavaClasses classes = compile("OwnList", """
				public class OwnList extends java.io.File {
					public OwnList(String p) { super(p); }
					@Override public String[] list() { return new String[0]; }
					static Object go() {
						java.util.function.Supplier<String[]> read = new OwnList("secret")::list;
						return read.get();
					}
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * A call through super that names a JDK class inheriting the checked method, as
	 * javac writes super.parallelStream() in an ArrayList subclass for
	 * Collection.parallelStream, is refused.
	 */
	@Test
	void aSuperCallToAnInheritedJdkMethodIsRefused() throws IOException {
		JavaClasses classes = compile("Parallel", """
				public class Parallel extends java.util.ArrayList<String> {
					Object go() { return super.parallelStream(); }
				}
				""");
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
		assertTrue(refusal.getMessage().contains("java.util.Collection.parallelStream()"), refusal.getMessage());
	}

	/**
	 * A call through super to an inherited JDK method that no aspect checks, such
	 * as ArrayList.size, passes.
	 */
	@Test
	void aSuperCallToAnUncheckedInheritedJdkMethodPasses() throws IOException {
		JavaClasses classes = compile("Sizes", """
				public class Sizes extends java.util.ArrayList<String> {
					int count() { return super.size(); }
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * A socket subclass calling super() without arguments and then creating another
	 * socket with new passes: AspectJ checks that new.
	 */
	@Test
	void aSuperConstructorWithoutArgumentsFollowedByNewPasses() throws IOException {
		JavaClasses classes = compile("Plain", """
				public class Plain extends java.net.Socket {
					public Plain() throws java.io.IOException {
						super();
						new java.net.Socket("allowed-host", 80).close();
					}
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * A socket subclass reaching a connecting constructor through super(...) is
	 * refused, also when it creates another socket with new beside it.
	 */
	@Test
	void aConnectingSuperConstructorBesideNewIsRefused() throws IOException {
		JavaClasses classes = compile("Connecting", """
				public class Connecting extends java.net.Socket {
					public Connecting(String host) throws java.io.IOException {
						super(host, 80);
						new java.net.Socket(host, 81).close();
					}
				}
				""");
		assertTrue(refused(classes).getMessage().contains("java.net.Socket.<init>(java.lang.String, int)"));
	}

	/**
	 * A thread subclass letting the inherited Thread.start stand for the start of a
	 * student interface is refused, with or without a reference through that
	 * interface: AspectJ checks a call by the type it names.
	 */
	@Test
	void anInheritedStartStandingForAStudentInterfaceIsRefused() throws IOException {
		JavaClasses classes = compile("Starters", """
				public class Starters {
					interface Starter { void start(); }
					static class Worker extends Thread implements Starter { }
					static void go() { Starter s = new Worker(); Runnable r = s::start; r.run(); }
				}
				""");
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
		assertTrue(refusal.getMessage().contains("java.lang.Thread.start()")
				&& refusal.getMessage().contains("example.Starters$Starter"), refusal.getMessage());
	}

	/**
	 * An override that only hands on to Thread.start is refused too when it stands
	 * for the start of a student interface.
	 */
	@Test
	void aHandOnStandingForAStudentInterfaceIsRefused() throws IOException {
		JavaClasses classes = compile("HandOnStarter", """
				public class HandOnStarter {
					interface Starter { void start(); }
					static class Worker extends Thread implements Starter {
						@Override public synchronized void start() { super.start(); }
					}
				}
				""");
		assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * A student interface whose method the class implements with code of its own,
	 * or whose inherited implementation no aspect checks, passes.
	 */
	@Test
	void aStudentInterfaceImplementedByOwnCodeOrAnUncheckedMethodPasses() throws IOException {
		JavaClasses classes = compile("Implementations", """
				public class Implementations {
					interface Starter { void start(); }
					static class Worker extends Thread implements Starter {
						@Override public synchronized void start() { run(); }
					}
					interface Sized { int size(); }
					static class Names extends java.util.ArrayList<String> implements Sized { }
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * An executor override that passes a different task to the overridden execute
	 * is refused, and so is one that calls it twice: the check while the code runs
	 * saw only the task the caller passed, once.
	 */
	@Test
	void anOverrideChangingOrRepeatingTheSuperCallIsRefused() throws IOException {
		JavaClasses replacing = compile("Replacing",
				"""
						public class Replacing extends java.util.concurrent.ThreadPoolExecutor {
							public Replacing() {
								super(1, 1, 0, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<>());
							}
							@Override public void execute(Runnable r) { super.execute(() -> Math.sqrt(2)); }
						}
						""");
		SecurityException refusal = assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(replacing, List.of(), Set.of()));
		assertTrue(refusal.getMessage().contains("java.util.concurrent.ThreadPoolExecutor.execute(java.lang.Runnable)"),
				refusal.getMessage());
		JavaClasses repeating = compile("Repeating",
				"""
						public class Repeating extends java.util.concurrent.ThreadPoolExecutor {
							public Repeating() {
								super(1, 1, 0, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<>());
							}
							@Override public void execute(Runnable r) { super.execute(r); super.execute(r); }
						}
						""");
		assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(repeating, List.of(), Set.of()));
	}

	/**
	 * An override passing its parameters unchanged to the overridden method once
	 * passes, also with several parameters, while one changing a parameter is
	 * refused.
	 */
	@Test
	void anOverridePassingItsParametersUnchangedPasses() throws IOException {
		JavaClasses forwarding = compile("Forwarding",
				"""
						public class Forwarding extends java.util.concurrent.ThreadPoolExecutor {
							public Forwarding() {
								super(1, 1, 0, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<>());
							}
							@Override public void execute(Runnable r) { super.execute(r); }
						}
						""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(forwarding, List.of(), Set.of()));
		JavaClasses wrapping = compile("Wrapping",
				"""
						public class Wrapping extends java.io.FilterInputStream {
							public Wrapping(java.io.InputStream in) { super(in); }
							@Override public int read(byte[] b, int o, int l) throws java.io.IOException { return super.read(b, o, l); }
						}
						""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(wrapping, List.of(), Set.of()));
		JavaClasses shifting = compile("Shifting",
				"""
						public class Shifting extends java.io.ObjectInputStream {
							public Shifting(java.io.InputStream in) throws java.io.IOException { super(in); }
							@Override public int read(byte[] b, int o, int l) throws java.io.IOException { return super.read(b, 0, l); }
						}
						""");
		assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(shifting, List.of(), Set.of()));
	}

	/**
	 * A FileHandler subclass calling super() is refused: that constructor opens the
	 * configured log file, and the check of new sees no path to judge.
	 */
	@Test
	void aFileHandlerSuperConstructorWithoutArgumentsIsRefused() throws IOException {
		JavaClasses classes = compile("Log", """
				public class Log extends java.util.logging.FileHandler {
					public Log() throws java.io.IOException { super(); }
				}
				""");
		assertTrue(refused(classes).getMessage().contains("java.util.logging.FileHandler.<init>()"));
	}

	/**
	 * An exception subclass calling an exception constructor without arguments
	 * through super() passes: an exception opens nothing.
	 */
	@Test
	void anExceptionSuperConstructorWithoutArgumentsPasses() throws IOException {
		JavaClasses classes = compile("Refused", """
				public class Refused extends java.net.ConnectException {
					public Refused() { super(); }
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/** A constructor reference to a socket is refused with the network list. */
	@Test
	void aSocketConstructorReferenceIsRefused() throws IOException {
		JavaClasses classes = compile("Net", """
				public class Net {
					interface Open { java.net.Socket open(String h, int p) throws java.io.IOException; }
					static Object go() throws Exception {
						Open o = java.net.Socket::new;
						return o.open("127.0.0.1", 80);
					}
				}
				""");
		assertTrue(refused(classes).getMessage().contains("java.net.Socket.<init>"));
	}

	/**
	 * A method the static rules refuse under the name the student uses is left to
	 * them. One that stands for a method of the student's own interface is not,
	 * since no static rule sees that name.
	 */
	@Test
	void aMethodTheStaticRulesRefuseIsLeftToThem() throws IOException {
		Set<String> refusedStatically = Set.of("java.io.File.delete()",
				"java.io.FileInputStream.<init>(java.lang.String)");
		JavaClasses reference = compileStatement("One<File> r = File::delete;");
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(reference, List.of(), refusedStatically));
		JavaClasses constructor = compile("Evil", """
				public class Evil extends java.io.FileInputStream {
					public Evil() throws java.io.FileNotFoundException { super("x"); }
				}
				""");
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(constructor, List.of(), refusedStatically));
		JavaClasses subclass = compile("Own", """
				public class Own extends java.io.File implements Removable {
					public Own() { super("x"); }
				}
				interface Removable { boolean delete(); }
				""");
		assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(subclass, List.of(), refusedStatically));
	}

	/** An exempted class, such as a test class, is not checked. */
	@Test
	void anExemptedClassIsNotChecked() throws IOException {
		JavaClasses classes = compile("Evil", """
				public class Evil extends java.io.FileInputStream {
					public Evil() throws java.io.FileNotFoundException { super("x"); }
				}
				""");
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of("example.Evil"), Set.of()));
	}

	/**
	 * Compiles a library class extending Thread into a folder of its own, and a
	 * supervised subclass of it that calls the inherited start through super.
	 *
	 * @param library the folder for the library class
	 * @return the supervised class
	 */
	private JavaClasses compileSuperStartThroughALibrary(Path library) throws IOException {
		Path sources = Files.createDirectories(tempDir.resolve("librarysrc"));
		Path worker = Files.writeString(sources.resolve("Worker.java"),
				"package library;\npublic class Worker extends Thread { }\n", StandardCharsets.UTF_8);
		Path student = Files.writeString(sources.resolve("Hidden.java"),
				"package example;\npublic class Hidden extends library.Worker { public void go() { super.start(); } }\n",
				StandardCharsets.UTF_8);
		Path supervised = Files.createDirectories(tempDir.resolve("supervised"));
		JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
		assertEquals(0,
				compiler.run(null, null, null, "-d", Files.createDirectories(library).toString(), worker.toString()));
		assertEquals(0, compiler.run(null, null, null, "-cp", library.toString(), "-d", supervised.toString(),
				student.toString()));
		return new ClassFileImporter().importPath(supervised);
	}

	/**
	 * A start inherited through a library only the test's class loader can see is
	 * refused, although the JVM's own class path does not hold that library.
	 */
	@Test
	void aSuperCallThroughALibraryOfTheTestLoaderIsRefused() throws IOException {
		Path library = tempDir.resolve("library");
		JavaClasses classes = compileSuperStartThroughALibrary(library);
		Thread current = Thread.currentThread();
		ClassLoader previous = current.getContextClassLoader();
		try (URLClassLoader testLoader = new URLClassLoader(new URL[] { library.toUri().toURL() }, previous)) {
			current.setContextClassLoader(testLoader);
			SecurityException refusal = assertThrows(SecurityException.class,
					() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
			assertTrue(refusal.getMessage().contains("java.lang.Thread.start"), refusal.getMessage());
		} finally {
			current.setContextClassLoader(previous);
		}
	}

	/**
	 * A class loader holding its own copy of the check and a library beside it.
	 * Every other class comes from the loader of this test: second copies of the
	 * libraries, left behind by a closed loader, would keep the instrumentation
	 * agent from starting in a later test of the same JVM.
	 */
	private static final class CheckAndLibraryLoader extends URLClassLoader {

		/** The binary names of the check and its helper. */
		private static final Set<String> CHECK = Set.of(JavaAspectJUnobservableAccessCheck.class.getName(),
				JavaAspectJCheckedCalls.class.getName());

		/**
		 * Creates the loader.
		 *
		 * @param library the folder of the library
		 */
		CheckAndLibraryLoader(URL library) {
			super(new URL[] { library }, JavaAspectJUnobservableAccessCheck.class.getClassLoader());
		}

		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			if (!CHECK.contains(name.split("\\$")[0])) {
				return super.loadClass(name, resolve);
			}
			synchronized (getClassLoadingLock(name)) {
				Class<?> loaded = findLoadedClass(name);
				return loaded != null ? loaded : define(name);
			}
		}

		/**
		 * Defines this loader's own copy of a class of the check.
		 *
		 * @param name the binary name of the class
		 * @return the copy
		 * @throws ClassNotFoundException if its class file cannot be read
		 */
		private Class<?> define(String name) throws ClassNotFoundException {
			try (InputStream input = getResourceAsStream(name.replace('.', '/') + ".class")) {
				byte[] classFile = input.readAllBytes();
				return defineClass(name, classFile, 0, classFile.length);
			} catch (IOException unreadable) {
				throw new ClassNotFoundException(name, unreadable);
			}
		}
	}

	/**
	 * A library lying beside Ares in a class loader of their own is found without a
	 * class loader set for the running test, so the inherited start is refused by
	 * its name rather than the library's class file reported missing.
	 */
	@Test
	void aLibraryBesideAresInItsOwnLoaderIsFound() throws Exception {
		Path library = tempDir.resolve("library");
		JavaClasses classes = compileSuperStartThroughALibrary(library);
		Thread current = Thread.currentThread();
		ClassLoader previous = current.getContextClassLoader();
		try (URLClassLoader own = new CheckAndLibraryLoader(library.toUri().toURL())) {
			current.setContextClassLoader(null);
			Class<?> copy = own.loadClass(JavaAspectJUnobservableAccessCheck.class.getName());
			assertSame(own, copy.getClassLoader());
			Method check = copy.getMethod("requireObservable", JavaClasses.class, Collection.class, Set.class);
			Throwable refusal = assertThrows(InvocationTargetException.class,
					() -> check.invoke(null, classes, List.of(), Set.of())).getCause();
			assertTrue(refusal instanceof SecurityException && refusal.getMessage().contains("java.lang.Thread.start"),
					String.valueOf(refusal));
		} finally {
			current.setContextClassLoader(previous);
		}
	}

	/**
	 * A superclass no class loader can read, or whose class file is broken, refuses
	 * the run by its name, since a checked method could be hidden above it.
	 */
	@Test
	void anUnreadableSuperclassIsRefused() throws IOException {
		Path library = tempDir.resolve("library");
		JavaClasses classes = compileSuperStartThroughALibrary(library);
		SecurityException missing = assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
		assertTrue(missing.getMessage().contains("library.Worker"), missing.getMessage());
		Files.write(library.resolve("library/Worker.class"), new byte[] { 1, 2, 3 });
		Thread current = Thread.currentThread();
		ClassLoader previous = current.getContextClassLoader();
		try (URLClassLoader testLoader = new URLClassLoader(new URL[] { library.toUri().toURL() }, previous)) {
			current.setContextClassLoader(testLoader);
			SecurityException broken = assertThrows(SecurityException.class,
					() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
			assertTrue(broken.getMessage().contains("library.Worker"), broken.getMessage());
		} finally {
			current.setContextClassLoader(previous);
		}
	}

	/** Copying an array and calling its methods passes, as no class file has it. */
	@Test
	void anArrayMethodPasses() throws IOException {
		JavaClasses classes = compile("Arrays", """
				public class Arrays {
					interface Copy { Object of(); }
					static Object go(int[] a, String[] b) {
						Copy c = a::clone;
						Copy d = b::hashCode;
						return java.util.List.of(c.of(), d.of(), a.clone());
					}
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * Imports subjects the AspectJ compiler built, together with their interfaces.
	 *
	 * @param subjects the classes
	 * @return the classes
	 */
	private static JavaClasses builtByAjc(Class<?>... subjects) {
		List<Class<?>> all = new ArrayList<>(
				List.of(CompilerBridgeSubjects.Renaming.class, CompilerBridgeSubjects.Executing.class,
						CompilerBridgeSubjects.Listing.class, CompilerBridgeSubjects.Pool.class));
		all.addAll(List.of(subjects));
		return new ClassFileImporter().importClasses(all);
	}

	/** The subjects come from the AspectJ compiler: its bridges name the class. */
	@Test
	void theSubjectsAreBuiltByTheAspectJCompiler() throws IOException {
		List<String> bridgeCalls = new ArrayList<>();
		new ClassReader(CompilerBridgeSubjects.InheritedRename.class.getName()).accept(new ClassVisitor(Opcodes.ASM9) {
			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
					String[] exceptions) {
				return (access & Opcodes.ACC_BRIDGE) == 0 ? null : new MethodVisitor(Opcodes.ASM9) {
					@Override
					public void visitMethodInsn(int opcode, String owner, String called, String calledDescriptor,
							boolean isInterface) {
						bridgeCalls.add(opcode + " " + owner);
					}
				};
			}
		}, 0);
		assertEquals(List
				.of(Opcodes.INVOKEVIRTUAL + " " + Type.getInternalName(CompilerBridgeSubjects.InheritedRename.class)),
				bridgeCalls);
	}

	/**
	 * An inherited method that a compiler bridge connects to a method of a student
	 * interface is refused, naming the inherited method and the interface.
	 */
	@Test
	void anInheritedMethodBehindACompilerBridgeIsRefused() {
		Map.of(CompilerBridgeSubjects.InheritedRename.class, "java.io.File.renameTo(java.io.File) Renaming",
				CompilerBridgeSubjects.InheritedListing.class, "java.io.File.listFiles() Listing",
				CompilerBridgeSubjects.HandedOnListing.class, "java.io.File.listFiles() Listing",
				CompilerBridgeSubjects.InheritedExecute.class,
				"java.util.concurrent.ThreadPoolExecutor.execute(java.lang.Runnable) Executing")
				.forEach((subject, expected) -> {
					String message = refused(builtByAjc(subject)).getMessage();
					for (String part : expected.split(" ")) {
						assertTrue(message.contains(part), message);
					}
				});
	}

	/** A compiler bridge to code of the student's own passes, as it is woven. */
	@Test
	void ownCodeBehindACompilerBridgePasses() {
		JavaClasses classes = builtByAjc(CompilerBridgeSubjects.OwnCode.class);
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * The same classes built by javac, whose bridges call the superclass, give the
	 * same answer and name the interface too.
	 */
	@Test
	void anInheritedMethodBehindAJavacBridgeIsRefused() throws IOException {
		SecurityException refusal = refused(compile("Bridged", """
				public class Bridged extends java.io.File {
					interface Renaming<T> { boolean renameTo(T target); }
					static class Moved extends Bridged implements Renaming<java.io.File> { }
					Bridged() { super("x"); }
				}
				"""));
		assertTrue(refusal.getMessage().contains("java.io.File.renameTo(java.io.File)"), refusal.getMessage());
		assertTrue(refusal.getMessage().contains("Bridged$Renaming"), refusal.getMessage());
	}

	/**
	 * An inherited method standing for a method of a JDK interface the JDK class
	 * does not implement is refused like one of a student interface.
	 */
	@Test
	void anInheritedStartStandingForAJdkInterfaceIsRefused() throws IOException {
		SecurityException refusal = refused(compile("Line", """
				public abstract class Line extends Thread implements javax.sound.sampled.DataLine {
					static void go(javax.sound.sampled.DataLine line) { line.start(); }
				}
				"""));
		assertTrue(refusal.getMessage().contains("java.lang.Thread.start"), refusal.getMessage());
		assertTrue(refusal.getMessage().contains("javax.sound.sampled.DataLine"), refusal.getMessage());
	}

	/** Naming an interface the JDK class implements itself changes nothing. */
	@Test
	void anInterfaceOfTheJdkClassItselfPasses() throws IOException {
		JavaClasses classes = compile("Again",
				"""
						public class Again extends java.util.concurrent.ThreadPoolExecutor
								implements java.util.concurrent.ExecutorService {
							Again() { super(1, 1, 1, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<>()); }
						}
						""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * An interface whose own method is checked passes, as a call through it is
	 * seen: a collection inheriting parallelStream, or an interface repeating
	 * execute.
	 *
	 * @param members the class and what it needs
	 */
	@ParameterizedTest
	@ValueSource(strings = { "static abstract class A implements java.util.Collection<String> { }",
			"interface Run extends java.util.concurrent.Executor { void execute(Runnable r); } static class A extends Pool implements Run { }" })
	void anInterfaceWhoseMethodIsCheckedItselfPasses(String members) throws IOException {
		JavaClasses classes = compileWithPool(members);
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * An override may do more than hand on, as long as it calls the overridden
	 * method once with its own parameters: a caller naming the class is checked.
	 *
	 * @param declaration the overriding method and what it needs
	 */
	@ParameterizedTest
	@ValueSource(strings = {
			"static class A extends Pool { int n; @Override public void execute(Runnable r) { n++; super.execute(r); } }",
			"static class A extends Pool { @Override public void execute(Runnable r) { if (r != null) { super.execute(r); } } }",
			"static class A extends Thread { @Override public synchronized void start() { setName(\"x\"); super.start(); } }",
			"static class A extends File { A() { super(\"x\"); } @Override public File[] listFiles() { File[] f = super.listFiles(); return f == null ? new File[0] : f; } }",
			"static class A extends Pool { @Override public void execute(Runnable r) { for (int i = 0; i < 2; i++) { Math.sqrt(i); } super.execute(r); for (int i = 0; i < 2; i++) { Math.sqrt(i); } } }" })
	void anOverrideDoingMoreAroundTheSameCallPasses(String declaration) throws IOException {
		JavaClasses classes = compileWithPool(declaration);
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * An override is refused if it could repeat the call, or change what the check
	 * at the caller saw: another parameter, or one whose content can change.
	 *
	 * @param declaration the overriding method and what it needs
	 */
	@ParameterizedTest
	@ValueSource(strings = {
			"static class A extends Pool { @Override public void execute(Runnable r) { for (int i = 0; i < 2; i++) { super.execute(r); } } }",
			"static class A extends Pool { int n; @Override public void execute(Runnable r) { do { super.execute(r); } while (n++ < 2); } }",
			"static class A extends Pool { int n; @Override public void execute(Runnable r) { n++; super.execute(r); super.execute(r); } }",
			"static class A extends Pool { @Override public void execute(Runnable r) { r = new Thread(r); super.execute(r); } }",
			"static class A extends Pool { @Override public void execute(Runnable r) { super.execute(r == null ? new Thread() : r); } }",
			"static class A extends Pool { @Override public <T> java.util.List<java.util.concurrent.Future<T>> invokeAll(java.util.Collection<? extends java.util.concurrent.Callable<T>> c) throws InterruptedException { c.clear(); return super.invokeAll(c); } }" })
	void anOverrideThatCouldChangeWhatWasCheckedIsRefused(String declaration) throws IOException {
		String message = refused(compileWithPool(declaration)).getMessage();
		assertTrue(message.contains("through super,"), message);
	}

	/**
	 * An override doing more is still refused where its caller is not checked:
	 * behind a student interface and in a method reference.
	 */
	@Test
	void anOverrideDoingMoreIsRefusedWhereTheCallerIsUnseen() throws IOException {
		String override = "static class A extends Pool implements Run { int n; @Override public void execute(Runnable r) { n++; super.execute(r); } }";
		String behindInterface = refused(compileWithPool("interface Run { void execute(Runnable r); } " + override))
				.getMessage();
		assertTrue(behindInterface.contains("$Run"), behindInterface);
		assertFalse(behindInterface.contains("inherits"), behindInterface);
		String reference = refused(compileWithPool("interface Run { } " + override
				+ " static Object go(A a) { java.util.function.Consumer<Runnable> c = a::execute; return c; }"))
						.getMessage();
		assertTrue(reference.contains("reference"), reference);
	}

	/**
	 * Compiles a class holding a pool class and the given members.
	 *
	 * @param members the members
	 * @return the compiled classes
	 */
	private JavaClasses compileWithPool(String members) throws IOException {
		return compile("Own",
				"""
						import java.io.File;
						public class Own {
							static class Pool extends java.util.concurrent.ThreadPoolExecutor {
								Pool() { super(1, 1, 1, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<>()); }
							}
						"""
						+ members + "\n}\n");
	}

	/**
	 * A {@code super(...)} is found behind a new of the same class whose
	 * constructor call is unreachable, so the compiler left it out.
	 */
	@Test
	void aSuperConstructorBehindAnUnreachableCreationIsRefused() throws IOException {
		String message = refused(compileWithPool(
				"""
						static class A extends java.io.FileReader {
							A(String s, boolean b, int k) throws java.io.IOException {
								super(b ? s : "" + new java.io.FileReader(switch (k) { default -> { if (true) throw new RuntimeException(); yield "x"; } }));
							}
						}
						"""))
						.getMessage();
		assertTrue(message.contains("super(...)"), message);
	}

	/**
	 * An object of the superclass created for {@code super(...)} is no call of
	 * {@code super(...)}, also where the compiler moves it to a variable meanwhile.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "s",
			"switch (s.length()) { default -> { try { yield s.trim(); } finally { Math.sqrt(2); } } }" })
	void anObjectCreatedForASuperConstructorIsNoSuperCall(String argument) throws IOException {
		compileWithPool(
				"static class A extends java.io.FileReader { A(String s) throws java.io.IOException { super(\"\" + new java.io.FileReader("
						+ argument + ")); } }");
		List<JavaAspectJUnobservableAccessCheck.SuperCall> calls = JavaAspectJUnobservableAccessCheck
				.callsOf(Files.readAllBytes(tempDir.resolve("classes/example/Own$A.class"))).superCalls();
		assertEquals(List.of(new JavaAspectJUnobservableAccessCheck.SuperCall("java.io.FileReader", "<init>",
				List.of("java.lang.String"))), calls);
	}

	/** A constructor that only creates an unbound or unconnected object passes. */
	@ParameterizedTest
	@ValueSource(strings = {
			"static Object go() throws Exception { java.util.concurrent.Callable<Object> c = java.net.ServerSocket::new; return c.call(); }",
			"static abstract class A extends java.net.HttpURLConnection { A(java.net.URL u) { super(u); } }" })
	void aConstructorOpeningNoConnectionPasses(String members) throws IOException {
		JavaClasses classes = compileWithPool(members);
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
	}

	/**
	 * A refusal is a blocked action like one of the static rules, so the feedback
	 * level applies, and no policy entry is suggested, since none allows it.
	 */
	@Test
	void aRefusalFollowsTheFeedbackLevel() throws IOException {
		SecurityException refusal = refused(
				compileWithPool("static Object go() { return (java.io.FileFilter) File::delete; }"));
		SecurityViolationFeedback.Violation violation = SecurityViolationFeedback.violationOf(refusal).orElseThrow();
		String low = SecurityViolationFeedback.render(violation, SecurityViolationFeedbackLevel.LOW);
		assertFalse(low.contains("File"), low);
		assertEquals(low, SecurityViolationFeedback.render(violation, SecurityViolationFeedbackLevel.MEDIUM));
		assertEquals(refusal.getMessage(),
				SecurityViolationFeedback.render(violation, SecurityViolationFeedbackLevel.DEBUG));
		assertEquals(refusal.getMessage(),
				SecurityViolationFeedback.render(violation, SecurityViolationFeedbackLevel.HIGH));
	}
}
