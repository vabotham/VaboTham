@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.vabotham.web

import com.vabotham.shared.i18n.SupportedLocales
import com.vabotham.shared.state.ThemeMode

/** Non-sensitive browser preferences only; auth tokens stay with Clerk JS. */
class WebPrefs {
    fun loadThemeMode(): ThemeMode = try {
        val siteTheme = when (jsGetPref(KEY_SITE_THEME)?.trim()?.lowercase()) {
            "light" -> ThemeMode.Light
            "dark" -> ThemeMode.Dark
            else -> null
        }
        siteTheme ?: ThemeMode.fromStorage(jsGetPref(KEY_THEME))
    } catch (_: Throwable) {
        ThemeMode.System
    }

    fun saveThemeMode(mode: ThemeMode) {
        try {
            jsSetPref(KEY_THEME, mode.storageValue)
            when (mode) {
                ThemeMode.Light -> jsSetPref(KEY_SITE_THEME, "light")
                ThemeMode.Dark -> jsSetPref(KEY_SITE_THEME, "dark")
                ThemeMode.System -> jsRemovePref(KEY_SITE_THEME)
            }
        } catch (_: Throwable) {
        }
    }

    fun loadLanguageTag(): String? = try {
        jsGetPref(KEY_LANGUAGE)?.takeIf { SupportedLocales.contains(it) }
    } catch (_: Throwable) {
        null
    }

    fun saveLanguageTag(tag: String?) {
        val normalized = tag?.takeIf { SupportedLocales.contains(it) }
        try {
            if (normalized == null) jsRemovePref(KEY_LANGUAGE) else jsSetPref(KEY_LANGUAGE, normalized)
        } catch (_: Throwable) {
        }
    }

    private companion object {
        const val KEY_THEME = "vabotham.theme_mode"
        const val KEY_SITE_THEME = "vabotham-theme"
        const val KEY_LANGUAGE = "vabotham.language_tag"
    }
}
