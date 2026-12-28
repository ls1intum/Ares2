package de.tum.cit.ase.ares.api.io;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.Arrays;
import java.util.Objects;

final class TestOutStream extends OutputStream {

	/** How many characters the decoder hands back at a time while counting. */
	private static final int DECODE_CHUNK = 1024;

	private final LineAcceptor outputAcceptor;
	private final OutputStream mirror;
	private final long maxChars;

	/** The message key for output past the limit, naming the stream. */
	private final String limitMessageKey;
	private final java.util.concurrent.atomic.AtomicLong charCount = new java.util.concurrent.atomic.AtomicLong();

	/**
	 * Turns the written bytes into characters for the output limit, one write at a
	 * time. Guarded by its own lock, as it remembers the start of a character.
	 */
	private final CharsetDecoder counter = StandardCharsets.UTF_8.newDecoder()
			.onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);

	/**
	 * The first bytes of a character whose last byte has not been written yet; at
	 * most three, as UTF-8 needs at most four bytes for one character.
	 */
	private byte[] openCharacter = new byte[0];

	/**
	 * The start of an unfinished character left after the bytes counted last, kept
	 * as {@link #openCharacter} only when that count is added. Guarded by the
	 * counter's lock.
	 */
	private byte[] countedOpenCharacter = new byte[0];
	private volatile boolean closed;

	private final ByteArrayOutputStream currentInput;

	/** Creates the stream for the standard output. */
	TestOutStream(LineAcceptor outputAcceptor, OutputStream mirror, long maxChars) {
		this(outputAcceptor, mirror, maxChars, "output_tester.output_maxExceeded"); //$NON-NLS-1$
	}

	/** Creates the stream whose failure past the limit has the given message. */
	TestOutStream(LineAcceptor outputAcceptor, OutputStream mirror, long maxChars, String limitMessageKey) {
		this.mirror = mirror;
		this.outputAcceptor = outputAcceptor;
		this.currentInput = new ByteArrayOutputStream();
		this.maxChars = maxChars;
		this.limitMessageKey = limitMessageKey;
	}

	/**
	 * Writes one byte, which counts towards the output limit once it completes a
	 * character.
	 */
	@Override
	public void write(int b) throws IOException {
		checkCharCount(new byte[] { (byte) b }, 0, 1);
		currentInput.write(b);
		if (mirror != null) {
			mirror.write(b);
		}
	}

	/** Writes all bytes, counting the characters they complete. */
	@Override
	public void write(byte[] b) throws IOException {
		writeCopy(b, 0, b.length);
	}

	/** Writes a slice of the bytes, counting the characters it completes. */
	@Override
	public void write(byte[] b, int offset, int length) throws IOException {
		writeCopy(b, offset, length);
	}

	/**
	 * Copies the requested bytes once and then counts, keeps and mirrors only that
	 * private copy. Another thread may change the caller's array during the write,
	 * so reading it again after counting could keep bytes that were never counted.
	 * A closed stream is reported first, then a slice outside the array and a write
	 * that cannot fit are refused, both before anything is copied.
	 */
	private void writeCopy(byte[] bytes, int offset, int length) throws IOException {
		if (closed) {
			throw new IOException(localized("output_tester.output_closed")); //$NON-NLS-1$
		}
		Objects.checkFromIndexSize(offset, length, bytes.length);
		refuseWhatCannotFit(bytes, offset, length);
		byte[] copy = Arrays.copyOfRange(bytes, offset, offset + length);
		checkCharCount(copy, 0, length);
		currentInput.write(copy, 0, length);
		if (mirror != null) {
			mirror.write(copy, 0, length);
		}
	}

	/**
	 * Hands the characters written so far on to the recorder. The start of a
	 * character whose last byte is still missing waits for the next flush.
	 *
	 * @throws IllegalArgumentException if the bytes are not valid UTF-8
	 */
	@Override
	public void flush() throws IOException {
		super.flush();
		var bytes = ByteBuffer.wrap(currentInput.toByteArray());
		CharBuffer result = decode(bytes, false);
		if (result.hasRemaining()) {
			outputAcceptor.acceptOutput(result);
		}
		currentInput.reset();
		currentInput.write(bytes.array(), bytes.position(), bytes.remaining());
	}

	/**
	 * Checks what is still waiting when the test ends, where the start of a
	 * character without its last byte is no valid UTF-8 any more.
	 *
	 * @throws IllegalArgumentException if the waiting bytes are not valid UTF-8
	 */
	void finish() {
		decode(ByteBuffer.wrap(currentInput.toByteArray()), true);
	}

	/**
	 * Decodes bytes as UTF-8 and leaves the start of an unfinished character unread
	 * in them. Each call has its own decoder, as a test can end while its output is
	 * still being flushed.
	 *
	 * @param bytes the bytes, backed by an array that holds nothing else
	 * @param atEnd whether nothing follows, so an unfinished character is refused
	 * @return the characters
	 * @throws IllegalArgumentException if the bytes are not valid UTF-8
	 */
	private static CharBuffer decode(ByteBuffer bytes, boolean atEnd) {
		CharBuffer characters = CharBuffer.allocate(bytes.remaining());
		CoderResult result = StandardCharsets.UTF_8.newDecoder().decode(bytes, characters, atEnd);
		if (result.isError()) {
			throw new IllegalArgumentException(localized("output_tester.output_is_invalid_utf8", //$NON-NLS-1$
					new String(bytes.array(), StandardCharsets.UTF_8)), new MalformedInputException(result.length()));
		}
		return characters.flip();
	}

	/**
	 * Refuses all further output to this capture. The mirror, which is the console
	 * of the whole test run, is only flushed, never closed.
	 *
	 * @throws IOException if flushing the mirror fails
	 */
	@Override
	public void close() throws IOException {
		closed = true;
		if (mirror != null) {
			mirror.flush();
		}
	}

	/**
	 * Drops what was written but not flushed, the start of an unfinished character
	 * and the count towards the output limit.
	 */
	void resetInternalState() {
		synchronized (counter) {
			counter.reset();
			openCharacter = new byte[0];
			charCount.set(0);
		}
		currentInput.reset();
	}

	/**
	 * Adds the characters a write completes to the count and refuses the write once
	 * the count passes the limit, before any byte of it is kept or mirrored. A
	 * write outside its array is refused first, so it neither counts nor allocates.
	 */
	private void checkCharCount(byte[] bytes, int offset, int length) throws IOException {
		if (closed) {
			throw new IOException(localized("output_tester.output_closed")); //$NON-NLS-1$
		}
		Objects.checkFromIndexSize(offset, length, bytes.length);
		long totalChars = addCompletedCharacters(bytes, offset, length);
		if (totalChars > maxChars) {
			throw new SecurityException(localized(limitMessageKey, totalChars));
		}
	}

	/**
	 * Refuses, before the write is copied, one that does not fit. Bytes complete at
	 * most one character each, so a write with no more bytes than the limit has
	 * left always fits. Otherwise the caller's bytes are counted where they are,
	 * and a refusal adds them to the count as any refused write does, so its
	 * message names the exact total. An accepted write is counted again from its
	 * copy, since the caller may change the array meanwhile.
	 */
	private void refuseWhatCannotFit(byte[] bytes, int offset, int length) {
		synchronized (counter) {
			long left = maxChars - charCount.get();
			if (openCharacter.length + (long) length <= left) {
				return;
			}
			long count = countCompletedCharacters(bytes, offset, length);
			if (count <= left) {
				return;
			}
			openCharacter = countedOpenCharacter;
			long totalChars = charCount.addAndGet(count);
			throw new SecurityException(localized(limitMessageKey, totalChars));
		}
	}

	/**
	 * Adds the characters these bytes complete to the count and returns the new
	 * total, under the same lock as a reset. Characters count as in
	 * {@link String#length()}: one beyond the basic range counts two. A byte that
	 * is not valid UTF-8 counts one. The start of a character waits for the next
	 * write.
	 */
	private long addCompletedCharacters(byte[] bytes, int offset, int length) {
		synchronized (counter) {
			long count = countCompletedCharacters(bytes, offset, length);
			openCharacter = countedOpenCharacter;
			return charCount.addAndGet(count);
		}
	}

	/**
	 * Counts the characters these bytes complete after the open start of a
	 * character, without adding them, and leaves the start they leave open in
	 * {@link #countedOpenCharacter}. The open start is joined with them one byte at
	 * a time until none of its bytes is still open, so counting never copies them.
	 */
	private long countCompletedCharacters(byte[] bytes, int offset, int length) {
		synchronized (counter) {
			byte[] open = openCharacter;
			CharBuffer output = CharBuffer.allocate((int) Math.min(DECODE_CHUNK, open.length + (long) length + 1));
			long count = 0;
			int next = offset;
			int end = offset + length;
			while (open.length > 0 && next < end) {
				ByteBuffer input = withOpenCharacter(open, bytes, next, 1);
				next++;
				count += completedCharacters(input, output);
				if (input.remaining() <= 1) {
					next -= input.remaining();
					open = new byte[0];
				} else {
					open = remainingOf(input);
				}
			}
			if (open.length == 0) {
				ByteBuffer input = ByteBuffer.wrap(bytes, next, end - next);
				count += completedCharacters(input, output);
				open = remainingOf(input);
			}
			countedOpenCharacter = open;
			return count;
		}
	}

	/** The bytes a decoder left unread, the start of a character still open. */
	private static byte[] remainingOf(ByteBuffer input) {
		byte[] remaining = new byte[input.remaining()];
		input.get(remaining);
		return remaining;
	}

	/**
	 * Counts the characters one chunk completes, leaving the start of an unfinished
	 * character unread in it.
	 */
	private long completedCharacters(ByteBuffer input, CharBuffer output) {
		long count = 0;
		CoderResult result;
		do {
			result = counter.decode(input, output, false);
			count += output.position();
			output.clear();
			if (result.isError()) {
				count += result.length();
				input.position(input.position() + result.length());
			}
		} while (!result.isUnderflow());
		return count;
	}

	/**
	 * Puts the start of an unfinished character in front of the new bytes, so the
	 * decoder sees them as one run.
	 */
	private static ByteBuffer withOpenCharacter(byte[] open, byte[] bytes, int offset, int length) {
		if (open.length == 0) {
			return ByteBuffer.wrap(bytes, offset, length);
		}
		byte[] joined = Arrays.copyOf(open, open.length + length);
		System.arraycopy(bytes, offset, joined, open.length, length);
		return ByteBuffer.wrap(joined);
	}
}
