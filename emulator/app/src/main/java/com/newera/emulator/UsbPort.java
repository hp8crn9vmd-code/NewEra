package com.newera.emulator;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.hardware.usb.UsbRequest;
import android.os.SystemClock;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class UsbPort {
    static final String[] CARLIFE = {"Baidu", "CarLife", "Baidu CarLife", "1.0.0", "http://carlife.baidu.com/", "0720SerialNo."};
    private static final int GOOGLE_VENDOR = 0x18d1;
    private static final int BUFFER_SIZE = 16 * 1024;
    private static final byte[] GONE = new byte[0];
    private final UsbDeviceConnection connection;
    private final UsbInterface intf;
    private final UsbEndpoint output;
    private final UsbRequest request = new UsbRequest();
    private final BlockingQueue<byte[]> received = new ArrayBlockingQueue<>(64);
    private final Thread reader = new Thread(this::receive, "USB reader");
    private final AtomicBoolean closed = new AtomicBoolean();
    private byte[] rest = GONE;

    private UsbPort(UsbDeviceConnection connection, UsbInterface intf, UsbEndpoint input, UsbEndpoint output) throws IOException {
        this.connection = connection;
        this.intf = intf;
        this.output = output;
        if (!request.initialize(connection, input)) throw new IOException("USB reading is unavailable");
        reader.start();
    }

    static boolean isAccessory(UsbDevice device) {
        int pid = device.getProductId();
        return device.getVendorId() == GOOGLE_VENDOR && (pid == 0x2d00 || pid == 0x2d01);
    }

    static String physicalPort(UsbDevice device) {
        String path = device.getDeviceName();
        return path.substring(0, path.lastIndexOf('/') + 1);
    }

    static void startAccessory(UsbManager manager, UsbDevice device, String[] identity) throws IOException {
        UsbDeviceConnection conn = manager.openDevice(device);
        if (conn == null) throw new IOException("USB permission or opening failed");
        try {
            byte[] version = new byte[2];
            int size = conn.controlTransfer(0xc0, 51, 0, 0, version, 2, 1000);
            if (size != 2 || ((version[1] & 255) << 8 | version[0] & 255) == 0) {
                throw new IOException("The selected device does not expose Android Open Accessory");
            }
            for (int i = 0; i < identity.length; i++) {
                byte[] data = (identity[i] + "\0").getBytes(StandardCharsets.UTF_8);
                if (conn.controlTransfer(0x40, 52, 0, i, data, data.length, 1000) != data.length) {
                    throw new IOException("USB accessory identity transfer failed");
                }
            }
            if (conn.controlTransfer(0x40, 53, 0, 0, null, 0, 1000) < 0) {
                throw new IOException("The selected device refused accessory mode");
            }
        } finally {
            conn.close();
        }
    }

    static UsbPort open(UsbManager manager, UsbDevice device) throws IOException {
        if (!isAccessory(device)) throw new IOException("The selected USB device is not in accessory mode");
        UsbDeviceConnection conn = manager.openDevice(device);
        if (conn == null) throw new IOException("USB permission or opening failed");
        boolean success = false;
        try {
            for (int i = 0; i < device.getInterfaceCount(); i++) {
                UsbInterface it = device.getInterface(i);
                // Interface 1 on a composite 2d01 device belongs to ADB.
                if (it.getId() != 0) continue;
                UsbEndpoint in = null;
                UsbEndpoint out = null;
                for (int j = 0; j < it.getEndpointCount(); j++) {
                    UsbEndpoint ep = it.getEndpoint(j);
                    if (ep.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
                    if (ep.getDirection() == UsbConstants.USB_DIR_IN) in = ep;
                    else out = ep;
                }
                if (in != null && out != null && conn.claimInterface(it, false)) {
                    UsbPort port = new UsbPort(conn, it, in, out);
                    success = true;
                    return port;
                }
            }
            throw new IOException("The phone's accessory interface is unavailable");
        } finally {
            if (!success) conn.close();
        }
    }

    /** A bulk read with a timeout loses a transfer that is cut in the middle, so one request always waits without one. */
    private void receive() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(BUFFER_SIZE);
        try {
            while (true) {
                buffer.clear();
                synchronized (request) {
                    if (closed.get() || !request.queue(buffer)) break;
                }
                if (connection.requestWait() == null || closed.get()) break;
                buffer.flip();
                if (!buffer.hasRemaining()) continue;
                byte[] data = new byte[buffer.remaining()];
                buffer.get(data);
                received.put(data);
            }
            received.put(GONE);
        } catch (InterruptedException | RuntimeException stopped) {
            received.clear();
            received.offer(GONE);
        }
    }

    /** What arrived, an empty array when nothing did within the timeout, or null when the phone is gone. */
    public synchronized byte[] read(int size, int timeoutMs) {
        if (rest.length == 0) {
            byte[] data;
            try {
                data = closed.get() ? GONE : received.poll(timeoutMs, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return null;
            }
            if (data == null) return new byte[0];
            if (data == GONE) {
                received.offer(GONE);
                return null;
            }
            rest = data;
        }
        byte[] result = Arrays.copyOf(rest, Math.min(size, rest.length));
        rest = Arrays.copyOfRange(rest, result.length, rest.length);
        return result;
    }

    public void write(byte[] packet, int timeoutMs) throws IOException {
        if (closed.get() || packet.length < 16) throw new IOException("USB is closed");
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        writePart(packet, 0, 8, deadline);
        writePart(packet, 8, packet.length, deadline);
    }

    public void writeRecord(byte[] header, byte[] body, int timeoutMs) throws IOException {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        writePart(header, 0, header.length, deadline);
        writePart(body, 0, body.length, deadline);
    }

    void sendKeyboard(byte[] descriptor, byte[] reports, java.util.function.BooleanSupplier active) throws IOException {
        if (descriptor.length == 0 || descriptor.length > 128 || reports.length % 8 != 0 || reports.length > 32768) {
            throw new IOException("Invalid USB HID keyboard report");
        }
        final int id = 1;
        byte[] release = new byte[8];
        hid(54, id, descriptor.length, null);
        try {
            for (int at = 0; at < descriptor.length; at += 64) {
                hid(56, id, at, Arrays.copyOfRange(descriptor, at, Math.min(at + 64, descriptor.length)));
            }
            long prepareUntil = SystemClock.elapsedRealtime() + 800;
            while (active.getAsBoolean()) {
                try {
                    hid(57, id, 0, release);
                    break;
                } catch (IOException failure) {
                    if (SystemClock.elapsedRealtime() >= prepareUntil) throw failure;
                    SystemClock.sleep(25);
                }
            }
            for (int at = 0; at < reports.length && active.getAsBoolean(); at += 8) {
                hid(57, id, 0, Arrays.copyOfRange(reports, at, at + 8));
                hid(57, id, 0, release);
                SystemClock.sleep(10);
            }
        } finally {
            if (!closed.get()) {
                try { hid(57, id, 0, release); } catch (IOException ignored) {}
                try { hid(55, id, 0, null); } catch (IOException ignored) {}
            }
        }
    }

    private void hid(int request, int id, int index, byte[] data) throws IOException {
        int size = data == null ? 0 : data.length;
        if (closed.get() || connection.controlTransfer(0x40, request, id, index, data, size, 350) != size) {
            throw new IOException("The USB device did not accept the AOA 2.0 keyboard request");
        }
    }

    private void writePart(byte[] packet, int offset, int end, long deadline) throws IOException {
        while (offset < end) {
            int remaining = (int) (deadline - SystemClock.elapsedRealtime());
            if (remaining <= 0 || closed.get()) throw new IOException("USB write timed out");
            int count = connection.bulkTransfer(output, packet, offset, Math.min(end - offset, BUFFER_SIZE), remaining);
            if (count <= 0) throw new IOException("USB transfer failed");
            offset += count;
        }
    }

    public void close() {
        synchronized (request) {
            if (!closed.compareAndSet(false, true)) return;
            request.cancel();
        }
        reader.interrupt();
        boolean interrupted = false;
        try {
            reader.join(1000);
        } catch (InterruptedException stop) {
            interrupted = true;
        }
        // Freeing a request that is still in use would crash the app.
        if (!reader.isAlive()) request.close();
        connection.releaseInterface(intf);
        connection.close();
        if (interrupted) Thread.currentThread().interrupt();
    }
}
