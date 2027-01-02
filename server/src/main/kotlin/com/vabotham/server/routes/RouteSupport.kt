package com.vabotham.server.routes

import com.vabotham.core.BoardTemplate
import com.vabotham.core.KntException
import com.vabotham.core.BoardIcons
import com.vabotham.core.LaneIcons
import com.vabotham.core.LanePrefixSpec
import com.vabotham.core.LexoRank
import com.vabotham.core.Limits
import com.vabotham.core.UuidV7
import com.vabotham.core.UtcTime
import com.vabotham.core.Validation
import com.vabotham.server.events.EventPublisher
import com.vabotham.server.events.InvalidationEvent
import com.vabotham.server.http.ApiException
import com.vabotham.server.http.JSON_CONTENT_TYPE
import com.vabotham.server.service.ServiceResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.sql.Connection

fun utcIso(expr: String): String =
    "to_char($expr AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"')"

fun utc(expr: String, alias: String): String = "${utcIso(expr)} AS $alias"

fun cardCols(alias: String): String =
    "$alias.id::text AS id, $alias.user_id, $alias.board_id::text AS board_id, " +
        "$alias.lane_id::text AS lane_id, $alias.title, $alias.description_md, $alias.position, " +
        utc("$alias.due_at", "due_at") + ", $alias.is_archived, COALESCE($alias.is_template, FALSE) AS is_template, " +
        utc("$alias.created_at", "created_at") + ", " + utc("$alias.updated_at", "updated_at") + ", " +
        utc("$alias.deleted_at", "deleted_at")

fun cardSummaryCols(alias: String): String =
    "$alias.id::text AS id, $alias.board_id::text AS board_id, $alias.lane_id::text AS lane_id, $alias.title, " +
        utc("$alias.due_at", "due_at") + ", $alias.is_archived, COALESCE($alias.is_template, FALSE) AS is_template, " +
        utc("$alias.updated_at", "updated_at") + ", (COALESCE($alias.description_md, '') <> '') AS has_description"

val BOARD_COLS: String =
    "id::text AS id, user_id, name, COALESCE(description, '') AS description, template, theme_accent, " +
        "COALESCE(prefix_mode, 'color') AS prefix_mode, icon_kind, icon_value, " +
        "COALESCE(background_preset, 'default') AS background_preset, sync_rev, " +
        utc("created_at", "created_at") + ", " + utc("updated_at", "updated_at") + ", " +
        utc("deleted_at", "deleted_at")

val LANE_COLS: String =
    "id::text AS id, user_id, board_id::text AS board_id, name, position, accent_color, " +
        "wip_limit, is_collapsed, COALESCE(is_done, FALSE) AS is_done, " +
        "COALESCE(prefix_mode, 'color') AS prefix_mode, icon_kind, icon_value, " +
        utc("created_at", "created_at") + ", " + utc("updated_at", "updated_at") + ", " +
        utc("deleted_at", "deleted_at")

val CARD_COLS: String =
    "id::text AS id, user_id, board_id::text AS board_id, lane_id::text AS lane_id, title, " +
        "description_md, position, " + utc("due_at", "due_at") + ", is_archived, COALESCE(is_template, FALSE) AS is_template, " +
        utc("created_at", "created_at") + ", " + utc("updated_at", "updated_at") + ", " +
        utc("deleted_at", "deleted_at")

fun checklistCols(alias: String): String =
    "$alias.id::text AS id, $alias.user_id, $alias.card_id::text AS card_id, $alias.text, " +
        "$alias.is_done, $alias.position, " +
        utc("$alias.created_at", "created_at") + ", " + utc("$alias.updated_at", "updated_at") + ", " +
        utc("$alias.deleted_at", "deleted_at")

val CHECKLIST_COLS: String =
    "id::text AS id, user_id, card_id::text AS card_id, text, is_done, position, " +
        utc("created_at", "created_at") + ", " + utc("updated_at", "updated_at") + ", " +
        utc("deleted_at", "deleted_at")

