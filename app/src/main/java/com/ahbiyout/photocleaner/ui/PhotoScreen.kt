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
fun PhotoScreen(vm: PhotoViewModel) {
    val context = LocalContext.current
    val state by vm.uiState.collectAsState()

    // ACCESS_MEDIA_LOCATION은 사진 GPS EXIF용(Android 10+). 거부해도 스캔은 가능하므로
    // 아래 granted 판정에서는 미디어 읽기 권한만 확인합니다.
    val permissions = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            Manifest.permission.ACCESS_MEDIA_LOCATION
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.ACCESS_MEDIA_LOCATION
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> arrayOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.ACCESS_MEDIA_LOCATION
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
            // ACCESS_MEDIA_LOCATION만 허용되고 미디어 읽기가 거부된 경우 스캔하지 않습니다.
            result[Manifest.permission.READ_MEDIA_IMAGES] == true ||
                result[Manifest.permission.READ_MEDIA_VIDEO] == true ||
                result[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        }
        vm.setPartialAccess(partial)
        if (granted) {
            vm.scan()
        } else {
            Toast.makeText(context, "사진/동영상 접근 권한이 필요합니다.", Toast.LENGTH_SHORT).show()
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

    var selected by remember { mutableStateOf(setOf<Photo>()) }
    var preview by remember { mutableStateOf<Photo?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    var showTrash by remember { mutableStateOf(false) }
    var showWorkspace by remember { mutableStateOf(false) }
    var showReset by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    var showReview by remember { mutableStateOf(false) }
    var reviewGroupIndex by remember { mutableStateOf(0) }
    var bucketExpanded by remember { mutableStateOf(false) }
    var sequenceChoices by remember { mutableStateOf<List<List<Photo>>>(emptyList()) }
    var showSequences by remember { mutableStateOf(false) }
    var sequenceInfo by remember { mutableStateOf<String?>(null) }
    var checkedSequences by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var editingSequence by remember { mutableStateOf<List<Photo>?>(null) }
    var includedInEdit by remember { mutableStateOf<Set<Photo>>(emptySet()) }
    var controlsExpanded by remember { mutableStateOf(true) }
    var showSelectedOnly by remember { mutableStateOf(false) }
    val baseGroups = vm.visibleGroups(state)
    val basePhotos = vm.visiblePhotos(state)
    val visibleGroups = if (showSelectedOnly) {
        baseGroups.mapNotNull { g ->
            val items = g.items.filter { it in selected }
            if (items.isEmpty()) null else g.copy(items = items)
        }
    } else baseGroups
    val visiblePhotos = if (showSelectedOnly) basePhotos.filter { it in selected } else basePhotos
    val hasActiveFilters = state.query.isNotBlank() ||
        state.dateFilter != DateFilter.ALL ||
        state.sizeFilter != SizeFilter.ALL ||
        state.blurMode != BlurMode.ALL ||
        state.excludeScreenshots ||
        state.screenshotsOnly ||
        state.videoFormatFilter != VideoFormatFilter.ALL ||
        state.bucket != null
    val allViewTitle = when (state.mediaFilter) {
        MediaFilter.PHOTOS -> "전체 사진"
        MediaFilter.VIDEOS -> "전체 동영상"
        MediaFilter.ALL -> "전체 미디어"
    }
    LaunchedEffect(state.gifReady) {
        if (state.gifReady > 0) {
            selected = emptySet()
            sequenceInfo = null
        }
    }
    LaunchedEffect(state.videoReady) {
        if (state.videoReady > 0) {
            selected = emptySet()
            sequenceInfo = null
        }
    }
    LaunchedEffect(state.workspaceReady) {
        if (state.workspaceReady > 0) {
            showWorkspace = true
        }
    }

    LaunchedEffect(state.resetSignal) {
        if (state.resetSignal > 0) {
            selected = emptySet()
            showSelectedOnly = false
            sequenceChoices = emptyList()
            showSequences = false
            sequenceInfo = null
            checkedSequences = emptySet()
            editingSequence = null
            includedInEdit = emptySet()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("사진 정리 · 중복/EXIF") },
                actions = {
                    TextButton(onClick = { controlsExpanded = !controlsExpanded }) {
                        Text(if (controlsExpanded) "메뉴 접기" else "메뉴 펼치기")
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
            if (controlsExpanded) {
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
                                sequenceInfo = null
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
                                sequenceChoices = found
                                checkedSequences = emptySet()
                                showSequences = true
                            }
                        },
                        enabled = !state.scanning && !state.movingToTrash && !state.copyingToWorkspace && visiblePhotos.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("연속 사진 찾기", maxLines = 1)
                    }
                }

                sequenceInfo?.let { info ->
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
                                showSelectedOnly = false
                                vm.showAllPhotosMode()
                            },
                            label = { Text("사진", style = MaterialTheme.typography.bodySmall) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.mediaFilter == MediaFilter.VIDEOS,
                            onClick = { showSelectedOnly = false; vm.enterVideoCleanupMode() },
                            label = { Text("동영상", style = MaterialTheme.typography.bodySmall) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.mediaFilter == MediaFilter.ALL,
                            onClick = {
                                showSelectedOnly = false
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
                        TextButton(onClick = { vm.refreshTrash(); showTrash = true }) {
                            Text("휴지통 ${state.trashEntries.size}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    item {
                        TextButton(onClick = { vm.refreshWorkspace(); showWorkspace = true }) {
                            Text("작업공간 ${state.workspaceEntries.size}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    item {
                        TextButton(onClick = { showReset = true }) {
                            Text("초기화", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    item {
                        TextButton(onClick = { showPrivacy = true }) {
                            Text("안내", style = MaterialTheme.typography.bodySmall)
                        }
                    }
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
                        Text("지금 다시 스캔")
                    }
                }
            }
            if (state.partialAccess && !state.scanning) {
                Text(
                    text = "Android 부분 접근 상태입니다. 전체 사진/동영상을 보려면 시스템 권한에서 ‘전체 허용’을 선택하세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
                Row(modifier = Modifier.padding(horizontal = 16.dp)) {
                    OutlinedButton(onClick = { permissionLauncher.launch(permissions) }) {
                        Text("접근 범위 변경/추가 선택")
                    }
                }
            }

            if (state.mediaFilter == MediaFilter.VIDEOS) {
                val videos = visiblePhotos.filter { it.mediaKind == MediaKind.VIDEO }
                val dupGroups = visibleGroups.count { g -> g.items.any { it.mediaKind == MediaKind.VIDEO } }
                val formatLine = videos.groupBy { videoFormatOf(it) }
                    .entries
                    .sortedByDescending { it.value.size }
                    .joinToString(" · ") { (fmt, list) -> "${fmt.label} ${list.size}" }
                Text(
                    text = "동영상 정리 모드 · ${videos.size}개 · ${formatSize(videos.sumOf { it.size })} · 중복 그룹 ${dupGroups}개" +
                        if (formatLine.isNotEmpty()) "\n형식: $formatLine" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }

            if (controlsExpanded) {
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
                                showSelectedOnly = false
                                vm.showGroupMode()
                            },
                            label = { Text("중복·유사 그룹") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.showAllPhotos && state.mediaFilter == MediaFilter.PHOTOS,
                            onClick = {
                                showSelectedOnly = false
                                vm.showAllPhotosMode()
                            },
                            label = { Text("전체 사진") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.showAllPhotos && state.mediaFilter == MediaFilter.ALL,
                            onClick = {
                                showSelectedOnly = false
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
                                    showSelectedOnly = false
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
                                    showSelectedOnly = false
                                    vm.setGroupFilter(filter)
                                },
                                label = { Text(filter.label) }
                            )
                        }
                    }
                }

                LazyRow(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                        FilterChip(
                            selected = state.blurMode != BlurMode.ALL,
                            onClick = {
                                val modes = BlurMode.values()
                                vm.setBlurMode(modes[(modes.indexOf(state.blurMode) + 1) % modes.size])
                            },
                            label = { Text(state.blurMode.label) }
                        )
                        FilterChip(
                            selected = state.mediaFilter != MediaFilter.ALL,
                            onClick = {
                                val modes = MediaFilter.values()
                                vm.setMediaFilter(modes[(modes.indexOf(state.mediaFilter) + 1) % modes.size])
                            },
                            label = { Text(state.mediaFilter.label) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.sizeFilter != SizeFilter.ALL,
                            onClick = {
                                val modes = SizeFilter.values()
                                vm.setSizeFilter(modes[(modes.indexOf(state.sizeFilter) + 1) % modes.size])
                            },
                            label = { Text(state.sizeFilter.label) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = showSelectedOnly,
                            onClick = { showSelectedOnly = !showSelectedOnly },
                            label = { Text("선택한 것만") }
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
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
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
                                    label = { Text("${format.label} $count · ${formatSize(size)}") }
                                )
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
                        Button(onClick = {
                            val modes = SortMode.values()
                            vm.setSort(modes[(modes.indexOf(state.sort) + 1) % modes.size])
                        }) {
                            Text("정렬: ${state.sort.label}")
                        }
                    }
                    item {
                        Box {
                            Button(onClick = { bucketExpanded = true }) {
                                Text(if (state.bucket == null) "앨범: 전체" else "앨범: ${state.bucket}")
                            }
                            DropdownMenu(
                                expanded = bucketExpanded,
                                onDismissRequest = { bucketExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("전체") },
                                    onClick = { vm.setBucket(null); bucketExpanded = false }
                                )
                                state.buckets.forEach { bucket ->
                                    DropdownMenuItem(
                                        text = { Text(bucket) },
                                        onClick = { vm.setBucket(bucket); bucketExpanded = false }
                                    )
                                }
                            }
                        }
                    }
                    item {
                        TextButton(onClick = { vm.refreshTrash(); showTrash = true }) {
                            Text("휴지통 ${state.trashEntries.size}")
                        }
                    }
                    item {
                        TextButton(onClick = { vm.refreshWorkspace(); showWorkspace = true }) {
                            Text("작업공간 ${state.workspaceEntries.size}")
                        }
                    }
                    item {
                        TextButton(onClick = { showReset = true }) {
                            Text("초기화")
                        }
                    }
                    item {
                        TextButton(onClick = { showPrivacy = true }) {
                            Text("안내")
                        }
                    }
                }
            }

            if (visibleGroups.isNotEmpty() || visiblePhotos.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    item {
                        Text(
                            "선택 ${selected.size}장",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp)
                        )
                    }
                    item {
                        TextButton(onClick = {
                            selected = if (state.showAllPhotos) visiblePhotos.toSet()
                            else visibleGroups.flatMap { it.items }.toSet()
                        }) { Text(if (hasActiveFilters) "보이는 항목 전체 선택" else "전체 선택") }
                    }
                    if (state.videoFormatFilter != VideoFormatFilter.ALL) {
                        item {
                            TextButton(onClick = {
                                val pool = if (state.showAllPhotos) visiblePhotos else visibleGroups.flatMap { it.items }
                                selected = selected + pool.filter { it.mediaKind == MediaKind.VIDEO && videoFormatOf(it) == state.videoFormatFilter }.toSet()
                            }) { Text("${state.videoFormatFilter.label}만 선택") }
                        }
                        item {
                            TextButton(onClick = {
                                val pool = if (state.showAllPhotos) visiblePhotos else visibleGroups.flatMap { it.items }
                                val fmtSet = pool.filter { it.mediaKind == MediaKind.VIDEO && videoFormatOf(it) == state.videoFormatFilter }.toSet()
                                selected = selected - fmtSet
                            }) { Text("${state.videoFormatFilter.label} 해제") }
                        }
                    }
                    if (!state.showAllPhotos && visibleGroups.isNotEmpty()) {
                        item {
                            TextButton(onClick = { selected = selected + vm.recommendedToDeleteForVisibleGroups() }) {
                                Text("추천 선택")
                            }
                        }
                        item {
                            TextButton(onClick = { reviewGroupIndex = 0; showReview = true }) {
                                Text("검토 모드")
                            }
                        }
                    }
                    if (state.allPhotos.any { it.mediaKind == MediaKind.VIDEO }) {
                        item {
                            TextButton(onClick = { showSelectedOnly = false; vm.showVideoDuplicatesOnly() }) {
                                Text("동영상 중복 보기")
                            }
                        }
                        item {
                            TextButton(onClick = { showSelectedOnly = false; vm.enterVideoCleanupMode() }) {
                                Text("동영상 정리 모드")
                            }
                        }
                    }
                    if (selected.isNotEmpty()) {
                        item { TextButton(onClick = { selected = emptySet(); showSelectedOnly = false }) { Text("선택 해제") } }
                        item {
                            FilterChip(
                                selected = showSelectedOnly,
                                onClick = { showSelectedOnly = !showSelectedOnly },
                                label = { Text("선택만 보기") }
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
                    onClick = { vm.refreshWorkspace(); showWorkspace = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("작업공간 열기 (${state.workspaceEntries.size})", maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        when {
                            selected.isNotEmpty() -> vm.copySelectionToWorkspace(selected.toList())
                            state.bucket != null -> vm.copyAlbumToWorkspace()
                            else -> { vm.refreshWorkspace(); showWorkspace = true }
                        }
                    },
                    enabled = !state.copyingToWorkspace && !state.scanning && !state.movingToTrash,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        when {
                            selected.isNotEmpty() -> "선택→작업공간 (${selected.size})"
                            state.bucket != null -> "앨범→작업공간"
                            else -> "작업공간 만들기"
                        },
                        maxLines = 1
                    )
                }
            }

            if (selected.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { vm.makeGif(selected.toList()) },
                        enabled = !state.makingGif && !state.makingVideo && !state.scanning && !state.movingToTrash && !state.copyingToWorkspace,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (state.makingGif) "GIF 만드는 중…" else "GIF 만들기", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { vm.makeMp4(selected.toList()) },
                        enabled = !state.makingVideo && !state.makingGif && !state.scanning && !state.movingToTrash && !state.copyingToWorkspace,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (state.makingVideo) "MP4 만드는 중…" else "MP4 만들기", maxLines = 1)
                    }
                    Button(
                        onClick = { confirmDelete = true },
                        enabled = !state.movingToTrash && !state.scanning && !state.copyingToWorkspace,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("휴지통(${selected.size})", maxLines = 1)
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
                Text(
                    when {
                        state.copyingToWorkspace -> "작업공간으로 복사 중… $doneFrames/$totalFrames"
                        state.movingToTrash -> "휴지통으로 이동 중… $doneFrames/$totalFrames"
                        state.makingVideo -> "동영상 만드는 중… $doneFrames/$totalFrames 프레임"
                        else -> "GIF 만드는 중… $doneFrames/$totalFrames 프레임"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            if (state.showAllPhotos) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Text(
                            when {
                                showSelectedOnly -> "선택한 항목 ${visiblePhotos.size}개"
                                hasActiveFilters -> "${allViewTitle} ${visiblePhotos.size}개 · 필터 적용 중"
                                else -> "${allViewTitle} ${visiblePhotos.size}개"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "항목을 눌러 선택 · ⓘ 버튼으로 크게 보기",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        if (hasActiveFilters && !showSelectedOnly) {
                            TextButton(onClick = { vm.clearFiltersForAllView() }) {
                                Text("필터 모두 해제")
                            }
                        }
                    }
                    items(visiblePhotos.chunked(2), key = { row -> row.first().id }) { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { photo ->
                                val checked = photo in selected
                                Card(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(170.dp)
                                        .toggleable(value = checked, onValueChange = { on ->
                                            selected = if (on) selected + photo else selected - photo
                                        })
                                ) {
                                    Box {
                                        AsyncImage(
                                            model = photo.uri,
                                            contentDescription = photo.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        if (photo.mediaKind == MediaKind.VIDEO) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
                                                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                                            ) {
                                                Text(
                                                    "${videoFormatOf(photo).label} ${formatDuration(photo.durationMs)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        if (photo.mediaKind == MediaKind.IMAGE && photo.blurScore >= 0 && photo.blurScore < BLUR_THRESHOLD) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                                            ) {
                                                Text(
                                                    "흐림 %.0f".format(photo.blurScore),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onError,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        if (checked) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                                modifier = Modifier.fillMaxSize()
                                            ) {}
                                            Surface(
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(6.dp)
                                            ) {
                                                Text(
                                                    "✓",
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { preview = photo },
                                            modifier = Modifier.align(Alignment.TopEnd)
                                        ) {
                                            Icon(Icons.Default.Info, contentDescription = "정보")
                                        }
                                    }
                                }
                            }
                            repeat(2 - row.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(visibleGroups, key = { it.key }) { group ->
                        GroupCard(
                            group = group,
                            selected = selected,
                            onToggle = { photo ->
                                selected = if (photo in selected) selected - photo else selected + photo
                            },
                            onPreview = { preview = it },
                            onSelectOthers = { others -> selected = selected + others }
                        )
                    }
                }
            }
        }
    }

    preview?.let { photo ->
        val previewList = if (state.showAllPhotos) visiblePhotos else visibleGroups.flatMap { it.items }
        val idx = previewList.indexOfFirst { it.id == photo.id }.let { if (it >= 0) it else 0 }
        PhotoPreviewDialog(
            photos = if (previewList.isNotEmpty()) previewList else listOf(photo),
            initialIndex = idx,
            vm = vm,
            onDismiss = { preview = null },
            onDelete = { target ->
                selected = setOf(target)
                preview = null
                confirmDelete = true
            }
        )
    }

    if (confirmDelete) {
        val deleteSize = selected.sumOf { it.size }
        val photoCount = selected.count { it.mediaKind == MediaKind.IMAGE }
        val videoCount = selected.count { it.mediaKind == MediaKind.VIDEO }
        val kindText = when {
            photoCount > 0 && videoCount > 0 -> "사진 ${photoCount}장, 동영상 ${videoCount}개"
            videoCount > 0 -> "동영상 ${videoCount}개"
            else -> "사진 ${photoCount}장"
        }
        val formatBreakdown = selected
            .filter { it.mediaKind == MediaKind.VIDEO }
            .groupBy { videoFormatOf(it) }
            .entries
            .sortedByDescending { it.value.size }
            .joinToString(" · ") { (fmt, list) -> "${fmt.label} ${list.size}개 ${formatSize(list.sumOf { it.size })}" }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("휴지통으로 이동") },
            text = {
                Column {
                    Text(
                        "선택한 항목 ${selected.size}개 ($kindText, ${formatSize(deleteSize)})을 휴지통으로 옮길까요?\n" +
                            "${state.trashRetentionDays}일 동안 보관된 뒤 자동으로 완전 삭제됩니다. 그동안 복원할 수 있습니다."
                    )
                    if (formatBreakdown.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "동영상 형식: $formatBreakdown",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(selected.toList())
                    selected = emptySet()
                    confirmDelete = false
                }) {
                    Text("휴지통으로 이동", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("취소") }
            }
        )
    }

    if (showReview && visibleGroups.isNotEmpty()) {
        val safeIndex = reviewGroupIndex.coerceIn(0, visibleGroups.lastIndex)
        val group = visibleGroups[safeIndex]
        val best = vm.pickBestPhoto(group.items)
        AlertDialog(
            onDismissRequest = { showReview = false },
            title = { Text("그룹 검토 ${safeIndex + 1}/${visibleGroups.size}") },
            text = {
                Column {
                    Text(
                        if (group.isExact) "완전 중복 · ${group.items.size}장" else "유사 사진 · ${group.items.size}장",
                        style = MaterialTheme.typography.bodySmall
                    )
                    best?.let { Text("추천 유지: ${it.name}", style = MaterialTheme.typography.bodySmall) }
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(group.items, key = { it.id }) { photo ->
                            val isSelected = photo in selected
                            Column(modifier = Modifier.width(140.dp)) {
                                Box(modifier = Modifier.size(140.dp).toggleable(value = isSelected, onValueChange = { checked ->
                                    selected = if (checked) selected + photo else selected - photo
                                })) {
                                    AsyncImage(
                                        model = photo.uri,
                                        contentDescription = photo.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = null,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                                    )
                                    if (photo.mediaKind == MediaKind.IMAGE && photo.blurScore >= 0 && photo.blurScore < BLUR_THRESHOLD) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                                        ) {
                                            Text(
                                                "흐림 %.0f".format(photo.blurScore),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onError,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(photo.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                val meta = if (photo.mediaKind == MediaKind.VIDEO) {
                                    "${videoFormatOf(photo).label} · ${formatSize(photo.size)} · ${formatDuration(photo.durationMs)}"
                                } else {
                                    formatSize(photo.size)
                                }
                                Text(meta, style = MaterialTheme.typography.bodySmall)
                                if (best?.id == photo.id) {
                                    Text("추천 유지", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = {
                            val b = vm.pickBestPhoto(group.items) ?: return@OutlinedButton
                            selected = selected + group.items.filter { it.id != b.id }
                        }) { Text("추천만 남기고 선택") }
                        OutlinedButton(onClick = {
                            selected = selected - group.items.toSet()
                        }) { Text("이 그룹 선택 해제") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (safeIndex < visibleGroups.lastIndex) reviewGroupIndex = safeIndex + 1 else showReview = false
                }) { Text(if (safeIndex < visibleGroups.lastIndex) "다음 그룹" else "완료") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { if (safeIndex > 0) reviewGroupIndex = safeIndex - 1 }, enabled = safeIndex > 0) { Text("이전") }
                    TextButton(onClick = { showReview = false }) { Text("닫기") }
                }
            }
        )
    }

    if (showSequences) {
        AlertDialog(
            onDismissRequest = { showSequences = false },
            title = { Text("연속 촬영 묶음 미리보기") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    itemsIndexed(sequenceChoices, key = { index, _ -> index }) { index, sequence ->
                        val first = sequence.first()
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(
                                        value = index in checkedSequences,
                                        onValueChange = { on ->
                                            checkedSequences = if (on) {
                                                checkedSequences + index
                                            } else {
                                                checkedSequences - index
                                            }
                                        }
                                    ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = index in checkedSequences,
                                    onCheckedChange = null
                                )
                                Text(
                                    "${formatClock(first.dateTaken)} · ${sequence.size}장",
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    editingSequence = sequence
                                    includedInEdit = sequence.toSet()
                                }) { Text("편집") }
                            }
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(start = 40.dp, top = 4.dp)
                            ) {
                                items(sequence, key = { it.id }) { photo ->
                                    AsyncImage(
                                        model = photo.uri,
                                        contentDescription = photo.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(56.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val combined = checkedSequences
                            .flatMap { index -> sequenceChoices.getOrNull(index).orEmpty() }
                            .toSet()
                        selected = combined
                        sequenceInfo = "연속 묶음 ${checkedSequences.size}개를 합쳐 ${combined.size}장을 모았습니다. GIF 버튼을 누르면 동영상이 됩니다."
                        showSequences = false
                        vm.setShowAllPhotos(true)
                    },
                    enabled = checkedSequences.isNotEmpty()
                ) { Text("선택 묶음 합치기") }
            },
            dismissButton = {
                TextButton(onClick = { showSequences = false }) { Text("닫기") }
            }
        )
    }

    editingSequence?.let { sequence ->
        AlertDialog(
            onDismissRequest = { editingSequence = null },
            title = { Text("연속 사진 편집") },
            text = {
                Column {
                    Text(
                        "사진을 탭하면 포함/제외가 바뀝니다. 포함 ${includedInEdit.size}장",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 400.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(sequence.chunked(3), key = { row -> row.first().id }) { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                row.forEach { photo ->
                                    val included = photo in includedInEdit
                                    Card(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(96.dp)
                                            .toggleable(
                                                value = included,
                                                onValueChange = { on ->
                                                    includedInEdit = if (on) {
                                                        includedInEdit + photo
                                                    } else {
                                                        includedInEdit - photo
                                                    }
                                                }
                                            )
                                    ) {
                                        Box {
                                            AsyncImage(
                                                model = photo.uri,
                                                contentDescription = photo.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Surface(
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                modifier = Modifier.align(Alignment.TopStart)
                                            ) {
                                                Text(
                                                    "${sequence.indexOf(photo) + 1}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                                )
                                            }
                                            if (!included) {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                                                    modifier = Modifier.fillMaxSize()
                                                ) {}
                                                Text(
                                                    "제외",
                                                    color = MaterialTheme.colorScheme.error,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    modifier = Modifier.align(Alignment.Center)
                                                )
                                            }
                                        }
                                    }
                                }
                                repeat(2 - row.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        selected = includedInEdit
                        sequenceInfo = "연속 사진 ${includedInEdit.size}장을 모았습니다. GIF/MP4 버튼으로 움직이는 파일을 만들 수 있습니다."
                        editingSequence = null
                        showSequences = false
                        vm.setShowAllPhotos(true)
                    },
                    enabled = includedInEdit.isNotEmpty()
                ) { Text("이 묶음 선택") }
            },
            dismissButton = {
                TextButton(onClick = { editingSequence = null }) { Text("취소") }
            }
        )
    }

    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            title = { Text("설정 / 초기화") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = state.includeVideos, onCheckedChange = { vm.setIncludeVideos(it) })
                        Text("동영상 포함 스캔(실험)", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("동영상은 정확한 중복(파일 해시) 중심으로 탐지됩니다.", style = MaterialTheme.typography.bodySmall)
                    Text("유사도 임계값: ${state.similarityThreshold} (낮을수록 엄격)", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(3, 5, 8, 12).forEach { v ->
                            OutlinedButton(onClick = { vm.setSimilarityThreshold(v) }, enabled = !state.scanning) {
                                Text("$v", maxLines = 1)
                            }
                        }
                    }
                    Text("휴지통 보관 기간: ${state.trashRetentionDays}일", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(7, 30, 60).forEach { d ->
                            OutlinedButton(onClick = { vm.setTrashRetentionDays(d) }) {
                                Text("${d}일", maxLines = 1)
                            }
                        }
                    }
                    if (state.bucket != null) {
                        val excluded = state.bucket in state.excludedBuckets
                        OutlinedButton(onClick = { vm.toggleExcludedBucket(state.bucket!!) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (excluded) "현재 앨범 제외 해제: ${state.bucket}" else "현재 앨범 제외: ${state.bucket}", maxLines = 1)
                        }
                    }
                    if (state.excludedBuckets.isNotEmpty()) {
                        Text("제외된 앨범: ${state.excludedBuckets.joinToString()}", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { vm.clearExcludedBuckets() }, modifier = Modifier.fillMaxWidth()) {
                            Text("제외 앨범 초기화")
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = {
                            val report = vm.buildCleanupReport()
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "PhotoCleaner 정리 리포트")
                                putExtra(Intent.EXTRA_TEXT, report)
                            }
                            context.startActivity(Intent.createChooser(intent, "정리 리포트 공유"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("정리 리포트 공유(텍스트)") }
                    OutlinedButton(
                        onClick = {
                            val csv = vm.buildCleanupCsv()
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"
                                putExtra(Intent.EXTRA_SUBJECT, "PhotoCleaner 정리 리포트 CSV")
                                putExtra(Intent.EXTRA_TEXT, csv)
                            }
                            context.startActivity(Intent.createChooser(intent, "정리 리포트 공유(CSV)"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("정리 리포트 공유(CSV)") }
                    Text(
                        "필요한 항목만 초기화하세요. 원본 갤러리 사진은 직접 삭제하지 않습니다.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = { vm.resetFilters(); showReset = false }, modifier = Modifier.fillMaxWidth()) { Text("필터/선택 초기화") }
                    OutlinedButton(onClick = { vm.clearScanResults(); showReset = false }, enabled = !state.scanning, modifier = Modifier.fillMaxWidth()) { Text("스캔 결과 지우기") }
                    OutlinedButton(onClick = { vm.clearCache(); showReset = false }, enabled = !state.scanning, modifier = Modifier.fillMaxWidth()) { Text("스캔 캐시 초기화") }
                    OutlinedButton(onClick = { vm.clearLog(); showReset = false }, modifier = Modifier.fillMaxWidth()) { Text("삭제 기록 초기화") }
                    OutlinedButton(onClick = { vm.clearWorkspace(); showReset = false }, enabled = !state.copyingToWorkspace && !state.makingGif && !state.makingVideo, modifier = Modifier.fillMaxWidth()) { Text("작업공간 비우기") }
                    OutlinedButton(onClick = { vm.emptyTrash(); showReset = false }, modifier = Modifier.fillMaxWidth()) { Text("휴지통 비우기") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showReset = false }) { Text("닫기") }
            }
        )
    }

    if (showPrivacy) {
        val versionText = remember {
            try {
                @Suppress("DEPRECATION")
                val info = context.packageManager.getPackageInfo(context.packageName, 0)
                "${info.versionName ?: "-"} (${info.longVersionCode})"
            } catch (e: Exception) {
                "-"
            }
        }
        AlertDialog(
            onDismissRequest = { showPrivacy = false },
            title = { Text("안내 (권한/저장)") },
            text = {
                LazyColumn {
                    item {
                        Text(
                            "앱 버전: $versionText\n패키지: ${context.packageName}\n\n" +
                            "• 이 앱은 사진/동영상 정리를 위해 미디어 읽기 권한을 사용합니다.\n" +
                            "• 기본적으로 사진/동영상을 외부 서버로 업로드하지 않습니다(기기 내 처리).\n" +
                            "• 스캔 캐시/설정/삭제 기록/휴지통·작업공간 인덱스는 앱 내부에 저장됩니다.\n" +
                            "• 휴지통/작업공간은 원본 보호를 위해 앱 내부 저장소에 복사본을 보관할 수 있습니다(앱 삭제 시 함께 삭제될 수 있음).\n" +
                            "• GIF는 Pictures/PhotoCleaner, MP4는 Movies/PhotoCleaner에 저장됩니다.\n" +
                            "• 정리 리포트는 공유 시트로 내보내며, 사용자가 선택한 앱에 전달됩니다.\n" +
                            "• 클라우드 자동 백업은 사용하지 않습니다.\n\n" +
                            "Play 스토어 출시 전에는 개인정보처리방침/데이터 보안 문서를 실제 배포 내용에 맞게 최종 확인하세요.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacy = false }) { Text("확인") }
            }
        )
    }

    if (showWorkspace) {
        var workspaceSelected by remember { mutableStateOf(setOf<String>()) }
        var workspaceSort by remember { mutableStateOf("added") } // added, name, size
        var workspaceFormatFilter by remember { mutableStateOf(VideoFormatFilter.ALL) }
        var workspacePreview by remember { mutableStateOf<WorkspaceEntry?>(null) }
        val workspaceEntriesRaw = state.workspaceEntries
        val workspaceSorted = when (workspaceSort) {
            "name" -> workspaceEntriesRaw.sortedBy { it.fileName.lowercase() }
            "size" -> workspaceEntriesRaw.sortedByDescending { it.size }
            else -> workspaceEntriesRaw
        }
        val workspaceEntries = if (workspaceFormatFilter == VideoFormatFilter.ALL) {
            workspaceSorted
        } else {
            workspaceSorted.filter {
                it.mediaKind == "VIDEO" && detectVideoFormat(it.mimeType, it.fileName) == workspaceFormatFilter
            }
        }
        // 필터로 일부가 숨겨진 상태에서는 이웃이 보이지 않으므로 재정렬을 막습니다.
        val canReorderWorkspace = workspaceSort == "added" && workspaceFormatFilter == VideoFormatFilter.ALL &&
            !state.copyingToWorkspace && !state.makingGif && !state.makingVideo
        LaunchedEffect(workspaceEntriesRaw) {
            val ids = workspaceEntriesRaw.map { it.id }.toSet()
            workspaceSelected = workspaceSelected.intersect(ids)
            workspacePreview?.let { p -> if (p.id !in ids) workspacePreview = null }
        }
        val selectedWorkspaceEntries = workspaceEntries.filter { it.id in workspaceSelected }
        val targetWorkspaceEntries = if (selectedWorkspaceEntries.isNotEmpty()) selectedWorkspaceEntries else workspaceEntries

        Dialog(
            onDismissRequest = { showWorkspace = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("임시 작업공간", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        TextButton(onClick = { showWorkspace = false }) { Text("닫기") }
                    }
                    Text(
                        "원본은 그대로 두고 복사본으로 작업합니다. 항목 선택 후 GIF/MP4를 만들 수 있고, ⇈↑↓⇊로 순서를 조정할 수 있습니다.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        item {
                            OutlinedButton(onClick = { vm.copySelectionToWorkspace(selected.toList()) }, enabled = selected.isNotEmpty() && !state.copyingToWorkspace) {
                                Text("선택 ${selected.size}장 복사")
                            }
                        }
                        item {
                            OutlinedButton(onClick = { vm.copyAlbumToWorkspace() }, enabled = state.bucket != null && !state.copyingToWorkspace) {
                                Text("현재 앨범 전체")
                            }
                        }
                        item {
                            OutlinedButton(onClick = { folderPicker.launch(null) }, enabled = !state.copyingToWorkspace) {
                                Text("폴더 가져오기")
                            }
                        }
                        item {
                            OutlinedButton(onClick = { vm.clearWorkspace(); workspaceSelected = emptySet() }, enabled = workspaceEntriesRaw.isNotEmpty() && !state.copyingToWorkspace && !state.makingGif && !state.makingVideo) {
                                Text("비우기")
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        item { FilterChip(selected = workspaceSort == "added", onClick = { workspaceSort = "added" }, label = { Text("추가순") }) }
                        item { FilterChip(selected = workspaceSort == "name", onClick = { workspaceSort = "name" }, label = { Text("이름순") }) }
                        item { FilterChip(selected = workspaceSort == "size", onClick = { workspaceSort = "size" }, label = { Text("크기순") }) }
                        item { Text("${workspaceEntries.size}개 · ${formatSize(workspaceEntries.sumOf { it.size })}" + if (selectedWorkspaceEntries.isNotEmpty()) " / 선택 ${selectedWorkspaceEntries.size}개" else "", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp)) }
                    }
                    if (workspaceEntriesRaw.any { it.mediaKind == "VIDEO" }) {
                        val wsVideos = workspaceEntriesRaw.filter { it.mediaKind == "VIDEO" }
                        val wsFormatCounts = wsVideos.groupingBy { detectVideoFormat(it.mimeType, it.fileName) }.eachCount()
                        val wsFormatSizes = wsVideos.groupBy { detectVideoFormat(it.mimeType, it.fileName) }
                            .mapValues { (_, list) -> list.sumOf { it.size } }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            item { Text("형식", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp)) }
                            items(VideoFormatFilter.values().toList()) { format ->
                                val count = if (format == VideoFormatFilter.ALL) wsFormatCounts.values.sum() else wsFormatCounts[format] ?: 0
                                if (format == VideoFormatFilter.ALL || count > 0 || workspaceFormatFilter == format) {
                                    val size = if (format == VideoFormatFilter.ALL) wsFormatSizes.values.sum() else wsFormatSizes[format] ?: 0L
                                    FilterChip(
                                        selected = workspaceFormatFilter == format,
                                        onClick = { workspaceFormatFilter = format },
                                        label = { Text("${format.label} $count · ${formatSize(size)}") }
                                    )
                                }
                            }
                            if (workspaceFormatFilter != VideoFormatFilter.ALL) {
                                item {
                                    TextButton(
                                        onClick = {
                                            val keep = workspaceEntriesRaw.filter {
                                                it.mediaKind == "VIDEO" && detectVideoFormat(it.mimeType, it.fileName) == workspaceFormatFilter
                                            }.map { it.id }.toSet()
                                            vm.removeWorkspaceEntries(workspaceEntriesRaw.filter { it.id !in keep })
                                            workspaceSelected = emptySet()
                                        },
                                        enabled = !state.copyingToWorkspace && !state.makingGif && !state.makingVideo
                                    ) { Text("${workspaceFormatFilter.label}만 남기기") }
                                }
                            }
                        }
                    }

                    if (state.copyingToWorkspace) {
                        val progress = if (state.workspaceTotal > 0) state.workspaceProgress.toFloat() / state.workspaceTotal else 0f
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                        Text("복사 중… ${state.workspaceProgress}/${state.workspaceTotal}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                    }
                    state.workspaceMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                    }

                    if (workspaceEntries.isEmpty()) {
                        Spacer(Modifier.height(20.dp))
                        Text(
                            if (workspaceEntriesRaw.isEmpty()) {
                                "작업공간이 비어 있습니다. 위에서 사진/앨범/폴더를 복사해 시작하세요."
                            } else {
                                "해당 형식의 동영상이 없습니다. 형식 필터를 해제해 보세요."
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = { workspaceSelected = workspaceEntries.map { it.id }.toSet() }) { Text(if (workspaceFormatFilter != VideoFormatFilter.ALL) "보이는 항목 전체 선택" else "전체 선택") }
                            TextButton(onClick = { workspaceSelected = emptySet() }) { Text("선택 해제") }
                            if (selectedWorkspaceEntries.isNotEmpty()) {
                                TextButton(onClick = { vm.removeWorkspaceEntries(selectedWorkspaceEntries); workspaceSelected = emptySet() }, enabled = !state.copyingToWorkspace && !state.makingGif && !state.makingVideo) { Text("선택 제거") }
                                TextButton(onClick = { vm.removeWorkspaceEntries(workspaceEntries.filter { it.id !in workspaceSelected }) }, enabled = !state.copyingToWorkspace && !state.makingGif && !state.makingVideo) { Text("선택만 남기기") }
                            }
                        }

                        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            itemsIndexed(workspaceEntries, key = { _, entry -> entry.id }) { index, entry ->
                                val checked = entry.id in workspaceSelected
                                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(checked = checked, onCheckedChange = { on -> workspaceSelected = if (on) workspaceSelected + entry.id else workspaceSelected - entry.id })
                                        AsyncImage(
                                            model = File(entry.filePath),
                                            contentDescription = entry.fileName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.size(72.dp).toggleable(value = checked, onValueChange = { on -> workspaceSelected = if (on) workspaceSelected + entry.id else workspaceSelected - entry.id })
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${index + 1}. ${entry.fileName}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val meta = if (entry.mediaKind == "VIDEO") {
                                                "${detectVideoFormat(entry.mimeType, entry.fileName).label} · ${formatSize(entry.size)} · ${formatDuration(entry.durationMs)}"
                                            } else {
                                                "${formatSize(entry.size)} · ${entry.width}x${entry.height}"
                                            }
                                            Text(meta, style = MaterialTheme.typography.bodySmall)
                                            Row {
                                                TextButton(onClick = { workspacePreview = entry }) { Text("미리보기") }
                                                TextButton(onClick = { vm.removeWorkspaceEntry(entry) }, enabled = !state.copyingToWorkspace && !state.makingGif && !state.makingVideo) { Text("제거") }
                                            }
                                        }
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            TextButton(onClick = { vm.moveWorkspaceEntry(entry.id, Int.MIN_VALUE / 2) }, enabled = canReorderWorkspace && index > 0) { Text("⇈") }
                                            TextButton(onClick = { vm.moveWorkspaceEntry(entry.id, -1) }, enabled = canReorderWorkspace && index > 0) { Text("↑") }
                                            TextButton(onClick = { vm.moveWorkspaceEntry(entry.id, 1) }, enabled = canReorderWorkspace && index < workspaceEntries.lastIndex) { Text("↓") }
                                            TextButton(onClick = { vm.moveWorkspaceEntry(entry.id, Int.MAX_VALUE / 2) }, enabled = canReorderWorkspace && index < workspaceEntries.lastIndex) { Text("⇊") }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (selectedWorkspaceEntries.isNotEmpty()) "선택한 ${selectedWorkspaceEntries.size}개로 만들기" else if (workspaceFormatFilter != VideoFormatFilter.ALL) "보이는 ${workspaceEntries.size}개로 만들기 (GIF/MP4는 사진만 사용)" else "전체 ${workspaceEntries.size}개로 만들기 (GIF/MP4는 사진만 사용)",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            Button(onClick = { vm.makeGif(targetWorkspaceEntries.map { it.toPhoto() }) }, enabled = !state.makingGif && !state.makingVideo && !state.copyingToWorkspace && targetWorkspaceEntries.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("GIF 만들기") }
                            Button(onClick = { vm.makeMp4(targetWorkspaceEntries.map { it.toPhoto() }) }, enabled = !state.makingVideo && !state.makingGif && !state.copyingToWorkspace && targetWorkspaceEntries.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("MP4 만들기") }
                        }
                    }
                }
            }
        }

        workspacePreview?.let { entry ->
            val photo = entry.toPhoto()
            PhotoPreviewDialog(
                photos = listOf(photo),
                initialIndex = 0,
                vm = vm,
                onDismiss = { workspacePreview = null },
                onDelete = {
                    vm.removeWorkspaceEntry(entry)
                    workspacePreview = null
                },
                deleteLabel = "작업공간에서 제거"
            )
        }
    }

    if (showTrash) {
        AlertDialog(
            onDismissRequest = { showTrash = false },
            title = { Text("휴지통") },
            text = {
                Column {
                    Text(
                        "최대 ${state.trashRetentionDays}일 보관 후 자동 삭제 · ${state.trashEntries.size}장 · " +
                            formatSize(state.trashEntries.sumOf { it.size }),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    if (state.trashEntries.isEmpty()) {
                        Text("휴지통이 비어 있습니다.")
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
                                                "${detectVideoFormat(entry.mimeType, entry.fileName).label} · ${formatSize(entry.size)} · ${formatDuration(entry.durationMs)} · ${daysLeft(entry)}일 남음"
                                            } else {
                                                "${formatSize(entry.size)} · ${daysLeft(entry)}일 남음"
                                            },
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    TextButton(onClick = { vm.restoreTrash(entry) }) { Text("복원") }
                                    TextButton(onClick = { vm.deleteTrashPermanently(entry) }) {
                                        Text("삭제", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                    TextButton(onClick = {
                        showTrash = false
                        showLog = true
                    }) {
                        Text("삭제 기록 보기 (${state.deleteLog.size})")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { vm.emptyTrash() },
                    enabled = state.trashEntries.isNotEmpty()
                ) {
                    Text("휴지통 비우기", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTrash = false }) { Text("닫기") }
            }
        )
    }

    if (showLog) {
        AlertDialog(
            onDismissRequest = { showLog = false },
            title = { Text("삭제 기록") },
            text = {
                LazyColumn {
                    items(state.deleteLog) { record ->
                        Text(
                            text = "${formatTime(record.time)}  ${record.name}  " +
                                "${formatSize(record.size)}  ${if (record.success) "성공" else "실패"}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.clearLog() }) { Text("기록 지우기") }
            },
            dismissButton = {
                TextButton(onClick = { showLog = false }) { Text("닫기") }
            }
        )
    }
}

@Composable
private fun GroupCard(
    group: Grouping.PhotoGroup<Photo>,
    selected: Set<Photo>,
    onToggle: (Photo) -> Unit,
    onPreview: (Photo) -> Unit,
    onSelectOthers: (List<Photo>) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            val hasVideo = group.items.any { it.mediaKind == MediaKind.VIDEO }
            val label = when {
                hasVideo && group.isExact -> "동영상 중복"
                hasVideo -> "동영상 유사"
                group.isExact -> "완전 중복"
                else -> "유사"
            }
            val durationText = if (hasVideo) {
                val maxDur = group.items.maxOfOrNull { it.durationMs } ?: 0L
                if (maxDur > 0) " · 최대 ${formatDuration(maxDur)}" else ""
            } else ""
            Text(
                text = "$label · ${group.items.size}개 · ${formatSize(group.items.sumOf { it.size })}$durationText",
                style = MaterialTheme.typography.titleMedium
            )
            val best = group.items.maxWithOrNull(compareBy<Photo> { photoScoreForUi(it) }.thenByDescending { it.dateTaken })
            var expanded by remember(group.key) { mutableStateOf(false) }
            val visibleItems = if (expanded) group.items else group.items.take(30)
            if (best != null && group.items.size > 1) {
                TextButton(onClick = { onSelectOthers(group.items - best) }) {
                    Text("추천 1장 유지하고 나머지 선택")
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(visibleItems, key = { it.id }) { photo ->
                    val checked = photo in selected
                    Card(
                        modifier = Modifier
                            .size(124.dp)
                            .toggleable(value = checked, onValueChange = { onToggle(photo) })
                    ) {
                        Box {
                            AsyncImage(
                                model = photo.uri,
                                contentDescription = photo.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (photo.mediaKind == MediaKind.VIDEO) {
                                Surface(
                                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                ) {
                                    val fmt = videoFormatOf(photo).label
                                    Text(
                                        if (photo.durationMs > 0) "$fmt ${formatDuration(photo.durationMs)}" else fmt,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            if (checked) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                    modifier = Modifier.fillMaxSize()
                                ) {}
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(4.dp)
                                ) {
                                    Text(
                                        "✓",
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            if (best != null && photo.id == best.id) {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    modifier = Modifier.align(Alignment.TopStart)
                                ) {
                                    Text(
                                        "유지추천",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onPreview(photo) },
                                modifier = Modifier.align(Alignment.TopEnd)
                            ) {
                                Icon(Icons.Default.Info, contentDescription = "정보")
                            }
                        }
                    }
                }
            }
            if (group.items.size > 30) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "접기" else "전체 ${group.items.size}장 보기")
                }
            }
        }
    }
}

@Composable
private fun PhotoPreviewDialog(
    photos: List<Photo>,
    initialIndex: Int,
    vm: PhotoViewModel,
    onDismiss: () -> Unit,
    onDelete: (Photo) -> Unit,
    deleteLabel: String = "휴지통으로"
) {
    if (photos.isEmpty()) return
    var index by remember(photos, initialIndex) { mutableStateOf(initialIndex.coerceIn(0, photos.lastIndex)) }
    val photo = photos[index]
    var exif by remember(photo.id) { mutableStateOf(photo.exif) }
    LaunchedEffect(photo.id) { exif = vm.exifFor(photo) }
    var scale by remember(photo.id) { mutableStateOf(1f) }
    var offsetX by remember(photo.id) { mutableStateOf(0f) }
    var offsetY by remember(photo.id) { mutableStateOf(0f) }

    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { if (index > 0) index-- }, enabled = index > 0) { Text("이전") }
                    Text("${index + 1}/${photos.size}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { if (index < photos.lastIndex) index++ }, enabled = index < photos.lastIndex) { Text("다음") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { scale = 1f; offsetX = 0f; offsetY = 0f }) { Text("원본 크기") }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                        .pointerInput(photo.id) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 5f)
                                if (scale <= 1f) {
                                    offsetX = 0f; offsetY = 0f
                                } else {
                                    offsetX += pan.x
                                    offsetY += pan.y
                                }
                            }
                        }
                ) {
                    AsyncImage(
                        model = photo.uri,
                        contentDescription = photo.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offsetX
                                translationY = offsetY
                            }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(photo.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val kindLabel = if (photo.mediaKind == MediaKind.VIDEO) "동영상" else "사진"
                val duration = if (photo.mediaKind == MediaKind.VIDEO && photo.durationMs > 0) " · ${formatDuration(photo.durationMs)}" else ""
                Text("종류: $kindLabel$duration", style = MaterialTheme.typography.bodySmall)
                if (photo.mediaKind == MediaKind.VIDEO) {
                    Text(
                        "형식: ${videoFormatOf(photo).label} (${photo.mimeType.ifBlank { "알 수 없음" }})",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text("크기: ${formatSize(photo.size)} · ${photo.width}x${photo.height}", style = MaterialTheme.typography.bodySmall)
                exif.camera?.let { Text("카메라: $it", style = MaterialTheme.typography.bodySmall) }
                exif.dateTime?.let { Text("촬영: $it", style = MaterialTheme.typography.bodySmall) }
                if (exif.latitude != null && exif.longitude != null) {
                    Text("위치: " + "%.6f, %.6f".format(exif.latitude, exif.longitude), style = MaterialTheme.typography.bodySmall)
                }
                exif.iso?.let { Text("ISO: $it", style = MaterialTheme.typography.bodySmall) }
                if (photo.blurScore >= 0) {
                    Text("흐림 점수: %.0f (낮을수록 흐림)".format(photo.blurScore), style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                Row {
                    TextButton(onClick = onDismiss) { Text("닫기") }
                    TextButton(onClick = { onDelete(photo) }) {
                        Text("이 ${kindLabel} $deleteLabel", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

private fun daysLeft(entry: TrashEntry): Long {
    val remain = (entry.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
    return (remain + 24L * 60 * 60 * 1000L - 1) / (24L * 60 * 60 * 1000L)
}

private fun formatDuration(ms: Long): String {
    if (ms <= 0) return ""
    val totalSec = ms / 1000
    val m = totalSec / 60
    val s = totalSec % 60
    return "%d:%02d".format(m, s)
}

private fun photoScoreForUi(photo: Photo): Double {
    val resolution = (photo.width.toLong() * photo.height.toLong()).coerceAtLeast(1L).toDouble()
    return if (photo.mediaKind == MediaKind.VIDEO) {
        photo.durationMs.toDouble() * 1000.0 + photo.size.toDouble() + resolution
    } else {
        photo.size.toDouble() + resolution * 0.001
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}

private fun formatTime(time: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(time))

private fun formatClock(time: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(time))
