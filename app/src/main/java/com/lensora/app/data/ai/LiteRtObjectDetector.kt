package com.lensora.app.data.ai

import android.content.Context
import com.lensora.app.core.common.PrivacyLog
import com.lensora.app.model.camera_detector.RgbImage
import org.tensorflow.lite.DataType
import org.tensorflow.lite.InterpreterApi
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

data class DetectedObject(
    val label: String,
    val score: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val classId: Int
)

/** What the bundled model really is, measured from the model itself at load time. */
sealed interface AiModelStatus {
    data object NotLoaded : AiModelStatus

    data class Ready(
        val inputWidth: Int,
        val inputHeight: Int,
        val inputChannels: Int,
        val inputType: String,
        val outputCount: Int,
        val maxDetections: Int,
        val labelCount: Int,
        val assetBytes: Long,
        val sha256: String
    ) : AiModelStatus

    data class Unavailable(val reason: String) : AiModelStatus
}

data class DetectionOutcome(
    val objects: List<DetectedObject> = emptyList(),
    val inferenceMs: Long = 0L,
    val error: String? = null
)

/**
 * Real object detector running the bundled LiteRT (TFLite) SSD MobileNet COCO
 * model fully on-device.
 *
 * The model is a generic COCO object detector - it is NOT a hidden-camera
 * classifier. Every detection is reported as context only; the fusion engine
 * never lets it raise the camera investigation priority.
 *
 * On load the actual input/output tensors are inspected. If the bundled file is
 * missing, corrupt, or has unexpected dimensions, [status] becomes
 * [AiModelStatus.Unavailable] with the measured reason and the UI reports
 * "Unavailable" instead of pretending inference succeeded.
 */
