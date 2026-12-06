package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import java.nio.file.Path;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A file the checks look at: a path, and whether only its own entry counts, as
 * for a delete or the new name of a move, which act on a link itself rather
 * than on where it points. It mirrors the instrumentation backend's FileTarget.
 *
 * @param path  the path, or {@code null}
 * @param entry whether the last name is taken as an entry, its link not
 *              followed
 * @since 2.0.0
 * @author Markus Paulsen
 */
record FileTarget(@Nullable Path path, boolean entry) {

	/**
	 * A target whose links are all followed.
	 *
	 * @param path the path, or {@code null}
	 */
	FileTarget(@Nullable Path path) {
		this(path, false);
	}

	/**
	 * Returns a human-readable string representation of this file target.
	 * <p>
	 * Description: Returns the string form of the path, or {@code <unknown>} if the
	 * path is {@code null}.
	 *
	 * @return non-null display string
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Nonnull
	String toDisplayString() {
		return path == null ? "<unknown>" : path.toString();
	}
}
