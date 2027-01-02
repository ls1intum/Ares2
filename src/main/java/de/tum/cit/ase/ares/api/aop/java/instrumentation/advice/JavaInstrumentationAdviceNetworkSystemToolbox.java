package de.tum.cit.ase.ares.api.aop.java.instrumentation.advice;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLDecoder;
import java.net.UnixDomainSocketAddress;
import java.net.UnknownHostException;
import java.nio.channels.AsynchronousServerSocketChannel;
import java.nio.channels.AsynchronousSocketChannel;
import java.nio.channels.DatagramChannel;
import java.nio.channels.NetworkChannel;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Utility class for Java instrumentation network system security advice.
 * <p>
 * Description: Provides static methods to enforce network system security
 * policies at runtime by checking network system interactions (connect, send,
 * receive) against allowed hosts and ports, call stack criteria, and variable
 * criteria. Uses reflection to interact with test case settings and
 * localisation utilities. Designed to prevent unauthorised network system
 * operations during Java application execution, especially in test and
 * instrumentation scenarios.
 * <p>
 * Design Rationale: Centralizes network system security checks for Java
 * instrumentation advice, ensuring consistent enforcement of security policies.
 * Uses static utility methods and a private constructor to prevent
 * instantiation. Reflection is used to decouple the toolbox from direct
 * dependencies on settings and localisation classes, supporting flexible and
 * dynamic test setups. Network targets are resolved to a canonical
 * host-and-port pair before comparison, which avoids the multi-level traversal
 * required for file-path or thread-class checks.
 *
 * @since 2.0.0
 * @author Kevin Fischer
 * @version 2.0.0
 */
public final class JavaInstrumentationAdviceNetworkSystemToolbox extends JavaInstrumentationAdviceAbstractToolbox {

	// <editor-fold desc="Constants">

	/**
	 * Map of methods with attribute index exceptions for network system ignore
	 * logic.
	 * <p>
	 * Description: Specifies for certain methods which attribute index should be
	 * exempted from ignore rules during network system checks.
	 */
	@Nonnull
	private static final Map<String, IgnoreValues> NETWORK_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT = Map.ofEntries();

	/**
	 * Map of methods with parameter index exceptions for network system ignore
	 * logic.
	 * <p>
	 * Description: Specifies for certain methods which parameter index should be
	 * exempted from ignore rules during network system checks.
	 */
	@Nonnull
	private static final Map<String, IgnoreValues> NETWORK_SYSTEM_IGNORE_PARAMETERS_EXCEPT = Map.ofEntries();

	/**
	 * The last permitted address each unconnected datagram socket or channel has
	 * sent to, from which it may expect an answer. The key is held weakly. Only
	 * sockets of the JDK's own classes are kept: they compare by identity, while a
	 * student's class could run code of its own here.
	 */
	@Nonnull
	private static final Map<Object, NetworkTarget> ANSWERING_DATAGRAM_PEERS = Collections
			.synchronizedMap(new WeakHashMap<>());

	/** The classes of the JDK whose methods look up addresses and host names. */
	@Nonnull
	private static final Set<String> ADDRESS_TYPES = Set.of("java.net.InetAddress", "java.net.Inet4Address",
			"java.net.Inet6Address");

	/** The methods of an address that ask a name service or the host itself. */
	@Nonnull
	private static final Set<String> ADDRESS_LOOKUPS = Set.of("getByName", "getAllByName", "getLocalHost",
			"getHostName", "getCanonicalHostName", "isReachable");

	/**
	 * The datagram channel class whose connect empties its receive queue through
	 * its own receive method.
	 */
	@Nonnull
	private static final String DATAGRAM_CHANNEL_IMPL = "sun.nio.ch.DatagramChannelImpl";

	/**
	 * The parameter list of the private receive method that a datagram channel's
	 * connect calls to throw away datagrams that arrived before it connected.
	 */
	@Nonnull
	private static final String CONNECT_FLUSH_RECEIVE_SIGNATURE = "(java.nio.ByteBuffer,boolean)";

	/**
	 * The first Java release in which code can replace the resolver that turns host
	 * names into addresses; before it only the JDK's own exists.
	 */
	private static final int FIRST_RELEASE_WITH_RESOLVER_SERVICE = 18;

	// </editor-fold>

	// <editor-fold desc="Constructor">

	/**
	 * Private constructor to prevent instantiation of this utility class.
	 * <p>
	 * Description: Throws a SecurityException if instantiation is attempted,
	 * enforcing the utility class pattern.
	 *
	 * @since 2.0.0
	 * @author Kevin Fischer
	 */
	private JavaInstrumentationAdviceNetworkSystemToolbox() {
		throw new SecurityException(localize("security.instrumentation.utility.initialization",
				"JavaInstrumentationAdviceNetworkSystemToolbox"));
	}

	// </editor-fold>

	// <editor-fold desc="Network system methods">

	// <editor-fold desc="Variable criteria methods">

	// <editor-fold desc="Forbidden handling">

	/**
	 * Checks whether no rule of the policy allows a target. A policy can hold rules
	 * of version 1, given here, and of version 2, and one that allows the target is
	 * enough.
	 *
	 * @param target       the target; {@code null} is never forbidden
	 * @param allowedHosts the allowed hosts, parallel to the ports
	 * @param allowedPorts the allowed ports, {@code 0} for any
	 * @return {@code true} if no rule allows the target
	 * @throws SecurityException if only a skipped host-name rule could allow it
	 */
	private static boolean checkIfNetworkIsForbidden(@Nullable NetworkTarget target, @Nullable String[] allowedHosts,
			@Nullable int[] allowedPorts) {
		if (target == null) {
			return false;
		}
		return isForbiddenByBoth(target, refusalByVersionTwo(target), allowedHosts, allowedPorts);
	}

	/**
	 * Checks whether the rules of version 1 forbid a target the rules of version 2
	 * did not allow.
	 *
	 * @param target       the target
	 * @param refusal      what the version 2 rules said, as
	 *                     {@link #refusalByVersionTwo} returns it
	 * @param allowedHosts the hosts version 1 allows, parallel to the ports
	 * @param allowedPorts the ports version 1 allows, {@code 0} for any
	 * @return {@code true} if no rule allows the target
	 * @throws SecurityException if a rule that names a host was skipped
	 */
	private static boolean isForbiddenByBoth(@Nonnull NetworkTarget target, @Nullable String refusal,
			@Nullable String[] allowedHosts, @Nullable int[] allowedPorts) {
		if (refusal == null) {
			return false;
		}
		boolean isForbidden = isForbiddenByVersionOne(target, allowedHosts, allowedPorts);
		if (isForbidden && !refusal.isEmpty()) {
			throw new SecurityException(localize(refusal, target.toDisplayString()));
		}
		return isForbidden;
	}

	/**
	 * Asks the rules of policy version 2, which name computers to connect to and
	 * ports to wait on. It does not throw when a rule cannot be trusted, because a
	 * version 1 rule may still allow the target.
	 *
	 * @param target the target
	 * @return {@code null} if a rule allows it, an empty text if none does, else
	 *         the message key saying why a rule that names a host was skipped
	 */
	@Nullable
	private static String refusalByVersionTwo(@Nonnull NetworkTarget target) {
		if (!hasVersionTwoRules()) {
			return "";
		}
		if (target.ownEnd()) {
			return isOwnEndAllowed(target) ? null : "";
		}
		String[] hosts = getValueFromSettings("hostsAllowedToBeReached");
		int[] ports = getValueFromSettings("portsAllowedToBeReached");
		requireSameLength(hosts, ports);
		return refusalByComputers(target, hosts, ports);
	}

	/**
	 * Asks the entries of version 2 that name computers to connect to.
	 *
	 * @param target the target
	 * @param hosts  the hosts they name, or {@code null}
	 * @param ports  the port of each, {@code 0} for any
	 * @return as {@link #refusalByVersionTwo}
	 */
	@Nullable
	private static String refusalByComputers(@Nonnull NetworkTarget target, @Nullable String[] hosts,
			@Nullable int[] ports) {
		String refusal = "";
		for (int i = 0; hosts != null && i < hosts.length; i++) {
			if (!portMatches(target.port(), ports[i])) {
				continue;
			}
			String untrustedResolver = isHostName(hosts[i]) ? untrustedResolverReason() : null;
			if (untrustedResolver != null) {
				refusal = untrustedResolver;
			} else if (isReachableAs(target, hosts[i])) {
				return null;
			}
		}
		return refusal;
	}

	/**
	 * Tells whether the policy has a network rule of version 2. Without one nothing
	 * here applies, and only the version 1 rules decide.
	 *
	 * @return {@code true} if it names a computer to connect to or a port to wait
	 *         on
	 */
	private static boolean hasVersionTwoRules() {
		int[] reached = getValueFromSettings("portsAllowedToBeReached");
		int[] listened = getValueFromSettings("portsAllowedToBeListenedOn");
		return reached != null && reached.length > 0 || listened != null && listened.length > 0;
	}

	/**
	 * Refuses settings in which not every host or address has its port.
	 *
	 * @param names the hosts or addresses, or {@code null}
	 * @param ports their ports, or {@code null}
	 * @throws SecurityException if the numbers differ
	 */
	private static void requireSameLength(@Nullable String[] names, @Nullable int[] ports) {
		int nameCount = names == null ? 0 : names.length;
		int portCount = ports == null ? 0 : ports.length;
		if (nameCount != portCount) {
			throw new SecurityException(
					localize("security.advice.network.allowed.size", "connect", nameCount, portCount));
		}
	}

	/**
	 * Tells whether a rule for a computer covers a target. As in version 1, except
	 * that a name without a dot covers only itself: {@code com} must not allow
	 * every host ending in it. {@code localhost} keeps its subdomains, since names
	 * below it are reserved for this machine.
	 *
	 * @param target      the target
	 * @param allowedHost the host the policy names
	 * @return {@code true} if it is covered
	 */
	private static boolean isReachableAs(@Nonnull NetworkTarget target, @Nonnull String allowedHost) {
		String name = allowedHost.trim();
		int dot = name.indexOf('.');
		if (!isHostName(name) || "localhost".equalsIgnoreCase(name) || dot >= 0 && dot < name.length() - 1) {
			return targetMatches(target, allowedHost);
		}
		InetAddress address = target.address() == null ? writtenAddress(target.host()) : target.address();
		return address == null ? name.equalsIgnoreCase(target.host()) : isAmong(address, resolve(name));
	}

	/**
	 * Tells whether the code may use its own end. To wait on a port it needs an
	 * entry for exactly that port, and {@code 0} stands for one the system picks.
	 * To serve somebody it needs an entry for the port or for {@code 0}, and
	 * somebody from another machine has to be named for that port.
	 *
	 * @param ownEnd the own end
	 * @return {@code true} if a rule allows it
	 */
	private static boolean isOwnEndAllowed(@Nonnull NetworkTarget ownEnd) {
		boolean isPortListed = isListeningAllowedOn(ownEnd.port());
		InetAddress client = ownEnd.client();
		if (client == null) {
			return isPortListed;
		}
		if (client.isLoopbackAddress() || client.equals(ownEnd.address())) {
			return isPortListed || isListeningAllowedOn(0);
		}
		return isPortListed && isServedFromOutside(client, ownEnd.port());
	}

