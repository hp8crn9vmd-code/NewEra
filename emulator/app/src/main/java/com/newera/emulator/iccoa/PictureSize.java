// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.io.ByteArrayOutputStream;

/** The size a phone really sends, read from the H.264 sequence parameter set. */
record PictureSize(int width, int height) {
    /** Null when [unit] has no readable parameter set. */
    static PictureSize find(byte[] unit) {
        for (int i = 0; i + 4 < unit.length; i++) {
            if (unit[i] != 0 || unit[i + 1] != 0 || unit[i + 2] != 1) continue;
            int type = unit[i + 3] & 31;
            if (type == 7) {
                try {
                    return parse(payload(unit, i + 4));
                } catch (ArrayIndexOutOfBoundsException truncated) {
                    return null;
                }
            }
            if (type == 1 || type == 5) return null; // Pictures come after the parameter sets.
        }
        return null;
    }

    /** Up to the next start code, without the emulation prevention bytes. */
    private static byte[] payload(byte[] unit, int from) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int zeros = 0;
        for (int i = from; i < unit.length; i++) {
            if (zeros >= 2 && unit[i] == 1) break;
            if (zeros >= 2 && unit[i] == 3) {
                zeros = 0;
                continue;
            }
            zeros = unit[i] == 0 ? zeros + 1 : 0;
            out.write(unit[i]);
        }
        return out.toByteArray();
    }

    private static PictureSize parse(byte[] sps) {
        Bits in = new Bits(sps);
        int profile = in.bits(8);
        in.bits(16);
        in.golomb();
        int chroma = 1;
        if (profile == 100 || profile == 110 || profile == 122 || profile == 244 || profile == 44 || profile == 83
                || profile == 86 || profile == 118 || profile == 128) {
            chroma = in.golomb();
            if (chroma == 3) in.bits(1);
            in.golomb();
            in.golomb();
            in.bits(1);
            if (in.bits(1) == 1) for (int i = 0; i < (chroma == 3 ? 12 : 8); i++) if (in.bits(1) == 1) in.scaling(i < 6 ? 16 : 64);
        }
        in.golomb();
        int order = in.golomb();
        if (order == 0) in.golomb();
        else if (order == 1) {
            in.bits(1);
            in.golomb();
            in.golomb();
            for (int left = in.golomb(); left > 0; left--) in.golomb();
        }
        in.golomb();
        in.bits(1);
        int width = (in.golomb() + 1) * 16, rows = in.golomb() + 1, frames = in.bits(1);
        int height = rows * 16 * (2 - frames);
        if (frames == 0) in.bits(1);
        in.bits(1);
        if (in.bits(1) == 1) {
            int x = chroma == 1 || chroma == 2 ? 2 : 1, y = (chroma == 1 ? 2 : 1) * (2 - frames);
            width -= (in.golomb() + in.golomb()) * x;
            height -= (in.golomb() + in.golomb()) * y;
        }
        return width > 0 && height > 0 && width <= 8192 && height <= 8192 ? new PictureSize(width, height) : null;
    }

    private static final class Bits {
        private final byte[] data;
        private int at;

        Bits(byte[] data) {
            this.data = data;
        }

        int bits(int count) {
            int value = 0;
            for (; count > 0; count--, at++) value = value << 1 | data[at >> 3] >> 7 - (at & 7) & 1;
            return value;
        }

        /** Exp-Golomb. The sign of a signed value does not matter here, only its length. */
        int golomb() {
            int zeros = 0;
            while (bits(1) == 0) if (++zeros > 31) throw new ArrayIndexOutOfBoundsException();
            return (1 << zeros) - 1 + bits(zeros);
        }

        void scaling(int size) {
            int last = 8, next = 8;
            for (int i = 0; i < size; i++) {
                if (next != 0) {
                    int code = golomb();
                    next = last + ((code & 1) == 1 ? code + 1 >> 1 : -(code >> 1)) + 256 & 255;
                }
                if (next != 0) last = next;
            }
        }
    }
}
