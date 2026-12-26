package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import java.nio.file.FileSystem;
import java.nio.file.Path;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A file the checks look at: a path, and whether only its own entry counts, as
 * for a delete or the new name of a move, which act on a link itself rather
 * than on where it points. The agent loads it on its own, so it is a top-level
 * class.
 *
 * @param path    the path, or {@code null}
 * @param entry   whether the last name is taken as an entry, its link not
 *                followed
 * @param archive the open archive whose inside the code named, in which case
 *                the path is the archive itself, or {@code null}
 * @since 2.0.0
 * @author Markus Paulsen
 */
public record FileTarget(@Nullable Path path, boolean entry, @Nullable FileSystem archive) {

	/**
	 * A target whose links are all followed.
	 *
	 * @param path the path, or {@code null}
	 */
	public FileTarget(@Nullable Path path) {
		this(path, false);
	}

	/**
	 * A target outside any open archive.
	 *
	 * @param path  the path, or {@code null}
	 * @param entry whether the last name is taken as an entry
	 */
	public FileTarget(@Nullable Path path, boolean entry) {
		this(path, entry, null);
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
	public String toDisplayString() {
		return path == null ? "<unknown>" : path.toString();
	}
}
