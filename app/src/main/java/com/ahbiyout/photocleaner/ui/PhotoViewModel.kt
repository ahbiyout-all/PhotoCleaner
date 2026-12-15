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

enum class SortMode(val label: String) {
    DATE_DESC("최신순"),
    SIZE_DESC("용량순"),
    DURATION_DESC("길이순"),
    NAME_ASC("이름순"),
    FORMAT_ASC("형식순")
}

enum class DateFilter(val label: String, val days: Long?) {
    ALL("전체기간", null),
    TODAY("오늘", 1),
    WEEK("7일", 7),
    MONTH("30일", 30)
}

enum class GroupFilter(val label: String) {
    ALL("모든 그룹"),
    EXACT("완전중복"),
    SIMILAR("유사")
}

enum class SizeFilter(val label: String, val minBytes: Long) {
    ALL("전체 크기", 0L),
    MB1("1MB+", 1_000_000L),
    MB5("5MB+", 5_000_000L),
    MB10("10MB+", 10_000_000L)
}

enum class BlurMode(val label: String) {
    ALL("선명도 전체"),
    BLURRY_ONLY("흐린 사진만"),
    SHARP_ONLY("선명한 사진만")
}

enum class MediaFilter(val label: String) {
    ALL("전체 미디어"),
    PHOTOS("사진만"),
    VIDEOS("동영상만")
}



const val BLUR_THRESHOLD = 600.0

