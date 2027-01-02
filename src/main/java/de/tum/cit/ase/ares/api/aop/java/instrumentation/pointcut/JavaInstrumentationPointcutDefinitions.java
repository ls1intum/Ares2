package de.tum.cit.ase.ares.api.aop.java.instrumentation.pointcut;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.TreeSet;

import net.bytebuddy.description.NamedElement;
import net.bytebuddy.description.method.MethodDescription;
import net.bytebuddy.description.type.TypeDefinition;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import net.bytebuddy.matcher.ElementMatchers;

import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceAbstractToolbox;

/**
 * This class contains the pointcut definitions for the Java instrumentation
 * agent. These pointcuts are used to identify methods that perform file system
 * operations (e.g., read, write, execute, delete) and apply security checks
 * using bytecode modification. The methods in this class define which file
 * operations will be instrumented and monitored to enforce security policies at
 * runtime.
 */
public final class JavaInstrumentationPointcutDefinitions {

	// <editor-fold desc="Constructor">

	/**
	 * This constructor is private to prevent instantiation of this utility class.
	 */
	private JavaInstrumentationPointcutDefinitions() {
		throw new SecurityException(JavaInstrumentationAdviceAbstractToolbox
				.localize("security.general.utility.initialization", "JavaInstrumentationPointcutDefinitions"));
	}
	// </editor-fold>

	// <editor-fold desc="Tools">

	/**
	 * The JDK class every {@code HttpClient} the JDK builds is, inside
	 * {@code jdk.internal}. It is the one class there that is matched, so a request
	 * is checked where the student sends it; the client may connect on a thread of
	 * its own pool, with no student code left to check.
	 */
	public static final String HTTP_CLIENT_FACADE = "jdk.internal.net.http.HttpClientFacade";

	/**
	 * Creates a type matcher that selects exactly the classes (and their subtypes)
	 * named in the given pointcut map.
	 * <p>
	 * The map keys represent fully qualified class names whose methods or
	 * constructors are candidates for instrumentation. This matcher will match any
	 * class whose {@link TypeDescription#getName() name} equals one of these keys,
	 * or which has a supertype matching one of these keys.
	 * </p>
	 * <p>
	 * Internally, this is built by starting from {@code ElementMatchers.none()}
	 * (always false) and OR’ing in for each target class:
	 * <ul>
	 * <li>{@code named(target)}</li>
	 * <li>{@code hasSuperType(named(target))}</li>
	 * </ul>
	 * <p>
	 * The resulting matcher is effectively:
	 * </p>
	 * 
	 * <pre>
	 *   named(key1) or hasSuperType(named(key1))
	 *   or named(key2) or hasSuperType(named(key2))
	 *   … etc.
	 * </pre>
	 *
	 * @param methodsMap A map whose keys are the fully qualified names of classes
	 *                   to match, and whose values are the pointcut method names
	 *                   (ignored here).
	 * @return A Byte-Buddy {@code ElementMatcher<TypeDescription>} that matches
	 *         exactly those classes and any of their subtypes.
	 * @see net.bytebuddy.matcher.ElementMatchers#named(String)
	 * @see net.bytebuddy.matcher.ElementMatchers#hasSuperType(ElementMatcher)
	 */
	public static ElementMatcher<TypeDescription> getClassesMatcher(Map<String, List<String>> methodsMap) {
		String[] targets = methodsMap.keySet().stream().distinct().toArray(String[]::new);

		if (targets.length == 0) {
			return ElementMatchers.none();
		}

		ElementMatcher.Junction<TypeDescription> perTargetMatcher = ElementMatchers.none();
		for (String target : targets) {
			perTargetMatcher = perTargetMatcher.or(ElementMatchers.named(target))
					.or(ElementMatchers.hasSuperType(ElementMatchers.named(target)));
		}
		ElementMatcher.Junction<TypeDescription> matcher = new SuperTypeNameMatcher(Set.of(targets), perTargetMatcher);

		// Exclude internal JVM implementation classes that have different method
		// signatures than the public API. sun.nio.ch.FileChannelImpl stays watched
		// for its transfers only, see IGNORED_METHODS_BY_CLASS. For NIO socket /
		// datagram / async channels the abstract method is implemented by
		// sun.nio.ch.*ChannelImpl with the SAME signature, so those impls must remain
		// instrumentable to catch instance-method calls.
		matcher = matcher
				.and(ElementMatchers.not(ElementMatchers.nameStartsWith("sun.nio.ch.AsynchronousFileChannelImpl"))
						.and(ElementMatchers.not(ElementMatchers.nameStartsWith("jdk.internal."))
								.or(ElementMatchers.named(HTTP_CLIENT_FACADE))));

		return matcher;
	}

	/**
	 * Matches a type if its own name or the name of any of its supertypes is one of
	 * the targets, exactly as {@code named(t).or(hasSuperType(named(t)))} for every
	 * target would, but walks the type hierarchy once per type instead of once per
	 * target and builder. If the walk fails, the per-target matcher decides.
	 */
	private static final class SuperTypeNameMatcher extends ElementMatcher.Junction.AbstractBase<TypeDescription> {

		/**
		 * The most recently walked type with its supertype names, shared by every
		 * matcher because the agent asks all of them about the same type in a row.
		 */
		private static volatile SuperTypeNames lastWalked;

		/**
		 * The fully qualified names of the classes whose subtypes are matched.
		 */
		private final Set<String> targets;

		/**
		 * The per-target matcher that decides when the hierarchy walk fails.
		 */
		private final ElementMatcher<TypeDescription> fallback;

		/**
		 * Creates a matcher for the given targets.
		 *
		 * @param targets  The fully qualified names of the classes to match.
		 * @param fallback The equivalent per-target matcher used if the walk fails.
		 */
		private SuperTypeNameMatcher(Set<String> targets, ElementMatcher<TypeDescription> fallback) {
			this.targets = targets;
			this.fallback = fallback;
		}

		/**
		 * Checks whether the type or any of its supertypes is named as a target.
		 *
		 * @param target The type to check.
		 * @return True if the type or one of its supertypes is a target.
		 */
		@Override
		public boolean matches(TypeDescription target) {
			if (target == null) {
				return false;
			}
			Set<String> names;
			try {
				names = superTypeNames(target);
			} catch (RuntimeException walkFailure) {
				return fallback.matches(target);
			}
			for (String name : names) {
				if (targets.contains(name)) {
					return true;
				}
			}
			return false;
		}

		/**
		 * Returns the names of the type and all its supertypes, reusing the result of
		 * the previous call for the same type instance.
		 *
		 * @param type The type whose hierarchy is walked.
		 * @return The erasure names of the type, its superclasses and interfaces.
		 */
		private static Set<String> superTypeNames(TypeDescription type) {
			SuperTypeNames cached = lastWalked;
			if (cached != null && cached.type() == type) {
				return cached.names();
			}
			Set<String> names = walk(type);
			lastWalked = new SuperTypeNames(type, names);
			return names;
		}

