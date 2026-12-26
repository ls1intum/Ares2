package de.tum.cit.ase.ares.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import ch.qos.logback.core.ContextBase;
import ch.qos.logback.core.encoder.EchoEncoder;

/**
 * Checks the console appender Ares' logging configuration uses: it keeps the
 * error stream that was in place when Ares loaded, so output captured by a test
 * never swallows Ares' own log lines.
 */
class FixSystemErrAppenderTest {

	/**
	 * The appender carries its name and starts on the error stream Ares saved at
	 * start-up, not on the one in place when it starts. It is never stopped here,
	 * as stopping would close the saved stream for the whole test run.
	 */
	@Test
	void startsOnTheErrorStreamAresSavedAtStartUp() {
		PrintStream saved = SecurityConstants.SYSTEM_ERR;
		PrintStream current = System.err;
		PrintStream replacement = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
		System.setErr(replacement);
		try {
			FixSystemErrAppender<Object> appender = new FixSystemErrAppender<>();
			appender.setContext(new ContextBase());
			appender.setEncoder(new EchoEncoder<>());

			appender.start();

			assertEquals("Ares Console Appender", appender.getName());
			assertNotSame(replacement, saved);
			assertSame(saved, appender.getOutputStream());
			assertTrue(appender.isStarted());
		} finally {
			System.setErr(current);
		}
	}
}
