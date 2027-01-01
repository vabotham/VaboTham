package com.vabotham.server.routes

import com.vabotham.core.ExportSchema
import com.vabotham.core.Limits
import com.vabotham.core.UtcTime
import com.vabotham.core.UuidV7
import com.vabotham.server.auth.email
import com.vabotham.server.auth.userId
import com.vabotham.server.http.ApiException
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.http.HttpRequestLifecycle
import io.ktor.server.response.header
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.sql.Connection

internal const val EXPORT_MAX_REQUESTS_PER_HOUR = 3

internal data class ExportSizeStats(
    val boards: Long,
    val lists: Long,
    val tags: Long,
    val tasks: Long,
    val checklistItems: Long,
    val reminders: Long,
    val tagLinks: Long,
    val focusSessions: Long,
    val escapedTextBytes: Long,
)

internal fun estimateExportBytes(stats: ExportSizeStats): Long {
    val structural = 8_192L +
        stats.boards * 320L +
        stats.lists * 320L +
        stats.tags * 160L +
        stats.tasks * 352L +
        stats.checklistItems * 176L +
        stats.reminders * 352L +
        stats.tagLinks * 40L +
        stats.focusSessions * 336L
    return structural + stats.escapedTextBytes
}

private class ExportSizeExceededException : CancellationException("export size limit exceeded")

private class ExportWriter(
    private val channel: ByteWriteChannel,
    private val maxBytes: Long,
) {
    private var written = 0L

    suspend fun raw(text: String) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (written + bytes.size > maxBytes) throw ExportSizeExceededException()
        written += bytes.size
        channel.writeStringUtf8(text)
    }

    suspend fun quoted(value: String?) {
        raw(if (value == null) "null" else quoteJson(value))
    }

    suspend fun element(value: JsonElement) {
        raw(value.toString())
    }
}

internal fun quoteJson(value: String): String = buildString(value.length + 2) {
    append('"')
    for (ch in value) {
        when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> {
                if (ch < ' ') {
                    val code = ch.code
                    append("\\u")
                    append(HEX[(code shr 12) and 0xF])
                    append(HEX[(code shr 8) and 0xF])
                    append(HEX[(code shr 4) and 0xF])
                    append(HEX[code and 0xF])
                } else {
                    append(ch)
                }
            }
        }
    }
    append('"')
}

private const val HEX = "0123456789abcdef"

private val BOARD_EXPORT_SQL = """
    SELECT b.id::text AS id, b.name, COALESCE(b.description, '') AS description, b.template, b.theme_accent,
           COALESCE(b.prefix_mode, 'color') AS prefix_mode, b.icon_kind, b.icon_value,
           COALESCE(b.background_preset, 'default') AS background_preset,
           ${utc("b.created_at", "created_at")},
           ${utc("b.updated_at", "updated_at")}
    FROM boards b
    WHERE b.user_id = ${'$'}1 AND b.deleted_at IS NULL
    ORDER BY b.id ASC
""".trimIndent()

private val LANE_EXPORT_SQL = """
    SELECT l.id::text AS id, l.name, l.position, l.accent_color, l.wip_limit,
           l.is_collapsed, COALESCE(l.is_done, FALSE) AS is_done,
           COALESCE(l.prefix_mode, 'color') AS prefix_mode, l.icon_kind, l.icon_value,
           ${utc("l.created_at", "created_at")},
           ${utc("l.updated_at", "updated_at")}
    FROM lanes l
    WHERE l.board_id = ${'$'}1::uuid AND l.user_id = ${'$'}2 AND l.deleted_at IS NULL
    ORDER BY l.position ASC, l.id ASC
""".trimIndent()

private val TAG_EXPORT_SQL = """
    SELECT t.id::text AS id, t.name, t.color,
           ${utc("t.created_at", "created_at")},
           ${utc("t.updated_at", "updated_at")}
    FROM tags t
    WHERE t.board_id = ${'$'}1::uuid AND t.user_id = ${'$'}2 AND t.deleted_at IS NULL
    ORDER BY t.name ASC, t.id ASC
""".trimIndent()

