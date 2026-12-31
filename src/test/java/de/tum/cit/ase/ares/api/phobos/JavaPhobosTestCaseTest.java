package de.tum.cit.ase.ares.api.phobos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.phobos.java.JavaPhobosTestCaseSupported;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkConnectionPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkListenerPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceLimitsPermission;

class JavaPhobosTestCaseTest {

	/**
	 * Each file permission has a section of its own, sorted and without repeats, as
	 * Phobos reads them. A created link counts as created.
	 */
	@Test
	void writesOneSectionPerFilePermission() {
		assertEquals("""
				[read]
				/a
				/b

				[execute]
				/e

				[write]
				/w

				[create]
				/c

				[create-symlink]
				/c

				[delete]
				/d

				""",
				written(new FilePermission("/b", true, false, false, false, false),
						new FilePermission("/a", true, false, false, false, false),
						new FilePermission("/a", true, false, false, false, false),
						new FilePermission("/e", false, false, false, true, false),
						new FilePermission("/w", false, true, false, false, false),
						new FilePermission("/c", false, false, true, false, false),
						new FilePermission("/d", false, false, false, false, true)));
	}

	/**
	 * Files may be moved only where one entry permits both creating and deleting,
	 * not where two entries for a path add up to it.
	 */
	@Test
	void permitsMovingOnlyWhereOneEntryCreatesAndDeletes() {
		assertTrue(written(new FilePermission("/both", false, false, true, false, true))
				.endsWith("[restructure]\n/both\n\n"));
		assertFalse(written(new FilePermission("/two", false, false, true, false, false),
				new FilePermission("/two", false, false, false, false, true)).contains("restructure"));
	}

	/** The path for every file is the root folder in Phobos. */
	@Test
	void writesEveryPathAsTheRootFolder() {
		assertEquals("[read]\n/\n\n", written(new FilePermission("*", true, false, false, false, false)));
	}

	/**
	 * A folder's right holds for everything below it, and Phobos refuses an entry
	 * that repeats only a part of it. Such an entry is left out, while a right the
	 * folder does not have stays, and so does a name that only begins alike.
	 */
	@Test
	void leavesOutWhatAFolderAboveAlreadyGrants() {
		assertEquals("""
				[read]
				/a
				/ab

				[execute]
				/a

				[write]
				/a/b

				""",
				written(new FilePermission("/a", true, false, false, true, false),
						new FilePermission("/a/b", true, true, false, false, false),
						new FilePermission("/a/b/c", true, false, false, true, false),
						new FilePermission("/ab", true, false, false, false, false)));
		assertEquals("[read]\n/\n\n", written(new FilePermission("*", true, false, false, false, false),
				new FilePermission("data", true, false, false, false, false)));
	}

	/** An entry that permits nothing leaves the configuration empty. */
	@Test
	void writesNothingForEntriesThatPermitNothing() {
		assertEquals("", written(FilePermission.createRestrictive("/a")));
		assertEquals("", written(NetworkPermission.createRestrictive("localhost", 80)));
	}

	/**
	 * Every permitted computer is written for both transports, port 0 as every port
	 * and an IPv6 address in brackets. Any one of the three rights of version 1
	 * opens the connection.
	 */
	@Test
	void writesEveryConnectionForBothTransports() {
		assertEquals("""
				[connect]
				allow *:443
				allow *:443 udp
				allow [2001:db8::1]:53
				allow [2001:db8::1]:53 udp
				allow example.org:65535
				allow example.org:65535 udp
				allow localhost:*
				allow localhost:* udp

				""",
				written(new NetworkPermission("localhost", 0, true, true, false),
						new NetworkPermission("example.org", 65535, false, false, true),
						new NetworkPermission("2001:db8::1", 53, false, true, false),
						new NetworkConnectionPermission("*", 443), new NetworkConnectionPermission("localhost", 0)));
	}

	/**
	 * A port of version 2 to wait on is written for both transports. What is served
	 * from outside gets a rule of its own, naming the addresses.
	 */
	@Test
	void writesThePortsToWaitOn() {
		assertEquals("""
				[bind]
				allow 0
				allow 0 udp
				allow 8080
				allow 8080 udp

				[accept]
				expose 18080 to 8080 from 192.0.2.0/24, 2001:db8::/32

				""", written(new NetworkListenerPermission(0),
				new NetworkListenerPermission(8080, 18080, List.of("192.0.2.0/24", "2001:db8::/32"))));
	}

