package com.vabotham.server.routes

import com.vabotham.core.BoardBackgroundPreset
import com.vabotham.core.BoardTemplate
import com.vabotham.core.Limits
import com.vabotham.core.UtcTime
import com.vabotham.core.UuidV7
import com.vabotham.core.VaboThamJson
import com.vabotham.core.Validation
import com.vabotham.server.auth.userId
import com.vabotham.server.events.EventPublisher
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.JSON_CONTENT_TYPE
import com.vabotham.server.http.receiveJsonObject
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.sql.Connection

internal fun loadBoardDetailObject(conn: Connection, boardId: String, uid: String): JsonObject? =
    loadBoardDetailPayload(conn, boardId, uid)?.let { VaboThamJson.parseToJsonElement(it).jsonObject }

internal fun loadBoardDetailPayload(conn: Connection, boardId: String, uid: String): String? {
    val rows = conn.query(
        """
        SELECT json_build_object(
            'board', json_build_object(
                'id', b.id::text,
                'user_id', b.user_id,
                'name', b.name,
                'description', COALESCE(b.description, ''),
                'template', b.template,
                'theme_accent', b.theme_accent,
                'prefix_mode', COALESCE(b.prefix_mode, 'color'),
                'icon_kind', b.icon_kind,
                'icon_value', b.icon_value,
                'background_preset', COALESCE(b.background_preset, 'default'),
                'sync_rev', b.sync_rev,
                'created_at', ${utcIso("b.created_at")},
                'updated_at', ${utcIso("b.updated_at")},
                'deleted_at', ${utcIso("b.deleted_at")}
            ),
            'lanes', COALESCE((
                SELECT json_agg(sub.obj ORDER BY sub.sort_position ASC, sub.sort_id ASC) FROM (
                    SELECT
                        l.position AS sort_position,
                        l.id AS sort_id,
                        json_build_object(
                        'id', l.id::text,
                        'user_id', l.user_id,
                        'board_id', l.board_id::text,
                        'name', l.name,
                        'position', l.position,
                        'accent_color', l.accent_color,
                        'wip_limit', l.wip_limit,
                        'is_collapsed', l.is_collapsed,
                        'is_done', l.is_done,
                        'prefix_mode', COALESCE(l.prefix_mode, 'color'),
                        'icon_kind', l.icon_kind,
                        'icon_value', l.icon_value,
                        'created_at', ${utcIso("l.created_at")},
                        'updated_at', ${utcIso("l.updated_at")},
                        'deleted_at', ${utcIso("l.deleted_at")}
                    ) AS obj
                    FROM lanes l
                    WHERE l.board_id = b.id AND l.user_id = ${'$'}2 AND l.deleted_at IS NULL
                    ORDER BY l.position ASC, l.id ASC
                    LIMIT ${Limits.MAX_BOARD_LANES_READ}
                ) sub
            ), '[]'::json),
            'tags', COALESCE((
                SELECT json_agg(sub.obj ORDER BY sub.sort_name ASC, sub.sort_id ASC) FROM (
                    SELECT
                        t.name AS sort_name,
                        t.id AS sort_id,
                        json_build_object(
                        'id', t.id::text,
                        'user_id', t.user_id,
                        'board_id', t.board_id::text,
                        'name', t.name,
                        'color', t.color,
                        'created_at', ${utcIso("t.created_at")},
                        'updated_at', ${utcIso("t.updated_at")},
                        'deleted_at', ${utcIso("t.deleted_at")}
                    ) AS obj
                    FROM tags t
                    WHERE t.board_id = b.id AND t.user_id = ${'$'}2 AND t.deleted_at IS NULL
                    ORDER BY t.name ASC, t.id ASC
                    LIMIT ${Limits.MAX_TAGS_PER_BOARD}
                ) sub
            ), '[]'::json),
            'cards', COALESCE((
                SELECT json_agg(csub.obj ORDER BY csub.sort_lane_id ASC, csub.sort_position ASC, csub.sort_id ASC) FROM (
                    SELECT
                        c.lane_id AS sort_lane_id,
                        c.position AS sort_position,
                        c.id AS sort_id,
                        json_build_object(
                        'card', json_build_object(
                            'id', c.id::text,
                            'user_id', c.user_id,
                            'board_id', c.board_id::text,
                            'lane_id', c.lane_id::text,
                            'title', c.title,
                            'description_md', c.description_md,
                            'position', c.position,
                            'due_at', ${utcIso("c.due_at")},
                            'is_archived', c.is_archived,
                            'is_template', COALESCE(c.is_template, FALSE),
                            'created_at', ${utcIso("c.created_at")},
                            'updated_at', ${utcIso("c.updated_at")},
                            'deleted_at', ${utcIso("c.deleted_at")}
                        ),
                        'tag_ids', COALESCE((
                            SELECT json_agg(ct.tag_id::text ORDER BY ct.tag_id::text)
                            FROM card_tags ct
                            JOIN tags t ON t.id = ct.tag_id AND t.user_id = ct.user_id
                            WHERE ct.card_id = c.id AND ct.user_id = ${'$'}2 AND t.deleted_at IS NULL
                        ), '[]'::json),
                        'checklist_items', COALESCE((
                            SELECT json_agg(cisub.obj ORDER BY cisub.sort_position ASC, cisub.sort_id ASC) FROM (
                                SELECT
                                    ci.position AS sort_position,
                                    ci.id AS sort_id,
                                    json_build_object(
                                    'id', ci.id::text,
                                    'user_id', ci.user_id,
                                    'card_id', ci.card_id::text,
                                    'text', ci.text,
                                    'is_done', ci.is_done,
                                    'position', ci.position,
                                    'created_at', ${utcIso("ci.created_at")},
                                    'updated_at', ${utcIso("ci.updated_at")},
                                    'deleted_at', ${utcIso("ci.deleted_at")}
                                ) AS obj
                                FROM checklist_items ci
                                WHERE ci.card_id = c.id AND ci.user_id = ${'$'}2 AND ci.deleted_at IS NULL
                                ORDER BY ci.position ASC, ci.id ASC
                                LIMIT ${Limits.MAX_CHECKLISTS_PER_CARD}
                            ) cisub
                        ), '[]'::json)
                    ) AS obj
                    FROM cards c
                    JOIN lanes cl ON cl.id = c.lane_id AND cl.user_id = c.user_id AND cl.deleted_at IS NULL
                    WHERE c.board_id = b.id AND c.user_id = ${'$'}2
                      AND c.deleted_at IS NULL AND c.is_archived = FALSE
                    ORDER BY c.lane_id ASC, c.position ASC, c.id ASC
                    LIMIT ${Limits.MAX_ACTIVE_CARDS_PER_BOARD + Limits.MAX_TEMPLATES_PER_BOARD}
                ) csub
            ), '[]'::json)
        )::text AS payload
        FROM boards b
        WHERE b.id = ${'$'}1::uuid AND b.user_id = ${'$'}2 AND b.deleted_at IS NULL
        """.trimIndent(),
        boardId, uid,
    )
    return rows.firstOrNull()?.strOrNull("payload")
}

