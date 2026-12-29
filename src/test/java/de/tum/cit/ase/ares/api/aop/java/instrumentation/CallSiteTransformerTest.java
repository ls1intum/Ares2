package de.tum.cit.ase.ares.api.aop.java.instrumentation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.lang.instrument.IllegalClassFormatException;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.dynamic.ClassFileLocator;
import net.bytebuddy.matcher.ElementMatchers;

import de.tum.cit.ase.ares.integration.testuser.subject.earlyClasses.EarlyField;
import de.tum.cit.ase.ares.testutilities.JavacFixtures;

/**
 * Checks which classes the transformer for application calls takes on, and
 * which loaded classes it reports as missed.
 */
class CallSiteTransformerTest {

	/** How the names of the test's own student classes start. */
	private static final String PACKAGE = "de.tum.cit.ase.ares.";

	/** Holds the classes a test compiles. */
	@TempDir
	Path folder;

	/** The student classes that could not be rewritten. */
	private final List<String> failures = new ArrayList<>();

	/** A class that wakes threads through a method reference. */
	static class Referrer {

		/**
		 * Names the method.
		 *
		 * @return wakes the threads that wait for this object
		 */
		Runnable reference() {
			return this::notifyAll;
		}
	}

	/**
	 * The names are found in calls and references, and an unreadable file counts.
	 */
	@Test
	void onlyACallWithACheckedNameMatters() throws IOException {
		assertEquals(Set.of(new CallSiteTransformer.Call("java.lang.Object", Object.class)),
				CallSiteTransformer.callsToLookAt(read(EarlyField.class)));
		assertFalse(CallSiteTransformer.callsToLookAt(read(Referrer.class)).isEmpty());
		assertEquals(Set.of(), CallSiteTransformer.callsToLookAt(read(JavacFixtures.class)));
		assertFalse(CallSiteTransformer.callsToLookAt(new byte[] { 1 }).isEmpty());
	}

	/**
	 * A class from a folder, or without a known place, is taken on, one from a JAR
	 * only if it is the student's. Each class taken on is remembered.
	 */
	@Test
	void theFolderOrThePackageDecides() throws Exception {
		CallSiteTransformer transformer = transformer(false);
		assertNull(transform(transformer, EarlyField.class, domain("file:/library/some.jar")));
		assertNull(transform(transformer, EarlyField.class, domain("jrt:/jdk.compiler")));
		assertEquals(Optional.of(EarlyField.class.getName()), missed(transformer, EarlyField.class));

		assertNull(transform(transformer(false), JavacFixtures.class, domain("file:/library/some.jar")));
		for (ProtectionDomain folder : new ProtectionDomain[] { domain("file:/build/classes/"), null,
				new ProtectionDomain(null, null) }) {
			CallSiteTransformer fresh = transformer(false);
			assertNotNull(transform(fresh, EarlyField.class, folder));
			assertEquals(Optional.empty(), missed(fresh, EarlyField.class));
		}
		CallSiteTransformer governing = transformer(true);
		assertNotNull(transform(governing, EarlyField.class, domain("file:/library/some.jar")));
		assertEquals(Optional.empty(), missed(governing, EarlyField.class));
	}

	/**
	 * A class without such a call counts as prepared, wherever it comes from.
	 */
	@Test
	void aQuietClassNeedsNoPreparation() throws Exception {
		CallSiteTransformer transformer = transformer(false);
		assertEquals(Optional.of(JavacFixtures.class.getName()), missed(transformer, JavacFixtures.class));
		assertNull(transform(transformer, JavacFixtures.class, domain("file:/library/some.jar")));
		assertEquals(Optional.empty(), missed(transformer, JavacFixtures.class));
	}

