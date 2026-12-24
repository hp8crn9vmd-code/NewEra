package com.newera.adslab;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.DnsResolver;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.CancellationSignal;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Scoped compatibility tunnel for the Start.io exchange hostname. Android's native
 * hostname resolver can reject a leading underscore in a CNAME, even though its DNS
 * query API returns addresses. Never use a different DNS provider, alter system DNS,
 * override user proxies/VPNs, inspect TLS, or disable certificate checks.
 */
public final class StartIoDnsCompat implements AutoCloseable {
    static final String HOST = "sdk-exchange.startappservice.com";
    private static final String AUTHORITY = HOST + ":443";
    private final ConnectivityManager manager;
    private final Network network;
    private final List<InetAddress> addresses;
    private final ProxySelector previous;
    private final ServerSocket server;
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private final AtomicInteger selected = new AtomicInteger();
    private final AtomicInteger connected = new AtomicInteger();
    private final ExecutorService workers = new ThreadPoolExecutor(4, 4, 0,
            TimeUnit.SECONDS, new SynchronousQueue<>(), r -> daemon(r, "startio-dns-tunnel"));
    private volatile boolean closed;
    private final Set<String> observedHosts = ConcurrentHashMap.newKeySet();
    private ProxySelector selector;

    public static final class Preparation {
        public final StartIoDnsCompat tunnel;
        public final String status;
        Preparation(StartIoDnsCompat tunnel, String status) {
            this.tunnel = tunnel;
            this.status = status;
        }
    }

    private static Preparation unavailable(String reason) { return new Preparation(null, reason); }

    /** Must be called off the UI thread after advertising consent and acquiring the ad lease. */
    public static Preparation prepare(Context context) {
        try {
            ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
            Network net = cm.getActiveNetwork();
            if (net == null || !canUse(cm, net)) return unavailable("Default network unavailable or user VPN/proxy");
            ProxySelector original = ProxySelector.getDefault();
            if (original != null && !original.select(URI.create("https://" + HOST + "/"))
                    .equals(Collections.singletonList(Proxy.NO_PROXY))) {
                return unavailable("Existing proxy preserved");
            }

            try {
                if (net.getAllByName(HOST).length > 0) return unavailable("System DNS works; no tunnel needed");
            } catch (UnknownHostException expected) { /* Only repair an actual resolver failure. */ }

            // Public Android DNS API on the same active network. No Google/Cloudflare override.
            CountDownLatch done = new CountDownLatch(1);
            CancellationSignal cancel = new CancellationSignal();
            List<InetAddress> resolved = new CopyOnWriteArrayList<>();
            DnsResolver.getInstance().query(net, HOST, DnsResolver.FLAG_EMPTY, Runnable::run,
                    cancel, new DnsResolver.Callback<List<InetAddress>>() {
                        @Override public void onAnswer(List<InetAddress> answer, int rcode) {
                            if (rcode == 0) {
                                for (InetAddress a : answer)
                                    if (publicAddress(a) && !resolved.contains(a) && resolved.size() < 8)
                                        resolved.add(a);
                            }
                            done.countDown();
                        }
                        @Override public void onError(DnsResolver.DnsException error) { done.countDown(); }
                    });
            try {
                if (!done.await(8, TimeUnit.SECONDS)) return unavailable("DNS query timed out");
            } finally { cancel.cancel(); }
            if (resolved.isEmpty()) return unavailable("No public address from configured DNS");
            if (!canUse(cm, net) || ProxySelector.getDefault() != original)
                return unavailable("Network or proxy changed");
            return new Preparation(new StartIoDnsCompat(cm, net, new ArrayList<>(resolved), original),
                    "System DNS failed; configured DNS returned usable addresses");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return unavailable("DNS preparation cancelled");
        } catch (IOException | RuntimeException error) {
            return unavailable("DNS preparation failed: " + error.getClass().getSimpleName());
        }
    }

    private StartIoDnsCompat(ConnectivityManager manager, Network network,
                             List<InetAddress> addresses, ProxySelector previous) throws IOException {
        this.manager = manager;
        this.network = network;
        this.addresses = addresses;
        this.previous = previous;
        // Bind to loopback only, ephemeral port, never a LAN interface.
        server = new ServerSocket(0, 4, InetAddress.getByAddress(new byte[]{127,0,0,1}));
    }

