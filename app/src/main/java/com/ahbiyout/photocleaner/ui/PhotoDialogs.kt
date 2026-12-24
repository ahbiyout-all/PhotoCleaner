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
            photoCount > 0 && videoCount > 0 -> stringResource(R.string.media_count_mixed, photoCount, videoCount)
            videoCount > 0 -> stringResource(R.string.media_count_videos, videoCount)
            else -> stringResource(R.string.media_count_photos, photoCount)
        }
        val formatBreakdown = ui.selected
            .filter { it.mediaKind == MediaKind.VIDEO }
            .groupBy { videoFormatOf(it) }
            .entries
            .sortedByDescending { it.value.size }
            .joinToString(" · ") { (fmt, list) -> context.getString(R.string.video_format_breakdown_item, context.getString(fmt.labelRes), list.size, formatBytes(list.sumOf { it.size })) }
        AlertDialog(
            onDismissRequest = { ui.confirmDelete = false },
            title = { Text(stringResource(R.string.action_move_to_trash)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.confirm_trash_move_message, ui.selected.size, kindText, formatBytes(deleteSize), state.trashRetentionDays)
                    )
                    if (formatBreakdown.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.video_format_breakdown, formatBreakdown),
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
                    Text(stringResource(R.string.settings_similarity_threshold, state.similarityThreshold), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(3, 5, 8, 12).forEach { v ->
                            OutlinedButton(onClick = { vm.setSimilarityThreshold(v) }, enabled = !state.scanning) {
                                Text("$v", maxLines = 1)
                            }
                        }
                    }
                    Text(stringResource(R.string.settings_trash_retention, state.trashRetentionDays), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(7, 30, 60).forEach { d ->
                            OutlinedButton(onClick = { vm.setTrashRetentionDays(d) }) {
                                Text(stringResource(R.string.label_days_count, d), maxLines = 1)
                            }
                        }
                    }
                    val bucketName = state.bucket
                    if (bucketName != null) {
                        val excluded = bucketName in state.excludedBuckets
                        OutlinedButton(onClick = { vm.toggleExcludedBucket(bucketName) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(if (excluded) R.string.action_unexclude_current_bucket else R.string.action_exclude_current_bucket, bucketName), maxLines = 1)
                        }
                    }
                    if (state.excludedBuckets.isNotEmpty()) {
                        Text(stringResource(R.string.settings_excluded_buckets, state.excludedBuckets.joinToString()), style = MaterialTheme.typography.bodySmall)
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
                                putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.report_title))
                                putExtra(Intent.EXTRA_TEXT, report)
                            }
                            context.startActivity(Intent.createChooser(intent, context.getString(R.string.report_share_chooser)))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.action_share_report_text)) }
                    OutlinedButton(
                        onClick = {
                            val csv = vm.buildCleanupCsv()
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"
                                putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.report_csv_title))
                                putExtra(Intent.EXTRA_TEXT, csv)
                            }
                            context.startActivity(Intent.createChooser(intent, context.getString(R.string.report_csv_share_chooser)))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.action_share_report_csv)) }
                    OutlinedButton(
                        onClick = { ui.showIssues = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.action_view_issue_log_count, state.issueLog.size)) }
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
                            stringResource(R.string.info_privacy_body, versionText, context.packageName),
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
