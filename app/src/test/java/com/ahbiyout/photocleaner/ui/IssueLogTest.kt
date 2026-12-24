package com.ahbiyout.photocleaner.ui

import com.ahbiyout.photocleaner.data.IssueRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IssueLogTest {

    @Test
    fun reportForEmptyLogIncludesSummaryAndEmptyPlaceholder() {
        val report = formatIssueReport(
            records = emptyList(),
            title = "오류 기록",
            summary = "저장된 오류 0건",
            empty = "저장된 오류가 없습니다."
        )
        val lines = report.trimEnd('\n').split('\n')
        assertEquals(listOf("오류 기록", "저장된 오류 0건", "", "저장된 오류가 없습니다."), lines)
        assertFalse(report.contains("- "))
    }

    @Test
    fun reportListsRecordsInOrderWithTheirDetails() {
        val first = IssueRecord(time = 1_725_000_000_000L, scope = "스캔", detail = "IOException: 실패")
        val second = IssueRecord(time = 1_725_000_100_000L, scope = "휴지통", detail = "IllegalStateException: <경로>")
        val report = formatIssueReport(listOf(first, second), title = "T", summary = "S2", empty = "E")
        val lines = report.trimEnd('\n').split('\n')
        assertEquals(5, lines.size)
        assertTrue(lines[3].startsWith("- "))
        assertTrue(lines[3].contains("[스캔] IOException: 실패"))
        assertTrue(lines[4].contains("[휴지통] IllegalStateException: <경로>"))
    }

    @Test
    fun issueTimeFormatUsesSortablePattern() {
        val formatted = formatIssueTime(0L)
        assertTrue(Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""").matches(formatted))
    }
}
