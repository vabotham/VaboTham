package com.vabotham.shared.platform

import java.io.File

/** Desktop operating systems supported by the single JVM desktop target. */
enum class DesktopOs {
    Linux,
    Windows;

    companion object {
        fun detect(osName: String = System.getProperty("os.name", "")): DesktopOs =
            if (osName.trim().startsWith("windows", ignoreCase = true)) Windows else Linux
    }
}

/**
 * Resolves desktop config, preference, cache, diagnostics, and runtime paths for the selected OS.
 * Pure helpers accept the OS/environment/user home explicitly so tests never depend on host env.
 */
class DesktopPaths(
    val os: DesktopOs = DesktopOs.detect(),
    env: Map<String, String> = System.getenv(),
    userHome: String = System.getProperty("user.home", ""),
    tmpDir: String = System.getProperty("java.io.tmpdir", ""),
) {
    private val userHomeValue: String = userHome.trim()
    private val linuxHome: String = env["HOME"]?.takeIf { it.isNotBlank() }?.trim() ?: userHomeValue
    private val tmp: String = tmpDir.trim().ifEmpty { "." }

    val configDir: File
    val configFile: File
    val prefsFile: File
    val cacheRootDir: File
    val legacyWindowsDataDir: File?
    val workspaceCacheDir: File
    val logsDir: File
    val logFile: File
    val diagnosticsDir: File
    val diagnosticsStateFile: File
    val stateDir: File
    val pkcePendingFile: File
    val runtimeDir: File
    val singleInstanceLockFile: File
    val singleInstanceStateFile: File
    val singleInstanceSocketFile: File

    init {
        when (os) {
            DesktopOs.Linux -> {
                val configBase = env["XDG_CONFIG_HOME"]?.takeIf { it.isNotBlank() }
                    ?: (if (linuxHome.isNotEmpty()) File(linuxHome, ".config").path else tmp)
                val cacheBase = env["XDG_CACHE_HOME"]?.takeIf { it.isNotBlank() }
                    ?: (if (linuxHome.isNotEmpty()) File(linuxHome, ".cache").path else tmp)
                val stateBase = env["XDG_STATE_HOME"]?.takeIf { it.isNotBlank() }
                    ?: (if (linuxHome.isNotEmpty()) File(linuxHome, ".local/state").path else tmp)
                val runtimeBase = env["XDG_RUNTIME_DIR"]?.takeIf { it.isNotBlank() }
                    ?: (if (linuxHome.isNotEmpty()) File(linuxHome, ".cache").path else tmp)
                configDir = File(configBase, "vabotham")
                cacheRootDir = File(cacheBase, "vabotham")
                legacyWindowsDataDir = null
                stateDir = File(stateBase, "vabotham")
                runtimeDir = File(runtimeBase, "vabotham")
            }
            DesktopOs.Windows -> {
                val configBase = env["APPDATA"]?.takeIf { it.isNotBlank() }
                    ?: userHomeValue.ifEmpty { tmp }
                val localBase = env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() }
                    ?: userHomeValue.ifEmpty { tmp }
                configDir = File(configBase, "VaboTham")
                // jpackage per-user installs into %LOCALAPPDATA%\VaboTham; keep user data in a sibling root.
                cacheRootDir = File(localBase, "VaboThamData")
                legacyWindowsDataDir = File(localBase, "VaboTham")
                stateDir = cacheRootDir
                runtimeDir = cacheRootDir
            }
        }
        configFile = File(configDir, "config.env")
        prefsFile = File(configDir, "prefs.properties")
        workspaceCacheDir = File(cacheRootDir, "cache")
        logsDir = File(cacheRootDir, "logs")
        logFile = File(logsDir, "app.log")
        diagnosticsDir = File(cacheRootDir, "diagnostics")
        diagnosticsStateFile = File(diagnosticsDir, "state.json")
        pkcePendingFile = File(stateDir, "pkce-pending.properties")
        singleInstanceLockFile = File(runtimeDir, "single-instance.lock")
        singleInstanceStateFile = File(runtimeDir, "single-instance.state")
        singleInstanceSocketFile = File(runtimeDir, "single-instance.sock")
    }
}
