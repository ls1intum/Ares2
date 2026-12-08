package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import java.nio.file.Path;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A file-system target: the path as the code gave it, made absolute, whether it
 * came from a {@link Path}, a {@link java.io.File}, a {@link java.net.URI}, a
 * {@link java.net.URL} or a {@link String}. It is a top-level class because the
 * agent injects classes into the bootstrap class loader one by one and would
 * not pick up a nested one.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 */
public record FileTarget(@Nullable Path path) {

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
