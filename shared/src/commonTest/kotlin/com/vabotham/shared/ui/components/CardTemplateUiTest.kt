package com.vabotham.shared.ui.components

import com.vabotham.core.Validation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CardTemplateUiTest {
    @Test
    fun duplicateDefaultTitleRespectsUtf8ByteLimitWithLocalizedSuffix() {
        assertEquals(
            "Release checklist (copy)",
            duplicateCardDefaultTitle("Release checklist", isTemplate = false, copySuffix = "(copy)"),
        )

        val maxBase = "é".repeat(100)
        assertEquals(Validation.MAX_CARD_TITLE_LEN, Validation.utf8ByteLength(maxBase))

        val englishCopy = duplicateCardDefaultTitle(maxBase, isTemplate = false, copySuffix = "(copy)")
        val englishSuffix = " (copy)"
        assertEquals(
            Validation.utf8Truncate(maxBase, Validation.MAX_CARD_TITLE_LEN - Validation.utf8ByteLength(englishSuffix)) + englishSuffix,
            englishCopy,
        )
        assertTrue(englishCopy.endsWith(englishSuffix))
        assertTrue(Validation.utf8ByteLength(englishCopy) <= Validation.MAX_CARD_TITLE_LEN)

        val bengaliCopy = duplicateCardDefaultTitle(maxBase, isTemplate = false, copySuffix = "(কপি)")
        assertTrue(bengaliCopy.endsWith(" (কপি)"))
        assertTrue(Validation.utf8ByteLength(bengaliCopy) <= Validation.MAX_CARD_TITLE_LEN)

        assertEquals(maxBase, duplicateCardDefaultTitle(maxBase, isTemplate = true, copySuffix = "(copy)"))
        assertEquals(
            Validation.utf8Truncate(maxBase, Validation.MAX_CARD_TITLE_LEN),
            duplicateCardDefaultTitle(maxBase, isTemplate = false, copySuffix = "   "),
        )

        val oversizedSuffix = "x".repeat(Validation.MAX_CARD_TITLE_LEN)
        val suffixOnly = duplicateCardDefaultTitle("Base", isTemplate = false, copySuffix = oversizedSuffix)
        assertEquals(Validation.utf8Truncate(oversizedSuffix, Validation.MAX_CARD_TITLE_LEN), suffixOnly)
        assertTrue(Validation.utf8ByteLength(suffixOnly) <= Validation.MAX_CARD_TITLE_LEN)

        assertEquals("(copy)", duplicateCardDefaultTitle("   ", isTemplate = false, copySuffix = "(copy)"))

        val emojiTitle = "😀".repeat(60)
        val emojiCopy = duplicateCardDefaultTitle(emojiTitle, isTemplate = false, copySuffix = "(copy)")
        assertEquals("😀".repeat(48) + " (copy)", emojiCopy)
        assertTrue(Validation.utf8ByteLength(emojiCopy) <= Validation.MAX_CARD_TITLE_LEN)
    }
}
