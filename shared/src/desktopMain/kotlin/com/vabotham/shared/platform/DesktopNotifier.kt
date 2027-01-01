package com.vabotham.shared.platform

/** Desktop OS notification hook; returns false when notification delivery is unavailable. */
fun interface DesktopNotifier {
    fun notify(title: String, body: String, critical: Boolean): Boolean
}

/** Default Linux implementation wrapping notify-send with the existing desktop-entry hint. */
object LinuxDesktopNotifier : DesktopNotifier {
    override fun notify(title: String, body: String, critical: Boolean): Boolean =
        DesktopPlatformHooks.notifySend(title, body, critical)
}

enum class UriRegistrationResult {
    Registered,
    AlreadyRegistered,
    SkippedDevRun,
    Failed,
}
