package de.tum.cit.ase.ares.api.policy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;

/**
 * Refuses a policy that lets the tested code overwrite or create files on its
 * own policy file or the folder holding it. A grant on {@code *} or on a folder
 * further up is accepted, since the file-system checks protect the policy file
 * itself while the tests run.
 */
public final class PolicyWriteGrantGuard {

	/**
	 * How many names, the policy's and every link target met on the way, the guard
	 * follows before it refuses the policy, as a link loop would.
	 */
	static final int MAXIMUM_LINKS_FOLLOWED = 40;

	/** Not instantiable. */
	private PolicyWriteGrantGuard() {
		throw new SecurityException(
				Messages.localized("security.general.utility.initialization", PolicyWriteGrantGuard.class.getName()));
	}

	/**
	 * Refuses a policy whose overwrite or create grant names its own file or its
	 * folder, links followed. Names are taken exactly as written, spaces included.
	 *
	 * @param policyPath the policy file, as the test names it
	 * @param policy     the policy read from it
	 * @throws SecurityException naming the grant, or saying that a location cannot
	 *                           be resolved
	 */
	public static void requireNoWriteGrantOnThePolicy(@Nonnull Path policyPath, @Nonnull SecurityPolicy policy) {
		Objects.requireNonNull(policyPath, "policyPath must not be null");
		Objects.requireNonNull(policy, "policy must not be null");
		List<FilePermission> grants = policy.regardingTheSupervisedCode().theFollowingResourceAccessesArePermitted()
				.regardingFileSystemInteractions();
		for (FilePermission grant : grants) {
			String granted = grant.onThisPathAndAllPathsBelow();
			if ((grant.overwriteAllFiles() || grant.createAllFiles()) && !"*".equals(granted.strip())
					&& namesThePolicy(granted, policyPath)) {
				throw new SecurityException(Messages.localized("policy.write.grant.policy", policyPath, granted));
			}
		}
	}

	/**
	 * Tells whether a granted path leads to the policy file or its folder, read
	 * both as the file-system checks read it ({@code ..} removed first) and with
	 * links followed before {@code ..}.
	 *
	 * @param granted    the granted path, as written
	 * @param policyPath the policy file, as named
	 * @return true when the grant names the policy or its folder
	 */
	private static boolean namesThePolicy(@Nonnull String granted, @Nonnull Path policyPath) {
		Path grantedPath = grantedPath(granted, policyPath);
		Set<Path> protectedSpots = protectedSpots(policyPath, granted);
		return Stream.of(grantedPath, grantedPath.toAbsolutePath().normalize())
				.map(path -> realLocation(path, policyPath, granted)).anyMatch(protectedSpots::contains);
	}

	/**
	 * The granted path as a path, taken exactly as written. A grant Ares cannot
	 * read refuses the policy instead of being skipped.
	 *
	 * @param granted    the granted path, as written
	 * @param policyPath the policy file, for the refusal
	 * @return the granted path
	 */
	@Nonnull
	private static Path grantedPath(@Nonnull String granted, @Nonnull Path policyPath) {
		try {
			return Path.of(granted);
		} catch (InvalidPathException invalid) {
			throw unresolvable(policyPath, granted, invalid);
		}
	}

	/**
	 * Every place a write to which changes the policy: for each way the file may be
	 * opened (as named, and with {@code .} and {@code ..} removed), the stored
	 * location of its name and the folder holding it, then the same for each link
	 * target met, link after link.
	 *
	 * @param policyPath the policy file, as named
	 * @param granted    the granted path, for the refusal
	 * @return the places, absolute and real
	 */
	@Nonnull
	static Set<Path> protectedSpots(@Nonnull Path policyPath, @Nonnull String granted) {
		Path named = policyPath.toAbsolutePath();
		Set<Path> spots = new LinkedHashSet<>();
		for (Path way : List.of(named, named.normalize())) {
			Path current = way;
			Set<Path> walked = new LinkedHashSet<>();
			while (current != null) {
				if (!walked.add(current) || walked.size() > MAXIMUM_LINKS_FOLLOWED) {
					throw unresolvable(policyPath, granted, null);
				}
				Path stored = storedLocation(current, policyPath, granted);
				spots.add(stored);
				if (stored.getParent() != null) {
					spots.add(stored.getParent());
				}
				current = linkTarget(stored, policyPath, granted);
			}
		}
		return spots;
	}

