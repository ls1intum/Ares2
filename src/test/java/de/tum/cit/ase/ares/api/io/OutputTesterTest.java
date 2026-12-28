package de.tum.cit.ase.ares.api.io;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.CharBuffer;
import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;

/**
 * Checks how the recorder of console output cuts what a test prints into
 * numbered lines, and how it compares those lines with the lines a test
 * expects.
 */
class OutputTesterTest {

	/** The option that keeps a last empty line, as a one-element array. */
	private static final OutputTestOptions[] KEEP_LAST_EMPTY = { OutputTestOptions.DONT_IGNORE_LAST_EMPTY_LINE };

	/**
	 * Hands one chunk of printed text to a recorder, as the output stream does on a
	 * flush.
	 *
	 * @param tester the recorder
	 * @param text   the printed text
	 */
	private static void print(OutputTester tester, String text) {
		tester.acceptOutput(CharBuffer.wrap(text));
	}

	/**
	 * Builds a recorder that has already been given some text.
	 *
	 * @param text the printed text
	 * @return the recorder
	 */
	private static OutputTester recorded(String text) {
		OutputTester tester = new OutputTester();
		print(tester, text);
		return tester;
	}

	/**
	 * A line feed, a carriage return with a line feed, and a carriage return alone
	 * each end exactly one line, and the lines are numbered from 1.
	 */
	@Test
	void everyKindOfLineEndEndsExactlyOneLine() {
		OutputTester tester = recorded("a\nb\r\nc\rd");

		List<Line> lines = tester.getLines();

		assertThat(lines).extracting(Line::text).containsExactly("a", "b", "c", "d");
		assertThat(lines).extracting(Line::lineNumber).containsExactly(1, 2, 3, 4);
		assertThat(lines).extracting(Line::isComplete).containsExactly(true, true, true, false);
	}

	/**
	 * Two line ends in a row leave an empty line between them, while a carriage
	 * return followed by a line feed does not, and a carriage return followed by
	 * text does not swallow a later line feed.
	 */
	@Test
	void twoLineEndsInARowLeaveAnEmptyLine() {
		assertEquals(List.of("a", "", "b"), recorded("a\n\nb").getLinesAsString());
		assertEquals(List.of("a", "", "b"), recorded("a\r\rb").getLinesAsString());
		assertEquals(List.of("a", "", "b"), recorded("a\r\n\r\nb").getLinesAsString());
		assertEquals(List.of("a", "", "b"), recorded("a\n\r\nb").getLinesAsString());
		assertEquals(List.of("a", "b", "c"), recorded("a\rb\nc").getLinesAsString());
	}

	/**
	 * Text printed in several chunks without a line end continues the same line
	 * object until a line end comes.
	 */
	@Test
	void chunksWithoutALineEndContinueTheSameLine() {
		OutputTester tester = new OutputTester();
		print(tester, "ab");
		Line started = tester.getCurrentLine().orElseThrow();
		print(tester, "cd\n");
		print(tester, "e");

		assertEquals(List.of("abcd", "e"), tester.getLinesAsString());
		assertSame(started, tester.getLines().get(0));
		assertTrue(started.isComplete());
	}

	/**
	 * An empty chunk records nothing, not even an empty line, and a fresh recorder
	 * has no current line.
	 */
	@Test
	void anEmptyChunkRecordsNothing() {
		OutputTester tester = new OutputTester();
		print(tester, "");

		assertTrue(tester.getCurrentLine().isEmpty());
		assertTrue(tester.getLines(KEEP_LAST_EMPTY).isEmpty());
	}

	/**
	 * A last empty line, which is what a final line end leaves, is left out unless
	 * the option asks to keep it.
	 */
	@Test
	void theLastEmptyLineIsLeftOutUnlessAskedFor() {
		OutputTester tester = recorded("a\nb\n");

		assertEquals(List.of("a", "b"), tester.getLinesAsString());
		assertEquals(List.of("a", "b", ""), tester.getLinesAsString(KEEP_LAST_EMPTY));
		assertEquals("a\nb", tester.getOutputAsString());
		assertEquals("a\nb\n", tester.getOutputAsString(KEEP_LAST_EMPTY));
		assertEquals(2, tester.getLines().size());
		assertEquals(3, tester.getLines(KEEP_LAST_EMPTY).size());
	}

