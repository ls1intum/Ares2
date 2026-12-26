package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import static de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationPipeSetUpTest.frame;
import static de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationPipeSetUpTest.jvm;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.DatagramSocket;
import java.net.MulticastSocket;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import example.resource.LibraryDatagramSocket;

/**
 * Checks which call stacks count as the JDK working for itself: taking an
 * attribute view it keeps, and binding the socket of its DNS client, and which
 * count as creating a datagram socket of an own class. The stacks are built by
 * hand, newest frame first, so these tests run on every system and need no
 * network.
 */
class JavaInstrumentationJdkOwnStepTest {

	/** The class that takes attribute views for the student code. */
	private static final String FILES = "java.nio.file.Files";

	/** The method that hands out an attribute view. */
	private static final String GET_VIEW = "getFileAttributeView";

	/** The student class at the bottom of every stack. */
	private static final StackWalker.StackFrame STUDENT = frame("example.student.Student", "work",
			JavaInstrumentationJdkOwnStepTest.class);

	/** Ares' own check, the newest frame of every stack. */
	private static final StackWalker.StackFrame ARES_CHECK = jvm(
			"de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceAbstractToolbox",
			"check");

	/**
	 * Reads a hand-made stack as the JDK taking an attribute view for itself.
	 *
	 * @param frames the stack below Ares' check, newest first
	 * @return what the toolbox says
	 */
	private static boolean isOwnView(StackWalker.StackFrame... frames) {
		return JavaInstrumentationAdviceAbstractToolbox
				.isJdkTakingAnAttributeView(Stream.concat(Stream.of(ARES_CHECK), Stream.of(frames)).iterator());
	}

	/**
	 * Reads a hand-made stack as the DNS client binding its socket.
	 *
	 * @param frames the stack below Ares' check, newest first
	 * @return what the toolbox says
	 */
	private static boolean isDnsBind(StackWalker.StackFrame... frames) {
		return JavaInstrumentationAdviceAbstractToolbox
				.isJdkDnsClientBinding(Stream.concat(Stream.of(ARES_CHECK), Stream.of(frames)).iterator());
	}

	/** Setting an attribute or reading the owner takes a view the JDK keeps. */
	@Test
	void aViewTheJdkKeepsIsItsOwn() {
		assertTrue(isOwnView(jvm(FILES, GET_VIEW), jvm(FILES, "setLastModifiedTime"), STUDENT));
		assertTrue(isOwnView(jvm("sun.nio.fs.UnixFileSystemProvider", GET_VIEW), jvm(FILES, GET_VIEW),
				jvm(FILES, "getOwner"), STUDENT));
		assertTrue(isOwnView(jvm("sun.nio.fs.WindowsFileSystemProvider", GET_VIEW),
				jvm("sun.nio.fs.AbstractFileSystemProvider", "readAttributes"), jvm(FILES, "readAttributes"), STUDENT));
	}

	/**
	 * A view the student code gets is not the JDK's own, also when a JDK method
	 * hands it on or an owned step lies further down.
	 */
	@Test
	void aViewTheStudentCodeGetsIsNotTheJdksOwn() {
		assertFalse(isOwnView(jvm("sun.nio.fs.UnixFileSystemProvider", GET_VIEW), jvm(FILES, GET_VIEW), STUDENT));
		assertFalse(isOwnView(jvm(FILES, GET_VIEW), jvm("java.util.stream.ReferencePipeline$3$1", "accept"), STUDENT));
		assertFalse(isOwnView(jvm(FILES, GET_VIEW), STUDENT, jvm(FILES, "getOwner")));
		assertFalse(isOwnView(jvm(FILES, GET_VIEW)));
	}

	/** A class outside the JDK that only takes a JDK name does not count. */
	@Test
	void aJdkNameOutsideTheJdkDoesNotCount() {
		assertFalse(isOwnView(jvm(FILES, GET_VIEW), frame(FILES, "getOwner", STUDENT.getDeclaringClass()), STUDENT));
		assertFalse(isDnsBind(jvm("sun.nio.ch.DatagramChannelImpl", "bind"),
				frame("com.sun.jndi.dns.DNSDatagramChannelFactory", "openRandom", STUDENT.getDeclaringClass())));
	}

	/** The DNS client binds a random port, through a channel or a socket. */
	@Test
	void theDnsClientBindsItsOwnSocket() {
		assertTrue(isDnsBind(jvm("sun.nio.ch.DatagramChannelImpl", "bind"),
				jvm("com.sun.jndi.dns.DNSDatagramChannelFactory", "openRandom"), STUDENT));
		assertTrue(isDnsBind(jvm("java.net.DatagramSocket", "<init>"), jvm("java.net.DatagramSocket", "<init>"),
				jvm("com.sun.jndi.dns.DNSDatagramSocketFactory", "openRandom"), STUDENT));
	}

	/** A bind the student code makes is not the DNS client's. */
	@Test
	void aBindOfTheStudentCodeIsNotTheDnsClients() {
		assertFalse(isDnsBind(jvm("sun.nio.ch.DatagramChannelImpl", "bind"), STUDENT,
				jvm("com.sun.jndi.dns.DNSDatagramChannelFactory", "openRandom")));
		assertFalse(isDnsBind(jvm("sun.nio.ch.DatagramChannelImpl", "bind"),
				jvm("com.sun.jndi.dns.DNSDatagramChannelFactory", "open"), STUDENT));
		assertFalse(isDnsBind(jvm("sun.nio.ch.DatagramChannelImpl", "bind")));
	}

	/**
	 * Reads a hand-made stack as the creation of a datagram socket of a class from
	 * outside the JDK.
	 *
	 * @param frames the stack below Ares' check, newest first
	 * @return the class the toolbox names, and the student method it names as the
	 *         creator, if any
	 */
	private static String socketClass(StackWalker.StackFrame... frames) {
		String[] found = JavaInstrumentationAdviceAbstractToolbox.datagramSocketSubclassBeingCreated(
				Stream.concat(Stream.of(ARES_CHECK), Stream.of(frames)).iterator(),
				className -> className.startsWith("example.student."));
		return found == null ? null : found[0] + (found[1] == null ? "" : " by " + found[1]);
	}

	/**
	 * A datagram socket class counts if the student code declares it or creates its
	 * object, and not if a library creates one of its own.
	 */
	@Test
	void onlyADatagramSocketClassOfTheStudentCodeCounts() {
		StackWalker.StackFrame jdk = frame("java.net.DatagramSocket", "<init>", DatagramSocket.class);
		StackWalker.StackFrame multicast = frame("java.net.MulticastSocket", "<init>", MulticastSocket.class);
		StackWalker.StackFrame own = frame("example.student.Own", "<init>", LibraryDatagramSocket.class);
		StackWalker.StackFrame library = frame("example.library.Socket", "<init>", LibraryDatagramSocket.class);
		StackWalker.StackFrame helper = frame("example.library.Helper", "open", ARES_CHECK.getClass());
		String byStudent = " by " + STUDENT.getClassName() + "." + STUDENT.getMethodName();
		assertEquals("example.student.Own" + byStudent, socketClass(jdk, multicast, own, STUDENT));
		assertEquals("example.student.Own", socketClass(jdk, own, helper, STUDENT));
		assertEquals("example.student.Own" + byStudent, socketClass(jdk, library, own, STUDENT));
		assertEquals("example.library.Socket" + byStudent, socketClass(jdk, library, STUDENT));
		assertNull(socketClass(jdk, library, helper, STUDENT));
		assertNull(socketClass(jdk, multicast, STUDENT));
		assertNull(socketClass(jdk, helper, own, STUDENT));
	}
}
