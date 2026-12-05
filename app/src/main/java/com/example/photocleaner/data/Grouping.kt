package com.example.photocleaner.data

import com.example.photocleaner.util.HashUtil

object Grouping {
    data class PhotoGroup<T>(
        val key: String,
        val items: List<T>,
        val isExact: Boolean
    )

    /**
     * 1) SHA-256이 같은 항목 = 완전 중복
     * 2) 나머지 중 dHash 해밍 거리가 threshold 이하 = 유사 항목
     *
     * 제네릭으로 만들어 JVM 단위 테스트에서 Android 클래스 없이 검증할 수 있습니다.
     */
    fun <T> group(
        items: List<T>,
        id: (T) -> Long,
        sha256: (T) -> String,
        dHash: (T) -> Long,
        similarityThreshold: Int = 5
    ): List<PhotoGroup<T>> {
        val groups = mutableListOf<PhotoGroup<T>>()

        items.groupBy(sha256)
            .filter { it.key.isNotEmpty() && it.value.size > 1 }
            .forEach { (hash, list) ->
                groups += PhotoGroup(hash.take(12), list, true)
            }

        val exactIds = groups.flatMap { group -> group.items.map(id) }.toSet()
        val candidates = items.filter { item -> id(item) !in exactIds && dHash(item) != 0L }
        val visited = BooleanArray(candidates.size)

        for (i in candidates.indices) {
            if (visited[i]) continue
            visited[i] = true
            val cluster = mutableListOf(candidates[i])
            for (j in i + 1 until candidates.size) {
                if (!visited[j] &&
                    HashUtil.hamming(dHash(candidates[i]), dHash(candidates[j])) <= similarityThreshold
                ) {
                    visited[j] = true
                    cluster += candidates[j]
                }
            }
            if (cluster.size > 1) {
                groups += PhotoGroup(
                    key = "similar-${id(candidates[0])}",
                    items = cluster,
                    isExact = false
                )
            }
        }
        return groups.sortedByDescending { it.items.size }
    }
}