private val CARD_EXPORT_SQL = """
    SELECT c.id::text AS id, c.lane_id::text AS lane_id, c.title,
           COALESCE(c.description_md, '') AS description_md, c.position,
           ${utc("c.due_at", "due_at")},
           c.is_archived, COALESCE(c.is_template, FALSE) AS is_template,
           ${utc("c.completed_at", "completed_at")},
           ${utc("c.created_at", "created_at")},
           ${utc("c.updated_at", "updated_at")}
    FROM cards c
    JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL
    WHERE c.user_id = ${'$'}1 AND c.board_id = ${'$'}2::uuid AND c.deleted_at IS NULL
    ORDER BY c.lane_id ASC, c.position ASC, c.id ASC
""".trimIndent()

private val CHECKLIST_EXPORT_SQL = """
    SELECT ci.id::text AS id, ci.card_id::text AS card_id, ci.text, ci.is_done, ci.position,
           ${utc("ci.created_at", "created_at")},
           ${utc("ci.updated_at", "updated_at")}
    FROM checklist_items ci
    JOIN cards c ON c.id = ci.card_id AND c.user_id = ci.user_id AND c.deleted_at IS NULL
    JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL
    JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL
    WHERE ci.user_id = ${'$'}1 AND c.board_id = ${'$'}2::uuid AND ci.deleted_at IS NULL
    ORDER BY ci.card_id ASC, ci.position ASC, ci.id ASC
""".trimIndent()

private val CARD_TAG_EXPORT_SQL = """
    SELECT ct.card_id::text AS card_id, ct.tag_id::text AS tag_id
    FROM card_tags ct
    JOIN cards c ON c.id = ct.card_id AND c.user_id = ct.user_id AND c.deleted_at IS NULL
    JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL
    JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL
    JOIN tags t ON t.id = ct.tag_id AND t.user_id = ct.user_id AND t.deleted_at IS NULL
    WHERE ct.user_id = ${'$'}1 AND c.board_id = ${'$'}2::uuid
    ORDER BY ct.card_id ASC, ct.tag_id::text ASC
""".trimIndent()

private val REMINDER_EXPORT_SQL = """
    SELECT r.id::text AS id, r.card_id::text AS card_id, r.kind,
           ${utc("r.trigger_at", "trigger_at")},
           COALESCE(r.repeat_rule, 'none') AS repeat_rule,
           COALESCE(r.tz_offset_minutes, 0) AS tz_offset_minutes,
           r.repeat_anchor_day,
           ${utc("r.snoozed_until", "snoozed_until")},
           ${utc("r.fired_at", "fired_at")},
           ${utc("r.dismissed_at", "dismissed_at")},
           ${utc("r.created_at", "created_at")},
           ${utc("r.updated_at", "updated_at")}
    FROM reminders r
    JOIN cards c ON c.id = r.card_id AND c.user_id = r.user_id AND c.deleted_at IS NULL
    JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL
    JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL
    WHERE r.user_id = ${'$'}1 AND c.board_id = ${'$'}2::uuid AND r.deleted_at IS NULL
    ORDER BY r.card_id ASC, r.trigger_at ASC, r.id ASC
""".trimIndent()

private val FOCUS_EXPORT_SQL = """
    SELECT fs.id::text AS id, fs.board_id::text AS board_id, fs.card_id::text AS task_id,
           COALESCE(c.title, fs.card_title_snapshot, 'Deleted task') AS task_title,
           ${utc("fs.started_at", "started_at")},
           ${utc("fs.ended_at", "ended_at")},
           fs.planned_seconds, fs.focused_seconds, fs.status,
           ${utc("fs.created_at", "created_at")}
    FROM focus_sessions fs
    JOIN boards b ON b.id = fs.board_id AND b.user_id = fs.user_id AND b.deleted_at IS NULL
    LEFT JOIN cards c ON c.id = fs.card_id AND c.user_id = fs.user_id
    WHERE fs.user_id = ${'$'}1 AND fs.deleted_at IS NULL
    ORDER BY fs.started_at ASC, fs.id ASC
""".trimIndent()

