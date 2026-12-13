package com.ahbiyout.photocleaner.util

import java.io.OutputStream

/**
 * GIF89a 인코더 (256색, 고정 팔레트 + Bayer 디더링, LZW 압축, 무한 루프).
 * Android API 없이 순수 Kotlin으로 작성해 단위 테스트가 가능합니다.
 */
class GifEncoder(private val out: OutputStream) {

    fun begin(width: Int, height: Int) {
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeShort(width)
        writeShort(height)
        out.write(0x70) // 글로벌 컬러 테이블 없음, 색상 해상도 7비트
        out.write(0)
        out.write(0)
        // NETSCAPE2.0 무한 루프 확장
        out.write(0x21)
        out.write(0xFF)
        out.write(11)
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(3)
        out.write(1)
        writeShort(0)
        out.write(0)
    }

    fun addFrame(pixels: IntArray, width: Int, height: Int, delayCentis: Int) {
        val (indices, palette) = quantize(pixels, width, height)
        // 그래픽 제어 확장자
        out.write(0x21)
        out.write(0xF9)
        out.write(4)
        out.write(0)
        writeShort(delayCentis)
        out.write(0)
        out.write(0)
        // 이미지 디스크립터 + 로컬 팔레트
        out.write(0x2C)
        writeShort(0)
        writeShort(0)
        writeShort(width)
        writeShort(height)
        out.write(0x87) // 로컬 컬러 테이블 256색
        for (rgb in palette) {
            out.write((rgb shr 16) and 0xFF)
            out.write((rgb shr 8) and 0xFF)
            out.write(rgb and 0xFF)
        }
        out.write(8) // 최소 코드 크기
        val compressed = lzwCompress(indices)
        var offset = 0
        while (offset < compressed.size) {
            val chunk = minOf(255, compressed.size - offset)
            out.write(chunk)
            out.write(compressed, offset, chunk)
            offset += chunk
        }
        out.write(0)
    }

    fun finish() {
        out.write(0x3B)
        out.flush()
    }

    private fun writeShort(value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
    }

    companion object {
        fun writeGif(
            frames: List<IntArray>,
            width: Int,
            height: Int,
            delayCentis: Int,
            output: OutputStream
        ) {
            val encoder = GifEncoder(output)
            encoder.begin(width, height)
            for (frame in frames) {
                encoder.addFrame(frame, width, height, delayCentis)
            }
            encoder.finish()
        }

        private val BAYER = intArrayOf(
            0, 8, 2, 10,
            12, 4, 14, 6,
            3, 11, 1, 9,
            15, 7, 13, 5
        )

        /**
         * 3-3-2 고정 팔레트로 양자화합니다 (빨강 8단계, 초록 8단계, 파랑 4단계).
         * Bayer 디더링으로 색상 단차를 완화합니다.
         * 반환값: (인덱스 배열, 0xRRGGBB 팔레트 256개)
         */
        fun quantize(pixels: IntArray, width: Int, height: Int): Pair<IntArray, IntArray> {
            val indices = IntArray(pixels.size)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val i = y * width + x
                    val argb = pixels[i]
                    val a = (argb shr 24) and 0xFF
                    if (a < 128) {
                        indices[i] = 0
                        continue
                    }
                    val r = (argb shr 16) and 0xFF
                    val g = (argb shr 8) and 0xFF
                    val b = argb and 0xFF
                    val threshold = BAYER[(y % 4) * 4 + (x % 4)] - 7.5
                    val dr = (threshold / 16.0 * 36.0).toInt()
                    val dg = (threshold / 16.0 * 36.0).toInt()
                    val db = (threshold / 16.0 * 85.0).toInt()
                    val adjR = (r + dr).coerceIn(0, 255)
                    val adjG = (g + dg).coerceIn(0, 255)
                    val adjB = (b + db).coerceIn(0, 255)
                    val rIndex = ((adjR * 7 + 127) / 255).coerceIn(0, 7)
                    val gIndex = ((adjG * 7 + 127) / 255).coerceIn(0, 7)
                    val bIndex = ((adjB * 3 + 127) / 255).coerceIn(0, 3)
                    indices[i] = (rIndex shl 5) or (gIndex shl 2) or bIndex
                }
            }
            val palette = IntArray(256)
            for (index in 0 until 256) {
                val r = ((index shr 5) and 0x07) * 255 / 7
                val g = ((index shr 2) and 0x07) * 255 / 7
                val b = (index and 0x03) * 255 / 3
                palette[index] = (r shl 16) or (g shl 8) or b
            }
            return indices to palette
        }

        /** GIF LZW 압축. 최소 코드 크기 8, 최대 코드 크기 12. */
        fun lzwCompress(indices: IntArray): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            var bitBuffer = 0
            var bitCount = 0

            fun writeCode(code: Int, size: Int) {
                bitBuffer = bitBuffer or (code shl bitCount)
                bitCount += size
                while (bitCount >= 8) {
                    out.write(bitBuffer and 0xFF)
                    bitBuffer = bitBuffer ushr 8
                    bitCount -= 8
                }
            }

            val dictionary = HashMap<Int, Int>()
            var nextCode = 258
            var codeSize = 9
            var maxCode = (1 shl codeSize) - 1

            fun clearDictionary() {
                dictionary.clear()
                nextCode = 258
                codeSize = 9
                maxCode = (1 shl codeSize) - 1
            }

            writeCode(256, codeSize)
            if (indices.isEmpty()) {
                writeCode(257, codeSize)
                if (bitCount > 0) out.write(bitBuffer and 0xFF)
                return out.toByteArray()
            }

            var prefix = indices[0]
            for (i in 1 until indices.size) {
                val k = indices[i]
                val key = (prefix shl 8) or k
                val found = dictionary[key]
                if (found != null) {
                    prefix = found
                } else {
                    writeCode(prefix, codeSize)
                    if (nextCode < 4096) {
                        if (nextCode > maxCode) {
                            codeSize++
                            maxCode = (1 shl codeSize) - 1
                        }
                        dictionary[key] = nextCode++
                    } else {
                        writeCode(256, codeSize)
                        clearDictionary()
                    }
                    prefix = k
                }
            }
            writeCode(prefix, codeSize)
            writeCode(257, codeSize)
            if (bitCount > 0) out.write(bitBuffer and 0xFF)
            return out.toByteArray()
        }
    }
}
