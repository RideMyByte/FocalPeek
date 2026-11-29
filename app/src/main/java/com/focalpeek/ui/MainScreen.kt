package com.focalpeek.ui

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.focalpeek.AppScreen
import com.focalpeek.FocalPeekViewModel
import com.focalpeek.camera.CameraPreviewView
import com.focalpeek.camera.PhoneCameraRepository
import com.focalpeek.data.model.CalibrationData
import com.focalpeek.data.model.CalibrationUtil
import com.focalpeek.data.model.PhoneCameraInfo
import com.focalpeek.data.model.ProfileSet
import com.focalpeek.media.ScreenshotSaver
import com.focalpeek.math.CameraPick
import com.focalpeek.math.PhoneCameraSpec
import com.focalpeek.math.SimulationMath
import com.focalpeek.math.TargetView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A simulation setup: body, lens, teleconverter and the zoom slider position. */
data class SimulationSetup(
    val bodyId: String?,
    val lensId: String?,
    val tcId: String?,
    val focalFraction: Float,
)

/** The result of matching a setup against the phone cameras. */
private data class SimResult(
    val simulatedFocalMm: Double?,
    val tcFactor: Double,
    val target: TargetView?,
    val pick: CameraPick?,
    val cameraName: String?,
    val cameraFovDeg: Double?,
    val warning: String?,
)

