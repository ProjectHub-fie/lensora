package com.lensora.app.model.camera_detector

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Analysis of a real IR remote-control test.
 *
 * The user points a TV remote at the active camera and presses a button while
 * the app records per-frame infrared colour signal. If the camera ignores
 * infrared (IR-cut filter present) the signal stays flat; a genuine response
 * shows a transient well above the measured baseline noise.
 *
 * Pure Kotlin so the arithmetic is unit-testable without Android.
 */
object IrResponseAnalyzer {

    data class Sample(
        val chroma: Float,
        val luminance: Float,
        val timestampMs: Long = 0L,
        val blueOverGreen: Float = 0f,
        val redOverGreen: Float = 0f
    )

    data class Result(
        val responsive: Boolean,
        val inconclusive: Boolean,
        val baselineChroma: Float,
        val peakChroma: Float,
        val delta: Float,
        val noise: Float,
        val frames: Int,
        val conclusion: String
    )

    private fun baselineSamples(samples: List<Sample>, count: Int): List<Sample> =
        samples.take(count)

    fun analyse(samples: List<Sample>, baselineCount: Int = 10): Result {
        if (samples.size <= baselineCount + 2) {
            return Result(
                responsive = false,
                inconclusive = true,
                baselineChroma = 0f,
                peakChroma = 0f,
                delta = 0f,
                noise = 0f,
                frames = samples.size,
                conclusion = "Not enough frames were captured to test IR sensitivity."
            )
        }
        val baseline = samples.take(baselineCount).map { it.chroma }
        val active = samples.drop(baselineCount)
        val baselineMean = baseline.average().toFloat()
        var variance = 0.0
        for (v in baseline) {
            val d = v - baselineMean
            variance += d * d
        }
        val noise = max(sqrt(variance / baseline.size).toFloat(), 0.5f)
        val baselineBlueMean = baselineSamples(samples, baselineCount)
            .map { it.blueOverGreen }
            .average()
            .toFloat()
        val peakBlue = active.maxOf { it.blueOverGreen }
        val blueDelta = peakBlue - baselineBlueMean
        val peak = active.maxOf { it.chroma }
        val activeLuminance = active.map { it.luminance }.average().toFloat()
        val delta = peak - baselineMean

        if (activeLuminance < 6f) {
            return Result(
                responsive = false,
                inconclusive = true,
                baselineChroma = baselineMean,
                peakChroma = peak,
                delta = delta,
                noise = noise,
                frames = samples.size,
                conclusion = "The scene was too dark for a meaningful IR test " +
                    "(mean luminance ${activeLuminance.toInt()})."
            )
        }

        val brightTransient = delta > max(3f, 3f * noise) && peak > baselineMean * 1.10f + 1f
        // A TV remote LED also emits a faint visible red glow. Only a
        // blue+red (magenta) transient indicates light leaking past the
        // IR-cut filter; a red-only transient is ordinary visible light.
        val magentaTransient = blueDelta > max(1f, 0.20f * delta)
        val responsive = brightTransient && magentaTransient
        val conclusion = when {
            responsive ->
                "Camera responded to the remote with a magenta transient " +
                    "(signal +${"%.1f".format(java.util.Locale.US, delta)}, blue +${"%.1f".format(java.util.Locale.US, blueDelta)} " +
                    "above a noise floor of ${"%.2f".format(java.util.Locale.US, noise)}). " +
                    "This camera shows some infrared sensitivity."
            brightTransient ->
                "The remote produced a red-only transient (signal +${"%.1f".format(java.util.Locale.US, delta)}, " +
                    "blue ${"%.1f".format(java.util.Locale.US, blueDelta)}). That is the remote's visible red " +
                    "light, not evidence of infrared sensitivity."
            else ->
                "No measurable infrared response (change ${"%.1f".format(java.util.Locale.US, delta)}, " +
                    "noise ${"%.2f".format(java.util.Locale.US, noise)}). " +
                    "This camera most likely has an IR-cut filter; try the front camera."
        }
        return Result(
            responsive = responsive,
            inconclusive = false,
            baselineChroma = baselineMean,
            peakChroma = peak,
            delta = delta,
            noise = noise,
            frames = samples.size,
            conclusion = conclusion
        )
    }
}
