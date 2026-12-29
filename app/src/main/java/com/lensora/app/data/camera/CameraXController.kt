package com.lensora.app.data.camera

import android.content.Context
import android.content.pm.PackageManager
import android.util.Size
import android.view.Surface
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.lensora.app.core.common.PrivacyLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

enum class LensFacing { BACK, FRONT }

data class CameraUiState(
    val ready: Boolean = false,
    val error: String? = null,
    val facing: LensFacing = LensFacing.BACK,
    val torchAvailable: Boolean = false,
    val torchOn: Boolean = false,
    val canSwitch: Boolean = false,
    val hasBackCamera: Boolean = false,
    val hasFrontCamera: Boolean = false
)

/**
 * Owns the real CameraX pipeline shared by Camera Scan, IR Scan and Full Scan:
 * preview + image analysis, torch control and front/rear switching.
 *
 * Lifecycle notes:
 *  - CameraX binds to [lifecycleOwner], so it stops/starts with the screen.
 *  - [release] unbinds everything and shuts the analysis executor down; a later
 *    [start] creates a fresh executor instead of reusing a dead one (the old
 *    controller threw RejectedExecutionException when the view was re-attached).
 *  - Only one camera is ever bound; switching unbinds and rebinds safely.
 */
class CameraXController(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val bus: CameraFrameBus,
    private val targetResolution: Size?,
    private val frameIntervalMs: Long = 150L
) {
    private val providerFuture = ProcessCameraProvider.getInstance(context)
    private val mainExecutor = ContextCompat.getMainExecutor(context)

    private val _state = MutableStateFlow(CameraUiState())
    val state: StateFlow<CameraUiState> = _state

    private var provider: ProcessCameraProvider? = null
    @Volatile
    private var camera: Camera? = null
    @Volatile
    private var analysisExecutor: ExecutorService? = null
    private var previewView: PreviewView? = null
    private var previewUseCase: Preview? = null
    private var analysisUseCase: ImageAnalysis? = null
    private var started = false

    @Volatile
    private var lastPublishedAt = 0L

    fun attach(view: PreviewView) {
        previewView = view
    }

    /** Keep preview/analysis upright when the activity handles rotation itself. */
    fun updateRotation() {
        val rotation = previewView?.display?.rotation ?: return
        runCatching {
            previewUseCase?.targetRotation = rotation
            analysisUseCase?.targetRotation = rotation
        }
    }

    fun start() {
        if (started) return
        started = true
        _state.value = _state.value.copy(error = null)
        providerFuture.addListener({
            try {
                val cameraProvider = providerFuture.get()
                provider = cameraProvider
                bind(cameraProvider, _state.value.facing)
            } catch (t: Throwable) {
                PrivacyLog.e("CameraX provider failed", t)
                _state.value = _state.value.copy(
                    ready = false,
                    error = "Unable to start the camera service. Restart LENSORA and try again."
                )
            }
        }, mainExecutor)
    }

    fun switchCamera() {
        val cameraProvider = provider ?: return
        val current = _state.value.facing
        val target = if (current == LensFacing.BACK) LensFacing.FRONT else LensFacing.BACK
        if (!hasCamera(cameraProvider, target)) {
            _state.value = _state.value.copy(
                error = if (target == LensFacing.FRONT) {
                    "This device has no front camera."
                } else {
                    "This device has no rear camera."
                }
            )
            return
        }
        bind(cameraProvider, target)
    }

    fun toggleTorch() = setTorch(!_state.value.torchOn)

    fun setTorch(on: Boolean) {
        val active = camera
        if (active == null) return
        if (!active.cameraInfo.hasFlashUnit()) {
            _state.value = _state.value.copy(
                torchOn = false,
                torchAvailable = false,
                error = "The active camera has no flash unit."
            )
            return
        }
        try {
            active.cameraControl.enableTorch(on)
            _state.value = _state.value.copy(torchOn = on, error = null)
        } catch (t: Throwable) {
            PrivacyLog.e("Torch control failed", t)
            _state.value = _state.value.copy(torchOn = false, error = "Could not control the flashlight.")
        }
    }

    fun retry() {
        if (analysisExecutor?.isShutdown == true) analysisExecutor = null
        started = false
        _state.value = _state.value.copy(error = null, ready = false)
        start()
    }

    fun release() {
        started = false
        try {
            provider?.unbindAll()
        } catch (t: Throwable) {
            PrivacyLog.w("Camera release warning")
        }
        camera = null
        previewUseCase = null
        analysisUseCase = null
        analysisExecutor?.shutdown()
        analysisExecutor = null
        bus.consumer = null
        _state.value = CameraUiState(
            facing = _state.value.facing,
            hasBackCamera = _state.value.hasBackCamera,
            hasFrontCamera = _state.value.hasFrontCamera,
            canSwitch = _state.value.canSwitch
        )
    }

    private fun bind(cameraProvider: ProcessCameraProvider, facing: LensFacing) {
        if (!hasPermission()) {
            _state.value = _state.value.copy(
                ready = false,
                error = "Camera permission is required. Grant it and retry."
            )
            return
        }
        val selector = selectorFor(facing)
        if (!hasCamera(cameraProvider, facing)) {
            _state.value = _state.value.copy(
                ready = false,
                facing = facing,
                error = if (facing == LensFacing.BACK) {
                    "No rear camera is available on this device."
                } else {
                    "No front camera is available on this device."
                }
            )
            return
        }
        val rotation = previewView?.display?.rotation ?: Surface.ROTATION_0
        val preview = Preview.Builder()
            .setTargetAspectRatio(AspectRatio.RATIO_4_3)
            .setTargetRotation(rotation)
            .build()
        previewView?.let { preview.setSurfaceProvider(it.surfaceProvider) }

        val executor = ensureExecutor()
        val analysisBuilder = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
            .setTargetRotation(rotation)
        targetResolution?.let { analysisBuilder.setTargetResolution(it) }
        val analysis = analysisBuilder.build()
        previewUseCase = preview
        analysisUseCase = analysis
        analysis.setAnalyzer(executor) { image ->
            val now = System.currentTimeMillis()
            if (now - lastPublishedAt < frameIntervalMs) {
                image.close()
                return@setAnalyzer
            }
            lastPublishedAt = now
            bus.mirrorFrames = facing == LensFacing.FRONT
            try {
                bus.publish(image)
            } catch (t: Throwable) {
                PrivacyLog.e("Frame consumer failed", t)
                image.close()
            }
        }

        try {
            cameraProvider.unbindAll()
            val bound = cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            camera = bound
            val flash = bound.cameraInfo.hasFlashUnit()
            // A camera switch must never leave the torch in an indeterminate state.
            if (!flash) {
                runCatching { bound.cameraControl.enableTorch(false) }
            }
            _state.value = CameraUiState(
                ready = true,
                error = null,
                facing = facing,
                torchAvailable = flash,
                torchOn = false,
                canSwitch = hasCamera(cameraProvider, LensFacing.BACK) &&
                    hasCamera(cameraProvider, LensFacing.FRONT),
                hasBackCamera = hasCamera(cameraProvider, LensFacing.BACK),
                hasFrontCamera = hasCamera(cameraProvider, LensFacing.FRONT)
            )
        } catch (t: SecurityException) {
            PrivacyLog.e("Camera permission denied at bind", t)
            analysisExecutor?.shutdown()
            analysisExecutor = null
            _state.value = _state.value.copy(
                ready = false,
                facing = facing,
                error = "Camera permission is required. Grant it in Settings and retry."
            )
        } catch (t: Throwable) {
            PrivacyLog.e("Camera bind failed", t)
            analysisExecutor?.shutdown()
            analysisExecutor = null
            val message = t.message.orEmpty()
            _state.value = _state.value.copy(
                ready = false,
                facing = facing,
                error = when {
                    message.contains("in use", ignoreCase = true) ->
                        "The camera is in use by another app. Close it and retry."
                    message.contains("unavailable", ignoreCase = true) ||
                        message.contains("not found", ignoreCase = true) ->
                        "No usable camera was found on this device."
                    else -> "Could not start the camera preview."
                }
            )
        }
    }

    private fun ensureExecutor(): ExecutorService {
        val current = analysisExecutor
        if (current != null && !current.isShutdown) return current
        val fresh = Executors.newSingleThreadExecutor()
        analysisExecutor = fresh
        return fresh
    }

    private fun hasCamera(cameraProvider: ProcessCameraProvider, facing: LensFacing): Boolean =
        try {
            cameraProvider.hasCamera(selectorFor(facing))
        } catch (t: Throwable) {
            false
        }

    private fun selectorFor(facing: LensFacing): CameraSelector =
        CameraSelector.Builder()
            .requireLensFacing(
                if (facing == LensFacing.FRONT) {
                    CameraSelector.LENS_FACING_FRONT
                } else {
                    CameraSelector.LENS_FACING_BACK
                }
            )
            .build()

    private fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
}
