package com.lensora.app.model.camera_detector

/** A rotated plane of pixels with its new dimensions. */
data class RotatedImage<T>(val pixels: T, val width: Int, val height: Int)

/**
 * Rotates raw frame planes so analysis coordinates match the upright preview.
 * Camera sensors are usually mounted at 90 degrees; without this the overlay
 * boxes would be reported in a rotated coordinate space.
 */
object ImageTransform {

    fun rotateGray(src: ByteArray, width: Int, height: Int, degrees: Int): RotatedImage<ByteArray> {
        val rotation = normalise(degrees)
        if (rotation == 0) return RotatedImage(src, width, height)
        val swap = rotation == 90 || rotation == 270
        val outW = if (swap) height else width
        val outH = if (swap) width else height
        val out = ByteArray(outW * outH)
        for (y in 0 until outH) {
            for (x in 0 until outW) {
                val (sx, sy) = sourceCoords(x, y, width, height, rotation)
                out[y * outW + x] = src[sy * width + sx]
            }
        }
        return RotatedImage(out, outW, outH)
    }

    fun rotateRgb(src: IntArray, width: Int, height: Int, degrees: Int): RotatedImage<IntArray> {
        val rotation = normalise(degrees)
        if (rotation == 0) return RotatedImage(src, width, height)
        val swap = rotation == 90 || rotation == 270
        val outW = if (swap) height else width
        val outH = if (swap) width else height
        val out = IntArray(outW * outH)
        for (y in 0 until outH) {
            for (x in 0 until outW) {
                val (sx, sy) = sourceCoords(x, y, width, height, rotation)
                out[y * outW + x] = src[sy * width + sx]
            }
        }
        return RotatedImage(out, outW, outH)
    }

    private fun normalise(degrees: Int): Int {
        val d = ((degrees % 360) + 360) % 360
        return when (d) {
            45, 90, 135 -> 90
            180, 225 -> 180
            270, 315 -> 270
            else -> 0
        }
    }

    private fun sourceCoords(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        rotation: Int
    ): Pair<Int, Int> = when (rotation) {
        90 -> (y) to (height - 1 - x)
        180 -> (width - 1 - x) to (height - 1 - y)
        270 -> (width - 1 - y) to (x)
        else -> x to y
    }
}
