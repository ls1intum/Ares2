package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;
import de.tum.cit.ase.ares.testutilities.FileSystemContract;

import example.student.BaselineAdviceProbe;
import example.student.BaselineAdviceProbe.Call;

/**
 * Runs the shared file rules against the instrumentation backend, plus the
 * helpers and the random source only this backend checks in this form.
 */
class JavaInstrumentationFileSystemContractTest extends FileSystemContract {

	/**
	 * Selects the instrumentation backend.
	 *
	 * @return {@link AOPMode#INSTRUMENTATION}
	 */
	@Override
	protected AOPMode fileSystemMode() {
		return AOPMode.INSTRUMENTATION;
	}

	/**
	 * The system's random source is let through only while the JDK seeds its secure
	 * random numbers, so supervised code reading it itself is refused like any
	 * other device file.
	 *
	 * @param directory the test folder
	 */
	@Test
	void supervisedCodeMayNotReadTheRandomSource(@TempDir Path directory) {
		assumeTrue(new File("/dev/urandom").exists() && new File("/dev/zero").exists(), "no Unix device files");
		AdviceSettings.set(fileSystemMode(), "pathsAllowedToBeRead", new String[] { directory.toString() });
		assertThatThrownBy(() -> BaselineAdviceProbe.check(fileSystemMode(), "read", lengthOf("/dev/urandom")))
				.isInstanceOf(SecurityException.class).hasMessageContaining("/dev/urandom");
		assertThatThrownBy(() -> BaselineAdviceProbe.check(fileSystemMode(), "read", lengthOf("/dev/zero")))
				.isInstanceOf(SecurityException.class).hasMessageContaining("/dev/zero");
	}

	/**
	 * Describes asking a file object for its length.
	 *
	 * @param path the file
	 * @return the call
	 */
	private static Call lengthOf(String path) {
		return new Call(File.class, "length", "()", new Class<?>[0], new Object[0], new File(path));
	}

	/**
	 * Calls a hidden helper of this backend's file checks.
	 *
	 * @param name      the helper
	 * @param types     its parameter types
	 * @param arguments the arguments
	 * @param <T>       the type of the result
	 * @return the result
	 */
	private static <T> T helper(String name, Class<?>[] types, Object... arguments) {
		return AdviceSettings.call(JavaInstrumentationAdviceFileSystemToolbox.class, name, types, arguments);
	}

	/**
	 * Missing or unreadable inputs never let a native library or a folder through:
	 * no folder, no list, an unreadable name and an unreadable folder all answer
	 * no.
	 */
	@Test
	void missingOrUnreadableInputsAnswerNo() {
		Path javaHome = Path.of(System.getProperty("java.home"));
		assertThat((Boolean) helper("isBootLibraryFile", new Class<?>[] { Path.class, String.class }, null, "net"))
				.isFalse();
		assertThat((Boolean) helper("isBootLibraryFile", new Class<?>[] { Path.class, String.class }, javaHome,
				"bad\u0000name")).isFalse();
		assertThat((Path) helper("trustedBootLibraryDirectory",
				new Class<?>[] { String.class, String.class, String.class }, javaHome.toString(),
				javaHome.resolve("lib") + "\u0000", File.pathSeparator)).isNull();
		assertThat((Boolean) helper("isUnreadableAsPath", new Class<?>[] { String.class }, (Object) null)).isFalse();
		assertThat((Boolean) helper("isUnreadableAsPath", new Class<?>[] { String.class }, "bad\u0000name")).isTrue();
		assertThat((Boolean) helper("allowsEveryPath", new Class<?>[] { String[].class }, (Object) null)).isFalse();
		assertThat((Boolean) helper("allowsAllPaths", new Class<?>[] { String[].class }, (Object) null)).isFalse();
		assertThat((Boolean) helper("isDirectlyInside", new Class<?>[] { String.class, String.class }, "bad\u0000name",
				"/tmp")).isFalse();
		assertThat((Boolean) helper("isDirectlyInside", new Class<?>[] { String.class, String.class },
				"/no-such-folder-of-ares/file", "/tmp")).isFalse();
	}

	/**
	 * Without a fixed default temporary folder, no folder counts as that folder.
	 * The fixed folder is set once when the JVM starts and no reset clears it, so
	 * the test puts it back.
	 */
	@Test
	void withoutAFixedTempFolderNoFolderIsIt() {
		String frozen = AdviceSettings.read(fileSystemMode(), "frozenDefaultTempDirectory");
		try {
			AdviceSettings.set(fileSystemMode(), "frozenDefaultTempDirectory", null);
			assertThat((Boolean) helper("isFrozenDefaultTempDirectory", new Class<?>[] { Object.class },
					System.getProperty("java.io.tmpdir"))).isFalse();
		} finally {
			AdviceSettings.set(fileSystemMode(), "frozenDefaultTempDirectory", frozen);
		}
	}

	/** A random access file without a mode names no action of its own. */
	@Test
	void aRandomAccessFileWithoutModeNamesNoAction() {
		Class<?>[] types = new Class<?>[] { Object[].class };
		assertThat((String) helper("getRandomAccessFileModeAction", types, (Object) null)).isNull();
		assertThat((String) helper("getRandomAccessFileModeAction", types, (Object) new Object[] { "f" })).isNull();
		assertThat((String) helper("getRandomAccessFileModeAction", types, (Object) new Object[] { "f", 1 })).isNull();
	}

	/** A check of one argument's role without any argument checks nothing. */
	@Test
	void aRoleCheckWithoutArgumentsChecksNothing() {
		AdviceSettings.set(fileSystemMode(), "pathsAllowedToBeRead", new String[0]);
		assertThatCode(() -> helper("checkSinglePathRole",
				new Class<?>[] { String.class, String.class, Object[].class, boolean.class, String.class, String.class,
						String.class },
				"read", "pathsAllowedToBeRead", new Object[0], false, "m", null, "s")).doesNotThrowAnyException();
	}

	/**
	 * Without a home folder there is no local Maven repository to trust, unless one
	 * is named directly. The helper reads both settings each time it is called; the
	 * backend keeps what it found when its class was loaded.
	 */
	@Test
	void withoutAHomeFolderNoRepositoryIsTrusted() {
		String home = System.getProperty("user.home");
		String repository = System.getProperty("maven.repo.local");
		try {
			System.clearProperty("maven.repo.local");
			System.clearProperty("user.home");
			assertThat((String) helper("resolveTrustedMavenRepository", new Class<?>[0])).isNull();
			System.setProperty("maven.repo.local", "/somewhere/repository");
			assertThat((String) helper("resolveTrustedMavenRepository", new Class<?>[0]))
					.isEqualTo("/somewhere/repository");
		} finally {
			System.setProperty("user.home", home);
			if (repository == null) {
				System.clearProperty("maven.repo.local");
			} else {
				System.setProperty("maven.repo.local", repository);
			}
		}
	}
}
