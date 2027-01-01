package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.DisplayMetrics
import carlife.phone.protocol.Msgs
import carlife.phone.protocol.PbReader
import carlife.phone.protocol.Wire
import com.headswap.desk.AppLog
import com.headswap.desk.CarLifeSession
import com.headswap.desk.CarLifeState
import com.headswap.desk.Ch
import com.headswap.desk.Msg
import com.headswap.desk.SessionConfig
import com.headswap.desk.aa.AaBridgeCore
import com.headswap.desk.aa.BitratePolicy
import com.headswap.desk.aa.BridgeHost
import com.headswap.desk.aa.DesktopResolution
import com.headswap.desk.aa.DesktopVideoSelection
import com.headswap.desk.aa.NativeDesktopGeometry
import com.headswap.desk.aa.SpsCrop
import com.headswap.desk.component.DesktopComponents
import com.headswap.desk.dex.*
import com.headswap.desk.link.CarTransport
import com.headswap.desk.link.LivePicture
import com.headswap.desk.link.TransportCaps
import com.headswap.desk.link.VideoWrite
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * Another size and another quality of the picture while it runs: a CarLife session with the real desktop and the real
 * encoder. Only the head unit is played, and it does no more than a real one: it asks once and then takes what comes.
 */
internal object LivePictureProbe {
    /** What the head unit gets, in its order: the size it is told, and the size of each picture that can be decoded alone. */
    private class HeadUnit : CarTransport {
        override val caps = TransportCaps.USB_AOA
        override val label = "played head unit"
        override val rxBytes = 0L
        override val queuedVideoBytes = 0L
        override val queuedVideoFrames = 0
        override val drainBytesPerSec = 0.0
        override fun queueSize(chan: Int) = 0
        override fun close() = Unit
        lateinit var say: (Int, ByteArray) -> Unit
        val got = CopyOnWriteArrayList<String>()
        @Volatile var bytes = 0L
        override fun start(sink: (Int, ByteArray) -> Unit, onWritten: (Int, ByteArray) -> Unit, onClosed: (String) -> Unit) { say = sink }
        override fun send(chan: Int, inner: ByteArray) {
            if (chan == Ch.VIDEO) return picture(inner)
            val message = if (chan == Ch.CMD) Wire.parseCmd(inner) else null
            if (message?.type == Msg.VIDEO_ENCODER_INIT_DONE)
                got += PbReader.parse(message.body)!!.let { "told ${PbReader.int(it, 1)}x${PbReader.int(it, 2)}" }
        }
        override fun sendVideoFragment(inner: ByteArray, frame: VideoWrite, last: Boolean) {
            if (!frame.begin()) return
            picture(inner)
            if (last) frame.written()
        }
        private fun picture(inner: ByteArray) {
            bytes += inner.size
            for (at in 0 until inner.size - 5) {
                if (inner[at].toInt() != 0 || inner[at + 1].toInt() != 0 || inner[at + 2].toInt() != 1 || inner[at + 3].toInt() and 31 != 7) continue
                val end = (at + 4 until inner.size - 2).firstOrNull { inner[it].toInt() == 0 && inner[it + 1].toInt() == 0 && inner[it + 2].toInt() in 0..1 } ?: inner.size
                val size = SpsCrop.parse(inner.copyOfRange(at + 3, end)).let { "shown ${it.visibleW}x${it.visibleH}" }
                if (got.lastOrNull() != size) got += size
                return
            }
        }
    }

