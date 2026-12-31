package com.vabotham.app

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.vabotham.app.alerts.FocusTimerService
import com.vabotham.app.alerts.NotificationCopyProvider
import com.vabotham.app.alerts.ReminderScheduler
import com.vabotham.core.Reminder
import com.vabotham.shared.state.PlatformHooks

/** Android platform hooks: AlarmManager reminders + foreground Focus Timer service. */
class AndroidPlatformHooks(private val context: Context) : PlatformHooks {
    @Volatile private var focusServiceStarted = false

    override fun onRemindersSynced(reminders: List<Reminder>) {
        if (!ReminderScheduler.areNotificationsEnabled(context)) {
            FocusTimerService.stop(context)
            focusServiceStarted = false
        }
        ReminderScheduler.syncAll(context, reminders)
    }

    override fun onReminderScheduled(reminder: Reminder) {
        ReminderScheduler.schedule(context, reminder)
    }

    override fun onReminderCancelled(reminderId: String) {
        ReminderScheduler.cancel(context, reminderId)
    }

    override fun onRemindersCleared() {
        ReminderScheduler.cancelAll(context)
        FocusTimerService.stop(context)
        focusServiceStarted = false
    }

    override fun onReminderDue(reminder: Reminder) {
        try {
            ReminderScheduler.postReminderNotification(
                context = context,
                reminderId = reminder.id,
                cardId = reminder.cardId,
                boardId = reminder.boardId.orEmpty(),
                cardTitle = reminder.cardTitle.orEmpty(),
                repeatRuleDb = reminder.repeatRule.dbStr,
            )
        } catch (_: Throwable) {
        }
    }

    override fun onCardDue(cardTitle: String, cardId: String, boardId: String?) {
        try {
            if (!ReminderScheduler.areNotificationsEnabled(context)) return
            val copy = NotificationCopyProvider.load(context) ?: return
            ReminderScheduler.ensureChannels(context)
            val title = cardTitle.ifBlank { copy.appName }
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (cardId.isNotEmpty()) putExtra(ReminderScheduler.EXTRA_CARD_ID, cardId)
                if (!boardId.isNullOrEmpty()) putExtra(ReminderScheduler.EXTRA_BOARD_ID, boardId)
            }
            val id = 20_000 + ((cardId.ifEmpty { title }.hashCode()) and 0x3FFFFFFF)
            val pi = PendingIntent.getActivity(
                context,
                id,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notif = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_REMINDERS)
                .setSmallIcon(R.drawable.ic_stat_vabotham)
                .setContentTitle(title)
                .setContentText(copy.cardDueNow)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(id, notif)
        } catch (_: Throwable) {
        }
    }

    override fun onFocusStarted(cardTitle: String, remainingSeconds: Int): Boolean {
        if (!ReminderScheduler.areNotificationsEnabled(context)) {
            focusServiceStarted = false
            return false
        }
        val started = FocusTimerService.start(context, cardTitle, remainingSeconds)
        focusServiceStarted = started
        return started
    }

    override fun onFocusStopped() {
        FocusTimerService.stop(context)
        focusServiceStarted = false
    }

    override fun onNotificationConsentChanged(enabled: Boolean) {
        if (!enabled) {
            FocusTimerService.stop(context)
            focusServiceStarted = false
            ReminderScheduler.cancelAll(context)
        }
    }

    /** Called when the foreground service broadcasts its own stop/completion. */
    fun onFocusServiceStopped() {
        focusServiceStarted = false
    }

    override fun onFocusComplete(cardTitle: String) {
        val serviceRunning = focusServiceStarted
        focusServiceStarted = false
        // The foreground service posts its own completion notification only when permission is
        // granted; otherwise let the in-app toast + fallback path handle it.
        if (!serviceRunning && ReminderScheduler.areNotificationsEnabled(context)) {
            showFallbackFocusComplete(cardTitle)
        }
    }

    private fun showFallbackFocusComplete(cardTitle: String) {
        try {
            if (!ReminderScheduler.areNotificationsEnabled(context)) return
            val copy = NotificationCopyProvider.load(context) ?: return
            ReminderScheduler.ensureChannels(context)
            val title = cardTitle.ifBlank { copy.focusSession }
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                9_002,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notif = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_REMINDERS)
                .setSmallIcon(R.drawable.ic_stat_vabotham)
                .setContentTitle(title)
                .setContentText(copy.focusSessionComplete)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(9_002, notif)
        } catch (_: Throwable) {
        }
    }
}
