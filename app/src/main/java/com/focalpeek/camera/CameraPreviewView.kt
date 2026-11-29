package com.focalpeek.camera

import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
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
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.TextureView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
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

    /**
     * Stream size chosen for the open camera. TextureView resets the
     * SurfaceTexture's default buffer size to the view size on every layout
     * change, so this has to be re-applied (see [onSurfaceTextureSizeChanged]).
     */
    private var previewBufferSize: Size? = null

    /**
     * The camera the UI last requested, kept so it can be reopened after the
     * system disconnects the device (e.g. while the app is in the background)
     * or after the preview surface is recreated.
     */
    private var desiredCameraId: String? = null
    private var desiredZoom: Double = 1.0
    private var reopenPending = false
    private var reopenAttempts = 0
    private var lastError = -1

    /** Camera currently open (null while closed). */
    var currentCameraId: String? = null
        private set

    var currentZoom: Double = 1.0
        private set

    /** Called with a human-readable status/error message. */
    var onStatus: ((String) -> Unit)? = null

    /** Called when the camera preview is actually running. */
    var onPreviewRunning: ((String) -> Unit)? = null

    /**
     * Called with the displayed preview size (width, height) once the camera
     * opens. The size is already rotated into portrait screen orientation, so
     * width / height is the aspect ratio of the image as it appears on screen.
     */
    var onPreviewSize: ((Int, Int) -> Unit)? = null

    init {
        isFocusable = true
        surfaceTextureListener = this
    }

    private val resumeObserver = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_RESUME) tryReopenOnResume()
    }

    /**
     * ACTION_USER_PRESENT fires when the screen turns on and the keyguard is
     * dismissed. The activity is already resumed while the keyguard is up, so
     * ON_RESUME alone is not enough: a session that was denied while the
     * device was locked can only be re-acquired once the user is actually
     * present.
     */
    private val userPresentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_USER_PRESENT) tryReopenOnResume()
        }
    }

    /**
     * The [LifecycleOwner] hosting this view (the activity). The view context
     * may be wrapped, so walk the wrapper chain before giving up.
     */
    private val lifecycleOwner: LifecycleOwner?
        get() {
            var c: Context? = context
            while (c != null) {
                if (c is LifecycleOwner) return c
                c = (c as? ContextWrapper)?.baseContext
            }
            return null
        }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Re-acquire the camera when the app returns to the foreground. While
        // in the background the system denies camera access (error code 3), so
        // a previous reconnection loop may have given up; the first foreground
        // event is the moment the open can succeed again.
        lifecycleOwner?.lifecycle?.addObserver(resumeObserver)
        context.registerReceiver(
            userPresentReceiver,
            IntentFilter(Intent.ACTION_USER_PRESENT),
            Context.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onDetachedFromWindow() {
        lifecycleOwner?.lifecycle?.removeObserver(resumeObserver)
        runCatching { context.unregisterReceiver(userPresentReceiver) }
        super.onDetachedFromWindow()
    }

    /**
     * Opens [cameraId] (or just re-applies [zoom] when already open) and
     * starts the preview. No-op when the same camera and zoom are active.
     */
    fun startCamera(cameraId: String, zoom: Double = 1.0) {
        desiredCameraId = cameraId
        desiredZoom = zoom
        if (cameraId == currentCameraId && kotlin.math.abs(zoom - currentZoom) < 0.001f) return
        if (cameraId == currentCameraId) {
            setZoom(zoom)
            return
        }
        currentCameraId = cameraId
        if (!surfaceReady) {
            // Surface not ready yet; onSurfaceTextureAvailable will open it.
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
        reopenPending = false
        reopenAttempts = 0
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

    private fun openCamera(cameraId: String, zoom: Double) {
        closeCamera()
        currentZoom = zoom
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
        previewBufferSize = bufferSize
        surfaceTexture.setDefaultBufferSize(bufferSize.width, bufferSize.height)
        Log.d(TAG, "Opening camera $cameraId with preview buffer ${bufferSize.width}x${bufferSize.height}")
        val surface = Surface(surfaceTexture)
        previewSurface = surface
        // Camera2 reports stream sizes in sensor orientation (landscape). The
        // TextureView rotates the frames upright by SENSOR_ORIENTATION, so for
        // the portrait-locked UI width and height must be swapped; otherwise
        // the portrait image is squeezed into a landscape-shaped box.
        val sensorOrientation = runCatching {
            cameraManager.getCameraCharacteristics(cameraId)
                .get(CameraCharacteristics.SENSOR_ORIENTATION)
        }.getOrNull() ?: 90
        if (sensorOrientation % 180 != 0) {
            onPreviewSize?.invoke(bufferSize.height, bufferSize.width)
        } else {
            onPreviewSize?.invoke(bufferSize.width, bufferSize.height)
        }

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
        // Prefer a stream with the active array's aspect ratio (usually 4:3), so
        // the preview shows the full sensor width the FOV math is based on.
        // Among those, take the largest up to ~1440p.
        val active = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val sensorAspect = if (active != null && active.height() > 0) {
            active.width().toDouble() / active.height()
        } else {
            4.0 / 3.0
        }
        val target = 1920L * 1440L
        fun area(s: Size) = s.width.toLong() * s.height.toLong()
        val usable = sizes.filter { it.width >= 640 && it.height >= 480 }
        val matching = usable.filter {
            kotlin.math.abs(it.width.toDouble() / it.height - sensorAspect) < 0.02
        }
        return (matching.filter { area(it) <= target }.maxByOrNull(::area)
            ?: matching.minByOrNull(::area)
            ?: usable.filter { area(it) <= target }.maxByOrNull(::area)
            ?: sizes.maxBy(::area))
    }

    private val stateCallback = object : CameraDevice.StateCallback() {
        override fun onOpened(device: CameraDevice) {
            reopenAttempts = 0
            Log.d(TAG, "Camera ${device.id} opened")
            cameraDevice = device
            currentCameraId = device.id
            val surface = previewSurface ?: return
            // The view may have been re-laid out (new aspect ratio) since
            // openCamera(), which makes TextureView overwrite the buffer size
            // with the view size. Re-apply the stream size right before the
            // session is configured, otherwise the camera picks the nearest
            // supported size and the image is stretched.
            applyBufferSize()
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
            Log.d(TAG, "Camera ${device.id} disconnected; will try to reopen")
            runCatching { captureSession?.close() }
            captureSession = null
            device.close()
            if (cameraDevice === device) cameraDevice = null
            currentCameraId = null
            scheduleReopen()
        }

        override fun onError(device: CameraDevice, error: Int) {
            lastError = error
            Log.w(TAG, "Camera ${device.id} error, code $error; will try to reopen")
            runCatching { captureSession?.close() }
            captureSession = null
            device.close()
            if (cameraDevice === device) cameraDevice = null
            currentCameraId = null
            scheduleReopen()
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
                val applied = zoom.toFloat().coerceIn(1f, maxZoom)
                Log.d(TAG, "Zoom ${zoom}x via CONTROL_ZOOM_RATIO -> $applied (max $maxZoom)")
                builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, applied)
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
                Log.d(TAG, "Zoom ${zoom}x via SCALER_CROP_REGION $rect")
                builder.set(CaptureRequest.SCALER_CROP_REGION, rect)
            }
            session.setRepeatingRequest(builder.build(), null, handler)
        } catch (e: CameraAccessException) {
            onStatus?.invoke("Failed to apply zoom")
        }
    }

    private fun closeCamera() {
        previewBufferSize = null
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { previewSurface?.release() }
        previewSurface = null
    }

    /**
     * Reopens the last requested camera after a disconnect or error. The system
     * may hand the camera back to other apps (e.g. while we are in the
     * background), which surfaces as a device error; retrying a few times is
     * enough in practice.
     */
    private fun tryReopenOnResume() {
        val id = desiredCameraId
        if (id != null && isAttachedToWindow && cameraDevice == null && captureSession == null && surfaceReady) {
            reopenAttempts = 0
            onStatus?.invoke("Reconnecting camera…")
            openCamera(id, desiredZoom)
        }
    }

    private fun scheduleReopen() {
        if (!isAttachedToWindow || reopenPending) return
        if (reopenAttempts >= MAX_REOPEN_ATTEMPTS) {
            Log.w(TAG, "Giving up on reopening camera after $reopenAttempts attempts")
            val detail = if (lastError >= 0) " (last error code $lastError)" else ""
            onStatus?.invoke("Camera could not be reopened$detail")
            return
        }
        reopenPending = true
        reopenAttempts++
        onStatus?.invoke("Reconnecting camera…")
        handler.postDelayed({
            reopenPending = false
            val id = desiredCameraId
            if (id == null || !isAttachedToWindow || !surfaceReady) return@postDelayed
            if (cameraDevice == null && captureSession == null) {
                Log.d(TAG, "Reopen attempt $reopenAttempts for camera $id")
                openCamera(id, desiredZoom)
            }
        }, REOPEN_DELAY_MS)
    }

    // --- SurfaceTextureListener (main thread) ------------------------------

    override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, width: Int, height: Int) {
        surfaceReady = true
        surfaceTexture?.let { st }
        val desired = desiredCameraId
        if (desired != null && cameraDevice == null && captureSession == null) {
            openCamera(desired, desiredZoom)
        }
    }

    override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, width: Int, height: Int) {
        // TextureView has just set the default buffer size to the view size;
        // restore the camera stream size so the frames keep their aspect ratio.
        applyBufferSize()
    }

    private fun applyBufferSize() {
        val size = previewBufferSize ?: return
        surfaceTexture?.setDefaultBufferSize(size.width, size.height)
    }

    override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
        surfaceReady = false
        stopCamera()
        return true
    }

    override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {
        // New preview frame available.
    }

    private companion object {
        const val TAG = "FocalPeek"
        const val REOPEN_DELAY_MS = 300L
        const val MAX_REOPEN_ATTEMPTS = 10
    }
}
