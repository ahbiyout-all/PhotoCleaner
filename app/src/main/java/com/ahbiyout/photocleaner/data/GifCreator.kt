package com.ahbiyout.photocleaner.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.media.MediaScannerConnection
import android.provider.MediaStore
import com.ahbiyout.photocleaner.R
import com.ahbiyout.photocleaner.util.GifEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

data class GifResult(
    val uri: Uri?,
    val path: String,
    val bytes: Long
)

/**
 * 선택한 사진들을 천천히 확대되는(Ken Burns) 효과와 함께
 * 움직이는 GIF 파일로 만들어 사진 폴더에 저장합니다.
 */
class GifCreator(private val context: Context) {

    private val resolver = context.contentResolver

    suspend fun createGif(
        photos: List<Photo>,
        onProgress: (Int, Int) -> Unit
    ): GifResult = withContext(Dispatchers.IO) {
        if (photos.isEmpty()) throw IllegalArgumentException(context.getString(R.string.error_no_photos_selected))

        // 순서는 호출자(ViewModel)가 결정합니다. 작업공간 순서를 그대로 유지하기 위함입니다.
        val targets = photos
        val framesPerPhoto = (TOTAL_TARGET_FRAMES / targets.size).coerceIn(4, 12)
        val totalFrames = targets.size * framesPerPhoto
        val fileName = "slideshow_${System.currentTimeMillis()}.gif"

        val destination = openDestination(fileName)
        try {
            destination.stream.use { stream ->
                val encoder = GifEncoder(stream)
                var frameWidth = 0
                var frameHeight = 0
                var completed = 0

                val paint = Paint(Paint.FILTER_BITMAP_FLAG)

                for (photo in targets) {
                    currentCoroutineContext().ensureActive()
                    val source = decodeSampled(photo.uri, MAX_SOURCE_DIM) ?: continue
                    try {
                        if (frameWidth == 0) {
                            val scale = minOf(
                                MAX_FRAME_DIM.toFloat() / source.width,
                                MAX_FRAME_DIM.toFloat() / source.height
                            )
                            frameWidth = (source.width * scale).toInt().coerceAtLeast(16)
                            frameHeight = (source.height * scale).toInt().coerceAtLeast(16)
                            encoder.begin(frameWidth, frameHeight)
                        }

                        val targetAspect = frameWidth.toFloat() / frameHeight.toFloat()
                        val fullCropWidth: Int
                        val fullCropHeight: Int
                        if (source.width.toFloat() / source.height.toFloat() > targetAspect) {
                            fullCropHeight = source.height
                            fullCropWidth = (source.height * targetAspect).toInt()
                        } else {
                            fullCropWidth = source.width
                            fullCropHeight = (source.width / targetAspect).toInt()
                        }

                        for (frameIndex in 0 until framesPerPhoto) {
                            currentCoroutineContext().ensureActive()
                            val t = if (framesPerPhoto <= 1) {
                                0f
                            } else {
                                frameIndex.toFloat() / (framesPerPhoto - 1)
                            }
                            val zoom = 1f + 0.12f * t
                            val cropW = (fullCropWidth / zoom).toInt().coerceAtLeast(1)
                            val cropH = (fullCropHeight / zoom).toInt().coerceAtLeast(1)
                            val left = (source.width - cropW) / 2
                            val top = (source.height - cropH) / 2
                            val srcRect = Rect(left, top, left + cropW, top + cropH)
                            val dstRect = Rect(0, 0, frameWidth, frameHeight)

                            val frameBitmap = Bitmap.createBitmap(
                                frameWidth,
                                frameHeight,
                                Bitmap.Config.ARGB_8888
                            )
                            try {
                                val canvas = Canvas(frameBitmap)
                                canvas.drawBitmap(source, srcRect, dstRect, paint)
                                val pixels = IntArray(frameWidth * frameHeight)
                                frameBitmap.getPixels(
                                    pixels, 0, frameWidth, 0, 0, frameWidth, frameHeight
                                )
                                encoder.addFrame(pixels, frameWidth, frameHeight, DELAY_CENTIS)
                            } finally {
                                frameBitmap.recycle()
                            }
                            completed++
                            onProgress(completed, totalFrames)
                        }
                    } finally {
                        source.recycle()
                    }
                }

                if (frameWidth == 0) {
                    throw IllegalStateException(context.getString(R.string.error_read_image))
                }
                encoder.finish()
            }
            destination.finish()
            GifResult(destination.uri, destination.path, destination.size())
        } catch (e: Exception) {
            destination.abort()
            throw e
        }
    }

    private fun decodeSampled(uri: Uri, maxDimension: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDimension) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return try {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (e: Exception) {
            null
        }
    }

    private inner class Destination(
        val stream: OutputStream,
        val uri: Uri?,
        val path: String,
        private val file: File?,
        private val finishAction: () -> Unit,
        private val abortAction: () -> Unit
    ) {
        fun finish() = finishAction()
        fun abort() = abortAction()
        fun size(): Long = file?.length() ?: uri?.let {
            try {
                resolver.openAssetFileDescriptor(it, "r")?.use { fd -> fd.length }
            } catch (e: Exception) {
                -1L
            }
        } ?: -1L
    }

    private fun openDestination(fileName: String): Destination {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/gif")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/PhotoCleaner"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException(context.getString(R.string.error_create_save_location))
            val stream = resolver.openOutputStream(uri)
                ?: throw IllegalStateException(context.getString(R.string.error_open_file))
            Destination(
                stream = stream,
                uri = uri,
                path = uri.toString(),
                file = null,
                finishAction = {
                    val done = ContentValues().apply {
                        put(MediaStore.Images.Media.IS_PENDING, 0)
                    }
                    resolver.update(uri, done, null, null)
                },
                abortAction = { resolver.delete(uri, null, null) }
            )
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "PhotoCleaner"
            )
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, fileName)
            Destination(
                stream = FileOutputStream(file),
                uri = null,
                path = file.absolutePath,
                file = file,
                finishAction = {
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(file.absolutePath),
                        arrayOf("image/gif"),
                        null
                    )
                },
                abortAction = { file.delete() }
            )
        }
    }

    companion object {
        private const val MAX_FRAME_DIM = 480
        private const val MAX_SOURCE_DIM = 800
        private const val DELAY_CENTIS = 10
        private const val TOTAL_TARGET_FRAMES = 96
    }
}
