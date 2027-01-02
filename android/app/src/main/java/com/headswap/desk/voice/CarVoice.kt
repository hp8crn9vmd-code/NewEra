package com.headswap.desk.voice

import android.os.ParcelFileDescriptor
import com.headswap.desk.link.CarMicrophone
import java.io.Closeable
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Passes the sound of the car's microphone on to the speech service, through a pipe. [sounds] comes once, with the first
 * sound: only then is it worth telling the driver to speak. Called on threads of its own.
 */
internal class CarVoice(private val sounds: () -> Unit) : Closeable {
    private val packets = ArrayBlockingQueue<ByteArray>(PACKETS)
    private val hear: (ByteArray) -> Unit = ::take
    @Volatile private var closed = false
    private var begun = false
    /** What the speech service reads from. */
    var source: ParcelFileDescriptor? = null
        private set

    fun open(): Boolean {
        val pipe = runCatching { ParcelFileDescriptor.createPipe() }.getOrNull() ?: return false
        source = pipe[0]
        Thread({ pass(pipe[1]) }, "car-voice").apply { isDaemon = true }.start()
        if (CarMicrophone.open(hear)) return true
        close()
        return false
    }

    private fun take(pcm: ByteArray) {
        if (closed || pcm.isEmpty()) return
        // The head unit must never wait for the speech service. What is oldest is missed the least.
        while (!packets.offer(pcm)) packets.poll()
        if (!begun) { begun = true; sounds() }
    }

    private fun pass(to: ParcelFileDescriptor) {
        runCatching {
            ParcelFileDescriptor.AutoCloseOutputStream(to).use { out ->
                while (!closed) packets.poll(WAIT_MS, TimeUnit.MILLISECONDS)?.let(out::write)
            }
        }
        // The service no longer listens: nothing more to ask the car for.
        CarMicrophone.close(hear)
    }

    /** The speech service has its own copy by now. */
    fun handedOver() { source?.let { runCatching { it.close() } }; source = null }

    override fun close() {
        if (closed) return
        closed = true
        CarMicrophone.close(hear)
        handedOver()
    }

    private companion object {
        const val PACKETS = 64
        const val WAIT_MS = 100L
    }
}
