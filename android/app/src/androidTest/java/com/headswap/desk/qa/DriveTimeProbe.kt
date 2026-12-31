package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.os.Build
import android.os.Bundle
import com.headswap.desk.dex.WirelessDebugging
import com.headswap.desk.reserve.DriveReserve
import com.headswap.desk.reserve.ReservePolicy

/** The first hours come once. device_check.py removes NewEra between the two halves and installs it again. */
object DriveTimeProbe {
    @JvmStatic fun run(probe: Instrumentation, again: Boolean) {
        val result = Bundle()
        try {
            check(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish") { "Only for a disposable emulator" }
            val app = probe.targetContext.applicationContext
            DriveReserve.counted = true
            val left = DriveReserve.left(app)
            if (!again) {
                check(left == ReservePolicy.START) { "Begins with ${ReservePolicy.text(left)}" }
                check(WirelessDebugging.permitted(app)) { "Not allowed to write Android's settings" }
                DriveReserve.tripStarted(app)
                DriveReserve.tripEnded(app)
                Thread.sleep(3_000)
                check(DriveReserve.left(app) < ReservePolicy.START) { "The time does not run" }
                check(!DriveReserve.takeAdvance(app)) { "An advance although there is enough" }
            } else {
                check(left in 1 until ReservePolicy.START - 3_000) { "After a new installation ${ReservePolicy.clock(left)}" }
                check(!WirelessDebugging.permitted(app)) { "The permission outlived the app" }
                check(!DriveReserve.recordDue(app)) { "The record is behind at once" }
                check(DriveReserve.addVideo(app) && DriveReserve.recordDue(app)) { "A video changes nothing" }
                // As the running activation does it for a phone that has not allowed NewEra to change this setting yet.
                probe.uiAutomation.adoptShellPermissionIdentity(WirelessDebugging.PERMISSION)
                try { DriveReserve.writeRecord(app) } finally { probe.uiAutomation.dropShellPermissionIdentity() }
                check(!WirelessDebugging.permitted(app) && !DriveReserve.recordDue(app)) { "The activation did not write the record" }
            }
            result.putString("drive-time", "PASS ${ReservePolicy.clock(DriveReserve.left(app))}")
        } catch (failure: Throwable) {
            result.putString("error", android.util.Log.getStackTraceString(failure))
        }
        probe.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }
}
