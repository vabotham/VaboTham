package com.vabotham.shared.platform

import com.vabotham.shared.state.ThemeMode
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopPrefsTest {
    @Test
    fun persistsThemeModeAndLanguageAndMigratesLegacyDarkMode() {
        val dir = Files.createTempDirectory("vabotham-prefs").toFile()
        try {
            val env = mapOf("XDG_CONFIG_HOME" to dir.absolutePath)
            val prefs = DesktopPrefs(env, os = DesktopOs.Linux)
            assertEquals(ThemeMode.System, prefs.loadThemeMode())
            assertNull(prefs.loadLanguageTag())

            prefs.saveThemeMode(ThemeMode.Dark)
            prefs.saveLanguageTag("pt-BR")
            assertEquals(ThemeMode.Dark, prefs.loadThemeMode())
            assertEquals("pt-BR", prefs.loadLanguageTag())

            prefs.saveLanguageTag(null)
            assertNull(prefs.loadLanguageTag())
            prefs.saveThemeMode(ThemeMode.Light)
            assertEquals(ThemeMode.Light, prefs.loadThemeMode())

            val prefsFile = java.io.File(dir, "vabotham/prefs.properties")
            assertTrue(!java.io.File(dir, "vabotham/prefs.properties.tmp").exists())
            prefsFile.writeText("dark_mode=true\n")
            assertEquals(ThemeMode.Dark, prefs.loadThemeMode())
            prefsFile.writeText("dark_mode=false\n")
            assertEquals(ThemeMode.Light, prefs.loadThemeMode())
            prefsFile.writeText("dark_mode=false\ntheme_mode=system\n")
            assertEquals(ThemeMode.System, prefs.loadThemeMode())

            assertTrue(prefs.loadKeepInTrayOnClose())
            assertTrue(!prefs.loadTrayHintShown())
            assertTrue(!prefs.loadConsentPromptSeen())
            assertTrue(!prefs.loadNotificationsEnabled())
            prefs.saveConsentPromptSeen(true)
            prefs.saveNotificationsEnabled(true)
            assertTrue(prefs.loadConsentPromptSeen())
            assertTrue(prefs.loadNotificationsEnabled())
            prefs.saveNotificationsEnabled(false)
            assertTrue(!prefs.loadNotificationsEnabled())
            prefs.saveKeepInTrayOnClose(false)
            prefs.saveTrayHintShown(true)
            assertTrue(!prefs.loadKeepInTrayOnClose())
            assertTrue(prefs.loadTrayHintShown())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun migratesLegacyNotificationConsentOnlyForExistingAppState() {
        val legacyDir = Files.createTempDirectory("vabotham-prefs-legacy").toFile()
        val focusOnlyDir = Files.createTempDirectory("vabotham-prefs-focus").toFile()
        val cacheLegacyConfigDir = Files.createTempDirectory("vabotham-prefs-cachelegacy-config").toFile()
        val cacheLegacyDir = Files.createTempDirectory("vabotham-prefs-cachelegacy").toFile()
        val freshDir = Files.createTempDirectory("vabotham-prefs-fresh").toFile()
        val cacheFreshDir = Files.createTempDirectory("vabotham-prefs-cachefresh").toFile()
        val cacheFreshIsolatedDir = Files.createTempDirectory("vabotham-prefs-cachefresh-isolated").toFile()
        try {
            fun env(config: java.io.File, cache: java.io.File) = mapOf(
                "XDG_CONFIG_HOME" to config.absolutePath,
                "XDG_CACHE_HOME" to cache.absolutePath,
            )

            val legacyFile = java.io.File(legacyDir, "vabotham/prefs.properties")
            legacyFile.parentFile.mkdirs()
            legacyFile.writeText("theme_mode=dark\nlanguage_tag=fr\n")
            val legacy = DesktopPrefs(env(legacyDir, cacheFreshDir), os = DesktopOs.Linux)
            legacy.migrateLegacyNotificationConsentIfNeeded()
            assertTrue(legacy.loadNotificationsEnabled())
            assertFalse(legacy.loadConsentPromptSeen())

            val focusFile = java.io.File(focusOnlyDir, "vabotham/prefs.properties")
            focusFile.parentFile.mkdirs()
            focusFile.writeText("focus_daily_goal_minutes=120\n")
            val focusOnly = DesktopPrefs(env(focusOnlyDir, cacheFreshDir), os = DesktopOs.Linux)
            focusOnly.migrateLegacyNotificationConsentIfNeeded()
            assertTrue(focusOnly.loadNotificationsEnabled())

            java.io.File(cacheLegacyDir, "vabotham/diagnostics/state.json").apply {
                parentFile.mkdirs()
                writeText("{}")
            }
            val cacheLegacy = DesktopPrefs(env(cacheLegacyConfigDir, cacheLegacyDir), os = DesktopOs.Linux)
            cacheLegacy.migrateLegacyNotificationConsentIfNeeded()
            assertTrue(cacheLegacy.loadNotificationsEnabled())

            val fresh = DesktopPrefs(env(freshDir, cacheFreshIsolatedDir), os = DesktopOs.Linux)
            fresh.migrateLegacyNotificationConsentIfNeeded()
            assertFalse(fresh.loadNotificationsEnabled())

            legacy.saveNotificationsEnabled(false)
            legacy.migrateLegacyNotificationConsentIfNeeded()
            assertFalse(legacy.loadNotificationsEnabled())
        } finally {
            listOf(
                legacyDir,
                focusOnlyDir,
                cacheLegacyConfigDir,
                cacheLegacyDir,
                freshDir,
                cacheFreshDir,
                cacheFreshIsolatedDir,
            ).forEach { it.deleteRecursively() }
        }
    }

    @Test
    fun accountOwnerBindingResetsConsentOnSwitch() {
        val dir = Files.createTempDirectory("vabotham-prefs-owner").toFile()
        val cacheDir = Files.createTempDirectory("vabotham-prefs-owner-cache").toFile()
        try {
            val prefs = DesktopPrefs(
                mapOf(
                    "XDG_CONFIG_HOME" to dir.absolutePath,
                    "XDG_CACHE_HOME" to cacheDir.absolutePath,
                ),
                os = DesktopOs.Linux,
            )
            prefs.migrateLegacyNotificationConsentIfNeeded()
            prefs.saveConsentPromptSeen(true)
            prefs.saveNotificationsEnabled(true)

            assertFalse(prefs.bindConsentOwner("owner-a"))
            assertTrue(prefs.loadConsentPromptSeen())
            assertTrue(prefs.loadNotificationsEnabled())

            assertFalse(prefs.bindConsentOwner("owner-a"))
            assertTrue(prefs.loadConsentPromptSeen())

            assertTrue(prefs.bindConsentOwner("owner-b"))
            assertFalse(prefs.loadConsentPromptSeen())
            assertFalse(prefs.loadNotificationsEnabled())
        } finally {
            dir.deleteRecursively()
            cacheDir.deleteRecursively()
        }
    }
}
