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
		@Nonnull
		Path real = policyPath.toRealPath();
		@Nonnull
		Set<Path> way = new LinkedHashSet<>();
		way.add(real);
		@Nonnull
		Set<Path> passedFolders = new LinkedHashSet<>();
		@Nonnull
		Path absolute = policyPath.toAbsolutePath();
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
				way.add(link.toRealPath(LinkOption.NOFOLLOW_LINKS));
				@Nonnull
				Path target = Files.readSymbolicLink(link);
				current = target.isAbsolute() ? target.getRoot() : current;
				addInFront(pending, target);
			} else if (!".".equals(name.toString())) {
				current = folderOnTheWay(current.resolve(name), real, passedFolders);
			}
		}
		passedFolders.stream().filter(folder -> way.stream().noneMatch(entry -> entry.startsWith(folder)))
				.forEach(way::add);
		return List.copyOf(way);
	}

	/**
	 * Lists the paths to protect for a policy file of another test, like
	 * {@link #pathsOnTheWayTo(Path)}. Where that file or its way cannot be resolved
	 * yet, the place it would be created at is protected instead, so that no code
	 * creates it there.
	 *
	 * @param policyPath the policy file as the other test names it
	 * @return the paths to protect, never empty
	 */
	@Nonnull
	static List<Path> pathsOnTheWayToOrWhereItWouldBe(@Nonnull Path policyPath) {
		try {
			return pathsOnTheWayTo(policyPath);
		} catch (IOException | SecurityException | InvalidPathException unresolvable) {
			return List.of(whereItWouldBe(policyPath.toAbsolutePath()));
		}
	}

	/**
	 * Notes a folder the way passes that is not a link, unless it lies above the
	 * real location, named by its real location then.
	 *
	 * @param entry         the folder, inside a folder already resolved
	 * @param real          the real location of the policy file
	 * @param passedFolders the folders noted so far
	 * @return the folder, from which the way goes on
	 * @throws IOException if the folder does not exist
	 */
	@Nonnull
	private static Path folderOnTheWay(@Nonnull Path entry, @Nonnull Path real, @Nonnull Set<Path> passedFolders)
			throws IOException {
		if (real.startsWith(entry)) {
			return entry;
		}
		@Nonnull
		Path existing = entry.toRealPath(LinkOption.NOFOLLOW_LINKS);
		if (!real.startsWith(existing)) {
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
