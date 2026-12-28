package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SecureDirectoryStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.Handle;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;
import net.bytebuddy.jar.asm.Type;
import net.bytebuddy.utility.OpenedClassReader;

import de.tum.cit.ase.ares.api.aop.java.instrumentation.pointcut.JavaInstrumentationPointcutDefinitions;

/**
 * Searches the JDK for methods that are given a file and open it, and compares
 * them with the pointcuts. AspectJ sees only the call the supervised code
 * makes, so such a method needs a pointcut of its own; the instrumentation also
 * sees the opening inside the JDK. The search leaves out the packages for
 * providers, incubating modules, arrays of texts, and methods that are given
 * only a {@code URL} or a {@code URI}.
 */
class JdkFileOpeningCoverageTest {

	/**
	 * The folder of the AspectJ sources.
	 */
	private static final Path ASPECTS = Path
			.of("src/main/java/de/tum/cit/ase/ares/api/aop/java/aspectj/adviceandpointcut");

	/**
	 * The JDK methods that open the file they are given, as owner and name with the
	 * start of the descriptor.
	 */
	private static final Pattern OPENING = Pattern
			.compile("java\\.io\\.(FileInputStream|FileOutputStream|RandomAccessFile)\\.<init>"
					+ "\\(L(java/io/File|java/lang/String);.*"
					+ "|java\\.io\\.File\\.(createNewFile|delete|deleteOnExit|mkdir|renameTo|setLastModified"
					+ "|setReadOnly|setWritable|setReadable|setExecutable)\\(.*"
					+ "|java\\.nio\\.file\\.spi\\.FileSystemProvider\\.(new|create|delete|copy|move).*"
					+ "|java\\.nio\\.file\\.Files\\.(new|create|delete|copy|move|write|readAll|readString|lines).*"
					+ "|java\\.nio\\.channels\\.(Asynchronous)?FileChannel\\.open.*"
					+ "|java\\.util\\.zip\\.ZipFile\\.<init>\\(Ljava/(io/File|lang/String);.*");

	/**
	 * A parameter that can carry a file from one method to the next. An array of
	 * texts is a command line and names no single file.
	 */
	private static final Pattern CARRIES_A_FILE = Pattern
			.compile("(?<!\\[)Ljava/lang/String;|Ljava/(io/File|nio/file/Path|net/UR[IL]);");

	/**
	 * A parameter that is a file or a text.
	 */
	private static final Pattern NAMES_A_FILE = Pattern.compile("(?<!\\[)Ljava/(lang/String|io/File|nio/file/Path);");

	/**
	 * A parameter that is a file.
	 */
	private static final Pattern FILE_PARAMETER = Pattern.compile("Ljava/(io/File|nio/file/Path);");

	/**
	 * Classes the search does not pass through: they carry texts of every kind, and
	 * a file such a class opens is one of the JDK's own.
	 */
	private static final Pattern NOT_FOLLOWED = Pattern
			.compile("java\\.lang\\.(?!Process|Runtime\\.|classfile).*|jdk\\.internal\\.util\\..*"
					+ "|(java|sun)\\.security\\.(util\\.)?Security.*|java\\.util\\.ResourceBundle.*"
					+ "|jdk\\.xml\\.internal\\.SecuritySupport.*");

