package com.vabotham.desktop

import com.vabotham.core.FocusState
import com.vabotham.core.FocusTimerMachine
import com.vabotham.shared.i18n.TrayCopy
import com.vabotham.shared.platform.DesktopOs
import java.awt.Color
import java.awt.GradientPaint
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BaseMultiResolutionImage
import java.awt.image.BufferedImage
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

internal data class DesktopTraySnapshot(
    val signedIn: Boolean,
    val agendaDueCount: Int,
    val focusState: FocusState,
    val focusRemainingSeconds: Int,
    val copy: TrayCopy,
)

/**
 * System tray integration backed by AWT SystemTray. Linux checks XEmbed/GNOME compatibility
 * (auto-disabling close-to-tray without a bridge); Windows requires only a supported non-headless
 * AWT tray. All tray mutations and dedupe state run strictly on the EDT.
 */
internal class DesktopTrayController(
    private val onShow: () -> Unit,
    private val onOpenAgenda: () -> Unit,
    private val onToggleFocusPause: () -> Unit,
    private val onQuit: () -> Unit,
) {
    @Volatile
    var isAvailable: Boolean = false
        private set

    @Volatile
    private var tray: SystemTray? = null

    @Volatile
    private var icon: TrayIcon? = null

    // EDT-only state.
    private var lastFocusActiveIcon: Boolean? = null
    private var lastMenuSignature: String? = null

    fun installOnEdt(initial: DesktopTraySnapshot, hostSupported: Boolean, onInstalled: (Boolean) -> Unit) {
        if (!hostSupported) {
            isAvailable = false
            onInstalled(false)
            return
        }
        val installBlock = Runnable {
            if (icon != null) {
                isAvailable = true
                onInstalled(true)
                return@Runnable
            }
            val ok = try {
                val systemTray = SystemTray.getSystemTray()
                val menu = PopupMenu()
                val trayIcon = TrayIcon(renderTrayIconImage(activeFocus = false), initial.copy.appName, menu).apply {
                    isImageAutoSize = true
                    addActionListener { onShow() }
                }
                systemTray.add(trayIcon)
                tray = systemTray
                icon = trayIcon
                lastFocusActiveIcon = false
                lastMenuSignature = null
                isAvailable = true
                applyOnEdt(trayIcon, initial)
                true
            } catch (_: Throwable) {
                isAvailable = false
                tray = null
                icon = null
                lastFocusActiveIcon = null
                lastMenuSignature = null
                false
            }
            onInstalled(ok)
        }
        if (SwingUtilities.isEventDispatchThread()) installBlock.run() else SwingUtilities.invokeLater(installBlock)
    }

    fun update(snapshot: DesktopTraySnapshot) {
        val trayIcon = icon ?: return
        val applyBlock = Runnable {
            if (icon !== trayIcon) return@Runnable
            applyOnEdt(trayIcon, snapshot)
        }
        if (SwingUtilities.isEventDispatchThread()) applyBlock.run() else SwingUtilities.invokeLater(applyBlock)
    }

    private fun applyOnEdt(trayIcon: TrayIcon, snapshot: DesktopTraySnapshot) {
        val focusRunning = snapshot.signedIn && snapshot.focusState == FocusState.Running
        val focusPaused = snapshot.signedIn && snapshot.focusState == FocusState.Paused
        val showFocus = focusRunning || focusPaused
        val mmss = FocusTimerMachine.formatMmSs(snapshot.focusRemainingSeconds)
        val sig = listOf(
            snapshot.signedIn,
            snapshot.agendaDueCount,
            snapshot.focusState.name,
            if (showFocus) mmss else "",
            snapshot.copy.appName,
            snapshot.copy.show,
            snapshot.copy.agendaLabel(snapshot.agendaDueCount),
            snapshot.copy.focusLabel(mmss),
            snapshot.copy.focusPause,
            snapshot.copy.focusResume,
            snapshot.copy.quit,
        ).joinToString("|")
        if (sig == lastMenuSignature && lastFocusActiveIcon == focusRunning) return

        try {
            trayIcon.toolTip = if (showFocus) {
                "${snapshot.copy.appName} — ${snapshot.copy.focusLabel(mmss)}"
            } else {
                snapshot.copy.appName
            }
            if (lastFocusActiveIcon != focusRunning) {
                trayIcon.image = renderTrayIconImage(activeFocus = focusRunning)
            }
            val menu = trayIcon.popupMenu ?: PopupMenu().also { trayIcon.popupMenu = it }
            menu.removeAll()
            menu.add(MenuItem(snapshot.copy.show).apply { addActionListener { onShow() } })
            if (snapshot.signedIn) {
                menu.add(
                    MenuItem(snapshot.copy.agendaLabel(snapshot.agendaDueCount)).apply {
                        addActionListener { onOpenAgenda() }
                    },
                )
                if (showFocus) {
                    menu.addSeparator()
                    menu.add(MenuItem(snapshot.copy.focusLabel(mmss)).apply { isEnabled = false })
                    val toggleLabel = if (focusRunning) snapshot.copy.focusPause else snapshot.copy.focusResume
                    menu.add(MenuItem(toggleLabel).apply { addActionListener { onToggleFocusPause() } })
                }
            }
            menu.addSeparator()
            menu.add(MenuItem(snapshot.copy.quit).apply { addActionListener { onQuit() } })
            // Commit dedupe markers only after applying successfully on EDT.
            lastFocusActiveIcon = focusRunning
            lastMenuSignature = sig
        } catch (_: Throwable) {
        }
    }

    fun showNotification(title: String, body: String, critical: Boolean): Boolean {
        if (!isAvailable) return false
        val trayIcon = icon ?: return false
        val delivered = AtomicBoolean(false)
        val block = Runnable {
            try {
                trayIcon.displayMessage(
                    title,
                    body,
                    if (critical) TrayIcon.MessageType.WARNING else TrayIcon.MessageType.INFO,
                )
                delivered.set(true)
            } catch (_: Throwable) {
            }
        }
        return try {
            if (SwingUtilities.isEventDispatchThread()) {
                block.run()
            } else {
                SwingUtilities.invokeAndWait(block)
            }
            delivered.get()
        } catch (_: Throwable) {
            false
        }
    }

    fun dispose() {
        val removeBlock = Runnable {
            val t = tray
            val i = icon
            tray = null
            icon = null
            isAvailable = false
            lastMenuSignature = null
            lastFocusActiveIcon = null
            if (t != null && i != null) {
                try {
                    t.remove(i)
                } catch (_: Throwable) {
                }
            }
        }
        if (SwingUtilities.isEventDispatchThread()) {
            removeBlock.run()
        } else {
            SwingUtilities.invokeLater(removeBlock)
        }
    }

    companion object {
        /** Safe to call off-EDT. Checks headless, AWT tray support, and Linux GNOME XEmbed compatibility. */
        internal fun canUseSystemTray(
            env: Map<String, String> = System.getenv(),
            headless: Boolean = GraphicsEnvironment.isHeadless(),
            awtSupported: Boolean = try { SystemTray.isSupported() } catch (_: Throwable) { false },
            hasXEmbedBridge: () -> Boolean = ::detectXEmbedBridge,
            os: DesktopOs = DesktopOs.detect(),
        ): Boolean {
            if (headless || !awtSupported) return false
            if (os == DesktopOs.Windows) return true
            val desktop = listOf(env["XDG_CURRENT_DESKTOP"], env["DESKTOP_SESSION"])
                .filterNotNull()
                .joinToString(":")
                .uppercase()
            if (desktop.contains("GNOME")) {
                return hasXEmbedBridge()
            }
            return true
        }

        private fun detectXEmbedBridge(): Boolean =
            isProcessRunning("xembedsniproxy") || isProcessRunning("snixembed")

        private fun isProcessRunning(name: String): Boolean = try {
            val process = ProcessBuilder("pgrep", "-x", name).redirectErrorStream(true).start()
            val finished = process.waitFor(1, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                process.waitFor(1, TimeUnit.SECONDS)
                false
            } else {
                process.inputStream.close()
                process.exitValue() == 0
            }
        } catch (_: Exception) {
            false
        }

        private val trayIconSizes = listOf(16, 20, 24, 32, 40, 48, 64)

        private fun renderTrayIconImage(activeFocus: Boolean): Image {
            val images = trayIconSizes.map { size -> renderTrayIcon(activeFocus, size) }
            return BaseMultiResolutionImage(*images.toTypedArray())
        }

        internal fun renderTrayIcon(activeFocus: Boolean, size: Int = 32): BufferedImage {
            val s = size / 512.0
            val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.paint = GradientPaint(
                    0f, 0f, Color(0x63, 0x66, 0xF1),
                    size.toFloat(), size.toFloat(), Color(0x4F, 0x46, 0xE5),
                )
                g.fill(RoundRectangle2D.Double(0.0, 0.0, size.toDouble(), size.toDouble(), 112.0 * s, 112.0 * s))

                val rightArm = Path2D.Double().apply {
                    moveTo(240.25 * s, 327.11 * s)
                    lineTo(336.0 * s, 116.0 * s)
                    lineTo(402.0 * s, 116.0 * s)
                    quadTo(414.0 * s, 116.0 * s, 409.63 * s, 132.92 * s)
                    lineTo(293.90 * s, 390.10 * s)
                    quadTo(290.0 * s, 396.0 * s, 284.78 * s, 396.0 * s)
                    lineTo(271.25 * s, 396.0 * s)
                    closePath()
                }
                val foldSeam = Path2D.Double().apply {
                    moveTo(240.25 * s, 327.11 * s)
                    lineTo(250.25 * s, 304.89 * s)
                    lineTo(291.25 * s, 396.0 * s)
                    lineTo(271.25 * s, 396.0 * s)
                    closePath()
                }
                val leftArm = Path2D.Double().apply {
                    moveTo(102.37 * s, 202.92 * s)
                    quadTo(98.0 * s, 186.0 * s, 113.31 * s, 186.0 * s)
                    lineTo(168.99 * s, 186.0 * s)
                    quadTo(176.0 * s, 186.0 * s, 179.93 * s, 193.08 * s)
                    lineTo(271.25 * s, 396.0 * s)
                    lineTo(197.01 * s, 396.0 * s)
                    quadTo(190.0 * s, 396.0 * s, 186.07 * s, 388.92 * s)
                    closePath()
                }
                g.color = Color.WHITE
                g.fill(rightArm)
                g.color = Color(0xC7, 0xD2, 0xFE)
                g.fill(foldSeam)
                g.color = Color.WHITE
                g.fill(leftArm)

                if (activeFocus) {
                    g.color = Color(0x10, 0xB9, 0x81)
                    g.fillOval(21, 21, 10, 10)
                    g.color = Color.WHITE
                    g.drawOval(21, 21, 10, 10)
                }
            } finally {
                g.dispose()
            }
            return img
        }
    }
}
