package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.Signature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;

/**
 * Checks the helpers with which AspectJ hands an opening a copy of its options,
 * with {@code CREATE_NEW} added where the opening may only create its file.
 */
class JavaAspectJAtomicCreationTest {

	/**
	 * Clears any policy before each test.
	 */
	@BeforeEach
	void clearBefore() {
		AOPMode.ASPECTJ.reset();
	}

	/**
	 * Clears the policy a test armed.
	 */
	@AfterEach
	void clearAfter() {
		AOPMode.ASPECTJ.reset();
	}

	/**
	 * An option array is cloned, an option set copied into a plain set, and
	 * anything else comes back as it is.
	 */
	@Test
	void theOptionsAreAlwaysCopied() {
		OpenOption[] array = { StandardOpenOption.WRITE };
		Object arrayCopy = JavaAspectJFileSystemAdviceDefinitions.optionSnapshot(array);
		assertThat(arrayCopy).isNotSameAs(array).isEqualTo(array);
		Set<OpenOption> set = Set.of(StandardOpenOption.READ);
		Object setCopy = JavaAspectJFileSystemAdviceDefinitions.optionSnapshot(set);
		assertThat(setCopy).isExactlyInstanceOf(HashSet.class).isEqualTo(set).isNotSameAs(set);
		assertThat(JavaAspectJFileSystemAdviceDefinitions.optionSnapshot(null)).isNull();
		assertThat(JavaAspectJFileSystemAdviceDefinitions.optionSnapshot("x")).isEqualTo("x");
	}

	/**
	 * {@code CREATE_NEW} goes into a longer array of options, even where the code
	 * passed an array of a narrower option type, and into the copied set itself.
	 */
	@Test
	void createNewIsAddedToTheCopy() {
		Object array = JavaAspectJFileSystemAdviceDefinitions
				.withCreateNew(new LinkOption[] { LinkOption.NOFOLLOW_LINKS });
		assertThat((OpenOption[]) array).containsExactly(LinkOption.NOFOLLOW_LINKS, StandardOpenOption.CREATE_NEW);
		Set<Object> set = new HashSet<>(List.of(StandardOpenOption.WRITE));
		assertThat(JavaAspectJFileSystemAdviceDefinitions.withCreateNew(set)).isSameAs(set);
		assertThat(set).contains(StandardOpenOption.CREATE_NEW);
	}

	/**
	 * Without a policy no opening needs {@code CREATE_NEW}, nor does one whose
	 * options create nothing or that has no options at all.
	 */
	@Test
	void nothingIsAddedWithoutACreateOnlyPolicy() {
		JoinPoint joinPoint = mock(JoinPoint.class);
		Signature signature = mock(Signature.class);
		when(joinPoint.getSignature()).thenReturn(signature);
		when(signature.getName()).thenReturn("write");
		when(signature.getDeclaringTypeName()).thenReturn("java.nio.file.Files");
		assertThat(
				JavaAspectJFileSystemAdviceDefinitions.needsAtomicCreation(joinPoint, Path.of("x"), new OpenOption[0]))
						.isFalse();
		assertThat(JavaAspectJFileSystemAdviceDefinitions.needsAtomicCreation(joinPoint, Path.of("x"),
				new HashSet<>(List.of(StandardOpenOption.READ)))).isFalse();
		assertThat(JavaAspectJFileSystemAdviceDefinitions.needsAtomicCreation(joinPoint, Path.of("x"), null)).isFalse();
	}

	/**
	 * The around advices copy the options only while Ares enforces a policy with
	 * AspectJ, so an instrumentation run leaves the code's options to its own
	 * advice.
	 */
	@Test
	void theOptionsAreCopiedOnlyUnderAspectJ() {
		assertThat(JavaAspectJFileSystemAdviceDefinitions.optionsAreCopied()).isFalse();
		AdviceSettings.set(AOPMode.ASPECTJ, "aopMode", AOPMode.INSTRUMENTATION.name());
		assertThat(JavaAspectJFileSystemAdviceDefinitions.optionsAreCopied()).isFalse();
		AdviceSettings.set(AOPMode.ASPECTJ, "aopMode", AOPMode.ASPECTJ.name());
		assertThat(JavaAspectJFileSystemAdviceDefinitions.optionsAreCopied()).isTrue();
	}

	/**
	 * A nested opening hands back the note of the copy it replaced, and the outer
	 * opening clears the note once it returns.
	 */
	@Test
	void theNoteOfTheCopyIsPutBack() {
		Object outer = new HashSet<>();
		Object inner = new HashSet<>();
		Object[] none = JavaAspectJFileSystemAdviceDefinitions.noteOptionSetCopy(outer, "outer copy");
		Object[] replaced = JavaAspectJFileSystemAdviceDefinitions.noteOptionSetCopy(inner, "inner copy");
		assertThat(none).isNull();
		assertThat(replaced).containsExactly(outer, "outer copy");
		JavaAspectJFileSystemAdviceDefinitions.restoreOptionSetCopy(replaced);
		assertThat(JavaAspectJFileSystemAdviceDefinitions.noteOptionSetCopy(inner, "again")).containsExactly(outer,
				"outer copy");
		JavaAspectJFileSystemAdviceDefinitions.restoreOptionSetCopy(null);
		assertThat(JavaAspectJFileSystemAdviceDefinitions.noteOptionSetCopy(inner, "last")).isNull();
		JavaAspectJFileSystemAdviceDefinitions.restoreOptionSetCopy(null);
	}
}
