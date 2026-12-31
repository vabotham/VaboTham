package com.vabotham.shared

import com.vabotham.shared.data.TrelloImportParser
import com.vabotham.shared.data.TrelloParseResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TrelloImportParserTest {
    @Test
    fun parsesAndStripsTrelloExportMetadata() {
        val raw = """
            {
              "name": "  Roadmap  ",
              "desc": "  Quarterly goals\r\nTeam plan  ",
              "actions": [{"id":"a1"}],
              "members": [{"id":"m1"}],
              "lists": [
                {"id":"l1","name":"Todo","pos":1},
                {"id":"l2","name":"Closed","closed":true,"pos":2}
              ],
              "labels": [
                {"id":"lab1","name":"Bug","color":"red_dark"},
                {"id":"lab2","name":"  ","color":"blue"}
              ],
              "cards": [
                {"id":"c1","name":"Active","idList":"l1","desc":"details","pos":2,
                 "due":"2026-12-25T15:30:00+05:30","dueReminder":10,"idLabels":["lab1"]},
                {"id":"c2","name":"Archived","idList":"l1","closed":true,"pos":1},
                {"id":"c3","name":"In closed list","idList":"l2","pos":1}
              ],
              "checklists": [
                {"id":"cl1","idCard":"c1","pos":1,"checkItems":[
                  {"name":"Step A","state":"incomplete","pos":1},
                  {"name":"Step B","state":"complete","pos":2}
                ]}
              ],
              "prefs": {"background": "blue", "extra": "dropped"}
            }
        """.trimIndent()
        val result = TrelloImportParser.parse("board.json", raw.encodeToByteArray())
        val ok = assertIs<TrelloParseResult.Ok>(result)
        val preview = ok.preview
        assertEquals("Roadmap", preview.boardName)
        assertEquals("Quarterly goals\nTeam plan", preview.boardDescription)
        assertEquals(1, preview.lists)
        assertEquals(1, preview.openCards)
        assertEquals(1, preview.archivedCards)
        assertEquals(1, preview.labels)
        assertEquals(2, preview.checklistItems)
        assertFalse(preview.leanJson.contains("actions"))
        assertFalse(preview.leanJson.contains("members"))
        assertFalse(preview.leanJson.contains("extra"))
        assertTrue(preview.leanJson.contains("Roadmap"))
        assertTrue(preview.leanJson.contains("c2"))
        assertFalse(preview.leanJson.contains("c3"))
    }

    @Test
    fun rejectsInvalidExportsAndOversizedFiles() {
        assertIs<TrelloParseResult.Err>(TrelloImportParser.parse("board.txt", "{}".encodeToByteArray()))
        assertIs<TrelloParseResult.Err>(TrelloImportParser.parse("board.json", ByteArray(0)))
        assertIs<TrelloParseResult.Err>(
            TrelloImportParser.parse("board.json", ByteArray(TrelloImportParser.MAX_IMPORT_BYTES + 1)),
        )
        assertIs<TrelloParseResult.Err>(TrelloImportParser.parse("board.json", "{not json".encodeToByteArray()))
        assertIs<TrelloParseResult.Err>(
            TrelloImportParser.parse("board.json", """{"name":"","lists":[],"cards":[]}""".encodeToByteArray()),
        )
        assertIs<TrelloParseResult.Err>(
            TrelloImportParser.parse("board.json", """{"name":"X","lists":[{}],"cards":[]}""".encodeToByteArray()),
        )
    }

    @Test
    fun rejectsMalformedFieldsAndQuotas() {
        assertIs<TrelloParseResult.Err>(
            TrelloImportParser.parse(
                "b.json",
                """{"name":"X","lists":[{"id":"l1","name":"L"}],"cards":[{"id":"c1","name":" ","idList":"l1"}]}""".encodeToByteArray(),
            ),
        )
        assertIs<TrelloParseResult.Err>(
            TrelloImportParser.parse(
                "b.json",
                """{"name":"X","lists":[{"id":"l1","name":"L","closed":"yes"}],"cards":[]}""".encodeToByteArray(),
            ),
        )
        assertIs<TrelloParseResult.Err>(
            TrelloImportParser.parse(
                "b.json",
                """{"name":"X","lists":[{"id":"l1","name":"L"}],"cards":[{"id":"c1","name":"C","idList":"l1","due":"bad"}]}""".encodeToByteArray(),
            ),
        )
        val labels = (1..201).joinToString(",") { """{"id":"l$it","name":"Label $it","color":"blue"}""" }
        assertIs<TrelloParseResult.Err>(
            TrelloImportParser.parse(
                "b.json",
                """{"name":"X","lists":[],"cards":[],"labels":[$labels]}""".encodeToByteArray(),
            ),
        )
    }
}
