package com.headswap.desk.desktop

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable

/** Gives every app icon the same outline and size, so the car screen reads as one set. */
internal object DesktopIcons {
    private const val PLATE = 0xff2a3946.toInt()
    private fun radius(size: Int) = size * .24f

    /** What the opaque part of an icon looks like, measured on a square bitmap. */
    data class Shape(val left: Int, val top: Int, val right: Int, val bottom: Int, val opaque: Int) {
        val width get() = right - left
        val height get() = bottom - top
        /** A square or round icon is already complete. A bare symbol needs a plate behind it. */
        val complete: Boolean get() = width > 0 && height > 0 && opaque >= .74f * width * height &&
            minOf(width, height) >= .85f * maxOf(width, height)
    }

    fun shape(size: Int, alpha: (Int, Int) -> Int): Shape {
        var left = size; var top = size; var right = 0; var bottom = 0; var opaque = 0
        for (y in 0 until size) for (x in 0 until size) if (alpha(x, y) > 128) {
            opaque++
            if (x < left) left = x
            if (x >= right) right = x + 1
            if (y < top) top = y
            bottom = y + 1
        }
        return if (opaque == 0) Shape(0, 0, 0, 0, 0) else Shape(left, top, right, bottom, opaque)
    }

    /** Runs on the loading thread. An icon that cannot be redrawn is shown as Android gives it. */
    fun uniform(source: Drawable, resources: Resources, size: Int): Drawable = try {
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        if (source is AdaptiveIconDrawable) {
            val layers = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val outside = size / 4 // The visible part is 72 of the 108 units of each layer.
            Canvas(layers).let { layer ->
                for (part in listOf(source.background, source.foreground)) {
                    part?.setBounds(-outside, -outside, size + outside, size + outside)
                    part?.draw(layer)
                }
            }
            round(canvas, layers, Rect(0, 0, size, size), size)
        } else {
            val picture = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            source.setBounds(0, 0, size, size)
            source.draw(Canvas(picture))
            val pixels = IntArray(size * size).also { picture.getPixels(it, 0, size, 0, 0, size, size) }
            val shape = shape(size) { x, y -> pixels[y * size + x] ushr 24 }
            val content = Rect(shape.left, shape.top, shape.right, shape.bottom)
            when {
                shape.opaque == 0 -> return source
                shape.complete -> canvas.drawBitmap(picture, content, Rect(0, 0, size, size), Paint(Paint.FILTER_BITMAP_FLAG))
                else -> {
                    canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), radius(size), radius(size),
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PLATE })
                    val scale = size * .66f / maxOf(shape.width, shape.height)
                    val w = shape.width * scale; val h = shape.height * scale
                    canvas.drawBitmap(picture, content,
                        RectF((size - w) / 2, (size - h) / 2, (size + w) / 2, (size + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
                }
            }
        }
        BitmapDrawable(resources, result)
    } catch (_: RuntimeException) {
        source
    }

    /** Shown until the real icon is ready. */
    fun placeholder(size: Int): Drawable = GradientDrawable().apply { setColor(PLATE); cornerRadius = radius(size); setSize(size, size) }

    fun cover(bytes: ByteArray, resources: Resources, size: Int): Drawable? = try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { picture ->
            val edge = minOf(picture.width, picture.height)
            val left = (picture.width - edge) / 2; val top = (picture.height - edge) / 2
            val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            round(Canvas(result), picture, Rect(left, top, left + edge, top + edge), size)
            BitmapDrawable(resources, result)
        }
    } catch (_: RuntimeException) {
        null
    }

    private fun round(canvas: Canvas, picture: Bitmap, part: Rect, size: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setRectToRect(RectF(part), RectF(0f, 0f, size.toFloat(), size.toFloat()), Matrix.ScaleToFit.FILL)
            })
        }
        canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), radius(size), radius(size), paint)
    }
}
