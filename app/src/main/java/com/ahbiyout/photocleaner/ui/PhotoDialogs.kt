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
internal fun PhotoDialogs(
    state: PhotoViewModel.UiState,
    ui: PhotoScreenState,
    vm: PhotoViewModel,
    visibleGroups: List<Grouping.PhotoGroup<Photo>>
) {
    val context = LocalContext.current
    if (ui.confirmDelete) {
        val deleteSize = ui.selected.sumOf { it.size }
        val photoCount = ui.selected.count { it.mediaKind == MediaKind.IMAGE }
        val videoCount = ui.selected.count { it.mediaKind == MediaKind.VIDEO }
        val kindText = when {
            photoCount > 0 && videoCount > 0 -> "사진 ${photoCount}장, 동영상 ${videoCount}개"
            videoCount > 0 -> "동영상 ${videoCount}개"
            else -> "사진 ${photoCount}장"
        }
        val formatBreakdown = ui.selected
            .filter { it.mediaKind == MediaKind.VIDEO }
            .groupBy { videoFormatOf(it) }
            .entries
            .sortedByDescending { it.value.size }
            .joinToString(" · ") { (fmt, list) -> "${fmt.label} ${list.size}개 ${formatBytes(list.sumOf { it.size })}" }
        AlertDialog(
            onDismissRequest = { ui.confirmDelete = false },
            title = { Text("휴지통으로 이동") },
            text = {
                Column {
                    Text(
                        "선택한 항목 ${ui.selected.size}개 ($kindText, ${formatBytes(deleteSize)})을 휴지통으로 옮길까요?\n" +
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
                    vm.delete(ui.selected.toList())
                    ui.selected = emptySet()
                    ui.confirmDelete = false
                }) {
                    Text("휴지통으로 이동", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { ui.confirmDelete = false }) { Text("취소") }
            }
        )
    }

    if (ui.showReview && visibleGroups.isNotEmpty()) {
        val safeIndex = ui.reviewGroupIndex.coerceIn(0, visibleGroups.lastIndex)
        val group = visibleGroups[safeIndex]
        val best = vm.pickBestPhoto(group.items)
        AlertDialog(
            onDismissRequest = { ui.showReview = false },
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
                            val isSelected = photo in ui.selected
                            Column(modifier = Modifier.width(140.dp)) {
                                Box(modifier = Modifier.size(140.dp).toggleable(value = isSelected, onValueChange = { checked ->
                                    ui.selected = if (checked) ui.selected + photo else ui.selected - photo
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
                                    "${videoFormatOf(photo).label} · ${formatBytes(photo.size)} · ${formatDuration(photo.durationMs)}"
                                } else {
                                    formatBytes(photo.size)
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
                            ui.selected = ui.selected + group.items.filter { it.id != b.id }
                        }) { Text("추천만 남기고 선택") }
                        OutlinedButton(onClick = {
                            ui.selected = ui.selected - group.items.toSet()
                        }) { Text("이 그룹 선택 해제") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (safeIndex < visibleGroups.lastIndex) ui.reviewGroupIndex = safeIndex + 1 else ui.showReview = false
                }) { Text(if (safeIndex < visibleGroups.lastIndex) "다음 그룹" else "완료") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { if (safeIndex > 0) ui.reviewGroupIndex = safeIndex - 1 }, enabled = safeIndex > 0) { Text("이전") }
                    TextButton(onClick = { ui.showReview = false }) { Text("닫기") }
                }
            }
        )
    }

    if (ui.showSequences) {
        AlertDialog(
            onDismissRequest = { ui.showSequences = false },
            title = { Text("연속 촬영 묶음 미리보기") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    itemsIndexed(ui.sequenceChoices, key = { index, _ -> index }) { index, sequence ->
                        val first = sequence.first()
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(
                                        value = index in ui.checkedSequences,
                                        onValueChange = { on ->
                                            ui.checkedSequences = if (on) {
                                                ui.checkedSequences + index
                                            } else {
                                                ui.checkedSequences - index
                                            }
                                        }
                                    ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = index in ui.checkedSequences,
                                    onCheckedChange = null
                                )
                                Text(
                                    "${formatClock(first.dateTaken)} · ${sequence.size}장",
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    ui.editingSequence = sequence
                                    ui.includedInEdit = sequence.toSet()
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
                        val combined = ui.checkedSequences
                            .flatMap { index -> ui.sequenceChoices.getOrNull(index).orEmpty() }
                            .toSet()
                        ui.selected = combined
                        ui.sequenceInfo = "연속 묶음 ${ui.checkedSequences.size}개를 합쳐 ${combined.size}장을 모았습니다. GIF 버튼을 누르면 동영상이 됩니다."
                        ui.showSequences = false
                        vm.setShowAllPhotos(true)
                    },
                    enabled = ui.checkedSequences.isNotEmpty()
                ) { Text("선택 묶음 합치기") }
            },
            dismissButton = {
                TextButton(onClick = { ui.showSequences = false }) { Text("닫기") }
            }
        )
    }

    ui.editingSequence?.let { sequence ->
        AlertDialog(
            onDismissRequest = { ui.editingSequence = null },
            title = { Text("연속 사진 편집") },
            text = {
                Column {
                    Text(
                        "사진을 탭하면 포함/제외가 바뀝니다. 포함 ${ui.includedInEdit.size}장",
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
                                    val included = photo in ui.includedInEdit
                                    Card(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(96.dp)
                                            .toggleable(
                                                value = included,
                                                onValueChange = { on ->
                                                    ui.includedInEdit = if (on) {
                                                        ui.includedInEdit + photo
                                                    } else {
                                                        ui.includedInEdit - photo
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
                        ui.selected = ui.includedInEdit
                        ui.sequenceInfo = "연속 사진 ${ui.includedInEdit.size}장을 모았습니다. GIF/MP4 버튼으로 움직이는 파일을 만들 수 있습니다."
                        ui.editingSequence = null
                        ui.showSequences = false
                        vm.setShowAllPhotos(true)
                    },
                    enabled = ui.includedInEdit.isNotEmpty()
                ) { Text("이 묶음 선택") }
            },
            dismissButton = {
                TextButton(onClick = { ui.editingSequence = null }) { Text("취소") }
            }
        )
    }

    if (ui.showReset) {
        AlertDialog(
            onDismissRequest = { ui.showReset = false },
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
                    val bucketName = state.bucket
                    if (bucketName != null) {
                        val excluded = bucketName in state.excludedBuckets
                        OutlinedButton(onClick = { vm.toggleExcludedBucket(bucketName) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (excluded) "현재 앨범 제외 해제: $bucketName" else "현재 앨범 제외: $bucketName", maxLines = 1)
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
                    OutlinedButton(onClick = { vm.resetFilters(); ui.showReset = false }, modifier = Modifier.fillMaxWidth()) { Text("필터/선택 초기화") }
                    OutlinedButton(onClick = { vm.clearScanResults(); ui.showReset = false }, enabled = !state.scanning, modifier = Modifier.fillMaxWidth()) { Text("스캔 결과 지우기") }
                    OutlinedButton(onClick = { vm.clearCache(); ui.showReset = false }, enabled = !state.scanning, modifier = Modifier.fillMaxWidth()) { Text("스캔 캐시 초기화") }
                    OutlinedButton(onClick = { vm.clearLog(); ui.showReset = false }, modifier = Modifier.fillMaxWidth()) { Text("삭제 기록 초기화") }
                    OutlinedButton(onClick = { vm.clearWorkspace(); ui.showReset = false }, enabled = !state.copyingToWorkspace && !state.makingGif && !state.makingVideo, modifier = Modifier.fillMaxWidth()) { Text("작업공간 비우기") }
                    OutlinedButton(onClick = { vm.emptyTrash(); ui.showReset = false }, modifier = Modifier.fillMaxWidth()) { Text("휴지통 비우기") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { ui.showReset = false }) { Text("닫기") }
            }
        )
    }

    if (ui.showPrivacy) {
        val versionText = remember {
            try {
                @Suppress("DEPRECATION")
                val info = context.packageManager.getPackageInfo(context.packageName, 0)
                val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    info.longVersionCode
                } else {
                    info.versionCode.toLong()
                }
                "${info.versionName ?: "-"} ($versionCode)"
            } catch (e: Exception) {
                "-"
            }
        }
        AlertDialog(
            onDismissRequest = { ui.showPrivacy = false },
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
                TextButton(onClick = { ui.showPrivacy = false }) { Text("확인") }
            }
        )
    }

}