	/**
	 * The whole file of an exercise holds the entries of both policy versions, not
	 * only a single test case's text.
	 */
	@Test
	void theWholeFileHoldsTheEntriesOfBothVersions() {
		String file = Phobos.threePartedFileBody(List.of(
				testCase(JavaPhobosTestCaseSupported.FILESYSTEM_INTERACTION,
						new FilePermission("data", true, false, false, false, false)),
				testCase(JavaPhobosTestCaseSupported.NETWORK_CONNECTION, new NetworkConnectionPermission("::1", 443),
						new NetworkListenerPermission(8080)),
				testCase(JavaPhobosTestCaseSupported.TIMEOUT, new ResourceLimitsPermission(1234))));
		assertEquals("""
				[read]
				data

				[connect]
				allow [::1]:443
				allow [::1]:443 udp

				[bind]
				allow 8080
				allow 8080 udp

				[limits]
				timeout=1.234

				""", file);
	}

	/**
	 * Writes the test case of some file or network permissions.
	 *
	 * @param permissions the permissions, all of one kind
	 * @return the configuration
	 */
	private static String written(Object... permissions) {
		return testCase(permissions[0] instanceof FilePermission ? JavaPhobosTestCaseSupported.FILESYSTEM_INTERACTION
				: JavaPhobosTestCaseSupported.NETWORK_CONNECTION, permissions).writePhobosTestCase();
	}

	/**
	 * Builds a test case.
	 *
	 * @param kind        its kind
	 * @param permissions its permissions
	 * @return the test case
	 */
	private static JavaPhobosTestCase testCase(JavaPhobosTestCaseSupported kind, Object... permissions) {
		return JavaPhobosTestCase.builder().javaPhobosTestCaseSupported(kind)
				.resourceAccessSupplier(() -> List.of(permissions)).build();
	}

	/**
	 * Requires a path the Phobos reader would cut or trim to be refused where Ares
	 * writes it. The reader pins no locale, so under C.UTF-8 it also trims Unicode
	 * spaces; the guard refuses those and the no-break spaces too.
	 *
	 * @param path the path a policy permits
	 */
	@ParameterizedTest
	@ValueSource(strings = { "/tmp#private", "/data/notes#1.txt", "#/tmp", "/trailing   ", "   /leading", "\u2003/tmp",
			"/tmp\u3000", "/tmp\u1680", "\u00A0/tmp", "/tmp\u202F" })
	void refusesAFilesystemPathTheReaderWouldRewrite(String path) {
		JavaPhobosTestCase rewritten = JavaPhobosTestCase.builder()
				.javaPhobosTestCaseSupported(JavaPhobosTestCaseSupported.FILESYSTEM_INTERACTION)
				.resourceAccessSupplier(() -> List.of(new FilePermission(path, true, false, false, false, false)))
				.build();
		assertThrows(SecurityException.class, rewritten::writePhobosTestCase);
	}

	/**
	 * Requires a path the reader does not rewrite to be written as it is, interior
	 * blanks, Unicode spaces and percent signs included. The copy tool completes a
	 * relative path in the project.
	 *
	 * @param path the path a policy permits
	 */
	@ParameterizedTest
	@ValueSource(strings = { "/var/lib/ares", "relative/path", "/a b/c", "/a\u2003b", "/tmp/a%n/etc", "/tmp/d100%" })
	void keepsWritingAPathTheReaderDoesNotRewrite(String path) {
		JavaPhobosTestCase accepted = JavaPhobosTestCase.builder()
				.javaPhobosTestCaseSupported(JavaPhobosTestCaseSupported.FILESYSTEM_INTERACTION)
				.resourceAccessSupplier(() -> List.of(new FilePermission(path, true, false, false, false, false)))
				.build();
		assertTrue(accepted.writePhobosTestCase().contains(path));
	}

	/**
	 * Requires a path to be refused that holds a character Phobos never accepts in
	 * a path, so the instructor learns it here and not when the tests run.
	 *
	 * @param path the path a policy permits
	 */
	@ParameterizedTest
	@ValueSource(strings = { "/tmp/[cache]/file", "[write]/etc", "/etc[write]", "[]", "/tmp/what?" })
	void refusesAPathWithACharacterPhobosNeverAccepts(String path) {
		SecurityException refused = assertThrows(SecurityException.class,
				() -> written(new FilePermission(path, true, false, false, false, false)));
		assertTrue(refused.getMessage().contains(path));
	}