	/**
	 * A class from a JAR that Java loaded early is missed only if one of its calls
	 * reaches a checked method. A method of the same name on another class does not
	 * matter, one of a subclass or of an unknown class does.
	 *
	 * @param call   the body of the method the class has
	 * @param missed whether the class is missed
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			java.util.regex.Pattern.compile("a").matcher("a").start(); | false
			new java.net.Socket().getInputStream(); | false
			new Own().start(); | false
			new Own().entries(); | false
			new Own().start(); new Own().entries(); | false
			new Thread().start(); | true
			new Heir().start(); | true
			new Heir().notify(); | true
			new Own().wait(1, 1); | true
			new java.util.zip.ZipFile("a").entries(); | true
			new java.util.jar.JarFile("a").getInputStream(null); | true
			new Heir().start(); new Own().start(); | true
			Runnable starts = new Heir()::start; | true
			new Gone().start(); | true
			""")
	void onlyACallOfACheckedMethodIsMissed(String call, boolean missed) throws Exception {
		Path classes = JavacFixtures.compileSourceTexts(folder, Map.of("early/Caller.java", """
				package early;
				class Caller {
					static class Own { void start() { } Object entries() { return null; } }
					static class Heir extends Thread { }
					static class Gone { void start() { } }
					void call() throws Exception { %s }
				}
				""".formatted(call)));
		Files.delete(classes.resolve("early/Caller$Gone.class"));
		CallSiteTransformer transformer = transformer(false);
		try (URLClassLoader loader = new URLClassLoader(new URL[] { classes.toUri().toURL() }, null)) {
			assertNull(transformer.transform(loader.getUnnamedModule(), loader, "early/Caller", null,
					domain("file:/library/some.jar"), Files.readAllBytes(classes.resolve("early/Caller.class"))));

			assertEquals(missed ? Optional.of("early.Caller") : Optional.empty(),
					transformer.firstUnprepared(new Class<?>[] { loader.loadClass("early.Caller") }, "early."));
		}
	}

	/**
	 * An unreadable class is reported only if it is the student's, and it is never
	 * remembered as prepared.
	 */
	@Test
	void anUnreadableClassIsNotPrepared() throws Exception {
		byte[] unreadable = { 1, 2, 3 };
		for (boolean governed : new boolean[] { false, true }) {
			failures.clear();
			CallSiteTransformer transformer = transformer(governed);
			ProtectionDomain folder = domain("file:/build/classes/");
			assertThrows(IllegalStateException.class,
					() -> transformer.transform(getClass().getModule(), getClass().getClassLoader(),
							EarlyField.class.getName().replace('.', '/'), null, folder, unreadable));
			assertEquals(governed ? List.of(EarlyField.class.getName()) : List.of(), failures);
			assertEquals(Optional.of(EarlyField.class.getName()), missed(transformer, EarlyField.class));
		}
	}

	/**
	 * A class rewritten before is missed once another agent changes it again and
	 * the rewriting then fails.
	 */
	@Test
	void aFailedSecondPreparationIsNoticed() throws Exception {
		CallSiteTransformer transformer = transformer(false);
		ProtectionDomain folder = domain("file:/build/classes/");
		assertNotNull(transform(transformer, EarlyField.class, folder));
		assertEquals(Optional.empty(), missed(transformer, EarlyField.class));
		assertThrows(IllegalStateException.class,
				() -> transformer.transform(getClass().getModule(), getClass().getClassLoader(),
						EarlyField.class.getName().replace('.', '/'), EarlyField.class, folder, new byte[] { 1 }));
		assertEquals(Optional.of(EarlyField.class.getName()), missed(transformer, EarlyField.class));
	}

	/**
	 * A class from a JAR that is still loading while its package is named is missed
	 * too, although Java does not list it as loaded yet. Named earlier, the package
	 * makes Ares rewrite the class.
	 */
	@Test
	void aClassStillLoadingIsNoticed() throws Exception {
		ProtectionDomain jar = domain("file:/library/some.jar");
		CallSiteTransformer tooLate = transformer(false);
		assertNull(transform(tooLate, EarlyField.class, jar));
		assertEquals(Optional.of(EarlyField.class.getName()), tooLate.firstUnprepared(new Class<?>[0], PACKAGE));
		CallSiteTransformer inTime = transformer(true);
		assertNotNull(transform(inTime, EarlyField.class, jar));
		assertEquals(Optional.empty(), inTime.firstUnprepared(new Class<?>[0], PACKAGE));
	}

	/**
	 * A class loader's failure stays known, although another one prepares a class
	 * of the same name afterwards.
	 */
	@Test
	void anotherLoaderDoesNotHideAFailure() throws Exception {
		CallSiteTransformer transformer = transformer(false);
		ProtectionDomain folder = domain("file:/build/classes/");
		String name = EarlyField.class.getName().replace('.', '/');
		assertNotNull(transform(transformer, EarlyField.class, folder));
		assertThrows(IllegalStateException.class, () -> transformer.transform(getClass().getModule(),
				getClass().getClassLoader(), name, EarlyField.class, folder, new byte[] { 1 }));
		try (URLClassLoader other = new URLClassLoader(new URL[0], null)) {
			assertNotNull(
					transformer.transform(other.getUnnamedModule(), other, name, null, folder, read(EarlyField.class)));
		}
		assertEquals(Optional.of(EarlyField.class.getName()), missed(transformer, EarlyField.class));
	}

