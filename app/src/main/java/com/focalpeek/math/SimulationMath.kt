package com.focalpeek.math

import com.focalpeek.data.model.ReferenceSensor
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.tan

/** The view that the chosen lens + teleconverter + body would produce. */
data class TargetView(
    val equivalentFocalMm: Double,
    val horizontalFovDeg: Double,
    val verticalFovDeg: Double,
    val diagonalFovDeg: Double,
)

/** A phone camera reduced to the values the simulator needs (pure Kotlin, unit-testable). */
data class PhoneCameraSpec(
    val id: String,
    val horizontalFovDeg: Double,
    val maxDigitalZoom: Double,
)

/** Result of matching a target view to one phone camera. */
data class CameraPick(
    val cameraId: String,
    /** Digital zoom to apply (1.0 = full sensor view). */
    val digitalZoom: Double,
    /** True when the required zoom exceeded the camera's maximum and was clamped. */
    val zoomClamped: Boolean,
    /** True when the target is wider than every phone camera. */
    val targetTooWide: Boolean,
)

/** Centered crop rectangle for the SCALER_CROP_REGION fallback (API < 30). */
data class CropRegion(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top

    companion object {
        /** The centered sub-rectangle of an [activeWidth] x [activeHeight] sensor for a zoom. */
        fun centered(activeWidth: Int, activeHeight: Int, zoom: Double): CropRegion {
            val z = zoom.coerceAtLeast(1.0)
            val w = (activeWidth / z).toInt().coerceAtLeast(1)
            val h = (activeHeight / z).toInt().coerceAtLeast(1)
            val left = (activeWidth - w) / 2
            val top = (activeHeight - h) / 2
            return CropRegion(left, top, left + w, top + h)
        }
    }
}

/**
 * All field-of-view and cropping math for the simulation.
 *
 * The angle-of-view formula is used throughout (FOV = 2 * atan(sensorSize / (2 * focalLength)))
 * with the 36 x 24 mm full-frame reference, not simple focal-length ratios.
 */
object SimulationMath {

    private const val EPS = 1e-9

    fun degreesToRadians(deg: Double): Double = deg * PI / 180.0

    fun radiansToDegrees(rad: Double): Double = rad * 180.0 / PI

    /** Horizontal field of view in degrees for a sensor width and focal length in mm. */
    fun horizontalFovDeg(sensorWidthMm: Double, focalLengthMm: Double): Double =
        radiansToDegrees(2.0 * atan(sensorWidthMm / (2.0 * focalLengthMm)))

    /** Vertical field of view in degrees for a sensor height and focal length in mm. */
    fun verticalFovDeg(sensorHeightMm: Double, focalLengthMm: Double): Double =
        radiansToDegrees(2.0 * atan(sensorHeightMm / (2.0 * focalLengthMm)))

    /** Diagonal field of view in degrees. */
    fun diagonalFovDeg(sensorWidthMm: Double, sensorHeightMm: Double, focalLengthMm: Double): Double =
        radiansToDegrees(2.0 * atan(hypot(sensorWidthMm, sensorHeightMm) / (2.0 * focalLengthMm)))

    /** Crop factor relative to 35 mm full frame: body diagonal / 43.2665 mm. */
    fun cropFactor(bodyWidthMm: Double, bodyHeightMm: Double): Double =
        ReferenceSensor.DIAGONAL_MM / hypot(bodyWidthMm, bodyHeightMm)

    /** Equivalent focal length = lens focal length x teleconverter factor x body crop factor. */
    fun equivalentFocalLengthMm(lensFocalMm: Double, teleconverterFactor: Double, cropFactor: Double): Double =
        lensFocalMm * teleconverterFactor * cropFactor

    /**
     * Target view for a lens on a body: the equivalent focal length is computed
     * first, then the FOV from the 36 x 24 mm reference sensor.
     */
    fun targetView(
        lensFocalMm: Double,
        teleconverterFactor: Double,
        bodyWidthMm: Double,
        bodyHeightMm: Double,
    ): TargetView {
        val crop = cropFactor(bodyWidthMm, bodyHeightMm)
        val equiv = equivalentFocalLengthMm(lensFocalMm, teleconverterFactor, crop)
        return TargetView(
            equivalentFocalMm = equiv,
            horizontalFovDeg = horizontalFovDeg(ReferenceSensor.WIDTH_MM, equiv),
            verticalFovDeg = verticalFovDeg(ReferenceSensor.HEIGHT_MM, equiv),
            diagonalFovDeg = diagonalFovDeg(ReferenceSensor.WIDTH_MM, ReferenceSensor.HEIGHT_MM, equiv),
        )
    }