private val EXPORT_SIZE_SQL = """
    SELECT
      (SELECT COUNT(*)::bigint FROM boards b WHERE b.user_id = ${'$'}1 AND b.deleted_at IS NULL) AS boards,
      (SELECT COUNT(*)::bigint FROM lanes l JOIN boards b ON b.id = l.board_id AND b.user_id = l.user_id AND b.deleted_at IS NULL WHERE l.user_id = ${'$'}1 AND l.deleted_at IS NULL) AS lists,
      (SELECT COUNT(*)::bigint FROM tags t JOIN boards b ON b.id = t.board_id AND b.user_id = t.user_id AND b.deleted_at IS NULL WHERE t.user_id = ${'$'}1 AND t.deleted_at IS NULL) AS tags,
      (SELECT COUNT(*)::bigint FROM cards c JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL WHERE c.user_id = ${'$'}1 AND c.deleted_at IS NULL) AS tasks,
      (SELECT COUNT(*)::bigint FROM checklist_items ci JOIN cards c ON c.id = ci.card_id AND c.user_id = ci.user_id AND c.deleted_at IS NULL JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL WHERE ci.user_id = ${'$'}1 AND ci.deleted_at IS NULL) AS checklist_items,
      (SELECT COUNT(*)::bigint FROM reminders r JOIN cards c ON c.id = r.card_id AND c.user_id = r.user_id AND c.deleted_at IS NULL JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL WHERE r.user_id = ${'$'}1 AND r.deleted_at IS NULL) AS reminders,
      (SELECT COUNT(*)::bigint FROM card_tags ct JOIN cards c ON c.id = ct.card_id AND c.user_id = ct.user_id AND c.deleted_at IS NULL JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL JOIN tags t ON t.id = ct.tag_id AND t.user_id = ct.user_id AND t.deleted_at IS NULL WHERE ct.user_id = ${'$'}1) AS tag_links,
      (SELECT COUNT(*)::bigint FROM focus_sessions fs JOIN boards b ON b.id = fs.board_id AND b.user_id = fs.user_id AND b.deleted_at IS NULL WHERE fs.user_id = ${'$'}1 AND fs.deleted_at IS NULL) AS focus_sessions,
      (
        (SELECT COALESCE(SUM(
            octet_length(to_json(b.name)::text)
            + octet_length(to_json(COALESCE(b.description, ''))::text)
            + octet_length(to_json(b.template)::text)
            + COALESCE(octet_length(to_json(b.theme_accent)::text), 0)
            + octet_length(to_json(COALESCE(b.prefix_mode, 'color'))::text)
            + COALESCE(octet_length(to_json(b.icon_kind)::text), 0)
            + COALESCE(octet_length(to_json(b.icon_value)::text), 0)
            + octet_length(to_json(COALESCE(b.background_preset, 'default'))::text)
        ), 0)::bigint FROM boards b WHERE b.user_id = ${'$'}1 AND b.deleted_at IS NULL)
        + (SELECT COALESCE(SUM(
            octet_length(to_json(l.name)::text)
            + octet_length(to_json(l.position)::text)
            + COALESCE(octet_length(to_json(l.accent_color)::text), 0)
            + octet_length(to_json(COALESCE(l.prefix_mode, 'color'))::text)
            + COALESCE(octet_length(to_json(l.icon_kind)::text), 0)
            + COALESCE(octet_length(to_json(l.icon_value)::text), 0)
        ), 0)::bigint
          FROM lanes l JOIN boards b ON b.id = l.board_id AND b.user_id = l.user_id AND b.deleted_at IS NULL
          WHERE l.user_id = ${'$'}1 AND l.deleted_at IS NULL)
        + (SELECT COALESCE(SUM(
            octet_length(to_json(t.name)::text) + octet_length(to_json(t.color)::text)
        ), 0)::bigint
          FROM tags t JOIN boards b ON b.id = t.board_id AND b.user_id = t.user_id AND b.deleted_at IS NULL
          WHERE t.user_id = ${'$'}1 AND t.deleted_at IS NULL)
        + (SELECT COALESCE(SUM(
            octet_length(to_json(c.title)::text)
            + octet_length(to_json(COALESCE(c.description_md, ''))::text)
            + octet_length(to_json(c.position)::text)
        ), 0)::bigint
          FROM cards c JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL
          JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL
          WHERE c.user_id = ${'$'}1 AND c.deleted_at IS NULL)
        + (SELECT COALESCE(SUM(
            octet_length(to_json(ci.text)::text) + octet_length(to_json(ci.position)::text)
        ), 0)::bigint
          FROM checklist_items ci JOIN cards c ON c.id = ci.card_id AND c.user_id = ci.user_id AND c.deleted_at IS NULL
          JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL
          JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL
          WHERE ci.user_id = ${'$'}1 AND ci.deleted_at IS NULL)
        + (SELECT COALESCE(SUM(
            octet_length(to_json(r.kind)::text) + octet_length(to_json(COALESCE(r.repeat_rule, 'none'))::text)
        ), 0)::bigint
          FROM reminders r JOIN cards c ON c.id = r.card_id AND c.user_id = r.user_id AND c.deleted_at IS NULL
          JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL
          JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL
          WHERE r.user_id = ${'$'}1 AND r.deleted_at IS NULL)
        + (SELECT COALESCE(SUM(
            octet_length(to_json(fs.status)::text)
            + octet_length(to_json(COALESCE(c.title, fs.card_title_snapshot, 'Deleted task'))::text)
        ), 0)::bigint
          FROM focus_sessions fs
          JOIN boards b ON b.id = fs.board_id AND b.user_id = fs.user_id AND b.deleted_at IS NULL
          LEFT JOIN cards c ON c.id = fs.card_id AND c.user_id = fs.user_id
          WHERE fs.user_id = ${'$'}1 AND fs.deleted_at IS NULL)
      ) AS text_bytes
""".trimIndent()

