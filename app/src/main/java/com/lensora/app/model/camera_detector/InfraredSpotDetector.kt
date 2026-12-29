package com.lensora.app.model.camera_detector

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class IrParams(
    val minScore: Float = 55f,
    val minAreaRatio: Float = 0.00002f,
    val maxAreaRatio: Float = 0.02f,
    val minBrightness: Int = 140,
    val minFillRatio: Float = 0.30f,
    val minCircularity: Float = 0.45f,
    val minBlueOverGreen: Int = 30,
    val minRedOverGreen: Int = 8,
    val minSaturation: Float = 0.25f
)

/** Frame-wide infrared colour measurements taken from the actual pixels. */
data class IrFrameMetrics(
    val meanLuminance: Float,
    val meanChroma: Float,
    val peakChroma: Int,
    val purplePixelFraction: Float,
    val frameTintFraction: Float,
    val meanBlueOverGreen: Float = 0f,
    val meanRedOverGreen: Float = 0f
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
    val peakRed: Int,
    val meanBrightness: Float,
    val saturation: Float,
    val circularity: Float,
    val score: Float,
    val likelyEmitter: Boolean,
    val reasons: List<String> = emptyList()
)

data class IrFrameAnalysis(
    val candidates: List<IrCandidate>,
    val metrics: IrFrameMetrics
)

/**
 * Possible infrared source detector.
 *
 * Cameras without an IR-cut filter render infrared emitters as small, saturated
 * magenta/violet spots: both red and blue channels rise above green. The colour
 * signature is necessary but not sufficient - a purple LED or a magenta object
 * looks identical - so this detector only ever produces *candidates*. The UI
 * requires the user to verify camera IR sensitivity with a known IR source
 * (a TV remote) before any candidate is treated as IR evidence.
 *
 * Explicitly rejected as non-IR colour signatures:
 *  - white / neutral light (no chroma),
 *  - a pure blue LED (red is not elevated above green),
 *  - a pure red LED (blue is not elevated above green).
 */
class InfraredSpotDetector(private val params: IrParams = IrParams()) {

    fun detect(rgb: IntArray, width: Int, height: Int): List<IrCandidate> =
        analyse(rgb, width, height).candidates

