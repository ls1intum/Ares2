package de.tum.cit.ase.ares.api.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.annotation.Annotation;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.AnnotatedElement;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks which {@code @Policy} applies to a test, and that an active one naming
 * no file is refused only when it hides a farther policy file.
 */
class ConfigurationUtilsFindPolicyTest {

	/** A policy file the fixtures name; it is not read here. */
	private static final String FILE = "src/test/resources/de/tum/cit/ase/ares/api/internal/strictTimeouts/PolicyStrictTimeoutsOnly.yaml";

	/** The folder of the compiled code the blank fixtures name. */
	private static final String CODE = "classes/example";

	/** Has no policy anywhere above its methods. */
	static class WithoutFartherPolicy {

		/** Has an active policy naming only the folder of the code. */
		@Policy(withinPath = CODE)
		void blank() {
		}
	}

	/** Names a policy file on the class. */
	@Policy(FILE)
	static class ClassPolicy {

		/** Has an active policy naming only the folder of the code. */
		@Policy(withinPath = CODE)
		void blank() {
		}

		/** Names its own policy file. */
		@Policy(FILE)
		void ownFile() {
		}

		/** Has a deactivated policy without a file. */
		@Policy(activated = false)
		void deactivatedBlank() {
		}

		/** Has no policy of its own. */
		void plain() {
		}
	}

	/** Names a policy file on the class that encloses its nested class. */
	@Policy(FILE)
	static class EnclosingPolicy {

		/** Has no policy of its own. */
		static class Nested {

			/** Has an active policy naming only the folder of the code. */
			@Policy(withinPath = CODE)
			void blank() {
			}
		}
	}

	/** Inherits the policy file of {@link ClassPolicy} but names none itself. */
	@Policy(withinPath = CODE)
	static class InheritingBlank extends ClassPolicy {

		/** Has no policy of its own. */
		void own() {
		}
	}

	/** Has a deactivated policy that names a file on the class. */
	@Policy(value = FILE, activated = false)
	static class DeactivatedClassPolicy {

		/** Has an active policy naming only the folder of the code. */
		@Policy(withinPath = CODE)
		void blank() {
		}
	}

	/**
	 * Names a policy file around two classes that each declare the same blank
	 * policy.
	 */
	@Policy(FILE)
	static class OuterAroundTwins {

		/** Declares a blank policy. */
		@Policy(withinPath = CODE)
		static class TwinBase {
		}

		/** Declares the same blank policy as its superclass. */
		@Policy(withinPath = CODE)
		static class Twin extends TwinBase {

			/** Has no policy of its own. */
			void own() {
			}
		}
	}

	/** Carries a policy file as a meta-annotation. */
	@Retention(RetentionPolicy.RUNTIME)
	@Target(ElementType.TYPE)
	@Policy(FILE)
	@interface FilePolicy {
	}

	/** Carries a blank policy directly and a policy file through an annotation. */
	@Policy(withinPath = CODE)
	@FilePolicy
	static class BlankAndMetaFileOnOneClass {

		/** Has no policy of its own. */
		void own() {
		}
	}

	/** Carries a deactivated policy. */
	@Retention(RetentionPolicy.RUNTIME)
	@Target(ElementType.ANNOTATION_TYPE)
	@Policy(activated = false)
	@interface Off {
	}

	/** Carries a deactivated policy through {@link Off}. */
	@Retention(RetentionPolicy.RUNTIME)
	@Target(ElementType.ANNOTATION_TYPE)
	@Off
	@interface Branch {
	}

	/** Carries a blank policy, whatever its value. */
	@Retention(RetentionPolicy.RUNTIME)
	@Target(ElementType.ANNOTATION_TYPE)
	@Policy(withinPath = CODE)
	@interface Shared {

		/**
		 * Tells one use apart from another.
		 *
		 * @return the number of this use.
		 */
		int value();
	}

	/** Carries {@link Shared} with the value 1. */
	@Retention(RetentionPolicy.RUNTIME)
	@Target(ElementType.TYPE)
	@Shared(1)
	@interface LeftShared {
	}

	/** Carries {@link Shared} with the value 2. */
	@Retention(RetentionPolicy.RUNTIME)
	@Target(ElementType.TYPE)
	@Shared(2)
	@interface RightShared {
	}

	/** Reaches {@link Shared} through two different uses of it. */
	@LeftShared
	@RightShared
	static class SharedTwice {
	}

	/** The top of a diamond of interfaces. */
	interface Top {
	}

	/** The left side of the diamond. */
	interface Left extends Top {
	}

	/** The right side of the diamond. */
	interface Right extends Top {
	}

	/** A superclass that reaches the top of the diamond once more. */
	static class DiamondBase implements Top {
	}

	/** Reaches the top of the diamond on three paths. */
	static class Diamond extends DiamondBase implements Left, Right {
	}

