package de.tum.cit.ase.ares.api.policy.policySubComponents;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.util.LruCache;

/**
 * Works out which classes an exempted class's exemption covers: the class
 * itself and the classes declared inside it, as its own compiled file lists
 * them in its {@code NestMembers} attribute. A class merely named like a nested
 * class, such as a separate {@code PenguinTest$Evil}, is never covered.
 */
public final class ExemptedClassNests {

	/** Reports class files Ares could not read, so their nest stays unexempted. */
	private static final Logger LOG = LoggerFactory.getLogger(ExemptedClassNests.class);

	/** The largest class file read; a larger one counts as unreadable. */
	static final int MAX_CLASS_FILE_BYTES = 16 * 1024 * 1024;

	/** The file name ending of a class file. */
	private static final String CLASS_SUFFIX = ".class";

	/** The real location Ares' own classes were loaded from, or null if unknown. */
	@Nullable
	private static final Path ARES_LOCATION = aresLocation();

	/**
	 * The largest class file whose nest is kept, so the kept class file bytes stay
	 * at most 64 MiB. A larger one is read in full every time, as it was before
	 * nests were kept.
	 */
	static final int MAX_KEPT_CLASS_FILE_BYTES = 64 * 1024;

	/**
	 * The largest number of read nests kept. Ares' essential classes and the test
	 * classes of all 62 policies of the SCORE Reproducibility Package make 70, so
	 * 1024 leaves room; a dropped nest is only read again.
	 */
	private static final int MAX_NEST_MEMBERS = 1024;

	/**
	 * Nest members already read from class files in this JVM, keyed by the class
	 * name and the complete bytes of its class file.
	 */
	private static final Map<NamedClassFile, List<String>> NEST_MEMBERS = LruCache.synchronizedCache(MAX_NEST_MEMBERS);

	/**
	 * A class name and the bytes of the class file read for it.
	 *
	 * @param className the binary name the file must declare
	 * @param classFile the class file bytes
	 */
	private record NamedClassFile(String className, ByteBuffer classFile) {
	}

	/** Prevents instances of this utility. */
	private ExemptedClassNests() {
		throw new SecurityException(
				Messages.localized("security.general.utility.initialization", "ExemptedClassNests"));
	}

	/**
	 * Returns the exempted test classes plus the classes each one lists as declared
	 * inside it, read by path from the trusted test output only. Every test class
	 * must be found there as a structurally valid class file declaring that name;
	 * otherwise Ares refuses, since an exemption for a class nobody compiled could
	 * be taken over by a student class of that name. The root itself is trusted as
	 * given.
	 *
	 * @param classNames     the exempted test classes' binary names
	 * @param testOutputRoot the trusted compiled test classes, or {@code null}
	 * @return the exempted names and their nest members, without repeats
	 * @throws SecurityException if a test class cannot be verified
	 */
	@Nonnull
	public static List<String> expandFromTestOutput(@Nonnull Collection<String> classNames,
			@Nullable Path testOutputRoot) {
		Set<String> exempted = new LinkedHashSet<>();
		for (String className : classNames) {
			exempted.add(className);
			exempted.addAll(verifiedNestMembersOf(className, testOutputRoot));
		}
		return List.copyOf(exempted);
	}

	/**
	 * Returns the nest members of a test class after verifying that the trusted
	 * test output holds a class file for it that Ares' reader accepts. This is a
	 * structural check of the file, not full verification by the JVM.
	 *
	 * @param className      the test class's binary name
	 * @param testOutputRoot the trusted compiled test classes, or {@code null}
	 * @return the listed nest members, possibly none
	 * @throws SecurityException if the class file is missing, unreadable or not
	 *                           usable
	 */
	@Nonnull
	private static List<String> verifiedNestMembersOf(@Nonnull String className, @Nullable Path testOutputRoot) {
		byte[] classFile = readFromOutput(className, testOutputRoot)
				.orElseThrow(() -> unverifiedTestClass(className, testOutputRoot, null));
		try {
			return membersOf(className, classFile);
		} catch (IOException | MalformedClassFileException malformed) {
			throw unverifiedTestClass(className, testOutputRoot, malformed);
		}
	}

	/**
	 * Reads the nest members a class file lists, reusing an earlier read of the
	 * same bytes. One private copy of the bytes is both the key and what is read,
	 * so a caller changing its array meanwhile cannot put members under bytes that
	 * do not list them. Only successful reads of files up to
	 * {@link #MAX_KEPT_CLASS_FILE_BYTES} are kept.
	 *
	 * @param className the binary name the file must declare
	 * @param classFile the class file bytes
	 * @return the listed nest members
	 * @throws IOException if the file ends early
	 */
	@Nonnull
	private static List<String> membersOf(@Nonnull String className, @Nonnull byte[] classFile) throws IOException {
		byte[] snapshot = classFile.clone();
		if (snapshot.length > MAX_KEPT_CLASS_FILE_BYTES) {
			return List.copyOf(new ClassFileNest(snapshot).membersOf(className));
		}
		NamedClassFile key = new NamedClassFile(className, ByteBuffer.wrap(snapshot));
		List<String> known = NEST_MEMBERS.get(key);
		if (known != null) {
			return known;
		}
		List<String> members = List.copyOf(new ClassFileNest(snapshot).membersOf(className));
		NEST_MEMBERS.putIfAbsent(key, members);
		return members;
	}

