package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.AbstractCollection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;

import example.student.InstrumentationSecurityProbe;

/**
 * Checks the advice of the JDK methods that open a file with an option set, and
 * the toolbox helpers it calls: the copy of the options, the added
 * {@code CREATE_NEW}, and what the check is given.
 */
class JavaInstrumentationOpenWithOptionSetMethodAdviceTest {

	/**
	 * A collection that fails the test whenever it is walked.
	 */
	private static final class UnwalkableCollection extends AbstractCollection<Object> {

		/**
		 * Fails the test.
		 *
		 * @return never
		 */
		@Override
		public Iterator<Object> iterator() {
			throw new AssertionError("a collection the code made was walked");
		}

		/**
		 * Returns a size without walking.
		 *
		 * @return one
		 */
		@Override
		public int size() {
			return 1;
		}
	}

	/**
	 * A receiver with one field of each kind.
	 */
	private static final class Receiver {

		/**
		 * A shared field, which the check is not given.
		 */
		private static final String SHARED = "shared";

		/**
		 * The receiver's own field, read only by reflection.
		 */
		final String own = "own";
	}

	/**
	 * Clears any policy before each test.
	 */
	@BeforeEach
	void clearBefore() {
		AOPMode.INSTRUMENTATION.reset();
	}

	/**
	 * Clears the policy a test armed.
	 */
	@AfterEach
	void clearAfter() {
		AOPMode.INSTRUMENTATION.reset();
	}

	/**
	 * The copy of the options is a new plain set with the same elements, and no set
	 * stays none.
	 */
	@Test
	void theCopyIsANewPlainSet() {
		Set<Object> options = Set.of(StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
		Set<Object> copy = JavaInstrumentationAdviceFileSystemToolbox.snapshotOfOpenOptions(options);
		assertThat(copy).isExactlyInstanceOf(HashSet.class).isEqualTo(options).isNotSameAs(options);
		assertThat(JavaInstrumentationAdviceFileSystemToolbox.snapshotOfOpenOptions(null)).isNull();
	}

	/**
	 * The check is given the standard options of the copy alone, without walking
	 * any element, and the caller's arguments stay as they were.
	 */
	@Test
	void theCheckGetsOnlyTheStandardOptionsOfTheCopy() {
		Set<Object> copy = new HashSet<>(
				List.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS, new UnwalkableCollection()));
		Object[] arguments = { Path.of("x"), copy, null };
		Object[] checked = JavaInstrumentationAdviceFileSystemToolbox.withStandardOpenOptions(arguments, copy);
		assertThat(checked[1]).isEqualTo(EnumSet.of(StandardOpenOption.READ));
		assertThat(arguments[1]).isSameAs(copy);
		assertThat(JavaInstrumentationAdviceFileSystemToolbox.withStandardOpenOptions(arguments, null)[1]).isNull();
		assertThat(JavaInstrumentationAdviceFileSystemToolbox.withStandardOpenOptions(null, copy)).isEmpty();
	}

