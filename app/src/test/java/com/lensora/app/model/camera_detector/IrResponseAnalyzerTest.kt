package com.lensora.app.model.camera_detector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IrResponseAnalyzerTest {

    private fun sample(chroma: Float, luminance: Float = 40f) =
        IrResponseAnalyzer.Sample(
            chroma = chroma,
            luminance = luminance,
            blueOverGreen = chroma * 0.5f,
            redOverGreen = chroma * 0.5f
        )

    @Test
    fun `transient spike above noise is a real IR response`() {
        val samples = (0 until 10).map { sample(5f) } +
            listOf(sample(5f), sample(6f), sample(42f), sample(7f), sample(5f))
        val result = IrResponseAnalyzer.analyse(samples)
        assertFalse(result.inconclusive)
        assertTrue(result.responsive)
        assertEquals(42f, result.peakChroma, 0.01f)
        assertTrue(result.conclusion.contains("responded"))
    }

    @Test
    fun `flat signal is not a response`() {
        val samples = (0 until 20).map { sample(5f + (it % 2) * 0.1f) }
        val result = IrResponseAnalyzer.analyse(samples)
        assertFalse(result.inconclusive)
        assertFalse(result.responsive)
    }

    @Test
    fun `too few samples is inconclusive`() {
        val result = IrResponseAnalyzer.analyse((0 until 5).map { sample(5f) })
        assertTrue(result.inconclusive)
        assertFalse(result.responsive)
    }

    @Test
    fun `red only transient is not evidence of infrared`() {
        val baseline = (0 until 10).map {
            IrResponseAnalyzer.Sample(5f, 40f, blueOverGreen = 0.2f, redOverGreen = 4.8f)
        }
        val redSpike = listOf(
            IrResponseAnalyzer.Sample(42f, 40f, blueOverGreen = 0.3f, redOverGreen = 41.7f)
        )
        val result = IrResponseAnalyzer.analyse(baseline + redSpike + baseline.take(3))
        assertFalse(result.inconclusive)
        assertFalse(result.responsive)
        assertTrue(result.conclusion.contains("red-only"))
    }

    @Test
    fun `dark scene is inconclusive instead of falsely negative`() {
        val samples = (0 until 10).map { sample(5f, luminance = 30f) } +
            (0 until 5).map { sample(60f, luminance = 1f) }
        val result = IrResponseAnalyzer.analyse(samples)
        assertTrue(result.inconclusive)
        assertFalse(result.responsive)
        assertTrue(result.conclusion.contains("too dark"))
    }
}
