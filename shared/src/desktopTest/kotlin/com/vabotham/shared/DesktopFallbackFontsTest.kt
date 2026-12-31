package com.vabotham.shared

import com.vabotham.shared.ui.theme.DesktopFallbackScript
import com.vabotham.shared.ui.theme.desktopEmojiFontFamily
import com.vabotham.shared.ui.theme.desktopFallbackScriptForLocale
import com.vabotham.shared.ui.theme.hasSystemFontFamily
import com.vabotham.shared.ui.theme.platformEmojiFontFamily
import com.vabotham.shared.ui.theme.selectColorEmojiFamilyName
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopFallbackFontsTest {
    @Test
    fun mapsOnlyCoveredScriptLocalesToBundledFonts() {
        assertEquals(DesktopFallbackScript.Thai, desktopFallbackScriptForLocale("th"))
        assertEquals(DesktopFallbackScript.Thai, desktopFallbackScriptForLocale("th-TH"))
        assertEquals(DesktopFallbackScript.Bengali, desktopFallbackScriptForLocale("bn_BD"))
        assertEquals(DesktopFallbackScript.Devanagari, desktopFallbackScriptForLocale("HI-in"))
        assertNull(desktopFallbackScriptForLocale("zh-CN"))
        assertNull(desktopFallbackScriptForLocale("ja"))
        assertNull(desktopFallbackScriptForLocale("en-US"))
        assertNull(desktopFallbackScriptForLocale(""))
    }

    @Test
    fun prioritizesNotoColorEmojiOverOtherEmojiFamilies() {
        assertEquals(
            "Noto Color Emoji",
            selectColorEmojiFamilyName { it == "Noto Color Emoji" || it == "Segoe UI Emoji" || it == "Twemoji" },
        )
        assertEquals(
            "Twemoji",
            selectColorEmojiFamilyName { it == "Twemoji" || it == "Segoe UI Emoji" },
        )
        assertNull(selectColorEmojiFamilyName { false })
        assertNull(selectColorEmojiFamilyName { error("boom") })
    }

    @Test
    fun desktopEmojiFontFamilyReturnsNullWhenUnavailable() {
        assertNull(desktopEmojiFontFamily { false })
        assertNotNull(desktopEmojiFontFamily { it == "Noto Color Emoji" })
    }

    @Test
    fun systemEmojiFamilyLookupHandlesMissingAndInstalledNotoColorEmoji() {
        assertFalse(hasSystemFontFamily("VaboTham_NonExistent_Font_XYZ"))
        if (hasSystemFontFamily("Noto Color Emoji")) {
            assertEquals("Noto Color Emoji", selectColorEmojiFamilyName(::hasSystemFontFamily))
            assertNotNull(platformEmojiFontFamily())
            val typeface = FontMgr.default.matchFamilyStyle("Noto Color Emoji", FontStyle.NORMAL)
            assertNotNull(typeface)
            typeface.use { tf ->
                // Representative emojis whose base codepoints collide with monochrome symbol fonts
                // (DejaVu Sans / Noto Sans Symbols) when rendered without prioritizing Noto Color Emoji.
                val overlappingCodepoints = listOf(
                    0x2B50, // star
                    0x2764, // red heart base
                    0x2708, // airplane base
                    0x2615, // hot beverage
                    0x2600, // sun base
                    0x2705, // check mark button
                )
                for (cp in overlappingCodepoints) {
                    assertTrue(tf.getUTF32Glyph(cp) != 0.toShort(), "Missing glyph for U+${cp.toString(16)}")
                }
            }
        }
    }
}
