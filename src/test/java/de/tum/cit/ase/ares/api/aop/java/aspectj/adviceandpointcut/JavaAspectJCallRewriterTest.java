package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Checks that a class the agent prepared behaves as the class javac wrote: each
 * argument is evaluated once and in order, and every reference gives the same
 * result. No policy is active here, so nothing is refused.
 */
class JavaAspectJCallRewriterTest {

	/** A folder for the compiled classes. */
	@TempDir
	Path tempDir;

	/** Defines the classes of a folder, prepared if asked to. */
	private static final class Loader extends URLClassLoader {

		/** The folder. */
		private final Path folder;

		/** Whether to prepare the classes. */
		private final boolean prepare;

		/**
		 * Creates the loader.
		 *
		 * @param folder  the folder
		 * @param prepare whether to prepare the classes
		 */
		Loader(Path folder, boolean prepare) {
			super(new URL[0], JavaAspectJCallRewriterTest.class.getClassLoader());
			this.folder = folder;
			this.prepare = prepare;
		}

		@Override
		protected Class<?> findClass(String name) throws ClassNotFoundException {
			try {
				byte[] classFile = Files.readAllBytes(folder.resolve(name.replace('.', '/') + ".class"));
				byte[] prepared = prepare ? JavaAspectJCallRewriter.rewrite(classFile) : null;
				byte[] used = prepared == null ? classFile : prepared;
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
	 * Compiles the members and returns the folder.
	 *
	 * @return the folder with the classes
	 */
	private Path compile() throws IOException {
		Path source = tempDir.resolve("src/example/Shapes.java");
		Files.createDirectories(source.getParent());
		Files.writeString(source, MEMBERS, StandardCharsets.UTF_8);
		Path classes = Files.createDirectories(tempDir.resolve("classes"));
		ByteArrayOutputStream messages = new ByteArrayOutputStream();
		int exitCode = ToolProvider.getSystemJavaCompiler().run(null, messages, messages, "-nowarn", "-d",
				classes.toString(), source.toString());
		assertEquals(0, exitCode, messages.toString(StandardCharsets.UTF_8));
		return classes;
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
		try (Loader loader = new Loader(classes, prepare)) {
			Method go = loader.loadClass("example.Shapes").getMethod("go", String.class, Path.class);
			return (String) go.invoke(null, shape, file);
		}
	}

	/** Every shape gives the same result and the same order of evaluation. */
	@ParameterizedTest
	@CsvSource({ "static, text|", "unbound, true|", "bound, true|", "constructor, t|",
			"supertype, class java.io.FileInputStream|", "varargs, 0|", "options, true|",
			"primitives, 4|task;2;MILLISECONDS;", "longs, 0|1;", "branches,", "interface, true|", "initialiser, true|",
			"null, null pointer|", "failure, missing|", "serialisable, true|", "serialisableBound, true|" })
	void aPreparedClassBehavesAsBefore(String shape, String expected) throws Exception {
		Path classes = compile();
		String before = run(classes, shape, false);
		assertEquals(before, run(classes, shape, true));
		if (expected != null) {
			assertEquals(expected, before);
		}
	}

	/** The added methods are hidden, and a class without a checked call stays. */
	@Test
	void onlyClassesWithACheckedCallChange() throws Exception {
		Path classes = compile();
		assertNotNull(JavaAspectJCallRewriter.rewrite(Files.readAllBytes(classes.resolve("example/Shapes.class"))));
		assertNull(JavaAspectJCallRewriter.rewrite(Files.readAllBytes(classes.resolve("example/Shapes$Named.class"))));
		try (Loader loader = new Loader(classes, true)) {
			Class<?> prepared = loader.loadClass("example.Shapes");
			assertTrue(Arrays.stream(prepared.getDeclaredMethods())
					.filter(method -> method.getName().startsWith(JavaAspectJCallRewriter.HIDDEN_METHOD_PREFIX))
					.allMatch(Method::isSynthetic));
			assertFalse(JavaAspectJRewrittenClasses.contains(prepared));
		}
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
