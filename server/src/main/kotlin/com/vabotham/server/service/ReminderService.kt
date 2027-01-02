package com.vabotham.server.service

import com.vabotham.core.Limits
import com.vabotham.core.ReminderKind
import com.vabotham.core.ReminderRepeat
import com.vabotham.core.UtcTime
import com.vabotham.server.events.EventPublisher
import com.vabotham.server.http.ApiException
import com.vabotham.server.routes.Db
import com.vabotham.server.routes.REMINDER_JOIN_COLS
import com.vabotham.server.routes.Row
import com.vabotham.server.routes.advanceRepeatUtcIso
import com.vabotham.server.routes.bool
import com.vabotham.server.routes.deleteTimestamp
import com.vabotham.server.routes.ensureIdempotentReplay
import com.vabotham.server.routes.ensureUserReminderQuota
import com.vabotham.server.routes.execute
import com.vabotham.server.routes.fetchCardBoardId
import com.vabotham.server.routes.hasNonNull
import com.vabotham.server.routes.intField
import com.vabotham.server.routes.intOrNull
import com.vabotham.server.routes.isTextual
import com.vabotham.server.routes.lockActiveCard
import com.vabotham.server.routes.lockActiveReminderBoard
import com.vabotham.server.routes.lockUserQuota
import com.vabotham.server.routes.long
import com.vabotham.server.routes.parseIsoOffsetToUtcEpochSecs
import com.vabotham.server.routes.publishBoardEvent
import com.vabotham.server.routes.query
import com.vabotham.server.routes.resolveCreateId
import com.vabotham.server.routes.rowsToJsonArray
import com.vabotham.server.routes.str
import com.vabotham.server.routes.strOrNull
import com.vabotham.server.routes.stringField
import com.vabotham.server.routes.toJsonObject
import com.vabotham.server.routes.utc
import com.vabotham.server.routes.validUuid
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