	/**
	 * Where a name is stored: its folder's real location plus the name, without
	 * following the name itself.
	 *
	 * @param path       an absolute path
	 * @param policyPath the policy file, for the refusal
	 * @param granted    the granted path, for the refusal
	 * @return the stored location
	 */
	@Nonnull
	private static Path storedLocation(@Nonnull Path path, @Nonnull Path policyPath, @Nonnull String granted) {
		Path parent = path.getParent();
		Path fileName = path.getFileName();
		if (parent == null || fileName == null) {
			return realLocation(path, policyPath, granted);
		}
		return realLocation(parent, policyPath, granted).resolve(fileName.toString());
	}

	/**
	 * Where a link points, read beside the link, when the stored name is one.
	 *
	 * @param stored     the stored location of a name
	 * @param policyPath the policy file, for the refusal
	 * @param granted    the granted path, for the refusal
	 * @return the link's target, absolute; {@code null} when it is no link
	 */
	@Nullable
	private static Path linkTarget(@Nonnull Path stored, @Nonnull Path policyPath, @Nonnull String granted) {
		if (!Files.isSymbolicLink(stored)) {
			return null;
		}
		try {
			return stored.resolveSibling(Files.readSymbolicLink(stored)).toAbsolutePath();
		} catch (IOException | InvalidPathException unreadable) {
			throw unresolvable(policyPath, granted, unreadable);
		}
	}

	/**
	 * Where a path really leads: its nearest existing ancestor with every link
	 * resolved, followed by the part that does not exist yet. Links are resolved
	 * before {@code ..} is applied.
	 *
	 * @param path       the path
	 * @param policyPath the policy file, for the refusal
	 * @param granted    the granted path, for the refusal
	 * @return the real location, absolute
	 * @throws SecurityException when Ares cannot tell where the path leads
	 */
	@Nonnull
	private static Path realLocation(@Nonnull Path path, @Nonnull Path policyPath, @Nonnull String granted) {
		Path absolute = path.toAbsolutePath();
		Path existing = absolute;
		while (existing != null && isMissing(existing, policyPath, granted)) {
			existing = existing.getParent();
		}
		if (existing == null) {
			return absolute.normalize();
		}
		try {
			return existing.toRealPath().resolve(existing.relativize(absolute)).normalize();
		} catch (IOException unreadable) {
			throw unresolvable(policyPath, granted, unreadable);
		}
	}

	/**
	 * Tells whether nothing, not even a link, is stored at a path.
	 *
	 * @param path       the path
	 * @param policyPath the policy file, for the refusal
	 * @param granted    the granted path, for the refusal
	 * @return true when the path is certainly missing
	 * @throws SecurityException when Ares cannot tell
	 */
	private static boolean isMissing(@Nonnull Path path, @Nonnull Path policyPath, @Nonnull String granted) {
		if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
			return false;
		}
		if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
			return true;
		}
		throw unresolvable(policyPath, granted, null);
	}

	/**
	 * The refusal for a grant whose real location Ares cannot work out.
	 *
	 * @param policyPath the policy file, as named
	 * @param granted    the granted path, as written
	 * @param cause      why, or {@code null}
	 * @return the exception to throw
	 */
	@Nonnull
	private static SecurityException unresolvable(@Nonnull Path policyPath, @Nonnull String granted,
			@Nullable Exception cause) {
		return new SecurityException(Messages.localized("policy.write.grant.unresolvable", policyPath, granted), cause);
	}
}
