package com.vabotham.shared.data

import com.vabotham.core.AgendaResponse
import com.vabotham.core.ApiErrorEnvelope
import com.vabotham.core.Board
import com.vabotham.core.BoardChanges
import com.vabotham.core.BoardDetail
import com.vabotham.core.BoardPatch
import com.vabotham.core.BoardTemplate
import com.vabotham.core.Card
import com.vabotham.core.CardPatch
import com.vabotham.core.CardView
import com.vabotham.core.DuplicateCardRequest
import com.vabotham.core.ChecklistItem
import com.vabotham.core.ChecklistPatch
import com.vabotham.core.InvalidationEvent
import com.vabotham.core.KntException
import com.vabotham.core.VaboThamJson
import com.vabotham.core.Lane
import com.vabotham.core.LaneDeleteMode
import com.vabotham.core.LanePatch
import com.vabotham.core.FocusCardItem
import com.vabotham.core.FocusSession
import com.vabotham.core.FocusStats
import com.vabotham.core.Page
import com.vabotham.core.PatchOpt
import com.vabotham.core.Reminder
import com.vabotham.core.ReminderKind
import com.vabotham.core.ReminderRepeat
import com.vabotham.core.Tag
import com.vabotham.core.TagPatch
import com.vabotham.core.TelemetryErrorEvent
import com.vabotham.core.TelemetryErrorsRequest
import com.vabotham.core.UuidV7
import com.vabotham.core.platformNowMillis
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import io.ktor.utils.io.readLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.coroutines.coroutineContext

sealed interface SseMessage {
    data object Connected : SseMessage
    data class Event(
        val boardId: String,
        val entity: String,
        val entityId: String? = null,
        val op: String = "upsert",
        val rev: Long? = null,
    ) : SseMessage
}

/**
 * Ktor Client REST + reconnecting SSE client against the Ktor backend.
 * - Single-flight JWT refresh via Mutex on 401.
 * - Client-generated UUIDv7 idempotency on every POST create route.
 * - Clean CancellationException propagation and stream cancellation on collector cancel.
 */
