package com.vabotham.shared

import androidx.compose.ui.graphics.Color
import com.vabotham.shared.ui.theme.KntAccentPresets
import com.vabotham.shared.ui.theme.contrastRatio
import com.vabotham.shared.ui.theme.blendOver
import com.vabotham.shared.ui.theme.ensureAccentContrast
import com.vabotham.shared.ui.theme.onAccentColor
import kotlin.test.Test
import kotlin.test.assertTrue

class AccentContrastTest {
    @Test
    fun ensuredAccentColorsMeetNonTextAndTextContrastOnLightAndDarkSurfaces() {
        val lightSurface = Color(0xFFFFFFFF)
        val darkSurface = Color(0xFF12151C)
        KntAccentPresets.forEach { preset ->
            val lightText = ensureAccentContrast(preset.color, lightSurface, 4.5f)
            val lightIcon = ensureAccentContrast(preset.color, lightSurface, 3f)
            val darkIcon = ensureAccentContrast(preset.color, darkSurface, 3f)
            assertTrue(contrastRatio(lightText, lightSurface) >= 4.5f, "${preset.name} light text")
            assertTrue(contrastRatio(lightIcon, lightSurface) >= 3f, "${preset.name} light icon")
            assertTrue(contrastRatio(darkIcon, darkSurface) >= 3f, "${preset.name} dark icon")
            val lightTintFill = blendOver(preset.color.copy(alpha = 0.11f), lightSurface)
            val darkTintFill = blendOver(preset.color.copy(alpha = 0.18f), darkSurface)
            val lightAltSurface = Color(0xFFF0F2F7)
            val darkAltSurface = Color(0xFF181C26)
            assertTrue(contrastRatio(ensureAccentContrast(preset.color, lightAltSurface, 4.5f), lightAltSurface) >= 4.5f, "${preset.name} timer pill light text")
            assertTrue(contrastRatio(ensureAccentContrast(preset.color, darkAltSurface, 4.5f), darkAltSurface) >= 4.5f, "${preset.name} timer pill dark text")
            val rowIcon = ensureAccentContrast(preset.color, lightTintFill, 3f)
            val rowText = ensureAccentContrast(preset.color, lightTintFill, 4.5f)
            val darkRowIcon = ensureAccentContrast(preset.color, darkTintFill, 3f)
            assertTrue(contrastRatio(rowIcon, lightTintFill) >= 3f, "${preset.name} active row icon")
            assertTrue(contrastRatio(rowText, lightTintFill) >= 4.5f, "${preset.name} active row text")
            assertTrue(contrastRatio(darkRowIcon, darkTintFill) >= 3f, "${preset.name} dark active row icon")
        }
    }

    @Test
    fun alreadyAccessibleColorsAreUnchanged() {
        val white = Color(0xFFFFFFFF)
        val dark = Color(0xFF4338CA)
        assertTrue(contrastRatio(dark, white) >= 4.5f)
        assertTrue(ensureAccentContrast(dark, white, 4.5f) == dark)
    }

    @Test
    fun onAccentColorMeetsWcagAaForAllPresets() {
        KntAccentPresets.forEach { preset ->
            val fg = onAccentColor(preset.color)
            val ratio = contrastRatio(fg, preset.color)
            assertTrue(ratio >= 4.5f, "${preset.name} (${preset.hex}) contrast $ratio < 4.5")
        }
    }
}
