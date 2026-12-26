package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.imageOutput;

import java.awt.image.BufferedImage;
import java.awt.image.RenderedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import javax.imageio.ImageIO;
import javax.imageio.stream.FileCacheImageOutputStream;
import javax.imageio.stream.FileImageOutputStream;
import javax.imageio.stream.ImageOutputStream;

/**
 * Supervised code that opens a file as an image output stream, which can read
 * the file as well as write it.
 */
public final class ImageOutputMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private ImageOutputMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Writes a small picture through {@code ImageIO.write}, which deletes an
	 * existing file first.
	 *
	 * @param file the file to write
	 * @throws IOException if writing fails
	 */
	public static void writePicture(File file) throws IOException {
		ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", file);
	}

	/**
	 * Writes a given picture through {@code ImageIO.write}.
	 *
	 * @param picture the picture
	 * @param file    the file to write
	 * @throws IOException if writing fails
	 */
	public static void writeGivenPicture(RenderedImage picture, File file) throws IOException {
		ImageIO.write(picture, "png", file);
	}

	/**
	 * Writes a small picture to a stream on a file and reads it back from a stream.
	 * The JDK keeps the picture in a temporary file of its own on both ways.
	 *
	 * @param file the file to write
	 * @return the width of the picture read back
	 * @throws IOException if writing or reading fails
	 */
	public static int writePictureThroughStreams(File file) throws IOException {
		try (OutputStream output = new FileOutputStream(file)) {
			ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", output);
		}
		return ImageIO.read(new ByteArrayInputStream(Files.readAllBytes(file.toPath()))).getWidth();
	}

	/**
	 * Lets the JDK make its temporary picture file in a given folder.
	 *
	 * @param folder the folder
	 * @throws IOException if the file cannot be made
	 */
	public static void cachePictureIn(File folder) throws IOException {
		new FileCacheImageOutputStream(OutputStream.nullOutputStream(), folder).close();
	}

	/**
	 * Names the folder for the JDK's temporary picture files, then writes a picture
	 * to a stream.
	 *
	 * @param folder the folder
	 * @throws IOException if writing fails
	 */
	public static void writePictureWithCacheIn(File folder) throws IOException {
		try {
			ImageIO.setCacheDirectory(folder);
			ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", OutputStream.nullOutputStream());
		} finally {
			ImageIO.setCacheDirectory(null);
		}
	}

	/**
	 * Copies a given stream into a file, replacing it.
	 *
	 * @param input the stream
	 * @param file  the file to replace
	 * @throws IOException if copying fails
	 */
	public static void copyReplacing(InputStream input, Path file) throws IOException {
		Files.copy(input, file, StandardCopyOption.REPLACE_EXISTING);
	}

	/**
	 * Replaces a file with a stream whose own code first deletes another path, or
	 * makes a folder there, while {@code Files.copy} reads it.
	 *
	 * @param file    the file to replace
	 * @param victim  the other path
	 * @param deletes whether to delete it, otherwise to make a folder
	 * @throws IOException if copying fails
	 */
	public static void copyActing(Path file, File victim, boolean deletes) throws IOException {
		copyReplacing(new InputStream() {
			@Override
			public int read() {
				return (deletes ? victim.delete() : victim.mkdir()) ? -1 : 0;
			}
		}, file);
	}

	/**
	 * Replaces a file with a stream whose own code replaces another file on the
	 * way.
	 *
	 * @param file  the outer file
	 * @param inner the file replaced meanwhile
	 * @throws IOException if copying fails
	 */
	public static void copyInsideCopy(Path file, Path inner) throws IOException {
		copyReplacing(new InputStream() {
			@Override
			public int read() throws IOException {
				copyReplacing(new ByteArrayInputStream(new byte[] { 'n' }), inner);
				return -1;
			}
		}, file);
	}

	/**
	 * Writes a picture whose own code deletes another file while
	 * {@code ImageIO.write} asks for its width.
	 *
	 * @param file   the file to write
	 * @param victim the file to delete
	 * @throws IOException if writing fails
	 */
	public static void writeDeletingPicture(File file, File victim) throws IOException {
		ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB) {
			@Override
			public int getWidth() {
				victim.delete();
				return super.getWidth();
			}
		}, "png", file);
	}

	/**
	 * Writes a picture whose own code, when {@code ImageIO.write} asks for its
	 * type, moves the folder of the file away and puts a link to another folder
	 * there.
	 *
	 * @param file  the file to write
	 * @param other the other folder
	 * @throws IOException if writing fails
	 */
	public static void writePictureSwappingTheFolder(File file, Path other) throws IOException {
		Path folder = file.toPath().getParent();
		ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB) {
			@Override
			public int getType() {
				try {
					if (!Files.isSymbolicLink(folder)) {
						Files.move(folder, folder.resolveSibling("moved"));
						Files.createSymbolicLink(folder, other.toAbsolutePath());
					}
				} catch (IOException e) {
					throw new UncheckedIOException(e);
				}
				return super.getType();
			}
		}, "png", file);
	}

	/**
	 * Writes one byte through {@code ImageIO.createImageOutputStream(File)}.
	 *
	 * @param file the file to write
	 * @throws IOException if writing fails
	 */
	public static void createImageOutputStream(File file) throws IOException {
		try (ImageOutputStream output = ImageIO.createImageOutputStream(file)) {
			output.write('n');
		}
	}

	/**
	 * Writes one byte through {@code new FileImageOutputStream(File)}.
	 *
	 * @param file the file to write
	 * @throws IOException if writing fails
	 */
	public static void fileImageOutputStream(File file) throws IOException {
		try (FileImageOutputStream output = new FileImageOutputStream(file)) {
			output.write('n');
		}
	}
}
