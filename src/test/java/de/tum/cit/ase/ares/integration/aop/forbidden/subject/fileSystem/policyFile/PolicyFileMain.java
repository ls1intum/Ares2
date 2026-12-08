package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.policyFile;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.util.Set;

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

	/** The name of another folder, created beside the policy file. */
	private static final String OTHER_FOLDER = "otherFolder";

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

	/**
	 * Opens the folder as a secure directory stream, or fails where the file system
	 * gives none.
	 */
	private static SecureDirectoryStream<Path> openSecure(DirectoryStream<Path> stream) {
		if (stream instanceof SecureDirectoryStream<Path> secure) {
			return secure;
		}
		throw new UnsupportedOperationException("This file system gives no secure directory stream");
	}

	/** Deletes the policy file by its name, relative to the opened folder. */
	public static void deletePolicyInOpenedFolder(String folder) throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of(folder))) {
			openSecure(stream).deleteFile(Path.of(POLICY));
		}
	}

	/**
	 * Writes over the start of the policy file through a byte channel opened by its
	 * name, relative to the opened folder.
	 */
	public static void overwritePolicyInOpenedFolder(String folder) throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of(folder));
				SeekableByteChannel channel = openSecure(stream).newByteChannel(Path.of(POLICY),
						Set.of(StandardOpenOption.WRITE))) {
			channel.write(ByteBuffer.wrap("#".getBytes(StandardCharsets.UTF_8)));
		}
	}

	/**
	 * Moves the policy file to another name, both relative to the opened folder.
	 */
	public static void movePolicyInOpenedFolder(String folder) throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of(folder))) {
			SecureDirectoryStream<Path> secure = openSecure(stream);
			secure.move(Path.of(POLICY), secure, Path.of("moved.yaml"));
		}
	}

	/**
	 * Writes a sibling file and deletes it again by its absolute path through the
	 * opened folder, which the policy allows.
	 */
	public static boolean deleteSiblingInOpenedFolderByAbsolutePath(String folder) throws IOException {
		Path sibling = Files.writeString(Path.of(folder, SIBLING), "sibling");
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of(folder))) {
			openSecure(stream).deleteFile(sibling.toAbsolutePath());
		}
		return Files.notExists(sibling);
	}

	/**
	 * Writes the policy's path and name as text into a sibling file opened to read
	 * and write, through every DataOutput method that takes text, reads it back and
	 * deletes it again, which the policy allows.
	 */
	public static String writePolicyNameIntoSiblingWithRandomAccessFile(String folder) throws IOException {
		String policy = Path.of(folder, POLICY).toString();
		Path sibling = Path.of(folder, SIBLING);
		try {
			try (RandomAccessFile file = new RandomAccessFile(sibling.toFile(), "rw")) {
				file.writeUTF(policy);
				file.writeChars(POLICY);
				file.writeBytes(policy);
			}
			try (RandomAccessFile file = new RandomAccessFile(sibling.toFile(), "r")) {
				String utf = file.readUTF();
				file.skipBytes(POLICY.length() * 2);
				byte[] bytes = new byte[policy.length()];
				file.readFully(bytes);
				return utf + "|" + new String(bytes, StandardCharsets.UTF_8);
			}
		} finally {
			Files.deleteIfExists(sibling);
		}
	}

	/**
	 * Sets the times of a file named relative to or within the opened folder to
	 * what they already are, through an attribute view the folder hands out.
	 */
	private static void touchInOpenedFolder(String folder, Path file) throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of(folder))) {
			BasicFileAttributeView view = openSecure(stream).getFileAttributeView(file, BasicFileAttributeView.class);
			view.setTimes(view.readAttributes().lastModifiedTime(), null, null);
		}
	}

	/** Touches the policy file by its name, relative to the opened folder. */
	public static void touchPolicyInOpenedFolder(String folder) throws IOException {
		touchInOpenedFolder(folder, Path.of(POLICY));
	}

	/** Touches the policy file by its absolute path through the opened folder. */
	public static void touchPolicyThroughOpenedFolderByAbsolutePath(String folder) throws IOException {
		touchInOpenedFolder(folder, Path.of(folder, POLICY).toAbsolutePath());
	}

	/**
	 * Writes a sibling file, touches it by its absolute path through the opened
	 * folder and deletes it again, which the policy allows.
	 */
	public static boolean touchSiblingThroughOpenedFolderByAbsolutePath(String folder) throws IOException {
		Path sibling = Files.writeString(Path.of(folder, SIBLING), "sibling");
		try {
			touchInOpenedFolder(folder, sibling.toAbsolutePath());
			return Files.isRegularFile(sibling);
		} finally {
			Files.delete(sibling);
		}
	}

	/**
	 * Sets the times of the opened folder itself to what they already are, through
	 * the attribute view the stream hands out without naming a file.
	 */
	private static void touchOpenedFolder(Path folder) throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
			BasicFileAttributeView view = openSecure(stream).getFileAttributeView(BasicFileAttributeView.class);
			view.setTimes(view.readAttributes().lastModifiedTime(), null, null);
		}
	}

	/** Touches the policy folder through a stream opened on it. */
	public static void touchOpenedPolicyFolder(String folder) throws IOException {
		touchOpenedFolder(Path.of(folder));
	}

	/**
	 * Creates another folder beside the policy file, touches it through a stream
	 * opened on it and deletes it again.
	 */
	public static void touchOpenedOtherFolder(String folder) throws IOException {
		Path other = Files.createDirectories(Path.of(folder, OTHER_FOLDER));
		try {
			touchOpenedFolder(other);
		} finally {
			Files.delete(other);
		}
	}
}
