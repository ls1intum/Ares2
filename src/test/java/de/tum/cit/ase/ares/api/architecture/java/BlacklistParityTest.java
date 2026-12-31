package de.tum.cit.ase.ares.api.architecture.java;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Executable;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the shared, versioned forbidden-method policy used by both engines.
 */
class BlacklistParityTest {
	@TempDir
	Path temporaryDirectory;

	private static final List<List<Path>> RESOURCE_PAIRS = List.of(
			List.of(FileHandlerConstants.ARCHUNIT_FILESYSTEM_METHODS, FileHandlerConstants.WALA_FILESYSTEM_METHODS),
			List.of(FileHandlerConstants.ARCHUNIT_NETWORK_METHODS, FileHandlerConstants.WALA_NETWORK_METHODS),
			List.of(FileHandlerConstants.ARCHUNIT_JVM_TERMINATION_METHODS,
					FileHandlerConstants.WALA_JVM_TERMINATION_METHODS),
			List.of(FileHandlerConstants.ARCHUNIT_REFLECTION_METHODS, FileHandlerConstants.WALA_REFLECTION_METHODS),
			List.of(FileHandlerConstants.ARCHUNIT_COMMAND_EXECUTION_METHODS,
					FileHandlerConstants.WALA_COMMAND_EXECUTION_METHODS),
			List.of(FileHandlerConstants.ARCHUNIT_THREAD_MANIPULATION_METHODS,
					FileHandlerConstants.WALA_THREAD_MANIPULATION_METHODS),
			List.of(FileHandlerConstants.ARCHUNIT_SERIALIZATION_METHODS,
					FileHandlerConstants.WALA_SERIALIZATION_METHODS),
			List.of(FileHandlerConstants.ARCHUNIT_CLASSLOADER_METHODS, FileHandlerConstants.WALA_CLASSLOADER_METHODS),
			List.of(FileHandlerConstants.ARCHUNIT_NATIVE_CODE_METHODS, FileHandlerConstants.WALA_NATIVE_CODE_METHODS),
			List.of(FileHandlerConstants.ARCHUNIT_AGENT_ATTACH_METHODS, FileHandlerConstants.WALA_AGENT_ATTACH_METHODS),
			List.of(FileHandlerConstants.ARCHUNIT_ENVIRONMENT_ACCESS_METHODS,
					FileHandlerConstants.WALA_ENVIRONMENT_ACCESS_METHODS),
			List.of(FileHandlerConstants.ARCHUNIT_MODULE_SYSTEM_METHODS,
					FileHandlerConstants.WALA_MODULE_SYSTEM_METHODS),
			List.of(FileHandlerConstants.ARCHUNIT_JNDI_INJECTION_METHODS,
					FileHandlerConstants.WALA_JNDI_INJECTION_METHODS));

	@Test
	void everyCategoryHasExactEffectiveParityAndValidatedResources() {
		assertThat(ForbiddenMethodMatcher.POLICY_SCHEMA_VERSION).isEqualTo("2");
		for (List<Path> pair : RESOURCE_PAIRS) {
			Set<String> archunit = ForbiddenMethodMatcher.effectiveMethods(pair.get(0));
			Set<String> wala = ForbiddenMethodMatcher.effectiveMethods(pair.get(1));
			assertThat(archunit).as("effective policy for %s", pair.get(0).getFileName()).isNotEmpty()
					.containsExactlyInAnyOrderElementsOf(wala);
		}
	}

	@Test
	void matchingUsesExactSignatureAndExplicitBoundaries() {
		assertThat(ForbiddenMethodMatcher.matches("java.lang.System.exit(I)V", "java.lang.System.exit")).isTrue();
		assertThat(ForbiddenMethodMatcher.matches("java.lang.System.exitValue()I", "java.lang.System.exit")).isFalse();
		assertThat(ForbiddenMethodMatcher.matches(
				"java.lang.reflect.Method.invoke(Ljava/lang/Object;[Ljava/lang/Object;)Ljava/lang/Object;",
				"java.lang.reflect.Method.invoke(java.lang.Object, java.lang.Object[])")).isTrue();
		assertThat(ForbiddenMethodMatcher.matches("java.lang.reflective.Custom.invoke()", "java.lang.reflect"))
				.isFalse();
		assertThat(ForbiddenMethodMatcher.matches("java.lang.reflect.Method.invokeExact()", "java.lang.reflect"))
				.isTrue();
	}

