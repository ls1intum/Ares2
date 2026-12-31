package de.tum.cit.ase.ares.api.phobos;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import de.tum.cit.ase.ares.api.aop.fileSystem.java.JavaFileSystemExtractor;
import de.tum.cit.ase.ares.api.aop.networkSystem.java.JavaNetworkSystemExtractor;
import de.tum.cit.ase.ares.api.aop.resourceLimits.java.JavaResourceLimitsExtractor;
import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.phobos.java.JavaPhobosTestCaseSupported;
import de.tum.cit.ase.ares.api.policy.policySubComponents.FilePermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkConnectionPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkListenerPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkPermission;
import de.tum.cit.ase.ares.api.policy.policySubComponents.ResourceLimitsPermission;

/**
 * Generates a Phobos security test case file based on the provided permissions.
 * <p>
 * Description: This class provides a method to create a Phobos security test
 * case file that includes filesystem, network, and resource limits permissions.
 * <p>
 * Design Rationale: The separation of concerns allows for clear organization of
 * permissions and facilitates the generation of security test cases.
 *
 * @author Ajayvir Singh
 * @since 2.0.1
 */
public class JavaPhobosTestCase extends PhobosTestCase {

	/**
	 * The shape of a line the Phobos reader takes as a section header. Written with
	 * {@link Pattern#DOTALL} so that it matches what the reader's own test matches,
	 * which is any character between the brackets.
	 */
	private static final Pattern PARSER_SECTION_HEADER = Pattern.compile("\\[.+\\]", Pattern.DOTALL);

	/**
	 * The supplier for the resource accesses permitted as defined in the security
	 * policy.
	 */
	@Nonnull
	private final Supplier<List<?>> resourceAccessSupplier;

	/**
	 * Initializes the configuration with the given support type and resource
	 * accesses.
	 *
	 * @param javaTestCaseSupported  the type of security test case being supported,
	 *                               must not be null.
	 * @param resourceAccessSupplier the resource accesses permitted as defined in
	 *                               the security policy, must not be null.
	 */
	public JavaPhobosTestCase(@Nonnull JavaPhobosTestCaseSupported javaTestCaseSupported,
			@Nonnull Supplier<List<?>> resourceAccessSupplier) {
		super(javaTestCaseSupported, new JavaFileSystemExtractor(resourceAccessSupplier),
				new JavaNetworkSystemExtractor(resourceAccessSupplier),
				new JavaResourceLimitsExtractor(resourceAccessSupplier));
		this.resourceAccessSupplier = resourceAccessSupplier;
	}

	/**
	 * Writes the Phobos configuration of a policy of version 1.
	 *
	 * @param filePermissions           the permitted file operations.
	 * @param networkPermissions        the permitted network operations.
	 * @param resourceLimitsPermissions the limits.
	 * @return the configuration
	 */
	@Nonnull
	public static String writePhobosSecurityTestCaseFile(@Nonnull List<FilePermission> filePermissions,
			@Nonnull List<NetworkPermission> networkPermissions,
			@Nonnull List<ResourceLimitsPermission> resourceLimitsPermissions) {
		return writePhobosConfiguration(filePermissions, networkPermissions, resourceLimitsPermissions);
	}