		/**
		 * Collects the erasure names in the order and with the cycle guard of Byte
		 * Buddy's {@code HasSuperTypeMatcher}.
		 *
		 * @param type The type whose hierarchy is walked.
		 * @return The erasure names of the type, its superclasses and interfaces.
		 */
		private static Set<String> walk(TypeDescription type) {
			Set<TypeDescription> previous = new HashSet<>();
			Set<String> names = new HashSet<>();
			for (TypeDefinition typeDefinition : type) {
				TypeDescription erasure = typeDefinition.asErasure();
				if (!previous.add(erasure)) {
					break;
				}
				names.add(erasure.getActualName());
				Queue<TypeDefinition> interfaceTypes = new ArrayDeque<>(typeDefinition.getInterfaces());
				while (!interfaceTypes.isEmpty()) {
					TypeDefinition interfaceType = interfaceTypes.remove();
					TypeDescription interfaceErasure = interfaceType.asErasure();
					if (previous.add(interfaceErasure)) {
						names.add(interfaceErasure.getActualName());
						interfaceTypes.addAll(interfaceType.getInterfaces());
					}
				}
			}
			return Set.copyOf(names);
		}

		/**
		 * One walked type and the names of its supertypes.
		 *
		 * @param type  The walked type instance.
		 * @param names The erasure names of the type and all its supertypes.
		 */
		private record SuperTypeNames(TypeDescription type, Set<String> names) {
		}
	}

	private static final class MethodPointcutSpec {
		private final String name;
		private final List<String> parameterTypeNames;

		private MethodPointcutSpec(String name, List<String> parameterTypeNames) {
			this.name = name;
			this.parameterTypeNames = List.copyOf(parameterTypeNames);
		}

		static MethodPointcutSpec parse(String raw) {
			String trimmed = raw == null ? "" : raw.trim();
			if (trimmed.isEmpty()) {
				return new MethodPointcutSpec("", List.of());
			}

			int parenStart = trimmed.indexOf('(');
			if (parenStart < 0 || !trimmed.endsWith(")")) {
				return new MethodPointcutSpec(trimmed, List.of());
			}

			String name = trimmed.substring(0, parenStart).trim();
			String paramsPart = trimmed.substring(parenStart + 1, trimmed.length() - 1).trim();
			if (paramsPart.isEmpty()) {
				return new MethodPointcutSpec(name, List.of());
			}

			List<String> parameterTypes = new ArrayList<>();
			int depth = 0;
			int start = 0;

			for (int i = 0; i < paramsPart.length(); i++) {
				char ch = paramsPart.charAt(i);

				if (ch == '<') {
					depth++;
				} else if (ch == '>') {
					depth--;
				} else if (ch == ',' && depth == 0) {
					String typeName = paramsPart.substring(start, i).trim();
					if (!typeName.isEmpty()) {
						parameterTypes.add(typeName);
					}
					start = i + 1;
				}
			}

			String lastType = paramsPart.substring(start).trim();
			if (!lastType.isEmpty()) {
				parameterTypes.add(lastType);
			}
			return new MethodPointcutSpec(name, parameterTypes);
		}

		String getName() {
			return name;
		}

		List<String> getParameterTypeNames() {
			return parameterTypeNames;
		}

		boolean hasParameters() {
			return !parameterTypeNames.isEmpty();
		}

		boolean isConstructor() {
			return "<init>".equals(name);
		}
	}

	/**
	 * Creates a constructor matcher for the given type description and pointcut
	 * map.
	 * <p>
	 * This matcher selects constructors of classes that appear in
	 * {@code methodsMap}. Entries can either specify {@code "<init>"} (to match all
	 * constructors) or {@code "<init>(...signature...)"} to restrict
	 * instrumentation to specific parameter types.
	 * </p>
	 *
	 * @param typeDescription The Byte-Buddy description of the class being
	 *                        evaluated.
	 * @param methodsMap      A map with class names as keys and lists of
	 *                        constructor or method specifications as values.
	 * @return A {@code ElementMatcher<MethodDescription>} matching the configured
	 *         constructors declared by the matched classes (or their subtypes).
	 * @see net.bytebuddy.matcher.ElementMatchers#isConstructor()
	 * @see net.bytebuddy.matcher.ElementMatchers#isDeclaredBy(ElementMatcher)
	 */
	static ElementMatcher<MethodDescription> getConstructorsMatcher(TypeDescription typeDescription,
			Map<String, List<String>> methodsMap) {
		ElementMatcher.Junction<TypeDescription> hierarchyMatcher = ElementMatchers.none();
		List<MethodPointcutSpec> constructorSpecs = new ArrayList<>();
		for (Map.Entry<String, List<String>> entry : methodsMap.entrySet()) {
			String key = entry.getKey();
			ElementMatcher.Junction<TypeDescription> keyMatcher = ElementMatchers.named(key);
			ElementMatcher.Junction<TypeDescription> subTypeMatcher = ElementMatchers.hasSuperType(keyMatcher);
			ElementMatcher.Junction<TypeDescription> typeMatcher = keyMatcher.or(subTypeMatcher);

			if (typeMatcher.matches(typeDescription)) {
				hierarchyMatcher = hierarchyMatcher.or(typeMatcher);
				List<String> names = entry.getValue();
				if (names != null) {
					for (String name : names) {
						MethodPointcutSpec spec = MethodPointcutSpec.parse(name);
						if (spec.isConstructor() && !spec.getName().isEmpty()) {
							constructorSpecs.add(spec);
						}
					}
				}
			}
		}
		if (constructorSpecs.isEmpty()) {
			return ElementMatchers.none();
		}

		ElementMatcher.Junction<MethodDescription> matcher = ElementMatchers.none();
		for (MethodPointcutSpec spec : constructorSpecs) {
			ElementMatcher.Junction<MethodDescription> specMatcher = ElementMatchers.isConstructor()
					.and(ElementMatchers.isDeclaredBy(hierarchyMatcher));

			if (spec.hasParameters()) {
				List<String> parameterTypes = spec.getParameterTypeNames();
				specMatcher = specMatcher.and(ElementMatchers.takesArguments(parameterTypes.size()));
				for (int i = 0; i < parameterTypes.size(); i++) {
					specMatcher = specMatcher
							.and(ElementMatchers.takesArgument(i, ElementMatchers.named(parameterTypes.get(i))));
				}
			}

			matcher = matcher.or(specMatcher);
		}
		return matcher;
	}

	/**
	 * Methods listed here (by declaring class -> method name) will be excluded from
	 * the matcher produced by {@link #getMethodsMatcher(TypeDescription, Map)}.
	 * This allows fine-grained suppression of specific methods from otherwise
	 * instrumented classes. Keys are fully qualified class names; values are simple
	 * method names. Initially empty; add entries as needed, e.g.:
	 * Map.ofEntries(Map.entry("java.lang.Runtime", List.of("exec")))
	 */
	public static final Map<String, List<String>> IGNORED_METHODS_BY_CLASS = Map.ofEntries(
			Map.entry("java.io.ByteArrayInputStream", List.of("read")),
			// RandomAccessFile.read is intentionally excluded to avoid recursive
			// self-interception during class and JAR loading in instrumentation mode.
			Map.entry("java.io.RandomAccessFile", List.of("read", "readFully")),
			Map.entry("java.util.zip.InflaterInputStream", List.of("read")),
			Map.entry("java.util.zip.ZipFile$ZipFileInputStream", List.of("read")),
			// The JDK's file channel is watched for transferTo and transferFrom only: its
			// open has other arguments than FileChannel.open, and reading and writing
			// through it count as checked when the channel was opened.
			Map.entry("sun.nio.ch.FileChannelImpl", List.of("map", "open", "read", "truncate", "write")));

