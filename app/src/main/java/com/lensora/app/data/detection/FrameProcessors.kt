package com.lensora.app.data.detection

import com.lensora.app.data.ai.AiModelStatus
import com.lensora.app.data.ai.LiteRtObjectDetector
import com.lensora.app.data.camera.FrameImage
import com.lensora.app.data.local.Sensitivity
import com.lensora.app.data.local.UserSettings
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.Evidence
import com.lensora.app.domain.detection.EvidenceType
import com.lensora.app.domain.detection.HardwareSupport
import com.lensora.app.domain.detection.ValidationStatus
import com.lensora.app.model.camera_detector.BrightBlobDetector
import com.lensora.app.model.camera_detector.CandidateKind
import com.lensora.app.model.camera_detector.InfraredSpotDetector
import com.lensora.app.model.camera_detector.IrResponseAnalyzer
import com.lensora.app.model.camera_detector.OpticalParams
import com.lensora.app.model.camera_detector.ScanRegion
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

/** A real, measured value displayed under the preview. */
data class Measurement(val label: String, val value: String)

data class FrameResult(
    val overlays: List<OverlayBox> = emptyList(),
    val evidence: List<Evidence> = emptyList(),
    val measurements: List<Measurement> = emptyList(),
    val statusNote: String? = null,
    val hardwareSupported: Boolean = true
)

/** Processes one real camera frame into overlays, measurements and findings. */
interface CameraFrameProcessor {
    val requiresRgb: Boolean
    fun process(frame: FrameImage, settings: UserSettings): FrameResult
    fun reset()
}

/** Optional switchable probe implemented by the infrared processor. */
interface IrCapabilityProbe {
    fun beginIrTest()
    fun isIrTestActive(): Boolean
    fun finishIrTest(): IrResponseAnalyzer.Result
    fun irTestResult(): IrResponseAnalyzer.Result?

    /** The active lens changed, so any previous sensitivity result is invalid. */
    fun onActiveCameraChanged()
}

private val OPTICAL_PARAMS_BY_SENSITIVITY = mapOf(
    Sensitivity.LOW to OpticalParams(
        minBrightness = 205,
        minAreaRatio = 0.00006f,
        minCircularity = 0.62f,
        minFillRatio = 0.45f
    ),
    Sensitivity.MEDIUM to OpticalParams(
        minBrightness = 185,
        minAreaRatio = 0.00004f,
        minCircularity = 0.45f,
        minFillRatio = 0.32f
    ),
    Sensitivity.HIGH to OpticalParams(
        minBrightness = 160,
        minAreaRatio = 0.00002f,
        minCircularity = 0.38f,
        minFillRatio = 0.26f
    )
)

class OpticalFrameProcessor @Inject constructor() : CameraFrameProcessor {
    override val requiresRgb = false

    private val detectors = HashMap<Sensitivity, BrightBlobDetector>()
    private val tracker = TemporalTracker(requiredHits = 4, maxAgeFrames = 20)
    private var frames = 0L
    private val emitted = HashSet<String>()

    override fun reset() {
        tracker.reset()
        emitted.clear()
        frames = 0L
    }

