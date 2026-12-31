package com.vabotham.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JsonContractTest {
    @Test
    fun boardEncodesSnakeCaseAndExplicitNulls() {
        val board = Board(
            id = "018f9f8a-7b3c-7abc-8def-0123456789ab",
            userId = "user_1",
            name = "Alpha",
            template = BoardTemplate.ClassicKanban,
            themeAccent = null,
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-01-01T00:00:00Z",
        )
        val json = VaboThamJson.encodeToString(board)
        assertTrue(json.contains("\"user_id\":\"user_1\""), json)
        assertTrue(json.contains("\"theme_accent\":null"), json)
        assertTrue(json.contains("\"prefix_mode\":\"color\""), json)
        assertTrue(json.contains("\"icon_kind\":null"), json)
        assertTrue(json.contains("\"icon_value\":null"), json)
        assertTrue(json.contains("\"created_at\":\"2026-01-01T00:00:00Z\""), json)
        assertTrue(json.contains("\"deleted_at\":null"), json)
        assertEquals(board, VaboThamJson.decodeFromString<Board>(json))
    }

    @Test
    fun existingWirePayloadsDecodeAndEventsEncode() {
        val cardJson = """
            {"id":"c1","user_id":"u1","board_id":"b1","lane_id":"l1","title":"Card",
             "description_md":"hello","position":"a0","due_at":null,"is_archived":false,
             "created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z","deleted_at":null}
        """.trimIndent()
        val card = VaboThamJson.decodeFromString<Card>(cardJson)
        assertEquals("c1", card.id)
        assertEquals("hello", card.descriptionMd)
        assertEquals(null, card.dueAt)

        val event = InvalidationEvent(boardId = null, entity = "resync", updatedAt = "2026-01-01T00:00:01Z")
        val eventJson = VaboThamJson.encodeToString(event)
        assertTrue(eventJson.contains("\"board_id\":null"), eventJson)
        assertTrue(eventJson.contains("\"entity\":\"resync\""), eventJson)
        assertTrue(eventJson.contains("\"updated_at\":\"2026-01-01T00:00:01Z\""), eventJson)

        val err = VaboThamJson.decodeFromString<ApiErrorEnvelope>("""{"error":{"code":"not_found","message":"resource not found"}}""")
        assertEquals("not_found", err.error.code)
        assertEquals("resource not found", err.error.message)

        val page = Page(
            items = listOf(board("b1")),
            nextCursor = "b1",
            hasMore = true,
        )
        val pageJson = VaboThamJson.encodeToString(page)
        assertTrue(pageJson.contains("\"next_cursor\":\"b1\""), pageJson)
        assertTrue(pageJson.contains("\"has_more\":true"), pageJson)
    }

    @Test
    fun importResponseAndCardViewContract() {
        val checklist = ChecklistItem(
            id = "cl1", cardId = "c1", text = "Step", isDone = true, position = "a",
            createdAt = "2026-01-01T00:00:00Z", updatedAt = "2026-01-01T00:00:00Z",
        )
        val card = Card(
            id = "c1", boardId = "b1", laneId = "l1", title = "T", descriptionMd = "",
            position = "a", dueAt = null, createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-01-01T00:00:00Z",
        )
        val cv = CardView(card, listOf("t1"), listOf(checklist))
        val json = VaboThamJson.encodeToString(cv)
        assertTrue(json.contains("\"tag_ids\":[\"t1\"]"), json)
        assertTrue(json.contains("\"checklist_items\":["), json)
        assertTrue(json.contains("\"is_done\":true"), json)

        val response = TrelloImportResponse(
            board = board("b1"),
            importSummary = ImportSummary(lanes = 1, cards = 1, archivedCards = 0, tags = 1, checklistItems = 1, reminders = 0),
        )
        val responseJson = VaboThamJson.encodeToString(response)
        assertTrue(responseJson.contains("\"import_summary\""), responseJson)
        assertTrue(responseJson.contains("\"archived_cards\":0"), responseJson)
        assertFalse(responseJson.contains("\"description_md\":null"), responseJson)
    }

    private fun board(id: String) = Board(
        id = id, userId = "u", name = "Board", template = BoardTemplate.Blank, themeAccent = null,
        createdAt = "2026-01-01T00:00:00Z", updatedAt = "2026-01-01T00:00:00Z",
    )
}
