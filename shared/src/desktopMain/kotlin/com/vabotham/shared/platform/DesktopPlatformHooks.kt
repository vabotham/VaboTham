package com.vabotham.shared.platform

import com.vabotham.core.Reminder
import com.vabotham.shared.i18n.AppNotificationCopy
import com.vabotham.shared.i18n.NotificationCopyResult
import com.vabotham.shared.i18n.loadAppNotificationCopyResult
import com.vabotham.shared.state.PlatformHooks
import kotlinx.coroutines.runBlocking
import java.util.concurrent.TimeUnit

/** Desktop notifications via the injected OS notifier; in-app banners are always shown by the controller. */
class DesktopPlatformHooks(
    private val notificationsEnabled: () -> Boolean = { appNotificationsEnabled() },
    private val notifier: (title: String, body: String, critical: Boolean) -> Unit =
        { title, body, critical -> LinuxDesktopNotifier.notify(title, body, critical) },
) : PlatformHooks {
    constructor(notifier: DesktopNotifier) : this(
        { appNotificationsEnabled() },
        { title, body, critical -> notifier.notify(title, body, critical) },
    )

    constructor(notificationsEnabled: () -> Boolean, notifier: DesktopNotifier) : this(
        notificationsEnabled,
        { title, body, critical -> notifier.notify(title, body, critical) },
    )
    private fun copyOrNull(): AppNotificationCopy? =
        when (val result = runBlocking { loadAppNotificationCopyResult() }) {
            is NotificationCopyResult.Loaded -> result.copy
            is NotificationCopyResult.Failed -> null
        }

    override fun onReminderDue(reminder: Reminder) {
        if (!notificationsEnabled()) return
        val copy = copyOrNull() ?: return
        val title = reminder.cardTitle?.takeIf { it.isNotBlank() } ?: copy.taskReminder
        notifier(title, copy.reminderDueNow, true)
    }

    override fun onCardDue(cardTitle: String, cardId: String, boardId: String?) {
        if (!notificationsEnabled()) return
        val copy = copyOrNull() ?: return
        val title = cardTitle.ifBlank { copy.appName }
        notifier(title, copy.cardDueNow, true)
    }

    override fun onFocusComplete(cardTitle: String) {
        if (!notificationsEnabled()) return
        val copy = copyOrNull() ?: return
        notifier(cardTitle.ifBlank { copy.focusSession }, copy.focusSessionComplete, true)
    }

    companion object {
        fun notifySend(title: String, body: String, critical: Boolean = false): Boolean {
            return try {
                val args = mutableListOf(
                    "notify-send",
                    "--app-name", "VaboTham",
                    "--hint=string:desktop-entry:vabotham",
                    "-u", if (critical) "critical" else "normal",
                )
                if (critical) args.addAll(listOf("-t", "0"))
                args.add("--")
                args.add(title)
                args.add(body)
                val p = ProcessBuilder(args).start()
                if (!p.waitFor(3, TimeUnit.SECONDS)) {
                    p.destroyForcibly()
                    p.waitFor(1, TimeUnit.SECONDS)
                    return false
                }
                p.exitValue() == 0
            } catch (_: Exception) {
                false
            }
        }
    }
}
