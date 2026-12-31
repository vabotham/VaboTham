package com.vabotham.app

import android.content.Context
import com.vabotham.app.alerts.ReminderScheduler
import com.vabotham.shared.platform.AndroidConsentPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Durable coordination for Android notification requests. Persists a request token/kind and the
 * resolved consent outcome so Activity recreation or process death cannot drop the result.
 */
object AndroidNotificationRequests {
    private val _completions = MutableStateFlow(0L)
    val completions: StateFlow<Long> = _completions.asStateFlow()

    fun init(context: Context) {
        _completions.value = AndroidConsentPrefs.notificationCompletionSeq(context)
    }

    fun beginPermissionRequest(context: Context): Long =
        AndroidConsentPrefs.beginNotificationRequest(
            context,
            AndroidConsentPrefs.NOTIFICATION_REQUEST_PERMISSION,
        )

    fun beginSettingsRequest(context: Context): Long =
        AndroidConsentPrefs.beginNotificationRequest(
            context,
            AndroidConsentPrefs.NOTIFICATION_REQUEST_SETTINGS,
        )

    fun pendingToken(context: Context): Long? {
        if (AndroidConsentPrefs.notificationRequestKind(context) == null) return null
        return AndroidConsentPrefs.notificationRequestToken(context)
    }

    /**
     * Completes the active request identified by [token]. Duplicate/stale completions are ignored
     * so reconciliation and an Activity-result callback cannot both resolve the same request.
     */
    fun complete(
        context: Context,
        token: Long,
        granted: Boolean,
        callback: ((Boolean) -> Unit)?,
    ): Boolean {
        if (pendingToken(context) != token) return false
        AndroidConsentPrefs.clearNotificationRequest(context)
        finish(context, granted, callback)
        return true
    }

    /** Completes a request that never left the app (for example OS notifications already on). */
    fun completeImmediate(context: Context, granted: Boolean, callback: ((Boolean) -> Unit)?) {
        AndroidConsentPrefs.clearNotificationRequest(context)
        finish(context, granted, callback)
    }

    private fun finish(context: Context, granted: Boolean, callback: ((Boolean) -> Unit)?) {
        AndroidConsentPrefs.setNotificationsEnabled(context, granted)
        _completions.value = AndroidConsentPrefs.incrementNotificationCompletionSeq(context)
        callback?.invoke(granted)
    }

    /**
     * Reconciles an in-flight permission/settings trip after Activity recreation or process death.
     * Must run before the Activity resumes Compose lifecycle observers.
     */
    fun reconcilePending(context: Context): Boolean {
        val token = pendingToken(context) ?: return false
        val granted = ReminderScheduler.areSystemNotificationsEnabled(context)
        return complete(context, token, granted, callback = null)
    }
}
