package com.ahbiyout.photocleaner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetadataFormatTest {

    @Test
    fun acceptsDisplayAndExifDateTimeFormats() {
        assertEquals("2026:12:25 14:30:00", MetadataDate.toExif("2026-12-25 14:30:00"))
        assertEquals("2026:12:25 14:30:00", MetadataDate.toExif("2026:12:25 14:30:00"))
        assertEquals("2026-12-25 14:30:00", MetadataDate.fromExif("2026:12:25 14:30:00"))
        assertEquals("2026-12-25 14:30:00", MetadataDate.fromExif("2026-12-25 14:30:00"))
        assertTrue(MetadataDate.isValidInput(""))
        assertTrue(MetadataDate.isValidInput("   "))
        assertTrue(MetadataDate.isValidInput("2026-02-28 23:59:59"))
    }

    @Test
    fun rejectsInvalidDateTimes() {
        assertFalse(MetadataDate.isValidInput("2026-02-30 10:00:00"))
        assertFalse(MetadataDate.isValidInput("2026-12-25"))
        assertFalse(MetadataDate.isValidInput("25/12/2026 10:00:00"))
        assertFalse(MetadataDate.isValidInput("not a date"))
        assertNull(MetadataDate.toExif("2026-13-01 00:00:00"))
        assertNull(MetadataDate.toEpochSeconds("2026-12-25 99:00:00"))
    }

    @Test
    fun mp4EpochSecondsRoundTripsLocalDateTime() {
        val original = "2026-12-25 14:30:00"
        val seconds = MetadataDate.toEpochSeconds(original)
        assertNotNull(seconds)
        val epoch = seconds!!
        assertTrue(epoch > 2_082_844_800L)
        assertEquals(original, MetadataDate.fromEpochSeconds(epoch))
        assertEquals(0L, MetadataDate.toEpochSeconds(""))
        assertEquals("", MetadataDate.fromEpochSeconds(0L))
    }

    @Test
    fun detectsSupportedPhotoContainersAndRejectsOthers() {
        assertEquals(PhotoContainerFormat.JPEG, detectPhotoContainer("IMG_001.JPG", ""))
        assertEquals(PhotoContainerFormat.JPEG, detectPhotoContainer("photo", "image/jpeg"))
        assertEquals(PhotoContainerFormat.PNG, detectPhotoContainer("shot.png", "image/png"))
        assertEquals(PhotoContainerFormat.WEBP, detectPhotoContainer("sticker.webp", "image/webp"))
        assertNull(detectPhotoContainer("animation.gif", "image/gif"))
        assertNull(detectPhotoContainer("IMG_001.HEIC", "image/heic"))
    }

    @Test
    fun supportsOnlyMp4MovM4vForVideoMetadata() {
        assertTrue(Mp4MetadataEditor.isSupported("clip.mp4", "video/mp4"))
        assertTrue(Mp4MetadataEditor.isSupported("clip.MOV", "video/quicktime"))
        assertTrue(Mp4MetadataEditor.isSupported("clip.m4v", ""))
        assertTrue(Mp4MetadataEditor.isSupported("clip", "video/quicktime"))
        assertFalse(Mp4MetadataEditor.isSupported("clip.mkv", "video/x-matroska"))
        assertFalse(Mp4MetadataEditor.isSupported("clip.webm", "video/webm"))
    }
}
