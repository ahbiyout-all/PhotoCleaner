package com.example.photocleaner.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.example.photocleaner.util.HashUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class PhotoRepository(
    private val context: Context,
    private val store: PhotoStore
) {
    private val resolver: ContentResolver = context.contentResolver

    val deleteLog: Flow<List<DeleteRecord>> = store.deleteLog

    suspend fun load(onProgress: (Int, Int) -> Unit): List<Photo> = withContext(Dispatchers.IO) {
        val photos = queryPhotos()
        val cache = store.readCache()
        val updated = linkedMapOf<Long, CacheEntry>()
        val total = photos.size
        val result = mutableListOf<Photo>()

        photos.forEachIndexed { index, photo ->
            currentCoroutineContext().ensureActive()
            onProgress(index + 1, total)

            val cached = cache[photo.id]
            val reusable = cached != null &&
                cached.size == photo.size &&
                cached.dateModified == photo.dateModified &&
                cached.sha256.isNotEmpty()

            if (reusable) {
                val entry = cached!!
                result += photo.copy(
                    sha256 = entry.sha256,
                    dHash = entry.dHash,
                    exif = entry.exif
                )
                updated[photo.id] = entry
            } else {
                val entry = CacheEntry(
                    size = photo.size,
                    dateModified = photo.dateModified,
                    sha256 = HashUtil.sha256(resolver, photo.uri),
                    dHash = HashUtil.differenceHash(resolver, photo.uri),
                    exif = ExifReader.read(resolver, photo.uri)
                )
                result += photo.copy(
                    sha256 = entry.sha256,
                    dHash = entry.dHash,
                    exif = entry.exif
                )
                updated[photo.id] = entry
            }
        }
        store.writeCache(updated)
        result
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
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        )
        val sort = "${MediaStore.Images.Media.DATE_TAKEN} DESC"
        val result = mutableListOf<Photo>()

        resolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            sort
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

            while (cursor.moveToNext() && result.size < MAX_PHOTOS) {
                val id = cursor.getLong(idCol)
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
                        bucket = cursor.getString(bucketCol)
                    )
                )
            }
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

    companion object {
        private const val MAX_PHOTOS = 1500
    }
}
