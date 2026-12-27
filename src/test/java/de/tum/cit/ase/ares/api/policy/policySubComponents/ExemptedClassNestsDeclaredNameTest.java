package de.tum.cit.ase.ares.api.policy.policySubComponents;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.testutilities.JavacFixtures;

/**
 * Checks that a production class file is refused when its bytecode declares the
 * name of an exempted class, whatever the file is called, and that a class with
 * a genuinely different name passes.
 */
class ExemptedClassNestsDeclaredNameTest {

	/** The exempted test class the student would like to impersonate. */
	private static final String EXEMPTED = "example.TestClass";

	/** The supervised package. */
	private static final String SUPERVISED = "example";

	/** Bytes beyond the 16 MiB cap the nest reader would refuse to read whole. */
	private static final int OVERSIZED_PADDING = ExemptedClassNests.MAX_CLASS_FILE_BYTES + 1024 * 1024;

	/** A file whose name ends in an upper-case {@code .CLASS} is still checked. */
	@Test
	void refusesAnUpperCaseSuffix(@TempDir Path work) throws IOException {
		Path production = place(work, "example/TestClass.CLASS", compiled(work, EXEMPTED));
		assertRefused(production);
	}

	/** A file whose name differs from the class only in letter case is refused. */
	@Test
	void refusesAFileNamedInOtherLetterCase(@TempDir Path work) throws IOException {
		Path production = place(work, "example/testclass.class", compiled(work, EXEMPTED));
		assertRefused(production);
	}

	/** A file in a folder spelled in other letter case is refused. */
	@Test
	void refusesAFolderSpelledInOtherLetterCase(@TempDir Path work) throws IOException {
		Path production = place(work, "EXAMPLE/TestClass.class", compiled(work, EXEMPTED));
		assertRefused(production);
	}

	/**
	 * A file larger than the nest reader's cap is still refused, because only the
	 * start of the file is read.
	 */
	@Test
	void refusesAnOversizedFile(@TempDir Path work) throws IOException {
		byte[] header = compiled(work, EXEMPTED);
		byte[] padded = Arrays.copyOf(header, header.length + OVERSIZED_PADDING);
		Path production = place(work, "example/TestClass.CLASS", padded);
		assertRefused(production);
	}

	/** A class whose own name differs only in letter case passes. */
	@Test
	void acceptsAGenuinelyDifferentClass(@TempDir Path work) throws IOException {
		Path production = place(work, "example/testclass.class", compiled(work, "example.testclass"));
		assertAccepted(production);
	}

	/**
	 * A class spelled with a decomposed accent passes when the exempted name uses
	 * the composed one, since the JVM tells the two names apart.
	 */
	@Test
	void acceptsAClassThatDiffersOnlyInUnicodeComposition(@TempDir Path work) throws IOException {
		String composed = Normalizer.normalize("example.Caf\u00e9", Normalizer.Form.NFC);
		String decomposed = Normalizer.normalize(composed, Normalizer.Form.NFD);
		Path production = place(work, "example/Other.class", compiled(work, decomposed));
		assertDoesNotThrow(() -> ExemptedClassNests.requireNoProductionClassNamedLikeAnExemptedOne(production,
				SUPERVISED, List.of(composed)));
	}

	/**
	 * A class declaring an exempted name outside the supervised package passes, the
	 * same scope the runtime checks use.
	 */
	@Test
	void acceptsADeclaredNameOutsideTheSupervisedPackage(@TempDir Path work) throws IOException {
		Path production = place(work, "example/TestClass.CLASS", compiled(work, EXEMPTED));
		assertDoesNotThrow(() -> ExemptedClassNests.requireNoProductionClassNamedLikeAnExemptedOne(production, "other",
				List.of(EXEMPTED)));
	}

