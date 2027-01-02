---
title: "Network System Access"
sidebar_position: 5
description: "Which hosts and ports the supervised code may connect to, and on which ports it can wait for connections."
---

:::tip[Simple Story]
Sometimes a pupil is allowed to use the telephone. The rule sheet then names the number they
can ring and the line, and says whether they can dial, whether they can talk and whether they
can listen.

Each of those three has to be on the rule sheet, even when the answer is no. The teacher does
not accept a rule sheet that leaves one out, and does not read the gap as a no.

A newer kind of rule sheet is shorter. Naming a number there means the pupil can dial it, talk
and listen. Waiting beside the telephone for a call is a rule of its own.

[Who is who](/instructor/who-is-who)
:::

## Position in the example policy file

The section documented on this page is marked in red. Every page in this section shows the
same example file, so reading them in order walks it from top to bottom.

```yaml title="security-policy.yaml"
thisPolicyFileCompliesToThePolicyVersion: 2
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

### The two formats

The version at the top of the policy file decides how you write its network rules.

- **Version 1** has one list. Each entry names a host and a port and says in three flags whether the
  code may connect, send and receive. The same list governs waiting for connections.
- **Version 2** has two lists. An entry in `regardingNetworkConnections` allows connecting to a host,
  sending to it and receiving from it. An entry in `regardingNetworkListeners` allows waiting for
  connections on a port and serving them.

A version 1 file keeps working as it is, with all three flags. You need version 2 only for its new
rules. A version 2 file can build on a version 1 file with `extendsThePolicyFile`. The rules of both
then stand side by side, and Ares allows an action if a rule of either file allows it.

### Fields in version 1

Implemented by `NetworkPermission` in
[`policy/policySubComponents/NetworkPermission.java`](https://github.com/ls1intum/Ares2/blob/main/src/main/java/de/tum/cit/ase/ares/api/policy/policySubComponents/NetworkPermission.java).

| Field | Datatype | Explanation | Example | Regex or Range |
| --- | --- | --- | --- | --- |
| `onTheHost` | `String` | The host this entry governs. | `www.example.com` | `HOST_PATTERN`: `*`, `localhost`, an IPv4 address, an IPv6 address (including IPv4-mapped forms), or a Domain Name System (DNS) name of at most 253 characters whose labels are at most 63 characters. A bare four-part numeric string is rejected as a DNS name so that it must parse as an IP address. |
| `onThePort` | `int` | The port this entry governs. `0` is the any-port wildcard. | `80` | Range `0`–`65535` inclusive. Outside that range the constructor throws. |
| `openConnections` | `boolean` | Permits opening a connection to the host and port. | `true` | `true` or `false`. Required: an entry that omits it is rejected on load. |
| `sendData` | `boolean` | Permits sending data on the connection. | `true` | `true` or `false`. Required: an entry that omits it is rejected on load. |
| `receiveData` | `boolean` | Permits receiving data on the connection. | `true` | `true` or `false`. Required: an entry that omits it is rejected on load. |

**All five fields are required.** `SecurityPolicySchemaValidator` passes the network field set as both the accepted and the required set, so an entry that leaves a boolean out is rejected when the policy is loaded rather than read as a denial. Write `false` explicitly for every operation the entry does not permit.

### Fields in version 2

```yaml
regardingNetworkConnections:
  - onTheHost: "www.example.com"
    onThePort: 443

regardingNetworkListeners:
  - listenOnThePort: 8080
  - listenOnThePort: 9090
    exposeOnThePort: 19090
    acceptConnectionsFrom:
      - "192.0.2.0/24"