	/**
	 * Methods the search finds that need no pointcut, each with the reason.
	 */
	private static final Map<String, String> NOT_CHECKED = Map.ofEntries(
			Map.entry("java.lang.Runtime.exec", "starts a command, which the command check covers"),
			Map.entry("java.lang.module.ModuleReader.open", "takes the name of a resource in a module"),
			Map.entry("java.lang.module.ModuleReader.read", "takes the name of a resource in a module"),
			Map.entry("java.security.Provider.configure", "takes the settings of a provider"),
			Map.entry("javax.management.loading.MLet.findLibrary", "takes a library name, not a file"),
			Map.entry("javax.tools.JavaFileManager.list", "takes the name of a package"),
			Map.entry("javax.xml.catalog.CatalogResolver.resolve", "takes an identifier, not a file"),
			Map.entry("javax.xml.catalog.CatalogResolver.resolveEntity", "takes an identifier, not a file"),
			Map.entry("javax.xml.catalog.CatalogResolver.resolveResource", "takes an identifier, not a file"),
			Map.entry("javax.xml.stream.XMLOutputFactory.createXMLEventWriter", "takes an open stream"),
			Map.entry("javax.xml.stream.XMLOutputFactory.createXMLStreamWriter", "takes an open stream"),
			Map.entry("javax.xml.stream.XMLResolver.resolveEntity", "takes an identifier, not a file"),
			Map.entry("jdk.jshell.execution.JdiInitiator.runListenProcess", "takes the address of a debugger"));

	/**
	 * Methods only the AspectJ list names, by action. They open their file inside
	 * the JDK while the supervised code is still on the stack, so the
	 * instrumentation sees that inner opening.
	 */
	private static final Map<String, Set<String>> ONLY_ASPECTJ = Map.of("create",
			Set.of("java.io.BufferedOutputStream.<init>", "javax.imageio.ImageIO.setCacheDirectory",
					"javax.imageio.stream.FileCacheImageOutputStream.<init>"),
			"delete", Set.of("javax.swing.plaf.basic.BasicDirectoryModel.renameFile"), "overwrite",
			Set.of("java.awt.color.ICC_Profile.write", "java.lang.classfile.ClassFile.buildModuleTo",
					"java.lang.classfile.ClassFile.buildTo", "javax.sound.midi.MidiSystem.write",
					"javax.sound.midi.spi.MidiFileWriter.write", "javax.sound.sampled.spi.AudioFileWriter.write",
					"jdk.management.jfr.FlightRecorderMXBean.copyTo", "org.w3c.dom.ls.LSSerializer.writeToURI",
					"javax.swing.plaf.basic.BasicDirectoryModel.renameFile",
					"javax.xml.transform.stream.StreamResult.<init>",
					"javax.xml.transform.stream.StreamResult.setSystemId", "jdk.jfr.Recording.dump",
					"jdk.jfr.Recording.setDestination", "jdk.jfr.consumer.RecordingFile.write",
					"jdk.jfr.consumer.RecordingStream.dump", "jdk.management.jfr.RemoteRecordingStream.<init>",
					"jdk.management.jfr.RemoteRecordingStream.dump"),
			"read",
			Set.of("java.io.RandomAccessFile.read", "java.lang.Class.getResourceAsStream",
					"java.awt.color.ICC_Profile.getInstance", "java.lang.classfile.ClassFile.parse",
					"java.lang.classfile.ClassFile.verify", "java.security.KeyStore.Builder.newInstance",
					"java.security.KeyStore.getInstance", "javax.sound.SoundClip.createSoundClip",
					"javax.sound.midi.MidiSystem.getMidiFileFormat", "javax.sound.midi.MidiSystem.getSequence",
					"javax.sound.midi.spi.MidiFileReader.getMidiFileFormat",
					"javax.sound.midi.spi.MidiFileReader.getSequence",
					"javax.sound.midi.spi.SoundbankReader.getSoundbank",
					"javax.sound.sampled.spi.AudioFileReader.getAudioFileFormat",
					"javax.sound.sampled.spi.AudioFileReader.getAudioInputStream",
					"javax.sound.sampled.AudioSystem.getAudioFileFormat", "javax.swing.ImageIcon.<init>",
					"javax.xml.catalog.CatalogManager.catalog", "javax.xml.catalog.CatalogManager.catalogResolver",
					"javax.xml.transform.stream.StreamSource.<init>",
					"javax.xml.transform.stream.StreamSource.setSystemId",
					"javax.xml.validation.SchemaFactory.newSchema", "jdk.jfr.Configuration.create",
					"jdk.jfr.consumer.EventStream.openFile", "jdk.jfr.consumer.RecordingFile.<init>",
					"jdk.jfr.consumer.RecordingFile.readAllEvents"));

