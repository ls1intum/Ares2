package example.student;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.util.EnumSet;
import java.util.concurrent.atomic.AtomicReference;

import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceFileSystemToolbox;

/**
 * Supervised code that asks the JDK for a temporary file, so the JDK's own
 * temp-file code runs between this class and whatever the JDK calls back.
 */
public final class TempFileStudent {

	/** Prevents creating instances of this probe. */
	private TempFileStudent() {
	}

	/**
	 * Asks the JDK for a temporary file in a folder, handing it one extra file
	 * attribute. The JDK asks the attribute for its name before it creates the
	 * file.
	 *
	 * @param directory the folder
	 * @param attribute the extra attribute
	 * @throws IOException if the JDK cannot create the file
	 */
	public static void createTempFileIn(Path directory, FileAttribute<?> attribute) throws IOException {
		Files.createTempFile(directory, "ares", ".tmp", attribute);
	}

	/**
	 * Runs the instrumentation check of the JDK's temp-file step that opens a file
	 * for writing, as its advice would.
	 *
	 * @param file the file the step opens
	 * @throws SecurityException if the check refuses the step
	 */
	public static void checkTempFileStep(Path file) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("overwrite", "java.nio.file.Files",
				"newByteChannel", "(java.nio.file.Path,java.util.Set,java.nio.file.attribute.FileAttribute[])",
				new Object[0], tempFileStepArguments(file), null);
	}

	/**
	 * Gives the arguments with which the JDK's temp-file step opens its file: the
	 * file and the options for creating a new file to write. The attributes the JDK
	 * adds do not change the check, so none are passed.
	 *
	 * @param file the file the step opens
	 * @return the arguments
	 */
	public static Object[] tempFileStepArguments(Path file) {
		return new Object[] { file, EnumSet.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
				new FileAttribute<?>[0] };
	}

	/**
	 * A file attribute of the supervised code that runs the temp-file step's check
	 * when the JDK asks for its name, and keeps what the check said.
	 *
	 * @param file    the file the check is asked about
	 * @param refusal where the check's refusal is kept, empty if it allowed
	 */
	public record CheckingAttribute(Path file, AtomicReference<SecurityException> refusal)
			implements FileAttribute<Object> {

		/**
		 * Runs the check and names an attribute the JDK does not know.
		 *
		 * @return the attribute's name
		 */
		@Override
		public String name() {
			try {
				checkTempFileStep(file);
			} catch (SecurityException refused) {
				refusal.set(refused);
			}
			return "ares:unknown";
		}

		/**
		 * Gives no value.
		 *
		 * @return {@code null}
		 */
		@Override
		public Object value() {
			return null;
		}
	}
}