	/**
	 * Builds the refusal for a test class Ares could not verify.
	 *
	 * @param className      the test class's binary name
	 * @param testOutputRoot the folder it was looked for in, or {@code null}
	 * @param cause          why its file was not usable, or {@code null}
	 * @return the exception to throw
	 */
	@Nonnull
	private static SecurityException unverifiedTestClass(@Nonnull String className, @Nullable Path testOutputRoot,
			@Nullable Throwable cause) {
		return new SecurityException(
				Messages.localized("security.policy.exempted.test.class.unverified", className, testOutputRoot), cause);
	}

	/**
	 * Returns the exempted classes plus the classes each one lists as declared
	 * inside it, read through the given loader with no folder treated as untrusted.
	 * This method does not check where a class file comes from.
	 *
	 * @param classNames the exempted binary class names
	 * @param loader     the loader, or {@code null} for none
	 * @return the exempted names and their nest members, without repeats
	 */
	@Nonnull
	public static List<String> expandThroughLoader(@Nonnull Collection<String> classNames,
			@Nullable ClassLoader loader) {
		return expandThroughLoader(classNames, loader, List.of());
	}

	/**
	 * Like the method above, but a class file below an untrusted folder, such as
	 * the exercise's output, adds no nested classes unless it is Ares' own copy.
	 * The loader is trusted to say where its files are.
	 *
	 * @param classNames     the exempted binary class names
	 * @param loader         the loader, or {@code null} for none
	 * @param untrustedRoots folders whose class files must not widen an exemption
	 * @return the exempted names and their nest members, without repeats
	 */
	@Nonnull
	public static List<String> expandThroughLoader(@Nonnull Collection<String> classNames, @Nullable ClassLoader loader,
			@Nonnull Collection<Path> untrustedRoots) {
		List<Path> roots = canonicalRoots(untrustedRoots);
		return expand(classNames, className -> readThroughLoader(className, loader, roots));
	}

	/**
	 * Resolves the untrusted folders to their real locations. A folder none of
	 * whose parents exists is left out, since nothing can lie below it.
	 *
	 * @param roots the untrusted folders
	 * @return their real locations
	 * @throws SecurityException if a real location cannot be read
	 */
	@Nonnull
	private static List<Path> canonicalRoots(@Nonnull Collection<Path> roots) {
		List<Path> canonical = new ArrayList<>();
		for (Path root : roots) {
			if (hasExistingAncestor(root)) {
				canonical.add(BuildToolConfiguration.canonicalise(root));
			}
		}
		return List.copyOf(canonical);
	}

	/**
	 * Tells whether a path or one of its parents exists.
	 *
	 * @param path the path
	 * @return {@code true} if some part of it exists
	 */
	private static boolean hasExistingAncestor(@Nonnull Path path) {
		Path current = path.toAbsolutePath().normalize();
		while (current != null && !Files.exists(current)) {
			current = current.getParent();
		}
		return current != null;
	}

	/**
	 * Returns the exempted classes plus their listed nest members, reading each
	 * class file with the given reader. A class without a readable file stays
	 * exempted by its exact name only.
	 *
	 * @param classNames the exempted binary class names
	 * @param reader     reads one class file, or yields empty
	 * @return the exempted names and their nest members, without repeats
	 */
	@Nonnull
	private static List<String> expand(@Nonnull Collection<String> classNames,
			@Nonnull Function<String, Optional<byte[]>> reader) {
		Set<String> exempted = new LinkedHashSet<>();
		for (String className : classNames) {
			exempted.add(className);
			Optional<byte[]> classFile = reader.apply(className);
			if (classFile.isEmpty()) {
				reportMissing(className);
				continue;
			}
			exempted.addAll(nestMembersOf(className, classFile.get()));
		}
		return List.copyOf(exempted);
	}

	/**
	 * Notes, quietly, an essential entry of Ares's own configuration that has no
	 * class file; some of those entries name packages.
	 *
	 * @param className the entry that stays exempted by exact name only
	 */
	private static void reportMissing(@Nonnull String className) {
		LOG.debug("Ares found no class file for the essential entry {}, so it adds no nested classes.", className);
	}

	/**
	 * Returns the classes a class file lists as declared inside the named class,
	 * after checking the whole file. Any defect, a file for another class, or a
	 * class that is itself nested yields an empty list.
	 *
	 * @param className the binary name the file must declare
	 * @param classFile the class file bytes
	 * @return the listed nest members whose names start with {@code className$}
	 */
	@Nonnull
	public static List<String> nestMembersOf(@Nonnull String className, @Nonnull byte[] classFile) {
		try {
			return membersOf(className, classFile);
		} catch (IOException | MalformedClassFileException malformed) {
			LOG.warn("Ares ignores the nest of {} because its class file is not usable: {}", className,
					malformed.getMessage());
			return List.of();
		}
	}

