package de.tum.cit.ase.ares.api.io;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

/**
 * Checks the stand-in for the standard input, which hands out the lines a test
 * provided one at a time, each followed by a line feed, and the list of
 * provided lines behind it.
 */
class TestInStreamTest {

	/**
	 * Builds a stream over the given lines.
	 *
	 * @param lines the lines the code under test may read
	 * @return the stream
	 */
	private static TestInStream streamOf(String... lines) {
		InputTester inputTester = new InputTester();
		inputTester.addLinesToInput(lines);
		return new TestInStream(inputTester);
	}

	/**
	 * Single bytes come out line by line, each line ended by a line feed, and
	 * nothing is waiting before the first read or after a whole line.
	 */
	@Test
	void singleBytesComeOutLineByLine() throws IOException {
		TestInStream stream = streamOf("ab", "c");

		assertEquals(0, stream.available());
		assertEquals('a', stream.read());
		assertEquals(2, stream.available());
		assertEquals('b', stream.read());
		assertEquals('\n', stream.read());
		assertEquals(0, stream.available());
		assertEquals('c', stream.read());
		assertEquals('\n', stream.read());
	}

	/** A read into an array takes at most the rest of the current line. */
	@Test
	void anArrayReadTakesAtMostTheCurrentLine() throws IOException {
		TestInStream stream = streamOf("abc", "d");
		byte[] buffer = new byte[10];

		assertEquals(2, stream.read(buffer, 1, 2));
		assertArrayEquals(new byte[] { 0, 'a', 'b' }, Arrays.copyOf(buffer, 3));
		assertEquals(2, stream.available());
		assertEquals(2, stream.read(buffer, 0, 10));
		assertEquals('c', buffer[0]);
		assertEquals('\n', buffer[1]);
		assertEquals(0, stream.available());
		assertEquals(2, stream.read(buffer, 0, 10));
		assertEquals('d', buffer[0]);
	}

	/** Text beyond plain letters is handed out as UTF-8. */
	@Test
	void textIsHandedOutAsUtf8() throws IOException {
		TestInStream stream = streamOf("\u00e4");

		byte[] buffer = new byte[8];
		int count = stream.read(buffer, 0, buffer.length);

		assertArrayEquals("\u00e4\n".getBytes(StandardCharsets.UTF_8), Arrays.copyOf(buffer, count));
	}

	/**
	 * Resetting drops the rest of a line that was partly read, so the next read
	 * starts the next line.
	 */
	@Test
	void resettingDropsThePartlyReadLine() throws IOException {
		TestInStream stream = streamOf("abc", "d");
		stream.read();

		stream.resetInternalState();

		assertEquals(0, stream.available());
		assertEquals('d', stream.read());
	}

	/**
	 * Reading without any provided line is refused with the message that no input
	 * was expected.
	 */
	@Test
	void readingWithoutProvidedLinesIsRefused() {
		TestInStream stream = streamOf();

		IllegalStateException refused = assertThrows(IllegalStateException.class, stream::read);

		assertEquals(localized("input_tester.no_input_expected"), refused.getMessage());
	}

	/**
	 * Reading past the last provided line is refused with a message that names that
	 * last line and its number.
	 */
	@Test
	void readingPastTheLastLineIsRefused() throws IOException {
		TestInStream stream = streamOf("x", "y");
		stream.read(new byte[8], 0, 8);
		stream.read(new byte[8], 0, 8);

		IllegalStateException refused = assertThrows(IllegalStateException.class, stream::read);

		assertEquals(localized("input_tester.no_more_input_expected", localized("abstract_line.numbered_line", 2, "y")),
				refused.getMessage());
	}

	/** The stream needs a source of lines. */
	@Test
	void aSourceOfLinesIsRequired() {
		assertThrows(NullPointerException.class, () -> new TestInStream(null));
	}

	/**
	 * Provided lines are numbered from 1 and handed out in order, and resetting
	 * forgets them and starts the numbering over.
	 */
	@Test
	void providedLinesAreNumberedAndCanBeForgotten() {
		InputTester inputTester = new InputTester();
		inputTester.addLinesToInput("first", "second");

		assertTrue(inputTester.hasNextLine());
		Line first = inputTester.getNextLine();
		assertEquals("first", first.text());
		assertEquals(1, first.lineNumber());
		assertEquals(first, inputTester.getCurrentLine());
		assertEquals(2, inputTester.getNextLine().lineNumber());
		assertFalse(inputTester.hasNextLine());

		inputTester.resetInput();

		assertFalse(inputTester.hasNextLine());
		inputTester.addLinesToInput("again");
		Line again = inputTester.getNextLine();
		assertEquals("again", again.text());
		assertEquals(1, again.lineNumber());
	}

	/** A provided line must not hold a line break. */
	@Test
	void aProvidedLineMustNotHoldALineBreak() {
		InputTester inputTester = new InputTester();

		assertThrows(IllegalArgumentException.class, () -> inputTester.addLinesToInput("a\nb"));
		assertFalse(inputTester.hasNextLine());
	}
}
