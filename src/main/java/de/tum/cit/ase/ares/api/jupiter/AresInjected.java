package de.tum.cit.ase.ares.api.jupiter;

import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Makes JUnit start Ares for a test class a build plugin marked, with the same
 * extensions in the same order as {@link JupiterAresTest}. It says nothing
 * about public or hidden, so a test without an Ares annotation of its own
 * counts as public. Only for internal use, on {@link AresInjectedTest}.
 */
@API(status = Status.INTERNAL)
@Documented
@Retention(RUNTIME)
@Target(TYPE)
@ExtendWith(JupiterTestGuard.class)
@ExtendWith(JupiterIOExtension.class)
@ExtendWith(JupiterSecurityExtension.class)
@ExtendWith(JupiterStrictTimeoutExtension.class)
public @interface AresInjected {
}
