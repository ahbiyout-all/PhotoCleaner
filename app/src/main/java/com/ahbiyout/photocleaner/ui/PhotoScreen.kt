package com.ahbiyout.photocleaner.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.res.stringResource
import coil.compose.AsyncImage
import com.ahbiyout.photocleaner.data.Grouping
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.TrashEntry
import com.ahbiyout.photocleaner.data.WorkspaceEntry
import com.ahbiyout.photocleaner.data.VideoFormatFilter
import com.ahbiyout.photocleaner.data.videoFormatOf
import com.ahbiyout.photocleaner.data.detectVideoFormat
import com.ahbiyout.photocleaner.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoScreen(vm: PhotoViewModel) {
    val context = LocalContext.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    val ui = rememberPhotoScreenState()

    val permissions = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
        else -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val partial = Build.VERSION.SDK_INT >= 34 &&
            result[Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true &&
            result[Manifest.permission.READ_MEDIA_IMAGES] != true &&
            result[Manifest.permission.READ_MEDIA_VIDEO] != true
        val granted = if (Build.VERSION.SDK_INT >= 34) {
            result[Manifest.permission.READ_MEDIA_IMAGES] == true ||
                result[Manifest.permission.READ_MEDIA_VIDEO] == true ||
                result[Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true
        } else {
            result[Manifest.permission.READ_MEDIA_IMAGES] == true ||
                result[Manifest.permission.READ_MEDIA_VIDEO] == true ||
                result[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        }
        vm.setPartialAccess(partial)
        if (granted) {
            vm.scan()
        } else {
            Toast.makeText(context, context.getString(R.string.msg_permission_required), Toast.LENGTH_SHORT).show()
        }
    }

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        vm.onDeleteResult(result.resultCode == Activity.RESULT_OK)
    }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            vm.importFolderToWorkspace(uri)
        }
    }

    LaunchedEffect(Unit) {
        vm.deleteRequest.collect { sender ->
            deleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
        }
    }


    val baseGroups = vm.visibleGroups(state)
    val basePhotos = vm.visiblePhotos(state)
    val visibleGroups = if (ui.showSelectedOnly) {
        baseGroups.mapNotNull { g ->
            val items = g.items.filter { it in ui.selected }
            if (items.isEmpty()) null else g.copy(items = items)
        }
    } else baseGroups
    val visiblePhotos = if (ui.showSelectedOnly) basePhotos.filter { it in ui.selected } else basePhotos
    val hasActiveFilters = state.query.isNotBlank() ||
        state.dateFilter != DateFilter.ALL ||
        state.sizeFilter != SizeFilter.ALL ||
        state.blurMode != BlurMode.ALL ||
        state.excludeScreenshots ||
        state.screenshotsOnly ||
        state.videoFormatFilter != VideoFormatFilter.ALL ||
        state.bucket != null
    val allViewTitle = when (state.mediaFilter) {
        MediaFilter.PHOTOS -> stringResource(R.string.view_all_photos)
        MediaFilter.VIDEOS -> stringResource(R.string.view_all_videos)
        MediaFilter.ALL -> stringResource(R.string.view_all_media)
    }

    LaunchedEffect(state.gifReady) {
        if (state.gifReady > 0) {
            ui.selected = emptySet()
            ui.sequenceInfo = null
        }
    }
    LaunchedEffect(state.videoReady) {
        if (state.videoReady > 0) {
            ui.selected = emptySet()
            ui.sequenceInfo = null
        }
    }
    LaunchedEffect(state.workspaceReady) {
        if (state.workspaceReady > 0) {
            ui.showWorkspace = true
        }
    }
    LaunchedEffect(state.resetSignal) {
        if (state.resetSignal > 0) {
            ui.selected = emptySet()
            ui.showSelectedOnly = false
            ui.advancedFiltersExpanded = false
            ui.sequenceChoices = emptyList()
            ui.showSequences = false
            ui.sequenceInfo = null
            ui.checkedSequences = emptySet()
            ui.editingSequence = null
            ui.includedInEdit = emptySet()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_title)) },
                actions = {
                    TextButton(onClick = {
                        if (state.controlsExpanded) ui.advancedFiltersExpanded = false
                        vm.setControlsExpanded(!state.controlsExpanded)
                    }) {
                        Text(stringResource(if (state.controlsExpanded) R.string.action_collapse_menu else R.string.action_expand_menu))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            PhotoModeControls(state, ui, vm, visiblePhotos, visibleGroups, allViewTitle) {
                if (state.scanning) {
                    vm.cancelScan()
                } else {
                    ui.sequenceInfo = null
                    permissionLauncher.launch(permissions)
                }
            }

            if (state.scanning) {
                val progress = if (state.total > 0) state.progress.toFloat() / state.total else 0f
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                )
                if (state.scanStage.isNotEmpty()) {
                    Text(
                        text = state.scanStage,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            }

            state.message?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            if (state.needsRescan) {
                Row(modifier = Modifier.padding(horizontal = 16.dp)) {
                    OutlinedButton(onClick = { vm.scan() }, enabled = !state.scanning) {
                        Text(stringResource(R.string.action_rescan_now))
                    }
                }
            }
            if (state.partialAccess && !state.scanning) {
                Text(
                    text = stringResource(R.string.msg_partial_access_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
                Row(modifier = Modifier.padding(horizontal = 16.dp)) {
                    OutlinedButton(onClick = { permissionLauncher.launch(permissions) }) {
                        Text(stringResource(R.string.action_change_access))
                    }
                }
            }

            PhotoFilterControls(state, ui, vm, visiblePhotos, visibleGroups)
            PhotoActionBars(state, ui, vm, visiblePhotos, visibleGroups, hasActiveFilters)
            PhotoListContent(state, ui, vm, visibleGroups, visiblePhotos, hasActiveFilters, allViewTitle)
        }
    }

    ui.preview?.let { photo ->
        val previewList = if (state.showAllPhotos) visiblePhotos else visibleGroups.flatMap { it.items }
        val idx = previewList.indexOfFirst { it.id == photo.id }.let { if (it >= 0) it else 0 }
        PhotoPreviewDialog(
            photos = if (previewList.isNotEmpty()) previewList else listOf(photo),
            initialIndex = idx,
            vm = vm,
            onDismiss = { ui.preview = null },
            onDelete = { target ->
                ui.selected = setOf(target)
                ui.preview = null
                ui.confirmDelete = true
            }
        )
    }

    PhotoDialogs(state, ui, vm, visibleGroups)

    if (ui.showWorkspace) {
        WorkspaceDialog(state, ui, vm) { folderPicker.launch(null) }
    }
    TrashDialogs(state, ui, vm)
}
