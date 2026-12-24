package com.ahbiyout.photocleaner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HashCacheStorageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun entry(size: Long = 100L, camera: String = "Pixel") = CacheEntry(
        size = size,
        dateModified = size * 2,
        sha256 = "sha-$size",
        dHash = size xor 0x55,
        exif = ExifInfo(camera = camera),
        partialHash = "partial-$size",
        blurScore = 123.5,
        dHash2 = 1L,
        dHash3 = 2L,
        dHash4 = 3L,
        dHash5 = 4L
    )

    @Test
    fun round_trips_entries_including_special_characters() {
        val storage = HashCacheStorage(File(tempFolder.root, "hash_cache.bin"), version = 3)
        val entries = linkedMapOf(
            "IMAGE:1" to entry(100L, "Pixel\n카메라"),
            "VIDEO:2" to entry(200L, "cam\u001fwith sep\\and\\slash")
        )
        storage.write(entries, maxEntries = 100)
        assertTrue(storage.exists())
        assertEquals(entries, storage.read())
    }

    @Test
    fun missing_file_reads_empty() {
        val storage = HashCacheStorage(File(tempFolder.root, "missing.bin"), version = 3)
        assertFalse(storage.exists())
        assertTrue(storage.read().isEmpty())
    }

    @Test
    fun version_mismatch_reads_empty() {
        val file = File(tempFolder.root, "hash_cache.bin")
        HashCacheStorage(file, version = 3).write(mapOf("IMAGE:1" to entry()), maxEntries = 100)
        val newer = HashCacheStorage(file, version = 4)
        assertTrue(newer.read().isEmpty())
    }

    @Test
    fun truncated_file_reads_empty() {
        val file = File(tempFolder.root, "hash_cache.bin")
        val storage = HashCacheStorage(file, version = 3)
        val entries = (1L..20L).associate { "IMAGE:$it" to entry(it) }
        storage.write(entries, maxEntries = 100)
        val bytes = file.readBytes()
        file.writeBytes(bytes.copyOf(bytes.size / 2))
        assertTrue(storage.read().isEmpty())
    }

    @Test
    fun corrupt_file_reads_empty() {
        val file = File(tempFolder.root, "hash_cache.bin")
        file.writeBytes("not a cache file".toByteArray())
        assertTrue(HashCacheStorage(file, version = 3).read().isEmpty())
    }

    @Test
    fun max_entries_limits_saved_count() {
        val storage = HashCacheStorage(File(tempFolder.root, "hash_cache.bin"), version = 3)
        val entries = (1L..5L).associate { "IMAGE:$it" to entry(it) }
        storage.write(entries, maxEntries = 3)
        val read = storage.read()
        assertEquals(3, read.size)
        assertEquals(setOf("IMAGE:1", "IMAGE:2", "IMAGE:3"), read.keys)
    }

    @Test
    fun overwrite_replaces_previous_content() {
        val storage = HashCacheStorage(File(tempFolder.root, "hash_cache.bin"), version = 3)
        storage.write(mapOf("IMAGE:1" to entry(1L)), maxEntries = 100)
        val replacement = mapOf("VIDEO:9" to entry(9L))
        storage.write(replacement, maxEntries = 100)
        assertEquals(replacement, storage.read())
        assertFalse(File(tempFolder.root, "hash_cache.bin.tmp").exists())
    }

    @Test
    fun clear_removes_file_and_reads_empty() {
        val file = File(tempFolder.root, "hash_cache.bin")
        val storage = HashCacheStorage(file, version = 3)
        storage.write(mapOf("IMAGE:1" to entry()), maxEntries = 100)
        storage.clear()
        assertFalse(file.exists())
        assertTrue(storage.read().isEmpty())
    }
}
