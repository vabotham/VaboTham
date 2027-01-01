package com.vabotham.shared.platform

import java.awt.Desktop
import java.net.URI

/** Opens validated http(s) URLs with Desktop.browse first and an OS-appropriate fallback. */
internal fun openExternalUrl(rawUrl: String, os: DesktopOs = DesktopOs.detect()) {
    if (!rawUrl.startsWith("http://", ignoreCase = true) && !rawUrl.startsWith("https://", ignoreCase = true)) return
    try {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            Desktop.getDesktop().browse(URI.create(rawUrl))
            return
        }
    } catch (_: Exception) {
    }
    try {
        when (os) {
            DesktopOs.Windows -> ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", rawUrl).start()
            DesktopOs.Linux -> ProcessBuilder("xdg-open", rawUrl).start()
        }
    } catch (_: Exception) {
    }
}