	/**
	 * Two class loaders that load a class of the same name while its package is
	 * being named both get it rewritten. The second one starts exactly when the
	 * first one asks for the package.
	 */
	@Test
	void twoLoadersBothPrepareAStudentClass() throws Exception {
		ProtectionDomain jar = domain("file:/library/some.jar");
		String name = EarlyField.class.getName().replace('.', '/');
		AtomicInteger questions = new AtomicInteger();
		AtomicReference<CallSiteTransformer> transformer = new AtomicReference<>();
		List<byte[]> nested = new ArrayList<>();
		try (URLClassLoader other = new URLClassLoader(new URL[0], null)) {
			transformer.set(transformer(asked -> {
				int question = questions.incrementAndGet();
				if (question == 2) {
					nested.add(transformUnchecked(transformer.get(), other, name, jar));
				}
				return question > 1;
			}));
			assertNotNull(transform(transformer.get(), EarlyField.class, jar));
		}
		assertEquals(1, nested.size());
		assertNotNull(nested.get(0));
		assertEquals(Optional.empty(), missed(transformer.get(), EarlyField.class));
	}

	/**
	 * Classes of Java, of Ares and those Java makes up at run time are neither
	 * rewritten nor reported.
	 */
	@Test
	void classesOfJavaAndAresAreLeftAlone() throws Exception {
		CallSiteTransformer transformer = transformer(true);
		assertNull(transformer.transform(Object.class.getModule(), null, "java/lang/Thread", null, null,
				read(EarlyField.class)));
		assertNull(transformer.transform(getClass().getModule(), getClass().getClassLoader(), null, null, null,
				read(EarlyField.class)));
		assertNull(transformer.transform(getClass().getModule(), getClass().getClassLoader(),
				JavaInstrumentationAgent.class.getName().replace('.', '/'), null, null, read(EarlyField.class)));
		Runnable lambda = () -> {
		};
		Object proxy = Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { Runnable.class },
				(self, method, arguments) -> null);
		Class<?>[] loaded = { Thread.class, java.sql.Date.class, JavaInstrumentationAgent.class, lambda.getClass(),
				proxy.getClass() };
		assertEquals(Optional.empty(), transformer.firstUnprepared(loaded, ""));
	}

	/**
	 * Creates a transformer that rewrites nothing in the classes it takes on.
	 *
	 * @param governed whether every class is the student's
	 * @return the transformer
	 */
	private CallSiteTransformer transformer(boolean governed) {
		return transformer(name -> governed);
	}

	/**
	 * Creates a transformer that rewrites nothing in the classes it takes on.
	 *
	 * @param governed whether the class of a name is the student's
	 * @return the transformer
	 */
	private CallSiteTransformer transformer(Predicate<String> governed) {
		return new CallSiteTransformer(
				new AgentBuilder.Default().ignore(ElementMatchers.none()).disableClassFormatChanges()
						.type(ElementMatchers.any()).transform((builder, type, loader, module, domain) -> builder),
				governed, (name, cause) -> failures.add(name));
	}

	/**
	 * Hands a class to the transformer where no checked exception may pass.
	 *
	 * @param transformer the transformer
	 * @param loader      the class loader
	 * @param name        the class's name with slashes
	 * @param domain      where it is said to come from
	 * @return what the transformer returns
	 */
	private static byte[] transformUnchecked(CallSiteTransformer transformer, ClassLoader loader, String name,
			ProtectionDomain domain) {
		try {
			return transformer.transform(loader.getUnnamedModule(), loader, name, null, domain, read(EarlyField.class));
		} catch (IOException | IllegalClassFormatException unexpected) {
			throw new IllegalStateException(unexpected);
		}
	}

	/**
	 * Hands a class to the transformer.
	 *
	 * @param transformer the transformer
	 * @param type        the class
	 * @param domain      where it is said to come from
	 * @return what the transformer returns
	 * @throws IOException                 if the class file cannot be read
	 * @throws IllegalClassFormatException never
	 */
	private static byte[] transform(CallSiteTransformer transformer, Class<?> type, ProtectionDomain domain)
			throws IOException, IllegalClassFormatException {
		return transformer.transform(type.getModule(), type.getClassLoader(), type.getName().replace('.', '/'), null,
				domain, read(type));
	}

	/**
	 * Asks the transformer whether it missed a class.
	 *
	 * @param transformer the transformer
	 * @param type        the class
	 * @return the class's name if it did
	 */
	private static Optional<String> missed(CallSiteTransformer transformer, Class<?> type) {
		return transformer.firstUnprepared(new Class<?>[] { type }, PACKAGE);
	}

	/**
	 * Describes the place a class comes from.
	 *
	 * @param location the place
	 * @return the description
	 * @throws IOException if the place is no address
	 */
	private static ProtectionDomain domain(String location) throws IOException {
		return new ProtectionDomain(new CodeSource(new URL(location), (Certificate[]) null), null);
	}

	/**
	 * Reads a class file.
	 *
	 * @param type the class
	 * @return its bytes
	 * @throws IOException if it cannot be read
	 */
	private static byte[] read(Class<?> type) throws IOException {
		return ClassFileLocator.ForClassLoader.read(type);
	}
}
