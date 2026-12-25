package com.newera.launcher.core;

/**
 * Connectivity widget: the phone's default network class and whether Android has
 * validated internet access on it. It carries no SSID, operator, address or other identifier.
 */
public final class PhoneNetwork {
    private PhoneNetwork() {}

    public enum Transport { NONE, WIFI, CELLULAR, ETHERNET, OTHER }
    public record State(Transport transport, boolean validated) {
        public static final State NONE = new State(Transport.NONE, false);
        public State {
            if (transport == null) throw new IllegalArgumentException("Transport");
            if (transport == Transport.NONE && validated) throw new IllegalArgumentException("No network cannot be validated");
        }
    }

    /**
     * Classifies the default network from its transport flags. Wi-Fi wins over cellular when
     * both are reported, matching what carries the default route on a phone.
     */
    public static State classify(boolean present, boolean wifi, boolean cellular, boolean ethernet, boolean validated) {
        if (!present) return State.NONE;
        Transport transport = wifi ? Transport.WIFI : ethernet ? Transport.ETHERNET : cellular ? Transport.CELLULAR : Transport.OTHER;
        return new State(transport, validated);
    }
}