	/**
	 * One class of the running JDK.
	 *
	 * @param parents the superclass and the interfaces
	 * @param methods the methods with their descriptors, each with its access flags
	 * @param open    whether other modules can use the class
	 */
	private record JdkClass(List<String> parents, Map<String, Integer> methods, boolean open) {
	}

	/**
	 * The classes of the running JDK by name.
	 */
	private final Map<String, JdkClass> classes = new HashMap<>();

	/**
	 * The methods each method calls.
	 */
	private final Map<String, Set<String>> calls = new HashMap<>();

	/**
	 * The search covers methods that are given a {@code File}, a {@code Path} or a
	 * text, in the packages meant for general use. Each one it finds has a pointcut
	 * for its parameters, or a reason why it needs none.
	 *
	 * @throws IOException if the JDK or the pointcuts cannot be read
	 */
	@Test
	void everyJdkMethodThatOpensANamedFileIsChecked() throws IOException {
		readTheJdk();
		Set<String> found = publicMethodsReachingAnOpening();
		assertThat(found.stream().map(JdkFileOpeningCoverageTest::withoutParameters)).contains(
				"javax.sound.midi.MidiSystem.getSequence", "java.awt.color.ICC_Profile.getInstance",
				"java.security.KeyStore.getInstance", "java.nio.file.Files.readString",
				"org.w3c.dom.ls.LSSerializer.writeToURI");
		Set<String> checked = new HashSet<>();
		aspectjMethods().values().forEach(checked::addAll);
		assertThat(found.stream().filter(method -> !NOT_CHECKED.containsKey(withoutParameters(method)))
				.filter(method -> isUnchecked(method, checked)))
						.as("JDK methods that open a named file and have no AspectJ pointcut").isEmpty();
	}

	/**
	 * A class of the code can extend a JDK class whose constructor opens a named
	 * file and hand it a text of its own. AspectJ sees only the outer constructor,
	 * so it has to know every such JDK class whose subclasses a pointcut covers.
	 * The two left out only make a temporary file in a folder. The search misses
	 * the log handler, which keeps the name in a field before it opens the file.
	 *
	 * @throws Exception if the JDK, the pointcuts or the list cannot be read
	 */
	@Test
	void everyJdkClassWhoseConstructorOpensANamedFileIsKnown() throws Exception {
		readTheJdk();
		Matcher covered = Pattern.compile("call\\(([\\w.]+)\\+\\.new\\(\\.\\.\\)\\)")
				.matcher(Files.readString(ASPECTS.resolve("JavaAspectJFileSystemPointcutDefinitions.aj")));
		Set<String> extendable = new HashSet<>();
		while (covered.find()) {
			extendable.add(covered.group(1));
		}
		Set<String> opening = new TreeSet<>();
		for (String method : publicMethodsReachingAnOpening()) {
			String type = method.substring(0, method.lastIndexOf('.', method.indexOf('(')));
			if (method.startsWith(type + ".<init>") && withParents(type).stream().anyMatch(extendable::contains)) {
				opening.add(type);
			}
		}
		opening.add("java.util.logging.FileHandler");
		opening.removeAll(Set.of("javax.imageio.stream.FileCacheImageInputStream",
				"javax.imageio.stream.FileCacheImageOutputStream"));
		Field known = JavaAspectJFileSystemAdviceDefinitions.class.getDeclaredField("CLASSES_OPENING_A_NAMED_FILE");
		known.setAccessible(true);
		assertThat((Set<?>) known.get(null)).isEqualTo(opening);
	}

