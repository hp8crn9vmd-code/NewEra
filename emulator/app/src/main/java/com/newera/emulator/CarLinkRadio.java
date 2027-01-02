// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.wifi.SoftApConfiguration;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;

import com.newera.emulator.iccoa.Introduction;
import com.newera.emulator.iccoa.Pairing;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What a car with CarLink does before the connection: it opens a Wi-Fi network of its own, announces itself over Bluetooth
 * Low Energy, and tells the network to the phone that knows the PIN. Everything happens on the main thread.
 */
@SuppressLint("MissingPermission") // Nothing starts before missing() is empty.
final class CarLinkRadio implements Closeable {
    interface Listener {
        /** A phone can find this device now. */
        void announced();
        void log(String message);
        /** Nothing can work any more. */
        void failed(String message);
    }

    private static final UUID SUBSCRIPTION = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    /** An error of the application. Those of Bluetooth itself would make a phone begin to pair. */
    private static final int REFUSED = 0x80;
    private static final int SMALLEST_MTU = 23;

    private final Context context;
    private final Pairing pairing;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, ByteArrayOutputStream> parts = new HashMap<>();
    private final Map<String, Integer> sizes = new HashMap<>();
    /** What is still to be sent to a phone that has been let in. */
    private final Map<String, ArrayDeque<byte[]>> waiting = new HashMap<>();
    private WifiManager.LocalOnlyHotspotReservation hotspot;
    private BluetoothGattServer server;
    private BluetoothGattCharacteristic answer;
    private BluetoothLeAdvertiser advertiser;
    private byte[] network = new byte[0];
    private boolean named = true, closed;

    CarLinkRadio(Context context, Pairing pairing, Listener listener) {
        this.context = context.getApplicationContext();
        this.pairing = pairing;
        this.listener = listener;
    }

