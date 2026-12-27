package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.app.Presentation
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplayConfig
import android.media.ImageReader
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import com.headswap.desk.aa.AaTranscoder
import com.headswap.desk.aa.TranscodeOutput
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** What a picture costs that does not change, and the rank of the threads that carry it. */
internal object PictureCostProbe {
    @JvmStatic fun run(test: Instrumentation) {
        val report = Bundle()
        try {
            check(Build.HARDWARE in listOf("ranchu", "goldfish")) { "Disposable emulator required" }
            val both = still("repeat=100000")
            report.putString("stillWithCodecRepeat", both.toString())
            val relay = still("")
            report.putString("still", relay.toString())
            // Both ways run on the same machine one after the other. A head unit needs at least about 8 a second.
            check(relay.perSecond in 7.0..11.5) { "A still picture leaves the encoder ${relay.perSecond} times a second" }
            check(relay.ranks.isNotEmpty() && relay.ranks.values.all { it == Process.THREAD_PRIORITY_DISPLAY }) { "Ranks: ${relay.ranks}" }
            if (Build.VERSION.SDK_INT >= 34) for (rate in listOf(0f, 60f, 30f))
                report.putString("displayAsked${rate.toInt()}", "%.1f pictures/s".format(java.util.Locale.ROOT, moving(test, rate)))
        } catch (failure: Throwable) {
            report.putString("error", android.util.Log.getStackTraceString(failure))
        } finally {
            test.finish(if (report.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, report)
        }
    }

    private class Still(val perSecond: Double, val bytesPerSecond: Long, val cpuMsPerSecond: Double, val ranks: Map<String, Int>) {
        override fun toString() = "%.1f pictures/s, %d B/s, processor %.0f ms/s, ranks %s".format(java.util.Locale.ROOT,
            perSecond, bytesPerSecond, cpuMsPerSecond, ranks)
    }

    private fun still(tuning: String): Still {
        val pictures = AtomicInteger()
        val bytes = AtomicLong()
        val error = AtomicReference<String?>()
        val codec = AaTranscoder(640, 480, 30, 2_000_000, object : TranscodeOutput {
            override fun onEncoderConfig(csd: ByteArray) = Unit
            override fun onEncoderFrame(data: ByteArray, key: Boolean) = Unit
            override fun onEncoderFrameAt(data: ByteArray, key: Boolean, presentationUs: Long) {
                pictures.incrementAndGet(); bytes.addAndGet(data.size.toLong())
            }
            override fun onTranscodeError(msg: String) { error.set(msg) }
            override fun onNeedAaKeyFrame() = Unit
        }, tuning = tuning, srcWidth = 640, srcHeight = 480, directSurface = true)
        var producer: SurfaceTimingProbe.Producer? = null
        try {
            codec.start()
            producer = SurfaceTimingProbe.Producer(checkNotNull(codec.surfaceInput).surface)
            producer.draw(System.nanoTime(), 0.3f, 0.5f, 0.2f)
            val deadline = SystemClock.elapsedRealtime() + 8_000
            while (pictures.get() < 5) {
                check(SystemClock.elapsedRealtime() < deadline) { error.get() ?: "No pictures" }
                SystemClock.sleep(20)
            }
            val at = SystemClock.elapsedRealtime()
            val cpu = Process.getElapsedCpuTime()
            val from = pictures.get()
            val fromBytes = bytes.get()
            SystemClock.sleep(5_000)
            val seconds = (SystemClock.elapsedRealtime() - at) / 1000.0
            return Still((pictures.get() - from) / seconds, ((bytes.get() - fromBytes) / seconds).toLong(),
                (Process.getElapsedCpuTime() - cpu) / seconds, ranks())
        } finally {
            runCatching { producer?.close() }
            runCatching { codec.stop() }
        }
    }

    private fun ranks(): Map<String, Int> = File("/proc/self/task").listFiles().orEmpty().mapNotNull { task ->
        val name = runCatching { File(task, "comm").readText().trim() }.getOrNull() ?: return@mapNotNull null
        if (name == "aa-gl-relay" || name == "aa-trans-enc") name to Process.getThreadPriority(task.name.toInt()) else null
    }.toMap()

    /** Pictures a second of a display whose content changes all the time. */
    private fun moving(test: Instrumentation, rate: Float): Double {
        val count = AtomicInteger()
        val images = ImageReader.newInstance(320, 192, PixelFormat.RGBA_8888, 3)
        val worker = android.os.HandlerThread("pictures").apply { start() }
        images.setOnImageAvailableListener({ it.acquireLatestImage()?.close(); count.incrementAndGet() }, android.os.Handler(worker.looper))
        val config = VirtualDisplayConfig.Builder("HeadSwap rate probe", 320, 192, 160).setSurface(images.surface)
            .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION)
            .apply { if (rate > 0) setRequestedRefreshRate(rate) }.build()
        val display = checkNotNull(test.targetContext.getSystemService(DisplayManager::class.java).createVirtualDisplay(config))
        var presentation: Presentation? = null
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        try {
            test.runOnMainSync {
                presentation = Presentation(test.targetContext, display.display).also { shown ->
                    val view = View(shown.context)
                    shown.setContentView(view)
                    shown.show()
                    var step = 0
                    Choreographer.getInstance().postFrameCallback(object : Choreographer.FrameCallback {
                        override fun doFrame(now: Long) {
                            if (!running.get()) return
                            view.setBackgroundColor(Color.rgb(step++ and 255, 90, 90))
                            Choreographer.getInstance().postFrameCallback(this)
                        }
                    })
                }
            }
            SystemClock.sleep(1_000)
            val from = count.get()
            SystemClock.sleep(3_000)
            return (count.get() - from) / 3.0
        } finally {
            running.set(false)
            test.runOnMainSync { presentation?.dismiss() }
            display.release()
            images.close()
            worker.quitSafely()
        }
    }
}
