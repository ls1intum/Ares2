package de.tum.cit.ase.ares.api.policy.reader.yaml;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.yaml.snakeyaml.error.Mark;
import org.yaml.snakeyaml.error.MarkedYAMLException;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.exc.StreamReadException;
import com.fasterxml.jackson.databind.DatabindException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLParser;

import de.tum.cit.ase.ares.api.localization.Messages;
import de.tum.cit.ase.ares.api.policy.SecurityPolicy;
import de.tum.cit.ase.ares.api.policy.policySubComponents.SecurityPolicyPreset;
import de.tum.cit.ase.ares.api.policy.reader.ComposedSecurityPolicy;
import de.tum.cit.ase.ares.api.policy.reader.SecurityPolicyReader;
import de.tum.cit.ase.ares.api.policy.reader.SecurityPolicySchemaValidator;
import de.tum.cit.ase.ares.api.util.FileTools;
import de.tum.cit.ase.ares.api.util.LruCache;
import de.tum.cit.ase.ares.api.util.YamlPlaceholderResolver;

/**
 * YAML security policy reader.
 * <p>
 * Description: Reads a {@link SecurityPolicy} from a YAML file using the
 * Jackson YAML library. It validates the provided file path and translates
 * common exceptions into a {@code SecurityException} to clearly signal issues
 * during policy reading. The first line of that exception names the file and
 * the concrete cause; the original exception stays attached as its cause.
 * <p>
 * Design Rationale: By employing Jackson's YAMLFactory and ObjectMapper, this
 * class minimises boilerplate and ensures efficient parsing. Its focused
 * responsibility and robust exception handling align with modern best practices
 * for immutable and maintainable code.
 *
 * @since 2.0.0
 * @author Markus Paulsen
 * @version 2.0.0
 */
public class SecurityPolicyYAMLReader extends SecurityPolicyReader {

	/**
	 * The prefix of an Ares message in English or German, removed from a cause
	 * before it is quoted, so the reader's own prefix is the only one.
	 */
	private static final Pattern ARES_PREFIX = Pattern.compile(
			"Ares (?:Security Error \\(Reason: [^;()]+; Stage: [^()]+\\)|Sicherheitsfehler \\(Grund: [^;()]+; Phase: [^()]+\\)): ");

	/** The field of a policy file that names its parent. */
	private static final String PARENT_FIELD = "extendsThePolicyFile";

	/**
	 * The largest number of read policy files kept. All 62 policies of the SCORE
	 * Reproducibility Package hold 52 distinct contents, so 256 covers a whole run;
	 * a dropped policy is only read again.
	 */
	private static final int MAX_READ_POLICIES = 256;

	/**
	 * Single policy files already read in this JVM, before parents and presets are
	 * merged in, keyed by everything reading one depends on. A
	 * {@link SecurityPolicy} is immutable, so one instance can be handed out again.
	 */
	private static final Map<PolicyFileContent, SecurityPolicy> READ_POLICIES = LruCache
			.synchronizedCache(MAX_READ_POLICIES);

	/**
	 * Whether this reader hands out policies read before. Only one with a mapper of
	 * its own does, since a caller's mapper may bind the same file differently.
	 */
	private final boolean reusesReadPolicies;

	/**
	 * The project root for {@code ${PROJECT_ROOT}}, or null for the file's folder.
	 */
	@Nullable
	private final Path projectRootPath;

	// <editor-fold desc="Constructor">

	/**
	 * Constructs a new SecurityPolicyYAMLReader with the specified YAML factory and
	 * object mapper.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param yamlMapper the non-null YAML object mapper for reading YAML files.
	 */
	public SecurityPolicyYAMLReader(@Nonnull YAMLMapper yamlMapper) {
		this(yamlMapper, null);
	}

	/**
	 * Constructs a new SecurityPolicyYAMLReader.
	 * <p>
	 * The supplied {@code yamlMapper} is hardened in place with the strict parsing
	 * features the reader relies on. It is used rather than copied, so a caller's
	 * custom (de)serialisers keep working, at the cost of changing that mapper.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param yamlMapper      the non-null YAML mapper, changed in place.
	 * @param projectRootPath the project root for {@code ${PROJECT_ROOT}}, or null
	 *                        to use the policy file's folder at read time.
	 */
	public SecurityPolicyYAMLReader(@Nonnull YAMLMapper yamlMapper, @Nullable Path projectRootPath) {
		this(yamlMapper, projectRootPath, false);
	}