	/**
	 * Writes the Phobos configuration, one section per kind of permission and none
	 * without an entry. Phobos refuses a section name it does not know.
	 *
	 * @param files    the permitted file operations.
	 * @param networks the network entries of both policy versions.
	 * @param limits   the limits.
	 * @return the configuration
	 */
	@Nonnull
	static String writePhobosConfiguration(@Nonnull List<FilePermission> files, @Nonnull List<?> networks,
			@Nonnull List<ResourceLimitsPermission> limits) {
		List<NetworkListenerPermission> listeners = JavaNetworkSystemExtractor.entriesOf(networks,
				NetworkListenerPermission.class);
		StringBuilder cfg = new StringBuilder();
		appendFilesystemSection(cfg, "read", files, FilePermission::readAllFiles);
		appendFilesystemSection(cfg, "execute", files, FilePermission::executeAllFiles);
		appendFilesystemSection(cfg, "write", files, FilePermission::overwriteAllFiles);
		appendFilesystemSection(cfg, "create", files, FilePermission::createAllFiles);
		appendFilesystemSection(cfg, "create-symlink", files, FilePermission::createAllFiles);
		appendFilesystemSection(cfg, "delete", files, FilePermission::deleteAllFiles);
		appendFilesystemSection(cfg, "restructure", files, file -> file.createAllFiles() && file.deleteAllFiles());
		appendSection(cfg, "connect", bothTransports(targets(networks)));
		appendSection(cfg, "bind", bothTransports(
				listeners.stream().map(NetworkListenerPermission::listenOnThePort).sorted().map(String::valueOf)));
		appendSection(cfg, "accept",
				listeners.stream().filter(listener -> listener.exposeOnThePort() != null)
						.map(listener -> "expose " + listener.exposeOnThePort() + " to " + listener.listenOnThePort()
								+ " from " + String.join(", ", listener.acceptConnectionsFrom())));
		appendLimitsSection(cfg, "limits", new JavaResourceLimitsExtractor(() -> limits).collectResourceLimits());
		return cfg.toString();
	}

	/**
	 * Starts the builder for the Java phobos test case.
	 */
	public static JavaPhobosTestCase.Builder builder() {
		return new JavaPhobosTestCase.Builder();
	}

	/**
	 * Appends a section with the paths of every entry that grants one right. The
	 * path for every file is the root folder in Phobos.
	 *
	 * @param out    the text to append to.
	 * @param header the section's name.
	 * @param files  the permitted file operations.
	 * @param grants whether an entry grants the right.
	 */
	private static void appendFilesystemSection(StringBuilder out, String header, List<FilePermission> files,
			Predicate<FilePermission> grants) {
		List<String> paths = files.stream().filter(grants).map(FilePermission::onThisPathAndAllPathsBelow)
				.map(path -> "*".equals(path) ? "/" : path).sorted().toList();
		appendSection(out, header, paths.stream().filter(path -> paths.stream().noneMatch(above -> covers(above, path)))
				.map(path -> requirePathSurvivesTheParser(header, path)));
	}

	/**
	 * Whether a path lies below another one, so that a right on that one holds for
	 * it too. Phobos refuses a policy that grants it a part of these rights again.
	 *
	 * @param above the path that may lie above.
	 * @param path  the path.
	 * @return whether a rule for the path would add nothing
	 */
	private static boolean covers(String above, String path) {
		return !above.equals(path) && ("/".equals(above) || path.startsWith(above.endsWith("/") ? above : above + "/"));
	}

	/**
	 * Appends a section with its lines, or nothing without a line. A repeated line
	 * is written once.
	 *
	 * @param out    the text to append to.
	 * @param header the section's name.
	 * @param lines  its lines.
	 */
	private static void appendSection(StringBuilder out, String header, Stream<String> lines) {
		List<String> written = lines.distinct().toList();
		if (written.isEmpty()) {
			return;
		}
		out.append('[').append(header).append("]\n");
		written.forEach(line -> out.append(line).append('\n'));
		out.append('\n');
	}

	/**
	 * The rules that allow a target for streams and for datagrams, since a policy
	 * does not tell the two apart and Phobos does.
	 *
	 * @param targets the targets.
	 * @return two rules for each
	 */
	private static Stream<String> bothTransports(Stream<String> targets) {
		return targets.flatMap(target -> Stream.of("allow " + target, "allow " + target + " udp"));
	}

	/**
	 * The computers a policy permits, sorted, as Phobos names them. Phobos knows no
	 * separate right to send or receive, so any of the three rights of version 1
	 * opens the connection, and Ares keeps the finer rule inside the JVM.
	 *
	 * @param networks the network entries of both policy versions.
	 * @return each as {@code host:port}
	 */
	private static Stream<String> targets(List<?> networks) {
		Stream<String> versionOne = JavaNetworkSystemExtractor.entriesOf(networks, NetworkPermission.class).stream()
				.filter(entry -> entry.openConnections() || entry.sendData() || entry.receiveData())
				.map(entry -> target(entry.onTheHost(), entry.onThePort()));
		Stream<String> versionTwo = JavaNetworkSystemExtractor.entriesOf(networks, NetworkConnectionPermission.class)
				.stream().map(entry -> target(entry.onTheHost(), entry.onThePort()));
		return Stream.concat(versionOne, versionTwo).sorted();
	}

