package com.vabotham.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

class BoardPrefixTest {
    @Test
    fun boardIconsDefaultsToColorAndAcceptsOnlyEmojiIconMode() {
        val color = BoardIcons.resolve()
        assertEquals("color", color.mode)
        assertNull(color.iconKind)
        assertNull(color.iconValue)

        val emoji = BoardIcons.resolve("icon", "emoji", "🚀")
        assertEquals("icon", emoji.mode)
        assertEquals("emoji", emoji.iconKind)
        assertEquals("🚀", emoji.iconValue)

        val zwj = BoardIcons.resolve("icon", "emoji", "👨‍👩‍👧‍👦")
        assertEquals("👨‍👩‍👧‍👦", zwj.iconValue)

        val reset = BoardIcons.resolve("color", null, null, existingMode = "icon", existingKind = "emoji", existingValue = "🚀")
        assertEquals("color", reset.mode)
        assertNull(reset.iconKind)
        assertNull(reset.iconValue)
    }

    @Test
    fun boardIconsRejectsNoneBuiltinAndInvalidEmoji() {
        val none = assertFailsWith<KntException> { BoardIcons.resolve("none") }
        assertEquals("validation_error", none.code)
        assertEquals("prefix_mode must be color or icon", none.message)

        val builtin = assertFailsWith<KntException> { BoardIcons.resolve("icon", "builtin", "star") }
        assertEquals("icon_kind must be emoji", builtin.message)

        val missing = assertFailsWith<KntException> { BoardIcons.resolve("icon", "emoji", "") }
        assertEquals("emoji icon cannot be empty", missing.message)

        val bad = assertFailsWith<KntException> { BoardIcons.resolve("icon", "emoji", "abc") }
        assertEquals("emoji icon must be 1-2 characters", bad.message)

        val missingKind = assertFailsWith<KntException> { BoardIcons.resolve("icon", null, "🚀") }
        assertEquals("icon_kind must be emoji", missingKind.message)

        val missingValue = assertFailsWith<KntException> { BoardIcons.resolve("icon", "emoji", null) }
        assertEquals("emoji icon cannot be empty", missingValue.message)
    }

    @Test
    fun boardPrefixFieldsRoundTripThroughJson() {
        val board = Board(
            id = "b1",
            name = "Emoji",
            description = "Quarterly roadmap",
            template = BoardTemplate.Blank,
            prefixMode = "icon",
            iconKind = "emoji",
            iconValue = "🚀",
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-01-01T00:00:00Z",
        )
        val json = VaboThamJson.encodeToString(board)
        assertTrue(json.contains("\"description\":\"Quarterly roadmap\""), json)
        assertTrue(json.contains("\"prefix_mode\":\"icon\""), json)
        assertTrue(json.contains("\"icon_kind\":\"emoji\""), json)
        assertTrue(json.contains("\"icon_value\":\"🚀\""), json)
        assertEquals(board, VaboThamJson.decodeFromString<Board>(json))
    }

    @Test
    fun boardBackgroundPresetAllowlistAndLegacyJsonDefault() {
        assertEquals(
            setOf("default", "dot_grid", "grid", "crosshatch", "diagonal", "waves", "soft_glow"),
            BoardBackgroundPreset.ALL_IDS,
        )
        assertEquals(BoardBackgroundPreset.Grid, BoardBackgroundPreset.fromId("grid"))
        assertEquals(BoardBackgroundPreset.Crosshatch, BoardBackgroundPreset.fromId("crosshatch"))
        assertEquals(BoardBackgroundPreset.Diagonal, BoardBackgroundPreset.fromId("diagonal"))
        assertEquals(BoardBackgroundPreset.Waves, BoardBackgroundPreset.fromId("waves"))
        assertEquals(BoardBackgroundPreset.SoftGlow, BoardBackgroundPreset.fromId("soft_glow"))
        assertEquals(BoardBackgroundPreset.Default, BoardBackgroundPreset.fromId(null))
        assertEquals(BoardBackgroundPreset.Default, BoardBackgroundPreset.fromId("deep_forest"))
        assertEquals(BoardBackgroundPreset.Default, BoardBackgroundPreset.fromId("unknown_preset"))
        assertTrue(BoardBackgroundPreset.isValid("dot_grid"))
        assertTrue(BoardBackgroundPreset.isValid("grid"))
        assertTrue(BoardBackgroundPreset.isValid("crosshatch"))
        assertTrue(BoardBackgroundPreset.isValid("diagonal"))
        assertTrue(BoardBackgroundPreset.isValid("waves"))
        assertTrue(BoardBackgroundPreset.isValid("soft_glow"))
        assertTrue(!BoardBackgroundPreset.isValid("deep_forest"))
        assertTrue(!BoardBackgroundPreset.isValid("neon_gif"))
        assertTrue(!BoardBackgroundPreset.isValid(""))

        val legacyJson = """
            {"id":"b1","name":"Legacy","template":"blank","created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z"}
        """.trimIndent()
        val decoded = VaboThamJson.decodeFromString<Board>(legacyJson)
        assertEquals("default", decoded.backgroundPreset)
        assertEquals("", decoded.description)

        assertEquals("Line 1\nLine 2", Validation.validateBoardDescription("  Line 1\r\nLine 2  "))
        assertEquals("a".repeat(500), Validation.validateBoardDescription("a".repeat(500)))
        assertFailsWith<KntException> { Validation.validateBoardDescription("a".repeat(501)) }
    }
}
