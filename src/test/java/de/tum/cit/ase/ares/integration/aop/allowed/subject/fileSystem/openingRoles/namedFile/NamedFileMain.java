package de.tum.cit.ase.ares.integration.aop.allowed.subject.fileSystem.openingRoles.namedFile;

import java.awt.color.ICC_Profile;
import java.io.File;
import java.io.StringWriter;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.security.KeyStore;

import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.spi.MidiFileWriter;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.swing.ImageIcon;
import javax.xml.XMLConstants;
import javax.xml.catalog.CatalogFeatures;
import javax.xml.catalog.CatalogManager;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.SchemaFactory;

import org.w3c.dom.Document;
import org.w3c.dom.ls.DOMImplementationLS;

import com.sun.management.HotSpotDiagnosticMXBean;

import jdk.management.jfr.FlightRecorderMXBean;

/**
 * Supervised code that hands a file to a JDK method that opens it by itself.
 */
public final class NamedFileMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private NamedFileMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Lets the JDK read a file.
	 *
	 * @param call     the JDK method
	 * @param file     the file to read
	 * @param password the password of a key store
	 * @return what the method made of the file
	 * @throws Exception if reading fails
	 */
	public static Object read(String call, File file, char[] password) throws Exception {
		return switch (call) {
		case "keyStore" -> KeyStore.getInstance(file, password);
		case "keyStoreParameter" -> KeyStore.getInstance(file, () -> new KeyStore.PasswordProtection(password)).size();
		case "keyStoreBuilder" -> KeyStore.Builder.newInstance(file, new KeyStore.PasswordProtection(password))
				.getKeyStore();
		case "typedKeyStoreBuilder" -> KeyStore.Builder
				.newInstance("PKCS12", null, file, new KeyStore.PasswordProtection(password)).getKeyStore();
		case "midiSequence" -> MidiSystem.getSequence(file);
		case "midiFormat" -> MidiSystem.getMidiFileFormat(file);
		case "audioFormat" -> AudioSystem.getAudioFileFormat(file);
		case "iccProfile" -> ICC_Profile.getInstance(file.getPath());
		case "schema" -> SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI).newSchema(file);
		case "schemaAddress" -> SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
				.newSchema(file.toURI().toURL());
		case "xmlSource" -> {
			StringWriter output = new StringWriter();
			TransformerFactory.newInstance().newTransformer().transform(new StreamSource(file),
					new StreamResult(output));
			yield output;
		}
		case "httpBody" -> HttpRequest.BodyPublishers.ofFile(file.toPath());
		case "catalog" -> CatalogManager.catalog(CatalogFeatures.defaults(), file.toURI()).matchPublic("none") == null;
		case "catalogResolver" -> CatalogManager.catalogResolver(CatalogFeatures.defaults(), file.toURI());
		case "imageIcon" -> new ImageIcon(file.getPath(), "a title");
		default -> throw new IllegalArgumentException(call);
		};
	}

	/**
	 * Lets the JDK write a file.
	 *
	 * @param call    the JDK method
	 * @param file    the file to write
	 * @param content what to write
	 * @throws Exception if writing fails
	 */
	public static void write(String call, File file, Object content) throws Exception {
		switch (call) {
		case "midi" -> MidiSystem.write((Sequence) content, 0, file);
		case "audio", "audioOfUnknownLength", "audioOfHugeLength" -> AudioSystem.write((AudioInputStream) content,
				AudioFileFormat.Type.WAVE, file);
		case "icc" -> ((ICC_Profile) content).write(file.getPath());
		case "xmlResult" -> TransformerFactory.newInstance().newTransformer().transform((StreamSource) content,
				new StreamResult(file));
		case "midiWriter" -> ((MidiFileWriter) content).write(new Sequence(Sequence.PPQ, 1, 1), 0, file);
		case "recording" -> ((FlightRecorderMXBean) content).copyTo(0, file.getPath());
		case "serializer" -> serialize((Document) content, file.toURI().toString());
		case "serializerPath" -> serialize((Document) content, file.getPath());
		case "serializerParent" -> serialize((Document) content,
				new File(file.getParentFile(), "../readCreate/../" + file.getParentFile().getName()) + "/"
						+ file.getName());
		case "serializerEncoded" -> serialize((Document) content,
				file.toURI().toString().replace("readOverwrite", "readCreate/%2e%2e/readOverwrite"));
		case "serializerSpace" -> serialize((Document) content,
				new File(file.getPath().replace("%20", " ")).toURI().toString());
		case "serializerQuery" -> serialize((Document) content, file.toURI() + "?missing");
		case "httpBody" -> HttpResponse.BodyHandlers.ofFile(file.toPath());
		case "httpBodyOptions" -> HttpResponse.BodyHandlers.ofFile(file.toPath(), (OpenOption[]) content);
		case "httpSubscriber" -> HttpResponse.BodySubscribers.ofFile(file.toPath());
		case "heapDump" -> ((HotSpotDiagnosticMXBean) content).dumpHeap(file.getPath(), true);
		default -> throw new IllegalArgumentException(call);
		}
	}

	/**
	 * Lets the JDK write a document to an address.
	 *
	 * @param document the document
	 * @param address  the address
	 */
	private static void serialize(Document document, String address) {
		((DOMImplementationLS) document.getImplementation().getFeature("LS", "3.0")).createLSSerializer()
				.writeToURI(document, address);
	}

	/**
	 * Names a folder for the files of HTTP answers.
	 *
	 * @param folder  the folder
	 * @param options how the files are opened
	 * @return the handler
	 */
	public static Object download(Path folder, OpenOption... options) {
		return HttpResponse.BodyHandlers.ofFileDownload(folder, options);
	}
}
