package com.vabotham.shared.platform

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.vabotham.shared.data.AndroidWorkspaceCache
import java.io.File

/** App-private consent/notification preferences shared by UI and background schedulers. */
object AndroidConsentPrefs {
    const val PREFS_NAME = "vabotham_consent"
    const val KEY_PROMPT_SEEN = "consent_prompt_seen"
    const val KEY_NOTIFICATIONS = "notifications_enabled"
    const val KEY_CONSENT_OWNER = "consent_owner"
    const val KEY_CONSENT_MIGRATED = "consent_migrated"
    const val KEY_NOTIFICATION_PERMISSION_REQUESTED = "notification_permission_requested"
    const val KEY_NOTIFICATION_REQUEST_KIND = "notification_request_kind"
    const val KEY_NOTIFICATION_REQUEST_TOKEN = "notification_request_token"
    const val KEY_NOTIFICATION_REQUEST_SEQ = "notification_request_seq"
    const val KEY_NOTIFICATION_COMPLETION_SEQ = "notification_completion_seq"
    const val NOTIFICATION_REQUEST_PERMISSION = "permission"
    const val NOTIFICATION_REQUEST_SETTINGS = "settings"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun notificationsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIFICATIONS, false)

    fun setNotificationsEnabled(context: Context, enabled: Boolean) {
        prefs(context)
            .edit()
            .putBoolean(KEY_NOTIFICATIONS, enabled)
            .apply()
    }

    fun promptSeen(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PROMPT_SEEN, false)

    fun markPromptSeen(context: Context) {
        prefs(context)
            .edit()
            .putBoolean(KEY_PROMPT_SEEN, true)
            .apply()
    }

    fun notificationPermissionRequested(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, false)

    fun markNotificationPermissionRequested(context: Context) {
        prefs(context)
            .edit()
            .putBoolean(KEY_NOTIFICATION_PERMISSION_REQUESTED, true)
            .apply()
    }

    fun notificationRequestKind(context: Context): String? =
        prefs(context).getString(KEY_NOTIFICATION_REQUEST_KIND, null)

    fun notificationRequestToken(context: Context): Long =
        prefs(context).getLong(KEY_NOTIFICATION_REQUEST_TOKEN, 0L)

    @Synchronized
    fun beginNotificationRequest(context: Context, kind: String): Long {
        val prefs = prefs(context)
        val next = prefs.getLong(KEY_NOTIFICATION_REQUEST_SEQ, 0L) + 1L
        prefs.edit()
            .putLong(KEY_NOTIFICATION_REQUEST_SEQ, next)
            .putString(KEY_NOTIFICATION_REQUEST_KIND, kind)
            .putLong(KEY_NOTIFICATION_REQUEST_TOKEN, next)
            .apply()
        return next
    }

    fun clearNotificationRequest(context: Context) {
        prefs(context)
            .edit()
            .remove(KEY_NOTIFICATION_REQUEST_KIND)
            .remove(KEY_NOTIFICATION_REQUEST_TOKEN)
            .apply()
    }

    fun notificationCompletionSeq(context: Context): Long =
        prefs(context).getLong(KEY_NOTIFICATION_COMPLETION_SEQ, 0L)

    @Synchronized
    fun incrementNotificationCompletionSeq(context: Context): Long {
        val next = notificationCompletionSeq(context) + 1L
        prefs(context)
            .edit()
            .putLong(KEY_NOTIFICATION_COMPLETION_SEQ, next)
            .apply()
        return next
    }

    /**
     * Preserves pre-consent notification delivery for existing installs upgrading to the
     * consent-gated app: an existing install with pre-existing app data whose OS notifications
     * are already enabled keeps notifications on; a fresh install (or cleared app data) starts
     * off until the first-run prompt is answered.
     */
    fun migrateLegacyConsent(context: Context) {
        val appContext = context.applicationContext
        val prefs = prefs(appContext)
        if (prefs.getBoolean(KEY_CONSENT_MIGRATED, false)) return
        val preserveNotifications = hasLegacyAppData(appContext) && systemNotificationsEnabled(appContext)
        val editor = prefs.edit()
        if (!prefs.contains(KEY_NOTIFICATIONS)) {
            editor.putBoolean(KEY_NOTIFICATIONS, preserveNotifications)
        }
        editor.putBoolean(KEY_CONSENT_MIGRATED, true)
        editor.apply()
    }

    /** Must run before first-run diagnostics/state creation so fresh installs look empty. */
    private fun hasLegacyAppData(context: Context): Boolean {
        return try {
            val files = context.filesDir
            if (files != null && LEGACY_FILES.any { File(files, it).exists() }) return true
            val prefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
            prefsDir.isDirectory && LEGACY_SHARED_PREFS.any { File(prefsDir, "$it.xml").isFile }
        } catch (_: Throwable) {
            false
        }
    }

    private val LEGACY_FILES = listOf("vabotham_diagnostics", "workspace_cache", "datastore")
    private val LEGACY_SHARED_PREFS = listOf(
        "vabotham_locale",
        "vabotham_consent",
        "knt_scheduled_alarms",
        "knt_widget_snapshot",
    )

    /** Binds device/legacy consent state to [ownerRef]; switching accounts resets consent. */
    fun bindOwner(context: Context, ownerRef: String): Boolean {
        migrateLegacyConsent(context)
        val prefs = prefs(context)
        val current = AppConsentState(
            ownerRef = prefs.getString(KEY_CONSENT_OWNER, null),
            promptSeen = prefs.getBoolean(KEY_PROMPT_SEEN, false),
            notificationsEnabled = prefs.getBoolean(KEY_NOTIFICATIONS, false),
        )
        val transition = transitionAppConsentOwner(current, ownerRef)
        if (transition.state != current) {
            val editor = prefs.edit()
                .putString(KEY_CONSENT_OWNER, transition.state.ownerRef)
                .putBoolean(KEY_PROMPT_SEEN, transition.state.promptSeen)
                .putBoolean(KEY_NOTIFICATIONS, transition.state.notificationsEnabled)
            if (transition.ownerChanged) {
                editor.remove(KEY_NOTIFICATION_REQUEST_KIND).remove(KEY_NOTIFICATION_REQUEST_TOKEN)
            }
            editor.apply()
        }
        return transition.ownerChanged
    }

    private fun systemNotificationsEnabled(context: Context): Boolean {
        return try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.areNotificationsEnabled() &&
                (
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED
                    )
        } catch (_: Throwable) {
            false
        }
    }
}

