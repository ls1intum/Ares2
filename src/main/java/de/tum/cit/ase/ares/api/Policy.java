package de.tum.cit.ase.ares.api;

import static java.lang.annotation.ElementType.ANNOTATION_TYPE;
import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import java.lang.annotation.Documented;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import org.apiguardian.api.API;

import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;

/**
 * This annotation is used to specify the security policy that should be used
 * for {@link de.tum.cit.ase.ares.api.jupiter.PublicTest} or
 * {@link de.tum.cit.ase.ares.api.jupiter.HiddenTest}. This annotation is
 * optional and specified in TODO. The annotation itself implements the facade
 * of the facade design pattern
 *
 * @author Markus Paulsen
 * @version 2.0.0
 * @see <a href="https://refactoring.guru/design-patterns/facade">Facade Design
 *      Pattern</a>
 * @since 2.0.0
 */
@API(status = API.Status.STABLE)
@Inherited
@Documented
@Retention(RUNTIME)
@Target({ TYPE, METHOD, ANNOTATION_TYPE })
public @interface Policy {
	/**
	 * The path of the policy-file as a String.
	 *
	 * @return the path of the policy-file as a String.
	 */
	String value() default "";

	/**
	 * The folder of the compiled classes to check, relative to the build output,
	 * such as {@code classes/org/example}. If empty, Ares takes the folder of the
	 * supervised package and refuses compiled classes outside it. Name a folder
	 * only if the project holds further classes on purpose: Ares then accepts them
	 * and <b>does not guarantee to check any class outside that folder</b>, not
	 * even one of the supervised package. Precompile ignores this value.
	 *
	 * @return the folder; empty by default.
	 */
	String withinPath() default "";

	/**
	 * Whether Ares security checks are activated.
	 * <p>
	 * When set to {@code true} (default), security checks are active. If no
	 * {@code @Policy} annotation is present at all, the default most-restricted
	 * policy is used. If a {@code value} path is specified, the custom policy from
	 * that file is used.
	 * </p>
	 * <p>
	 * When set to {@code false}, Ares security enforcement is completely disabled
	 * and {@link de.tum.cit.ase.ares.api.aop.java.JavaAOPTestCaseSettings#reset()}
	 * will be called on both the bootstrap and application class loaders to disable
	 * all AOP advices. This is useful for tests that should run without any Ares
	 * security restrictions (UNPROTECTED mode).
	 * </p>
	 *
	 * @return {@code true} to keep security checks active (default), {@code false}
	 *         to deactivate Ares security checks.
	 */
	boolean activated() default true;

	/**
	 * Presets this test adds to the policy file named by {@link #value()}, on top
	 * of the presets the file names itself. Read only when the tests run with Ares
	 * (postcompile); precompile reads its policy without this annotation. Presets
	 * without a policy file are refused, since a preset cannot say which code is
	 * supervised.
	 *
	 * @since 2.3.0
	 * @return the presets; empty by default.
	 */
	SecurityPolicyPreset[] presets() default {};
}
