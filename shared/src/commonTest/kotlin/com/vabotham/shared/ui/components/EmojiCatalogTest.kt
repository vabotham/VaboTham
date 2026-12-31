package com.vabotham.shared.ui.components

import com.vabotham.core.KntException
import com.vabotham.core.LaneIcons
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class EmojiCatalogTest {
    @Test
    fun catalogContainsCompleteUnicodeSetAndAllEntriesValidate() {
        assertEquals(9, EmojiCatalog.categories.size)
        assertEquals(3963, EmojiCatalog.totalCount)
        assertEquals(EmojiCatalog.totalCount, EmojiCatalog.categories.sumOf { it.emojis.size })
        assertEquals(EmojiCatalog.totalCount, EmojiCatalog.categories.flatMap { it.emojis }.toSet().size)
        assertTrue(EmojiCatalog.categories.all { it.emojis.isNotEmpty() })
        for (category in EmojiCatalog.categories) {
            for (emoji in category.emojis) {
                assertEquals(emoji, LaneIcons.validateEmoji(emoji))
            }
        }
    }

    @Test
    fun catalogProvidesEnglishNamesAndKeywordSearch() {
        assertEquals("grinning face", EmojiCatalog.name("😀"))
        assertTrue(EmojiCatalog.search("grinning face").contains("😀"))
        assertTrue(EmojiCatalog.search("heart").contains("❤️"))
        assertTrue(EmojiCatalog.search("flag").isNotEmpty())
        assertTrue(EmojiCatalog.search("zzzz-not-an-emoji").isEmpty())
        assertTrue(EmojiCatalog.search("   ").isEmpty())
        assertTrue(EmojiCatalog.isValidEmoji("🚀"))
        assertTrue(EmojiCatalog.isValidEmoji("❤"))
        assertTrue(EmojiCatalog.isValidEmoji("👨‍👩‍👧‍👦"))
        assertTrue(!EmojiCatalog.isValidEmoji("abc"))
        assertTrue(!EmojiCatalog.isValidEmoji("🚀🔥"))
        assertTrue(!EmojiCatalog.isValidEmoji(""))
    }

    @Test
    fun zwjSkinToneAndFlagSequencesAreAcceptedWhileInvalidInputsAreRejected() {
        assertEquals("👨‍👩‍👧‍👦", LaneIcons.validateEmoji("👨‍👩‍👧‍👦"))
        assertEquals("👩🏽‍💻", LaneIcons.validateEmoji("👩🏽‍💻"))
        assertEquals("🇧🇩", LaneIcons.validateEmoji("🇧🇩"))
        assertEquals("🏴󠁧󠁢󠁥󠁮󠁧󠁿", LaneIcons.validateEmoji("🏴󠁧󠁢󠁥󠁮󠁧󠁿"))
        assertEquals(64, LaneIcons.MAX_EMOJI_BYTES)
        assertFailsWith<KntException> { LaneIcons.validateEmoji("abc") }
        assertFailsWith<KntException> { LaneIcons.validateEmoji("a".repeat(65)) }
        assertFailsWith<KntException> { LaneIcons.validateEmoji("\n") }
    }
}