	/**
	 * Creates a method matcher for the given type description and pointcut map.
	 * <p>
	 * This matcher will select methods whose names appear in the pointcut list for
	 * any class matching the hierarchy. The steps are:
	 * <ol>
	 * <li>Build a hierarchy matcher by OR’ing {@code named(key)} and
	 * {@code hasSuperType(named(key))} for each key in {@code methodsMap} that
	 * matches {@code typeDescription}.</li>
	 * <li>Accumulate all method names (excluding {@code "<init>"}) into a set.</li>
	 * <li>Create two sub‐matchers:
	 * <ul>
	 * <li>{@code declaredMatcher = namedOneOf(names).and(isDeclaredBy(hierarchyMatcher))}</li>
	 * <li>{@code overrideMatcher = namedOneOf(names).and(isOverriddenFrom(namedOneOf(names)))}</li>
	 * </ul>
	 * </li>
	 * <li>Return the union {@code declaredMatcher.or(overrideMatcher)}.</li>
	 * </ol>
	 *
	 * @param typeDescription The Byte-Buddy description of the class whose methods
	 *                        are under consideration.
	 * @param methodsMap      A map from fully qualified class names to lists of
	 *                        method names that should be instrumented (excluding
	 *                        constructors).
	 * @return A {@code ElementMatcher<MethodDescription>} that matches any method
	 *         declared by or overriding one of the listed pointcut names in the
	 *         matching classes.
	 * @see net.bytebuddy.matcher.ElementMatchers#namedOneOf(String...)
	 * @see net.bytebuddy.matcher.ElementMatchers#isDeclaredBy(ElementMatcher)
	 * @see net.bytebuddy.matcher.ElementMatchers#isOverriddenFrom(ElementMatcher)
	 */
	static ElementMatcher<MethodDescription> getMethodsMatcher(TypeDescription typeDescription,
			Map<String, List<String>> methodsMap) {
		// Start with an empty hierarchy matcher
		ElementMatcher.Junction<TypeDescription> hierarchyMatcher = ElementMatchers.none();
		// Initialize a set to collect merthod-pointcut names
		Set<String> pointcutNames = new TreeSet<>();
		// Iterate over the methods map to build the hierarchy matcher
		for (Map.Entry<String, List<String>> entry : methodsMap.entrySet()) {
			// Get the class name
			String key = entry.getKey();
			// Get the list of method names
			List<String> values = entry.getValue();

			// Matcher for the case when the class is the key
			ElementMatcher.Junction<TypeDescription> keyClassMatcher = ElementMatchers.named(key);
			// Matcher for the case when a subclass is the key
			ElementMatcher.Junction<TypeDescription> keySuperClassMatcher = ElementMatchers
					.hasSuperType(keyClassMatcher);
			// Combine both matchers
			ElementMatcher.Junction<TypeDescription> keyMatcher = keyClassMatcher.or(keySuperClassMatcher);
			// Check if typeDescription matches the key matcher
			if (keyMatcher.matches(typeDescription)) {
				// Add the key matcher to the hierarchy matcher
				hierarchyMatcher = hierarchyMatcher.or(keyMatcher);
				for (String name : values) {
					if (!"<init>".equals(name)) {
						pointcutNames.add(name);
					}
				}
			}
		}
		// Subtract ignored methods for this type hierarchy
		if (!IGNORED_METHODS_BY_CLASS.isEmpty()) {
			Set<String> ignored = new TreeSet<>();
			for (Map.Entry<String, List<String>> entry : IGNORED_METHODS_BY_CLASS.entrySet()) {
				String key = entry.getKey();
				List<String> values = entry.getValue();
				ElementMatcher.Junction<TypeDescription> keyClassMatcher = ElementMatchers.named(key);
				ElementMatcher.Junction<TypeDescription> keySuperClassMatcher = ElementMatchers
						.hasSuperType(keyClassMatcher);
				ElementMatcher.Junction<TypeDescription> keyMatcher = keyClassMatcher.or(keySuperClassMatcher);
				if (keyMatcher.matches(typeDescription)) {
					for (String name : values) {
						if (!"<init>".equals(name)) {
							ignored.add(name);
						}
					}
				}
			}
			pointcutNames.removeAll(ignored);
		}

		if (pointcutNames.isEmpty()) {
			return ElementMatchers.none();
		} else {
			String[] namesArray = pointcutNames.toArray(new String[0]);
			ElementMatcher.Junction<NamedElement> nameMatcher = ElementMatchers.namedOneOf(namesArray);
			ElementMatcher.Junction<MethodDescription> declaredMatcher = nameMatcher
					.and(ElementMatchers.isDeclaredBy(hierarchyMatcher));
			ElementMatcher.Junction<MethodDescription> overrideMatcher = nameMatcher
					.and(ElementMatchers.isOverriddenFrom(hierarchyMatcher));
			return declaredMatcher.or(overrideMatcher);
		}
	}

	// </editor-fold>

