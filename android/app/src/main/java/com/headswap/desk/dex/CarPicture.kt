package com.headswap.desk.dex

import android.os.Handler
import android.os.SystemClock

/** What the car really gets, seen in the pictures themselves. What Android says of a display is not always true. */
internal enum class CarPicture {
    GOES_ON, DARK, STILL, UNKNOWN;

    val lost: Boolean get() = this == DARK || this == STILL

    companion object {
        /** Any page has something brighter than this somewhere: words, signs, the edge of a card. */
        const val BLACK = 8

        /** [redrawn]: a page was drawn again in between, so a display that works has made at least one new picture. */
        fun of(before: Long, after: Long, redrawn: Boolean, brightest: Int): CarPicture = when {
            brightest < 0 -> UNKNOWN
            brightest <= BLACK -> DARK
            redrawn && after == before -> STILL
            else -> GOES_ON
        }
    }
}

/**
 * Finds out whether something that the phone did, such as going to sleep, took the picture away from the car. A dark
 * picture alone proves nothing: a video may have a dark scene. It is proven when the picture comes back as soon as the
 * phone undoes what it did. One answer is enough for a connection.
 */
internal class PictureTrial {
    enum class Step { WATCH, UNDO, PROVEN, MISTAKEN }
    private var began: Long? = null
    /** The last moment at which the phone was still on its way: what it does to the car comes at the end of it. */
    private var onItsWay = 0L
    private var lostSince: Long? = null
    /** How long the picture has to stay away this time. */
    private var sure = LATE_MS
    private var looked = false
    private var undoneAt: Long? = null
    var over = false
        private set
    val trying: Boolean get() = undoneAt != null

    /** true if it has just begun: then the first look is due at once. */
    fun begins(now: Long): Boolean {
        if (began != null) return false
        began = now
        onItsWay = now
        lostSince = null
        looked = false
        return true
    }
    /** A slow phone needs seconds from the button until its screen is off. A phone that never gets there is not watched closely for ever. */
    fun onItsWay(now: Long) { began?.let { if (now - it <= LONGEST_WAY_MS) onItsWay = now } }
    fun ends() { began = null; if (!trying) lostSince = null }

    fun seen(now: Long, picture: CarPicture): Step {
        if (over) return Step.WATCH
        undoneAt?.let {
            if (picture != CarPicture.GOES_ON && now - it < RETURN_MS) return Step.WATCH
            undoneAt = null
            over = true
            return if (picture == CarPicture.GOES_ON) Step.PROVEN else Step.MISTAKEN
        }
        if (began == null) return Step.WATCH
        val first = !looked
        looked = true
        if (!picture.lost) { lostSince = null; return Step.WATCH }
        // Right after it, the darkness is hardly a coincidence. Later it may well be the scene of a video. If the very first
        // look finds the picture gone, nobody has seen it go on since.
        val since = lostSince ?: now.also { lostSince = it; sure = if (first || it - onItsWay < EARLY_MS) SURE_MS else LATE_MS }
        if (now - since < sure) return Step.WATCH
        undoneAt = now
        return Step.UNDO
    }

    /** How long until the next look. A picture that goes on is only checked now and then. */
    fun pause(now: Long): Long = if (trying || lostSince != null || began == null || now - onItsWay < EARLY_MS) QUICK_MS else CALM_MS

    /** When to look again after an answer. [due] was set before it, and a picture that is gone cannot wait that long. */
    fun next(now: Long, due: Long): Long = if (pause(now) == QUICK_MS) minOf(due, now + QUICK_MS) else due

    companion object {
        const val EARLY_MS = 3_000L
        const val LONGEST_WAY_MS = 8_000L
        const val SURE_MS = 500L
        const val LATE_MS = 4_000L
        const val RETURN_MS = 6_000L
        const val QUICK_MS = 300L
        const val CALM_MS = 10_000L
    }
}

/** Asks for the picture of the car. [look] gives the number of pictures so far and the brightest spot of the last. Main thread only. */
internal class CarPictureWatch(
    private val main: Handler,
    private val redraw: () -> Boolean,
    private val look: (answer: (frames: Long, brightest: Int) -> Unit) -> Boolean,
) {
    private var turn = 0
    private var askedAt: Long? = null

    fun ask(answer: (CarPicture) -> Unit) {
        val now = SystemClock.uptimeMillis()
        askedAt?.let { if (now - it < LIMIT_MS) return }
        askedAt = now
        val mine = ++turn
        fun done(picture: CarPicture) { main.post { if (mine == turn) { askedAt = null; answer(picture) } } }
        val asked = look { before, _ -> main.post {
            if (mine != turn) return@post
            val redrawn = redraw()
            main.postDelayed({
                if (mine == turn && !look { after, brightest -> done(CarPicture.of(before, after, redrawn, brightest)) }) done(CarPicture.UNKNOWN)
            }, DRAW_MS)
        } }
        if (!asked) done(CarPicture.UNKNOWN)
    }

    private companion object {
        /** Long enough for one picture, also on a slow phone. */
        const val DRAW_MS = 250L
        const val LIMIT_MS = 2_000L
    }
}
