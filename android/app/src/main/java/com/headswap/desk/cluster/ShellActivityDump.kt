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

    /**
     * Blocking. [parse] gets the text, whether it is complete, and the number of the task that is still in front. An app with
     * much to do answers slowly, and what it has said until then counts. null: it could not be read.
     */
    fun <T : Any> read(displayId: Int, userId: Int, timeoutMs: Long, requireOwnership: () -> Unit, parse: (String, Boolean, Int) -> T?): T? = try {
        val until = SystemClock.elapsedRealtime() + timeoutMs
        ShellAssist.front(displayId, userId, requireOwnership)?.let { front ->
            // Only this app, never the whole phone. Not by the name of the page: an app may start it under another name,
            // and Android then looks for that one.
            text("activity", arrayOf(front.pkg), until)?.let { (text, complete) -> parse(text, complete, front.task) }
                ?.takeIf { ShellAssist.front(displayId, userId, requireOwnership) == front }
        }
    } catch (_: Exception) { null } catch (_: LinkageError) { null }

    /** What the keyboard service of Android says about itself. null: it could not be asked. */
    fun keyboard(timeoutMs: Long): String? = try { text("input_method", emptyArray(), SystemClock.elapsedRealtime() + timeoutMs)?.first }
        catch (_: Exception) { null } catch (_: LinkageError) { null }

    private fun text(name: String, args: Array<String>, until: Long): Pair<String, Boolean>? {
        val service = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, name) as? IBinder ?: return null
        val (input, output) = ParcelFileDescriptor.createPipe()
        input.use {
            output.use { service.dumpAsync(it.fileDescriptor, args) }
            val all = ByteArrayOutputStream()
            val part = ByteArray(64 * 1024)
            val ready = arrayOf(StructPollfd().apply { fd = input.fileDescriptor; events = OsConstants.POLLIN.toShort() })
            while (true) {
                val left = until - SystemClock.elapsedRealtime()
                // An app that does not answer would keep the driver waiting.
                if (left <= 0 || Os.poll(ready, left.toInt()) <= 0) return (all.toString(Charsets.UTF_8.name()) to false).takeIf { all.size() > 0 }
                val count = Os.read(input.fileDescriptor, part, 0, part.size)
                if (count <= 0) return all.toString(Charsets.UTF_8.name()) to true
                all.write(part, 0, count)
                if (all.size() > MOST_BYTES) return all.toString(Charsets.UTF_8.name()) to false
            }
        }
    }
}