	// <editor-fold desc="Read Path">
	/**
	 * This map contains the methods which can read files. The map keys represent
	 * class names, and the values are lists of method names that are considered to
	 * be file read operations.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_CAN_READ_FILES = Map.ofEntries(
			// java.io
			Map.entry("java.io.Reader", List.of("<init>")), Map.entry("java.io.BufferedInputStream", List.of("<init>")),
			Map.entry("java.io.FileInputStream", List.of("<init>")),
			Map.entry("java.io.RandomAccessFile", List.of("<init>")),
			Map.entry("java.io.DataInput",
					List.of("read", "readBoolean", "readByte", "readChar", "readDouble", "readFloat", "readFully",
							"readInt", "readLine", "readLong", "readShort", "readUnsignedByte", "readUnsignedShort",
							"readUTF")),
			Map.entry("java.io.File", List.of("normalizedList", "list", "listFiles", "listRoots", "renameTo")),
			// java.nio
			// Note: "copy" is also registered in METHODS_WHICH_CAN_OVERWRITE_FILES below:
			// the
			// source path must be checked as READ, not OVERWRITE (I-114/TD-063) - the
			// advice's
			// checkCopyOrTransferSpecialCase splits each firing to the correct parameter.
			// "move" is also registered as an overwrite and a delete: it reads and deletes
			// its source and writes its target, and each firing checks its own side.
			Map.entry("java.nio.file.Files",
					List.of("copy", "find", "lines", "list", "mismatch", "move", "newBufferedReader", "newByteChannel",
							"newDirectoryStream", "newInputStream", "readAllBytes", "readAllLines", "readString",
							"probeContentType", "walk", "walkFileTree")),
			// Note: "transferTo" is also registered in METHODS_WHICH_CAN_OVERWRITE_FILES
			// below:
			// the receiver (the channel being read FROM) must be checked as READ - see
			// checkCopyOrTransferSpecialCase.
			Map.entry("java.nio.channels.FileChannel", List.of("map", "open", "transferTo")),
			Map.entry("java.nio.channels.AsynchronousFileChannel", List.of("open", "read")),
			Map.entry("java.nio.channels.SeekableByteChannel", List.of("read")),
			// The provider methods that open a file are read here; their options decide
			// whether they read, write or create. copy and move are split by side.
			Map.entry("java.nio.file.spi.FileSystemProvider",
					List.of("copy", "move", "newAsynchronousFileChannel", "newByteChannel", "newDirectoryStream",
							"newFileChannel", "newFileSystem", "newInputStream")),
			Map.entry("java.nio.file.FileSystems", List.of("newFileSystem")),
			// A secure directory stream opens, lists and moves files itself; its move is
			// registered as an overwrite and a delete too, like Files.move.
			Map.entry("java.nio.file.SecureDirectoryStream", List.of("move", "newByteChannel", "newDirectoryStream")),
			// Watching a folder reports the names of its entries.
			Map.entry("java.nio.file.Watchable", List.of("register")),
			// A process redirect names the file at the student's call; on Windows the JDK
			// opens it natively when the process starts, so nothing else sees it.
			Map.entry("java.lang.ProcessBuilder", List.of("redirectInput")),
			Map.entry("java.lang.ProcessBuilder$Redirect", List.of("from")),
			// java.lang
			Map.entry("java.lang.ClassLoader", List.of("getResourceAsStream")),
			// java.net.URL.openStream is a network fetch, not a file read; it is bound to
			// the network connect/receive pointcuts below, not here.
			// These name a file that the JDK opens later on another thread, where the
			// supervised code is no longer on the stack. Every other method that opens a
			// file inside the JDK is seen at that inner opening.
			Map.entry("java.net.http.HttpRequest$BodyPublishers", List.of("ofFile")),
			Map.entry("com.sun.net.httpserver.SimpleFileServer", List.of("createFileHandler", "createFileServer")),
			Map.entry("jdk.jfr.consumer.EventStream", List.of("openRepository")),
			// java.awt
			Map.entry("java.awt.Toolkit", List.of("createImage", "getImage")),
			Map.entry("java.awt.Font", List.of("createFont", "createFonts")),
			// javax.swing.filechooser: checked at the call, against the directory it is
			// given, as the AspectJ backend does
			Map.entry("javax.swing.filechooser.FileSystemView", List.of("getFiles", "getChild", "isParent")),
			// javax.imageio
			Map.entry("javax.imageio.ImageIO", List.of("createImageInputStream", "getImageReaders", "read")),
			Map.entry("javax.imageio.stream.FileCacheImageInputStream", List.of("<init>")),
			Map.entry("javax.imageio.stream.FileImageInputStream", List.of("<init>")),
			// javax.xml
			Map.entry("javax.xml.parsers.DocumentBuilder", List.of("parse")),
			Map.entry("javax.xml.parsers.SAXParser", List.of("parse")),
			Map.entry("javax.xml.bind.Unmarshaller", List.of("unmarshal")),
			// javax.sound
			Map.entry("javax.sound.sampled.AudioSystem", List.of("getAudioInputStream")),
			Map.entry("javax.sound.midi.MidiSystem", List.of("getSoundbank")),
			// java.util
			Map.entry("java.util.Scanner", List.of("<init>")),
			Map.entry("java.util.zip.ZipFile", List.of("<init>", "entries", "getInputStream")),
			Map.entry("java.util.zip.ZipInputStream", List.of("<init>", "getNextEntry")),
			Map.entry("java.util.zip.GZIPInputStream", List.of("<init>")),
			Map.entry("java.util.jar.JarFile", List.of("<init>", "entries", "getInputStream")),
			Map.entry("java.util.jar.JarInputStream", List.of("<init>", "getNextJarEntry")),
			Map.entry("java.util.Properties", List.of("load", "loadFromXML")),
			// java.util.prefs.Preferences reads from a backing store on disk without a path
			// argument, like Properties.load. The accessor methods are the only route to
			// the store, so they count as reads. The file system advice allows them only
			// where the read allow-list contains "*".
			Map.entry("java.util.prefs.Preferences",
					List.of("get", "getInt", "getLong", "getBoolean", "getFloat", "getDouble", "getByteArray", "keys",
							"childrenNames", "nodeExists", "exportNode", "exportSubtree", "userRoot", "systemRoot")));
	// </editor-fold>

	// <editor-fold desc="Overwrite Path">
	/**
	 * This map contains the methods which can overwrite files. The map keys
	 * represent class names, and the values are lists of method names that are
	 * considered to be file overwrite operations.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_CAN_OVERWRITE_FILES = Map.ofEntries(
			// java.io
			// Note: Generic write/append/flush/close methods are NOT monitored here.
			// Reason: System.out/System.err internally use these methods, which would cause
			// false positives. File access is already blocked at constructor level.
			Map.entry("java.io.Writer", List.of("<init>")),
			Map.entry("java.io.BufferedOutputStream", List.of("<init>")),
			Map.entry("java.io.FileOutputStream", List.of("<init>")),
			Map.entry("java.io.PrintStream", List.of("<init>")),
			Map.entry("java.io.DataOutput",
					List.of("writeBoolean", "writeByte", "writeBytes", "writeChar", "writeChars", "writeDouble",
							"writeFloat", "writeInt", "writeLong", "writeShort", "writeUTF")),
			Map.entry("java.util.logging.FileHandler", List.of("<init>", "publish", "close")),
			Map.entry("java.util.zip.GZIPOutputStream", List.of("<init>")),
			Map.entry("java.util.zip.InflaterOutputStream", List.of("<init>")),
			Map.entry("java.util.zip.ZipOutputStream", List.of("<init>", "putNextEntry", "closeEntry")),
			Map.entry("java.util.jar.JarOutputStream", List.of("<init>", "putNextEntry", "closeEntry")),
			Map.entry("java.util.Properties", List.of("store", "storeToXML")),
			// java.util.prefs.Preferences writes to a backing store on disk without a path
			// argument, like Properties.store. The file system advice allows it only
			// where the overwrite allow-list contains "*".
			Map.entry("java.util.prefs.Preferences",
					List.of("put", "putInt", "putLong", "putBoolean", "putFloat", "putDouble", "putByteArray", "remove",
							"clear", "flush", "sync", "importPreferences")),
			Map.entry("java.util.Formatter", List.of("<init>")),
			Map.entry("java.io.RandomAccessFile", List.of("<init>")),
			Map.entry("java.io.File",
					List.of("setExecutable", "setLastModified", "setReadable", "setReadOnly", "setWritable",
							"renameTo")),
			// java.nio
			// Note: newByteChannel is intentionally NOT included here - it's in
			// METHODS_WHICH_CAN_READ_FILES.
			// The actual operation is determined by OpenOptions via deriveActionChecks().
			// Methods like Files.readString() and Files.readAllLines() internally call
			// newByteChannel()
			// with default READ-only options.
			// getFileAttributeView: a view can change the file and does not say which file
			// it is of.
			Map.entry("java.nio.file.Files",
					List.of("copy", "getFileAttributeView", "move", "newBufferedWriter", "newOutputStream",
							"setAttribute", "setLastModifiedTime", "setOwner", "setPosixFilePermissions", "write",
							"writeString")),
			Map.entry("java.nio.file.attribute.UserDefinedFileAttributeView", List.of("write")),
			Map.entry("java.nio.file.SecureDirectoryStream", List.of("getFileAttributeView", "move")),
			// Note: "open" is intentionally NOT included here - it's in
			// METHODS_WHICH_CAN_READ_FILES.
			// The actual operation is determined by OpenOptions via deriveActionChecks().
			// Note: "map" is intentionally NOT included here - it's in
			// METHODS_WHICH_CAN_READ_FILES.
			// The actual operation is determined by MapMode via deriveActionChecks().
			// Note: FileChannel.transferFrom is registered here only. That one firing
			// checks
			// its receiver for writing and its source channel, a file for reading or a
			// network peer for receiving - see checkTransferRole.
			Map.entry("java.nio.channels.FileChannel", List.of("truncate", "write", "transferTo", "transferFrom")),
			Map.entry("java.nio.channels.AsynchronousFileChannel", List.of("truncate", "write")),
			// Note: newByteChannel is intentionally NOT included here - it's in
			// METHODS_WHICH_CAN_READ_FILES.
			// The actual operation is determined by OpenOptions via deriveActionChecks().
			Map.entry("java.nio.file.spi.FileSystemProvider",
					List.of("copy", "getFileAttributeView", "move", "newOutputStream", "setAttribute")),
			Map.entry("java.lang.ProcessBuilder", List.of("redirectOutput", "redirectError")),
			Map.entry("java.lang.ProcessBuilder$Redirect", List.of("to", "appendTo")),
			Map.entry("javax.imageio.stream.FileImageOutputStream", List.of("<init>")),
			// These name a file that the JDK writes later on another thread or natively, so
			// no inner opening is seen.
			Map.entry("com.sun.management.HotSpotDiagnosticMXBean", List.of("dumpHeap", "dumpThreads")),
			Map.entry("java.net.http.HttpResponse$BodyHandlers", List.of("ofFile", "ofFileDownload")),
			Map.entry("java.net.http.HttpResponse$BodySubscribers", List.of("ofFile")),
			// javax.print
			Map.entry("javax.print.DocPrintJob", List.of("print")),
			// javax.imageio
			Map.entry("javax.imageio.ImageIO", List.of("write", "createImageOutputStream")),
			// javax.sound
			Map.entry("javax.sound.sampled.AudioSystem", List.of("write")),
			// javax.xml
			Map.entry("javax.xml.transform.Transformer", List.of("transform")),
			Map.entry("javax.xml.bind.Marshaller", List.of("marshal")));
	// </editor-fold>

	// <editor-fold desc="Execute Path">
	/**
	 * This map contains the methods which can execute files. The map keys represent
	 * class names, and the values are lists of method names that are considered to
	 * be file execute operations. Note: Runtime.exec and
	 * ProcessBuilder.start/startPipeline are handled by the Command System instead,
	 * as they execute commands rather than individual files.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_CAN_EXECUTE_FILES = Map.ofEntries(
			// java.lang - only load/loadLibrary, not exec (handled by Command System)
			Map.entry("java.lang.Runtime", List.of("load", "loadLibrary")),
			Map.entry("java.lang.System", List.of("load", "loadLibrary")),
			// Desktop.open/edit/print/browse/browseFileDirectory launch an external
			// application to act on the file or URI, so they are an execute (launch)
			// operation rather than a file read.
			Map.entry("java.awt.Desktop", List.of("open", "edit", "print", "browse", "browseFileDirectory")));
	// Note: ProcessBuilder is handled entirely by Command System

	/**
	 * The class holding the JDK method both public {@code loadLibrary} methods pass
	 * every library load on to. Only the class is chosen through this map; the
	 * method itself is chosen by {@link #getLoadLibrary0Matcher()}.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_LOAD_LIBRARIES_FOR_A_CALLER = Map
			.of("java.lang.Runtime", List.of("loadLibrary0"));

	/**
	 * Selects exactly {@code java.lang.Runtime.loadLibrary0(Class, String)}
	 * returning {@code void}, by its declaring class, name, parameter types and
	 * return type rather than by name alone.
	 *
	 * @return the matcher of that one method
	 */
	static ElementMatcher<MethodDescription> getLoadLibrary0Matcher() {
		return ElementMatchers.<MethodDescription>isDeclaredBy(Runtime.class).and(ElementMatchers.named("loadLibrary0"))
				.and(ElementMatchers.takesArguments(2)).and(ElementMatchers.takesArgument(0, Class.class))
				.and(ElementMatchers.takesArgument(1, String.class)).and(ElementMatchers.returns(void.class));
	}
	// </editor-fold>