val CHECKLIST_JOIN_COLS: String =
    checklistCols("ci") + ", c.board_id::text AS board_id"

val TAG_COLS: String =
    "id::text AS id, user_id, board_id::text AS board_id, name, color, " +
        utc("created_at", "created_at") + ", " + utc("updated_at", "updated_at") + ", " +
        utc("deleted_at", "deleted_at")

val REMINDER_JOIN_COLS: String =
    "r.id::text AS id, r.user_id, r.card_id::text AS card_id, c.title AS card_title, " +
        "c.board_id::text AS board_id, r.kind, " + utc("r.trigger_at", "trigger_at") + ", " +
        "COALESCE(r.repeat_rule, 'none') AS repeat_rule, " +
        "COALESCE(r.tz_offset_minutes, 0) AS tz_offset_minutes, r.repeat_anchor_day, " + utc("r.snoozed_until", "snoozed_until") + ", " +
        utc("r.fired_at", "fired_at") + ", " + utc("r.dismissed_at", "dismissed_at") + ", " +
        utc("r.created_at", "created_at") + ", " + utc("r.updated_at", "updated_at") + ", " +
        utc("r.deleted_at", "deleted_at")

fun Any?.toJsonElement(): JsonElement = when (this) {
    null -> JsonNull
    is JsonElement -> this
    is String -> JsonPrimitive(this)
    is Boolean -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    else -> JsonPrimitive(this.toString())
}

fun Row.toJsonObject(): JsonObject = buildJsonObject {
    for ((key, value) in this@toJsonObject) put(key, value.toJsonElement())
}

fun Row.toJsonObject(excludeKeys: Set<String>): JsonObject = buildJsonObject {
    for ((key, value) in this@toJsonObject) {
        if (key !in excludeKeys) put(key, value.toJsonElement())
    }
}

fun JsonObjectBuilder.putNullable(key: String, value: String?) {
    put(key, value?.let(::JsonPrimitive) ?: JsonNull)
}

fun JsonObjectBuilder.putNullableInt(key: String, value: Int?) {
    put(key, value?.let(::JsonPrimitive) ?: JsonNull)
}

fun rowsToJsonArray(rows: List<Row>): JsonArray = JsonArray(rows.map { it.toJsonObject() })

fun cardView(card: Row, tagIds: List<String> = emptyList(), checklistItems: List<Row> = emptyList()): JsonObject =
    buildJsonObject {
        put("card", card.toJsonObject())
        put("tag_ids", JsonArray(tagIds.map { JsonPrimitive(it) }))
        put("checklist_items", rowsToJsonArray(checklistItems))
    }

fun boardResponse(
    board: Row,
    lanes: List<Row>,
    cards: List<JsonObject>,
    tags: List<Row>,
): JsonObject = buildJsonObject {
    put("board", board.toJsonObject())
    put("lanes", rowsToJsonArray(lanes))
    put("cards", JsonArray(cards))
    put("tags", rowsToJsonArray(tags))
}

fun pageResponse(items: List<JsonObject>, nextCursor: String?, hasMore: Boolean): JsonObject =
    buildJsonObject {
        put("items", JsonArray(items))
        put("next_cursor", nextCursor?.let { JsonPrimitive(it) } ?: JsonNull)
        put("has_more", JsonPrimitive(hasMore))
    }

suspend fun ApplicationCall.respondJson(body: JsonElement, status: HttpStatusCode = HttpStatusCode.OK) {
    respondText(body.toString(), JSON_CONTENT_TYPE, status)
}

suspend fun ApplicationCall.respondService(response: ServiceResponse) {
    respondJson(response.body, if (response.created) HttpStatusCode.Created else HttpStatusCode.OK)
}

suspend fun ApplicationCall.respondNoContent() {
    respond(HttpStatusCode.NoContent)
}

