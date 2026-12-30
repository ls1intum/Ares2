package de.tum.cit.ase.ares.api.internal;

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.lang.reflect.Method;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;

import de.tum.cit.ase.ares.api.AresConstants;
import de.tum.cit.ase.ares.api.policy.PolicyValueValidator;
import de.tum.cit.ase.ares.api.policy.policySubComponents.JavaNameRules;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityViolationFeedbackLevel;

/**
 * Renders an action Ares blocked at the feedback level the policy chooses:
 * {@code HIGH} keeps the message, {@code MEDIUM} and {@code LOW} shorten it,
 * and {@code DEBUG} adds the policy entry that would allow it. Only the
 * violation classes of Ares's own checks are recognised, loaded by Ares or, for
 * the instrumentation copy, by the boot loader.
 */
@API(status = Status.INTERNAL)
public final class SecurityViolationFeedback {

	/** The violation classes, one per checking package. */
	private static final Set<String> VIOLATION_CLASSES = Set.of(
			"de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.AresSecurityViolation",
			"de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.AresSecurityViolation",
			"de.tum.cit.ase.ares.api.architecture.java.AresSecurityViolation");

	/** The kind of a blocked action known only from a text the JVM quotes it in. */
	private static final String QUOTED = "quoted";

	/** The opening of the message of a blocked action, in English or in German. */
	private static final Pattern STUDENT_CODE_OPENING = Pattern
			.compile("Ares (Security Error [(]Reason|Sicherheitsfehler [(]Grund): Student-Code;");

	/** The permission flags of a file entry, in the order the manual lists them. */
	private static final List<String> FILE_FLAGS = List.of("readAllFiles", "overwriteAllFiles", "createAllFiles",
			"executeAllFiles", "deleteAllFiles");

	/**
	 * The permission flags of a network entry, in the order the manual lists them.
	 */
	private static final List<String> NETWORK_FLAGS = List.of("openConnections", "sendData", "receiveData");

	/**
	 * The target the file checks name for the store behind {@code java.util.prefs},
	 * which is not a path an entry could name.
	 */
	private static final String PREFERENCES_BACKING_STORE = "<java.util.prefs backing store>";

	/**
	 * A blocked action as the JVM quotes it, alone or as the cause that others
	 * name.
	 */
	private static final Pattern QUOTED_VIOLATION = Pattern.compile("Exception (?:[^\\s:]+: )*(?:"
			+ VIOLATION_CLASSES.stream().map(Pattern::quote).collect(Collectors.joining("|")) + "): ");

	/** The highest port a network entry may name. */
	private static final int MAXIMUM_PORT = 65_535;

	/** The kind Ares's checks give the code's own end of a connection. */
	private static final String LISTENER = "network.listener";

	/**
	 * Where a policy comes from and how its entries are written.
	 *
	 * @param file    the name of the policy file, if known.
	 * @param version the version of the policy format it declares.
	 */
	record PolicySource(Optional<String> file, int version) {

		/** Whether network rules name computers to connect to and ports to wait on. */
		private boolean hasListenerRules() {
			return version >= AresConstants.NETWORK_LISTENER_POLICY_VERSION;
		}
	}

	/** Not instantiable. */
	private SecurityViolationFeedback() {
	}

	/**
	 * Returns the blocked action a throwable reports, if it is a violation of
	 * Ares's own checks.
	 *
	 * @param throwable the failure.
	 * @return the violation; empty for any other throwable.
	 */
	public static Optional<Violation> violationOf(Throwable throwable) {
		Class<?> type = throwable.getClass();
		ClassLoader loader = type.getClassLoader();
		if (!VIOLATION_CLASSES.contains(type.getName())
				|| loader != null && loader != SecurityViolationFeedback.class.getClassLoader()) {
			return Optional.empty();
		}
		try {
			return Optional.of(new Violation(call(throwable, "kind"), call(throwable, "action"),
					call(throwable, "target"), String.valueOf(throwable.getMessage())));
		} catch (ReflectiveOperationException unreadable) {
			return Optional.empty();
		}
	}

