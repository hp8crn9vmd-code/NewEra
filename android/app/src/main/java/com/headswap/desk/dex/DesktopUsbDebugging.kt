package com.headswap.desk.dex

import android.content.Context
import android.content.IntentFilter
import android.os.Build
import android.provider.Settings
import com.flyfishxu.kadb.Kadb
import com.headswap.desk.AppLog
import com.headswap.desk.link.car.CarLifeConnectionMode
import com.headswap.desk.link.car.WirelessPrefs

/** NewEra turns it on only while a person activates or taps "Allow all", and says so before. It never turns it off. */
internal object DesktopUsbDebugging {
    const val ANNOUNCEMENT = "Activating also turns on USB debugging. It restores the car screen over the cable."
    const val INSTRUCTION = "In Developer options, turn on “USB debugging” and leave it on. " +
        "It is needed to restore the desktop when the cable is connected. “Wireless debugging” is a separate setting for activation over Wi-Fi."
    const val MISSING = "“USB debugging” is off. $INSTRUCTION Pairing and permissions already granted are kept; you don't need to uninstall the app or enter a new code."

    @Volatile private var confirmation: DesktopUsbDebuggingPolicy.Confirmation? = null

    fun required(context: Context): Boolean {
        val prefs = DexPrefs(context)
        return DesktopUsbDebuggingPolicy.required(Build.VERSION.SDK_INT, prefs.useDelegated,
            prefs.desktopMode == DesktopModePolicy.SAMSUNG_DEX,
            WirelessPrefs(context).mode == CarLifeConnectionMode.WIFI)
    }

    private fun appSetting(context: Context): String? = runCatching {
        Settings.Global.getString(context.contentResolver, Settings.Global.ADB_ENABLED)
    }.getOrNull()

    private fun usbAdb(context: Context): Boolean? = runCatching {
        val usb = context.registerReceiver(null, IntentFilter("android.hardware.usb.action.USB_STATE"))
        // A disconnected/stale broadcast cannot prove that debugging is disabled.
        usb?.getBooleanExtra("adb", false)?.takeIf { usb.getBooleanExtra("connected", false) }
    }.getOrNull()

    fun state(context: Context): DesktopUsbDebuggingPolicy.State =
        DesktopUsbDebuggingPolicy.state(appSetting(context), usbAdb(context))

    fun confirmedMissing(context: Context): Boolean = required(context) &&
        confirmation?.stillMissing(appSetting(context), usbAdb(context)) == true

    /** Call only after verifying shell UID and this installation's private proof. [turnOn]: a person started this and was told. */
    fun requireEnabled(context: Context, adb: Kadb, turnOn: Boolean = false) {
        if (!required(context)) return
        fun read(command: String): String? = adb.shell(command).let { result ->
            result.output.trim().takeIf { result.exitCode == 0 && it.length <= 256 }
        }
        fun verified() = DesktopUsbDebuggingPolicy.verifiedState(read("settings get global adb_enabled"), read("getprop sys.usb.config"))
        var current = verified()
        if (turnOn && current == DesktopUsbDebuggingPolicy.State.DISABLED) {
            val result = adb.shell(DesktopUsbDebuggingPolicy.TURN_ON)
            Thread.sleep(1_000) // A phone that takes it back does so at once.
            current = verified()
            AppLog.i("Desktop USB debugging switched on by NewEra: exit=${result.exitCode} state=$current", false)
        }
        confirmation = DesktopUsbDebuggingPolicy.Confirmation(appSetting(context), current)
        AppLog.i("Desktop USB debugging preflight: state=$current", false)
        if (current == DesktopUsbDebuggingPolicy.State.DISABLED)
            throw DexAccessException(DexAccessStage.PROBE_SHELL, DexAccessReason.USB_DEBUGGING_DISABLED)
    }
}
