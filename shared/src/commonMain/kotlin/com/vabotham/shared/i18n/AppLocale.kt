package com.vabotham.shared.i18n

/** Languages supported by the app; native names are intentionally shown in their own script. */
data class SupportedLocale(val tag: String, val nativeName: String)

object SupportedLocales {
    val English = SupportedLocale("en", "English")
    val all: List<SupportedLocale> = listOf(
        English,
        SupportedLocale("es", "Español"),
        SupportedLocale("zh-CN", "简体中文"),
        SupportedLocale("hi", "हिन्दी"),
        SupportedLocale("fr", "Français"),
        SupportedLocale("pt-BR", "Português (Brasil)"),
        SupportedLocale("th", "ไทย"),
        SupportedLocale("bn", "বাংলা"),
        SupportedLocale("ja", "日本語"),
    )

    fun contains(tag: String?): Boolean = tag != null && all.any { it.tag.equals(tag, ignoreCase = true) }
}
