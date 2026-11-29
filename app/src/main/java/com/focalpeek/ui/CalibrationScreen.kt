package com.focalpeek.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.focalpeek.FocalPeekViewModel
import com.focalpeek.camera.CameraPreviewView
import com.focalpeek.camera.PhoneCameraRepository
import com.focalpeek.data.model.CalibrationData
import com.focalpeek.data.model.PhoneCameraInfo
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.roundToInt
import kotlin.math.tan
import kotlinx.coroutines.launch

/**
 * Calibrates a phone camera by photographing an object of known width at a
 * known distance and marking its edges on the preview.
 *
 * Zoom is locked to 1x: the calibration describes the camera's natural view.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalibrationScreen(
    onBack: () -> Unit,
    viewModel: FocalPeekViewModel = viewModel(),
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val cameras = remember { PhoneCameraRepository(context).listCameras() }
    val calibration by viewModel.calibration.collectAsState()

    var selectedId by remember { mutableStateOf(cameras.firstOrNull()?.id) }
    var leftFraction by remember { mutableFloatStateOf(0.35f) }
    var rightFraction by remember { mutableFloatStateOf(0.65f) }
    var widthText by remember { mutableStateOf("20") }
    var widthUnit by remember { mutableStateOf("cm") }
    var distanceText by remember { mutableStateOf("5") }
    var distanceUnit by remember { mutableStateOf("m") }
    var overrideText by remember { mutableStateOf("") }
    var cameraStatus by remember { mutableStateOf<String?>(null) }
    var previewAspect by remember { mutableFloatStateOf(4f / 3f) }
    var containerWidth by remember { mutableFloatStateOf(0f) }

    val selectedCamera = cameras.firstOrNull { it.id == selectedId }
    val storedCalibration = selectedId?.let { calibration[it] }

    var hasCameraPermission by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val requestPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> hasCameraPermission = granted }

    // Re-read the stored override whenever the selection changes.
    LaunchedEffect(selectedId) {
        overrideText = selectedId?.let { calibration[it] }?.equivalentFocalOverrideMm?.toString() ?: ""
        cameraStatus = null
    }

    val widthM = widthText.toDoubleOrNull()?.let { if (widthUnit == "cm") it / 100.0 else it }
    val distanceM = distanceText.toDoubleOrNull()?.let { if (distanceUnit == "cm") it / 100.0 else it }
    // The markers measure along the screen's horizontal axis, which in the
    // portrait UI is usually the sensor's short side.
    val result = if (selectedCamera?.screenHorizontalFovDeg != null) {
        computeCalibration(
            baseHorizontalFovDeg = selectedCamera.screenHorizontalFovDeg!!,
            leftFraction = leftFraction.toDouble(),
            rightFraction = rightFraction.toDouble(),
            objectWidthM = widthM ?: 0.0,
            distanceM = distanceM ?: 0.0,
        )
    } else {
        null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Calibration") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        if (cameras.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("No cameras found on this device.")
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Text(
                text = "Photograph an object of known width at a known distance, then drag the two " +
                    "yellow markers to the left and right edge of the object. The app derives the " +
                    "real field of view of this camera from your measurements.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))

            // --- camera selection ------------------------------------------
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                cameras.forEach { camera ->
                    FilterChip(
                        selected = camera.id == selectedId,
                        onClick = { selectedId = camera.id },
                        label = { Text(shortCameraLabel(camera)) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            if (!hasCameraPermission) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("Camera access needed", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Calibration uses the live camera preview at 1x zoom.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { requestPermission.launch(Manifest.permission.CAMERA) }) {
                            Text("Grant camera access")
                        }
                    }
                }
            } else {
                // --- preview with edge markers ------------------------------
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(previewAspect)
                        .onSizeChanged { containerWidth = it.width.toFloat() },
                    contentAlignment = Alignment.Center,
                ) {
                    selectedId?.let { id ->
                        AndroidView(
                            factory = { ctx ->
                                val view = CameraPreviewView(ctx)
                                view.onStatus = { cameraStatus = it }
                                view.onPreviewSize = { w, h ->
                                    if (h > 0) previewAspect = w.toFloat() / h
                                }
                                view
                            },
                            update = { view -> view.startCamera(id, 1.0) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    // Visual marker lines (interaction happens on the layer below).
                    if (cameraStatus == null && containerWidth > 0f) {
                        MarkerLine(fraction = leftFraction, containerWidth = containerWidth)
                        MarkerLine(fraction = rightFraction, containerWidth = containerWidth)
                    }

                    // Drag layer: static full-size surface, grabs the nearest marker.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(selectedId) {
                                var grabbed = 0 // 0 = left, 1 = right, -1 = none
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        val grabRadius = 48.dp.toPx()
                                        val dLeft = abs(offset.x - leftFraction * size.width)
                                        val dRight = abs(offset.x - rightFraction * size.width)
                                        grabbed = when {
                                            dLeft <= grabRadius && dLeft <= dRight -> 0
                                            dRight <= grabRadius -> 1
                                            else -> -1
                                        }
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        if (grabbed < 0) return@detectDragGestures
                                        val frac = (change.position.x / size.width).coerceIn(0.01f, 0.99f)
                                        if (grabbed == 0) {
                                            leftFraction = frac.coerceAtMost(rightFraction - 0.02f)
                                        } else {
                                            rightFraction = frac.coerceAtLeast(leftFraction + 0.02f)
                                        }
                                    },
                                    onDragEnd = { grabbed = -1 },
                                    onDragCancel = { grabbed = -1 },
                                )
                            },
                    )

                    cameraStatus?.let { message ->
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(Color.Black.copy(alpha = 0.5f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(message, color = Color.White)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                // --- measurements -------------------------------------------
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = widthText,
                        onValueChange = { widthText = it },
                        label = { Text("Object width") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    UnitToggle(unit = widthUnit, onSelect = { widthUnit = it })
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = distanceText,
                        onValueChange = { distanceText = it },
                        label = { Text("Distance to object") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    UnitToggle(unit = distanceUnit, onSelect = { distanceUnit = it })
                }
                Spacer(Modifier.height(12.dp))

                // --- result ----------------------------------------------------
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        selectedCamera?.let { camera ->
                            Row {
                                Text(
                                    "Reported wide-angle FOV (Camera2):",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    camera.horizontalFovDeg?.let { "%.1f°".format(it) } ?: "unknown",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        if (result != null) {
                            // Show the calibrated FOV of the sensor's long side, the
                            // value the simulation actually uses.
                            val (_, factor) = result
                            val realFov = (selectedCamera?.horizontalFovDeg ?: 0.0) * factor
                            Row {
                                Text(
                                    "Measured object span:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    objectSpanText(leftFraction, rightFraction, selectedCamera),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Row {
                                Text(
                                    "Calibrated FOV:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "%.1f°".format(realFov),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Row {
                                Text(
                                    "Correction factor:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "%.3fx".format(factor),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        } else {
                            Text(
                                "Enter width and distance and mark the object edges to see the result.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (storedCalibration != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Stored: factor %.3fx".format(storedCalibration.correctionFactor) +
                                    (storedCalibration.equivalentFocalOverrideMm?.let {
                                        " | override %.1f mm (35 mm equiv.)".format(it)
                                    } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            enabled = result != null,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                result?.let { (_, factor) ->
                                    selectedId?.let { id ->
                                        viewModel.saveCalibration(id, CalibrationData(correctionFactor = factor))
                                        scope.launch { snackbarHostState.showSnackbar("Calibration saved") }
                                    }
                                }
                            },
                        ) {
                            Text("Save calibration")
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                // --- manual override ---------------------------------------------
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Manual override", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Instead of the measured correction, force this camera to behave like a " +
                                "lens with a known 35 mm full-frame equivalent focal length (diagonal " +
                                "based). This ignores the correction factor.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = overrideText,
                            onValueChange = { overrideText = it },
                            label = { Text("Equivalent focal length (mm)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        )
                        Row {
                            Button(
                                enabled = overrideText.toDoubleOrNull()?.let { it > 0 } == true,
                                onClick = {
                                    selectedId?.let { id ->
                                        viewModel.saveCalibration(
                                            id,
                                            CalibrationData(
                                                correctionFactor = storedCalibration?.correctionFactor ?: 1.0,
                                                equivalentFocalOverrideMm = overrideText.toDoubleOrNull(),
                                            ),
                                        )
                                        scope.launch { snackbarHostState.showSnackbar("Override saved") }
                                    }
                                },
                            ) { Text("Save override") }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                enabled = storedCalibration != null,
                                onClick = {
                                    selectedId?.let { id ->
                                        viewModel.clearCalibration(id)
                                        overrideText = ""
                                        scope.launch { snackbarHostState.showSnackbar("Calibration reset") }
                                    }
                                },
                            ) { Text("Reset") }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

/** A thin vertical marker line at [fraction] (0..1) of [containerWidth] px. */
@Composable
private fun MarkerLine(fraction: Float, containerWidth: Float) {
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(3.dp)
            .offset {
                IntOffset((fraction * containerWidth).roundToInt() - 2, 0)
            }
            .background(Color(0xFFEAB308)),
    )
}

