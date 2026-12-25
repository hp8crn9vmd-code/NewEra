// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * CarLink's USB multiplexer. Every record is an 8-byte header (channel, size) and a body padded to at least 8 bytes.
 * Channel 1 opens and closes the others: one side offers a numbered service, the other side answers with a channel.
 */
final class Mux {
    static final int MESSAGES = 1, BYTES = 2;
    private static final int OFFER = 1, ASSIGN = 2, CLOSE = 3;
    private static final int CONTROL_CHANNEL = 1, MAX_CHANNEL = 240, SMALLEST_BODY = 8;

    interface Writer {
        /** The phone reads the header and the body separately, so they must be two USB transfers. */
        void write(byte[] header, byte[] body) throws IOException;
    }

    interface Events {
        void offered(int service) throws IOException;
        void opened(int service) throws IOException;
        void closed(int service) throws IOException;
        void received(int service, byte[] data) throws IOException;
    }

    private final Writer writer;
    private final Events events;
    private final ByteQueue input = new ByteQueue();
    private final Map<Integer, Integer> channels = new HashMap<>();
    private final Map<Integer, Integer> services = new HashMap<>();
    private boolean started;

    Mux(Writer writer, Events events) {
        this.writer = writer;
        this.events = events;
    }

    void feed(byte[] data) throws IOException {
        input.add(data);
        if (!started && !findFirstOffer()) return;
        while (input.size() >= 8) {
            int channel = input.int32(0), size = input.int32(4);
            if (channel < CONTROL_CHANNEL || channel > MAX_CHANNEL || size < 0 || size > UCarFrame.MAX_BYTES)
                throw new IOException("The phone sent damaged CarLink data. Unplug the cable and connect again");
            int padded = Math.max(SMALLEST_BODY, size);
            if (input.size() < 8 + padded) return;
            input.take(8);
            byte[] body = Arrays.copyOf(input.take(padded), size);
            if (channel == CONTROL_CHANNEL) control(body);
            else {
                Integer service;
                synchronized (this) { service = services.get(channel); }
                if (service != null) events.received(service, body);
            }
        }
    }

    /** The cable may still hold the end of an earlier connection. A phone always begins by offering a service. */
    private boolean findFirstOffer() {
        while (input.size() >= 17) {
            if (input.int32(0) == CONTROL_CHANNEL && input.int32(4) == 10 && input.int32(12) == -1 && input.uint8(16) == OFFER) {
                started = true;
                return true;
            }
            input.take(1);
        }
        return false;
    }

    private void control(byte[] body) throws IOException {
        if (body.length != 10) throw new IOException("Invalid CarLink channel message");
        ByteBuffer in = ByteBuffer.wrap(body);
        int service = in.getInt(), channel = in.getInt();
        switch (in.get()) {
            case OFFER -> events.offered(service);
            case ASSIGN -> {
                if (channel <= CONTROL_CHANNEL || channel > MAX_CHANNEL) throw new IOException("Invalid CarLink channel number");
                bind(service, channel);
                events.opened(service);
            }
            case CLOSE -> {
                synchronized (this) { services.remove(channels.remove(service)); }
                events.closed(service);
            }
            default -> throw new IOException("Invalid CarLink channel message");
        }
    }

    private synchronized void bind(int service, int channel) {
        channels.put(service, channel);
        services.put(channel, service);
    }

    void offer(int service, int kind) throws IOException {
        control(service, -1, OFFER, kind);
    }

    /** Answers a service the phone offered. The phone numbers its own channels from the top, so count from the bottom. */
    void assign(int service, int kind) throws IOException {
        int channel = CONTROL_CHANNEL + 1;
        synchronized (this) {
            while (services.containsKey(channel)) channel++;
            bind(service, channel);
        }
        control(service, channel, ASSIGN, kind);
    }

    synchronized boolean isOpen(int service) {
        return channels.containsKey(service);
    }

    private void control(int service, int channel, int role, int kind) throws IOException {
        record(CONTROL_CHANNEL, ByteBuffer.allocate(10).putInt(service).putInt(channel).put((byte) role).put((byte) kind).array());
    }

    void send(int service, byte[] data) throws IOException {
        Integer channel;
        synchronized (this) { channel = channels.get(service); }
        if (channel == null) throw new IOException("CarLink service " + service + " is not open");
        record(channel, data);
    }

    private void record(int channel, byte[] data) throws IOException {
        byte[] header = ByteBuffer.allocate(8).putInt(channel).putInt(data.length).array();
        synchronized (writer) {
            writer.write(header, data.length < SMALLEST_BODY ? Arrays.copyOf(data, SMALLEST_BODY) : data);
        }
    }

    /** The phone started over: its old channels are gone. */
    synchronized void reset() {
        channels.clear();
        services.clear();
    }
}
