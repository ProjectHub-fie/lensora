package com.lensora.app.domain.scoring

import com.lensora.app.domain.detection.ConfidenceTier
import com.lensora.app.domain.detection.ValidationStatus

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
 *
 * A single weak indicator (for example one magnetic deviation, which speakers
 * and chargers also produce) must not be promoted to MODERATE: a category only
 * counts towards MODERATE/HIGH when its best validated observation reaches
 * [ValidationStatus.MODERATE].
 */
object ConfidenceCalibrator {

    fun calibrate(
        independentCategories: Int,
        totalSupportedCategories: Int,
        evidenceQuality: Float,
        hasStrongCameraVisual: Boolean
    ): CalibratedResult = calibrate(
        independentCategories = independentCategories,
        totalSupportedCategories = totalSupportedCategories,
        evidenceQuality = evidenceQuality,
        strongestCategory = if (hasStrongCameraVisual) ValidationStatus.MODERATE else ValidationStatus.WEAK,
        hasCameraVisual = hasStrongCameraVisual
    )

    fun calibrate(
        independentCategories: Int,
        totalSupportedCategories: Int,
        evidenceQuality: Float,
        strongestCategory: ValidationStatus?,
        hasCameraVisual: Boolean = false
    ): CalibratedResult {
        if (totalSupportedCategories <= 0) {
            return CalibratedResult(
                tier = ConfidenceTier.UNVERIFIED,
                score = 0f,
                reason = "No supported detector could execute on this device."
            )
        }
        if (independentCategories <= 0) {
            return CalibratedResult(
                tier = ConfidenceTier.LOW,
                score = 0.1f * evidenceQuality.coerceIn(0f, 1f),
                reason = "No significant camera indicators were found by the detectors that ran."
            )
        }
        val strongest = strongestCategory ?: ValidationStatus.UNVERIFIED
        if (strongest.rank < ValidationStatus.MODERATE.rank) {
            return CalibratedResult(
                tier = ConfidenceTier.LOW,
                score = 0.2f + 0.2f * evidenceQuality.coerceIn(0f, 1f),
                reason = "Only weak indicators were recorded; they are not reliable camera evidence."
            )
        }
        val categoryFactor = (independentCategories / 3f).coerceAtMost(1f)
        val strengthFactor = strongest.rank / ValidationStatus.STRONG.rank.toFloat()
        val score = (
            0.45f * categoryFactor +
                0.25f * evidenceQuality.coerceIn(0f, 1f) +
                0.20f * strengthFactor +
                0.10f
            ).coerceIn(0f, 1f)

        // HIGH needs corroboration from different physical sources. Two
        // non-visual proxies (e.g. a magnetic wobble plus an open RTSP port)
        // stay MODERATE: neither is camera-specific on its own.
        val corroborated = independentCategories >= 2 &&
            (hasCameraVisual || independentCategories >= 3)
        val tier = if (corroborated) ConfidenceTier.HIGH else ConfidenceTier.MODERATE
        val reason = when (tier) {
            ConfidenceTier.HIGH ->
                "Multiple independent indicators ($independentCategories categories) warrant investigation."
            ConfidenceTier.MODERATE ->
                "One indicator category requires manual inspection."
            else -> "No significant camera indicators found."
        }
        return CalibratedResult(tier = tier, score = score, reason = reason)
    }
}
