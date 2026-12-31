package com.vabotham.server.routes

import com.vabotham.core.Limits
import com.vabotham.core.UtcTime
import com.vabotham.server.auth.userId
import com.vabotham.server.http.ApiException
import io.ktor.server.application.call
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneOffset

private val AGENDA_CARD_EXTRA_KEYS = setOf(
    "board_name", "board_theme_accent", "board_prefix_mode", "board_icon_kind",
    "board_icon_value", "lane_name", "lane_is_done", "done_lane_id",
)

private val AGENDA_REMINDER_EXTRA_KEYS = setOf(
    "board_name", "board_theme_accent", "board_prefix_mode", "board_icon_kind",
    "board_icon_value", "lane_name", "card_due_at",
)

fun Route.agendaRoutes(db: Db) {
    get("/agenda") {
        val uid = call.userId
        val tzRaw = call.request.queryParameters["tz_offset_minutes"]
        val tzOffset = if (tzRaw.isNullOrBlank()) 0 else {
            tzRaw.toIntOrNull()?.takeIf { it in -840..840 }
                ?: throw ApiException.badRequest("invalid tz_offset_minutes")
        }
        val nowSecs = UtcTime.nowEpochSeconds()
        val offset = ZoneOffset.ofTotalSeconds(tzOffset * 60)
        val nowLocalDate = Instant.ofEpochSecond(nowSecs).atOffset(offset).toLocalDate()
        val fromRaw = call.request.queryParameters["from"]
        val toRaw = call.request.queryParameters["to"]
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
                fromEpoch = parseIsoOffsetToUtcEpochSecs(fromRaw!!)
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

        val payload = db.read { conn ->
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
        call.respondText(payload, com.vabotham.server.http.JSON_CONTENT_TYPE)
    }
}
