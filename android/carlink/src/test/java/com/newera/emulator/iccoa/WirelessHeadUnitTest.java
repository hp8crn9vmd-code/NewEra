// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import carlinkpro.End;
import carlinkpro.Grant;
import carlinkpro.PhoneCondition;
import carlinkpro.PhoneEngine;
import carlinkpro.Provision;
import carlinkpro.Route;
import carlinkpro.SessionOptions;
import carlinkpro.Stream;
import carlinkpro.TrustedDevices;
import java.io.File;
import java.io.IOException;
import java.net.BindException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import javax.crypto.spec.SecretKeySpec;
import kotlin.Unit;
import org.aionlink.iccoa.ClientInfo;
import org.aionlink.iccoa.ClientName;
import org.aionlink.iccoa.NetworkMode;
import org.aionlink.iccoa.ServerInfo;
import org.aionlink.projection.UibcEvent;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** The head unit of NewEra Emulator against the phone side of NewEra without a cable: real sockets on the protocol's own ports. */
public class WirelessHeadUnitTest {
    private static final String ID = "k3Zp9Q";
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private final List<String> events = new CopyOnWriteArrayList<>();
    private final List<byte[]> video = new CopyOnWriteArrayList<>();
    private Pairing pairing;
    private HeadUnit unit;
    private FutureTask<String> session;

    private final HeadUnit.Listener screen = new HeadUnit.Listener() {
        @Override public void waiting(String pin) { events.add("waiting " + pin); }
        @Override public void paired(String phone) { events.add("paired " + phone); }
        @Override public void playing() { events.add("playing"); }
        @Override public void picture(int width, int height, int fps) { events.add(width + "x" + height); }
        @Override public void video(byte[] unit, long time) { video.add(unit); }
        @Override public void aac(byte[] frame, int rate, int channels) { }
        @Override public void pcm(byte[] samples) { }
        @Override public void microphone(boolean on) { events.add("microphone " + on); }
        @Override public void log(String message) { events.add(message); }
    };

    private static final class Phone {
        final BlockingQueue<Stream> streams = new LinkedBlockingQueue<>();
        final List<UibcEvent> touches = new CopyOnWriteArrayList<>();
        final List<byte[]> heard = new CopyOnWriteArrayList<>();
        final List<String> notes = new CopyOnWriteArrayList<>();
        final PhoneEngine engine;
        final FutureTask<End> result;

        Phone(Function<Route, Grant> authorize) throws Exception {
            Inet4Address car = (Inet4Address) InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
            engine = new PhoneEngine(() -> new Route(car, 57209, carlinkpro.Sockets.Default.INSTANCE), authorize::apply, 0, phase -> Unit.INSTANCE,
                    event -> { touches.add(event); return Unit.INSTANCE; }, () -> Unit.INSTANCE, new SessionOptions(),
                    pcm -> { heard.add(pcm.clone()); return Unit.INSTANCE; }, step -> Unit.INSTANCE,
                    note -> { notes.add(note); return Unit.INSTANCE; }, stream -> { streams.add(stream); return Unit.INSTANCE; });
            result = new FutureTask<>(engine::run);
            new Thread(result, "phone").start();
        }

        Stream stream() throws Exception {
            Stream stream = streams.poll(15, TimeUnit.SECONDS);
            assertNotNull("No picture: " + (result.isDone() ? result.get() : "still waiting") + " " + notes, stream);
            return stream;
        }

        End end() throws Exception { return result.get(10, TimeUnit.SECONDS); }
    }

    @Before public void park() throws Exception {
        pairing = new Pairing(new File(folder.getRoot(), "pairing"));
        start();
    }

    @After public void leave() throws Exception {
        unit.close();
        session.get(5, TimeUnit.SECONDS);
    }

    private void start() throws Exception { start(Network::new); }

    private void start(Function<Channels.Events, Channels> network) throws Exception {
        int waiting = events.size();
        unit = new HeadUnit(pairing, new HeadUnit.Display(1280, 800, 160, 30, false), screen, network);
        session = new FutureTask<>(unit::run);
        new Thread(session, "head unit").start();
        await("the head unit", () -> events.size() > waiting);
    }

    private Function<Route, Grant> with(String pin) {
        return route -> new Grant(pin.getBytes(StandardCharsets.US_ASCII), ID.getBytes(StandardCharsets.US_ASCII), "Test phone");
    }

