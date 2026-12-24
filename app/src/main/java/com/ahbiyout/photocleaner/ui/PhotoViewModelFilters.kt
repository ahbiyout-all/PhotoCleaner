package com.ahbiyout.photocleaner.ui

import com.ahbiyout.photocleaner.R
import com.ahbiyout.photocleaner.data.VideoFormatFilter

// 필터·정렬·보기 모드 전환 함수 모음 (UiState의 필터 관련 필드만 갱신)

internal fun PhotoViewModel.setQuery(value: String) {
    _uiState.value = _uiState.value.copy(query = value)
}

internal fun PhotoViewModel.setSort(mode: SortMode) {
    _uiState.value = _uiState.value.copy(sort = mode)
}

internal fun PhotoViewModel.setExcludeScreenshots(value: Boolean) {
    _uiState.value = _uiState.value.copy(
        excludeScreenshots = value,
        screenshotsOnly = if (value) false else _uiState.value.screenshotsOnly
    )
}

internal fun PhotoViewModel.setScreenshotsOnly(value: Boolean) {
    _uiState.value = _uiState.value.copy(
        screenshotsOnly = value,
        excludeScreenshots = if (value) false else _uiState.value.excludeScreenshots
    )
}

internal fun PhotoViewModel.setShowAllPhotos(value: Boolean) {
    _uiState.value = _uiState.value.copy(showAllPhotos = value)
}

internal fun PhotoViewModel.setBlurMode(value: BlurMode) {
    _uiState.value = _uiState.value.copy(blurMode = value)
}

internal fun PhotoViewModel.setMediaFilter(value: MediaFilter) {
    val s = _uiState.value
    _uiState.value = s.copy(
        mediaFilter = value,
        screenshotsOnly = if (value == MediaFilter.VIDEOS) false else s.screenshotsOnly,
        videoFormatFilter = if (value == MediaFilter.PHOTOS) VideoFormatFilter.ALL else s.videoFormatFilter,
        sort = if (
            (value != MediaFilter.VIDEOS && s.sort == SortMode.DURATION_DESC) ||
            (value == MediaFilter.PHOTOS && s.sort == SortMode.FORMAT_ASC)
        ) {
            SortMode.DATE_DESC
        } else {
            s.sort
        }
    )
}

internal fun PhotoViewModel.showAllPhotosMode() {
    val s = _uiState.value
    _uiState.value = s.copy(
        showAllPhotos = true,
        mediaFilter = MediaFilter.PHOTOS,
        sort = if (s.sort == SortMode.DURATION_DESC || s.sort == SortMode.FORMAT_ASC) SortMode.DATE_DESC else s.sort
    )
}

internal fun PhotoViewModel.showAllMediaMode() {
    val s = _uiState.value
    _uiState.value = s.copy(
        showAllPhotos = true,
        mediaFilter = MediaFilter.ALL,
        sort = if (s.sort == SortMode.DURATION_DESC) SortMode.DATE_DESC else s.sort
    )
}

internal fun PhotoViewModel.showAllVideosMode() {
    _uiState.value = _uiState.value.copy(
        showAllPhotos = true,
        mediaFilter = MediaFilter.VIDEOS,
        screenshotsOnly = false,
        sort = SortMode.DURATION_DESC,
        blurMode = BlurMode.ALL
    )
}

internal fun PhotoViewModel.showGroupMode() {
    _uiState.value = _uiState.value.copy(showAllPhotos = false)
}

internal fun PhotoViewModel.clearFiltersForAllView() {
    _uiState.value = _uiState.value.copy(
        query = "",
        sort = SortMode.DATE_DESC,
        groupFilter = GroupFilter.ALL,
        dateFilter = DateFilter.ALL,
        sizeFilter = SizeFilter.ALL,
        excludeScreenshots = false,
        screenshotsOnly = false,
        videoFormatFilter = VideoFormatFilter.ALL,
        blurMode = BlurMode.ALL,
        bucket = null,
        message = context.getString(R.string.msg_filters_cleared)
    )
}

internal fun PhotoViewModel.showVideoDuplicatesOnly() {
    _uiState.value = _uiState.value.copy(
        mediaFilter = MediaFilter.VIDEOS,
        screenshotsOnly = false,
        showAllPhotos = false,
        groupFilter = GroupFilter.ALL
    )
}

internal fun PhotoViewModel.enterVideoCleanupMode() {
    _uiState.value = _uiState.value.copy(
        mediaFilter = MediaFilter.VIDEOS,
        screenshotsOnly = false,
        showAllPhotos = false,
        groupFilter = GroupFilter.ALL,
        sort = SortMode.DURATION_DESC,
        blurMode = BlurMode.ALL
    )
}
