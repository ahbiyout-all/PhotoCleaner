package com.ahbiyout.photocleaner.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.Locale

/** 메타데이터를 수정·삭제할 수 있는 사진 컨테이너 형식입니다. */
internal enum class PhotoContainerFormat { JPEG, PNG, WEBP }

/**
 * 파일 이름 확장자와 MIME 타입으로 지원 형식을 판별합니다.
 * EXIF/XMP/IPTC/주석을 컨테이너 수준에서 제거할 수 있는 형식만 허용합니다.
 */
internal fun detectPhotoContainer(fileName: String, mimeType: String): PhotoContainerFormat? {
    val mime = mimeType.trim().lowercase(Locale.ROOT)
    when (mime) {
        "image/jpeg", "image/jpg" -> return PhotoContainerFormat.JPEG
        "image/png" -> return PhotoContainerFormat.PNG
        "image/webp" -> return PhotoContainerFormat.WEBP
    }
    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when (ext) {
        "jpg", "jpeg", "jpe" -> PhotoContainerFormat.JPEG
        "png" -> PhotoContainerFormat.PNG
        "webp" -> PhotoContainerFormat.WEBP
        else -> null
    }
}

internal fun mimeTypeForPhotoFormat(format: PhotoContainerFormat): String = when (format) {
    PhotoContainerFormat.JPEG -> "image/jpeg"
    PhotoContainerFormat.PNG -> "image/png"
    PhotoContainerFormat.WEBP -> "image/webp"
}

/**
 * 원본 컨테이너에서 개인정보/메타데이터를 제거해 새 파일로 씁니다.
 * - JPEG: APP1~APP13, APP15(EXIF/GPS/XMP/IPTC/ICC), COM 세그먼트 제거 (APP0 JFIF, APP14 Adobe 유지)
 * - PNG: tEXt/zTXt/iTXt/eXIf/tIME 청크 제거
 * - WebP: EXIF/XMP 청크 제거 및 RIFF 크기 재계산
 */
internal fun stripPhotoMetadata(source: File, target: File, format: PhotoContainerFormat) {
    when (format) {
        PhotoContainerFormat.JPEG -> FileInputStream(source).use { input ->
            FileOutputStream(target).use { output -> stripJpegMetadata(input, output) }
        }
        PhotoContainerFormat.PNG -> FileInputStream(source).use { input ->
            FileOutputStream(target).use { output -> stripPngMetadata(input, output) }
        }
        PhotoContainerFormat.WEBP -> stripWebpMetadata(source, target)
    }
}

private val PNG_SIGNATURE = byteArrayOf(
    0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
)
private val PNG_METADATA_CHUNKS = setOf("tEXt", "zTXt", "iTXt", "eXIf", "tIME")
private const val STREAM_BUFFER_SIZE = 64 * 1024

internal fun stripJpegMetadata(input: InputStream, output: OutputStream) {
    val src = if (input is BufferedInputStream) input else BufferedInputStream(input)
    val dst = BufferedOutputStream(output)
    val buffer = ByteArray(STREAM_BUFFER_SIZE)
    val first = src.read()
    val second = src.read()
    if (first != 0xFF || second != 0xD8) {
        throw IllegalArgumentException("not a JPEG file")
    }
    dst.write(0xFF)
    dst.write(0xD8)
    while (true) {
        val prefix = src.read()
        if (prefix < 0) throw EOFException("unexpected end of JPEG")
        if (prefix != 0xFF) throw IllegalArgumentException("invalid JPEG segment")
        var marker = src.read()
        while (marker == 0xFF) marker = src.read()
        if (marker < 0) throw EOFException("unexpected end of JPEG")
        when {
            marker == 0xD9 -> {
                dst.write(0xFF)
                dst.write(0xD9)
                break
            }
            marker == 0xDA -> {
                // 영상 데이터(스캔)부터는 EOI까지 그대로 복사합니다.
                dst.write(0xFF)
                dst.write(0xDA)
                copyAll(src, dst, buffer)
                break
            }
            marker == 0x01 || marker in 0xD0..0xD7 || marker == 0xD8 -> {
                dst.write(0xFF)
                dst.write(marker)
            }
            marker == 0x00 -> throw IllegalArgumentException("invalid JPEG marker")
            else -> {
                val hi = src.read()
                val lo = src.read()
                if (hi < 0 || lo < 0) throw EOFException("truncated JPEG segment")
                val length = (hi shl 8) or lo
                if (length < 2) throw IllegalArgumentException("invalid JPEG segment length")
                val payload = (length - 2).toLong()
                val keep = when (marker) {
                    0xE0, 0xEE -> true // APP0(JFIF), APP14(Adobe)
                    in 0xE1..0xEF -> false // APP1~APP13, APP15
                    0xFE -> false // COM
                    else -> true
                }
                if (keep) {
                    dst.write(0xFF)
                    dst.write(marker)
                    dst.write(hi)
                    dst.write(lo)
                    copyN(src, dst, payload, buffer)
                } else {
                    copyN(src, null, payload, buffer)
                }
            }
        }
    }
    dst.flush()
}

