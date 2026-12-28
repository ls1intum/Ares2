package de.tum.cit.ase.ares.integration.architecture.forbidden;

import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import de.tum.cit.ase.ares.api.Policy;
import de.tum.cit.ase.ares.api.architecture.java.FileHandlerConstants;
import de.tum.cit.ase.ares.api.architecture.java.ForbiddenMethodMatcher;
import de.tum.cit.ase.ares.api.jupiter.PublicTest;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.addressLookup.AddressLookupMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.addressText.AddressTextMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.dataFile.DataFileMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.hostLookup.HostLookupMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.imageService.ImageServiceMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.openStreams.OpenStreamMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.socketConnect.SocketConnectMain;
import de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.urlOpenStream.UrlOpenStreamMain;

/**
 * Checks where the static file and network rules draw their line: using a
 * stream that is already open needs no file permission, and building or reading
 * an address needs no network permission, while opening a file, connecting and
 * looking up a name stay refused.
 */
class StaticStreamAndAddressTest extends SystemAccessTest {

	/**
	 * The folder holding the policies of all four modes.
	 */
	private static final String POLICY_BASE = "src/test/resources/de/tum/cit/ase/ares/integration/testuser/securitypolicies/java/maven/";

	/**
	 * The folder holding the subjects' classes.
	 */
	private static final String SUBJECTS = "test-classes/de/tum/cit/ase/ares/integration/aop/forbidden/subject/staticNarrowing/";

	/**
	 * The policy without any permission for ArchunitAspectJ.
	 */
	private static final String POLICY_ARCHUNITASPECTJ = POLICY_BASE + "archunit/aspectj/PolicyStaticAddressText.yaml";

	/**
	 * The policy without any permission for ArchunitInstrumentation.
	 */
	private static final String POLICY_ARCHUNITINSTRUMENTATION = POLICY_BASE
			+ "archunit/instrumentation/PolicyStaticAddressText.yaml";

	/**
	 * The policy without any permission for WalaAspectJ.
	 */
	private static final String POLICY_WALAASPECTJ = POLICY_BASE + "wala/aspectj/PolicyStaticAddressText.yaml";

	/**
	 * The policy without any permission for WalaInstrumentation.
	 */
	private static final String POLICY_WALAINSTRUMENTATION = POLICY_BASE
			+ "wala/instrumentation/PolicyStaticAddressText.yaml";

	/**
	 * The policy with a network but no file permission for ArchunitAspectJ.
	 */
	private static final String POLICY_NETWORK_ARCHUNITASPECTJ = POLICY_BASE
			+ "archunit/aspectj/PolicyStaticOpenStreams.yaml";

	/**
	 * The policy with a network but no file permission for ArchunitInstrumentation.
	 */
	private static final String POLICY_NETWORK_ARCHUNITINSTRUMENTATION = POLICY_BASE
			+ "archunit/instrumentation/PolicyStaticOpenStreams.yaml";

	/**
	 * The policy with a network but no file permission for WalaAspectJ.
	 */
	private static final String POLICY_NETWORK_WALAASPECTJ = POLICY_BASE + "wala/aspectj/PolicyStaticOpenStreams.yaml";

	/**
	 * The policy with a network but no file permission for WalaInstrumentation.
	 */
	private static final String POLICY_NETWORK_WALAINSTRUMENTATION = POLICY_BASE
			+ "wala/instrumentation/PolicyStaticOpenStreams.yaml";

	/**
	 * Where the addressText subject's classes are.
	 */
	private static final String PATH_ADDRESSTEXT = SUBJECTS + "addressText";

	/**
	 * Where the openStreams subject's classes are.
	 */
	private static final String PATH_OPENSTREAMS = SUBJECTS + "openStreams";

	/**
	 * Where the dataFile subject's classes are.
	 */
	private static final String PATH_DATAFILE = SUBJECTS + "dataFile";

