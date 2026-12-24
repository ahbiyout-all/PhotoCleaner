package com.ahbiyout.photocleaner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IssueRecordTest {

    @Test
    fun roundTripKeepsSpecialCharacters() {
        val record = IssueRecord(
            time = 1_725_000_000_000L,
            scope = "작업공간",
            detail = "IOException: 줄1\n줄2 \\ 경로\u001f구분자"
        )
        val decoded = IssueCodec.decode(IssueCodec.encode(record))
        assertEquals(record, decoded)
    }

    @Test
    fun malformedEntriesReturnNull() {
        assertNull(IssueCodec.decode(""))
        assertNull(IssueCodec.decode("not-a-time\u001f스캔\u001f내용"))
        assertNull(IssueCodec.decode("10\u001f\u001f내용"))
        assertNull(IssueCodec.decode("10\u001f스캔"))
    }

    @Test
    fun sanitizeMasksUrisAndPaths() {
        val detail = IssueCodec.sanitize(
            IllegalStateException("open failed: content://media/external/images/media/42 at /storage/emulated/0/DCIM/a.jpg")
        )
        assertEquals("IllegalStateException: open failed: <주소> at <경로>", detail)
        assertTrue(detail.contains("<주소>"))
        assertTrue(detail.contains("<경로>"))
    }

    @Test
    fun sanitizeHandlesMissingAndLongMessages() {
        assertEquals("RuntimeException", IssueCodec.sanitize(RuntimeException()))
        val long = IssueCodec.sanitize(RuntimeException("x".repeat(1_000)))
        assertTrue(long.length <= 240)
        assertTrue(long.startsWith("RuntimeException: "))
    }

    @Test
    fun sanitizeCollapsesWhitespace() {
        assertEquals("IOException: a b c", IssueCodec.sanitize(java.io.IOException("a\n\tb   c")))
    }

    @Test
    fun appendKeepsNewestAndCapsEntries() {
        var stored: Set<String> = emptySet()
        repeat(5) { index ->
            stored = IssueCodec.append(stored, IssueRecord(index.toLong(), "스캔", "오류 $index"), maxEntries = 3)
        }
        val decoded = stored.mapNotNull(IssueCodec::decode)
        assertEquals(3, decoded.size)
        assertEquals(listOf(4L, 3L, 2L), decoded.sortedByDescending { it.time }.map { it.time })
    }

    @Test
    fun appendCoercesNonPositiveLimitToOneEntry() {
        val stored = setOf(
            IssueCodec.encode(IssueRecord(1L, "스캔", "이전 오류")),
            IssueCodec.encode(IssueRecord(2L, "스캔", "더 이전 오류"))
        )
        val result = IssueCodec.append(stored, IssueRecord(3L, "GIF", "최신 오류"), maxEntries = 0)
        val decoded = result.mapNotNull(IssueCodec::decode)
        assertEquals(1, decoded.size)
        assertEquals(3L, decoded.single().time)
    }

    @Test
    fun appendSkipsCorruptExistingValues() {
        val stored = IssueCodec.append(
            setOf("broken", "1\u001f스캔\u001f기존"),
            IssueRecord(2L, "GIF", "새 오류"),
            maxEntries = 5
        )
        val decoded = stored.mapNotNull(IssueCodec::decode).sortedByDescending { it.time }
        assertEquals(listOf(2L, 1L), decoded.map { it.time })
    }
}
