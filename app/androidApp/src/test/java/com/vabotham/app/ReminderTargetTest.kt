package com.vabotham.app

import com.vabotham.app.alerts.FocusStopAction
import com.vabotham.app.alerts.ReminderSyncAction
import com.vabotham.app.alerts.focusStopAction
import com.vabotham.app.alerts.ReminderTargetState
import com.vabotham.app.alerts.classifyReminderTarget
import com.vabotham.app.alerts.reminderSyncAction
import org.junit.Assert.assertEquals
import org.junit.Test

class ReminderTargetTest {
    @Test
    fun classifiesFutureDueAndInvalidTargets() {
        val now = 1_800_000_000L
        assertEquals(ReminderTargetState.Future, classifyReminderTarget("2030-01-01T00:00:00Z", now))
        assertEquals(ReminderTargetState.Due, classifyReminderTarget("2026-01-01T00:00:00Z", now))
        assertEquals(ReminderTargetState.Due, classifyReminderTarget("2027-01-15T08:00:00Z", 1_800_000_000L))
        assertEquals(ReminderTargetState.Invalid, classifyReminderTarget("not-a-date", now))
    }

    @Test
    fun mapsTargetsToSchedulerActions() {
        val now = 1_800_000_000L
        assertEquals(ReminderSyncAction.Schedule, reminderSyncAction("2030-01-01T00:00:00Z", now))
        assertEquals(ReminderSyncAction.KeepDue, reminderSyncAction("2026-01-01T00:00:00Z", now))
        assertEquals(ReminderSyncAction.Remove, reminderSyncAction("not-a-date", now))
    }

    @Test
    fun focusStopActionWaitsForControllerWhenCompletionNotificationWasNotPosted() {
        assertEquals(FocusStopAction.LetControllerComplete, focusStopAction(completed = true, completionNotified = false))
        assertEquals(FocusStopAction.Reset, focusStopAction(completed = true, completionNotified = true))
        assertEquals(FocusStopAction.Reset, focusStopAction(completed = false, completionNotified = false))
    }
}
