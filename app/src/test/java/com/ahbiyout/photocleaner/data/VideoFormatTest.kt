package com.ahbiyout.photocleaner.data

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoFormatTest {

    @Test
    fun detects_common_android_camera_mp4() {
        assertEquals(VideoFormatFilter.MP4, detectVideoFormat("video/mp4", "VID_20260401_120000.mp4"))
        assertEquals(VideoFormatFilter.MP4, detectVideoFormat("video/mp4", "clip.m4v"))
    }

    @Test
    fun detects_hevc_mp4_container() {
        // Samsung/Pixel HEVC 고효율 녹화도 MP4 컨테이너
        assertEquals(VideoFormatFilter.MP4, detectVideoFormat("video/hevc", "VID_001.mp4"))
        assertEquals(VideoFormatFilter.MP4, detectVideoFormat("", "movie.mp4"))
    }

    @Test
    fun detects_legacy_3gp() {
        assertEquals(VideoFormatFilter.THREE_GP, detectVideoFormat("video/3gpp", "video.3gp"))
        assertEquals(VideoFormatFilter.THREE_GP, detectVideoFormat("video/3gpp2", "video.3g2"))
    }

    @Test
    fun detects_iphone_mov() {
        assertEquals(VideoFormatFilter.MOV, detectVideoFormat("video/quicktime", "IMG_1234.MOV"))
        assertEquals(VideoFormatFilter.MOV, detectVideoFormat("", "clip.qt"))
    }

    @Test
    fun detects_other_common_formats() {
        assertEquals(VideoFormatFilter.MKV, detectVideoFormat("video/x-matroska", "movie.mkv"))
        assertEquals(VideoFormatFilter.WEBM, detectVideoFormat("video/webm", "screen.webm"))
        assertEquals(VideoFormatFilter.AVI, detectVideoFormat("video/x-msvideo", "old.avi"))
        assertEquals(VideoFormatFilter.TS, detectVideoFormat("video/mp2t", "record.ts"))
        assertEquals(VideoFormatFilter.TS, detectVideoFormat("", "cam.m2ts"))
        assertEquals(VideoFormatFilter.WMV, detectVideoFormat("video/x-ms-wmv", "win.wmv"))
    }

    @Test
    fun falls_back_to_extension_when_mime_missing() {
        assertEquals(VideoFormatFilter.MP4, detectVideoFormat("", "no_mime.mp4"))
        assertEquals(VideoFormatFilter.THREE_GP, detectVideoFormat("", "old.3gp"))
        assertEquals(VideoFormatFilter.OTHER, detectVideoFormat("", "unknown.bin"))
    }

    @Test
    fun unknown_video_mime_is_other_not_crash() {
        assertEquals(VideoFormatFilter.OTHER, detectVideoFormat("video/x-unknown", "clip.xyz"))
    }

    @Test
    fun sort_key_orders_videos_by_format_and_photos_last() {
        val mp4 = videoFormatSortKey(MediaKind.VIDEO, "video/mp4", "a.mp4")
        val mov = videoFormatSortKey(MediaKind.VIDEO, "video/quicktime", "b.mov")
        val photo = videoFormatSortKey(MediaKind.IMAGE, "image/jpeg", "c.jpg")

        assertEquals(VideoFormatFilter.MP4.ordinal, mp4)
        assertEquals(VideoFormatFilter.MOV.ordinal, mov)
        assertEquals(VideoFormatFilter.values().size, photo)
        // 형식 enum 순서(MP4가 MOV보다 앞)와 사진이 마지막인지 확인
        assert(mp4 < mov)
        assert(mov < photo)
    }

    @Test
    fun sort_key_is_deterministic_for_same_format() {
        assertEquals(
            videoFormatSortKey(MediaKind.VIDEO, "video/mp4", "x.mp4"),
            videoFormatSortKey(MediaKind.VIDEO, "", "y.mp4")
        )
    }
}
