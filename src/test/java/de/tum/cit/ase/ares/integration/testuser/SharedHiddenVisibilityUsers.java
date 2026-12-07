package de.tum.cit.ase.ares.integration.testuser;

import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.Hidden;
import de.tum.cit.ase.ares.api.jupiter.HiddenTest;
import de.tum.cit.ase.ares.api.jupiter.Public;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.testuser.crosspackage.CrossPackageHiddenBases;

/** Mixed test classes exercising composed and inherited hidden methods. */
public final class SharedHiddenVisibilityUsers {

	/** Prevents construction of this fixture holder. */
	private SharedHiddenVisibilityUsers() {
	}

	/** A test annotation that makes a method hidden through a meta annotation. */
	@Retention(RUNTIME)
	@Target(METHOD)
	@Test
	@Hidden
	public @interface ComposedHiddenTest {
	}

	/** A hidden JUnit test inherited by an implementing class. */
	public interface InheritedHiddenTest {

		/** Emits a hidden result through an inherited default test. */
		@HiddenTest
		@Deadline("2000-01-01 00:00")
		default void inheritedHidden() {
		}
	}

	/** Public class with one hidden test declared through a composed annotation. */
	@Public
	@Policy(activated = false)
	public static class Composed {

		/** Shared output must be hidden because the composed method is hidden. */
		@BeforeAll
		static void sharedSetup() {
			System.out.print("SECRET_COMPOSED_SHARED");
		}

		/** A hidden method detected through its composed annotation. */
		@ComposedHiddenTest
		@Deadline("2000-01-01 00:00")
		void hidden() {
		}

		/** A public control method. */
		@PublicTest
		void visible() {
		}
	}

	/** Public class with a hidden test inherited from an interface. */
	@Public
	@Policy(activated = false)
	public static class Interface implements InheritedHiddenTest {

		/** Shared output must be hidden because the interface test is hidden. */
		@BeforeAll
		static void sharedSetup() {
			System.out.print("SECRET_INTERFACE_SHARED");
		}

		/** A public control method. */
		@PublicTest
		void visible() {
		}
	}

	/** A class whose hidden test a subclass replaces with a public one. */
	@Policy(activated = false)
	public static class HiddenBase {

		/** Hidden here, overridden below. */
		@HiddenTest
		@Deadline("2000-01-01 00:00")
		void replaced() {
		}
	}

	/** Public class that overrides its only hidden test with a public one. */
	@Public
	@Policy(activated = false)
	public static class OverridesHidden extends HiddenBase {

		/** Shared output stays visible: the class runs no hidden test. */
		@BeforeAll
		static void sharedSetup() {
			System.out.print("VISIBLE_OVERRIDE_SHARED");
		}

		/** The public declaration that runs instead of the hidden one. */
		@Override
		@PublicTest
		void replaced() {
		}

		/** A public control method. */
		@PublicTest
		void visible() {
		}
	}

	/** A class whose public hidden test is inherited two levels down. */
	@Policy(activated = false)
	public static class HiddenGrandparent {

		/** The hidden declaration JUnit runs in the subclass below. */
		@HiddenTest
		@Deadline("2000-01-01 00:00")
		public void secret() {
		}
	}

	/** A class between the hidden test and the class that runs it. */
	public static class HiddenParent extends HiddenGrandparent {
	}

	/** An interface with an unannotated default of the same test method. */
	public interface UnannotatedDefault {

		/** Never run: the superclass method beats this default. */
		default void secret() {
		}
	}

	/** Public class running a superclass hidden test an interface also declares. */
	@Public
	@Policy(activated = false)
	public static class SuperclassBeatsDefault extends HiddenParent implements UnannotatedDefault {

		/** Shared output must be hidden because the superclass test is hidden. */
		@BeforeAll
		static void sharedSetup() {
			System.out.print("SECRET_SUPERCLASS_SHARED");
		}

		/** A public control method. */
		@PublicTest
		void visible() {
		}
	}

