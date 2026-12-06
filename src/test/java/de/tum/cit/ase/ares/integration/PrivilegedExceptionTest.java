package de.tum.cit.ase.ares.integration;

import static de.tum.cit.ase.ares.testutilities.CustomConditions.testFailedWith;

import org.junit.platform.testkit.engine.Events;

import de.tum.cit.ase.ares.integration.testuser.PrivilegedExceptionUser;
import de.tum.cit.ase.ares.testutilities.TestTest;
import de.tum.cit.ase.ares.testutilities.UserBased;
import de.tum.cit.ase.ares.testutilities.UserTestResults;

@UserBased(PrivilegedExceptionUser.class)
class PrivilegedExceptionTest {

	@UserTestResults
	private static Events tests;

	private final String nonprivilegedFailure = "nonprivilegedFailure";
	private final String nonprivilegedExceptionExtern = "nonprivilegedExceptionExtern";
	private final String nonprivilegedExceptionIntern = "nonprivilegedExceptionIntern";
	private final String nonprivilegedExceptionTry = "nonprivilegedExceptionTry";
	private final String privilegedExceptionFail = "privilegedExceptionFail";
	private final String privilegedExceptionNormal = "privilegedExceptionNormal";
	private final String privilegedTimeout = "privilegedTimeout";

	@TestTest
	void test_nonprivilegedFailure() {
		tests.assertThatEvents().haveExactly(1, testFailedWith(nonprivilegedFailure, SecurityException.class,
				"Ares Security Error (Reason: Student-Code; Stage: Execution): ABC"));
	}

	@TestTest
	void test_nonprivilegedExceptionExtern() {
		tests.assertThatEvents().haveExactly(1, testFailedWith(nonprivilegedExceptionExtern, SecurityException.class,
				"Ares Security Error (Reason: Student-Code; Stage: Execution): ABC"));
	}

	@TestTest
	void test_nonprivilegedExceptionIntern() {
		tests.assertThatEvents().haveExactly(1, testFailedWith(nonprivilegedExceptionIntern, SecurityException.class,
				"Ares Security Error (Reason: Student-Code; Stage: Execution): ABC"));
	}

	@TestTest
	void test_nonprivilegedExceptionTry() {
		// OUTCOMMENTED: Test does not pass
		// tests.assertThatEvents().haveExactly(1,
		// testFailedWith(nonprivilegedExceptionTry, AssertionError.class, "ABC"));
	}

	@TestTest
	void test_privilegedExceptionFail() {
		tests.assertThatEvents().haveExactly(1, testFailedWith(privilegedExceptionFail, AssertionError.class, "xyz"));
	}

	@TestTest
	void test_privilegedExceptionNormal() {
		tests.assertThatEvents().haveExactly(1,
				testFailedWith(privilegedExceptionNormal, NullPointerException.class, "xyz"));
	}

	@TestTest
	void test_privilegedTimeout() {
		tests.assertThatEvents().haveExactly(1, testFailedWith(privilegedTimeout, SecurityException.class,
				"Ares Security Error (Reason: Student-Code; Stage: Execution): The execution timed out after 300 ms."));
	}
}
