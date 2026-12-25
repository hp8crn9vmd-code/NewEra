package com.headswap.desk.reserve;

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
 * Scoped compatibility tunnel for Start.io's own service hostnames. The exchange answers ad
 * requests; sibling hosts under the same domain (imp, infoevent, req, adsmetadata) record
 * impressions and events, so covering only the exchange could show an ad that is never counted.
 * Android's native hostname resolver can reject a leading underscore in a CNAME, even though its
 * DNS query API returns addresses. Never use a different DNS provider, alter system DNS,
 * override user proxies/VPNs, inspect TLS, or disable certificate checks.
 */
public final class StartIoDnsCompat implements AutoCloseable {
    static final String HOST = "sdk-exchange.startappservice.com";
    private static final String DOMAIN = ".startappservice.com";
    private static final int MAX_TUNNELS = 16;
    private final ConnectivityManager manager;
    private final Network network;
    /** Addresses per hostname; only the exchange is resolved before activation. */
    private final Map<String, List<InetAddress>> addresses = new ConcurrentHashMap<>();
    private final ProxySelector previous;
    private final ServerSocket server;
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private final AtomicInteger selected = new AtomicInteger();
    private final AtomicInteger connected = new AtomicInteger();
    /** Hostname label to connected tunnels, for the local diagnostic. */
    private final Map<String, AtomicInteger> perHost = new ConcurrentSkipListMap<>();
    private final ExecutorService workers = new ThreadPoolExecutor(MAX_TUNNELS, MAX_TUNNELS, 0,
            TimeUnit.SECONDS, new SynchronousQueue<>(), r -> daemon(r, "startio-dns-tunnel"));
    private volatile boolean closed;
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

            List<InetAddress> resolved = queryConfiguredDns(net, HOST);
            if (resolved == null) return unavailable("DNS query timed out");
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

    /**
     * Public Android DNS API on the same active network. No Google/Cloudflare override.
     * Returns null on timeout, otherwise the public addresses (possibly none).
     */
    private static List<InetAddress> queryConfiguredDns(Network net, String host) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        CancellationSignal cancel = new CancellationSignal();
        List<InetAddress> resolved = new CopyOnWriteArrayList<>();
        DnsResolver.getInstance().query(net, host, DnsResolver.FLAG_EMPTY, Runnable::run,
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
            return done.await(8, TimeUnit.SECONDS) ? resolved : null;
        } finally { cancel.cancel(); }
    }

    /** System resolver first, then the configured DNS. Runs on a tunnel worker, never the UI thread. */
    private List<InetAddress> resolve(String host) throws InterruptedException {
        List<InetAddress> known = addresses.get(host);
        if (known != null) return known;
        List<InetAddress> found = new ArrayList<>();
        try {
            for (InetAddress a : network.getAllByName(host)) if (publicAddress(a)) found.add(a);
        } catch (UnknownHostException expected) { /* Same resolver failure as the exchange host. */ }
        if (found.isEmpty()) {
            List<InetAddress> queried = queryConfiguredDns(network, host);
            if (queried != null) found.addAll(queried);
        }
        if (!found.isEmpty()) addresses.put(host, found);
        return found;
    }

    private StartIoDnsCompat(ConnectivityManager manager, Network network,
                             List<InetAddress> exchange, ProxySelector previous) throws IOException {
        this.manager = manager;
        this.network = network;
        this.addresses.put(HOST, exchange);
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

    /** One label directly under Start.io's service domain, lower-cased; otherwise null. */
    static String serviceHost(String host) {
        if (host == null) return null;
        String name = host.toLowerCase(Locale.ROOT);
        if (!name.endsWith(DOMAIN)) return null;
        String label = name.substring(0, name.length() - DOMAIN.length());
        return label.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?") ? name : null;
    }

    static boolean matches(URI uri) {
        return uri != null && "https".equalsIgnoreCase(uri.getScheme())
                && serviceHost(uri.getHost()) != null && uri.getUserInfo() == null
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

    /**
     * Bounded HTTP CONNECT headers. Absolutely no requests to arbitrary destinations.
     * Returns the Start.io service hostname, or null when the request is not allowed.
     */
    static String connectHost(InputStream in) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        int tail = 0;
        for (int i = 0; i < 8192; i++) {
            int b = in.read();
            if (b < 0 || b > 127) return null;
            data.write(b);
            tail = (tail << 8) | b;
            if (tail == 0x0d0a0d0a) {
                String first = data.toString(StandardCharsets.US_ASCII.name()).split("\\r\\n", 2)[0];
                String[] parts = first.split(" ", -1);
                if (parts.length != 3 || !parts[0].equalsIgnoreCase("CONNECT") || !parts[1].endsWith(":443")
                        || !(parts[2].equalsIgnoreCase("HTTP/1.1") || parts[2].equalsIgnoreCase("HTTP/1.0")))
                    return null;
                return serviceHost(parts[1].substring(0, parts[1].length() - 4));
            }
        }
        return null;
    }

    private void tunnel(Socket client) {
        Socket remote = null;
        try {
            client.setSoTimeout(35_000);
            String host = connectHost(client.getInputStream());
            if (host == null || closed || !canUse(manager, network)) return;
            for (InetAddress address : resolve(host)) {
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
            perHost.computeIfAbsent(host.substring(0, host.length() - DOMAIN.length()),
                    key -> new AtomicInteger()).incrementAndGet();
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
        } catch (InterruptedException ended) {
            Thread.currentThread().interrupt(); // The attempt ended while resolving.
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
        return "SDK proxy selections=" + selected.get() + "; TCP tunnels=" + connected.get()
                + (perHost.isEmpty() ? "" : " " + perHost);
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
