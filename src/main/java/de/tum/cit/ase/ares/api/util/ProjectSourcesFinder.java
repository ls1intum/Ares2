package de.tum.cit.ase.ares.api.util;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.apiguardian.api.API;
import org.apiguardian.api.API.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildMode;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.buildtoolconfiguration.GradleReportedSourceRoots;
import de.tum.cit.ase.ares.api.localization.Messages;

/** Discovers Maven, Groovy-Gradle and Kotlin-Gradle project layouts. */
@API(status = Status.INTERNAL)
public final class ProjectSourcesFinder {
	private static final Logger LOG = LoggerFactory.getLogger(ProjectSourcesFinder.class);
	private static final String DEFAULT_PRODUCTION_SOURCE = "src/main/java";
	private static final String DEFAULT_TEST_SOURCE = "src/test/java";
	private static final Pattern PROPERTY_ASSIGNMENT = Pattern
			.compile("(?m)^\\s*(?:def|val|var)?\\s*([A-Za-z_][A-Za-z0-9_.-]*)\\s*=\\s*['\"]([^'\"]+)['\"]");
	/**
	 * Any mention of {@code group} as a name in Gradle code, qualified or not.
	 * Matched on masked code, so a mention inside a comment or a string does not
	 * count, and {@code groupId} is a different name.
	 */
	private static final Pattern GROUP_MENTION = Pattern.compile("(?<![A-Za-z0-9_$])group(?![A-Za-z0-9_$])");
	/**
	 * The other ways Gradle code reaches the group: its accessors, and the name as
	 * a string, as in {@code setProperty('group', ...)} or {@code project."group"}.
	 * Matched on the original text; the mask decides whether a match is code.
	 */
	private static final Pattern GROUP_BY_OTHER_MEANS = Pattern
			.compile("(?<![A-Za-z0-9_$])[sg]etGroup(?![A-Za-z0-9_$])|(['\"])group\\1");
	/**
	 * A {@code return}, which at the top of a script skips every statement after
	 * it. Matched on masked code, so one in a comment or a string does not count.
	 */
	private static final Pattern RETURN = Pattern.compile("(?<![A-Za-z0-9_$])return(?![A-Za-z0-9_$])");
	/**
	 * The name {@code project} where it is not a member of something else, as
	 * {@code task.project} is. Matched on masked code.
	 */
	private static final Pattern PROJECT_NAME = Pattern.compile("(?<![A-Za-z0-9_$.])project(?![A-Za-z0-9_$])");
	/**
	 * Words that may open a line yet continue the expression of the line before, as
	 * {@code as} does in Groovy and Kotlin.
	 */
	private static final Set<String> CONTINUING_WORDS = Set.of("as", "in", "is", "instanceof");
	/**
	 * The filler {@link #maskInactiveRegions} writes over a comment, its delimiters
	 * included.
	 * <p>
	 * Kept distinct from {@link #STRING_MASK} because the two are treated
	 * differently when an operand token is rebuilt: a comment is dropped, while a
	 * string literal still supplies its value. Masking the delimiters too is what
	 * lets "copy every position that is not commented out" produce the text Gradle
	 * would have seen.
	 */
	private static final char COMMENT_MASK = '\u0001';
	/**
	 * The filler {@link #maskInactiveRegions} writes over the body of a string
	 * literal, excluding its quotes.
	 * <p>
	 * The body is masked so its contents cannot be mistaken for code; the quotes
	 * are kept so a rebuilt token still looks like the literal it is.
	 */
	private static final char STRING_MASK = '\u0002';
	/**
	 * Where a source-directory operand ends: the statement or the collection does.
	 */
	private static final String OPERAND_TERMINATORS = ")]\n}";
	/**
	 * The largest number of masked Gradle descriptors kept. One test run reads one
	 * build file, so 16 also covers a file edited during the run, and a dropped
	 * entry is only masked again.
	 */
	private static final int MAX_MASKED_DESCRIPTORS = 16;

	/**
	 * Masked text and property assignments of Gradle descriptors already read in
	 * this JVM, keyed by the descriptor's complete text. Both are functions of the
	 * text alone; everything that looks at the file system still runs on every
	 * read.
	 */
	private static final Map<DescriptorText, MaskedDescriptor> MASKED_DESCRIPTORS = LruCache
			.synchronizedCache(MAX_MASKED_DESCRIPTORS);
	private static String pomXmlPath = "pom.xml";
	private static String buildGradlePath = "build.gradle";

	private ProjectSourcesFinder() {
		throw new SecurityException(
				Messages.localized("security.general.utility.initialization", "ProjectSourcesFinder"));
	}

	public static BuildToolConfiguration discover(Path projectRoot) {
		return discover(projectRoot, null);
	}

	/**
	 * Finds the build tool and the source and output folders of the project. For
	 * Gradle, the folders Gradle reported to this JVM through
	 * {@code GradleSourceRoots.gradle} win; only without a valid report for this
	 * project are they read from the build file, which a run without a policy then
	 * refuses.
	 *
	 * @param projectRoot            the project root
	 * @param explicitlySelectedMode the build tool a policy names, or null
	 * @return the build configuration
	 */
	public static BuildToolConfiguration discover(Path projectRoot, BuildMode explicitlySelectedMode) {
		Path root = BuildToolConfiguration
				.canonicalise(Objects.requireNonNull(projectRoot, "projectRoot must not be null"));
		if (!Files.isDirectory(root)) {
			throw new IllegalArgumentException("Project root is not a directory: " + projectRoot);
		}
		boolean maven = Files.isRegularFile(root.resolve("pom.xml"));
		boolean gradleGroovy = Files.isRegularFile(root.resolve("build.gradle"));
		boolean gradleKotlin = Files.isRegularFile(root.resolve("build.gradle.kts"));
		boolean gradle = gradleGroovy || gradleKotlin;
		BuildMode mode = explicitlySelectedMode;
		if (mode == null && maven && gradle) {
			throw new IllegalStateException(Messages.localized("security.sources.project.ambiguous", root));
		}
		if (mode == null && !maven && !gradle) {
			throw new IllegalStateException(Messages.localized("security.sources.project.unsupported", root));
		}
		if (mode == null) {
			mode = maven ? BuildMode.MAVEN : BuildMode.GRADLE;
		}
		if (mode == BuildMode.MAVEN && !maven) {
			throw new IllegalStateException(Messages.localized("security.writer.build.descriptor.missing", mode, root));
		}
		if (mode == BuildMode.GRADLE && !gradle) {
			throw new IllegalStateException(Messages.localized("security.writer.build.descriptor.missing", mode, root));
		}
		if (mode == BuildMode.MAVEN) {
			MavenSourceRoots production = discoverMavenRoots(root, false);
			warnIfProductionRootsArePartial(production.complete(), root.resolve("pom.xml"));
			Path descriptor = root.resolve("pom.xml");
			return new BuildToolConfiguration(mode, root, production.roots(), discoverMavenRoots(root, true).roots(),
					mavenOutputRoot(root, descriptor, "outputDirectory", "classes"),
					mavenOutputRoot(root, descriptor, "testOutputDirectory", "test-classes"), production.complete());
		}
		GradleReportedSourceRoots.Report report = GradleReportedSourceRoots.read(root);
		if (report.isValid()) {
			return report.toConfiguration(root);
		}
		GradleSourceRoots gradleRoots = discoverGradleRoots(root, gradleDescriptorOf(root));
		return new BuildToolConfiguration(mode, root, gradleRoots.production(), gradleRoots.test(),
				root.resolve(mode.getBuildDirectory()), root.resolve(mode.getTestBuildDirectory()),
				gradleRoots.productionComplete());
	}

