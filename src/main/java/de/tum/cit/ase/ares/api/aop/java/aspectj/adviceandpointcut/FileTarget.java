package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import java.nio.file.Path;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A file-system target: the path as the code gave it, made absolute, whether it
 * came from a {@link Path}, a {@link java.io.File}, a {@link java.net.URI}, a
 * {@link java.net.URL} or a {@link String}. It is its own type to mirror the
 * instrumentation backend, and package-private, as only the aspect uses it.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 */
record FileTarget(@Nullable Path path) {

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
