package de.tum.cit.ase.ares.api.aop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.aop.java.javaAOPModeData.JavaFileLoader;
import de.tum.cit.ase.ares.testutilities.FixedFileLoader;

/**
 * Checks how a runtime check mode reads its lists of files to copy and edit: a
 * list that cannot be read or that holds a malformed line stops the copy, and
 * the number in each line decides which values a copied file is filled with.
 */
class AOPModeConfigurationTest {

	/** The list reader in use before the test, put back afterwards. */
	private JavaFileLoader previous;

	/** Remembers the list reader in use before the test. */
	@BeforeEach
	void rememberLoader() {
		previous = FixedFileLoader.currentLoaderOf(AOPMode.class);
	}

	/** Puts the list reader back that was in use before the test. */
	@AfterEach
	void restoreLoader() {
		AOPMode.setFileLoader(previous);
	}

	/**
	 * Makes the lists answer with the given lines.
	 *
	 * @param given the lines, each a list of cells, or null to fail
	 */
	private static void answerWith(List<List<String>> given) {
		AOPMode.setFileLoader(given == null ? FixedFileLoader.failing() : FixedFileLoader.answering(given));
	}

	/** A list that cannot be read stops each of the three lookups. */
	@Test
	void anUnreadableListStopsTheCopy() {
		answerWith(null);
		assertThatThrownBy(AOPMode.ASPECTJ::getCopyFSConfigurationEntries).isInstanceOf(SecurityException.class)
				.hasCauseInstanceOf(IOException.class);
		assertThatThrownBy(AOPMode.ASPECTJ::getCopyNonFSConfigurationEntries).isInstanceOf(SecurityException.class)
				.hasCauseInstanceOf(IOException.class);
		assertThatThrownBy(AOPMode.ASPECTJ::getEditConfigurationEntries).isInstanceOf(SecurityException.class)
				.hasCauseInstanceOf(IOException.class);
	}

	/** An empty edit list is refused, while an empty copy list copies nothing. */
	@Test
	void onlyTheEditListMustNotBeEmpty() {
		answerWith(List.of());
		assertThatThrownBy(AOPMode.INSTRUMENTATION::getEditConfigurationEntries).isInstanceOf(SecurityException.class)
				.hasMessageContaining("edit");
		assertThat(AOPMode.INSTRUMENTATION.getCopyFSConfigurationEntries()).isEmpty();
	}

	/** A line that is missing, too short or holds a blank cell is refused. */
	@Test
	void aMalformedLineIsRefused() {
		List<List<String>> missing = new ArrayList<>();
		missing.add(null);
		answerWith(missing);
		assertThatThrownBy(AOPMode.ASPECTJ::getEditConfigurationEntries).isInstanceOf(SecurityException.class);
		answerWith(List.of(List.of("a", "1")));
		assertThatThrownBy(AOPMode.ASPECTJ::getEditConfigurationEntries).isInstanceOf(SecurityException.class);
		answerWith(List.of(List.of("a", " ", "c")));
		assertThatThrownBy(AOPMode.ASPECTJ::getEditConfigurationEntries).isInstanceOf(SecurityException.class);
		answerWith(List.of(Arrays.asList("a", null, "c")));
		assertThatThrownBy(AOPMode.ASPECTJ::getEditConfigurationEntries).isInstanceOf(SecurityException.class);
	}

	/**
	 * A copy line whose number is no whole number, is negative or is too large is
	 * refused.
	 *
	 * @param count the number in the line
	 */
	@ParameterizedTest
	@ValueSource(strings = { "two", "-1", "101" })
	void aBadCountIsRefused(String count) {
		answerWith(List.of(List.of("templates/A.java", count, "A.java")));
		assertThatThrownBy(AOPMode.ASPECTJ::getCopyNonFSConfigurationEntries).isInstanceOf(SecurityException.class)
				.hasMessageContaining(count);
	}

	/**
	 * The largest allowed number and an edit line that names no number are kept.
	 */
	@Test
	void theLargestCountIsKept() {
		answerWith(List.of(List.of("templates/A.java", "100", "A.java")));
		assertThat(AOPMode.ASPECTJ.getCopyFSConfigurationEntries()).hasSize(1);
		answerWith(List.of(List.of("header", "footer", "target")));
		assertThat(AOPMode.ASPECTJ.getEditConfigurationEntries()).hasSize(1);
	}

	/**
	 * A number of zero fills a file with the package twice and the main class, any
	 * other number with the package that many times.
	 */
	@Test
	void theCountDecidesTheValues() {
		answerWith(List.of(List.of("templates/A.java", "0", "A.java"), List.of("templates/B.java", "2", "B.java")));
		assertThat(AOPMode.ASPECTJ.placeholderValues()).containsExactly(
				new String[] { "de.tum.cit.ase", "de.tum.cit.ase", "Main" },
				new String[] { "de.tum.cit.ase", "de.tum.cit.ase" });
		assertThat(AOPMode.ASPECTJ.fsFormatValues("p", "M")).containsExactly(new String[] { "p", "p", "M" },
				new String[] { "p", "p" });
		assertThat(AOPMode.ASPECTJ.nonFSFormatValues("p", "M")).containsExactly(new String[] { "p", "p", "M" },
				new String[] { "p", "p" });
	}

	/**
	 * A line of the list of files to copy as text files is checked like any other
	 * copy line, so a bad number there is refused too.
	 *
	 * @param count the number in the line
	 */
	@ParameterizedTest
	@ValueSource(strings = { "two", "-1", "101" })
	void aBadCountInTheTextFileListIsRefused(String count) {
		answerWith(List.of(List.of("templates/A.java", count, "A.java")));
		assertThatThrownBy(AOPMode.ASPECTJ::getCopyFSConfigurationEntries).isInstanceOf(SecurityException.class)
				.hasMessageContaining(count);
	}
}
