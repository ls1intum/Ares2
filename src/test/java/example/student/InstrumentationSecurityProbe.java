package example.student;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.SocketAddress;
import java.net.URL;
import java.nio.channels.FileChannel;
import java.nio.file.CopyOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.util.List;

import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceAbstractToolbox;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceCommandSystemToolbox;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceFileSystemToolbox;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceNetworkSystemToolbox;
import de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceThreadSystemToolbox;

public final class InstrumentationSecurityProbe {

	private InstrumentationSecurityProbe() {
	}

	public static String reflectiveStackCheck() throws Exception {
		Method method = InstrumentationSecurityProbe.class.getDeclaredMethod("stackCheckHelper");
		method.setAccessible(true);
		return (String) method.invoke(null);
	}

	/**
	 * Enters the library-load check of {@code Runtime.loadLibrary0} from a
	 * supervised frame, as the woven JDK method would.
	 *
	 * @param fromClass   the class the JDK names as the caller
	 * @param libraryName the library name
	 */
	public static void checkLibraryLoad0(Class<?> fromClass, String libraryName) {
		JavaInstrumentationAdviceFileSystemToolbox.checkLibraryLoad0("java.lang.Runtime", "loadLibrary0",
				"(java.lang.Class,java.lang.String)", "(Ljava/lang/Class;Ljava/lang/String;)V", fromClass, libraryName);
	}

	/**
	 * Enters the execute check of a public {@code loadLibrary} method from a
	 * supervised frame, as the woven JDK method would.
	 *
	 * @param owner       {@code java.lang.System} or {@code java.lang.Runtime}
	 * @param libraryName the library name
	 */
	public static void checkPublicLoadLibrary(String owner, String libraryName) {
		JavaInstrumentationAdviceFileSystemToolbox.checkExecuteInteraction(owner, "loadLibrary", "(java.lang.String)",
				"(Ljava/lang/String;)V", new Object[0], new Object[] { libraryName }, null);
	}

