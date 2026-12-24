package com.ahbiyout.photocleaner.ui

import com.ahbiyout.photocleaner.data.VideoFormatFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoViewModelFiltersTest {

    @Test
    fun mediaFilterPhotosClearsVideoFormatAndFormatSort() {
        val start = PhotoViewModel.UiState(
            sort = SortMode.FORMAT_ASC,
            videoFormatFilter = VideoFormatFilter.MP4,
            screenshotsOnly = true
        )
        val result = start.withMediaFilter(MediaFilter.PHOTOS)

        assertEquals(MediaFilter.PHOTOS, result.mediaFilter)
        assertEquals(VideoFormatFilter.ALL, result.videoFormatFilter)
        assertEquals(SortMode.DATE_DESC, result.sort)
        assertTrue(result.screenshotsOnly)
    }

    @Test
    fun mediaFilterPhotosResetsDurationSort() {
        val result = PhotoViewModel.UiState(sort = SortMode.DURATION_DESC).withMediaFilter(MediaFilter.PHOTOS)
        assertEquals(SortMode.DATE_DESC, result.sort)
    }

    @Test
    fun mediaFilterVideosClearsScreenshotsOnlyAndKeepsDurationSort() {
        val start = PhotoViewModel.UiState(
            sort = SortMode.DURATION_DESC,
            videoFormatFilter = VideoFormatFilter.MOV,
            screenshotsOnly = true
        )
        val result = start.withMediaFilter(MediaFilter.VIDEOS)

        assertEquals(MediaFilter.VIDEOS, result.mediaFilter)
        assertFalse(result.screenshotsOnly)
        assertEquals(SortMode.DURATION_DESC, result.sort)
        assertEquals(VideoFormatFilter.MOV, result.videoFormatFilter)
    }

    @Test
    fun switchingFromVideosToAllResetsDurationSort() {
        val start = PhotoViewModel.UiState(
            mediaFilter = MediaFilter.VIDEOS,
            sort = SortMode.DURATION_DESC,
            screenshotsOnly = true
        )
        val result = start.withMediaFilter(MediaFilter.ALL)

        assertEquals(MediaFilter.ALL, result.mediaFilter)
        assertEquals(SortMode.DATE_DESC, result.sort)
        assertTrue(result.screenshotsOnly)
    }

    @Test
    fun screenshotTogglesAreMutuallyExclusive() {
        val excluded = PhotoViewModel.UiState().withScreenshotsOnly(true).withExcludeScreenshots(true)
        assertTrue(excluded.excludeScreenshots)
        assertFalse(excluded.screenshotsOnly)

        val only = excluded.withScreenshotsOnly(true)
        assertTrue(only.screenshotsOnly)
        assertFalse(only.excludeScreenshots)

        val excludeOff = excluded.withExcludeScreenshots(false)
        assertFalse(excludeOff.excludeScreenshots)
        assertFalse(excludeOff.screenshotsOnly)

        val onlyStill = only.withExcludeScreenshots(false)
        assertFalse(onlyStill.excludeScreenshots)
        assertTrue(onlyStill.screenshotsOnly)
    }

    @Test
    fun showAllPhotosModeSetsPhotoFilterAndResetsVideoSorts() {
        val duration = PhotoViewModel.UiState(sort = SortMode.DURATION_DESC).withShowAllPhotosMode()
        assertTrue(duration.showAllPhotos)
        assertEquals(MediaFilter.PHOTOS, duration.mediaFilter)
        assertEquals(SortMode.DATE_DESC, duration.sort)

        val format = PhotoViewModel.UiState(sort = SortMode.FORMAT_ASC).withShowAllPhotosMode()
        assertEquals(SortMode.DATE_DESC, format.sort)

        val name = PhotoViewModel.UiState(sort = SortMode.NAME_ASC).withShowAllPhotosMode()
        assertEquals(SortMode.NAME_ASC, name.sort)
    }

    @Test
    fun showAllMediaModeResetsOnlyDurationSort() {
        val duration = PhotoViewModel.UiState(sort = SortMode.DURATION_DESC).withShowAllMediaMode()
        assertTrue(duration.showAllPhotos)
        assertEquals(MediaFilter.ALL, duration.mediaFilter)
        assertEquals(SortMode.DATE_DESC, duration.sort)

        val format = PhotoViewModel.UiState(sort = SortMode.FORMAT_ASC).withShowAllMediaMode()
        assertEquals(SortMode.FORMAT_ASC, format.sort)
    }

    @Test
    fun showAllVideosModeAppliesVideoDefaults() {
        val start = PhotoViewModel.UiState(
            sort = SortMode.NAME_ASC,
            blurMode = BlurMode.BLURRY_ONLY,
            screenshotsOnly = true,
            videoFormatFilter = VideoFormatFilter.MKV
        )
        val result = start.withShowAllVideosMode()

        assertTrue(result.showAllPhotos)
        assertEquals(MediaFilter.VIDEOS, result.mediaFilter)
        assertFalse(result.screenshotsOnly)
        assertEquals(SortMode.DURATION_DESC, result.sort)
        assertEquals(BlurMode.ALL, result.blurMode)
        assertEquals(VideoFormatFilter.MKV, result.videoFormatFilter)
    }

    @Test
    fun videoDuplicatesOnlyAndCleanupModesKeepGroupedListBehavior() {
        val start = PhotoViewModel.UiState(showAllPhotos = true, groupFilter = GroupFilter.EXACT, blurMode = BlurMode.BLURRY_ONLY)

        val duplicates = start.withVideoDuplicatesOnly()
        assertEquals(MediaFilter.VIDEOS, duplicates.mediaFilter)
        assertFalse(duplicates.showAllPhotos)
        assertFalse(duplicates.screenshotsOnly)
        assertEquals(GroupFilter.ALL, duplicates.groupFilter)
        assertEquals(BlurMode.BLURRY_ONLY, duplicates.blurMode)

        val cleanup = start.withVideoCleanupMode()
        assertEquals(MediaFilter.VIDEOS, cleanup.mediaFilter)
        assertFalse(cleanup.showAllPhotos)
        assertFalse(cleanup.screenshotsOnly)
        assertEquals(GroupFilter.ALL, cleanup.groupFilter)
        assertEquals(SortMode.DURATION_DESC, cleanup.sort)
        assertEquals(BlurMode.ALL, cleanup.blurMode)
    }
}
