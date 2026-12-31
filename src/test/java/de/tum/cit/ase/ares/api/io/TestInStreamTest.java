package de.tum.cit.ase.ares.api.io;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Scanner;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.testutilities.CollectingStream;
import de.tum.cit.ase.ares.testutilities.ForwardingStream;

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
	 * Single bytes come out line by line, each line ended by a line feed, and the
	 * next line is waiting before the first read and after a whole line.
	 */
	@Test
	void singleBytesComeOutLineByLine() throws IOException {
		TestInStream stream = streamOf("ab", "c");

		assertEquals(3, stream.available());
		assertEquals('a', stream.read());
		assertEquals(2, stream.available());
		assertEquals('b', stream.read());
		assertEquals('\n', stream.read());
		assertEquals(2, stream.available());
		assertEquals('c', stream.read());
		assertEquals('\n', stream.read());
		assertEquals(0, stream.available());
	}

	/** Reading single bytes while some are waiting reads every line. */
	@Test
	void readingWhileBytesAreWaitingReadsEveryLine() throws IOException {
		TestInStream stream = streamOf("ab", "", "c");
		StringBuilder read = new StringBuilder();

		while (stream.available() > 0) {
			read.append((char) stream.read());
		}

		assertEquals("ab\n\nc\n", read.toString());
	}

	/** Reading lines while the reader is ready reads every line, then stops. */
	@Test
	void readingWhileTheReaderIsReadyReadsEveryLine() throws IOException {
		BufferedReader reader = new BufferedReader(
				new InputStreamReader(streamOf("one", "", "\u00e4", "last"), StandardCharsets.UTF_8));
		List<String> read = new ArrayList<>();

		while (reader.ready()) {
			read.add(reader.readLine());
		}

		assertEquals(List.of("one", "", "\u00e4", "last"), read);
	}

	/**
	 * Readers created one after the other over the same stream each get their own
	 * line, so none reads ahead what belongs to the next.
	 */
	@Test
	void readersCreatedOneAfterTheOtherEachGetTheirOwnLine() throws IOException {
		TestInStream stream = streamOf("one", "two", "three", "four");

		assertEquals("one", new Scanner(stream, StandardCharsets.UTF_8).nextLine());
		assertEquals("two", new Scanner(stream, StandardCharsets.UTF_8).nextLine());
		assertEquals("three", new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).readLine());
		assertEquals(5, stream.available());
		assertEquals("four", new Scanner(stream, StandardCharsets.UTF_8).nextLine());
		assertEquals(0, stream.available());
	}

	/**
	 * Readers created one after the other that each put a buffer of their own
	 * around the stream still get their own line each.
	 */
	@Test
	void readersWithABufferOfTheirOwnEachGetTheirOwnLine() throws IOException {
		TestInStream stream = streamOf("one", "two", "three");

		assertEquals("one", new Scanner(new BufferedInputStream(stream), StandardCharsets.UTF_8).nextLine());
		assertEquals("two",
				new BufferedReader(new InputStreamReader(new BufferedInputStream(stream), StandardCharsets.UTF_8))
						.readLine());
		assertEquals(6, stream.available());
	}

	/**
	 * Scanners created one after the other over a stream that only passes on what
	 * it is asked, as student code may write one, still get their own line each.
	 */
	@Test
	void readersOverAForwardingStreamEachGetTheirOwnLine() throws IOException {
		TestInStream stream = streamOf("one", "two", "three");
		ForwardingStream forwarding = new ForwardingStream(new ForwardingStream(stream));

		assertEquals("one", new Scanner(forwarding, StandardCharsets.UTF_8).nextLine());
		assertEquals("two", new Scanner(new BufferedInputStream(forwarding), StandardCharsets.UTF_8).nextLine());
		assertEquals(6, forwarding.available());
	}

	/**
	 * A reader over a forwarding stream that is asked whether it is ready says so
	 * while a line is left.
	 */
	@Test
	void aReaderOverAForwardingStreamIsReadyWhileALineIsLeft() throws IOException {
		BufferedReader reader = new BufferedReader(
				new InputStreamReader(new ForwardingStream(streamOf("one", "two")), StandardCharsets.UTF_8));
		StringBuilder lines = new StringBuilder();

		while (reader.ready()) {
			lines.append(reader.readLine()).append('/');
		}

		assertEquals("one/two/", lines.toString());
	}

	/**
	 * A stream that asks by itself what waits learns about every line, although a
	 * scanner is filling its buffer from it.
	 */
	@Test
	void aStreamThatReadsWhileBytesAreWaitingGetsEveryLine() throws IOException {
		TestInStream stream = streamOf("one", "two");

		Scanner scanner = new Scanner(new CollectingStream(stream), StandardCharsets.UTF_8);

		assertEquals("one", scanner.nextLine());
		assertEquals(0, stream.available());
		assertEquals("two", scanner.nextLine());
	}

	/**
	 * Reading as many bytes as wait works for every line, the last one included.
	 */
	@Test
	void readingExactlyWhatIsWaitingWorksForTheLastLineToo() throws IOException {
		TestInStream stream = streamOf("one", "two");

		assertEquals("one\n", new String(stream.readNBytes(stream.available()), StandardCharsets.UTF_8));
		assertEquals("two\n", new String(stream.readNBytes(stream.available()), StandardCharsets.UTF_8));
	}

	/**
	 * Reading nothing gives nothing and uses no line up, but still refuses a range
	 * outside the array.
	 */
	@Test
	void readingNothingUsesNoLineUp() throws IOException {
		TestInStream stream = streamOf("one");

		assertEquals(0, stream.read(new byte[4], 4, 0));
		assertThrows(IndexOutOfBoundsException.class, () -> stream.read(new byte[4], 5, 0));
		assertEquals(4, stream.available());
	}

	/** Reading arrays or single characters while some wait reads every line. */
	@Test
	void readingArraysOrCharactersWhileSomeWaitReadsEveryLine() throws IOException {
		TestInStream stream = streamOf("a", "b");
		StringBuilder read = new StringBuilder();
		byte[] buffer = new byte[16];
		while (stream.available() > 0) {
			read.append(new String(buffer, 0, stream.read(buffer), StandardCharsets.UTF_8));
		}
		InputStreamReader reader = new InputStreamReader(streamOf("c", "d"), StandardCharsets.UTF_8);
		while (reader.ready()) {
			read.append((char) reader.read());
		}

		assertEquals("a\nb\nc\nd\n", read.toString());
	}

	/**
	 * Asking what is waiting uses no line up, so the refusal past the last line
	 * still names the last line read.
	 */
	@Test
	void askingWhatIsWaitingUsesNoLineUp() throws IOException {
		InputTester inputTester = new InputTester();
		TestInStream stream = new TestInStream(inputTester);
		assertEquals(0, stream.available());
		inputTester.addLinesToInput("x");

		assertEquals(2, stream.available());
		assertEquals(2, stream.available());

		assertTrue(inputTester.hasNextLine());
		assertEquals('x', stream.read());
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
		assertEquals(2, stream.available());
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

		assertEquals(2, stream.available());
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
