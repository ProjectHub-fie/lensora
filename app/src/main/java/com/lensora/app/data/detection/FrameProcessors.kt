package com.lensora.app.data.detection

import com.lensora.app.data.ai.LiteRtObjectDetector
import com.lensora.app.data.local.Sensitivity
import com.lensora.app.data.local.UserSettings
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.Evidence
import com.lensora.app.domain.detection.EvidenceType
import com.lensora.app.model.camera_detector.BrightBlobDetector
import com.lensora.app.model.camera_detector.InfraredSpotDetector
import com.lensora.app.model.camera_detector.OpticalParams
import com.lensora.app.model.camera_detector.TemporalTracker
import javax.inject.Inject

/** A drawable overlay box in normalized image coordinates. */
data class OverlayBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val label: String,
    val score: Float,
    val colorKey: String
)

data class FrameResult(
    val overlays: List<OverlayBox> = emptyList(),
    val evidence: List<Evidence> = emptyList()
)

/** Processes one camera frame into overlays and (optionally) accrue findings. */
interface CameraFrameProcessor {
    fun process(
        rgb: IntArray,
        gray: ByteArray,
        width: Int,
        height: Int,
        frameIndex: Long,
        settings: UserSettings
    ): FrameResult

    fun reset()
}

private val OPTICAL_PARAMS_BY_SENSITIVITY = mapOf(
    Sensitivity.LOW to OpticalParams(minBrightness = 205, minAreaRatio = 0.00015f, minCircularity = 0.72f, minFillRatio = 0.5f),
    Sensitivity.MEDIUM to OpticalParams(minBrightness = 185, minAreaRatio = 0.00008f, minCircularity = 0.6f, minFillRatio = 0.4f),
    Sensitivity.HIGH to OpticalParams(minBrightness = 160, minAreaRatio = 0.00004f, minCircularity = 0.5f, minFillRatio = 0.28f)
)

class OpticalFrameProcessor @Inject constructor() : CameraFrameProcessor {
    private val detectors = HashMap<Sensitivity, BrightBlobDetector>()
    private val tracker = TemporalTracker(requiredHits = 4)
    private var frameCount = 0L
    private val emitted = HashSet<String>()

    override fun reset() {
        tracker.reset()
        emitted.clear()
        frameCount = 0L
    }

    override fun process(
        rgb: IntArray,
        gray: ByteArray,
        width: Int,
        height: Int,
        frameIndex: Long,
        settings: UserSettings
    ): FrameResult {
        frameCount++
        val detector = detectors.getOrPut(settings.opticalSensitivity) {
            BrightBlobDetector(OPTICAL_PARAMS_BY_SENSITIVITY[settings.opticalSensitivity] ?: OpticalParams())
        }
        val candidates = detector.detect(gray, width, height)
        tracker.nextFrame()
        val overlays = ArrayList<OverlayBox>()
        val evidence = ArrayList<Evidence>()
        for (c in candidates) {
            val stable = tracker.update(c.centerX, c.centerY, c.score)
            if (c.score >= 0.5f || stable) {
                overlays.add(
                    OverlayBox(
                        left = c.left, top = c.top, right = c.right, bottom = c.bottom,
                        label = "Reflection ${(c.score * 100).toInt()}%",
                        score = c.score,
                        colorKey = "optical"
                    )
                )
            }
            if (stable) {
                val key = "${(c.centerX * 20).toInt()}-${(c.centerY * 16).toInt()}"
                if (emitted.add(key)) {
                    evidence.add(
                        Evidence(
                            source = DetectionSource.OPTICAL,
                            timestamp = System.currentTimeMillis(),
                            evidenceType = EvidenceType.OPTICAL_REFLECTION,
                            observation = "Bright, roughly circular reflection candidate detected at " +
                                "${(c.centerX * 100).toInt()}%, ${(c.centerY * 100).toInt()}% of the frame with " +
                                "circularity ${(c.circularity * 100).toInt()}% and average brightness ${c.meanBrightness.toInt()}.",
                            confidence = c.score,
                            limitations = "Reflections from mirrors, glass, lamps and normal lenses can look identical. " +
                                "This is a visual hint for manual inspection, not proof of a hidden camera.",
                            coordinates = floatArrayOf(c.left, c.top, c.right, c.bottom),
                            meta = mapOf(
                                "circularity" to "%.2f".format(c.circularity),
                                "brightness" to c.meanBrightness.toInt().toString(),
                                "score" to "%.2f".format(c.score)
                            )
                        )
                    )
                }
            }
        }
        return FrameResult(overlays, evidence)
    }
}

