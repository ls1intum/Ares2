package de.tum.cit.ase.ares.integration.testuser.crosspackage;

import de.tum.cit.ase.ares.api.Deadline;
import de.tum.cit.ase.ares.api.jupiter.HiddenTest;

/**
 * Superclasses in a package of their own, so a class in another package can
 * extend them. A package-private method is not inherited there and overrides
 * nothing, while a protected one is and does.
 */
public final class CrossPackageHiddenBases {

	/** Prevents construction of this fixture holder. */
	private CrossPackageHiddenBases() {
	}

	/** A superclass with an ordinary package-private method. */
	public static class UnannotatedPackagePrivate {

		/** Not a test, and invisible to a subclass in another package. */
		void secret() {
		}
	}

	/** A superclass with a package-private hidden test. */
	public static class HiddenPackagePrivate {

		/** The hidden test JUnit runs, whatever a subclass elsewhere declares. */
		@HiddenTest
		@Deadline("2000-01-01 00:00")
		void secret() {
		}
	}

	/** A superclass with a protected hidden test. */
	public static class HiddenProtected {

		/** Hidden here, overridden by a subclass in another package. */
		@HiddenTest
		@Deadline("2000-01-01 00:00")
		protected void secret() {
		}
	}
}
