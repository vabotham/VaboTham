package com.vabotham.shared.i18n

import androidx.compose.runtime.Composable
import com.vabotham.shared.resources.Res
import com.vabotham.shared.resources.*
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** Locale-resolved copy used by OS notification receivers/services outside Compose composition. */
data class AppNotificationCopy(
    val appName: String,
    val channelRemindersName: String,
    val channelRemindersDescription: String,
    val channelFocusName: String,
    val channelFocusDescription: String,
    val reminderDueNow: String,
    val reminderSnooze10Min: String,
    val reminderDismiss: String,
    val reminderDoneNext: String,
    val taskReminder: String,
    val cardDueNow: String,
    val focusSession: String,
    val focusSessionComplete: String,
    val focusOngoingFormat: String,
    val stopAction: String,
)

/** Compose composition locale-aware copy for platforms (Web) that notify while the app is mounted. */
@Composable
fun rememberAppNotificationCopy(): AppNotificationCopy = AppNotificationCopy(
    appName = stringResource(Res.string.app_name),
    channelRemindersName = stringResource(Res.string.notification_channel_reminders_name),
    channelRemindersDescription = stringResource(Res.string.notification_channel_reminders_description),
    channelFocusName = stringResource(Res.string.notification_channel_focus_name),
    channelFocusDescription = stringResource(Res.string.notification_channel_focus_description),
    reminderDueNow = stringResource(Res.string.ui_reminder_due_now),
    reminderSnooze10Min = stringResource(Res.string.ui_10_min),
    reminderDismiss = stringResource(Res.string.reminder_dismiss),
    reminderDoneNext = stringResource(Res.string.reminder_done_next),
    taskReminder = stringResource(Res.string.ui_task_reminder),
    cardDueNow = stringResource(Res.string.notification_card_due),
    focusSession = stringResource(Res.string.ui_focus_session),
    focusSessionComplete = stringResource(Res.string.notification_focus_complete),
    focusOngoingFormat = stringResource(Res.string.notification_focus_remaining),
    stopAction = stringResource(Res.string.notification_stop),
)

sealed interface NotificationCopyResult {
    data class Loaded(val copy: AppNotificationCopy) : NotificationCopyResult
    data class Failed(val cause: Throwable) : NotificationCopyResult
}

suspend fun loadAppNotificationCopyResult(): NotificationCopyResult = try {
    NotificationCopyResult.Loaded(
        AppNotificationCopy(
            appName = getString(Res.string.app_name),
            channelRemindersName = getString(Res.string.notification_channel_reminders_name),
            channelRemindersDescription = getString(Res.string.notification_channel_reminders_description),
            channelFocusName = getString(Res.string.notification_channel_focus_name),
            channelFocusDescription = getString(Res.string.notification_channel_focus_description),
            reminderDueNow = getString(Res.string.ui_reminder_due_now),
            reminderSnooze10Min = getString(Res.string.ui_10_min),
            reminderDismiss = getString(Res.string.reminder_dismiss),
            reminderDoneNext = getString(Res.string.reminder_done_next),
            taskReminder = getString(Res.string.ui_task_reminder),
            cardDueNow = getString(Res.string.notification_card_due),
            focusSession = getString(Res.string.ui_focus_session),
            focusSessionComplete = getString(Res.string.notification_focus_complete),
            focusOngoingFormat = getString(Res.string.notification_focus_remaining),
            stopAction = getString(Res.string.notification_stop),
        ),
    )
} catch (ce: CancellationException) {
    throw ce
} catch (t: Throwable) {
    NotificationCopyResult.Failed(t)
}

/** English-free fallback is intentionally avoided; callers must skip notification copy on failure. */
suspend fun loadAppNotificationCopy(): AppNotificationCopy =
    when (val result = loadAppNotificationCopyResult()) {
        is NotificationCopyResult.Loaded -> result.copy
        is NotificationCopyResult.Failed -> throw result.cause
    }
