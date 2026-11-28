package com.focalpeek.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.focalpeek.camera.PhoneCameraRepository
import com.focalpeek.data.model.PhoneCameraInfo

/**
 * Debug screen listing every phone camera with the raw Camera2 values and
 * the derived field-of-view numbers, so the user can verify them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugCamerasScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val cameras by remember { mutableStateOf(PhoneCameraRepository(context).listCameras()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Phone cameras") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        if (cameras.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("No cameras found")
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(cameras, key = { it.id }) { camera ->
                    CameraCard(camera)
                }
            }
        }
    }
}

@Composable
private fun CameraCard(camera: PhoneCameraInfo) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(camera.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = "id ${camera.id}" +
                    (camera.logicalParentId?.let { "  (physical camera of logical $it)" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            DividerRow()
            ValueRow("Lens focal lengths", formatMm(camera.lensFocalLengthMm))
            ValueRow(
                "Sensor physical size",
                "%.2f x %.2f mm".format(camera.sensorPhysicalWidthMm, camera.sensorPhysicalHeightMm),
            )
            ValueRow(
                "Pixel array",
                "${camera.pixelArraySize.width} x ${camera.pixelArraySize.height}",
            )
            ValueRow(
                "Active array",
                "${camera.activeArray.left},${camera.activeArray.top} - " +
                    "${camera.activeArray.right},${camera.activeArray.bottom}",
            )
            ValueRow("Max digital zoom", "%.1fx".format(camera.maxDigitalZoom))
            ValueRow("Effective sensor", "%.2f x %.2f mm".format(camera.effectiveSensorWidthMm, camera.effectiveSensorHeightMm))
            DividerRow()
            ValueRow("Horizontal FOV", formatDeg(camera.horizontalFovDeg))
            ValueRow("Vertical FOV", formatDeg(camera.verticalFovDeg))
            ValueRow("Diagonal FOV", formatDeg(camera.diagonalFovDeg))
            ValueRow("35mm equiv. focal length", formatMm(camera.equivalent35mmFocalLengthMm))
        }
    }
}

@Composable
private fun DividerRow() {
    androidx.compose.material3.HorizontalDivider(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    )
}

@Composable
private fun ValueRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun formatDeg(deg: Double?): String =
    if (deg == null) "n/a" else "%.2f\u00B0".format(deg)

private fun formatMm(mm: Double?): String =
    if (mm == null) "n/a" else "%.2f mm".format(mm)
