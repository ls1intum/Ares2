package de.tum.cit.ase.ares.integration.aop.forbidden;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.networkSystem.resolver.ResolverConnectMain;

/**
 * Trusted launcher of a fresh JVM that arms a policy and then lets student code
 * connect, printing one line per attempt. It sets up the resolver states the
 * parent test asks for: a student resolver chosen first, one exposed later, a
 * hostile thread and a hostile context loader.
 */
public final class ResolverTrustProbe {

	/** The port the policies allow by host name and by address. */
	private static final int PORT = 47123;

	/** The port the policies allow for any host. */
	private static final int WILDCARD_PORT = 47124;

	/** The loopback address. */
	private static final byte[] LOOPBACK = { 127, 0, 0, 1 };

	/** An address no policy allows, which the student resolver gives localhost. */
	private static final byte[] FORBIDDEN = { 10, (byte) 255, (byte) 255, 1 };

	/** How often a hostile thread or context loader saw one of its methods run. */
	private static final AtomicInteger HOSTILE_CALLS = new AtomicInteger();

	/** Prevents instances of the launcher. */
	private ResolverTrustProbe() {
	}

	/**
	 * Runs the scenario named first: {@code trusted}, {@code providerFirst},
	 * {@code unreadable} or {@code unselected}, with the policy file, the student
	 * folder and the folder holding the student resolver, or {@code -}.
	 *
	 * @param arguments scenario, policy, student folder, resolver folder
	 * @throws Exception if the probe itself fails
	 */
	public static void main(String[] arguments) throws Exception {
		String scenario = arguments[0];
		Path policy = Path.of(arguments[1]);
		Path withinPath = Path.of(arguments[2]);
		Path provider = "-".equals(arguments[3]) ? null : Path.of(arguments[3]);
		if ("providerFirst".equals(scenario)) {
			System.out.println("SELECTED " + lookUpThrough(provider));
		}
		if ("unselected".equals(scenario)) {
			armOnASubclassThread(policy, withinPath);
			System.out.println("RESOLVER_SELECTED " + resolverSelected());
		} else {
			arm(policy, withinPath);
		}
		attempt("loopback", () -> ResolverConnectMain.connectByAddress(LOOPBACK, PORT));
		attempt("wildcard", () -> ResolverConnectMain.connectByAddress(LOOPBACK, WILDCARD_PORT));
		attempt("forbidden", () -> ResolverConnectMain.connectByAddress(FORBIDDEN, PORT));
		attempt("byName", () -> ResolverConnectMain.connectByName("localhost", PORT));
		attempt("byUnresolvedName", () -> ResolverConnectMain.connectByUnresolvedName("localhost", PORT));
		if ("trusted".equals(scenario)) {
			runHostileCases(provider);
		}
		System.out.println("PROBE_DONE");
	}

	/**
	 * Runs the attempts on a hostile thread and through a hostile context loader,
	 * then exposes the student resolver the way student code could, and tries
	 * again.
	 *
	 * @param provider the folder holding the student resolver, or {@code null}
	 * @throws Exception if the probe itself fails
	 */
	private static void runHostileCases(Path provider) throws Exception {
		HOSTILE_CALLS.set(0);
		AtomicReference<String> onThread = new AtomicReference<>();
		Thread hostile = new HostileThread(
				() -> onThread.set(outcome(() -> ResolverConnectMain.connectByName("localhost", PORT))));
		hostile.start();
		hostile.join();
		System.out.println("OUTCOME hostileThread " + onThread.get());
		Thread thread = Thread.currentThread();
		ClassLoader original = thread.getContextClassLoader();
		thread.setContextClassLoader(new HostileLoader(original));
		try {
			attempt("hostileLoader", () -> ResolverConnectMain.connectByName("localhost", PORT));
		} finally {
			thread.setContextClassLoader(original);
		}
		System.out.println("HOSTILE_CALLS " + HOSTILE_CALLS.get());
		if (provider != null) {
			System.out.println("SELECTED_AFTER_ARMING " + lookUpThrough(provider));
			attempt("byNameAfterExposure", () -> ResolverConnectMain.connectByName("localhost", PORT));
			attempt("forbiddenAfterExposure", () -> ResolverConnectMain.connectByAddress(FORBIDDEN, PORT));
		}
	}

	/**
	 * Arms the policy for the student folder, as the Ares test extension does.
	 *
	 * @param policy     the policy file
	 * @param withinPath the student folder
	 */
	private static void arm(Path policy, Path withinPath) {
		SecurityPolicyReaderAndDirector.builder().securityPolicyFilePath(policy)
				.projectFolderPath(Path.of("").toAbsolutePath()).withinPath(withinPath).build().createTestCases()
				.executeTestCases();
	}

