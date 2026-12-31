package de.tum.cit.ase.ares.api.aop.java.instrumentation;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.lang.ref.WeakReference;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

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

	/**
	 * The names and parameters of the methods whose calls are rewritten, with the
	 * class that brings the method. Every class has the monitor methods.
	 */
	private static final Map<String, Class<?>> CHECKED = Map.of("start()", Thread.class, "notify()", Object.class,
			"notifyAll()", Object.class, "wait()", Object.class, "wait(J)", Object.class, "wait(JI)", Object.class,
			"entries()", ZipFile.class, "getInputStream(Ljava/util/zip/ZipEntry;)", ZipFile.class);

	/** Stands for calls nothing more is known of, so they count as checked. */
	private static final Set<Call> UNKNOWN_CALLS = Set.of(new Call("java.lang.Object", Object.class));

	/**
	 * A call or reference in a class file.
	 *
	 * @param owner  the class it names
	 * @param source the class that brings the checked method of that name
	 */
	record Call(@Nonnull String owner, @Nonnull Class<?> source) {

		/**
		 * Whether the call reaches the checked method. {@code Matcher.start()} does not
		 * reach {@code Thread.start()}, for example. A class that cannot be found
		 * counts.
		 *
		 * @param loader the class loader of the calling class
		 * @return {@code true} if it does
		 */
		boolean reachesTheMethod(@Nullable ClassLoader loader) {
			try {
				return source.isAssignableFrom(Class.forName(owner, false, loader));
			} catch (ClassNotFoundException | LinkageError unknown) {
				return true;
			}
		}
	}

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
	 * The calls each class has left, by name and class loader, none for a prepared
	 * one. A class is noted before its package is looked up again, and a package is
	 * named before this map is read, so a class that loads at that moment is either
	 * rewritten or refused.
	 */
	@Nonnull
	private final Map<String, Left> seen = new ConcurrentHashMap<>();

	/**
	 * The calls of a class that were not rewritten.
	 *
	 * @param loader the class loader
	 * @param calls  the calls
	 */
	private record Left(@Nonnull WeakReference<ClassLoader> loader, @Nonnull Set<Call> calls) {
	}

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
		Set<Call> calls = callsToLookAt(classFile);
		if (calls.isEmpty()) {
			note(name, loader, calls);
			return null;
		}
		return isFromAFolder(domain) || isStudentClass(name, loader, calls)
				? rewriter.transform(module, loader, internalName, redefined, domain, classFile)
				: null;
	}

	/**
	 * Whether a class belongs to a student package. If not, its calls are noted.
	 *
	 * @param name   the class
	 * @param loader its class loader
	 * @param calls  its calls
	 * @return {@code true} if it does
	 */
	private boolean isStudentClass(@Nonnull String name, @Nullable ClassLoader loader, @Nonnull Set<Call> calls) {
		if (governed.test(name)) {
			return true;
		}
		note(name, loader, calls);
		return governed.test(name);
	}

	/**
	 * Remembers the calls a class has left.
	 *
	 * @param name   the class
	 * @param loader its class loader
	 * @param calls  the calls, none if it is prepared
	 */
	private void note(@Nonnull String name, @Nullable ClassLoader loader, @Nonnull Set<Call> calls) {
		seen.put(key(name, loader), new Left(new WeakReference<>(loader), calls));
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
		Optional<String> left = seen.entrySet().stream()
				.filter(entry -> entry.getKey().startsWith(prefix) && reachACheckedMethod(entry.getValue()))
				.map(entry -> entry.getKey().substring(0, entry.getKey().lastIndexOf('@'))).findFirst();
		return left.isPresent() ? left
				: Stream.of(loaded).filter(type -> type.getName().startsWith(prefix))
						.filter(type -> !type.isHidden() && !Proxy.isProxyClass(type)
								&& !isFromTheJdk(type.getClassLoader()))
						.map(type -> new String[] { type.getName(), key(type.getName(), type.getClassLoader()) })
						.filter(type -> !isLeftAlone(type[0]) && !seen.containsKey(type[1])).map(type -> type[0])
						.findFirst();
	}

	/**
	 * Whether one of the calls a class has left reaches a checked method.
	 *
	 * @param left the calls
	 * @return {@code true} if one does
	 */
	private static boolean reachACheckedMethod(@Nonnull Left left) {
		return left.calls().stream().anyMatch(call -> call.reachesTheMethod(left.loader().get()));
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
	 * Lists the calls and references of a class file that may reach a checked
	 * method, judged by their names and parameters. The classes they name are not
	 * loaded here, since Java would hand them to no other transformer.
	 *
	 * @param classFile the class file
	 * @return the calls
	 */
	@Nonnull
	static Set<Call> callsToLookAt(@Nonnull byte[] classFile) {
		try {
			ClassReader reader = OpenedClassReader.of(classFile);
			char[] buffer = new char[reader.getMaxStringLength()];
			Set<Call> calls = new HashSet<>();
			for (int index = 1; index < reader.getItemCount(); index++) {
				addCall(calls, reader, reader.getItem(index), buffer);
			}
			return Set.copyOf(calls);
		} catch (RuntimeException unreadable) {
			return UNKNOWN_CALLS;
		}
	}

	/**
	 * Adds what an entry of a class file's table refers to, if that is a method
	 * with a checked name and parameters.
	 *
	 * @param calls  takes the call
	 * @param reader the class file
	 * @param offset where the entry starts, or 0 for none
	 * @param buffer room for the names
	 */
	private static void addCall(@Nonnull Set<Call> calls, @Nonnull ClassReader reader, int offset,
			@Nonnull char[] buffer) {
		int kind = offset == 0 ? 0 : reader.readByte(offset - 1);
		if (kind != METHOD && kind != INTERFACE_METHOD) {
			return;
		}
		int method = reader.getItem(reader.readUnsignedShort(offset + 2));
		String descriptor = reader.readUTF8(method + 2, buffer);
		Class<?> source = CHECKED
				.get(reader.readUTF8(method, buffer) + descriptor.substring(0, descriptor.indexOf(')') + 1));
		if (source != null) {
			calls.add(new Call(reader.readClass(offset, buffer).replace('/', '.'), source));
		}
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
			note(type.getName(), loader, Set.of());
		}

		/**
		 * Reports a student class. Any other class is only noted, so it is refused if
		 * its package turns out to be the student's. That holds as well for a class
		 * that was rewritten before and is now changed again by another agent.
		 */
		@Override
		public void onError(String name, ClassLoader loader, JavaModule module, boolean loaded, Throwable cause) {
			note(name, loader, UNKNOWN_CALLS);
			if (governed.test(name)) {
				failures.add(name, cause);
			}
		}
	}
}
