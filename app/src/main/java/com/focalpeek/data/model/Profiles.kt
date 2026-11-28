package com.focalpeek.data.model

import com.focalpeek.math.SimulationMath
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * User-defined simulation profiles: camera bodies, lenses and teleconverters.
 * Stored as a JSON string in DataStore; importable and exportable as a whole.
 */

data class CameraBodyProfile(
    val id: String,
    val name: String,
    val sensorWidthMm: Double,
    val sensorHeightMm: Double,
) {
    /** Crop factor relative to 35 mm full frame. */
    val cropFactor: Double
        get() = SimulationMath.cropFactor(sensorWidthMm, sensorHeightMm)

    val sensorDiagonalMm: Double
        get() = kotlin.math.hypot(sensorWidthMm, sensorHeightMm)

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("sensorWidthMm", sensorWidthMm)
        put("sensorHeightMm", sensorHeightMm)
    }

    companion object {
        fun fromJson(o: JSONObject): CameraBodyProfile? = try {
            CameraBodyProfile(
                id = o.getString("id").ifEmpty { UUID.randomUUID().toString() },
                name = o.getString("name"),
                sensorWidthMm = o.getDouble("sensorWidthMm"),
                sensorHeightMm = o.getDouble("sensorHeightMm"),
            )
        } catch (e: Exception) {
            null
        }
    }
}

data class LensProfile(
    val id: String,
    val name: String,
    val minFocalMm: Double,
    val maxFocalMm: Double,
) {
    val isZoom: Boolean
        get() = minFocalMm != maxFocalMm

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("minFocalMm", minFocalMm)
        put("maxFocalMm", maxFocalMm)
    }

    companion object {
        fun fromJson(o: JSONObject): LensProfile? = try {
            val min = o.getDouble("minFocalMm")
            val max = o.getDouble("maxFocalMm")
            LensProfile(
                id = o.getString("id").ifEmpty { UUID.randomUUID().toString() },
                name = o.getString("name"),
                minFocalMm = min.coerceAtMost(max),
                maxFocalMm = max,
            )
        } catch (e: Exception) {
            null
        }
    }
}

data class TeleconverterProfile(
    val id: String,
    val name: String,
    val factor: Double,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("factor", factor)
    }

    companion object {
        fun fromJson(o: JSONObject): TeleconverterProfile? = try {
            TeleconverterProfile(
                id = o.getString("id").ifEmpty { UUID.randomUUID().toString() },
                name = o.getString("name"),
                factor = o.getDouble("factor"),
            )
        } catch (e: Exception) {
            null
        }
    }
}

data class ProfileSet(
    val bodies: List<CameraBodyProfile>,
    val lenses: List<LensProfile>,
    val teleconverters: List<TeleconverterProfile>,
) {
    fun toJsonString(): String = JSONObject().apply {
        put("format", "focalpeek-profiles")
        put("version", 1)
        put("bodies", JSONArray().apply { bodies.forEach { put(it.toJson()) } })
        put("lenses", JSONArray().apply { lenses.forEach { put(it.toJson()) } })
        put("teleconverters", JSONArray().apply { teleconverters.forEach { put(it.toJson()) } })
    }.toString()

    companion object {
        fun fromJsonString(text: String): ProfileSet? = try {
            val root = JSONObject(text)
            ProfileSet(
                bodies = root.getJSONArray("bodies").jsonObjects().mapNotNull { CameraBodyProfile.fromJson(it) },
                lenses = root.getJSONArray("lenses").jsonObjects().mapNotNull { LensProfile.fromJson(it) },
                teleconverters = root.getJSONArray("teleconverters").jsonObjects().mapNotNull { TeleconverterProfile.fromJson(it) },
            )
        } catch (e: Exception) {
            null
        }
    }
}

/** Iterates a JSONArray as a list of JSONObjects. */
private fun JSONArray.jsonObjects(): List<JSONObject> =
    (0 until length()).map { getJSONObject(it) }

/** Built-in presets, used on first start and when re-importing defaults. */
object Presets {
    val bodies = listOf(
        CameraBodyProfile("body-a7c2", "Sony A7C II (full frame)", 35.6, 23.8),
        CameraBodyProfile("body-sony-apsc", "Sony APS-C (generic)", 23.5, 15.6),
        CameraBodyProfile("body-canon-apsc", "Canon APS-C (generic)", 22.3, 14.9),
        CameraBodyProfile("body-mft", "Micro Four Thirds (generic)", 17.3, 13.0),
    )

    val lenses = listOf(
        LensProfile("lens-24-70", "24-70mm f/2.8", 24.0, 70.0),
        LensProfile("lens-24-105", "24-105mm f/4", 24.0, 105.0),
        LensProfile("lens-70-200", "70-200mm f/2.8", 70.0, 200.0),
        LensProfile("lens-100-400", "100-400mm f/4.5-5.6", 100.0, 400.0),
        LensProfile("lens-50", "50mm f/1.8", 50.0, 50.0),
        LensProfile("lens-200", "200mm f/2.0", 200.0, 200.0),
        LensProfile("lens-400", "400mm f/5.6", 400.0, 400.0),
    )

    val teleconverters = listOf(
        TeleconverterProfile("tc-none", "None", 1.0),
        TeleconverterProfile("tc-14", "1.4x teleconverter", 1.4),
        TeleconverterProfile("tc-20", "2.0x teleconverter", 2.0),
    )

    fun defaultSet() = ProfileSet(bodies, lenses, teleconverters)
}
