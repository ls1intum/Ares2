package de.tum.cit.ase.ares.api.util;

//<editor-fold desc="Import">

import static de.tum.cit.ase.ares.api.localization.Messages.localized;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.util.JsonParserDelegate;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLParser;
import com.opencsv.CSVParser;
import com.opencsv.CSVParserBuilder;
import com.opencsv.CSVReader;
import com.opencsv.CSVReaderBuilder;
import com.opencsv.exceptions.CsvException;
//</editor-fold>

/**
 * Utility class providing file-related operations such as copying files,
 * reading file content, and writing content to files. These methods are
 * intended for use in scenarios where secure and reliable file handling is
 * required.
 */
public final class FileTools {

	private static final Pattern JAR_PATH_PATTERN = Pattern.compile("(?i)^(.*?\\.jar)(?:!|[\\\\/])(.+)$");

	// <editor-fold desc="Constructor">

	/**
	 * A private constructor to prevent instantiation of this utility class.
	 * <p>
	 * Since this is a utility class, it is not intended to be instantiated. The
	 * constructor throws an {@link UnsupportedOperationException} to enforce this
	 * restriction.
	 * </p>
	 */
	private FileTools() {
		throw new UnsupportedOperationException("FileTools is a utility class and should not be instantiated");
	}
	// </editor-fold>

	// <editor-fold desc="Resolve">
	/**
	 * Resolves a sequence of path parts against a base path.
	 * <p>
	 * This method takes a base {@link Path} and a variable number of string
	 * segments, resolving them in order to produce a final {@link Path}. It uses
	 * {@link Path#resolve(String)} to combine the base path with each subsequent
	 * segment.
	 * </p>
	 *
	 * @param path             the base {@link Path} to resolve against.
	 * @param furtherPathParts the additional path segments to append to the base
	 *                         path.
	 * @return the resolved {@link Path} combining the base path and all provided
	 *         segments.
	 * @throws NullPointerException if either {@code path} or
	 *                              {@code furtherPathParts} is null.
	 */
	public static Path resolveOnPath(@Nonnull Path path, @Nonnull String... furtherPathParts) {
		return Stream.of(furtherPathParts).reduce(path, Path::resolve, Path::resolve);
	}

	/**
	 * Resolves the source directory path based on the location of the FileTools
	 * class.
	 * <p>
	 * This method determines the absolute path to the source directory by locating
	 * the compiled FileTools class and navigating to the expected source directory
	 * structure.
	 * </p>
	 *
	 * @return the resolved source directory {@link Path}.
	 * @throws SecurityException if the FileTools class cannot be found or if there
	 *                           is an error converting its location to a URI.
	 */
	private static Path resolveSourceDirectory() {
		try {
			URL url = Class.forName("de.tum.cit.ase.ares.api.util.FileTools").getProtectionDomain().getCodeSource()
					.getLocation();

			Path classesDir = Path.of(url.toURI()).toAbsolutePath().normalize();
			String[] packageParts = "de.tum.cit.ase".split("\\.");
			String[] furtherPathParts = { "ares", "api" };
			return resolveOnPath(classesDir,
					Stream.concat(Arrays.stream(packageParts), Arrays.stream(furtherPathParts)).toArray(String[]::new));
		} catch (ClassNotFoundException | URISyntaxException e) {
			throw new SecurityException(localized("security.file-tools.source.directory.unresolved"), e);
		}
	}

	/**
	 * Resolves a file path within the source directory.
	 * <p>
	 * This method constructs a full {@link Path} by resolving the provided path
	 * segments against the source directory path determined by
	 * {@link #resolveSourceDirectory()}.
	 * </p>
	 *
	 * @param furtherPathParts the additional path segments to append to the source
	 *                         directory path.
	 * @return the resolved {@link Path} within the source directory.
	 * @throws NullPointerException if {@code furtherPathParts} is null.
	 */
	public static Path resolveFileOnSourceDirectory(@Nonnull String... furtherPathParts) {
		return resolveOnPath(resolveSourceDirectory(), furtherPathParts);
	}

	/**
	 * Resolves a file path within a specified target directory.
	 * <p>
	 * This method constructs a full {@link Path} by resolving the provided path
	 * segments against the given target directory path.
	 * </p>
	 *
	 * @param targetPath       the base {@link Path} of the target directory.
	 * @param furtherPathParts the additional path segments to append to the target
	 *                         directory path.
	 * @return the resolved {@link Path} within the specified target directory.
	 * @throws NullPointerException if either {@code targetPath} or
	 *                              {@code furtherPathParts} is null.
	 */
	public static Path resolveFileOnTargetDirectory(@Nonnull Path targetPath, @Nonnull String... furtherPathParts) {
		return resolveOnPath(targetPath, furtherPathParts);
	}
	// </editor-fold>

