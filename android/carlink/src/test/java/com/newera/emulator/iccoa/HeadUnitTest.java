// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import carlinkpro.End;
import carlinkpro.Grant;
import carlinkpro.PhoneEngine;
import carlinkpro.Provision;
import carlinkpro.Route;
import carlinkpro.SessionOptions;
import carlinkpro.Stream;
import carlinkpro.TrustedDevices;
import carlinkpro.UsbRoute;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import javax.crypto.spec.SecretKeySpec;
import kotlin.Unit;
import org.aionlink.projection.TsRtpStreamer;
import org.aionlink.projection.UibcEvent;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Runs the head unit of NewEra Emulator against the phone side of NewEra, over an imitation USB cable. */
public class HeadUnitTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private final Cable cable = new Cable();
    private final Screen screen = new Screen();
    private Pairing pairing;
    private HeadUnit unit;
    private FutureTask<String> session;

    /** Transfers in both directions. The phone loses whatever it does not read from a transfer, as Android's driver does. */
    private static final class Cable implements HeadUnit.Transport {
        private static final byte[] UNPLUGGED = new byte[0];
        private final BlockingQueue<byte[]> toCar = new LinkedBlockingQueue<>();
        /** A new one for each time the accessory file is opened. */
        private volatile BlockingQueue<byte[]> toPhone = new LinkedBlockingQueue<>();

        @Override public byte[] read(int timeoutMs) throws IOException {
            byte[] data = poll(toCar, timeoutMs);
            if (data == UNPLUGGED) return null;
            return data == null ? new byte[0] : data;
        }

        @Override public void write(byte[] header, byte[] body) {
            assertEquals(8, header.length);
            assertTrue(body.length >= 8);
            BlockingQueue<byte[]> queue = toPhone;
            queue.add(header);
            queue.add(body);
        }

        /** Ends the phone's app without a goodbye. */
        volatile Runnable killPhone;

        void unplug() {
            toCar.add(UNPLUGGED);
        }

        private static byte[] poll(BlockingQueue<byte[]> queue, int timeoutMs) throws IOException {
            try {
                return queue.poll(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                throw new IOException(interrupted);
            }
        }

        /** What the phone's app sees while its accessory file is open. */
        UsbRoute open() {
            BlockingQueue<byte[]> arriving = new LinkedBlockingQueue<>();
            toPhone = arriving;
            AtomicBoolean closed = new AtomicBoolean();
            killPhone = () -> closed.set(true);
            InputStream in = new InputStream() {
                @Override public int read() {
                    throw new AssertionError("Reading single bytes would lose the rest of the transfer");
                }

                @Override public int read(byte[] target, int offset, int length) throws IOException {
                    while (!closed.get()) {
                        byte[] data = poll(arriving, 20);
                        if (data == null) continue;
                        int count = Math.min(length, data.length);
                        System.arraycopy(data, 0, target, offset, count);
                        return count;
                    }
                    throw new IOException("Accessory closed");
                }
            };
            OutputStream out = new OutputStream() {
                @Override public void write(int value) {
                    throw new AssertionError("Expected whole transfers");
                }

                @Override public void write(byte[] data, int offset, int length) throws IOException {
                    if (closed.get()) throw new IOException("Accessory closed");
                    toCar.add(Arrays.copyOfRange(data, offset, offset + length));
                }
            };
            return new UsbRoute(in, out, () -> closed.set(true));
        }
    }

    private static final class Screen implements HeadUnit.Listener {
        final List<String> events = new CopyOnWriteArrayList<>();
        final List<byte[]> video = new CopyOnWriteArrayList<>();
        final List<Long> times = new CopyOnWriteArrayList<>();
        final List<byte[]> aac = new CopyOnWriteArrayList<>();
        final List<byte[]> pcm = new CopyOnWriteArrayList<>();

        @Override public void waiting(String pin) { events.add("waiting " + pin); }
        @Override public void paired(String phone) { events.add("paired " + phone); }
        @Override public void playing() { events.add("playing"); }
        @Override public void picture(int width, int height, int fps) { events.add(width + "x" + height + "p" + fps); }
        @Override public void video(byte[] unit, long time) { video.add(unit); times.add(time); }
        @Override public void aac(byte[] frame, int rate, int channels) {
            assertEquals(48000, rate);
            assertEquals(2, channels);
            aac.add(frame);
        }
        @Override public void pcm(byte[] samples) { pcm.add(samples); }
        @Override public void log(String message) { events.add(message); }

        boolean has(String event) {
            return events.contains(event);
        }
    }

    /** NewEra's side of one connection. */
    private static final class Phone {
        final BlockingQueue<Stream> streams = new LinkedBlockingQueue<>();
        final List<UibcEvent> touches = new CopyOnWriteArrayList<>();
        final AtomicInteger keyFrames = new AtomicInteger();
        final PhoneEngine engine;
        final FutureTask<End> result;

        Phone(Cable cable, Function<Route, Grant> authorize) {
            engine = new PhoneEngine(cable::open, authorize::apply, 0, phase -> Unit.INSTANCE, event -> {
                touches.add(event);
                return Unit.INSTANCE;
            }, () -> {
                keyFrames.incrementAndGet();
                return Unit.INSTANCE;
            }, new SessionOptions(), pcm -> Unit.INSTANCE, step -> Unit.INSTANCE, note -> Unit.INSTANCE, stream -> {
                streams.add(stream);
                return Unit.INSTANCE;
            });
            result = new FutureTask<>(engine::run);
            new Thread(result, "phone").start();
        }

        Stream stream() throws Exception {
            Stream stream = streams.poll(10, TimeUnit.SECONDS);
            assertNotNull("The phone did not start its picture: " + (result.isDone() ? result.get() : "still waiting"), stream);
            return stream;
        }

        boolean leftover() throws Exception {
            await("an answer", () -> !streams.isEmpty() || result.isDone());
            return streams.isEmpty() && result.get() == End.INVALID;
        }

        End end() throws Exception {
            return result.get(10, TimeUnit.SECONDS);
        }
    }

    @Before public void connect() throws Exception {
        pairing = new Pairing(new File(folder.getRoot(), "pairing"));
        start(false);
    }

    @After public void disconnect() {
        unit.close();
    }

    private void start(boolean pcm) {
        unit = new HeadUnit(cable, pairing, new HeadUnit.Display(1920, 720, 160, 30, pcm), screen);
        session = new FutureTask<>(unit::run);
        new Thread(session, "head unit").start();
    }

    private Phone phone(String pin) {
        return new Phone(cable, route -> new Grant(pin.getBytes(StandardCharsets.US_ASCII), "client".getBytes(StandardCharsets.US_ASCII), "Test phone"));
    }

    private static void await(String what, BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 1000 && !condition.getAsBoolean(); i++) Thread.sleep(10);
        assertTrue(what, condition.getAsBoolean());
    }

    static byte[] keyFrame(int size) {
        // A real 1280x720 parameter set, then a picture with bytes that must arrive unchanged.
        byte[] head = java.util.HexFormat.of().parseHex("000000016742c01fda014016ec0440000003004000000f03c60ca80000000168ce3c800000000165");
        byte[] frame = Arrays.copyOf(head, head.length + size);
        byte[] picture = new byte[size];
        new Random(size).nextBytes(picture);
        for (int i = 0; i < size; i++) frame[head.length + i] = (byte) (picture[i] | 1);
        return frame;
    }

    @Test(timeout = 30_000) public void pairsShowsThePictureAndSendsTouches() throws Exception {
        Phone phone = phone(pairing.pin());
        Stream stream = phone.stream();
        assertTrue(stream.getAac());
        assertTrue(screen.has("waiting " + pairing.pin()));
        await("pairing", () -> screen.has("paired Test phone") && screen.has("playing"));

        List<byte[]> frames = new ArrayList<>(), sounds = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            byte[] frame = keyFrame(i * 977);
            byte[] sound = Arrays.copyOf(TsRtpStreamer.Companion.adtsHeader(200 + i, 3, 2), 207 + i);
            stream.video(frame, i * 40_000L, true);
            stream.audio(sound, i * 40_000L);
            frames.add(frame);
            sounds.add(sound);
        }
        // A frame that exactly fills its last packet only ends when the next one starts.
        await("media", () -> screen.video.size() >= 39 && screen.aac.size() == 40);
        for (int i = 0; i < screen.video.size(); i++) assertArrayEquals("frame " + i, frames.get(i), screen.video.get(i));
        for (int i = 0; i < 40; i++) assertArrayEquals("sound " + i, sounds.get(i), screen.aac.get(i));
        assertEquals(40, screen.times.get(2) - screen.times.get(1));
        assertEquals(List.of("1280x720p30"), screen.events.stream().filter(event -> event.contains("x7")).toList());

        unit.touch(0, new int[]{0}, new int[]{640}, new int[]{360});
        unit.touch(0x105, new int[]{0, 1}, new int[]{640, 100}, new int[]{360, 50});
        unit.key(HeadUnit.KEY_HOME);
        await("touches", () -> phone.touches.size() == 4);
        assertEquals(List.of(
                new UibcEvent.Touch(0, 1280, 720, List.of(new UibcEvent.Pointer(0, 640, 360))),
                new UibcEvent.Touch(0x105, 1280, 720, List.of(new UibcEvent.Pointer(0, 640, 360), new UibcEvent.Pointer(1, 100, 50))),
                new UibcEvent.Key(0, 3, 0), new UibcEvent.Key(1, 3, 0)), phone.touches);

        unit.requestKeyFrame();
        await("key frame request", () -> phone.keyFrames.get() == 1);

        unit.close();
        assertEquals("", session.get(5, TimeUnit.SECONDS));
        assertEquals(End.DISCONNECTED, phone.end());
    }

    @Test(timeout = 30_000) public void playsUncompressedSound() throws Exception {
        unit.close();
        session.get(5, TimeUnit.SECONDS);
        start(true);
        Phone phone = phone(pairing.pin());
        Stream stream = phone.stream();
        assertTrue(stream.getLpcm());
        stream.video(keyFrame(100), 0, true);
        byte[] samples = new byte[480 * 4 * 3];
        new Random(1).nextBytes(samples);
        stream.pcm16Le(samples, 0);
        await("sound", () -> screen.pcm.size() == 3);
        for (int i = 0; i < 3; i++)
            assertArrayEquals(Arrays.copyOfRange(samples, i * 1920, (i + 1) * 1920), screen.pcm.get(i));
    }

    @Test(timeout = 30_000) public void aWrongPinCanBeCorrectedOnTheSameCable() throws Exception {
        String wrong = pairing.pin().startsWith("0") ? "99999999" : "00000000";
        assertEquals(End.REJECTED, phone(wrong).end());
        await("the reason", () -> screen.has("The phone sent a wrong PIN"));
        assertFalse(session.isDone());
        assertNotNull(phone(pairing.pin()).stream());
        assertTrue(screen.has("The phone started CarLink again"));
    }

    @Test(timeout = 60_000) public void aPairedPhoneReturnsWithoutThePin() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(256);
        KeyPair identity = generator.generateKeyPair();
        TrustedDevices trusted = new TrustedDevices(folder.newFolder().toPath(), new SecretKeySpec(new byte[16], "AES"));
        byte[] pin = pairing.pin().getBytes(StandardCharsets.US_ASCII);
        List<Boolean> asked = new ArrayList<>();
        Function<Route, Grant> authorize = route -> trusted.authorize("usb", route, request -> {
            asked.add(request.getKnown());
            boolean resume = request.getKnown();
            return new Provision(identity, "client".getBytes(StandardCharsets.US_ASCII), "Test phone", resume ? null : pin, Long.MAX_VALUE);
        });
        Phone first = new Phone(cable, authorize);
        first.stream();
        unit.close();
        assertEquals("", session.get(5, TimeUnit.SECONDS));
        assertEquals(End.DISCONNECTED, first.end());

        // The emulator was restarted: only its file remembers the phone.
        String before = pairing.pin();
        pairing = new Pairing(new File(folder.getRoot(), "pairing"));
        assertEquals(before, pairing.pin());
        start(false);
        Phone second = new Phone(cable, authorize);
        second.stream();
        assertEquals(List.of(false, true), asked);
        unit.close();
        assertEquals("", session.get(5, TimeUnit.SECONDS));
        second.end();

        pairing.reset();
        start(false);
        assertEquals(End.PAIR_AGAIN_REQUIRED, new Phone(cable, authorize).end());
        await("the reason", () -> screen.has("This phone is not paired yet. Enter the PIN on the phone"));
    }

    @Test(timeout = 30_000) public void servesAPhoneWhoseAppWasRestarted() throws Exception {
        Phone first = phone(pairing.pin());
        first.stream();
        await("the first picture", () -> screen.has("playing"));
        AtomicBoolean tapping = new AtomicBoolean(true);
        Thread finger = new Thread(() -> {
            while (tapping.get()) {
                unit.key(HeadUnit.KEY_BACK);
                LockSupport.parkNanos(5_000_000);
            }
        });
        finger.start();
        cable.killPhone.run();
        first.end();
        // The phone side gives up when it still meets a touch or heartbeat for the old connection; its user then taps again.
        Phone second = phone(pairing.pin());
        while (second.leftover()) second = phone(pairing.pin());
        second.stream();
        List<UibcEvent> touches = second.touches;
        await("touches", () -> !touches.isEmpty());
        tapping.set(false);
        finger.join();
        assertFalse(session.isDone());
    }

    @Test(timeout = 30_000) public void noticesAnUnpluggedCable() throws Exception {
        Phone phone = phone(pairing.pin());
        phone.stream();
        cable.unplug();
        ExecutionException error = assertThrows(ExecutionException.class, () -> session.get(5, TimeUnit.SECONDS));
        assertEquals("The phone was unplugged", error.getCause().getMessage());
        phone.engine.close();
    }

    @Test(timeout = 30_000) public void skipsTheRestOfAnEarlierConnection() throws Exception {
        cable.toCar.add(new byte[]{0, 0, 0, 1, 0, 0, 0, 10, 0, 0});
        cable.toCar.add("the end of an old picture".getBytes(StandardCharsets.US_ASCII));
        assertNotNull(phone(pairing.pin()).stream());
        cable.toCar.add(new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
        ExecutionException error = assertThrows(ExecutionException.class, () -> session.get(5, TimeUnit.SECONDS));
        assertTrue(error.getCause() instanceof IOException);
    }

    @Test public void namesItselfInTheUsbSerialNumber() {
        String[] parts = pairing.accessorySerial("Car").split(";");
        assertTrue(pairing.pin().matches("[0-9]{8}"));
        assertEquals(6, parts.length);
        assertTrue(parts[0].matches("[0-9a-f]{12}"));
        assertEquals("Car", parts[2]);
        assertEquals(pairing.pin(), parts[3]);
    }

    @Test public void aDamagedPairingFileStartsOver() throws Exception {
        File file = folder.newFile();
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(new byte[]{0, 0, 0, 1, 0, 90});
        }
        String pin = new Pairing(file).pin();
        assertEquals(pin, new Pairing(file).pin());
        assertFalse(new File(file.getPath() + ".new").exists());
    }
}
