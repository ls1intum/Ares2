package de.tum.cit.ase.ares.api.jupiter;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.junit.jupiter.api.extension.*;

import de.tum.cit.ase.ares.api.internal.IOExtensionUtils;
import de.tum.cit.ase.ares.api.io.IOTester;
import de.tum.cit.ase.ares.api.io.PermanentConsoleStreams;

/**
 * Gives a test the console checker of its I/O manager and reports, with an Ares
 * message, a test that asks for a checker its manager cannot give.
 */
@API(status = Status.INTERNAL)
public class JupiterIOExtension implements BeforeAllCallback, BeforeEachCallback, AfterEachCallback, ParameterResolver,
		TestExecutionExceptionHandler {

	/** The I/O manager of the running test, or null while no test runs. */
	private IOExtensionUtils ioTesterManager;

	/**
	 * The refusal this resolver threw last, so only that exact exception is taken
	 * out of the wrapper JUnit puts around it.
	 */
	private SecurityException lastRefusal;

	/**
	 * Whether a field of the test was seen to hold this object. It stays true once
	 * it is, since JUnit keeps the object even if the test later puts another one
	 * into the field.
	 */
	private boolean heldInAField;

	/**
	 * Creates the extension and sets up the permanent console streams. JUnit
	 * creates it before the test class is set up, so a reference to
	 * {@code System.in} or {@code System.out} that code keeps from then on uses the
	 * input and the capture of the running test.
	 */
	public JupiterIOExtension() {
		PermanentConsoleStreams.create();
	}

	/**
	 * Claims an {@link IOTester} parameter always, so a test whose I/O manager
	 * cannot provide one gets an Ares message instead of JUnit's. Otherwise it
	 * claims only what the active I/O manager provides, so {@code TestInfo} stays
	 * with its own resolver. A test that never asked for Ares gets less, see
	 * {@link #leavesAlone}.
	 *
	 * @param parameterContext the parameter to resolve
	 * @param extensionContext the context of the test
	 * @return whether this resolver resolves the parameter
	 */
	@Override
	public boolean supportsParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
		Class<?> type = parameterContext.getParameter().getType();
		return !leavesAlone(parameterContext, extensionContext)
				&& (IOTester.class == type || ioTesterManager != null && ioTesterManager.canProvideControllerFor(type));
	}

	/**
	 * Whether a parameter is off limits, because the test only carries the mark of
	 * a build plugin and never asked for Ares. Such a test gets a checker only for
	 * a parameter of its own method and never for the type {@link Object}, so Ares
	 * does not compete with other resolvers.
	 *
	 * @param parameterContext the parameter to resolve
	 * @param extensionContext the context of the test
	 * @return whether this resolver leaves the parameter alone
	 */
	private boolean leavesAlone(ParameterContext parameterContext, ExtensionContext extensionContext) {
		return onlyMarked(extensionContext) && (AresAutoInjectionSettings.of(extensionContext).switchedOff()
				|| Object.class == parameterContext.getParameter().getType() || extensionContext.getTestMethod()
						.filter(parameterContext.getDeclaringExecutable()::equals).isEmpty());
	}

	/**
	 * Whether a build plugin is active and the test did not ask for this console
	 * checker itself. Of a checker the mark registers and one a field holds or a
	 * subclass the test names, only the latter was asked for, so they never
	 * compete.
	 *
	 * @param context the context of the test
	 * @return whether it only carries the plugin's mark
	 */
	private boolean onlyMarked(ExtensionContext context) {
		return AresAutoInjectionSettings.of(context).active()
				&& !OwnAresRegistrations.askForTheConsole(getClass(), context) && !registeredByAField(context);
	}

	/**
	 * Whether a field of the test registered this object, now or when it was last
	 * asked.
	 *
	 * @param context the context of the test or its class
	 * @return whether one did
	 */
	private boolean registeredByAField(ExtensionContext context) {
		heldInAField = heldInAField || OwnAresRegistrations.holdInAField(this, context);
		return heldInAField;
	}

	/**
	 * Notes whether a field registered this object, before a set-up method of the
	 * test class can put another one into it.
	 *
	 * @param context the context of the class
	 */
	@Override
	public void beforeAll(ExtensionContext context) {
		registeredByAField(context);
	}

	/**
	 * Gives the controller of the active I/O manager.
	 *
	 * @param parameterContext the parameter to resolve
	 * @param extensionContext the context of the test
	 * @return the controller
	 * @throws SecurityException if an {@link IOTester} is asked for and the active
	 *                           I/O manager provides something else or nothing, or
	 *                           no test runs
	 */
	@Override
	public Object resolveParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
		Class<?> type = parameterContext.getParameter().getType();
		try {
			if (ioTesterManager == null) {
				throw IOExtensionUtils.refusalOutsideATest(type, JupiterContext.of(extensionContext));
			}
			return ioTesterManager.resolveControllerFor(type, JupiterContext.of(extensionContext));
		} catch (SecurityException refusal) {
			lastRefusal = refusal;
			throw refusal;
		}
	}

	/**
	 * Reports this resolver's own refusal as the test's failure. JUnit wraps it in
	 * a {@link ParameterResolutionException}, whose first line is JUnit's; only the
	 * exact exception {@link #resolveParameter} threw is unwrapped, every other
	 * failure is passed on unchanged.
	 *
	 * @param context   the context of the test
	 * @param throwable the failure of the test
	 * @throws Throwable the refusal itself, or the failure unchanged
	 */
	@Override
	public void handleTestExecutionException(ExtensionContext context, Throwable throwable) throws Throwable {
		SecurityException refusal = lastRefusal;
		lastRefusal = null;
		if (refusal != null && throwable instanceof ParameterResolutionException && throwable.getCause() == refusal) {
			throw refusal;
		}
		throw throwable;
	}

	/**
	 * Sets up the I/O manager of the test; a failure in a hidden test is redacted.
	 * With Ares switched off by a build plugin, a test that only carries the mark
	 * gets none.
	 *
	 * @param context the context of the test
	 */
	@Override
	public void beforeEach(ExtensionContext context) {
		lastRefusal = null;
		registeredByAField(context);
		if (AresAutoInjectionSettings.of(context).switchedOff() && onlyMarked(context)) {
			return;
		}
		try {
			ioTesterManager = new IOExtensionUtils(JupiterContext.of(context));
			ioTesterManager.beforeTestExecution();
		} catch (RuntimeException | Error failure) {
			throw JupiterTestGuard.callbackFailure(context, failure);
		}
	}

	/**
	 * Tears down the I/O manager, unless setting it up already failed, and forgets
	 * it, so the next constructor cannot get it; a failure in a hidden test is
	 * redacted.
	 *
	 * @param context the context of the test
	 */
	@Override
	public void afterEach(ExtensionContext context) {
		if (ioTesterManager != null) {
			try {
				ioTesterManager.afterTestExecution();
			} catch (RuntimeException | Error failure) {
				throw JupiterTestGuard.callbackFailure(context, failure);
			} finally {
				ioTesterManager = null;
			}
		}
	}
}