	/**
	 * The JDK takes attribute views for its own work only in the methods the
	 * instrumentation knows. A new one would have the permission to overwrite asked
	 * of it, so it has to be looked at first. Methods in {@code sun.nio.fs} differ
	 * by system and are named without their class.
	 *
	 * @throws IOException if the JDK cannot be read
	 */
	@Test
	void everyJdkMethodThatTakesAnAttributeViewIsKnown() throws IOException {
		readTheJdk();
		Pattern taking = Pattern.compile(".*(?<!ZipPath)\\.getFileAttributeView\\(.*");
		Set<String> takers = new TreeSet<>();
		calls.forEach((method, called) -> {
			String name = method.substring(0, method.indexOf('('));
			if (!name.endsWith(".getFileAttributeView") && called.stream().anyMatch(taking.asMatchPredicate())) {
				takers.add(name.replaceFirst("^(sun\\.nio\\.fs)\\.\\w+", "$1"));
			}
		});
		assertThat(takers).contains("java.nio.file.Files.getOwner").isSubsetOf("java.nio.file.Files.getOwner",
				"java.nio.file.Files.setLastModifiedTime", "java.nio.file.Files.setOwner",
				"java.nio.file.Files.setPosixFilePermissions", "java.nio.file.CopyMoveHelper.copyToForeignTarget",
				"jdk.internal.jrtfs.JrtPath.copyToTarget", "jdk.nio.zipfs.ZipFileSystem.getPosixAttributes",
				"jdk.nio.zipfs.ZipFileSystem.initGroup", "sun.nio.fs.readAttributes",
				"sun.nio.fs.readAttributesIfExists", "sun.nio.fs.setAttribute");
	}

	/**
	 * Every method a secure directory stream adds has a pointcut, on every system,
	 * also where the JDK offers no such stream.
	 *
	 * @throws IOException if the pointcuts cannot be read
	 */
	@Test
	void everyMethodOfASecureDirectoryStreamIsChecked() throws IOException {
		Set<String> checked = new HashSet<>();
		aspectjMethods().values().forEach(checked::addAll);
		assertThat(Stream.of(SecureDirectoryStream.class.getDeclaredMethods()).map(
				method -> "java.nio.file.SecureDirectoryStream." + method.getName() + Type.getMethodDescriptor(method)))
						.isNotEmpty().noneMatch(method -> isUnchecked(method, checked));
	}

	/**
	 * Both back ends name the same methods for each action, but for the listed
	 * ones.
	 *
	 * @throws IOException if the pointcuts cannot be read
	 */
	@Test
	void bothBackEndsNameTheSameMethods() throws IOException {
		Map<String, Set<String>> aspectj = aspectjMethods();
		Map<String, Map<String, List<String>>> instrumentation = Map.of("read",
				JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_READ_FILES, "overwrite",
				JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_OVERWRITE_FILES, "create",
				JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_CREATE_FILES, "delete",
				JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_DELETE_FILES, "execute",
				JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_EXECUTE_FILES, "inspect",
				JavaInstrumentationPointcutDefinitions.METHODS_WHICH_CAN_INSPECT_FILES);
		assertThat(aspectj.keySet()).isEqualTo(instrumentation.keySet());
		instrumentation.forEach((action, types) -> {
			Set<String> expected = new TreeSet<>(ONLY_ASPECTJ.getOrDefault(action, Set.of()));
			types.forEach(
					(type, names) -> names.forEach(name -> assertThat(expected.add(type.replace('$', '.') + "." + name))
							.as("%s.%s for %s is listed once", type, name, action).isTrue()));
			assertThat(aspectj.get(action).stream().map(JdkFileOpeningCoverageTest::withoutParameters)).as(action)
					.hasSameElementsAs(expected);
		});
	}

	/**
	 * A pointcut that names only one overload of a method leaves the others
	 * unchecked.
	 */
	@Test
	void anotherOverloadIsUnchecked() {
		Set<String> checked = Set.of("a.B.read(java.io.File, ..)", "a.B.write(.., String...)", "a.B.any(..)");
		assertThat(isUnchecked("a.B.read(Ljava/io/File;I)V", checked)).isFalse();
		assertThat(isUnchecked("a.B.read(Ljava/lang/String;)V", checked)).isTrue();
		assertThat(isUnchecked("a.B.write(I[Ljava/lang/String;)V", checked)).isFalse();
		assertThat(isUnchecked("a.B.write([BI)V", checked)).isTrue();
		assertThat(isUnchecked("a.B.any()V", checked)).isFalse();
	}

