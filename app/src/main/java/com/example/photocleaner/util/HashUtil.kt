package com.example.photocleaner.util

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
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
     * 썸네일로 만든 차분 해시.
     * Android 10+에서는 시스템 썸네일 캐시를 쓰고, 아니면 작은 크기로 샘플링해 디코딩합니다.
     */
    fun thumbnailDifferenceHash(resolver: ContentResolver, uri: Uri): Long {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val bitmap = resolver.loadThumbnail(uri, Size(64, 64), null)
                return bitmapToDifferenceHash(bitmap)
            } catch (e: Exception) {
                // 폴백으로 진행
            }
        }
        return differenceHash(resolver, uri)
    }

    /** 9x8 그레이스케일에서 좌우 픽셀을 비교해 만든 64비트 차분 해시. */
    fun differenceHash(resolver: ContentResolver, uri: Uri): Long {
        val sampleSize = sampleSizeFor(resolver, uri, 96)
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = try {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (e: Exception) {
            null
        } ?: return 0L
        return bitmapToDifferenceHash(bitmap)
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

    private fun bitmapToDifferenceHash(bitmap: Bitmap): Long {
        var scaled: Bitmap? = null
        return try {
            scaled = if (bitmap.width == 9 && bitmap.height == 8) {
                bitmap
            } else {
                Bitmap.createScaledBitmap(bitmap, 9, 8, true)
            }
            var bits = 0L
            for (y in 0 until 8) {
                for (x in 0 until 8) {
                    val left = luminance(scaled.getPixel(x, y))
                    val right = luminance(scaled.getPixel(x + 1, y))
                    bits = (bits shl 1) or if (left > right) 1L else 0L
                }
            }
            bits
        } catch (e: Exception) {
            0L
        } finally {
            if (scaled != null && scaled !== bitmap) {
                scaled.recycle()
            }
            bitmap.recycle()
        }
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
