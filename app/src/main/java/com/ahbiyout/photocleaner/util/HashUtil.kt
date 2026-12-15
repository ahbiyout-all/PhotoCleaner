package com.ahbiyout.photocleaner.util

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Size
import java.io.InputStream
import java.security.MessageDigest

object HashUtil {

    private const val PARTIAL_LIMIT = 128 * 1024

    /** 파일 전체 바이트의 SHA-256. 완전히 같은 파일을 찾는 데 사용. */
    fun sha256(resolver: ContentResolver, uri: Uri): String = try {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = resolver.openInputStream(uri) ?: return ""
        input.use {
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = it.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    } catch (e: Exception) {
        ""
    }

    /** 앞부분만 읽은 부분 해시. 크기가 같은 후보를 빠르게 거르는 데 사용. */
    fun partialSha256(resolver: ContentResolver, uri: Uri, maxBytes: Int = PARTIAL_LIMIT): String = try {
        val input = resolver.openInputStream(uri) ?: return ""
        input.use { partialSha256(it, maxBytes) }
    } catch (e: Exception) {
        ""
    }

    fun partialSha256(input: InputStream, maxBytes: Int): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        var remaining = maxBytes
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            digest.update(buffer, 0, read)
            remaining -= read
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    /**
     * 썸네일에서 (차분 해시, 흐림 점수)를 한 번에 계산합니다.
     * 흐림 점수는 라플라시안 분산으로, 낮을수록 흐릿합니다.
     */
    fun thumbnailMetrics(resolver: ContentResolver, uri: Uri): Pair<Long, Double> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val bitmap = resolver.loadThumbnail(uri, Size(64, 64), null)
                return bitmapMetrics(bitmap)
            } catch (e: Exception) {
                // 폴백으로 진행
            }
        }
        return decodeMetrics(resolver, uri)
    }

    fun thumbnailDifferenceHash(resolver: ContentResolver, uri: Uri): Long =
        thumbnailMetrics(resolver, uri).first

    /**
     * 동영상 프레임에서 (대표 차분 해시, -1.0)을 계산합니다.
     * 여러 프레임을 샘플링해 안정적인 대표 해시를 고릅니다.
     */
    fun videoFrameMetrics(resolver: ContentResolver, uri: Uri, durationMs: Long = 0L): Pair<Long, Double> {
        val hashes = videoFrameHashes(resolver, uri, durationMs)
        return (hashes.firstOrNull { it != 0L } ?: 0L) to -1.0
    }

    /** 동영상의 여러 프레임에서 dHash를 샘플링합니다(유사도 비교 정확도 향상용). */
    fun videoFrameHashes(resolver: ContentResolver, uri: Uri, durationMs: Long = 0L): List<Long> {
        val retriever = MediaMetadataRetriever()
        val pfd = try { resolver.openFileDescriptor(uri, "r") } catch (e: Exception) { null }
        return try {
            if (pfd == null) return listOf(thumbnailMetrics(resolver, uri).first).filter { it != 0L }
            retriever.setDataSource(pfd.fileDescriptor)
            val duration = durationMs.takeIf { it > 0 } ?: (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L)
            val candidatesUs = if (duration > 0) {
                listOf(duration / 2, duration / 4, (duration * 3) / 4, duration / 10, (duration * 9) / 10).map { it * 1000L }
            } else {
                listOf(1_000_000L, 2_000_000L, 500_000L)
            }
            val out = ArrayList<Long>(5)
            for (timeUs in candidatesUs) {
                val bitmap = try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 96, 96)
                            ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } else {
                        @Suppress("DEPRECATION")
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                } catch (e: Exception) {
                    null
                }
                if (bitmap != null) {
                    val hash = bitmapMetrics(bitmap).first
                    bitmap.recycle()
                    if (hash != 0L && out.none { existing -> hamming(existing, hash) == 0 }) {
                        out += hash
                    }
                    if (out.size >= 5) break
                }
            }
            if (out.isEmpty()) {
                val fallback = thumbnailMetrics(resolver, uri).first
                if (fallback != 0L) listOf(fallback) else emptyList()
            } else out
        } catch (e: Exception) {
            val fallback = runCatching { thumbnailMetrics(resolver, uri).first }.getOrDefault(0L)
            if (fallback != 0L) listOf(fallback) else emptyList()
        } finally {
            runCatching { retriever.release() }
            runCatching { pfd?.close() }
        }
    }

    /** 9x8 그레이스케일에서 좌우 픽셀을 비교해 만든 64비트 차분 해시. */
    fun differenceHash(resolver: ContentResolver, uri: Uri): Long =
        decodeMetrics(resolver, uri).first

    private fun decodeMetrics(resolver: ContentResolver, uri: Uri): Pair<Long, Double> {
        val sampleSize = sampleSizeFor(resolver, uri, 96)
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = try {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (e: Exception) {
            null
        } ?: return 0L to -1.0
        return bitmapMetrics(bitmap)
    }

    private fun sampleSizeFor(resolver: ContentResolver, uri: Uri, targetPx: Int): Int {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            var w = bounds.outWidth
            var h = bounds.outHeight
            while (w / 2 >= targetPx && h / 2 >= targetPx && w > 0 && h > 0) {
                w /= 2
                h /= 2
                sample *= 2
            }
            sample
        } catch (e: Exception) {
            8
        }
    }

    private fun bitmapMetrics(bitmap: Bitmap): Pair<Long, Double> {
        var scaledHash: Bitmap? = null
        var scaledBlur: Bitmap? = null
        return try {
            scaledHash = if (bitmap.width == 9 && bitmap.height == 8) {
                bitmap
            } else {
                Bitmap.createScaledBitmap(bitmap, 9, 8, true)
            }
            scaledBlur = if (bitmap.width == 64 && bitmap.height == 64) {
                bitmap
            } else {
                Bitmap.createScaledBitmap(bitmap, 64, 64, true)
            }
            val hashBitmap = scaledHash ?: bitmap
            var bits = 0L
            for (y in 0 until 8) {
                for (x in 0 until 8) {
                    val left = luminance(hashBitmap.getPixel(x, y))
                    val right = luminance(hashBitmap.getPixel(x + 1, y))
                    bits = (bits shl 1) or if (left > right) 1L else 0L
                }
            }
            val blurBitmap = scaledBlur ?: bitmap
            val gray = IntArray(64 * 64)
            for (y in 0 until 64) {
                for (x in 0 until 64) {
                    gray[y * 64 + x] = luminance(blurBitmap.getPixel(x, y))
                }
            }
            bits to laplacianVariance(gray, 64, 64)
        } catch (e: Exception) {
            0L to -1.0
        } finally {
            scaledHash?.takeIf { it !== bitmap }?.recycle()
            scaledBlur?.takeIf { it !== bitmap }?.recycle()
            bitmap.recycle()
        }
    }

    /** 그레이스케일 배열의 라플라시안 분산. 낮을수록 흐릿하거나 단조롭습니다. */
    fun laplacianVariance(gray: IntArray, width: Int, height: Int): Double {
        if (width < 3 || height < 3 || gray.size < width * height) return -1.0
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val lap = (gray[i - 1] + gray[i + 1] + gray[i - width] + gray[i + width] - 4 * gray[i]).toDouble()
                sum += lap
                sumSq += lap * lap
                count++
            }
        }
        if (count == 0) return -1.0
        val mean = sum / count
        return sumSq / count - mean * mean
    }

    private fun luminance(pixel: Int): Int {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        return (0.299 * r + 0.587 * g + 0.114 * b).toInt()
    }

    /** 두 해시 간 해밍 거리. */
    fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)
}
