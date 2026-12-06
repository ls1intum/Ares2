package de.tum.cit.ase.ares.api.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Comparator;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import javax.tools.ToolProvider;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.api.MirrorOutput;
import de.tum.cit.ase.ares.api.MirrorOutput.MirrorOutputPolicy;
import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.context.TestContext;
import de.tum.cit.ase.ares.api.jupiter.JupiterContext;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.testutilities.MockStores;

/**
 * Checks that only an active policy controls public failure-message
 * replacement, that the removed annotation is gone, and that a policy's test
 * behaviour is read once per file and test class.
 */
class ConfigurationUtilsTest {

	/** A policy that enables the fixed failure message. */
	private static final String POLICY_ENABLED = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyFeedbackLevelPrivilegedLowRuntime.yaml";
	/** A policy that disables the fixed failure message. */
	private static final String POLICY_DISABLED = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyFeedbackLevelLowRuntime.yaml";
	/** A policy without a test-behaviour category. */
	private static final String POLICY_WITHOUT_BEHAVIOR = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/archunit/aspectj/PolicyEverythingForbidden.yaml";

	/** A test class with no policy. */
	static class PlainFixture {
		/** The method used to make a test context. */
		void test() {
		}
	}

	/** A test class with an enabling policy. */
	@Policy(value = POLICY_ENABLED)
	static class PolicyEnabledFixture {
		/** The method used to make a test context. */
		void test() {
		}
	}

	/** A test class with a disabling policy. */
	@Policy(value = POLICY_DISABLED)
	static class PolicyDisabledFixture {
		/** The method used to make a test context. */
		void test() {
		}
	}

	/** A test class with a policy that omits test behaviour. */
	@Policy(value = POLICY_WITHOUT_BEHAVIOR)
	static class PolicyWithoutBehaviorFixture {
		/** The method used to make a test context. */
		void test() {
		}
	}

	/** A test class with a deactivated policy. */
	@Policy(value = POLICY_ENABLED, activated = false)
	static class PolicyInactiveFixture {
		/** The method used to make a test context. */
		void test() {
		}
	}

	/** Holds the methods the annotation test contexts point at. */
	static class Fixtures {
		/** Copies output, up to 42 characters. */
		@MirrorOutput(maxCharCount = 42)
		void mirrored() {
		}

		/** Names output copying but switches it off. */
		@MirrorOutput(MirrorOutputPolicy.DISABLED)
		void notMirrored() {
		}

		/** Has no settings. */
		void plain() {
		}
	}

	/** Copying is on with its limit when the annotation switches it on. */
	@Test
	void enabledMirrorOutputIsReadWithItsLimit() throws Exception {
		TestContext context = TestContextFixtures.of(Fixtures.class, "mirrored");

		assertTrue(ConfigurationUtils.shouldMirrorOutput(context));
		assertEquals(42, ConfigurationUtils.getMaxStandardOutput(context));
	}

	/** Copying is off when the annotation switches it off. */
	@Test
	void disabledMirrorOutputIsOff() throws Exception {
		TestContext context = TestContextFixtures.of(Fixtures.class, "notMirrored");

		assertFalse(ConfigurationUtils.shouldMirrorOutput(context));
		assertEquals(MirrorOutput.DEFAULT_MAX_STD_OUT, ConfigurationUtils.getMaxStandardOutput(context));
	}

	/** Without annotations copying is off and the default limit applies. */
	@Test
	void withoutAnnotationsTheDefaultsApply() throws Exception {
		TestContext context = TestContextFixtures.of(Fixtures.class, "plain");

		assertFalse(ConfigurationUtils.shouldMirrorOutput(context));
		assertEquals(MirrorOutput.DEFAULT_MAX_STD_OUT, ConfigurationUtils.getMaxStandardOutput(context));
	}

	/** No policy leaves ordinary failure reporting in effect. */
	@Test
	void noPolicyReturnsEmpty() throws Exception {
		assertFalse(ConfigurationUtils.getNonprivilegedFailureMessage(context(PlainFixture.class)).isPresent());
	}

