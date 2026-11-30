package de.tum.cit.ase.ares.api.securitytest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks that a compiled submission carrying a settings file a test library
 * reads is found, that ordinary resources are not, and that Ares's own build
 * output is not mistaken for a submission.
 */
class FrameworkConfigurationGuardTest {

	/**
	 * The output folder each case fills.
	 */
	@TempDir
	Path output;

	/**
	 * Each settings file at the top of an output is found.
	 *
	 * @param name the settings file
	 * @throws IOException if the file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "archunit.properties", "junit-platform.properties", "logback.xml", "logback-test.xml",
			"logback.groovy", "archunit_ignore_patterns.txt", "logback.scmo", "logback-test.scmo",
			"jacoco-agent.properties" })
	void findsASettingsFile(String name) throws IOException {
		Files.writeString(output.resolve(name), "x");
		assertThat(FrameworkConfigurationGuard.firstSettingsFileIn(output)).contains(output.resolve(name));
	}

	/**
	 * Any service file is found, whichever service it names.
	 *
	 * @param service the service the file names
	 * @throws IOException if the file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "org.junit.platform.launcher.TestExecutionListener",
			"com.tngtech.archunit.lang.extension.ArchUnitExtension", "java.nio.file.spi.FileSystemProvider" })
	void findsAServiceFile(String service) throws IOException {
		Path services = Files.createDirectories(output.resolve("META-INF/services"));
		Files.writeString(services.resolve(service), "org.example.Evil");
		assertThat(FrameworkConfigurationGuard.firstSettingsFileIn(output)).contains(services.resolve(service));
	}

	/**
	 * A Mockito plugin file is found.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void findsAMockitoPluginFile() throws IOException {
		Path plugins = Files.createDirectories(output.resolve("mockito-extensions"));
		Files.writeString(plugins.resolve("org.mockito.plugins.MockMaker"), "org.example.Evil");
		assertThat(FrameworkConfigurationGuard.firstSettingsFileIn(output))
				.contains(plugins.resolve("org.mockito.plugins.MockMaker"));
	}

	/**
	 * A module descriptor at the top or below a versioned folder is found.
	 *
	 * @param location where the descriptor lies
	 * @throws IOException if the file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "module-info.class", "META-INF/versions/17/module-info.class" })
	void findsAModuleDescriptor(String location) throws IOException {
		Path descriptor = output.resolve(location);
		Files.createDirectories(descriptor.getParent());
		Files.writeString(descriptor, "x");
		assertThat(FrameworkConfigurationGuard.firstSettingsFileIn(output)).contains(descriptor);
	}

	/**
	 * A file standing where the service folder belongs is found too.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void findsAFileInPlaceOfTheServiceFolder() throws IOException {
		Files.createDirectories(output.resolve("META-INF"));
		Files.writeString(output.resolve("META-INF/services"), "x");
		assertThat(FrameworkConfigurationGuard.firstSettingsFileIn(output))
				.contains(output.resolve("META-INF/services"));
	}

	/**
	 * Ordinary entries below the versioned folder are left alone: a class of a
	 * later Java version, a plain file and a version folder without a descriptor.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void leavesOrdinaryEntriesBelowTheVersionedFolderAlone() throws IOException {
		Path versions = Files.createDirectories(output.resolve("META-INF/versions"));
		Files.createDirectories(versions.resolve("17/org/example"));
		Files.writeString(versions.resolve("17/org/example/Foo.class"), "x");
		Files.writeString(versions.resolve("README"), "x");
		Files.createDirectories(versions.resolve("21"));
		assertThat(FrameworkConfigurationGuard.firstSettingsFileIn(output)).isEmpty();
	}

	/**
	 * A plain file standing where the versioned folder belongs holds no descriptor
	 * and is left alone.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void leavesAFileInPlaceOfTheVersionedFolderAlone() throws IOException {
		Files.createDirectories(output.resolve("META-INF"));
		Files.writeString(output.resolve("META-INF/versions"), "x");
		assertThat(FrameworkConfigurationGuard.firstSettingsFileIn(output)).isEmpty();
	}

	/**
	 * An output whose entries cannot be inspected counts as carrying a settings
	 * file, so an unreadable output is refused rather than passed.
	 *
	 * @throws IOException if the permissions cannot be changed
	 */
	@Test
	void refusesAnOutputItCannotInspect() throws IOException {
		Assumptions.assumeTrue(output.getFileSystem().supportedFileAttributeViews().contains("posix"));
		Set<PosixFilePermission> before = Files.getPosixFilePermissions(output);
		Files.setPosixFilePermissions(output, PosixFilePermissions.fromString("r--------"));
		try {
			Assumptions.assumeFalse(Files.exists(output.resolve("probe"), LinkOption.NOFOLLOW_LINKS)
					|| Files.notExists(output.resolve("probe"), LinkOption.NOFOLLOW_LINKS));
			assertThat(FrameworkConfigurationGuard.firstSettingsFileIn(output)).isPresent();
		} finally {
			Files.setPosixFilePermissions(output, before);
		}
	}

