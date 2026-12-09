package de.tum.cit.ase.ares.api.jupiter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.dynamic.DynamicType;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.testutilities.PolicyFiles;

/**
 * Checks the collection of policy files at the first supervised test: every
 * compiled test class is looked at without being initialised, and every policy
 * it names is read, kept and listed for protection.
 */
class JupiterSecurityExtensionPolicyScanTest {

	/** Where the fixture policies live, relative to the project folder. */
	private static final String FIXTURES = "target/policy-scan-fixtures/";

	/** Named on a class. */
	private static final String CLASS_POLICY = FIXTURES + "ClassPolicy.yaml";

	/** Named on a method. */
	private static final String METHOD_POLICY = FIXTURES + "MethodPolicy.yaml";

	/** Named by a deactivated annotation. */
	private static final String DEACTIVATED_POLICY = FIXTURES + "DeactivatedPolicy.yaml";

	/** Named on an enclosing class. */
	private static final String OUTER_POLICY = FIXTURES + "OuterPolicy.yaml";

	/** Named on a nested class. */
	private static final String NESTED_POLICY = FIXTURES + "NestedPolicy.yaml";

	/** Named with a within-path. */
	private static final String WITHIN_POLICY = FIXTURES + "WithinPolicy.yaml";

	/** Named through an annotation of the test author's own. */
	private static final String META_POLICY = FIXTURES + "MetaPolicy.yaml";

	/** Not a policy at all. */
	private static final String BROKEN_POLICY = FIXTURES + "BrokenPolicy.yaml";

	/** The package every fixture policy supervises before a rewrite. */
	private static final String ORIGINAL = "de.example.original";

	/** The package a rewrite puts into a fixture policy. */
	private static final String REWRITTEN = "de.example.rewritten";

	/** Set when a fixture class runs its static code. */
	static final AtomicBoolean INITIALISED = new AtomicBoolean();

	/** Names a policy on the class and runs static code when initialised. */
	@Policy(CLASS_POLICY)
	static class ClassLevel {
		static {
			INITIALISED.set(true);
		}
	}

	/** Inherits the policy of its parent. */
	static class Inheriting extends ClassLevel {
	}

	/** Names a policy on a method, and the class policy by a second name. */
	static class MethodLevel {
		/** Names the method policy. */
		@Policy(METHOD_POLICY)
		void test() {
		}

		/** Names the class policy by a second name. */
		@Policy(FIXTURES + "./ClassPolicy.yaml")
		void secondName() {
		}
	}

	/** Names a policy but switches Ares off. */
	@Policy(value = DEACTIVATED_POLICY, activated = false)
	static class Deactivated {
	}

	/** Names a policy on itself and holds a class naming another one. */
	@Policy(OUTER_POLICY)
	static class Outer {
		/** Names the nested policy. */
		@Policy(NESTED_POLICY)
		class Nested {
		}
	}

	/** Names a policy with a within-path. */
	@Policy(value = WITHIN_POLICY, withinPath = "test-classes/example")
	static class Within {
	}

	/** An annotation of the test author's own that names a policy. */
	@Policy(META_POLICY)
	@Retention(RetentionPolicy.RUNTIME)
	@interface WithMetaPolicy {
	}

	/** Names a policy through an annotation of its own. */
	@WithMetaPolicy
	static class MetaAnnotated {
	}

	/** Names a file that is not a policy. */
	@Policy(BROKEN_POLICY)
	static class Broken {
	}

	/** A copy of the test output folder holding only the chosen fixtures. */
	@TempDir
	Path output;

