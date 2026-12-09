package de.tum.cit.ase.ares.testutilities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.channels.FileChannel;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Formatter;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.api.jupiter.JupiterSecurityExtension;
import de.tum.cit.ase.ares.api.localization.Messages;

import example.student.BaselineAdviceProbe;
import example.student.BaselineAdviceProbe.Call;

/**
 * Checks, against both runtime backends, that no grant lets the tested code
 * write a protected policy file, while other files keep following the grants.
 */
public abstract class PolicyFileProtectionContract {

	/** The folder of the protected policy file. */
	@TempDir
	Path folder;

	/** The protected policy file. */
	private Path policy;

	/** The caller's locale, restored after each test. */
	private Locale originalLocale;

	/**
	 * Supplies the backend under test.
	 *
	 * @return the backend
	 */
	protected abstract AOPMode mode();

	/**
	 * Writes a policy file and installs a policy granting everything on every path
	 * while protecting that file.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@BeforeEach
	void protectAPolicyFile() throws IOException {
		originalLocale = Locale.getDefault();
		policy = Files.writeString(folder.resolve("Policy.yaml"), "rules").toRealPath();
		Messages.localized("security.advice.policy.file.protected");
		AOPMode.ASPECTJ.reset();
		AdviceSettings.set(mode(), "allowedListedClasses", new String[0]);
		for (String grant : new String[] { "pathsAllowedToBeRead", "pathsAllowedToBeOverwritten",
				"pathsAllowedToBeCreated", "pathsAllowedToBeDeleted" }) {
			AdviceSettings.set(mode(), grant, new String[] { "*" });
		}
		AdviceSettings.set(mode(), "pathsProtectedFromWriting", new String[] { policy.toString() });
		AdviceSettings.set(mode(), "aopMode", mode().name());
		AdviceSettings.set(mode(), "restrictedPackage", "example.student");
	}

	/** Clears the policy and restores the locale. */
	@AfterEach
	void clearThePolicy() {
		AOPMode.ASPECTJ.reset();
		Locale.setDefault(originalLocale);
	}

	/** Overwriting the policy file is refused under a {@code *} grant. */
	@Test
	void overwritingThePolicyIsRefused() {
		assertRefused("overwrite", write(policy));
	}

	/** Creating at the policy file's place is refused under a {@code *} grant. */
	@Test
	void creatingThePolicyIsRefused() {
		assertRefused("create",
				new Call(Files.class, "createFile", "(Ljava/nio/file/Path;)",
						new Class<?>[] { Path.class, FileAttribute[].class },
						new Object[] { policy, new FileAttribute<?>[0] }, null));
	}

	/** Deleting the policy file is refused under a {@code *} grant. */
	@Test
	void deletingThePolicyIsRefused() {
		assertRefused("delete", new Call(Files.class, "delete", "(Ljava/nio/file/Path;)V",
				new Class<?>[] { Path.class }, new Object[] { policy }, null));
	}

	/**
	 * Moving the policy file away, or something onto its place, is refused.
	 *
	 * @param away whether the policy is the source rather than the target
	 */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void movingThePolicyIsRefused(boolean away) {
		Path other = folder.resolve("Other.yaml");
		Object[] parameters = away ? new Object[] { policy, other, new CopyOption[0] }
				: new Object[] { other, policy, new CopyOption[] { StandardCopyOption.REPLACE_EXISTING } };
		assertRefused("overwrite", new Call(Files.class, "move", "(Ljava/nio/file/Path;Ljava/nio/file/Path;)",
				new Class<?>[] { Path.class, Path.class, CopyOption[].class }, parameters, null));
	}

	/**
	 * Writing through a symbolic link to the policy file is refused.
	 *
	 * @throws IOException if the link cannot be made
	 */
	@Test
	void writingThroughALinkIsRefused() throws IOException {
		Path link = folder.resolve("link.yaml");
		try {
			Files.createSymbolicLink(link, policy);
		} catch (UnsupportedOperationException | IOException noLinks) {
			Assumptions.abort("This file system cannot make symbolic links: " + noLinks);
		}
		assertRefused("overwrite", write(link));
	}

