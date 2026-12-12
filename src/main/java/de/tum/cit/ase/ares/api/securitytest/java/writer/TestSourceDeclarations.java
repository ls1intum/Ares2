package de.tum.cit.ase.ares.api.securitytest.java.writer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.AnnotationDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.nodeTypes.NodeWithImplements;
import com.github.javaparser.ast.type.ClassOrInterfaceType;

import de.tum.cit.ase.ares.api.localization.Messages;

/**
 * The classes declared in an exercise's test sources, read with a Java parser,
 * so a check that a class or method exists looks at real declarations rather
 * than at text that merely looks like one, such as a comment or a call.
 *
 * @since 2.3.0
 * @author Luka Petrovic
 */
final class TestSourceDeclarations {

	/** The test source root every name is resolved below. */
	@Nonnull
	private final Path testFolderPath;

	/** Reads test sources at the exercise's language level. */
	@Nonnull
	private final JavaParser parser;

	/** Each source file parsed so far, so a file is read once. */
	@Nonnull
	private final Map<Path, CompilationUnit> parsedFiles = new HashMap<>();

	/** Declarations keyed by the names written in their Java packages. */
	@Nonnull
	private final Map<String, TypeDeclaration<?>> declarations = new HashMap<>();

	/** Whether the test source root has already been indexed. */
	private boolean indexed;

	/**
	 * Creates the declarations of one test source root.
	 *
	 * @param testFolderPath the test source root.
	 * @param languageLevel  the Java version the exercise compiles for.
	 */
	TestSourceDeclarations(@Nonnull Path testFolderPath, @Nonnull ParserConfiguration.LanguageLevel languageLevel) {
		this.testFolderPath = Objects.requireNonNull(testFolderPath, "testFolderPath must not be null");
		this.parser = new JavaParser(new ParserConfiguration()
				.setLanguageLevel(Objects.requireNonNull(languageLevel, "languageLevel must not be null")));
	}

	/**
	 * Finds a class by its declared canonical name. Every top-level declaration in
	 * each correctly placed source file is indexed, including secondary types.
	 *
	 * @param canonicalName the name with dots only, such as
	 *                      {@code pkg.Outer.Inner}.
	 * @return the class, or empty when no file and nesting match
	 * @throws SecurityException naming a source that cannot be read or parsed
	 */
	@Nonnull
	Optional<TypeDeclaration<?>> findClass(@Nonnull String canonicalName) {
		indexSources();
		return Optional.ofNullable(declarations.get(canonicalName));
	}

	/**
	 * Reads correctly placed test sources once and indexes their declared types.
	 */
	private void indexSources() {
		if (indexed) {
			return;
		}
		try (Stream<Path> files = Files.walk(testFolderPath)) {
			files.filter(file -> Files.isRegularFile(file) && file.toString().endsWith(".java")).sorted()
					.forEach(this::indexFile);
		} catch (IOException unreadable) {
			throw new SecurityException(
					Messages.localized("security.writer.hidden.tests.unparsable", testFolderPath.toString()),
					unreadable);
		}
		indexed = true;
	}

	/** Adds every top-level and member type from one correctly placed source. */
	private void indexFile(@Nonnull Path file) {
		CompilationUnit unit = parse(file);
		Path declaredFolder = unit.getPackageDeclaration().map(pkg -> Path.of(pkg.getNameAsString().replace('.', '/')))
				.orElse(Path.of(""));
		Path actualFolder = file.getParent();
		if (actualFolder == null
				|| !testFolderPath.resolve(declaredFolder).normalize().equals(actualFolder.normalize())) {
			return;
		}
		unit.getTypes().forEach(this::indexType);
	}

	/** Adds a declared type and the member types directly inside it. */
	private void indexType(@Nonnull TypeDeclaration<?> type) {
		type.getFullyQualifiedName().ifPresent(name -> declarations.put(name, type));
		memberClasses(type).forEach(this::indexType);
	}

	/**
	 * The annotations that make a method a JUnit or Ares test, by canonical name,
	 * so a class of the test sources merely named {@code Test} does not count.
	 */
	private static final Set<String> TEST_ANNOTATIONS = Set.of("org.junit.jupiter.api.Test",
			"org.junit.jupiter.params.ParameterizedTest", "org.junit.jupiter.api.RepeatedTest",
			"org.junit.jupiter.api.TestFactory", "org.junit.jupiter.api.TestTemplate",
			"de.tum.cit.ase.ares.api.jupiter.PublicTest", "de.tum.cit.ase.ares.api.jupiter.HiddenTest");

