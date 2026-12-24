package com.ahbiyout.photocleaner.ui

import android.content.Context
import com.ahbiyout.photocleaner.R
import com.ahbiyout.photocleaner.data.Grouping
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.VideoFormatFilter
import com.ahbiyout.photocleaner.data.videoFormatOf
import com.ahbiyout.photocleaner.data.videoFormatSortKey

internal fun photoScore(photo: Photo): Double {
    val resolution = (photo.width.toLong() * photo.height.toLong()).coerceAtLeast(1L).toDouble()
    return if (photo.mediaKind == MediaKind.VIDEO) {
        photo.durationMs.toDouble() * 1000.0 + photo.size.toDouble() + resolution
    } else {
        // 크기(품질 프록시) + 해상도 + 선명도(흐림 점수)를 함께 고려.
        // 비슷한 용량의 연속 촬영본에서는 흐린 사진보다 선명한 사진을 남기도록 한다.
        val sharpness = if (photo.blurScore >= 0) photo.blurScore * 20.0 else 0.0
        photo.size.toDouble() + resolution * 0.05 + sharpness
    }
}

internal fun groupPhotos(items: List<Photo>, similarityThreshold: Int): List<Grouping.PhotoGroup<Photo>> {
    return Grouping.group(
        items = items,
        id = { it.id },
        sha256 = { it.sha256 },
        dHash = { it.dHash },
        similarityThreshold = similarityThreshold,
        extraDHashes = { p ->
            if (p.mediaKind == MediaKind.VIDEO) longArrayOf(p.dHash2, p.dHash3, p.dHash4, p.dHash5).filter { it != 0L }.toLongArray()
            else LongArray(0)
        },
        durationMs = { if (it.mediaKind == MediaKind.VIDEO) it.durationMs else 0L }
    )
}

internal fun filterGroups(state: PhotoViewModel.UiState, context: Context): List<Grouping.PhotoGroup<Photo>> {
    val query = state.query.trim()
    return state.groups.mapNotNull { group ->
        when (state.groupFilter) {
            GroupFilter.EXACT -> if (!group.isExact) return@mapNotNull null
            GroupFilter.SIMILAR -> if (group.isExact) return@mapNotNull null
            GroupFilter.ALL -> Unit
        }
        val cutoff = state.dateFilter.days?.let {
            System.currentTimeMillis() - it * 24 * 60 * 60 * 1000L
        }
        val items = group.items.filter { photo ->
            val bucketExcluded = photo.bucket != null && photo.bucket in state.excludedBuckets && state.bucket != photo.bucket
            !bucketExcluded &&
            (state.bucket == null || photo.bucket == state.bucket) &&
                matchesMedia(photo, state.mediaFilter) &&
                (!state.excludeScreenshots || !Grouping.isScreenshot(photo.name, photo.bucket)) &&
                (!state.screenshotsOnly || Grouping.isScreenshot(photo.name, photo.bucket)) &&
                matchesVideoFormat(photo, state.videoFormatFilter) &&
                matchesBlur(photo, state.blurMode) &&
                (photo.size >= state.sizeFilter.minBytes) &&
                (cutoff == null || photo.dateTaken >= cutoff) &&
                matchesQuery(photo, query, context)
        }
        val minSize = if (state.blurMode == BlurMode.BLURRY_ONLY) 1 else 2
        if (items.size < minSize) return@mapNotNull null
        group.copy(items = sortItems(items, state.sort, state.blurMode == BlurMode.BLURRY_ONLY))
    }.sortedWith(groupComparator(state.sort, state.blurMode == BlurMode.BLURRY_ONLY))
}

internal fun filterPhotos(state: PhotoViewModel.UiState, context: Context): List<Photo> {
    val query = state.query.trim()
    val cutoff = state.dateFilter.days?.let {
        System.currentTimeMillis() - it * 24 * 60 * 60 * 1000L
    }
    val filtered = state.allPhotos.filter { photo ->
        val bucketExcluded = photo.bucket != null && photo.bucket in state.excludedBuckets && state.bucket != photo.bucket
        !bucketExcluded &&
        (state.bucket == null || photo.bucket == state.bucket) &&
            matchesMedia(photo, state.mediaFilter) &&
            (cutoff == null || photo.dateTaken >= cutoff) &&
            (!state.excludeScreenshots || !Grouping.isScreenshot(photo.name, photo.bucket)) &&
            (!state.screenshotsOnly || Grouping.isScreenshot(photo.name, photo.bucket)) &&
            matchesVideoFormat(photo, state.videoFormatFilter) &&
            matchesBlur(photo, state.blurMode) &&
            (photo.size >= state.sizeFilter.minBytes) &&
            matchesQuery(photo, query, context)
    }
    if (state.blurMode == BlurMode.BLURRY_ONLY) {
        return filtered.sortedBy { it.blurScore }
    }
    return when (state.sort) {
        SortMode.DATE_DESC -> filtered.sortedByDescending { it.dateTaken }
        SortMode.SIZE_DESC -> filtered.sortedByDescending { it.size }
        SortMode.DURATION_DESC -> filtered.sortedByDescending { it.durationMs }
        SortMode.NAME_ASC -> filtered.sortedBy { it.name.lowercase() }
        SortMode.FORMAT_ASC -> filtered.sortedWith(
            compareBy<Photo> { videoFormatSortKey(it) }.thenByDescending { it.dateTaken }
        )
    }
}

