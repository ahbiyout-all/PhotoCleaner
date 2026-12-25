package com.ahbiyout.photocleaner.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files

class Mp4MetadataEditorTest {

    private val baseCreation = 3_870_000_000L
    private val videoData = "VIDEO_DATA_UNCHANGED_1234567890".toByteArray()

    @Test
    fun readExtractsTitleAndCreationTime() {
        val dir = Files.createTempDirectory("pc-mp4-read").toFile()
        try {
            val file = File(dir, "sample.mp4")
            file.writeBytes(buildMp4(baseCreation, "Old title"))
            val fields = readFile(file)
            assertEquals("Old title", fields.title)
            assertEquals(MetadataDate.fromEpochSeconds(baseCreation), fields.dateTime)
            assertFalse(fields.dateTime.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun editUpdatesTitleAndTimeAndKeepsMdatWithAdjustedChunkOffsets() {
        val dir = Files.createTempDirectory("pc-mp4-edit").toFile()
        try {
            val source = File(dir, "source.mp4")
            val target = File(dir, "edited.mp4")
            source.writeBytes(buildMp4(baseCreation, "Old title"))
            val newDate = "2025-01-02 03:04:05"
            val newTitle = "수정한 제목 edited title"
            writeFile(
                source,
                target,
                MetadataFields(dateTime = newDate, title = newTitle),
                stripAll = false
            )
            val fields = readFile(target)
            assertEquals(newTitle, fields.title)
            assertEquals(newDate, fields.dateTime)

            val result = target.readBytes()
            assertArrayEquals(videoData, mdatPayload(result))
            assertTrue(findAscii(result, newTitle) >= 0)
            assertTrue(findAscii(result, "Old title") < 0)
            // moov가 커지거나 작아져도 stco의 첫 청크 오프셋이 mdat 데이터 시작을 가리켜야 합니다.
            assertEquals(mdatDataStart(result).toLong(), stcoFirstOffset(result))
            val expectedEpoch = MetadataDate.toEpochSeconds(newDate)!!
            assertEquals(expectedEpoch, metadataTime(result, "mvhd"))
            assertEquals(expectedEpoch, metadataTime(result, "tkhd"))
            assertEquals(expectedEpoch, metadataTime(result, "mdhd"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun stripAllRemovesMetadataBoxesResetsTimesAndKeepsVideoData() {
        val dir = Files.createTempDirectory("pc-mp4-strip").toFile()
        try {
            val source = File(dir, "source.mp4")
            val target = File(dir, "clean.mp4")
            source.writeBytes(buildMp4(baseCreation, "Secret title"))
            writeFile(source, target, MetadataFields(), stripAll = true)

            val fields = readFile(target)
            assertEquals("", fields.title)
            assertEquals("", fields.dateTime)
            val result = target.readBytes()
            assertArrayEquals(videoData, mdatPayload(result))
            assertEquals(-1, findAscii(result, "Secret title"))
            assertEquals(-1, findAscii(result, "©nam"))
            assertEquals(-1, findAscii(result, "udta"))
            assertEquals(-1, findAscii(result, "ilst"))
            assertEquals(mdatDataStart(result).toLong(), stcoFirstOffset(result))
            assertEquals(0L, metadataTime(result, "mvhd"))
            assertEquals(0L, metadataTime(result, "tkhd"))
            assertEquals(0L, metadataTime(result, "mdhd"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun editRemovesQuickTimeLocationBox() {
        val dir = Files.createTempDirectory("pc-mp4-location").toFile()
        try {
            val source = File(dir, "source.mp4")
            val target = File(dir, "edited.mp4")
            val bytes = buildMp4(baseCreation, "Title", extraUdta = box("©xyz", "+37.5665-126.9780/".toByteArray()))
            source.writeBytes(bytes)
            writeFile(
                source,
                target,
                MetadataFields(dateTime = "2026-12-25 14:30:00", title = "Title edited"),
                stripAll = false
            )
            val result = target.readBytes()
            assertEquals(-1, findAscii(result, "©xyz"))
            assertEquals(-1, findAscii(result, "+37.5665"))
            assertArrayEquals(videoData, mdatPayload(result))
            assertEquals("Title edited", readFile(target).title)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun editWithMdatBeforeMoovRemovesTopLevelXmpAndKeepsChunkOffsets() {
        val dir = Files.createTempDirectory("pc-mp4-mdatshift").toFile()
        try {
            val source = File(dir, "source.mp4")
            val target = File(dir, "edited.mp4")
            val ftyp = box("ftyp", concat("isom".toByteArray(), u32(512), "isomiso2".toByteArray()))
            val mdat = box("mdat", videoData)
            fun buildMoov(chunkOffset: Long): ByteArray {
                val mvhd = box("mvhd", headerTimesPayload(100, baseCreation))
                val tkhd = box("tkhd", headerTimesPayload(84, baseCreation))
                val mdhd = box("mdhd", headerTimesPayload(24, baseCreation))
                val stco = box("stco", concat(u32(0), u32(1), u32(chunkOffset)))
                val stbl = box("stbl", stco)
                val minf = box("minf", stbl)
                val mdia = box("mdia", concat(mdhd, minf))
                val trak = box("trak", concat(tkhd, mdia))
                return box("moov", concat(mvhd, trak))
            }
            val placeholder = buildMoov(0)
            val xmp = box("uuid", concat(xmpUuid(), "<x:xmpmeta>secret</x:xmpmeta>".toByteArray()))
            val oldDataStart = ftyp.size + xmp.size + 8
            val moov = buildMoov(oldDataStart.toLong())
            check(moov.size == placeholder.size)
            source.writeBytes(concat(ftyp, xmp, mdat, moov))

            writeFile(
                source,
                target,
                MetadataFields(dateTime = "2026-12-25 14:30:00", title = "After mdat"),
                stripAll = false
            )
            val result = target.readBytes()
            assertEquals(-1, findAscii(result, "xmpmeta"))
            assertArrayEquals(videoData, mdatPayload(result))
            assertEquals(mdatDataStart(result).toLong(), stcoFirstOffset(result))
            assertEquals((oldDataStart - xmp.size).toLong(), mdatDataStart(result).toLong())
            assertEquals("After mdat", readFile(target).title)
            assertEquals("2026-12-25 14:30:00", readFile(target).dateTime)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rejectsInvalidDateAndMissingMoov() {
        val dir = Files.createTempDirectory("pc-mp4-invalid").toFile()
        try {
            val source = File(dir, "source.mp4")
            source.writeBytes(buildMp4(baseCreation, "Title"))
            var failed = false
            try {
                writeFile(
                    source,
                    File(dir, "out.mp4"),
                    MetadataFields(dateTime = "not-a-date", title = "x"),
                    stripAll = false
                )
            } catch (e: Mp4FormatException) {
                failed = true
            }
            assertTrue(failed)

            val noMoov = File(dir, "nom.mp4")
            noMoov.writeBytes(box("ftyp", "isom".toByteArray()) + box("mdat", videoData))
            var readFailed = false
            try {
                readFile(noMoov)
            } catch (e: Mp4FormatException) {
                readFailed = true
            }
            assertTrue(readFailed)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun xmpUuid(): ByteArray = byteArrayOf(
        0xBE.toByte(), 0x7A, 0xCF.toByte(), 0xCB.toByte(),
        0x97.toByte(), 0xA9.toByte(), 0x42, 0xE8.toByte(),
        0x9C.toByte(), 0x71, 0x99.toByte(), 0x94.toByte(),
        0x91.toByte(), 0xE3.toByte(), 0xAF.toByte(), 0xAC.toByte()
    )

    private fun readFile(file: File): Mp4MetadataEditor.VideoFields =
        FileInputStream(file).channel.use { channel -> Mp4MetadataEditor.read(channel, channel.size()) }

    private fun writeFile(
        source: File,
        target: File,
        fields: MetadataFields,
        stripAll: Boolean
    ) {
        FileInputStream(source).channel.use { channel ->
            FileOutputStream(target).use { output ->
                Mp4MetadataEditor.write(
                    channel = channel,
                    sourceSize = channel.size(),
                    output = output,
                    fields = fields,
                    stripAll = stripAll
                )
            }
        }
    }

    private fun buildMp4(
        creation: Long,
        title: String,
        extraUdta: ByteArray? = null
    ): ByteArray {
        val ftyp = box("ftyp", concat("isom".toByteArray(), u32(512), "isomiso2".toByteArray()))

        fun buildMoov(chunkOffset: Long): ByteArray {
            val mvhd = box("mvhd", headerTimesPayload(100, creation))
            val tkhd = box("tkhd", headerTimesPayload(84, creation))
            val mdhd = box("mdhd", headerTimesPayload(24, creation))
            val stco = box("stco", concat(u32(0), u32(1), u32(chunkOffset)))
            val stbl = box("stbl", stco)
            val minf = box("minf", stbl)
            val mdia = box("mdia", concat(mdhd, minf))
            val trak = box("trak", concat(tkhd, mdia))
            val dataBox = box("data", concat(u32(1), u32(0), title.toByteArray(Charsets.UTF_8)))
            val ilst = box("ilst", box("©nam", dataBox))
            val meta = box("meta", concat(u32(0), box("hdlr", ByteArray(24)), ilst))
            val udta = box("udta", concat(meta, extraUdta ?: ByteArray(0)))
            return box("moov", concat(mvhd, trak, udta))
        }

        val placeholder = buildMoov(0)
        val dataStart = ftyp.size + placeholder.size + 8
        val moov = buildMoov(dataStart.toLong())
        check(moov.size == placeholder.size)
        val mdat = box("mdat", videoData)
        return concat(ftyp, moov, mdat)
    }

    private fun headerTimesPayload(size: Int, creation: Long): ByteArray {
        val payload = ByteArray(size)
        writeU32(payload, 0, 0L) // version/flags
        writeU32(payload, 4, creation) // creation time
        writeU32(payload, 8, creation) // modification time
        if (size >= 24) {
            writeU32(payload, 12, 1000L) // timescale
            writeU32(payload, 16, 1000L) // duration
            writeU32(payload, 20, 1L) // track id / language
        }
        return payload
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        writeU32(out, 0, out.size.toLong())
        type.toByteArray(Charsets.ISO_8859_1).copyInto(out, 4)
        payload.copyInto(out, 8)
        return out
    }

    private fun u32(value: Long): ByteArray {
        val out = ByteArray(4)
        writeU32(out, 0, value)
        return out
    }

    private fun writeU32(bytes: ByteArray, offset: Int, value: Long) {
        bytes[offset] = ((value ushr 24) and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        bytes[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 3] = (value and 0xFF).toByte()
    }

    private fun readU32(bytes: ByteArray, offset: Int): Long {
        return ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArray(parts.sumOf { it.size })
        var offset = 0
        for (part in parts) {
            part.copyInto(out, offset)
            offset += part.size
        }
        return out
    }

    private fun findAscii(bytes: ByteArray, text: String): Int {
        val charset = if (text.all { it.code <= 255 }) Charsets.ISO_8859_1 else Charsets.UTF_8
        val needle = text.toByteArray(charset)
        outer@ for (i in 0..(bytes.size - needle.size)) {
            for (j in needle.indices) {
                if (bytes[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun mdatDataStart(bytes: ByteArray): Int {
        val typeIndex = findAscii(bytes, "mdat")
        check(typeIndex >= 0)
        return typeIndex + 4
    }

    private fun mdatPayload(bytes: ByteArray): ByteArray {
        val start = mdatDataStart(bytes)
        return bytes.copyOfRange(start, start + videoData.size)
    }

    private fun stcoFirstOffset(bytes: ByteArray): Long {
        val typeIndex = findAscii(bytes, "stco")
        check(typeIndex >= 0)
        // type(4) + version/flags(4) + entry_count(4) 뒤가 첫 오프셋입니다.
        return readU32(bytes, typeIndex + 12)
    }

    private fun metadataTime(bytes: ByteArray, type: String): Long {
        val typeIndex = findAscii(bytes, type)
        check(typeIndex >= 0)
        // type(4) + version/flags(4) 뒤 creation time
        return readU32(bytes, typeIndex + 8)
    }
}
