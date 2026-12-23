package de.tum.cit.ase.ares.api.aop.java.aspectj;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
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

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.architecture.java.FileHandlerConstants;

/**
 * Checks that an AspectJ run refuses the constructs the woven aspects cannot
 * see, method references, calls through super and super constructors, and still
 * accepts the direct calls and lambdas AspectJ does check.
 */
class JavaAspectJUnobservableAccessCheckTest {

	/** The checked file methods. */
	private static final List<Path> FILES = List.of(FileHandlerConstants.ARCHUNIT_FILESYSTEM_METHODS);

	/** The checked network methods. */
	private static final List<Path> NETWORK = List.of(FileHandlerConstants.ARCHUNIT_NETWORK_METHODS);

	/** The checked thread methods. */
	private static final List<Path> THREADS = List.of(FileHandlerConstants.ARCHUNIT_THREAD_MANIPULATION_METHODS);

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
	 * Runs the check with the given lists for references and super calls, and the
	 * same lists for super constructors.
	 *
	 * @param classes the classes
	 * @param lists   the method lists
	 * @return the refusal
	 */
	private static SecurityException refused(JavaClasses classes, List<Path> lists) {
		return assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), lists, lists));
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
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES, FILES));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES, List.of()));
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
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES, List.of()));
		JavaClasses worker = compile("Starting", """
				public class Starting extends Thread {
					@Override public synchronized void start() { super.start(); }
				}
				""");
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(worker, List.of(), THREADS, List.of()));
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
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES, List.of()));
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
	 * A subclass of a JDK class whose constructor without arguments is listed, as a
	 * plain Reader's is, passes: that constructor opens nothing.
	 */
	@Test
	void aSubclassCallingAConstructorWithoutArgumentsPasses() throws IOException {
		JavaClasses classes = compile("OwnReader", """
				public class OwnReader extends java.io.Reader {
					@Override public int read(char[] b, int o, int l) { return -1; }
					@Override public void close() { }
				}
				""");
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES, FILES));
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
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(worker, List.of(), THREADS, List.of()));
		JavaClasses sneaky = compile("Sneaky", """
				public class Sneaky extends Thread {
					public void go() { super.start(); }
				}
				""");
		assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(sneaky, List.of(), THREADS, List.of()));
		JavaClasses starter = compile("Starter", """
				public class Starter {
					static void go(java.util.List<Thread> ts) { ts.forEach(Thread::start); }
				}
				""");
		assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(starter, List.of(), THREADS, List.of()));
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
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS, List.of()));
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
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS, List.of()));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES, List.of()));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES, List.of()));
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
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES, List.of()));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS, List.of()));
		assertTrue(refusal.getMessage().contains("java.util.Collection.parallelStream()"), refusal.getMessage());
	}

	/**
	 * A call through super to an inherited JDK method that no list names, such as
	 * ArrayList.size, passes.
	 */
	@Test
	void aSuperCallToAnUncheckedInheritedJdkMethodPasses() throws IOException {
		JavaClasses classes = compile("Sizes", """
				public class Sizes extends java.util.ArrayList<String> {
					int count() { return super.size(); }
				}
				""");
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS, List.of()));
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
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), NETWORK, NETWORK));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS, List.of()));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS, List.of()));
	}

	/**
	 * A student interface whose method the class implements with code of its own,
	 * or whose inherited implementation no list names, passes.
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
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS, List.of()));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(replacing, List.of(), THREADS, List.of()));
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(repeating, List.of(), THREADS, List.of()));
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
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(forwarding, List.of(), THREADS, List.of()));
		JavaClasses wrapping = compile("Wrapping",
				"""
						public class Wrapping extends java.io.FilterInputStream {
							public Wrapping(java.io.InputStream in) { super(in); }
							@Override public int read(byte[] b, int o, int l) throws java.io.IOException { return super.read(b, o, l); }
						}
						""");
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(wrapping, List.of(), FILES, List.of()));
		JavaClasses shifting = compile("Shifting",
				"""
						public class Shifting extends java.io.FilterInputStream {
							public Shifting(java.io.InputStream in) { super(in); }
							@Override public int read(byte[] b, int o, int l) throws java.io.IOException { return super.read(b, 0, l); }
						}
						""");
		assertThrows(SecurityException.class,
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(shifting, List.of(), FILES, List.of()));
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
	 * An exception subclass calling a listed exception constructor without
	 * arguments through super() passes: an exception opens nothing.
	 */
	@Test
	void anExceptionSuperConstructorWithoutArgumentsPasses() throws IOException {
		JavaClasses classes = compile("Refused", """
				public class Refused extends java.net.ConnectException {
					public Refused() { super(); }
				}
				""");
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), NETWORK, NETWORK));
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
	 * Without a list, which means no area is decided at runtime, nothing is
	 * refused.
	 */
	@Test
	void withoutAListNothingIsRefused() throws IOException {
		JavaClasses classes = compile("Evil", """
				public class Evil extends java.io.FileInputStream {
					public Evil() throws java.io.FileNotFoundException { super("x"); }
				}
				""");
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), List.of(), List.of()));
	}

	/** An exempted class, such as a test class, is not checked. */
	@Test
	void anExemptedClassIsNotChecked() throws IOException {
		JavaClasses classes = compile("Evil", """
				public class Evil extends java.io.FileInputStream {
					public Evil() throws java.io.FileNotFoundException { super("x"); }
				}
				""");
		assertDoesNotThrow(() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of("example.Evil"),
				FILES, FILES));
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
					() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS, List.of()));
			assertTrue(refusal.getMessage().contains("java.lang.Thread.start"), refusal.getMessage());
		} finally {
			current.setContextClassLoader(previous);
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
		compileSuperStartThroughALibrary(library);
		List<URL> places = new ArrayList<>(List.of(library.toUri().toURL()));
		for (String entry : System.getProperty("java.class.path").split(java.io.File.pathSeparator)) {
			places.add(Path.of(entry).toUri().toURL());
		}
		Thread current = Thread.currentThread();
		ClassLoader previous = current.getContextClassLoader();
		try (URLClassLoader own = new URLClassLoader(places.toArray(URL[]::new),
				ClassLoader.getPlatformClassLoader())) {
			current.setContextClassLoader(null);
			Class<?> importer = own.loadClass(ClassFileImporter.class.getName());
			Object classes = importer.getMethod("importPath", Path.class)
					.invoke(importer.getConstructor().newInstance(), tempDir.resolve("supervised"));
			Method check = own.loadClass(JavaAspectJUnobservableAccessCheck.class.getName()).getMethod(
					"requireObservable", own.loadClass(JavaClasses.class.getName()), Collection.class, Collection.class,
					Collection.class);
			Throwable refusal = assertThrows(InvocationTargetException.class,
					() -> check.invoke(null, classes, List.of(), THREADS, List.of())).getCause();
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
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS, List.of()));
		assertTrue(missing.getMessage().contains("library.Worker"), missing.getMessage());
		Files.write(library.resolve("library/Worker.class"), new byte[] { 1, 2, 3 });
		Thread current = Thread.currentThread();
		ClassLoader previous = current.getContextClassLoader();
		try (URLClassLoader testLoader = new URLClassLoader(new URL[] { library.toUri().toURL() }, previous)) {
			current.setContextClassLoader(testLoader);
			SecurityException broken = assertThrows(SecurityException.class,
					() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), THREADS, List.of()));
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
		assertDoesNotThrow(
				() -> JavaAspectJUnobservableAccessCheck.requireObservable(classes, List.of(), FILES, FILES));
	}
}
