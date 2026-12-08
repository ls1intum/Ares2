package de.tum.cit.ase.ares.api.policy.policySubComponents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

import de.tum.cit.ase.ares.api.buildtoolconfiguration.BuildToolConfiguration;
import de.tum.cit.ase.ares.api.policy.SecurityPolicyReaderAndDirector;

import example.nest.NestHostFixture;

/**
 * Checks that a class file found through a loader below an untrusted folder,
 * such as the exercise's compiled output, adds no nested classes to an
 * exemption, while Ares' own copy and files elsewhere still do.
 */
class ExemptedClassNestsLoaderOriginTest {

	/** The host whose nest the tests read. */
	private static final String HOST = NestHostFixture.class.getName();

	/** The path of the host's class file inside a class folder or archive. */
	private static final String HOST_FILE = HOST.replace('.', '/') + ".class";

	/** A member the host's nest lists. */
	private static final String MEMBER = NestHostFixture.Pair.class.getName();

	/** A loader without a parent that finds no files. */
	private static final ClassLoader LOADER_WITHOUT_FILES = new ClassLoader(null) {
	};

	/** A folder that is not untrusted lends its file's nest members. */
	@Test
	void aTrustedFolderAddsTheNest(@TempDir Path work) throws IOException {
		Path classes = folderWithHost(work.resolve("classes"));
		assertTrue(expanded(classes, work.resolve("elsewhere")).contains(MEMBER));
	}

	/** The same folder named as untrusted keeps the exact name only. */
	@Test
	void anUntrustedFolderKeepsTheExactName(@TempDir Path work) throws IOException {
		Path classes = folderWithHost(work.resolve("classes"));
		assertEquals(List.of(HOST), expanded(classes, classes));
	}

	/** An archive outside the untrusted folder lends its file's nest members. */
	@Test
	void aTrustedArchiveAddsTheNest(@TempDir Path work) throws IOException {
		Path archive = archiveWithHost(work.resolve("lib/fixture.jar"));
		assertTrue(expanded(archive, work.resolve("output")).contains(MEMBER));
	}

	/** An archive inside the untrusted folder keeps the exact name only. */
	@Test
	void anArchiveInTheUntrustedFolderKeepsTheExactName(@TempDir Path work) throws IOException {
		Path archive = archiveWithHost(work.resolve("output/fixture.jar"));
		assertEquals(List.of(HOST), expanded(archive, work.resolve("output")));
	}

	/** An untrusted folder named through a link still covers the real folder. */
	@Test
	void anUntrustedFolderNamedThroughALinkIsRecognised(@TempDir Path work) throws IOException {
		Path classes = folderWithHost(work.resolve("classes"));
		Path link = work.resolve("link");
		try {
			Files.createSymbolicLink(link, classes);
		} catch (IOException | UnsupportedOperationException unsupported) {
			Assumptions.abort("Symbolic links cannot be created here: " + unsupported);
		}
		assertEquals(List.of(HOST), expanded(classes, link));
	}

	/** A folder whose name only starts like the untrusted one is not inside it. */
	@Test
	void aSiblingWithTheSamePrefixIsNotInside(@TempDir Path work) throws IOException {
		Path classes = folderWithHost(work.resolve("out2"));
		Files.createDirectories(work.resolve("out"));
		assertTrue(expanded(classes, work.resolve("out")).contains(MEMBER));
	}

	/** An untrusted folder that does not exist yet changes nothing. */
	@Test
	void aMissingUntrustedFolderChangesNothing(@TempDir Path work) throws IOException {
		Path classes = folderWithHost(work.resolve("classes"));
		assertTrue(expanded(classes, work.resolve("absent/deeper")).contains(MEMBER));
	}

	/** A folder name with a space and a percent sign is read correctly. */
	@Test
	void anEscapedFolderNameIsReadCorrectly(@TempDir Path work) throws IOException {
		Path classes = folderWithHost(work.resolve("with space%25"));
		assertTrue(expanded(classes, work.resolve("elsewhere")).contains(MEMBER));
		assertEquals(List.of(HOST), expanded(classes, classes));
	}

