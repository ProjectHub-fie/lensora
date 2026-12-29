package com.lensora.app.data.camera

import androidx.camera.core.ImageProxy

/** YUV_420_888 -> ARGB int array / grayscale byte array helpers. */
object ImageProxyUtils {

    fun toGrayscale(image: ImageProxy): ByteArray {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val width = image.width
        val height = image.height
        val out = ByteArray(width * height)
        if (rowStride == width) {
            buffer.rewind()
            buffer.get(out)
            return out
        }
        buffer.rewind()
        val row = ByteArray(rowStride)
        for (y in 0 until height) {
            buffer.get(row, 0, rowStride)
            System.arraycopy(row, 0, out, y * width, width)
        }
        return out
    }

    fun toRgb(image: ImageProxy): IntArray {
        val width = image.width
        val height = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val uvRowStride = uPlane.rowStride
        val uvPixelStride = uPlane.pixelStride
        val out = IntArray(width * height)
        var idx = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                val yIndex = y * yRowStride + x
                val uvIndex = (y shr 1) * uvRowStride + (x shr 1) * uvPixelStride
                val yv = yBuffer.get(yIndex).toInt() and 0xFF
                val u = (uBuffer.get(uvIndex).toInt() and 0xFF) - 128
                val v = (vBuffer.get(uvIndex).toInt() and 0xFF) - 128
                val r = (yv + 1.402f * v).toInt().coerceIn(0, 255)
                val g = (yv - 0.344136f * u - 0.714136f * v).toInt().coerceIn(0, 255)
                val b = (yv + 1.772f * u).toInt().coerceIn(0, 255)
                out[idx++] = -0x1000000 or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    /** Whether planes look like YUV_420_888 with the expected layout. */
    fun isSupported(image: ImageProxy): Boolean =
        image.format == android.graphics.ImageFormat.YUV_420_888 &&
            image.planes.size >= 3
}