	/**
	 * Requires a path the reader would take for a section header to be refused. The
	 * reader opens a section on such a line instead of granting the path, so
	 * writing one changes what the lines around it mean.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "[write]", "[network]", "[hide]", "[anything]" })
	void refusesAFilesystemPathTheReaderWouldTakeForASectionHeader(String path) {
		JavaPhobosTestCase header = JavaPhobosTestCase.builder()
				.javaPhobosTestCaseSupported(JavaPhobosTestCaseSupported.FILESYSTEM_INTERACTION)
				.resourceAccessSupplier(() -> List.of(new FilePermission(path, true, false, false, false, false)))
				.build();
		SecurityException refused = assertThrows(SecurityException.class, header::writePhobosTestCase);
		assertTrue(refused.getMessage().contains(path));
	}

	/**
	 * Requires a path holding a control character or a line or paragraph separator
	 * to be refused by the policy itself, so it never reaches the Phobos writer,
	 * where a line feed would end a record early and the reader refuses a carriage
	 * return.
	 *
	 * @param path the path a policy would permit
	 */
	@ParameterizedTest
	@ValueSource(strings = { "safe\n[write]\n/etc", "/trailing\t", "/trailing\r", "safe\rdraft", "safe\tdraft",
			"/tmp\u2028", "/tmp\u001C", "[read\ronly]" })
	void refusesAControlCharacterBeforeThePhobosWriterSeesIt(String path) {
		assertThrows(IllegalArgumentException.class, () -> new FilePermission(path, true, false, false, false, false));
	}

	/**
	 * Requires a policy timeout, held in milliseconds, to be written as the seconds
	 * Phobos reads in {@code [limits]}: whole seconds, a dot and exactly three
	 * digits. No millisecond is lost, and a value below one second never reads as
	 * zero, which Phobos takes for no limit at all.
	 */
	@Test
	void writesTheTimeoutAsSecondsWithThreeDecimals() {
		assertEquals("0.001", timeoutValue(1));
		assertEquals("0.500", timeoutValue(500));
		assertEquals("0.999", timeoutValue(999));
		assertEquals("2.000", timeoutValue(2000));
		assertEquals("2.500", timeoutValue(2500));
		assertEquals("120.000", timeoutValue(120000));
	}

	/**
	 * Pins the conversion at the edge of what Phobos reads. Phobos refuses more
	 * than 15 digits of whole seconds, so it reads the first value and refuses the
	 * other two with a policy error that ends the run, rather than running without
	 * a limit. Ares writes all three exactly and leaves that refusal to Phobos.
	 */
	@Test
	void writesTheLargestTimeoutsExactly() {
		assertEquals("999999999999999.999", timeoutValue(999_999_999_999_999_999L));
		assertEquals("1000000000000000.000", timeoutValue(1_000_000_000_000_000_000L));
		assertEquals("9223372036854775.807", timeoutValue(Long.MAX_VALUE));
	}

	/**
	 * Requires a timeout of zero to be refused before anything is written, since
	 * {@code timeout=0.000} would switch the limit off in Phobos.
	 */
	@Test
	void neverWritesATimeoutOfZero() {
		assertThrows(IllegalArgumentException.class, () -> new ResourceLimitsPermission(0));
	}

	/**
	 * Reads the timeout back from the configuration written for one policy timeout.
	 *
	 * @param millis the policy timeout in milliseconds
	 * @return the text after {@code timeout=}
	 */
	private static String timeoutValue(long millis) {
		JavaPhobosTestCase timeout = JavaPhobosTestCase.builder()
				.javaPhobosTestCaseSupported(JavaPhobosTestCaseSupported.TIMEOUT)
				.resourceAccessSupplier(() -> List.of(new ResourceLimitsPermission(millis))).build();
		String configuration = timeout.writePhobosTestCase();
		Matcher matcher = Pattern.compile("(?m)^timeout=(\\S+)$").matcher(configuration);
		assertTrue(matcher.find(), configuration);
		return matcher.group(1);
	}
}
