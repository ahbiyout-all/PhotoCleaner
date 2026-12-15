package com.ahbiyout.photocleaner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheCodecTest {

    @Test
    fun cache_entry_round_trips_all_fields() {
        val entry = CacheEntry(
            size = 1234L,
            dateModified = 5678L,
            sha256 = "abc123",
            dHash = 42L,
            exif = ExifInfo(camera = "Pixel", dateTime = "2026:01:02 03:04:05"),
            partialHash = "partial",
            blurScore = 812.5,
            dHash2 = 7L,
            dHash3 = 9L,
            dHash4 = 11L,
            dHash5 = 13L
        )
        val (key, decoded) = CacheCodec.decodeCache(CacheCodec.encodeCache("VIDEO:10", entry))!!
        assertEquals("VIDEO:10", key)
        assertEquals(entry, decoded)
    }

    @Test
    fun legacy_entry_without_newer_fields_uses_defaults() {
        // 예전 버전: id..exposure 12개 필드만 저장 (partialHash/blur/dHash2/3 없음)
        val legacy = CacheCodec.encode("12", "100", "200", "sha", "77", "cam", "", "", "", "", "", "")
        val (key, entry) = CacheCodec.decodeCache(legacy)!!
        assertEquals("IMAGE:12", key)
        assertEquals(100L, entry.size)
        assertEquals("sha", entry.sha256)
        assertEquals(77L, entry.dHash)
        assertEquals("", entry.partialHash)
        assertEquals(-1.0, entry.blurScore, 0.0)
        assertEquals(0L, entry.dHash2)
        assertEquals(0L, entry.dHash3)
    }

    @Test
    fun entry_from_three_frame_era_has_zero_extra_frames() {
        // 이전 버전: 16개 필드(dHash3까지)만 저장된 항목도 그대로 읽혀야 함
        val sixteen = CacheCodec.encode(
            "VIDEO:7", "100", "200", "sha", "77",
            "", "", "", "", "", "", "",
            "partial", "700.0", "3", "5"
        )
        val (key, entry) = CacheCodec.decodeCache(sixteen)!!
        assertEquals("VIDEO:7", key)
        assertEquals(3L, entry.dHash2)
        assertEquals(5L, entry.dHash3)
        assertEquals(0L, entry.dHash4)
        assertEquals(0L, entry.dHash5)
    }

    @Test
    fun separator_and_backslash_are_escaped() {
        val tricky = "a\\b\u001fc"
        val parts = CacheCodec.decode(CacheCodec.encode(tricky, "plain"))
        assertEquals(listOf(tricky, "plain"), parts)
    }

    @Test
    fun malformed_entry_returns_null_instead_of_crashing() {
        assertNull(CacheCodec.decodeCache("too\u001fshort"))
        assertNull(CacheCodec.decodeCache("1\u001fnot_a_number\u001f0\u001f0\u001f0\u001f\u001f\u001f\u001f\u001f\u001f\u001f"))
    }

    @Test
    fun delete_log_round_trips() {
        val record = DeleteRecord(time = 123L, name = "photo.jpg", size = 999L, success = true)
        assertEquals(record, CacheCodec.decodeLog(CacheCodec.encodeLog(record)))
    }

    @Test
    fun video_and_image_entries_with_same_numeric_id_stay_distinct() {
        val image = CacheEntry(1, 1, "img", 1)
        val video = CacheEntry(2, 2, "vid", 2)
        val map = listOf(
            CacheCodec.encodeCache("IMAGE:5", image),
            CacheCodec.encodeCache("VIDEO:5", video)
        ).mapNotNull(CacheCodec::decodeCache).toMap()

        assertEquals(setOf("IMAGE:5", "VIDEO:5"), map.keys)
        assertEquals("img", map["IMAGE:5"]!!.sha256)
        assertEquals("vid", map["VIDEO:5"]!!.sha256)
    }

    @Test
    fun empty_strings_survive_round_trip() {
        val raw = CacheCodec.encode("", "", "")
        assertEquals(listOf("", "", ""), CacheCodec.decode(raw))
    }

    @Test
    fun blur_score_is_kept_for_grouping_decisions() {
        val entry = CacheEntry(1, 1, "s", 1, blurScore = 599.9)
        val decoded = CacheCodec.decodeCache(CacheCodec.encodeCache("IMAGE:1", entry))!!.second
        assertTrue(decoded.blurScore < 600.0)
    }
}
