package com.headswap.desk.qa

import android.app.Activity
import android.app.Instrumentation
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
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
            report.putString("namesOfApps", names(test.targetContext))
            val both = still("repeat=100000")
            report.putString("stillWithCodecRepeat", both.toString())
            val relay = still("")
            report.putString("still", relay.toString())
            // Both ways run on the same machine one after the other. A head unit needs at least about 8 a second.
            check(relay.perSecond in 7.0..11.5) { "A still picture leaves the encoder ${relay.perSecond} times a second" }
            check(relay.ranks.isNotEmpty() && relay.ranks.values.all { it == Process.THREAD_PRIORITY_DISPLAY }) { "Ranks: ${relay.ranks}" }
        } catch (failure: Throwable) {
            report.putString("error", android.util.Log.getStackTraceString(failure))
        } finally {
            test.finish(if (report.containsKey("error")) Activity.RESULT_CANCELED else Activity.RESULT_OK, report)
        }
    }

    /** The list of apps waits for the names, in English for the screen and in the language of the phone for the microphone. */
    private fun names(context: android.content.Context): String {
        val kept = com.newera.launcher.core.CatalogLabelCache(1024, 60_000L)
        val apps = context.packageManager.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0)
        fun read(language: String): Pair<List<String>, Long> {
            val begin = System.nanoTime()
            val labels = com.newera.launcher.apps.EnglishLabels(context, kept, android.os.LocaleList.forLanguageTags(language))
            return apps.map(labels::of) to (System.nanoTime() - begin) / 1_000
        }
        val (english, first) = read("en"); val (arabic, second) = read("ar")
        val (englishAgain, third) = read("en"); val (arabicAgain, fourth) = read("ar")
        check(apps.size >= 5 && english == englishAgain && arabic == arabicAgain) { "$english and $englishAgain, $arabic and $arabicAgain" }
        check(english.none { name -> name.any { it in '\u0600'..'\u06FF' } }) { "Arabic among the English names: $english" }
        check(arabic.any { name -> name.any { it in '\u0600'..'\u06FF' } }) { "No Arabic name: $arabic" }
        return "${apps.size} apps, read in $first and $second us, kept in $third and $fourth us"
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
}
