import org.mistermonitor.echo.ServerDiscovery;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

public final class ServerDiscoveryTest {
    public static void main(String[] args) throws Exception {
        InetAddress local = InetAddress.getByName("127.0.0.1");
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try (DatagramSocket responder = new DatagramSocket(0, local)) {
            responder.setSoTimeout(2000);
            Thread server = new Thread(() -> {
                try {
                    DatagramPacket request = new DatagramPacket(new byte[64], 64);
                    responder.receive(request);
                    String value = new String(request.getData(), 0, request.getLength(), StandardCharsets.US_ASCII);
                    if (!value.equals("MMON_DISCOVER_V1")) throw new AssertionError("Wrong request payload");
                    for (String response : new String[]{"invalid", "MMON_SERVER_V1:0", "MMON_SERVER_V1:8081", "MMON_SERVER_V1:8081", "MMON_SERVER_V1:8082"}) {
                        byte[] bytes = response.getBytes(StandardCharsets.US_ASCII);
                        responder.send(new DatagramPacket(bytes, bytes.length, request.getAddress(), request.getPort()));
                    }
                } catch (Throwable error) { failure.set(error); }
            });
            server.start();
            List<String> found = ServerDiscovery.discover(Collections.singleton(local), responder.getLocalPort(), 500);
            server.join(2500);
            if (failure.get() != null) throw new AssertionError(failure.get());
            if (!found.equals(Arrays.asList("http://127.0.0.1:8081", "http://127.0.0.1:8082")))
                throw new AssertionError("Invalid replies or duplicates accepted: " + found);
        }
        try (DatagramSocket silent = new DatagramSocket(0, local)) {
            long start = System.nanoTime();
            if (!ServerDiscovery.discover(Collections.singleton(local), silent.getLocalPort(), 250).isEmpty())
                throw new AssertionError("Invented a server");
            if ((System.nanoTime() - start) / 1000000 > 1500) throw new AssertionError("Discovery did not time out");
        }
        Thread.currentThread().interrupt();
        try {
            if (!ServerDiscovery.discover(Collections.singleton(local), 51234, 2400).isEmpty())
                throw new AssertionError("Interrupted discovery should stop");
        } finally { Thread.interrupted(); }
        System.out.println("Passed UDP request/reply, invalid reply, duplicate, multiple-server, timeout and cancellation checks.");
    }
}
