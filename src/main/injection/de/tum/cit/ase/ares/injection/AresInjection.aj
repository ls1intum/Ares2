package de.tum.cit.ase.ares.injection;

import de.tum.cit.ase.ares.api.jupiter.AresInjectedTest;

/**
 * Marks every class of an exercise's test output, so JUnit starts Ares for it.
 * It checks and blocks nothing itself. It lies outside the normal sources and
 * in a JAR of its own, as it would otherwise mark the student's classes too.
 * Enums and annotation types hold no tests and cannot take the mark.
 */
public aspect AresInjection {

	declare parents : !AresInjectedTest && !is(EnumType) && !is(AnnotationType) && * implements AresInjectedTest;
}
