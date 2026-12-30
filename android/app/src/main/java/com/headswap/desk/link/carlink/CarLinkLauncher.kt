package com.headswap.desk.link.carlink

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import carlinkpro.sdk.Endpoint
import carlinkpro.sdk.Routes
import carlinkpro.sdk.WirelessTarget
import com.headswap.desk.AppLog
import com.headswap.desk.BridgeService
import com.headswap.desk.CarLifeState
import com.headswap.desk.dex.DesktopAccess
import com.headswap.desk.dex.DexPrefs
import com.headswap.desk.dex.PhonePairingService
import com.headswap.desk.link.car.WirelessCarLife
import com.headswap.desk.ui.Actions
import java.util.concurrent.atomic.AtomicReference

/** One connection the user asked for. It holds the PIN in memory, so it is handed over in-process and used once. */
internal class CarLinkRequest(val kind: String, val label: String, val endpoint: Endpoint,
    val onPicture: () -> Unit = {})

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

    /** The search needs one permission more than wireless CarLife. Android asks for both in one dialog. */
    fun missingPermissions(context: Context): List<String> =
        (listOf(Manifest.permission.BLUETOOTH_SCAN) + WirelessCarLife.missingPermissions(context))
            .filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    /** Why a connection can't start now, or null. */
    fun blocker(context: Context): String? = when {
        CarLifeState.running -> "Disconnect the current head unit first"
        PhonePairingService.blocksProjectionForCommittedActivation(context) -> "Finishing desktop activation check…"
        // The legacy ADB desktop has a fixed picture size and can't follow the head unit's.
        !DexPrefs(context).useDesktopService -> "This head unit needs activation by computer or Shizuku. Choose one under Settings → Activation"
        !DesktopAccess.isReadyForProjection(context) -> "First finish desktop access on the NewEra home screen"
        else -> null
    }

    /**
     * Called by Actions.scan, which has checked Android's access to [accessory] and that a connection is wanted now.
     * A [pin] always makes a new pairing, so the driver of another car isn't stopped by the old one.
     */
    fun usb(context: Context, accessory: UsbAccessory, pin: String?): Boolean {
        val app = context.applicationContext
        val pairing = CarLinkPairing(app, CarLinkPairing.USB_RECEIVER, pin)
        val endpoint = Routes(pairing::authorize).usb(app.getSystemService(UsbManager::class.java), accessory)
        return start(app, CarLinkRequest(CarLinkKind.USB, "CarLink over USB", endpoint,
            onPicture = { CarLinkPairing.rememberUsb(app, true) }))
    }

    fun wifi(context: Context, target: WirelessTarget, pin: String): Boolean {
        if (DexPrefs(context).useUsbMirror) {
            CarLinkState.note = "USB screen sharing requires the cable"
            return false
        }
        val app = context.applicationContext
        val pairing = CarLinkPairing(app, CarLinkPairing.wifiReceiver(target.device.address), pin)
        val endpoint = Routes(pairing::authorize).wireless(app, target, consentToAnonymized = SEND_HIDDEN_ADDRESS,
            bootstrap = pairing::bootstrap)
        Actions.resumeUsbAutoStart(explicit = true)
        return start(app, CarLinkRequest(CarLinkKind.WIFI, "CarLink over Wi-Fi", endpoint))
    }

    private fun start(app: Context, request: CarLinkRequest): Boolean {
        CarLinkState.note = blocker(app)
        if (CarLinkState.note != null) return false
        return try {
            pending.set(request)
            app.startForegroundService(Intent(app, BridgeService::class.java).setAction(BridgeService.ACTION_CARLINK))
            true
        } catch (e: RuntimeException) {
            pending.set(null)
            CarLinkState.note = "Couldn't start the connection. Open NewEra and try again"
            AppLog.e("CARLINK start", e)
            false
        }
    }
}