	/** Names a policy file on an interface. */
	@Policy(FILE)
	interface FilePolicyInterface {
	}

	/** Switches Ares off on an interface. */
	@Policy(activated = false)
	interface DeactivatedInterface {
	}

	/** Declares a blank policy and takes a policy file from its interface. */
	@Policy(withinPath = CODE)
	static class BlankClassWithFileInterface implements FilePolicyInterface {

		/** Has no policy of its own. */
		void own() {
		}
	}

	/** Takes a policy file from its interface alone. */
	static class FileInterfaceOnly implements FilePolicyInterface {

		/** Has an active policy naming only the folder of the code. */
		@Policy(withinPath = CODE)
		void blank() {
		}
	}

	/**
	 * Takes a policy file from its superclass, but its interface, searched first,
	 * switches Ares off.
	 */
	static class DeactivatedInterfaceBeforeSuperclassFile extends ClassPolicy implements DeactivatedInterface {

		/** Has an active policy naming only the folder of the code. */
		@Policy(withinPath = CODE)
		void blankHere() {
		}
	}

	/** Names a policy file below a class that names none. */
	@Policy(FILE)
	static class OuterFile {

		/** Has an active policy naming only the folder of the code. */
		@Policy(withinPath = CODE)
		static class MiddleBlank {

			/** Has an active policy naming only the folder of the code. */
			@Policy(withinPath = CODE)
			void blank() {
			}
		}
	}

	/**
	 * A blank policy with nothing farther still applies, as the policy-free one.
	 */
	@Test
	void aBlankPolicyWithoutAFartherOneApplies() throws Exception {
		assertThat(ConfigurationUtils.findPolicy(TestContextFixtures.of(WithoutFartherPolicy.class, "blank")))
				.hasValueSatisfying(policy -> assertThat(policy.withinPath()).isEqualTo(CODE));
	}

	/** The class policy applies to a method without its own. */
	@Test
	void theClassPolicyAppliesToAMethodWithoutItsOwn() throws Exception {
		assertThat(ConfigurationUtils.findPolicy(TestContextFixtures.of(ClassPolicy.class, "plain")))
				.hasValueSatisfying(policy -> assertThat(policy.value()).isEqualTo(FILE));
	}

	/** A method naming its own file wins over the class policy. */
	@Test
	void aMethodPolicyNamingAFileWins() throws Exception {
		assertThat(ConfigurationUtils.findPolicy(TestContextFixtures.of(ClassPolicy.class, "ownFile")))
				.hasValueSatisfying(policy -> assertThat(policy.value()).isEqualTo(FILE));
	}

	/** A deactivated method policy without a file still switches Ares off. */
	@Test
	void aDeactivatedBlankPolicyIsNotRefused() throws Exception {
		assertThat(ConfigurationUtils.findPolicy(TestContextFixtures.of(ClassPolicy.class, "deactivatedBlank")))
				.hasValueSatisfying(policy -> assertThat(policy.activated()).isFalse());
	}

	/** A blank policy hiding a deactivated one hides no file and applies. */
	@Test
	void aBlankPolicyOverADeactivatedOneApplies() throws Exception {
		assertThat(ConfigurationUtils.findPolicy(TestContextFixtures.of(DeactivatedClassPolicy.class, "blank")))
				.hasValueSatisfying(policy -> assertThat(policy.activated()).isTrue());
	}

	/** A blank method policy hiding the class's file is refused, naming both. */
	@Test
	void aBlankMethodPolicyHidingTheClassFileIsRefused() throws Exception {
		assertRefused(TestContextFixtures.of(ClassPolicy.class, "blank"), ClassPolicy.class.getName() + "#blank",
				ClassPolicy.class.getName());
	}

	/** A blank method policy hiding the enclosing class's file is refused. */
	@Test
	void aBlankPolicyHidingTheEnclosingFileIsRefused() throws Exception {
		assertRefused(TestContextFixtures.of(EnclosingPolicy.Nested.class, "blank"),
				EnclosingPolicy.Nested.class.getName() + "#blank", EnclosingPolicy.class.getName());
	}

	/** A blank class policy hiding its superclass's file is refused. */
	@Test
	void aBlankClassPolicyHidingTheInheritedFileIsRefused() throws Exception {
		assertRefused(TestContextFixtures.of(InheritingBlank.class, "own"), InheritingBlank.class.getName(),
				ClassPolicy.class.getName());
	}

	/**
	 * A class declaring the same blank policy as its superclass is named itself,
	 * since its own declaration is the nearer one.
	 */
	@Test
	void aClassDeclaringTheSameBlankPolicyAsItsSuperclassIsNamed() throws Exception {
		assertRefused(TestContextFixtures.of(OuterAroundTwins.Twin.class, "own"), OuterAroundTwins.Twin.class.getName(),
				OuterAroundTwins.class.getName());
	}

