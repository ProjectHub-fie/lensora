package com.lensora.app.model.camera_detector

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Tuning parameters for the optical lens-candidate analyser. */
data class OpticalParams(
    val minBrightness: Int = 185,
    val minAreaRatio: Float = 0.00004f,
    val maxAreaRatio: Float = 0.08f,
    val minCircularity: Float = 0.45f,
    val minFillRatio: Float = 0.32f,
    /** A pixel must exceed its local background by this much to count as specular. */
    val localContrastDelta: Int = 30,
    /** A lens aperture must be this much darker than its local background. */
    val darkContrastDelta: Int = 32
)

enum class CandidateKind {
    /** Small, round, high-contrast feature consistent with a lens or lens reflection. */
    LENS_LIKE,

    /** Bright spot without the structure expected from a lens (lamp, LED, window). */
    SPECULAR_REFLECTION,

    /** Large or frame-touching bright/dark area (ceiling light, window, sky, shadow). */
    BRIGHT_SOURCE
}

/** Frame-level measurements produced alongside the candidates. */
data class OpticalFrameAnalysis(
    val candidates: List<LensCandidate>,
    val brightRegionCount: Int,
    val meanLuminance: Float,
    val contrastStd: Float,
    val threshold: Int
)

/** A lens-like reflection candidate in normalized image coordinates. */
data class LensCandidate(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val centerX: Float,
    val centerY: Float,
    val radius: Float,
    val areaPx: Int,
    val circularity: Float,
    val fillRatio: Float,
    val meanBrightness: Float,
    val score: Float,
    val annulusContrast: Float = 0f,
    val annulusDarkFraction: Float = 0f,
    val edgeContrast: Float = 0f,
    val aspectRatio: Float = 1f,
    val kind: CandidateKind = CandidateKind.SPECULAR_REFLECTION,
    val reasons: List<String> = emptyList(),
    val isDarkAperture: Boolean = false
) {
    val isLensLike: Boolean get() = kind == CandidateKind.LENS_LIKE
}

/**
 * Optical lens-candidate analyser.
 *
 * Two independent passes over the *actual* frame:
 *  1. Specular pass - bright regions that stand out from their local background.
 *  2. Aperture pass - small dark circular regions surrounded by a brighter rim,
 *     the shape a camera lens presents when a phone is pointed at it.
 *
 * Both passes use connected-component labelling, radial circularity, bbox fill
 * ratio, local contrast (integral-image background), edge energy and the chosen
 * scanning region. A candidate is only ever a hint: mirrors, lamps and glossy
 * objects produce the same shapes and nothing here proves a camera exists.
 */
class BrightBlobDetector(private val params: OpticalParams = OpticalParams()) {

    fun detect(gray: ByteArray, width: Int, height: Int): List<LensCandidate> =
        detect(gray, null, width, height, ScanRegion.full())

    fun detect(
        gray: ByteArray,
        rgb: IntArray?,
        width: Int,
        height: Int,
        region: ScanRegion = ScanRegion.CENTER
    ): List<LensCandidate> = analyse(gray, rgb, width, height, region).candidates

