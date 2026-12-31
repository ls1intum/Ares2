package de.tum.cit.ase.ares.api.securitytest.java;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import com.tngtech.archunit.ArchConfiguration;
import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.Location;

/**
 * Finds code of the tests that JUnit runs before Ares could refuse a single
 * test, such as an extension's own setup. It could start refused student code.
 * Only class files are read, so nothing of them runs. Precompile copies this
 * class into the exercise beside {@link PrecompileGuard}.
 */
final class PrecompileEarlyTestCode {

	/** Where JUnit's own classes lie, which run no code of the exercise. */
	private static final String JUNIT = "org.junit.";

	/** The JUnit annotations that take effect before a single test can fail. */
	private static final String JUPITER_API = "org.junit.jupiter.api.";

	/** Annotations that always lead to code of the tests. */
	private static final Set<String> RUNNING_TEST_CODE = Set.of("org.junit.jupiter.api.extension.RegisterExtension",
			"org.junit.jupiter.api.condition.EnabledIf", "org.junit.jupiter.api.condition.DisabledIf");

	/** Annotations that make JUnit initialise a class when its field is static. */
	private static final Set<String> INITIALISING = Set.of("org.junit.jupiter.api.io.TempDir",
			"org.junit.jupiter.api.AutoClose");

	/** ArchUnit's settings for how far it looks up annotations and superclasses. */
	private static final List<String> LOOK_UPS = List.of(
			"import.dependencyResolutionProcess.maxIterationsForAnnotationTypes",
			"import.dependencyResolutionProcess.maxIterationsForSupertypes");

	/** Where the copied Ares classes lie, which are no tests of the instructor. */
	private static final String COPIED_CLASSES = "de.tum.cit.ase.ares.api".replace('.', '/') + "/";

	/** Prevents instantiation: this class only reads class files. */
	private PrecompileEarlyTestCode() {
		throw new IllegalStateException("PrecompileEarlyTestCode is a utility class and should not be instantiated");
	}

	/**
	 * Whether a class in a folder of the class path brings such code. A folder that
	 * cannot be read counts as if it did.
	 *
	 * @return false only when no class does
	 */
	static boolean mayExist() {
		try {
			List<Path> folders = foldersAmong(
					Collections.list(PrecompileEarlyTestCode.class.getClassLoader().getResources("")));
			return folders.isEmpty() || ArchConfiguration
					.withThreadLocalScope((Function<ArchConfiguration, Boolean>) settings -> isIn(folders, settings));
		} catch (IOException | URISyntaxException | RuntimeException unreadable) {
			return true;
		}
	}

	/**
	 * The folders among the roots of the class path. Java 17 names an archive for
	 * several Java versions there too, such as one JUnit 6 needs. Archives are left
	 * out, since {@link PrecompileGuard} lets no test in one fail alone.
	 *
	 * @param roots the roots
	 * @return the folders
	 * @throws URISyntaxException if the address of one is malformed
	 */
	@Nonnull
	static List<Path> foldersAmong(@Nonnull List<URL> roots) throws URISyntaxException {
		List<Path> folders = new ArrayList<>();
		for (URL root : roots) {
			if ("file".equals(root.getProtocol())) {
				folders.add(Path.of(root.toURI()));
			}
		}
		return folders;
	}

	/**
	 * Whether a class in one of the folders, or one it extends, brings such code.
	 * Superclasses and annotations are looked up in the libraries too, which the
	 * exercise's own ArchUnit settings leave out.
	 *
	 * @param folders  the folders
	 * @param settings the ArchUnit settings that hold for this look-up only
	 * @return true when one does
	 */
	private static boolean isIn(@Nonnull List<Path> folders, @Nonnull ArchConfiguration settings) {
		settings.unsetClassResolver();
		settings.setResolveMissingDependenciesFromClassPath(true);
		LOOK_UPS.forEach(lookUp -> settings.setProperty(lookUp, "-1"));
		Set<String> seen = new HashSet<>();
		Deque<JavaClass> open = new ArrayDeque<>();
		new ClassFileImporter().withImportOption(PrecompileEarlyTestCode::isOfTheExercise).importPaths(folders)
				.forEach(open::add);
		while (!open.isEmpty()) {
			JavaClass type = open.remove();
			if (!seen.add(type.getName())) {
				continue;
			}
			if (isAnnotatedForEarlyCode(type)) {
				return true;
			}
			open.addAll(type.getAllRawInterfaces());
			type.getAllRawSuperclasses().stream().filter(superclass -> !seen.contains(superclass.getName()))
					.forEach(superclass -> open.addAll(withItsMembers(superclass)));
		}
		return false;
	}

