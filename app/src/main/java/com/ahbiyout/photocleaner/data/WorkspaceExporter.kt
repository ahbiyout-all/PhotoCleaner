package com.ahbiyout.photocleaner.data

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.ahbiyout.photocleaner.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 작업공간 복사본을 갤러리에서 보이는 완료 폴더로 저장합니다.
 * 날짜별·작업별로 구분해 사진은 Pictures/PhotoCleaner/완료작업/<날짜>/<작업-시각>,
 * 동영상은 Movies/PhotoCleaner/완료작업/<날짜>/<작업-시각> 폴더에 저장합니다.
 * 작업공간 원본 복사본은 그대로 둡니다.
 */
internal class WorkspaceExporter(context: Context) {
    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver

    suspend fun exportToOutputFolder(
        entries: List<WorkspaceEntry>,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): Int = withContext(Dispatchers.IO) {
        val now = Date()
        val dayFolder = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now)
        val batchFolder = "작업-" + SimpleDateFormat("yyyyMMdd-HHmmss_SSS", Locale.US).format(now)
        var saved = 0
        val usedNames = mutableSetOf<String>()
        entries.forEachIndexed { index, entry ->
            currentCoroutineContext().ensureActive()
            val baseName = File(entry.fileName).name.ifBlank { File(entry.filePath).name }
            val displayName = uniqueDisplayName(baseName, usedNames)
            saveCopyToOutputFolder(entry, dayFolder, batchFolder, displayName)
            saved++
            onProgress(index + 1, entries.size)
        }
        saved
    }

    private suspend fun saveCopyToOutputFolder(
        entry: WorkspaceEntry,
        dayFolder: String,
        batchFolder: String,
        displayName: String
    ) {
        val source = File(entry.filePath)
        if (!source.exists()) {
            throw IllegalStateException(appContext.getString(R.string.error_missing_workspace_file, entry.fileName))
        }
        val isVideo = entry.mediaKind == "VIDEO" || entry.mimeType.startsWith("video/")
        val mimeType = entry.mimeType.ifBlank {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                displayName.substringAfterLast('.', "").lowercase()
            ) ?: if (isVideo) "video/mp4" else "image/jpeg"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val relativePath = if (isVideo) {
                "${Environment.DIRECTORY_MOVIES}/PhotoCleaner/완료작업/$dayFolder/$batchFolder"
            } else {
                "${Environment.DIRECTORY_PICTURES}/PhotoCleaner/완료작업/$dayFolder/$batchFolder"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException(appContext.getString(R.string.error_create_save_location_named, displayName))
            try {
                resolver.openOutputStream(uri)?.use { output ->
                    source.inputStream().use { input -> copyCancellable(input, output) }
                } ?: throw IllegalStateException(appContext.getString(R.string.error_open_file_named, displayName))
                val done = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
            } catch (e: CancellationException) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val baseDir = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
            @Suppress("DEPRECATION")
            val dir = File(
                File(File(Environment.getExternalStoragePublicDirectory(baseDir), "PhotoCleaner"), "완료작업"),
                dayFolder
            ).let { File(it, batchFolder) }
            if (!dir.exists()) dir.mkdirs()
            val target = uniqueFile(dir, displayName)
            try {
                source.inputStream().use { input ->
                    target.outputStream().use { output -> copyCancellable(input, output) }
                }
            } catch (e: CancellationException) {
                runCatching { target.delete() }
                throw e
            } catch (e: Exception) {
                runCatching { target.delete() }
                throw e
            }
            MediaScannerConnection.scanFile(appContext, arrayOf(target.absolutePath), arrayOf(mimeType), null)
        }
    }

    private fun uniqueFile(dir: File, displayName: String): File {
        var candidate = File(dir, displayName)
        if (!candidate.exists()) return candidate
        val nameWithoutExt = displayName.substringBeforeLast('.', displayName)
        val ext = displayName.substringAfterLast('.', "")
        var counter = 1
        while (true) {
            val name = if (ext.isEmpty()) "${nameWithoutExt}_$counter" else "${nameWithoutExt}_$counter.$ext"
            candidate = File(dir, name)
            if (!candidate.exists()) return candidate
            counter++
        }
    }

}

/** 같은 배치에서 중복된 파일 이름에 `_1`, `_2` 접미사를 붙여 충돌을 피합니다. */
internal fun uniqueDisplayName(displayName: String, usedNames: MutableSet<String>): String {
    if (usedNames.add(displayName)) return displayName
    val nameWithoutExt = displayName.substringBeforeLast('.', displayName)
    val ext = displayName.substringAfterLast('.', "")
    var counter = 1
    while (true) {
        val candidate = if (ext.isEmpty()) "${nameWithoutExt}_$counter" else "${nameWithoutExt}_$counter.$ext"
        if (usedNames.add(candidate)) return candidate
        counter++
    }
}

/** 큰 파일 복사 중에도 취소할 수 있도록 청크마다 취소 여부를 확인합니다. */
internal suspend fun copyCancellable(input: InputStream, output: OutputStream) {
    val buffer = ByteArray(8 * 1024)
    while (true) {
        currentCoroutineContext().ensureActive()
        val read = input.read(buffer)
        if (read < 0) break
        if (read > 0) output.write(buffer, 0, read)
    }
}
