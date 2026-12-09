package de.tum.cit.ase.ares.api.architecture.java;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.ase.ares.api.aop.java.instrumentation.pointcut.JavaInstrumentationPointcutDefinitions;

/**
 * Checks that both static lists of file-system methods name every method of
 * {@link SecureDirectoryStream} the way a call reaches it. The interface is
 * generic, so a compiled call names {@code Object} where the source says
 * {@code Path}; an entry naming {@code Path} would never match.
 */
class SecureDirectoryStreamFileSystemRegistrationTest {

	/**
	 * Every method the interface declares itself, each under its erased parameters.
	 *
	 * @return the methods
	 */
	private static List<Method> declaredMethods() {
		return Arrays.stream(SecureDirectoryStream.class.getDeclaredMethods())
				.filter(method -> !method.isSynthetic() && !Modifier.isStatic(method.getModifiers())).toList();
	}

	/**
	 * Tells whether a list has an entry matching the called method.
	 *
	 * @param methodsFile the list
	 * @param actual      the called method, as the analysis names it
	 * @return true if one entry matches
	 */
	private static boolean listed(Path methodsFile, String actual) {
		return ForbiddenMethodMatcher.effectiveMethods(methodsFile).stream()
				.anyMatch(entry -> ForbiddenMethodMatcher.matches(actual, entry));
	}

	/** Every method is in the ArchUnit list under its erased parameters. */
	@Test
	void everyMethodIsInTheArchunitList() {
		for (Method method : declaredMethods()) {
			String actual = SecureDirectoryStream.class.getName() + "." + method.getName() + "(" + Arrays
					.stream(method.getParameterTypes()).map(Class::getTypeName).collect(Collectors.joining(", ")) + ")";
			assertThat(listed(FileHandlerConstants.ARCHUNIT_FILESYSTEM_METHODS, actual)).as(actual).isTrue();
		}
	}

	/** Every method is in the WALA list under its erased descriptor. */
	@Test
	void everyMethodIsInTheWalaList() {
		for (Method method : declaredMethods()) {
			String actual = SecureDirectoryStream.class.getName() + "." + method.getName() + "("
					+ Arrays.stream(method.getParameterTypes())
							.map(SecureDirectoryStreamFileSystemRegistrationTest::descriptor)
							.collect(Collectors.joining())
					+ ")";
			assertThat(listed(FileHandlerConstants.WALA_FILESYSTEM_METHODS, actual)).as(actual).isTrue();
		}
	}

	/**
	 * A compiled call on a stream of paths names the method with {@code Object},
	 * and the list matches that name.
	 */
	@Test
	void aCompiledCallMatchesTheList() {
		Set<String> called = new ClassFileImporter().importClasses(Caller.class).get(Caller.class)
				.getMethodCallsFromSelf().stream().map(JavaMethodCall::getTarget)
				.filter(target -> target.getOwner().isEquivalentTo(SecureDirectoryStream.class))
				.map(target -> target.getFullName()).collect(Collectors.toSet());
		assertThat(called).contains("java.nio.file.SecureDirectoryStream.deleteFile(java.lang.Object)");
		assertThat(called).allMatch(actual -> listed(FileHandlerConstants.ARCHUNIT_FILESYSTEM_METHODS, actual));
	}

	/**
	 * A move through the stream deletes its source and writes its target, so both
	 * backends check it against the delete list and the overwrite list, as they do
	 * for {@code Files.move}. Reads the AspectJ source, so it runs from the
	 * repository root.
	 *
	 * @throws IOException if the AspectJ source cannot be read
	 */
	@Test
	void aMoveIsADeleteAndAnOverwriteInBothBackends() throws IOException {
		String stream = SecureDirectoryStream.class.getName();
		assertThat(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_DELETE_FILES.get(stream)).contains("move");
		assertThat(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_OVERWRITE_FILES.get(stream))
				.contains("move");
		String pointcuts = Files.readString(Path.of("src", "main", "java", "de", "tum", "cit", "ase", "ares", "api",
				"aop", "java", "aspectj", "adviceandpointcut", "JavaAspectJFileSystemPointcutDefinitions.aj"));
		assertThat(pointcut(pointcuts, "filesDeleteMethods")).contains(stream + "+.move(");
		assertThat(pointcut(pointcuts, "filesWriteMethods")).contains(stream + "+.move(");
	}

	/**
	 * The body of one pointcut in the AspectJ source, up to its closing semicolon.
	 *
	 * @param source the AspectJ source
	 * @param name   the pointcut
	 * @return its body
	 */
	private static String pointcut(String source, String name) {
		int start = source.indexOf("pointcut " + name + "()");
		assertThat(start).as(name).isNotNegative();
		return source.substring(start, source.indexOf(';', start));
	}

	/**
	 * The JVM descriptor of a type, as WALA writes parameters.
	 *
	 * @param type the type
	 * @return its descriptor
	 */
	private static String descriptor(Class<?> type) {
		return type.isArray() ? type.getName().replace('.', '/') : "L" + type.getName().replace('.', '/') + ";";
	}

	/** Calls the interface the way student code would. */
	static final class Caller {

		/** Not instantiable, as it only holds the call. */
		private Caller() {
		}

		/**
		 * Deletes a file and a folder relative to an opened folder.
		 *
		 * @param stream the opened folder
		 * @param file   the file to delete
		 * @throws IOException if deleting fails
		 */
		static void delete(SecureDirectoryStream<Path> stream, Path file) throws IOException {
			stream.deleteFile(file);
			stream.deleteDirectory(file);
		}
	}
}
