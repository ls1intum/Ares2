package de.tum.cit.ase.ares.api.architecture.java.packageimport.fixtures.testcode;

/** Fixture naming test code only as an array. */
public class UsesInstructorCheckArray {

	/** An array of test code. */
	InstructorCheck[] checks;

	/**
	 * Takes and returns arrays of test code.
	 *
	 * @param grid the arrays
	 * @return the class of such an array
	 */
	public Class<?> arrays(InstructorCheck[][] grid) {
		checks = null;
		return InstructorCheck[].class;
	}
}
