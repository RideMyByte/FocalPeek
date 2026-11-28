package com.focalpeek.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.focalpeek.FocalPeekViewModel
import com.focalpeek.data.model.CameraBodyProfile
import com.focalpeek.data.model.LensProfile
import com.focalpeek.data.model.ProfileSet
import com.focalpeek.data.model.TeleconverterProfile
import kotlinx.coroutines.launch
import java.util.UUID

/** A profile edit dialog is either "new" or "edit existing". */
private sealed class EditPanel<T> {
    class New<T> : EditPanel<T>()
    data class Edit<T>(val value: T) : EditPanel<T>()
}

/**
 * Manage camera body, lens and teleconverter profiles; supports import/export as JSON.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilesScreen(
    onBack: () -> Unit,
    viewModel: FocalPeekViewModel = viewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val profiles by viewModel.profiles.collectAsState()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var bodyPanel by remember { mutableStateOf<EditPanel<CameraBodyProfile>?>(null) }
    var lensPanel by remember { mutableStateOf<EditPanel<LensProfile>?>(null) }
    var tcPanel by remember { mutableStateOf<EditPanel<TeleconverterProfile>?>(null) }
    var deleteTarget by remember { mutableStateOf<Pair<String, String>?>(null) } // id to kind
    var confirmReset by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val ok = runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(profiles.toJsonString().toByteArray(Charsets.UTF_8))
                    }
                }.isSuccess
                snackbarHostState.showSnackbar(if (ok) "Profiles exported" else "Export failed")
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val text = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                }.getOrNull()
                val ok = text != null && viewModel.importProfiles(text)
                snackbarHostState.showSnackbar(if (ok) "Profiles imported" else "Invalid profile file")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Profiles") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { importLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) {
                        Icon(Icons.Filled.Upload, contentDescription = "Import")
                    }
                    IconButton(onClick = { exportLauncher.launch("focalpeek-profiles.json") }) {
                        Icon(Icons.Filled.Download, contentDescription = "Export")
                    }
                    IconButton(onClick = { confirmReset = true }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Reset to presets")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                text = { Text("Add") },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                onClick = {
                    when (tab) {
                        0 -> bodyPanel = EditPanel.New()
                        1 -> lensPanel = EditPanel.New()
                        else -> tcPanel = EditPanel.New()
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Bodies") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Lenses") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Converters") })
            }

            when (tab) {
                0 -> ProfileList(
                    items = profiles.bodies.map { Triple(it.id, it.name, bodySubtitle(it)) },
                    onEdit = { id ->
                        val body = profiles.bodies.firstOrNull { b -> b.id == id }
                        if (body != null) bodyPanel = EditPanel.Edit(body)
                    },
                    onDelete = { deleteTarget = it to "body" },
                )
                1 -> ProfileList(
                    items = profiles.lenses.map { Triple(it.id, it.name, lensSubtitle(it)) },
                    onEdit = { id ->
                        val lens = profiles.lenses.firstOrNull { l -> l.id == id }
                        if (lens != null) lensPanel = EditPanel.Edit(lens)
                    },
                    onDelete = { deleteTarget = it to "lens" },
                )
                else -> ProfileList(
                    items = profiles.teleconverters.map { Triple(it.id, it.name, "%.1fx".format(it.factor)) },
                    onEdit = { id ->
                        val tc = profiles.teleconverters.firstOrNull { t -> t.id == id }
                        if (tc != null) tcPanel = EditPanel.Edit(tc)
                    },
                    onDelete = { deleteTarget = it to "tc" },
                )
            }
        }
    }

    // --- dialogs ---------------------------------------------------------

    bodyPanel?.let { panel ->
        BodyEditDialog(
            initial = (panel as? EditPanel.Edit<CameraBodyProfile>)?.value,
            onDismiss = { bodyPanel = null },
            onSave = { saved ->
                val current = profiles
                val bodies = if (current.bodies.any { it.id == saved.id }) {
                    current.bodies.map { if (it.id == saved.id) saved else it }
                } else {
                    current.bodies + saved
                }
                viewModel.saveProfiles(current.copy(bodies = bodies))
                bodyPanel = null
            },
        )
    }

    lensPanel?.let { panel ->
        LensEditDialog(
            initial = (panel as? EditPanel.Edit<LensProfile>)?.value,
            onDismiss = { lensPanel = null },
            onSave = { saved ->
                val current = profiles
                val lenses = if (current.lenses.any { it.id == saved.id }) {
                    current.lenses.map { if (it.id == saved.id) saved else it }
                } else {
                    current.lenses + saved
                }
                viewModel.saveProfiles(current.copy(lenses = lenses))
                lensPanel = null
            },
        )
    }

    tcPanel?.let { panel ->
        TcEditDialog(
            initial = (panel as? EditPanel.Edit<TeleconverterProfile>)?.value,
            onDismiss = { tcPanel = null },
            onSave = { saved ->
                val current = profiles
                val tcs = if (current.teleconverters.any { it.id == saved.id }) {
                    current.teleconverters.map { if (it.id == saved.id) saved else it }
                } else {
                    current.teleconverters + saved
                }
                viewModel.saveProfiles(current.copy(teleconverters = tcs))
                tcPanel = null
            },
        )
    }

    deleteTarget?.let { (id, kind) ->
        val name = deleteDisplayName(profiles, id, kind)
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete profile") },
            text = { Text("Delete \"$name\"? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    val current = profiles
                    when (kind) {
                        "body" -> viewModel.saveProfiles(current.copy(bodies = current.bodies.filter { it.id != id }))
                        "lens" -> viewModel.saveProfiles(current.copy(lenses = current.lenses.filter { it.id != id }))
                        else -> viewModel.saveProfiles(current.copy(teleconverters = current.teleconverters.filter { it.id != id }))
                    }
                    deleteTarget = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset profiles") },
            text = { Text("Replace all bodies, lenses and teleconverters with the built-in presets?") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.resetToPresets()
                    confirmReset = false
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

private fun bodySubtitle(body: CameraBodyProfile): String =
    "%.1f x %.1f mm (crop %.2fx)".format(body.sensorWidthMm, body.sensorHeightMm, body.cropFactor)

private fun lensSubtitle(lens: LensProfile): String =
    if (lens.isZoom) "%.0f\u2013%.0f mm".format(lens.minFocalMm, lens.maxFocalMm)
    else "%.0f mm".format(lens.minFocalMm)

private fun deleteDisplayName(profiles: ProfileSet, id: String, kind: String): String = when (kind) {
    "body" -> profiles.bodies.firstOrNull { it.id == id }?.name ?: ""
    "lens" -> profiles.lenses.firstOrNull { it.id == id }?.name ?: ""
    else -> profiles.teleconverters.firstOrNull { it.id == id }?.name ?: ""
}

@Composable
private fun ProfileList(
    items: List<Triple<String, String, String>>,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(items, key = { it.first }) { (id, name, subtitle) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Card(modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(14.dp)) {
                        Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = { onEdit(id) }) {
                    Icon(Icons.Filled.Edit, contentDescription = "Edit $name")
                }
                IconButton(onClick = { onDelete(id) }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete $name")
                }
            }
        }
    }
}

@Composable
private fun BodyEditDialog(
    initial: CameraBodyProfile?,
    onDismiss: () -> Unit,
    onSave: (CameraBodyProfile) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var width by remember { mutableStateOf(initial?.sensorWidthMm?.toString() ?: "") }
    var height by remember { mutableStateOf(initial?.sensorHeightMm?.toString() ?: "") }
    val w = width.toDoubleOrNull()
    val h = height.toDoubleOrNull()
    val valid = name.isNotBlank() && (w ?: 0.0) > 0 && (h ?: 0.0) > 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New camera body" else "Edit camera body") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = width,
                    onValueChange = { width = it },
                    label = { Text("Sensor width (mm)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = height,
                    onValueChange = { height = it },
                    label = { Text("Sensor height (mm)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onSave(CameraBodyProfile(initial?.id ?: UUID.randomUUID().toString(), name.trim(), w!!, h!!)) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun LensEditDialog(
    initial: LensProfile?,
    onDismiss: () -> Unit,
    onSave: (LensProfile) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var minFocal by remember { mutableStateOf(initial?.minFocalMm?.toString() ?: "") }
    var maxFocal by remember { mutableStateOf(initial?.maxFocalMm?.toString() ?: "") }
    val min = minFocal.toDoubleOrNull()
    val max = maxFocal.toDoubleOrNull()
    val valid = name.isNotBlank() && (min ?: 0.0) > 0 && (max ?: 0.0) >= (min ?: 0.0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New lens" else "Edit lens") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = minFocal,
                    onValueChange = { minFocal = it },
                    label = { Text("Min focal length (mm)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = maxFocal,
                    onValueChange = { maxFocal = it },
                    label = { Text("Max focal length (mm)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Text(
                    text = "Equal min and max creates a prime (fixed) lens.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onSave(LensProfile(initial?.id ?: UUID.randomUUID().toString(), name.trim(), min!!, max!!)) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun TcEditDialog(
    initial: TeleconverterProfile?,
    onDismiss: () -> Unit,
    onSave: (TeleconverterProfile) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var factor by remember { mutableStateOf(initial?.factor?.toString() ?: "1.0") }
    val f = factor.toDoubleOrNull()
    val valid = name.isNotBlank() && (f ?: 0.0) > 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New teleconverter" else "Edit teleconverter") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = factor,
                    onValueChange = { factor = it },
                    label = { Text("Factor (e.g. 1.4)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onSave(TeleconverterProfile(initial?.id ?: UUID.randomUUID().toString(), name.trim(), f!!)) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