class PhotoViewModel(
    private val repository: PhotoRepository,
    private val gifCreator: GifCreator,
    private val mp4Creator: Mp4Creator,
    private val trashRepository: TrashRepository,
    private val workspaceRepository: WorkspaceRepository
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
        val excludedBuckets: Set<String> = emptySet(),
        val lastTrashBatchCount: Int = 0,
        val needsRescan: Boolean = false,
        val partialAccess: Boolean = false,
        val message: String? = null
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val _deleteRequest = MutableSharedFlow<IntentSender>(extraBufferCapacity = 1)
    val deleteRequest: SharedFlow<IntentSender> = _deleteRequest.asSharedFlow()

    private var pendingDelete: List<Photo> = emptyList()
    private var pendingTrashEntries: List<TrashEntry> = emptyList()
    private var lastCommittedTrashEntries: List<TrashEntry> = emptyList()
    private var scanJob: Job? = null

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
                    includeVideos = settings.includeVideos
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
                val groups = Grouping.group(
                    items = photos,
                    id = { it.id },
                    sha256 = { it.sha256 },
                    dHash = { it.dHash },
                    similarityThreshold = threshold,
                    extraDHashes = { p ->
                        if (p.mediaKind == MediaKind.VIDEO) longArrayOf(p.dHash2, p.dHash3, p.dHash4, p.dHash5).filter { it != 0L }.toLongArray()
                        else LongArray(0)
                    },
                    durationMs = { if (it.mediaKind == MediaKind.VIDEO) it.durationMs else 0L }
                )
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

    private fun regroupAll() {
        val photos = _uiState.value.allPhotos
        if (photos.isEmpty()) return
        val groups = Grouping.group(
            items = photos,
            id = { it.id },
            sha256 = { it.sha256 },
            dHash = { it.dHash },
            similarityThreshold = _uiState.value.similarityThreshold,
            extraDHashes = { p ->
                if (p.mediaKind == MediaKind.VIDEO) longArrayOf(p.dHash2, p.dHash3, p.dHash4, p.dHash5).filter { it != 0L }.toLongArray()
                else LongArray(0)
            },
            durationMs = { if (it.mediaKind == MediaKind.VIDEO) it.durationMs else 0L }
        )
        _uiState.value = _uiState.value.copy(groups = groups)
    }

    fun recommendedToDeleteForVisibleGroups(): List<Photo> {
        val groups = visibleGroups()
        return groups.flatMap { group ->
            val best = pickBestPhoto(group.items) ?: return@flatMap emptyList()
            group.items.filter { it.id != best.id }
        }.distinctBy { it.id }
    }

    fun pickBestPhoto(items: List<Photo>): Photo? = items.maxByOrNull { photoScore(it) }

    private fun photoScore(photo: Photo): Double {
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

    fun undoLastTrashMove() {
        val entries = lastCommittedTrashEntries.filter { entry ->
            _uiState.value.trashEntries.any { it.id == entry.id }
        }
        if (entries.isEmpty()) {
            _uiState.value = _uiState.value.copy(message = "되돌릴 최근 휴지통 이동이 없습니다.")
            return
        }
        viewModelScope.launch {
            var restored = 0
            entries.forEach { entry ->
                val current = _uiState.value.trashEntries.find { it.id == entry.id } ?: return@forEach
                if (trashRepository.restore(current)) restored++
            }
            lastCommittedTrashEntries = emptyList()
            _uiState.value = _uiState.value.copy(
                lastTrashBatchCount = 0,
                message = if (restored > 0) "최근 휴지통 이동 ${restored}장을 복원했습니다." else "복원할 항목이 없습니다."
            )
            if (restored > 0) scan()
        }
    }


    fun visibleGroups(state: UiState = _uiState.value): List<Grouping.PhotoGroup<Photo>> {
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
                    matchesQuery(photo, query)
            }
            val minSize = if (state.blurMode == BlurMode.BLURRY_ONLY) 1 else 2
            if (items.size < minSize) return@mapNotNull null
            group.copy(items = sortItems(items, state.sort, state.blurMode == BlurMode.BLURRY_ONLY))
        }.sortedWith(groupComparator(state.sort, state.blurMode == BlurMode.BLURRY_ONLY))
    }

    fun visiblePhotos(state: UiState = _uiState.value): List<Photo> {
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
                matchesQuery(photo, query)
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

    private fun matchesQuery(photo: Photo, query: String): Boolean {
        if (query.isEmpty()) return true
        if (photo.name.contains(query, ignoreCase = true)) return true
        if (photo.mimeType.contains(query, ignoreCase = true)) return true
        val label = if (photo.mediaKind == MediaKind.VIDEO) videoFormatOf(photo).label else "사진"
        return label.contains(query, ignoreCase = true)
    }

    private fun matchesVideoFormat(photo: Photo, filter: VideoFormatFilter): Boolean = when (filter) {
        VideoFormatFilter.ALL -> true
        else -> photo.mediaKind == MediaKind.VIDEO && videoFormatOf(photo) == filter
    }

    private fun matchesBlur(photo: Photo, mode: BlurMode): Boolean = when (mode) {
        BlurMode.ALL -> true
        BlurMode.BLURRY_ONLY -> photo.mediaKind == MediaKind.IMAGE && photo.blurScore >= 0 && photo.blurScore < BLUR_THRESHOLD
        BlurMode.SHARP_ONLY -> photo.mediaKind == MediaKind.IMAGE && (photo.blurScore < 0 || photo.blurScore >= BLUR_THRESHOLD)
    }

    private fun matchesMedia(photo: Photo, filter: MediaFilter): Boolean = when (filter) {
        MediaFilter.ALL -> true
        MediaFilter.PHOTOS -> photo.mediaKind == MediaKind.IMAGE
        MediaFilter.VIDEOS -> photo.mediaKind == MediaKind.VIDEO
    }

    fun makeGif(photos: List<Photo>) {
        if (photos.isEmpty() || _uiState.value.makingGif || _uiState.value.makingVideo) return
        val targets = photos.filter { it.mediaKind == MediaKind.IMAGE }.sortedBy { it.dateTaken }
        if (targets.isEmpty()) {
            _uiState.value = _uiState.value.copy(message = "GIF는 사진만 만들 수 있습니다. 사진을 선택해 주세요.")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                makingGif = true,
                gifProgress = 0,
                gifTotal = 0,
                message = null
            )
            try {
                val result = gifCreator.createGif(targets) { done, total ->
                    _uiState.value = _uiState.value.copy(gifProgress = done, gifTotal = total)
                }
                _uiState.value = _uiState.value.copy(
                    makingGif = false,
                    gifReady = _uiState.value.gifReady + 1,
                    message = "움직이는 GIF 저장 완료 · ${targets.size}장 · ${formatBytes(result.bytes.coerceAtLeast(0L))}"
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    makingGif = false,
                    message = "GIF 만들기에 실패했습니다: ${e.message}"
                )
            }
        }
    }

    fun makeMp4(photos: List<Photo>) {
        if (photos.isEmpty() || _uiState.value.makingVideo || _uiState.value.makingGif) return
        val targets = photos.filter { it.mediaKind == MediaKind.IMAGE }.sortedBy { it.dateTaken }
        if (targets.isEmpty()) {
            _uiState.value = _uiState.value.copy(message = "MP4는 사진만 만들 수 있습니다. 사진을 선택해 주세요.")
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                makingVideo = true,
                videoProgress = 0,
                videoTotal = 0,
                message = null
            )
            try {
                val result = mp4Creator.createMp4(targets) { done, total ->
                    _uiState.value = _uiState.value.copy(videoProgress = done, videoTotal = total)
                }
                _uiState.value = _uiState.value.copy(
                    makingVideo = false,
                    videoReady = _uiState.value.videoReady + 1,
                    message = "동영상 MP4 저장 완료 · ${targets.size}장 · ${formatBytes(result.bytes.coerceAtLeast(0L))}"
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    makingVideo = false,
                    message = "MP4 만들기에 실패했습니다: ${e.message}"
                )
            }
        }
    }

    fun delete(photos: List<Photo>) {
        if (photos.isEmpty() || _uiState.value.movingToTrash) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                movingToTrash = true,
                trashProgress = 0,
                trashTotal = photos.size,
                message = null
            )
            var entries: List<TrashEntry> = emptyList()
            try {
                // 원본을 지우기 전에 휴지통에 복사해 둡니다.
                entries = trashRepository.prepareTrash(
                    photos = photos,
                    retentionDays = _uiState.value.trashRetentionDays
                ) { done, total ->
                    _uiState.value = _uiState.value.copy(trashProgress = done, trashTotal = total)
                }
                pendingDelete = photos
                pendingTrashEntries = entries
                _uiState.value = _uiState.value.copy(
                    movingToTrash = false,
                    message = "휴지통으로 옮겼습니다. 시스템 확인 창에서 삭제를 승인해 주세요."
                )
                val sender = runCatching { repository.createDeleteIntentSender(photos) }.getOrNull()
                when {
                    sender != null -> _deleteRequest.tryEmit(sender)
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> {
                        // 구버전: 앱이 직접 삭제합니다.
                        val records = repository.deleteLegacy(photos)
                        val succeeded = mutableListOf<TrashEntry>()
                        val failed = mutableListOf<TrashEntry>()
                        entries.forEachIndexed { index, entry ->
                            if (records.getOrNull(index)?.success == true) {
                                succeeded += entry
                            } else {
                                failed += entry
                            }
                        }
                        trashRepository.commitTrash(succeeded)
                        trashRepository.discardTrash(failed)
                        lastCommittedTrashEntries = succeeded
                        pendingDelete = emptyList()
                        pendingTrashEntries = emptyList()
                        _uiState.value = _uiState.value.copy(
                            lastTrashBatchCount = succeeded.size,
                            message = "휴지통으로 이동했습니다 · ${succeeded.size}장 · ${_uiState.value.trashRetentionDays}일 후 자동 삭제"
                        )
                        scan()
                    }
                    else -> {
                        // 시스템 삭제 요청을 만들지 못했습니다. 휴지통 사본을 정리합니다.
                        trashRepository.discardTrash(entries)
                        pendingDelete = emptyList()
                        pendingTrashEntries = emptyList()
                        _uiState.value = _uiState.value.copy(
                            message = "삭제 요청을 만들지 못했습니다. 사진은 그대로 남아 있습니다."
                        )
                    }
                }
            } catch (e: Exception) {
                if (entries.isNotEmpty()) trashRepository.discardTrash(entries)
                pendingDelete = emptyList()
                pendingTrashEntries = emptyList()
                _uiState.value = _uiState.value.copy(
                    movingToTrash = false,
                    message = "휴지통으로 이동하지 못했습니다: ${e.message}"
                )
            }
        }
    }

    /** 시스템 삭제 창 결과를 받은 뒤 호출합니다. */
    fun onDeleteResult(success: Boolean) {
        val photos = pendingDelete
        val entries = pendingTrashEntries
        pendingDelete = emptyList()
        pendingTrashEntries = emptyList()
        if (photos.isEmpty()) return
        viewModelScope.launch {
            if (success) {
                trashRepository.commitTrash(entries)
                repository.recordDeleteResult(photos, true)
                lastCommittedTrashEntries = entries
                _uiState.value = _uiState.value.copy(
                    lastTrashBatchCount = entries.size,
                    message = "휴지통으로 이동했습니다 · ${photos.size}장 · ${_uiState.value.trashRetentionDays}일 후 자동 삭제"
                )
            } else {
                trashRepository.discardTrash(entries)
                _uiState.value = _uiState.value.copy(message = "삭제를 취소했습니다. 사진은 그대로 남아 있습니다.")
            }
            scan()
        }
    }

    fun restoreTrash(entry: TrashEntry) {
        viewModelScope.launch {
            val ok = trashRepository.restore(entry)
            _uiState.value = _uiState.value.copy(
                message = if (ok) "복원했습니다: ${entry.fileName}" else "복원하지 못했습니다: ${entry.fileName}"
            )
            if (ok) scan()
        }
    }

    fun deleteTrashPermanently(entry: TrashEntry) {
        viewModelScope.launch {
            trashRepository.deletePermanently(entry)
            _uiState.value = _uiState.value.copy(message = "휴지통에서 완전 삭제했습니다: ${entry.fileName}")
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            trashRepository.emptyTrash()
            _uiState.value = _uiState.value.copy(message = "휴지통을 비웠습니다.")
        }
    }

    /** 휴지통을 열 때 만료된 항목을 정리하고 목록을 새로고칩니다. */
    fun refreshTrash() {
        viewModelScope.launch {
            runCatching { trashRepository.initialize() }
        }
    }

    fun refreshWorkspace() {
        viewModelScope.launch {
            runCatching { workspaceRepository.initialize() }
        }
    }

    /** 선택한 사진들을 임시 작업공간으로 복사합니다. */
    fun copySelectionToWorkspace(photos: List<Photo>) {
        if (photos.isEmpty() || _uiState.value.copyingToWorkspace) return
        if (_uiState.value.makingGif || _uiState.value.makingVideo) return
        _uiState.value = _uiState.value.copy(
            copyingToWorkspace = true,
            workspaceProgress = 0,
            workspaceTotal = photos.size,
            workspaceMessage = null,
            message = null
        )
        viewModelScope.launch {
            try {
                val entries = workspaceRepository.importPhotos(photos) { done, total ->
                    _uiState.value = _uiState.value.copy(
                        workspaceProgress = done,
                        workspaceTotal = total
                    )
                }
                _uiState.value = _uiState.value.copy(
                    copyingToWorkspace = false,
                    workspaceReady = _uiState.value.workspaceReady + 1,
                    workspaceMessage = "작업공간 준비 완료 · ${entries.size}장 · 다음 작업을 선택하세요.",
                    message = "작업공간에 ${entries.size}장을 복사했습니다."
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    copyingToWorkspace = false,
                    workspaceMessage = "작업공간 복사 실패: ${e.message}",
                    message = "작업공간 복사에 실패했습니다: ${e.message}"
                )
            }
        }
    }

    /** 현재 앨범(폴더) 전체를 작업공간으로 복사합니다. */
    fun copyAlbumToWorkspace() {
        if (_uiState.value.copyingToWorkspace) return
        if (_uiState.value.makingGif || _uiState.value.makingVideo) return
        val bucket = _uiState.value.bucket
        if (bucket == null) {
            _uiState.value = _uiState.value.copy(
                workspaceMessage = "먼저 앨범(폴더)을 선택하세요."
            )
            return
        }
        val all = _uiState.value.allPhotos
        if (all.isEmpty()) {
            _uiState.value = _uiState.value.copy(
                workspaceMessage = "먼저 사진을 스캔하세요."
            )
            return
        }
        val photos = all.filter { it.bucket == bucket }
        if (photos.isEmpty()) {
            _uiState.value = _uiState.value.copy(
                workspaceMessage = "선택한 앨범에 복사할 사진이 없습니다."
            )
            return
        }
        copySelectionToWorkspace(photos)
    }

    /** SAF 폴더 선택 결과를 작업공간으로 복사합니다. */
    fun importFolderToWorkspace(treeUri: Uri) {
        if (_uiState.value.copyingToWorkspace) return
        if (_uiState.value.makingGif || _uiState.value.makingVideo) return
        _uiState.value = _uiState.value.copy(
            copyingToWorkspace = true,
            workspaceProgress = 0,
            workspaceTotal = 0,
            workspaceMessage = null,
            message = null
        )
        viewModelScope.launch {
            try {
                val entries = workspaceRepository.importTree(treeUri) { done, total ->
                    _uiState.value = _uiState.value.copy(
                        workspaceProgress = done,
                        workspaceTotal = total
                    )
                }
                _uiState.value = _uiState.value.copy(
                    copyingToWorkspace = false,
                    workspaceReady = _uiState.value.workspaceReady + 1,
                    workspaceMessage = "폴더 복사 완료 · ${entries.size}장 · 다음 작업을 선택하세요.",
                    message = "선택한 폴더의 ${entries.size}장을 작업공간에 복사했습니다."
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    copyingToWorkspace = false,
                    workspaceMessage = "폴더 복사 실패: ${e.message}",
                    message = "폴더 복사에 실패했습니다: ${e.message}"
                )
            }
        }
    }

    fun removeWorkspaceEntry(entry: WorkspaceEntry) {
        if (_uiState.value.copyingToWorkspace) return
        if (_uiState.value.makingGif || _uiState.value.makingVideo) return
        viewModelScope.launch {
            workspaceRepository.remove(entry)
            _uiState.value = _uiState.value.copy(
                workspaceMessage = "작업공간에서 제거했습니다: ${entry.fileName}"
            )
        }
    }

    fun removeWorkspaceEntries(entries: List<WorkspaceEntry>) {
        if (entries.isEmpty()) return
        if (_uiState.value.copyingToWorkspace) return
        if (_uiState.value.makingGif || _uiState.value.makingVideo) return
        viewModelScope.launch {
            entries.forEach { workspaceRepository.remove(it) }
            _uiState.value = _uiState.value.copy(
                workspaceMessage = "작업공간에서 ${entries.size}개를 제거했습니다."
            )
        }
    }

    fun clearWorkspace() {
        if (_uiState.value.copyingToWorkspace) return
        if (_uiState.value.makingGif || _uiState.value.makingVideo) return
        viewModelScope.launch {
            workspaceRepository.clear()
            _uiState.value = _uiState.value.copy(workspaceMessage = "작업공간을 비웠습니다.")
        }
    }

    fun moveWorkspaceEntry(entryId: String, delta: Int) {
        if (_uiState.value.copyingToWorkspace || _uiState.value.makingGif || _uiState.value.makingVideo) return
        viewModelScope.launch { workspaceRepository.move(entryId, delta) }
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

    fun buildCleanupReport(): String {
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

    private fun formatSizeSum(items: List<Photo>): String = formatBytes(items.sumOf { it.size })

    fun buildCleanupCsv(): String {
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

    fun makeWorkspaceGif() {
        if (_uiState.value.copyingToWorkspace) return
        makeGif(_uiState.value.workspaceEntries.map { it.toPhoto() })
    }

    fun makeWorkspaceMp4() {
        if (_uiState.value.copyingToWorkspace) return
        makeMp4(_uiState.value.workspaceEntries.map { it.toPhoto() })
    }

    private fun sortItems(items: List<Photo>, sort: SortMode, blurOnly: Boolean = false): List<Photo> {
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

    private fun groupComparator(sort: SortMode, blurOnly: Boolean = false): Comparator<Grouping.PhotoGroup<Photo>> {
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
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}
