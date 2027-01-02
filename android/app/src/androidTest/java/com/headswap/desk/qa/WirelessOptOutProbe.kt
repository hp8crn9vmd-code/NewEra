package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.headswap.desk.BridgeService
import com.headswap.desk.DebugTransport
import com.headswap.desk.link.car.WirelessPrefs
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * Starts the real six-channel listener on loopback while another app holds one of its ports, gives the port free, and then
 * revokes wireless opt-in mid-handshake. The phone stays awake exactly as long as NewEra waits.
 */
object WirelessOptOutProbe {
    @JvmStatic fun run(probe: Instrumentation) {
        val result = Bundle()
        val context = probe.targetContext
        val preferences = WirelessPrefs(context)
        val original = preferences.mode
        var peer: Socket? = null
        var other: ServerSocket? = null
        try {
            check(!BridgeService.alive) { "Run this probe with no existing projection" }
            val start = Intent(context, BridgeService::class.java).putExtra("debug_tcp6", true)
            if (!DebugTransport.tcp6(start)) {
                result.putString("wirelessOptOut", "NOT_RUN: only a debug build opens the listener without a car")
                return
            }
            preferences.enabled = true
            com.headswap.desk.ui.Actions.resumeUsbAutoStart(explicit = true) // The tap on Connect.
            other = ServerSocket(7240, 1, InetAddress.getByName("127.0.0.1"))
            check(!awake(probe)) { "The phone is kept awake before anything waits" }
            context.startForegroundService(start)
            SystemClock.sleep(2_000)
            check(BridgeService.alive) { "A port of another app ended the wait" }
            check(awake(probe)) { "The phone may sleep while NewEra waits for the car" }
            other.close()
            val limit = SystemClock.elapsedRealtime() + 8_000
            while (peer == null && SystemClock.elapsedRealtime() < limit) {
                val candidate = Socket()
                try {
                    candidate.connect(InetSocketAddress("127.0.0.1", 7240), 250)
                    peer = candidate
                } catch (_: Exception) {
                    candidate.close()
                    SystemClock.sleep(50)
                }
            }
            val accepted = checkNotNull(peer) { "TCP6 listener did not open" }
            check(BridgeService.alive)
            preferences.enabled = false
            val stoppedBy = SystemClock.elapsedRealtime() + 5_000
            while (BridgeService.alive && SystemClock.elapsedRealtime() < stoppedBy) SystemClock.sleep(25)
            check(!BridgeService.alive) { "Wireless service survived opt-out" }
            accepted.soTimeout = 1_000
            val ended = runCatching { accepted.getInputStream().read() }.fold({ it == -1 }, { it is java.net.SocketException })
            check(ended) { "Accepted channel was not closed" }
            SystemClock.sleep(1_750) // Exceeds the 1500-ms reconnect scheduling window.
            check(!BridgeService.alive) { "Cancelled wireless attempt restarted itself" }
            val reopened = Socket().use { socket ->
                runCatching { socket.connect(InetSocketAddress("127.0.0.1", 7240), 250) }.isSuccess
            }
            check(!reopened) { "Listener reopened after opt-out" }
            check(!awake(probe)) { "The phone is still kept awake after the wait" }
            result.putString("wirelessOptOut", "PASS waited for a port of another app, awake only meanwhile; listener and accepted channel closed; no delayed restart")
        } catch (failure: Throwable) {
            result.putString("error", android.util.Log.getStackTraceString(failure))
        } finally {
            peer?.close()
            other?.close()
            context.stopService(Intent(context, BridgeService::class.java))
            preferences.mode = original
            probe.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
        }
    }

    private fun awake(probe: Instrumentation): Boolean = ParcelFileDescriptor.AutoCloseInputStream(
        probe.uiAutomation.executeShellCommand("dumpsys power")).use { it.readBytes().decodeToString() }
        .lineSequence().any { "PARTIAL_WAKE_LOCK" in it && "headswap:session" in it }
}