	// <editor-fold desc="Delete Path">
	/**
	 * This map contains the methods which can delete files. The map keys represent
	 * class names, and the values are lists of method names that are considered to
	 * be file delete operations.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_CAN_DELETE_FILES = Map.ofEntries(
			// java.awt
			// Desktop.moveToTrash deletes a file; the AspectJ backend already treats it as
			// a delete, so the instrumentation backend must too (engine symmetry).
			Map.entry("java.awt.Desktop", List.of("moveToTrash")),
			// java.io
			Map.entry("java.io.File", List.of("delete", "deleteOnExit", "renameTo")),
			// java.nio
			Map.entry("java.nio.file.Files", List.of("delete", "deleteIfExists", "move")),
			Map.entry("java.nio.file.spi.FileSystemProvider", List.of("delete", "deleteIfExists", "move")),
			Map.entry("java.nio.file.SecureDirectoryStream", List.of("deleteFile", "deleteDirectory", "move")),
			// Preferences.removeNode removes the node from the backing store, so it is a
			// delete and is checked against the delete allow-list, not overwrite.
			Map.entry("java.util.prefs.Preferences", List.of("removeNode")),
			Map.entry("org.apache.commons.io.FileUtils", List.of("forceDelete")));
	// </editor-fold>

	// <editor-fold desc="Inspect Path">
	/**
	 * Methods that answer a question about a file without opening it, such as
	 * whether it exists or how large it is. A question is permitted below any path
	 * a file rule names, whichever action that rule permits.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_CAN_INSPECT_FILES = Map
			.ofEntries(
					Map.entry("java.nio.file.Files",
							List.of("exists", "notExists", "isDirectory", "isRegularFile", "isSymbolicLink",
									"isReadable", "isWritable", "isExecutable", "isHidden", "isSameFile", "size",
									"getLastModifiedTime", "getOwner", "getPosixFilePermissions", "readAttributes",
									"getAttribute", "getFileStore", "readSymbolicLink")),
					Map.entry("java.nio.file.Path", List.of("toRealPath")),
					Map.entry("java.nio.file.spi.FileSystemProvider",
							List.of("checkAccess", "exists", "readAttributes", "readAttributesIfExists", "getFileStore",
									"isHidden", "isSameFile", "readSymbolicLink")),
					Map.entry("java.io.File",
							List.of("exists", "isFile", "isDirectory", "isHidden", "length", "lastModified", "canRead",
									"canWrite", "canExecute", "getFreeSpace", "getTotalSpace", "getUsableSpace")),
					Map.entry("javax.swing.filechooser.FileSystemView",
							List.of("isRoot", "isTraversable", "getSystemDisplayName", "getSystemTypeDescription",
									"getSystemIcon", "isFileSystem", "isHiddenFile", "isFileSystemRoot", "isDrive",
									"isFloppyDrive", "isComputerNode", "getParentDirectory", "isLink",
									"getLinkLocation")));
	// </editor-fold>

	// <editor-fold desc="Create Path">
	/**
	 * Methods that can create new files or directories (including links). Note:
	 * Files.write and Files.writeString are NOT included here because they default
	 * to TRUNCATE_EXISTING behaviour. When called with CREATE or CREATE_NEW
	 * options, the deriveActionChecks method will detect these options and properly
	 * classify as "create".
	 */
	public static final Map<String, List<String>> METHODS_WHICH_CAN_CREATE_FILES = Map.ofEntries(
			Map.entry("java.io.File", List.of("createNewFile", "createTempFile", "mkdir", "mkdirs")),
			Map.entry("java.io.FileOutputStream", List.of("<init>")),
			Map.entry("java.io.FileWriter", List.of("<init>")), Map.entry("java.io.PrintWriter", List.of("<init>")),
			Map.entry("java.io.RandomAccessFile", List.of("<init>")),
			Map.entry("javax.swing.filechooser.FileSystemView", List.of("createNewFolder")),
			// Note: FileChannel.open, AsynchronousFileChannel.open, and
			// Files.newByteChannel are
			// intentionally NOT included here. These methods are in
			// METHODS_WHICH_CAN_READ_FILES, and the
			// actual operation is determined by OpenOptions via deriveActionChecks().
			// Methods like
			// Files.readString() and Files.readAllLines() internally call newByteChannel()
			// with
			// default READ-only options.
			Map.entry("java.nio.file.Files",
					List.of("createDirectories", "createDirectory", "createFile", "createLink", "createTempDirectory",
							"createTempFile", "createSymbolicLink", "newBufferedWriter", "newOutputStream")),
			// Preferences.node(path) and the userNodeForPackage/systemNodeForPackage
			// factories create the node and any missing ancestors in the backing store,
			// like File.mkdir, so they are creates. importPreferences creates every
			// missing node its XML names, so it is a create as well as an overwrite.
			// userRoot and systemRoot can create the store's directory and its
			// modification file on first access, so they are creates as well as reads.
			Map.entry("java.util.prefs.Preferences",
					List.of("node", "userNodeForPackage", "systemNodeForPackage", "importPreferences", "userRoot",
							"systemRoot")),
			Map.entry("java.nio.file.spi.FileSystemProvider",
					List.of("createDirectory", "createLink", "createSymbolicLink")));
	// </editor-fold>

