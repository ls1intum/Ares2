package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.openStreams;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.InflaterOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Supervised code that reads and writes data through streams it was given or
 * made over memory, and opens no file.
 */
public final class OpenStreamMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private OpenStreamMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Writes every kind of value to memory and reads it back.
	 *
	 * @return the values read, joined
	 * @throws IOException never, the streams are in memory
	 */
	public static String values() throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutput output = new DataOutputStream(bytes);
		output.writeBoolean(true);
		output.writeByte(1);
		output.writeByte(2);
		output.writeChar('c');
		output.writeDouble(1.5);
		output.writeFloat(2.5f);
		output.writeInt(3);
		output.writeLong(4L);
		output.writeShort(5);
		output.writeShort(6);
		output.writeUTF("utf");
		output.writeBytes("ab");
		output.writeChars("d");
		DataInput input = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
		byte[] two = new byte[2];
		String read = input.readBoolean() + ":" + input.readByte() + ":" + input.readUnsignedByte() + ":"
				+ input.readChar() + ":" + input.readDouble() + ":" + input.readFloat() + ":" + input.readInt() + ":"
				+ input.readLong() + ":" + input.readShort() + ":" + input.readUnsignedShort() + ":" + input.readUTF();
		input.readFully(two);
		return read + ":" + (char) two[0] + (char) two[1] + ":" + input.readChar() + ":" + input.readLine();
	}

	/**
	 * Packs a byte into archives in memory and unpacks it again.
	 *
	 * @return the byte read from each archive, joined
	 * @throws IOException never, the streams are in memory
	 */
	public static String archives() throws IOException {
		ByteArrayOutputStream packed = new ByteArrayOutputStream();
		try (GZIPOutputStream gzip = new GZIPOutputStream(packed)) {
			gzip.write(7);
		}
		int fromGzip = new GZIPInputStream(new ByteArrayInputStream(packed.toByteArray())).read();
		ByteArrayOutputStream zipped = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(zipped)) {
			zip.putNextEntry(new ZipEntry("entry"));
			zip.write(8);
			zip.closeEntry();
		}
		ZipInputStream unzip = new ZipInputStream(new ByteArrayInputStream(zipped.toByteArray()));
		unzip.getNextEntry();
		int fromZip = unzip.read();
		ByteArrayOutputStream jarred = new ByteArrayOutputStream();
		try (JarOutputStream jar = new JarOutputStream(jarred, new Manifest())) {
			jar.putNextEntry(new JarEntry("entry"));
			jar.write(9);
			jar.closeEntry();
		}
		JarInputStream unjar = new JarInputStream(new ByteArrayInputStream(jarred.toByteArray()));
		unjar.getNextJarEntry();
		int fromJar = unjar.read();
		new InflaterOutputStream(new ByteArrayOutputStream()).close();
		return fromGzip + ":" + fromZip + ":" + fromJar;
	}

	/**
	 * Reads two bytes and a number from a socket that is already connected.
	 *
	 * @param socket the socket
	 * @return the number read
	 * @throws IOException if reading fails
	 */
	public static int fromSocket(Socket socket) throws IOException {
		DataInputStream input = new DataInputStream(socket.getInputStream());
		input.readFully(new byte[2]);
		return input.readInt();
	}
}
