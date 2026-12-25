// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Unpacks the picture and sound: 16-bit sizes, RTP packets (type 33), MPEG transport stream, H.264 and AAC or PCM. */
final class StreamReader {
    interface Output {
        void video(byte[] accessUnit, long milliseconds);
        void aac(byte[] frame, int rate, int channels);
        /** 48 kHz stereo, 16-bit little endian. */
        void pcm(byte[] samples);
    }

    private static final int PACKET = 188, RTP_HEADER = 12;
    private static final int H264 = 0x1b, AAC = 0x0f, LPCM = 0x83;
    private static final int MAX_UNIT = 4 * 1024 * 1024;
    private static final int[] AAC_RATES = {96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000};

    private final Output output;
    private final ByteQueue input = new ByteQueue();
    private final Map<Integer, Track> tracks = new HashMap<>();
    private int programMap = -1;
    private boolean lost;

    StreamReader(Output output) {
        this.output = output;
    }

    /** True once after picture data went missing; only a new key frame repairs the picture. */
    boolean takeLoss() {
        boolean result = lost;
        lost = false;
        return result;
    }

    void feed(byte[] data) throws IOException {
        input.add(data);
        while (input.size() >= 2) {
            int size = input.uint16(0);
            if (input.size() < 2 + size) return;
            input.take(2);
            rtp(input.take(size));
        }
    }

    private void rtp(byte[] packet) throws IOException {
        if (packet.length < RTP_HEADER || (packet[0] & 0xc0) != 0x80 || (packet[1] & 127) != 33)
            throw new IOException("The phone sent an unexpected stream format");
        int from = RTP_HEADER + (packet[0] & 15) * 4;
        for (; from + PACKET <= packet.length; from += PACKET) {
            if (packet[from] != 0x47) throw new IOException("The phone sent a damaged stream");
            transport(packet, from);
        }
    }

    private void transport(byte[] data, int at) {
        boolean start = (data[at + 1] & 0x40) != 0;
        int pid = (data[at + 1] & 31) << 8 | data[at + 2] & 255;
        int control = data[at + 3] >> 4 & 3;
        int from = at + 4, end = at + PACKET;
        boolean stuffed = false;
        if ((control & 2) != 0) {
            int length = data[from] & 255;
            stuffed = stuffed(data, from + 1, length);
            from += 1 + length;
        }
        if ((control & 1) == 0 || from >= end) return;
        if (pid == 0 || pid == programMap) {
            if (start) table(data, from + 1 + (data[from] & 255), end, pid == 0);
            return;
        }
        Track track = tracks.get(pid);
        if (track != null) track.add(data, from, end, start, data[at + 3] & 15, stuffed);
    }

    /** The last packet of a unit is padded to 188 bytes, which tells its end one frame earlier than the next start. */
    private static boolean stuffed(byte[] data, int at, int length) {
        if (length == 0) return true;
        int flags = data[at], used = 1;
        if ((flags & 0x10) != 0) used += 6;
        if ((flags & 0x08) != 0) used += 6;
        if ((flags & 0x04) != 0) used += 1;
        return flags == 0 || (flags & 3) == 0 && length > used;
    }

    /** Program association and program map tables, one packet each as Wi-Fi Display sources send them. */
    private void table(byte[] data, int at, int end, boolean association) {
        if (at + 8 > end) return;
        int stop = Math.min(end, at + 3 + ((data[at + 1] & 15) << 8 | data[at + 2] & 255) - 4);
        if (association) {
            for (int i = at + 8; i + 4 <= stop; i += 4)
                if ((data[i] | data[i + 1]) != 0) programMap = (data[i + 2] & 31) << 8 | data[i + 3] & 255;
            return;
        }
        if (at + 12 > stop) return;
        int i = at + 12 + ((data[at + 10] & 15) << 8 | data[at + 11] & 255);
        while (i + 5 <= stop) {
            int type = data[i] & 255, pid = (data[i + 1] & 31) << 8 | data[i + 2] & 255;
            Track known = tracks.get(pid);
            if ((type == H264 || type == AAC || type == LPCM) && (known == null || known.type != type)) tracks.put(pid, new Track(type));
            i += 5 + ((data[i + 3] & 15) << 8 | data[i + 4] & 255);
        }
    }

    private final class Track {
        private final int type;
        private final ByteArrayOutputStream unit = new ByteArrayOutputStream();
        private int expected;
        private int counter = -1;
        private boolean open;

        Track(int type) {
            this.type = type;
        }

        void add(byte[] data, int from, int end, boolean start, int next, boolean stuffed) {
            if (next == counter) return; // A repeated packet.
            if (counter >= 0 && next != (counter + 1 & 15)) {
                open = false;
                lost |= type == H264;
            }
            counter = next;
            if (start) {
                finish();
                open = true;
                unit.reset();
                expected = end - from >= 6 ? (data[from + 4] & 255) << 8 | data[from + 5] & 255 : 0;
                if (expected > 0) expected += 6;
            }
            if (!open) return;
            unit.write(data, from, end - from);
            if (unit.size() > MAX_UNIT) {
                open = false;
                lost |= type == H264;
            } else if (expected > 0 ? unit.size() >= expected : stuffed) finish();
        }

        private void finish() {
            if (!open) return;
            open = false;
            byte[] pes = unit.toByteArray();
            if (pes.length < 9 || pes[0] != 0 || pes[1] != 0 || pes[2] != 1) return;
            int from = 9 + (pes[8] & 255), end = expected > 0 ? Math.min(expected, pes.length) : pes.length;
            if (from >= end) return;
            switch (type) {
                case H264 -> output.video(Arrays.copyOfRange(pes, from, end), (pes[7] & 0x80) != 0 && pes.length >= 14 ? time(pes) : 0);
                case AAC -> aac(pes, from, end);
                default -> pcm(pes, from + 4, end);
            }
        }

        private void aac(byte[] pes, int from, int end) {
            while (from + 7 <= end && (pes[from] & 255) == 0xff && (pes[from + 1] & 0xf0) == 0xf0) {
                int size = (pes[from + 3] & 3) << 11 | (pes[from + 4] & 255) << 3 | (pes[from + 5] & 255) >> 5;
                int rate = pes[from + 2] >> 2 & 15, channels = (pes[from + 2] & 1) << 2 | (pes[from + 3] & 255) >> 6;
                if (size < 7 || from + size > end || rate >= AAC_RATES.length || channels == 0) return;
                output.aac(Arrays.copyOfRange(pes, from, from + size), AAC_RATES[rate], channels);
                from += size;
            }
        }

        private void pcm(byte[] pes, int from, int end) {
            if (from >= end) return;
            byte[] samples = new byte[(end - from) / 4 * 4];
            for (int i = 0; i < samples.length; i += 2) {
                samples[i] = pes[from + i + 1];
                samples[i + 1] = pes[from + i];
            }
            output.pcm(samples);
        }
    }

    private static long time(byte[] pes) {
        long ticks = (long) (pes[9] >> 1 & 7) << 30 | (pes[10] & 255) << 22 | (pes[11] & 254) << 14
                | (pes[12] & 255) << 7 | (pes[13] & 255) >> 1;
        return ticks / 90;
    }
}
