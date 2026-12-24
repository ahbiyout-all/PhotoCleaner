package com.ahbiyout.photocleaner.ui

import com.ahbiyout.photocleaner.R
import com.ahbiyout.photocleaner.data.VideoFormatFilter

// 필터·정렬·보기 모드 전환 함수 모음 (UiState의 필터 관련 필드만 갱신)

// 순수 상태 전환 함수: JVM 단위 테스트에서 UiState만으로 검증합니다.
internal fun PhotoViewModel.UiState.withExcludeScreenshots(value: Boolean): PhotoViewModel.UiState = copy(
    excludeScreenshots = value,
    screenshotsOnly = if (value) false else screenshotsOnly
)

internal fun PhotoViewModel.UiState.withScreenshotsOnly(value: Boolean): PhotoViewModel.UiState = copy(
    screenshotsOnly = value,
    excludeScreenshots = if (value) false else excludeScreenshots
)

internal fun PhotoViewModel.UiState.withMediaFilter(value: MediaFilter): PhotoViewModel.UiState = copy(
    mediaFilter = value,
    screenshotsOnly = if (value == MediaFilter.VIDEOS) false else screenshotsOnly,
    videoFormatFilter = if (value == MediaFilter.PHOTOS) VideoFormatFilter.ALL else videoFormatFilter,
    sort = if (
        (value != MediaFilter.VIDEOS && sort == SortMode.DURATION_DESC) ||
        (value == MediaFilter.PHOTOS && sort == SortMode.FORMAT_ASC)
    ) {
        SortMode.DATE_DESC
    } else {
        sort
    }
)

internal fun PhotoViewModel.UiState.withShowAllPhotosMode(): PhotoViewModel.UiState = copy(
    showAllPhotos = true,
    mediaFilter = MediaFilter.PHOTOS,
    sort = if (sort == SortMode.DURATION_DESC || sort == SortMode.FORMAT_ASC) SortMode.DATE_DESC else sort
)

internal fun PhotoViewModel.UiState.withShowAllMediaMode(): PhotoViewModel.UiState = copy(
    showAllPhotos = true,
    mediaFilter = MediaFilter.ALL,
    sort = if (sort == SortMode.DURATION_DESC) SortMode.DATE_DESC else sort
)

internal fun PhotoViewModel.UiState.withShowAllVideosMode(): PhotoViewModel.UiState = copy(
    showAllPhotos = true,
    mediaFilter = MediaFilter.VIDEOS,
    screenshotsOnly = false,
    sort = SortMode.DURATION_DESC,
    blurMode = BlurMode.ALL
)

internal fun PhotoViewModel.UiState.withVideoDuplicatesOnly(): PhotoViewModel.UiState = copy(
    mediaFilter = MediaFilter.VIDEOS,
    screenshotsOnly = false,
    showAllPhotos = false,
    groupFilter = GroupFilter.ALL
)

internal fun PhotoViewModel.UiState.withVideoCleanupMode(): PhotoViewModel.UiState = copy(
    mediaFilter = MediaFilter.VIDEOS,
    screenshotsOnly = false,
    showAllPhotos = false,
    groupFilter = GroupFilter.ALL,
    sort = SortMode.DURATION_DESC,
    blurMode = BlurMode.ALL
)

internal fun PhotoViewModel.setQuery(value: String) {
    _uiState.value = _uiState.value.copy(query = value)
}

internal fun PhotoViewModel.setSort(mode: SortMode) {
    _uiState.value = _uiState.value.copy(sort = mode)
}

internal fun PhotoViewModel.setExcludeScreenshots(value: Boolean) {
    _uiState.value = _uiState.value.withExcludeScreenshots(value)
}

internal fun PhotoViewModel.setScreenshotsOnly(value: Boolean) {
    _uiState.value = _uiState.value.withScreenshotsOnly(value)
}

internal fun PhotoViewModel.setShowAllPhotos(value: Boolean) {
    _uiState.value = _uiState.value.copy(showAllPhotos = value)
}

internal fun PhotoViewModel.setBlurMode(value: BlurMode) {
    _uiState.value = _uiState.value.copy(blurMode = value)
}

internal fun PhotoViewModel.setMediaFilter(value: MediaFilter) {
    _uiState.value = _uiState.value.withMediaFilter(value)
}

internal fun PhotoViewModel.showAllPhotosMode() {
    _uiState.value = _uiState.value.withShowAllPhotosMode()
}

internal fun PhotoViewModel.showAllMediaMode() {
    _uiState.value = _uiState.value.withShowAllMediaMode()
}

internal fun PhotoViewModel.showAllVideosMode() {
    _uiState.value = _uiState.value.withShowAllVideosMode()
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
    _uiState.value = _uiState.value.withVideoDuplicatesOnly()
}

internal fun PhotoViewModel.enterVideoCleanupMode() {
    _uiState.value = _uiState.value.withVideoCleanupMode()
}
