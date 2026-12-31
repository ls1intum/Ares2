package de.tum.cit.ase.ares.api.aop.java;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;
import de.tum.cit.ase.ares.api.util.FileTools;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;
import de.tum.cit.ase.ares.testutilities.JavacFixtures;

/**
 * Checks that file permission paths are pinned to their real places once per
 * run, after installation and in the settings precompile generates, so a link
 * made later cannot move a permission.
 */
class JavaAOPTestCaseSettingsPinningTest {

	/** The folder all files of a test live in. */
	@TempDir
	Path root;

	/**
	 * {@code *}, an empty entry and a missing list stay as they are, so the checks
	 * still refuse an empty entry instead of reading it as the working directory.
	 */
	@Test
	void everyPathAnEmptyEntryAndNoListStayAsTheyAre() {
		assertThat(JavaAOPTestCaseSettings.pinnedPaths(null)).isNull();
		assertThat(JavaAOPTestCaseSettings.pinnedPaths(new String[] { "*" })).containsExactly("*");
		assertThat(JavaAOPTestCaseSettings.pinnedPaths(new String[] { "" })).containsExactly("");
	}

	/**
	 * A path that does not exist yet is pinned through its nearest existing folder,
	 * and a link made there later does not change the pin.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aLinkMadeLaterDoesNotMoveAPin() throws IOException {
		Path elsewhere = Files.createDirectories(root.resolve("elsewhere"));
		Path late = root.resolve("late");
		String first = JavaAOPTestCaseSettings.pinnedPaths(new String[] { late.toString() })[0];
		makeLink(late, elsewhere);

		assertThat(first).isEqualTo(root.toRealPath().resolve("late").toString());
		assertThat(JavaAOPTestCaseSettings.pinnedPaths(new String[] { late.toString() })).containsExactly(first);
	}

	/**
	 * A {@code ..} after a link is applied after the link, as the file system
	 * applies it, so the pin names the place the operating system reaches; a
	 * {@code ..} after a missing name drops the path. Skipped where the system
	 * applies {@code ..} first.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void aParentStepAfterALinkIsPinnedWhereTheSystemGoes() throws IOException {
		Path deep = Files.createDirectories(root.resolve("outside/deep"));
		Path work = Files.createDirectories(root.resolve("work"));
		makeLink(work.resolve("link"), deep);
		Assumptions.assumeTrue(Files.isDirectory(work.resolve("link/../deep")),
				"this system applies .. before it follows a link");

		assertThat(JavaAOPTestCaseSettings.pinnedPaths(new String[] { work.resolve("link/../x").toString() }))
				.containsExactly(root.toRealPath().resolve("outside/x").toString());
		assertThat(JavaAOPTestCaseSettings.pinnedPaths(new String[] { work.resolve("missing/../x").toString() }))
				.isEmpty();
	}

	/**
	 * A path made later as a real folder is pinned to where that folder really is.
	 *
	 * @throws IOException if the folder cannot be made
	 */
	@Test
	void aFolderMadeLaterMatchesItsPin() throws IOException {
		Path out = root.resolve("target/out");
		String pinned = JavaAOPTestCaseSettings.pinnedPaths(new String[] { out.toString() })[0];
		Files.createDirectories(out);

		assertThat(pinned).isEqualTo(out.toRealPath().toString());
	}