@Singleton
class LiteRtObjectDetector @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context
) : AutoCloseable {

    companion object {
        const val MODEL_VERSION = "coco_ssd_mobilenet_v1_1.0_quant-2018-06-29"
        const val MODEL_LICENSE =
            "Model artifact: Apache-2.0 (TensorFlow); trained on the COCO dataset (annotations CC BY 4.0)."
        const val DEFAULT_MODEL_ASSET = "models/detect.tflite"
        const val DEFAULT_LABEL_ASSET = "models/labelmap.txt"
        private const val DEFAULT_THRESHOLD = 0.5f
        private const val RETRY_AFTER_MS = 10_000L
    }

    private var interpreter: InterpreterApi? = null
    private var labels: List<String> = emptyList()
    private var useUint8 = true
    private var inputWidth = 0
    private var inputHeight = 0
    private var maxDetections = 0

    @Volatile
    private var currentStatus: AiModelStatus = AiModelStatus.NotLoaded

    @Volatile
    private var lastFailureAt: Long = 0L

    val status: AiModelStatus get() = currentStatus
    val loaded: Boolean get() = currentStatus is AiModelStatus.Ready

    @Synchronized
    fun ensureLoaded(threads: Int = 2): AiModelStatus {
        currentStatus.let { s ->
            if (s is AiModelStatus.Ready) return s
            if (s is AiModelStatus.Unavailable &&
                System.currentTimeMillis() - lastFailureAt < RETRY_AFTER_MS
            ) {
                return s
            }
        }
        return try {
            load(threads)
            currentStatus
        } catch (t: Throwable) {
            lastFailureAt = System.currentTimeMillis()
            val reason = t.message?.take(160) ?: t::class.java.simpleName
            currentStatus = AiModelStatus.Unavailable(reason)
            PrivacyLog.e("LiteRT model load failed: $reason")
            currentStatus
        }
    }

    private fun load(threads: Int) {
        close()
        val tempFile = materialiseAsset(DEFAULT_MODEL_ASSET, "litert_model.tflite")
        val assetBytes = tempFile.length()
        val sha = sha256(tempFile)
        val channel = FileInputStream(tempFile).channel
        val modelBuffer = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size())
            .order(ByteOrder.nativeOrder())
        val options = InterpreterApi.Options().setNumThreads(threads.coerceIn(1, 4))
        val interp = InterpreterApi.create(modelBuffer, options)

        if (interp.inputTensorCount != 1) {
            interp.close()
            throw IllegalStateException("Expected 1 input tensor, found ${interp.inputTensorCount}")
        }
        val inputTensor = interp.getInputTensor(0)
        val shape = inputTensor.shape()
        if (shape.size != 4 || shape[1] <= 0 || shape[2] <= 0 || shape[3] != 3) {
            interp.close()
            throw IllegalStateException("Unexpected input shape ${shape.joinToString("x")}")
        }
        if (interp.outputTensorCount < 4) {
            interp.close()
            throw IllegalStateException("Expected 4 output tensors, found ${interp.outputTensorCount}")
        }
        val boxes = interp.getOutputTensor(0).shape()
        if (boxes.size != 3 || boxes[2] != 4) {
            interp.close()
            throw IllegalStateException("Unexpected bounding-box output shape ${boxes.joinToString("x")}")
        }
        val labelList = loadLabels(DEFAULT_LABEL_ASSET)
        if (labelList.isEmpty()) {
            interp.close()
            throw IllegalStateException("Label map is empty")
        }

        interpreter = interp
        labels = labelList
        useUint8 = inputTensor.dataType() == DataType.UINT8
        inputHeight = shape[1]
        inputWidth = shape[2]
        maxDetections = boxes[1]
        currentStatus = AiModelStatus.Ready(
            inputWidth = inputWidth,
            inputHeight = inputHeight,
            inputChannels = shape[3],
            inputType = inputTensor.dataType().name,
            outputCount = interp.outputTensorCount,
            maxDetections = maxDetections,
            labelCount = labelList.size,
            assetBytes = assetBytes,
            sha256 = sha
        )
        PrivacyLog.i("LiteRT model verified: $MODEL_VERSION (${inputWidth}x$inputHeight, ${maxDetections} boxes)")
    }

    fun detect(
        rgb: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        threshold: Float = DEFAULT_THRESHOLD
    ): DetectionOutcome {
        val interp = interpreter
            ?: return DetectionOutcome(error = "Model not loaded")
        if (rgb.isEmpty() || srcWidth <= 0 || srcHeight <= 0) {
            return DetectionOutcome(error = "No frame data for inference")
        }
        val started = android.os.SystemClock.elapsedRealtime()
        return try {
            val resized = RgbImage.resize(rgb, srcWidth, srcHeight, inputWidth, inputHeight)
            val input = ByteBuffer.allocateDirect(1 * inputWidth * inputHeight * 3 * if (useUint8) 1 else 4)
                .order(ByteOrder.nativeOrder())
            for (pixel in resized) {
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                if (useUint8) {
                    input.put(r.toByte())
                    input.put(g.toByte())
                    input.put(b.toByte())
                } else {
                    input.putFloat(r / 255f)
                    input.putFloat(g / 255f)
                    input.putFloat(b / 255f)
                }
            }
            input.rewind()

            val locations = FloatArray(maxDetections * 4)
            val classes = FloatArray(maxDetections)
            val scores = FloatArray(maxDetections)
            val numDetections = FloatArray(1)
            val outputs: MutableMap<Int, Any> = HashMap()
            outputs[0] = locations
            outputs[1] = classes
            outputs[2] = scores
            outputs[3] = numDetections

            interp.runForMultipleInputsOutputs(arrayOf(input), outputs)

            val count = numDetections[0].toInt().coerceIn(0, maxDetections)
            val results = ArrayList<DetectedObject>(count)
            for (i in 0 until count) {
                if (scores[i] < threshold) continue
                val classId = classes[i].toInt()
                val label = if (classId in labels.indices) labels[classId] else "unknown"
                val off = i * 4
                // SSD post-process output is [top, left, bottom, right], normalised.
                val top = locations[off].coerceIn(0f, 1f)
                val left = locations[off + 1].coerceIn(0f, 1f)
                val bottom = locations[off + 2].coerceIn(0f, 1f)
                val right = locations[off + 3].coerceIn(0f, 1f)
                if (right <= left || bottom <= top) continue
                results.add(
                    DetectedObject(
                        label = label,
                        score = scores[i].coerceIn(0f, 1f),
                        left = left,
                        top = top,
                        right = right,
                        bottom = bottom,
                        classId = classId
                    )
                )
            }
            DetectionOutcome(
                objects = results.sortedByDescending { it.score },
                inferenceMs = android.os.SystemClock.elapsedRealtime() - started
            )
        } catch (t: Throwable) {
            PrivacyLog.e("LiteRT inference failed: ${t.message}")
            DetectionOutcome(
                inferenceMs = android.os.SystemClock.elapsedRealtime() - started,
                error = t.message?.take(160) ?: t::class.java.simpleName
            )
        }
    }

    override fun close() {
        interpreter?.close()
        interpreter = null
        currentStatus = AiModelStatus.NotLoaded
    }

    private fun materialiseAsset(assetPath: String, fileName: String): File {
        val file = File(context.cacheDir, fileName)
        context.assets.open(assetPath).use { input ->
            file.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
        }
        return file
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun loadLabels(assetPath: String): List<String> =
        context.assets.open(assetPath).bufferedReader().use { it.readText() }
            .lines().filter { it.isNotBlank() }
}
