package com.ahbiyout.photocleaner.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.util.Locale

internal class Mp4FormatException(message: String) : Exception(message)

/**
 * MP4/MOV/M4V의 메타데이터만 읽고 다시 씁니다.
 * - 읽기: mvhd 생성 시각, iTunes `©nam` 제목
 * - 수정: 기존 `udta`·`meta`·XMP를 제거한 뒤 입력한 촬영일과 제목만 새로 기록
 * - 삭제: `udta`·`meta`·XMP를 제거하고 `mvhd`/`tkhd`/`mdhd` 시각을 0으로 초기화
 *
 * 영상/음성 데이터(`mdat`)는 그대로 복사하며, moov 크기가 바뀌어 mdat 위치가
 * 이동하면 `stco`/`co64` 청크 오프셋을 함께 보정합니다.
 */
internal object Mp4MetadataEditor {
    data class VideoFields(
        val dateTime: String = "",
        val title: String = ""
    )

    private data class Box(
        val type: String,
        var payload: ByteArray = ByteArray(0),
        var prefix: ByteArray = ByteArray(0),
        val children: MutableList<Box>? = null
    )

    private data class TopBox(
        val offset: Long,
        val headerSize: Int,
        val totalSize: Long,
        val type: String
    )

    private data class MdatMapping(
        val oldStart: Long,
        val oldEnd: Long,
        val newStart: Long
    )

    private val CHARSET = StandardCharsets.ISO_8859_1
    private const val MAX_MOOV_BYTES = 256L * 1024L * 1024L
    private const val COPY_BUFFER_SIZE = 64 * 1024

    private val CONTAINER_TYPES = setOf(
        "moov", "trak", "mdia", "minf", "stbl", "edts", "dinf", "udta", "ilst",
        "mvex", "moof", "traf", "mfra", "tref", "sinf", "schi"
    )
    private val SUPPORTED_EXTENSIONS = setOf("mp4", "mov", "m4v")
    private val SUPPORTED_MIME_TYPES = setOf(
        "video/mp4", "video/quicktime", "video/x-m4v", "video/m4v"
    )
    private val XMP_UUID = byteArrayOf(
        0xBE.toByte(), 0x7A, 0xCF.toByte(), 0xCB.toByte(),
        0x97.toByte(), 0xA9.toByte(), 0x42, 0xE8.toByte(),
        0x9C.toByte(), 0x71, 0x99.toByte(), 0x94.toByte(),
        0x91.toByte(), 0xE3.toByte(), 0xAF.toByte(), 0xAC.toByte()
    )

    fun isSupported(fileName: String, mimeType: String): Boolean {
        val mime = mimeType.trim().lowercase(Locale.US)
        if (mime in SUPPORTED_MIME_TYPES) return true
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in SUPPORTED_EXTENSIONS
    }

    fun read(channel: FileChannel, size: Long): VideoFields {
        val top = scanTopLevel(channel, size)
        val moovTop = top.firstOrNull { it.type == "moov" }
            ?: throw Mp4FormatException("missing moov box")
        val moovBytes = readMoovBytes(channel, moovTop)
        val children = parseChildren(moovBytes, moovTop.headerSize, moovBytes.size)
        val mvhd = findChild(children, "mvhd")
        val creation = mvhd?.let { readMvhdCreation(it.payload) } ?: 0L
        val udta = findChild(children, "udta")
        val meta = udta?.children?.let { findChild(it, "meta") }
        val ilst = meta?.children?.let { findChild(it, "ilst") } ?: findFirst(children, "ilst")
        val titleBox = ilst?.let { findChild(it.children.orEmpty(), "©nam") }
            ?: udta?.children?.let { findChild(it, "©nam") }
        val title = titleBox?.let { readItemText(it) }.orEmpty()
        return VideoFields(
            dateTime = MetadataDate.fromEpochSeconds(creation),
            title = title
        )
    }

    fun read(file: File): VideoFields = FileInputStream(file).channel.use { channel ->
        read(channel, channel.size())
    }

