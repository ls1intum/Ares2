package de.tum.cit.ase.ares.api.io;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.testutilities.ThreadAllocations;

/**
 * Checks the stream that records what a test prints: its output limit, its
 * mirror, and how it hands the text on to the recorder.
 */
class TestOutStreamTest {

	/**
	 * Output up to the limit is taken, and the first character beyond it is refused
	 * with the Ares error template.
	 */
	@Test
	void refusesOutputBeyondTheLimit() {
		TestOutStream stream = new TestOutStream(output -> {
		}, null, 3);
		assertDoesNotThrow(() -> stream.write(new byte[] { 'a', 'b', 'c' }));
		SecurityException refused = assertThrows(SecurityException.class, () -> stream.write('d'));
		assertEquals(localized("output_tester.output_maxExceeded", 4L), refused.getMessage());
	}

	/**
	 * The limit counts across every way of writing, and a slice counts only its own
	 * length.
	 */
	@Test
	void theLimitCountsAcrossEveryWayOfWriting() throws IOException {
		TestOutStream stream = new TestOutStream(output -> {
		}, null, 4);
		stream.write('a');
		stream.write(new byte[] { 'b' });
		stream.write(new byte[] { 'x', 'c', 'd', 'x' }, 1, 2);

		SecurityException refused = assertThrows(SecurityException.class,
				() -> stream.write(new byte[] { 'e', 'f' }, 0, 1));
		assertEquals(localized("output_tester.output_maxExceeded", 5L), refused.getMessage());
	}

	/**
	 * A flush hands what was written since the last flush to the recorder, decoded
	 * as UTF-8, and only that.
	 */
	@Test
	void aFlushHandsOnOnlyWhatCameSinceTheLastOne() throws IOException {
		List<String> received = new ArrayList<>();
		TestOutStream stream = new TestOutStream(output -> received.add(output.toString()), null, 100);

		stream.write("\u00e4b".getBytes(StandardCharsets.UTF_8));
		stream.flush();
		stream.write(new byte[] { 'x', 'c', 'x' }, 1, 1);
		stream.write('d');
		stream.flush();

		assertEquals(List.of("\u00e4b", "cd"), received);
	}

	/**
	 * Every way of writing also reaches the mirror, and closing the stream only
	 * flushes the mirror, which is the console of the whole test run.
	 */
	@Test
	void everyWriteReachesTheMirrorAndClosingOnlyFlushesIt() throws IOException {
		ClosingRecorder mirror = new ClosingRecorder();
		TestOutStream stream = new TestOutStream(output -> {
		}, mirror, 100);

		stream.write('a');
		stream.write(new byte[] { 'b' });
		stream.write(new byte[] { 'x', 'c', 'x' }, 1, 1);
		stream.close();

		assertArrayEquals(new byte[] { 'a', 'b', 'c' }, mirror.toByteArray());
		assertTrue(mirror.flushed);
		assertFalse(mirror.closed);
	}

	/** After closing, every way of writing is refused. */
	@Test
	void writingAfterClosingIsRefused() throws IOException {
		TestOutStream stream = new TestOutStream(output -> {
		}, null, 100);
		stream.close();

		IOException single = assertThrows(IOException.class, () -> stream.write('a'));
		assertEquals(localized("output_tester.output_closed"), single.getMessage());
		assertThrows(IOException.class, () -> stream.write(new byte[] { 'a' }));
		assertThrows(IOException.class, () -> stream.write(new byte[] { 'a' }, 0, 1));
		assertThrows(IOException.class, () -> stream.write(new byte[] { 'a' }, 1, 5));
	}

	/**
	 * Bytes that are not UTF-8 are refused on the flush with a message that shows
	 * them as they decode.
	 */
	@Test
	void bytesThatAreNotUtf8AreRefused() throws IOException {
		byte[] invalid = { 'a', (byte) 0xFF };
		TestOutStream stream = new TestOutStream(output -> {
		}, null, 100);
		stream.write(invalid);

		IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, stream::flush);