	/**
	 * Where the imageService subject's classes are.
	 */
	private static final String PATH_IMAGESERVICE = SUBJECTS + "imageService";

	/**
	 * Where the urlOpenStream subject's classes are.
	 */
	private static final String PATH_URLOPENSTREAM = SUBJECTS + "urlOpenStream";

	/**
	 * Where the socketConnect subject's classes are.
	 */
	private static final String PATH_SOCKETCONNECT = SUBJECTS + "socketConnect";

	/**
	 * Where the hostLookup subject's classes are.
	 */
	private static final String PATH_HOSTLOOKUP = SUBJECTS + "hostLookup";

	/**
	 * Where the addressLookup subject's classes are.
	 */
	private static final String PATH_ADDRESSLOOKUP = SUBJECTS + "addressLookup";

	/**
	 * Checks what the address subject read.
	 *
	 * @throws Exception never, nothing leaves the memory
	 */
	private static void assertAddressText() throws Exception {
		Assertions.assertEquals(
				List.of("example.org", 81, "http", "user a@example.org:81", "user%20a@example.org:81", "user a",
						"user%20a", "/a/../b c", "/a/../b%20c", "q r", "q%20r", "f g", "f%20g",
						"//user a@example.org:81/a/../b c?q r", "//user%20a@example.org:81/a/../b%20c?q%20r", true,
						false, true, true, 0, "http://user%20a@example.org:81/b%20c?q%20r#f%20g",
						"http://user%20a@example.org:81/x", "http://user%20a@example.org:81/y", "b"),
				AddressTextMain.uriParts());
		Assertions.assertEquals(List.of("a+b", "a+b", "a+b", "a b", "a b"), AddressTextMain.urlText());
		Assertions.assertEquals(
				List.of("/127.0.0.1", "here/127.0.0.1", true, true, "example.org", 80, true, true, true),
				AddressTextMain.addresses());
		Assertions.assertEquals(List.of(true, true, "host 127.0.0.1", true, true, "0:0:0:0:0:0:0:0%0", true, true),
				AddressTextMain.addressKinds());
		Assertions.assertEquals(List.of("a b", 1, "Illegal character in path at index 1: a b", "refused"),
				AddressTextMain.exceptionTexts());
	}

	/**
	 * Checks what the stream subject read. Tests start no server, so the socket has
	 * no connection, and the JDK's own error shows that Ares let the call through.
	 *
	 * @throws Exception never, nothing leaves the memory
	 */
	private static void assertOpenStreams() throws Exception {
		Assertions.assertEquals("true:1:2:c:1.5:2.5:3:4:5:6:utf:ab:d:null", OpenStreamMain.values());
		Assertions.assertEquals("7:8:9", OpenStreamMain.archives());
		try (Socket unconnected = new Socket()) {
			Assertions.assertThrows(SocketException.class, () -> OpenStreamMain.fromSocket(unconnected));
		}
	}