    @JvmStatic fun run(test: Instrumentation) {
        val result = Bundle()
        var ui: UiAutomation? = null
        var vdm: AutoCloseable? = null
        var after: () -> Unit = {}
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator required" }
            val automation = test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            ui = automation
            automation.adoptShellPermissionIdentity(DelegatedDesktopAccess.ADD_TRUSTED_DISPLAY, DelegatedDesktopAccess.INJECT_EVENTS,
                DelegatedDesktopAccess.REAL_GET_TASKS, DelegatedDesktopAccess.MEDIA_CONTENT_CONTROL, ShellDisplayIme.PERMISSION, "android.permission.DUMP")
            val context = test.targetContext
            DesktopComponents.clear(context)
            vdm = VdmProbeHost.start(test, automation)
            val prefs = DexPrefs(context)
            val access = prefs.accessMode
            prefs.useDelegated = true
            val lease = DelegatedDesktopAccess.begin {}
            val scheduler = Executors.newSingleThreadScheduledExecutor()
            val log = { text: String, _: Boolean -> AppLog.i(text, false) }
            val core = AaBridgeCore(log).apply {
                desktopInputEnabled = true
                transcodeEnabled = true
                spliceMs = 0L
                marginsAtBottom = false
                expectFeatureConfig = false
                videoMode = NativeDesktopGeometry(1280, 720)
                densityOverride = 128
            }
            val failures = CopyOnWriteArrayList<String>()
            val connector = DelegatedDexConnector(context, core) { failures += "the desktop: $it, ${DexState.error}" }
            val host = BridgeHost(core, connector, scheduler, log)
            val headUnit = HeadUnit()
            val session = CarLifeSession(headUnit, SessionConfig(desktopVideo = DesktopVideoSelection(DesktopResolution.AUTO, 0)), core,
                onClosed = { failures += "the session closed: $it" })
            after = {
                failures.add("the end of the check")
                session.close("check finished")
                host.shutdown("check finished")
                host.awaitTornDown(15_000)
                scheduler.shutdownNow()
                DelegatedDesktopAccess.end(lease)
                prefs.accessMode = access
                CarLifeState.running = false
            }
            CarLifeState.running = true

            fun await(what: String, seconds: Int, condition: () -> Boolean): Long {
                val start = SystemClock.elapsedRealtime()
                while (!condition()) {
                    check(failures.isEmpty()) { "$what: $failures; the head unit got ${headUnit.got}" }
                    check(SystemClock.elapsedRealtime() - start < seconds * 1_000) { "$what: not within $seconds s; the head unit got ${headUnit.got}; the car screen is ${carScreen(context)}" }
                    SystemClock.sleep(30)
                }
                return SystemClock.elapsedRealtime() - start
            }
            /** The head unit is told once, sees no picture of another size after that, and the desktop has the size too. */
            fun takes(size: String, seconds: Int = 20): Long = await("a picture of $size", seconds) {
                headUnit.got.takeLast(2) == listOf("told $size", "shown $size") && carScreen(context) == size
            }

            check(!LivePicture.takesSize) { "There is no picture yet" }
            check(host.onUsbSessionStarted()) { "The desktop does not start" }
            session.start()
            headUnit.say(Ch.CMD, Wire.cmdInner(Msg.VIDEO_ENCODER_INIT, Msgs.videoEncoderInfo(1280, 720, 30)))
            headUnit.say(Ch.CMD, Wire.cmdInner(Msg.VIDEO_ENCODER_START, null))
            result.putLong("ms until the first picture", takes("1280x720", 45))
            check(LivePicture.takesSize && LivePicture.takesQuality) { "The running picture takes no change" }

            fun change(resolution: DesktopResolution) = LivePicture.size(DesktopVideoSelection(resolution, 0))
            change(DesktopResolution.R1600_900)
            result.putLong("ms until 1600x900", takes("1600x900"))
            test.runOnMainSync { LivePicture.tryOut { change(DesktopResolution.AUTO) } }
            change(DesktopResolution.R720_1280)
            result.putLong("ms until 720x1280", takes("720x1280"))
            test.runOnMainSync { LivePicture.revert() }
            result.putLong("ms until the last size is back", takes("1280x720"))

            val quality = (CarLifeSession::class.java.getDeclaredField("surfaceBitratePolicy\$delegate").apply { isAccessible = true }.get(session) as Lazy<*>).value as BitratePolicy
            for (mbps in listOf(3, 12)) {
                LivePicture.quality(mbps)
                await("$mbps Mbit/s", 3) { quality.current == mbps * 1_000_000 }
            }
            // The encoder that took the change goes on with the picture.
            val before = headUnit.bytes
            await("pictures after the change of quality", 10) { headUnit.bytes > before }
            check(failures.isEmpty()) { failures.toString() }
            result.putString("the head unit got", headUnit.got.joinToString(", "))
        } catch (error: Throwable) { result.putString("error", android.util.Log.getStackTraceString(error)) }
        finally {
            runCatching(after)
            runCatching { vdm?.close() }
            ui?.dropShellPermissionIdentity()
        }
        test.finish(if (result.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, result)
    }

    private fun carScreen(context: android.content.Context): String? = context.getSystemService(DisplayManager::class.java)
        .getDisplay(DexState.displayId.takeIf { it > 0 } ?: return null)?.let { display ->
            @Suppress("DEPRECATION") DisplayMetrics().also(display::getRealMetrics).let { "${it.widthPixels}x${it.heightPixels}" }
        }
}
