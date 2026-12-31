package com.vabotham.shared.ui.components

import com.vabotham.core.AgendaCard
import com.vabotham.core.AgendaReminder
import com.vabotham.core.AgendaResponse
import com.vabotham.core.Card
import com.vabotham.core.LocalDateParts
import com.vabotham.core.Reminder
import com.vabotham.core.UtcTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgendaUiTest {
    private val baseIso = "2026-12-27T12:00:00Z"
    private val nowSecs = UtcTime.parseUtcEpochSecs(baseIso)!!
    private val today: LocalDateParts = UtcTime.utcIsoToLocalParts(baseIso)!!.let {
        LocalDateParts(it.year, it.month, it.day)
    }

    private fun isoAtOffsetSeconds(deltaSecs: Long): String =
        UtcTime.formatUtcIsoEpoch(nowSecs + deltaSecs)

    private fun agendaCard(id: String, dueAt: String?): AgendaCard = AgendaCard(
        card = Card(
            id = id,
            boardId = "b1",
            laneId = "l1",
            title = "Task $id",
            position = "a",
            dueAt = dueAt,
            createdAt = baseIso,
            updatedAt = baseIso,
        ),
    )

    private fun agendaReminder(
        id: String,
        cardId: String,
        triggerAt: String,
        snoozedUntil: String? = null,
    ): AgendaReminder = AgendaReminder(
        reminder = Reminder(
            id = id,
            cardId = cardId,
            boardId = "b1",
            triggerAt = triggerAt,
            snoozedUntil = snoozedUntil,
            createdAt = baseIso,
            updatedAt = baseIso,
        ),
    )

    @Test
    fun emptyAndNullAgendaReturnZeroAndNotOverdue() {
        assertEquals(0, agendaDisplayCount(null, today, nowSecs))
        assertEquals(0, agendaDisplayCount(AgendaResponse(), today, nowSecs))
        assertFalse(agendaHasOverdue(null, nowSecs))
        assertFalse(agendaHasOverdue(AgendaResponse(), nowSecs))
    }

    @Test
    fun respectsFourteenDayUpcomingCutoffAndIgnoresNullDue() {
        val agenda = AgendaResponse(
            cards = listOf(
                agendaCard("overdue", isoAtOffsetSeconds(-3600)),
                agendaCard("today", isoAtOffsetSeconds(60)),
                agendaCard("day14", isoAtOffsetSeconds(14L * 86_400)),
                agendaCard("day15", isoAtOffsetSeconds(15L * 86_400)),
                agendaCard("nodue", null),
            ),
        )
        assertEquals(3, agendaDisplayCount(agenda, today, nowSecs))
        assertTrue(agendaHasOverdue(agenda, nowSecs))
    }

    @Test
    fun dedupesPerSectionToMatchAgendaViewHeaders() {
        val sameBucket = AgendaResponse(
            cards = listOf(agendaCard("c1", isoAtOffsetSeconds(60))),
            reminders = listOf(agendaReminder("r1", "c1", isoAtOffsetSeconds(120))),
        )
        assertEquals(1, agendaDisplayCount(sameBucket, today, nowSecs))
        assertFalse(agendaHasOverdue(sameBucket, nowSecs))

        val crossBucket = AgendaResponse(
            cards = listOf(agendaCard("c1", isoAtOffsetSeconds(60))),
            reminders = listOf(agendaReminder("r1", "c1", isoAtOffsetSeconds(-120))),
        )
        assertEquals(2, agendaDisplayCount(crossBucket, today, nowSecs))
        assertTrue(agendaHasOverdue(crossBucket, nowSecs))
    }

    @Test
    fun snoozedReminderUsesSnoozedUntilForOverdueCheck() {
        val agenda = AgendaResponse(
            reminders = listOf(
                agendaReminder(
                    id = "r1",
                    cardId = "c1",
                    triggerAt = isoAtOffsetSeconds(-3600),
                    snoozedUntil = isoAtOffsetSeconds(600),
                ),
            ),
        )
        assertEquals(1, agendaDisplayCount(agenda, today, nowSecs))
        assertFalse(agendaHasOverdue(agenda, nowSecs))
    }
}
