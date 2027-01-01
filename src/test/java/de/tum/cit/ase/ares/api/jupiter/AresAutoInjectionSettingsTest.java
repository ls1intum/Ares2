package de.tum.cit.ase.ares.api.jupiter;

import static de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings.AGENT_ENABLED;
import static de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings.ENABLED;
import static de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings.JUNIT_PROPERTIES_FILE;
import static de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings.PROJECT_DIR;
import static de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings.STANDARD_POLICY;
import static de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings.TEST_CLASSES_DIRS;
import static de.tum.cit.ase.ares.api.jupiter.AresAutoInjectionSettings.WEAVER_ENABLED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.MethodOrderer.MethodName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.testutilities.AutoInjectionRun;
import de.tum.cit.ase.ares.testutilities.LocalizedRefusal;

class AresAutoInjectionSettingsTest {

	/** The settings each fixture test read. */
	private static final List<AresAutoInjectionSettings> READ = new CopyOnWriteArrayList<>();

	/** A folder of the test's own. */
	@TempDir
	Path temporaryFolder;

	/**
	 * The settings of an active build plugin.
	 *
	 * @return the settings
	 */
	private Map<String, String> active() {
		return AutoInjectionRun.activeParameters(temporaryFolder.toString());
	}

	/**
	 * Reads the settings from the given values.
	 *
	 * @param parameters the values
	 * @return the settings
	 */
	private static AresAutoInjectionSettings read(Map<String, String> parameters) {
		return AresAutoInjectionSettings.read(key -> Optional.ofNullable(parameters.get(key)),
				AresAutoInjectionSettingsTest.class.getClassLoader());
	}

	/** Without activation key everything keeps its old meaning. */
	@Test
	void withoutActivationKeyEverythingKeepsItsOldMeaning() {
		AresAutoInjectionSettings settings = read(Map.of(ENABLED, "flase"));
		assertFalse(settings.active());
		assertFalse(settings.switchedOff());
	}

	/** No readiness file is needed. */
	@Test
	void noReadinessFileIsNeeded() {
		assertFalse(AresAutoInjectionSettings.REQUIRED_KEYS.contains("ares.readiness.file"));
		assertTrue(read(active()).supervising());
	}

	/** Reads every setting under its new name. */
	@Test
	void readsEverySettingUnderItsNewName() {
		Map<String, String> parameters = active();
		parameters.put(STANDARD_POLICY, "SecurityPolicy.yaml");
		parameters.put(AGENT_ENABLED, "FALSE");
		parameters.put(WEAVER_ENABLED, "false");
		AresAutoInjectionSettings settings = read(parameters);
		assertTrue(settings.supervising());
		assertEquals("SecurityPolicy.yaml", settings.standardPolicy());
		assertFalse(settings.instrumentationAgentEnabled());
		assertFalse(settings.aspectjWeaverEnabled());
		assertEquals(List.of(temporaryFolder.toAbsolutePath()), settings.testClassesDirectories());
	}

	/** Switched off when the exercise disables Ares. */
	@Test
	void switchedOffWhenTheExerciseDisablesAres() {
		Map<String, String> parameters = active();
		parameters.put(ENABLED, "false");
		AresAutoInjectionSettings settings = read(parameters);
		assertTrue(settings.switchedOff());
		assertFalse(settings.supervising());
	}

	/** Missing key is refused in both languages. */
	@Test
	void missingKeyIsRefusedInBothLanguages() {
		Map<String, String> parameters = active();
		parameters.remove(WEAVER_ENABLED);
		LocalizedRefusal.assertInBothLanguages(SecurityException.class, () -> read(parameters),
				"security.autoinjection.setting.missing", WEAVER_ENABLED);
	}

	/** Malformed boolean is refused in both languages. */
	@Test
	void malformedBooleanIsRefusedInBothLanguages() {
		Map<String, String> parameters = active();
		parameters.put(ENABLED, "flase");
		LocalizedRefusal.assertInBothLanguages(SecurityException.class, () -> read(parameters),
				"security.autoinjection.setting.invalid", ENABLED, "flase");
	}

	/** Relative folders are refused. */
	@Test
	void relativeFoldersAreRefused() {
		Map<String, String> relative = active();
		relative.put(PROJECT_DIR, "relative/project");
		assertThrows(SecurityException.class, () -> read(relative));
	}

	/**
	 * A space at the end of a folder name stays, so Ares reads the folder the
	 * plugin named and not a different one. Windows does not allow such a name.
	 */
	@Test
	void spaceAtTheEndOfAFolderNameIsKept() {
		assumeTrue(File.separatorChar == '/');
		Map<String, String> parameters = active();
		String padded = temporaryFolder + "/exercise ";
		parameters.put(PROJECT_DIR, padded);
		assertEquals(Path.of(padded), read(parameters).projectDirectory());
	}

	/**
	 * A folder setting that is no path at all, such as one holding a NUL character,
	 * is refused in both languages rather than read as some other folder.
	 */
	@Test
	void unparsablePathIsRefusedInBothLanguages() {
		Map<String, String> parameters = active();
		String unparsable = "/project\u0000folder";
		parameters.put(PROJECT_DIR, unparsable);
		LocalizedRefusal.assertInBothLanguages(SecurityException.class, () -> read(parameters),
				"security.autoinjection.setting.invalid", PROJECT_DIR, unparsable);
	}

