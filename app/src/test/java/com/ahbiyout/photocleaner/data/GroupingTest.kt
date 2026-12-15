package com.ahbiyout.photocleaner.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupingTest {

    data class Item(val id: Long, val sha: String, val hash: Long, val size: Long = 0L)

    private fun group(items: List<Item>, threshold: Int = 5) = Grouping.group(
        items = items,
        id = { it.id },
        sha256 = { it.sha },
        dHash = { it.hash },
        similarityThreshold = threshold
    )

    @Test
    fun groups_exact_duplicates_by_sha256() {
        val items = listOf(
            Item(1, "aaa", 1L),
            Item(2, "aaa", 2L),
            Item(3, "bbb", 3L)
        )
        val groups = group(items)

        assertEquals(1, groups.size)
        assertEquals(true, groups[0].isExact)
        assertEquals(setOf(1L, 2L), groups[0].items.map { it.id }.toSet())
    }

    @Test
    fun groups_similar_items_within_threshold() {
        val items = listOf(
            Item(1, "a", 0b1000L),
            Item(2, "b", 0b1001L),
            Item(3, "c", 0b1111L)
        )
        val groups = group(items, threshold = 1)

        assertEquals(1, groups.size)
        assertEquals(false, groups[0].isExact)
        assertEquals(setOf(1L, 2L), groups[0].items.map { it.id }.toSet())
    }

    @Test
    fun similar_clustering_chains_through_intermediate() {
        val items = listOf(
            Item(1, "a", 0b1000L),
            Item(2, "b", 0b1001L),
            Item(3, "c", 0b1011L)
        )
        val groups = group(items, threshold = 1)

        assertEquals(1, groups.size)
        assertEquals(setOf(1L, 2L, 3L), groups[0].items.map { it.id }.toSet())
    }

    @Test
    fun items_with_zero_hash_are_not_grouped_as_similar() {
        val items = listOf(Item(1, "a", 0L), Item(2, "b", 0L))
        assertEquals(0, group(items).size)
    }

    @Test
    fun detects_screenshots_by_bucket_or_name() {
        assertEquals(true, Grouping.isScreenshot("IMG_1.jpg", "Screenshots"))
        assertEquals(true, Grouping.isScreenshot("Screenshot_2026.png", null))
        assertEquals(false, Grouping.isScreenshot("IMG_2026.jpg", "Camera"))
    }

    @Test
    fun reclaimable_bytes_keeps_largest_item() {
        val groups = listOf(
            Grouping.PhotoGroup(
                "k",
                listOf(Item(1, "a", 1, size = 100L), Item(2, "b", 2, size = 40L)),
                true
            )
        )
        assertEquals(40L, Grouping.reclaimableBytes(groups) { it.size })
    }

    @Test
    fun find_sequences_groups_consecutive_similar_photos() {
        val items = listOf(
            Item(0, "a", 0b1000L),
            Item(1, "b", 0b1001L),
            Item(2, "c", 0b1011L)
        )
        val sequences = Grouping.findSequences(items, { (it.id + 1) * 1000L }, { it.hash })
        assertEquals(1, sequences.size)
        assertEquals(listOf(0L, 1L, 2L), sequences[0].map { it.id })
    }

    @Test
    fun find_sequences_breaks_on_time_gap() {
        val items = listOf(
            Item(0, "a", 0b1000L),
            Item(1, "b", 0b1001L),
            Item(10, "c", 0b1000L),
            Item(11, "d", 0b1001L),
            Item(12, "e", 0b1011L)
        )
        val sequences = Grouping.findSequences(items, { (it.id + 1) * 1000L }, { it.hash })
        assertEquals(1, sequences.size)
        assertEquals(listOf(10L, 11L, 12L), sequences[0].map { it.id })
    }

    @Test
    fun find_sequences_breaks_on_scene_change() {
        val items = listOf(
            Item(0, "a", 0b00001000L),
            Item(1, "b", 0b00001001L),
            Item(2, "c", 0b11110000L)
        )
        val sequences = Grouping.findSequences(
            items, { it.id * 1000L }, { it.hash }, similarityThreshold = 5
        )
        assertEquals(0, sequences.size)
    }

    @Test
    fun video_duration_guard_keeps_different_length_clips_apart() {
        val items = listOf(
            Item(1, "a", 0b1000L),
            Item(2, "b", 0b1001L)
        )
        // 같은 프레임 해시라도 길이(30초 vs 3초)가 크게 다르면 같은 영상으로 묶지 않음
        val groups = Grouping.group(
            items = items,
            id = { it.id },
            sha256 = { it.sha },
            dHash = { it.hash },
            similarityThreshold = 1,
            durationMs = { if (it.id == 1L) 30_000L else 3_000L }
        )
        assertEquals(0, groups.size)
    }

    @Test
    fun video_multi_frame_samples_match_when_any_frame_is_close() {
        val items = listOf(
            Item(1, "a", 0b00001000L),
            Item(2, "b", 0b10000000L)
        )
        val extras = mapOf(
            1L to longArrayOf(0b11110000L),
            2L to longArrayOf(0b00001001L)
        )
        // 대표 해시는 멀지만 두 번째 프레임 샘플(1001 vs 1000)이 가까워 같은 그룹
        val groups = Grouping.group(
            items = items,
            id = { it.id },
            sha256 = { it.sha },
            dHash = { it.hash },
            similarityThreshold = 1,
            extraDHashes = { extras[it.id] ?: LongArray(0) },
            durationMs = { 5_000L }
        )
        assertEquals(1, groups.size)
        assertEquals(setOf(1L, 2L), groups[0].items.map { it.id }.toSet())
    }

    @Test
    fun high_threshold_uses_full_pair_comparison() {
        val items = listOf(
            Item(1, "a", 0x0000_0000_0000_0001L),
            Item(2, "b", 0x0F0F_0F0F_0F0F_0F0EL)
        )
        // 해밍 거리 31: threshold 8(밴딩 폴백 경로)에서는 묶이지 않음
        val groups = Grouping.group(
            items = items,
            id = { it.id },
            sha256 = { it.sha },
            dHash = { it.hash },
            similarityThreshold = 8
        )
        assertEquals(0, groups.size)
    }

    @Test
    fun exact_duplicates_are_not_repeated_in_similar_groups() {
        val items = listOf(
            Item(1, "dup", 0L),
            Item(2, "dup", 0L),
            Item(3, "other", 0L)
        )
        val groups = group(items)

        assertEquals(1, groups.size)
        assertEquals(2, groups[0].items.size)
    }

    @Test
    fun empty_sha_is_never_treated_as_exact_duplicate() {
        val items = listOf(
            Item(1, "", 0b1000L),
            Item(2, "", 0b1001L)
        )
        val groups = group(items, threshold = 1)

        // exact 그룹은 만들어지지 않고, dHash가 같지 않으면 유사 그룹도 없음
        assertEquals(0, groups.count { it.isExact })
    }

    @Test
    fun similarity_boundary_is_inclusive() {
        val items = listOf(Item(1, "a", 0b1000L), Item(2, "b", 0b1011L)) // hamming = 2
        assertEquals(1, group(items, threshold = 2).size)
        assertEquals(0, group(items, threshold = 1).size)
    }

    @Test
    fun threshold_zero_only_groups_identical_hashes() {
        val items = listOf(
            Item(1, "a", 0b1000L),
            Item(2, "b", 0b1000L),
            Item(3, "c", 0b1001L)
        )
        val groups = group(items, threshold = 0)
        assertEquals(1, groups.size)
        assertEquals(setOf(1L, 2L), groups[0].items.map { it.id }.toSet())
    }

    @Test
    fun duration_guard_allows_small_length_difference() {
        val items = listOf(Item(1, "a", 0b1000L), Item(2, "b", 0b1001L))
        // 10초 vs 12초: 차이 2초(경계) 이하라 같은 영상 후보로 허용
        val groups = Grouping.group(
            items = items,
            id = { it.id },
            sha256 = { it.sha },
            dHash = { it.hash },
            similarityThreshold = 1,
            durationMs = { if (it.id == 1L) 10_000L else 12_000L }
        )
        assertEquals(1, groups.size)
    }

    @Test
    fun duration_guard_is_skipped_when_duration_unknown() {
        val items = listOf(Item(1, "a", 0b1000L), Item(2, "b", 0b1001L))
        val groups = Grouping.group(
            items = items,
            id = { it.id },
            sha256 = { it.sha },
            dHash = { it.hash },
            similarityThreshold = 1,
            durationMs = { 0L }
        )
        assertEquals(1, groups.size)
    }

    @Test
    fun zero_primary_hash_can_still_match_via_extra_frame() {
        val extras = mapOf(1L to longArrayOf(0b1010L), 2L to longArrayOf(0b1011L))
        val items = listOf(Item(1, "a", 0L), Item(2, "b", 0L))
        val groups = Grouping.group(
            items = items,
            id = { it.id },
            sha256 = { it.sha },
            dHash = { it.hash },
            similarityThreshold = 1,
            extraDHashes = { extras[it.id] ?: LongArray(0) }
        )
        assertEquals(1, groups.size)
        assertEquals(setOf(1L, 2L), groups[0].items.map { it.id }.toSet())
    }

    @Test
    fun groups_are_sorted_by_item_count_descending() {
        val items = listOf(
            Item(1, "x", 0b1000L),
            Item(2, "x", 0b1000L),
            Item(3, "y", 0b0001L),
            Item(4, "y", 0b0001L),
            Item(5, "z", 0b0100L),
            Item(6, "z", 0b0100L),
            Item(7, "w", 0b0010L),
            Item(8, "w", 0b0010L),
            Item(9, "w2", 0b0010L)
        )
        val groups = group(items)
        assertEquals(groups.map { it.items.size }, groups.map { it.items.size }.sortedDescending())
    }

    @Test
    fun find_sequences_requires_min_size() {
        val twoItems = listOf(Item(0, "a", 0b1000L), Item(1, "b", 0b1001L))
        val sequences = Grouping.findSequences(twoItems, { (it.id + 1) * 1000L }, { it.hash })
        assertEquals(0, sequences.size)
    }

    @Test
    fun find_sequences_respects_custom_gap() {
        val items = listOf(
            Item(0, "a", 0b1000L),
            Item(1, "b", 0b1001L),
            Item(2, "c", 0b1011L)
        )
        // 간격 2초(2000/4000/6000): 기본 maxGap(3초)에서는 묶이고, 1초로 줄이면 끊김
        assertEquals(1, Grouping.findSequences(items, { (it.id + 1) * 2000L }, { it.hash }).size)
        assertEquals(0, Grouping.findSequences(items, { (it.id + 1) * 2000L }, { it.hash }, maxGapMs = 1000).size)
    }

    @Test
    fun reclaimable_bytes_sums_across_groups() {
        val groups = listOf(
            Grouping.PhotoGroup("a", listOf(Item(1, "a", 1, size = 100L), Item(2, "b", 2, size = 40L)), true),
            Grouping.PhotoGroup("b", listOf(Item(3, "c", 3, size = 10L), Item(4, "d", 4, size = 5L)), false)
        )
        assertEquals(45L, Grouping.reclaimableBytes(groups) { it.size })
    }
}