	/**
	 * One computer as Phobos names it: an IPv6 address in brackets, and a star for
	 * every port, which a policy writes as 0.
	 *
	 * @param host the host.
	 * @param port the port.
	 * @return the host and the port
	 */
	private static String target(String host, int port) {
		return (host.contains(":") ? "[" + host + "]" : host) + ":" + (port == 0 ? "*" : port);
	}

	/**
	 * Returns a path, or refuses one the Phobos reader might read as another path,
	 * would refuse for a carriage return or a wildcard, or would take for a section
	 * header, since each changes what the policy means. Checking here also catches
	 * an expanded {@code ${PROJECT_ROOT}}.
	 *
	 * @param header the section written, named in the failure
	 * @param path   the path about to be written
	 * @return the path, when the reader reads it back unchanged
	 * @throws SecurityException if the reader might read something else
	 */
	private static String requirePathSurvivesTheParser(String header, String path) {
		if (path.indexOf('\r') >= 0 || !path.equals(asTheParserWouldReadIt(path))) {
			throw new SecurityException(Messages.localized("security.phobos.path.rewritten", header, path));
		}
		if (PARSER_SECTION_HEADER.matcher(path).matches()) {
			throw new SecurityException(Messages.localized("security.phobos.path.section.header", header, path));
		}
		if (path.indexOf('[') >= 0 || path.indexOf('?') >= 0) {
			throw new SecurityException(Messages.localized("security.phobos.path.wildcard", header, path));
		}
		return path;
	}

	/**
	 * Applies the rewrites the Phobos reader may perform on one configuration line,
	 * so that the caller can compare the result against what it was about to write.
	 * It may trim more than a given reader does, so a doubtful path is refused
	 * rather than let through.
	 *
	 * @param path the path as the security policy holds it
	 * @return the path with every rewrite the reader may apply
	 */
	private static String asTheParserWouldReadIt(String path) {
		String firstRecord = path.split("\n", -1)[0];
		int comment = firstRecord.indexOf('#');
		return trimParserBlanks(comment < 0 ? firstRecord : firstRecord.substring(0, comment));
	}

	/**
	 * Removes what the Phobos reader may trim off both ends of a line.
	 *
	 * @param value the line to trim
	 * @return the line without its leading and trailing blank characters
	 */
	private static String trimParserBlanks(String value) {
		int start = 0;
		int end = value.length();
		while (start < end && mayBeTrimmed(value.charAt(start))) {
			start++;
		}
		while (end > start && mayBeTrimmed(value.charAt(end - 1))) {
			end--;
		}
		return value.substring(start, end);
	}

	/**
	 * Tells whether the Phobos reader may trim a character off the end of a line.
	 * It trims what its locale calls a space and pins no locale, so under C.UTF-8
	 * it also trims Unicode spaces such as U+2003. Java's whitespace and space
	 * separators cover every one glibc 2.41 trims there, and the no-break spaces
	 * too, so a rare path is refused rather than widened.
	 *
	 * @param character the character at the end of a line
	 * @return whether the reader may remove it
	 */
	private static boolean mayBeTrimmed(char character) {
		return Character.isWhitespace(character) || Character.isSpaceChar(character);
	}

	@Nonnull
	public Supplier<List<?>> getResourceAccessSupplier() {
		return resourceAccessSupplier;
	}

	/**
	 * Appends and formats a section for resource limits to the provided
	 * StringBuilder. e.g. [limits] memory=1024 cpu=2
	 *
	 * @param out    the StringBuilder to append to, must not be null.
	 * @param header header for the section, must not be null.
	 * @param limits the map of resource limits, must not be null.
	 */
	private static void appendLimitsSection(StringBuilder out, String header, Map<String, Long> limits) {
		if (limits.isEmpty()) {
			return;
		}
		out.append('[').append(header).append("]\n");
		limits.forEach((k, v) -> out.append(k).append('=').append(serialiseLimitValue(k, v)).append('\n'));
		out.append('\n');
	}

