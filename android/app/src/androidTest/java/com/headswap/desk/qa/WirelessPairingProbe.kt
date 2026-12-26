package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.os.Build
import android.os.Bundle
import com.headswap.desk.dex.DexAccess
import kotlinx.coroutines.runBlocking

/**
 * Pairs with the wireless debugging of a disposable emulator: a real certificate, a real code and Android's own answer.
 * tools/qa/device_check.py opens the pairing window and passes what it shows.
 */
object WirelessPairingProbe {
    @JvmStatic fun run(probe: Instrumentation, options: Bundle) {
        val result = Bundle()
        try {
            check(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish") { "Only for a disposable emulator" }
            val pairing = checkNotNull(options.getString("pairing_port")).toInt()
            val code = checkNotNull(options.getString("code"))
            val connect = checkNotNull(options.getString("connect_port")).toInt()
            runBlocking { DexAccess.pair(probe.targetContext, pairing, code) }
            result.putString("paired", "PASS")
            result.putString("shell", DexAccess.probe(probe.targetContext, connect))
        } catch (failure: Throwable) {
            result.putString("error", android.util.Log.getStackTraceString(failure))
        }
        probe.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }
}
