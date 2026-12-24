package com.ahbiyout.photocleaner.data

/**
 * 앱 내부에만 보관하는 최근 오류 기록 한 건.
 * 파일 경로/URI 같은 개인정보로 이어질 수 있는 값은 저장 전에 마스킹합니다.
 */
data class IssueRecord(
    val time: Long,
    val scope: String,
    val detail: String
)

/**
 * 오류 기록을 DataStore 문자열 세트에 저장하기 위한 코덱과 마스킹 유틸.
 * Android 클래스에 의존하지 않아 JVM 단위 테스트로 검증합니다.
 */
object IssueCodec {
    private const val MAX_DETAIL = 240
    private val CONTENT_URI = Regex("""(?:content|file)://[^\s,;)]+""")
    private val ABSOLUTE_PATH = Regex("""(^|[\s(])/[^\s,;:)]+""")
    private val WHITESPACE = Regex("""\s+""")

    fun encode(record: IssueRecord): String = CacheCodec.encode(
        record.time.toString(),
        record.scope.take(40),
        record.detail.take(MAX_DETAIL)
    )

    fun decode(raw: String): IssueRecord? {
        val parts = CacheCodec.decode(raw)
        if (parts.size < 3) return null
        val time = parts[0].toLongOrNull() ?: return null
        if (parts[1].isBlank()) return null
        return IssueRecord(time = time, scope = parts[1], detail = parts[2])
    }

    /** 예외 메시지에서 URI·절대 경로를 지우고 한 줄로 정리합니다. */
    fun sanitize(error: Throwable): String {
        val name = error.javaClass.simpleName?.takeIf { it.isNotBlank() } ?: "오류"
        val masked = error.message.orEmpty()
            .replace(CONTENT_URI, "<주소>")
            .replace(ABSOLUTE_PATH) { match -> match.groupValues[1] + "<경로>" }
        val cleaned = masked.replace(WHITESPACE, " ").trim()
        return (if (cleaned.isEmpty()) name else "$name: $cleaned").take(MAX_DETAIL)
    }

    /** 새 기록을 최신순으로 합치고 최대 개수만 남겨 저장용 세트로 돌려줍니다. */
    fun append(existing: Collection<String>, record: IssueRecord, maxEntries: Int): Set<String> {
        val records = existing.mapNotNull(::decode).toMutableList()
        records += record
        val limit = maxEntries.coerceAtLeast(1)
        return records
            .sortedByDescending { it.time }
            .take(limit)
            .map(::encode)
            .toSet()
    }
}
