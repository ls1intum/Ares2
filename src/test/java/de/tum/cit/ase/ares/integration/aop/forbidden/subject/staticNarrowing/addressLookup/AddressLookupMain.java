package de.tum.cit.ase.ares.integration.aop.forbidden.subject.staticNarrowing.addressLookup;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Supervised code that builds an address and looks up its host name.
 */
public final class AddressLookupMain {

	/**
	 * Hidden constructor of a utility class.
	 */
	private AddressLookupMain() {
		throw new UnsupportedOperationException("Utility class");
	}

	/**
	 * Looks up the name of an address, called on the type for IPv4 addresses.
	 *
	 * @return the host name
	 * @throws UnknownHostException never, the address has four bytes
	 */
	public static String lookUp() throws UnknownHostException {
		return ((Inet4Address) InetAddress.getByAddress(new byte[] { 127, 0, 0, 1 })).getHostName();
	}
}