    fun write(
        channel: FileChannel,
        sourceSize: Long,
        output: OutputStream,
        fields: MetadataFields,
        stripAll: Boolean,
        checkCancelled: () -> Unit = {}
    ) {
        val top = scanTopLevel(channel, sourceSize)
        val moovIndex = top.indexOfFirst { it.type == "moov" }
        if (moovIndex < 0) throw Mp4FormatException("missing moov box")
        val moovTop = top[moovIndex]
        val moovBytes = readMoovBytes(channel, moovTop)
        val moovChildren = parseChildren(moovBytes, moovTop.headerSize, moovBytes.size).toMutableList()

        stripMetadataBoxes(moovChildren)
        if (stripAll) {
            zeroHeaderTimes(moovChildren)
        } else {
            val epochSeconds = MetadataDate.toEpochSeconds(fields.dateTime)
                ?: throw Mp4FormatException("invalid date")
            setMvhdTimes(moovChildren, epochSeconds)
            updateTitle(moovChildren, fields.title.trim())
        }

        val skipped = BooleanArray(top.size) { index ->
            if (index == moovIndex) {
                false
            } else {
                val box = top[index]
                box.type == "meta" || box.type == "udta" || box.type == "id3 " || isXmpUuidTop(channel, box)
            }
        }

        var newMoovBytes = serializeBox(Box("moov", children = moovChildren))
        val mappings = buildMdatMappings(top, skipped, computeNewOffsets(top, skipped, moovIndex, newMoovBytes.size.toLong()))
        if (mappings.any { it.newStart != it.oldStart }) {
            adjustChunkOffsets(moovChildren, mappings)
            val adjusted = serializeBox(Box("moov", children = moovChildren))
            if (adjusted.size != newMoovBytes.size) {
                throw Mp4FormatException("moov size changed while adjusting chunk offsets")
            }
            newMoovBytes = adjusted
        }

        for (index in top.indices) {
            checkCancelled()
            if (skipped[index]) continue
            if (index == moovIndex) {
                output.write(newMoovBytes)
            } else {
                val box = top[index]
                copyRange(channel, box.offset, box.totalSize, output, checkCancelled)
            }
        }
        output.flush()
    }

    private fun computeNewOffsets(
        top: List<TopBox>,
        skipped: BooleanArray,
        moovIndex: Int,
        newMoovSize: Long
    ): LongArray {
        val offsets = LongArray(top.size)
        var position = 0L
        for (index in top.indices) {
            offsets[index] = position
            position += when {
                skipped[index] -> 0L
                index == moovIndex -> newMoovSize
                else -> top[index].totalSize
            }
        }
        return offsets
    }

    private fun buildMdatMappings(
        top: List<TopBox>,
        skipped: BooleanArray,
        newOffsets: LongArray
    ): List<MdatMapping> {
        val result = mutableListOf<MdatMapping>()
        for (index in top.indices) {
            if (skipped[index] || top[index].type != "mdat") continue
            val oldStart = top[index].offset
            result += MdatMapping(
                oldStart = oldStart,
                oldEnd = oldStart + top[index].totalSize,
                newStart = newOffsets[index]
            )
        }
        return result
    }

    private fun scanTopLevel(channel: FileChannel, size: Long): List<TopBox> {
        if (size < 8L) throw Mp4FormatException("file too small")
        val result = mutableListOf<TopBox>()
        var position = 0L
        while (position < size) {
            if (size - position < 8L) throw Mp4FormatException("truncated box header")
            val header = readBytes(channel, position, 8)
            val size32 = readUInt32(header, 0)
            val type = String(header, 4, 4, CHARSET)
            var headerSize = 8
            val totalSize: Long
            if (size32 == 1L) {
                if (size - position < 16L) throw Mp4FormatException("truncated large box header")
                val large = readBytes(channel, position + 8, 8)
                totalSize = readUInt64(large, 0)
                headerSize = 16
            } else if (size32 == 0L) {
                totalSize = size - position
            } else {
                totalSize = size32
            }
            if (totalSize < headerSize.toLong() || totalSize > size - position) {
                throw Mp4FormatException("invalid box size")
            }
            result += TopBox(position, headerSize, totalSize, type)
            position += totalSize
        }
        return result
    }

