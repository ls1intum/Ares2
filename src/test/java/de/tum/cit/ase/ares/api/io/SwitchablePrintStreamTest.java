package de.tum.cit.ase.ares.api.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Formattable;
import java.util.IllegalFormatConversionException;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;

/**
 * Checks that the permanent stream writes everything to its current target,
 * also through a reference kept before the target changed, and that closing it
 * never closes the console.
 */
class SwitchablePrintStreamTest {

	/** The console of the stream under test. */
	private final ByteArrayOutputStream console = new ByteArrayOutputStream();

	/** The console as a print stream. */
	private final PrintStream consoleStream = new PrintStream(console, true, StandardCharsets.UTF_8);

	/** The stream under test. */
	private final SwitchablePrintStream stream = new SwitchablePrintStream(consoleStream);

	/**
	 * Gives the text a byte stream received.
	 *
	 * @param bytes the byte stream
	 * @return its text
	 */
	private static String text(ByteArrayOutputStream bytes) {
		return bytes.toString(StandardCharsets.UTF_8);
	}

	/**
	 * Text formatted before a failure still reaches the target, as it does with a
	 * plain print stream, and the failure is thrown on.
	 */
	@Test
	void textBeforeAFormattingFailureReachesTheTarget() {
		assertThrows(IllegalFormatConversionException.class, () -> stream.printf("prefix %d", "text"));

		assertEquals("prefix ", text(console));
	}

	/**
	 * Text formatted before a failure counts against the output limit, so going
	 * over the limit is what the caller sees.
	 */
	@Test
	void textBeforeAFormattingFailureCountsAgainstTheLimit() {
		stream.switchTo(new PrintStream(new TestOutStream(output -> {
		}, null, 3), true, StandardCharsets.UTF_8));

		assertThrows(SecurityException.class, () -> stream.printf("prefix %d", "text"));
	}

	/**
	 * Every way of writing reaches the console, and the methods that return a
	 * stream return the permanent stream itself.
	 */
	@Test
	void everyWayOfWritingReachesTheTarget() throws IOException {
		stream.write('a');
		stream.write(new byte[] { 'x', 'b', 'x' }, 1, 1);
		stream.write(new byte[] { 'c' });
		stream.writeBytes(new byte[] { 'd' });
		stream.print(true);
		stream.print('e');
		stream.print(1);
		stream.print(2L);
		stream.print(3.5f);
		stream.print(4.5d);
		stream.print(new char[] { 'f' });
		stream.print("g");
		stream.print((Object) "h");
		stream.println();
		stream.println(false);
		stream.println('i');
		stream.println(5);
		stream.println(6L);
		stream.println(7.5f);
		stream.println(8.5d);
		stream.println(new char[] { 'j' });
		stream.println("k");
		stream.println((Object) "l");
		assertSame(stream, stream.printf("%s", "m"));
		assertSame(stream, stream.printf(Locale.ROOT, "%s", "n"));
		assertSame(stream, stream.format("%s", "o"));
		assertSame(stream, stream.format(Locale.ROOT, "%s", "p"));
		assertSame(stream, stream.append("q"));
		assertSame(stream, stream.append("xrx", 1, 2));
		assertSame(stream, stream.append('s'));
		stream.flush();

		assertEquals("abcdtruee123.54.5fgh\nfalse\ni\n5\n6\n7.5\n8.5\nj\nk\nl\nmnopqrs".replace("\n",
				System.lineSeparator()), text(console));
		assertFalse(stream.checkError());
	}

	/**
	 * A reference kept before a switch writes to the new target, and switching back
	 * writes to the console again.
	 */
	@Test
	void aKeptReferenceFollowsTheSwitch() {
		PrintStream kept = stream;
		ByteArrayOutputStream capture = new ByteArrayOutputStream();

		stream.switchTo(new PrintStream(capture, true, StandardCharsets.UTF_8));
		kept.println("captured");
		stream.switchToConsole();
		kept.println("console");

		assertEquals("captured" + System.lineSeparator(), text(capture));
		assertEquals("console" + System.lineSeparator(), text(console));
	}

	/**
	 * Text printed from inside the conversion of an object is written to the
	 * current target too.
	 */
	@Test
	void outputFromInsideAConversionReachesTheTarget() {
		ByteArrayOutputStream capture = new ByteArrayOutputStream();
		stream.switchTo(new PrintStream(capture, true, StandardCharsets.UTF_8));
		Object printing = new Object() {
			@Override
			public String toString() {
				stream.print("inner ");
				return "outer";
			}
		};

		stream.println(printing);

		assertEquals("inner outer" + System.lineSeparator(), text(capture));
		assertEquals("", text(console));
	}