class RemoteApiClient(
    private val baseUrl: String,
    private val tokenProvider: TokenProvider,
    private val httpClient: HttpClient = createPlatformHttpClient(false),
    private val sseClient: HttpClient = createPlatformHttpClient(true),
    private val clientPlatform: String = "unknown",
    private val appVersion: String = "0.1.0",
    private val acceptLanguageProvider: () -> String = { "" },
    private val sseTransport: SseTransport? = null,
) : BoardRepository {

    private val tokenMutex = Mutex()
    @kotlin.concurrent.Volatile
    private var cachedToken: String? = null
    private val _isOffline = MutableStateFlow(false)
    override val isOffline: StateFlow<Boolean> = _isOffline.asStateFlow()
    private val _lastSyncedAt = MutableStateFlow(0L)
    override val lastSyncedAt: StateFlow<Long> = _lastSyncedAt.asStateFlow()

    private suspend fun getJwt(forceRefresh: Boolean = false, staleToken: String? = null): String? {
        if (!forceRefresh) {
            val token = tokenProvider.getToken(forceRefresh = false, staleToken = staleToken)
            if (token != null) cachedToken = token
            return token
        }
        return tokenMutex.withLock {
            val current = cachedToken
            if (staleToken != null && !current.isNullOrBlank() && current != staleToken) return@withLock current
            tokenProvider.getToken(forceRefresh = true, staleToken = staleToken)?.also { cachedToken = it }
        }
    }

    override fun clearTokenCache() {
        cachedToken = null
        _lastSyncedAt.value = 0L
        tokenProvider.clearTokenCache()
    }

    private suspend fun request(
        method: HttpMethod,
        path: String,
        body: JsonElement? = null,
        idempotencyKey: String? = null,
        requestTimeoutMs: Long? = null,
    ): String {
        var token = getJwt() ?: throw KntException("unauthorized", "Sign in required to reach cloud workspace.")
        val requestId = UuidV7.generate()
        for (attempt in 0..1) {
            try {
                val response = httpClient.request("$baseUrl$path") {
                    this.method = method
                    header(HttpHeaders.Authorization, "Bearer $token")
                    header("X-Request-Id", requestId)
                    header("X-Client-Platform", clientPlatform)
                    header("X-App-Version", appVersion)
                    header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                    val acceptLanguage = acceptLanguageProvider().trim()
                    if (acceptLanguage.isNotEmpty()) header(HttpHeaders.AcceptLanguage, acceptLanguage)
                    if (!idempotencyKey.isNullOrBlank()) header("Idempotency-Key", idempotencyKey)
                    if (requestTimeoutMs != null) {
                        timeout {
                            requestTimeoutMillis = requestTimeoutMs
                            socketTimeoutMillis = requestTimeoutMs
                        }
                    }
                    if (body != null) {
                        contentType(ContentType.Application.Json)
                        setBody(body.toString())
                    } else if (method == HttpMethod.Post || method == HttpMethod.Patch) {
                        contentType(ContentType.Application.Json)
                        setBody("{}")
                    }
                }
                val status = response.status.value
                val text = response.bodyAsText()
                _isOffline.value = false
                if (response.status.isSuccess()) {
                    _lastSyncedAt.value = platformNowMillis()
                    return text
                }
                if (status == 401 && attempt == 0) {
                    val refreshed = getJwt(forceRefresh = true, staleToken = token)
                    if (!refreshed.isNullOrBlank() && refreshed != token) {
                        token = refreshed
                        continue
                    }
                }
                val err = try {
                    val envelope = VaboThamJson.decodeFromString<ApiErrorEnvelope>(text)
                    KntException(envelope.error.code, envelope.error.message)
                } catch (_: Exception) {
                    KntException("http_$status", "Request failed ($status).")
                }
                throw err
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: KntException) {
                throw e
            } catch (_: Throwable) {
                _isOffline.value = true
                throw KntException("network", "Offline — cannot reach server.")
            }
        }
        throw KntException("unauthorized", "Session expired. Please sign in again.")
    }

    /** Reconnecting SSE stream listening to GET /events with exponential backoff & cancel cleanup. */
    override fun observeEvents(): Flow<SseMessage> = flow {
        var backoffMs = 1_000L
        val completionHandle = coroutineContext[Job]?.invokeOnCompletion { }
        suspend fun emitSseLine(line: String) {
            if (!line.startsWith("data:")) return
            val raw = line.removePrefix("data:").trim()
            if (!raw.startsWith("{")) return
            try {
                val ev = VaboThamJson.decodeFromString<InvalidationEvent>(raw)
                emit(
                    SseMessage.Event(
                        boardId = ev.boardId.orEmpty(),
                        entity = ev.entity,
                        entityId = ev.entityId,
                        op = ev.op ?: "upsert",
                        rev = ev.rev,
                    ),
                )
            } catch (_: Exception) {
            }
        }
        try {
            while (coroutineContext.isActive) {
                val token = getJwt()
                if (token.isNullOrBlank()) {
                    delay(2_000L)
                    continue
                }
                coroutineContext.ensureActive()
                try {
                    val status: Int
                    val transport = sseTransport
                    if (transport != null) {
                        status = transport.streamLines(
                            url = "$baseUrl/events",
                            token = token,
                            clientPlatform = clientPlatform,
                            appVersion = appVersion,
                            acceptLanguage = acceptLanguageProvider().trim(),
                            onConnected = {
                                _isOffline.value = false
                                backoffMs = 1_000L
                                _lastSyncedAt.value = platformNowMillis()
                                emit(SseMessage.Connected)
                            },
                            onLine = { line -> emitSseLine(line) },
                        )
                    } else {
                        status = sseClient.prepareGet("$baseUrl/events") {
                            header(HttpHeaders.Authorization, "Bearer $token")
                            header("X-Client-Platform", clientPlatform)
                            header("X-App-Version", appVersion)
                            header(HttpHeaders.Accept, "text/event-stream")
                            header(HttpHeaders.CacheControl, "no-cache")
                        }.execute { response ->
                            val responseStatus = response.status.value
                            if (responseStatus !in 200..299) {
                                responseStatus
                            } else {
                                _isOffline.value = false
                                backoffMs = 1_000L
                                _lastSyncedAt.value = platformNowMillis()
                                emit(SseMessage.Connected)
                                val channel = response.bodyAsChannel()
                                while (coroutineContext.isActive) {
                                    val line = channel.readLine() ?: break
                                    emitSseLine(line)
                                }
                                responseStatus
                            }
                        }
                    }
                    if (status !in 200..299) {
                        if (status == 401) getJwt(forceRefresh = true, staleToken = token)
                        _isOffline.value = false
                        throw SseHttpException(status)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: SseHttpException) {
                } catch (_: Throwable) {
                    if (coroutineContext.isActive) _isOffline.value = true
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
            }
        } finally {
            completionHandle?.dispose()
        }
    }.flowOn(Dispatchers.Default)

    private class SseHttpException(val code: Int) : RuntimeException("SSE HTTP $code")

    private inline fun <reified T> parse(raw: String): T = try {
        VaboThamJson.decodeFromString(raw)
    } catch (_: Exception) {
        throw KntException("bad_response", "Invalid server response.")
    }

    // ── Boards ───────────────────────────────────────────────────────────────

    override suspend fun listBoards(): List<Board> = parse<Page<Board>>(request(HttpMethod.Get, "/boards?limit=200")).items

    override suspend fun getAgenda(
        fromIso: String?,
        toIso: String?,
        tzOffsetMinutes: Int,
    ): AgendaResponse {
        val params = buildList {
            if (!fromIso.isNullOrBlank()) add("from=${fromIso.encodeURLParameter()}")
            if (!toIso.isNullOrBlank()) add("to=${toIso.encodeURLParameter()}")
            add("tz_offset_minutes=$tzOffsetMinutes")
        }.joinToString("&")
        return parse(request(HttpMethod.Get, "/agenda?$params"))
    }

    override suspend fun createBoard(
        name: String,
        template: BoardTemplate,
        themeAccent: String?,
        includeSampleCards: Boolean,
        prefixMode: String,
        iconKind: String?,
        iconValue: String?,
        backgroundPreset: String,
        description: String,
    ): BoardDetail {
        val id = UuidV7.generate()
        val body = buildJsonObject {
            put("id", id)
            put("name", name)
            if (description.isNotEmpty()) put("description", description)
            put("template", template.dbStr)
            put("include_sample_cards", includeSampleCards)
            put("background_preset", backgroundPreset)
            if (!themeAccent.isNullOrBlank()) put("theme_accent", themeAccent)
            putBoardPrefix(prefixMode, iconKind, iconValue)
        }
        return parse(request(HttpMethod.Post, "/boards", body, idempotencyKey = id))
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putBoardPrefix(
        prefixMode: String,
        iconKind: String?,
        iconValue: String?,
    ) {
        if (prefixMode != "color" || !iconKind.isNullOrBlank() || !iconValue.isNullOrBlank()) {
            put("prefix_mode", prefixMode)
            if (!iconKind.isNullOrBlank()) put("icon_kind", iconKind)
            if (!iconValue.isNullOrBlank()) put("icon_value", iconValue)
        }
    }

    override suspend fun importTrelloBoard(
        name: String,
        themeAccent: String?,
        includeArchived: Boolean,
        trelloBoardJson: String,
        prefixMode: String,
        iconKind: String?,
        iconValue: String?,
        description: String,
        backgroundPreset: String,
    ): BoardDetail {
        val trelloObj = try {
            VaboThamJson.parseToJsonElement(trelloBoardJson)
        } catch (_: Exception) {
            throw KntException("bad_request", "Invalid Trello export JSON.")
        }
        val id = UuidV7.generate()
        val body = buildJsonObject {
            put("id", id)
            put("name", name)
            put("description", description)
            put("include_archived", includeArchived)
            put("background_preset", backgroundPreset)
            if (!themeAccent.isNullOrBlank()) put("theme_accent", themeAccent)
            putBoardPrefix(prefixMode, iconKind, iconValue)
            put("trello_board", trelloObj)
        }
        return parse(request(HttpMethod.Post, "/import/trello", body, idempotencyKey = id))
    }

    override suspend fun getBoard(boardId: String): BoardDetail = parse(request(HttpMethod.Get, "/boards/$boardId"))

    override suspend fun updateBoard(boardId: String, patch: BoardPatch): Board {
        val body = buildJsonObject {
            patch.name?.let { put("name", it) }
            patch.description?.let { put("description", it) }
            patch.backgroundPreset?.let { put("background_preset", it) }
            when (val a = patch.themeAccent) {
                PatchOpt.Unset -> Unit
                PatchOpt.Clear -> put("theme_accent", JsonNull)
                is PatchOpt.Set -> put("theme_accent", a.value)
            }
            when (val p = patch.prefixMode) {
                PatchOpt.Unset -> Unit
                PatchOpt.Clear -> put("prefix_mode", "color")
                is PatchOpt.Set -> put("prefix_mode", p.value)
            }
            when (val k = patch.iconKind) {
                PatchOpt.Unset -> Unit
                PatchOpt.Clear -> put("icon_kind", JsonNull)
                is PatchOpt.Set -> put("icon_kind", k.value)
            }
            when (val v = patch.iconValue) {
                PatchOpt.Unset -> Unit
                PatchOpt.Clear -> put("icon_value", JsonNull)
                is PatchOpt.Set -> put("icon_value", v.value)
            }
        }
        return parse(request(HttpMethod.Patch, "/boards/$boardId", body))
    }

    override suspend fun deleteBoard(boardId: String) {
        request(HttpMethod.Delete, "/boards/$boardId")
    }

    override suspend fun restoreBoard(boardId: String): Board =
        parse(request(HttpMethod.Post, "/boards/$boardId/restore"))

    // ── Lanes ────────────────────────────────────────────────────────────────

    override suspend fun createLane(
        boardId: String,
        name: String,
        accentColor: String?,
        wipLimit: Int?,
        isDone: Boolean,
        prefixMode: String,
        iconKind: String?,
        iconValue: String?,
    ): Lane {
        val id = UuidV7.generate()
        val body = buildJsonObject {
            put("id", id)
            put("name", name)
            if (!accentColor.isNullOrBlank()) put("accent_color", accentColor)
            if (wipLimit != null && wipLimit > 0) put("wip_limit", wipLimit)
            put("is_done", isDone)
            put("prefix_mode", prefixMode)
            if (prefixMode == "icon") {
                iconKind?.let { put("icon_kind", it) }
                iconValue?.let { put("icon_value", it) }
            }
        }
        return parse(request(HttpMethod.Post, "/boards/$boardId/lanes", body, idempotencyKey = id))
    }

    override suspend fun updateLane(laneId: String, patch: LanePatch): Lane {
        val body = buildJsonObject {
            patch.name?.let { put("name", it) }
            when (val a = patch.accentColor) {
                PatchOpt.Unset -> Unit
                PatchOpt.Clear -> put("accent_color", JsonNull)
                is PatchOpt.Set -> put("accent_color", a.value)
            }
            when (val w = patch.wipLimit) {
                PatchOpt.Unset -> Unit
                PatchOpt.Clear -> put("wip_limit", JsonNull)
                is PatchOpt.Set -> put("wip_limit", w.value)
            }
            patch.isCollapsed?.let { put("is_collapsed", it) }
            patch.isDone?.let { put("is_done", it) }
            when (val mode = patch.prefixMode) {
                PatchOpt.Unset -> Unit
                PatchOpt.Clear -> Unit
                is PatchOpt.Set -> put("prefix_mode", mode.value)
            }
            when (val kind = patch.iconKind) {
                PatchOpt.Unset -> Unit
                PatchOpt.Clear -> put("icon_kind", JsonNull)
                is PatchOpt.Set -> put("icon_kind", kind.value)
            }
            when (val value = patch.iconValue) {
                PatchOpt.Unset -> Unit
                PatchOpt.Clear -> put("icon_value", JsonNull)
                is PatchOpt.Set -> put("icon_value", value.value)
            }
        }
        return parse(request(HttpMethod.Patch, "/lanes/$laneId", body))
    }

    override suspend fun reorderLane(laneId: String, beforeId: String?, afterId: String?): Lane {
        val body = buildJsonObject {
            put("before_id", beforeId?.let(::JsonPrimitive) ?: JsonNull)
            put("after_id", afterId?.let(::JsonPrimitive) ?: JsonNull)
        }
        return parse(request(HttpMethod.Post, "/lanes/$laneId/reorder", body))
    }

    override suspend fun deleteLane(laneId: String, mode: LaneDeleteMode, targetLaneId: String?) {
        val body = buildJsonObject {
            put("mode", if (mode == LaneDeleteMode.MoveCardsTo) "move_cards_to" else "delete_cards")
            if (mode == LaneDeleteMode.MoveCardsTo && targetLaneId != null) put("target_lane_id", targetLaneId)
        }
        request(HttpMethod.Delete, "/lanes/$laneId", body)
    }

    override suspend fun restoreLane(laneId: String): Lane =
        parse(request(HttpMethod.Post, "/lanes/$laneId/restore"))

    // ── Cards ────────────────────────────────────────────────────────────────

    override suspend fun listArchivedCards(boardId: String): List<CardView> =
        listArchivedCardsPage(boardId, cursor = null, limit = 200).items

    override suspend fun listArchivedCardsPage(
        boardId: String,
        cursor: String?,
        limit: Int,
    ): Page<CardView> {
        val clamped = limit.coerceIn(1, 200)
        val query = buildString {
            append("/boards/")
            append(boardId)
            append("/archived?limit=")
            append(clamped)
            if (!cursor.isNullOrBlank()) {
                append("&cursor=")
                append(cursor)
            }
        }
        return parse(request(HttpMethod.Get, query))
    }

    override suspend fun createCard(laneId: String, title: String, insertTop: Boolean, id: String?): CardView {
        val cardId = id ?: UuidV7.generate()
        val body = buildJsonObject {
            put("id", cardId)
            put("title", title)
            put("edge", if (insertTop) "top" else "bottom")
        }
        return parse(request(HttpMethod.Post, "/lanes/$laneId/cards", body, idempotencyKey = cardId))
    }

    override suspend fun getCard(cardId: String): CardView? = try {
        parse(request(HttpMethod.Get, "/cards/$cardId"))
    } catch (err: KntException) {
        if (err.code == "not_found" || err.code == "http_404") null else throw err
    }

    override suspend fun updateCard(cardId: String, patch: CardPatch): CardView {
        val body = buildJsonObject {
            patch.title?.let { put("title", it) }
            patch.descriptionMd?.let { put("description_md", it) }
            when (val d = patch.dueAt) {
                PatchOpt.Unset -> Unit
                PatchOpt.Clear -> put("due_at", JsonNull)
                is PatchOpt.Set -> put("due_at", d.value)
            }
            patch.isArchived?.let { put("is_archived", it) }
            patch.isTemplate?.let { put("is_template", it) }
            patch.tagIds?.let { ids -> put("tag_ids", JsonArray(ids.map(::JsonPrimitive))) }
        }
        return parse(request(HttpMethod.Patch, "/cards/$cardId", body))
    }

    override suspend fun duplicateCard(sourceCardId: String, request: DuplicateCardRequest): CardView {
        val body = buildJsonObject {
            request.id?.let { put("id", it) }
            request.title?.let { put("title", it) }
            request.targetLaneId?.let { put("target_lane_id", it) }
            put("include_description", request.includeDescription)
            put("include_tags", request.includeTags)
            put("include_checklists", request.includeChecklists)
            put("keep_checklist_state", request.keepChecklistState)
            request.dueAt?.let { put("due_at", it) }
        }
        return parse(request(HttpMethod.Post, "/cards/$sourceCardId/duplicate", body, idempotencyKey = request.id))
    }

    override suspend fun moveCard(
        cardId: String,
        targetLaneId: String,
        beforeId: String?,
        afterId: String?,
    ): Card {
        val body = buildJsonObject {
            put("target_lane_id", targetLaneId)
            put("before_id", beforeId?.let(::JsonPrimitive) ?: JsonNull)
            put("after_id", afterId?.let(::JsonPrimitive) ?: JsonNull)
        }
        return parse(request(HttpMethod.Post, "/cards/$cardId/move", body))
    }

    override suspend fun deleteCard(cardId: String) {
        request(HttpMethod.Delete, "/cards/$cardId")
    }

    override suspend fun restoreCard(cardId: String): Card =
        parse(request(HttpMethod.Post, "/cards/$cardId/restore"))

    // ── Checklists ───────────────────────────────────────────────────────────

    override suspend fun createChecklistItem(cardId: String, text: String): ChecklistItem {
        val id = UuidV7.generate()
        val body = buildJsonObject {
            put("id", id)
            put("text", text)
        }
        return parse(request(HttpMethod.Post, "/cards/$cardId/checklists", body, idempotencyKey = id))
    }

    override suspend fun updateChecklistItem(itemId: String, patch: ChecklistPatch): ChecklistItem {
        val body = buildJsonObject {
            patch.text?.let { put("text", it) }
            patch.isDone?.let { put("is_done", it) }
        }
        return parse(request(HttpMethod.Patch, "/checklists/$itemId", body))
    }

    override suspend fun reorderChecklistItem(itemId: String, beforeId: String?, afterId: String?): ChecklistItem {
        val body = buildJsonObject {
            put("before_id", beforeId?.let(::JsonPrimitive) ?: JsonNull)
            put("after_id", afterId?.let(::JsonPrimitive) ?: JsonNull)
        }
        return parse(request(HttpMethod.Post, "/checklists/$itemId/reorder", body))
    }

    override suspend fun deleteChecklistItem(itemId: String) {
        request(HttpMethod.Delete, "/checklists/$itemId")
    }

    // ── Tags ─────────────────────────────────────────────────────────────────

    override suspend fun listTags(boardId: String): List<Tag> =
        parse(request(HttpMethod.Get, "/boards/$boardId/tags"))

    override suspend fun createTag(boardId: String, name: String, color: String): Tag {
        val id = UuidV7.generate()
        val body = buildJsonObject {
            put("id", id)
            put("name", name)
            put("color", color)
        }
        return parse(request(HttpMethod.Post, "/boards/$boardId/tags", body, idempotencyKey = id))
    }

    override suspend fun updateTag(tagId: String, patch: TagPatch): Tag {
        val body = buildJsonObject {
            patch.name?.let { put("name", it) }
            patch.color?.let { put("color", it) }
        }
        return parse(request(HttpMethod.Patch, "/tags/$tagId", body))
    }

    override suspend fun deleteTag(tagId: String) {
        request(HttpMethod.Delete, "/tags/$tagId")
    }

    // ── Reminders ────────────────────────────────────────────────────────────

    override suspend fun listActiveReminders(): List<Reminder> = parse(request(HttpMethod.Get, "/reminders"))

    override suspend fun listCardReminders(cardId: String): List<Reminder> =
        parse(request(HttpMethod.Get, "/cards/$cardId/reminders"))

    override suspend fun createReminder(
        cardId: String,
        kind: ReminderKind,
        triggerAtUtc: String,
        repeatRule: ReminderRepeat,
        tzOffsetMinutes: Int,
        repeatAnchorDay: Int?,
    ): Reminder {
        val id = UuidV7.generate()
        val body = buildJsonObject {
            put("id", id)
            put("kind", kind.dbStr)
            put("trigger_at", triggerAtUtc)
            put("repeat_rule", repeatRule.dbStr)
            put("tz_offset_minutes", tzOffsetMinutes)
            if (repeatAnchorDay != null) put("repeat_anchor_day", repeatAnchorDay)
        }
        return parse(request(HttpMethod.Post, "/cards/$cardId/reminders", body, idempotencyKey = id))
    }

    override suspend fun snoozeReminder(reminderId: String, snoozedUntilUtc: String): Reminder =
        parse(
            request(
                HttpMethod.Post,
                "/reminders/$reminderId/snooze",
                buildJsonObject { put("snoozed_until", snoozedUntilUtc) },
            ),
        )

    override suspend fun fireReminder(reminderId: String): Reminder =
        parse(request(HttpMethod.Post, "/reminders/$reminderId/fire"))

    override suspend fun dismissReminder(reminderId: String): Reminder =
        parse(request(HttpMethod.Post, "/reminders/$reminderId/dismiss"))

    override suspend fun deleteReminder(reminderId: String) {
        request(HttpMethod.Delete, "/reminders/$reminderId")
    }

    // ── Delta changes, focus sessions/stats, telemetry & feedback ──

    override suspend fun getBoardChanges(boardId: String, since: Long): BoardChanges? = try {
        parse(request(HttpMethod.Get, "/boards/$boardId/changes?since=$since"))
    } catch (err: KntException) {
        if (err.code == "not_found" || err.code == "http_404") null else throw err
    }

    override suspend fun listFocusCards(
        boardId: String?,
        cursor: String?,
        limit: Int,
    ): Page<FocusCardItem> {
        val clamped = limit.coerceIn(1, 200)
        val query = buildString {
            append("/focus-cards?limit=")
            append(clamped)
            if (!boardId.isNullOrBlank()) {
                append("&board_id=")
                append(boardId)
            }
            if (!cursor.isNullOrBlank()) {
                append("&cursor=")
                append(cursor)
            }
        }
        return parse(request(HttpMethod.Get, query))
    }

    override suspend fun createFocusSession(session: FocusSession): FocusSession {
        val body = buildJsonObject {
            put("id", session.id)
            put("started_at", session.startedAt)
            put("ended_at", session.endedAt)
            put("planned_seconds", session.plannedSeconds)
            put("focused_seconds", session.focusedSeconds)
            put("status", session.status)
        }
        return parse(request(HttpMethod.Post, "/cards/${session.cardId}/focus-sessions", body, idempotencyKey = session.id))
    }

    override suspend fun listFocusSessions(
        boardId: String?,
        cursor: String?,
        limit: Int,
    ): Page<FocusSession> {
        val clamped = limit.coerceIn(1, 200)
        val query = buildString {
            append("/focus-sessions?limit=")
            append(clamped)
            if (!boardId.isNullOrBlank()) {
                append("&board_id=")
                append(boardId)
            }
            if (!cursor.isNullOrBlank()) {
                append("&cursor=")
                append(cursor)
            }
        }
        return parse(request(HttpMethod.Get, query))
    }

    override suspend fun deleteFocusSession(sessionId: String) {
        request(HttpMethod.Delete, "/focus-sessions/$sessionId")
    }

    override suspend fun getFocusStats(
        boardId: String?,
        fromUtc: String,
        toUtc: String,
        tzOffsetMinutes: Int,
        heatmapYear: Int?,
    ): FocusStats {
        val query = buildString {
            append("/focus-stats?from=")
            append(fromUtc)
            append("&to=")
            append(toUtc)
            append("&tz_offset_minutes=")
            append(tzOffsetMinutes)
            if (!boardId.isNullOrBlank()) {
                append("&board_id=")
                append(boardId)
            }
            if (heatmapYear != null) {
                append("&heatmap_year=")
                append(heatmapYear)
            }
        }
        return parse(request(HttpMethod.Get, query))
    }

    override suspend fun sendTelemetryErrors(events: List<TelemetryErrorEvent>) {
        if (events.isEmpty()) return
        val body = VaboThamJson.encodeToJsonElement(
            TelemetryErrorsRequest.serializer(),
            TelemetryErrorsRequest(events),
        )
        request(HttpMethod.Post, "/telemetry/errors", body)
    }

    override suspend fun sendFeedback(
        category: String,
        message: String,
        includeDiagnostics: Boolean,
        diagnostics: String,
    ) {
        val body = buildJsonObject {
            put("category", category)
            put("message", message)
            put("include_diagnostics", includeDiagnostics)
            if (includeDiagnostics && diagnostics.isNotEmpty()) put("diagnostics", diagnostics)
        }
        request(HttpMethod.Post, "/feedback", body)
    }

    override suspend fun exportData(): String =
        request(HttpMethod.Get, "/me/export", requestTimeoutMs = EXPORT_REQUEST_TIMEOUT_MS)

    override suspend fun deleteAccount() {
        request(HttpMethod.Delete, "/me")
    }

    private companion object {
        const val EXPORT_REQUEST_TIMEOUT_MS = 180_000L
    }
}
