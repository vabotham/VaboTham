package com.vabotham.server.service

import com.vabotham.core.FocusValidation
import com.vabotham.core.Limits
import com.vabotham.core.UtcTime
import com.vabotham.server.events.EventPublisher
import com.vabotham.server.http.ApiException
import com.vabotham.server.routes.Db
import com.vabotham.server.routes.Row
import com.vabotham.server.routes.bool
import com.vabotham.server.routes.clampLimit
import com.vabotham.server.routes.deleteTimestamp
import com.vabotham.server.routes.ensureBoardExists
import com.vabotham.server.routes.ensureIdempotentReplay
import com.vabotham.server.routes.execute
import com.vabotham.server.routes.hasNonNull
import com.vabotham.server.routes.intField
import com.vabotham.server.routes.intOrNull
import com.vabotham.server.routes.isTextual
import com.vabotham.server.routes.lockActiveCard
import com.vabotham.server.routes.lockUserQuota
import com.vabotham.server.routes.long
import com.vabotham.server.routes.mapKntResult
import com.vabotham.server.routes.pageResponse
import com.vabotham.server.routes.parseIsoOffsetToUtcEpochSecs
import com.vabotham.server.routes.publishBoardEvent
import com.vabotham.server.routes.putNullable
import com.vabotham.server.routes.putNullableInt
import com.vabotham.server.routes.query
import com.vabotham.server.routes.resolveCreateId
import com.vabotham.server.routes.str
import com.vabotham.server.routes.strOrNull
import com.vabotham.server.routes.stringField
import com.vabotham.server.routes.toJsonObject
import com.vabotham.server.routes.utc
import com.vabotham.server.routes.utcIso
import com.vabotham.server.routes.validUuid
import io.ktor.http.HttpStatusCode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val DELETED_TASK_TITLE = "Deleted task"

/**
 * Soft-deleted cards remain joined so historical focus records keep their stored title;
 * the fallback only applies to physically missing rows.
 */
private fun cardTitleSql(alias: String): String =
    "COALESCE($alias.title, fs.card_title_snapshot, '$DELETED_TASK_TITLE')"

private val FOCUS_JOIN_COLS =
    "fs.id::text AS id, fs.user_id, fs.board_id::text AS board_id, " +
        "b.name AS board_name, b.theme_accent AS board_theme_accent, " +
        "b.prefix_mode AS board_prefix_mode, b.icon_kind AS board_icon_kind, b.icon_value AS board_icon_value, " +
        "COALESCE(fs.card_id::text, '') AS card_id, " + cardTitleSql("c") + " AS card_title, " +
        utc("fs.started_at", "started_at") + ", " +
        utc("fs.ended_at", "ended_at") + ", " +
        "fs.planned_seconds, fs.focused_seconds, fs.status, " +
        utc("fs.created_at", "created_at") + ", " +
        utc("fs.deleted_at", "deleted_at")

private data class CardFocusTotal(
    val cardId: String,
    val title: String,
    val boardId: String,
    val boardName: String?,
    val boardThemeAccent: String?,
    val archived: Boolean,
    val seconds: Long,
    val sessions: Long = 0L,
)

private data class BoardFocusTotal(
    val name: String,
    val themeAccent: String?,
    var seconds: Long = 0L,
    var sessions: Long = 0L,
)