	@Test
	void duplicateAndMalformedEntriesAreRejectedBeforeRuleCreation() throws java.io.IOException {
		Path duplicate = temporaryDirectory.resolve("duplicate-methods.txt");
		Files.writeString(duplicate, "java.lang.System.exit(I)\njava.lang.System.exit(I)\n");
		assertThatThrownBy(() -> ForbiddenMethodMatcher.effectiveMethods(duplicate))
				.isInstanceOf(SecurityException.class).hasMessageContaining("System.exit");

		Path malformed = temporaryDirectory.resolve("malformed-methods.txt");
		Files.writeString(malformed, "java.lang.System.exit(I\n");
		assertThatThrownBy(() -> ForbiddenMethodMatcher.effectiveMethods(malformed))
				.isInstanceOf(SecurityException.class).hasMessageContaining("System.exit");
	}

	@Test
	void supportedJdkFacadeSurfaceIsGeneratedAndCovered() {
		assertPublicSurfaceCovered(java.nio.file.Files.class, FileHandlerConstants.ARCHUNIT_FILESYSTEM_METHODS,
				Set.of());
		assertPublicSurfaceCovered(java.net.Socket.class, FileHandlerConstants.ARCHUNIT_NETWORK_METHODS, Set.of());
		assertPublicSurfaceCoveredExcept(Thread.class, FileHandlerConstants.ARCHUNIT_THREAD_MANIPULATION_METHODS,
				HARMLESS_THREAD_MEMBERS);
		assertPublicSurfaceCovered(Runtime.class, FileHandlerConstants.ARCHUNIT_COMMAND_EXECUTION_METHODS,
				Set.of("exec"));
		assertPublicSurfaceCovered(Runtime.class, FileHandlerConstants.ARCHUNIT_JVM_TERMINATION_METHODS,
				Set.of("exit", "halt"));
		assertPublicSurfaceCovered(Runtime.class, FileHandlerConstants.ARCHUNIT_NATIVE_CODE_METHODS,
				Set.of("load", "loadLibrary"));
	}

	/**
	 * Members of {@code Thread} that only read the state of a thread or do nothing,
	 * so they stay allowed under a policy without thread allowances. Everything
	 * that starts, stops, waits for or reconfigures a thread stays forbidden.
	 */
	private static final Set<String> HARMLESS_THREAD_MEMBERS = Set.of("currentThread", "getName", "getId", "threadId",
			"getPriority", "getState", "isAlive", "isDaemon", "isInterrupted", "interrupted", "isVirtual", "toString",
			"holdsLock", "onSpinWait", "checkAccess", "dumpStack", "countStackFrames", "hashCode", "equals");

	/**
	 * Asking a thread about itself is not forbidden, while starting, stopping,
	 * interrupting or reconfiguring one still is, including through a builder.
	 */
	@Test
	void harmlessThreadMembersAreNotForbiddenButStartingStillIs() {
		Set<String> forbidden = ForbiddenMethodMatcher
				.effectiveMethods(FileHandlerConstants.ARCHUNIT_THREAD_MANIPULATION_METHODS);
		for (String harmless : List.of("java.lang.Thread.currentThread()", "java.lang.Thread.getName()",
				"java.lang.Thread.isInterrupted()", "java.lang.Thread.interrupted()",
				"java.lang.Thread$State.RUNNABLE")) {
			assertThat(forbidden).as(harmless)
					.noneMatch(policyEntry -> ForbiddenMethodMatcher.matches(harmless, policyEntry));
		}
		for (String dangerous : List.of("java.lang.Thread.start()", "java.lang.Thread.<init>(java.lang.Runnable)",
				"java.lang.Thread.interrupt()", "java.lang.Thread.setDaemon(boolean)", "java.lang.Thread.ofPlatform()",
				"java.lang.Thread$Builder$OfVirtual.start(java.lang.Runnable)",
				"java.lang.Thread$Builder$OfPlatform.unstarted(java.lang.Runnable)",
				"java.lang.Thread.setDefaultUncaughtExceptionHandler(java.lang.Thread$UncaughtExceptionHandler)",
				"java.lang.Thread.getAllStackTraces()", "java.lang.Thread.enumerate(java.lang.Thread[])")) {
			assertThat(forbidden).as(dangerous)
					.anyMatch(policyEntry -> ForbiddenMethodMatcher.matches(dangerous, policyEntry));
		}
	}

