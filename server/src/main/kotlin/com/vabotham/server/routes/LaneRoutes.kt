package com.vabotham.server.routes

import com.vabotham.core.Limits
import com.vabotham.core.UtcTime
import com.vabotham.core.UuidV7
import com.vabotham.core.Validation
import com.vabotham.server.auth.userId
import com.vabotham.server.events.EventPublisher
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.receiveJsonObject
import com.vabotham.server.http.receiveOptionalJsonObject
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import kotlinx.serialization.json.JsonNull

fun Route.laneRoutes(db: Db, events: EventPublisher) {
    post("/boards/{boardId}/lanes") {
        val boardId = call.parameters["boardId"]!!
        if (!validUuid(boardId)) throw ApiException.badRequest("invalid board id")
        val body = call.receiveJsonObject(emptyMessage = "missing lane name", invalidJsonMessage = "missing lane name")
        if (!body.isTextual("name")) throw ApiException.badRequest("missing lane name")
        val name = validateNonEmpty("lane name", body.stringField("name")!!, Validation.MAX_NAME_LEN)
        var accent = ""
        if (body.hasNonNull("accent_color")) {
            if (!body.isTextual("accent_color")) throw ApiException.validation("accent_color must be a string")
            accent = validateHexColor(body.stringField("accent_color")!!)
        }
        var wip: Int? = null
        if (body.hasNonNull("wip_limit")) {
            val parsed = body.intField("wip_limit")
                ?: throw ApiException.validation("wip_limit must be an integer")
            wip = parsed
            validateWipLimit(wip)
        }
        var isDone = false
        if (body.hasNonNull("is_done")) {
            isDone = body.booleanField("is_done")
                ?: throw ApiException.validation("is_done must be a boolean")
        }
        val modeRaw = if (body.hasNonNull("prefix_mode")) {
            if (!body.isTextual("prefix_mode")) throw ApiException.validation("prefix_mode must be a string")
            body.stringField("prefix_mode")!!
        } else null
        val kindRaw = if (body.hasNonNull("icon_kind")) {
            if (!body.isTextual("icon_kind")) throw ApiException.validation("icon_kind must be a string")
            body.stringField("icon_kind")!!
        } else null
        val valueRaw = if (body.hasNonNull("icon_value")) {
            if (!body.isTextual("icon_value")) throw ApiException.validation("icon_value must be a string")
            body.stringField("icon_value")!!
        } else null
        val prefix = resolveLanePrefix(modeRaw, kindRaw, valueRaw)
        val laneId = resolveCreateId(call, body)
        val uid = call.userId
        val now = UtcTime.nowUtcIso()
        var publish = false

        val result = db.txForUser(uid) { conn ->
            conn.lockActiveBoard(boardId, uid)
            val pos = conn.nextRankAfter("lanes", boardId, uid)
            val cnt = conn.query(
                "SELECT COUNT(*)::bigint AS cnt FROM lanes WHERE board_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
                boardId, uid,
            ).first().long("cnt")
            if (cnt >= Limits.MAX_LANES_PER_BOARD) {
                val existing = conn.query("SELECT $LANE_COLS FROM lanes WHERE id = \$1::uuid", laneId).firstOrNull()
                if (existing != null) {
                    return@txForUser HttpStatusCode.OK to ensureIdempotentReplay(existing, uid)
                }
                throw ApiException.quotaExceeded("maximum of 30 active lanes per board reached")
            }
            val inserted = conn.query(
                "INSERT INTO lanes (id, user_id, board_id, name, position, accent_color, wip_limit, is_collapsed, is_done, " +
                    "prefix_mode, icon_kind, icon_value, created_at, updated_at) " +
                    "VALUES (\$1::uuid, \$2, \$3::uuid, \$4, \$5, NULLIF(\$6, ''), CAST(NULLIF(\$7, '') AS integer), FALSE, \$8, " +
                    "\$9, \$10, \$11, \$12::timestamptz, \$12::timestamptz) ON CONFLICT (id) DO NOTHING RETURNING $LANE_COLS",
                laneId, uid, boardId, name, pos, accent, wip?.toString() ?: "", isDone,
                prefix.mode, prefix.iconKind, prefix.iconValue, now,
            )
            if (inserted.isEmpty()) {
                val existing = ensureIdempotentReplay(
                    conn.query("SELECT $LANE_COLS FROM lanes WHERE id = \$1::uuid", laneId).firstOrNull(),
                    uid,
                )
                return@txForUser HttpStatusCode.OK to existing
            }
            publish = true
            HttpStatusCode.Created to inserted[0]
        }
        if (publish) publishBoardEvent(db, events, uid, boardId, "lane", entityId = laneId)
        call.respondJson(result.second.toJsonObject(), result.first)
    }

    patch("/lanes/{id}") {
        val laneId = call.parameters["id"]!!
        if (!validUuid(laneId)) throw ApiException.badRequest("invalid lane id")
        val body = call.receiveJsonObject()
        val uid = call.userId
        val now = UtcTime.nowUtcIso()
        val updated = db.txForUser(uid) { conn ->
            conn.lockActiveLane(laneId, uid)
            val rows = conn.query(
                "SELECT $LANE_COLS FROM lanes WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
                laneId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            val row = rows[0]
            var name = row.str("name")
            var accent = row.strOrNull("accent_color") ?: ""
            var wip = row.intOrNull("wip_limit")
            var collapsed = row.bool("is_collapsed")
            var isDone = row.bool("is_done")
            val wasDone = isDone
            val existingPrefixMode = row.str("prefix_mode")
            val existingIconKind = row.strOrNull("icon_kind")
            val existingIconValue = row.strOrNull("icon_value")
            if (body.containsKey("name")) {
                if (!body.isTextual("name")) throw ApiException.validation("name must be a string")
                name = validateNonEmpty("lane name", body.stringField("name")!!, Validation.MAX_NAME_LEN)
            }
            if (body.containsKey("accent_color")) {
                val element = body["accent_color"]
                if (element is JsonNull) {
                    accent = ""
                } else if (body.isTextual("accent_color")) {
                    accent = validateHexColor(body.stringField("accent_color")!!)
                } else {
                    throw ApiException.validation("accent_color must be a string or null")
                }
            }
            if (body.containsKey("wip_limit")) {
                val element = body["wip_limit"]
                if (element is JsonNull) {
                    wip = null
                } else {
                    val parsed = body.intField("wip_limit")
                        ?: throw ApiException.validation("wip_limit must be an integer or null")
                    wip = parsed
                    validateWipLimit(wip)
                }
            }
            if (body.containsKey("is_collapsed")) {
                collapsed = body.booleanField("is_collapsed")
                    ?: throw ApiException.validation("is_collapsed must be a boolean")
            }
            if (body.containsKey("is_done")) {
                isDone = body.booleanField("is_done")
                    ?: throw ApiException.validation("is_done must be a boolean")
            }
            val prefix = resolveLanePrefixPatch(
                body,
                existingMode = existingPrefixMode,
                existingKind = existingIconKind,
                existingValue = existingIconValue,
            )
            val rowsUpdated = conn.query(
                "UPDATE lanes SET name = \$1, accent_color = NULLIF(\$2, ''), " +
                    "wip_limit = CAST(NULLIF(\$3, '') AS integer), is_collapsed = \$4, is_done = \$5, " +
                    "prefix_mode = \$9, icon_kind = \$10, icon_value = \$11, updated_at = \$6::timestamptz " +
                    "WHERE id = \$7::uuid AND user_id = \$8 AND deleted_at IS NULL RETURNING $LANE_COLS",
                name, accent, wip?.toString() ?: "", collapsed, isDone, now, laneId, uid,
                prefix.mode, prefix.iconKind, prefix.iconValue,
            )
            if (rowsUpdated.isEmpty()) throw ApiException.notFound()
            if (wasDone != isDone) {
                if (isDone) {
                    conn.execute(
                        "UPDATE cards SET completed_at = COALESCE(completed_at, \$1::timestamptz), updated_at = \$1::timestamptz " +
                            "WHERE lane_id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL AND COALESCE(is_template, FALSE) = FALSE AND completed_at IS NULL",
                        now, laneId, uid,
                    )
                } else {
                    conn.execute(
                        "UPDATE cards SET completed_at = NULL, updated_at = \$1::timestamptz " +
                            "WHERE lane_id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL AND completed_at IS NOT NULL",
                        now, laneId, uid,
                    )
                }
            }
            rowsUpdated[0]
        }
        publishBoardEvent(db, events, uid, updated.str("board_id"), "lane", entityId = laneId)
        call.respondJson(updated.toJsonObject())
    }

    post("/lanes/{id}/reorder") {
        val laneId = call.parameters["id"]!!
        if (!validUuid(laneId)) throw ApiException.badRequest("invalid lane id")
        val body = call.receiveJsonObject()
        val uid = call.userId
        val (beforeId, afterId) = parseNeighborIds(body)
        val now = UtcTime.nowUtcIso()
        val updated = db.txForUser(uid) { conn ->
            val boardId = conn.lockActiveLane(laneId, uid)
            val beforePos = lookupRank(conn, "lanes", beforeId, uid, boardId)
            val afterPos = lookupRank(conn, "lanes", afterId, uid, boardId)
            val newPos = rankBetween(beforePos, afterPos)
            val rows = conn.query(
                "UPDATE lanes SET position = \$1, updated_at = \$2::timestamptz " +
                    "WHERE id = \$3::uuid AND user_id = \$4 AND deleted_at IS NULL RETURNING $LANE_COLS",
                newPos, now, laneId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            Pair(boardId, rows[0])
        }
        publishBoardEvent(db, events, uid, updated.first, "lane", entityId = laneId)
        call.respondJson(updated.second.toJsonObject())
    }

    delete("/lanes/{id}") {
        val laneId = call.parameters["id"]!!
        if (!validUuid(laneId)) throw ApiException.badRequest("invalid lane id")
        val body = call.receiveOptionalJsonObject()
        var mode = "delete_cards"
        if (body != null) {
            if (!body.hasNonNull("mode")) throw ApiException.badRequest("missing lane delete mode")
            if (!body.isTextual("mode")) throw ApiException.validation("mode must be a string")
            mode = body.stringField("mode")!!
        }
        if (mode != "move_cards_to" && mode != "delete_cards") {
            throw ApiException.badRequest("invalid lane delete mode")
        }
        val uid = call.userId
        val boardId = db.txForUser(uid) { conn ->
            val boardId = conn.lockActiveLane(laneId, uid)
            val now = conn.deleteTimestamp()
            if (mode == "move_cards_to") {
                if (body == null || !body.isTextual("target_lane_id") || !validUuid(body.stringField("target_lane_id"))) {
                    throw ApiException.badRequest("missing or invalid target_lane_id")
                }
                val targetId = body.stringField("target_lane_id")!!
                if (targetId.equals(laneId, ignoreCase = true)) {
                    throw ApiException.badRequest("target lane must differ from deleted lane")
                }
                val targetOk = conn.query(
                    "SELECT COALESCE(is_done, FALSE) AS is_done FROM lanes WHERE id = \$1::uuid AND board_id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL FOR UPDATE",
                    targetId, boardId, uid,
                )
                if (targetOk.isEmpty()) throw ApiException(HttpStatusCode.NotFound, "not_found", "target lane not found")
                val targetIsDone = targetOk[0].bool("is_done")
                var tail = conn.query(
                    "SELECT position FROM cards WHERE lane_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL " +
                        "ORDER BY position DESC LIMIT 1",
                    targetId, uid,
                ).firstOrNull()?.str("position")
                val cardRows = conn.query(
                    "SELECT id::text AS id FROM cards WHERE lane_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL " +
                        "ORDER BY position ASC",
                    laneId, uid,
                )
                for (card in cardRows) {
                    val nextPos = rankBetween(tail, null)
                    if (targetIsDone) {
                        conn.execute(
                            "UPDATE cards SET lane_id = \$1::uuid, position = \$2, " +
                                "completed_at = CASE WHEN COALESCE(is_template, FALSE) = FALSE THEN COALESCE(completed_at, \$3::timestamptz) ELSE NULL END, " +
                                "updated_at = \$3::timestamptz WHERE id = \$4::uuid AND user_id = \$5",
                            targetId, nextPos, now, card.str("id"), uid,
                        )
                    } else {
                        conn.execute(
                            "UPDATE cards SET lane_id = \$1::uuid, position = \$2, completed_at = NULL, updated_at = \$3::timestamptz " +
                                "WHERE id = \$4::uuid AND user_id = \$5",
                            targetId, nextPos, now, card.str("id"), uid,
                        )
                    }
                    tail = nextPos
                }
            } else {
                conn.execute(
                    "UPDATE checklist_items SET deleted_at = \$1::timestamptz, updated_at = \$1::timestamptz " +
                        "WHERE user_id = \$2 AND deleted_at IS NULL AND card_id IN " +
                        "(SELECT id FROM cards WHERE lane_id = \$3::uuid AND user_id = \$2)",
                    now, uid, laneId,
                )
                conn.execute(
                    "UPDATE reminders SET deleted_at = \$1::timestamptz, updated_at = \$1::timestamptz " +
                        "WHERE user_id = \$2 AND deleted_at IS NULL AND card_id IN " +
                        "(SELECT id FROM cards WHERE lane_id = \$3::uuid AND user_id = \$2)",
                    now, uid, laneId,
                )
                conn.execute(
                    "UPDATE cards SET deleted_at = \$1::timestamptz, updated_at = \$1::timestamptz " +
                        "WHERE lane_id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL",
                    now, laneId, uid,
                )
            }
            val affected = conn.execute(
                "UPDATE lanes SET deleted_at = \$1::timestamptz, updated_at = \$1::timestamptz " +
                    "WHERE id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL",
                now, laneId, uid,
            )
            if (affected == 0) throw ApiException.notFound()
            boardId
        }
        publishBoardEvent(db, events, uid, boardId, "lane", op = "resync", entityId = laneId)
        call.respondNoContent()
    }

    post("/lanes/{id}/restore") {
        val laneId = call.parameters["id"]!!
        if (!validUuid(laneId)) throw ApiException.badRequest("invalid lane id")
        val uid = call.userId
        val restored = db.txForUser(uid) { conn ->
            val current = conn.query(
                "SELECT board_id::text AS board_id FROM lanes " +
                    "WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NOT NULL",
                laneId, uid,
            )
            if (current.isEmpty()) throw ApiException.notFound()
            val boardId = current[0].str("board_id")
            conn.lockActiveBoard(boardId, uid)
            val lockedLane = conn.query(
                "SELECT 1 FROM lanes WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NOT NULL FOR UPDATE",
                laneId, uid,
            )
            if (lockedLane.isEmpty()) throw ApiException.notFound()
            val cnt = conn.query(
                "SELECT COUNT(*)::bigint AS cnt FROM lanes WHERE board_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
                boardId, uid,
            ).first().long("cnt")
            if (cnt >= Limits.MAX_LANES_PER_BOARD) {
                throw ApiException.quotaExceeded("maximum of 30 active lanes per board reached")
            }
            val rows = conn.query(
                "UPDATE lanes SET deleted_at = NULL, updated_at = \$1::timestamptz " +
                    "WHERE id = \$2::uuid AND user_id = \$3 AND deleted_at IS NOT NULL RETURNING $LANE_COLS",
                UtcTime.nowUtcIso(), laneId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            rows[0]
        }
        publishBoardEvent(db, events, uid, restored.str("board_id"), "lane", entityId = laneId)
        call.respondJson(restored.toJsonObject())
    }
}
