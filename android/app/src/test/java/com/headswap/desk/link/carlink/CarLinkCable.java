package com.headswap.desk.link.carlink;

import carlinkpro.Grant;
import carlinkpro.UsbRoute;
import carlinkpro.sdk.Endpoint;
import carlinkpro.sdk.Mode;
import carlinkpro.sdk.Routes;
import com.newera.emulator.iccoa.HeadUnit;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * An imitation USB cable between NewEra and the head unit of the emulator. As on a real one, the phone waits until the
 * head unit has taken a transfer, so a head unit that stops reading holds up the phone.
 */
final class CarLinkCable implements HeadUnit.Transport {
    private final BlockingQueue<byte[]> toCar = new SynchronousQueue<>();
    /** A new one for each time the accessory is opened. */
    private volatile BlockingQueue<byte[]> toPhone = new LinkedBlockingQueue<>();
    private final AtomicBoolean unplugged = new AtomicBoolean();
    /** The head unit is busy: it takes nothing from the cable. */
    volatile boolean busy;
    /** What the phone finds on the cable the next times it opens the accessory: the rest of an earlier connection. */
    final BlockingQueue<byte[]> leftovers = new LinkedBlockingQueue<>();
    volatile int opened;

    void unplug() {
        unplugged.set(true);
    }

    @Override public byte[] read(int timeoutMs) throws IOException {
        if (unplugged.get()) return null;
        try {
            if (busy) {
                Thread.sleep(5);
                return new byte[0];
            }
            byte[] data = toCar.poll(timeoutMs, TimeUnit.MILLISECONDS);
            return data == null ? new byte[0] : data;
        } catch (InterruptedException interrupted) {
            throw new IOException(interrupted);
        }
    }

    @Override public void write(byte[] header, byte[] body) {
        BlockingQueue<byte[]> queue = toPhone;
        queue.add(header);
        queue.add(body);
    }

    /** What {@code Routes.usb} makes of an accessory, which needs Android. */
    Endpoint endpoint(String pin) {
        Routes routes = new Routes(route -> new Grant(pin.getBytes(StandardCharsets.US_ASCII),
                "client".getBytes(StandardCharsets.US_ASCII), "Test phone"), new carlinkpro.SessionOptions());
        return routes.endpoint$carlinkpro_android(Mode.USB_ONLY, attempt -> open());
    }

    private UsbRoute open() {
        opened++;
        AtomicBoolean closed = new AtomicBoolean();
        BlockingQueue<byte[]> arriving = new LinkedBlockingQueue<>();
        byte[] leftover = leftovers.poll();
        if (leftover != null) arriving.add(leftover);
        toPhone = arriving;
        InputStream in = new InputStream() {
            @Override public int read() {
                throw new AssertionError("Reading single bytes would lose the rest of the transfer");
            }

            @Override public int read(byte[] target, int offset, int length) throws IOException {
                try {
                    while (!closed.get() && !unplugged.get()) {
                        byte[] data = arriving.poll(10, TimeUnit.MILLISECONDS);
                        if (data == null) continue;
                        int count = Math.min(length, data.length);
                        System.arraycopy(data, 0, target, offset, count);
                        return count;
                    }
                } catch (InterruptedException interrupted) {
                    throw new IOException(interrupted);
                }
                throw new IOException("Accessory closed");
            }
        };
        OutputStream out = new OutputStream() {
            @Override public void write(int value) {
                throw new AssertionError("Expected whole transfers");
            }

            @Override public void write(byte[] data, int offset, int length) throws IOException {
                byte[] transfer = Arrays.copyOfRange(data, offset, offset + length);
                try {
                    while (!closed.get() && !unplugged.get()) if (toCar.offer(transfer, 10, TimeUnit.MILLISECONDS)) return;
                } catch (InterruptedException interrupted) {
                    throw new IOException(interrupted);
                }
                throw new IOException("Accessory closed");
            }
        };
        return new UsbRoute(in, out, () -> closed.set(true));
    }
}