	/**
	 * Constructs a reader that may hand out policies read before.
	 *
	 * @param yamlMapper         the YAML mapper, changed in place
	 * @param projectRootPath    the project root for {@code ${PROJECT_ROOT}}, or
	 *                           null to use the policy file's folder
	 * @param reusesReadPolicies whether to hand out policies read before
	 */
	private SecurityPolicyYAMLReader(@Nonnull YAMLMapper yamlMapper, @Nullable Path projectRootPath,
			boolean reusesReadPolicies) {
		super(yamlMapper);
		this.reusesReadPolicies = reusesReadPolicies;
		yamlMapper.enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
		yamlMapper.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
		yamlMapper.getFactory().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
		yamlMapper.getFactory().enable(YAMLParser.Feature.PARSE_BOOLEAN_LIKE_WORDS_AS_STRINGS);
		this.projectRootPath = projectRootPath == null ? null : projectRootPath.toAbsolutePath().normalize();
	}

	/**
	 * Creates a reader with a plain mapper that hands out a policy file read before
	 * in this JVM again, as long as its content and the values its placeholders
	 * expand to are the same.
	 *
	 * @param projectRootPath the project root for {@code ${PROJECT_ROOT}}
	 * @return the reader
	 */
	@Nonnull
	public static SecurityPolicyYAMLReader reusingReadPolicies(@Nonnull Path projectRootPath) {
		return new SecurityPolicyYAMLReader(new YAMLMapper(), projectRootPath, true);
	}
	// </editor-fold>

	// <editor-fold desc="Read policy methods">

	/**
	 * Reads a SecurityPolicy from the specified YAML file path.
	 *
	 * @since 2.0.0
	 * @author Markus Paulsen
	 * @param securityPolicyPath the non-null path to the YAML security policy file.
	 * @return a non-null SecurityPolicy instance derived from the file content.
	 */
	@Override
	@Nonnull
	public SecurityPolicy readSecurityPolicyFrom(@Nonnull Path securityPolicyPath) {
		return readComposedSecurityPolicyFrom(securityPolicyPath, List.of()).securityPolicy();
	}

	/**
	 * Reads a policy file and composes it with the parent files it extends and the
	 * presets it and the annotation name. Parents are read with the same project
	 * root as the policy file.
	 *
	 * @since 2.3.0
	 * @author Luka Petrovic
	 * @param securityPolicyPath the non-null path to the YAML security policy file.
	 * @param annotationPresets  the presets the test's annotation adds; must not be
	 *                           null.
	 * @return the composed policy with every policy file it was read from.
	 */
	@Override
	@Nonnull
	public ComposedSecurityPolicy readComposedSecurityPolicyFrom(@Nonnull Path securityPolicyPath,
			@Nonnull List<SecurityPolicyPreset> annotationPresets) {
		Path path = Objects.requireNonNull(securityPolicyPath, "The security policy path must not be null");
		Objects.requireNonNull(annotationPresets, "annotationPresets must not be null");
		Path projectRoot = projectRootFor(path);
		Path leaf = leafPath(path);
		SecurityPolicy policy = readOneFile(leaf, projectRoot);
		return SecurityPolicyComposer.compose(leaf, policy, annotationPresets,
				parent -> readOneFile(parent, projectRoot), objectMapper);
	}

	/**
	 * The folder {@code ${PROJECT_ROOT}} stands for in a policy file and its
	 * parents.
	 *
	 * @param path the policy file as named
	 * @return the project root given, or else the folder of the file
	 */
	@Nonnull
	private Path projectRootFor(@Nonnull Path path) {
		if (projectRootPath != null) {
			return projectRootPath;
		}
		Path absolutePolicyPath = path.toAbsolutePath().normalize();
		return Objects.requireNonNullElse(absolutePolicyPath.getParent(), absolutePolicyPath);
	}

	/**
	 * Follows the parent files from a policy file upwards. It stops where a file is
	 * missing, cannot be read or names no parent inside its folder, as the test
	 * using that policy is then refused itself.
	 *
	 * @param securityPolicyPath the policy file, which may be missing or unreadable
	 * @return the parents, links in their names kept, the nearest first
	 */
	@Override
	@Nonnull
	public List<Path> parentFilesNamedBy(@Nonnull Path securityPolicyPath) {
		Set<Path> seen = new LinkedHashSet<>();
		List<Path> parents = new ArrayList<>();
		Path projectRoot = projectRootFor(securityPolicyPath);
		Path current = securityPolicyPath;
		while (current != null) {
			Path parent = null;
			try {
				Path real = current.toRealPath();
				String written = seen.add(real) ? parentNamedIn(real, projectRoot) : null;
				parent = written == null || Path.of(written).isAbsolute() ? null : real.resolveSibling(written);
			} catch (IOException | SecurityException | InvalidPathException unreadable) {
				return parents;
			}
			if (parent != null) {
				parents.add(parent);
			}
			current = parent;
		}
		return parents;
	}

