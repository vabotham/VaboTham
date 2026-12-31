package com.vabotham.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UtcTimeParityTest {
    @Test
    fun strictFormatAndParse() {
        assertEquals("1970-01-01T00:00:00Z", UtcTime.formatUtcIso(0))
        assertEquals("2026-03-15T21:05:00Z", UtcTime.formatUtcIsoEpoch(UtcTime.parseUtcIsoEpochSecs("2026-03-15T21:05:00Z")))
        assertEquals("2024-02-29T00:00:00Z", UtcTime.formatUtcIso(UtcTime.parseUtcIsoEpochSecs("2024-02-29T00:00:00Z")))
        assertFailsWith<KntException> { UtcTime.parseUtcIsoEpochSecs("2026-02-29T00:00:00Z") }
        assertFailsWith<KntException> { UtcTime.parseUtcIsoEpochSecs("2026-01-01 00:00:00Z") }
        assertFailsWith<KntException> { UtcTime.parseUtcIsoEpochSecs("2026-01-01T00:00:00+07:00") }
    }

    @Test
    fun offsetNormalizationAndFractionalSeconds() {
        assertEquals("2026-12-25T10:00:00Z", UtcTime.formatUtcIso(UtcTime.parseIsoOffsetToUtcEpochSecs("2026-12-25T15:30:00+05:30")))
        assertEquals("2026-12-25T10:00:00Z", UtcTime.formatUtcIso(UtcTime.parseIsoOffsetToUtcEpochSecs("2026-12-25T05:00:00-05:00")))
        assertEquals("2026-12-25T10:00:00Z", UtcTime.formatUtcIso(UtcTime.parseIsoOffsetToUtcEpochSecs("2026-12-25T10:00:00.123Z")))
        assertFailsWith<KntException> { UtcTime.parseIsoOffsetToUtcEpochSecs("2026-01-01T00:00:00+14:30") }
        assertFailsWith<KntException> { UtcTime.parseIsoOffsetToUtcEpochSecs("2026-01-01T00:00:00+07") }
    }

    @Test
    fun repeatAdvanceMatchesLegacyCases() {
        assertEquals("", UtcTime.advanceRepeatUtcIso("2026-01-10T09:00:00Z", "none", 0))
        assertEquals("2026-01-11T02:00:00Z", UtcTime.advanceRepeatUtcIso("2026-01-10T02:00:00Z", "daily", 420))
        assertEquals("2027-01-10T09:00:00Z", UtcTime.advanceRepeatUtcIso("2026-01-10T09:00:00Z", "yearly", 0))
        assertEquals("2027-01-10T09:00:00Z", UtcTime.advanceRepeatUtcIso("2026-01-10T09:00:00Z", "yearly", 420))
        assertEquals("2025-02-28T09:00:00Z", UtcTime.advanceRepeatUtcIso("2024-02-29T09:00:00Z", "yearly", 0))
        assertEquals("", UtcTime.advanceRepeatUtcIso("2026-01-10T09:00:00Z", "weekdays", 0))
        assertEquals("2029-02-28T09:00:00Z", UtcTime.advanceRepeatUtcIso("2028-02-29T09:00:00Z", "yearly", 0, anchorDay = 29))
        assertEquals("2032-02-29T09:00:00Z", UtcTime.advanceRepeatUtcIso("2031-02-28T09:00:00Z", "yearly", 0, anchorDay = 29))
        assertEquals(29, UtcTime.localDayForUtcIso("2028-02-29T10:00:00Z", 420))
        assertEquals(1, UtcTime.localDayForUtcIso("2028-02-29T22:00:00Z", 420))
        assertEquals("2026-01-17T09:00:00Z", UtcTime.advanceRepeatUtcIso("2026-01-10T09:00:00Z", "weekly", 0))
        assertEquals("2026-02-28T09:00:00Z", UtcTime.advanceRepeatUtcIso("2026-01-31T09:00:00Z", "monthly", 0))
        assertEquals("2024-02-29T09:00:00Z", UtcTime.advanceRepeatUtcIso("2024-01-31T09:00:00Z", "monthly", 0))
        val minAfter = UtcTime.parseUtcIsoEpochSecs("2026-01-13T10:00:00Z")
        assertEquals("2026-01-14T09:00:00Z", UtcTime.advanceRepeatUtcIso("2026-01-10T09:00:00Z", "daily", 0, minAfter))
    }

    @Test
    fun overdueAndReminderDueRules() {
        assertTrue(UtcTime.isOverdue("2026-01-01T00:00:00Z", UtcTime.parseUtcIsoEpochSecs("2026-01-02T00:00:00Z")))
        assertFalse(UtcTime.isOverdue(null))
        val base = Reminder(
            id = "r1", cardId = "c1", triggerAt = "2026-01-10T09:00:00Z",
            createdAt = "2026-01-01T00:00:00Z", updatedAt = "2026-01-01T00:00:00Z",
        )
        val after = UtcTime.parseUtcIsoEpochSecs("2026-01-10T09:05:00Z")
        assertTrue(UtcTime.isReminderDue(base, after))
        assertFalse(UtcTime.isReminderDue(base.copy(snoozedUntil = "2026-01-10T09:15:00Z"), after))
        assertFalse(UtcTime.isReminderDue(base.copy(firedAt = "2026-01-10T09:00:01Z"), after))
        assertFalse(UtcTime.isReminderDue(base.copy(dismissedAt = "2026-01-10T09:01:00Z"), after))
    }
    @Test
    fun parsesIsoDatePartsAndWeekdayIndex() {
        val leap = UtcTime.parseIsoDateParts("2024-02-29")
        assertEquals(LocalDateParts(2024, 2, 29), leap)
        assertEquals(null, UtcTime.parseIsoDateParts("2023-02-29"))
        assertEquals(null, UtcTime.parseIsoDateParts("not-a-date"))
        assertEquals(null, UtcTime.parseIsoDateParts("2026-12-25garbage"))
        assertEquals(null, UtcTime.parseIsoDateParts("2026-12-25T00:00:00Z"))
        assertEquals(LocalDateParts(2026, 12, 25), UtcTime.parseIsoDateParts("2026-12-25"))
        assertEquals(1, UtcTime.weekdayIndex("2026-12-21"))
        assertEquals(5, UtcTime.weekdayIndex("2026-12-25"))
        assertEquals(7, UtcTime.weekdayIndex("2026-12-27"))
        assertEquals(null, UtcTime.weekdayIndex("2026-13-01"))
    }

    @Test
    fun weekdayIndexNextOccurrenceAndRepeatStepping() {
        assertEquals("2026-12-26", UtcTime.formatIsoDate(LocalDateParts(2026, 12, 26)))
        assertEquals(6, UtcTime.weekdayIndex(LocalDateParts(2026, 12, 26)))
        assertEquals(LocalDateParts(2026, 12, 29), UtcTime.nextOccurrenceOfWeekday(LocalDateParts(2026, 12, 26), 2))
        assertEquals(LocalDateParts(2026, 12, 26), UtcTime.nextOccurrenceOfWeekday(LocalDateParts(2026, 12, 26), 6))
        // Calendar-space repeat stepping (DST-safe)
        assertEquals(LocalDateParts(2027, 12, 25), UtcTime.advanceLocalDateForRepeat(LocalDateParts(2026, 12, 25), "yearly"))
        assertEquals(LocalDateParts(2025, 2, 28), UtcTime.advanceLocalDateForRepeat(LocalDateParts(2024, 2, 29), "yearly"))
        assertEquals(LocalDateParts(2026, 2, 28), UtcTime.advanceLocalDateForRepeat(LocalDateParts(2025, 2, 28), "yearly", anchorDay = 29))
        assertEquals(LocalDateParts(2028, 2, 29), UtcTime.advanceLocalDateForRepeat(LocalDateParts(2027, 2, 28), "yearly", anchorDay = 29))
        assertEquals(LocalDateParts(2026, 2, 28), UtcTime.advanceLocalDateForRepeat(LocalDateParts(2026, 1, 31), "monthly", anchorDay = 31))
        assertEquals(LocalDateParts(2026, 3, 31), UtcTime.advanceLocalDateForRepeat(LocalDateParts(2026, 2, 28), "monthly", anchorDay = 31))
        assertEquals(LocalDateParts(2024, 2, 29), UtcTime.advanceLocalDateForRepeat(LocalDateParts(2024, 1, 31), "monthly", anchorDay = 31))
    }

}