    /**
     * Pick the phone camera to use for a target view.
     *
     * Only cameras whose horizontal FOV is at least as wide as the target are eligible
     * (so only cropping is ever needed, never upscaling). Among the eligible cameras
     * the narrowest one wins, because it needs the least digital cropping and therefore
     * keeps the most image quality. If no camera is wide enough, the widest camera is
     * returned with [CameraPick.targetTooWide] = true.
     */
    fun selectPhoneCamera(cameras: List<PhoneCameraSpec>, target: TargetView): CameraPick? {
        if (cameras.isEmpty()) return null
        val suitable = cameras.filter { it.horizontalFovDeg >= target.horizontalFovDeg - EPS }
        return if (suitable.isNotEmpty()) {
            val camera = suitable.minBy { it.horizontalFovDeg }
            val rawZoom = digitalZoomRatio(camera.horizontalFovDeg, target.horizontalFovDeg)
            val maxZoom = camera.maxDigitalZoom.coerceAtLeast(1.0)
            val clamped = rawZoom > maxZoom + EPS
            CameraPick(
                cameraId = camera.id,
                digitalZoom = rawZoom.coerceIn(1.0, maxZoom),
                zoomClamped = clamped,
                targetTooWide = false,
            )
        } else {
            val widest = cameras.maxBy { it.horizontalFovDeg }
            CameraPick(
                cameraId = widest.id,
                digitalZoom = 1.0,
                zoomClamped = false,
                targetTooWide = true,
            )
        }
    }

    /**
     * Digital zoom (Android CONTROL_ZOOM_RATIO) that shrinks the phone camera's
     * horizontal FOV to the target's: tan(phoneFov/2) / tan(targetFov/2), >= 1.
     */
    fun digitalZoomRatio(phoneHorizontalFovDeg: Double, targetHorizontalFovDeg: Double): Double {
        if (phoneHorizontalFovDeg <= 0.0 || targetHorizontalFovDeg <= 0.0) return 1.0
        return tan(degreesToRadians(phoneHorizontalFovDeg / 2.0)) /
            tan(degreesToRadians(targetHorizontalFovDeg / 2.0))
    }

    /**
     * Derives a camera's real field of view from a calibration photo.
     *
     * Pinhole model: a segment of real length L lying in a plane parallel to
     * the sensor at distance D projects to L / D on the normalized image
     * plane, wherever it sits in the frame. Its length in pixels therefore
     * gives the focal length in pixels, f = pixelLength * D / L, and with it
     * the FOV along the photo's long side (the sensor's long side, which the
     * simulation zooms against): 2 * atan((longSidePx / 2) / f).
     *
     * The photo must show the full sensor area (1x zoom, stream with the
     * active array's aspect ratio). Points are in photo pixels.
     *
     * @param reportedLongFovDeg the FOV of the sensor's long side as reported by Camera2
     * @return null when the inputs are invalid or the marked segment is too short
     */
    fun calibrateFromPhoto(
        reportedLongFovDeg: Double,
        imageWidthPx: Double,
        imageHeightPx: Double,
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double,
        realLengthM: Double,
        distanceM: Double,
    ): PhotoCalibration? {
        if (reportedLongFovDeg <= 0.0 || imageWidthPx <= 0.0 || imageHeightPx <= 0.0) return null
        if (realLengthM <= 0.0 || distanceM <= 0.0) return null
        val pixelLength = kotlin.math.hypot(x2 - x1, y2 - y1)
        if (pixelLength < MIN_CALIBRATION_SEGMENT_PX) return null
        val focalPx = pixelLength * distanceM / realLengthM
        val longPx = maxOf(imageWidthPx, imageHeightPx)
        val diagonalPx = kotlin.math.hypot(imageWidthPx, imageHeightPx)
        val realLongFov = radiansToDegrees(2.0 * atan(longPx / 2.0 / focalPx))
        return PhotoCalibration(
            realLongFovDeg = realLongFov,
            correctionFactor = realLongFov / reportedLongFovDeg,
            equivalentFocalMm = ReferenceSensor.DIAGONAL_MM * focalPx / diagonalPx,
        )
    }

    /** Shorter marked segments are too imprecise to calibrate from. */
    const val MIN_CALIBRATION_SEGMENT_PX = 20.0
}

/**
 * Result of [SimulationMath.calibrateFromPhoto].
 *
 * @property realLongFovDeg measured FOV along the sensor's long side
 * @property correctionFactor measured / reported FOV
 * @property equivalentFocalMm measured 35 mm equivalent focal length (diagonal based)
 */
data class PhotoCalibration(
    val realLongFovDeg: Double,
    val correctionFactor: Double,
    val equivalentFocalMm: Double,
)
