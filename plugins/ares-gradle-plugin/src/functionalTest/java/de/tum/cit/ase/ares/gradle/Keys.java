package de.tum.cit.ase.ares.gradle;

/**
 * The four Ares settings and the readiness line prefix, as the fixtures write
 * and read them.
 */
final class Keys {

	/** Switches Ares on or off for the exercise. */
	static final String ENABLED = "ares.is-enabled-for-this-exercise";

	/** Names the base policy. */
	static final String POLICY = "ares.the-standard-policy-for-this-exercise-is";

	/** Switches the instrumentation agent on or off. */
	static final String AGENT = "ares.instrumentation.agent-is-enabled-in-this-exercise";

	/** Switches the AspectJ weaver on or off. */
	static final String WEAVER = "ares.aspectj.weaver-is-enabled-in-this-exercise";

	/** How every readiness line starts. */
	static final String READINESS = "[Ares] readiness v1 ";

	/** The test class every fixture carries. */
	static final String TEST_CLASS = "org.example.StudentTest";

	/** Prevents instances. */
	private Keys() {
	}
}