	/**
	 * Reads the methods the AspectJ advice checks from its sources.
	 *
	 * @return the methods as class, name and parameter pattern, by action
	 * @throws IOException if a source cannot be read
	 */
	private static Map<String, Set<String>> aspectjMethods() throws IOException {
		String pointcuts = Files.readString(ASPECTS.resolve("JavaAspectJFileSystemPointcutDefinitions.aj"))
				.replaceAll("//[^\n]*", "");
		String advice = Files.readString(ASPECTS.resolve("JavaAspectJFileSystemAdviceDefinitions.aj"));
		Map<String, Set<String>> methodsByPointcut = new HashMap<>();
		Matcher pointcut = Pattern.compile("pointcut (\\w+)\\(\\):([^;]*);").matcher(pointcuts);
		while (pointcut.find()) {
			Set<String> methods = new TreeSet<>();
			Matcher call = Pattern.compile("call\\((?:\\* )?([\\w.]+?)\\+?\\.(\\w+)(\\([^)]*\\))")
					.matcher(pointcut.group(2));
			while (call.find()) {
				methods.add(
						call.group(1) + "." + ("new".equals(call.group(2)) ? "<init>" : call.group(2)) + call.group(3));
			}
			methodsByPointcut.put(pointcut.group(1), methods);
		}
		Map<String, Set<String>> methodsByAction = new TreeMap<>();
		Matcher check = Pattern.compile("before\\(\\):([^{]*)\\{\\s*checkFileSystemInteraction\\(\"(\\w+)\"")
				.matcher(advice);
		while (check.find()) {
			Matcher used = Pattern.compile("PointcutDefinitions\\.(\\w+)\\(\\)").matcher(check.group(1));
			while (used.find()) {
				methodsByAction.computeIfAbsent(check.group(2), action -> new TreeSet<>())
						.addAll(methodsByPointcut.get(used.group(1)));
			}
		}
		return methodsByAction;
	}

	/**
	 * Cuts the parameters off a method.
	 *
	 * @param method the method
	 * @return its class and name
	 */
	private static String withoutParameters(String method) {
		return method.substring(0, method.indexOf('('));
	}

	/**
	 * Tells whether no pointcut names a method with these parameters on its class
	 * or on a parent of it.
	 *
	 * @param method  the method as class, name and descriptor
	 * @param checked the methods the pointcuts name, with their parameter patterns
	 * @return whether the method is unchecked
	 */
	private boolean isUnchecked(String method, Set<String> checked) {
		String named = withoutParameters(method);
		int name = named.lastIndexOf('.');
		Set<String> names = new HashSet<>();
		withParents(named.substring(0, name))
				.forEach(type -> names.add(type.replace('$', '.') + named.substring(name)));
		StringBuilder types = new StringBuilder();
		for (Type type : Type.getArgumentTypes(method.substring(named.length()))) {
			types.append(type.getClassName().replace('$', '.')).append(',');
		}
		return checked.stream().filter(call -> names.contains(withoutParameters(call)))
				.noneMatch(call -> parameters(call).matcher(types).matches());
	}

	/**
	 * Turns the parameter pattern of a pointcut into one for a list of types that
	 * each end with a comma.
	 *
	 * @param call the method a pointcut names
	 * @return the pattern
	 */
	private static Pattern parameters(String call) {
		StringBuilder types = new StringBuilder();
		String list = call.substring(call.indexOf('(') + 1, call.length() - 1);
		for (String type : list.isBlank() ? new String[0] : list.split(",")) {
			String name = type.trim();
			if ("..".equals(name)) {
				types.append("(?:[^,]+,)*");
			} else {
				types.append(
						name.indexOf('.') < 0 || name.indexOf('.') == name.indexOf("...") ? "(?:java\\.lang\\.)?" : "")
						.append(Pattern.quote(name.replace("...", "[]"))).append(',');
			}
		}
		return Pattern.compile(types.toString());
	}

