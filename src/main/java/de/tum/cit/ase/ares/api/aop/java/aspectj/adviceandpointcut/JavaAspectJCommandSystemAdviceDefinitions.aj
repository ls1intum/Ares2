package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

//<editor-fold desc="imports">
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;
import javax.annotation.Nonnull;

import org.aspectj.lang.JoinPoint;
//</editor-fold>

/**
 * Aspect for Java AspectJ command system security advice.
 * <p>
 * Description: Provides advice that enforces command system security policies at
 * runtime by checking command system interactions (create) against allowed
 * classes and command counts, call stack criteria, and variable criteria. Uses
 * reflection to interact with test case settings and localisation utilities.
 * Designed to prevent unauthorised command system operations during Java
 * application execution, especially in test and instrumentation scenarios.
 * <p>
 * Design Rationale: Centralizes command system security checks for Java AspectJ
 * advice, ensuring consistent enforcement of security policies. It is the
 * AspectJ counterpart of {@code JavaInstrumentationAdviceCommandSystemToolbox}.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @version 2.0.0
 */
@SuppressWarnings("AopLanguageInspection")
public aspect JavaAspectJCommandSystemAdviceDefinitions extends JavaAspectJAbstractAdviceDefinitions {

	// <editor-fold desc="Constants">

	/**
	 * Gives the place of a named field among the declared fields sorted by name,
	 * the order the advice reads them in. Looking the place up by name avoids
	 * fixed numbers that shift across JDK versions. A missing field is refused
	 * rather than read as place 0, which would check the wrong field.
	 */
	private static int findFieldIndex(Class<?> clazz, String fieldName) {
		Field[] fields = declaredFieldsInNameOrder(clazz);
		for (int i = 0; i < fields.length; i++) {
			if (fieldName.equals(fields[i].getName())) {
				return i;
			}
		}
		throw new SecurityException(localize("security.instrumentation.field.not.found", fieldName, clazz.getName()));
	}

	/**
	 * Map of methods with attribute index exceptions for command system ignore
	 * logic.
	 * <p>
	 * Description: Specifies for certain methods which attribute index should be
	 * exempted from ignore rules during command system checks.
	 */
	@Nonnull
	private static final Map<String, IgnoreValues> COMMAND_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT = Map.ofEntries(Map.entry(
			"java.lang.ProcessBuilder.start", IgnoreValues.allExcept(findFieldIndex(ProcessBuilder.class, "command"))));

	/**
	 * Map of methods with parameter index exceptions for command system ignore
	 * logic.
	 * <p>
	 * Description: Specifies for certain methods which parameter index should be
	 * exempted from ignore rules during command system checks.
	 */
	@Nonnull
	private static final Map<String, IgnoreValues> COMMAND_SYSTEM_IGNORE_PARAMETERS_EXCEPT = Map
			.ofEntries(Map.entry("java.lang.Runtime.exec", IgnoreValues.allExcept(0)));
	// </editor-fold>

	// <editor-fold desc="Command system methods">

	// <editor-fold desc="Variable criteria methods">

	// <editor-fold desc="Forbidden handling">

	/**
	 * Checks if a command target is outside of the allowed commands whitelist.
	 * <p>
	 * Description: Returns {@code true} if the allowed lists are null/empty, or if
	 * no entry in the parallel allowlists matches both the command name and the
	 * arguments of the target. Command matching is delegated to
	 * {@link #commandMatches} and argument matching to {@link #argumentsMatch}.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param actual           the resolved command target to evaluate
	 * @param allowedCommands  parallel array of allowed command names
	 * @param allowedArguments parallel array of allowed argument patterns
	 * @return {@code true} if the command is forbidden; {@code false} if it is
	 *         explicitly allowed
	 */
	private static boolean checkIfCommandIsForbidden(@Nullable CommandTarget actual, @Nullable String[] allowedCommands,
			@Nullable String[][] allowedArguments) {
		if (actual == null) {
			return false;
		}
		if (allowedCommands == null || allowedCommands.length == 0 || allowedArguments == null
				|| allowedArguments.length == 0) {
			return true;
		}
		for (int i = 0; i < allowedCommands.length; i++) {
			String allowedCommand = allowedCommands[i];
			String[] allowedArgument = allowedArguments[i];
			if (commandMatches(actual.command(), allowedCommand)
					&& argumentsMatch(allowedArgument, actual.arguments())
					&& (actual.folder() == null || allowsAnyArguments(allowedArgument))) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Checks whether an actual command name matches an allowed command name.
	 * <p>
	 * Description: Returns {@code false} if either value is null. Otherwise
	 * performs an exact string equality check, except that {@code *} permits every
	 * command.
	 *
	 * @param actualCommand  the command name from the intercepted call; may be null
	 * @param allowedCommand the command name from the security policy; may be null
	 * @return {@code true} if the actual command matches the allowed command
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	private static boolean commandMatches(@Nullable String actualCommand, @Nullable String allowedCommand) {
		if (actualCommand == null || allowedCommand == null) {
			return false;
		}
		return "*".equals(allowedCommand) || allowedCommand.equals(actualCommand);
	}

	/**
	 * Checks whether the arguments of a command are the ones the policy allows.
	 * Each must be the allowed text, or the absolute form of a relative path the
	 * policy names. A sole {@code *} permits every argument list; otherwise
	 * {@code *} permits any one argument at its declared position.
	 *
	 * @param allowedArguments the allowed arguments from policy
	 * @param actualArguments  the actual arguments from the command
	 * @return true if arguments match, false otherwise
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	private static boolean argumentsMatch(@Nullable String[] allowedArguments, @Nullable String[] actualArguments) {
		if (allowsAnyArguments(allowedArguments)) {
			return true;
		}
		if (allowedArguments == null && actualArguments == null) {
			return true;
		}
		if (allowedArguments == null || actualArguments == null) {
			return false;
		}
		if (allowedArguments.length != actualArguments.length) {
			return false;
		}
		for (int i = 0; i < allowedArguments.length; i++) {
			@Nonnull
			String allowed = allowedArguments[i];
			@Nonnull
			String actual = actualArguments[i];
			if ("*".equals(allowed)) {
				continue;
			}
			// Exact match
			if (allowed.equals(actual)) {
				continue;
			}
			if (isAbsoluteFormOf(allowed, actual)) {
				continue;
			}
			// No match
			return false;
		}
		return true;
	}

	/**
	 * Tells whether an entry allows every argument list, with a sole {@code *}.
	 *
	 * @param allowedArguments the arguments of the entry, or {@code null}
	 * @return whether it does
	 */
	private static boolean allowsAnyArguments(@Nullable String[] allowedArguments) {
		return allowedArguments != null && allowedArguments.length == 1 && "*".equals(allowedArguments[0]);
	}

	/**
	 * Checks whether an argument is the absolute form of a relative path the policy
	 * allows, in the folder the JVM was started in. The JDK fixes that folder at
	 * start-up, so later changes to {@code user.dir} do not move it. The texts are
	 * compared as they are, since {@code ..} behind a link leads elsewhere.
	 *
	 * @param allowed the argument from the policy
	 * @param actual  the argument the command is given
	 * @return whether the argument is that absolute path
	 */
	private static boolean isAbsoluteFormOf(@Nonnull String allowed, @Nonnull String actual) {
		if (allowed.isEmpty()) {
			return false;
		}
		try {
			Path allowedPath = Path.of(allowed);
			return !allowedPath.isAbsolute() && actual.equals(allowedPath.toAbsolutePath().toString());
		} catch (InvalidPathException notAPath) {
			return false;
		}
	}
	// </editor-fold>

	// <editor-fold desc="Conversion handling">

	/**
	 * Converts a variable value to a command string array.
	 * <p>
	 * Description: Converts various input types to a command array representation.
	 * For String inputs, splits the string as Runtime.exec(String) does.
	 *
	 * @param variableValue the value of the variable to convert
	 * @return the command string array representation of the variable value
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Nullable
	private static CommandTarget variableToCommand(@Nullable Object variableValue) {
		String[] parts = null;
		if (variableValue == null) {
			return null;
		} else if (variableValue instanceof CommandTarget target) {
			return target;
		} else if (variableValue instanceof String[] && ((String[]) variableValue).length != 0) {
			parts = (String[]) variableValue;
		} else if (variableValue instanceof List<?>) {
			requireTrustedRuntimeType(variableValue);
			if (!((List<?>) variableValue).stream().allMatch(o -> o instanceof String)) {
				return null;
			}
			@SuppressWarnings("unchecked")
			List<String> stringList = (List<String>) variableValue;
			parts = stringList.toArray(new String[0]);
		} else if (variableValue instanceof String) {
			parts = parseCommandString((String) variableValue);
		}
		if (parts == null || parts.length == 0) {
			return null;
		}
		String command = parts[0];
		String[] arguments = parts.length > 1 ? Arrays.copyOfRange(parts, 1, parts.length) : new String[0];
		return new CommandTarget(command, arguments);
	}

	/**
	 * Splits a command string into its arguments exactly as Runtime.exec(String)
	 * does.
	 * <p>
	 * Description: The JDK splits that string at whitespace with a
	 * StringTokenizer and gives quotes and backslashes no meaning, so a check
	 * reads the same arguments the process is started with. A backslash, the
	 * path separator on Windows, stays part of its argument.
	 *
	 * @param command the command string to split
	 * @return the arguments the JDK starts the process with
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Nonnull
	private static String[] parseCommandString(@Nonnull String command) {
		java.util.StringTokenizer tokens = new java.util.StringTokenizer(command);
		String[] args = new String[tokens.countTokens()];
		for (int i = 0; i < args.length; i++) {
			args[i] = tokens.nextToken();
		}
		return args;
	}
	// </editor-fold>

	// <editor-fold desc="Violation analysis">

	/**
	 * Adds the folder a command runs in to it, unless that is the folder the JVM
	 * was started in. The texts are compared, so a link or another capital letter
	 * is another folder. A folder of a class of the student code is refused, since
	 * it can answer differently later.
	 *
	 * @param command the command as the call holds it
	 * @param folder  the folder given for it, or {@code null}
	 * @return the command, or a {@link CommandTarget} with the other folder
	 */
	@Nullable
	private static Object inItsFolder(@Nullable Object command, @Nullable File folder) {
		if (folder == null) {
			return command;
		}
		requireTrustedRuntimeType(folder);
		Path path = folder.toPath().toAbsolutePath();
		Path startFolder = Path.of("").toAbsolutePath();
		if (path.toString().equals(startFolder.toString())
				|| path.toString().equals(startFolder.resolve(".").toString())) {
			return command;
		}
		CommandTarget target = variableToCommand(command);
		return target == null ? command : new CommandTarget(target.command(), target.arguments(), path);
	}

	/**
	 * Adds the folder {@code Runtime.exec} is given as its third argument to the
	 * command in its first.
	 *
	 * @param parameters the arguments of a call
	 * @return the arguments to check
	 */
	@Nullable
	private static Object[] withFolderOfExec(@Nullable Object[] parameters) {
		if (parameters == null || parameters.length != 3 || !(parameters[2] instanceof File folder)) {
			return parameters;
		}
		Object[] checked = parameters.clone();
		checked[0] = inItsFolder(parameters[0], folder);
		return checked;
	}

	/**
	 * Adds the folder of a process builder to the command among its field values.
	 *
	 * @param attributes the field values of the receiver
	 * @param instance   the receiver, or {@code null}
	 * @return the values to check
	 */
	@Nullable
	private static Object[] withFolderOfBuilder(@Nullable Object[] attributes, @Nullable Object instance) {
		int command = findFieldIndex(ProcessBuilder.class, "command");
		if (attributes == null || !(instance instanceof ProcessBuilder builder) || attributes.length <= command) {
			return attributes;
		}
		Object[] checked = attributes.clone();
		checked[command] = inItsFolder(attributes[command], builder.directory());
		return checked;
	}

	/**
	 * Tells why a command is refused. When the policy allows it in the folder the
	 * tests start in, only its folder refused it, and the reason says so.
	 *
	 * @param observedVariables     the values the refused command was found in
	 * @param allowedCommands       the allowed commands
	 * @param allowedArguments      the allowed arguments per command
	 * @param ignoreVariables       which values were not checked
	 * @param action                the raw action
	 * @param noAllowRuleConfigured whether the policy has no command entry
	 * @return the reason
	 */
	@Nonnull
	private static String commandDenialReason(@Nonnull Object[] observedVariables, @Nullable String[] allowedCommands,
			@Nullable String[][] allowedArguments, @Nonnull IgnoreValues ignoreVariables, @Nonnull String action,
			boolean noAllowRuleConfigured) {
		boolean folderSeen = false;
		for (Object observed : filterVariables(observedVariables, ignoreVariables)) {
			for (Object command : startedCommands(observed)) {
				CommandTarget target = command instanceof CommandTarget elsewhere ? elsewhere : null;
				folderSeen |= target != null;
				if (analyseViolation(
						target == null ? command : new CommandTarget(target.command(), target.arguments()),
						allowedCommands, allowedArguments)) {
					return buildDenialReason("command", action, noAllowRuleConfigured);
				}
			}
		}
		return folderSeen ? localize("security.advice.denial.reason.command.other.folder")
				: buildDenialReason("command", action, noAllowRuleConfigured);
	}

	/**
	 * Lists the commands a value holds: those of each builder of a pipeline, or the
	 * value itself.
	 *
	 * @param observed the value
	 * @return its commands
	 */
	@Nonnull
	private static List<?> startedCommands(@Nullable Object observed) {
		if (observed instanceof List<?> list && list.stream().anyMatch(o -> o instanceof ProcessBuilder)) {
			List<Object> commands = extractPipelineCommands(list);
			return commands == null ? List.of() : commands;
		}
		return java.util.Collections.singletonList(observed);
	}

	/**
	 * Extracts each pipeline member's <em>current</em> command list from a
	 * {@code ProcessBuilder.startPipeline(List&lt;ProcessBuilder&gt;)} argument.
	 * <p>
	 * Description: Reads {@link ProcessBuilder#command()} fresh for every element,
	 * not a constructor-time snapshot, so a command mutated after construction but
	 * before {@code startPipeline} is invoked is still caught. Guards each element
	 * with {@link #requireTrustedRuntimeType(Object)} before invoking the
	 * overridable {@code command()} accessor on it.
	 *
	 * @param pipeline the {@code List<ProcessBuilder>} argument observed at the
	 *                 join point
	 * @return the current command of every builder in the pipeline, with its folder
	 *         if that is another one, or {@code null} if any element is not a
	 *         {@code ProcessBuilder} (fail closed)
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	@Nullable
	private static List<Object> extractPipelineCommands(@Nonnull List<?> pipeline) {
		requireTrustedRuntimeType(pipeline);
		List<Object> commands = new java.util.ArrayList<>();
		for (Object element : pipeline) {
			if (!(element instanceof ProcessBuilder)) {
				return null;
			}
			ProcessBuilder builder = (ProcessBuilder) element;
			requireTrustedRuntimeType(builder);
			commands.add(inItsFolder(builder.command(), builder.directory()));
		}
		return commands;
	}

	/**
	 * Analyses a variable to determine if it violates allowed commands.
	 * <p>
	 * Description: Recursively checks if the variable or its elements (if an array
	 * or List) are in violation of the allowed commands. Returns true if any
	 * element is forbidden.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param observedVariable the variable to analyse
	 * @param allowedCommands  whitelist of allowed commands
	 * @param allowedArguments the allowed arguments per command
	 * @return true if a violation is found, false otherwise
	 */
	public static boolean analyseViolation(@Nullable Object observedVariable, @Nullable String[] allowedCommands,
			@Nullable String[][] allowedArguments) {
		if (observedVariable == null || observedVariable instanceof byte[] || observedVariable instanceof Byte[]) {
			return false;
		} else if (observedVariable instanceof List<?>) {
			requireTrustedRuntimeType(observedVariable);
			List<?> list = (List<?>) observedVariable;
			// ProcessBuilder.startPipeline(List<ProcessBuilder>): each element is an
			// independent command, re-read live (see extractPipelineCommands), not a flat
			// (command, arg, arg, ...) sequence like the other List<?> shapes below.
			if (list.stream().anyMatch(o -> o instanceof ProcessBuilder)) {
				List<Object> pipelineCommands = extractPipelineCommands(list);
				if (pipelineCommands == null) {
					// Fail closed: a pipeline element that isn't a ProcessBuilder cannot be
					// proven safe.
					return true;
				}
				for (Object command : pipelineCommands) {
					if (analyseViolation(command, allowedCommands, allowedArguments)) {
						return true;
					}
				}
				return false;
			}
			// Recurse only when elements are themselves nested Lists/arrays (i.e. multiple
			// commands). A flat List<String> is a single (command, arg, arg, ...) sequence
			// and must be handed to variableToCommand whole; otherwise individual args that
			// happen to contain spaces (e.g. "echo $PATH") would be re-checked as
			// standalone
			// commands and never match any allow-list entry.
			if (list.stream().anyMatch(o -> o instanceof List<?> || (o != null && o.getClass().isArray()))) {
				for (Object element : list) {
					if (analyseViolation(element, allowedCommands, allowedArguments)) {
						return true;
					}
				}
				return false;
			}
		}
		if (observedVariable.getClass().isArray() || observedVariable instanceof String
				|| observedVariable instanceof List<?> || observedVariable instanceof CommandTarget) {
			CommandTarget command = variableToCommand(observedVariable);
			return checkIfCommandIsForbidden(command, allowedCommands, allowedArguments);
		}
		return false;
	}

	/**
	 * Extracts and returns the first violating command string from an array or list
	 * variable.
	 * <p>
	 * Description: Iterates through the variable’s elements (array or List),
	 * converts each to a command array if possible, and returns the string of the
	 * first command that does not satisfy the allowed commands whitelist.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param observedVariable the array or List to inspect
	 * @param allowedCommands  the commands that are allowed to be executed
	 * @param allowedArguments the allowed arguments per command
	 * @return the first violating command as a String, or null if none found
	 */
	@Nullable
	private static String extractViolationPath(@Nullable Object observedVariable, @Nullable String[] allowedCommands,
			@Nullable String[][] allowedArguments) {
		if (observedVariable == null || observedVariable instanceof byte[] || observedVariable instanceof Byte[]) {
			return null;
		} else if (observedVariable instanceof List<?>) {
			requireTrustedRuntimeType(observedVariable);
			List<?> list = (List<?>) observedVariable;
			// Mirror analyseViolation's pipeline branch exactly, so a violation it reports
			// is always resolvable to a display string here.
			if (list.stream().anyMatch(o -> o instanceof ProcessBuilder)) {
				List<Object> pipelineCommands = extractPipelineCommands(list);
				if (pipelineCommands == null) {
					return localize("security.advice.command.pipeline.element.invalid");
				}
				for (Object command : pipelineCommands) {
					String violationPath = extractViolationPath(command, allowedCommands, allowedArguments);
					if (violationPath != null) {
						return violationPath;
					}
				}
				return null;
			}
			// Mirror the recursion guard from analyseViolation: only descend into nested
			// Lists/arrays so flat List<String> command sequences are matched as a whole.
			if (list.stream().anyMatch(o -> o instanceof List<?> || (o != null && o.getClass().isArray()))) {
				for (Object element : list) {
					String violationPath = extractViolationPath(element, allowedCommands, allowedArguments);
					if (violationPath != null) {
						return violationPath;
					}
				}
				return null;
			}
		}
		if (observedVariable.getClass().isArray() || observedVariable instanceof String
				|| observedVariable instanceof List<?> || observedVariable instanceof CommandTarget) {
			CommandTarget observedCommand = variableToCommand(observedVariable);
			if (checkIfCommandIsForbidden(observedCommand, allowedCommands, allowedArguments)) {
				return observedCommand != null ? observedCommand.toDisplayString() : null;
			}
		}
		return null;
	}

	/**
	 * Extracts the first command target that also represents a forbidden executable
	 * file path.
	 *
	 * @param observedVariable      intercepted command variable
	 * @param pathsAllowedToExecute executable file allow-list
	 * @return the first forbidden executable file path, or null if none is found
	 */
	@Nullable
	private static String extractExecutablePathViolation(@Nullable Object observedVariable,
			@Nullable String[] pathsAllowedToExecute) {
		if (observedVariable == null || observedVariable instanceof byte[] || observedVariable instanceof Byte[]) {
			return null;
		} else if (observedVariable instanceof List<?>) {
			requireTrustedRuntimeType(observedVariable);
			List<?> list = (List<?>) observedVariable;
			if (list.stream().anyMatch(o -> o instanceof ProcessBuilder)) {
				List<Object> pipelineCommands = extractPipelineCommands(list);
				if (pipelineCommands == null) {
					return localize("security.advice.command.pipeline.element.invalid");
				}
				for (Object command : pipelineCommands) {
					String violationPath = extractExecutablePathViolation(command, pathsAllowedToExecute);
					if (violationPath != null) {
						return violationPath;
					}
				}
				return null;
			}
			if (list.stream().anyMatch(o -> o instanceof List<?> || (o != null && o.getClass().isArray()))) {
				for (Object element : list) {
					String violationPath = extractExecutablePathViolation(element, pathsAllowedToExecute);
					if (violationPath != null) {
						return violationPath;
					}
				}
				return null;
			}
		}
		if (observedVariable.getClass().isArray() || observedVariable instanceof String
				|| observedVariable instanceof List<?> || observedVariable instanceof CommandTarget) {
			CommandTarget observedCommand = variableToCommand(observedVariable);
			return extractExecutablePathViolation(observedCommand, pathsAllowedToExecute);
		}
		return null;
	}

	/**
	 * Extracts the command path if it points to a forbidden executable file. The
	 * entry {@code "*"} covers every program, as it covers every path elsewhere;
	 * the command rules have already decided which commands may run.
	 *
	 * @param observedCommand       parsed command target
	 * @param pathsAllowedToExecute executable file allow-list
	 * @return the forbidden executable file path, or null if the command is not a
	 *         file path or is allowed
	 */
	@Nullable
	private static String extractExecutablePathViolation(@Nullable CommandTarget observedCommand,
			@Nullable String[] pathsAllowedToExecute) {
		if (observedCommand == null || observedCommand.command() == null) {
			return null;
		}
		if (pathsAllowedToExecute == null || pathsAllowedToExecute.length == 0) {
			// No executable-path allow-list configured: the command-name allow-list (already
			// checked by the caller) governs; do not additionally restrict by executable file
			// path. This keeps pathsAllowedToBeExecuted an opt-in narrowing rather than a
			// deny-all that would block every allow-listed command.
			return null;
		}
		if (Arrays.asList(pathsAllowedToExecute).contains("*")) {
			return null;
		}
		@Nullable
		Path commandPath = resolveExecutable(observedCommand.command(), observedCommand.folder());
		if (commandPath == null) {
			// An execute-path list IS configured, but the command resolves to no existing
			// executable file (including a bare name not found on PATH), so it cannot be
			// proven to be on the list and is denied rather than silently passed.
			return seenFrom(observedCommand.folder(), observedCommand.command());
		}
		for (String allowedPathAsString : pathsAllowedToExecute) {
			@Nullable
			Path allowedPath = commandToComparablePath(allowedPathAsString);
			if (allowedPath != null && pathMatches(commandPath, allowedPath)) {
				return null;
			}
		}
		return commandPath.toString();
	}

	/**
	 * The kind a refused executable path is reported as: a file when it names an
	 * existing executable, which a file entry can allow, and uninspectable when
	 * it does not resolve, since no policy entry would let it run.
	 *
	 * @param path the refused path or command token.
	 * @return the violation kind
	 */
	private static String executableKindOf(@Nonnull String path) {
		return resolveExecutable(path, null) == null ? UNINSPECTABLE : "file";
	}

	/**
	 * Resolves a command token to an existing executable file, searching
	 * {@code PATH} for bare command names so that the executable allow-list also
	 * constrains commands invoked without an explicit path (e.g. {@code git}).
	 *
	 * @param command command token
	 * @param folder  the other folder the command runs in, or {@code null}
	 * @return the resolved existing path, or null if no executable file was found
	 */
	@Nullable
	private static Path resolveExecutable(@Nonnull String command, @Nullable Path folder) {
		// A token containing a path separator is used by the OS directly (absolute or
		// relative to the working directory); resolve it literally. A bare command name
		// is NOT resolved against the working directory by the OS - it is looked up on
		// PATH only - so we must not treat "git" as "./git" here.
		if (command.indexOf('/') >= 0 || command.indexOf('\\') >= 0) {
			return commandToExistingPath(seenFrom(folder, command));
		}
		for (String directory : searchFolders(System.getenv("PATH"))) {
			String searchDirectory = seenFrom(folder, directory);
			for (String extension : executableExtensions()) {
				@Nullable
				Path candidate = commandToExistingPath(searchDirectory + java.io.File.separator + command + extension);
				// Mirror the OS PATH search: skip non-executable matches and keep looking, so
				// an allowed-but-non-executable file cannot mask a later executable one.
				if (candidate != null && Files.isExecutable(candidate)) {
					return candidate;
				}
			}
		}
		return null;
	}

	/**
	 * Lists the folders a bare command name is looked up in. An empty entry of the
	 * search path, also the last one or the only one, stands for the folder the
	 * command runs in.
	 *
	 * @param searchPath the search path, or {@code null} if there is none
	 * @return the folders in order
	 */
	@Nonnull
	private static String[] searchFolders(@Nullable String searchPath) {
		if (searchPath == null) {
			return new String[0];
		}
		String[] folders = searchPath.split(java.io.File.pathSeparator, -1);
		for (int i = 0; i < folders.length; i++) {
			folders[i] = folders[i].isEmpty() ? "." : folders[i];
		}
		return folders;
	}

	/**
	 * Gives a relative path as the started command sees it, with every link of the
	 * folder followed. Only Windows looks for a program in the folder of the JVM,
	 * whatever folder the command is given. A folder that cannot be read starts no
	 * command.
	 *
	 * @param folder the other folder the command runs in, or {@code null}
	 * @param path   the path
	 * @return the path, absolute if it depends on that folder
	 */
	@Nonnull
	private static String seenFrom(@Nullable Path folder, @Nonnull String path) {
		if (folder == null || java.io.File.separatorChar == '\\') {
			return path;
		}
		try {
			return folder.toRealPath().resolve(path).toString();
		} catch (InvalidPathException | java.io.IOException nothingToStart) {
			return path;
		}
	}

	/**
	 * Returns the executable filename extensions to try when searching
	 * {@code PATH}. On non-Windows platforms only the bare name is used; on Windows
	 * the entries of {@code PATHEXT} are appended.
	 *
	 * @return the extensions to append to a bare command name (always includes "")
	 */
	@Nonnull
	private static String[] executableExtensions() {
		@Nullable
		String osName = System.getProperty("os.name");
		boolean isWindows = osName != null && osName.toLowerCase(java.util.Locale.ROOT).contains("win");
		if (!isWindows) {
			return new String[] { "" };
		}
		@Nullable
		String pathExtensions = System.getenv("PATHEXT");
		if (pathExtensions == null || pathExtensions.isBlank()) {
			return new String[] { "", ".EXE", ".BAT", ".CMD", ".COM" };
		}
		String[] rawExtensions = pathExtensions.split(java.io.File.pathSeparator);
		String[] extensionsWithBare = new String[rawExtensions.length + 1];
		extensionsWithBare[0] = "";
		System.arraycopy(rawExtensions, 0, extensionsWithBare, 1, rawExtensions.length);
		return extensionsWithBare;
	}

	/**
	 * Resolves a command token to a comparable existing path.
	 *
	 * @param command command token
	 * @return normalised path, or null if the command is not an existing path
	 */
	@Nullable
	private static Path commandToExistingPath(@Nonnull String command) {
		@Nullable
		Path path = commandToComparablePath(command);
		if (path == null || !Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
			return null;
		}
		return path;
	}

	/**
	 * Resolves a path-like command or policy entry for allow-list comparison. A
	 * link is followed before the {@code ..} behind it, as the operating system does
	 * when it starts a program.
	 *
	 * @param pathAsString path string
	 * @return comparable absolute path, or null if the value is not a valid path
	 */
	@Nullable
	private static Path commandToComparablePath(@Nullable String pathAsString) {
		if (pathAsString == null || pathAsString.isBlank()) {
			return null;
		}
		try {
			Path path = Path.of(pathAsString).toAbsolutePath();
			if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
				return path.toRealPath();
			}
			return path.normalize();
		} catch (InvalidPathException | java.io.IOException e) {
			return null;
		}
	}

	/**
	 * Checks whether the candidate path is covered by an allowed path.
	 *
	 * @param candidate   candidate path
	 * @param allowedPath allowed path or directory
	 * @return true if the candidate is equal to or below the allowed path
	 */
	private static boolean pathMatches(@Nonnull Path candidate, @Nonnull Path allowedPath) {
		return candidate.equals(allowedPath) || candidate.startsWith(allowedPath);
	}

	/**
	 * Checks an array of observedVariables against the allowed commands whitelist.
	 * <p>
	 * Description: Iterates through the filtered observedVariables (excluding those
	 * matching ignoreVariables). For each non-null variable, if it is an array or a
	 * List (excluding byte[]/Byte[]), each element is converted to a command array
	 * and tested against the allowed commands. Otherwise, the variable itself is
	 * converted and tested. The first violating command found is returned.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param observedVariables           array of values to validate
	 * @param commandsAllowedToBeExecuted whitelist of allowed commands
	 * @param argumentsAllowedToBePassed  the allowed arguments per command
	 * @param ignoreVariables             criteria determining which
	 *                                    observedVariables to skip
	 * @return the first violating command (as String) or null if none violate
	 */
	private static String checkIfVariableCriteriaIsViolated(@Nonnull Object[] observedVariables,
			@Nullable String[] commandsAllowedToBeExecuted, @Nullable String[][] argumentsAllowedToBePassed,
			@Nonnull IgnoreValues ignoreVariables) {
		for (@Nullable
		Object observedVariable : filterVariables(observedVariables, ignoreVariables)) {
			if (analyseViolation(observedVariable, commandsAllowedToBeExecuted, argumentsAllowedToBePassed)) {
				return extractViolationPath(observedVariable, commandsAllowedToBeExecuted, argumentsAllowedToBePassed);
			}
		}
		return null;
	}

	/**
	 * Checks whether any observed command resolves to a forbidden executable file
	 * path.
	 *
	 * @param observedVariables     intercepted command variables
	 * @param pathsAllowedToExecute executable file allow-list
	 * @param ignoreVariables       criteria determining which observed variables to
	 *                              skip
	 * @return the first forbidden executable file path, or null if none violate
	 */
	@Nullable
	private static String checkIfExecutablePathCriteriaIsViolated(@Nonnull Object[] observedVariables,
			@Nullable String[] pathsAllowedToExecute, @Nonnull IgnoreValues ignoreVariables) {
		for (@Nullable
		Object observedVariable : filterVariables(observedVariables, ignoreVariables)) {
			@Nullable
			String violationPath = extractExecutablePathViolation(observedVariable, pathsAllowedToExecute);
			if (violationPath != null) {
				return violationPath;
			}
		}
		return null;
	}

	/**
	 * Puts a denied command in double quotes for the denial message, so a command
	 * with spaces such as {@code echo hi} reads as one thing. Only the message uses
	 * this.
	 *
	 * @param command the denied command as shown to the reader
	 * @return the command in double quotes
	 */
	@Nonnull
	private static String quoteCommand(@Nonnull String command) {
		return "\"" + command + "\"";
	}
	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Check methods">

	/**
	 * Validates a command system interaction against security policies.
	 * <p>
	 * Description: Verifies that the specified action (create) complies with
	 * allowed commands and call stack criteria. Throws SecurityException if a
	 * policy violation is detected.
	 *
	 * @param action        the command system action being performed
	 * @param thisJoinPoint the AspectJ join point of the intercepted call
	 * @throws SecurityException if unauthorised access is detected
	 * @since 2.0.0
	 * @author Markus Paulsen
	 */
	public static void checkCommandSystemInteraction(@Nonnull String action, @Nonnull JoinPoint thisJoinPoint) {
		// Re-entrancy guard: the advice body's own file-system and stack-walk work is
		// woven and re-enters this advice on the same thread, causing unbounded
		// recursion (and ClassCircularityError during class loading). Skip nested
		// invocations (trusted Ares internals); enforce only the outermost one.
		if (!enterAdvice()) {
			return;
		}
		try {
			checkCommandSystemInteractionImpl(action, thisJoinPoint);
		} finally {
			exitAdvice();
		}
	}

	/**
	 * Performs the command check behind {@link #checkCommandSystemInteraction}, which calls it
	 * only for the outermost advice on a thread. Throws a {@link SecurityException}
	 * naming the blocked command operation when the policy forbids it.
	 *
	 * @param action the raw action name, which drives every decision
	 * @param thisJoinPoint the join point of the intercepted call
	 */
	private static void checkCommandSystemInteractionImpl(@Nonnull String action, @Nonnull JoinPoint thisJoinPoint) {
		// <editor-fold desc="Get information from settings">
		@Nullable
		final String aopMode = getValueFromSettings("aopMode");
		if (aopMode == null || !aopMode.equals("ASPECTJ")) {
			return;
		}
		@Nullable
		final String restrictedPackage = getValueFromSettings("restrictedPackage");
		@Nullable
		final String[] allowedClasses = getValueFromSettings("allowedListedClasses");

		@Nullable
		String[] commandsAllowedToBeExecuted = getValueFromSettings("commandsAllowedToBeExecuted");
		int commandsAllowedToBeExecutedSize = commandsAllowedToBeExecuted == null ? 0
				: commandsAllowedToBeExecuted.length;
		@Nullable
		String[][] argumentsAllowedToBePassed = getValueFromSettings("argumentsAllowedToBePassed");
		int argumentsAllowedToBePassedSize = argumentsAllowedToBePassed == null ? 0 : argumentsAllowedToBePassed.length;
		@Nullable
		String[] pathsAllowedToBeExecuted = getValueFromSettings("pathsAllowedToBeExecuted");

		if (commandsAllowedToBeExecutedSize != argumentsAllowedToBePassedSize) {
			throw new SecurityException(localize("security.advice.command.allowed.size",
					argumentsAllowedToBePassedSize, commandsAllowedToBeExecutedSize));
		}
		// </editor-fold>
		// <editor-fold desc="Get information from join point">
		@Nonnull
		Object[] parameters = thisJoinPoint.getArgs();
		@Nullable
		Object instance = thisJoinPoint.getTarget();
		@Nonnull
		final String fullMethodSignature = formatSignature(thisJoinPoint.getSignature());
		@Nonnull
		final String declaringTypeName = thisJoinPoint.getSignature().getDeclaringTypeName();
		@Nonnull
		final String methodName = thisJoinPoint.getSignature().getName();
		// </editor-fold>
		// <editor-fold desc="Extract attributes from object instance">
		// Reading an instance's declared fields is best-effort: when the JVM refuses
		// access to a field (e.g. a JDK-internal field reached via Ares's own timeout
		// executor), skip that field instead of turning a JDK-side reflection limit into
		// an Ares-Code SecurityException that would abort otherwise legal student code.
		// The security check still runs over the parameters and the accessible fields.
		// Mirrors the instrumentation backend and the network AspectJ advice.
		@Nonnull
		Object[] attributes = new Object[0];
		// The command-carrying field of ProcessBuilder.start cannot be downgraded to a
		// silent null: if it is unreadable we cannot inspect what is executed, so we must
		// fail closed (below) rather than let an uninspected command through.
		String signatureWithoutModifiers = extractMethodNameWithoutModifiers(fullMethodSignature);
		boolean criticalCommandFieldUnreadable = false;
		if (instance != null) {
			@Nonnull
			Field[] fields = declaredFieldsInNameOrder(instance.getClass());
			attributes = new Object[fields.length];
			for (int i = 0; i < fields.length; i++) {
				if (java.lang.reflect.Modifier.isStatic(fields[i].getModifiers())) {
					continue;
				}
				try {
					fields[i].setAccessible(true);
					attributes[i] = fields[i].get(instance);
				} catch (InaccessibleObjectException | IllegalAccessException | SecurityException | IllegalArgumentException
						| NullPointerException | ExceptionInInitializerError ignored) {
					attributes[i] = null;
					if ("java.lang.ProcessBuilder.start".equals(signatureWithoutModifiers)
							&& "command".equals(fields[i].getName())) {
						criticalCommandFieldUnreadable = true;
					}
				}
			}
		}
		// </editor-fold>
		// <editor-fold desc="Check callstack">
		@Nullable
		String commandSystemMethodToCheck = (restrictedPackage == null) ? null
				: checkIfCallstackCriteriaIsViolated(restrictedPackage, allowedClasses, declaringTypeName, methodName);
		if (commandSystemMethodToCheck == null) {
			return;
		}
		// </editor-fold>
		@Nullable
		String studentCalledMethod = findFirstMethodOutsideOfRestrictedPackage(restrictedPackage);
		boolean noAllowRuleConfigured = commandsAllowedToBeExecuted == null || commandsAllowedToBeExecuted.length == 0
				|| argumentsAllowedToBePassed == null || argumentsAllowedToBePassed.length == 0;
		// Fail closed: a ProcessBuilder.start whose command field could not be read cannot
		// be validated against the allow-list, so it must be denied rather than allowed.
		if (criticalCommandFieldUnreadable) {
			throw AresSecurityViolation.create(UNINSPECTABLE, action, "<unknown>", localize(
					"security.advice.illegal.command.execution", commandSystemMethodToCheck, localizeAction(action), "<unknown>",
					describeDeniedCall(thisJoinPoint, fullMethodSignature) + describeCaller(studentCalledMethod),
					buildDenialReason("command", action, noAllowRuleConfigured)));
		}
		// <editor-fold desc="Check parameters">
		@Nullable
		final Object[] checkedParameters = withFolderOfExec(parameters);
		@Nullable
		final Object[] checkedAttributes = withFolderOfBuilder(attributes, instance);
		@Nullable
		String commandIllegallyExecutedThroughParameter = (checkedParameters == null
				|| checkedParameters.length == 0) ? null
				: checkIfVariableCriteriaIsViolated(checkedParameters, commandsAllowedToBeExecuted,
						argumentsAllowedToBePassed,
						COMMAND_SYSTEM_IGNORE_PARAMETERS_EXCEPT.getOrDefault(
								extractMethodNameWithoutModifiers(fullMethodSignature), IgnoreValues.NONE));
		if (commandIllegallyExecutedThroughParameter != null) {
			throw AresSecurityViolation.create("command", action, commandIllegallyExecutedThroughParameter, localize(
					"security.advice.illegal.command.execution", commandSystemMethodToCheck, localizeAction(action),
					quoteCommand(commandIllegallyExecutedThroughParameter),
					describeDeniedCall(thisJoinPoint, fullMethodSignature) + describeCaller(studentCalledMethod),
					commandDenialReason(checkedParameters, commandsAllowedToBeExecuted, argumentsAllowedToBePassed,
							COMMAND_SYSTEM_IGNORE_PARAMETERS_EXCEPT.getOrDefault(
									extractMethodNameWithoutModifiers(fullMethodSignature), IgnoreValues.NONE),
							action, noAllowRuleConfigured)));
		}
		@Nullable
		String pathIllegallyExecutedThroughParameter = (checkedParameters == null
				|| checkedParameters.length == 0) ? null
				: checkIfExecutablePathCriteriaIsViolated(checkedParameters, pathsAllowedToBeExecuted,
						COMMAND_SYSTEM_IGNORE_PARAMETERS_EXCEPT.getOrDefault(
								extractMethodNameWithoutModifiers(fullMethodSignature), IgnoreValues.NONE));
		if (pathIllegallyExecutedThroughParameter != null) {
			// Reaching this check means the command-name check on the same variables already
			// passed, i.e. the command IS allow-listed; only its executable file path is not
			// in the execute allow-list. Report that precisely instead of the misleading
			// generic "no allow rule configured" reason.
			throw AresSecurityViolation.create(executableKindOf(pathIllegallyExecutedThroughParameter), action, pathIllegallyExecutedThroughParameter, localize(
					"security.advice.illegal.file.execution", commandSystemMethodToCheck, localizeAction(action),
					shownPath(pathIllegallyExecutedThroughParameter),
					describeDeniedCall(thisJoinPoint, fullMethodSignature) + describeCaller(studentCalledMethod),
					localize("security.advice.denial.reason.command.executable.path.not.allowed")));
		}
		// </editor-fold>
		// <editor-fold desc="Check attributes">
		@Nullable
		String commandIllegallyExecutedThroughAttribute = (checkedAttributes == null
				|| checkedAttributes.length == 0) ? null
				: checkIfVariableCriteriaIsViolated(checkedAttributes, commandsAllowedToBeExecuted,
						argumentsAllowedToBePassed,
						COMMAND_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT.getOrDefault(
								extractMethodNameWithoutModifiers(fullMethodSignature), IgnoreValues.NONE));
		if (commandIllegallyExecutedThroughAttribute != null) {
			throw AresSecurityViolation.create("command", action, commandIllegallyExecutedThroughAttribute, localize(
					"security.advice.illegal.command.execution", commandSystemMethodToCheck, localizeAction(action),
					quoteCommand(commandIllegallyExecutedThroughAttribute),
					describeDeniedCall(thisJoinPoint, fullMethodSignature) + describeCaller(studentCalledMethod),
					commandDenialReason(checkedAttributes, commandsAllowedToBeExecuted, argumentsAllowedToBePassed,
							COMMAND_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT.getOrDefault(
									extractMethodNameWithoutModifiers(fullMethodSignature), IgnoreValues.NONE),
							action, noAllowRuleConfigured)));
		}
		@Nullable
		String pathIllegallyExecutedThroughAttribute = (checkedAttributes == null
				|| checkedAttributes.length == 0) ? null
				: checkIfExecutablePathCriteriaIsViolated(checkedAttributes, pathsAllowedToBeExecuted,
						COMMAND_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT.getOrDefault(
								extractMethodNameWithoutModifiers(fullMethodSignature), IgnoreValues.NONE));
		if (pathIllegallyExecutedThroughAttribute != null) {
			// Reaching this check means the command-name check on the same attributes already
			// passed, i.e. the command IS allow-listed; only its executable file path is not
			// in the execute allow-list. Report that precisely instead of the misleading
			// generic "no allow rule configured" reason.
			throw AresSecurityViolation.create(executableKindOf(pathIllegallyExecutedThroughAttribute), action, pathIllegallyExecutedThroughAttribute, localize(
					"security.advice.illegal.file.execution", commandSystemMethodToCheck, localizeAction(action),
					shownPath(pathIllegallyExecutedThroughAttribute),
					describeDeniedCall(thisJoinPoint, fullMethodSignature) + describeCaller(studentCalledMethod),
					localize("security.advice.denial.reason.command.executable.path.not.allowed")));
		}
		// </editor-fold>
	}
	// </editor-fold>

	// </editor-fold>

	before(): de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut.JavaAspectJCommandSystemPointcutDefinitions.commandExecuteMethods() {
		checkCommandSystemInteraction("execute", thisJoinPoint);
	}

}