	// <editor-fold desc="Read">

	/**
	 * The file reading a path opens first: the JAR file a path points into, or the
	 * path itself, which the file system resolves, links before {@code ..}.
	 *
	 * @param path the file, or a JAR file followed by the entry inside it
	 * @return the file opened to read the path
	 */
	@Nonnull
	public static Path fileOpenedToRead(@Nonnull Path path) {
		Matcher jarMatcher = JAR_PATH_PATTERN.matcher(path.normalize().toString());
		return jarMatcher.matches() ? Path.of(jarMatcher.group(1)) : path;
	}

	/**
	 * Opens a file for reading, also when the path points into a JAR file. A plain
	 * path is opened as the file system resolves it, so the file read is the one
	 * {@link #fileOpenedToRead(Path)} names.
	 *
	 * @param path the file, or a JAR file followed by the entry inside it
	 * @return a stream that also closes the JAR file
	 * @throws IOException       if the file cannot be opened
	 * @throws SecurityException if the JAR file has no such entry
	 */
	@Nonnull
	private static InputStream createInputStream(@Nonnull Path path) throws IOException {
		Matcher jarMatcher = JAR_PATH_PATTERN.matcher(path.normalize().toString());
		if (!jarMatcher.matches()) {
			return Files.newInputStream(path);
		}
		JarFile jar = new JarFile(Path.of(jarMatcher.group(1)).toFile());
		try {
			JarEntry entry = jar.getJarEntry(jarMatcher.group(2).replace('\\', '/'));
			if (entry == null) {
				throw new SecurityException(localized("security.file-tools.jar.entry.missing",
						jarMatcher.group(2).replace('\\', '/'), Path.of(jarMatcher.group(1))));
			}
			InputStream entryStream = jar.getInputStream(entry);
			return new FilterInputStream(entryStream) {
				@Override
				public void close() throws IOException {
					// Close the entry stream first, then the backing jar, mirroring the
					// reverse-order close the Guava Closer previously provided. The primary
					// (entry-stream) failure is preserved; a subsequent jar-close failure is
					// attached as a suppressed exception rather than masking it.
					Throwable primary = null;
					try {
						super.close();
					} catch (Throwable closeFailure) {
						primary = closeFailure;
						throw closeFailure;
					} finally {
						if (primary == null) {
							jar.close();
						} else {
							try {
								jar.close();
							} catch (Throwable jarCloseFailure) {
								primary.addSuppressed(jarCloseFailure);
							}
						}
					}
				}
			};
		} catch (Exception e) {
			jar.close();
			throw e;
		}
	}

	/**
	 * Reads a file from the specified path and returns it as a {@link File}.
	 * <p>
	 * If the path contains a {@code .jar} segment followed by an entry path (for
	 * example {@code /opt/lib/app.jar!/config/app.yml} or
	 * {@code /opt/lib/app.jar/config/app.yml}), the entry is extracted to a
	 * temporary file which is deleted on JVM exit, then that temporary {@link File}
	 * is returned.
	 *
	 * @param sourceFilePath The path to the source file to read
	 * @return The {@link File} representing the source file or the extracted JAR
	 *         entry
	 * @throws SecurityException if an error occurs while reading the file
	 */
	public static File readFile(@Nonnull Path sourceFilePath) {
		try {
			String normalised = sourceFilePath.normalize().toString();
			Pattern jarSplit = Pattern.compile("(?i)^(.*?\\.jar)(?:!|[\\\\/])(.+)$");
			Matcher jarMatcher = jarSplit.matcher(normalised);
			if (!jarMatcher.matches()) {
				return sourceFilePath.toFile();
			}
			try (InputStream in = createInputStream(sourceFilePath)) {
				String entryPath = jarMatcher.group(2).replace('\\', '/');
				String entryFileName = Paths.get(entryPath).getFileName().toString();
				String safeBase = entryFileName.replaceAll("[^A-Za-z0-9._]", "_");
				String suffix = "";
				int dot = safeBase.lastIndexOf('.');
				if (dot >= 0) {
					suffix = safeBase.substring(dot);
					safeBase = safeBase.substring(0, dot);
				}
				if (safeBase.length() < 3) {
					safeBase = "ares";
				}
				Path tmp = Files.createTempFile(safeBase + "_", suffix);
				Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
				tmp.toFile().deleteOnExit();
				return tmp.toFile();
			}
		} catch (OutOfMemoryError e) {
			throw new SecurityException(
					"Ares Security Error (Reason: Ares-Code; Stage: Creation): Out of memory while reading content.",
					e);
		} catch (IllegalFormatException e) {
			throw new SecurityException(
					"Ares Security Error (Reason: Ares-Code; Stage: Creation): The content has an illegal format.", e);
		} catch (NullPointerException e) {
			throw new SecurityException(
					"Ares Security Error (Reason: Ares-Code; Stage: Creation): A null pointer was encountered while reading the file.",
					e);
		} catch (UnsupportedOperationException e) {
			throw new SecurityException(
					"Ares Security Error (Reason: Ares-Code; Stage: Creation): An unsupported operation occurred while reading the file.",
					e);
		} catch (IOException e) {
			throw new SecurityException(
					"Ares Security Error (Reason: Ares-Code; Stage: Creation): An I/O error occurred while reading the file.",
					e);
		}
	}

