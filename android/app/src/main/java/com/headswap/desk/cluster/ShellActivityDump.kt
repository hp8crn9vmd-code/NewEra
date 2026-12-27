package com.headswap.desk.cluster

import android.annotation.SuppressLint
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.ByteArrayOutputStream

/**
 * What `dumpsys activity` tells about the app in front on an owned HU display. Up to Android 15 the assistant interface
 * of [ShellAssist] leaves the views out, and this is the only other place that names them.
 */
@SuppressLint("PrivateApi")
internal object ShellActivityDump {
    private const val MOST_BYTES = 6 * 1024 * 1024

    /** Blocking. [parse] gets the text and the number of the task that is still in front. null: it could not be read. */
    fun <T : Any> read(displayId: Int, userId: Int, timeoutMs: Long, requireOwnership: () -> Unit, parse: (String, Int) -> T?): T? = try {
        val until = SystemClock.elapsedRealtime() + timeoutMs
        ShellAssist.front(displayId, userId, requireOwnership)?.let { front ->
            // Only this app, never the whole phone. Not by the name of the page: an app may start it under another name,
            // and Android then looks for that one.
            text(arrayOf(front.pkg), until)?.let { parse(it, front.task) }
                ?.takeIf { ShellAssist.front(displayId, userId, requireOwnership) == front }
        }
    } catch (_: Exception) { null } catch (_: LinkageError) { null }

    private fun text(args: Array<String>, until: Long): String? {
        val service = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "activity") as IBinder
        val (input, output) = ParcelFileDescriptor.createPipe()
        input.use {
            output.use { service.dumpAsync(it.fileDescriptor, args) }
            val all = ByteArrayOutputStream()
            val part = ByteArray(64 * 1024)
            val ready = arrayOf(StructPollfd().apply { fd = input.fileDescriptor; events = OsConstants.POLLIN.toShort() })
            while (true) {
                val left = until - SystemClock.elapsedRealtime()
                // An app that does not answer would keep the driver waiting.
                if (left <= 0 || Os.poll(ready, left.toInt()) <= 0) return null
                val count = Os.read(input.fileDescriptor, part, 0, part.size)
                if (count <= 0) return all.toString(Charsets.UTF_8.name())
                all.write(part, 0, count)
                if (all.size() > MOST_BYTES) return null
            }
        }
    }
}
