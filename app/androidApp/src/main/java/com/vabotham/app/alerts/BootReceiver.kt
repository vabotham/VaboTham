package com.vabotham.app.alerts

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.clerk.api.Clerk
import com.vabotham.app.AndroidGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Re-schedules reminder alarms immediately from local metadata cache after reboot,
 * timezone change, wall-clock adjustment, or app update — then opportunistically
 * reconciles with the backend if Clerk is already initialized.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_TIMEZONE_CHANGED &&
            action != Intent.ACTION_TIME_CHANGED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        ) {
            return
        }

        // Synchronous local reschedule first (zero network/Clerk dependency, zero ANR risk).
        ReminderScheduler.rescheduleFromCache(context.applicationContext)

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(6_000L) {
                    val initialized = Clerk.isInitialized.first { it }
                    if (!initialized || Clerk.userFlow.value == null) return@withTimeoutOrNull
                    val rems = AndroidGraph.repository.listActiveReminders()
                    ReminderScheduler.syncAll(context.applicationContext, rems)
                }
            } catch (_: Throwable) {
                // Cached alarms are already scheduled; next foreground launch reconciles.
            } finally {
                pending.finish()
            }
        }
    }
}
