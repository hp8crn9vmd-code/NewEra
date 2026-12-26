package com.headswap.desk.cluster

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView

/**
 * The next turn from the notification every navigation app keeps while it guides: Google Maps, Waze and others. Their
 * layouts are not documented and change, so nothing here depends on the name of a field: the words and the shape of the
 * arrow decide, and a card that isn't understood gives no hint.
 */
internal class RouteNotificationCard(private val context: Context) {
    private var lastPicture: IntArray? = null
    private var lastTurn: Int? = null

    fun parse(pkg: String, note: Notification, includeRoad: Boolean): ClusterNavigationHint? {
        val fields = FIELDS.mapNotNull { note.extras.getCharSequence(it)?.toString() }
        val arrow = runCatching { note.getLargeIcon()?.loadDrawable(context)?.let(::turn) }.getOrNull()
        NavigationHintParser.notification(fields, arrow, includeRoad)?.let { return it }
        @Suppress("DEPRECATION")
        val cards = listOfNotNull(note.bigContentView, note.contentView, note.headsUpContentView)
        for (card in cards) runCatching { custom(pkg, card, arrow, includeRoad) }.getOrNull()?.let { return it }
        return null
    }

    private fun custom(pkg: String, card: RemoteViews, arrow: Int?, includeRoad: Boolean): ClusterNavigationHint? {
        val app = context.createPackageContext(pkg, Context.CONTEXT_RESTRICTED)
        // Standard RemoteViews inflater, with restricted package resources and no foreign code.
        // Never attach the result, click its actions or execute any PendingIntent.
        val texts = ArrayList<String>()
        val pictures = ArrayList<Drawable>()
        collect(card.apply(app, FrameLayout(app)), texts, pictures)
        return NavigationHintParser.notification(texts, pictures.firstNotNullOfOrNull(::turn) ?: arrow, includeRoad)
    }

    private fun collect(view: View, texts: MutableList<String>, pictures: MutableList<Drawable>) {
        if (view.visibility != View.VISIBLE || texts.size + pictures.size > 40) return
        when (view) {
            is TextView -> view.text?.toString()?.takeIf { it.isNotBlank() }?.let { texts += it }
            is ImageView -> view.drawable?.let { pictures += it }
            is ViewGroup -> for (i in 0 until view.childCount) collect(view.getChildAt(i), texts, pictures)
        }
    }

    /** The distance changes every second, the arrow rarely. */
    private fun turn(drawable: Drawable): Int? {
        val side = ArrowReader.SIDE
        val pixels = IntArray(side * side)
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val old = Rect(drawable.bounds)
        try {
            drawable.setBounds(0, 0, side, side)
            drawable.draw(Canvas(bitmap))
            bitmap.getPixels(pixels, 0, side, 0, 0, side, side)
        } finally { drawable.bounds = old; bitmap.recycle() }
        if (lastPicture?.contentEquals(pixels) == true) return lastTurn
        return ArrowReader.picture(pixels).also { lastPicture = pixels; lastTurn = it }
    }

    companion object {
        const val GOOGLE_MAPS = "com.google.android.apps.maps"
        const val WAZE = "com.waze"
        private val FIELDS = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TITLE_BIG, Notification.EXTRA_TEXT,
            Notification.EXTRA_BIG_TEXT, "android.shortCriticalText")

        /** Decided without looking at what the notification says. */
        fun accepts(sbn: StatusBarNotification, ownPackage: String): Boolean = sbn.isOngoing && sbn.packageName != ownPackage &&
            (sbn.packageName == GOOGLE_MAPS || sbn.packageName == WAZE || sbn.notification.category == Notification.CATEGORY_NAVIGATION)
    }
}
