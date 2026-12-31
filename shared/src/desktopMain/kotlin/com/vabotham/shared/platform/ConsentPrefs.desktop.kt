package com.vabotham.shared.platform

actual fun appConsentPromptSeen(): Boolean = DesktopPrefs().loadConsentPromptSeen()

actual fun markAppConsentPromptSeen() {
    DesktopPrefs().saveConsentPromptSeen(true)
}

actual fun appNotificationsEnabled(): Boolean = DesktopPrefs().loadNotificationsEnabled()

actual fun setAppNotificationsEnabled(enabled: Boolean) {
    DesktopPrefs().saveNotificationsEnabled(enabled)
}

internal actual fun bindAppConsentOwnerByRef(ownerRef: String): Boolean =
    DesktopPrefs().bindConsentOwner(ownerRef)