	/** Copying the policy file elsewhere is a read and stays allowed. */
	@Test
	void copyingThePolicyAwayIsAllowed() {
		Call copy = new Call(Files.class, "copy", "(Ljava/nio/file/Path;Ljava/nio/file/Path;)",
				new Class<?>[] { Path.class, Path.class, CopyOption[].class },
				new Object[] { policy, folder.resolve("Copy.yaml"), new CopyOption[0] }, null);
		assertThatCode(() -> BaselineAdviceProbe.check(mode(), "overwrite", copy)).doesNotThrowAnyException();
	}

	/** Another file in the policy's folder follows the grants as usual. */
	@Test
	void anotherFileInThePolicyFolderIsAllowed() {
		assertThatCode(() -> BaselineAdviceProbe.check(mode(), "overwrite", write(folder.resolve("Notes.txt"))))
				.doesNotThrowAnyException();
	}

	/**
	 * Text written into an allowed file is content, so naming the policy in it
	 * changes nothing.
	 */
	@Test
	void textNamingThePolicyIsContentNotAPath() {
		Call writeText = new Call(Files.class, "writeString", "(Ljava/nio/file/Path;Ljava/lang/CharSequence;)",
				new Class<?>[] { Path.class, CharSequence.class, OpenOption[].class },
				new Object[] { folder.resolve("Notes.txt"), policy.toString(), new OpenOption[0] }, null);
		assertThatCode(() -> BaselineAdviceProbe.check(mode(), "overwrite", writeText)).doesNotThrowAnyException();
	}

	/**
	 * Text written into a data stream is content, so naming the policy in it
	 * changes nothing.
	 *
	 * @param method the {@code DataOutputStream} method writing text
	 */
	@ParameterizedTest
	@ValueSource(strings = { "writeUTF", "writeChars", "writeBytes" })
	void textWrittenIntoADataStreamIsContentNotAPath(String method) {
		Call writeText = new Call(DataOutputStream.class, method, "(Ljava/lang/String;)",
				new Class<?>[] { String.class }, new Object[] { policy.toString() },
				new DataOutputStream(new ByteArrayOutputStream()));
		assertThatCode(() -> BaselineAdviceProbe.check(mode(), "overwrite", writeText)).doesNotThrowAnyException();
	}

	/**
	 * The check never copies a collection argument, so no code of the tested code's
	 * own collection runs inside it.
	 */
	@Test
	void aCollectionArgumentIsNotCopied() {
		CopyRecordingList lines = new CopyRecordingList();
		lines.add(policy.toString());
		Call writeLines = new Call(Files.class, "write", "(Ljava/nio/file/Path;Ljava/lang/Iterable;)",
				new Class<?>[] { Path.class, Iterable.class, OpenOption[].class },
				new Object[] { folder.resolve("Notes.txt"), lines, new OpenOption[0] }, null);
		assertThatCode(() -> BaselineAdviceProbe.check(mode(), "overwrite", writeLines)).doesNotThrowAnyException();
		assertThat(lines.copied).isFalse();
	}

	/**
	 * The tested code's own option set is never iterated, so its code cannot run
	 * inside the check, and the call then needs every grant a channel could use.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void aStudentOptionSetIsNotIteratedAndNeedsEveryGrant() throws IOException {
		Path notes = Files.writeString(folder.resolve("Notes.txt"), "notes");
		AdviceSettings.set(mode(), "pathsAllowedToBeDeleted", new String[0]);
		IterationRecordingSet options = readOnly();
		assertThatThrownBy(() -> BaselineAdviceProbe.check(mode(), "read", openChannel(notes, options)))
				.isInstanceOf(SecurityException.class);
		assertThat(options.iterated).isFalse();
	}

	/**
	 * A JDK view wrapping the tested code's option set is not iterated either,
	 * since its iterator would call the wrapped set.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void aJdkViewOfAStudentOptionSetIsNotIterated() throws IOException {
		Path notes = Files.writeString(folder.resolve("Notes.txt"), "notes");
		AdviceSettings.set(mode(), "pathsAllowedToBeDeleted", new String[0]);
		IterationRecordingSet options = readOnly();
		assertThatThrownBy(() -> BaselineAdviceProbe.check(mode(), "read",
				openChannel(notes, Collections.unmodifiableSet(options)))).isInstanceOf(SecurityException.class);
		assertThat(options.iterated).isFalse();
	}

	/**
	 * Opening the policy file with the tested code's own option set counts as a
	 * write, whatever the set would claim, so it is refused.
	 */
	@Test
	void thePolicyOpenedWithAStudentOptionSetIsRefused() {
		IterationRecordingSet options = readOnly();
		assertRefused("read", openChannel(policy, options));
		assertThat(options.iterated).isFalse();
	}