    /** The permissions that this version of Android wants and the person has not given yet. */
    static String[] missing(Context context) {
        List<String> needed = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) needed.add(Manifest.permission.NEARBY_WIFI_DEVICES);
        else {
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION);
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 31) {
            needed.add(Manifest.permission.BLUETOOTH_ADVERTISE);
            needed.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        needed.removeIf(name -> context.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED);
        return needed.toArray(new String[0]);
    }

    void start() {
        BluetoothManager bluetooth = context.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = bluetooth == null ? null : bluetooth.getAdapter();
        WifiManager wifi = context.getSystemService(WifiManager.class);
        if (adapter == null || wifi == null) {
            fail(R.string.radio_missing);
            return;
        }
        if (!adapter.isEnabled()) {
            fail(R.string.radio_bluetooth_off);
            return;
        }
        advertiser = adapter.getBluetoothLeAdvertiser();
        if (advertiser == null) {
            fail(R.string.radio_cannot_announce);
            return;
        }
        try {
            wifi.startLocalOnlyHotspot(new WifiManager.LocalOnlyHotspotCallback() {
                @Override public void onStarted(WifiManager.LocalOnlyHotspotReservation reservation) {
                    if (closed) {
                        reservation.close();
                        return;
                    }
                    hotspot = reservation;
                    if (readNetwork(reservation)) serve(bluetooth);
                    else fail(R.string.radio_no_network);
                }

                @Override public void onStopped() {
                    hotspot = null;
                    fail(R.string.radio_network_ended);
                }

                @Override public void onFailed(int reason) {
                    fail(reason == ERROR_INCOMPATIBLE_MODE ? R.string.radio_hotspot_on : R.string.radio_no_network);
                }
            }, main);
        } catch (SecurityException | IllegalStateException refused) {
            // Before Android 13 a network of one's own also needs the location switch.
            fail(Build.VERSION.SDK_INT < 33 ? R.string.radio_location_off : R.string.radio_no_network);
        }
    }

    @SuppressWarnings("deprecation") // The newer way does not exist before Android 11.
    private boolean readNetwork(WifiManager.LocalOnlyHotspotReservation reservation) {
        String name, password;
        if (Build.VERSION.SDK_INT >= 30) {
            SoftApConfiguration config = reservation.getSoftApConfiguration();
            name = config.getSsid();
            password = config.getPassphrase();
        } else {
            WifiConfiguration config = reservation.getWifiConfiguration();
            name = config == null ? null : config.SSID;
            password = config == null ? null : config.preSharedKey;
        }
        if (name == null || password == null) return false;
        network = Introduction.network(name.replaceAll("^\"(.*)\"$", "$1"), password);
        return true;
    }

    private void serve(BluetoothManager bluetooth) {
        server = bluetooth.openGattServer(context, callback);
        if (server == null) {
            fail(R.string.radio_cannot_announce);
            return;
        }
        BluetoothGattService service = new BluetoothGattService(UUID.fromString(Introduction.SERVICE), BluetoothGattService.SERVICE_TYPE_PRIMARY);
        service.addCharacteristic(new BluetoothGattCharacteristic(UUID.fromString(Introduction.CLIENT_INFO),
                BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE));
        answer = new BluetoothGattCharacteristic(UUID.fromString(Introduction.SERVER_INFO),
                BluetoothGattCharacteristic.PROPERTY_NOTIFY | BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ);
        answer.addDescriptor(new BluetoothGattDescriptor(SUBSCRIPTION, BluetoothGattDescriptor.PERMISSION_READ | BluetoothGattDescriptor.PERMISSION_WRITE));
        service.addCharacteristic(answer);
        if (!server.addService(service)) fail(R.string.radio_cannot_announce);
    }

    private void announce() {
        AdvertiseSettings settings = new AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).setConnectable(true).build();
        AdvertiseData data = new AdvertiseData.Builder().addServiceUuid(ParcelUuid.fromString(Introduction.ADVERTISED))
                .addServiceData(ParcelUuid.fromString(Introduction.TOKEN_DATA), pairing.token()).build();
        advertiser.startAdvertising(settings, data, new AdvertiseData.Builder().setIncludeDeviceName(named).build(), announcing);
    }

    private final AdvertiseCallback announcing = new AdvertiseCallback() {
        @Override public void onStartSuccess(AdvertiseSettings settings) {
            main.post(() -> { if (!closed) listener.announced(); });
        }

        @Override public void onStartFailure(int error) {
            main.post(() -> {
                if (closed) return;
                // The name of this device may be too long for one announcement. A phone finds it without one too.
                if (error == ADVERTISE_FAILED_DATA_TOO_LARGE && named) {
                    named = false;
                    announce();
                } else fail(R.string.radio_cannot_announce);
            });
        }
    };

    /** Comes on threads of Bluetooth. */
    private final BluetoothGattServerCallback callback = new BluetoothGattServerCallback() {
        @Override public void onServiceAdded(int status, BluetoothGattService service) {
            main.post(() -> {
                if (closed) return;
                if (status == BluetoothGatt.GATT_SUCCESS) announce();
                else fail(R.string.radio_cannot_announce);
            });
        }

        @Override public void onConnectionStateChange(BluetoothDevice device, int status, int state) {
            main.post(() -> {
                if (closed) return;
                forget(device);
                if (state == BluetoothProfile.STATE_CONNECTED) listener.log(context.getString(R.string.radio_phone_near));
            });
        }

        @Override public void onMtuChanged(BluetoothDevice device, int mtu) {
            main.post(() -> sizes.put(device.getAddress(), mtu));
        }

        @Override public void onCharacteristicWriteRequest(BluetoothDevice device, int request, BluetoothGattCharacteristic target,
                                                           boolean prepared, boolean wanted, int offset, byte[] value) {
            main.post(() -> {
                if (closed) return;
                ByteArrayOutputStream message = offset == 0 ? new ByteArrayOutputStream() : parts.get(device.getAddress());
                boolean fits = message != null && message.size() == offset && offset + value.length <= Introduction.MAX_BYTES;
                int status = REFUSED;
                if (fits) {
                    message.write(value, 0, value.length);
                    parts.put(device.getAddress(), message);
                    status = prepared ? BluetoothGatt.GATT_SUCCESS : judge(device);
                }
                if (wanted) server.sendResponse(device, request, status, offset, value);
                if (status == BluetoothGatt.GATT_SUCCESS && !prepared) tell(device);
            });
        }

        @Override public void onExecuteWrite(BluetoothDevice device, int request, boolean execute) {
            main.post(() -> {
                if (closed) return;
                int status = execute ? judge(device) : BluetoothGatt.GATT_SUCCESS;
                server.sendResponse(device, request, status, 0, null);
                if (execute && status == BluetoothGatt.GATT_SUCCESS) tell(device);
            });
        }

        @Override public void onCharacteristicReadRequest(BluetoothDevice device, int request, int offset, BluetoothGattCharacteristic target) {
            main.post(() -> {
                if (closed) return;
                byte[] all = waiting.containsKey(device.getAddress()) ? network : new byte[0];
                server.sendResponse(device, request, BluetoothGatt.GATT_SUCCESS, offset,
                        Arrays.copyOfRange(all, Math.min(offset, all.length), all.length));
            });
        }

        @Override public void onDescriptorWriteRequest(BluetoothDevice device, int request, BluetoothGattDescriptor descriptor,
                                                       boolean prepared, boolean wanted, int offset, byte[] value) {
            main.post(() -> { if (!closed && wanted) server.sendResponse(device, request, BluetoothGatt.GATT_SUCCESS, offset, value); });
        }

        @Override public void onNotificationSent(BluetoothDevice device, int status) {
            main.post(() -> sendNext(device));
        }
    };

    private int judge(BluetoothDevice device) {
        ByteArrayOutputStream message = parts.remove(device.getAddress());
        waiting.remove(device.getAddress());
        Introduction.Verdict verdict = message == null ? Introduction.Verdict.INVALID : Introduction.judge(message.toByteArray(), pairing);
        switch (verdict) {
            case WELCOME -> listener.log(context.getString(R.string.radio_welcome));
            case PIN_NEEDED -> listener.log(context.getString(R.string.radio_pin_needed));
            case WRONG_PIN -> listener.log(context.getString(R.string.radio_wrong_pin));
            case INVALID -> listener.log(context.getString(R.string.radio_invalid));
        }
        return verdict == Introduction.Verdict.WELCOME ? BluetoothGatt.GATT_SUCCESS : REFUSED;
    }

    /** In parts that fit one message of this connection. */
    private void tell(BluetoothDevice device) {
        int size = sizes.getOrDefault(device.getAddress(), SMALLEST_MTU) - 3;
        ArrayDeque<byte[]> left = new ArrayDeque<>();
        for (int at = 0; at < network.length; at += size) left.add(Arrays.copyOfRange(network, at, Math.min(network.length, at + size)));
        waiting.put(device.getAddress(), left);
        sendNext(device);
    }

    @SuppressWarnings("deprecation") // The newer way does not exist before Android 13.
    private void sendNext(BluetoothDevice device) {
        ArrayDeque<byte[]> left = waiting.get(device.getAddress());
        byte[] part = closed || left == null ? null : left.poll();
        if (part == null) return;
        if (Build.VERSION.SDK_INT >= 33) server.notifyCharacteristicChanged(device, answer, false, part);
        else {
            answer.setValue(part);
            server.notifyCharacteristicChanged(device, answer, false);
        }
    }

    private void forget(BluetoothDevice device) {
        parts.remove(device.getAddress());
        sizes.remove(device.getAddress());
        waiting.remove(device.getAddress());
    }

    private void fail(int message) {
        if (closed) return;
        close();
        listener.failed(context.getString(message));
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        try {
            if (advertiser != null) advertiser.stopAdvertising(announcing);
            if (server != null) server.close();
        } catch (RuntimeException off) {
            // Bluetooth has been switched off, and everything with it.
        }
        if (hotspot != null) hotspot.close();
        hotspot = null;
        waiting.clear();
        parts.clear();
    }
}