	/** Closing with the console as the target only flushes the console. */
	@Test
	void closingNeverClosesTheConsole() {
		stream.close();
		stream.println("still open");

		assertEquals("still open" + System.lineSeparator(), text(console));
		assertFalse(consoleStream.checkError());
	}

	/** Closing with a capture as the target closes the capture. */
	@Test
	void closingClosesTheCurrentCapture() {
		PrintStream capture = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
		stream.switchTo(capture);

		stream.close();
		stream.println("refused");

		assertTrue(capture.checkError());
		assertTrue(stream.checkError());
	}

	/**
	 * Replacing the console moves the target along when the target was the old
	 * console.
	 */
	@Test
	void replacingTheConsoleMovesTheTargetAlong() {
		ByteArrayOutputStream other = new ByteArrayOutputStream();
		PrintStream otherStream = new PrintStream(other, true, StandardCharsets.UTF_8);

		stream.replaceConsole(otherStream);
		stream.println("moved");

		assertSame(otherStream, stream.console());
		assertSame(otherStream, stream.target());
		assertEquals("moved" + System.lineSeparator(), text(other));
	}

	/**
	 * The byte stream below the print stream, used only by methods a newer Java
	 * version may add, writes to the current target too.
	 */
	@Test
	void theStreamBelowWritesToTheTarget() throws ReflectiveOperationException, IOException {
		Field below = FilterOutputStream.class.getDeclaredField("out");
		below.setAccessible(true);
		OutputStream forwarder = (OutputStream) below.get(stream);
		ByteArrayOutputStream capture = new ByteArrayOutputStream();
		stream.switchTo(new PrintStream(capture, false, StandardCharsets.UTF_8));

		forwarder.write('a');
		forwarder.write(new byte[] { 'x', 'b', 'x' }, 1, 1);
		forwarder.flush();

		assertEquals("ab", text(capture));
	}

	/**
	 * The stream reports UTF-8, the encoding of the capture, to code that wraps it
	 * on a Java version that asks for it.
	 */
	@Test
	void theStreamReportsUtf8() throws ReflectiveOperationException {
		Method charset = Arrays.stream(PrintStream.class.getMethods()).filter(m -> "charset".equals(m.getName()))
				.findFirst().orElse(null);
		assumeTrue(charset != null, "This Java version does not tell a print stream's charset");

		assertEquals(StandardCharsets.UTF_8, charset.invoke(stream));
	}

	/**
	 * Output printed while an argument is turned into text keeps its place, as with
	 * a plain print stream, also when that output is formatted itself.
	 */
	@Test
	void outputPrintedWhileFormattingKeepsItsPlace() {
		Object printing = new Object() {
			@Override
			public String toString() {
				stream.print("B");
				return "X";
			}
		};
		Object formatting = new Object() {
			@Override
			public String toString() {
				stream.printf("1%s2", printing);
				return "Y";
			}
		};

		stream.printf("A%sC", printing);
		stream.printf("|D%sE", formatting);

		assertEquals("ABXC|D1BX2YE", text(console));
	}

	/**
	 * Every way of formatting hands an object that formats itself neither this
	 * stream nor the target as the destination, so what it appends there later
	 * reaches no capture and no console.
	 */
	@Test
	void aKeptFormatterDestinationReachesNoStream() throws IOException {
		List<Appendable> destinations = new ArrayList<>();
		Formattable keeping = (formatter, flags, width, precision) -> destinations.add(formatter.out());
		ByteArrayOutputStream first = new ByteArrayOutputStream();
		ByteArrayOutputStream second = new ByteArrayOutputStream();
		stream.switchTo(new PrintStream(first, true, StandardCharsets.UTF_8));

		stream.printf("%s", keeping);
		stream.printf(Locale.ROOT, "%s", keeping);
		stream.format("%s", keeping);
		stream.format(Locale.ROOT, "%s", keeping);
		stream.switchTo(new PrintStream(second, true, StandardCharsets.UTF_8));
		for (Appendable destination : destinations) {
			assertFalse(destination instanceof OutputStream);
			destination.append("x");
		}
		stream.flush();

		assertEquals(4, destinations.size());
		assertEquals("", text(first));
		assertEquals("", text(second));
		assertEquals("", text(console));
	}

