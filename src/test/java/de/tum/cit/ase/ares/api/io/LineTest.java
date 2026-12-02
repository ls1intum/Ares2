package de.tum.cit.ase.ares.api.io;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Checks the line of console text: the fixed line made from a string, the line
 * that grows while a test prints, their numbering, comparison and text form.
 */
class LineTest {

	/**
	 * A fixed line keeps its text, is complete, and has no number until one is
	 * given, which its text form then shows.
	 */
	@Test
	void aFixedLineIsCompleteAndNumberedOnRequest() {
		AbstractLine line = Line.of("abc");

		assertEquals("abc", line.text());
		assertTrue(line.isComplete());
		assertEquals(-1, line.lineNumber());
		assertEquals(localized("abstract_line.plain_line", "abc"), line.toString());

		line.setLineNumber(3);

		assertEquals(3, line.lineNumber());
		assertEquals(localized("abstract_line.numbered_line", 3, "abc"), line.toString());
	}

	/**
	 * A line number starts at 1, so zero and negative numbers are refused, and a
	 * number cannot be changed once given.
	 */
	@Test
	void aLineNumberIsPositiveAndGivenOnce() {
		AbstractLine line = Line.of("x");

		assertThrows(IllegalArgumentException.class, () -> line.setLineNumber(0));
		assertThrows(IllegalArgumentException.class, () -> line.setLineNumber(-1));
		assertEquals(-1, line.lineNumber());
		assertDoesNotThrow(() -> line.setLineNumber(1));
		assertThrows(IllegalStateException.class, () -> line.setLineNumber(2));
		assertEquals(1, line.lineNumber());
	}

	/** A fixed line needs a text without any line break. */
	@Test
	void aFixedLineRefusesLineBreaksAndNull() {
		assertThrows(NullPointerException.class, () -> Line.of(null));
		assertThrows(IllegalArgumentException.class, () -> Line.of("a\nb"));
		assertThrows(IllegalArgumentException.class, () -> Line.of("a\rb"));
		assertThrows(IllegalArgumentException.class, () -> Line.of("ab\n"));
	}

	/**
	 * Two lines are equal when their texts are, whatever kind of line and number
	 * they have, and never equal to a plain string.
	 */
	@Test
	void linesAreEqualByTextOnly() {
		AbstractLine fixed = Line.of("same");
		fixed.setLineNumber(4);
		DynamicLine growing = new DynamicLine("same");
		growing.complete();

		assertEquals(fixed, growing);
		assertEquals(growing, fixed);
		assertEquals(fixed.hashCode(), growing.hashCode());
		assertEquals("same".hashCode(), fixed.hashCode());
		assertNotEquals(fixed, Line.of("other"));
		assertNotEquals(fixed, "same");
	}

	/** A line compares its text with any character sequence. */
	@Test
	void aLineComparesItsTextWithACharacterSequence() {
		Line line = Line.of("abc");

		assertTrue(line.contentEquals("abc"));
		assertTrue(line.contentEquals(new StringBuilder("abc")));
		assertFalse(line.contentEquals("abd"));
	}

	/**
	 * A text is cut into lines at every kind of line end, a final line end leaves
	 * an empty last line, and the result cannot be changed.
	 */
	@Test
	void aTextIsCutAtEveryKindOfLineEnd() {
		List<AbstractLine> lines = Line.linesOf("a\r\nb\nc\rd\n");

		assertEquals(List.of("a", "b", "c", "d", ""), lines.stream().map(Line::text).toList());
		assertThrows(UnsupportedOperationException.class, () -> lines.add(Line.of("e")));
		assertEquals("a, b", Line.joinLinesToString(List.of(Line.of("a"), Line.of("b")), ", "));
	}

	/**
	 * A growing line collects appended text, is incomplete until completed, and
	 * keeps its text afterwards.
	 */
	@Test
	void aGrowingLineCollectsTextUntilCompleted() {
		DynamicLine line = new DynamicLine();

		assertEquals("", line.text());
		assertFalse(line.isComplete());
		line.append("ab");
		line.append("c");
		assertEquals("abc", line.text());
		assertFalse(line.isComplete());

		line.complete();

		assertTrue(line.isComplete());
		assertEquals("abc", line.text());
	}

	/** A growing line may start with text. */
	@Test
	void aGrowingLineMayStartWithText() {
		DynamicLine line = new DynamicLine("start");
		line.append("ed");

		assertEquals("started", line.text());
	}

	/**
	 * A completed line refuses more text and a second completion, and a line break
	 * is refused without changing the text.
	 */
	@Test
	void aGrowingLineGuardsItsText() {
		DynamicLine line = new DynamicLine("a");

		assertThrows(IllegalArgumentException.class, () -> line.append("b\nc"));
		assertThrows(IllegalArgumentException.class, () -> line.append("\r"));
		assertEquals("a", line.text());
		line.complete();
		assertThrows(IllegalStateException.class, () -> line.append("b"));
		assertThrows(IllegalStateException.class, line::complete);
		assertEquals("a", line.text());
		assertThrows(IllegalArgumentException.class, () -> new DynamicLine("x\ny"));
	}
}