private var fallbackConsent = AppConsentState()

private fun consentContext(): Context? = AndroidWorkspaceCache.contextOrNull()

actual fun appConsentPromptSeen(): Boolean =
    consentContext()?.let { AndroidConsentPrefs.promptSeen(it) } ?: fallbackConsent.promptSeen

actual fun markAppConsentPromptSeen() {
    fallbackConsent = fallbackConsent.copy(promptSeen = true)
    consentContext()?.let { AndroidConsentPrefs.markPromptSeen(it) }
}

actual fun appNotificationsEnabled(): Boolean =
    consentContext()?.let { AndroidConsentPrefs.notificationsEnabled(it) } ?: fallbackConsent.notificationsEnabled

actual fun setAppNotificationsEnabled(enabled: Boolean) {
    fallbackConsent = fallbackConsent.copy(notificationsEnabled = enabled)
    consentContext()?.let { context ->
        if (!enabled) AndroidConsentPrefs.clearNotificationRequest(context)
        AndroidConsentPrefs.setNotificationsEnabled(context, enabled)
    }
}

internal actual fun bindAppConsentOwnerByRef(ownerRef: String): Boolean {
    val context = consentContext()
    if (context == null) {
        val transition = transitionAppConsentOwner(fallbackConsent, ownerRef)
        fallbackConsent = transition.state
        return transition.ownerChanged
    }
    return AndroidConsentPrefs.bindOwner(context, ownerRef)
}