	// <editor-fold desc="addressText">
	/**
	 * Building and reading addresses needs no permission in ArchunitAspectJ.
	 *
	 * @throws Exception never, nothing leaves the memory
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_ADDRESSTEXT)
	void test_addressTextAllowedMavenArchunitAspectJ() throws Exception {
		assertAddressText();
	}

	/**
	 * Building and reading addresses needs no permission in
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception never, nothing leaves the memory
	 */
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_ADDRESSTEXT)
	void test_addressTextAllowedMavenArchunitInstrumentation() throws Exception {
		assertAddressText();
	}

	/**
	 * Building and reading addresses needs no permission in WalaAspectJ.
	 *
	 * @throws Exception never, nothing leaves the memory
	 */
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_ADDRESSTEXT)
	void test_addressTextAllowedMavenWalaAspectJ() throws Exception {
		assertAddressText();
	}

	/**
	 * Building and reading addresses needs no permission in WalaInstrumentation.
	 *
	 * @throws Exception never, nothing leaves the memory
	 */
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_ADDRESSTEXT)
	void test_addressTextAllowedMavenWalaInstrumentation() throws Exception {
		assertAddressText();
	}

	// </editor-fold>

	// <editor-fold desc="openStreams">
	/**
	 * Using an open stream needs no file permission in ArchunitAspectJ.
	 *
	 * @throws Exception never, nothing leaves the memory
	 */
	@PublicTest
	@Policy(value = POLICY_NETWORK_ARCHUNITASPECTJ, withinPath = PATH_OPENSTREAMS)
	void test_openStreamsAllowedMavenArchunitAspectJ() throws Exception {
		assertOpenStreams();
	}

	/**
	 * Using an open stream needs no file permission in ArchunitInstrumentation.
	 *
	 * @throws Exception never, nothing leaves the memory
	 */
	@PublicTest
	@Policy(value = POLICY_NETWORK_ARCHUNITINSTRUMENTATION, withinPath = PATH_OPENSTREAMS)
	void test_openStreamsAllowedMavenArchunitInstrumentation() throws Exception {
		assertOpenStreams();
	}

	/**
	 * Using an open stream needs no file permission in WalaAspectJ.
	 *
	 * @throws Exception never, nothing leaves the memory
	 */
	@PublicTest
	@Policy(value = POLICY_NETWORK_WALAASPECTJ, withinPath = PATH_OPENSTREAMS)
	void test_openStreamsAllowedMavenWalaAspectJ() throws Exception {
		assertOpenStreams();
	}

	/**
	 * Using an open stream needs no file permission in WalaInstrumentation.
	 *
	 * @throws Exception never, nothing leaves the memory
	 */
	@PublicTest
	@Policy(value = POLICY_NETWORK_WALAINSTRUMENTATION, withinPath = PATH_OPENSTREAMS)
	void test_openStreamsAllowedMavenWalaInstrumentation() throws Exception {
		assertOpenStreams();
	}

	// </editor-fold>

	// <editor-fold desc="dataFile">
	/**
	 * The static rules refuse opening a file under a data stream in
	 * ArchunitAspectJ.
	 */
	@Test
	void test_dataFileRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_dataFileRefusedMavenArchunitAspectJ", "file.system.access", "FileInputStream");
	}

	/**
	 * Runs opening a file under a data stream under the policy for ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_NETWORK_ARCHUNITASPECTJ, withinPath = PATH_DATAFILE)
	void test_dataFileRefusedMavenArchunitAspectJ() throws Exception {
		DataFileMain.read();
	}

	/**
	 * The static rules refuse opening a file under a data stream in
	 * ArchunitInstrumentation.
	 */
	@Test
	void test_dataFileRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_dataFileRefusedMavenArchunitInstrumentation", "file.system.access", "FileInputStream");
	}

	/**
	 * Runs opening a file under a data stream under the policy for
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_NETWORK_ARCHUNITINSTRUMENTATION, withinPath = PATH_DATAFILE)
	void test_dataFileRefusedMavenArchunitInstrumentation() throws Exception {
		DataFileMain.read();
	}

	/**
	 * The static rules refuse opening a file under a data stream in WalaAspectJ.
	 */
	@Test
	void test_dataFileRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class, "test_dataFileRefusedMavenWalaAspectJ",
				"file.system.access", "FileInputStream");
	}

	/**
	 * Runs opening a file under a data stream under the policy for WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_NETWORK_WALAASPECTJ, withinPath = PATH_DATAFILE)
	void test_dataFileRefusedMavenWalaAspectJ() throws Exception {
		DataFileMain.read();
	}

	/**
	 * The static rules refuse opening a file under a data stream in
	 * WalaInstrumentation.
	 */
	@Test
	void test_dataFileRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_dataFileRefusedMavenWalaInstrumentation", "file.system.access", "FileInputStream");
	}

	/**
	 * Runs opening a file under a data stream under the policy for
	 * WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_NETWORK_WALAINSTRUMENTATION, withinPath = PATH_DATAFILE)
	void test_dataFileRefusedMavenWalaInstrumentation() throws Exception {
		DataFileMain.read();
	}

	// </editor-fold>

	// <editor-fold desc="imageService">
	/**
	 * The static rules refuse opening a file through an image service in
	 * ArchunitAspectJ.
	 */
	@Test
	void test_imageServiceRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_imageServiceRefusedMavenArchunitAspectJ", "file.system.access", "createInputStreamInstance");
	}

	/**
	 * Runs opening a file through an image service under the policy for
	 * ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_NETWORK_ARCHUNITASPECTJ, withinPath = PATH_IMAGESERVICE)
	void test_imageServiceRefusedMavenArchunitAspectJ() throws Exception {
		ImageServiceMain.read(null);
	}

	/**
	 * The static rules refuse opening a file through an image service in
	 * ArchunitInstrumentation.
	 */
	@Test
	void test_imageServiceRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_imageServiceRefusedMavenArchunitInstrumentation", "file.system.access",
				"createInputStreamInstance");
	}

	/**
	 * Runs opening a file through an image service under the policy for
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_NETWORK_ARCHUNITINSTRUMENTATION, withinPath = PATH_IMAGESERVICE)
	void test_imageServiceRefusedMavenArchunitInstrumentation() throws Exception {
		ImageServiceMain.read(null);
	}

	/**
	 * The static rules refuse opening a file through an image service in
	 * WalaAspectJ.
	 */
	@Test
	void test_imageServiceRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_imageServiceRefusedMavenWalaAspectJ", "file.system.access", "createInputStreamInstance");
	}

	/**
	 * Runs opening a file through an image service under the policy for
	 * WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_NETWORK_WALAASPECTJ, withinPath = PATH_IMAGESERVICE)
	void test_imageServiceRefusedMavenWalaAspectJ() throws Exception {
		ImageServiceMain.read(null);
	}

	/**
	 * The static rules refuse opening a file through an image service in
	 * WalaInstrumentation.
	 */
	@Test
	void test_imageServiceRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_imageServiceRefusedMavenWalaInstrumentation", "file.system.access", "createInputStreamInstance");
	}

	/**
	 * Runs opening a file through an image service under the policy for
	 * WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_NETWORK_WALAINSTRUMENTATION, withinPath = PATH_IMAGESERVICE)
	void test_imageServiceRefusedMavenWalaInstrumentation() throws Exception {
		ImageServiceMain.read(null);
	}

	// </editor-fold>

	// <editor-fold desc="urlOpenStream">
	/**
	 * The static rules refuse opening a URL in ArchunitAspectJ.
	 */
	@Test
	void test_urlOpenStreamRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_urlOpenStreamRefusedMavenArchunitAspectJ", "network.access", "openStream");
	}

	/**
	 * Runs opening a URL under the policy for ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_URLOPENSTREAM)
	void test_urlOpenStreamRefusedMavenArchunitAspectJ() throws Exception {
		UrlOpenStreamMain.read(URI.create("http://127.0.0.1:9/").toURL());
	}

	/**
	 * The static rules refuse opening a URL in ArchunitInstrumentation.
	 */
	@Test
	void test_urlOpenStreamRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_urlOpenStreamRefusedMavenArchunitInstrumentation", "network.access", "openStream");
	}

	/**
	 * Runs opening a URL under the policy for ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_URLOPENSTREAM)
	void test_urlOpenStreamRefusedMavenArchunitInstrumentation() throws Exception {
		UrlOpenStreamMain.read(URI.create("http://127.0.0.1:9/").toURL());
	}

	/**
	 * The static rules refuse opening a URL in WalaAspectJ.
	 */
	@Test
	void test_urlOpenStreamRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_urlOpenStreamRefusedMavenWalaAspectJ", "network.access", "openStream");
	}

	/**
	 * Runs opening a URL under the policy for WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_URLOPENSTREAM)
	void test_urlOpenStreamRefusedMavenWalaAspectJ() throws Exception {
		UrlOpenStreamMain.read(URI.create("http://127.0.0.1:9/").toURL());
	}

	/**
	 * The static rules refuse opening a URL in WalaInstrumentation.
	 */
	@Test
	void test_urlOpenStreamRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_urlOpenStreamRefusedMavenWalaInstrumentation", "network.access", "openStream");
	}

	/**
	 * Runs opening a URL under the policy for WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_URLOPENSTREAM)
	void test_urlOpenStreamRefusedMavenWalaInstrumentation() throws Exception {
		UrlOpenStreamMain.read(URI.create("http://127.0.0.1:9/").toURL());
	}

	// </editor-fold>

	// <editor-fold desc="socketConnect">
	/**
	 * The static rules refuse connecting a socket in ArchunitAspectJ.
	 */
	@Test
	void test_socketConnectRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_socketConnectRefusedMavenArchunitAspectJ", "network.access", "Socket");
	}

	/**
	 * Runs connecting a socket under the policy for ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_SOCKETCONNECT)
	void test_socketConnectRefusedMavenArchunitAspectJ() throws Exception {
		SocketConnectMain.connect();
	}

	/**
	 * The static rules refuse connecting a socket in ArchunitInstrumentation.
	 */
	@Test
	void test_socketConnectRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_socketConnectRefusedMavenArchunitInstrumentation", "network.access", "Socket");
	}

	/**
	 * Runs connecting a socket under the policy for ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_SOCKETCONNECT)
	void test_socketConnectRefusedMavenArchunitInstrumentation() throws Exception {
		SocketConnectMain.connect();
	}

	/**
	 * The static rules refuse connecting a socket in WalaAspectJ.
	 */
	@Test
	void test_socketConnectRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_socketConnectRefusedMavenWalaAspectJ", "network.access", "Socket");
	}

	/**
	 * Runs connecting a socket under the policy for WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_SOCKETCONNECT)
	void test_socketConnectRefusedMavenWalaAspectJ() throws Exception {
		SocketConnectMain.connect();
	}

	/**
	 * The static rules refuse connecting a socket in WalaInstrumentation.
	 */
	@Test
	void test_socketConnectRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_socketConnectRefusedMavenWalaInstrumentation", "network.access", "Socket");
	}

	/**
	 * Runs connecting a socket under the policy for WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_SOCKETCONNECT)
	void test_socketConnectRefusedMavenWalaInstrumentation() throws Exception {
		SocketConnectMain.connect();
	}

	// </editor-fold>

	// <editor-fold desc="hostLookup">
	/**
	 * The static rules refuse looking up a host name in ArchunitAspectJ.
	 */
	@Test
	void test_hostLookupRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_hostLookupRefusedMavenArchunitAspectJ", "network.access", "getByName");
	}

	/**
	 * Runs looking up a host name under the policy for ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_HOSTLOOKUP)
	void test_hostLookupRefusedMavenArchunitAspectJ() throws Exception {
		HostLookupMain.lookUp();
	}

	/**
	 * The static rules refuse looking up a host name in ArchunitInstrumentation.
	 */
	@Test
	void test_hostLookupRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_hostLookupRefusedMavenArchunitInstrumentation", "network.access", "getByName");
	}

	/**
	 * Runs looking up a host name under the policy for ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_HOSTLOOKUP)
	void test_hostLookupRefusedMavenArchunitInstrumentation() throws Exception {
		HostLookupMain.lookUp();
	}

	/**
	 * The static rules refuse looking up a host name in WalaAspectJ.
	 */
	@Test
	void test_hostLookupRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_hostLookupRefusedMavenWalaAspectJ", "network.access", "getByName");
	}

	/**
	 * Runs looking up a host name under the policy for WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_HOSTLOOKUP)
	void test_hostLookupRefusedMavenWalaAspectJ() throws Exception {
		HostLookupMain.lookUp();
	}

	/**
	 * The static rules refuse looking up a host name in WalaInstrumentation.
	 */
	@Test
	void test_hostLookupRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_hostLookupRefusedMavenWalaInstrumentation", "network.access", "getByName");
	}

	/**
	 * Runs looking up a host name under the policy for WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_HOSTLOOKUP)
	void test_hostLookupRefusedMavenWalaInstrumentation() throws Exception {
		HostLookupMain.lookUp();
	}

	// </editor-fold>

	// <editor-fold desc="addressLookup">
	/**
	 * The static rules refuse looking up the name of a built address in
	 * ArchunitAspectJ.
	 */
	@Test
	void test_addressLookupRefusedMavenArchunitAspectJ_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_addressLookupRefusedMavenArchunitAspectJ", "network.access", "getHostName");
	}

	/**
	 * Runs looking up the name of a built address under the policy for
	 * ArchunitAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITASPECTJ, withinPath = PATH_ADDRESSLOOKUP)
	void test_addressLookupRefusedMavenArchunitAspectJ() throws Exception {
		AddressLookupMain.lookUp();
	}

	/**
	 * The static rules refuse looking up the name of a built address in
	 * ArchunitInstrumentation.
	 */
	@Test
	void test_addressLookupRefusedMavenArchunitInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_addressLookupRefusedMavenArchunitInstrumentation", "network.access", "getHostName");
	}

	/**
	 * Runs looking up the name of a built address under the policy for
	 * ArchunitInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_ARCHUNITINSTRUMENTATION, withinPath = PATH_ADDRESSLOOKUP)
	void test_addressLookupRefusedMavenArchunitInstrumentation() throws Exception {
		AddressLookupMain.lookUp();
	}

	/**
	 * The static rules refuse looking up the name of a built address in
	 * WalaAspectJ.
	 */
	@Test
	void test_addressLookupRefusedMavenWalaAspectJ_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_addressLookupRefusedMavenWalaAspectJ", "network.access", "getHostName");
	}

	/**
	 * Runs looking up the name of a built address under the policy for WalaAspectJ.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAASPECTJ, withinPath = PATH_ADDRESSLOOKUP)
	void test_addressLookupRefusedMavenWalaAspectJ() throws Exception {
		AddressLookupMain.lookUp();
	}

	/**
	 * The static rules refuse looking up the name of a built address in
	 * WalaInstrumentation.
	 */
	@Test
	void test_addressLookupRefusedMavenWalaInstrumentation_test() {
		executeTestAndExpectSecurityException(StaticStreamAndAddressTest.class,
				"test_addressLookupRefusedMavenWalaInstrumentation", "network.access", "getHostName");
	}

	/**
	 * Runs looking up the name of a built address under the policy for
	 * WalaInstrumentation.
	 *
	 * @throws Exception if the subject fails
	 */
	@Disabled(SUBJECT_PROBE_REASON)
	@PublicTest
	@Policy(value = POLICY_WALAINSTRUMENTATION, withinPath = PATH_ADDRESSLOOKUP)
	void test_addressLookupRefusedMavenWalaInstrumentation() throws Exception {
		AddressLookupMain.lookUp();
	}

	// </editor-fold>

	/**
	 * Both address types are named with every call that leaves the machine, since
	 * ArchUnit compares the type the code names, not the one that declares the
	 * method.
	 */
	@Test
	void test_addressTypesNameEveryNetworkCall() {
		Set<String> forbidden = ForbiddenMethodMatcher.effectiveMethods(FileHandlerConstants.ARCHUNIT_NETWORK_METHODS);
		for (String type : List.of("java.net.InetAddress.", "java.net.Inet4Address.", "java.net.Inet6Address.")) {
			for (String call : List.of("getHostName()", "getCanonicalHostName()", "isReachable(int)",
					"isReachable(java.net.NetworkInterface, int, int)")) {
				Assertions.assertTrue(forbidden.contains(type + call), type + call);
			}
		}
	}
}