	/**
	 * Reads a YAML file from the specified source file and deserializes it into an
	 * object of the specified type.
	 *
	 * @param sourceFile The YAML file to read
	 * @param valueType  The class type to deserialize the YAML content into
	 * @param <T>        The type of the object to be returned
	 * @return An object of type T deserialized from the YAML file
	 * @throws IOException if an I/O error occurs while reading the file
	 */
	@Nonnull
	public static <T> T readYamlFile(@Nonnull File sourceFile, @Nonnull Class<T> valueType) throws IOException {
		ObjectMapper mapper = new ObjectMapper(new YAMLFactory());
		Path sourcePath = Objects.requireNonNull(sourceFile, "sourceFile must not be null").toPath().toAbsolutePath()
				.normalize();
		Path projectRoot = Objects.requireNonNull(sourcePath.getParent(), "sourceFile must have a parent directory");
		return readYamlFile(sourceFile, valueType, mapper, projectRoot);
	}

	/**
	 * Reads exactly one YAML document with the supplied mapper and expands
	 * placeholders only after parsing.
	 *
	 * @param sourceFile   the YAML file
	 * @param valueType    the target type
	 * @param objectMapper the caller-supplied mapper
	 * @param projectRoot  the explicit project root for placeholder expansion
	 * @param <T>          the target type
	 * @return the bound value
	 * @throws IOException if parsing or binding fails
	 */
	@Nonnull
	public static <T> T readYamlFile(@Nonnull File sourceFile, @Nonnull Class<T> valueType,
			@Nonnull ObjectMapper objectMapper, @Nonnull Path projectRoot) throws IOException {
		File protectedPath = Objects.requireNonNull(sourceFile, "sourceFile must not be null");
		Class<T> protectedValueType = Objects.requireNonNull(valueType, "valueType must not be null");
		ObjectMapper protectedMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
		JsonNode root = readYamlTree(protectedPath, protectedMapper, projectRoot);
		T result = protectedMapper.treeToValue(root, protectedValueType);
		if (result == null) {
			throw JsonMappingException.fromUnexpectedIOE(new IOException(
					"YAML file " + protectedPath + " deserialized to null for type " + protectedValueType.getName()));
		}
		return result;
	}

	/**
	 * Reads exactly one YAML document into a tree and safely expands textual
	 * placeholders.
	 *
	 * @param sourceFile   the YAML file
	 * @param objectMapper the caller-supplied mapper
	 * @param projectRoot  the explicit project root
	 * @return the expanded YAML tree
	 * @throws IOException if parsing fails
	 */
	@Nonnull
	public static JsonNode readYamlTree(@Nonnull File sourceFile, @Nonnull ObjectMapper objectMapper,
			@Nonnull Path projectRoot) throws IOException {
		File protectedPath = Objects.requireNonNull(sourceFile, "sourceFile must not be null");
		ObjectMapper protectedMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
		JsonNode root = readSingleYamlTree(protectedPath, protectedMapper);
		return YamlPlaceholderResolver.expandScalars(root,
				Objects.requireNonNull(projectRoot, "projectRoot must not be null"));
	}