	/**
	 * Whether a class declares a test method of that name or inherits one from a
	 * superclass or interface declared in the test sources. A test method carries a
	 * JUnit or Ares test annotation, or an annotation of the test sources marked
	 * with one. Methods of an enclosing class do not count, and neither does a test
	 * a closer declaration of the same name overrides without being a test.
	 *
	 * @param testClass  the class.
	 * @param methodName the method's name.
	 * @return true when it does
	 */
	boolean hasTestMethod(@Nonnull TypeDeclaration<?> testClass, @Nonnull String methodName) {
		return hasTest(testClass, method -> method.getNameAsString().equals(methodName));
	}

	/**
	 * Whether a class, or a {@code @Nested} class inside it at any depth, declares
	 * or inherits a test method, so a class entry covers at least one test JUnit
	 * runs.
	 *
	 * @param testClass the class an entry names.
	 * @return true when some test falls within the entry
	 */
	boolean hasAnyTest(@Nonnull TypeDeclaration<?> testClass) {
		return hasTest(testClass, method -> true)
				|| memberClasses(testClass).filter(this::isNested).anyMatch(member -> hasAnyTest(member));
	}

	/** The canonical name of the annotation that makes JUnit run an inner class. */
	private static final String NESTED = "org.junit.jupiter.api.Nested";

	/**
	 * Whether a member class carries JUnit's {@code @Nested}, directly or through
	 * an annotation of the test sources, which JUnit needs to run its tests as part
	 * of the enclosing class.
	 *
	 * @param member the member class.
	 * @return true when it does
	 */
	private boolean isNested(@Nonnull TypeDeclaration<?> member) {
		return member.getAnnotations().stream()
				.anyMatch(annotation -> marks(annotation, member, NESTED, new HashSet<>()));
	}

	/**
	 * Whether a class declares a test method a filter accepts, or inherits one from
	 * a superclass or interface declared in the test sources that no declaration of
	 * a class between them overrides.
	 *
	 * @param testClass the class.
	 * @param wanted    which methods count.
	 * @return true when it does
	 */
	private boolean hasTest(@Nonnull TypeDeclaration<?> testClass,
			@Nonnull java.util.function.Predicate<MethodDeclaration> wanted) {
		Map<TypeDeclaration<?>, Set<TypeDeclaration<?>>> supertypesOf = new HashMap<>();
		supertypesOf(testClass, supertypesOf);
		return supertypesOf.keySet().stream().anyMatch(type -> type.getMethods().stream().filter(wanted)
				.anyMatch(method -> isTest(method, type) && !isOverridden(method, type, supertypesOf)));
	}

	/**
	 * Every supertype of a class declared in the test sources, at any depth, added
	 * for the class and each of those supertypes.
	 *
	 * @param type         the class.
	 * @param supertypesOf the supertypes found so far, by class, filled in.
	 * @return the class's supertypes
	 */
	@Nonnull
	private Set<TypeDeclaration<?>> supertypesOf(@Nonnull TypeDeclaration<?> type,
			@Nonnull Map<TypeDeclaration<?>, Set<TypeDeclaration<?>>> supertypesOf) {
		Set<TypeDeclaration<?>> known = supertypesOf.get(type);
		if (known != null) {
			return known;
		}
		Set<TypeDeclaration<?>> all = new HashSet<>();
		supertypesOf.put(type, all);
		supertypes(type).stream().map(supertype -> resolve(supertype, type)).flatMap(Optional::stream)
				.forEach(supertype -> {
					all.add(supertype);
					all.addAll(supertypesOf(supertype, supertypesOf));
				});
		return all;
	}

	/**
	 * Whether a class below the one declaring a method, on the way to the test
	 * class, declares a method overriding it, which then runs in its place.
	 *
	 * @param method       the method.
	 * @param declaring    the class declaring it.
	 * @param supertypesOf every class of the hierarchy with its supertypes.
	 * @return true when it is overridden
	 */
	private static boolean isOverridden(@Nonnull MethodDeclaration method, @Nonnull TypeDeclaration<?> declaring,
			@Nonnull Map<TypeDeclaration<?>, Set<TypeDeclaration<?>>> supertypesOf) {
		return supertypesOf.entrySet().stream().filter(entry -> entry.getValue().contains(declaring))
				.anyMatch(entry -> entry.getKey().getMethods().stream()
						.anyMatch(other -> overrides(other, entry.getKey(), method, declaring)));
	}

	/**
	 * Whether a method overrides another: same name and parameter types, neither
	 * private nor static, and a package-private one only from its own package.
	 *
	 * @param other     the method that may override.
	 * @param below     the class declaring it.
	 * @param method    the method that may be overridden.
	 * @param declaring the class declaring that one.
	 * @return true when it does
	 */
	private static boolean overrides(@Nonnull MethodDeclaration other, @Nonnull TypeDeclaration<?> below,
			@Nonnull MethodDeclaration method, @Nonnull TypeDeclaration<?> declaring) {
		return other.getNameAsString().equals(method.getNameAsString()) && isOverridable(other) && isOverridable(method)
				&& parameterTypes(other).equals(parameterTypes(method))
				&& (!isPackagePrivate(method, declaring) || packageOf(below).equals(packageOf(declaring)));
	}

