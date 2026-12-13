package com.ahbiyout.photocleaner.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.random.Random

class GifEncoderTest {

    @Test
    fun quantize_maps_solid_red_to_red_palette_entry() {
        val pixels = IntArray(16) { 0xFFFF0000.toInt() }
        val (indices, palette) = GifEncoder.quantize(pixels, 4, 4)

        assertTrue(indices.all { it == indices[0] })
        assertEquals(0xFF0000, palette[indices[0]])
    }

    @Test
    fun write_gif_has_header_loop_and_trailer() {
        val frame = IntArray(16) { 0xFF336699.toInt() }
        val output = ByteArrayOutputStream()

        GifEncoder.writeGif(listOf(frame), 4, 4, 10, output)

        val bytes = output.toByteArray()
        assertEquals("GIF89a", String(bytes, 0, 6, Charsets.US_ASCII))
        assertEquals(0x3B, bytes[bytes.size - 1].toInt() and 0xFF)
        val headerText = String(bytes, Charsets.ISO_8859_1)
        assertTrue(headerText.contains("NETSCAPE2.0"))
    }

    @Test
    fun lzw_round_trip_restores_indices() {
        val random = Random(42)
        val indices = IntArray(5000) { random.nextInt(0, 256) }

        val compressed = GifEncoder.lzwCompress(indices)
        val restored = lzwDecompress(compressed)

        assertArrayEquals(indices, restored)
    }

    /** 테스트용 GIF LZW 디코더 (인코더와 독립적으로 명세 흐름을 따릅니다). */
    private fun lzwDecompress(data: ByteArray): IntArray {
        var bitPos = 0

        fun readCode(size: Int): Int {
            var value = 0
            var shift = 0
            var bitsLeft = size
            while (bitsLeft > 0) {
                val byteIndex = bitPos / 8
                if (byteIndex >= data.size) return -1
                val bitInByte = bitPos % 8
                val take = minOf(bitsLeft, 8 - bitInByte)
                val mask = ((1 shl take) - 1) shl bitInByte
                val chunk = (data[byteIndex].toInt() and 0xFF and mask) shr bitInByte
                value = value or (chunk shl shift)
                shift += take
                bitPos += take
                bitsLeft -= take
            }
            return value
        }

        fun freshDictionary(): MutableList<List<Int>?> {
            val dict = MutableList<List<Int>?>(258) { null }
            for (i in 0 until 256) dict[i] = listOf(i)
            return dict
        }

        var dictionary = freshDictionary()
        var codeSize = 9
        var previous: List<Int>? = null
        val output = mutableListOf<Int>()

        while (true) {
            val code = readCode(codeSize)
            if (code < 0 || code == 257) break
            if (code == 256) {
                dictionary = freshDictionary()
                codeSize = 9
                previous = null
                continue
            }
            val entry: List<Int> = if (code < dictionary.size && dictionary[code] != null) {
                dictionary[code]!!
            } else {
                val prev = previous ?: break
                prev + prev.first()
            }
            output.addAll(entry)
            if (previous != null) {
                dictionary.add(previous + entry.first())
                if (dictionary.size > ((1 shl codeSize) - 1) && codeSize < 12) {
                    codeSize++
                }
            }
            previous = entry
        }
        return output.toIntArray()
    }
}