fun mapKnt(block: () -> String): String = try {
    block()
} catch (e: KntException) {
    throw ApiException(HttpStatusCode.BadRequest, e.code, e.message)
}

fun validateNonEmpty(field: String, raw: String, maxLen: Int): String =
    mapKnt { Validation.validateNonEmpty(field, raw, maxLen) }

fun validateHexColor(raw: String): String = mapKnt { Validation.validateHexColor(raw) }

fun <T> mapKntResult(block: () -> T): T = try {
    block()
} catch (e: KntException) {
    throw ApiException(HttpStatusCode.BadRequest, e.code, e.message)
}

fun resolveLanePrefix(
    modeRaw: String? = null,
    kindRaw: String? = null,
    valueRaw: String? = null,
    existingMode: String = "color",
    existingKind: String? = null,
    existingValue: String? = null,
): LanePrefixSpec = try {
    LaneIcons.resolve(modeRaw, kindRaw, valueRaw, existingMode, existingKind, existingValue)
} catch (e: KntException) {
    throw ApiException(HttpStatusCode.BadRequest, e.code, e.message)
}

fun resolveBoardPrefix(
    modeRaw: String? = null,
    kindRaw: String? = null,
    valueRaw: String? = null,
    existingMode: String = "color",
    existingKind: String? = null,
    existingValue: String? = null,
): LanePrefixSpec = try {
    BoardIcons.resolve(modeRaw, kindRaw, valueRaw, existingMode, existingKind, existingValue)
} catch (e: KntException) {
    throw ApiException(HttpStatusCode.BadRequest, e.code, e.message)
}

fun parseBoardPrefixCreate(body: JsonObject): LanePrefixSpec {
    fun readText(field: String): String? {
        if (!body.containsKey(field) || body[field] is JsonNull) return null
        if (!body.isTextual(field)) throw ApiException.validation("$field must be a string")
        return body.stringField(field)
    }
    return resolveBoardPrefix(
        modeRaw = readText("prefix_mode"),
        kindRaw = readText("icon_kind"),
        valueRaw = readText("icon_value"),
    )
}

private data class PrefixPatchFields(
    val mode: String,
    val kindProvided: Boolean,
    val kindRaw: String?,
    val valueProvided: Boolean,
    val valueRaw: String?,
)

private fun parsePrefixPatch(
    body: JsonObject,
    existingMode: String,
    validateMode: (String) -> String,
    nullKindMessage: String,
): PrefixPatchFields {
    val modeRaw = if (body.containsKey("prefix_mode")) {
        if (!body.isTextual("prefix_mode")) throw ApiException.validation("prefix_mode must be a string")
        body.stringField("prefix_mode")!!
    } else {
        existingMode
    }
    val mode = mapKntResult { validateMode(modeRaw) }
    if (mode != "icon") return PrefixPatchFields(mode, false, null, false, null)

    fun readOptional(field: String): Pair<Boolean, String?> {
        if (!body.containsKey(field)) return false to null
        val element = body[field]
        if (element is JsonNull) return true to null
        if (!body.isTextual(field)) throw ApiException.validation("$field must be a string or null")
        return true to body.stringField(field)
    }

    val (kindProvided, kindRaw) = readOptional("icon_kind")
    val (valueProvided, valueRaw) = readOptional("icon_value")
    if (kindProvided && kindRaw == null) throw ApiException.validation(nullKindMessage)
    if (valueProvided && valueRaw == null) throw ApiException.validation("icon_value cannot be empty")
    return PrefixPatchFields("icon", kindProvided, kindRaw, valueProvided, valueRaw)
}

