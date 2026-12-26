package de.tum.cit.ase.ares.api.architecture.java.archunit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

/**
 * How the classes a generated architecture test analyses are read from the
 * compiled output, and how a scope is checked against them. Some tests read
 * this repository's own output, so they run in the repository root.
 */
class JavaArchunitSupervisedClassesOutputTest {

	/**
	 * Calls a private static helper and passes on what it throws unchanged.
	 *
	 * @param name  the helper's name
	 * @param types the helper's parameter types
	 * @param args  the arguments
	 * @return the helper's result
	 * @throws Throwable whatever the helper throws
	 */
	private static Object callHelper(String name, Class<?>[] types, Object... args) throws Throwable {
		Method method = JavaArchunitSupervisedClasses.class.getDeclaredMethod(name, types);
		method.setAccessible(true);
		try {
			return method.invoke(null, args);
		} catch (InvocationTargetException thrown) {
			throw thrown.getCause();
		}
	}

	/**
	 * Builds a stand-in for a compiled class with the given name and package.
	 *
	 * @param name        the binary class name
	 * @param packageName the declared package, empty for the default package
	 * @return the class
	 */
	private static JavaClass compiledClass(String name, String packageName) {
		JavaClass javaClass = mock(JavaClass.class);
		when(javaClass.getName()).thenReturn(name);
		when(javaClass.getPackageName()).thenReturn(packageName);
		return javaClass;
	}

	/**
	 * Fails at once with a clear reason unless the tests run in the repository
	 * root, where the compiled output of this project lies.
	 */
	private static void requireRepositoryRoot() {
		assertThat(Path.of("pom.xml")).as("the tests must run in the repository root").isRegularFile();
	}

	/**
	 * A package lies in a trusted namespace when it starts with one, with or
	 * without a trailing dot; a missing, blank or ordinary package lies in none. In
	 * this repository the copied API is Ares's own.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void findsTheTrustedNamespaceOfAPackage() throws Throwable {
		Class<?>[] types = { String.class };

		assertThat(callHelper("reservedPrefixOf", types, (Object) null)).isNull();
		assertThat(callHelper("reservedPrefixOf", types, " ")).isNull();
		assertThat(callHelper("reservedPrefixOf", types, "java")).isEqualTo("java.");
		assertThat(callHelper("reservedPrefixOf", types, "java.util")).isEqualTo("java.");
		assertThat(callHelper("reservedPrefixOf", types, "java.util.")).isEqualTo("java.");
		assertThat(callHelper("reservedPrefixOf", types, "org.example")).isNull();
		assertThat(callHelper("reservedPrefixOf", types, "de.tum.cit.ase.ares.api.x"))
				.isEqualTo("de.tum.cit.ase.ares.api.");
	}

	/**
	 * A package lies in a scope when it is the scope or below it on a segment
	 * boundary.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void comparesTheScopeOnSegmentBoundaries() throws Throwable {
		Class<?>[] types = { String.class, String.class };

		assertThat(callHelper("isWithinScope", types, "a.b", "a.b")).isEqualTo(true);
		assertThat(callHelper("isWithinScope", types, "a.b.c", "a.b")).isEqualTo(true);
		assertThat(callHelper("isWithinScope", types, "a.bc", "a.b")).isEqualTo(false);
	}

	/**
	 * Package and module descriptors are recognised by their simple name, also
	 * inside a package; an ordinary class is not one.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void recognisesTheCompilationDescriptors() throws Throwable {
		Class<?>[] types = { JavaClass.class };

		assertThat(callHelper("isCompilationMetadata", types, compiledClass("p.package-info", "p"))).isEqualTo(true);
		assertThat(callHelper("isCompilationMetadata", types, compiledClass("p.module-info", "p"))).isEqualTo(true);
		assertThat(callHelper("isCompilationMetadata", types, compiledClass("p.Plain", "p"))).isEqualTo(false);
	}

	/**
	 * Of a compiled package, only its top-level classes can be supervised: not a
	 * nested class and not the package descriptor.
	 *
	 * @param directory a temporary folder
	 * @throws Throwable if the fixture cannot be compiled or the helper fails
	 */
	@Test
	void supervisesOnlyTopLevelClasses(@TempDir Path directory) throws Throwable {
		Path sources = Files.createDirectories(directory.resolve("src/p"));
		Path classes = Files.createDirectories(directory.resolve("classes"));
		Path packageInfo = Files.writeString(sources.resolve("package-info.java"), "package p;");
		Path top = Files.writeString(sources.resolve("Top.java"),
				"package p; public class Top { public static class Nested {} }");
		assertThat(ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "17", "-Xpkginfo:always",
				"-d", classes.toString(), packageInfo.toString(), top.toString())).isZero();
		JavaClasses imported = new ClassFileImporter().importPath(classes);
		assertThat(imported.contain("p.package-info")).isTrue();
		assertThat(imported.contain("p.Top$Nested")).isTrue();

		@SuppressWarnings("unchecked")
		List<JavaClass> supervisable = (List<JavaClass>) callHelper("supervisableClassesIn",
				new Class<?>[] { JavaClasses.class }, imported);