	/** A class loader whose class path cannot be read. */
	private static final class UnreadableClassPath extends ClassLoader {

		/** Creates the loader without a parent. */
		UnreadableClassPath() {
			super(null);
		}

		/**
		 * Fails for every name.
		 *
		 * @param name the resource
		 * @return nothing
		 * @throws IOException always
		 */
		@Override
		public Enumeration<URL> getResources(String name) throws IOException {
			throw new IOException("the class path cannot be read");
		}
	}

	/**
	 * A class path whose JUnit settings files cannot be listed refuses the run,
	 * since a student file among them could name an Ares key unseen.
	 */
	@Test
	void unreadableClassPathIsRefusedInBothLanguages() {
		ClassLoader unreadable = new UnreadableClassPath();
		LocalizedRefusal.assertInBothLanguages(SecurityException.class,
				() -> AresAutoInjectionSettings.read(key -> Optional.ofNullable(active().get(key)), unreadable),
				"security.autoinjection.setting.classpath", JUNIT_PROPERTIES_FILE);
	}

	/** Reads without workflow. */
	@Test
	void readsWithoutWorkflow() {
		assertEquals(List.of(ENABLED, STANDARD_POLICY, AGENT_ENABLED, WEAVER_ENABLED, PROJECT_DIR, TEST_CLASSES_DIRS),
				AresAutoInjectionSettings.REQUIRED_KEYS);
		assertTrue(read(active()).supervising());
	}

	/** Leftover workflow parameter is ignored. */
	@Test
	void leftoverWorkflowParameterIsIgnored() {
		Map<String, String> leftover = active();
		leftover.put("ares.workflow", "PRECOMPILE");
		assertEquals(read(active()), read(leftover));
	}

	/** Class path JUnit file naming an Ares key is refused. */
	@Test
	void classPathJUnitFileNamingAnAresKeyIsRefused() throws IOException {
		Files.writeString(temporaryFolder.resolve(JUNIT_PROPERTIES_FILE), ENABLED + "=false\n");
		try (URLClassLoader loader = new URLClassLoader(new URL[] { temporaryFolder.toUri().toURL() }, null)) {
			URL resource = loader.getResource(JUNIT_PROPERTIES_FILE);
			LocalizedRefusal.assertInBothLanguages(SecurityException.class,
					() -> AresAutoInjectionSettings.read(key -> Optional.ofNullable(active().get(key)), loader),
					"security.autoinjection.setting.classpath", resource);
		}
	}

	/** Class path JUnit file without Ares keys is accepted. */
	@Test
	void classPathJUnitFileWithoutAresKeysIsAccepted() throws IOException {
		Files.writeString(temporaryFolder.resolve(JUNIT_PROPERTIES_FILE),
				"junit.jupiter.extensions.autodetection.enabled=true" + System.lineSeparator());
		try (URLClassLoader loader = new URLClassLoader(new URL[] { temporaryFolder.toUri().toURL() }, null)) {
			assertTrue(AresAutoInjectionSettings.read(key -> Optional.ofNullable(active().get(key)), loader).active());
		}
	}

	/** Folder list is split at the path separator. */
	@Test
	void folderListIsSplitAtThePathSeparator() {
		Map<String, String> parameters = active();
		Path second = temporaryFolder.resolve("second");
		parameters.put(TEST_CLASSES_DIRS, temporaryFolder + File.pathSeparator + second + File.pathSeparator);
		assertEquals(List.of(temporaryFolder.toAbsolutePath(), second.toAbsolutePath()),
				read(parameters).testClassesDirectories());
	}

	/** Records the settings each fixture test runs under. */
	public static class SettingsReader implements BeforeEachCallback {
		/**
		 * Records the settings the test runs under.
		 *
		 * @param context the context of the test
		 */
		@Override
		public void beforeEach(ExtensionContext context) {
			READ.add(AresAutoInjectionSettings.of(context));
		}
	}

	/** Reads the settings twice in one run, changing a property in between. */
	@ExtendWith(SettingsReader.class)
	@TestMethodOrder(MethodName.class)
	static class FreezeFixture {
		/** Changes a property after the first read. */
		@Test
		void first() {
			System.setProperty(ENABLED, "false");
		}

		/** Checks that the settings were read twice. */
		@Test
		void second() {
			assertTrue(READ.size() > 1);
		}
	}

	/** Values are frozen after the first read. */
	@Test
	void valuesAreFrozenAfterTheFirstRead() {
		READ.clear();
		Map<String, String> parameters = active();
		try {
			AutoInjectionRun.run(parameters, selectClass(FreezeFixture.class)).testEvents()
					.assertStatistics(statistics -> statistics.succeeded(2));
		} finally {
			System.clearProperty(ENABLED);
		}
		assertEquals(2, READ.size());
		assertSame(READ.get(0), READ.get(1));
		assertTrue(READ.get(1).enabledForThisExercise());
	}
}
