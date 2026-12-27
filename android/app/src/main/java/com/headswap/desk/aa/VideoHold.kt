package com.headswap.desk.aa

/**
 * Keeps pictures back while a video plays, for a head unit that plays the sound later than it gets it. The sound of a video
 * is then together with its picture. A touch lets go at once, so that the screen always answers without delay.
 * From HeadSwap (ADR 0088), where it was measured in a Honda Vezel. Only logic: no thread and no clock. The caller holds the
 * lock. A kept picture leaves with one of the next pictures of the encoder, which come all the time while a video plays.
 */
internal class VideoHold {
    class Picture(val data: ByteArray, val key: Boolean, val presentationUs: Long?, val at: Long)

    private val line = ArrayDeque<Picture>()

    /** 0 and an empty line: the pictures pass by. */
    var delayMs = 0L
        private set
    val size: Int get() = line.size

    fun start(delay: Long) { delayMs = delay }

    /** true: the picture is in the line. false: send it now. */
    fun hold(picture: Picture): Boolean {
        if (delayMs <= 0 && line.isEmpty()) return false
        line.addLast(picture)
        return true
    }

    /** The picture whose time has come, or null. */
    fun due(now: Long): Picture? {
        val first = line.firstOrNull() ?: return null
        return if (now - first.at < delayMs) null else line.removeFirst()
    }

    /** The current picture is needed now. After thrown away pictures only a key frame can go on. */
    fun drop(): Int {
        delayMs = 0
        return line.size.also { line.clear() }
    }

    companion object {
        /** Nobody touched the screen for this long, so nobody waits for an answer. */
        const val QUIET_MS = 2500L

        fun target(delayMs: Int, videoPlays: Boolean, sinceTouchMs: Long): Long =
            if (delayMs > 0 && videoPlays && sinceTouchMs >= QUIET_MS) delayMs.toLong() else 0L
    }
}
