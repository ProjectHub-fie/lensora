package com.lensora.app.domain.scoring

import com.lensora.app.domain.detection.ConfidenceTier

data class CalibratedResult(
    val tier: ConfidenceTier,
    val score: Float,
    val reason: String
)

/**
 * Maps fusion inputs to a calibrated priority tier.
 *
 * The resulting values are investigation priorities, not evidence that a
 * hidden camera exists. Correlated detectors (optical/infrared/AI all share
 * the phone camera) are counted as a single independent category, never summed.
 */
object ConfidenceCalibrator {

    fun calibrate(
        independentCategories: Int,
        totalSupportedCategories: Int,
        evidenceQuality: Float,
        hasStrongCameraVisual: Boolean
    ): CalibratedResult {
        val ranAnything = totalSupportedCategories > 0
        if (!ranAnything) {
            return CalibratedResult(
                tier = ConfidenceTier.UNVERIFIED,
                score = 0f,
                reason = "No supported detector could execute on this device."
            )
        }
        if (independentCategories == 0) {
            return CalibratedResult(
                tier = ConfidenceTier.LOW,
                score = 0.1f * evidenceQuality.coerceIn(0f, 1f),
                reason = "No significant camera indicators were found by the detectors that ran."
            )
        }
        val categoryFactor = (independentCategories / 3f).coerceAtMost(1f)
        val strongFactor = if (hasStrongCameraVisual) 1f else 0.6f
        val score = (0.55f * categoryFactor + 0.3f * evidenceQuality.coerceIn(0f, 1f) + 0.15f * strongFactor)
            .coerceIn(0f, 1f)

        val tier = when {
            independentCategories >= 2 -> ConfidenceTier.HIGH
            independentCategories == 1 -> ConfidenceTier.MODERATE
            else -> ConfidenceTier.LOW
        }
        val reason = when (tier) {
            ConfidenceTier.HIGH ->
                "Multiple independent indicators ($independentCategories categories) warrant investigation."
            ConfidenceTier.MODERATE ->
                "One indicator category requires manual inspection."
            ConfidenceTier.LOW ->
                "No significant camera indicators found."
            ConfidenceTier.UNVERIFIED ->
                "Insufficient evidence to make a useful classification."
        }
        return CalibratedResult(tier = tier, score = score, reason = reason)
    }
}
