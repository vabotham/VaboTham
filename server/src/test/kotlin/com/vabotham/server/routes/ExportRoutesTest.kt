package com.vabotham.server.routes

import com.vabotham.core.Limits
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExportRoutesTest {
    @Test
    fun quoteJsonEscapesControlAndQuoteCharacters() {
        val expected = buildString {
            append('"')
            append("a")
            append('\\')
            append('"')
            append("b")
            append('\\')
            append('\\')
            append("c")
            append('\\')
            append("n")
            append('\\')
            append("u0001")
            append('"')
        }
        assertEquals(expected, quoteJson("a\"b\\c\n\u0001"))
    }

    @Test
    fun estimateExportBytesAllowsNormalTextUnderCap() {
        val stats = ExportSizeStats(
            boards = 1,
            lists = 1,
            tags = 0,
            tasks = 1,
            checklistItems = 0,
            reminders = 0,
            tagLinks = 0,
            focusSessions = 0,
            escapedTextBytes = 14_000_000,
        )
        assertTrue(estimateExportBytes(stats) < Limits.MAX_EXPORT_BYTES)
    }

    @Test
    fun estimateExportBytesRejectsExtremeEscapedTextBeforeStreaming() {
        val stats = ExportSizeStats(
            boards = 25,
            lists = 750,
            tags = 5_000,
            tasks = 13_125,
            checklistItems = 100_000,
            reminders = 100_000,
            tagLinks = 100_000,
            focusSessions = 10_000,
            escapedTextBytes = 300_000_000,
        )
        assertTrue(estimateExportBytes(stats) > Limits.MAX_EXPORT_BYTES)
    }
}
