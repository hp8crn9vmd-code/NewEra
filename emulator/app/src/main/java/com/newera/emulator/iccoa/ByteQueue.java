// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.util.Arrays;

/** Bytes that arrived but do not form a complete message yet. */
final class ByteQueue {
    private byte[] data = new byte[16384];
    private int start;
    private int end;

    void add(byte[] bytes) {
        if (data.length - end < bytes.length) {
            int size = size();
            byte[] target = size + bytes.length > data.length ? new byte[(size + bytes.length) * 2] : data;
            System.arraycopy(data, start, target, 0, size);
            data = target;
            start = 0;
            end = size;
        }
        System.arraycopy(bytes, 0, data, end, bytes.length);
        end += bytes.length;
    }

    int size() {
        return end - start;
    }

    int uint8(int at) {
        return data[start + at] & 255;
    }

    int uint16(int at) {
        return uint8(at) << 8 | uint8(at + 1);
    }

    int int32(int at) {
        return uint16(at) << 16 | uint16(at + 2);
    }

    byte[] take(int count) {
        byte[] result = Arrays.copyOfRange(data, start, start + count);
        start += count;
        return result;
    }

    void clear() {
        start = 0;
        end = 0;
    }
}
