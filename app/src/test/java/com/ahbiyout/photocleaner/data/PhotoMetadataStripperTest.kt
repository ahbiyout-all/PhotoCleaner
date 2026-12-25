package com.ahbiyout.photocleaner.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class PhotoMetadataStripperTest {

    @Test
    fun jpegStripsExifXmpIccAndCommentsButKeepsImageSegments() {
        val scanData = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0xFF.toByte(), 0x00, 0x11)
        val jpeg = concat(
            bytes(0xFF, 0xD8),
            jpegSegment(0xE0, "JFIF\u0000\u0001\u0001".toByteArray()),
            jpegSegment(0xE1, ("Exif\u0000\u0000" + "GPSLatitude=37").toByteArray()),
            jpegSegment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<xmp>secret</xmp>".toByteArray()),
            jpegSegment(0xE2, "ICC_PROFILE\u0000color-profile".toByteArray()),
            jpegSegment(0xED, "Photoshop IPTC".toByteArray()),
            jpegSegment(0xFE, "private comment".toByteArray()),
            jpegSegment(0xDB, byteArrayOf(1, 2, 3)),
            jpegSegment(0xC0, byteArrayOf(4, 5, 6)),
            bytes(0xFF, 0xDA),
            jpegSegmentPayloadOnly(byteArrayOf(9, 8, 7)),
            scanData,
            bytes(0xFF, 0xD9)
        )

        val out = ByteArrayOutputStream()
        stripJpegMetadata(ByteArrayInputStream(jpeg), out)
        val result = out.toByteArray()

        assertEquals(0xFF, result[0].toInt() and 0xFF)
        assertEquals(0xD8, result[1].toInt() and 0xFF)
        val text = String(result, Charsets.ISO_8859_1)
        assertTrue(text.contains("JFIF"))
        assertFalse(text.contains("GPSLatitude"))
        assertFalse(text.contains("ns.adobe.com"))
        assertFalse(text.contains("ICC_PROFILE"))
        assertFalse(text.contains("Photoshop IPTC"))
        assertFalse(text.contains("private comment"))
        assertFalse(text.contains("<xmp>"))
        // 스캔 데이터와 이후 EOI까지 그대로 유지
        val scanIndex = indexOf(result, bytes(0xFF, 0xDA))
        assertTrue(scanIndex > 0)
        assertArrayEquals(
            concat(bytes(0xFF, 0xDA), jpegSegmentPayloadOnly(byteArrayOf(9, 8, 7)), scanData, bytes(0xFF, 0xD9)),
            result.copyOfRange(scanIndex, result.size)
        )
        assertFalse(String(result, Charsets.ISO_8859_1).contains("Exif\u0000\u0000"))
    }

    @Test
    fun pngDropsTextExifAndTimeChunks() {
        val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val ihdrData = ByteArray(13) { it.toByte() }
        val idatData = byteArrayOf(1, 2, 3, 4, 5)
        val png = concat(
            signature,
            pngChunk("IHDR", ihdrData),
            pngChunk("tEXt", "Description\u0000secret".toByteArray()),
            pngChunk("zTXt", byteArrayOf(1, 2, 3)),
            pngChunk("iTXt", byteArrayOf(4, 5, 6)),
            pngChunk("eXIf", "ExifData".toByteArray()),
            pngChunk("tIME", byteArrayOf(7, 8)),
            pngChunk("IDAT", idatData),
            pngChunk("IEND", ByteArray(0))
        )

        val out = ByteArrayOutputStream()
        stripPngMetadata(ByteArrayInputStream(png), out)
        val result = out.toByteArray()

        assertArrayEquals(signature, result.copyOfRange(0, 8))
        val text = String(result, Charsets.ISO_8859_1)
        assertFalse(text.contains("tEXt"))
        assertFalse(text.contains("zTXt"))
        assertFalse(text.contains("iTXt"))
        assertFalse(text.contains("eXIf"))
        assertFalse(text.contains("tIME"))
        assertTrue(text.contains("IHDR"))
        assertTrue(text.contains("IDAT"))
        assertTrue(text.contains("IEND"))
        assertTrue(text.contains("secret").not())
    }

    @Test
    fun webpDropsExifAndXmpChunksAndRecalculatesRiffSize() {
        val dir = Files.createTempDirectory("pc-webp-test").toFile()
        try {
            val source = File(dir, "source.webp")
            val target = File(dir, "clean.webp")
            val vp8x = webpChunk("VP8X", byteArrayOf(1, 2, 3, 4, 5))
            val exif = webpChunk("EXIF", "ExifSecret".toByteArray())
            val xmp = webpChunk("XMP ", "XmpSecret".toByteArray())
            val vp8 = webpChunk("VP8 ", byteArrayOf(9, 8, 7, 6))
            val body = concat(vp8x, exif, xmp, vp8)
            val riff = concat("RIFF".toByteArray(), le32((4 + body.size).toLong()), "WEBP".toByteArray(), body)
            source.writeBytes(riff)
            assertEquals(0, riff.size % 2)

            stripPhotoMetadata(source, target, PhotoContainerFormat.WEBP)
            val result = target.readBytes()

            assertEquals("RIFF", String(result, 0, 4, Charsets.US_ASCII))
            assertEquals("WEBP", String(result, 8, 4, Charsets.US_ASCII))
            val declared = readU32LE(result, 4)
            assertEquals((result.size - 8).toLong(), declared)
            val text = String(result, Charsets.ISO_8859_1)
            assertFalse(text.contains("EXIF"))
            assertFalse(text.contains("XMP "))
            assertFalse(text.contains("ExifSecret"))
            assertFalse(text.contains("XmpSecret"))
            assertTrue(text.contains("VP8X"))
            assertTrue(text.contains("VP8 "))
            assertArrayEquals(vp8x, result.copyOfRange(12, 12 + vp8x.size))
            assertTrue(indexOf(result, "VP8 ".toByteArray()) > 12)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rejectsWrongContainerMagic() {
        val out = ByteArrayOutputStream()
        var failed = false
        try {
            stripJpegMetadata(ByteArrayInputStream("not an image".toByteArray()), out)
        } catch (e: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }

    private fun jpegSegment(marker: Int, payload: ByteArray): ByteArray {
        val length = payload.size + 2
        return concat(bytes(0xFF, marker, (length shr 8) and 0xFF, length and 0xFF), payload)
    }

    private fun jpegSegmentPayloadOnly(payload: ByteArray): ByteArray {
        val length = payload.size + 2
        return concat(bytes((length shr 8) and 0xFF, length and 0xFF), payload)
    }

    private fun pngChunk(type: String, data: ByteArray): ByteArray {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        return concat(be32(data.size.toLong()), typeBytes, data, be32(0L))
    }

    private fun webpChunk(type: String, data: ByteArray): ByteArray {
        val pad = if (data.size % 2 == 1) byteArrayOf(0) else ByteArray(0)
        return concat(type.toByteArray(Charsets.US_ASCII), le32(data.size.toLong()), data, pad)
    }

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArray(parts.sumOf { it.size })
        var offset = 0
        for (part in parts) {
            part.copyInto(out, offset)
            offset += part.size
        }
        return out
    }

    private fun be32(value: Long): ByteArray = byteArrayOf(
        ((value ushr 24) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte()
    )

    private fun le32(value: Long): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 24) and 0xFF).toByte()
    )

    private fun readU32LE(bytes: ByteArray, offset: Int): Long {
        return (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24)
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
