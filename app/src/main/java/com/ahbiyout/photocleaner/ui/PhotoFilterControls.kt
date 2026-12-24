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
import androidx.compose.material.icons.filled.ArrowDropDown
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
internal fun PhotoFilterControls(
    state: PhotoViewModel.UiState,
    ui: PhotoScreenState,
    vm: PhotoViewModel,
    visiblePhotos: List<Photo>,
    visibleGroups: List<Grouping.PhotoGroup<Photo>>
) {
    if (state.mediaFilter == MediaFilter.VIDEOS) {
        val videos = visiblePhotos.filter { it.mediaKind == MediaKind.VIDEO }
        val dupGroups = visibleGroups.count { g -> g.items.any { it.mediaKind == MediaKind.VIDEO } }
        val formatLine = videos.groupBy { videoFormatOf(it) }
            .entries
            .sortedByDescending { it.value.size }
            .joinToString(" · ") { (fmt, list) -> "${fmt.label} ${list.size}" }
        Text(
            text = "동영상 정리 모드 · ${videos.size}개 · ${formatBytes(videos.sumOf { it.size })} · 중복 그룹 ${dupGroups}개" +
                if (formatLine.isNotEmpty()) "\n형식: $formatLine" else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
        )
    }

    if (!state.controlsExpanded) return

    // 접힌 '필터' 버튼에 표시할 활성 고급 필터 개수
    val advancedFilterCount = listOf(
        state.excludeScreenshots,
        state.screenshotsOnly,
        state.blurMode != BlurMode.ALL,
        state.sizeFilter != SizeFilter.ALL,
        !state.showAllPhotos && state.mediaFilter != MediaFilter.ALL,
        state.videoFormatFilter != VideoFormatFilter.ALL
    ).count { it }

    OutlinedTextField(
        value = state.query,
        onValueChange = { vm.setQuery(it) },
        label = { Text("파일명 검색") },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    )

    LazyRow(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item {
            FilterChip(
                selected = !state.showAllPhotos,
                onClick = {
                    ui.showSelectedOnly = false
                    vm.showGroupMode()
                },
                label = { Text("중복·유사 그룹") }
            )
        }
        item {
            FilterChip(
                selected = state.showAllPhotos && state.mediaFilter == MediaFilter.PHOTOS,
                onClick = {
                    ui.showSelectedOnly = false
                    vm.showAllPhotosMode()
                },
                label = { Text("전체 사진") }
            )
        }
        item {
            FilterChip(
                selected = state.showAllPhotos && state.mediaFilter == MediaFilter.ALL,
                onClick = {
                    ui.showSelectedOnly = false
                    vm.showAllMediaMode()
                },
                label = { Text("전체 미디어") }
            )
        }
        if (state.allPhotos.any { it.mediaKind == MediaKind.VIDEO }) {
            item {
                FilterChip(
                    selected = state.showAllPhotos && state.mediaFilter == MediaFilter.VIDEOS,
                    onClick = {
                        ui.showSelectedOnly = false
                        vm.showAllVideosMode()
                    },
                    label = { Text("전체 동영상") }
                )
            }
        }
        if (!state.showAllPhotos) {
            items(GroupFilter.values().toList()) { filter ->
                FilterChip(
                    selected = state.groupFilter == filter,
                    onClick = {
                        ui.showSelectedOnly = false
                        vm.setGroupFilter(filter)
                    },
                    label = { Text(filter.label) }
                )
            }
        }
    }

    LazyRow(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item { Text("기간", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp)) }
        items(DateFilter.values().toList()) { filter ->
            FilterChip(
                selected = state.dateFilter == filter,
                onClick = { vm.setDateFilter(filter) },
                label = { Text(filter.label) }
            )
        }
        item {
            FilterChip(
                selected = ui.showSelectedOnly,
                onClick = { ui.showSelectedOnly = !ui.showSelectedOnly },
                label = { Text("선택한 것만") }
            )
        }
        item {
            FilterChip(
                selected = ui.advancedFiltersExpanded,
                onClick = { ui.advancedFiltersExpanded = !ui.advancedFiltersExpanded },
                label = { Text(if (advancedFilterCount > 0) "필터 ($advancedFilterCount)" else "필터") }
            )
        }
    }

    if (ui.advancedFiltersExpanded) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    FilterChip(
                        selected = state.excludeScreenshots,
                        onClick = { vm.setExcludeScreenshots(!state.excludeScreenshots) },
                        label = { Text("스크린샷 제외") }
                    )
                }
                item {
                    FilterChip(
                        selected = state.screenshotsOnly,
                        onClick = { vm.setScreenshotsOnly(!state.screenshotsOnly) },
                        label = { Text("스크린샷만") }
                    )
                }
                item {
                    FilterDropdown(
                        label = "선명도",
                        current = state.blurMode,
                        options = BlurMode.values().toList(),
                        optionLabel = { it.label },
                        selected = state.blurMode != BlurMode.ALL,
                        onSelect = { vm.setBlurMode(it) }
                    )
                }
                item {
                    FilterDropdown(
                        label = "크기",
                        current = state.sizeFilter,
                        options = SizeFilter.values().toList(),
                        optionLabel = { it.label },
                        selected = state.sizeFilter != SizeFilter.ALL,
                        onSelect = { vm.setSizeFilter(it) }
                    )
                }
                item {
                    FilterDropdown(
                        label = "미디어",
                        current = state.mediaFilter,
                        options = MediaFilter.values().toList(),
                        optionLabel = { it.label },
                        selected = state.mediaFilter != MediaFilter.ALL,
                        onSelect = { vm.setMediaFilter(it) }
                    )
                }
            }

            if (state.allPhotos.any { it.mediaKind == MediaKind.VIDEO }) {
                val videosOnly = state.allPhotos.filter { it.mediaKind == MediaKind.VIDEO }
                val formatCounts = videosOnly
                    .groupingBy { videoFormatOf(it) }
                    .eachCount()
                val formatSizes = videosOnly
                    .groupBy { videoFormatOf(it) }
                    .mapValues { (_, list) -> list.sumOf { it.size } }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item { Text("형식", style = MaterialTheme.typography.labelLarge) }
                    items(VideoFormatFilter.values().toList()) { format ->
                        val count = if (format == VideoFormatFilter.ALL) {
                            formatCounts.values.sum()
                        } else {
                            formatCounts[format] ?: 0
                        }
                        // 현재 선택된 형식은 남은 항목이 없어도 보여야 해제할 수 있습니다.
                        if (format == VideoFormatFilter.ALL || count > 0 || state.videoFormatFilter == format) {
                            val size = if (format == VideoFormatFilter.ALL) {
                                formatSizes.values.sum()
                            } else {
                                formatSizes[format] ?: 0L
                            }
                            FilterChip(
                                selected = state.videoFormatFilter == format,
                                onClick = { vm.setVideoFormatFilter(format) },
                                label = { Text("${format.label} $count · ${formatBytes(size)}") }
                            )
                        }
                    }
                }
            }
        }
    }

    LazyRow(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item {
            FilterDropdown(
                label = "정렬",
                current = state.sort,
                options = SortMode.values().toList(),
                optionLabel = { it.label },
                selected = false,
                onSelect = { vm.setSort(it) }
            )
        }
        item {
            Box {
                Button(onClick = { ui.bucketExpanded = true }) {
                    Text(if (state.bucket == null) "앨범: 전체" else "앨범: ${state.bucket}")
                }
                DropdownMenu(
                    expanded = ui.bucketExpanded,
                    onDismissRequest = { ui.bucketExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("전체") },
                        onClick = { vm.setBucket(null); ui.bucketExpanded = false }
                    )
                    state.buckets.forEach { bucket ->
                        DropdownMenuItem(
                            text = { Text(bucket) },
                            onClick = { vm.setBucket(bucket); ui.bucketExpanded = false }
                        )
                    }
                }
            }
        }
        item {
            TextButton(onClick = { vm.refreshTrash(); ui.showTrash = true }) {
                Text("휴지통 ${state.trashEntries.size}")
            }
        }
        item {
            TextButton(onClick = { vm.refreshWorkspace(); ui.showWorkspace = true }) {
                Text("작업공간 ${state.workspaceEntries.size}")
            }
        }
        item {
            TextButton(onClick = { ui.showReset = true }) {
                Text("초기화")
            }
        }
        item {
            TextButton(onClick = { ui.showPrivacy = true }) {
                Text("안내")
            }
        }
    }
}

/** 현재 값을 라벨에 보여주고, 탭하면 선택지 목록을 여는 드롭다운 칩. */
@Composable
private fun <T> FilterDropdown(
    label: String,
    current: T,
    options: List<T>,
    optionLabel: (T) -> String,
    selected: Boolean,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected,
            onClick = { expanded = true },
            label = { Text("$label: ${optionLabel(current)}") },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    }
                )
            }
        }
    }
}
