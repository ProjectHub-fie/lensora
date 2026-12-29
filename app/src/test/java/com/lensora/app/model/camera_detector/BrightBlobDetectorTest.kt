package com.lensora.app.model.camera_detector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrightBlobDetectorTest {

    private fun makeCircle(width: Int, height: Int, cx: Float, cy: Float, radius: Int, fill: Int): ByteArray {
        val gray = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val dx = x - cx
                val dy = y - cy
                if (dx * dx + dy * dy <= radius * radius) {
                    gray[y * width + x] = fill.toByte()
                } else {
                    gray[y * width + x] = 12.toByte()
                }
            }
        }
        return gray
    }

    @Test
    fun `bright circle is detected`() {
        val w = 120
        val h = 90
        val gray = makeCircle(w, h, 60f, 45f, 12, 235)
        val detector = BrightBlobDetector()
        val candidates = detector.detect(gray, w, h)

        assertTrue("expected at least one candidate", candidates.isNotEmpty())
        val top = candidates.first()
        assertTrue("score should be high for a perfect circle", top.score > 0.7f)
        assertTrue("center near expected", kotlin.math.abs(top.centerX - 0.5f) < 0.12f)
        assertTrue("center near expected", kotlin.math.abs(top.centerY - 0.5f) < 0.12f)
    }

    @Test
    fun `dark frame yields no candidates`() {
        val w = 120
        val h = 90
        val gray = ByteArray(w * h) { 10 }
        val candidates = BrightBlobDetector().detect(gray, w, h)
        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `long thin bar is rejected by circularity`() {
        val w = 120
        val h = 90
        val gray = ByteArray(w * h)
        for (y in 40 until 50) {
            for (x in 10 until 110) {
                gray[y * w + x] = 230.toByte()
            }
        }
        val candidates = BrightBlobDetector().detect(gray, w, h)
        assertTrue("bar must not be a circular lens candidate", candidates.isEmpty())
    }

    @Test
    fun `otsu threshold separates dark and bright populations`() {
        val gray = ByteArray(200)
        var i = 0
        while (i < 100) { gray[i] = 20.toByte(); i++ }
        while (i < 200) { gray[i] = 220.toByte(); i++ }
        val t = BrightBlobDetector().otsuThreshold(gray)
        assertTrue("threshold should sit at the lower population boundary", t in 0..40)
    }
}
