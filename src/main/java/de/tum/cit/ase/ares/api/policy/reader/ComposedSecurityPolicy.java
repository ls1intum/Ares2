package de.tum.cit.ase.ares.api.policy.reader;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;

import de.tum.cit.ase.ares.api.policy.SecurityPolicy;

/**
 * A policy as Ares enforces it, with its presets and parent files merged in,
 * and every policy file it was read from.
 * <p>
 * The files are kept so that Ares can protect each of them from student code:
 * changing a parent file changes the rules as much as changing the policy file.
 *
 * @since 2.3.0
 * @author Luka Petrovic
 * @param securityPolicy the merged policy; must not be null.
 * @param policyFiles    the real paths of the policy file, first, and its
 *                       parents; a JAR entry keeps its given path.
 */
public record ComposedSecurityPolicy(@Nonnull SecurityPolicy securityPolicy, @Nonnull List<Path> policyFiles) {

	/**
	 * Checks both parts and copies the file list, so the record stays unchanged.
	 *
	 * @throws NullPointerException if a part or a file is null.
	 */
	public ComposedSecurityPolicy {
		Objects.requireNonNull(securityPolicy, "securityPolicy must not be null");
		policyFiles = List.copyOf(Objects.requireNonNull(policyFiles, "policyFiles must not be null"));
	}
}
