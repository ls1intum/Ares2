package de.tum.cit.ase.ares.api.architecture.java.wala;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.tngtech.archunit.core.domain.JavaClasses;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Keeps the fingerprint of the class files the student code depends on while
 * Ares checks one policy, so that the rules do not each read those files again.
 * It is made anew for every check of a policy and thrown away afterwards. If
 * two readings differ, Ares refuses. A change that is undone before the next
 * reading is not noticed.
 */
public final class SharedDependencyFingerprint {

	/** Reads the fingerprint of the files the given classes depend on. */
	@Nonnull
	private final Function<JavaClasses, String> reader;

	/** The first fingerprint read for each set of classes. */
	@Nonnull
	private final Map<JavaClasses, String> firstReadings = new IdentityHashMap<>();

	/**
	 * The classes for which a rule used the first fingerprint without reading the
	 * files again.
	 */
	@Nonnull
	private final Map<JavaClasses, Boolean> reliedOn = new IdentityHashMap<>();

	/** Creates an empty store that reads the real files. */
	public SharedDependencyFingerprint() {
		this(JavaWalaTestCase::dependencyFingerprintOf);
	}

	/**
	 * Creates an empty store with its own way of reading.
	 *
	 * @param reader reads the fingerprint of the given classes
	 */
	SharedDependencyFingerprint(@Nonnull Function<JavaClasses, String> reader) {
		this.reader = reader;
	}

	/**
	 * Returns the fingerprint read first for the given classes.
	 *
	 * @param javaClasses the checked classes
	 * @return the fingerprint, or {@code null} if none was read yet
	 */
	@Nullable
	String firstReading(@Nonnull JavaClasses javaClasses) {
		return firstReadings.get(javaClasses);
	}

	/**
	 * Remembers that a rule used the first fingerprint of the given classes, so
	 * that {@link #requireUnchanged()} reads their files again.
	 *
	 * @param javaClasses the checked classes
	 */
	void relyOnFirstReading(@Nonnull JavaClasses javaClasses) {
		reliedOn.put(javaClasses, Boolean.TRUE);
	}

	/**
	 * Reads the files again and compares the result with the first reading.
	 *
	 * @param javaClasses the checked classes
	 * @return the fingerprint
	 * @throws SecurityException if the files changed since the first reading, or
	 *                           cannot be read
	 */
	@Nonnull
	String readAgain(@Nonnull JavaClasses javaClasses) {
		String reading = reader.apply(javaClasses);
		String first = firstReadings.putIfAbsent(javaClasses, reading);
		if (first != null && !first.equals(reading)) {
			throw new SecurityException(Messages.localized("security.architecture.wala.dependency.changed"));
		}
		return reading;
	}

	/**
	 * Reads the files once more for all classes for which a rule relied on the
	 * first reading. Call it after the last rule and before the policy takes
	 * effect.
	 *
	 * @throws SecurityException if the files changed since the first reading, or
	 *                           cannot be read
	 */
	public void requireUnchanged() {
		reliedOn.keySet().forEach(this::readAgain);
	}
}
