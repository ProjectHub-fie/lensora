package com.lensora.app.model.camera_detector

import kotlin.math.max

/**
 * Tracks spatial candidates across real frames so a finding is only reported
 * when the *same* feature is present in several frames (temporal consistency).
 * A steady feature that only appears for one frame is not evidence.
 */
class TemporalTracker(
    private val gridX: Int = 20,
    private val gridY: Int = 16,
    private val requiredHits: Int = 4,
    private val maxAgeFrames: Int = 15
) {
    private class Track(
        var hits: Int,
        var lastFrame: Long,
        var score: Float,
        var firstFrame: Long
    )

    private val tracks = HashMap<Int, Track>()
    private var frameCounter = 0L
    var framesObserved: Long = 0L
        private set

    fun nextFrame() {
        frameCounter++
        framesObserved++
        val iterator = tracks.entries.iterator()
        while (iterator.hasNext()) {
            val e = iterator.next()
            if (frameCounter - e.value.lastFrame > maxAgeFrames) iterator.remove()
        }
    }

    /** Update with a candidate center. Returns true when candidate is stable. */
    fun update(centerX: Float, centerY: Float, score: Float): Boolean {
        val key = keyOf(centerX, centerY)
        val existing = tracks[key]
        if (existing == null) {
            tracks[key] = Track(1, frameCounter, score, frameCounter)
            return false
        }
        existing.hits++
        existing.lastFrame = frameCounter
        existing.score = max(existing.score, score)
        return existing.hits >= requiredHits
    }

    fun hits(centerX: Float, centerY: Float): Int = tracks[keyOf(centerX, centerY)]?.hits ?: 0

    fun firstSeenFrame(centerX: Float, centerY: Float): Long =
        tracks[keyOf(centerX, centerY)]?.firstFrame ?: frameCounter

    fun reset() {
        tracks.clear()
        frameCounter = 0L
        framesObserved = 0L
    }

    private fun keyOf(centerX: Float, centerY: Float): Int {
        val keyX = (centerX * gridX).toInt().coerceIn(0, gridX - 1)
        val keyY = (centerY * gridY).toInt().coerceIn(0, gridY - 1)
        return keyX * gridY + keyY
    }
}
