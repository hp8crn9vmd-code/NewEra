// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * An ICCOA CarLink head unit on a USB cable: it pairs with the phone, agrees on the picture, shows it and sends touches.
 * One thread runs {@link #run}; touches, keys and key-frame requests may come from any thread.
 */
public final class HeadUnit implements Closeable {
    /** The accessory identity a phone recognizes as a CarLink car. The serial number comes from {@link Pairing}. */
    public static final String MANUFACTURER = "ICCOA", MODEL = "CarLink", DESCRIPTION = "ICCOA CarLink",
            VERSION = "1.0.0", WEBSITE = "http://www.iccoa.cn/", NAME = "NewEra Emulator";
    public static final int KEY_HOME = 3, KEY_BACK = 4;

    public interface Transport {
        /** What arrived, an empty array when nothing did within the timeout, or null when the phone is gone. */
        byte[] read(int timeoutMs) throws IOException;
        /** Two separate USB transfers: the phone reads the header first and then the body. */
        void write(byte[] header, byte[] body) throws IOException;
    }

    public record Display(int width, int height, int dpi, int fps, boolean pcm) {}

    public interface Listener {
        /** The phone may connect now. A phone that is not paired yet asks for {@code pin}. */
        void waiting(String pin);
        void paired(String phone);
        void playing();
        void picture(int width, int height, int fps);
        void video(byte[] accessUnit, long milliseconds);
        void aac(byte[] frame, int rate, int channels);
        /** 48 kHz stereo, 16-bit little endian. */
        void pcm(byte[] samples);
        void log(String message);
    }

    private static final int AUTH = 57209, CONTROL = 57219, MEDIA = 57229, SENSOR = 57239;
    private static final int RTSP = 7236, TOUCH = 4321, RTP = 15550;
    private static final int HEARTBEAT = 1, MIRROR_STATE = 7, DISCONNECT = 23, CONFIG_REQUEST = 24, CONFIG_REPLY = 25;
    private static final int READ_MS = 100, HEARTBEAT_MS = 2000, SILENCE_MS = 10_000, PLAY_MS = 30_000;
    /** Some phones refuse the picture when its channel opens right after pairing. */
    private static final int SETTLE_MS = 800;

    private final Transport transport;
    private final Pairing pairing;
    private final Display display;
    private final Listener listener;
    private final Mux mux;
    private final Set<Integer> offered = new HashSet<>();
    private final BlockingQueue<String> touches = new LinkedBlockingQueue<>(256);
    private final Thread touchThread = new Thread(this::sendTouches, "CarLink touch");
    private ByteQueue auth, control, media, sensor;
    private RtspSink rtsp;
    private StreamReader stream;
    private volatile SessionCipher cipher;
    private SessionCipher pendingCipher;
    private volatile boolean encryptTouch, live, keyFrameWanted, closed;
    private volatile PictureSize picture;
    private int sequence;
    private long confirmedAt, controlAt, heartbeatAt, heardAt;
    private String phone = "";
    private String end;

    public HeadUnit(Transport transport, Pairing pairing, Display display, Listener listener) {
        this.transport = transport;
        this.pairing = pairing;
        this.display = display;
        this.listener = listener;
        mux = new Mux(transport::write, new Mux.Events() {
            @Override public void offered(int service) throws IOException { offer(service); }
            @Override public void opened(int service) { }
            @Override public void closed(int service) { closedByPhone(service); }
            @Override public void received(int service, byte[] data) throws IOException { receive(service, data); }
        });
        startOver();
    }

    /** Serves the phone until it leaves. Returns why, or throws when the connection failed. */
    public String run() throws IOException {
        listener.waiting(pairing.pin());
        touchThread.setDaemon(true);
        touchThread.start();
        try {
            while (!closed && end == null) {
                byte[] data = transport.read(READ_MS);
                if (data == null) {
                    if (closed) break;
                    throw new IOException("The phone was unplugged");
                }
                if (data.length > 0) {
                    heardAt = now();
                    mux.feed(data);
                }
                tick();
            }
            if (end != null) return end;
            // Without this the phone keeps projecting until it notices the silence.
            if (controlAt != 0) sendControl(UCarFrame.SEND, DISCONNECT, ++sequence, new Proto());
            return "";
        } finally {
            close();
        }
    }

    @Override public void close() {
        closed = true;
        live = false;
        touchThread.interrupt();
    }

    /** {@code action} is Android's {@code MotionEvent.getAction()}; coordinates are pixels of the picture. */
    public void touch(int action, int[] ids, int[] xs, int[] ys) {
        PictureSize size = picture;
        if (!live || size == null || ids.length == 0) return;
        StringBuilder json = new StringBuilder(String.format(Locale.ROOT, "{\"type\":1,\"action\":%d,\"width\":%d,\"height\":%d,\"count\":%d",
                action, size.width(), size.height(), ids.length));
        for (int i = 0; i < ids.length; i++)
            json.append(String.format(Locale.ROOT, ",\"trackID%d\":%d,\"x%d\":%d,\"y%d\":%d", i, ids[i], i, xs[i], i, ys[i]));
        touches.offer(json.append('}').toString());
    }

    /** One press of an Android key code. */
    public void key(int code) {
        if (!live) return;
        for (int action = 0; action < 2; action++)
            touches.offer(String.format(Locale.ROOT, "{\"type\":2,\"action\":%d,\"keycode\":%d,\"metaState\":0}", action, code));
    }

    public void requestKeyFrame() {
        keyFrameWanted = true;
    }

    private void sendTouches() {
        while (!closed) {
            try {
                byte[] event = touches.take().getBytes(StandardCharsets.US_ASCII);
                SessionCipher seal = encryptTouch ? cipher : null;
                if (live) mux.send(TOUCH, seal == null ? event : seal.seal(event));
            } catch (InterruptedException finished) {
                return;
            } catch (IOException failed) {
                // The phone may be starting over, and then the next touch goes through again.
                if (live && !closed) listener.log("Touch: " + failed.getMessage());
            }
        }
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }

    /** Before the first phone, and again when the phone's app reconnects on the same cable. */
    private void startOver() {
        mux.reset();
        offered.clear();
        touches.clear();
        auth = new ByteQueue();
        control = new ByteQueue();
        media = new ByteQueue();
        sensor = new ByteQueue();
        rtsp = new RtspSink(display, RTP, TOUCH, message -> mux.send(RTSP, message));
        stream = new StreamReader(new StreamReader.Output() {
            @Override public void video(byte[] accessUnit, long milliseconds) { showVideo(accessUnit, milliseconds); }
            @Override public void aac(byte[] frame, int rate, int channels) { listener.aac(frame, rate, channels); }
            @Override public void pcm(byte[] samples) { listener.pcm(samples); }
        });
        cipher = null;
        pendingCipher = null;
        live = false;
        encryptTouch = false;
        keyFrameWanted = false;
        picture = null;
        sequence = 0;
        confirmedAt = 0;
        controlAt = 0;
    }

    private void showVideo(byte[] accessUnit, long milliseconds) {
        PictureSize size = PictureSize.find(accessUnit);
        if (size != null && !size.equals(picture)) {
            picture = size;
            listener.picture(size.width(), size.height(), rtsp.fps());
        }
        listener.video(accessUnit, milliseconds);
    }

    private void offer(int service) throws IOException {
        if (offered.contains(service) && (service == RTSP || service == CONTROL)) {
            listener.log("The phone started CarLink again");
            startOver();
            listener.waiting(pairing.pin());
        }
        if (offered.isEmpty()) {
            // Pairing first: the phone connects to it as soon as both services exist.
            mux.offer(AUTH, Mux.MESSAGES);
            mux.offer(RTP, Mux.BYTES);
        }
        offered.add(service);
        openOffered();
    }

    private void openOffered() throws IOException {
        if (cipher == null) return;
        for (int service : new int[]{CONTROL, MEDIA, SENSOR}) open(service, Mux.MESSAGES);
        if (controlAt == 0 && mux.isOpen(CONTROL)) {
            controlAt = now();
            heartbeatAt = controlAt;
        }
        if (controlAt != 0 && now() - controlAt >= SETTLE_MS) {
            open(RTSP, Mux.BYTES);
            open(TOUCH, Mux.BYTES);
        }
    }

    private void open(int service, int kind) throws IOException {
        if (offered.contains(service) && !mux.isOpen(service)) mux.assign(service, kind);
    }

    private void closedByPhone(int service) {
        if (service == RTSP || service == CONTROL) end = "The phone ended CarLink";
    }

    private void tick() throws IOException {
        if (cipher == null) return;
        openOffered();
        long now = now();
        if (controlAt != 0 && now >= heartbeatAt) {
            heartbeatAt = now + HEARTBEAT_MS;
            sendControl(UCarFrame.SEND, HEARTBEAT, ++sequence, new Proto().number(1, System.currentTimeMillis()));
        }
        if (controlAt != 0 && now - heardAt > SILENCE_MS) throw new IOException("The phone stopped answering");
        if (!live && now - confirmedAt > PLAY_MS) throw new IOException("The phone paired but did not start the picture");
        if (live && (stream.takeLoss() || keyFrameWanted)) {
            keyFrameWanted = false;
            rtsp.requestKeyFrame();
        }
    }

    private void receive(int service, byte[] data) throws IOException {
        switch (service) {
            case AUTH -> {
                auth.add(data);
                for (UCarFrame frame; (frame = UCarFrame.next(auth)) != null;) pair(frame);
            }
            case CONTROL -> {
                control.add(data);
                for (UCarFrame frame; (frame = UCarFrame.next(control)) != null;) control(frame);
            }
            case MEDIA -> acknowledge(service, media, data);
            case SENSOR -> acknowledge(service, sensor, data);
            case RTSP -> {
                rtsp.feed(data);
                encryptTouch = rtsp.encryptTouch();
                if (rtsp.ended()) end = "The phone ended CarLink";
                else if (rtsp.playing() && !live) {
                    live = true;
                    listener.playing();
                }
            }
            case RTP -> stream.feed(data);
            default -> { }
        }
    }

    private void pair(UCarFrame frame) throws IOException {
        if (frame.category() != UCarFrame.AUTH) return;
        if (frame.method() == 1) {
            Pairing.Reply reply = pairing.answer(frame, display.width() + "_" + display.height() + "_" + display.dpi());
            pendingCipher = reply.cipher();
            phone = reply.phone();
            mux.send(AUTH, reply.frame());
            switch (reply.outcome()) {
                case ACCEPTED -> { }
                case PIN_NEEDED -> listener.log("This phone is not paired yet. Enter the PIN on the phone");
                case WRONG_PIN -> listener.log("The phone sent a wrong PIN");
                case REFUSED -> listener.log("The phone sent an invalid pairing request");
            }
        } else if (frame.method() == 3 && pendingCipher != null) {
            // Proves that the phone has the same key. The address inside only matters without a cable.
            pendingCipher.open(Proto.read(frame.body()).bytes(1));
            cipher = pendingCipher;
            pendingCipher = null;
            confirmedAt = now();
            listener.paired(phone);
        }
    }

    private void control(UCarFrame frame) throws IOException {
        if (frame.type() == UCarFrame.SEND_SYNC) sendAck(CONTROL, frame);
        if (frame.category() != UCarFrame.CONTROL) return;
        byte[] body = frame.body().length == 0 ? frame.body() : cipher.open(frame.body());
        switch (frame.method()) {
            case HEARTBEAT -> {
                if (frame.type() == UCarFrame.REQUEST)
                    sendControl(UCarFrame.RESPONSE, HEARTBEAT, frame.sequence(), new Proto().number(1, System.currentTimeMillis()));
            }
            case CONFIG_REQUEST -> sendControl(UCarFrame.RESPONSE, CONFIG_REPLY, frame.sequence(), new Proto()
                    .number(2, display.width()).number(3, display.height()).number(4, display.dpi())
                    .number(5, display.width()).number(6, display.height()).number(7, display.fps())
                    .number(14, 1).text(17, "1.5.0").number(18, 1).number(21, 1).number(22, 1).number(24, display.dpi()));
            case DISCONNECT -> end = "The phone ended CarLink";
            case MIRROR_STATE -> {
                if (Proto.read(body).number(1) <= 1) end = "The phone ended CarLink";
            }
            default -> listener.log("Control message " + frame.method() + ", " + body.length + " bytes");
        }
    }

    private void acknowledge(int service, ByteQueue queue, byte[] data) throws IOException {
        queue.add(data);
        for (UCarFrame frame; (frame = UCarFrame.next(queue)) != null;)
            if (frame.type() == UCarFrame.SEND_SYNC) sendAck(service, frame);
    }

    private void sendAck(int service, UCarFrame frame) throws IOException {
        mux.send(service, UCarFrame.encode(UCarFrame.RESPONSE, UCarFrame.ACK, 0, frame.sequence(), new byte[0]));
    }

    private void sendControl(int type, int method, int number, Proto body) throws IOException {
        mux.send(CONTROL, UCarFrame.encode(type, UCarFrame.CONTROL, method, number, cipher.seal(body.encode())));
    }
}
