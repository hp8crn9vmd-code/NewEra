// SPDX-License-Identifier: GPL-3.0-or-later
package com.newera.emulator.iccoa;

import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The first words without a cable, over Bluetooth Low Energy: the phone says who it is and which PIN it was given, and gets
 * the name and password of the car's own Wi-Fi.
 */
public final class Introduction {
    /** What a phone looks for, and the service with its two characteristics. */
    public static final String ADVERTISED = "0000fcfb-0000-1000-8000-00805f9b34fb",
            SERVICE = "2abcc850-9935-4f8a-ba84-123456789100",
            CLIENT_INFO = "2abcc850-9935-4f8a-ba84-123456789101",
            SERVER_INFO = "2abcc850-9935-4f8a-ba84-123456789102",
            /** Sixteen bytes that stay the same while the Bluetooth address of the car changes. */
            TOKEN_DATA = "00000002-0000-1000-8000-00805f9b34fb";
    public static final int MAX_BYTES = 512;
    /** The car's own network. 1001 would be Wi-Fi Direct, whose address Android hides from ordinary apps. */
    private static final int OWN_NETWORK = 1002;

    /** Only a phone that is WELCOME learns the password. */
    public enum Verdict { WELCOME, PIN_NEEDED, WRONG_PIN, INVALID }

    private Introduction() {}

    public static Verdict judge(byte[] message, Pairing pairing) {
        try {
            JSONObject phone = new JSONObject(new String(message, StandardCharsets.UTF_8));
            String id = phone.optString("id");
            if (message.length > MAX_BYTES || id.isEmpty()) return Verdict.INVALID;
            String pin = phone.optString("pinCodeOrAuthentication");
            if (pin.isEmpty()) return pairing.knows(id) ? Verdict.WELCOME : Verdict.PIN_NEEDED;
            return pin.equals(pairing.wirelessPin()) ? Verdict.WELCOME : Verdict.WRONG_PIN;
        } catch (JSONException damaged) {
            return Verdict.INVALID;
        }
    }

    public static byte[] network(String name, String password) {
        try {
            return new JSONObject().put("type", OWN_NETWORK).put("ssid", name).put("psk", password).put("mac", "").put("freq", 0)
                    .toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