	/**
	 * Refuses a supervised production class named like an exempted class or one of
	 * its nest members. It checks each file's path and, for files ending in
	 * {@code .class} in any letter case, the name their bytecode declares.
	 *
	 * @param productionOutputRoot the compiled production output, or null
	 * @param restrictedPackage    the prefix runtime checks treat as supervised
	 * @param exemptedClassNames   the expanded exempted names
	 * @throws SecurityException if a collision exists or the output is unreadable
	 */
	public static void requireNoProductionClassNamedLikeAnExemptedOne(@Nullable Path productionOutputRoot,
			@Nonnull String restrictedPackage, @Nonnull Collection<String> exemptedClassNames) {
		if (productionOutputRoot == null || !Files.isDirectory(productionOutputRoot)) {
			throw new SecurityException(
					Messages.localized("security.policy.exempted.class.output.unreadable", productionOutputRoot));
		}
		Set<String> exempted = Set.copyOf(exemptedClassNames);
		try (Stream<Path> files = Files.walk(productionOutputRoot)) {
			files.peek(file -> requireNoLink(productionOutputRoot, file))
					.filter(ExemptedClassNests::endsWithClassSuffixInAnyCase)
					.flatMap(file -> namesOf(productionOutputRoot, file))
					.filter(name -> name.startsWith(restrictedPackage) && exempted.contains(name)).findFirst()
					.ifPresent(name -> {
						throw new SecurityException(
								Messages.localized("security.policy.exempted.class.collision", name));
					});
		} catch (IOException | UncheckedIOException unreadable) {
			throw new SecurityException(
					Messages.localized("security.policy.exempted.class.output.unreadable", productionOutputRoot),
					unreadable);
		}
	}

	/**
	 * Tells whether a path's file name ends in {@code .class}, ignoring the letter
	 * case of those six characters.
	 *
	 * @param file the path
	 * @return {@code true} for a name ending in {@code .class} in any case
	 */
	private static boolean endsWithClassSuffixInAnyCase(@Nonnull Path file) {
		String name = file.toString();
		return name.regionMatches(true, name.length() - CLASS_SUFFIX.length(), CLASS_SUFFIX, 0, CLASS_SUFFIX.length());
	}

	/**
	 * Returns the class names a file in the production output may stand for: the
	 * name its path spells, for a name ending exactly in {@code .class}, and the
	 * name its bytecode declares, for a regular file Ares can read that far.
	 *
	 * @param root the production output root
	 * @param file a file below it whose name ends in {@code .class} in any case
	 * @return the names, possibly none
	 */
	@Nonnull
	private static Stream<String> namesOf(@Nonnull Path root, @Nonnull Path file) {
		Stream<String> byPath = file.toString().endsWith(CLASS_SUFFIX) ? Stream.of(binaryNameOf(root, file))
				: Stream.empty();
		return Stream.concat(byPath, declaredNameOf(file).stream());
	}

