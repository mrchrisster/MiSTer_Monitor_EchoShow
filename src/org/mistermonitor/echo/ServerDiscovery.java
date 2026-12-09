package org.mistermonitor.echo;

import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** MiSTer Monitor V1 broadcast discovery; no Android dependencies. */
public final class ServerDiscovery {
    public static final int PORT = 51234;
    private static final byte[] REQUEST = "MMON_DISCOVER_V1".getBytes(StandardCharsets.US_ASCII);
    private ServerDiscovery() {}

    public static List<String> discover() throws IOException {
        Set<InetAddress> targets = new LinkedHashSet<>();
        targets.add(InetAddress.getByName("255.255.255.255"));
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        while (interfaces != null && interfaces.hasMoreElements()) {
            NetworkInterface network = interfaces.nextElement();
            if (!network.isUp() || network.isLoopback()) continue;
            for (InterfaceAddress address : network.getInterfaceAddresses())
                if (address.getBroadcast() != null) targets.add(address.getBroadcast());
        }
        return discover(targets, PORT, 2400);
    }

    // Explicit targets and timeout allow protocol tests with a local UDP responder.
    public static List<String> discover(Set<InetAddress> targets, int port, int timeoutMs) throws IOException {
        Set<String> found = new TreeSet<>();
        long deadline = System.nanoTime() + timeoutMs * 1000000L;
        long nextSend = 0;
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            socket.setSoTimeout(200);
            while (!Thread.currentThread().isInterrupted() && System.nanoTime() < deadline) {
                long now = System.nanoTime();
                if (now >= nextSend) {
                    for (InetAddress target : targets) {
                        try { socket.send(new DatagramPacket(REQUEST, REQUEST.length, target, port)); }
                        catch (IOException ignored) { /* Other interfaces may still work. */ }
                    }
                    nextSend = now + 700000000L;
                }
                byte[] bytes = new byte[128];
                DatagramPacket reply = new DatagramPacket(bytes, bytes.length);
                try { socket.receive(reply); } catch (SocketTimeoutException timeout) { continue; }
                if (reply.getPort() != port || !(reply.getAddress() instanceof Inet4Address)) continue;
                String address = ClientPolicy.discoveryAddress(
                        new String(bytes, 0, reply.getLength(), StandardCharsets.US_ASCII), reply.getAddress().getHostAddress());
                if (address != null) found.add(address);
            }
        }
        return new ArrayList<>(found);
    }
}
