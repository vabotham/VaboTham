package com.vabotham.app.alerts

import com.vabotham.core.UtcTime

internal enum class ReminderTargetState { Future, Due, Invalid }

internal enum class ReminderSyncAction { Remove, KeepDue, Schedule }

/** Classifies a reminder target timestamp relative to [nowSecs] (pure, unit-testable). */
internal fun classifyReminderTarget(targetIso: String, nowSecs: Long): ReminderTargetState {
    val secs = UtcTime.parseUtcEpochSecs(targetIso) ?: return ReminderTargetState.Invalid
    return if (secs <= nowSecs) ReminderTargetState.Due else ReminderTargetState.Future
}

/** Maps a reminder target to the scheduler action used by syncAll/schedule. */
internal fun reminderSyncAction(targetIso: String, nowSecs: Long): ReminderSyncAction =
    when (classifyReminderTarget(targetIso, nowSecs)) {
        ReminderTargetState.Invalid -> ReminderSyncAction.Remove
        ReminderTargetState.Due -> ReminderSyncAction.KeepDue
        ReminderTargetState.Future -> ReminderSyncAction.Schedule
    }

internal enum class FocusStopAction { Reset, LetControllerComplete }

/** Decides how the activity handles ACTION_FOCUS_STOPPED without losing the completion alert. */
internal fun focusStopAction(completed: Boolean, completionNotified: Boolean): FocusStopAction =
    if (completed && !completionNotified) FocusStopAction.LetControllerComplete else FocusStopAction.Reset
