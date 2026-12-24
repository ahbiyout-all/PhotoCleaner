package com.ahbiyout.photocleaner.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class WorkspaceExporterTest {

    @Test
    fun uniqueDisplayName_addsSuffixOnDuplicates() {
        val used = mutableSetOf<String>()
        assertEquals("IMG_1.jpg", uniqueDisplayName("IMG_1.jpg", used))
        assertEquals("IMG_1_1.jpg", uniqueDisplayName("IMG_1.jpg", used))
        assertEquals("IMG_1_2.jpg", uniqueDisplayName("IMG_1.jpg", used))
        assertEquals(setOf("IMG_1.jpg", "IMG_1_1.jpg", "IMG_1_2.jpg"), used)
    }

    @Test
    fun uniqueDisplayName_skipsAlreadyUsedSuffixes() {
        val used = mutableSetOf("a.jpg", "a_1.jpg")
        assertEquals("a_2.jpg", uniqueDisplayName("a.jpg", used))
    }

    @Test
    fun uniqueDisplayName_handlesNamesWithoutExtensionAndMultiDotNames() {
        val used = mutableSetOf<String>()
        assertEquals("clip", uniqueDisplayName("clip", used))
        assertEquals("clip_1", uniqueDisplayName("clip", used))
        assertEquals("my.trip.jpg", uniqueDisplayName("my.trip.jpg", used))
        assertEquals("my.trip_1.jpg", uniqueDisplayName("my.trip.jpg", used))
    }

    @Test
    fun copyCancellable_copiesLargeStreamAcrossChunks() = runBlocking {
        val source = ByteArray(20_001) { (it % 251).toByte() }
        val output = ByteArrayOutputStream()
        copyCancellable(ByteArrayInputStream(source), output)
        assertArrayEquals(source, output.toByteArray())
    }

    @Test
    fun copyCancellable_handlesEmptyStream() = runBlocking {
        val output = ByteArrayOutputStream()
        copyCancellable(ByteArrayInputStream(ByteArray(0)), output)
        assertEquals(0, output.size())
    }
}
