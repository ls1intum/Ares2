package de.tum.cit.ase.ares.api.buildtoolconfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Immutable, shared description of a discovered Java build. All paths are
 * absolute, normalised and confined to the canonical project root.
 */
public record BuildToolConfiguration(BuildMode buildMode, Path projectRoot, List<Path> productionSourceRoots,
		List<Path> testSourceRoots, Path productionOutputRoot, Path testOutputRoot, boolean productionRootsComplete,
		boolean reportedByGradle) {

	private static final Logger LOG = LoggerFactory.getLogger(BuildToolConfiguration.class);

	/**
	 * Validates and canonicalises a discovered build configuration.
	 *
	 * @param buildMode               the selected build tool
	 * @param projectRoot             the project root
	 * @param productionSourceRoots   the production source roots
	 * @param testSourceRoots         the test source roots
	 * @param productionOutputRoot    the production bytecode root
	 * @param testOutputRoot          the test bytecode root
	 * @param productionRootsComplete whether the production source roots are known
	 *                                to be the whole of the main source set
	 * @param reportedByGradle        whether Gradle itself named the folders, so
	 *                                the tests run no class from another folder
	 */
	public BuildToolConfiguration {
		buildMode = Objects.requireNonNull(buildMode, "buildMode must not be null");
		projectRoot = canonicalise(Objects.requireNonNull(projectRoot, "projectRoot must not be null"));
		productionSourceRoots = validateRoots(projectRoot, productionSourceRoots, "productionSourceRoots");
		testSourceRoots = validateRoots(projectRoot, testSourceRoots, "testSourceRoots");
		productionOutputRoot = validateContained(projectRoot, productionOutputRoot, "productionOutputRoot");
		testOutputRoot = validateContained(projectRoot, testOutputRoot, "testOutputRoot");
	}

	/**
	 * A configuration whose folders Gradle did not report itself.
	 *
	 * @param buildMode               the selected build tool
	 * @param projectRoot             the project root
	 * @param productionSourceRoots   the production source roots
	 * @param testSourceRoots         the test source roots
	 * @param productionOutputRoot    the production bytecode root
	 * @param testOutputRoot          the test bytecode root
	 * @param productionRootsComplete whether the production source roots are known
	 *                                to be the whole of the main source set
	 */
	public BuildToolConfiguration(BuildMode buildMode, Path projectRoot, List<Path> productionSourceRoots,
			List<Path> testSourceRoots, Path productionOutputRoot, Path testOutputRoot,
			boolean productionRootsComplete) {
		this(buildMode, projectRoot, productionSourceRoots, testSourceRoots, productionOutputRoot, testOutputRoot,
				productionRootsComplete, false);
	}

	/**
	 * A configuration whose production source roots are the whole of the main
	 * source set. Almost every layout is read in full, so completeness is the
	 * ordinary case; a reader states otherwise where it could not resolve a
	 * declaration, or resolved one to a directory that is not there.
	 *
	 * @param buildMode             the selected build tool
	 * @param projectRoot           the project root
	 * @param productionSourceRoots the production source roots
	 * @param testSourceRoots       the test source roots
	 * @param productionOutputRoot  the production bytecode root
	 * @param testOutputRoot        the test bytecode root
	 */
	public BuildToolConfiguration(BuildMode buildMode, Path projectRoot, List<Path> productionSourceRoots,
			List<Path> testSourceRoots, Path productionOutputRoot, Path testOutputRoot) {
		this(buildMode, projectRoot, productionSourceRoots, testSourceRoots, productionOutputRoot, testOutputRoot,
				true);
	}

	/**
	 * Resolves a bytecode scope against this build's outputs. An absolute scope is
	 * taken as it is. Every scope must stay inside the project.
	 *
	 * @param withinPath  the optional scope, relative to the build output or
	 *                    absolute
	 * @param packageName the fallback package name
	 * @return the resolved classpath
	 * @throws SecurityException if a relative scope, or the package path used
	 *                           without one, starts at a root or a drive, or if the
	 *                           scope leaves the project
	 */
	public String classpath(Path withinPath, String packageName) {
		Path scope = withinPath != null && withinPath.isAbsolute() ? withinPath
				: BuildMode.resolveClasspath(withinPath, packageName, productionOutputRoot, testOutputRoot);
		String resolved = validateContained(projectRoot, scope, "withinPath").toString();
		LOG.info("Resolved Ares analysis/import path for {}: {}", buildMode, resolved);
		return resolved;
	}

	private static List<Path> validateRoots(Path projectRoot, List<Path> roots, String name) {
		Objects.requireNonNull(roots, name + " must not be null");
		return roots.stream().map(root -> validateContained(projectRoot, root, name)).distinct().sorted().toList();
	}

	/**
	 * The canonical form of a path that has to stay inside the project.
	 *
	 * @param projectRoot the canonical project root
	 * @param path        the path to check, relative to the project or absolute
	 * @param name        what the path is for, as the refusal names it
	 * @return the path in canonical form
	 * @throws SecurityException if the path leaves the project
	 */
	private static Path validateContained(Path projectRoot, Path path, String name) {
		Path candidate = Objects.requireNonNull(path, name + " must not contain null");
		Path resolved = candidate.isAbsolute() ? candidate : projectRoot.resolve(candidate);
		Path canonical = canonicalise(resolved);
		if (!canonical.startsWith(projectRoot)) {
			throw new SecurityException(Messages.localized("security.build.tool.path.outside.project", name, path));
		}
		return canonical;
	}

	/**
	 * Canonicalises the nearest existing ancestor and safely appends missing names.
	 *
	 * @param path the path to canonicalise
	 * @return the canonical path
	 * @throws SecurityException if no part of the path exists, or if the real
	 *                           location of the part that exists cannot be read
	 */
	public static Path canonicalise(Path path) {
		Path absolute = path.toAbsolutePath().normalize();
		Path existing = absolute;
		while (existing != null && !Files.exists(existing)) {
			existing = existing.getParent();
		}
		if (existing == null) {
			throw new SecurityException(Messages.localized("security.build.tool.path.ancestor.missing", path));
		}
		try {
			Path realExisting = existing.toRealPath();
			return realExisting.resolve(existing.relativize(absolute)).normalize();
		} catch (IOException exception) {
			throw new SecurityException(Messages.localized("security.build.tool.path.canonicalise.failed", path),
					exception);
		}
	}
}
