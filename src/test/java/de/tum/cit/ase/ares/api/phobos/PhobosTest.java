package de.tum.cit.ase.ares.api.phobos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.fileSystem.java.JavaFileSystemExtractor;
import de.tum.cit.ase.ares.api.aop.java.javaAOPModeData.JavaFileLoader;
import de.tum.cit.ase.ares.api.aop.networkSystem.java.JavaNetworkSystemExtractor;
import de.tum.cit.ase.ares.api.aop.resourceLimits.java.JavaResourceLimitsExtractor;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.phobos.java.JavaPhobosTestCaseSupported;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceLimitsPermission;
import de.tum.cit.ase.ares.api.util.FileTools;
import de.tum.cit.ase.ares.testutilities.FixedFileLoader;

/**
 * Checks the helper that prepares the files for the special examination room:
 * which files it copies, where they go, and what happens when its lists cannot
 * be read. Also checks the builder and the getters of a single room setting.
 */
class PhobosTest {

	/** The one line each copy list answers with: source, a flag, and target. */
	private static final List<List<String>> ENTRIES = List
			.of(List.of("templates/phobos/PhobosCopyTool.sh", "0", "phobos/PhobosCopyTool.sh"));

	/** The name the builder gives for missing permissions. */
	private static final String NOT_NULL = "resourceAccessSupplier";

	/** The list reader in use before the test, put back afterwards. */
	private JavaFileLoader previous;

	/** Remembers the list reader in use before the test. */
	@BeforeEach
	void rememberLoader() {
		previous = FixedFileLoader.currentLoaderOf(Phobos.class);
	}

	/** Puts the list reader back that was in use before the test. */
	@AfterEach
	void restoreLoader() {
		Phobos.setFileLoader(previous);
	}

	/**
	 * Nobody may create an instance of this helper, not even by reflection.
	 *
	 * @throws ReflectiveOperationException if the helper has no hidden constructor
	 */
	@Test
	void refusesToBeInstantiated() throws ReflectiveOperationException {
		Constructor<Phobos> constructor = Phobos.class.getDeclaredConstructor();
		constructor.setAccessible(true);
		assertThatThrownBy(constructor::newInstance).isInstanceOf(InvocationTargetException.class).cause()
				.isInstanceOf(SecurityException.class).hasMessageContaining("Phobos");
	}

	/**
	 * The real copy list names files that Ares ships, so the copy can find them.
	 */
	@Test
	void theShippedCopyListNamesExistingFiles() {
		List<Path> files = Phobos.filesToCopy();
		assertThat(files).isNotEmpty().allSatisfy(file -> assertThat(file).exists());
	}

	/** Each source and target path is resolved from the copy list. */
	@Test
	void resolvesSourcesAndTargetsFromTheCopyList() {
		Phobos.setFileLoader(FixedFileLoader.answering(ENTRIES));
		Path target = Path.of("exercise");
		assertThat(Phobos.filesToCopy())
				.containsExactly(FileTools.resolveFileOnSourceDirectory("templates", "phobos", "PhobosCopyTool.sh"));
		assertThat(Phobos.targetsToCopyTo(target))
				.containsExactly(target.resolve("phobos").resolve("PhobosCopyTool.sh"));
	}

	/** A copy list that cannot be read stops the copy with a security error. */
	@Test
	void anUnreadableCopyListStopsTheCopy() {
		Phobos.setFileLoader(FixedFileLoader.failing());
		assertThatThrownBy(Phobos::getCopyConfigurationEntries).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.phobos.copy.configuration.load.failed")).cause()
				.isInstanceOf(IOException.class);
	}

	/** An edit list that cannot be read stops the copy with a security error. */
	@Test
	void anUnreadableEditListStopsTheCopy() {
		Phobos.setFileLoader(FixedFileLoader.failing());
		assertThatThrownBy(Phobos::getEditConfigurationEntries).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.phobos.edit.configuration.load.failed")).cause()
				.isInstanceOf(IOException.class);
	}

	/** The values put into a copied file are the package name, once. */
	@Test
	void fillsInThePackageNameOnce() {
		assertThat(Phobos.fileValue("de.example")).containsExactly("de.example");
		assertThat(Phobos.fileValues("de.example")).singleElement()
				.satisfies(values -> assertThat(values).containsExactly("de.example"));
	}

	/**
	 * The getters hand out extractors that read the permissions the case was built
	 * with.
	 */
	@Test
	void theGettersReadTheGivenPermissions() {
		Supplier<List<?>> files = () -> List.of(new FilePermission("/tmp/data", true, false, false, false, false));
		JavaPhobosTestCase fileCase = new JavaPhobosTestCase(JavaPhobosTestCaseSupported.FILESYSTEM_INTERACTION, files);
		assertThat(fileCase.getPhobosTestCaseSupported()).isEqualTo(JavaPhobosTestCaseSupported.FILESYSTEM_INTERACTION);
		assertThat(((JavaFileSystemExtractor) fileCase.getFileSystemExtractor()).getPermittedFilePaths("read"))
				.containsExactly("/tmp/data");
		assertThat(fileCase.getResourceAccessSupplier()).isSameAs(files);
		Supplier<List<?>> hosts = () -> List.of(new NetworkPermission("example.org", 443, true, false, false));
		JavaPhobosTestCase hostCase = new JavaPhobosTestCase(JavaPhobosTestCaseSupported.NETWORK_CONNECTION, hosts);
		assertThat(((JavaNetworkSystemExtractor) hostCase.getNetworkConnectionExtractor())
				.getPermittedNetworkHosts("connect")).containsExactly("example.org");
		Supplier<List<?>> limits = () -> List.of(new ResourceLimitsPermission(1500));
		JavaPhobosTestCase limitCase = new JavaPhobosTestCase(JavaPhobosTestCaseSupported.TIMEOUT, limits);
		assertThat(((JavaResourceLimitsExtractor) limitCase.getResourceLimitsExtractor()).collectResourceLimits())
				.containsEntry("timeout", 1500L);
	}

	/** The builder refuses to build without a kind of case. */
	@Test
	void theBuilderNeedsAKind() {
		JavaPhobosTestCase.Builder builder = JavaPhobosTestCase.builder().resourceAccessSupplier(List::of);
		assertThatThrownBy(builder::build).isInstanceOf(SecurityException.class)
				.hasMessageContaining("javaPhobosTestCaseSupported");
		assertThatThrownBy(() -> builder.javaPhobosTestCaseSupported(null)).isInstanceOf(SecurityException.class)
				.hasMessageContaining("javaPhobosTestCaseSupported");
	}

	/** The builder refuses to build without the permissions. */
	@Test
	void theBuilderNeedsThePermissions() {
		JavaPhobosTestCase.Builder builder = JavaPhobosTestCase.builder()
				.javaPhobosTestCaseSupported(JavaPhobosTestCaseSupported.TIMEOUT);
		assertThatThrownBy(builder::build).isInstanceOf(SecurityException.class).hasMessageContaining(NOT_NULL);
		assertThatThrownBy(() -> builder.resourceAccessSupplier(null)).isInstanceOf(SecurityException.class)
				.hasMessageContaining(NOT_NULL);
	}
}