	/**
	 * Writes every fixture policy as the original.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@BeforeEach
	void writeTheFixturePolicies() throws IOException {
		for (String policy : new String[] { CLASS_POLICY, METHOD_POLICY, DEACTIVATED_POLICY, OUTER_POLICY,
				NESTED_POLICY, WITHIN_POLICY, META_POLICY }) {
			PolicyFiles.write(Path.of(policy), ORIGINAL);
		}
		Files.writeString(Path.of(BROKEN_POLICY), "this: [is not a policy");
	}

	/**
	 * Class-level, method-level, deactivated, enclosing and nested policies are
	 * listed once each by their real location, and no class is initialised.
	 *
	 * @throws IOException if a fixture cannot be copied
	 */
	@Test
	void everyNamedPolicyIsListedOnce() throws IOException {
		copy(ClassLevel.class, MethodLevel.class, Deactivated.class, Outer.class, Outer.Nested.class);

		Set<String> listed = JupiterSecurityExtension.readAndListPolicyFiles(output, loader());

		assertThat(listed).containsExactlyInAnyOrder(real(CLASS_POLICY), real(METHOD_POLICY), real(DEACTIVATED_POLICY),
				real(OUTER_POLICY), real(NESTED_POLICY));
		assertThat(INITIALISED).isFalse();
	}

	/**
	 * The scan only reads class files: it never asks the loader for a class, so a
	 * student class is first loaded after its policy is installed, when
	 * instrumentation can still rewrite its calls.
	 *
	 * @throws IOException if a fixture cannot be copied
	 */
	@Test
	void theScanLoadsNoClass() throws IOException {
		copy(ClassLevel.class, MethodLevel.class, Outer.class, Outer.Nested.class, MetaAnnotated.class);
		RecordingLoader recording = new RecordingLoader(loader());

		Set<String> listed = JupiterSecurityExtension.readAndListPolicyFiles(output, recording);

		assertThat(listed).contains(real(CLASS_POLICY), real(OUTER_POLICY), real(META_POLICY));
		assertThat(recording.requested).isEmpty();
	}

	/**
	 * A policy named through an annotation of the test author's own is listed.
	 *
	 * @throws IOException if a fixture cannot be copied
	 */
	@Test
	void aPolicyNamedThroughAnotherAnnotationIsListed() throws IOException {
		copy(MetaAnnotated.class);

		assertThat(JupiterSecurityExtension.readAndListPolicyFiles(output, loader()))
				.containsExactly(real(META_POLICY));
	}

	/**
	 * A policy only inherited from a class outside the folder is still listed.
	 *
	 * @throws IOException if a fixture cannot be copied
	 */
	@Test
	void anInheritedPolicyIsListed() throws IOException {
		copy(Inheriting.class);

		assertThat(JupiterSecurityExtension.readAndListPolicyFiles(output, loader())).contains(real(CLASS_POLICY));
	}

	/**
	 * A nested class's policy rewritten after the scan, as an enclosing class's
	 * constructor could, still gives the reading of the scan, here with a
	 * within-path resolved as the extension resolves it.
	 *
	 * @throws IOException if a fixture cannot be copied
	 */
	@Test
	void aPolicyRewrittenAfterTheScanKeepsItsReading() throws IOException {
		copy(Outer.class, Outer.Nested.class, Within.class);
		JupiterSecurityExtension.readAndListPolicyFiles(output, loader());
		PolicyFiles.write(Path.of(NESTED_POLICY), REWRITTEN);
		PolicyFiles.write(Path.of(WITHIN_POLICY), REWRITTEN);
		try {
			assertThat(PolicyFiles.packageOf(JupiterSecurityExtension.keptReading(Path.of(NESTED_POLICY), Path.of(""))))
					.isNotEqualTo(REWRITTEN);
			Path withinPath = JupiterSecurityExtension
					.testAndGetPolicyWithinPath(Within.class.getAnnotation(Policy.class));
			assertThat(PolicyFiles.packageOf(JupiterSecurityExtension.keptReading(Path.of(WITHIN_POLICY), withinPath)))
					.isNotEqualTo(REWRITTEN);
		} finally {
			PolicyFiles.write(Path.of(NESTED_POLICY), ORIGINAL);
			PolicyFiles.write(Path.of(WITHIN_POLICY), ORIGINAL);
		}
	}