	/**
	 * Binds exactly one YAML document given as bytes, expanding placeholders after
	 * parsing with the given values.
	 *
	 * @param content        the document's bytes
	 * @param valueType      the target type
	 * @param objectMapper   the mapper
	 * @param projectRoot    the project root for placeholders
	 * @param propertyValues the property values placeholders expand to
	 * @param <T>            the target type
	 * @return the bound value
	 * @throws IOException if parsing or binding fails
	 */
	@Nonnull
	public static <T> T readYamlFile(@Nonnull byte[] content, @Nonnull Class<T> valueType,
			@Nonnull ObjectMapper objectMapper, @Nonnull Path projectRoot, @Nonnull Map<String, String> propertyValues)
			throws IOException {
		Class<T> protectedValueType = Objects.requireNonNull(valueType, "valueType must not be null");
		ObjectMapper protectedMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
		T result = protectedMapper.treeToValue(readYamlTree(content, protectedMapper, projectRoot, propertyValues),
				protectedValueType);
		if (result == null) {
			throw JsonMappingException.fromUnexpectedIOE(
					new IOException("YAML content deserialized to null for type " + protectedValueType.getName()));
		}
		return result;
	}

	/**
	 * Reads exactly one YAML document, given as bytes, into a tree and safely
	 * expands textual placeholders, as
	 * {@link #readYamlTree(File, ObjectMapper, Path)} does for a file.
	 *
	 * @param content        the YAML document's bytes
	 * @param objectMapper   the caller-supplied mapper
	 * @param projectRoot    the explicit project root
	 * @param propertyValues the system property values placeholders expand to
	 * @return the expanded YAML tree
	 * @throws IOException if parsing fails
	 */
	@Nonnull
	public static JsonNode readYamlTree(@Nonnull byte[] content, @Nonnull ObjectMapper objectMapper,
			@Nonnull Path projectRoot, @Nonnull Map<String, String> propertyValues) throws IOException {
		ObjectMapper protectedMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
		JsonNode root;
		try (InputStream inputStream = new ByteArrayInputStream(
				Objects.requireNonNull(content, "content must not be null"))) {
			root = readSingleYamlTree(inputStream, protectedMapper);
		}
		return YamlPlaceholderResolver.expandScalars(root,
				Objects.requireNonNull(projectRoot, "projectRoot must not be null"), propertyValues);
	}

	/**
	 * Reads exactly one YAML document from a file, or from an entry of a JAR file,
	 * into a tree.
	 *
	 * @param sourceFile   the YAML file
	 * @param objectMapper the caller-supplied mapper
	 * @return the tree
	 * @throws IOException if the file cannot be read or parsed
	 */
	@Nonnull
	private static JsonNode readSingleYamlTree(@Nonnull File sourceFile, @Nonnull ObjectMapper objectMapper)
			throws IOException {
		try (InputStream inputStream = createInputStream(sourceFile.toPath())) {
			return readSingleYamlTree(inputStream, objectMapper);
		}
	}

	/**
	 * Reads exactly one YAML document from a stream into a tree, refusing an empty
	 * document, a second one and an alias.
	 *
	 * @param inputStream  the document, closed by the caller
	 * @param objectMapper the caller-supplied mapper
	 * @return the tree
	 * @throws IOException if parsing fails or the document count is not one
	 */
	@Nonnull
	private static JsonNode readSingleYamlTree(@Nonnull InputStream inputStream, @Nonnull ObjectMapper objectMapper)
			throws IOException {
		try (JsonParser parser = new AliasRefusingParser(objectMapper.getFactory().createParser(inputStream))) {
			JsonNode root = objectMapper.readTree(parser);
			if (root == null || root.isNull()) {
				throw JsonMappingException.from(parser, localized("security.file-tools.yaml.root.null"));
			}
			JsonToken trailingToken = parser.nextToken();
			if (trailingToken != null) {
				throw JsonMappingException.from(parser, localized("security.file-tools.yaml.multiple.documents"));
			}
			return root;
		}
	}

	/**
	 * Refuses a YAML alias such as {@code *name}. The tree reader would take it for
	 * the text {@code name}, so a policy would silently govern something else.
	 */
	private static final class AliasRefusingParser extends JsonParserDelegate {

		/**
		 * Wraps the parser of one document.
		 *
		 * @param parser the parser
		 */
		AliasRefusingParser(@Nonnull JsonParser parser) {
			super(parser);
		}

		/**
		 * Reads the next token.
		 *
		 * @return the token, or null at the end
		 * @throws IOException if parsing fails or the token is an alias
		 */
		@Override
		public JsonToken nextToken() throws IOException {
			JsonToken token = super.nextToken();
			if (delegate instanceof YAMLParser yaml && yaml.isCurrentAlias()) {
				throw new JsonParseException(this, localized("security.file-tools.yaml.alias", getText()),
						currentTokenLocation());
			}
			return token;
		}
	}

