package de.tum.cit.ase.ares.api.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Checks the placeholder expansion. Isolated, because some tests change JVM
 * settings for a moment that other tests must not see.
 */
@Isolated
class YamlPlaceholderResolverTest {

	@Test
	void rejectsInstantiationWithTheStandardUtilityError() throws Exception {
		Constructor<YamlPlaceholderResolver> constructor = YamlPlaceholderResolver.class.getDeclaredConstructor();
		constructor.setAccessible(true);

		assertThatThrownBy(constructor::newInstance).isInstanceOf(InvocationTargetException.class)
				.hasCauseInstanceOf(SecurityException.class).cause()
				.hasMessage(Messages.localized("security.general.utility.initialization", "YamlPlaceholderResolver"));
	}

	@Test
	void expandsProjectRootPlaceholder() {
		String userDir = System.getProperty("user.dir");
		String resolved = YamlPlaceholderResolver.expand("path: ${PROJECT_ROOT}/build/classes");
		assertThat(resolved).isEqualTo("path: " + userDir + "/build/classes");
	}

	@Test
	void expandsJavaHomePlaceholder() {
		String javaHome = System.getProperty("java.home");
		String resolved = YamlPlaceholderResolver.expand("jdk: ${java.home}");
		assertThat(resolved).isEqualTo("jdk: " + javaHome);
	}

	@Test
	void expandsUserHomePlaceholder() {
		String userHome = System.getProperty("user.home");
		String resolved = YamlPlaceholderResolver.expand("cache: ${user.home}/.gradle/jdks");
		assertThat(resolved).isEqualTo("cache: " + userHome + "/.gradle/jdks");
	}

	@Test
	void expandsMultipleOccurrencesOfTheSamePlaceholder() {
		String userDir = System.getProperty("user.dir");
		String resolved = YamlPlaceholderResolver.expand("a: ${PROJECT_ROOT}/x\nb: ${PROJECT_ROOT}/y");
		assertThat(resolved).isEqualTo("a: " + userDir + "/x\nb: " + userDir + "/y");
	}

	@Test
	void expandsAllPlaceholdersInTheSameContent() {
		String userDir = System.getProperty("user.dir");
		String javaHome = System.getProperty("java.home");
		String userHome = System.getProperty("user.home");
		String tmpDir = System.getProperty("java.io.tmpdir");
		String resolved = YamlPlaceholderResolver
				.expand("p: ${PROJECT_ROOT}\nj: ${java.home}\nu: ${user.home}\nt: ${java.io.tmpdir}");
		assertThat(resolved).isEqualTo("p: " + userDir + "\nj: " + javaHome + "\nu: " + userHome + "\nt: " + tmpDir);
	}

	@Test
	void expandsJavaIoTmpdirPlaceholder() {
		String tmpDir = System.getProperty("java.io.tmpdir");
		String resolved = YamlPlaceholderResolver.expand("tmp: ${java.io.tmpdir}");
		assertThat(resolved).isEqualTo("tmp: " + tmpDir);
	}

	@Test
	void leavesUnknownPlaceholdersUntouched() {
		String resolved = YamlPlaceholderResolver.expand("path: ${UNKNOWN}/data");
		assertThat(resolved).isEqualTo("path: ${UNKNOWN}/data");
	}

	@Test
	void leavesContentWithoutPlaceholdersUnchanged() {
		String resolved = YamlPlaceholderResolver.expand("regardingTimeouts:\n  - timeout: 3000");
		assertThat(resolved).isEqualTo("regardingTimeouts:\n  - timeout: 3000");
	}

	/** A setting that was unset becomes the empty string. */
	@Test
	void replacesWithEmptyStringWhenSystemPropertyIsUnset() {
		String resolved = YamlPlaceholderResolver.expand("home: ${user.home}", Path.of("/project"),
				Map.of("java.home", "/jdk"));
		assertThat(resolved).isEqualTo("home: ");
	}

