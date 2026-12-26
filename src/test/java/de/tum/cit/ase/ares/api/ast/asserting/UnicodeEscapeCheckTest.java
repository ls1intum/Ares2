package de.tum.cit.ase.ares.api.ast.asserting;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.github.javaparser.ParserConfiguration.LanguageLevel;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.util.JavacTask;

import de.tum.cit.ase.ares.api.ast.AstSourceFiles;
import de.tum.cit.ase.ares.api.ast.type.LoopType;

/**
 * Checks that both abstract syntax tree checks read Unicode escapes the way the
 * Java compiler does, and refuse a file they cannot read that way. Escapes are
 * built at run time, so this file holds none of its own.
 */
class UnicodeEscapeCheckTest {

	/**
	 * The language level of every check here.
	 */
	private static final LanguageLevel LEVEL = LanguageLevel.JAVA_17;

	/**
	 * A written backslash.
	 */
	private static final String BACKSLASH = "\\";

	/**
	 * An escaped backslash, on which the compiler and the parser disagree.
	 */
	private static final String ESCAPED_BACKSLASH = BACKSLASH + "u005c";

	/**
	 * An escaped line break, which ends a line comment for the compiler.
	 */
	private static final String ESCAPED_LINE_BREAK = BACKSLASH + "u000a";

	/**
	 * A lone high surrogate, after which the compiler reads one character ahead.
	 */
	private static final String ESCAPED_HIGH_SURROGATE = BACKSLASH + "uD800";

	/**
	 * The pieces whose sequences come before the escaped line break.
	 */
	private static final List<String> PIECES = List.of(BACKSLASH, ESCAPED_BACKSLASH, "x", BACKSLASH + "uu",
			ESCAPED_HIGH_SURROGATE);

	/**
	 * The longest sequence of pieces tried.
	 */
	private static final int MAX_PIECES = 4;

	/**
	 * A fresh folder for the files of one test.
	 */
	@TempDir
	Path directory;

	/**
	 * What a check did with a folder.
	 */
	private enum Outcome {
		/** The check passed. */
		PASSED,
		/** The check failed and named the unwanted node. */
		REPORTED,
		/** The check refused to read a file. */
		REJECTED
	}

	/**
	 * A class whose method holds the given line after a variable.
	 *
	 * @param line the rest of the third line
	 * @return the source of the class
	 */
	private static String classWithLine(String line) {
		return "class A {\n  void m() {\n    int s = 0; " + line + "\n  }\n}\n";
	}

	/**
	 * Every sequence of up to four pieces, the empty one included.
	 *
	 * @return the sequences
	 */
	static Stream<String> prefixes() {
		List<String> all = new ArrayList<>(List.of(""));
		List<String> last = List.of("");
		for (int length = 1; length <= MAX_PIECES; length++) {
			List<String> next = new ArrayList<>();
			for (String prefix : last) {
				PIECES.forEach(piece -> next.add(prefix + piece));
			}
			all.addAll(next);
			last = next;
		}
		return all.stream();
	}

	/**
	 * Runs the loop check on the folder and says what it did.
	 *
	 * @param folder the folder
	 * @return the outcome
	 */
	private static Outcome checkLoops(Path folder) {
		try {
			UnwantedNodesAssert.assertThatSourcesIn(folder).withLanguageLevel(LEVEL).hasNo(LoopType.FORSTMT);
			return Outcome.PASSED;
		} catch (AssertionError failure) {
			return failure.getMessage().contains(localized("ast.source.rejected")) ? Outcome.REJECTED
					: Outcome.REPORTED;
		}
	}

	/**
	 * A for loop after an escaped line break in a comment is reported exactly when
	 * the compiler sees one. The check may refuse the file only where the compiler
	 * reports a problem, or where an escaped backslash or high surrogate makes the
	 * two disagree.
	 *
	 * @param prefix the text before the escaped line break
	 * @throws IOException if the file cannot be written
	 */
	@ParameterizedTest
	@MethodSource("prefixes")
	void readsALoopBehindAnEscapedLineBreakAsTheCompilerDoes(String prefix) throws IOException {
		String source = classWithLine("// " + prefix + ESCAPED_LINE_BREAK + " for (;;) { }");
		AstSourceFiles.write(directory, "A.java", source);
		Compiled compiled = Compiled.parse(source);

		Outcome outcome = checkLoops(directory);

		Outcome expected = compiled.seesALoop() ? Outcome.REPORTED : Outcome.PASSED;
		if (compiled.hasProblems()) {
			assertThat(outcome).isNotNull();
		} else if (prefix.contains(ESCAPED_BACKSLASH) || prefix.contains(ESCAPED_HIGH_SURROGATE)) {
			assertThat(outcome).isIn(expected, Outcome.REJECTED);
		} else {
			assertThat(outcome).isEqualTo(expected);
		}
	}