	/**
	 * Reads a CSV file and returns its content as a list of string lists.
	 *
	 * @param sourceFile The CSV file to read
	 * @return A list of string lists representing the rows and columns of the CSV
	 *         file
	 * @throws IOException  if an I/O error occurs while reading the file
	 * @throws CsvException if a parsing error occurs while processing the CSV
	 *                      content
	 */
	public static List<List<String>> readCSVFile(@Nonnull File sourceFile) throws IOException, CsvException {
		CSVParser csvParserBuilder = new CSVParserBuilder().withSeparator(',').withQuoteChar('"').build();
		try (CSVReader csvReaderBuilder = new CSVReaderBuilder(new java.io.InputStreamReader(
				new java.io.FileInputStream(sourceFile), java.nio.charset.StandardCharsets.UTF_8))
						.withCSVParser(csvParserBuilder).withSkipLines(1).build()) {
			List<String[]> csvRowList = csvReaderBuilder.readAll();
			return csvRowList.stream().map(Arrays::asList).toList();
		}
	}

	/**
	 * Reads distinct, non-empty method names, excluding comment lines, from a
	 * source file.
	 *
	 * @param sourceFile the file to read.
	 * @return the method names it lists.
	 */
	public static Set<String> readMethodsFile(@Nonnull File sourceFile) {
		try {
			String fileContent = Files.readString(sourceFile.toPath(), StandardCharsets.UTF_8);
			String normalizedContent = fileContent.replace("\r\n", "\n").replace("\r", "\n");
			List<String> methods = Arrays.stream(normalizedContent.split("\n")).map(String::strip)
					.filter(str -> !str.isEmpty() && !str.startsWith("#")).toList();
			return new HashSet<>(methods);
		} catch (IOException e) {
			throw new SecurityException(localized("security.file-tools.read.content.failure"), e);
		} catch (OutOfMemoryError e) {
			throw new SecurityException(
					"Ares Security Error (Reason: Ares-Code; Stage: Creation): Out of memory while reading content.",
					e);
		}
	}

	/**
	 * Reads the content of a sourceFile and returns it as a list of strings.
	 *
	 * @param sourceFile The sourceFile to read
	 * @return a list of strings representing the content of the sourceFile
	 * @throws IOException if an I/O error occurs while reading the file
	 */
	public static List<String> readRuleFile(@Nonnull File sourceFile) throws IOException {
		return Files.readAllLines(sourceFile.toPath(), StandardCharsets.UTF_8);
	}
	// </editor-fold>

	// <editor-fold desc="Write">

	/**
	 * Writes the specified content to a file at the given target path.
	 * <p>
	 * This method attempts to write the provided content to the file located at
	 * {@code targetPath}. It accepts optional {@link java.nio.file.OpenOption}
	 * parameters to customize the write operation, such as
	 * {@link StandardOpenOption#CREATE} or
	 * {@link StandardOpenOption#TRUNCATE_EXISTING}.
	 * </p>
	 *
	 * @param targetPath the path to the target file where the content will be
	 *                   written.
	 * @param content    the content to write to the file.
	 * @param options    optional {@link java.nio.file.OpenOption} parameters to
	 *                   customize the write operation.
	 * @return the path to the file that was written.
	 * @throws SecurityException if an error occurs during the write operation,
	 *                           including invalid arguments, I/O errors, null
	 *                           pointers, or unsupported operations.
	 */
	private static File writeFile(Path targetPath, String content, java.nio.file.OpenOption... options) {
		try {
			return Files.writeString(targetPath, content, options).toFile();
		} catch (IllegalArgumentException e) {
			throw new SecurityException(
					"Ares Security Error (Reason: Ares-Code; Stage: Creation): An illegal argument was given for writing the target file.",
					e);
		} catch (IOException e) {
			throw new SecurityException(
					"Ares Security Error (Reason: Ares-Code; Stage: Creation): An I/O error occurred while writing the target file.",
					e);
		} catch (NullPointerException e) {
			throw new SecurityException(
					"Ares Security Error (Reason: Ares-Code; Stage: Creation): A null pointer was encountered while writing the target file.",
					e);
		} catch (UnsupportedOperationException e) {
			throw new SecurityException(
					"Ares Security Error (Reason: Ares-Code; Stage: Creation): An unsupported operation occurred while writing the target file.",
					e);
		}
	}
	// </editor-fold>

	// <editor-fold desc="Copy">

