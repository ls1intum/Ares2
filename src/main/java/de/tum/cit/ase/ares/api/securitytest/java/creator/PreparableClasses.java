package de.tum.cit.ase.ares.api.securitytest.java.creator;

import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;

import net.bytebuddy.description.type.TypeDefinition;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.dynamic.ClassFileLocator;
import net.bytebuddy.jar.asm.ClassWriter;
import net.bytebuddy.jar.asm.commons.ClassRemapper;
import net.bytebuddy.jar.asm.commons.Remapper;
import net.bytebuddy.matcher.ElementMatchers;
import net.bytebuddy.pool.TypePool;
import net.bytebuddy.utility.OpenedClassReader;

/**
 * Finds out from the class files alone whether the agent can prepare classes.
 * It cannot when one of them, or a class it extends, names a class that is
 * missing or unreadable, or too many extend each other. A no is always safe, as
 * the classes are then prepared at their first use.
 */
final class PreparableClasses {

	/**
	 * How many classes may extend each other in a row, {@code Object} included.
	 * Java loads a class within the loading of the one that extends it, so a longer
	 * row could use up the stack, and the agent would then refuse every test. Real
	 * code stays far below.
	 */
	private static final int DEEPEST_HIERARCHY = 32;

	/** Finds the class files of the tests and the supervised code. */
	private final ClassFileLocator classFiles;

	/** Describes these classes without loading them, as the agent does. */
	private final TypePool descriptions;

	/** Finds the classes of Java itself, which are taken as complete. */
	private final ClassFileLocator javaItself = ClassFileLocator.ForClassLoader
			.of(ClassLoader.getPlatformClassLoader());

	/** The classes looked at so far. */
	private final Set<String> checked = new HashSet<>();

	/** How many classes extend each other in a row up to each class looked up. */
	private final Map<String, Integer> depths = new HashMap<>();

	/** The classes found to be there with all their supertypes. */
	private final Set<String> described = new HashSet<>();

	/**
	 * Looks classes up where a class loader finds them.
	 *
	 * @param loader the class loader
	 */
	private PreparableClasses(@Nonnull ClassLoader loader) {
		classFiles = ClassFileLocator.ForClassLoader.of(loader);
		descriptions = TypePool.Default.of(classFiles);
	}

	/**
	 * Says whether the agent can prepare all the given classes. Whatever goes wrong
	 * while finding out counts as a no.
	 *
	 * @param classNames the names of the classes
	 * @param loader     the class loader that will load them
	 * @return whether nothing they need is missing or unreadable
	 */
	static boolean areAllPreparable(@Nonnull Collection<String> classNames, @Nonnull ClassLoader loader) {
		try {
			PreparableClasses classes = new PreparableClasses(loader);
			for (String className : classNames) {
				classes.requirePreparable(className);
			}
			return true;
		} catch (IOException | RuntimeException | LinkageError | StackOverflowError unusable) {
			return false;
		}
	}

	/**
	 * Fails unless everything a class and its supertypes name can be described.
	 * Loading the class loads its supertypes too, so the agent prepares them all.
	 *
	 * @param className the name of the class
	 * @throws IOException if a class file cannot be read
	 */
	private void requirePreparable(@Nonnull String className) throws IOException {
		if (!checked.add(className) || javaItself.locate(className).isResolved()) {
			return;
		}
		for (String named : namesIn(classFiles.locate(className).resolve())) {
			requireDescribable(named);
		}
		TypeDescription type = descriptions.describe(className).resolve();
		TypeDefinition extended = type.getSuperClass();
		if (extended != null) {
			requirePreparable(extended.asErasure().getName());
		}
		for (TypeDefinition implemented : type.getInterfaces()) {
			requirePreparable(implemented.asErasure().getName());
		}
	}

	/**
	 * Fails unless a class and all its supertypes are there and not too many. The
	 * agent looks at them to find out which calls it has to watch.
	 *
	 * @param className the name of the class
	 */
	private void requireDescribable(@Nonnull String className) {
		if (described.add(className)) {
			depthOf(className, 1);
			ElementMatchers.hasSuperType(ElementMatchers.none()).matches(descriptions.describe(className).resolve());
		}
	}

	/**
	 * Counts how many classes extend each other in a row up to the given one. Fails
	 * if they are too many, or if a class is its own supertype.
	 *
	 * @param className the name of the class
	 * @param steps     how many classes were followed to get here, this one
	 *                  included
	 * @return the length of the longest row, at least 1
	 */
	private int depthOf(@Nonnull String className, int steps) {
		Integer known = depths.get(className);
		if (known != null) {
			return known;
		}
		requireAllowedDepth(steps);
		TypeDescription type = descriptions.describe(className).resolve();
		TypeDefinition extended = type.getSuperClass();
		int depth = extended == null ? 1 : 1 + depthOf(extended.asErasure().getName(), steps + 1);
		for (TypeDefinition implemented : type.getInterfaces()) {
			depth = Math.max(depth, 1 + depthOf(implemented.asErasure().getName(), steps + 1));
		}
		requireAllowedDepth(depth);
		depths.put(className, depth);
		return depth;
	}

	/**
	 * Fails if too many classes extend each other in a row.
	 *
	 * @param depth how many there are
	 */
	private static void requireAllowedDepth(int depth) {
		if (depth > DEEPEST_HIERARCHY) {
			throw new IllegalStateException();
		}
	}

	/**
	 * Collects every class a class file names, in its declarations, type arguments,
	 * annotations and code.
	 *
	 * @param classFile the content of the class file
	 * @return the names of the classes
	 */
	@Nonnull
	private static Set<String> namesIn(@Nonnull byte[] classFile) {
		Set<String> names = new HashSet<>();
		OpenedClassReader.of(classFile)
				.accept(new ClassRemapper(new ClassWriter(0), new Remapper(OpenedClassReader.ASM_API) {
					/** Notes the name and leaves it as it is. */
					@Override
					public String map(String internalName) {
						names.add(internalName.replace('/', '.'));
						return internalName;
					}
				}), 0);
		return names;
	}
}
