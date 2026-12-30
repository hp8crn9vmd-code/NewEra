package com.headswap.desk.mirror

/** MediaProjection centers the captured display and fits it uniformly into the video surface. */
internal data class MirrorGeometry(
    val videoWidth: Int,
    val videoHeight: Int,
    val screenWidth: Int,
    val screenHeight: Int,
    val rotation: Int,
) {
    data class Point(val x: Float, val y: Float)

    private val scale = minOf(videoWidth.toFloat() / screenWidth, videoHeight.toFloat() / screenHeight)
    private val left = (videoWidth - screenWidth * scale) / 2f
    private val top = (videoHeight - screenHeight * scale) / 2f

    fun map(x: Int, y: Int): Point? {
        val screenX = (x - left) / scale
        val screenY = (y - top) / scale
        if (screenX < 0f || screenX >= screenWidth || screenY < 0f || screenY >= screenHeight) return null
        return Point(screenX.coerceAtMost(screenWidth - 1f), screenY.coerceAtMost(screenHeight - 1f))
    }
}
