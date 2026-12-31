package com.vabotham.app.widget

import com.vabotham.core.AgendaCard
import com.vabotham.core.AgendaReminder
import com.vabotham.core.AgendaResponse
import com.vabotham.core.Card
import com.vabotham.core.FocusState
import com.vabotham.core.FocusTimerMachine
import com.vabotham.core.Reminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.util.Locale

class WidgetSnapshotStoreTest {
    private fun sampleCard(
        id: String,
        title: String,
        dueAt: String?,
        archived: Boolean = false,
        template: Boolean = false,
    ) = Card(
        id = id,
        boardId = "b1",
        laneId = "l1",
        title = title,
        position = "a",
        dueAt = dueAt,
        isArchived = archived,
        isTemplate = template,
        createdAt = "2026-12-25T00:00:00Z",
        updatedAt = "2026-12-25T00:00:00Z",
    )

    private fun sampleReminder(
        id: String,
        cardId: String,
        title: String? = "Reminder task",
        boardId: String? = "b1",
        triggerAt: String,
        snoozedUntil: String? = null,
        dismissedAt: String? = null,
        deletedAt: String? = null,
    ) = Reminder(
        id = id,
        cardId = cardId,
        cardTitle = title,
        boardId = boardId,
        triggerAt = triggerAt,
        snoozedUntil = snoozedUntil,
        dismissedAt = dismissedAt,
        deletedAt = deletedAt,
        createdAt = "2026-12-25T00:00:00Z",
        updatedAt = "2026-12-25T00:00:00Z",
    )

    @Test
    fun builderExcludesTemplatesArchivedDoneAndFutureItemsAndDedupesByCard() {
        val now = 1_798_200_000L // 2026-12-25T12:00:00Z
        val agenda = AgendaResponse(
            overdueCount = 1,
            todayCount = 1,
            cards = listOf(
                AgendaCard(card = sampleCard("c1", "Overdue task", "2026-12-25T10:00:00Z"), boardThemeAccent = "#EF4444"),
                AgendaCard(card = sampleCard("c2", "Today task", "2026-12-25T15:00:00Z"), boardThemeAccent = "#10B981"),
                AgendaCard(card = sampleCard("c3", "Done task", "2026-12-25T11:00:00Z"), laneIsDone = true),
                AgendaCard(card = sampleCard("c4", "Template", "2026-12-25T11:00:00Z", template = true)),
                AgendaCard(card = sampleCard("c5", "Archived", "2026-12-25T11:00:00Z", archived = true)),
                AgendaCard(card = sampleCard("c6", "Tomorrow", "2026-12-26T10:00:00Z")),
            ),
            reminders = listOf(
                // Duplicate card c2 with earlier overdue reminder -> replaces Today entry with overdue.
                AgendaReminder(reminder = sampleReminder("r1", "c2", title = "Today task", triggerAt = "2026-12-25T09:00:00Z")),
                // Dismissed / deleted / missing board / blank title excluded.
                AgendaReminder(reminder = sampleReminder("r2", "c7", triggerAt = "2026-12-25T11:00:00Z", dismissedAt = "2026-12-25T11:01:00Z")),
                AgendaReminder(reminder = sampleReminder("r3", "c8", triggerAt = "2026-12-25T11:00:00Z", deletedAt = "2026-12-25T11:01:00Z")),
                AgendaReminder(reminder = sampleReminder("r4", "c9", boardId = null, triggerAt = "2026-12-25T11:00:00Z")),
                AgendaReminder(reminder = sampleReminder("r5", "c10", title = " ", triggerAt = "2026-12-25T11:00:00Z")),
                // Snoozed past today excluded.
                AgendaReminder(reminder = sampleReminder("r6", "c11", triggerAt = "2026-12-25T10:00:00Z", snoozedUntil = "2026-12-26T10:00:00Z")),
            ),
        )
        val snap = WidgetSnapshotBuilder.fromAgenda(
            userId = "user_a",
            agenda = agenda,
            focusState = FocusState.Running,
            focusRemainingSeconds = 125,
            focusCardTitle = "Deep work",
            nowEpochSec = now,
            zoneId = ZoneOffset.UTC,
        )
        assertTrue(snap.signedIn)
        assertEquals("user_a", snap.userId)
        assertEquals(2, snap.items.size)
        assertEquals("c2", snap.items[0].cardId)
        assertTrue(snap.items[0].overdue)
        assertEquals("c1", snap.items[1].cardId)
        assertTrue(snap.items[1].overdue)
        assertEquals(2, snap.totalDue)
        assertTrue(snap.hasActiveFocus)
        assertEquals(now + 125L, snap.focusDeadlineEpochSec)
        assertEquals("02:05", FocusTimerMachine.formatMmSs(snap.focusRemainingSeconds))

        // Running countdown advances and expires automatically when deadline passes.
        val mid = snap.resolvedAt(now + 60L)
        assertEquals(65, mid.focusRemainingSeconds)
        val expired = snap.resolvedAt(now + 200L)
        assertEquals(FocusState.Idle, expired.focusState)
        assertNull(expired.focusDeadlineEpochSec)
        assertFalse(expired.hasActiveFocus)

        // diffKey isolates users.
        assertNotEquals(snap.diffKey(), snap.copy(userId = "user_b").diffKey())

        val decoded = WidgetSnapshotCodec.decode(WidgetSnapshotCodec.encode(snap))
        assertEquals(snap.userId, decoded.userId)
        assertEquals(snap.focusDeadlineEpochSec, decoded.focusDeadlineEpochSec)
        assertEquals(snap.overdueCount, decoded.overdueCount)
        assertEquals(snap.todayCount, decoded.todayCount)
        assertEquals(snap.items.map { it.cardId }, decoded.items.map { it.cardId })
        assertEquals(snap.focusCardTitle, decoded.focusCardTitle)
    }

    @Test
    fun overdueItemsUseLocalizedDateLabels() {
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            val now = 1_798_200_000L // 2026-12-25T12:00:00Z
            val agenda = AgendaResponse(
                overdueCount = 1,
                todayCount = 0,
                cards = listOf(
                    AgendaCard(
                        card = sampleCard("c1", "Yesterday task", "2026-12-24T15:00:00Z"),
                        boardThemeAccent = "#EF4444",
                    ),
                ),
                reminders = emptyList(),
            )
            val snap = WidgetSnapshotBuilder.fromAgenda(
                userId = "user_a",
                agenda = agenda,
                focusState = FocusState.Idle,
                focusRemainingSeconds = 0,
                focusCardTitle = null,
                nowEpochSec = now,
                zoneId = ZoneOffset.UTC,
            )
            val label = snap.items.single().timeLabel
            assertFalse(label.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
            assertTrue(label.contains("24"))
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

    @Test
    fun codecDefaultsToSignedOutOnBlankOrCorruptPayload() {
        assertFalse(WidgetSnapshotCodec.decode(null).signedIn)
        assertFalse(WidgetSnapshotCodec.decode("").signedIn)
        assertFalse(WidgetSnapshotCodec.decode("{not-json").signedIn)
        assertFalse(WidgetSnapshotCodec.decode("""{"signed_in":false,"items":[{"card_id":"c1","title":"leak"}]}""").signedIn)
    }
}
