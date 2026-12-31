package com.vabotham.shared.ui.components

import com.vabotham.core.LocalDateParts
import com.vabotham.core.ReminderRepeat
import com.vabotham.core.UtcTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReminderRepeatAnchorTest {
    @Test
    fun onceClearsAnchorAndKeepsPickedDate() {
        val picked = LocalDateParts(2026, 12, 31)
        val (effectiveDate, anchorDay) = resolveReminderSchedule(
            pickedDate = picked,
            hour24 = 9,
            minute = 0,
            rule = ReminderRepeat.None,
            nowEpochSeconds = 2_000_000_000L,
        )
        assertEquals(picked, effectiveDate)
        assertNull(anchorDay)
    }

    @Test
    fun monthlyAndYearlyPreserveOriginalAnchorDayAcrossClampedMonthsAndLeapYears() {
        val jan31 = LocalDateParts(2027, 1, 31)
        val afterJan31NineAm = (UtcTime.parseUtcEpochSecs(UtcTime.localDateTimeToUtcIso(jan31, 10, 0)) ?: 0L)
        val (monthlyDate, monthlyAnchor) = resolveReminderSchedule(
            pickedDate = jan31,
            hour24 = 9,
            minute = 0,
            rule = ReminderRepeat.Monthly,
            nowEpochSeconds = afterJan31NineAm,
        )
        assertEquals(LocalDateParts(2027, 2, 28), monthlyDate)
        assertEquals(31, monthlyAnchor)

        val feb29 = LocalDateParts(2028, 2, 29)
        val afterFeb29NineAm = (UtcTime.parseUtcEpochSecs(UtcTime.localDateTimeToUtcIso(feb29, 10, 0)) ?: 0L)
        val (yearlyDate, yearlyAnchor) = resolveReminderSchedule(
            pickedDate = feb29,
            hour24 = 9,
            minute = 0,
            rule = ReminderRepeat.Yearly,
            nowEpochSeconds = afterFeb29NineAm,
        )
        assertEquals(LocalDateParts(2029, 2, 28), yearlyDate)
        assertEquals(29, yearlyAnchor)
    }

    @Test
    fun dailyAndWeeklyOmitAnchorDayAndAdvancePastStart() {
        val dec29 = LocalDateParts(2026, 12, 29)
        val afterDec29NineAm = (UtcTime.parseUtcEpochSecs(UtcTime.localDateTimeToUtcIso(dec29, 10, 0)) ?: 0L)
        val (dailyDate, dailyAnchor) = resolveReminderSchedule(
            pickedDate = dec29,
            hour24 = 9,
            minute = 0,
            rule = ReminderRepeat.Daily,
            nowEpochSeconds = afterDec29NineAm,
        )
        assertEquals(LocalDateParts(2026, 12, 30), dailyDate)
        assertNull(dailyAnchor)

        val (weeklyDate, weeklyAnchor) = resolveReminderSchedule(
            pickedDate = dec29,
            hour24 = 9,
            minute = 0,
            rule = ReminderRepeat.Weekly,
            nowEpochSeconds = afterDec29NineAm,
        )
        assertEquals(LocalDateParts(2027, 1, 5), weeklyDate)
        assertNull(weeklyAnchor)
    }

    @Test
    fun convertsTwelveHourDropdownAndAmPmTo24HourClock() {
        assertEquals(0, to24Hour(12, isPm = false))
        assertEquals(9, to24Hour(9, isPm = false))
        assertEquals(12, to24Hour(12, isPm = true))
        assertEquals(21, to24Hour(9, isPm = true))
    }
}
