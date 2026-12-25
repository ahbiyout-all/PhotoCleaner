package com.ahbiyout.photocleaner.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

/** 메타데이터 편집 화면에서 다루는 필드입니다. 동영상은 title을 사용합니다. */
data class MetadataFields(
    val dateTime: String = "",
    val title: String = "",
    val description: String = "",
    val cameraModel: String = ""
)

/**
 * 촬영일시 입력은 `yyyy-MM-dd HH:mm:ss`(표시/입력)와
 * EXIF의 `yyyy:MM:dd HH:mm:ss` 형식을 모두 허용합니다.
 * MP4의 생성 시각은 1904-01-01 UTC 기준 초 단위입니다.
 */
internal object MetadataDate {
    private const val MP4_EPOCH_OFFSET_SECONDS = 2_082_844_800L
    private val INPUT_FORMAT: DateTimeFormatter = DateTimeFormatter
        .ofPattern("uuuu-MM-dd HH:mm:ss", Locale.US)
        .withResolverStyle(ResolverStyle.STRICT)
    private val EXIF_FORMAT: DateTimeFormatter = DateTimeFormatter
        .ofPattern("uuuu:MM:dd HH:mm:ss", Locale.US)
        .withResolverStyle(ResolverStyle.STRICT)

    fun parseInput(input: String): LocalDateTime? {
        val value = input.trim()
        if (value.isEmpty()) return null
        return try {
            LocalDateTime.parse(value, INPUT_FORMAT)
        } catch (e: DateTimeParseException) {
            try {
                LocalDateTime.parse(value, EXIF_FORMAT)
            } catch (e2: DateTimeParseException) {
                null
            }
        }
    }

    fun isValidInput(input: String): Boolean = input.isBlank() || parseInput(input) != null

    fun fromExif(raw: String?): String {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return ""
        val parsed = try {
            LocalDateTime.parse(value, EXIF_FORMAT)
        } catch (e: DateTimeParseException) {
            parseInput(value) ?: return value
        }
        return parsed.format(INPUT_FORMAT)
    }

    fun toExif(input: String): String? = parseInput(input)?.format(EXIF_FORMAT)

    /** 비어 있으면 0(시각 정보 없음), 형식이 틀리면 null을 돌려줍니다. */
    fun toEpochSeconds(input: String): Long? {
        if (input.isBlank()) return 0L
        val parsed = parseInput(input) ?: return null
        return parsed.atZone(ZoneId.systemDefault()).toEpochSecond() + MP4_EPOCH_OFFSET_SECONDS
    }

    fun fromEpochSeconds(seconds: Long): String {
        if (seconds <= 0L) return ""
        val unixSeconds = seconds - MP4_EPOCH_OFFSET_SECONDS
        return try {
            Instant.ofEpochSecond(unixSeconds)
                .atZone(ZoneId.systemDefault())
                .toLocalDateTime()
                .format(INPUT_FORMAT)
        } catch (e: Exception) {
            ""
        }
    }
}