    private fun readMoovBytes(channel: FileChannel, moovTop: TopBox): ByteArray {
        if (moovTop.totalSize > MAX_MOOV_BYTES) {
            throw Mp4FormatException("moov box too large")
        }
        return readBytes(channel, moovTop.offset, moovTop.totalSize.toInt())
    }

    private fun parseChildren(bytes: ByteArray, start: Int, end: Int): MutableList<Box> {
        val result = mutableListOf<Box>()
        var position = start
        while (position < end) {
            if (end - position < 8) {
                if ((position until end).all { bytes[it] == 0.toByte() }) break
                throw Mp4FormatException("truncated child box")
            }
            val size32 = readUInt32(bytes, position)
            val type = String(bytes, position + 4, 4, CHARSET)
            var headerSize = 8
            val size: Long
            if (size32 == 1L) {
                if (end - position < 16) throw Mp4FormatException("truncated large child box")
                size = readUInt64(bytes, position + 8)
                headerSize = 16
            } else if (size32 == 0L) {
                size = (end - position).toLong()
            } else {
                size = size32
            }
            if (size < headerSize.toLong() || size > (end - position).toLong()) {
                throw Mp4FormatException("invalid child box size")
            }
            val payloadStart = position + headerSize
            val boxEnd = position + size.toInt()
            val box = when {
                type == "meta" -> parseMetaBox(bytes, payloadStart, boxEnd)
                type == "udta" -> parseUdtaBox(bytes, payloadStart, boxEnd)
                type in CONTAINER_TYPES -> Box(
                    type = type,
                    children = parseChildren(bytes, payloadStart, boxEnd)
                )
                else -> Box(type, payload = bytes.copyOfRange(payloadStart, boxEnd))
            }
            result += box
            position = boxEnd
        }
        return result
    }

    private fun parseUdtaBox(bytes: ByteArray, start: Int, end: Int): Box {
        return try {
            Box("udta", children = parseChildren(bytes, start, end))
        } catch (e: Mp4FormatException) {
            // QuickTime 계열의 비표준 udta는 메타데이터 상자이므로 통째로 제거 대상으로 둡니다.
            Box("udta", payload = bytes.copyOfRange(start, end))
        }
    }

    private fun parseMetaBox(bytes: ByteArray, start: Int, end: Int): Box {
        val length = end - start
        if (length < 4) return Box("meta", payload = bytes.copyOfRange(start, end))
        // ISO BMFF의 meta는 full box(4바이트 version/flags 뒤에 자식)지만,
        // 일부 QuickTime 파일은 version/flags 없이 자식부터 시작합니다.
        try {
            val children = parseChildren(bytes, start + 4, end)
            return Box(
                type = "meta",
                prefix = bytes.copyOfRange(start, start + 4),
                children = children
            )
        } catch (e: Mp4FormatException) {
            // fall through
        }
        if (length < 8) return Box("meta", payload = bytes.copyOfRange(start, end))
        return Box("meta", children = parseChildren(bytes, start, end))
    }

    private fun serializeBox(box: Box): ByteArray {
        val out = ByteArrayOutputStream()
        writeBox(box, out)
        return out.toByteArray()
    }

    private fun boxPayloadSize(box: Box): Long {
        val children = box.children
        return if (children != null) {
            box.prefix.size.toLong() + children.sumOf { boxSize(it) }
        } else {
            box.payload.size.toLong()
        }
    }

    private fun boxSize(box: Box): Long {
        val payload = boxPayloadSize(box)
        val header = if (payload + 8L <= 0xFFFFFFFFL) 8L else 16L
        return header + payload
    }

    private fun writeBox(box: Box, out: OutputStream) {
        val payloadSize = boxPayloadSize(box)
        if (payloadSize + 8L <= 0xFFFFFFFFL) {
            writeUInt32(out, payloadSize + 8L)
            out.write(box.type.toByteArray(CHARSET))
        } else {
            writeUInt32(out, 1L)
            out.write(box.type.toByteArray(CHARSET))
            writeUInt64(out, payloadSize + 16L)
        }
        out.write(box.prefix)
        val children = box.children
        if (children != null) {
            children.forEach { writeBox(it, out) }
        } else {
            out.write(box.payload)
        }
    }

