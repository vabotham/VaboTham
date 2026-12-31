package com.vabotham.shared.data

import com.vabotham.core.KntException
import com.vabotham.core.VaboThamJson
import com.vabotham.core.Limits
import com.vabotham.core.UtcTime
import com.vabotham.core.Validation
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class TrelloImportPreview(
    val fileName: String,
    val boardName: String,
    val boardDescription: String = "",
    val lists: Int,
    val openCards: Int,
    val archivedCards: Int,
    val labels: Int,
    val checklistItems: Int,
    val leanJson: String,
)

enum class TrelloImportError {
    UnsupportedFile,
    EmptyOrTooLarge,
    InvalidJson,
    MissingBoardFields,
    TooManyItems,
    EmptyBoardName,
    ListNotObject,
    ListMissingFields,
    EmptyListName,
    ListClosedNotBoolean,
    ListPosNotNumeric,
    TooManyLists,
    LabelsNotArray,
    TooManyLabelsInFile,
    LabelNotObject,
    LabelMissingId,
    LabelNameInvalid,
    LabelColorInvalid,
    LabelLimitExceeded,
    CardNotObject,
    CardMissingFields,
    EmptyCardTitle,
    CardClosedNotBoolean,
    CardDueCompleteNotBoolean,
    CardDescNotString,
    CardPosNotNumeric,
    CardDueTypeInvalid,
    CardDueInvalid,
    CardLabelsNotArray,
    CardLabelsNotStrings,
    CardDueReminderInvalid,
    TooManyCards,
}

sealed interface TrelloParseResult {
    data class Ok(val preview: TrelloImportPreview) : TrelloParseResult
    data class Err(val error: TrelloImportError) : TrelloParseResult
}

/**
 * Strict client-side validator & stripper for Trello board JSON exports (.json only).
 * Drops bloated metadata (actions, members, pluginData, attachments) before sending to POST /import/trello.
 */
object TrelloImportParser {
    const val MAX_IMPORT_BYTES = 2 * 1024 * 1024