	// <editor-fold desc="Open with an option set">
	/**
	 * The classes whose methods open a file with their options as a set. Only the
	 * classes are chosen through this map; the methods are chosen by
	 * {@link #getOpenWithOptionSetMatcher()}.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_OPEN_WITH_AN_OPTION_SET = Map.ofEntries(
			Map.entry("java.nio.file.Files", List.of("newByteChannel")),
			Map.entry("java.nio.channels.FileChannel", List.of("open")),
			Map.entry("java.nio.channels.AsynchronousFileChannel", List.of("open")),
			Map.entry("java.nio.file.spi.FileSystemProvider",
					List.of("newAsynchronousFileChannel", "newByteChannel", "newFileChannel")),
			Map.entry("java.nio.file.SecureDirectoryStream", List.of("newByteChannel")));

	/**
	 * Selects the methods that open a file with their options as a set, by name and
	 * parameter types, in the class that declares them or in any implementation: a
	 * path first, the option set second, the attributes last, with an executor
	 * before them for asynchronous channels, returning the channel the API names.
	 * Bridges and abstract methods are left out, so each opening is advised once,
	 * where it runs.
	 *
	 * @return the matcher of those methods
	 */
	public static ElementMatcher.Junction<MethodDescription> getOpenWithOptionSetMatcher() {
		return opensWithAnOptionSet("java.nio.file.Files", "newByteChannel", false,
				java.nio.channels.SeekableByteChannel.class)
						.or(opensWithAnOptionSet("java.nio.channels.FileChannel", "open", false,
								java.nio.channels.FileChannel.class))
						.or(opensWithAnOptionSet("java.nio.channels.AsynchronousFileChannel", "open", true,
								java.nio.channels.AsynchronousFileChannel.class))
						.or(opensWithAnOptionSet("java.nio.file.spi.FileSystemProvider", "newByteChannel", false,
								java.nio.channels.SeekableByteChannel.class))
						.or(opensWithAnOptionSet("java.nio.file.spi.FileSystemProvider", "newFileChannel", false,
								java.nio.channels.FileChannel.class))
						.or(opensWithAnOptionSet("java.nio.file.spi.FileSystemProvider", "newAsynchronousFileChannel",
								true, java.nio.channels.AsynchronousFileChannel.class))
						.or(opensWithAnOptionSet("java.nio.file.SecureDirectoryStream", "newByteChannel", false,
								java.nio.channels.SeekableByteChannel.class));
	}

	/**
	 * Selects one opening with an option set by its owner, name and parameter
	 * types. The path may be declared as {@code Path} or, in a secure directory
	 * stream, as its type variable's {@code Object}.
	 *
	 * @param owner         the class or interface that declares the opening
	 * @param name          the method name
	 * @param takesExecutor whether an executor comes before the attributes
	 * @param returned      the channel type the opening returns, or a subtype
	 * @return the matcher of that opening and its implementations
	 */
	private static ElementMatcher.Junction<MethodDescription> opensWithAnOptionSet(String owner, String name,
			boolean takesExecutor, Class<?> returned) {
		ElementMatcher.Junction<TypeDescription> ownerOrImplementation = ElementMatchers.<TypeDescription>named(owner)
				.or(ElementMatchers.hasSuperType(ElementMatchers.named(owner)));
		int attributes = takesExecutor ? 3 : 2;
		ElementMatcher.Junction<MethodDescription> matcher = ElementMatchers.<MethodDescription>named(name)
				.and(ElementMatchers.isDeclaredBy(ownerOrImplementation))
				.and(ElementMatchers.not(ElementMatchers.isBridge()))
				.and(ElementMatchers.not(ElementMatchers.isAbstract()))
				.and(ElementMatchers.takesArguments(attributes + 1))
				.and(ElementMatchers.takesArgument(0,
						ElementMatchers.<TypeDescription>is(java.nio.file.Path.class)
								.or(ElementMatchers.is(Object.class))))
				.and(ElementMatchers.takesArgument(1, java.util.Set.class))
				.and(ElementMatchers.returns(ElementMatchers.isSubTypeOf(returned)))
				.and(ElementMatchers.takesArgument(attributes, java.nio.file.attribute.FileAttribute[].class));
		if (takesExecutor) {
			matcher = matcher.and(ElementMatchers.takesArgument(2, java.util.concurrent.ExecutorService.class));
		}
		return matcher;
	}
	// </editor-fold>