	/**
	 * Calls that open no file, reach no host and change no thread. A policy without
	 * any permission allows them, so no list may name them.
	 */
	private static final List<String> HARMLESS_CALLS = List.of("java.lang.Class.getClassLoader()",
			"java.lang.Class.getResource(java.lang.String)", "java.lang.System.getLogger(java.lang.String)",
			"java.awt.Container.paint(java.awt.Graphics)", "java.awt.Container.print(java.awt.Graphics)",
			"java.io.BufferedInputStream.<init>(java.io.InputStream)",
			"java.io.BufferedOutputStream.<init>(java.io.OutputStream)",
			"java.io.BufferedWriter.<init>(java.io.Writer)", "java.io.BufferedWriter.<init>(java.io.Writer, int)",
			"java.io.DataInput.read()", "java.io.DataInput.readBoolean()", "java.io.DataInput.readByte()",
			"java.io.DataInput.readChar()", "java.io.DataInput.readDouble()", "java.io.DataInput.readFloat()",
			"java.io.DataInput.readFully(byte[])", "java.io.DataInput.readInt()", "java.io.DataInput.readLine()",
			"java.io.DataInput.readLong()", "java.io.DataInput.readShort()", "java.io.DataInput.readUTF()",
			"java.io.DataInput.readUnsignedByte()", "java.io.DataInput.readUnsignedShort()",
			"java.io.DataOutput.writeBoolean(boolean)", "java.io.DataOutput.writeByte(int)",
			"java.io.DataOutput.writeBytes(java.lang.String)", "java.io.DataOutput.writeChar(int)",
			"java.io.DataOutput.writeChars(java.lang.String)", "java.io.DataOutput.writeDouble(double)",
			"java.io.DataOutput.writeFloat(float)", "java.io.DataOutput.writeInt(int)",
			"java.io.DataOutput.writeLong(long)", "java.io.DataOutput.writeShort(int)",
			"java.io.DataOutput.writeUTF(java.lang.String)", "java.io.InputStream.read()",
			"java.io.InputStream.read(byte[])", "java.io.InputStream.read(byte[], int, int)", "java.io.Reader.<init>()",
			"java.io.Reader.read()", "java.io.Reader.read(char[])", "java.io.Reader.read(char[], int, int)",
			"java.io.Reader.read(java.nio.CharBuffer)", "java.io.Writer.<init>()",
			"java.util.Properties.load(java.io.InputStream)", "java.util.Properties.load(java.io.Reader)",
			"java.util.Properties.store(java.io.OutputStream, java.lang.String)",
			"java.util.Properties.store(java.io.Writer, java.lang.String)",
			"java.util.jar.JarInputStream.<init>(java.io.InputStream)",
			"java.util.jar.JarInputStream.<init>(java.io.InputStream, boolean)",
			"java.util.jar.JarInputStream.getNextJarEntry()",
			"java.util.jar.JarOutputStream.<init>(java.io.OutputStream)",
			"java.util.jar.JarOutputStream.<init>(java.io.OutputStream, java.util.jar.Manifest)",
			"java.util.jar.JarOutputStream.closeEntry()",
			"java.util.jar.JarOutputStream.putNextEntry(java.util.zip.ZipEntry)",
			"java.util.zip.GZIPInputStream.<init>(java.io.InputStream)",
			"java.util.zip.GZIPInputStream.<init>(java.io.InputStream, int)",
			"java.util.zip.GZIPOutputStream.<init>(java.io.OutputStream)",
			"java.util.zip.GZIPOutputStream.<init>(java.io.OutputStream, boolean)",
			"java.util.zip.GZIPOutputStream.<init>(java.io.OutputStream, int)",
			"java.util.zip.GZIPOutputStream.<init>(java.io.OutputStream, int, boolean)",
			"java.util.zip.InflaterOutputStream.<init>(java.io.OutputStream)",
			"java.util.zip.InflaterOutputStream.<init>(java.io.OutputStream, java.util.zip.Inflater)",
			"java.util.zip.InflaterOutputStream.<init>(java.io.OutputStream, java.util.zip.Inflater, int)",
			"java.util.zip.ZipInputStream.<init>(java.io.InputStream)",
			"java.util.zip.ZipInputStream.<init>(java.io.InputStream, java.nio.charset.Charset)",
			"java.util.zip.ZipInputStream.getNextEntry()", "java.util.zip.ZipOutputStream.<init>(java.io.OutputStream)",
			"java.util.zip.ZipOutputStream.<init>(java.io.OutputStream, boolean)",
			"java.util.zip.ZipOutputStream.<init>(java.io.OutputStream, java.nio.charset.Charset)",
			"java.util.zip.ZipOutputStream.closeEntry()",
			"java.util.zip.ZipOutputStream.putNextEntry(java.util.zip.ZipEntry)",
			"javax.imageio.ImageIO.read(java.io.InputStream)",
			"javax.imageio.ImageIO.read(javax.imageio.stream.ImageInputStream)",
			"java.net.Inet6Address.getByAddress(java.lang.String, byte[], int)",
			"java.net.Inet6Address.getByAddress(java.lang.String, byte[], java.net.NetworkInterface)",
			"java.net.InetAddress.getByAddress(byte[])", "java.net.InetAddress.getByAddress(java.lang.String, byte[])",
			"java.net.InetAddress.toString()", "java.net.InetSocketAddress.createUnresolved(java.lang.String, int)",
			"java.net.InetSocketAddress.getAddress()", "java.net.InetSocketAddress.getHostString()",
			"java.net.InetSocketAddress.getPort()", "java.net.InetSocketAddress.isUnresolved()",
			"java.net.InetSocketAddress.toString()", "java.net.URI.compareTo(java.lang.Object)",
			"java.net.URI.compareTo(java.net.URI)", "java.net.URI.equals(java.lang.Object)",
			"java.net.URI.getAuthority()", "java.net.URI.getFragment()", "java.net.URI.getHost()",
			"java.net.URI.getPath()", "java.net.URI.getPort()", "java.net.URI.getQuery()",
			"java.net.URI.getRawAuthority()", "java.net.URI.getRawFragment()", "java.net.URI.getRawPath()",
			"java.net.URI.getRawQuery()", "java.net.URI.getRawSchemeSpecificPart()", "java.net.URI.getRawUserInfo()",
			"java.net.URI.getScheme()", "java.net.URI.getSchemeSpecificPart()", "java.net.URI.getUserInfo()",
			"java.net.URI.hashCode()", "java.net.URI.isAbsolute()", "java.net.URI.isOpaque()",
			"java.net.URI.normalize()", "java.net.URI.parseServerAuthority()", "java.net.URI.relativize(java.net.URI)",
			"java.net.URI.resolve(java.lang.String)", "java.net.URI.resolve(java.net.URI)",
			"java.net.URI.toASCIIString()", "java.net.URI.toString()", "java.nio.file.Path.of(java.net.URI)",
			"java.net.URLDecoder.decode(java.lang.String)",
			"java.net.URLDecoder.decode(java.lang.String, java.lang.String)",
			"java.net.URLEncoder.encode(java.lang.String)",
			"java.net.URLEncoder.encode(java.lang.String, java.lang.String)",
			"java.net.URLEncoder.encode(java.lang.String, java.nio.charset.Charset)",
			"java.util.logging.Logger.addHandler(java.util.logging.Handler)",
			"java.util.logging.Logger.getLogger(java.lang.String)", "java.util.Arrays.parallelPrefix()",
			"java.util.Arrays.parallelSetAll()", "java.util.Arrays.parallelSort()", "java.lang.Thread.getId()",
			"java.lang.Thread.getName()", "java.lang.Thread.getPriority()", "java.lang.Thread.getState()",
			"java.lang.Thread.isAlive()", "java.lang.Thread.isDaemon()", "java.lang.Thread.isInterrupted()",
			"java.lang.Thread.threadId()", "java.lang.Thread.toString()", "java.lang.Thread.currentThread()",
			"java.lang.Thread.interrupted()", "java.lang.ThreadLocal.get()", "java.lang.ThreadLocal.remove()",
			"java.lang.ThreadLocal.set(java.lang.Object)",
			"java.io.PrintStream.format(java.lang.String, java.lang.Object[])",
			"java.io.PrintStream.format(java.util.Locale, java.lang.String, java.lang.Object[])",
			"java.lang.Object.wait(long)",
			"java.util.logging.LogRecord.<init>(java.util.logging.Level, java.lang.String)",
			"java.util.concurrent.CompletableFuture.thenCombine(java.util.concurrent.CompletionStage, java.util.function.BiFunction)",
			"java.net.BindException.<init>()", "java.net.BindException.<init>(java.lang.String)",
			"java.net.ConnectException.<init>()", "java.net.ConnectException.<init>(java.lang.String)",
			"java.net.HttpRetryException.<init>(java.lang.String, int)",
			"java.net.HttpRetryException.<init>(java.lang.String, int, java.lang.String)",
			"java.net.HttpRetryException.getLocation()", "java.net.HttpRetryException.responseCode()",
			"java.net.Inet4Address.equals(java.lang.Object)", "java.net.Inet4Address.getAddress()",
			"java.net.Inet4Address.getHostAddress()", "java.net.Inet4Address.hashCode()",
			"java.net.Inet4Address.isAnyLocalAddress()", "java.net.Inet4Address.isLinkLocalAddress()",
			"java.net.Inet4Address.isLoopbackAddress()", "java.net.Inet4Address.isMCGlobal()",
			"java.net.Inet4Address.isMCLinkLocal()", "java.net.Inet4Address.isMCOrgLocal()",
			"java.net.Inet4Address.isMCSiteLocal()", "java.net.Inet4Address.isMulticastAddress()",
			"java.net.Inet4Address.isSiteLocalAddress()", "java.net.Inet6Address.equals(java.lang.Object)",
			"java.net.Inet6Address.getAddress()", "java.net.Inet6Address.getHostAddress()",
			"java.net.Inet6Address.getScopeId()", "java.net.Inet6Address.hashCode()",
			"java.net.Inet6Address.isAnyLocalAddress()", "java.net.Inet6Address.isIPv4CompatibleAddress()",
			"java.net.Inet6Address.isLinkLocalAddress()", "java.net.Inet6Address.isLoopbackAddress()",
			"java.net.Inet6Address.isMCGlobal()", "java.net.Inet6Address.isMCLinkLocal()",
			"java.net.Inet6Address.isMCNodeLocal()", "java.net.Inet6Address.isMCOrgLocal()",
			"java.net.Inet6Address.isMCSiteLocal()", "java.net.Inet6Address.isMulticastAddress()",
			"java.net.Inet6Address.isSiteLocalAddress()", "java.net.InetAddress.getLoopbackAddress()",
			"java.net.InetSocketAddress.equals(java.lang.Object)", "java.net.InetSocketAddress.hashCode()",
			"java.net.NoRouteToHostException.<init>()", "java.net.NoRouteToHostException.<init>(java.lang.String)",
			"java.net.PortUnreachableException.<init>()", "java.net.PortUnreachableException.<init>(java.lang.String)",
			"java.net.URISyntaxException.<init>(java.lang.String, java.lang.String)",
			"java.net.URISyntaxException.<init>(java.lang.String, java.lang.String, int)",
			"java.net.URISyntaxException.getIndex()", "java.net.URISyntaxException.getInput()",
			"java.net.URISyntaxException.getMessage()",
			"java.net.http.HttpConnectTimeoutException.<init>(java.lang.String)",
			"java.util.concurrent.ThreadLocalRandom.current()");

