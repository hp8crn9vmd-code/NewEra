// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.io.Closeable;
import java.io.IOException;

/** The numbered connections between head unit and phone: {@link Cable} over USB, {@link Network} over Wi-Fi. */
interface Channels extends Closeable {
    /** All of them come on the thread that calls {@link #pump}. */
    interface Events {
        /** The phone is ready for this service. Again for one it has offered before: its app began anew. */
        void offered(int service) throws IOException;
        void closed(int service) throws IOException;
        void received(int service, byte[] data) throws IOException;
    }

    default void start() throws IOException { }
    /** Hands out what arrives within the timeout. False when nothing did. */
    boolean pump(int timeoutMs) throws IOException;
    /** The phone has said its first word: what the head unit itself offers. */
    default void welcome() throws IOException { }
    void open(int service, int kind) throws IOException;
    boolean isOpen(int service);
    /** From any thread. */
    void send(int service, byte[] data) throws IOException;
    /** The phone starts over: what was open is gone. */
    void reset();
    @Override default void close() { }
}
