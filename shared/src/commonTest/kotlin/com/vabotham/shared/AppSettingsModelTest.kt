package com.vabotham.shared

import com.vabotham.shared.i18n.SupportedLocales
import com.vabotham.shared.state.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppSettingsModelTest {
    @Test
    fun supportedLocalesIncludeExactlyNineNativeLocales() {
        assertEquals(9, SupportedLocales.all.size)
        assertEquals(
            listOf("en", "es", "zh-CN", "hi", "fr", "pt-BR", "th", "bn", "ja"),
            SupportedLocales.all.map { it.tag },
        )
        assertTrue(SupportedLocales.contains("pt-BR"))
        assertFalse(SupportedLocales.contains("de"))
        assertFalse(SupportedLocales.contains(null))
    }

    @Test
    fun themeModeParsesStorageAndResolvesDarkness() {
        assertEquals(ThemeMode.System, ThemeMode.fromStorage(null))
        assertEquals(ThemeMode.System, ThemeMode.fromStorage("unknown"))
        assertEquals(ThemeMode.Light, ThemeMode.fromStorage("light"))
        assertEquals(ThemeMode.Dark, ThemeMode.fromStorage("DARK"))
        assertTrue(ThemeMode.System.isDark(systemDark = true))
        assertFalse(ThemeMode.System.isDark(systemDark = false))
        assertFalse(ThemeMode.Light.isDark(systemDark = true))
        assertTrue(ThemeMode.Dark.isDark(systemDark = false))
    }
}