	/**
	 * Copies a list of files to a specified target directory.
	 * <p>
	 * This method iterates over the provided list of source file paths, copying
	 * each file to the specified target directory. It handles various exceptions
	 * that might occur during the copy process, wrapping them in a
	 * {@link SecurityException}.
	 * </p>
	 *
	 * @param sourceFilePaths a {@link List} of {@link Path} objects representing
	 *                        the source files to copy.
	 * @param targetFilePaths a {@link List} of {@link Path} objects representing
	 *                        the target paths for the copied files.
	 * @return a {@link List} of {@link Path} objects representing the paths of the
	 *         copied files.
	 * @throws SecurityException if an error occurs during the file copy process.
	 */
	public static List<Path> copyFiles(List<Path> sourceFilePaths, List<Path> targetFilePaths) {
		return IntStream.range(0, sourceFilePaths.size()).mapToObj(i -> {
			try {
				Path parentPath = targetFilePaths.get(i).getParent();
				if (parentPath != null && !Files.exists(parentPath)) {
					Files.createDirectories(parentPath);
				}
				Files.copy(FileTools.readFile(sourceFilePaths.get(i)).toPath(), targetFilePaths.get(i),
						StandardCopyOption.REPLACE_EXISTING);
			} catch (InvalidPathException e) {
				throw new SecurityException(
						"Ares Security Error (Reason: Ares-Code; Stage: Creation): An invalid path was given while copying a file.",
						e);
			} catch (UnsupportedOperationException e) {
				throw new SecurityException(
						"Ares Security Error (Reason: Ares-Code; Stage: Creation): An unsupported operation occurred while copying a file.",
						e);
			} catch (FileAlreadyExistsException e) {
				throw new SecurityException(
						"Ares Security Error (Reason: Ares-Code; Stage: Creation): A file already exists at the target location.",
						e);
			} catch (IOException e) {
				throw new SecurityException(
						"Ares Security Error (Reason: Ares-Code; Stage: Creation): An I/O error occurred while copying a file.",
						e);
			}
			return targetFilePaths.get(i);
		}).toList();
	}

	/**
	 * Copies Java files, formats the content, and writes it to the target
	 * directory.
	 * <p>
	 * This method copies files from the source to the target and formats the copied
	 * files' content based on the provided format values.
	 * </p>
	 *
	 * @param sourceFilePaths the source file paths.
	 * @param targetFilePaths the target file paths.
	 * @param formatValues    the format values for formatting the files.
	 * @return a list of copied paths.
	 * @throws SecurityException if an error occurs during the process.
	 */
	public static List<Path> copyAndFormatFSFiles(List<Path> sourceFilePaths, List<Path> targetFilePaths,
			List<String[]> formatValues) {
		List<Path> copiedFiles = copyFiles(sourceFilePaths, targetFilePaths);

		// Skip formatting for localization resource files (*.properties)
		List<Path> filesToFormat = copiedFiles.stream().filter(p -> !p.toString().contains("localization"))
				.filter(p -> !p.toString().endsWith(".properties")).toList();

		formatFSFiles(filesToFormat, formatValues);

		return copiedFiles;
	}

	/**
	 * Copies files from source to target and formats their content by replacing
	 * placeholders and applying format values.
	 * <p>
	 * This method first copies the files from the specified source paths to the
	 * target paths. After copying, it formats the content of each copied file by
	 * replacing specified placeholders with "%s" and then applying the provided
	 * format values using {@link String#format(String, Object...)}.
	 * </p>
	 *
	 * @param sourceFilePaths   the list of source file paths to copy.
	 * @param targetFilePaths   the list of target file paths where the files will
	 *                          be copied.
	 * @param placeholderValues a list of string arrays, where each array contains
	 *                          placeholders to be replaced in the corresponding
	 *                          file.
	 * @param formatValues      a list of string arrays, where each array contains
	 *                          values to be injected into the format specifiers in
	 *                          the corresponding file.
	 * @return a list of paths representing the copied and formatted files.
	 * @throws SecurityException if an error occurs during file copying or
	 *                           formatting.
	 */
	public static List<Path> copyAndFormatNonFSFiles(List<Path> sourceFilePaths, List<Path> targetFilePaths,
			List<String[]> placeholderValues, List<String[]> formatValues) {
		List<Path> copiedFiles = copyFiles(sourceFilePaths, targetFilePaths);
		formatNonFSFiles(copiedFiles, placeholderValues, formatValues);
		return copiedFiles;
	}
	// </editor-fold>

	// <editor-fold desc="Format">

