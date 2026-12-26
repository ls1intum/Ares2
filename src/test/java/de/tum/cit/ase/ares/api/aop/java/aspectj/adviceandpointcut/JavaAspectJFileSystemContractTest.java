package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.nio.file.spi.FileSystemProvider;
import java.util.List;
import java.util.prefs.Preferences;

import org.aspectj.lang.JoinPoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.AdviceSettings;
import de.tum.cit.ase.ares.testutilities.FileSystemContract;
import de.tum.cit.ase.ares.testutilities.NameOrderFixture;

import example.student.BaselineAdviceProbe;
import example.student.BaselineAdviceProbe.Call;

/** Runs the shared file rules against the AspectJ backend. */
class JavaAspectJFileSystemContractTest extends FileSystemContract {

	/**
	 * Selects the AspectJ backend.
	 *
	 * @return {@link AOPMode#ASPECTJ}
	 */
	@Override
	protected AOPMode fileSystemMode() {
		return AOPMode.ASPECTJ;
	}

	/**
	 * This backend's field lookup counts among the declared fields sorted by name.
	 */
	@Test
	void aFieldIsFoundAtItsPlace() {
		NameOrderFixture.assertLookupCountsInNameOrder(JavaAspectJFileSystemAdviceDefinitions.class);
	}

	/**
	 * Calls a hidden helper of this backend's file checks.
	 *
	 * @param name      the helper
	 * @param types     its parameter types
	 * @param arguments the arguments
	 * @param <T>       the type of the result
	 * @return the result
	 */
	private static <T> T helper(String name, Class<?>[] types, Object... arguments) {
		return AdviceSettings.call(JavaAspectJFileSystemAdviceDefinitions.class, name, types, arguments);
	}

	/**
	 * A folder that is missing, unreadable or not named resolves to nothing, and an
	 * existing one to its real location.
	 *
	 * @param directory the test folder
	 * @throws IOException if the folder cannot be resolved
	 */
	@Test
	void onlyAnExistingFolderResolves(@TempDir Path directory) throws IOException {
		Class<?>[] types = new Class<?>[] { String.class };
		assertThat((Path) helper("resolveRealDirectory", types, (Object) null)).isNull();
		assertThat((Path) helper("resolveRealDirectory", types, directory.resolve("missing").toString())).isNull();
		assertThat((Path) helper("resolveRealDirectory", types, "bad\u0000name")).isNull();
		assertThat((Path) helper("resolveRealDirectory", types, directory.toString()))
				.isEqualTo(directory.toRealPath());
	}

	/**
	 * A provider from outside the JDK is noticed among the installed ones, since it
	 * could answer for an archive the code named.
	 */
	@Test
	void aProviderFromOutsideTheJdkIsNoticed() {
		Class<?>[] types = { List.class };
		assertThat((Boolean) helper("isAnyFromOutsideTheJdk", types, FileSystemProvider.installedProviders()))
				.isFalse();
		assertThat((Boolean) helper("isAnyFromOutsideTheJdk", types, List.of("a JDK object", this))).isTrue();
	}

	/**
	 * A class without the named field is refused rather than read at a guessed
	 * place.
	 */
	@Test
	void aMissingFieldIsRefused() {
		assertThatThrownBy(() -> helper("findFieldIndex", new Class<?>[] { Class.class, String.class }, Object.class,
				"noSuchField")).isInstanceOf(SecurityException.class).hasMessageContaining("noSuchField");
		assertThat((Integer) helper("findFieldIndex", new Class<?>[] { Class.class, String.class }, File.class, "path"))
				.isNotNegative();
	}

	/**
	 * Running a program or an unknown action on the preferences store needs a rule
	 * allowing every path, like any other action on it.
	 */
	@Test
	void thePreferencesStoreRefusesExecutingAndUnknownActions() {
		AdviceSettings.set(fileSystemMode(), "pathsAllowedToBeExecuted", new String[] { "/tmp" });
		Call flush = new Call(Preferences.class, "flush", "()", new Class<?>[0], new Object[0], null);
		assertThatThrownBy(() -> BaselineAdviceProbe.check(fileSystemMode(), "execute", flush))
				.isInstanceOf(SecurityException.class);
		assertThatThrownBy(() -> BaselineAdviceProbe.check(fileSystemMode(), "list", flush))
				.isInstanceOf(SecurityException.class).hasMessageContaining("list");
		AdviceSettings.set(fileSystemMode(), "pathsAllowedToBeExecuted", new String[] { "*" });
		assertThatCode(() -> BaselineAdviceProbe.check(fileSystemMode(), "execute", flush)).doesNotThrowAnyException();
	}

	/**
	 * A check of one argument's role without any argument checks nothing, even
	 * under an empty list.
	 */
	@Test
	void aRoleCheckWithoutArgumentsChecksNothing() {
		assertThatCode(() -> {
			Method role = JavaAspectJFileSystemAdviceDefinitions.class.getDeclaredMethod("checkSinglePathRole",
					String.class, String[].class, Object[].class, boolean.class, String.class, String.class,
					String.class, JoinPoint.class);
			role.setAccessible(true);
			role.invoke(JavaAspectJFileSystemAdviceDefinitions.aspectOf(), "read", new String[0], new Object[0], false,
					"m", null, "s", null);
		}).doesNotThrowAnyException();
	}
}
