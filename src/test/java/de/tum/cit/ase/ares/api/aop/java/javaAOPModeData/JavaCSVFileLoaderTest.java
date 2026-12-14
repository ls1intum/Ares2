package de.tum.cit.ase.ares.api.aop.java.javaAOPModeData;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.opencsv.exceptions.CsvException;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.architecture.ArchitectureMode;
import de.tum.cit.ase.ares.api.util.FileTools;

public class JavaCSVFileLoaderTest {

	@TempDir
	Path tempDir;

	@Test
	public void testLoadCopyDataSuccess() throws IOException, CsvException {
		// Create a dummy CSV with header and one data row
		Path csvPath = tempDir.resolve("dummyCopy.csv");
		File csvFile = csvPath.toFile();
		try (BufferedWriter writer = new BufferedWriter(new FileWriter(csvFile))) {
			writer.write("srcFile,targetDir\n");
			writer.write("Example.java,output/");
		}

		JavaCSVFileLoader loader = new JavaCSVFileLoader() {
			@Override
			public File getCopyPaths(ArchitectureMode mode, boolean formatStringFileRequested) {
				return csvFile;
			}
		};

		List<List<String>> rows = loader.loadCopyData(ArchitectureMode.ARCHUNIT, false);
		Assertions.assertEquals(1, rows.size());
		// Only data row (header is skipped)
		Assertions.assertEquals(List.of("Example.java", "output/"), rows.get(0));
	}

	@Test
	public void testLoadCopyDataFileNotFoundExplicit() {
		// Use a non-existent file
		File missing = tempDir.resolve("no-such.csv").toFile();
		JavaCSVFileLoader loader = new JavaCSVFileLoader() {
			@Override
			public File getCopyPaths(AOPMode mode, boolean formatStringFileRequested) {
				return missing;
			}
		};
		Assertions.assertThrows(IOException.class, () -> loader.loadCopyData(AOPMode.ASPECTJ, true),
				"Expected IOException for missing file");
	}

	@Test
	public void testLoadCopyDataMalformed() throws IOException {
		// Create a malformed CSV (unclosed quote)
		Path csvPath = tempDir.resolve("malformedCopy.csv");
		File csvFile = csvPath.toFile();
		try (BufferedWriter writer = new BufferedWriter(new FileWriter(csvFile))) {
			writer.write("col1,col2\n");
			writer.write("\"bad,entry"); // missing closing quote
		}

		JavaCSVFileLoader loader = new JavaCSVFileLoader() {
			@Override
			public File getCopyPaths(ArchitectureMode mode, boolean formatStringFileRequested) {
				return csvFile;
			}
		};

		Assertions.assertThrows(com.opencsv.exceptions.CsvMalformedLineException.class,
				() -> loader.loadCopyData(ArchitectureMode.WALA, false), "Expected CsvException for malformed content");
	}

	@Test
	public void testLoadEditDataSuccess() throws IOException, CsvException {
		// Create a dummy CSV with header and one data row
		Path csvPath = tempDir.resolve("dummyEdit.csv");
		File csvFile = csvPath.toFile();
		try (BufferedWriter writer = new BufferedWriter(new FileWriter(csvFile))) {
			writer.write("fileToEdit,editInstruction\n");
			writer.write("Example.java,replaceText");
		}

		JavaCSVFileLoader loader = new JavaCSVFileLoader() {
			@Override
			public File getEditPaths(AOPMode mode) {
				return csvFile;
			}
		};

		List<List<String>> rows = loader.loadEditData(AOPMode.INSTRUMENTATION);
		Assertions.assertEquals(1, rows.size());
		// Only data row (header is skipped)
		Assertions.assertEquals(List.of("Example.java", "replaceText"), rows.get(0));
	}

	@Test
	public void testLoadEditDataFileNotFoundExplicit() {
		// Use a non-existent file
		File missing = tempDir.resolve("no-edit.csv").toFile();
		JavaCSVFileLoader loader = new JavaCSVFileLoader() {
			@Override
			public File getEditPaths(ArchitectureMode mode) {
				return missing;
			}
		};
		Assertions.assertThrows(IOException.class, () -> loader.loadEditData(ArchitectureMode.ARCHUNIT),
				"Expected IOException for missing file");
	}

	@Test
	public void testLoadEditDataMalformed() throws IOException {
		// Create a malformed CSV (unclosed quote)
		Path csvPath = tempDir.resolve("malformedEdit.csv");
		File csvFile = csvPath.toFile();
		try (BufferedWriter writer = new BufferedWriter(new FileWriter(csvFile))) {
			writer.write("colA,colB\n");
			writer.write("\"bad,entry");
		}

		JavaCSVFileLoader loader = new JavaCSVFileLoader() {
			@Override
			public File getEditPaths(AOPMode mode) {
				return csvFile;
			}
		};

		Assertions.assertThrows(com.opencsv.exceptions.CsvMalformedLineException.class,
				() -> loader.loadEditData(AOPMode.ASPECTJ), "Expected CsvException for malformed content");
	}

	/**
	 * Without a template file, the analysis that builds its own call graph also
	 * gets the shared copy list: the shared entries come first, and an entry of the
	 * selected list for a target the shared list already names is left out. With a
	 * template file, only the selected list is used.
	 *
	 * @throws IOException  if a list cannot be written or read
	 * @throws CsvException if a list cannot be parsed
	 */
	@Test
	public void theCallGraphAnalysisAlsoGetsTheSharedList() throws IOException, CsvException {
		List<List<String>> shared = FileTools.readCSVFile(FileTools.readFile(
				FileTools.resolveFileOnSourceDirectory("configuration", "copyFiles", "java", "WalaCopyFiles.csv")));
		Assertions.assertFalse(shared.isEmpty());
		Path csvPath = Files.writeString(tempDir.resolve("specific.csv"), "Source,Value,Target\nown/Shadowed.java,1,"
				+ shared.get(0).get(2) + "\nown/Extra.java,1,ares/api/Extra.java\n");
		JavaCSVFileLoader loader = new JavaCSVFileLoader() {

			/**
			 * Gives the test's own list, whatever is asked for.
			 *
			 * @param mode                      the architecture mode, not used
			 * @param formatStringFileRequested whether the template list is wanted, not
			 *                                  used
			 * @return the test's list
			 */
			@Override
			public File getCopyPaths(ArchitectureMode mode, boolean formatStringFileRequested) {
				return csvPath.toFile();
			}
		};
		List<List<String>> expected = new ArrayList<>(shared);
		expected.add(List.of("own/Extra.java", "1", "ares/api/Extra.java"));
		Assertions.assertEquals(expected, loader.loadCopyData(ArchitectureMode.WALA, false));
		Assertions.assertEquals(2, loader.loadCopyData(ArchitectureMode.WALA, true).size());
	}
}
