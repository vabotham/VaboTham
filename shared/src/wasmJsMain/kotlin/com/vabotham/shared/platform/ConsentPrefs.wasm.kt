@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.vabotham.shared.platform

private const val KEY_PROMPT_SEEN = "vabotham.consent_prompt_seen"
private const val KEY_NOTIFICATIONS = "vabotham.notifications_enabled"
private const val KEY_CONSENT_OWNER = "vabotham.consent_owner"

private var fallbackConsent = AppConsentState()

private fun jsGetPref(key: String): String? = js("window.localStorage.getItem(key)")
private fun jsSetPref(key: String, value: String): Unit = js("window.localStorage.setItem(key, value)")

private fun jsNotificationPermissionGranted(): Boolean =
    js("Boolean(typeof Notification === 'function' && Notification.permission === 'granted')")

private fun notificationPermissionGranted(): Boolean = try {
    jsNotificationPermissionGranted()
} catch (_: Throwable) {
    false
}

private fun readPref(key: String): String? = try {
    jsGetPref(key)
} catch (_: Throwable) {
    null
}

private fun writePref(key: String, value: String) {
    try {
        jsSetPref(key, value)
    } catch (_: Throwable) {
    }
}

actual fun appConsentPromptSeen(): Boolean =
    (readPref(KEY_PROMPT_SEEN) ?: fallbackConsent.promptSeen.toString())
        .toBooleanStrictOrNull() ?: fallbackConsent.promptSeen

actual fun markAppConsentPromptSeen() {
    fallbackConsent = fallbackConsent.copy(promptSeen = true)
    writePref(KEY_PROMPT_SEEN, "true")
}

actual fun appNotificationsEnabled(): Boolean =
    (readPref(KEY_NOTIFICATIONS) ?: fallbackConsent.notificationsEnabled.toString())
        .toBooleanStrictOrNull() ?: fallbackConsent.notificationsEnabled

actual fun setAppNotificationsEnabled(enabled: Boolean) {
    fallbackConsent = fallbackConsent.copy(notificationsEnabled = enabled)
    writePref(KEY_NOTIFICATIONS, enabled.toString())
}

internal actual fun bindAppConsentOwnerByRef(ownerRef: String): Boolean {
    val storedOwner = readPref(KEY_CONSENT_OWNER)?.takeIf { it.isNotEmpty() }
    val promptRaw = readPref(KEY_PROMPT_SEEN)
    var notificationsRaw = readPref(KEY_NOTIFICATIONS)
    if (storedOwner == null && notificationsRaw == null) {
        // Preserve already-granted browser notification permission for legacy installs.
        notificationsRaw = notificationPermissionGranted().toString()
        writePref(KEY_NOTIFICATIONS, notificationsRaw)
    }
    val current = AppConsentState(
        ownerRef = storedOwner,
        promptSeen = promptRaw?.toBooleanStrictOrNull() ?: fallbackConsent.promptSeen,
        notificationsEnabled = notificationsRaw?.toBooleanStrictOrNull() ?: fallbackConsent.notificationsEnabled,
    )
    val transition = transitionAppConsentOwner(current, ownerRef)
    if (transition.state != current) {
        writePref(KEY_CONSENT_OWNER, transition.state.ownerRef.orEmpty())
        writePref(KEY_PROMPT_SEEN, transition.state.promptSeen.toString())
        writePref(KEY_NOTIFICATIONS, transition.state.notificationsEnabled.toString())
    }
    fallbackConsent = transition.state
    return transition.ownerChanged
}
