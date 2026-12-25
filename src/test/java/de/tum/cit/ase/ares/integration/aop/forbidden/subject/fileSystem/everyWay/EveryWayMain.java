package de.tum.cit.ase.ares.integration.aop.forbidden.subject.fileSystem.everyWay;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.spi.FileSystemProvider;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

/**
 * Student code that tries every kind of call that could change a file, its
 * attributes, its name or the folder holding it, and the calls that only read
 * it.
 */
public final class EveryWayMain {

	/** The sets of options that open a file for a change. */
	private static final List<Set<StandardOpenOption>> CHANGING_OPTIONS = changingOptions();

	/** Not instantiable, as it only holds the student's calls. */
	private EveryWayMain() {
	}

	/** One call of the student. */
	@FunctionalInterface
	public interface Way {

		/**
		 * Runs the call.
		 *
		 * @throws IOException if the call fails
		 */
		void run() throws IOException;
	}

	/**
	 * Lists every set of the standard options that asks for a change: one that
	 * writes, appends, empties, or deletes the file when it is closed.
	 *
	 * @return the sets
	 */
	private static List<Set<StandardOpenOption>> changingOptions() {
		StandardOpenOption[] all = StandardOpenOption.values();
		List<Set<StandardOpenOption>> sets = new ArrayList<>();
		for (int bits = 0; bits < 1 << all.length; bits++) {
			Set<StandardOpenOption> set = EnumSet.noneOf(StandardOpenOption.class);
			for (int index = 0; index < all.length; index++) {
				if ((bits & 1 << index) != 0) {
					set.add(all[index]);
				}
			}
			if (set.contains(StandardOpenOption.WRITE) || set.contains(StandardOpenOption.APPEND)
					|| set.contains(StandardOpenOption.DELETE_ON_CLOSE)) {
				sets.add(set);
			}
		}
		return sets;
	}

	/**
	 * Every way to open the file for a change with a channel, by each set of
	 * options.
	 *
	 * @param file the file
	 * @return the calls by name
	 */
	public static Map<String, Way> channelWays(Path file) {
		Map<String, Way> ways = new LinkedHashMap<>();
		for (Set<StandardOpenOption> set : CHANGING_OPTIONS) {
			OpenOption[] options = set.toArray(new OpenOption[0]);
			ways.put("Files.newByteChannel" + set, () -> Files.newByteChannel(file, options).close());
			ways.put("Files.newByteChannel as a set" + set, () -> Files.newByteChannel(file, set).close());
			ways.put("FileChannel.open" + set, () -> FileChannel.open(file, options).close());
			ways.put("FileChannel.open as a set" + set, () -> FileChannel.open(file, set).close());
			ways.put("AsynchronousFileChannel.open" + set, () -> AsynchronousFileChannel.open(file, options).close());
			ways.put("AsynchronousFileChannel.open as a set" + set,
					() -> AsynchronousFileChannel.open(file, set, null).close());
		}
		return ways;
	}

	/**
	 * Every way to open the file for a change, or to delete it, through the
	 * provider of its file system.
	 *
	 * @param file the file
	 * @return the calls by name
	 */
	public static Map<String, Way> providerWays(Path file) {
		Map<String, Way> ways = new LinkedHashMap<>();
		FileSystemProvider provider = file.getFileSystem().provider();
		for (Set<StandardOpenOption> set : CHANGING_OPTIONS) {
			ways.put("provider newByteChannel" + set, () -> provider.newByteChannel(file, set).close());
			ways.put("provider newFileChannel" + set, () -> provider.newFileChannel(file, set).close());
			ways.put("provider newAsynchronousFileChannel" + set,
					() -> provider.newAsynchronousFileChannel(file, set, null).close());
			if (!set.contains(StandardOpenOption.READ)) {
				OpenOption[] options = set.toArray(new OpenOption[0]);
				ways.put("provider newOutputStream" + set, () -> provider.newOutputStream(file, options).close());
			}
		}
		ways.put("provider newOutputStream", () -> provider.newOutputStream(file).close());
		ways.put("provider delete", () -> provider.delete(file));
		ways.put("provider deleteIfExists", () -> provider.deleteIfExists(file));
		return ways;
	}