	/**
	 * Reads every class of the running JDK.
	 *
	 * @throws IOException if a class cannot be read
	 */
	private void readTheJdk() throws IOException {
		FileSystem jdk = FileSystems.getFileSystem(URI.create("jrt:/"));
		try (Stream<Path> files = Files.walk(jdk.getPath("/modules"))) {
			for (Path file : files.filter(path -> path.toString().endsWith(".class"))
					.filter(path -> !path.endsWith("module-info.class")).toList()) {
				String type = file.subpath(2, file.getNameCount()).toString().replaceFirst("\\.class$", "").replace('/',
						'.');
				String module = file.getName(1).toString();
				boolean exported = !module.startsWith("jdk.incubator.") && !type.matches(".*\\.spi\\.\\w+")
						&& ModuleLayer.boot().findModule(module)
								.map(found -> found.isExported(type.substring(0, Math.max(0, type.lastIndexOf('.')))))
								.orElse(false);
				readClass(type, exported, Files.readAllBytes(file));
			}
		}
	}

	/**
	 * Notes a class, its methods and the calls they make, also those behind a
	 * lambda.
	 *
	 * @param type     the class name
	 * @param exported whether its package is exported
	 * @param bytes    the class file
	 */
	private void readClass(String type, boolean exported, byte[] bytes) {
		Map<String, Integer> methods = new HashMap<>();
		List<String> parents = new ArrayList<>();
		ClassReader reader = OpenedClassReader.of(bytes);
		reader.accept(new ClassVisitor(OpenedClassReader.ASM_API) {
			@Override
			public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
					String[] exceptions) {
				methods.put(name + descriptor, access);
				Set<String> called = calls.computeIfAbsent(type + "." + name + descriptor, method -> new HashSet<>());
				return new MethodVisitor(OpenedClassReader.ASM_API) {
					@Override
					public void visitMethodInsn(int opcode, String owner, String callee, String calleeDescriptor,
							boolean isInterface) {
						called.add(owner.replace('/', '.') + "." + callee + calleeDescriptor);
					}

					@Override
					public void visitInvokeDynamicInsn(String callee, String calleeDescriptor, Handle bootstrap,
							Object... arguments) {
						for (Object argument : arguments) {
							if (argument instanceof Handle handle && handle.getDesc().startsWith("(")) {
								called.add(handle.getOwner().replace('/', '.') + "." + handle.getName()
										+ handle.getDesc());
							}
						}
					}
				};
			}
		}, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
		if (reader.getSuperName() != null) {
			parents.add(reader.getSuperName().replace('/', '.'));
		}
		for (String implemented : reader.getInterfaces()) {
			parents.add(implemented.replace('/', '.'));
		}
		classes.put(type, new JdkClass(parents, methods, exported && (reader.getAccess() & Opcodes.ACC_PUBLIC) != 0));
	}

	/**
	 * Follows the calls backwards from every opening, as long as the called method
	 * can be given a file.
	 *
	 * @return the usable methods that are given a file or a text and reach an
	 *         opening, as class, name and descriptor
	 */
	private Set<String> publicMethodsReachingAnOpening() {
		Map<String, Set<String>> callers = callersByMethod();
		Deque<String> open = new ArrayDeque<>(
				calls.keySet().stream().filter(method -> OPENING.matcher(method).matches()).toList());
		Set<String> reaching = new HashSet<>(open);
		while (!open.isEmpty()) {
			String method = open.poll();
			if (!carriesAFile(method)) {
				continue;
			}
			for (String caller : callers.getOrDefault(method, Set.of())) {
				if (reaching.add(caller)) {
					open.add(caller);
				}
			}
		}
		Set<String> usable = new TreeSet<>();
		for (String method : reaching) {
			String owner = method.substring(0, method.lastIndexOf('.', method.indexOf('(')));
			if (carriesAFile(method) && NAMES_A_FILE.matcher(method.substring(0, method.indexOf(')'))).find()) {
				String member = method.substring(owner.length() + 1);
				withParents(owner).stream().filter(type -> canBeCalled(type, member)).findFirst()
						.ifPresent(type -> usable.add(type + "." + member));
			}
		}
		return usable;
	}