	/**
	 * Closing the formatter during one call of each way of formatting leaves later
	 * formatting working, also after a switch to the next capture.
	 */
	@Test
	void closingAFormatterLeavesLaterFormattingWorking() {
		Formattable closing = (formatter, flags, width, precision) -> formatter.close();
		ByteArrayOutputStream next = new ByteArrayOutputStream();
		stream.switchTo(new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
		stream.printf("%s", closing);
		stream.printf(Locale.ROOT, "%s", closing);
		stream.format("%s", closing);
		stream.format(Locale.ROOT, "%s", closing);
		stream.switchTo(new PrintStream(next, true, StandardCharsets.UTF_8));

		stream.printf("%s", "a");
		stream.printf(Locale.ROOT, "%s", "b");
		stream.format("%s", "c");
		stream.format(Locale.ROOT, "%s", "d");

		assertEquals("abcd", text(next));
	}

	/**
	 * An object that formats itself without end is stopped by the output limit of
	 * the capture while it formats, long before it has appended a large text.
	 */
	@Test
	void endlessFormattingIsStoppedByTheOutputLimitWhileItFormats() {
		int[] appends = new int[1];
		Formattable endless = (formatter, flags, width, precision) -> {
			while (appends[0] < 1_000_000) {
				appends[0]++;
				formatter.format("x");
			}
		};
		TestOutStream capture = new TestOutStream(output -> {
		}, null, 5);
		stream.switchTo(new PrintStream(capture, true, StandardCharsets.UTF_8));

		assertThrows(SecurityException.class, () -> stream.format(Locale.ROOT, "%s", endless));

		assertTrue(appends[0] <= 8192, "appends before the limit stopped the formatting: " + appends[0]);
	}

	/**
	 * A very long text appended while formatting is taken as a string from the
	 * object that gives it, never read character by character into the buffer, so
	 * the output limit stops it.
	 */
	@Test
	void aVeryLongAppendedTextIsNotCopiedCharacterByCharacter() {
		CharSequence endless = new CharSequence() {
			@Override
			public int length() {
				return Integer.MAX_VALUE - 8;
			}

			@Override
			public char charAt(int index) {
				throw new IllegalStateException("read character by character");
			}

			@Override
			public CharSequence subSequence(int start, int end) {
				return this;
			}

			@Override
			public String toString() {
				return "0123456789";
			}
		};
		Formattable appending = (formatter, flags, width, precision) -> {
			try {
				formatter.out().append(endless, 0, endless.length());
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		};
		TestOutStream capture = new TestOutStream(output -> {
		}, null, 5);
		stream.switchTo(new PrintStream(capture, true, StandardCharsets.UTF_8));

		assertThrows(SecurityException.class, () -> stream.format(Locale.ROOT, "%s", appending));
	}

	/**
	 * A formatted text longer than one part of the buffer reaches the target whole
	 * and in order.
	 */
	@Test
	void aLongFormattedTextReachesTheTargetWhole() {
		String longText = "0123456789".repeat(2_000);

		stream.format(Locale.ROOT, "<%s>", longText);
		stream.flush();

		assertEquals("<" + longText + ">", text(console));
	}

	/**
	 * A formatted text is written as a whole: what another thread prints or formats
	 * meanwhile never lands inside it.
	 */
	@Test
	void aFormattedTextIsWrittenAsAWhole() throws InterruptedException {
		assertWrittenAsAWhole(() -> stream.print("B"));
		assertWrittenAsAWhole(() -> stream.format("%s", "B"));
	}

	/**
	 * Formats a text whose middle part starts another thread that writes "B", and
	 * checks that "B" comes before or after the whole text, never inside it.
	 *
	 * @param other what the other thread writes
	 * @throws InterruptedException if waiting for the other thread is interrupted
	 */
	private void assertWrittenAsAWhole(Runnable other) throws InterruptedException {
		console.reset();
		Thread otherThread = new Thread(other);
		Formattable waiting = (formatter, flags, width, precision) -> {
			otherThread.start();
			waitUntilBlockedOrDone(otherThread);
			formatter.format("1");
		};

		stream.format("A%s2", waiting);
		otherThread.join(10_000);

		String written = text(console);
		assertTrue("BA12".equals(written) || "A12B".equals(written), written);
	}

	/**
	 * Waits up to ten seconds until the thread waits for a lock or has finished.
	 *
	 * @param thread the thread to wait for
	 */
	private static void waitUntilBlockedOrDone(Thread thread) {
		long deadline = System.nanoTime() + 10_000_000_000L;
		while (thread.getState() != Thread.State.BLOCKED && thread.getState() != Thread.State.TERMINATED
				&& System.nanoTime() < deadline) {
			Thread.onSpinWait();
		}
	}

	/**
	 * A console that writes back into this stream without passing its flush on gets
	 * each text once, through the console before it, instead of without end.
	 */
	@Test
	void aConsoleWritingBackIntoThisStreamGetsEachTextOnce() {
		PrintStream writingBack = new PrintStream(new OutputStream() {
			@Override
			public void write(int b) {
				stream.write(b);
			}
		}, true, StandardCharsets.UTF_8);

		stream.adopt(writingBack);
		stream.print("once");
		stream.flush();

		assertSame(writingBack, stream.console());
		assertEquals("once", text(console));
	}
}
