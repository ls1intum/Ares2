package de.tum.cit.ase.ares.api.io;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;

final class TestOutStream extends OutputStream {

	private static final CharsetDecoder DECODER = StandardCharsets.UTF_8.newDecoder();
	static {
		DECODER.onUnmappableCharacter(CodingErrorAction.REPORT);
		DECODER.onMalformedInput(CodingErrorAction.REPORT);
	}

	private final LineAcceptor outputAcceptor;
	private final OutputStream mirror;
	private final long maxChars;
	private final java.util.concurrent.atomic.AtomicLong charCount = new java.util.concurrent.atomic.AtomicLong();
	private volatile boolean closed;

	private final ByteArrayOutputStream currentInput;

	TestOutStream(LineAcceptor outputAcceptor, OutputStream mirror, long maxChars) {
		this.mirror = mirror;
		this.outputAcceptor = outputAcceptor;
		this.currentInput = new ByteArrayOutputStream();
		this.maxChars = maxChars;
	}

	@Override
	public void write(int b) throws IOException {
		checkCharCount(1);
		currentInput.write(b);
		if (mirror != null) {
			mirror.write(b);
		}
	}

	@Override
	public void write(byte[] b) throws IOException {
		checkCharCount(b.length);
		currentInput.write(b);
		if (mirror != null) {
			mirror.write(b);
		}
	}

	@Override
	public void write(byte[] b, int offset, int length) throws IOException {
		checkCharCount(length);
		currentInput.write(b, offset, length);
		if (mirror != null) {
			mirror.write(b, offset, length);
		}
	}

	@Override
	public void flush() throws IOException {
		super.flush();
		var bytes = ByteBuffer.wrap(currentInput.toByteArray());
		CharBuffer result;
		try {
			result = DECODER.decode(bytes);
		} catch (CharacterCodingException e) {
			var problemString = new String(bytes.array(), DECODER.charset());
			throw new IllegalArgumentException(localized("output_tester.output_is_invalid_utf8", problemString), //$NON-NLS-1$
					e);
		}
		outputAcceptor.acceptOutput(result);
		currentInput.reset();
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

	void resetInternalState() {
		charCount.set(0);
		currentInput.reset();
	}

	private void checkCharCount(int newChars) throws IOException {
		if (closed) {
			throw new IOException(localized("output_tester.output_closed")); //$NON-NLS-1$
		}
		long totalChars = charCount.addAndGet(newChars);
		if (totalChars > maxChars) {
			throw new SecurityException(localized("output_tester.output_maxExceeded", totalChars)); //$NON-NLS-1$
		}
	}
}