	/**
	 * The source roots a Maven descriptor answers with for one source set, and
	 * whether they are the whole of it.
	 *
	 * @param roots    the roots, declared or conventional
	 * @param complete whether they are known to be all of them
	 */
	private record MavenSourceRoots(List<Path> roots, boolean complete) {
	}

	/**
	 * Reads the source roots a Maven descriptor declares for one source set.
	 * <p>
	 * A declaration replaces the convention, so the conventional root answers only
	 * where nothing was declared. That is what stops a root passed over for being
	 * absent from reactivating the directory the descriptor replaced.
	 *
	 * @param root  the project root
	 * @param tests whether to read the test source set
	 * @return the roots and whether they are the whole source set
	 */
	private static MavenSourceRoots discoverMavenRoots(Path root, boolean tests) {
		Path descriptor = root.resolve("pom.xml");
		NodeList nodes = readMavenElements(descriptor, tests ? "testSourceDirectory" : "sourceDirectory");
		return declaredMavenRoots(root, descriptor, nodes).orElseGet(() -> conventionalMavenRoots(root, tests));
	}

	/**
	 * Returns the production bytecode folder Ares analyses for a Maven project, as
	 * the {@code build} element of its {@code pom.xml} names it, so a build plugin
	 * can refuse a build whose effective folder is another one.
	 *
	 * @param projectRoot the project root
	 * @return the absolute folder
	 * @throws IllegalStateException if {@code pom.xml} cannot be read or names the
	 *                               folder through a property Ares cannot resolve
	 */
	public static Path mavenProductionOutputRoot(Path projectRoot) {
		Path root = BuildToolConfiguration.canonicalise(projectRoot);
		return mavenOutputRoot(root, root.resolve("pom.xml"), "outputDirectory", "classes");
	}

	/**
	 * Returns a bytecode folder of a Maven project: the one {@code project/build}
	 * names in {@code pom.xml}, or Maven's default under the build folder. Only
	 * that element counts, since plugins carry an {@code outputDirectory} of their
	 * own.
	 *
	 * @param root         the project root
	 * @param descriptor   the project's {@code pom.xml}
	 * @param element      {@code outputDirectory} or {@code testOutputDirectory}
	 * @param conventional the folder's default name inside the build folder
	 * @return the absolute folder
	 */
	private static Path mavenOutputRoot(Path root, Path descriptor, String element, String conventional) {
		Element build = mavenBuildElement(descriptor);
		Path conventionalBuild = root.resolve("target");
		Path buildDirectory = mavenBuildValue(build, "directory")
				.map(value -> resolveMavenPath(root, descriptor, value, conventionalBuild)).orElse(conventionalBuild);
		return mavenBuildValue(build, element).map(value -> resolveMavenPath(root, descriptor, value, buildDirectory))
				.orElse(buildDirectory.resolve(conventional)).normalize();
	}