class InfraredFrameProcessor @Inject constructor() : CameraFrameProcessor {
    private val detector = InfraredSpotDetector()
    private val tracker = TemporalTracker(requiredHits = 3)
    private var frameCount = 0L
    private val emitted = HashSet<String>()

    override fun reset() {
        tracker.reset()
        emitted.clear()
        frameCount = 0L
    }

    override fun process(
        rgb: IntArray,
        gray: ByteArray,
        width: Int,
        height: Int,
        frameIndex: Long,
        settings: UserSettings
    ): FrameResult {
        frameCount++
        val spots = detector.detect(rgb, width, height)
        tracker.nextFrame()
        val overlays = ArrayList<OverlayBox>()
        val evidence = ArrayList<Evidence>()
        for (c in spots) {
            val stable = tracker.update(c.centerX, c.centerY, c.score)
            if (c.score >= 0.5f || stable) {
                overlays.add(
                    OverlayBox(
                        left = c.left, top = c.top, right = c.right, bottom = c.bottom,
                        label = "IR source? ${(c.score * 100).toInt()}%",
                        score = c.score,
                        colorKey = "ir"
                    )
                )
            }
            if (stable) {
                val key = "${(c.centerX * 20).toInt()}-${(c.centerY * 16).toInt()}"
                if (emitted.add(key)) {
                    evidence.add(
                        Evidence(
                            source = DetectionSource.INFRARED,
                            timestamp = System.currentTimeMillis(),
                            evidenceType = EvidenceType.IR_EMISSION,
                            observation = "A pixel region with a strong infrared colour signature (elevated blue/red) " +
                                "was observed. Common benign sources: TV remotes, IR motion sensors, sunlight. " +
                                "Perform the IR compatibility test before interpreting this.",
                            confidence = c.score,
                            limitations = "Most rear cameras have an IR-cut filter; front cameras often do not. " +
                                "An ordinary phone camera cannot detect every IR source.",
                            coordinates = floatArrayOf(c.left, c.top, c.right, c.bottom),
                            meta = mapOf("peakBlue" to c.peakBlue.toString())
                        )
                    )
                }
            }
        }
        return FrameResult(overlays, evidence)
    }
}

class AiFrameProcessor @Inject constructor(
    private val detector: LiteRtObjectDetector
) : CameraFrameProcessor {
    private var frameCount = 0L

    override fun reset() {
        frameCount = 0L
    }

    override fun process(
        rgb: IntArray,
        gray: ByteArray,
        width: Int,
        height: Int,
        frameIndex: Long,
        settings: UserSettings
    ): FrameResult {
        frameCount++
        if (frameCount % settings.aiInferenceEveryNFrames != 0L) return FrameResult()
        if (!detector.loaded) {
            detector.load(threads = settings.aiThreads)
        }
        val objects = detector.detect(rgb, width, height, threshold = 0.5f)
        if (objects.isEmpty()) return FrameResult()
        val overlays = objects.map {
            OverlayBox(
                left = it.left, top = it.top, right = it.right, bottom = it.bottom,
                label = "${it.label} ${(it.score * 100).toInt()}%",
                score = it.score,
                colorKey = "ai"
            )
        }
        val evidence = objects.filter { it.score >= 0.6f }.map {
            Evidence(
                source = DetectionSource.AI,
                timestamp = System.currentTimeMillis(),
                evidenceType = EvidenceType.OBJECT_DETECTED,
                observation = "On-device model detected '${it.label}' " +
                    "(confidence ${(it.score * 100).toInt()}%). " +
                    "The bundled model is a generic COCO object detector; it does not classify hidden cameras.",
                confidence = it.score,
                limitations = LiteRtObjectDetector.MODEL_LICENSE + " Model is not a dedicated hidden-camera classifier.",
                coordinates = floatArrayOf(it.left, it.top, it.right, it.bottom),
                deviceInfo = "LiteRT ${LiteRtObjectDetector.MODEL_VERSION}"
            )
        }
        return FrameResult(overlays, evidence)
    }
}