	/** Unrelated files that are not class files, or are too large, pass. */
	@Test
	void acceptsUnrelatedFilesItCannotRead(@TempDir Path work) throws IOException {
		Path production = Files.createDirectories(work.resolve("production"));
		write(production.resolve("example/Garbage.class"), new byte[] { 1, 2, 3 });
		write(production.resolve("example/Huge.CLASS"), new byte[OVERSIZED_PADDING]);
		Files.createDirectories(production.resolve("example/Folder.class"));
		write(production.resolve("example/Truncated.class"), Arrays.copyOf(compiled(work, "example.Truncated"), 12));
		assertAccepted(production);
	}

	/**
	 * A constant pool full of long texts is read without reading those texts, and
	 * its declared name still counts.
	 */
	@Test
	void skipsLongTextsAndStillChecksTheDeclaredName(@TempDir Path work) throws IOException {
		byte[] file = manyLongTexts("example/Big");
		Path production = Files.createDirectories(work.resolve("production"));
		write(production.resolve("example/big.CLASS"), file);
		assertDoesNotThrow(() -> ExemptedClassNests.requireNoProductionClassNamedLikeAnExemptedOne(production,
				SUPERVISED, List.of(EXEMPTED)));
		assertThrows(SecurityException.class, () -> ExemptedClassNests
				.requireNoProductionClassNamedLikeAnExemptedOne(production, SUPERVISED, List.of("example.Big")));
		Path single = work.resolve("single.class");
		Files.write(single, file);
		try (CountingChannel channel = new CountingChannel(Files.newByteChannel(single, StandardOpenOption.READ))) {
			assertEquals("example.Big", ExemptedClassNests.declaredNameOf(channel));
			assertTrue(channel.bytesRead() < 256 * 1024, "read " + channel.bytesRead() + " of " + file.length);
		}
	}

	/**
	 * A file with an unknown constant tag or a bad class index is no class file.
	 */
	@Test
	void refusesToNameAMalformedFile(@TempDir Path work) throws IOException {
		ByteArrayOutputStream unknownTag = new ByteArrayOutputStream();
		DataOutputStream unknown = new DataOutputStream(unknownTag);
		header(unknown, 2);
		unknown.writeByte(99);
		assertNotNamed(work.resolve("unknown.class"), unknownTag.toByteArray());
		ByteArrayOutputStream badIndex = new ByteArrayOutputStream();
		DataOutputStream bad = new DataOutputStream(badIndex);
		header(bad, 2);
		bad.writeByte(1);
		bad.writeUTF("example/X");
		bad.writeShort(0x21);
		bad.writeShort(1);
		assertNotNamed(work.resolve("bad.class"), badIndex.toByteArray());
	}

	/**
	 * The name is read correctly even when the channel hands out one byte at a
	 * time.
	 */
	@Test
	void readsTheNameOneByteAtATime(@TempDir Path work) throws IOException {
		Path file = work.resolve("one.class");
		Files.write(file, compiled(work, "example.OneByte"));
		try (SeekableByteChannel channel = new CountingChannel(Files.newByteChannel(file, StandardOpenOption.READ),
				1)) {
			assertEquals("example.OneByte", ExemptedClassNests.declaredNameOf(channel));
		}
	}

	/**
	 * Reading a name never asks the channel where it is. That is a call to the
	 * operating system, and one per constant made checking a project slow.
	 */
	@Test
	void neverAsksTheChannelForItsPosition(@TempDir Path work) throws IOException {
		int texts = 2000;
		byte[] file = pool(texts + 3, output -> {
			for (int index = 0; index < texts; index++) {
				output.writeByte(1);
				output.writeUTF("text" + index);
			}
			output.writeByte(1);
			output.writeUTF("example/Many");
			output.writeByte(7);
			output.writeShort(texts + 1);
		}, texts + 2);
		Path path = work.resolve("many.class");
		Files.write(path, file);
		try (CountingChannel channel = new CountingChannel(Files.newByteChannel(path, StandardOpenOption.READ))) {
			assertEquals("example.Many", ExemptedClassNests.declaredNameOf(channel));
			assertEquals(0, channel.positionQueries());
		}
	}