	/** The active policy supplies its configured message. */
	@Test
	void enabledPolicyReturnsPolicyMessage() throws Exception {
		Optional<String> message = ConfigurationUtils
				.getNonprivilegedFailureMessage(context(PolicyEnabledFixture.class));
		assertTrue(message.isPresent());
		assertEquals("Policy message", message.get());
	}

	/** A disabled setting leaves the original failure visible. */
	@Test
	void disabledPolicyReturnsEmpty() throws Exception {
		assertFalse(
				ConfigurationUtils.getNonprivilegedFailureMessage(context(PolicyDisabledFixture.class)).isPresent());
	}

	/** An omitted behaviour category leaves the original failure visible. */
	@Test
	void missingBehaviorReturnsEmpty() throws Exception {
		assertFalse(ConfigurationUtils.getNonprivilegedFailureMessage(context(PolicyWithoutBehaviorFixture.class))
				.isPresent());
	}

	/** A deactivated policy contributes no failure-message setting. */
	@Test
	void inactivePolicyReturnsEmpty() throws Exception {
		assertFalse(
				ConfigurationUtils.getNonprivilegedFailureMessage(context(PolicyInactiveFixture.class)).isPresent());
	}

	/** The policy category is available only while its policy is active. */
	@Test
	void policyCategoryFollowsActivation() throws Exception {
		assertTrue(ConfigurationUtils.findPolicyFailureFeedback(context(PolicyEnabledFixture.class))
				.filter(category -> category.onlyPrivilegedExceptionsAreReported()).isPresent());
		assertTrue(ConfigurationUtils.findPolicyFailureFeedback(context(PolicyDisabledFixture.class))
				.filter(category -> !category.onlyPrivilegedExceptionsAreReported()).isPresent());
		assertFalse(
				ConfigurationUtils.findPolicyFailureFeedback(context(PolicyWithoutBehaviorFixture.class)).isPresent());
		assertFalse(ConfigurationUtils.findPolicyFailureFeedback(context(PolicyInactiveFixture.class)).isPresent());
	}

	/** Makes a context for the fixture's test method. */
	private static TestContext context(Class<?> type) throws Exception {
		return TestContextFixtures.of(type, "test");
	}

	/**
	 * Source importing the removed annotation fails to compile.
	 *
	 * @param tempDir where the source is written.
	 * @throws Exception if the source cannot be written
	 */
	@Test
	void removedAnnotationDoesNotCompile(@TempDir Path tempDir) throws Exception {
		Path source = tempDir.resolve("OldAnnotationImport.java");
		Files.writeString(source,
				"import de.tum.cit.ase.ares.api.PrivilegedExceptionsOnly; class OldAnnotationImport {} ");
		ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
		int exitCode = ToolProvider.getSystemJavaCompiler().run(null, null, diagnostics, "-classpath",
				System.getProperty("java.class.path"), source.toString());
		assertThat(exitCode).isNotZero();
		assertThat(diagnostics.toString(StandardCharsets.UTF_8)).contains("PrivilegedExceptionsOnly");
	}

	/** The class-level policy, rewritten by the tests. */
	private static final String CLASS_POLICY = "target/test-behavior-cache/ClassPolicy.yaml";

	/** A folder the linked-policy test grants write access on. */
	private static final String LINKING_FOLDER = "target/test-behavior-cache-named";

	/** The class policy, named through a link inside {@link #LINKING_FOLDER}. */
	private static final String LINKED_POLICY = LINKING_FOLDER + "/links/ClassPolicy.yaml";

	/** A folder holding the chain of two file links to the class policy. */
	private static final String CHAIN_FOLDER = "target/test-behavior-cache-chain";

	/** The ordinary folder that holds the second link of the chain. */
	private static final String CHAIN_WORK_FOLDER = CHAIN_FOLDER + "/work";

	/**
	 * The class policy, named through a file link that leads to a second file link
	 * inside {@link #CHAIN_WORK_FOLDER}, which leads to the policy.
	 */
	private static final String CHAINED_POLICY = CHAIN_FOLDER + "/named/ClassPolicy.yaml";

