package com.lensora.app.data.detection

import com.lensora.app.domain.detection.ValidationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkHeuristicsTest {

    @Test
    fun `rtsp banner plus camera keyword is strong`() {
        val keywords = NetworkHeuristics.matchedKeywords(
            title = "Hikvision IP Camera",
            server = "webserver",
            rtspBanner = "RTSP/1.0 200 OK"
        )
        val indicator = NetworkHeuristics.classify(listOf(80, 554), keywords, "RTSP/1.0 200 OK")
        assertTrue(indicator.isIndicator)
        assertEquals(ValidationStatus.STRONG, indicator.strength)
        assertNotNull(indicator.confidence)
    }

    @Test
    fun `rtsp port alone stays weak`() {
        val indicator = NetworkHeuristics.classify(listOf(554), emptyList(), null)
        assertTrue(indicator.isIndicator)
        assertEquals(ValidationStatus.WEAK, indicator.strength)
    }

    @Test
    fun `printer banner is not a camera indicator`() {
        val keywords = NetworkHeuristics.matchedKeywords("Office LaserJet", "HP HTTP Server", null)
        val indicator = NetworkHeuristics.classify(listOf(80, 443), keywords, null)
        assertFalse(indicator.isIndicator)
        assertEquals(ValidationStatus.UNVERIFIED, indicator.strength)
        assertNull(indicator.confidence)
    }

    @Test
    fun `unknown open port is not an indicator`() {
        val indicator = NetworkHeuristics.classify(listOf(8899), emptyList(), null)
        assertFalse(indicator.isIndicator)
    }
}
