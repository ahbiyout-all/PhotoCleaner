package com.ahbiyout.photocleaner.ui

import android.content.Context
import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ahbiyout.photocleaner.R
import com.ahbiyout.photocleaner.data.DeleteRecord
import com.ahbiyout.photocleaner.data.ExifInfo
import com.ahbiyout.photocleaner.data.GifCreator
import com.ahbiyout.photocleaner.data.Grouping
import com.ahbiyout.photocleaner.data.IssueRecord
import com.ahbiyout.photocleaner.data.Mp4Creator
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.MetadataEditor
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.PhotoRepository
import com.ahbiyout.photocleaner.data.TrashEntry
import com.ahbiyout.photocleaner.data.TrashRepository
import com.ahbiyout.photocleaner.data.WorkspaceEntry
import com.ahbiyout.photocleaner.data.WorkspaceRepository
import com.ahbiyout.photocleaner.data.VideoFormatFilter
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
    internal val workspaceRepository: WorkspaceRepository,
    internal val metadataEditor: MetadataEditor,
    internal val context: Context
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
        val issueLog: List<IssueRecord> = emptyList(),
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
        val metadataBusy: Boolean = false,
        val metadataProgress: Int = 0,
        val metadataTotal: Int = 0,
        val metadataReady: Int = 0,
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
    internal var metadataJob: Job? = null

    init {
        viewModelScope.launch {
            repository.deleteLog.collect { log ->
                _uiState.value = _uiState.value.copy(deleteLog = log)
            }
        }
        viewModelScope.launch {
            repository.issueLog.collect { log ->
                _uiState.value = _uiState.value.copy(issueLog = log)
            }
        }
        viewModelScope.launch {
            try {
                trashRepository.initialize()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                repository.recordIssue(context.getString(R.string.scope_trash), e)
            }
            trashRepository.entries.collect { entries ->
                _uiState.value = _uiState.value.copy(trashEntries = entries)
            }
        }
        viewModelScope.launch {
            try {
                workspaceRepository.initialize()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                repository.recordIssue(context.getString(R.string.scope_workspace), e)
            }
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
        _uiState.value = _uiState.value.copy(scanning = true, message = null, scanStage = context.getString(R.string.scan_preparing), needsRescan = false)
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
                        context.getString(R.string.msg_scan_empty)
                    } else {
                        val photoCount = photos.count { it.mediaKind == MediaKind.IMAGE }
                        val videoCount = photos.count { it.mediaKind == MediaKind.VIDEO }
                        val mediaSummary = if (videoCount > 0) {
                            context.getString(R.string.msg_scan_media_summary_videos, photoCount, videoCount)
                        } else {
                            context.getString(R.string.msg_scan_media_summary_photos, photoCount)
                        }
                        val partialSuffix = if (_uiState.value.partialAccess) {
                            " · " + context.getString(R.string.msg_scan_partial_access_suffix)
                        } else ""
                        context.getString(
                            R.string.msg_scan_summary,
                            photos.size,
                            mediaSummary,
                            groups.size,
                            (System.currentTimeMillis() - startedAt) / 1000.0,
                            result.cacheHits,
                            threshold,
                            formatBytes(reclaimable)
                        ) + partialSuffix
                    }
                )
            } catch (e: CancellationException) {
                _uiState.value = _uiState.value.copy(
                    scanning = false,
                    scanStage = "",
                    message = context.getString(R.string.msg_scan_cancelled)
                )
            } catch (e: Exception) {
                repository.recordIssue(context.getString(R.string.scope_scan), e)
                _uiState.value = _uiState.value.copy(
                    scanning = false,
                    scanStage = "",
                    message = context.getString(R.string.msg_scan_failed, e.message.orEmpty())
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
                message = context.getString(
                    if (value) R.string.msg_include_videos_enabled else R.string.msg_include_videos_disabled
                )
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


    fun visibleGroups(state: UiState = _uiState.value): List<Grouping.PhotoGroup<Photo>> = filterGroups(state, context)

    fun visiblePhotos(state: UiState = _uiState.value): List<Photo> = filterPhotos(state, context)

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
            message = context.getString(R.string.msg_filters_reset)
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
            message = context.getString(R.string.msg_scan_results_cleared)
        )
    }

    fun clearCache() {
        if (_uiState.value.scanning) return
        viewModelScope.launch {
            repository.clearCache()
            _uiState.value = _uiState.value.copy(message = context.getString(R.string.msg_cache_cleared))
        }
    }

    fun clearLog() {
        viewModelScope.launch {
            repository.clearLog()
            _uiState.value = _uiState.value.copy(message = context.getString(R.string.msg_delete_log_cleared))
        }
    }

    fun clearIssueLog() {
        viewModelScope.launch {
            repository.clearIssueLog()
            _uiState.value = _uiState.value.copy(message = context.getString(R.string.msg_issue_log_cleared))
        }
    }

}