	/**
	 * Returns the blocked action the JVM quotes when a class whose initialiser
	 * failed is used again. The first failure is then only kept as text of the form
	 * {@code Exception Type: message [in thread "name"]}, so the quote is known by
	 * a violation class before its message or by the opening of Ares's messages.
	 * The kind of action is not known.
	 *
	 * @param throwable the failure.
	 * @return the quoted violation; empty for any other throwable.
	 */
	static Optional<Violation> quotedViolationOf(Throwable throwable) {
		String text = throwable.getClass() == ExceptionInInitializerError.class ? throwable.getMessage() : null;
		if (text == null || !text.startsWith("Exception ") || !text.endsWith("\"]")) {
			return Optional.empty();
		}
		return QUOTED_VIOLATION.matcher(text).lookingAt() || STUDENT_CODE_OPENING.matcher(text).find()
				? Optional.of(new Violation(QUOTED, QUOTED, QUOTED, text))
				: Optional.empty();
	}

	/**
	 * Renders a violation at a level, for a policy built in code or whose file name
	 * is not known.
	 *
	 * @param violation the violation.
	 * @param level     the level.
	 * @return the text the student sees.
	 */
	public static String render(Violation violation, SecurityViolationFeedbackLevel level) {
		return render(violation, level, Optional.empty());
	}

	/**
	 * Renders a violation at a level, with hints for policy version 1.
	 *
	 * @param violation  the violation.
	 * @param level      the level.
	 * @param policyFile the name of the policy file, if known.
	 * @return the text the student sees.
	 */
	public static String render(Violation violation, SecurityViolationFeedbackLevel level,
			Optional<String> policyFile) {
		return render(violation, level, new PolicySource(policyFile, AresConstants.MINIMUM_POLICY_VERSION));
	}

	/**
	 * Renders a violation at a level: {@code HIGH} keeps the message,
	 * {@code MEDIUM} names only the kind of action, {@code LOW} only that a policy
	 * was violated, and {@code DEBUG} adds the policy entry that would allow it.
	 *
	 * @param violation the violation.
	 * @param level     the level.
	 * @param policy    where the policy comes from.
	 * @return the text the student sees.
	 */
	static String render(Violation violation, SecurityViolationFeedbackLevel level, PolicySource policy) {
		return switch (level) {
		case HIGH -> violation.message();
		case MEDIUM -> phraseOf(violation).map(phrase -> localized("reporting.security.violation.medium", phrase))
				.orElseGet(() -> localized("reporting.security.violation.low"));
		case LOW -> localized("reporting.security.violation.low");
		case DEBUG -> isAllowable(violation) ? violation.message() + System.lineSeparator() + hintOf(violation, policy)
				: violation.message();
		};
	}

	/**
	 * Whether a policy entry could allow the action. An argument Ares refused to
	 * inspect, a student type it cannot read without running student code, cannot
	 * be allowed. Neither can a change to a policy file of the test run, a fixed
	 * architecture rule such as reflection, which no resource entry switches off,
	 * an import of test code, or an action known only from a quote. None gets a
	 * hint.
	 *
	 * @param violation the violation.
	 * @return true when a hint can name an entry
	 */
	static boolean isAllowable(Violation violation) {
		return !Set.of(UNINSPECTABLE, PROTECTED, QUOTED).contains(violation.kind())
				&& !TEST_CODE_IMPORT.equals(violation.action()) && !isFixedProhibition(violation);
	}

	/**
	 * Whether an architecture finding comes from a rule no policy entry relaxes,
	 * such as reflection, serialisation or ending the JVM.
	 *
	 * @param violation the violation.
	 * @return true for a fixed rule
	 */
	private static boolean isFixedProhibition(Violation violation) {
		return "architecture".equals(violation.kind()) && "other".equals(kindOf(violation));
	}

	/** The kind Ares's checks give an argument they refused to inspect. */
	private static final String UNINSPECTABLE = "uninspectable";