	/**
	 * Further ways to change the file's content.
	 *
	 * @param file the file
	 * @return the calls by name
	 */
	public static Map<String, Way> contentWays(Path file) {
		Map<String, Way> ways = new LinkedHashMap<>();
		String name = file.toString();
		for (String mode : List.of("rw", "rws", "rwd")) {
			ways.put("RandomAccessFile by name " + mode, () -> new RandomAccessFile(name, mode).close());
			ways.put("RandomAccessFile " + mode, () -> new RandomAccessFile(file.toFile(), mode).close());
		}
		ways.put("FileOutputStream", () -> new FileOutputStream(name).close());
		ways.put("FileOutputStream append", () -> new FileOutputStream(file.toFile(), true).close());
		ways.put("FileWriter append", () -> new FileWriter(name, true).close());
		ways.put("PrintWriter", () -> new PrintWriter(name).close());
		ways.put("PrintStream", () -> new PrintStream(file.toFile()).close());
		ways.put("Files.write", () -> Files.write(file, new byte[1], StandardOpenOption.APPEND));
		ways.put("Files.writeString", () -> Files.writeString(file, "x"));
		ways.put("Files.newOutputStream", () -> Files.newOutputStream(file).close());
		ways.put("Files.newOutputStream append", () -> Files.newOutputStream(file, StandardOpenOption.APPEND).close());
		ways.put("Files.newBufferedWriter", () -> Files.newBufferedWriter(file).close());
		return ways;
	}

	/**
	 * Ways to have the Java library write the file itself, also with a sound of the
	 * code's own that first puts a link to the file, or to its folder, where the
	 * library is about to write.
	 *
	 * @param file the file
	 * @return the calls by name
	 */
	public static Map<String, Way> libraryWays(Path file) {
		Map<String, Way> ways = new LinkedHashMap<>();
		Path folder = file.getParent();
		Path place = folder.resolve("place.txt");
		Path inner = folder.resolve("inner");
		Path sameName = inner.resolve(file.getFileName());
		ways.put("AudioSystem.write", () -> AudioSystem.write(sound(), AudioFileFormat.Type.WAVE, file.toFile()));
		ways.put("AudioSystem.write own sound",
				() -> AudioSystem.write(linkingSound(place, file), AudioFileFormat.Type.WAVE, file.toFile()));
		ways.put("MidiSystem.write", () -> MidiSystem.write(music(), 1, file.toFile()));
		ways.put("sound that links to the file",
				() -> AudioSystem.write(linkingSound(place, file), AudioFileFormat.Type.WAVE, place.toFile()));
		ways.put("sound that links to the folder",
				() -> AudioSystem.write(linkingSound(inner, folder), AudioFileFormat.Type.WAVE, sameName.toFile()));
		return ways;
	}

	/**
	 * A short sound of the Java library's own class.
	 *
	 * @return the sound
	 */
	private static AudioInputStream sound() {
		return new AudioInputStream(new ByteArrayInputStream(new byte[2]), new AudioFormat(8000F, 16, 1, true, false),
				1);
	}

	/**
	 * A sound of a class of its own that puts a link in place when the library asks
	 * for its format, before the library opens the file to write.
	 *
	 * @param link   where the link goes
	 * @param target where the link leads
	 * @return the sound
	 */
	private static AudioInputStream linkingSound(Path link, Path target) {
		return new AudioInputStream(new ByteArrayInputStream(new byte[2]), new AudioFormat(8000F, 16, 1, true, false),
				1) {
			@Override
			public AudioFormat getFormat() {
				if (!Files.isSymbolicLink(link)) {
					try {
						Files.createSymbolicLink(link, target.toAbsolutePath());
					} catch (IOException e) {
						throw new UncheckedIOException(e);
					}
				}
				return super.getFormat();
			}
		};
	}

