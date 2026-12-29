package com.lensora.app.model.camera_detector

import org.junit.Assert.assertTrue
import org.junit.Test

class InfraredSpotDetectorTest {

    private fun frameWithMagentaBlob(width: Int, height: Int, fill: Int): IntArray {
        val rgb = IntArray(width * height)
        val cx = width / 2
        val cy = height / 2
        for (y in 0 until height) {
            for (x in 0 until width) {
                val dx = x - cx
                val dy = y - cy
                val inside = dx * dx + dy * dy <= 36
                rgb[y * width + x] = if (inside) fill else 0xFF202020.toInt()
            }
        }
        return rgb
    }

    private val magentaRgb = (0xFFC85AE8).toInt() // r=200 g=90 b=232

    @Test
    fun `purple blob is flagged as possible IR source`() {
        val detector = InfraredSpotDetector()
        val spots = detector.detect(frameWithMagentaBlob(100, 80, magentaRgb), 100, 80)
        assertTrue("expected at least one IR candidate", spots.isNotEmpty())
    }

    @Test
    fun `a pure blue LED is not an IR signature`() {
        val spots = InfraredSpotDetector()
            .detect(frameWithMagentaBlob(100, 80, 0xFF0000FF.toInt()), 100, 80)
        assertTrue("blue LEDs lack the red-over-green IR leak", spots.isEmpty())
    }

    @Test
    fun `a pure red LED is not an IR signature`() {
        val spots = InfraredSpotDetector()
            .detect(frameWithMagentaBlob(100, 80, 0xFFFF0000.toInt()), 100, 80)
        assertTrue(spots.isEmpty())
    }

    @Test
    fun `a uniformly tinted frame is not a point emitter`() {
        val rgb = IntArray(100 * 80) { magentaRgb }
        assertTrue(InfraredSpotDetector().detect(rgb, 100, 80).isEmpty())
    }

    @Test
    fun `uniform dark scene yields no candidates`() {
        val rgb = IntArray(100 * 80) { 0xFF202020.toInt() }
        assertTrue(InfraredSpotDetector().detect(rgb, 100, 80).isEmpty())
    }

    @Test
    fun `pure white scene yields no IR colour signature`() {
        val rgb = IntArray(100 * 80) { 0xFFFFFFFF.toInt() }
        assertTrue(InfraredSpotDetector().detect(rgb, 100, 80).isEmpty())
    }
}