internal fun matchesQuery(photo: Photo, query: String, context: Context): Boolean {
    if (query.isEmpty()) return true
    if (photo.name.contains(query, ignoreCase = true)) return true
    if (photo.mimeType.contains(query, ignoreCase = true)) return true
    val label = context.getString(
        if (photo.mediaKind == MediaKind.VIDEO) videoFormatOf(photo).labelRes else R.string.media_image
    )
    return label.contains(query, ignoreCase = true)
}

internal fun matchesVideoFormat(photo: Photo, filter: VideoFormatFilter): Boolean = when (filter) {
    VideoFormatFilter.ALL -> true
    else -> photo.mediaKind == MediaKind.VIDEO && videoFormatOf(photo) == filter
}

internal fun matchesBlur(photo: Photo, mode: BlurMode): Boolean = when (mode) {
    BlurMode.ALL -> true
    BlurMode.BLURRY_ONLY -> photo.mediaKind == MediaKind.IMAGE && photo.blurScore >= 0 && photo.blurScore < BLUR_THRESHOLD
    BlurMode.SHARP_ONLY -> photo.mediaKind == MediaKind.IMAGE && (photo.blurScore < 0 || photo.blurScore >= BLUR_THRESHOLD)
}

internal fun matchesMedia(photo: Photo, filter: MediaFilter): Boolean = when (filter) {
    MediaFilter.ALL -> true
    MediaFilter.PHOTOS -> photo.mediaKind == MediaKind.IMAGE
    MediaFilter.VIDEOS -> photo.mediaKind == MediaKind.VIDEO
}

internal fun recommendedToDelete(groups: List<Grouping.PhotoGroup<Photo>>): List<Photo> {
    return groups.flatMap { group ->
        val best = group.items.maxByOrNull { photoScore(it) } ?: return@flatMap emptyList()
        group.items.filter { it.id != best.id }
    }.distinctBy { it.id }
}

internal fun sortItems(items: List<Photo>, sort: SortMode, blurOnly: Boolean = false): List<Photo> {
    if (blurOnly) return items.sortedBy { it.blurScore }
    return when (sort) {
        SortMode.DATE_DESC -> items.sortedByDescending { it.dateTaken }
        SortMode.SIZE_DESC -> items.sortedByDescending { it.size }
        SortMode.DURATION_DESC -> items.sortedByDescending { it.durationMs }
        SortMode.NAME_ASC -> items.sortedBy { it.name.lowercase() }
        SortMode.FORMAT_ASC -> items.sortedWith(
            compareBy<Photo> { videoFormatSortKey(it) }.thenByDescending { it.dateTaken }
        )
    }
}

internal fun groupComparator(sort: SortMode, blurOnly: Boolean = false): Comparator<Grouping.PhotoGroup<Photo>> {
    if (blurOnly) {
        return compareBy<Grouping.PhotoGroup<Photo>> { group ->
            group.items.minOfOrNull { it.blurScore } ?: Double.MAX_VALUE
        }
    }
    return when (sort) {
        SortMode.DATE_DESC -> compareByDescending<Grouping.PhotoGroup<Photo>> { group ->
            group.items.maxOfOrNull { it.dateTaken } ?: 0L
        }
        SortMode.SIZE_DESC -> compareByDescending<Grouping.PhotoGroup<Photo>> { group ->
            group.items.sumOf { it.size }
        }
        SortMode.DURATION_DESC -> compareByDescending<Grouping.PhotoGroup<Photo>> { group ->
            group.items.maxOfOrNull { it.durationMs } ?: 0L
        }
        SortMode.NAME_ASC -> compareBy<Grouping.PhotoGroup<Photo>> { group ->
            group.items.firstOrNull()?.name?.lowercase() ?: ""
        }
        SortMode.FORMAT_ASC -> compareBy<Grouping.PhotoGroup<Photo>> { group ->
            group.items.minOfOrNull { videoFormatSortKey(it) } ?: Int.MAX_VALUE
        }.thenByDescending { group ->
            group.items.maxOfOrNull { it.dateTaken } ?: 0L
        }
    }
}

