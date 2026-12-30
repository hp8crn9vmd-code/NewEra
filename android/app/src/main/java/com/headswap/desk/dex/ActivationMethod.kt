package com.headswap.desk.dex

/** A way to obtain access, independent of the process that supplies it. */
enum class ActivationMethod(val label: String) {
    WIFI("Wi-Fi"), SHIZUKU("Shizuku"), COMPUTER("From computer"), USB_MIRROR("USB screen sharing");

    internal val usesUsbDebuggingOnly: Boolean get() = this == COMPUTER

    fun backend(profile: Int): DesktopAccessMode? = when (this) {
        WIFI -> if (profile == DesktopModePolicy.SAMSUNG_DEX) DesktopAccessMode.LEGACY_ADB else DesktopAccessMode.COMPUTER
        USB_MIRROR -> DesktopAccessMode.USB_MIRROR.takeIf { profile == DesktopModePolicy.ANDROID_DESKTOP }
        SHIZUKU -> DesktopAccessMode.SHIZUKU
        COMPUTER -> DesktopAccessMode.COMPUTER.takeUnless { profile == DesktopModePolicy.SAMSUNG_DEX }
    }

    companion object {
        fun restore(profile: Int, saved: String?, backend: DesktopAccessMode): ActivationMethod =
            entries.firstOrNull { it.name == saved && it.backend(profile) == backend }
                ?: when (backend) {
                    DesktopAccessMode.USB_MIRROR -> USB_MIRROR
                    DesktopAccessMode.SHIZUKU -> SHIZUKU
                    else -> WIFI
                }
    }
}
