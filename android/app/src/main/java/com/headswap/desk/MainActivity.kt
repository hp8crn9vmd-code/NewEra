package com.headswap.desk

import android.app.Activity
import android.content.Intent
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Bundle
import com.headswap.desk.dex.DexSetupActivity

/** The first name of the app's page. Shortcuts and intents that still use it lead to [DexSetupActivity]. */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, DexSetupActivity::class.java).apply {
            if (intent?.action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED) {
                action = intent.action
                intent.extras?.let { putExtras(it) }
            }
        })
        finish()
    }

    companion object {
        const val ACTION_PERMISSION = "com.headswap.desk.USB_PERMISSION"

        /** All accessory fields in one line. The serial without the accessory permission throws SecurityException. */
        fun describe(a: UsbAccessory): String {
            val serial = try { "\"${a.serial}\"" } catch (_: SecurityException) { "(no permission)" }
            return "manufacturer=\"${a.manufacturer}\" model=\"${a.model}\" description=\"${a.description}\" " +
                "version=\"${a.version}\" uri=\"${a.uri}\" serial=$serial"
        }
    }
}
