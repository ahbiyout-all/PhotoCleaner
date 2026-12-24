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

@Composable
internal fun TrashDialogs(
    state: PhotoViewModel.UiState,
    ui: PhotoScreenState,
    vm: PhotoViewModel
) {
    if (ui.showTrash) {
        AlertDialog(
            onDismissRequest = { ui.showTrash = false },
            title = { Text(stringResource(R.string.title_trash)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.trash_summary,
                            state.trashRetentionDays,
                            state.trashEntries.size,
                            formatBytes(state.trashEntries.sumOf { it.size })
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    if (state.trashEntries.isEmpty()) {
                        Text(stringResource(R.string.trash_empty))
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                            items(state.trashEntries, key = { it.id }) { entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AsyncImage(
                                        model = File(entry.filePath),
                                        contentDescription = entry.fileName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(56.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            entry.fileName,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            if (entry.mediaKind == "VIDEO") {
                                                stringResource(
                                                    R.string.trash_video_meta,
                                                    stringResource(detectVideoFormat(entry.mimeType, entry.fileName).labelRes),
                                                    formatBytes(entry.size),
                                                    formatDuration(entry.durationMs),
                                                    daysLeft(entry)
                                                )
                                            } else {
                                                stringResource(R.string.trash_image_meta, formatBytes(entry.size), daysLeft(entry))
                                            },
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    TextButton(onClick = { vm.restoreTrash(entry) }) { Text(stringResource(R.string.action_restore)) }
                                    TextButton(onClick = { vm.deleteTrashPermanently(entry) }) {
                                        Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                    TextButton(onClick = {
                        ui.showTrash = false
                        ui.showLog = true
                    }) {
                        Text(stringResource(R.string.action_view_delete_log_count, state.deleteLog.size))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { vm.emptyTrash() },
                    enabled = state.trashEntries.isNotEmpty()
                ) {
                    Text(stringResource(R.string.action_empty_trash), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { ui.showTrash = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }

    if (ui.showLog) {
        AlertDialog(
            onDismissRequest = { ui.showLog = false },
            title = { Text(stringResource(R.string.title_delete_log)) },
            text = {
                LazyColumn {
                    items(state.deleteLog) { record ->
                        Text(
                            text = stringResource(
                                R.string.delete_log_entry,
                                formatTime(record.time),
                                record.name,
                                formatBytes(record.size),
                                stringResource(if (record.success) R.string.delete_log_success else R.string.delete_log_failure)
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.clearLog() }) { Text(stringResource(R.string.action_clear_delete_log_dialog)) }
            },
            dismissButton = {
                TextButton(onClick = { ui.showLog = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }
}
