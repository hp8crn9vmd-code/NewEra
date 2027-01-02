// SPDX-License-Identifier: GPL-3.0-or-later
package carlinkpro

import android.content.Context
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import carlinkpro.wireless.GattRadio
import carlinkpro.wireless.Handoff
import carlinkpro.wireless.PhoneWifi
import carlinkpro.wireless.WirelessTarget
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import org.aionlink.iccoa.ClientName
import org.aionlink.iccoa.NetworkMode
import org.aionlink.iccoa.UsbAccessoryIdentity

/** Use as the route factory after the system has granted access to the selected accessory. */
fun openAccessory(manager: UsbManager, accessory: UsbAccessory): UsbRoute {
    require(UsbAccessoryIdentity.isObservedIccoa(accessory.manufacturer, accessory.model, accessory.version))
    if (!manager.hasPermission(accessory)) throw SecurityException("USB permission required")
    val descriptor = manager.openAccessory(accessory) ?: throw IOException("Accessory unavailable")
    try {
        return UsbRoute(FileInputStream(descriptor.fileDescriptor), FileOutputStream(descriptor.fileDescriptor), descriptor)
    } catch (e: Exception) {
        descriptor.close()
        throw e
    }
}

/** What a wireless connection needs to know besides the head unit. */
class WirelessOptions(
    val name: ClientName,
    /** Made once with `ClientInfo.inventedMac` and then always the same. */
    val inventedMac: String,
    /** What worked with this head unit last time. */
    val known: NetworkMode? = null,
    /** What the head unit offered now: pass it as [known] next time. */
    val answered: (NetworkMode) -> Unit = {},
)

/** One head unit without a cable. The Bluetooth connection stays open with it, as some cars expect. */
internal class WirelessLink(context: Context, target: WirelessTarget, private val options: WirelessOptions,
                            private val grant: () -> Grant?, private val step: (Step) -> Unit,
                            private val note: (String) -> Unit) : AutoCloseable {
    private val radio = GattRadio(context, target.device, note)
    private val wifi = PhoneWifi(context, note)

    fun route(): Route = Handoff(radio, wifi, options.name, options.inventedMac, options.known, grant, step, note, options.answered).route()

    override fun close() {
        radio.close()
        wifi.close()
    }
}
