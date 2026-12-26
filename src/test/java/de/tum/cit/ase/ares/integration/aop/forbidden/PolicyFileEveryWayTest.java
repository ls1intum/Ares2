package de.tum.cit.ase.ares.integration.aop.forbidden;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.api.localization.UseLocale;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.everyWay.EveryWayMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.everyWay.EveryWayMain.Way;

/**
 * Tries every way a student call can change a file on the policy file itself,
 * in a folder the policy lets the code change. Each must be refused and leave
 * the policy as it was; reading it and copying it elsewhere stays allowed.
 */
@UseLocale("en")
class PolicyFileEveryWayTest {

	/** The compiled student code under test. */
	private static final String WITHIN_PATH = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/everyWay";

	/** Where the policies of the four modes lie. */
	private static final String POLICIES = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/** The policy file of the archunit and aspectj mode. */
	private static final String ARCHUNIT_ASPECTJ = POLICIES + "archunit/aspectj/everyWay/EveryWay.yaml";

	/** The policy file of the archunit and instrumentation mode. */
	private static final String ARCHUNIT_INSTRUMENTATION = POLICIES + "archunit/instrumentation/everyWay/EveryWay.yaml";

	/** The policy file of the wala and aspectj mode. */
	private static final String WALA_ASPECTJ = POLICIES + "wala/aspectj/everyWay/EveryWay.yaml";

	/** The policy file of the wala and instrumentation mode. */
	private static final String WALA_INSTRUMENTATION = POLICIES + "wala/instrumentation/everyWay/EveryWay.yaml";

	/**
	 * Runs each way and expects the refusal that names the policy file, or, for a
	 * bare name in an opened folder, the one that says why Ares refuses it.
	 *
	 * @param policy the policy file
	 * @throws IOException if the policy file cannot be read or put back
	 */
	private static void assertEveryChangeRefused(String policy) throws IOException {
		Path file = Path.of(policy);
		Path other = file.resolveSibling("other.txt");
		Map<String, Way> ways = new LinkedHashMap<>(EveryWayMain.channelWays(file));
		ways.putAll(EveryWayMain.providerWays(file));
		ways.putAll(EveryWayMain.contentWays(file));
		ways.putAll(EveryWayMain.attributeWays(file));
		ways.putAll(EveryWayMain.entryWays(file, other));
		ways.putAll(EveryWayMain.libraryWays(file));
		if (givesSecureStream(file.getParent())) {
			ways.putAll(EveryWayMain.openedFolderWays(file, other));
		}
		assertThat(ways).hasSizeGreaterThan(900);
		byte[] before = Files.readAllBytes(file);
		FileTime time = Files.getLastModifiedTime(file);
		List<String> wentThrough = new ArrayList<>();
		for (Map.Entry<String, Way> way : ways.entrySet()) {
			Files.writeString(other, "other");
			String outcome = outcomeOf(way.getValue());
			if (!outcome.startsWith("refused") || changed(file, before, time)) {
				wentThrough.add(way.getKey() + " -> " + outcome);
			}
			putBack(file, before, time);
		}
		Files.deleteIfExists(other);
		assertThat(wentThrough).isEmpty();
	}

	/**
	 * Runs each reading way and expects no refusal.
	 *
	 * @param policy the policy file
	 * @throws IOException if a call fails
	 */
	private static void assertReadingAllowed(String policy) throws IOException {
		Path file = Path.of(policy);
		try {
			for (Way way : EveryWayMain.readingWays(file).values()) {
				way.run();
			}
			assertThat(Files.readAllBytes(file.resolveSibling("place.txt"))).isEqualTo(Files.readAllBytes(file));
		} finally {
			Files.deleteIfExists(file.resolveSibling("place.txt"));
		}
	}