		assertThat(supervisable).extracting(JavaClass::getName).containsExactly("p.Top");
	}

	/**
	 * A derived scope is refused when a compiled class has no package, lies in a
	 * trusted namespace or lies outside the scope, each time naming the class; a
	 * class inside the scope passes.
	 */
	@Test
	void refusesACompiledClassTheDerivedScopeDoesNotCover() {
		Class<?>[] types = { List.class, String.class, Path.class };
		Path output = Path.of("out");

		assertThatThrownBy(() -> callHelper("requireScopeToCover", types, List.of(compiledClass("Loose", "")),
				"org.example", output)).isInstanceOf(SecurityException.class).hasMessageContaining("Loose")
						.hasMessageContaining("declares no package");
		assertThatThrownBy(() -> callHelper("requireScopeToCover", types,
				List.of(compiledClass("java.evil.Hidden", "java.evil")), "org.example", output))
						.isInstanceOf(SecurityException.class).hasMessageContaining("java.evil.Hidden")
						.hasMessageContaining("reserved package java.evil");
		assertThatThrownBy(() -> callHelper("requireScopeToCover", types,
				List.of(compiledClass("org.other.Escaped", "org.other")), "org.example", output))
						.isInstanceOf(SecurityException.class).hasMessageContaining("org.other.Escaped")
						.hasMessageContaining("lies outside it");
		assertThatCode(() -> callHelper("requireScopeToCover", types,
				List.of(compiledClass("org.example.sub.Inside", "org.example.sub")), "org.example", output))
						.doesNotThrowAnyException();
	}

	/**
	 * In a Maven project the compiled production output is target/classes.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void readsTheMavenOutputFolder() throws Throwable {
		requireRepositoryRoot();

		assertThat(callHelper("productionOutputRoot", new Class<?>[0]))
				.isEqualTo(Path.of("target/classes").toAbsolutePath());
	}

	/**
	 * Reading the compiled output refuses an empty scope, a pinned scope that
	 * matches nothing, and a pinned or derived scope over this repository, whose
	 * classes all lie in Ares's own trusted namespace.
	 *
	 * @throws Throwable if the helper fails unexpectedly
	 */
	@Test
	void readsTheCompiledOutputOfThisRepository() throws Throwable {
		requireRepositoryRoot();
		Class<?>[] types = { String.class, boolean.class };
		String scope = "de.tum.cit.ase.ares.api.architecture";

		for (String blank : Arrays.asList(null, "  ")) {
			assertThatThrownBy(() -> callHelper("importProduction", types, blank, false))
					.isInstanceOf(SecurityException.class).hasMessageContaining("The supervised scope is empty");
		}
		assertThatThrownBy(() -> callHelper("importProduction", types, scope, false))
				.isInstanceOf(SecurityException.class).hasMessageContaining("declares the reserved package");
		assertThatThrownBy(() -> callHelper("importProduction", types, "no.such.scope", false))
				.isInstanceOf(SecurityException.class)
				.hasMessageContaining("\"no.such.scope\" matches no compiled production class");
		assertThatThrownBy(() -> callHelper("importProduction", types, "de.tum.cit.ase.ares", true))
				.isInstanceOf(SecurityException.class).hasMessageContaining("declares the reserved package");
	}

	/**
	 * A pinned and a derived scope over this repository are both refused, and the
	 * refused scope is not kept in the cache.
	 *
	 * @throws ReflectiveOperationException if the cache cannot be cleared
	 */
	@Test
	void refusesAPinnedAndADerivedScopeOverAresOwnClasses() throws ReflectiveOperationException {
		requireRepositoryRoot();
		Field cache = JavaArchunitSupervisedClasses.class.getDeclaredField("CACHE");
		cache.setAccessible(true);
		Map<?, ?> entries = (Map<?, ?>) cache.get(null);
		entries.clear();
		String scope = "de.tum.cit.ase.ares.api.architecture";
		try {
			assertThatThrownBy(() -> JavaArchunitSupervisedClasses.pinned(scope)).isInstanceOf(SecurityException.class)
					.hasMessageContaining("declares the reserved package");
			assertThat(entries).isEmpty();
			assertThatThrownBy(() -> JavaArchunitSupervisedClasses.validated(scope))
					.isInstanceOf(SecurityException.class).hasMessageContaining("declares the reserved package");
		} finally {
			entries.clear();
		}
	}

	/**
	 * A pinned scope outside the trusted namespaces is narrowed to its own classes
	 * and then answered from the cache. Its fixture is compiled into this
	 * repository's output for the test and removed afterwards.
	 *
	 * @param directory a temporary folder for the fixture's source
	 * @throws Exception if the fixture cannot be compiled, placed or removed
	 */
	@Test
	void narrowsAPinnedScopeAndKeepsIt(@TempDir Path directory) throws Exception {
		requireRepositoryRoot();
		Path source = Files.writeString(
				Files.createDirectories(directory.resolve("pinnedfixture")).resolve("Pinned.java"),
				"package pinnedfixture; public class Pinned {}");
		Path output = Path.of("target/classes");
		assertThat(ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "17", "-d",
				output.toString(), source.toString())).isZero();
		Field cache = JavaArchunitSupervisedClasses.class.getDeclaredField("CACHE");
		cache.setAccessible(true);
		Map<?, ?> entries = (Map<?, ?>) cache.get(null);
		entries.clear();
		try {
			JavaClasses first = JavaArchunitSupervisedClasses.pinned("pinnedfixture");

			assertThat(first).extracting(JavaClass::getName).containsExactly("pinnedfixture.Pinned");
			assertThat(JavaArchunitSupervisedClasses.pinned("pinnedfixture")).isSameAs(first);
		} finally {
			entries.clear();
			Files.deleteIfExists(output.resolve("pinnedfixture/Pinned.class"));
			Files.deleteIfExists(output.resolve("pinnedfixture"));
		}
	}
}