	/**
	 * Without a policy, and for options that create nothing, no {@code CREATE_NEW}
	 * is added.
	 */
	@Test
	void nothingIsAddedWithoutACreateOnlyPolicy() {
		Set<Object> creating = new HashSet<>(List.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE));
		assertThat(JavaInstrumentationAdviceFileSystemToolbox.addCreateNewWhereOnlyCreationIsAllowed(Path.of("x"),
				creating, "java.nio.file.Files", "newByteChannel")).isFalse();
		assertThat(creating).doesNotContain(StandardOpenOption.CREATE_NEW);
		Set<Object> reading = new HashSet<>(List.of(StandardOpenOption.READ));
		assertThat(JavaInstrumentationAdviceFileSystemToolbox.addCreateNewWhereOnlyCreationIsAllowed(Path.of("x"),
				reading, "java.nio.file.Files", "newByteChannel")).isFalse();
		assertThat(JavaInstrumentationAdviceFileSystemToolbox.addCreateNewWhereOnlyCreationIsAllowed(Path.of("x"), null,
				"java.nio.file.Files", "newByteChannel")).isFalse();
	}

	/**
	 * Under a policy that lets only creating happen in a folder, an opening made by
	 * code outside the supervised package is left as it is.
	 *
	 * @param folder the folder
	 */
	@Test
	void anOpeningOutsideTheSupervisedCodeIsLeftAlone(@TempDir Path folder) {
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "aopMode", AOPMode.INSTRUMENTATION.name());
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "restrictedPackage", "example.student");
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "allowedListedClasses", new String[0]);
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "pathsAllowedToBeCreated", new String[] { folder.toString() });
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "pathsAllowedToBeOverwritten", new String[0]);
		Set<Object> creating = new HashSet<>(List.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE));
		assertThat(JavaInstrumentationAdviceFileSystemToolbox.addCreateNewWhereOnlyCreationIsAllowed(
				folder.resolve("new.txt"), creating, "java.nio.file.Files", "newByteChannel")).isFalse();
		assertThat(creating).doesNotContain(StandardOpenOption.CREATE_NEW);
	}

	/**
	 * Under a policy that lets only creating happen in a folder, an opening the
	 * supervised code makes of a missing file there gets {@code CREATE_NEW}; one
	 * inside a running check, of an existing file, or where overwriting is allowed
	 * as well does not.
	 *
	 * @param folder the folder
	 * @throws IOException if the existing file cannot be written
	 */
	@Test
	void onlyASupervisedCreateOnlyOpeningGetsCreateNew(@TempDir Path folder) throws IOException {
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "aopMode", AOPMode.INSTRUMENTATION.name());
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "restrictedPackage", "example.student");
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "allowedListedClasses", new String[0]);
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "pathsAllowedToBeCreated", new String[] { folder.toString() });
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "pathsAllowedToBeOverwritten", new String[0]);
		Path missing = folder.resolve("new.txt");
		Set<Object> created = new HashSet<>(List.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE));
		assertThat(InstrumentationSecurityProbe.addCreateNewAsStudent(missing, created)).isTrue();
		assertThat(created).contains(StandardOpenOption.CREATE_NEW);
		Set<Object> guarded = new HashSet<>(List.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE));
		AdviceSettings.whileACheckRuns(AOPMode.INSTRUMENTATION,
				() -> assertThat(InstrumentationSecurityProbe.addCreateNewAsStudent(missing, guarded)).isFalse());
		Path existing = Files.writeString(folder.resolve("old.txt"), "old");
		assertThat(InstrumentationSecurityProbe.addCreateNewAsStudent(existing,
				new HashSet<>(List.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE)))).isFalse();
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "pathsAllowedToBeOverwritten", new String[] { folder.toString() });
		assertThat(InstrumentationSecurityProbe.addCreateNewAsStudent(missing,
				new HashSet<>(List.of(StandardOpenOption.CREATE, StandardOpenOption.WRITE)))).isFalse();
	}

	/**
	 * Only the JDK's report of an existing file is turned into a refusal; anything
	 * else the opening threw is passed on as it is.
	 */
	@Test
	void onlyAnExistingFileBecomesARefusal() {
		IOException other = new IOException("other");
		assertThat(JavaInstrumentationAdviceFileSystemToolbox.replacementRefusalOr(other, Path.of("x"),
				"java.nio.file.Files", "newByteChannel", "()")).isSameAs(other);
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "restrictedPackage", "example.student");
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "allowedListedClasses", new String[0]);
		AdviceSettings.set(AOPMode.INSTRUMENTATION, "pathsAllowedToBeOverwritten", new String[0]);
		assertThat(JavaInstrumentationAdviceFileSystemToolbox.replacementRefusalOr(new FileAlreadyExistsException("x"),
				Path.of("x"), "java.nio.file.Files", "newByteChannel", "()")).isInstanceOf(SecurityException.class)
						.hasMessageContaining("x");
	}

	/**
	 * The check is given the receiver's own fields, a shared field as empty, and
	 * nothing without a receiver.
	 */
	@Test
	void theReceiverGivesItsOwnFields() {
		assertThat(JavaInstrumentationAdviceFileSystemToolbox.receiverAttributes(null)).isEmpty();
		assertThat(JavaInstrumentationAdviceFileSystemToolbox.receiverAttributes(new Receiver()))
				.containsExactlyInAnyOrder("own", null);
		assertThat(Receiver.SHARED).isEqualTo("shared");
	}

	/**
	 * The advice gives the JDK the copy, checks the call as a read with the
	 * standard options of the copy, and reports that it added nothing without a
	 * policy.
	 */
	@Test
	void theAdviceChecksTheCopy() {
		Set<Object> options = new HashSet<>(List.of(StandardOpenOption.WRITE, new UnwalkableCollection()));
		Object[] arguments = { Path.of("x"), options, null };
		try (MockedStatic<JavaInstrumentationAdviceFileSystemToolbox> toolbox = mockStatic(
				JavaInstrumentationAdviceFileSystemToolbox.class, CALLS_REAL_METHODS)) {
			toolbox.when(() -> JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction(anyString(),
					anyString(), anyString(), anyString(), any(), any(), any())).thenAnswer(call -> null);
			boolean added = JavaInstrumentationOpenWithOptionSetMethodAdvice.onEnter("java.nio.file.Files",
					"newByteChannel", "(java.nio.file.Path,java.util.Set,[Ljava.nio.file.attribute.FileAttribute;)",
					null, Path.of("x"), options, null, arguments);
			assertThat(added).isFalse();
			toolbox.verify(() -> JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction(eq("read"),
					eq("java.nio.file.Files"), eq("newByteChannel"), anyString(), any(),
					argThat(checked -> EnumSet.of(StandardOpenOption.WRITE).equals(checked[1])), isNull()));
		}
	}
}
