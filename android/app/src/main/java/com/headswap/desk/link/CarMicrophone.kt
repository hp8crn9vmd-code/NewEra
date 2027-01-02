package com.headswap.desk.link

/**
 * The microphone of the car. The connected head unit offers it, the voice search listens to it: PCM16, mono, 16 kHz.
 * It is opened for one question only. NewEra passes the sound on to the speech service of the phone and keeps none of it.
 */
object CarMicrophone {
    const val SAMPLE_RATE = 16_000

    /** The way to the head unit. */
    interface Line {
        /** Asks the head unit to listen. False if it cannot be asked now. */
        fun open(): Boolean
        fun close()
    }

    private var line: Line? = null
    private var listener: ((ByteArray) -> Unit)? = null

    val offered: Boolean get() = synchronized(this) { line != null }

    fun offer(next: Line) = synchronized(this) { line = next }

    fun withdraw(old: Line) = synchronized(this) { if (line === old) { line = null; listener = null } }

    /** Sound arrives on the thread of the head unit: [hear] has to return at once. False if there is nothing to listen to. */
    fun open(hear: (ByteArray) -> Unit): Boolean {
        val car = synchronized(this) { if (listener != null) return false; line?.also { listener = hear } } ?: return false
        if (car.open()) return true
        synchronized(this) { if (listener === hear) listener = null }
        return false
    }

    fun close(hear: (ByteArray) -> Unit) {
        val car = synchronized(this) { if (listener !== hear) return; listener = null; line }
        car?.close()
    }

    /** From the head unit. False if nobody listens. */
    fun heard(from: Line, pcm: ByteArray): Boolean {
        val hear = synchronized(this) { if (line !== from) null else listener } ?: return false
        hear(pcm)
        return true
    }
}
