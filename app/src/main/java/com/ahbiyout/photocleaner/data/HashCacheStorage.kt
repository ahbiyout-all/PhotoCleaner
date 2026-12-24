package com.ahbiyout.photocleaner.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * 해시 캐시 전용 파일 저장소입니다.
 *
 * DataStore(Preferences)는 작은 설정값을 위한 곳이라 수만~수십만 개의 캐시 항목을
 * stringSet으로 넣으면 매번 전체를 읽고 다시 직렬화해야 해 비용과 메모리 사용이 큽니다.
 * 캐시는 전용 파일에 모아 두고 파일이 있을 때만 읽습니다.
 *
 * 파일 형식: 매직(int) + 캐시 버전(int) + 항목 수(int) +
 * 항목마다 [UTF-8 바이트 길이(int) + CacheCodec 문자열].
 * 임시 파일에 모두 쓴 뒤 rename으로 교체하므로 중간에 실패해도 기존 캐시가 깨지지 않습니다.
 * Android 클래스에 의존하지 않아 JVM 단위 테스트로 검증할 수 있습니다.
 */
class HashCacheStorage(
    private val file: File,
    private val version: Int
) {
    private val lock = Any()

    fun exists(): Boolean = synchronized(lock) { file.exists() }

    fun read(): Map<String, CacheEntry> {
        val result: Map<String, CacheEntry>
        synchronized(lock) { result = readLocked() }
        return result
    }

    private fun readLocked(): Map<String, CacheEntry> {
        if (!file.exists()) return emptyMap()
        return try {
            DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
                val magic = input.readInt()
                val fileVersion = input.readInt()
                if (magic != MAGIC || fileVersion != version) return emptyMap()
                val count = input.readInt()
                if (count < 0) return emptyMap()
                val result = LinkedHashMap<String, CacheEntry>(minOf(count, 1024).coerceAtLeast(16))
                repeat(count) {
                    val length = input.readInt()
                    if (length < 0 || length > MAX_RECORD_BYTES) return emptyMap()
                    val bytes = ByteArray(length)
                    input.readFully(bytes)
                    CacheCodec.decodeCache(bytes.toString(Charsets.UTF_8))?.let { (id, entry) ->
                        result[id] = entry
                    }
                }
                result
            }
        } catch (e: EOFException) {
            // 중간에 끊긴 파일은 없는 것으로 보고 다음 스캔에서 다시 계산합니다.
            emptyMap()
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun write(entries: Map<String, CacheEntry>, maxEntries: Int) {
        synchronized(lock) { writeLocked(entries, maxEntries) }
    }

    private fun writeLocked(entries: Map<String, CacheEntry>, maxEntries: Int) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        try {
            file.parentFile?.mkdirs()
            DataOutputStream(BufferedOutputStream(FileOutputStream(tmp))).use { output ->
                val selected = if (entries.size > maxEntries) entries.entries.take(maxEntries) else entries.entries
                output.writeInt(MAGIC)
                output.writeInt(version)
                output.writeInt(selected.size)
                for ((id, entry) in selected) {
                    val bytes = CacheCodec.encodeCache(id, entry).toByteArray(Charsets.UTF_8)
                    output.writeInt(bytes.size)
                    output.write(bytes)
                }
            }
            if (!tmp.renameTo(file)) {
                file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            }
        } catch (e: Exception) {
            // 캐시 저장 실패는 스캔 결과를 막지 않습니다. (다음 스캔에서 다시 계산)
            runCatching { tmp.delete() }
        }
    }

    fun clear() {
        synchronized(lock) {
            runCatching { file.delete() }
            runCatching { File(file.parentFile, file.name + ".tmp").delete() }
        }
    }

    companion object {
        private const val MAGIC = 0x50434331 // "PCC1"
        private const val MAX_RECORD_BYTES = 1_000_000
    }
}