    fun analyse(
        gray: ByteArray,
        rgb: IntArray?,
        width: Int,
        height: Int,
        region: ScanRegion = ScanRegion.CENTER
    ): OpticalFrameAnalysis {
        val size = width * height
        if (size == 0 || gray.size < size || width < 8 || height < 8) {
            return OpticalFrameAnalysis(emptyList(), 0, 0f, 0f, 0)
        }

        val integral = FrameStats.integralImage(gray, width, height)
        val globalMean = FrameStats.boxMean(integral, width, height, 0, 0, width - 1, height - 1)
        val globalStd = FrameStats.stdDev(gray, size, globalMean.toFloat())
        val otsu = otsuThreshold(gray)
        val brightThreshold = max(
            max(otsu, params.minBrightness),
            (globalMean + globalStd).toInt().coerceAtMost(250)
        )

        // Thresholding is deliberately global: a per-pixel local-contrast test
        // erodes the interior of a bright spot and would destroy the very
        // circular shape we are trying to measure. Contrast against the local
        // surround is verified per connected component in [analyseBlobs].
        val brightMask = ByteArray(size)
        val darkMask = ByteArray(size)
        val darkThreshold = min(92, (globalMean - globalStd).toInt().coerceAtLeast(30))
        for (idx in 0 until size) {
            val v = gray[idx].toInt() and 0xFF
            if (v >= brightThreshold) brightMask[idx] = 1
            if (v <= darkThreshold) darkMask[idx] = 1
        }

        val brightBlobs = BlobOps.label(brightMask, gray, width, height)
        val darkBlobs = BlobOps.label(darkMask, null, width, height)
        val candidates = ArrayList<LensCandidate>(8)
        candidates += analyseBlobs(brightMask, brightBlobs, gray, rgb, width, height, region, isDark = false)
        candidates += analyseBlobs(darkMask, darkBlobs, gray, rgb, width, height, region, isDark = true)
        return OpticalFrameAnalysis(
            candidates = candidates.sortedByDescending { it.score }.take(8),
            brightRegionCount = brightBlobs.size,
            meanLuminance = globalMean.toFloat(),
            contrastStd = globalStd.toFloat(),
            threshold = brightThreshold
        )
    }

    /** Kept public: unit tests and diagnostics validate the threshold directly. */
    fun otsuThreshold(gray: ByteArray): Int {
        if (gray.isEmpty()) return 128
        val hist = IntArray(256)
        for (v in gray) hist[v.toInt() and 0xFF]++
        val total = gray.size
        var sum = 0L
        for (t in 0 until 256) sum += t.toLong() * hist[t]
        var sumB = 0L
        var wB = 0
        var best = 0
        var bestVariance = -1.0
        for (t in 0 until 256) {
            wB += hist[t]
            if (wB == 0 || wB == total) continue
            val wF = total - wB
            sumB += t.toLong() * hist[t]
            val mB = sumB.toDouble() / wB
            val mF = (sum - sumB).toDouble() / wF
            val variance = wB.toDouble() * wF.toDouble() * (mB - mF) * (mB - mF)
            if (variance > bestVariance) {
                bestVariance = variance
                best = t
            }
        }
        return best
    }

