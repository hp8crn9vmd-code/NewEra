package com.headswap.desk.link.carlink

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Build
import carlinkpro.sdk.Endpoint
import carlinkpro.sdk.Reason
import carlinkpro.sdk.Routes
import carlinkpro.sdk.WirelessTarget
import com.headswap.desk.AppLog
import com.headswap.desk.BridgeService
import com.headswap.desk.CarLifeState
import com.headswap.desk.dex.DesktopAccess
import com.headswap.desk.dex.DexPrefs
import com.headswap.desk.dex.PhonePairingService
import com.headswap.desk.reserve.ReserveAdLease
import com.headswap.desk.reserve.ReserveTierAccess
import com.headswap.desk.ui.Actions
import java.util.concurrent.atomic.AtomicReference

/** One connection the user asked for. It holds the PIN in memory, so it is handed over in-process and used once. */
internal class CarLinkRequest(val kind: String, val label: String, val endpoint: Endpoint,
    val onPicture: () -> Unit = {}, val onEnded: (Reason) -> Unit = {})

/** Starts CarLink through the same foreground service, and past the same gates, as CarLife. */
internal object CarLinkLauncher {
    private val pending = AtomicReference<CarLinkRequest?>()

    /**
     * Since Android 10 an ordinary app gets the placeholder 02:00:00:00:00:00 instead of the phone's own Wi-Fi Direct
     * address. CarLinkPro sends it to the head unit only when told to, and otherwise ends every Wi-Fi connection here.
     */
    const val SEND_HIDDEN_ADDRESS = true

    /** BridgeService only: a request is never started twice. */
    fun take(): CarLinkRequest? = pending.getAndSet(null)

    /** Mirrors xml/carlink_accessory_filter.xml. */
    fun isCarLink(accessory: UsbAccessory): Boolean =
        accessory.manufacturer == "ICCOA" && accessory.model == "CarLink" && accessory.version == "1.0.0"

    fun accessory(context: Context): UsbAccessory? = runCatching {
        context.getSystemService(UsbManager::class.java).accessoryList.orEmpty().firstOrNull(::isCarLink)
    }.getOrNull()

    fun missingPermissions(context: Context): List<String> = buildList {
        add(Manifest.permission.BLUETOOTH_SCAN)
        add(Manifest.permission.BLUETOOTH_CONNECT)
        add(Manifest.permission.NEARBY_WIFI_DEVICES)
        if (Build.VERSION.SDK_INT >= 37) add("android.permission.ACCESS_LOCAL_NETWORK")
    }.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    /** Why a connection can't start now, or null. */
    fun blocker(context: Context): String? = when {
        CarLifeState.running -> "Disconnect the current head unit first"
        ReserveAdLease.inUse() -> "Finish or cancel the reward video first"
        PhonePairingService.blocksProjectionForCommittedActivation(context) -> "Finishing desktop activation check…"
        // The legacy ADB desktop has a fixed picture size and can't follow the head unit's.
        !DexPrefs(context).useDesktopService -> "CarLink needs computer activation or Shizuku. Choose one on the NewEra home screen"
        !DesktopAccess.isReadyForProjection(context) -> "First finish desktop access on the NewEra home screen"
        else -> ReserveTierAccess.profileBlock(context)
    }

    /** The user must already have granted Android's access to [accessory]. */
    fun usb(context: Context, accessory: UsbAccessory, pin: String?): Boolean {
        val app = context.applicationContext
        val pairing = CarLinkPairing(app, CarLinkPairing.USB_RECEIVER, pin)
        val endpoint = Routes(pairing::authorize).usb(app.getSystemService(UsbManager::class.java), accessory)
        return start(app, CarLinkRequest(CarLinkKind.USB, "CarLink over USB", endpoint,
            onPicture = { CarLinkPairing.rememberUsb(app, true) },
            onEnded = { reason ->
                if (reason == Reason.PAIR_AGAIN) CarLinkState.repairNeeded = true
                // The stored identity is gone although it was expected: ask for the PIN next time.
                if (reason == Reason.DENIED) CarLinkPairing.rememberUsb(app, false)
            }))
    }

    fun wifi(context: Context, target: WirelessTarget, pin: String): Boolean {
        val app = context.applicationContext
        val pairing = CarLinkPairing(app, CarLinkPairing.wifiReceiver(target.device.address), pin)
        val endpoint = Routes(pairing::authorize).wireless(app, target, consentToAnonymized = SEND_HIDDEN_ADDRESS,
            bootstrap = pairing::bootstrap)
        return start(app, CarLinkRequest(CarLinkKind.WIFI, "CarLink over Wi-Fi", endpoint))
    }

    private fun start(app: Context, request: CarLinkRequest): Boolean {
        blocker(app)?.let { CarLinkState.status = it; return false }
        CarLinkState.repairNeeded = false
        CarLinkState.status = "Starting…"
        return try {
            Actions.resumeUsbAutoStart(explicit = true)
            pending.set(request)
            app.startForegroundService(Intent(app, BridgeService::class.java).setAction(BridgeService.ACTION_CARLINK))
            true
        } catch (e: RuntimeException) {
            pending.set(null)
            CarLinkState.status = "Couldn't start CarLink. Open NewEra and try again"
            AppLog.e("CARLINK start", e)
            false
        }
    }
}
