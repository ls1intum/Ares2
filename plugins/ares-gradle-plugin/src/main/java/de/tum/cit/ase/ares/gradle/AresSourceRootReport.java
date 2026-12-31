package de.tum.cit.ase.ares.gradle;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.process.CommandLineArgumentProvider;

/**
 * Tells one test run which source and output folders Gradle really compiles and
 * runs, as the source-root report version 1 that Ares reads at start-up. Where
 * Gradle cannot name them exactly, the report names the problem instead, and
 * Ares refuses a run without a policy. It is the plugin's copy of the shipped
 * {@code GradleSourceRoots.gradle}; the property names must stay the same.
 */
public abstract class AresSourceRootReport implements CommandLineArgumentProvider {

	/** The prefix of every property of the report. */
	static final String PREFIX = "ares.gradle.";

	/** Creates the report; Gradle fills in its properties. */
	public AresSourceRootReport() {
		super();
	}

	/**
	 * The project directory, which Ares compares with the project it checks.
	 *
	 * @return the directory's path
	 */
	@Input
	public abstract Property<String> getProjectDirectory();

	/**
	 * The repository modules the task's source set resolves, each as id|file, or
	 * one entry starting with an exclamation mark if they cannot be resolved.
	 *
	 * @return the modules
	 */
	@Internal
	public abstract ListProperty<String> getModules();

	/**
	 * Every source set of the project.
	 *
	 * @return the source sets
	 */
	@Internal
	public abstract ListProperty<SourceSetFolders> getSets();

	/**
	 * The class folders the task runs as tests.
	 *
	 * @return the folders
	 */
	@Internal
	public abstract ConfigurableFileCollection getRunsClasses();

	/**
	 * The task's class path.
	 *
	 * @return the class path
	 */
	@Internal
	public abstract ConfigurableFileCollection getRuntime();

	/**
	 * The report as JVM properties: the version and the project, then either the
	 * folders or the problem.
	 *
	 * @return the arguments, each as -Dname=value
	 */
	@Override
	public Iterable<String> asArguments() {
		List<String> lines = new ArrayList<>(
				List.of("sourceRoots.version=1", "projectDir=" + encode(getProjectDirectory().get())));
		Object report = reportOrProblem();
		if (report instanceof String problem) {
			lines.add("sourceRoots.problem=" + encode(problem));
		} else {
			lines.addAll(castLines(report));
		}
		return lines.stream().map(line -> "-D" + PREFIX + line).toList();
	}

	/**
	 * Narrows the report's folder lines to their type.
	 *
	 * @param report the folder lines
	 * @return the same lines
	 */
	@SuppressWarnings("unchecked")
	private static List<String> castLines(Object report) {
		return (List<String>) report;
	}

	/**
	 * The folders, or the first reason they cannot be named: the task runs other
	 * than one non-main Java output; main or that set keeps classes elsewhere or
	 * compiles other than the Java files in its folders; or the class path holds
	 * anything but their outputs and repository modules of that set.
	 *
	 * @return the folder lines, or the problem as a sentence
	 */
	Object reportOrProblem() {
		List<SourceSetFolders> sets = getSets().get();
		Set<String> runs = canonical(getRunsClasses().getFiles());
		List<SourceSetFolders> owners = sets.stream().filter(set -> runs.equals(Set.of(canonical(set.outputFolder()))))
				.toList();
		if (owners.size() != 1) {
			return "this task runs " + runs.size() + " class folder(s), not the Java output of exactly one source set";
		}
		SourceSetFolders test = owners.get(0);
		if ("main".equals(test.name)) {
			return "this task runs the main output as tests";
		}
		Optional<SourceSetFolders> main = sets.stream().filter(set -> "main".equals(set.name)).findFirst();
		if (main.isEmpty()) {
			return "this project has no main source set";
		}
		return Optional.ofNullable(layoutProblem(main.get())).or(() -> Optional.ofNullable(layoutProblem(test)))
				.or(() -> Optional.ofNullable(classPathProblem(main.get(), test))).<Object>map(problem -> problem)
				.orElseGet(() -> folderLines(main.get(), test));
	}

	/**
	 * Why one source set's classes cannot be named by its Java output alone, or
	 * null if they can.
	 *
	 * @param set the source set
	 * @return the problem, or null
	 */
	private static String layoutProblem(SourceSetFolders set) {
		String output = canonical(set.outputFolder());
		if (!canonical(set.classes.getFiles()).equals(Set.of(output))) {
			return set.name + " keeps classes outside its Java output";
		}
		if (!canonical(set.compileOutput.get().getAsFile()).equals(output)) {
			return set.name + " is compiled into another folder than its Java output";
		}
		Set<String> compiled = set.compiled.getFiles().stream().filter(file -> file.getName().endsWith(".java"))
				.map(AresSourceRootReport::canonical).collect(Collectors.toSet());
		if (!compiled.equals(javaFilesUnder(set.roots.getFiles()))) {
			return "the compiler of " + set.name + " does not read exactly the Java files in its source folders";
		}
		return null;
	}

