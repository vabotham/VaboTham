package com.vabotham.shared.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.vabotham.shared.resources.Res
import com.vabotham.shared.resources.*
import org.jetbrains.compose.resources.Font
import org.jetbrains.skia.FontMgr

internal enum class DesktopFallbackScript { Thai, Bengali, Devanagari }

internal fun desktopFallbackScriptForLocale(localeTag: String): DesktopFallbackScript? {
    val language = localeTag.trim().replace('_', '-').substringBefore('-').lowercase()
    return when (language) {
        "th" -> DesktopFallbackScript.Thai
        "bn" -> DesktopFallbackScript.Bengali
        "hi" -> DesktopFallbackScript.Devanagari
        else -> null
    }
}

/**
 * Compact bundled fallback families for scripts commonly missing on minimal Linux installs.
 * These Noto files are script-focused subsets; Latin letters and Western digits intentionally
 * rely on Skia/fontconfig system fallback while CJK stays in the packaged `noto-fonts-cjk`
 * dependency rather than bloating the app image.
 */
@Composable
fun desktopLocaleFontFamily(localeTag: String): FontFamily = when (desktopFallbackScriptForLocale(localeTag)) {
    DesktopFallbackScript.Thai -> FontFamily(
        Font(Res.font.noto_sans_thai_regular, FontWeight.Normal),
        Font(Res.font.noto_sans_thai_medium, FontWeight.Medium),
        Font(Res.font.noto_sans_thai_bold, FontWeight.SemiBold),
        Font(Res.font.noto_sans_thai_bold, FontWeight.Bold),
    )
    DesktopFallbackScript.Bengali -> FontFamily(
        Font(Res.font.noto_sans_bengali_regular, FontWeight.Normal),
        Font(Res.font.noto_sans_bengali_medium, FontWeight.Medium),
        Font(Res.font.noto_sans_bengali_bold, FontWeight.SemiBold),
        Font(Res.font.noto_sans_bengali_bold, FontWeight.Bold),
    )
    DesktopFallbackScript.Devanagari -> FontFamily(
        Font(Res.font.noto_sans_devanagari_regular, FontWeight.Normal),
        Font(Res.font.noto_sans_devanagari_medium, FontWeight.Medium),
        Font(Res.font.noto_sans_devanagari_bold, FontWeight.SemiBold),
        Font(Res.font.noto_sans_devanagari_bold, FontWeight.Bold),
    )
    null -> FontFamily.SansSerif
}

/**
 * Preferred color emoji families on desktop, checked in priority order so `Noto Color Emoji`
 * wins over monochrome symbol/outline fonts (`DejaVu Sans`, `Noto Sans Symbols`) in emoji slots.
 *
 * Scoped to dedicated emoji UI (`platformEmojiFontFamily()`) rather than prepended to
 * [desktopLocaleFontFamily]: `NotoColorEmoji.ttf` maps ASCII space (`U+0020`), `#`, `*`, `0-9`,
 * `©`, and `®` for keycap/symbol coverage, so applying it ahead of text fonts would alter prose.
 */
internal val DESKTOP_COLOR_EMOJI_FAMILIES = listOf(
    "Noto Color Emoji",
    "Twitter Color Emoji",
    "Twemoji",
    "EmojiOne Color",
    "OpenMoji",
    "Apple Color Emoji",
    "Segoe UI Emoji",
)

internal fun selectColorEmojiFamilyName(
    hasFamily: (String) -> Boolean,
): String? = DESKTOP_COLOR_EMOJI_FAMILIES.firstOrNull { candidate ->
    runCatching { hasFamily(candidate) }.getOrDefault(false)
}

internal fun hasSystemFontFamily(familyName: String): Boolean = runCatching {
    FontMgr.default.matchFamily(familyName).use { styleSet ->
        styleSet.count() > 0
    }
}.getOrDefault(false)

@OptIn(ExperimentalTextApi::class)
internal fun desktopEmojiFontFamily(
    hasFamily: (String) -> Boolean = ::hasSystemFontFamily,
): FontFamily? = selectColorEmojiFamilyName(hasFamily)?.let(::FontFamily)

private val cachedDesktopEmojiFontFamily: FontFamily? by lazy {
    desktopEmojiFontFamily(::hasSystemFontFamily)
}

actual fun platformEmojiFontFamily(): FontFamily? = cachedDesktopEmojiFontFamily
