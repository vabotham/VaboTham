package com.vabotham.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FocusStatsHeatmapTest {
    @Test
    fun focusStatsHeatmapFieldsDeserializeAndOldPayloadsDefault() {
        val withHeatmap = VaboThamJson.decodeFromString(
            FocusStats.serializer(),
            """{"heatmap_year":2025,"active_days":12,"current_streak_days":3,"max_streak_days":7,"total_sessions":19,"available_years":[2025,2024],"heatmap_days":[{"date":"2025-02-03","total_seconds":1800,"session_count":3}]}""",
        )
        assertEquals(2025, withHeatmap.heatmapYear)
        assertEquals(12, withHeatmap.activeDays)
        assertEquals(3, withHeatmap.currentStreakDays)
        assertEquals(7, withHeatmap.maxStreakDays)
        assertEquals(19, withHeatmap.totalSessions)
        assertEquals(listOf(2025, 2024), withHeatmap.availableYears)
        assertEquals(3, withHeatmap.heatmapDays.single().sessionCount)

        val legacy = VaboThamJson.decodeFromString(
            FocusStats.serializer(),
            """{"heatmap_days":[{"date":"2025-02-03","total_seconds":900}]}""",
        )
        assertNull(legacy.heatmapYear)
        assertEquals(0, legacy.activeDays)
        assertEquals(0, legacy.totalSessions)
        assertEquals(emptyList(), legacy.availableYears)
        assertEquals(0, legacy.heatmapDays.single().sessionCount)
    }
}