    private fun findChild(children: List<Box>, type: String): Box? = children.firstOrNull { it.type == type }

    private fun findFirst(children: List<Box>, type: String): Box? {
        for (box in children) {
            if (box.type == type) return box
            val nested = box.children?.let { findFirst(it, type) }
            if (nested != null) return nested
        }
        return null
    }

    private fun readMvhdCreation(payload: ByteArray): Long {
        if (payload.isEmpty()) throw Mp4FormatException("empty mvhd")
        return when (payload[0].toInt() and 0xFF) {
            0 -> {
                if (payload.size < 12) throw Mp4FormatException("truncated mvhd")
                readUInt32(payload, 4)
            }
            1 -> {
                if (payload.size < 20) throw Mp4FormatException("truncated mvhd")
                readUInt64(payload, 4)
            }
            else -> throw Mp4FormatException("unsupported mvhd version")
        }
    }

    private fun setMvhdTimes(children: MutableList<Box>, seconds: Long) {
        val mvhd = findChild(children, "mvhd") ?: throw Mp4FormatException("missing mvhd")
        setHeaderTimePayload(mvhd, seconds)
        setNestedHeaderTimes(children, seconds)
    }

    private fun setNestedHeaderTimes(children: MutableList<Box>, seconds: Long) {
        for (box in children) {
            if (box.type == "tkhd" || box.type == "mdhd") {
                setHeaderTimePayload(box, seconds)
            }
            box.children?.let { setNestedHeaderTimes(it, seconds) }
        }
    }

    private fun setHeaderTimePayload(box: Box, seconds: Long) {
        val payload = box.payload.copyOf()
        if (payload.isEmpty()) throw Mp4FormatException("empty ${box.type}")
        when (payload[0].toInt() and 0xFF) {
            0 -> {
                if (payload.size < 12) throw Mp4FormatException("truncated ${box.type}")
                if (seconds < 0L || seconds > 0xFFFFFFFFL) throw Mp4FormatException("${box.type} time out of range")
                writeUInt32(payload, 4, seconds)
                writeUInt32(payload, 8, seconds)
            }
            1 -> {
                if (payload.size < 20) throw Mp4FormatException("truncated ${box.type}")
                if (seconds < 0L) throw Mp4FormatException("${box.type} time out of range")
                writeUInt64(payload, 4, seconds)
                writeUInt64(payload, 12, seconds)
            }
            else -> throw Mp4FormatException("unsupported ${box.type} version")
        }
        box.payload = payload
    }

    private fun readItemText(item: Box): String {
        val bytes = item.payload
        var position = 0
        while (position + 8 <= bytes.size) {
            val size32 = readUInt32(bytes, position)
            val type = String(bytes, position + 4, 4, CHARSET)
            var headerSize = 8
            val size: Long
            if (size32 == 1L) {
                if (bytes.size - position < 16) break
                size = readUInt64(bytes, position + 8)
                headerSize = 16
            } else if (size32 == 0L) {
                size = (bytes.size - position).toLong()
            } else {
                size = size32
            }
            if (size < headerSize.toLong() || size > (bytes.size - position).toLong()) break
            val boxEnd = position + size.toInt()
            if (type == "data" && boxEnd - (position + headerSize) >= 8) {
                val textStart = position + headerSize + 8
                return String(bytes, textStart, boxEnd - textStart, Charsets.UTF_8).trimEnd('\u0000')
            }
            position = boxEnd
        }
        return ""
    }

    private fun updateTitle(moovChildren: MutableList<Box>, title: String) {
        // 일부 QuickTime 파일은 udta 아래에 ©nam을 직접 두므로 함께 정리합니다.
        findChild(moovChildren, "udta")?.children?.removeAll { it.type == "©nam" }
        if (title.isBlank()) {
            findUdataMetaIlst(moovChildren, create = false)?.children?.removeAll { it.type == "©nam" }
            return
        }
        val ilst = findUdataMetaIlst(moovChildren, create = true)
            ?: throw Mp4FormatException("unable to create metadata box")
        val items = ilst.children ?: throw Mp4FormatException("invalid ilst box")
        items.removeAll { it.type == "©nam" }
        items.add(0, createTextItem("©nam", title))
    }

