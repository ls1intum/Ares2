package de.tum.cit.ase.ares.api.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Formattable;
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

	/**
	 * A value that formats itself is handed the permanent stream as the destination
	 * of its formatter, never the target, by all four ways of formatting.
	 */
	@Test
	void aValueFormattingItselfSeesOnlyThePermanentStream() {
		ByteArrayOutputStream capture = new ByteArrayOutputStream();
		stream.switchTo(new PrintStream(capture, true, StandardCharsets.UTF_8));
		List<Appendable> destinations = new ArrayList<>();
		Formattable value = (formatter, flags, width, precision) -> {
			destinations.add(formatter.out());
			formatter.format("v");
		};

		stream.printf("%s", value);
		stream.printf(Locale.ROOT, "%s", value);
		stream.format("%s", value);
		stream.format(Locale.ROOT, "%s", value);

		assertEquals(List.of(stream, stream, stream, stream), destinations);
		assertEquals("vvvv", text(capture));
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
}