private data class ListExportChunk(val header: JsonObject, val tasks: List<JsonObject>)

private data class BoardExportChunk(val header: JsonObject, val tags: List<JsonObject>, val lists: List<ListExportChunk>)

private val CHILD_EXPORT_EXCLUDE_KEYS = setOf("card_id")

private fun taskJson(
    card: Row,
    tagIds: List<String>,
    checklist: List<Row>,
    reminders: List<Row>,
): JsonObject = buildJsonObject {
    put("id", card.str("id"))
    put("title", card.str("title"))
    put("description_md", card.str("description_md"))
    put("position", card.str("position"))
    putNullable("due_at", card.strOrNull("due_at"))
    put("is_archived", card.bool("is_archived"))
    put("is_template", card.bool("is_template"))
    putNullable("completed_at", card.strOrNull("completed_at"))
    put("created_at", card.str("created_at"))
    put("updated_at", card.str("updated_at"))
    put("tag_ids", JsonArray(tagIds.map(::JsonPrimitive)))
    put("checklist_items", JsonArray(checklist.map { it.toJsonObject(CHILD_EXPORT_EXCLUDE_KEYS) }))
    put("reminders", JsonArray(reminders.map { it.toJsonObject(CHILD_EXPORT_EXCLUDE_KEYS) }))
}

