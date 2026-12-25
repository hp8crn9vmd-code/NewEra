// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** The receiving end of the Wi-Fi Display session CarLink uses to agree on picture and sound. */
final class RtspSink {
    interface Output {
        void send(byte[] message) throws IOException;
    }

    private static final String END = "\r\n";
    private static final int MAX_MESSAGE = 65536;

    private final HeadUnit.Display display;
    private final int rtpPort, touchPort;
    private final Output output;
    private final ByteQueue input = new ByteQueue();
    private String url = "rtsp://localhost/wfd1.0/streamid=0";
    private String session = "";
    private int sequence;
    private int setup, play;
    private int fps;
    private boolean playing, ended, encryptTouch;

    RtspSink(HeadUnit.Display display, int rtpPort, int touchPort, Output output) {
        this.display = display;
        this.rtpPort = rtpPort;
        this.touchPort = touchPort;
        this.output = output;
        fps = display.fps();
    }

    boolean playing() {
        return playing;
    }

    /** The rate the phone chose. */
    int fps() {
        return fps;
    }

    boolean ended() {
        return ended;
    }

    boolean encryptTouch() {
        return encryptTouch;
    }

    void feed(byte[] data) throws IOException {
        input.add(data);
        while (true) {
            int head = headerEnd();
            if (head < 0) {
                if (input.size() > MAX_MESSAGE) throw new IOException("RTSP message is too large");
                return;
            }
            String[] lines = ascii(head, 0).split(END);
            Map<String, String> headers = new HashMap<>();
            for (String line : lines) {
                int colon = line.indexOf(':');
                if (colon > 0) headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
            }
            int length = number(headers.getOrDefault("content-length", "0"));
            if (length < 0 || length > MAX_MESSAGE) throw new IOException("RTSP message is too large");
            if (input.size() < head + length) return;
            String body = ascii(length, head);
            input.take(head + length);
            handle(lines[0], headers, body);
        }
    }

    private int headerEnd() {
        for (int i = 0; i + 4 <= input.size(); i++) if (input.int32(i) == 0x0d0a0d0a) return i + 4;
        return -1;
    }

    private String ascii(int count, int from) {
        StringBuilder text = new StringBuilder(count);
        for (int i = 0; i < count; i++) text.append((char) input.uint8(from + i));
        return text.toString();
    }

    private void handle(String first, Map<String, String> headers, String body) throws IOException {
        int number = number(headers.getOrDefault("cseq", "0"));
        if (first.startsWith("RTSP/")) {
            answered(first, number, headers);
            return;
        }
        switch (first.split(" ", 2)[0]) {
            case "OPTIONS" -> {
                reply(number, "Public: org.wfa.wfd1.0, GET_PARAMETER, SET_PARAMETER" + END, "");
                request("OPTIONS *", "Require: org.wfa.wfd1.0" + END, "");
            }
            case "GET_PARAMETER" -> reply(number, sessionHeader(), body.isBlank() ? "" : capabilities());
            case "SET_PARAMETER" -> {
                reply(number, sessionHeader(), "");
                parameters(body);
            }
            case "TEARDOWN" -> {
                reply(number, sessionHeader(), "");
                ended = true;
            }
            default -> reply(number, sessionHeader(), "");
        }
    }

    private void parameters(String body) throws IOException {
        for (String line : body.split(END)) {
            int colon = line.indexOf(':');
            if (colon <= 0) continue;
            String value = line.substring(colon + 1).trim();
            switch (line.substring(0, colon).trim()) {
                case "wfd_presentation_URL" -> {
                    String address = value.split(" ")[0];
                    if (address.startsWith("rtsp://")) url = address;
                }
                case "wfd_video_formats" -> {
                    // native, preferred mode, profile, level, then the CEA mode the phone picked.
                    String[] fields = value.split(" ");
                    if (fields.length > 4) fps = switch (fields[4]) {
                        case "00000001", "00000040" -> 60;
                        case "00000020", "00000080" -> 30;
                        default -> fps;
                    };
                }
                case "wfd_uibc_capability" -> encryptTouch = value.contains("uibc_encrypted=true");
                case "wfd_trigger_method" -> {
                    if (value.equals("SETUP"))
                        setup = request("SETUP " + url, "Transport: RTP/AVP/TCP;unicast;client_port=" + rtpPort + END, "");
                    else if (value.equals("TEARDOWN")) ended = true;
                }
                default -> { }
            }
        }
    }

    private void answered(String first, int number, Map<String, String> headers) throws IOException {
        String[] status = first.split(" ", 3);
        boolean accepted = status.length > 1 && status[1].equals("200");
        if (!accepted && (number == setup || number == play))
            throw new IOException("The phone refused the picture: " + first);
        if (number == setup && play == 0) {
            session = headers.getOrDefault("session", "").split(";")[0];
            play = request("PLAY " + url, sessionHeader(), "");
        } else if (number == play && play != 0) playing = true;
    }

    /** Asks for a picture that can be decoded on its own. */
    void requestKeyFrame() throws IOException {
        if (playing) request("SET_PARAMETER " + url, sessionHeader(), "wfd_idr_request" + END);
    }

    private String capabilities() {
        return "wfd_video_formats: 28 00 " + videoModes() + " 00000000 00000000 00 0000 0000 00 none none" + END
                + "wfd_audio_codecs: " + (display.pcm() ? "LPCM 00000002 00" : "AAC 00000001 00") + END
                + "wfd_client_rtp_ports: RTP/AVP/TCP;unicast " + rtpPort + " 0 mode=play" + END
                + "wfd_uibc_capability: input_category_list=GENERIC;generic_cap_list=Keyboard, Mouse, SingleTouch, MultiTouch;"
                + "hidc_cap_list=none;port=" + touchPort + ";uibc_encrypted=false" + END
                + "wfd_coupled_sink: none" + END
                + "wfd_content_protection: none" + END
                + "wfd_standby_resume_capability: supported" + END
                + "wfd_car_display_mode: mode=0;display=" + display.width() + ":" + display.height() + ";dpi=" + display.dpi()
                + ";fps=" + display.fps() + END;
    }

    /** Constrained Baseline, the highest H.264 level needed, and the CEA modes this display can show. */
    private String videoModes() {
        int level = 1, modes = 1 | 1 << 5; // 640x480p60 is mandatory; 1280x720p30.
        if (display.fps() >= 60) {
            level |= 2;
            modes |= 1 << 6; // 1280x720p60
        }
        if (display.width() >= 1920 || display.height() >= 1080) {
            level |= 4;
            modes |= 1 << 7; // 1920x1080p30
        }
        return String.format(Locale.ROOT, "01 %02x %08x", level, modes);
    }

    private String sessionHeader() {
        return session.isEmpty() ? "" : "Session: " + session + END;
    }

    private int request(String line, String headers, String body) throws IOException {
        int number = ++sequence;
        send(line + " RTSP/1.0" + END + "CSeq: " + number + END + headers, body);
        return number;
    }

    private void reply(int number, String headers, String body) throws IOException {
        send("RTSP/1.0 200 OK" + END + "CSeq: " + number + END + headers, body);
    }

    private void send(String head, String body) throws IOException {
        String content = body.isEmpty() ? "" : "Content-Type: text/parameters" + END + "Content-Length: " + body.length() + END;
        output.send((head + content + END + body).getBytes(StandardCharsets.US_ASCII));
    }

    private static int number(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }
}
