package com.vabotham.app.alerts

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.vabotham.app.MainActivity
import com.vabotham.app.R
import com.vabotham.core.Reminder
import com.vabotham.core.ReminderRepeat
import com.vabotham.core.UtcTime
import com.vabotham.shared.platform.AndroidConsentPrefs
import org.json.JSONObject

/**
 * Schedules/cancels OS reminder alarms via AlarmManager with thread-safe local metadata
 * persistence so BootReceiver reschedules synchronously without waiting on Clerk/network.
 */
object ReminderScheduler {
    const val CHANNEL_REMINDERS = "knt_reminders"
    const val CHANNEL_FOCUS = "knt_focus_timer"
    const val ACTION_REMINDERS_CHANGED = "com.vabotham.app.REMINDERS_CHANGED"
    const val ACTION_FOCUS_STOPPED = "com.vabotham.app.FOCUS_STOPPED"

    const val EXTRA_REMINDER_ID = "reminder_id"
    const val EXTRA_CARD_ID = "card_id"
    const val EXTRA_BOARD_ID = "board_id"
    const val EXTRA_CARD_TITLE = "card_title"
    const val EXTRA_REPEAT_RULE = "repeat_rule"
    const val EXTRA_ACTION = "action"

    const val ACTION_SNOOZE_10M = "snooze_10m"
    const val ACTION_DISMISS = "dismiss"

    private const val PREFS_NAME = "knt_scheduled_alarms"
    private const val KEY_META_PREFIX = "meta_"
    private const val KEY_NOTIFIED_PREFIX = "notified_"
    private const val KEY_IDS = "ids"
    private const val KEY_EXACT_PROMPT_PENDING = "exact_alarm_prompt_pending"
    private const val KEY_EXACT_PROMPTED = "exact_alarm_prompted"

    private val lock = Any()

