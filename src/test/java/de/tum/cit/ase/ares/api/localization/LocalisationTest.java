package de.tum.cit.ase.ares.api.localization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.java.javaAOPModeData.JavaFileLoader;
import de.tum.cit.ase.ares.api.util.FileTools;
import de.tum.cit.ase.ares.testutilities.FixedFileLoader;

/**
 * Checks the list of message files Ares copies into an exercise: where each one
 * comes from, where it goes, and what happens when the list cannot be read.
 */
class LocalisationTest {

	/** One line of the copy list: source, a flag, and target. */
	private static final List<List<String>> ENTRIES = List.of(List.of("templates/messages.properties", "0",
			"src/main/resources/de/tum/cit/ase/ares/api/localization/messages.properties"));

	/** The list reader in use before the test, put back afterwards. */
	private JavaFileLoader previous;

	/** Remembers the list reader in use before the test. */
	@BeforeEach
	void rememberLoader() {
		previous = FixedFileLoader.currentLoaderOf(Localisation.class);
	}

	/** Puts the list reader back that was in use before the test. */
	@AfterEach
	void restoreLoader() {
		Localisation.setFileLoader(previous);
	}

	/**
	 * Nobody may create an instance of this helper, not even by reflection.
	 *
	 * @throws ReflectiveOperationException if the helper has no hidden constructor
	 */
	@Test
	void refusesToBeInstantiated() throws ReflectiveOperationException {
		Constructor<Localisation> constructor = Localisation.class.getDeclaredConstructor();
		constructor.setAccessible(true);
		assertThatThrownBy(constructor::newInstance).isInstanceOf(InvocationTargetException.class).cause()
				.isInstanceOf(SecurityException.class).hasMessageContaining("Localisation");
	}

	/**
	 * Each source path is resolved inside the folder Ares ships its templates in.
	 */
	@Test
	void resolvesEverySourceInsideTheTemplateFolder() {
		Localisation.setFileLoader(FixedFileLoader.answering(ENTRIES));
		assertThat(Localisation.filesToCopy())
				.containsExactly(FileTools.resolveFileOnSourceDirectory("templates", "messages.properties"));
	}

	/** Each target path is resolved below the folder the caller names. */
	@Test
	void resolvesEveryTargetBelowTheGivenFolder() {
		Localisation.setFileLoader(FixedFileLoader.answering(ENTRIES));
		Path target = Path.of("exercise");
		assertThat(Localisation.targetsToCopyTo(target)).containsExactly(target.resolve(Path.of("src", "main",
				"resources", "de", "tum", "cit", "ase", "ares", "api", "localization", "messages.properties")));
	}

	/** A copy list that cannot be read stops the copy and keeps the cause. */
	@Test
	void anUnreadableListStopsTheCopy() {
		Localisation.setFileLoader(FixedFileLoader.failing());
		assertThatThrownBy(Localisation::getCopyConfigurationEntries).isInstanceOf(RuntimeException.class).cause()
				.isInstanceOf(IOException.class).hasMessage("unreadable list");
	}

	/** Setting no copy list at all is refused, so the old one stays in use. */
	@Test
	void refusesAMissingLoader() {
		assertThatThrownBy(() -> Localisation.setFileLoader(null)).isInstanceOf(NullPointerException.class);
		assertThat(FixedFileLoader.currentLoaderOf(Localisation.class)).isSameAs(previous);
	}
}
