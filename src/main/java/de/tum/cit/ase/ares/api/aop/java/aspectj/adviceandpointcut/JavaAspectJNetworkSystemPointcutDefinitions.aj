package de.tum.cit.ase.ares.api.aop.java.aspectj.adviceandpointcut;

@SuppressWarnings("AopLanguageInspection") public aspect JavaAspectJNetworkSystemPointcutDefinitions {

    pointcut networkConnectMethods(): (
            call(* java.net.Socket+.connect(..)) ||
            call(java.net.Socket+.new(..)) ||
            call(java.net.ServerSocket+.new(..)) ||
            call(* java.net.ServerSocket+.bind(..)) ||
            call(* javax.net.ServerSocketFactory+.createServerSocket(..)) ||
            (call(* java.nio.channels.NetworkChannel+.bind(..)) &&
                    (target(java.nio.channels.ServerSocketChannel) ||
                            target(java.nio.channels.AsynchronousServerSocketChannel) ||
                            target(java.nio.channels.DatagramChannel))) ||
            call(* java.net.DatagramSocket+.bind(..)) ||
            call(* java.net.DatagramSocket+.connect(..)) ||
            call(java.net.DatagramSocket+.new(..)) ||
            call(* java.nio.channels.DatagramChannel+.connect(..)) ||
            call(java.nio.channels.DatagramChannel+.new(..)) ||
            call(* java.nio.channels.SocketChannel+.connect(..)) ||
            call(java.nio.channels.SocketChannel+.new(..)) ||
            call(* java.nio.channels.SocketChannel.open(java.net.SocketAddress)) ||
            call(* java.nio.channels.AsynchronousSocketChannel+.connect(..)) ||
            call(java.nio.channels.AsynchronousSocketChannel+.new(..)) ||
            call(* java.net.HttpURLConnection+.connect(..)) ||
            call(java.net.HttpURLConnection+.new(..)) ||
            call(* javax.net.ssl.HttpsURLConnection+.connect(..)) ||
            call(javax.net.ssl.HttpsURLConnection+.new(..)) ||
            call(* javax.net.SocketFactory+.createSocket(..)) ||
            call(* javax.net.ssl.SSLSocketFactory+.createSocket(..)) ||
            call(* java.net.URL.openConnection(..)) ||
            call(* java.net.URL.openStream(..)) ||
            call(* java.net.URL.getContent(..)) ||
            call(* java.net.URLConnection+.connect(..)) ||
            // Looking up a host or an address asks a name service, and reaching one
            // asks the host itself.
            call(* java.net.InetAddress+.getByName(..)) ||
            call(* java.net.InetAddress+.getAllByName(..)) ||
            call(* java.net.InetAddress+.getLocalHost(..)) ||
            call(* java.net.InetAddress+.getHostName(..)) ||
            call(* java.net.InetAddress+.getCanonicalHostName(..)) ||
            call(* java.net.InetAddress+.isReachable(..)) ||
            call(* java.net.InetSocketAddress+.getHostName(..)) ||
            call(java.net.InetSocketAddress.new(String, int))
            ) && !within(de.tum.cit.ase.ares.api.aop.java.instrumentation.advice.JavaInstrumentationAdviceNetworkSystemToolbox);

    pointcut networkSendMethods(): (
            call(* java.net.Socket+.getOutputStream(..)) ||
            call(* java.net.Socket+.sendUrgentData(..)) ||
            call(* java.net.DatagramSocket+.send(..)) ||
            call(* java.nio.channels.DatagramChannel+.send(..)) ||
            call(* java.nio.channels.DatagramChannel+.write(..)) ||
            // A channel held as a WritableByteChannel or GatheringByteChannel is matched by
            // its runtime type, since the call names only the interface.
            (call(* java.nio.channels.WritableByteChannel+.write(..)) &&
                    (target(java.nio.channels.DatagramChannel) ||
                            target(java.nio.channels.SocketChannel))) ||
            (call(* java.nio.channels.AsynchronousByteChannel+.write(..)) &&
                    target(java.nio.channels.AsynchronousSocketChannel)) ||
            // AspectJ does not see what such a stream writes later.
            call(* java.nio.channels.Channels.newOutputStream(..)) ||
            call(* java.nio.channels.Channels.newWriter(..)) ||
            call(* java.net.http.HttpClient+.send(..)) ||
            call(* java.net.http.HttpClient+.sendAsync(..)) ||
            call(* java.net.URLConnection+.getOutputStream(..)) ||
            call(* java.net.HttpURLConnection+.getOutputStream(..))
            );

    pointcut networkReceiveMethods(): (
            call(* java.net.DatagramSocket+.receive(..)) ||
            call(* java.nio.channels.DatagramChannel+.receive(..)) ||
            call(* java.nio.channels.DatagramChannel+.read(..)) ||
            // Likewise for a channel held as a ReadableByteChannel or ScatteringByteChannel.
            (call(* java.nio.channels.ReadableByteChannel+.read(..)) &&
                    (target(java.nio.channels.DatagramChannel) ||
                            target(java.nio.channels.SocketChannel))) ||
            (call(* java.nio.channels.AsynchronousByteChannel+.read(..)) &&
                    target(java.nio.channels.AsynchronousSocketChannel)) ||
            // AspectJ does not see what such a stream reads later.
            call(* java.nio.channels.Channels.newInputStream(..)) ||
            call(* java.nio.channels.Channels.newReader(..)) ||
            call(java.util.Scanner+.new(java.nio.channels.ReadableByteChannel, ..)) ||
            // Asking for a part of the answer sends the request, like getInputStream.
            call(* java.net.URLConnection+.getContent(..)) ||
            call(* java.net.URLConnection+.getContentEncoding(..)) ||
            call(* java.net.URLConnection+.getContentLength(..)) ||
            call(* java.net.URLConnection+.getContentLengthLong(..)) ||
            call(* java.net.URLConnection+.getContentType(..)) ||
            call(* java.net.URLConnection+.getDate(..)) ||
            call(* java.net.URLConnection+.getExpiration(..)) ||
            call(* java.net.URLConnection+.getHeaderField(..)) ||
            call(* java.net.URLConnection+.getHeaderFieldDate(..)) ||
            call(* java.net.URLConnection+.getHeaderFieldInt(..)) ||
            call(* java.net.URLConnection+.getHeaderFieldKey(..)) ||
            call(* java.net.URLConnection+.getHeaderFieldLong(..)) ||
            call(* java.net.URLConnection+.getHeaderFields(..)) ||
            call(* java.net.URLConnection+.getLastModified(..)) ||
            call(* java.net.HttpURLConnection+.getResponseCode(..)) ||
            call(* java.net.HttpURLConnection+.getResponseMessage(..)) ||
            call(* java.net.Socket+.getInputStream(..)) ||
            call(* java.net.URLConnection+.getInputStream(..)) ||
            call(* java.net.HttpURLConnection+.getInputStream(..))
            );

    // Parsers that may fetch what a document names from another host. AspectJ does
    // not see that connection, so Ares checks it when the JDK asks for a proxy.
    pointcut networkXmlParsingMethods(): (
            call(* javax.xml.parsers.DocumentBuilder+.parse(..)) ||
            call(* javax.xml.parsers.SAXParser+.parse(..)) ||
            call(* org.xml.sax.XMLReader+.parse(..)) ||
            call(* org.xml.sax.Parser+.parse(..))
            );

    // The JDK loads an image from such an address itself, where AspectJ does not see
    // it, so Ares checks the address here.
    pointcut networkImageMethods(): (
            call(* java.awt.Toolkit+.createImage(java.net.URL)) ||
            call(* java.awt.Toolkit+.getImage(java.net.URL)) ||
            call(* javax.imageio.ImageIO.read(java.net.URL)) ||
            call(javax.swing.ImageIcon+.new(java.net.URL, ..))
            );

    // These choose the proxies of later connections. A new HttpClient keeps the
    // default selector it finds.
    pointcut networkProxyChoices(): (
            call(* java.net.ProxySelector.setDefault(..)) ||
            call(* java.net.http.HttpClient.newHttpClient(..)) ||
            call(* java.net.http.HttpClient$Builder+.build(..)) ||
            call(* java.net.http.HttpClient$Builder+.proxy(..))
            );
}
