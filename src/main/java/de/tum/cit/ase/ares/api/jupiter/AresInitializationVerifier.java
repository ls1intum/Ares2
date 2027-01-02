package de.tum.cit.ase.ares.api.jupiter;

import javax.annotation.Nonnull;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.JavaInstrumentationAgent;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks, with a build plugin active, that the runtime backend a test's policy
 * names is really there: the woven AspectJ aspects or the attached agent. A
 * setting that switched the backend off fails the test instead of letting it
 * run unsupervised.
 */
@API(status = Status.INTERNAL)
public final class AresInitializationVerifier {

	/** A class only the AspectJ runtime contains. */
	static final String ASPECTJ_RUNTIME_CLASS = "org.aspectj.lang.Aspects";

	/** Not instantiable. */
	private AresInitializationVerifier() {
	}

	/**
	 * Refuses the test when the backend the policy needs is missing.
	 *
	 * @param aopMode  the backend the effective policy names
	 * @param settings the plugin's settings
	 */
	public static void verify(@Nonnull AOPMode aopMode, @Nonnull AresAutoInjectionSettings settings) {
		if (aopMode == AOPMode.ASPECTJ) {
			if (!settings.aspectjWeaverEnabled() || !aspectjRuntimePresent()) {
				throw unavailable("AspectJ", AresAutoInjectionSettings.WEAVER_ENABLED);
			}
		} else if (!settings.instrumentationAgentEnabled() || !JavaInstrumentationAgent.isAttached()) {
			throw unavailable("instrumentation", AresAutoInjectionSettings.AGENT_ENABLED);
		}
	}

	/** Whether the AspectJ runtime the woven code calls can be loaded. */
	static boolean aspectjRuntimePresent() {
		try {
			Class.forName(ASPECTJ_RUNTIME_CLASS, false, AresInitializationVerifier.class.getClassLoader());
			return true;
		} catch (ClassNotFoundException | LinkageError exception) {
			return false;
		}
	}

	/** Builds the refusal naming the backend and the setting that controls it. */
	private static SecurityException unavailable(String backend, String setting) {
		return new SecurityException(
				Messages.localized("security.autoinjection.backend.unavailable", backend, setting));
	}
}
