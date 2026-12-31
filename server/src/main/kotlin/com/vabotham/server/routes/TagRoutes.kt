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
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post

fun Route.tagRoutes(db: Db, events: EventPublisher) {
    get("/boards/{boardId}/tags") {
        val boardId = call.parameters["boardId"]!!
        if (!validUuid(boardId)) throw ApiException.badRequest("invalid board id")
        val uid = call.userId
        val rows = db.read { conn ->
            ensureBoardExists(conn, boardId, uid)
            conn.query(
                "SELECT $TAG_COLS FROM tags WHERE board_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL " +
                    "ORDER BY name ASC LIMIT \$3",
                boardId, uid, Limits.MAX_LIST_LIMIT,
            )
        }
        call.respondJson(rowsToJsonArray(rows))
    }

    post("/boards/{boardId}/tags") {
        val boardId = call.parameters["boardId"]!!
        if (!validUuid(boardId)) throw ApiException.badRequest("invalid board id")
        val body = call.receiveJsonObject(emptyMessage = "missing tag name or color", invalidJsonMessage = "missing tag name or color")
        if (!body.isTextual("name") || !body.isTextual("color")) {
            throw ApiException.badRequest("missing tag name or color")
        }
        val name = validateNonEmpty("tag name", body.stringField("name")!!, Validation.MAX_NAME_LEN)
        val color = validateHexColor(body.stringField("color")!!)
        val tagId = resolveCreateId(call, body)
        val uid = call.userId
        var publish = false

        val result = db.txForUser(uid) { conn ->
            conn.lockActiveBoard(boardId, uid)
            val cnt = conn.query(
                "SELECT COUNT(*)::bigint AS cnt FROM tags WHERE board_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
                boardId, uid,
            ).first().long("cnt")
            if (cnt >= Limits.MAX_TAGS_PER_BOARD) {
                val existing = conn.query("SELECT $TAG_COLS FROM tags WHERE id = \$1::uuid", tagId).firstOrNull()
                if (existing != null) {
                    return@txForUser HttpStatusCode.OK to ensureIdempotentReplay(existing, uid)
                }
                throw ApiException.quotaExceeded("maximum of 200 active tags per board reached")
            }
            val now = UtcTime.nowUtcIso()
            val inserted = conn.query(
                "INSERT INTO tags (id, user_id, board_id, name, color, created_at, updated_at) " +
                    "VALUES (\$1::uuid, \$2, \$3::uuid, \$4, \$5, \$6::timestamptz, \$6::timestamptz) " +
                    "ON CONFLICT (id) DO NOTHING RETURNING $TAG_COLS",
                tagId, uid, boardId, name, color, now,
            )
            if (inserted.isEmpty()) {
                val existing = ensureIdempotentReplay(
                    conn.query("SELECT $TAG_COLS FROM tags WHERE id = \$1::uuid", tagId).firstOrNull(),
                    uid,
                )
                return@txForUser HttpStatusCode.OK to existing
            }
            publish = true
            HttpStatusCode.Created to inserted[0]
        }
        if (publish) publishBoardEvent(db, events, uid, boardId, "tag", entityId = tagId)
        call.respondJson(result.second.toJsonObject(), result.first)
    }

    patch("/tags/{id}") {
        val tagId = call.parameters["id"]!!
        if (!validUuid(tagId)) throw ApiException.badRequest("invalid tag id")
        val body = call.receiveJsonObject()
        val uid = call.userId
        val updated = db.txForUser(uid) { conn ->
            val boardId = conn.lockActiveTagBoard(tagId, uid)
            val rows = conn.query(
                "SELECT $TAG_COLS FROM tags WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
                tagId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            var name = rows[0].str("name")
            var color = rows[0].str("color")
            if (body.containsKey("name")) {
                if (!body.isTextual("name")) throw ApiException.validation("name must be a string")
                name = validateNonEmpty("tag name", body.stringField("name")!!, Validation.MAX_NAME_LEN)
            }
            if (body.containsKey("color")) {
                if (!body.isTextual("color")) throw ApiException.validation("color must be a string")
                color = validateHexColor(body.stringField("color")!!)
            }
            val updatedRows = conn.query(
                "UPDATE tags SET name = \$1, color = \$2, updated_at = \$3::timestamptz " +
                    "WHERE id = \$4::uuid AND user_id = \$5 AND deleted_at IS NULL RETURNING $TAG_COLS",
                name, color, UtcTime.nowUtcIso(), tagId, uid,
            )
            if (updatedRows.isEmpty()) throw ApiException.notFound()
            boardId to updatedRows[0]
        }
        publishBoardEvent(db, events, uid, updated.first, "tag", entityId = tagId)
        call.respondJson(updated.second.toJsonObject())
    }

    delete("/tags/{id}") {
        val tagId = call.parameters["id"]!!
        if (!validUuid(tagId)) throw ApiException.badRequest("invalid tag id")
        val uid = call.userId
        val boardId = db.txForUser(uid) { conn ->
            val boardId = conn.lockActiveTagBoard(tagId, uid)
            val now = conn.deleteTimestamp()
            val rows = conn.query(
                "UPDATE tags SET deleted_at = \$1::timestamptz, updated_at = \$1::timestamptz " +
                    "WHERE id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL RETURNING id",
                now, tagId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            conn.execute("DELETE FROM card_tags WHERE tag_id = \$1::uuid AND user_id = \$2", tagId, uid)
            boardId
        }
        publishBoardEvent(db, events, uid, boardId, "tag", op = "delete", entityId = tagId)
        call.respondNoContent()
    }
}
