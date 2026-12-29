package com.lensora.app.model.camera_detector

/**
 * Tracks spatial candidates across frames so a finding reported only when
 * it is temporally stable, reducing flicker false positives.
 */
class TemporalTracker(
    private val gridX: Int = 20,
    private val gridY: Int = 16,
    private val requiredHits: Int = 4,
    private val maxAgeFrames: Int = 15
) {
    private data class Track(var hits: Int, var lastFrame: Long, var score: Float)

    private val tracks = HashMap<Int, Track>()
    private var frameCounter = 0L

    fun nextFrame() {
        frameCounter++
        val it = tracks.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (frameCounter - e.value.lastFrame > maxAgeFrames) it.remove()
        }
    }

    /** Update with a candidate center. Returns true when candidate becomes stable. */
    fun update(centerX: Float, centerY: Float, score: Float): Boolean {
        val keyX = (centerX * gridX).toInt().coerceIn(0, gridX - 1)
        val keyY = (centerY * gridY).toInt().coerceIn(0, gridY - 1)
        val key = keyX * gridY + keyY
        val t = tracks[key]
        if (t == null) {
            tracks[key] = Track(1, frameCounter, score)
            return false
        }
        t.hits++
        t.lastFrame = frameCounter
        t.score = maxOf(t.score, score)
        return t.hits >= requiredHits
    }

    fun reset() {
        tracks.clear()
        frameCounter = 0L
    }
}
