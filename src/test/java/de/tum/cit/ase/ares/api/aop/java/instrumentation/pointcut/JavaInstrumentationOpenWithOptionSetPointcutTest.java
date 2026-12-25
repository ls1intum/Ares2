package de.tum.cit.ase.ares.api.aop.java.instrumentation.pointcut;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.channels.AsynchronousFileChannel;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.spi.FileSystemProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import net.bytebuddy.description.method.MethodDescription;
import net.bytebuddy.description.type.TypeDefinition;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

/**
 * Checks that the option-set advice is bound by name and parameter types to the
 * JDK methods that open a file with their options as a set, in the classes that
 * declare them and in the JDK's own implementations, and to nothing else.
 */
class JavaInstrumentationOpenWithOptionSetPointcutTest {

	/**
	 * The descriptor of the option set and the attributes after a path.
	 */
	private static final String SET_AND_ATTRIBUTES = "Ljava/util/Set;[Ljava/nio/file/attribute/FileAttribute;";

	/**
	 * Lists the methods a class and its superclasses declare that the matcher
	 * picks, by name and descriptor.
	 *
	 * @param type the class
	 * @return the picked methods
	 */
	private static List<String> picked(Class<?> type) {
		ElementMatcher<MethodDescription> matcher = JavaInstrumentationPointcutDefinitions
				.getOpenWithOptionSetMatcher();
		List<String> picked = new ArrayList<>();
		for (TypeDefinition current = TypeDescription.ForLoadedType.of(type); current != null; current = current
				.getSuperClass()) {
			current.getDeclaredMethods().stream().filter(matcher::matches)
					.map(method -> method.getInternalName() + method.getDescriptor()).forEach(picked::add);
		}
		return picked;
	}

	/**
	 * Of the openings of {@code Files}, {@code FileChannel} and
	 * {@code AsynchronousFileChannel}, only those with an option set are picked.
	 */
	@Test
	void theStaticOpeningsWithASetArePicked() {
		assertThat(picked(Files.class)).containsExactly("newByteChannel(Ljava/nio/file/Path;" + SET_AND_ATTRIBUTES
				+ ")Ljava/nio/channels/SeekableByteChannel;");
		assertThat(picked(FileChannel.class))
				.containsExactly("open(Ljava/nio/file/Path;" + SET_AND_ATTRIBUTES + ")Ljava/nio/channels/FileChannel;");
		assertThat(picked(AsynchronousFileChannel.class))
				.containsExactly("open(Ljava/nio/file/Path;Ljava/util/Set;Ljava/util/concurrent/ExecutorService;"
						+ "[Ljava/nio/file/attribute/FileAttribute;)Ljava/nio/channels/AsynchronousFileChannel;");
	}

	/**
	 * The default file system's provider has each of its three openings with an
	 * option set picked where it runs, and nothing else.
	 */
	@Test
	void theProviderOpeningsArePicked() {
		List<String> picked = picked(FileSystems.getDefault().provider().getClass());
		assertThat(picked).allMatch(method -> method.contains(";Ljava/util/Set;"))
				.anyMatch(method -> method.startsWith("newByteChannel("))
				.anyMatch(method -> method.startsWith("newFileChannel("))
				.anyMatch(method -> method.startsWith("newAsynchronousFileChannel("));
		assertThat(picked).noneMatch(method -> method.startsWith("newInputStream("))
				.noneMatch(method -> method.startsWith("newOutputStream("));
	}

	/**
	 * The secure directory stream of Unix systems has its opening picked once, on
	 * the method that takes a path, not on the bridge that takes an object.
	 */
	@Test
	void theSecureDirectoryOpeningIsPickedWithoutItsBridge() {
		Class<?> stream;
		try {
			stream = Class.forName("sun.nio.fs.UnixSecureDirectoryStream");
		} catch (ClassNotFoundException notUnix) {
			Assumptions.abort("This JDK has no Unix secure directory stream.");
			return;
		}
		assertThat(picked(stream)).containsExactly("newByteChannel(Ljava/nio/file/Path;" + SET_AND_ATTRIBUTES
				+ ")Ljava/nio/channels/SeekableByteChannel;");
	}

	/**
	 * The classes chosen for the binding are those of the openings, not others.
	 */
	@Test
	void theBindingWatchesTheOpeningClasses() {
		ElementMatcher<TypeDescription> types = JavaInstrumentationPointcutDefinitions
				.getClassesMatcher(JavaInstrumentationPointcutDefinitions.METHODS_WHICH_OPEN_WITH_AN_OPTION_SET);
		assertThat(types.matches(TypeDescription.ForLoadedType.of(Files.class))).isTrue();
		assertThat(types.matches(TypeDescription.ForLoadedType.of(FileSystems.getDefault().provider().getClass())))
				.isTrue();
		assertThat(types.matches(TypeDescription.ForLoadedType.of(String.class))).isFalse();
	}

	/**
	 * In a provider of the code's own, the override of the opening is picked, and
	 * an overload of the same name and parameters returning something else is not.
	 */
	@Test
	void anOverloadReturningSomethingElseIsNotPicked() {
		ElementMatcher<MethodDescription> matcher = JavaInstrumentationPointcutDefinitions
				.getOpenWithOptionSetMatcher();
		assertThat(TypeDescription.ForLoadedType.of(LookAlikeProvider.class).getDeclaredMethods().stream()
				.filter(matcher::matches).map(method -> method.getInternalName() + method.getDescriptor()))
						.containsExactly("newByteChannel(Ljava/nio/file/Path;" + SET_AND_ATTRIBUTES
								+ ")Ljava/nio/channels/SeekableByteChannel;");
	}

	/**
	 * A provider with the opening and an unrelated method of the same shape.
	 */
	abstract static class LookAlikeProvider extends FileSystemProvider {

		/**
		 * Opens nothing; only its signature matters.
		 *
		 * @param path       ignored
		 * @param options    ignored
		 * @param attributes ignored
		 * @return nothing
		 */
		@Override
		public SeekableByteChannel newByteChannel(Path path, Set<? extends OpenOption> options,
				FileAttribute<?>... attributes) {
			return null;
		}

		/**
		 * Returns a text, not a channel; only its signature matters.
		 *
		 * @param path       ignored
		 * @param options    ignored
		 * @param attributes ignored
		 * @return a text
		 */
		public String newByteChannel(Object path, Set<?> options, FileAttribute<?>[] attributes) {
			return "";
		}
	}
}