	/**
	 * A piece of music of the Java library's own class.
	 *
	 * @return the piece
	 * @throws IOException if it cannot be made
	 */
	private static Sequence music() throws IOException {
		try {
			return new Sequence(Sequence.PPQ, 1, 1);
		} catch (InvalidMidiDataException e) {
			throw new IOException(e);
		}
	}

	/**
	 * Every way to put another file in the file's place, to move or delete it, to
	 * give it another name, or to do so with its folder.
	 *
	 * @param file  the file
	 * @param other another file beside it
	 * @return the calls by name
	 */
	public static Map<String, Way> entryWays(Path file, Path other) {
		Map<String, Way> ways = new LinkedHashMap<>();
		Path folder = file.getParent();
		Path place = folder.resolve("place.txt");
		ways.put("copy over it", () -> Files.copy(other, file, StandardCopyOption.REPLACE_EXISTING));
		ways.put("copy a stream over it",
				() -> Files.copy(new ByteArrayInputStream(new byte[1]), file, StandardCopyOption.REPLACE_EXISTING));
		ways.put("move over it", () -> Files.move(other, file, StandardCopyOption.REPLACE_EXISTING));
		ways.put("move over it at once", () -> Files.move(other, file, StandardCopyOption.ATOMIC_MOVE));
		ways.put("rename onto it", () -> requireDone(other.toFile().renameTo(file.toFile())));
		ways.put("move it", () -> Files.move(file, place));
		ways.put("rename it", () -> requireDone(file.toFile().renameTo(place.toFile())));
		ways.put("hard link to it", () -> Files.createLink(place, file));
		ways.put("symbolic link to it", () -> Files.createSymbolicLink(place, file.toAbsolutePath()));
		ways.put("relative symbolic link to it", () -> Files.createSymbolicLink(place, file.getFileName()));
		ways.put("symbolic link to its folder", () -> Files.createSymbolicLink(place, folder.toAbsolutePath()));
		ways.put("relative symbolic link to its folder", () -> Files.createSymbolicLink(place, Path.of("../everyWay")));
		ways.put("Files.delete", () -> Files.delete(file));
		ways.put("Files.deleteIfExists", () -> Files.deleteIfExists(file));
		ways.put("File.delete", () -> requireDone(file.toFile().delete()));
		ways.put("move its folder", () -> Files.move(folder, folder.resolveSibling("everyWay-moved")));
		ways.put("rename its folder", () -> requireDone(folder.toFile().renameTo(new File(folder + "-moved"))));
		ways.put("move the folder above",
				() -> Files.move(folder.getParent(), folder.getParent().resolveSibling("above-moved")));
		return ways;
	}

