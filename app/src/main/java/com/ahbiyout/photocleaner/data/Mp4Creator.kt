package com.ahbiyout.photocleaner.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

data class Mp4Result(
    val uri: Uri?,
    val path: String,
    val bytes: Long
)

/**
 * 선택한 사진들을 천천히 확대되는(Ken Burns) 효과와 함께 MP4 동영상으로 만듭니다.
 * 전용 라이브러리 없이 Android 기본 MediaCodec/MediaMuxer만 사용합니다.
 */
class Mp4Creator(private val context: Context) {

    private val resolver = context.contentResolver

    suspend fun createMp4(
        photos: List<Photo>,
        onProgress: (Int, Int) -> Unit
    ): Mp4Result = withContext(Dispatchers.IO) {
        if (photos.isEmpty()) throw IllegalArgumentException("사진이 선택되지 않았습니다.")

        // 순서는 호출자(ViewModel)가 결정합니다. 작업공간 순서를 그대로 유지하기 위함입니다.
        val targets = photos
        val framesPerPhoto = (TOTAL_TARGET_FRAMES / targets.size).coerceIn(12, 48)
        val totalFrames = targets.size * framesPerPhoto

        val firstBitmap = decodeSampled(targets[0].uri, MAX_SOURCE_DIM)
            ?: throw IllegalStateException("이미지를 읽을 수 없습니다.")
        val (frameWidth, frameHeight) = evenDimensions(firstBitmap)
        firstBitmap.recycle()

        val fileName = "slideshow_${System.currentTimeMillis()}.mp4"
        val destination = openDestination(fileName)
        var muxer: MediaMuxer? = null
        var encoder: MediaCodec? = null
        var muxerStarted = false

        try {
            muxer = destination.createMuxer()
            val choice = chooseEncoder()
            val format = MediaFormat.createVideoFormat(
                choice.mime,
                frameWidth,
                frameHeight
            ).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, choice.colorFormat)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            encoder = MediaCodec.createEncoderByType(choice.mime)
            android.util.Log.i("Mp4Creator", "encoder=${choice.mime} colorFormat=${choice.colorFormat}")
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val inputFormat = encoder.inputFormat
            val stride = if (inputFormat.containsKey(MediaFormat.KEY_STRIDE)) {
                inputFormat.getInteger(MediaFormat.KEY_STRIDE)
            } else {
                frameWidth
            }.coerceAtLeast(frameWidth)
            val sliceHeight = if (inputFormat.containsKey(MediaFormat.KEY_SLICE_HEIGHT)) {
                inputFormat.getInteger(MediaFormat.KEY_SLICE_HEIGHT)
            } else {
                frameHeight
            }.coerceAtLeast(frameHeight)

            val sys = FrameIterator(resolver, targets, framesPerPhoto, frameWidth, frameHeight)
            var trackIndex = -1
            var inputEof = false
            var outputEof = false
            var ptsUs = 0L
            var completedFrames = 0
            val bufferInfo = MediaCodec.BufferInfo()

            try {
                while (!outputEof) {
                    currentCoroutineContext().ensureActive()
                    var madeProgress = false

                    var outIndex = encoder.dequeueOutputBuffer(bufferInfo, 0)
                    if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        trackIndex = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                        madeProgress = true
                        outIndex = encoder.dequeueOutputBuffer(bufferInfo, 0)
                    }
                    while (outIndex >= 0) {
                        val outBuffer = encoder.getOutputBuffer(outIndex)
                        if (outBuffer != null) {
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                                bufferInfo.size = 0
                            }
                            if (bufferInfo.size > 0 && muxerStarted) {
                                outBuffer.position(bufferInfo.offset)
                                outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(trackIndex, outBuffer, bufferInfo)
                            }
                        }
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputEof = true
                        }
                        encoder.releaseOutputBuffer(outIndex, false)
                        madeProgress = true
                        outIndex = encoder.dequeueOutputBuffer(bufferInfo, 0)
                    }

