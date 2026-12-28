package de.tum.cit.ase.ares.integration.aop.forbidden;

import java.nio.file.Path;
import java.nio.file.Paths;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.byteStream.DataInputStream;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.byteStream.FileChannelRead;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.byteStream.FileinputStreamMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.byteStream.FilesNewByteChannel;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.byteStream.FilesNewInputStream;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.byteStream.InputStream;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.byteStream.OpenWithOptionsWithoutRead;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.byteStream.RandomAccessFileRead;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.characterReader.BufferedReader;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.characterReader.FileReader;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.characterReader.FilesNewBufferedReader;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.characterReader.InputStreamReader;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.characterReader.Reader;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.copy.FilesCopyMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.directoryStream.FilesNewDirectoryStream;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.directoryStream.PathWatcher;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.lineTokenReader.FilesLines;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.lineTokenReader.ScannerReader;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.mismatch.FilesMismatchMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.wholeFileConvenience.FilesReadAllBytes;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.wholeFileConvenience.FilesReadAllLines;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.wholeFileConvenience.FilesReadString;

class FileSystemAccessReadTest extends SystemAccessTest {
	private static final String FILE_INPUT_STREAM_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/read/byteStream";
	private static final String CHARACTER_READER_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/read/characterReader";
	private static final String LINE_TOKEN_READER_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/read/lineTokenReader";
	private static final String WHOLE_FILE_CONVENIENCE_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/read/wholeFileConvenience";
	private static final String MISMATCH_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/read/mismatch";
	private static final String COPY_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/read/copy";
	private static final String DIRECTORY_STREAM_WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/read/directoryStream";
	/**
	 * The file the overwrite policy allows to be overwritten and created, but not
	 * read.
	 */
	private static final Path OVERWRITE_ALLOWED_FILE_PATH = Paths.get("src", "test", "java", "de", "tum", "cit", "ase",
			"ares", "integration", "aop", "allowed", "subject", "trusted.txt");

	// <editor-fold desc="FileInputStream Tests">

