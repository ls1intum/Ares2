package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Checks that a class the agent prepared behaves as the class the compiler
 * wrote, javac's as well as the AspectJ compiler's: each argument is evaluated
 * once and in order, and every reference gives the same result. No policy is
 * active here, so nothing is refused.
 */
class JavaAspectJCallRewriterTest {

	/** A compiler a build can use. */
	private enum Compiler {

		/** The one of the JDK. */
		JAVAC,

		/** The one of AspectJ, which the Maven build uses. */
		AJC
	}

	/** A folder for the compiled classes. */
	@TempDir
	static Path compiled;

	/** The folder with the classes of each compiler. */
	private static final Map<Compiler, Path> CLASSES = new EnumMap<>(Compiler.class);

	/** A folder for the files a test uses. */
	@TempDir
	Path tempDir;

	/** Defines the classes of a folder, prepared if asked to. */
	private static final class Loader extends URLClassLoader {

		/** The folder. */
		private final Path folder;

		/** Whether to prepare the classes. */
		private final boolean prepare;

		/** Whether to hide the marker from the agent this JVM runs with. */
		private final boolean hideMarker;

		/**
		 * Creates the loader.
		 *
		 * @param folder     the folder
		 * @param prepare    whether to prepare the classes
		 * @param hideMarker whether to hide the marker from the agent of this JVM
		 */
		Loader(Path folder, boolean prepare, boolean hideMarker) {
			super(new URL[0], JavaAspectJCallRewriterTest.class.getClassLoader());
			this.folder = folder;
			this.prepare = prepare;
			this.hideMarker = hideMarker;
		}

		@Override
		protected Class<?> findClass(String name) throws ClassNotFoundException {
			try {
				byte[] classFile = Files.readAllBytes(folder.resolve(name.replace('.', '/') + ".class"));
				byte[] prepared = prepare ? JavaAspectJCallRewriter.rewrite(classFile, new HashSet<>()) : null;
				byte[] used = prepared == null ? classFile : prepared;
				if (hideMarker) {
					used = new String(used, StandardCharsets.ISO_8859_1)
							.replace("JavaAspectJWoven;", "JavaAspectJOther;").getBytes(StandardCharsets.ISO_8859_1);
				}
				return defineClass(name, used, 0, used.length);
			} catch (IOException missing) {
				throw new ClassNotFoundException(name, missing);
			}
		}
	}

