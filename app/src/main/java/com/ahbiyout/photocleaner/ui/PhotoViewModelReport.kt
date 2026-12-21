package com.ahbiyout.photocleaner.ui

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
    val now = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
    return buildString {
        appendLine("PhotoCleaner 정리 리포트")
        appendLine("생성 시각: $now")
        appendLine()
        appendLine("[스캔]")
        val videos = s.allPhotos.filter { it.mediaKind == MediaKind.VIDEO }
        val formatSummary = videos.groupingBy { videoFormatOf(it).label }.eachCount()
            .entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value}" }
        appendLine("전체 미디어: ${s.allPhotos.size} (사진 ${s.allPhotos.size - videos.size}, 동영상 ${videos.size})")
        appendLine("보이는 그룹: ${groups.size}")
        appendLine("예상 절약 용량: ${formatBytes(reclaimable)}")
        if (formatSummary.isNotEmpty()) appendLine("동영상 형식: $formatSummary")
        appendLine("유사도 임계값: ${s.similarityThreshold}")
        appendLine("휴지통 보관 기간: ${s.trashRetentionDays}일")
        appendLine("제외 앨범: ${if (s.excludedBuckets.isEmpty()) "(없음)" else s.excludedBuckets.joinToString()}")
        appendLine()
        appendLine("[휴지통]")
        appendLine("보관 중: ${s.trashEntries.size}장 / ${formatBytes(s.trashEntries.sumOf { it.size })}")
        appendLine()
        appendLine("[삭제 기록 최근 20건]")
        s.deleteLog.take(20).forEach { r ->
            val status = if (r.success) "성공" else "실패"
            val time = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(r.time))
            appendLine("- $time [$status] ${r.name} (${formatBytes(r.size)})")
        }
        if (s.deleteLog.isEmpty()) appendLine("- (없음)")
        appendLine()
        appendLine("[그룹 상위 20개]")
        groups.take(20).forEachIndexed { i, g ->
            val type = if (g.isExact) "완전중복" else "유사"
            appendLine("${i + 1}. [$type] ${g.items.size}장 / ${formatSizeSum(g.items)}")
            g.items.take(5).forEach { p ->
                val fmt = if (p.mediaKind == MediaKind.VIDEO) " · ${videoFormatOf(p).label}" else ""
                appendLine("   - ${p.name} (${formatBytes(p.size)}$fmt)")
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
                val formatLabel = if (p.mediaKind == MediaKind.VIDEO) videoFormatOf(p).label else ""
                appendLine("${index + 1},$type,${group.items.size},${p.mediaKind.name.lowercase()},\"$name\",${p.size},${p.blurScore},${p.dateTaken},${p.durationMs},\"$bucket\",\"$mime\",\"$formatLabel\"")
            }
        }
    }
}

