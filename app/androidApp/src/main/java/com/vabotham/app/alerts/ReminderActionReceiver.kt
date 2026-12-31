package com.vabotham.app.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.clerk.api.Clerk
import com.vabotham.core.KntException
import com.vabotham.core.UtcTime
import com.vabotham.app.AndroidGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Handles Snooze (+10 min) and Dismiss / Done (Next) notification actions against
 * the cloud backend with a bounded 8s timeout to avoid receiver ANRs.
 */
class ReminderActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getStringExtra(ReminderScheduler.EXTRA_REMINDER_ID) ?: return
        val action = intent.getStringExtra(ReminderScheduler.EXTRA_ACTION) ?: return
        if (action != ReminderScheduler.ACTION_SNOOZE_10M && action != ReminderScheduler.ACTION_DISMISS) {
            return
        }

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(8_000L) {
                    // Cold-start receiver: wait briefly for Clerk to restore the active session
                    // before treating the action as unauthenticated.
                    val ready = withTimeoutOrNull(4_000L) {
                        Clerk.isInitialized.first { it }
                        Clerk.userFlow.first { it != null }
                        true
                    } ?: false
                    if (!ready) return@withTimeoutOrNull
                    val repo = AndroidGraph.repository
                    when (action) {
                        ReminderScheduler.ACTION_SNOOZE_10M -> {
                            val until = UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() + 600L)
                            val updated = repo.snoozeReminder(reminderId, until)
                            ReminderScheduler.clearNotification(context, reminderId)
                            ReminderScheduler.schedule(context, updated)
                        }
                        ReminderScheduler.ACTION_DISMISS -> {
                            val updated = repo.dismissReminder(reminderId)
                            ReminderScheduler.clearNotification(context, reminderId)
                            if (updated.dismissedAt == null) {
                                ReminderScheduler.schedule(context, updated)
                            } else {
                                ReminderScheduler.cancel(context, reminderId)
                            }
                        }
                    }
                    context.sendBroadcast(
                        Intent(ReminderScheduler.ACTION_REMINDERS_CHANGED).setPackage(context.packageName),
                    )
                }
            } catch (e: KntException) {
                if (e.code == "not_found") {
                    ReminderScheduler.clearNotification(context, reminderId)
                }
            } catch (_: Throwable) {
                // Keep notification visible when offline/failed so user knows it didn't sync yet.
            } finally {
                pending.finish()
            }
        }
    }
}
