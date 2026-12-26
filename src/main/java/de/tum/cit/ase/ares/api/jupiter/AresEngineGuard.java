package de.tum.cit.ase.ares.api.jupiter;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.platform.commons.JUnitException;
import org.junit.platform.engine.ConfigurationParameters;
import org.junit.platform.engine.FilterResult;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.launcher.LauncherDiscoveryListener;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.PostDiscoveryFilter;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Stops the test run, once a build plugin switched auto-injection on, when a
 * test engine other than JUnit Jupiter or ArchUnit found a test. Ares can only
 * supervise Jupiter tests, so a JUnit 4 test would otherwise run without any
 * check. An engine that found nothing, such as the JUnit 4 engine Surefire 3.6
 * adds on its own, is harmless. Without the plugin, or while Ares is switched
 * off, it does nothing.
 */
@API(status = Status.INTERNAL)
public class AresEngineGuard implements LauncherDiscoveryListener, PostDiscoveryFilter {

	/** The id of the only engine Ares supervises. */
	static final String JUPITER_ENGINE_ID = "junit-jupiter";

	/**
	 * The id of ArchUnit's engine, which Ares itself depends on. Its rules read the
	 * compiled classes and never run them, so it needs no supervision.
	 */
	static final String ARCHUNIT_ENGINE_ID = "archunit";

	/**
	 * Whether the discovery running on this thread has auto-injection switched on.
	 * JUnit creates the listener and the filter as two objects and runs both on the
	 * discovering thread, so they share the answer here.
	 */
	private static final ThreadLocal<Boolean> ACTIVE = ThreadLocal.withInitial(() -> Boolean.FALSE);

	/**
	 * Reads the plugin's activation key and, only once it says yes, the exercise's
	 * off switch, so a run without the plugin never fails on that switch.
	 */
	@Override
	public void launcherDiscoveryStarted(LauncherDiscoveryRequest request) {
		ConfigurationParameters parameters = request.getConfigurationParameters();
		ACTIVE.set(switchedOn(parameters, AresAutoInjectionSettings.ACTIVE, false)
				&& switchedOn(parameters, AresAutoInjectionSettings.ENABLED, true));
	}

	/**
	 * Reads one switch.
	 *
	 * @param parameters  the run's configuration
	 * @param key         the switch
	 * @param whenMissing the value when the switch is not set
	 * @return its value
	 */
	private static boolean switchedOn(ConfigurationParameters parameters, String key, boolean whenMissing) {
		return parameters.get(key).map(value -> AresAutoInjectionSettings.parseBoolean(key, value)).orElse(whenMissing);
	}

	/**
	 * Refuses a test another engine found, and a container of another engine that
	 * may register tests while it runs, since those never pass this filter. JUnit
	 * also hands it the empty root of an engine that found nothing, which passes.
	 *
	 * @param descriptor a discovered test, or a container left without children
	 * @return the decision to keep it
	 * @throws JUnitException if it belongs to an engine Ares cannot supervise
	 */
	@Override
	public FilterResult apply(TestDescriptor descriptor) {
		String engine = descriptor.getUniqueId().getEngineId().orElse(descriptor.getUniqueId().toString());
		if (ACTIVE.get() && (descriptor.isTest() || descriptor.mayRegisterTests()) && !JUPITER_ENGINE_ID.equals(engine)
				&& !ARCHUNIT_ENGINE_ID.equals(engine)) {
			throw new JUnitException(Messages.localized("security.autoinjection.engine.unsupported", engine));
		}
		return FilterResult.included("Ares supervises this engine or is not active");
	}

	/**
	 * Ends the activation with its discovery, so a later discovery starts unset.
	 */
	@Override
	public void launcherDiscoveryFinished(LauncherDiscoveryRequest request) {
		ACTIVE.remove();
	}
}
