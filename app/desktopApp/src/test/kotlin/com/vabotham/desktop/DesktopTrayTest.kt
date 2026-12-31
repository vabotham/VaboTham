package com.vabotham.desktop

import com.vabotham.shared.platform.DesktopOs
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopTrayTest {
    @Test
    fun notifierReportsUnavailableWithoutInstalledTray() {
        val controller = DesktopTrayController(
            onShow = {},
            onOpenAgenda = {},
            onToggleFocusPause = {},
            onQuit = {},
        )
        val notifier = TrayDesktopNotifier()
        assertFalse(notifier.notify("Title", "Body", false))
        notifier.controller = controller
        assertFalse(notifier.notify("Title", "Body", true))
    }

    @Test
    fun windowsTrayOnlyRequiresNonHeadlessAwtSupport() {
        assertTrue(
            DesktopTrayController.canUseSystemTray(
                env = mapOf("XDG_CURRENT_DESKTOP" to "GNOME"),
                headless = false,
                awtSupported = true,
                hasXEmbedBridge = { false },
                os = DesktopOs.Windows,
            ),
        )
        assertFalse(
            DesktopTrayController.canUseSystemTray(
                env = emptyMap(),
                headless = true,
                awtSupported = true,
                os = DesktopOs.Windows,
            ),
        )
        assertFalse(
            DesktopTrayController.canUseSystemTray(
                env = emptyMap(),
                headless = false,
                awtSupported = false,
                os = DesktopOs.Windows,
            ),
        )
    }

    @Test
    fun linuxTrayKeepsGnomeXEmbedCheck() {
        assertFalse(
            DesktopTrayController.canUseSystemTray(
                env = mapOf("XDG_CURRENT_DESKTOP" to "GNOME"),
                headless = false,
                awtSupported = true,
                hasXEmbedBridge = { false },
                os = DesktopOs.Linux,
            ),
        )
        assertTrue(
            DesktopTrayController.canUseSystemTray(
                env = mapOf("XDG_CURRENT_DESKTOP" to "GNOME"),
                headless = false,
                awtSupported = true,
                hasXEmbedBridge = { true },
                os = DesktopOs.Linux,
            ),
        )
        assertTrue(
            DesktopTrayController.canUseSystemTray(
                env = mapOf("XDG_CURRENT_DESKTOP" to "KDE"),
                headless = false,
                awtSupported = true,
                hasXEmbedBridge = { false },
                os = DesktopOs.Linux,
            ),
        )
    }
}