    private static boolean canUse(ConnectivityManager cm, Network network) {
        if (!network.equals(cm.getActiveNetwork()) || cm.getDefaultProxy() != null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
    }

    static boolean matches(URI uri) {
        return uri != null && "https".equalsIgnoreCase(uri.getScheme())
                && HOST.equalsIgnoreCase(uri.getHost()) && uri.getUserInfo() == null
                && (uri.getPort() == -1 || uri.getPort() == 443);
    }

    /** Install only immediately before SDK initialization; restore on every attempt exit. */
    public boolean activate() {
        if (closed || ProxySelector.getDefault() != previous || !canUse(manager, network)) {
            close();
            return false;
        }
        try {
            Proxy local = new Proxy(Proxy.Type.HTTP,
                    new InetSocketAddress(server.getInetAddress(), server.getLocalPort()));
            selector = new ProxySelector() {
                @Override public List<Proxy> select(URI uri) {
                    if (!closed && uri != null && uri.getHost() != null && observedHosts.size() < 32) observedHosts.add(uri.getHost());
                    if (!closed && matches(uri) && canUse(manager, network)) {
                        selected.incrementAndGet();
                        return Collections.singletonList(local);
                    }
                    return previous == null ? Collections.singletonList(Proxy.NO_PROXY) : previous.select(uri);
                }
                @Override public void connectFailed(URI uri, SocketAddress address, IOException error) {
                    if (!local.address().equals(address) && previous != null)
                        previous.connectFailed(uri, address, error);
                }
            };
            ProxySelector.setDefault(selector);
            daemon(this::accept, "startio-dns-accept").start();
            return true;
        } catch (RuntimeException error) {
            close();
            return false;
        }
    }

    private static Thread daemon(Runnable action, String name) {
        Thread thread = new Thread(action, name);
        thread.setDaemon(true);
        return thread;
    }

    private void accept() {
        while (!closed) {
            Socket client;
            try { client = server.accept(); }
            catch (IOException error) { return; }
            try {
                track(client);
                workers.execute(() -> tunnel(client));
            } catch (IOException | RejectedExecutionException error) { drop(client); }
        }
    }

    private void track(Socket socket) throws IOException {
        sockets.add(socket);
        if (closed) {
            drop(socket);
            throw new SocketException("Attempt ended");
        }
    }

    private void drop(Socket socket) {
        if (socket != null) {
            sockets.remove(socket);
            try { socket.close(); } catch (IOException ignored) {}
        }
    }

    /** Bounded HTTP CONNECT headers. Absolutely no requests to arbitrary destinations. */
    static boolean validConnect(InputStream in) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int tail = 0;
        for (int i = 0; i < 8192; i++) {
            int b = in.read();
            if (b < 0 || b > 127) return false;
            data.write(b);
            tail = (tail << 8) | b;
            if (tail == 0x0d0a0d0a) {
                String first = data.toString(StandardCharsets.US_ASCII.name()).split("\\r\\n", 2)[0];
                return first.equalsIgnoreCase("CONNECT " + AUTHORITY + " HTTP/1.1")
                        || first.equalsIgnoreCase("CONNECT " + AUTHORITY + " HTTP/1.0");
            }
        }
        return false;
    }

    private void tunnel(Socket client) {
        Socket remote = null;
        try {
            client.setSoTimeout(35_000);
            if (!validConnect(client.getInputStream()) || closed || !canUse(manager, network)) return;
            for (InetAddress address : addresses) {
                if (closed || !canUse(manager, network)) return;
                Socket candidate = network.getSocketFactory().createSocket();
                try {
                    track(candidate);
                    candidate.connect(new InetSocketAddress(address, 443), 3_000);
                    remote = candidate;
                    break;
                } catch (IOException error) { drop(candidate); }
            }
            if (remote == null) return;
            remote.setSoTimeout(35_000);
            client.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n"
                    .getBytes(StandardCharsets.US_ASCII));
            client.getOutputStream().flush();
            connected.incrementAndGet();
            // The SDK starts its original HTTPS session through this byte tunnel. Its
            // hostname/SNI and platform trust manager remain unchanged.
            final Socket upstream = remote;
            Thread outbound = daemon(() -> {
                try { pump(client, upstream); }
                catch (IOException ignored) {}
                finally { drop(client); drop(upstream); }
            }, "startio-dns-upload");
            outbound.start();
            pump(upstream, client);
        } catch (IOException | RuntimeException ignored) {
            // Diagnostics record counts, not identifiers, URLs, payloads, or addresses.
        } finally { drop(client); drop(remote); }
    }

    private static void pump(Socket from, Socket to) throws IOException {
        InputStream input = from.getInputStream();
        OutputStream output = to.getOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = input.read(buffer)) != -1) { output.write(buffer, 0, n); output.flush(); }
    }

    /** Fail closed on loopback/private/link-local/reserved answers. */
    static boolean publicAddress(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) return false;
        byte[] bytes = a.getAddress();
        int first = bytes[0] & 255, second = bytes[1] & 255;
        if (bytes.length == 16)
            return (first & 0xe0) == 0x20 &&
                    !(first == 0x20 && second == 1 && (bytes[2]&255) == 0x0d && (bytes[3]&255) == 0xb8);
        if (bytes.length != 4) return false;
        int third = bytes[2] & 255;
        return first > 0 && first < 224 && first != 10 && first != 127 &&
                !(first == 100 && second >= 64 && second <= 127) &&
                !(first == 169 && second == 254) &&
                !(first == 172 && second >= 16 && second <= 31) &&
                !(first == 192 && (second == 168 || (second == 0 && (third == 0 || third == 2)))) &&
                !(first == 198 && (second == 18 || second == 19 || (second == 51 && third == 100))) &&
                !(first == 203 && second == 0 && third == 113);
    }

    public String evidence() {
        return "SDK proxy selections=" + selected.get() + "; TCP tunnels=" + connected.get() + "; observed hosts=" + new java.util.TreeSet<>(observedHosts);
    }

    @Override public void close() {
        closed = true;
        if (selector != null && ProxySelector.getDefault() == selector) {
            try { ProxySelector.setDefault(previous); } catch (RuntimeException ignored) {}
        }
        try { server.close(); } catch (IOException ignored) {}
        for (Socket socket : sockets) drop(socket);
        workers.shutdownNow();
    }
}
