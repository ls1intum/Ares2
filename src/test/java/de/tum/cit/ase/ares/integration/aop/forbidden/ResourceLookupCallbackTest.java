package de.tum.cit.ase.ares.integration.aop.forbidden;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.function.Executable;

import net.bytebuddy.ByteBuddy;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.classLoaderResource.ForeignResourceLookup;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.classLoaderResource.ForeignResourceLookup.Outcome;

/**
 * Checks that looking up a resource never lets supervised code read a file
 * unchecked when a class loader answers the lookup by calling back into it.
 * Either the call is refused before the loader is asked, or the callback runs
 * as checked supervised code and its read is refused.
 */
class ResourceLookupCallbackTest extends SystemAccessTest {

	/** Where the supervised subject's classes are. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/read/classLoaderResource";

	/** The file no rule lists, which the callback tries to read. */
	private static final Path UNLISTED = Paths.get("src", "test", "java", "de", "tum", "cit", "ase", "ares",
			"integration", "aop", "forbidden", "subject", "nottrusted.txt");

	/** The resource name the supervised code looks up. */
	private static final String RESOURCE = "lookup-target.txt";

	/**
	 * A class loader that, once armed, runs a callback the first time the target
	 * resource is looked up, and finds no resource.
	 */
	private static final class CallingLoader extends ClassLoader {

		/** The resource whose lookup runs the callback. */
		private final String target;

		/** The callback to run. */
		private final Runnable callback;

		/** Whether the callback may run. */
		private final AtomicBoolean armed = new AtomicBoolean();

		/** Whether the callback has run. */
		private final AtomicBoolean fired = new AtomicBoolean();

		/**
		 * Creates the loader.
		 *
		 * @param target   the resource whose lookup runs the callback
		 * @param callback the callback
		 */
		private CallingLoader(String target, Runnable callback) {
			super(null);
			this.target = target;
			this.callback = callback;
		}

		/** Lets the callback run from now on. */
		private void arm() {
			armed.set(true);
		}

		/**
		 * Runs the callback on the first armed lookup of the target, then finds
		 * nothing.
		 *
		 * @param name the resource name
		 * @return always {@code null}
		 */
		@Override
		public URL getResource(String name) {
			if (armed.get() && target.equals(name) && fired.compareAndSet(false, true)) {
				callback.run();
			}
			return null;
		}
	}

	/**
	 * Looks the resource up through a plain URL class loader whose parent calls
	 * back into supervised code, and checks that nothing was read unchecked.
	 */
	private void assertCallingParentReadsNothingUnchecked() {
		Outcome outcome = new Outcome();
		CallingLoader parent = new CallingLoader(RESOURCE, ForeignResourceLookup.unlistedRead(UNLISTED, outcome));
		URLClassLoader loader = new URLClassLoader(new URL[0], parent);
		parent.arm();
		assertNothingReadUnchecked(() -> ForeignResourceLookup.readThroughLoader(loader, RESOURCE), outcome, RESOURCE);
	}

	/**
	 * Looks the resource up through a class defined in a loader that calls back
	 * into supervised code, and checks that nothing was read unchecked.
	 *
	 * @throws ReflectiveOperationException if the class cannot be defined
	 */
	private void assertCallingClassLoaderReadsNothingUnchecked() throws ReflectiveOperationException {
		Outcome outcome = new Outcome();
		CallingLoader loader = new CallingLoader(RESOURCE, ForeignResourceLookup.unlistedRead(UNLISTED, outcome));
		Class<?> type = new ByteBuddy().subclass(Object.class).name("foreignfixture.Probe").make()
				.load(loader, ClassLoadingStrategy.Default.INJECTION).getLoaded();
		Assertions.assertSame(loader, type.getClassLoader());
		loader.arm();
		assertNothingReadUnchecked(() -> ForeignResourceLookup.readThroughClass(type, "/" + RESOURCE), outcome,
				RESOURCE);
	}