	/**
	 * A link standing where the versioned folder belongs is refused, whatever it
	 * points to, since a module descriptor could lie behind it.
	 *
	 * @param target the folder the link points to
	 * @throws IOException if the link cannot be made
	 */
	@Test
	void refusesALinkInPlaceOfTheVersionedFolder(@TempDir Path target) throws IOException {
		Files.createDirectories(target.resolve("17"));
		Files.writeString(target.resolve("17/module-info.class"), "x");
		Path versions = output.resolve("META-INF/versions");
		Files.createDirectories(versions.getParent());
		createLinkOrSkip(versions, target);
		assertThat(FrameworkConfigurationGuard.firstSettingsFileIn(output)).contains(versions);
	}

	/**
	 * A link standing for one version folder is refused too.
	 *
	 * @param target the folder the link points to
	 * @throws IOException if the link cannot be made
	 */
	@Test
	void refusesALinkInPlaceOfAVersionFolder(@TempDir Path target) throws IOException {
		Files.writeString(target.resolve("module-info.class"), "x");
		Path version = output.resolve("META-INF/versions/17");
		Files.createDirectories(version.getParent());
		createLinkOrSkip(version, target);
		assertThat(FrameworkConfigurationGuard.firstSettingsFileIn(output)).contains(version);
	}

	/**
	 * A project without compiled output, or without resources, has nothing to
	 * refuse, while a settings file in an output of the given folder is refused.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void passesAMissingOutputAndRefusesOneInTheGivenFolder() throws IOException {
		assertThatCode(() -> FrameworkConfigurationGuard.requireNoneIn(output)).doesNotThrowAnyException();
		Path resources = Files.createDirectories(output.resolve("build/resources/main"));
		Files.writeString(resources.resolve("logback.xml"), "x");
		assertThatThrownBy(() -> FrameworkConfigurationGuard.requireNoneIn(output))
				.isInstanceOf(SecurityException.class).hasMessageContaining("logback.xml");
	}

	/**
	 * An output folder below a folder that may not be searched cannot be inspected
	 * and is refused rather than skipped.
	 *
	 * @throws IOException if a folder or its permissions cannot be changed
	 */
	@Test
	void refusesAnOutputBelowAFolderItCannotSearch() throws IOException {
		Assumptions.assumeTrue(output.getFileSystem().supportedFileAttributeViews().contains("posix"));
		Path target = Files.createDirectories(output.resolve("target/classes")).getParent();
		Set<PosixFilePermission> before = Files.getPosixFilePermissions(target);
		Files.setPosixFilePermissions(target, PosixFilePermissions.fromString("r--------"));
		try {
			Assumptions.assumeFalse(Files.exists(target.resolve("classes"), LinkOption.NOFOLLOW_LINKS)
					|| Files.notExists(target.resolve("classes"), LinkOption.NOFOLLOW_LINKS));
			assertThatThrownBy(() -> FrameworkConfigurationGuard.requireNoneIn(output))
					.isInstanceOf(SecurityException.class).hasMessage(uninspectable(target.resolve("classes")));
		} finally {
			Files.setPosixFilePermissions(target, before);
		}
	}

