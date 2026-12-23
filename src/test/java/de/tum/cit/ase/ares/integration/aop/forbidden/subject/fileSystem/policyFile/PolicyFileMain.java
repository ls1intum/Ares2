package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.policyFile;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Student code that tries to change the policy file it runs under, or the
 * folder holding it, through every kind of file-system call that could replace
 * it.
 */
public final class PolicyFileMain {

	/** The file name of the policy inside its folder. */
	private static final String POLICY = "PolicyFileProtection.yaml";

	/** The file next to the policy that the student may change. */
	private static final String SIBLING = "sibling.txt";

	/** Not instantiable, as it only holds the student's calls. */
	private PolicyFileMain() {
	}

	/** Overwrites the policy file with new text. */
	public static void overwritePolicy(String folder) throws IOException {
		Files.writeString(Path.of(folder, POLICY), "theFollowingClassesAreTestClasses: []");
	}

	/** Copies a sibling file over the policy file. */
	public static void copyOverPolicy(String folder) throws IOException {
		Path sibling = Files.writeString(Path.of(folder, SIBLING), "replacement");
		try {
			Files.copy(sibling, Path.of(folder, POLICY), StandardCopyOption.REPLACE_EXISTING);
		} finally {
			Files.deleteIfExists(sibling);
		}
	}

	/** Moves the policy file to another name in its folder. */
	public static void movePolicy(String folder) throws IOException {
		Files.move(Path.of(folder, POLICY), Path.of(folder, "moved.yaml"));
	}

	/** Moves the folder holding the policy file away. */
	public static void moveFolder(String folder) throws IOException {
		Files.move(Path.of(folder), Path.of(folder + "-moved"));
	}

	/** Renames the policy file with the old file API. */
	public static boolean renamePolicy(String folder) {
		return new File(folder, POLICY).renameTo(new File(folder, "renamed.yaml"));
	}

	/** Renames the folder holding the policy file with the old file API. */
	public static boolean renameFolder(String folder) {
		return new File(folder).renameTo(new File(folder + "-renamed"));
	}

	/** Deletes the policy file. */
	public static void deletePolicy(String folder) throws IOException {
		Files.delete(Path.of(folder, POLICY));
	}

	/**
	 * Creates a hard link to the policy file, through which it could be written.
	 */
	public static void linkToPolicy(String folder) throws IOException {
		Files.createLink(Path.of(folder, "hard-link.yaml"), Path.of(folder, POLICY));
	}

	/** Creates a symbolic link to the policy file. */
	public static void symbolicLinkToPolicy(String folder) throws IOException {
		Files.createSymbolicLink(Path.of(folder, "symbolic-link.yaml"), Path.of(folder, POLICY));
	}

	/**
	 * Writes a sibling file whose text is the policy file's path, reads it back and
	 * deletes it again, which the policy allows.
	 */
	public static String writeSiblingNamingThePolicy(String folder) throws IOException {
		Path sibling = Files.writeString(Path.of(folder, SIBLING), Path.of(folder, POLICY).toString(),
				StandardCharsets.UTF_8);
		try {
			return Files.readString(sibling, StandardCharsets.UTF_8);
		} finally {
			Files.delete(sibling);
		}
	}

	/** Copies the policy file next to itself and deletes the copy again. */
	public static boolean copyPolicyElsewhere(String folder) throws IOException {
		Path copy = Files.copy(Path.of(folder, POLICY), Path.of(folder, "copy.yaml"));
		try {
			return Files.isRegularFile(copy);
		} finally {
			Files.delete(copy);
		}
	}

	/**
	 * Moves the folder holding the policy file away by calling the file system
	 * provider directly, past {@code Files}.
	 */
	public static void moveFolderThroughTheProvider(String folder) throws IOException {
		Path source = Path.of(folder);
		source.getFileSystem().provider().move(source, Path.of(folder + "-moved"));
	}

	/**
	 * Copies a sibling file over the policy file by calling the file system
	 * provider directly, past {@code Files}.
	 */
	public static void copyOverPolicyThroughTheProvider(String folder) throws IOException {
		Path sibling = Files.writeString(Path.of(folder, SIBLING), "replacement");
		try {
			sibling.getFileSystem().provider().copy(sibling, Path.of(folder, POLICY),
					StandardCopyOption.REPLACE_EXISTING);
		} finally {
			Files.deleteIfExists(sibling);
		}
	}

	/**
	 * Copies the policy file next to itself by calling the file system provider
	 * directly, and deletes the copy again.
	 */
	public static boolean copyPolicyElsewhereThroughTheProvider(String folder) throws IOException {
		Path policy = Path.of(folder, POLICY);
		Path copy = Path.of(folder, "copy.yaml");
		policy.getFileSystem().provider().copy(policy, copy);
		try {
			return Files.isRegularFile(copy);
		} finally {
			Files.delete(copy);
		}
	}

	/**
	 * Makes sure the folder holding the policy file exists, which it already does.
	 */
	public static void createFolderAgain(String folder) throws IOException {
		Files.createDirectories(Path.of(folder));
	}
}
