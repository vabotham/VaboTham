package com.vabotham.shared.platform

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DesktopEnvironmentTest {
    @Test
    fun detectsWindowsAndDefaultsOtherOsNamesToLinux() {
        assertEquals(DesktopOs.Windows, DesktopOs.detect("Windows 11"))
        assertEquals(DesktopOs.Windows, DesktopOs.detect("windows 10"))
        assertEquals(DesktopOs.Linux, DesktopOs.detect("Linux"))
        assertEquals(DesktopOs.Linux, DesktopOs.detect("Mac OS X"))
    }

    @Test
    fun resolvesWindowsPathsFromAppDataAndLocalAppData() {
        val appData = File(Files.createTempDirectory("vabotham-appdata").toFile(), "Roaming")
        val localAppData = File(Files.createTempDirectory("vabotham-localappdata").toFile(), "Local")
        val paths = DesktopPaths(
            os = DesktopOs.Windows,
            env = mapOf("APPDATA" to appData.absolutePath, "LOCALAPPDATA" to localAppData.absolutePath),
            userHome = "/home/ignored",
        )
        try {
            assertEquals(File(appData, "VaboTham/config.env"), paths.configFile)
            assertEquals(File(appData, "VaboTham/prefs.properties"), paths.prefsFile)
            assertEquals(File(localAppData, "VaboThamData/cache"), paths.workspaceCacheDir)
            assertEquals(File(localAppData, "VaboThamData/logs/app.log"), paths.logFile)
            assertEquals(File(localAppData, "VaboThamData/diagnostics/state.json"), paths.diagnosticsStateFile)
            assertEquals(File(localAppData, "VaboThamData/pkce-pending.properties"), paths.pkcePendingFile)
            assertEquals(File(localAppData, "VaboThamData/single-instance.lock"), paths.singleInstanceLockFile)
            assertEquals(File(localAppData, "VaboThamData/single-instance.state"), paths.singleInstanceStateFile)
            assertEquals(File(localAppData, "VaboTham"), paths.legacyWindowsDataDir)
        } finally {
            appData.parentFile.deleteRecursively()
            localAppData.parentFile.deleteRecursively()
        }
    }

    @Test
    fun resolvesWindowsFallbackToUserHomeWhenEnvBlank() {
        val home = Files.createTempDirectory("vabotham-win-home").toFile()
        try {
            val paths = DesktopPaths(
                os = DesktopOs.Windows,
                env = emptyMap(),
                userHome = home.absolutePath,
            )
            assertEquals(File(home, "VaboTham/config.env"), paths.configFile)
            assertEquals(File(home, "VaboThamData/cache"), paths.workspaceCacheDir)
            assertEquals(File(home, "VaboThamData/pkce-pending.properties"), paths.pkcePendingFile)
        } finally {
            home.deleteRecursively()
        }
    }

    @Test
    fun preservesLinuxXdgPathsIncludingPendingStateDirectory() {
        val home = Files.createTempDirectory("vabotham-linux-home").toFile()
        val config = Files.createTempDirectory("vabotham-linux-config").toFile()
        val cache = Files.createTempDirectory("vabotham-linux-cache").toFile()
        val state = Files.createTempDirectory("vabotham-linux-state").toFile()
        val runtime = Files.createTempDirectory("vabotham-linux-runtime").toFile()
        try {
            val paths = DesktopPaths(
                os = DesktopOs.Linux,
                env = mapOf(
                    "HOME" to home.absolutePath,
                    "XDG_CONFIG_HOME" to config.absolutePath,
                    "XDG_CACHE_HOME" to cache.absolutePath,
                    "XDG_STATE_HOME" to state.absolutePath,
                    "XDG_RUNTIME_DIR" to runtime.absolutePath,
                ),
            )
            assertEquals(File(config, "vabotham/config.env"), paths.configFile)
            assertEquals(File(config, "vabotham/prefs.properties"), paths.prefsFile)
            assertEquals(File(cache, "vabotham/cache"), paths.workspaceCacheDir)
            assertEquals(File(cache, "vabotham/logs/app.log"), paths.logFile)
            assertEquals(File(cache, "vabotham/diagnostics/state.json"), paths.diagnosticsStateFile)
            assertEquals(File(state, "vabotham/pkce-pending.properties"), paths.pkcePendingFile)
            assertEquals(File(runtime, "vabotham/single-instance.sock"), paths.singleInstanceSocketFile)
            assertEquals(null, paths.legacyWindowsDataDir)
        } finally {
            listOf(home, config, cache, state, runtime).forEach { it.deleteRecursively() }
        }
    }

    @Test
    fun configAndPrefsUseWindowsPathsAndHint() {
        val dir = Files.createTempDirectory("vabotham-win-config").toFile()
        val userHome = Files.createTempDirectory("vabotham-win-config-home").toFile()
        try {
            val env = mapOf("APPDATA" to dir.absolutePath)
            val err = assertFailsWith<IllegalStateException> {
                DesktopConfig.load(env = env, os = DesktopOs.Windows, userHome = userHome.absolutePath)
            }
            assertTrue(err.message.orEmpty().contains("VaboTham"), err.message)
            assertTrue(err.message.orEmpty().contains("config.env"), err.message)

            val cfgDir = File(dir, "VaboTham").apply { mkdirs() }
            File(cfgDir, "config.env").writeText(
                "VABOTHAM_SERVER_URL=https://api.example.test\nCLERK_ISSUER=https://clerk.example.test\nCLERK_CLIENT_ID=win-client\n",
            )
            val cfg = DesktopConfig.load(env = env, os = DesktopOs.Windows, userHome = userHome.absolutePath)
            assertEquals("https://api.example.test", cfg.serverUrl)
            assertEquals("win-client", cfg.clerkClientId)

            val prefs = DesktopPrefs(env = env, os = DesktopOs.Windows, userHome = userHome.absolutePath)
            prefs.saveThemeMode(com.vabotham.shared.state.ThemeMode.Dark)
            assertTrue(File(cfgDir, "prefs.properties").isFile)
        } finally {
            dir.deleteRecursively()
            userHome.deleteRecursively()
        }
    }

    @Test
    fun linuxUsesHomeEnvWhenXdgOverridesAreMissingAndHomeCacheForRuntime() {
        val envHome = Files.createTempDirectory("vabotham-linux-env-home").toFile()
        val otherHome = Files.createTempDirectory("vabotham-linux-other-home").toFile()
        val cacheOverride = Files.createTempDirectory("vabotham-linux-cache-override").toFile()
        try {
            val paths = DesktopPaths(
                os = DesktopOs.Linux,
                env = mapOf(
                    "HOME" to envHome.absolutePath,
                    "XDG_CACHE_HOME" to cacheOverride.absolutePath,
                ),
                userHome = otherHome.absolutePath,
            )
            assertEquals(File(envHome, ".config/vabotham/config.env"), paths.configFile)
            assertEquals(File(envHome, ".config/vabotham/prefs.properties"), paths.prefsFile)
            assertEquals(File(envHome, ".local/state/vabotham/pkce-pending.properties"), paths.pkcePendingFile)
            assertEquals(File(cacheOverride, "vabotham/cache"), paths.workspaceCacheDir)
            assertEquals(File(cacheOverride, "vabotham/logs/app.log"), paths.logFile)
            // Runtime fallback preserves Linux behavior: XDG_RUNTIME_DIR -> $HOME/.cache (not XDG_CACHE_HOME).
            assertEquals(File(envHome, ".cache/vabotham/single-instance.sock"), paths.singleInstanceSocketFile)
        } finally {
            listOf(envHome, otherHome, cacheOverride).forEach { it.deleteRecursively() }
        }
    }
}