fun Route.boardRoutes(db: Db, events: EventPublisher) {
    get("/boards") {
        val uid = call.userId
        val limit = clampLimit(call)
        val fetchLimit = limit + 1
        val cursor = call.request.queryParameters["cursor"]
        val rows = db.read { conn ->
            if (!cursor.isNullOrEmpty()) {
                if (!validUuid(cursor)) throw ApiException.badRequest("invalid pagination cursor")
                conn.query(
                    "SELECT $BOARD_COLS FROM boards WHERE user_id = ${'$'}1 AND deleted_at IS NULL " +
                        "AND id > ${'$'}2::uuid ORDER BY id ASC LIMIT ${'$'}3",
                    uid, cursor, fetchLimit,
                )
            } else {
                conn.query(
                    "SELECT $BOARD_COLS FROM boards WHERE user_id = ${'$'}1 AND deleted_at IS NULL ORDER BY id ASC LIMIT ${'$'}2",
                    uid, fetchLimit,
                )
            }
        }
        val hasMore = rows.size > limit
        val items = rows.take(limit.toInt()).map { it.toJsonObject() }
        val lastId = rows.take(limit.toInt()).lastOrNull()?.str("id")
        call.respondJson(pageResponse(items, if (hasMore) lastId else null, hasMore))
    }

    post("/boards") {
        val body = call.receiveJsonObject(emptyMessage = "missing board name", invalidJsonMessage = "missing board name")
        if (!body.isTextual("name")) throw ApiException.badRequest("missing board name")
        val name = validateNonEmpty("board name", body.stringField("name")!!, Validation.MAX_NAME_LEN)
        var description = ""
        if (body.hasNonNull("description")) {
            if (!body.isTextual("description")) throw ApiException.validation("description must be a string")
            description = validateBoardDescription(body.stringField("description")!!)
        }
        var accent: String? = null
        if (body.hasNonNull("theme_accent")) {
            if (!body.isTextual("theme_accent")) throw ApiException.validation("theme_accent must be a string")
            accent = validateHexColor(body.stringField("theme_accent")!!)
        }
        val prefix = parseBoardPrefixCreate(body)
        val backgroundPreset = if (body.hasNonNull("background_preset")) {
            if (!body.isTextual("background_preset")) throw ApiException.validation("background_preset must be a string")
            val raw = body.stringField("background_preset")!!
            if (!BoardBackgroundPreset.isValid(raw)) {
                throw ApiException.validation("invalid background_preset")
            }
            raw
        } else {
            BoardBackgroundPreset.Default.id
        }
        val boardId = resolveCreateId(call, body)
        val templateStr = if (body.isTextual("template")) body.stringField("template")!! else "classic_kanban"
        val tpl = parseTemplate(templateStr)
        var includeSampleCards = false
        if (body.hasNonNull("include_sample_cards")) {
            includeSampleCards = body.booleanField("include_sample_cards")
                ?: throw ApiException.validation("include_sample_cards must be a boolean")
        }
        val acceptLanguage = call.request.headers[HttpHeaders.AcceptLanguage]
        val uid = call.userId
        val now = UtcTime.nowUtcIso()
        var publish = false

        val result = db.txForUser(uid) { conn ->
            conn.lockUserQuota("board_quota", uid)
            val cnt = conn.query(
                "SELECT COUNT(*)::bigint AS cnt FROM boards WHERE user_id = ${'$'}1 AND deleted_at IS NULL",
                uid,
            ).first().long("cnt")
            if (cnt >= Limits.MAX_BOARDS_PER_USER) {
                val existing = conn.query(
                    "SELECT $BOARD_COLS FROM boards WHERE id = ${'$'}1::uuid",
                    boardId,
                ).firstOrNull()
                if (existing != null) {
                    ensureIdempotentReplay(existing, uid)
                    val detail = loadBoardDetailObject(conn, boardId, uid) ?: throw ApiException.notFound()
                    return@txForUser HttpStatusCode.OK to detail
                }
                throw ApiException.quotaExceeded("maximum of 25 active boards reached")
            }

            val inserted = conn.query(
                "INSERT INTO boards (id, user_id, name, description, template, theme_accent, prefix_mode, icon_kind, icon_value, background_preset, created_at, updated_at) " +
                    "VALUES (${'$'}1::uuid, ${'$'}2, ${'$'}3, ${'$'}4, ${'$'}5, NULLIF(${'$'}6, ''), ${'$'}7, ${'$'}8, ${'$'}9, ${'$'}10, ${'$'}11::timestamptz, ${'$'}11::timestamptz) " +
                    "ON CONFLICT (id) DO NOTHING RETURNING $BOARD_COLS",
                boardId, uid, name, description, tpl.dbStr, accent ?: "", prefix.mode, prefix.iconKind, prefix.iconValue, backgroundPreset, now,
            )
            if (inserted.isEmpty()) {
                ensureIdempotentReplay(
                    conn.query("SELECT $BOARD_COLS FROM boards WHERE id = ${'$'}1::uuid", boardId).firstOrNull(),
                    uid,
                )
                val detail = loadBoardDetailObject(conn, boardId, uid) ?: throw ApiException.notFound()
                return@txForUser HttpStatusCode.OK to detail
            }

            val laneSpecs = StarterTemplateCatalog.laneSpecs(tpl, acceptLanguage)
            val ranks = initialRanks(laneSpecs.size)
            val lanes = ArrayList<Row>()
            val createdLaneIds = ArrayList<String>()
            for (i in laneSpecs.indices) {
                val spec = laneSpecs[i]
                val lid = UuidV7.generate()
                val lane = conn.query(
                    "INSERT INTO lanes (id, user_id, board_id, name, position, is_collapsed, is_done, " +
                        "prefix_mode, icon_kind, icon_value, created_at, updated_at) " +
                        "VALUES (${'$'}1::uuid, ${'$'}2, ${'$'}3::uuid, ${'$'}4, ${'$'}5, FALSE, ${'$'}6, ${'$'}7, ${'$'}8, ${'$'}9, " +
                        "${'$'}10::timestamptz, ${'$'}10::timestamptz) RETURNING $LANE_COLS",
                    lid, uid, boardId, spec.name, ranks[i], spec.isDone,
                    spec.prefixMode, spec.iconKind, spec.iconValue, now,
                ).first()
                lanes.add(lane)
                createdLaneIds.add(lid)
            }

            val cards = ArrayList<JsonObject>()
            if (includeSampleCards && createdLaneIds.size >= 3) {
                val samples: List<StarterSample> = StarterTemplateCatalog.samples(tpl, acceptLanguage)
                val cardRanks = initialRanks(samples.size)
                for (i in samples.indices) {
                    val sample = samples[i]
                    val cid = UuidV7.generate()
                    val completedAt = if (laneSpecs[sample.laneIdx].isDone) now else null
                    val card = conn.query(
                        "INSERT INTO cards (id, user_id, board_id, lane_id, title, description_md, position, " +
                            "is_archived, completed_at, created_at, updated_at) VALUES (${'$'}1::uuid, ${'$'}2, ${'$'}3::uuid, ${'$'}4::uuid, ${'$'}5, ${'$'}6, ${'$'}7, " +
                            "FALSE, ${'$'}9::timestamptz, ${'$'}8::timestamptz, ${'$'}8::timestamptz) RETURNING $CARD_COLS",
                        cid, uid, boardId, createdLaneIds[sample.laneIdx], sample.title, sample.desc, cardRanks[i], now, completedAt,
                    ).first()
                    cards.add(cardView(card))
                }
            }

            publish = true
            val finalBoard = conn.query(
                "SELECT $BOARD_COLS FROM boards WHERE id = ${'$'}1::uuid AND user_id = ${'$'}2",
                boardId, uid,
            ).first()
            HttpStatusCode.Created to boardResponse(finalBoard, lanes, cards, emptyList())
        }
        if (publish) publishBoardEvent(db, events, uid, boardId, "board", entityId = boardId)
        call.respondJson(result.second, result.first)
    }

    get("/boards/{id}") {
        val boardId = call.parameters["id"]!!
        if (!validUuid(boardId)) throw ApiException.badRequest("invalid board id")
        val uid = call.userId
        val payload = db.read { conn -> loadBoardDetailPayload(conn, boardId, uid) }
        if (payload == null) throw ApiException.notFound()
        call.respondText(payload, JSON_CONTENT_TYPE)
    }

    get("/boards/{id}/changes") {
        val boardId = call.parameters["id"]!!
        if (!validUuid(boardId)) throw ApiException.badRequest("invalid board id")
        val sinceRaw = call.request.queryParameters["since"]
        val since = if (sinceRaw.isNullOrBlank()) 0L else {
            sinceRaw.toLongOrNull()?.takeIf { it >= 0 }
                ?: throw ApiException.badRequest("invalid since revision")
        }
        val uid = call.userId
        val payload = db.read { conn ->
            val boardRows = conn.query(
                "SELECT $BOARD_COLS, purged_sync_rev FROM boards WHERE id = ${'$'}1::uuid AND user_id = ${'$'}2 AND deleted_at IS NULL",
                boardId, uid,
            )
            if (boardRows.isEmpty()) throw ApiException.notFound()
            val board = boardRows[0]
            val syncRev = board.long("sync_rev")
            val purgedSyncRev = board.long("purged_sync_rev")
            val changedCount = conn.query(
                """
                SELECT (
                    (SELECT COUNT(*) FROM lanes WHERE board_id = ${'$'}1::uuid AND user_id = ${'$'}2 AND updated_rev > ${'$'}3) +
                    (SELECT COUNT(*) FROM cards WHERE board_id = ${'$'}1::uuid AND user_id = ${'$'}2 AND updated_rev > ${'$'}3) +
                    (SELECT COUNT(*) FROM checklist_items ci JOIN cards c ON c.id = ci.card_id AND c.user_id = ci.user_id
                     WHERE c.board_id = ${'$'}1::uuid AND c.user_id = ${'$'}2 AND ci.updated_rev > ${'$'}3) +
                    (SELECT COUNT(*) FROM reminders r JOIN cards c ON c.id = r.card_id AND c.user_id = r.user_id
                     WHERE c.board_id = ${'$'}1::uuid AND c.user_id = ${'$'}2 AND r.updated_rev > ${'$'}3) +
                    (SELECT COUNT(*) FROM tags WHERE board_id = ${'$'}1::uuid AND user_id = ${'$'}2 AND updated_rev > ${'$'}3)
                )::bigint AS cnt
                """.trimIndent(),
                boardId, uid, since,
            ).first().long("cnt")
            val resync = since < purgedSyncRev || since > syncRev || syncRev - since > 500 || changedCount > 1500
            val response = buildJsonObject {
                put("sync_rev", syncRev)
                put("resync_required", resync)
                put("board", board.toJsonObject(excludeKeys = setOf("purged_sync_rev")))
                if (resync) {
                    put("lanes", JsonArray(emptyList()))
                    put("cards", JsonArray(emptyList()))
                    put("checklist_items", JsonArray(emptyList()))
                    put("tags", JsonArray(emptyList()))
                    put("deleted_ids", JsonArray(emptyList()))
                } else {
                    val lanes = conn.query(
                        "SELECT $LANE_COLS FROM lanes WHERE board_id = ${'$'}1::uuid AND user_id = ${'$'}2 " +
                            "AND updated_rev > ${'$'}3 AND deleted_at IS NULL ORDER BY position ASC, id ASC",
                        boardId, uid, since,
                    )
                    val cardRows = conn.query(
                        "SELECT $CARD_COLS FROM cards WHERE board_id = ${'$'}1::uuid AND user_id = ${'$'}2 " +
                            "AND updated_rev > ${'$'}3 AND deleted_at IS NULL ORDER BY lane_id ASC, position ASC, id ASC",
                        boardId, uid, since,
                    )
                    val changedCardIds = cardRows.map { it.str("id") }
                    val changedCardSet = changedCardIds.toHashSet()
                    val tagsByCard = HashMap<String, MutableList<String>>(changedCardIds.size)
                    if (changedCardIds.isNotEmpty()) {
                        val tagRows = conn.query(
                            "SELECT ct.card_id::text AS card_id, ct.tag_id::text AS tag_id " +
                                "FROM card_tags ct JOIN tags t ON t.id = ct.tag_id AND t.user_id = ct.user_id " +
                                "WHERE ct.card_id = ANY(${'$'}1::uuid[]) AND ct.user_id = ${'$'}2 AND t.deleted_at IS NULL " +
                                "ORDER BY ct.card_id, ct.tag_id::text",
                            conn.uuidArray(changedCardIds), uid,
                        )
                        for (r in tagRows) {
                            tagsByCard.getOrPut(r.str("card_id")) { ArrayList() }.add(r.str("tag_id"))
                        }
                    }
                    // Single query covers both delta checklists (updated_rev > since) and unchanged checklists on changed cards.
                    val checklistPredicate = if (changedCardIds.isEmpty()) {
                        "ci.updated_rev > ${'$'}3"
                    } else {
                        "(ci.updated_rev > ${'$'}3 OR ci.card_id = ANY(${'$'}4::uuid[]))"
                    }
                    val checklistParams: Array<Any?> = if (changedCardIds.isEmpty()) {
                        arrayOf(boardId, uid, since)
                    } else {
                        arrayOf(boardId, uid, since, conn.uuidArray(changedCardIds))
                    }
                    val checklistRowsAll = conn.query(
                        "SELECT ${checklistCols("ci")}, (ci.updated_rev > ${'$'}3) AS in_delta " +
                            "FROM checklist_items ci JOIN cards c ON c.id = ci.card_id AND c.user_id = ci.user_id " +
                            "WHERE c.board_id = ${'$'}1::uuid AND c.user_id = ${'$'}2 " +
                            "AND ci.user_id = ${'$'}2 AND ci.deleted_at IS NULL AND $checklistPredicate " +
                            "ORDER BY ci.position ASC",
                        *checklistParams,
                    )
                    val checklists = ArrayList<Row>()
                    val checklistsByCard = HashMap<String, MutableList<Row>>(changedCardIds.size)
                    for (raw in checklistRowsAll) {
                        val inDelta = raw.bool("in_delta")
                        val cleanRow = raw.filterKeys { it != "in_delta" }
                        if (inDelta) checklists.add(cleanRow)
                        val cid = cleanRow.str("card_id")
                        if (cid in changedCardSet) {
                            checklistsByCard.getOrPut(cid) { ArrayList() }.add(cleanRow)
                        }
                    }
                    val cardViews = cardRows.map { row ->
                        val cardId = row.str("id")
                        cardView(
                            row,
                            tagsByCard[cardId] ?: emptyList(),
                            checklistsByCard[cardId] ?: emptyList(),
                        )
                    }
                    val tags = conn.query(
                        "SELECT $TAG_COLS FROM tags WHERE board_id = ${'$'}1::uuid AND user_id = ${'$'}2 " +
                            "AND updated_rev > ${'$'}3 AND deleted_at IS NULL ORDER BY name ASC, id ASC",
                        boardId, uid, since,
                    )
                    val deletedIds = conn.query(
                        """
                        SELECT id::text AS id FROM lanes
                        WHERE board_id = ${'$'}1::uuid AND user_id = ${'$'}2 AND updated_rev > ${'$'}3 AND deleted_at IS NOT NULL
                        UNION ALL
                        SELECT id::text FROM cards
                        WHERE board_id = ${'$'}1::uuid AND user_id = ${'$'}2 AND updated_rev > ${'$'}3 AND deleted_at IS NOT NULL
                        UNION ALL
                        SELECT ci.id::text FROM checklist_items ci JOIN cards c ON c.id = ci.card_id AND c.user_id = ci.user_id
                        WHERE c.board_id = ${'$'}1::uuid AND ci.user_id = ${'$'}2 AND ci.updated_rev > ${'$'}3 AND ci.deleted_at IS NOT NULL
                        UNION ALL
                        SELECT r.id::text FROM reminders r JOIN cards c ON c.id = r.card_id AND c.user_id = r.user_id
                        WHERE c.board_id = ${'$'}1::uuid AND r.user_id = ${'$'}2 AND r.updated_rev > ${'$'}3 AND r.deleted_at IS NOT NULL
                        UNION ALL
                        SELECT id::text FROM tags
                        WHERE board_id = ${'$'}1::uuid AND user_id = ${'$'}2 AND updated_rev > ${'$'}3 AND deleted_at IS NOT NULL
                        """.trimIndent(),
                        boardId, uid, since,
                    ).map { it.str("id") }
                    put("lanes", rowsToJsonArray(lanes))
                    put("cards", JsonArray(cardViews))
                    put("checklist_items", rowsToJsonArray(checklists))
                    put("tags", rowsToJsonArray(tags))
                    put("deleted_ids", JsonArray(deletedIds.map(::JsonPrimitive)))
                }
            }
            response.toString()
        }
        call.respondText(payload, JSON_CONTENT_TYPE)
    }

    patch("/boards/{id}") {
        val boardId = call.parameters["id"]!!
        if (!validUuid(boardId)) throw ApiException.badRequest("invalid board id")
        val body = call.receiveJsonObject()
        val uid = call.userId
        val now = UtcTime.nowUtcIso()
        val updated = db.txForUser(uid) { conn ->
            conn.lockActiveBoard(boardId, uid)
            val rows = conn.query(
                "SELECT $BOARD_COLS FROM boards WHERE id = ${'$'}1::uuid AND user_id = ${'$'}2 AND deleted_at IS NULL",
                boardId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            var name = rows[0].str("name")
            var description = rows[0].str("description")
            var accent = rows[0].strOrNull("theme_accent") ?: ""
            val prefix = resolveBoardPrefixPatch(
                body,
                rows[0].str("prefix_mode"),
                rows[0].strOrNull("icon_kind"),
                rows[0].strOrNull("icon_value"),
            )
            if (body.containsKey("name")) {
                if (!body.isTextual("name")) throw ApiException.validation("name must be a string")
                name = validateNonEmpty("board name", body.stringField("name")!!, Validation.MAX_NAME_LEN)
            }
            if (body.containsKey("description")) {
                val element = body["description"]
                if (element is kotlinx.serialization.json.JsonNull) {
                    description = ""
                } else if (body.isTextual("description")) {
                    description = validateBoardDescription(body.stringField("description")!!)
                } else {
                    throw ApiException.validation("description must be a string or null")
                }
            }
            if (body.containsKey("theme_accent")) {
                val element = body["theme_accent"]
                if (element is kotlinx.serialization.json.JsonNull) {
                    accent = ""
                } else if (body.isTextual("theme_accent")) {
                    accent = validateHexColor(body.stringField("theme_accent")!!)
                } else {
                    throw ApiException.validation("theme_accent must be a string or null")
                }
            }
            var backgroundPreset = rows[0].str("background_preset")
            if (body.containsKey("background_preset")) {
                val element = body["background_preset"]
                if (element is kotlinx.serialization.json.JsonNull) {
                    backgroundPreset = BoardBackgroundPreset.Default.id
                } else if (body.isTextual("background_preset")) {
                    val raw = body.stringField("background_preset")!!
                    if (!BoardBackgroundPreset.isValid(raw)) {
                        throw ApiException.validation("invalid background_preset")
                    }
                    backgroundPreset = raw
                } else {
                    throw ApiException.validation("background_preset must be a string or null")
                }
            }
            val rowsUpdated = conn.query(
                "UPDATE boards SET name = ${'$'}1, description = ${'$'}2, theme_accent = NULLIF(${'$'}3, ''), prefix_mode = ${'$'}4, " +
                    "icon_kind = ${'$'}5, icon_value = ${'$'}6, background_preset = ${'$'}7, updated_at = ${'$'}8::timestamptz " +
                    "WHERE id = ${'$'}9::uuid AND user_id = ${'$'}10 AND deleted_at IS NULL RETURNING $BOARD_COLS",
                name, description, accent, prefix.mode, prefix.iconKind, prefix.iconValue, backgroundPreset, now, boardId, uid,
            )
            if (rowsUpdated.isEmpty()) throw ApiException.notFound()
            rowsUpdated[0]
        }
        publishBoardEvent(db, events, uid, boardId, "board", entityId = boardId)
        call.respondJson(updated.toJsonObject())
    }

    delete("/boards/{id}") {
        val boardId = call.parameters["id"]!!
        if (!validUuid(boardId)) throw ApiException.badRequest("invalid board id")
        val uid = call.userId
        db.txForUser(uid) { conn ->
            conn.lockActiveBoard(boardId, uid)
            val now = conn.deleteTimestamp()
            val affected = conn.execute(
                "UPDATE boards SET deleted_at = ${'$'}1::timestamptz, updated_at = ${'$'}1::timestamptz " +
                    "WHERE id = ${'$'}2::uuid AND user_id = ${'$'}3 AND deleted_at IS NULL",
                now, boardId, uid,
            )
            if (affected == 0) throw ApiException.notFound()
            conn.execute(
                "UPDATE lanes SET deleted_at = ${'$'}1::timestamptz, updated_at = ${'$'}1::timestamptz " +
                    "WHERE board_id = ${'$'}2::uuid AND user_id = ${'$'}3 AND deleted_at IS NULL",
                now, boardId, uid,
            )
            conn.execute(
                "UPDATE checklist_items SET deleted_at = ${'$'}1::timestamptz, updated_at = ${'$'}1::timestamptz " +
                    "WHERE user_id = ${'$'}2 AND deleted_at IS NULL AND card_id IN " +
                    "(SELECT id FROM cards WHERE board_id = ${'$'}3::uuid AND user_id = ${'$'}2)",
                now, uid, boardId,
            )
            conn.execute(
                "UPDATE reminders SET deleted_at = ${'$'}1::timestamptz, updated_at = ${'$'}1::timestamptz " +
                    "WHERE user_id = ${'$'}2 AND deleted_at IS NULL AND card_id IN " +
                    "(SELECT id FROM cards WHERE board_id = ${'$'}3::uuid AND user_id = ${'$'}2)",
                now, uid, boardId,
            )
            conn.execute(
                "UPDATE cards SET deleted_at = ${'$'}1::timestamptz, updated_at = ${'$'}1::timestamptz " +
                    "WHERE board_id = ${'$'}2::uuid AND user_id = ${'$'}3 AND deleted_at IS NULL",
                now, boardId, uid,
            )
            conn.execute(
                "UPDATE tags SET deleted_at = ${'$'}1::timestamptz, updated_at = ${'$'}1::timestamptz " +
                    "WHERE board_id = ${'$'}2::uuid AND user_id = ${'$'}3 AND deleted_at IS NULL",
                now, boardId, uid,
            )
        }
        publishBoardEvent(db, events, uid, boardId, "board", op = "delete", entityId = boardId)
        call.respondNoContent()
    }

    post("/boards/{id}/restore") {
        val boardId = call.parameters["id"]!!
        if (!validUuid(boardId)) throw ApiException.badRequest("invalid board id")
        val uid = call.userId
        val now = UtcTime.nowUtcIso()
        val restored = db.txForUser(uid) { conn ->
            conn.lockUserQuota("board_quota", uid)
            conn.lockUserQuota("reminder_quota", uid)
            val cur = conn.query(
                "SELECT deleted_at::text AS del_at FROM boards " +
                    "WHERE id = ${'$'}1::uuid AND user_id = ${'$'}2 AND deleted_at IS NOT NULL FOR UPDATE",
                boardId, uid,
            )
            if (cur.isEmpty()) throw ApiException.notFound()
            val boardDelAt = cur[0].str("del_at")
            val cnt = conn.query(
                "SELECT COUNT(*)::bigint AS cnt FROM boards WHERE user_id = ${'$'}1 AND deleted_at IS NULL",
                uid,
            ).first().long("cnt")
            if (cnt >= Limits.MAX_BOARDS_PER_USER) {
                throw ApiException.quotaExceeded("maximum of 25 active boards reached")
            }
            val restoringReminders = conn.query(
                "SELECT COUNT(*)::bigint AS cnt FROM reminders " +
                    "WHERE user_id = ${'$'}1 AND deleted_at = ${'$'}2::timestamptz " +
                    "AND card_id IN (SELECT id FROM cards WHERE board_id = ${'$'}3::uuid AND user_id = ${'$'}1)",
                uid, boardDelAt, boardId,
            ).first().long("cnt").toInt()
            ensureUserReminderQuota(conn, uid, restoringReminders)
            val rows = conn.query(
                "UPDATE boards SET deleted_at = NULL, updated_at = ${'$'}1::timestamptz " +
                    "WHERE id = ${'$'}2::uuid AND user_id = ${'$'}3 AND deleted_at IS NOT NULL RETURNING $BOARD_COLS",
                now, boardId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            conn.execute(
                "UPDATE lanes SET deleted_at = NULL, updated_at = ${'$'}1::timestamptz " +
                    "WHERE board_id = ${'$'}2::uuid AND user_id = ${'$'}3 AND deleted_at = ${'$'}4::timestamptz",
                now, boardId, uid, boardDelAt,
            )
            conn.execute(
                "UPDATE cards c SET deleted_at = NULL, updated_at = ${'$'}1::timestamptz, " +
                    "completed_at = CASE WHEN COALESCE(c.is_template, FALSE) THEN NULL " +
                    "WHEN COALESCE(l.is_done, FALSE) THEN COALESCE(c.completed_at, ${'$'}1::timestamptz) ELSE NULL END " +
                    "FROM lanes l WHERE l.id = c.lane_id AND l.user_id = c.user_id " +
                    "AND c.board_id = ${'$'}2::uuid AND c.user_id = ${'$'}3 AND c.deleted_at = ${'$'}4::timestamptz",
                now, boardId, uid, boardDelAt,
            )
            conn.execute(
                "UPDATE checklist_items SET deleted_at = NULL, updated_at = ${'$'}1::timestamptz " +
                    "WHERE user_id = ${'$'}2 AND deleted_at = ${'$'}4::timestamptz " +
                    "AND card_id IN (SELECT id FROM cards WHERE board_id = ${'$'}3::uuid AND user_id = ${'$'}2)",
                now, uid, boardId, boardDelAt,
            )
            conn.execute(
                "UPDATE tags SET deleted_at = NULL, updated_at = ${'$'}1::timestamptz " +
                    "WHERE board_id = ${'$'}2::uuid AND user_id = ${'$'}3 AND deleted_at = ${'$'}4::timestamptz",
                now, boardId, uid, boardDelAt,
            )
            conn.execute(
                "UPDATE reminders SET deleted_at = NULL, updated_at = ${'$'}1::timestamptz " +
                    "WHERE user_id = ${'$'}2 AND deleted_at = ${'$'}4::timestamptz " +
                    "AND card_id IN (SELECT id FROM cards WHERE board_id = ${'$'}3::uuid AND user_id = ${'$'}2)",
                now, uid, boardId, boardDelAt,
            )
            conn.query(
                "SELECT $BOARD_COLS FROM boards WHERE id = ${'$'}1::uuid AND user_id = ${'$'}2",
                boardId, uid,
            ).first()
        }
        publishBoardEvent(db, events, uid, boardId, "board", op = "resync", entityId = boardId)
        call.respondJson(restored.toJsonObject())
    }
}