    fun analyse(rgb: IntArray, width: Int, height: Int): IrFrameAnalysis {
        val size = width * height
        if (size == 0 || rgb.size < size) {
            return IrFrameAnalysis(emptyList(), IrFrameMetrics(0f, 0f, 0, 0f, 0f))
        }

        val mask = ByteArray(size)
        var lumSum = 0L
        var chromaSum = 0L
        var blueOverGreenSum = 0L
        var redOverGreenSum = 0L
        var peakChroma = 0
        var purple = 0
        var tinted = 0
        for (i in 0 until size) {
            val c = rgb[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val brightness = max(r, max(g, b))
            lumSum += brightness
            val bOverG = b - g
            val rOverG = r - g
            val chroma = max(bOverG, 0) + max(rOverG, 0)
            chromaSum += chroma
            blueOverGreenSum += max(bOverG, 0)
            redOverGreenSum += max(rOverG, 0)
            if (chroma > peakChroma) peakChroma = chroma

            val saturation = if (brightness == 0) 0f else
                (brightness - min(r, min(g, b))).toFloat() / brightness

            val purpleSignature = bOverG >= params.minBlueOverGreen &&
                rOverG >= params.minRedOverGreen &&
                brightness >= params.minBrightness &&
                saturation >= params.minSaturation
            if (chroma >= 40) tinted++
            if (purpleSignature) {
                purple++
                if (brightness >= params.minBrightness && chroma >= params.minScore) mask[i] = 1
            }
        }

        val metrics = IrFrameMetrics(
            meanLuminance = lumSum.toFloat() / size,
            meanChroma = chromaSum.toFloat() / size,
            peakChroma = peakChroma,
            purplePixelFraction = purple.toFloat() / size,
            frameTintFraction = tinted.toFloat() / size,
            meanBlueOverGreen = blueOverGreenSum.toFloat() / size,
            meanRedOverGreen = redOverGreenSum.toFloat() / size
        )

        val blobs = BlobOps.label(mask, null, width, height)
        val minArea = (params.minAreaRatio * size).coerceAtLeast(2f)
        val maxArea = params.maxAreaRatio * size
        val minDim = min(width, height).toFloat()
        val candidates = ArrayList<IrCandidate>()

        for (b in blobs) {
            if (b.area < minArea || b.area > maxArea) continue
            val bboxArea = (b.width * b.height).toFloat()
            val fillRatio = if (bboxArea > 0f) b.area / bboxArea else 0f
            if (fillRatio < params.minFillRatio) continue
            val circularity = FrameStats.radialCompactness(mask, width, b)
            if (circularity < params.minCircularity) continue

            var peakBlue = 0
            var peakRed = 0
            var peakBright = 0
            var peakSat = 0f
            var peakScore = 0f
            var peakRedOverGreen = 0
            var peakBlueOverGreen = 0
            for (y in b.minY..b.maxY) {
                for (x in b.minX..b.maxX) {
                    val idx = y * width + x
                    if (mask[idx].toInt() != 1) continue
                    val c = rgb[idx]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val bl = c and 0xFF
                    val br = max(r, max(g, bl))
                    if (bl > peakBlue) peakBlue = bl
                    if (r > peakRed) peakRed = r
                    if (br > peakBright) peakBright = br
                    val sat = if (br == 0) 0f else (br - min(r, min(g, bl))).toFloat() / br
                    if (sat > peakSat) peakSat = sat
                    if (r - g > peakRedOverGreen) peakRedOverGreen = r - g
                    if (bl - g > peakBlueOverGreen) peakBlueOverGreen = bl - g
                    val chroma = max(bl - g, 0) + max(r - g, 0)
                    if (chroma > peakScore) peakScore = chroma.toFloat()
                }
            }
            val areaRatio = b.area.toFloat() / size
            val brightnessNorm = (peakBright / 255f).coerceIn(0f, 1f)
            val score = (0.55f * (peakScore / 255f).coerceIn(0f, 1f) +
                0.25f * brightnessNorm +
                0.20f * circularity).coerceIn(0f, 1f)
            val likelyEmitter = circularity >= 0.52f &&
                fillRatio >= 0.40f &&
                areaRatio <= 0.01f &&
                peakBright >= 170 &&
                peakSat >= 0.30f &&
                score >= 0.45f

            val reasons = buildList {
                add("blue above green by $peakBlueOverGreen")
                add("red above green by $peakRedOverGreen")
                add("blue peak $peakBlue, red peak $peakRed")
                add("saturation ${(peakSat * 100).toInt()}%")
                add("circularity ${"%.2f".format(java.util.Locale.US, circularity)}")
                add("area ${"%.3f".format(java.util.Locale.US, areaRatio * 100f)}% of frame")
                if (!likelyEmitter) add("structure too weak for a point emitter")
            }

            candidates.add(
                IrCandidate(
                    left = b.minX / width.toFloat(),
                    top = b.minY / height.toFloat(),
                    right = (b.maxX + 1).coerceAtMost(width) / width.toFloat(),
                    bottom = (b.maxY + 1).coerceAtMost(height) / height.toFloat(),
                    centerX = b.cx / width.toFloat(),
                    centerY = b.cy / height.toFloat(),
                    radius = sqrt(b.area / PI.toFloat()) / minDim,
                    peakBlue = peakBlue,
                    peakRed = peakRed,
                    meanBrightness = peakBright.toFloat(),
                    saturation = peakSat,
                    circularity = circularity,
                    score = score,
                    likelyEmitter = likelyEmitter,
                    reasons = reasons
                )
            )
        }
        return IrFrameAnalysis(
            candidates = candidates.sortedByDescending { it.score },
            metrics = metrics
        )
    }
}
