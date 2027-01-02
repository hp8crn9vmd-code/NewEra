// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * CarLink over Wi-Fi. The phone comes once, to pair; then the head unit connects to the numbered ports of the phone. Only
 * the picture comes the other way again. Each connection has a thread that reads, and {@link #pump} hands everything out
 * in order on one thread.
 */
final class Network implements Channels {
    private enum Kind { CAME, DATA, ENDED }
    private record Event(Kind kind, int service, Socket socket, byte[] data) {}

    private static final int[] PHONE_SERVICES = {HeadUnit.CONTROL, HeadUnit.MEDIA, HeadUnit.SENSOR, HeadUnit.RTSP, HeadUnit.TOUCH};
    private static final int CONNECT_MS = 3000, CHUNK = 65536, WAITING_MOST = 128;
    private static final long FREE_WITHIN_MS = 3000, LEAVES_WITHIN_MS = 500;

    private final Events events;
    private final BlockingQueue<Event> arrived = new LinkedBlockingQueue<>(WAITING_MOST);
    private final Map<Integer, Socket> open = new ConcurrentHashMap<>();
    private ServerSocket door, picture;
    private InetAddress phone;
    private volatile boolean closed;

    Network(Events events) {
        this.events = events;
    }

    @Override public void start() throws IOException {
        door = listen(HeadUnit.AUTH);
        picture = listen(HeadUnit.RTP);
    }

    private ServerSocket listen(int service) throws IOException {
        ServerSocket server = bind(service);
        thread("CarLink " + service, () -> {
            try {
                while (!closed) {
                    Socket socket = server.accept();
                    if (!put(new Event(Kind.CAME, service, socket, null), socket)) quietly(socket);
                }
            } catch (IOException over) {
                // Closed, like everything else.
            }
        });
        return server;
    }

    /** The system may hold a port for a moment after the session before this one has closed it. */
    private ServerSocket bind(int service) throws IOException {
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(FREE_WITHIN_MS);
        while (true) {
            ServerSocket server = new ServerSocket();
            try {
                server.setReuseAddress(true);
                server.bind(new InetSocketAddress(service), 2);
                return server;
            } catch (IOException taken) {
                server.close();
                if (closed || System.nanoTime() > end) throw new IOException("Another app uses port " + service, taken);
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException over) {
                throw new IOException(over);
            }
        }
    }

    private static void thread(String name, Runnable work) {
        Thread thread = new Thread(work, name);
        thread.setDaemon(true);
        thread.start();
    }

    /** Waits while the head unit is behind, so that TCP slows the phone down. */
    private boolean put(Event event, Socket socket) {
        try {
            while (!closed && !socket.isClosed()) if (arrived.offer(event, 200, TimeUnit.MILLISECONDS)) return true;
        } catch (InterruptedException over) {
            Thread.currentThread().interrupt();
        }
        return false;
    }

    private void attach(int service, Socket socket) throws IOException {
        socket.setTcpNoDelay(true);
        quietly(open.put(service, socket));
        thread("CarLink reads " + service, () -> {
            byte[] buffer = new byte[CHUNK];
            try {
                for (int count; (count = socket.getInputStream().read(buffer)) >= 0;)
                    if (!put(new Event(Kind.DATA, service, socket, Arrays.copyOf(buffer, count)), socket)) return;
            } catch (IOException lost) {
                // The same as an end.
            }
            put(new Event(Kind.ENDED, service, socket, null), socket);
        });
    }

    @Override public boolean pump(int timeoutMs) throws IOException {
        Event event;
        try {
            event = arrived.poll(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            throw new IOException(interrupted);
        }
        if (event == null) return false;
        switch (event.kind) {
            case CAME -> came(event.service, event.socket);
            case DATA -> { if (open.get(event.service) == event.socket) events.received(event.service, event.data); }
            case ENDED -> {
                boolean current = open.remove(event.service, event.socket);
                quietly(event.socket);
                if (current) events.closed(event.service);
            }
        }
        return true;
    }

    private void came(int service, Socket socket) throws IOException {
        InetAddress from = socket.getInetAddress();
        if (service == HeadUnit.RTP) {
            if (from.equals(phone)) attach(service, socket);
            else quietly(socket);
            return;
        }
        // Somebody else waits until this phone has left, as in a car.
        if (isOpen(HeadUnit.CONTROL) && !from.equals(phone)) {
            quietly(socket);
            return;
        }
        phone = from;
        attach(service, socket);
        for (int port : PHONE_SERVICES) events.offered(port);
    }

    @Override public void open(int service, int kind) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(phone, service), CONNECT_MS);
        } catch (IOException refused) {
            socket.close();
            if (hasLeft()) return;
            throw new IOException("The phone did not answer on port " + service, refused);
        }
        attach(service, socket);
    }

    /** A phone that has just ended CarLink refuses too. Its other connections end then, and they say so in their turn. */
    private boolean hasLeft() throws IOException {
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(LEAVES_WITHIN_MS);
        while (true) {
            for (Event event : arrived) if (event.kind == Kind.ENDED && open.get(event.service) == event.socket) return true;
            if (closed || System.nanoTime() > end) return false;
            try {
                Thread.sleep(20);
            } catch (InterruptedException over) {
                throw new IOException(over);
            }
        }
    }

    @Override public boolean isOpen(int service) {
        return open.containsKey(service);
    }

    @Override public void send(int service, byte[] data) throws IOException {
        Socket socket = open.get(service);
        if (socket == null) throw new IOException("CarLink service " + service + " is not open");
        try {
            synchronized (socket) {
                socket.getOutputStream().write(data);
            }
        } catch (IOException lost) {
            if (!hasLeft()) throw lost;
        }
    }

    /** All but the connection on which the phone has just begun anew. */
    @Override public void reset() {
        for (int service : open.keySet()) if (service != HeadUnit.AUTH) drop(service);
    }

    @Override public void close() {
        closed = true;
        quietly(door);
        quietly(picture);
        for (int service : open.keySet()) drop(service);
    }

    void drop(int service) {
        quietly(open.remove(service));
    }

    private static void quietly(java.io.Closeable old) {
        try {
            if (old != null) old.close();
        } catch (IOException ignored) {
            // It is over in any case.
        }
    }
}