	/** Two-slot constants before the name keep the indices of later constants. */
	@Test
	void countsTwoSlotConstants(@TempDir Path work) throws IOException {
		byte[] file = pool(7, output -> {
			output.writeByte(5);
			output.writeLong(1L);
			output.writeByte(6);
			output.writeDouble(2.0);
			output.writeByte(1);
			output.writeUTF("example/X");
			output.writeByte(7);
			output.writeShort(5);
		}, 6);
		assertEquals("example.X", nameOf(work.resolve("slots.class"), file));
	}

	/**
	 * A declared class index of 0, past the pool, or a class whose name index is 0,
	 * past the pool or the spare slot of a two-slot constant is no class file.
	 */
	@Test
	void refusesBadIndices(@TempDir Path work) throws IOException {
		assertNotNamed(work.resolve("zero.class"), nameAndClass(5, 0));
		assertNotNamed(work.resolve("past.class"), nameAndClass(5, 9));
		assertNotNamed(work.resolve("nameZero.class"), nameAndClass(0, 4));
		assertNotNamed(work.resolve("namePast.class"), nameAndClass(9, 4));
		assertNotNamed(work.resolve("spareSlot.class"), nameAndClass(2, 4));
	}

	/** A text longer than the rest of the file ends the read with an error. */
	@Test
	void refusesATextRunningPastTheEnd(@TempDir Path work) throws IOException {
		byte[] file = pool(3, output -> {
			output.writeByte(1);
			output.writeShort(60000);
			output.write(new byte[10]);
		}, 2);
		Path path = work.resolve("short.class");
		Files.write(path, file);
		try (SeekableByteChannel channel = Files.newByteChannel(path, StandardOpenOption.READ)) {
			assertThrows(IOException.class, () -> ExemptedClassNests.declaredNameOf(channel));
		}
	}

	/** A two-slot constant in the last slot of the pool is no class file. */
	@Test
	void refusesATwoSlotConstantAtTheEnd(@TempDir Path work) throws IOException {
		byte[] file = pool(2, output -> {
			output.writeByte(5);
			output.writeLong(1L);
		}, 1);
		assertNotNamed(work.resolve("end.class"), file);
	}

	/**
	 * Builds a class file start whose pool holds a Long in slots 1 and 2, the text
	 * {@code example/X} in slot 3 and, in slot 4, a class naming the given index.
	 *
	 * @param nameIndex the index the class constant names
	 * @param thisClass the declared class index
	 * @return the bytes
	 * @throws IOException if writing fails
	 */
	private static byte[] nameAndClass(int nameIndex, int thisClass) throws IOException {
		return pool(5, output -> {
			output.writeByte(5);
			output.writeLong(1L);
			output.writeByte(1);
			output.writeUTF("example/X");
			output.writeByte(7);
			output.writeShort(nameIndex);
		}, thisClass);
	}