private fun loadExportSizeStats(conn: Connection, uid: String): ExportSizeStats {
    val row = conn.query(EXPORT_SIZE_SQL, uid).first()
    return ExportSizeStats(
        boards = row.long("boards"),
        lists = row.long("lists"),
        tags = row.long("tags"),
        tasks = row.long("tasks"),
        checklistItems = row.long("checklist_items"),
        reminders = row.long("reminders"),
        tagLinks = row.long("tag_links"),
        focusSessions = row.long("focus_sessions"),
        escapedTextBytes = row.long("text_bytes"),
    )
}

private fun enforceExportCooldown(conn: Connection, uid: String, now: String) {
    val row = conn.query(
        """
        SELECT COUNT(*)::bigint AS cnt,
               COALESCE(CEIL(EXTRACT(EPOCH FROM (MIN(requested_at) + INTERVAL '1 hour' - ${'$'}2::timestamptz))), 1)::bigint AS retry_after
        FROM export_requests
        WHERE user_id = ${'$'}1 AND requested_at > ${'$'}2::timestamptz - INTERVAL '1 hour'
        """.trimIndent(),
        uid, now,
    ).first()
    if (row.long("cnt") >= EXPORT_MAX_REQUESTS_PER_HOUR) {
        throw ApiException(
            HttpStatusCode.TooManyRequests,
            "export_rate_limited",
            "export limit reached, please try again later",
            maxOf(1L, row.long("retry_after")),
        )
    }
}

private fun loadBoardChunk(conn: Connection, uid: String, boardRow: Row): BoardExportChunk {
    val boardId = boardRow.str("id")
    val lanes = conn.query(LANE_EXPORT_SQL, boardId, uid)
    val tags = conn.query(TAG_EXPORT_SQL, boardId, uid)
    val cards = conn.query(CARD_EXPORT_SQL, uid, boardId)
    val checklist = conn.query(CHECKLIST_EXPORT_SQL, uid, boardId)
    val tagLinks = conn.query(CARD_TAG_EXPORT_SQL, uid, boardId)
    val reminders = conn.query(REMINDER_EXPORT_SQL, uid, boardId)
    val tagIdsByCard = LinkedHashMap<String, MutableList<String>>()
    for (row in tagLinks) {
        tagIdsByCard.getOrPut(row.str("card_id")) { mutableListOf() }.add(row.str("tag_id"))
    }
    val checklistByCard = checklist.groupBy { it.str("card_id") }
    val remindersByCard = reminders.groupBy { it.str("card_id") }
    val cardsByLane = cards.groupBy { it.str("lane_id") }
    val lists = lanes.map { lane ->
        val laneId = lane.str("id")
        val tasks = (cardsByLane[laneId] ?: emptyList()).map { card ->
            val cardId = card.str("id")
            taskJson(
                card = card,
                tagIds = tagIdsByCard[cardId].orEmpty(),
                checklist = checklistByCard[cardId].orEmpty(),
                reminders = remindersByCard[cardId].orEmpty(),
            )
        }
        ListExportChunk(lane.toJsonObject(), tasks)
    }
    return BoardExportChunk(boardRow.toJsonObject(), tags.map { it.toJsonObject() }, lists)
}

private suspend fun writeBoardChunk(writer: ExportWriter, chunk: BoardExportChunk) {
    val boardHeaderJson = chunk.header.toString()
    writer.raw(boardHeaderJson.dropLast(1))
    writer.raw(",\"tags\":[")
    chunk.tags.forEachIndexed { index, tag ->
        if (index > 0) writer.raw(",")
        writer.element(tag)
    }
    writer.raw("],\"lists\":[")
    chunk.lists.forEachIndexed { index, list ->
        if (index > 0) writer.raw(",")
        writer.raw(list.header.toString().dropLast(1))
        writer.raw(",\"tasks\":[")
        list.tasks.forEachIndexed { taskIndex, task ->
            if (taskIndex > 0) writer.raw(",")
            writer.element(task)
        }
        writer.raw("]}")
    }
    writer.raw("]}")
}

