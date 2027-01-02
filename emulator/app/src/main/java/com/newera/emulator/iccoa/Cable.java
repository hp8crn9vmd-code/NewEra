// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.io.IOException;

/** CarLink over USB: all channels share one cable, see {@link Mux}. */
final class Cable implements Channels {
    private final HeadUnit.Transport transport;
    private final Mux mux;

    Cable(HeadUnit.Transport transport, Events events) {
        this.transport = transport;
        mux = new Mux(transport::write, events);
    }

    @Override public boolean pump(int timeoutMs) throws IOException {
        byte[] data = transport.read(timeoutMs);
        if (data == null) throw new IOException("The phone was unplugged");
        if (data.length == 0) return false;
        mux.feed(data);
        return true;
    }

    /** Pairing first: the phone connects to it as soon as both services exist. */
    @Override public void welcome() throws IOException {
        mux.offer(HeadUnit.AUTH, Mux.MESSAGES);
        mux.offer(HeadUnit.RTP, Mux.BYTES);
    }

    @Override public void open(int service, int kind) throws IOException { mux.assign(service, kind); }
    @Override public boolean isOpen(int service) { return mux.isOpen(service); }
    @Override public void send(int service, byte[] data) throws IOException { mux.send(service, data); }
    @Override public void reset() { mux.reset(); }
}
