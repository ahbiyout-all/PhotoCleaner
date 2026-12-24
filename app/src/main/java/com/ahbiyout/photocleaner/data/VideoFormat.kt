package com.ahbiyout.photocleaner.data

import androidx.annotation.StringRes
import com.ahbiyout.photocleaner.R

enum class VideoFormatFilter(@StringRes val labelRes: Int) {
    ALL(R.string.video_format_all),
    MP4(R.string.video_format_mp4),
    THREE_GP(R.string.video_format_3gp),
    MKV(R.string.video_format_mkv),
    MOV(R.string.video_format_mov),
    WEBM(R.string.video_format_webm),
    AVI(R.string.video_format_avi),
    TS(R.string.video_format_ts),
    WMV(R.string.video_format_wmv),
    OTHER(R.string.video_format_other)
}

/** MIME 타입을 우선하고, 없으면 확장자로 동영상 컨테이너 형식을 판별합니다. (순수 함수: 테스트 가능) */
fun detectVideoFormat(mimeType: String, fileName: String): VideoFormatFilter {
    val mime = mimeType.lowercase()
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return when {
        mime.contains("3gpp") || mime.contains("3gpp2") || ext == "3gp" || ext == "3g2" -> VideoFormatFilter.THREE_GP
        mime.contains("matroska") || ext == "mkv" -> VideoFormatFilter.MKV
        mime.contains("quicktime") || ext == "mov" || ext == "qt" -> VideoFormatFilter.MOV
        mime.contains("webm") || ext == "webm" -> VideoFormatFilter.WEBM
        mime.contains("x-msvideo") || mime == "video/avi" || ext == "avi" -> VideoFormatFilter.AVI
        mime.contains("mp2t") || ext == "ts" || ext == "mts" || ext == "m2ts" -> VideoFormatFilter.TS
        mime.contains("x-ms-wmv") || mime.contains("x-ms-asf") || ext == "wmv" || ext == "asf" -> VideoFormatFilter.WMV
        mime.contains("mp4") || mime.contains("m4v") || ext == "mp4" || ext == "m4v" -> VideoFormatFilter.MP4
        mime.startsWith("video/") || ext in setOf("mpg", "mpeg", "flv", "f4v", "ogv") -> VideoFormatFilter.OTHER
        else -> VideoFormatFilter.OTHER
    }
}

/** Photo의 MIME 타입/파일명으로 동영상 컨테이너 형식을 판별합니다. */
fun videoFormatOf(photo: Photo): VideoFormatFilter = detectVideoFormat(photo.mimeType, photo.name)

/**
 * 형식 정렬용 키: 동영상은 형식 enum 순서, 사진은 맨 뒤로 보냅니다.
 * (정렬 로직을 순수 함수로 분리해 단위 테스트할 수 있게 합니다.)
 */
fun videoFormatSortKey(mediaKind: MediaKind, mimeType: String, fileName: String): Int =
    if (mediaKind == MediaKind.VIDEO) detectVideoFormat(mimeType, fileName).ordinal
    else VideoFormatFilter.values().size

fun videoFormatSortKey(photo: Photo): Int =
    videoFormatSortKey(photo.mediaKind, photo.mimeType, photo.name)