    private fun findUdataMetaIlst(moovChildren: MutableList<Box>, create: Boolean): Box? {
        var udta = findChild(moovChildren, "udta")
        if (udta == null) {
            if (!create) return null
            udta = Box("udta", children = mutableListOf())
            moovChildren += udta
        }
        val udtaChildren = udta.children ?: throw Mp4FormatException("invalid udta box")
        var meta = findChild(udtaChildren, "meta")
        if (meta == null) {
            if (!create) return null
            meta = createMetaBox()
            udtaChildren += meta
        }
        val metaChildren = meta.children ?: throw Mp4FormatException("invalid meta box")
        var ilst = findChild(metaChildren, "ilst")
        if (ilst == null) {
            if (!create) return null
            ilst = Box("ilst", children = mutableListOf())
            metaChildren += ilst
        }
        if (ilst.children == null) throw Mp4FormatException("invalid ilst box")
        return ilst
    }

    private fun createMetaBox(): Box {
        val hdlrPayload = ByteArray(24)
        "mdir".toByteArray(CHARSET).copyInto(hdlrPayload, 8)
        "appl".toByteArray(CHARSET).copyInto(hdlrPayload, 12)
        val hdlr = Box("hdlr", payload = hdlrPayload)
        val ilst = Box("ilst", children = mutableListOf())
        return Box(
            type = "meta",
            prefix = ByteArray(4),
            children = mutableListOf(hdlr, ilst)
        )
    }

    private fun createTextItem(type: String, value: String): Box {
        val dataPayload = ByteArrayOutputStream().apply {
            writeUInt32(this, 1L) // UTF-8
            writeUInt32(this, 0L) // locale
            write(value.toByteArray(Charsets.UTF_8))
        }.toByteArray()
        val dataBox = serializeBox(Box("data", payload = dataPayload))
        return Box(type, payload = dataBox)
    }

    private fun stripMetadataBoxes(children: MutableList<Box>) {
        val iterator = children.iterator()
        while (iterator.hasNext()) {
            val box = iterator.next()
            if (box.type == "udta" || box.type == "meta" || box.type == "id3 " || isXmpUuidBox(box)) {
                iterator.remove()
                continue
            }
            box.children?.let { stripMetadataBoxes(it) }
        }
    }

    private fun zeroHeaderTimes(children: MutableList<Box>) {
        for (box in children) {
            val nested = box.children
            if (nested != null) {
                zeroHeaderTimes(nested)
                continue
            }
            if (box.type != "mvhd" && box.type != "tkhd" && box.type != "mdhd") continue
            val payload = box.payload.copyOf()
            if (payload.isEmpty()) continue
            when (payload[0].toInt() and 0xFF) {
                0 -> if (payload.size >= 12) {
                    writeUInt32(payload, 4, 0L)
                    writeUInt32(payload, 8, 0L)
                }
                1 -> if (payload.size >= 20) {
                    writeUInt64(payload, 4, 0L)
                    writeUInt64(payload, 12, 0L)
                }
            }
            box.payload = payload
        }
    }

    private fun isXmpUuidBox(box: Box): Boolean {
        if (box.type != "uuid" || box.children != null || box.payload.size < 16) return false
        return XMP_UUID.indices.all { box.payload[it] == XMP_UUID[it] }
    }

    private fun isXmpUuidTop(channel: FileChannel, box: TopBox): Boolean {
        if (box.type != "uuid") return false
        if (box.totalSize - box.headerSize < 16L) return false
        val uuid = readBytes(channel, box.offset + box.headerSize, 16)
        return XMP_UUID.indices.all { uuid[it] == XMP_UUID[it] }
    }

