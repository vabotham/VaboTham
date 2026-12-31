package com.vabotham.shared.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

private fun readOverride(): Boolean? {
    val override = System.getProperty("vabotham.reducedMotion") ?: System.getenv("VABOTHAM_REDUCED_MOTION")
    if (override.isNullOrBlank()) return null
    return override.equals("true", ignoreCase = true) || override == "1" || override.equals("yes", ignoreCase = true)
}

private fun isLinux(): Boolean =
    System.getProperty("os.name").orEmpty().contains("Linux", ignoreCase = true)

internal fun parseGsettingsBoolean(raw: String): Boolean? = when (raw.trim().lowercase()) {
    "true" -> true
    "false" -> false
    else -> null
}

internal fun reducedMotionFromGsettingsEnabled(enabled: Boolean?): Boolean =
    enabled?.let { !it } ?: false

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

private fun cleanupMonitorProcess(monitor: Process) {
    try { monitor.destroyForcibly() } catch (_: Throwable) {}
    try { monitor.outputStream.close() } catch (_: Throwable) {}
    try { monitor.inputStream.close() } catch (_: Throwable) {}
    try { monitor.errorStream?.close() } catch (_: Throwable) {}
    try { monitor.waitFor(500, TimeUnit.MILLISECONDS) } catch (_: Throwable) {}
}

private fun readDesktopReducedMotion(): Boolean {
    readOverride()?.let { return it }
    if (!isLinux()) return false
    return reducedMotionFromGsettingsEnabled(readGsettingsEnabled())
}

@Composable
actual fun platformReducedMotion(): Boolean {
    val override = remember { readOverride() }
    if (override != null) return override
    if (!isLinux()) return false
    val state = produceState(initialValue = false) {
        value = withContext(Dispatchers.IO) { readDesktopReducedMotion() }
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
