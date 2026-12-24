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
import java.io.File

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

/**
 * 설정·삭제 기록은 DataStore에, 대용량 해시 캐시는 전용 파일([HashCacheStorage])에 보관합니다.
 */
class PhotoStore(context: Context) {
    private val appContext = context.applicationContext
    private val dataStore = appContext.photoDataStore
    private val hashCache = HashCacheStorage(File(appContext.filesDir, CACHE_FILE_NAME), CACHE_VERSION)

    @Volatile
    private var legacyCacheChecked = false

    val deleteLog: Flow<List<DeleteRecord>> = dataStore.data.map { prefs ->
        (prefs[LOG_KEY] ?: emptySet())
            .mapNotNull(CacheCodec::decodeLog)
            .sortedByDescending { it.time }
    }

    val issueLog: Flow<List<IssueRecord>> = dataStore.data.map { prefs ->
        (prefs[ISSUE_LOG_KEY] ?: emptySet())
            .mapNotNull(IssueCodec::decode)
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
        migrateLegacyCacheOnce()
        // 해시 알고리즘(동영상 다중 프레임 등)이 바뀌면 파일 버전이 달라져 이전 캐시는 버려집니다.
        return hashCache.read()
    }

    /** 이전 버전이 DataStore에 저장하던 해시 캐시를 파일로 한 번만 옮기고 DataStore에서는 지웁니다. */
    private suspend fun migrateLegacyCacheOnce() {
        if (legacyCacheChecked) return
        val prefs = dataStore.data.first()
        val legacy = prefs[LEGACY_CACHE_KEY]
        val legacyVersion = prefs[LEGACY_CACHE_VERSION_KEY] ?: 0
        if (legacy != null) {
            if (legacyVersion == CACHE_VERSION && !hashCache.exists()) {
                val entries = legacy.mapNotNull(CacheCodec::decodeCache).associate { (id, entry) -> id to entry }
                if (entries.isNotEmpty()) hashCache.write(entries, MAX_CACHE)
            }
            dataStore.edit { prefs ->
                prefs.remove(LEGACY_CACHE_KEY)
                prefs.remove(LEGACY_CACHE_VERSION_KEY)
            }
        }
        legacyCacheChecked = true
    }

    suspend fun writeCache(entries: Map<String, CacheEntry>) {
        hashCache.write(entries, MAX_CACHE)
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

    suspend fun appendIssue(record: IssueRecord) {
        dataStore.edit { prefs ->
            prefs[ISSUE_LOG_KEY] = IssueCodec.append(
                existing = prefs[ISSUE_LOG_KEY].orEmpty(),
                record = record,
                maxEntries = MAX_ISSUES
            )
        }
    }

    suspend fun clearIssueLog() {
        dataStore.edit { prefs -> prefs.remove(ISSUE_LOG_KEY) }
    }

    suspend fun clearCache() {
        hashCache.clear()
        legacyCacheChecked = true
        dataStore.edit { prefs ->
            prefs.remove(LEGACY_CACHE_KEY)
            prefs.remove(LEGACY_CACHE_VERSION_KEY)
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
        // 예전 버전이 DataStore에 저장하던 해시 캐시 키 (마이그레이션 후 삭제)
        private val LEGACY_CACHE_KEY = stringSetPreferencesKey("hash_cache")
        private val LEGACY_CACHE_VERSION_KEY = intPreferencesKey("cache_version")
        private val LOG_KEY = stringSetPreferencesKey("delete_log")
        private val ISSUE_LOG_KEY = stringSetPreferencesKey("issue_log")
        private val SIMILARITY_KEY = intPreferencesKey("similarity_threshold")
        private val RETENTION_KEY = intPreferencesKey("trash_retention_days")
        private val EXCLUDED_BUCKETS_KEY = stringSetPreferencesKey("excluded_buckets")
        private val INCLUDE_VIDEOS_KEY = booleanPreferencesKey("include_videos")
        private val CONTROLS_EXPANDED_KEY = booleanPreferencesKey("controls_expanded")
        private const val CACHE_FILE_NAME = "hash_cache.bin"

        /** 해시 계산 방식이 바뀔 때 올립니다. (2: 동영상 다중 프레임 해시, 3: 프레임 5개) */
        private const val CACHE_VERSION = 3
        private const val MAX_CACHE = 200_000
        private const val MAX_LOG = 100
        private const val MAX_ISSUES = 50
    }
}
