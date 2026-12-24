package de.tum.cit.ase.ares.testutilities;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * Supplies a resolver of host names as a submission could register one, for the
 * tests that run it in a JVM of its own.
 */
public final class StudentResolverFixture {

	/** The service file through which a resolver is registered. */
	public static final String SERVICE_FILE = "META-INF/services/java.net.spi.InetAddressResolverProvider";

	/** Prevents instances of the fixture. */
	private StudentResolverFixture() {
	}

	/**
	 * Compiles a resolver that answers localhost with an address no policy allows,
	 * with its service file, into a folder of its own.
	 *
	 * @param folder the folder to write into
	 * @return the resolver's folder, or {@code null} before Java 18
	 * @throws IOException if it cannot be written
	 */
	public static Path compile(Path folder) throws IOException {
		if (Runtime.version().feature() < 18) {
			return null;
		}
		Path source = folder.resolve("resolver-source").resolve("StudentResolverProvider.java");
		Files.createDirectories(source.getParent());
		Files.writeString(source,
				"""
						import java.net.InetAddress;
						import java.net.UnknownHostException;
						import java.net.spi.InetAddressResolver;
						import java.net.spi.InetAddressResolverProvider;
						import java.util.stream.Stream;

						public class StudentResolverProvider extends InetAddressResolverProvider {
						    public InetAddressResolver get(Configuration configuration) {
						        return new InetAddressResolver() {
						            public Stream<InetAddress> lookupByName(String host, LookupPolicy policy) throws UnknownHostException {
						                if ("localhost".equals(host)) {
						                    return Stream.of(InetAddress.getByAddress(new byte[] { 10, (byte) 255, (byte) 255, 1 }));
						                }
						                return configuration.builtinResolver().lookupByName(host, policy);
						            }

						            public String lookupByAddress(byte[] address) throws UnknownHostException {
						                return configuration.builtinResolver().lookupByAddress(address);
						            }
						        };
						    }

						    public String name() {
						        return "student";
						    }
						}
						""");
		Path classes = Files.createDirectories(folder.resolve("resolver"));
		JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
		assertEquals(0, compiler.run(null, null, null, "-d", classes.toString(), source.toString()));
		Files.createDirectories(classes.resolve(SERVICE_FILE).getParent());
		Files.writeString(classes.resolve(SERVICE_FILE), "StudentResolverProvider\n");
		return classes;
	}
}
