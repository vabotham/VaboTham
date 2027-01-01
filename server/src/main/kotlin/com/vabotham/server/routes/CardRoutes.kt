package com.vabotham.server.routes

import com.vabotham.core.Limits
import com.vabotham.core.UtcTime
import com.vabotham.core.UuidV7
import com.vabotham.core.Validation
import com.vabotham.server.auth.userId
import com.vabotham.server.events.EventPublisher
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.receiveJsonObject
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

fun Route.cardRoutes(db: Db, events: EventPublisher) {
    get("/boards/{id}/archived") {
        val boardId = call.parameters["id"]!!
        if (!validUuid(boardId)) throw ApiException.badRequest("invalid board id")
        val uid = call.userId
        val limit = clampLimit(call)
        val fetchLimit = limit + 1
        val cursor = call.request.queryParameters["cursor"]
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
        call.respondJson(pageResponse(items, if (hasMore) lastId else null, hasMore))
    }

    get("/cards/{id}") {
        val cardId = call.parameters["id"]!!
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val uid = call.userId
        val view = db.read { conn ->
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
        call.respondJson(view)
    }

    post("/lanes/{laneId}/cards") {
        val laneId = call.parameters["laneId"]!!
        if (!validUuid(laneId)) throw ApiException.badRequest("invalid lane id")
        val body = call.receiveJsonObject(emptyMessage = "missing card title", invalidJsonMessage = "missing card title")
        if (!body.isTextual("title")) throw ApiException.badRequest("missing card title")
        val title = validateNonEmpty("card title", body.stringField("title")!!, Validation.MAX_CARD_TITLE_LEN)
        val insertTop = body.isTextual("edge") && body.stringField("edge") == "top"
        val cardId = resolveCreateId(call, body)
        val uid = call.userId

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
        call.respondJson(result.second, result.first)
    }

    patch("/cards/{id}") {
        val cardId = call.parameters["id"]!!
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val body = call.receiveJsonObject()
        val uid = call.userId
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
                // Templates do not stay archived or keep active reminders/due-date noise.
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
        call.respondJson(result.second)
    }

    post("/cards/{id}/move") {
        val cardId = call.parameters["id"]!!
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val body = call.receiveJsonObject(
            emptyMessage = "missing or invalid target_lane_id",
            invalidJsonMessage = "missing or invalid target_lane_id",
        )
        if (!body.isTextual("target_lane_id") || !validUuid(body.stringField("target_lane_id"))) {
            throw ApiException.badRequest("missing or invalid target_lane_id")
        }
        val targetLaneId = body.stringField("target_lane_id")!!
        val (beforeId, afterId) = parseNeighborIds(body)
        val uid = call.userId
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
        call.respondJson(result.second.toJsonObject())
    }

    delete("/cards/{id}") {
        val cardId = call.parameters["id"]!!
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val uid = call.userId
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
        call.respondNoContent()
    }

    post("/cards/{id}/restore") {
        val cardId = call.parameters["id"]!!
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val uid = call.userId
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
        call.respondJson(restored.toJsonObject())
    }

    post("/cards/{id}/duplicate") {
        val sourceCardId = call.parameters["id"]!!
        if (!validUuid(sourceCardId)) throw ApiException.badRequest("invalid card id")
        val body = call.receiveJsonObject()
        val uid = call.userId
        val newCardId = resolveCreateId(call, body)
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

            // Idempotent replay check before source/target validation or quota enforcement.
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

            // Reminders are intentionally never copied onto duplicates or template instances.
            Triple(HttpStatusCode.Created, cardView(inserted[0], copiedTagIds, copiedChecklists), targetBoardId)
        }
        result.third?.let { boardId ->
            publishBoardEvent(db, events, uid, boardId, "card", entityId = newCardId)
        }
        call.respondJson(result.second, result.first)
    }
}
