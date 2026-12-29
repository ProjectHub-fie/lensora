package com.lensora.app.domain

import com.lensora.app.domain.detection.ConfidenceTier
import com.lensora.app.domain.detection.ValidationStatus
import com.lensora.app.domain.scoring.ConfidenceCalibrator
import org.junit.Assert.assertEquals
import org.junit.Test

class ConfidenceCalibratorTest {

    @Test
    fun `nothing supported yields unverified`() {
        val r = ConfidenceCalibrator.calibrate(0, 0, 0.0f, false)
        assertEquals(ConfidenceTier.UNVERIFIED, r.tier)
    }

    @Test
    fun `zero categories but supported modules yields low`() {
        val r = ConfidenceCalibrator.calibrate(0, 3, 0.0f, false)
        assertEquals(ConfidenceTier.LOW, r.tier)
    }

    @Test
    fun `one category yields moderate`() {
        val r = ConfidenceCalibrator.calibrate(1, 3, 0.8f, true)
        assertEquals(ConfidenceTier.MODERATE, r.tier)
    }

    @Test
    fun `two categories yield high`() {
        val r = ConfidenceCalibrator.calibrate(2, 3, 0.7f, true)
        assertEquals(ConfidenceTier.HIGH, r.tier)
    }

    @Test
    fun `two non visual categories stay moderate`() {
        val r = ConfidenceCalibrator.calibrate(
            independentCategories = 2,
            totalSupportedCategories = 3,
            evidenceQuality = 0.7f,
            strongestCategory = ValidationStatus.MODERATE,
            hasCameraVisual = false
        )
        assertEquals(ConfidenceTier.MODERATE, r.tier)
    }

    @Test
    fun `three independent categories reach high without visual evidence`() {
        val r = ConfidenceCalibrator.calibrate(
            independentCategories = 3,
            totalSupportedCategories = 3,
            evidenceQuality = 0.7f,
            strongestCategory = ValidationStatus.MODERATE,
            hasCameraVisual = false
        )
        assertEquals(ConfidenceTier.HIGH, r.tier)
    }

    @Test
    fun `score is bounded between zero and one`() {
        val r = ConfidenceCalibrator.calibrate(2, 3, 0.9f, true)
        assert(r.score in 0f..1f)
    }
}
