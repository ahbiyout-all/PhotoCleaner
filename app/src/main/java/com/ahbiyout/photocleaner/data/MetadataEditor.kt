package com.ahbiyout.photocleaner.data

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.ahbiyout.photocleaner.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.channels.FileChannel
import java.util.Locale

class MetadataUnsupportedException(message: String) : Exception(message)
class MetadataInputException(message: String) : Exception(message)
class MetadataVerificationException(message: String) : Exception(message)

data class MetadataCopyResult(
    val displayName: String,
    val size: Long,
    val isVideo: Boolean
)

/**
 * 사진·동영상의 메타데이터를 수정하거나 전체 삭제해 새 사본으로 저장합니다.
 * 원본은 변경하지 않으며, 사진은 `Pictures/PhotoCleaner`,
 * 동영상(MP4/MOV/M4V)은 `Movies/PhotoCleaner`에 저장합니다.
 */
class MetadataEditor(context: Context) {
    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver

    fun supports(photo: Photo): Boolean = when (photo.mediaKind) {
        MediaKind.VIDEO -> Mp4MetadataEditor.isSupported(photo.name, photo.mimeType)
        MediaKind.IMAGE -> detectPhotoContainer(photo.name, photo.mimeType) != null
    }

    suspend fun readFields(photo: Photo): MetadataFields = withContext(Dispatchers.IO) {
        if (photo.mediaKind == MediaKind.VIDEO) {
            if (!supports(photo)) return@withContext MetadataFields()
            try {
                withReadableChannel(photo.uri) { channel, size ->
                    val video = Mp4MetadataEditor.read(channel, size)
                    MetadataFields(dateTime = video.dateTime, title = video.title)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MetadataFields()
            }
        } else {
            ExifReader.readEditable(resolver, photo.uri)
        }
    }

    suspend fun saveCopy(
        photo: Photo,
        fields: MetadataFields,
        removeAll: Boolean,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): MetadataCopyResult = withContext(Dispatchers.IO) {
        val coroutine = currentCoroutineContext()
        val checkCancelled: () -> Unit = { coroutine.ensureActive() }
        if (!supports(photo)) {
            throw MetadataUnsupportedException(appContext.getString(R.string.error_metadata_unsupported))
        }
        if (!removeAll && !MetadataDate.isValidInput(fields.dateTime)) {
            throw MetadataInputException(appContext.getString(R.string.error_metadata_invalid_date))
        }
        onProgress(0, 1)
        val isVideo = photo.mediaKind == MediaKind.VIDEO
        val displayName = uniqueDestinationName(photo, isVideo)
        val result = if (isVideo) {
            saveVideoCopy(photo, fields, removeAll, displayName, checkCancelled)
        } else {
            savePhotoCopy(photo, fields, removeAll, displayName, checkCancelled)
        }
        onProgress(1, 1)
        result
    }

    private suspend fun savePhotoCopy(
        photo: Photo,
        fields: MetadataFields,
        removeAll: Boolean,
        displayName: String,
        checkCancelled: () -> Unit
    ): MetadataCopyResult {
        val format = detectPhotoContainer(photo.name, photo.mimeType)
            ?: throw MetadataUnsupportedException(appContext.getString(R.string.error_metadata_unsupported))
        val workDir = File(appContext.cacheDir, "metadata").apply { mkdirs() }
        val token = "${System.nanoTime()}_${System.identityHashCode(photo)}"
        val sourceCopy = File(workDir, "src_$token")
        val clean = File(workDir, "clean_$token")
        try {
            val input = resolver.openInputStream(photo.uri)
                ?: throw IllegalStateException(appContext.getString(R.string.error_metadata_open_source))
            input.use { stream ->
                FileOutputStream(sourceCopy).use { output ->
                    copyCancellable(stream, output)
                }
            }
            checkCancelled()
            val orientation = readPhotoOrientation(sourceCopy)
            stripPhotoMetadata(sourceCopy, clean, format)
            runCatching { sourceCopy.delete() }
            checkCancelled()
            if (!removeAll) {
                applyPhotoFields(clean, fields, orientation)
            } else if (orientation != ExifInterface.ORIENTATION_NORMAL) {
                // 회전 정보는 개인정보가 아니므로, 전체 삭제 후에도 사진이 바로 서게 유지합니다.
                val exif = ExifInterface(clean.absolutePath)
                exif.setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                exif.saveAttributes()
            }
            verifyPhotoFile(clean, fields, removeAll)
            checkCancelled()
            val size = clean.length()
            publishFile(clean, displayName, mimeTypeForPhotoFormat(format), isVideo = false)
            return MetadataCopyResult(displayName, size, isVideo = false)
        } finally {
            runCatching { sourceCopy.delete() }
            runCatching { clean.delete() }
        }
    }

    private suspend fun saveVideoCopy(
        photo: Photo,
        fields: MetadataFields,
        removeAll: Boolean,
        displayName: String,
        checkCancelled: () -> Unit
    ): MetadataCopyResult {
        val mimeType = videoMimeType(photo, displayName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeFolder(true))
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException(appContext.getString(R.string.error_metadata_create_output, displayName))
            try {
                resolver.openOutputStream(uri)?.use { output ->
                    withReadableChannel(photo.uri) { channel, size ->
                        Mp4MetadataEditor.write(
                            channel = channel,
                            sourceSize = size,
                            output = output,
                            fields = fields,
                            stripAll = removeAll,
                            checkCancelled = checkCancelled
                        )
                    }
                } ?: throw IllegalStateException(appContext.getString(R.string.error_metadata_open_output, displayName))
                checkCancelled()
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null
                )
            } catch (e: CancellationException) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            var size = 0L
            try {
                withReadableChannel(uri) { channel, channelSize ->
                    size = channelSize
                    verifyVideoFields(Mp4MetadataEditor.read(channel, channelSize), fields, removeAll)
                }
            } catch (e: MetadataVerificationException) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            } catch (e: Mp4FormatException) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            } catch (e: CancellationException) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            } catch (e: Exception) {
                // 저장은 끝났고 읽기만 지원하지 않는 저장소 제공자일 수 있으므로 사본을 유지합니다.
            }
            if (size <= 0L) size = querySize(uri)
            return MetadataCopyResult(displayName, size, isVideo = true)
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "PhotoCleaner")
        if (!dir.exists() && !dir.mkdirs()) {
            throw IllegalStateException(appContext.getString(R.string.error_metadata_create_output, displayName))
        }
        val target = File(dir, displayName)
        try {
            FileOutputStream(target).use { output ->
                withReadableChannel(photo.uri) { channel, size ->
                    Mp4MetadataEditor.write(
                        channel = channel,
                        sourceSize = size,
                        output = output,
                        fields = fields,
                        stripAll = removeAll,
                        checkCancelled = checkCancelled
                    )
                }
            }
            checkCancelled()
            withReadableChannel(Uri.fromFile(target)) { channel, size ->
                verifyVideoFields(Mp4MetadataEditor.read(channel, size), fields, removeAll)
            }
        } catch (e: CancellationException) {
            runCatching { target.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { target.delete() }
            throw e
        }
        MediaScannerConnection.scanFile(appContext, arrayOf(target.absolutePath), arrayOf(mimeType), null)
        return MetadataCopyResult(displayName, target.length(), isVideo = true)
    }

    private fun readPhotoOrientation(file: File): Int = try {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    } catch (e: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun applyPhotoFields(file: File, fields: MetadataFields, orientation: Int) {
        val date = MetadataDate.toExif(fields.dateTime)
        val description = fields.description.trim().ifEmpty { null }
        val model = fields.cameraModel.trim().ifEmpty { null }
        val keepOrientation = orientation != ExifInterface.ORIENTATION_NORMAL
        if (date == null && description == null && model == null && !keepOrientation) return
        val exif = ExifInterface(file.absolutePath)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, date)
        exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, date)
        exif.setAttribute(ExifInterface.TAG_DATETIME, date)
        exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, description)
        exif.setAttribute(ExifInterface.TAG_MODEL, model)
        if (keepOrientation) {
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
        }
        exif.saveAttributes()
    }

    private fun verifyPhotoFile(file: File, fields: MetadataFields, removeAll: Boolean) {
        val exif = ExifInterface(file.absolutePath)
        val storedDate = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
        val storedDescription = exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)?.trim().orEmpty()
        val storedModel = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
        val hasLocation = exif.getAttribute("GPSLatitude") != null || exif.getAttribute("GPSLongitude") != null
        val failed = MetadataVerificationException(appContext.getString(R.string.error_metadata_verify_failed))
        if (hasLocation) throw failed
        if (removeAll) {
            if (!storedDate.isNullOrEmpty() || storedDescription.isNotEmpty() || storedModel.isNotEmpty() ||
                exif.getAttribute(ExifInterface.TAG_DATETIME) != null
            ) {
                throw failed
            }
            return
        }
        val expectedDate = MetadataDate.toExif(fields.dateTime)
        val dateOk = if (expectedDate == null) {
            storedDate.isNullOrEmpty()
        } else {
            MetadataDate.fromExif(storedDate) == MetadataDate.fromExif(expectedDate)
        }
        if (!dateOk || storedDescription != fields.description.trim() || storedModel != fields.cameraModel.trim()) {
            throw failed
        }
    }

    private fun verifyVideoFields(actual: Mp4MetadataEditor.VideoFields, fields: MetadataFields, removeAll: Boolean) {
        if (removeAll) {
            if (actual.title.isNotEmpty() || actual.dateTime.isNotEmpty()) {
                throw MetadataVerificationException(appContext.getString(R.string.error_metadata_verify_failed))
            }
            return
        }
        val expectedDate = MetadataDate.parseInput(fields.dateTime)
        val actualDate = MetadataDate.parseInput(actual.dateTime)
        if (actual.title != fields.title.trim() || expectedDate != actualDate) {
            throw MetadataVerificationException(appContext.getString(R.string.error_metadata_verify_failed))
        }
    }

    private suspend fun publishFile(file: File, displayName: String, mimeType: String, isVideo: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeFolder(isVideo))
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException(appContext.getString(R.string.error_metadata_create_output, displayName))
            try {
                resolver.openOutputStream(uri)?.use { output ->
                    FileInputStream(file).use { input -> copyCancellable(input, output) }
                } ?: throw IllegalStateException(appContext.getString(R.string.error_metadata_open_output, displayName))
                currentCoroutineContext().ensureActive()
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null
                )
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
            val dir = File(Environment.getExternalStoragePublicDirectory(baseDir), "PhotoCleaner")
            if (!dir.exists() && !dir.mkdirs()) {
                throw IllegalStateException(appContext.getString(R.string.error_metadata_create_output, displayName))
            }
            val target = File(dir, displayName)
            try {
                FileInputStream(file).use { input ->
                    FileOutputStream(target).use { output -> copyCancellable(input, output) }
                }
                currentCoroutineContext().ensureActive()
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

    private fun uniqueDestinationName(photo: Photo, isVideo: Boolean): String {
        val used = existingDestinationNames(isVideo)
        return uniqueDisplayName(desiredFileName(photo, isVideo), used)
    }

    private fun desiredFileName(photo: Photo, isVideo: Boolean): String {
        val raw = photo.name.substringAfterLast('/').ifBlank { "copy_${System.currentTimeMillis()}" }
        val ext = raw.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val normalizedExt = if (isVideo) {
            if (ext in setOf("mp4", "mov", "qt", "m4v")) {
                ext
            } else {
                when (photo.mimeType.trim().lowercase(Locale.ROOT)) {
                    "video/quicktime" -> "mov"
                    "video/x-m4v", "video/m4v" -> "m4v"
                    else -> "mp4"
                }
            }
        } else {
            val format = detectPhotoContainer(photo.name, photo.mimeType) ?: PhotoContainerFormat.JPEG
            val matching = when (format) {
                PhotoContainerFormat.JPEG -> setOf("jpg", "jpeg", "jpe")
                PhotoContainerFormat.PNG -> setOf("png")
                PhotoContainerFormat.WEBP -> setOf("webp")
            }
            if (ext in matching) {
                ext
            } else {
                when (format) {
                    PhotoContainerFormat.PNG -> "png"
                    PhotoContainerFormat.WEBP -> "webp"
                    else -> "jpg"
                }
            }
        }
        val base = if (ext.isEmpty()) raw else raw.substringBeforeLast('.')
        return "${base.ifBlank { "copy_${System.currentTimeMillis()}" }}.$normalizedExt"
    }

    private fun existingDestinationNames(isVideo: Boolean): MutableSet<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            val baseDir = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(baseDir), "PhotoCleaner")
            return dir.list()?.toMutableSet() ?: mutableSetOf()
        }
        val collection = if (isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val names = mutableSetOf<String>()
        val base = relativeFolder(isVideo)
        for (path in listOf("$base/", base)) {
            try {
                resolver.query(
                    collection,
                    arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} = ?",
                    arrayOf(path),
                    null
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        cursor.getString(0)?.let { names += it }
                    }
                }
            } catch (e: Exception) {
                // 조회가 불가한 제공자에서는 같은 배치의 중복만 피하고 저장소가 이름을 조정하도록 둡니다.
            }
            if (names.isNotEmpty()) break
        }
        return names
    }

    private fun relativeFolder(isVideo: Boolean): String {
        val base = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        return "$base/PhotoCleaner"
    }

    private fun videoMimeType(photo: Photo, displayName: String): String {
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        when (ext) {
            "mov", "qt" -> return "video/quicktime"
            "m4v" -> return "video/x-m4v"
            "mp4" -> return "video/mp4"
        }
        val mime = photo.mimeType.trim().lowercase(Locale.ROOT)
        return if (mime in setOf("video/mp4", "video/quicktime", "video/x-m4v", "video/m4v")) {
            mime
        } else {
            "video/mp4"
        }
    }

    private fun querySize(uri: Uri): Long {
        return try {
            resolver.openFileDescriptor(uri, "r")?.use { it.statSize }?.takeIf { it > 0L }
                ?: resolver.query(
                    uri,
                    arrayOf(MediaStore.MediaColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
                ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    private fun <T> withReadableChannel(uri: Uri, block: (FileChannel, Long) -> T): T {
        if (uri.scheme == "file") {
            val path = uri.path
                ?: throw IllegalStateException(appContext.getString(R.string.error_metadata_open_source))
            FileInputStream(File(path)).use { input ->
                val channel = input.channel
                return block(channel, channel.size())
            }
        }
        val pfd = resolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException(appContext.getString(R.string.error_metadata_open_source))
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
            val channel = input.channel
            val size = pfd.statSize.takeIf { it > 0L } ?: channel.size()
            return block(channel, size)
        }
    }
}
