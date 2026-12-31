package com.vabotham.shared

import com.vabotham.core.FocusDayStat
import com.vabotham.core.FocusHeatmapDay
import com.vabotham.core.FocusSessionSegment
import com.vabotham.shared.ui.components.buildDayStackedRects
import com.vabotham.shared.ui.components.buildFocusHeatmapMonths
import com.vabotham.shared.ui.components.currentHeatmapMonthIndex
import com.vabotham.shared.ui.components.focusChartCardKey
import com.vabotham.shared.ui.components.pickXAxisIndices
import com.vabotham.shared.ui.components.truncateTaskTitle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FocusChartHelpersTest {
    @Test
    fun buildDayStackedRectsHandlesEmptyZeroAndSingleSegment() {
        val emptyDay = FocusDayStat(date = "2026-12-26", totalSeconds = 0, segments = emptyList())
        assertTrue(buildDayStackedRects(emptyDay, 0, 20f, 10f, 200f, 8f, 3600, 2f).isEmpty())

        val zeroMax = FocusDayStat(
            date = "2026-12-26",
            totalSeconds = 600,
            segments = listOf(FocusSessionSegment(cardId = "c1", cardTitle = "A", focusedSeconds = 600)),
        )
        assertTrue(buildDayStackedRects(zeroMax, 0, 20f, 10f, 200f, 8f, 0, 2f).isEmpty())

        val single = buildDayStackedRects(zeroMax, 1, 40f, 20f, 208f, 8f, 1200, 4f)
        assertEquals(1, single.size)
        val rect = single[0]
        assertEquals(50f, rect.left, 0.01f)
        assertEquals(20f, rect.width, 0.01f)
        assertEquals(100f, rect.height, 0.01f)
        assertEquals(108f, rect.top, 0.01f)
    }

    @Test
    fun buildDayStackedRectsSeparatesSegmentsAndRespectsTopBounds() {
        val day = FocusDayStat(
            date = "2026-12-26",
            totalSeconds = 3600,
            segments = listOf(
                FocusSessionSegment(cardId = "c1", cardTitle = "Small", focusedSeconds = 60),
                FocusSessionSegment(cardId = "c2", cardTitle = "Large", focusedSeconds = 2400),
                FocusSessionSegment(cardId = "c3", cardTitle = "Medium", focusedSeconds = 1140),
            ),
        )
        val rects = buildDayStackedRects(day, 0, 30f, 18f, 208f, 8f, 3600, 3f)
        assertEquals(3, rects.size)
        // Sorted descending from bottom up: Large -> Medium -> Small.
        assertEquals("c2", rects[0].segment.cardId)
        assertEquals("c3", rects[1].segment.cardId)
        assertEquals("c1", rects[2].segment.cardId)
        // Segments do not overlap vertically and stay within [topPad, canvasHeight].
        assertTrue(rects[0].top >= rects[1].top + rects[1].height)
        assertTrue(rects[1].top >= rects[2].top + rects[2].height)
        assertTrue(rects[2].top >= 7.99f)
        assertEquals(208f, rects[0].top + rects[0].height, 0.05f)
    }

    @Test
    fun focusChartCardKeyPreservesIdsAndSeparatesPurgedCards() {
        assertEquals("c1", focusChartCardKey("c1", "b1", "Task"))
        val purgedA = focusChartCardKey("", "b1", "Alpha")
        val purgedB = focusChartCardKey("", "b1", "Beta")
        val purgedOtherBoard = focusChartCardKey("", "b2", "Alpha")
        assertTrue(purgedA != purgedB)
        assertTrue(purgedA != purgedOtherBoard)
    }

    @Test
    fun pickXAxisIndicesCoversRangesMonotonically() {
        assertTrue(pickXAxisIndices(0, 6).isEmpty())
        assertEquals(listOf(0), pickXAxisIndices(1, 6))
        assertEquals((0 until 7).toList(), pickXAxisIndices(7, 10))

        for (dayCount in listOf(14, 30)) {
            for (maxLabels in listOf(6, 10)) {
                val indices = pickXAxisIndices(dayCount, maxLabels)
                assertTrue(indices.isNotEmpty())
                assertEquals(0, indices.first())
                assertEquals(dayCount - 1, indices.last())
                assertTrue(indices.zipWithNext().all { (a, b) -> a < b })
                assertTrue(indices.size <= maxLabels)
            }
        }
    }

    @Test
    fun heatmapMonthsGroupConsecutiveDaysInOrder() {
        val days = listOf(
            FocusHeatmapDay("2025-12-30", 600, 1),
            FocusHeatmapDay("2025-12-31", 0, 0),
            FocusHeatmapDay("2026-01-01", 1200, 2),
            FocusHeatmapDay("2026-01-02", 300, 1),
            FocusHeatmapDay("2026-02-01", 0, 0),
        )
        val months = buildFocusHeatmapMonths(days)
        assertEquals(listOf(2025 to 12, 2026 to 1, 2026 to 2), months.map { it.year to it.month })
        assertEquals(listOf("2025-12-30", "2025-12-31"), months[0].days.map { it.date })
        assertEquals(listOf("2026-01-01", "2026-01-02"), months[1].days.map { it.date })
        assertEquals(listOf("2026-02-01"), months[2].days.map { it.date })
        assertEquals(listOf(2, 1), months[1].days.map { it.sessionCount })
        assertEquals(1, currentHeatmapMonthIndex(months, 2026, 1))
        assertEquals(0, currentHeatmapMonthIndex(months, 2025, 2))
    }

    @Test
    fun heatmapAutoScrollFindsCurrentMonthInRollingSpan() {
        val days = listOf(
            FocusHeatmapDay("2025-04-01", 0, 0),
            FocusHeatmapDay("2025-05-01", 0, 0),
            FocusHeatmapDay("2026-02-01", 0, 0),
            FocusHeatmapDay("2026-03-01", 0, 0),
        )
        val months = buildFocusHeatmapMonths(days)
        assertEquals(3, currentHeatmapMonthIndex(months, 2026, 3))
    }

    @Test
    fun truncateTaskTitleAddsEllipsisWhenExceedingMaxChars() {
        assertEquals("Short task", truncateTaskTitle("Short task", maxChars = 20))
        val exact = "a".repeat(20)
        assertEquals(exact, truncateTaskTitle(exact, maxChars = 20))
        val long = "a".repeat(30)
        assertEquals("${"a".repeat(19)}…", truncateTaskTitle(long, maxChars = 20))
    }
}
