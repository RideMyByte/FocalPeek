package com.focalpeek.camera

import android.content.Context
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.Surface
import android.view.TextureView
import com.focalpeek.math.CropRegion

/**
 * A TextureView that runs a Camera2 preview session for a single camera.
 *
 * Zoom is applied through CONTROL_ZOOM_RATIO on Android 11+ (API 30) and
 * through SCALER_CROP_REGION as a fallback for older devices.
 *
 * All Camera2 callbacks run on the main looper, which is fine for a single
 * preview session and keeps SurfaceTexture handling on the UI thread.
 */
class CameraPreviewView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {

    private val cameraManager =
        context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val handler = Handler(Looper.getMainLooper())

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var surfaceReady = false

    /** Camera currently open (null while closed). */
    var currentCameraId: String? = null
        private set

    var currentZoom: Double = 1.0
        private set

    /** Called with a human-readable status/error message. */
    var onStatus: ((String) -> Unit)? = null

    /** Called when the camera preview is actually running. */
    var onPreviewRunning: ((String) -> Unit)? = null

    /** Called with the preview buffer size (width, height) once the camera opens. */
    var onPreviewSize: ((Int, Int) -> Unit)? = null

    init {
        isFocusable = true
        surfaceTextureListener = this
    }

    /**
     * Opens [cameraId] (or just re-applies [zoom] when already open) and
     * starts the preview. No-op when the same camera and zoom are active.
     */
    fun startCamera(cameraId: String, zoom: Double = 1.0) {
        if (cameraId == currentCameraId && kotlin.math.abs(zoom - currentZoom) < 0.001f) return
        if (cameraId == currentCameraId) {
            setZoom(zoom)
            return
        }
        currentCameraId = cameraId
        if (!surfaceReady) {
            // Surface not ready yet; onSurfaceTextureAvailable will open it.
            pendingOpenId = cameraId
            pendingZoom = zoom
            return
        }
        openCamera(cameraId, zoom)
    }

    fun setZoom(zoom: Double) {
        currentZoom = zoom
        applyZoom(zoom)
    }

    fun stopCamera() {
        currentCameraId = null
        closeCamera()
    }

    /** Captures the current preview frame, or null while the preview is not running. */
    fun captureBitmap(): android.graphics.Bitmap? =
        if (isAvailable) getBitmap() else null

    /** Destroys the preview; the view cannot be used afterwards. */
    fun release() {
        stopCamera()
    }

    // --- internals --------------------------------------------------------

    private var pendingOpenId: String? = null
    private var pendingZoom: Double = 1.0

    private fun openCamera(cameraId: String, zoom: Double) {
        closeCamera()
        val surfaceTexture = this.surfaceTexture ?: run {
            onStatus?.invoke("Preview surface not ready")
            return
        }
        val bufferSize = try {
            queryPreviewSize(cameraId)
        } catch (e: CameraAccessException) {
            onStatus?.invoke("Cannot read camera configuration")
            return
        }
        surfaceTexture.setDefaultBufferSize(bufferSize.width, bufferSize.height)
        val surface = Surface(surfaceTexture)
        previewSurface = surface
        onPreviewSize?.invoke(bufferSize.width, bufferSize.height)

        try {
            cameraManager.openCamera(cameraId, stateCallback, handler)
        } catch (e: CameraAccessException) {
            onStatus?.invoke("Cannot open camera ${cameraId}")
        }
    }

    private fun queryPreviewSize(cameraId: String): Size {
        val characteristics = cameraManager.getCameraCharacteristics(cameraId)
        val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: throw CameraAccessException(CameraAccessException.CAMERA_ERROR, "No stream configuration map")
        val sizes = map.getOutputSizes(SurfaceTexture::class.java)
            ?: throw CameraAccessException(CameraAccessException.CAMERA_ERROR, "No SurfaceTexture sizes")
        if (sizes.isEmpty()) throw CameraAccessException(CameraAccessException.CAMERA_ERROR, "No preview sizes")
        // Prefer the largest 4:3-ish size up to ~1440p; otherwise the largest available.
        val target = 1920L * 1440L
        val candidate = sizes
            .filter { it.width >= 640 && it.height >= 480 }
            .sortedByDescending { it.width.toLong() * it.height.toLong() }
            .firstOrNull { it.width.toLong() * it.height.toLong() <= target }
        return candidate ?: sizes.first()
    }

    private val stateCallback = object : CameraDevice.StateCallback() {
        override fun onOpened(device: CameraDevice) {
            cameraDevice = device
            val surface = previewSurface ?: return
            try {
                device.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        applyZoom(currentZoom)
                        onPreviewRunning?.invoke(device.id)
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        onStatus?.invoke("Failed to configure camera session")
                    }
                }, handler)
            } catch (e: CameraAccessException) {
                onStatus?.invoke("Failed to create preview session")
            }
        }

        override fun onDisconnected(device: CameraDevice) {
            device.close()
            if (cameraDevice === device) cameraDevice = null
            currentCameraId = null
        }

        override fun onError(device: CameraDevice, error: Int) {
            device.close()
            if (cameraDevice === device) cameraDevice = null
            currentCameraId = null
            onStatus?.invoke("Camera error (code $error)")
        }
    }

    private fun applyZoom(zoom: Double) {
        val device = cameraDevice ?: return
        val session = captureSession ?: return
        val surface = previewSurface ?: return
        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            builder.addTarget(surface)
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            val characteristics = cameraManager.getCameraCharacteristics(device.id)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val maxZoom = characteristics.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)
                    ?.coerceAtLeast(1f) ?: 1f
                builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom.toFloat().coerceIn(1f, maxZoom))
            } else {
                val activeArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
                    ?: Rect(0, 0, 1, 1)
                val region = CropRegion.centered(activeArray.width(), activeArray.height(), zoom)
                val rect = Rect(
                    region.left + activeArray.left,
                    region.top + activeArray.top,
                    region.left + region.width + activeArray.left,
                    region.top + region.height + activeArray.top,
                )
                builder.set(CaptureRequest.SCALER_CROP_REGION, rect)
            }
            session.setRepeatingRequest(builder.build(), null, handler)
        } catch (e: CameraAccessException) {
            onStatus?.invoke("Failed to apply zoom")
        }
    }

    private fun closeCamera() {
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { previewSurface?.release() }
        previewSurface = null
    }

    // --- SurfaceTextureListener (main thread) ------------------------------

    override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, width: Int, height: Int) {
        surfaceReady = true
        surfaceTexture?.let { st }
        val pending = pendingOpenId
        if (pending != null && pending == currentCameraId) {
            openCamera(pending, pendingZoom)
        }
    }

    override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, width: Int, height: Int) {
        // Ignore: buffer size is fixed at open time.
    }

    override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
        surfaceReady = false
        stopCamera()
        return true
    }

    override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {
        // New preview frame available.
    }
}