	/**
	 * A superclass and the classes inside it, whose tests a subclass inherits.
	 *
	 * @param superclass the superclass
	 * @return the class, and those inside it unless it is one of Java or JUnit
	 */
	@Nonnull
	private static List<JavaClass> withItsMembers(@Nonnull JavaClass superclass) {
		List<JavaClass> found = new ArrayList<>(List.of(superclass));
		String name = superclass.getName();
		if (!name.startsWith("java.") && !name.startsWith(JUNIT)) {
			new ClassFileImporter().importPackages(superclass.getPackageName()).stream()
					.filter(type -> type.getName().startsWith(name + "$")).forEach(found::add);
		}
		return found;
	}

	/**
	 * Whether a class file is no copied Ares class.
	 *
	 * @param file the class file
	 * @return true for every other class
	 */
	private static boolean isOfTheExercise(@Nonnull Location file) {
		return !file.contains("/" + COPIED_CLASSES);
	}

	/**
	 * Whether an annotation on a class, or on a field, method or parameter of it,
	 * leads to such code.
	 *
	 * @param type the class
	 * @return true when one does
	 */
	private static boolean isAnnotatedForEarlyCode(@Nonnull JavaClass type) {
		return leadsToEarlyCode(type.getAnnotations()) || type.getFields().stream().anyMatch(field -> isEarly(field))
				|| type.getCodeUnits().stream().anyMatch(method -> isEarly(method));
	}

	/**
	 * Whether a field leads to such code. For some static fields JUnit initialises
	 * the class.
	 *
	 * @param field the field
	 * @return true when an annotation there does
	 */
	private static boolean isEarly(@Nonnull JavaField field) {
		return leadsToEarlyCode(field.getAnnotations()) || field.getModifiers().contains(JavaModifier.STATIC)
				&& INITIALISING.stream().anyMatch(field::isMetaAnnotatedWith);
	}

	/**
	 * Whether a method or a parameter of it leads to such code.
	 *
	 * @param method the method or constructor
	 * @return true when an annotation there does
	 */
	private static boolean isEarly(@Nonnull JavaCodeUnit method) {
		return leadsToEarlyCode(method.getAnnotations())
				|| method.getParameters().stream().anyMatch(parameter -> leadsToEarlyCode(parameter.getAnnotations()));
	}

	/**
	 * Whether one of some annotations, or an annotation they carry themselves,
	 * does.
	 *
	 * @param annotations the annotations
	 * @return true when one leads to code of the tests
	 */
	private static boolean leadsToEarlyCode(@Nonnull Collection<? extends JavaAnnotation<?>> annotations) {
		return annotations.stream().anyMatch(annotation -> leadsToEarlyCode(annotation, new HashSet<>()));
	}

	/**
	 * Whether an annotation leads to code of the tests, itself or through those on
	 * its own type.
	 *
	 * @param annotation the annotation
	 * @param seen       the types looked at before, since annotations can carry
	 *                   each other
	 * @return true when it does
	 */
	private static boolean leadsToEarlyCode(@Nonnull JavaAnnotation<?> annotation, @Nonnull Set<String> seen) {
		String name = annotation.getRawType().getName();
		if (RUNNING_TEST_CODE.contains(name) || name.startsWith(JUPITER_API)
				&& annotation.getProperties().values().stream().anyMatch(PrecompileEarlyTestCode::namesTestCode)) {
			return true;
		}
		return seen.add(name)
				&& annotation.getRawType().getAnnotations().stream().anyMatch(own -> leadsToEarlyCode(own, seen));
	}

	/**
	 * Whether a value of a JUnit annotation is a class outside JUnit, or holds one.
	 *
	 * @param value the value
	 * @return true when it does
	 */
	private static boolean namesTestCode(Object value) {
		if (value instanceof Object[] values) {
			return Stream.of(values).anyMatch(PrecompileEarlyTestCode::namesTestCode);
		}
		if (value instanceof JavaAnnotation<?> nested) {
			return leadsToEarlyCode(nested, new HashSet<>());
		}
		return value instanceof JavaClass named && !named.getName().startsWith(JUNIT);
	}
}
