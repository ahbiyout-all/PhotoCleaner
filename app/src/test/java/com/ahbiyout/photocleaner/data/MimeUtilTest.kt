package com.ahbiyout.photocleaner.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MimeUtilTest {

    @Test
    fun keeps_common_image_types() {
        assertEquals("image/jpeg", guessMimeType("IMG_0001.JPG"))
        assertEquals("image/png", guessMimeType("shot.png"))
        assertEquals("image/webp", guessMimeType("anim.webp"))
        assertEquals("image/heic", guessMimeType("IMG_0002.HEIC"))
        assertEquals("image/heic", guessMimeType("IMG_0003.heif"))
        assertEquals("image/gif", guessMimeType("loop.gif"))
    }

    @Test
    fun detects_video_types_instead_of_defaulting_to_jpeg() {
        assertEquals("video/mp4", guessMimeType("VID_20260101.mp4"))
        assertEquals("video/mp4", guessMimeType("clip.m4v"))
        assertEquals("video/quicktime", guessMimeType("IMG_1234.MOV"))
        assertEquals("video/x-matroska", guessMimeType("movie.mkv"))
        assertEquals("video/webm", guessMimeType("screen.webm"))
        assertEquals("video/3gpp", guessMimeType("old.3gp"))
        assertEquals("video/3gpp2", guessMimeType("old.3g2"))
        assertEquals("video/x-msvideo", guessMimeType("old.avi"))
        assertEquals("video/mp2t", guessMimeType("record.ts"))
        assertEquals("video/x-ms-wmv", guessMimeType("win.wmv"))
    }

    @Test
    fun unknown_extension_keeps_legacy_image_default() {
        assertEquals("image/jpeg", guessMimeType("file.unknown"))
        assertEquals("image/jpeg", guessMimeType("no_extension"))
    }

    @Test
    fun extension_match_is_case_insensitive() {
        assertEquals("video/mp4", guessMimeType("UPPER.MP4"))
        assertEquals("image/png", guessMimeType("Upper.PnG"))
    }
}
