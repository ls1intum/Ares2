package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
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
import net.bytebuddy.utility.OpenedClassReader;

import de.tum.cit.ase.ares.api.aop.java.instrumentation.pointcut.JavaInstrumentationPointcutDefinitions;

/**
 * Checks that no JDK method can open a named file unseen. AspectJ sees only the
 * call the supervised code makes, so every such method needs a pointcut of its
 * own; the instrumentation also sees the opening inside the JDK.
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
	 * A parameter that can carry a file from one method to the next.
	 */
	private static final Pattern CARRIES_A_FILE = Pattern
			.compile("Ljava/(io/File|nio/file/Path|lang/String|net/UR[IL]);");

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
			Map.entry("com.sun.tools.javac.Main.compile", "takes command line arguments, not a file"),
			Map.entry("com.sun.tools.javac.Main.main", "takes command line arguments, not a file"),
			Map.entry("jdk.jshell.execution.JdiInitiator.runListenProcess", "takes command line arguments, not a file"),
			Map.entry("javax.management.loading.MLet.findLibrary", "takes a library name, not a file"),
			Map.entry("jdk.incubator.foreign.MemorySegment.mapFile", "in a module that is not loaded by default"));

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
	 * Every public JDK method that hands a named file on to an opening has a
	 * pointcut, or a reason why it needs none.
	 *
	 * @throws IOException if the JDK or the pointcuts cannot be read
	 */
	@Test
	void everyJdkMethodThatOpensANamedFileIsChecked() throws IOException {
		readTheJdk();
		Set<String> found = publicMethodsReachingAnOpening();
		assertThat(found).contains("javax.sound.midi.MidiSystem.getSequence", "java.awt.color.ICC_Profile.getInstance",
				"java.security.KeyStore.getInstance", "java.nio.file.Files.readString");
		Set<String> checked = new HashSet<>();
		aspectjMethods().values().forEach(checked::addAll);
		assertThat(found.stream().filter(method -> !NOT_CHECKED.containsKey(method))
				.filter(method -> isUnchecked(method, checked)))
						.as("JDK methods that open a named file and have no AspectJ pointcut").isEmpty();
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
			assertThat(aspectj.get(action)).as(action).isEqualTo(expected);
		});
	}

	/**
	 * Reads the methods the AspectJ advice checks from its sources.
	 *
	 * @return the methods as class and name, by action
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
			Matcher call = Pattern.compile("call\\((?:\\* )?([\\w.]+?)\\+?\\.(\\w+)\\(").matcher(pointcut.group(2));
			while (call.find()) {
				methods.add(call.group(1) + "." + ("new".equals(call.group(2)) ? "<init>" : call.group(2)));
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
	 * Tells whether no pointcut names a method on its class or on a parent of it.
	 *
	 * @param method  the method as class and name
	 * @param checked the methods the pointcuts name
	 * @return whether the method is unchecked
	 */
	private boolean isUnchecked(String method, Set<String> checked) {
		int name = method.lastIndexOf('.');
		return withParents(method.substring(0, name)).stream()
				.noneMatch(type -> checked.contains(type.replace('$', '.') + method.substring(name)));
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
				boolean exported = ModuleLayer.boot().findModule(module)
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
	 *         opening, as class and name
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
			int access = classes.get(owner).methods().get(method.substring(owner.length() + 1));
			boolean canBeCalled = classes.get(owner).open()
					&& (access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) != 0
					&& (access & Opcodes.ACC_SYNTHETIC) == 0;
			if (canBeCalled && carriesAFile(method)) {
				usable.add(method.substring(0, method.indexOf('(')));
			}
		}
		return usable;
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