fun resolveBoardPrefixPatch(
    body: JsonObject,
    existingMode: String,
    existingKind: String?,
    existingValue: String?,
): LanePrefixSpec {
    val parsed = parsePrefixPatch(body, existingMode, BoardIcons::validateMode, "icon_kind must be emoji")
    if (parsed.mode != "icon") return LanePrefixSpec(parsed.mode, null, null)
    return resolveBoardPrefix(
        modeRaw = "icon",
        kindRaw = if (parsed.kindProvided) parsed.kindRaw else (existingKind ?: ""),
        valueRaw = if (parsed.valueProvided) parsed.valueRaw else (existingValue ?: ""),
    )
}

/** Resolves PATCH prefix fields while distinguishing omitted vs explicitly cleared icon fields. */
fun resolveLanePrefixPatch(
    body: JsonObject,
    existingMode: String,
    existingKind: String?,
    existingValue: String?,
): LanePrefixSpec {
    val parsed = parsePrefixPatch(body, existingMode, LaneIcons::validateMode, "icon_kind must be builtin or emoji")
    if (parsed.mode != "icon") return LanePrefixSpec(parsed.mode, null, null)
    return resolveLanePrefix(
        modeRaw = "icon",
        kindRaw = if (parsed.kindProvided) parsed.kindRaw else (existingKind ?: parsed.kindRaw),
        valueRaw = if (parsed.valueProvided) parsed.valueRaw else (existingValue ?: parsed.valueRaw),
    )
}

fun validateWipLimit(limit: Int?): Int? = try {
    Validation.validateWipLimit(limit)
} catch (e: KntException) {
    throw ApiException(HttpStatusCode.BadRequest, e.code, e.message)
}

fun validateDescription(raw: String): String = mapKnt { Validation.validateDescription(raw) }

fun validateBoardDescription(raw: String): String = mapKnt { Validation.validateBoardDescription(raw) }

fun parseIsoOffsetToUtcEpochSecs(raw: String): Long = try {
    UtcTime.parseIsoOffsetToUtcEpochSecs(raw)
} catch (e: KntException) {
    throw ApiException(HttpStatusCode.BadRequest, e.code, e.message)
}

fun rankBetween(before: String?, after: String?): String = mapKnt { LexoRank.rankBetween(before, after) }

fun initialRanks(count: Int): List<String> = try {
    LexoRank.initialRanks(count)
} catch (e: KntException) {
    throw ApiException(HttpStatusCode.BadRequest, e.code, e.message)
}

fun advanceRepeatUtcIso(
    trigger: String,
    repeatRule: String,
    tzOffsetMinutes: Int,
    minAfter: Long,
    anchorDay: Int? = null,
): String = UtcTime.advanceRepeatUtcIso(trigger, repeatRule, tzOffsetMinutes, minAfter, anchorDay)

fun validUuid(value: String?): Boolean = value != null && UuidV7.isValid(value)

fun parseTemplate(template: String?): BoardTemplate = BoardTemplate.fromDbStr(template)

fun clampLimit(raw: String?): Long {
    if (raw.isNullOrEmpty()) return 50L
    // Leading numeric prefix parsing with fallback to 50 on no digits/overflow.
    val match = Regex("^[+-]?\\d+").find(raw.trimStart()) ?: return 50L
    val parsed = match.value.toLongOrNull() ?: return 50L
    return parsed.coerceIn(1L, Limits.MAX_LIST_LIMIT.toLong())
}

fun JsonObject.hasNonNull(field: String): Boolean {
    val element = this[field]
    return element != null && element !is JsonNull
}

fun JsonObject.stringField(field: String): String? {
    val element = this[field]
    return if (element is JsonPrimitive && element.isString) element.content else null
}

fun JsonObject.isTextual(field: String): Boolean = stringField(field) != null

fun JsonObject.booleanField(field: String): Boolean? {
    val element = this[field]
    if (element !is JsonPrimitive || element.isString) return null
    return when (element.content) {
        "true" -> true
        "false" -> false
        else -> null
    }
}

fun JsonObject.intField(field: String): Int? {
    val element = this[field]
    if (element !is JsonPrimitive || element.isString) return null
    return element.content.toLongOrNull()?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
}

