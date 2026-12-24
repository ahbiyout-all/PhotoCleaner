package com.ahbiyout.photocleaner.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrashRepositoryTest {

    private fun indexEntry(
        id: String,
        fileName: String,
        filePath: String,
        expiresAt: Long,
        mediaKind: String? = null,
        durationMs: Long? = null
    ): JSONObject = JSONObject().apply {
        put("id", id)
        put("fileName", fileName)
        put("filePath", filePath)
        put("originalUri", "content://media/external/video/media/42")
        put("mimeType", "video/mp4")
        put("dateTaken", 1_700_000_000_000L)
        put("dateAdded", 1_700_000_000L)
        put("dateModified", 1_700_000_100L)
        put("size", 1_024L)
        put("width", 1920)
        put("height", 1080)
        put("bucket", "Camera")
        put("deletedAt", 1_700_000_200_000L)
        put("expiresAt", expiresAt)
        put("confirmed", true)
        if (mediaKind != null) put("mediaKind", mediaKind)
        if (durationMs != null) put("durationMs", durationMs)
    }

    @Test
    fun indexRoundTripPreservesVideoMetadataAndDefaultsLegacyEntries() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val indexFile = File(context.filesDir, "trash_index.json")
        val videoFile = File(context.filesDir, "trash-video.bin").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val legacyFile = File(context.filesDir, "trash-legacy.bin").apply { writeBytes(byteArrayOf(4)) }
        val future = System.currentTimeMillis() + 24L * 60L * 60L * 1000L
        val array = JSONArray()
            .put(indexEntry("video", "clip.mp4", videoFile.absolutePath, future, mediaKind = "VIDEO", durationMs = 12_345L))
            .put(indexEntry("legacy", "old.jpg", legacyFile.absolutePath, future))
        indexFile.writeText(array.toString())

        val repository = TrashRepository(context)
        repository.initialize()
        val entries = repository.entries.value.associateBy { it.id }

        assertEquals(2, entries.size)
        assertEquals("VIDEO", entries.getValue("video").mediaKind)
        assertEquals(12_345L, entries.getValue("video").durationMs)
        assertEquals("IMAGE", entries.getValue("legacy").mediaKind)
        assertEquals(0L, entries.getValue("legacy").durationMs)

        val persisted = JSONArray(indexFile.readText())
        val persistedById = (0 until persisted.length()).associate { i ->
            val obj = persisted.getJSONObject(i)
            obj.getString("id") to obj
        }
        assertEquals("VIDEO", persistedById.getValue("video").getString("mediaKind"))
        assertEquals(12_345L, persistedById.getValue("video").getLong("durationMs"))
        assertEquals("IMAGE", persistedById.getValue("legacy").getString("mediaKind"))
        assertTrue(persistedById.getValue("legacy").has("durationMs"))
        assertFalse(File(context.filesDir, "trash_index.json.tmp").exists())

        val reloaded = TrashRepository(context)
        reloaded.initialize()
        assertEquals(entries, reloaded.entries.value.associateBy { it.id })
    }
}
