package com.vabotham.desktop

import com.vabotham.shared.platform.DesktopNotifier

/** Windows desktop notifications routed through the existing tray icon (no hidden tray icon). */
internal class TrayDesktopNotifier : DesktopNotifier {
    @Volatile
    var controller: DesktopTrayController? = null

    override fun notify(title: String, body: String, critical: Boolean): Boolean =
        controller?.showNotification(title, body, critical) ?: false
}
