package com.ahbiyout.photocleaner.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.photoDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "photocleaner_prefs"
)

data class CacheEntry(
    val size: Long,
    val dateModified: Long,
    val sha256: String,
    val dHash: Long,
    val exif: ExifInfo = ExifInfo(),
    val partialHash: String = "",
    val blurScore: Double = -1.0,
    val dHash2: Long = 0L,
    val dHash3: Long = 0L
)

data class DeleteRecord(
    val time: Long,
    val name: String,
    val size: Long,
    val success: Boolean
)

data class AppSettings(
    val similarityThreshold: Int = 5,
    val trashRetentionDays: Int = 30,
    val includeVideos: Boolean = false
)

/** 해시 캐시와 삭제 기록을 DataStore에 보관합니다. */
class PhotoStore(context: Context) {
    private val dataStore = context.applicationContext.photoDataStore

    val deleteLog: Flow<List<DeleteRecord>> = dataStore.data.map { prefs ->
        (prefs[LOG_KEY] ?: emptySet())
            .mapNotNull(::decodeLog)
            .sortedByDescending { it.time }
    }

    val settings: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            similarityThreshold = (prefs[SIMILARITY_KEY] ?: 5).coerceIn(1, 20),
            trashRetentionDays = (prefs[RETENTION_KEY] ?: 30).let { if (it in listOf(7, 30, 60)) it else 30 },
            includeVideos = prefs[INCLUDE_VIDEOS_KEY] ?: false
        )
    }

    val excludedBuckets: Flow<Set<String>> = dataStore.data.map { prefs ->
        prefs[EXCLUDED_BUCKETS_KEY] ?: emptySet()
    }

    suspend fun readCache(): Map<String, CacheEntry> {
        val prefs = dataStore.data.first()
        // 해시 알고리즘(동영상 다중 프레임 등)이 바뀌면 이전 캐시는 한 번 버립니다.
        if ((prefs[CACHE_VERSION_KEY] ?: 0) != CACHE_VERSION) return emptyMap()
        return (prefs[CACHE_KEY] ?: emptySet())
            .mapNotNull(::decodeCache)
            .associate { (id, entry) -> id to entry }
    }

    suspend fun writeCache(entries: Map<String, CacheEntry>) {
        dataStore.edit { prefs ->
            prefs[CACHE_KEY] = entries.entries
                .take(MAX_CACHE)
                .map { (id, entry) -> encodeCache(id, entry) }
                .toSet()
            prefs[CACHE_VERSION_KEY] = CACHE_VERSION
        }
    }

    suspend fun appendLog(records: List<DeleteRecord>) {
        if (records.isEmpty()) return
        dataStore.edit { prefs ->
            val current = prefs[LOG_KEY]?.toMutableList() ?: mutableListOf()
            current.addAll(0, records.map(::encodeLog))
            prefs[LOG_KEY] = current.take(MAX_LOG).toSet()
        }
    }

    suspend fun clearLog() {
        dataStore.edit { prefs -> prefs.remove(LOG_KEY) }
    }

    suspend fun clearCache() {
        dataStore.edit { prefs ->
            prefs.remove(CACHE_KEY)
            prefs.remove(CACHE_VERSION_KEY)
        }
    }

    suspend fun setSimilarityThreshold(value: Int) {
        dataStore.edit { prefs -> prefs[SIMILARITY_KEY] = value.coerceIn(1, 20) }
    }

    suspend fun setTrashRetentionDays(value: Int) {
        val safe = if (value in listOf(7, 30, 60)) value else 30
        dataStore.edit { prefs -> prefs[RETENTION_KEY] = safe }
    }

    suspend fun setIncludeVideos(value: Boolean) {
        dataStore.edit { prefs -> prefs[INCLUDE_VIDEOS_KEY] = value }
    }

    suspend fun setExcludedBuckets(values: Set<String>) {
        dataStore.edit { prefs -> prefs[EXCLUDED_BUCKETS_KEY] = values }
    }

    companion object {
        private val CACHE_KEY = stringSetPreferencesKey("hash_cache")
        private val LOG_KEY = stringSetPreferencesKey("delete_log")
        private val SIMILARITY_KEY = intPreferencesKey("similarity_threshold")
        private val RETENTION_KEY = intPreferencesKey("trash_retention_days")
        private val EXCLUDED_BUCKETS_KEY = stringSetPreferencesKey("excluded_buckets")
        private val INCLUDE_VIDEOS_KEY = booleanPreferencesKey("include_videos")
        private val CACHE_VERSION_KEY = intPreferencesKey("cache_version")

        /** 해시 계산 방식이 바뀔 때 올립니다. (2: 동영상 다중 프레임 해시) */
        private const val CACHE_VERSION = 2
        private const val MAX_CACHE = 200_000
        private const val MAX_LOG = 100
    }
}