	/**
	 * Whether a method takes part in overriding, so is neither private nor static.
	 *
	 * @param method the method.
	 * @return true when it does
	 */
	private static boolean isOverridable(@Nonnull MethodDeclaration method) {
		return !method.isPrivate() && !method.isStatic();
	}

	/**
	 * The parameter types of a method by simple name, without type arguments, so
	 * {@code java.util.List<String>} and {@code List} compare equal.
	 *
	 * @param method the method.
	 * @return the types in order
	 */
	@Nonnull
	private static List<String> parameterTypes(@Nonnull MethodDeclaration method) {
		return method.getParameters().stream()
				.map(parameter -> parameter.getType().asString().replaceAll("<.*>", "").replaceAll(".*\\.", "")
						+ (parameter.isVarArgs() ? "[]" : ""))
				.toList();
	}

	/**
	 * Whether a method is package-private: declared in a class, not an interface,
	 * without an access modifier.
	 *
	 * @param method    the method.
	 * @param declaring the class declaring it.
	 * @return true when it is
	 */
	private static boolean isPackagePrivate(@Nonnull MethodDeclaration method, @Nonnull TypeDeclaration<?> declaring) {
		boolean inInterface = declaring instanceof ClassOrInterfaceDeclaration declaration && declaration.isInterface();
		return !inInterface && !method.isPublic() && !method.isProtected() && !method.isPrivate();
	}

	/**
	 * The package a class is declared in.
	 *
	 * @param type the class.
	 * @return the package name, empty for the unnamed package
	 */
	@Nonnull
	private static String packageOf(@Nonnull TypeDeclaration<?> type) {
		return type.findCompilationUnit().flatMap(CompilationUnit::getPackageDeclaration)
				.map(declaration -> declaration.getNameAsString()).orElse("");
	}

	/**
	 * Whether a method carries a test annotation, directly or through an annotation
	 * of the test sources.
	 *
	 * @param method    the method.
	 * @param declaring the class that declares it.
	 * @return true when JUnit runs it as a test
	 */
	private boolean isTest(@Nonnull MethodDeclaration method, @Nonnull TypeDeclaration<?> declaring) {
		return method.getAnnotations().stream().anyMatch(annotation -> TEST_ANNOTATIONS.stream()
				.anyMatch(target -> marks(annotation, declaring, target, new HashSet<>())));
	}

