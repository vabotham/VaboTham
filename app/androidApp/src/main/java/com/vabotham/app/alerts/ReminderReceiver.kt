package com.vabotham.app.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vabotham.core.ReminderRepeat

/**
 * Fires a clean, high-priority reminder notification (FEATURE.md §7):
 * summary = card title, body = "Reminder due now", monochrome vector icon.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getStringExtra(ReminderScheduler.EXTRA_REMINDER_ID) ?: return
        val cardId = intent.getStringExtra(ReminderScheduler.EXTRA_CARD_ID).orEmpty()
        val boardId = intent.getStringExtra(ReminderScheduler.EXTRA_BOARD_ID).orEmpty()
        val cardTitle = intent.getStringExtra(ReminderScheduler.EXTRA_CARD_TITLE).orEmpty()
        val repeat = ReminderRepeat.fromDbStr(intent.getStringExtra(ReminderScheduler.EXTRA_REPEAT_RULE))

        ReminderScheduler.postReminderNotification(
            context = context,
            reminderId = reminderId,
            cardId = cardId,
            boardId = boardId,
            cardTitle = cardTitle,
            repeatRuleDb = repeat.dbStr,
        )

        context.sendBroadcast(Intent(ReminderScheduler.ACTION_REMINDERS_CHANGED).setPackage(context.packageName))
    }
}
