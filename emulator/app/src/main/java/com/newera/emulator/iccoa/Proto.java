// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** The few protobuf features CarLink messages use: varints and length-delimited fields. */
final class Proto {
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    /** Zero is the protobuf default and stays off the wire. */
    Proto number(int field, long value) {
        if (value == 0) return this;
        varint((long) field << 3);
        varint(value);
        return this;
    }

    Proto bytes(int field, byte[] value) {
        varint((long) field << 3 | 2);
        varint(value.length);
        out.write(value, 0, value.length);
        return this;
    }

    Proto text(int field, String value) {
        return bytes(field, value.getBytes(StandardCharsets.UTF_8));
    }

    byte[] encode() {
        return out.toByteArray();
    }

    private void varint(long value) {
        while ((value & ~127L) != 0) {
            out.write((int) (value & 127 | 128));
            value >>>= 7;
        }
        out.write((int) value);
    }

    static Fields read(byte[] body) throws IOException {
        Fields fields = new Fields();
        Cursor in = new Cursor(body);
        while (in.at < body.length) {
            long tag = in.varint();
            int field = (int) (tag >>> 3);
            switch ((int) (tag & 7)) {
                case 0 -> fields.numbers.put(field, in.varint());
                case 1 -> in.take(8);
                case 2 -> fields.blobs.put(field, in.take(in.varint()));
                case 5 -> in.take(4);
                default -> throw new IOException("Unsupported protobuf field");
            }
        }
        return fields;
    }

    static final class Fields {
        private final Map<Integer, Long> numbers = new HashMap<>();
        private final Map<Integer, byte[]> blobs = new HashMap<>();

        long number(int field) {
            return numbers.getOrDefault(field, 0L);
        }

        byte[] bytes(int field) {
            return blobs.getOrDefault(field, new byte[0]);
        }

        String text(int field) {
            return new String(bytes(field), StandardCharsets.UTF_8);
        }
    }

    private static final class Cursor {
        private final byte[] data;
        private int at;

        Cursor(byte[] data) {
            this.data = data;
        }

        long varint() throws IOException {
            long value = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                if (at == data.length) break;
                byte next = data[at++];
                value |= (long) (next & 127) << shift;
                if (next >= 0) return value;
            }
            throw new IOException("Invalid protobuf number");
        }

        byte[] take(long count) throws IOException {
            if (count < 0 || count > data.length - at) throw new IOException("Truncated protobuf field");
            at += (int) count;
            return Arrays.copyOfRange(data, at - (int) count, at);
        }
    }
}
