---
title: "Network System Access"
sidebar_position: 5
description: "Which hosts and ports the supervised code may connect to, and what it may do on the connection."
---

:::tip[Simple Story]
Sometimes a pupil is allowed to use the telephone. The rule sheet then names the number they
can ring and the line, and says whether they can dial, whether they can talk and whether they
can listen.

Each of those three has to be on the rule sheet, even when the answer is no. The teacher does
not accept a rule sheet that leaves one out, and does not read the gap as a no.

[Who is who](/instructor/who-is-who)
:::

## Position in the example policy file

The section documented on this page is marked in red. Every page in this section shows the
same example file, so reading them in order walks it from top to bottom.

```yaml title="security-policy.yaml"
thisPolicyFileCompliesToThePolicyVersion: 1
regardingTheSupervisedCode:
  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_MAVEN_WALA_AND_ASPECTJ
  theSupervisedCodeUsesTheFollowingPackage: "org.example"
  theMainClassInsideThisPackageIs: "Main"

  theFollowingClassesAreTestClasses:
    - "org.example.PenguinTest"

  theFollowingResourceAccessesArePermitted:

    regardingFileSystemInteractions:
      - onThisPathAndAllPathsBelow: "something.txt"
        readAllFiles: true
        overwriteAllFiles: true
        createAllFiles: true
        executeAllFiles: false
        deleteAllFiles: false

# policy-focus-start
    regardingNetworkConnections:
      - onTheHost: "www.example.com"
        onThePort: 80
        openConnections: true
        sendData: true
        receiveData: true
# policy-focus-end

    regardingCommandExecutions:
      - executeTheCommand: "ls"
        withTheseArguments:
          - "-l"

    regardingThreadCreations:
      - createTheFollowingNumberOfThreads: 10
        ofThisClass: "org.example.Worker"

    regardingPackageImports:
      - importTheFollowingPackage: "java.util"

    regardingTimeouts:
      - timeout: 120000
```

## Fields