private suspend fun writeExport(
    writer: ExportWriter,
    db: Db,
    uid: String,
    email: String?,
    exportedAt: String,
) {
    val boards = db.read { conn -> conn.query(BOARD_EXPORT_SQL, uid) }
    writer.raw("{\"format\":")
    writer.quoted(ExportSchema.FORMAT)
    writer.raw(",\"schema_version\":${ExportSchema.VERSION}")
    writer.raw(",\"exported_at\":")
    writer.quoted(exportedAt)
    writer.raw(",\"account\":")
    writer.element(buildJsonObject { putNullable("email", email) })
    writer.raw(",\"boards\":[")
    boards.forEachIndexed { index, boardRow ->
        if (index > 0) writer.raw(",")
        val chunk = db.read { conn -> loadBoardChunk(conn, uid, boardRow) }
        writeBoardChunk(writer, chunk)
    }
    writer.raw("],\"focus_sessions\":[")
    val focusSessions = db.read { conn -> conn.query(FOCUS_EXPORT_SQL, uid) }
    focusSessions.forEachIndexed { index, row ->
        if (index > 0) writer.raw(",")
        writer.element(row.toJsonObject())
    }
    writer.raw("]}")
}

private suspend fun releaseExportRequest(db: Db, requestId: String, userId: String) {
    withContext(NonCancellable) {
        try {
            db.txForUser(userId) { conn ->
                conn.execute("DELETE FROM export_requests WHERE id = ${'$'}1::uuid AND user_id = ${'$'}2", requestId, userId)
            }
        } catch (_: Throwable) {
        }
    }
}

fun Route.exportRoutes(db: Db, afterPreflight: (suspend () -> Unit)? = null) {
    route("/me/export") {
        install(HttpRequestLifecycle) { cancelCallOnClose = true }
        get {
            val uid = call.userId
            val email = call.email
            val exportedAt = UtcTime.nowUtcIso()
            val fileName = ExportSchema.fileName(UtcTime.parseUtcIsoEpochSecs(exportedAt))

            val requestId = UuidV7.generate()
            var reservationInserted = false
            var succeeded = false
            var settled = false
            try {
                db.txForUser(uid) { conn ->
                    conn.lockUserQuota("export_requests", uid)
                    enforceExportCooldown(conn, uid, exportedAt)
                    val stats = loadExportSizeStats(conn, uid)
                    if (estimateExportBytes(stats) > Limits.MAX_EXPORT_BYTES) {
                        throw ApiException(
                            HttpStatusCode.PayloadTooLarge,
                            "export_too_large",
                            "export exceeds the maximum size for in-app download",
                        )
                    }
                    conn.execute(
                        "DELETE FROM export_requests WHERE requested_at < ${'$'}1::timestamptz - INTERVAL '24 hours'",
                        exportedAt,
                    )
                    conn.execute(
                        "INSERT INTO export_requests (id, user_id, requested_at) VALUES (${'$'}1::uuid, ${'$'}2, ${'$'}3::timestamptz)",
                        requestId, uid, exportedAt,
                    )
                    reservationInserted = true
                }

                afterPreflight?.invoke()
                call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"$fileName\"")
                call.respondBytesWriter(contentType = ContentType.Application.Json) {
                    val writer = ExportWriter(this, Limits.MAX_EXPORT_BYTES.toLong())
                    try {
                        writeExport(writer, db, uid, email, exportedAt)
                    } catch (_: ExportSizeExceededException) {
                        releaseExportRequest(db, requestId, uid)
                        settled = true
                        throw CancellationException("export exceeded maximum size")
                    } catch (e: Throwable) {
                        releaseExportRequest(db, requestId, uid)
                        settled = true
                        throw e
                    }
                }
                succeeded = true
            } finally {
                if (!succeeded && reservationInserted && !settled) {
                    releaseExportRequest(db, requestId, uid)
                }
            }
        }
    }
}