	/** The action of an import finding that concerns test code only. */
	private static final String TEST_CODE_IMPORT = "import.test.code";

	/** Separates the classes an import finding names as its target. */
	private static final String CLASS_SEPARATOR = ", ";

	/**
	 * The kind Ares's file checks give a change to a policy file of the test run,
	 * which no entry can allow.
	 */
	private static final String PROTECTED = "protected";

	/**
	 * The target an import finding names when the analysis could not tell the
	 * class.
	 */
	private static final String UNKNOWN_PACKAGE = "unknown package";

	/**
	 * Returns the DEBUG hint: the permission, its target, the policy and the entry
	 * to paste, or only the category when no single entry allows the action. For a
	 * thread whose entry has no number left, it says to raise that number.
	 *
	 * @param violation the violation.
	 * @param source    where the policy comes from.
	 * @return the hint.
	 */
	private static String hintOf(Violation violation, PolicySource source) {
		String policy = source.file().map(name -> localized("reporting.security.violation.policy.named", name))
				.orElseGet(() -> localized("reporting.security.violation.policy.unnamed"));
		if ("thread".equals(violation.kind())
				&& violation.message().contains(localized("security.advice.denial.reason.limit.used.up.thread"))) {
			return localized("reporting.security.violation.hint.limit", categoryOf(violation), policy);
		}
		if (source.hasListenerRules() && "network".equals(kindOf(violation))) {
			return versionTwoNetworkHintOf(violation, policy);
		}
		Optional<String> entry = entryOf(violation);
		Optional<String> permission = permissionOf(violation);
		if (entry.isEmpty() || permission.isEmpty()) {
			return localized("reporting.security.violation.hint.category", categoryOf(violation), policy);
		}
		return localized("reporting.security.violation.hint", permission.get(), violation.target(), policy)
				+ System.lineSeparator() + entry.get() + subdomainNoteOf(violation);
	}

	/**
	 * Returns the DEBUG hint for a network access under policy version 2: the
	 * computer to connect to or the port to wait on. A client that is not served
	 * gets only the category, as the violation does not name its address.
	 *
	 * @param violation the violation.
	 * @param policy    what to call the policy.
	 * @return the hint.
	 */
	private static String versionTwoNetworkHintOf(Violation violation, String policy) {
		boolean isListener = LISTENER.equals(violation.kind());
		String category = isListener ? "regardingNetworkListeners" : categoryOf(violation);
		Optional<String> entry = isListener ? listenerEntryOf(violation) : connectionEntryOf(violation.target());
		if (entry.isEmpty() || holdsAWildcard(violation)) {
			return localized("reporting.security.violation.hint.category", category, policy);
		}
		String permission = isListener ? localized("reporting.security.violation.permission.listen")
				: localized("reporting.security.violation.permission.connect");
		String host = violation.target().substring(0, violation.target().lastIndexOf(':'));
		boolean coversSubdomains = !isListener && (host.indexOf('.') >= 0 || "localhost".equalsIgnoreCase(host));
		return localized("reporting.security.violation.hint", permission, violation.target(), policy)
				+ System.lineSeparator() + entry.get() + (coversSubdomains ? subdomainNoteOf(violation) : "");
	}

	/**
	 * Builds the version 2 entry for a port to wait on.
	 *
	 * @param violation the violation, whose target is the code's own end.
	 * @return the entry; empty when the target names no port, or when only a client
	 *         was refused.
	 */
	private static Optional<String> listenerEntryOf(Violation violation) {
		String target = violation.target();
		int port = portOf(target.substring(target.lastIndexOf(':') + 1));
		if (target.lastIndexOf(':') <= 0 || port < 0 || port > MAXIMUM_PORT
				|| violation.message().contains(localized("security.advice.denial.reason.client.not.allowed"))) {
			return Optional.empty();
		}
		return Optional.of("- listenOnThePort: " + port);
	}

