package com.lensora.app.model.camera_detector

import kotlin.math.PI
import kotlin.math.sqrt

data class IrParams(
    val minScore: Float = 55f,
    val minAreaRatio: Float = 0.00002f,
    val maxAreaRatio: Float = 0.02f,
    val minBrightness: Int = 100,
    val minFillRatio: Float = 0.35f
)

data class IrCandidate(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
    val peakBlue: Int,
    val meanBrightness: Float,
    val score: Float
)

/**
 * Possible infrared source detector.
 *
 * Cameras that leak infrared often render IR emitters as bright, colour-saturated
 * pink/magenta spots (blue and red channels elevated relative to green). This
 * detector scores pixels on that colour signature, thresholds, segments connected
 * regions and applies geometric filters.
 *
 * Detecting a purple spot does NOT prove an IR source is a hidden camera; many
 * benign gadgets (TV remotes, sensors, sunlight) produce identical signatures.
 */
class InfraredSpotDetector(private val params: IrParams = IrParams()) {

    fun detect(rgb: IntArray, width: Int, height: Int): List<IrCandidate> {
        val size = width * height
        if (size == 0 || rgb.size < size) return emptyList()
        val scores = FloatArray(size)
        for (i in 0 until size) {
            val c = rgb[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val bright = maxOf(r, g, b)
            if (bright < 60) { scores[i] = 0f; continue }
            // IR-leak colour signature: blue and red strongly above green.
            val blueDom = (b - g).coerceAtLeast(0)
            val redDom = (r - g).coerceAtLeast(0)
            val chroma = maxOf(blueDom, redDom)
            scores[i] = chroma * (bright / 255f)
        }
        val mask = ByteArray(size)
        for (i in 0 until size) {
            if (scores[i] >= params.minScore) mask[i] = 1
        }
        val blobs = BlobOps.label(mask, null, width, height)
        val minArea = (params.minAreaRatio * size).coerceAtLeast(2f)
        val maxArea = params.maxAreaRatio * size
        val minDim = minOf(width, height).toFloat()
        val fourPi = 4f * PI.toFloat()

        val out = ArrayList<IrCandidate>()
        for (b in blobs) {
            if (b.area < minArea || b.area > maxArea) continue
            val bboxArea = (b.width * b.height).toFloat()
            val fillRatio = if (bboxArea > 0f) b.area / bboxArea else 0f
            if (fillRatio < params.minFillRatio) continue
            var peakBlue = 0
            var sumBright = 0L
            var maxS = 0f
            for (y in b.minY..b.maxY) {
                for (x in b.minX..b.maxX) {
                    val idx = y * width + x
                    if (mask[idx].toInt() == 1) {
                        val c = rgb[idx]
                        val bl = c and 0xFF
                        if (bl > peakBlue) peakBlue = bl
                        val br = maxOf((c shr 16) and 0xFF, (c shr 8) and 0xFF, bl)
                        sumBright += br
                        if (scores[idx] > maxS) maxS = scores[idx]
                    }
                }
            }
            val meanBright = if (b.area > 0) sumBright.toFloat() / b.area else 0f
            val brightnessNorm = (meanBright / 255f).coerceIn(0f, 1f)
            val scoreNorm = (maxS / 255f).coerceIn(0f, 1f)
            val score = (0.6f * scoreNorm + 0.4f * brightnessNorm).coerceIn(0f, 1f)
            val radius = sqrt(b.area / PI.toFloat()) / minDim
            out.add(
                IrCandidate(
                    left = b.minX / width.toFloat(),
                    top = b.minY / height.toFloat(),
                    right = (b.maxX + 1).coerceAtMost(width) / width.toFloat(),
                    bottom = (b.maxY + 1).coerceAtMost(height) / height.toFloat(),
                    centerX = b.cx / width.toFloat(),
                    centerY = b.cy / height.toFloat(),
                    radius = radius,
                    peakBlue = peakBlue,
                    meanBrightness = meanBright,
                    score = score
                )
            )
        }
        return out.sortedByDescending { it.score }
    }
}