	/**
	 * Ares' own copy of one of its classes still lends its nest when the folder it
	 * sits in is the untrusted one, as in this repository's own test runs.
	 */
	@Test
	void aresOwnCopyStaysTrusted() throws Exception {
		String director = SecurityPolicyReaderAndDirector.class.getName();
		Path aresLocation = Path
				.of(ExemptedClassNests.class.getProtectionDomain().getCodeSource().getLocation().toURI());
		List<String> expanded = ExemptedClassNests.expandThroughLoader(List.of(director),
				ExemptedClassNests.class.getClassLoader(), List.of(aresLocation));
		assertTrue(expanded.contains(director + "$Builder"), expanded.toString());
	}

	/** A copy of an Ares class elsewhere in the untrusted folder is not trusted. */
	@Test
	void aCopyOfAnAresClassIsNotTrusted(@TempDir Path work) throws IOException {
		String director = SecurityPolicyReaderAndDirector.class.getName();
		Path copy = work.resolve("copy");
		Path file = copy.resolve(director.replace('.', '/') + ".class");
		Files.createDirectories(file.getParent());
		try (InputStream input = ExemptedClassNests.class.getClassLoader()
				.getResourceAsStream(director.replace('.', '/') + ".class")) {
			Files.write(file, input.readAllBytes());
		}
		try (URLClassLoader loader = new URLClassLoader(new URL[] { copy.toUri().toURL() }, null)) {
			assertEquals(List.of(director),
					ExemptedClassNests.expandThroughLoader(List.of(director), loader, List.of(copy)));
		}
	}

	/**
	 * Only the exact file of the class counts as Ares' own copy, not another file
	 * in a folder below Ares' own, and an archive counts only as itself.
	 */
	@Test
	void onlyTheExactFileIsAresOwnCopy(@TempDir Path work) throws IOException {
		Path ares = Files.createDirectories(work.resolve("ares")).toRealPath();
		Path own = ares.resolve("x/T.class");
		Path below = ares.resolve("output/x/T.class");
		assertTrue(ExemptedClassNests.isOwnCopy(own, ares, "x.T"));
		assertFalse(ExemptedClassNests.isOwnCopy(below, ares, "x.T"));
		Path archive = Files.createFile(work.resolve("ares.jar")).toRealPath();
		assertTrue(ExemptedClassNests.isOwnCopy(archive, archive, "x.T"));
		assertFalse(ExemptedClassNests.isOwnCopy(own, null, "x.T"));
	}

	/** A class of the Java runtime image lends its nest. */
	@Test
	void aRuntimeImageClassAddsItsNest(@TempDir Path work) {
		List<String> expanded = ExemptedClassNests.expandThroughLoader(List.of("java.util.Map"),
				ClassLoader.getSystemClassLoader(), List.of(work));
		assertTrue(expanded.contains("java.util.Map$Entry"), expanded.toString());
	}

	/**
	 * A class file behind an address whose place on disk cannot be worked out keeps
	 * the exact name only once a folder is untrusted.
	 */
	@Test
	void anUnknownAddressKeepsTheExactName(@TempDir Path work) throws IOException {
		byte[] bytes = hostBytes();
		URL unknown = new URL(null, "unknown:/" + HOST_FILE, new FixedHandler(bytes, new AtomicBoolean()));
		ClassLoader loader = new SingleResourceLoader(unknown);
		assertTrue(ExemptedClassNests.expandThroughLoader(List.of(HOST), loader).contains(MEMBER));
		assertEquals(List.of(HOST), ExemptedClassNests.expandThroughLoader(List.of(HOST), loader, List.of(work)));
	}