    private static void await(String what, BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 1000 && !condition.getAsBoolean(); i++) Thread.sleep(10);
        assertTrue(what, condition.getAsBoolean());
    }

    @Test(timeout = 40_000) public void pairsShowsTakesTouchesAndHearsTheDriver() throws Exception {
        assertTrue(events.contains("waiting " + pairing.wirelessPin()));
        assertTrue(pairing.wirelessPin().matches("[0-9]{6}"));
        Phone phone = new Phone(with(pairing.wirelessPin()));
        Stream stream = phone.stream();
        for (int i = 0; i < 30; i++) stream.video(HeadUnitTest.keyFrame(i * 977), i * 33_000L, true);
        await("the picture", () -> video.size() >= 29);
        for (int i = 0; i < 29; i++) assertArrayEquals("frame " + i, HeadUnitTest.keyFrame(i * 977), video.get(i));
        unit.touch(0, new int[]{0}, new int[]{640}, new int[]{360});
        await("the touch", () -> phone.touches.size() == 1);
        unit.voice(); // On a connection of its own, which may be faster.
        await("the voice button", () -> phone.touches.size() == 3);
        assertEquals(new UibcEvent.Touch(0, 1280, 720, List.of(new UibcEvent.Pointer(0, 640, 360))), phone.touches.get(0));
        assertEquals(new UibcEvent.Key(1, 84, 0), phone.touches.get(2));

        unit.microphone(new byte[640]); // Nobody has asked for it.
        assertTrue(phone.engine.microphone(true, new PhoneCondition(false, false, false)));
        await("the microphone to open", () -> events.contains("microphone true"));
        byte[] words = new byte[640];
        for (int i = 0; i < words.length; i++) words[i] = (byte) (i * 7);
        unit.microphone(words);
        await("the words", () -> !phone.heard.isEmpty());
        assertEquals(1, phone.heard.size());
        assertArrayEquals(words, phone.heard.get(0));
        phone.engine.microphone(false, new PhoneCondition(false, false, false));
        await("the microphone to close", () -> events.contains("microphone false"));

        unit.close();
        assertEquals("", session.get(5, TimeUnit.SECONDS));
        assertEquals(End.DISCONNECTED, phone.end());
    }

    /** The head unit that has just left may itself still hold the port for a moment. */
    private static ServerSocket held(int port) throws Exception {
        for (long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(3); ; Thread.sleep(10)) {
            try { return new ServerSocket(port); } catch (BindException taken) { if (System.nanoTime() > end) throw taken; }
        }
    }

    @Test(timeout = 40_000) public void waitsForAPortThatTheSessionBeforeStillHolds() throws Exception {
        leave();
        ServerSocket old = held(HeadUnit.RTP);
        new Thread(() -> {
            try { Thread.sleep(400); old.close(); } catch (Exception never) { throw new IllegalStateException(never); }
        }).start();
        start();
        new Phone(with(pairing.wirelessPin())).stream();
    }

    /** A car that leaves closes everything in the same moment, and the picture may be gone before its goodbye arrives. */
    @Test(timeout = 40_000) public void theGoodbyeCountsAlsoAfterThePictureIsGone() throws Exception {
        for (int first : new int[]{HeadUnit.RTSP, HeadUnit.RTP}) {
            leave();
            AtomicBoolean leaving = new AtomicBoolean();
            start(events -> new Parting(new Network(events), first, leaving));
            Phone phone = new Phone(with(pairing.wirelessPin()));
            Stream stream = phone.stream();
            stream.video(HeadUnitTest.keyFrame(977), 0, true);
            await("the picture", () -> events.contains("playing"));
            leaving.set(true);
            unit.close();
            for (int i = 1; i < 20 && !phone.result.isDone(); i++) {
                try { stream.video(HeadUnitTest.keyFrame(i * 977), i * 33_000L, true); } catch (Exception gone) { break; }
                Thread.sleep(10);
            }
            assertEquals("service " + first, End.DISCONNECTED, phone.end());
        }
    }

    /** Closes one connection, and says goodbye a little later. */
    private record Parting(Network network, int first, AtomicBoolean leaving) implements Channels {
        @Override public void start() throws IOException { network.start(); }
        @Override public boolean pump(int timeoutMs) throws IOException { return network.pump(timeoutMs); }
        @Override public void open(int service, int kind) throws IOException { network.open(service, kind); }
        @Override public boolean isOpen(int service) { return network.isOpen(service); }
        @Override public void send(int service, byte[] data) throws IOException {
            if (service == HeadUnit.CONTROL && leaving.compareAndSet(true, false)) {
                network.drop(first);
                try { Thread.sleep(200); } catch (InterruptedException stop) { throw new IOException(stop); }
            }
            network.send(service, data);
        }
        @Override public void reset() { network.reset(); }
        @Override public void close() { network.close(); }
    }

    /** The phone ends CarLink in the moment in which the channel for touches is opened to it. */
    private record Leaving(Network network, Runnable leave) implements Channels {
        @Override public void start() throws IOException { network.start(); }
        @Override public boolean pump(int timeoutMs) throws IOException { return network.pump(timeoutMs); }
        @Override public void open(int service, int kind) throws IOException {
            if (service == HeadUnit.TOUCH) leave.run();
            network.open(service, kind);
        }
        @Override public boolean isOpen(int service) { return network.isOpen(service); }
        @Override public void send(int service, byte[] data) throws IOException { network.send(service, data); }
        @Override public void reset() { network.reset(); }
        @Override public void close() { network.close(); }
    }

    @Test(timeout = 40_000) public void aWrongPinAndThenTheRightOne() throws Exception {
        assertEquals(End.REJECTED, new Phone(with(pairing.wirelessPin().startsWith("0") ? "999999" : "000000")).end());
        await("the reason", () -> events.contains("The phone sent a wrong PIN"));
        assertFalse(session.isDone());
        new Phone(with(pairing.wirelessPin())).stream();
        assertTrue(events.contains("The phone started CarLink again"));
    }

    @Test(timeout = 60_000) public void aKnownPhoneComesBackWithoutThePinAlsoAfterItsAppWasEnded() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(256);
        KeyPair identity = generator.generateKeyPair();
        TrustedDevices trusted = new TrustedDevices(folder.newFolder().toPath(), new SecretKeySpec(new byte[16], "AES"));
        Function<Route, Grant> authorize = route -> trusted.authorize("car", route, request -> new Provision(identity,
                ID.getBytes(StandardCharsets.US_ASCII), "Test phone",
                request.getKnown() ? null : pairing.wirelessPin().getBytes(StandardCharsets.US_ASCII), Long.MAX_VALUE));
        Phone first = new Phone(authorize);
        first.stream();
        first.engine.close();
        assertEquals("The phone ended CarLink", session.get(5, TimeUnit.SECONDS));

        // Another start of the emulator: another PIN, and the phone does not need it.
        String before = pairing.wirelessPin();
        do { pairing = new Pairing(new File(folder.getRoot(), "pairing")); } while (pairing.wirelessPin().equals(before));
        start();
        new Phone(authorize).stream();
    }

    /** The head unit was still opening the channel for touches, and called that a phone that does not answer. */
    @Test(timeout = 40_000) public void aPhoneThatLeavesWhileItsChannelsOpenHasEndedCarLink() throws Exception {
        unit.close();
        session.get(5, TimeUnit.SECONDS);
        Phone[] phone = new Phone[1];
        start(events -> new Leaving(new Network(events), () -> phone[0].engine.close()));
        phone[0] = new Phone(with(pairing.wirelessPin()));
        assertEquals("The phone ended CarLink", session.get(15, TimeUnit.SECONDS));
    }

    private byte[] introduction(String pin) {
        return new ClientInfo(new ClientName(ID, "Test phone", "Test", "NewEra"), pin, ClientInfo.HIDDEN_MAC, true, NetworkMode.ACCESS_POINT, 6).encode();
    }

    @Test public void onlyAPhoneWithThePinOrAKnownOneLearnsTheNetwork() throws Exception {
        assertEquals(Introduction.Verdict.WELCOME, Introduction.judge(introduction(pairing.wirelessPin()), pairing));
        assertEquals(Introduction.Verdict.WRONG_PIN, Introduction.judge(introduction(pairing.wirelessPin().startsWith("0") ? "999999" : "000000"), pairing));
        assertEquals(Introduction.Verdict.PIN_NEEDED, Introduction.judge(introduction(null), pairing));
        assertEquals(Introduction.Verdict.INVALID, Introduction.judge("{".getBytes(StandardCharsets.UTF_8), pairing));
        new Phone(with(pairing.wirelessPin())).stream();
        assertEquals(Introduction.Verdict.WELCOME, Introduction.judge(introduction(null), pairing));
        pairing.reset();
        assertEquals(Introduction.Verdict.PIN_NEEDED, Introduction.judge(introduction(null), pairing));
    }

    @Test public void thePhoneUnderstandsWhichNetworkItIs() throws Exception {
        ServerInfo server = ServerInfo.Companion.parse(Introduction.network("AndroidShare_1234", "a \"quoted\" word"));
        assertEquals("AndroidShare_1234", server.getSsid());
        assertEquals("a \"quoted\" word", server.getPassphrase());
        assertEquals(NetworkMode.ACCESS_POINT, server.getMode());
        assertNull(server.getMac());
        assertEquals(16, pairing.token().length);
        assertArrayEquals(pairing.token(), new Pairing(new File(folder.getRoot(), "pairing")).token());
    }
}