	/**
	 * Tells whether code can call a method on this class. A class inside the JDK is
	 * called through the usable class or interface that declares the method.
	 *
	 * @param type   the class
	 * @param member the method name and descriptor
	 * @return whether it can
	 */
	private boolean canBeCalled(String type, String member) {
		if (!declares(type, member) || !classes.get(type).open()) {
			return false;
		}
		int access = classes.get(type).methods().get(member);
		return (access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) != 0 && (access & Opcodes.ACC_SYNTHETIC) == 0;
	}

	/**
	 * Turns the calls round. A call that hands on a file also counts for the
	 * classes that implement the called method, as the JDK's sound and file system
	 * providers do.
	 *
	 * @return the callers of each method
	 */
	private Map<String, Set<String>> callersByMethod() {
		Map<String, Set<String>> children = new HashMap<>();
		classes.forEach((type, read) -> read.parents()
				.forEach(parent -> children.computeIfAbsent(parent, name -> new HashSet<>()).add(type)));
		Map<String, Set<String>> callers = new HashMap<>();
		calls.forEach((caller, called) -> called.forEach(method -> {
			String owner = method.substring(0, method.lastIndexOf('.', method.indexOf('(')));
			String member = method.substring(owner.length() + 1);
			withParents(owner).stream().filter(type -> declares(type, member)).findFirst().ifPresent(
					type -> callers.computeIfAbsent(type + "." + member, name -> new HashSet<>()).add(caller));
			if (FILE_PARAMETER.matcher(member).find()) {
				reachable(owner, type -> children.getOrDefault(type, Set.of())).stream()
						.filter(type -> declares(type, member)).forEach(type -> callers
								.computeIfAbsent(type + "." + member, name -> new HashSet<>()).add(caller));
			}
		}));
		return callers;
	}

	/**
	 * Tells whether a method can be given a file and is followed.
	 *
	 * @param method the method with its descriptor
	 * @return whether the search goes on from it
	 */
	private static boolean carriesAFile(String method) {
		return !NOT_FOLLOWED.matcher(method).matches()
				&& CARRIES_A_FILE.matcher(method.substring(method.indexOf('('), method.indexOf(')'))).find();
	}

	/**
	 * Tells whether a class declares a method.
	 *
	 * @param type   the class
	 * @param member the method name and descriptor
	 * @return whether it does
	 */
	private boolean declares(String type, String member) {
		JdkClass read = classes.get(type);
		return read != null && read.methods().containsKey(member);
	}

	/**
	 * Returns a class and everything it extends or implements, nearest first.
	 *
	 * @param type the class
	 * @return the class and its parents
	 */
	private List<String> withParents(String type) {
		return reachable(type, name -> classes.containsKey(name) ? classes.get(name).parents() : List.of());
	}

	/**
	 * Collects what can be reached from a class, nearest first.
	 *
	 * @param start the class to start at
	 * @param next  what is reached from one class
	 * @return the classes reached, the start included
	 */
	private static List<String> reachable(String start,
			java.util.function.Function<String, ? extends Iterable<String>> next) {
		List<String> reached = new ArrayList<>(List.of(start));
		Set<String> seen = new HashSet<>(reached);
		for (int i = 0; i < reached.size(); i++) {
			for (String type : next.apply(reached.get(i))) {
				if (seen.add(type)) {
					reached.add(type);
				}
			}
		}
		return reached;
	}
}
