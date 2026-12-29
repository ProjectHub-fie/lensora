package com.lensora.app.model.camera_detector

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ImageTransformTest {

    private val src = byteArrayOf(1, 2, 3, 4, 5, 6) // 3x2
    private val width = 3
    private val height = 2

    @Test
    fun `zero degrees keeps the frame unchanged`() {
        val out = ImageTransform.rotateGray(src, width, height, 0)
        assertArrayEquals(src, out.pixels)
        assertEquals(3, out.width)
        assertEquals(2, out.height)
    }

    @Test
    fun `ninety degrees rotates clockwise`() {
        val out = ImageTransform.rotateGray(src, width, height, 90)
        assertEquals(2, out.width)
        assertEquals(3, out.height)
        assertArrayEquals(byteArrayOf(4, 1, 5, 2, 6, 3), out.pixels)
    }

    @Test
    fun `one hundred eighty degrees flips both axes`() {
        val out = ImageTransform.rotateGray(src, width, height, 180)
        assertArrayEquals(byteArrayOf(6, 5, 4, 3, 2, 1), out.pixels)
    }

    @Test
    fun `two hundred seventy degrees rotates counter-clockwise`() {
        val out = ImageTransform.rotateGray(src, width, height, 270)
        assertEquals(2, out.width)
        assertEquals(3, out.height)
        assertArrayEquals(byteArrayOf(3, 6, 2, 5, 1, 4), out.pixels)
    }
}