	/** An interface with an unannotated default test. */
	public interface PublicDefault {

		/** Never run: the subinterface below replaces it. */
		default void chosen() {
		}
	}

	/** An interface replacing that default with a hidden test. */
	public interface HiddenOverride extends PublicDefault {

		/** The hidden declaration JUnit runs. */
		@Override
		@HiddenTest
		@Deadline("2000-01-01 00:00")
		default void chosen() {
		}
	}

	/** Public class naming the parent interface before the hidden subinterface. */
	@Public
	@Policy(activated = false)
	public static class SubinterfaceBeatsParent implements PublicDefault, HiddenOverride {

		/** Shared output must be hidden because the subinterface test is hidden. */
		@BeforeAll
		static void sharedSetup() {
			System.out.print("SECRET_SUBINTERFACE_SHARED");
		}

		/** A public control method. */
		@PublicTest
		void visible() {
		}
	}

	/** An interface whose hidden test is a default method named secret. */
	public interface HiddenSecretDefault {

		/** The hidden declaration JUnit runs in the classes below. */
		@HiddenTest
		@Deadline("2000-01-01 00:00")
		default void secret() {
		}
	}

	/**
	 * Public class whose superclass, in another package, has a package-private
	 * method of the same name, which hides nothing here. JUnit runs the hidden
	 * default, which fails there because Java picks that inaccessible method.
	 */
	@Public
	@Policy(activated = false)
	public static class PackagePrivateDoesNotHideDefault extends CrossPackageHiddenBases.UnannotatedPackagePrivate
			implements HiddenSecretDefault {

		/** Shared output must be hidden because the default test is hidden. */
		@BeforeAll
		static void sharedSetup() {
			System.out.print("SECRET_PACKAGE_PRIVATE_DEFAULT_SHARED");
		}

		/** A public control method. */
		@PublicTest
		void visible() {
		}
	}

	/**
	 * Public class declaring a method of the same name as a package-private hidden
	 * test in another package, which therefore does not override it.
	 */
	@Public
	@Policy(activated = false)
	public static class PackagePrivateHiddenIsNotOverridden extends CrossPackageHiddenBases.HiddenPackagePrivate {

		/** Shared output must be hidden because the superclass test still runs. */
		@BeforeAll
		static void sharedSetup() {
			System.out.print("SECRET_PACKAGE_PRIVATE_SUPERCLASS_SHARED");
		}

		/** Not a test, and no override of the superclass test. */
		void secret() {
		}

		/** A public control method. */
		@PublicTest
		void visible() {
		}
	}

	/** A superclass with a private method of the same name as a hidden default. */
	public static class PrivateSecret {

		/** Private, so it hides no default of a subclass. */
		@SuppressWarnings("unused")
		private void secret() {
		}
	}

	/** Public class whose superclass has a private method of the same name. */
	@Public
	@Policy(activated = false)
	public static class PrivateDoesNotHideDefault extends PrivateSecret implements HiddenSecretDefault {

		/** Shared output must be hidden because the default test is hidden. */
		@BeforeAll
		static void sharedSetup() {
			System.out.print("SECRET_PRIVATE_DEFAULT_SHARED");
		}

		/** A public control method. */
		@PublicTest
		void visible() {
		}
	}

	/**
	 * Public class overriding a protected hidden test from another package with a
	 * method that is not a test, so it runs no hidden test.
	 */
	@Public
	@Policy(activated = false)
	public static class ProtectedOverrideReplacesHidden extends CrossPackageHiddenBases.HiddenProtected {

		/** Shared output stays visible: the class runs no hidden test. */
		@BeforeAll
		static void sharedSetup() {
			System.out.print("VISIBLE_PROTECTED_OVERRIDE_SHARED");
		}

		/** The override, which is not a test. */
		@Override
		protected void secret() {
		}

		/** A public control method. */
		@PublicTest
		void visible() {
		}
	}
}