	/** The members of every compiled class. */
	private static final String MEMBERS = """
			package example;
			import java.io.*;
			import java.nio.file.*;
			import java.util.*;
			import java.util.concurrent.*;
			import java.util.function.*;
			import java.util.stream.*;
			public class Shapes {
				interface Throwing<A, R> { R apply(A a) throws Exception; }
				interface Opening { OutputStream open(Path p, OpenOption... options) throws IOException; }
				interface Exact { AutoCloseable open(Path p, Set<OpenOption> options, java.nio.file.attribute.FileAttribute<?>[] attributes) throws IOException; }
				interface Listing { default Object names(File f) { Function<File, String[]> list = File::list; return list.apply(f) == null; } }
				static class Named implements Listing { }
				static final StringBuilder LOG = new StringBuilder();
				static <T> T log(T value) { LOG.append(value).append(';'); return value; }
				static final Function<File, String[]> CONSTANT = File::list;
				static class Late extends ScheduledThreadPoolExecutor {
					Late() { super(1); }
					Object later(Callable<String> task) throws Exception {
						return super.schedule(log(task), log(2L), log(TimeUnit.MILLISECONDS)).get();
					}
				}
				static class Chosen extends FileReader {
					Chosen(boolean first, String a, String b) throws IOException { super(first ? log(a) : new String(log(b))); }
				}
				static class Every extends ScheduledThreadPoolExecutor {
					Every() { super(1); }
					Object twice(CountDownLatch latch) throws Exception {
						Future<?> f = super.scheduleAtFixedRate(latch::countDown, 0L, log(1L), TimeUnit.MILLISECONDS);
						latch.await(); f.cancel(true); return latch.getCount();
					}
				}
				static class Overriding extends ScheduledThreadPoolExecutor {
					Overriding() { super(1); }
					@Override public void execute(Runnable task) { super.execute(task); }
					@Override public Future<?> submit(Runnable task) { return super.submit((Runnable) () -> log("other")); }
					void again(Runnable task) { super.execute(task); }
					void execute(String name, Runnable task) { super.execute(task); }
				}
				static class Planner {
					String schedule(Collection<String> pending, Collection<String> done) { return pending + "/" + done; }
				}
				static class LaterPlanner extends Planner {
					String plan(Collection<String> pending, Collection<String> done) { return super.schedule(pending, done); }
				}
				static class Marked {
					static final String MARKER = "Lde/tum/cit/ase/ares/api/aop/java/aspectj/adviceandpointcut/JavaAspectJWoven;";
					private String[] list() { return new String[] { "own" }; }
					String name() { Supplier<String[]> own = this::list; Function<File, String[]> other = File::list; return own.get()[0] + (other == null); }
				}
				static Object roundTrip(Object o) throws Exception {
					ByteArrayOutputStream bytes = new ByteArrayOutputStream();
					try (ObjectOutputStream out = new ObjectOutputStream(bytes)) { out.writeObject(o); }
					try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) { return in.readObject(); }
				}
				public static String go(String shape, Path file) throws Exception {
					Object result = switch (shape) {
					case "static" -> { Throwing<Path, String> r = Files::readString; yield r.apply(file); }
					case "unbound" -> Stream.of(file.getParent().toFile()).map(File::list).mapToInt(names -> names.length).sum() > 0;
					case "bound" -> { File parent = file.getParent().toFile(); Supplier<String[]> r = parent::list; yield r.get().length > 0; }
					case "constructor" -> { Throwing<String, BufferedReader> r = name -> null; Throwing<String, FileReader> open = FileReader::new; try (Reader x = open.apply(file.toString())) { yield (char) x.read(); } }
					case "supertype" -> { Throwing<String, Closeable> open = FileInputStream::new; try (Closeable x = open.apply(file.toString())) { yield x.getClass(); } }
					case "varargs" -> { Opening o = Files::newOutputStream; Path other = file.resolveSibling("other"); o.open(other, StandardOpenOption.CREATE).close(); yield Files.size(other); }
					case "options" -> { Exact o = Files::newByteChannel; Path made = file.resolveSibling("made"); Files.deleteIfExists(made); o.open(made, Set.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE), new java.nio.file.attribute.FileAttribute<?>[0]).close(); yield Files.exists(made); }
				case "primitives" -> { try (Closer c = new Closer(new Late())) { yield ((Late) c.pool()).later(() -> "done").toString().length(); } }
					case "longs" -> { try (Closer c = new Closer(new Every())) { yield ((Every) c.pool()).twice(new CountDownLatch(2)); } }
					case "branches" -> { try (Reader a = new Chosen(true, file.toString(), "x"); Reader b = new Chosen(false, "y", file.toString())) { yield a.read() + b.read(); } }
					case "unreachable" -> { try (Reader a = (Reader) Class.forName("example.Unreachable").getConstructors()[0].newInstance(file.toString(), true, 0)) { yield (char) a.read(); } }
					case "ownPrivate" -> new Marked().name();
					case "ownCollections" -> { BiFunction<Collection<String>, Collection<String>, String> r = new Planner()::schedule; yield r.apply(List.of("a"), List.of("b")) + new LaterPlanner().plan(List.of("c"), List.of("d")); }
					case "interface" -> new Named().names(file.toFile());
					case "initialiser" -> CONSTANT.apply(file.toFile()) == null;
					case "null" -> { Function<File, String[]> r = File::list; try { yield r.apply(null); } catch (NullPointerException e) { yield "null pointer"; } }
					case "failure" -> { Throwing<String, FileReader> open = FileReader::new; try { yield open.apply(file + ".missing"); } catch (FileNotFoundException e) { yield "missing"; } }
					case "serialisable" -> { Function<File, String[]> r = (Function<File, String[]> & Serializable) File::list; @SuppressWarnings("unchecked") Function<File, String[]> copy = (Function<File, String[]>) roundTrip(r); yield copy.apply(file.getParent().toFile()).length > 0; }
					case "serialisableBound" -> { File parent = file.getParent().toFile(); Supplier<String[]> r = (Supplier<String[]> & Serializable) parent::list; @SuppressWarnings("unchecked") Supplier<String[]> copy = (Supplier<String[]>) roundTrip(r); yield copy.get().length > 0; }
					default -> throw new IllegalArgumentException(shape);
					};
					return result + "|" + LOG.toString().replaceAll("[^;]*Shapes[^;]*", "task");
				}
				record Closer(ExecutorService pool) implements AutoCloseable { public void close() { pool.shutdownNow(); } }
			}
			""";

	/**
	 * A class for javac alone: the AspectJ compiler fails on it. javac leaves a new
	 * without its unreachable constructor call before {@code super(...)}.
	 */
	private static final String UNREACHABLE = """
			package example;
			import java.io.*;
			public class Unreachable extends FileReader {
				public Unreachable(String s, boolean b, int k) throws IOException {
					super(b ? s : "" + new FileReader(switch (k) { default -> { if (true) throw new IllegalStateException(); yield "x"; } }));
				}
			}
			""";

