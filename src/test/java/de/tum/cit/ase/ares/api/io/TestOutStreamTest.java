package de.tum.cit.ase.ares.api.io;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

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
}
