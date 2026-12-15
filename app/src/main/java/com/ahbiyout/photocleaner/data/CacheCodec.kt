package com.ahbiyout.photocleaner.data

/**
 * DataStore에 해시 캐시/삭제 기록을 저장할 때 쓰는 문자열 코덱입니다.
 *
 * - 각 항목은 [SEP]로 구분하고, 백슬래시는 두 번, 구분자는 백슬래시+s로 이스케이프합니다.
 * - 디코더는 필드 개수를 확인하므로 예전 버전에서 저장한 짧은 항목(예: dHash2/3,
 *   blurScore, partialHash가 없던 시절)도 기본값으로 안전하게 읽습니다.
 * - Android 클래스에 의존하지 않아 JVM 단위 테스트로 호환성을 검증할 수 있습니다.
 */
object CacheCodec {
    const val SEP = '\u001f'

    fun encode(vararg parts: String?): String = parts.joinToString(SEP.toString()) { value ->
        (value ?: "")
            .replace("\\", "\\\\")
            .replace(SEP.toString(), "\\s")
    }

    fun decode(raw: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var escaped = false
        for (ch in raw) {
            when {
                escaped -> {
                    current.append(if (ch == 's') SEP else ch)
                    escaped = false
                }
                ch == '\\' -> escaped = true
                ch == SEP -> {
                    result += current.toString()
                    current.clear()
                }
                else -> current.append(ch)
            }
        }
        result += current.toString()
        return result
    }

    fun encodeCache(id: String, entry: CacheEntry): String = encode(
        id,
        entry.size.toString(),
        entry.dateModified.toString(),
        entry.sha256,
        entry.dHash.toString(),
        entry.exif.camera,
        entry.exif.dateTime,
        entry.exif.latitude?.toString(),
        entry.exif.longitude?.toString(),
        entry.exif.iso,
        entry.exif.aperture,
        entry.exif.exposure,
        entry.partialHash,
        entry.blurScore.toString(),
        entry.dHash2.toString(),
        entry.dHash3.toString(),
        entry.dHash4.toString(),
        entry.dHash5.toString()
    )

    fun decodeCache(raw: String): Pair<String, CacheEntry>? {
        val p = decode(raw)
        if (p.size < 12) return null
        return try {
            val exif = ExifInfo(
                camera = p[5].ifBlank { null },
                dateTime = p[6].ifBlank { null },
                latitude = p[7].ifBlank { null }?.toDoubleOrNull(),
                longitude = p[8].ifBlank { null }?.toDoubleOrNull(),
                iso = p[9].ifBlank { null },
                aperture = p[10].ifBlank { null },
                exposure = p[11].ifBlank { null }
            )
            val key = if (p[0].contains(":")) p[0] else "IMAGE:${p[0]}"
            key to CacheEntry(
                size = p[1].toLong(),
                dateModified = p[2].toLong(),
                sha256 = p[3],
                dHash = p[4].toLong(),
                exif = exif,
                partialHash = if (p.size >= 13) p[12] else "",
                blurScore = if (p.size >= 14) p[13].toDoubleOrNull() ?: -1.0 else -1.0,
                dHash2 = if (p.size >= 15) p[14].toLongOrNull() ?: 0L else 0L,
                dHash3 = if (p.size >= 16) p[15].toLongOrNull() ?: 0L else 0L,
                dHash4 = if (p.size >= 17) p[16].toLongOrNull() ?: 0L else 0L,
                dHash5 = if (p.size >= 18) p[17].toLongOrNull() ?: 0L else 0L
            )
        } catch (e: NumberFormatException) {
            null
        }
    }

    fun encodeLog(record: DeleteRecord): String = encode(
        record.time.toString(),
        record.name,
        record.size.toString(),
        record.success.toString()
    )

    fun decodeLog(raw: String): DeleteRecord? {
        val p = decode(raw)
        if (p.size < 4) return null
        return try {
            DeleteRecord(
                time = p[0].toLong(),
                name = p[1],
                size = p[2].toLong(),
                success = p[3].toBoolean()
            )
        } catch (e: NumberFormatException) {
            null
        }
    }
}