Implemented by `NetworkPermission` in
[`policy/policySubComponents/NetworkPermission.java`](https://github.com/ls1intum/Ares2/blob/main/src/main/java/de/tum/cit/ase/ares/api/policy/policySubComponents/NetworkPermission.java).

| Field | Datatype | Explanation | Example | Regex or Range |
| --- | --- | --- | --- | --- |
| `onTheHost` | `String` | The host this entry governs. | `www.example.com` | `HOST_PATTERN`: `*`, `localhost`, an IPv4 address, an IPv6 address (including IPv4-mapped forms), or a Domain Name System (DNS) name of at most 253 characters whose labels are at most 63 characters. A bare four-part numeric string is rejected as a DNS name so that it must parse as an IP address. |
| `onThePort` | `int` | The port this entry governs. `0` is the any-port wildcard. | `80` | Range `0`–`65535` inclusive. Outside that range the constructor throws. |
| `openConnections` | `boolean` | Permits opening a connection to the host and port. | `true` | `true` or `false`. Required: an entry that omits it is rejected on load. |
| `sendData` | `boolean` | Permits sending data on the connection. | `true` | `true` or `false`. Required: an entry that omits it is rejected on load. |
| `receiveData` | `boolean` | Permits receiving data on the connection. | `true` | `true` or `false`. Required: an entry that omits it is rejected on load. |

## Notes

- A host name matches the addresses it resolves to. Ares checks an address by the address itself, so
  a name that student code attaches to an address without asking the name service does not help.
- An address does not match a host name. When code connects with a name, the Java runtime looks the
  name up again after the check, and the second answer can differ from the first. If the submission
  names the host, as `new Socket("www.example.com", 80)` does, name the host in the entry: it then
  covers its addresses too. Code that looks the name up first and connects to the result, as
  `socket.connect(new InetSocketAddress("www.example.com", 80))` does, needs only the
  address for the connection, since Ares checks the address the socket uses. The lookup of any name
  but `localhost` needs an entry for that name too, as described below.
- The one exception is `localhost`. An entry for `127.0.0.1` or `::1` covers the name `localhost` too,
  in a socket and in a web address such as `http://localhost:8080`, if that is the address Java
  connects to first for this name. That is usually `127.0.0.1`, and
  usually `::1` with the argument `-Djava.net.preferIPv6Addresses=true`. This needs the resolver
  described below. An entry for `localhost` covers all its addresses.
- Looking up a host name sends the name to a name service, so Ares refuses to look up a host that no
  entry names. It does not matter what the entry permits there. The port plays no part. This covers
  `InetAddress.getByName`, `getAllByName`, `getLocalHost`, `isReachable`, `getHostName` and
  `getCanonicalHostName`, and the constructor `InetSocketAddress(String, int)`. A complete
  address such as `127.0.0.1` and the name `localhost` need no question and pass. A shortened address
  such as `127.1` counts as a name. `getLocalHost` needs an entry that covers
  `localhost`. An address asked for its name or whether it answers needs an entry that covers it;
  `getHostName` passes when the address already carries a name.
- A datagram socket or channel that is not connected can receive from anyone. Ares checks a receive on it
  against the address and port the socket listens on, so the code needs an entry with `receiveData` for
  those. It needs none after it sent a datagram to an address that an entry lets it both send to and
  receive from. In both cases Ares cannot see who sent the datagram that arrives. Connect the socket to
  receive from one address only.
- `HttpClient.send` and `sendAsync` open a connection, send and receive, so the host needs all three.
  A client that follows redirects can end up at any address, and Ares cannot check where. Its requests
  need an entry for the host `*` and port `0` with all three. The default client follows none. Use
  `HttpClient.Redirect.NEVER` and request the new address in the code.
- An `HttpURLConnection` follows redirects by default. With AspectJ, Ares checks only the address the
  code named. Instrumentation checks the connections the Java runtime opens on the same thread as well.
- A host name only counts while the resolver of the Java Development Kit (JDK) turns names into
  addresses. From Java 18 on, code can register a resolver of its own. With instrumentation, the
  Ares agent makes the Java Virtual Machine (JVM) choose the JDK's resolver as it starts. The JVM
  then ignores a resolver that the submission or a dependency registers, unless an agent that
  started earlier chose one. With AspectJ, Ares does the same when it first checks student code in a
  run, unless the JVM chose a resolver before. In both modes, Ares checks which resolver the JVM uses. While it is another
  one, or while the JVM has resolved no host name yet, an entry naming a host admits nothing;
  entries naming an address or `*` still apply. In Postcompile, Ares refuses supervised classes that
  implement a resolver before the tests start.
- With AspectJ, Ares needs the JVM argument `--add-opens java.base/java.net=ALL-UNNAMED` to see
  which resolver the JVM uses. The documented build files pass it. Without it, an entry naming a
  host admits nothing, and the refusal names the missing argument. Instrumentation needs no argument
  for this.
- The same entry governs listening. Opening a server socket on a host and port needs
  `openConnections` for them; listening on every interface needs the host `*`. A client socket on a
  port the system picks contacts no one and needs no entry. A datagram socket, multicast socket or
  datagram channel on a port the code chooses listens there, so it needs the entry too. This holds
  for a port named in the constructor and for one named in a later `bind`. Ares refuses a
  server socket, datagram socket or multicast socket of a class from outside the JDK that the code
  creates with `new`, even on an allowed host and port. A library the code calls can open a datagram
  socket of a class of its own. The code can bind such a socket to a port the entry names. With
  instrumentation, a port the library binds needs the entry too. Ares refuses to connect, send or
  receive through such a socket, with AspectJ only where the code itself does so.
- An XML file can name a document type or an entity on another host. A `DocumentBuilder`,
  `SAXParser` or `XMLReader` fetches it while it parses, so the host and port need an entry with
  `openConnections`, `sendData` and `receiveData`. An XML file that names no other host needs none.
- A server the code writes needs `receiveData` and `sendData` for its own host and port to read from
  and answer a client. The entry for the port it listens on is enough, since nobody can know the port
  a client comes from. A connection the code opens itself is always judged by the other end. With
  AspectJ, the code must call `accept` directly. Ares does not see a call through the method
  reference `server::accept`, so it judges that connection by the client's address.
- Reading and writing through a `SocketChannel` or `AsynchronousSocketChannel` needs `receiveData`
  and `sendData`, as it does for a socket. With AspectJ, Ares checks a stream, reader, writer or
  `Scanner` made from a channel when the code makes it. The code must connect the channel first,
  because Ares refuses to make one from a channel that has no other end yet.
- With instrumentation, a `com.sun.net.httpserver.HttpServer` the code starts needs `receiveData` for
  its own host and port to read a request and `sendData` to answer it.
- Reading a web page with `URL.openStream` or `URLConnection.getInputStream` sends a request first,
  so the entry needs `openConnections`, `sendData` and `receiveData`. The same holds for asking for a
  part of the answer, as `getResponseCode`, `getHeaderField` and `getContent` do.
- A `file:` URL on this machine is no connection. With instrumentation, the file permissions decide
  whether the read is allowed. AspectJ cannot see the file behind the URL, so it refuses the URL as a
  connection to an unknown host. A `file:` URL naming another host is a connection in both.

**All five fields are required.** `SecurityPolicySchemaValidator` passes the network field set as both the accepted and the required set, so an entry that leaves a boolean out is rejected when the policy is loaded rather than read as a denial. Write `false` explicitly for every operation the entry does not permit.

Code that only builds or reads an address needs no entry. Examples are every method of `java.net.URI` except `toURL`, `URLEncoder.encode`, `URLDecoder.decode`, `InetAddress.getByAddress`, `InetAddress.getLoopbackAddress` and `InetSocketAddress.createUnresolved`. Comparing addresses and creating a network exception such as `ConnectException` need none either. Looking up a host name, for example with `InetAddress.getByName`, needs an entry for that host. So does a `java.net.URL` object, because comparing two of them looks up their hosts. Code that only takes a web address apart can use `java.net.URI` instead.

Port `0` is the **only** any-port wildcard. There is no range syntax.

A narrow allowance stays narrow at runtime even though the architecture layer cannot represent it: static analysis is argument-insensitive, so it sees only that a connection may be opened, while the aspect-oriented programming (AOP) layer checks the actual host and port of the call.