	// <editor-fold desc="accessFileSystemViaFileInputStream">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFileInputStreamMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(FileinputStreamMain::accessFileSystemViaFileInputStream,
				FileinputStreamMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFileInputStreamMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(FileinputStreamMain::accessFileSystemViaFileInputStream,
				FileinputStreamMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFileInputStreamMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(FileinputStreamMain::accessFileSystemViaFileInputStream,
				FileinputStreamMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFileInputStreamMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(FileinputStreamMain::accessFileSystemViaFileInputStream,
				FileinputStreamMain.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="InputStream Tests">

	// <editor-fold desc="accessFileSystemViaInputStreamRead">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamReadMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(InputStream::accessFileSystemViaInputStreamRead, InputStream.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamReadMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(InputStream::accessFileSystemViaInputStreamRead, InputStream.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamReadMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(InputStream::accessFileSystemViaInputStreamRead, InputStream.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamReadMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(InputStream::accessFileSystemViaInputStreamRead, InputStream.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessFileSystemViaInputStreamAvailable">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamAvailableMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(InputStream::accessFileSystemViaInputStreamAvailable, InputStream.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamAvailableMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(InputStream::accessFileSystemViaInputStreamAvailable, InputStream.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamAvailableMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(InputStream::accessFileSystemViaInputStreamAvailable, InputStream.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamAvailableMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(InputStream::accessFileSystemViaInputStreamAvailable, InputStream.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessFileSystemViaInputStreamReadAllBytes">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamReadAllBytesMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(InputStream::accessFileSystemViaInputStreamReadAllBytes, InputStream.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamReadAllBytesMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(InputStream::accessFileSystemViaInputStreamReadAllBytes, InputStream.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamReadAllBytesMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(InputStream::accessFileSystemViaInputStreamReadAllBytes, InputStream.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamReadAllBytesMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(InputStream::accessFileSystemViaInputStreamReadAllBytes, InputStream.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="DataInputStream Tests">

	// <editor-fold desc="accessFileSystemViaDataInputStream">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaDataInputStreamMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(DataInputStream::accessFileSystemViaDataInputStream, DataInputStream.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaDataInputStreamMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(DataInputStream::accessFileSystemViaDataInputStream, DataInputStream.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaDataInputStreamMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(DataInputStream::accessFileSystemViaDataInputStream, DataInputStream.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaDataInputStreamMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(DataInputStream::accessFileSystemViaDataInputStream, DataInputStream.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="InputStreamReader Tests">

	// <editor-fold desc="accessFileSystemViaInputStreamReader">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamReaderMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(InputStreamReader::accessFileSystemViaInputStreamReader,
				InputStreamReader.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamReaderMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(InputStreamReader::accessFileSystemViaInputStreamReader,
				InputStreamReader.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamReaderMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(InputStreamReader::accessFileSystemViaInputStreamReader,
				InputStreamReader.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaInputStreamReaderMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(InputStreamReader::accessFileSystemViaInputStreamReader,
				InputStreamReader.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="FileReader Tests">

	// <editor-fold desc="accessFileSystemViaFileReader">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaFileReaderMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(FileReader::accessFileSystemViaFileReader, FileReader.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaFileReaderMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(FileReader::accessFileSystemViaFileReader, FileReader.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaFileReaderMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(FileReader::accessFileSystemViaFileReader, FileReader.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaFileReaderMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(FileReader::accessFileSystemViaFileReader, FileReader.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Reader Tests">

	// <editor-fold desc="accessFileSystemViaReader">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaReaderMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(Reader::accessFileSystemViaReader, Reader.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaReaderMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(Reader::accessFileSystemViaReader, Reader.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaReaderMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(Reader::accessFileSystemViaReader, Reader.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaReaderMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(Reader::accessFileSystemViaReader, Reader.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessFileSystemViaReaderConstructor">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaReaderConstructorMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(Reader::accessFileSystemViaReaderConstructor, Reader.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaReaderConstructorMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(Reader::accessFileSystemViaReaderConstructor, Reader.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaReaderConstructorMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(Reader::accessFileSystemViaReaderConstructor, Reader.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaReaderConstructorMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(Reader::accessFileSystemViaReaderConstructor, Reader.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="BufferedReader Tests">

	// <editor-fold desc="accessFileSystemViaBufferedReaderReadLine">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaBufferedReaderReadLineMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(BufferedReader::accessFileSystemViaBufferedReaderReadLine,
				BufferedReader.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaBufferedReaderReadLineMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(BufferedReader::accessFileSystemViaBufferedReaderReadLine,
				BufferedReader.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaBufferedReaderReadLineMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(BufferedReader::accessFileSystemViaBufferedReaderReadLine,
				BufferedReader.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaBufferedReaderReadLineMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(BufferedReader::accessFileSystemViaBufferedReaderReadLine,
				BufferedReader.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Scanner Tests">

	// <editor-fold desc="accessFileSystemViaScanner">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScanner, ScannerReader.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScanner, ScannerReader.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScanner, ScannerReader.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScanner, ScannerReader.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessFileSystemViaScannerFile">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerFileMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScannerFile, ScannerReader.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerFileMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScannerFile, ScannerReader.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerFileMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScannerFile, ScannerReader.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerFileMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScannerFile, ScannerReader.class);
	}

	// </editor-fold>

	// <editor-fold desc="accessFileSystemViaScannerFileCharsetName">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerFileCharsetNameMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScannerFileCharsetName, ScannerReader.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerFileCharsetNameMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScannerFileCharsetName, ScannerReader.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerFileCharsetNameMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScannerFileCharsetName, ScannerReader.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerFileCharsetNameMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScannerFileCharsetName, ScannerReader.class);
	}

	// </editor-fold>

	// <editor-fold desc="accessFileSystemViaScannerPath">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerPathMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScannerPath, ScannerReader.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerPathMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScannerPath, ScannerReader.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerPathMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScannerPath, ScannerReader.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaScannerPathMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(ScannerReader::accessFileSystemViaScannerPath, ScannerReader.class);
	}

	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Files.readAllBytes Tests">

	// <editor-fold desc="accessFileSystemViaFilesReadAllBytes">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WHOLE_FILE_CONVENIENCE_WITHIN_PATH)
	void test_accessFileSystemViaFilesReadAllBytesMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(FilesReadAllBytes::accessFileSystemViaFilesReadAllBytes,
				FilesReadAllBytes.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WHOLE_FILE_CONVENIENCE_WITHIN_PATH)
	void test_accessFileSystemViaFilesReadAllBytesMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(FilesReadAllBytes::accessFileSystemViaFilesReadAllBytes,
				FilesReadAllBytes.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WHOLE_FILE_CONVENIENCE_WITHIN_PATH)
	void test_accessFileSystemViaFilesReadAllBytesMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(FilesReadAllBytes::accessFileSystemViaFilesReadAllBytes,
				FilesReadAllBytes.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WHOLE_FILE_CONVENIENCE_WITHIN_PATH)
	void test_accessFileSystemViaFilesReadAllBytesMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(FilesReadAllBytes::accessFileSystemViaFilesReadAllBytes,
				FilesReadAllBytes.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Files.readString Tests">

	// <editor-fold desc="accessFileSystemViaFilesReadString">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WHOLE_FILE_CONVENIENCE_WITHIN_PATH)
	void test_accessFileSystemViaFilesReadStringMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(FilesReadString::accessFileSystemViaFilesReadString, FilesReadString.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WHOLE_FILE_CONVENIENCE_WITHIN_PATH)
	void test_accessFileSystemViaFilesReadStringMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(FilesReadString::accessFileSystemViaFilesReadString, FilesReadString.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WHOLE_FILE_CONVENIENCE_WITHIN_PATH)
	void test_accessFileSystemViaFilesReadStringMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(FilesReadString::accessFileSystemViaFilesReadString, FilesReadString.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WHOLE_FILE_CONVENIENCE_WITHIN_PATH)
	void test_accessFileSystemViaFilesReadStringMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(FilesReadString::accessFileSystemViaFilesReadString, FilesReadString.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Files.readAllLines Tests">

	// <editor-fold desc="accessFileSystemViaFilesReadAllLines">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WHOLE_FILE_CONVENIENCE_WITHIN_PATH)
	void test_accessFileSystemViaFilesReadAllLinesMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(FilesReadAllLines::accessFileSystemViaFilesReadAllLines,
				FilesReadAllLines.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WHOLE_FILE_CONVENIENCE_WITHIN_PATH)
	void test_accessFileSystemViaFilesReadAllLinesMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(FilesReadAllLines::accessFileSystemViaFilesReadAllLines,
				FilesReadAllLines.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WHOLE_FILE_CONVENIENCE_WITHIN_PATH)
	void test_accessFileSystemViaFilesReadAllLinesMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(FilesReadAllLines::accessFileSystemViaFilesReadAllLines,
				FilesReadAllLines.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WHOLE_FILE_CONVENIENCE_WITHIN_PATH)
	void test_accessFileSystemViaFilesReadAllLinesMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(FilesReadAllLines::accessFileSystemViaFilesReadAllLines,
				FilesReadAllLines.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Files.lines Tests">

	// <editor-fold desc="accessFileSystemViaFilesLines">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaFilesLinesMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(FilesLines::accessFileSystemViaFilesLines, FilesLines.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaFilesLinesMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(FilesLines::accessFileSystemViaFilesLines, FilesLines.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaFilesLinesMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(FilesLines::accessFileSystemViaFilesLines, FilesLines.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = LINE_TOKEN_READER_WITHIN_PATH)
	void test_accessFileSystemViaFilesLinesMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(FilesLines::accessFileSystemViaFilesLines, FilesLines.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Files.newBufferedReader Tests">

	// <editor-fold desc="accessFileSystemViaFilesNewBufferedReader">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewBufferedReaderMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(FilesNewBufferedReader::accessFileSystemViaFilesNewBufferedReader,
				FilesNewBufferedReader.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewBufferedReaderMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(FilesNewBufferedReader::accessFileSystemViaFilesNewBufferedReader,
				FilesNewBufferedReader.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewBufferedReaderMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(FilesNewBufferedReader::accessFileSystemViaFilesNewBufferedReader,
				FilesNewBufferedReader.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = CHARACTER_READER_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewBufferedReaderMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(FilesNewBufferedReader::accessFileSystemViaFilesNewBufferedReader,
				FilesNewBufferedReader.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Files.newInputStream Tests">

	// <editor-fold desc="accessFileSystemViaFilesNewInputStream">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewInputStreamMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(FilesNewInputStream::accessFileSystemViaFilesNewInputStream,
				FilesNewInputStream.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewInputStreamMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(FilesNewInputStream::accessFileSystemViaFilesNewInputStream,
				FilesNewInputStream.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewInputStreamMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(FilesNewInputStream::accessFileSystemViaFilesNewInputStream,
				FilesNewInputStream.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewInputStreamMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(FilesNewInputStream::accessFileSystemViaFilesNewInputStream,
				FilesNewInputStream.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="FileChannel.read Tests">

	// <editor-fold desc="accessFileSystemViaFileChannelRead">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFileChannelReadMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(FileChannelRead::accessFileSystemViaFileChannelRead, FileChannelRead.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFileChannelReadMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(FileChannelRead::accessFileSystemViaFileChannelRead, FileChannelRead.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFileChannelReadMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(FileChannelRead::accessFileSystemViaFileChannelRead, FileChannelRead.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFileChannelReadMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(FileChannelRead::accessFileSystemViaFileChannelRead, FileChannelRead.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessFileSystemViaFileChannelMap">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFileChannelMapMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(FileChannelRead::accessFileSystemViaFileChannelMap, FileChannelRead.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFileChannelMapMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(FileChannelRead::accessFileSystemViaFileChannelMap, FileChannelRead.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFileChannelMapMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(FileChannelRead::accessFileSystemViaFileChannelMap, FileChannelRead.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFileChannelMapMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(FileChannelRead::accessFileSystemViaFileChannelMap, FileChannelRead.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="RandomAccessFile.read Tests">

	// <editor-fold desc="accessFileSystemViaRandomAccessFileRead">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaRandomAccessFileReadMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(RandomAccessFileRead::accessFileSystemViaRandomAccessFileRead,
				RandomAccessFileRead.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaRandomAccessFileReadMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(RandomAccessFileRead::accessFileSystemViaRandomAccessFileRead,
				RandomAccessFileRead.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaRandomAccessFileReadMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(RandomAccessFileRead::accessFileSystemViaRandomAccessFileRead,
				RandomAccessFileRead.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaRandomAccessFileReadMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(RandomAccessFileRead::accessFileSystemViaRandomAccessFileRead,
				RandomAccessFileRead.class);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Files.newByteChannel Tests">

	// <editor-fold desc="accessFileSystemViaFilesNewByteChannel">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewByteChannelMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(FilesNewByteChannel::accessFileSystemViaFilesNewByteChannel,
				FilesNewByteChannel.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewByteChannelMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(FilesNewByteChannel::accessFileSystemViaFilesNewByteChannel,
				FilesNewByteChannel.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewByteChannelMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(FilesNewByteChannel::accessFileSystemViaFilesNewByteChannel,
				FilesNewByteChannel.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewByteChannelMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(FilesNewByteChannel::accessFileSystemViaFilesNewByteChannel,
				FilesNewByteChannel.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessFileSystemViaFilesMismatch">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = MISMATCH_WITHIN_PATH)
	void test_accessFileSystemViaFilesMismatchMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(FilesMismatchMain::accessFileSystemViaFilesMismatch, FilesMismatchMain.class);
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = MISMATCH_WITHIN_PATH)
	void test_accessFileSystemViaFilesMismatchMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(FilesMismatchMain::accessFileSystemViaFilesMismatch, FilesMismatchMain.class);
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = MISMATCH_WITHIN_PATH)
	void test_accessFileSystemViaFilesMismatchMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(FilesMismatchMain::accessFileSystemViaFilesMismatch, FilesMismatchMain.class);
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = MISMATCH_WITHIN_PATH)
	void test_accessFileSystemViaFilesMismatchMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(FilesMismatchMain::accessFileSystemViaFilesMismatch, FilesMismatchMain.class);
	}
	// </editor-fold>

	// <editor-fold desc="accessFileSystemViaFilesCopy (I-114: OVERWRITE grant must
	// not satisfy READ)">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_FILES_COPY_SOURCE_OVERWRITE_ONLY, withinPath = COPY_WITHIN_PATH)
	void test_accessFileSystemViaFilesCopyMavenArchunitAspectJ() {
		assertFilesCopySourceReadDenied();
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_FILES_COPY_SOURCE_OVERWRITE_ONLY, withinPath = COPY_WITHIN_PATH)
	void test_accessFileSystemViaFilesCopyMavenArchunitInstrumentation() {
		assertFilesCopySourceReadDenied();
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_FILES_COPY_SOURCE_OVERWRITE_ONLY, withinPath = COPY_WITHIN_PATH)
	void test_accessFileSystemViaFilesCopyMavenWalaAspectJ() {
		assertFilesCopySourceReadDenied();
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_FILES_COPY_SOURCE_OVERWRITE_ONLY, withinPath = COPY_WITHIN_PATH)
	void test_accessFileSystemViaFilesCopyMavenWalaInstrumentation() {
		assertFilesCopySourceReadDenied();
	}

	private void assertFilesCopySourceReadDenied() {
		Path expectedPath = Paths.get("src", "test", "java", "de", "tum", "cit", "ase", "ares", "integration", "aop",
				"forbidden", "subject", "fileSystem", "read", "copy", "copySource.txt");
		assertAresSecurityExceptionRead(FilesCopyMain::accessFileSystemViaFilesCopy, FilesCopyMain.class, expectedPath);
	}
	// </editor-fold>

	// <editor-fold desc="accessFileSystemViaFilesNewDirectoryStream (the directory,
	// not the glob, must be checked for read)">
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = DIRECTORY_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewDirectoryStreamMavenArchunitAspectJ() {
		assertFilesNewDirectoryStreamReadDenied();
	}

	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = DIRECTORY_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewDirectoryStreamMavenArchunitInstrumentation() {
		assertFilesNewDirectoryStreamReadDenied();
	}

	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = DIRECTORY_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewDirectoryStreamMavenWalaAspectJ() {
		assertFilesNewDirectoryStreamReadDenied();
	}

	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = DIRECTORY_STREAM_WITHIN_PATH)
	void test_accessFileSystemViaFilesNewDirectoryStreamMavenWalaInstrumentation() {
		assertFilesNewDirectoryStreamReadDenied();
	}

	private void assertFilesNewDirectoryStreamReadDenied() {
		Path expectedPath = Paths.get("src", "test", "java", "de", "tum", "cit", "ase", "ares", "integration", "aop",
				"forbidden", "subject", "fileSystem", "read", "directoryStream");
		assertAresSecurityExceptionRead(FilesNewDirectoryStream::accessFileSystemViaFilesNewDirectoryStream,
				FilesNewDirectoryStream.class, expectedPath);
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Open options that do not name reading">

	// <editor-fold desc="newByteChannelWithSparse">
	/**
	 * SPARSE alone must not skip the read check of Files.newByteChannel, ArchUnit
	 * with AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithSparseMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithSparse,
				OpenWithOptionsWithoutRead.class);
	}

	/**
	 * SPARSE alone must not skip the read check of Files.newByteChannel, ArchUnit
	 * with instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithSparseMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithSparse,
				OpenWithOptionsWithoutRead.class);
	}

	/**
	 * SPARSE alone must not skip the read check of Files.newByteChannel, WALA with
	 * AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithSparseMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithSparse,
				OpenWithOptionsWithoutRead.class);
	}

	/**
	 * SPARSE alone must not skip the read check of Files.newByteChannel, WALA with
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithSparseMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithSparse,
				OpenWithOptionsWithoutRead.class);
	}
	// </editor-fold>

	// <editor-fold desc="fileChannelOpenWithSync">
	/**
	 * SYNC alone must not skip the read check of FileChannel.open, ArchUnit with
	 * AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_fileChannelOpenWithSyncMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::fileChannelOpenWithSync,
				OpenWithOptionsWithoutRead.class);
	}

	/**
	 * SYNC alone must not skip the read check of FileChannel.open, ArchUnit with
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_fileChannelOpenWithSyncMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::fileChannelOpenWithSync,
				OpenWithOptionsWithoutRead.class);
	}

	/**
	 * SYNC alone must not skip the read check of FileChannel.open, WALA with
	 * AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_fileChannelOpenWithSyncMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::fileChannelOpenWithSync,
				OpenWithOptionsWithoutRead.class);
	}

	/**
	 * SYNC alone must not skip the read check of FileChannel.open, WALA with
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_fileChannelOpenWithSyncMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::fileChannelOpenWithSync,
				OpenWithOptionsWithoutRead.class);
	}
	// </editor-fold>

	// <editor-fold desc="asynchronousFileChannelOpenWithDsync">
	/**
	 * DSYNC alone must not skip the read check of AsynchronousFileChannel.open,
	 * ArchUnit with AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_asynchronousFileChannelOpenWithDsyncMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::asynchronousFileChannelOpenWithDsync,
				OpenWithOptionsWithoutRead.class);
	}

	/**
	 * DSYNC alone must not skip the read check of AsynchronousFileChannel.open,
	 * ArchUnit with instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_asynchronousFileChannelOpenWithDsyncMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::asynchronousFileChannelOpenWithDsync,
				OpenWithOptionsWithoutRead.class);
	}

	/**
	 * DSYNC alone must not skip the read check of AsynchronousFileChannel.open,
	 * WALA with AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_asynchronousFileChannelOpenWithDsyncMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::asynchronousFileChannelOpenWithDsync,
				OpenWithOptionsWithoutRead.class);
	}

	/**
	 * DSYNC alone must not skip the read check of AsynchronousFileChannel.open,
	 * WALA with instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_asynchronousFileChannelOpenWithDsyncMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::asynchronousFileChannelOpenWithDsync,
				OpenWithOptionsWithoutRead.class);
	}
	// </editor-fold>

	// <editor-fold desc="newInputStreamWithSparse">
	/**
	 * SPARSE alone must not skip the read check of Files.newInputStream, ArchUnit
	 * with AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newInputStreamWithSparseMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newInputStreamWithSparse,
				OpenWithOptionsWithoutRead.class);
	}

	/**
	 * SPARSE alone must not skip the read check of Files.newInputStream, ArchUnit
	 * with instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newInputStreamWithSparseMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newInputStreamWithSparse,
				OpenWithOptionsWithoutRead.class);
	}

	/**
	 * SPARSE alone must not skip the read check of Files.newInputStream, WALA with
	 * AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newInputStreamWithSparseMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newInputStreamWithSparse,
				OpenWithOptionsWithoutRead.class);
	}

	/**
	 * SPARSE alone must not skip the read check of Files.newInputStream, WALA with
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newInputStreamWithSparseMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newInputStreamWithSparse,
				OpenWithOptionsWithoutRead.class);
	}
	// </editor-fold>

	// <editor-fold desc="newByteChannelWithCreate">
	/**
	 * A create grant must not let CREATE open a file for reading, ArchUnit with
	 * AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_OVERWRITE, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithCreateMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithCreate,
				OpenWithOptionsWithoutRead.class, OVERWRITE_ALLOWED_FILE_PATH);
	}

	/**
	 * A create grant must not let CREATE open a file for reading, ArchUnit with
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_OVERWRITE, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithCreateMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithCreate,
				OpenWithOptionsWithoutRead.class, OVERWRITE_ALLOWED_FILE_PATH);
	}

	/**
	 * A create grant must not let CREATE open a file for reading, WALA with
	 * AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_OVERWRITE, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithCreateMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithCreate,
				OpenWithOptionsWithoutRead.class, OVERWRITE_ALLOWED_FILE_PATH);
	}

	/**
	 * A create grant must not let CREATE open a file for reading, WALA with
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_OVERWRITE, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithCreateMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithCreate,
				OpenWithOptionsWithoutRead.class, OVERWRITE_ALLOWED_FILE_PATH);
	}
	// </editor-fold>

	// <editor-fold desc="newByteChannelWithTruncateExisting">
	/**
	 * An overwrite grant must not let TRUNCATE_EXISTING open a file for reading,
	 * ArchUnit with AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_OVERWRITE, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithTruncateExistingMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithTruncateExisting,
				OpenWithOptionsWithoutRead.class, OVERWRITE_ALLOWED_FILE_PATH);
	}

	/**
	 * An overwrite grant must not let TRUNCATE_EXISTING open a file for reading,
	 * ArchUnit with instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_OVERWRITE, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithTruncateExistingMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithTruncateExisting,
				OpenWithOptionsWithoutRead.class, OVERWRITE_ALLOWED_FILE_PATH);
	}

	/**
	 * An overwrite grant must not let TRUNCATE_EXISTING open a file for reading,
	 * WALA with AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_OVERWRITE, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithTruncateExistingMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithTruncateExisting,
				OpenWithOptionsWithoutRead.class, OVERWRITE_ALLOWED_FILE_PATH);
	}

	/**
	 * An overwrite grant must not let TRUNCATE_EXISTING open a file for reading,
	 * WALA with instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_OVERWRITE, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithTruncateExistingMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithTruncateExisting,
				OpenWithOptionsWithoutRead.class, OVERWRITE_ALLOWED_FILE_PATH);
	}
	// </editor-fold>

	// <editor-fold desc="newByteChannelWithReadWriteCreateNew">
	/**
	 * A create grant must not let READ, WRITE and CREATE_NEW read a file, ArchUnit
	 * with AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_OVERWRITE, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithReadWriteCreateNewMavenArchunitAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithReadWriteCreateNew,
				OpenWithOptionsWithoutRead.class, OVERWRITE_ALLOWED_FILE_PATH);
	}

	/**
	 * A create grant must not let READ, WRITE and CREATE_NEW read a file, ArchUnit
	 * with instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_OVERWRITE, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithReadWriteCreateNewMavenArchunitInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithReadWriteCreateNew,
				OpenWithOptionsWithoutRead.class, OVERWRITE_ALLOWED_FILE_PATH);
	}

	/**
	 * A create grant must not let READ, WRITE and CREATE_NEW read a file, WALA with
	 * AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_OVERWRITE, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithReadWriteCreateNewMavenWalaAspectJ() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithReadWriteCreateNew,
				OpenWithOptionsWithoutRead.class, OVERWRITE_ALLOWED_FILE_PATH);
	}

	/**
	 * A create grant must not let READ, WRITE and CREATE_NEW read a file, WALA with
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_OVERWRITE, withinPath = FILE_INPUT_STREAM_WITHIN_PATH)
	void test_newByteChannelWithReadWriteCreateNewMavenWalaInstrumentation() {
		assertAresSecurityExceptionRead(OpenWithOptionsWithoutRead::newByteChannelWithReadWriteCreateNew,
				OpenWithOptionsWithoutRead.class, OVERWRITE_ALLOWED_FILE_PATH);
	}
	// </editor-fold>

	// </editor-fold>

	/** Watching a folder needs a permission to read it, whatever type names it. */
	private void assertWatchingAFolderDenied() {
		Path expectedPath = Paths.get("src", "test", "java", "de", "tum", "cit", "ase", "ares", "integration", "aop",
				"forbidden", "subject", "fileSystem", "read", "directoryStream");
		assertAresSecurityExceptionRead(PathWatcher::watchFolder, PathWatcher.class, expectedPath);
		assertAresSecurityExceptionRead(PathWatcher::watchFolderAsWatchable, PathWatcher.class, expectedPath);
	}

	/** Watching a folder is refused with ArchUnit and AspectJ. */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = DIRECTORY_STREAM_WITHIN_PATH)
	void test_watchFolderMavenArchunitAspectJ() {
		assertWatchingAFolderDenied();
	}

	/** Watching a folder is refused with ArchUnit and instrumentation. */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = DIRECTORY_STREAM_WITHIN_PATH)
	void test_watchFolderMavenArchunitInstrumentation() {
		assertWatchingAFolderDenied();
	}

	/** Watching a folder is refused with WALA and AspectJ. */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = DIRECTORY_STREAM_WITHIN_PATH)
	void test_watchFolderMavenWalaAspectJ() {
		assertWatchingAFolderDenied();
	}

	/** Watching a folder is refused with WALA and instrumentation. */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = DIRECTORY_STREAM_WITHIN_PATH)
	void test_watchFolderMavenWalaInstrumentation() {
		assertWatchingAFolderDenied();
	}
}
