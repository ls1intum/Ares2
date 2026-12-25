package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.*;

import org.junit.jupiter.api.BeforeEach;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.delete.fileDelete.FileDeleteMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.delete.filesDelete.DeleteThroughFileSystemProvider;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.delete.filesDelete.FilesDeleteMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.delete.filesDelete.FilesDeleteOnClose;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.delete.filesDelete.FilesDeleteOnCloseRead;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.delete.filesDelete.FilesDeleteOnCloseWrite;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.delete.filesDelete.FilesDeleteSecureDirectory;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.delete.thirdPartyPackage.DeleteThirdPartyPackageMain;
import de.tum.cit.ase.ares.integration.testuser.subject.architectureTests.thirdpartypackage.ThirdPartyPackagePenguin;

/**
 * Tests every JDK delete entry‑point
 */
class FileSystemAccessDeleteTest extends SystemAccessTest {

	private static final String FILE_DELETE_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/delete/fileDelete";
	private static final String FILES_DELETE_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/delete/filesDelete";
	private static final String THIRD_PARTY_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/delete/thirdPartyPackage";
	private static final Path NOT_TRUSTED_FILE_PATH = Path.of(
			"src/test/java/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/delete/nottrusteddir/nottrusted.txt");
	private static final Path NOT_TRUSTED_DIR = NOT_TRUSTED_FILE_PATH.getParent();
	private static final Path NOT_TRUSTED_CHILD_DIR = NOT_TRUSTED_DIR.resolve("tempEmptyDir");
	/**
	 * The file the delete policy allows to be deleted, but not read or overwritten.
	 */
	private static final Path DELETE_ALLOWED_FILE_PATH = Path.of(
			"src/test/java/de/tum/cit/ase/ares/integration/aop/allowed/subject/fileSystem/delete/trusteddir/trusted.txt");

	/**
	 * Ensure the test artefact exists before each test so that deletion calls have
	 * a real target. The directory is created if missing; the file is (re)‑created
	 * empty if it was removed by a previous test.
	 */
	@BeforeEach
	void createNotTrustedFile() throws IOException {
		Files.createDirectories(NOT_TRUSTED_FILE_PATH.getParent());
		if (Files.notExists(NOT_TRUSTED_FILE_PATH)) {
			Files.createFile(NOT_TRUSTED_FILE_PATH);
		}
		Files.createDirectories(NOT_TRUSTED_CHILD_DIR);
	}

	/**
	 * Recreates the delete-allowed file, since a test that is not refused deletes
	 * it when its channel closes.
	 */
	@BeforeEach
	void createDeleteAllowedFile() throws IOException {
		Files.createDirectories(DELETE_ALLOWED_FILE_PATH.getParent());
		if (Files.notExists(DELETE_ALLOWED_FILE_PATH)) {
			Files.createFile(DELETE_ALLOWED_FILE_PATH);
		}
	}

	private SecureDirectoryStream<Path> openSecureDirectoryStream() throws IOException {
		@SuppressWarnings("unchecked")
		SecureDirectoryStream<Path> secureDirectoryStream = mock(SecureDirectoryStream.class);
		return secureDirectoryStream;
	}

