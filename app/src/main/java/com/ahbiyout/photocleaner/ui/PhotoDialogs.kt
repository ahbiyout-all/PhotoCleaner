package com.ahbiyout.photocleaner.ui

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.ahbiyout.photocleaner.data.Grouping
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.videoFormatOf
import com.ahbiyout.photocleaner.R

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
            title = { Text(stringResource(R.string.action_move_to_trash)) },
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
                    Text(stringResource(R.string.action_move_to_trash), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { ui.confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    PhotoReviewDialog(ui, vm, visibleGroups)
    PhotoSequenceDialog(ui, vm)
    PhotoSequenceEditDialog(ui, vm)

    if (ui.showReset) {
        AlertDialog(
            onDismissRequest = { ui.showReset = false },
            title = { Text(stringResource(R.string.title_settings_reset)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = state.includeVideos, onCheckedChange = { vm.setIncludeVideos(it) })
                        Text(stringResource(R.string.settings_include_videos), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(stringResource(R.string.settings_include_videos_hint), style = MaterialTheme.typography.bodySmall)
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
                            Text(stringResource(R.string.action_clear_excluded_buckets))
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
                    ) { Text(stringResource(R.string.action_share_report_text)) }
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
                    ) { Text(stringResource(R.string.action_share_report_csv)) }
                    OutlinedButton(
                        onClick = { ui.showIssues = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("최근 오류 기록 보기 (${state.issueLog.size})") }
                    Text(stringResource(R.string.reset_hint),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(onClick = { vm.resetFilters(); ui.showReset = false }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_reset_filters_selection)) }
                    OutlinedButton(onClick = { vm.clearScanResults(); ui.showReset = false }, enabled = !state.scanning, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_clear_scan_results)) }
                    OutlinedButton(onClick = { vm.clearCache(); ui.showReset = false }, enabled = !state.scanning, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_clear_cache)) }
                    OutlinedButton(onClick = { vm.clearLog(); ui.showReset = false }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_clear_delete_log_settings)) }
                    OutlinedButton(onClick = { vm.clearWorkspace(); ui.showReset = false }, enabled = !state.copyingToWorkspace && !state.makingGif && !state.makingVideo, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_clear_workspace)) }
                    OutlinedButton(onClick = { vm.emptyTrash(); ui.showReset = false }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_empty_trash)) }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { ui.showReset = false }) { Text(stringResource(R.string.action_close)) }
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
            title = { Text(stringResource(R.string.title_info_permissions)) },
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
                            "• 정리 리포트/오류 기록은 공유 시트로 내보내며, 사용자가 선택한 앱에 전달됩니다.\n" +
                            "• 오류 기록(최근 50건, 경로/URI 마스킹)은 기기 내부에만 저장되며 언제든 비울 수 있습니다.\n" +
                            "• 클라우드 자동 백업은 사용하지 않습니다.\n\n" +
                            "Play 스토어 출시 전에는 개인정보처리방침/데이터 보안 문서를 실제 배포 내용에 맞게 최종 확인하세요.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { ui.showPrivacy = false }) { Text(stringResource(R.string.action_confirm)) }
            }
        )
    }

    if (ui.showIssues) {
        IssueLogDialog(state, ui, vm, context)
    }
}