	// <editor-fold desc="Create Thread">
	/**
	 * This map contains the methods which can create threads. The map keys
	 * represent class names, and the values are lists of method names that are
	 * considered to be thread create operations.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_CAN_CREATE_THREADS = Map.ofEntries(
			// java.lang
			Map.entry("java.lang.Thread", List.of("start", "startVirtualThread")),
			// Binary nested-class names ($, not .) so ByteBuddy's named(...) matcher
			// resolves them; the dotted source names never matched
			// TypeDescription.getName().
			// Thread.Builder declares start(Runnable) but no run(): the former "run" entry
			// matched no method (a phantom) and is dropped so this mirrors the AspectJ
			// backend, which weaves only Thread$Builder+.start.
			Map.entry("java.lang.Thread$Builder", List.of("start")),
			Map.entry("java.lang.Thread$Builder$OfPlatform", List.of("start")),
			Map.entry("java.lang.ThreadGroup", List.of("newThread")),
			// java.util
			Map.entry("java.util.Collection", List.of("parallelStream")),
			Map.entry("java.util.stream.Stream", List.of("parallel", "concat")),
			Map.entry("java.util.stream.IntStream", List.of("concat")),
			Map.entry("java.util.stream.LongStream", List.of("concat")),
			Map.entry("java.util.stream.DoubleStream", List.of("concat")),
			Map.entry("java.util.stream.BaseStream", List.of("parallel")),
			Map.entry("java.util.concurrent.Executor", List.of("execute")),
			Map.entry("java.util.concurrent.ExecutorService", List.of("submit", "invokeAll", "invokeAny", "execute")),
			Map.entry("java.util.concurrent.AbstractExecutorService", List.of("submit", "invokeAll", "invokeAny")),
			Map.entry("java.util.concurrent.ThreadPoolExecutor", List.of("submit", "execute")),
			Map.entry("java.util.concurrent.ScheduledExecutorService",
					List.of("schedule", "scheduleAtFixedRate", "scheduleWithFixedDelay")),
			Map.entry("java.util.concurrent.ScheduledThreadPoolExecutor",
					List.of("schedule", "scheduleAtFixedRate", "scheduleWithFixedDelay")),
			Map.entry("java.util.concurrent.CompletableFuture",
					List.of("runAsync", "supplyAsync", "thenApplyAsync", "thenCombineAsync", "thenAcceptAsync",
							"thenRunAsync", "thenComposeAsync", "thenAcceptBothAsync", "runAfterBothAsync",
							"applyToEitherAsync", "acceptEitherAsync", "runAfterEitherAsync", "whenCompleteAsync",
							"handleAsync", "exceptionallyAsync", "exceptionallyComposeAsync", "completeAsync",
							"completeOnTimeout", "orTimeout")),
			// The bulk operations with a threshold may run on the common fork-join pool,
			// so they count as the implicit parallel operation.
			Map.entry("java.util.concurrent.ConcurrentHashMap",
					List.of("forEach", "forEachKey", "forEachValue", "forEachEntry", "search", "searchKeys",
							"searchValues", "searchEntries", "reduce", "reduceToDouble", "reduceToLong", "reduceToInt",
							"reduceKeys", "reduceKeysToDouble", "reduceKeysToLong", "reduceKeysToInt", "reduceValues",
							"reduceValuesToDouble", "reduceValuesToLong", "reduceValuesToInt", "reduceEntries",
							"reduceEntriesToDouble", "reduceEntriesToLong", "reduceEntriesToInt")),
			Map.entry("java.util.concurrent.ForkJoinPool", List.of("submit", "execute")),
			Map.entry("java.util.concurrent.ThreadFactory", List.of("newThread")),
			Map.entry("java.util.concurrent.Executors$DelegatedExecutorService",
					List.of("submit", "invokeAll", "invokeAny")),
			Map.entry("java.util.concurrent.Executors$DefaultThreadFactory", List.of("newThread")),
			Map.entry("java.util.concurrent.ExecutorCompletionService", List.of("submit")),
			Map.entry("java.util.concurrent.SubmissionPublisher", List.of("submit", "offer")),
			// The parallel array operations run on the common fork-join pool, so they
			// count as the implicit parallel operation, as in the AspectJ backend.
			Map.entry("java.util.Arrays", List.of("parallelSort", "parallelPrefix", "parallelSetAll")),
			// A stream made here can be parallel from the start, without a call of
			// parallel() or parallelStream().
			Map.entry("java.util.stream.StreamSupport", List.of("stream", "intStream", "longStream", "doubleStream")));
	// </editor-fold>

	// <editor-fold desc="Load image">
	/**
	 * The method through which the JDK hands an image to its loading threads.
	 * Nothing is refused there, Ares only loads the JDK's own icons without them.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_LOAD_IMAGES = Map.of("sun.awt.image.ImageFetcher",
			List.of("add"));

	/**
	 * Selects that method of the JDK.
	 *
	 * @return the matcher of that method
	 */
	static ElementMatcher.Junction<MethodDescription> getLoadImageMatcher() {
		return ElementMatchers.<MethodDescription>named("add").and(ElementMatchers.takesArguments(1))
				.and(ElementMatchers.returns(boolean.class)).and(ElementMatchers.isStatic())
				.and(ElementMatchers.isDeclaredBy(ElementMatchers.named("sun.awt.image.ImageFetcher")));
	}
	// </editor-fold>

	// <editor-fold desc="Execute command">
	/**
	 * This map contains the methods which can execute commands. The map keys
	 * represent class names, and the values are lists of method names that are
	 * considered to be command execution operations. Creating a
	 * {@code ProcessBuilder} starts nothing and its command may still change, so
	 * the command is checked when the builder is started.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_CAN_EXECUTE_COMMANDS = Map.ofEntries(
			// java.lang
			Map.entry("java.lang.Runtime", List.of("exec")),
			Map.entry("java.lang.ProcessBuilder", List.of("start", "startPipeline")));

	/**
	 * The method with which a fork-join pool starts a worker. Nothing is refused
	 * there, a pool that gets no further worker only goes on with those it has.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_START_WORKERS = Map
			.of("java.util.concurrent.ForkJoinPool", List.of("createWorker"));

	/**
	 * Selects the JDK's own method that starts a worker, but no method of the same
	 * name in a pool of the supervised code.
	 *
	 * @return the matcher of that method
	 */
	static ElementMatcher.Junction<MethodDescription> getStartWorkerMatcher() {
		return ElementMatchers.<MethodDescription>named("createWorker").and(ElementMatchers.takesNoArguments())
				.and(ElementMatchers.returns(boolean.class)).and(ElementMatchers.isPrivate())
				.and(ElementMatchers.isDeclaredBy(ElementMatchers.named("java.util.concurrent.ForkJoinPool")));
	}
	// </editor-fold>

