package com.headswap.desk.link.carlink

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import carlinkpro.SessionOptions
import carlinkpro.WirelessOptions
import carlinkpro.sdk.Endpoint
import carlinkpro.sdk.Routes
import carlinkpro.wireless.WirelessTarget
import com.headswap.desk.AppLog
import com.headswap.desk.BridgeService
import com.headswap.desk.CarLifeState
import com.headswap.desk.dex.DesktopAccess
import com.headswap.desk.dex.DexPrefs
import com.headswap.desk.dex.PhonePairingService
import com.headswap.desk.link.car.WirelessCarLife
import com.headswap.desk.ui.Actions
import java.util.concurrent.atomic.AtomicReference

/** One connection, asked for by the person or begun because the head unit was heard. It may hold a PIN, so it is used once. */
internal class CarLinkRequest(val kind: String, val label: String, val endpoint: Endpoint, /** Names the head unit's record. */ val unit: String,
    val size: CarLinkPictureSize, val onPicture: () -> Unit = {})

/** Starts CarLink through the same foreground service, and past the same gates, as CarLife. */
internal object CarLinkLauncher {
    private val pending = AtomicReference<CarLinkRequest?>()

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
        val size = CarLinkPictureSize(app, CarLinkPairing.USB_RECEIVER)
        if (pin != null) size.forget()
        val endpoint = Routes(pairing::authorize, options(app, size)).usb(app.getSystemService(UsbManager::class.java), accessory)
        return start(app, CarLinkRequest(CarLinkKind.USB, "CarLink over USB", endpoint, CarLinkPairing.USB_RECEIVER, size,
            onPicture = { CarLinkPairing.rememberUsb(app, true) }))
    }

    /**
     * Without a [pin] for a head unit that is paired. [byItself]: the service has heard it while it waited for the car, and
     * nobody has touched the phone.
     */
    fun wifi(context: Context, target: WirelessTarget, pin: String?, byItself: Boolean = false): Boolean {
        val app = context.applicationContext
        val units = KnownHeadUnits(app)
        val unit = units.entry(target)
        val pairing = CarLinkPairing(app, unit.id, pin)
        val size = CarLinkPictureSize(app, unit.id)
        if (pin != null) size.forget()
        var network = unit.network
        val endpoint = Routes(pairing::authorize, options(app, size).copy(authTimeoutMillis = AIR_PAIRING_MS)).wireless(app, target,
            WirelessOptions(pairing.name(), units.inventedMac, unit.network) { network = it }, pairing::introduce)
        if (!byItself) Actions.resumeUsbAutoStart(explicit = true)
        return start(app, CarLinkRequest(CarLinkKind.WIFI, "CarLink over Wi-Fi", endpoint, unit.id, size,
            onPicture = { units.save(unit.copy(network = network, paired = true)) }))
    }

    private fun options(app: Context, size: CarLinkPictureSize): SessionOptions {
        val selection = DexPrefs(app).desktopVideoSelection()
        return SessionOptions(picture = { size.choose(it.width, it.height, selection) })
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

    /** On Wi-Fi the head unit may still be starting its side, and the driver may have to agree on its screen. */
    private const val AIR_PAIRING_MS = 40_000L
}
