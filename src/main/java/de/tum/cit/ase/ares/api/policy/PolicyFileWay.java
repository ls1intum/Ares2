package de.tum.cit.ase.ares.api.policy;

import java.io.IOException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Finds what supervised code must not change so that a policy file stays the
 * one its test names: the file itself and the way to it. Code that moved or
 * replaced a folder or a link on that way could put a different policy at the
 * path the test names, even with the real file untouched.
 */
final class PolicyFileWay {

	/**
	 * The most links one way may pass before it counts as a loop, as on common file
	 * systems.
	 */
	private static final int MAX_LINKS_FOLLOWED = 40;

	/** Not instantiable, as it only holds the search for the way. */
	private PolicyFileWay() {
		throw new SecurityException(Messages.localized("security.general.utility.initialization", "PolicyFileWay"));
	}

	/**
	 * Lists the paths to protect for an existing policy file: its real location
	 * first, then every link on the way, then every folder passed that lies above
	 * none of these, as {@code dir/..} passes {@code dir}. Each is named by its
	 * real folder and its own name.
	 *
	 * @param policyPath the policy file as the test names it
	 * @return the paths to protect, the real location first
	 * @throws IOException if a part of the way cannot be resolved
	 */
	@Nonnull
	static List<Path> pathsOnTheWayTo(@Nonnull Path policyPath) throws IOException {
		return walk(policyPath.toAbsolutePath(), policyPath.toRealPath());
	}

	/**
	 * Lists the paths to protect for a policy file of another test, like
	 * {@link #pathsOnTheWayTo(Path)}. Where that file does not exist yet, the place
	 * it would be created at comes first, past any link on the way, then the links
	 * and folders met. Where even the way fails, the place the path names is kept.
	 *
	 * @param policyPath the policy file as the other test names it
	 * @return the paths to protect, never empty
	 */
	@Nonnull
	static List<Path> pathsOnTheWayToOrWhereItWouldBe(@Nonnull Path policyPath) {
		try {
			return pathsOnTheWayTo(policyPath);
		} catch (IOException | SecurityException | InvalidPathException unresolvable) {
			return wayToWhereItWouldBe(policyPath);
		}
	}

	/**
	 * Lists the paths to protect for a policy file that does not exist, or, where
	 * its way cannot be walked either, the place its path names.
	 *
	 * @param policyPath the missing policy file
	 * @return the paths to protect, never empty
	 */
	@Nonnull
	private static List<Path> wayToWhereItWouldBe(@Nonnull Path policyPath) {
		try {
			return walk(policyPath.toAbsolutePath(), null);
		} catch (IOException | SecurityException | InvalidPathException unresolvable) {
			return List.of(whereItWouldBe(policyPath.toAbsolutePath()));
		}
	}

	/**
	 * Walks a path part by part, following links, and lists its end first, then the
	 * links met, the missing parts, and the folders passed above none of these.
	 * Without a real location, it stops at the first missing part; the last part
	 * below it is the end.
	 *
	 * @param absolute the policy file as an absolute path
	 * @param real     its real location, or {@code null} if it is missing
	 * @return the paths to protect, the end first
	 * @throws IOException if a part of the way cannot be resolved
	 */
	@Nonnull
	private static List<Path> walk(@Nonnull Path absolute, @Nullable Path real) throws IOException {
		@Nullable
		Path end = real;
		@Nonnull
		Set<Path> links = new LinkedHashSet<>();
		@Nonnull
		List<Path> missingParts = new ArrayList<>();
		@Nonnull
		Set<Path> passedFolders = new LinkedHashSet<>();
		@Nullable
		Path current = absolute.getRoot();
		@Nonnull
		Deque<Path> pending = new ArrayDeque<>();
		absolute.forEach(pending::addLast);
		int linksFollowed = 0;
		while (current != null && !pending.isEmpty()) {
			@Nonnull
			Path name = pending.removeFirst();
			if ("..".equals(name.toString())) {
				current = current.getParent() == null ? current : current.getParent();
			} else if (Files.isSymbolicLink(current.resolve(name))) {
				@Nonnull
				Path link = current.resolve(name);
				if (++linksFollowed > MAX_LINKS_FOLLOWED) {
					throw new FileSystemLoopException(link.toString());
				}
				links.add(link.toRealPath(LinkOption.NOFOLLOW_LINKS));
				@Nonnull
				Path target = Files.readSymbolicLink(link);
				current = target.isAbsolute() ? target.getRoot() : current;
				addInFront(pending, target);
			} else if (real == null && Files.notExists(current.resolve(name), LinkOption.NOFOLLOW_LINKS)) {
				missingParts.addAll(missingFrom(current.resolve(name), pending));
				end = missingParts.get(missingParts.size() - 1);
				break;
			} else if (!".".equals(name.toString())) {
				current = folderOnTheWay(current.resolve(name), real, passedFolders);
			}
		}
		@Nonnull
		Set<Path> way = new LinkedHashSet<>();
		way.add(end == null ? Objects.requireNonNullElse(current, absolute) : end);
		way.addAll(links);
		way.addAll(missingParts);
		passedFolders.stream().filter(folder -> way.stream().noneMatch(entry -> entry.startsWith(folder)))
				.forEach(way::add);
		return List.copyOf(way);
	}

