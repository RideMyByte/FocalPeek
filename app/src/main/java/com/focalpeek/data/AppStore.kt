package com.focalpeek.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.focalpeek.data.model.CalibrationData
import com.focalpeek.data.model.CalibrationUtil
import com.focalpeek.data.model.Presets
import com.focalpeek.data.model.ProfileSet
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.focalPeekDataStore by preferencesDataStore(name = "focalpeek")

/**
 * Persists user profiles and phone-camera calibrations with DataStore
 * (a single JSON string per domain, which doubles as the import/export format).
 */
class AppStore(private val context: Context) {

    private val profilesKey = stringPreferencesKey("profiles_json")
    private val calibrationKey = stringPreferencesKey("calibration_json")

    private val dataStore = context.focalPeekDataStore

    val profiles: Flow<ProfileSet> = dataStore.data
        .map { prefs ->
            ProfileSet.fromJsonString(prefs[profilesKey] ?: "") ?: Presets.defaultSet()
        }
        .catch { emit(Presets.defaultSet()) }
        .distinctUntilChanged()

    val calibration: Flow<Map<String, CalibrationData>> = dataStore.data
        .map { prefs -> CalibrationUtil.decode(prefs[calibrationKey]) }
        .catch { emit(emptyMap()) }
        .distinctUntilChanged()

    suspend fun saveProfiles(set: ProfileSet) {
        dataStore.edit { prefs ->
            prefs[profilesKey] = set.toJsonString()
        }
    }

    suspend fun saveCalibration(cameraId: String, data: CalibrationData) {
        dataStore.edit { prefs ->
            val current = CalibrationUtil.decode(prefs[calibrationKey])
            prefs[calibrationKey] = CalibrationUtil.encode(current + (cameraId to data))
        }
    }

    suspend fun clearCalibration(cameraId: String) {
        dataStore.edit { prefs ->
            val current = CalibrationUtil.decode(prefs[calibrationKey]) - cameraId
            prefs[calibrationKey] = CalibrationUtil.encode(current)
        }
    }
}