	/**
	 * Builds the version 2 entry for a computer to connect to.
	 *
	 * @param target the {@code host:port} target.
	 * @return the entry; empty when none can name the target.
	 */
	private static Optional<String> connectionEntryOf(String target) {
		return networkEntryOf(target, NETWORK_FLAGS.get(0))
				.map(entry -> entry.lines().limit(2).collect(Collectors.joining(System.lineSeparator())));
	}

	/**
	 * Returns the note that a network entry for a host name also allows the same
	 * action on every host ending in a dot and that name, as the network checks
	 * match it; nothing for any other entry or for a host without a letter.
	 *
	 * @param violation the violation.
	 * @return the note on its own line, or the empty string.
	 */
	private static String subdomainNoteOf(Violation violation) {
		String target = violation.target();
		String host = target.substring(0, Math.max(target.lastIndexOf(':'), 0));
		if (!"network".equals(kindOf(violation)) || host.chars().noneMatch(Character::isLetter)) {
			return "";
		}
		return System.lineSeparator() + localized("reporting.security.violation.hint.subdomains", host);
	}

	/**
	 * Returns the kind of resource an action reached for. An architecture finding
	 * carries its rule key, such as {@code file.system.access}, or {@code import};
	 * a change to a policy file is a file action.
	 *
	 * @param violation the violation.
	 * @return file, network, command, thread, import or other.
	 */
	static String kindOf(Violation violation) {
		if (PROTECTED.equals(violation.kind())) {
			return "file";
		}
		if (LISTENER.equals(violation.kind())) {
			return "network";
		}
		return "architecture".equals(violation.kind()) ? kindFromAction(violation.action()) : violation.kind();
	}

	/**
	 * Returns the policy category that would allow the action.
	 *
	 * @param violation the violation.
	 * @return the category's key.
	 */
	static String categoryOf(Violation violation) {
		return switch (kindOf(violation)) {
		case "file" -> "regardingFileSystemInteractions";
		case "network" -> "regardingNetworkConnections";
		case "command" -> "regardingCommandExecutions";
		case "thread" -> "regardingThreadCreations";
		case "import" -> "regardingPackageImports";
		default -> "theFollowingResourceAccessesArePermitted";
		};
	}

	/**
	 * Returns the action in the words of the policy, such as {@code read} or
	 * {@code open}, or nothing when no policy flag names it.
	 *
	 * @param violation the violation.
	 * @return the operation.
	 */
	private static Optional<String> operationOf(Violation violation) {
		String action = violation.action().toLowerCase(java.util.Locale.ROOT);
		return switch (violation.kind()) {
		case "file", PROTECTED -> Optional.of(fileOperationOf(action));
		case "network", LISTENER -> switch (action) {
			case "connect" -> Optional.of("open");
			case "send", "receive" -> Optional.of(action);
			default -> Optional.empty();
			};
		case "command" -> "execute".equals(action) ? Optional.of("execute") : Optional.empty();
		case "thread" -> "create".equals(action) ? Optional.of("create") : Optional.empty();
		case "architecture" -> isKnownImport(violation) ? Optional.of("import") : Optional.empty();
		default -> Optional.empty();
		};
	}

	/**
	 * Whether an architecture finding is a forbidden import whose class is known.
	 *
	 * @param violation the violation.
	 * @return true for an import with a class.
	 */
	private static boolean isKnownImport(Violation violation) {
		return "import".equals(kindOf(violation)) && !UNKNOWN_PACKAGE.equals(violation.target());
	}

	/**
	 * Returns the MEDIUM phrase for the action, such as "read a File", or nothing
	 * for an architecture finding, whose action at run time is not known.
	 *
	 * @param violation the violation.
	 * @return the localised phrase.
	 */
	static Optional<String> phraseOf(Violation violation) {
		if ("architecture".equals(violation.kind())) {
			return Optional.empty();
		}
		return operationOf(violation)
				.flatMap(operation -> Optional.ofNullable(phraseKeyOf(kindOf(violation), operation)))
				.map(key -> localized(key));
	}

