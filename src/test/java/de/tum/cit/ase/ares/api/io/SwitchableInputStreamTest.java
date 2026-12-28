package de.tum.cit.ase.ares.api.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

/**
 * Checks the stream Ares keeps as the standard input: it reads from the console
 * between tests and from the running test's lines during one.
 */
class SwitchableInputStreamTest {

	/**
	 * Builds a stream over plain text.
	 *
	 * @param text the text
	 * @return the stream
	 */
	private static InputStream textOf(String text) {
		return new ByteArrayInputStream(text.getBytes(StandardCharsets.US_ASCII));
	}

	/** Every read and the count of waiting bytes follow the current target. */
	@Test
	void readsFollowTheCurrentTarget() throws IOException {
		SwitchableInputStream stream = new SwitchableInputStream(textOf("console"));
		assertEquals('c', stream.read());

		stream.switchTo(textOf("ab"));
		assertEquals(2, stream.available());
		assertEquals("ab", new String(stream.readAllBytes(), StandardCharsets.US_ASCII));
		assertEquals(-1, stream.read());

		stream.switchToConsole();
		assertEquals("onsole", new String(stream.readAllBytes(), StandardCharsets.US_ASCII));
	}

	/** Closing the stream leaves both the console and a test's input open. */
	@Test
	void closingClosesNothing() throws IOException {
		boolean[] closed = new boolean[1];
		InputStream console = new ByteArrayInputStream(new byte[] { 'a' }) {

			/** Notes that the console was closed. */
			@Override
			public void close() {
				closed[0] = true;
			}
		};
		SwitchableInputStream stream = new SwitchableInputStream(console);

		stream.close();

		assertFalse(closed[0]);
		assertEquals('a', stream.read());
	}

	/**
	 * A stream taken from other software is the console until it is given back, and
	 * then the first console is used again.
	 */
	@Test
	void aStreamOfOtherSoftwareIsTheConsoleUntilGivenBack() throws IOException {
		SwitchableInputStream stream = new SwitchableInputStream(textOf("first"));
		InputStream other = textOf("other");
		assertSame(stream, stream.handConsoleBack());

		stream.adopt(other);
		assertEquals('o', stream.read());

		assertSame(other, stream.handConsoleBack());
		assertEquals('f', stream.read());
	}

	/**
	 * A stream of other software that reads from the permanent stream reads the
	 * first console while it is the console, instead of itself without end.
	 */
	@Test
	void aConsoleReadingFromTheStreamGetsTheFirstConsole() throws IOException {
		SwitchableInputStream stream = new SwitchableInputStream(textOf("first"));
		stream.adopt(new BufferedInputStream(stream));

		assertEquals(5, stream.available());
		assertEquals('f', stream.read());
		assertEquals("irst", new String(stream.readAllBytes(), StandardCharsets.US_ASCII));
	}
}
