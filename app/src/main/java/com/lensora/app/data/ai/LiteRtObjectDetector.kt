package com.lensora.app.data.ai

import android.content.Context
import com.lensora.app.core.common.PrivacyLog
import com.lensora.app.model.camera_detector.RgbImage
import org.tensorflow.lite.DataType
import org.tensorflow.lite.InterpreterApi
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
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

/**
 * Real object detector running the bundled LiteRT (TFLite) SSD MobileNet COCO
 * model fully on-device. The bundled model detects the standard COCO object
 * classes - it is NOT a dedicated hidden-camera classifier. Results are
 * presented only as what they are: a generic on-device object detector.
 */
@Singleton
class LiteRtObjectDetector @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context
) : AutoCloseable {

    companion object {
        const val MODEL_VERSION = "coco_ssd_mobilenet_v1_1.0_quant-2018-06-29"
        const val MODEL_LICENSE = "Model artifact: Apache-2.0 (TensorFlow); trained on the COCO dataset (annotations CC BY 4.0)."
        const val DEFAULT_MODEL_ASSET = "models/detect.tflite"
        const val DEFAULT_LABEL_ASSET = "models/labelmap.txt"
        private const val MODEL_INPUT_SIZE = 300
        private const val MAX_DETECTIONS = 10
        private const val DEFAULT_THRESHOLD = 0.5f
    }

    private var interpreter: InterpreterApi? = null
    private var labels: List<String> = emptyList()
    private var useUint8 = true
    private var isLoaded = false

    @Synchronized
    fun load(
        modelAsset: String = DEFAULT_MODEL_ASSET,
        labelAsset: String = DEFAULT_LABEL_ASSET,
        threads: Int = 2
    ) {
        if (interpreter != null) close()
        try {
            val modelBuffer = loadModelFile(modelAsset)
            val options = InterpreterApi.Options().setNumThreads(threads)
            val interp = InterpreterApi.create(modelBuffer, options)
            val inputType = interp.getInputTensor(0).dataType()
            useUint8 = inputType == DataType.UINT8
            interpreter = interp
            labels = loadLabels(labelAsset)
            isLoaded = true
            PrivacyLog.i("LiteRT model loaded: $MODEL_VERSION")
        } catch (t: Throwable) {
            isLoaded = false
            PrivacyLog.e("LiteRT model load failed", t)
            throw t
        }
    }

    val loaded: Boolean get() = isLoaded

    fun resetThreads(threads: Int) {
        interpreter?.let { it.close() }
        interpreter = null
        isLoaded = false
    }

    fun detect(
        rgb: IntArray,
        srcWidth: Int,
        srcHeight: Int,
        threshold: Float = DEFAULT_THRESHOLD
    ): List<DetectedObject> {
        val interp = interpreter ?: throw IllegalStateException("Model not loaded")
        val size = MODEL_INPUT_SIZE

        val resized = RgbImage.resize(rgb, srcWidth, srcHeight, size, size)
        val input: ByteBuffer
        if (useUint8) {
            input = ByteBuffer.allocateDirect(1 * size * size * 3).order(ByteOrder.nativeOrder())
            for (pixel in resized) {
                input.put(((pixel shr 16) and 0xFF).toByte())
                input.put(((pixel shr 8) and 0xFF).toByte())
                input.put((pixel and 0xFF).toByte())
            }
        } else {
            input = ByteBuffer.allocateDirect(1 * size * size * 3 * 4).order(ByteOrder.nativeOrder())
            for (pixel in resized) {
                input.putFloat(((pixel shr 16) and 0xFF) / 255f)
                input.putFloat(((pixel shr 8) and 0xFF) / 255f)
                input.putFloat((pixel and 0xFF) / 255f)
            }
        }
        input.rewind()

        val locations = FloatArray(MAX_DETECTIONS * 4)
        val classes = FloatArray(MAX_DETECTIONS)
        val scores = FloatArray(MAX_DETECTIONS)
        val numDetections = FloatArray(1)

        val outputs: MutableMap<Int, Any> = HashMap()
        outputs[0] = locations
        outputs[1] = classes
        outputs[2] = scores
        outputs[3] = numDetections

        interp.runForMultipleInputsOutputs(arrayOf(input), outputs)

        val count = numDetections[0].toInt().coerceIn(0, MAX_DETECTIONS)
        val results = ArrayList<DetectedObject>(count)
        for (i in 0 until count) {
            if (scores[i] < threshold) continue
            val classId = classes[i].toInt()
            val label = if (classId in labels.indices) labels[classId] else "unknown"
            val off = i * 4
            // SSD output boxes are [top, left, bottom, right] normalized.
            val top = locations[off].coerceIn(0f, 1f)
            val left = locations[off + 1].coerceIn(0f, 1f)
            val bottom = locations[off + 2].coerceIn(0f, 1f)
            val right = locations[off + 3].coerceIn(0f, 1f)
            results.add(
                DetectedObject(
                    label = label,
                    score = scores[i],
                    left = left,
                    top = top,
                    right = right,
                    bottom = bottom,
                    classId = classId
                )
            )
        }
        return results.sortedByDescending { it.score }
    }

    override fun close() {
        interpreter?.close()
        interpreter = null
        isLoaded = false
    }

    private fun loadModelFile(assetPath: String): ByteBuffer {
        val tempFile: java.io.File
        context.assets.open(assetPath).use { input ->
            val bytes = input.readBytes()
            tempFile = java.io.File(context.cacheDir, "litert_model_${assetPath.hashCode()}")
            tempFile.writeBytes(bytes)
        }
        val channel = FileInputStream(tempFile).channel
        return channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()).order(ByteOrder.nativeOrder())
    }

    private fun loadLabels(assetPath: String): List<String> {
        val text = context.assets.open(assetPath).bufferedReader().use { it.readText() }
        return text.lines().filter { it.isNotBlank() }
    }
}