    @Synchronized
    override fun process(frame: FrameImage, settings: UserSettings): FrameResult {
        frames++
        val detector = detectors.getOrPut(settings.opticalSensitivity) {
            BrightBlobDetector(
                OPTICAL_PARAMS_BY_SENSITIVITY[settings.opticalSensitivity] ?: OpticalParams()
            )
        }
        val analysis = detector.analyse(
            gray = frame.gray,
            rgb = if (frame.rgb.isNotEmpty()) frame.rgb else null,
            width = frame.width,
            height = frame.height,
            region = ScanRegion.CENTER
        )
        tracker.nextFrame()

        val overlays = ArrayList<OverlayBox>()
        val evidence = ArrayList<Evidence>()
        var lensLikeCount = 0

        for (candidate in analysis.candidates) {
            if (candidate.score < 0.42f) continue
            if (candidate.centerX !in 0f..1f || candidate.centerY !in 0f..1f) continue
            val hits = if (candidate.isLensLike) {
                tracker.update(candidate.centerX, candidate.centerY, candidate.score)
                tracker.hits(candidate.centerX, candidate.centerY)
            } else {
                0
            }
            if (candidate.isLensLike) lensLikeCount++
            if (overlays.size < 6) {
                overlays.add(
                    OverlayBox(
                        left = candidate.left,
                        top = candidate.top,
                        right = candidate.right,
                        bottom = candidate.bottom,
                        label = if (candidate.isLensLike) {
                            "Lens-like ${(candidate.score * 100).toInt()}%"
                        } else {
                            "Reflection ${(candidate.score * 100).toInt()}%"
                        },
                        score = candidate.score,
                        colorKey = if (candidate.isLensLike) "optical" else "reflection"
                    )
                )
            }
            if (!candidate.isLensLike || hits < 4) continue

            val key = "${(candidate.centerX * 20).toInt()}-${(candidate.centerY * 16).toInt()}"
            if (!emitted.add(key)) continue
            val stability = (hits / 8f).coerceAtMost(1f)
            val confidence = (candidate.score * (0.7f + 0.3f * stability)).coerceIn(0f, 1f)
            val validation = when {
                candidate.score >= 0.72f && hits >= 8 -> ValidationStatus.STRONG
                candidate.score >= 0.58f -> ValidationStatus.MODERATE
                else -> ValidationStatus.WEAK
            }
            evidence.add(
                Evidence(
                    source = DetectionSource.OPTICAL,
                    timestamp = System.currentTimeMillis(),
                    evidenceType = EvidenceType.OPTICAL_REFLECTION,
                    observation = "Lens-like optical candidate at " +
                        "${(candidate.centerX * 100).toInt()}%, " +
                        "${(candidate.centerY * 100).toInt()}% of the frame. " +
                        "Circularity ${"%.2f".format(java.util.Locale.US, candidate.circularity)}, " +
                        "local contrast ${candidate.annulusContrast.toInt()}, " +
                        "area ${candidate.areaPx} px, present in $hits consecutive analyses.",
                    confidence = confidence,
                    validation = validation,
                    supportsCameraFinding = true,
                    hardwareSupport = HardwareSupport.AVAILABLE,
                    limitations = "Mirrors, glass, glossy objects, LEDs and real lenses produce " +
                        "the same circular reflection. This is a hint for manual inspection, " +
                        "not proof of a hidden camera.",
                    coordinates = floatArrayOf(
                        candidate.left, candidate.top, candidate.right, candidate.bottom
                    ),
                    reasons = candidate.reasons,
                    meta = mapOf(
                        "circularity" to "%.2f".format(java.util.Locale.US, candidate.circularity),
                        "localContrast" to candidate.annulusContrast.toInt().toString(),
                        "areaPx" to candidate.areaPx.toString(),
                        "hits" to hits.toString(),
                        "kind" to candidate.kind.name
                    )
                )
            )
        }

        val measurements = listOf(
            Measurement("Frames analysed", frames.toString()),
            Measurement("Bright regions", analysis.brightRegionCount.toString()),
            Measurement("Lens-like candidates", lensLikeCount.toString()),
            Measurement("Mean brightness", analysis.meanLuminance.toInt().toString()),
            Measurement("Contrast (σ)", analysis.contrastStd.toInt().toString()),
            Measurement("Specular threshold", analysis.threshold.toString())
        )

        val note = when {
            analysis.brightRegionCount == 0 ->
                "No specular regions above the measured threshold in this frame. " +
                    "Use the flashlight and sweep slowly across glossy surfaces and dark corners."
            lensLikeCount == 0 ->
                "Bright reflections were measured but none had the small, round, high-contrast " +
                    "structure of a lens. They are shown as ordinary reflections, not camera findings."
            else ->
                "A lens-like structure was measured. Inspect it by hand from several angles " +
                    "before drawing any conclusion."
        }

        return FrameResult(
            overlays = overlays,
            evidence = evidence,
            measurements = measurements,
            statusNote = note,
            hardwareSupported = true
        )
    }
}

