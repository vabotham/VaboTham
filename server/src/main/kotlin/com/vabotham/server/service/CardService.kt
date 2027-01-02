package com.vabotham.server.service

import com.vabotham.core.Limits
import com.vabotham.core.UtcTime
import com.vabotham.core.UuidV7
import com.vabotham.core.Validation
import com.vabotham.server.events.EventPublisher
import com.vabotham.server.http.ApiException
import com.vabotham.server.routes.CARD_COLS
import com.vabotham.server.routes.CHECKLIST_COLS
import com.vabotham.server.routes.Db
import com.vabotham.server.routes.REMINDER_JOIN_COLS
import com.vabotham.server.routes.Row
import com.vabotham.server.routes.bool
import com.vabotham.server.routes.booleanField
import com.vabotham.server.routes.cardCols
import com.vabotham.server.routes.cardSummaryCols
import com.vabotham.server.routes.cardView
import com.vabotham.server.routes.clampLimit
import com.vabotham.server.routes.deleteTimestamp
import com.vabotham.server.routes.ensureIdempotentReplay
import com.vabotham.server.routes.execute
import com.vabotham.server.routes.fetchCardBoardId
import com.vabotham.server.routes.fetchLaneBoardId
import com.vabotham.server.routes.intOrNull
import com.vabotham.server.routes.isTextual
import com.vabotham.server.routes.lockActiveBoard
import com.vabotham.server.routes.lockActiveCard
import com.vabotham.server.routes.long
import com.vabotham.server.routes.lookupRank
import com.vabotham.server.routes.pageResponse
import com.vabotham.server.routes.parseIsoOffsetToUtcEpochSecs
import com.vabotham.server.routes.parseNeighborIds
import com.vabotham.server.routes.publishBoardEvent
import com.vabotham.server.routes.putNullable
import com.vabotham.server.routes.query
import com.vabotham.server.routes.rankBetween
import com.vabotham.server.routes.resolveCreateId
import com.vabotham.server.routes.str
import com.vabotham.server.routes.strOrNull
import com.vabotham.server.routes.stringField
import com.vabotham.server.routes.toJsonObject
import com.vabotham.server.routes.utcIso
import com.vabotham.server.routes.uuidArray
import com.vabotham.server.routes.validUuid
import com.vabotham.server.routes.validateDescription
import com.vabotham.server.routes.validateNonEmpty
import io.ktor.http.HttpStatusCode
import java.sql.Connection
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val AGENDA_CARD_EXTRA_KEYS = setOf(
    "board_name", "board_theme_accent", "board_prefix_mode", "board_icon_kind",
    "board_icon_value", "lane_name", "lane_is_done", "done_lane_id",
)

private val AGENDA_REMINDER_EXTRA_KEYS = setOf(
    "board_name", "board_theme_accent", "board_prefix_mode", "board_icon_kind",
    "board_icon_value", "lane_name", "card_due_at",
)

private fun cardSummaryJson(
    row: Row,
    tagIds: List<String>,
    checklistDone: Int,
    checklistTotal: Int,
    includeBoardInfo: Boolean = false,
): JsonObject = buildJsonObject {
    put("id", row.str("id"))
    put("board_id", row.str("board_id"))
    put("lane_id", row.str("lane_id"))
    put("title", row.str("title"))
    putNullable("due_at", row.strOrNull("due_at"))
    put("tag_ids", JsonArray(tagIds.map(::JsonPrimitive)))
    put("checklist_done", checklistDone)
    put("checklist_total", checklistTotal)
    put("has_description", row.bool("has_description"))
    put("is_archived", row.bool("is_archived"))
    put("is_template", row.bool("is_template"))
    put("updated_at", row.str("updated_at"))
    if (includeBoardInfo) {
        putNullable("board_name", row.strOrNull("board_name"))
        putNullable("lane_name", row.strOrNull("lane_name"))
    }
}

internal fun loadCardSummaries(
    conn: Connection,
    uid: String,
    rows: List<Row>,
    includeBoardInfo: Boolean = false,
): List<JsonObject> {
    if (rows.isEmpty()) return emptyList()
    val ids = rows.map { it.str("id") }
    val tagsByCard = HashMap<String, MutableList<String>>(ids.size)
    val tagRows = conn.query(
        "SELECT ct.card_id::text AS card_id, ct.tag_id::text AS tag_id " +
            "FROM card_tags ct JOIN tags t ON t.id = ct.tag_id AND t.user_id = ct.user_id " +
            "WHERE ct.card_id = ANY(\$1::uuid[]) AND ct.user_id = \$2 AND t.deleted_at IS NULL " +
            "ORDER BY ct.card_id, ct.tag_id::text",
        conn.uuidArray(ids), uid,
    )
    for (r in tagRows) tagsByCard.getOrPut(r.str("card_id")) { ArrayList() }.add(r.str("tag_id"))
    val checklistCounts = HashMap<String, Pair<Int, Int>>(ids.size)
    val checklistRows = conn.query(
        "SELECT card_id::text AS card_id, " +
            "COUNT(*) FILTER (WHERE is_done = TRUE)::int AS done_count, COUNT(*)::int AS total_count " +
            "FROM checklist_items WHERE card_id = ANY(\$1::uuid[]) AND user_id = \$2 AND deleted_at IS NULL " +
            "GROUP BY card_id",
        conn.uuidArray(ids), uid,
    )
    for (r in checklistRows) {
        checklistCounts[r.str("card_id")] = r.intOrNull("done_count").orZero() to r.intOrNull("total_count").orZero()
    }
    return rows.map { row ->
        val counts = checklistCounts[row.str("id")] ?: (0 to 0)
        cardSummaryJson(
            row = row,
            tagIds = tagsByCard[row.str("id")].orEmpty(),
            checklistDone = counts.first,
            checklistTotal = counts.second,
            includeBoardInfo = includeBoardInfo,
        )
    }
}

private fun Int?.orZero(): Int = this ?: 0

