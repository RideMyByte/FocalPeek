package com.focalpeek.data.model

import com.focalpeek.math.SimulationMath
import org.json.JSONArray
import org.json.JSONObject

/**
 * Per-phone-camera calibration.
 *
 * @property correctionFactor multiplies the camera's derived FOV (1.0 = as reported by Camera2).
 * @property equivalentFocalOverrideMm manual override of the 35 mm equivalent focal length
 * (diagonal based). When set, the FOV is recomputed from this value for the 36 x 24 mm
 * reference sensor and [correctionFactor] is ignored.
 */
data class CalibrationData(
    val correctionFactor: Double = 1.0,
    val equivalentFocalOverrideMm: Double? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("correctionFactor", correctionFactor)
        put(
            "equivalentFocalOverrideMm",
            equivalentFocalOverrideMm ?: JSONObject.NULL,
        )
    }

    companion object {
        fun fromJson(o: JSONObject): CalibrationData = try {
            CalibrationData(
                correctionFactor = o.optDouble("correctionFactor", 1.0),
                equivalentFocalOverrideMm = if (o.isNull("equivalentFocalOverrideMm")) {
                    null
                } else {
                    o.optDouble("equivalentFocalOverrideMm", Double.NaN).takeIf { !it.isNaN() }
                },
            )
        } catch (e: Exception) {
            CalibrationData()
        }
    }
}

/** The (calibrated) field of view of a phone camera, in degrees. */
data class CalibratedFov(
    val horizontalDeg: Double,
    val verticalDeg: Double,
    val diagonalDeg: Double,
) {
    val known: Boolean
        get() = horizontalDeg > 0.0

    companion object {
        val Unknown = CalibratedFov(0.0, 0.0, 0.0)
    }
}

/**
 * Applies a calibration to a camera's reported FOV.
 *
 * The calibration map is stored as a JSON string keyed by phone camera ID.
 */
object CalibrationUtil {

    fun calibratedFov(
        baseHorizontalDeg: Double?,
        baseVerticalDeg: Double?,
        baseDiagonalDeg: Double?,
        calibration: CalibrationData?,
    ): CalibratedFov {
        val override = calibration?.equivalentFocalOverrideMm
        if (override != null && override > 0.0) {
            // Recompute from the manual equivalent focal length (diagonal based).
            return CalibratedFov(
                SimulationMath.horizontalFovDeg(36.0, override),
                SimulationMath.verticalFovDeg(24.0, override),
                SimulationMath.diagonalFovDeg(36.0, 24.0, override),
            )
        }
        val baseH = baseHorizontalDeg ?: return CalibratedFov.Unknown
        val factor = calibration?.correctionFactor ?: 1.0
        return CalibratedFov(
            baseH * factor,
            (baseVerticalDeg ?: baseH) * factor,
            (baseDiagonalDeg ?: baseH) * factor,
        )
    }

    fun encode(map: Map<String, CalibrationData>): String = JSONObject().apply {
        map.forEach { (id, data) -> put(id, data.toJson()) }
    }.toString()

    fun decode(text: String?): Map<String, CalibrationData> {
        if (text.isNullOrBlank()) return emptyMap()
        return try {
            val root = JSONObject(text)
            root.keys().asSequence().associateWith { key -> CalibrationData.fromJson(root.getJSONObject(key)) }
        } catch (e: Exception) {
            emptyMap()
        }
    }
}
