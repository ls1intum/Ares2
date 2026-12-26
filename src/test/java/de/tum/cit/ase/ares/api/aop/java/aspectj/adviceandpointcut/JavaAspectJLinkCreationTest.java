package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.swing.plaf.basic.BasicDirectoryModel;

import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.aop.AOPMode;
import de.tum.cit.ase.ares.testutilities.LinkCreationContract;

import example.student.BaselineAdviceProbe.Call;

/**
 * Runs the link creation and grant pinning checks against the AspectJ backend.
 */
class JavaAspectJLinkCreationTest extends LinkCreationContract {

	/**
	 * Selects the backend.
	 *
	 * @return {@link AOPMode#ASPECTJ}
	 */
	@Override
	protected AOPMode mode() {
		return AOPMode.ASPECTJ;
	}

	/**
	 * Wraps a path in this backend's file target.
	 *
	 * @param path the path
	 * @return the file target
	 */
	@Override
	protected Object fileTarget(Path path) {
		return new FileTarget(path, false);
	}

	/**
	 * Renaming a file through a file chooser's model may not make it readable or
	 * runnable either, also when the code calls it on a class of its own. The JDK
	 * renames the file where AspectJ does not see it.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aDirectoryModelRenameAddsNoAccessToAFile() throws IOException {
		Path hidden = Files.createDirectories(root.resolve("hidden"));
		Path scratch = Files.createDirectories(root.resolve("scratch"));
		Path secret = Files.writeString(hidden.resolve("secret.txt"), "secret");
		Path moved = scratch.resolve("moved");
		String[] both = new String[] { scratch.toString(), hidden.toString() };
		for (Class<?> owner : new Class<?>[] { BasicDirectoryModel.class, IdleDirectoryModel.class }) {
			install(new String[] { scratch.toString() }, both, both);
			assertThatThrownBy(() -> check("overwrite", rename(owner, secret, moved)))
					.isInstanceOf(SecurityException.class).hasMessageContaining("secret.txt");
			install(both, both, both);
			grantExecution(scratch);
			assertThatThrownBy(() -> check("overwrite", rename(owner, secret, moved)))
					.isInstanceOf(SecurityException.class).hasMessageContaining("secret.txt");
			install(both, both, both);
			assertThatCode(() -> check("overwrite", rename(owner, secret, moved))).doesNotThrowAnyException();
		}
	}

	/**
	 * Renaming a folder through a file chooser's model may not carry an unreadable
	 * file to a readable name. Once the file may be read, the rename is allowed.
	 *
	 * @throws IOException if a file cannot be written
	 */
	@Test
	void aDirectoryModelRenameAddsNoAccessInsideAFolder() throws IOException {
		Path folder = Files.createDirectories(root.resolve("hidden/folder"));
		Path scratch = Files.createDirectories(root.resolve("scratch"));
		Files.writeString(folder.resolve("secret.txt"), "secret");
		Path moved = scratch.resolve("moved");
		String readable = moved.resolve("secret.txt").toString();
		String[] both = new String[] { scratch.toString(), root.resolve("hidden").toString() };
		install(new String[] { readable }, both, both);

		assertThatThrownBy(() -> check("overwrite", rename(BasicDirectoryModel.class, folder, moved)))
				.isInstanceOf(SecurityException.class).hasMessageContaining("secret.txt");
		install(new String[] { readable, folder.toString() }, both, both);
		assertThatCode(() -> check("overwrite", rename(BasicDirectoryModel.class, folder, moved)))
				.doesNotThrowAnyException();
	}

	/**
	 * A {@code BasicDirectoryModel.renameFile} call.
	 *
	 * @param owner       the class the code calls it on
	 * @param source      the file to rename
	 * @param destination its new place
	 * @return the call
	 */
	private static Call rename(Class<?> owner, Path source, Path destination) {
		return new Call(owner, "renameFile", "(Ljava/io/File;Ljava/io/File;)",
				new Class<?>[] { File.class, File.class }, new Object[] { source.toFile(), destination.toFile() },
				new IdleDirectoryModel());
	}

	/** A model that lists no folder, so it needs no file chooser. */
	private static final class IdleDirectoryModel extends BasicDirectoryModel {

		/** Makes the model without a file chooser. */
		private IdleDirectoryModel() {
			super(null);
		}

		/** Lists nothing. */
		@Override
		public void validateFileCache() {
		}
	}
}