@Composable
private fun UnitToggle(unit: String, onSelect: (String) -> Unit) {
    Row {
        listOf("m", "cm").forEach { u ->
            FilterChip(
                selected = unit == u,
                onClick = { onSelect(u) },
                label = { Text(u) },
            )
            if (u == "m") Spacer(Modifier.width(8.dp))
        }
    }
}

private fun shortCameraLabel(camera: PhoneCameraInfo): String {
    val equivalent = camera.equivalent35mmFocalLengthMm
    val facing = when (camera.facing) {
        PhoneCameraInfo.FACING_FRONT -> "Front"
        PhoneCameraInfo.FACING_EXTERNAL -> "Aux"
        else -> "Back"
    }
    return if (equivalent != null) "$facing ${equivalent.toInt()} mm" else facing
}

/**
 * Computes the calibrated horizontal FOV from the calibration geometry.
 *
 * Model: pinhole projection around the optical axis. A marker at frame fraction
 * [u] sits at angle atan((u - 0.5) * tan(nominalHalfFov)) from the axis. The
 * object's true angular width is 2 * atan(width / (2 * distance)); scaling the
 * nominal FOV by the ratio of the two angles yields the real FOV (a local
 * linear approximation, accurate when the object is near the frame center).
 *
 * Returns (realFovDeg, correctionFactor) or null when the inputs are invalid.
 */