	/**
	 * Fills a copied template's format specifiers with its values.
	 *
	 * @param template     the template text
	 * @param values       the values for its specifiers
	 * @param pathForError the file named if formatting fails
	 * @return the filled text
	 */
	private static String formatTemplate(String template, String[] values, Path pathForError) {
		try {
			return String.format(template, (Object[]) values);
		} catch (IllegalFormatException e) {
			throw new SecurityException("Ares Security Error (Reason: Ares-Code; Stage: Creation): The file "
					+ pathForError.toAbsolutePath() + " has an illegal format.", e);
		}
	}

	/**
	 * Formats files by applying format values to their content.
	 * <p>
	 * This method reads the content of each file, applies the corresponding format
	 * values using {@link String#format(String, Object...)}, and writes the
	 * formatted content back to the file.
	 * </p>
	 *
	 * @param formatValues the format values for formatting the files.
	 * @throws SecurityException if an error occurs during the formatting process.
	 */
	private static void formatFSFiles(List<Path> targetFilePaths, List<String[]> formatValues) {
		IntStream.range(0, targetFilePaths.size()).forEach(i -> {
			Path target = targetFilePaths.get(i);
			try {
				String template = Files.readString(FileTools.readFile(target).toPath(), StandardCharsets.UTF_8);
				String formatted = formatTemplate(template, formatValues.get(i), target);
				writeFile(target, formatted, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
			} catch (IOException e) {
				throw new SecurityException(localized("file.tools.format.file.failed", target), e);
			}
		});
	}

	private static String processPlaceholdersAndFormat(String content, String[] placeholderValues,
			String[] formatValues, Path pathForError) {
		String[] values = (formatValues != null) ? formatValues : new String[0];
		String[] placeholders = (placeholderValues != null) ? placeholderValues : new String[0];
		// Fail fast on a count mismatch instead of silently truncating with Math.min:
		// truncation would leave unresolved placeholders in the generated runtime file.
		if (placeholders.length != values.length) {
			throw new SecurityException(localized("file.tools.placeholder.count.mismatch", pathForError));
		}
		String result = content;
		for (int i = 0; i < placeholders.length; i++) {
			String placeholder = placeholders[i];
			if (placeholder != null && !placeholder.isEmpty()) {
				result = result.replace(placeholder, values[i]);
			}
		}
		return result;
	}

	/**
	 * Replaces custom placeholders with "%s" and then formats files using the
	 * provided values.
	 * <p>
	 * For each target file, all occurrences of the corresponding placeholders (from
	 * {@code placeholderValues}) are replaced literally with "%s". After
	 * replacement, the method validates that the number of "%s" occurrences equals
	 * the number of format values for that file. If the counts mismatch, a
	 * {@link SecurityException} is thrown.
	 * </p>
	 *
	 * @param targetFilePaths   the target files to process.
	 * @param placeholderValues per-file arrays of placeholder literals to be
	 *                          replaced with "%s".
	 * @param formatValues      per-file arrays of values to inject via
	 *                          {@link String#format(String, Object...)}.
	 * @throws SecurityException if IO fails or placeholder count does not match
	 *                           format values count.
	 */
	private static void formatNonFSFiles(List<Path> targetFilePaths, List<String[]> placeholderValues,
			List<String[]> formatValues) {
		IntStream.range(0, targetFilePaths.size()).forEach(i -> {
			Path targetPath = targetFilePaths.get(i);
			try {
				String content = Files.readString(FileTools.readFile(targetPath).toPath(), StandardCharsets.UTF_8);
				String[] perFilePlaceholders = (placeholderValues != null && placeholderValues.size() > i)
						? placeholderValues.get(i)
						: null;
				String[] values = (formatValues != null && formatValues.size() > i && formatValues.get(i) != null)
						? formatValues.get(i)
						: new String[0];
				String formatted = processPlaceholdersAndFormat(content, perFilePlaceholders, values, targetPath);
				writeFile(targetPath, formatted, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
			} catch (IOException e) {
				throw new SecurityException(localized("file.tools.process.format.file.failed", targetPath), e);
			}
		});
	}

	/**
	 * Generates an array of package name strings.
	 * <p>
	 * This method creates an array containing multiple copies of the provided
	 * package name. The length of the array is determined by the
	 * {@code numberOfEntries} parameter.
	 * </p>
	 *
	 * @param packageName     the package name to be repeated in the array.
	 * @param numberOfEntries the number of times the package name should be
	 *                        repeated in the array.
	 * @return a {@link String} array where each element is the provided package
	 *         name.
	 */
	public static String[] generatePackageNameArray(String packageName, int numberOfEntries) {
		return IntStream.range(0, numberOfEntries).mapToObj(i -> packageName).toArray(String[]::new);
	}
	// </editor-fold>

	// <editor-fold desc="Three Parted Java File">

	/**
	 * Writes a file containing the supplied header, body and footer.
	 *
	 * @param sourceHeaderPath the file holding the header.
	 * @param sourceBody       the body text.
	 * @param sourceFooterPath the file holding the footer.
	 * @param target           the file to write.
	 * @return the path of the written file.
	 */
	public static Path createThreePartedFile(Path sourceHeaderPath, String sourceBody, Path sourceFooterPath,
			Path target) {
		try {
			return writeThreePartedFile(readTemplate(sourceHeaderPath), sourceBody, readTemplate(sourceFooterPath),
					target);
		} catch (IOException e) {
			throw new SecurityException(localized("security.file-tools.read.content.failure"), e);
		}
	}

	/**
	 * Writes a file from a header and a footer template and a body between them.
	 * Only the header and the footer are passed through
	 * {@link String#format(String, Object...)} with {@code formatValues}. The body
	 * is written as it stands, because it holds values from the security policy,
	 * such as file paths, in which a percent sign must keep its plain meaning.
	 *
	 * @param sourceHeaderPath the file holding the header template.
	 * @param sourceBody       the body text, written unchanged.
	 * @param sourceFooterPath the file holding the footer template.
	 * @param target           the file to write.
	 * @param formatValues     the values for the format specifiers of the header
	 *                         and the footer.
	 * @return the path of the written file.
	 * @throws SecurityException if a template cannot be read or is not a valid
	 *                           format string.
	 */
	public static Path createThreePartedFormatStringFile(Path sourceHeaderPath, String sourceBody,
			Path sourceFooterPath, Path target, String[] formatValues) {
		try {
			String header = formatTemplate(readTemplate(sourceHeaderPath), formatValues, sourceHeaderPath);
			String footer = formatTemplate(readTemplate(sourceFooterPath), formatValues, sourceFooterPath);
			return writeThreePartedFile(header, sourceBody, footer, target);
		} catch (IOException e) {
			throw new SecurityException(localized("file.tools.create.format.file.failed", target), e);
		}
	}

	/**
	 * Reads a template file as UTF-8 text.
	 *
	 * @param templatePath the template file, on the class path or the file system.
	 * @return the text of the template.
	 * @throws IOException if the file cannot be read.
	 */
	private static String readTemplate(Path templatePath) throws IOException {
		return Files.readString(FileTools.readFile(templatePath).toPath(), StandardCharsets.UTF_8);
	}

	/**
	 * Joins header, body and footer with line breaks and writes them to the target,
	 * creating its folder first if needed.
	 *
	 * @param header the header text.
	 * @param body   the body text.
	 * @param footer the footer text.
	 * @param target the file to write.
	 * @return the path of the written file.
	 */
	private static Path writeThreePartedFile(String header, String body, String footer, Path target) {
		String fileContent = String.join("\n", List.of(header, body, footer));
		Path targetParent = target.getParent();
		Path fullTargetPath = (targetParent == null) ? target : targetParent.resolve(target.getFileName());
		if (targetParent != null && !Files.exists(targetParent)) {
			try {
				Files.createDirectories(targetParent);
			} catch (IOException e) {
				throw new SecurityException(
						localized("security.file-tools.create.target.directory.failed", targetParent), e);
			}
		}
		return FileTools
				.writeFile(fullTargetPath, fileContent, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)
				.toPath();
	}

	/**
	 * Reads a Phobos configuration file and returns its content as a list of lists
	 * of strings.
	 * <p>
	 * Each line in the configuration file is expected to contain exactly three
	 * tokens separated by whitespace.
	 * </p>
	 *
	 * @param sourceCFGPath the path to the configuration file.
	 * @return a list of lists, where each inner list contains three tokens from a
	 *         line in the configuration file.
	 * @throws IOException if an I/O error occurs while reading the file.
	 */
	public static List<List<String>> readCFGFile(Path sourceCFGPath) throws IOException {
		return Files.lines(sourceCFGPath).map(String::trim).filter(line -> !line.isEmpty())
				.map(line -> List.of(line.split("\\s+"))).peek(parts -> {
					if (parts.size() != 3) {
						throw new IllegalArgumentException(
								"Invalid cfg format (expected exactly 3 tokens per line): " + parts);
					}
				}).collect(Collectors.toList());
	}
	// </editor-fold>
}