	/**
	 * A policy that cannot be read is listed and refuses only the tests that use
	 * it.
	 *
	 * @throws IOException if a fixture cannot be copied
	 */
	@Test
	void aBrokenPolicyRefusesOnlyItsOwnTests() throws IOException {
		copy(Broken.class, ClassLevel.class);

		assertThat(JupiterSecurityExtension.readAndListPolicyFiles(output, loader())).contains(real(BROKEN_POLICY));
		assertThatThrownBy(() -> JupiterSecurityExtension.keptReading(Path.of(BROKEN_POLICY), Path.of("")))
				.isInstanceOf(RuntimeException.class);
		assertThat(JupiterSecurityExtension.keptReading(Path.of(CLASS_POLICY), Path.of(""))).isNotNull();
	}

	/**
	 * A class file that cannot be read fails the scan instead of leaving the
	 * policies it names out of the list.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	void anUnreadableClassFileFailsTheScan() throws IOException {
		copy(ClassLevel.class);
		Files.write(output.resolve("Corrupt.class"), new byte[] { 1, 2, 3 });

		assertThatThrownBy(() -> JupiterSecurityExtension.readAndListPolicyFiles(output, loader()))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.policy.scan.failed", output));
	}

	/**
	 * A class whose supertype cannot be found fails the scan, since the supertype
	 * could name a policy.
	 *
	 * @throws IOException if a fixture cannot be written
	 */
	@Test
	void aMissingSupertypeFailsTheScan() throws IOException {
		DynamicType.Unloaded<?> base = new ByteBuddy().subclass(Object.class).name("example.scan.MissingBase").make();
		byte[] orphan = new ByteBuddy().subclass(base.getTypeDescription()).name("example.scan.Orphan").make()
				.getBytes();
		Path target = output.resolve("example/scan/Orphan.class");
		Files.createDirectories(target.getParent());
		Files.write(target, orphan);

		assertThatThrownBy(() -> JupiterSecurityExtension.readAndListPolicyFiles(output, loader()))
				.isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.policy.scan.failed", output));
	}

	/**
	 * A test class whose location does not exist cannot be scanned, so it is
	 * refused instead of treated as coming from a JAR.
	 *
	 * @throws Exception if the class cannot be defined
	 */
	@Test
	void aTestClassFromAMissingLocationIsRefused() throws Exception {
		Class<?> located = classAt(output.resolve("missing").toUri().toURL());

		assertThatThrownBy(() -> JupiterSecurityExtension.testOutputFolderOf(located))
				.isInstanceOf(SecurityException.class);
	}

	/**
	 * A test class from a JAR file is placed at that file, so the JAR is scanned
	 * like a folder.
	 *
	 * @throws Exception if the class cannot be defined
	 */
	@Test
	void aTestClassFromAJarIsPlacedAtTheJar() throws Exception {
		Path jar = Files.write(output.resolve("tests.jar"), new byte[0]);

		assertThat(JupiterSecurityExtension.testOutputFolderOf(classAt(jar.toUri().toURL())))
				.contains(jar.toRealPath());
	}

	/**
	 * The policies named by the test classes of a JAR file are listed, so a policy
	 * of a test packed in a JAR is protected before any other policy runs.
	 *
	 * @throws IOException if the JAR cannot be written
	 */
	@Test
	void thePoliciesOfAJarAreListed() throws IOException {
		Path jar = output.resolve("tests.jar");
		Path compiled = JupiterSecurityExtension.testOutputFolderOf(getClass()).orElseThrow();
		try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
			for (Class<?> fixture : new Class<?>[] { ClassLevel.class, MethodLevel.class }) {
				String entry = fixture.getName().replace('.', '/') + ".class";
				out.putNextEntry(new JarEntry(entry));
				out.write(Files.readAllBytes(compiled.resolve(entry)));
				out.closeEntry();
			}
		}