	/**
	 * A file permission list is pinned whenever it is written, whoever writes it,
	 * so a folder named through a link or another spelling, such as a short Windows
	 * name, still matches the real place a check compares; any other list is stored
	 * as written.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void everyWrittenFilePermissionListIsPinned() throws IOException {
		Path real = Files.createDirectories(root.resolve("real"));
		Path alias = root.resolve("alias");
		makeLink(alias, real);
		try {
			JavaAOPTestCase.setJavaAdviceSettingValue("pathsAllowedToBeRead",
					new String[] { alias.resolve("file.txt").toString() }, "ARCHUNIT", "ASPECTJ");
			JavaAOPTestCase.setJavaAdviceSettingValue("hostsAllowedToBeConnectedTo", new String[] { alias.toString() },
					"ARCHUNIT", "ASPECTJ");

			assertThat((String[]) AdviceSettings.read(AOPMode.ASPECTJ, "pathsAllowedToBeRead"))
					.containsExactly(real.toRealPath().resolve("file.txt").toString());
			assertThat((String[]) AdviceSettings.read(AOPMode.ASPECTJ, "hostsAllowedToBeConnectedTo"))
					.containsExactly(alias.toString());
		} finally {
			JavaAOPTestCaseSettings.reset();
		}
	}

	/**
	 * A delete list that names a link is stored with that link's own place, and
	 * both copies of the settings hold the link places together with the very list
	 * they belong to; a list with no link names none, and removing the list removes
	 * them.
	 *
	 * @throws IOException if a folder cannot be made
	 */
	@Test
	void theLinksAListNamesAreStoredWithThatVeryList() throws IOException {
		Path real = Files.createDirectories(root.resolve("real"));
		Path named = root.resolve("named");
		makeLink(named, real);
		try {
			JavaAOPTestCase.setJavaAdviceSettingValue("pathsAllowedToBeDeleted",
					new String[] { named.toString(), real.toString() }, "ARCHUNIT", "ASPECTJ");
			JavaAOPTestCase.setJavaAdviceSettingValue("pathsAllowedToBeCreated", new String[] { real.toString() },
					"ARCHUNIT", "ASPECTJ");
			for (AOPMode mode : List.of(AOPMode.ASPECTJ, AOPMode.INSTRUMENTATION)) {
				Object[] deleted = AdviceSettings.read(mode, "linkEntriesAllowedToBeDeleted");
				assertThat(deleted[0]).isSameAs(AdviceSettings.read(mode, "pathsAllowedToBeDeleted"));
				assertThat((String[]) deleted[1]).containsExactly(root.toRealPath().resolve("named").toString());
				Object[] created = AdviceSettings.read(mode, "linkEntriesAllowedToBeCreated");
				assertThat((String[]) created[1]).isEmpty();
			}
			JavaAOPTestCase.setJavaAdviceSettingValue("pathsAllowedToBeDeleted", null, "ARCHUNIT", "ASPECTJ");
			assertThat((Object) AdviceSettings.read(AOPMode.ASPECTJ, "linkEntriesAllowedToBeDeleted")).isNull();
		} finally {
			JavaAOPTestCase.setJavaAdviceSettingValue("pathsAllowedToBeCreated", null, "ARCHUNIT", "ASPECTJ");
			JavaAOPTestCaseSettings.reset();
		}
	}

