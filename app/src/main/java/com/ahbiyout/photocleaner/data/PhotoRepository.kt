package com.ahbiyout.photocleaner.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import com.ahbiyout.photocleaner.R
import com.ahbiyout.photocleaner.util.HashUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

data class LoadResult(
    val photos: List<Photo>,
    val cacheHits: Int
)

class PhotoRepository(
    private val context: Context,
    private val store: PhotoStore
) {
    private val resolver: ContentResolver = context.contentResolver

    val deleteLog: Flow<List<DeleteRecord>> = store.deleteLog
    val issueLog: Flow<List<IssueRecord>> = store.issueLog
    val settings = store.settings
    val excludedBuckets = store.excludedBuckets

    /**
     * 제한 없이 전체 사진을 스캔합니다.
     * 1단계(병렬): 크기/수정시각이 같은 캐시가 있으면 재사용, 없으면 부분 해시 + 썸네일 해시만 계산
     * 2단계(병렬): 크기와 부분 해시가 같은 후보만 전체 SHA-256 계산
     * EXIF는 스캔에서 제외하고 미리보기에서 필요할 때만 읽습니다.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun load(
        onProgress: (Int, Int) -> Unit,
        onStage: (String) -> Unit = {},
        includeVideos: Boolean = false
    ): LoadResult = withContext(Dispatchers.IO) {
        val images = queryPhotos()
        val videos = if (includeVideos) queryVideos() else emptyList()
        val photos = images + videos
        val total = photos.size
        if (total == 0) return@withContext LoadResult(emptyList(), 0)

        val cache = store.readCache()
        val entries = arrayOfNulls<CacheEntry>(total)
        val reusedFlags = BooleanArray(total)
        val done = AtomicInteger(0)
        val workers = Dispatchers.IO.limitedParallelism(Runtime.getRuntime().availableProcessors().coerceIn(2, 8))
        if (includeVideos) {
            onStage(context.getString(R.string.scan_stage_hash_initial, images.size, videos.size))
        } else {
            onStage(context.getString(R.string.scan_stage_thumbnail_hash_initial))
        }

        coroutineScope {
            photos.indices.chunked(64).forEach { chunk ->
                currentCoroutineContext().ensureActive()
                chunk.map { index ->
                    async(workers) {
                        val photo = photos[index]
                        val key = cacheKey(photo)
                        val cached = cache[key]
                        val reusable = cached != null &&
                            cached.size == photo.size &&
                            cached.dateModified == photo.dateModified &&
                            (photo.mediaKind == MediaKind.VIDEO || (cached.dHash != 0L && cached.blurScore >= 0)) &&
                            (cached.sha256.isNotEmpty() || cached.partialHash.isNotEmpty())
                        if (reusable) reusedFlags[index] = true
                        entries[index] = cached?.takeIf { reusable } ?: run {
                            if (photo.mediaKind == MediaKind.VIDEO) {
                                val hashes = HashUtil.videoFrameHashes(resolver, photo.uri, photo.durationMs)
                                CacheEntry(
                                    size = photo.size,
                                    dateModified = photo.dateModified,
                                    sha256 = "",
                                    partialHash = HashUtil.partialSha256(resolver, photo.uri),
                                    dHash = hashes.getOrElse(0) { 0L },
                                    blurScore = -1.0,
                                    dHash2 = hashes.getOrElse(1) { 0L },
                                    dHash3 = hashes.getOrElse(2) { 0L },
                                    dHash4 = hashes.getOrElse(3) { 0L },
                                    dHash5 = hashes.getOrElse(4) { 0L }
                                )
                            } else {
                                val metrics = HashUtil.thumbnailMetrics(resolver, photo.uri)
                                CacheEntry(
                                    size = photo.size,
                                    dateModified = photo.dateModified,
                                    sha256 = "",
                                    partialHash = HashUtil.partialSha256(resolver, photo.uri),
                                    dHash = metrics.first,
                                    blurScore = metrics.second
                                )
                            }
                        }
                        val finished = done.incrementAndGet()
                        onProgress(finished, total)
                        if (finished % 25 == 0 || finished == total) {
                            onStage(
                                if (includeVideos) {
                                    context.getString(R.string.scan_stage_hash_progress, finished, total, images.size, videos.size)
                                } else {
                                    context.getString(R.string.scan_stage_thumbnail_hash_progress, finished, total)
                                }
                            )
                        }
                    }
                }.awaitAll()
            }
        }

        val candidatesForFullHash = photos.indices
            .filter { index -> entries[index]?.partialHash?.isNotEmpty() == true }
            .groupBy { index -> photos[index].size to entries[index]?.partialHash.orEmpty() }
            .values
            .filter { it.size > 1 }
            .flatten()
            .filter { index -> entries[index]?.sha256.isNullOrEmpty() }

        onStage(
            context.getString(
                if (includeVideos) R.string.scan_stage_full_hash_with_videos else R.string.scan_stage_full_hash_images
            )
        )
        val fullDone = AtomicInteger(0)
        if (candidatesForFullHash.isNotEmpty()) {
            coroutineScope {
                candidatesForFullHash.chunked(64).forEach { chunk ->
                    currentCoroutineContext().ensureActive()
                    chunk.map { index ->
                        async(workers) {
                            val entry = entries[index] ?: return@async
                            entries[index] = entry.copy(
                                sha256 = HashUtil.sha256(resolver, photos[index].uri)
                            )
                            val finished = fullDone.incrementAndGet()
                            if (finished % 10 == 0 || finished == candidatesForFullHash.size) {
                                onStage(
                                    if (includeVideos) {
                                        context.getString(
                                            R.string.scan_stage_full_hash_progress_with_videos,
                                            finished,
                                            candidatesForFullHash.size
                                        )
                                    } else {
                                        context.getString(
                                            R.string.scan_stage_full_hash_progress_images,
                                            finished,
                                            candidatesForFullHash.size
                                        )
                                    }
                                )
                            }
                        }
                    }.awaitAll()
                }
            }
        }

        val cacheToSave = LinkedHashMap<String, CacheEntry>(total)
        photos.indices.forEach { index ->
            entries[index]?.let { cacheToSave[cacheKey(photos[index])] = it }
        }
        store.writeCache(cacheToSave)

        val resultPhotos = photos.mapIndexed { index, photo ->
            val entry = entries[index] ?: CacheEntry(size = photo.size, dateModified = photo.dateModified, sha256 = "", dHash = 0L)
            photo.copy(
                sha256 = entry.sha256,
                dHash = entry.dHash,
                blurScore = entry.blurScore,
                dHash2 = entry.dHash2,
                dHash3 = entry.dHash3,
                dHash4 = entry.dHash4,
                dHash5 = entry.dHash5
            )
        }
        LoadResult(resultPhotos, reusedFlags.count { it })
    }

    private fun cacheKey(photo: Photo): String = "${photo.mediaKind.name}:${photo.id}"

    /** 미리보기에서만 EXIF를 읽습니다. */
    suspend fun exifFor(uri: Uri): ExifInfo = withContext(Dispatchers.IO) {
        ExifReader.read(resolver, uri)
    }


    private fun queryVideos(): List<Photo> {
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.DATE_TAKEN,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.MIME_TYPE
        )
        val result = mutableListOf<Photo>()
        val seenIds = mutableSetOf<Long>()
        var offset = 0
        while (true) {
            val queryArgs = Bundle().apply {
                putInt(ContentResolver.QUERY_ARG_LIMIT, PAGE_SIZE)
                putInt(ContentResolver.QUERY_ARG_OFFSET, offset)
                putStringArray(
                    ContentResolver.QUERY_ARG_SORT_COLUMNS,
                    arrayOf(MediaStore.Video.Media.DATE_TAKEN, MediaStore.Video.Media._ID)
                )
                putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            }
            var addedInPage = 0
            resolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                queryArgs,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val modifiedCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                val takenCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_TAKEN)
                val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    if (!seenIds.add(id)) continue
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    result.add(
                        Photo(
                            id = id,
                            uri = uri,
                            name = cursor.getString(nameCol) ?: "",
                            size = cursor.getLong(sizeCol),
                            dateAdded = cursor.getLong(addedCol),
                            dateModified = cursor.getLong(modifiedCol),
                            dateTaken = cursor.getLong(takenCol),
                            width = cursor.getInt(widthCol),
                            height = cursor.getInt(heightCol),
                            bucket = cursor.getString(bucketCol),
                            mediaKind = MediaKind.VIDEO,
                            durationMs = cursor.getLong(durationCol),
                            mimeType = cursor.getString(mimeCol) ?: "video/mp4"
                        )
                    )
                    addedInPage++
                }
            }
            if (addedInPage < PAGE_SIZE) break
            offset += PAGE_SIZE
        }
        return result
    }
    private fun queryPhotos(): List<Photo> {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE
        )
        val result = mutableListOf<Photo>()
        val seenIds = mutableSetOf<Long>()
        var offset = 0

        // 1,000장씩 페이지로 읽어 전체 사진이 많아도 한 번에 커서를 다 펼치지 않습니다.
        while (true) {
            val queryArgs = Bundle().apply {
                putInt(ContentResolver.QUERY_ARG_LIMIT, PAGE_SIZE)
                putInt(ContentResolver.QUERY_ARG_OFFSET, offset)
                putStringArray(
                    ContentResolver.QUERY_ARG_SORT_COLUMNS,
                    arrayOf(MediaStore.Images.Media.DATE_TAKEN, MediaStore.Images.Media._ID)
                )
                putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
            }

            var addedInPage = 0
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                queryArgs,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val modifiedCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                val takenCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)
                val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    if (!seenIds.add(id)) continue
                    val uri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    result.add(
                        Photo(
                            id = id,
                            uri = uri,
                            name = cursor.getString(nameCol) ?: "",
                            size = cursor.getLong(sizeCol),
                            dateAdded = cursor.getLong(addedCol),
                            dateModified = cursor.getLong(modifiedCol),
                            dateTaken = cursor.getLong(takenCol),
                            width = cursor.getInt(widthCol),
                            height = cursor.getInt(heightCol),
                            bucket = cursor.getString(bucketCol),
                            mimeType = cursor.getString(mimeCol) ?: ""
                        )
                    )
                    addedInPage++
                }
            }

            // 마지막 페이지이거나, 제공자가 LIMIT을 무시해 새 항목이 없으면 종료
            if (addedInPage < PAGE_SIZE) break
            offset += PAGE_SIZE
        }
        return result
    }


    /** Android 11(API 30)+ : 시스템이 확인 창을 띄우는 삭제 요청 */
    fun createDeleteIntentSender(photos: List<Photo>): IntentSender? {
        val uris = photos.map { it.uri }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && uris.isNotEmpty()) {
            MediaStore.createDeleteRequest(resolver, uris).intentSender
        } else {
            null
        }
    }

    /** 구버전(API 29 이하)에서만 직접 삭제하고 결과를 기록합니다. */
    suspend fun deleteLegacy(photos: List<Photo>): List<DeleteRecord> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return@withContext emptyList()
        val records = photos.map { photo ->
            val success = try {
                resolver.delete(photo.uri, null, null) > 0
            } catch (e: Exception) {
                false
            }
            DeleteRecord(System.currentTimeMillis(), photo.name, photo.size, success)
        }
        store.appendLog(records)
        records
    }

    suspend fun recordDeleteResult(photos: List<Photo>, success: Boolean) {
        store.appendLog(
            photos.map {
                DeleteRecord(System.currentTimeMillis(), it.name, it.size, success)
            }
        )
    }

    suspend fun clearLog() = store.clearLog()

    /** 오류 한 건을 마스킹해 기기 내부에만 기록합니다. 기록 실패가 원래 오류 처리를 방해하지 않게 합니다. */
    suspend fun recordIssue(scope: String, error: Throwable) {
        runCatching { store.appendIssue(IssueRecord(System.currentTimeMillis(), scope, IssueCodec.sanitize(error))) }
    }

    suspend fun clearIssueLog() = store.clearIssueLog()

    suspend fun clearCache() = store.clearCache()

    suspend fun setSimilarityThreshold(value: Int) = store.setSimilarityThreshold(value)

    suspend fun setTrashRetentionDays(value: Int) = store.setTrashRetentionDays(value)

    suspend fun setIncludeVideos(value: Boolean) = store.setIncludeVideos(value)

    suspend fun setControlsExpanded(value: Boolean) = store.setControlsExpanded(value)

    suspend fun setExcludedBuckets(values: Set<String>) = store.setExcludedBuckets(values)

    companion object {
        private const val PAGE_SIZE = 1000
    }
}