	/**
	 * Returns the message key of a phrase.
	 *
	 * @param kind      the resource kind.
	 * @param operation the operation.
	 * @return the key; null when there is none.
	 */
	private static String phraseKeyOf(String kind, String operation) {
		return switch (kind + "." + operation) {
		case "file.read" -> "reporting.security.violation.phrase.file.read";
		case "file.overwrite" -> "reporting.security.violation.phrase.file.overwrite";
		case "file.create" -> "reporting.security.violation.phrase.file.create";
		case "file.execute" -> "reporting.security.violation.phrase.file.execute";
		case "file.delete" -> "reporting.security.violation.phrase.file.delete";
		case "network.open" -> "reporting.security.violation.phrase.network.open";
		case "network.send" -> "reporting.security.violation.phrase.network.send";
		case "network.receive" -> "reporting.security.violation.phrase.network.receive";
		case "command.execute" -> "reporting.security.violation.phrase.command.execute";
		case "thread.create" -> "reporting.security.violation.phrase.thread.create";
		case "import.import" -> "reporting.security.violation.phrase.import.import";
		default -> null;
		};
	}

	/**
	 * Returns the localised name of the permission the DEBUG hint grants.
	 *
	 * @param violation the violation.
	 * @return the permission; empty when no entry allows the action.
	 */
	private static Optional<String> permissionOf(Violation violation) {
		return operationOf(violation).map(operation -> switch (operation) {
		case "read" -> localized("reporting.security.violation.permission.read");
		case "overwrite" -> localized("reporting.security.violation.permission.overwrite");
		case "create" -> localized("reporting.security.violation.permission.create");
		case "execute" -> localized("reporting.security.violation.permission.execute");
		case "delete" -> localized("reporting.security.violation.permission.delete");
		case "open" -> localized("reporting.security.violation.permission.open");
		case "send" -> localized("reporting.security.violation.permission.send");
		case "receive" -> localized("reporting.security.violation.permission.receive");
		default -> localized("reporting.security.violation.permission.import");
		});
	}

	/**
	 * Returns the block-style policy entry that allows the action, every other flag
	 * of the category off; a forbidden import gets one entry per class. It returns
	 * nothing when no entry fits: a target that is the wildcard {@code *}, which
	 * the policy reads as "any", a target the policy reader would refuse or
	 * rewrite, a command with arguments, or a thread, whose denial may be an
	 * exhausted quota.
	 *
	 * @param violation the violation.
	 * @return the entry, as YAML.
	 */
	static Optional<String> entryOf(Violation violation) {
		Optional<String> operation = operationOf(violation);
		if (operation.isEmpty() || holdsAWildcard(violation) || !isExpressible(violation)) {
			return Optional.empty();
		}
		return switch (kindOf(violation)) {
		case "file" -> Optional.of(flagEntry("onThisPathAndAllPathsBelow: " + yamlString(violation.target()),
				FILE_FLAGS, fileFlagOf(operation.get())));
		case "network" -> networkEntryOf(violation.target(),
				NETWORK_FLAGS.get(List.of("open", "send", "receive").indexOf(operation.get())));
		case "command" -> Optional.of(commandEntryOf(violation.target()));
		case "import" -> Optional.of(Stream.of(violation.target().split(CLASS_SEPARATOR))
				.map(name -> "- importTheFollowingPackage: " + yamlString(name))
				.collect(Collectors.joining(System.lineSeparator())));
		default -> Optional.empty();
		};
	}

	/**
	 * Whether the policy reader would accept the target as written: a file path or
	 * command its rules allow, holding no {@code ${}, which the reader rewrites,
	 * and a command without arguments. The store behind {@code java.util.prefs} is
	 * no path. Network targets are checked where their entry is built. @param
	 * violation the violation. @return true when an entry can name the target
	 */
	private static boolean isExpressible(Violation violation) {
		String target = violation.target();
		return switch (kindOf(violation)) {
		case "file" -> !target.contains("${") && !PREFERENCES_BACKING_STORE.equals(target) && isPath(target)
				&& acceptedSafely(target, PolicyValueValidator.FILE_PATH_PATTERN);
		case "command" -> !target.contains("${") && !target.contains(" ")
				&& acceptedSafely(target, PolicyValueValidator.COMMAND_PATTERN);
		case "import" -> Stream.of(target.split(CLASS_SEPARATOR))
				.allMatch(name -> acceptedSafely(name, JavaNameRules.INSTANCE::matchesPackageImport));
		default -> true;
		};
	}

