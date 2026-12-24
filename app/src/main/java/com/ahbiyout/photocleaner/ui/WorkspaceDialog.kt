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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
internal fun WorkspaceDialog(
    state: PhotoViewModel.UiState,
    ui: PhotoScreenState,
    vm: PhotoViewModel,
    onPickFolder: () -> Unit
) {
    val workspaceEntriesRaw = state.workspaceEntries
    val workspaceSorted = when (ui.workspaceSort) {
        "name" -> workspaceEntriesRaw.sortedBy { it.fileName.lowercase() }
        "size" -> workspaceEntriesRaw.sortedByDescending { it.size }
        else -> workspaceEntriesRaw
    }
    val workspaceEntries = if (ui.workspaceFormatFilter == VideoFormatFilter.ALL) {
        workspaceSorted
    } else {
        workspaceSorted.filter {
            it.mediaKind == "VIDEO" && detectVideoFormat(it.mimeType, it.fileName) == ui.workspaceFormatFilter
        }
    }
    // 필터로 일부가 숨겨진 상태에서는 이웃이 보이지 않으므로 재정렬을 막습니다.
    val canReorderWorkspace = ui.workspaceSort == "added" && ui.workspaceFormatFilter == VideoFormatFilter.ALL &&
        !state.copyingToWorkspace && !state.makingGif && !state.makingVideo
    LaunchedEffect(workspaceEntriesRaw) {
        val ids = workspaceEntriesRaw.map { it.id }.toSet()
        ui.workspaceSelected = ui.workspaceSelected.intersect(ids)
        ui.workspacePreview?.let { p -> if (p.id !in ids) ui.workspacePreview = null }
    }
    val selectedWorkspaceEntries = workspaceEntries.filter { it.id in ui.workspaceSelected }
    val targetWorkspaceEntries = if (selectedWorkspaceEntries.isNotEmpty()) selectedWorkspaceEntries else workspaceEntries

    Dialog(
        onDismissRequest = { ui.showWorkspace = false },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.title_workspace), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = { ui.showWorkspace = false }) { Text(stringResource(R.string.action_close)) }
                }
                Text(stringResource(R.string.workspace_hint),
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    item {
                        OutlinedButton(onClick = { vm.copySelectionToWorkspace(ui.selected.toList()) }, enabled = ui.selected.isNotEmpty() && !state.copyingToWorkspace) {
                            Text(stringResource(R.string.workspace_copy_selection, ui.selected.size))
                        }
                    }
                    item {
                        OutlinedButton(onClick = { vm.copyAlbumToWorkspace() }, enabled = state.bucket != null && !state.copyingToWorkspace) {
                            Text(stringResource(R.string.action_copy_current_album))
                        }
                    }
                    item {
                        OutlinedButton(onClick = onPickFolder, enabled = !state.copyingToWorkspace) {
                            Text(stringResource(R.string.action_import_folder))
                        }
                    }
                    item {
                        OutlinedButton(onClick = { vm.clearWorkspace(); ui.workspaceSelected = emptySet() }, enabled = workspaceEntriesRaw.isNotEmpty() && !state.copyingToWorkspace && !state.makingGif && !state.makingVideo) {
                            Text(stringResource(R.string.action_empty))
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    item { FilterChip(selected = ui.workspaceSort == "added", onClick = { ui.workspaceSort = "added" }, label = { Text(stringResource(R.string.sort_added)) }) }
                    item { FilterChip(selected = ui.workspaceSort == "name", onClick = { ui.workspaceSort = "name" }, label = { Text(stringResource(R.string.sort_name)) }) }
                    item { FilterChip(selected = ui.workspaceSort == "size", onClick = { ui.workspaceSort = "size" }, label = { Text(stringResource(R.string.sort_size)) }) }
                    item {
                        val summary = stringResource(R.string.workspace_count_summary, workspaceEntries.size, formatBytes(workspaceEntries.sumOf { it.size }))
                        val selectedSuffix = if (selectedWorkspaceEntries.isNotEmpty()) stringResource(R.string.workspace_selected_suffix, selectedWorkspaceEntries.size) else ""
                        Text(summary + selectedSuffix, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
                    }
                }
                if (workspaceEntriesRaw.any { it.mediaKind == "VIDEO" }) {
                    val wsVideos = workspaceEntriesRaw.filter { it.mediaKind == "VIDEO" }
                    val wsFormatCounts = wsVideos.groupingBy { detectVideoFormat(it.mimeType, it.fileName) }.eachCount()
                    val wsFormatSizes = wsVideos.groupBy { detectVideoFormat(it.mimeType, it.fileName) }
                        .mapValues { (_, list) -> list.sumOf { it.size } }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        item { Text(stringResource(R.string.label_format), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp)) }
                        items(VideoFormatFilter.values().toList()) { format ->
                            val count = if (format == VideoFormatFilter.ALL) wsFormatCounts.values.sum() else wsFormatCounts[format] ?: 0
                            if (format == VideoFormatFilter.ALL || count > 0 || ui.workspaceFormatFilter == format) {
                                val size = if (format == VideoFormatFilter.ALL) wsFormatSizes.values.sum() else wsFormatSizes[format] ?: 0L
                                FilterChip(
                                    selected = ui.workspaceFormatFilter == format,
                                    onClick = { ui.workspaceFormatFilter = format },
                                    label = { Text(stringResource(R.string.video_format_chip, stringResource(format.labelRes), count, formatBytes(size))) }
                                )
                            }
                        }
                        if (ui.workspaceFormatFilter != VideoFormatFilter.ALL) {
                            item {
                                TextButton(
                                    onClick = {
                                        val keep = workspaceEntriesRaw.filter {
                                            it.mediaKind == "VIDEO" && detectVideoFormat(it.mimeType, it.fileName) == ui.workspaceFormatFilter
                                        }.map { it.id }.toSet()
                                        vm.removeWorkspaceEntries(workspaceEntriesRaw.filter { it.id !in keep })
                                        ui.workspaceSelected = emptySet()
                                    },
                                    enabled = !state.copyingToWorkspace && !state.makingGif && !state.makingVideo
                                ) { Text(stringResource(R.string.action_keep_only_format, stringResource(ui.workspaceFormatFilter.labelRes))) }
                            }
                        }
                    }
                }

                if (state.copyingToWorkspace) {
                    val progress = if (state.workspaceTotal > 0) state.workspaceProgress.toFloat() / state.workspaceTotal else 0f
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.progress_copying_short, state.workspaceProgress, state.workspaceTotal), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).padding(top = 4.dp))
                        TextButton(onClick = { vm.cancelWorkspaceCopy() }) { Text(stringResource(R.string.action_cancel_copy)) }
                    }
                }
                state.workspaceMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                }

                if (workspaceEntries.isEmpty()) {
                    Spacer(Modifier.height(20.dp))
                    Text(
                        if (workspaceEntriesRaw.isEmpty()) {
                            stringResource(R.string.workspace_empty_hint)
                        } else {
                            stringResource(R.string.workspace_format_empty_hint)
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { ui.workspaceSelected = workspaceEntries.map { it.id }.toSet() }) { Text(stringResource(if (ui.workspaceFormatFilter != VideoFormatFilter.ALL) R.string.action_select_all_visible else R.string.action_select_all)) }
                        TextButton(onClick = { ui.workspaceSelected = emptySet() }) { Text(stringResource(R.string.action_clear_selection)) }
                        if (selectedWorkspaceEntries.isNotEmpty()) {
                            TextButton(onClick = { vm.removeWorkspaceEntries(selectedWorkspaceEntries); ui.workspaceSelected = emptySet() }, enabled = !state.copyingToWorkspace && !state.makingGif && !state.makingVideo) { Text(stringResource(R.string.action_remove_selected)) }
                            TextButton(onClick = { vm.removeWorkspaceEntries(workspaceEntries.filter { it.id !in ui.workspaceSelected }) }, enabled = !state.copyingToWorkspace && !state.makingGif && !state.makingVideo) { Text(stringResource(R.string.action_keep_only_selected)) }
                        }
                    }

                    LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        itemsIndexed(workspaceEntries, key = { _, entry -> entry.id }) { index, entry ->
                            val checked = entry.id in ui.workspaceSelected
                            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(checked = checked, onCheckedChange = { on -> ui.workspaceSelected = if (on) ui.workspaceSelected + entry.id else ui.workspaceSelected - entry.id })
                                    AsyncImage(
                                        model = File(entry.filePath),
                                        contentDescription = entry.fileName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(72.dp).toggleable(value = checked, onValueChange = { on -> ui.workspaceSelected = if (on) ui.workspaceSelected + entry.id else ui.workspaceSelected - entry.id })
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${index + 1}. ${entry.fileName}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val meta = if (entry.mediaKind == "VIDEO") {
                                            "${stringResource(detectVideoFormat(entry.mimeType, entry.fileName).labelRes)} · ${formatBytes(entry.size)} · ${formatDuration(entry.durationMs)}"
                                        } else {
                                            "${formatBytes(entry.size)} · ${entry.width}x${entry.height}"
                                        }
                                        Text(meta, style = MaterialTheme.typography.bodySmall)
                                        Row {
                                            TextButton(onClick = { ui.workspacePreview = entry }) { Text(stringResource(R.string.action_preview)) }
                                            TextButton(onClick = { vm.removeWorkspaceEntry(entry) }, enabled = !state.copyingToWorkspace && !state.makingGif && !state.makingVideo) { Text(stringResource(R.string.action_remove)) }
                                        }
                                    }
                                    val cdMoveTop = stringResource(R.string.content_desc_move_top)
                                    val cdMoveUp = stringResource(R.string.content_desc_move_up_one)
                                    val cdMoveDown = stringResource(R.string.content_desc_move_down_one)
                                    val cdMoveBottom = stringResource(R.string.content_desc_move_bottom)
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        TextButton(onClick = { vm.moveWorkspaceEntry(entry.id, Int.MIN_VALUE / 2) }, enabled = canReorderWorkspace && index > 0, modifier = Modifier.semantics { contentDescription = cdMoveTop }) { Text("⇈") }
                                        TextButton(onClick = { vm.moveWorkspaceEntry(entry.id, -1) }, enabled = canReorderWorkspace && index > 0, modifier = Modifier.semantics { contentDescription = cdMoveUp }) { Text("↑") }
                                        TextButton(onClick = { vm.moveWorkspaceEntry(entry.id, 1) }, enabled = canReorderWorkspace && index < workspaceEntries.lastIndex, modifier = Modifier.semantics { contentDescription = cdMoveDown }) { Text("↓") }
                                        TextButton(onClick = { vm.moveWorkspaceEntry(entry.id, Int.MAX_VALUE / 2) }, enabled = canReorderWorkspace && index < workspaceEntries.lastIndex, modifier = Modifier.semantics { contentDescription = cdMoveBottom }) { Text("⇊") }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (selectedWorkspaceEntries.isNotEmpty()) stringResource(R.string.workspace_create_from_selected, selectedWorkspaceEntries.size) else if (ui.workspaceFormatFilter != VideoFormatFilter.ALL) stringResource(R.string.workspace_create_from_visible, workspaceEntries.size) else stringResource(R.string.workspace_create_from_all, workspaceEntries.size),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Button(onClick = { vm.makeGif(targetWorkspaceEntries.map { it.toPhoto() }, preserveOrder = true) }, enabled = !state.makingGif && !state.makingVideo && !state.copyingToWorkspace && targetWorkspaceEntries.isNotEmpty(), modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_make_gif)) }
                        Button(onClick = { vm.makeMp4(targetWorkspaceEntries.map { it.toPhoto() }, preserveOrder = true) }, enabled = !state.makingVideo && !state.makingGif && !state.copyingToWorkspace && targetWorkspaceEntries.isNotEmpty(), modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_make_mp4)) }
                        Button(onClick = { vm.saveWorkspaceToOutputFolder(targetWorkspaceEntries) }, enabled = !state.makingVideo && !state.makingGif && !state.copyingToWorkspace && targetWorkspaceEntries.isNotEmpty(), modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_save_to_output)) }
                    }
                    if (state.makingGif || state.makingVideo) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            Text(
                                if (state.makingVideo) stringResource(R.string.progress_making_video_frames, state.videoProgress, state.videoTotal)
                                else stringResource(R.string.progress_making_gif_frames, state.gifProgress, state.gifTotal),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { vm.cancelCreation() }) { Text(stringResource(R.string.action_stop)) }
                        }
                    }
                }
            }
        }
    }

    ui.workspacePreview?.let { entry ->
        val photo = entry.toPhoto()
        PhotoPreviewDialog(
            photos = listOf(photo),
            initialIndex = 0,
            vm = vm,
            onDismiss = { ui.workspacePreview = null },
            onDelete = {
                vm.removeWorkspaceEntry(entry)
                ui.workspacePreview = null
            },
            deleteLabel = stringResource(R.string.action_remove_from_workspace)
        )
    }
}
