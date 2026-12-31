package com.vabotham.shared.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Named accent swatch preset (never display raw hex codes in UI — .llm/FEATURE.md §4). */
@Immutable
data class AccentPreset(val name: String, val color: Color, val hex: String)

val KntAccentPresets = listOf(
    AccentPreset("Indigo", Color(0xFF6366F1), "#6366F1"),
    AccentPreset("Blue", Color(0xFF3B82F6), "#3B82F6"),
    AccentPreset("Sky", Color(0xFF0EA5E9), "#0EA5E9"),
    AccentPreset("Cyan", Color(0xFF06B6D4), "#06B6D4"),
    AccentPreset("Teal", Color(0xFF14B8A6), "#14B8A6"),
    AccentPreset("Emerald", Color(0xFF10B981), "#10B981"),
    AccentPreset("Green", Color(0xFF22C55E), "#22C55E"),
    AccentPreset("Lime", Color(0xFF84CC16), "#84CC16"),
    AccentPreset("Amber", Color(0xFFF59E0B), "#F59E0B"),
    AccentPreset("Orange", Color(0xFFF97316), "#F97316"),
    AccentPreset("Coral", Color(0xFFFB7185), "#FB7185"),
    AccentPreset("Rose", Color(0xFFF43F5E), "#F43F5E"),
    AccentPreset("Red", Color(0xFFEF4444), "#EF4444"),
    AccentPreset("Pink", Color(0xFFEC4899), "#EC4899"),
    AccentPreset("Fuchsia", Color(0xFFD946EF), "#D946EF"),
    AccentPreset("Purple", Color(0xFFA855F7), "#A855F7"),
    AccentPreset("Violet", Color(0xFF8B5CF6), "#8B5CF6"),
    AccentPreset("Slate", Color(0xFF64748B), "#64748B"),
)

/** Full dark/light palette synced 1:1 with .llm/FEATURE.md. */
@Immutable
data class KntColors(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val surfaceHover: Color,
    val laneBg: Color,
    val cardBg: Color,
    val cardHover: Color,
    val inputBg: Color,
    val border: Color,
    val borderSubtle: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentHover: Color,
    val accentSoft: Color,
    val accentText: Color,
    val danger: Color,
    val dangerSoft: Color,
    val dangerText: Color,
    val warning: Color,
    val warningSoft: Color,
    val warningText: Color,
    val success: Color,
    val successSoft: Color,
    val successText: Color,
    val doneCardBg: Color,
    val doneCardBorder: Color,
)

private val DarkKntColors = KntColors(
    dark = true,
    bg = Color(0xFF0B0D12),
    surface = Color(0xFF12151C),
    surfaceAlt = Color(0xFF181C26),
    surfaceHover = Color(0xFF1F2430),
    laneBg = Color(0xFF10131A),
    cardBg = Color(0xFF171B24),
    cardHover = Color(0xFF1D222D),
    inputBg = Color(0xFF0F1219),
    border = Color(0xFF252A36),
    borderSubtle = Color(0xFF1D222C),
    borderStrong = Color(0xFF363D4E),
    textPrimary = Color(0xFFF0F2F8),
    textSecondary = Color(0xFFA1A8B8),
    textMuted = Color(0xFF8B95A5),
    accent = Color(0xFF6366F1),
    accentHover = Color(0xFF4F46E5),
    accentSoft = Color(0xFF22254A),
    accentText = Color(0xFFA5B4FC),
    danger = Color(0xFFEF4444),
    dangerSoft = Color(0xFF351A1C),
    dangerText = Color(0xFFFCA5A5),
    warning = Color(0xFFF59E0B),
    warningSoft = Color(0xFF312511),
    warningText = Color(0xFFFCD34D),
    success = Color(0xFF10B981),
    successSoft = Color(0xFF0F2922),
    successText = Color(0xFF6EE7B7),
    doneCardBg = Color(0xFF12231E),
    doneCardBorder = Color(0xFF1F4B3B),
)

