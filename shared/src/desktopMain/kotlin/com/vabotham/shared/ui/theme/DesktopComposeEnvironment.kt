@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
@file:OptIn(org.jetbrains.compose.resources.InternalResourceApi::class)
package com.vabotham.shared.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import org.jetbrains.compose.resources.ComposeEnvironment
import org.jetbrains.compose.resources.DensityQualifier
import org.jetbrains.compose.resources.LocalComposeEnvironment
import org.jetbrains.compose.resources.LanguageQualifier
import org.jetbrains.compose.resources.RegionQualifier
import org.jetbrains.compose.resources.ResourceEnvironment
import org.jetbrains.compose.resources.ScriptQualifier
import org.jetbrains.compose.resources.ThemeQualifier
import java.util.Locale

/**
 * Snapshot-backed Compose Resources environment so runtime language changes recompose every
 * localized consumer in place on Desktop (the default desktop environment reads non-snapshot
 * `Locale.getDefault()` and can leave unchanged call sites stale after a switch).
 */
class DesktopComposeEnvironment(private val languageTag: String) : ComposeEnvironment {
    @Composable
    override fun rememberEnvironment(): ResourceEnvironment {
        val locale = remember(languageTag) {
            try {
                Locale.forLanguageTag(languageTag)
            } catch (_: Exception) {
                Locale.ENGLISH
            }
        }
        val dark = isSystemInDarkTheme()
        val density = LocalDensity.current.density
        return remember(locale, dark, density) {
            ResourceEnvironment(
                LanguageQualifier(locale.language),
                ScriptQualifier(locale.script),
                RegionQualifier(locale.country),
                ThemeQualifier.selectByValue(dark),
                DensityQualifier.selectByDensity(density),
            )
        }
    }
}

/** Provides [DesktopComposeEnvironment] without exposing internal Compose resource types to apps. */
@Composable
fun ProvideDesktopResourceEnvironment(languageTag: String, content: @Composable () -> Unit) {
    val environment = remember(languageTag) { DesktopComposeEnvironment(languageTag) }
    CompositionLocalProvider(LocalComposeEnvironment provides environment, content = content)
}