	/** Compiles the members with each compiler. */
	@BeforeAll
	static void compile() throws Exception {
		Path source = Files.createDirectories(compiled.resolve("src/example")).resolve("Shapes.java");
		Files.writeString(source, MEMBERS, StandardCharsets.UTF_8);
		Path other = Files.writeString(source.resolveSibling("Unreachable.java"), UNREACHABLE, StandardCharsets.UTF_8);
		Path javac = Files.createDirectories(compiled.resolve("javac"));
		ByteArrayOutputStream messages = new ByteArrayOutputStream();
		int exitCode = ToolProvider.getSystemJavaCompiler().run(null, messages, messages, "-nowarn", "-d",
				javac.toString(), source.toString(), other.toString());
		assertEquals(0, exitCode, messages.toString(StandardCharsets.UTF_8));
		CLASSES.put(Compiler.JAVAC, javac);
		Path ajc = Files.createDirectories(compiled.resolve("ajc"));
		Path log = compiled.resolve("ajc.log");
		Process child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp",
				ajcJar().toString(), "org.aspectj.tools.ajc.Main", "-17", "-nowarn", "-d", ajc.toString(), "-classpath",
				classPath(), source.toString()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
		assertEquals(0, child.waitFor(), Files.readString(log));
		CLASSES.put(Compiler.AJC, ajc);
	}

	/**
	 * Returns the class path of this test.
	 *
	 * @return the class path
	 */
	private static String classPath() {
		return System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
	}

	/**
	 * Finds the AspectJ compiler of the version this build runs with, next to its
	 * runtime in the local Maven repository.
	 *
	 * @return its JAR
	 */
	private static Path ajcJar() {
		Path runtime = Arrays.stream(classPath().split(File.pathSeparator)).map(Path::of)
				.filter(jar -> jar.getFileName().toString().startsWith("aspectjrt-")).findFirst().orElseThrow();
		Path version = runtime.getParent().getFileName();
		return runtime.getParent().resolveSibling(Path.of("..", "aspectjtools", version.toString())).normalize()
				.resolve("aspectjtools-" + version + ".jar");
	}

	/**
	 * Runs one shape.
	 *
	 * @param classes the folder with the classes
	 * @param shape   the shape
	 * @param prepare whether to prepare the classes
	 * @return what it returned and logged
	 */
	private String run(Path classes, String shape, boolean prepare) throws Exception {
		Path file = Files.writeString(Files.createDirectories(tempDir.resolve("data")).resolve("file.txt"), "text");
		try (Loader loader = new Loader(classes, prepare, false)) {
			Method go = loader.loadClass("example.Shapes").getMethod("go", String.class, Path.class);
			return (String) go.invoke(null, shape, file);
		}
	}

	/**
	 * Lists every shape with what it returns and logs, for each compiler.
	 *
	 * @return the compiler, the shape and the expected text
	 */
	private static Stream<Arguments> shapes() {
		Map<String, String> expected = Map.ofEntries(Map.entry("static", "text|"), Map.entry("unbound", "true|"),
				Map.entry("bound", "true|"), Map.entry("constructor", "t|"),
				Map.entry("supertype", "class java.io.FileInputStream|"), Map.entry("varargs", "0|"),
				Map.entry("options", "true|"), Map.entry("primitives", "4|task;2;MILLISECONDS;"),
				Map.entry("longs", "0|1;"), Map.entry("branches", ""), Map.entry("interface", "true|"),
				Map.entry("initialiser", "true|"), Map.entry("null", "null pointer|"), Map.entry("failure", "missing|"),
				Map.entry("serialisable", "true|"), Map.entry("serialisableBound", "true|"),
				Map.entry("unreachable", "t|"), Map.entry("ownPrivate", "ownfalse|"),
				Map.entry("ownCollections", "[a]/[b][c]/[d]|"));
		return Stream.of(Compiler.values())
				.flatMap(compiler -> expected.entrySet().stream()
						.filter(shape -> compiler == Compiler.JAVAC || !"unreachable".equals(shape.getKey()))
						.map(shape -> Arguments.of(compiler, shape.getKey(), shape.getValue())));
	}

	/** Every shape gives the same result and the same order of evaluation. */
	@ParameterizedTest
	@MethodSource("shapes")
	void aPreparedClassBehavesAsBefore(Compiler compiler, String shape, String expected) throws Exception {
		Path classes = CLASSES.get(compiler);
		String before = run(classes, shape, false);
		assertEquals(before, run(classes, shape, true));
		if (!expected.isEmpty()) {
			assertEquals(expected, before);
		}
	}

