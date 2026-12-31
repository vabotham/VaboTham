package com.vabotham.shared.state

/** User-selected appearance mode persisted by each platform. */
enum class ThemeMode(val storageValue: String) {
    System("system"),
    Light("light"),
    Dark("dark");

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        System -> systemDark
        Light -> false
        Dark -> true
    }

    companion object {
        fun fromStorage(raw: String?): ThemeMode =
            entries.firstOrNull { it.storageValue.equals(raw?.trim(), ignoreCase = true) } ?: System
    }
}
