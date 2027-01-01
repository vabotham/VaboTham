package com.vabotham.shared.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import com.vabotham.shared.platform.DesktopOs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

private const val SPI_GETCLIENTAREAANIMATION = 0x1042

private fun readOverride(): Boolean? {
    val override = System.getProperty("vabotham.reducedMotion") ?: System.getenv("VABOTHAM_REDUCED_MOTION")
    if (override.isNullOrBlank()) return null
    return override.equals("true", ignoreCase = true) || override == "1" || override.equals("yes", ignoreCase = true)
}

internal fun parseGsettingsBoolean(raw: String): Boolean? = when (raw.trim().lowercase()) {
    "true" -> true
    "false" -> false
    else -> null
}

internal fun reducedMotionFromGsettingsEnabled(enabled: Boolean?): Boolean =
    enabled?.let { !it } ?: false

/** Windows reports whether client-area animations are enabled; reduced motion is the inverse. */
internal fun reducedMotionFromWindowsEnabled(enabled: Boolean?): Boolean =
    enabled?.let { !it } ?: false

private interface User32 : StdCallLibrary {
    fun SystemParametersInfoW(uiAction: Int, uiParam: Int, pvParam: Pointer, fWinIni: Int): Boolean
}

private object User32Holder {
    val api: User32 by lazy {
        Native.load("user32", User32::class.java, W32APIOptions.DEFAULT_OPTIONS)
    }
}

internal fun readWindowsAnimationsEnabled(): Boolean? = try {
    val memory = Memory(4)
    memory.setInt(0, 0)
    if (User32Holder.api.SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, memory, 0)) {
        memory.getInt(0) != 0
    } else {
        null
    }
} catch (_: Throwable) {
    null
}

private fun readGsettingsEnabled(): Boolean? {
    return try {
        val process = ProcessBuilder("gsettings", "get", "org.gnome.desktop.interface", "enable-animations")
            .redirectErrorStream(true)
            .start()
        try {
            if (!process.waitFor(600, TimeUnit.MILLISECONDS)) {
                null
            } else {
                process.inputStream.bufferedReader().use { parseGsettingsBoolean(it.readText()) }
            }
        } finally {
            if (process.isAlive) process.destroyForcibly()
            try { process.inputStream.close() } catch (_: Throwable) {}
            try { process.errorStream?.close() } catch (_: Throwable) {}
            try { process.outputStream.close() } catch (_: Throwable) {}
        }
    } catch (_: Throwable) {
        null
    }
}

internal fun desktopReducedMotion(
    os: DesktopOs,
    overrideValue: Boolean? = readOverride(),
    windowsEnabled: () -> Boolean? = ::readWindowsAnimationsEnabled,
    gsettingsEnabled: () -> Boolean? = ::readGsettingsEnabled,
): Boolean {
    if (overrideValue != null) return overrideValue
    return when (os) {
        DesktopOs.Windows -> reducedMotionFromWindowsEnabled(windowsEnabled())
        DesktopOs.Linux -> reducedMotionFromGsettingsEnabled(gsettingsEnabled())
    }
}

private fun readDesktopReducedMotion(os: DesktopOs = DesktopOs.detect()): Boolean =
    desktopReducedMotion(os)

private fun cleanupMonitorProcess(monitor: Process) {
    try { monitor.destroyForcibly() } catch (_: Throwable) {}
    try { monitor.outputStream.close() } catch (_: Throwable) {}
    try { monitor.inputStream.close() } catch (_: Throwable) {}
    try { monitor.errorStream?.close() } catch (_: Throwable) {}
    try { monitor.waitFor(500, TimeUnit.MILLISECONDS) } catch (_: Throwable) {}
}

@Composable
actual fun platformReducedMotion(): Boolean {
    val override = remember { readOverride() }
    if (override != null) return override
    val os = remember { DesktopOs.detect() }
    if (os != DesktopOs.Linux && os != DesktopOs.Windows) return false
    val state = produceState(initialValue = false) {
        value = withContext(Dispatchers.IO) { readDesktopReducedMotion(os) }
        if (os != DesktopOs.Linux) return@produceState
        var startedMonitor: Process? = null
        val monitor = try {
            withContext(Dispatchers.IO) {
                runCatching {
                    ProcessBuilder("gsettings", "monitor", "org.gnome.desktop.interface", "enable-animations")
                        .redirectErrorStream(true)
                        .start()
                }.getOrNull()?.also { startedMonitor = it }
            }
        } catch (ce: CancellationException) {
            startedMonitor?.let { cleanupMonitorProcess(it) }
            throw ce
        } ?: return@produceState
        launch(Dispatchers.IO) {
            try {
                monitor.inputStream.bufferedReader().use { reader ->
                    while (isActive) {
                        val line = reader.readLine() ?: break
                        if (line.contains("enable-animations")) {
                            parseGsettingsBoolean(line.substringAfter(':', ""))?.let { enabled ->
                                value = reducedMotionFromGsettingsEnabled(enabled)
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
            } finally {
                cleanupMonitorProcess(monitor)
            }
        }
        awaitDispose { cleanupMonitorProcess(monitor) }
    }
    return state.value
}
