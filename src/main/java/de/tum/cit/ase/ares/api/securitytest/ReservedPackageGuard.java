package de.tum.cit.ase.ares.api.securitytest;

import java.util.List;

import javax.annotation.Nullable;

import de.tum.cit.ase.ares.api.architecture.java.wala.WalaPathClassification;
import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * Rejects supervised (student) code that declares a package under one of Ares's
 * trusted infrastructure prefixes.
 * <p>
 * The static analysers and the runtime AOP both treat those prefixes as trusted
 * (not student code): ArchUnit excludes {@code de.tum.cit.ase.ares.api} from
 * import, WALA classifies Ares-owned package prefixes as infrastructure, and
 * the runtime advice ignores stack frames in those packages. A submission that
 * declares such a package would therefore be trusted by name and bypass every
 * check. This guard fails closed before any analysis or execution rather than
 * letting that happen.
 * <p>
 * Platform namespaces are also reserved against student impersonation. WALA
 * nevertheless analyses application-loaded third-party JARs in those namespaces
 * and distinguishes the real platform by classloader origin.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 */
public final class ReservedPackageGuard {

	private ReservedPackageGuard() {
		throw new IllegalStateException(
				Messages.localized("security.general.utility.initialization", "ReservedPackageGuard"));
	}

	/**
	 * The package prefixes (each ending in a dot) that student code must not
	 * declare.
	 */
	private static final List<String> RESERVED_PREFIXES = WalaPathClassification.RESERVED_PACKAGE_PREFIXES;

	/** Where the packages of Ares itself lie. */
	private static final String OWN_NAMESPACE = "de.tum.";

	/**
	 * Returns the reserved prefix that the given package falls under, or
	 * {@code null} if the package is not reserved. A {@code null} or blank package
	 * is never reserved (the default package cannot collide with a trusted prefix).
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param packageName the dotted package name to test
	 * @return the matched reserved prefix, or {@code null}
	 */
	@Nullable
	public static String reservedPrefixOf(@Nullable String packageName) {
		if (packageName == null || packageName.isBlank()) {
			return null;
		}
		// Append a dot so a package equal to a prefix without its trailing dot (e.g.
		// "jdk") still matches "jdk.", while a shorter parent (e.g. the pinned
		// "de.tum.cit.ase.ares") does not match the longer "de.tum.cit.ase.ares.api.".
		String normalized = packageName.endsWith(".") ? packageName : packageName + ".";
		for (String reserved : RESERVED_PREFIXES) {
			if (normalized.startsWith(reserved)) {
				return reserved;
			}
		}
		return null;
	}

	/**
	 * Returns the reserved prefix that lies <em>below</em> the given package, or
	 * {@code null} if none does.
	 * <p>
	 * The complement of {@link #reservedPrefixOf(String)}: it finds a package that
	 * <em>contains</em> a trusted namespace, such as {@code de.tum.cit}. Such a
	 * package is not refused as a permission, only as a supervised scope derived
	 * without a policy. Both ends get a trailing dot before comparing.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param packageName the dotted package name to test
	 * @return the reserved prefix lying below it, or {@code null}
	 */
	@Nullable
	public static String ancestorOfReservedPrefix(@Nullable String packageName) {
		if (packageName == null || packageName.isBlank()) {
			return null;
		}
		String normalized = packageName.endsWith(".") ? packageName : packageName + ".";
		for (String reserved : RESERVED_PREFIXES) {
			if (reserved.startsWith(normalized) && !reserved.equals(normalized)) {
				return reserved;
			}
		}
		return null;
	}

	/**
	 * Refuses a supervised package of a policy that lies above a library's reserved
	 * package, such as {@code org}: the frames of JUnit would count as student code
	 * at runtime. Packages above Ares' own, such as {@code de.tum.cit}, are
	 * allowed.
	 *
	 * @param packageName the supervised package the policy names
	 * @throws SecurityException if a library's reserved package lies below it
	 */
	public static void validateNoLibraryBelow(@Nullable String packageName) {
		if (packageName == null || packageName.isBlank()) {
			return;
		}
		String normalized = packageName + ".";
		RESERVED_PREFIXES.stream()
				.filter(reserved -> reserved.startsWith(normalized) && !reserved.startsWith(OWN_NAMESPACE)).findFirst()
				.ifPresent(reserved -> {
					throw new SecurityException(Messages.localized("security.policy.package.above.library", packageName,
							reserved.substring(0, reserved.length() - 1)));
				});
	}

	/**
	 * Whether a package is one of Ares' own reserved packages, not one of a
	 * library.
	 *
	 * @param packageName the dotted package name to test
	 * @return {@code true} if it lies under a reserved prefix of Ares
	 */
	public static boolean isOwnPackage(@Nullable String packageName) {
		String reserved = reservedPrefixOf(packageName);
		return reserved != null && reserved.startsWith(OWN_NAMESPACE);
	}

	/**
	 * Throws a {@link SecurityException} if the given package is reserved.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param packageName the dotted package name to validate
	 */
	public static void validatePackage(@Nullable String packageName) {
		String reserved = reservedPrefixOf(packageName);
		if (reserved != null) {
			throw new SecurityException(Messages.localized("security.policy.reserved.package", packageName, reserved));
		}
	}

	/**
	 * Validates the declaring package of each fully qualified class name, throwing
	 * a {@link SecurityException} on the first one that is reserved.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param fullyQualifiedClassNames the binary class names to validate
	 */
	public static void validateClassNames(@Nullable Iterable<String> fullyQualifiedClassNames) {
		if (fullyQualifiedClassNames == null) {
			return;
		}
		for (String className : fullyQualifiedClassNames) {
			if (className == null) {
				continue;
			}
			int lastDot = className.lastIndexOf('.');
			String packageName = lastDot > 0 ? className.substring(0, lastDot) : "";
			validatePackage(packageName);
		}
	}
}