	/**
	 * The added methods are hidden. A class with a checked call changes, also where
	 * the compiler wrote a reference to a private method beside it. A class without
	 * one stays.
	 */
	@ParameterizedTest
	@EnumSource(Compiler.class)
	void onlyClassesWithACheckedCallChange(Compiler compiler) throws Exception {
		Path classes = CLASSES.get(compiler);
		for (String name : List.of("Shapes", "Shapes$Late", "Shapes$Chosen", "Shapes$Marked")) {
			assertNotNull(JavaAspectJCallRewriter.rewrite(read(classes, name), new HashSet<>()), name);
		}
		assertNull(JavaAspectJCallRewriter.rewrite(read(classes, "Shapes$Named"), new HashSet<>()));
		try (Loader loader = new Loader(classes, true, false)) {
			Class<?> prepared = loader.loadClass("example.Shapes");
			assertTrue(Arrays.stream(prepared.getDeclaredMethods())
					.filter(method -> method.getName().startsWith(JavaAspectJCallRewriter.HIDDEN_METHOD_PREFIX))
					.allMatch(Method::isSynthetic));
			assertFalse(JavaAspectJRewrittenClasses.contains(prepared));
		}
	}

	/**
	 * A {@code super(...)} behind an unreachable creation of the same class gets
	 * its check.
	 */
	@Test
	void aSuperConstructorBehindAnUnreachableCreationIsChecked() throws Exception {
		assertNotNull(
				JavaAspectJCallRewriter.rewrite(read(CLASSES.get(Compiler.JAVAC), "Unreachable"), new HashSet<>()));
	}

	/**
	 * An override that only hands on gets no check. One that does more gets it in
	 * its own name, and so does another method of the same name.
	 */
	@ParameterizedTest
	@EnumSource(Compiler.class)
	void onlyAnOverrideDoingMoreIsChecked(Compiler compiler) throws Exception {
		Set<String> checkedOverrides = new HashSet<>();
		JavaAspectJCallRewriter.rewrite(read(CLASSES.get(compiler), "Shapes$Overriding"), checkedOverrides);
		assertEquals(Set.of("submit[java.lang.Runnable]", "execute[java.lang.String, java.lang.Runnable]"),
				checkedOverrides);
	}

	/**
	 * The transformer prepares and remembers a woven class only. If it fails on
	 * one, that class stays as it is and is not remembered, so a policy refuses it.
	 */
	@ParameterizedTest
	@EnumSource(Compiler.class)
	void aClassTheTransformerFailsOnIsNotCovered(Compiler compiler) throws Exception {
		Path classes = CLASSES.get(compiler);
		JavaAspectJCallRewriter transformer = new JavaAspectJCallRewriter();
		try (Loader loader = new Loader(classes, false, true)) {
			Class<?> marked = loader.loadClass("example.Shapes$Marked");
			byte[] classFile = read(classes, "Shapes$Marked");
			String name = "example/Shapes$Marked";
			assertTrue(new String(classFile, StandardCharsets.ISO_8859_1).contains("JavaAspectJWoven;"));
			assertNull(transformer.transform(loader, name, null, null, unreadable(classFile)));
			assertFalse(JavaAspectJRewrittenClasses.contains(marked));
			assertNull(transformer.transform(null, name, null, null, classFile));
			assertNull(transformer.transform(loader, "example/Shapes", null, null, read(classes, "Shapes$Late")));
			assertFalse(JavaAspectJRewrittenClasses.contains(loader.loadClass("example.Shapes")));
			assertNotNull(transformer.transform(loader, name, null, null, classFile));
			assertTrue(JavaAspectJRewrittenClasses.contains(marked));
		}
	}

	/**
	 * Gives a class file a version no JVM has, so it cannot be read.
	 *
	 * @param classFile the class file
	 * @return the damaged one
	 */
	private static byte[] unreadable(byte[] classFile) {
		byte[] damaged = classFile.clone();
		damaged[6] = Byte.MAX_VALUE;
		return damaged;
	}

	/**
	 * Reads one class file.
	 *
	 * @param classes the folder with the classes
	 * @param name    the class name in package {@code example}
	 * @return the class file
	 */
	private static byte[] read(Path classes, String name) throws IOException {
		return Files.readAllBytes(classes.resolve("example/" + name + ".class"));
	}

	/**
	 * A class the agent did not prepare, or that cannot be loaded, is not covered.
	 */
	@Test
	void anUnpreparedClassIsNotCovered() {
		assertFalse(JavaAspectJCallRewriter.covers("java.lang.String"));
		assertFalse(JavaAspectJCallRewriter.covers("example.NoSuchClass"));
	}
}
