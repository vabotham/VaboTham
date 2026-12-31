package com.vabotham.server.routes

import com.vabotham.core.KntException
import com.vabotham.core.Limits
import com.vabotham.core.UtcTime
import com.vabotham.core.Validation
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal

class TrelloParseException(override val message: String, val quotaExceeded: Boolean) : RuntimeException(message)

data class ParsedTag(val trelloId: String, val name: String, val colorHex: String)
data class ParsedChecklistItem(val text: String, val isDone: Boolean, val pos: Double)
data class ParsedReminder(val triggerAtUtc: String)
class ParsedCard {
    var title: String = ""
    var descriptionMd: String = ""
    var pos: Double = 0.0
    var isArchived: Boolean = false
    var dueAtUtc: String? = null
    var reminder: ParsedReminder? = null
    val tagIndices: MutableList<Int> = ArrayList()
    val checklistItems: MutableList<ParsedChecklistItem> = ArrayList()
}
class ParsedLane {
    var trelloId: String = ""
    var name: String = ""
    var pos: Double = 0.0
    var isDone: Boolean = false
    val cards: MutableList<ParsedCard> = ArrayList()
}
class ParsedBoard {
    var name: String = ""
    var description: String = ""
    var themeAccent: String? = null
    val tags: MutableList<ParsedTag> = ArrayList()
    val lanes: MutableList<ParsedLane> = ArrayList()
    var activeCardCount: Int = 0
    var archivedCardCount: Int = 0
    var checklistItemCount: Int = 0
    var reminderCount: Int = 0
}

private data class RawChecklist(
    val pos: Double,
    val items: List<ParsedChecklistItem>,
)

object TrelloParser {
    private fun validation(message: String) = TrelloParseException(message, quotaExceeded = false)
    private fun quota(message: String) = TrelloParseException(message, quotaExceeded = true)

    private fun toLowerAscii(value: String): String = buildString(value.length) {
        for (ch in value) append(if (ch in 'A'..'Z') (ch.code + 32).toChar() else ch)
    }

    fun mapTrelloColor(raw: String): String {
        var color = toLowerAscii(Validation.trim(raw))
        for (suffix in listOf("_dark", "_light")) {
            if (color.length > suffix.length && color.endsWith(suffix)) {
                color = color.dropLast(suffix.length)
            }
        }
        return when (color) {
            "purple" -> "#A855F7"
            "pink" -> "#EC4899"
            "sky" -> "#0EA5E9"
            "green" -> "#22C55E"
            "blue" -> "#3B82F6"
            "lime" -> "#84CC16"
            "orange" -> "#F97316"
            "yellow" -> "#F59E0B"
            "red" -> "#EF4444"
            "black" -> "#64748B"
            else -> "#64748B"
        }
    }

    fun isDoneLaneName(name: String): Boolean {
        val lower = toLowerAscii(Validation.trim(name))
        return lower == "done" || lower == "completed"
    }

    private fun normalizeTrelloName(field: String, raw: String, maxLen: Int): String {
        val trimmed = Validation.trim(raw)
        if (trimmed.isEmpty()) throw validation("$field cannot be empty")
        return Validation.utf8Truncate(trimmed, maxLen)
    }

    private fun JsonObject.hasNonNullField(name: String): Boolean {
        val element = this[name]
        return element != null && element !is JsonNull
    }

    private fun JsonElement?.stringOrNull(): String? =
        if (this is JsonPrimitive && this.isString) content else null

    private fun JsonElement?.isJsonNumber(): Boolean {
        if (this !is JsonPrimitive || this.isString) return false
        return content.toDoubleOrNull() != null
    }

    private fun JsonElement?.isJsonBoolean(): Boolean =
        this is JsonPrimitive && !this.isString && (content == "true" || content == "false")

    private fun JsonElement?.integralOrNull(): Long? {
        if (this !is JsonPrimitive || this.isString) return null
        content.toLongOrNull()?.let { return it }
        // Accept whole-valued reals like 10.0 / 1e3 within int64 range.
        val decimal = try {
            BigDecimal(content)
        } catch (_: NumberFormatException) {
            return null
        }
        val normalized = decimal.stripTrailingZeros()
        if (normalized.scale() > 0) return null
        return try {
            normalized.longValueExact()
        } catch (_: ArithmeticException) {
            null
        }
    }

    private fun comparePos(a: Double, b: Double): Int = when {
        a < b -> -1
        b < a -> 1
        else -> 0
    }

    private fun <T> sortByPos(items: List<T>, posOf: (T) -> Double): List<T> =
        items.sortedWith(Comparator { a, b -> comparePos(posOf(a), posOf(b)) })

    private fun numberValue(element: JsonElement, message: String): Double {
        if (!element.isJsonNumber()) throw validation(message)
        return element.jsonPrimitive.content.toDouble()
    }