	/**
	 * Returns the {@code build} element directly below the root of a Maven
	 * descriptor, or {@code null} when the descriptor declares none.
	 *
	 * @param descriptor the project's {@code pom.xml}
	 * @return the element, or {@code null}
	 */
	private static Element mavenBuildElement(Path descriptor) {
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
			return directChild(factory.newDocumentBuilder().parse(descriptor.toFile()).getDocumentElement(), "build");
		} catch (Exception exception) {
			throw new IllegalStateException("Cannot parse the Maven build folders from " + descriptor, exception);
		}
	}

	/**
	 * Returns the trimmed text of an element directly below {@code build}, when it
	 * is there and not blank.
	 *
	 * @param build the {@code build} element, or {@code null}
	 * @param name  the child element's name
	 * @return the text, or empty
	 */
	private static Optional<String> mavenBuildValue(Element build, String name) {
		Element child = build == null ? null : directChild(build, name);
		return Optional.ofNullable(child).map(Node::getTextContent).map(String::trim).filter(text -> !text.isEmpty());
	}

	/**
	 * Returns the first element directly below a parent with the given name, or
	 * {@code null}.
	 *
	 * @param parent the parent element
	 * @param name   the child element's name
	 * @return the child, or {@code null}
	 */
	private static Element directChild(Element parent, String name) {
		for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (child instanceof Element element && name.equals(element.getNodeName())) {
				return element;
			}
		}
		return null;
	}

	/**
	 * Resolves a folder from {@code pom.xml} against the project root. Only the
	 * project and build folder properties are allowed; any other is refused, since
	 * Ares cannot know its folder.
	 *
	 * @param root           the project root
	 * @param descriptor     the {@code pom.xml}, for the message
	 * @param value          the folder as written
	 * @param buildDirectory the build folder
	 * @return the absolute folder
	 */
	private static Path resolveMavenPath(Path root, Path descriptor, String value, Path buildDirectory) {
		String substituted = value.replace("${project.build.directory}", buildDirectory.toString())
				.replace("${project.basedir}", root.toString()).replace("${basedir}", root.toString());
		if (substituted.contains("${")) {
			throw new IllegalStateException("Cannot resolve the Maven build folder " + value + " in " + descriptor
					+ ": name it without a property");
		}
		Path path = Path.of(substituted);
		return (path.isAbsolute() ? path : root.resolve(path)).normalize();
	}

	/**
	 * The elements of one name in a Maven descriptor.
	 * <p>
	 * Reading the file is kept apart from turning its elements into source roots,
	 * so the broad catch a document builder needs covers the reading alone. A
	 * refusal raised while resolving a root then reaches the caller as itself
	 * rather than as a descriptor that could not be parsed.
	 *
	 * @param descriptor  the pom.xml to read
	 * @param elementName the element to collect
	 * @return the matching elements
	 */
	private static NodeList readMavenElements(Path descriptor, String elementName) {
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
			return factory.newDocumentBuilder().parse(descriptor.toFile()).getElementsByTagName(elementName);
		} catch (Exception exception) {
			throw new IllegalStateException("Cannot parse Maven source roots from " + descriptor, exception);
		}
	}

	/**
	 * The roots the given elements declare, or empty where they declare none.
	 * <p>
	 * Empty says nothing was declared, which the caller must tell apart from a
	 * declaration whose every root was passed over. Both leave no roots and mean
	 * opposite things for the convention.
	 *
	 * @param root       the project root
	 * @param descriptor the descriptor read
	 * @param nodes      the source-directory elements
	 * @return the declared roots, or empty where none was declared
	 */
	private static Optional<MavenSourceRoots> declaredMavenRoots(Path root, Path descriptor, NodeList nodes) {
		List<Path> roots = new ArrayList<>();
		boolean declaredAnything = false;
		boolean allPresent = true;
		for (int index = 0; index < nodes.getLength(); index++) {
			String value = nodes.item(index).getTextContent();
			if (value == null || value.isBlank()) {
				continue;
			}
			declaredAnything = true;
			Optional<Path> resolved = resolveDeclaredRoot(root, substituteMavenRoot(value.trim(), root), descriptor);
			if (resolved.isPresent()) {
				roots.add(resolved.get());
			} else {
				allPresent = false;
			}
		}
		return declaredAnything ? Optional.of(new MavenSourceRoots(List.copyOf(roots), allPresent)) : Optional.empty();
	}

	/**
	 * The root Maven uses for a source set nothing was declared for.
	 * <p>
	 * A project need not contain it, and one that does not simply has no roots
	 * here. Nothing is uncertain either way, so these roots are complete.
	 *
	 * @param root  the project root
	 * @param tests whether to answer for the test source set
	 * @return the conventional root where the project has it, empty otherwise
	 */
	private static MavenSourceRoots conventionalMavenRoots(Path root, boolean tests) {
		Path conventional = root.resolve(tests ? DEFAULT_TEST_SOURCE : DEFAULT_PRODUCTION_SOURCE);
		return Files.isDirectory(conventional)
				? new MavenSourceRoots(List.of(canonicaliseSourceRoot(root, conventional)), true)
				: new MavenSourceRoots(List.of(), true);
	}

	private static Path substituteMavenRoot(String value, Path root) {
		return Path.of(value.replace("${project.basedir}", root.toString()).replace("${basedir}", root.toString()));
	}

	/**
	 * The roots of both Gradle source sets, read in one pass over the descriptor.
	 *
	 * @param production the roots of the main source set
	 * @param test       the roots of the test source set
	 */
	private record GradleSourceRoots(List<Path> production, List<Path> test, boolean productionComplete) {
	}

	/**
	 * The complete text of a Gradle descriptor and whether it is Kotlin.
	 *
	 * @param content the descriptor's text
	 * @param kotlin  whether nested block comments apply
	 */
	private record DescriptorText(String content, boolean kotlin) {
	}

	/**
	 * A descriptor's text with comments and strings masked, and the property
	 * assignments found in it, each as name and value, in order.
	 *
	 * @param code        the masked text
	 * @param assignments the assignments, each a name with its value
	 */
	private record MaskedDescriptor(String code, List<Map.Entry<String, String>> assignments) {
	}

	/**
	 * Masks a descriptor's comments and strings and finds its property assignments,
	 * which depends on the text alone.
	 *
	 * @param text the descriptor's text
	 * @return the masked text and the assignments in order
	 */
	private static MaskedDescriptor maskDescriptor(DescriptorText text) {
		String code = maskInactiveRegions(text.content(), text.kotlin());
		List<Map.Entry<String, String>> assignments = new ArrayList<>();
		Matcher matcher = PROPERTY_ASSIGNMENT.matcher(code);
		while (matcher.find()) {
			assignments.add(Map.entry(matcher.group(1), text.content().substring(matcher.start(2), matcher.end(2))));
		}
		return new MaskedDescriptor(code, List.copyOf(assignments));
	}

	/**
	 * Returns the masked form of a descriptor's text, masking it on first use.
	 *
	 * @param text the descriptor's text
	 * @return the masked text and its property assignments
	 */
	private static MaskedDescriptor maskedDescriptor(DescriptorText text) {
		MaskedDescriptor known = MASKED_DESCRIPTORS.get(text);
		if (known != null) {
			return known;
		}
		MaskedDescriptor masked = maskDescriptor(text);
		MASKED_DESCRIPTORS.putIfAbsent(text, masked);
		return masked;
	}

	/**
	 * Reads the source roots a Gradle descriptor declares.
	 * <p>
	 * The descriptor is neither evaluated nor fully parsed. It is masked so that
	 * comments and the contents of string literals cannot be mistaken for
	 * declarations, then walked once while a stack records the enclosing blocks. A
	 * declaration counts only inside {@code sourceSets}, then {@code main} or
	 * {@code test}, then {@code java}, which is what keeps a {@code resources}
	 * block, and a {@code main} block belonging to something other than a source
	 * set, out of the Java source roots. Reading both source sets together is what
	 * lets one occurrence belong to exactly one of them.
	 * <p>
	 * Gradle's own semantics decide what the declarations add up to. A source set
	 * starts at its conventional root; {@code srcDir}, {@code srcDirs(…)} and
	 * {@code srcDirs +=} add to it, and {@code srcDirs =} replaces whatever came
	 * before. Applying them in order is what makes {@code srcDirs += ['generated']}
	 * mean the conventional root <em>and</em> the generated one, rather than the
	 * generated one alone. <b>Known gaps, deliberately not covered:</b> Kotlin's
	 * {@code setSrcDirs(…)}, receiver chains such as {@code sourceSets.main.java {
	 * … }}, and any computed value. None is silent: a declaration this reader
	 * cannot resolve, and one it resolves to a directory the project does not
	 * contain, both mark the source set incomplete, and that travels to the
	 * consumer through {@link BuildToolConfiguration#productionRootsComplete()}, so
	 * the roots are still offered but no longer as the whole project. That matters
	 * because {@code srcDirs =} clears the conventional root before its operand is
	 * read, so a value that is unresolvable or absent leaves the source set empty
	 * and indistinguishable from a project declaring no sources. {@code srcDirs =
	 * []} stays what it says: known, complete and empty. Properties are read from
	 * the mask so an assignment inside a comment or a string cannot define one, and
	 * taken from the original at the same offsets, which works because masking
	 * preserves every length.
	 *
	 * @param root       the project root
	 * @param descriptor the build.gradle or build.gradle.kts to read
	 * @return the roots of both source sets, each possibly empty
	 */
	private static GradleSourceRoots discoverGradleRoots(Path root, Path descriptor) {
		String content;
		try {
			content = Files.readString(descriptor);
		} catch (IOException exception) {
			throw new IllegalStateException("Cannot read Gradle descriptor " + descriptor, exception);
		}
		MaskedDescriptor masked = maskedDescriptor(
				new DescriptorText(content, Objects.toString(descriptor.getFileName(), "").endsWith(".kts")));
		String code = masked.code();
		Map<String, String> properties = loadGradleProperties(root);
		for (Map.Entry<String, String> assignment : masked.assignments()) {
			properties.put(assignment.getKey(), assignment.getValue());
		}
		Map<String, List<Path>> declared = new LinkedHashMap<>();
		Map<String, Boolean> complete = new LinkedHashMap<>();
		Deque<String> blocks = new ArrayDeque<>();
		String pending = "";
		int index = 0;
		while (index < code.length()) {
			char current = code.charAt(index);
			if (current == '{') {
				blocks.push(pending);
				pending = "";
				index++;
			} else if (current == '}') {
				blocks.poll();
				pending = "";
				index++;
			} else if (isIdentifierStart(current)) {
				int end = index;
				while (end < code.length() && isIdentifierPart(code.charAt(end))) {
					end++;
				}
				String chain = code.substring(index, end);
				String identifier = lastSegmentOf(chain);
				if ("named".equals(identifier) || "getByName".equals(identifier)) {
					int close = code.indexOf(')', end);
					pending = close < 0 ? "" : unquote(content.substring(skipWhitespace(code, end) + 1, close).trim());
					index = close < 0 ? end : close + 1;
				} else if ("srcDir".equals(identifier) || "srcDirs".equals(identifier)) {
					index = readSourceDirectories(root, descriptor, content, code, end, identifier, blocks, properties,
							declared, complete);
				} else {
					pending = chain;
					index = end;
				}
			} else {
				index++;
			}
		}
		boolean productionComplete = complete.getOrDefault("main", Boolean.TRUE);
		warnIfProductionRootsArePartial(productionComplete, descriptor);
		return new GradleSourceRoots(rootsOf(root, declared, "main"), rootsOf(root, declared, "test"),
				productionComplete);
	}

	/**
	 * Applies one {@code srcDir} or {@code srcDirs} declaration and returns the
	 * offset to continue from. {@code =} replaces, everything else adds.
	 * <p>
	 * A parenthesised call is pointed AT rather than past, so its opening delimiter
	 * stays visible and the operand is seen as bracketed at all.
	 * <p>
	 * A replacement supersedes whatever uncertainty preceded it, so it can restore
	 * completeness as well as remove it, whereas an addition can only ever make the
	 * picture less complete.
	 */
	private static int readSourceDirectories(Path root, Path descriptor, String content, String code, int end,
			String identifier, Deque<String> blocks, Map<String, String> properties, Map<String, List<Path>> declared,
			Map<String, Boolean> complete) {
		int operator = skipInactive(code, end);
		char next = operator < code.length() ? code.charAt(operator) : '\0';
		boolean replacing = next == '=';
		int operandStart;
		if (replacing) {
			operandStart = skipInactive(code, operator + 1);
		} else if (next == '+' && operator + 1 < code.length() && code.charAt(operator + 1) == '=') {
			operandStart = skipInactive(code, operator + 2);
		} else if (next == '(') {
			operandStart = operator;
		} else if ("srcDir".equals(identifier) && (next == '\'' || next == '"' || isIdentifierStart(next))) {
			operandStart = operator;
		} else {
			return end;
		}
		char opener = operandStart < code.length() ? code.charAt(operandStart) : '\0';
		boolean bracketed = opener == '[' || opener == '(';
		boolean resolvedEverything = true;
		int tokensStart;
		int tokensEnd;
		int resumeAt;
		if (bracketed) {
			int close = matchingClose(code, operandStart);
			if (close < 0) {
				tokensStart = operandStart + 1;
				tokensEnd = code.length();
				resumeAt = code.length();
				resolvedEverything = false;
			} else {
				tokensStart = operandStart + 1;
				tokensEnd = close;
				resumeAt = close + 1;
				resolvedEverything = endsStatement(code, close + 1);
			}
		} else {
			tokensStart = operandStart;
			tokensEnd = operandStart;
			while (tokensEnd < code.length() && OPERAND_TERMINATORS.indexOf(code.charAt(tokensEnd)) < 0) {
				tokensEnd++;
			}
			resumeAt = tokensEnd;
		}
		List<String> values = new ArrayList<>();
		for (int[] span : splitTopLevel(code, tokensStart, tokensEnd)) {
			String operand = activeText(content, code, span[0], span[1]).trim();
			if (operand.isEmpty()) {
				continue;
			}
			Optional<String> value = resolveGradlePath(operand, properties);
			if (value.isPresent()) {
				values.add(value.get());
			} else {
				resolvedEverything = false;
			}
		}
		String sourceSet = sourceSetOf(blocks);
		if (sourceSet != null) {
			List<Path> roots = declared.computeIfAbsent(sourceSet, name -> conventionalRootOf(root, name));
			if (replacing) {
				roots.clear();
			}
			boolean allPresent = addDeclaredRoots(root, descriptor, values, roots);
			boolean declarationComplete = resolvedEverything && allPresent;
			if (replacing) {
				complete.put(sourceSet, declarationComplete);
			} else {
				complete.merge(sourceSet, declarationComplete, Boolean::logicalAnd);
			}
		}
		return resumeAt;
	}

	/**
	 * The offset of the delimiter closing the collection or call opening at
	 * {@code open}, or -1 when it is never closed.
	 * <p>
	 * Depth is counted on the mask, so a bracket inside a comment or a string does
	 * not count, and the search deliberately crosses line breaks: a list written
	 * over several lines is ordinary Gradle, and stopping at the first newline is
	 * what used to leave a replaced source set empty.
	 */
	private static int matchingClose(String code, int open) {
		char opener = code.charAt(open);
		char closer = opener == '[' ? ']' : ')';
		int depth = 0;
		for (int index = open; index < code.length(); index++) {
			char current = code.charAt(index);
			if (current == opener) {
				depth++;
			} else if (current == closer) {
				depth--;
				if (depth == 0) {
					return index;
				}
			}
		}
		return -1;
	}

	/**
	 * The comma-separated spans of an operand, split only where a comma sits at the
	 * operand's own nesting depth.
	 * <p>
	 * {@code [someFunction('a', 'b'), 'third']} is two entries rather than three:
	 * the inner comma separates arguments, not source roots.
	 */
	private static List<int[]> splitTopLevel(String code, int start, int end) {
		List<int[]> spans = new ArrayList<>();
		int depth = 0;
		int spanStart = start;
		for (int index = start; index < end; index++) {
			char current = code.charAt(index);
			if (current == '[' || current == '(') {
				depth++;
			} else if (current == ']' || current == ')') {
				depth--;
			} else if (current == ',' && depth == 0) {
				spans.add(new int[] { spanStart, index });
				spanStart = index + 1;
			}
		}
		spans.add(new int[] { spanStart, end });
		return spans;
	}

	/**
	 * The text Gradle would have seen in this span: the original characters, minus
	 * everything commented out.
	 * <p>
	 * The mask decides what is inactive and the original supplies the values, which
	 * works only because masking preserves every offset. Dropping comments here is
	 * what lets one sit inside a live declaration without invalidating the path
	 * beside it.
	 */
	private static String activeText(String content, String code, int start, int end) {
		StringBuilder active = new StringBuilder(end - start);
		for (int index = start; index < end; index++) {
			if (code.charAt(index) != COMMENT_MASK) {
				active.append(content.charAt(index));
			}
		}
		return active.toString();
	}

	/**
	 * Whether the declaration is over at this offset rather than continuing into
	 * more of the same expression.
	 * <p>
	 * Only a definite boundary counts, because guessing the other way is what makes
	 * a partly read declaration look complete. A statement separator, the close of
	 * an enclosing block or call, a following statement and the end of the
	 * descriptor all end it; anything else continues it, which covers
	 * {@code + generatedRoots}, {@code .collect { file(it) }}, indexing and spread
	 * without having to predict them.
	 * <p>
	 * A line break settles nothing on its own, since an expression may continue on
	 * the next line in both Groovy and Kotlin, so the first active character beyond
	 * it is what decides.
	 */
	private static boolean endsStatement(String code, int from) {
		int index = skipInactive(code, from);
		if (index >= code.length()) {
			return true;
		}
		char current = code.charAt(index);
		return current == ';' || current == '}' || current == ')' || current == ']' || isIdentifierStart(current);
	}

	/**
	 * Returns the source set a declaration at this point belongs to, or null when
	 * it belongs to none.
	 * <p>
	 * The blocks must nest as {@code sourceSets}, then {@code main} or
	 * {@code test}, then {@code java}, though not necessarily one immediately
	 * inside the next. Requiring {@code sourceSets} is what stops an unrelated
	 * block that happens to be called {@code main} from declaring a source root,
	 * and requiring {@code java} is what stops a {@code resources} block from doing
	 * so.
	 */
	private static String sourceSetOf(Deque<String> blocks) {
		List<String> path = new ArrayList<>();
		blocks.descendingIterator().forEachRemaining(block -> {
			for (String segment : block.split("\\.")) {
				path.add(segment);
			}
		});
		int sourceSets = path.indexOf("sourceSets");
		if (sourceSets < 0) {
			return null;
		}
		for (int outer = sourceSets + 1; outer < path.size(); outer++) {
			String name = path.get(outer);
			if ("main".equals(name) || "test".equals(name)) {
				return path.subList(outer + 1, path.size()).contains("java") ? name : null;
			}
		}
		return null;
	}

	/**
	 * The set a source set starts from: its conventional root, where the project
	 * has one. Gradle keeps it unless a declaration replaces it, so it is the base
	 * an additive declaration adds to rather than something to fall back on.
	 */
	private static List<Path> conventionalRootOf(Path root, String sourceSet) {
		List<Path> roots = new ArrayList<>();
		Path conventional = root.resolve("test".equals(sourceSet) ? DEFAULT_TEST_SOURCE : DEFAULT_PRODUCTION_SOURCE);
		if (Files.isDirectory(conventional)) {
			roots.add(canonicaliseSourceRoot(root, conventional));
		}
		return roots;
	}

	private static List<Path> rootsOf(Path root, Map<String, List<Path>> declared, String sourceSet) {
		return declared.computeIfAbsent(sourceSet, name -> conventionalRootOf(root, name)).stream().distinct().toList();
	}

	private static boolean isIdentifierStart(char character) {
		return Character.isLetter(character) || character == '_' || character == '$';
	}

	private static boolean isIdentifierPart(char character) {
		return isIdentifierStart(character) || Character.isDigit(character) || character == '.';
	}

	private static String lastSegmentOf(String chain) {
		int separator = chain.lastIndexOf('.');
		return separator < 0 ? chain : chain.substring(separator + 1);
	}

	private static String unquote(String value) {
		return value.length() > 1 && (value.charAt(0) == '\'' || value.charAt(0) == '"')
				? value.substring(1, value.length() - 1)
				: value;
	}

	private static int skipWhitespace(String code, int from) {
		int index = from;
		while (index < code.length() && Character.isWhitespace(code.charAt(index))) {
			index++;
		}
		return index;
	}

	/**
	 * Skips what Gradle would have skipped: whitespace, and anything commented out.
	 * <p>
	 * Used where an operator or an operand is expected, so that a comment written
	 * between a declaration and its value, as in
	 * {@code srcDirs / * why * / = [...]}, does not hide the operator behind it.
	 */
	private static int skipInactive(String code, int from) {
		int index = from;
		while (index < code.length()
				&& (Character.isWhitespace(code.charAt(index)) || code.charAt(index) == COMMENT_MASK)) {
			index++;
		}
		return index;
	}

	/**
	 * Returns the descriptor with comments and the contents of string literals
	 * replaced by a filler character.
	 * <p>
	 * Lengths and line breaks are preserved and the quotes themselves are kept, so
	 * an offset in the mask is the same offset in the original: the mask decides
	 * what is code, and the original supplies the values.
	 * <p>
	 * This is what stops inactive text becoming a source root. A commented-out
	 * {@code srcDirs = ['old/path']}, or one inside a string as in
	 * {@code println "srcDirs = ..."}, used to be read as a declaration, and since
	 * a declared root that is not a directory is rejected, a descriptor Gradle
	 * accepts aborted discovery instead.
	 *
	 * @param content              the descriptor as written A comment's opening
	 *                             delimiter is masked along with its body, or a
	 *                             rebuilt token would still carry the {@code //}.
	 * @param content              the descriptor as written
	 * @param nestingBlockComments whether block comments nest, which they do in
	 *                             Kotlin and do not in Groovy
	 * @return the masked descriptor, of the same length as the original
	 */
	private static String maskInactiveRegions(String content, boolean nestingBlockComments) {
		char[] masked = content.toCharArray();
		int index = 0;
		while (index < masked.length) {
			char current = masked[index];
			char next = index + 1 < masked.length ? masked[index + 1] : '\0';
			if (current == '/' && next == '/') {
				maskCharacter(masked, index, COMMENT_MASK);
				maskCharacter(masked, index + 1, COMMENT_MASK);
				index = maskUntilLineEnd(masked, index + 2);
			} else if (current == '/' && next == '*') {
				maskCharacter(masked, index, COMMENT_MASK);
				maskCharacter(masked, index + 1, COMMENT_MASK);
				index = maskBlockComment(masked, index + 2, nestingBlockComments);
			} else if (current == '$' && next == '/') {
				index = maskUntil(masked, index + 2, "/$");
			} else if (current == '\'' || current == '"') {
				index = maskQuotedString(masked, index);
			} else if (current == '/' && startsAnExpression(masked, index)) {
				index = maskSlashyString(masked, index + 1);
			} else {
				index++;
			}
		}
		return new String(masked);
	}

	private static int maskUntilLineEnd(char[] masked, int from) {
		int index = from;
		while (index < masked.length && masked[index] != '\n') {
			masked[index] = COMMENT_MASK;
			index++;
		}
		return index;
	}

	private static int maskBlockComment(char[] masked, int from, boolean nesting) {
		int index = from;
		int depth = 1;
		while (index < masked.length && depth > 0) {
			if (masked[index] == '*' && index + 1 < masked.length && masked[index + 1] == '/') {
				depth--;
				maskCharacter(masked, index, COMMENT_MASK);
				maskCharacter(masked, index + 1, COMMENT_MASK);
				index += 2;
				continue;
			}
			if (nesting && masked[index] == '/' && index + 1 < masked.length && masked[index + 1] == '*') {
				depth++;
				maskCharacter(masked, index, COMMENT_MASK);
				maskCharacter(masked, index + 1, COMMENT_MASK);
				index += 2;
				continue;
			}
			maskCharacter(masked, index, COMMENT_MASK);
			index++;
		}
		return index;
	}

	private static int maskUntil(char[] masked, int from, String terminator) {
		int index = from;
		while (index < masked.length) {
			if (masked[index] == terminator.charAt(0) && index + 1 < masked.length
					&& masked[index + 1] == terminator.charAt(1)) {
				return index + 2;
			}
			maskCharacter(masked, index, STRING_MASK);
			index++;
		}
		return index;
	}

	/**
	 * Masks the contents of a quoted string, single, double or triple. An
	 * unterminated single-line string ends at the line break rather than swallowing
	 * the rest of the descriptor, which would hide every declaration below it.
	 */
	private static int maskQuotedString(char[] masked, int start) {
		char quote = masked[start];
		boolean triple = start + 2 < masked.length && masked[start + 1] == quote && masked[start + 2] == quote;
		int index = start + (triple ? 3 : 1);
		while (index < masked.length) {
			if (masked[index] == '\\') {
				maskCharacter(masked, index, STRING_MASK);
				maskCharacter(masked, Math.min(index + 1, masked.length - 1), STRING_MASK);
				index += 2;
				continue;
			}
			if (masked[index] == quote && (!triple
					|| (index + 2 < masked.length && masked[index + 1] == quote && masked[index + 2] == quote))) {
				return index + (triple ? 3 : 1);
			}
			if (!triple && masked[index] == '\n') {
				return index;
			}
			maskCharacter(masked, index, STRING_MASK);
			index++;
		}
		return index;
	}

	/**
	 * Masks a Groovy slashy string, but only when it closes on the same line.
	 * Otherwise the slash is a division or a path separator that no quote covers,
	 * and treating it as a string opener would mask the rest of the descriptor.
	 */
	private static int maskSlashyString(char[] masked, int from) {
		int index = from;
		while (index < masked.length && masked[index] != '\n') {
			if (masked[index] == '\\') {
				index += 2;
				continue;
			}
			if (masked[index] == '/') {
				for (int position = from; position < index; position++) {
					maskCharacter(masked, position, STRING_MASK);
				}
				return index + 1;
			}
			index++;
		}
		return from;
	}

	/**
	 * Whether a slash at this offset can open a string rather than divide. Only a
	 * position where an expression may begin qualifies, which is what keeps an
	 * ordinary division from masking the code after it.
	 */
	private static boolean startsAnExpression(char[] masked, int slash) {
		for (int index = slash - 1; index >= 0; index--) {
			if (!Character.isWhitespace(masked[index])) {
				return "=([{,:;+-*%&|!<>?".indexOf(masked[index]) >= 0;
			}
		}
		return true;
	}

	private static void maskCharacter(char[] masked, int index, char filler) {
		if (masked[index] != '\n' && masked[index] != '\r') {
			masked[index] = filler;
		}
	}

	private static Map<String, String> loadGradleProperties(Path root) {
		Map<String, String> properties = new LinkedHashMap<>();
		Path file = root.resolve("gradle.properties");
		if (!Files.isRegularFile(file)) {
			return properties;
		}
		try {
			for (String line : Files.readAllLines(file)) {
				int separator = line.indexOf('=');
				if (separator > 0 && !line.stripLeading().startsWith("#")) {
					properties.put(line.substring(0, separator).trim(), line.substring(separator + 1).trim());
				}
			}
			return properties;
		} catch (IOException exception) {
			throw new IllegalStateException("Cannot read " + file, exception);
		}
	}

	/**
	 * The directory a source-root operand names, or empty when this reader cannot
	 * say so statically.
	 * <p>
	 * Empty is not a neutral answer. For an operand inside a Java source set the
	 * caller records that set as incomplete, because a value that cannot be read
	 * may still name a root, not a set that declares none.
	 * <p>
	 * A double-quoted body is read only when it is static, because Groovy and
	 * Kotlin both interpolate one, so a non-static body would be evaluated rather
	 * than taken literally.
	 */
	private static Optional<String> resolveGradlePath(String operand, Map<String, String> properties) {
		String value = operand.trim().replace("[", "").replace("]", "").replace("files(", "").trim();
		while (value.endsWith(")")) {
			value = value.substring(0, value.length() - 1).trim();
		}
		if (value.length() > 1 && value.charAt(0) == '"' && value.endsWith("\"")) {
			String literal = value.substring(1, value.length() - 1);
			if (literal.indexOf('"') >= 0) {
				return Optional.empty();
			}
			return isStaticLiteral(literal) ? Optional.of(literal) : Optional.empty();
		}
		if (value.length() > 1 && value.charAt(0) == '\'' && value.endsWith("'")) {
			String literal = value.substring(1, value.length() - 1);
			return literal.indexOf('\'') < 0 && literal.indexOf('\\') < 0 ? Optional.of(literal) : Optional.empty();
		}
		String resolved = properties.get(value);
		return resolved != null && isStaticLiteral(resolved) ? Optional.of(resolved) : Optional.empty();
	}

	/**
	 * Whether a string literal's body is a fixed path rather than something this
	 * reader would have to evaluate. Interpolation and undecoded escapes both mean
	 * it is not.
	 */
	private static boolean isStaticLiteral(String literal) {
		return literal.indexOf('$') < 0 && literal.indexOf('\\') < 0;
	}

	/**
	 * Says once, where a reader will see it, that the production roots are not
	 * known to be all of them.
	 * <p>
	 * Two things lead here: a declaration this reader cannot resolve, and one it
	 * resolved to a directory that is not there. The roots are still offered, but
	 * no longer as the whole project.
	 *
	 * @param productionComplete whether they are the whole source set
	 * @param descriptor         the descriptor they were read from
	 */
	private static void warnIfProductionRootsArePartial(boolean productionComplete, Path descriptor) {
		if (productionComplete) {
			return;
		}
		LOG.warn("The main source set in {} declares a source root this reader cannot resolve or cannot find, so the "
				+ "discovered production roots are not known to be the whole of it. The supervised package will not "
				+ "be derived from them.", descriptor);
	}

	/**
	 * The canonical form of a source root inside the project.
	 * <p>
	 * Containment is decided here and nowhere else, so every path that becomes a
	 * root has passed through it. A root outside the project is refused rather than
	 * reported as one more directory that is not there, because the two mean
	 * different things.
	 *
	 * @param root      the project root
	 * @param candidate the path the descriptor named
	 * @return the candidate in canonical form
	 * @throws SecurityException if the candidate lies outside the project
	 */
	private static Path canonicaliseSourceRoot(Path root, Path candidate) {
		Path canonical = BuildToolConfiguration
				.canonicalise(candidate.isAbsolute() ? candidate : root.resolve(candidate));
		if (!canonical.startsWith(root)) {
			throw new SecurityException(Messages.localized("security.sources.root.outside.project", candidate));
		}
		return canonical;
	}

	/**
	 * A declared source root in canonical form, or empty where it is absent.
	 * <p>
	 * A build tool collects nothing from a directory that is not there, so naming
	 * one is legal and passing it over keeps discovery going. An existing
	 * non-directory, and a path the filesystem will not answer for, stay errors.
	 *
	 * @param root       the project root
	 * @param candidate  the declared path
	 * @param descriptor the descriptor naming it
	 * @return the root, or empty where absent
	 */
	private static Optional<Path> resolveDeclaredRoot(Path root, Path candidate, Path descriptor) {
		Path canonical = canonicaliseSourceRoot(root, candidate);
		if (Files.isDirectory(canonical)) {
			return Optional.of(canonical);
		}
		if (!Files.notExists(canonical)) {
			throw new IllegalStateException("Configured source root is not a directory: " + candidate);
		}
		LOG.warn("The source root {} declared in {} is not there, so it is passed over. Its source set is no longer "
				+ "known to be the whole of the project.", candidate, descriptor);
		return Optional.empty();
	}

	/**
	 * Adds the roots a declaration resolved to, saying whether all were there.
	 * <p>
	 * An absent root is passed over, so the roots that are there keep scoping
	 * enforcement. The false return tells the caller they are no longer the whole
	 * source set.
	 *
	 * @param root       the project root
	 * @param descriptor the descriptor read
	 * @param values     the declared paths
	 * @param roots      the list to add to
	 * @return whether every declared root was there
	 */
	private static boolean addDeclaredRoots(Path root, Path descriptor, List<String> values, List<Path> roots) {
		boolean allPresent = true;
		for (String value : values) {
			Optional<Path> resolved = resolveDeclaredRoot(root, root.resolve(value), descriptor);
			if (resolved.isPresent()) {
				roots.add(resolved.get());
			} else {
				allPresent = false;
			}
		}
		return allPresent;
	}

	/**
	 * The group the build descriptor itself declares, or empty where none can be
	 * taken literally.
	 * <p>
	 * Maven: the project's own {@code groupId}, never an inherited one. Gradle: a
	 * plain {@code group = '...'} at the top level, else {@code group} in
	 * {@code gradle.properties}; any other top-level use of {@code group} yields
	 * none rather than a guess.
	 *
	 * @param projectRoot the project root
	 * @param buildMode   the build tool of the project
	 * @return the declared group, possibly empty
	 */
	@Nonnull
	public static Optional<String> declaredGroup(@Nonnull Path projectRoot, @Nonnull BuildMode buildMode) {
		if (buildMode == BuildMode.MAVEN) {
			return mavenGroupOf(projectRoot.resolve("pom.xml"));
		}
		Optional<GroupSetting> setting = gradleGroupOf(gradleDescriptorOf(projectRoot));
		return setting.isPresent() ? setting.get().literal()
				: gradlePropertiesGroupOf(projectRoot.resolve("gradle.properties"));
	}

	/**
	 * The build script Gradle runs for the root project: {@code build.gradle} where
	 * it exists, even beside a {@code build.gradle.kts}, as measured with Gradle
	 * 9.8.0, else {@code build.gradle.kts}.
	 */
	private static Path gradleDescriptorOf(Path root) {
		Path groovy = root.resolve("build.gradle");
		return Files.isRegularFile(groovy) ? groovy : root.resolve("build.gradle.kts");
	}

	/**
	 * What the Gradle descriptor says about the root project's group. Its literal
	 * is empty where the descriptor touches the group in any way this reader does
	 * not take literally; that still overrides {@code gradle.properties}.
	 *
	 * @param literal the group set, or empty when it cannot be read literally
	 */
	private record GroupSetting(@Nonnull Optional<String> literal) {
	}

	/**
	 * The {@code groupId} that is a direct child of the descriptor's document
	 * element, read namespace-aware so that a prefixed element counts too.
	 */
	private static Optional<String> mavenGroupOf(Path descriptor) {
		if (!Files.isRegularFile(descriptor)) {
			return Optional.empty();
		}
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
			factory.setNamespaceAware(true);
			NodeList children = factory.newDocumentBuilder().parse(descriptor.toFile()).getDocumentElement()
					.getChildNodes();
			for (int index = 0; index < children.getLength(); index++) {
				Node child = children.item(index);
				if (child.getNodeType() == Node.ELEMENT_NODE && "groupId".equals(child.getLocalName())) {
					return literalGroup(child.getTextContent().trim());
				}
			}
			return Optional.empty();
		} catch (Exception exception) {
			LOG.debug("Could not read a groupId from {}", descriptor, exception);
			return Optional.empty();
		}
	}

	/**
	 * The root project's group as a Gradle descriptor sets it, read narrowly.
	 * <p>
	 * Only a top-level {@code group = '...'} or {@code project.group = '...'}
	 * counts. Any other use of the name anywhere, a task's group or a write inside
	 * a condition included, makes the answer unknown: telling which of them reach
	 * the root project would need a Groovy or Kotlin interpreter.
	 */
	private static Optional<GroupSetting> gradleGroupOf(Path descriptor) {
		if (!Files.isRegularFile(descriptor)) {
			return Optional.empty();
		}
		String content;
		try {
			content = Files.readString(descriptor);
		} catch (IOException exception) {
			LOG.debug("Could not read a group from {}", descriptor, exception);
			return Optional.of(new GroupSetting(Optional.empty()));
		}
		String code = maskInactiveRegions(content, Objects.toString(descriptor.getFileName(), "").endsWith(".kts"));
		if (reachesTheGroupByOtherMeans(content, code) || interpolationMentionsTheGroup(content, code)) {
			return Optional.of(new GroupSetting(Optional.empty()));
		}
		Matcher mention = GROUP_MENTION.matcher(code);
		if (!mention.find()) {
			return Optional.empty();
		}
		int start = mention.start();
		int end = mention.end();
		Optional<String> literal = !mention.find() && atTopLevel(code, start)
				&& !RETURN.matcher(code).region(0, start).find() ? plainLiteralAssignment(content, code, start, end)
						: Optional.empty();
		return Optional.of(new GroupSetting(literal));
	}

	/**
	 * Whether the descriptor uses {@code project} other than as a receiver or a
	 * call, as a local variable of that name would be declared, so that
	 * {@code project.group} might not reach Gradle's project.
	 */
	private static boolean projectMayBeRebound(String code) {
		Matcher name = PROJECT_NAME.matcher(code);
		while (name.find()) {
			int next = skipBlanks(code, name.end());
			if (next >= code.length() || code.charAt(next) != '.' && code.charAt(next) != '(') {
				return true;
			}
		}
		return false;
	}

	/**
	 * The literal a statement {@code group = '...'} or
	 * {@code project.group = '...'} sets, or empty for any other use of the name.
	 *
	 * @param content the descriptor as written
	 * @param code    the masked descriptor
	 * @param start   where the name begins
	 * @param end     where the name ends
	 * @return the literal group, or empty
	 */
	private static Optional<String> plainLiteralAssignment(String content, String code, int start, int end) {
		int statement = start;
		int before = skipBlanksBackwards(code, start - 1);
		if (before >= 0 && code.charAt(before) == '.') {
			int qualifier = skipBlanksBackwards(code, before - 1);
			statement = qualifier - "project".length() + 1;
			boolean namedProject = statement >= 0 && "project".equals(code.substring(statement, qualifier + 1))
					&& (statement == 0
							|| !isIdentifierPart(code.charAt(statement - 1)) && code.charAt(statement - 1) != '.');
			if (!namedProject || projectMayBeRebound(code)) {
				return Optional.empty();
			}
		}
		int equals = skipBlanks(code, end);
		boolean assigns = equals < code.length() && code.charAt(equals) == '='
				&& (equals + 1 >= code.length() || code.charAt(equals + 1) != '=');
		if (!assigns || !startsAStatement(code, statement) || !followsACompleteStatement(code, statement)) {
			return Optional.empty();
		}
		return literalRightHandSide(content, code, equals + 1).flatMap(ProjectSourcesFinder::literalGroup);
	}

	/**
	 * Whether a statement begins at this offset, so that {@code group} there is set
	 * rather than declared ({@code def group}, {@code String group}) or read
	 * ({@code println group}).
	 */
	private static boolean startsAStatement(String code, int start) {
		int index = skipBlanksBackwards(code, start - 1);
		return index < 0 || "\n\r{};".indexOf(code.charAt(index)) >= 0;
	}

	/**
	 * Whether the code before this statement is a finished statement, so that it
	 * cannot be the unbraced body of {@code if}, {@code else}, {@code for},
	 * {@code while} or {@code do}, nor the continuation of an expression.
	 */
	private static boolean followsACompleteStatement(String code, int statement) {
		int index = statement - 1;
		while (index >= 0 && (Character.isWhitespace(code.charAt(index)) || code.charAt(index) == COMMENT_MASK)) {
			index--;
		}
		if (index < 0 || "};'\"]".indexOf(code.charAt(index)) >= 0) {
			return true;
		}
		if (!isIdentifierPart(code.charAt(index))) {
			return false;
		}
		int wordStart = index;
		while (wordStart > 0 && isIdentifierPart(code.charAt(wordStart - 1))) {
			wordStart--;
		}
		String word = code.substring(wordStart, index + 1);
		return !"else".equals(word) && !"do".equals(word);
	}

	/**
	 * The literal that is the whole right-hand side, or empty when the value is
	 * computed.
	 *
	 * @param content the descriptor as written
	 * @param code    the masked descriptor
	 * @param from    where the value begins
	 * @return the literal, or empty
	 */
	private static Optional<String> literalRightHandSide(String content, String code, int from) {
		int open = skipBlanks(code, from);
		if (open >= code.length() || code.charAt(open) != '\'' && code.charAt(open) != '"') {
			return Optional.empty();
		}
		int close = code.indexOf(code.charAt(open), open + 1);
		int lineEnd = code.indexOf('\n', open);
		if (close < 0 || lineEnd >= 0 && close > lineEnd) {
			return Optional.empty();
		}
		int after = skipBlanks(code, close + 1);
		boolean ends = after >= code.length() || ";}".indexOf(code.charAt(after)) >= 0
				|| "\n\r".indexOf(code.charAt(after)) >= 0 && !continuesOnTheNextLine(code, after);
		return ends ? Optional.of(content.substring(open + 1, close)) : Optional.empty();
	}

	/**
	 * Whether the next line of code continues the value ended by this line break,
	 * as {@code .plus(...)} or {@code ?: '...'} would. Only a line that opens with
	 * a name, other than a word in {@link #CONTINUING_WORDS}, starts a new
	 * statement.
	 */
	private static boolean continuesOnTheNextLine(String code, int lineBreak) {
		int next = skipInactive(code, lineBreak);
		if (next >= code.length()) {
			return false;
		}
		if (!isIdentifierStart(code.charAt(next))) {
			return true;
		}
		int wordEnd = next;
		while (wordEnd < code.length() && Character.isLetterOrDigit(code.charAt(wordEnd))) {
			wordEnd++;
		}
		return CONTINUING_WORDS.contains(code.substring(next, wordEnd));
	}

	/** The first offset from here that is neither a blank nor a masked comment. */
	private static int skipBlanks(String code, int from) {
		int index = from;
		while (index < code.length() && isBlankOrComment(code.charAt(index))) {
			index++;
		}
		return index;
	}

	/** The last offset up to here that is neither a blank nor a masked comment. */
	private static int skipBlanksBackwards(String code, int from) {
		int index = from;
		while (index >= 0 && isBlankOrComment(code.charAt(index))) {
			index--;
		}
		return index;
	}

	/** Whether the character is a space, a tab or part of a masked comment. */
	private static boolean isBlankOrComment(char character) {
		return character == ' ' || character == '\t' || character == COMMENT_MASK;
	}

	/**
	 * Whether the code reaches the group through its accessors or by its name as a
	 * string literal of its own. An accessor name counts only as code, the string
	 * only where its opening quote is code, so text in comments or other strings
	 * does not count.
	 */
	private static boolean reachesTheGroupByOtherMeans(String content, String code) {
		Matcher other = GROUP_BY_OTHER_MEANS.matcher(content);
		while (other.find()) {
			char masked = code.charAt(other.start());
			boolean literal = other.group(1) != null;
			if (literal ? masked == other.group(1).charAt(0) : masked != COMMENT_MASK && masked != STRING_MASK) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether the group may be reached from code interpolated into a string, as in
	 * {@code "${...}"}. Where that code ends cannot be told without parsing it, so
	 * any spelling of {@code group} from the first such interpolation on counts.
	 */
	private static boolean interpolationMentionsTheGroup(String content, String code) {
		int open = content.indexOf("${");
		while (open >= 0 && code.charAt(open) != STRING_MASK) {
			open = content.indexOf("${", open + 2);
		}
		return open >= 0 && content.substring(open).toLowerCase(Locale.ROOT).contains("group");
	}

	/**
	 * Whether no block is open at this offset. Comments and strings are masked, so
	 * every brace counted here is code.
	 */
	private static boolean atTopLevel(String code, int offset) {
		int depth = 0;
		for (int index = 0; index < offset; index++) {
			if (code.charAt(index) == '{') {
				depth++;
			} else if (code.charAt(index) == '}' && depth > 0) {
				depth--;
			}
		}
		return depth == 0;
	}

	/**
	 * The {@code group} entry of {@code gradle.properties}, read as Gradle does.
	 */
	private static Optional<String> gradlePropertiesGroupOf(Path file) {
		if (!Files.isRegularFile(file)) {
			return Optional.empty();
		}
		Properties properties = new Properties();
		try (var reader = Files.newBufferedReader(file)) {
			properties.load(reader);
		} catch (IOException | IllegalArgumentException exception) {
			LOG.debug("Could not read a group from {}", file, exception);
			return Optional.empty();
		}
		String group = properties.getProperty("group");
		return group == null ? Optional.empty() : literalGroup(group.trim());
	}

	/** The value as a group, or empty when it is blank or would be evaluated. */
	private static Optional<String> literalGroup(String value) {
		return value.isBlank() || !isStaticLiteral(value) ? Optional.empty() : Optional.of(value);
	}

	public static Optional<Path> findProjectSourcesPath() {
		// Compatibility adapter for ClassNameScanner's configurable descriptor paths.
		// Modern enforcement always uses discover(projectRoot, mode), whose paths are
		// canonical and confined. This legacy API deliberately returns the descriptor's
		// source string relative to the current exercise workspace, as its callers have
		// historically supplied fixture descriptors located outside that workspace.
		if (isMavenProject()) {
			return findLegacyMavenSource();
		}
		if (isGradleProject()) {
			return findLegacyGradleSource();
		}
		LOG.error("Could not find any build file. Contact your instructor.");
		return Optional.empty();
	}

	private static Optional<Path> findLegacyMavenSource() {
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
			NodeList buildNodes = factory.newDocumentBuilder().parse(Path.of(pomXmlPath).toFile())
					.getElementsByTagName("build");
			for (int index = 0; index < buildNodes.getLength(); index++) {
				Node buildNode = buildNodes.item(index);
				if (buildNode.getNodeType() != Node.ELEMENT_NODE) {
					continue;
				}
				NodeList sources = ((Element) buildNode).getElementsByTagName("sourceDirectory");
				if (sources.getLength() > 0) {
					String source = sources.item(0).getTextContent();
					if (source != null && !source.isBlank()) {
						return Optional.of(Path.of(stripBasedirPrefix(source.trim())));
					}
				}
			}
			return Files.isDirectory(Path.of(DEFAULT_PRODUCTION_SOURCE))
					? Optional.of(Path.of(DEFAULT_PRODUCTION_SOURCE))
					: Optional.empty();
		} catch (Exception exception) {
			LOG.error("Could not retrieve the source directory from the pom.xml file. Contact your instructor.",
					exception);
			return Optional.empty();
		}
	}

	private static Optional<Path> findLegacyGradleSource() {
		try {
			Matcher matcher = PROPERTY_ASSIGNMENT.matcher(Files.readString(Path.of(buildGradlePath)));
			while (matcher.find()) {
				if ("assignmentSrcDir".equals(matcher.group(1))) {
					return Optional.of(Path.of(matcher.group(2)));
				}
			}
			return Optional.empty();
		} catch (IOException exception) {
			LOG.error("Could not retrieve the source directory from the build.gradle file. Contact your instructor.",
					exception);
			return Optional.empty();
		}
	}

	private static String stripBasedirPrefix(String source) {
		for (String prefix : List.of("${project.basedir}/", "${basedir}/")) {
			if (source.startsWith(prefix)) {
				return source.substring(prefix.length());
			}
		}
		return source;
	}

	public static boolean isMavenProject() {
		return pomXmlPath != null && new File(pomXmlPath).isFile();
	}

	public static boolean isGradleProject() {
		if (buildGradlePath == null) {
			return false;
		}
		return new File(buildGradlePath).isFile() || new File(buildGradlePath + ".kts").isFile();
	}

	public static String getPomXmlPath() {
		return pomXmlPath;
	}

	public static void setPomXmlPath(String path) {
		pomXmlPath = path;
	}

	public static String getBuildGradlePath() {
		return buildGradlePath;
	}

	public static void setBuildGradlePath(String path) {
		buildGradlePath = path;
	}
}
