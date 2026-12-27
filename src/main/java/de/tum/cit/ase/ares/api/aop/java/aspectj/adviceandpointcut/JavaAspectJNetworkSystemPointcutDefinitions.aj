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
            call(* java.net.DatagramSocket+.send(..)) ||
            call(* java.nio.channels.DatagramChannel+.send(..)) ||
            call(* java.nio.channels.DatagramChannel+.write(..)) ||
            // A datagram channel held as a WritableByteChannel or GatheringByteChannel is
            // matched by its runtime type, since the call names only the interface.
            (call(* java.nio.channels.WritableByteChannel+.write(..)) && target(java.nio.channels.DatagramChannel)) ||
            call(* java.net.http.HttpClient+.send(..)) ||
            call(* java.net.http.HttpClient+.sendAsync(..)) ||
            call(* java.net.URLConnection+.getOutputStream(..)) ||
            call(* java.net.HttpURLConnection+.getOutputStream(..))
            );

    pointcut networkReceiveMethods(): (
            call(* java.net.DatagramSocket+.receive(..)) ||
            call(* java.nio.channels.DatagramChannel+.receive(..)) ||
            call(* java.nio.channels.DatagramChannel+.read(..)) ||
            // Likewise for a datagram channel held as a ReadableByteChannel or
            // ScatteringByteChannel.
            (call(* java.nio.channels.ReadableByteChannel+.read(..)) && target(java.nio.channels.DatagramChannel)) ||
            call(* java.net.Socket+.getInputStream(..)) ||
            call(* java.net.URLConnection+.getInputStream(..)) ||
            call(* java.net.HttpURLConnection+.getInputStream(..))
            );
}