	/**
	 * An escape whose digits are not ASCII, which the compiler may still read, is
	 * refused, and the refusal names the file and the line.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void refusesEscapesWithDigitsThatAreNotAscii() throws IOException {
		String fullwidthA = String.valueOf((char) 0xFF41);
		String arabicZero = String.valueOf((char) 0x0660);
		AstSourceFiles.write(directory, "full/A.java",
				classWithLine("// " + BACKSLASH + "u000" + fullwidthA + " for (;;) { }"));
		AstSourceFiles.write(directory, "arabic/A.java",
				classWithLine("// " + BACKSLASH + "u" + arabicZero.repeat(3) + "a for (;;) { }"));

		for (String folder : List.of("full", "arabic")) {
			assertThatThrownBy(() -> UnwantedNodesAssert.assertThatSourcesIn(directory.resolve(folder))
					.withLanguageLevel(LEVEL).hasNo(LoopType.ANY)).isInstanceOf(AssertionError.class)
							.hasMessageContaining(localized("ast.source.rejected"))
							.hasMessageContaining(localized("ast.source.escape",
									directory.resolve(folder).resolve("A.java"), 3, "    int s = 0; // ".length() + 1));
		}
	}

	/**
	 * Bytes that are not UTF-8 are refused with a hint at the encoding, instead of
	 * being read as some other character.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void refusesBytesThatAreNotValidInTheEncoding() throws IOException {
		byte[] start = "class A {\n  // ".getBytes(StandardCharsets.US_ASCII);
		byte[] end = "\n}\n".getBytes(StandardCharsets.US_ASCII);
		byte[] source = new byte[start.length + 2 + end.length];
		System.arraycopy(start, 0, source, 0, start.length);
		source[start.length] = (byte) 0xC3;
		source[start.length + 1] = (byte) 0x28;
		System.arraycopy(end, 0, source, start.length + 2, end.length);
		Files.write(directory.resolve("A.java"), source);

		assertThatThrownBy(
				() -> UnwantedNodesAssert.assertThatSourcesIn(directory).withLanguageLevel(LEVEL).hasNo(LoopType.ANY))
						.isInstanceOf(AssertionError.class).hasMessageContaining(localized("ast.source.rejected"))
						.hasMessageContaining(StandardCharsets.UTF_8.toString());
	}

	/**
	 * Escapes an honest solution uses in literals, repeated letters u and an escape
	 * that a written backslash keeps as text all pass.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void acceptsTheEscapesOfHonestCode() throws IOException {
		AstSourceFiles.write(directory, "A.java",
				classWithLine("char c = '" + BACKSLASH + "u0000'; String t = \"" + BACKSLASH + "u00e4" + BACKSLASH
						+ "uuuu00fc\"; String b = \"\"\"\n      " + BACKSLASH + "u00f6\n      \"\"\"; // " + BACKSLASH
						+ BACKSLASH + "u000a for (;;) { }"));

		assertThatCode(
				() -> UnwantedNodesAssert.assertThatSourcesIn(directory).withLanguageLevel(LEVEL).hasNo(LoopType.ANY))
						.doesNotThrowAnyException();
		assertThatCode(
				() -> UnwantedRecursionAssert.assertThatSourcesIn(directory).withLanguageLevel(LEVEL).hasNoRecursion())
						.doesNotThrowAnyException();
	}

	/**
	 * A loop after an escaped line break is reported where it stands in the file as
	 * written.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void reportsALoopBehindAnEscapeAtItsPlaceInTheFile() throws IOException {
		String line = "// " + ESCAPED_LINE_BREAK + " for (;;) { }";
		AstSourceFiles.write(directory, "A.java", classWithLine(line));
		int column = ("    int s = 0; " + line).indexOf("for") + 1;

		assertThatThrownBy(
				() -> UnwantedNodesAssert.assertThatSourcesIn(directory).withLanguageLevel(LEVEL).hasNo(LoopType.ANY))
						.isInstanceOf(AssertionError.class).hasMessageContaining(localized("ast.method.has_no"))
						.hasMessageContaining(localized("ast.check.has_begin_end", 3, column));
	}

	/**
	 * A recursive call after an escaped line break is part of the call graph, and a
	 * file the two readings disagree on fails both recursion checks.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void readsRecursionBehindAnEscapeAndRefusesADisagreement() throws IOException {
		AstSourceFiles.write(directory, "hidden/p/A.java",
				"package p;\nclass A {\n  void a() { // " + ESCAPED_LINE_BREAK + " a();\n  }\n}\n");
		AstSourceFiles.write(directory, "disagreed/p/A.java", "package p;\nclass A {\n  void a() { // "
				+ ESCAPED_BACKSLASH + BACKSLASH + ESCAPED_LINE_BREAK + " a();\n  }\n}\n");

		assertThatThrownBy(() -> UnwantedRecursionAssert.assertThatSourcesIn(directory.resolve("hidden"))
				.withLanguageLevel(LEVEL).hasNoRecursion()).isInstanceOf(AssertionError.class)
						.hasMessageContaining(localized("ast.method.has_no"));
		for (boolean wanted : List.of(true, false)) {
			UnwantedRecursionAssert check = UnwantedRecursionAssert.assertThatSourcesIn(directory.resolve("disagreed"))
					.withLanguageLevel(LEVEL);
			assertThatThrownBy(() -> {
				if (wanted) {
					check.hasRecursion();
				} else {
					check.hasNoRecursion();
				}
			}).isInstanceOf(AssertionError.class).hasMessageContaining(localized("ast.source.rejected"));
		}
	}

	/**
	 * A call into another file whose method name and hidden call are both escaped
	 * closes the cycle, because types are looked up in the checked files.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void followsACallIntoAnotherFileWithEscapedNames() throws IOException {
		AstSourceFiles.write(directory, "p/A.java", "package p;\nclass A {\n  static void a() { B.b(); }\n}\n");
		AstSourceFiles.write(directory, "p/B.java", "package p;\nclass B {\n  static void " + BACKSLASH
				+ "u0062() { // " + ESCAPED_LINE_BREAK + " A.a();\n  }\n}\n");

		assertThatThrownBy(
				() -> UnwantedRecursionAssert.assertThatSourcesIn(directory).withLanguageLevel(LEVEL).hasNoRecursion())
						.isInstanceOf(AssertionError.class).hasMessageContaining(localized("ast.method.has_no"));
	}

	/**
	 * A name holding a character the compiler leaves out of names, such as a soft
	 * hyphen inside a keyword or a method name, is refused by both checks.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void refusesNamesWithCharactersTheCompilerLeavesOut() throws IOException {
		String softHyphen = String.valueOf((char) 0x00AD);
		AstSourceFiles.write(directory, "loop/A.java", classWithLine("wh" + softHyphen + "ile (s < 1) { s++; }"));
		AstSourceFiles.write(directory, "recursion/p/A.java", "package p;\nclass A {\n  void foo(int k) { bar(k); }\n"
				+ "  void bar(int k) { fo" + softHyphen + "o(k); }\n  void fo" + softHyphen + "o(long k) { }\n}\n");

		assertThatThrownBy(() -> UnwantedNodesAssert.assertThatSourcesIn(directory.resolve("loop"))
				.withLanguageLevel(LEVEL).hasNo(LoopType.ANY)).isInstanceOf(AssertionError.class)
						.hasMessageContaining(localized("ast.source.rejected"));
		assertThatThrownBy(() -> UnwantedRecursionAssert.assertThatSourcesIn(directory.resolve("recursion"))
				.withLanguageLevel(LEVEL).hasNoRecursion()).isInstanceOf(AssertionError.class)
						.hasMessageContaining(localized("ast.source.rejected"));
	}

	/**
	 * An emoji joined by a zero width joiner in a string is no name, so it passes.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void acceptsInvisibleCharactersOutsideNames() throws IOException {
		String family = new String(Character.toChars(0x1F468)) + (char) 0x200D + new String(Character.toChars(0x1F469));
		AstSourceFiles.write(directory, "A.java", classWithLine("String e = \"" + family + "\";"));

		assertThatCode(
				() -> UnwantedNodesAssert.assertThatSourcesIn(directory).withLanguageLevel(LEVEL).hasNo(LoopType.ANY))
						.doesNotThrowAnyException();
	}

	/**
	 * A percent sign in the path does not spoil the refusal message.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void keepsTheRefusalMessageForPathsWithAPercentSign() throws IOException {
		AstSourceFiles.write(directory, "x%d/A.java", classWithLine("// " + BACKSLASH + "uZZZZ"));

		assertThatThrownBy(() -> UnwantedNodesAssert.assertThatSourcesIn(directory.resolve("x%d"))
				.withLanguageLevel(LEVEL).hasNo(LoopType.ANY)).isInstanceOf(AssertionError.class)
						.hasMessageContaining(localized("ast.source.rejected")).hasMessageContaining("x%d");
	}

	/**
	 * What the Java compiler's own parser makes of a source.
	 *
	 * @param seesALoop   whether the method of the class holds a for loop
	 * @param hasProblems whether the compiler reported a problem
	 */
	private record Compiled(boolean seesALoop, boolean hasProblems) {