private val LightKntColors = KntColors(
    dark = false,
    bg = Color(0xFFF5F7FA),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFF0F2F7),
    surfaceHover = Color(0xFFE8ECF4),
    laneBg = Color(0xFFEDF0F5),
    cardBg = Color(0xFFFFFFFF),
    cardHover = Color(0xFFFAFBFE),
    inputBg = Color(0xFFFFFFFF),
    border = Color(0xFFDFE3EB),
    borderSubtle = Color(0xFFEAEDF3),
    borderStrong = Color(0xFFC5CCD8),
    textPrimary = Color(0xFF111827),
    textSecondary = Color(0xFF4B5563),
    textMuted = Color(0xFF5B6474),
    accent = Color(0xFF6366F1),
    accentHover = Color(0xFF4F46E5),
    accentSoft = Color(0xFFEEF2FF),
    accentText = Color(0xFF4338CA),
    danger = Color(0xFFDC2626),
    dangerSoft = Color(0xFFFEF2F2),
    dangerText = Color(0xFFB91C1C),
    warning = Color(0xFFF59E0B),
    warningSoft = Color(0xFFFFFBEB),
    warningText = Color(0xFFB45309),
    success = Color(0xFF047857),
    successSoft = Color(0xFFECFDF5),
    successText = Color(0xFF047857),
    doneCardBg = Color(0xFFF0FDF7),
    doneCardBorder = Color(0xFFA7F3D0),
)

val LocalKntColors = staticCompositionLocalOf { DarkKntColors }

private val KntShapes = Shapes(
    extraSmall = RoundedCornerShape(KntRadii.rSm),
    small = RoundedCornerShape(KntRadii.rMd),
    medium = RoundedCornerShape(KntRadii.rMd),
    large = RoundedCornerShape(KntRadii.rLg),
    extraLarge = RoundedCornerShape(KntRadii.dialog),
)

private val KntDarkScheme = darkColorScheme(
    primary = DarkKntColors.accent,
    onPrimary = Color.White,
    primaryContainer = DarkKntColors.accentSoft,
    onPrimaryContainer = DarkKntColors.accentText,
    background = DarkKntColors.bg,
    onBackground = DarkKntColors.textPrimary,
    surface = DarkKntColors.surface,
    onSurface = DarkKntColors.textPrimary,
    surfaceVariant = DarkKntColors.surfaceAlt,
    onSurfaceVariant = DarkKntColors.textSecondary,
    outline = DarkKntColors.border,
    outlineVariant = DarkKntColors.borderSubtle,
    error = DarkKntColors.danger,
    errorContainer = DarkKntColors.dangerSoft,
    onErrorContainer = DarkKntColors.dangerText,
)

private val KntLightScheme = lightColorScheme(
    primary = LightKntColors.accent,
    onPrimary = Color.White,
    primaryContainer = LightKntColors.accentSoft,
    onPrimaryContainer = LightKntColors.accentText,
    background = LightKntColors.bg,
    onBackground = LightKntColors.textPrimary,
    surface = LightKntColors.surface,
    onSurface = LightKntColors.textPrimary,
    surfaceVariant = LightKntColors.surfaceAlt,
    onSurfaceVariant = LightKntColors.textSecondary,
    outline = LightKntColors.border,
    outlineVariant = LightKntColors.borderSubtle,
    error = LightKntColors.danger,
    errorContainer = LightKntColors.dangerSoft,
    onErrorContainer = LightKntColors.dangerText,
)

private fun kntTypography(fontFamily: FontFamily): Typography {
    val base = Typography()
    fun baseStyle(style: TextStyle): TextStyle = style.copy(fontFamily = fontFamily)
    return Typography(
        displayLarge = baseStyle(base.displayLarge),
        displayMedium = baseStyle(base.displayMedium),
        displaySmall = baseStyle(base.displaySmall),
        headlineLarge = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 38.sp),
        headlineMedium = baseStyle(base.headlineMedium),
        headlineSmall = baseStyle(base.headlineSmall),
        titleLarge = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 28.sp),
        titleMedium = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 23.sp),
        titleSmall = baseStyle(base.titleSmall),
        bodyLarge = baseStyle(base.bodyLarge),
        bodyMedium = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 22.sp),
        bodySmall = baseStyle(base.bodySmall),
        labelLarge = baseStyle(base.labelLarge),
        labelMedium = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 18.sp),
        labelSmall = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 16.sp),
    )
}

@Composable
fun VaboThamTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    fontFamily: FontFamily = FontFamily.SansSerif,
    reducedMotion: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkKntColors else LightKntColors
    val scheme = if (darkTheme) KntDarkScheme else KntLightScheme
    val typography = remember(fontFamily) { kntTypography(fontFamily) }
    val resolvedReducedMotion = reducedMotion ?: platformReducedMotion()
    CompositionLocalProvider(
        LocalKntColors provides palette,
        LocalKntReducedMotion provides resolvedReducedMotion,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            motionScheme = if (resolvedReducedMotion) KntReducedMotionScheme else MotionScheme.standard(),
            typography = typography,
            shapes = KntShapes,
            content = content,
        )
    }
}

object KntTheme {
    val colors: KntColors
        @Composable get() = LocalKntColors.current

    val reducedMotion: Boolean
        @Composable get() = LocalKntReducedMotion.current
}
