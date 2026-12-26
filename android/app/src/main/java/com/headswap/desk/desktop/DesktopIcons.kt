package com.headswap.desk.desktop

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import com.newera.launcher.apps.UniformIcon

/** The pictures of Android Desktop, with the outline that app icons have in the launcher too. */
internal object DesktopIcons {
    /** Runs on the loading thread. */
    fun uniform(source: Drawable, resources: Resources, size: Int): Drawable = UniformIcon.of(source, resources, size)

    /** Shown until the real icon is ready. */
    fun placeholder(size: Int): Drawable = GradientDrawable().apply { setColor(UniformIcon.PLATE); cornerRadius = size * UniformIcon.CORNER; setSize(size, size) }

    fun cover(bytes: ByteArray, resources: Resources, size: Int): Drawable? = try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { picture ->
            val edge = minOf(picture.width, picture.height)
            val left = (picture.width - edge) / 2; val top = (picture.height - edge) / 2
            val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            UniformIcon.round(Canvas(result), picture, Rect(left, top, left + edge, top + edge), size)
            BitmapDrawable(resources, result)
        }
    } catch (_: RuntimeException) {
        null
    }
}