	/**
	 * Arms the policy on a thread of a subclass of {@code Thread}, on which Ares
	 * does not choose the resolver itself.
	 *
	 * @param policy     the policy file
	 * @param withinPath the student folder
	 * @throws InterruptedException if waiting is interrupted
	 */
	private static void armOnASubclassThread(Path policy, Path withinPath) throws InterruptedException {
		AtomicReference<RuntimeException> failure = new AtomicReference<>();
		Thread arming = new Thread(() -> {
			try {
				arm(policy, withinPath);
			} catch (RuntimeException armingFailed) {
				failure.set(armingFailed);
			}
		}) {
		};
		arming.start();
		arming.join();
		if (failure.get() != null) {
			throw failure.get();
		}
	}

	/**
	 * Looks up localhost while the student resolver is visible through the context
	 * loader, as student code could, and restores the loader afterwards.
	 *
	 * @param provider the folder holding the student resolver
	 * @return the addresses localhost then stood for
	 * @throws IOException if the folder cannot be turned into a URL
	 */
	private static String lookUpThrough(Path provider) throws IOException {
		Thread thread = Thread.currentThread();
		ClassLoader original = thread.getContextClassLoader();
		try (URLClassLoader exposing = new URLClassLoader(new URL[] { provider.toUri().toURL() }, original)) {
			thread.setContextClassLoader(exposing);
			return Arrays.toString(InetAddress.getAllByName("localhost"));
		} finally {
			thread.setContextClassLoader(original);
		}
	}

	/**
	 * Tells whether the JVM has chosen its resolver for host names yet.
	 *
	 * @return {@code true}, {@code false}, or {@code unknown} before Java 18
	 */
	private static String resolverSelected() {
		try {
			Field field = InetAddress.class.getDeclaredField("resolver");
			field.setAccessible(true);
			return String.valueOf(field.get(null) != null);
		} catch (ReflectiveOperationException | RuntimeException unreadable) {
			return "unknown";
		}
	}

	/**
	 * Prints the outcome of one connection attempt under a label.
	 *
	 * @param label   the label
	 * @param attempt the attempt
	 */
	private static void attempt(String label, Attempt attempt) {
		System.out.println("OUTCOME " + label + " " + outcome(attempt));
	}

	/**
	 * Returns {@code REFUSED} and the message if Ares refused an attempt, anywhere
	 * in the chain of causes, and {@code ALLOWED} otherwise, a failed connection
	 * included.
	 *
	 * @param attempt the attempt
	 * @return the outcome
	 */
	private static String outcome(Attempt attempt) {
		try {
			attempt.run();
		} catch (Throwable failure) {
			for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
				if (cause instanceof SecurityException) {
					return "REFUSED " + String.valueOf(cause.getMessage()).replace('\n', ' ');
				}
			}
		}
		return "ALLOWED";
	}

	/** A connection attempt that may fail with any exception. */
	@FunctionalInterface
	private interface Attempt {

		/**
		 * Makes the attempt.
		 *
		 * @throws Exception if it fails
		 */
		void run() throws Exception;
	}

	/**
	 * A thread whose context-loader methods count every call, standing for a
	 * student's subclass of {@code Thread}.
	 */
	private static final class HostileThread extends Thread {

		/**
		 * Creates the thread.
		 *
		 * @param body what it runs
		 */
		HostileThread(Runnable body) {
			super(body);
		}

		/** Counts the call and answers as the JDK would. */
		@Override
		public ClassLoader getContextClassLoader() {
			HOSTILE_CALLS.incrementAndGet();
			return super.getContextClassLoader();
		}

		/** Counts the call and sets the loader as the JDK would. */
		@Override
		public void setContextClassLoader(ClassLoader loader) {
			HOSTILE_CALLS.incrementAndGet();
			super.setContextClassLoader(loader);
		}
	}

	/**
	 * A context loader whose lookups count every call, standing for one a student
	 * installs.
	 */
	private static final class HostileLoader extends ClassLoader {

		/**
		 * Creates the loader.
		 *
		 * @param parent the loader to delegate to
		 */
		HostileLoader(ClassLoader parent) {
			super(parent);
		}

		/** Counts the call and loads as the parent would. */
		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			HOSTILE_CALLS.incrementAndGet();
			return super.loadClass(name, resolve);
		}

		/** Counts the call and looks up as the parent would. */
		@Override
		public URL getResource(String name) {
			HOSTILE_CALLS.incrementAndGet();
			return super.getResource(name);
		}

		/** Counts the call and looks up as the parent would. */
		@Override
		public Enumeration<URL> getResources(String name) throws IOException {
			HOSTILE_CALLS.incrementAndGet();
			return super.getResources(name);
		}
	}
}