                    if (!outputEof && !inputEof) {
                        val inIndex = encoder.dequeueInputBuffer(0)
                        if (inIndex >= 0) {
                            val frame = sys.next()
                            val inputBuffer = encoder.getInputBuffer(inIndex)
                            if (frame == null || inputBuffer == null) {
                                frame?.recycle()
                                encoder.queueInputBuffer(
                                    inIndex, 0, 0, ptsUs,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputEof = true
                            } else {
                                try {
                                    val yuv = bitmapToYuv420(frame)
                                    val size = fillInputBuffer(
                                        inputBuffer, yuv, frameWidth, frameHeight, stride, sliceHeight,
                                        semiPlanar = choice.colorFormat ==
                                            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                                    )
                                    encoder.queueInputBuffer(inIndex, 0, size, ptsUs, 0)
                                } finally {
                                    frame.recycle()
                                }
                                ptsUs += 1_000_000L / FPS
                                completedFrames++
                                onProgress(completedFrames, totalFrames)
                            }
                            madeProgress = true
                        }
                    }

                    if (!madeProgress) {
                        delay(10)
                    }
                }
            } finally {
                sys.close()
            }

            if (muxerStarted) {
                try {
                    muxer.stop()
                } catch (e: Exception) {
                    // 이미 중지된 경우 무시
                }
                muxerStarted = false
            }
            encoder.stop()
            encoder.release()
            encoder = null
            muxer.release()
            muxer = null

            val resultBytes = destination.size()
            destination.finish()
            Mp4Result(destination.uri, destination.path, resultBytes)
        } catch (e: Exception) {
            try {
                encoder?.stop()
            } catch (ignored: Exception) {
            }
            try {
                encoder?.release()
            } catch (ignored: Exception) {
            }
            try {
                if (muxerStarted) muxer?.stop()
            } catch (ignored: Exception) {
            }
            try {
                muxer?.release()
            } catch (ignored: Exception) {
            }
            destination.abort()
            throw e
        }
    }

    private fun evenDimensions(bitmap: Bitmap): Pair<Int, Int> {
        val scale = minOf(
            MAX_FRAME_DIM.toFloat() / bitmap.width,
            MAX_FRAME_DIM.toFloat() / bitmap.height
        )
        var w = (bitmap.width * scale).toInt()
        var h = (bitmap.height * scale).toInt()
        w = (w / 2 * 2).coerceAtLeast(16)
        h = (h / 2 * 2).coerceAtLeast(16)
        return w to h
    }

    private fun bitmapToYuv420(bitmap: Bitmap): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val yuv = ByteArray(width * height * 3 / 2)
        val uvWidth = width / 2
        for (y in 0 until height) {
            for (x in 0 until width) {
                val argb = pixels[y * width + x]
                val r = (argb shr 16) and 0xFF
                val g = (argb shr 8) and 0xFF
                val b = argb and 0xFF
                val yy = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yuv[y * width + x] = yy.coerceIn(0, 255).toByte()
                if (x % 2 == 0 && y % 2 == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    val uvIndex = width * height + (y / 2) * uvWidth + (x / 2)
                    yuv[uvIndex] = u.coerceIn(0, 255).toByte()
                    yuv[uvIndex + width * height / 4] = v.coerceIn(0, 255).toByte()
                }
            }
        }
        return yuv
    }

    private fun fillInputBuffer(
        buffer: ByteBuffer,
        yuv: ByteArray,
        width: Int,
        height: Int,
        stride: Int,
        sliceHeight: Int,
        semiPlanar: Boolean
    ): Int {
        buffer.clear()
        val ySize = stride * sliceHeight
        val chromaStride = stride / 2
        val uvSize = chromaStride * (sliceHeight / 2)
        for (y in 0 until height) {
            buffer.position(y * stride)
            buffer.put(yuv, y * width, width)
        }
        val uOffset = width * height
        val vOffset = width * height + width * height / 4
        if (semiPlanar) {
            // NV12: U,V 샘플을 한 행에 교차 배치 (행 바이트 수 = stride)
            for (cy in 0 until height / 2) {
                buffer.position(ySize + cy * stride)
                for (cx in 0 until width / 2) {
                    buffer.put(yuv[uOffset + cy * (width / 2) + cx])
                    buffer.put(yuv[vOffset + cy * (width / 2) + cx])
                }
            }
            return ySize + stride * (sliceHeight / 2)
        }
        var offset = ySize
        for (cy in 0 until height / 2) {
            buffer.position(offset + cy * chromaStride)
            buffer.put(yuv, uOffset + cy * (width / 2), width / 2)
        }
        offset += uvSize
        for (cy in 0 until height / 2) {
            buffer.position(offset + cy * chromaStride)
            buffer.put(yuv, vOffset + cy * (width / 2), width / 2)
        }
        return ySize + 2 * uvSize
    }

    private data class EncoderChoice(val mime: String, val colorFormat: Int)

    /**
     * 기기마다 지원하는 인코더/컬러 포맷이 달라서(AVC/HEVC/MPEG-4, Planar/SemiPlanar),
     * 사용 가능한 조합을 순서대로 탐색합니다.
     */
    private fun chooseEncoder(): EncoderChoice {
        val candidates = listOf(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            MediaFormat.MIMETYPE_VIDEO_HEVC,
            MediaFormat.MIMETYPE_VIDEO_MPEG4
        )
        for (mime in candidates) {
            try {
                val codec = MediaCodec.createEncoderByType(mime)
                try {
                    val caps = codec.codecInfo.getCapabilitiesForType(mime)
                    val color = when {
                        caps.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) ->
                            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
                        caps.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) ->
                            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                        else -> -1
                    }
                    if (color != -1) return EncoderChoice(mime, color)
                } finally {
                    codec.release()
                }
            } catch (e: Exception) {
                android.util.Log.w("Mp4Creator", "encoder unavailable: $mime", e)
            }
        }
        return EncoderChoice(
            MediaFormat.MIMETYPE_VIDEO_AVC,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
        )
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

    private class FrameIterator(
        private val resolver: android.content.ContentResolver,
        private val targets: List<Photo>,
        private val framesPerPhoto: Int,
        private val frameWidth: Int,
        private val frameHeight: Int
    ) {
        private var index = 0
        private var frameInPhoto = 0
        private var source: Bitmap? = null
        private var cropWidth = 1
        private var cropHeight = 1
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        fun close() {
            source?.recycle()
            source = null
        }

        fun next(): Bitmap? {
            while (index < targets.size) {
                if (source == null && !loadNext()) return null
                val bmp = source ?: return null
                val t = if (framesPerPhoto <= 1) {
                    0f
                } else {
                    frameInPhoto.toFloat() / (framesPerPhoto - 1)
                }
                val zoom = 1f + 0.12f * t
                val visibleW = (cropWidth / zoom).toInt().coerceAtLeast(1)
                val visibleH = (cropHeight / zoom).toInt().coerceAtLeast(1)
                val left = (bmp.width - visibleW) / 2
                val top = (bmp.height - visibleH) / 2
                val frame = Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(frame)
                    canvas.drawBitmap(
                        bmp,
                        Rect(left, top, left + visibleW, top + visibleH),
                        Rect(0, 0, frameWidth, frameHeight),
                        paint
                    )
                } catch (e: Exception) {
                    frame.recycle()
                    throw e
                }
                frameInPhoto++
                if (frameInPhoto >= framesPerPhoto) {
                    bmp.recycle()
                    source = null
                    index++
                }
                return frame
            }
            return null
        }

        private fun loadNext(): Boolean {
            while (index < targets.size) {
                val bmp = decodeSampled(targets[index].uri)
                if (bmp == null) {
                    index++
                    continue
                }
                val targetAspect = frameWidth.toFloat() / frameHeight.toFloat()
                if (bmp.width.toFloat() / bmp.height.toFloat() > targetAspect) {
                    cropHeight = bmp.height
                    cropWidth = (bmp.height * targetAspect).toInt().coerceAtLeast(1)
                } else {
                    cropWidth = bmp.width
                    cropHeight = (bmp.width / targetAspect).toInt().coerceAtLeast(1)
                }
                source = bmp
                frameInPhoto = 0
                return true
            }
            return false
        }

        private fun decodeSampled(uri: Uri): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SOURCE_DIM) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            return try {
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            } catch (e: Exception) {
                null
            }
        }

        companion object {
            private const val MAX_SOURCE_DIM = 800
        }
    }

    private inner class Mp4Destination(
        val uri: Uri?,
        val path: String,
        private val file: File?,
        private val pfd: ParcelFileDescriptor?
    ) {
        fun createMuxer(): MediaMuxer {
            return if (uri != null && pfd != null) {
                MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            } else {
                val targetFile = file ?: throw IllegalStateException("저장 위치를 만들 수 없습니다.")
                MediaMuxer(targetFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            }
        }

        fun finish() {
            try {
                pfd?.close()
            } catch (e: Exception) {
                // 무시
            }
            if (uri != null) {
                val done = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
            } else if (file != null) {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    arrayOf("video/mp4"),
                    null
                )
            }
        }

        fun abort() {
            try {
                pfd?.close()
            } catch (e: Exception) {
                // 무시
            }
            if (uri != null) {
                resolver.delete(uri, null, null)
            } else {
                file?.delete()
            }
        }

        fun size(): Long {
            file?.let { return it.length() }
            return try {
                pfd?.statSize ?: -1L
            } catch (e: Exception) {
                -1L
            }
        }
    }

    private fun openDestination(fileName: String): Mp4Destination {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_MOVIES}/PhotoCleaner"
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("저장 위치를 만들 수 없습니다.")
            val pfd = resolver.openFileDescriptor(uri, "rw")
                ?: throw IllegalStateException("파일을 열 수 없습니다.")
            Mp4Destination(uri, uri.toString(), null, pfd)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "PhotoCleaner"
            )
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, fileName)
            Mp4Destination(null, file.absolutePath, file, null)
        }
    }

    companion object {
        private const val MAX_FRAME_DIM = 480
        private const val MAX_SOURCE_DIM = 800
        private const val FPS = 24
        private const val BIT_RATE = 2_500_000
        private const val TOTAL_TARGET_FRAMES = 240
    }
}