class FocusService(
    private val db: Db,
    private val events: EventPublisher,
) {
    suspend fun logFocusSession(
        uid: String,
        cardId: String,
        body: JsonObject,
        idempotencyKey: String? = null,
    ): ServiceResponse {
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        if (!body.isTextual("started_at")) throw ApiException.badRequest("missing started_at")
        if (!body.isTextual("ended_at")) throw ApiException.badRequest("missing ended_at")
        val planned = body.intField("planned_seconds")
            ?: throw ApiException.validation("planned_seconds must be an integer")
        val focused = body.intField("focused_seconds")
            ?: throw ApiException.validation("focused_seconds must be an integer")
        var status = "completed"
        if (body.hasNonNull("status")) {
            if (!body.isTextual("status")) throw ApiException.validation("status must be a string")
            status = body.stringField("status")!!
        }
        val startEpoch = parseIsoOffsetToUtcEpochSecs(body.stringField("started_at")!!)
        val endEpoch = parseIsoOffsetToUtcEpochSecs(body.stringField("ended_at")!!)
        val startedUtc = UtcTime.formatUtcIsoEpoch(startEpoch)
        val endedUtc = UtcTime.formatUtcIsoEpoch(endEpoch)
        val validStatus = mapKntResult {
            FocusValidation.validateSession(planned, focused, status, startedUtc, endedUtc)
            FocusValidation.validateStatus(status)
        }
        val sessionId = resolveCreateId(body, idempotencyKey)

        var publishBoardId: String? = null
        val result = db.txForUser(uid) { conn ->
            conn.lockUserQuota("focus_quota", uid)
            val boardId = conn.lockActiveCard(cardId, uid)
            val existing = conn.query(
                "SELECT $FOCUS_JOIN_COLS FROM focus_sessions fs " +
                    "LEFT JOIN cards c ON c.id = fs.card_id AND c.user_id = fs.user_id " +
                    "LEFT JOIN boards b ON b.id = fs.board_id AND b.user_id = fs.user_id " +
                    "WHERE fs.id = ${'$'}1::uuid",
                sessionId,
            ).firstOrNull()
            if (existing != null) {
                return@txForUser HttpStatusCode.OK to (boardId to ensureIdempotentReplay(existing, uid))
            }
            val cardCnt = conn.query(
                "SELECT COUNT(*)::bigint AS cnt FROM focus_sessions WHERE card_id = ${'$'}1::uuid AND user_id = ${'$'}2 AND deleted_at IS NULL",
                cardId, uid,
            ).first().long("cnt")
            if (cardCnt >= Limits.MAX_FOCUS_SESSIONS_PER_CARD) {
                throw ApiException.quotaExceeded("maximum of ${Limits.MAX_FOCUS_SESSIONS_PER_CARD} focus sessions per card reached")
            }
            val userCnt = conn.query(
                "SELECT COUNT(*)::bigint AS cnt FROM focus_sessions WHERE user_id = ${'$'}1 AND deleted_at IS NULL",
                uid,
            ).first().long("cnt")
            if (userCnt >= Limits.MAX_FOCUS_SESSIONS_PER_USER) {
                throw ApiException.quotaExceeded("maximum of ${Limits.MAX_FOCUS_SESSIONS_PER_USER} focus sessions per user reached")
            }
            val now = UtcTime.nowUtcIso()
            val inserted = conn.execute(
                "INSERT INTO focus_sessions (id, user_id, board_id, card_id, card_title_snapshot, started_at, ended_at, " +
                    "planned_seconds, focused_seconds, status, created_at) " +
                    "VALUES (${'$'}1::uuid, ${'$'}2, ${'$'}3::uuid, ${'$'}4::uuid, " +
                    "(SELECT c.title FROM cards c WHERE c.id = ${'$'}4::uuid AND c.user_id = ${'$'}2), " +
                    "${'$'}5::timestamptz, ${'$'}6::timestamptz, " +
                    "${'$'}7, ${'$'}8, ${'$'}9, ${'$'}10::timestamptz) " +
                    "ON CONFLICT (id) DO NOTHING",
                sessionId, uid, boardId, cardId, startedUtc, endedUtc, planned, focused, validStatus, now,
            )
            val fetched = conn.query(
                "SELECT $FOCUS_JOIN_COLS FROM focus_sessions fs " +
                    "LEFT JOIN cards c ON c.id = fs.card_id AND c.user_id = fs.user_id " +
                    "LEFT JOIN boards b ON b.id = fs.board_id AND b.user_id = fs.user_id " +
                    "WHERE fs.id = ${'$'}1::uuid AND fs.user_id = ${'$'}2",
                sessionId, uid,
            )
            if (inserted == 0) {
                return@txForUser HttpStatusCode.OK to (boardId to ensureIdempotentReplay(fetched.firstOrNull(), uid))
            }
            if (fetched.isEmpty()) throw ApiException.notFound()
            publishBoardId = boardId
            HttpStatusCode.Created to (boardId to fetched[0])
        }
        publishBoardId?.let { boardId ->
            publishBoardEvent(db, events, uid, boardId, "focus", entityId = sessionId)
        }
        return ServiceResponse(result.first, result.second.second.toJsonObject())
    }

    suspend fun listFocusCards(uid: String, boardIdRaw: String?, limitRaw: String?, cursorRaw: String?): JsonObject {
        val boardFilter = boardIdRaw?.trim()?.takeIf { it.isNotEmpty() }
        if (boardFilter != null && !validUuid(boardFilter)) throw ApiException.badRequest("invalid board_id")
        val limit = limitRaw?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            raw.toIntOrNull()?.coerceIn(1, Limits.MAX_LIST_LIMIT)
                ?: throw ApiException.badRequest("invalid limit")
        } ?: Limits.MAX_LIST_LIMIT
        val offset = cursorRaw?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
            raw.toIntOrNull()?.takeIf { it >= 0 }
                ?: throw ApiException.badRequest("invalid cursor")
        } ?: 0
        val fetchLimit = limit + 1
        val rows = db.read { conn ->
            if (boardFilter != null) ensureBoardExists(conn, boardFilter, uid)
            conn.query(
                """
                SELECT c.id::text AS id, c.board_id::text AS board_id, b.name AS board_name,
                       b.theme_accent AS board_theme_accent, b.prefix_mode AS board_prefix_mode,
                       b.icon_kind AS board_icon_kind, b.icon_value AS board_icon_value,
                       c.lane_id::text AS lane_id, l.name AS lane_name, l.is_done AS lane_is_done,
                       c.title, c.position,
                       ${utcIso("c.due_at")} AS due_at,
                       COALESCE(cl.done_count, 0)::int AS checklist_done,
                       COALESCE(cl.total_count, 0)::int AS checklist_total,
                       COALESCE(fs.total_seconds, 0)::int AS past_focused_seconds,
                       ${utcIso("fs.last_started")} AS last_focused_at
                FROM cards c
                JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL
                JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL
                LEFT JOIN (
                    SELECT cl.card_id,
                           COUNT(*) FILTER (WHERE cl.is_done = TRUE) AS done_count,
                           COUNT(*) AS total_count
                    FROM checklist_items cl
                    JOIN cards sc ON sc.id = cl.card_id AND sc.user_id = cl.user_id
                        AND (${'$'}2::uuid IS NULL OR sc.board_id = ${'$'}2::uuid) AND sc.deleted_at IS NULL
                    WHERE cl.user_id = ${'$'}1 AND cl.deleted_at IS NULL
                    GROUP BY cl.card_id
                ) cl ON cl.card_id = c.id
                LEFT JOIN (
                    SELECT card_id,
                           SUM(focused_seconds) AS total_seconds,
                           MAX(started_at) AS last_started
                    FROM focus_sessions
                    WHERE user_id = ${'$'}1 AND (${'$'}2::uuid IS NULL OR board_id = ${'$'}2::uuid) AND deleted_at IS NULL
                    GROUP BY card_id
                ) fs ON fs.card_id = c.id
                WHERE c.user_id = ${'$'}1
                  AND (${'$'}2::uuid IS NULL OR c.board_id = ${'$'}2::uuid)
                  AND c.deleted_at IS NULL AND c.is_archived = FALSE AND c.is_template = FALSE
                ORDER BY l.is_done ASC, (c.due_at IS NULL) ASC, c.due_at ASC, b.name ASC, c.position ASC, c.id ASC
                LIMIT ${'$'}3 OFFSET ${'$'}4
                """.trimIndent(),
                uid, boardFilter, fetchLimit, offset,
            )
        }
        val hasMore = rows.size > limit
        val taken = rows.take(limit)
        val items = taken.map { it.toJsonObject() }
        val nextCursor = if (hasMore) (offset + taken.size).toString() else null
        return pageResponse(items, nextCursor, hasMore)
    }

    suspend fun getFocusStats(
        uid: String,
        boardIdRaw: String?,
        tzRaw: String?,
        fromRaw: String?,
        toRaw: String?,
        heatmapYearRawParam: String?,
    ): String {
        val boardFilter = boardIdRaw?.trim()?.takeIf { it.isNotEmpty() }
        if (boardFilter != null && !validUuid(boardFilter)) throw ApiException.badRequest("invalid board_id")
        val tzOffset = if (tzRaw.isNullOrBlank()) 0 else {
            tzRaw.toIntOrNull()?.takeIf { it in -840..840 }
                ?: throw ApiException.badRequest("invalid tz_offset_minutes")
        }
        val nowSecs = UtcTime.nowEpochSeconds()
        val fromEpoch = if (fromRaw.isNullOrBlank()) nowSecs - 7L * 86_400L else {
            parseIsoOffsetToUtcEpochSecs(fromRaw)
        }
        val toEpoch = if (toRaw.isNullOrBlank()) nowSecs + 1L else parseIsoOffsetToUtcEpochSecs(toRaw)
        if (toEpoch <= fromEpoch) throw ApiException.validation("to must be after from")
        if (toEpoch - fromEpoch > 366L * 86_400L) throw ApiException.validation("focus stats range exceeds 366 days")
        val fromUtc = UtcTime.formatUtcIsoEpoch(fromEpoch)
        val toUtc = UtcTime.formatUtcIsoEpoch(toEpoch)
        val currentLocalYear = Instant.ofEpochSecond(nowSecs)
            .atOffset(ZoneOffset.ofTotalSeconds(tzOffset * 60))
            .toLocalDate().year
        val heatmapYearRaw = heatmapYearRawParam?.trim()?.takeIf { it.isNotEmpty() }
        val heatmapYear = if (heatmapYearRaw == null) null else {
            heatmapYearRaw.toIntOrNull()?.takeIf { it in 1970..currentLocalYear }
                ?: throw ApiException.badRequest("invalid heatmap_year")
        }

        return db.read { conn ->
            if (boardFilter != null) ensureBoardExists(conn, boardFilter, uid)
            val rows = conn.query(
                """
                SELECT to_char((fs.started_at AT TIME ZONE 'UTC') + make_interval(mins => ${'$'}4), 'YYYY-MM-DD') AS day,
                       COALESCE(fs.card_id::text, '') AS card_id,
                       ${cardTitleSql("c")} AS card_title,
                       (CASE WHEN c.deleted_at IS NULL AND cb.id IS NOT NULL THEN c.board_id ELSE fs.board_id END)::text AS target_board_id,
                       CASE WHEN c.deleted_at IS NULL AND cb.id IS NOT NULL THEN cb.name ELSE b.name END AS target_board_name,
                       CASE WHEN c.deleted_at IS NULL AND cb.id IS NOT NULL THEN cb.theme_accent ELSE b.theme_accent END AS target_board_accent,
                       (fs.card_id IS NULL OR COALESCE(c.is_archived, FALSE) OR c.deleted_at IS NOT NULL OR cb.id IS NULL) AS archived,
                       SUM(fs.focused_seconds)::bigint AS seconds,
                       COUNT(*)::bigint AS sessions
                FROM focus_sessions fs
                JOIN boards b ON b.id = fs.board_id AND b.user_id = fs.user_id AND b.deleted_at IS NULL
                LEFT JOIN cards c ON c.id = fs.card_id AND c.user_id = fs.user_id
                LEFT JOIN boards cb ON cb.id = c.board_id AND cb.user_id = c.user_id AND cb.deleted_at IS NULL
                WHERE fs.user_id = ${'$'}1 AND (${'$'}2::uuid IS NULL OR fs.board_id = ${'$'}2::uuid) AND fs.deleted_at IS NULL
                  AND fs.started_at >= ${'$'}3::timestamptz AND fs.started_at < ${'$'}5::timestamptz
                GROUP BY 1, fs.card_id, ${cardTitleSql("c")}, target_board_id, target_board_name, target_board_accent, archived
                ORDER BY day ASC, seconds DESC, card_id ASC, card_title ASC
                """.trimIndent(),
                uid, boardFilter, fromUtc, tzOffset, toUtc,
            )
            val offset = ZoneOffset.ofTotalSeconds(tzOffset * 60)
            val startDate = Instant.ofEpochSecond(fromEpoch).atOffset(offset).toLocalDate()
            val lastInstant = maxOf(fromEpoch, toEpoch - 1L)
            val lastDate = Instant.ofEpochSecond(lastInstant).atOffset(offset).toLocalDate()
            val byDay = LinkedHashMap<String, MutableList<Row>>()
            var d = startDate
            while (!d.isAfter(lastDate)) {
                byDay[d.toString()] = ArrayList()
                d = d.plusDays(1)
            }
            val cardTotals = LinkedHashMap<String, CardFocusTotal>()
            val boardTotals = LinkedHashMap<String, BoardFocusTotal>()
            var periodSeconds = 0L
            var sessionCount = 0L
            for (row in rows) {
                val day = row.str("day")
                byDay.getOrPut(day) { ArrayList() }.add(row)
                val seconds = row.long("seconds")
                val rowSessions = row.long("sessions")
                periodSeconds += seconds
                sessionCount += rowSessions
                val cardId = row.str("card_id")
                val cardTitle = row.str("card_title")
                val targetBoardId = row.str("target_board_id")
                val targetBoardName = row.strOrNull("target_board_name")
                val targetBoardAccent = row.strOrNull("target_board_accent")
                val groupKey = if (cardId.isNotEmpty()) cardId else "purged:$targetBoardId:$cardTitle"
                val prev = cardTotals[groupKey]
                if (prev == null) {
                    cardTotals[groupKey] = CardFocusTotal(
                        cardId = cardId,
                        title = cardTitle,
                        boardId = targetBoardId,
                        boardName = targetBoardName,
                        boardThemeAccent = targetBoardAccent,
                        archived = row.bool("archived"),
                        seconds = seconds,
                        sessions = rowSessions,
                    )
                } else {
                    cardTotals[groupKey] = prev.copy(
                        seconds = prev.seconds + seconds,
                        sessions = prev.sessions + rowSessions,
                    )
                }
                val bAcc = boardTotals.getOrPut(targetBoardId) {
                    BoardFocusTotal(name = targetBoardName ?: "Board", themeAccent = targetBoardAccent)
                }
                bAcc.seconds += seconds
                bAcc.sessions += rowSessions
            }

            val rangeDurationSecs = (toEpoch - fromEpoch).coerceAtLeast(1L)
            val prevFromUtc = UtcTime.formatUtcIsoEpoch(fromEpoch - rangeDurationSecs)
            val prevRows = conn.query(
                """
                SELECT COALESCE(SUM(fs.focused_seconds), 0)::bigint AS seconds,
                       COUNT(*)::bigint AS sessions
                FROM focus_sessions fs
                JOIN boards b ON b.id = fs.board_id AND b.user_id = fs.user_id AND b.deleted_at IS NULL
                WHERE fs.user_id = ${'$'}1 AND (${'$'}2::uuid IS NULL OR fs.board_id = ${'$'}2::uuid) AND fs.deleted_at IS NULL
                  AND fs.started_at >= ${'$'}3::timestamptz AND fs.started_at < ${'$'}4::timestamptz
                """.trimIndent(),
                uid, boardFilter, prevFromUtc, fromUtc,
            )
            val prevPeriodSeconds = prevRows.firstOrNull()?.long("seconds") ?: 0L
            val prevSessionCount = prevRows.firstOrNull()?.long("sessions") ?: 0L

            val hourlyRows = conn.query(
                """
                SELECT EXTRACT(HOUR FROM ((fs.started_at AT TIME ZONE 'UTC') + make_interval(mins => ${'$'}4)))::int AS hr,
                       COALESCE(SUM(fs.focused_seconds), 0)::bigint AS seconds
                FROM focus_sessions fs
                JOIN boards b ON b.id = fs.board_id AND b.user_id = fs.user_id AND b.deleted_at IS NULL
                WHERE fs.user_id = ${'$'}1 AND (${'$'}2::uuid IS NULL OR fs.board_id = ${'$'}2::uuid) AND fs.deleted_at IS NULL
                  AND fs.started_at >= ${'$'}3::timestamptz AND fs.started_at < ${'$'}5::timestamptz
                GROUP BY 1
                """.trimIndent(),
                uid, boardFilter, fromUtc, tzOffset, toUtc,
            )
            val hourlySeconds = LongArray(24)
            for (r in hourlyRows) {
                val hr = r.intOrNull("hr") ?: continue
                if (hr in 0..23) hourlySeconds[hr] += r.long("seconds")
            }

            val todayLocalDate = Instant.ofEpochSecond(nowSecs).atOffset(offset).toLocalDate()
            val heatmapIsCurrentYear = heatmapYear == null || heatmapYear == currentLocalYear
            val heatEndDate = if (heatmapYear != null && !heatmapIsCurrentYear) {
                LocalDate.of(heatmapYear, 12, 31)
            } else {
                todayLocalDate
            }
            val heatStartDate = if (heatmapYear == null) {
                LocalDate.of(currentLocalYear, 1, 1)
            } else {
                LocalDate.of(heatmapYear, 1, 1)
            }
            val heatFromUtc = UtcTime.formatUtcIsoEpoch(heatStartDate.atStartOfDay().toInstant(offset).epochSecond)
            val heatToUtc = UtcTime.formatUtcIsoEpoch(heatEndDate.plusDays(1).atStartOfDay().toInstant(offset).epochSecond)
            val heatRows = conn.query(
                """
                SELECT to_char((fs.started_at AT TIME ZONE 'UTC') + make_interval(mins => ${'$'}3), 'YYYY-MM-DD') AS day,
                       COALESCE(SUM(fs.focused_seconds), 0)::bigint AS seconds,
                       COUNT(*)::bigint AS sessions
                FROM focus_sessions fs
                JOIN boards b ON b.id = fs.board_id AND b.user_id = fs.user_id AND b.deleted_at IS NULL
                WHERE fs.user_id = ${'$'}1 AND fs.deleted_at IS NULL
                  AND fs.started_at >= ${'$'}2::timestamptz AND fs.started_at < ${'$'}4::timestamptz
                GROUP BY 1
                ORDER BY 1
                """.trimIndent(),
                uid, heatFromUtc, tzOffset, heatToUtc,
            )
            val heatByDay = heatRows.associate {
                it.str("day") to Pair(it.long("seconds"), it.long("sessions"))
            }
            val yearRows = conn.query(
                """
                SELECT DISTINCT EXTRACT(YEAR FROM ((fs.started_at AT TIME ZONE 'UTC') + make_interval(mins => ${'$'}2)))::int AS yr
                FROM focus_sessions fs
                JOIN boards b ON b.id = fs.board_id AND b.user_id = fs.user_id AND b.deleted_at IS NULL
                WHERE fs.user_id = ${'$'}1 AND fs.deleted_at IS NULL
                ORDER BY yr DESC
                """.trimIndent(),
                uid, tzOffset,
            )
            val availableYears = yearRows.mapNotNull { it.intOrNull("yr") }
                .filter { it < currentLocalYear }
                .distinct()
                .sortedDescending()
            val heatmapJson = ArrayList<JsonObject>(366)
            var activeDays = 0
            var totalHeatSessions = 0L
            var maxHeatStreak = 0
            var runningStreak = 0
            var hd = heatStartDate
            while (!hd.isAfter(heatEndDate)) {
                val key = hd.toString()
                val seconds = heatByDay[key]?.first ?: 0L
                val sessions = heatByDay[key]?.second ?: 0L
                if (seconds > 0L) {
                    activeDays++
                    runningStreak++
                    if (runningStreak > maxHeatStreak) maxHeatStreak = runningStreak
                } else {
                    runningStreak = 0
                }
                totalHeatSessions += sessions
                heatmapJson.add(buildJsonObject {
                    put("date", key)
                    put("total_seconds", seconds.toInt())
                    put("session_count", sessions.toInt())
                })
                hd = hd.plusDays(1)
            }
            var currentHeatStreak = 0
            var currentStreakCursor = heatEndDate
            if (heatmapIsCurrentYear && (heatByDay[currentStreakCursor.toString()]?.first ?: 0L) <= 0L) {
                currentStreakCursor = currentStreakCursor.minusDays(1)
            }
            while (!currentStreakCursor.isBefore(heatStartDate)) {
                val seconds = heatByDay[currentStreakCursor.toString()]?.first ?: 0L
                if (seconds <= 0L) break
                currentHeatStreak++
                currentStreakCursor = currentStreakCursor.minusDays(1)
            }

            val doneRows = conn.query(
                """
                SELECT to_char((c.completed_at AT TIME ZONE 'UTC') + make_interval(mins => ${'$'}4), 'YYYY-MM-DD') AS day,
                       COUNT(*)::bigint AS cnt
                FROM cards c
                JOIN boards b ON b.id = c.board_id AND b.user_id = c.user_id AND b.deleted_at IS NULL
                JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id AND l.deleted_at IS NULL AND COALESCE(l.is_done, FALSE) = TRUE
                WHERE c.user_id = ${'$'}1 AND (${'$'}2::uuid IS NULL OR c.board_id = ${'$'}2::uuid)
                  AND c.deleted_at IS NULL AND COALESCE(c.is_template, FALSE) = FALSE
                  AND c.completed_at IS NOT NULL
                  AND c.completed_at >= ${'$'}3::timestamptz AND c.completed_at < ${'$'}5::timestamptz
                GROUP BY 1
                """.trimIndent(),
                uid, boardFilter, fromUtc, tzOffset, toUtc,
            )
            val doneByDay = doneRows.associate { it.str("day") to it.long("cnt") }
            val completedCardsCount = doneByDay.values.sum()

            val todayLocal = todayLocalDate.toString()
            val todaySeconds = byDay[todayLocal]?.sumOf { it.long("seconds") } ?: 0L
            val topCard = cardTotals.entries.maxByOrNull { it.value.seconds }
            val boardsJson = boardTotals.entries.sortedByDescending { it.value.seconds }.map { (bId, info) ->
                buildJsonObject {
                    put("board_id", bId)
                    put("board_name", info.name)
                    putNullable("board_theme_accent", info.themeAccent)
                    put("focused_seconds", info.seconds.toInt())
                    put("session_count", info.sessions.toInt())
                }
            }
            val outcomesJson = byDay.map { (date, dayRows) ->
                buildJsonObject {
                    put("date", date)
                    put("focused_seconds", dayRows.sumOf { it.long("seconds") }.toInt())
                    put("completed_cards", (doneByDay[date] ?: 0L).toInt())
                }
            }
            val cardsJson = cardTotals.values.sortedByDescending { it.seconds }.take(10).map { info ->
                buildJsonObject {
                    put("card_id", info.cardId)
                    put("card_title", info.title)
                    put("board_id", info.boardId)
                    putNullable("board_name", info.boardName)
                    putNullable("board_theme_accent", info.boardThemeAccent)
                    put("archived", info.archived)
                    put("focused_seconds", info.seconds.toInt())
                    put("session_count", info.sessions.toInt())
                }
            }
            val daysJson = byDay.map { (date, dayRows) ->
                buildJsonObject {
                    put("date", date)
                    put("total_seconds", dayRows.sumOf { it.long("seconds") }.toInt())
                    put("segments", JsonArray(dayRows.map { row ->
                        buildJsonObject {
                            put("card_id", row.str("card_id"))
                            put("card_title", row.str("card_title"))
                            put("board_id", row.str("target_board_id"))
                            putNullable("board_name", row.strOrNull("target_board_name"))
                            putNullable("board_theme_accent", row.strOrNull("target_board_accent"))
                            put("archived", row.bool("archived"))
                            put("focused_seconds", row.long("seconds").toInt())
                        }
                    }))
                }
            }
            buildJsonObject {
                put("from", fromUtc)
                put("to", toUtc)
                put("tz_offset_minutes", tzOffset)
                put("days", JsonArray(daysJson))
                put("cards", JsonArray(cardsJson))
                put("boards", JsonArray(boardsJson))
                put("hourly_seconds", JsonArray(hourlySeconds.map { JsonPrimitive(it.toInt()) }))
                putNullableInt("heatmap_year", heatmapYear)
                put("heatmap_days", JsonArray(heatmapJson))
                put("active_days", activeDays)
                put("current_streak_days", currentHeatStreak)
                put("max_streak_days", maxHeatStreak)
                put("total_sessions", totalHeatSessions.toInt())
                put("available_years", JsonArray(availableYears.map { JsonPrimitive(it) }))
                put("outcomes", JsonArray(outcomesJson))
                put("summary", buildJsonObject {
                    put("today_seconds", todaySeconds.toInt())
                    put("period_total_seconds", periodSeconds.toInt())
                    put("session_count", sessionCount.toInt())
                    putNullable("top_card_id", topCard?.value?.cardId?.ifEmpty { null })
                    putNullable("top_card_title", topCard?.value?.title)
                    put("previous_period_seconds", prevPeriodSeconds.toInt())
                    put("previous_session_count", prevSessionCount.toInt())
                    put("completed_cards_count", completedCardsCount.toInt())
                })
            }.toString()
        }
    }

    suspend fun listFocusSessions(uid: String, boardIdRaw: String?, limitRaw: String?, cursor: String?): JsonObject {
        val boardFilter = boardIdRaw?.trim()?.takeIf { it.isNotEmpty() }
        if (boardFilter != null && !validUuid(boardFilter)) throw ApiException.badRequest("invalid board_id")
        val limit = clampLimit(limitRaw)
        val fetchLimit = limit + 1
        if (!cursor.isNullOrBlank() && !validUuid(cursor)) throw ApiException.badRequest("invalid cursor")
        val rows = db.read { conn ->
            if (boardFilter != null) ensureBoardExists(conn, boardFilter, uid)
            val sql = buildString {
                append("SELECT $FOCUS_JOIN_COLS FROM focus_sessions fs ")
                append("JOIN boards b ON b.id = fs.board_id AND b.user_id = fs.user_id AND b.deleted_at IS NULL ")
                append("LEFT JOIN cards c ON c.id = fs.card_id AND c.user_id = fs.user_id ")
                append("WHERE fs.user_id = ${'$'}1 AND fs.deleted_at IS NULL ")
                var idx = 2
                if (boardFilter != null) {
                    append("AND fs.board_id = ${'$'}${idx}::uuid ")
                    idx++
                }
                if (!cursor.isNullOrBlank()) {
                    append("AND fs.id < ${'$'}${idx}::uuid ")
                    idx++
                }
                append("ORDER BY fs.id DESC LIMIT ${'$'}${idx}")
            }
            val args = buildList<Any?> {
                add(uid)
                if (boardFilter != null) add(boardFilter)
                if (!cursor.isNullOrBlank()) add(cursor)
                add(fetchLimit)
            }.toTypedArray()
            conn.query(sql, *args)
        }
        val hasMore = rows.size > limit
        val taken = rows.take(limit.toInt())
        val items = taken.map { it.toJsonObject() }
        val lastId = taken.lastOrNull()?.str("id")
        return pageResponse(items, if (hasMore) lastId else null, hasMore)
    }

    suspend fun deleteFocusSession(uid: String, sessionId: String) {
        if (!validUuid(sessionId)) throw ApiException.badRequest("invalid focus session id")
        val boardId = db.txForUser(uid) { conn ->
            val targetBoardId = conn.query(
                "SELECT board_id::text AS board_id FROM focus_sessions " +
                    "WHERE id = ${'$'}1::uuid AND user_id = ${'$'}2 AND deleted_at IS NULL",
                sessionId, uid,
            ).firstOrNull()?.str("board_id") ?: throw ApiException.notFound()
            val boardRows = conn.query(
                "SELECT 1 FROM boards WHERE id = ${'$'}1::uuid AND user_id = ${'$'}2 FOR UPDATE",
                targetBoardId, uid,
            )
            if (boardRows.isEmpty()) throw ApiException.notFound()
            val now = conn.deleteTimestamp()
            val rows = conn.query(
                "UPDATE focus_sessions SET deleted_at = ${'$'}1::timestamptz " +
                    "WHERE id = ${'$'}2::uuid AND user_id = ${'$'}3 AND deleted_at IS NULL " +
                    "RETURNING board_id::text AS board_id",
                now, sessionId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            rows[0].str("board_id")
        }
        publishBoardEvent(db, events, uid, boardId, "focus", op = "delete", entityId = sessionId)
    }
}
