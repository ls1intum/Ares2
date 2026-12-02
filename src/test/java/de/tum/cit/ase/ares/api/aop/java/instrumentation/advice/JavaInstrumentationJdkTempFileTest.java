package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;

import example.student.TempFileStudent;
import example.student.TempFileStudent.CheckingAttribute;

/**
 * Checks the pass the instrumentation backend gives the JDK's own temp-file
 * code: a file it opens for writing right inside the fixed default temporary
 * folder needs no rule, as long as no supervised code acts between that code
 * and the check. The JDK asks every extra file attribute for its name while it
 * makes a temporary file, which lets a test run the check at exactly that
 * point. Only systems with Unix permissions ask, so the test is skipped
 * elsewhere.
 */
class JavaInstrumentationJdkTempFileTest {

	/** The setting holding the fixed default temporary folder. */
	private static final String FROZEN = "frozenDefaultTempDirectory";

	/** Puts the fixed default temporary folder back after the test. */
	private Runnable restoreFrozen;

	/** Loads the message texts while nothing is enforced yet. */
	@BeforeAll
	static void warmMessages() {
		JavaInstrumentationAdviceAbstractToolbox.localize("security.advice.illegal.file.execution");
	}

	/**
	 * Enforces a policy for the supervised package that lists no file to overwrite,
	 * and remembers the fixed temporary folder.
	 */
	@BeforeEach
	void enforce() {
		restoreFrozen = AdviceSettings.remember(FROZEN);
		AOPMode.ASPECTJ.reset();
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "aopMode", AOPMode.INSTRUMENTATION.name());
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "restrictedPackage", "example.student");
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "allowedListedClasses", new String[0]);
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "pathsAllowedToBeOverwritten", new String[0]);
	}

	/**
	 * Clears the policy and puts the fixed temporary folder back, also when
	 * clearing fails.
	 */
	@AfterEach
	void restore() {
		try {
			AOPMode.ASPECTJ.reset();
		} finally {
			restoreFrozen.run();
		}
	}

	/**
	 * A file attribute outside the supervised code that runs the check of the
	 * temp-file step itself when the JDK asks for its name.
	 *
	 * @param file    the file the check is asked about
	 * @param refusal where the check's refusal is kept, empty if it allowed
	 */
	private record TrustedAttribute(Path file, AtomicReference<SecurityException> refusal)
			implements FileAttribute<Object> {

		/**
		 * Runs the check and names an attribute the JDK does not know.
		 *
		 * @return the attribute's name
		 */
		@Override
		public String name() {
			try {
				JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("overwrite",
						"java.nio.file.Files", "newByteChannel",
						"(java.nio.file.Path,java.util.Set,java.nio.file.attribute.FileAttribute[])", new Object[0],
						TempFileStudent.tempFileStepArguments(file), null);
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

	/**
	 * A file attribute outside the supervised code that asks the toolbox, when the
	 * JDK asks for its name, whether the JDK's temp-file code is acting. It calls
	 * the toolbox itself, so no helper of another package sits on the call stack.
	 *
	 * @param restrictedPackage the supervised package to ask about
	 * @param answer            where the answer is kept
	 */
	private record AskingAttribute(String restrictedPackage, AtomicReference<Boolean> answer)
			implements FileAttribute<Object> {

		/**
		 * Asks the toolbox and names an attribute the JDK does not know.
		 *
		 * @return the attribute's name
		 */
		@Override
		public String name() {
			try {
				Method helper = JavaInstrumentationAdviceAbstractToolbox.class
						.getDeclaredMethod("isJdkTempFileHelperCallingWithoutStudentCode", String.class);
				helper.setAccessible(true);
				answer.set((Boolean) helper.invoke(null, restrictedPackage));
			} catch (ReflectiveOperationException unreachable) {
				throw new IllegalStateException(unreachable);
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

	/**
	 * Fixes a folder as the default temporary folder, in which no rule lets anyone
	 * create a file, so the step under test passes only by the JDK's own pass.
	 * Skips the test where the JDK asks no attribute for its name.
	 *
	 * @param directory the folder
	 * @return its real path
	 * @throws IOException if the folder cannot be resolved
	 */
	private static Path fixAsTemporaryFolder(Path directory) throws IOException {
		Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
				"the JDK asks file attributes for their names only on systems with Unix permissions");
		Path folder = directory.toRealPath();
		AdviceSettings.set(AOPMode.INSTRUMENTATION, FROZEN, folder.toString());
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "pathsAllowedToBeCreated", new String[0]);
		return folder;
	}

	/**
	 * Lets the supervised code ask the JDK for a temporary file with the given
	 * attribute; the JDK then refuses the unknown attribute.
	 *
	 * @param folder    the folder
	 * @param attribute the attribute
	 */
	private static void createTempFile(Path folder, FileAttribute<?> attribute) {
		assertThatThrownBy(() -> TempFileStudent.createTempFileIn(folder, attribute))
				.isInstanceOf(UnsupportedOperationException.class);
	}

	/**
	 * The JDK's temp-file code may open a file right inside the fixed folder
	 * without a rule; the same step from supervised code directly is refused.
	 *
	 * @param directory the test folder
	 * @throws IOException if the folder cannot be resolved
	 */
	@Test
	void theJdkMayOpenItsTempFileInTheFixedFolder(@TempDir Path directory) throws IOException {
		Path folder = fixAsTemporaryFolder(directory);
		Path file = folder.resolve("ares1.tmp");
		AtomicReference<SecurityException> refusal = new AtomicReference<>();
		createTempFile(folder, new TrustedAttribute(file, refusal));
		assertThat(refusal.get()).isNull();
		assertThatThrownBy(() -> TempFileStudent.checkTempFileStep(file)).isInstanceOf(SecurityException.class)
				.hasMessageContaining(file.toString());
	}

	/**
	 * Supervised code acting between the JDK's temp-file code and the check gets no
	 * pass.
	 *
	 * @param directory the test folder
	 * @throws IOException if the folder cannot be resolved
	 */
	@Test
	void supervisedCodeAboveTheJdkGetsNoPass(@TempDir Path directory) throws IOException {
		Path folder = fixAsTemporaryFolder(directory);
		Path file = folder.resolve("ares1.tmp");
		AtomicReference<SecurityException> refusal = new AtomicReference<>();
		createTempFile(folder, new CheckingAttribute(file, refusal));
		assertThat(refusal.get()).isNotNull().hasMessageContaining(file.toString());
	}

	/**
	 * Only a file right inside the fixed folder passes: neither one in a folder
	 * below it, nor any file once no folder is fixed.
	 *
	 * @param directory the test folder
	 * @throws IOException if the folders cannot be created
	 */
	@Test
	void onlyAFileRightInsideTheFixedFolderPasses(@TempDir Path directory) throws IOException {
		Path folder = fixAsTemporaryFolder(directory);
		Path nested = Files.createDirectory(folder.resolve("nested")).resolve("ares1.tmp");
		AtomicReference<SecurityException> refusal = new AtomicReference<>();
		createTempFile(folder, new TrustedAttribute(nested, refusal));
		assertThat(refusal.get()).isNotNull().hasMessageContaining(nested.toString());
		refusal.set(null);
		AdviceSettings.set(AOPMode.INSTRUMENTATION, FROZEN, null);
		Path granted = Files.createDirectory(folder.resolve("granted"));
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "pathsAllowedToBeCreated", new String[] { granted.toString() });
		createTempFile(granted, new TrustedAttribute(folder.resolve("ares2.tmp"), refusal));
		assertThat(refusal.get()).isNotNull().hasMessageContaining(folder.resolve("ares2.tmp").toString());
	}

	/**
	 * Without the JDK's temp-file code on the call stack, the JDK is not at work,
	 * whoever asks.
	 */
	@Test
	void withoutTheJdkTempFileCodeTheJdkIsNotAtWork() {
		Class<?>[] types = new Class<?>[] { String.class };
		assertThat((Boolean) AdviceSettings.call(JavaInstrumentationAdviceAbstractToolbox.class,
				"isJdkTempFileHelperCallingWithoutStudentCode", types, "example.student")).isFalse();
		assertThat((Boolean) AdviceSettings.call(JavaInstrumentationAdviceAbstractToolbox.class,
				"isJdkTempFileHelperCallingWithoutStudentCode", types, (Object) null)).isFalse();
	}

	/**
	 * The JDK's temp-file code is found below frames of Ares and of code outside
	 * the supervised package, whatever package is supervised, also none.
	 *
	 * @param restrictedPackage the supervised package
	 * @param directory         the test folder
	 * @throws IOException if the folder cannot be resolved
	 */
	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "example.student", "de.tum.cit.ase.ares.api" })
	void theJdkTempFileCodeIsFoundBelowTrustedFrames(String restrictedPackage, @TempDir Path directory)
			throws IOException {
		Path folder = fixAsTemporaryFolder(directory);
		AtomicReference<Boolean> answer = new AtomicReference<>();
		createTempFile(folder, new AskingAttribute(restrictedPackage, answer));
		assertThat(answer.get()).isTrue();
	}
}