	/**
	 * Whether a name is a path an entry can hold. Only the entry for every path
	 * covers a name Java cannot turn into a path, or a {@code file:} address Ares
	 * could not read.
	 *
	 * @param name the name.
	 * @return true for a path
	 */
	private static boolean isPath(String name) {
		try {
			Path.of(name);
			return !name.regionMatches(true, 0, "file:", 0, "file:".length());
		} catch (InvalidPathException unreadable) {
			return false;
		}
	}

	/**
	 * Whether the policy reader's pattern accepts the value. The file pattern
	 * checks a path one step per character, so a very long path can run out of
	 * stack; that counts as not accepted, and the hint falls back to the category
	 * instead of replacing the report. @param value the value. @param pattern the
	 * reader's pattern. @return true when the pattern accepts the value
	 */
	private static boolean acceptedSafely(String value, Pattern pattern) {
		return acceptedSafely(value, text -> PolicyValueValidator.matches(text, pattern));
	}

	/**
	 * {@link #acceptedSafely(String, Pattern)} for a rule of the policy reader that
	 * is not a single pattern.
	 *
	 * @param value the value.
	 * @param rule  the reader's rule.
	 * @return true when the rule accepts the value
	 */
	private static boolean acceptedSafely(String value, Predicate<String> rule) {
		try {
			return rule.test(value);
		} catch (StackOverflowError tooDeep) {
			return false;
		}
	}

	/**
	 * Builds an entry whose first line names the resource and whose flags are all
	 * off except the granted one.
	 *
	 * @param first   the first key and value.
	 * @param flags   the category's flags, in the manual's order.
	 * @param granted the flag to set.
	 * @return the entry, as YAML.
	 */
	private static String flagEntry(String first, List<String> flags, String granted) {
		StringBuilder entry = new StringBuilder("- ").append(first);
		for (String flag : flags) {
			entry.append(System.lineSeparator()).append("  ").append(flag).append(": ").append(flag.equals(granted));
		}
		return entry.toString();
	}

	/**
	 * Builds a network entry from a {@code host:port} target.
	 *
	 * @param target  the target.
	 * @param granted the flag to set.
	 * @return the entry; empty when the target names no port, port zero, which a
	 *         policy reads as every port, a port above 65535 or a host the policy
	 *         reader refuses.
	 */
	private static Optional<String> networkEntryOf(String target, String granted) {
		int colon = target.lastIndexOf(':');
		String host = colon < 0 ? "" : target.substring(0, colon);
		int port = portOf(target.substring(colon + 1));
		if (colon <= 0 || port <= 0 || port > MAXIMUM_PORT
				|| !acceptedSafely(host, PolicyValueValidator.HOST_PATTERN)) {
			return Optional.empty();
		}
		return Optional.of(flagEntry("onTheHost: " + yamlString(host) + System.lineSeparator() + "  onThePort: " + port,
				NETWORK_FLAGS, granted));
	}

	/**
	 * Reads a port written in decimal digits, so leading zeros never reach the
	 * entry, where YAML could read them as an octal number.
	 *
	 * @param text the port text.
	 * @return the port; -1 when the text is empty, not digits or too long.
	 */
	private static int portOf(String text) {
		if (text.isEmpty() || text.length() > 9 || !text.chars().allMatch(digit -> digit >= '0' && digit <= '9')) {
			return -1;
		}
		return Integer.parseInt(text);
	}