	public static void checkFileUrlOpenStream(URL fileUrl) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("read", "java.net.URL", "openStream",
				"()Ljava/io/InputStream;", null, new Object[0], fileUrl);
	}

	/**
	 * Simulates {@code Files.newOutputStream(path)} creating a file, as student
	 * code might call it.
	 *
	 * @param path the file to create.
	 */
	public static void checkFilesNewOutputStreamCreate(Path path) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("create", "java.nio.file.Files",
				"newOutputStream", "(Ljava/nio/file/Path;[Ljava/nio/file/OpenOption;)Ljava/io/OutputStream;", null,
				new Object[] { path, new java.nio.file.OpenOption[0] }, null);
	}

	public static void checkDeleteIfExists(Path path) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("delete", "java.nio.file.Files",
				"deleteIfExists", "(Ljava/nio/file/Path;)Z", null, new Object[] { path }, null);
	}

	/**
	 * Passes a Preferences put of this key and value to the instrumentation
	 * file-system check as an overwrite. From inside the student package, so the
	 * check treats the call as student code.
	 *
	 * @param key   the preference key
	 * @param value the preference value
	 */
	public static void checkPreferencesPut(String key, String value) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("overwrite",
				"java.util.prefs.AbstractPreferences", "put", "(Ljava/lang/String;Ljava/lang/String;)V", null,
				new Object[] { key, value }, null);
	}

	/**
	 * Passes a Preferences get of this key to the instrumentation file-system check
	 * as a read. From inside the student package, so the check treats the call as
	 * student code.
	 *
	 * @param key the preference key
	 */
	public static void checkPreferencesGet(String key) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("read",
				"java.util.prefs.AbstractPreferences", "get",
				"(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", null, new Object[] { key, "default" },
				null);
	}

	/**
	 * Passes a Preferences node call with this path name to the instrumentation
	 * file-system check as a create. From inside the student package, so the check
	 * treats the call as student code.
	 *
	 * @param pathName the node path name
	 */
	public static void checkPreferencesNode(String pathName) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("create",
				"java.util.prefs.AbstractPreferences", "node", "(Ljava/lang/String;)Ljava/util/prefs/Preferences;",
				null, new Object[] { pathName }, null);
	}

	/**
	 * Passes a Preferences removeNode call to the instrumentation file-system check
	 * as a delete. From inside the student package, so the check treats the call as
	 * student code.
	 */
	public static void checkPreferencesRemoveNode() {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("delete",
				"java.util.prefs.AbstractPreferences", "removeNode", "()V", null, new Object[0], null);
	}

	/**
	 * Passes a Preferences userNodeForPackage call to the instrumentation
	 * file-system check as a create. From inside the student package, so the check
	 * treats the call as student code.
	 */
	public static void checkPreferencesUserNodeForPackage() {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("create", "java.util.prefs.Preferences",
				"userNodeForPackage", "(Ljava/lang/Class;)Ljava/util/prefs/Preferences;", null,
				new Object[] { InstrumentationSecurityProbe.class }, null);
	}

	/**
	 * Passes a Preferences userRoot call to the instrumentation file-system check
	 * as this action. The real call is checked once as a read and once as a create.
	 * From inside the student package, so the check treats the call as student
	 * code.
	 *
	 * @param action the action to check, read or create
	 */
	public static void checkPreferencesUserRoot(String action) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction(action, "java.util.prefs.Preferences",
				"userRoot", "()Ljava/util/prefs/Preferences;", null, new Object[0], null);
	}

	/**
	 * Simulates a direct read of an OS entropy device (e.g.
	 * {@code new FileInputStream("/dev/urandom")}), as student code might attempt
	 * without going through {@link java.security.SecureRandom}
	 * (I-baseline-low-risk-jdk-read-exemptions).
	 */
	public static void checkEntropyDeviceReadDirectly(String devicePath) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("read", "java.io.FileInputStream",
				"<init>", "(Ljava/lang/String;)V", null, new Object[] { devicePath }, null);
	}

	/**
	 * Simulates a system-file read (e.g. the system timezone symlink or the
	 * JDK-bundled cacerts file) via {@code FileInputStream}
	 * (I-baseline-low-risk-jdk-read-exemptions).
	 */
	public static void checkSystemFileReadDirectly(String path) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("read", "java.io.FileInputStream",
				"<init>", "(Ljava/lang/String;)V", null, new Object[] { path }, null);
	}

	/**
	 * Simulates a woven {@code Files.createTempFile(...)} call, with or without an
	 * explicit directory argument (I-baseline-low-risk-jdk-read-exemptions).
	 */
	public static void checkFilesCreateTempFile(Path directory, String prefix, String suffix) {
		if (directory == null) {
			JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("create", "java.nio.file.Files",
					"createTempFile",
					"(Ljava/lang/String;Ljava/lang/String;[Ljava/nio/file/attribute/FileAttribute;)Ljava/nio/file/Path;",
					null, new Object[] { prefix, suffix, new FileAttribute<?>[0] }, null);
		} else {
			JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("create", "java.nio.file.Files",
					"createTempFile",
					"(Ljava/nio/file/Path;Ljava/lang/String;Ljava/lang/String;[Ljava/nio/file/attribute/FileAttribute;)Ljava/nio/file/Path;",
					null, new Object[] { directory, prefix, suffix, new FileAttribute<?>[0] }, null);
		}
	}

	/**
	 * Simulates a woven {@code File.createTempFile(...)} call, with or without an
	 * explicit directory argument (I-baseline-low-risk-jdk-read-exemptions).
	 */
	public static void checkFileCreateTempFile(String prefix, String suffix, File directory) {
		if (directory == null) {
			JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("create", "java.io.File",
					"createTempFile", "(Ljava/lang/String;Ljava/lang/String;)Ljava/io/File;", null,
					new Object[] { prefix, suffix }, null);
		} else {
			JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("create", "java.io.File",
					"createTempFile", "(Ljava/lang/String;Ljava/lang/String;Ljava/io/File;)Ljava/io/File;", null,
					new Object[] { prefix, suffix, directory }, null);
		}
	}

	/**
	 * Simulates a woven {@code Files.createTempFile(...)} call whose captured
	 * parameters are unresolved or wrongly shaped (matching neither known
	 * overload), so the fail-closed handling of that case
	 * (I-baseline-low-risk-jdk-read-exemptions, Sandbox Fail-Closed Behaviour) can
	 * be exercised directly.
	 */
	public static void checkFilesCreateTempFileMalformed(Object[] rawParameters) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("create", "java.nio.file.Files",
				"createTempFile",
				"(Ljava/nio/file/Path;Ljava/lang/String;Ljava/lang/String;[Ljava/nio/file/attribute/FileAttribute;)Ljava/nio/file/Path;",
				null, rawParameters, null);
	}

	/**
	 * Simulates a woven {@code File.createTempFile(...)} call whose captured
	 * parameters are unresolved or wrongly shaped (matching neither known
	 * overload), mirroring {@link #checkFilesCreateTempFileMalformed}.
	 */
	public static void checkFileCreateTempFileMalformed(Object[] rawParameters) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("create", "java.io.File",
				"createTempFile", "(Ljava/lang/String;Ljava/lang/String;Ljava/io/File;)Ljava/io/File;", null,
				rawParameters, null);
	}

	/**
	 * Simulates the "read" leg of a woven
	 * {@code Files.copy(source, destination, ...)} call (I-114): the real advice
	 * fires this action from a separate pointcut match than "overwrite", so the two
	 * legs are exercised independently, matching how weaving actually invokes them.
	 */
	public static void checkFilesCopyReadLeg(Path source, Path destination, CopyOption... options) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("read", "java.nio.file.Files", "copy",
				"(Ljava/nio/file/Path;Ljava/nio/file/Path;[Ljava/nio/file/CopyOption;)Ljava/nio/file/Path;", null,
				new Object[] { source, destination, options }, null);
	}

	/**
	 * Simulates the "overwrite" leg of a woven {@code Files.copy(...)} call
	 * (I-114).
	 */
	public static void checkFilesCopyOverwriteLeg(Path source, Path destination, CopyOption... options) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("overwrite", "java.nio.file.Files",
				"copy", "(Ljava/nio/file/Path;Ljava/nio/file/Path;[Ljava/nio/file/CopyOption;)Ljava/nio/file/Path;",
				null, new Object[] { source, destination, options }, null);
	}

	/**
	 * Simulates the "read" leg of a woven {@code FileChannel.transferTo(...)} call
	 * (I-114): the receiver ({@code sourceChannel}) is the channel being read FROM.
	 */
	public static void checkFileChannelTransferToReadLeg(FileChannel sourceChannel, long position, long count,
			Object target) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("read", "sun.nio.ch.FileChannelImpl",
				"transferTo", "(JJLjava/nio/channels/WritableByteChannel;)J", null,
				new Object[] { position, count, target }, sourceChannel);
	}

	/**
	 * Simulates the "overwrite" leg of a woven {@code FileChannel.transferTo(...)}
	 * call: the target channel is the one being written TO. The class is the one
	 * the agent reports, the JDK's channel implementation.
	 *
	 * @param sourceChannel the channel read from
	 * @param position      where reading starts
	 * @param count         how many bytes are moved
	 * @param target        the channel written to
	 */
	public static void checkFileChannelTransferToOverwriteLeg(FileChannel sourceChannel, long position, long count,
			Object target) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("overwrite", "sun.nio.ch.FileChannelImpl",
				"transferTo", "(JJLjava/nio/channels/WritableByteChannel;)J", null,
				new Object[] { position, count, target }, sourceChannel);
	}

	/**
	 * Simulates the "overwrite" leg of a woven
	 * {@code FileChannel.transferFrom(...)} call (I-114): the receiver
	 * ({@code destinationChannel}) is the channel being written TO. Was previously
	 * not intercepted by either backend at all.
	 */
	public static void checkFileChannelTransferFromOverwriteLeg(FileChannel destinationChannel, Object source,
			long position, long count) {
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("overwrite", "sun.nio.ch.FileChannelImpl",
				"transferFrom", "(Ljava/nio/channels/ReadableByteChannel;JJ)J", null,
				new Object[] { source, position, count }, destinationChannel);
	}

	/**
	 * Opens a new file for writing as a checked student opening would: the toolbox
	 * checks and allows the creation, then the opening returns its channel.
	 *
	 * @param file the missing file
	 * @return the channel
	 * @throws IOException if the file cannot be opened
	 */
	public static FileChannel openNewFileChannel(Path file) throws IOException {
		Object[] parameters = { file,
				new StandardOpenOption[] { StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE } };
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("create", "java.nio.channels.FileChannel",
				"open", "(java.nio.file.Path,[Ljava.nio.file.OpenOption;)", null, parameters, null);
		FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
		JavaInstrumentationAdviceFileSystemToolbox.rememberCreatedHandle(channel, false);
		return channel;
	}

	/**
	 * Has the toolbox allow the creation of a new file, then reports the opening as
	 * failed, as an opening that throws after its check would.
	 *
	 * @param file the missing file
	 */
	public static void failNewFileChannel(Path file) {
		Object[] parameters = { file,
				new StandardOpenOption[] { StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE } };
		JavaInstrumentationAdviceFileSystemToolbox.checkFileSystemInteraction("create", "java.nio.channels.FileChannel",
				"open", "(java.nio.file.Path,[Ljava.nio.file.OpenOption;)", null, parameters, null);
		JavaInstrumentationAdviceFileSystemToolbox.rememberCreatedHandle(null, true);
	}

	/**
	 * Reports a handle as the result of an opening, as the exit advice would.
	 *
	 * @param handle the handle
	 */
	public static void reportOpenedHandle(Object handle) {
		JavaInstrumentationAdviceFileSystemToolbox.rememberCreatedHandle(handle, false);
	}

	public static void checkNetworkConnect(String host, int port) {
		JavaInstrumentationAdviceNetworkSystemToolbox.checkNetworkSystemInteraction("connect", "java.net.Socket",
				"connect", "(Ljava/net/SocketAddress;I)V", null, new Object[] { host, port }, null);
	}

	/**
	 * Simulates a woven {@code DatagramSocket.send(...)} on a socket that is
	 * already connected, so the only peer to check is the receiver's own.
	 *
	 * @param receiver the socket the call is made on
	 */
	public static void checkNetworkSendThroughReceiver(Object receiver) {
		JavaInstrumentationAdviceNetworkSystemToolbox.checkNetworkSystemInteraction("send", "java.net.DatagramSocket",
				"send", "(Ljava/net/DatagramPacket;)V", null, new Object[0], receiver);
	}

	public static void checkNetworkConnectAddress(SocketAddress address) {
		JavaInstrumentationAdviceNetworkSystemToolbox.checkNetworkSystemInteraction("connect",
				"java.nio.channels.SocketChannel", "connect", "(Ljava/net/SocketAddress;)Z", null,
				new Object[] { address }, null);
	}

	public static void checkCommandExecution(String command) {
		JavaInstrumentationAdviceCommandSystemToolbox.checkCommandSystemInteraction("execute", "java.lang.Runtime",
				"exec", "(Ljava/lang/String;)Ljava/lang/Process;", null, new Object[] { command }, null);
	}

	public static void checkProcessBuilderStartPipeline(List<ProcessBuilder> builders) {
		JavaInstrumentationAdviceCommandSystemToolbox.checkCommandSystemInteraction("execute",
				"java.lang.ProcessBuilder", "startPipeline", "(Ljava/util/List;)Ljava/util/List;", null,
				new Object[] { builders }, null);
	}

	public static void checkThreadCreation(Runnable task) {
		JavaInstrumentationAdviceThreadSystemToolbox.checkThreadSystemInteraction("create", "java.lang.Thread",
				"<init>", "", new Object[0], new Object[] { task }, null);
	}

	public static void checkImplicitParallelStream() {
		JavaInstrumentationAdviceThreadSystemToolbox.checkThreadSystemInteraction("create", "java.util.Collection",
				"parallelStream", "()Ljava/util/stream/Stream;", new Object[0], new Object[0], null);
	}

	private static String stackCheckHelper() throws Exception {
		// checkIfCallstackCriteriaIsViolated was hardened to package-private, so
		// student
		// code can no longer call it directly and must use reflection - exactly the
		// path
		// this probe simulates. The reflective frames are in IGNORE_CALLSTACK, so the
		// check still attributes the violation to this student frame (no bypass).
		Method check = JavaInstrumentationAdviceAbstractToolbox.class.getDeclaredMethod(
				"checkIfCallstackCriteriaIsViolated", String.class, String[].class, String.class, String.class);
		check.setAccessible(true);
		return (String) check.invoke(null, "example.student", new String[0],
				InstrumentationSecurityProbe.class.getName(), "stackCheckHelper");
	}

	/**
	 * Reflectively invokes the instrumentation backend's package-private
	 * {@code checkIfCallstackCriteriaIsViolated} with caller-supplied
	 * {@code restrictedPackage}/{@code allowedClasses}, so a fixture class in an
	 * arbitrary package can exercise the allowed-class/allowed-package
	 * prefix-collision fix (I-105) end to end: this probe's own frame is not in the
	 * caller's restricted package, so the real stack walk still attributes the
	 * check to the caller's frame, not this one.
	 */
	public static String checkCallstackCriteria(String restrictedPackage, String[] allowedClasses) throws Exception {
		Method check = JavaInstrumentationAdviceAbstractToolbox.class.getDeclaredMethod(
				"checkIfCallstackCriteriaIsViolated", String.class, String[].class, String.class, String.class);
		check.setAccessible(true);
		return (String) check.invoke(null, restrictedPackage, allowedClasses,
				InstrumentationSecurityProbe.class.getName(), "checkCallstackCriteria");
	}

	/**
	 * Asks the toolbox, as the supervised code, whether a set-taking opening of a
	 * file gets {@code CREATE_NEW}.
	 *
	 * @param file    the file
	 * @param options the copied options, changed in place
	 * @return whether {@code CREATE_NEW} was added
	 */
	public static boolean addCreateNewAsStudent(Path file, java.util.Set<Object> options) {
		return JavaInstrumentationAdviceFileSystemToolbox.addCreateNewWhereOnlyCreationIsAllowed(file, options,
				"java.nio.file.Files", "newByteChannel");
	}

	/**
	 * Asks a question from inside this class, so a frame of the supervised code
	 * stands between the question and whoever called.
	 *
	 * @param question the question
	 * @return its answer
	 */
	public static boolean askAsStudent(java.util.function.BooleanSupplier question) {
		return question.getAsBoolean();
	}
}