class InfraredFrameProcessor @Inject constructor() :
    CameraFrameProcessor, IrCapabilityProbe {

    override val requiresRgb = true

    private val detector = InfraredSpotDetector()
    private val tracker = TemporalTracker(requiredHits = 3, maxAgeFrames = 20)
    private val emitted = HashSet<String>()
    private var frames = 0L

    @Volatile
    private var irVerified: Boolean? = null

    @Volatile
    private var lastTestResult: IrResponseAnalyzer.Result? = null

    private val testSamples = ArrayList<IrResponseAnalyzer.Sample>()

    @Volatile
    private var testActive = false

    @Synchronized
    override fun reset() {
        tracker.reset()
        emitted.clear()
        frames = 0L
        synchronized(testSamples) { testSamples.clear() }
        testActive = false
    }

    /** Called when the active camera changes: sensitivity must be re-measured. */
    override fun onActiveCameraChanged() {
        irVerified = null
        lastTestResult = null
        emitted.clear()
        tracker.reset()
    }

    override fun beginIrTest() {
        synchronized(testSamples) { testSamples.clear() }
        testActive = true
    }

    override fun isIrTestActive(): Boolean = testActive

    override fun irTestResult(): IrResponseAnalyzer.Result? = lastTestResult

    override fun finishIrTest(): IrResponseAnalyzer.Result {
        val samples = synchronized(testSamples) { testSamples.toList() }
        testActive = false
        val result = IrResponseAnalyzer.analyse(samples)
        lastTestResult = result
        if (!result.inconclusive) irVerified = result.responsive
        return result
    }

    @Synchronized
    override fun process(frame: FrameImage, settings: UserSettings): FrameResult {
        frames++
        val analysis = detector.analyse(frame.rgb, frame.width, frame.height)
        if (testActive) {
            synchronized(testSamples) {
                testSamples.add(
                    IrResponseAnalyzer.Sample(
                        chroma = analysis.metrics.meanChroma,
                        luminance = analysis.metrics.meanLuminance,
                        timestampMs = System.currentTimeMillis(),
                        blueOverGreen = analysis.metrics.meanBlueOverGreen,
                        redOverGreen = analysis.metrics.meanRedOverGreen
                    )
                )
            }
        }
        tracker.nextFrame()

        val overlays = ArrayList<OverlayBox>()
        val evidence = ArrayList<Evidence>()
        var emitterCount = 0
        for (candidate in analysis.candidates) {
            if (candidate.score < 0.40f) continue
            val stable = tracker.update(candidate.centerX, candidate.centerY, candidate.score)
            val hits = tracker.hits(candidate.centerX, candidate.centerY)
            if (candidate.likelyEmitter) emitterCount++
            if (overlays.size < 6) {
                overlays.add(
                    OverlayBox(
                        left = candidate.left,
                        top = candidate.top,
                        right = candidate.right,
                        bottom = candidate.bottom,
                        label = "IR candidate ${(candidate.score * 100).toInt()}%",
                        score = candidate.score,
                        colorKey = "ir"
                    )
                )
            }
            if (!candidate.likelyEmitter || !stable || hits < 3) continue
            if (irVerified != true) continue
            val key = "${(candidate.centerX * 20).toInt()}-${(candidate.centerY * 16).toInt()}"
            if (!emitted.add(key)) continue
            evidence.add(
                Evidence(
                    source = DetectionSource.INFRARED,
                    timestamp = System.currentTimeMillis(),
                    evidenceType = EvidenceType.IR_EMISSION,
                    observation = "A magenta/violet point emitter was measured at " +
                        "${(candidate.centerX * 100).toInt()}%, " +
                        "${(candidate.centerY * 100).toInt()}% of the frame " +
                        "(saturation ${(candidate.saturation * 100).toInt()}%, " +
                        "circularity ${"%.2f".format(java.util.Locale.US, candidate.circularity)}, " +
                        "$hits stable analyses). This camera responded to a real IR remote, " +
                        "so the signature is plausible IR.",
                    confidence = candidate.score,
                    validation = if (candidate.score >= 0.6f) {
                        ValidationStatus.MODERATE
                    } else {
                        ValidationStatus.WEAK
                    },
                    supportsCameraFinding = true,
                    hardwareSupport = HardwareSupport.AVAILABLE,
                    limitations = "Purple LEDs, magenta objects and reflections can produce the same " +
                        "signature. Confirm the emitter visually; IR alone never proves a camera.",
                    coordinates = floatArrayOf(
                        candidate.left, candidate.top, candidate.right, candidate.bottom
                    ),
                    reasons = candidate.reasons,
                    meta = mapOf(
                        "peakBlue" to candidate.peakBlue.toString(),
                        "peakRed" to candidate.peakRed.toString(),
                        "saturation" to (candidate.saturation * 100).toInt().toString()
                    )
                )
            )
        }

        val measurements = listOf(
            Measurement("Frames analysed", frames.toString()),
            Measurement("Mean luminance", analysis.metrics.meanLuminance.toInt().toString()),
            Measurement("Mean IR colour signal", "%.1f".format(java.util.Locale.US, analysis.metrics.meanChroma)),
            Measurement("Peak IR colour signal", analysis.metrics.peakChroma.toString()),
            Measurement("Magenta pixel fraction", "%.2f%%".format(java.util.Locale.US, analysis.metrics.purplePixelFraction * 100f)),
            Measurement("Possible IR emitters", emitterCount.toString())
        )

        val state = irVerified
        val note = when {
            state == false ->
                "This camera showed no measurable IR response in the compatibility test. " +
                    "It most likely has an IR-cut filter, so IR analysis is unavailable here; " +
                    "colour candidates are not reported as IR evidence."
            state == true ->
                "IR response confirmed on this camera. Point-emitter candidates are reported " +
                    "as IR evidence, still only as something to inspect by hand."
            else ->
                "IR sensitivity is not verified yet. Purple spots are shown as colour candidates " +
                    "only. Run the IR compatibility test with a TV remote before trusting them."
        }

        return FrameResult(
            overlays = overlays,
            evidence = evidence,
            measurements = measurements,
            statusNote = note,
            hardwareSupported = state != false
        )
    }
}

