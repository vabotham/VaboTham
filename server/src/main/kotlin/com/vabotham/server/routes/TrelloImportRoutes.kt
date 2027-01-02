package com.vabotham.server.routes

import com.vabotham.core.BoardBackgroundPreset
import com.vabotham.core.BoardIcons
import com.vabotham.core.LanePrefixSpec
import com.vabotham.core.Limits
import com.vabotham.core.UtcTime
import com.vabotham.core.UuidV7
import com.vabotham.core.VaboThamJson
import com.vabotham.server.auth.userId
import com.vabotham.server.events.EventPublisher
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.receiveJsonObject
import com.vabotham.server.service.loadBoardDetailPayload
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

private data class PendingTrelloCard(
    val cardId: String,
    val laneId: String,
    val title: String,
    val descriptionMd: String,
    val position: String,
    val dueAtStr: String,
    val completedAtStr: String,
    val isArchived: Boolean,
    val cardTagIds: List<String>,
    val checklistIds: List<String>,
)

fun Route.trelloImportRoutes(db: Db, events: EventPublisher) {
    post("/import/trello") {
        val root = call.receiveJsonObject(
            emptyMessage = "empty request body",
            invalidJsonMessage = "invalid JSON object body",
        )
        var trelloRoot: JsonObject = root
        var nameOverride: String? = null
        var descriptionOverride: String? = null
        var accentOverride: String? = null
        var includeArchived = false
        var backgroundPreset = BoardBackgroundPreset.Default.id
        var boardPrefix: LanePrefixSpec = BoardIcons.resolve()
        if (root.containsKey("trello_board")) {
            val wrapper = root["trello_board"]
            if (wrapper !is JsonObject) throw ApiException.validation("trello_board must be a JSON object")
            trelloRoot = wrapper
            if (root.hasNonNull("name")) {
                if (!root.isTextual("name")) throw ApiException.validation("name must be a string")
                nameOverride = root.stringField("name")
            }
            if (root.hasNonNull("description")) {
                if (!root.isTextual("description")) throw ApiException.validation("description must be a string")
                descriptionOverride = root.stringField("description")
            }
            if (root.hasNonNull("theme_accent")) {
                if (!root.isTextual("theme_accent")) throw ApiException.validation("theme_accent must be a string")
                accentOverride = root.stringField("theme_accent")
            }
            if (root.hasNonNull("background_preset")) {
                if (!root.isTextual("background_preset")) throw ApiException.validation("background_preset must be a string")
                val raw = root.stringField("background_preset")!!
                if (!BoardBackgroundPreset.isValid(raw)) {
                    throw ApiException.validation("invalid background_preset")
                }
                backgroundPreset = raw
            }
            if (root.hasNonNull("include_archived")) {
                includeArchived = root.booleanField("include_archived")
                    ?: throw ApiException.validation("include_archived must be a boolean")
            }
            boardPrefix = parseBoardPrefixCreate(root)
        }
        // Raw Trello board exports carry their own 24-char hex top-level "id"; only the
        // wrapped {trello_board: ...} envelope treats top-level "id" as a client UUID.
        val boardId = if (root.containsKey("trello_board")) {
            resolveCreateId(call, root)
        } else {
            resolveCreateId(call, null)
        }
        val parsed = try {
            TrelloParser.parse(trelloRoot, nameOverride, accentOverride, includeArchived, descriptionOverride)
        } catch (e: TrelloParseException) {
            if (e.quotaExceeded) throw ApiException.quotaExceeded(e.message)
            throw ApiException.validation(e.message)
        }
        val uid = call.userId
        val now = UtcTime.nowUtcIso()
        var publishBoard = false
        var publishReminder = false

        val result = db.txForUser(uid) { conn ->
            conn.lockUserQuota("board_quota", uid)
            if (parsed.reminderCount > 0) conn.lockUserQuota("reminder_quota", uid)
            val activeCount = conn.query(
                "SELECT COUNT(*)::bigint AS cnt FROM boards WHERE user_id = \$1 AND deleted_at IS NULL",
                uid,
            ).first().long("cnt")
            val existing = conn.query("SELECT $BOARD_COLS FROM boards WHERE id = \$1::uuid", boardId)
            if (existing.isNotEmpty()) {
                if (existing[0].str("user_id") != uid) {
                    throw ApiException.conflict("identifier already owned by another account")
                }
                val detail = loadBoardDetailPayload(conn, boardId, uid)?.let {
                    VaboThamJson.parseToJsonElement(it).jsonObject
                }
                if (detail != null) return@txForUser HttpStatusCode.OK to detail
                // Soft-deleted existing board: preserve the legacy board-only retry shape.
                return@txForUser HttpStatusCode.OK to buildJsonObject {
                    put("board", existing[0].toJsonObject())
                    put("lanes", JsonArray(emptyList()))
                    put("cards", JsonArray(emptyList()))
                    put("tags", JsonArray(emptyList()))
                }
            }
            if (activeCount >= Limits.MAX_BOARDS_PER_USER) {
                throw ApiException.quotaExceeded("maximum of 25 active boards reached")
            }
            ensureUserReminderQuota(conn, uid, parsed.reminderCount)

            val boardRow = conn.query(
                "INSERT INTO boards (id, user_id, name, description, template, theme_accent, prefix_mode, icon_kind, icon_value, background_preset, created_at, updated_at) " +
                    "VALUES (\$1::uuid, \$2, \$3, \$4, 'blank', NULLIF(\$5, ''), \$6, \$7, \$8, \$9, \$10::timestamptz, \$10::timestamptz) RETURNING $BOARD_COLS",
                boardId, uid, parsed.name, parsed.description, parsed.themeAccent ?: "", boardPrefix.mode, boardPrefix.iconKind, boardPrefix.iconValue, backgroundPreset, now,
            ).first()

            val tagIds = List(parsed.tags.size) { UuidV7.generate() }
            val tagsJson = if (parsed.tags.isEmpty()) {
                emptyList()
            } else {
                val insertedTags = conn.query(
                    "INSERT INTO tags (id, user_id, board_id, name, color, created_at, updated_at) " +
                        "SELECT id, \$1, \$2::uuid, name, color, \$3::timestamptz, \$3::timestamptz " +
                        "FROM unnest(\$4::uuid[], \$5::text[], \$6::text[]) AS u(id, name, color) " +
                        "RETURNING $TAG_COLS",
                    uid,
                    boardId,
                    now,
                    conn.uuidArray(tagIds),
                    conn.textArray(parsed.tags.map { it.name }),
                    conn.textArray(parsed.tags.map { it.colorHex }),
                ).associateBy { it.str("id") }
                tagIds.map { insertedTags.getValue(it) }
            }

            val laneRanks = initialRanks(parsed.lanes.size)
            val laneIds = List(parsed.lanes.size) { UuidV7.generate() }
            val lanesJson = if (parsed.lanes.isEmpty()) {
                emptyList()
            } else {
                val insertedLanes = conn.query(
                    "INSERT INTO lanes (id, user_id, board_id, name, position, is_collapsed, is_done, created_at, updated_at) " +
                        "SELECT id, \$1, \$2::uuid, name, pos, FALSE, is_done, \$3::timestamptz, \$3::timestamptz " +
                        "FROM unnest(\$4::uuid[], \$5::text[], \$6::text[], \$7::boolean[]) AS u(id, name, pos, is_done) " +
                        "RETURNING $LANE_COLS",
                    uid,
                    boardId,
                    now,
                    conn.uuidArray(laneIds),
                    conn.textArray(parsed.lanes.map { it.name }),
                    conn.textArray(laneRanks),
                    conn.booleanArray(parsed.lanes.map { it.isDone }),
                ).associateBy { it.str("id") }
                laneIds.map { insertedLanes.getValue(it) }
            }

            val pendingCards = ArrayList<PendingTrelloCard>(parsed.activeCardCount + parsed.archivedCardCount)
            val tagRelCardIds = ArrayList<String>()
            val tagRelTagIds = ArrayList<String>()
            val clIds = ArrayList<String>(parsed.checklistItemCount)
            val clCardIds = ArrayList<String>(parsed.checklistItemCount)
            val clTexts = ArrayList<String>(parsed.checklistItemCount)
            val clDone = ArrayList<Boolean>(parsed.checklistItemCount)
            val clPositions = ArrayList<String>(parsed.checklistItemCount)
            val remIds = ArrayList<String>(parsed.reminderCount)
            val remCardIds = ArrayList<String>(parsed.reminderCount)
            val remTriggers = ArrayList<String>(parsed.reminderCount)

            for (li in parsed.lanes.indices) {
                val parsedLane = parsed.lanes[li]
                val laneId = laneIds[li]
                val cardRanks = initialRanks(parsedLane.cards.size)
                for (ci in parsedLane.cards.indices) {
                    val parsedCard = parsedLane.cards[ci]
                    val cardId = UuidV7.generate()
                    val cardTagIds = parsedCard.tagIndices.map { tagIds[it] }
                    for (tid in cardTagIds) {
                        tagRelCardIds.add(cardId)
                        tagRelTagIds.add(tid)
                    }
                    val checklistRanks = initialRanks(parsedCard.checklistItems.size)
                    val cardChecklistIds = ArrayList<String>(parsedCard.checklistItems.size)
                    for (ki in parsedCard.checklistItems.indices) {
                        val item = parsedCard.checklistItems[ki]
                        val itemId = UuidV7.generate()
                        cardChecklistIds.add(itemId)
                        clIds.add(itemId)
                        clCardIds.add(cardId)
                        clTexts.add(item.text)
                        clDone.add(item.isDone)
                        clPositions.add(checklistRanks[ki])
                    }
                    parsedCard.reminder?.let { reminder ->
                        remIds.add(UuidV7.generate())
                        remCardIds.add(cardId)
                        remTriggers.add(reminder.triggerAtUtc)
                    }
                    pendingCards.add(
                        PendingTrelloCard(
                            cardId = cardId,
                            laneId = laneId,
                            title = parsedCard.title,
                            descriptionMd = parsedCard.descriptionMd,
                            position = cardRanks[ci],
                            dueAtStr = parsedCard.dueAtUtc ?: "",
                            completedAtStr = if (parsedLane.isDone) now else "",
                            isArchived = parsedCard.isArchived,
                            cardTagIds = cardTagIds,
                            checklistIds = cardChecklistIds,
                        ),
                    )
                }
            }

            val insertedCardsById = if (pendingCards.isEmpty()) {
                emptyMap()
            } else {
                conn.query(
                    "INSERT INTO cards (id, user_id, board_id, lane_id, title, description_md, position, due_at, is_archived, completed_at, created_at, updated_at) " +
                        "SELECT id, \$1, \$2::uuid, lane_id, title, description_md, pos, CAST(NULLIF(due_str, '') AS timestamptz), is_archived, " +
                        "CAST(NULLIF(comp_str, '') AS timestamptz), \$3::timestamptz, \$3::timestamptz " +
                        "FROM unnest(\$4::uuid[], \$5::uuid[], \$6::text[], \$7::text[], \$8::text[], \$9::text[], \$10::boolean[], \$11::text[]) " +
                        "AS u(id, lane_id, title, description_md, pos, due_str, is_archived, comp_str) " +
                        "RETURNING $CARD_COLS",
                    uid,
                    boardId,
                    now,
                    conn.uuidArray(pendingCards.map { it.cardId }),
                    conn.uuidArray(pendingCards.map { it.laneId }),
                    conn.textArray(pendingCards.map { it.title }),
                    conn.textArray(pendingCards.map { it.descriptionMd }),
                    conn.textArray(pendingCards.map { it.position }),
                    conn.textArray(pendingCards.map { it.dueAtStr }),
                    conn.booleanArray(pendingCards.map { it.isArchived }),
                    conn.textArray(pendingCards.map { it.completedAtStr }),
                ).associateBy { it.str("id") }
            }

            if (tagRelCardIds.isNotEmpty()) {
                conn.execute(
                    "INSERT INTO card_tags (card_id, tag_id, user_id, created_at) " +
                        "SELECT card_id, tag_id, \$1, \$2::timestamptz " +
                        "FROM unnest(\$3::uuid[], \$4::uuid[]) AS u(card_id, tag_id) " +
                        "ON CONFLICT DO NOTHING",
                    uid,
                    now,
                    conn.uuidArray(tagRelCardIds),
                    conn.uuidArray(tagRelTagIds),
                )
            }

            val insertedChecklistById = if (clIds.isEmpty()) {
                emptyMap()
            } else {
                conn.query(
                    "INSERT INTO checklist_items (id, user_id, card_id, text, is_done, position, created_at, updated_at) " +
                        "SELECT id, \$1, card_id, text, is_done, pos, \$2::timestamptz, \$2::timestamptz " +
                        "FROM unnest(\$3::uuid[], \$4::uuid[], \$5::text[], \$6::boolean[], \$7::text[]) " +
                        "AS u(id, card_id, text, is_done, pos) " +
                        "RETURNING $CHECKLIST_COLS",
                    uid,
                    now,
                    conn.uuidArray(clIds),
                    conn.uuidArray(clCardIds),
                    conn.textArray(clTexts),
                    conn.booleanArray(clDone),
                    conn.textArray(clPositions),
                ).associateBy { it.str("id") }
            }

            if (remIds.isNotEmpty()) {
                conn.execute(
                    "INSERT INTO reminders (id, user_id, card_id, kind, trigger_at, repeat_rule, tz_offset_minutes, created_at, updated_at) " +
                        "SELECT id, \$1, card_id, 'custom', trig::timestamptz, 'none', 0, \$2::timestamptz, \$2::timestamptz " +
                        "FROM unnest(\$3::uuid[], \$4::uuid[], \$5::text[]) AS u(id, card_id, trig)",
                    uid,
                    now,
                    conn.uuidArray(remIds),
                    conn.uuidArray(remCardIds),
                    conn.textArray(remTriggers),
                )
            }

            val cardsJson = ArrayList<JsonObject>(parsed.activeCardCount)
            for (pending in pendingCards) {
                if (!pending.isArchived) {
                    val cardRow = insertedCardsById.getValue(pending.cardId)
                    val checklistRows = pending.checklistIds.map { insertedChecklistById.getValue(it) }
                    cardsJson.add(cardView(cardRow, pending.cardTagIds, checklistRows))
                }
            }

            publishBoard = true
            publishReminder = parsed.reminderCount > 0
            val finalBoard = conn.query(
                "SELECT $BOARD_COLS FROM boards WHERE id = \$1::uuid AND user_id = \$2",
                boardId, uid,
            ).first()
            val summary = buildJsonObject {
                put("lanes", JsonPrimitive(parsed.lanes.size))
                put("cards", JsonPrimitive(parsed.activeCardCount))
                put("archived_cards", JsonPrimitive(parsed.archivedCardCount))
                put("tags", JsonPrimitive(parsed.tags.size))
                put("checklist_items", JsonPrimitive(parsed.checklistItemCount))
                put("reminders", JsonPrimitive(parsed.reminderCount))
            }
            HttpStatusCode.Created to buildJsonObject {
                put("board", finalBoard.toJsonObject())
                put("lanes", rowsToJsonArray(lanesJson))
                put("cards", JsonArray(cardsJson))
                put("tags", rowsToJsonArray(tagsJson))
                put("import_summary", summary)
            }
        }
        if (publishBoard) publishBoardEvent(db, events, uid, boardId, "board", op = "resync", entityId = boardId)
        if (publishReminder) publishBoardEvent(db, events, uid, boardId, "reminder")
        call.respondJson(result.second, result.first)
    }
}