	/**
	 * A class file in a trusted place whose stream fails when read keeps the exact
	 * name, and the stream really was asked for.
	 */
	@Test
	void anUnreadableTrustedFileKeepsTheExactName(@TempDir Path work) throws IOException {
		Path file = folderWithHost(work.resolve("classes")).resolve(HOST_FILE);
		AtomicBoolean opened = new AtomicBoolean();
		URL address = new URL(null, file.toUri().toString(), new FixedHandler(null, opened));
		ClassLoader loader = new SingleResourceLoader(address);
		assertEquals(List.of(HOST),
				ExemptedClassNests.expandThroughLoader(List.of(HOST), loader, List.of(work.resolve("output"))));
		assertTrue(opened.get());
	}

	/** The stream is read from a connection that keeps no shared cached archive. */
	@Test
	void theStreamIsReadWithoutTheSharedCache(@TempDir Path work) throws IOException {
		Path file = folderWithHost(work.resolve("classes")).resolve(HOST_FILE);
		FixedHandler handler = new FixedHandler(hostBytes(), new AtomicBoolean());
		ClassLoader loader = new SingleResourceLoader(new URL(null, file.toUri().toString(), handler));
		assertTrue(ExemptedClassNests.expandThroughLoader(List.of(HOST), loader, List.of(work.resolve("output")))
				.contains(MEMBER));
		assertFalse(handler.cachedWhenOpened());
	}

	/**
	 * A {@link SecurityException} raised while the untrusted folders are resolved,
	 * while the loader looks the file up, or while its stream opens escapes
	 * unchanged instead of being taken for an unreadable file.
	 */
	@Test
	void anAresRefusalEscapesTheLoaderPath(@TempDir Path work) throws IOException {
		SecurityException sentinel = new SecurityException("sentinel");
		try (MockedStatic<BuildToolConfiguration> configuration = mockStatic(BuildToolConfiguration.class)) {
			configuration.when(() -> BuildToolConfiguration.canonicalise(any())).thenThrow(sentinel);
			assertSame(sentinel, assertThrows(SecurityException.class,
					() -> ExemptedClassNests.expandThroughLoader(List.of(HOST), LOADER_WITHOUT_FILES, List.of(work))));
		}
		ClassLoader refusingLoader = new ClassLoader(null) {

			/** Refuses every lookup. */
			@Override
			public URL getResource(String name) {
				throw sentinel;
			}
		};
		assertSame(sentinel, assertThrows(SecurityException.class,
				() -> ExemptedClassNests.expandThroughLoader(List.of(HOST), refusingLoader, List.of(work))));
		Path file = folderWithHost(work.resolve("classes")).resolve(HOST_FILE);
		FixedHandler refusing = new FixedHandler(sentinel);
		ClassLoader loader = new SingleResourceLoader(new URL(null, file.toUri().toString(), refusing));
		assertSame(sentinel, assertThrows(SecurityException.class,
				() -> ExemptedClassNests.expandThroughLoader(List.of(HOST), loader, List.of(work.resolve("output")))));
	}

	/**
	 * A network share address becomes a Windows share path. The connection is a
	 * stand-in, since opening a share that does not exist fails on Windows.
	 */
	@Test
	@EnabledOnOs(OS.WINDOWS)
	void aShareAddressBecomesASharePath() throws IOException {
		URL share = new URL("file://server/share/dir/X.class");
		assertEquals(Path.of("\\\\server\\share\\dir\\X.class"),
				ExemptedClassNests.backingPath(share, mock(URLConnection.class)).orElseThrow());
	}

	/**
	 * Expands the host's nest through a loader over the given folder or archive,
	 * with one untrusted folder.
	 *
	 * @param classPath the folder or archive the loader reads
	 * @param untrusted the untrusted folder
	 * @return the expanded names
	 * @throws IOException if the loader cannot be closed
	 */
	private static List<String> expanded(Path classPath, Path untrusted) throws IOException {
		try (URLClassLoader loader = new URLClassLoader(new URL[] { classPath.toUri().toURL() }, null)) {
			return ExemptedClassNests.expandThroughLoader(List.of(HOST), loader, List.of(untrusted));
		}
	}