	/**
	 * Builds the start of a class file from its constant-pool entries, followed by
	 * the access flags and the declared class index.
	 *
	 * @param count     the constant-pool count
	 * @param entries   writes the constant-pool entries
	 * @param thisClass the declared class index
	 * @return the bytes
	 * @throws IOException if writing fails
	 */
	private static byte[] pool(int count, PoolWriter entries, int thisClass) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream output = new DataOutputStream(bytes);
		header(output, count);
		entries.write(output);
		output.writeShort(0x21);
		output.writeShort(thisClass);
		return bytes.toByteArray();
	}

	/**
	 * Writes bytes to a file and reads the name they declare.
	 *
	 * @param file  where to write the bytes
	 * @param bytes the file content
	 * @return the declared name
	 * @throws IOException if writing or reading fails
	 */
	private static String nameOf(Path file, byte[] bytes) throws IOException {
		Files.write(file, bytes);
		try (SeekableByteChannel channel = Files.newByteChannel(file, StandardOpenOption.READ)) {
			return ExemptedClassNests.declaredNameOf(channel);
		}
	}

	/** Writes constant-pool entries. */
	@FunctionalInterface
	private interface PoolWriter {

		/**
		 * Writes the entries.
		 *
		 * @param output the stream
		 * @throws IOException if writing fails
		 */
		void write(DataOutputStream output) throws IOException;
	}

	/**
	 * Asserts that reading the file's declared name fails.
	 *
	 * @param file  where to write the bytes
	 * @param bytes the file content
	 * @throws IOException if the file cannot be written
	 */
	private static void assertNotNamed(Path file, byte[] bytes) throws IOException {
		Files.write(file, bytes);
		try (SeekableByteChannel channel = Files.newByteChannel(file, StandardOpenOption.READ)) {
			assertThrows(SecurityException.class, () -> ExemptedClassNests.declaredNameOf(channel));
		}
	}

	/**
	 * Asserts that the production output is refused for impersonating
	 * {@link #EXEMPTED}.
	 *
	 * @param production the production output
	 */
	private static void assertRefused(Path production) {
		SecurityException refused = assertThrows(SecurityException.class, () -> ExemptedClassNests
				.requireNoProductionClassNamedLikeAnExemptedOne(production, SUPERVISED, List.of(EXEMPTED)));
		assertTrue(refused.getMessage().contains(EXEMPTED), refused.getMessage());
	}

	/**
	 * Asserts that the production output passes with {@link #EXEMPTED} exempted.
	 *
	 * @param production the production output
	 */
	private static void assertAccepted(Path production) {
		assertDoesNotThrow(() -> ExemptedClassNests.requireNoProductionClassNamedLikeAnExemptedOne(production,
				SUPERVISED, List.of(EXEMPTED)));
	}

	/**
	 * Compiles an empty class of the given name with {@code javac} and returns its
	 * class file.
	 *
	 * @param work      a folder to compile in
	 * @param className the binary class name
	 * @return the class file bytes
	 * @throws IOException if compiling or reading fails
	 */
	private static byte[] compiled(Path work, String className) throws IOException {
		int dot = className.lastIndexOf('.');
		String simple = className.substring(dot + 1);
		String source = "package " + className.substring(0, dot) + "; class " + escaped(simple) + " { }";
		Path folder = Files.createTempDirectory(work, "javac");
		Path classes = JavacFixtures.compileSourceTexts(folder, Map.of("Fixture.java", source));
		try (var files = Files.walk(classes)) {
			Path file = files.filter(path -> path.toString().endsWith(".class")).findFirst().orElseThrow();
			return Files.readAllBytes(file);
		}
	}

	/**
	 * Writes every character beyond ASCII as a Java Unicode escape, so the source
	 * compiles the same under any platform encoding.
	 *
	 * @param identifier the identifier
	 * @return the identifier as ASCII source text
	 */
	private static String escaped(String identifier) {
		StringBuilder source = new StringBuilder();
		for (char character : identifier.toCharArray()) {
			source.append(character < 128 ? String.valueOf(character) : String.format("\\u%04x", (int) character));
		}
		return source.toString();
	}

	/**
	 * Writes class file bytes below a fresh production output.
	 *
	 * @param work     the folder to create the output in
	 * @param relative the file's path below the output
	 * @param bytes    the class file
	 * @return the production output
	 * @throws IOException if writing fails
	 */
	private static Path place(Path work, String relative, byte[] bytes) throws IOException {
		Path production = Files.createTempDirectory(work, "production");
		write(production.resolve(relative), bytes);
		return production;
	}

	/**
	 * Writes bytes to a file, creating its folders.
	 *
	 * @param file  the file
	 * @param bytes the content
	 * @throws IOException if writing fails
	 */
	private static void write(Path file, byte[] bytes) throws IOException {
		Files.createDirectories(file.getParent());
		Files.write(file, bytes);
	}

	/**
	 * Writes the magic number, a version and a constant-pool count.
	 *
	 * @param output the stream
	 * @param count  the constant-pool count
	 * @throws IOException if writing fails
	 */
	private static void header(DataOutputStream output, int count) throws IOException {
		output.writeInt(0xCAFEBABE);
		output.writeShort(0);
		output.writeShort(61);
		output.writeShort(count);
	}

	/**
	 * Builds the start of a class file whose constant pool holds 300 texts of the
	 * largest length before the declared name.
	 *
	 * @param internalName the declared name, with slashes
	 * @return the bytes up to the declared class
	 * @throws IOException if writing fails
	 */
	private static byte[] manyLongTexts(String internalName) throws IOException {
		int longTexts = 300;
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream output = new DataOutputStream(bytes);
		header(output, longTexts + 3);
		byte[] longText = new byte[0xFFFF];
		Arrays.fill(longText, (byte) 'a');
		for (int index = 0; index < longTexts; index++) {
			output.writeByte(1);
			output.writeShort(longText.length);
			output.write(longText);
		}
		output.writeByte(1);
		output.write(utf(internalName));
		output.writeByte(7);
		output.writeShort(longTexts + 1);
		output.writeShort(0x21);
		output.writeShort(longTexts + 2);
		return bytes.toByteArray();
	}

	/**
	 * Encodes a text as a class file stores it: its length, then its bytes.
	 *
	 * @param text the ASCII text
	 * @return the encoded text
	 */
	private static byte[] utf(String text) {
		byte[] content = text.getBytes(StandardCharsets.US_ASCII);
		return ByteBuffer.allocate(2 + content.length).putShort((short) content.length).put(content).array();
	}

	/**
	 * A channel that counts the bytes read through it and can hand out fewer bytes
	 * per read than asked for.
	 */
	private static final class CountingChannel implements SeekableByteChannel {

		/** The channel read from. */
		private final SeekableByteChannel delegate;

		/** The most bytes one read hands out. */
		private final int bytesPerRead;

		/** The bytes read so far. */
		private long bytesRead;

		/** How often the position was asked for. */
		private long positionQueries;

		/**
		 * Wraps a channel that hands out as many bytes as asked for.
		 *
		 * @param delegate the channel read from
		 */
		private CountingChannel(SeekableByteChannel delegate) {
			this(delegate, Integer.MAX_VALUE);
		}

		/**
		 * Wraps a channel.
		 *
		 * @param delegate     the channel read from
		 * @param bytesPerRead the most bytes one read hands out
		 */
		private CountingChannel(SeekableByteChannel delegate, int bytesPerRead) {
			this.delegate = delegate;
			this.bytesPerRead = bytesPerRead;
		}

		/**
		 * Returns the bytes read so far.
		 *
		 * @return the count
		 */
		private long bytesRead() {
			return bytesRead;
		}

		/**
		 * Returns how often the position was asked for.
		 *
		 * @return the count
		 */
		private long positionQueries() {
			return positionQueries;
		}

		/** {@inheritDoc} */
		@Override
		public int read(ByteBuffer destination) throws IOException {
			ByteBuffer slice = destination.slice();
			slice.limit(Math.min(slice.remaining(), bytesPerRead));
			int read = delegate.read(slice);
			if (read > 0) {
				destination.position(destination.position() + read);
			}
			if (read > 0) {
				bytesRead += read;
			}
			return read;
		}

		/** {@inheritDoc} */
		@Override
		public int write(ByteBuffer source) throws IOException {
			return delegate.write(source);
		}

		/** {@inheritDoc} */
		@Override
		public long position() throws IOException {
			positionQueries++;
			return delegate.position();
		}

		/** {@inheritDoc} */
		@Override
		public SeekableByteChannel position(long newPosition) throws IOException {
			delegate.position(newPosition);
			return this;
		}

		/** {@inheritDoc} */
		@Override
		public long size() throws IOException {
			return delegate.size();
		}

		/** {@inheritDoc} */
		@Override
		public SeekableByteChannel truncate(long size) throws IOException {
			delegate.truncate(size);
			return this;
		}

		/** {@inheritDoc} */
		@Override
		public boolean isOpen() {
			return delegate.isOpen();
		}

		/** {@inheritDoc} */
		@Override
		public void close() throws IOException {
			delegate.close();
		}
	}
}