	/** A last line with text is kept, with or without the option. */
	@Test
	void aLastLineWithTextIsKept() {
		OutputTester tester = recorded("a\nb");

		assertEquals(List.of("a", "b"), tester.getLinesAsString());
		assertEquals(List.of("a", "b"), tester.getLinesAsString(KEEP_LAST_EMPTY));
	}

	/** A recorder that got nothing gives no lines and an empty text. */
	@Test
	void aRecorderWithoutOutputGivesNoLines() {
		OutputTester tester = new OutputTester();

		assertTrue(tester.getLines().isEmpty());
		assertEquals("", tester.getOutputAsString());
	}

	/**
	 * The old accessor gives every line, the last empty one included, and none of
	 * the returned lists can be changed.
	 */
	@Test
	@SuppressWarnings("deprecation")
	void theOldAccessorGivesEveryLineAndNoListCanBeChanged() {
		OutputTester tester = recorded("a\n");

		assertThat(tester.getOutput()).extracting(Line::text).containsExactly("a", "");
		assertThrows(UnsupportedOperationException.class, () -> tester.getOutput().clear());
		assertThrows(UnsupportedOperationException.class, () -> tester.getLines().clear());
		assertThrows(UnsupportedOperationException.class, () -> tester.getLinesAsString().clear());
	}

	/** Resetting forgets every recorded line, and recording starts over at 1. */
	@Test
	void resettingForgetsEveryLine() {
		OutputTester tester = recorded("a\nb\n");
		tester.resetOutput();

		assertTrue(tester.getLines(KEEP_LAST_EMPTY).isEmpty());
		print(tester, "c\n");
		assertEquals(1, tester.getLines().get(0).lineNumber());
	}

	/** The AssertJ entry points check the joined text and the list of lines. */
	@Test
	void theAssertJEntryPointsCheckTheRecordedOutput() {
		OutputTester tester = recorded("a\nb\n");

		tester.assertThat().isEqualTo("a\nb");
		tester.assertThat(KEEP_LAST_EMPTY).isEqualTo("a\nb\n");
		tester.assertThatLines().containsExactly("a", "b");
		tester.assertThatLines(KEEP_LAST_EMPTY).containsExactly("a", "b", "");
	}

	/**
	 * A plain expected line is compared as literal text, so a dot or a space in it
	 * is not read as part of a regular expression.
	 */
	@Test
	void aPlainExpectedLineIsLiteralText() {
		OutputTester tester = recorded("x.y z\n");

		assertDoesNotThrow(() -> tester.assertLinesMatch("literal", "x.y z"));
		assertThrows(AssertionFailedError.class, () -> recorded("xay z\n").assertLinesMatch("literal", "x.y z"));
		assertThrows(AssertionFailedError.class, () -> recorded("x.yz\n").assertLinesMatch("literal", "x.y z"));
	}

	/**
	 * A line with bars or arrows only at its start is literal text, not a regular
	 * expression and not a skip.
	 */
	@Test
	void aLineMarkedOnlyAtItsStartIsLiteralText() {
		assertDoesNotThrow(() -> recorded("||4\n").assertLinesMatch("half", "||4"));
		assertThrows(AssertionFailedError.class, () -> recorded("||44\n").assertLinesMatch("half", "||4+"));
		assertDoesNotThrow(() -> recorded(">>skip\n").assertLinesMatch("half", ">>skip"));
		assertThrows(AssertionFailedError.class,
				() -> recorded("first\nother\nlast\n").assertLinesMatch("half", "first", ">>skip", "last"));
	}