	/**
	 * Writes one {@code [limits]} value. The policy holds the timeout in
	 * milliseconds, but Phobos reads seconds, whole or with exactly three decimals,
	 * so the timeout is written as {@code S.mmm}, for instance {@code 2.500}, and
	 * keeps every millisecond. Phobos itself refuses more than 15 digits of
	 * seconds. Every other limit is written unchanged.
	 *
	 * @param key   the limit, for instance {@code timeout}
	 * @param value the value; for {@code timeout} in milliseconds
	 * @return the text written after {@code key=}
	 */
	private static String serialiseLimitValue(String key, long value) {
		if (!"timeout".equals(key)) {
			return Long.toString(value);
		}
		return String.format(Locale.ROOT, "%d.%03d", value / 1000L, value % 1000L);
	}

	/**
	 * Generates the content for the phobos security test case.
	 * <p>
	 * Serialises this case's permission domain into the Phobos configuration format
	 * consumed by the shell sandbox.
	 * </p>
	 *
	 * @return a string representing the content of the configuration.
	 */
	@Override
	public String writePhobosTestCase() {
		List<?> permissions = resourceAccessSupplier.get();
		List<FilePermission> files = List.of();
		List<?> networks = List.of();
		List<ResourceLimitsPermission> limits = List.of();
		switch ((JavaPhobosTestCaseSupported) phobosTestCaseSupported) {
		case FILESYSTEM_INTERACTION -> files = permissions.stream().map(FilePermission.class::cast).toList();
		case NETWORK_CONNECTION -> networks = permissions;
		case TIMEOUT -> limits = permissions.stream().map(ResourceLimitsPermission.class::cast).toList();
		default -> throw new SecurityException(
				Messages.localized("security.phobos.testcase.unsupported", phobosTestCaseSupported));
		}
		return writePhobosConfiguration(files, networks, limits);
	}

	public static class Builder {

		private JavaPhobosTestCaseSupported javaPhobosTestCaseSupported;
		private Supplier<List<?>> resourceAccessSupplier;

		/**
		 * Sets which kind of Phobos test case to build.
		 *
		 * @param javaPhobosTestCaseSupported the kind of test case, never {@code null}
		 * @return this builder
		 */
		public JavaPhobosTestCase.Builder javaPhobosTestCaseSupported(
				@Nonnull JavaPhobosTestCaseSupported javaPhobosTestCaseSupported) {
			if (javaPhobosTestCaseSupported == null) {
				throw new SecurityException(Messages.localized("security.common.not.null",
						"javaPhobosTestCaseSupported", "JavaPhobosTestCase.Builder"));
			}
			this.javaPhobosTestCaseSupported = javaPhobosTestCaseSupported;
			return this;
		}

		/**
		 * Sets where the permitted resource accesses come from.
		 *
		 * @param resourceAccessSupplier the source of permitted accesses, never
		 *                               {@code null}
		 * @return this builder
		 */
		public JavaPhobosTestCase.Builder resourceAccessSupplier(Supplier<List<?>> resourceAccessSupplier) {
			if (resourceAccessSupplier == null) {
				throw new SecurityException(Messages.localized("security.common.not.null", "resourceAccessSupplier",
						"JavaPhobosTestCase.Builder"));
			}
			this.resourceAccessSupplier = resourceAccessSupplier;
			return this;
		}

		/**
		 * Builds the Phobos test case once both settings are given.
		 *
		 * @return the test case
		 */
		public JavaPhobosTestCase build() {
			if (javaPhobosTestCaseSupported == null) {
				throw new SecurityException(Messages.localized("security.common.not.null",
						"javaPhobosTestCaseSupported", "JavaPhobosTestCase.Builder"));
			}
			if (resourceAccessSupplier == null) {
				throw new SecurityException(Messages.localized("security.common.not.null", "resourceAccessSupplier",
						"JavaPhobosTestCase.Builder"));
			}
			return new JavaPhobosTestCase(javaPhobosTestCaseSupported, resourceAccessSupplier);
		}
	}
}
