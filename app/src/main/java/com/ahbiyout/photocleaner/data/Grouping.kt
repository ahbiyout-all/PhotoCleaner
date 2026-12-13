package com.ahbiyout.photocleaner.data

import com.ahbiyout.photocleaner.util.HashUtil

object Grouping {
    private val EMPTY_LONGS = LongArray(0)
    data class PhotoGroup<T>(
        val key: String,
        val items: List<T>,
        val isExact: Boolean
    )

    /**
     * 1) SHA-256이 같은 항목 = 완전 중복
     * 2) 나머지 중 dHash 해밍 거리가 threshold 이하 = 유사 항목 (연결 요소 기준)
     *
     * 유사 비교는 64비트 해시를 8비트 청크 8개로 나눈 밴딩으로 후보 쌍만 비교합니다.
     * 해밍 거리 <= 5이면 8개 청크 중 최소 3개는 완전히 같아야 하므로
     * (비둘기집 원리) 같은 청크를 공유하는 쌍 안에 반드시 포함됩니다.
     * 덕분에 전체 쌍 비교 O(n^2) 없이 대량 사진에서도 빠르게 묶을 수 있습니다.
     *
     * 제네릭으로 만들어 JVM 단위 테스트에서 Android 클래스 없이 검증할 수 있습니다.
     */
    fun <T> group(
        items: List<T>,
        id: (T) -> Long,
        sha256: (T) -> String,
        dHash: (T) -> Long,
        similarityThreshold: Int = 5,
        extraDHashes: (T) -> LongArray = { EMPTY_LONGS },
        durationMs: (T) -> Long = { 0L }
    ): List<PhotoGroup<T>> {
        val groups = mutableListOf<PhotoGroup<T>>()

        items.groupBy(sha256)
            .filter { it.key.isNotEmpty() && it.value.size > 1 }
            .forEach { (hash, list) ->
                groups += PhotoGroup(hash.take(12), list, true)
            }

        val exactIds = groups.flatMap { group -> group.items.map(id) }.toSet()
        val candidates = items.filter { item ->
            id(item) !in exactIds && (dHash(item) != 0L || extraDHashes(item).any { it != 0L })
        }
        if (candidates.size < 2) {
            return groups.sortedByDescending { it.items.size }
        }

        val parent = IntArray(candidates.size) { it }

        fun find(x: Int): Int {
            var root = x
            while (parent[root] != root) root = parent[root]
            var cur = x
            while (parent[cur] != root) {
                val next = parent[cur]
                parent[cur] = root
                cur = next
            }
            return root
        }

        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        fun hashesOf(index: Int): LongArray {
            val item = candidates[index]
            val primary = dHash(item)
            val extras = extraDHashes(item)
            if (extras.isEmpty()) return if (primary != 0L) longArrayOf(primary) else EMPTY_LONGS
            val out = ArrayList<Long>(1 + extras.size)
            if (primary != 0L) out += primary
            for (h in extras) if (h != 0L && out.none { it == h }) out += h
            if (out.isEmpty()) return EMPTY_LONGS
            return out.toLongArray()
        }

        fun durationPenalty(i: Int, j: Int): Int {
            val da = durationMs(candidates[i])
            val db = durationMs(candidates[j])
            if (da <= 0L || db <= 0L) return 0
            val diff = kotlin.math.abs(da - db)
            val max = kotlin.math.max(da, db)
            // 길이가 크게 다르면 같은 영상 후보에서 제외(다른 클립일 가능성 높음)
            return if (diff > 2000L && diff * 100L > max * 20L) 100 else 0
        }

        fun distance(i: Int, j: Int): Int {
            val penalty = durationPenalty(i, j)
            if (penalty >= 100) return Int.MAX_VALUE
            val a = hashesOf(i)
            val b = hashesOf(j)
            if (a.isEmpty() || b.isEmpty()) return Int.MAX_VALUE
            var best = Int.MAX_VALUE
            for (ha in a) {
                for (hb in b) {
                    val d = HashUtil.hamming(ha, hb)
                    if (d < best) best = d
                    if (best == 0) return 0
                }
            }
            return best
        }

        fun maybeUnion(i: Int, j: Int) {
            if (find(i) != find(j) && distance(i, j) <= similarityThreshold) {
                union(i, j)
            }
        }

        if (similarityThreshold >= 8) {
            // 밴딩 보장이 깨지는 임계값에서는 전체 쌍 비교로 폴백
            for (i in candidates.indices) {
                for (j in i + 1 until candidates.size) {
                    maybeUnion(i, j)
                }
            }
        } else {
            val buckets = mutableMapOf<Pair<Int, Int>, MutableList<Int>>()
            for (index in candidates.indices) {
                val hs = hashesOf(index)
                val seen = HashSet<Int>(hs.size * 8)
                for (hash in hs) {
                    for (chunk in 0 until 8) {
                        val value = ((hash shr (chunk * 8)) and 0xFFL).toInt()
                        val key = (chunk shl 8) or value
                        if (seen.add(key)) {
                            buckets.getOrPut(chunk to value) { mutableListOf() } += index
                        }
                    }
                }
            }
            for (bucket in buckets.values) {
                if (bucket.size < 2) continue
                for (a in bucket.indices) {
                    for (b in a + 1 until bucket.size) {
                        maybeUnion(bucket[a], bucket[b])
                    }
                }
            }
        }

        val clusters = candidates.indices.groupBy { find(it) }
        for ((_, indices) in clusters) {
            if (indices.size > 1) {
                val cluster = indices.map { candidates[it] }
                groups += PhotoGroup(
                    key = "similar-${id(cluster[0])}",
                    items = cluster,
                    isExact = false
                )
            }
        }
        return groups.sortedByDescending { it.items.size }
    }