		assertEquals(localized("output_tester.output_is_invalid_utf8", new String(invalid, StandardCharsets.UTF_8)),
				refused.getMessage());
		assertInstanceOf(CharacterCodingException.class, refused.getCause());
	}

	/**
	 * Resetting drops what was written but not flushed, and starts counting towards
	 * the limit again.
	 */
	@Test
	void resettingDropsUnflushedBytesAndTheCount() throws IOException {
		List<String> received = new ArrayList<>();
		TestOutStream stream = new TestOutStream(output -> received.add(output.toString()), null, 2);
		stream.write(new byte[] { 'a', 'b' });

		stream.resetInternalState();
		stream.write(new byte[] { 'c', 'd' });
		stream.flush();

		assertEquals(List.of("cd"), received);
	}

	/**
	 * Text with umlauts and Chinese characters exactly as long as the limit is
	 * taken, although it needs more bytes than characters, and one more character
	 * is refused.
	 */
	@Test
	void textOfMultiByteCharactersExactlyAtTheLimitIsTaken() {
		String text = "\u00e4\u00f6\u00fc\u65e5\u672c\u8a9e";
		TestOutStream stream = new TestOutStream(output -> {
		}, null, text.length());

		assertDoesNotThrow(() -> stream.write(text.getBytes(StandardCharsets.UTF_8)));
		SecurityException refused = assertThrows(SecurityException.class, () -> stream.write('x'));
		assertEquals(localized("output_tester.output_maxExceeded", 7L), refused.getMessage());
	}

	/**
	 * A character of four bytes split over two writes counts only once it is
	 * complete, and then as much as the same text in a Java string: two.
	 */
	@Test
	void aCharacterSplitOverTwoWritesCountsOnceWhenComplete() {
		byte[] emoji = "\ud83d\ude00".getBytes(StandardCharsets.UTF_8);
		TestOutStream stream = new TestOutStream(output -> {
		}, null, 2);

		assertDoesNotThrow(() -> stream.write(emoji, 0, 2));
		assertDoesNotThrow(() -> stream.write(emoji, 2, 2));
		SecurityException refused = assertThrows(SecurityException.class, () -> stream.write('x'));
		assertEquals(localized("output_tester.output_maxExceeded", 3L), refused.getMessage());
	}

	/**
	 * A character written one byte at a time is counted when its last byte arrives,
	 * so the write that completes it is the one refused.
	 */
	@Test
	void theWriteThatCompletesACharacterIsTheOneRefused() throws IOException {
		byte[] cjk = "\u65e5".getBytes(StandardCharsets.UTF_8);
		TestOutStream stream = new TestOutStream(output -> {
		}, null, 1);
		stream.write('a');
		stream.write(cjk[0]);
		stream.write(cjk[1]);

		SecurityException refused = assertThrows(SecurityException.class, () -> stream.write(cjk[2]));
		assertEquals(localized("output_tester.output_maxExceeded", 2L), refused.getMessage());
	}

	/**
	 * A flush keeps the bytes of a character that is not complete yet, so the
	 * character still counts when its last byte follows and the next flush hands it
	 * on whole.
	 */
	@Test
	void aFlushKeepsThePartOfACharacterThatIsStillOpen() throws IOException {
		byte[] cjk = "\u65e5".getBytes(StandardCharsets.UTF_8);
		List<String> received = new ArrayList<>();
		TestOutStream stream = new TestOutStream(output -> received.add(output.toString()), null, 1);
		stream.write(cjk, 0, 1);
		assertDoesNotThrow(stream::flush);

		assertDoesNotThrow(() -> stream.write(cjk, 1, 2));
		stream.flush();
		assertEquals(List.of("\u65e5"), received);
		SecurityException refused = assertThrows(SecurityException.class, () -> stream.write('x'));
		assertEquals(localized("output_tester.output_maxExceeded", 2L), refused.getMessage());
	}

	/**
	 * Text split at any byte over two flushed writes arrives once and whole, also
	 * inside an umlaut or an emoji.
	 */
	@Test
	void textSplitAtAnyByteOverTwoFlushedWritesArrivesOnce() throws IOException {
		String text = "a\u00e4\ud83d\ude00b";
		byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
		for (int split = 0; split <= bytes.length; split++) {
			StringBuilder received = new StringBuilder();
			TestOutStream stream = new TestOutStream(received::append, null, 100);

			stream.write(bytes, 0, split);
			stream.flush();
			stream.write(bytes, split, bytes.length - split);
			stream.flush();
			stream.finish();

			assertEquals(text, received.toString(), "split at byte " + split);
		}
	}

	/**
	 * A character still unfinished at the end of the test is refused like other
	 * bytes that are not UTF-8.
	 */
	@Test
	void aCharacterStillOpenAtTheEndIsRefused() throws IOException {
		byte[] half = { (byte) 0xC3 };
		TestOutStream stream = new TestOutStream(output -> {
		}, null, 100);
		stream.write(half);
		stream.flush();

		IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, stream::finish);

		assertEquals(localized("output_tester.output_is_invalid_utf8", new String(half, StandardCharsets.UTF_8)),
				refused.getMessage());
	}

	/**
	 * A continued character that turns out not to be UTF-8 is refused on the flush.
	 */
	@Test
	void anOpenCharacterContinuedWronglyIsRefused() throws IOException {
		TestOutStream stream = new TestOutStream(output -> {
		}, null, 100);
		stream.write(0xC3);
		stream.flush();
		stream.write('a');

		assertThrows(IllegalArgumentException.class, stream::flush);
	}

	/**
	 * Bytes that are not UTF-8 count one character each, so a stream of them still
	 * reaches the limit.
	 */
	@Test
	void bytesThatAreNotUtf8CountOneCharacterEach() {
		TestOutStream stream = new TestOutStream(output -> {
		}, null, 3);

		assertDoesNotThrow(() -> stream.write(new byte[] { (byte) 0xFF, (byte) 0xC3, 'a' }));
		SecurityException refused = assertThrows(SecurityException.class, () -> stream.write((byte) 0x80));
		assertEquals(localized("output_tester.output_maxExceeded", 4L), refused.getMessage());
	}

	/**
	 * An invalid run of several bytes after a valid umlaut counts one character per
	 * invalid byte and one for the umlaut.
	 */
	@Test
	void anInvalidRunOfSeveralBytesCountsEachByte() {
		byte[] umlautThenInvalidRun = { (byte) 0xC3, (byte) 0xA4, (byte) 0xED, (byte) 0xA0, (byte) 0x80 };
		TestOutStream stream = new TestOutStream(output -> {
		}, null, 4);

		assertDoesNotThrow(() -> stream.write(umlautThenInvalidRun));
		SecurityException refused = assertThrows(SecurityException.class, () -> stream.write('x'));
		assertEquals(localized("output_tester.output_maxExceeded", 5L), refused.getMessage());
	}

	/**
	 * Resetting also forgets the start of a character that was never finished, so
	 * the next character counts on its own.
	 */
	@Test
	void resettingForgetsAnUnfinishedCharacter() throws IOException {
		byte[] cjk = "\u65e5".getBytes(StandardCharsets.UTF_8);
		TestOutStream stream = new TestOutStream(output -> {
		}, null, 1);
		stream.write(cjk, 0, 2);

		stream.resetInternalState();

		assertDoesNotThrow(() -> stream.write('a'));
		assertThrows(SecurityException.class, () -> stream.write('b'));
	}

	/**
	 * Both array writes hand the mirror a private copy of the requested slice, not
	 * the caller's array, and that copy holds the bytes that were counted and kept.
	 * A thread changing the caller's array during a write therefore cannot make the
	 * stream keep or mirror bytes it never counted.
	 */
	@Test
	void arrayWritesWorkOnAPrivateCopy() throws IOException {
		List<byte[]> mirrored = new ArrayList<>();
		List<String> received = new ArrayList<>();
		ByteArrayOutputStream mirror = new ByteArrayOutputStream() {

			/** Remembers the array the stream handed over, then records it. */
			@Override
			public void write(byte[] bytes, int offset, int length) {
				mirrored.add(bytes);
				super.write(bytes, offset, length);
			}
		};
		TestOutStream stream = new TestOutStream(output -> received.add(output.toString()), mirror, 2);
		byte[] whole = { (byte) 0xE6, (byte) 0x97, (byte) 0xA5 };
		byte[] slice = { 'x', 'b', 'x' };

		stream.write(whole);
		stream.write(slice, 1, 1);
		whole[0] = 'a';
		slice[1] = 'y';
		stream.flush();

		assertEquals(2, mirrored.size());
		assertNotSame(whole, mirrored.get(0));
		assertNotSame(slice, mirrored.get(1));
		assertArrayEquals(new byte[] { (byte) 0xE6, (byte) 0x97, (byte) 0xA5 }, mirrored.get(0));
		assertArrayEquals(new byte[] { 'b' }, mirrored.get(1));
		assertEquals(List.of("\u65e5b"), received);
		assertArrayEquals(new byte[] { (byte) 0xE6, (byte) 0x97, (byte) 0xA5, 'b' }, mirror.toByteArray());
	}

	/**
	 * A write past the limit is refused before the stream copies it: the refusal
	 * allocates far less than the write's own size, names the exact total and
	 * mirrors nothing. That holds far beyond the limit and for a write with fewer
	 * than four bytes per character over it.
	 *
	 * @param limit the stream's limit.
	 */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(longs = { 1, 5 * 1024 * 1024 })
	void aWriteThatCannotFitIsRefusedBeforeItIsCopied(long limit) {
		ByteArrayOutputStream mirror = new ByteArrayOutputStream();
		TestOutStream stream = new TestOutStream(output -> {
		}, mirror, limit);
		byte[] huge = new byte[16 * 1024 * 1024];
		Arrays.fill(huge, (byte) 'a');
		TestOutStream warmUp = new TestOutStream(output -> {
		}, null, 1);
		assertThrows(SecurityException.class, () -> warmUp.write(huge, 0, 8));
		SecurityException[] refused = new SecurityException[1];

		long allocated = ThreadAllocations
				.allocatedWhile(() -> refused[0] = assertThrows(SecurityException.class, () -> stream.write(huge)));

		assertEquals(localized("output_tester.output_maxExceeded", (long) huge.length), refused[0].getMessage());
		assertTrue(allocated < huge.length / 16, "the refusal allocated " + allocated + " bytes");
		assertEquals(0, mirror.size());
	}

	/**
	 * A write with more bytes than the limit has left, whose characters still fit,
	 * is counted exactly, kept and mirrored, and the count goes on from there.
	 */
	@Test
	void aWriteWithMoreBytesThanTheLimitLeftIsTakenWhenItsCharactersFit() throws IOException {
		List<String> received = new ArrayList<>();
		ByteArrayOutputStream mirror = new ByteArrayOutputStream();
		TestOutStream stream = new TestOutStream(output -> received.add(output.toString()), mirror, 5);

		stream.write("\u65e5\u65e5".getBytes(StandardCharsets.UTF_8));
		stream.write("abc".getBytes(StandardCharsets.UTF_8));
		stream.flush();

		assertEquals(List.of("\u65e5\u65e5abc"), received);
		assertEquals("\u65e5\u65e5abc", mirror.toString(StandardCharsets.UTF_8));
		SecurityException refused = assertThrows(SecurityException.class, () -> stream.write('x'));
		assertEquals(localized("output_tester.output_maxExceeded", 6L), refused.getMessage());
	}

	/**
	 * A character whose bytes fall into two of the chunks the stream counts in
	 * counts once, and the count goes on from there.
	 */
	@Test
	void aCharacterAcrossTwoCountingChunksCountsOnce() throws IOException {
		List<String> received = new ArrayList<>();
		TestOutStream stream = new TestOutStream(output -> received.add(output.toString()), null, 1024);
		String text = "a".repeat(1023) + "\u65e5";

		stream.write(text.getBytes(StandardCharsets.UTF_8));
		stream.flush();

		assertEquals(List.of(text), received);
		SecurityException refused = assertThrows(SecurityException.class, () -> stream.write('x'));
		assertEquals(localized("output_tester.output_maxExceeded", 1025L), refused.getMessage());
	}

	/**
	 * An open start that the next byte shows to be invalid counts one, and the next
	 * byte then starts a character of its own, as one longer write counts it.
	 */
	@Test
	void anInvalidOpenStartCountsOneAndTheNextByteStartsAnew() throws IOException {
		TestOutStream stream = new TestOutStream(output -> {
		}, null, 3);

		stream.write(new byte[] { (byte) 0xE6 });
		stream.write(new byte[] { (byte) 0xF0, (byte) 0x9F, (byte) 0x98, (byte) 0x80 });

		SecurityException refused = assertThrows(SecurityException.class, () -> stream.write('x'));
		assertEquals(localized("output_tester.output_maxExceeded", 4L), refused.getMessage());
	}

	/** An in-memory mirror that remembers whether it was flushed or closed. */
	private static final class ClosingRecorder extends ByteArrayOutputStream {

		/** Whether the stream was closed. */
		private boolean closed;

		/** Whether the stream was flushed. */
		private boolean flushed;

		/** Remembers that the stream was flushed. */
		@Override
		public void flush() {
			flushed = true;
		}

		/** Remembers that the stream was closed. */
		@Override
		public void close() {
			closed = true;
		}
	}

	/**
	 * A write whose offset or length does not fit its array is refused at once,
	 * also while a character is unfinished, and leaves the count unchanged.
	 */
	@Test
	void aWriteOutsideItsArrayIsRefusedBeforeCounting() {
		byte[] emoji = "\ud83d\ude00".getBytes(StandardCharsets.UTF_8);
		TestOutStream stream = new TestOutStream(output -> {
		}, null, 2);

		assertDoesNotThrow(() -> stream.write(emoji, 0, 2));
		assertThrows(IndexOutOfBoundsException.class, () -> stream.write(emoji, 0, Integer.MAX_VALUE));
		assertThrows(IndexOutOfBoundsException.class, () -> stream.write(emoji, 2, -1));
		assertDoesNotThrow(() -> stream.write(emoji, 2, 2));
		SecurityException refused = assertThrows(SecurityException.class, () -> stream.write('x'));
		assertEquals(localized("output_tester.output_maxExceeded", 3L), refused.getMessage());
	}
}