    private fun JsonElement.objOrNull(): JsonObject? = this as? JsonObject
    private fun JsonElement.arrOrNull(): JsonArray? = this as? JsonArray
    private fun JsonElement.stringOrNull(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonElement.numberOrNull(): Double? =
        (this as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

    private fun JsonElement.boolOrFalse(): Boolean =
        (this as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull() ?: false

    private fun JsonElement.numberValue(fallback: Double): JsonPrimitive =
        numberOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(fallback)

    private fun JsonElement.isBool(): Boolean =
        (this as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull() != null

    private fun JsonElement.boolOrNull(): Boolean? =
        (this as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull()

    private fun JsonElement.isNumber(): Boolean =
        (this as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull != null

    private fun JsonElement.isIntegral(): Boolean {
        val prim = this as? JsonPrimitive ?: return false
        if (prim.isString) return false
        if (prim.longOrNull != null) return true
        val d = prim.doubleOrNull ?: return false
        return d % 1.0 == 0.0 && d >= Long.MIN_VALUE.toDouble() && d <= Long.MAX_VALUE.toDouble()
    }

    fun parse(fileName: String, rawBytes: ByteArray): TrelloParseResult {
        if (!fileName.lowercase().endsWith(".json")) {
            return TrelloParseResult.Err(TrelloImportError.UnsupportedFile)
        }
        if (rawBytes.isEmpty() || rawBytes.size > MAX_IMPORT_BYTES) {
            return TrelloParseResult.Err(TrelloImportError.EmptyOrTooLarge)
        }
        val root = try {
            VaboThamJson.parseToJsonElement(rawBytes.decodeToString()).objOrNull()
        } catch (_: Exception) {
            null
        } ?: return TrelloParseResult.Err(TrelloImportError.InvalidJson)
        val boardNameRaw = root["name"]?.stringOrNull()
        val listsIn = root["lists"]?.arrOrNull()
        val cardsIn = root["cards"]?.arrOrNull()
        if (boardNameRaw == null || listsIn == null || cardsIn == null) {
            return TrelloParseResult.Err(TrelloImportError.MissingBoardFields)
        }
        if (listsIn.size > Limits.MAX_TRELLO_RAW_ARRAY_ITEMS || cardsIn.size > Limits.MAX_TRELLO_RAW_ARRAY_ITEMS) {
            return TrelloParseResult.Err(TrelloImportError.TooManyItems)
        }
        val boardName = boardNameRaw.trim()
        if (boardName.isEmpty()) return TrelloParseResult.Err(TrelloImportError.EmptyBoardName)
        val boardDescription = root["desc"]?.stringOrNull()?.let { raw ->
            val normalized = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
            Validation.utf8Truncate(normalized, Validation.MAX_BOARD_DESCRIPTION_LEN)
        }.orEmpty()

        val outLists = mutableListOf<JsonObject>()
        val openListIds = mutableSetOf<String>()
        for (entry in listsIn) {
            val lo = entry.objOrNull()
                ?: return TrelloParseResult.Err(TrelloImportError.ListNotObject)
            val lid = lo["id"]?.stringOrNull()
            val lname = lo["name"]?.stringOrNull()
            if (lid == null || lname == null) {
                return TrelloParseResult.Err(TrelloImportError.ListMissingFields)
            }
            if (lname.trim().isEmpty()) return TrelloParseResult.Err(TrelloImportError.EmptyListName)
            lo["closed"]?.takeIf { it !is JsonNull }?.let {
                if (!it.isBool()) return TrelloParseResult.Err(TrelloImportError.ListClosedNotBoolean)
            }
            lo["pos"]?.takeIf { it !is JsonNull }?.let {
                if (!it.isNumber()) return TrelloParseResult.Err(TrelloImportError.ListPosNotNumeric)
            }
            if (lo["closed"]?.boolOrFalse() == true) continue
            openListIds.add(lid)
            outLists.add(
                buildJsonObject {
                    put("id", lid)
                    put("name", lname)
                    put("closed", false)
                    put("pos", lo["pos"]?.numberValue(0.0) ?: JsonPrimitive(0.0))
                },
            )
        }
        if (outLists.size > 30) {
            return TrelloParseResult.Err(TrelloImportError.TooManyLists)
        }

        val outLabels = mutableListOf<JsonObject>()
        var labelCount = 0
        val seenLabelNames = mutableSetOf<String>()
        val labelsElement = root["labels"]
        if (labelsElement != null && labelsElement !is JsonNull) {
            val labelsArr = labelsElement.arrOrNull()
                ?: return TrelloParseResult.Err(TrelloImportError.LabelsNotArray)
            if (labelsArr.size > Limits.MAX_TRELLO_RAW_ARRAY_ITEMS) {
                return TrelloParseResult.Err(TrelloImportError.TooManyLabelsInFile)
            }
            for (entry in labelsArr) {
                val lo = entry.objOrNull()
                    ?: return TrelloParseResult.Err(TrelloImportError.LabelNotObject)
                val lid = lo["id"]?.stringOrNull()
                    ?: return TrelloParseResult.Err(TrelloImportError.LabelMissingId)
                val nameEl = lo["name"]
                if (nameEl != null && nameEl !is JsonNull && nameEl.stringOrNull() == null) {
                    return TrelloParseResult.Err(TrelloImportError.LabelNameInvalid)
                }
                val colorEl = lo["color"]
                if (colorEl != null && colorEl !is JsonNull && colorEl.stringOrNull() == null) {
                    return TrelloParseResult.Err(TrelloImportError.LabelColorInvalid)
                }
                val lname = (nameEl?.stringOrNull() ?: "").trim()
                if (lname.isEmpty()) continue
                val key = lname.lowercase()
                if (!seenLabelNames.add(key)) continue
                if (outLabels.size >= Limits.MAX_TRELLO_TAGS) {
                    return TrelloParseResult.Err(TrelloImportError.LabelLimitExceeded)
                }
                val color = colorEl?.stringOrNull()
                outLabels.add(
                    buildJsonObject {
                        put("id", lid)
                        put("name", Validation.utf8Truncate(lname, Validation.MAX_NAME_LEN))
                        put("color", color?.let(::JsonPrimitive) ?: JsonNull)
                    },
                )
                labelCount++
            }
        }

        val outChecklists = mutableListOf<JsonObject>()
        val clCountsByCard = mutableMapOf<String, Int>()
        root["checklists"]?.arrOrNull()?.forEach { entry ->
            val clo = entry.objOrNull() ?: return@forEach
            val clId = clo["id"]?.stringOrNull() ?: return@forEach
            val idCard = clo["idCard"]?.stringOrNull() ?: return@forEach
            val outItems = mutableListOf<JsonObject>()
            clo["checkItems"]?.arrOrNull()?.forEach { itemEntry ->
                val io = itemEntry.objOrNull() ?: return@forEach
                val iname = io["name"]?.stringOrNull() ?: return@forEach
                outItems.add(
                    buildJsonObject {
                        put("name", iname)
                        put("state", io["state"]?.stringOrNull() ?: "incomplete")
                        put("pos", io["pos"]?.numberValue(0.0) ?: JsonPrimitive(0.0))
                    },
                )
            }
            clCountsByCard[idCard] = (clCountsByCard[idCard] ?: 0) + outItems.size
            outChecklists.add(
                buildJsonObject {
                    put("id", clId)
                    put("idCard", idCard)
                    put("pos", clo["pos"]?.numberValue(0.0) ?: JsonPrimitive(0.0))
                    put("checkItems", JsonArray(outItems))
                },
            )
        }

        val outCards = mutableListOf<JsonObject>()
        var openCards = 0
        var archivedCards = 0
        var openClItems = 0
        for (entry in cardsIn) {
            val co = entry.objOrNull()
                ?: return TrelloParseResult.Err(TrelloImportError.CardNotObject)
            val cid = co["id"]?.stringOrNull()
            val cname = co["name"]?.stringOrNull()
            val idList = co["idList"]?.stringOrNull()
            if (cid == null || cname == null || idList == null) {
                return TrelloParseResult.Err(TrelloImportError.CardMissingFields)
            }
            if (cname.trim().isEmpty()) return TrelloParseResult.Err(TrelloImportError.EmptyCardTitle)
            co["closed"]?.takeIf { it !is JsonNull }?.let {
                if (!it.isBool()) return TrelloParseResult.Err(TrelloImportError.CardClosedNotBoolean)
            }
            co["dueComplete"]?.takeIf { it !is JsonNull }?.let {
                if (!it.isBool()) return TrelloParseResult.Err(TrelloImportError.CardDueCompleteNotBoolean)
            }
            co["desc"]?.takeIf { it !is JsonNull }?.let {
                if (it.stringOrNull() == null) return TrelloParseResult.Err(TrelloImportError.CardDescNotString)
            }
            co["pos"]?.takeIf { it !is JsonNull }?.let {
                if (!it.isNumber()) return TrelloParseResult.Err(TrelloImportError.CardPosNotNumeric)
            }
            co["due"]?.takeIf { it !is JsonNull }?.let {
                val dueRaw = it.stringOrNull()
                    ?: return TrelloParseResult.Err(TrelloImportError.CardDueTypeInvalid)
                if (dueRaw.isNotEmpty()) {
                    try { UtcTime.parseIsoOffsetToUtcEpochSecs(dueRaw) } catch (_: KntException) {
                        return TrelloParseResult.Err(TrelloImportError.CardDueInvalid)
                    }
                }
            }
            co["idLabels"]?.takeIf { it !is JsonNull }?.let {
                val arr = it.arrOrNull()
                    ?: return TrelloParseResult.Err(TrelloImportError.CardLabelsNotArray)
                if (arr.any { el -> el.stringOrNull() == null }) {
                    return TrelloParseResult.Err(TrelloImportError.CardLabelsNotStrings)
                }
            }
            val dueReminderEl = co["dueReminder"]?.takeIf { it !is JsonNull }
            if (dueReminderEl != null && !dueReminderEl.isIntegral()) {
                return TrelloParseResult.Err(TrelloImportError.CardDueReminderInvalid)
            }
            if (idList !in openListIds) continue
            val closed = co["closed"]?.boolOrFalse() == true
            if (closed) {
                archivedCards++
            } else {
                openCards++
                openClItems += clCountsByCard[cid] ?: 0
            }
            val dueReminder = co["dueReminder"]?.let { el ->
                val prim = el as? JsonPrimitive
                if (prim != null && !prim.isString) prim.longOrNull ?: prim.doubleOrNull?.toLong() else null
            }
            outCards.add(
                buildJsonObject {
                    put("id", cid)
                    put("idList", idList)
                    put("name", cname)
                    put("desc", co["desc"]?.stringOrNull().orEmpty())
                    put("closed", closed)
                    put("pos", co["pos"]?.numberValue(0.0) ?: JsonPrimitive(0.0))
                    val due = co["due"]?.stringOrNull()
                    put("due", due?.let(::JsonPrimitive) ?: JsonNull)
                    put("dueComplete", co["dueComplete"]?.boolOrFalse() ?: false)
                    put("dueReminder", dueReminder?.let(::JsonPrimitive) ?: JsonNull)
                    put("idLabels", co["idLabels"]?.arrOrNull() ?: JsonArray(emptyList()))
                },
            )
        }
        if (openCards > 500) {
            return TrelloParseResult.Err(TrelloImportError.TooManyCards)
        }

        val prefs = root["prefs"]?.objOrNull()
        val bg = prefs?.get("background")?.stringOrNull()
        val lean = buildJsonObject {
            put("name", boardName)
            put("lists", JsonArray(outLists))
            put("cards", JsonArray(outCards))
            put("labels", JsonArray(outLabels))
            put("checklists", JsonArray(outChecklists))
            if (!bg.isNullOrBlank()) {
                put("prefs", buildJsonObject { put("background", bg) })
            }
        }
        return TrelloParseResult.Ok(
            TrelloImportPreview(
                fileName = fileName,
                boardName = boardName,
                boardDescription = boardDescription,
                lists = outLists.size,
                openCards = openCards,
                archivedCards = archivedCards,
                labels = labelCount,
                checklistItems = openClItems,
                leanJson = lean.toString(),
            ),
        )
    }
}
