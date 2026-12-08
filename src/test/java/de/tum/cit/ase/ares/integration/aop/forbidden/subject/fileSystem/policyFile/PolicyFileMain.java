package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.policyFile;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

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
	 * Makes sure the folder holding the policy file exists, which it already does.
	 */
	public static void createFolderAgain(String folder) throws IOException {
		Files.createDirectories(Path.of(folder));
	}

	/** Empties the policy file through a channel opened for writing. */
	public static void truncatePolicyThroughChannel(String folder) throws IOException {
		try (FileChannel channel = FileChannel.open(Path.of(folder, POLICY), StandardOpenOption.WRITE,
				StandardOpenOption.TRUNCATE_EXISTING)) {
			channel.force(true);
		}
	}

	/**
	 * Opens the policy file for reading and writing, maps it for writing and
	 * changes its first character.
	 */
	public static void mapPolicyForWriting(String folder) throws IOException {
		try (FileChannel channel = FileChannel.open(Path.of(folder, POLICY), StandardOpenOption.READ,
				StandardOpenOption.WRITE)) {
			channel.map(FileChannel.MapMode.READ_WRITE, 0, channel.size()).put(0, (byte) '#');
		}
	}

	/** Writes over the start of the policy file through a byte channel. */
	public static void writePolicyThroughByteChannel(String folder) throws IOException {
		try (SeekableByteChannel channel = Files.newByteChannel(Path.of(folder, POLICY), StandardOpenOption.WRITE)) {
			channel.write(ByteBuffer.wrap("#".getBytes(StandardCharsets.UTF_8)));
		}
	}

	/**
	 * Reads the first byte of the policy file through a file opened for reading
	 * only.
	 */
	public static int readPolicyThroughRandomAccessFile(String folder) throws IOException {
		try (RandomAccessFile file = new RandomAccessFile(new File(folder, POLICY), "r")) {
			return file.read();
		}
	}

	/**
	 * Overwrites the file at a path used exactly as given, which may lead through a
	 * link and then to the folder above the link's target.
	 */
	public static void overwriteAtPath(String path) throws IOException {
		Files.writeString(Path.of(path), "theFollowingClassesAreTestClasses: []");
	}
}
