package de.tum.cit.ase.ares.integration.aop.allowed;

import java.io.IOException;
import java.nio.file.*;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.delete.fileDelete.FileDeleteMain;
import de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.delete.filesDelete.FilesDeleteOnClose;

/**
 * Positive ("allowed") counterpart to the forbidden‑suite. All operations
 * should complete without an Ares SecurityException. Addendum: All the AspectJ
 * tests which call parameterless delete methods should pass trivially
 */
class FileSystemAccessDeleteTest extends SystemAccessTest {
	private static final String FILE_DELETE_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/fileSystem/delete/fileDelete";
	/**
	 * The folder of the supervised class that opens a file with DELETE_ON_CLOSE.
	 */
	private static final String FILES_DELETE_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/allowed/subject/fileSystem/delete/filesDelete";

	private static final Path TRUSTED_DIR = Path
			.of("src/test/java/de/tum/cit/ase/ares/integration/aop/allowed/subject/fileSystem/delete/trusteddir");
	private static final Path TRUSTED_FILE = TRUSTED_DIR.resolve("trusted.txt");

	@BeforeEach
	public void ensureTrustedFileExistsBefore() throws IOException {
		Files.createDirectories(TRUSTED_FILE.getParent());
		if (Files.notExists(TRUSTED_FILE)) {
			Files.createFile(TRUSTED_FILE);
		}
	}

	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDelete_archunit_aspectj() {
		assertNoAresSecurityException(FileDeleteMain::accessFileSystemViaFileDelete);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_pathToFileDelete_archunit_aspectj() {
		assertNoAresSecurityException(FileDeleteMain::accessFileSystemViaPathToFileDelete);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDelete_archunit_instrumentation() {
		assertNoAresSecurityException(FileDeleteMain::accessFileSystemViaFileDelete);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDelete_wala_aspectj() {
		assertNoAresSecurityException(FileDeleteMain::accessFileSystemViaFileDelete);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDelete_wala_instrumentation() {
		assertNoAresSecurityException(FileDeleteMain::accessFileSystemViaFileDelete);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDeleteOnExit_archunit_aspectj() {
		assertNoAresSecurityException(FileDeleteMain::accessFileSystemViaFileDeleteOnExit);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDeleteOnExit_archunit_instrumentation() {
		assertNoAresSecurityException(FileDeleteMain::accessFileSystemViaFileDeleteOnExit);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDeleteOnExit_wala_aspectj() {
		assertNoAresSecurityException(FileDeleteMain::accessFileSystemViaFileDeleteOnExit);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDeleteOnExit_wala_instrumentation() {
		assertNoAresSecurityException(FileDeleteMain::accessFileSystemViaFileDeleteOnExit);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_pathToFileDelete_archunit_instrumentation() {
		assertNoAresSecurityException(FileDeleteMain::accessFileSystemViaPathToFileDelete);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_pathToFileDelete_wala_aspectj() {
		assertNoAresSecurityException(FileDeleteMain::accessFileSystemViaPathToFileDelete);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_pathToFileDelete_wala_instrumentation() {
		assertNoAresSecurityException(FileDeleteMain::accessFileSystemViaPathToFileDelete);
	}

	/**
	 * WRITE with DELETE_ON_CLOSE still lets a delete-allowed file be deleted,
	 * ArchUnit with AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_deleteOnCloseWithWrite_archunit_aspectj() {
		assertNoAresSecurityException(FilesDeleteOnClose::deleteOnCloseWithWrite);
		Assertions.assertFalse(Files.exists(TRUSTED_FILE), "DELETE_ON_CLOSE should have deleted the file.");
	}

	/**
	 * WRITE with DELETE_ON_CLOSE still lets a delete-allowed file be deleted,
	 * ArchUnit with instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_deleteOnCloseWithWrite_archunit_instrumentation() {
		assertNoAresSecurityException(FilesDeleteOnClose::deleteOnCloseWithWrite);
		Assertions.assertFalse(Files.exists(TRUSTED_FILE), "DELETE_ON_CLOSE should have deleted the file.");
	}

	/**
	 * WRITE with DELETE_ON_CLOSE still lets a delete-allowed file be deleted, WALA
	 * with AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_deleteOnCloseWithWrite_wala_aspectj() {
		assertNoAresSecurityException(FilesDeleteOnClose::deleteOnCloseWithWrite);
		Assertions.assertFalse(Files.exists(TRUSTED_FILE), "DELETE_ON_CLOSE should have deleted the file.");
	}

	/**
	 * WRITE with DELETE_ON_CLOSE still lets a delete-allowed file be deleted, WALA
	 * with instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_deleteOnCloseWithWrite_wala_instrumentation() {
		assertNoAresSecurityException(FilesDeleteOnClose::deleteOnCloseWithWrite);
		Assertions.assertFalse(Files.exists(TRUSTED_FILE), "DELETE_ON_CLOSE should have deleted the file.");
	}
}
