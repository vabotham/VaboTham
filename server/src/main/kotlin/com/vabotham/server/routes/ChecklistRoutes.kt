package com.vabotham.server.routes

import com.vabotham.core.Limits
import com.vabotham.core.UtcTime
import com.vabotham.core.Validation
import com.vabotham.server.auth.userId
import com.vabotham.server.events.EventPublisher
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.receiveJsonObject
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.patch
import io.ktor.server.routing.post

fun Route.checklistRoutes(db: Db, events: EventPublisher) {
    post("/cards/{cardId}/checklists") {
        val cardId = call.parameters["cardId"]!!
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val body = call.receiveJsonObject(emptyMessage = "missing checklist text", invalidJsonMessage = "missing checklist text")
        if (!body.isTextual("text")) throw ApiException.badRequest("missing checklist text")
        val text = validateNonEmpty("checklist item", body.stringField("text")!!, Validation.MAX_CHECKLIST_TEXT_LEN)
        val itemId = resolveCreateId(call, body)
        val uid = call.userId

        val result = db.txForUser(uid) { conn ->
            conn.lockQuota("checklist_card_quota", cardId.lowercase())
            val initialBoardId = fetchCardBoardId(conn, cardId, uid) ?: throw ApiException.notFound()
            conn.lockActiveBoard(initialBoardId, uid)
            val boardId = fetchCardBoardId(conn, cardId, uid) ?: throw ApiException.notFound()
            val pos = conn.nextRankAfter("checklist_items", cardId, uid)
            val cnt = conn.query(
                "SELECT COUNT(*)::bigint AS cnt FROM checklist_items WHERE card_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
                cardId, uid,
            ).first().long("cnt")
            if (cnt >= Limits.MAX_CHECKLISTS_PER_CARD) {
                val existing = conn.query("SELECT $CHECKLIST_COLS FROM checklist_items WHERE id = \$1::uuid", itemId).firstOrNull()
                if (existing != null) {
                    return@txForUser Triple(HttpStatusCode.OK, ensureIdempotentReplay(existing, uid), null)
                }
                throw ApiException.quotaExceeded("maximum of 100 checklist items per card reached")
            }
            val now = UtcTime.nowUtcIso()
            val inserted = conn.query(
                "INSERT INTO checklist_items (id, user_id, card_id, text, is_done, position, created_at, updated_at) " +
                    "VALUES (\$1::uuid, \$2, \$3::uuid, \$4, FALSE, \$5, \$6::timestamptz, \$6::timestamptz) " +
                    "ON CONFLICT (id) DO NOTHING RETURNING $CHECKLIST_COLS",
                itemId, uid, cardId, text, pos, now,
            )
            if (inserted.isEmpty()) {
                val existing = ensureIdempotentReplay(
                    conn.query("SELECT $CHECKLIST_COLS FROM checklist_items WHERE id = \$1::uuid", itemId).firstOrNull(),
                    uid,
                )
                return@txForUser Triple(HttpStatusCode.OK, existing, null)
            }
            Triple(HttpStatusCode.Created, inserted[0], boardId)
        }
        result.third?.let { boardId ->
            publishBoardEvent(db, events, uid, boardId, "checklist", entityId = itemId)
        }
        call.respondJson(result.second.toJsonObject(), result.first)
    }

    patch("/checklists/{id}") {
        val itemId = call.parameters["id"]!!
        if (!validUuid(itemId)) throw ApiException.badRequest("invalid checklist item id")
        val body = call.receiveJsonObject()
        val uid = call.userId
        val updated = db.txForUser(uid) { conn ->
            val boardId = conn.lockChecklistItemBoard(itemId, uid)
            val rows = conn.query(
                "SELECT $CHECKLIST_JOIN_COLS FROM checklist_items ci JOIN cards c ON c.id = ci.card_id AND c.user_id = ci.user_id " +
                    "WHERE ci.id = \$1::uuid AND ci.user_id = \$2 AND ci.deleted_at IS NULL AND c.deleted_at IS NULL",
                itemId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            var text = rows[0].str("text")
            var isDone = rows[0].bool("is_done")
            if (body.containsKey("text")) {
                if (!body.isTextual("text")) throw ApiException.validation("text must be a string")
                text = validateNonEmpty("checklist item", body.stringField("text")!!, Validation.MAX_CHECKLIST_TEXT_LEN)
            }
            if (body.containsKey("is_done")) {
                isDone = body.booleanField("is_done")
                    ?: throw ApiException.validation("is_done must be a boolean")
            }
            val updatedRows = conn.query(
                "UPDATE checklist_items SET text = \$1, is_done = \$2, updated_at = \$3::timestamptz " +
                    "WHERE id = \$4::uuid AND user_id = \$5 AND deleted_at IS NULL RETURNING $CHECKLIST_COLS",
                text, isDone, UtcTime.nowUtcIso(), itemId, uid,
            )
            if (updatedRows.isEmpty()) throw ApiException.notFound()
            Pair(boardId, updatedRows[0])
        }
        publishBoardEvent(db, events, uid, updated.first, "checklist", entityId = itemId)
        call.respondJson(updated.second.toJsonObject())
    }

    post("/checklists/{id}/reorder") {
        val itemId = call.parameters["id"]!!
        if (!validUuid(itemId)) throw ApiException.badRequest("invalid checklist item id")
        val body = call.receiveJsonObject()
        val (beforeId, afterId) = parseNeighborIds(body)
        val uid = call.userId
        val updated = db.txForUser(uid) { conn ->
            val boardId = conn.lockChecklistItemBoard(itemId, uid)
            val rows = conn.query(
                "SELECT $CHECKLIST_JOIN_COLS FROM checklist_items ci JOIN cards c ON c.id = ci.card_id AND c.user_id = ci.user_id " +
                    "WHERE ci.id = \$1::uuid AND ci.user_id = \$2 AND ci.deleted_at IS NULL AND c.deleted_at IS NULL",
                itemId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            val parentCardId = rows[0].str("card_id")
            val beforePos = lookupRank(conn, "checklist_items", beforeId, uid, parentCardId)
            val afterPos = lookupRank(conn, "checklist_items", afterId, uid, parentCardId)
            val newPos = rankBetween(beforePos, afterPos)
            val updatedRows = conn.query(
                "UPDATE checklist_items SET position = \$1, updated_at = \$2::timestamptz " +
                    "WHERE id = \$3::uuid AND user_id = \$4 AND deleted_at IS NULL RETURNING $CHECKLIST_COLS",
                newPos, UtcTime.nowUtcIso(), itemId, uid,
            )
            if (updatedRows.isEmpty()) throw ApiException.notFound()
            Pair(boardId, updatedRows[0])
        }
        publishBoardEvent(db, events, uid, updated.first, "checklist", entityId = itemId)
        call.respondJson(updated.second.toJsonObject())
    }

    delete("/checklists/{id}") {
        val itemId = call.parameters["id"]!!
        if (!validUuid(itemId)) throw ApiException.badRequest("invalid checklist item id")
        val uid = call.userId
        val boardId = db.txForUser(uid) { conn ->
            val boardId = conn.lockChecklistItemBoard(itemId, uid)
            val now = conn.deleteTimestamp()
            val rows = conn.query(
                "UPDATE checklist_items ci SET deleted_at = \$1::timestamptz, updated_at = \$1::timestamptz " +
                    "FROM cards c WHERE ci.id = \$2::uuid AND ci.user_id = \$3 AND ci.deleted_at IS NULL " +
                    "AND c.id = ci.card_id AND c.user_id = ci.user_id AND c.deleted_at IS NULL RETURNING ci.id",
                now, itemId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            boardId
        }
        publishBoardEvent(db, events, uid, boardId, "checklist", op = "delete", entityId = itemId)
        call.respondNoContent()
    }
}