	/**
	 * A JDK option set is read as usual, so a read-only channel needs no delete
	 * grant.
	 *
	 * @param kind how the set is made
	 * @throws IOException if the file cannot be written
	 */
	@ParameterizedTest
	@ValueSource(strings = { "setOf", "enumSet", "hashSet" })
	void aJdkOptionSetKeepsItsOptions(String kind) throws IOException {
		Path notes = Files.writeString(folder.resolve("Notes.txt"), "notes");
		AdviceSettings.set(mode(), "pathsAllowedToBeDeleted", new String[0]);
		Set<? extends OpenOption> options = switch (kind) {
		case "setOf" -> Set.of(StandardOpenOption.READ);
		case "enumSet" -> EnumSet.of(StandardOpenOption.READ);
		default -> new HashSet<OpenOption>(List.of(StandardOpenOption.READ));
		};
		assertThatCode(() -> BaselineAdviceProbe.check(mode(), "read", openChannel(notes, options)))
				.doesNotThrowAnyException();
	}

	/**
	 * A {@code ..} after a symbolic link leads where the link points, so a write
	 * reaching the policy that way is refused.
	 *
	 * @throws IOException if a folder or the link cannot be made
	 */
	@Test
	void aParentStepAfterALinkIsResolvedThroughTheLink() throws IOException {
		Path inner = Files.createDirectories(folder.resolve("inner"));
		Path elsewhere = Files.createDirectories(folder.resolve("elsewhere"));
		Path hop = elsewhere.resolve("hop");
		try {
			Files.createSymbolicLink(hop, inner);
		} catch (UnsupportedOperationException | IOException noLinks) {
			Assumptions.abort("This file system cannot make symbolic links: " + noLinks);
		}
		Path route = hop.resolve("..").resolve(policy.getFileName());
		Assumptions.assumeTrue(Files.exists(route) && Files.isSameFile(route, policy),
				"The route through the link does not exist");
		assertRefused("overwrite", write(route));
	}

	/** Moving the folder that holds the policy file is refused. */
	@Test
	void movingTheFolderOfThePolicyIsRefused() {
		assertRefused("overwrite", move(folder, folder.resolveSibling(folder.getFileName() + "-moved")));
	}

	/**
	 * Moving another folder beside the policy file follows the grants as usual.
	 *
	 * @throws IOException if the folder cannot be made
	 */
	@Test
	void movingAnotherFolderIsAllowed() throws IOException {
		Path inner = Files.createDirectories(folder.resolve("inner"));
		assertThatCode(() -> BaselineAdviceProbe.check(mode(), "overwrite", move(inner, folder.resolve("renamed"))))
				.doesNotThrowAnyException();
	}

	/** Without protected files, writing the same file follows the grants. */
	@Test
	void anEmptyProtectionChangesNothing() {
		AdviceSettings.set(mode(), "pathsProtectedFromWriting", new String[0]);
		assertThatCode(() -> BaselineAdviceProbe.check(mode(), "overwrite", write(policy))).doesNotThrowAnyException();
	}

	/**
	 * Resetting the settings clears the protection in both class loaders' copies.
	 */
	@Test
	void aResetClearsTheProtectionInBothCopies() {
		JupiterSecurityExtension.resetSettingsInStandardClassLoader();
		JupiterSecurityExtension.resetSettingsInBootstrapClassLoader();
		assertThat((Object) AdviceSettings.read(AOPMode.ASPECTJ, "pathsProtectedFromWriting")).isNull();
		assertThat((Object) AdviceSettings.read(AOPMode.INSTRUMENTATION, "pathsProtectedFromWriting")).isNull();
	}

	/**
	 * The refusal reads as the message of the selected language.
	 *
	 * @param language the language
	 */
	@ParameterizedTest
	@ValueSource(strings = { "en", "de" })
	void theRefusalUsesTheSelectedLanguage(String language) {
		Locale.setDefault(Locale.forLanguageTag(language));
		assertRefused("overwrite", write(policy));
	}

