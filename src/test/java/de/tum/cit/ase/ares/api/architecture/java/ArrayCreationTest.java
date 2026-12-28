package de.tum.cit.ase.ares.api.architecture.java;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.ibm.wala.ipa.callgraph.CallGraph;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.architecture.java.archunit.JavaArchunitTestCaseCollection;
import de.tum.cit.ase.ares.api.architecture.java.wala.CustomCallgraphBuilder;
import de.tum.cit.ase.ares.api.architecture.java.wala.JavaWalaTestCaseCollection;
import de.tum.cit.ase.ares.testutilities.JavacFixtures;

/**
 * Checks that both engines let student code create an array of a class known
 * only at run time, as a generic collection does, while changing an array
 * through reflection stays refused.
 */
class ArrayCreationTest {

	/** Folder the fixtures are compiled into. */
	@TempDir
	Path temporaryDirectory;

	/**
	 * Creating an array with one or several dimensions passes ArchUnit and both
	 * passes of WALA.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void creatingAnArrayPasses() throws IOException {
		Path classFolder = compile("return new Object[] { java.lang.reflect.Array.newInstance(type, 3), "
				+ "java.lang.reflect.Array.newInstance(type, 2, 2) };");
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);
		CallGraph callGraph = callGraphOf(classFolder);
		assertThat(classes).isNotEmpty();
		assertThatCode(() -> JavaArchunitTestCaseCollection.NO_CLASS_MUST_USE_REFLECTION.check(classes))
				.doesNotThrowAnyException();
		assertThatCode(() -> JavaWalaTestCaseCollection.NO_CLASS_MUST_USE_REFLECTION.checkDirectAccesses(classes,
				Set.of(), callGraph.getClassHierarchy())).doesNotThrowAnyException();
		assertThatCode(() -> JavaWalaTestCaseCollection.NO_CLASS_MUST_USE_REFLECTION.check(callGraph))
				.doesNotThrowAnyException();
	}

	/**
	 * Changing an array through reflection is refused by ArchUnit and by both
	 * passes of WALA, also beside an accepted call.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	void changingAnArrayIsRefused() throws IOException {
		Path classFolder = compile("Object array = java.lang.reflect.Array.newInstance(type, 3); "
				+ "java.lang.reflect.Array.set(array, 0, null); return new Object[] { array };");
		JavaClasses classes = new ClassFileImporter().importPath(classFolder);
		CallGraph callGraph = callGraphOf(classFolder);
		assertThatThrownBy(() -> JavaArchunitTestCaseCollection.NO_CLASS_MUST_USE_REFLECTION.check(classes))
				.isInstanceOf(AssertionError.class).hasMessageContaining("java.lang.reflect.Array.set");
		assertThatThrownBy(
				() -> JavaWalaTestCaseCollection.NO_CLASS_MUST_USE_REFLECTION.checkDirectAccesses(classes, Set.of()))
						.isInstanceOf(AssertionError.class).hasMessageContaining("java.lang.reflect.Array.set");
		assertThatThrownBy(() -> JavaWalaTestCaseCollection.NO_CLASS_MUST_USE_REFLECTION.check(callGraph))
				.isInstanceOf(AssertionError.class).hasMessageContaining("java.lang.reflect.Array.set");
	}

	/**
	 * Builds the call graph of a compiled fixture.
	 *
	 * @param classFolder the folder holding the compiled package
	 * @return the call graph
	 */
	private static CallGraph callGraphOf(Path classFolder) {
		String classPath = classFolder.toString();
		return new CustomCallgraphBuilder(classPath).buildCallGraph(classPath);
	}

	/**
	 * Compiles a class whose only method has the given body.
	 *
	 * @param body the body, which may use the parameter {@code type}
	 * @return the folder holding the class files
	 * @throws IOException if the source cannot be written
	 */
	private Path compile(String body) throws IOException {
		return JavacFixtures.compileSourceTexts(temporaryDirectory,
				Map.of("student/array/Arrays.java",
						"package student.array; public class Arrays { public static Object[] create(Class<?> type) { "
								+ body + " } }"));
	}
}
