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
import org.jetbrains.compose.resources.LanguageQualifier
import org.jetbrains.compose.resources.LocalComposeEnvironment
import org.jetbrains.compose.resources.RegionQualifier
import org.jetbrains.compose.resources.ResourceEnvironment
import org.jetbrains.compose.resources.ScriptQualifier
import org.jetbrains.compose.resources.ThemeQualifier

/**
 * Snapshot-backed Compose Resources environment for Kotlin/Wasm so changing language or
 * theme in Settings recomposes localized content immediately without a page reload.
 */
class WebComposeEnvironment(private val languageTag: String) : ComposeEnvironment {
    @Composable
    override fun rememberEnvironment(): ResourceEnvironment {
        val dark = isSystemInDarkTheme()
        val density = LocalDensity.current.density
        return remember(languageTag, dark, density) {
            val normalized = languageTag.replace('_', '-').trim()
            val parts = normalized.split('-').filter { it.isNotEmpty() }
            val language = parts.getOrElse(0) { "en" }.lowercase()
            val region = parts.drop(1).firstOrNull { it.length == 2 && it.all { ch -> ch.isLetter() } }
                ?.uppercase()
                .orEmpty()
            val script = parts.drop(1).firstOrNull { it.length == 4 && it.all { ch -> ch.isLetter() } }
                ?.let { it.substring(0, 1).uppercase() + it.substring(1).lowercase() }
                .orEmpty()
            ResourceEnvironment(
                LanguageQualifier(language),
                ScriptQualifier(script),
                RegionQualifier(region),
                ThemeQualifier.selectByValue(dark),
                DensityQualifier.selectByDensity(density),
            )
        }
    }
}

@Composable
fun ProvideWebResourceEnvironment(languageTag: String, content: @Composable () -> Unit) {
    val environment = remember(languageTag) { WebComposeEnvironment(languageTag) }
    CompositionLocalProvider(LocalComposeEnvironment provides environment, content = content)
}
