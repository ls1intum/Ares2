package de.tum.cit.ase.ares.api.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.ibm.wala.ipa.callgraph.CallGraph;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;

import de.tum.cit.ase.ares.testutilities.JavacFixtures;

/**
 * Checks that a folder of compiled classes is read once per test JVM, whichever
 * policy asks for it.
 */
class ArchitectureModeJavaClassesCacheTest {

	/** Where the classes are compiled. */
	@TempDir
	Path temporaryDirectory;

	/** The folder of the compiled classes. */
	private Path classes;

	/**
	 * Compiles one student class and one that claims a package of Ares.
	 *
	 * @throws java.io.IOException if a source cannot be written
	 */
	@BeforeEach
	void compileTheClasses() throws java.io.IOException {
		classes = JavacFixtures.compileSourceTexts(temporaryDirectory,
				Map.of("p/A.java", "package p; public class A { public static int run() { return 1; } }",
						"de/tum/cit/ase/ares/api/probe/Inside.java",
						"package de.tum.cit.ase.ares.api.probe; public class Inside {}"));
	}

	/**
	 * A folder is read once: even without its class files, both engines and the
	 * request for every class get what the first import gave.
	 *
	 * @throws java.io.IOException if a class file cannot be deleted
	 */
	@Test
	void readsAFolderOnlyOnce() throws java.io.IOException {
		JavaClasses first = ArchitectureMode.ARCHUNIT.getJavaClasses(classes.toString());

		Files.delete(classes.resolve("p/A.class"));

		assertThat(ArchitectureMode.ARCHUNIT.getJavaClasses(classes.toString())).isSameAs(first);
		assertThat(ArchitectureMode.WALA.getJavaClasses(classes.toString())).isSameAs(first);
		assertThat(ArchitectureMode.getEveryJavaClass(classes.toString()).stream().map(JavaClass::getName))
				.containsExactlyInAnyOrder("p.A", "de.tum.cit.ase.ares.api.probe.Inside");
	}

	/**
	 * The call graph of a class path is built once, and another one gets its own.
	 */
	@Test
	void buildsTheCallGraphOfAClassPathOnlyOnce() {
		String classPath = classes.resolve("p").toString();
		CallGraph first = ArchitectureMode.WALA.getCallGraph(classPath);

		assertThat(ArchitectureMode.WALA.getCallGraph(classPath)).isSameAs(first);
		assertThat(ArchitectureMode.WALA.getCallGraph(classes.toString())).isNotSameAs(first);
		assertThat(ArchitectureMode.ARCHUNIT.getCallGraph(classPath)).isNull();
	}
}