internal fun stripPngMetadata(input: InputStream, output: OutputStream) {
    val src = if (input is BufferedInputStream) input else BufferedInputStream(input)
    val dst = BufferedOutputStream(output)
    val buffer = ByteArray(STREAM_BUFFER_SIZE)
    val signature = ByteArray(8)
    readFully(src, signature, 0, signature.size)
    if (!signature.contentEquals(PNG_SIGNATURE)) {
        throw IllegalArgumentException("not a PNG file")
    }
    dst.write(signature)
    val header = ByteArray(8)
    val crc = ByteArray(4)
    while (readFullyOrEof(src, header, 0, header.size)) {
        val rawLength = readUInt32(header, 0)
        if (rawLength > Int.MAX_VALUE) throw IllegalArgumentException("PNG chunk too large")
        val length = rawLength.toInt()
        val type = String(header, 4, 4, Charsets.US_ASCII)
        val keep = type !in PNG_METADATA_CHUNKS
        if (keep) dst.write(header)
        copyN(src, if (keep) dst else null, length.toLong(), buffer)
        readFully(src, crc, 0, crc.size)
        if (keep) dst.write(crc)
        if (type == "IEND") break
    }
    dst.flush()
}

private fun stripWebpMetadata(source: File, target: File) {
    var totalSize = 12L
    FileInputStream(source).use { input ->
        val src = if (input is BufferedInputStream) input else BufferedInputStream(input)
        FileOutputStream(target).use { fileOut ->
            val out = BufferedOutputStream(fileOut)
            val header = ByteArray(12)
            readFully(src, header, 0, header.size)
            if (String(header, 0, 4, Charsets.US_ASCII) != "RIFF" ||
                String(header, 8, 4, Charsets.US_ASCII) != "WEBP"
            ) {
                throw IllegalArgumentException("not a WebP file")
            }
            out.write(header, 0, 4)
            out.write(ByteArray(4)) // RIFF 크기 자리표시자
            out.write(header, 8, 4)
            val chunkHeader = ByteArray(8)
            val buffer = ByteArray(STREAM_BUFFER_SIZE)
            while (readFullyOrEof(src, chunkHeader, 0, chunkHeader.size)) {
                val size = readUInt32LE(chunkHeader, 4)
                val type = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                val keep = type != "EXIF" && type != "XMP "
                val pad = size and 1L
                if (keep) {
                    out.write(chunkHeader)
                    copyN(src, out, size, buffer)
                    if (pad == 1L) copyN(src, out, 1L, buffer)
                    totalSize += 8L + size + pad
                } else {
                    copyN(src, null, size, buffer)
                    if (pad == 1L) copyN(src, null, 1L, buffer)
                }
            }
            out.flush()
        }
    }
    val riffSize = (totalSize - 8L).coerceIn(0L, 0xFFFFFFFFL)
    RandomAccessFile(target, "rw").use { raf ->
        raf.seek(4)
        raf.write(
            byteArrayOf(
                (riffSize and 0xFF).toByte(),
                ((riffSize ushr 8) and 0xFF).toByte(),
                ((riffSize ushr 16) and 0xFF).toByte(),
                ((riffSize ushr 24) and 0xFF).toByte()
            )
        )
        // VP8X 헤더의 EXIF(0x08)/XMP(0x04) 플래그도 지워 실제 청크 구성과 맞춥니다.
        if (raf.length() >= 21L) {
            val header = ByteArray(8)
            raf.seek(12)
            raf.readFully(header)
            if (String(header, 4, 4, Charsets.US_ASCII) == "VP8X") {
                raf.seek(20)
                val flags = raf.read()
                if (flags >= 0) {
                    raf.seek(20)
                    raf.write(flags and 0x0C.inv())
                }
            }
        }
    }
}

private fun readUInt32(bytes: ByteArray, offset: Int): Long {
    return ((bytes[offset].toLong() and 0xFF) shl 24) or
        ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
        ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
        (bytes[offset + 3].toLong() and 0xFF)
}

private fun readUInt32LE(bytes: ByteArray, offset: Int): Long {
    return (bytes[offset].toLong() and 0xFF) or
        ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
        ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
        ((bytes[offset + 3].toLong() and 0xFF) shl 24)
}

private fun readFully(input: InputStream, buffer: ByteArray, offset: Int, length: Int) {
    if (!readFullyOrEof(input, buffer, offset, length)) {
        throw EOFException("unexpected end of file")
    }
}

private fun readFullyOrEof(input: InputStream, buffer: ByteArray, offset: Int, length: Int): Boolean {
    var total = 0
    while (total < length) {
        val read = input.read(buffer, offset + total, length - total)
        if (read < 0) {
            if (total == 0) return false
            throw EOFException("unexpected end of file")
        }
        total += read
    }
    return true
}

private fun copyN(input: InputStream, output: OutputStream?, length: Long, buffer: ByteArray) {
    var remaining = length
    while (remaining > 0L) {
        val read = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
        if (read < 0) throw EOFException("unexpected end of file")
        if (read > 0 && output != null) output.write(buffer, 0, read)
        remaining -= read
    }
}

private fun copyAll(input: InputStream, output: OutputStream, buffer: ByteArray) {
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        if (read > 0) output.write(buffer, 0, read)
    }
}