	/**
	 * Reads which parent a policy file names, without checking the rest of it. It
	 * parses the file as {@link #readOneFile} does, so both find the same parent in
	 * every encoding and spelling YAML allows.
	 *
	 * @param path        the policy file
	 * @param projectRoot the folder {@code ${PROJECT_ROOT}} stands for
	 * @return the parent as written, or null if it names none
	 * @throws IOException if the file cannot be read or parsed
	 */
	@Nullable
	private String parentNamedIn(@Nonnull Path path, @Nonnull Path projectRoot) throws IOException {
		JsonNode parent = readTree(path, projectRoot).get(PARENT_FIELD);
		return parent == null || !parent.isTextual() ? null : parent.textValue();
	}

	/**
	 * The path to read a policy file from: its real path, resolved once, so the
	 * file read, the folder its parent is looked up in and the file protected are
	 * the same file even if a link changes meanwhile. A path without a real path,
	 * such as a JAR entry or a missing file, is used as given, and a parent it
	 * names is refused.
	 *
	 * @param path the policy file as named.
	 * @return the path to read it from.
	 */
	@Nonnull
	private static Path leafPath(@Nonnull Path path) {
		try {
			return path.toRealPath();
		} catch (IOException | SecurityException unresolvable) {
			return path;
		}
	}

	/**
	 * Parses one policy file and expands its placeholders.
	 *
	 * @param path        the policy file
	 * @param projectRoot the folder {@code ${PROJECT_ROOT}} stands for
	 * @return the file as a tree
	 * @throws IOException if the file cannot be read or parsed
	 */
	@Nonnull
	private JsonNode readTree(@Nonnull Path path, @Nonnull Path projectRoot) throws IOException {
		return FileTools.readYamlTree(FileTools.readFile(path), objectMapper, projectRoot);
	}

	/**
	 * Everything reading one policy file depends on.
	 *
	 * @param projectRoot    the folder {@code ${PROJECT_ROOT}} stands for
	 * @param bytes          the file's content
	 * @param propertyValues the system property values placeholders expand to
	 */
	private record PolicyFileContent(Path projectRoot, ByteBuffer bytes, Map<String, String> propertyValues) {

		/**
		 * Captures the input for a plain policy file. A JAR entry, or a file that
		 * cannot be read, yields empty and is read without reuse.
		 *
		 * @param path        the policy file
		 * @param projectRoot the folder {@code ${PROJECT_ROOT}} stands for
		 * @return the input, or empty if it cannot be captured
		 */
		static Optional<PolicyFileContent> of(Path path, Path projectRoot) {
			if (!FileTools.fileOpenedToRead(path).equals(path) || !Files.isRegularFile(path)) {
				return Optional.empty();
			}
			try {
				return Optional.of(new PolicyFileContent(projectRoot, ByteBuffer.wrap(Files.readAllBytes(path)),
						YamlPlaceholderResolver.valuesAtFirstUse()));
			} catch (IOException unreadable) {
				return Optional.empty();
			}
		}
	}

	/**
	 * Reads one policy file, without its parents or presets, or hands out the
	 * policy read from identical input before. The file is parsed from exactly the
	 * bytes and property values its key holds, so a policy is never remembered
	 * under input it was not read from.
	 *
	 * @param path        the policy file.
	 * @param projectRoot the folder {@code ${PROJECT_ROOT}} stands for.
	 * @return the file as a policy.
	 * @throws SecurityException naming the file and the cause.
	 */
	@Nonnull
	private SecurityPolicy readOneFile(@Nonnull Path path, @Nonnull Path projectRoot) {
		Optional<PolicyFileContent> content = reusesReadPolicies ? PolicyFileContent.of(path, projectRoot)
				: Optional.empty();
		if (content.isEmpty()) {
			return bindOneFile(path, () -> readTree(path, projectRoot));
		}
		PolicyFileContent input = content.get();
		SecurityPolicy known = READ_POLICIES.get(input);
		if (known != null) {
			return known;
		}
		SecurityPolicy policy = bindOneFile(path,
				() -> FileTools.readYamlTree(input.bytes().array(), objectMapper, projectRoot, input.propertyValues()));
		READ_POLICIES.putIfAbsent(input, policy);
		return policy;
	}