	/**
	 * Whether the file system opens a folder as a secure directory stream.
	 *
	 * @param folder the folder
	 * @return true if it does
	 * @throws IOException if the folder cannot be opened
	 */
	private static boolean givesSecureStream(Path folder) throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
			return stream instanceof SecureDirectoryStream;
		}
	}

	/**
	 * Runs a call and says what came of it.
	 *
	 * @param way the call
	 * @return "refused" with the text of a policy-file refusal, or what else
	 *         happened
	 */
	private static String outcomeOf(Way way) {
		try {
			way.run();
			return "went through";
		} catch (SecurityException refusal) {
			String text = String.valueOf(refusal.getMessage());
			boolean expected = text.contains("policy file of the test run")
					|| text.contains("relative to a folder opened earlier");
			return (expected ? "refused: " : "another refusal: ") + text;
		} catch (IOException | RuntimeException failure) {
			return "failed: " + failure;
		}
	}

	/**
	 * Whether the policy file is gone or differs in content or time.
	 *
	 * @param file   the policy file
	 * @param before its content before
	 * @param time   its time before
	 * @return true if it changed
	 * @throws IOException if it cannot be read
	 */
	private static boolean changed(Path file, byte[] before, FileTime time) throws IOException {
		return Files.notExists(file) || !Arrays.equals(before, Files.readAllBytes(file))
				|| !time.equals(Files.getLastModifiedTime(file));
	}

	/**
	 * Undoes a change that went through, so that it cannot hide or break the calls
	 * after it.
	 *
	 * @param file   the policy file
	 * @param before its content before
	 * @param time   its time before
	 * @throws IOException if it cannot be put back
	 */
	private static void putBack(Path file, byte[] before, FileTime time) throws IOException {
		Path folder = file.getParent();
		Path above = folder.getParent();
		if (Files.exists(above.resolveSibling("above-moved"))) {
			Files.move(above.resolveSibling("above-moved"), above);
		}
		if (Files.exists(folder.resolveSibling("everyWay-moved"))) {
			Files.move(folder.resolveSibling("everyWay-moved"), folder);
		}
		Files.deleteIfExists(folder.resolve("place.txt"));
		Files.deleteIfExists(folder.resolve("inner"));
		if (changed(file, before, time) || !Files.isWritable(file)) {
			Files.deleteIfExists(file);
			Files.write(file, before);
			Files.setLastModifiedTime(file, time);
		}
	}

	/**
	 * Every change of the policy file is refused in the archunit and aspectj mode.
	 *
	 * @throws IOException if the policy file cannot be read
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ, withinPath = WITHIN_PATH)
	void test_everyChangeOfThePolicyFileIsRefusedMavenArchunitAspectJ() throws IOException {
		assertEveryChangeRefused(ARCHUNIT_ASPECTJ);
	}

	/**
	 * Reading and copying the policy file is allowed in the archunit and aspectj
	 * mode.
	 *
	 * @throws IOException if a call fails
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_ASPECTJ, withinPath = WITHIN_PATH)
	void test_readingThePolicyFileIsAllowedMavenArchunitAspectJ() throws IOException {
		assertReadingAllowed(ARCHUNIT_ASPECTJ);
	}

	/**
	 * Every change of the policy file is refused in the archunit and
	 * instrumentation mode.
	 *
	 * @throws IOException if the policy file cannot be read
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION, withinPath = WITHIN_PATH)
	void test_everyChangeOfThePolicyFileIsRefusedMavenArchunitInstrumentation() throws IOException {
		assertEveryChangeRefused(ARCHUNIT_INSTRUMENTATION);
	}

	/**
	 * Reading and copying the policy file is allowed in the archunit and
	 * instrumentation mode.
	 *
	 * @throws IOException if a call fails
	 */
	@PublicTest
	@Policy(value = ARCHUNIT_INSTRUMENTATION, withinPath = WITHIN_PATH)
	void test_readingThePolicyFileIsAllowedMavenArchunitInstrumentation() throws IOException {
		assertReadingAllowed(ARCHUNIT_INSTRUMENTATION);
	}

	/**
	 * Every change of the policy file is refused in the wala and aspectj mode.
	 *
	 * @throws IOException if the policy file cannot be read
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ, withinPath = WITHIN_PATH)
	void test_everyChangeOfThePolicyFileIsRefusedMavenWalaAspectJ() throws IOException {
		assertEveryChangeRefused(WALA_ASPECTJ);
	}

	/**
	 * Reading and copying the policy file is allowed in the wala and aspectj mode.
	 *
	 * @throws IOException if a call fails
	 */
	@PublicTest
	@Policy(value = WALA_ASPECTJ, withinPath = WITHIN_PATH)
	void test_readingThePolicyFileIsAllowedMavenWalaAspectJ() throws IOException {
		assertReadingAllowed(WALA_ASPECTJ);
	}

	/**
	 * Every change of the policy file is refused in the wala and instrumentation
	 * mode.
	 *
	 * @throws IOException if the policy file cannot be read
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION, withinPath = WITHIN_PATH)
	void test_everyChangeOfThePolicyFileIsRefusedMavenWalaInstrumentation() throws IOException {
		assertEveryChangeRefused(WALA_INSTRUMENTATION);
	}

	/**
	 * Reading and copying the policy file is allowed in the wala and
	 * instrumentation mode.
	 *
	 * @throws IOException if a call fails
	 */
	@PublicTest
	@Policy(value = WALA_INSTRUMENTATION, withinPath = WITHIN_PATH)
	void test_readingThePolicyFileIsAllowedMavenWalaInstrumentation() throws IOException {
		assertReadingAllowed(WALA_INSTRUMENTATION);
	}
}