		assertThat(JupiterSecurityExtension.readAndListPolicyFiles(jar, loader()))
				.containsExactlyInAnyOrder(real(CLASS_POLICY), real(METHOD_POLICY));
		assertThat(INITIALISED).isFalse();
	}

	/**
	 * A policy file missing at the scan is listed where it would be, so the tested
	 * code cannot create it before the test that names it runs.
	 *
	 * @throws IOException if a fixture cannot be copied
	 */
	@Test
	void aMissingPolicyIsListedWhereItWouldBe() throws IOException {
		Files.deleteIfExists(Path.of(METHOD_POLICY));
		copy(MethodLevel.class);

		assertThat(JupiterSecurityExtension.readAndListPolicyFiles(output, loader())).contains(
				Path.of(FIXTURES).toRealPath().resolve(Path.of(METHOD_POLICY).getFileName()).toString(),
				real(CLASS_POLICY));
	}

	/**
	 * Defines a fresh class as loaded from the given location.
	 *
	 * @param location where the class claims to come from
	 * @return the class
	 */
	private static Class<?> classAt(URL location) {
		byte[] bytes = new ByteBuddy().subclass(Object.class).name("example.scan.Located").make().getBytes();
		return new DefiningLoader().define("example.scan.Located", bytes,
				new ProtectionDomain(new CodeSource(location, (Certificate[]) null), null));
	}

	/** A loader that defines one class with a chosen origin. */
	private static final class DefiningLoader extends ClassLoader {

		/** Makes the loader. */
		private DefiningLoader() {
			super(JupiterSecurityExtensionPolicyScanTest.class.getClassLoader());
		}

		/**
		 * Defines a class.
		 *
		 * @param name   the binary name
		 * @param bytes  the class file
		 * @param domain where the class claims to come from
		 * @return the class
		 */
		private Class<?> define(String name, byte[] bytes, ProtectionDomain domain) {
			return defineClass(name, bytes, 0, bytes.length, domain);
		}
	}

	/**
	 * Copies the class files of fixtures into the stand-in output folder, keeping
	 * their package folders.
	 *
	 * @param fixtures the fixture classes
	 * @throws IOException if a file cannot be copied
	 */
	private void copy(Class<?>... fixtures) throws IOException {
		Path compiled = JupiterSecurityExtension.testOutputFolderOf(getClass()).orElseThrow();
		for (Class<?> fixture : fixtures) {
			Path relative = Path.of(fixture.getName().replace('.', '/') + ".class");
			Path target = output.resolve(relative);
			Files.createDirectories(target.getParent());
			Files.copy(compiled.resolve(relative), target);
		}
	}

	/**
	 * A loader that records every class it is asked for and hands class files on
	 * from its parent.
	 */
	private static final class RecordingLoader extends ClassLoader {

		/** The names of the classes asked for. */
		private final Set<String> requested = ConcurrentHashMap.newKeySet();

		/**
		 * Makes the loader.
		 *
		 * @param parent where class files and classes come from
		 */
		private RecordingLoader(ClassLoader parent) {
			super(parent);
		}

		/**
		 * Records the name, then loads the class as its parent does.
		 *
		 * @param name    the binary name
		 * @param resolve whether to link the class
		 * @return the class
		 * @throws ClassNotFoundException if no class has the name
		 */
		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			requested.add(name);
			return super.loadClass(name, resolve);
		}
	}

	/**
	 * The loader of the fixtures.
	 *
	 * @return the loader
	 */
	private ClassLoader loader() {
		return getClass().getClassLoader();
	}

	/**
	 * The real location of a fixture policy.
	 *
	 * @param policy the policy, relative to the project folder
	 * @return its real location
	 * @throws IOException if it cannot be resolved
	 */
	private static String real(String policy) throws IOException {
		return Path.of(policy).toRealPath().toString();
	}
}