	/**
	 * A policy named with a link before {@code ..}: the system reaches
	 * {@link #DECOY_POLICY} through the link, the policy reader opens the file in
	 * {@link #CHAIN_WORK_FOLDER}.
	 */
	private static final String DOT_DOT_POLICY = CHAIN_WORK_FOLDER + "/link/../ClassPolicy.yaml";

	/** The file the system reaches for {@link #DOT_DOT_POLICY}. */
	private static final String DECOY_POLICY = CHAIN_FOLDER + "/other/ClassPolicy.yaml";

	/**
	 * The file the policy reader opens for {@link #DOT_DOT_POLICY}, named directly.
	 */
	private static final String DIRECT_POLICY = CHAIN_WORK_FOLDER + "/ClassPolicy.yaml";

	/** A folder whose name ends in a space, which a grant must keep. */
	private static final String SPACED_FOLDER = "target/test-behavior-cache-space ";

	/** A policy inside {@link #SPACED_FOLDER}. */
	private static final String SPACED_POLICY = SPACED_FOLDER + "/ClassPolicy.yaml";

	/** The method-level policy, with a different message. */
	private static final String METHOD_POLICY = "target/test-behavior-cache/MethodPolicy.yaml";

	/** Writes both policies before each test. */
	@BeforeEach
	void writePolicies() throws IOException {
		write(CLASS_POLICY, "2s");
		write(METHOD_POLICY, "7s");
	}

	/** A rewrite after the first read changes nothing for the same class. */
	@Test
	void aRewriteAfterTheFirstReadChangesNothing() throws Exception {
		ExtensionContext classContext = classContext();
		JupiterContext context = JupiterContext.of(methodContext(classContext, "classPolicyTest"));

		ConfigurationUtils.prepareTestBehavior(context);
		write(CLASS_POLICY, "9s");

		assertThat(ConfigurationUtils.findPolicyFailureFeedback(context).orElseThrow()
				.theFailureMessageForOtherExceptionsIs()).isEqualTo("2s");
	}

	/**
	 * A policy file removed after the first read keeps its settings for the same
	 * class, since the earlier reading is used before the file is looked for.
	 */
	@Test
	void aRemovedPolicyKeepsItsFirstReading() throws Exception {
		ExtensionContext classContext = classContext();
		JupiterContext context = JupiterContext.of(methodContext(classContext, "classPolicyTest"));

		ConfigurationUtils.prepareTestBehavior(context);
		Files.delete(Path.of(CLASS_POLICY));

		assertThat(ConfigurationUtils.findPolicyFailureFeedback(context).orElseThrow()
				.theFailureMessageForOtherExceptionsIs()).isEqualTo("2s");
	}

	/** A test class of another run reads the file afresh. */
	@Test
	void anotherRunReadsAfresh() throws Exception {
		ConfigurationUtils.prepareTestBehavior(JupiterContext.of(methodContext(classContext(), "classPolicyTest")));
		write(CLASS_POLICY, "9s");

		JupiterContext other = JupiterContext.of(methodContext(classContext(), "classPolicyTest"));
		assertThat(ConfigurationUtils.findPolicyFailureFeedback(other).orElseThrow()
				.theFailureMessageForOtherExceptionsIs()).isEqualTo("9s");
	}

	/**
	 * Another test class of the same run keeps the run's first reading, so test
	 * code that rewrites the file cannot change a later class's settings.
	 */
	@Test
	void anotherClassOfTheRunKeepsTheFirstReading() throws Exception {
		ExtensionContext firstClass = classContext();
		ConfigurationUtils.prepareTestBehavior(JupiterContext.of(methodContext(firstClass, "classPolicyTest")));
		write(CLASS_POLICY, "9s");

		JupiterContext other = JupiterContext.of(methodContext(classContextIn(firstClass), "classPolicyTest"));
		assertThat(ConfigurationUtils.findPolicyFailureFeedback(other).orElseThrow()
				.theFailureMessageForOtherExceptionsIs()).isEqualTo("2s");
	}

