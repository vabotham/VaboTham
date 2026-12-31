package com.vabotham.app

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vabotham.shared.i18n.SupportedLocales
import com.vabotham.shared.state.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.kntDataStore by preferencesDataStore(name = "vabotham_prefs")

data class PersistedPrefs(
    val themeMode: ThemeMode = ThemeMode.System,
    val languageTag: String? = null,
)

internal fun resolvePersistedPrefs(
    themeModeRaw: String?,
    legacyDarkMode: Boolean?,
    languageTagRaw: String?,
): PersistedPrefs {
    val mode = themeModeRaw?.let { ThemeMode.fromStorage(it) }
        ?: when (legacyDarkMode) {
            true -> ThemeMode.Dark
            false -> ThemeMode.Light
            null -> ThemeMode.System
        }
    return PersistedPrefs(
        themeMode = mode,
        languageTag = languageTagRaw?.takeIf { SupportedLocales.contains(it) },
    )
}

/** Persists UI preferences across launches (Clerk owns authentication session state). */
class AppPreferences(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE_TAG = stringPreferencesKey("language_tag")
        val LEGACY_DARK_MODE = booleanPreferencesKey("dark_mode")
    }

    val prefsFlow: Flow<PersistedPrefs> = context.kntDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs ->
            resolvePersistedPrefs(
                themeModeRaw = prefs[Keys.THEME_MODE],
                legacyDarkMode = prefs[Keys.LEGACY_DARK_MODE],
                languageTagRaw = prefs[Keys.LANGUAGE_TAG],
            )
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.kntDataStore.edit {
            it[Keys.THEME_MODE] = mode.storageValue
            it.remove(Keys.LEGACY_DARK_MODE)
        }
    }

    suspend fun setLanguageTag(tag: String?) {
        val normalized = tag?.takeIf { SupportedLocales.contains(it) }
        context.kntDataStore.edit {
            it[Keys.LANGUAGE_TAG] = normalized ?: "system"
        }
    }
}
