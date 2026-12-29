package com.lensora.app.model.camera_detector

import kotlin.math.abs

/** Normalised rectangular region of the camera frame, (0,0) top-left. */
data class ScanRegion(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    fun contains(x: Float, y: Float): Boolean =
        x >= left && x <= right && y >= top && y <= bottom

    /** 1 at the region centre, 0.55 at the region edge, 0 outside. */
    fun centerWeight(x: Float, y: Float): Float {
        if (!contains(x, y) || width <= 0f || height <= 0f) return 0f
        val nx = (x - left) / width * 2f - 1f
        val ny = (y - top) / height * 2f - 1f
        return (1f - 0.45f * ((abs(nx) + abs(ny)) / 2f)).coerceIn(0.55f, 1f)
    }

    companion object {
        fun full(): ScanRegion = ScanRegion()
        val CENTER: ScanRegion = ScanRegion(0.10f, 0.08f, 0.90f, 0.92f)
    }
}