		/**
		 * Parses a source with the Java compiler, in memory.
		 *
		 * @param source the source
		 * @return what the compiler saw
		 * @throws IOException if the compiler fails to read the source
		 */
		static Compiled parse(String source) throws IOException {
			JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
			DiagnosticCollector<JavaFileObject> problems = new DiagnosticCollector<>();
			JavaFileObject file = new SimpleJavaFileObject(URI.create("string:///A.java"), JavaFileObject.Kind.SOURCE) {
				/**
				 * The source, as written.
				 *
				 * @param ignoreEncodingErrors unused, the text is already decoded
				 * @return the source
				 */
				@Override
				public CharSequence getCharContent(boolean ignoreEncodingErrors) {
					return source;
				}
			};
			JavacTask task = (JavacTask) compiler.getTask(null, null, problems, null, null, List.of(file));
			boolean loop = false;
			for (CompilationUnitTree unit : task.parse()) {
				for (var type : unit.getTypeDecls()) {
					for (var member : ((ClassTree) type).getMembers()) {
						if (member instanceof MethodTree method && method.getBody() != null) {
							loop |= method.getBody().getStatements().stream().anyMatch(ForLoopTree.class::isInstance);
						}
					}
				}
			}
			return new Compiled(loop, !problems.getDiagnostics().isEmpty());
		}
	}
}
