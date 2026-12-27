package de.tum.cit.ase.ares.api.ast.model;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

import org.apiguardian.api.API;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParseStart;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.Position;
import com.github.javaparser.Problem;
import com.github.javaparser.Providers;
import com.github.javaparser.TokenRange;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.expr.Name;
import com.github.javaparser.ast.expr.SimpleName;

/**
 * Reads a student's Java file into an abstract syntax tree only when the tree
 * shows what the Java compiler builds. A file whose Unicode escapes the parser
 * would read differently, or that does not parse, is refused.
 */
@API(status = API.Status.INTERNAL)
public final class JavaSourceReader {

	/**
	 * Not instantiable: it only offers static methods.
	 *
	 * @throws SecurityException always
	 */
	private JavaSourceReader() {
		throw new SecurityException(localized("ast.hide.implicit.constructor"));
	}

	/**
	 * Reads one file once, checks that text and parses exactly it, with a copy of
	 * the settings that translates escapes. Positions point into the file.
	 *
	 * @param file     the file, as the check reached it
	 * @param settings the parser settings to copy, never changed
	 * @return the abstract syntax tree of the file
	 * @throws IOException                 if the file cannot be read
	 * @throws SourceFileRejectedException if the check cannot read it like the
	 *                                     compiler
	 */
	public static CompilationUnit parse(Path file, ParserConfiguration settings) throws IOException {
		Charset encoding = settings.getCharacterEncoding();
		String source = decode(file, Files.readAllBytes(file), encoding);
		int difference = UnicodeEscapes.asTheCompilerReadsIt(file, source)
				.firstDifferenceFrom(UnicodeEscapes.asTheParserReadsIt(source));
		if (difference >= 0) {
			throw SourceFileRejectedException.at(file, source, difference, "ast.source.escape");
		}
		ParseResult<CompilationUnit> result = new JavaParser(copyWithEscapes(settings))
				.parse(ParseStart.COMPILATION_UNIT, Providers.provider(source));
		if (!result.isSuccessful() || result.getResult().isEmpty()) {
			throw unparsable(file, result);
		}
		CompilationUnit unit = result.getResult().get();
		refuseInvisibleCharactersInNames(file, unit);
		unit.setStorage(file, encoding);
		return unit;
	}

	/**
	 * Refuses a file with a name holding a character the compiler leaves out of
	 * names, such as a soft hyphen: the compiler then reads another name, or even a
	 * keyword, than the parser.
	 *
	 * @param file the file, as the check reached it
	 * @param unit its abstract syntax tree
	 * @throws SourceFileRejectedException if such a name is found
	 */
	private static void refuseInvisibleCharactersInNames(Path file, CompilationUnit unit) {
		Stream.concat(unit.findAll(SimpleName.class).stream().map(name -> Map.entry(name, name.getIdentifier())),
				unit.findAll(Name.class).stream().map(name -> Map.entry(name, name.getIdentifier())))
				.filter(entry -> entry.getValue().chars().anyMatch(Character::isIdentifierIgnorable)).findFirst()
				.ifPresent(entry -> {
					Position begin = entry.getKey().getBegin().orElse(Position.HOME);
					throw new SourceFileRejectedException(
							localized("ast.source.identifier", file, begin.line, begin.column));
				});
	}

	/**
	 * The bytes of a file as text, refusing bytes that are not valid in the
	 * encoding instead of replacing them.
	 *
	 * @param file     the file, named in a refusal
	 * @param bytes    its bytes
	 * @param encoding the encoding the build reads it in
	 * @return the text
	 * @throws SourceFileRejectedException if the bytes are not valid text
	 */
	private static String decode(Path file, byte[] bytes, Charset encoding) {
		try {
			return encoding.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
					.onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
		} catch (CharacterCodingException e) {
			throw new SourceFileRejectedException(localized("ast.source.encoding", file, encoding));
		}
	}

	/**
	 * A copy of the settings that keeps every one of them, the symbol resolver
	 * included, and turns on escape translation.
	 *
	 * @param settings the settings to copy
	 * @return the copy
	 */
	private static ParserConfiguration copyWithEscapes(ParserConfiguration settings) {
		ParserConfiguration copy = new ParserConfiguration().setLanguageLevel(settings.getLanguageLevel())
				.setCharacterEncoding(settings.getCharacterEncoding()).setTabSize(settings.getTabSize())
				.setAttributeComments(settings.isAttributeComments())
				.setDoNotAssignCommentsPrecedingEmptyLines(settings.isDoNotAssignCommentsPrecedingEmptyLines())
				.setIgnoreAnnotationsWhenAttributingComments(settings.isIgnoreAnnotationsWhenAttributingComments())
				.setStoreTokens(settings.isStoreTokens())
				.setLexicalPreservationEnabled(settings.isLexicalPreservationEnabled())
				.setDetectOriginalLineSeparator(settings.isDetectOriginalLineSeparator())
				.setPreprocessUnicodeEscapes(true);
		settings.getSymbolResolver().ifPresent(copy::setSymbolResolver);
		return copy;
	}

	/**
	 * The refusal of a file that does not parse, naming only the place of the first
	 * problem, never the parser's text, which could quote the file.
	 *
	 * @param file   the file, as the check reached it
	 * @param result the failed parse
	 * @return the refusal
	 */
	private static SourceFileRejectedException unparsable(Path file, ParseResult<CompilationUnit> result) {
		return result.getProblems().stream().findFirst().flatMap(Problem::getLocation).flatMap(TokenRange::toRange)
				.map(range -> new SourceFileRejectedException(
						localized("ast.source.unparsable", file, range.begin.line, range.begin.column)))
				.orElseGet(() -> new SourceFileRejectedException(localized("ast.source.unparsable.nowhere", file)));
	}
}
