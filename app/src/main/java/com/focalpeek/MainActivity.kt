package com.focalpeek

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.focalpeek.ui.CalibrationScreen
import com.focalpeek.ui.DebugCamerasScreen
import com.focalpeek.ui.MainScreen
import com.focalpeek.ui.ProfilesScreen
import com.focalpeek.ui.theme.FocalPeekTheme
import kotlinx.coroutines.flow.MutableStateFlow

/** Top-level screens of the app. */
enum class AppScreen { MAIN, CAMERAS, PROFILES, CALIBRATION }

class MainActivity : ComponentActivity() {

    private val screen = MutableStateFlow(AppScreen.MAIN)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val current = screen
        setContent {
            FocalPeekTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    when (val active = current.collectAsState().value) {
                        AppScreen.MAIN -> MainScreen(onNavigate = { current.value = it })
                        AppScreen.CAMERAS -> DebugCamerasScreen(onBack = { current.value = AppScreen.MAIN })
                        AppScreen.PROFILES -> ProfilesScreen(onBack = { current.value = AppScreen.MAIN })
                        AppScreen.CALIBRATION -> CalibrationScreen(onBack = { current.value = AppScreen.MAIN })
                    }
                }
            }
        }
    }
}
