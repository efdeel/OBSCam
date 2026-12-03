package com.example.obscam.camera

import android.content.Context
import android.util.Log
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

enum class StreamResolution(val label: String, val width: Int, val height: Int) {
    RES_1080P("1080p (FHD)", 1920, 1080),
    RES_720P("720p (HD)", 1280, 720),
    RES_480P("480p (SD)", 640, 480)
}

class CameraManager(private val context: Context) {

    private val TAG = "CameraManager"

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var preview: Preview? = null
    private var imageAnalysis: ImageAnalysis? = null

    private val executor = Executors.newSingleThreadExecutor()
    private val yuvToJpegConverter = YuvToJpegConverter()

    private var currentLifecycleOwner: LifecycleOwner? = null
    private var currentPreviewView: PreviewView? = null

    private val _lensFacing = MutableStateFlow(CameraSelector.LENS_FACING_BACK)
    val lensFacing: StateFlow<Int> = _lensFacing.asStateFlow()

    private val _isTorchOn = MutableStateFlow(false)
    val isTorchOn: StateFlow<Boolean> = _isTorchOn.asStateFlow()

    private val _resolution = MutableStateFlow(StreamResolution.RES_720P)
    val resolution: StateFlow<StreamResolution> = _resolution.asStateFlow()

    private val _quality = MutableStateFlow(80)
    val quality: StateFlow<Int> = _quality.asStateFlow()

    var onFrameAvailable: ((ByteArray) -> Unit)? = null

    fun startCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView? = null
    ) {
        currentLifecycleOwner = lifecycleOwner
        if (previewView != null) currentPreviewView = previewView

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                cameraProvider = providerFuture.get()
                bindCameraUseCases()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to get ProcessCameraProvider: ${e.message}", e)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun bindCameraUseCases() {
        val provider = cameraProvider ?: return
        val lifecycleOwner = currentLifecycleOwner ?: return

        provider.unbindAll()

        val cameraSelector = CameraSelector.Builder()
            .requireLensFacing(_lensFacing.value)
            .build()

        val res = _resolution.value
        val resStrategy = ResolutionStrategy(
            Size(res.width, res.height),
            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
        )
        val resolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(resStrategy)
            .build()

        preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector)
            .build().apply {
                currentPreviewView?.surfaceProvider?.let {
                    setSurfaceProvider(it)
                }
            }

        imageAnalysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build().apply {
                setAnalyzer(executor) { imageProxy ->
                    try {
                        val jpegBytes = yuvToJpegConverter.convertToJpeg(imageProxy, _quality.value)
                        if (jpegBytes != null) {
                            onFrameAvailable?.invoke(jpegBytes)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error analyzing image: ${e.message}", e)
                    } finally {
                        imageProxy.close()
                    }
                }
            }

        try {
            camera = provider.bindToLifecycle(
                lifecycleOwner,
                cameraSelector,
                preview,
                imageAnalysis
            )

            if (_lensFacing.value == CameraSelector.LENS_FACING_BACK && camera?.cameraInfo?.hasFlashUnit() == true) {
                camera?.cameraControl?.enableTorch(_isTorchOn.value)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Use case binding failed: ${e.message}", e)
        }
    }

    fun toggleCamera() {
        _lensFacing.value = if (_lensFacing.value == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        _isTorchOn.value = false
        bindCameraUseCases()
    }

    fun toggleTorch() {
        if (_lensFacing.value == CameraSelector.LENS_FACING_BACK && camera?.cameraInfo?.hasFlashUnit() == true) {
            val nextState = !_isTorchOn.value
            _isTorchOn.value = nextState
            camera?.cameraControl?.enableTorch(nextState)
        }
    }

    fun setResolution(res: StreamResolution) {
        if (_resolution.value != res) {
            _resolution.value = res
            bindCameraUseCases()
        }
    }

    fun setQuality(qualityVal: Int) {
        _quality.value = qualityVal.coerceIn(10, 100)
    }

    fun stopCamera() {
        try {
            cameraProvider?.unbindAll()
        } catch (e: Exception) {
            Log.e(TAG, "Error unbinding camera: ${e.message}")
        }
    }
}
