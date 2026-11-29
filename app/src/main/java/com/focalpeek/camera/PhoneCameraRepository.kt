package com.focalpeek.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import com.focalpeek.data.model.PhoneCameraInfo
import com.focalpeek.data.model.ReferenceSensor.DIAGONAL_MM

/**
 * Enumerates all phone cameras through Camera2, including the physical
 * cameras behind logical multi-camera IDs (CameraManager.getPhysicalCameraIds),
 * and reads the characteristics needed to compute field of view.
 */
class PhoneCameraRepository(private val context: Context) {

    private val cameraManager: CameraManager =
        context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    /**
     * One entry per physical camera. Devices without logical multi-cameras
     * fall back to their logical camera IDs. Sorted from widest to narrowest
     * horizontal field of view.
     */
    fun listCameras(): List<PhoneCameraInfo> {
        val logicalIds = runCatching { cameraManager.cameraIdList }.getOrNull() ?: return emptyList()
        Log.d(TAG, "logical camera IDs: ${logicalIds.toList()}")
        val cameras = mutableListOf<PhoneCameraInfo>()
        for (logicalId in logicalIds) {
            val physicalIds = physicalCameraIds(logicalId)
            if (physicalIds.isEmpty()) {
                // Single camera: the logical ID itself is the physical camera.
                toInfo(logicalId, null)?.let { cameras += it }
            } else {
                for (physicalId in physicalIds) {
                    toInfo(physicalId, logicalId)?.let { cameras += it }
                }
            }
        }
        val sorted = cameras.sortedByDescending { it.horizontalFovDeg ?: 0.0 }
        Log.d(TAG, "Enumerated ${sorted.size} phone cameras")
        sorted.forEach { c ->
            Log.d(
                TAG,
                "camera ${c.id}${c.logicalParentId?.let { " (logical $it)" } ?: ""}: ${c.name}, " +
                    "sensor ${c.sensorPhysicalWidthMm}x${c.sensorPhysicalHeightMm}mm, " +
                    "focal ${c.lensFocalLengthMm}mm, maxZoom ${c.maxDigitalZoom}, " +
                    "FOV H=${c.horizontalFovDeg} V=${c.verticalFovDeg} D=${c.diagonalFovDeg}, " +
                    "35mm-equiv ${c.equivalent35mmFocalLengthMm}mm"
            )
        }
        return sorted
    }

    /**
     * CameraManager.getPhysicalCameraIds(String) (API 31+) is not part of the
     * compile-time SDK used here, so it is resolved at runtime via reflection.
     * Returns an empty array when the method is unavailable or the call
     * fails; the caller then treats the logical ID itself as physical.
     */
    private fun physicalCameraIds(logicalId: String): Array<String> =
        try {
            val method = CameraManager::class.java.getMethod("getPhysicalCameraIds", String::class.java)
            val result = method.invoke(cameraManager, logicalId) as? Array<String> ?: emptyArray()
            Log.d(TAG, "getPhysicalCameraIds($logicalId) = ${result.toList()}")
            result
        } catch (e: Exception) {
            Log.w(TAG, "getPhysicalCameraIds($logicalId) failed: $e")
            emptyArray()
        }

    /** Returns the camera with the given ID, or null. */
    fun getCamera(cameraId: String): PhoneCameraInfo? =
        listCameras().firstOrNull { it.id == cameraId }

    private fun toInfo(cameraId: String, logicalParentId: String?): PhoneCameraInfo? {
        val c = runCatching { cameraManager.getCameraCharacteristics(cameraId) }.getOrNull()
            ?: run {
                Log.w(TAG, "skipping $cameraId: cannot read characteristics")
                return null
            }

        val focalLengthMm = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            ?.firstOrNull()
            ?.toDouble()

        val physicalSize = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            ?: run {
                Log.w(TAG, "skipping $cameraId: no SENSOR_INFO_PHYSICAL_SIZE")
                return null
            }
        val pixelArray = c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
            ?: run {
                Log.w(TAG, "skipping $cameraId: no SENSOR_INFO_PIXEL_ARRAY_SIZE")
                return null
            }
        val activeArray = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            ?: return null
        val maxDigitalZoom = c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)
            ?: 1f
        val facing = c.get(CameraCharacteristics.LENS_FACING)
            ?: CameraCharacteristics.LENS_FACING_BACK

        val info = PhoneCameraInfo(
            id = cameraId,
            logicalParentId = logicalParentId,
            name = describe(facing, focalLengthMm, physicalSize, activeArray, pixelArray),
            facing = facing,
            lensFocalLengthMm = focalLengthMm,
            sensorPhysicalWidthMm = physicalSize.width.toDouble(),
            sensorPhysicalHeightMm = physicalSize.height.toDouble(),
            pixelArraySize = pixelArray,
            activeArray = activeArray,
            maxDigitalZoom = maxDigitalZoom,
            sensorOrientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
        )
        return info
    }

    private fun describe(
        facing: Int,
        focalLengthMm: Double?,
        physicalSize: android.util.SizeF,
        activeArray: android.graphics.Rect,
        pixelArray: android.util.Size,
    ): String {
        val facingName = when (facing) {
            CameraCharacteristics.LENS_FACING_FRONT -> "front"
            CameraCharacteristics.LENS_FACING_EXTERNAL -> "aux"
            else -> "back"
        }
        val diagonalMm = kotlin.math.hypot(physicalSize.width.toDouble(), physicalSize.height.toDouble())
        val equivalent = focalLengthMm?.let { f ->
            (DIAGONAL_MM * f / diagonalMm).toInt()
        }
        val label = if (equivalent != null) "${equivalent}mm" else "FOV unknown"
        return "$facingName camera, $label"
    }

    private companion object {
        const val TAG = "FocalPeek"
    }
}
