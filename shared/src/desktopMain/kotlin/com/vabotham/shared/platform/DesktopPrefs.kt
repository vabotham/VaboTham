package com.vabotham.shared.platform

import com.vabotham.shared.state.ThemeMode
import java.io.File
import java.util.Properties

/** Local UI preferences in the XDG config directory (never auth tokens). */
class DesktopPrefs(
    private val env: Map<String, String> = System.getenv(),
) {
    private val configDir: File by lazy {
        val xdg = env["XDG_CONFIG_HOME"]?.takeIf { it.isNotBlank() }
            ?: (env["HOME"]?.let { "$it/.config" } ?: System.getProperty("user.home", ".") + "/.config")
        File(xdg, "vabotham").also { it.mkdirs() }
    }
    private val prefsFile: File get() = File(configDir, "prefs.properties")

    private fun <T> locked(block: () -> T): T = synchronized(IO_LOCK) { block() }

    private fun loadProps(): Properties? = locked {
        Properties().let { props ->
            if (!prefsFile.isFile) return@let props
            try {
                prefsFile.inputStream().use { props.load(it) }
                props
            } catch (_: Exception) {
                // Fail closed so a transient read error cannot wipe unrelated preferences on save.
                null
            }
        }
    }

    private fun saveProps(props: Properties) = locked {
        val tmp = File(configDir, "prefs.properties.tmp")
        try {
            configDir.mkdirs()
            tmp.outputStream().use { props.store(it, "VaboTham UI preferences") }
            try {
                java.nio.file.Files.move(
                    tmp.toPath(),
                    prefsFile.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: Exception) {
                java.nio.file.Files.move(
                    tmp.toPath(),
                    prefsFile.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } catch (_: Exception) {
            tmp.delete()
        }
    }

    fun loadThemeMode(): ThemeMode {
        if (!prefsFile.isFile) return ThemeMode.System
        val props = loadProps() ?: return ThemeMode.System
        return try {
            val stored = props.getProperty("theme_mode")?.trim()
            if (!stored.isNullOrEmpty()) {
                ThemeMode.fromStorage(stored)
            } else {
                when (props.getProperty("dark_mode")?.trim()?.lowercase()) {
                    "true" -> ThemeMode.Dark
                    "false" -> ThemeMode.Light
                    else -> ThemeMode.System
                }
            }
        } catch (_: Exception) {
            ThemeMode.System
        }
    }

    fun saveThemeMode(mode: ThemeMode) = locked {
        val props = loadProps() ?: return@locked
        props.setProperty("theme_mode", mode.storageValue)
        props.remove("dark_mode")
        saveProps(props)
    }

    fun loadLanguageTag(): String? = try {
        loadProps()?.getProperty("language_tag")?.trim()?.takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    fun saveLanguageTag(tag: String?) = locked {
        val props = loadProps() ?: return@locked
        if (tag.isNullOrBlank()) props.remove("language_tag") else props.setProperty("language_tag", tag)
        saveProps(props)
    }

    fun loadKeepInTrayOnClose(): Boolean = try {
        val stored = loadProps()?.getProperty("keep_in_tray")?.trim()?.lowercase()
        when (stored) {
            "false" -> false
            "true" -> true
            else -> true
        }
    } catch (_: Exception) {
        true
    }

    fun saveKeepInTrayOnClose(enabled: Boolean) = locked {
        val props = loadProps() ?: return@locked
        props.setProperty("keep_in_tray", enabled.toString())
        saveProps(props)
    }

    fun loadTrayHintShown(): Boolean = try {
        loadProps()?.getProperty("tray_hint_shown")?.trim()?.lowercase() == "true"
    } catch (_: Exception) {
        false
    }

    fun saveTrayHintShown(shown: Boolean) = locked {
        val props = loadProps() ?: return@locked
        props.setProperty("tray_hint_shown", shown.toString())
        saveProps(props)
    }

    /**
     * Preserves notification delivery for existing installs upgrading to consent-gated prefs:
     * a legacy prefs file or existing app cache/diagnostics/log footprint without notification
     * state keeps notifications on. Fresh installs start off until the first-run prompt is
     * answered. Must run before first-run diagnostics/cache files are created.
     */
    fun migrateLegacyNotificationConsentIfNeeded() = locked {
        val props = loadProps() ?: return@locked
        if (props.getProperty("consent_migrated")?.trim()?.lowercase() == "true") return@locked
        val hadLegacyPrefs = prefsFile.isFile && LEGACY_PREF_KEYS.any { props.containsKey(it) }
        if (props.getProperty("notifications_enabled") == null && (hadLegacyPrefs || hasLegacyCacheData())) {
            props.setProperty("notifications_enabled", "true")
        }
        props.setProperty("consent_migrated", "true")
        saveProps(props)
    }

    private fun hasLegacyCacheData(): Boolean {
        val base = env["XDG_CACHE_HOME"]?.takeIf { it.isNotBlank() }
            ?: (env["HOME"]?.let { "$it/.cache" } ?: (System.getProperty("user.home", ".") + "/.cache"))
        val root = File(base, "vabotham")
        return File(root, "diagnostics/state.json").isFile ||
            File(root, "cache").isDirectory ||
            File(root, "logs/app.log").isFile
    }

    /** Binds device/legacy consent state to [ownerRef]; switching accounts resets consent. */
    fun bindConsentOwner(ownerRef: String): Boolean = locked {
        val props = loadProps() ?: return@locked false
        val current = AppConsentState(
            ownerRef = props.getProperty("consent_owner")?.trim()?.takeIf { it.isNotEmpty() },
            promptSeen = props.getProperty("consent_prompt_seen")?.trim()?.lowercase() == "true",
            notificationsEnabled = props.getProperty("notifications_enabled")?.trim()?.lowercase() == "true",
        )
        val transition = transitionAppConsentOwner(current, ownerRef)
        if (transition.state != current) {
            props.setProperty("consent_owner", transition.state.ownerRef.orEmpty())
            props.setProperty("consent_prompt_seen", transition.state.promptSeen.toString())
            props.setProperty("notifications_enabled", transition.state.notificationsEnabled.toString())
            saveProps(props)
        }
        transition.ownerChanged
    }

    fun loadConsentPromptSeen(): Boolean = try {
        loadProps()?.getProperty("consent_prompt_seen")?.trim()?.lowercase() == "true"
    } catch (_: Exception) {
        false
    }

    fun saveConsentPromptSeen(seen: Boolean) = locked {
        val props = loadProps() ?: return@locked
        props.setProperty("consent_prompt_seen", seen.toString())
        saveProps(props)
    }

    fun loadNotificationsEnabled(): Boolean = try {
        loadProps()?.getProperty("notifications_enabled")?.trim()?.lowercase() == "true"
    } catch (_: Exception) {
        false
    }

    fun saveNotificationsEnabled(enabled: Boolean) = locked {
        val props = loadProps() ?: return@locked
        props.setProperty("notifications_enabled", enabled.toString())
        saveProps(props)
    }

    private companion object {
        val IO_LOCK = Any()
        val LEGACY_PREF_KEYS = listOf(
            "theme_mode",
            "dark_mode",
            "language_tag",
            "keep_in_tray",
            "tray_hint_shown",
            "focus_daily_goal_minutes",
        )
    }
}
