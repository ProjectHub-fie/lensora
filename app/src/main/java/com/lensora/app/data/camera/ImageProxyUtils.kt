package com.lensora.app.data.camera

import android.graphics.ImageFormat
import androidx.camera.core.ImageProxy
import com.lensora.app.model.camera_detector.ImageTransform

/** An upright, stride-safe RGB/gray copy of a camera frame. */
data class FrameImage(
    val rgb: IntArray,
    val gray: ByteArray,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int
)

/**
 * YUV_420_888 -> ARGB / grayscale conversion that:
 *  - honours row and pixel strides (padded buffers are common on real devices),
 *  - never reads past the buffer end (the previous implementation could throw
 *    BufferUnderflowException on the last padded row and silently drop frames),
 *  - rotates the frame to match the upright preview,
 *  - optionally mirrors horizontally for the front camera.
 */
object ImageProxyUtils {

    fun isSupported(image: ImageProxy): Boolean =
        image.format == ImageFormat.YUV_420_888 && image.planes.size >= 3

    fun extract(image: ImageProxy, needRgb: Boolean, mirror: Boolean = false): FrameImage? {
        if (!isSupported(image)) return null
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) return null
        val gray = toGrayscale(image) ?: return null
        val rgb = if (needRgb) toRgb(image) ?: return null else IntArray(0)
        val rotation = image.imageInfo.rotationDegrees

        var outGray = gray
        var outRgb = rgb
        var outW = width
        var outH = height
        if (rotation != 0) {
            val rotatedGray = ImageTransform.rotateGray(outGray, outW, outH, rotation)
            outGray = rotatedGray.pixels
            outW = rotatedGray.width
            outH = rotatedGray.height
            if (needRgb) {
                outRgb = ImageTransform.rotateRgb(outRgb, width, height, rotation).pixels
            }
        }
        if (mirror) {
            outGray = flipGray(outGray, outW, outH)
            if (needRgb) outRgb = flipRgb(outRgb, outW, outH)
        }
        return FrameImage(outRgb, outGray, outW, outH, rotation)
    }

    fun toGrayscale(image: ImageProxy): ByteArray? {
        val plane = image.planes.getOrNull(0) ?: return null
        val buffer = plane.buffer
        val width = image.width
        val height = image.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val out = ByteArray(width * height)
        buffer.rewind()
        if (pixelStride == 1 && rowStride == width) {
            val copy = minOf(buffer.remaining(), out.size)
            buffer.get(out, 0, copy)
            return out
        }
        val row = ByteArray(rowStride.coerceAtLeast(width))
        for (y in 0 until height) {
            val remaining = buffer.remaining()
            if (remaining <= 0) break
            val toRead = minOf(rowStride, remaining)
            buffer.get(row, 0, toRead)
            var written = 0
            var i = 0
            while (written < width && i < toRead) {
                out[y * width + written] = row[i]
                written++
                i += pixelStride
            }
        }
        return out
    }

    fun toRgb(image: ImageProxy): IntArray? {
        val planes = image.planes
        if (planes.size < 3) return null
        val width = image.width
        val height = image.height
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val yBuffer = yPlane.buffer
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val uvRowStride = uPlane.rowStride
        val uvPixelStride = uPlane.pixelStride
        val out = IntArray(width * height)
        val yLimit = yBuffer.limit()
        val uLimit = uBuffer.limit()
        val vLimit = vBuffer.limit()

        var idx = 0
        for (y in 0 until height) {
            val yRowBase = y * yRowStride
            val uvRowBase = (y shr 1) * uvRowStride
            for (x in 0 until width) {
                val yIndex = yRowBase + x
                val yv = if (yIndex < yLimit) yBuffer.get(yIndex).toInt() and 0xFF else 0
                val uvIndex = uvRowBase + (x shr 1) * uvPixelStride
                val u = if (uvIndex < uLimit) (uBuffer.get(uvIndex).toInt() and 0xFF) - 128 else 0
                val v = if (uvIndex < vLimit) (vBuffer.get(uvIndex).toInt() and 0xFF) - 128 else 0
                val r = (yv + 1.402f * v).toInt().coerceIn(0, 255)
                val g = (yv - 0.344136f * u - 0.714136f * v).toInt().coerceIn(0, 255)
                val b = (yv + 1.772f * u).toInt().coerceIn(0, 255)
                out[idx++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    private fun flipGray(src: ByteArray, width: Int, height: Int): ByteArray {
        val out = ByteArray(src.size)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                out[row + x] = src[row + (width - 1 - x)]
            }
        }
        return out
    }

    private fun flipRgb(src: IntArray, width: Int, height: Int): IntArray {
        val out = IntArray(src.size)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                out[row + x] = src[row + (width - 1 - x)]
            }
        }
        return out
    }
}