fun resolveCreateId(call: ApplicationCall, body: JsonObject?): String =
    resolveCreateId(body, call.request.headers["Idempotency-Key"])

fun resolveCreateId(body: JsonObject?, idempotencyKey: String?): String {
    val idElement = body?.get("id")
    val raw: String
    if (idElement != null && idElement !is JsonNull) {
        if (idElement !is JsonPrimitive || !idElement.isString) {
            throw ApiException.badRequest("invalid client id or Idempotency-Key")
        }
        raw = idElement.content
        if (raw.isEmpty()) throw ApiException.badRequest("invalid client id or Idempotency-Key")
    } else {
        raw = idempotencyKey.orEmpty()
    }
    if (raw.isEmpty()) return UuidV7.generate()
    if (!UuidV7.isValid(raw)) throw ApiException.badRequest("invalid client id or Idempotency-Key")
    return raw
}

fun parseNeighborIds(body: JsonObject): Pair<String?, String?> {
    var beforeId: String? = null
    var afterId: String? = null
    if (body.hasNonNull("before_id")) {
        beforeId = body.stringField("before_id")
            ?: throw ApiException.validation("before_id and after_id must be strings or null")
    }
    if (body.hasNonNull("after_id")) {
        afterId = body.stringField("after_id")
            ?: throw ApiException.validation("before_id and after_id must be strings or null")
    }
    return beforeId to afterId
}

/** High-precision timestamp for a delete operation; reuse the same value across its cascade. */
fun Connection.deleteTimestamp(): String =
    query("SELECT clock_timestamp()::text AS ts").first().str("ts")

/** Serialize a scoped quota check key for the current transaction. */
fun Connection.lockQuota(scope: String, key: String) {
    query("SELECT pg_advisory_xact_lock(hashtext(\$1), hashtext(\$2))", scope, key)
}

/** Serialize per-user quota checks (board create/restore/import) for the current transaction. */
fun Connection.lockUserQuota(scope: String, userId: String) = lockQuota(scope, userId)

const val ACCOUNT_LIFECYCLE_SCOPE = "account_lifecycle"

/** Serialize all user data mutations with account wipe/sweep for the current transaction. */
fun Connection.lockAccountLifecycle(userId: String) = lockQuota(ACCOUNT_LIFECYCLE_SCOPE, userId)

/** Acquire the per-user lifecycle lock and reject writes once account deletion has started. */
fun Connection.lockActiveAccountLifecycle(userId: String) {
    lockAccountLifecycle(userId)
    val deleted = query(
        "SELECT 1 FROM pending_account_deletions WHERE user_id = \$1 AND clerk_deleted = TRUE LIMIT 1",
        userId,
    ).isNotEmpty()
    if (deleted) throw ApiException(HttpStatusCode.Unauthorized, "unauthorized", "account deleted")
}

/** Lock an active board row to serialize lane/card/tag quota checks and restore with board deletion. */
fun Connection.lockActiveBoard(boardId: String, uid: String) {
    val rows = query(
        "SELECT 1 FROM boards WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL FOR UPDATE",
        boardId, uid,
    )
    if (rows.isEmpty()) throw ApiException.notFound()
}

/** Lock parent active board then active card row to avoid boards/cards lock-order inversions. */
fun Connection.lockActiveCard(cardId: String, uid: String): String {
    val boardId = fetchCardBoardId(this, cardId, uid) ?: throw ApiException.notFound()
    lockActiveBoard(boardId, uid)
    val rows = query(
        "SELECT 1 FROM cards c " +
            "JOIN lanes l ON l.id = c.lane_id AND l.user_id = c.user_id " +
            "WHERE c.id = \$1::uuid AND c.board_id = \$2::uuid AND c.user_id = \$3 " +
            "AND c.deleted_at IS NULL AND l.deleted_at IS NULL FOR UPDATE OF c",
        cardId, boardId, uid,
    )
    if (rows.isEmpty()) throw ApiException.notFound()
    return boardId
}

