package com.lensora.app.model.camera_detector

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TemporalTrackerTest {

    @Test
    fun `candidate becomes stable after required hits`() {
        val tracker = TemporalTracker(requiredHits = 3)
        assertFalse(tracker.update(0.4f, 0.3f, 0.9f))
        assertFalse(tracker.update(0.4f, 0.3f, 0.9f))
        assertTrue(tracker.update(0.4f, 0.3f, 0.9f))
    }

    @Test
    fun `moved candidate resets stability`() {
        val tracker = TemporalTracker(requiredHits = 3)
        tracker.update(0.2f, 0.2f, 0.9f)
        tracker.update(0.2f, 0.2f, 0.9f)
        assertFalse("different bin should not be stable", tracker.update(0.9f, 0.9f, 0.9f))
    }
}
