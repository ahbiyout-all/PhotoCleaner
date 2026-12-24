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
    val dHash3: Long = 0L,
    val dHash4: Long = 0L,
    val dHash5: Long = 0L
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
    val includeVideos: Boolean = false,
    val controlsExpanded: Boolean = false
)

/** 해시 캐시와 삭제 기록을 DataStore에 보관합니다. */
class PhotoStore(context: Context) {
    private val dataStore = context.applicationContext.photoDataStore

    val deleteLog: Flow<List<DeleteRecord>> = dataStore.data.map { prefs ->
        (prefs[LOG_KEY] ?: emptySet())
            .mapNotNull(CacheCodec::decodeLog)
            .sortedByDescending { it.time }
    }

    val settings: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            similarityThreshold = (prefs[SIMILARITY_KEY] ?: 5).coerceIn(1, 20),
            trashRetentionDays = (prefs[RETENTION_KEY] ?: 30).let { if (it in listOf(7, 30, 60)) it else 30 },
            includeVideos = prefs[INCLUDE_VIDEOS_KEY] ?: false,
            controlsExpanded = prefs[CONTROLS_EXPANDED_KEY] ?: false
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
            .mapNotNull(CacheCodec::decodeCache)
            .associate { (id, entry) -> id to entry }
    }

    suspend fun writeCache(entries: Map<String, CacheEntry>) {
        dataStore.edit { prefs ->
            prefs[CACHE_KEY] = entries.entries
                .take(MAX_CACHE)
                .map { (id, entry) -> CacheCodec.encodeCache(id, entry) }
                .toSet()
            prefs[CACHE_VERSION_KEY] = CACHE_VERSION
        }
    }

    suspend fun appendLog(records: List<DeleteRecord>) {
        if (records.isEmpty()) return
        dataStore.edit { prefs ->
            val current = prefs[LOG_KEY]?.toMutableList() ?: mutableListOf()
            current.addAll(0, records.map(CacheCodec::encodeLog))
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

    suspend fun setControlsExpanded(value: Boolean) {
        dataStore.edit { prefs -> prefs[CONTROLS_EXPANDED_KEY] = value }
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
        private val CONTROLS_EXPANDED_KEY = booleanPreferencesKey("controls_expanded")
        private val CACHE_VERSION_KEY = intPreferencesKey("cache_version")

        /** 해시 계산 방식이 바뀔 때 올립니다. (2: 동영상 다중 프레임 해시, 3: 프레임 5개) */
        private const val CACHE_VERSION = 3
        private const val MAX_CACHE = 200_000
        private const val MAX_LOG = 100
    }
}