	/**
	 * The settings precompile writes pin their file permission paths when the
	 * generated class is first used, not when it is written: a link made between
	 * the two is followed, and a link whose target is missing is dropped.
	 *
	 * @throws Exception if the settings cannot be written, compiled or read
	 */
	@Test
	void theGeneratedSettingsPinWhenFirstUsed() throws Exception {
		Path written = root.resolve("generated/JavaAOPTestCaseSettings.java");
		Path granted = root.resolve("granted");
		String body = JavaAOPTestCase.writeAOPTestCaseFile("ASPECTJ", "de.example", List.of(),
				List.of(new FilePermission(granted.toString(), false, true, true, false, false)), List.of(), List.of(),
				List.of());
		FileTools.createThreePartedFormatStringFile(AOPMode.ASPECTJ.threePartedFileHeader(), body,
				AOPMode.ASPECTJ.threePartedFileFooter(), written, new String[] { "de.tum.cit.ase" });
		Path real = Files.createDirectories(root.resolve("real"));
		makeLink(granted, real);
		Path classes = JavacFixtures.compileSources(System.getProperty("java.class.path"),
				Files.createDirectories(root.resolve("classes")), List.of(written));

		try (GeneratedSettingsLoader loader = new GeneratedSettingsLoader(classes)) {
			Class<?> settings = loader.loadClass(JavaAOPTestCaseSettings.class.getName());
			assertThat(settings).isNotSameAs(JavaAOPTestCaseSettings.class);
			assertThat(read(settings, "pathsAllowedToBeCreated")).containsExactly(real.toRealPath().toString());
			assertThat(read(settings, "pathsAllowedToBeOverwritten")).containsExactly(real.toRealPath().toString());
			Object[] createdLinks = (Object[]) field(settings, "linkEntriesAllowedToBeCreated");
			assertThat(createdLinks[0]).isSameAs(field(settings, "pathsAllowedToBeCreated"));
			assertThat((String[]) createdLinks[1]).containsExactly(root.toRealPath().resolve("granted").toString());
			assertThat((String[]) ((Object[]) field(settings, "linkEntriesAllowedToBeDeleted"))[1]).isEmpty();
			assertThat((String[]) settings.getMethod("pinnedPaths", String[].class).invoke(null,
					(Object) new String[] { "" })).containsExactly("");
			Path dangling = root.resolve("dangling");
			makeLink(dangling, root.resolve("nowhere"));
			assertThat((String[]) settings.getMethod("pinnedPaths", String[].class).invoke(null,
					(Object) new String[] { dangling.toString() })).isEmpty();
			Path deep = Files.createDirectories(root.resolve("outside/deep"));
			makeLink(root.resolve("pivot"), deep);
			if (Files.isDirectory(root.resolve("pivot/../deep"))) {
				assertThat((String[]) settings.getMethod("pinnedPaths", String[].class).invoke(null,
						(Object) new String[] { root.resolve("pivot/../x").toString() }))
								.containsExactly(root.toRealPath().resolve("outside/x").toString());
			}
		}
	}

	/**
	 * Reads a list setting of a settings class, initialising it.
	 *
	 * @param settings the class
	 * @param name     the setting
	 * @return its value
	 * @throws ReflectiveOperationException if it cannot be read
	 */
	private static String[] read(Class<?> settings, String name) throws ReflectiveOperationException {
		return (String[]) field(settings, name);
	}

	/**
	 * Reads any setting of a settings class, initialising it.
	 *
	 * @param settings the class
	 * @param name     the setting
	 * @return its value
	 * @throws ReflectiveOperationException if it cannot be read
	 */
	private static Object field(Class<?> settings, String name) throws ReflectiveOperationException {
		Field field = settings.getDeclaredField(name);
		field.setAccessible(true);
		return field.get(null);
	}

	/**
	 * Makes a symbolic link, or skips the test where the file system cannot. An
	 * Ares refusal is not a file system limit, so it fails the test.
	 *
	 * @param link   the link
	 * @param target where it points
	 */
	private static void makeLink(Path link, Path target) {
		try {
			Files.createSymbolicLink(link, target);
		} catch (UnsupportedOperationException | IOException noLinks) {
			Assumptions.abort("This file system cannot make symbolic links: " + noLinks);
		}
	}

	/**
	 * Loads the generated settings class and its nested classes itself, everything
	 * else from the test's loader.
	 */
	private static final class GeneratedSettingsLoader extends URLClassLoader {

		/**
		 * Creates the loader.
		 *
		 * @param classes the folder of the generated class
		 * @throws IOException if the folder has no URL
		 */
		GeneratedSettingsLoader(Path classes) throws IOException {
			super(new URL[] { classes.toUri().toURL() }, JavaAOPTestCaseSettingsPinningTest.class.getClassLoader());
		}

		/**
		 * Loads the settings class and its nested classes from the generated folder
		 * first.
		 *
		 * @param name    the class name
		 * @param resolve whether to link it
		 * @return the class
		 * @throws ClassNotFoundException if it is not found
		 */
		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			String settings = JavaAOPTestCaseSettings.class.getName();
			if (!settings.equals(name) && !name.startsWith(settings + "$")) {
				return super.loadClass(name, resolve);
			}
			synchronized (getClassLoadingLock(name)) {
				Class<?> loaded = findLoadedClass(name);
				return loaded != null ? loaded : findClass(name);
			}
		}
	}
}