	/**
	 * Reads the class name a file's bytecode declares, without following links.
	 * Only the start of the file is read, up to the declared name.
	 *
	 * @param file the file
	 * @return the dotted binary name, or empty if the file is not a regular file or
	 *         not readable as a class file that far
	 */
	@Nonnull
	private static Optional<String> declaredNameOf(@Nonnull Path file) {
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
			return Optional.empty();
		}
		try (SeekableByteChannel channel = Files.newByteChannel(file, StandardOpenOption.READ,
				LinkOption.NOFOLLOW_LINKS)) {
			return Optional.of(declaredNameOf(channel));
		} catch (IOException | MalformedClassFileException unreadable) {
			return Optional.empty();
		}
	}

	/**
	 * Reads the class name a class file declares from a channel positioned at its
	 * start. It keeps only small facts about each constant and reads the text of
	 * the declared name alone, so a file full of long texts costs little memory.
	 *
	 * @param channel the channel
	 * @return the dotted binary name
	 * @throws IOException if the file ends early
	 */
	@Nonnull
	static String declaredNameOf(@Nonnull SeekableByteChannel channel) throws IOException {
		return new DeclaredClassName(channel).read();
	}

	/**
	 * Refuses a link inside the production output, since the scan does not follow
	 * links and would otherwise miss the classes behind one.
	 *
	 * @param root the production output root
	 * @param file a path found below it
	 * @throws SecurityException if the path is a link
	 */
	private static void requireNoLink(@Nonnull Path root, @Nonnull Path file) {
		if (Files.isSymbolicLink(file)) {
			throw new SecurityException(Messages.localized("security.policy.exempted.class.output.unreadable", root));
		}
	}

	/**
	 * Turns a class file's path below an output root into the binary class name the
	 * JVM loads it by.
	 *
	 * @param root the output root
	 * @param file a class file below it
	 * @return the binary class name
	 */
	@Nonnull
	private static String binaryNameOf(@Nonnull Path root, @Nonnull Path file) {
		String relative = root.relativize(file).toString().replace('\\', '/');
		return relative.substring(0, relative.length() - CLASS_SUFFIX.length()).replace('/', '.');
	}

	/**
	 * Reads a class file by path from an output root, refusing anything larger than
	 * {@link #MAX_CLASS_FILE_BYTES}, outside the root, or reached through a link.
	 *
	 * @param className the binary class name
	 * @param root      the output root, or {@code null}
	 * @return the class file bytes, or empty if unavailable
	 */
	@Nonnull
	private static Optional<byte[]> readFromOutput(@Nonnull String className, @Nullable Path root) {
		if (root == null) {
			return Optional.empty();
		}
		Path base = root.toAbsolutePath().normalize();
		Path file = base.resolve(className.replace('.', '/') + ".class").normalize();
		if (!file.startsWith(base) || passesThroughLink(base, file)
				|| !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
			return Optional.empty();
		}
		try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
			return capped(input);
		} catch (IOException unreadable) {
			return Optional.empty();
		}
	}

	/**
	 * Tells whether any directory or file between an output root and a path below
	 * it is a symbolic link, which could lead outside the root.
	 *
	 * @param base the output root
	 * @param file a path below it
	 * @return {@code true} if the path passes through a link
	 */
	private static boolean passesThroughLink(@Nonnull Path base, @Nonnull Path file) {
		Path current = base;
		for (Path part : base.relativize(file)) {
			current = current.resolve(part);
			if (Files.isSymbolicLink(current)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Reads a class file through a loader, refusing anything larger than
	 * {@link #MAX_CLASS_FILE_BYTES} and any file that may not widen an exemption.
	 * The bytes come from the same connection whose location was checked.
	 *
	 * @param className      the binary class name
	 * @param loader         the loader, or {@code null}
	 * @param untrustedRoots the real locations of the untrusted folders
	 * @return the class file bytes, or empty if unavailable or not allowed
	 */
	@Nonnull
	private static Optional<byte[]> readThroughLoader(@Nonnull String className, @Nullable ClassLoader loader,
			@Nonnull List<Path> untrustedRoots) {
		if (loader == null) {
			return Optional.empty();
		}
		URL resource = loader.getResource(className.replace('.', '/') + ".class");
		if (resource == null) {
			return Optional.empty();
		}
		try {
			URLConnection connection = resource.openConnection();
			connection.setUseCaches(false);
			if (!mayWiden(resource, connection, untrustedRoots, className)) {
				LOG.warn("Ares adds no nested classes of {}, because its class file {} is not in a trusted place.",
						className, resource);
				return Optional.empty();
			}
			try (InputStream input = connection.getInputStream()) {
				return capped(input);
			}
		} catch (IOException unreadable) {
			return Optional.empty();
		}
	}

	/**
	 * Tells whether a class file found through a loader may add nested classes:
	 * always without untrusted folders, otherwise for the Java runtime image, Ares'
	 * own copy, or a file outside every untrusted folder, never for an unknown
	 * place.
	 *
	 * @param resource       the class file's address
	 * @param connection     the connection opened to that address
	 * @param untrustedRoots the real locations of the untrusted folders
	 * @param className      the binary class name
	 * @return {@code true} if the file may widen the exemption
	 */
	private static boolean mayWiden(@Nonnull URL resource, @Nonnull URLConnection connection,
			@Nonnull List<Path> untrustedRoots, @Nonnull String className) {
		if (untrustedRoots.isEmpty() || "jrt".equals(resource.getProtocol())) {
			return true;
		}
		Optional<Path> backing = backingPath(resource, connection);
		if (backing.isEmpty()) {
			return false;
		}
		Path real;
		try {
			real = backing.get().toRealPath();
		} catch (IOException unresolvable) {
			return false;
		}
		return isOwnCopy(real, ARES_LOCATION, className) || untrustedRoots.stream().noneMatch(real::startsWith);
	}

	/**
	 * Returns the file on disk behind a class file's address: the file itself for a
	 * {@code file:} address, the archive for a {@code jar:} address of a local
	 * archive, and nothing for any other address.
	 *
	 * @param resource   the class file's address
	 * @param connection the connection opened to that address
	 * @return the file on disk, not yet resolved to its real location
	 */
	@Nonnull
	static Optional<Path> backingPath(@Nonnull URL resource, @Nonnull URLConnection connection) {
		try {
			if ("file".equals(resource.getProtocol())) {
				return Optional.of(Path.of(resource.toURI()));
			}
			if (connection instanceof JarURLConnection archive
					&& "file".equals(archive.getJarFileURL().getProtocol())) {
				return Optional.of(Path.of(archive.getJarFileURL().toURI()));
			}
			return Optional.empty();
		} catch (URISyntaxException | IllegalArgumentException | FileSystemNotFoundException unusable) {
			return Optional.empty();
		}
	}

	/**
	 * Tells whether a file is Ares' own copy of a class: the archive Ares was
	 * loaded from, or, when Ares was loaded from a folder, exactly the file in that
	 * folder that holds the class. This trusts the location, not the file's
	 * content.
	 *
	 * @param location     the real location of the file
	 * @param aresLocation the real location Ares was loaded from, or {@code null}
	 * @param className    the binary class name
	 * @return {@code true} if the file is Ares' own copy
	 */
	static boolean isOwnCopy(@Nonnull Path location, @Nullable Path aresLocation, @Nonnull String className) {
		if (aresLocation == null) {
			return false;
		}
		if (Files.isDirectory(aresLocation)) {
			return location.equals(aresLocation.resolve(className.replace('.', '/') + ".class"));
		}
		return location.equals(aresLocation);
	}

	/**
	 * Returns the real location Ares' own classes were loaded from.
	 *
	 * @return the archive or folder, or {@code null} if it cannot be worked out
	 */
	@Nullable
	private static Path aresLocation() {
		CodeSource source = ExemptedClassNests.class.getProtectionDomain().getCodeSource();
		if (source == null || source.getLocation() == null) {
			return null;
		}
		try {
			return Path.of(source.getLocation().toURI()).toRealPath();
		} catch (URISyntaxException | IllegalArgumentException | FileSystemNotFoundException | IOException unusable) {
			return null;
		}
	}

	/**
	 * Reads a stream completely unless it exceeds the size cap.
	 *
	 * @param input the stream to read
	 * @return its bytes, or empty if it is too large
	 * @throws IOException if reading fails
	 */
	@Nonnull
	private static Optional<byte[]> capped(@Nonnull InputStream input) throws IOException {
		byte[] bytes = input.readNBytes(MAX_CLASS_FILE_BYTES + 1);
		return bytes.length > MAX_CLASS_FILE_BYTES ? Optional.empty() : Optional.of(bytes);
	}

	/**
	 * Raised by the class-file reader for a defect in the bytes it reads. A type of
	 * its own lets the two callers catch exactly these defects, so a
	 * {@link SecurityException} from Ares' own enforcement still escapes them.
	 */
	private static final class MalformedClassFileException extends SecurityException {

		/** Serialisation version, required because the superclass is serialisable. */
		private static final long serialVersionUID = 1L;

		/**
		 * Creates the exception with its localised message.
		 *
		 * @param message the localised description of the defect
		 */
		private MalformedClassFileException(@Nonnull String message) {
			super(message);
		}
	}

	/**
	 * Builds the exception for one class-file defect from its catalogue key.
	 *
	 * @param key  the catalogue key of the defect
	 * @param args the values the message names
	 * @return the exception to throw
	 */
	@Nonnull
	private static MalformedClassFileException malformed(@Nonnull String key, @Nonnull Object... args) {
		return new MalformedClassFileException(Messages.localized(key, args));
	}

	/**
	 * Reads only the class name a class file declares. Per constant it keeps the
	 * tag, the name index of a class constant and the position of a text, and it
	 * skips every text but the declared name, so memory stays small however large
	 * the constant pool is.
	 */
	private static final class DeclaredClassName {

		/**
		 * How many bytes one read of the file takes: many short constants at once, yet
		 * little of a long text that is skipped.
		 */
		private static final int WINDOW_BYTES = 512;

		/** The class file being read. */
		private final SeekableByteChannel channel;

		/** The bytes read last, those not used yet ahead of its position. */
		private final ByteBuffer window = ByteBuffer.allocate(WINDOW_BYTES).limit(0);

		/**
		 * The place in the file just behind the window, where the channel stands.
		 * Counted here because asking the channel is a call to the operating system,
		 * too slow to make for every constant.
		 */
		private long windowEnd;

		/** The constant-pool tag of each index, 0 for unusable slots. */
		private int[] tags;

		/** The name index of each {@code Class} constant, by index. */
		private int[] classNameIndices;

		/** The position of each {@code Utf8} constant's length field, by index. */
		private long[] textPositions;

		/**
		 * Prepares to read the class file behind the channel.
		 *
		 * @param channel the channel, positioned at the start of the file
		 */
		private DeclaredClassName(@Nonnull SeekableByteChannel channel) {
			this.channel = channel;
		}

		/**
		 * Reads the file up to the declared class and returns its name.
		 *
		 * @return the dotted binary name
		 * @throws IOException if the file ends early
		 */
		@Nonnull
		private String read() throws IOException {
			if (readBytes(4).getInt() != 0xCAFEBABE) {
				throw malformed("security.policy.exempted.class.file.not.class.file");
			}
			readBytes(4);
			int count = readUnsignedShort();
			if (count == 0) {
				throw malformed("security.policy.exempted.class.file.constant.pool.empty");
			}
			tags = new int[count];
			classNameIndices = new int[count];
			textPositions = new long[count];
			int index = 1;
			while (index < count) {
				int tag = Byte.toUnsignedInt(readBytes(1).get());
				tags[index] = tag;
				index = skipConstant(tag, index, count) + 1;
			}
			readUnsignedShort();
			return className(readUnsignedShort());
		}

		/**
		 * Notes what the declared name may need from one constant and moves past it,
		 * returning the index it ended on, one further for the two-slot {@code Long}
		 * and {@code Double}.
		 *
		 * @param tag   the entry's tag
		 * @param index the entry's index
		 * @param count the constant-pool count
		 * @return the last index the entry occupies
		 * @throws IOException if the file ends early
		 */
		private int skipConstant(int tag, int index, int count) throws IOException {
			switch (tag) {
			case 1 -> {
				textPositions[index] = position();
				skip(readUnsignedShort());
			}
			case 7 -> classNameIndices[index] = readUnsignedShort();
			case 8, 16, 19, 20 -> skip(2);
			case 15 -> skip(3);
			case 3, 4, 9, 10, 11, 12, 17, 18 -> skip(4);
			case 5, 6 -> {
				skip(8);
				if (index + 1 >= count) {
					throw malformed("security.policy.exempted.class.file.two.slot.constant.at.end");
				}
				return index + 1;
			}
			default -> throw malformed("security.policy.exempted.class.file.constant.tag.unknown", tag);
			}
			return index;
		}

		/**
		 * Returns the binary class name a {@code Class} constant names, reading only
		 * that one text.
		 *
		 * @param index the constant-pool index
		 * @return the dotted binary name
		 * @throws IOException if the file ends early
		 */
		@Nonnull
		private String className(int index) throws IOException {
			if (index <= 0 || index >= tags.length || tags[index] != 7) {
				throw malformed("security.policy.exempted.class.file.class.constant.invalid", index);
			}
			int nameIndex = classNameIndices[index];
			if (nameIndex <= 0 || nameIndex >= tags.length || tags[nameIndex] != 1) {
				throw malformed("security.policy.exempted.class.file.text.constant.invalid", nameIndex);
			}
			moveTo(textPositions[nameIndex]);
			int length = readUnsignedShort();
			moveTo(textPositions[nameIndex]);
			byte[] text = readBytes(2 + length).array();
			String internal = new DataInputStream(new ByteArrayInputStream(text)).readUTF();
			if (internal.isEmpty() || internal.startsWith("[") || internal.indexOf('.') >= 0) {
				throw malformed("security.policy.exempted.class.file.class.name.malformed", internal);
			}
			return internal.replace('/', '.');
		}

		/**
		 * Reads a two-byte unsigned number.
		 *
		 * @return the number
		 * @throws IOException if the file ends early
		 */
		private int readUnsignedShort() throws IOException {
			return Short.toUnsignedInt(readBytes(2).getShort());
		}

		/**
		 * Reads exactly the given number of bytes, however the channel splits them.
		 *
		 * @param length the number of bytes
		 * @return the bytes, ready to be read
		 * @throws IOException if the file ends before that many bytes
		 */
		@Nonnull
		private ByteBuffer readBytes(int length) throws IOException {
			ByteBuffer buffer = ByteBuffer.allocate(length);
			while (buffer.hasRemaining()) {
				if (!window.hasRemaining()) {
					refill();
				}
				int part = Math.min(window.remaining(), buffer.remaining());
				buffer.put(window.slice(window.position(), part));
				window.position(window.position() + part);
			}
			return buffer.flip();
		}

		/**
		 * Reads the next bytes of the file into the window, however few the channel
		 * gives at once.
		 *
		 * @throws IOException if the file ends here
		 */
		private void refill() throws IOException {
			int read = channel.read(window.clear());
			window.flip();
			if (read < 0) {
				throw new EOFException();
			}
			windowEnd += read;
		}

		/**
		 * Returns the place in the file of the next byte to be used.
		 *
		 * @return the place, counted from the start of the file
		 */
		private long position() {
			return windowEnd - window.remaining();
		}

		/**
		 * Goes to a place in the file, within the window where it holds that place.
		 *
		 * @param place the place, counted from the start of the file
		 * @throws IOException if the position cannot be set
		 */
		private void moveTo(long place) throws IOException {
			long windowStart = windowEnd - window.limit();
			if (place >= windowStart && place <= windowEnd) {
				window.position((int) (place - windowStart));
			} else {
				channel.position(place);
				windowEnd = place;
				window.limit(0);
			}
		}

		/**
		 * Moves past the given number of bytes. Moving past the end is noticed by the
		 * next read.
		 *
		 * @param length the number of bytes
		 * @throws IOException if the position cannot be set
		 */
		private void skip(long length) throws IOException {
			moveTo(position() + length);
		}
	}

	/**
	 * A strict reader of the parts of a class file that name its nest: the constant
	 * pool, the declared class and the class-level attributes. It walks the whole
	 * file before answering, so a defect anywhere yields no members.
	 */
	private static final class ClassFileNest {

		/** The class file being read. */
		private final DataInputStream input;

		/** The class file's major version. */
		private int majorVersion;

		/** The constant-pool tag of each index, 0 for unusable slots. */
		private int[] tags;

		/** The text of each {@code Utf8} constant, by index. */
		private String[] texts;

		/** The name index of each {@code Class} constant, by index. */
		private int[] classNameIndices;

		/** The first index each constant refers to, by index, 0 for none. */
		private int[] firstReferences;

		/** The second index each constant refers to, by index, 0 for none. */
		private int[] secondReferences;

		/**
		 * Prepares to read the given class file.
		 *
		 * @param classFile the class file bytes
		 */
		private ClassFileNest(@Nonnull byte[] classFile) {
			this.input = new DataInputStream(new ByteArrayInputStream(classFile));
		}

		/**
		 * Reads the whole file and returns the nest members of the named class.
		 *
		 * @param className the binary name the file must declare
		 * @return the members starting with {@code className$}, or none
		 * @throws IOException if the file is truncated
		 */
		@Nonnull
		private List<String> membersOf(@Nonnull String className) throws IOException {
			if (input.readInt() != 0xCAFEBABE) {
				throw malformed("security.policy.exempted.class.file.not.class.file");
			}
			input.readUnsignedShort();
			majorVersion = input.readUnsignedShort();
			readConstantPool();
			checkConstantReferences();
			input.readUnsignedShort();
			String declared = className(input.readUnsignedShort());
			if (!declared.equals(className)) {
				throw malformed("security.policy.exempted.class.file.declares.other", declared);
			}
			int superclass = input.readUnsignedShort();
			if (superclass != 0) {
				className(superclass);
			}
			int interfaces = input.readUnsignedShort();
			for (int interfaceIndex = 0; interfaceIndex < interfaces; interfaceIndex++) {
				className(input.readUnsignedShort());
			}
			skipFieldsOrMethods();
			skipFieldsOrMethods();
			List<String> members = readClassAttributes();
			if (input.available() != 0) {
				throw malformed("security.policy.exempted.class.file.trailing.bytes");
			}
			String prefix = className + "$";
			return members.stream().filter(member -> member.startsWith(prefix)).distinct().toList();
		}

		/**
		 * Reads and checks every constant-pool entry.
		 *
		 * @throws IOException if the file is truncated
		 */
		private void readConstantPool() throws IOException {
			int count = input.readUnsignedShort();
			if (count == 0) {
				throw malformed("security.policy.exempted.class.file.constant.pool.empty");
			}
			tags = new int[count];
			texts = new String[count];
			classNameIndices = new int[count];
			firstReferences = new int[count];
			secondReferences = new int[count];
			int index = 1;
			while (index < count) {
				int tag = input.readUnsignedByte();
				tags[index] = tag;
				index = readConstant(tag, index, count) + 1;
			}
		}

		/**
		 * Reads one constant-pool entry and returns the index it ended on, which is one
		 * further for the two-slot {@code Long} and {@code Double}.
		 *
		 * @param tag   the entry's tag
		 * @param index the entry's index
		 * @param count the constant-pool count
		 * @return the last index the entry occupies
		 * @throws IOException if the file is truncated
		 */
		private int readConstant(int tag, int index, int count) throws IOException {
			switch (tag) {
			case 1 -> texts[index] = input.readUTF();
			case 7 -> classNameIndices[index] = input.readUnsignedShort();
			case 8, 16, 19, 20 -> firstReferences[index] = input.readUnsignedShort();
			case 3, 4 -> input.readInt();
			case 9, 10, 11, 12, 17, 18 -> {
				firstReferences[index] = input.readUnsignedShort();
				secondReferences[index] = input.readUnsignedShort();
			}
			case 15 -> {
				firstReferences[index] = input.readUnsignedByte();
				secondReferences[index] = input.readUnsignedShort();
			}
			case 5, 6 -> {
				input.readLong();
				if (index + 1 >= count) {
					throw malformed("security.policy.exempted.class.file.two.slot.constant.at.end");
				}
				return index + 1;
			}
			default -> throw malformed("security.policy.exempted.class.file.constant.tag.unknown", tag);
			}
			return index;
		}

		/**
		 * Checks that every constant refers to constants of the kind it needs.
		 *
		 * @throws MalformedClassFileException if a reference is out of range or of the
		 *                                     wrong kind
		 */
		private void checkConstantReferences() {
			for (int index = 1; index < tags.length; index++) {
				switch (tags[index]) {
				case 7 -> text(classNameIndices[index]);
				case 8, 16, 19, 20 -> text(firstReferences[index]);
				case 9, 10, 11 -> {
					requireTag(firstReferences[index], 7);
					requireTag(secondReferences[index], 12);
				}
				case 12 -> {
					text(firstReferences[index]);
					text(secondReferences[index]);
				}
				case 15 -> checkMethodHandle(index);
				case 17, 18 -> requireTag(secondReferences[index], 12);
				default -> requireKnownOrUnusedSlot(index);
				}
			}
		}

		/**
		 * Checks a {@code MethodHandle} constant: its kind, the kind of member it
		 * refers to, and that member's name, as JVMS 4.4.8 requires.
		 *
		 * @param index the constant-pool index
		 */
		private void checkMethodHandle(int index) {
			int kind = firstReferences[index];
			int target = secondReferences[index];
			if (target <= 0 || target >= tags.length || !methodHandleMayReferTo(kind, tags[target])) {
				throw malformed("security.policy.exempted.class.file.method.handle.malformed", index);
			}
			requireTag(secondReferences[target], 12);
			String name = text(firstReferences[secondReferences[target]]);
			boolean constructor = "<init>".equals(name);
			if (kind == 8 ? !constructor : kind >= 5 && (constructor || "<clinit>".equals(name))) {
				throw malformed("security.policy.exempted.class.file.method.handle.wrong.member", index);
			}
		}

		/**
		 * Tells whether a method handle of the given kind may refer to a constant with
		 * the given tag: a field for kinds 1 to 4, a class method for 5 and 8, either
		 * method for 6 and 7 from version 52 on, and an interface method for 9.
		 *
		 * @param kind the reference kind
		 * @param tag  the referred constant's tag
		 * @return {@code true} if the pairing is allowed
		 */
		private boolean methodHandleMayReferTo(int kind, int tag) {
			return switch (kind) {
			case 1, 2, 3, 4 -> tag == 9;
			case 5, 8 -> tag == 10;
			case 6, 7 -> tag == 10 || tag == 11 && majorVersion >= 52;
			case 9 -> tag == 11;
			default -> false;
			};
		}

		/**
		 * Accepts the constants that refer to nothing: texts, numbers, and the unused
		 * second slot of a {@code Long} or {@code Double}.
		 *
		 * @param index the constant-pool index
		 */
		private void requireKnownOrUnusedSlot(int index) {
			int tag = tags[index];
			if (tag != 0 && tag != 1 && (tag < 3 || tag > 6)) {
				throw malformed("security.policy.exempted.class.file.constant.tag.unknown", tag);
			}
		}

		/**
		 * Requires an index to name a constant with the given tag.
		 *
		 * @param index the constant-pool index
		 * @param tag   the required tag
		 */
		private void requireTag(int index, int tag) {
			if (index <= 0 || index >= tags.length || tags[index] != tag) {
				throw malformed("security.policy.exempted.class.file.constant.tag.mismatch", index, tag);
			}
		}

		/**
		 * Skips the fields or the methods, checking each attribute's name and length.
		 *
		 * @throws IOException if the file is truncated
		 */
		private void skipFieldsOrMethods() throws IOException {
			int count = input.readUnsignedShort();
			for (int member = 0; member < count; member++) {
				input.readUnsignedShort();
				text(input.readUnsignedShort());
				text(input.readUnsignedShort());
				int attributes = input.readUnsignedShort();
				for (int attribute = 0; attribute < attributes; attribute++) {
					text(input.readUnsignedShort());
					input.skipNBytes(attributeLength());
				}
			}
		}

		/**
		 * Reads the class-level attributes and returns the {@code NestMembers} entries,
		 * or none for a class without them or for a nested class.
		 *
		 * @return the binary names the class lists as its nest members
		 * @throws IOException if the file is truncated
		 */
		@Nonnull
		private List<String> readClassAttributes() throws IOException {
			List<String> members = null;
			boolean nested = false;
			int attributes = input.readUnsignedShort();
			for (int attribute = 0; attribute < attributes; attribute++) {
				String name = text(input.readUnsignedShort());
				long length = attributeLength();
				if ("NestMembers".equals(name)) {
					if (members != null) {
						throw malformed("security.policy.exempted.class.file.nest.members.twice");
					}
					members = readNestMembers(length);
				} else if ("NestHost".equals(name)) {
					if (nested || length != 2) {
						throw malformed("security.policy.exempted.class.file.nest.host.malformed");
					}
					className(input.readUnsignedShort());
					nested = true;
				} else {
					input.skipNBytes(length);
				}
			}
			if (nested && members != null) {
				throw malformed("security.policy.exempted.class.file.nest.host.and.members");
			}
			return nested || members == null ? List.of() : members;
		}

		/**
		 * Reads a {@code NestMembers} attribute body of the given length.
		 *
		 * @param length the attribute length
		 * @return the listed binary class names
		 * @throws IOException if the file is truncated
		 */
		@Nonnull
		private List<String> readNestMembers(long length) throws IOException {
			int count = input.readUnsignedShort();
			if (length != 2L + 2L * count) {
				throw malformed("security.policy.exempted.class.file.nest.members.length");
			}
			List<String> members = new ArrayList<>(count);
			for (int member = 0; member < count; member++) {
				members.add(className(input.readUnsignedShort()));
			}
			return members;
		}

		/**
		 * Reads an attribute length and checks that the file still holds that many
		 * bytes.
		 *
		 * @return the length
		 * @throws IOException if the file is truncated
		 */
		private long attributeLength() throws IOException {
			long length = Integer.toUnsignedLong(input.readInt());
			if (length > input.available()) {
				throw malformed("security.policy.exempted.class.file.attribute.overrun");
			}
			return length;
		}

		/**
		 * Returns the binary class name a {@code Class} constant names.
		 *
		 * @param index the constant-pool index
		 * @return the dotted binary name
		 */
		@Nonnull
		private String className(int index) {
			if (index <= 0 || index >= tags.length || tags[index] != 7) {
				throw malformed("security.policy.exempted.class.file.class.constant.invalid", index);
			}
			String internal = text(classNameIndices[index]);
			if (internal.isEmpty() || internal.startsWith("[") || internal.indexOf('.') >= 0) {
				throw malformed("security.policy.exempted.class.file.class.name.malformed", internal);
			}
			return internal.replace('/', '.');
		}

		/**
		 * Returns the text of a {@code Utf8} constant.
		 *
		 * @param index the constant-pool index
		 * @return the text
		 */
		@Nonnull
		private String text(int index) {
			if (index <= 0 || index >= tags.length || tags[index] != 1) {
				throw malformed("security.policy.exempted.class.file.text.constant.invalid", index);
			}
			return texts[index];
		}
	}
}
