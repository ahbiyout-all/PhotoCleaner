package com.ahbiyout.photocleaner.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.ahbiyout.photocleaner.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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

/** 임시 작업공간에 복사된 사진 한 장의 정보입니다. */
data class WorkspaceEntry(
    val id: String,
    val fileName: String,
    val filePath: String,
    val mimeType: String,
    val size: Long,
    val dateTaken: Long,
    val width: Int,
    val height: Int,
    val source: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val mediaKind: String = "IMAGE",
    val durationMs: Long = 0L
) {
    /** GIF/MP4 생성기에서 바로 사용할 수 있도록 파일 URI 기반 Photo로 변환합니다. */
    fun toPhoto(): Photo = Photo(
        id = id.hashCode().toLong(),
        uri = Uri.fromFile(File(filePath)),
        name = fileName,
        size = size,
        dateAdded = addedAt / 1000,
        dateModified = addedAt / 1000,
        dateTaken = dateTaken,
        width = width,
        height = height,
        bucket = "작업공간",
        mediaKind = runCatching { MediaKind.valueOf(mediaKind) }.getOrDefault(MediaKind.IMAGE),
        durationMs = durationMs,
        mimeType = mimeType
    )
}

/**
 * 원본 사진을 건드리지 않고 다음 작업을 준비하기 위한 임시 작업공간입니다.
 * - 선택한 사진, 현재 앨범, 또는 SAF로 고른 폴더의 이미지를 앱 전용 저장소로 복사합니다.
 * - 복사본은 GIF/MP4 만들기 등 다음 작업에 사용할 수 있습니다.
 */
class WorkspaceRepository(context: Context) {

    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val mutex = Mutex()

    private val indexFile = File(appContext.filesDir, "workspace_index.json")

    private val workspaceDir: File by lazy {
        val base = appContext.getExternalFilesDir(null) ?: appContext.filesDir
        File(base, "workspace").apply { if (!exists()) mkdirs() }
    }

    private val _entries = MutableStateFlow<List<WorkspaceEntry>>(emptyList())
    val entries: StateFlow<List<WorkspaceEntry>> = _entries.asStateFlow()

