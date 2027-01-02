// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.aionlink.projection.CarDisplayMode;
import org.aionlink.projection.WfdFormats;
import org.junit.Test;

public class RtspSinkTest {
    private final List<String> sent = new ArrayList<>();

    private RtspSink sink(int width, int height, int fps) {
        return new RtspSink(new HeadUnit.Display(width, height, 160, fps, false), 15550, 4321,
                message -> sent.add(new String(message, StandardCharsets.US_ASCII)));
    }

    private void receive(RtspSink sink, String head, String body) throws IOException {
        sent.clear();
        String text = head + "\r\n" + (body.isEmpty() ? "" : "Content-Length: " + body.length() + "\r\n") + "\r\n" + body;
        // Bytes arrive in any pieces.
        for (byte value : text.getBytes(StandardCharsets.US_ASCII)) sink.feed(new byte[]{value});
    }

    private String capability(int width, int height, int fps, String name) throws IOException {
        receive(sink(width, height, fps), "GET_PARAMETER rtsp://localhost/wfd1.0 RTSP/1.0\r\nCSeq: 2", name + "\r\n");
        for (String line : sent.get(0).split("\r\n")) if (line.startsWith(name + ":")) return line.substring(name.length() + 1).trim();
        throw new AssertionError(name);
    }

    @Test public void offersOnlyWhatTheDisplayCanShow() throws Exception {
        WfdFormats formats = WfdFormats.INSTANCE;
        assertEquals("1280x720p30", mode(800, 480, 30, WfdFormats.Preference.FULL_HD));
        assertEquals("1920x1080p30", mode(1920, 720, 30, WfdFormats.Preference.FULL_HD));
        assertEquals("1280x720p30", mode(1920, 720, 30, WfdFormats.Preference.HIGH_FRAME_RATE));
        assertEquals("1280x720p60", mode(1280, 720, 60, WfdFormats.Preference.HIGH_FRAME_RATE));
        assertEquals(new CarDisplayMode(0, 1920, 720, 160, 60),
                formats.parseCarDisplayMode(capability(1920, 720, 60, "wfd_car_display_mode")));
        assertTrue(formats.sinkSupportsUibc(capability(1920, 720, 60, "wfd_uibc_capability")));
        assertTrue(formats.clientRtpPorts(capability(1920, 720, 60, "wfd_client_rtp_ports")).getTcp());
    }

    private String mode(int width, int height, int fps, WfdFormats.Preference preference) throws IOException {
        var mode = WfdFormats.INSTANCE.chooseVideo(capability(width, height, fps, "wfd_video_formats"), preference);
        return mode.getWidth() + "x" + mode.getHeight() + "p" + mode.getFps();
    }

    @Test public void followsThePhoneToPlayAndTeardown() throws Exception {
        RtspSink sink = sink(1280, 720, 30);
        receive(sink, "SET_PARAMETER rtsp://localhost/wfd1.0 RTSP/1.0\r\nCSeq: 3",
                "wfd_video_formats: 00 00 01 02 00000040 00000000 00000000 00 0000 0000 00 none none\r\nwfd_presentation_URL: rtsp://10.0.0.1/wfd1.0/streamid=0 none\r\nwfd_uibc_capability: port=4321;uibc_encrypted=true\r\n");
        assertTrue(sink.encryptTouch());
        assertEquals(60, sink.fps());
        receive(sink, "SET_PARAMETER rtsp://localhost/wfd1.0 RTSP/1.0\r\nCSeq: 4", "wfd_trigger_method: SETUP\r\n");
        assertEquals("RTSP/1.0 200 OK\r\nCSeq: 4\r\n\r\n", sent.get(0));
        assertEquals("SETUP rtsp://10.0.0.1/wfd1.0/streamid=0 RTSP/1.0\r\nCSeq: 1\r\n"
                + "Transport: RTP/AVP/TCP;unicast;client_port=15550\r\n\r\n", sent.get(1));
        receive(sink, "RTSP/1.0 200 OK\r\nCSeq: 1\r\nSession: 77;timeout=30", "");
        assertTrue(sent.get(0).startsWith("PLAY rtsp://10.0.0.1/wfd1.0/streamid=0 RTSP/1.0\r\nCSeq: 2\r\nSession: 77\r\n"));
        assertFalse(sink.playing());
        receive(sink, "RTSP/1.0 200 OK\r\nCSeq: 2\r\nSession: 77", "");
        assertTrue(sink.playing());
        sink.requestKeyFrame();
        assertTrue(sent.get(0).endsWith("Content-Length: 17\r\n\r\nwfd_idr_request\r\n"));
        receive(sink, "SET_PARAMETER rtsp://localhost/wfd1.0 RTSP/1.0\r\nCSeq: 5", "wfd_trigger_method: TEARDOWN\r\n");
        assertTrue(sink.ended());
    }

    @Test public void reportsARefusedPicture() throws Exception {
        RtspSink sink = sink(1280, 720, 30);
        receive(sink, "SET_PARAMETER rtsp://localhost/wfd1.0 RTSP/1.0\r\nCSeq: 4", "wfd_trigger_method: SETUP\r\n");
        IOException error = assertThrows(IOException.class, () -> receive(sink, "RTSP/1.0 403 Forbidden\r\nCSeq: 1", ""));
        assertEquals("The phone refused the picture: RTSP/1.0 403 Forbidden", error.getMessage());
    }
}
