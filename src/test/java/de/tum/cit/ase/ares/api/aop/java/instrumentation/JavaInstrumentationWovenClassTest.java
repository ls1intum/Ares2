package de.tum.cit.ase.ares.api.aop.java.instrumentation;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.ase.ares.testutilities.FreshJvm;

/**
 * Checks that preparing a woven class for AspectJ does not keep a JDK class
 * from the transformers of instrumentation. The JVM offers a class to no
 * transformer if it loads during a transformation, so this needs a JVM that has
 * not loaded the class yet.
 */
class JavaInstrumentationWovenClassTest {

	/**
	 * The sockets a woven class names are watched when it loads after the
	 * activation.
	 *
	 * @param directory a folder for the output
	 * @throws Exception if the JVM cannot be started
	 */
	@Test
	void aJdkClassNamedByAWovenClassIsStillWatched(@TempDir Path directory) throws Exception {
		String output = FreshJvm.run(directory, true, JavaInstrumentationWovenClassTest.class.getName());
		assertTrue(output.contains("WATCHED serverSocket=true socket=true"), output);
	}

	/**
	 * Activates instrumentation, loads woven classes and prints whether the JDK
	 * classes they name are watched.
	 *
	 * @param arguments none
	 * @throws ClassNotFoundException if a class is missing
	 */
	public static void main(String[] arguments) throws ClassNotFoundException {
		JavaInstrumentationAgent.activate();
		String subject = "de.tum.cit.ase.ares.integration.aop.forbidden.subject.unwovenCalls.UnwovenCallsMain";
		ClassLoader loader = JavaInstrumentationWovenClassTest.class.getClassLoader();
		Class.forName(subject, false, loader);
		Class.forName(subject + "$OwnServerSocket", false, loader);
		System.out.println("WATCHED serverSocket=" + JavaInstrumentationAgent.wasTransformed(ServerSocket.class)
				+ " socket=" + JavaInstrumentationAgent.wasTransformed(Socket.class));
	}
}
