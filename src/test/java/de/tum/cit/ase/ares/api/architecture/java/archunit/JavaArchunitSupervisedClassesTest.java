package de.tum.cit.ase.ares.api.architecture.java.archunit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.architecture.java.wala.WalaPathClassification;

/**
 * Whether an import permission reaches into a trusted namespace below it.
 * <p>
 * A permission covers the packages below it, so {@code de.tum.cit.ase} would
 * cover Ares' own API. {@code isReservedBelow} is the question the import rule
 * asks to keep such a permission out of every trusted namespace it does not
 * name, including the API Ares copies into a supervised project.
 */
class JavaArchunitSupervisedClassesTest {

	/**
	 * A package above a trusted namespace does not reach into it.
	 */
	@Test
	@DisplayName("Keeps a permission above a trusted namespace out of it")
	void keepsAPermissionAboveATrustedNamespaceOutOfIt() {
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("de.tum.cit.ase", "de.tum.cit.ase.ares.api.policy"))
				.isTrue();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("de", "de.tum.cit.ase.ares.api")).isTrue();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("com", "com.sun.net.httpserver")).isTrue();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("com.github", "com.github.javaparser.ast")).isTrue();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("org", "org.aspectj.lang")).isTrue();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("org", "org.junit.jupiter.api")).isTrue();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("net", "net.bytebuddy")).isTrue();
	}

	/**
	 * The rest of what lies below such a package stays covered.
	 */
	@Test
	@DisplayName("Leaves the ordinary packages below an ancestor covered")
	void leavesTheOrdinaryPackagesBelowAnAncestorCovered() {
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("de.tum.cit.ase", "de.tum.cit.ase")).isFalse();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("de.tum.cit.ase", "de.tum.cit.ase.exercise"))
				.isFalse();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("de.tum.cit.ase", "de.tum.cit.ase.ares.integration"))
				.isFalse();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("org", "org.example.xyz")).isFalse();
	}

	/**
	 * A permission naming the trusted namespace, or something inside it, reaches
	 * it.
	 */
	@Test
	@DisplayName("Lets a permission that names the trusted namespace reach it")
	void letsAPermissionThatNamesTheTrustedNamespaceReachIt() {
		assertThat(
				JavaArchunitSupervisedClasses.isReservedBelow("de.tum.cit.ase.ares.api", "de.tum.cit.ase.ares.api.io"))
						.isFalse();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("de.tum.cit.ase.ares.api.policy",
				"de.tum.cit.ase.ares.api.policy.policySubComponents")).isFalse();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("java", "java.util")).isFalse();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("org.aspectj", "org.aspectj.lang")).isFalse();
	}

	/**
	 * Prefixes are compared on segment boundaries rather than on text.
	 */
	@Test
	@DisplayName("Compares on segment boundaries rather than on text")
	void comparesOnSegmentBoundariesRatherThanOnText() {
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("de.tum.cit", "de.tum.citadel.ares.api")).isFalse();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("ja", "javax.crypto")).isFalse();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("com", "com.sunny")).isFalse();
	}

	/**
	 * The API copied into a supervised project is a trusted namespace too, and an
	 * explicit permission for it reaches it.
	 */
	@Test
	@DisplayName("Treats the copied API as a trusted namespace")
	void treatsTheCopiedApiAsATrustedNamespace() {
		String copiedApiPrefix = "org.example.ares.api.";
		assertThat(
				JavaArchunitSupervisedClasses.isReservedBelow("org.example", "org.example.ares.api.x", copiedApiPrefix))
						.isTrue();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("de.tum.cit.ase", "de.tum.cit.ase.ares.api.policy",
				copiedApiPrefix)).isTrue();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("org.example.ares.api", "org.example.ares.api.x",
				copiedApiPrefix)).isFalse();
		assertThat(
				JavaArchunitSupervisedClasses.isReservedBelow("org.example", "org.example.exercise", copiedApiPrefix))
						.isFalse();
	}

	/**
	 * The copied class cannot import the canonical list, so this holds the two in
	 * step: a drift would let one layer reserve a namespace the other still trusts,
	 * which is the shadowing hole the list exists to close.
	 */
	@Test
	@DisplayName("Keeps the reserved list identical to the canonical WalaPathClassification list")
	void keepsTheReservedListIdenticalToTheCanonicalList() throws Exception {
		assertThat(reservedPrefixes()).isEqualTo(WalaPathClassification.RESERVED_PACKAGE_PREFIXES);
	}

	/**
	 * Reads the copied class' private reserved-prefix list by reflection, so the
	 * parity check can compare it without widening the production field's access.
	 */
	@SuppressWarnings("unchecked")
	private static List<String> reservedPrefixes() throws Exception {
		Field field = JavaArchunitSupervisedClasses.class.getDeclaredField("RESERVED_PREFIXES");
		field.setAccessible(true);
		return (List<String>) field.get(null);
	}

	/**
	 * A trusted namespace nested inside another stays closed to a permission that
	 * names only the outer one.
	 */
	@Test
	@DisplayName("Keeps a nested trusted namespace closed to the outer one")
	void keepsANestedTrustedNamespaceClosedToTheOuterOne() {
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("org.aspectj", "org.aspectj.exercise.ares.api.x",
				"org.aspectj.exercise.ares.api.")).isTrue();
		assertThat(JavaArchunitSupervisedClasses.isReservedBelow("org.aspectj", "org.aspectj.lang",
				"org.aspectj.exercise.ares.api.")).isFalse();
	}

	/**
	 * Checks that a malformed compiled package name is refused with a
	 * SecurityException, while a valid one passes.
	 */
	@Test
	@DisplayName("Refuses a compiled package name that is not a valid Java package")
	void refusesAMalformedCompiledPackageName() throws Exception {
		JavaClass anyClass = new ClassFileImporter().importClass(JavaArchunitSupervisedClassesTest.class);
		Method method = JavaArchunitSupervisedClasses.class.getDeclaredMethod("requireDeclarablePackage",
				JavaClass.class, String.class);
		method.setAccessible(true);
		assertThatThrownBy(() -> method.invoke(null, anyClass, "com..bad")).hasCauseInstanceOf(SecurityException.class);
		assertThatCode(() -> method.invoke(null, anyClass, "com.good")).doesNotThrowAnyException();
	}
	// ----------------------------------------------------------------
	// Reading the compiled output and checking the scope against it
	// ----------------------------------------------------------------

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
		} catch (java.lang.reflect.InvocationTargetException thrown) {
			throw thrown.getCause();
		}
	}

	/**
	 * Builds a compiled class with the given name and package.
	 *
	 * @param name        the binary class name
	 * @param packageName the declared package, empty for the default package
	 * @return the class
	 */
	private static JavaClass compiledClass(String name, String packageName) {
		JavaClass javaClass = org.mockito.Mockito.mock(JavaClass.class);
		org.mockito.Mockito.when(javaClass.getName()).thenReturn(name);
		org.mockito.Mockito.when(javaClass.getPackageName()).thenReturn(packageName);
		return javaClass;
	}

	/**
	 * Fails at once with a clear reason unless the tests run in the repository
	 * root, where the compiled output of this project lies.
	 */
	private static void requireRepositoryRoot() {
		assertThat(java.nio.file.Path.of("pom.xml")).as("the tests must run in the repository root").isRegularFile();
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
	void supervisesOnlyTopLevelClasses(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory)
			throws Throwable {
		java.nio.file.Path sources = java.nio.file.Files.createDirectories(directory.resolve("src/p"));
		java.nio.file.Path classes = java.nio.file.Files.createDirectories(directory.resolve("classes"));
		java.nio.file.Path packageInfo = java.nio.file.Files.writeString(sources.resolve("package-info.java"),
				"package p;");
		java.nio.file.Path top = java.nio.file.Files.writeString(sources.resolve("Top.java"),
				"package p; public class Top { public static class Nested {} }");
		assertThat(javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null, "--release", "17",
				"-Xpkginfo:always", "-d", classes.toString(), packageInfo.toString(), top.toString())).isZero();
		com.tngtech.archunit.core.domain.JavaClasses imported = new ClassFileImporter().importPath(classes);
		assertThat(imported.contain("p.package-info")).isTrue();

		@SuppressWarnings("unchecked")
		List<JavaClass> supervisable = (List<JavaClass>) callHelper("supervisableClassesIn",
				new Class<?>[] { com.tngtech.archunit.core.domain.JavaClasses.class }, imported);

		assertThat(supervisable).extracting(JavaClass::getName).containsExactly("p.Top");
	}

	/**
	 * A derived scope is refused when a compiled class has no package, lies in a
	 * trusted namespace or lies outside the scope, each time naming the class; a
	 * class inside the scope passes.
	 */
	@Test
	void refusesACompiledClassTheDerivedScopeDoesNotCover() {
		Class<?>[] types = { List.class, String.class, java.nio.file.Path.class };
		java.nio.file.Path output = java.nio.file.Path.of("out");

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
				.isEqualTo(java.nio.file.Path.of("target/classes").toAbsolutePath());
	}

	/**
	 * Reading the compiled output refuses an empty scope, narrows a pinned scope to
	 * the classes within it, refuses a pinned scope that matches nothing, and
	 * refuses a derived scope over this repository, whose classes all lie in Ares's
	 * own trusted namespace.
	 *
	 * @throws Throwable if the helper fails unexpectedly
	 */
	@Test
	void readsTheCompiledOutputOfThisRepository() throws Throwable {
		requireRepositoryRoot();
		Class<?>[] types = { String.class, boolean.class };
		String scope = "de.tum.cit.ase.ares.api.architecture";

		for (String blank : java.util.Arrays.asList(null, "  ")) {
			assertThatThrownBy(() -> callHelper("importProduction", types, blank, false))
					.isInstanceOf(SecurityException.class).hasMessageContaining("The supervised scope is empty");
		}
		com.tngtech.archunit.core.domain.JavaClasses pinned = (com.tngtech.archunit.core.domain.JavaClasses) callHelper(
				"importProduction", types, scope, false);
		assertThat(pinned).isNotEmpty()
				.allSatisfy(javaClass -> assertThat(
						javaClass.getPackageName().equals(scope) || javaClass.getPackageName().startsWith(scope + "."))
								.isTrue());
		assertThatThrownBy(() -> callHelper("importProduction", types, "no.such.scope", false))
				.isInstanceOf(SecurityException.class)
				.hasMessageContaining("\"no.such.scope\" matches no compiled production class");
		assertThatThrownBy(() -> callHelper("importProduction", types, "de.tum.cit.ase.ares", true))
				.isInstanceOf(SecurityException.class).hasMessageContaining("declares the reserved package");
	}

	/**
	 * A pinned scope is read once and then answered from the cache; a derived scope
	 * over this repository is refused.
	 *
	 * @throws ReflectiveOperationException if the cache cannot be cleared
	 */
	@Test
	void keepsAPinnedScopeAndRefusesADerivedOne() throws ReflectiveOperationException {
		requireRepositoryRoot();
		Field cache = JavaArchunitSupervisedClasses.class.getDeclaredField("CACHE");
		cache.setAccessible(true);
		((java.util.Map<?, ?>) cache.get(null)).clear();
		String scope = "de.tum.cit.ase.ares.api.architecture";

		com.tngtech.archunit.core.domain.JavaClasses first = JavaArchunitSupervisedClasses.pinned(scope);

		assertThat(first).isNotEmpty();
		assertThat(JavaArchunitSupervisedClasses.pinned(scope)).isSameAs(first);
		assertThatThrownBy(() -> JavaArchunitSupervisedClasses.validated(scope)).isInstanceOf(SecurityException.class)
				.hasMessageContaining("declares the reserved package");
	}
}