	/**
	 * A line between two pairs of bars is a regular expression, which must match
	 * the whole actual line.
	 */
	@Test
	void aLineBetweenBarsIsARegularExpression() {
		assertDoesNotThrow(() -> recorded("42\n").assertLinesMatch("regex", "||\\d+||"));
		assertThrows(AssertionFailedError.class, () -> recorded("4a\n").assertLinesMatch("regex", "||\\d+||"));
		assertThrows(AssertionFailedError.class, () -> recorded("||42||\n").assertLinesMatch("regex", "||\\d+||"));
	}

	/**
	 * A backslash in front of the bars or of the arrows makes the rest of the line
	 * literal text.
	 */
	@Test
	void aBackslashMakesTheSpecialFormsLiteral() {
		assertDoesNotThrow(() -> recorded("||\\d+||\n").assertLinesMatch("escaped", "\\||\\d+||"));
		assertThrows(AssertionFailedError.class, () -> recorded("42\n").assertLinesMatch("escaped", "\\||\\d+||"));
		assertDoesNotThrow(() -> recorded(">>skip>>\n").assertLinesMatch("escaped", "\\>>skip>>"));
		assertThrows(AssertionFailedError.class,
				() -> recorded("a\nb\n").assertLinesMatch("escaped", "a", "\\>>>>", "b"));
	}

	/**
	 * Arrows skip actual lines: four arrows skip any number, and a number between
	 * arrows skips exactly that many.
	 */
	@Test
	void arrowsSkipActualLines() {
		OutputTester tester = recorded("first\none\ntwo\nlast\n");

		assertDoesNotThrow(() -> tester.assertLinesMatch("skip", "first", ">>>>", "last"));
		assertDoesNotThrow(() -> tester.assertLinesMatch("skip", "first", ">> 2 >>", "last"));
		assertThrows(AssertionFailedError.class, () -> tester.assertLinesMatch("skip", "first", ">> 1 >>", "last"));
	}

	/** One expected string may hold several lines, as a text block does. */
	@Test
	void oneExpectedStringMayHoldSeveralLines() {
		OutputTester tester = recorded("a\nb\nc\n");

		assertDoesNotThrow(() -> tester.assertLinesMatch("block", "a\nb", "c"));
	}

	/**
	 * The options decide whether the last empty line has to be expected too. A text
	 * ending in an empty line expects it, since an empty string holds no line.
	 */
	@Test
	void theOptionsDecideAboutTheLastEmptyLine() {
		OutputTester tester = recorded("a\n");

		assertDoesNotThrow(() -> tester.assertLinesMatch("default", "a"));
		assertDoesNotThrow(() -> tester.assertLinesMatch("keep", KEEP_LAST_EMPTY, "a\n\n"));
		assertThrows(AssertionFailedError.class, () -> tester.assertLinesMatch("keep", KEEP_LAST_EMPTY, "a"));
	}

	/**
	 * A failing literal line is shown in the failure as the test wrote it, between
	 * backticks, without the internal pattern, and the expected value is the
	 * expected lines as written, while the actual value stays as JUnit joined it.
	 */
	@Test
	void aFailingLiteralLineIsShownAsWritten() {
		AssertionFailedError failure = assertThrows(AssertionFailedError.class,
				() -> recorded("a\nwrong\n").assertLinesMatch("custom message", "a", "right"));

		assertThat(failure.getMessage()).contains("custom message").contains("`right`").doesNotContain("(?x)")
				.doesNotContain("\\Q");
		assertEquals("a\nright", failure.getExpected().getEphemeralValue());
		assertEquals(String.join(System.lineSeparator(), "a", "wrong"), failure.getActual().getEphemeralValue());
	}

	/**
	 * A failing regular expression is shown without its bars and with the words
	 * that say it is a regular expression.
	 */
	@Test
	void aFailingRegularExpressionIsNamedAsOne() {
		AssertionFailedError failure = assertThrows(AssertionFailedError.class,
				() -> recorded("abc\n").assertLinesMatch("regex", "||[0-9]+||"));

		assertThat(failure.getMessage()).contains(localized("output_tester.line_matching_regex_mismatch") + " `[0-9]+`")
				.doesNotContain("||").doesNotContain("(?x)");
		assertEquals("[0-9]+", failure.getExpected().getEphemeralValue());
	}

