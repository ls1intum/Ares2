package de.tum.cit.ase.ares.api.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.tngtech.archunit.core.domain.JavaClasses;

class ArchitectureModeJavaClassesCacheTest {

	@TempDir
	Path temporaryDirectory;

	@Test
	void reusesOnlyUnchangedArchitectureInputs() throws Exception {
		Path classFile = temporaryDirectory.resolve("Fixture.class");
		copyClassFile(ArchitectureMode.class, classFile);

		JavaClasses firstImport = ArchitectureMode.ARCHUNIT.getJavaClasses(temporaryDirectory.toString());
		JavaClasses cachedImport = ArchitectureMode.ARCHUNIT.getJavaClasses(temporaryDirectory.toString());
		assertThat(cachedImport).isSameAs(firstImport);

		copyClassFile(ArchitectureTestCase.class, classFile);
		JavaClasses refreshedImport = ArchitectureMode.ARCHUNIT.getJavaClasses(temporaryDirectory.toString());
		assertThat(refreshedImport).isNotSameAs(firstImport);
		assertThat(ArchitectureMode.ARCHUNIT.getJavaClasses(temporaryDirectory.toString())).isSameAs(refreshedImport);
	}

	private static void copyClassFile(Class<?> sourceClass, Path target) throws IOException {
		String resourceName = "/" + sourceClass.getName().replace('.', '/') + ".class";
		try (InputStream classBytes = sourceClass.getResourceAsStream(resourceName)) {
			assertThat(classBytes).as("compiled fixture %s", resourceName).isNotNull();
			Files.copy(classBytes, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		}
	}

	/**
	 * A jar inside the analysed folder counts towards the folder's fingerprint, so
	 * replacing it makes the next request import the folder again.
	 *
	 * @throws IOException if the jar cannot be written
	 */
	@Test
	void readsTheFolderAgainWhenAJarInsideItChanges() throws IOException {
		Path folder = Files.createDirectory(temporaryDirectory.resolve("withJar"));
		Path jar = folder.resolve("library.jar");
		writeEmptyJar(jar, "first");
		JavaClasses firstImport = ArchitectureMode.ARCHUNIT.getJavaClasses(folder.toString());

		writeEmptyJar(jar, "second");

		assertThat(ArchitectureMode.ARCHUNIT.getJavaClasses(folder.toString())).isNotSameAs(firstImport);
	}

	/**
	 * Writes a jar that holds only a manifest with the given version.
	 *
	 * @param jar     the jar to write
	 * @param version the version the manifest names
	 * @throws IOException if the jar cannot be written
	 */
	private static void writeEmptyJar(Path jar, String version) throws IOException {
		java.util.jar.Manifest manifest = new java.util.jar.Manifest();
		manifest.getMainAttributes().put(java.util.jar.Attributes.Name.MANIFEST_VERSION, "1.0");
		manifest.getMainAttributes().put(java.util.jar.Attributes.Name.IMPLEMENTATION_VERSION, version);
		try (java.util.jar.JarOutputStream output = new java.util.jar.JarOutputStream(Files.newOutputStream(jar),
				manifest)) {
			output.flush();
		}
	}
}
