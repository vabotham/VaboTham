package com.vabotham.shared.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/** Shared corner radii from .llm/FEATURE.md §5 (`rSm/rMd/rLg/rXl/rPill`). */
object KntRadii {
    val rSm = 6.dp
    val rMd = 10.dp
    val rLg = 14.dp
    val rXl = 18.dp
    val rPill = 999.dp

    val field = rMd
    val button = rMd
    val card = rLg
    val panel = rLg
    val sheet = rXl
    val dialog = rXl
    val pill = rPill
    val bottomSheetShape = RoundedCornerShape(topStart = sheet, topEnd = sheet)
}

/** Shared control sizing tokens. Touch targets stay at least 44–48dp on mobile. */
object KntSizes {
    val touchTarget = 48.dp
    val compactTouchTarget = 44.dp
    val button = 44.dp
    val compactButton = 30.dp
}

/** Shared motion tokens for desktop, mobile, and web. */
object KntMotion {
    const val quickMs = 170
    const val modalMs = 170
    const val drawerMs = 180

    val quickEasing: Easing = FastOutSlowInEasing
    val drawerEasing: Easing = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)

    fun durationMs(durationMs: Int = quickMs, reducedMotion: Boolean = false): Int =
        if (reducedMotion) 0 else durationMs

    fun <T> tweenSpec(
        durationMs: Int = quickMs,
        easing: Easing = quickEasing,
        reducedMotion: Boolean = false,
    ): TweenSpec<T> = tween(
        durationMillis = durationMs(durationMs, reducedMotion),
        easing = easing,
    )
}

/** Zero-duration Material motion scheme used when the platform requests reduced motion. */
object KntReducedMotionScheme : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = tween(0)
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = tween(0)
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = tween(0)
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = tween(0)
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = tween(0)
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = tween(0)
}

/** Provided by [VaboThamTheme]; platform defaults are resolved through [platformReducedMotion]. */
val LocalKntReducedMotion = staticCompositionLocalOf { false }

@Composable
expect fun platformReducedMotion(): Boolean

/** Optional platform emoji [FontFamily] prioritizing color emoji glyphs over monochrome symbol fonts. */
expect fun platformEmojiFontFamily(): FontFamily?
