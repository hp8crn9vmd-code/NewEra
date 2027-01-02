// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * One UCar message: a 20-byte big-endian header (total size, sequence, seconds, flags, category, method, reserved,
 * CRC-16/ARC of the first 18 bytes) and a body.
 */
record UCarFrame(int sequence, int flags, int category, int method, byte[] body) {
    static final int HEADER = 20;
    static final int MAX_BYTES = 1 << 20;
    static final int SEND = 0, REQUEST = 1, RESPONSE = 2, SEND_SYNC = 3;
    static final int CONTROL = 1, AUTH = 3, MEDIA = 4, ACK = 7;
    private static final int PROTOBUF = 1 << 1;

    int type() {
        return flags >> 3 & 3;
    }

    static byte[] encode(int type, int category, int method, int sequence, byte[] body) {
        // The head unit is source 0. Acknowledgements carry no format; everything else is protobuf.
        int flags = type << 3 | (category == ACK ? 0 : PROTOBUF);
        ByteBuffer out = ByteBuffer.allocate(HEADER + body.length);
        out.putInt(HEADER + body.length).putInt(sequence).putInt((int) (System.currentTimeMillis() / 1000));
        out.put((byte) flags).put((byte) category).putShort((short) method).putShort((short) 0);
        out.putShort((short) crc(out.array())).put(body);
        return out.array();
    }

    /** The next complete message, or null when more bytes are needed. */
    static UCarFrame next(ByteQueue input) throws IOException {
        if (input.size() < HEADER) return null;
        int total = input.int32(0);
        if (total < HEADER || total > MAX_BYTES) throw new IOException("CarLink message has an invalid size: " + total);
        if (input.size() < total) return null;
        ByteBuffer frame = ByteBuffer.wrap(input.take(total));
        if ((frame.getShort(18) & 0xffff) != crc(frame.array())) throw new IOException("CarLink message is damaged");
        byte[] body = new byte[total - HEADER];
        frame.position(HEADER);
        frame.get(body);
        return new UCarFrame(frame.getInt(4), frame.get(12) & 255, frame.get(13) & 255, frame.getShort(14) & 0xffff, body);
    }

    private static int crc(byte[] header) {
        int crc = 0;
        for (int i = 0; i < 18; i++) {
            crc ^= header[i] & 255;
            for (int bit = 0; bit < 8; bit++) crc = (crc & 1) != 0 ? crc >>> 1 ^ 0xa001 : crc >>> 1;
        }
        return crc;
    }
}