	/** A policy letting tested code overwrite its own file is refused. */
	@Test
	void aWriteGrantOnThePolicyFileIsRefused() throws Exception {
		grantOnTheClassPolicy(CLASS_POLICY, true);
		assertThatThrownBy(() -> ConfigurationUtils
				.testBehavior(JupiterContext.of(methodContext(classContext(), "classPolicyTest"))))
						.isInstanceOf(SecurityException.class).hasMessage(Messages
								.localized("policy.behavior.write.grant.policy", Path.of(CLASS_POLICY), CLASS_POLICY));
	}

	/**
	 * A policy letting tested code write in its folder is refused. The folder is
	 * written with forward slashes, as a policy must on every system.
	 */
	@Test
	void aWriteGrantOnThePolicyFolderIsRefused() throws Exception {
		String folder = CLASS_POLICY.substring(0, CLASS_POLICY.lastIndexOf('/'));
		grantOnTheClassPolicy(folder, true);
		assertThatThrownBy(() -> ConfigurationUtils
				.testBehavior(JupiterContext.of(methodContext(classContext(), "classPolicyTest"))))
						.isInstanceOf(SecurityException.class).hasMessage(Messages
								.localized("policy.behavior.write.grant.policy", Path.of(CLASS_POLICY), folder));
	}

	/**
	 * A write grant on a folder that links to the policy's folder is refused, since
	 * Ares compares where paths really lead, as the runtime checks do.
	 *
	 * @throws Exception if the link or the policy cannot be written
	 */
	@Test
	void aWriteGrantOnALinkToThePolicyFolderIsRefused() throws Exception {
		Path link = Path.of("target/test-behavior-cache-link");
		Files.deleteIfExists(link);
		try {
			Files.createSymbolicLink(link, Path.of(CLASS_POLICY).getParent().toAbsolutePath());
		} catch (IOException | UnsupportedOperationException unsupported) {
			Assumptions.abort("This file system cannot create a symbolic link");
		}
		try {
			grantOnTheClassPolicy("target/test-behavior-cache-link", true);
			assertThatThrownBy(() -> ConfigurationUtils
					.testBehavior(JupiterContext.of(methodContext(classContext(), "classPolicyTest"))))
							.isInstanceOf(SecurityException.class)
							.hasMessage(Messages.localized("policy.behavior.write.grant.policy", Path.of(CLASS_POLICY),
									"target/test-behavior-cache-link"));
		} finally {
			Files.deleteIfExists(link);
		}
	}

	/**
	 * A policy named through a link that lies in a write-granted folder is refused,
	 * although the file the link leads to lies elsewhere: the tested code could
	 * replace the link with a policy of its own.
	 *
	 * @throws Exception if the link or the policy cannot be written
	 */
	@Test
	void aWriteGrantOnTheFolderOfALinkToThePolicyIsRefused() throws Exception {
		Path link = Path.of(LINKED_POLICY).getParent();
		Files.createDirectories(link.getParent());
		Files.deleteIfExists(link);
		try {
			Files.createSymbolicLink(link, Path.of(CLASS_POLICY).getParent().toAbsolutePath());
		} catch (IOException | UnsupportedOperationException unsupported) {
			Assumptions.abort("This file system cannot create a symbolic link");
		}
		try {
			grantOnTheClassPolicy(LINKING_FOLDER, true);
			assertThatThrownBy(() -> ConfigurationUtils
					.testBehavior(JupiterContext.of(methodContext(classContext(), "linkedPolicyTest"))))
							.isInstanceOf(SecurityException.class).hasMessage(Messages.localized(
									"policy.behavior.write.grant.policy", Path.of(LINKED_POLICY), LINKING_FOLDER));
		} finally {
			Files.deleteIfExists(link);
		}
	}

