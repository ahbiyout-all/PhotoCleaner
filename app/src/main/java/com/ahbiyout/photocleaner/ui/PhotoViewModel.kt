package com.ahbiyout.photocleaner.ui

import android.content.IntentSender
import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ahbiyout.photocleaner.data.DeleteRecord
import com.ahbiyout.photocleaner.data.ExifInfo
import com.ahbiyout.photocleaner.data.GifCreator
import com.ahbiyout.photocleaner.data.Grouping
import com.ahbiyout.photocleaner.data.Mp4Creator
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.PhotoRepository
import com.ahbiyout.photocleaner.data.TrashEntry
import com.ahbiyout.photocleaner.data.TrashRepository
import com.ahbiyout.photocleaner.data.WorkspaceEntry
import com.ahbiyout.photocleaner.data.WorkspaceRepository
import com.ahbiyout.photocleaner.data.VideoFormatFilter
import com.ahbiyout.photocleaner.data.videoFormatOf
import com.ahbiyout.photocleaner.data.videoFormatSortKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class PhotoViewModel(
    internal val repository: PhotoRepository,
    internal val gifCreator: GifCreator,
    internal val mp4Creator: Mp4Creator,
    internal val trashRepository: TrashRepository,
    internal val workspaceRepository: WorkspaceRepository
) : ViewModel() {

    data class UiState(
        val scanning: Boolean = false,
        val progress: Int = 0,
        val total: Int = 0,
        val groups: List<Grouping.PhotoGroup<Photo>> = emptyList(),
        val buckets: List<String> = emptyList(),
        val query: String = "",
        val sort: SortMode = SortMode.DATE_DESC,
        val groupFilter: GroupFilter = GroupFilter.ALL,
        val dateFilter: DateFilter = DateFilter.ALL,
        val sizeFilter: SizeFilter = SizeFilter.ALL,
        val excludeScreenshots: Boolean = false,
        val screenshotsOnly: Boolean = false,
        val videoFormatFilter: VideoFormatFilter = VideoFormatFilter.ALL,
        val blurMode: BlurMode = BlurMode.ALL,
        val mediaFilter: MediaFilter = MediaFilter.ALL,
        val showAllPhotos: Boolean = false,
        val allPhotos: List<Photo> = emptyList(),
        val scanStage: String = "",
        val makingGif: Boolean = false,
        val gifProgress: Int = 0,
        val gifTotal: Int = 0,
        val gifReady: Int = 0,
        val makingVideo: Boolean = false,
        val videoProgress: Int = 0,
        val videoTotal: Int = 0,
        val videoReady: Int = 0,
        val bucket: String? = null,
        val deleteLog: List<DeleteRecord> = emptyList(),
        val trashEntries: List<TrashEntry> = emptyList(),
        val movingToTrash: Boolean = false,
        val trashProgress: Int = 0,
        val trashTotal: Int = 0,
        val workspaceEntries: List<WorkspaceEntry> = emptyList(),
        val copyingToWorkspace: Boolean = false,
        val workspaceProgress: Int = 0,
        val workspaceTotal: Int = 0,
        val workspaceReady: Int = 0,
        val workspaceMessage: String? = null,
        val resetSignal: Int = 0,
        val similarityThreshold: Int = 5,
        val trashRetentionDays: Int = 30,
        val includeVideos: Boolean = false,
        val controlsExpanded: Boolean = false,
        val excludedBuckets: Set<String> = emptySet(),
        val lastTrashBatchCount: Int = 0,
        val needsRescan: Boolean = false,
        val partialAccess: Boolean = false,
        val message: String? = null
    )

    internal val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    internal val _deleteRequest = MutableSharedFlow<IntentSender>(extraBufferCapacity = 1)
    val deleteRequest: SharedFlow<IntentSender> = _deleteRequest.asSharedFlow()

    internal var pendingDelete: List<Photo> = emptyList()
    internal var pendingTrashEntries: List<TrashEntry> = emptyList()
    internal var lastCommittedTrashEntries: List<TrashEntry> = emptyList()
    private var scanJob: Job? = null
    internal var workspaceCopyJob: Job? = null
    internal var creationJob: Job? = null

    init {
        viewModelScope.launch {
            repository.deleteLog.collect { log ->
                _uiState.value = _uiState.value.copy(deleteLog = log)
            }
        }
        viewModelScope.launch {
            runCatching { trashRepository.initialize() }
            trashRepository.entries.collect { entries ->
                _uiState.value = _uiState.value.copy(trashEntries = entries)
            }
        }
        viewModelScope.launch {
            runCatching { workspaceRepository.initialize() }
            workspaceRepository.entries.collect { entries ->
                _uiState.value = _uiState.value.copy(workspaceEntries = entries)
            }
        }
        viewModelScope.launch {
            repository.settings.collect { settings ->
                val current = _uiState.value
                val changed = settings.similarityThreshold != current.similarityThreshold ||
                    settings.trashRetentionDays != current.trashRetentionDays ||
                    settings.includeVideos != current.includeVideos
                _uiState.value = _uiState.value.copy(
                    similarityThreshold = settings.similarityThreshold,
                    trashRetentionDays = settings.trashRetentionDays,
                    includeVideos = settings.includeVideos,
                    controlsExpanded = settings.controlsExpanded
                )
                if (changed && current.allPhotos.isNotEmpty() && !current.scanning) {
                    regroupAll()
                }
            }
        }
        viewModelScope.launch {
            repository.excludedBuckets.collect { buckets ->
                _uiState.value = _uiState.value.copy(excludedBuckets = buckets)
            }
        }
    }

    fun scan() {
        if (_uiState.value.scanning) return
        _uiState.value = _uiState.value.copy(scanning = true, message = null, scanStage = "준비 중…", needsRescan = false)
        scanJob = viewModelScope.launch {
            try {
                trashRepository.initialize()
                val startedAt = System.currentTimeMillis()
                val result = repository.load(
                    onProgress = { done, total ->
                        _uiState.value = _uiState.value.copy(progress = done, total = total)
                    },
                    onStage = { stage ->
                        _uiState.value = _uiState.value.copy(scanStage = stage)
                    },
                    includeVideos = _uiState.value.includeVideos
                )
                val photos = result.photos
                val threshold = _uiState.value.similarityThreshold
        val groups = groupPhotos(photos, threshold)
                val reclaimable = Grouping.reclaimableBytes(groups) { it.size }
                _uiState.value = _uiState.value.copy(
                    scanning = false,
                    progress = photos.size,
                    total = photos.size,
                    groups = groups,
                    allPhotos = photos,
                    scanStage = "",
                    buckets = photos.mapNotNull { it.bucket }.distinct().sorted().take(20),
                    message = if (photos.isEmpty()) {
                        "미디어를 찾지 못했습니다."
                    } else {
                        val photoCount = photos.count { it.mediaKind == MediaKind.IMAGE }
                        val videoCount = photos.count { it.mediaKind == MediaKind.VIDEO }
                        val mediaSummary = if (videoCount > 0) "사진 ${photoCount}장·동영상 ${videoCount}개" else "사진 ${photoCount}장"
                        "총 ${photos.size}개 분석($mediaSummary) · ${groups.size}개 그룹 발견 · " +
                            "%.1f초".format((System.currentTimeMillis() - startedAt) / 1000.0) +
                            " · 캐시 ${result.cacheHits}개 재사용" +
                            " · 유사도 ${threshold}" +
                            " · 아낄 용량 ${formatBytes(reclaimable)}" +
                            if (_uiState.value.partialAccess) " · 일부 항목만 접근 허용됨" else ""
                    }
                )
            } catch (e: CancellationException) {
                _uiState.value = _uiState.value.copy(
                    scanning = false,
                    scanStage = "",
                    message = "스캔을 취소했습니다."
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    scanning = false,
                    scanStage = "",
                    message = "스캔 중 오류가 발생했습니다: ${e.message}"
                )
            } finally {
                scanJob = null
            }
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
    }

    fun setPartialAccess(value: Boolean) {
        _uiState.value = _uiState.value.copy(partialAccess = value)
    }

    suspend fun exifFor(photo: Photo): ExifInfo = repository.exifFor(photo.uri)

    fun setQuery(value: String) {
        _uiState.value = _uiState.value.copy(query = value)
    }

    fun setSort(mode: SortMode) {
        _uiState.value = _uiState.value.copy(sort = mode)
    }

    fun setExcludeScreenshots(value: Boolean) {
        _uiState.value = _uiState.value.copy(
            excludeScreenshots = value,
            screenshotsOnly = if (value) false else _uiState.value.screenshotsOnly
        )
    }

    fun setScreenshotsOnly(value: Boolean) {
        _uiState.value = _uiState.value.copy(
            screenshotsOnly = value,
            excludeScreenshots = if (value) false else _uiState.value.excludeScreenshots
        )
    }

    fun setShowAllPhotos(value: Boolean) {
        _uiState.value = _uiState.value.copy(showAllPhotos = value)
    }

    fun setBlurMode(value: BlurMode) {
        _uiState.value = _uiState.value.copy(blurMode = value)
    }

    fun setMediaFilter(value: MediaFilter) {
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

    fun showAllPhotosMode() {
        val s = _uiState.value
        _uiState.value = s.copy(
            showAllPhotos = true,
            mediaFilter = MediaFilter.PHOTOS,
            sort = if (s.sort == SortMode.DURATION_DESC || s.sort == SortMode.FORMAT_ASC) SortMode.DATE_DESC else s.sort
        )
    }

    fun showAllMediaMode() {
        val s = _uiState.value
        _uiState.value = s.copy(
            showAllPhotos = true,
            mediaFilter = MediaFilter.ALL,
            sort = if (s.sort == SortMode.DURATION_DESC) SortMode.DATE_DESC else s.sort
        )
    }

    fun showAllVideosMode() {
        _uiState.value = _uiState.value.copy(
            showAllPhotos = true,
            mediaFilter = MediaFilter.VIDEOS,
            screenshotsOnly = false,
            sort = SortMode.DURATION_DESC,
            blurMode = BlurMode.ALL
        )
    }

    fun showGroupMode() {
        _uiState.value = _uiState.value.copy(showAllPhotos = false)
    }

    fun clearFiltersForAllView() {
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
            message = "필터를 해제했습니다."
        )
    }

    fun showVideoDuplicatesOnly() {
        _uiState.value = _uiState.value.copy(
            mediaFilter = MediaFilter.VIDEOS,
            screenshotsOnly = false,
            showAllPhotos = false,
            groupFilter = GroupFilter.ALL
        )
    }

    fun enterVideoCleanupMode() {
        _uiState.value = _uiState.value.copy(
            mediaFilter = MediaFilter.VIDEOS,
            screenshotsOnly = false,
            showAllPhotos = false,
            groupFilter = GroupFilter.ALL,
            sort = SortMode.DURATION_DESC,
            blurMode = BlurMode.ALL
        )
    }

    fun setControlsExpanded(value: Boolean) {
        // 토글은 즉시 반영하고, 선택은 다음 실행에도 유지되도록 저장합니다.
        _uiState.value = _uiState.value.copy(controlsExpanded = value)
        viewModelScope.launch { repository.setControlsExpanded(value) }
    }

    fun setIncludeVideos(value: Boolean) {
        viewModelScope.launch {
            repository.setIncludeVideos(value)
            _uiState.value = _uiState.value.copy(
                needsRescan = _uiState.value.allPhotos.isNotEmpty(),
                message = if (value) "동영상 포함 스캔이 켜졌습니다. 다시 스캔하면 동영상이 포함됩니다."
                else "동영상 포함 스캔이 꺼졌습니다. 다시 스캔하면 사진만 표시됩니다."
            )
        }
    }

    fun setVideoFormatFilter(value: VideoFormatFilter) {
        val s = _uiState.value
        _uiState.value = s.copy(
            videoFormatFilter = value,
            // 특정 형식 선택 시 사진만 모드와 충돌하지 않게 동영상 보기로 맞춤
            mediaFilter = if (value != VideoFormatFilter.ALL && s.mediaFilter == MediaFilter.PHOTOS) {
                MediaFilter.VIDEOS
            } else {
                s.mediaFilter
            }
        )
    }

    fun setSizeFilter(value: SizeFilter) {
        _uiState.value = _uiState.value.copy(sizeFilter = value)
    }

    fun setDateFilter(filter: DateFilter) {
        _uiState.value = _uiState.value.copy(dateFilter = filter)
    }

    fun setGroupFilter(filter: GroupFilter) {
        _uiState.value = _uiState.value.copy(groupFilter = filter)
    }
    fun setBucket(bucket: String?) {
        _uiState.value = _uiState.value.copy(bucket = bucket)
    }

    fun setSimilarityThreshold(value: Int) {
        viewModelScope.launch { repository.setSimilarityThreshold(value.coerceIn(1, 20)) }
    }

    fun setTrashRetentionDays(value: Int) {
        viewModelScope.launch { repository.setTrashRetentionDays(value) }
    }

    fun toggleExcludedBucket(bucket: String) {
        val current = _uiState.value.excludedBuckets
        val next = if (bucket in current) current - bucket else current + bucket
        viewModelScope.launch { repository.setExcludedBuckets(next) }
    }

    fun clearExcludedBuckets() {
        viewModelScope.launch { repository.setExcludedBuckets(emptySet()) }
    }


    fun visibleGroups(state: UiState = _uiState.value): List<Grouping.PhotoGroup<Photo>> = filterGroups(state)

    fun visiblePhotos(state: UiState = _uiState.value): List<Photo> = filterPhotos(state)

    fun recommendedToDeleteForVisibleGroups(): List<Photo> = recommendedToDelete(visibleGroups())

    fun pickBestPhoto(items: List<Photo>): Photo? = items.maxByOrNull { photoScore(it) }

    private fun regroupAll() {
        val photos = _uiState.value.allPhotos
        if (photos.isEmpty()) return
        _uiState.value = _uiState.value.copy(
            groups = groupPhotos(photos, _uiState.value.similarityThreshold)
        )
    }

    fun resetFilters() {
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
            showAllPhotos = false,
            bucket = null,
            resetSignal = _uiState.value.resetSignal + 1,
            message = "필터와 선택을 초기화했습니다."
        )
    }

    fun clearScanResults() {
        if (_uiState.value.scanning) return
        _uiState.value = _uiState.value.copy(
            groups = emptyList(),
            allPhotos = emptyList(),
            buckets = emptyList(),
            progress = 0,
            total = 0,
            scanStage = "",
            message = "스캔 결과를 초기화했습니다."
        )
    }

    fun clearCache() {
        if (_uiState.value.scanning) return
        viewModelScope.launch {
            repository.clearCache()
            _uiState.value = _uiState.value.copy(message = "스캔 캐시를 초기화했습니다. 다음 스캔에서 다시 분석합니다.")
        }
    }

    fun clearLog() {
        viewModelScope.launch {
            repository.clearLog()
            _uiState.value = _uiState.value.copy(message = "삭제 기록을 초기화했습니다.")
        }
    }

}