	/**
	 * A write through a link whose target does not exist yet follows the grants as
	 * usual, since it leads where the operating system would create the file.
	 *
	 * @throws IOException if the folder or the link cannot be made
	 */
	@Test
	void aWriteThroughADanglingLinkFollowsTheGrants() throws IOException {
		Path elsewhere = Files.createDirectories(folder.resolve("elsewhere"));
		Path dangling = elsewhere.resolve("dangling");
		makeLink(dangling, elsewhere.resolve("missing"));
		assertThatCode(() -> BaselineAdviceProbe.check(mode(), "overwrite", write(dangling)))
				.doesNotThrowAnyException();
	}

	/**
	 * A loop of links leads nowhere, so a write through it is refused.
	 *
	 * @throws IOException if the folder or the links cannot be made
	 */
	@Test
	void aWriteThroughALoopOfLinksIsRefused() throws IOException {
		Path elsewhere = Files.createDirectories(folder.resolve("elsewhere"));
		Path first = elsewhere.resolve("first");
		Path second = elsewhere.resolve("second");
		makeLink(first, second);
		makeLink(second, first);
		assertThatThrownBy(() -> BaselineAdviceProbe.check(mode(), "overwrite", write(first.resolve("file"))))
				.isInstanceOf(SecurityException.class);
	}

