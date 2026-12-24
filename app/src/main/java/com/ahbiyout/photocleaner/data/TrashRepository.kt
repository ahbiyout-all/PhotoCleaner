package com.ahbiyout.photocleaner.data

import android.Manifest
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.ahbiyout.photocleaner.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** 휴지통에 보관 중인 사진 한 장의 정보입니다. */
data class TrashEntry(
    val id: String,
    val fileName: String,
    val filePath: String,
    val originalUri: String,
    val mimeType: String,
    val dateTaken: Long,
    val dateAdded: Long,
    val dateModified: Long,
    val size: Long,
    val width: Int,
    val height: Int,
    val bucket: String?,
    val originalPath: String? = null,
    val deletedAt: Long,
    val expiresAt: Long,
    val confirmed: Boolean = true,
    val mediaKind: String = "IMAGE",
    val durationMs: Long = 0L
)

/**
 * 삭제한 사진을 앱 전용 저장소로 옮겨 최대 30일 동안 보관합니다.
 * - 기간이 지난 항목은 앱을 열 때 자동으로 완전 삭제됩니다.
 * - 시스템 삭제 확인 창에서 취소하면 휴지통 사본도 함께 폐기됩니다.
 */
class TrashRepository(context: Context) {

    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val mutex = Mutex()

    private val indexFile = File(appContext.filesDir, "trash_index.json")

    private val trashDir: File by lazy {
        val base = appContext.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            ?: appContext.filesDir
        File(base, "trash").apply { if (!exists()) mkdirs() }
    }

    private val _entries = MutableStateFlow<List<TrashEntry>>(emptyList())
    val entries: StateFlow<List<TrashEntry>> = _entries.asStateFlow()