    /**
     * 시간 간격이 가깝고 장면이 비슷한 연속 촬영 묶음을 찾습니다.
     * 정렬 후 시간 간격이 maxGapMs를 넘거나 이웃 해밍 거리가 임계값을 넘으면 묶음이 끊깁니다.
     */
    fun <T> findSequences(
        items: List<T>,
        dateTaken: (T) -> Long,
        dHash: (T) -> Long,
        maxGapMs: Long = 3000,
        similarityThreshold: Int = 10,
        minSize: Int = 3
    ): List<List<T>> {
        val sorted = items.filter { dateTaken(it) > 0 }.sortedBy { dateTaken(it) }
        val result = mutableListOf<List<T>>()
        var current = mutableListOf<T>()

        fun closeCurrent() {
            if (current.size >= minSize) {
                result += current.toList()
            }
            current = mutableListOf()
        }

        for (item in sorted) {
            if (current.isEmpty()) {
                current += item
                continue
            }
            val previous = current.last()
            val gap = dateTaken(item) - dateTaken(previous)
            val similar = dHash(previous) == 0L || dHash(item) == 0L ||
                HashUtil.hamming(dHash(previous), dHash(item)) <= similarityThreshold
            if (gap > maxGapMs || !similar) {
                closeCurrent()
                current += item
            } else {
                current += item
            }
        }
        closeCurrent()
        return result
    }

    /** 폴더명/파일명에 스크린샷 표시가 있는지 (스크린샷 제외 필터용) */
    fun isScreenshot(name: String, bucket: String?): Boolean {
        val bucketName = bucket?.lowercase() ?: ""
        if (bucketName.contains("screenshot") || bucketName.contains("스크린샷")) return true
        val fileName = name.lowercase()
        return fileName.contains("screenshot") || fileName.contains("스크린샷")
    }

    /** 그룹마다 가장 큰 사진 1장은 남긴다고 가정했을 때 지울 수 있는 총 용량 */
    fun <T> reclaimableBytes(groups: List<PhotoGroup<T>>, size: (T) -> Long): Long =
        groups.sumOf { group ->
            group.items.sumOf(size) - (group.items.maxOfOrNull(size) ?: 0L)
        }
}
