package com.vabotham.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ValidationParityTest {
    @Test
    fun trimAndNonEmptyMatchLegacyRules() {
        assertEquals("Sprint 1", Validation.trim(" \t\nSprint 1\r "))
        assertEquals("Sprint 1", Validation.validateNonEmpty("board name", "  Sprint 1  ", Validation.MAX_NAME_LEN))
        val empty = assertFailsWith<KntException> { Validation.validateNonEmpty("board name", "   ", 120) }
        assertEquals("validation_error", empty.code)
        assertEquals("board name cannot be empty", empty.message)
        val tooLong = assertFailsWith<KntException> { Validation.validateNonEmpty("lane name", "x".repeat(121), 120) }
        assertEquals("lane name exceeds maximum length", tooLong.message)
    }

    @Test
    fun hexColorAndWipLimitAndDescriptionAndFocus() {
        assertEquals("#6366F1", Validation.validateHexColor("#6366F1"))
        assertEquals("color must be #RRGGBB", assertFailsWith<KntException> { Validation.validateHexColor("blue") }.message)
        assertEquals("color must contain valid hex digits", assertFailsWith<KntException> { Validation.validateHexColor("#GGGGGG") }.message)
        assertNull(Validation.validateWipLimit(null))
        assertEquals(5, Validation.validateWipLimit(5))
        assertFailsWith<KntException> { Validation.validateWipLimit(0) }
        assertFailsWith<KntException> { Validation.validateWipLimit(1000) }
        assertEquals("x".repeat(20_000), Validation.validateDescription("x".repeat(20_000)))
        assertFailsWith<KntException> { Validation.validateDescription("x".repeat(20_001)) }
        assertEquals(60, Validation.validateFocusSeconds(60))
        assertEquals(14_400, Validation.validateFocusSeconds(14_400))
        assertFailsWith<KntException> { Validation.validateFocusSeconds(59) }
    }

    @Test
    fun utf8ByteLengthAndTruncateAreSafe() {
        assertEquals(4, Validation.utf8ByteLength("😀"))
        assertEquals(7, Validation.utf8ByteLength("aé😀"))
        assertEquals("aé", Validation.utf8Truncate("aé😀", 3))
        assertEquals("aé", Validation.utf8Truncate("aé😀", 5))
        assertEquals("", Validation.utf8Truncate("😀", 3))
    }

    @Test
    fun templatesAndEnumsFallBackLikeLegacy() {
        assertEquals(BoardTemplate.ClassicKanban, BoardTemplate.fromDbStr("classic_kanban"))
        assertEquals(BoardTemplate.ClassicKanban, BoardTemplate.fromDbStr("custom"))
        assertEquals(BoardTemplate.Blank, BoardTemplate.fromDbStr("blank"))
        assertEquals(BoardTemplate.RetroStartStopContinue, BoardTemplate.fromDbStr("retro_start_stop_continue"))
        assertEquals(BoardTemplate.WeeklyPlanner, BoardTemplate.fromDbStr("weekly_planner"))
        assertEquals(BoardTemplate.DailyRoutines, BoardTemplate.fromDbStr("daily_routines"))
        assertEquals(BoardTemplate.StudyLearning, BoardTemplate.fromDbStr("study_learning"))
        assertEquals(listOf("To Do", "In Progress", "Done"), BoardTemplate.ClassicKanban.defaultLanes)
        assertEquals(ReminderKind.Custom, ReminderKind.fromDbStr("nope"))
        assertEquals(ReminderKind.Before15m, ReminderKind.fromDbStr("before_15m"))
        assertEquals(ReminderRepeat.Daily, ReminderRepeat.fromDbStr("daily"))
        assertEquals(ReminderRepeat.Yearly, ReminderRepeat.fromDbStr("yearly"))
        assertEquals(ReminderRepeat.None, ReminderRepeat.fromDbStr("weekdays"))
        assertEquals(ReminderRepeat.None, ReminderRepeat.fromDbStr("nope"))
    }

    @Test
    fun cardFilterWorks() {
        val card = Card(
            id = "c1", boardId = "b1", laneId = "l1", title = "Ship Android App",
            descriptionMd = "Wire Compose UI", position = "a",
            createdAt = "2026-01-01T00:00:00Z", updatedAt = "2026-01-01T00:00:00Z",
        )
        val cv = CardView(card, listOf("t1", "t2"))
        assertTrue(Validation.cardMatchesFilter(cv, "compose", setOf("t1")))
        assertTrue(!Validation.cardMatchesFilter(cv, "compose", setOf("t3")))
        assertTrue(!Validation.cardMatchesFilter(cv, "ios", emptySet()))
    }

    @Test
    fun reminderAndFocusQuotaLimitsAreConfigured() {
        assertEquals(50, Limits.MAX_REMINDERS_PER_CARD)
        assertEquals(1_000, Limits.MAX_REMINDERS_PER_USER)
        assertEquals(500, Limits.MAX_FOCUS_SESSIONS_PER_CARD)
        assertEquals(10_000, Limits.MAX_FOCUS_SESSIONS_PER_USER)
    }
}