    private fun adjustChunkOffsets(children: MutableList<Box>, mappings: List<MdatMapping>) {
        for (box in children) {
            val nested = box.children
            if (nested != null) {
                adjustChunkOffsets(nested, mappings)
                continue
            }
            when (box.type) {
                "stco" -> {
                    val payload = box.payload
                    if (payload.size < 8) throw Mp4FormatException("truncated stco")
                    val count = readUInt32(payload, 4)
                    if (count > ((payload.size - 8) / 4).toLong()) throw Mp4FormatException("invalid stco count")
                    val copy = payload.copyOf()
                    for (index in 0 until count.toInt()) {
                        val offset = readUInt32(payload, 8 + index * 4)
                        val adjusted = mapChunkOffset(offset, mappings)
                        if (adjusted > 0xFFFFFFFFL) throw Mp4FormatException("chunk offset overflow")
                        writeUInt32(copy, 8 + index * 4, adjusted)
                    }
                    box.payload = copy
                }
                "co64" -> {
                    val payload = box.payload
                    if (payload.size < 8) throw Mp4FormatException("truncated co64")
                    val count = readUInt32(payload, 4)
                    if (count > ((payload.size - 8) / 8).toLong()) throw Mp4FormatException("invalid co64 count")
                    val copy = payload.copyOf()
                    for (index in 0 until count.toInt()) {
                        val offset = readUInt64(payload, 8 + index * 8)
                        val adjusted = mapChunkOffset(offset, mappings)
                        if (adjusted < 0L) throw Mp4FormatException("chunk offset overflow")
                        writeUInt64(copy, 8 + index * 8, adjusted)
                    }
                    box.payload = copy
                }
            }
        }
    }

    private fun mapChunkOffset(offset: Long, mappings: List<MdatMapping>): Long {
        if (offset == 0L) return 0L
        val mapping = mappings.firstOrNull { offset >= it.oldStart && offset < it.oldEnd }
            ?: throw Mp4FormatException("chunk offset outside mdat")
        return offset + (mapping.newStart - mapping.oldStart)
    }

    private fun readBytes(channel: FileChannel, offset: Long, length: Int): ByteArray {
        val bytes = ByteArray(length)
        val buffer = ByteBuffer.wrap(bytes)
        var position = offset
        while (buffer.hasRemaining()) {
            val read = channel.read(buffer, position)
            if (read < 0) throw Mp4FormatException("unexpected end of file")
            position += read
        }
        return bytes
    }

    private fun copyRange(
        channel: FileChannel,
        offset: Long,
        length: Long,
        output: OutputStream,
        checkCancelled: () -> Unit = {}
    ) {
        val buffer = ByteBuffer.allocate(COPY_BUFFER_SIZE)
        var position = offset
        var remaining = length
        while (remaining > 0L) {
            checkCancelled()
            buffer.clear()
            buffer.limit(minOf(remaining, COPY_BUFFER_SIZE.toLong()).toInt())
            val read = channel.read(buffer, position)
            if (read < 0) throw Mp4FormatException("unexpected end of file")
            if (read == 0) continue
            output.write(buffer.array(), 0, read)
            position += read
            remaining -= read
        }
    }

    private fun readUInt32(bytes: ByteArray, offset: Int): Long {
        return ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
    }

    private fun readUInt64(bytes: ByteArray, offset: Int): Long {
        val high = readUInt32(bytes, offset)
        val low = readUInt32(bytes, offset + 4)
        if (high > 0x7FFFFFFFL) throw Mp4FormatException("64-bit value too large")
        return (high shl 32) or low
    }

    private fun writeUInt32(bytes: ByteArray, offset: Int, value: Long) {
        bytes[offset] = ((value ushr 24) and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        bytes[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 3] = (value and 0xFF).toByte()
    }

    private fun writeUInt64(bytes: ByteArray, offset: Int, value: Long) {
        writeUInt32(bytes, offset, value ushr 32)
        writeUInt32(bytes, offset + 4, value and 0xFFFFFFFFL)
    }

    private fun writeUInt32(out: OutputStream, value: Long) {
        out.write(((value ushr 24) and 0xFF).toInt())
        out.write(((value ushr 16) and 0xFF).toInt())
        out.write(((value ushr 8) and 0xFF).toInt())
        out.write((value and 0xFF).toInt())
    }

    private fun writeUInt64(out: OutputStream, value: Long) {
        writeUInt32(out, value ushr 32)
        writeUInt32(out, value and 0xFFFFFFFFL)
    }
}
