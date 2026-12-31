package de.tum.cit.ase.ares.integration.testuser;

/**
 * Loaded when a test method of {@link PreloadedClassesUser} starts, so the
 * order in which the JVM loads classes shows that moment. Not nested there, as
 * JUnit loads nested classes when it looks for tests.
 */
public final class PreloadedClassesUserStart {

	/** When the test method started. */
	static final long AT = System.nanoTime();

	/** Not to be created. */
	private PreloadedClassesUserStart() {
	}
}