/** Lock parent active board then active lane row for lane/card mutations. */
fun Connection.lockActiveLane(laneId: String, uid: String): String {
    val boardId = fetchLaneBoardId(this, laneId, uid) ?: throw ApiException.notFound()
    lockActiveBoard(boardId, uid)
    val rows = query(
        "SELECT board_id::text AS board_id FROM lanes " +
            "WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL FOR UPDATE",
        laneId, uid,
    )
    return rows.firstOrNull()?.str("board_id") ?: throw ApiException.notFound()
}

/** Lock parent active tag board then active tag row for tag mutations. */
fun Connection.lockActiveTagBoard(tagId: String, uid: String): String {
    val boardId = query(
        "SELECT board_id::text AS board_id FROM tags " +
            "WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
        tagId, uid,
    ).firstOrNull()?.str("board_id") ?: throw ApiException.notFound()
    lockActiveBoard(boardId, uid)
    val rows = query(
        "SELECT 1 FROM tags WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL FOR UPDATE",
        tagId, uid,
    )
    if (rows.isEmpty()) throw ApiException.notFound()
    return boardId
}

/** Lock parent active board for checklist item mutations and return it. */
fun Connection.lockChecklistItemBoard(itemId: String, uid: String): String {
    val boardId = query(
        "SELECT c.board_id::text AS board_id FROM checklist_items ci " +
            "JOIN cards c ON c.id = ci.card_id AND c.user_id = ci.user_id " +
            "WHERE ci.id = \$1::uuid AND ci.user_id = \$2 AND ci.deleted_at IS NULL AND c.deleted_at IS NULL",
        itemId, uid,
    ).firstOrNull()?.str("board_id") ?: throw ApiException.notFound()
    lockActiveBoard(boardId, uid)
    return boardId
}

/** Lock parent active board for reminder mutations and return it. */
fun Connection.lockActiveReminderBoard(reminderId: String, uid: String): String {
    val boardId = query(
        "SELECT c.board_id::text AS board_id FROM reminders r " +
            "JOIN cards c ON c.id = r.card_id AND c.user_id = r.user_id " +
            "WHERE r.id = \$1::uuid AND r.user_id = \$2 AND r.deleted_at IS NULL AND c.deleted_at IS NULL",
        reminderId, uid,
    ).firstOrNull()?.str("board_id") ?: throw ApiException.notFound()
    lockActiveBoard(boardId, uid)
    return boardId
}

/** Enforce the per-user reminder cap (non-deleted rows, including dismissed) across creates, imports, and board restores. */
fun ensureUserReminderQuota(conn: Connection, uid: String, incomingCount: Int = 1) {
    if (incomingCount <= 0) return
    val userCnt = conn.query(
        "SELECT COUNT(*)::bigint AS cnt FROM reminders WHERE user_id = \$1 AND deleted_at IS NULL",
        uid,
    ).first().long("cnt")
    if (userCnt + incomingCount > Limits.MAX_REMINDERS_PER_USER) {
        throw ApiException.quotaExceeded("maximum of ${Limits.MAX_REMINDERS_PER_USER} reminders per user reached")
    }
}

/** Validates that an existing row supports an idempotent create replay and returns it. */
fun ensureIdempotentReplay(existing: Row?, uid: String): Row {
    if (existing == null || existing.str("user_id") != uid) {
        throw ApiException.conflict("identifier already owned by another account")
    }
    if (existing.strOrNull("deleted_at") != null) {
        throw ApiException.conflict("identifier already refers to a deleted resource")
    }
    return existing
}

fun Connection.boardSyncRev(boardId: String, uid: String): Long? =
    query(
        "SELECT sync_rev FROM boards WHERE id = \$1::uuid AND user_id = \$2",
        boardId, uid,
    ).firstOrNull()?.long("sync_rev")

