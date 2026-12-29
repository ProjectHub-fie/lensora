package com.lensora.app.model.camera_detector

/** Pure image helpers operating on ARGB int arrays (0xAARRGGBB). */
object RgbImage {

    fun toGray(rgb: IntArray): ByteArray {
        val out = ByteArray(rgb.size)
        for (i in rgb.indices) {
            val c = rgb[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            out[i] = ((0.299f * r + 0.587f * g + 0.114f * b).toInt().coerceIn(0, 255)).toByte()
        }
        return out
    }

    /** Bilinear resize of an ARGB image. */
    fun resize(rgb: IntArray, srcW: Int, srcH: Int, dstW: Int, dstH: Int): IntArray {
        val out = IntArray(dstW * dstH)
        val xRatio = srcW.toFloat() / dstW
        val yRatio = srcH.toFloat() / dstH
        for (y in 0 until dstH) {
            val srcY = y * yRatio
            val y0 = srcY.toInt().coerceIn(0, srcH - 1)
            val y1 = (y0 + 1).coerceAtMost(srcH - 1)
            val fy = srcY - y0
            for (x in 0 until dstW) {
                val srcX = x * xRatio
                val x0 = srcX.toInt().coerceIn(0, srcW - 1)
                val x1 = (x0 + 1).coerceAtMost(srcW - 1)
                val fx = srcX - x0
                val c00 = rgb[y0 * srcW + x0]
                val c01 = rgb[y0 * srcW + x1]
                val c10 = rgb[y1 * srcW + x0]
                val c11 = rgb[y1 * srcW + x1]
                out[y * dstW + x] = bilinear(c00, c01, c10, c11, fx, fy)
            }
        }
        return out
    }

    private fun bilinear(c00: Int, c01: Int, c10: Int, c11: Int, fx: Float, fy: Float): Int {
        val a = ((c00 shr 24) and 0xFF)
        val r = bilinearChannel((c00 shr 16) and 0xFF, (c01 shr 16) and 0xFF, (c10 shr 16) and 0xFF, (c11 shr 16) and 0xFF, fx, fy)
        val g = bilinearChannel((c00 shr 8) and 0xFF, (c01 shr 8) and 0xFF, (c10 shr 8) and 0xFF, (c11 shr 8) and 0xFF, fx, fy)
        val b = bilinearChannel(c00 and 0xFF, c01 and 0xFF, c10 and 0xFF, c11 and 0xFF, fx, fy)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun bilinearChannel(v00: Int, v01: Int, v10: Int, v11: Int, fx: Float, fy: Float): Int {
        val top = v00 + ((v01 - v00) * fx).toInt()
        val bottom = v10 + ((v11 - v10) * fx).toInt()
        return (top + ((bottom - top) * fy).toInt()).coerceIn(0, 255)
    }
}