class CardService(
    private val db: Db,
    private val events: EventPublisher,
) {
    suspend fun listArchivedCards(uid: String, boardId: String, limitRaw: String?, cursor: String?): JsonObject {
        if (!validUuid(boardId)) throw ApiException.badRequest("invalid board id")
        val limit = clampLimit(limitRaw)
        val fetchLimit = limit + 1
        val rows = db.read { conn ->
            if (!cursor.isNullOrEmpty()) {
                if (!validUuid(cursor)) throw ApiException.badRequest("invalid cursor")
                conn.query(
                    "SELECT $CARD_COLS FROM cards WHERE board_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL " +
                        "AND is_archived = TRUE AND id > \$3::uuid ORDER BY id ASC LIMIT \$4",
                    boardId, uid, cursor, fetchLimit,
                )
            } else {
                conn.query(
                    "SELECT $CARD_COLS FROM cards WHERE board_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL " +
                        "AND is_archived = TRUE ORDER BY id ASC LIMIT \$3",
                    boardId, uid, fetchLimit,
                )
            }
        }
        val hasMore = rows.size > limit
        val taken = rows.take(limit.toInt())
        val items = taken.map { cardView(it) }
        val lastId = taken.lastOrNull()?.str("id")
        return pageResponse(items, if (hasMore) lastId else null, hasMore)
    }

    suspend fun getCard(uid: String, cardId: String): JsonObject {
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        return db.read { conn ->
            val rows = conn.query(
                "SELECT $CARD_COLS FROM cards WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
                cardId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            val card = rows[0]
            val tagIds = conn.query(
                "SELECT ct.tag_id::text AS tag_id FROM card_tags ct JOIN tags t ON t.id = ct.tag_id AND t.user_id = ct.user_id " +
                    "WHERE ct.card_id = \$1::uuid AND ct.user_id = \$2 AND t.deleted_at IS NULL ORDER BY ct.tag_id::text",
                cardId, uid,
            ).map { it.str("tag_id") }
            val checklists = conn.query(
                "SELECT $CHECKLIST_COLS FROM checklist_items WHERE card_id = \$1::uuid AND user_id = \$2 " +
                    "AND deleted_at IS NULL ORDER BY position ASC",
                cardId, uid,
            )
            cardView(card, tagIds, checklists)
        }
    }

    suspend fun createCard(
        uid: String,
        laneId: String,
        body: JsonObject,
        idempotencyKey: String? = null,
    ): ServiceResponse {
        if (!validUuid(laneId)) throw ApiException.badRequest("invalid lane id")
        if (!body.isTextual("title")) throw ApiException.badRequest("missing card title")
        val title = validateNonEmpty("card title", body.stringField("title")!!, Validation.MAX_CARD_TITLE_LEN)
        val insertTop = body.isTextual("edge") && body.stringField("edge") == "top"
        val cardId = resolveCreateId(body, idempotencyKey)

        val result = db.txForUser(uid) { conn ->
            val boardId = fetchLaneBoardId(conn, laneId, uid) ?: throw ApiException.notFound()
            conn.lockActiveBoard(boardId, uid)
            val lockedLane = conn.query(
                "SELECT COALESCE(is_done, FALSE) AS is_done FROM lanes WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL FOR UPDATE",
                laneId, uid,
            )
            if (lockedLane.isEmpty()) throw ApiException.notFound()
            val laneIsDone = lockedLane[0].bool("is_done")
            val edgeSql = if (insertTop) {
                "SELECT position FROM cards WHERE lane_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL " +
                    "AND is_archived = FALSE AND COALESCE(is_template, FALSE) = FALSE ORDER BY position ASC LIMIT 1"
            } else {
                "SELECT position FROM cards WHERE lane_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL " +
                    "AND is_archived = FALSE AND COALESCE(is_template, FALSE) = FALSE ORDER BY position DESC LIMIT 1"
            }
            val ref = conn.query(edgeSql, laneId, uid).firstOrNull()?.str("position")
            val pos = if (insertTop) rankBetween(null, ref) else rankBetween(ref, null)
            val cnt = conn.query(
                "SELECT COUNT(*)::bigint AS cnt FROM cards WHERE board_id = \$1::uuid AND user_id = \$2 " +
                    "AND deleted_at IS NULL AND is_archived = FALSE AND COALESCE(is_template, FALSE) = FALSE",
                boardId, uid,
            ).first().long("cnt")
            if (cnt >= Limits.MAX_ACTIVE_CARDS_PER_BOARD) {
                val existing = conn.query("SELECT $CARD_COLS FROM cards WHERE id = \$1::uuid", cardId).firstOrNull()
                if (existing != null) {
                    return@txForUser Triple(HttpStatusCode.OK, cardView(ensureIdempotentReplay(existing, uid)), null)
                }
                throw ApiException.quotaExceeded("maximum of 500 active cards per board reached")
            }
            val now = UtcTime.nowUtcIso()
            val completedAt = if (laneIsDone) now else null
            val inserted = conn.query(
                "INSERT INTO cards (id, user_id, board_id, lane_id, title, description_md, position, is_archived, created_at, updated_at, completed_at) " +
                    "VALUES (\$1::uuid, \$2, \$3::uuid, \$4::uuid, \$5, '', \$6, FALSE, \$7::timestamptz, \$7::timestamptz, \$8::timestamptz) " +
                    "ON CONFLICT (id) DO NOTHING RETURNING $CARD_COLS",
                cardId, uid, boardId, laneId, title, pos, now, completedAt,
            )
            if (inserted.isEmpty()) {
                val existing = ensureIdempotentReplay(
                    conn.query("SELECT $CARD_COLS FROM cards WHERE id = \$1::uuid", cardId).firstOrNull(),
                    uid,
                )
                return@txForUser Triple(HttpStatusCode.OK, cardView(existing), null)
            }
            Triple(HttpStatusCode.Created, cardView(inserted[0]), boardId)
        }
        result.third?.let { boardId ->
            publishBoardEvent(db, events, uid, boardId, "card", entityId = cardId)
        }
        return ServiceResponse(result.first, result.second)
    }

    suspend fun updateCard(uid: String, cardId: String, body: JsonObject): JsonObject {
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val now = UtcTime.nowUtcIso()
        val result = db.txForUser(uid) { conn ->
            val boardId = conn.lockActiveCard(cardId, uid)
            val laneIsDone = conn.query(
                "SELECT COALESCE(l.is_done, FALSE) AS is_done FROM cards c " +
                    "JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id " +
                    "WHERE c.id = \$1::uuid AND c.user_id = \$2 AND c.deleted_at IS NULL AND l.deleted_at IS NULL",
                cardId, uid,
            ).firstOrNull()?.bool("is_done") ?: throw ApiException.notFound()
            val rows = conn.query(
                "SELECT $CARD_COLS FROM cards WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
                cardId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            val row = rows[0]
            var title = row.str("title")
            var desc = row.strOrNull("description_md") ?: ""
            var dueAt = row.strOrNull("due_at") ?: ""
            var archived = row.bool("is_archived")
            var isTemplate = row.bool("is_template")
            val prevTemplate = isTemplate
            val prevArchived = archived
            if (body.containsKey("title")) {
                if (!body.isTextual("title")) throw ApiException.validation("title must be a string")
                title = validateNonEmpty("card title", body.stringField("title")!!, Validation.MAX_CARD_TITLE_LEN)
            }
            if (body.containsKey("description_md")) {
                if (!body.isTextual("description_md")) throw ApiException.validation("description_md must be a string")
                desc = validateDescription(body.stringField("description_md")!!)
            }
            if (body.containsKey("due_at")) {
                val element = body["due_at"]
                if (element is JsonNull) {
                    dueAt = ""
                } else if (body.isTextual("due_at")) {
                    val epoch = parseIsoOffsetToUtcEpochSecs(body.stringField("due_at")!!)
                    dueAt = UtcTime.formatUtcIsoEpoch(epoch)
                } else {
                    throw ApiException.validation("due_at must be a string or null")
                }
            }
            if (body.containsKey("is_archived")) {
                archived = body.booleanField("is_archived")
                    ?: throw ApiException.validation("is_archived must be a boolean")
            }
            if (body.containsKey("is_template")) {
                isTemplate = body.booleanField("is_template")
                    ?: throw ApiException.validation("is_template must be a boolean")
            }
            if (isTemplate != prevTemplate || (prevArchived && !archived && !isTemplate)) {
                if (isTemplate && !prevTemplate) {
                    val tplCnt = conn.query(
                        "SELECT COUNT(*)::bigint AS cnt FROM cards WHERE board_id = \$1::uuid AND user_id = \$2 " +
                            "AND deleted_at IS NULL AND COALESCE(is_template, FALSE) = TRUE",
                        boardId, uid,
                    ).first().long("cnt")
                    if (tplCnt >= Limits.MAX_TEMPLATES_PER_BOARD) {
                        throw ApiException.quotaExceeded("maximum of $Limits.MAX_TEMPLATES_PER_BOARD templates per board reached")
                    }
                } else if (!isTemplate && !archived) {
                    val activeCnt = conn.query(
                        "SELECT COUNT(*)::bigint AS cnt FROM cards WHERE board_id = \$1::uuid AND user_id = \$2 " +
                            "AND deleted_at IS NULL AND is_archived = FALSE AND COALESCE(is_template, FALSE) = FALSE",
                        boardId, uid,
                    ).first().long("cnt")
                    if (activeCnt >= Limits.MAX_ACTIVE_CARDS_PER_BOARD) {
                        throw ApiException.quotaExceeded("maximum of 500 active cards per board reached")
                    }
                }
            }
            if (isTemplate) {
                archived = false
                dueAt = ""
                conn.execute(
                    "UPDATE reminders SET dismissed_at = \$1::timestamptz, updated_at = \$1::timestamptz " +
                        "WHERE card_id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL AND dismissed_at IS NULL",
                    now, cardId, uid,
                )
            }
            val updated = conn.query(
                "UPDATE cards SET title = \$1, description_md = \$2, " +
                    "due_at = CAST(NULLIF(\$3, '') AS timestamptz), is_archived = \$4, is_template = \$5, " +
                    "completed_at = CASE WHEN \$5::boolean THEN NULL WHEN \$6::boolean THEN COALESCE(completed_at, \$7::timestamptz) ELSE NULL END, " +
                    "updated_at = \$7::timestamptz " +
                    "WHERE id = \$8::uuid AND user_id = \$9 AND deleted_at IS NULL RETURNING $CARD_COLS",
                title, desc, dueAt, archived, isTemplate, laneIsDone, now, cardId, uid,
            )
            if (updated.isEmpty()) throw ApiException.notFound()

            val tagIdsOut = ArrayList<String>()
            if (body.containsKey("tag_ids")) {
                val element = body["tag_ids"]
                if (element !is JsonArray) throw ApiException.validation("tag_ids must be an array")
                conn.execute("DELETE FROM card_tags WHERE card_id = \$1::uuid AND user_id = \$2", cardId, uid)
                val requested = LinkedHashSet<String>()
                for (item in element) {
                    if (item !is JsonPrimitive || !item.isString || !validUuid(item.content)) {
                        throw ApiException.badRequest("invalid tag UUID")
                    }
                    requested.add(item.content.lowercase())
                }
                if (requested.isNotEmpty()) {
                    val tagArray = conn.uuidArray(requested)
                    val validIds = conn.query(
                        "SELECT id::text AS id FROM tags WHERE board_id = \$1::uuid AND user_id = \$2 " +
                            "AND deleted_at IS NULL AND id = ANY(\$3::uuid[])",
                        boardId, uid, tagArray,
                    ).mapTo(HashSet()) { it.str("id") }
                    if (requested.any { !validIds.contains(it) }) {
                        throw ApiException.badRequest("invalid tag for this board")
                    }
                    conn.execute(
                        "INSERT INTO card_tags (card_id, tag_id, user_id, created_at) " +
                            "SELECT \$1::uuid, tid, \$3, \$4::timestamptz FROM unnest(\$2::uuid[]) AS u(tid) " +
                            "ON CONFLICT (card_id, tag_id) DO NOTHING",
                        cardId, tagArray, uid, now,
                    )
                    tagIdsOut.addAll(requested)
                }
            } else {
                val ctRows = conn.query(
                    "SELECT ct.tag_id::text AS tag_id FROM card_tags ct JOIN tags t ON t.id = ct.tag_id AND t.user_id = ct.user_id " +
                        "WHERE ct.card_id = \$1::uuid AND ct.user_id = \$2 AND t.deleted_at IS NULL ORDER BY ct.tag_id::text",
                    cardId, uid,
                )
                for (r in ctRows) tagIdsOut.add(r.str("tag_id"))
            }
            val clRows = conn.query(
                "SELECT $CHECKLIST_COLS FROM checklist_items WHERE card_id = \$1::uuid AND user_id = \$2 " +
                    "AND deleted_at IS NULL ORDER BY position ASC",
                cardId, uid,
            )
            Pair(boardId, cardView(updated[0], tagIdsOut, clRows))
        }
        publishBoardEvent(db, events, uid, result.first, "card", entityId = cardId)
        return result.second
    }

    suspend fun moveCard(uid: String, cardId: String, body: JsonObject): JsonObject {
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        if (!body.isTextual("target_lane_id") || !validUuid(body.stringField("target_lane_id"))) {
            throw ApiException.badRequest("missing or invalid target_lane_id")
        }
        val targetLaneId = body.stringField("target_lane_id")!!
        val (beforeId, afterId) = parseNeighborIds(body)
        val now = UtcTime.nowUtcIso()
        val result = db.txForUser(uid) { conn ->
            val boardId = conn.lockActiveCard(cardId, uid)
            val targetOk = conn.query(
                "SELECT COALESCE(is_done, FALSE) AS is_done FROM lanes WHERE id = \$1::uuid AND board_id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL FOR UPDATE",
                targetLaneId, boardId, uid,
            )
            if (targetOk.isEmpty()) throw ApiException(HttpStatusCode.NotFound, "not_found", "target lane not found")
            val targetIsDone = targetOk[0].bool("is_done")
            val beforePos = lookupRank(conn, "cards", beforeId, uid, targetLaneId)
            val afterPos = lookupRank(conn, "cards", afterId, uid, targetLaneId)
            val newPos = rankBetween(beforePos, afterPos)
            val updated = if (targetIsDone) {
                conn.query(
                    "UPDATE cards SET lane_id = \$1::uuid, position = \$2, " +
                        "completed_at = CASE WHEN COALESCE(is_template, FALSE) = FALSE " +
                        "THEN COALESCE(completed_at, \$3::timestamptz) ELSE NULL END, updated_at = \$3::timestamptz " +
                        "WHERE id = \$4::uuid AND user_id = \$5 AND deleted_at IS NULL RETURNING $CARD_COLS",
                    targetLaneId, newPos, now, cardId, uid,
                )
            } else {
                conn.query(
                    "UPDATE cards SET lane_id = \$1::uuid, position = \$2, completed_at = NULL, updated_at = \$3::timestamptz " +
                        "WHERE id = \$4::uuid AND user_id = \$5 AND deleted_at IS NULL RETURNING $CARD_COLS",
                    targetLaneId, newPos, now, cardId, uid,
                )
            }
            if (updated.isEmpty()) throw ApiException.notFound()
            Pair(boardId, updated[0])
        }
        publishBoardEvent(db, events, uid, result.first, "card", entityId = cardId)
        return result.second.toJsonObject()
    }

    suspend fun deleteCard(uid: String, cardId: String) {
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val boardId = db.txForUser(uid) { conn ->
            val boardId = conn.lockActiveCard(cardId, uid)
            val now = conn.deleteTimestamp()
            val rows = conn.query(
                "UPDATE cards SET deleted_at = \$1::timestamptz, updated_at = \$1::timestamptz " +
                    "WHERE id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL RETURNING board_id::text AS board_id",
                now, cardId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            conn.execute(
                "UPDATE checklist_items SET deleted_at = \$1::timestamptz, updated_at = \$1::timestamptz " +
                    "WHERE card_id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL",
                now, cardId, uid,
            )
            conn.execute(
                "UPDATE reminders SET deleted_at = \$1::timestamptz, updated_at = \$1::timestamptz " +
                    "WHERE card_id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL",
                now, cardId, uid,
            )
            boardId
        }
        publishBoardEvent(db, events, uid, boardId, "card", op = "delete", entityId = cardId)
    }

    suspend fun restoreCard(uid: String, cardId: String): JsonObject {
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val restored = db.txForUser(uid) { conn ->
            val current = conn.query(
                "SELECT board_id::text AS board_id, lane_id::text AS lane_id FROM cards " +
                    "WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NOT NULL",
                cardId, uid,
            )
            if (current.isEmpty()) throw ApiException.notFound()
            val boardId = current[0].str("board_id")
            val laneId = current[0].str("lane_id")
            conn.lockActiveBoard(boardId, uid)
            val lockedLane = conn.query(
                "SELECT COALESCE(is_done, FALSE) AS is_done FROM lanes " +
                    "WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL FOR UPDATE",
                laneId, uid,
            )
            if (lockedLane.isEmpty()) throw ApiException.notFound()
            val laneIsDone = lockedLane[0].bool("is_done")
            val lockedCard = conn.query(
                "SELECT is_archived, COALESCE(is_template, FALSE) AS is_template FROM cards WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NOT NULL FOR UPDATE",
                cardId, uid,
            )
            if (lockedCard.isEmpty()) throw ApiException.notFound()
            val archived = lockedCard[0].bool("is_archived")
            val isTemplate = lockedCard[0].bool("is_template")
            if (!archived && !isTemplate) {
                val cnt = conn.query(
                    "SELECT COUNT(*)::bigint AS cnt FROM cards WHERE board_id = \$1::uuid AND user_id = \$2 " +
                        "AND deleted_at IS NULL AND is_archived = FALSE AND COALESCE(is_template, FALSE) = FALSE",
                    boardId, uid,
                ).first().long("cnt")
                if (cnt >= Limits.MAX_ACTIVE_CARDS_PER_BOARD) {
                    throw ApiException.quotaExceeded("maximum of 500 active cards per board reached")
                }
            } else if (isTemplate) {
                val tplCnt = conn.query(
                    "SELECT COUNT(*)::bigint AS cnt FROM cards WHERE board_id = \$1::uuid AND user_id = \$2 " +
                        "AND deleted_at IS NULL AND COALESCE(is_template, FALSE) = TRUE",
                    boardId, uid,
                ).first().long("cnt")
                if (tplCnt >= Limits.MAX_TEMPLATES_PER_BOARD) {
                    throw ApiException.quotaExceeded("maximum of $Limits.MAX_TEMPLATES_PER_BOARD templates per board reached")
                }
            }
            val now = UtcTime.nowUtcIso()
            val rows = conn.query(
                "UPDATE cards SET deleted_at = NULL, updated_at = \$1::timestamptz, " +
                    "completed_at = CASE WHEN \$4::boolean THEN NULL WHEN \$5::boolean THEN COALESCE(completed_at, \$1::timestamptz) ELSE NULL END " +
                    "WHERE id = \$2::uuid AND user_id = \$3 AND deleted_at IS NOT NULL RETURNING $CARD_COLS",
                now, cardId, uid, isTemplate, laneIsDone,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            rows[0]
        }
        publishBoardEvent(db, events, uid, restored.str("board_id"), "card", entityId = cardId)
        return restored.toJsonObject()
    }

    suspend fun duplicateCard(
        uid: String,
        sourceCardId: String,
        body: JsonObject,
        idempotencyKey: String? = null,
    ): ServiceResponse {
        if (!validUuid(sourceCardId)) throw ApiException.badRequest("invalid card id")
        val newCardId = resolveCreateId(body, idempotencyKey)
        val includeDescription = if (body.containsKey("include_description")) {
            body.booleanField("include_description")
                ?: throw ApiException.validation("include_description must be a boolean")
        } else true
        val includeTags = if (body.containsKey("include_tags")) {
            body.booleanField("include_tags")
                ?: throw ApiException.validation("include_tags must be a boolean")
        } else true
        val includeChecklists = if (body.containsKey("include_checklists")) {
            body.booleanField("include_checklists")
                ?: throw ApiException.validation("include_checklists must be a boolean")
        } else true
        val keepChecklistState = if (body.containsKey("keep_checklist_state")) {
            body.booleanField("keep_checklist_state")
                ?: throw ApiException.validation("keep_checklist_state must be a boolean")
        } else false
        val targetLaneParam = if (body.containsKey("target_lane_id") && body["target_lane_id"] !is JsonNull) {
            if (!body.isTextual("target_lane_id") || !validUuid(body.stringField("target_lane_id"))) {
                throw ApiException.badRequest("invalid target_lane_id")
            }
            body.stringField("target_lane_id")
        } else null
        val customDueUtc = if (body.containsKey("due_at") && body["due_at"] !is JsonNull) {
            if (!body.isTextual("due_at")) throw ApiException.validation("due_at must be a string or null")
            UtcTime.formatUtcIsoEpoch(parseIsoOffsetToUtcEpochSecs(body.stringField("due_at")!!))
        } else ""
        val requestedTitle = if (body.containsKey("title") && body["title"] !is JsonNull) {
            if (!body.isTextual("title")) throw ApiException.validation("title must be a string")
            validateNonEmpty("card title", body.stringField("title")!!, Validation.MAX_CARD_TITLE_LEN)
        } else null

        val result = db.txForUser(uid) { conn ->
            fun replayFor(existing: Row): Triple<HttpStatusCode, JsonObject, String?> {
                val existingReplay = ensureIdempotentReplay(existing, uid)
                val tagIds = conn.query(
                    "SELECT ct.tag_id::text AS tag_id FROM card_tags ct JOIN tags t ON t.id = ct.tag_id AND t.user_id = ct.user_id " +
                        "WHERE ct.card_id = \$1::uuid AND ct.user_id = \$2 AND t.deleted_at IS NULL ORDER BY ct.tag_id::text",
                    newCardId, uid,
                ).map { it.str("tag_id") }
                val cl = conn.query(
                    "SELECT $CHECKLIST_COLS FROM checklist_items WHERE card_id = \$1::uuid AND user_id = \$2 " +
                        "AND deleted_at IS NULL ORDER BY position ASC",
                    newCardId, uid,
                )
                return Triple(HttpStatusCode.OK, cardView(existingReplay, tagIds, cl), null)
            }

            val existingById = conn.query("SELECT $CARD_COLS FROM cards WHERE id = \$1::uuid", newCardId).firstOrNull()
            if (existingById != null) return@txForUser replayFor(existingById)

            val srcBoardId = fetchCardBoardId(conn, sourceCardId, uid) ?: throw ApiException.notFound()
            val targetBoardId = if (targetLaneParam != null) {
                fetchLaneBoardId(conn, targetLaneParam, uid)
                    ?: throw ApiException(HttpStatusCode.NotFound, "not_found", "target lane not found")
            } else {
                srcBoardId
            }
            listOf(srcBoardId, targetBoardId).distinct().sorted().forEach { boardId ->
                conn.lockActiveBoard(boardId, uid)
            }

            val lockedExisting = conn.query("SELECT $CARD_COLS FROM cards WHERE id = \$1::uuid", newCardId).firstOrNull()
            if (lockedExisting != null) return@txForUser replayFor(lockedExisting)

            val srcRows = conn.query(
                "SELECT $CARD_COLS FROM cards WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
                sourceCardId, uid,
            )
            if (srcRows.isEmpty()) throw ApiException.notFound()
            val src = srcRows[0]
            val srcLaneId = src.str("lane_id")
            val targetLaneId = targetLaneParam ?: srcLaneId
            val lockedLane = conn.query(
                "SELECT COALESCE(is_done, FALSE) AS is_done FROM lanes " +
                    "WHERE id = \$1::uuid AND user_id = \$2 AND board_id = \$3::uuid AND deleted_at IS NULL FOR UPDATE",
                targetLaneId, uid, targetBoardId,
            )
            if (lockedLane.isEmpty()) throw ApiException(HttpStatusCode.NotFound, "not_found", "target lane not found")
            val targetIsDone = lockedLane[0].bool("is_done")

            val cnt = conn.query(
                "SELECT COUNT(*)::bigint AS cnt FROM cards WHERE board_id = \$1::uuid AND user_id = \$2 " +
                    "AND deleted_at IS NULL AND is_archived = FALSE AND COALESCE(is_template, FALSE) = FALSE",
                targetBoardId, uid,
            ).first().long("cnt")
            if (cnt >= Limits.MAX_ACTIVE_CARDS_PER_BOARD) {
                throw ApiException.quotaExceeded("maximum of 500 active cards per board reached")
            }

            val ref = conn.query(
                "SELECT position FROM cards WHERE lane_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL " +
                    "AND is_archived = FALSE AND COALESCE(is_template, FALSE) = FALSE ORDER BY position DESC LIMIT 1",
                targetLaneId, uid,
            ).firstOrNull()?.str("position")
            val pos = rankBetween(ref, null)
            val defaultTitle = if (src.bool("is_template")) {
                src.str("title")
            } else {
                val suffix = " (copy)"
                val baseLimit = Validation.MAX_CARD_TITLE_LEN - suffix.toByteArray(Charsets.UTF_8).size
                Validation.utf8Truncate(src.str("title"), baseLimit).trimEnd() + suffix
            }
            val finalTitle = requestedTitle ?: defaultTitle
            val finalDesc = if (includeDescription) src.strOrNull("description_md") ?: "" else ""
            val now = UtcTime.nowUtcIso()
            val completedAt = if (targetIsDone) now else null

            val inserted = conn.query(
                "INSERT INTO cards (id, user_id, board_id, lane_id, title, description_md, position, due_at, is_archived, is_template, created_at, updated_at, completed_at) " +
                    "VALUES (\$1::uuid, \$2, \$3::uuid, \$4::uuid, \$5, \$6, \$7, CAST(NULLIF(\$8, '') AS timestamptz), FALSE, FALSE, \$9::timestamptz, \$9::timestamptz, \$10::timestamptz) " +
                    "ON CONFLICT (id) DO NOTHING RETURNING $CARD_COLS",
                newCardId, uid, targetBoardId, targetLaneId, finalTitle, finalDesc, pos, customDueUtc, now, completedAt,
            )
            if (inserted.isEmpty()) {
                val existing = conn.query("SELECT $CARD_COLS FROM cards WHERE id = \$1::uuid", newCardId).firstOrNull()
                    ?: throw ApiException.conflict("identifier conflict")
                return@txForUser replayFor(existing)
            }

            val copiedTagIds = ArrayList<String>()
            if (includeTags && targetBoardId == srcBoardId) {
                val srcTags = conn.query(
                    "SELECT ct.tag_id::text AS tag_id FROM card_tags ct JOIN tags t ON t.id = ct.tag_id AND t.user_id = ct.user_id " +
                        "WHERE ct.card_id = \$1::uuid AND ct.user_id = \$2 AND t.board_id = \$3::uuid " +
                        "AND t.deleted_at IS NULL ORDER BY ct.tag_id::text",
                    sourceCardId, uid, targetBoardId,
                )
                for (r in srcTags) {
                    val tid = r.str("tag_id")
                    conn.execute(
                        "INSERT INTO card_tags (card_id, tag_id, user_id, created_at) " +
                            "VALUES (\$1::uuid, \$2::uuid, \$3, \$4::timestamptz) ON CONFLICT (card_id, tag_id) DO NOTHING",
                        newCardId, tid, uid, now,
                    )
                    copiedTagIds.add(tid)
                }
            }

            val copiedChecklists = if (includeChecklists) {
                val srcItems = conn.query(
                    "SELECT text, is_done, position FROM checklist_items WHERE card_id = \$1::uuid AND user_id = \$2 " +
                        "AND deleted_at IS NULL ORDER BY position ASC, id ASC LIMIT \$3",
                    sourceCardId, uid, Limits.MAX_CHECKLISTS_PER_CARD,
                )
                srcItems.map { item ->
                    val cid = UuidV7.generate()
                    val done = if (keepChecklistState) item.bool("is_done") else false
                    conn.query(
                        "INSERT INTO checklist_items (id, user_id, card_id, text, is_done, position, created_at, updated_at) " +
                            "VALUES (\$1::uuid, \$2, \$3::uuid, \$4, \$5, \$6, \$7::timestamptz, \$7::timestamptz) " +
                            "RETURNING $CHECKLIST_COLS",
                        cid, uid, newCardId, item.str("text"), done, item.str("position"), now,
                    ).first()
                }
            } else {
                emptyList()
            }

            Triple(HttpStatusCode.Created, cardView(inserted[0], copiedTagIds, copiedChecklists), targetBoardId)
        }
        result.third?.let { boardId ->
            publishBoardEvent(db, events, uid, boardId, "card", entityId = newCardId)
        }
        return ServiceResponse(result.first, result.second)
    }

    suspend fun searchCards(
        uid: String,
        query: String? = null,
        boardId: String? = null,
        laneId: String? = null,
        tagId: String? = null,
        includeArchived: Boolean = false,
        limitRaw: String? = null,
        cursor: String? = null,
    ): JsonObject {
        if (!boardId.isNullOrBlank() && !validUuid(boardId)) throw ApiException.badRequest("invalid board_id")
        if (!laneId.isNullOrBlank() && !validUuid(laneId)) throw ApiException.badRequest("invalid lane_id")
        if (!tagId.isNullOrBlank() && !validUuid(tagId)) throw ApiException.badRequest("invalid tag_id")
        if (!cursor.isNullOrBlank() && !validUuid(cursor)) throw ApiException.badRequest("invalid pagination cursor")
        val limit = clampLimit(limitRaw)
        val fetchLimit = limit + 1
        val rows = db.read { conn ->
            val sql = buildString {
                append("SELECT ${cardSummaryCols("c")}, b.name AS board_name, l.name AS lane_name ")
                append("FROM cards c ")
                append("JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL ")
                append("JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL ")
                append("WHERE c.user_id = \$1 AND c.deleted_at IS NULL AND COALESCE(c.is_template, FALSE) = FALSE ")
                var idx = 2
                if (!boardId.isNullOrBlank()) {
                    append("AND c.board_id = \$$idx::uuid ")
                    idx++
                }
                if (!laneId.isNullOrBlank()) {
                    append("AND c.lane_id = \$$idx::uuid ")
                    idx++
                }
                if (!tagId.isNullOrBlank()) {
                    append("AND EXISTS (SELECT 1 FROM card_tags ct JOIN tags t ON t.id = ct.tag_id AND t.user_id = ct.user_id WHERE ct.card_id = c.id AND ct.user_id = c.user_id AND ct.tag_id = \$$idx::uuid AND t.deleted_at IS NULL) ")
                    idx++
                }
                if (!query.isNullOrBlank()) {
                    append("AND (c.title ILIKE '%' || \$$idx || '%' ESCAPE '\\' OR COALESCE(c.description_md, '') ILIKE '%' || \$$idx || '%' ESCAPE '\\') ")
                    idx++
                }
                if (!includeArchived) append("AND c.is_archived = FALSE ")
                if (!cursor.isNullOrBlank()) {
                    append("AND c.id > \$$idx::uuid ")
                    idx++
                }
                append("ORDER BY c.id ASC LIMIT \$$idx")
            }
            val args = buildList<Any?> {
                add(uid)
                if (!boardId.isNullOrBlank()) add(boardId)
                if (!laneId.isNullOrBlank()) add(laneId)
                if (!tagId.isNullOrBlank()) add(tagId)
                if (!query.isNullOrBlank()) {
                    add(
                        query.trim()
                            .replace("\\", "\\\\")
                            .replace("%", "\\%")
                            .replace("_", "\\_"),
                    )
                }
                if (!cursor.isNullOrBlank()) add(cursor)
                add(fetchLimit)
            }.toTypedArray()
            val cardRows = conn.query(sql, *args)
            val hasMore = cardRows.size > limit
            val taken = cardRows.take(limit.toInt())
            val items = loadCardSummaries(conn, uid, taken, includeBoardInfo = true)
            pageResponse(items, if (hasMore) taken.lastOrNull()?.str("id") else null, hasMore)
        }
        return rows
    }

    suspend fun listTemplates(
        uid: String,
        boardId: String? = null,
        limitRaw: String? = null,
        cursor: String? = null,
    ): JsonObject {
        if (!boardId.isNullOrBlank() && !validUuid(boardId)) throw ApiException.badRequest("invalid board_id")
        if (!cursor.isNullOrBlank() && !validUuid(cursor)) throw ApiException.badRequest("invalid pagination cursor")
        val limit = clampLimit(limitRaw)
        val fetchLimit = limit + 1
        return db.read { conn ->
            val sql = buildString {
                append("SELECT ${cardSummaryCols("c")}, b.name AS board_name, l.name AS lane_name ")
                append("FROM cards c ")
                append("JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL ")
                append("JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL ")
                append("WHERE c.user_id = \$1 AND c.deleted_at IS NULL AND COALESCE(c.is_template, FALSE) = TRUE ")
                var idx = 2
                if (!boardId.isNullOrBlank()) {
                    append("AND c.board_id = \$$idx::uuid ")
                    idx++
                }
                if (!cursor.isNullOrBlank()) {
                    append("AND c.id > \$$idx::uuid ")
                    idx++
                }
                append("ORDER BY c.id ASC LIMIT \$$idx")
            }
            val args = buildList<Any?> {
                add(uid)
                if (!boardId.isNullOrBlank()) add(boardId)
                if (!cursor.isNullOrBlank()) add(cursor)
                add(fetchLimit)
            }.toTypedArray()
            val rows = conn.query(sql, *args)
            val hasMore = rows.size > limit
            val taken = rows.take(limit.toInt())
            val items = loadCardSummaries(conn, uid, taken, includeBoardInfo = true)
            pageResponse(items, if (hasMore) taken.lastOrNull()?.str("id") else null, hasMore)
        }
    }

    suspend fun getAgenda(uid: String, tzRaw: String?, fromRaw: String?, toRaw: String?): String {
        val tzOffset = if (tzRaw.isNullOrBlank()) 0 else {
            tzRaw.toIntOrNull()?.takeIf { it in -840..840 }
                ?: throw ApiException.badRequest("invalid tz_offset_minutes")
        }
        val nowSecs = UtcTime.nowEpochSeconds()
        val offset = ZoneOffset.ofTotalSeconds(tzOffset * 60)
        val nowLocalDate = Instant.ofEpochSecond(nowSecs).atOffset(offset).toLocalDate()
        val maxRangeSecs = 800L * 86_400L
        val defaultTo = nowLocalDate.plusDays(15).atStartOfDay(offset).toEpochSecond()
        val fromEpoch: Long
        val toEpoch: Long
        when {
            fromRaw.isNullOrBlank() && toRaw.isNullOrBlank() -> {
                fromEpoch = 0L
                toEpoch = defaultTo
            }
            fromRaw.isNullOrBlank() -> {
                toEpoch = parseIsoOffsetToUtcEpochSecs(toRaw!!)
                fromEpoch = maxOf(0L, toEpoch - maxRangeSecs)
            }
            toRaw.isNullOrBlank() -> {
                fromEpoch = parseIsoOffsetToUtcEpochSecs(fromRaw)
                toEpoch = minOf(defaultTo, fromEpoch + maxRangeSecs)
            }
            else -> {
                fromEpoch = parseIsoOffsetToUtcEpochSecs(fromRaw)
                toEpoch = parseIsoOffsetToUtcEpochSecs(toRaw)
                if (toEpoch - fromEpoch > maxRangeSecs) {
                    throw ApiException.validation("agenda range exceeds 800 days")
                }
            }
        }
        if (toEpoch <= fromEpoch) throw ApiException.validation("to must be after from")
        val fromUtc = UtcTime.formatUtcIsoEpoch(fromEpoch)
        val toUtc = UtcTime.formatUtcIsoEpoch(toEpoch)

        return db.read { conn ->
            val cardRows = conn.query(
                """
                SELECT ${cardCols("c")},
                       b.name AS board_name, b.theme_accent AS board_theme_accent,
                       COALESCE(b.prefix_mode, 'color') AS board_prefix_mode,
                       b.icon_kind AS board_icon_kind, b.icon_value AS board_icon_value,
                       l.name AS lane_name, COALESCE(l.is_done, FALSE) AS lane_is_done,
                       (SELECT dl.id::text FROM lanes dl
                        WHERE dl.board_id = b.id AND dl.user_id = b.user_id AND dl.is_done AND dl.deleted_at IS NULL
                        ORDER BY dl.position ASC, dl.id ASC LIMIT 1) AS done_lane_id
                FROM cards c
                JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id
                JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id
                WHERE c.user_id = ${'$'}1 AND c.deleted_at IS NULL AND c.is_archived = FALSE AND COALESCE(c.is_template, FALSE) = FALSE
                  AND b.deleted_at IS NULL AND l.deleted_at IS NULL
                  AND c.due_at IS NOT NULL AND c.due_at >= ${'$'}2::timestamptz AND c.due_at < ${'$'}3::timestamptz
                  AND (NOT COALESCE(l.is_done, FALSE) OR EXISTS (
                      SELECT 1 FROM reminders r WHERE r.card_id = c.id AND r.user_id = c.user_id
                        AND r.deleted_at IS NULL AND r.dismissed_at IS NULL))
                ORDER BY c.due_at ASC, c.id ASC
                LIMIT ${'$'}4
                """.trimIndent(),
                uid, fromUtc, toUtc, Limits.MAX_LIST_LIMIT + 1,
            )
            val tagRows = conn.query(
                """
                WITH agenda_cards AS (
                    SELECT c.id, c.user_id FROM cards c
                    JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id
                    JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id
                    WHERE c.user_id = ${'$'}1 AND c.deleted_at IS NULL AND c.is_archived = FALSE AND COALESCE(c.is_template, FALSE) = FALSE
                      AND b.deleted_at IS NULL AND l.deleted_at IS NULL
                      AND c.due_at IS NOT NULL AND c.due_at >= ${'$'}2::timestamptz AND c.due_at < ${'$'}3::timestamptz
                      AND (NOT COALESCE(l.is_done, FALSE) OR EXISTS (
                          SELECT 1 FROM reminders r WHERE r.card_id = c.id AND r.user_id = c.user_id
                            AND r.deleted_at IS NULL AND r.dismissed_at IS NULL))
                    ORDER BY c.due_at ASC, c.id ASC
                    LIMIT ${'$'}4
                )
                SELECT ct.card_id::text AS agenda_card_id, t.id::text AS id, t.user_id,
                       t.board_id::text AS board_id, t.name, t.color,
                       ${utcIso("t.created_at")} AS created_at, ${utcIso("t.updated_at")} AS updated_at,
                       ${utcIso("t.deleted_at")} AS deleted_at
                FROM card_tags ct
                JOIN agenda_cards ac ON ac.id = ct.card_id AND ac.user_id = ct.user_id
                JOIN tags t ON t.id = ct.tag_id AND t.user_id = ct.user_id
                WHERE ct.user_id = ${'$'}1 AND t.deleted_at IS NULL
                ORDER BY ct.card_id ASC, t.name ASC
                """.trimIndent(),
                uid, fromUtc, toUtc, Limits.MAX_LIST_LIMIT,
            )
            val reminderRows = conn.query(
                """
                SELECT $REMINDER_JOIN_COLS,
                       b.name AS board_name, b.theme_accent AS board_theme_accent,
                       COALESCE(b.prefix_mode, 'color') AS board_prefix_mode,
                       b.icon_kind AS board_icon_kind, b.icon_value AS board_icon_value,
                       l.name AS lane_name, ${utcIso("c.due_at")} AS card_due_at
                FROM reminders r
                JOIN cards c ON c.id = r.card_id AND c.user_id = r.user_id
                JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id
                JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id
                WHERE r.user_id = ${'$'}1 AND r.deleted_at IS NULL AND r.dismissed_at IS NULL
                  AND c.deleted_at IS NULL AND c.is_archived = FALSE AND COALESCE(c.is_template, FALSE) = FALSE AND l.deleted_at IS NULL AND b.deleted_at IS NULL
                  AND COALESCE(r.snoozed_until, r.trigger_at) >= ${'$'}2::timestamptz
                  AND COALESCE(r.snoozed_until, r.trigger_at) < ${'$'}3::timestamptz
                ORDER BY COALESCE(r.snoozed_until, r.trigger_at) ASC, r.id ASC
                LIMIT ${'$'}4
                """.trimIndent(),
                uid, fromUtc, toUtc, Limits.MAX_LIST_LIMIT + 1,
            )
            val tagsByCard = LinkedHashMap<String, MutableList<JsonObject>>()
            for (row in tagRows) {
                val cardId = row.str("agenda_card_id")
                tagsByCard.getOrPut(cardId) { ArrayList() }.add(row.toJsonObject(setOf("agenda_card_id")))
            }
            val cardsTruncated = cardRows.size > Limits.MAX_LIST_LIMIT
            val visibleCardRows = cardRows.take(Limits.MAX_LIST_LIMIT)
            val remindersTruncated = reminderRows.size > Limits.MAX_LIST_LIMIT
            val visibleReminderRows = reminderRows.take(Limits.MAX_LIST_LIMIT)
            val visibleReminderJsons = visibleReminderRows.map { it.toJsonObject(AGENDA_REMINDER_EXTRA_KEYS) }
            val remindersByCard = LinkedHashMap<String, MutableList<JsonObject>>()
            for (i in visibleReminderRows.indices) {
                val cardId = visibleReminderRows[i].str("card_id")
                remindersByCard.getOrPut(cardId) { ArrayList() }.add(visibleReminderJsons[i])
            }
            val overdueCardIds = LinkedHashSet<String>()
            val todayCardIds = LinkedHashSet<String>()
            fun classify(cardId: String, iso: String?) {
                if (iso.isNullOrBlank()) return
                val epoch = UtcTime.parseUtcEpochSecs(iso) ?: return
                if (epoch < nowSecs) {
                    overdueCardIds.add(cardId)
                } else if (Instant.ofEpochSecond(epoch).atOffset(offset).toLocalDate() == nowLocalDate) {
                    todayCardIds.add(cardId)
                }
            }
            val cardsJson = visibleCardRows.map { row ->
                val cardId = row.str("id")
                classify(cardId, row.strOrNull("due_at"))
                buildJsonObject {
                    put("card", row.toJsonObject(AGENDA_CARD_EXTRA_KEYS))
                    put("board_name", row.str("board_name"))
                    putNullable("board_theme_accent", row.strOrNull("board_theme_accent"))
                    put("board_prefix_mode", row.str("board_prefix_mode"))
                    putNullable("board_icon_kind", row.strOrNull("board_icon_kind"))
                    putNullable("board_icon_value", row.strOrNull("board_icon_value"))
                    put("lane_name", row.str("lane_name"))
                    put("lane_is_done", row.bool("lane_is_done"))
                    putNullable("done_lane_id", row.strOrNull("done_lane_id"))
                    put("tags", JsonArray(tagsByCard[cardId].orEmpty()))
                    put("reminders", JsonArray(remindersByCard[cardId].orEmpty()))
                }
            }
            val remindersJson = visibleReminderRows.mapIndexed { index, row ->
                val cardId = row.str("card_id")
                val effective = row.strOrNull("snoozed_until") ?: row.str("trigger_at")
                classify(cardId, effective)
                buildJsonObject {
                    put("reminder", visibleReminderJsons[index])
                    put("board_name", row.str("board_name"))
                    putNullable("board_theme_accent", row.strOrNull("board_theme_accent"))
                    put("board_prefix_mode", row.str("board_prefix_mode"))
                    putNullable("board_icon_kind", row.strOrNull("board_icon_kind"))
                    putNullable("board_icon_value", row.strOrNull("board_icon_value"))
                    put("lane_name", row.str("lane_name"))
                    putNullable("card_due_at", row.strOrNull("card_due_at"))
                }
            }
            buildJsonObject {
                put("from", fromUtc)
                put("to", toUtc)
                put("tz_offset_minutes", tzOffset)
                put("overdue_count", overdueCardIds.size)
                put("today_count", todayCardIds.size)
                put("has_more", cardsTruncated || remindersTruncated)
                put("cards", JsonArray(cardsJson))
                put("reminders", JsonArray(remindersJson))
            }.toString()
        }
    }
}