/**
 * Main screen: full-screen live preview cropped to the selected lens/body/
 * teleconverter combination, with body/lens/converter pickers, a focal length
 * slider, an A/B comparison mode and a shutter that saves an annotated
 * screenshot.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    onNavigate: (AppScreen) -> Unit,
    viewModel: FocalPeekViewModel = viewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val profiles by viewModel.profiles.collectAsState()
    val calibration by viewModel.calibration.collectAsState()
    val cameras = remember { PhoneCameraRepository(context).listCameras() }

    // Current (working) selection.
    var bodyId by rememberSaveable { mutableStateOf<String?>(null) }
    var lensId by rememberSaveable { mutableStateOf<String?>(null) }
    var tcId by rememberSaveable { mutableStateOf<String?>(null) }
    var focalFraction by rememberSaveable { mutableFloatStateOf(1f) }
    LaunchedEffect(profiles) {
        if (bodyId == null) bodyId = profiles.bodies.firstOrNull()?.id
        if (lensId == null) lensId = profiles.lenses.firstOrNull()?.id
        if (tcId == null) {
            tcId = profiles.teleconverters.firstOrNull { it.factor == 1.0 }?.id
                ?: profiles.teleconverters.firstOrNull()?.id
        }
    }

    // A/B comparison: two saved setups, flip between them.
    var compareMode by rememberSaveable { mutableStateOf(false) }
    var activeSlot by rememberSaveable { mutableIntStateOf(0) } // 0 = A, 1 = B
    var savedA by remember { mutableStateOf<SimulationSetup?>(null) }
    var savedB by remember { mutableStateOf<SimulationSetup?>(null) }

    var cameraStatus by remember { mutableStateOf<String?>(null) }
    var previewAspect by remember { mutableFloatStateOf(4f / 3f) }
    var previewView by remember { mutableStateOf<CameraPreviewView?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    var hasCameraPermission by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val requestPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> hasCameraPermission = granted }

    val working = SimulationSetup(bodyId, lensId, tcId, focalFraction)
    val active = when {
        compareMode && activeSlot == 0 && savedA != null -> savedA!!
        compareMode && activeSlot == 1 && savedB != null -> savedB!!
        else -> working
    }

    /** Applies a new selection to the active setup (working, A or B). */
    fun applySelection(new: SimulationSetup) {
        when {
            compareMode && activeSlot == 0 && savedA != null -> savedA = new
            compareMode && activeSlot == 1 && savedB != null -> savedB = new
            else -> {
                bodyId = new.bodyId
                lensId = new.lensId
                tcId = new.tcId
                focalFraction = new.focalFraction
            }
        }
    }

    fun toggleCompareMode() {
        if (compareMode) {
            // Leave compare mode with the active setup as the working selection.
            bodyId = active.bodyId
            lensId = active.lensId
            tcId = active.tcId
            focalFraction = active.focalFraction
            compareMode = false
        } else {
            if (savedA == null) savedA = working
            if (savedB == null) savedB = working
            activeSlot = 0
            compareMode = true
        }
    }

    /** Flips between the A and B setups (also triggered by tapping the preview). */
    fun flipSetup() {
        if (!compareMode) return
        val next = 1 - activeSlot
        if (next == 1 && savedB == null) savedB = active
        if (next == 0 && savedA == null) savedA = active
        activeSlot = next
    }

    val result = remember(active, profiles, calibration, cameras) {
        computeSimulation(profiles, active, cameras, calibration)
    }

    val body = profiles.bodies.firstOrNull { it.id == active.bodyId }
    val lens = profiles.lenses.firstOrNull { it.id == active.lensId }
    val tc = profiles.teleconverters.firstOrNull { it.id == active.tcId }
    val focalMm = if (lens != null) {
        if (lens.isZoom) lens.minFocalMm + (lens.maxFocalMm - lens.minFocalMm) * active.focalFraction.coerceIn(0f, 1f)
        else lens.minFocalMm
    } else null

    fun overlayLines(): List<String> = buildList {
        result.simulatedFocalMm?.let { focal ->
            add("%.0f mm%s".format(focal, if (result.tcFactor > 1.0) " (×%.1f TC)".format(result.tcFactor) else ""))
        }
        result.target?.let { t -> add("≈ %.0f mm equiv. (35 mm)".format(t.equivalentFocalMm)) }
        result.target?.let { t -> add("H %.1f° · V %.1f°".format(t.horizontalFovDeg, t.verticalFovDeg)) }
        add(
            "%s · %.1f× digital crop".format(result.cameraName ?: "no camera", result.pick?.digitalZoom ?: 1.0),
        )
        if (body != null && lens != null) add("%s · %s".format(body.name, lens.name))
    }

    fun captureScreenshot() {
        val view = previewView
        val bitmap = view?.captureBitmap()
        if (view == null || bitmap == null) {
            scope.launch { snackbarHostState.showSnackbar("Preview is not ready yet") }
            return
        }
        val lines = overlayLines()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val name = "FocalPeek_%s_%s.jpg".format(
            result.simulatedFocalMm?.let { "%.0fmm".format(it) } ?: "preview",
            stamp,
        )
        scope.launch {
            val uri = withContext(Dispatchers.IO) { ScreenshotSaver.save(context, bitmap, lines, name) }
            snackbarHostState.showSnackbar(if (uri != null) "Screenshot saved to Pictures/FocalPeek" else "Could not save screenshot")
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(top = 8.dp, bottom = 10.dp),
                ) {
                    // --- pickers ------------------------------------------------
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PickerButton(
                            label = "Body",
                            value = body?.name ?: "select",
                            options = profiles.bodies.map { p -> p.id to p.name },
                            onSelected = { id -> applySelection(active.copy(bodyId = id)) },
                        )
                        PickerButton(
                            label = "Lens",
                            value = lens?.name ?: "select",
                            options = profiles.lenses.map { p -> p.id to p.name },
                            onSelected = { id -> applySelection(active.copy(lensId = id)) },
                        )
                        PickerButton(
                            label = "Converter",
                            value = tc?.name ?: "select",
                            options = profiles.teleconverters.map { p -> p.id to p.name },
                            onSelected = { id -> applySelection(active.copy(tcId = id)) },
                        )
                    }
                    Spacer(Modifier.height(6.dp))

                    // --- focal slider + actions ---------------------------------
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            if (lens != null && lens.isZoom) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Focal",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "%.0f mm".format(focalMm ?: 0.0),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                                Slider(
                                    value = active.focalFraction,
                                    onValueChange = { fraction ->
                                        applySelection(active.copy(focalFraction = fraction))
                                    },
                                )
                            } else {
                                Text(
                                    lens?.let { "%.0f mm (fixed)".format(it.minFocalMm) }
                                        ?: "No lens selected",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(24.dp))
                            }
                        }

                        OutlinedButton(
                            onClick = { toggleCompareMode() },
                            colors = if (compareMode) {
                                androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                androidx.compose.material3.ButtonDefaults.outlinedButtonColors()
                            },
                        ) {
                            Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("A/B")
                        }

                        Button(
                            onClick = { captureScreenshot() },
                            shape = CircleShape,
                            modifier = Modifier.size(48.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) {
                            Icon(
                                Icons.Filled.PhotoCamera,
                                contentDescription = "Save screenshot",
                                modifier = Modifier.size(22.dp),
                            )
                        }

                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Menu")
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("Profiles") },
                                    onClick = { menuOpen = false; onNavigate(AppScreen.PROFILES) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Calibration") },
                                    onClick = { menuOpen = false; onNavigate(AppScreen.CALIBRATION) },
                                )
                                DropdownMenuItem(
                                    text = { Text("Phone cameras (debug)") },
                                    onClick = { menuOpen = false; onNavigate(AppScreen.CAMERAS) },
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .clickable { flipSetup() },
        ) {
            if (!hasCameraPermission) {
                Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "FocalPeek needs camera access",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { requestPermission.launch(Manifest.permission.CAMERA) }) {
                            Text("Grant camera access")
                        }
                    }
                }
            } else {
                val cameraId = result.pick?.cameraId
                if (cameraId != null) {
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
                        update = { view ->
                            val pick = result.pick
                            if (pick != null) view.startCamera(pick.cameraId, pick.digitalZoom)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(previewAspect)
                            .align(Alignment.Center),
                    )
                } else {
                    Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                        Text(
                            result.warning ?: "No simulation available",
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }

                // 3:2 framing lines (full-frame body frame) + rule of thirds.
                if (cameraId != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(previewAspect)
                            .align(Alignment.Center)
                            .drawWithContent {
                                drawContent()
                                drawFramingLines()
                            },
                    )
                }

                // Info overlay.
                if (cameraId != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp),
                    ) {
                        InfoOverlay(result = result)
                    }
                }

                cameraStatus?.let { message ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(previewAspect)
                            .align(Alignment.Center)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(message, color = Color.White, textAlign = TextAlign.Center)
                    }
                }

                // A/B slot chips (compare mode): tap a chip or the preview to flip.
                if (compareMode && cameraId != null) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AbSlotChip(
                            slot = "A",
                            label = setupLabel(profiles, savedA),
                            active = activeSlot == 0,
                            onClick = { flipSetup() },
                        )
                        AbSlotChip(
                            slot = "B",
                            label = setupLabel(profiles, savedB),
                            active = activeSlot == 1,
                            onClick = { flipSetup() },
                        )
                    }
                }
            }
        }
    }
}

