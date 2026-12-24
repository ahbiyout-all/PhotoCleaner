package com.ahbiyout.photocleaner.data

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat

internal data class EncoderChoice(val mime: String, val colorFormat: Int)

/**
 * 기기마다 지원하는 인코더/컬러 포맷이 달라서(AVC/HEVC/MPEG-4, Planar/SemiPlanar),
 * 사용 가능한 조합을 순서대로 탐색합니다.
 */
internal fun chooseEncoder(): EncoderChoice {
    val candidates = listOf(
        MediaFormat.MIMETYPE_VIDEO_AVC,
        MediaFormat.MIMETYPE_VIDEO_HEVC,
        MediaFormat.MIMETYPE_VIDEO_MPEG4
    )
    for (mime in candidates) {
        try {
            val codec = MediaCodec.createEncoderByType(mime)
            try {
                val caps = codec.codecInfo.getCapabilitiesForType(mime)
                val color = when {
                    caps.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) ->
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
                    caps.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) ->
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                    else -> -1
                }
                if (color != -1) return EncoderChoice(mime, color)
            } finally {
                codec.release()
            }
        } catch (e: Exception) {
            android.util.Log.w("Mp4Creator", "encoder unavailable: $mime", e)
        }
    }
    return EncoderChoice(
        MediaFormat.MIMETYPE_VIDEO_AVC,
        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
    )
}
