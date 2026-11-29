package com.focalpeek.data.model

import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.util.Size
import com.focalpeek.data.model.ReferenceSensor.DIAGONAL_MM
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.PI

/**
 * Describes one physical phone camera plus the field-of-view values derived
 * from its Camera2 characteristics.
 *
 * FOV formulas (angle of view, sensor size S and focal length f in the same
 * units): FOV = 2 * atan(S / (2 * f)).
 */
data class PhoneCameraInfo(
    val id: String,
    val logicalParentId: String?,
    val name: String,
    val facing: Int,
    val lensFocalLengthMm: Double?,
    val sensorPhysicalWidthMm: Double,
    val sensorPhysicalHeightMm: Double,
    val pixelArraySize: Size,
    val activeArray: Rect,
    val maxDigitalZoom: Float,
    /** CameraCharacteristics.SENSOR_ORIENTATION (0, 90, 180 or 270). */
    val sensorOrientation: Int = 90,
) {
    /**
     * True when the sensor's long side runs vertically on screen. FocalPeek is
     * locked to portrait, so this is the case for the usual 90/270 sensors.
     */
    val rotatedInPortrait: Boolean
        get() = sensorOrientation % 180 != 0

    /**
     * Actual imaging area: the physical sensor size shrunk to the active
     * array, in case the active rectangle is smaller than the pixel array.
     */
    val effectiveSensorWidthMm: Double
        get() = if (pixelArraySize.width == 0) {
            sensorPhysicalWidthMm
        } else {
            sensorPhysicalWidthMm * activeArray.width() / pixelArraySize.width
        }

    val effectiveSensorHeightMm: Double
        get() = if (pixelArraySize.height == 0) {
            sensorPhysicalHeightMm
        } else {
            sensorPhysicalHeightMm * activeArray.height() / pixelArraySize.height
        }

    val effectiveSensorDiagonalMm: Double
        get() = hypot(effectiveSensorWidthMm, effectiveSensorHeightMm)

    /** Horizontal field of view in degrees, or null if the focal length is unknown. */
    val horizontalFovDeg: Double?
        get() = lensFocalLengthMm?.let { focal ->
            2.0 * atan(effectiveSensorWidthMm / (2.0 * focal)) * 180.0 / PI
        }

    /** Vertical field of view in degrees, or null if the focal length is unknown. */
    val verticalFovDeg: Double?
        get() = lensFocalLengthMm?.let { focal ->
            2.0 * atan(effectiveSensorHeightMm / (2.0 * focal)) * 180.0 / PI
        }

    /**
     * FOV across the screen's horizontal axis in portrait (what the
     * calibration markers measure): the sensor's short side when rotated.
     */
    val screenHorizontalFovDeg: Double?
        get() = if (rotatedInPortrait) verticalFovDeg else horizontalFovDeg

    /** Diagonal field of view in degrees, or null if the focal length is unknown. */
    val diagonalFovDeg: Double?
        get() = lensFocalLengthMm?.let { focal ->
            2.0 * atan(effectiveSensorDiagonalMm / (2.0 * focal)) * 180.0 / PI
        }

    /** 35 mm equivalent focal length (diagonal-based), in mm. */
    val equivalent35mmFocalLengthMm: Double?
        get() = lensFocalLengthMm?.let { focal ->
            DIAGONAL_MM * focal / effectiveSensorDiagonalMm
        }

    companion object {
        // Derived from CameraCharacteristics (not hardcoded literals): the
        // LENS_FACING_* values must match what the platform/HAL reports.
        const val FACING_BACK = CameraCharacteristics.LENS_FACING_BACK
        const val FACING_FRONT = CameraCharacteristics.LENS_FACING_FRONT
        const val FACING_EXTERNAL = CameraCharacteristics.LENS_FACING_EXTERNAL
    }
}
