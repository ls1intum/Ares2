package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.hostLookup;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Supervised code that looks up a host name.
 */
public final class HostLookupMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private HostLookupMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Looks up the name of this machine.
	 *
	 * @return the address
	 * @throws UnknownHostException if there is none
	 */
	public static InetAddress lookUp() throws UnknownHostException {
		return InetAddress.getByName("localhost");
	}
}
