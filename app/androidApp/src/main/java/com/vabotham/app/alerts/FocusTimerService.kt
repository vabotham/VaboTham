package com.vabotham.app.alerts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.vabotham.app.MainActivity
import com.vabotham.app.R
import com.vabotham.core.FocusTimerMachine
import com.vabotham.shared.i18n.AppNotificationCopy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Foreground service displaying an ongoing Focus Timer countdown notification.
 * Uses SystemClock.elapsedRealtime() deadline to avoid timer drift.
 */
class FocusTimerService : Service() {
    companion object {
        private const val NOTIF_ID = 9_001
        private const val DONE_NOTIF_ID = 9_002
        const val ACTION_START = "com.vabotham.app.focus.START"
        const val ACTION_STOP = "com.vabotham.app.focus.STOP"
        const val EXTRA_CARD_TITLE = "card_title"
        const val EXTRA_REMAINING_SECS = "remaining_secs"
        const val EXTRA_FOCUS_COMPLETED = "focus_completed"
        const val EXTRA_COMPLETION_NOTIFIED = "completion_notified"
        const val EXTRA_FOCUS_DETACHED = "focus_detached"
        private const val EXTRA_FOCUS_SESSION = "focus_session"
        private const val EXTRA_FOCUS_COMPLETE = "focus_session_complete"
        private const val EXTRA_FOCUS_FORMAT = "focus_ongoing_format"
        private const val EXTRA_FOCUS_STOP = "focus_stop"

        fun start(context: Context, cardTitle: String, remainingSecs: Int): Boolean {
            val copy = NotificationCopyProvider.load(context) ?: return false
            val intent = Intent(context, FocusTimerService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CARD_TITLE, cardTitle)
                putExtra(EXTRA_REMAINING_SECS, remainingSecs)
                putExtra(EXTRA_FOCUS_SESSION, copy.focusSession)
                putExtra(EXTRA_FOCUS_COMPLETE, copy.focusSessionComplete)
                putExtra(EXTRA_FOCUS_FORMAT, copy.focusOngoingFormat)
                putExtra(EXTRA_FOCUS_STOP, copy.stopAction)
            }
            return try {
                context.startForegroundService(intent)
                true
            } catch (_: IllegalStateException) {
                false
            } catch (_: SecurityException) {
                false
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, FocusTimerService::class.java))
            } catch (_: Throwable) {
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tickJob: Job? = null
    private var title: String = ""
    private var deadlineElapsedMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ReminderScheduler.ensureChannels(this)
        when (intent?.action) {
            ACTION_STOP -> {
                tickJob?.cancel()
                sendBroadcast(
                    Intent(ReminderScheduler.ACTION_FOCUS_STOPPED)
                        .setPackage(packageName)
                        .putExtra(EXTRA_FOCUS_COMPLETED, false),
                )
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                }
                if (!ReminderScheduler.areNotificationsEnabled(this)) {
                    sendFocusDetached()
                    ServiceCompat.startForeground(this, NOTIF_ID, minimalForegroundNotification(), fgType)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                val notificationCopy = copyFromIntent(intent) ?: NotificationCopyProvider.load(this)
                if (notificationCopy == null) {
                    // Must still enter foreground before stopping when launched via
                    // startForegroundService(), even if localized resources are unavailable.
                    ServiceCompat.startForeground(this, NOTIF_ID, minimalForegroundNotification(), fgType)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
                title = intent.getStringExtra(EXTRA_CARD_TITLE).orEmpty()
                val secs = intent.getIntExtra(EXTRA_REMAINING_SECS, 0).coerceAtLeast(0)
                deadlineElapsedMs = SystemClock.elapsedRealtime() + secs * 1_000L
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    buildOngoingNotification(secs, notificationCopy),
                    fgType,
                )
                tickJob?.cancel()
                tickJob = scope.launch {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    val fallbackCopy: AppNotificationCopy = notificationCopy
                    var lastCopy = fallbackCopy
                    while (isActive) {
                        if (!ReminderScheduler.areNotificationsEnabled(this@FocusTimerService)) {
                            sendFocusDetached()
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                            break
                        }
                        val remMs = deadlineElapsedMs - SystemClock.elapsedRealtime()
                        val remSecs = ((remMs + 999L) / 1_000L).toInt().coerceAtLeast(0)
                        val currentCopy = withContext(Dispatchers.IO) {
                            NotificationCopyProvider.load(this@FocusTimerService)
                        } ?: lastCopy
                        if (currentCopy != lastCopy) {
                            lastCopy = currentCopy
                            ReminderScheduler.ensureChannels(this@FocusTimerService)
                        }
                        if (remSecs <= 0) {
                            val notified = showCompletionNotification(currentCopy)
                            sendBroadcast(
                                Intent(ReminderScheduler.ACTION_FOCUS_STOPPED)
                                    .setPackage(packageName)
                                    .putExtra(EXTRA_FOCUS_COMPLETED, true)
                                    .putExtra(EXTRA_COMPLETION_NOTIFIED, notified),
                            )
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                            break
                        }
                        nm.notify(NOTIF_ID, buildOngoingNotification(remSecs, currentCopy))
                        delay(1_000L)
                    }
                }
            }
            else -> {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun sendFocusDetached() {
        try {
            sendBroadcast(
                Intent(ReminderScheduler.ACTION_FOCUS_STOPPED)
                    .setPackage(packageName)
                    .putExtra(EXTRA_FOCUS_COMPLETED, false)
                    .putExtra(EXTRA_FOCUS_DETACHED, true),
            )
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        tickJob?.cancel()
        scope.cancel()
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    private fun mainActivityPendingIntent(reqCode: Int): PendingIntent =
        PendingIntent.getActivity(
            this,
            reqCode,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun copyFromIntent(intent: Intent?): AppNotificationCopy? {
        val session = intent?.getStringExtra(EXTRA_FOCUS_SESSION)?.takeIf { it.isNotEmpty() } ?: return null
        val format = intent.getStringExtra(EXTRA_FOCUS_FORMAT)?.takeIf { it.isNotEmpty() } ?: return null
        return AppNotificationCopy(
            appName = session,
            channelRemindersName = session,
            channelRemindersDescription = session,
            channelFocusName = session,
            channelFocusDescription = session,
            reminderDueNow = session,
            reminderSnooze10Min = session,
            reminderDismiss = session,
            reminderDoneNext = session,
            taskReminder = session,
            cardDueNow = session,
            focusSession = session,
            focusSessionComplete = intent.getStringExtra(EXTRA_FOCUS_COMPLETE)?.takeIf { it.isNotEmpty() } ?: session,
            focusOngoingFormat = format,
            stopAction = intent.getStringExtra(EXTRA_FOCUS_STOP)?.takeIf { it.isNotEmpty() } ?: session,
        )
    }

    private fun minimalForegroundNotification(): Notification {
        val label = applicationInfo.loadLabel(packageManager)?.toString().orEmpty()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            nm.getNotificationChannel(ReminderScheduler.CHANNEL_FOCUS) == null
        ) {
            nm.createNotificationChannel(
                NotificationChannel(
                    ReminderScheduler.CHANNEL_FOCUS,
                    label,
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        return NotificationCompat.Builder(this, ReminderScheduler.CHANNEL_FOCUS)
            .setSmallIcon(R.drawable.ic_stat_vabotham)
            .setContentTitle(label)
            .setContentText(label)
            .setOngoing(true)
            .build()
    }

    private fun buildOngoingNotification(remainingSecs: Int, notificationCopy: AppNotificationCopy) =
        NotificationCompat.Builder(this, ReminderScheduler.CHANNEL_FOCUS)
            .setSmallIcon(R.drawable.ic_stat_vabotham)
            .setContentTitle(title.ifBlank { notificationCopy.focusSession })
            .setContentText(
                String.format(
                    Locale.getDefault(),
                    notificationCopy.focusOngoingFormat,
                    FocusTimerMachine.formatMmSs(remainingSecs),
                ),
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(mainActivityPendingIntent(NOTIF_ID))
            .addAction(
                0,
                notificationCopy.stopAction,
                PendingIntent.getService(
                    this,
                    NOTIF_ID + 1,
                    Intent(this, FocusTimerService::class.java).apply { action = ACTION_STOP },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()

    private fun showCompletionNotification(notificationCopy: AppNotificationCopy): Boolean {
        if (!ReminderScheduler.areNotificationsEnabled(this)) return false
        return try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val notif = NotificationCompat.Builder(this, ReminderScheduler.CHANNEL_REMINDERS)
                .setSmallIcon(R.drawable.ic_stat_vabotham)
                .setContentTitle(title.ifBlank { notificationCopy.focusSession })
                .setContentText(notificationCopy.focusSessionComplete)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(mainActivityPendingIntent(DONE_NOTIF_ID))
                .setAutoCancel(true)
                .build()
            nm.notify(DONE_NOTIF_ID, notif)
            true
        } catch (_: Throwable) {
            false
        }
    }
}
