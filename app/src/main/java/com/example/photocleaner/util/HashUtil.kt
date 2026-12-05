package com.example.photocleaner.util

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import java.security.MessageDigest

object HashUtil {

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

    /** 9x8 그레이스케일에서 좌우 픽셀을 비교해 만든 64비트 차분 해시. */
    fun differenceHash(resolver: ContentResolver, uri: Uri): Long {
        val options = BitmapFactory.Options().apply { inSampleSize = 8 }
        val bitmap = try {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (e: Exception) {
            null
        } ?: return 0L

        var small: Bitmap? = null
        return try {
            small = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
            var bits = 0L
            for (y in 0 until 8) {
                for (x in 0 until 8) {
                    val left = luminance(small!!.getPixel(x, y))
                    val right = luminance(small!!.getPixel(x + 1, y))
                    bits = (bits shl 1) or if (left > right) 1L else 0L
                }
            }
            bits
        } catch (e: Exception) {
            0L
        } finally {
            small?.recycle()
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