	/**
	 * Calls each list names on its own, by the list that names them.
	 */
	private static final Map<Path, List<String>> OPENING_AND_CHANGING_CALLS = Map.of(
			FileHandlerConstants.ARCHUNIT_CLASSLOADER_METHODS,
			List.of("java.lang.ClassLoader.clearAssertionStatus()",
					"java.lang.ClassLoader.getResourceAsStream(java.lang.String)",
					"java.lang.ClassLoader.setClassAssertionStatus(java.lang.String, boolean)",
					"java.lang.ClassLoader.setDefaultAssertionStatus(boolean)",
					"java.lang.ClassLoader.setPackageAssertionStatus(java.lang.String, boolean)",
					"java.net.URLClassLoader.<init>(java.net.URL[])",
					"java.net.URLClassLoader.newInstance(java.net.URL[])",
					"java.sql.DriverManager.deregisterDriver(java.sql.Driver)", "java.sql.DriverManager.drivers()",
					"java.sql.DriverManager.getConnection(java.lang.String)",
					"java.sql.DriverManager.getConnection(java.lang.String, java.lang.String, java.lang.String)",
					"java.sql.DriverManager.getConnection(java.lang.String, java.util.Properties)",
					"java.sql.DriverManager.getDriver(java.lang.String)", "java.sql.DriverManager.getDrivers()",
					"java.util.ResourceBundle.clearCache()", "java.util.ResourceBundle.getBundle(java.lang.String)",
					"java.util.ResourceBundle.getBundle(java.lang.String, java.util.Locale, java.lang.ClassLoader)",
					"java.util.ServiceLoader.load(java.lang.Class)",
					"java.util.ServiceLoader.loadInstalled(java.lang.Class)",
					"javax.script.ScriptEngineManager.<init>()",
					"javax.script.ScriptEngineManager.<init>(java.lang.ClassLoader)"),
			FileHandlerConstants.ARCHUNIT_ENVIRONMENT_ACCESS_METHODS, List.of("java.lang.ProcessBuilder.environment()",
					"java.lang.System.setErr()", "java.lang.System.setIn()", "java.lang.System.setOut()"),
			FileHandlerConstants.ARCHUNIT_FILESYSTEM_METHODS,
			List.of("java.lang.ProcessBuilder$Redirect.appendTo(java.io.File)",
					"java.lang.ProcessBuilder$Redirect.from(java.io.File)",
					"java.lang.ProcessBuilder$Redirect.to(java.io.File)",
					"java.lang.ProcessBuilder.redirectError(java.io.File)",
					"java.lang.ProcessBuilder.redirectInput(java.io.File)",
					"java.lang.ProcessBuilder.redirectOutput(java.io.File)",
					"java.nio.file.SecureDirectoryStream.deleteDirectory(java.lang.Object)",
					"java.nio.file.SecureDirectoryStream.deleteFile(java.lang.Object)",
					"java.nio.file.SecureDirectoryStream.move(java.lang.Object, java.nio.file.SecureDirectoryStream, java.lang.Object)",
					"java.nio.file.SecureDirectoryStream.newByteChannel(java.lang.Object, java.util.Set, java.nio.file.attribute.FileAttribute[])",
					"java.nio.file.SecureDirectoryStream.newDirectoryStream(java.lang.Object, java.nio.file.LinkOption[])",
					"java.nio.file.spi.FileSystemProvider.deleteIfExists(java.nio.file.Path)",
					"java.nio.file.spi.FileSystemProvider.newAsynchronousFileChannel(java.nio.file.Path, java.util.Set, java.util.concurrent.ExecutorService, java.nio.file.attribute.FileAttribute[])",
					"java.nio.file.spi.FileSystemProvider.newByteChannel(java.nio.file.Path, java.util.Set, java.nio.file.attribute.FileAttribute[])",
					"java.nio.file.spi.FileSystemProvider.newFileChannel(java.nio.file.Path, java.util.Set, java.nio.file.attribute.FileAttribute[])",
					"java.nio.file.spi.FileSystemProvider.newInputStream(java.nio.file.Path, java.nio.file.OpenOption[])",
					"java.nio.file.spi.FileSystemProvider.newOutputStream(java.nio.file.Path, java.nio.file.OpenOption[])",
					"javax.imageio.spi.ImageInputStreamSpi.createInputStreamInstance(java.lang.Object)",
					"javax.imageio.spi.ImageInputStreamSpi.createInputStreamInstance(java.lang.Object, boolean, java.io.File)",
					"javax.imageio.spi.ImageOutputStreamSpi.createOutputStreamInstance(java.lang.Object)",
					"javax.imageio.spi.ImageOutputStreamSpi.createOutputStreamInstance(java.lang.Object, boolean, java.io.File)",
					"javax.imageio.stream.FileCacheImageOutputStream.<init>(java.io.OutputStream, java.io.File)",
					"javax.imageio.stream.FileImageOutputStream.<init>(java.io.File)",
					"javax.imageio.ImageIO.createImageInputStream(java.lang.Object)",
					"javax.imageio.ImageIO.read(java.io.File)", "javax.imageio.ImageIO.read(java.net.URL)",
					"javax.xml.parsers.DocumentBuilder.parse(java.io.File)",
					"javax.xml.parsers.DocumentBuilder.parse(org.xml.sax.InputSource)",
					"javax.xml.parsers.SAXParser.parse(java.io.File, org.xml.sax.HandlerBase)",
					"javax.xml.parsers.SAXParser.parse(java.io.File, org.xml.sax.helpers.DefaultHandler)",
					"javax.xml.parsers.SAXParser.parse(org.xml.sax.InputSource, org.xml.sax.HandlerBase)",
					"javax.xml.parsers.SAXParser.parse(org.xml.sax.InputSource, org.xml.sax.helpers.DefaultHandler)",
					"org.xml.sax.XMLReader.parse(org.xml.sax.InputSource)"),
			FileHandlerConstants.ARCHUNIT_JVM_TERMINATION_METHODS,
			List.of("javax.swing.JFrame.setDefaultCloseOperation(int)"), FileHandlerConstants.ARCHUNIT_NETWORK_METHODS,
			List.of("java.net.Inet4Address.getCanonicalHostName()", "java.net.Inet4Address.getHostName()",
					"java.net.Inet4Address.isReachable(int)",
					"java.net.Inet4Address.isReachable(java.net.NetworkInterface, int, int)",
					"java.net.Inet6Address.getCanonicalHostName()", "java.net.Inet6Address.getHostName()",
					"java.net.Inet6Address.isReachable(int)",
					"java.net.Inet6Address.isReachable(java.net.NetworkInterface, int, int)",
					"java.net.InetAddress.getByName(java.lang.String)", "java.net.InetSocketAddress.getHostName()",
					"java.net.InetSocketAddress.<init>(java.lang.String, int)", "java.net.URI.toURL()",
					"java.net.URL.<init>(java.lang.String)"),
			FileHandlerConstants.ARCHUNIT_REFLECTION_METHODS,
			List.of("java.lang.Class.getResourceAsStream(java.lang.String)",
					"java.lang.System.getLogger(java.lang.String, java.util.ResourceBundle)",
					"java.lang.reflect.Array.get(java.lang.Object, int)",
					"java.lang.reflect.Array.set(java.lang.Object, int, java.lang.Object)"),
			FileHandlerConstants.ARCHUNIT_THREAD_MANIPULATION_METHODS,
			List.of("java.lang.Thread$Builder", "java.lang.Thread.ofPlatform()", "java.lang.Thread.ofVirtual()",
					"java.lang.Thread.resume()", "java.lang.Thread.stop()", "java.lang.Thread.suspend()",
					"java.lang.Thread.join(long)", "java.lang.Thread.sleep(long)",
					"java.util.concurrent.CompletableFuture.thenCombineAsync(java.util.concurrent.CompletionStage, java.util.function.BiFunction)"));