    /** 앱 시작 시 호출: 목록을 읽고, 앱이 중간에 종료된 항목을 정리하고, 만료된 항목을 지웁니다. */
    suspend fun initialize() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val now = System.currentTimeMillis()
            val canCheckOriginal = hasReadPermission()
            val alive = mutableListOf<TrashEntry>()
            readIndex().forEach { entry ->
                val file = File(entry.filePath)
                if (!file.exists()) return@forEach
                if (!entry.confirmed && !canCheckOriginal) {
                    // 사진 접근 권한이 없으면 다음 스캔 때 다시 확인합니다.
                    alive += entry
                    return@forEach
                }
                if (!entry.confirmed && originalExists(entry.originalUri)) {
                    // 시스템 삭제가 완료되지 않았으므로 휴지통 사본을 버립니다.
                    runCatching { file.delete() }
                    return@forEach
                }
                if (entry.expiresAt <= now) {
                    runCatching { file.delete() }
                    return@forEach
                }
                alive += if (entry.confirmed) entry else entry.copy(confirmed = true)
            }
            writeIndex(alive)
            _entries.value = alive
        }
    }

    /** 선택한 사진을 휴지통 폴더에 복사하고, 아직 확정되지 않은 항목으로 기록합니다. */
    suspend fun prepareTrash(
        photos: List<Photo>,
        retentionDays: Int = 30,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): List<TrashEntry> = withContext(Dispatchers.IO) {
        val created = mutableListOf<TrashEntry>()
        try {
            photos.forEachIndexed { index, photo ->
                val file = File(trashDir, "${UUID.randomUUID()}.img")
                resolver.openInputStream(photo.uri)?.use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException(appContext.getString(R.string.error_read_photo_named, photo.name))
                val now = System.currentTimeMillis()
                created += TrashEntry(
                    id = UUID.randomUUID().toString(),
                    fileName = photo.name,
                    filePath = file.absolutePath,
                    originalUri = photo.uri.toString(),
                    mimeType = resolver.getType(photo.uri) ?: guessMimeType(photo.name),
                    dateTaken = photo.dateTaken,
                    dateAdded = photo.dateAdded,
                    dateModified = photo.dateModified,
                    size = photo.size,
                    width = photo.width,
                    height = photo.height,
                    bucket = photo.bucket,
                    originalPath = queryRelativePath(photo.uri),
                    deletedAt = now,
                    expiresAt = now + retentionDays.coerceIn(1, 365) * 24L * 60L * 60L * 1000L,
                    confirmed = false,
                    mediaKind = photo.mediaKind.name,
                    durationMs = photo.durationMs
                )
                onProgress(index + 1, photos.size)
            }
            mutex.withLock {
                val updated = _entries.value + created
                writeIndex(updated)
                _entries.value = updated
            }
            created
        } catch (e: Exception) {
            created.forEach { runCatching { File(it.filePath).delete() } }
            throw e
        }
    }

    /** 시스템 삭제가 승인된 뒤 호출: 휴지통 항목을 정식으로 보관합니다. */
    suspend fun commitTrash(entries: List<TrashEntry>) = withContext(Dispatchers.IO) {
        if (entries.isEmpty()) return@withContext
        mutex.withLock {
            val ids = entries.map { it.id }.toSet()
            val updated = _entries.value.map { entry ->
                if (entry.id in ids) entry.copy(confirmed = true) else entry
            }
            writeIndex(updated)
            _entries.value = updated
        }
    }

    /** 시스템 삭제가 취소된 뒤 호출: 휴지통 사본을 폐기합니다. */
    suspend fun discardTrash(entries: List<TrashEntry>) = withContext(Dispatchers.IO) {
        if (entries.isEmpty()) return@withContext
        mutex.withLock {
            val ids = entries.map { it.id }.toSet()
            entries.forEach { runCatching { File(it.filePath).delete() } }
            val updated = _entries.value.filterNot { it.id in ids }
            writeIndex(updated)
            _entries.value = updated
        }
    }

    /** 휴지통의 사진을 갤러리(Pictures/PhotoCleaner)로 복원합니다. */
    suspend fun restore(entry: TrashEntry): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = File(entry.filePath)
            if (!file.exists()) {
                removeLocked(entry)
                return@withLock false
            }
            val nowSeconds = System.currentTimeMillis() / 1000
            val isVideo = entry.mediaKind == "VIDEO"
            val collection = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, entry.fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, entry.mimeType)
                if (isVideo) {
                    put(MediaStore.Video.Media.DATE_TAKEN, entry.dateTaken)
                    put(MediaStore.Video.Media.DATE_ADDED, if (entry.dateAdded > 0) entry.dateAdded else nowSeconds)
                    put(MediaStore.Video.Media.DATE_MODIFIED, if (entry.dateModified > 0) entry.dateModified else nowSeconds)
                    if (entry.durationMs > 0) put(MediaStore.Video.Media.DURATION, entry.durationMs)
                } else {
                    put(MediaStore.Images.Media.DATE_TAKEN, entry.dateTaken)
                    put(MediaStore.Images.Media.DATE_ADDED, if (entry.dateAdded > 0) entry.dateAdded else nowSeconds)
                    put(MediaStore.Images.Media.DATE_MODIFIED, if (entry.dateModified > 0) entry.dateModified else nowSeconds)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        entry.originalPath?.takeIf { it.isNotBlank() }
                            ?: if (isVideo) "${Environment.DIRECTORY_MOVIES}/PhotoCleaner" else "${Environment.DIRECTORY_PICTURES}/PhotoCleaner"
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                } else {
                    @Suppress("DEPRECATION")
                    val baseDir = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
                    val dir = File(Environment.getExternalStoragePublicDirectory(baseDir), "PhotoCleaner")
                    if (!dir.exists()) dir.mkdirs()
                    put(MediaStore.MediaColumns.DATA, File(dir, entry.fileName).absolutePath)
                }
            }
            val uri = try {
                resolver.insert(collection, values)
            } catch (e: Exception) {
                null
            } ?: return@withLock false

            val success = try {
                resolver.openOutputStream(uri)?.use { output ->
                    file.inputStream().use { input -> input.copyTo(output) }
                } ?: throw IllegalStateException(appContext.getString(R.string.error_open_restore_file))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    resolver.update(
                        uri,
                        ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                        null,
                        null
                    )
                }
                true
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                false
            }
            if (success) {
                runCatching { file.delete() }
                removeLocked(entry)
            }
            success
        }
    }

    suspend fun deletePermanently(entry: TrashEntry) = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching { File(entry.filePath).delete() }
            removeLocked(entry)
        }
    }

    suspend fun emptyTrash() = withContext(Dispatchers.IO) {
        mutex.withLock {
            _entries.value.forEach { runCatching { File(it.filePath).delete() } }
            writeIndex(emptyList())
            _entries.value = emptyList()
        }
    }

    /** 30일이 지난 항목을 완전 삭제하고 삭제한 개수를 돌려줍니다. */
    suspend fun purgeExpired(): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val now = System.currentTimeMillis()
            val expired = _entries.value.filter { it.expiresAt <= now }
            if (expired.isNotEmpty()) {
                expired.forEach { runCatching { File(it.filePath).delete() } }
                val alive = _entries.value.filterNot { it.expiresAt <= now }
                writeIndex(alive)
                _entries.value = alive
            }
            expired.size
        }
    }

    private fun removeLocked(entry: TrashEntry) {
        val updated = _entries.value.filterNot { it.id == entry.id }
        writeIndex(updated)
        _entries.value = updated
    }

    private fun queryRelativePath(uri: Uri): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            resolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.RELATIVE_PATH),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun hasReadPermission(): Boolean {
        val permissions = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO
            )
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        return permissions.any {
            appContext.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun originalExists(uri: String): Boolean = try {
        resolver.query(
            Uri.parse(uri),
            arrayOf(MediaStore.Images.Media._ID),
            null,
            null,
            null
        )?.use { cursor -> cursor.count > 0 } ?: false
    } catch (e: Exception) {
        false
    }

    private fun readIndex(): List<TrashEntry> = try {
        if (!indexFile.exists()) {
            emptyList()
        } else {
            val array = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        TrashEntry(
                            id = obj.getString("id"),
                            fileName = obj.getString("fileName"),
                            filePath = obj.getString("filePath"),
                            originalUri = obj.getString("originalUri"),
                            mimeType = obj.optString("mimeType", "image/jpeg"),
                            dateTaken = obj.optLong("dateTaken"),
                            dateAdded = obj.optLong("dateAdded"),
                            dateModified = obj.optLong("dateModified"),
                            size = obj.optLong("size"),
                            width = obj.optInt("width"),
                            height = obj.optInt("height"),
                            bucket = obj.optString("bucket").takeIf { it.isNotEmpty() },
                            originalPath = obj.optString("originalPath").takeIf { it.isNotEmpty() },
                            deletedAt = obj.optLong("deletedAt"),
                            expiresAt = obj.optLong("expiresAt"),
                            confirmed = obj.optBoolean("confirmed", true),
                            mediaKind = obj.optString("mediaKind", "IMAGE").ifBlank { "IMAGE" },
                            durationMs = obj.optLong("durationMs", 0L)
                        )
                    )
                }
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun writeIndex(entries: List<TrashEntry>) {
        try {
            val array = JSONArray()
            entries.forEach { entry ->
                array.put(
                    JSONObject().apply {
                        put("id", entry.id)
                        put("fileName", entry.fileName)
                        put("filePath", entry.filePath)
                        put("originalUri", entry.originalUri)
                        put("mimeType", entry.mimeType)
                        put("dateTaken", entry.dateTaken)
                        put("dateAdded", entry.dateAdded)
                        put("dateModified", entry.dateModified)
                        put("size", entry.size)
                        put("width", entry.width)
                        put("height", entry.height)
                        put("bucket", entry.bucket ?: "")
                        put("originalPath", entry.originalPath ?: "")
                        put("deletedAt", entry.deletedAt)
                        put("expiresAt", entry.expiresAt)
                        put("confirmed", entry.confirmed)
                        put("mediaKind", entry.mediaKind)
                        put("durationMs", entry.durationMs)
                    }
                )
            }
            writeTextAtomically(indexFile, array.toString())
        } catch (e: Exception) {
            // 인덱스 저장 실패는 앱 동작을 막지 않습니다.
        }
    }

    companion object {
        const val RETENTION_DAYS = 30
        const val RETENTION_MS = RETENTION_DAYS * 24L * 60L * 60L * 1000L
    }
}