    /** 앱 시작 시 호출: 인덱스를 읽고 사라진 파일을 정리합니다. */
    suspend fun initialize() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val alive = readIndex().filter { File(it.filePath).exists() }
            writeIndex(alive)
            _entries.value = alive
        }
    }

    /** MediaStore 사진/동영상을 작업공간으로 복사합니다. */
    suspend fun importPhotos(
        photos: List<Photo>,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): List<WorkspaceEntry> = withContext(Dispatchers.IO) {
        if (photos.isEmpty()) return@withContext emptyList()
        val created = mutableListOf<WorkspaceEntry>()
        try {
            photos.forEachIndexed { index, photo ->
                currentCoroutineContext().ensureActive()
                val mime = runCatching { resolver.getType(photo.uri) }.getOrNull()
                    ?: guessMimeType(photo.name)
                created += copyOne(
                    uri = photo.uri,
                    fileName = photo.name,
                    mimeType = mime,
                    dateTaken = photo.dateTaken,
                    width = photo.width,
                    height = photo.height,
                    source = photo.bucket,
                    mediaKind = photo.mediaKind.name,
                    durationMs = photo.durationMs
                )
                onProgress(index + 1, photos.size)
            }
            append(created)
            created
        } catch (e: CancellationException) {
            created.forEach { runCatching { File(it.filePath).delete() } }
            throw e
        } catch (e: Exception) {
            created.forEach { runCatching { File(it.filePath).delete() } }
            throw e
        }
    }

    /** SAF로 선택한 폴더의 이미지/동영상을 작업공간으로 복사합니다. */
    suspend fun importTree(
        treeUri: Uri,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): List<WorkspaceEntry> = withContext(Dispatchers.IO) {
        val documents = listMediaDocuments(treeUri)
        if (documents.isEmpty()) {
            throw IllegalStateException(appContext.getString(R.string.error_folder_no_media))
        }
        val created = mutableListOf<WorkspaceEntry>()
        try {
            documents.forEachIndexed { index, document ->
                currentCoroutineContext().ensureActive()
                val isVideo = document.mimeType.startsWith("video/")
                created += copyOne(
                    uri = document.uri,
                    fileName = document.name,
                    mimeType = document.mimeType,
                    dateTaken = document.lastModified,
                    width = 0,
                    height = 0,
                    source = treeUri.toString(),
                    mediaKind = if (isVideo) "VIDEO" else "IMAGE",
                    durationMs = 0L
                )
                onProgress(index + 1, documents.size)
            }
            append(created)
            created
        } catch (e: CancellationException) {
            created.forEach { runCatching { File(it.filePath).delete() } }
            throw e
        } catch (e: Exception) {
            created.forEach { runCatching { File(it.filePath).delete() } }
            throw e
        }
    }

    suspend fun remove(entry: WorkspaceEntry) = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching { File(entry.filePath).delete() }
            val updated = _entries.value.filterNot { it.id == entry.id }
            writeIndex(updated)
            _entries.value = updated
        }
    }

    suspend fun move(entryId: String, delta: Int) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val list = _entries.value.toMutableList()
            val from = list.indexOfFirst { it.id == entryId }
            if (from < 0) return@withLock
            val to = (from + delta).coerceIn(0, list.lastIndex)
            if (to == from) return@withLock
            val item = list.removeAt(from)
            list.add(to, item)
            writeIndex(list)
            _entries.value = list
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock {
            _entries.value.forEach { runCatching { File(it.filePath).delete() } }
            writeIndex(emptyList())
            _entries.value = emptyList()
        }
    }

    private val exporter = WorkspaceExporter(appContext)

    /** 작업공간 복사본을 완료 폴더로 저장합니다. 실제 저장 로직은 [WorkspaceExporter]에 있습니다. */
    suspend fun exportToOutputFolder(
        entries: List<WorkspaceEntry>,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): Int = exporter.exportToOutputFolder(entries, onProgress)


    private suspend fun copyOne(
        uri: Uri,
        fileName: String,
        mimeType: String,
        dateTaken: Long,
        width: Int,
        height: Int,
        source: String?,
        mediaKind: String = "IMAGE",
        durationMs: Long = 0L
    ): WorkspaceEntry {
        val ext = extensionFor(mimeType, fileName)
        val file = File(workspaceDir, "${UUID.randomUUID()}.$ext")
        try {
            resolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> copyCancellable(input, output) }
            } ?: throw IllegalStateException(appContext.getString(R.string.error_read_file_named, fileName))
        } catch (e: Exception) {
            runCatching { file.delete() }
            throw e
        }

        val (decodedWidth, decodedHeight) = if (width > 0 && height > 0) {
            width to height
        } else {
            readDimensions(file)
        }
        val now = System.currentTimeMillis()
        return WorkspaceEntry(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            filePath = file.absolutePath,
            mimeType = mimeType,
            size = file.length(),
            dateTaken = if (dateTaken > 0) dateTaken else now,
            width = decodedWidth,
            height = decodedHeight,
            source = source,
            addedAt = now,
            mediaKind = mediaKind,
            durationMs = durationMs
        )
    }

    private suspend fun append(newEntries: List<WorkspaceEntry>) {
        if (newEntries.isEmpty()) return
        mutex.withLock {
            val updated = _entries.value + newEntries
            writeIndex(updated)
            _entries.value = updated
        }
    }

    private data class DocumentItem(
        val uri: Uri,
        val name: String,
        val mimeType: String,
        val lastModified: Long
    )

    private fun listMediaDocuments(treeUri: Uri): List<DocumentItem> {
        val treeDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocumentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val result = mutableListOf<DocumentItem>()
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val dateIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            if (idIndex < 0 || mimeIndex < 0) return@use
            while (cursor.moveToNext()) {
                val mime = cursor.getString(mimeIndex) ?: continue
                if (!mime.startsWith("image/") && !mime.startsWith("video/")) continue
                val documentId = cursor.getString(idIndex) ?: continue
                val name = if (nameIndex >= 0) {
                    cursor.getString(nameIndex) ?: "media"
                } else {
                    "media"
                }
                val lastModified = if (dateIndex >= 0 && !cursor.isNull(dateIndex)) {
                    cursor.getLong(dateIndex)
                } else {
                    0L
                }
                result += DocumentItem(
                    uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId),
                    name = name,
                    mimeType = mime,
                    lastModified = lastModified
                )
            }
        }
        return result
    }

    private fun readDimensions(file: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { file.inputStream().use { BitmapFactory.decodeStream(it, null, options) } }
        return options.outWidth.coerceAtLeast(0) to options.outHeight.coerceAtLeast(0)
    }

    private fun readIndex(): List<WorkspaceEntry> = try {
        if (!indexFile.exists()) {
            emptyList()
        } else {
            val array = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        WorkspaceEntry(
                            id = obj.getString("id"),
                            fileName = obj.getString("fileName"),
                            filePath = obj.getString("filePath"),
                            mimeType = obj.optString("mimeType", "image/jpeg"),
                            size = obj.optLong("size"),
                            dateTaken = obj.optLong("dateTaken"),
                            width = obj.optInt("width"),
                            height = obj.optInt("height"),
                            source = obj.optString("source").takeIf { it.isNotEmpty() },
                            addedAt = obj.optLong("addedAt"),
                            mediaKind = obj.optString("mediaKind", "IMAGE"),
                            durationMs = obj.optLong("durationMs", 0L)
                        )
                    )
                }
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun writeIndex(entries: List<WorkspaceEntry>) {
        try {
            val array = JSONArray()
            entries.forEach { entry ->
                array.put(
                    JSONObject().apply {
                        put("id", entry.id)
                        put("fileName", entry.fileName)
                        put("filePath", entry.filePath)
                        put("mimeType", entry.mimeType)
                        put("size", entry.size)
                        put("dateTaken", entry.dateTaken)
                        put("width", entry.width)
                        put("height", entry.height)
                        put("source", entry.source ?: "")
                        put("addedAt", entry.addedAt)
                        put("mediaKind", entry.mediaKind)
                        put("durationMs", entry.durationMs)
                    }
                )
            }
            writeTextAtomically(indexFile, array.toString())
        } catch (e: Exception) {
            // 인덱스 저장 실패는 작업공간 사용을 막지 않습니다.
        }
    }

    private fun extensionFor(mimeType: String, fileName: String): String {
        val fromMime = when {
            mimeType.contains("png") -> "png"
            mimeType.contains("webp") -> "webp"
            mimeType.contains("gif") -> "gif"
            mimeType.contains("heic") || mimeType.contains("heif") -> "heic"
            mimeType.contains("3gpp2") -> "3g2"
            mimeType.contains("3gpp") -> "3gp"
            mimeType.contains("mp2t") -> "ts"
            mimeType.contains("x-msvideo") -> "avi"
            mimeType.contains("x-ms-wmv") || mimeType.contains("x-ms-asf") -> "wmv"
            mimeType.contains("m4v") -> "m4v"
            mimeType.contains("mp4") -> "mp4"
            mimeType.contains("quicktime") -> "mov"
            mimeType.contains("matroska") -> "mkv"
            mimeType.contains("webm") -> "webm"
            mimeType.startsWith("video/") -> "mp4"
            else -> null
        }
        if (fromMime != null) return fromMime
        val dot = fileName.lastIndexOf('.')
        if (dot >= 0 && dot < fileName.length - 1) {
            val ext = fileName.substring(dot + 1).lowercase().filter { it.isLetterOrDigit() }
            if (ext.length in 1..5) return ext
        }
        return "jpg"
    }
}