	/**
	 * A write grant on the ordinary folder holding the second of two chained file
	 * links is refused: the tested code could move that folder away and put a
	 * policy of its own where the first link leads.
	 *
	 * @throws Exception if the links or the policy cannot be written
	 */
	@Test
	void aWriteGrantOnTheFolderOfASecondChainedLinkIsRefused() throws Exception {
		Path bridge = Path.of(CHAIN_WORK_FOLDER, "bridge", "ClassPolicy.yaml");
		try {
			link(bridge, Path.of(CLASS_POLICY).toAbsolutePath());
			link(Path.of(CHAINED_POLICY), bridge.toAbsolutePath());
			grantOnTheClassPolicy(CHAIN_WORK_FOLDER, true);
			assertThatThrownBy(() -> ConfigurationUtils
					.testBehavior(JupiterContext.of(methodContext(classContext(), "chainedPolicyTest"))))
							.isInstanceOf(SecurityException.class).hasMessage(Messages.localized(
									"policy.behavior.write.grant.policy", Path.of(CHAINED_POLICY), CHAIN_WORK_FOLDER));
		} finally {
			deleteTree(Path.of(CHAIN_FOLDER));
		}
	}

	/**
	 * A write grant below a folder Ares cannot look into refuses the policy, since
	 * Ares cannot tell where the grant really leads.
	 *
	 * @throws Exception if the folder or the policy cannot be written
	 */
	@Test
	void aWriteGrantBelowAnUnreadableFolderIsRefused() throws Exception {
		Path closed = Path.of(CHAIN_FOLDER, "closed");
		Files.createDirectories(closed);
		String granted = CHAIN_FOLDER + "/closed/inside/file";
		try {
			Assumptions.assumeTrue(hasPosixPermissions(closed), "This file system has no POSIX permissions");
			Files.setPosixFilePermissions(closed, Set.of());
			Assumptions.assumeFalse(Files.isExecutable(closed), "This user can look into any folder");
			grantOnTheClassPolicy(granted, true);
			assertThatThrownBy(() -> ConfigurationUtils
					.testBehavior(JupiterContext.of(methodContext(classContext(), "classPolicyTest"))))
							.isInstanceOf(SecurityException.class).hasMessage(Messages.localized(
									"policy.behavior.write.grant.unresolvable", Path.of(CLASS_POLICY), granted));
		} finally {
			if (hasPosixPermissions(closed)) {
				Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("rwx------"));
			}
			deleteTree(Path.of(CHAIN_FOLDER));
		}
	}

	/**
	 * Whether the file system of a path has POSIX permissions, which Windows does
	 * not.
	 *
	 * @param path the path.
	 * @return true when its permissions can be set.
	 */
	private static boolean hasPosixPermissions(Path path) {
		return Files.getFileAttributeView(path, PosixFileAttributeView.class) != null;
	}

	/**
	 * A write grant on the file the policy reader opens is refused when the name
	 * holds a link before {@code ..}: the reader removes {@code ..} from the name
	 * first, while the system follows the link first and reaches another file.
	 *
	 * @throws Exception if the folders or the policies cannot be written
	 */
	@Test
	void aWriteGrantOnTheFileTheReaderOpensBehindALinkAndDotDotIsRefused() throws Exception {
		Path opened = Path.of(CHAIN_WORK_FOLDER, "ClassPolicy.yaml");
		try {
			write(DECOY_POLICY, "Decoy");
			Files.createDirectories(Path.of(CHAIN_FOLDER, "other", "child"));
			link(Path.of(CHAIN_WORK_FOLDER, "link"), Path.of(CHAIN_FOLDER, "other", "child").toAbsolutePath());
			write(opened.toString(), "Opened");
			grantOn(opened.toString(), CHAIN_WORK_FOLDER + "/ClassPolicy.yaml", true);
			assertThatThrownBy(() -> ConfigurationUtils
					.testBehavior(JupiterContext.of(methodContext(classContext(), "dotDotPolicyTest"))))
							.isInstanceOf(SecurityException.class)
							.hasMessage(Messages.localized("policy.behavior.write.grant.policy",
									Path.of(DOT_DOT_POLICY), CHAIN_WORK_FOLDER + "/ClassPolicy.yaml"));
		} finally {
			deleteTree(Path.of(CHAIN_FOLDER));
		}
	}

	/**
	 * A write grant reaching only the file the system finds through the name as
	 * written, a link before {@code ..}, is refused, although the file the reader
	 * opens is not granted.
	 *
	 * @throws Exception if the folders or the policies cannot be written
	 */
	@Test
	void aWriteGrantOnTheFileReachedThroughTheNameAsWrittenIsRefused() throws Exception {
		try {
			linkBeforeDotDotLayout();
			grantOn(DIRECT_POLICY, DECOY_POLICY, true);
			assertThatThrownBy(() -> ConfigurationUtils
					.testBehavior(JupiterContext.of(methodContext(classContext(), "dotDotPolicyTest"))))
							.isInstanceOf(SecurityException.class).hasMessage(Messages.localized(
									"policy.behavior.write.grant.policy", Path.of(DOT_DOT_POLICY), DECOY_POLICY));
		} finally {
			deleteTree(Path.of(CHAIN_FOLDER));
		}
	}

	/**
	 * Two names of one file are checked each on their own: a name that passes does
	 * not let a name through a link reuse its result.
	 *
	 * @throws Exception if the folders or the policies cannot be written
	 */
	@Test
	void aPassingNameDoesNotClearAnotherNameOfTheSameFile() throws Exception {
		try {
			linkBeforeDotDotLayout();
			grantOn(DIRECT_POLICY, DECOY_POLICY, true);
			ExtensionContext classContext = classContext();
			ConfigurationUtils.testBehavior(JupiterContext.of(methodContext(classContext, "directPolicyTest")));
			assertThatThrownBy(() -> ConfigurationUtils
					.testBehavior(JupiterContext.of(methodContext(classContext, "dotDotPolicyTest"))))
							.isInstanceOf(SecurityException.class).hasMessage(Messages.localized(
									"policy.behavior.write.grant.policy", Path.of(DOT_DOT_POLICY), DECOY_POLICY));
		} finally {
			deleteTree(Path.of(CHAIN_FOLDER));
		}
	}

	/**
	 * Builds the layout of {@link #DOT_DOT_POLICY}: the reader opens
	 * {@link #DIRECT_POLICY}, the system reaches {@link #DECOY_POLICY}. Skips where
	 * the system removes {@code ..} before following links, as Windows does: there
	 * the name as written reaches the reader's file, so no second file exists.
	 *
	 * @throws IOException if the folders or the policies cannot be written
	 */
	private static void linkBeforeDotDotLayout() throws IOException {
		write(DECOY_POLICY, "Decoy");
		Files.createDirectories(Path.of(CHAIN_FOLDER, "other", "child"));
		link(Path.of(CHAIN_WORK_FOLDER, "link"), Path.of(CHAIN_FOLDER, "other", "child").toAbsolutePath());
		write(DIRECT_POLICY, "Opened");
		Assumptions.assumeTrue(Files.isSameFile(Path.of(DOT_DOT_POLICY), Path.of(DECOY_POLICY)),
				"This system removes .. before following links, so the name as written reaches the reader's file");
	}

	/**
	 * A write grant on the policy's folder is refused when the folder's name ends
	 * in a space: the grant is compared as written, as the runtime checks take it.
	 *
	 * @throws Exception if the folder or the policy cannot be written
	 */
	@Test
	void aWriteGrantOnAFolderWhoseNameEndsInASpaceIsRefused() throws Exception {
		try {
			try {
				write(SPACED_POLICY, "Opened");
			} catch (IOException | InvalidPathException unsupported) {
				Assumptions.abort("This file system cannot name a folder ending in a space");
			}
			grantOn(SPACED_POLICY, SPACED_FOLDER, true);
			assertThatThrownBy(() -> ConfigurationUtils
					.testBehavior(JupiterContext.of(methodContext(classContext(), "spacedPolicyTest"))))
							.isInstanceOf(SecurityException.class).hasMessage(Messages.localized(
									"policy.behavior.write.grant.policy", Path.of(SPACED_POLICY), SPACED_FOLDER));
		} finally {
			deleteSpacedFolder();
		}
	}

	/**
	 * Deletes {@link #SPACED_FOLDER}, where the file system can name it at all.
	 *
	 * @throws IOException if something cannot be deleted
	 */
	private static void deleteSpacedFolder() throws IOException {
		try {
			deleteTree(Path.of(SPACED_FOLDER));
		} catch (InvalidPathException unnamable) {
			Assumptions.abort("This file system cannot name a folder ending in a space");
		}
	}

	/**
	 * Creates a symbolic link, replacing what was there, or skips the test where
	 * the file system cannot.
	 *
	 * @param link   where the link goes.
	 * @param target where it leads.
	 * @throws IOException if the folder of the link cannot be created
	 */
	private static void link(Path link, Path target) throws IOException {
		Files.createDirectories(link.getParent());
		Files.deleteIfExists(link);
		try {
			Files.createSymbolicLink(link, target);
		} catch (IOException | UnsupportedOperationException unsupported) {
			Assumptions.abort("This file system cannot create a symbolic link");
		}
	}

	/**
	 * Deletes a folder and everything in it, without following links.
	 *
	 * @param root the folder.
	 * @throws IOException if something cannot be deleted
	 */
	private static void deleteTree(Path root) throws IOException {
		if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
			return;
		}
		try (Stream<Path> paths = Files.walk(root)) {
			for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
				Files.delete(path);
			}
		}
	}

	/** A write grant elsewhere, or only reading the policy file, is accepted. */
	@Test
	void aWriteGrantElsewhereOrAReadGrantIsAccepted() throws Exception {
		grantOnTheClassPolicy("target/test-behavior-elsewhere", true);
		ConfigurationUtils.testBehavior(JupiterContext.of(methodContext(classContext(), "classPolicyTest")));
		writePolicies();
		grantOnTheClassPolicy(CLASS_POLICY, false);
		ConfigurationUtils.testBehavior(JupiterContext.of(methodContext(classContext(), "classPolicyTest")));
	}

	/**
	 * Gives the class policy one file rule on a path, reading and, if asked,
	 * overwriting it.
	 *
	 * @param path      the path of the rule.
	 * @param overwrite whether the rule lets the tested code overwrite files.
	 * @throws IOException if the policy cannot be rewritten
	 */
	private static void grantOnTheClassPolicy(String path, boolean overwrite) throws IOException {
		grantOn(CLASS_POLICY, path, overwrite);
	}

	/**
	 * Gives a policy one file rule on a path, reading and, if asked, overwriting
	 * it.
	 *
	 * @param policy    the policy file.
	 * @param path      the path of the rule.
	 * @param overwrite whether the rule lets the tested code overwrite files.
	 * @throws IOException if the policy cannot be rewritten
	 */
	private static void grantOn(String policy, String path, boolean overwrite) throws IOException {
		Path file = Path.of(policy);
		Files.writeString(file, Files.readString(file).replace("    regardingFileSystemInteractions: []\n", """
				    regardingFileSystemInteractions:
				      - onThisPathAndAllPathsBelow: "%s"
				        readAllFiles: true
				        overwriteAllFiles: %s
				        createAllFiles: false
				        executeAllFiles: false
				        deleteAllFiles: false
				""".formatted(path, overwrite)));
	}

	/** A method-level policy is read up front and keeps its own settings. */
	@Test
	void aMethodLevelPolicyKeepsItsOwnSettings() throws Exception {
		ExtensionContext classContext = classContext();
		ConfigurationUtils.prepareTestBehavior(JupiterContext.of(methodContext(classContext, "classPolicyTest")));
		write(METHOD_POLICY, "9s");

		JupiterContext methodPolicy = JupiterContext.of(methodContext(classContext, "methodPolicyTest"));
		assertThat(ConfigurationUtils.findPolicyFailureFeedback(methodPolicy).orElseThrow()
				.theFailureMessageForOtherExceptionsIs()).isEqualTo("7s");
	}

	/** A deactivated policy contributes no test behaviour. */
	@Test
	void aDeactivatedPolicyContributesNothing() throws Exception {
		JupiterContext context = JupiterContext.of(methodContext(classContext(), "deactivatedPolicyTest"));
		assertThat(ConfigurationUtils.findPolicyFailureFeedback(context)).isEmpty();
	}

	/**
	 * Writes a policy with the given failure message.
	 *
	 * @param path    where to write it.
	 * @param message the message.
	 */
	private static void write(String path, String message) throws IOException {
		Path file = Path.of(path);
		Files.createDirectories(file.getParent());
		Files.writeString(file, """
				thisPolicyFileCompliesToThePolicyVersion: 2
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
				  theFollowingClassesAreTestClasses: []
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions: []
				    regardingNetworkConnections: []
				    regardingCommandExecutions: []
				    regardingThreadCreations: []
				    regardingPackageImports: []
				    regardingTimeouts: []
				  theFollowingTestBehaviorIsConfigured:
				    regardingTheFailureFeedbackForTheTestCases:
				      onlyPrivilegedExceptionsAreReported: true
				      theFailureMessageForOtherExceptionsIs: "%s"
				""".formatted(message));
	}

	/**
	 * A class context of {@link CacheFixture} with a working store.
	 *
	 * @return the context.
	 */
	private static ExtensionContext classContext() {
		ExtensionContext classContext = mock(ExtensionContext.class);
		ExtensionContext.Store store = MockStores.workingStore();
		when(classContext.getStore(any())).thenReturn(store);
		when(classContext.getTestClass()).thenReturn(Optional.of(CacheFixture.class));
		when(classContext.getTestMethod()).thenReturn(Optional.empty());
		when(classContext.getElement()).thenReturn(Optional.of(CacheFixture.class));
		when(classContext.getParent()).thenReturn(Optional.empty());
		when(classContext.getRoot()).thenReturn(classContext);
		return classContext;
	}

	/**
	 * A class context of {@link CacheFixture} in the run of another class context.
	 *
	 * @param sameRun a class context of the run.
	 * @return the context.
	 */
	private static ExtensionContext classContextIn(ExtensionContext sameRun) {
		ExtensionContext classContext = classContext();
		when(classContext.getRoot()).thenReturn(sameRun);
		return classContext;
	}

	/**
	 * A method context below a class context.
	 *
	 * @param classContext the class context.
	 * @param methodName   the fixture method.
	 * @return the context.
	 */
	private static ExtensionContext methodContext(ExtensionContext classContext, String methodName)
			throws NoSuchMethodException {
		Method method = CacheFixture.class.getDeclaredMethod(methodName);
		ExtensionContext methodContext = mock(ExtensionContext.class);
		when(methodContext.getTestClass()).thenReturn(Optional.of(CacheFixture.class));
		when(methodContext.getTestMethod()).thenReturn(Optional.of(method));
		when(methodContext.getElement()).thenReturn(Optional.of(method));
		when(methodContext.getParent()).thenReturn(Optional.of(classContext));
		return methodContext;
	}

	/** The test class whose policies are read. */
	@Policy(CLASS_POLICY)
	static final class CacheFixture {

		/** Uses the class policy. */
		void classPolicyTest() {
		}

		/** Uses its own policy. */
		@Policy(METHOD_POLICY)
		void methodPolicyTest() {
		}

		/** Uses the class policy, named through a link. */
		@Policy(LINKED_POLICY)
		void linkedPolicyTest() {
		}

		/** Uses the class policy, named through a chain of two file links. */
		@Policy(CHAINED_POLICY)
		void chainedPolicyTest() {
		}

		/** Uses a policy named with a link before {@code ..}. */
		@Policy(DOT_DOT_POLICY)
		void dotDotPolicyTest() {
		}

		/**
		 * Uses the file the reader opens for {@link #DOT_DOT_POLICY}, named directly.
		 */
		@Policy(DIRECT_POLICY)
		void directPolicyTest() {
		}

		/** Uses a policy in a folder whose name ends in a space. */
		@Policy(SPACED_POLICY)
		void spacedPolicyTest() {
		}

		/** Uses a deactivated policy. */
		@Policy(value = CLASS_POLICY, activated = false)
		void deactivatedPolicyTest() {
		}
	}
}
