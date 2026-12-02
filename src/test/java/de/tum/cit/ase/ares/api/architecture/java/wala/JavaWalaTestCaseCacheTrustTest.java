package de.tum.cit.ase.ares.api.architecture.java.wala;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks when the static analysis trusts a folder for its saved verdicts: only
 * a real folder that belongs to the current user and that nobody else may read
 * or change, so nobody else can plant a passing verdict there.
 */
class JavaWalaTestCaseCacheTrustTest {

	/** The system property that names the user. */
	private static final String USER = "user.name";

	/** The system property that names the folder for temporary files. */
	private static final String TEMPORARY = "java.io.tmpdir";

	/** A folder of its own for each test. */
	@TempDir
	Path folder;

	/**
	 * Starts the class under test before any test changes the user name or the
	 * folder for temporary files, so its cache folder, secret and paths, which it
	 * fixes once when it starts, are those of the real environment.
	 *
	 * @throws ClassNotFoundException if the class cannot be found
	 */
	@BeforeAll
	static void startTheClassUnderTheRealEnvironment() throws ClassNotFoundException {
		Class.forName(JavaWalaTestCase.class.getName(), true, JavaWalaTestCase.class.getClassLoader());
	}

	/**
	 * Skips the tests on a file system without owner and permission bits, where the
	 * analysis relies on the access rules of the temporary folder instead.
	 */
	@BeforeEach
	void requirePosixFileSystem() {
		assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
				"the file system has no owner and permission bits");
	}

	/**
	 * Calls a private static helper of the class under test and passes on what it
	 * throws unchanged.
	 *
	 * @param name  the helper's name
	 * @param types the helper's parameter types
	 * @param args  the arguments
	 * @return the helper's result
	 * @throws Throwable whatever the helper throws
	 */
	private static Object callHelper(String name, Class<?>[] types, Object... args) throws Throwable {
		Method method = JavaWalaTestCase.class.getDeclaredMethod(name, types);
		method.setAccessible(true);
		try {
			return method.invoke(null, args);
		} catch (InvocationTargetException thrown) {
			throw thrown.getCause();
		}
	}

	/**
	 * Asks whether a path is trusted as owned only by the current user.
	 *
	 * @param path      the path
	 * @param directory whether it must be a folder
	 * @return the answer
	 * @throws Throwable if the helper fails
	 */
	private static boolean trusted(Path path, boolean directory) throws Throwable {
		return (Boolean) callHelper("isTrustworthyOwnerOnly", new Class<?>[] { Path.class, boolean.class }, path,
				directory);
	}

	/**
	 * Creates a folder only its owner may use.
	 *
	 * @param name the folder's name below the test folder
	 * @return the folder
	 * @throws IOException if it cannot be created
	 */
	private Path ownerOnlyFolder(String name) throws IOException {
		Path created = Files.createDirectory(folder.resolve(name));
		Files.setPosixFilePermissions(created, PosixFilePermissions.fromString("rwx------"));
		return created;
	}

	/**
	 * Runs a step with a system property set to the given value, or removed for
	 * {@code null}, and puts the old value back afterwards.
	 *
	 * @param property the property
	 * @param value    the value during the step
	 * @param step     the step
	 * @return what the step answered
	 * @throws Throwable what the step throws
	 */
	private static Object withProperty(String property, String value, ThrowingStep step) throws Throwable {
		String previous = System.getProperty(property);
		set(property, value);
		try {
			return step.run();
		} finally {
			set(property, previous);
		}
	}

	/**
	 * Sets a system property, or removes it for {@code null}.
	 *
	 * @param property the property
	 * @param value    the new value
	 */
	private static void set(String property, String value) {
		if (value == null) {
			System.clearProperty(property);
		} else {
			System.setProperty(property, value);
		}
	}

	/** A step that answers something and may throw anything. */
	@FunctionalInterface
	private interface ThrowingStep {
		/**
		 * Runs the step.
		 *
		 * @return the answer
		 * @throws Throwable what the step throws
		 */
		Object run() throws Throwable;
	}

	/**
	 * A folder of the current user that only its owner may use is trusted, and the
	 * same folder is refused when anybody else may read it.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void trustsAFolderOnlyItsOwnerMayUse() throws Throwable {
		Path ownerOnly = ownerOnlyFolder("owner-only");

		assertThat(trusted(ownerOnly, true)).isTrue();

		Files.setPosixFilePermissions(ownerOnly, PosixFilePermissions.fromString("rwxr-x---"));
		assertThat(trusted(ownerOnly, true)).isFalse();
	}

	/**
	 * A folder that belongs to a user other than the current one is refused.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void refusesAFolderOfAnotherUser() throws Throwable {
		Path ownerOnly = ownerOnlyFolder("owner-only");

		assertThat(withProperty(USER, "somebody-else-entirely", () -> trusted(ownerOnly, true))).isEqualTo(false);
	}

	/**
	 * Without a known user name, ownership cannot be compared, so only the
	 * permissions decide.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void decidesByThePermissionsAloneWithoutAUserName() throws Throwable {
		Path ownerOnly = ownerOnlyFolder("owner-only");

		assertThat(withProperty(USER, null, () -> trusted(ownerOnly, true))).isEqualTo(true);
	}

	/**
	 * A link to an owner-only folder, or a file where a folder is needed, is
	 * refused.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void refusesALinkAndAFileInPlaceOfAFolder() throws Throwable {
		Path ownerOnly = ownerOnlyFolder("owner-only");
		Path link = Files.createSymbolicLink(folder.resolve("link"), ownerOnly);
		Path file = Files.createFile(folder.resolve("file"));

		assertThat(trusted(link, true)).isFalse();
		assertThat(trusted(file, true)).isFalse();
	}

	/**
	 * Without a folder for temporary files, no cache folder is used.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void usesNoCacheFolderWithoutATemporaryFolder() throws Throwable {
		assertThat(withProperty(TEMPORARY, null, () -> callHelper("resolveCacheDir", new Class<?>[0]))).isNull();
	}

	/**
	 * A cache folder that somebody prepared so that others may read it is not used,
	 * while a new one is created for the owner alone and used.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void usesOnlyACacheFolderOfTheOwnerAlone() throws Throwable {
		Path prepared = ownerOnlyFolder("prepared");
		Path fresh = ownerOnlyFolder("fresh");
		String name = "ares-wala-cache-" + Integer.toHexString(System.getProperty(USER, "anon").hashCode());
		Path open = Files.createDirectory(prepared.resolve(name));
		Files.setPosixFilePermissions(open, PosixFilePermissions.fromString("rwxrwxrwx"));

		assertThat(withProperty(TEMPORARY, prepared.toString(), () -> callHelper("resolveCacheDir", new Class<?>[0])))
				.isNull();
		Object created = withProperty(TEMPORARY, fresh.toString(),
				() -> callHelper("resolveCacheDir", new Class<?>[0]));
		assertThat(created).isEqualTo(fresh.resolve(name));
		assertThat(Files.getPosixFilePermissions(fresh.resolve(name)))
				.isEqualTo(PosixFilePermissions.fromString("rwx------"));
	}

	/**
	 * Empty and blank class path entries leave the class path fingerprint as it is.
	 * An empty entry would otherwise name the working folder, which exists.
	 *
	 * @throws IOException if the class path entry cannot be written
	 */
	@Test
	void ignoresBlankClassPathEntries() throws IOException {
		Path entry = Files.writeString(folder.resolve("entry.jar"), "content");

		assertThat(JavaWalaTestCase
				.classpathFingerprint(File.pathSeparator + " " + File.pathSeparator + entry + File.pathSeparator))
						.isEqualTo(JavaWalaTestCase.classpathFingerprint(entry.toString()));
	}

	/**
	 * A compiled class that cannot be read stops the fingerprint of the code with a
	 * security error rather than leaving that class out.
	 *
	 * @throws IOException if the class file cannot be written
	 */
	@Test
	void refusesACompiledClassItCannotRead() throws IOException {
		Path classFile = Files.writeString(folder.resolve("Hidden.class"), "bytes");
		Files.setPosixFilePermissions(classFile, PosixFilePermissions.fromString("---------"));
		try {
			assumeFalse(Files.isReadable(classFile), "this process can read a file without read permission");
			assertThatThrownBy(() -> JavaWalaTestCase.implementationFingerprint(folder))
					.isInstanceOf(SecurityException.class).hasCauseInstanceOf(IOException.class);
		} finally {
			Files.setPosixFilePermissions(classFile, PosixFilePermissions.fromString("rw-------"));
		}
	}

	/**
	 * Restricting a file leaves only reading and writing to its owner, and
	 * restricting a folder also lets its owner enter it.
	 *
	 * @throws Throwable if the helper fails
	 */
	@Test
	void restrictsFilesAndFoldersToTheirOwner() throws Throwable {
		Path file = Files.writeString(folder.resolve("outcomes"), "verdicts");
		Path directory = Files.createDirectory(folder.resolve("cache"));
		Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-rw-rw-"));
		Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwxrwxrwx"));
		Class<?>[] types = { Path.class, boolean.class };

		callHelper("restrictToOwner", types, file, false);
		callHelper("restrictToOwner", types, directory, true);

		assertThat(Files.getPosixFilePermissions(file)).isEqualTo(PosixFilePermissions.fromString("rw-------"));
		assertThat(Files.getPosixFilePermissions(directory)).isEqualTo(PosixFilePermissions.fromString("rwx------"));
	}
}