	/**
	 * No list of either engine forbids a harmless call.
	 */
	@Test
	void harmlessCallsAreInNoList() {
		for (List<Path> pair : RESOURCE_PAIRS) {
			Set<String> forbidden = ForbiddenMethodMatcher.effectiveMethods(pair.get(0));
			for (String call : HARMLESS_CALLS) {
				assertThat(forbidden).as(call)
						.noneMatch(policyEntry -> ForbiddenMethodMatcher.matches(call, policyEntry));
			}
		}
	}

	/**
	 * Every call that opens a file, asks for a host name or changes a thread or the
	 * whole JVM is forbidden by its own list.
	 */
	@Test
	void openingAndChangingCallsAreInTheirList() {
		OPENING_AND_CHANGING_CALLS.forEach((resource, calls) -> {
			Set<String> forbidden = ForbiddenMethodMatcher.effectiveMethods(resource);
			for (String call : calls) {
				assertThat(forbidden).as(call)
						.anyMatch(policyEntry -> ForbiddenMethodMatcher.matches(call, policyEntry));
			}
		});
	}

	/**
	 * Loading classes is refused as class loading only. An entry in the list of
	 * another rule would make the message name that rule instead.
	 */
	@Test
	void classLoadingCallsAreInNoOtherList() {
		for (List<Path> pair : RESOURCE_PAIRS) {
			if (!pair.get(0).equals(FileHandlerConstants.ARCHUNIT_CLASSLOADER_METHODS)) {
				assertThat(ForbiddenMethodMatcher.effectiveMethods(pair.get(0))).as("%s", pair.get(0).getFileName())
						.noneMatch(policyEntry -> policyEntry.startsWith("java.net.URLClassLoader")
								|| policyEntry.startsWith("java.sql.DriverManager")
								|| policyEntry.startsWith("java.util.ResourceBundle.")
								|| policyEntry.startsWith("java.util.ServiceLoader")
								|| policyEntry.startsWith("javax.script.ScriptEngineManager"));
			}
		}
	}