    private fun analyseBlobs(
        mask: ByteArray,
        blobs: List<Blob>,
        gray: ByteArray,
        rgb: IntArray?,
        width: Int,
        height: Int,
        region: ScanRegion,
        isDark: Boolean
    ): List<LensCandidate> {
        val size = width * height
        val minArea = (params.minAreaRatio * size).coerceAtLeast(if (isDark) 14f else 2f)
        val maxArea = params.maxAreaRatio * size
        val candidates = ArrayList<LensCandidate>()

        for (b in blobs) {
            if (b.area < minArea || b.area > maxArea) continue
            val touchesBorder = b.minX <= 1 || b.minY <= 1 ||
                b.maxX >= width - 2 || b.maxY >= height - 2
            val aspect = if (b.height > 0) b.width.toFloat() / b.height.toFloat() else 99f
            if (aspect !in 0.55f..1.8f) continue

            val circularity = FrameStats.radialCompactness(mask, width, b)
            if (circularity < params.minCircularity) continue
            val bboxArea = (b.width * b.height).toFloat()
            val fillRatio = if (bboxArea > 0f) b.area / bboxArea else 0f
            if (fillRatio < params.minFillRatio) continue

            val pad = max(3, min(b.width, b.height) / 2)
            val blobMean = FrameStats.meanInBox(
                gray, width, b.minX, b.minY, b.maxX, b.maxY, includeOnly = mask
            )
            val ring = FrameStats.ringStats(
                gray, width, height, b.minX, b.minY, b.maxX, b.maxY, pad, blobMean
            )
            val edge = FrameStats.boundaryEdgeStrength(gray, mask, width, height, b)
            val meanBright = if (isDark) blobMean else b.meanIntensity
            val centerX = b.cx / width
            val centerY = b.cy / height
            val areaRatio = b.area.toFloat() / size
            val focus = region.centerWeight(centerX, centerY)

            val brightnessNorm = if (isDark) (1f - meanBright / 255f) else (meanBright / 255f)
            val contrastNorm = (abs(ring.contrast) / 160f).coerceIn(0f, 1f)
            val edgeNorm = (edge / 90f).coerceIn(0f, 1f)
            val sizeNorm = when {
                areaRatio < 0.00008f -> 1f
                areaRatio < 0.002f -> 0.92f
                areaRatio < 0.01f -> 0.80f
                areaRatio < 0.05f -> 0.55f
                else -> 0.30f
            }

            val structural = 0.32f * circularity +
                0.22f * contrastNorm +
                0.16f * edgeNorm +
                0.12f * brightnessNorm +
                0.10f * fillRatio +
                0.08f * focus
            // Large circular regions are down-weighted by sizeNorm; only a
            // frame-touching region (a lamp, window or sky) is penalised.
            val penalty = if (touchesBorder) 0.20f else 0f
            val score = (structural * (0.75f + 0.25f * sizeNorm) - penalty).coerceIn(0f, 1f)

            val lensLike = !touchesBorder &&
                circularity >= 0.62f &&
                abs(ring.contrast) >= (if (isDark) {
                    max(34f, params.darkContrastDelta.toFloat())
                } else {
                    max(40f, params.localContrastDelta.toFloat())
                }) &&
                (if (isDark) ring.brightFraction >= 0.45f else ring.darkFraction >= 0.40f) &&
                areaRatio <= 0.006f &&
                aspect in 0.68f..1.47f &&
                score >= 0.50f && focus > 0f

            val kind = when {
                lensLike -> CandidateKind.LENS_LIKE
                touchesBorder || areaRatio > 0.006f -> CandidateKind.BRIGHT_SOURCE
                else -> CandidateKind.SPECULAR_REFLECTION
            }

            val reasons = buildList {
                add(if (isDark) "dark circular aperture" else "bright compact region")
                add("circularity " + fmt(circularity))
                add("local contrast " + abs(ring.contrast).toInt())
                if (isDark) {
                    add("bright rim ${(ring.brightFraction * 100).toInt()}%")
                } else {
                    add("dark surround ${(ring.darkFraction * 100).toInt()}%")
                }
                add("area " + fmt(areaRatio * 100f) + "% of frame")
                add("fill ratio " + fmt(fillRatio))
                if (rgb != null && b.cx.toInt() in 0 until width && b.cy.toInt() in 0 until height) {
                    val sat = FrameStats.saturationAt(rgb, width, b.cx.toInt(), b.cy.toInt())
                    add("saturation ${(sat * 100).toInt()}%")
                }
                add(if (focus > 0f) "inside scan region" else "outside scan region")
                if (touchesBorder) add("touches frame edge (likely a light source)")
            }

            candidates.add(
                LensCandidate(
                    left = b.minX / width.toFloat(),
                    top = b.minY / height.toFloat(),
                    right = (b.maxX + 1).coerceAtMost(width) / width.toFloat(),
                    bottom = (b.maxY + 1).coerceAtMost(height) / height.toFloat(),
                    centerX = centerX,
                    centerY = centerY,
                    radius = sqrt(b.area / PI.toFloat()) / min(width, height).toFloat(),
                    areaPx = b.area,
                    circularity = circularity,
                    fillRatio = fillRatio,
                    meanBrightness = meanBright,
                    score = score,
                    annulusContrast = ring.contrast,
                    annulusDarkFraction = if (isDark) ring.brightFraction else ring.darkFraction,
                    edgeContrast = edge,
                    aspectRatio = aspect,
                    kind = kind,
                    reasons = reasons,
                    isDarkAperture = isDark
                )
            )
        }
        return candidates
    }

    private fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.2f", v)
}