	/**
	 * Tells whether an entry names a port to wait on.
	 *
	 * @param port the port
	 * @return {@code true} if one does
	 */
	private static boolean isListeningAllowedOn(int port) {
		int[] ports = getValueFromSettings("portsAllowedToBeListenedOn");
		for (int i = 0; ports != null && i < ports.length; i++) {
			if (ports[i] == port) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Tells whether an entry for a port names the address of a client.
	 *
	 * @param client the address
	 * @param port   the port the client reached
	 * @return {@code true} if one does
	 */
	private static boolean isServedFromOutside(@Nonnull InetAddress client, int port) {
		String[] sources = getValueFromSettings("sourcesAllowedToBeServed");
		int[] ports = getValueFromSettings("portsAllowedToBeServedOn");
		requireSameLength(sources, ports);
		for (int i = 0; sources != null && i < sources.length; i++) {
			if (ports[i] == port && isWithin(client, sources[i])) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Tells whether an address is a given one or lies in a given range. Java turns
	 * an IPv4 address written as IPv6, such as {@code ::ffff:192.0.2.7}, into IPv4,
	 * so both are compared in that long form. A range written in IPv6 covers IPv4
	 * only if it starts with that form.
	 *
	 * @param address the address
	 * @param range   an address, or one followed by a slash and the number of
	 *                leading bits that count
	 * @return {@code true} if it does
	 */
	private static boolean isWithin(@Nonnull InetAddress address, @Nonnull String range) {
		int slash = range.indexOf('/');
		InetAddress base = writtenAddress(slash < 0 ? range : range.substring(0, slash));
		if (base == null || base.getAddress().length > address.getAddress().length) {
			return false;
		}
		int length = range.indexOf(':') < 0 ? 32 : 128;
		int bits = slash < 0 ? length : Integer.parseInt(range.substring(slash + 1));
		if (bits > length) {
			return false;
		}
		byte[] wanted = inLongForm(base);
		byte[] actual = inLongForm(address);
		for (int bit = 0; bit < 128 - length + bits; bit++) {
			if (((wanted[bit / 8] ^ actual[bit / 8]) >> 7 - bit % 8 & 1) != 0) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Returns the 16 bytes of an address, those of an IPv4 one as IPv6 writes it.
	 *
	 * @param address the address
	 * @return the bytes
	 */
	@Nonnull
	private static byte[] inLongForm(@Nonnull InetAddress address) {
		byte[] bytes = address.getAddress();
		if (bytes.length == 16) {
			return bytes;
		}
		byte[] mapped = new byte[16];
		mapped[10] = (byte) 0xff;
		mapped[11] = (byte) 0xff;
		System.arraycopy(bytes, 0, mapped, 12, bytes.length);
		return mapped;
	}

	/**
	 * Tells whether a call makes the code wait on a port: it binds or creates a
	 * server socket, or binds a datagram socket. A bind is judged by its receiver,
	 * as a class inside the JDK or an interface may declare the method.
	 *
	 * @param declaringTypeName the class of the called method
	 * @param methodName        the called method
	 * @param instance          the receiver, or {@code null}
	 * @return {@code true} for such a call
	 */
	private static boolean isListening(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object instance) {
		if ("bind".equals(methodName)) {
			return instance instanceof ServerSocket || instance instanceof ServerSocketChannel
					|| instance instanceof AsynchronousServerSocketChannel || instance instanceof DatagramSocket
					|| instance instanceof DatagramChannel;
		}
		return isDatagramBinding(declaringTypeName, methodName, instance) || isServerSocketType(declaringTypeName)
				&& ("<init>".equals(methodName) || "createServerSocket".equals(methodName));
	}

	/**
	 * Tells whether the version 2 rules let a datagram socket receive because of
	 * its own port or its peer. An entry for a port the system picks covers any
	 * port of a socket without a peer, as such a port cannot be told apart. An
	 * address left in the packet does not count.
	 *
	 * @param action   the action of the call
	 * @param instance the receiver, or {@code null}
	 * @return {@code true} if they allow it
	 */
	private static boolean isDatagramReceiveAllowed(@Nonnull String action, @Nullable Object instance) {
		if (!"receive".equals(action) || !isDatagramEnd(instance) || !hasVersionTwoRules()) {
			return false;
		}
		NetworkTarget peer = variableToTarget(instance);
		if (peer == null ? isListeningAllowedOn(0) : refusalByVersionTwo(peer) == null) {
			return true;
		}
		return ownLocalEndpoint(instance) instanceof InetSocketAddress own && isListeningAllowedOn(own.getPort());
	}

	/**
	 * Tells whether an object is a connection the code accepted.
	 *
	 * @param instance the receiver of a call, or {@code null}
	 * @return {@code true} for such a connection
	 */
	private static boolean isServedConnection(@Nullable Object instance) {
		return (instance instanceof Socket || instance instanceof SocketChannel
				|| instance instanceof AsynchronousSocketChannel) && isAcceptedConnection(instance);
	}

	/**
	 * Names the kind of a refused access, so that the feedback can point at the
	 * list of ports to wait on.
	 *
	 * @param ownEnd whether the refused target is the code's own end
	 * @return the kind
	 */
	@Nonnull
	private static String kindOf(boolean ownEnd) {
		return ownEnd ? "network.listener" : "network";
	}

	/**
	 * Says why using a connection was denied. For one the code accepted, either no
	 * rule lets it wait on the port, or no rule for that port names the client.
	 *
	 * @param instance    the connection, or {@code null}
	 * @param action      the action
	 * @param noAllowRule whether no rule allows the action at all
	 * @return the reason clause
	 */
	@Nonnull
	private static String connectionDenialReason(@Nullable Object instance, @Nonnull String action,
			boolean noAllowRule) {
		if (instance == null || !hasVersionTwoRules() || !isServedConnection(instance)) {
			return buildDenialReason("network", action, noAllowRule);
		}
		NetworkTarget ownEnd = ownEndOf(instance);
		return localize(ownEnd != null && !isListeningAllowedOn(ownEnd.port())
				? "security.advice.denial.reason.listener.not.allowed"
				: "security.advice.denial.reason.client.not.allowed");
	}

	/**
	 * Tells whether the policy names an address on a port.
	 *
	 * @param hosts the allowed hosts, or {@code null}
	 * @param ports the allowed ports, or {@code null}
	 * @param port  the port
	 * @return {@code true} if it does
	 */
	private static boolean isAnAddressAllowedOn(@Nullable String[] hosts, @Nullable int[] ports, int port) {
		for (int i = 0; hosts != null && ports != null && i < hosts.length; i++) {
			if (portMatches(port, ports[i]) && isAddressLiteral(hosts[i].trim())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Checks whether a target is outside every allowed host and port pair of policy
	 * version 1. A rule naming a host by name counts only while the JDK's own
	 * resolver turns names into addresses; otherwise it is skipped.
	 *
	 * @param target       the target
	 * @param allowedHosts the allowed hosts, parallel to the ports
	 * @param allowedPorts the allowed ports, {@code 0} for any
	 * @return {@code true} if no rule allows the target
	 * @throws SecurityException if only a skipped host-name rule could allow it
	 */
	private static boolean isForbiddenByVersionOne(@Nonnull NetworkTarget target, @Nullable String[] allowedHosts,
			@Nullable int[] allowedPorts) {
		if (allowedHosts == null || allowedHosts.length == 0 || allowedPorts == null || allowedPorts.length == 0) {
			return true;
		}
		String resolverRefusal = null;
		for (int i = 0; i < allowedHosts.length; i++) {
			if (!portMatches(target.port(), allowedPorts[i])) {
				continue;
			}
			String allowedHost = allowedHosts[i];
			String untrustedResolver = isHostName(allowedHost) ? untrustedResolverReason() : null;
			if (untrustedResolver != null) {
				resolverRefusal = untrustedResolver;
			} else if (targetMatches(target, allowedHost)) {
				return false;
			}
		}
		if (resolverRefusal != null) {
			throw new SecurityException(localize(resolverRefusal, target.toDisplayString()));
		}
		return true;
	}

	/**
	 * Says why a network target was denied. A host given as a name, apart from
	 * {@code localhost}, is not checked by its address, since the JDK looks the
	 * name up again when it connects. If the policy names an address on that port,
	 * the reason says that the host itself needs an entry.
	 *
	 * @param target       the denied target
	 * @param action       the action
	 * @param allowedHosts the allowed hosts
	 * @param allowedPorts the allowed ports
	 * @param noAllowRule  whether no rule allows the action at all
	 * @return the reason clause
	 */
	@Nonnull
	private static String targetDenialReason(@Nonnull NetworkTarget target, @Nonnull String action,
			@Nullable String[] allowedHosts, @Nullable int[] allowedPorts, boolean noAllowRule) {
		if (target.ownEnd() && hasVersionTwoRules()) {
			return localize("security.advice.denial.reason.listener.not.allowed");
		}
		if (!noAllowRule && target.address() == null && isHostName(target.host())
				&& (isAnAddressAllowedOn(allowedHosts, allowedPorts, target.port())
						|| isAnAddressAllowedOn(getValueFromSettings("hostsAllowedToBeReached"),
								getValueFromSettings("portsAllowedToBeReached"), target.port()))) {
			return localize("security.advice.denial.reason.host.name.not.allowed");
		}
		return buildDenialReason("network", action, noAllowRule);
	}

	/**
	 * Checks whether an allowed host is a host name, which only a resolver turns
	 * into addresses, rather than an address, the wildcard or nothing.
	 *
	 * @param allowedHost the allowed host from the policy
	 * @return {@code true} for a host name
	 */
	private static boolean isHostName(@Nullable String allowedHost) {
		return allowedHost != null && !allowedHost.isBlank() && !"*".equals(allowedHost)
				&& !isAddressLiteral(allowedHost.trim());
	}

	/**
	 * Returns why host names cannot be trusted, or {@code null} if the JDK's own
	 * resolver answers them. It compares the resolver the JVM uses with the JDK's
	 * by identity and calls nothing supervised code could have supplied.
	 *
	 * @return the message key of the reason, or {@code null} if trusted
	 */
	@Nullable
	private static String untrustedResolverReason() {
		if (Runtime.version().feature() < FIRST_RELEASE_WITH_RESOLVER_SERVICE) {
			return null;
		}
		Object installed;
		Object builtIn;
		try {
			installed = addressResolverField("resolver").get(null);
			builtIn = addressResolverField("BUILTIN_RESOLVER").get(null);
		} catch (ReflectiveOperationException | RuntimeException unreadable) {
			return "security.network.address.resolver.unreadable";
		}
		if (installed == null) {
			return "security.network.address.resolver.unselected";
		}
		return installed == builtIn ? null : "security.network.address.resolver.untrusted";
	}

	/**
	 * Returns a static field of {@code InetAddress} holding a resolver, made
	 * readable. That needs {@code java.net} opened to this class, which the Ares
	 * agent does itself.
	 *
	 * @param name the field's name
	 * @return the readable field
	 * @throws NoSuchFieldException if the JDK has no such field
	 */
	@Nonnull
	private static Field addressResolverField(@Nonnull String name) throws NoSuchFieldException {
		Field field = InetAddress.class.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}

	/**
	 * Checks whether a URL names something on this machine rather than a host:
	 * {@code jrt}, {@code file} without a host other than {@code localhost} or
	 * {@code ~}, as the JDK reads it, and {@code jar} when its archive is such a
	 * URL. Ares leaves a file to the file check; a remote file or archive stays a
	 * network target.
	 *
	 * @param scheme             the scheme, or {@code null}
	 * @param schemeSpecificPart the rest of the URL after the scheme
	 * @return {@code true} for such a local URL
	 */
	private static boolean isLocalUrl(@Nullable String scheme, @Nullable String schemeSpecificPart) {
		if ("jrt".equalsIgnoreCase(scheme)) {
			return true;
		}
		if ("file".equalsIgnoreCase(scheme)) {
			return hasLocalFileAuthority(schemeSpecificPart);
		}
		if (!"jar".equalsIgnoreCase(scheme) || schemeSpecificPart == null) {
			return false;
		}
		int colon = schemeSpecificPart.indexOf(':');
		return colon > 0 && isLocalUrl(schemeSpecificPart.substring(0, colon), schemeSpecificPart.substring(colon + 1));
	}

	/**
	 * Checks whether the rest of a {@code file} URL names no host, or one the JDK
	 * reads as this machine, and a path that is no share such as {@code //host/x}.
	 * Any other host makes the JDK reach out to it, on Windows as a network share,
	 * before a file check could see it.
	 *
	 * @param schemeSpecificPart the rest of the URL after {@code file:}, or
	 *                           {@code null}
	 * @return {@code true} without a remote host
	 */
	private static boolean hasLocalFileAuthority(@Nullable String schemeSpecificPart) {
		if (schemeSpecificPart == null) {
			return false;
		}
		if (!schemeSpecificPart.startsWith("//")) {
			return !isSharePath(schemeSpecificPart);
		}
		int end = schemeSpecificPart.indexOf('/', 2);
		String host = end < 0 ? schemeSpecificPart.substring(2) : schemeSpecificPart.substring(2, end);
		boolean localHost = host.isEmpty() || "localhost".equalsIgnoreCase(host) || "~".equals(host);
		return localHost && (end < 0 || !isSharePath(schemeSpecificPart.substring(end)));
	}

	/**
	 * Checks whether a path names a network share, {@code //host/x} or
	 * {@code \\host\x}, once its escapes such as {@code %2f} are decoded as the JDK
	 * decodes them before it opens the file, on Windows by contacting that host. A
	 * path whose escapes cannot be decoded counts as a share.
	 *
	 * @param path the path of a {@code file} URL, still encoded
	 * @return {@code true} for such a path
	 */
	private static boolean isSharePath(@Nonnull String path) {
		String decoded;
		try {
			decoded = URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8);
		} catch (IllegalArgumentException malformed) {
			return true;
		}
		return decoded.replace('\\', '/').startsWith("//");
	}

	/**
	 * Checks whether a class opens a socket that waits for incoming connections.
	 *
	 * @param declaringTypeName the class of the called method
	 * @return {@code true} for a server socket or server socket channel
	 */
	private static boolean isServerSocketType(@Nonnull String declaringTypeName) {
		return "java.net.ServerSocket".equals(declaringTypeName)
				|| "java.nio.channels.ServerSocketChannel".equals(declaringTypeName)
				|| "sun.nio.ch.ServerSocketChannelImpl".equals(declaringTypeName)
				|| "java.nio.channels.AsynchronousServerSocketChannel".equals(declaringTypeName)
				|| "sun.nio.ch.AsynchronousServerSocketChannelImpl".equals(declaringTypeName);
	}

	/**
	 * Refuses creating a datagram socket of a class from outside the JDK, as with
	 * AspectJ. Such a class can override what Ares would ask the socket, so Ares
	 * could not check what the socket does later.
	 *
	 * @param restrictedPackage          the package holding the student code
	 * @param allowedClasses             the exempt classes, or {@code null}
	 * @param networkSystemMethodToCheck the supervised method making the call
	 * @throws SecurityException for the constructor of such a class
	 */
	private static void refuseDatagramSocketSubclass(@Nonnull String restrictedPackage,
			@Nullable String[] allowedClasses, @Nonnull String networkSystemMethodToCheck) {
		String[] created = datagramSocketSubclassBeingCreated(restrictedPackage, allowedClasses);
		if (created != null) {
			throw new SecurityException(localize("security.advice.network.datagram.socket.subclass",
					created[1] == null ? networkSystemMethodToCheck : created[1], describeTypeName(created[0])));
		}
	}

	/**
	 * Tells whether a call binds a datagram socket of a class from outside the JDK.
	 * The address given to the call is all there is to check: a socket that is not
	 * bound yet has no peer.
	 *
	 * @param declaringTypeName the class of the called method
	 * @param methodName        the called method
	 * @param instance          the receiver, or {@code null}
	 * @return {@code true} for such a call
	 */
	private static boolean isLibraryDatagramSocketBinding(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object instance) {
		return instance instanceof DatagramSocket && jdkModuleName(instance.getClass()) == null
				&& isDatagramBinding(declaringTypeName, methodName, instance);
	}

	/**
	 * Returns the local endpoint a server socket is about to listen on, where the
	 * call names no address: a constructor given a port, or a bind given
	 * {@code null}. Without an address the socket listens on every interface.
	 *
	 * @param declaringTypeName the class of the called method
	 * @param methodName        the called method
	 * @param parameters        the call arguments
	 * @param instance          the receiver, or {@code null}
	 * @return the endpoint, or {@code null} if the call names one itself or binds
	 *         nothing
	 */
	@Nullable
	private static NetworkTarget serverBindTarget(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object[] parameters, @Nullable Object instance) {
		boolean isDatagramBinding = isDatagramBinding(declaringTypeName, methodName, instance);
		if (!isServerSocketType(declaringTypeName) && !isDatagramBinding || parameters == null
				|| parameters.length == 0) {
			return null;
		}
		if ("bind".equals(methodName)) {
			return parameters[0] == null && !isDatagramBinding ? everyInterface(0) : null;
		}
		if (!"<init>".equals(methodName) || !(parameters[0] instanceof Integer port)) {
			return null;
		}
		for (Object parameter : parameters) {
			if (parameter instanceof InetAddress bindAddress) {
				return new NetworkTarget(bindAddress.getHostAddress(), port, bindAddress);
			}
		}
		return everyInterface(port);
	}

	/**
	 * Returns the endpoint of every interface at a port.
	 *
	 * @param port the port
	 * @return the endpoint
	 */
	@Nonnull
	private static NetworkTarget everyInterface(int port) {
		InetAddress wildcard = new InetSocketAddress(port).getAddress();
		return new NetworkTarget(wildcard.getHostAddress(), port, wildcard);
	}

	/**
	 * Checks whether a call binds a datagram socket or channel: a constructor of
	 * {@code DatagramSocket} or {@code MulticastSocket}, or a later {@code bind}.
	 * The port and address given to it are where the socket listens, never a peer.
	 *
	 * @param declaringTypeName the class of the called method
	 * @param methodName        the called method
	 * @param instance          the receiver, or {@code null}
	 * @return {@code true} for such a call
	 */
	private static boolean isDatagramBinding(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nullable Object instance) {
		if ("bind".equals(methodName)) {
			return instance instanceof DatagramSocket || instance instanceof DatagramChannel;
		}
		return "<init>".equals(methodName) && ("java.net.DatagramSocket".equals(declaringTypeName)
				|| "java.net.MulticastSocket".equals(declaringTypeName));
	}

	/**
	 * Checks whether a target is only the local side of a client socket on a port
	 * the system picks, as {@code new DatagramSocket()} binds. No one can be
	 * contacted through it, so it is not checked against the allowed peers. What
	 * binds a datagram socket or channel always names the local side.
	 *
	 * @param declaringTypeName the class of the called method
	 * @param methodName        the called method
	 * @param target            the target
	 * @param instance          the receiver, or {@code null}
	 * @return {@code true} for such a local binding
	 */
	private static boolean isEphemeralClientBind(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nonnull NetworkTarget target, @Nullable Object instance) {
		return target.port() == 0 && target.address() != null
				&& (isDatagramBinding(declaringTypeName, methodName, instance)
						|| !isServerSocketType(declaringTypeName) && target.address().isAnyLocalAddress());
	}

	/**
	 * Checks whether a target matches an allowed host. A target given as an
	 * address, also a written one, matches by that address, a target given only as
	 * a name by name, so a host name never stands in for an address it does not
	 * resolve to. The name {@code localhost} also matches the loopback address it
	 * resolves to first, but only where it surely names a computer, as a file can
	 * be called or addressed by {@code localhost} too.
	 *
	 * @param target      the target
	 * @param allowedHost the allowed host from the policy
	 * @return {@code true} if the target is covered by the allowed host
	 */
	private static boolean targetMatches(@Nonnull NetworkTarget target, @Nullable String allowedHost) {
		InetAddress address = target.address() == null ? writtenAddress(target.host()) : target.address();
		if ("*".equals(allowedHost) || address == null) {
			return hostMatches(target.host(), allowedHost)
					|| target.computer() && isLocalhostAt(target.host(), allowedHost);
		}
		return allowedHost != null && addressMatches(address, allowedHost.trim());
	}

	/**
	 * Checks whether a host is the name {@code localhost} and an allowed host is
	 * the loopback address that name stands for, which is the first one it resolves
	 * to, as a socket uses. The name counts only while the JDK's own resolver
	 * answers, as another one could give a different address when the code
	 * connects.
	 *
	 * @param host        the host the code names, or {@code null}
	 * @param allowedHost the allowed host from the policy, or {@code null}
	 * @return {@code true} if the allowed address covers the name
	 */
	private static boolean isLocalhostAt(@Nullable String host, @Nullable String allowedHost) {
		InetAddress allowed = allowedHost == null ? null : writtenAddress(allowedHost.trim());
		if (host == null || !"localhost".equals(host.toLowerCase(Locale.ROOT)) || allowed == null
				|| !allowed.isLoopbackAddress() || untrustedResolverReason() != null) {
			return false;
		}
		InetAddress[] used = resolve("localhost");
		return used.length > 0 && used[0].equals(allowed);
	}

	/**
	 * Returns the address a host is written as, such as {@code 127.0.0.1}, parsed
	 * without asking a resolver.
	 *
	 * @param host the host, or {@code null}
	 * @return the address, or {@code null} if the host is a name
	 */
	@Nullable
	private static InetAddress writtenAddress(@Nullable String host) {
		if (host == null || !isAddressLiteral(host)) {
			return null;
		}
		InetAddress[] parsed = resolve(host);
		return parsed.length == 0 ? null : parsed[0];
	}

	/**
	 * Checks whether an address is covered by an allowed host: equal to it as a
	 * literal, among its addresses in the Domain Name System (DNS), or carrying a
	 * name that matches the allowed host and itself resolves to the address. The
	 * last check stops a name set without DNS, as {@code getByAddress} allows.
	 *
	 * @param address     the address being contacted
	 * @param allowedHost the allowed host from the policy
	 * @return {@code true} if it is covered
	 */
	private static boolean addressMatches(@Nonnull InetAddress address, @Nonnull String allowedHost) {
		if (isAddressLiteral(allowedHost)) {
			return isAmong(address, resolve(allowedHost));
		}
		if (isAmong(address, resolve(allowedHost))) {
			return true;
		}
		String claimedName = claimedName(address);
		return claimedName != null && hostMatches(claimedName, allowedHost) && isAmong(address, resolve(claimedName));
	}

	/**
	 * Checks whether a host is written as an address in a form the JDK only parses
	 * and never hands to a resolver: four decimal parts without leading zeros, or
	 * hex digits, colons and dots with at least one colon, optionally in brackets.
	 *
	 * @param host the host
	 * @return {@code true} for such an address
	 */
	private static boolean isAddressLiteral(@Nonnull String host) {
		return isIpv4Literal(host) || isIpv6Literal(host);
	}

	/**
	 * Checks whether a host is four decimal parts from 0 to 255, each without a
	 * leading zero, which the JDK parses without ambiguity.
	 *
	 * @param host the host
	 * @return {@code true} for such an IPv4 address
	 */
	private static boolean isIpv4Literal(@Nonnull String host) {
		int parts = 0;
		int start = 0;
		for (int i = 0; i <= host.length(); i++) {
			if (i == host.length() || host.charAt(i) == '.') {
				if (!isOctet(host, start, i)) {
					return false;
				}
				parts++;
				start = i + 1;
			}
		}
		return parts == 4;
	}

	/**
	 * Checks whether part of a host is a decimal number from 0 to 255 without a
	 * leading zero.
	 *
	 * @param host  the host
	 * @param start the first index of the part
	 * @param end   the index after the part
	 * @return {@code true} for such a number
	 */
	private static boolean isOctet(@Nonnull String host, int start, int end) {
		int length = end - start;
		if (length < 1 || length > 3 || (length > 1 && host.charAt(start) == '0')) {
			return false;
		}
		int value = 0;
		for (int i = start; i < end; i++) {
			char c = host.charAt(i);
			if (c < '0' || c > '9') {
				return false;
			}
			value = value * 10 + c - '0';
		}
		return value <= 255;
	}

	/**
	 * Checks whether a host holds only ASCII hex digits, colons and dots and at
	 * least one colon, optionally in brackets, and does not start with a dot. The
	 * JDK parses such a host as an IPv6 address or refuses it, and never asks a
	 * resolver.
	 *
	 * @param host the host
	 * @return {@code true} for such a host
	 */
	private static boolean isIpv6Literal(@Nonnull String host) {
		int start = 0;
		int end = host.length();
		if (end > 2 && host.charAt(0) == '[' && host.charAt(end - 1) == ']') {
			start = 1;
			end--;
		}
		boolean colon = false;
		for (int i = start; i < end; i++) {
			char c = host.charAt(i);
			colon |= c == ':';
			if (c != ':' && c != '.' && !isAsciiHexDigit(c)) {
				return false;
			}
		}
		return colon && host.charAt(start) != '.';
	}

	/**
	 * Checks whether a host is an IPv6 address with a scope, such as
	 * {@code fe80::1%1}. The JDK takes the scope from this computer and never asks
	 * a resolver.
	 *
	 * @param host the host
	 * @return {@code true} for such a host
	 */
	private static boolean isScopedIpv6Literal(@Nonnull String host) {
		String bare = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
		int scope = bare.indexOf('%');
		return scope > 0 && isIpv6Literal(bare.substring(0, scope));
	}

	/**
	 * Checks whether a character is an ASCII hex digit, in either case.
	 *
	 * @param c the character
	 * @return {@code true} for 0 to 9, a to f and A to F
	 */
	private static boolean isAsciiHexDigit(char c) {
		return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
	}

	/**
	 * Returns the addresses a host resolves to, none if it does not resolve.
	 *
	 * @param host the host
	 * @return its addresses
	 */
	@Nonnull
	private static InetAddress[] resolve(@Nonnull String host) {
		try {
			return InetAddress.getAllByName(host);
		} catch (UnknownHostException | SecurityException unresolved) {
			return new InetAddress[0];
		}
	}

	/**
	 * Checks whether an address is one of the given addresses.
	 *
	 * @param address    the address
	 * @param candidates the addresses to look in
	 * @return {@code true} if it is among them
	 */
	private static boolean isAmong(@Nonnull InetAddress address, @Nonnull InetAddress[] candidates) {
		for (InetAddress candidate : candidates) {
			if (candidate.equals(address)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Returns the name an address carries, read without a reverse lookup, or
	 * {@code null} if it carries none.
	 *
	 * @param address the address
	 * @return the name, or {@code null}
	 */
	@Nullable
	private static String claimedName(@Nonnull InetAddress address) {
		String text = address.toString();
		int slash = text.indexOf('/');
		return slash > 0 ? text.substring(0, slash) : null;
	}

	/**
	 * Checks whether an actual hostname matches an allowed hostname pattern.
	 * <p>
	 * Description: Returns {@code false} if either value is null or blank. Accepts
	 * the wildcard {@code "*"} as an unconditional match for any host. Otherwise
	 * performs a case-insensitive comparison after trimming, and also accepts
	 * suffix matches of the form {@code actualHost.endsWith("." + allowedHost)} to
	 * support subdomain policies.
	 *
	 * @param actualHost  the hostname resolved from the intercepted call; may be
	 *                    null
	 * @param allowedHost the hostname pattern from the security policy; may be null
	 * @return {@code true} if the actual host is covered by the allowed pattern
	 * @since 2.0.0
	 * @author Kevin Fischer
	 */
	private static boolean hostMatches(@Nullable String actualHost, @Nullable String allowedHost) {
		if (allowedHost == null || allowedHost.isBlank()) {
			return false;
		}
		if ("*".equals(allowedHost)) {
			return true;
		}
		if (actualHost == null || actualHost.isBlank()) {
			return false;
		}
		String normalizedActual = actualHost.trim().toLowerCase(Locale.ROOT);
		String normalizedAllowed = allowedHost.trim().toLowerCase(Locale.ROOT);
		if (normalizedActual.equals(normalizedAllowed)) {
			return true;
		}
		// Subdomain suffix match (e.g. allowed "example.com" matches
		// "api.example.com").
		// Restricted to allowed hosts that contain a letter so a numeric IP fragment
		// like
		// "1.1" cannot match "10.1.1". An explicit loop avoids synthesising a lambda
		// class
		// that may be absent from the bootstrap-injected agent jar.
		boolean allowedHasLetter = false;
		for (int i = 0; i < normalizedAllowed.length(); i++) {
			if (Character.isLetter(normalizedAllowed.charAt(i))) {
				allowedHasLetter = true;
				break;
			}
		}
		return allowedHasLetter && normalizedActual.endsWith("." + normalizedAllowed);
	}

	/**
	 * Checks whether an actual port number matches an allowed port.
	 * <p>
	 * Description: A value of {@code 0} for {@code allowedPort} acts as a wildcard
	 * that permits any port number. Otherwise performs an exact integer equality
	 * check.
	 *
	 * @param actualPort  the port resolved from the intercepted call
	 * @param allowedPort the port from the security policy; {@code 0} means any
	 *                    port is permitted
	 * @return {@code true} if the actual port is permitted by the policy
	 * @since 2.0.0
	 * @author Kevin Fischer
	 */
	private static boolean portMatches(int actualPort, int allowedPort) {
		if (allowedPort == 0) {
			return true;
		}
		return actualPort == allowedPort;
	}

	// </editor-fold>

	// <editor-fold desc="Conversion handling">

	/**
	 * Converts a value the advice sees into the host and port it names.
	 * <p>
	 * Description: Handles addresses, URIs, URLs, HTTP requests, connections,
	 * sockets, channels and strings. One from outside the JDK is rejected rather
	 * than asked, never left without a target. Some yield none, such as a value of
	 * an unrecognised type or an unconnected socket.
	 *
	 * @param value the value, or {@code null}
	 * @return the endpoint, or {@code null} if none
	 * @since 2.0.0
	 * @author Kevin Fischer
	 */
	@Nullable
	private static NetworkTarget variableToTarget(@Nullable Object value) {
		if (value == null) {
			return null;
		}
		if (value instanceof NetworkTarget target) {
			return target;
		}
		if (value instanceof InetSocketAddress inetSocketAddress) {
			requireTrustedRuntimeType(value);
			String host = inetSocketAddress.getHostString();
			if (host == null || host.isBlank()) {
				InetAddress address = inetSocketAddress.getAddress();
				host = address == null ? null : address.getHostAddress();
			}
			return new NetworkTarget(host, inetSocketAddress.getPort(), inetSocketAddress.getAddress(), true);
		}
		if (value instanceof UnixDomainSocketAddress unixDomainSocketAddress) {
			requireTrustedRuntimeType(value);
			return new NetworkTarget(unixDomainSocketAddress.getPath().toString(), -1);
		}
		if (value instanceof SocketAddress socketAddress) {
			requireTrustedRuntimeType(value);
			return socketAddressToTarget(socketAddress);
		}
		// HttpRequest is in the java.net.http module which may not be visible from
		// the bootstrap class-loader. Use reflection to avoid a hard dependency.
		try {
			Class<?> httpRequestClass = Class.forName("java.net.http.HttpRequest", false,
					ClassLoader.getPlatformClassLoader());
			if (httpRequestClass.isInstance(value)) {
				requireTrustedRuntimeType(value);
				Object uri = httpRequestClass.getMethod("uri").invoke(value);
				return variableToTarget(uri);
			}
		} catch (ClassNotFoundException ignored) {
			// java.net.http module not available — skip
		} catch (SecurityException denied) {
			throw denied;
		} catch (Exception ignored) {
			// reflection failure — skip
		}
		if (value instanceof URI uri) {
			if (isLocalUrl(uri.getScheme(), uri.getRawSchemeSpecificPart())) {
				return null;
			}
			return new NetworkTarget(uri.getHost(), effectivePort(uri.getPort(), uri.getScheme()), null,
					isWebAddress(uri.getScheme()));
		}
		if (value instanceof URL url) {
			if (isLocalUrl(url.getProtocol(), url.toExternalForm().substring(url.getProtocol().length() + 1))) {
				return null;
			}
			int defaultPort = url.getDefaultPort();
			int port = url.getPort() >= 0 ? url.getPort() : defaultPort;
			return new NetworkTarget(url.getHost(), port >= 0 ? port : -1, null, isWebAddress(url.getProtocol()));
		}
		if (value instanceof Proxy proxy) {
			requireTrustedRuntimeType(value);
			return variableToTarget(proxy.address());
		}
		if (value instanceof URLConnection urlConnection) {
			requireTrustedRuntimeType(value);
			return variableToTarget(urlOfConnection(urlConnection));
		}
		if (value instanceof DatagramPacket datagramPacket) {
			requireTrustedRuntimeType(value);
			InetAddress address = datagramPacket.getAddress();
			if (address != null && datagramPacket.getPort() > 0) {
				return new NetworkTarget(address.getHostAddress(), datagramPacket.getPort(), address);
			}
			return null;
		}
		if (value instanceof Socket socket) {
			requireTrustedRuntimeType(value);
			return extractSocketTarget(socket);
		}
		if (value instanceof DatagramSocket datagramSocket) {
			requireTrustedRuntimeType(value);
			return extractDatagramSocketTarget(datagramSocket);
		}
		if (value instanceof SocketChannel socketChannel) {
			requireTrustedRuntimeType(value);
			try {
				return isAcceptedConnection(value) ? ownEndOf(value)
						: variableToTarget(socketChannel.getRemoteAddress());
			} catch (Exception ignored) {
				return null;
			}
		}
		if (value instanceof AsynchronousSocketChannel socketChannel) {
			requireTrustedRuntimeType(value);
			try {
				return isAcceptedConnection(value) ? ownEndOf(value)
						: variableToTarget(socketChannel.getRemoteAddress());
			} catch (Exception ignored) {
				return null;
			}
		}
		if (value instanceof DatagramChannel datagramChannel) {
			requireTrustedRuntimeType(value);
			try {
				return variableToTarget(datagramChannel.getRemoteAddress());
			} catch (Exception ignored) {
				return null;
			}
		}
		if (value instanceof InetAddress inetAddress) {
			requireTrustedRuntimeType(value);
			return new NetworkTarget(inetAddress.getHostAddress(), -1, inetAddress);
		}
		if (value instanceof String str) {
			try {
				URI uri = new URI(str);
				if (uri.getHost() != null) {
					return variableToTarget(uri);
				}
			} catch (URISyntaxException ignored) {
				// no-op
			}
			return stringToHostPortTarget(str);
		}
		return null;
	}

	/**
	 * Resolves a socket address that is neither an internet nor a Unix domain
	 * address.
	 * <p>
	 * Description: Reads a host and a port out of the address's own text. An
	 * address that renders no endpoint still becomes a target, so the allow-list
	 * rejects it, unless it renders nothing at all, in which case it is a marker
	 * object rather than an address and yields none.
	 *
	 * @param socketAddress the address to resolve
	 * @return the endpoint it names, or {@code null} when it names none
	 * @since 2.1.5
	 */
	@Nullable
	private static NetworkTarget socketAddressToTarget(@Nonnull SocketAddress socketAddress) {
		String socketAddressAsString = socketAddress.toString();
		int delimiter = socketAddressAsString.lastIndexOf(':');
		if (delimiter > 0 && delimiter + 1 < socketAddressAsString.length()) {
			String host = socketAddressAsString.substring(0, delimiter).replace("/", "");
			try {
				int port = Integer.parseInt(socketAddressAsString.substring(delimiter + 1));
				return new NetworkTarget(host, port);
			} catch (NumberFormatException ignored) {
				return unparsedSocketAddressToTarget(socketAddress, socketAddressAsString);
			}
		}
		return unparsedSocketAddressToTarget(socketAddress, socketAddressAsString);
	}

	/**
	 * Decides what an address whose text is no {@code host:port} resolves to.
	 * <p>
	 * Description: A future address family still becomes a target, so the
	 * allow-list rejects it (I-110); returning none would skip the check. A marker
	 * object is different: it carries no endpoint, and {@link #carriesNoEndpoint}
	 * recognises it, so it yields none rather than a target no policy could name.
	 *
	 * @param socketAddress         the address to resolve
	 * @param socketAddressAsString its already computed text
	 * @return a rejectable target, or {@code null} for a marker object
	 * @since 2.1.5
	 */
	@Nullable
	private static NetworkTarget unparsedSocketAddressToTarget(@Nonnull SocketAddress socketAddress,
			@Nonnull String socketAddressAsString) {
		if (carriesNoEndpoint(socketAddress, socketAddressAsString)) {
			return null;
		}
		return new NetworkTarget(socketAddressAsString, -1);
	}

	/**
	 * Decides whether an address is a marker object rather than an endpoint.
	 * <p>
	 * Description: An address renders its endpoint; a marker object renders the
	 * default {@code Object} text, its class name and an identity hash.
	 * {@code java.net.DatagramSocket.NO_DELEGATE}, which every
	 * {@code MulticastSocket} constructor hands to this advice, is such a marker.
	 * Making it a target denies the type outright instead of checking it, because
	 * the hash differs per run and no policy can name it.
	 *
	 * @param socketAddress         the address to judge
	 * @param socketAddressAsString its already computed text
	 * @return {@code true} when the value names no endpoint
	 * @since 2.1.5
	 */
	private static boolean carriesNoEndpoint(@Nonnull SocketAddress socketAddress,
			@Nonnull String socketAddressAsString) {
		String defaultText = socketAddress.getClass().getName() + "@"
				+ Integer.toHexString(System.identityHashCode(socketAddress));
		return defaultText.equals(socketAddressAsString);
	}

	/**
	 * Reads the URL of a connection, or none while it cannot report one yet.
	 * <p>
	 * Description: An HTTPS connection fails to report its URL until it is set up.
	 * That failure yields no URL, and sending or receiving reads it again. An Ares
	 * denial is rethrown, since no URL would skip the receiver check.
	 *
	 * @param urlConnection the connection to read
	 * @return its URL, or {@code null} when it cannot be read yet
	 * @since 2.1.5
	 */
	@Nullable
	private static URL urlOfConnection(@Nonnull URLConnection urlConnection) {
		try {
			return urlConnection.getURL();
		} catch (SecurityException denied) {
			throw denied;
		} catch (RuntimeException ignored) {
			return null;
		}
	}

	@Nullable
	private static NetworkTarget stringToHostPortTarget(@Nonnull String str) {
		String candidate = str.trim();
		if (candidate.startsWith("[") && candidate.contains("]:")) {
			int delimiter = candidate.lastIndexOf("]:");
			String host = candidate.substring(1, delimiter);
			return portSuffixToTarget(host, candidate.substring(delimiter + 2));
		}
		if (candidate.indexOf(':') != candidate.lastIndexOf(':')) {
			return null;
		}
		int delimiter = candidate.lastIndexOf(':');
		if (delimiter > 0 && delimiter + 1 < candidate.length()) {
			return portSuffixToTarget(candidate.substring(0, delimiter), candidate.substring(delimiter + 1));
		}
		return null;
	}

	@Nullable
	private static NetworkTarget portSuffixToTarget(@Nonnull String host, @Nonnull String portSuffix) {
		try {
			// No range guard: an out-of-range port must still produce a target so the
			// allow-list can reject it (matching the AspectJ backend). Returning null here
			// would fail open by skipping the check entirely for that string. The any-port
			// wildcard (-1) is only honoured on the policy/allowed side, never minted as an
			// actual target here, so there is no wildcard collision to exploit.
			int port = Integer.parseInt(portSuffix);
			return new NetworkTarget(host, port);
		} catch (NumberFormatException ignored) {
			return null;
		}
	}

	/**
	 * Backwards-compatible alias retained for existing reflective tests.
	 *
	 * @param value the object to convert
	 * @return the resolved network target, or {@code null}
	 */
	// JavaInstrumentationAdviceNetworkSystemToolboxTest calls this through
	// getDeclaredMethod("toTarget", ..), so no compiler-visible caller exists and
	// PMD reports it
	// as unused. Removing it breaks that test.
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Nullable
	private static NetworkTarget toTarget(@Nullable Object value) {
		return variableToTarget(value);
	}

	/**
	 * Resolves a network target from a full intercepted parameter list.
	 * <p>
	 * Description: Supports APIs that split host and port across separate
	 * arguments, such as {@code new Socket(String, int)} and
	 * {@code new Socket(InetAddress, int)}. The first directly resolvable target
	 * wins.
	 *
	 * @param parameters the intercepted argument array
	 * @return the resolved target, or {@code null} if no target can be derived
	 */
	// Reflectively exercised by JavaInstrumentationAdviceNetworkSystemToolboxTest,
	// like
	// toTarget above, so PMD cannot see a caller.
	@SuppressWarnings("PMD.UnusedPrivateMethod")
	@Nullable
	private static NetworkTarget parametersToTarget(@Nonnull Object[] parameters) {
		return parametersToTarget(parameters, new BitSet(parameters.length));
	}

	/**
	 * Resolves a network target from a full intercepted parameter list and reports
	 * which indices were consumed during resolution.
	 * <p>
	 * Description: Performs pair-extraction over <em>all</em> adjacent
	 * {@code (host-like, int)} parameter pairs and marks every consumed index in
	 * {@code consumedIndices}. The first valid pair is returned as the resolved
	 * {@link NetworkTarget}; subsequent valid pairs are still marked consumed even
	 * though they do not become the resolved target. If no pair matches, the method
	 * falls through to the single-parameter scan and marks the index of the first
	 * directly resolvable parameter.
	 * <p>
	 * Design Rationale: Tracking consumed indices lets callers exclude these
	 * positions from the per-parameter walk performed by
	 * {@link #checkIfVariableCriteriaIsViolated(Object[], String[], int[], IgnoreValues)}.
	 * Without that exclusion a bare {@link InetAddress} that already participated
	 * in a successful pair extraction would be re-resolved by
	 * {@link #variableToTarget(Object)} as {@code (host, -1)} and falsely reported
	 * as a violation against any allowlist whose port is not {@code -1}.
	 * <p>
	 * Multi-pair signatures such as {@code Socket(String, int, InetAddress, int)}
	 * or {@code SocketFactory.createSocket(String, int, InetAddress, int)} place
	 * the remote endpoint first and the local-bind endpoint second.
	 * {@link de.tum.cit.ase.ares.api.policy.policySubComponents.NetworkPermission}
	 * models policy as a single {@code (host, port)} tuple per permission and has
	 * no concept of local-bind enforcement, so consuming the local-bind pair
	 * without separate policy evaluation is correct in the current model. If
	 * local-bind enforcement is ever added, this helper must be revisited.
	 *
	 * @param parameters      the intercepted argument array
	 * @param consumedIndices out-parameter; bits are set for every parameter index
	 *                        that participated in a successful pair or
	 *                        single-parameter resolution
	 * @return the resolved target, or {@code null} if no target can be derived
	 * @since 2.0.0
	 */
	@Nullable
	private static NetworkTarget parametersToTarget(@Nonnull Object[] parameters, @Nonnull BitSet consumedIndices) {
		NetworkTarget firstTarget = null;
		for (int i = 0; i + 1 < parameters.length; i++) {
			if (consumedIndices.get(i) || consumedIndices.get(i + 1)) {
				continue;
			}
			NetworkTarget pairTarget = hostAndPortToTarget(parameters[i], parameters[i + 1]);
			if (pairTarget != null) {
				consumedIndices.set(i);
				consumedIndices.set(i + 1);
				if (firstTarget == null) {
					firstTarget = pairTarget;
				}
			}
		}
		if (firstTarget != null) {
			return firstTarget;
		}
		for (int i = 0; i < parameters.length; i++) {
			NetworkTarget directTarget = variableToTarget(parameters[i]);
			if (directTarget != null) {
				consumedIndices.set(i);
				return directTarget;
			}
		}
		return null;
	}

	/**
	 * Tells whether a call is the constructor of {@code java.net.Socket} that gets
	 * the peer first and the socket's own end second. The other constructors lead
	 * there. The own end is no peer, so it needs no entry.
	 *
	 * @param declaringTypeName the class of the intercepted method
	 * @param methodName        its name
	 * @param parameters        the arguments
	 * @return {@code true} for that constructor
	 */
	private static boolean isSocketConstructorWithOwnEnd(@Nonnull String declaringTypeName, @Nonnull String methodName,
			@Nonnull Object[] parameters) {
		return "java.net.Socket".equals(declaringTypeName) && "<init>".equals(methodName) && parameters.length > 1
				&& parameters[0] instanceof SocketAddress && parameters[1] instanceof SocketAddress;
	}

	/**
	 * Checks whether an address starts like one of the web, so that its host is the
	 * computer to contact. The host of a {@code file:} address need not be.
	 *
	 * @param scheme the part before the first colon, or {@code null}
	 * @return {@code true} for such an address
	 */
	private static boolean isWebAddress(@Nullable String scheme) {
		return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme) || "ws".equalsIgnoreCase(scheme)
				|| "wss".equalsIgnoreCase(scheme);
	}

	/**
	 * Resolves a host-and-port argument pair to a network target.
	 *
	 * @param hostCandidate candidate host argument
	 * @param portCandidate candidate port argument
	 * @return the resolved target, or {@code null} if the pair is unsupported
	 */
	@Nullable
	private static NetworkTarget hostAndPortToTarget(@Nullable Object hostCandidate, @Nullable Object portCandidate) {
		Integer port = extractPort(portCandidate);
		if (port == null) {
			return null;
		}
		if (hostCandidate instanceof String host && !host.isBlank()) {
			return new NetworkTarget(host, port, null, true);
		}
		if (hostCandidate instanceof InetAddress inetAddress) {
			requireTrustedRuntimeType(hostCandidate);
			return new NetworkTarget(inetAddress.getHostAddress(), port, inetAddress);
		}
		return null;
	}

	/**
	 * Extracts a valid TCP/UDP port from an intercepted argument.
	 *
	 * @param value the candidate port value
	 * @return the port number, or {@code null} if the value is not a valid port
	 */
	@Nullable
	private static Integer extractPort(@Nullable Object value) {
		if (!(value instanceof Number number)) {
			return null;
		}
		requireTrustedRuntimeType(value);
		int port = number.intValue();
		if (port < 0 || port > 65_535) {
			return null;
		}
		return port;
	}

	/**
	 * The JDK methods that finish accepting a connection, by class. The last one
	 * exists on Windows only and gets the channel before it is connected.
	 */
	@Nonnull
	private static final Map<String, String> ACCEPTING_JDK_METHODS = Map.of("java.net.ServerSocket", "implAccept",
			"sun.nio.ch.ServerSocketChannelImpl", "finishAccept", "sun.nio.ch.UnixAsynchronousServerSocketChannelImpl",
			"finishAccept", "sun.nio.ch.WindowsAsynchronousServerSocketChannelImpl$AcceptTask", "<init>");

	/**
	 * The connections a server socket or channel accepted, held weakly. No other
	 * property tells them from connections the code opened itself.
	 */
	@Nonnull
	private static final Set<Object> ACCEPTED_CONNECTIONS = Collections
			.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

	/**
	 * The record every copy of this class uses, or {@code null} until it is found:
	 * the one of the copy on the boot class loader.
	 */
	@Nullable
	private static volatile Set<Object> sharedAcceptedConnections = null;

	/**
	 * Returns the accepted connections. The JDK's methods use the copy of this
	 * class on the boot class loader, other code may use another one, and both have
	 * to see the same record.
	 *
	 * @return the record
	 */
	@Nonnull
	@SuppressWarnings("unchecked")
	private static Set<Object> acceptedConnections() {
		Set<Object> shared = sharedAcceptedConnections;
		if (shared == null) {
			try {
				Field accepted = Class
						.forName(JavaInstrumentationAdviceNetworkSystemToolbox.class.getName(), true, null)
						.getDeclaredField("ACCEPTED_CONNECTIONS");
				accepted.setAccessible(true);
				shared = (Set<Object>) accepted.get(null);
				sharedAcceptedConnections = shared;
			} catch (ReflectiveOperationException noAgent) {
				return ACCEPTED_CONNECTIONS;
			}
		}
		return shared;
	}

	/**
	 * Remembers the connection a JDK method has just accepted. A call from any
	 * other method is ignored, and so is a JDK method that code outside the JDK
	 * called, as a server class of its own can. So code cannot pass off a
	 * connection it opened itself as an accepted one.
	 *
	 * @param arguments the arguments of the JDK method
	 * @param returned  what it returns, or {@code null}
	 */
	public static void recordAcceptedConnection(@Nonnull Object[] arguments, @Nullable Object returned) {
		if (!isOwnStepOfJdkMethod(frame -> false, JavaInstrumentationAdviceNetworkSystemToolbox::isFinishingAnAccept)
				|| !isOwnStepOfJdkMethod(JavaInstrumentationAdviceNetworkSystemToolbox::isFinishingAnAccept,
						frame -> jdkModuleName(frame.getDeclaringClass()) != null)) {
			return;
		}
		remember(returned);
		for (Object argument : arguments) {
			remember(argument);
		}
	}

	/**
	 * Tells whether a frame is the JDK finishing to accept a connection.
	 *
	 * @param frame a frame of a JDK class
	 * @return {@code true} for one of the accepting methods
	 */
	private static boolean isFinishingAnAccept(@Nonnull StackWalker.StackFrame frame) {
		return frame.getMethodName().equals(ACCEPTING_JDK_METHODS.get(frame.getClassName()));
	}

	/**
	 * Tells whether the JDK only builds the channel for a connection it accepted.
	 * Its constructor gets the address of the client, but the code connects to
	 * nobody. The entry for the own port was checked when the code started to
	 * listen.
	 *
	 * @param methodName the name of the intercepted method
	 * @return {@code true} if an accepting JDK method itself made the call
	 */
	private static boolean isChannelOfAnAcceptedConnection(@Nonnull String methodName) {
		return "<init>".equals(methodName) && isOwnStepOfJdkMethod(frame -> "<init>".equals(frame.getMethodName()),
				JavaInstrumentationAdviceNetworkSystemToolbox::isFinishingAnAccept);
	}

	/**
	 * Adds an object to the accepted connections if it is a connection of a JDK
	 * class.
	 *
	 * @param candidate the object, or {@code null}
	 */
	private static void remember(@Nullable Object candidate) {
		if ((candidate instanceof Socket || candidate instanceof SocketChannel
				|| candidate instanceof AsynchronousSocketChannel) && jdkModuleName(candidate.getClass()) != null) {
			acceptedConnections().add(recordedAs(candidate));
		}
	}

	/**
	 * Tells whether a server socket or channel accepted a connection.
	 *
	 * @param connection a socket or channel of a JDK class
	 * @return {@code false} for one the code opened itself
	 */
	private static boolean isAcceptedConnection(@Nonnull Object connection) {
		return acceptedConnections().contains(recordedAs(connection));
	}

	/**
	 * Returns what stands for a connection in the record of accepted ones: the
	 * channel, where a socket only gives another view of one, else the object
	 * itself.
	 *
	 * @param connection a socket or channel of a JDK class
	 * @return the object to remember
	 */
	@Nonnull
	private static Object recordedAs(@Nonnull Object connection) {
		return connection instanceof Socket socket && socket.getChannel() != null ? socket.getChannel() : connection;
	}

	/**
	 * Returns the own end of an accepted connection, the host and port the code
	 * listens on. The entry that allowed listening names it, while the other end
	 * has a port nobody can foresee.
	 *
	 * @param connection the accepted socket or channel
	 * @return the own end, or {@code null} once it is closed
	 */
	@Nullable
	private static NetworkTarget ownEndOf(@Nonnull Object connection) {
		NetworkTarget ownEnd = connection instanceof Socket socket && socket.isClosed() ? null
				: variableToTarget(ownLocalEndpoint(connection));
		return ownEnd == null ? null : ownEnd.asOwnEnd(clientOf(connection));
	}

	/**
	 * Returns the address of whoever connected. If it cannot be read, that is the
	 * address standing for every interface, which no rule for clients names by
	 * itself and which is not on this machine.
	 *
	 * @param connection the accepted socket or channel
	 * @return the address, never {@code null}
	 */
	@Nonnull
	private static InetAddress clientOf(@Nonnull Object connection) {
		SocketAddress peer = null;
		try {
			if (connection instanceof Socket socket) {
				peer = socket.getRemoteSocketAddress();
			} else if (connection instanceof SocketChannel channel) {
				peer = channel.getRemoteAddress();
			} else if (connection instanceof AsynchronousSocketChannel channel) {
				peer = channel.getRemoteAddress();
			}
		} catch (IOException closed) {
			peer = null;
		}
		return peer instanceof InetSocketAddress client && client.getAddress() != null ? client.getAddress()
				: new InetSocketAddress(0).getAddress();
	}

	/**
	 * Tells whether a call only moves bytes through a connected channel. Then the
	 * channel alone names the peer. An argument that looks like an address is a
	 * note the code gets back later.
	 *
	 * @param action   the action of the call
	 * @param instance the receiver, or {@code null}
	 * @return {@code true} for reading from or writing to such a channel
	 */
	private static boolean onlyMovesBytes(@Nonnull String action, @Nullable Object instance) {
		return !"connect".equals(action)
				&& (instance instanceof SocketChannel || instance instanceof AsynchronousSocketChannel);
	}

	/**
	 * Resolves a connected socket to a network target.
	 * <p>
	 * Description: Prefers the remote socket address because it preserves the
	 * target that is about to be contacted. Returns {@code null} for unresolved
	 * sockets so that constructor-time receiver objects do not become
	 * {@code <unknown>:0} false positives.
	 *
	 * @param socket the socket to inspect
	 * @return the resolved target, or {@code null} if the socket is not yet bound
	 *         to a remote endpoint
	 */
	@Nullable
	private static NetworkTarget extractSocketTarget(@Nonnull Socket socket) {
		if (isAcceptedConnection(socket)) {
			return ownEndOf(socket);
		}
		SocketAddress remoteSocketAddress = socket.getRemoteSocketAddress();
		if (remoteSocketAddress != null) {
			NetworkTarget remoteTarget = variableToTarget(remoteSocketAddress);
			if (remoteTarget != null) {
				return remoteTarget;
			}
		}
		InetAddress inetAddress = socket.getInetAddress();
		int port = socket.getPort();
		if (inetAddress == null || port <= 0) {
			return null;
		}
		return new NetworkTarget(inetAddress.getHostAddress(), port, inetAddress);
	}

	/**
	 * Resolves a connected datagram socket to a network target.
	 *
	 * @param datagramSocket the datagram socket to inspect
	 * @return the resolved target, or {@code null} if the socket is not connected
	 */
	@Nullable
	private static NetworkTarget extractDatagramSocketTarget(@Nonnull DatagramSocket datagramSocket) {
		SocketAddress remoteSocketAddress = datagramSocket.getRemoteSocketAddress();
		if (remoteSocketAddress != null) {
			NetworkTarget remoteTarget = variableToTarget(remoteSocketAddress);
			if (remoteTarget != null) {
				return remoteTarget;
			}
		}
		InetAddress inetAddress = datagramSocket.getInetAddress();
		int port = datagramSocket.getPort();
		if (inetAddress == null || port <= 0) {
			return null;
		}
		return new NetworkTarget(inetAddress.getHostAddress(), port, inetAddress);
	}

	/**
	 * Derives the effective port number for a URI.
	 * <p>
	 * Description: Returns {@code explicitPort} when it is non-negative. Otherwise
	 * falls back to the well-known default port for the scheme: {@code 80} for
	 * {@code http}, {@code 443} for {@code https} and {@code 21} for {@code ftp}.
	 * Returns {@code -1} when no default applies.
	 *
	 * @param explicitPort the port parsed directly from the URI; {@code -1} when
	 *                     absent
	 * @param scheme       the URI scheme string; may be null
	 * @return the resolved port, or {@code -1} if unknown
	 * @since 2.0.0
	 * @author Kevin Fischer
	 */
	private static int effectivePort(int explicitPort, @Nullable String scheme) {
		if (explicitPort >= 0) {
			return explicitPort;
		}
		if (scheme == null) {
			return -1;
		}
		return switch (scheme.toLowerCase(Locale.ROOT)) {
		case "http" -> 80;
		case "https" -> 443;
		case "ftp" -> 21;
		default -> -1;
		};
	}

	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Violation analysis">

	/**
	 * Analyses a variable to determine if it violates allowed network targets.
	 * <p>
	 * Description: Attempts to resolve the variable to a {@link NetworkTarget} via
	 * {@link #variableToTarget}. Returns {@code true} if the resolved target is
	 * forbidden according to the allowed hosts and ports whitelist.
	 *
	 * @param observedVariable the variable to analyse
	 * @param allowedHosts     whitelist of allowed hosts
	 * @param allowedPorts     whitelist of allowed ports
	 * @return true if a violation is found, false otherwise
	 * @since 2.0.0
	 * @author Kevin Fischer
	 */
	private static boolean analyseViolation(@Nullable Object observedVariable, @Nullable String[] allowedHosts,
			@Nullable int[] allowedPorts) {
		if (observedVariable == null || observedVariable instanceof byte[] || observedVariable instanceof Byte[]) {
			return false;
		}
		NetworkTarget target = variableToTarget(observedVariable);
		return target != null && checkIfNetworkIsForbidden(target, allowedHosts, allowedPorts);
	}

	/**
	 * Extracts the display string of the first violating network target from a
	 * variable.
	 * <p>
	 * Description: Resolves the variable to a {@link NetworkTarget} and returns its
	 * display string if the target is forbidden. Returns {@code null} if no
	 * violation is found.
	 *
	 * @param observedVariable the variable to inspect
	 * @param allowedHosts     the hosts that are allowed
	 * @param allowedPorts     the ports that are allowed
	 * @return the violating target as a display string, or null if none found
	 * @since 2.0.0
	 * @author Kevin Fischer
	 */
	@Nullable
	private static String extractViolationPath(@Nullable Object observedVariable, @Nullable String[] allowedHosts,
			@Nullable int[] allowedPorts) {
		if (observedVariable == null || observedVariable instanceof byte[] || observedVariable instanceof Byte[]) {
			return null;
		}
		NetworkTarget target = variableToTarget(observedVariable);
		if (target != null && checkIfNetworkIsForbidden(target, allowedHosts, allowedPorts)) {
			return target.toDisplayString();
		}
		return null;
	}

	/**
	 * Checks an array of observedVariables against the allowed network targets
	 * whitelist.
	 * <p>
	 * Description: Iterates through the filtered observedVariables (excluding those
	 * matching ignoreVariables). For each non-null variable, attempts to resolve it
	 * to a {@link NetworkTarget} and checks whether it is forbidden. The first
	 * violating target found is returned.
	 *
	 * @param observedVariables array of values to validate
	 * @param allowedHosts      whitelist of allowed hosts
	 * @param allowedPorts      whitelist of allowed ports
	 * @param ignoreVariables   criteria determining which observedVariables to skip
	 * @return the first violating target (as display string) or null if none
	 *         violate
	 * @since 2.0.0
	 * @author Kevin Fischer
	 */
	private static String checkIfVariableCriteriaIsViolated(@Nonnull Object[] observedVariables,
			@Nullable String[] allowedHosts, @Nullable int[] allowedPorts, @Nonnull IgnoreValues ignoreVariables) {
		for (@Nullable
		Object observedVariable : filterVariables(observedVariables, ignoreVariables)) {
			if (analyseViolation(observedVariable, allowedHosts, allowedPorts)) {
				return extractViolationPath(observedVariable, allowedHosts, allowedPorts);
			}
		}
		return null;
	}

	// </editor-fold>

	// </editor-fold>

	// <editor-fold desc="Action derivation">

	/**
	 * Lists the network actions one call has to be allowed to do. Most calls do
	 * one, the default of their pointcut. A web request connects, sends and
	 * receives, and so does reading a URL or its connection. Writing to a URL
	 * connection connects and sends. Each is checked on its own.
	 *
	 * @param defaultAction the action of the pointcut, such as {@code connect}
	 * @param methodName    the method called
	 * @param instance      the receiver, or {@code null}
	 * @return the actions, each with {@code false}
	 */
	private static List<Map.Entry<String, Boolean>> deriveActionChecks(@Nonnull String defaultAction,
			@Nonnull String methodName, @Nullable Object instance) {
		if (instance != null && ("send".equals(methodName) || "sendAsync".equals(methodName))) {
			try {
				Class<?> httpClientClass = Class.forName("java.net.http.HttpClient", false,
						ClassLoader.getPlatformClassLoader());
				if (httpClientClass.isInstance(instance)) {
					return List.of(Map.entry("connect", false), Map.entry("send", false), Map.entry("receive", false));
				}
			} catch (ClassNotFoundException ignored) {
				// java.net.http module is not available.
			}
		}
		if (instance instanceof URL && "openStream".equals(methodName)) {
			return List.of(Map.entry("connect", false), Map.entry("receive", false), Map.entry("send", false));
		}
		if (instance instanceof URLConnection && "getOutputStream".equals(methodName)) {
			return List.of(Map.entry("connect", false), Map.entry("send", false));
		}
		if (instance instanceof URLConnection && "getInputStream".equals(methodName)) {
			return List.of(Map.entry("connect", false), Map.entry("receive", false), Map.entry("send", false));
		}
		return Collections.singletonList(Map.entry(defaultAction, false));
	}

	// </editor-fold>

	// <editor-fold desc="Check methods">

	// <editor-fold desc="Datagram answers">

	/**
	 * Returns the address an unconnected datagram socket or channel is judged by
	 * when it receives, since any host may send to it: an address it has sent to
	 * and may receive from, else where it listens itself. The address in the packet
	 * handed over is overwritten by the call and says nothing.
	 *
	 * @param action     the action
	 * @param methodName the called method
	 * @param instance   the receiver, or {@code null}
	 * @return the address, or {@code null} for any other call
	 */
	@Nullable
	private static NetworkTarget unconnectedReceiveTarget(@Nonnull String action, @Nonnull String methodName,
			@Nullable Object instance) {
		if (!"receive".equals(action) || !"receive".equals(methodName) || !isDatagramEnd(instance)
				|| variableToTarget(instance) != null) {
			return null;
		}
		NetworkTarget peer = jdkModuleName(instance.getClass()) == null ? null
				: ANSWERING_DATAGRAM_PEERS.get(datagramEnd(instance));
		if (peer != null && mayAnswer(peer)) {
			return peer;
		}
		if (!(ownLocalEndpoint(instance) instanceof InetSocketAddress local) || local.getAddress() == null) {
			return everyInterface(0).asOwnEnd(null);
		}
		NetworkTarget ownEnd = local.getAddress().isAnyLocalAddress() ? everyInterface(local.getPort())
				: variableToTarget(local);
		return ownEnd == null ? null : ownEnd.asOwnEnd(null);
	}

	/**
	 * Remembers where a datagram socket or channel was allowed to send, if the
	 * policy also allows receiving from there.
	 *
	 * @param action   the action
	 * @param instance the receiver, or {@code null}
	 * @param target   the address the call named, or {@code null}
	 */
	private static void rememberAnsweringPeer(@Nonnull String action, @Nullable Object instance,
			@Nullable NetworkTarget target) {
		if (!"send".equals(action) || !isDatagramEnd(instance) || jdkModuleName(instance.getClass()) == null) {
			return;
		}
		NetworkTarget peer = target == null ? variableToTarget(instance) : target;
		if (peer != null && mayAnswer(peer)) {
			ANSWERING_DATAGRAM_PEERS.put(datagramEnd(instance), peer);
		}
	}

	/**
	 * Returns the one object that stands for a datagram socket of the JDK. A
	 * channel and the socket it hands out are the same socket, so the channel
	 * stands for both.
	 *
	 * @param end the socket or channel
	 * @return its channel, or the socket itself if it has none
	 */
	@Nonnull
	private static Object datagramEnd(@Nonnull Object end) {
		return end instanceof DatagramSocket socket && socket.getChannel() != null ? socket.getChannel() : end;
	}

	/**
	 * Checks whether the policy allows receiving from an address.
	 *
	 * @param peer the address
	 * @return {@code false} also where the policy cannot be read for it
	 */
	private static boolean mayAnswer(@Nonnull NetworkTarget peer) {
		String[] hosts = getValueFromSettings("hostsAllowedToBeReceivedFrom");
		int[] ports = getValueFromSettings("portsAllowedToBeReceivedFrom");
		if ((hosts == null ? 0 : hosts.length) != (ports == null ? 0 : ports.length)) {
			return false;
		}
		try {
			return !checkIfNetworkIsForbidden(peer, hosts, ports);
		} catch (SecurityException untrustedResolver) {
			return false;
		}
	}

	/**
	 * Checks whether a receiver is a datagram socket or channel.
	 *
	 * @param instance the receiver, or {@code null}
	 * @return {@code true} for one
	 */
	private static boolean isDatagramEnd(@Nullable Object instance) {
		return instance instanceof DatagramSocket || instance instanceof DatagramChannel;
	}

	// </editor-fold>

	// <editor-fold desc="Address lookups">

	/**
	 * The JDK method that names the stored list of fonts after this computer, when
	 * a program draws or measures text on Linux for the first time.
	 */
	@Nonnull
	private static final Set<String> FONT_LIST_NAMERS = Set.of("sun.font.FcFontConfiguration.getFcInfoFile");

	/**
	 * Checks whether a call may ask a name service, or the host itself, about an
	 * address. {@link #addressLookupTarget} tells whether it does.
	 *
	 * @param declaringTypeName the class of the called method
	 * @param methodName        the called method
	 * @return {@code true} for such a call
	 */
	private static boolean isAddressLookup(@Nonnull String declaringTypeName, @Nonnull String methodName) {
		if (ADDRESS_TYPES.contains(declaringTypeName)) {
			return ADDRESS_LOOKUPS.contains(methodName);
		}
		return "java.net.InetSocketAddress".equals(declaringTypeName)
				&& ("getHostName".equals(methodName) || "<init>".equals(methodName));
	}

	/**
	 * Returns the host an address lookup is about, without asking anyone. A name is
	 * compared as text. An address that carries a name already answers
	 * {@code getHostName} by itself, but asks for its canonical name.
	 *
	 * @param methodName the called method
	 * @param parameters the call arguments
	 * @param instance   the address asked, or {@code null}
	 * @return the host, or {@code null} if nothing is sent
	 */
	@Nullable
	private static NetworkTarget addressLookupTarget(@Nonnull String methodName, @Nullable Object[] parameters,
			@Nullable Object instance) {
		if ("getLocalHost".equals(methodName)) {
			return new NetworkTarget("localhost", -1, InetAddress.getLoopbackAddress());
		}
		if (instance == null) {
			boolean namesHost = parameters != null && parameters.length > 0 && parameters[0] instanceof String;
			String host = namesHost ? ((String) parameters[0]).trim() : "";
			return host.isEmpty() || "localhost".equalsIgnoreCase(host) || isAddressLiteral(host)
					|| isScopedIpv6Literal(host) ? null : new NetworkTarget(host, -1);
		}
		InetAddress address = instance instanceof InetSocketAddress endpoint ? endpoint.getAddress()
				: (InetAddress) instance;
		if (address == null || "getHostName".equals(methodName) && claimedName(address) != null) {
			return null;
		}
		return new NetworkTarget(address.getHostAddress(), -1, address);
	}

	/**
	 * Returns every host the version 1 rules name, whatever they allow there.
	 *
	 * @return the hosts
	 */
	@Nonnull
	private static String[] hostsNamedInThePolicy() {
		List<String> hosts = new ArrayList<>();
		for (String setting : List.of("hostsAllowedToBeConnectedTo", "hostsAllowedToBeSentTo",
				"hostsAllowedToBeReceivedFrom")) {
			String[] named = getValueFromSettings(setting);
			if (named != null) {
				hosts.addAll(Arrays.asList(named));
			}
		}
		return hosts.toArray(new String[0]);
	}

	/**
	 * Refuses to look up or reach a host the policy does not name, since the
	 * question alone already tells a name service something. The port plays no
	 * part.
	 *
	 * @param target                     the host, or {@code null} if nothing is
	 *                                   sent
	 * @param networkSystemMethodToCheck the supervised method making the call
	 * @param studentCalledMethod        the method it called, or {@code null}
	 * @param fullMethodSignature        the call as refusals show it
	 * @throws SecurityException for such a host
	 */
	private static void refuseLookupOfOtherHost(@Nullable NetworkTarget target,
			@Nonnull String networkSystemMethodToCheck, @Nullable String studentCalledMethod,
			@Nonnull String fullMethodSignature) {
		String[] hosts = hostsNamedInThePolicy();
		int[] anyPort = new int[hosts.length];
		String[] reached = getValueFromSettings("hostsAllowedToBeReached");
		int reachedCount = reached == null ? 0 : reached.length;
		if (target != null && isForbiddenByBoth(target, refusalByComputers(target, reached, new int[reachedCount]),
				hosts, anyPort)) {
			throw AresSecurityViolation.create("network", "connect", target.host(),
					localize("security.advice.illegal.network.execution", networkSystemMethodToCheck,
							localizeAction("connect"), target.host(),
							describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
							targetDenialReason(target, "connect", hosts, anyPort, hosts.length + reachedCount == 0)));
		}
	}

	// </editor-fold>

	// <editor-fold desc="Redirects">

	/**
	 * Refuses a request of a client that follows redirects unless the policy allows
	 * every host and port. The client follows them on threads of its own, where
	 * Ares cannot tell whose request it is, so no redirect is checked by itself.
	 *
	 * @param action                     the action
	 * @param methodName                 the called method
	 * @param instance                   the receiver, or {@code null}
	 * @param allowedHosts               the hosts allowed for the action
	 * @param allowedPorts               the ports allowed for the action
	 * @param networkSystemMethodToCheck the supervised method making the call
	 * @param call                       the call as refusals show it
	 * @throws SecurityException for such a request
	 */
	private static void refuseUnboundedRedirects(@Nonnull String action, @Nonnull String methodName,
			@Nullable Object instance, @Nullable String[] allowedHosts, @Nullable int[] allowedPorts,
			@Nonnull String networkSystemMethodToCheck, @Nonnull String call) {
		if (("send".equals(methodName) || "sendAsync".equals(methodName)) && followsRedirects(instance)
				&& checkIfNetworkIsForbidden(new NetworkTarget("*", 0), allowedHosts, allowedPorts)) {
			throw AresSecurityViolation.create("network", action, "*:0", localize("security.advice.network.redirects",
					networkSystemMethodToCheck, localizeAction(action), call));
		}
	}

	/**
	 * Checks whether a receiver is an HTTP client of the JDK set to follow
	 * redirects. A client of any other class hands its request on to one that is
	 * checked itself. The type is named by text, as this class cannot see it.
	 *
	 * @param instance the receiver, or {@code null}
	 * @return {@code true} for such a client
	 */
	private static boolean followsRedirects(@Nullable Object instance) {
		if (instance == null || jdkModuleName(instance.getClass()) == null) {
			return false;
		}
		try {
			Class<?> client = Class.forName("java.net.http.HttpClient", false, ClassLoader.getPlatformClassLoader());
			return client.isInstance(instance)
					&& !"NEVER".equals(((Enum<?>) client.getMethod("followRedirects").invoke(instance)).name());
		} catch (ClassNotFoundException noHttpModule) {
			return false;
		} catch (ReflectiveOperationException unreadable) {
			return true;
		}
	}

	// </editor-fold>

	/**
	 * Performs the security validation for a single network action.
	 * <p>
	 * Description: Resolves the allowed hosts and ports for the given action, then
	 * evaluates method parameters, the receiver instance, and instance attributes
	 * against the whitelist. Throws {@link SecurityException} if a policy violation
	 * is detected.
	 *
	 * @param action                     the concrete network action under
	 *                                   inspection
	 * @param declaringTypeName          fully qualified declaring type name
	 * @param methodName                 method being intercepted
	 * @param attributes                 instance attributes (if any)
	 * @param parameters                 intercepted method arguments
	 * @param instance                   instance on which the method is invoked
	 * @param networkSystemMethodToCheck offending method discovered in the
	 *                                   restricted call stack
	 * @param studentCalledMethod        external method initiating the restricted
	 *                                   call (may be null)
	 * @param fullMethodSignature        human-readable method signature for
	 *                                   diagnostics
	 * @throws SecurityException if the interaction violates configured policies
	 * @since 2.0.0
	 * @author Kevin Fischer
	 */
	private static void checkNetworkSystemInteractionForAction(@Nonnull String action,
			@Nonnull String declaringTypeName, @Nonnull String methodName, @Nullable Object[] attributes,
			@Nullable Object[] parameters, @Nullable Object instance, @Nonnull String networkSystemMethodToCheck,
			@Nullable String studentCalledMethod, @Nonnull String fullMethodSignature) {
		// <editor-fold desc="Resolve allowed hosts and ports">
		@Nullable
		final String[] allowedHosts = switch (action) {
		case "connect" -> getValueFromSettings("hostsAllowedToBeConnectedTo");
		case "send" -> getValueFromSettings("hostsAllowedToBeSentTo");
		case "receive" -> getValueFromSettings("hostsAllowedToBeReceivedFrom");
		default -> throw new SecurityException(localize("security.advice.settings.invalid.network.permission", action));
		};
		@Nullable
		final int[] allowedPorts = switch (action) {
		case "connect" -> getValueFromSettings("portsAllowedToBeConnectedTo");
		case "send" -> getValueFromSettings("portsAllowedToBeSentTo");
		case "receive" -> getValueFromSettings("portsAllowedToBeReceivedFrom");
		default -> throw new SecurityException(localize("security.advice.settings.invalid.network.permission", action));
		};

		if ((allowedHosts == null ? 0 : allowedHosts.length) != (allowedPorts == null ? 0 : allowedPorts.length)) {
			throw new SecurityException(localize("security.advice.network.allowed.size", action,
					allowedHosts == null ? 0 : allowedHosts.length, allowedPorts == null ? 0 : allowedPorts.length));
		}
		boolean noVersionOneRule = allowedHosts == null || allowedHosts.length == 0 || allowedPorts == null
				|| allowedPorts.length == 0;
		int[] reachedPorts = getValueFromSettings("portsAllowedToBeReached");
		boolean noAllowRuleConfigured = noVersionOneRule && (reachedPorts == null || reachedPorts.length == 0);
		if (isDatagramReceiveAllowed(action, instance)) {
			return;
		}
		// </editor-fold>
		// <editor-fold desc="Check parameters">
		final boolean hasParameters = parameters != null && parameters.length > 0;
		@Nonnull
		final BitSet consumedParameterIndices = new BitSet(hasParameters ? parameters.length : 0);
		@Nullable
		NetworkTarget receivingEnd = unconnectedReceiveTarget(action, methodName, instance);
		@Nullable
		NetworkTarget targetFromParameters = receivingEnd != null ? receivingEnd
				: serverBindTarget(declaringTypeName, methodName, parameters, instance);
		if (targetFromParameters != null && hasParameters) {
			consumedParameterIndices.set(0, parameters.length);
		} else if (hasParameters) {
			targetFromParameters = parametersToTarget(parameters, consumedParameterIndices);
			if (isSocketConstructorWithOwnEnd(declaringTypeName, methodName, parameters)) {
				consumedParameterIndices.set(1);
			}
		}
		if (targetFromParameters != null && isListening(declaringTypeName, methodName, instance)) {
			targetFromParameters = targetFromParameters.asOwnEnd(null);
		}
		if (targetFromParameters != null && receivingEnd == null
				&& isEphemeralClientBind(declaringTypeName, methodName, targetFromParameters, instance)) {
			targetFromParameters = null;
		}
		if (targetFromParameters != null
				&& checkIfNetworkIsForbidden(targetFromParameters, allowedHosts, allowedPorts)) {
			throw AresSecurityViolation.create(kindOf(targetFromParameters.ownEnd()), action,
					targetFromParameters.toDisplayString(),
					localize("security.advice.illegal.network.execution", networkSystemMethodToCheck,
							localizeAction(action), targetFromParameters.toDisplayString(),
							describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
							targetDenialReason(targetFromParameters, action, allowedHosts, allowedPorts,
									noAllowRuleConfigured)));
		}
		// Mask out indices already consumed by parametersToTarget so the per-parameter
		// scan does not re-resolve the same host (or local-bind host) as a port=-1
		// target and false-positive against the allowlist.
		@Nullable
		final Object[] residualParameters;
		if (!hasParameters || consumedParameterIndices.isEmpty()) {
			residualParameters = parameters;
		} else {
			residualParameters = new Object[parameters.length];
			for (int i = 0; i < parameters.length; i++) {
				residualParameters[i] = consumedParameterIndices.get(i) ? null : parameters[i];
			}
		}
		@Nullable
		String networkIllegallyInteractedThroughParameter = (residualParameters == null
				|| residualParameters.length == 0)
						? null
						: checkIfVariableCriteriaIsViolated(residualParameters, allowedHosts, allowedPorts,
								NETWORK_SYSTEM_IGNORE_PARAMETERS_EXCEPT
										.getOrDefault(declaringTypeName + "." + methodName, IgnoreValues.NONE));
		if (networkIllegallyInteractedThroughParameter != null) {
			throw AresSecurityViolation.create("network", action, networkIllegallyInteractedThroughParameter,
					localize("security.advice.illegal.network.execution", networkSystemMethodToCheck,
							localizeAction(action), networkIllegallyInteractedThroughParameter,
							describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
							buildDenialReason("network", action, noAllowRuleConfigured)));
		}
		// </editor-fold>
		if (isLibraryDatagramSocketBinding(declaringTypeName, methodName, instance)) {
			return;
		}
		// <editor-fold desc="Check receiver instance">
		if (instance instanceof ServerSocket) {
			requireTrustedRuntimeType(instance);
		}
		@Nullable
		NetworkTarget targetFromReceiver = variableToTarget(instance);
		if (targetFromReceiver != null && checkIfNetworkIsForbidden(targetFromReceiver, allowedHosts, allowedPorts)) {
			throw AresSecurityViolation.create(kindOf(isServedConnection(instance)), action,
					targetFromReceiver.toDisplayString(),
					localize("security.advice.illegal.network.execution", networkSystemMethodToCheck,
							localizeAction(action), targetFromReceiver.toDisplayString(),
							describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
							connectionDenialReason(instance, action, noAllowRuleConfigured)));
		}
		// </editor-fold>
		// <editor-fold desc="Check attributes">
		@Nullable
		final Object[] peerAttributes = receivingEnd != null ? null
				: withoutOwnAuthority(instance, withoutOwnLocalEndpoint(instance, attributes));
		@Nullable
		String networkIllegallyInteractedThroughAttribute = (peerAttributes == null || peerAttributes.length == 0)
				? null
				: checkIfVariableCriteriaIsViolated(peerAttributes, allowedHosts, allowedPorts,
						NETWORK_SYSTEM_IGNORE_ATTRIBUTES_EXCEPT.getOrDefault(declaringTypeName + "." + methodName,
								IgnoreValues.NONE));
		if (networkIllegallyInteractedThroughAttribute != null) {
			throw AresSecurityViolation.create(kindOf(isServedConnection(instance)), action,
					networkIllegallyInteractedThroughAttribute,
					localize("security.advice.illegal.network.execution", networkSystemMethodToCheck,
							localizeAction(action), networkIllegallyInteractedThroughAttribute,
							describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod),
							connectionDenialReason(instance, action, noAllowRuleConfigured)));
		}
		// </editor-fold>
		refuseUnboundedRedirects(action, methodName, instance, allowedHosts, allowedPorts, networkSystemMethodToCheck,
				describeSignature(fullMethodSignature) + describeCaller(studentCalledMethod));
		rememberAnsweringPeer(action, instance, targetFromParameters);
	}

	/**
	 * Removes the receiver's own local endpoint from the fields about to be
	 * checked.
	 * <p>
	 * Description: The advice hands every declared field of the receiver to this
	 * check, and one of them holds the address the socket is bound to locally, for
	 * example {@code sun.nio.ch.DatagramChannelImpl.localAddress}. The allowlists
	 * name peers, never local binds, and the local port is drawn afresh on every
	 * run, so checking it denies the call under any policy. Only values that name
	 * the receiver's own binding are dropped, and only from this scan: the
	 * parameters and the remote address are checked before it and are untouched.
	 *
	 * @param instance   the receiver of the intercepted call, may be null
	 * @param attributes its declared field values, may be null
	 * @return the field values to check, without the local endpoint
	 * @since 2.1.5
	 */
	@Nullable
	private static Object[] withoutOwnLocalEndpoint(@Nullable Object instance, @Nullable Object[] attributes) {
		if (instance == null || attributes == null || attributes.length == 0) {
			return attributes;
		}
		SocketAddress localEndpoint = ownLocalEndpoint(instance);
		if (!(localEndpoint instanceof InetSocketAddress localInetEndpoint)) {
			return attributes;
		}
		Object[] remaining = attributes.clone();
		for (int i = 0; i < remaining.length; i++) {
			if (isOwnLocalBinding(localInetEndpoint, remaining[i])) {
				remaining[i] = null;
			}
		}
		return remaining;
	}

	/**
	 * Removes the text for host and port a web address keeps of itself from the
	 * fields about to be checked. The address was already checked as the receiver,
	 * and the text alone does not show that its host is a computer.
	 *
	 * @param instance   the receiver of the intercepted call, may be null
	 * @param attributes its declared field values, may be null
	 * @return the field values to check, without that text
	 */
	@Nullable
	private static Object[] withoutOwnAuthority(@Nullable Object instance, @Nullable Object[] attributes) {
		if (attributes == null || !(instance instanceof URL url) || !isWebAddress(url.getProtocol())) {
			return attributes;
		}
		Object[] remaining = attributes.clone();
		for (int i = 0; i < remaining.length; i++) {
			if (remaining[i] instanceof String text && text.equals(url.getAuthority())) {
				remaining[i] = null;
			}
		}
		return remaining;
	}

	/**
	 * Decides whether a field value records the receiver's own local binding.
	 * <p>
	 * Description: A socket keeps more than one note of where it is bound. A
	 * datagram channel keeps the address it is bound to now and the one it was
	 * bound to before it connected, the unspecified address on the same port. A
	 * value counts as the receiver's own binding when it sits on the receiver's
	 * local port and is either that same endpoint or an unspecified address, which
	 * names no peer at all. A concrete address on that port that is not the
	 * receiver's own survives and is still checked, and so does an unspecified
	 * address on any other port.
	 *
	 * @param localEndpoint where the receiver is bound
	 * @param attribute     one field value of the receiver
	 * @return {@code true} when the value is the receiver's own binding
	 * @since 2.1.5
	 */
	private static boolean isOwnLocalBinding(@Nonnull InetSocketAddress localEndpoint, @Nullable Object attribute) {
		if (!(attribute instanceof InetSocketAddress candidate)) {
			return false;
		}
		if (candidate.getPort() != localEndpoint.getPort()) {
			return false;
		}
		if (candidate.equals(localEndpoint)) {
			return true;
		}
		InetAddress address = candidate.getAddress();
		return address != null && address.isAnyLocalAddress();
	}

	/**
	 * Reads the address a socket or channel is bound to locally.
	 * <p>
	 * Description: Asks the receiver where it is bound. A receiver of a type that
	 * has no local address reports none without being touched. One that has such an
	 * address has its runtime type verified before the accessor is called, because
	 * these accessors can be overridden and the receiver may be a subclass; an
	 * untrusted one is rejected rather than asked. A receiver that is not bound
	 * reports none.
	 *
	 * @param instance the receiver of the intercepted call
	 * @return its local address, or {@code null} when it has none
	 * @since 2.1.5
	 */
	@Nullable
	private static SocketAddress ownLocalEndpoint(@Nonnull Object instance) {
		if (!(instance instanceof NetworkChannel || instance instanceof DatagramSocket || instance instanceof Socket
				|| instance instanceof ServerSocket)) {
			return null;
		}
		requireTrustedRuntimeType(instance);
		try {
			if (instance instanceof NetworkChannel networkChannel) {
				return networkChannel.getLocalAddress();
			}
			if (instance instanceof DatagramSocket datagramSocket) {
				return datagramSocket.getLocalSocketAddress();
			}
			if (instance instanceof Socket socket) {
				return socket.getLocalSocketAddress();
			}
			return ((ServerSocket) instance).getLocalSocketAddress();
		} catch (IOException | RuntimeException ignored) {
			return null;
		}
	}

	/**
	 * Validates a network system interaction against security policies.
	 * <p>
	 * Description: Verifies that the specified action (connect, send, receive)
	 * complies with allowed hosts, allowed ports, and call stack criteria. Throws
	 * {@link SecurityException} when a network target is resolved from the
	 * intercepted call and is not permitted by the policy. When no target can be
	 * resolved from the parameters, receiver, or attributes, the call is allowed to
	 * proceed: an unidentifiable endpoint cannot be matched against the allowlist,
	 * and the actual connection is intercepted again at a layer where the endpoint
	 * is known.
	 *
	 * @param action            the network system action being performed (connect,
	 *                          send, receive)
	 * @param declaringTypeName the fully qualified class name of the caller
	 * @param methodName        the name of the method invoked
	 * @param methodSignature   the method signature descriptor
	 * @param attributes        optional method attributes
	 * @param parameters        optional method parameters
	 * @param instance          the receiver object of the intercepted call; may be
	 *                          null
	 * @throws SecurityException if a resolved network target is not permitted
	 * @since 2.0.0
	 * @author Kevin Fischer
	 */
	public static void checkNetworkSystemInteraction(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull String methodSignature, @Nullable Object[] attributes,
			@Nullable Object[] parameters, @Nullable Object instance) {
		// Re-entrancy guard: the advice body performs network/file work and stack walks
		// that lazily load JDK classes; loading those re-enters the advice on the same
		// thread, causing ClassCircularityError and unbounded recursion. Skip nested
		// invocations (trusted Ares internals); enforce only the outermost one.
		if (!enterAdvice()) {
			return;
		}
		try {
			checkNetworkSystemInteractionImpl(action, declaringTypeName, methodName, methodSignature, attributes,
					parameters, instance);
		} catch (SecurityException refusal) {
			JavaInstrumentationAdviceNetworkSystemToolbox.<RuntimeException>failTheImage(refusal);
			throw refusal;
		} finally {
			exitAdvice();
		}
	}

	/**
	 * The JDK's thread that loads images. It works for whoever asked for an image,
	 * but no method of that code is on its call stack.
	 */
	@Nonnull
	private static final String IMAGE_THREAD = "sun.awt.image.ImageFetcher";

	/**
	 * The JDK's class for an image from an address. Ares checks a new one like the
	 * request that will load it.
	 */
	@Nonnull
	private static final String IMAGE_FROM_ADDRESS = "sun.awt.image.URLImageSource";

	/**
	 * The method of {@code Toolkit} that loads an image. Ares checks it only for an
	 * address, since a text names a file there.
	 */
	@Nonnull
	private static final String GET_IMAGE = "getImage";

	/**
	 * Tells whether this is the JDK's thread that loads images. What it connects to
	 * counts as a connection of the student code, also after a redirect.
	 *
	 * @return {@code true} on that thread
	 */
	private static boolean isOnImageThread() {
		Class<?> type = Thread.currentThread().getClass();
		return IMAGE_THREAD.equals(type.getName()) && jdkModuleName(type) != null;
	}

	/**
	 * Turns a refusal on the image thread into a failed connection, which the JDK
	 * reports as an image it could not load. With any other exception the code
	 * would wait for the image for ever. The test report does not name the refusal.
	 *
	 * @param <T>     hides the exception from the compiler
	 * @param refusal the refusal
	 * @throws T the failed connection, on the image thread only
	 */
	@SuppressWarnings("unchecked")
	private static <T extends Throwable> void failTheImage(@Nonnull SecurityException refusal) throws T {
		if (isOnImageThread()) {
			throw (T) new IOException(refusal.getMessage(), refusal);
		}
	}

	/**
	 * Performs a network check from another instrumentation toolbox that already
	 * owns the shared advice re-entrancy guard.
	 */
	static void checkNetworkSystemInteractionWithinAdvice(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull String methodSignature, @Nullable Object[] attributes,
			@Nullable Object[] parameters, @Nullable Object instance) {
		checkNetworkSystemInteractionImpl(action, declaringTypeName, methodName, methodSignature, attributes,
				parameters, instance);
	}

	/**
	 * Checks the proxies a selector names, if the JDK asked for them and so is
	 * about to connect. The JDK tries them in turn, so it gets those before the
	 * first forbidden one. None of the student's methods runs during a check.
	 *
	 * @param chosen what the selector returned
	 * @return the proxies the JDK may connect to
	 * @throws SecurityException if the first one is forbidden
	 */
	@Nullable
	public static Object allowedProxies(@Nullable Object chosen) {
		String asking = "INSTRUMENTATION".equals(getValueFromSettings("aopMode")) ? jdkClassCallingTheCheckedMethod()
				: null;
		if (asking == null || !(chosen instanceof List<?> proxies)) {
			return chosen;
		}
		List<Proxy> candidates = proxiesTriedBy(asking, proxies);
		for (int i = 0; i < candidates.size(); i++) {
			try {
				checkNetworkSystemInteraction("connect", "java.net.ProxySelector", "select", "(java.net.URI)", null,
						new Object[] { candidates.get(i) }, null);
			} catch (Exception refusal) {
				if (i == 0) {
					throw refusal;
				}
				return candidates.subList(0, i);
			}
		}
		return candidates;
	}

	/**
	 * Lists the proxies a class of the JDK would try, in turn. An
	 * {@code HttpClient} tries the first one only. It connects directly instead of
	 * using a proxy that is not for HTTP, and a socket does so at the first one
	 * that is not for SOCKS. The list may be of the student code, so the proxies
	 * are copied.
	 *
	 * @param asking  the class of the JDK
	 * @param proxies the proxies a selector names
	 * @return the proxies, one without an address for a direct connection
	 */
	@Nonnull
	private static List<Proxy> proxiesTriedBy(@Nonnull String asking, @Nonnull List<?> proxies) {
		boolean isClient = asking.startsWith("jdk.internal.net.http.");
		Proxy.Type only = isClient ? Proxy.Type.HTTP
				: "java.net.SocksSocketImpl".equals(asking) ? Proxy.Type.SOCKS : null;
		List<Proxy> tried = new ArrayList<>();
		for (Object candidate : proxies) {
			Proxy proxy = (Proxy) candidate;
			SocketAddress address = proxy == null || only != null && proxy.type() != only ? null : proxy.address();
			tried.add(address == null ? Proxy.NO_PROXY : new Proxy(proxy.type(), address));
			if (isClient || only != null && address == null) {
				break;
			}
		}
		return tried;
	}

	/**
	 * Tells whether this call is the receive a datagram channel's connect makes to
	 * throw away datagrams that arrived before it connected. That receive hands
	 * nothing to the student, and the connect itself is checked as a connect.
	 *
	 * @param declaringTypeName the class of the intercepted method
	 * @param methodName        the intercepted method
	 * @param methodSignature   the parameter list of the intercepted method
	 * @return {@code true} for the receive inside a datagram channel's connect
	 */
	private static boolean isDatagramConnectDiscardingStaleDatagrams(@Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull String methodSignature) {
		return DATAGRAM_CHANNEL_IMPL.equals(declaringTypeName) && "receive".equals(methodName)
				&& CONNECT_FLUSH_RECEIVE_SIGNATURE.equals(methodSignature)
				&& isJdkMethodCalledDirectlyBy(DATAGRAM_CHANNEL_IMPL, "receive", "connect");
	}

	/**
	 * The two ends of a pipe inside this JVM. On Windows the JDK builds a pipe from
	 * two connected channels.
	 */
	@Nonnull
	private static final Set<String> PIPE_ENDS = Set.of("sun.nio.ch.SinkChannelImpl", "sun.nio.ch.SourceChannelImpl");

	/**
	 * Tells whether this call moves the bytes of a pipe inside this JVM. Nothing
	 * leaves the machine then, and the code never sees the channels underneath.
	 *
	 * @param declaringTypeName the class of the intercepted method
	 * @return {@code true} if an end of a pipe itself made the call
	 */
	private static boolean isPipeMovingItsBytes(@Nonnull String declaringTypeName) {
		return SOCKET_CHANNEL_TYPES.contains(declaringTypeName)
				&& isOwnStepOfJdkMethod(frame -> SOCKET_CHANNEL_TYPES.contains(frame.getClassName()),
						frame -> PIPE_ENDS.contains(frame.getClassName()));
	}

	/**
	 * The JDK's channel for a connection and the class its shorter read and write
	 * methods are in.
	 */
	@Nonnull
	private static final Set<String> SOCKET_CHANNEL_TYPES = Set.of("java.nio.channels.SocketChannel",
			"sun.nio.ch.SocketChannelImpl");

	/**
	 * Checks one network call, unless the JDK makes it for its own purposes: while
	 * Byte Buddy rewrites a class, or while a datagram channel's connect throws
	 * away old datagrams. Each action the call performs is checked on its own.
	 *
	 * @param action            the action, such as "send"
	 * @param declaringTypeName the method's class
	 * @param methodName        the method
	 * @param methodSignature   its parameter list
	 * @param attributes        the receiver's fields
	 * @param parameters        the arguments
	 * @param instance          the receiver
	 */
	private static void checkNetworkSystemInteractionImpl(@Nonnull String action, @Nonnull String declaringTypeName,
			@Nonnull String methodName, @Nonnull String methodSignature, @Nullable Object[] attributes,
			@Nullable Object[] parameters, @Nullable Object instance) {
		// Byte Buddy resolves the bytecode of a class being transformed through
		// ClassLoader.getResourceAsStream -> URL.openStream. This is trusted local
		// class-resource loading, not a student network connection. Blocking it aborts
		// the transformation and leaves the class unprotected.
		if (isByteBuddyTransformationInProgress()) {
			return;
		}
		if (isDatagramConnectDiscardingStaleDatagrams(declaringTypeName, methodName, methodSignature)) {
			return;
		}
		if ("sendUrgentData".equals(methodName) && !hasVersionTwoRules()) {
			return;
		}
		if (GET_IMAGE.equals(methodName)
				&& !(parameters != null && parameters.length > 0 && parameters[0] instanceof URL)) {
			return;
		}
		// <editor-fold desc="Get information from settings">
		@Nullable
		final String aopMode = getValueFromSettings("aopMode");
		if (aopMode == null || aopMode.isEmpty() || !"INSTRUMENTATION".equals(aopMode)) {
			return;
		}
		@Nullable
		final String restrictedPackage = getValueFromSettings("restrictedPackage");
		if (restrictedPackage == null || restrictedPackage.isEmpty() || isUncheckedOutsideASupervisedTest()
				|| isJdkPipeSetUpWithoutStudentCode() || isJdkDnsClientBindingItsSocket()
				|| isPipeMovingItsBytes(declaringTypeName) || isChannelOfAnAcceptedConnection(methodName)) {
			return;
		}
		@Nullable
		final String[] allowedClasses = getValueFromSettings("allowedListedClasses");
		// </editor-fold>
		// <editor-fold desc="Get information from attributes">
		@Nonnull
		final String fullMethodSignature = declaringTypeName + "." + methodName + methodSignature;
		// </editor-fold>
		// <editor-fold desc="Check callstack">
		@Nullable
		String networkSystemMethodToCheck = (restrictedPackage == null) ? null
				: checkIfCallstackCriteriaIsViolated(restrictedPackage, allowedClasses, declaringTypeName, methodName);
		if (networkSystemMethodToCheck == null && isOnImageThread()) {
			networkSystemMethodToCheck = IMAGE_THREAD + ".run";
		}
		if (networkSystemMethodToCheck == null) {
			return;
		}
		if ("<init>".equals(methodName)) {
			refuseDatagramSocketSubclass(restrictedPackage, allowedClasses, networkSystemMethodToCheck);
			if (isDatagramSocketSubclassConstructor()) {
				return;
			}
		}
		@Nullable
		String studentCalledMethod = findFirstMethodOutsideOfRestrictedPackage(restrictedPackage);
		// </editor-fold>

		if (isAddressLookup(declaringTypeName, methodName)) {
			if (isJdkMethodActingWithoutStudentCode(restrictedPackage, FONT_LIST_NAMERS)) {
				return;
			}
			refuseLookupOfOtherHost(addressLookupTarget(methodName, parameters, instance), networkSystemMethodToCheck,
					studentCalledMethod, fullMethodSignature);
			return;
		}
		boolean onlyMovesBytes = onlyMovesBytes(action, instance);
		List<Map.Entry<String, Boolean>> actionsToValidate = IMAGE_FROM_ADDRESS.equals(declaringTypeName)
				|| GET_IMAGE.equals(methodName)
						? List.of(Map.entry("connect", false), Map.entry("receive", false), Map.entry("send", false))
						: deriveActionChecks(action, methodName, instance);
		for (Map.Entry<String, Boolean> actionCheck : actionsToValidate) {
			checkNetworkSystemInteractionForAction(actionCheck.getKey(), declaringTypeName, methodName,
					onlyMovesBytes ? null : attributes, onlyMovesBytes ? null : parameters, instance,
					networkSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
		}
		for (Object proxy : parameters == null ? new Object[0] : parameters) {
			for (String use : proxy instanceof Proxy ? List.of("connect", "receive", "send") : List.<String>of()) {
				checkNetworkSystemInteractionForAction(use, declaringTypeName, methodName, null, new Object[] { proxy },
						null, networkSystemMethodToCheck, studentCalledMethod, fullMethodSignature);
			}
		}
	}

	// </editor-fold>

	// </editor-fold>
}
