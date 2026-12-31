package de.tum.cit.ase.ares.api.jupiter;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

/**
 * The mark an Ares build plugin adds to every compiled test class, so JUnit
 * starts Ares for its tests without an Ares annotation in the source. AspectJ
 * adds it after the test classes are compiled. JUnit reads what an interface
 * registers before what the class itself registers, so Ares starts first. No
 * test should implement it by hand.
 */
@API(status = Status.INTERNAL)
@AresInjected
public interface AresInjectedTest {
}
