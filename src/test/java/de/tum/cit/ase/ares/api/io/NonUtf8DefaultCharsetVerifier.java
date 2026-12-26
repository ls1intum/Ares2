package de.tum.cit.ase.ares.api.io;

import java.io.PrintStream;
import java.io.PrintWriter;
import java.net.URL;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;

import de.tum.cit.ase.ares.api.structural.StructuralTestProvider;

public final class NonUtf8DefaultCharsetVerifier extends StructuralTestProvider {

	private NonUtf8DefaultCharsetVerifier() {
	}

	public static void main(String[] arguments) throws Exception {
		if (!"tr-TR".equals(Locale.getDefault().toLanguageTag())) {
			throw new AssertionError("Verifier did not start under the requested Turkish default locale");
		}
		IOTester tester = IOTester.installNew(false, 1_000);
		try {
			System.out.println("Grüße €");
			if (!tester.out().getLinesAsString().equals(java.util.List.of("Grüße €"))) {
				throw new AssertionError("IOTester did not preserve UTF-8 output");
			}
		} finally {
			IOTester.uninstallCurrent();
		}
		if (printStreamsTellTheirCharset()) {
			checkWrappersWithoutCharsetStayUtf8();
		}
		URL oracle = NonUtf8DefaultCharsetVerifier.class.getResource("non-utf8-default-oracle.json");
		JsonNode parsed = retrieveStructureOracleJSON(oracle);
		if (!"Grüße €".equals(parsed.get(0).get("label").asText())) {
			throw new AssertionError("Structural oracle was not decoded as UTF-8");
		}
	}

	/**
	 * Tells whether this Java version lets a wrapper take the charset of the print
	 * stream it wraps, which Java does from version 18 on.
	 *
	 * @return true if print streams tell their charset
	 */
	private static boolean printStreamsTellTheirCharset() {
		return Arrays.stream(PrintStream.class.getMethods()).anyMatch(method -> "charset".equals(method.getName()));
	}

	/**
	 * Wraps the standard output without naming a charset, as student code may, and
	 * checks that the capture still receives the text as UTF-8. The wrappers take
	 * the charset of the permanent stream, so it must be UTF-8 and not the default.
	 */
	private static void checkWrappersWithoutCharsetStayUtf8() {
		IOTester tester = IOTester.installNew(false, 1_000);
		try {
			new PrintWriter(System.out, true).println("Grüße €");
			new PrintStream(System.out, true).println("Grüße €");
			if (!tester.out().getLinesAsString().equals(List.of("Grüße €", "Grüße €"))) {
				throw new AssertionError("A wrapper without a charset did not write UTF-8");
			}
		} finally {
			IOTester.uninstallCurrent();
		}
	}
}
