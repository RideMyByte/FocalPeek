package com.focalpeek.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.focalpeek.FocalPeekViewModel
import com.focalpeek.camera.CameraPreviewView
import com.focalpeek.camera.PhoneCameraRepository
import com.focalpeek.data.model.CalibrationData
import com.focalpeek.data.model.PhoneCameraInfo
import com.focalpeek.math.PhotoCalibration
import com.focalpeek.math.SimulationMath
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Calibrates a phone camera from a photo: take a picture of an object with a
 * known length at a known distance, mark both ends of that length on the
 * frozen photo, and the app derives the camera's real field of view.
 *
 * Zoom is locked to 1x so the photo shows the camera's natural, full view.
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
    var lengthText by remember { mutableStateOf("29.7") }
    var lengthUnit by remember { mutableStateOf("cm") }
    var distanceText by remember { mutableStateOf("1") }
    var distanceUnit by remember { mutableStateOf("m") }
    var overrideText by remember { mutableStateOf("") }
    var cameraStatus by remember { mutableStateOf<String?>(null) }
    var previewAspect by remember { mutableFloatStateOf(3f / 4f) }
    var previewView by remember { mutableStateOf<CameraPreviewView?>(null) }

    // Frozen calibration photo and the two marked points (normalized 0..1).
    var photo by remember { mutableStateOf<ImageBitmap?>(null) }
    var pointA by remember { mutableStateOf<Offset?>(null) }
    var pointB by remember { mutableStateOf<Offset?>(null) }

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

    // A new camera needs a new photo; also re-read the stored override.
    LaunchedEffect(selectedId) {
        overrideText = selectedId?.let { calibration[it] }?.equivalentFocalOverrideMm?.toString() ?: ""
        cameraStatus = null
        photo = null
        pointA = null
        pointB = null
    }

    val lengthM = lengthText.replace(',', '.').toDoubleOrNull()
        ?.let { if (lengthUnit == "cm") it / 100.0 else it }
    val distanceM = distanceText.replace(',', '.').toDoubleOrNull()
        ?.let { if (distanceUnit == "cm") it / 100.0 else it }
    val currentPhoto = photo
    val a = pointA
    val b = pointB
    val result: PhotoCalibration? =
        if (currentPhoto != null && a != null && b != null && selectedCamera?.horizontalFovDeg != null) {
            val w = currentPhoto.width.toDouble()
            val h = currentPhoto.height.toDouble()
            SimulationMath.calibrateFromPhoto(
                reportedLongFovDeg = selectedCamera.horizontalFovDeg!!,
                imageWidthPx = w,
                imageHeightPx = h,
                x1 = a.x * w, y1 = a.y * h,
                x2 = b.x * w, y2 = b.y * h,
                realLengthM = lengthM ?: 0.0,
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
                text = "1. Put an object with a known length (ruler, A4 sheet = 29.7 cm, door frame) " +
                    "flat and facing the camera.\n" +
                    "2. Measure the distance from the phone camera to the object.\n" +
                    "3. Take a photo, then mark both ends of the known length with points A and B.",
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
                            "Calibration takes a photo with the camera at 1x zoom.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { requestPermission.launch(Manifest.permission.CAMERA) }) {
                            Text("Grant camera access")
                        }
                    }
                }
                return@Column
            }

            if (currentPhoto == null) {
                // --- step 1: live preview, take the photo --------------------
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(previewAspect),
                    contentAlignment = Alignment.Center,
                ) {
                    selectedId?.let { id ->
                        AndroidView(
                            factory = { ctx ->
                                val view = CameraPreviewView(ctx)
                                view.onStatus = { cameraStatus = it }
                                view.onPreviewRunning = { cameraStatus = null }
                                view.onPreviewSize = { w, h ->
                                    if (h > 0) previewAspect = w.toFloat() / h
                                }
                                previewView = view
                                view
                            },
                            update = { view -> view.startCamera(id, 1.0) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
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
                Spacer(Modifier.height(8.dp))
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = cameraStatus == null,
                    onClick = {
                        val bitmap = previewView?.captureBitmap()
                        if (bitmap == null) {
                            scope.launch { snackbarHostState.showSnackbar("Preview not ready yet") }
                        } else {
                            photo = bitmap.asImageBitmap()
                            pointA = null
                            pointB = null
                        }
                    },
                ) { Text("Take calibration photo") }
            } else {
                // --- step 2: mark the known length on the photo ---------------
                Text(
                    when {
                        a == null -> "Tap the first end of the known length (A)."
                        b == null -> "Tap the other end (B)."
                        else -> "Drag anywhere to fine-tune the nearest point; tap to move it there."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                MeasurePhoto(
                    photo = currentPhoto,
                    pointA = a,
                    pointB = b,
                    onPointA = { pointA = it },
                    onPointB = { pointB = it },
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        photo = null
                        pointA = null
                        pointB = null
                    },
                ) { Text("Retake photo") }
            }
            Spacer(Modifier.height(12.dp))

            // --- measurements -------------------------------------------------
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = lengthText,
                    onValueChange = { lengthText = it },
                    label = { Text("Real length A–B") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                UnitToggle(unit = lengthUnit, onSelect = { lengthUnit = it })
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = distanceText,
                    onValueChange = { distanceText = it },
                    label = { Text("Distance camera → object") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                UnitToggle(unit = distanceUnit, onSelect = { distanceUnit = it })
            }
            Spacer(Modifier.height(12.dp))

            // --- result -------------------------------------------------------
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    selectedCamera?.horizontalFovDeg?.let {
                        ResultRow("Reported FOV (long side):", "%.1f°".format(it))
                    }
                    if (result != null) {
                        ResultRow("Measured FOV (long side):", "%.1f°".format(result.realLongFovDeg), bold = true)
                        ResultRow("Measured 35 mm equivalent:", "%.1f mm".format(result.equivalentFocalMm))
                        ResultRow("Correction factor:", "%.3fx".format(result.correctionFactor), bold = true)
                        if (result.correctionFactor !in 0.8..1.25) {
                            Text(
                                "Unusually large deviation – check length, distance and the marked points.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    } else {
                        Text(
                            if (currentPhoto == null) {
                                "Take a photo to start."
                            } else {
                                "Mark A and B and enter length and distance to see the result."
                            },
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
                            val id = selectedId
                            if (result != null && id != null) {
                                viewModel.saveCalibration(id, CalibrationData(correctionFactor = result.correctionFactor))
                                scope.launch { snackbarHostState.showSnackbar("Calibration saved") }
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
                            enabled = overrideText.replace(',', '.').toDoubleOrNull()?.let { it > 0 } == true,
                            onClick = {
                                selectedId?.let { id ->
                                    viewModel.saveCalibration(
                                        id,
                                        CalibrationData(
                                            correctionFactor = storedCalibration?.correctionFactor ?: 1.0,
                                            equivalentFocalOverrideMm = overrideText.replace(',', '.').toDoubleOrNull(),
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

@Composable
private fun ResultRow(label: String, value: String, bold: Boolean = false) {
    Row {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (bold) FontWeight.SemiBold else null,
        )
    }
}

private val MarkerColor = Color(0xFFEAB308)

/**
 * The frozen calibration photo with two measurement points.
 *
 * Touch handling: every touch on the photo is consumed (the surrounding
 * scroll never steals it). The first two taps place A and B. After that, a
 * tap moves the nearest point to the tap position, and a drag moves the
 * nearest point *relative* to the finger, so the finger never covers it.
 * While dragging, a magnifier shows the area around the point.
 */
@Composable
private fun MeasurePhoto(
    photo: ImageBitmap,
    pointA: Offset?,
    pointB: Offset?,
    onPointA: (Offset) -> Unit,
    onPointB: (Offset) -> Unit,
) {
    // 0 = A, 1 = B, -1 = none being dragged.
    var activePoint by remember { mutableIntStateOf(-1) }
    // Current points as seen by the gesture coroutine (callbacks update the parent).
    val latestA by androidx.compose.runtime.rememberUpdatedState(pointA)
    val latestB by androidx.compose.runtime.rememberUpdatedState(pointB)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(photo.width.toFloat() / photo.height)
            .pointerInput(photo) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    fun normalized(p: Offset) = Offset(
                        (p.x / w).coerceIn(0f, 1f),
                        (p.y / h).coerceIn(0f, 1f),
                    )
                    val downN = normalized(down.position)
                    val a = latestA
                    val b = latestB
                    val target: Int
                    val created: Boolean
                    when {
                        a == null -> { target = 0; created = true; onPointA(downN) }
                        b == null -> { target = 1; created = true; onPointB(downN) }
                        else -> {
                            created = false
                            val da = (Offset(a.x * w, a.y * h) - down.position).getDistance()
                            val db = (Offset(b.x * w, b.y * h) - down.position).getDistance()
                            target = if (da <= db) 0 else 1
                        }
                    }
                    val start = if (target == 0) latestA ?: downN else latestB ?: downN
                    val set: (Offset) -> Unit = if (target == 0) onPointA else onPointB
                    var moved = false
                    activePoint = target
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        val delta = change.position - down.position
                        if (!moved && delta.getDistance() > viewConfiguration.touchSlop) moved = true
                        if (moved) {
                            set(
                                Offset(
                                    (start.x + delta.x / w).coerceIn(0f, 1f),
                                    (start.y + delta.y / h).coerceIn(0f, 1f),
                                ),
                            )
                        }
                        change.consume()
                    }
                    if (!moved && !created) set(downN)
                    activePoint = -1
                }
            },
    ) {
        Image(
            bitmap = photo,
            contentDescription = "Calibration photo",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )
        Canvas(Modifier.fillMaxSize()) {
            val pa = pointA?.let { Offset(it.x * size.width, it.y * size.height) }
            val pb = pointB?.let { Offset(it.x * size.width, it.y * size.height) }
            if (pa != null && pb != null) {
                drawLine(Color.Black.copy(alpha = 0.6f), pa, pb, strokeWidth = 4.dp.toPx())
                drawLine(MarkerColor, pa, pb, strokeWidth = 2.dp.toPx())
            }
            pa?.let { drawMarker(it) }
            pb?.let { drawMarker(it) }

            val active = when (activePoint) {
                0 -> pointA
                1 -> pointB
                else -> null
            }
            if (active != null) drawMagnifier(photo, active)
        }
    }
}

/** Crosshair with a ring, readable on bright and dark backgrounds. */
private fun DrawScope.drawMarker(p: Offset) {
    val r = 12.dp.toPx()
    val arm = 18.dp.toPx()
    val thin = 1.5.dp.toPx()
    drawCircle(Color.Black.copy(alpha = 0.6f), radius = r, center = p, style = Stroke(width = 4.dp.toPx()))
    drawCircle(MarkerColor, radius = r, center = p, style = Stroke(width = 2.dp.toPx()))
    drawLine(MarkerColor, Offset(p.x - arm, p.y), Offset(p.x + arm, p.y), strokeWidth = thin)
    drawLine(MarkerColor, Offset(p.x, p.y - arm), Offset(p.x, p.y + arm), strokeWidth = thin)
}

/**
 * Draws a 4x magnifier of the photo around [point] (normalized) in the
 * corner farthest from the point.
 */
private fun DrawScope.drawMagnifier(photo: ImageBitmap, point: Offset) {
    val loupe = 128.dp.toPx()
    val margin = 8.dp.toPx()
    val magnification = 4f
    val left = if (point.x < 0.5f) size.width - loupe - margin else margin
    val top = if (point.y < 0.5f) size.height - loupe - margin else margin

    // Source square in photo pixels, clamped to the photo.
    val scale = photo.width / size.width
    val srcSize = (loupe / magnification * scale).roundToInt()
        .coerceAtMost(minOf(photo.width, photo.height))
    val px = point.x * photo.width
    val py = point.y * photo.height
    val srcX = (px - srcSize / 2f).roundToInt().coerceIn(0, photo.width - srcSize)
    val srcY = (py - srcSize / 2f).roundToInt().coerceIn(0, photo.height - srcSize)

    drawRect(Color.Black, topLeft = Offset(left - 2f, top - 2f), size = Size(loupe + 4f, loupe + 4f))
    drawImage(
        image = photo,
        srcOffset = IntOffset(srcX, srcY),
        srcSize = IntSize(srcSize, srcSize),
        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
        dstSize = IntSize(loupe.roundToInt(), loupe.roundToInt()),
    )
    drawRect(
        MarkerColor,
        topLeft = Offset(left, top),
        size = Size(loupe, loupe),
        style = Stroke(width = 2.dp.toPx()),
    )
    // Crosshair at the point's position inside the magnified square.
    val cx = left + (px - srcX) / srcSize * loupe
    val cy = top + (py - srcY) / srcSize * loupe
    val thin = 1.dp.toPx()
    drawLine(Color.Red, Offset(left, cy), Offset(left + loupe, cy), strokeWidth = thin)
    drawLine(Color.Red, Offset(cx, top), Offset(cx, top + loupe), strokeWidth = thin)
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
