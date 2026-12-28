package de.tum.cit.ase.ares.integration.aop.allowed;

import java.net.URI;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.AccessMode;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.spi.FileSystemProvider;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A provider from outside the JDK for {@code jar:} addresses, as a class loader
 * of the code could bring one. Whatever archive it is asked for, it hands out
 * the one a test chose.
 */
public final class LoadedArchiveProvider extends FileSystemProvider {

	/** How often a provider of this class was asked to open an archive. */
	static final AtomicInteger ASKED = new AtomicInteger();

	/** What it hands out instead of the archive asked for. */
	static FileSystem handedOut;

	/** Takes the scheme of the provider in the JDK. */
	@Override
	public String getScheme() {
		return "jar";
	}

	/** Hands out the chosen archive. */
	@Override
	public FileSystem newFileSystem(URI address, Map<String, ?> settings) {
		ASKED.incrementAndGet();
		return handedOut;
	}

	/** Not needed here. */
	@Override
	public FileSystem getFileSystem(URI address) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public Path getPath(URI address) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public SeekableByteChannel newByteChannel(Path file, Set<? extends OpenOption> options,
			FileAttribute<?>... attributes) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public DirectoryStream<Path> newDirectoryStream(Path folder, DirectoryStream.Filter<? super Path> filter) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public void createDirectory(Path folder, FileAttribute<?>... attributes) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public void delete(Path file) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public void copy(Path source, Path target, CopyOption... options) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public void move(Path source, Path target, CopyOption... options) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public boolean isSameFile(Path file, Path other) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public boolean isHidden(Path file) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public FileStore getFileStore(Path file) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public void checkAccess(Path file, AccessMode... modes) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public <V extends FileAttributeView> V getFileAttributeView(Path file, Class<V> type, LinkOption... options) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public <A extends BasicFileAttributes> A readAttributes(Path file, Class<A> type, LinkOption... options) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public Map<String, Object> readAttributes(Path file, String names, LinkOption... options) {
		throw new UnsupportedOperationException();
	}

	/** Not needed here. */
	@Override
	public void setAttribute(Path file, String name, Object value, LinkOption... options) {
		throw new UnsupportedOperationException();
	}
}