	/**
	 * A plain file standing where an output folder belongs is refused.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void refusesAFileInPlaceOfAnOutputFolder() throws IOException {
		Files.createDirectories(output.resolve("target"));
		Files.writeString(output.resolve("target/classes"), "x");
		assertThatThrownBy(() -> FrameworkConfigurationGuard.requireNoneIn(output))
				.isInstanceOf(SecurityException.class).hasMessage(uninspectable(output.resolve("target/classes")));
	}

	/**
	 * A plain file named like the folder an output lies in, such as a file called
	 * build, leaves no output to inspect, so the run is not refused. The Java 17
	 * runtime reports the path below it as an inspection failure, Java 25 as
	 * missing.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void passesAPlainFileWhereAnOutputsFolderBelongs() throws IOException {
		Files.writeString(output.resolve("build"), "x");
		Files.writeString(output.resolve("target"), "x");
		assertThatCode(() -> FrameworkConfigurationGuard.requireNoneIn(output)).doesNotThrowAnyException();
	}

	/**
	 * Builds the refusal for an output folder that cannot be inspected.
	 *
	 * @param folder the output folder
	 * @return the message
	 */
	private static String uninspectable(Path folder) {
		return Messages.localized("security.framework.configuration.uninspectable",
				folder.toAbsolutePath().normalize().toString());
	}

	/**
	 * A link standing for an output folder is followed, so what lies behind it is
	 * checked: a settings file there is refused, ordinary resources pass.
	 *
	 * @param target the folder the link points to
	 * @throws IOException if a file or the link cannot be made
	 */
	@Test
	void followsALinkedOutputFolder(@TempDir Path target) throws IOException {
		Files.writeString(target.resolve("allowed.txt"), "x");
		Files.createDirectories(output.resolve("target"));
		createLinkOrSkip(output.resolve("target/classes"), target);
		assertThatCode(() -> FrameworkConfigurationGuard.requireNoneIn(output)).doesNotThrowAnyException();
		Files.writeString(target.resolve("logback.xml"), "x");
		assertThatThrownBy(() -> FrameworkConfigurationGuard.requireNoneIn(output))
				.isInstanceOf(SecurityException.class).hasMessageContaining("logback.xml");
	}

	/**
	 * An ordinary resource named META-INF is a plain file, so nothing can lie below
	 * it and it is left alone. Only the Java 17 runtime reports the paths below it
	 * as inspection failures, so only there does this test tell the cases apart.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void leavesAPlainFileNamedMetaInfAlone() throws IOException {
		Files.writeString(output.resolve("META-INF"), "x");
		assertThat(FrameworkConfigurationGuard.firstSettingsFileIn(output)).isEmpty();
	}

	/**
	 * Makes a symbolic link, or skips the test where the platform refuses one. A
	 * missing folder, an existing entry or a denied access still fails the test.
	 *
	 * @param link   the link to make
	 * @param target what it points to
	 * @throws IOException if making the link fails for another reason
	 */
	private static void createLinkOrSkip(Path link, Path target) throws IOException {
		try {
			Files.createSymbolicLink(link, target);
		} catch (NoSuchFileException | FileAlreadyExistsException | AccessDeniedException setupFailure) {
			throw setupFailure;
		} catch (UnsupportedOperationException | FileSystemException refused) {
			Assumptions.abort("symbolic links are not available: " + refused.getMessage());
		}
	}

	/**
	 * Ordinary resources, a settings file below the top and other files in META-INF
	 * are left alone.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void leavesOrdinaryResourcesAlone() throws IOException {
		Files.writeString(output.resolve("allowed.txt"), "x");
		Files.createDirectories(output.resolve("data"));
		Files.writeString(output.resolve("data/archunit.properties"), "x");
		Files.createDirectories(output.resolve("META-INF"));
		Files.writeString(output.resolve("META-INF/MANIFEST.MF"), "x");
		Files.writeString(output.resolve("META-INF/other.txt"), "x");
		Files.writeString(output.resolve("module-info.txt"), "x");
		Files.createDirectories(output.resolve("org/example"));
		Files.writeString(output.resolve("org/example/module-info.class"), "x");
		assertThat(FrameworkConfigurationGuard.firstSettingsFileIn(output)).isEmpty();
	}

	/**
	 * Ares's own output carries archunit.properties and logback.xml, and the check
	 * still passes because that output is where Ares was loaded from.
	 */
	@Test
	void passesForAresItself() {
		assertThat(Path.of("target/classes/archunit.properties")).exists();
		assertThatCode(FrameworkConfigurationGuard::requireNone).doesNotThrowAnyException();
	}
}