class ReminderService(
    private val db: Db,
    private val events: EventPublisher,
) {
    suspend fun listReminders(uid: String): JsonArray {
        val rows = db.read { conn ->
            conn.query(
                "SELECT $REMINDER_JOIN_COLS FROM reminders r JOIN cards c ON c.id = r.card_id AND c.user_id = r.user_id " +
                    "WHERE r.user_id = \$1 AND r.deleted_at IS NULL AND r.dismissed_at IS NULL " +
                    "AND c.deleted_at IS NULL AND COALESCE(c.is_template, FALSE) = FALSE " +
                    "AND COALESCE(c.is_archived, FALSE) = FALSE " +
                    "ORDER BY COALESCE(r.snoozed_until, r.trigger_at) ASC LIMIT \$2",
                uid, Limits.MAX_REMINDERS_PER_USER,
            )
        }
        return rowsToJsonArray(rows)
    }

    suspend fun listCardReminders(uid: String, cardId: String): JsonArray {
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        val rows = db.read { conn ->
            if (fetchCardBoardId(conn, cardId, uid) == null) throw ApiException.notFound()
            conn.query(
                "SELECT $REMINDER_JOIN_COLS FROM reminders r JOIN cards c ON c.id = r.card_id AND c.user_id = r.user_id " +
                    "WHERE r.card_id = \$1::uuid AND r.user_id = \$2 AND r.deleted_at IS NULL " +
                    "AND COALESCE(c.is_template, FALSE) = FALSE " +
                    "ORDER BY COALESCE(r.snoozed_until, r.trigger_at) ASC LIMIT \$3",
                cardId, uid, Limits.MAX_LIST_LIMIT,
            )
        }
        return rowsToJsonArray(rows)
    }

    suspend fun createReminder(
        uid: String,
        cardId: String,
        body: JsonObject,
        idempotencyKey: String? = null,
    ): ServiceResponse {
        if (!validUuid(cardId)) throw ApiException.badRequest("invalid card id")
        if (!body.isTextual("trigger_at")) throw ApiException.badRequest("missing trigger_at")
        val rawTriggerUtc = UtcTime.formatUtcIsoEpoch(
            parseIsoOffsetToUtcEpochSecs(body.stringField("trigger_at")!!),
        )
        var kind = "custom"
        if (body.hasNonNull("kind")) {
            if (!body.isTextual("kind")) throw ApiException.validation("kind must be a string")
            kind = ReminderKind.fromDbStr(body.stringField("kind")).dbStr
        }
        var repeat = "none"
        if (body.hasNonNull("repeat_rule")) {
            if (!body.isTextual("repeat_rule")) throw ApiException.validation("repeat_rule must be a string")
            repeat = ReminderRepeat.fromDbStr(body.stringField("repeat_rule")).dbStr
        }
        var tzOff = 0
        if (body.hasNonNull("tz_offset_minutes")) {
            val parsed = body.intField("tz_offset_minutes")
                ?: throw ApiException.validation("tz_offset_minutes must be an integer")
            tzOff = parsed.coerceIn(-840, 840)
        }
        var repeatAnchorDay: Int? = null
        if (body.hasNonNull("repeat_anchor_day")) {
            val parsed = body.intField("repeat_anchor_day")
                ?: throw ApiException.validation("repeat_anchor_day must be an integer")
            if (parsed !in 1..31) throw ApiException.validation("repeat_anchor_day must be between 1 and 31")
            repeatAnchorDay = parsed
        }
        val triggerUtc = rawTriggerUtc
        if ((repeat == "monthly" || repeat == "yearly") && repeatAnchorDay == null) {
            repeatAnchorDay = UtcTime.localDayForUtcIso(triggerUtc, tzOff)
        }
        val reminderId = resolveCreateId(body, idempotencyKey)
        var publishBoardId: String? = null

        val result = db.txForUser(uid) { conn ->
            conn.lockUserQuota("reminder_quota", uid)
            val boardId = conn.lockActiveCard(cardId, uid)
            val cardIsTemplate = conn.query(
                "SELECT COALESCE(is_template, FALSE) AS is_template FROM cards WHERE id = \$1::uuid AND user_id = \$2",
                cardId, uid,
            ).firstOrNull()?.bool("is_template") ?: throw ApiException.notFound()
            if (cardIsTemplate) {
                throw ApiException.validation("reminders cannot be created for template cards")
            }
            val existing = conn.query(
                "SELECT $REMINDER_JOIN_COLS FROM reminders r JOIN cards c ON c.id = r.card_id AND c.user_id = r.user_id WHERE r.id = \$1::uuid",
                reminderId,
            ).firstOrNull()
            if (existing != null) {
                return@txForUser HttpStatusCode.OK to ensureIdempotentReplay(existing, uid)
            }
            val cardCnt = conn.query(
                "SELECT COUNT(*)::bigint AS cnt FROM reminders WHERE card_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
                cardId, uid,
            ).first().long("cnt")
            if (cardCnt >= Limits.MAX_REMINDERS_PER_CARD) {
                throw ApiException.quotaExceeded("maximum of ${Limits.MAX_REMINDERS_PER_CARD} reminders per card reached")
            }
            ensureUserReminderQuota(conn, uid)
            val now = UtcTime.nowUtcIso()
            val inserted = conn.execute(
                "INSERT INTO reminders (id, user_id, card_id, kind, trigger_at, repeat_rule, tz_offset_minutes, created_at, updated_at, repeat_anchor_day) " +
                    "VALUES (\$1::uuid, \$2, \$3::uuid, \$4, \$5::timestamptz, \$6, \$7, \$8::timestamptz, \$8::timestamptz, \$9) " +
                    "ON CONFLICT (id) DO NOTHING",
                reminderId, uid, cardId, kind, triggerUtc, repeat, tzOff, now, repeatAnchorDay,
            )
            val fetched = conn.query(
                "SELECT $REMINDER_JOIN_COLS FROM reminders r JOIN cards c ON c.id = r.card_id AND c.user_id = r.user_id WHERE r.id = \$1::uuid AND r.user_id = \$2",
                reminderId, uid,
            )
            if (inserted == 0) {
                return@txForUser HttpStatusCode.OK to ensureIdempotentReplay(fetched.firstOrNull(), uid)
            }
            if (fetched.isEmpty()) throw ApiException.notFound()
            publishBoardId = boardId
            HttpStatusCode.Created to fetched[0]
        }
        publishBoardId?.let { publishBoardEvent(db, events, uid, it, "reminder", entityId = reminderId) }
        return ServiceResponse(result.first, result.second.toJsonObject())
    }

    suspend fun snoozeReminder(uid: String, reminderId: String, body: JsonObject): JsonObject {
        if (!body.isTextual("snoozed_until")) throw ApiException.badRequest("missing snoozed_until")
        val snoozedUntil = UtcTime.formatUtcIsoEpoch(
            parseIsoOffsetToUtcEpochSecs(body.stringField("snoozed_until")!!),
        )
        return transitionReminder(uid, reminderId, "snooze", snoozedUntil).toJsonObject()
    }

    suspend fun fireReminder(uid: String, reminderId: String): JsonObject =
        transitionReminder(uid, reminderId, "fire").toJsonObject()

    suspend fun dismissReminder(uid: String, reminderId: String): JsonObject =
        transitionReminder(uid, reminderId, "dismiss").toJsonObject()

    private suspend fun transitionReminder(
        uid: String,
        reminderId: String,
        action: String,
        snoozedUntil: String? = null,
    ): Row {
        if (!validUuid(reminderId)) throw ApiException.badRequest("invalid reminder id")
        val now = UtcTime.nowUtcIso()
        var boardId: String? = null
        val row = db.txForUser(uid) { conn ->
            val lockedBoardId = conn.lockActiveReminderBoard(reminderId, uid)
            val rows: List<Row> = when (action) {
                "snooze" -> conn.query(
                    "UPDATE reminders r SET snoozed_until = \$1::timestamptz, fired_at = NULL, " +
                        "updated_at = \$2::timestamptz FROM cards c " +
                        "WHERE r.id = \$3::uuid AND r.user_id = \$4 AND r.deleted_at IS NULL " +
                        "AND r.dismissed_at IS NULL AND c.id = r.card_id AND c.user_id = r.user_id AND c.deleted_at IS NULL " +
                        "AND COALESCE(c.is_template, FALSE) = FALSE RETURNING $REMINDER_JOIN_COLS",
                    snoozedUntil, now, reminderId, uid,
                )
                "fire" -> conn.query(
                    "UPDATE reminders r SET fired_at = COALESCE(r.fired_at, \$1::timestamptz), " +
                        "updated_at = CASE WHEN r.fired_at IS NULL THEN \$1::timestamptz ELSE r.updated_at END " +
                        "FROM cards c WHERE r.id = \$2::uuid AND r.user_id = \$3 AND r.deleted_at IS NULL " +
                        "AND r.dismissed_at IS NULL AND c.id = r.card_id AND c.user_id = r.user_id AND c.deleted_at IS NULL " +
                        "AND COALESCE(c.is_template, FALSE) = FALSE RETURNING $REMINDER_JOIN_COLS",
                    now, reminderId, uid,
                )
                else -> {
                    val current = conn.query(
                        "SELECT r.repeat_rule, r.tz_offset_minutes, r.repeat_anchor_day, " +
                            utc("r.trigger_at", "trigger_at") + ", r.trigger_at::text AS trigger_at_exact " +
                            "FROM reminders r JOIN cards c ON c.id = r.card_id AND c.user_id = r.user_id " +
                            "WHERE r.id = \$1::uuid AND r.user_id = \$2 AND r.deleted_at IS NULL " +
                            "AND r.dismissed_at IS NULL AND c.deleted_at IS NULL AND COALESCE(c.is_template, FALSE) = FALSE",
                        reminderId, uid,
                    )
                    if (current.isEmpty()) throw ApiException.notFound()
                    val repeat = current[0].strOrNull("repeat_rule") ?: "none"
                    val tzOffset = current[0].intOrNull("tz_offset_minutes") ?: 0
                    val storedAnchorDay = current[0].intOrNull("repeat_anchor_day")
                    val trigger = current[0].str("trigger_at")
                    val exactTrigger = current[0].str("trigger_at_exact")
                    val effectiveAnchor = storedAnchorDay ?: if (repeat == "monthly" || repeat == "yearly") {
                        UtcTime.localDayForUtcIso(trigger, tzOffset)
                    } else null
                    val nextIso = advanceRepeatUtcIso(trigger, repeat, tzOffset, UtcTime.nowEpochSeconds(), effectiveAnchor)
                    if (nextIso.isNotEmpty()) {
                        var updated = conn.query(
                            "UPDATE reminders r SET trigger_at = \$1::timestamptz, snoozed_until = NULL, " +
                                "fired_at = NULL, dismissed_at = NULL, updated_at = \$2::timestamptz, " +
                                "repeat_anchor_day = COALESCE(r.repeat_anchor_day, \$6) " +
                                "FROM cards c WHERE r.id = \$3::uuid AND r.user_id = \$4 AND r.deleted_at IS NULL " +
                                "AND r.dismissed_at IS NULL AND r.trigger_at = \$5::timestamptz " +
                                "AND c.id = r.card_id AND c.user_id = r.user_id AND c.deleted_at IS NULL " +
                                "AND COALESCE(c.is_template, FALSE) = FALSE RETURNING $REMINDER_JOIN_COLS",
                            nextIso, now, reminderId, uid, exactTrigger, effectiveAnchor,
                        )
                        if (updated.isEmpty()) {
                            updated = conn.query(
                                "SELECT $REMINDER_JOIN_COLS FROM reminders r JOIN cards c ON c.id = r.card_id AND c.user_id = r.user_id " +
                                    "WHERE r.id = \$1::uuid AND r.user_id = \$2 AND r.deleted_at IS NULL AND c.deleted_at IS NULL " +
                                    "AND COALESCE(c.is_template, FALSE) = FALSE",
                                reminderId, uid,
                            )
                        }
                        updated
                    } else {
                        conn.query(
                            "UPDATE reminders r SET dismissed_at = \$1::timestamptz, updated_at = \$1::timestamptz " +
                                "FROM cards c WHERE r.id = \$2::uuid AND r.user_id = \$3 AND r.deleted_at IS NULL " +
                                "AND r.dismissed_at IS NULL AND c.id = r.card_id AND c.user_id = r.user_id AND c.deleted_at IS NULL " +
                                "AND COALESCE(c.is_template, FALSE) = FALSE RETURNING $REMINDER_JOIN_COLS",
                            now, reminderId, uid,
                        )
                    }
                }
            }
            if (rows.isEmpty()) throw ApiException.notFound()
            boardId = rows[0].strOrNull("board_id") ?: lockedBoardId
            rows[0]
        }
        boardId?.let { publishBoardEvent(db, events, uid, it, "reminder", entityId = reminderId) }
        return row
    }

    suspend fun deleteReminder(uid: String, reminderId: String) {
        if (!validUuid(reminderId)) throw ApiException.badRequest("invalid reminder id")
        val boardId = db.txForUser(uid) { conn ->
            val boardId = conn.lockActiveReminderBoard(reminderId, uid)
            val now = conn.deleteTimestamp()
            val rows = conn.query(
                "UPDATE reminders r SET deleted_at = \$1::timestamptz, updated_at = \$1::timestamptz " +
                    "FROM cards c WHERE r.id = \$2::uuid AND r.user_id = \$3 AND r.deleted_at IS NULL " +
                    "AND c.id = r.card_id AND c.user_id = r.user_id AND c.deleted_at IS NULL RETURNING r.id",
                now, reminderId, uid,
            )
            if (rows.isEmpty()) throw ApiException.notFound()
            boardId
        }
        publishBoardEvent(db, events, uid, boardId, "reminder", op = "delete", entityId = reminderId)
    }
}
