package de.tum.cit.ase.ares.api.architecture.java;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Collections;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import com.tngtech.archunit.core.domain.JavaClasses;

import de.tum.cit.ase.ares.api.architecture.java.archunit.TypeAnnotationDependencies;
import de.tum.cit.ase.ares.api.localization.Messages;

public class JavaArchitectureTestCaseTest {

	@Test
	void testParseErrorMessage_withSingleLine_throwsSecurityException() {
		// Test that parseErrorMessage throws SecurityException when there is only one
		// line in the message
		AssertionError error = new AssertionError("onlyOneLine");
		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error),
				"parseErrorMessage should throw SecurityException when messageParts length < 2");

		// The message should contain the localized error text
		assertTrue(
				(thrown.getMessage().contains("Ares Security Error")
						|| thrown.getMessage().contains("Ares Sicherheitsfehler"))
						&& thrown.getMessage().contains("onlyOneLine"),
				"Exception message should include localized error text and original message");
	}

	@Test
	void testParseErrorMessage_withTwoLines_throwsSecurityExceptionContainingIdentifier() {
		// Test that parseErrorMessage throws SecurityException when there are two lines
		// in the message, and that the exception message contains the extracted
		// identifier.
		String message = "Rule violated 'TestIdentifier' details\nSecond line explanation";
		AssertionError error = new AssertionError(message);
		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error),
				"parseErrorMessage should throw SecurityException when messageParts length >= 2");
		assertTrue(thrown.getMessage().contains("TestIdentifier"),
				"Exception message should include extracted identifier from the first line");
	}

	/**
	 * The refusal names the method the student wrote, not the method AspectJ made
	 * for an around advice, also when the report lists that one first.
	 */
	@Test
	void theRefusalNamesTheWrittenMethodNotTheWovenOne() {
		AssertionError error = new AssertionError("Rule 'Manipulates threads' was violated (2 times):\n"
				+ "Method <a.A.execute_aroundBody0(java.lang.Runnable)> accesses <java.util.concurrent.Executor.execute(java.lang.Runnable)>\n"
				+ "Method <a.A.feed()> calls method <a.A.execute_aroundBody1$advice(java.lang.Runnable)> in (A.java:3) transitively accesses <java.util.concurrent.Executor.execute(java.lang.Runnable)> by [a.A.execute_aroundBody1$advice(java.lang.Runnable)->a.A.execute_aroundBody0(java.lang.Runnable)]");

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error));

		assertTrue(thrown.getMessage().contains("a.A.feed()"), thrown::getMessage);
		assertTrue(thrown.getMessage().contains("java.util.concurrent.Executor.execute"), thrown::getMessage);
		assertFalse(thrown.getMessage().contains("_aroundBody"), thrown::getMessage);
	}

	/**
	 * A call that reaches the forbidden API through another method of the student
	 * is reported with the API, not with that method.
	 */
	@Test
	void theRefusalNamesTheForbiddenApiBehindTheStudentsOwnMethod() {
		AssertionError error = new AssertionError("Rule 'Accesses file system' was violated (1 times):\n"
				+ "Method <a.Main.main()> calls method <a.Store.write()> in (Main.java:3) transitively accesses <java.io.File.delete()> by [a.Store.write()->a.Store.clean()]");

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error));

		assertTrue(thrown.getMessage().contains("a.Main.main()"), thrown::getMessage);
		assertTrue(thrown.getMessage().contains("java.io.File.delete()"), thrown::getMessage);
		assertFalse(thrown.getMessage().contains("a.Store"), thrown::getMessage);
	}

	/**
	 * Any other report keeps its second name as the target: a direct call as
	 * ArchUnit words it, and a WALA report in both languages, which ends in the
	 * caller.
	 *
	 * @param detail the detail line of the report
	 */
	@ParameterizedTest
	@ValueSource(strings = {
			"Method <a.Main.main()> calls method <java.io.File.delete()> in (Main.java:3) accesses <java.io.File.delete()>",
			"Method <a.Main.main()> calls method <java.io.File.delete()> in (File.java:9) accesses <a.Entry.start()>",
			"Methode <a.Main.main()> ruft Methode <java.io.File.delete()> in (File.java:9) auf und greift auf <a.Entry.start()> zu" })
	void theRefusalKeepsTheTargetOfAnyOtherCall(String detail) {
		AssertionError error = new AssertionError("Rule 'Accesses file system' was violated (1 times):\n" + detail);

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error));

		assertTrue(thrown.getMessage().contains("a.Main.main()"), thrown::getMessage);
		assertTrue(thrown.getMessage().contains("java.io.File.delete()"), thrown::getMessage);
		assertFalse(thrown.getMessage().contains("a.Entry"), thrown::getMessage);
	}

	@Test
	void testWriteArchitectureTestCase_invalidMode_throwsSecurityException() {
		// Create a minimal JavaArchitectureTestCase using builder, with null
		// javaClasses to cause NullPointerException in build.
		assertThrows(NullPointerException.class, () -> {
			JavaArchitectureTestCase.builder()
					.javaArchitectureTestCaseSupported(JavaArchitectureTestCaseSupported.PACKAGE_IMPORT)
					.allowedPackages(Collections.emptySet()).javaClasses(null).build();
		}, "Builder should throw NullPointerException when javaClasses is null");
	}

	@Test
	void testWriteArchitectureTestCase_modeNotSupported_throwsSecurityException() {
		// This test checks the unsupported mode branch with valid instance but
		// unsupported mode.
		JavaClasses mockJavaClasses = Mockito.mock(JavaClasses.class);
		JavaArchitectureTestCase instance = JavaArchitectureTestCase.builder()
				.javaArchitectureTestCaseSupported(JavaArchitectureTestCaseSupported.PACKAGE_IMPORT)
				.allowedPackages(Collections.emptySet()).javaClasses(mockJavaClasses).build();
		assertThrows(SecurityException.class, () -> instance.writeArchitectureTestCase("UNSUPPORTED", "AOP"),
				"writeArchitectureTestCase should throw SecurityException for unsupported modes");
	}

	@Test
	void testExecuteArchitectureTestCase_invalidMode_throwsSecurityException() {
		// This test checks that executeArchitectureTestCase throws SecurityException
		// for unsupported mode.
		JavaClasses mockJavaClasses = Mockito.mock(JavaClasses.class);
		JavaArchitectureTestCase instance = JavaArchitectureTestCase.builder()
				.javaArchitectureTestCaseSupported(JavaArchitectureTestCaseSupported.PACKAGE_IMPORT)
				.allowedPackages(Collections.emptySet()).javaClasses(mockJavaClasses).build();
		assertThrows(SecurityException.class, () -> instance.executeArchitectureTestCase("INVALID", "AOP"),
				"executeArchitectureTestCase should throw SecurityException for invalid mode");
	}

	@Test
	void testBuilder_missingFields_throwsException() {
		// Test that the builder throws NullPointerException if required fields are
		// missing, such as javaArchitectureTestCaseSupported.
		assertThrows(
				NullPointerException.class, () -> JavaArchitectureTestCase.builder()
						.allowedPackages(Collections.emptySet()).javaClasses(null).build(),
				"Builder should throw NullPointerException if required fields are missing");
	}

	/**
	 * A forbidden import is reported as a blocked action, with the forbidden class
	 * as its target, so the feedback level applies to it as to every other one.
	 */
	@Test
	void aPackageImportDenialIsABlockedAction() {
		AssertionError error = new AssertionError(
				"Architecture Violation [Priority: MEDIUM] - Rule 'Imports forbidden packages' was violated (1 times):\n"
						+ "Class <com.example.Test> depends on <java.io.File> in (Test.java:0)");
		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error));
		AresSecurityViolation violation = assertInstanceOf(AresSecurityViolation.class, thrown);
		assertEquals("import", violation.action());
		assertEquals("java.io.File", violation.target());
	}

	/**
	 * A cached blocked action is rebuilt with its action and target, and a failure
	 * that is not a blocked action has no cached form.
	 */
	@Test
	void aCachedViolationKeepsItsActionAndTarget() {
		AssertionError error = new AssertionError(
				"Architecture Violation [Priority: MEDIUM] - Rule 'Imports forbidden packages' was violated (1 times):\n"
						+ "Class <com.example.Test> depends on <java.io.File> in (Test.java:0)");
		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error));
		String cached = JavaArchitectureTestCase.cachedFormOf(thrown).orElseThrow();
		AresSecurityViolation rebuilt = assertInstanceOf(AresSecurityViolation.class,
				JavaArchitectureTestCase.violationFromMessage(cached));
		assertEquals("import", rebuilt.action());
		assertEquals("java.io.File", rebuilt.target());
		assertEquals(thrown.getMessage(), rebuilt.getMessage());
		assertTrue(JavaArchitectureTestCase.cachedFormOf(new SecurityException("call graph failed")).isEmpty());
	}

	/**
	 * Only the AspectJ check gets a blocked action for a call it could not see; any
	 * other caller gets a plain exception with the message.
	 */
	@Test
	void anUnobservableCallOfAnotherCallerIsAPlainException() {
		SecurityException created = JavaArchitectureTestCase.unobservableCall("java.io.File.delete()", "text");
		assertEquals(SecurityException.class, created.getClass());
		assertEquals("text", created.getMessage());
	}

	/**
	 * Two forbidden classes imported by one class are both named, together with
	 * that class.
	 */
	@Test
	void testParseErrorMessage_withPackageImportViolation_extractsForbiddenClasses() {
		String message = "Architecture Violation [Priority: MEDIUM] - Rule 'Imports forbidden packages' was violated (2 times):\n"
				+ "Class <com.example.Test> depends on <java.io.File> in (Test.java:0)\n"
				+ "Class <com.example.Test> depends on <java.nio.file.Path> in (Test.java:0)";
		AssertionError error = new AssertionError(message);
		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error),
				"parseErrorMessage should throw SecurityException for package import violations");
		assertEquals(Messages.localized("security.archunit.package.import.violation.plural", "com.example.Test",
				"java.io.File, java.nio.file.Path"), thrown.getMessage());
	}

	/**
	 * An import report naming no imported class is passed on whole rather than as a
	 * refusal naming a made-up one.
	 */
	@Test
	void testParseErrorMessage_withPackageImportViolationNamingNoClass_passesTheReportOn() {
		String message = "Architecture Violation [Priority: MEDIUM] - Rule 'Imports forbidden packages' was violated (1 times):\n"
				+ "Class <com.example.Test> depends on something in (Test.java:0)";
		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(new AssertionError(message)));
		assertEquals(Messages.localized("security.archunit.illegal.execution", message), thrown.getMessage());
	}

	/**
	 * An ArchUnit array parameter, written as a JVM descriptor, is reported as a
	 * source type, with parameters split by {@code ", "} as WALA reports them.
	 */
	@Test
	void testParseErrorMessage_withArrayParameter_writesTheSourceType() {
		String message = "Architecture Violation [Priority: MEDIUM] - Rule 'Accesses file system' was violated (1 times):\n"
				+ "Method <com.example.Sender.send([Ljava.lang.String;, int)> "
				+ "calls method <java.nio.file.Files.write(java.nio.file.Path, [B, [Ljava.nio.file.OpenOption;)> "
				+ "in (Sender.java:1)";
		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(new AssertionError(message)));
		String expected = Messages.localized("security.archunit.violation.error",
				"com.example.Sender.send(java.lang.String[], int)",
				Messages.localized("security.archunit.action.file.system.access"),
				"java.nio.file.Files.write(java.nio.file.Path, byte[], java.nio.file.OpenOption[])",
				"com.example.Sender");
		assertEquals(expected, thrown.getMessage());
	}

	/**
	 * The British rule label is turned into the lower-case action and never leaks
	 * into the message unchanged.
	 */
	@Test
	void testParseErrorMessage_withBritishSerializationRule_normalisesAction() {
		String message = "Architecture Violation [Priority: MEDIUM] - Rule 'Serialises objects' was violated (1 time):\n"
				+ "Method <com.example.Test.serialize()> calls method <java.io.ObjectOutputStream.writeObject(java.lang.Object)>";
		AssertionError error = new AssertionError(message);

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error));

		String action = Messages.localized("security.archunit.action.serialize");
		assertTrue(thrown.getMessage().contains(action),
				() -> "Exception message should use the normalised serialisation action: " + thrown.getMessage());
		assertFalse(thrown.getMessage().contains("Serialises objects"),
				() -> "Exception message must not leak the original capitalised rule label: " + thrown.getMessage());
	}

	@Test
	void testParseErrorMessage_callerWithQualifiedParameterType_namesTheDeclaringType() {
		// A caller rendered with a fully qualified parameter type ends in a dot of its
		// own. The declaring type must be taken from the part before the parameter
		// list, otherwise the reported caller is cut inside that list.
		String message = "Architecture Violation [Priority: MEDIUM] - Rule 'Accesses file system' was violated (1 times):\n"
				+ "Method <com.example.Sender.sendWithDataOutputStream(java.lang.String)> "
				+ "calls method <java.io.DataOutputStream.writeUTF(java.lang.String)> in (Sender.java:1)";
		AssertionError error = new AssertionError(message);
		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error),
				"parseErrorMessage should throw SecurityException for a file system violation");
		// Compared against the localized message for the whole expected parse, so the
		// assertion holds in any locale and pins every argument rather than a suffix.
		String expected = Messages.localized("security.archunit.violation.error",
				"com.example.Sender.sendWithDataOutputStream(java.lang.String)",
				Messages.localized("security.archunit.action.file.system.access"),
				"java.io.DataOutputStream.writeUTF(java.lang.String)", "com.example.Sender");
		assertEquals(expected, thrown.getMessage(),
				"The declaring type should be reported without cutting inside the parameter list");
	}

	@Test
	void testParseErrorMessage_callerWithEmptyParameterList_namesTheDeclaringType() {
		// The shape the ArchUnit path produces, kept as a regression guard: an empty
		// parameter list carries no dot, so this spelling was already handled and must
		// keep reporting the same declaring type.
		String message = "Architecture Violation [Priority: MEDIUM] - Rule 'Accesses network' was violated (1 times):\n"
				+ "Method <com.example.Sender.send()> calls method <java.net.Socket.connect()> in (Sender.java:1)";
		AssertionError error = new AssertionError(message);
		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error),
				"parseErrorMessage should throw SecurityException for a network violation");
		String expected = Messages.localized("security.archunit.violation.error", "com.example.Sender.send()",
				Messages.localized("security.archunit.action.network.access"), "java.net.Socket.connect()",
				"com.example.Sender");
		assertEquals(expected, thrown.getMessage(), "The declaring type should be reported unchanged");
	}

	/**
	 * The base class writes a file by building a subclass and asking it. Both
	 * branches used to build that subclass without the supervised scope, and a
	 * generated file carrying no scope refuses to be written at all, so both
	 * supported modes threw here. Nothing noticed, because the production path
	 * converts through {@code ArchitectureMode} and never reaches these branches.
	 * These two pin that the scope reaches the delegate.
	 */
	@Test
	void testWriteArchitectureTestCase_archunit_carriesTheSupervisedScopeIntoTheDelegate() {
		JavaClasses mockJavaClasses = Mockito.mock(JavaClasses.class);
		Mockito.when(mockJavaClasses.iterator()).thenReturn(Collections.emptyIterator());
		JavaArchitectureTestCase instance = JavaArchitectureTestCase.builder()
				.javaArchitectureTestCaseSupported(JavaArchitectureTestCaseSupported.PACKAGE_IMPORT)
				.allowedPackages(Collections.emptySet()).javaClasses(mockJavaClasses)
				.supervisedPackage("de.tum.cit.aet").supervisedScopeWasDerived(false).build();

		String written = instance.writeArchitectureTestCase("ARCHUNIT", "");

		assertTrue(written.contains("JavaArchunitSupervisedClasses.pinned(\"de.tum.cit.aet\")"),
				"the delegate must be given the scope, or the generated file analyses nothing: " + written);
	}

	@Test
	void testWriteArchitectureTestCase_wala_carriesTheSupervisedScopeIntoTheDelegate() {
		JavaClasses mockJavaClasses = Mockito.mock(JavaClasses.class);
		Mockito.when(mockJavaClasses.iterator()).thenReturn(Collections.emptyIterator());
		// The emitted call graph is a literal expression built at the generated test's
		// own runtime, so nothing here reads this object.
		JavaArchitectureTestCase instance = JavaArchitectureTestCase.builder()
				.javaArchitectureTestCaseSupported(JavaArchitectureTestCaseSupported.PACKAGE_IMPORT)
				.allowedPackages(Collections.emptySet()).javaClasses(mockJavaClasses)
				.callGraph(Mockito.mock(com.ibm.wala.ipa.callgraph.CallGraph.class)).supervisedPackage("de.tum.cit.aet")
				.supervisedScopeWasDerived(false).build();

		String written = instance.writeArchitectureTestCase("WALA", "");

		assertTrue(written.contains("JavaArchunitSupervisedClasses.pinned(\"de.tum.cit.aet\")"),
				"the delegate must be given the scope, or the generated file analyses nothing: " + written);
	}

	/**
	 * Parses a violation whose first line names the file-system rule and whose
	 * second line is the given detail, and returns the message that was thrown.
	 */
	private static String parseFileSystemDetail(String detail) {
		String rule = Messages.localized("security.architecture.file.system.access");
		String message = "Architecture Violation [Priority: MEDIUM] - Rule '" + rule + "' was violated (1 times):\n"
				+ detail;
		return assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(new AssertionError(message))).getMessage();
	}

	/**
	 * Builds the message the parser is expected to throw for a file-system rule.
	 */
	private static String expectedFileSystemMessage(String caller, String target, String parent) {
		return Messages.localized("security.archunit.violation.error", caller,
				Messages.localized("security.archunit.action.file.system.access"), target, parent);
	}

	/** A marker at the very start of the message names the class between angles. */
	@Test
	void reportsTheClassWhoseTypeAnnotationsWereUnreadable() {
		AssertionError error = new AssertionError(TypeAnnotationDependencies.UNREADABLE_MARKER + " <a.B>: x");

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error));

		assertEquals(Messages.localized("security.archunit.type.annotation.unreadable", "a.B"), thrown.getMessage());
	}

	/** A marker with no opening angle leaves the class unknown. */
	@Test
	void reportsAnUnknownClassWhenTheMarkerHasNoOpeningAngle() {
		AssertionError error = new AssertionError(TypeAnnotationDependencies.UNREADABLE_MARKER + " a.B: x");

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error));

		assertEquals(Messages.localized("security.archunit.type.annotation.unreadable", "unknown class"),
				thrown.getMessage());
	}

	/**
	 * A marker with an opening angle but no closing one leaves the class unknown.
	 */
	@Test
	void reportsAnUnknownClassWhenTheMarkerHasNoClosingAngle() {
		AssertionError error = new AssertionError(TypeAnnotationDependencies.UNREADABLE_MARKER + " <a.B: x");

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(error));

		assertEquals(Messages.localized("security.archunit.type.annotation.unreadable", "unknown class"),
				thrown.getMessage());
	}

	/**
	 * Bytecode allows brackets and commas inside a class name, where the report no
	 * longer shows which part is the class. Such a name is shown whole, and leaves
	 * no target a hint could offer.
	 */
	@Test
	void showsAnUnusualNameWholeAndOffersNoTarget() {
		AresSecurityViolation bracket = importRefusalOf(
				"Method <com.example.Test.m()> calls method <foreign.Odd(Name.m(int, java.lang.String)> in (Test.java:3)");
		AresSecurityViolation constructor = importRefusalOf(
				"Method <com.example.Test.m()> calls constructor <foreign.Plain$Inner.<init>(int)> in (Test.java:3)");
		AresSecurityViolation comma = importRefusalOf(
				"Field <com.example.Test.f> has type <foreign.A, B> in (Test.java:0)");

		AresSecurityViolation parameter = importRefusalOf(
				"Method <com.example.Test.m()> calls method <foreign.Plain.m(other.Odd(Name)> in (Test.java:3)");

		AresSecurityViolation field = importRefusalOf(
				"Method <com.example.Test.m()> gets field <foreign.Odd(Name.VALUE> in (Test.java:3)");

		assertEquals("unknown package", field.target());
		assertTrue(field.getMessage().contains("foreign.Odd(Name"), field.getMessage());
		assertEquals("unknown package", bracket.target());
		assertTrue(bracket.getMessage().contains("foreign.Odd(Name.m("), bracket.getMessage());
		assertEquals("unknown package", parameter.target());
		assertTrue(parameter.getMessage().contains("foreign.Plain.m(other.Odd(Name)"), parameter.getMessage());
		assertEquals("foreign.Plain$Inner", constructor.target());
		assertEquals("unknown package", comma.target());
		assertTrue(comma.getMessage().contains("foreign.A, B"), comma.getMessage());
	}

	/**
	 * A class whose name starts in lower case is named like any other, since the
	 * wording of the line, not the letter case, tells a class from a member.
	 */
	@Test
	void namesAClassInLowerCase() {
		String rule = Messages.localized("security.architecture.package.import");
		String message = "Architecture Violation [Priority: MEDIUM] - Rule '" + rule + "' was violated (1 times):\n"
				+ "Class <a.B> depends on <a.b.c> in (B.java:0)";

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(new AssertionError(message)));

		assertEquals(Messages.localized("security.archunit.package.import.violation", "a.B", "a.b.c"),
				thrown.getMessage());
	}

	/** With no keyword before the target, the first angle names the caller. */
	@Test
	void takesTheCallerFromTheFirstAngleWhenNoKeywordNamesIt() {
		String thrown = parseFileSystemDetail("<a.B.m()> calls method <x.Y.z()> in (B.java:1)");

		assertEquals(expectedFileSystemMessage("a.B.m()", "x.Y.z()", "a.B"), thrown);
	}

	/** With no keyword before the target, the last angle names the target. */
	@Test
	void takesTheTargetFromTheLastAngleWhenNoKeywordNamesIt() {
		String thrown = parseFileSystemDetail("Method <a.B.m()> touches <x.Y.z()> in (B.java:1)");

		assertEquals(expectedFileSystemMessage("a.B.m()", "x.Y.z()", "a.B"), thrown);
	}

	/** A single angle serves as caller and as target. */
	@Test
	void usesASingleAngleForBothSides() {
		String thrown = parseFileSystemDetail("touches <x.Y.z()> in (B.java:1)");

		assertEquals(expectedFileSystemMessage("x.Y.z()", "x.Y.z()", "x.Y"), thrown);
	}

	/** A target found by its keyword is kept when a later angle also exists. */
	@Test
	void keepsTheKeywordTargetWhenTheCallerCameFromTheFallback() {
		String thrown = parseFileSystemDetail("<a.B.m()> calls method <x.Y.z()> via <p.Q.r()> in (B.java:1)");

		assertEquals(expectedFileSystemMessage("a.B.m()", "x.Y.z()", "a.B"), thrown);
	}

	/** The declaring type is cut before the parameter list, at the last dot. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "(x)|(x)", "(a.b)|(a.b)", "a.B.m(.x)|a.B", ".(x)|''", ".m|''" })
	void takesTheDeclaringTypeFromBeforeTheParameterList(String caller, String expectedParent) {
		String thrown = parseFileSystemDetail("Method <" + caller + "> calls method <x.Y.z()> in (B.java:1)");

		assertEquals(expectedFileSystemMessage(caller, "x.Y.z()", expectedParent), thrown);
	}

	/**
	 * In an import report, a line naming fewer than two things is skipped, and a
	 * stray closing bracket between the names does not hide the second name.
	 */
	@Test
	void testParseErrorMessage_withImportNoise_readsTheNamesAroundIt() {
		String message = "Architecture Violation [Priority: MEDIUM] - Rule 'Imports forbidden packages' was violated (2 times):\n"
				+ "Only <com.example.Lonely> is named here\n"
				+ "Class <com.example.Test> > depends on <java.io.File> in (Test.java:0)";
		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(new AssertionError(message)));
		assertEquals(
				Messages.localized("security.archunit.package.import.violation", "com.example.Test", "java.io.File"),
				thrown.getMessage());
	}

	/**
	 * A WALA test cannot be written for a blank supervised scope, since the written
	 * test would analyse nothing.
	 */
	@Test
	void testWriteArchitectureTestCase_wala_refusesABlankScope() {
		JavaClasses mockJavaClasses = Mockito.mock(JavaClasses.class);
		Mockito.when(mockJavaClasses.iterator()).thenReturn(Collections.emptyIterator());
		JavaArchitectureTestCase instance = JavaArchitectureTestCase.builder()
				.javaArchitectureTestCaseSupported(JavaArchitectureTestCaseSupported.PACKAGE_IMPORT)
				.allowedPackages(Collections.emptySet()).javaClasses(mockJavaClasses)
				.callGraph(Mockito.mock(com.ibm.wala.ipa.callgraph.CallGraph.class)).supervisedPackage(" ")
				.supervisedScopeWasDerived(false).build();

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> instance.writeArchitectureTestCase("WALA", ""));
		assertEquals(Messages.localized("security.architecture.scope.missing"), thrown.getMessage());
	}

	/**
	 * A dependency on an array type names the array's element type, not the JVM's
	 * array notation.
	 */
	@Test
	void namesTheElementTypeOfAnArray() {
		String rule = Messages.localized("security.architecture.package.import");
		String message = "Architecture Violation [Priority: MEDIUM] - Rule '" + rule + "' was violated (1 times):\n"
				+ "Method <a.B.m([Ljava.io.File;)> has parameter of type <[Ljava.io.File;> in (B.java:0)";

		SecurityException thrown = assertThrows(SecurityException.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(new AssertionError(message)));

		assertEquals(Messages.localized("security.archunit.package.import.violation", "a.B", "java.io.File"),
				thrown.getMessage());
	}

	/**
	 * An annotated parameter is reported with its type before its method. The
	 * refusal names the class of the method, not the package of that type.
	 */
	@Test
	void namesTheClassOfAnAnnotatedParameter() {
		AresSecurityViolation refusal = importRefusalOf(
				"Parameter <java.lang.String> of method <com.example.Test.m(java.lang.String)> is annotated with <foreign.Mark> in (Test.java:0)");

		assertEquals(
				Messages.localized("security.archunit.package.import.violation", "com.example.Test", "foreign.Mark"),
				refusal.getMessage());
	}

	/**
	 * An interface that extends a forbidden one is reported with its own name. The
	 * refusal names that interface, not its package.
	 */
	@Test
	void namesAnInterfaceThatExtendsAForbiddenOne() {
		AresSecurityViolation refusal = importRefusalOf(
				"Interface <com.example.Test> extends interface <foreign.Mark> in (Test.java:0)");

		assertEquals(
				Messages.localized("security.archunit.package.import.violation", "com.example.Test", "foreign.Mark"),
				refusal.getMessage());
	}

	/**
	 * Has an import report of one line parsed.
	 *
	 * @param line the report line
	 * @return the refusal
	 */
	private static AresSecurityViolation importRefusalOf(String line) {
		String message = "Architecture Violation [Priority: MEDIUM] - Rule '"
				+ Messages.localized("security.architecture.package.import") + "' was violated (1 times):\n" + line;
		return assertThrows(AresSecurityViolation.class,
				() -> JavaArchitectureTestCase.parseErrorMessage(new AssertionError(message)));
	}
}