/** Publishes a post-commit invalidation event with the board's current sync revision. */
suspend fun publishBoardEvent(
    db: Db,
    events: EventPublisher,
    uid: String,
    boardId: String,
    entity: String,
    op: String = "upsert",
    entityId: String? = null,
    payload: JsonObject? = null,
) {
    val rev = db.read { conn -> conn.boardSyncRev(boardId, uid) }
    events.publishEvent(
        uid,
        InvalidationEvent(
            boardId = boardId,
            entity = entity,
            entityId = entityId,
            op = op,
            rev = rev,
            updatedAt = UtcTime.nowUtcIso(),
            payload = payload,
        ),
    )
}

fun ensureBoardExists(conn: Connection, boardId: String, uid: String) {
    val rows = conn.query(
        "SELECT 1 FROM boards WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
        boardId, uid,
    )
    if (rows.isEmpty()) throw ApiException.notFound()
}

fun fetchLaneBoardId(conn: Connection, laneId: String, uid: String): String? {
    val rows = conn.query(
        "SELECT board_id::text AS board_id FROM lanes WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
        laneId, uid,
    )
    return rows.firstOrNull()?.str("board_id")
}

fun fetchCardBoardId(conn: Connection, cardId: String, uid: String): String? {
    val rows = conn.query(
        "SELECT board_id::text AS board_id FROM cards WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL",
        cardId, uid,
    )
    return rows.firstOrNull()?.str("board_id")
}

fun lookupRank(conn: Connection, table: String, id: String?, uid: String, parentId: String? = null): String? {
    if (id.isNullOrEmpty()) return null
    if (!UuidV7.isValid(id)) {
        throw ApiException(HttpStatusCode.BadRequest, "invalid_rank_order", "invalid neighbor UUID")
    }
    val sql: String
    if (!parentId.isNullOrEmpty()) {
        sql = when (table) {
            "lanes" -> "SELECT position FROM lanes WHERE id = \$1::uuid AND board_id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL"
            "cards" -> "SELECT position FROM cards WHERE id = \$1::uuid AND lane_id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL"
            "checklist_items" -> "SELECT position FROM checklist_items WHERE id = \$1::uuid AND card_id = \$2::uuid AND user_id = \$3 AND deleted_at IS NULL"
            else -> error("bad rank table")
        }
    } else {
        sql = when (table) {
            "lanes" -> "SELECT position FROM lanes WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL"
            "cards" -> "SELECT position FROM cards WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL"
            "checklist_items" -> "SELECT position FROM checklist_items WHERE id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL"
            else -> error("bad rank table")
        }
    }
    val rows = if (!parentId.isNullOrEmpty()) conn.query(sql, id, parentId, uid) else conn.query(sql, id, uid)
    val row = rows.firstOrNull()
        ?: throw ApiException(HttpStatusCode.NotFound, "invalid_rank_order", "resource not found")
    return row.str("position")
}

fun Connection.nextRankAfter(
    table: String,
    parentId: String,
    uid: String,
    archivedFilter: Boolean = true,
): String {
    val sql = when (table) {
        "lanes" ->
            "SELECT position FROM lanes WHERE board_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL ORDER BY position DESC LIMIT 1"
        "cards" -> if (archivedFilter) {
            "SELECT position FROM cards WHERE lane_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL AND is_archived = FALSE ORDER BY position DESC LIMIT 1"
        } else {
            "SELECT position FROM cards WHERE lane_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL ORDER BY position DESC LIMIT 1"
        }
        "checklist_items" ->
            "SELECT position FROM checklist_items WHERE card_id = \$1::uuid AND user_id = \$2 AND deleted_at IS NULL ORDER BY position DESC LIMIT 1"
        else -> error("bad rank table")
    }
    val prev = query(sql, parentId, uid).firstOrNull()?.str("position")
    return rankBetween(prev, null)
}
