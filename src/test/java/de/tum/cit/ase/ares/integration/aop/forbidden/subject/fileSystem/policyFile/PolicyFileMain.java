package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.policyFile;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.io.StringWriter;
import java.io.Writer;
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
import java.nio.file.attribute.FileTime;
import java.util.Properties;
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

	/**
	 * The modification time a touch sets: the first of January 2000, whole seconds,
	 * so every file system can store it and it differs from the current time.
	 */
	private static final FileTime TOUCHED = FileTime.fromMillis(946_684_800_000L);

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

	/**
	 * Creates a symbolic link to the policy file, by its absolute path, as a
	 * relative target counts from the folder of the link.
	 */
	public static void symbolicLinkToPolicy(String folder) throws IOException {
		Files.createSymbolicLink(Path.of(folder, "symbolic-link.yaml"), Path.of(folder, POLICY).toAbsolutePath());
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
	 * Sets the modification time of a file named relative to or within the opened
	 * folder to {@link #TOUCHED}, through an attribute view the folder hands out.
	 */
	private static void touchInOpenedFolder(String folder, Path file) throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of(folder))) {
			BasicFileAttributeView view = openSecure(stream).getFileAttributeView(file, BasicFileAttributeView.class);
			view.setTimes(TOUCHED, null, null);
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
	 * folder and deletes it again, which the policy allows. Returns whether the new
	 * modification time was read back.
	 */
	public static boolean touchSiblingThroughOpenedFolderByAbsolutePath(String folder) throws IOException {
		Path sibling = Files.writeString(Path.of(folder, SIBLING), "sibling");
		try {
			touchInOpenedFolder(folder, sibling.toAbsolutePath());
			return TOUCHED.equals(Files.getLastModifiedTime(sibling));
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

	/**
	 * Copies the policy file into a sibling through a channel transfer from a
	 * channel opened only to read it, reads the copy back and deletes it again.
	 */
	public static String transferPolicyIntoSibling(String folder) throws IOException {
		Path sibling = Path.of(folder, SIBLING);
		try (FileChannel policy = FileChannel.open(Path.of(folder, POLICY), StandardOpenOption.READ);
				FileChannel copy = FileChannel.open(sibling, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
			copy.transferFrom(policy, 0, policy.size());
		}
		try {
			return Files.readString(sibling, StandardCharsets.UTF_8);
		} finally {
			Files.delete(sibling);
		}
	}

	/**
	 * Copies the policy file into a sibling through a channel transfer to the
	 * sibling, reads the copy back and deletes it again.
	 */
	public static String transferPolicyToSibling(String folder) throws IOException {
		Path sibling = Path.of(folder, SIBLING);
		try (FileChannel policy = FileChannel.open(Path.of(folder, POLICY), StandardOpenOption.READ);
				FileChannel copy = FileChannel.open(sibling, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
			policy.transferTo(0, policy.size(), copy);
		}
		try {
			return Files.readString(sibling, StandardCharsets.UTF_8);
		} finally {
			Files.delete(sibling);
		}
	}

	/**
	 * Stores properties into a sibling through a stream and as XML with the policy
	 * file's path as comment, and through a writer with a comment naming a file
	 * outside the allowed folder, and deletes the sibling again.
	 */
	public static boolean storePropertiesNamingThePolicy(String folder) throws IOException {
		String policy = Path.of(folder, POLICY).toString();
		Path sibling = Path.of(folder, SIBLING);
		Properties properties = new Properties();
		properties.setProperty("key", "value");
		try {
			try (OutputStream out = Files.newOutputStream(sibling)) {
				properties.store(out, policy);
			}
			try (Writer writer = Files.newBufferedWriter(sibling, StandardCharsets.UTF_8)) {
				properties.store(writer, "outside.txt");
			}
			try (OutputStream out = Files.newOutputStream(sibling)) {
				properties.storeToXML(out, policy);
			}
			return Files.readString(sibling, StandardCharsets.UTF_8).contains(policy);
		} finally {
			Files.deleteIfExists(sibling);
		}
	}

	/** Transfers a sibling into the given channel, which the test opened. */
	public static void transferSiblingInto(String folder, FileChannel target) throws IOException {
		Path sibling = Files.writeString(Path.of(folder, SIBLING), "changed", StandardCharsets.UTF_8);
		try (FileChannel source = FileChannel.open(sibling, StandardOpenOption.READ)) {
			target.transferFrom(source, 0, source.size());
		} finally {
			Files.deleteIfExists(sibling);
		}
	}

	/** Transfers a sibling to the given channel, which the test opened. */
	public static void transferSiblingTo(String folder, FileChannel target) throws IOException {
		Path sibling = Files.writeString(Path.of(folder, SIBLING), "changed", StandardCharsets.UTF_8);
		try (FileChannel source = FileChannel.open(sibling, StandardOpenOption.READ)) {
			source.transferTo(0, source.size(), target);
		} finally {
			Files.deleteIfExists(sibling);
		}
	}

	/** Stores properties into the given stream, which the test opened. */
	public static void storePropertiesInto(OutputStream out) throws IOException {
		Properties properties = new Properties();
		properties.setProperty("key", "changed");
		properties.store(out, "changed");
	}

	/** Copies a new sibling into the given stream, which the test opened. */
	public static void copySiblingInto(String folder, OutputStream out) throws IOException {
		Path sibling = Files.writeString(Path.of(folder, SIBLING), "changed", StandardCharsets.UTF_8);
		try {
			Files.copy(sibling, out);
		} finally {
			Files.deleteIfExists(sibling);
		}
	}

	/**
	 * Stores properties into a buffer around the given stream, which the test
	 * opened.
	 */
	public static void storePropertiesIntoBuffered(OutputStream out) throws IOException {
		Properties properties = new Properties();
		properties.setProperty("key", "changed");
		properties.store(new BufferedOutputStream(out), "");
	}

	/**
	 * Stores properties into a new stream on the file descriptor of the given
	 * stream, which the test opened on a file.
	 */
	public static void storePropertiesIntoDescriptorAlias(OutputStream out) throws IOException {
		Properties properties = new Properties();
		properties.setProperty("key", "changed");
		properties.store(new FileOutputStream(((FileOutputStream) out).getFD()), "");
	}

	/**
	 * Stores properties through a writer around the given stream, which the test
	 * opened.
	 */
	public static void storePropertiesThroughWriter(OutputStream out) throws IOException {
		Properties properties = new Properties();
		properties.setProperty("key", "changed");
		PrintWriter writer = new PrintWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
		properties.store(writer, "");
		writer.flush();
	}

	/** Copies a new sibling into memory and returns what arrived there. */
	public static String copySiblingIntoMemory(String folder) throws IOException {
		Path sibling = Files.writeString(Path.of(folder, SIBLING), "changed", StandardCharsets.UTF_8);
		try {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			Files.copy(sibling, out);
			return out.toString(StandardCharsets.UTF_8);
		} finally {
			Files.deleteIfExists(sibling);
		}
	}

	/**
	 * Copies a new sibling into a buffered stream on another file beside the policy
	 * and returns what arrived there.
	 */
	public static String copySiblingIntoStreamOnAnotherSibling(String folder) throws IOException {
		Path sibling = Files.writeString(Path.of(folder, SIBLING), "changed", StandardCharsets.UTF_8);
		Path copy = Path.of(folder, "copy.txt");
		try {
			try (OutputStream out = new BufferedOutputStream(new FileOutputStream(copy.toString()))) {
				Files.copy(sibling, out);
			}
			return Files.readString(copy, StandardCharsets.UTF_8);
		} finally {
			Files.deleteIfExists(sibling);
			Files.deleteIfExists(copy);
		}
	}

	/**
	 * Stores properties into a stream class of the student code around the given
	 * stream, which the test opened.
	 */
	public static void storePropertiesIntoOwnStream(OutputStream out) throws IOException {
		Properties properties = new Properties();
		properties.setProperty("key", "changed");
		properties.store(new OwnStream(out), "");
	}

	/**
	 * Copies a new sibling into a stream class of the student code that keeps it in
	 * memory, and deletes the sibling again.
	 */
	public static void copySiblingIntoOwnStream(String folder) throws IOException {
		Path sibling = Files.writeString(Path.of(folder, SIBLING), "changed", StandardCharsets.UTF_8);
		try {
			Files.copy(sibling, new OwnStream(new ByteArrayOutputStream()));
		} finally {
			Files.deleteIfExists(sibling);
		}
	}

	/**
	 * Stores properties into the standard output and into a string writer, and
	 * tells whether the writer received them.
	 */
	public static boolean storePropertiesIntoStandardOutputAndAWriter() throws IOException {
		Properties properties = new Properties();
		properties.setProperty("key", "value");
		properties.store(System.out, "standard output");
		StringWriter writer = new StringWriter();
		properties.store(writer, "");
		return writer.toString().contains("key=value");
	}

	/** A stream class of the student code that passes its bytes on. */
	private static final class OwnStream extends OutputStream {

		/** Where the bytes go. */
		private final OutputStream wrapped;

		/** Wraps a stream. */
		OwnStream(OutputStream wrapped) {
			this.wrapped = wrapped;
		}

		/** Passes one byte on. */
		@Override
		public void write(int b) throws IOException {
			wrapped.write(b);
		}
	}
}
