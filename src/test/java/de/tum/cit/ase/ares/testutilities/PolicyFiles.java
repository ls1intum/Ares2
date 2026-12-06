package de.tum.cit.ase.ares.testutilities;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes small, valid policy files for tests that need a real file to read,
 * told apart by the package they supervise.
 */
public final class PolicyFiles {

	/** Prevents creating instances of this helper. */
	private PolicyFiles() {
	}

	/**
	 * Writes a policy that supervises the given package and grants nothing,
	 * creating missing folders.
	 *
	 * @param file        the policy file
	 * @param packageName the supervised package, which tells readings apart
	 * @return the file
	 */
	public static Path write(Path file, String packageName) {
		return writeWithFileGrant(file, packageName, null);
	}

	/**
	 * Writes a policy that supervises the given package and grants overwrite on one
	 * path, or nothing when the path is {@code null}.
	 *
	 * @param file        the policy file
	 * @param packageName the supervised package
	 * @param overwrite   the path granted for overwriting, or {@code null}
	 * @return the file
	 */
	public static Path writeWithFileGrant(Path file, String packageName, String overwrite) {
		String fileGrants = overwrite == null ? " [ ]"
				: "\n      - readAllFiles: false\n        overwriteAllFiles: true\n        createAllFiles: false\n"
						+ "        executeAllFiles: false\n        deleteAllFiles: false\n"
						+ "        onThisPathAndAllPathsBelow: '" + overwrite.replace("'", "''") + "'";
		String text = """
				thisPolicyFileCompliesToThePolicyVersion: 1
				regardingTheSupervisedCode:
				  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ
				  theSupervisedCodeUsesTheFollowingPackage: "%s"
				  theMainClassInsideThisPackageIs: "Main"
				  theFollowingClassesAreTestClasses: [ ]
				  theFollowingResourceAccessesArePermitted:
				    regardingFileSystemInteractions:%s
				    regardingNetworkConnections: [ ]
				    regardingCommandExecutions: [ ]
				    regardingThreadCreations: [ ]
				    regardingPackageImports: [ ]
				    regardingTimeouts:
				      - timeout: 3000
				""".formatted(packageName, fileGrants);
		try {
			Files.createDirectories(file.toAbsolutePath().getParent());
			return Files.writeString(file, text);
		} catch (IOException unwritable) {
			throw new UncheckedIOException(unwritable);
		}
	}

	/**
	 * Returns the package a read policy supervises.
	 *
	 * @param policy the policy
	 * @return its package
	 */
	public static String packageOf(de.tum.cit.ase.ares.api.policy.SecurityPolicy policy) {
		return policy.regardingTheSupervisedCode().theSupervisedCodeUsesTheFollowingPackage();
	}
}