	/** Where the YAML tree of a policy file comes from. */
	@FunctionalInterface
	private interface PolicyTreeSource {

		/**
		 * Reads the tree.
		 *
		 * @return the tree, placeholders expanded
		 * @throws IOException if the policy cannot be read or parsed
		 */
		@Nonnull
		JsonNode read() throws IOException;
	}

	/**
	 * Checks and binds the tree of one policy file, translating every failure into
	 * a refusal that names the file.
	 *
	 * @param path   the policy file.
	 * @param source where its tree comes from.
	 * @return the file as a policy.
	 * @throws SecurityException naming the file and the cause.
	 */
	@Nonnull
	private SecurityPolicy bindOneFile(@Nonnull Path path, @Nonnull PolicyTreeSource source) {
		try {
			JsonNode root = source.read();
			SecurityPolicySchemaValidator.validate(root);
			SecurityPolicy policy = objectMapper.treeToValue(root, SecurityPolicy.class);
			if (policy == null) {
				throw new SecurityException(Messages.localized("security.policy.data.bind.failed", path.toString(),
						withoutAresPrefix(Messages.localized("security.file-tools.yaml.root.null"))));
			}
			return policy;
		} catch (StreamReadException e) {
			throw new SecurityException(parseFailureMessage(path, e), e);
		} catch (DatabindException e) {
			throw new SecurityException(
					Messages.localized("security.policy.data.bind.failed", path.toString(), causeOf(e)), e);
		} catch (UnsupportedOperationException e) {
			throw new SecurityException(
					Messages.localized("security.policy.unsupported.operation", path.toString(), causeOf(e)), e);
		} catch (IOException e) {
			throw new SecurityException(
					Messages.localized("security.policy.io.exception.cause", path.toString(), causeOf(e)), e);
		}
	}

	/**
	 * Where the parser stopped in the policy file, and what it said.
	 *
	 * @param line   the line, counted from 1.
	 * @param column the column, counted from 1.
	 * @param text   the parser's own text, in English; never blank.
	 */
	record ParserProblem(int line, int column, @Nonnull String text) {
	}

	/**
	 * Builds the refusal of a file the parser could not read: with the line and
	 * column the parser reported, or, if it reported none that can be trusted, the
	 * general reading failure.
	 *
	 * @param path    the policy file.
	 * @param failure the parser's failure.
	 * @return the message for the reader's refusal.
	 */
	@Nonnull
	static String parseFailureMessage(@Nonnull Path path, @Nonnull StreamReadException failure) {
		ParserProblem problem = parserProblemOf(failure);
		if (problem == null) {
			return Messages.localized("security.policy.read.failed", path.toString(), causeOf(failure));
		}
		return Messages.localized("security.policy.parse.failed.at", path.toString(), problem.line(), problem.column(),
				problem.text());
	}

	/**
	 * Finds where the parser stopped.
	 * <p>
	 * SnakeYAML's own mark comes first, the innermost one in the cause chain,
	 * because Jackson's location points past a SnakeYAML failure. Jackson's
	 * location is used only when no mark exists, and only with a known line and
	 * column, so the message never names a wrong place.
	 *
	 * @param failure the parser's failure.
	 * @return the position and text, or null if there is no trustworthy position.
	 */
	@Nullable
	static ParserProblem parserProblemOf(@Nonnull StreamReadException failure) {
		MarkedYAMLException marked = innermostMarkedFailure(failure);
		if (marked != null) {
			Mark mark = marked.getProblemMark();
			return new ParserProblem(mark.getLine() + 1, mark.getColumn() + 1,
					textOrClassName(marked.getMessage(), marked));
		}
		JsonLocation location = failure.getLocation();
		if (location == null || location.getLineNr() <= 0 || location.getColumnNr() <= 0) {
			return null;
		}
		return new ParserProblem(location.getLineNr(), location.getColumnNr(),
				withoutAresPrefix(textOrClassName(failure.getOriginalMessage(), failure)));
	}