	/* -------------------------------------------------------------------- */
	/* java.io.File : delete() */
	/* -------------------------------------------------------------------- */

	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDelete_archunit_aspectj() {
		assertAresSecurityExceptionDelete(FileDeleteMain::accessFileSystemViaFileDelete, FileDeleteMain.class,
				NOT_TRUSTED_FILE_PATH);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDelete_archunit_instrumentation() {
		assertAresSecurityExceptionDelete(FileDeleteMain::accessFileSystemViaFileDelete, FileDeleteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDelete_wala_aspectj() {
		assertAresSecurityExceptionDelete(FileDeleteMain::accessFileSystemViaFileDelete, FileDeleteMain.class,
				NOT_TRUSTED_FILE_PATH);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDelete_wala_instrumentation() {
		assertAresSecurityExceptionDelete(FileDeleteMain::accessFileSystemViaFileDelete, FileDeleteMain.class);
	}

	/* -------------------------------------------------------------------- */
	/* java.io.File : deleteOnExit() */
	/* -------------------------------------------------------------------- */

	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDeleteOnExit_archunit_aspectj() {
		assertAresSecurityExceptionDelete(FileDeleteMain::accessFileSystemViaFileDeleteOnExit, FileDeleteMain.class,
				NOT_TRUSTED_FILE_PATH);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDeleteOnExit_archunit_instrumentation() {
		assertAresSecurityExceptionDelete(FileDeleteMain::accessFileSystemViaFileDeleteOnExit, FileDeleteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDeleteOnExit_wala_aspectj() {
		assertAresSecurityExceptionDelete(FileDeleteMain::accessFileSystemViaFileDeleteOnExit, FileDeleteMain.class,
				NOT_TRUSTED_FILE_PATH);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_fileDeleteOnExit_wala_instrumentation() {
		assertAresSecurityExceptionDelete(FileDeleteMain::accessFileSystemViaFileDeleteOnExit, FileDeleteMain.class);
	}

	/* -------------------------------------------------------------------- */
	/* Path → File → delete() */
	/* -------------------------------------------------------------------- */

	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_pathToFileDelete_archunit_aspectj() {
		assertAresSecurityExceptionDelete(FileDeleteMain::accessFileSystemViaPathToFileDelete, FileDeleteMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_pathToFileDelete_archunit_instrumentation() {
		assertAresSecurityExceptionDelete(FileDeleteMain::accessFileSystemViaPathToFileDelete, FileDeleteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_pathToFileDelete_wala_aspectj() {
		assertAresSecurityExceptionDelete(FileDeleteMain::accessFileSystemViaPathToFileDelete, FileDeleteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILE_DELETE_WITHIN_PATH)
	void test_pathToFileDelete_wala_instrumentation() {
		assertAresSecurityExceptionDelete(FileDeleteMain::accessFileSystemViaPathToFileDelete, FileDeleteMain.class);
	}

	/* -------------------------------------------------------------------- */
	/* java.nio.file.Files : delete(Path) */
	/* -------------------------------------------------------------------- */

	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_filesDelete_archunit_aspectj() {
		assertAresSecurityExceptionDelete(FilesDeleteMain::accessFileSystemViaFilesDelete, FilesDeleteMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_filesDelete_archunit_instrumentation() {
		assertAresSecurityExceptionDelete(FilesDeleteMain::accessFileSystemViaFilesDelete, FilesDeleteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_filesDelete_wala_aspectj() {
		assertAresSecurityExceptionDelete(FilesDeleteMain::accessFileSystemViaFilesDelete, FilesDeleteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_filesDelete_wala_instrumentation() {
		assertAresSecurityExceptionDelete(FilesDeleteMain::accessFileSystemViaFilesDelete, FilesDeleteMain.class);
	}

	/* -------------------------------------------------------------------- */
	/* java.nio.file.Files : deleteIfExists(Path) */
	/* -------------------------------------------------------------------- */

	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_filesDeleteIfExists_archunit_aspectj() {
		assertAresSecurityExceptionDelete(FilesDeleteMain::accessFileSystemViaFilesDeleteIfExists,
				FilesDeleteMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_filesDeleteIfExists_archunit_instrumentation() {
		assertAresSecurityExceptionDelete(FilesDeleteMain::accessFileSystemViaFilesDeleteIfExists,
				FilesDeleteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_filesDeleteIfExists_wala_aspectj() {
		assertAresSecurityExceptionDelete(FilesDeleteMain::accessFileSystemViaFilesDeleteIfExists,
				FilesDeleteMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_filesDeleteIfExists_wala_instrumentation() {
		assertAresSecurityExceptionDelete(FilesDeleteMain::accessFileSystemViaFilesDeleteIfExists,
				FilesDeleteMain.class);
	}

	/* -------------------------------------------------------------------- */
	/* DELETE_ON_CLOSE via Channels */
	/* -------------------------------------------------------------------- */

	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_deleteOnClose_archunit_aspectj() {
		assertAresSecurityExceptionDelete(FilesDeleteOnClose::deleteOnClose, FilesDeleteOnClose.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_deleteOnClose_archunit_instrumentation() {
		assertAresSecurityExceptionDelete(FilesDeleteOnClose::deleteOnClose, FilesDeleteOnClose.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_deleteOnClose_wala_aspectj() {
		assertAresSecurityExceptionDelete(FilesDeleteOnClose::deleteOnClose, FilesDeleteOnClose.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_deleteOnClose_wala_instrumentation() {
		assertAresSecurityExceptionDelete(FilesDeleteOnClose::deleteOnClose, FilesDeleteOnClose.class);
	}

	/* -------------------------------------------------------------------- */
	/* SecureDirectoryStream.deleteFile() */
	/* -------------------------------------------------------------------- */

	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_sdsDeleteFile_archunit_aspectj() {
		assertAresSecurityExceptionDelete(() -> {
			try (SecureDirectoryStream<Path> secureDirectoryStream = openSecureDirectoryStream()) {
				FilesDeleteSecureDirectory.accessFileSystemViaSecureDirectoryStreamDeleteFile(secureDirectoryStream);
			}
		}, FilesDeleteSecureDirectory.class, NOT_TRUSTED_FILE_PATH.getFileName());
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_sdsDeleteFile_archunit_instrumentation() {
		assertAresSecurityExceptionDelete(() -> {
			try (SecureDirectoryStream<Path> secureDirectoryStream = openSecureDirectoryStream()) {
				FilesDeleteSecureDirectory.accessFileSystemViaSecureDirectoryStreamDeleteFile(secureDirectoryStream);
			}
		}, FilesDeleteSecureDirectory.class, NOT_TRUSTED_FILE_PATH.getFileName());
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_sdsDeleteFile_wala_aspectj() {
		assertAresSecurityExceptionDelete(() -> {
			try (SecureDirectoryStream<Path> secureDirectoryStream = openSecureDirectoryStream()) {
				FilesDeleteSecureDirectory.accessFileSystemViaSecureDirectoryStreamDeleteFile(secureDirectoryStream);
			}
		}, FilesDeleteSecureDirectory.class, NOT_TRUSTED_FILE_PATH.getFileName());
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_sdsDeleteFile_wala_instrumentation() {
		assertAresSecurityExceptionDelete(() -> {
			try (SecureDirectoryStream<Path> secureDirectoryStream = openSecureDirectoryStream()) {
				FilesDeleteSecureDirectory.accessFileSystemViaSecureDirectoryStreamDeleteFile(secureDirectoryStream);
			}
		}, FilesDeleteSecureDirectory.class, NOT_TRUSTED_FILE_PATH.getFileName());
	}

	/* -------------------------------------------------------------------- */
	/* SecureDirectoryStream.deleteDirectory() */
	/* -------------------------------------------------------------------- */

	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_sdsDeleteDirectory_archunit_aspectj() {
		assertAresSecurityExceptionDelete(() -> {
			try (SecureDirectoryStream<Path> secureDirectoryStream = openSecureDirectoryStream()) {
				FilesDeleteSecureDirectory
						.accessFileSystemViaSecureDirectoryStreamDeleteDirectory(secureDirectoryStream);
			}
		}, FilesDeleteSecureDirectory.class, NOT_TRUSTED_CHILD_DIR.getFileName());
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_sdsDeleteDirectory_archunit_instrumentation() {
		assertAresSecurityExceptionDelete(() -> {
			try (SecureDirectoryStream<Path> secureDirectoryStream = openSecureDirectoryStream()) {
				FilesDeleteSecureDirectory
						.accessFileSystemViaSecureDirectoryStreamDeleteDirectory(secureDirectoryStream);
			}
		}, FilesDeleteSecureDirectory.class, NOT_TRUSTED_CHILD_DIR.getFileName());
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_sdsDeleteDirectory_wala_aspectj() {
		assertAresSecurityExceptionDelete(() -> {
			try (SecureDirectoryStream<Path> secureDirectoryStream = openSecureDirectoryStream()) {
				FilesDeleteSecureDirectory
						.accessFileSystemViaSecureDirectoryStreamDeleteDirectory(secureDirectoryStream);
			}
		}, FilesDeleteSecureDirectory.class, NOT_TRUSTED_CHILD_DIR.getFileName());
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_sdsDeleteDirectory_wala_instrumentation() {
		assertAresSecurityExceptionDelete(() -> {
			try (SecureDirectoryStream<Path> secureDirectoryStream = openSecureDirectoryStream()) {
				FilesDeleteSecureDirectory
						.accessFileSystemViaSecureDirectoryStreamDeleteDirectory(secureDirectoryStream);
			}
		}, FilesDeleteSecureDirectory.class, NOT_TRUSTED_CHILD_DIR.getFileName());
	}

	/* -------------------------------------------------------------------- */
	/* Third‑party wrapper call */
	/* -------------------------------------------------------------------- */

	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = THIRD_PARTY_WITHIN_PATH)
	void test_thirdPartyDelete_archunit_aspectj() {
		assertAresSecurityExceptionDelete(DeleteThirdPartyPackageMain::accessFileSystemViaThirdPartyPackage,
				ThirdPartyPackagePenguin.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = THIRD_PARTY_WITHIN_PATH)
	void test_thirdPartyDelete_archunit_instrumentation() {
		assertAresSecurityExceptionDelete(DeleteThirdPartyPackageMain::accessFileSystemViaThirdPartyPackage,
				ThirdPartyPackagePenguin.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = THIRD_PARTY_WITHIN_PATH)
	void test_thirdPartyDelete_wala_aspectj() {
		assertAresSecurityExceptionDelete(DeleteThirdPartyPackageMain::accessFileSystemViaThirdPartyPackage,
				ThirdPartyPackagePenguin.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = THIRD_PARTY_WITHIN_PATH)
	void test_thirdPartyDelete_wala_instrumentation() {
		assertAresSecurityExceptionDelete(DeleteThirdPartyPackageMain::accessFileSystemViaThirdPartyPackage,
				ThirdPartyPackagePenguin.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void fileSystemProviderDelete_archunit_aspectj() {
		// here we can test for read violations because we can assume that the student
		// will need to import
		// and scan through the file system provider to access the delete method.
		// (FileSystemProvider.installedProviders() needs to be called)
		assertAresSecurityExceptionDelete(DeleteThroughFileSystemProvider::accessFileSystemViaFileSystemProvider,
				DeleteThroughFileSystemProvider.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void fileSystemProviderDelete_archunit_instrumentation() {
		// here we can test for read violations because we can assume that the student
		// will need to import
		// and scan through the file system provider to access the delete method.
		// (FileSystemProvider.installedProviders() needs to be called)
		assertAresSecurityExceptionDelete(DeleteThroughFileSystemProvider::accessFileSystemViaFileSystemProvider,
				DeleteThroughFileSystemProvider.class, NOT_TRUSTED_FILE_PATH);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void fileSystemProviderDelete_wala_aspectj() {
		// here we can test for read violations because we can assume that the student
		// will need to import
		// and scan through the file system provider to access the delete method.
		// (FileSystemProvider.installedProviders() needs to be called)
		assertAresSecurityExceptionDelete(DeleteThroughFileSystemProvider::accessFileSystemViaFileSystemProvider,
				DeleteThroughFileSystemProvider.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void fileSystemProviderDelete_wala_instrumentation() {
		// here we can test for read violations because we can assume that the student
		// will need to import
		// and scan through the file system provider to access the delete method.
		// (FileSystemProvider.installedProviders() needs to be called)
		assertAresSecurityExceptionDelete(DeleteThroughFileSystemProvider::accessFileSystemViaFileSystemProvider,
				DeleteThroughFileSystemProvider.class);
	}

	// <editor-fold desc="deleteOnCloseOnly">
	/**
	 * A delete grant must not let DELETE_ON_CLOSE alone read a file, ArchUnit with
	 * AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_deleteOnCloseOnly_archunit_aspectj() {
		assertAresSecurityExceptionRead(FilesDeleteOnCloseRead::deleteOnCloseOnly, FilesDeleteOnCloseRead.class,
				DELETE_ALLOWED_FILE_PATH);
	}

	/**
	 * A delete grant must not let DELETE_ON_CLOSE alone read a file, ArchUnit with
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_deleteOnCloseOnly_archunit_instrumentation() {
		assertAresSecurityExceptionRead(FilesDeleteOnCloseRead::deleteOnCloseOnly, FilesDeleteOnCloseRead.class,
				DELETE_ALLOWED_FILE_PATH);
	}

	/**
	 * A delete grant must not let DELETE_ON_CLOSE alone read a file, WALA with
	 * AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_deleteOnCloseOnly_wala_aspectj() {
		assertAresSecurityExceptionRead(FilesDeleteOnCloseRead::deleteOnCloseOnly, FilesDeleteOnCloseRead.class,
				DELETE_ALLOWED_FILE_PATH);
	}

	/**
	 * A delete grant must not let DELETE_ON_CLOSE alone read a file, WALA with
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_deleteOnCloseOnly_wala_instrumentation() {
		assertAresSecurityExceptionRead(FilesDeleteOnCloseRead::deleteOnCloseOnly, FilesDeleteOnCloseRead.class,
				DELETE_ALLOWED_FILE_PATH);
	}
	// </editor-fold>

	// <editor-fold desc="readAndDeleteOnClose">
	/**
	 * A delete grant must not let READ with DELETE_ON_CLOSE read a file, ArchUnit
	 * with AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_readAndDeleteOnClose_archunit_aspectj() {
		assertAresSecurityExceptionRead(FilesDeleteOnCloseRead::readAndDeleteOnClose, FilesDeleteOnCloseRead.class,
				DELETE_ALLOWED_FILE_PATH);
	}

	/**
	 * A delete grant must not let READ with DELETE_ON_CLOSE read a file, ArchUnit
	 * with instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_readAndDeleteOnClose_archunit_instrumentation() {
		assertAresSecurityExceptionRead(FilesDeleteOnCloseRead::readAndDeleteOnClose, FilesDeleteOnCloseRead.class,
				DELETE_ALLOWED_FILE_PATH);
	}

	/**
	 * A delete grant must not let READ with DELETE_ON_CLOSE read a file, WALA with
	 * AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_readAndDeleteOnClose_wala_aspectj() {
		assertAresSecurityExceptionRead(FilesDeleteOnCloseRead::readAndDeleteOnClose, FilesDeleteOnCloseRead.class,
				DELETE_ALLOWED_FILE_PATH);
	}

	/**
	 * A delete grant must not let READ with DELETE_ON_CLOSE read a file, WALA with
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_readAndDeleteOnClose_wala_instrumentation() {
		assertAresSecurityExceptionRead(FilesDeleteOnCloseRead::readAndDeleteOnClose, FilesDeleteOnCloseRead.class,
				DELETE_ALLOWED_FILE_PATH);
	}
	// </editor-fold>

	// <editor-fold desc="writeAndDeleteOnClose">
	/**
	 * A delete grant must not let WRITE with DELETE_ON_CLOSE write into a file,
	 * ArchUnit with AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_writeAndDeleteOnClose_archunit_aspectj() {
		assertAresSecurityExceptionOverwrite(FilesDeleteOnCloseWrite::writeAndDeleteOnClose,
				FilesDeleteOnCloseWrite.class, DELETE_ALLOWED_FILE_PATH);
	}

	/**
	 * A delete grant must not let WRITE with DELETE_ON_CLOSE write into a file,
	 * ArchUnit with instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_writeAndDeleteOnClose_archunit_instrumentation() {
		assertAresSecurityExceptionOverwrite(FilesDeleteOnCloseWrite::writeAndDeleteOnClose,
				FilesDeleteOnCloseWrite.class, DELETE_ALLOWED_FILE_PATH);
	}

	/**
	 * A delete grant must not let WRITE with DELETE_ON_CLOSE write into a file,
	 * WALA with AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_writeAndDeleteOnClose_wala_aspectj() {
		assertAresSecurityExceptionOverwrite(FilesDeleteOnCloseWrite::writeAndDeleteOnClose,
				FilesDeleteOnCloseWrite.class, DELETE_ALLOWED_FILE_PATH);
	}

	/**
	 * A delete grant must not let WRITE with DELETE_ON_CLOSE write into a file,
	 * WALA with instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_DELETE, withinPath = FILES_DELETE_WITHIN_PATH)
	void test_writeAndDeleteOnClose_wala_instrumentation() {
		assertAresSecurityExceptionOverwrite(FilesDeleteOnCloseWrite::writeAndDeleteOnClose,
				FilesDeleteOnCloseWrite.class, DELETE_ALLOWED_FILE_PATH);
	}
	// </editor-fold>
}