private fun encode(vararg parts: String?): String = parts.joinToString(PhotoStoreSEP.toString()) { value ->
    (value ?: "")
        .replace("\\", "\\\\")
        .replace(PhotoStoreSEP.toString(), "\\s")
}

private const val PhotoStoreSEP = '\u001f'

private fun decode(raw: String): List<String> {
    val result = mutableListOf<String>()
    val current = StringBuilder()
    var escaped = false
    for (ch in raw) {
        when {
            escaped -> {
                current.append(if (ch == 's') PhotoStoreSEP else ch)
                escaped = false
            }
            ch == '\\' -> escaped = true
            ch == PhotoStoreSEP -> {
                result += current.toString()
                current.clear()
            }
            else -> current.append(ch)
        }
    }
    result += current.toString()
    return result
}

private fun encodeCache(id: String, entry: CacheEntry): String = encode(
    id,
    entry.size.toString(),
    entry.dateModified.toString(),
    entry.sha256,
    entry.dHash.toString(),
    entry.exif.camera,
    entry.exif.dateTime,
    entry.exif.latitude?.toString(),
    entry.exif.longitude?.toString(),
    entry.exif.iso,
    entry.exif.aperture,
    entry.exif.exposure,
    entry.partialHash,
    entry.blurScore.toString(),
    entry.dHash2.toString(),
    entry.dHash3.toString()
)

private fun decodeCache(raw: String): Pair<String, CacheEntry>? {
    val p = decode(raw)
    if (p.size < 12) return null
    return try {
        val exif = ExifInfo(
            camera = p[5].ifBlank { null },
            dateTime = p[6].ifBlank { null },
            latitude = p[7].ifBlank { null }?.toDoubleOrNull(),
            longitude = p[8].ifBlank { null }?.toDoubleOrNull(),
            iso = p[9].ifBlank { null },
            aperture = p[10].ifBlank { null },
            exposure = p[11].ifBlank { null }
        )
        val key = if (p[0].contains(":")) p[0] else "IMAGE:${p[0]}"
        key to CacheEntry(
            size = p[1].toLong(),
            dateModified = p[2].toLong(),
            sha256 = p[3],
            dHash = p[4].toLong(),
            exif = exif,
            partialHash = if (p.size >= 13) p[12] else "",
            blurScore = if (p.size >= 14) p[13].toDoubleOrNull() ?: -1.0 else -1.0,
            dHash2 = if (p.size >= 15) p[14].toLongOrNull() ?: 0L else 0L,
            dHash3 = if (p.size >= 16) p[15].toLongOrNull() ?: 0L else 0L
        )
    } catch (e: NumberFormatException) {
        null
    }
}

private fun encodeLog(record: DeleteRecord): String = encode(
    record.time.toString(),
    record.name,
    record.size.toString(),
    record.success.toString()
)

private fun decodeLog(raw: String): DeleteRecord? {
    val p = decode(raw)
    if (p.size < 4) return null
    return try {
        DeleteRecord(
            time = p[0].toLong(),
            name = p[1],
            size = p[2].toLong(),
            success = p[3].toBoolean()
        )
    } catch (e: NumberFormatException) {
        null
    }
}