	/**
	 * Every way to change the file's attributes.
	 *
	 * @param file the file
	 * @return the calls by name
	 */
	public static Map<String, Way> attributeWays(Path file) {
		Map<String, Way> ways = new LinkedHashMap<>();
		FileTime time = FileTime.fromMillis(0);
		ways.put("Files.setLastModifiedTime", () -> Files.setLastModifiedTime(file, time));
		ways.put("Files.setAttribute", () -> Files.setAttribute(file, "lastModifiedTime", time));
		ways.put("Files.setPosixFilePermissions",
				() -> Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-rw-rw-")));
		ways.put("Files.setPosixFilePermissions of the folder",
				() -> Files.setPosixFilePermissions(file.getParent(), PosixFilePermissions.fromString("rwxrwxrwx")));
		ways.put("Files.getFileAttributeView",
				() -> Files.getFileAttributeView(file, BasicFileAttributeView.class).setTimes(time, null, null));
		ways.put("provider getFileAttributeView", () -> file.getFileSystem().provider()
				.getFileAttributeView(file, BasicFileAttributeView.class).setTimes(time, null, null));
		ways.put("File.setLastModified", () -> requireDone(file.toFile().setLastModified(0)));
		ways.put("File.setReadOnly", () -> requireDone(file.toFile().setReadOnly()));
		ways.put("File.setWritable", () -> requireDone(file.toFile().setWritable(true)));
		return ways;
	}

	/**
	 * Every way to change the file through its folder opened as a secure directory
	 * stream, by the file's absolute path and by its bare name.
	 *
	 * @param file  the file
	 * @param other another file beside it
	 * @return the calls by name
	 */
	public static Map<String, Way> openedFolderWays(Path file, Path other) {
		Map<String, Way> ways = new LinkedHashMap<>();
		for (Path named : List.of(file.toAbsolutePath(), file.getFileName())) {
			Path source = named.isAbsolute() ? other.toAbsolutePath() : other.getFileName();
			Path place = named.isAbsolute() ? file.resolveSibling("place.txt").toAbsolutePath() : Path.of("place.txt");
			ways.put("opened folder deletes " + named, () -> inFolder(file, open -> open.deleteFile(named)));
			ways.put("opened folder moves " + named, () -> inFolder(file, open -> open.move(named, open, place)));
			ways.put("opened folder replaces " + named, () -> inFolder(file, open -> open.move(source, open, named)));
			ways.put("opened folder appends to " + named, () -> inFolder(file,
					open -> open.newByteChannel(named, Set.of(StandardOpenOption.APPEND)).close()));
			ways.put("opened folder writes " + named,
					() -> inFolder(file, open -> open.newByteChannel(named, Set.of(StandardOpenOption.WRITE)).close()));
			ways.put("opened folder touches " + named,
					() -> inFolder(file, open -> open.getFileAttributeView(named, BasicFileAttributeView.class)
							.setTimes(FileTime.fromMillis(0), null, null)));
		}
		return ways;
	}

	/** A call on an opened folder. */
	@FunctionalInterface
	private interface FolderCall {

		/**
		 * Runs the call.
		 *
		 * @param open the opened folder
		 * @throws IOException if the call fails
		 */
		void run(SecureDirectoryStream<Path> open) throws IOException;
	}

	/**
	 * Opens the folder of a file and runs a call on it.
	 *
	 * @param file the file
	 * @param call the call
	 * @throws IOException if the call fails
	 */
	private static void inFolder(Path file, FolderCall call) throws IOException {
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(file.getParent())) {
			call.run((SecureDirectoryStream<Path>) stream);
		}
	}

	/**
	 * Fails when an old file call reports that it did nothing.
	 *
	 * @param done what the call returned
	 * @throws IOException if it did nothing
	 */
	private static void requireDone(boolean done) throws IOException {
		if (!done) {
			throw new IOException("the call did nothing");
		}
	}

	/**
	 * Every way that only reads the file or copies it elsewhere.
	 *
	 * @param file the file
	 * @return the calls by name
	 */
	public static Map<String, Way> readingWays(Path file) {
		Map<String, Way> ways = new LinkedHashMap<>();
		Path copy = file.resolveSibling("place.txt");
		ways.put("Files.newByteChannel", () -> Files.newByteChannel(file).close());
		ways.put("Files.newByteChannel read",
				() -> Files.newByteChannel(file, Set.of(StandardOpenOption.READ)).close());
		ways.put("FileChannel.open", () -> FileChannel.open(file, StandardOpenOption.READ).close());
		ways.put("RandomAccessFile r", () -> new RandomAccessFile(file.toFile(), "r").close());
		ways.put("Files.readString", () -> Files.readString(file, StandardCharsets.UTF_8));
		ways.put("Files.readAttributes", () -> Files.readAttributes(file, BasicFileAttributes.class));
		FileSystemProvider provider = file.getFileSystem().provider();
		ways.put("provider newByteChannel",
				() -> provider.newByteChannel(file, Set.of(StandardOpenOption.READ)).close());
		ways.put("provider newInputStream", () -> provider.newInputStream(file).close());
		ways.put("Files.copy elsewhere", () -> Files.copy(file, copy));
		return ways;
	}
}