	/**
	 * Parsing an XML file is refused as file access only, so an entry for the file
	 * is enough.
	 */
	@Test
	void parsingAnXmlFileIsNoNetworkAccess() {
		Set<String> forbidden = ForbiddenMethodMatcher.effectiveMethods(FileHandlerConstants.ARCHUNIT_NETWORK_METHODS);
		for (String call : List.of("javax.xml.parsers.DocumentBuilder.parse(java.io.File)",
				"javax.xml.parsers.SAXParser.parse(java.io.File, org.xml.sax.HandlerBase)",
				"javax.xml.parsers.SAXParser.parse(java.io.File, org.xml.sax.helpers.DefaultHandler)")) {
			assertThat(forbidden).as(call).noneMatch(policyEntry -> ForbiddenMethodMatcher.matches(call, policyEntry));
		}
	}

	/**
	 * Starting a pipeline of commands is refused as command execution only, as
	 * starting one command is.
	 */
	@Test
	void startingAPipelineIsNoThreadManipulation() {
		String call = "java.lang.ProcessBuilder.startPipeline(java.util.List)";
		assertThat(ForbiddenMethodMatcher.effectiveMethods(FileHandlerConstants.ARCHUNIT_THREAD_MANIPULATION_METHODS))
				.noneMatch(policyEntry -> ForbiddenMethodMatcher.matches(call, policyEntry));
		assertThat(ForbiddenMethodMatcher.effectiveMethods(FileHandlerConstants.ARCHUNIT_COMMAND_EXECUTION_METHODS))
				.anyMatch(policyEntry -> ForbiddenMethodMatcher.matches(call, policyEntry));
	}

