package de.tum.cit.ase.ares.api.aop.java.instrumentation;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.dynamic.DynamicType;
import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.utility.JavaModule;
import net.bytebuddy.utility.OpenedClassReader;

/**
 * Prepares the calls only the calling class can have checked, such as
 * {@code notifyAll()}, from the start of the JVM on. The student package is not
 * known then, so every class from a folder is prepared. A class from a JAR is
 * prepared only once its package is known. The class remembers what it has
 * seen, so a student class it missed can be refused.
 */
final class CallSiteTransformer implements ClassFileTransformer {

	/** The names of the methods whose calls are rewritten. */
	private static final Set<String> CHECKED_NAMES = Set.of("start", "notify", "notifyAll", "wait", "entries",
			"getInputStream");

	/** How a class file marks an entry that names a method of a class. */
	private static final int METHOD = 10;

	/** How a class file marks an entry that names a method of an interface. */
	private static final int INTERFACE_METHOD = 11;

	/** How the names of classes start that are never rewritten. */
	private static final Set<String> LEFT_ALONE = Set.of("net.bytebuddy.", "jdk.internal.",
			JavaInstrumentationAgent.class.getPackageName().replaceFirst("aop\\.java\\.instrumentation$", ""));

	/** Whether the class of this name belongs to a student package. */
	@Nonnull
	private final Predicate<String> governed;

	/** Takes the name of a student class that could not be rewritten, and why. */
	@Nonnull
	private final Failures failures;

	/** Rewrites the calls of one class. */
	@Nonnull
	private final ClassFileTransformer rewriter;

	/**
	 * Whether a class has no unchecked call left, by name and class loader. A class
	 * is noted as left before its package is looked up again, and a package is
	 * named before this map is read, so a class that loads at that moment is either
	 * rewritten or refused.
	 */
	@Nonnull
	private final Map<String, Boolean> prepared = new ConcurrentHashMap<>();

	/** Takes a failure to rewrite a student class. */
	@FunctionalInterface
	interface Failures {

		/**
		 * Keeps the failure.
		 *
		 * @param className the class
		 * @param cause     what went wrong
		 */
		void add(String className, Throwable cause);
	}

	/**
	 * Creates the transformer.
	 *
	 * @param builder  rewrites the calls of every class it is given
	 * @param governed whether the class of a name belongs to a student package
	 * @param failures takes the student classes that could not be rewritten
	 */
	CallSiteTransformer(@Nonnull AgentBuilder builder, @Nonnull Predicate<String> governed,
			@Nonnull Failures failures) {
		this.governed = Objects.requireNonNull(governed, "governed must not be null");
		this.failures = Objects.requireNonNull(failures, "failures must not be null");
		this.rewriter = builder.with(new Outcome()).makeRaw();
	}

	/**
	 * Rewrites a class if it may hold such a call and is from a folder or a student
	 * package.
	 *
	 * @return the new class file, or {@code null} if it stays as it is
	 * @throws IllegalClassFormatException never
	 */
	@Override
	@Nullable
	public byte[] transform(Module module, ClassLoader loader, String internalName, Class<?> redefined,
			ProtectionDomain domain, byte[] classFile) throws IllegalClassFormatException {
		if (internalName == null || isFromTheJdk(loader)) {
			return null;
		}
		String name = internalName.replace('/', '.');
		if (isLeftAlone(name)) {
			return null;
		}
		if (!mayHoldACheckedCall(classFile)) {
			prepared.put(key(name, loader), true);
			return null;
		}
		return isFromAFolder(domain) || isStudentClass(name, loader)
				? rewriter.transform(module, loader, internalName, redefined, domain, classFile)
				: null;
	}

	/**
	 * Whether a class belongs to a student package. If not, it is noted as left.
	 *
	 * @param name   the class
	 * @param loader its class loader
	 * @return {@code true} if it does
	 */
	private boolean isStudentClass(@Nonnull String name, @Nullable ClassLoader loader) {
		if (governed.test(name)) {
			return true;
		}
		prepared.put(key(name, loader), false);
		return governed.test(name);
	}

