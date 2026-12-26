package de.tum.cit.ase.ares.api.jupiter;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.junit.platform.testkit.engine.EventConditions.event;
import static org.junit.platform.testkit.engine.EventConditions.finishedWithFailure;
import static org.junit.platform.testkit.engine.EventConditions.test;
import static org.junit.platform.testkit.engine.TestExecutionResultConditions.instanceOf;
import static org.junit.platform.testkit.engine.TestExecutionResultConditions.message;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.Map;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.platform.testkit.engine.EngineTestKit;

import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;

/**
 * Checks that the security extension only hands control to a policy reader
 * loaded by its own class loader from its own location.
 */
class JupiterSecurityExtensionOriginTest {

	/** A first class the test loads again under chosen origins. */
	public static final class FirstFixture {
	}

	/** A second class the test loads again under chosen origins. */
	public static final class SecondFixture {
	}

	/**
	 * The extension with the policy reader swapped for a class from another JAR.
	 */
	public static final class ForeignDirectorExtension extends JupiterSecurityExtension {

		/**
		 * Names a JUnit class, which comes from another JAR than Ares.
		 *
		 * @return a class of another origin
		 */
		@Override
		Class<?> policyDirectorType() {
			return Test.class;
		}
	}

	/** A test run under the extension whose policy reader has another origin. */
	@ExtendWith(ForeignDirectorExtension.class)
	static class ForeignDirectorFixture {

		/** Never runs, because preparing the guard refuses first. */
		@Test
		void guarded() {
		}
	}

	/** The real policy reader comes from the same place as the extension. */
	@Test
	void acceptsTheRealPolicyReader() {
		assertDoesNotThrow(() -> JupiterSecurityExtension.requireSameOrigin(JupiterSecurityExtension.class,
				SecurityPolicyReaderAndDirector.class));
	}

	/** Two classes from one loader and one location are accepted. */
	@Test
	void acceptsTheSameLoaderAndLocation() throws Exception {
		ProtectionDomain domain = domainAt(new URL("file:/origin/one/"));
		DefiningLoader loader = new DefiningLoader(
				Map.of(FirstFixture.class.getName(), domain, SecondFixture.class.getName(), domain));
		assertDoesNotThrow(() -> JupiterSecurityExtension.requireSameOrigin(loader.load(FirstFixture.class),
				loader.load(SecondFixture.class)));
	}

	/** One loader but two locations is refused. */
	@Test
	void refusesAnotherLocation() throws Exception {
		DefiningLoader loader = new DefiningLoader(
				Map.of(FirstFixture.class.getName(), domainAt(new URL("file:/origin/one/")),
						SecondFixture.class.getName(), domainAt(new URL("file:/origin/two/"))));
		assertRefused(loader.load(FirstFixture.class), loader.load(SecondFixture.class));
	}

	/** A class without any code source is refused. */
	@Test
	void refusesAMissingCodeSource() throws Exception {
		DefiningLoader loader = new DefiningLoader(
				Map.of(FirstFixture.class.getName(), domainAt(new URL("file:/origin/one/")),
						SecondFixture.class.getName(), new ProtectionDomain(null, null)));
		assertRefused(loader.load(FirstFixture.class), loader.load(SecondFixture.class));
	}

	/** A code source without a location is refused. */
	@Test
	void refusesAMissingLocation() throws Exception {
		DefiningLoader loader = new DefiningLoader(Map.of(FirstFixture.class.getName(),
				domainAt(new URL("file:/origin/one/")), SecondFixture.class.getName(),
				new ProtectionDomain(new CodeSource(null, (Certificate[]) null), null)));
		assertRefused(loader.load(FirstFixture.class), loader.load(SecondFixture.class));
	}

	/** The same location reached through another loader is refused. */
	@Test
	void refusesAnotherLoader() throws Exception {
		ProtectionDomain domain = domainAt(new URL("file:/origin/one/"));
		DefiningLoader first = new DefiningLoader(Map.of(FirstFixture.class.getName(), domain));
		DefiningLoader second = new DefiningLoader(Map.of(SecondFixture.class.getName(), domain));
		assertRefused(first.load(FirstFixture.class), second.load(SecondFixture.class));
	}

	/** Preparing the guard refuses a policy reader of another origin. */
	@Test
	void preparingTheGuardRefusesAForeignPolicyReader() {
		EngineTestKit.engine("junit-jupiter").selectors(selectClass(ForeignDirectorFixture.class)).execute()
				.testEvents().assertThatEvents()
				.haveExactly(1, event(test("guarded"), finishedWithFailure(instanceOf(SecurityException.class),
						message(text -> text.contains(Test.class.getName())))));
	}

	/**
	 * Asserts that the candidate's origin is refused, naming the candidate.
	 *
	 * @param reference the class counting as Ares' own
	 * @param candidate the class to check
	 */
	private static void assertRefused(Class<?> reference, Class<?> candidate) {
		SecurityException refused = assertThrows(SecurityException.class,
				() -> JupiterSecurityExtension.requireSameOrigin(reference, candidate));
		assertTrue(refused.getMessage().contains(candidate.getName()), refused.getMessage());
	}

	/**
	 * Builds a protection domain whose code source is the given location.
	 *
	 * @param location the location
	 * @return the domain
	 */
	private static ProtectionDomain domainAt(URL location) {
		return new ProtectionDomain(new CodeSource(location, (Certificate[]) null), null);
	}

	/**
	 * Defines the named fixture classes anew from their class files, each in the
	 * protection domain given for it.
	 */
	private static final class DefiningLoader extends ClassLoader {

		/** The protection domain of each class this loader defines, by name. */
		private final Map<String, ProtectionDomain> domains;

		/**
		 * Creates the loader.
		 *
		 * @param domains the protection domain of each class to define, by name
		 */
		private DefiningLoader(Map<String, ProtectionDomain> domains) {
			super(JupiterSecurityExtensionOriginTest.class.getClassLoader());
			this.domains = Map.copyOf(domains);
		}

		/**
		 * Defines a fixture class anew in its chosen protection domain.
		 *
		 * @param fixture the fixture class to copy
		 * @return the copy defined by this loader
		 * @throws IOException if its class file cannot be read
		 */
		private Class<?> load(Class<?> fixture) throws IOException {
			String name = fixture.getName();
			try (InputStream input = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
				byte[] bytes = Objects.requireNonNull(input, name).readAllBytes();
				return defineClass(name, bytes, 0, bytes.length, domains.get(name));
			}
		}
	}
}
