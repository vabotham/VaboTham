package com.vabotham.app

import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.vabotham.shared.i18n.SupportedLocales
import java.util.Locale

data class PlatformLocaleObservation(
    val explicitTag: String?,
    val authoritativeSystemDefault: Boolean,
)

data class LocaleReconciliation(
    val adopt: Boolean,
    val languageTag: String?,
)

/** Applies the persisted per-app locale both to Compose resources and Android's locale config. */
object AndroidLocaleManager {
    private const val PREFS = "vabotham_locale"
    private const val KEY_LANGUAGE_TAG = "language_tag"
    private const val KEY_PLATFORM_SYNCED = "platform_locale_synced"

    fun normalizeLanguageTag(tag: String?): String? = tag?.takeIf { SupportedLocales.contains(it) }

    /** Parses a comma-separated platform locale list, returning the first supported tag. */
    fun parseSupportedTag(tags: String?): String? = tags
        ?.split(',')
        ?.asSequence()
        ?.map { it.trim() }
        ?.firstOrNull { SupportedLocales.contains(it) }

    /** Reads the real system locale (not our process override) so "System default" stays fresh. */
    fun systemLocaleTag(): String = try {
        val locales = Resources.getSystem().configuration.locales
        if (!locales.isEmpty) locales[0].toLanguageTag() else Locale.getDefault().toLanguageTag()
    } catch (_: Throwable) {
        try {
            Locale.getDefault().toLanguageTag()
        } catch (_: Throwable) {
            "en"
        }
    }

    fun persistSelection(context: Context, languageTag: String?) {
        val normalized = normalizeLanguageTag(languageTag)
        try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LANGUAGE_TAG, normalized ?: "system")
                .commit()
        } catch (_: Throwable) {
        }
    }

    fun isPlatformLocaleSynced(context: Context): Boolean = try {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_PLATFORM_SYNCED, false)
    } catch (_: Throwable) {
        false
    }

    private fun setPlatformLocaleSynced(context: Context, synced: Boolean) {
        try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PLATFORM_SYNCED, synced)
                .commit()
        } catch (_: Throwable) {
        }
    }

    private fun storedMirrorLanguageRaw(context: Context): String? = try {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LANGUAGE_TAG, null)
    } catch (_: Throwable) {
        null
    }

    private fun storedMirrorLanguageTag(context: Context): String? =
        normalizeLanguageTag(storedMirrorLanguageRaw(context))

    /**
     * Observes the platform per-app locale. On API 33+ an empty LocaleManager list is an
     * authoritative System-default selection; on older APIs AppCompat does not expose that signal.
     */
    fun observePlatformLocale(context: Context): PlatformLocaleObservation {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val manager = context.applicationContext.getSystemService(LocaleManager::class.java)
                val locales = manager?.applicationLocales
                if (locales != null) {
                    if (locales.isEmpty) {
                        return PlatformLocaleObservation(explicitTag = null, authoritativeSystemDefault = true)
                    }
                    for (i in 0 until locales.size()) {
                        val tag = normalizeLanguageTag(locales.get(i).toLanguageTag())
                        if (tag != null) return PlatformLocaleObservation(tag, authoritativeSystemDefault = false)
                    }
                    return PlatformLocaleObservation(explicitTag = null, authoritativeSystemDefault = false)
                }
            } catch (_: Throwable) {
            }
        }
        return PlatformLocaleObservation(
            explicitTag = currentAppLocaleTag(),
            authoritativeSystemDefault = false,
        )
    }

    /** Decides whether an external platform locale change should replace the stored preference. */
    fun reconcileBeforeApply(
        platformTag: String?,
        authoritativeSystemDefault: Boolean,
        platformSynced: Boolean,
        storedTag: String?,
    ): LocaleReconciliation {
        val stored = normalizeLanguageTag(storedTag)
        val normalizedPlatform = normalizeLanguageTag(platformTag)
        if (authoritativeSystemDefault && platformSynced && stored != null) {
            return LocaleReconciliation(adopt = true, languageTag = null)
        }
        if (normalizedPlatform != null && !normalizedPlatform.equals(stored, ignoreCase = true)) {
            return LocaleReconciliation(adopt = true, languageTag = normalizedPlatform)
        }
        return LocaleReconciliation(adopt = false, languageTag = stored)
    }

    /** Resolves the selected app language without Activity/Compose; used by background receivers. */
    fun storedLanguageTag(context: Context): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val synced = isPlatformLocaleSynced(context)
                if (!synced) {
                    val mirrorRaw = storedMirrorLanguageRaw(context)
                    if (mirrorRaw != null) {
                        // Explicit "system" (normalizes to null) must not fall through to a stale
                        // platform explicit locale while the platform sync flag is pending/failed.
                        return normalizeLanguageTag(mirrorRaw)
                    }
                }
                val manager = context.applicationContext.getSystemService(LocaleManager::class.java)
                val locales = manager?.applicationLocales
                if (locales != null) {
                    if (locales.isEmpty) {
                        if (synced) return null
                    } else {
                        for (i in 0 until locales.size()) {
                            normalizeLanguageTag(locales.get(i).toLanguageTag())?.let { return it }
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return storedMirrorLanguageTag(context)
    }

    /** Applies the saved locale to Locale.getDefault() for background notification/channel copy. */
    fun applyBackgroundLocale(context: Context) {
        val selected = storedLanguageTag(context)
        val effective = selected ?: systemLocaleTag()
        try {
            Locale.setDefault(Locale.forLanguageTag(effective))
        } catch (_: Throwable) {
        }
    }

    fun currentAppLocaleTag(): String? = try {
        parseSupportedTag(AppCompatDelegate.getApplicationLocales().toLanguageTags())
    } catch (_: Throwable) {
        null
    }

    fun apply(context: Context, languageTag: String?) {
        val normalized = normalizeLanguageTag(languageTag)
        persistSelection(context, normalized)
        val effective = normalized ?: systemLocaleTag()
        try {
            Locale.setDefault(Locale.forLanguageTag(effective))
        } catch (_: Throwable) {
        }
        val targetTags = normalized.orEmpty()
        val currentTags = try {
            AppCompatDelegate.getApplicationLocales().toLanguageTags()
        } catch (_: Throwable) {
            null
        }
        if (currentTags != null && currentTags.equals(targetTags, ignoreCase = true)) {
            setPlatformLocaleSynced(context, true)
            return
        }
        val locales = if (normalized == null) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(normalized)
        }
        try {
            AppCompatDelegate.setApplicationLocales(locales)
            setPlatformLocaleSynced(context, true)
        } catch (_: Throwable) {
            setPlatformLocaleSynced(context, false)
        }
    }
}
