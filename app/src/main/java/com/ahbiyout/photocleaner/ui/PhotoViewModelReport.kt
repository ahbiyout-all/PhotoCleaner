package com.ahbiyout.photocleaner.ui

import com.ahbiyout.photocleaner.R
import com.ahbiyout.photocleaner.data.Grouping
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.videoFormatOf
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun PhotoViewModel.buildCleanupReport(): String {
    val s = _uiState.value
    val groups = visibleGroups(s)
    val reclaimable = Grouping.reclaimableBytes(groups) { it.size }
    val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
    return buildString {
        appendLine(context.getString(R.string.report_title))
        appendLine(context.getString(R.string.report_created_at, now))
        appendLine()
        appendLine(context.getString(R.string.report_section_scan))
        val videos = s.allPhotos.filter { it.mediaKind == MediaKind.VIDEO }
        val formatSummary = videos.groupingBy { context.getString(videoFormatOf(it).labelRes) }.eachCount()
            .entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value}" }
        appendLine(
            context.getString(
                R.string.report_all_media,
                s.allPhotos.size,
                s.allPhotos.size - videos.size,
                videos.size
            )
        )
        appendLine(context.getString(R.string.report_visible_groups, groups.size))
        appendLine(context.getString(R.string.report_reclaimable, formatBytes(reclaimable)))
        if (formatSummary.isNotEmpty()) appendLine(context.getString(R.string.report_video_formats, formatSummary))
        appendLine(context.getString(R.string.report_similarity_threshold, s.similarityThreshold))
        appendLine(context.getString(R.string.report_trash_retention, s.trashRetentionDays))
        appendLine(
            context.getString(
                R.string.report_excluded_buckets,
                if (s.excludedBuckets.isEmpty()) {
                    context.getString(R.string.report_none)
                } else {
                    s.excludedBuckets.joinToString()
                }
            )
        )
        appendLine()
        appendLine(context.getString(R.string.report_section_trash))
        appendLine(
            context.getString(
                R.string.report_trash_kept,
                s.trashEntries.size,
                formatBytes(s.trashEntries.sumOf { it.size })
            )
        )
        appendLine()
        appendLine(context.getString(R.string.report_section_delete_log))
        s.deleteLog.take(20).forEach { r ->
            val status = context.getString(
                if (r.success) R.string.delete_log_success else R.string.delete_log_failure
            )
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(r.time))
            appendLine(context.getString(R.string.report_delete_log_item, time, status, r.name, formatBytes(r.size)))
        }
        if (s.deleteLog.isEmpty()) appendLine(context.getString(R.string.report_delete_log_empty))
        appendLine()
        appendLine(context.getString(R.string.report_section_top_groups))
        groups.take(20).forEachIndexed { i, g ->
            val type = context.getString(
                if (g.isExact) R.string.group_filter_exact else R.string.group_filter_similar
            )
            appendLine(context.getString(R.string.report_group_line, i + 1, type, g.items.size, formatSizeSum(g.items)))
            g.items.take(5).forEach { p ->
                val line = if (p.mediaKind == MediaKind.VIDEO) {
                    context.getString(
                        R.string.report_group_item_video,
                        p.name,
                        formatBytes(p.size),
                        context.getString(videoFormatOf(p).labelRes)
                    )
                } else {
                    context.getString(R.string.report_group_item, p.name, formatBytes(p.size))
                }
                appendLine("   $line")
            }
        }
    }
}

internal fun formatSizeSum(items: List<Photo>): String = formatBytes(items.sumOf { it.size })

internal fun PhotoViewModel.buildCleanupCsv(): String {
    val s = _uiState.value
    val groups = visibleGroups(s)
    return buildString {
        appendLine("group_index,type,item_count,media_kind,item_name,size_bytes,blur_score,date_taken,duration_ms,bucket,mime_type,video_format")
        groups.forEachIndexed { index, group ->
            val type = if (group.isExact) "exact" else "similar"
            group.items.forEach { p ->
                val name = p.name.replace("\"", "\"\"")
                val bucket = (p.bucket ?: "").replace("\"", "\"\"")
                val mime = p.mimeType.replace("\"", "\"\"")
                val formatLabel = if (p.mediaKind == MediaKind.VIDEO) {
                    context.getString(videoFormatOf(p).labelRes)
                } else {
                    ""
                }
                appendLine("${index + 1},$type,${group.items.size},${p.mediaKind.name.lowercase()},\"$name\",${p.size},${p.blurScore},${p.dateTaken},${p.durationMs},\"$bucket\",\"$mime\",\"$formatLabel\"")
            }
        }
    }
}
