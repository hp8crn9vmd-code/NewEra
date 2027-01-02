package com.headswap.desk.link.carlink

import android.content.Context
import com.headswap.desk.aa.DesktopGeometryPolicy
import com.headswap.desk.aa.DesktopResolution
import com.headswap.desk.aa.DesktopVideoSelection

/**
 * The size of the picture over CarLink. Phone and head unit agree on a television size, and then a head unit takes the size of
 * its own screen too, which fills it without bars: Samsung's own library sends that. Should a head unit hang up on it twice
 * right after the first pictures, it gets the agreed size from then on. A size that the person has chosen always counts.
 */
internal class CarLinkPictureSize(context: Context, private val unit: String) {
    private val prefs = context.applicationContext.getSharedPreferences("carlink", Context.MODE_PRIVATE)
    private val key = "hung-up:$unit"
    /** The last connection sent something else than the agreed size. */
    @Volatile private var own = false

    fun choose(width: Int, height: Int, selection: DesktopVideoSelection): Pair<Int, Int>? =
        size(width, height, selection, prefs.getInt(key, 0)).also { own = it != null && selection.resolution == DesktopResolution.AUTO }

    fun ended(end: CarLinkEnd?, hadPicture: Boolean, seconds: Int) {
        if (!own) return
        val now = prefs.getInt(key, 0)
        val next = hangUps(now, end, hadPicture, seconds)
        if (next != now) prefs.edit().putInt(key, next).apply()
    }

    fun forget() = prefs.edit().remove(key).apply()

    companion object {
        private const val MOST = 2
        private const val AT_ONCE_S = 15

        fun size(width: Int, height: Int, selection: DesktopVideoSelection, hangUps: Int): Pair<Int, Int>? = when {
            selection.resolution != DesktopResolution.AUTO -> selection.initialGeometry().let { it.outW to it.outH }
            hangUps >= MOST -> null
            else -> DesktopGeometryPolicy.fit(width, height)?.let { it.width to it.height }
        }

        fun hangUps(before: Int, end: CarLinkEnd?, hadPicture: Boolean, seconds: Int): Int = when {
            end == null -> before // The driver or a cable: that says nothing about the picture.
            end.steady -> 0
            hadPicture && seconds <= AT_ONCE_S && end.reason in setOf(carlinkpro.sdk.Reason.LOST, carlinkpro.sdk.Reason.INVALID) -> before + 1
            else -> before
        }
    }
}