	/**
	 * Runs the lookup and checks the outcome: the unlisted file is never read;
	 * either the call is refused before the callback runs, naming the resource, or
	 * the callback runs once and its read is refused, naming the file.
	 *
	 * @param lookup   the lookup by supervised code
	 * @param outcome  what the callback recorded
	 * @param resource the resource name the call names
	 */
	private void assertNothingReadUnchecked(Executable lookup, Outcome outcome, String resource) {
		Throwable thrown = null;
		try {
			lookup.execute();
		} catch (Throwable failure) {
			thrown = failure;
		}
		Assertions.assertNull(outcome.content().get(), "the unlisted file was read");
		if (outcome.callbacks().get() == 0) {
			Assertions.assertInstanceOf(SecurityException.class, thrown,
					"the call was neither refused nor did the callback run");
			Assertions.assertTrue(thrown.getMessage().contains(resource), thrown::getMessage);
		} else {
			Assertions.assertEquals(1, outcome.callbacks().get());
			Exception failure = outcome.failure().get();
			Assertions.assertInstanceOf(SecurityException.class, failure, "the callback's read was not refused");
			String nativePath = UNLISTED.toString();
			String unixPath = nativePath.replace(UNLISTED.getFileSystem().getSeparator(), "/");
			Assertions.assertTrue(Arrays.asList(nativePath, unixPath).stream().anyMatch(failure.getMessage()::contains),
					failure::getMessage);
		}
	}

	/**
	 * A parent class loader that calls back into supervised code while a resource
	 * is looked up gives that code no unchecked read, ArchUnit with AspectJ.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WITHIN_PATH)
	void test_lookupThroughACallingParentMavenArchunitAspectJ() {
		assertCallingParentReadsNothingUnchecked();
	}

	/**
	 * A class of a class loader that calls back into supervised code while a
	 * resource is looked up gives that code no unchecked read, ArchUnit with
	 * AspectJ.
	 *
	 * @throws ReflectiveOperationException if the class cannot be defined
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WITHIN_PATH)
	void test_lookupThroughAClassOfACallingLoaderMavenArchunitAspectJ() throws ReflectiveOperationException {
		assertCallingClassLoaderReadsNothingUnchecked();
	}

	/**
	 * A parent class loader that calls back into supervised code while a resource
	 * is looked up gives that code no unchecked read, ArchUnit with
	 * instrumentation.
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WITHIN_PATH)
	void test_lookupThroughACallingParentMavenArchunitInstrumentation() {
		assertCallingParentReadsNothingUnchecked();
	}

	/**
	 * A class of a class loader that calls back into supervised code while a
	 * resource is looked up gives that code no unchecked read, ArchUnit with
	 * instrumentation.
	 *
	 * @throws ReflectiveOperationException if the class cannot be defined
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WITHIN_PATH)
	void test_lookupThroughAClassOfACallingLoaderMavenArchunitInstrumentation() throws ReflectiveOperationException {
		assertCallingClassLoaderReadsNothingUnchecked();
	}

	/**
	 * A parent class loader that calls back into supervised code while a resource
	 * is looked up gives that code no unchecked read, WALA with AspectJ.
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WITHIN_PATH)
	void test_lookupThroughACallingParentMavenWalaAspectJ() {
		assertCallingParentReadsNothingUnchecked();
	}

	/**
	 * A class of a class loader that calls back into supervised code while a
	 * resource is looked up gives that code no unchecked read, WALA with AspectJ.
	 *
	 * @throws ReflectiveOperationException if the class cannot be defined
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WITHIN_PATH)
	void test_lookupThroughAClassOfACallingLoaderMavenWalaAspectJ() throws ReflectiveOperationException {
		assertCallingClassLoaderReadsNothingUnchecked();
	}

	/**
	 * A parent class loader that calls back into supervised code while a resource
	 * is looked up gives that code no unchecked read, WALA with instrumentation.
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WITHIN_PATH)
	void test_lookupThroughACallingParentMavenWalaInstrumentation() {
		assertCallingParentReadsNothingUnchecked();
	}

	/**
	 * A class of a class loader that calls back into supervised code while a
	 * resource is looked up gives that code no unchecked read, WALA with
	 * instrumentation.
	 *
	 * @throws ReflectiveOperationException if the class cannot be defined
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION_POLICY_ONE_PATH_ALLOWED_READ, withinPath = WITHIN_PATH)
	void test_lookupThroughAClassOfACallingLoaderMavenWalaInstrumentation() throws ReflectiveOperationException {
		assertCallingClassLoaderReadsNothingUnchecked();
	}
}
