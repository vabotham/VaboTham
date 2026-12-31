package com.vabotham.shared.state

import com.vabotham.core.Reminder

/** Platform integration hooks (notifications, OS scheduling, focus timer foreground service). */
interface PlatformHooks {
    fun onRemindersSynced(reminders: List<Reminder>) {}
    fun onReminderScheduled(reminder: Reminder) {}
    fun onReminderCancelled(reminderId: String) {}
    fun onRemindersCleared() {}
    fun onReminderDue(reminder: Reminder) {}
    fun onCardDue(cardTitle: String, cardId: String = "", boardId: String? = null) {}
    fun onFocusStarted(cardTitle: String, remainingSeconds: Int): Boolean = true
    fun onFocusStopped() {}
    fun onFocusComplete(cardTitle: String) {}
    fun onNotificationConsentChanged(enabled: Boolean) {}
}

object NoOpPlatformHooks : PlatformHooks
