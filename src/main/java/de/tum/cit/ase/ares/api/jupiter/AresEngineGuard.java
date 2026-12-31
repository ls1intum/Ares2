package de.tum.cit.ase.ares.api.jupiter;

import java.util.Optional;
import java.util.stream.Stream;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.platform.engine.ConfigurationParameters;
import org.junit.platform.engine.FilterResult;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.TestSource;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.LauncherDiscoveryListener;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.PostDiscoveryFilter;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Stops the test run before any test when a build plugin switched Ares on and a
 * test would run without it: one of another engine than JUnit Jupiter, or one
 * whose class lacks the plugin's mark. It also stops for a test that would run
 * a part of Ares twice. An engine that found nothing, such as the ArchUnit
 * engine Ares brings, is harmless. Without the plugin, or while Ares is
 * switched off, it does nothing.
 */
@API(status = Status.INTERNAL)
public class AresEngineGuard implements LauncherDiscoveryListener, PostDiscoveryFilter {

	/** The id of the only engine Ares supervises. */
	static final String JUPITER_ENGINE_ID = "junit-jupiter";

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
	 * Refuses a test Ares would not supervise, and a container that may register
	 * such tests while it runs, since those never pass this filter. JUnit also
	 * hands it the empty root of an engine that found nothing, which passes.
	 *
	 * @param descriptor a discovered test, or a container left without children
	 * @return the decision to keep it
	 * @throws SecurityException if it belongs to another engine, its class lacks
	 *                           the mark or it would run a part of Ares twice
	 */
	@Override
	public FilterResult apply(TestDescriptor descriptor) {
		if (ACTIVE.get() && (descriptor.isTest() || descriptor.mayRegisterTests())) {
			String engine = descriptor.getUniqueId().getEngineId().orElse(descriptor.getUniqueId().toString());
			if (!JUPITER_ENGINE_ID.equals(engine)) {
				throw new SecurityException(Messages.localized("security.autoinjection.engine.unsupported", engine));
			}
			OwnAresRegistrations.refuseDeclared(markedClassOf(descriptor));
			refuseDeclaredAround(descriptor);
		}
		return FilterResult.included("Ares supervises this test or is not active");
	}

	/**
	 * Refuses a registration that would run a part of Ares twice on the classes
	 * JUnit found a test through. A subclass that inherits a nested test is one of
	 * them, although the nested class does not name it.
	 *
	 * @param descriptor the test, or a container that may register tests
	 * @throws SecurityException naming the first such place
	 */
	private static void refuseDeclaredAround(TestDescriptor descriptor) {
		Stream.iterate(descriptor.getParent(), Optional::isPresent, parent -> parent.flatMap(TestDescriptor::getParent))
				.flatMap(parent -> parent.flatMap(TestDescriptor::getSource).stream())
				.filter(ClassSource.class::isInstance).map(ClassSource.class::cast).map(ClassSource::getJavaClass)
				.forEach(OwnAresRegistrations::refuseDeclared);
	}

	/**
	 * Finds the class a Jupiter test runs in and refuses one without the mark. A
	 * test whose class JUnit does not name is refused too, by its identifier.
	 *
	 * @param descriptor the test, or a container that may register tests
	 * @return the marked class
	 * @throws SecurityException if the class does not carry the mark
	 */
	private static Class<?> markedClassOf(TestDescriptor descriptor) {
		TestSource source = descriptor.getSource().orElse(null);
		Class<?> testClass = null;
		if (source instanceof MethodSource method) {
			testClass = method.getJavaClass();
		} else if (source instanceof ClassSource type) {
			testClass = type.getJavaClass();
		}
		if (testClass == null || !AresInjectedTest.class.isAssignableFrom(testClass)) {
			throw new SecurityException(Messages.localized("security.autoinjection.class.unmarked",
					testClass == null ? descriptor.getUniqueId() : testClass.getName()));
		}
		return testClass;
	}

	/**
	 * Ends the activation with its discovery, so a later discovery starts unset.
	 */
	@Override
	public void launcherDiscoveryFinished(LauncherDiscoveryRequest request) {
		ACTIVE.remove();
	}
}