    fun ensureChannels(context: Context) {
        val copy = NotificationCopyProvider.load(context) ?: return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_REMINDERS,
                copy.channelRemindersName,
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = copy.channelRemindersDescription
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_FOCUS,
                copy.channelFocusName,
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = copy.channelFocusDescription
            },
        )
    }

    fun isNotificationPermissionGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun areSystemNotificationsEnabled(context: Context): Boolean =
        isNotificationPermissionGranted(context) &&
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).areNotificationsEnabled()

    fun areNotificationsEnabled(context: Context): Boolean =
        areSystemNotificationsEnabled(context) && AndroidConsentPrefs.notificationsEnabled(context)

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    private fun markExactAlarmPromptPending(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (am.canScheduleExactAlarms()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_EXACT_PROMPTED, false)) {
            prefs.edit().putBoolean(KEY_EXACT_PROMPT_PENDING, true).apply()
        }
    }

    /** Returns true once when the UI should open the system exact-alarm permission screen. */
    fun consumeExactAlarmPromptPending(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_EXACT_PROMPT_PENDING, false)) return false
        prefs.edit()
            .putBoolean(KEY_EXACT_PROMPT_PENDING, false)
            .putBoolean(KEY_EXACT_PROMPTED, true)
            .apply()
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return !am.canScheduleExactAlarms()
    }

    /**
     * Posts the standard reminder notification with +10 min / Dismiss actions.
     * Returns false when POST_NOTIFICATIONS is denied; returns true when already visible.
     */
    fun postReminderNotification(
        context: Context,
        reminderId: String,
        cardId: String,
        boardId: String,
        cardTitle: String,
        repeatRuleDb: String,
    ): Boolean = synchronized(lock) {
        postReminderNotificationLocked(context, reminderId, cardId, boardId, cardTitle, repeatRuleDb)
    }

    private fun postReminderNotificationLocked(
        context: Context,
        reminderId: String,
        cardId: String,
        boardId: String,
        cardTitle: String,
        repeatRuleDb: String,
    ): Boolean {
        val copy = NotificationCopyProvider.load(context) ?: return false
        ensureChannels(context)
        if (!areNotificationsEnabled(context)) return false
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notificationId = notificationIdFor(reminderId)
        val alreadyActive = try {
            nm.activeNotifications.any { it.id == notificationId }
        } catch (_: Throwable) {
            false
        }
        if (alreadyActive) {
            if (!prefs.getBoolean(KEY_NOTIFIED_PREFIX + reminderId, false)) {
                prefs.edit().putBoolean(KEY_NOTIFIED_PREFIX + reminderId, true).apply()
            }
            return true
        }
        // A stale dedupe flag (notification swiped away/revoked) must not suppress a due alert.
        if (prefs.getBoolean(KEY_NOTIFIED_PREFIX + reminderId, false)) {
            prefs.edit().remove(KEY_NOTIFIED_PREFIX + reminderId).apply()
        }
        val repeat = ReminderRepeat.fromDbStr(repeatRuleDb)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = Uri.parse("vabotham://open/$reminderId")
            if (cardId.isNotEmpty()) putExtra(EXTRA_CARD_ID, cardId)
            if (boardId.isNotEmpty()) putExtra(EXTRA_BOARD_ID, boardId)
        }
        val contentPi = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val snoozeIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            data = Uri.parse("vabotham://snooze/$reminderId")
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(EXTRA_CARD_ID, cardId)
            putExtra(EXTRA_BOARD_ID, boardId)
            putExtra(EXTRA_CARD_TITLE, cardTitle)
            putExtra(EXTRA_REPEAT_RULE, repeatRuleDb)
            putExtra(EXTRA_ACTION, ACTION_SNOOZE_10M)
        }
        val snoozePi = PendingIntent.getBroadcast(
            context,
            0,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val dismissIntent = Intent(context, ReminderActionReceiver::class.java).apply {
            data = Uri.parse("vabotham://dismiss/$reminderId")
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(EXTRA_CARD_ID, cardId)
            putExtra(EXTRA_BOARD_ID, boardId)
            putExtra(EXTRA_CARD_TITLE, cardTitle)
            putExtra(EXTRA_REPEAT_RULE, repeatRuleDb)
            putExtra(EXTRA_ACTION, ACTION_DISMISS)
        }
        val dismissPi = PendingIntent.getBroadcast(
            context,
            0,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_vabotham)
            .setContentTitle(cardTitle.ifBlank { copy.taskReminder })
            .setContentText(copy.reminderDueNow)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(false)
            .setContentIntent(contentPi)
            .addAction(0, copy.reminderSnooze10Min, snoozePi)
            .addAction(0, if (repeat != ReminderRepeat.None) copy.reminderDoneNext else copy.reminderDismiss, dismissPi)
            .build()
        try {
            nm.notify(notificationId, notif)
            prefs.edit().putBoolean(KEY_NOTIFIED_PREFIX + reminderId, true).apply()
            return true
        } catch (_: Throwable) {
            return false
        }
    }

    fun syncAll(context: Context, reminders: List<Reminder>) = synchronized(lock) {
        if (!areNotificationsEnabled(context)) {
            cancelAllLocked(context)
            return@synchronized
        }
        ensureChannels(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val previousIds = prefs.getStringSet(KEY_IDS, emptySet()).orEmpty().toSet()
        val activeIds = mutableSetOf<String>()
        val editor = prefs.edit()

        val nowSecs = UtcTime.nowEpochSeconds()
        reminders.forEach { r ->
            if (r.deletedAt == null && r.dismissedAt == null) {
                val targetIso = r.snoozedUntil ?: r.triggerAt
                when (reminderSyncAction(targetIso, nowSecs)) {
                    ReminderSyncAction.Remove -> {
                        cancelInternal(context, r.id)
                        editor.remove(KEY_META_PREFIX + r.id)
                    }
                    ReminderSyncAction.KeepDue -> {
                        // Active past-due/just-fired reminder: keep the shade notification and metadata
                        // so notification actions and cancelAll() on sign-out still work. If the alarm
                        // never fired (device off, process killed, already-past creation, or resume just
                        // before firing), post the notification here when permission allows.
                        cancelAlarm(context, r.id)
                        activeIds.add(r.id)
                        editor.putString(KEY_META_PREFIX + r.id, encodeMeta(r))
                        postReminderNotification(
                            context,
                            r.id,
                            r.cardId,
                            r.boardId.orEmpty(),
                            r.cardTitle.orEmpty(),
                            r.repeatRule.dbStr,
                        )
                    }
                    ReminderSyncAction.Schedule -> {
                        cancelNotification(context, r.id)
                        val scheduled = scheduleInternal(
                            context = context,
                            id = r.id,
                            cardId = r.cardId,
                            boardId = r.boardId.orEmpty(),
                            cardTitle = r.cardTitle.orEmpty(),
                            targetIso = targetIso,
                            repeatRuleDb = r.repeatRule.dbStr,
                        )
                        if (scheduled) {
                            activeIds.add(r.id)
                            editor.putString(KEY_META_PREFIX + r.id, encodeMeta(r))
                        } else {
                            editor.remove(KEY_META_PREFIX + r.id)
                        }
                    }
                }
            } else {
                cancelInternal(context, r.id)
                editor.remove(KEY_META_PREFIX + r.id)
            }
        }
        // Cancel orphaned alarms removed remotely on another device
        (previousIds - activeIds).forEach { orphanId ->
            cancelInternal(context, orphanId)
            editor.remove(KEY_META_PREFIX + orphanId)
        }
        editor.putStringSet(KEY_IDS, activeIds).apply()
    }

    /** Re-schedules all persisted future alarms synchronously (safe inside BootReceiver). */
    fun rescheduleFromCache(context: Context) = synchronized(lock) {
        if (!areNotificationsEnabled(context)) {
            cancelAllLocked(context)
            return@synchronized
        }
        ensureChannels(context)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(KEY_IDS, emptySet()).orEmpty().toSet()
        val kept = mutableSetOf<String>()
        val editor = prefs.edit()
        val nowSecs = UtcTime.nowEpochSeconds()
        ids.forEach { id ->
            val raw = prefs.getString(KEY_META_PREFIX + id, null) ?: return@forEach
            val ok = try {
                val obj = JSONObject(raw)
                val targetIso = obj.optString("target_iso", "")
                when (reminderSyncAction(targetIso, nowSecs)) {
                    ReminderSyncAction.Remove -> false
                    ReminderSyncAction.KeepDue -> {
                        postReminderNotification(
                            context = context,
                            reminderId = id,
                            cardId = obj.optString("card_id", ""),
                            boardId = obj.optString("board_id", ""),
                            cardTitle = obj.optString("card_title", ""),
                            repeatRuleDb = obj.optString("repeat_rule", ReminderRepeat.None.dbStr),
                        )
                        true
                    }
                    ReminderSyncAction.Schedule -> scheduleInternal(
                        context = context,
                        id = id,
                        cardId = obj.optString("card_id", ""),
                        boardId = obj.optString("board_id", ""),
                        cardTitle = obj.optString("card_title", ""),
                        targetIso = targetIso,
                        repeatRuleDb = obj.optString("repeat_rule", ReminderRepeat.None.dbStr),
                    )
                }
            } catch (_: Exception) {
                false
            }
            if (ok) kept.add(id) else editor.remove(KEY_META_PREFIX + id)
        }
        editor.putStringSet(KEY_IDS, kept).apply()
    }

    fun schedule(context: Context, reminder: Reminder) = synchronized(lock) {
        ensureChannels(context)
        if (!areNotificationsEnabled(context)) {
            cancelLocked(context, reminder.id)
            return@synchronized
        }
        if (reminder.deletedAt != null || reminder.dismissedAt != null) {
            cancelLocked(context, reminder.id)
            return@synchronized
        }
        val targetIso = reminder.snoozedUntil ?: reminder.triggerAt
        val action = reminderSyncAction(targetIso, UtcTime.nowEpochSeconds())
        if (action == ReminderSyncAction.Remove) {
            cancelLocked(context, reminder.id)
            return@synchronized
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(KEY_IDS, emptySet()).orEmpty().toMutableSet()
        val editor = prefs.edit()
        if (action == ReminderSyncAction.KeepDue) {
            // Keep active past-due notification/metadata; only clear any stale alarm.
            cancelAlarm(context, reminder.id)
            ids.add(reminder.id)
            editor.putString(KEY_META_PREFIX + reminder.id, encodeMeta(reminder))
            postReminderNotification(
                context,
                reminder.id,
                reminder.cardId,
                reminder.boardId.orEmpty(),
                reminder.cardTitle.orEmpty(),
                reminder.repeatRule.dbStr,
            )
        } else {
            cancelNotification(context, reminder.id)
            val scheduled = scheduleInternal(
                context = context,
                id = reminder.id,
                cardId = reminder.cardId,
                boardId = reminder.boardId.orEmpty(),
                cardTitle = reminder.cardTitle.orEmpty(),
                targetIso = targetIso,
                repeatRuleDb = reminder.repeatRule.dbStr,
            )
            if (scheduled) {
                ids.add(reminder.id)
                editor.putString(KEY_META_PREFIX + reminder.id, encodeMeta(reminder))
            } else {
                ids.remove(reminder.id)
                editor.remove(KEY_META_PREFIX + reminder.id)
            }
        }
        editor.putStringSet(KEY_IDS, ids).apply()
    }

    fun cancel(context: Context, reminderId: String) = synchronized(lock) {
        cancelLocked(context, reminderId)
    }

    /** Clears an active reminder notification and its dedupe flag (used by notification actions). */
    fun clearNotification(context: Context, reminderId: String) = synchronized(lock) {
        cancelNotification(context, reminderId)
    }

    fun cancelAll(context: Context) = synchronized(lock) {
        cancelAllLocked(context)
    }

    private fun cancelAllLocked(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(KEY_IDS, emptySet()).orEmpty().toSet()
        val editor = prefs.edit()
        ids.forEach {
            cancelInternal(context, it)
            editor.remove(KEY_META_PREFIX + it)
        }
        editor.remove(KEY_IDS).remove(KEY_EXACT_PROMPT_PENDING).apply()
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancelAll()
        } catch (_: Throwable) {
        }
    }

    private fun cancelLocked(context: Context, reminderId: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(KEY_IDS, emptySet()).orEmpty().toMutableSet()
        ids.remove(reminderId)
        prefs.edit().putStringSet(KEY_IDS, ids).remove(KEY_META_PREFIX + reminderId).apply()
        cancelInternal(context, reminderId)
    }

    private fun encodeMeta(r: Reminder): String = JSONObject().apply {
        put("card_id", r.cardId)
        put("board_id", r.boardId.orEmpty())
        put("card_title", r.cardTitle.orEmpty())
        put("target_iso", r.snoozedUntil ?: r.triggerAt)
        put("repeat_rule", r.repeatRule.dbStr)
    }.toString()

    private fun alarmIntent(context: Context, reminderId: String): Intent =
        Intent(context, ReminderReceiver::class.java).apply {
            data = Uri.parse("vabotham://reminder/$reminderId")
        }

    private fun scheduleInternal(
        context: Context,
        id: String,
        cardId: String,
        boardId: String,
        cardTitle: String,
        targetIso: String,
        repeatRuleDb: String,
    ): Boolean {
        if (!areNotificationsEnabled(context)) return false
        val targetEpochSecs = UtcTime.parseUtcEpochSecs(targetIso) ?: return false
        val triggerMs = targetEpochSecs * 1000L
        if (triggerMs <= System.currentTimeMillis()) return false

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = alarmIntent(context, id).apply {
            putExtra(EXTRA_REMINDER_ID, id)
            putExtra(EXTRA_CARD_ID, cardId)
            putExtra(EXTRA_BOARD_ID, boardId)
            putExtra(EXTRA_CARD_TITLE, cardTitle)
            putExtra(EXTRA_REPEAT_RULE, repeatRuleDb)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (canExact) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            } catch (_: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
                markExactAlarmPromptPending(context)
            }
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            markExactAlarmPromptPending(context)
        }
        return true
    }

    private fun cancelAlarm(context: Context, reminderId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            context,
            0,
            alarmIntent(context, reminderId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        am.cancel(pi)
    }

    private fun cancelNotification(context: Context, reminderId: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(notificationIdFor(reminderId))
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .remove(KEY_NOTIFIED_PREFIX + reminderId)
            .apply()
    }

    private fun cancelInternal(context: Context, reminderId: String) {
        cancelAlarm(context, reminderId)
        cancelNotification(context, reminderId)
    }

    fun notificationIdFor(reminderId: String): Int =
        10_000 + (reminderId.hashCode() and 0x3FFFFFFF)

}
