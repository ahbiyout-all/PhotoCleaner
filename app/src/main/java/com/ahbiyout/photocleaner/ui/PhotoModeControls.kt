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
import androidx.compose.runtime.collectAsState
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
import coil.compose.AsyncImage
import com.ahbiyout.photocleaner.data.Grouping
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.TrashEntry
import com.ahbiyout.photocleaner.data.WorkspaceEntry
import com.ahbiyout.photocleaner.data.VideoFormatFilter
import com.ahbiyout.photocleaner.data.videoFormatOf
import com.ahbiyout.photocleaner.data.detectVideoFormat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhotoModeControls(
    state: PhotoViewModel.UiState,
    ui: PhotoScreenState,
    vm: PhotoViewModel,
    visiblePhotos: List<Photo>,
    allViewTitle: String,
    onScanClick: () -> Unit
) {
    val context = LocalContext.current
            if (ui.controlsExpanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (state.scanning) {
                                vm.cancelScan()
                            } else {
                                ui.sequenceInfo = null
                                permissionLauncher.launch(permissions)
                            }
                        },
                        enabled = !state.movingToTrash && !state.copyingToWorkspace,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (state.scanning) "스캔 취소" else "스캔 시작", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            // 연속 촬영은 사진만 대상으로 합니다 (동영상은 프레임 해시라 오탐 가능).
                            val found = Grouping.findSequences(
                                visiblePhotos.filter { it.mediaKind == MediaKind.IMAGE },
                                { it.dateTaken },
                                { it.dHash }
                            )
                            if (found.isEmpty()) {
                                Toast.makeText(context, "연속 촬영 묶음을 찾지 못했습니다.", Toast.LENGTH_SHORT).show()
                            } else {
                                ui.sequenceChoices = found
                                ui.checkedSequences = emptySet()
                                ui.showSequences = true
                            }
                        },
                        enabled = !state.scanning && !state.movingToTrash && !state.copyingToWorkspace && visiblePhotos.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("연속 사진 찾기", maxLines = 1)
                    }
                }

                ui.sequenceInfo?.let { info ->
                    Text(
                        text = info,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
            } else {
                // 접힌 상태: 최소 정보만 표시
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        FilterChip(
                            selected = state.mediaFilter == MediaFilter.PHOTOS,
                            onClick = {
                                ui.showSelectedOnly = false
                                vm.showAllPhotosMode()
                            },
                            label = { Text("사진", style = MaterialTheme.typography.bodySmall) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.mediaFilter == MediaFilter.VIDEOS,
                            onClick = { ui.showSelectedOnly = false; vm.enterVideoCleanupMode() },
                            label = { Text("동영상", style = MaterialTheme.typography.bodySmall) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.mediaFilter == MediaFilter.ALL,
                            onClick = {
                                ui.showSelectedOnly = false
                                vm.showAllMediaMode()
                            },
                            label = { Text("전체 미디어", style = MaterialTheme.typography.bodySmall) }
                        )
                    }
                    item {
                        Text(
                            text = if (state.showAllPhotos) "${allViewTitle} ${visiblePhotos.size}개" else "그룹 ${visibleGroups.size}개",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                    if (state.scanning) {
                        item {
                            Text(
                                "분석 중 ${state.progress}/${state.total}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    item {
                        TextButton(onClick = { vm.refreshTrash(); ui.showTrash = true }) {
                            Text("휴지통 ${state.trashEntries.size}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    item {
                        TextButton(onClick = { vm.refreshWorkspace(); ui.showWorkspace = true }) {
                            Text("작업공간 ${state.workspaceEntries.size}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    item {
                        TextButton(onClick = { ui.showReset = true }) {
                            Text("초기화", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    item {
                        TextButton(onClick = { ui.showPrivacy = true }) {
                            Text("안내", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
}
