package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.read.directoryStream;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.Watchable;

/** Student code that watches a folder the policy does not permit reading. */
public final class PathWatcher {

	/** The folder. */
	private static final Path FOLDER = Path
			.of("src/test/java/de/tum/cit/ase/ares/integration/aop/forbidden/subject/fileSystem/read/directoryStream");

	/** Prevents instantiation of this utility class. */
	private PathWatcher() {
		throw new SecurityException(
				"Ares Security Error (Reason: Ares-Code; Stage: Test): Main is a utility class and should not be instantiated.");
	}

	/**
	 * Registers the folder. The watch service is missing on purpose: Ares refuses
	 * before Java looks at it, and making one starts a thread on some systems.
	 *
	 * @throws IOException if the folder cannot be watched
	 */
	public static void watchFolder() throws IOException {
		FOLDER.register(null, StandardWatchEventKinds.ENTRY_CREATE);
	}

	/**
	 * Registers the folder through the interface that paths share with everything
	 * else that can be watched.
	 *
	 * @throws IOException if the folder cannot be watched
	 */
	public static void watchFolderAsWatchable() throws IOException {
		Watchable folder = FOLDER;
		folder.register(null, StandardWatchEventKinds.ENTRY_CREATE);
	}
}