	// <editor-fold desc="Network accept">
	/**
	 * The JDK methods that finish accepting a connection. Nothing is refused there,
	 * Ares only remembers the connection. The last one exists on Windows only.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_ACCEPT_CONNECTIONS = Map.of("java.net.ServerSocket",
			List.of("implAccept"), "sun.nio.ch.ServerSocketChannelImpl", List.of("finishAccept"),
			"sun.nio.ch.UnixAsynchronousServerSocketChannelImpl", List.of("finishAccept"),
			"sun.nio.ch.WindowsAsynchronousServerSocketChannelImpl$AcceptTask", List.of("<init>"));
	// </editor-fold>

	// <editor-fold desc="Network proxies">
	/**
	 * The method the JDK asks for a proxy before it connects. A selector of the
	 * student code is watched too. Only the classes are chosen through this map,
	 * the method is chosen by {@link #getChooseProxyMatcher()}.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_CHOOSE_PROXIES = Map.of("java.net.ProxySelector",
			List.of("select"));

	/**
	 * Selects the method that names the proxies for an address, but no other method
	 * of the same name.
	 *
	 * @return the matcher of that method
	 */
	static ElementMatcher.Junction<MethodDescription> getChooseProxyMatcher() {
		return ElementMatchers.<MethodDescription>named("select")
				.and(ElementMatchers.takesArguments(java.net.URI.class));
	}
	// </editor-fold>

	// <editor-fold desc="Network connect">
	/**
	 * This map contains the methods which can connect to network targets.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_CAN_CONNECT_TO_NETWORK = Map.ofEntries(
			Map.entry("java.net.Socket", List.of("connect", "<init>")),
			// A server socket opens a port others connect to, so binding one needs the
			// same allowance as connecting to that host and port.
			Map.entry("java.net.ServerSocket", List.of("bind")),
			Map.entry("sun.nio.ch.ServerSocketChannelImpl", List.of("bind")),
			Map.entry("sun.nio.ch.AsynchronousServerSocketChannelImpl", List.of("bind")),
			Map.entry("java.net.DatagramSocket", List.of("bind", "connect", "<init>")),
			Map.entry("java.net.NetMulticastSocket", List.of("connect", "connectInternal", "<init>")),
			Map.entry("java.nio.channels.DatagramChannel", List.of("bind", "connect", "<init>", "open")),
			Map.entry("sun.nio.ch.DatagramChannelImpl", List.of("connect", "<init>")),
			Map.entry("java.nio.channels.SocketChannel", List.of("connect", "<init>", "open")),
			Map.entry("sun.nio.ch.SocketChannelImpl", List.of("connect", "<init>")),
			Map.entry("java.nio.channels.AsynchronousSocketChannel", List.of("connect", "<init>", "open")),
			Map.entry("sun.nio.ch.UnixAsynchronousSocketChannelImpl", List.of("connect", "implConnect", "<init>")),
			Map.entry("sun.nio.ch.WindowsAsynchronousSocketChannelImpl", List.of("connect", "implConnect", "<init>")),
			// sun.nio.ch.Net is the shared OS-level entry point used by every NIO channel
			// implementation (Socket, DatagramChannel, AsynchronousSocketChannel) before
			// touching the network. Instrumenting it catches all of these even when the
			// concrete *ChannelImpl class loads in a way our advice does not directly hook.
			Map.entry("sun.nio.ch.Net", List.of("connect", "connect0", "connectIPv4", "connectIPv6")),
			Map.entry("java.net.HttpURLConnection", List.of("connect", "<init>")),
			Map.entry("javax.net.ssl.HttpsURLConnection", List.of("connect", "<init>")),
			Map.entry("javax.net.SocketFactory", List.of("createSocket")),
			Map.entry("javax.net.ssl.SSLSocketFactory", List.of("createSocket")),
			// openStream is also a file-read pointcut (METHODS_WHICH_CAN_READ_FILES); it is
			// additionally a network connect because for a non-file URL it opens a
			// connection. The file-read advice ignores non-file URLs and the network advice
			// ignores file URLs, so classifying it as both gives full coverage in either
			// engine without false positives. This matches the AspectJ pointcuts.
			Map.entry("java.net.URL", List.of("openConnection", "openStream")),
			Map.entry("java.net.URLConnection", List.of("connect")),
			// Looking up a host or an address asks a name service, and reaching one asks
			// the host itself.
			Map.entry("java.net.InetAddress", List.of("getByName", "getAllByName", "getLocalHost", "getHostName",
					"getCanonicalHostName", "isReachable")),
			Map.entry("java.net.InetSocketAddress", List.of("getHostName", "<init>")));
	// </editor-fold>

	// <editor-fold desc="Network send">
	/**
	 * This map contains the methods which can send data over the network.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_CAN_SEND_TO_NETWORK = Map.ofEntries(
			Map.entry("java.net.Socket", List.of("getOutputStream", "sendUrgentData")),
			Map.entry("java.net.DatagramSocket", List.of("send")),
			Map.entry("java.net.NetMulticastSocket", List.of("send")),
			Map.entry("java.nio.channels.DatagramChannel", List.of("send", "write")),
			Map.entry("sun.nio.ch.DatagramChannelImpl", List.of("send", "write")),
			Map.entry("java.nio.channels.SocketChannel", List.of("write")),
			// The streams the JDK makes from a socket channel write through this method.
			Map.entry("sun.nio.ch.SocketChannelImpl", List.of("write", "blockingWriteFully")),
			Map.entry("java.nio.channels.AsynchronousSocketChannel", List.of("write")),
			Map.entry("java.net.http.HttpClient", List.of("send", "sendAsync")),
			Map.entry("java.net.URLConnection", List.of("getOutputStream")),
			Map.entry("java.net.HttpURLConnection", List.of("getOutputStream")));
	// </editor-fold>

	// <editor-fold desc="Network receive">
	/**
	 * This map contains the methods which can receive data from the network.
	 */
	public static final Map<String, List<String>> METHODS_WHICH_CAN_RECEIVE_FROM_NETWORK = Map.ofEntries(
			Map.entry("java.net.DatagramSocket", List.of("receive")),
			Map.entry("java.net.NetMulticastSocket", List.of("receive")),
			Map.entry("java.nio.channels.DatagramChannel", List.of("receive", "read")),
			Map.entry("sun.nio.ch.DatagramChannelImpl", List.of("receive", "read")),
			Map.entry("java.nio.channels.SocketChannel", List.of("read")),
			// The streams the JDK makes from a socket channel read through this method.
			Map.entry("sun.nio.ch.SocketChannelImpl", List.of("read", "blockingRead")),
			Map.entry("java.nio.channels.AsynchronousSocketChannel", List.of("read")),
			Map.entry("java.net.Socket", List.of("getInputStream")),
			Map.entry("java.net.URLConnection", List.of("getInputStream")),
			Map.entry("java.net.HttpURLConnection", List.of("getInputStream")));
	// </editor-fold>
}
