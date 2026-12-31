package com.vabotham.app

import com.vabotham.shared.state.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppPreferencesTest {
    @Test
    fun resolvesLegacyDarkModeAndExplicitThemeMode() {
        val legacyDark = resolvePersistedPrefs(
            themeModeRaw = null,
            legacyDarkMode = true,
            languageTagRaw = null,
        )
        assertEquals(ThemeMode.Dark, legacyDark.themeMode)
        assertNull(legacyDark.languageTag)

        val legacyLight = resolvePersistedPrefs(null, false, null)
        assertEquals(ThemeMode.Light, legacyLight.themeMode)

        val explicit = resolvePersistedPrefs("system", true, "system")
        assertEquals(ThemeMode.System, explicit.themeMode)
        assertNull(explicit.languageTag)

        val chosen = resolvePersistedPrefs("light", true, "pt-BR")
        assertEquals(ThemeMode.Light, chosen.themeMode)
        assertEquals("pt-BR", chosen.languageTag)

        assertNull(resolvePersistedPrefs(null, null, "de").languageTag)
    }

    @Test
    fun normalizesSupportedAndroidLanguageTags() {
        assertEquals("zh-CN", AndroidLocaleManager.normalizeLanguageTag("zh-CN"))
        assertNull(AndroidLocaleManager.normalizeLanguageTag("system"))
        assertNull(AndroidLocaleManager.normalizeLanguageTag("de"))
        assertNull(AndroidLocaleManager.normalizeLanguageTag(null))
        assertEquals("pt-BR", AndroidLocaleManager.parseSupportedTag("de-DE,pt-BR,en-US"))
        assertEquals("ja", AndroidLocaleManager.parseSupportedTag("ja"))
        assertNull(AndroidLocaleManager.parseSupportedTag("fr-CA"))
    }
    @Test
    fun reconcilesExternalPlatformLocaleChangesSafely() {
        // First launch after upgrade: platform has no app locale yet, so stored choice wins.
        assertEquals(
            LocaleReconciliation(adopt = false, languageTag = "fr"),
            AndroidLocaleManager.reconcileBeforeApply(
                platformTag = null,
                authoritativeSystemDefault = true,
                platformSynced = false,
                storedTag = "fr",
            ),
        )
        // OS settings reset to System default after we had synced explicit fr: adopt System.
        assertEquals(
            LocaleReconciliation(adopt = true, languageTag = null),
            AndroidLocaleManager.reconcileBeforeApply(
                platformTag = null,
                authoritativeSystemDefault = true,
                platformSynced = true,
                storedTag = "fr",
            ),
        )
        // OS settings selected a different explicit app language: adopt it.
        assertEquals(
            LocaleReconciliation(adopt = true, languageTag = "fr"),
            AndroidLocaleManager.reconcileBeforeApply(
                platformTag = "fr",
                authoritativeSystemDefault = false,
                platformSynced = true,
                storedTag = "es",
            ),
        )
        assertEquals(
            LocaleReconciliation(adopt = false, languageTag = "fr"),
            AndroidLocaleManager.reconcileBeforeApply(
                platformTag = "fr",
                authoritativeSystemDefault = false,
                platformSynced = true,
                storedTag = "fr",
            ),
        )
        assertEquals(
            LocaleReconciliation(adopt = false, languageTag = null),
            AndroidLocaleManager.reconcileBeforeApply(
                platformTag = null,
                authoritativeSystemDefault = true,
                platformSynced = true,
                storedTag = null,
            ),
        )
    }

}