	/**
	 * Why the task's class path holds something other than main, the test set and
	 * modules the test set resolves from a repository, or null if it does not.
	 *
	 * @param main the main source set
	 * @param test the source set the task runs
	 * @return the problem, or null
	 */
	private String classPathProblem(SourceSetFolders main, SourceSetFolders test) {
		List<String> provenance = getModules().get();
		if (provenance.stream().anyMatch(module -> module.startsWith("!"))) {
			return "the dependencies of the test set cannot be resolved";
		}
		Set<String> moduleFiles = provenance.stream().map(module -> module.substring(module.indexOf('|') + 1))
				.collect(Collectors.toSet());
		Set<String> classFolders = Set.of(canonical(main.outputFolder()), canonical(test.outputFolder()));
		Set<String> resourceFolders = Stream.of(main, test).map(set -> set.resources.getOrNull())
				.filter(folder -> folder != null).map(AresSourceRootReport::canonical).collect(Collectors.toSet());
		for (File entry : getRuntime().getFiles()) {
			String path = canonical(entry);
			boolean ownFolder = classFolders.contains(path)
					|| resourceFolders.contains(path) && !holdsClassFiles(entry.toPath());
			if (!ownFolder && !(entry.isFile() && moduleFiles.contains(path))) {
				return "this task puts something on its class path that is neither main, the test set, "
						+ "nor a module the test set resolves from a repository";
			}
		}
		return null;
	}

	/**
	 * The report's lines for a layout Gradle could name exactly.
	 *
	 * @param main the main source set
	 * @param test the source set the task runs
	 * @return the folder lines
	 */
	private static List<String> folderLines(SourceSetFolders main, SourceSetFolders test) {
		return List.of("testSet=" + encode(test.name), "testSourceRoots=" + roots(test),
				"testOutputRoot=" + encode(test.outputFolder().getAbsolutePath()), "mainSourceRoots=" + roots(main),
				"mainOutputRoot=" + encode(main.outputFolder().getAbsolutePath()));
	}

	/**
	 * A source set's Java source folders, each encoded, sorted and joined by
	 * commas.
	 *
	 * @param set the source set
	 * @return the folders as one value
	 */
	private static String roots(SourceSetFolders set) {
		return set.roots.getFiles().stream().map(folder -> encode(folder.getAbsolutePath())).sorted()
				.collect(Collectors.joining(","));
	}

	/**
	 * A value as the report writes it, percent-encoded so commas stay inside it.
	 *
	 * @param value the value
	 * @return the encoded value
	 */
	static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	/**
	 * A file's canonical path, which every comparison here uses.
	 *
	 * @param file the file
	 * @return its canonical path
	 */
	static String canonical(File file) {
		try {
			return file.getCanonicalPath();
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}

	/**
	 * The canonical paths of several files.
	 *
	 * @param files the files
	 * @return their canonical paths
	 */
	private static Set<String> canonical(Collection<File> files) {
		return files.stream().map(AresSourceRootReport::canonical).collect(Collectors.toSet());
	}

	/**
	 * The Java files under the folders that exist.
	 *
	 * @param roots the folders
	 * @return the files' canonical paths
	 */
	static Set<String> javaFilesUnder(Collection<File> roots) {
		return roots.stream().filter(File::isDirectory).flatMap(root -> filesUnder(root.toPath()))
				.filter(file -> file.getFileName().toString().endsWith(".java")).map(file -> canonical(file.toFile()))
				.collect(Collectors.toSet());
	}

	/**
	 * Whether a folder holds a class file, in either letter case, anywhere below
	 * it.
	 *
	 * @param folder the folder
	 * @return true if it holds one
	 */
	static boolean holdsClassFiles(Path folder) {
		return Files.isDirectory(folder) && filesUnder(folder)
				.anyMatch(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".class"));
	}

	/**
	 * Every regular file below a folder.
	 *
	 * @param folder the folder
	 * @return the files
	 */
	private static Stream<Path> filesUnder(Path folder) {
		try (Stream<Path> walk = Files.walk(folder)) {
			return walk.filter(Files::isRegularFile).toList().stream();
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}
}