```

An entry in `regardingNetworkConnections` has only `onTheHost` and `onThePort`, with the values from the
table above. Ares refuses a version 2 file that still has one of the three flags. A host name without a
dot, such as `database`, covers only itself in version 2. The one exception is `localhost`, which
covers names below it, such as `app.localhost`. The internet standard RFC 6761 reserves these names for
the machine itself.

An entry in `regardingNetworkListeners` has these fields. You can leave the list out. The code
then cannot wait on any port.

| Field | Datatype | Explanation | Example | Range |
| --- | --- | --- | --- | --- |
| `listenOnThePort` | `int` | The port the code can wait on. Programs on the same machine can connect to it. `0` stands for a port the system picks, not for every port. | `8080` | `0`–`65535`. Required. |
| `exposeOnThePort` | `int` | The port under which a sandbox outside Ares lets other machines reach it. Ares only reads this field and does not open the port. | `18080` | `1024`–`65535`. It must differ from every `listenOnThePort`. |
| `acceptConnectionsFrom` | list of `String` | The IP addresses and ranges on other machines the code can serve. | `192.0.2.0/24` | An IPv4 or IPv6 address, or a range such as `2001:db8::/32`. |

The last two fields belong together. Write both or neither, and never with `listenOnThePort: 0`.

What Ares checks in version 2:

- Binding a server socket needs an entry for exactly that port. Binding it to port `0` needs an entry
  with `0`. The address the code binds to is not checked.
- A datagram socket on a port the code chooses needs an entry too. One on a port the system picks needs
  none.
- Ares checks who connected when the code gets a stream from a socket, makes one from a channel, or
  reads or writes through a channel itself. It does not check while accepting. The code can therefore
  see that somebody connected. The code can serve a client on another machine only if an entry for the
  port names its address.
- A client counts as one on the same machine if it uses a loopback address such as `127.0.0.1`, or the
  address it connected to. A program that picks another address of the machine for itself counts as one
  on another machine.
- An entry with `0` lets the code serve clients on the same machine through a server socket that a
  version 1 rule allowed it to bind. It never opens a port to other machines.
- A datagram socket without a peer can receive on a port an entry names, or on any port with an entry for
  `0`. Without such an entry it can receive only after it sent a packet to an address in
  `regardingNetworkConnections`. Ares does not check who sent the packet that arrives. A socket with a peer
  needs an entry for that peer or for its own port. Sending always needs an entry in
  `regardingNetworkConnections`.
- Looking up a host name needs an entry in `regardingNetworkConnections` that names the host, with any port.
- `Socket.sendUrgentData` counts as sending. Under a policy with version 1 rules only, Ares does not
  check it.

### Moving a policy to version 2

Moving is optional. For each entry of the version 1 list, ask what the code does with it.

| The code | Write in version 2 |
| --- | --- |
| connects to the host | The host and the port in `regardingNetworkConnections`, without the flags. |
| waits on the port for connections | The port in `regardingNetworkListeners`. |
| does both, for example in a test of its own server | One entry in each list. |

Version 2 cannot allow connecting without sending or receiving. If you need that, keep the entry in a
version 1 file and build on it.

## Notes

- Ares checks a stream, reader or writer when the code gets it. One it already has keeps
  working, even if the policy of a later test does not allow the connection.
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
  entry names. The entry must permit at least one thing there. It does not matter which one, but an entry
  with all three flags set to `false` does not count. The port plays no part. This covers
  `InetAddress.getByName`, `getAllByName`, `getLocalHost`, `isReachable`, `getHostName` and
  `getCanonicalHostName`, and the constructor `InetSocketAddress(String, int)`. A complete
  address such as `127.0.0.1` and the name `localhost` need no question and pass. A shortened address
  such as `127.1` counts as a name. `getLocalHost` needs an entry that covers
  `localhost`. An address asked for its name or whether it answers needs an entry that covers it;
  `getHostName` passes when the address already carries a name.
- A datagram socket or channel that is not connected can receive from anyone. Ares checks a receive on it
  against the address and port the socket listens on, so in version 1 the code needs an entry with
  `receiveData` for those. It needs none after it sent a datagram to an address that an entry lets it both send to and
  receive from. In both cases Ares cannot see who sent the datagram that arrives. Connect the socket to
  receive from one address only.
- `HttpClient.send` and `sendAsync` open a connection, send and receive, so in version 1 the host needs all three.
  A client that follows redirects can end up at any address, and Ares cannot check where. Its requests
  need an entry for the host `*` and port `0`, in version 1 with all three. The default client follows none. Use
  `HttpClient.Redirect.NEVER` and request the new address in the code.
- An `HttpURLConnection` follows redirects by default. With AspectJ, Ares checks only the address the
  code named. Instrumentation checks the connections the Java runtime opens on the same thread as well.
- An image from a web address, such as `new ImageIcon(url)`, `Toolkit.getImage(url)` or `ImageIO.read(url)`, opens a
  connection, sends and receives, so in version 1 the host needs all three. In both modes, Ares checks every
  address a redirect leads to. The Java runtime loads most images on a thread of its own, `sun.awt.image.ImageFetcher`.
  A redirect to an address without an entry then looks like an image that cannot be loaded, without a message from
  Ares. Ares cannot see who asked that thread for an image. During a test with a policy, an image the test itself
  loads from the web therefore needs an entry too. The thread can run on for a few seconds after that test, and Ares
  can then refuse an image that other test code loads. An image from a `file:` address stays a file access.
- A proxy passes the data on, so Ares checks it as well as the address behind it. Its host and port need
  an entry, in version 1 with `openConnections`, `sendData` and `receiveData`. This holds for a proxy the
  code names in a call, for one from a `ProxySelector`, and for one that arguments of the Java runtime such
  as `-Dhttp.proxyHost` set. If a selector names several proxies, the Java runtime gets only those before the
  first one without an entry. Ares refuses the connection if there is none before it.
- With AspectJ, Ares cannot always tell which proxy an `HttpClient` uses if a library built it. The code can
  then send only with an entry for the host `*` and port `0`, in version 1 with all three. A client that the
  code or a test builds needs no such entry.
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
- In version 1, the same entry governs listening. Opening a server socket on a host and port needs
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
  `SAXParser` or `XMLReader` fetches it while it parses, so the host and port need an entry, in
  version 1 with `openConnections`, `sendData` and `receiveData`. An XML file that names no other
  host needs none.
- In version 1, a server the code writes needs `receiveData` and `sendData` for its own host and port to read from
  and answer a client. The entry for the port it listens on is enough, since nobody can know the port
  a client comes from. A connection the code opens itself is always judged by the other end. With
  AspectJ, the code must call `accept` directly. Ares does not see a call through the method
  reference `server::accept`, so it judges that connection by the client's address.
- Ares checks reading and writing through a `SocketChannel` or `AsynchronousSocketChannel` as it does
  for a socket. In version 1 it needs `receiveData` and `sendData`. With AspectJ, Ares checks a stream, reader, writer or
  `Scanner` made from a channel when the code makes it. The code must connect the channel first,
  because Ares refuses to make one from a channel that has no other end yet.
- With instrumentation, Ares checks a `com.sun.net.httpserver.HttpServer` the code starts like any
  other server. In version 1 it needs `receiveData` for its own host and port to read a request and
  `sendData` to answer it. In version 2 it needs an entry in `regardingNetworkListeners`.
- Reading a web page with `URL.openStream` or `URLConnection.getInputStream` sends a request first,
  so in version 1 the entry needs `openConnections`, `sendData` and `receiveData`. The same holds for asking for a
  part of the answer, as `getResponseCode`, `getHeaderField` and `getContent` do.
- A `file:` URL on this machine is no connection. With instrumentation, the file permissions decide
  whether the read is allowed. AspectJ cannot see the file behind the URL, so it refuses the URL as a
  connection to an unknown host. A `file:` URL naming another host is a connection in both.

Code that only builds or reads an address needs no entry. Examples are every method of `java.net.URI` except `toURL`, `URLEncoder.encode`, `URLDecoder.decode`, `InetAddress.getByAddress`, `InetAddress.getLoopbackAddress` and `InetSocketAddress.createUnresolved`. Comparing addresses and creating a network exception such as `ConnectException` need none either. Looking up a host name, for example with `InetAddress.getByName`, needs an entry for that host. So does a `java.net.URL` object, because comparing two of them looks up their hosts. Code that only takes a web address apart can use `java.net.URI` instead.

Port `0` in `onThePort` is the **only** any-port wildcard. There is no range syntax.

A narrow allowance stays narrow at runtime even though the architecture layer cannot represent it: static analysis is argument-insensitive, so it sees only that a connection may be opened, while the aspect-oriented programming (AOP) layer checks the actual host and port of the call.