	/**
	 * A blank policy hiding a policy file that the same class carries through an
	 * annotation is refused.
	 */
	@Test
	void aBlankPolicyHidingAMetaAnnotatedFileOnTheSameClassIsRefused() throws Exception {
		assertRefused(TestContextFixtures.of(BlankAndMetaFileOnOneClass.class, "own"),
				BlankAndMetaFileOnOneClass.class.getName(), BlankAndMetaFileOnOneClass.class.getName());
	}

	/**
	 * An element's own annotations are not read while its direct policy decides.
	 */
	@Test
	void anElementsAnnotationsAreNotReadWhileItsDirectPolicyDecides() throws Exception {
		Policy blank = WithoutFartherPolicy.class.getDeclaredMethod("blank").getAnnotation(Policy.class);
		AnnotatedElement element = mock(AnnotatedElement.class);
		when(element.getDeclaredAnnotation(Policy.class)).thenReturn(blank);
		when(element.getDeclaredAnnotations()).thenThrow(new AssertionError("the annotations were read"));

		assertThat(ConfigurationUtils.policiesOn(element).findFirst()).containsSame(blank);
	}

	/** A later annotation is not looked at once an earlier one carries a policy. */
	@Test
	void aLaterAnnotationIsNotLookedAtOnceAnEarlierOneCarriesAPolicy() {
		Annotation branch = mock(Annotation.class);
		doReturn(Branch.class).when(branch).annotationType();
		Annotation later = mock(Annotation.class);
		AnnotatedElement element = mock(AnnotatedElement.class);
		when(element.getDeclaredAnnotations()).thenReturn(new Annotation[] { branch, later });

		assertThat(Stream.of(element).flatMap(ConfigurationUtils::policiesOn).findFirst())
				.hasValueSatisfying(policy -> assertThat(policy.activated()).isFalse());
		verify(later, never()).annotationType();
	}

	/**
	 * Two uses of one annotation with different values are each searched, as JUnit
	 * tracks the uses it has searched rather than their types.
	 */
	@Test
	void twoUsesOfOneAnnotationAreEachSearched() {
		assertThat(ConfigurationUtils.policiesOn(SharedTwice.class)).hasSize(2);
	}

	/**
	 * Types are searched in JUnit's order, interfaces before the superclass, and a
	 * type reached on several paths is met once, at its first place.
	 */
	@Test
	void aDiamondIsSearchedInJUnitsOrderVisitingEachTypeOnce() {
		assertThat(ConfigurationUtils.typesInSearchOrder(Diamond.class)).containsExactly(Diamond.class, Left.class,
				Top.class, Right.class, DiamondBase.class);
	}

	/** A blank class policy hiding its interface's file is refused, naming both. */
	@Test
	void aBlankClassPolicyHidingAnInterfaceFileIsRefused() throws Exception {
		assertRefused(TestContextFixtures.of(BlankClassWithFileInterface.class, "own"),
				BlankClassWithFileInterface.class.getName(), FilePolicyInterface.class.getName());
	}

	/**
	 * A blank method policy hiding the file of its class's interface is refused.
	 */
	@Test
	void aBlankMethodPolicyHidingAnInterfaceFileIsRefused() throws Exception {
		assertRefused(TestContextFixtures.of(FileInterfaceOnly.class, "blank"),
				FileInterfaceOnly.class.getName() + "#blank", FilePolicyInterface.class.getName());
	}

	/**
	 * A deactivated interface policy is met before the superclass's file, as the
	 * nearest-wins search meets them, so the blank method policy hides no file.
	 */
	@Test
	void aDeactivatedInterfacePolicyBeforeASuperclassFileIsNotRefused() throws Exception {
		assertThat(ConfigurationUtils
				.findPolicy(TestContextFixtures.of(DeactivatedInterfaceBeforeSuperclassFile.class, "blankHere")))
						.hasValueSatisfying(policy -> assertThat(policy.withinPath()).isEqualTo(CODE));
	}

	/** Blank policies in between do not stop the search for a hidden file. */
	@Test
	void aFileBehindSeveralBlankPoliciesIsFound() throws Exception {
		assertRefused(TestContextFixtures.of(OuterFile.MiddleBlank.class, "blank"),
				OuterFile.MiddleBlank.class.getName() + "#blank", OuterFile.class.getName());
	}

	/**
	 * Checks that finding the policy is refused with the message naming the blank
	 * policy's place, the hidden file and that file's place.
	 *
	 * @param context the test context.
	 * @param blankAt where the blank policy sits.
	 * @param fileAt  where the hidden policy sits.
	 */
	private static void assertRefused(TestContext context, String blankAt, String fileAt) {
		assertThatThrownBy(() -> ConfigurationUtils.findPolicy(context)).isInstanceOf(SecurityException.class)
				.hasMessage(Messages.localized("security.policy.blank.hides.policy.file", blankAt, FILE, fileAt));
	}
}