internal fun computeCalibration(
    baseHorizontalFovDeg: Double,
    leftFraction: Double,
    rightFraction: Double,
    objectWidthM: Double,
    distanceM: Double,
): Pair<Double, Double>? {
    if (rightFraction - leftFraction < 0.01) return null
    if (objectWidthM <= 0.0 || distanceM <= 0.0) return null
    if (baseHorizontalFovDeg <= 0.0) return null

    val nominalHalf = Math.toRadians(baseHorizontalFovDeg / 2.0)
    val a1 = atan((leftFraction - 0.5) * tan(nominalHalf))
    val a2 = atan((rightFraction - 0.5) * tan(nominalHalf))
    val span = a2 - a1
    if (span <= 0.0) return null

    val objectAngle = 2.0 * atan(objectWidthM / (2.0 * distanceM))
    val scale = objectAngle / span
    return (baseHorizontalFovDeg * scale) to scale
}

private fun objectSpanText(
    leftFraction: Float,
    rightFraction: Float,
    camera: PhoneCameraInfo?,
): String {
    val fov = camera?.screenHorizontalFovDeg ?: return "unknown"
    val nominalHalf = Math.toRadians(fov / 2.0)
    val a1 = atan((leftFraction - 0.5) * tan(nominalHalf))
    val a2 = atan((rightFraction - 0.5) * tan(nominalHalf))
    return "%.2f°".format(Math.toDegrees(a2 - a1))
}