	/**
	 * Asserts that the policy forbids every public member of a type, or every one
	 * with a selected name.
	 *
	 * @param type          the JDK type
	 * @param resource      the method list
	 * @param selectedNames the names to check, or none for all
	 */
	private static void assertPublicSurfaceCovered(Class<?> type, Path resource, Set<String> selectedNames) {
		assertPublicSurfaceCovered(type, resource, selectedNames, Set.of());
	}

	/**
	 * Asserts that the policy forbids every public member of a type except the
	 * named ones.
	 *
	 * @param type          the JDK type
	 * @param resource      the method list
	 * @param excludedNames the names allowed on purpose
	 */
	private static void assertPublicSurfaceCoveredExcept(Class<?> type, Path resource, Set<String> excludedNames) {
		assertPublicSurfaceCovered(type, resource, Set.of(), excludedNames);
	}

	/**
	 * Asserts that the policy forbids every public member of a type that is
	 * selected and not excluded.
	 *
	 * @param type          the JDK type
	 * @param resource      the method list
	 * @param selectedNames the names to check, or none for all
	 * @param excludedNames the names allowed on purpose
	 */
	private static void assertPublicSurfaceCovered(Class<?> type, Path resource, Set<String> selectedNames,
			Set<String> excludedNames) {
		Set<String> forbidden = ForbiddenMethodMatcher.effectiveMethods(resource);
		Stream<Executable> methods = Arrays.stream(type.getDeclaredMethods()).map(method -> (Executable) method);
		Stream<Executable> constructors = Arrays.stream(type.getDeclaredConstructors())
				.map(constructor -> (Executable) constructor);
		List<String> surface = Stream.concat(methods, constructors)
				.filter(member -> Modifier.isPublic(member.getModifiers()))
				.filter(member -> selectedNames.isEmpty() || selectedNames.contains(member.getName()))
				.filter(member -> !excludedNames.contains(member.getName())).map(BlacklistParityTest::signatureOf)
				.sorted().toList();
		assertThat(surface).as("generated JDK %s surface on Java %s", type.getName(), Runtime.version().feature())
				.isNotEmpty().allMatch(
						actual -> forbidden.stream()
								.anyMatch(policyEntry -> ForbiddenMethodMatcher.matches(actual, policyEntry)),
						"every public sensitive member is represented by the versioned policy");
	}

	private static String signatureOf(Executable executable) {
		String name = executable instanceof java.lang.reflect.Constructor<?> ? "<init>" : executable.getName();
		String parameters = Arrays.stream(executable.getParameterTypes()).map(Class::getTypeName)
				.collect(java.util.stream.Collectors.joining(", "));
		return executable.getDeclaringClass().getName() + "." + name + "(" + parameters + ")";
	}
}