class AiFrameProcessor @Inject constructor(
    private val detector: LiteRtObjectDetector
) : CameraFrameProcessor {

    override val requiresRgb = true

    private var frames = 0L
    private val emitted = HashSet<String>()

    override fun reset() {
        frames = 0L
        emitted.clear()
    }

    @Synchronized
    override fun process(frame: FrameImage, settings: UserSettings): FrameResult {
        frames++
        val status = detector.ensureLoaded(settings.aiThreads)
        if (status is AiModelStatus.Unavailable) {
            return FrameResult(
                measurements = listOf(
                    Measurement("Model", LiteRtObjectDetector.MODEL_VERSION),
                    Measurement("Status", "Unavailable"),
                    Measurement("Reason", status.reason)
                ),
                statusNote = "The bundled AI model could not be loaded: ${status.reason}. " +
                    "Inference is reported as unavailable instead of simulating detections.",
                hardwareSupported = false
            )
        }
        val ready = status as AiModelStatus.Ready
        val baseMeasurements = listOf(
            Measurement("Model", "SSD MobileNet v1 (COCO)"),
            Measurement("Input", "${ready.inputWidth}×${ready.inputHeight} ${ready.inputType.lowercase()}"),
            Measurement("Output tensors", ready.outputCount.toString()),
            Measurement("Model SHA-256", ready.sha256.take(16) + "…")
        )

        if (frames % settings.aiInferenceEveryNFrames.coerceAtLeast(1) != 0L) {
            return FrameResult(measurements = baseMeasurements)
        }
        if (frame.rgb.isEmpty()) {
            return FrameResult(
                measurements = baseMeasurements,
                statusNote = "No RGB frame available for inference.",
                hardwareSupported = false
            )
        }
        val outcome = detector.detect(frame.rgb, frame.width, frame.height, threshold = 0.55f)
        if (outcome.error != null) {
            return FrameResult(
                measurements = baseMeasurements + Measurement("Inference", "failed"),
                statusNote = "Inference failed: ${outcome.error}.",
                hardwareSupported = false
            )
        }

        val overlays = outcome.objects.take(6).map {
            OverlayBox(
                left = it.left,
                top = it.top,
                right = it.right,
                bottom = it.bottom,
                label = "${it.label} ${(it.score * 100).toInt()}%",
                score = it.score,
                colorKey = "ai"
            )
        }
        val evidence = outcome.objects.filter { it.score >= 0.6f }.mapNotNull { obj ->
            val key = "${obj.label}-${(obj.left * 10).toInt()}-${(obj.top * 10).toInt()}"
            if (!emitted.add(key)) return@mapNotNull null
            Evidence(
                source = DetectionSource.AI,
                timestamp = System.currentTimeMillis(),
                evidenceType = EvidenceType.OBJECT_DETECTED,
                observation = "On-device model detected '${obj.label}' " +
                    "(confidence ${(obj.score * 100).toInt()}%) at " +
                    "${(obj.left * 100).toInt()}%, ${(obj.top * 100).toInt()}% of the frame.",
                confidence = obj.score,
                validation = ValidationStatus.WEAK,
                supportsCameraFinding = false,
                hardwareSupport = HardwareSupport.AVAILABLE,
                limitations = "The bundled model is a generic COCO detector, not a hidden-camera " +
                    "classifier. Its detections are context only and never raise the camera " +
                    "investigation priority.",
                coordinates = floatArrayOf(obj.left, obj.top, obj.right, obj.bottom),
                deviceInfo = "LiteRT ${LiteRtObjectDetector.MODEL_VERSION}",
                reasons = listOf(
                    "model confidence ${"%.2f".format(java.util.Locale.US, obj.score)}",
                    "class '${obj.label}'"
                )
            )
        }
        val top = outcome.objects.firstOrNull()
        val measurements = baseMeasurements + listOf(
            Measurement("Inference time", "${outcome.inferenceMs} ms"),
            Measurement("Objects ≥ 55%", outcome.objects.size.toString()),
            Measurement("Top detection", top?.let { "${it.label} ${(it.score * 100).toInt()}%" } ?: "none")
        )
        val note = if (outcome.objects.isEmpty()) {
            "The model found no COCO object above 55% in this frame. " +
                "That says nothing about hidden cameras: the model is not a camera classifier."
        } else {
            "Detections are context only: the generic COCO model is not a hidden-camera classifier."
        }
        return FrameResult(
            overlays = overlays,
            evidence = evidence,
            measurements = measurements,
            statusNote = note,
            hardwareSupported = true
        )
    }
}