	/**
	 * The first missing part of the way and each part below it, down to the place
	 * the file would be created at, which comes last. Code creating any of them, as
	 * a folder or a link, could steer the way elsewhere.
	 *
	 * @param missing the first part of the way that does not exist
	 * @param pending the parts still to walk
	 * @return the missing parts, the place of the file last
	 */
	@Nonnull
	private static List<Path> missingFrom(@Nonnull Path missing, @Nonnull Deque<Path> pending) {
		@Nonnull
		Set<Path> parts = new LinkedHashSet<>();
		parts.add(missing);
		@Nonnull
		Path place = missing;
		for (Path name : pending) {
			place = place.resolve(name);
			if (place.normalize().startsWith(missing)) {
				parts.add(place.normalize());
			}
		}
		parts.remove(place.normalize());
		parts.add(place.normalize());
		return List.copyOf(parts);
	}

	/**
	 * Notes a folder the way passes that is not a link, unless it lies above the
	 * real location, named by its real location then.
	 *
	 * @param entry         the folder, inside a folder already resolved
	 * @param real          the real location of the policy file, if it exists
	 * @param passedFolders the folders noted so far
	 * @return the folder, from which the way goes on
	 * @throws IOException if the folder does not exist
	 */
	@Nonnull
	private static Path folderOnTheWay(@Nonnull Path entry, @Nullable Path real, @Nonnull Set<Path> passedFolders)
			throws IOException {
		if (real != null && real.startsWith(entry)) {
			return entry;
		}
		@Nonnull
		Path existing = entry.toRealPath(LinkOption.NOFOLLOW_LINKS);
		if (real == null || !real.startsWith(existing)) {
			passedFolders.add(existing);
		}
		return existing;
	}

	/**
	 * Puts the parts of a link's target in front of the parts still to walk, in
	 * their own order.
	 *
	 * @param pending the parts still to walk
	 * @param target  the target of a link
	 */
	private static void addInFront(@Nonnull Deque<Path> pending, @Nonnull Path target) {
		@Nonnull
		List<Path> names = new ArrayList<>();
		target.forEach(names::add);
		for (int index = names.size() - 1; index >= 0; index--) {
			pending.addFirst(names.get(index));
		}
	}

	/**
	 * The place a missing file would be created at: the real location of its
	 * deepest folder that exists, followed by the rest of the path.
	 *
	 * @param absolute the file as an absolute path
	 * @return the place it would be created at
	 */
	@Nonnull
	private static Path whereItWouldBe(@Nonnull Path absolute) {
		for (@Nullable
		Path existing = absolute.getParent(); existing != null; existing = existing.getParent()) {
			@Nullable
			Path realExisting = realPathOrNull(existing);
			if (realExisting != null) {
				return realExisting.resolve(absolute.subpath(existing.getNameCount(), absolute.getNameCount()))
						.normalize();
			}
		}
		return absolute.normalize();
	}

	/**
	 * The real location of a path, or {@code null} if it does not exist or cannot
	 * be resolved.
	 *
	 * @param path the path
	 * @return its real location, or {@code null}
	 */
	@Nullable
	private static Path realPathOrNull(@Nonnull Path path) {
		try {
			return path.toRealPath();
		} catch (IOException | SecurityException unresolvable) {
			return null;
		}
	}
}