/** Human-readable focal label for an A/B slot, e.g. "400 mm x1.4". */
private fun setupLabel(profiles: ProfileSet, setup: SimulationSetup?): String {
    val lens = setup?.let { s -> profiles.lenses.firstOrNull { it.id == s.lensId } } ?: return ""
    val focal = if (lens.isZoom) {
        lens.minFocalMm + (lens.maxFocalMm - lens.minFocalMm) * setup!!.focalFraction.coerceIn(0f, 1f)
    } else {
        lens.minFocalMm
    }
    val tc = setup?.let { s -> profiles.teleconverters.firstOrNull { it.id == s.tcId } }
    return if (tc != null && tc.factor > 1.0) {
        "%.0f mm x%.1f".format(focal, tc.factor)
    } else {
        "%.0f mm".format(focal)
    }
}

/** A chip for one A/B comparison slot. */
@Composable
private fun AbSlotChip(
    slot: String,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = if (active) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.5f),
        contentColor = Color.White,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                slot,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
            if (label.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(label, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Computes the simulation for [setup] against the physical phone cameras. */
private fun computeSimulation(
    profiles: ProfileSet,
    setup: SimulationSetup,
    cameras: List<PhoneCameraInfo>,
    calibration: Map<String, CalibrationData>,
): SimResult {
    val body = profiles.bodies.firstOrNull { it.id == setup.bodyId }
    val lens = profiles.lenses.firstOrNull { it.id == setup.lensId }
    val tc = profiles.teleconverters.firstOrNull { it.id == setup.tcId }

    if (body == null || lens == null) {
        return SimResult(null, 1.0, null, null, null, null, "Select a camera body and a lens.")
    }
    val factor = tc?.factor ?: 1.0
    val focal = if (lens.isZoom) {
        lens.minFocalMm + (lens.maxFocalMm - lens.minFocalMm) * setup.focalFraction.coerceIn(0f, 1f)
    } else {
        lens.minFocalMm
    }
    val target = SimulationMath.targetView(focal, factor, body.sensorWidthMm, body.sensorHeightMm)

    // Only back-facing cameras are candidates: the simulation frames a scene
    // in front of the user, and the front (selfie) camera must never be picked
    // – not even when its FOV happens to match the target better.
    val candidates = cameras
        .filter { it.facing == PhoneCameraInfo.FACING_BACK }
        .ifEmpty { cameras }
    val specs = candidates.mapNotNull { cam ->
        val fov = CalibrationUtil.calibratedFov(
            cam.horizontalFovDeg,
            cam.verticalFovDeg,
            cam.diagonalFovDeg,
            calibration[cam.id],
        )
        if (fov.known) {
            PhoneCameraSpec(cam.id, fov.horizontalDeg, cam.maxDigitalZoom.toDouble())
        } else {
            null
        }
    }
    Log.d(
        TAG,
        "Target: H-FOV ${target.horizontalFovDeg} deg, equiv ${target.equivalentFocalMm} mm " +
            "(lens ${focal} mm x TC ${factor} on ${body.name})"
    )
    val pick = SimulationMath.selectPhoneCamera(specs, target)
    if (pick == null) {
        return SimResult(
            focal * factor,
            factor,
            target,
            null,
            null,
            null,
            "No phone camera with a known field of view is available.",
        )
    }
    Log.d(
        TAG,
        "Pick: camera ${pick.cameraId}, digital zoom ${pick.digitalZoom}, " +
            "clamped=${pick.zoomClamped}, tooWide=${pick.targetTooWide}"
    )
    val camera = cameras.firstOrNull { it.id == pick.cameraId }
    val warning = when {
        pick.targetTooWide -> "Target is wider than the widest phone camera – showing the widest view instead."
        pick.zoomClamped -> "Digital zoom clamped to this camera's maximum – view is narrower than the target."
        else -> null
    }
    return SimResult(
        simulatedFocalMm = focal * factor,
        tcFactor = factor,
        target = target,
        pick = pick,
        cameraName = camera?.let { shortCameraLabel(it) } ?: pick.cameraId,
        cameraFovDeg = specs.firstOrNull { it.id == pick.cameraId }?.horizontalFovDeg,
        warning = warning,
    )
}

/**
 * Draws the 3:2 (full-frame body) framing rectangle, centered in the
 * preview, with rule-of-thirds lines inside.
 *
 * The digital zoom matches the sensor's long side to the 36 mm side of the
 * reference frame, so the frame's long side spans the preview's long side
 * (vertical in the portrait UI) and the short side is cropped to 2/3 of it.
 */
private fun DrawScope.drawFramingLines() {
    val stroke = 2.dp.toPx()
    val w = size.width
    val h = size.height
    val frame = if (h >= w) {
        val frameWidth = h * 2f / 3f
        val left = (w - frameWidth) / 2f
        Rect(left, 0f, left + frameWidth, h)
    } else {
        val frameHeight = w * 2f / 3f
        val top = (h - frameHeight) / 2f
        Rect(0f, top, w, top + frameHeight)
    }

    val border = Color.White.copy(alpha = 0.9f)
    val third = Color.White.copy(alpha = 0.35f)

    // 3:2 frame border.
    drawLine(border, Offset(frame.left, frame.top), Offset(frame.right, frame.top), stroke)
    drawLine(border, Offset(frame.left, frame.bottom), Offset(frame.right, frame.bottom), stroke)
    drawLine(border, Offset(frame.left, frame.top), Offset(frame.left, frame.bottom), stroke)
    drawLine(border, Offset(frame.right, frame.top), Offset(frame.right, frame.bottom), stroke)

    // Rule of thirds inside the frame.
    val x1 = frame.left + frame.width / 3f
    val x2 = frame.left + 2f * frame.width / 3f
    val y1 = frame.top + frame.height / 3f
    val y2 = frame.top + 2f * frame.height / 3f
    listOf(x1, x2).forEach { x ->
        drawLine(third, Offset(x, frame.top), Offset(x, frame.bottom), stroke * 0.7f)
    }
    listOf(y1, y2).forEach { y ->
        drawLine(third, Offset(frame.left, y), Offset(frame.right, y), stroke * 0.7f)
    }
}

/** Small dark card with the current simulation values. */
@Composable
private fun InfoOverlay(result: SimResult) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            color = Color.Black.copy(alpha = 0.55f),
            shape = MaterialTheme.shapes.small,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                result.simulatedFocalMm?.let { focal ->
                    Text(
                        "%.0f mm%s".format(
                            focal,
                            if (result.tcFactor > 1.0) " (×%.1f)".format(result.tcFactor) else "",
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                result.target?.let { t ->
                    Text(
                        "≈ %.0f mm equiv. · H %.1f° · V %.1f°".format(
                            t.equivalentFocalMm,
                            t.horizontalFovDeg,
                            t.verticalFovDeg,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                    )
                }
                Text(
                    "%s · %.1f× crop".format(result.cameraName ?: "no camera", result.pick?.digitalZoom ?: 1.0),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.85f),
                )
            }
        }
        if (result.warning != null) {
            Surface(
                color = Color(0xFFB45309),
                shape = MaterialTheme.shapes.small,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        result.warning!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

/** A labeled dropdown picker (Material 3 dropdown menu). */
@Composable
private fun PickerButton(
    label: String,
    value: String,
    options: List<Pair<String, String>>,
    onSelected: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Column(horizontalAlignment = Alignment.Start) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    value,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.Filled.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, display) ->
                DropdownMenuItem(
                    text = { Text(display) },
                    onClick = {
                        onSelected(id)
                        expanded = false
                    },
                )
            }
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

private const val TAG = "FocalPeek"
