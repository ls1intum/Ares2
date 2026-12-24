package de.tum.cit.ase.ares.api.aop.java.aspectj;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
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

import de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSupported;

/**
 * Checks that an AspectJ run refuses the constructs the woven aspects cannot
 * see, method references, calls through super and super constructors, and still
 * accepts the direct calls and lambdas AspectJ does check.
 */
class JavaAspectJUnobservableAccessCheckTest {

	/** The checked file methods. */
	private static final Set<JavaAOPTestCaseSupported> FILES = Set.of(JavaAOPTestCaseSupported.FILESYSTEM_INTERACTION);

	/** The checked network methods. */
	private static final Set<JavaAOPTestCaseSupported> NETWORK = Set.of(JavaAOPTestCaseSupported.NETWORK_CONNECTION);

	/** The checked thread methods. */
	private static final Set<JavaAOPTestCaseSupported> THREADS = Set.of(JavaAOPTestCaseSupported.THREAD_CREATION);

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
	 * Runs the check for the given areas.
	 *
	 * @param classes the classes
	 * @param areas   the areas
	 * @return the refusal
	 */
	private static SecurityException refused(JavaClasses classes, Set<JavaAOPTestCaseSupported> areas) {
		return assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), areas));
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
		SecurityException refusal = refused(classes, FILES);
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
		assertTrue(refused(classes, FILES).getMessage().contains("java.io.FileInputStream"));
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES));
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
	 * A reference to a method or constructor the aspects check is refused in its
	 * area, and the message names what it reaches.
	 *
	 * @param area      the area the policy opens
	 * @param reached   the signature the message names
	 * @param statement the student's statement
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			FILESYSTEM_INTERACTION | java.nio.file.Files.readString(java.nio.file.Path) | One<Path> r = Files::readString;
			FILESYSTEM_INTERACTION | java.io.FileInputStream.<init>(java.lang.String) | One<String> r = FileInputStream::new;
			FILESYSTEM_INTERACTION | java.io.File.delete() | List.of(file).forEach(File::delete);
			FILESYSTEM_INTERACTION | java.io.File.delete() | List.of(file).stream().filter(File::delete).count();
			FILESYSTEM_INTERACTION | java.io.File.delete() | Runnable r = () -> { Runnable inner = () -> List.of(file).forEach(File::delete); inner.run(); };
			FILESYSTEM_INTERACTION | java.io.File.delete() | Object o = new Object() { One<File> field = File::delete; };
			FILESYSTEM_INTERACTION | java.io.File.mkdir() | One<File> r = File::mkdir;
			FILESYSTEM_INTERACTION | java.io.FileReader.<init>(java.lang.String) | One<String> r = FileReader::new;
			FILESYSTEM_INTERACTION | java.io.FileWriter.<init>(java.io.File, java.nio.charset.Charset) | Two<File, Charset> r = FileWriter::new;
			FILESYSTEM_INTERACTION | java.io.PrintWriter.<init>(java.lang.String) | One<String> r = PrintWriter::new;
			FILESYSTEM_INTERACTION | java.util.Scanner.<init>(java.io.File) | One<File> r = Scanner::new;
			FILESYSTEM_INTERACTION | java.util.Scanner.<init>(java.nio.file.Path) | One<Path> r = Scanner::new;
			FILESYSTEM_INTERACTION | java.util.Formatter.<init>(java.lang.String) | One<String> r = Formatter::new;
			FILESYSTEM_INTERACTION | javax.imageio.ImageIO.write(java.awt.image.RenderedImage, java.lang.String, java.io.File) | Three<java.awt.image.RenderedImage, String, File> r = javax.imageio.ImageIO::write;
			FILESYSTEM_INTERACTION | javax.swing.filechooser.FileSystemView.getFiles(java.io.File, boolean) | Three<javax.swing.filechooser.FileSystemView, File, Boolean> r = javax.swing.filechooser.FileSystemView::getFiles;
			FILESYSTEM_INTERACTION | javax.xml.parsers.DocumentBuilder.parse(java.lang.String) | Two<javax.xml.parsers.DocumentBuilder, String> r = javax.xml.parsers.DocumentBuilder::parse;
			COMMAND_EXECUTION | java.lang.Runtime.exec(java.lang.String) | One<String> r = Runtime.getRuntime()::exec;
			COMMAND_EXECUTION | java.lang.ProcessBuilder.start() | None r = new ProcessBuilder("ls")::start;
			NETWORK_CONNECTION | java.net.Socket.<init>(java.lang.String, int) | Two<String, Integer> r = Socket::new;
			NETWORK_CONNECTION | java.net.ServerSocket.<init>(int) | One<Integer> r = ServerSocket::new;
			NETWORK_CONNECTION | java.net.ServerSocket.bind(java.net.SocketAddress) | Do<SocketAddress> r = new ServerSocket()::bind;
			NETWORK_CONNECTION | java.nio.channels.NetworkChannel.bind(java.net.SocketAddress) | Do<SocketAddress> r = ServerSocketChannel.open()::bind;
			NETWORK_CONNECTION | java.nio.channels.NetworkChannel.bind(java.net.SocketAddress) | Two<NetworkChannel, SocketAddress> r = NetworkChannel::bind;
			THREAD_CREATION | java.lang.Thread.start() | List.of(thread).forEach(Thread::start);
			THREAD_CREATION | java.lang.Thread.start() | Runnable r = (Runnable & Serializable) thread::start;
			THREAD_CREATION | java.util.concurrent.Executor.execute(java.lang.Runnable) | Do<Runnable> r = ((Executor) pool)::execute;
			THREAD_CREATION | java.util.concurrent.ExecutorCompletionService.submit(java.util.concurrent.Callable) | One<Callable<String>> r = new ExecutorCompletionService<String>(pool)::submit;
			THREAD_CREATION | java.util.Collection.parallelStream() | One<Collection<String>> r = Collection::parallelStream;
			""")
	void aReferenceToACheckedMethodIsRefused(JavaAOPTestCaseSupported area, String reached, String statement)
			throws IOException {
		SecurityException refusal = refused(compileStatement(statement), Set.of(area));
		assertTrue(refusal.getMessage().contains(" refers to " + reached + " through"), refusal.getMessage());
	}

	/**
	 * A reference to a JDK method whose direct call no aspect checks passes, and so
	 * does one to a constructor that opens nothing, with every area open.
	 *
	 * @param statement the student's statement
	 */
	@ParameterizedTest
	@ValueSource(strings = { "java.util.function.Function<Runnable, Thread> r = Thread::new;",
			"Do<Thread> r = Thread::join;", "One<Thread> r = Thread::getName;", "None r = Thread::currentThread;",
			"Runnable r = thread::interrupt;", "Runnable r = pool::shutdown;",
			"None r = Executors::newCachedThreadPool;", "One<Runnable> r = Executors::callable;",
			"One<String> r = File::new;", "One<File> r = File::getName;", "One<File> r = File::exists;",
			"One<Path> r = Path::getFileName;", "One<Path> r = Files::isReadable;", "One<Path> r = Files::size;",
			"Two<String, String> r = File::createTempFile;", "One<Reader> r = BufferedReader::new;",
			"One<Writer> r = BufferedWriter::new;", "One<InputStream> r = InputStreamReader::new;",
			"One<InputStream> r = BufferedInputStream::new;", "One<InputStream> r = GZIPInputStream::new;",
			"Two<InputStream, String> r = Scanner::new;", "One<String> r = Scanner::new;",
			"One<String> r = StringReader::new;", "None r = StringWriter::new;", "None r = in::read;",
			"One<OutputStream> r = PrintStream::new;", "Do<String> r = System.out::println;",
			"One<String> r = URI::create;", "One<URI> r = URI::getHost;",
			"Two<String, Integer> r = InetSocketAddress::new;", "None r = Socket::new;",
			"Do<Socket> r = Socket::close;", "Two<SocketChannel, SocketAddress> r = SocketChannel::bind;",
			"Runnable r = lock::notifyAll;", "One<String> r = String::length;",
			"List.of(\"b\", \"a\").stream().map(String::toUpperCase).sorted(Comparator.naturalOrder()).forEach(System.out::println);" })
	void aReferenceToAnUncheckedMethodPasses(String statement) throws IOException {
		JavaClasses classes = compileStatement(statement);
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(),
				EnumSet.allOf(JavaAOPTestCaseSupported.class)));
	}

	/**
	 * Calls through super to methods no aspect checks, and super constructors that
	 * wrap an open stream, pass with every area open.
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(),
				EnumSet.allOf(JavaAOPTestCaseSupported.class)));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES));
		assertTrue(refusal.getMessage().contains("java.io.File.list"), refusal.getMessage());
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES));
		JavaClasses worker = compile("Starting", """
				public class Starting extends Thread {
					@Override public synchronized void start() { super.start(); }
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(worker, List.of(), THREADS));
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES));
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
		assertTrue(refused(classes, FILES).getMessage().contains("java.io.FileInputStream.<init>"));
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES));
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(worker, List.of(), THREADS));
		JavaClasses sneaky = compile("Sneaky", """
				public class Sneaky extends Thread {
					public void go() { super.start(); }
				}
				""");
		assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(sneaky, List.of(), THREADS));
		JavaClasses starter = compile("Starter", """
				public class Starter {
					static void go(java.util.List<Thread> ts) { ts.forEach(Thread::start); }
				}
				""");
		assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(starter, List.of(), THREADS));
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS));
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES));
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS));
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS));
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), NETWORK));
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
		assertTrue(refused(classes, NETWORK).getMessage().contains("java.net.Socket.<init>(java.lang.String, int)"));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS));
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(replacing, List.of(), THREADS));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(repeating, List.of(), THREADS));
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(forwarding, List.of(), THREADS));
		JavaClasses wrapping = compile("Wrapping",
				"""
						public class Wrapping extends java.io.FilterInputStream {
							public Wrapping(java.io.InputStream in) { super(in); }
							@Override public int read(byte[] b, int o, int l) throws java.io.IOException { return super.read(b, o, l); }
						}
						""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(wrapping, List.of(), FILES));
		JavaClasses shifting = compile("Shifting",
				"""
						public class Shifting extends java.io.ObjectInputStream {
							public Shifting(java.io.InputStream in) throws java.io.IOException { super(in); }
							@Override public int read(byte[] b, int o, int l) throws java.io.IOException { return super.read(b, 0, l); }
						}
						""");
		assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(shifting, List.of(), FILES));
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
		assertTrue(refused(classes, FILES).getMessage().contains("java.util.logging.FileHandler.<init>()"));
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), NETWORK));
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
		assertTrue(refused(classes, NETWORK).getMessage().contains("java.net.Socket.<init>"));
	}

	/**
	 * Without an area decided at runtime, nothing is refused.
	 */
	@Test
	void withoutAnAreaNothingIsRefused() throws IOException {
		JavaClasses classes = compile("Evil", """
				public class Evil extends java.io.FileInputStream {
					public Evil() throws java.io.FileNotFoundException { super("x"); }
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), Set.of()));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of("example.Evil"), FILES));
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
					() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS));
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
			Method check = copy.getMethod("requireObservable", JavaClasses.class, Collection.class, Collection.class);
			Throwable refusal = assertThrows(InvocationTargetException.class,
					() -> check.invoke(null, classes, List.of(), THREADS)).getCause();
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS));
		assertTrue(missing.getMessage().contains("library.Worker"), missing.getMessage());
		Files.write(library.resolve("library/Worker.class"), new byte[] { 1, 2, 3 });
		Thread current = Thread.currentThread();
		ClassLoader previous = current.getContextClassLoader();
		try (URLClassLoader testLoader = new URLClassLoader(new URL[] { library.toUri().toURL() }, previous)) {
			current.setContextClassLoader(testLoader);
			SecurityException broken = assertThrows(SecurityException.class,
					() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS));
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
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES));
	}
}