    fun parse(
        root: JsonObject,
        nameOverride: String?,
        accentOverride: String?,
        includeArchived: Boolean,
        descriptionOverride: String? = null,
    ): ParsedBoard {
        val listsJson = root["lists"]
        val cardsJson = root["cards"]
        if (root["name"].stringOrNull() == null || listsJson !is JsonArray || cardsJson !is JsonArray) {
            throw validation("Invalid Trello board export: expected 'name' string, 'lists' array, and 'cards' array")
        }
        if (listsJson.size > Limits.MAX_TRELLO_RAW_ARRAY_ITEMS || cardsJson.size > Limits.MAX_TRELLO_RAW_ARRAY_ITEMS) {
            throw quota("Trello export exceeds maximum supported item count")
        }

        val board = ParsedBoard()
        if (nameOverride != null && Validation.trim(nameOverride).isNotEmpty()) {
            try {
                board.name = Validation.validateNonEmpty("board name", nameOverride, Validation.MAX_NAME_LEN)
            } catch (e: KntException) {
                throw validation(e.message)
            }
        } else {
            board.name = normalizeTrelloName("board name", root["name"].stringOrNull()!!, Validation.MAX_NAME_LEN)
        }

        if (descriptionOverride != null) {
            try {
                board.description = Validation.validateBoardDescription(descriptionOverride)
            } catch (e: KntException) {
                throw validation(e.message)
            }
        } else {
            val descEl = root["desc"]
            if (descEl != null && descEl !is JsonNull) {
                val rawDesc = descEl.stringOrNull()
                    ?: throw validation("Invalid Trello export: board 'desc' must be a string or null")
                val normalized = Validation.trim(rawDesc.replace("\r\n", "\n").replace('\r', '\n'))
                board.description = Validation.utf8Truncate(normalized, Validation.MAX_BOARD_DESCRIPTION_LEN)
            }
        }

        if (accentOverride != null && accentOverride.isNotEmpty()) {
            try {
                board.themeAccent = Validation.validateHexColor(accentOverride)
            } catch (e: KntException) {
                throw validation(e.message)
            }
        } else {
            val prefs = root["prefs"]
            if (prefs is JsonObject) {
                val background = prefs["background"].stringOrNull()
                if (background != null) {
                    val bg = toLowerAscii(background)
                    if (bg in setOf("purple", "pink", "sky", "green", "blue", "lime", "orange", "yellow", "red")) {
                        board.themeAccent = mapTrelloColor(bg)
                    }
                }
            }
        }

        // 1. Labels (optional array; deduplicated case-insensitively by name).
        val labelToIndex = LinkedHashMap<String, Int>()
        val seenLabelNamesLower = HashSet<String>()
        val labelsElement = root["labels"]
        if (labelsElement != null && labelsElement !is JsonNull) {
            if (labelsElement !is JsonArray) throw validation("Invalid Trello export: 'labels' must be an array")
            if (labelsElement.size > Limits.MAX_TRELLO_RAW_ARRAY_ITEMS) {
                throw quota("Trello export contains too many labels")
            }
            for (element in labelsElement) {
                if (element !is JsonObject) throw validation("Invalid Trello export: each label must be an object")
                val id = element["id"].stringOrNull()
                    ?: throw validation("Invalid Trello export: each label must have a string 'id'")
                if (element.hasNonNullField("name") && element["name"].stringOrNull() == null) {
                    throw validation("Invalid Trello export: label 'name' must be a string or null")
                }
                if (element.hasNonNullField("color") && element["color"].stringOrNull() == null) {
                    throw validation("Invalid Trello export: label 'color' must be a string or null")
                }
                val rawName = element["name"].stringOrNull() ?: ""
                val trimmed = Validation.trim(rawName)
                if (trimmed.isEmpty()) continue
                val labelName = Validation.utf8Truncate(trimmed, Validation.MAX_NAME_LEN)
                val key = toLowerAscii(labelName)
                if (seenLabelNamesLower.contains(key)) {
                    val existingIndex = board.tags.indexOfFirst { toLowerAscii(it.name) == key }
                    if (existingIndex >= 0) labelToIndex[id] = existingIndex
                    continue
                }
                if (board.tags.size >= Limits.MAX_TRELLO_TAGS) {
                    throw quota("Trello export exceeds maximum of 200 labels")
                }
                val colorRaw = element["color"].stringOrNull() ?: ""
                val index = board.tags.size
                board.tags.add(ParsedTag(id, labelName, mapTrelloColor(colorRaw)))
                labelToIndex[id] = index
                seenLabelNamesLower.add(key)
            }
        }

        // 2. Checklists (optional array; grouped by card ID).
        val cardChecklists = LinkedHashMap<String, MutableList<RawChecklist>>()
        val checklistsElement = root["checklists"]
        if (checklistsElement != null && checklistsElement !is JsonNull) {
            if (checklistsElement !is JsonArray) throw validation("Invalid Trello export: 'checklists' must be an array")
            if (checklistsElement.size > Limits.MAX_TRELLO_RAW_ARRAY_ITEMS) {
                throw quota("Trello export contains too many checklists")
            }
            for (element in checklistsElement) {
                if (element !is JsonObject) {
                    throw validation("Invalid Trello export: each checklist requires string 'id' and 'idCard'")
                }
                val checklistId = element["id"].stringOrNull()
                val idCard = element["idCard"].stringOrNull()
                if (checklistId == null || idCard == null) {
                    throw validation("Invalid Trello export: each checklist requires string 'id' and 'idCard'")
                }
                var pos = 0.0
                if (element.hasNonNullField("pos")) {
                    pos = numberValue(element["pos"]!!, "Invalid Trello export: checklist 'pos' must be numeric")
                }
                val items = ArrayList<ParsedChecklistItem>()
                val checkItems = element["checkItems"]
                if (checkItems != null && checkItems !is JsonNull) {
                    if (checkItems !is JsonArray) {
                        throw validation("Invalid Trello export: checklist 'checkItems' must be an array")
                    }
                    for (itemElement in checkItems) {
                        if (itemElement !is JsonObject) {
                            throw validation("Invalid Trello export: each checkItem requires a string 'name'")
                        }
                        val rawName = itemElement["name"].stringOrNull()
                            ?: throw validation("Invalid Trello export: each checkItem requires a string 'name'")
                        val trimmed = Validation.trim(rawName)
                        if (trimmed.isEmpty()) continue
                        val text = Validation.utf8Truncate(trimmed, Validation.MAX_CHECKLIST_TEXT_LEN)
                        var isDone = false
                        if (itemElement.hasNonNullField("state")) {
                            val state = itemElement["state"].stringOrNull()
                                ?: throw validation("Invalid Trello export: checkItem 'state' must be a string")
                            isDone = toLowerAscii(state) == "complete"
                        }
                        var itemPos = 0.0
                        if (itemElement.hasNonNullField("pos")) {
                            itemPos = numberValue(
                                itemElement["pos"]!!,
                                "Invalid Trello export: checkItem 'pos' must be numeric",
                            )
                        }
                        items.add(ParsedChecklistItem(text, isDone, itemPos))
                    }
                }
                val sortedItems = if (checkItems != null && checkItems !is JsonNull) {
                    sortByPos(items) { it.pos }
                } else {
                    items
                }
                cardChecklists.getOrPut(idCard) { ArrayList() }.add(
                    RawChecklist(pos, sortedItems),
                )
            }
        }

        // 3. Lists -> Lanes (open lists only, sorted by pos).
        var listToLaneIndex = LinkedHashMap<String, Int>()
        for (element in listsJson) {
            if (element !is JsonObject) {
                throw validation("Invalid Trello export: each list requires string 'id' and 'name'")
            }
            val lid = element["id"].stringOrNull()
            val rawName = element["name"].stringOrNull()
            if (lid == null || rawName == null) {
                throw validation("Invalid Trello export: each list requires string 'id' and 'name'")
            }
            var closed = false
            if (element.hasNonNullField("closed")) {
                if (!element["closed"]!!.isJsonBoolean()) {
                    throw validation("Invalid Trello export: list 'closed' must be boolean")
                }
                closed = element["closed"]!!.jsonPrimitive.content == "true"
            }
            if (closed) continue
            if (listToLaneIndex.containsKey(lid)) continue
            if (board.lanes.size >= Limits.MAX_TRELLO_LANES) {
                throw quota("Trello export exceeds maximum of 30 active lanes")
            }
            val laneName = normalizeTrelloName("lane name", rawName, Validation.MAX_NAME_LEN)
            var pos = (board.lanes.size + 1).toDouble()
            if (element.hasNonNullField("pos")) {
                pos = numberValue(element["pos"]!!, "Invalid Trello export: list 'pos' must be numeric")
            }
            val lane = ParsedLane().apply {
                trelloId = lid
                name = laneName
                this.pos = pos
                isDone = isDoneLaneName(laneName)
            }
            listToLaneIndex[lid] = board.lanes.size
            board.lanes.add(lane)
        }
        board.lanes.sortWith(Comparator { a, b -> comparePos(a.pos, b.pos) })
        listToLaneIndex = LinkedHashMap<String, Int>().also { map ->
            for (i in board.lanes.indices) map[board.lanes[i].trelloId] = i
        }

        // 4. Cards (sorted by pos per lane).
        for (element in cardsJson) {
            if (element !is JsonObject) {
                throw validation("Invalid Trello export: each card requires string 'id', 'name', and 'idList'")
            }
            val cardTrelloId = element["id"].stringOrNull()
            val rawName = element["name"].stringOrNull()
            val idList = element["idList"].stringOrNull()
            if (cardTrelloId == null || rawName == null || idList == null) {
                throw validation("Invalid Trello export: each card requires string 'id', 'name', and 'idList'")
            }
            var closed = false
            if (element.hasNonNullField("closed")) {
                if (!element["closed"]!!.isJsonBoolean()) {
                    throw validation("Invalid Trello export: card 'closed' must be boolean")
                }
                closed = element["closed"]!!.jsonPrimitive.content == "true"
            }
            if (closed && !includeArchived) continue
            val laneIndex = listToLaneIndex[idList] ?: continue
            val lane = board.lanes[laneIndex]
            if (!closed && board.activeCardCount >= Limits.MAX_TRELLO_ACTIVE_CARDS) {
                throw quota("Trello export exceeds maximum of 500 active cards")
            }
            if (closed && board.archivedCardCount >= Limits.MAX_TRELLO_ARCHIVED_CARDS) {
                throw quota("Trello export exceeds maximum of 500 archived cards")
            }
            val card = ParsedCard()
            card.title = normalizeTrelloName("card title", rawName, Validation.MAX_CARD_TITLE_LEN)
            card.isArchived = closed
            if (element.hasNonNullField("desc")) {
                val desc = element["desc"].stringOrNull()
                    ?: throw validation("Invalid Trello export: card 'desc' must be a string")
                card.descriptionMd = Validation.utf8Truncate(desc, Validation.MAX_DESCRIPTION_LEN)
            }
            if (element.hasNonNullField("pos")) {
                card.pos = numberValue(element["pos"]!!, "Invalid Trello export: card 'pos' must be numeric")
            }
            var dueComplete = false
            if (element.hasNonNullField("dueComplete")) {
                if (!element["dueComplete"]!!.isJsonBoolean()) {
                    throw validation("Invalid Trello export: card 'dueComplete' must be boolean")
                }
                dueComplete = element["dueComplete"]!!.jsonPrimitive.content == "true"
            }
            var dueEpoch: Long? = null
            if (element.hasNonNullField("due")) {
                val dueRaw = element["due"].stringOrNull()
                    ?: throw validation("Invalid Trello export: card 'due' must be an ISO-8601 string or null")
                if (dueRaw.isNotEmpty()) {
                    try {
                        val parsed = UtcTime.parseIsoOffsetToUtcEpochSecs(dueRaw)
                        dueEpoch = parsed
                        card.dueAtUtc = UtcTime.formatUtcIsoEpoch(parsed)
                    } catch (_: KntException) {
                        throw validation("Invalid Trello export: card 'due' timestamp is invalid")
                    }
                }
            }
            if (dueEpoch != null && !dueComplete && !closed && !lane.isDone && element.hasNonNullField("dueReminder")) {
                val dueReminder = element["dueReminder"]!!.integralOrNull()
                    ?: throw validation("Invalid Trello export: card 'dueReminder' must be an integer or null")
                if (dueReminder >= 0 && dueReminder <= Limits.MAX_TRELLO_DUE_REMINDER_MINUTES) {
                    val triggerSecs = dueEpoch - dueReminder * 60L
                    if (triggerSecs > 0) {
                        card.reminder = ParsedReminder(UtcTime.formatUtcIsoEpoch(triggerSecs))
                        board.reminderCount++
                    }
                }
            }
            if (element.hasNonNullField("idLabels")) {
                val idLabels = element["idLabels"]
                if (idLabels !is JsonArray) {
                    throw validation("Invalid Trello export: card 'idLabels' must be an array")
                }
                val seenTagIndices = HashSet<Int>()
                for (labelElement in idLabels) {
                    val labelId = labelElement.stringOrNull()
                        ?: throw validation("Invalid Trello export: card 'idLabels' entries must be strings")
                    val index = labelToIndex[labelId]
                    if (index != null && seenTagIndices.add(index)) card.tagIndices.add(index)
                }
            }
            val checklists = cardChecklists[cardTrelloId]
            if (checklists != null) {
                val sorted = sortByPos(checklists) { it.pos }
                outer@ for (checklist in sorted) {
                    for (item in checklist.items) {
                        if (card.checklistItems.size >= Limits.MAX_TRELLO_CHECKLISTS_PER_CARD) break@outer
                        card.checklistItems.add(item)
                        board.checklistItemCount++
                    }
                }
            }
            if (closed) board.archivedCardCount++ else board.activeCardCount++
            lane.cards.add(card)
        }
        for (lane in board.lanes) {
            lane.cards.sortWith(Comparator { a, b -> comparePos(a.pos, b.pos) })
        }
        return board
    }
}