	/**
	 * Whether the value an entry would write is the policy's wildcard {@code *},
	 * which an entry cannot write as a literal: the whole path or package, the host
	 * or the port of a network target, or one word of a command. A path that only
	 * contains a {@code *} is an ordinary path.
	 *
	 * @param violation the violation.
	 * @return true when an entry would grant more than the action
	 */
	private static boolean holdsAWildcard(Violation violation) {
		String target = violation.target();
		return switch (kindOf(violation)) {
		case "network" -> {
			int colon = target.lastIndexOf(':');
			yield colon < 0 ? "*".equals(target)
					: "*".equals(target.substring(0, colon)) || "*".equals(target.substring(colon + 1));
		}
		case "command" -> List.of(target.split(" ", -1)).contains("*");
		default -> "*".equals(target);
		};
	}

	/**
	 * Builds the entry for a command run without arguments.
	 *
	 * @param target the command.
	 * @return the entry, as YAML.
	 */
	private static String commandEntryOf(String target) {
		return "- executeTheCommand: " + yamlString(target) + System.lineSeparator() + "  withTheseArguments: []";
	}

	/**
	 * Quotes a value as a double-quoted YAML scalar, escaping backslashes, quotes
	 * and control characters, so a Windows path reads back unchanged.
	 *
	 * @param value the value.
	 * @return the quoted value.
	 */
	static String yamlString(String value) {
		StringBuilder quoted = new StringBuilder("\"");
		value.codePoints().forEach(c -> quoted.append(yamlEscape(c)));
		return quoted.append('"').toString();
	}

	/**
	 * Escapes one code point for a double-quoted YAML scalar.
	 *
	 * @param c the code point.
	 * @return the code point, escaped where YAML requires it.
	 */
	private static String yamlEscape(int c) {
		if (c == '\\' || c == '"') {
			return "\\" + (char) c;
		}
		return c < 0x20 || c == 0x7f ? String.format(java.util.Locale.ROOT, "\\x%02x", c) : Character.toString(c);
	}

	/**
	 * Maps a file action to its operation, as the file flags name it.
	 *
	 * @param action the action, in lower case.
	 * @return read, overwrite, create, execute or delete.
	 */
	private static String fileOperationOf(String action) {
		if (action.contains("delete")) {
			return "delete";
		}
		if (action.contains("execute")) {
			return "execute";
		}
		if (action.contains("create")) {
			return "create";
		}
		if (action.contains("write") || action.contains("overwrite")) {
			return "overwrite";
		}
		return "read";
	}

	/**
	 * Maps a file operation to the flag allowing it.
	 *
	 * @param operation the operation.
	 * @return the flag's key.
	 */
	private static String fileFlagOf(String operation) {
		return switch (operation) {
		case "delete" -> "deleteAllFiles";
		case "execute" -> "executeAllFiles";
		case "create" -> "createAllFiles";
		case "overwrite" -> "overwriteAllFiles";
		default -> "readAllFiles";
		};
	}

	/**
	 * Returns the resource kind of an architecture finding from the rule key it
	 * carries, which no language changes. Any other rule is "other".
	 *
	 * @param action the rule key, or {@code import} for a forbidden import.
	 * @return file, network, command, thread, import or other.
	 */
	private static String kindFromAction(String action) {
		return switch (action) {
		case "file.system.access" -> "file";
		case "network.access" -> "network";
		case "execute.command" -> "command";
		case "manipulate.threads" -> "thread";
		case "package.import", "import", TEST_CODE_IMPORT -> "import";
		default -> "other";
		};
	}

	/**
	 * Calls a public no-argument getter, the same on every copy of the class.
	 *
	 * @param target the violation.
	 * @param getter the getter's name.
	 * @return the value as text.
	 * @throws ReflectiveOperationException when the getter cannot be called.
	 */
	private static String call(Throwable target, String getter) throws ReflectiveOperationException {
		Method method = target.getClass().getMethod(getter);
		return String.valueOf(method.invoke(target));
	}

	/**
	 * A blocked action, read from its violation.
	 *
	 * @param kind    file, network, command, thread, architecture, uninspectable or
	 *                protected.
	 * @param action  what was attempted; for an architecture finding, its rule key.
	 * @param target  what the action targeted.
	 * @param message the full message.
	 */
	public record Violation(String kind, String action, String target, String message) {
	}
}
