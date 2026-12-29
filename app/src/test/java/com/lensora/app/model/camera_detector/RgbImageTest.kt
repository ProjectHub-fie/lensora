package com.lensora.app.model.camera_detector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RgbImageTest {

    @Test
    fun `rgb to gray uses luminance coefficients`() {
        val rgb = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt())
        val gray = RgbImage.toGray(rgb)
        assertEquals(0, gray[0].toInt() and 0xFF)
        assertEquals(255, gray[1].toInt() and 0xFF)
    }

    @Test
    fun `bilinear resize changes dimensions`() {
        val src = IntArray(10 * 10) { 0xFF4080C0.toInt() }
        val out = RgbImage.resize(src, 10, 10, 4, 4)
        assertEquals(16, out.size)
        val center = out[7]
        assertTrue("channel b close to original", (center and 0xFF) in 180..200)
    }
}
