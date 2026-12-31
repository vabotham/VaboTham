package com.vabotham.shared.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** Composites a possibly translucent foreground over an opaque background. */
fun blendOver(foreground: Color, background: Color): Color {
    val a = foreground.alpha
    return Color(
        red = foreground.red * a + background.red * (1f - a),
        green = foreground.green * a + background.green * (1f - a),
        blue = foreground.blue * a + background.blue * (1f - a),
        alpha = 1f,
    )
}

/** WCAG-style contrast ratio between two opaque colors. */
fun contrastRatio(foreground: Color, background: Color): Float {
    val a = foreground.luminance()
    val b = background.luminance()
    val lighter = maxOf(a, b)
    val darker = minOf(a, b)
    return (lighter + 0.05f) / (darker + 0.05f)
}

/** Accessible foreground (white or black) for text/icons placed on a solid [background]. */
fun onAccentColor(background: Color): Color =
    if (contrastRatio(Color.White, background) >= contrastRatio(Color.Black, background)) {
        Color.White
    } else {
        Color.Black
    }

/**
 * Darkens (on light surfaces) or lightens (on dark surfaces) an accent just enough to meet
 * [minRatio] against [background] while preserving the board's hue identity.
 */
fun ensureAccentContrast(accent: Color, background: Color, minRatio: Float): Color {
    require(background.alpha >= 0.999f) { "ensureAccentContrast requires an opaque/composited background" }
    if (contrastRatio(accent, background) >= minRatio) return accent
    val target = if (contrastRatio(Color.Black, background) >= contrastRatio(Color.White, background)) {
        Color.Black
    } else {
        Color.White
    }
    var low = 0f
    var high = 1f
    var best = target
    repeat(24) {
        val t = (low + high) / 2f
        val candidate = Color(
            red = accent.red + (target.red - accent.red) * t,
            green = accent.green + (target.green - accent.green) * t,
            blue = accent.blue + (target.blue - accent.blue) * t,
            alpha = accent.alpha,
        )
        if (contrastRatio(candidate, background) >= minRatio) {
            best = candidate
            high = t
        } else {
            low = t
        }
    }
    return best
}