	/**
	 * Finds a loaded student class with calls that were not rewritten. Classes Java
	 * makes up at run time are left out, since they only hand on. As everywhere in
	 * Ares, a class is the student's if its name starts like the package.
	 *
	 * @param loaded the loaded classes
	 * @param prefix how the names of the student classes start
	 * @return the name of the first such class, if any
	 */
	@Nonnull
	Optional<String> firstUnprepared(@Nonnull Class<?>[] loaded, @Nonnull String prefix) {
		Optional<String> left = prepared.entrySet().stream()
				.filter(entry -> !entry.getValue() && entry.getKey().startsWith(prefix))
				.map(entry -> entry.getKey().substring(0, entry.getKey().lastIndexOf('@'))).findFirst();
		return left.isPresent() ? left
				: Stream.of(loaded).filter(type -> type.getName().startsWith(prefix))
						.filter(type -> !type.isHidden() && !Proxy.isProxyClass(type)
								&& !isFromTheJdk(type.getClassLoader()))
						.map(type -> new String[] { type.getName(), key(type.getName(), type.getClassLoader()) })
						.filter(type -> !isLeftAlone(type[0]) && !prepared.containsKey(type[1])).map(type -> type[0])
						.findFirst();
	}

	/**
	 * Whether the JVM's own loaders define a class.
	 *
	 * @param loader the class loader, {@code null} for the innermost one
	 * @return {@code true} if so
	 */
	private static boolean isFromTheJdk(@Nullable ClassLoader loader) {
		return loader == null || loader == ClassLoader.getPlatformClassLoader();
	}

	/**
	 * Whether a class is never rewritten, because it belongs to Ares, to the
	 * library that rewrites, or to Java's own reflection.
	 *
	 * @param name the class
	 * @return {@code true} if so
	 */
	private static boolean isLeftAlone(@Nonnull String name) {
		return LEFT_ALONE.stream().anyMatch(name::startsWith);
	}

	/**
	 * Whether a class comes from a folder. A class made at run time without any
	 * known place counts too.
	 *
	 * @param domain where the class comes from
	 * @return {@code false} for a class from a JAR or from Java itself
	 */
	private static boolean isFromAFolder(@Nullable ProtectionDomain domain) {
		CodeSource source = domain == null ? null : domain.getCodeSource();
		URL location = source == null ? null : source.getLocation();
		return location == null || "file".equals(location.getProtocol()) && location.getPath().endsWith("/");
	}

	/**
	 * Whether a class file calls or refers to a method with one of the names. The
	 * class it belongs to is not looked at, since a subclass may be named there.
	 *
	 * @param classFile the class file
	 * @return {@code false} only if it surely does not
	 */
	static boolean mayHoldACheckedCall(@Nonnull byte[] classFile) {
		try {
			ClassReader reader = OpenedClassReader.of(classFile);
			char[] buffer = new char[reader.getMaxStringLength()];
			for (int index = 1; index < reader.getItemCount(); index++) {
				if (CHECKED_NAMES.contains(calledMethod(reader, reader.getItem(index), buffer))) {
					return true;
				}
			}
			return false;
		} catch (RuntimeException unreadable) {
			return true;
		}
	}

	/**
	 * Reads the name of the method an entry of a class file's table refers to.
	 *
	 * @param reader the class file
	 * @param offset where the entry starts, or 0 for none
	 * @param buffer room for the name
	 * @return the name, empty if the entry refers to no method
	 */
	@Nonnull
	private static String calledMethod(@Nonnull ClassReader reader, int offset, @Nonnull char[] buffer) {
		if (offset == 0) {
			return "";
		}
		int kind = reader.readByte(offset - 1);
		return kind == METHOD || kind == INTERFACE_METHOD
				? reader.readUTF8(reader.getItem(reader.readUnsignedShort(offset + 2)), buffer)
				: "";
	}

	/**
	 * Identifies a class by its name and its class loader.
	 *
	 * @param name   the class
	 * @param loader its class loader
	 * @return the key
	 */
	@Nonnull
	private static String key(@Nonnull String name, @Nullable ClassLoader loader) {
		return name + "@" + System.identityHashCode(loader);
	}

	/** Remembers how rewriting each class ended. */
	private final class Outcome extends AgentBuilder.Listener.Adapter {

		/** Notes a rewritten class. */
		@Override
		public void onTransformation(TypeDescription type, ClassLoader loader, JavaModule module, boolean loaded,
				DynamicType rewritten) {
			prepared.put(key(type.getName(), loader), true);
		}

		/**
		 * Reports a student class. Any other class is only noted, so it is refused if
		 * its package turns out to be the student's. That holds as well for a class
		 * that was rewritten before and is now changed again by another agent.
		 */
		@Override
		public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable cause) {
			prepared.put(key(name, loader), false);
			if (governed.test(name)) {
				failures.add(name, cause);
			}
		}
	}
}
