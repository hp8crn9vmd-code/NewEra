package com.headswap.desk.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable

/** A pane of glass: the ground shines through, light falls on it from above and runs along its edge. */
internal class Glass(private val density: Float, radiusDp: Int = InterfaceDesign.CARD_RADIUS_DP) : Drawable() {
    private val radius = radiusDp * density
    private val pane = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density }

    override fun onBoundsChange(b: Rect) {
        val top = b.top.toFloat()
        val bottom = maxOf(b.bottom.toFloat(), top + 1)
        // The light ends at the same depth on every card, so a tall one does not look like another material.
        pane.shader = LinearGradient(0f, top, 0f, top + LIGHT_DP * density, InterfaceDesign.GLASS_LIT, InterfaceDesign.GLASS, Shader.TileMode.CLAMP)
        edge.shader = LinearGradient(b.left.toFloat(), top, b.right.toFloat(), bottom,
            intArrayOf(InterfaceDesign.GLASS_EDGE_LIT, InterfaceDesign.GLASS_EDGE, InterfaceDesign.GLASS_EDGE_FAR), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        canvas.drawRoundRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), radius, radius, pane)
        val half = edge.strokeWidth / 2
        canvas.drawRoundRect(b.left + half, b.top + half, b.right - half, b.bottom - half, radius - half, radius - half, edge)
    }

    override fun getOutline(outline: Outline) { outline.setRoundRect(bounds, radius); outline.alpha = 0f }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object { const val LIGHT_DP = 200 }
}

/** The ground behind the glass: black, with two faint lights that stand still while the page moves. */
internal class GlassGround : Drawable() {
    private val near = Paint(Paint.DITHER_FLAG)
    private val far = Paint(Paint.DITHER_FLAG)

    override fun onBoundsChange(b: Rect) {
        val size = maxOf(b.width(), b.height(), 1).toFloat()
        val none = InterfaceDesign.GROUND_LIGHT and 0x00FFFFFF
        near.shader = RadialGradient(b.left + b.width() * 0.88f, b.top + size * 0.04f, size * 0.62f, InterfaceDesign.GROUND_LIGHT, none, Shader.TileMode.CLAMP)
        far.shader = RadialGradient(b.left + b.width() * 0.05f, b.top + b.height() * 0.78f, size * 0.55f, InterfaceDesign.GROUND_LIGHT and 0xB0FFFFFF.toInt(), none, Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawColor(InterfaceDesign.BACKGROUND)
        canvas.drawRect(bounds, near)
        canvas.drawRect(bounds, far)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
}