	/**
	 * A failing escaped line is shown without its backslash, still between
	 * backticks.
	 */
	@Test
	void aFailingEscapedLineIsShownWithoutTheBackslash() {
		AssertionFailedError failure = assertThrows(AssertionFailedError.class,
				() -> recorded("abc\n").assertLinesMatch("escaped", "\\||x||"));

		assertThat(failure.getMessage()).contains("`||x||`").doesNotContain("\\||").doesNotContain("(?x)");
		assertEquals("||x||", failure.getExpected().getEphemeralValue());
	}

	/**
	 * The failing line is found again from its number even past the ninth line,
	 * where the number written into the pattern is hexadecimal.
	 */
	@Test
	void aFailureAfterTheNinthLineNamesTheRightLine() {
		String actual = "0\n1\n2\n3\n4\n5\n6\n7\n8\n9\nten\n";
		String[] expected = { "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "TEN" };

		AssertionFailedError failure = assertThrows(AssertionFailedError.class,
				() -> recorded(actual).assertLinesMatch("hex", expected));

		assertThat(failure.getMessage()).contains("`TEN`").doesNotContain("(?x)");
	}

	/**
	 * A failure that does not name a single expected line, such as too few actual
	 * lines, is passed on as JUnit reported it.
	 */
	@Test
	void aFailureWithoutAnExpectedLineIsPassedOn() {
		AssertionFailedError failure = assertThrows(AssertionFailedError.class,
				() -> recorded("a\n").assertLinesMatch("count", "a", "b", "c"));

		AssertionFailedError direct = assertThrows(AssertionFailedError.class,
				() -> Assertions.assertLinesMatch(List.of("a", "b", "c"), List.of("a"), "count"));
		assertEquals(direct.getMessage(), failure.getMessage());
		assertEquals(direct.getActual().getEphemeralValue(), failure.getActual().getEphemeralValue());
	}

	/** The option is found in an array that holds it and not in an empty one. */
	@Test
	void theOptionIsFoundOnlyInAnArrayThatHoldsIt() {
		assertTrue(OutputTestOptions.DONT_IGNORE_LAST_EMPTY_LINE.isIn(KEEP_LAST_EMPTY));
		assertFalse(OutputTestOptions.DONT_IGNORE_LAST_EMPTY_LINE.isIn(OutputTestOptions.NONE));
		assertEquals(0, OutputTestOptions.NONE.length);
	}

	/**
	 * Spaces and number signs in a regular expression are matched as written.
	 */
	@Test
	void aRegularExpressionKeepsItsSpacesAndNumberSigns() {
		assertDoesNotThrow(() -> recorded("a b\n").assertLinesMatch("space", "||a b||"));
		assertThrows(AssertionFailedError.class, () -> recorded("ab\n").assertLinesMatch("space", "||a b||"));
		assertDoesNotThrow(() -> recorded("a#b\n").assertLinesMatch("sign", "||a#b||"));
		assertThrows(AssertionFailedError.class, () -> recorded("a\n").assertLinesMatch("sign", "||a#b||"));
		assertDoesNotThrow(() -> recorded("a#1\n").assertLinesMatch("end", "||a#\\d||"));
	}

	/**
	 * A failing expected line with a dollar sign and a backslash is shown as it was
	 * written, both as literal text and as a regular expression.
	 */
	@Test
	void aFailingLineWithSpecialCharactersIsShownAsWritten() {
		AssertionFailedError literal = assertThrows(AssertionFailedError.class,
				() -> recorded("abc\n").assertLinesMatch("literal", "$1 C:\\temp $x"));
		AssertionFailedError pattern = assertThrows(AssertionFailedError.class,
				() -> recorded("abc\n").assertLinesMatch("regex", "||\\d+ $||"));

		assertThat(literal.getMessage()).contains("`$1 C:\\temp $x`").doesNotContain("(?");
		assertThat(pattern.getMessage()).contains("`\\d+ $`").doesNotContain("(?");
	}
}