	/**
	 * Copies the host's class file into a class folder.
	 *
	 * @param folder the class folder
	 * @return the folder
	 * @throws IOException if copying fails
	 */
	private static Path folderWithHost(Path folder) throws IOException {
		Path file = folder.resolve(HOST_FILE);
		Files.createDirectories(file.getParent());
		Files.write(file, hostBytes());
		return folder;
	}

	/**
	 * Writes an archive holding only the host's class file.
	 *
	 * @param archive the archive to write
	 * @return the archive
	 * @throws IOException if writing fails
	 */
	private static Path archiveWithHost(Path archive) throws IOException {
		Files.createDirectories(archive.getParent());
		try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(archive))) {
			jar.putNextEntry(new JarEntry(HOST_FILE));
			jar.write(hostBytes());
			jar.closeEntry();
		}
		return archive;
	}

	/**
	 * Reads the host's compiled class file.
	 *
	 * @return its bytes
	 * @throws IOException if reading fails
	 */
	private static byte[] hostBytes() throws IOException {
		try (InputStream input = ExemptedClassNestsLoaderOriginTest.class.getClassLoader()
				.getResourceAsStream(HOST_FILE)) {
			return input.readAllBytes();
		}
	}

	/** A loader without a parent that answers every class file with one address. */
	private static final class SingleResourceLoader extends ClassLoader {

		/** The address handed out. */
		private final URL address;

		/**
		 * Creates the loader.
		 *
		 * @param address the address handed out for every name
		 */
		private SingleResourceLoader(URL address) {
			super(null);
			this.address = address;
		}

		/** {@inheritDoc} */
		@Override
		public URL getResource(String name) {
			return address;
		}
	}

	/**
	 * A handler whose connections serve fixed bytes, fail when read if there are
	 * none, or throw a given refusal, and record how their stream was asked for.
	 */
	private static final class FixedHandler extends URLStreamHandler {

		/** The bytes served, or null for a stream that fails. */
		private final byte[] bytes;

		/** Set once a stream was asked for. */
		private final AtomicBoolean opened;

		/** Thrown when a stream is asked for, or null to serve the bytes. */
		private final SecurityException refusal;

		/** Whether the connection would use the shared cache when its stream opened. */
		private final AtomicBoolean cached = new AtomicBoolean(true);

		/**
		 * Creates the handler.
		 *
		 * @param bytes  the bytes served, or null for a stream that fails
		 * @param opened set once a stream was asked for
		 */
		private FixedHandler(byte[] bytes, AtomicBoolean opened) {
			this.bytes = bytes == null ? null : bytes.clone();
			this.opened = opened;
			this.refusal = null;
		}

		/**
		 * Creates a handler whose streams throw the given refusal.
		 *
		 * @param refusal the exception thrown when a stream is asked for
		 */
		private FixedHandler(SecurityException refusal) {
			this.bytes = null;
			this.opened = new AtomicBoolean();
			this.refusal = refusal;
		}

		/**
		 * Tells whether the connection would have used the shared cache.
		 *
		 * @return the connection's cache setting when its stream was asked for
		 */
		private boolean cachedWhenOpened() {
			return cached.get();
		}

		/** {@inheritDoc} */
		@Override
		protected URLConnection openConnection(URL address) {
			return new URLConnection(address) {

				/** Connects to nothing. */
				@Override
				public void connect() {
					connected = true;
				}

				/** {@inheritDoc} */
				@Override
				public InputStream getInputStream() throws IOException {
					opened.set(true);
					cached.set(getUseCaches());
					if (refusal != null) {
						throw refusal;
					}
					if (bytes == null) {
						throw new IOException("unreadable");
					}
					return new ByteArrayInputStream(bytes);
				}
			};
		}
	}
}