	/**
	 * A name given to a directory stream is read inside the stream's folder, which
	 * Ares cannot see, so deleting the policy's name through one is refused.
	 *
	 * @throws IOException if the folder cannot be opened
	 */
	@Test
	void deletingThePolicyNameThroughADirectoryStreamIsRefused() throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
			SecureDirectoryStream<Path> secure = secure(stream);
			assertRefused("delete", deleteThrough(secure, policy.getFileName()));
			assertRefused("delete", deleteThrough(secure, Path.of("inner/../" + policy.getFileName())));
		}
		assertThat(policy).exists();
	}

	/**
	 * Another relative name given to a directory stream follows the grants as
	 * usual.
	 *
	 * @throws IOException if the folder cannot be opened
	 */
	@Test
	void deletingAnotherNameThroughADirectoryStreamFollowsTheGrants() throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
			SecureDirectoryStream<Path> secure = secure(stream);
			assertThatCode(
					() -> BaselineAdviceProbe.check(mode(), "delete", deleteThrough(secure, Path.of("Notes.txt"))))
							.doesNotThrowAnyException();
		}
	}

	/**
	 * An absolute name given to a directory stream ignores the stream's folder, so
	 * deleting another file that way follows the grants as usual.
	 *
	 * @throws IOException if the folder cannot be opened
	 */
	@Test
	void anAbsoluteDeleteThroughADirectoryStreamFollowsTheGrants() throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
			SecureDirectoryStream<Path> secure = secure(stream);
			assertThatCode(() -> BaselineAdviceProbe.check(mode(), "delete",
					deleteThrough(secure, folder.resolve("Notes.txt")))).doesNotThrowAnyException();
		}
	}

	/**
	 * Without protected files, a relative name given to a directory stream follows
	 * the grants as before.
	 *
	 * @throws IOException if the folder cannot be opened
	 */
	@Test
	void aRelativeDeleteThroughADirectoryStreamWithoutProtectionFollowsTheGrants() throws IOException {
		AdviceSettings.set(mode(), "pathsProtectedFromWriting", new String[0]);
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
			SecureDirectoryStream<Path> secure = secure(stream);
			assertThatCode(
					() -> BaselineAdviceProbe.check(mode(), "delete", deleteThrough(secure, Path.of("Notes.txt"))))
							.doesNotThrowAnyException();
		}
	}

	/**
	 * A write target that is no valid path cannot be compared with the protected
	 * files, so the write is refused rather than let through.
	 */
	@Test
	void aWriteTargetThatIsNoPathIsRefused() {
		Call delete = new Call(File.class, "delete", "()Z", new Class<?>[0], new Object[0],
				new File("Policy\u0000.yaml"));
		assertThatThrownBy(() -> BaselineAdviceProbe.check(mode(), "delete", delete))
				.isInstanceOf(SecurityException.class).hasMessage(unresolvablePath());
	}

	/**
	 * A path of the tested code's own type given to a directory stream is refused
	 * before any of its code runs, since nested checks are skipped meanwhile.
	 *
	 * @throws IOException if the folder cannot be opened
	 */
	@Test
	void aPathOfTheTestedCodesOwnTypeIsRefusedBeforeItRuns() throws IOException {
		List<String> called = Collections.synchronizedList(new ArrayList<>());
		Path own = (Path) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { Path.class },
				(proxy, method, arguments) -> {
					called.add(method.getName());
					return null;
				});
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
			SecureDirectoryStream<Path> secure = secure(stream);
			assertThatThrownBy(() -> BaselineAdviceProbe.check(mode(), "delete", deleteThrough(secure, own)))
					.isInstanceOf(SecurityException.class);
		}
		assertThat(called).isEmpty();
	}

	/**
	 * A file channel that trusted code opened on the policy file and handed over
	 * cannot be truncated, while a channel on another file follows the grants.
	 *
	 * @throws IOException if a channel cannot be opened
	 */
	@Test
	void truncatingThePolicyThroughAHandedOverChannelIsRefused() throws IOException {
		try (FileChannel onPolicy = FileChannel.open(policy, StandardOpenOption.WRITE);
				FileChannel onNotes = FileChannel.open(folder.resolve("Notes.txt"), StandardOpenOption.CREATE,
						StandardOpenOption.WRITE)) {
			assertRefused("overwrite", truncate(onPolicy));
			assertThatCode(() -> BaselineAdviceProbe.check(mode(), "overwrite", truncate(onNotes)))
					.doesNotThrowAnyException();
		}
		assertThat(policy).hasContent("rules");
	}

	/**
	 * A write while the protected files were never set is refused, since Ares
	 * cannot tell which files to protect; a read still follows the grants.
	 *
	 * @throws IOException if the file cannot be written
	 */
	@Test
	void aWriteWithoutTheProtectionInstalledIsRefused() throws IOException {
		Path notes = Files.writeString(folder.resolve("Notes.txt"), "notes");
		AdviceSettings.set(mode(), "pathsProtectedFromWriting", null);
		assertThatThrownBy(() -> BaselineAdviceProbe.check(mode(), "overwrite", write(notes)))
				.isInstanceOf(SecurityException.class).hasMessage(Messages.localized(
						"security.advice.file.system.unknown.action", "policy file protection not installed"));
		Call read = new Call(Files.class, "readAllBytes", "(Ljava/nio/file/Path;)", new Class<?>[] { Path.class },
				new Object[] { notes }, null);
		assertThatCode(() -> BaselineAdviceProbe.check(mode(), "read", read)).doesNotThrowAnyException();
	}

	/**
	 * A call counted as a write that names no file, such as {@code new Formatter()}
	 * inside {@code String.format}, is not refused while the protected files were
	 * never set, since it cannot reach a policy file.
	 */
	@Test
	void aWriteThatNamesNoFileIsNotRefusedWithoutTheProtection() {
		AdviceSettings.set(mode(), "pathsProtectedFromWriting", null);
		Call formatter = new Call(Formatter.class, "<init>", "()", new Class<?>[0], new Object[0], null);
		assertThatCode(() -> BaselineAdviceProbe.check(mode(), "overwrite", formatter)).doesNotThrowAnyException();
	}

	/**
	 * A {@code FileChannel.truncate} call.
	 *
	 * @param channel the channel
	 * @return the call
	 */
	private static Call truncate(FileChannel channel) {
		return new Call(FileChannel.class, "truncate", "(J)", new Class<?>[] { long.class }, new Object[] { 0L },
				channel);
	}

	/**
	 * Returns a directory stream as the secure kind, or skips the test where the
	 * file system has none.
	 *
	 * @param stream the stream
	 * @return the same stream
	 */
	@SuppressWarnings("unchecked")
	private static SecureDirectoryStream<Path> secure(DirectoryStream<Path> stream) {
		Assumptions.assumeTrue(stream instanceof SecureDirectoryStream<?>,
				"This file system opens no secure directory streams");
		return (SecureDirectoryStream<Path>) stream;
	}

	/**
	 * A {@code SecureDirectoryStream.deleteFile} call.
	 *
	 * @param stream the stream
	 * @param target the name to delete
	 * @return the call
	 */
	private static Call deleteThrough(SecureDirectoryStream<Path> stream, Path target) {
		return new Call(SecureDirectoryStream.class, "deleteFile", "(Ljava/lang/Object;)V",
				new Class<?>[] { Object.class }, new Object[] { target }, stream);
	}

	/**
	 * The refusal for a write whose target Ares cannot place.
	 *
	 * @return the message
	 */
	private static String unresolvablePath() {
		return Messages.localized("security.advice.file.system.unknown.action", "unresolvable path");
	}

	/**
	 * Makes a symbolic link, or skips the test where the file system cannot.
	 *
	 * @param link   the link
	 * @param target where it points
	 */
	private static void makeLink(Path link, Path target) {
		try {
			Files.createSymbolicLink(link, target);
		} catch (UnsupportedOperationException | IOException noLinks) {
			Assumptions.abort("This file system cannot make symbolic links: " + noLinks);
		}
	}

	/**
	 * A {@code Files.move} call.
	 *
	 * @param source what is moved
	 * @param target where it goes
	 * @return the call
	 */
	private static Call move(Path source, Path target) {
		return new Call(Files.class, "move", "(Ljava/nio/file/Path;Ljava/nio/file/Path;)",
				new Class<?>[] { Path.class, Path.class, CopyOption[].class },
				new Object[] { source, target, new CopyOption[0] }, null);
	}

	/**
	 * A {@code Files.newByteChannel} call with an option set.
	 *
	 * @param target  the path
	 * @param options the option set
	 * @return the call
	 */
	private static Call openChannel(Path target, Set<? extends OpenOption> options) {
		return new Call(Files.class, "newByteChannel", "(Ljava/nio/file/Path;Ljava/util/Set;)",
				new Class<?>[] { Path.class, Set.class, FileAttribute[].class },
				new Object[] { target, options, new FileAttribute<?>[0] }, null);
	}

	/**
	 * An option set of the tested code's own class asking only to read.
	 *
	 * @return the set
	 */
	private static IterationRecordingSet readOnly() {
		IterationRecordingSet options = new IterationRecordingSet();
		options.add(StandardOpenOption.READ);
		options.iterated = false;
		return options;
	}

	/**
	 * A {@code Files.newOutputStream} call on a path.
	 *
	 * @param target the path
	 * @return the call
	 */
	private static Call write(Path target) {
		return new Call(Files.class, "newOutputStream", "(Ljava/nio/file/Path;)",
				new Class<?>[] { Path.class, OpenOption[].class },
				new Object[] { target, new OpenOption[] { StandardOpenOption.WRITE } }, null);
	}

	/**
	 * Requires the protected-file refusal naming the policy.
	 *
	 * @param action the action of the call
	 * @param call   the call
	 */
	private void assertRefused(String action, Call call) {
		assertThatThrownBy(() -> BaselineAdviceProbe.check(mode(), action, call)).isInstanceOf(SecurityException.class)
				.hasMessageContaining(policy.toString()).hasMessageContaining(reasonOfTheRefusal());
	}

	/** An option set that records whether it was iterated. */
	private static final class IterationRecordingSet extends HashSet<OpenOption> {

		/** Keeps the set serialisable. */
		private static final long serialVersionUID = 1L;

		/** Whether the set was iterated. */
		private boolean iterated;

		/**
		 * Records the iteration, then iterates.
		 *
		 * @return the iterator
		 */
		@Override
		public Iterator<OpenOption> iterator() {
			iterated = true;
			return super.iterator();
		}
	}

	/** A list that records whether it was copied into an array. */
	private static final class CopyRecordingList extends ArrayList<String> {

		/** Keeps the list serialisable. */
		private static final long serialVersionUID = 1L;

		/** Whether the list was copied into an array. */
		private boolean copied;

		/**
		 * Records the copy, then copies.
		 *
		 * @return the elements
		 */
		@Override
		public Object[] toArray() {
			copied = true;
			return super.toArray();
		}
	}

	/**
	 * The fixed text that ends the protected-file refusal in the current language.
	 *
	 * @return the text after the last value the message names
	 */
	private static String reasonOfTheRefusal() {
		String marker = "\u0001";
		String message = Messages.localized("security.advice.policy.file.protected", marker, marker, marker, marker);
		return message.substring(message.lastIndexOf(marker) + 1);
	}
}
