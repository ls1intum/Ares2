package de.tum.cit.ase.ares.api.securitytest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.CodeSource;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Refuses a compiled submission that carries a settings file a test library
 * reads, such as a service file or {@code archunit.properties}. Such a file can
 * make JUnit, ArchUnit or Logback create a class the student wrote before Ares
 * supervises anything. The build boundary rejects these files first. This check
 * looks only in the default output folders and runs when JUnit opens the run,
 * too late for a JUnit listener or the JaCoCo agent, which read theirs before.
 */
public final class FrameworkConfigurationGuard {

	/**
	 * The folders the build tools compile a submission into, relative to the
	 * working directory.
	 */
	private static final List<Path> PRODUCTION_OUTPUTS = List.of(Path.of("target", "classes"),
			Path.of("build", "classes", "java", "main"), Path.of("build", "resources", "main"));

	/**
	 * The folders below an output whose every file names classes to create: Java
	 * services and Mockito plugins.
	 */
	private static final List<Path> SERVICE_FOLDERS = List.of(Path.of("META-INF", "services"),
			Path.of("mockito-extensions"));

	/**
	 * The settings files at the top of an output that a test library or agent
	 * reads: they can name classes to create or hide findings.
	 */
	private static final Set<String> SETTINGS_FILES = Set.of("archunit.properties", "archunit_ignore_patterns.txt",
			"junit-platform.properties", "logback.xml", "logback-test.xml", "logback.groovy", "logback.scmo",
			"logback-test.scmo", "jacoco-agent.properties");

	/**
	 * The name of the module descriptor the compiler writes for a module.
	 */
	private static final String MODULE_DESCRIPTOR = "module-info.class";

	/**
	 * The folder of a multi-release output that holds one folder per Java version.
	 */
	private static final Path VERSIONS_FOLDER = Path.of("META-INF", "versions");

	/**
	 * Prevents instantiation, since the class only offers a static check.
	 */
	private FrameworkConfigurationGuard() {
		throw new IllegalStateException(
				Messages.localized("security.general.utility.initialization", "FrameworkConfigurationGuard"));
	}

	/**
	 * Refuses the run if an output of the working directory carries such a file.
	 * The folder Ares itself was loaded from is skipped, since that is Ares's own
	 * build rather than a submission.
	 *
	 * @throws SecurityException naming the first such file
	 */
	public static void requireNone() {
		requireNoneIn(Path.of(""));
	}

	/**
	 * Refuses the run if an output below the given folder carries such a file. It
	 * looks only in the default output folders. One that does not exist, as in a
	 * project without resources or below a plain file, is skipped; one that cannot
	 * be inspected, or is no folder, is refused. A link to a folder is followed.
	 *
	 * @param workingDirectory the project folder the outputs lie in
	 * @throws SecurityException naming the first such file or output
	 */
	static void requireNoneIn(@Nonnull Path workingDirectory) {
		Path aresOrigin = aresOrigin();
		for (Path output : PRODUCTION_OUTPUTS) {
			Path absolute = workingDirectory.resolve(output).toAbsolutePath().normalize();
			if (!absolute.equals(aresOrigin) && outputToInspect(absolute)) {
				firstSettingsFileIn(absolute).ifPresent(file -> {
					throw new SecurityException(Messages.localized("security.framework.configuration",
							absolute.relativize(file).toString(), absolute.toString()));
				});
			}
		}
	}

	/**
	 * Tells whether an output folder is there to inspect, following a link to it.
	 *
	 * @param output the output folder
	 * @return {@code false} if it does not exist, a dangling link and a path below
	 *         a plain file included, {@code true} for a folder
	 * @throws SecurityException if something else stands there or it cannot be
	 *                           inspected
	 */
	private static boolean outputToInspect(@Nonnull Path output) {
		boolean folder;
		try {
			folder = Files.readAttributes(output, BasicFileAttributes.class).isDirectory();
		} catch (NoSuchFileException absent) {
			return false;
		} catch (IOException unreadable) {
			if (belowAPlainFileAnywhere(output)) {
				return false;
			}
			folder = false;
		}
		if (!folder) {
			throw new SecurityException(
					Messages.localized("security.framework.configuration.uninspectable", output.toString()));
		}
		return true;
	}

	/**
	 * Returns the first settings file, service file, plugin file or module
	 * descriptor in an output, if any.
	 *
	 * @param output the output folder
	 * @return the file found
	 */
	@Nonnull
	static Optional<Path> firstSettingsFileIn(@Nonnull Path output) {
		Optional<Path> settings = SETTINGS_FILES.stream().sorted().map(output::resolve)
				.filter(FrameworkConfigurationGuard::present).findFirst();
		if (settings.isPresent()) {
			return settings;
		}
		Optional<Path> service = SERVICE_FOLDERS.stream().map(output::resolve)
				.map(FrameworkConfigurationGuard::firstServiceFileIn).flatMap(Optional::stream).findFirst();
		return service.isPresent() ? service : firstModuleDescriptorIn(output);
	}

