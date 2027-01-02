// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import kotlin.Unit;
import org.aionlink.projection.TsRtpStreamer;
import org.junit.Test;

public class StreamReaderTest {
    private final List<byte[]> packets = new ArrayList<>();
    private final List<byte[]> video = new ArrayList<>();
    private final TsRtpStreamer phone = new TsRtpStreamer(packet -> {
        packets.add(TsRtpStreamer.Companion.tcpFrame(packet));
        return Unit.INSTANCE;
    }, 7, true, false);
    private final StreamReader reader = new StreamReader(new StreamReader.Output() {
        @Override public void video(byte[] unit, long milliseconds) { video.add(unit); }
        @Override public void aac(byte[] frame, int rate, int channels) { }
        @Override public void pcm(byte[] samples) { }
    });

    static byte[] hex(String text) {
        String digits = text.replace(" ", "");
        byte[] out = new byte[digits.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(digits.substring(i * 2, i * 2 + 2), 16);
        return out;
    }

    private static byte[] frame(int size) {
        byte[] frame = new byte[size];
        Arrays.fill(frame, (byte) size);
        return frame;
    }

    @Test public void everyFrameSizeArrivesWholeInAnyChunks() throws Exception {
        List<byte[]> sent = new ArrayList<>();
        for (int size = 1; size < 600; size++) {
            sent.add(frame(size));
            phone.onAccessUnit(sent.get(size - 1), size * 33_000L, size == 1);
        }
        phone.onAccessUnit(frame(1), 600 * 33_000L, false);
        int step = 1;
        for (byte[] packet : packets) for (int at = 0; at < packet.length; at += step = step % 700 + 13)
            reader.feed(Arrays.copyOfRange(packet, at, Math.min(packet.length, at + step % 700 + 13)));
        assertTrue(video.size() >= sent.size());
        for (int i = 0; i < sent.size(); i++) assertArrayEquals("frame " + i, sent.get(i), video.get(i));
        assertFalse(reader.takeLoss());
    }

    @Test public void aFrameIsShownAsSoonAsItsLastPacketArrives() throws Exception {
        phone.onAccessUnit(frame(5000), 0, true);
        for (byte[] packet : packets) reader.feed(packet);
        assertEquals(1, video.size());
    }

    @Test public void aMissingPacketDropsItsFrameAndIsReportedOnce() throws Exception {
        for (int i = 0; i < 3; i++) phone.onAccessUnit(frame(5000), i * 33_000L, i == 0);
        packets.remove(5);
        for (byte[] packet : packets) reader.feed(packet);
        assertEquals(2, video.size());
        assertTrue(reader.takeLoss());
        assertFalse(reader.takeLoss());
    }

    @Test public void anUnknownStreamIsAnError() {
        assertThrows(IOException.class, () -> reader.feed(new byte[]{0, 4, 1, 2, 3, 4}));
        byte[] damaged = new byte[2 + 12 + 188];
        damaged[1] = (byte) (12 + 188);
        damaged[2] = (byte) 0x80;
        damaged[3] = 33;
        assertThrows(IOException.class, () -> reader.feed(damaged));
    }

    @Test public void readsPictureSizes() {
        assertEquals(new PictureSize(1280, 720), PictureSize.find(HeadUnitTest.keyFrame(10)));
        // High profile, 1920x1080 with cropping.
        assertEquals(new PictureSize(1920, 1080), PictureSize.find(hex("000001 67640028acd940780227e5c044000003000400000300f03c60c658")));
        assertNull(PictureSize.find(hex("00000001 65 88 84 00 10")));
        assertNull(PictureSize.find(hex("00000001 67 42")));
        assertNull(PictureSize.find(new byte[0]));
    }
}