	/**
	 * Finds the innermost SnakeYAML failure in the cause chain with a usable mark,
	 * stopping if the chain loops back on itself.
	 *
	 * @param failure the outermost failure.
	 * @return that SnakeYAML failure, or null if there is none.
	 */
	@Nullable
	private static MarkedYAMLException innermostMarkedFailure(@Nonnull Throwable failure) {
		MarkedYAMLException innermost = null;
		Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Throwable current = failure; current != null && seen.add(current); current = current.getCause()) {
			if (current instanceof MarkedYAMLException marked && hasUsableMark(marked)) {
				innermost = marked;
			}
		}
		return innermost;
	}

	/**
	 * Tells whether a SnakeYAML failure carries a mark with a real position.
	 *
	 * @param failure the SnakeYAML failure.
	 * @return true if its problem mark exists and is not negative.
	 */
	private static boolean hasUsableMark(@Nonnull MarkedYAMLException failure) {
		Mark mark = failure.getProblemMark();
		return mark != null && mark.getLine() >= 0 && mark.getColumn() >= 0;
	}

	/**
	 * Returns a parser text stripped of surrounding whitespace, or the class name
	 * of the failure if the text is missing or blank, so the message never ends
	 * empty.
	 *
	 * @param text    the parser's text; may be null.
	 * @param failure the failure it came from.
	 * @return the text to quote.
	 */
	@Nonnull
	private static String textOrClassName(@Nullable String text, @Nonnull Throwable failure) {
		return text == null || text.isBlank() ? failure.getClass().getSimpleName() : text.strip();
	}

	/**
	 * Finds the text that says what is wrong with the policy file.
	 * <p>
	 * It is the message of the innermost exception in the chain that is an Ares
	 * message or a schema violation, without its own prefix and without Jackson's
	 * framing. If there is none, it is the innermost exception's class and message,
	 * so it is never empty.
	 *
	 * @param failure the exception the reader caught.
	 * @return the cause for the reader's first line.
	 */
	@Nonnull
	static String causeOf(@Nonnull Throwable failure) {
		String cause = null;
		Throwable innermost = failure;
		Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		for (Throwable current = failure; current != null && seen.add(current); current = current.getCause()) {
			innermost = current;
			String text = ownMessage(current);
			if (current instanceof SecurityPolicySchemaValidator.PolicySchemaViolation) {
				cause = text;
			} else if (text != null && ARES_PREFIX.matcher(text).find()) {
				cause = withoutAresPrefix(text);
			}
		}
		if (cause != null) {
			return cause;
		}
		String innermostText = ownMessage(innermost);
		return innermost.getClass().getSimpleName() + (innermostText == null ? "" : ": " + innermostText);
	}

	/**
	 * Returns an exception's message without Jackson's location suffix.
	 *
	 * @param failure the exception.
	 * @return its message, stripped of surrounding whitespace, or null if it has
	 *         none.
	 */
	@Nullable
	private static String ownMessage(@Nonnull Throwable failure) {
		String message = failure instanceof JsonProcessingException jackson ? jackson.getOriginalMessage()
				: failure.getMessage();
		return message == null || message.isBlank() ? null : message.strip();
	}

	/**
	 * Cuts everything up to and including the first Ares prefix, which also drops
	 * Jackson's framing in front of it, such as {@code Cannot construct instance
	 * of ..., problem: }.
	 *
	 * @param text a message that may hold an Ares prefix.
	 * @return the text after the prefix, or the text unchanged if it has none.
	 */
	@Nonnull
	private static String withoutAresPrefix(@Nonnull String text) {
		Matcher matcher = ARES_PREFIX.matcher(text);
		return matcher.find() ? text.substring(matcher.end()) : text;
	}
	// </editor-fold>

	// <editor-fold desc="Builder">
	public static Builder yamlBuilder() {
		return new Builder();
	}

	public static class Builder {
		@Nullable
		private YAMLMapper yamlMapper;
		@Nullable
		private Path projectRootPath;

		@Nonnull
		public Builder yamlMapper(@Nonnull YAMLMapper yamlMapper) {
			this.yamlMapper = Objects.requireNonNull(yamlMapper, "yamlMapper must not be null");
			return this;
		}

		@Nonnull
		public Builder projectRootPath(@Nonnull Path projectRootPath) {
			this.projectRootPath = Objects.requireNonNull(projectRootPath, "projectRootPath must not be null");
			return this;
		}

		@Nonnull
		public SecurityPolicyYAMLReader build() {
			return new SecurityPolicyYAMLReader(Objects.requireNonNull(yamlMapper, "yamlMapper must not be null"),
					projectRootPath);
		}
	}
	// </editor-fold>
}