	/**
	 * Changing or clearing a setting after the first use changes no expansion, so
	 * code running later cannot widen what a policy allows.
	 */
	@Test
	void ignoresSettingsChangedAfterTheFirstUse() {
		String content = "p: ${PROJECT_ROOT}\nj: ${java.home}\nu: ${user.home}\nt: ${java.io.tmpdir}";
		String before = YamlPlaceholderResolver.expand(content);
		Map<String, String> originals = new HashMap<>();
		for (String property : List.of("java.home", "user.home", "java.io.tmpdir", "user.dir")) {
			originals.put(property, System.getProperty(property));
		}
		try {
			System.setProperty("java.home", "/changed-home");
			System.setProperty("java.io.tmpdir", "/");
			System.setProperty("user.dir", "/changed-dir");
			System.clearProperty("user.home");
			assertThat(YamlPlaceholderResolver.expand(content)).isEqualTo(before);
		} finally {
			originals.forEach(YamlPlaceholderResolverTest::restore);
		}
	}

	/** An explicit project root wins over the working folder seen at first use. */
	@Test
	void usesAnExplicitProjectRoot() {
		Path root = Path.of("/explicit/root").toAbsolutePath().normalize();
		assertThat(YamlPlaceholderResolver.expand("p: ${PROJECT_ROOT}", root)).isEqualTo("p: " + root);
	}

	/**
	 * A resolver loaded fresh takes the settings at its own first use and keeps
	 * them when they change afterwards.
	 */
	@Test
	void takesTheSettingsWhenFirstUsed() throws Exception {
		String original = System.getProperty("java.io.tmpdir");
		ResolverOnlyLoader loader = new ResolverOnlyLoader(YamlPlaceholderResolverTest.class.getClassLoader());
		try {
			System.setProperty("java.io.tmpdir", "/first-use");
			Class<?> fresh = loader.loadClass(YamlPlaceholderResolver.class.getName());
			assertThat(fresh.getClassLoader()).isSameAs(loader);
			Method expand = fresh.getMethod("expand", String.class, Path.class);
			assertThat(expand.invoke(null, "t: ${java.io.tmpdir}", Path.of("/p"))).isEqualTo("t: /first-use");
			System.setProperty("java.io.tmpdir", "/later");
			assertThat(expand.invoke(null, "t: ${java.io.tmpdir}", Path.of("/p"))).isEqualTo("t: /first-use");
		} finally {
			restore("java.io.tmpdir", original);
		}
	}

	/**
	 * Puts a JVM setting back as it was.
	 *
	 * @param property the setting
	 * @param value    its former value, or null if it was unset
	 */
	private static void restore(String property, String value) {
		if (value == null) {
			System.clearProperty(property);
		} else {
			System.setProperty(property, value);
		}
	}

	/**
	 * Defines only YamlPlaceholderResolver itself, from its class file, and asks
	 * the parent for every other class, so the resolver initialises anew.
	 */
	private static final class ResolverOnlyLoader extends ClassLoader {

		/**
		 * Creates the loader.
		 *
		 * @param parent the loader for every other class
		 */
		private ResolverOnlyLoader(ClassLoader parent) {
			super(parent);
		}

		/**
		 * Defines the resolver anew and delegates every other name.
		 *
		 * @param name    the binary class name
		 * @param resolve whether to link the class
		 * @return the class
		 * @throws ClassNotFoundException if the class cannot be found
		 */
		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			if (!YamlPlaceholderResolver.class.getName().equals(name)) {
				return super.loadClass(name, resolve);
			}
			synchronized (getClassLoadingLock(name)) {
				Class<?> loaded = findLoadedClass(name);
				if (loaded != null) {
					return loaded;
				}
				try (InputStream input = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
					byte[] bytes = Objects.requireNonNull(input, name).readAllBytes();
					return defineClass(name, bytes, 0, bytes.length);
				} catch (IOException unreadable) {
					throw new ClassNotFoundException(name, unreadable);
				}
			}
		}
	}

	/**
	 * Expanding with given property values uses those values, not the ones taken at
	 * first use.
	 */
	@Test
	void expandsWithTheGivenPropertyValues() {
		Map<String, String> given = Map.of("java.home", "given-home", "user.home", "given-user", "java.io.tmpdir",
				"given-tmp");

		String expanded = YamlPlaceholderResolver.expand("${user.home}/${java.io.tmpdir}", Path.of("root"), given);

		assertThat(expanded).isEqualTo("given-user/given-tmp");
	}
}
