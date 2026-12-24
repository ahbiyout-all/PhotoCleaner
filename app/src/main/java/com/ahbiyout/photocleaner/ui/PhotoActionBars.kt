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
internal fun PhotoActionBars(
    state: PhotoViewModel.UiState,
    ui: PhotoScreenState,
    vm: PhotoViewModel,
    visiblePhotos: List<Photo>,
    visibleGroups: List<Grouping.PhotoGroup<Photo>>,
    hasActiveFilters: Boolean
) {
            if (visibleGroups.isNotEmpty() || visiblePhotos.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    item {
                        Text(
                            "선택 ${ui.selected.size}장",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp)
                        )
                    }
                    item {
                        TextButton(onClick = {
                            ui.selected = if (state.showAllPhotos) visiblePhotos.toSet()
                            else visibleGroups.flatMap { it.items }.toSet()
                        }) { Text(if (hasActiveFilters) "보이는 항목 전체 선택" else "전체 선택") }
                    }
                    if (state.videoFormatFilter != VideoFormatFilter.ALL) {
                        item {
                            TextButton(onClick = {
                                val pool = if (state.showAllPhotos) visiblePhotos else visibleGroups.flatMap { it.items }
                                ui.selected = ui.selected + pool.filter { it.mediaKind == MediaKind.VIDEO && videoFormatOf(it) == state.videoFormatFilter }.toSet()
                            }) { Text("${state.videoFormatFilter.label}만 선택") }
                        }
                        item {
                            TextButton(onClick = {
                                val pool = if (state.showAllPhotos) visiblePhotos else visibleGroups.flatMap { it.items }
                                val fmtSet = pool.filter { it.mediaKind == MediaKind.VIDEO && videoFormatOf(it) == state.videoFormatFilter }.toSet()
                                ui.selected = ui.selected - fmtSet
                            }) { Text("${state.videoFormatFilter.label} 해제") }
                        }
                    }
                    if (!state.showAllPhotos && visibleGroups.isNotEmpty()) {
                        item {
                            TextButton(onClick = { ui.selected = ui.selected + vm.recommendedToDeleteForVisibleGroups() }) {
                                Text(stringResource(R.string.action_select_recommended))
                            }
                        }
                        item {
                            TextButton(onClick = { ui.reviewGroupIndex = 0; ui.showReview = true }) {
                                Text(stringResource(R.string.action_review_mode))
                            }
                        }
                    }
                    if (state.allPhotos.any { it.mediaKind == MediaKind.VIDEO }) {
                        item {
                            TextButton(onClick = { ui.showSelectedOnly = false; vm.showVideoDuplicatesOnly() }) {
                                Text(stringResource(R.string.action_video_duplicates))
                            }
                        }
                        item {
                            TextButton(onClick = { ui.showSelectedOnly = false; vm.enterVideoCleanupMode() }) {
                                Text(stringResource(R.string.action_video_cleanup_mode))
                            }
                        }
                    }
                    if (ui.selected.isNotEmpty()) {
                        item { TextButton(onClick = { ui.selected = emptySet(); ui.showSelectedOnly = false }) { Text(stringResource(R.string.action_clear_selection)) } }
                        item {
                            FilterChip(
                                selected = ui.showSelectedOnly,
                                onClick = { ui.showSelectedOnly = !ui.showSelectedOnly },
                                label = { Text(stringResource(R.string.filter_selected_only)) }
                            )
                        }
                    }
                    if (state.lastTrashBatchCount > 0) {
                        item {
                            TextButton(onClick = { vm.undoLastTrashMove() }) {
                                Text("되돌리기(${state.lastTrashBatchCount})")
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { vm.refreshWorkspace(); ui.showWorkspace = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("작업공간 열기 (${state.workspaceEntries.size})", maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        when {
                            ui.selected.isNotEmpty() -> vm.copySelectionToWorkspace(ui.selected.toList())
                            state.bucket != null -> vm.copyAlbumToWorkspace()
                            else -> { vm.refreshWorkspace(); ui.showWorkspace = true }
                        }
                    },
                    enabled = !state.copyingToWorkspace && !state.scanning && !state.movingToTrash,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        when {
                            ui.selected.isNotEmpty() -> "선택→작업공간 (${ui.selected.size})"
                            state.bucket != null -> "앨범→작업공간"
                            else -> "작업공간 만들기"
                        },
                        maxLines = 1
                    )
                }
            }

            if (ui.selected.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { vm.makeGif(ui.selected.toList()) },
                        enabled = !state.makingGif && !state.makingVideo && !state.scanning && !state.movingToTrash && !state.copyingToWorkspace,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (state.makingGif) "GIF 만드는 중…" else "GIF 만들기", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { vm.makeMp4(ui.selected.toList()) },
                        enabled = !state.makingVideo && !state.makingGif && !state.scanning && !state.movingToTrash && !state.copyingToWorkspace,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (state.makingVideo) "MP4 만드는 중…" else "MP4 만들기", maxLines = 1)
                    }
                    Button(
                        onClick = { ui.confirmDelete = true },
                        enabled = !state.movingToTrash && !state.scanning && !state.copyingToWorkspace,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("휴지통(${ui.selected.size})", maxLines = 1)
                    }
                }
            }


            if (state.makingGif || state.makingVideo || state.movingToTrash || state.copyingToWorkspace) {
                val doneFrames = when {
                    state.copyingToWorkspace -> state.workspaceProgress
                    state.movingToTrash -> state.trashProgress
                    state.makingVideo -> state.videoProgress
                    else -> state.gifProgress
                }
                val totalFrames = when {
                    state.copyingToWorkspace -> state.workspaceTotal
                    state.movingToTrash -> state.trashTotal
                    state.makingVideo -> state.videoTotal
                    else -> state.gifTotal
                }
                val progressValue = if (totalFrames > 0) {
                    doneFrames.toFloat() / totalFrames
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { progressValue },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Text(
                        when {
                            state.copyingToWorkspace -> "작업공간으로 복사 중… $doneFrames/$totalFrames"
                            state.movingToTrash -> "휴지통으로 이동 중… $doneFrames/$totalFrames"
                            state.makingVideo -> "동영상 만드는 중… $doneFrames/$totalFrames 프레임"
                            else -> "GIF 만드는 중… $doneFrames/$totalFrames 프레임"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.makingGif || state.makingVideo) {
                        TextButton(onClick = { vm.cancelCreation() }) { Text(stringResource(R.string.action_stop)) }
                    } else if (state.copyingToWorkspace) {
                        TextButton(onClick = { vm.cancelWorkspaceCopy() }) { Text(stringResource(R.string.action_stop)) }
                    }
                }
            }
}