	/**
	 * Whether an annotation is a given JUnit or Ares annotation, or one declared in
	 * the test sources that is itself marked with it, at any depth. The name is
	 * looked up like a supertype's, so a declaration of the test sources wins over
	 * a JUnit annotation of the same simple name it shadows.
	 *
	 * @param annotation the annotation as written.
	 * @param context    the declaration it is written on.
	 * @param target     the canonical name of the annotation looked for.
	 * @param seen       the annotation declarations already followed.
	 * @return true when it stands for the target
	 */
	private boolean marks(@Nonnull AnnotationExpr annotation, @Nonnull TypeDeclaration<?> context,
			@Nonnull String target, @Nonnull Set<TypeDeclaration<?>> seen) {
		for (String candidate : candidateNames(annotation.getNameAsString(), context)) {
			Optional<TypeDeclaration<?>> declared = findClass(candidate);
			if (declared.isPresent()) {
				return declared.get() instanceof AnnotationDeclaration declaration && seen.add(declaration)
						&& declaration.getAnnotations().stream()
								.anyMatch(meta -> marks(meta, declaration, target, seen));
			}
			if (target.equals(candidate)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The classes declared directly inside a class.
	 *
	 * @param type the class.
	 * @return its member classes
	 */
	@Nonnull
	private static Stream<TypeDeclaration<?>> memberClasses(@Nonnull TypeDeclaration<?> type) {
		return type.getMembers().stream().filter(TypeDeclaration.class::isInstance)
				.map(member -> (TypeDeclaration<?>) member);
	}

	/**
	 * The superclass and interfaces a class names in its declaration.
	 *
	 * @param type the class.
	 * @return the named supertypes, possibly empty
	 */
	@Nonnull
	private static List<ClassOrInterfaceType> supertypes(@Nonnull TypeDeclaration<?> type) {
		List<ClassOrInterfaceType> supertypes = new ArrayList<>();
		if (type instanceof ClassOrInterfaceDeclaration declaration) {
			supertypes.addAll(declaration.getExtendedTypes());
		}
		if (type instanceof NodeWithImplements<?> implementing) {
			supertypes.addAll(implementing.getImplementedTypes());
		}
		return supertypes;
	}

	/**
	 * Resolves a supertype name to its declaration in the test sources, the way
	 * {@code javac} looks it up: classes nested in the declaring class and its
	 * enclosing classes, single imports, the same package, the name as written,
	 * then wildcard imports. Static imports count too, since they can bring in a
	 * nested class; a name that is not a type in the test sources matches nothing.
	 *
	 * @param supertype the name in the declaration.
	 * @param declaring the class whose declaration names it.
	 * @return the declaration, or empty when it is not in the test sources
	 */
	@Nonnull
	private Optional<TypeDeclaration<?>> resolve(@Nonnull ClassOrInterfaceType supertype,
			@Nonnull TypeDeclaration<?> declaring) {
		String written = supertype.getNameWithScope();
		return candidateNames(written, declaring).stream().map(this::findClass).flatMap(Optional::stream).findFirst();
	}

	/**
	 * The canonical names a written type name may stand for, most specific first. A
	 * single import of the first segment binds it, so the same package and wildcard
	 * imports are then not looked at, as {@code javac} does. A static import binds
	 * only when it names a class of the test sources, since one naming a field or
	 * method imports no type.
	 *
	 * @param written   the name as written, such as {@code Base} or
	 *                  {@code Outer.Base}.
	 * @param declaring the class whose declaration names it.
	 * @return the candidate canonical names
	 */
	@Nonnull
	private List<String> candidateNames(@Nonnull String written, @Nonnull TypeDeclaration<?> declaring) {
		String firstSegment = written.split("\\.", 2)[0];
		String rest = written.substring(firstSegment.length());
		List<String> candidates = new ArrayList<>();
		enclosingClasses(declaring)
				.filter(type -> memberClasses(type).anyMatch(member -> member.getNameAsString().equals(firstSegment)))
				.map(TypeDeclaration::getFullyQualifiedName).flatMap(Optional::stream)
				.forEach(enclosing -> candidates.add(enclosing + "." + written));
		Optional<CompilationUnit> unit = declaring.findCompilationUnit();
		List<ImportDeclaration> imports = unit.<List<ImportDeclaration>>map(CompilationUnit::getImports)
				.orElse(List.of());
		List<ImportDeclaration> singleImports = imports.stream()
				.filter(importDeclaration -> !importDeclaration.isAsterisk())
				.filter(importDeclaration -> importDeclaration.getNameAsString().equals(firstSegment)
						|| importDeclaration.getNameAsString().endsWith("." + firstSegment))
				.toList();
		singleImports.forEach(importDeclaration -> candidates.add(importDeclaration.getNameAsString() + rest));
		if (singleImports.stream().anyMatch(this::importsAType)) {
			return candidates;
		}
		unit.flatMap(CompilationUnit::getPackageDeclaration)
				.ifPresent(packageDeclaration -> candidates.add(packageDeclaration.getNameAsString() + "." + written));
		candidates.add(written);
		imports.stream().filter(ImportDeclaration::isAsterisk)
				.forEach(importDeclaration -> candidates.add(importDeclaration.getNameAsString() + "." + written));
		return candidates;
	}

	/**
	 * Whether a single import brings in a type: every plain one does, a static one
	 * only when it names a class of the test sources rather than a field or method.
	 *
	 * @param importDeclaration the import.
	 * @return true when it binds a type name
	 */
	private boolean importsAType(@Nonnull ImportDeclaration importDeclaration) {
		return !importDeclaration.isStatic() || findClass(importDeclaration.getNameAsString()).isPresent();
	}

	/**
	 * A class followed by every class it is nested in, innermost first.
	 *
	 * @param type the class.
	 * @return the class and its enclosing classes
	 */
	@Nonnull
	private static Stream<TypeDeclaration<?>> enclosingClasses(@Nonnull TypeDeclaration<?> type) {
		return Stream.<Node>iterate(type, Objects::nonNull, node -> node.getParentNode().orElse(null))
				.filter(TypeDeclaration.class::isInstance).map(node -> (TypeDeclaration<?>) node);
	}

	/**
	 * Parses a test source once.
	 *
	 * @param file the source file.
	 * @return its syntax tree
	 * @throws SecurityException naming the file when it cannot be read or parsed
	 */
	@Nonnull
	private CompilationUnit parse(@Nonnull Path file) {
		CompilationUnit known = parsedFiles.get(file);
		if (known != null) {
			return known;
		}
		ParseResult<CompilationUnit> result;
		try {
			result = parser.parse(file);
		} catch (IOException unreadable) {
			throw new SecurityException(Messages.localized("security.writer.hidden.tests.unparsable", file.toString()),
					unreadable);
		}
		CompilationUnit unit = result.getResult().filter(parsed -> result.isSuccessful())
				.orElseThrow(() -> new SecurityException(
						Messages.localized("security.writer.hidden.tests.unparsable", file.toString())));
		parsedFiles.put(file, unit);
		return unit;
	}
}
