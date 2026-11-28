package com.focalpeek

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.focalpeek.data.AppStore
import com.focalpeek.data.model.CalibrationData
import com.focalpeek.data.model.Presets
import com.focalpeek.data.model.ProfileSet
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Single view model for the app: user profiles, calibrations and import/export.
 */
class FocalPeekViewModel(application: Application) : AndroidViewModel(application) {

    private val store = AppStore(application)

    val profiles: StateFlow<ProfileSet> = store.profiles
        .stateIn(viewModelScope, SharingStarted.Eagerly, Presets.defaultSet())

    val calibration: StateFlow<Map<String, CalibrationData>> = store.calibration
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun saveProfiles(set: ProfileSet) {
        viewModelScope.launch { store.saveProfiles(set) }
    }

    fun saveCalibration(cameraId: String, data: CalibrationData) {
        viewModelScope.launch { store.saveCalibration(cameraId, data) }
    }

    fun clearCalibration(cameraId: String) {
        viewModelScope.launch { store.clearCalibration(cameraId) }
    }

    /** Replaces the stored profiles with the parsed [json] text. Returns null when invalid. */
    fun importProfiles(json: String): Boolean {
        val parsed = ProfileSet.fromJsonString(json) ?: return false
        viewModelScope.launch { store.saveProfiles(parsed) }
        return true
    }

    fun resetToPresets() {
        viewModelScope.launch { store.saveProfiles(Presets.defaultSet()) }
    }
}