	/**
	 * Returns a module descriptor at the top of an output or below its versioned
	 * folders, if any. Its {@code provides} lines make the JDK create a class the
	 * student wrote, for example when Logback asks for an XML parser.
	 *
	 * @param output the output folder
	 * @return the descriptor found
	 */
	@Nonnull
	private static Optional<Path> firstModuleDescriptorIn(@Nonnull Path output) {
		Path descriptor = output.resolve(MODULE_DESCRIPTOR);
		if (present(descriptor)) {
			return Optional.of(descriptor);
		}
		Path versions = output.resolve(VERSIONS_FOLDER);
		Entry versionsEntry = belowAPlainFile(versions) ? Entry.ABSENT : entryAt(versions);
		if (versionsEntry != Entry.FOLDER) {
			return versionsEntry == Entry.OTHER ? Optional.of(versions) : Optional.empty();
		}
		try (Stream<Path> entries = Files.list(versions)) {
			return entries.sorted().map(FrameworkConfigurationGuard::moduleDescriptorBelowVersion)
					.flatMap(Optional::stream).findFirst();
		} catch (IOException | UncheckedIOException unreadable) {
			return Optional.of(versions);
		}
	}

	/**
	 * Returns the module descriptor of one folder below the versioned folder, or
	 * the entry itself when it is a link or cannot be inspected. A plain file there
	 * holds no descriptor.
	 *
	 * @param version an entry of the versioned folder
	 * @return the descriptor or the entry found
	 */
	@Nonnull
	private static Optional<Path> moduleDescriptorBelowVersion(@Nonnull Path version) {
		Entry entry = entryAt(version);
		if (entry != Entry.FOLDER) {
			return entry == Entry.OTHER ? Optional.of(version) : Optional.empty();
		}
		Path descriptor = version.resolve(MODULE_DESCRIPTOR);
		return present(descriptor) ? Optional.of(descriptor) : Optional.empty();
	}

	/**
	 * Tells whether something stands at a path, without following a link there. A
	 * path Ares cannot inspect counts as present, so an unreadable entry is refused
	 * rather than passed.
	 *
	 * @param path the path
	 * @return whether the path holds an entry or cannot be inspected
	 */
	private static boolean present(@Nonnull Path path) {
		return entryAt(path) != Entry.ABSENT;
	}

	/**
	 * Tells whether any folder a path lies in is a plain file, following links, so
	 * that nothing can stand at the path. Some Java versions report such a path as
	 * an inspection failure rather than as missing.
	 *
	 * @param path the path
	 * @return whether one of its parents is a plain file
	 */
	private static boolean belowAPlainFileAnywhere(@Nonnull Path path) {
		for (Path parent = path.getParent(); parent != null; parent = parent.getParent()) {
			if (Files.isRegularFile(parent)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Tells whether the folder a path lies in is a plain file, such as an ordinary
	 * resource named META-INF, so that nothing can stand at the path.
	 *
	 * @param path the path
	 * @return whether its parent is a plain file
	 */
	private static boolean belowAPlainFile(@Nonnull Path path) {
		Path parent = path.getParent();
		return parent != null && entryAt(parent) == Entry.FILE;
	}

	/**
	 * Tells what stands at a path, without following a link there.
	 *
	 * @param path the path
	 * @return the kind of entry; a link, any other special entry and one that
	 *         cannot be inspected are {@link Entry#OTHER}
	 */
	@Nonnull
	private static Entry entryAt(@Nonnull Path path) {
		try {
			BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class,
					LinkOption.NOFOLLOW_LINKS);
			if (attributes.isRegularFile()) {
				return Entry.FILE;
			}
			return attributes.isDirectory() ? Entry.FOLDER : Entry.OTHER;
		} catch (NoSuchFileException absent) {
			return Entry.ABSENT;
		} catch (IOException unreadable) {
			return Entry.OTHER;
		}
	}

	/** The kinds of entry the check tells apart. */
	private enum Entry {
		/** Nothing stands at the path. */
		ABSENT,
		/** A plain file. */
		FILE,
		/** A folder, not a link to one. */
		FOLDER,
		/** A link, another special entry, or one that cannot be inspected. */
		OTHER
	}

	/**
	 * Returns the first entry below the service folder, if it exists.
	 *
	 * @param serviceFolder the service folder of an output
	 * @return the entry found
	 */
	@Nonnull
	private static Optional<Path> firstServiceFileIn(@Nonnull Path serviceFolder) {
		if (belowAPlainFile(serviceFolder) || !present(serviceFolder)) {
			return Optional.empty();
		}
		if (!Files.isDirectory(serviceFolder, LinkOption.NOFOLLOW_LINKS)) {
			return Optional.of(serviceFolder);
		}
		try (Stream<Path> entries = Files.walk(serviceFolder)) {
			return entries.filter(entry -> !entry.equals(serviceFolder)).sorted().findFirst();
		} catch (IOException | UncheckedIOException unreadable) {
			return Optional.of(serviceFolder);
		}
	}

	/**
	 * Returns the folder this class was loaded from, or {@code null} when it came
	 * from an archive or cannot be told.
	 *
	 * @return the folder this class was loaded from
	 */
	@Nullable
	private static Path aresOrigin() {
		CodeSource source = FrameworkConfigurationGuard.class.getProtectionDomain().getCodeSource();
		if (source == null || source.getLocation() == null || !"file".equals(source.getLocation().getProtocol())) {
			return null;
		}
		try {
			return Path.of(source.getLocation().toURI()).toAbsolutePath().normalize();
		} catch (URISyntaxException | IllegalArgumentException unreadable) {
			return null;
		}
	}
}
