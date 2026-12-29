package com.lensora.app.data.camera

import android.content.Context
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lensora.app.core.common.PrivacyLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Owns the CameraX pipeline (rear camera preview + image analysis publishing
 * frames into [CameraFrameBus]). One controller per camera screen.
 */
class CameraHostController(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val bus: CameraFrameBus,
    private val analysisResolution: Size?
) {
    private val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()

    @Volatile
    private var currentCamera: Camera? = null

    private var previewView: PreviewView? = null

    private val _torchOn = MutableStateFlow(false)
    val torchOn: StateFlow<Boolean> = _torchOn

    private val _torchAvailable = MutableStateFlow(false)
    val torchAvailable: StateFlow<Boolean> = _torchAvailable

    private val _cameraError = MutableStateFlow<String?>(null)
    val cameraError: StateFlow<String?> = _cameraError

    private var started = false

    fun attach(view: PreviewView) {
        previewView = view
    }

    fun start() {
        if (started) return
        started = true
        cameraProviderFuture.addListener({
            val provider = try {
                cameraProviderFuture.get()
            } catch (t: Throwable) {
                PrivacyLog.e("CameraX init failed", t)
                _cameraError.value = "Unable to start the camera service. Restart LENSORA and try again."
                return@addListener
            }
            val preview = Preview.Builder().build().also { p ->
                previewView?.let { p.setSurfaceProvider(it.surfaceProvider) }
            }
            val analysis = buildAnalysis()
            try {
                if (!hasCameraPermission()) {
                    _cameraError.value = "Camera permission is required. Grant it and retry."
                    return@addListener
                }
                provider.unbindAll()
                currentCamera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
                _torchOn.value = false
                _torchAvailable.value = currentCamera?.cameraInfo?.hasFlashUnit() ?: false
            } catch (t: SecurityException) {
                PrivacyLog.e("Camera permission denied at bind", t)
                _cameraError.value = "Camera permission is required. Grant it in Settings and retry."
            } catch (t: Throwable) {
                PrivacyLog.e("Camera bind failed", t)
                _cameraError.value = when {
                    t.message?.contains("in use", ignoreCase = true) == true -> "Camera is in use by another app. Close it and retry."
                    t.message?.contains("unavailable", ignoreCase = true) == true || t.message?.contains("not found", ignoreCase = true) == true -> "No usable camera found on this device."
                    else -> "Could not start the camera preview."
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun buildAnalysis(): ImageAnalysis {
        val builder = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        if (analysisResolution != null) {
            builder.setTargetResolution(analysisResolution)
        }
        val analysis = builder.build()
        analysis.setAnalyzer(executor) { image ->
            bus.publish(image)
        }
        return analysis
    }

    fun toggleTorch() {
        val cam = currentCamera ?: return
        val next = !_torchOn.value
        cam.cameraControl.enableTorch(next)
        _torchOn.value = next
    }

    fun hasFlash(): Boolean = currentCamera?.cameraInfo?.hasFlashUnit() ?: false

    /** Retries CameraX binding after a transient failure while the screen is still alive. */
    fun retry() {
        if (executor.isShutdown) return
        started = false
        _cameraError.value = null
        start()
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    fun release() {
        started = false
        try {
            if (cameraProviderFuture.isDone) {
                cameraProviderFuture.get().unbindAll()
            }
        } catch (t: Throwable) {
            PrivacyLog.w("Camera release warning")
        }
        if (!executor.isShutdown) executor.shutdown()
        bus.consumer = null
    }
}

@Composable
fun rememberCameraHostController(
    bus: CameraFrameBus,
    analysisResolution: Size? = null
): CameraHostController {
    val context = LocalContext.current
    val lifecycleOwner: LifecycleOwner = LocalLifecycleOwner.current
    return remember(bus, analysisResolution) {
        CameraHostController(context, lifecycleOwner, bus, analysisResolution)
    }
}

@Composable
fun LensoraCameraView(
    controller: CameraHostController,
    modifier: Modifier = Modifier,
    scaleType: PreviewView.ScaleType = PreviewView.ScaleType.FILL_CENTER
) {
    var released by remember { mutableStateOf(false) }
    fancyAndroidView(
        modifier = modifier,
        factory = { ctx ->
            val pv = PreviewView(ctx)
            pv.scaleType = scaleType
            controller.attach(pv)
            if (!released) controller.start()
            pv
        }
    )
    DisposableEffect(Unit) {
        onDispose {
            released = true
            controller.release()
        }
    }
}

// Small wrapper to keep the AndroidView import local and make the code testable.
@Composable
private fun fancyAndroidView(
    modifier: Modifier,
    factory: (android.content.Context) -> android.view.View,
    update: (android.view.View) -> Unit = {}
) {
    AndroidView(factory = factory, modifier = modifier, update = update)
}
