package com.vabotham.shared

import com.vabotham.core.AgendaCard
import com.vabotham.core.AgendaResponse
import com.vabotham.core.Board
import com.vabotham.core.BoardChanges
import com.vabotham.core.BoardDetail
import com.vabotham.core.BoardPatch
import com.vabotham.core.BoardTemplate
import com.vabotham.core.Card
import com.vabotham.core.CardPatch
import com.vabotham.core.CardView
import com.vabotham.core.ChecklistItem
import com.vabotham.core.ChecklistPatch
import com.vabotham.core.FocusCardItem
import com.vabotham.core.FocusSession
import com.vabotham.core.KntException
import com.vabotham.core.FocusState
import com.vabotham.core.FocusStats
import com.vabotham.core.Lane
import com.vabotham.core.LaneDeleteMode
import com.vabotham.core.LanePatch
import com.vabotham.core.LexoRank
import com.vabotham.core.Page
import com.vabotham.core.PatchOpt
import com.vabotham.core.Reminder
import com.vabotham.core.ReminderKind
import com.vabotham.core.ReminderRepeat
import com.vabotham.core.Tag
import com.vabotham.core.TagPatch
import com.vabotham.core.UtcTime
import com.vabotham.shared.data.BoardRepository
import com.vabotham.shared.data.InMemoryWorkspaceCache
import com.vabotham.shared.data.SseMessage
import com.vabotham.shared.state.BoardController
import com.vabotham.shared.state.UiMessage
import com.vabotham.shared.state.UiMessageKey
import com.vabotham.shared.state.uiMessage
import com.vabotham.shared.state.PlatformHooks
import com.vabotham.shared.state.WorkspaceViewState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BoardControllerTest {
    private val now = UtcTime.nowUtcIso()

    private fun board() = Board(
        id = "b1",
        name = "Board",
        template = BoardTemplate.ClassicKanban,
        createdAt = now,
        updatedAt = now,
    )

    private fun lane(id: String, position: String, isDone: Boolean = false) = Lane(
        id = id,
        boardId = "b1",
        name = id,
        position = position,
        isDone = isDone,
        createdAt = now,
        updatedAt = now,
    )

    private fun card(id: String, laneId: String, position: String, dueAt: String? = null) = Card(
        id = id,
        boardId = "b1",
        laneId = laneId,
        title = id,
        position = position,
        dueAt = dueAt,
        createdAt = now,
        updatedAt = now,
    )

    private fun reminder(id: String, cardId: String, triggerAt: String) = Reminder(
        id = id,
        cardId = cardId,
        cardTitle = cardId,
        boardId = "b1",
        kind = ReminderKind.Custom,
        triggerAt = triggerAt,
        createdAt = now,
        updatedAt = now,
    )

    private inner class FakeRepo(
        private val detail: BoardDetail,
        private val reminders: List<Reminder> = emptyList(),
        private val boardDetails: Map<String, BoardDetail> = emptyMap(),
    ) : BoardRepository {
        val reorderCalls = mutableListOf<Triple<String, String?, String?>>()
        val createdReminderKinds = mutableListOf<ReminderKind>()
        val createdReminderTriggers = mutableListOf<String>()
        val deleteCardCalls = mutableListOf<String>()
        val restoreCardCalls = mutableListOf<String>()
        var deleteAccountCalls = 0
        var deleteAccountError: Throwable? = null
        override suspend fun deleteAccount() {
            deleteAccountCalls++
            deleteAccountError?.let { throw it }
        }
        val deleteLaneCalls = mutableListOf<String>()
        val restoreLaneCalls = mutableListOf<String>()
        val createdChecklistTexts = mutableListOf<String>()
        val createdCardIds = mutableListOf<String>()
        val updateCardCalls = mutableListOf<Pair<String, CardPatch>>()
        var createCardHandler: (suspend (laneId: String, title: String, insertTop: Boolean, id: String?) -> CardView)? = null
        var updateCardHandler: (suspend (cardId: String, patch: CardPatch) -> CardView)? = null
        var createChecklistHandler: (suspend (cardId: String, text: String) -> ChecklistItem)? = null
        val deletedCardIds = mutableSetOf<String>()
        val restoredCardIds = mutableSetOf<String>()
        val deletedReminderIds = mutableSetOf<String>()
        val createdChecklists = mutableListOf<ChecklistItem>()
        val createdReminders = mutableListOf<Reminder>()
        var archivedPages: (String?) -> Page<CardView> = { Page() }
        var getCardOverride: (String) -> CardView? = { null }
        var getBoardOverride: (String) -> BoardDetail? = { null }
        var clearTokenCacheCalls = 0
        val offlineFlow = MutableStateFlow(false)
        val eventsFlow = MutableSharedFlow<SseMessage>(extraBufferCapacity = 16, replay = 1)
        val createdFocusSessions = mutableListOf<FocusSession>()
        val boardChangesSince = mutableListOf<Long>()
        val focusStatsRequests = mutableListOf<Triple<String, String, Int>>()
        val focusStatsHeatmapYears = mutableListOf<Int?>()
        var listFocusCardsCalls = 0
        var listFocusCardsHandler: (suspend (boardId: String?, cursor: String?, limit: Int) -> Page<FocusCardItem>)? = null
        var listFocusSessionsCalls = 0
        val listFocusSessionsLimits = mutableListOf<Int>()
        var boardChanges: BoardChanges? = null
        var listBoardsError: Throwable? = null
        var listBoardsCalls = 0
        var getBoardCalls = 0
        var createBoardCalls = 0
        var listRemindersCalls = 0
        var activeReminders: List<Reminder> = reminders
        var listRemindersHandler: (suspend () -> List<Reminder>)? = null

        override val isOffline: StateFlow<Boolean> = offlineFlow
        override val lastSyncedAt: StateFlow<Long> = MutableStateFlow(0L)
        override fun observeEvents(): Flow<SseMessage> = eventsFlow
        override fun clearTokenCache() {
            clearTokenCacheCalls++
        }

        var agendaResponse: AgendaResponse = AgendaResponse()
        var agendaError: Throwable? = null
        var agendaGate: CompletableDeferred<Unit>? = null
        var agendaCalls = 0
        var moveCardHandler: (suspend (cardId: String, targetLaneId: String, beforeId: String?, afterId: String?) -> Card)? = null
        override suspend fun getAgenda(fromIso: String?, toIso: String?, tzOffsetMinutes: Int): AgendaResponse {
            agendaCalls++
            agendaGate?.await()
            agendaError?.let { throw it }
            return agendaResponse
        }
        override suspend fun listBoards(): List<Board> {
            listBoardsCalls++
            listBoardsError?.let { throw it }
            return if (boardDetails.isEmpty()) listOf(detail.board) else boardDetails.values.map { it.board }
        }
        val createdBoardPrefixes = mutableListOf<Triple<String, String?, String?>>()
        val importedBoardPrefixes = mutableListOf<Triple<String, String?, String?>>()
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
            createBoardCalls++
            createdBoardPrefixes += Triple(prefixMode, iconKind, iconValue)
            return detail.copy(board = detail.board.copy(description = description, themeAccent = themeAccent, prefixMode = prefixMode, iconKind = iconKind, iconValue = iconValue, backgroundPreset = backgroundPreset))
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
            importedBoardPrefixes += Triple(prefixMode, iconKind, iconValue)
            return detail.copy(board = detail.board.copy(description = description, themeAccent = themeAccent, prefixMode = prefixMode, iconKind = iconKind, iconValue = iconValue, backgroundPreset = backgroundPreset))
        }
        override suspend fun getBoardChanges(boardId: String, since: Long): BoardChanges? {
            boardChangesSince += since
            return boardChanges
        }
        override suspend fun getBoard(boardId: String): BoardDetail {
            getBoardCalls++
            val base = getBoardOverride(boardId) ?: boardDetails[boardId] ?: detail
            val cards = base.cards
                .filterNot { it.card.id in deletedCardIds }
                .map { cv ->
                    if (cv.card.id in restoredCardIds) {
                        cv.copy(checklistItems = createdChecklists.filter { it.cardId == cv.card.id })
                    } else cv
                }
            return base.copy(cards = cards)
        }
        val updatedBoardPatches = mutableListOf<BoardPatch>()
        override suspend fun updateBoard(boardId: String, patch: BoardPatch): Board {
            updatedBoardPatches += patch
            val base = detail.board
            val accent = when (val a = patch.themeAccent) {
                PatchOpt.Unset -> base.themeAccent
                PatchOpt.Clear -> null
                is PatchOpt.Set -> a.value
            }
            val mode = when (val p = patch.prefixMode) {
                PatchOpt.Unset -> base.prefixMode
                PatchOpt.Clear -> "color"
                is PatchOpt.Set -> p.value
            }
            val kind = when (val k = patch.iconKind) {
                PatchOpt.Unset -> base.iconKind
                PatchOpt.Clear -> null
                is PatchOpt.Set -> k.value
            }
            val value = when (val v = patch.iconValue) {
                PatchOpt.Unset -> base.iconValue
                PatchOpt.Clear -> null
                is PatchOpt.Set -> v.value
            }
            return base.copy(
                name = patch.name ?: base.name,
                description = patch.description ?: base.description,
                themeAccent = if (accent.isNullOrBlank()) null else accent,
                prefixMode = mode,
                iconKind = if (mode == "icon") kind else null,
                iconValue = if (mode == "icon") value else null,
                backgroundPreset = patch.backgroundPreset ?: base.backgroundPreset,
            )
        }
        override suspend fun deleteBoard(boardId: String) {}
        override suspend fun restoreBoard(boardId: String): Board = detail.board

        override suspend fun createLane(
            boardId: String,
            name: String,
            accentColor: String?,
            wipLimit: Int?,
            isDone: Boolean,
            prefixMode: String,
            iconKind: String?,
            iconValue: String?,
        ): Lane = detail.lanes.first()
        override suspend fun updateLane(laneId: String, patch: LanePatch): Lane = detail.lanes.first { it.id == laneId }
        override suspend fun reorderLane(laneId: String, beforeId: String?, afterId: String?): Lane {
            reorderCalls += Triple(laneId, beforeId, afterId)
            val lane = detail.lanes.first { it.id == laneId }
            val b = beforeId?.let { id -> detail.lanes.first { it.id == id }.position }
            val a = afterId?.let { id -> detail.lanes.first { it.id == id }.position }
            return lane.copy(position = LexoRank.rankBetween(b, a))
        }
        override suspend fun deleteLane(laneId: String, mode: LaneDeleteMode, targetLaneId: String?) {
            deleteLaneCalls += laneId
            if (mode == LaneDeleteMode.DeleteCards) {
                val cardIds = detail.cards.filter { it.card.laneId == laneId }.map { it.card.id }
                deletedCardIds += cardIds
                restoredCardIds -= cardIds.toSet()
                deletedReminderIds += reminders.filter { it.cardId in cardIds }.map { it.id }
            }
        }
        override suspend fun restoreLane(laneId: String): Lane {
            restoreLaneCalls += laneId
            return detail.lanes.firstOrNull { it.id == laneId } ?: lane(laneId, "a1")
        }

        override suspend fun listArchivedCards(boardId: String): List<CardView> = archivedPages(null).items
        override suspend fun listArchivedCardsPage(boardId: String, cursor: String?, limit: Int): Page<CardView> =
            archivedPages(cursor)
        override suspend fun createCard(laneId: String, title: String, insertTop: Boolean, id: String?): CardView {
            createdCardIds += id.orEmpty()
            return createCardHandler?.invoke(laneId, title, insertTop, id) ?: error("unused")
        }
        override suspend fun getCard(cardId: String): CardView? = getCardOverride(cardId)
        override suspend fun updateCard(cardId: String, patch: CardPatch): CardView {
            updateCardCalls += cardId to patch
            return updateCardHandler?.invoke(cardId, patch) ?: error("unused")
        }
        override suspend fun duplicateCard(sourceCardId: String, request: com.vabotham.core.DuplicateCardRequest): CardView =
            error("unused")
        override suspend fun moveCard(cardId: String, targetLaneId: String, beforeId: String?, afterId: String?): Card =
            moveCardHandler?.invoke(cardId, targetLaneId, beforeId, afterId) ?: error("unused")
        override suspend fun deleteCard(cardId: String) {
            deleteCardCalls += cardId
            deletedCardIds += cardId
            restoredCardIds -= cardId
            deletedReminderIds += reminders.filter { it.cardId == cardId }.map { it.id }
        }
        override suspend fun restoreCard(cardId: String): Card {
            restoreCardCalls += cardId
            if (cardId !in deletedCardIds) throw com.vabotham.core.KntException("not_found", "resource not found")
            deletedCardIds -= cardId
            restoredCardIds += cardId
            return detail.cards.firstOrNull { it.card.id == cardId }?.card ?: card(cardId, "l1", "a1")
        }

        override suspend fun createChecklistItem(cardId: String, text: String): ChecklistItem {
            createChecklistHandler?.let { return it(cardId, text) }
            createdChecklistTexts += text
            val id = "cl-new-${createdChecklistTexts.size}"
            return ChecklistItem(
                id = id,
                cardId = cardId,
                text = text,
                position = "z${createdChecklistTexts.size}",
                createdAt = now,
                updatedAt = now,
            ).also { createdChecklists += it }
        }
        override suspend fun updateChecklistItem(itemId: String, patch: ChecklistPatch): ChecklistItem {
            val existing = createdChecklists.firstOrNull { it.id == itemId }
                ?: detail.cards.flatMap { it.checklistItems }.firstOrNull { it.id == itemId }
                ?: ChecklistItem(id = itemId, cardId = "", text = "", position = "a1", createdAt = now, updatedAt = now)
            val updated = existing.copy(
                text = patch.text ?: existing.text,
                isDone = patch.isDone ?: existing.isDone,
            )
            val idx = createdChecklists.indexOfFirst { it.id == itemId }
            if (idx >= 0) createdChecklists[idx] = updated
            return updated
        }
        override suspend fun reorderChecklistItem(itemId: String, beforeId: String?, afterId: String?): ChecklistItem {
            val all = detail.cards.flatMap { it.checklistItems }
            val existing = all.first { it.id == itemId }
            val b = beforeId?.let { id -> all.first { it.id == id }.position }
            val a = afterId?.let { id -> all.first { it.id == id }.position }
            return existing.copy(position = LexoRank.rankBetween(b, a))
        }
        override suspend fun deleteChecklistItem(itemId: String) {}

        override suspend fun listTags(boardId: String): List<Tag> = emptyList()
        override suspend fun createTag(boardId: String, name: String, color: String): Tag = error("unused")
        override suspend fun updateTag(tagId: String, patch: TagPatch): Tag = error("unused")
        override suspend fun deleteTag(tagId: String) {}

        override suspend fun listActiveReminders(): List<Reminder> {
            listRemindersCalls++
            return listRemindersHandler?.invoke() ?: activeReminders
        }
        override suspend fun listCardReminders(cardId: String): List<Reminder> =
            (reminders + createdReminders)
                .filter { it.cardId == cardId && it.id !in deletedReminderIds }
                .distinctBy { it.id }
        override suspend fun createReminder(
            cardId: String,
            kind: ReminderKind,
            triggerAtUtc: String,
            repeatRule: ReminderRepeat,
            tzOffsetMinutes: Int,
            repeatAnchorDay: Int?,
        ): Reminder {
            createdReminderKinds += kind
            createdReminderTriggers += triggerAtUtc
            val id = "r-new-${createdReminderKinds.size}"
            return Reminder(
                id = id,
                cardId = cardId,
                cardTitle = cardId,
                boardId = "b1",
                kind = kind,
                triggerAt = triggerAtUtc,
                repeatRule = repeatRule,
                tzOffsetMinutes = tzOffsetMinutes,
                repeatAnchorDay = repeatAnchorDay,
                createdAt = now,
                updatedAt = now,
            ).also { createdReminders += it }
        }
        override suspend fun snoozeReminder(reminderId: String, snoozedUntilUtc: String): Reminder = error("unused")
        override suspend fun fireReminder(reminderId: String): Reminder = error("unused")
        override suspend fun dismissReminder(reminderId: String): Reminder = error("unused")
        override suspend fun deleteReminder(reminderId: String) {}
        override suspend fun createFocusSession(session: FocusSession): FocusSession {
            createdFocusSessions += session
            return session
        }
        override suspend fun getFocusStats(
            boardId: String?,
            fromUtc: String,
            toUtc: String,
            tzOffsetMinutes: Int,
            heatmapYear: Int?,
        ): FocusStats {
            focusStatsRequests += Triple(fromUtc, toUtc, tzOffsetMinutes)
            focusStatsHeatmapYears += heatmapYear
            return FocusStats(from = fromUtc, to = toUtc, tzOffsetMinutes = tzOffsetMinutes, heatmapYear = heatmapYear)
        }
        override suspend fun listFocusCards(
            boardId: String?,
            cursor: String?,
            limit: Int,
        ): Page<FocusCardItem> {
            listFocusCardsCalls++
            return listFocusCardsHandler?.invoke(boardId, cursor, limit) ?: Page()
        }
        override suspend fun listFocusSessions(boardId: String?, cursor: String?, limit: Int): Page<FocusSession> {
            listFocusSessionsCalls++
            listFocusSessionsLimits.add(limit)
            return Page()
        }
    }

    private class RecordingHooks : PlatformHooks {
        val dueCards = mutableListOf<String>()
        val dueReminders = mutableListOf<String>()
        val focusStarts = mutableListOf<Pair<String, Int>>()
        var focusStops = 0
        var focusCompletes = 0
        var remindersCleared = 0
        val scheduledReminders = mutableListOf<String>()
        val notificationConsentChanges = mutableListOf<Boolean>()
        var syncedReminders = 0
        var lastSyncedReminders: List<Reminder> = emptyList()
        override fun onRemindersSynced(reminders: List<Reminder>) {
            syncedReminders++
            lastSyncedReminders = reminders
        }
        override fun onNotificationConsentChanged(enabled: Boolean) {
            notificationConsentChanges += enabled
        }
        override fun onRemindersCleared() {
            remindersCleared++
        }
        override fun onReminderScheduled(reminder: Reminder) {
            scheduledReminders += reminder.id
        }
        override fun onCardDue(cardTitle: String, cardId: String, boardId: String?) {
            dueCards += cardTitle
        }
        override fun onReminderDue(reminder: Reminder) {
            dueReminders += reminder.id
        }
        override fun onFocusStarted(cardTitle: String, remainingSeconds: Int): Boolean {
            focusStarts += cardTitle to remainingSeconds
            return true
        }
        override fun onFocusStopped() {
            focusStops++
        }
        override fun onFocusComplete(cardTitle: String) {
            focusCompletes++
        }
    }

    private suspend fun awaitBoard(controller: BoardController) {
        withTimeout(3_000) {
            while (controller.state.value.viewState != WorkspaceViewState.Board) delay(10)
        }
    }

    @Test
    fun archivingCardRemovesAndRestoresActiveReminderScheduling() = runBlocking {
        val trigger = UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() - 5)
        val activeRem = reminder("r1", "c1", trigger)
        val detail = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1"))),
        )
        val repo = FakeRepo(detail, listOf(activeRem))
        val hooks = RecordingHooks()
        val cache = InMemoryWorkspaceCache()
        val controller = BoardController(
            repo,
            hooks,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            dueTickMs = 10_000,
            cache = cache,
        )
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        withTimeout(2_000) {
            while (controller.state.value.reminders.none { it.id == "r1" } || controller.state.value.dueReminders.none { it.id == "r1" }) {
                delay(10)
            }
        }
        val refreshGates = Channel<CompletableDeferred<List<Reminder>>>(Channel.UNLIMITED)
        repo.listRemindersHandler = {
            val gate = CompletableDeferred<List<Reminder>>()
            refreshGates.send(gate)
            gate.await()
        }
        repo.updateCardHandler = { id, patch ->
            CardView(card(id, "l1", "a1").copy(isArchived = patch.isArchived ?: false))
        }

        var archivedDone = false
        controller.setCardArchived("c1", true) { archivedDone = true }
        withTimeout(2_000) { while (!archivedDone) delay(10) }
        val archiveRefresh = withTimeout(2_000) { refreshGates.receive() }
        assertTrue(controller.state.value.archivedCards.any { it.card.id == "c1" })
        assertTrue(controller.state.value.reminders.none { it.id == "r1" })
        assertTrue(controller.state.value.dueReminders.none { it.id == "r1" })
        assertTrue(hooks.lastSyncedReminders.none { it.id == "r1" })
        assertTrue(cache.loadReminders("u1").orEmpty().none { it.id == "r1" })
        archiveRefresh.complete(emptyList())

        var restoredDone = false
        controller.setCardArchived("c1", false) { restoredDone = true }
        withTimeout(2_000) { while (!restoredDone) delay(10) }
        val restoreRefresh = withTimeout(2_000) { refreshGates.receive() }
        restoreRefresh.complete(listOf(activeRem))
        assertTrue(controller.state.value.cards.any { it.card.id == "c1" })
        withTimeout(2_000) { while (controller.state.value.reminders.none { it.id == "r1" }) delay(10) }
        assertTrue(controller.state.value.dueReminders.any { it.id == "r1" })
        assertTrue(hooks.lastSyncedReminders.any { it.id == "r1" })
        assertTrue(cache.loadReminders("u1").orEmpty().any { it.id == "r1" })
        controller.close()
    }

    @Test
    fun staleReminderRefreshCannotOverrideNewerArchiveOrRestoreState() = runBlocking {
        val trigger = UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() - 5)
        val activeRem = reminder("r1", "c1", trigger)
        val detail = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1"))),
        )
        val repo = FakeRepo(detail, listOf(activeRem))
        val hooks = RecordingHooks()
        val cache = InMemoryWorkspaceCache()
        val controller = BoardController(
            repo,
            hooks,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            dueTickMs = 10_000,
            cache = cache,
        )
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        withTimeout(2_000) { while (controller.state.value.reminders.none { it.id == "r1" }) delay(10) }

        val refreshGates = Channel<CompletableDeferred<List<Reminder>>>(Channel.UNLIMITED)
        repo.listRemindersHandler = {
            val gate = CompletableDeferred<List<Reminder>>()
            refreshGates.send(gate)
            gate.await()
        }
        repo.updateCardHandler = { id, patch ->
            CardView(card(id, "l1", "a1").copy(isArchived = patch.isArchived ?: false))
        }

        var archivedDone = false
        controller.setCardArchived("c1", true) { archivedDone = true }
        withTimeout(2_000) { while (!archivedDone) delay(10) }
        val staleArchiveRefresh = withTimeout(2_000) { refreshGates.receive() }
        assertTrue(controller.state.value.reminders.none { it.id == "r1" })
        assertTrue(cache.loadReminders("u1").orEmpty().none { it.id == "r1" })

        var restoredDone = false
        controller.setCardArchived("c1", false) { restoredDone = true }
        withTimeout(2_000) { while (!restoredDone) delay(10) }
        val restoreRefresh = withTimeout(2_000) { refreshGates.receive() }
        restoreRefresh.complete(listOf(activeRem))
        withTimeout(2_000) { while (controller.state.value.reminders.none { it.id == "r1" }) delay(10) }
        assertTrue(controller.state.value.dueReminders.any { it.id == "r1" })
        assertTrue(hooks.lastSyncedReminders.any { it.id == "r1" })
        assertTrue(cache.loadReminders("u1").orEmpty().any { it.id == "r1" })

        staleArchiveRefresh.complete(emptyList())
        delay(150)
        assertTrue(controller.state.value.reminders.any { it.id == "r1" })
        assertTrue(controller.state.value.dueReminders.any { it.id == "r1" })
        assertTrue(hooks.lastSyncedReminders.any { it.id == "r1" })
        assertTrue(cache.loadReminders("u1").orEmpty().any { it.id == "r1" })
        controller.close()
    }

    @Test
    fun crossDeviceArchiveAndRestoreViaSseSyncsActiveReminders() = runBlocking {
        val trigger = UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() - 5)
        val activeRem = reminder("r1", "c1", trigger)
        val detail = BoardDetail(
            board = board().copy(syncRev = 1),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1"))),
        )
        val repo = FakeRepo(detail, listOf(activeRem))
        val hooks = RecordingHooks()
        val cache = InMemoryWorkspaceCache()
        val controller = BoardController(
            repo,
            hooks,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            dueTickMs = 10_000,
            cache = cache,
        )
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        withTimeout(2_000) { while (controller.state.value.reminders.none { it.id == "r1" }) delay(10) }

        repo.activeReminders = emptyList()
        repo.boardChanges = BoardChanges(
            syncRev = 2,
            cards = listOf(CardView(card("c1", "l1", "a1").copy(isArchived = true))),
        )
        repo.eventsFlow.emit(SseMessage.Event(boardId = "b1", entity = "card", entityId = "c1", op = "upsert", rev = 2))
        withTimeout(3_000) {
            while (controller.state.value.cards.any { it.card.id == "c1" } ||
                controller.state.value.reminders.any { it.id == "r1" }
            ) {
                delay(10)
            }
        }
        assertTrue(controller.state.value.dueReminders.none { it.id == "r1" })
        assertTrue(hooks.lastSyncedReminders.none { it.id == "r1" })
        assertTrue(cache.loadReminders("u1").orEmpty().none { it.id == "r1" })

        repo.activeReminders = listOf(activeRem)
        repo.boardChanges = BoardChanges(
            syncRev = 3,
            cards = listOf(CardView(card("c1", "l1", "a1").copy(isArchived = false))),
        )
        repo.eventsFlow.emit(SseMessage.Event(boardId = "b1", entity = "card", entityId = "c1", op = "upsert", rev = 3))
        withTimeout(3_000) {
            while (controller.state.value.cards.none { it.card.id == "c1" } ||
                controller.state.value.reminders.none { it.id == "r1" }
            ) {
                delay(10)
            }
        }
        assertTrue(controller.state.value.dueReminders.any { it.id == "r1" })
        assertTrue(hooks.lastSyncedReminders.any { it.id == "r1" })
        assertTrue(cache.loadReminders("u1").orEmpty().any { it.id == "r1" })
        controller.close()
    }

    @Test
    fun reorderLaneIsOptimisticAndPersistsBeforeAfterIds() = runBlocking {
        val detail = BoardDetail(
            board = board(),
            lanes = listOf(lane("a", "a1"), lane("b", "b1"), lane("c", "c1")),
        )
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        controller.reorderLane("a", "c")
        assertEquals(listOf("b", "c", "a"), controller.state.value.lanes.sortedBy { it.position }.map { it.id })
        withTimeout(2_000) { while (repo.reorderCalls.isEmpty()) delay(10) }
        assertEquals(Triple("a", "c", null), repo.reorderCalls.single())
        assertEquals(listOf("b", "c", "a"), controller.state.value.lanes.sortedBy { it.position }.map { it.id })
        controller.close()
    }

    @Test
    fun createReminderPreservesDueRelativeKindAndTrigger() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a0")))
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        val dueAt = "2030-01-01T10:00:00Z"
        controller.createReminder("c1", ReminderKind.AtDue, dueAt, ReminderRepeat.None)
        withTimeout(2_000) { while (repo.createdReminderKinds.isEmpty()) delay(10) }
        assertEquals(listOf(ReminderKind.AtDue), repo.createdReminderKinds)
        assertEquals(listOf(dueAt), repo.createdReminderTriggers)
        controller.close()
    }

    @Test
    fun dueDateNotificationFiresOnceAndSkipsCardsWithActiveReminder() = runBlocking {
        val dueAt = UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() - 5)
        val detail = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1"), lane("l2", "b1", isDone = true)),
            cards = listOf(
                CardView(card("due-only", "l1", "a1", dueAt)),
                CardView(card("with-reminder", "l1", "b1", dueAt)),
                CardView(card("done-card", "l2", "c1", dueAt)),
            ),
        )
        val future = UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() + 3_600)
        val repo = FakeRepo(detail, listOf(reminder("r1", "with-reminder", future)))
        val hooks = RecordingHooks()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, hooks, scope = scope, dueTickMs = 20, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        withTimeout(2_000) { while (hooks.dueCards.isEmpty()) delay(10) }
        delay(80)
        assertEquals(listOf("due-only"), hooks.dueCards)
        assertTrue(hooks.dueReminders.isEmpty())
        controller.close()
    }

    @Test
    fun focusLifecycleHooksStartPauseResumeReset() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val hooks = RecordingHooks()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, hooks, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        hooks.focusStarts.clear()
        hooks.focusStops = 0
        controller.startFocus("c1", "Deep Work", 1500)
        assertEquals(listOf("Deep Work" to 1500), hooks.focusStarts)
        controller.pauseFocus()
        assertEquals(1, hooks.focusStops)
        controller.resumeFocus()
        assertEquals(listOf("Deep Work" to 1500, "Deep Work" to 1500), hooks.focusStarts)
        controller.resetFocus()
        assertEquals(2, hooks.focusStops)
        controller.close()
    }

    @Test
    fun notificationsReenabledReplaysDueCardAlert() = runBlocking {
        val dueAt = UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() - 5)
        val detail = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("due-only", "l1", "a1", dueAt))),
        )
        val repo = FakeRepo(detail)
        val hooks = RecordingHooks()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, hooks, scope = scope, dueTickMs = 20, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        withTimeout(2_000) { while (hooks.dueCards.isEmpty()) delay(10) }
        assertEquals(listOf("due-only"), hooks.dueCards)
        hooks.dueCards.clear()
        controller.onNotificationsConsentChanged(true)
        withTimeout(2_000) { while (hooks.dueCards.isEmpty()) delay(10) }
        assertEquals(listOf("due-only"), hooks.dueCards)
        controller.close()
    }

    @Test
    fun notificationsConsentChangeStopsAndReattachesFocusNotifications() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val hooks = RecordingHooks()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, hooks, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        controller.startFocus("c1", "Deep Work", 600)
        hooks.focusStarts.clear()
        controller.onNotificationsConsentChanged(false)
        withTimeout(2_000) { while (hooks.notificationConsentChanges.isEmpty()) delay(10) }
        assertEquals(listOf(false), hooks.notificationConsentChanges)
        assertTrue(hooks.focusStarts.isEmpty())
        controller.onNotificationsConsentChanged(true)
        withTimeout(2_000) {
            while (hooks.notificationConsentChanges.size < 2 || hooks.focusStarts.isEmpty()) delay(10)
        }
        assertEquals(listOf(false, true), hooks.notificationConsentChanges)
        val reattached = hooks.focusStarts.single()
        assertEquals("Deep Work", reattached.first)
        assertTrue(reattached.second in 599..600, "unexpected remaining focus seconds: ${reattached.second}")
        controller.resetFocus()
        controller.close()
    }

    @Test
    fun accountSwitchClearsPriorSessionHooksAndTokenCache() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val hooks = RecordingHooks()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, hooks, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u1@example.test")
        awaitBoard(controller)
        hooks.remindersCleared = 0
        repo.clearTokenCacheCalls = 0
        controller.bindSession("u2", "u2@example.test")
        awaitBoard(controller)
        assertEquals(1, hooks.remindersCleared)
        assertEquals(1, repo.clearTokenCacheCalls)
        controller.close()
    }

    @Test
    fun cardDeleteUndoRestoresCardChecklistAndReminder() = runBlocking {
        val cl = ChecklistItem(
            id = "cl1",
            cardId = "c1",
            text = "Step 1",
            isDone = true,
            position = "a1",
            createdAt = now,
            updatedAt = now,
        )
        val detail = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1"), checklistItems = listOf(cl))),
        )
        val future = UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() + 3_600)
        val repo = FakeRepo(detail, listOf(reminder("r1", "c1", future)))
        val hooks = RecordingHooks()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, hooks, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        controller.deleteCard("c1")
        withTimeout(2_000) {
            while (controller.state.value.cards.any { it.card.id == "c1" } || controller.state.value.toast?.canUndo != true) {
                delay(10)
            }
        }
        assertTrue(controller.state.value.toast?.canUndo == true)
        controller.undo()
        withTimeout(2_000) { while (controller.state.value.cards.none { it.card.id == "c1" }) delay(10) }
        assertEquals(listOf("c1"), repo.restoreCardCalls)
        assertEquals(listOf("Step 1"), repo.createdChecklistTexts)
        assertTrue(hooks.scheduledReminders.isNotEmpty())
        controller.close()
    }

    @Test
    fun laneDeleteUndoRestoresLaneAndDeletedCards() = runBlocking {
        val cl = ChecklistItem(
            id = "cl1",
            cardId = "c1",
            text = "Lane task",
            position = "a1",
            createdAt = now,
            updatedAt = now,
        )
        val detail = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1"), checklistItems = listOf(cl))),
        )
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        controller.deleteLane("l1", LaneDeleteMode.DeleteCards, null) {}
        withTimeout(2_000) { while (controller.state.value.isSaving) delay(10) }
        assertEquals(listOf("l1"), repo.deleteLaneCalls)
        controller.undo()
        withTimeout(2_000) { while (repo.restoreCardCalls.isEmpty()) delay(10) }
        assertEquals(listOf("l1"), repo.restoreLaneCalls)
        assertEquals(listOf("c1"), repo.restoreCardCalls)
        assertEquals(listOf("Lane task"), repo.createdChecklistTexts)
        controller.close()
    }

    @Test
    fun archivePaginationLoadsNextCursorPage() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        repo.archivedPages = { cursor ->
            if (cursor == null) {
                Page(items = listOf(CardView(card("c1", "l1", "a1"))), nextCursor = "cur1", hasMore = true)
            } else {
                Page(items = listOf(CardView(card("c2", "l1", "a2"))), nextCursor = null, hasMore = false)
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        controller.loadArchivedCards()
        withTimeout(2_000) { while (controller.state.value.archivedCards.size != 1) delay(10) }
        assertTrue(controller.state.value.archivedHasMore)
        controller.loadMoreArchivedCards()
        withTimeout(2_000) { while (controller.state.value.archivedCards.size != 2) delay(10) }
        assertEquals(listOf("c1", "c2"), controller.state.value.archivedCards.map { it.card.id })
        assertTrue(!controller.state.value.archivedHasMore)
        controller.close()
    }

    @Test
    fun tagValidationSetsInlineError() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        controller.createTag("   ", "#6366F1")
        withTimeout(2_000) { while (controller.state.value.tagError == null) delay(10) }
        assertEquals(UiMessage.Error("validation_error"), controller.state.value.tagError)
        controller.clearTagError()
        assertEquals(null, controller.state.value.tagError)
        controller.close()
    }

    @Test
    fun checklistRenameAndReorderUpdateState() = runBlocking {
        val cl1 = ChecklistItem(id = "cl1", cardId = "c1", text = "First", position = "a1", createdAt = now, updatedAt = now)
        val cl2 = ChecklistItem(id = "cl2", cardId = "c1", text = "Second", position = "b1", createdAt = now, updatedAt = now)
        val detail = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1"), checklistItems = listOf(cl1, cl2))),
        )
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        controller.updateChecklistItem("c1", "cl1", "Renamed")
        withTimeout(2_000) {
            while (controller.state.value.cards.first().checklistItems.first { it.id == "cl1" }.text != "Renamed") delay(10)
        }
        controller.moveChecklistItem("c1", "cl1", moveUp = false)
        withTimeout(2_000) {
            while (controller.state.value.cards.first().checklistItems.sortedBy { it.position }.first().id != "cl2") delay(10)
        }
        assertEquals(listOf("cl2", "cl1"), controller.state.value.cards.first().checklistItems.sortedBy { it.position }.map { it.id })
        controller.close()
    }

    @Test
    fun archivedCardDeleteUndoRestoresChecklistViaGetCard() = runBlocking {
        val archivedCl = ChecklistItem(
            id = "cl-arch",
            cardId = "c2",
            text = "Archived step",
            position = "a1",
            createdAt = now,
            updatedAt = now,
        )
        val archivedCard = CardView(card("c2", "l1", "a2"), checklistItems = listOf(archivedCl))
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        repo.archivedPages = { cursor ->
            if (cursor == null) {
                Page(items = listOf(CardView(card("c2", "l1", "a2"))), nextCursor = null, hasMore = false)
            } else Page()
        }
        repo.getCardOverride = { id ->
            if (id == "c2") {
                if (repo.restoreCardCalls.contains("c2")) {
                    archivedCard.copy(checklistItems = emptyList())
                } else archivedCard
            } else null
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        controller.loadArchivedCards()
        withTimeout(2_000) { while (controller.state.value.archivedCards.isEmpty()) delay(10) }
        controller.deleteCard("c2")
        withTimeout(2_000) {
            while (controller.state.value.archivedCards.any { it.card.id == "c2" } || controller.state.value.toast?.canUndo != true) {
                delay(10)
            }
        }
        assertTrue(controller.state.value.toast?.canUndo == true)
        controller.undo()
        withTimeout(2_000) { while (repo.restoreCardCalls.isEmpty() || repo.createdChecklistTexts.isEmpty()) delay(10) }
        assertEquals(listOf("c2"), repo.restoreCardCalls)
        assertEquals(listOf("Archived step"), repo.createdChecklistTexts)
        controller.close()
    }

    @Test
    fun offlineColdLaunchLoadsWorkspaceReadOnlyAndRejectsEdits() = runBlocking {
        val detail = BoardDetail(
            board = board().copy(syncRev = 12L),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1"))),
        )
        val cache = InMemoryWorkspaceCache()
        cache.saveBoards("u1", listOf(detail.board))
        cache.saveBoardDetail("u1", detail)
        cache.saveReminders("u1", emptyList())
        cache.saveFocusStats("u1", BoardController.FOCUS_ALL_CACHE_KEY, 7, FocusStats(days = emptyList()))
        val repo = FakeRepo(detail)
        repo.offlineFlow.value = true
        repo.listBoardsError = com.vabotham.core.KntException("network", "Offline")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = cache)
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        val st = controller.state.value
        assertTrue(st.isOffline)
        assertTrue(st.isReadOnly)
        assertEquals("c1", st.cards.single().card.id)
        assertEquals(12L, st.syncRev)
        controller.deleteCard("c1")
        withTimeout(2_000) { while (controller.state.value.toast == null) delay(10) }
        assertTrue(repo.deleteCardCalls.isEmpty())
        assertEquals(uiMessage(UiMessageKey.OfflineEditingDisabled), controller.state.value.toast?.message)
        controller.createBoard("Offline", BoardTemplate.Blank, null, false) {}
        assertEquals(0, repo.createBoardCalls)
        controller.close()
    }

    @Test
    fun offlineFocusCompletionQueuesAndFlushesIdempotentlyWhenOnline() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val cache = InMemoryWorkspaceCache()
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = cache)
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        repo.offlineFlow.value = true
        withTimeout(2_000) { while (!controller.state.value.isOffline) delay(10) }
        controller.startFocus("c1", "Deep Work", 60)
        controller.completeFocusFromService()
        withTimeout(2_000) { while (controller.state.value.pendingFocusCount != 1) delay(10) }
        assertEquals(1, cache.loadPendingFocusSessions("u1").size)
        assertTrue(repo.createdFocusSessions.isEmpty())
        assertEquals(FocusState.Idle, controller.state.value.focus.state)
        repo.offlineFlow.value = false
        withTimeout(3_000) { while (repo.createdFocusSessions.isEmpty()) delay(10) }
        withTimeout(2_000) { while (controller.state.value.pendingFocusCount != 0) delay(10) }
        val saved = repo.createdFocusSessions.single()
        assertEquals("completed", saved.status)
        assertEquals(60, saved.focusedSeconds)
        assertEquals("b1", saved.boardId)
        assertEquals("c1", saved.cardId)
        assertTrue(cache.loadPendingFocusSessions("u1").isEmpty())
        controller.close()
    }

    @Test
    fun crashRecoveredFocusCanBeSavedToOfflineQueue() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val cache = InMemoryWorkspaceCache()
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val first = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = cache)
        first.bindSession("u1", "u@example.test")
        awaitBoard(first)
        cache.saveActiveFocusTimer(
            "u1",
            com.vabotham.shared.data.FocusTimerCacheRecord(
                boardId = "b1",
                cardId = "c1",
                cardTitle = "Recovered work",
                plannedSeconds = 1500,
                remainingSeconds = 1200,
                focusedSeconds = 300,
                state = "Running",
                startedAtUtc = UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() - 300),
            ),
        )
        first.close()
        repo.offlineFlow.value = true
        repo.listBoardsError = com.vabotham.core.KntException("network", "Offline")
        val recoveredScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val second = BoardController(repo, scope = recoveredScope, dueTickMs = 10_000, cache = cache)
        second.bindSession("u1", "u@example.test")
        awaitBoard(second)
        val rec = second.state.value.recoveredFocus
        assertTrue(rec != null)
        assertTrue(cache.loadActiveFocusTimer("u1") != null, "recovery record must stay persisted until user chooses")
        second.saveRecoveredFocus()
        assertTrue(cache.loadActiveFocusTimer("u1") == null)
        withTimeout(2_000) { while (second.state.value.pendingFocusCount != 1) delay(10) }
        val pending = cache.loadPendingFocusSessions("u1").single()
        assertEquals("Recovered work", pending.cardTitle)
        assertEquals(300, pending.focusedSeconds)
        assertEquals("stopped", pending.status)
        second.close()
    }

    @Test
    fun sseCardEventAppliesDeltaChangesWithoutFullBoardOrBoardListReload() = runBlocking {
        val detail = BoardDetail(
            board = board().copy(syncRev = 5L),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1"))),
        )
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        val initialBoardCalls = repo.getBoardCalls
        val initialListCalls = repo.listBoardsCalls
        val updatedCard = card("c1", "l1", "a1").copy(title = "Updated via delta")
        repo.boardChanges = BoardChanges(
            syncRev = 6L,
            board = board().copy(name = "Board", syncRev = 6L),
            cards = listOf(CardView(updatedCard)),
        )
        repo.eventsFlow.emit(SseMessage.Event(boardId = "b1", entity = "card", entityId = "c1", op = "upsert", rev = 6L))
        withTimeout(3_000) { while (controller.state.value.syncRev != 6L) delay(10) }
        assertEquals("Updated via delta", controller.state.value.cards.single().card.title)
        assertEquals(listOf(5L), repo.boardChangesSince)
        assertEquals(initialBoardCalls, repo.getBoardCalls)
        assertEquals(initialListCalls, repo.listBoardsCalls)
        controller.close()
    }

    @Test
    fun signOutWipesWorkspaceCacheSnapshots() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val cache = InMemoryWorkspaceCache()
        cache.saveBoards("u1", listOf(detail.board))
        cache.saveBoardDetail("u1", detail)
        cache.savePendingFocusSessions(
            "u1",
            listOf(
                FocusSession(
                    id = "fs1",
                    boardId = "b1",
                    cardId = "c1",
                    startedAt = now,
                    endedAt = now,
                    plannedSeconds = 1500,
                    focusedSeconds = 600,
                    status = "stopped",
                ),
            ),
        )
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = cache)
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        controller.onSignedOut()
        assertEquals(null, cache.loadBoards("u1"))
        assertEquals(null, cache.loadBoardDetail("u1", "b1"))
        assertTrue(cache.loadPendingFocusSessions("u1").isEmpty())
        controller.close()
    }

    @Test
    fun recoveredFocusIsRetainedUntilExplicitDiscard() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val cache = InMemoryWorkspaceCache()
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = cache)
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        cache.saveActiveFocusTimer(
            "u1",
            com.vabotham.shared.data.FocusTimerCacheRecord(
                boardId = "b1",
                cardId = "c1",
                cardTitle = "Recovered",
                plannedSeconds = 1500,
                remainingSeconds = 1200,
                focusedSeconds = 300,
                startedAtUtc = now,
            ),
        )
        controller.close()
        val repo2 = FakeRepo(detail)
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val second = BoardController(repo2, scope = scope2, dueTickMs = 10_000, cache = cache)
        second.bindSession("u1", "u@example.test")
        awaitBoard(second)
        assertTrue(second.state.value.recoveredFocus != null)
        assertTrue(cache.loadActiveFocusTimer("u1") != null)
        second.discardRecoveredFocus()
        assertTrue(second.state.value.recoveredFocus == null)
        assertTrue(cache.loadActiveFocusTimer("u1") == null)
        second.close()
    }

    @Test
    fun sseOtherBoardEventWithLowerRevStillRefreshesBoardList() = runBlocking {
        val detail = BoardDetail(board = board().copy(syncRev = 10L), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        val initialLists = repo.listBoardsCalls
        repo.eventsFlow.emit(SseMessage.Event(boardId = "other-board", entity = "board", op = "upsert", rev = 3L))
        withTimeout(3_000) { while (repo.listBoardsCalls <= initialLists) delay(10) }
        assertTrue(repo.listBoardsCalls > initialLists)
        controller.close()
    }

    @Test
    fun resyncRequiredReconcilesBoardListRemindersAndBoardDetail() = runBlocking {
        val detail = BoardDetail(board = board().copy(syncRev = 10L), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        val initialBoards = repo.listBoardsCalls
        val initialBoard = repo.getBoardCalls
        val initialReminders = repo.listRemindersCalls
        repo.boardChanges = BoardChanges(syncRev = 11L, resyncRequired = true)
        repo.eventsFlow.emit(SseMessage.Event(boardId = "b1", entity = "card", entityId = "c1", op = "upsert", rev = 11L))
        withTimeout(4_000) {
            while (repo.getBoardCalls <= initialBoard ||
                repo.listBoardsCalls <= initialBoards ||
                repo.listRemindersCalls <= initialReminders
            ) delay(10)
        }
        assertEquals(10L, controller.state.value.syncRev)
        controller.close()
    }

    @Test
    fun offlineFocusStatsCachesAreRangeScopedAndDoNotReuseWrongRange() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val cache = InMemoryWorkspaceCache()
        cache.saveBoards("u1", listOf(detail.board))
        cache.saveBoardDetail("u1", detail)
        cache.saveReminders("u1", emptyList())
        val heatDays = listOf(com.vabotham.core.FocusHeatmapDay("2026-12-25", 600, 1))
        cache.saveFocusStats("u1", BoardController.FOCUS_ALL_CACHE_KEY, 7, FocusStats(from = "range-7", heatmapDays = heatDays))
        cache.saveFocusStats("u1", BoardController.FOCUS_ALL_CACHE_KEY, 14, FocusStats(from = "range-14", heatmapDays = heatDays))
        val repo = FakeRepo(detail)
        repo.offlineFlow.value = true
        repo.listBoardsError = com.vabotham.core.KntException("network", "Offline")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = cache)
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        assertEquals("range-7", controller.state.value.focusStats?.from)
        controller.setFocusRangeDays(14)
        assertEquals("range-14", controller.state.value.focusStats?.from)
        controller.setFocusRangeDays(30)
        assertEquals("", controller.state.value.focusStats?.from)
        assertEquals(heatDays, controller.state.value.focusStats?.heatmapDays)
        controller.close()
    }

    @Test
    fun focusStatsRequestUsesLocalMidnightBounds() = runBlocking {
        val previousTz = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/New_York"))
        try {
            val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
            val repo = FakeRepo(detail)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
            controller.bindSession("u1", "u@example.test")
            awaitBoard(controller)
            controller.setFocusRangeDays(7)
            withTimeout(3_000) { while (repo.focusStatsRequests.isEmpty()) delay(10) }
            val today = UtcTime.nowLocalDateParts()
            val start = UtcTime.addDaysToLocalDate(today, -6)
            val end = UtcTime.addDaysToLocalDate(today, 1)
            val expectedFrom = UtcTime.localDateTimeToUtcIso(start, 0, 0)
            val expectedTo = UtcTime.localDateTimeToUtcIso(end, 0, 0)
            val request = repo.focusStatsRequests.last()
            assertEquals(expectedFrom, request.first)
            assertEquals(expectedTo, request.second)
            controller.close()
        } finally {
            java.util.TimeZone.setDefault(previousTz)
        }
    }

    @Test
    fun focusStatsSupportsRange60AndHeatmapYearScopedRequests() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        controller.setFocusRangeDays(60)
        withTimeout(3_000) { while (repo.focusStatsRequests.isEmpty()) delay(10) }
        assertEquals(60, controller.state.value.focusRangeDays)
        assertEquals(null, repo.focusStatsHeatmapYears.last())
        controller.setFocusHeatmapYear(2025)
        withTimeout(3_000) { while (controller.state.value.focusStats?.heatmapYear != 2025) delay(10) }
        assertEquals(60, controller.state.value.focusRangeDays)
        assertEquals(2025, controller.state.value.focusHeatmapYear)
        assertEquals(2025, controller.state.value.focusStats?.heatmapYear)
        controller.setFocusHeatmapYear(null)
        withTimeout(3_000) { while (controller.state.value.focusStats?.heatmapYear != null) delay(10) }
        assertEquals(null, controller.state.value.focusHeatmapYear)
        controller.close()
    }

    @Test
    fun loadingAuthoritativeEmptyArchiveClearsCachedNonEmptyPage() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val cache = InMemoryWorkspaceCache()
        cache.saveArchivedPage(
            "u1",
            "b1",
            Page(items = listOf(CardView(card("c-arch", "l1", "a1"))), nextCursor = null, hasMore = false),
        )
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = cache)
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        controller.loadArchivedCards()
        withTimeout(3_000) {
            while (!controller.state.value.archivedLoaded || controller.state.value.archivedLoading) delay(10)
        }
        val cached = cache.loadArchivedPage("u1", "b1")
        assertTrue(cached != null)
        assertTrue(cached.items.isEmpty())
        controller.close()
    }

    @Test
    fun optimisticCreateInsertsImmediatelyReconcilesAndBlocksPendingMutations() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val gate = CompletableDeferred<Unit>()
        val seen = CompletableDeferred<String>()
        var createdCalls = 0
        val due = "2030-01-01T10:00:00Z"
        repo.createCardHandler = { laneId, title, _, id ->
            createdCalls++
            seen.complete(id!!)
            gate.await()
            assertEquals("l1", laneId)
            assertEquals("New", title)
            CardView(card(id, "l1", "z9").copy(title = title, descriptionMd = "Desc", dueAt = due))
        }
        repo.updateCardHandler = { cardId, patch ->
            CardView(
                card(cardId, "l1", "z9").copy(
                    title = patch.title ?: "New",
                    descriptionMd = patch.descriptionMd ?: "",
                    dueAt = (patch.dueAt as? com.vabotham.core.PatchOpt.Set)?.value,
                ),
                tagIds = patch.tagIds.orEmpty(),
            )
        }
        repo.createChecklistHandler = { cardId, text ->
            ChecklistItem(
                id = "cl-$text",
                cardId = cardId,
                text = text,
                position = "a1",
                createdAt = now,
                updatedAt = now,
            )
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        var closed = 0
        val accepted = controller.createCardFull(
            laneId = "l1",
            title = "New",
            descriptionMd = "Desc",
            dueAtUtc = due,
            tagIds = listOf("t1"),
            checklistTexts = listOf("Step"),
            onSuccess = { closed++ },
        )
        assertTrue(accepted)
        assertEquals(1, closed)
        val optimistic = controller.state.value.cards.single()
        val cardId = optimistic.card.id
        assertEquals("New", optimistic.card.title)
        assertEquals("Desc", optimistic.card.descriptionMd)
        assertEquals(due, optimistic.card.dueAt)
        assertEquals(listOf("t1"), optimistic.tagIds)
        assertEquals(listOf("Step"), optimistic.checklistItems.map { it.text })
        assertTrue(cardId in controller.state.value.pendingCardIds)
        val seenId = withTimeout(2_000) { seen.await() }
        assertEquals(cardId, seenId)
        assertEquals(listOf(cardId), repo.createdCardIds)
        assertEquals(1, createdCalls)

        // Guard duplicate update / premature mutation on unpersisted optimistic card.
        assertFalse(controller.updateCard(cardId, "Changed", "", null, emptyList()))
        controller.addChecklistItem(cardId, "Blocked")
        controller.deleteCard(cardId)
        assertEquals(1, controller.state.value.cards.size)
        assertEquals(0, repo.updateCardCalls.size)

        gate.complete(Unit)
        withTimeout(2_000) { while (cardId in controller.state.value.pendingCardIds || controller.state.value.toast == null) delay(10) }
        assertEquals(1, repo.updateCardCalls.size)
        val reconciled = controller.state.value.cards.single()
        assertEquals("z9", reconciled.card.position)
        assertEquals("Desc", reconciled.card.descriptionMd)
        assertEquals(listOf("t1"), reconciled.tagIds)
        assertEquals(listOf("Step"), reconciled.checklistItems.map { it.text })
        assertEquals(uiMessage(UiMessageKey.CardCreated), controller.state.value.toast?.message)
        controller.close()
    }

    @Test
    fun optimisticCreateFailureRollsBackAndShowsErrorToast() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val gate = CompletableDeferred<Unit>()
        repo.createCardHandler = { _, _, _, _ ->
            gate.await()
            throw KntException("network", "offline")
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        assertTrue(controller.createCardFull("l1", "New", "", null, emptyList(), emptyList()))
        val optimisticId = controller.state.value.cards.single().card.id
        gate.complete(Unit)
        withTimeout(2_000) { while (optimisticId in controller.state.value.pendingCardIds) delay(10) }
        assertTrue(controller.state.value.cards.isEmpty())
        assertTrue(controller.state.value.pendingCardIds.isEmpty())
        assertTrue(controller.state.value.toast?.isError == true)
        controller.close()
    }

    @Test
    fun optimisticCreatePartialChecklistFailureKeepsServerPartialWithoutDuplicates() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val gate = CompletableDeferred<Unit>()
        var checklistCalls = 0
        repo.createCardHandler = { _, title, _, id ->
            gate.await()
            CardView(card(id!!, "l1", "a1").copy(title = title))
        }
        repo.updateCardHandler = { cardId, patch ->
            CardView(card(cardId, "l1", "a1").copy(title = patch.title ?: "New", descriptionMd = patch.descriptionMd.orEmpty()))
        }
        repo.createChecklistHandler = { cardId, text ->
            checklistCalls++
            if (checklistCalls > 1) throw KntException("network", "lost")
            ChecklistItem(
                id = "cl-$text",
                cardId = cardId,
                text = text,
                position = "a1",
                createdAt = now,
                updatedAt = now,
            )
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        assertTrue(controller.createCardFull("l1", "New", "Desc", null, emptyList(), listOf("One", "Two")))
        val cardId = controller.state.value.cards.single().card.id
        gate.complete(Unit)
        withTimeout(2_000) { while (cardId in controller.state.value.pendingCardIds || controller.state.value.toast == null) delay(10) }
        val partial = controller.state.value.cards.single()
        assertEquals(cardId, partial.card.id)
        assertEquals(listOf("One"), partial.checklistItems.map { it.text })
        assertEquals(1, controller.state.value.cards.size)
        assertEquals(UiMessageKey.CardCreatedPartial, (controller.state.value.toast?.message as? UiMessage.Resource)?.key)
        assertTrue(controller.state.value.toast?.isError == true)
        controller.close()
    }

    @Test
    fun optimisticUpdatePatchesImmediatelyReconcilesAndBlocksDuplicateWhilePending() = runBlocking {
        val detail = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1").copy(title = "Old", descriptionMd = "Old desc"))),
        )
        val repo = FakeRepo(detail)
        val gate = CompletableDeferred<Unit>()
        val due = "2030-01-02T11:00:00Z"
        repo.updateCardHandler = { cardId, patch ->
            gate.await()
            CardView(
                card(cardId, "l1", "a1").copy(
                    title = patch.title ?: "Old",
                    descriptionMd = patch.descriptionMd ?: "",
                    dueAt = (patch.dueAt as? com.vabotham.core.PatchOpt.Set)?.value,
                    updatedAt = "2030-01-02T00:00:00Z",
                ),
                tagIds = patch.tagIds.orEmpty(),
            )
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        var closed = 0
        assertTrue(controller.updateCard("c1", "New", "New desc", due, listOf("t1"), onSuccess = { closed++ }))
        assertEquals(1, closed)
        val optimistic = controller.state.value.cards.single()
        assertEquals("New", optimistic.card.title)
        assertEquals("New desc", optimistic.card.descriptionMd)
        assertEquals(due, optimistic.card.dueAt)
        assertEquals(listOf("t1"), optimistic.tagIds)
        assertTrue("c1" in controller.state.value.pendingCardIds)
        withTimeout(2_000) { while (repo.updateCardCalls.isEmpty()) delay(10) }
        assertFalse(controller.updateCard("c1", "Again", "", null, emptyList()))
        assertEquals(1, repo.updateCardCalls.size)
        gate.complete(Unit)
        withTimeout(2_000) { while ("c1" in controller.state.value.pendingCardIds) delay(10) }
        val reconciled = controller.state.value.cards.single()
        assertEquals("New", reconciled.card.title)
        assertEquals("New desc", reconciled.card.descriptionMd)
        assertEquals(due, reconciled.card.dueAt)
        assertEquals(listOf("t1"), reconciled.tagIds)
        assertEquals("2030-01-02T00:00:00Z", reconciled.card.updatedAt)
        assertEquals(uiMessage(UiMessageKey.CardSaved), controller.state.value.toast?.message)
        controller.close()
    }

    @Test
    fun optimisticUpdateFailureRollsBackToOriginalAndShowsErrorToast() = runBlocking {
        val detail = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1").copy(title = "Old", descriptionMd = "Old desc"))),
        )
        val repo = FakeRepo(detail)
        val gate = CompletableDeferred<Unit>()
        repo.updateCardHandler = { _, _ ->
            gate.await()
            throw KntException("network", "offline")
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        assertTrue(controller.updateCard("c1", "New", "New desc", "2030-01-02T11:00:00Z", listOf("t1")))
        assertEquals("New", controller.state.value.cards.single().card.title)
        gate.complete(Unit)
        withTimeout(2_000) {
            while ("c1" in controller.state.value.pendingCardIds || controller.state.value.toast?.isError != true) {
                delay(10)
            }
        }
        val rolledBack = controller.state.value.cards.single()
        assertEquals("Old", rolledBack.card.title)
        assertEquals("Old desc", rolledBack.card.descriptionMd)
        assertEquals(null, rolledBack.card.dueAt)
        assertEquals(emptyList(), rolledBack.tagIds)
        assertTrue(controller.state.value.toast?.isError == true)
        controller.close()
    }

    @Test
    fun silentUpdateCardAutoSaveSkipsSavedToast() = runBlocking {
        val b = board()
        val l = lane("l1", "a1")
        val c = card("c1", "l1", "a1").copy(title = "Old", descriptionMd = "Old desc")
        val repo = FakeRepo(BoardDetail(board = b, lanes = listOf(l), cards = listOf(CardView(c)))).apply {
            updateCardHandler = { _, p ->
                CardView(c.copy(title = p.title ?: c.title, descriptionMd = p.descriptionMd ?: c.descriptionMd, dueAt = "2030-01-02T11:00:00Z"))
            }
        }
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        assertTrue(controller.updateCard("c1", "Auto title", "Auto desc", "2030-01-02T11:00:00Z", emptyList(), silentToast = true))
        withTimeout(2_000) {
            while ("c1" in controller.state.value.pendingCardIds) {
                delay(10)
            }
        }
        assertEquals("Auto title", controller.state.value.cards.single().card.title)
        assertEquals("Auto desc", controller.state.value.cards.single().card.descriptionMd)
        assertEquals(null, controller.state.value.toast)
        controller.close()
    }

    @Test
    fun saveCardAutoCoalescesAndFlushesQueuedEditsWhilePending() = runBlocking {
        val b = board()
        val l = lane("l1", "a1")
        val c = card("c1", "l1", "a1").copy(title = "Old", descriptionMd = "Initial")
        val firstGate = CompletableDeferred<Unit>()
        var callCount = 0
        val repo = FakeRepo(BoardDetail(board = b, lanes = listOf(l), cards = listOf(CardView(c)))).apply {
            updateCardHandler = { _, p ->
                callCount++
                if (callCount == 1) firstGate.await()
                CardView(
                    c.copy(
                        title = p.title ?: c.title,
                        descriptionMd = p.descriptionMd ?: c.descriptionMd,
                        dueAt = (p.dueAt as? PatchOpt.Set<*>)?.value as? String ?: c.dueAt,
                    ),
                )
            }
        }
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        // Start an in-flight update, then queue two rapid auto-saves (intermediate should coalesce).
        assertTrue(controller.saveCardAuto("c1", "Title 1", "Desc 1", null, emptyList()))
        assertTrue("c1" in controller.state.value.pendingCardIds)
        assertTrue(controller.saveCardAuto("c1", "Title 2", "Desc 2", null, emptyList()))
        assertTrue(controller.saveCardAuto("c1", "Title 3", "Desc 3", "2030-01-02T11:00:00Z", emptyList()))

        firstGate.complete(Unit)
        withTimeout(2_000) {
            while (repo.updateCardCalls.size < 2 || "c1" in controller.state.value.pendingCardIds) {
                delay(10)
            }
        }
        assertEquals(2, repo.updateCardCalls.size)
        assertEquals("Title 3", controller.state.value.cards.single().card.title)
        assertEquals("Desc 3", controller.state.value.cards.single().card.descriptionMd)
        assertEquals("2030-01-02T11:00:00Z", controller.state.value.cards.single().card.dueAt)
        assertEquals(null, controller.state.value.toast)
        controller.close()
    }

    @Test
    fun optimisticCreateCompletionAfterBoardSwitchDoesNotContaminateNewBoard() = runBlocking {
        val d1 = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val b2 = board().copy(id = "b2", name = "Board 2")
        val l2 = lane("l2", "a1").copy(boardId = "b2")
        val c2 = CardView(card("c2", "l2", "a1").copy(boardId = "b2"))
        val d2 = BoardDetail(board = b2, lanes = listOf(l2), cards = listOf(c2))
        val cache = InMemoryWorkspaceCache()
        val repo = FakeRepo(d1, boardDetails = mapOf("b1" to d1, "b2" to d2))
        val gate = CompletableDeferred<Unit>()
        var seenId: String? = null
        repo.createCardHandler = { _, title, _, id ->
            seenId = id
            gate.await()
            CardView(card(id!!, "l1", "a1").copy(title = title))
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = cache)
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        assertEquals("b1", controller.state.value.activeBoard?.id)

        assertTrue(controller.createCardFull("l1", "New", "", null, emptyList(), emptyList()))
        val optimisticId = controller.state.value.cards.single().card.id
        withTimeout(2_000) { while (seenId == null) delay(10) }
        assertTrue(optimisticId in controller.state.value.pendingCardIds)

        controller.selectBoard("b2")
        withTimeout(2_000) {
            while (controller.state.value.activeBoard?.id != "b2" || controller.state.value.viewState != WorkspaceViewState.Board) delay(10)
        }
        assertEquals(listOf("c2"), controller.state.value.cards.map { it.card.id })
        gate.complete(Unit)
        withTimeout(2_000) {
            while (controller.state.value.toast?.message != uiMessage(UiMessageKey.CardCreated)) delay(10)
        }
        assertEquals(listOf("c2"), controller.state.value.cards.map { it.card.id })
        assertTrue(controller.state.value.pendingCardIds.isEmpty())
        delay(350)
        assertEquals(listOf("c2"), cache.loadBoardDetail("u1", "b2")?.cards?.map { it.card.id })
        controller.close()
    }

    @Test
    fun optimisticUpdateCompletionAfterBoardSwitchDoesNotContaminateNewBoard() = runBlocking {
        val d1 = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1").copy(title = "Old"))),
        )
        val b2 = board().copy(id = "b2", name = "Board 2")
        val l2 = lane("l2", "a1").copy(boardId = "b2")
        val c2 = CardView(card("c2", "l2", "a1").copy(boardId = "b2", title = "Other"))
        val d2 = BoardDetail(board = b2, lanes = listOf(l2), cards = listOf(c2))
        val repo = FakeRepo(d1, boardDetails = mapOf("b1" to d1, "b2" to d2))
        val gate = CompletableDeferred<Unit>()
        var updateStarted = false
        repo.updateCardHandler = { cardId, patch ->
            updateStarted = true
            gate.await()
            CardView(card(cardId, "l1", "a1").copy(title = patch.title ?: "Old"))
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        assertTrue(controller.updateCard("c1", "New", "", null, emptyList()))
        withTimeout(2_000) { while (!updateStarted) delay(10) }
        assertTrue("c1" in controller.state.value.pendingCardIds)

        controller.selectBoard("b2")
        withTimeout(2_000) {
            while (controller.state.value.activeBoard?.id != "b2" || controller.state.value.viewState != WorkspaceViewState.Board) delay(10)
        }
        gate.complete(Unit)
        withTimeout(2_000) {
            while (controller.state.value.toast?.message != uiMessage(UiMessageKey.CardSaved)) delay(10)
        }
        assertEquals(listOf("c2"), controller.state.value.cards.map { it.card.id })
        assertEquals("Other", controller.state.value.cards.single().card.title)
        assertTrue(controller.state.value.pendingCardIds.isEmpty())
        controller.close()
    }

    @Test
    fun sessionSwitchClearsPendingOptimisticCards() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val gate = CompletableDeferred<Unit>()
        var createStarted = false
        repo.createCardHandler = { _, title, _, id ->
            createStarted = true
            gate.await()
            CardView(card(id!!, "l1", "a1").copy(title = title))
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        assertTrue(controller.createCardFull("l1", "New", "", null, emptyList(), emptyList()))
        withTimeout(2_000) { while (!createStarted) delay(10) }
        assertTrue(controller.state.value.pendingCardIds.isNotEmpty())

        controller.bindSession("u2", "u2@example.test")
        assertTrue(controller.state.value.pendingCardIds.isEmpty())
        assertEquals(emptyList(), controller.state.value.cards)
        awaitBoard(controller)
        gate.complete(Unit)
        delay(150)
        assertTrue(controller.state.value.pendingCardIds.isEmpty())
        assertTrue(controller.state.value.cards.isEmpty())
        controller.close()
    }

    @Test
    fun pendingCardGuardsValidationAndOfflineRejectionHold() = runBlocking {
        val cl1 = ChecklistItem(id = "cl1", cardId = "c1", text = "One", position = "a1", createdAt = now, updatedAt = now)
        val cl2 = ChecklistItem(id = "cl2", cardId = "c1", text = "Two", position = "a2", createdAt = now, updatedAt = now)
        val detail = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1"), lane("l2", "b1")),
            cards = listOf(CardView(card("c1", "l1", "a1").copy(title = "Old"), checklistItems = listOf(cl1, cl2))),
        )
        val repo = FakeRepo(detail)
        val gate = CompletableDeferred<Unit>()
        var checklistCalls = 0
        repo.createChecklistHandler = { cardId, text ->
            checklistCalls++
            ChecklistItem(id = "new-cl", cardId = cardId, text = text, position = "z1", createdAt = now, updatedAt = now)
        }
        repo.updateCardHandler = { _, patch ->
            gate.await()
            CardView(card("c1", "l1", "a1").copy(title = patch.title ?: "Old", descriptionMd = patch.descriptionMd ?: ""))
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        assertFalse(controller.createCardFull("l1", "   ", "", null, emptyList(), emptyList()))
        assertTrue(controller.state.value.formError != null)
        controller.clearFormError()
        assertFalse(controller.createCardFull("l1", "Okay", "", null, emptyList(), listOf("x".repeat(301))))
        assertTrue(controller.state.value.formError != null)
        controller.clearFormError()
        assertFalse(controller.updateCard("c1", "   ", "", null, emptyList()))
        assertTrue(controller.state.value.formError != null)
        assertTrue(controller.state.value.cards.single().card.title == "Old")
        assertTrue(controller.state.value.pendingCardIds.isEmpty())
        assertTrue(repo.createdCardIds.isEmpty())

        assertTrue(controller.updateCard("c1", "New", "Desc", "2030-01-02T11:00:00Z", listOf("t1")))
        assertTrue("c1" in controller.state.value.pendingCardIds)
        withTimeout(2_000) { while (repo.updateCardCalls.size < 1) delay(10) }

        assertFalse(controller.updateCard("c1", "Again", "", null, emptyList()))
        controller.moveCard("c1", "l2", null, null)
        controller.setCardArchived("c1", true)
        controller.deleteCard("c1")
        controller.addChecklistItem("c1", "Blocked")
        controller.toggleChecklistItem("c1", "cl1", true)
        controller.deleteChecklistItem("c1", "cl1")
        controller.updateChecklistItem("c1", "cl1", "Changed")
        controller.moveChecklistItem("c1", "cl2", true)
        controller.createReminder("c1", ReminderKind.AtDue, "2030-01-01T10:00:00Z", ReminderRepeat.None)
        controller.startFocus("c1", "Focus", 60)
        delay(120)

        val pendingCard = controller.state.value.cards.single()
        assertEquals("l1", pendingCard.card.laneId)
        assertEquals("a1", pendingCard.card.position)
        assertEquals("New", pendingCard.card.title)
        assertEquals(listOf("One", "Two"), pendingCard.checklistItems.sortedBy { it.position }.map { it.text })
        assertTrue(pendingCard.checklistItems.none { it.isDone })
        assertEquals(1, repo.updateCardCalls.size)
        assertTrue(controller.state.value.archivedCards.isEmpty())
        assertTrue(repo.deleteCardCalls.isEmpty())
        assertEquals(0, checklistCalls)
        assertTrue(repo.createdReminderKinds.isEmpty())
        assertFalse(controller.state.value.isSavingReminder)
        assertEquals(FocusState.Idle, controller.state.value.focus.state)

        gate.complete(Unit)
        withTimeout(2_000) { while ("c1" in controller.state.value.pendingCardIds) delay(10) }

        repo.offlineFlow.value = true
        withTimeout(2_000) { while (!controller.state.value.isOffline) delay(10) }
        assertFalse(controller.createCardFull("l1", "Offline", "", null, emptyList(), emptyList()))
        assertTrue(controller.state.value.toast?.isError == true)
        assertEquals(uiMessage(UiMessageKey.OfflineEditingDisabled), controller.state.value.toast?.message)
        assertFalse(controller.updateCard("c1", "Offline edit", "", null, emptyList()))
        assertTrue(repo.createdCardIds.isEmpty())
        assertTrue(controller.state.value.pendingCardIds.isEmpty())
        controller.close()
    }

    @Test
    fun optimisticUpdateSurvivesDeltaAndDefersCachePersistenceUntilConfirmed() = runBlocking {
        val boardWithRev = board().copy(syncRev = 1)
        val detail = BoardDetail(
            board = boardWithRev,
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1").copy(title = "Old"))),
        )
        val repo = FakeRepo(detail)
        val cache = InMemoryWorkspaceCache()
        val gate = CompletableDeferred<Unit>()
        repo.updateCardHandler = { cardId, patch ->
            gate.await()
            CardView(card(cardId, "l1", "a1").copy(title = patch.title ?: "Old", descriptionMd = patch.descriptionMd ?: ""))
        }
        repo.boardChanges = BoardChanges(
            syncRev = 2,
            cards = listOf(CardView(card("c1", "l1", "a1").copy(title = "Old"))),
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = cache)
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        delay(350)
        assertEquals("Old", cache.loadBoardDetail("u1", "b1")?.cards?.single()?.card?.title)

        assertTrue(controller.updateCard("c1", "New", "Desc", null, emptyList()))
        delay(350)
        assertEquals("Old", cache.loadBoardDetail("u1", "b1")?.cards?.single()?.card?.title)

        controller.refreshOnFocus()
        withTimeout(2_000) { while (repo.boardChangesSince.isEmpty()) delay(10) }
        delay(80)
        val afterDelta = controller.state.value.cards.single()
        assertEquals("New", afterDelta.card.title)
        assertEquals("Desc", afterDelta.card.descriptionMd)
        assertTrue("c1" in controller.state.value.pendingCardIds)
        assertEquals("Old", cache.loadBoardDetail("u1", "b1")?.cards?.single()?.card?.title)

        gate.complete(Unit)
        withTimeout(2_000) { while ("c1" in controller.state.value.pendingCardIds) delay(10) }
        assertEquals("New", controller.state.value.cards.single().card.title)
        delay(350)
        assertEquals("New", cache.loadBoardDetail("u1", "b1")?.cards?.single()?.card?.title)
        controller.close()
    }

    @Test
    fun partialCreatePatchFailureKeepsServerCardAndChecklistRecoveryUsesGetCard() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        repo.createCardHandler = { _, title, _, id ->
            CardView(card(id!!, "l1", "a1").copy(title = title))
        }
        repo.updateCardHandler = { _, _ -> throw KntException("network", "patch failed") }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        assertTrue(controller.createCardFull("l1", "Title", "Desc", null, emptyList(), emptyList()))
        val cardId = controller.state.value.cards.single().card.id
        withTimeout(2_000) { while (cardId in controller.state.value.pendingCardIds) delay(10) }
        val partial = controller.state.value.cards.single()
        assertEquals("Title", partial.card.title)
        assertEquals("", partial.card.descriptionMd)
        assertEquals(UiMessageKey.CardCreatedPartial, (controller.state.value.toast?.message as? UiMessage.Resource)?.key)
        assertTrue(controller.state.value.toast?.isError == true)
        controller.close()

        val repo2 = FakeRepo(detail)
        val committed = mutableListOf<ChecklistItem>()
        var createdId: String? = null
        repo2.createCardHandler = { _, title, _, id ->
            createdId = id
            CardView(card(id!!, "l1", "a1").copy(title = title))
        }
        repo2.createChecklistHandler = { cardId, text ->
            val item = ChecklistItem(id = "srv-cl1", cardId = cardId, text = text, position = "a1", createdAt = now, updatedAt = now)
            committed += item
            throw KntException("network", "response lost")
        }
        repo2.getCardOverride = { id ->
            if (id == createdId) {
                CardView(card(id, "l1", "a1").copy(title = "Title"), checklistItems = committed.toList())
            } else null
        }
        val controller2 = BoardController(repo2, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller2.bindSession("u1", "u@example.test")
        awaitBoard(controller2)
        assertTrue(controller2.createCardFull("l1", "Title", "", null, emptyList(), listOf("Committed")))
        val partialId = controller2.state.value.cards.single().card.id
        withTimeout(2_000) { while (partialId in controller2.state.value.pendingCardIds) delay(10) }
        val recovered = controller2.state.value.cards.single()
        assertEquals(listOf("srv-cl1"), recovered.checklistItems.map { it.id })
        assertEquals(listOf("Committed"), recovered.checklistItems.map { it.text })
        assertEquals(UiMessageKey.CardCreatedPartial, (controller2.state.value.toast?.message as? UiMessage.Resource)?.key)
        controller2.close()
    }

    @Test
    fun offlineSelectBoardClearsPendingCardIdsAndAllowsCachePersistence() = runBlocking {
        val d1 = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1"))),
        )
        val b2 = board().copy(id = "b2", name = "Board 2")
        val l2 = lane("l2", "a1").copy(boardId = "b2")
        val c2 = CardView(card("c2", "l2", "a1").copy(boardId = "b2"))
        val d2 = BoardDetail(board = b2, lanes = listOf(l2), cards = listOf(c2))
        val cache = InMemoryWorkspaceCache()
        cache.saveBoards("u1", listOf(d1.board, b2))
        cache.saveBoardDetail("u1", d2)
        val repo = FakeRepo(d1, boardDetails = mapOf("b1" to d1, "b2" to d2))
        val gate = CompletableDeferred<Unit>()
        var createStarted = false
        repo.createCardHandler = { _, title, _, id ->
            createStarted = true
            gate.await()
            CardView(card(id!!, "l1", "a1").copy(title = title))
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = cache)
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        assertTrue(controller.createCardFull("l1", "Pending", "", null, emptyList(), emptyList()))
        withTimeout(2_000) { while (!createStarted) delay(10) }
        assertTrue(controller.state.value.pendingCardIds.isNotEmpty())

        repo.offlineFlow.value = true
        withTimeout(2_000) { while (!controller.state.value.isOffline) delay(10) }
        controller.selectBoard("b2")
        assertEquals("b2", controller.state.value.activeBoard?.id)
        assertEquals(listOf("c2"), controller.state.value.cards.map { it.card.id })
        assertTrue(controller.state.value.pendingCardIds.isEmpty())

        gate.complete(Unit)
        delay(400)
        assertEquals(listOf("c2"), controller.state.value.cards.map { it.card.id })
        assertTrue(controller.state.value.pendingCardIds.isEmpty())
        assertEquals(listOf("c2"), cache.loadBoardDetail("u1", "b2")?.cards?.map { it.card.id })
        controller.close()
    }

    @Test
    fun deltaArchiveAndDeleteTombstonesCancelPendingReconciliationWithoutDuplicates() = runBlocking {
        val archivedCard = CardView(card("c1", "l1", "a1").copy(title = "Old", isArchived = true))
        val d1 = BoardDetail(
            board = board().copy(syncRev = 1),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1").copy(title = "Old"))),
        )
        val repo = FakeRepo(d1)
        val gate = CompletableDeferred<Unit>()
        repo.updateCardHandler = { cardId, patch ->
            gate.await()
            CardView(card(cardId, "l1", "a1").copy(title = patch.title ?: "Old"))
        }
        repo.boardChanges = BoardChanges(syncRev = 2, cards = listOf(archivedCard))
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        controller.loadArchivedCards()
        withTimeout(2_000) { while (!controller.state.value.archivedLoaded) delay(10) }
        assertTrue(controller.updateCard("c1", "Updated", "", null, emptyList()))
        assertTrue("c1" in controller.state.value.pendingCardIds)
        controller.refreshOnFocus()
        withTimeout(2_000) {
            while (repo.boardChangesSince.isEmpty() || "c1" in controller.state.value.pendingCardIds) delay(10)
        }
        assertTrue(controller.state.value.cards.none { it.card.id == "c1" })
        assertEquals(listOf("c1"), controller.state.value.archivedCards.map { it.card.id })
        gate.complete(Unit)
        delay(120)
        assertTrue(controller.state.value.cards.none { it.card.id == "c1" })
        assertEquals(listOf("c1"), controller.state.value.archivedCards.map { it.card.id })
        assertTrue(controller.state.value.pendingCardIds.isEmpty())
        controller.close()

        val repo2 = FakeRepo(d1)
        val gate2 = CompletableDeferred<Unit>()
        repo2.updateCardHandler = { cardId, patch ->
            gate2.await()
            CardView(card(cardId, "l1", "a1").copy(title = patch.title ?: "Old"))
        }
        repo2.boardChanges = BoardChanges(syncRev = 2, deletedIds = listOf("c1"))
        val controller2 = BoardController(repo2, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller2.bindSession("u1", "u@example.test")
        awaitBoard(controller2)
        assertTrue(controller2.updateCard("c1", "Updated", "", null, emptyList()))
        controller2.refreshOnFocus()
        withTimeout(2_000) {
            while (repo2.boardChangesSince.isEmpty() || "c1" in controller2.state.value.pendingCardIds) delay(10)
        }
        assertTrue(controller2.state.value.cards.isEmpty())
        gate2.complete(Unit)
        delay(120)
        assertTrue(controller2.state.value.cards.isEmpty())
        assertTrue(controller2.state.value.pendingCardIds.isEmpty())
        controller2.close()

        val dLane = BoardDetail(
            board = board().copy(syncRev = 1),
            lanes = listOf(lane("l1", "a1"), lane("l2", "b1")),
        )
        val repo3 = FakeRepo(dLane)
        val gate3 = CompletableDeferred<Unit>()
        repo3.createCardHandler = { _, title, _, id ->
            gate3.await()
            CardView(card(id!!, "l1", "a1").copy(title = title))
        }
        repo3.boardChanges = BoardChanges(syncRev = 2, deletedIds = listOf("l1"))
        val controller3 = BoardController(repo3, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller3.bindSession("u1", "u@example.test")
        awaitBoard(controller3)
        assertTrue(controller3.createCardFull("l1", "Pending", "", null, emptyList(), emptyList()))
        controller3.refreshOnFocus()
        withTimeout(2_000) {
            while (repo3.boardChangesSince.isEmpty() || controller3.state.value.pendingCardIds.isNotEmpty()) delay(10)
        }
        assertEquals(listOf("l2"), controller3.state.value.lanes.map { it.id })
        assertTrue(controller3.state.value.cards.isEmpty())
        gate3.complete(Unit)
        delay(120)
        assertTrue(controller3.state.value.cards.isEmpty())
        assertTrue(controller3.state.value.pendingCardIds.isEmpty())
        controller3.close()
    }

    @Test
    fun fullReloadPrunesPendingUpdatesMissingFromDetailAndPendingCreatesInDeletedLanes() = runBlocking {
        val initial = BoardDetail(
            board = board().copy(syncRev = 1),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1").copy(title = "Old"))),
        )
        val repo = FakeRepo(initial)
        val gate = CompletableDeferred<Unit>()
        repo.updateCardHandler = { cardId, patch ->
            gate.await()
            CardView(card(cardId, "l1", "a1").copy(title = patch.title ?: "Old"))
        }
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        assertTrue(controller.updateCard("c1", "Updated", "", null, emptyList()))
        repo.getBoardOverride = { id ->
            if (id == "b1") {
                BoardDetail(
                    board = board().copy(syncRev = 2),
                    lanes = listOf(lane("l1", "a1")),
                    cards = emptyList(),
                )
            } else null
        }
        controller.loadWorkspace(selectBoardId = "b1")
        withTimeout(2_000) {
            while (controller.state.value.viewState != WorkspaceViewState.Board || controller.state.value.pendingCardIds.isNotEmpty()) delay(10)
        }
        assertTrue(controller.state.value.cards.isEmpty())
        assertTrue(controller.state.value.pendingCardIds.isEmpty())
        gate.complete(Unit)
        delay(120)
        assertTrue(controller.state.value.cards.isEmpty())
        controller.close()

        val initialSilent = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1").copy(title = "Old"))),
        )
        val repo2 = FakeRepo(initialSilent)
        val gate2 = CompletableDeferred<Unit>()
        repo2.updateCardHandler = { cardId, patch ->
            gate2.await()
            CardView(card(cardId, "l1", "a1").copy(title = patch.title ?: "Old"))
        }
        val controller2 = BoardController(repo2, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller2.bindSession("u1", "u@example.test")
        awaitBoard(controller2)
        assertTrue(controller2.updateCard("c1", "Updated", "", null, emptyList()))
        repo2.getBoardOverride = { id ->
            if (id == "b1") {
                BoardDetail(
                    board = board().copy(syncRev = 2),
                    lanes = listOf(lane("l1", "a1")),
                    cards = emptyList(),
                )
            } else null
        }
        val before = repo2.getBoardCalls
        controller2.refreshOnFocus()
        withTimeout(2_000) {
            while (repo2.getBoardCalls <= before || controller2.state.value.pendingCardIds.isNotEmpty()) delay(10)
        }
        assertTrue(controller2.state.value.cards.isEmpty())
        gate2.complete(Unit)
        delay(120)
        assertTrue(controller2.state.value.cards.isEmpty())
        controller2.close()

        val laneDetail = BoardDetail(
            board = board().copy(syncRev = 1),
            lanes = listOf(lane("l1", "a1"), lane("l2", "b1")),
        )
        val repo3 = FakeRepo(laneDetail)
        val gate3 = CompletableDeferred<Unit>()
        repo3.createCardHandler = { _, title, _, id ->
            gate3.await()
            CardView(card(id!!, "l1", "a1").copy(title = title))
        }
        val controller3 = BoardController(repo3, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller3.bindSession("u1", "u@example.test")
        awaitBoard(controller3)
        assertTrue(controller3.createCardFull("l1", "Pending", "", null, emptyList(), emptyList()))
        repo3.getBoardOverride = { id ->
            if (id == "b1") {
                BoardDetail(
                    board = board().copy(syncRev = 2),
                    lanes = listOf(lane("l2", "b1")),
                    cards = emptyList(),
                )
            } else null
        }
        controller3.loadWorkspace(selectBoardId = "b1")
        withTimeout(2_000) {
            while (controller3.state.value.viewState != WorkspaceViewState.Board || controller3.state.value.pendingCardIds.isNotEmpty()) delay(10)
        }
        assertEquals(listOf("l2"), controller3.state.value.lanes.map { it.id })
        assertTrue(controller3.state.value.cards.isEmpty())
        gate3.complete(Unit)
        delay(120)
        assertTrue(controller3.state.value.cards.isEmpty())
        assertTrue(controller3.state.value.pendingCardIds.isEmpty())
        controller3.close()
    }

    @Test
    fun boardPrefixCreateUpdateImportValidationAndMapping() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = BoardController(repo, scope = scope, dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        controller.createBoard("Emoji Board", BoardTemplate.Blank, null, false, "icon", "emoji", "🚀", "grid", "Team goals") {}
        withTimeout(2_000) { while (repo.createdBoardPrefixes.isEmpty()) delay(10) }
        assertEquals(Triple("icon", "emoji", "🚀"), repo.createdBoardPrefixes.single())
        withTimeout(2_000) { while (controller.state.value.isSaving) delay(10) }
        val created = controller.state.value.activeBoard
        assertEquals("icon", created?.prefixMode)
        assertEquals("emoji", created?.iconKind)
        assertEquals("🚀", created?.iconValue)
        assertEquals("grid", created?.backgroundPreset)
        assertEquals("Team goals", created?.description)

        val createdBeforeInvalid = repo.createdBoardPrefixes.size
        controller.createBoard("Bad Board", BoardTemplate.Blank, null, false, "icon", "builtin", "star") {}
        withTimeout(2_000) { while (controller.state.value.formError == null) delay(10) }
        assertEquals(createdBeforeInvalid, repo.createdBoardPrefixes.size)
        withTimeout(2_000) { while (controller.state.value.isSaving) delay(10) }
        controller.clearFormError()

        controller.updateBoard("b1", "Renamed", null, "icon", "emoji", "🎯", description = "Updated summary") {}
        withTimeout(2_000) { while (repo.updatedBoardPatches.isEmpty()) delay(10) }
        val emojiPatch = repo.updatedBoardPatches.single()
        assertEquals(PatchOpt.Set("icon"), emojiPatch.prefixMode)
        assertEquals(PatchOpt.Set("emoji"), emojiPatch.iconKind)
        assertEquals(PatchOpt.Set("🎯"), emojiPatch.iconValue)
        assertEquals(null, emojiPatch.backgroundPreset)
        assertEquals("Updated summary", emojiPatch.description)
        withTimeout(2_000) { while (controller.state.value.isSaving) delay(10) }
        assertEquals("🎯", controller.state.value.activeBoard?.iconValue)
        assertEquals("Updated summary", controller.state.value.activeBoard?.description)

        controller.updateBoard("b1", "Renamed", null, "color", null, null, backgroundPreset = "dot_grid") {}
        withTimeout(2_000) { while (repo.updatedBoardPatches.size < 2) delay(10) }
        val colorPatch = repo.updatedBoardPatches[1]
        assertEquals(PatchOpt.Set("color"), colorPatch.prefixMode)
        assertEquals(PatchOpt.Clear, colorPatch.iconKind)
        assertEquals(PatchOpt.Clear, colorPatch.iconValue)
        assertEquals("dot_grid", colorPatch.backgroundPreset)
        withTimeout(2_000) { while (controller.state.value.isSaving) delay(10) }
        assertEquals("color", controller.state.value.activeBoard?.prefixMode)
        assertEquals(null, controller.state.value.activeBoard?.iconValue)

        controller.importTrelloBoard("Imported", null, false, "{}", "icon", "emoji", "📌", "From Trello", "diagonal") {}
        withTimeout(2_000) { while (repo.importedBoardPrefixes.isEmpty()) delay(10) }
        assertEquals(Triple("icon", "emoji", "📌"), repo.importedBoardPrefixes.single())
        withTimeout(2_000) { while (controller.state.value.isSaving) delay(10) }
        assertEquals("From Trello", controller.state.value.activeBoard?.description)
        assertEquals("diagonal", controller.state.value.activeBoard?.backgroundPreset)
        controller.close()
    }

    @Test
    fun selectBoardFailureClearsKeepAgendaOpenPendingAndRestoresAgendaView() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        repo.getBoardOverride = { id ->
            if (id == "b2") throw KntException("network", "board load failed") else null
        }
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        controller.requestOpenCard("b2", "c2", keepAgendaOpen = true)
        controller.selectBoard("b2")
        withTimeout(2_000) { while (controller.state.value.toast?.isError != true) delay(10) }
        assertEquals("b1", controller.state.value.activeBoard?.id)
        assertEquals(WorkspaceViewState.Board, controller.state.value.viewState)
        assertEquals(null, controller.state.value.pendingOpenCard)
        assertTrue(controller.state.value.toast?.isError == true)
        controller.close()
    }

    @Test
    fun agendaRefreshOnlyScheduledWhileAgendaVisible() = runBlocking {
        val detail = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1")),
            cards = listOf(CardView(card("c1", "l1", "a1"))),
        )
        val repo = FakeRepo(detail)
        repo.updateCardHandler = { cardId, patch ->
            CardView(card(cardId, "l1", "a1").copy(title = patch.title ?: "Old"))
        }
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        withTimeout(2_000) { while (!controller.state.value.agendaLoaded) delay(10) }
        val initialAgendaCalls = repo.agendaCalls

        controller.setAgendaVisible(false)
        assertTrue(controller.updateCard("c1", "Hidden edit", "", null, emptyList()))
        withTimeout(2_000) { while ("c1" in controller.state.value.pendingCardIds) delay(10) }
        delay(300L)
        assertEquals(initialAgendaCalls, repo.agendaCalls)

        controller.setAgendaVisible(true)
        assertTrue(controller.updateCard("c1", "Visible edit", "", null, emptyList()))
        withTimeout(2_000) { while (repo.agendaCalls <= initialAgendaCalls) delay(10) }
        assertEquals(initialAgendaCalls + 1, repo.agendaCalls)
        controller.close()
    }

    @Test
    fun agendaLoadsCachesAndReschedulesOverdueCard() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val overdue = "2020-01-01T10:00:00Z"
        val agendaCard = AgendaCard(
            card = card("c1", "l1", "a1").copy(title = "Old due", dueAt = overdue),
            boardName = "Board",
            laneName = "l1",
            doneLaneId = "l1",
        )
        repo.agendaResponse = AgendaResponse(overdueCount = 1, todayCount = 0, cards = listOf(agendaCard))
        val cache = InMemoryWorkspaceCache()
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = cache)
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        withTimeout(2_000) { while (!controller.state.value.agendaLoaded || controller.state.value.agenda == null) delay(10) }
        assertEquals(1, controller.state.value.agenda?.overdueCount)
        assertEquals("c1", controller.state.value.agenda?.cards?.single()?.card?.id)
        assertEquals(1, cache.loadAgenda("u1")?.overdueCount)

        val nowBefore = UtcTime.nowEpochSeconds()
        var seenPatch: CardPatch? = null
        repo.updateCardHandler = { cardId, patch ->
            seenPatch = patch
            CardView(card(cardId, "l1", "a1").copy(title = "Old due", dueAt = (patch.dueAt as? PatchOpt.Set)?.value))
        }
        controller.rescheduleAgendaCardToToday(controller.state.value.agenda!!.cards.single())
        withTimeout(2_000) { while (seenPatch == null) delay(10) }
        val dueSet = seenPatch?.dueAt as? PatchOpt.Set
        assertTrue(dueSet != null)
        assertTrue(dueSet.value.endsWith("Z"))
        val dueEpoch = UtcTime.parseUtcEpochSecs(dueSet.value) ?: 0L
        assertTrue(dueEpoch >= nowBefore, "rescheduled due time should not be in the past: ${dueSet.value}")
        withTimeout(2_000) { while (controller.state.value.isSaving) delay(10) }
        controller.close()
    }

    @Test
    fun agendaRollbackAndMoveToDoneGuardsHold() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val overdue = "2020-01-01T10:00:00Z"
        val agendaCard = AgendaCard(
            card = card("c1", "l1", "a1").copy(title = "Old due", dueAt = overdue),
            boardName = "Board",
            laneName = "l1",
            doneLaneId = "l1",
        )
        repo.agendaResponse = AgendaResponse(overdueCount = 1, cards = listOf(agendaCard))
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        withTimeout(2_000) { while (controller.state.value.agenda == null) delay(10) }

        val gate = CompletableDeferred<Unit>()
        repo.updateCardHandler = { _, _ ->
            gate.await()
            throw KntException("network", "offline")
        }
        val current = controller.state.value.agenda!!.cards.single()
        controller.rescheduleAgendaCardToToday(current)
        withTimeout(2_000) { while (repo.updateCardCalls.isEmpty()) delay(10) }
        // Duplicate tap while in-flight is ignored.
        controller.rescheduleAgendaCardToToday(current)
        delay(50)
        assertEquals(1, repo.updateCardCalls.size)
        gate.complete(Unit)
        withTimeout(2_000) { while (controller.state.value.toast == null) delay(10) }
        assertEquals(overdue, controller.state.value.agenda?.cards?.firstOrNull()?.card?.dueAt)

        val moveGate = CompletableDeferred<Unit>()
        repo.moveCardHandler = { cardId, targetLane, _, _ ->
            moveGate.await()
            if (targetLane == "fail") throw KntException("network", "offline")
            card(cardId, targetLane, "a2")
        }
        repo.agendaResponse = AgendaResponse(overdueCount = 1, cards = listOf(current.copy(doneLaneId = "fail")))
        controller.loadAgenda(force = true)
        withTimeout(2_000) { while (controller.state.value.agendaLoading) delay(10) }
        val previousToastId = controller.state.value.toast?.id
        controller.moveAgendaCardToDone(controller.state.value.agenda!!.cards.single())
        moveGate.complete(Unit)
        withTimeout(2_000) {
            while (controller.state.value.toast?.id == previousToastId || "agenda_card_c1" in controller.state.value.inFlightIds) delay(10)
        }
        assertEquals(listOf("c1"), controller.state.value.agenda?.cards?.map { it.card.id })
        controller.close()
    }

    @Test
    fun agendaOfflineWithoutCacheShowsErrorAndCachedFallbackKeepsError() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val cache = InMemoryWorkspaceCache()
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = cache)
        val gate = CompletableDeferred<Unit>()
        repo.agendaGate = gate
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        withTimeout(2_000) { while (!controller.state.value.agendaLoading) delay(10) }
        cache.wipeUser("u1")
        repo.offlineFlow.value = true
        withTimeout(2_000) { while (!controller.state.value.isOffline) delay(10) }
        controller.loadAgenda(force = true)
        assertEquals(UiMessageKey.AgendaNotCached, (controller.state.value.agendaError as? UiMessage.Resource)?.key)
        assertEquals(null, controller.state.value.agenda)
        gate.complete(Unit)
        controller.close()
    }

    @Test
    fun agendaCachedFallbackKeepsErrorAndPreservesNewerInMemoryState() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val cache = InMemoryWorkspaceCache()
        val cached = AgendaResponse(overdueCount = 2)
        cache.saveAgenda("u1", cached)
        val repoOffline = FakeRepo(detail)
        repoOffline.agendaError = KntException("network", "offline")
        val controllerOffline = BoardController(repoOffline, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = cache)
        controllerOffline.bindSession("u1", "u@example.test")
        awaitBoard(controllerOffline)
        withTimeout(2_000) { while (!controllerOffline.state.value.agendaLoaded || controllerOffline.state.value.agendaLoading) delay(10) }
        assertEquals(2, controllerOffline.state.value.agenda?.overdueCount)
        assertEquals("network", (controllerOffline.state.value.agendaError as? UiMessage.Error)?.code)
        controllerOffline.close()

        val repo = FakeRepo(detail)
        val overdue = "2020-01-01T10:00:00Z"
        val agendaCard = AgendaCard(
            card = card("c1", "l1", "a1").copy(title = "Old due", dueAt = overdue),
            boardName = "Board",
            laneName = "l1",
        )
        repo.agendaResponse = AgendaResponse(overdueCount = 1, cards = listOf(agendaCard))
        val cache2 = InMemoryWorkspaceCache()
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = cache2)
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        withTimeout(2_000) { while (!controller.state.value.agendaLoaded || controller.state.value.agendaLoading) delay(10) }
        repo.updateCardHandler = { cardId, patch ->
            CardView(card(cardId, "l1", "a1").copy(title = "Old due", dueAt = (patch.dueAt as? PatchOpt.Set)?.value))
        }
        repo.agendaError = KntException("network", "offline")
        controller.rescheduleAgendaCardToToday(controller.state.value.agenda!!.cards.single())
        withTimeout(2_000) { while (controller.state.value.agendaError == null) delay(10) }
        val preservedDue = controller.state.value.agenda?.cards?.single()?.card?.dueAt
        assertTrue(preservedDue != null && preservedDue != overdue)
        controller.close()
    }

    @Test
    fun agendaMoveToDoneKeepsCardWithActiveReminderOptimistically() = runBlocking {
        val detail = BoardDetail(board = board(), lanes = listOf(lane("l1", "a1")))
        val repo = FakeRepo(detail)
        val overdue = "2020-01-01T10:00:00Z"
        val activeRem = Reminder(
            id = "r1",
            userId = "u1",
            cardId = "c1",
            kind = com.vabotham.core.ReminderKind.Custom,
            triggerAt = overdue,
            createdAt = overdue,
            updatedAt = overdue,
        )
        val agendaCard = AgendaCard(
            card = card("c1", "l1", "a1").copy(title = "Has reminder", dueAt = overdue),
            boardName = "Board",
            laneName = "l1",
            doneLaneId = "l_done",
            reminders = listOf(activeRem),
        )
        repo.agendaResponse = AgendaResponse(overdueCount = 1, cards = listOf(agendaCard))
        val gate = CompletableDeferred<Unit>()
        repo.moveCardHandler = { cardId, targetLane, _, _ ->
            gate.await()
            card(cardId, targetLane, "a2")
        }
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        withTimeout(2_000) { while (controller.state.value.agenda == null) delay(10) }
        controller.moveAgendaCardToDone(controller.state.value.agenda!!.cards.single())
        withTimeout(2_000) { while ("agenda_card_c1" !in controller.state.value.inFlightIds) delay(10) }
        assertEquals(listOf("c1"), controller.state.value.agenda?.cards?.map { it.card.id })
        gate.complete(Unit)
        withTimeout(2_000) { while ("agenda_card_c1" in controller.state.value.inFlightIds) delay(10) }
        controller.close()
    }

    @Test
    fun deleteAccountWipesSessionOnSuccessAndPreservesSessionOnFailure() = runBlocking {
        val repo = FakeRepo(BoardDetail(board = board(), lanes = listOf(lane("l1", "a1"))))
        val cache = InMemoryWorkspaceCache()
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = cache)
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        repo.deleteAccountError = com.vabotham.core.KntException("upstream_error", "temporary failure")
        val err = controller.deleteAccount()
        assertTrue(err != null)
        assertEquals(1, repo.deleteAccountCalls)
        assertEquals("b1", controller.state.value.activeBoard?.id)

        repo.deleteAccountError = null
        val ok = controller.deleteAccount()
        assertEquals(null, ok)
        assertEquals(2, repo.deleteAccountCalls)
        assertEquals(null, controller.state.value.activeBoard)
        assertTrue(controller.state.value.boards.isEmpty())
        controller.close()
    }

    @Test
    fun crossBoardFocusSseAndEmptyFocusCardsRefreshProperly() = runBlocking {
        val boardA = board()
        val boardB = board().copy(id = "b2", name = "Other")
        val laneA = lane("l1", "a1")
        val laneB = lane("l2", "a1").copy(boardId = "b2")
        val repo = FakeRepo(
            detail = BoardDetail(board = boardA, lanes = listOf(laneA)),
            boardDetails = mapOf(
                "b1" to BoardDetail(board = boardA, lanes = listOf(laneA)),
                "b2" to BoardDetail(board = boardB, lanes = listOf(laneB)),
            ),
        )
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        // Load focus cards initially returning an EMPTY page, plus stats and sessions.
        repo.listFocusCardsHandler = { _, _, _ -> Page(items = emptyList(), hasMore = false) }
        controller.loadFocusCards(null)
        controller.loadFocusStats(7)
        controller.loadFocusSessions(loadMore = false)
        withTimeout(2_000) {
            while (!controller.state.value.focusCardsLoaded || controller.state.value.focusStats == null || !controller.state.value.focusSessionsLoaded) {
                delay(10)
            }
        }
        val statsBefore = repo.focusStatsRequests.size
        val sessionsBefore = repo.listFocusSessionsCalls
        val cardsBefore = repo.listFocusCardsCalls
        assertEquals(20, repo.listFocusSessionsLimits.last())

        // Emit a focus SSE event for board B followed immediately by a card event for board C (coalesced).
        repo.eventsFlow.emit(SseMessage.Event(boardId = "b2", entity = "focus", op = "upsert", rev = 10))
        repo.eventsFlow.emit(SseMessage.Event(boardId = "b3", entity = "card", op = "upsert", rev = 11))
        withTimeout(2_000) {
            while (repo.focusStatsRequests.size <= statsBefore || repo.listFocusSessionsCalls <= sessionsBefore || repo.listFocusCardsCalls <= cardsBefore) {
                delay(15)
            }
        }

        // Empty loaded focusCards must still refresh on refreshOnFocus().
        val cardsBeforeFocusRefresh = repo.listFocusCardsCalls
        controller.refreshOnFocus()
        withTimeout(2_000) {
            while (repo.listFocusCardsCalls <= cardsBeforeFocusRefresh) delay(15)
        }

        // Local mutation marks focusCardsDirty = true, and pagination merges without duplicates.
        val fc1 = FocusCardItem(id = "c1", boardId = "b1", boardName = "Board", laneId = "l1", laneName = "l1", title = "One", position = "a1")
        val fc2 = FocusCardItem(id = "c2", boardId = "b2", boardName = "Other", laneId = "l2", laneName = "l2", title = "Two", position = "a2")
        repo.listFocusCardsHandler = { _, cursor, _ ->
            if (cursor == null) Page(items = listOf(fc1), nextCursor = "1", hasMore = true)
            else Page(items = listOf(fc1, fc2), nextCursor = null, hasMore = false)
        }
        controller.loadFocusCards(null, loadMore = false)
        withTimeout(2_000) { while (!controller.state.value.focusCardsHasMore) delay(10) }
        assertEquals(listOf("c1"), controller.state.value.focusCards.map { it.id })
        controller.loadFocusCards(null, loadMore = true)
        withTimeout(2_000) { while (controller.state.value.focusCards.size < 2) delay(10) }
        assertEquals(listOf("c1", "c2"), controller.state.value.focusCards.map { it.id })
        assertFalse(controller.state.value.focusCardsHasMore)

        // notifyCardNotFound emits localized not_found error toast.
        controller.notifyCardNotFound()
        assertEquals(UiMessage.Error("not_found"), controller.state.value.toast?.message)
        assertTrue(controller.state.value.toast?.isError == true)

        controller.close()
    }

    @Test
    fun focusCardsInitialServerErrorPreservesUnloadedStateAndSetsError() = runBlocking {
        val repo = FakeRepo(BoardDetail(board = board(), lanes = listOf(lane("l1", "a1"))))
        repo.listFocusCardsHandler = { _, _, _ -> throw KntException("internal_error", "boom") }
        val controller = BoardController(repo, scope = CoroutineScope(SupervisorJob() + Dispatchers.Default), dueTickMs = 10_000, cache = InMemoryWorkspaceCache())
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)

        controller.loadFocusCards(null)
        withTimeout(2_000) {
            while (controller.state.value.focusCardsLoading || controller.state.value.focusCardsError == null) {
                delay(10)
            }
        }
        assertFalse(controller.state.value.focusCardsLoaded)
        assertEquals(UiMessage.Error("internal_error"), controller.state.value.focusCardsError)

        // Retry succeeds and clears error.
        val fc = FocusCardItem(id = "c1", boardId = "b1", boardName = "Board", laneId = "l1", laneName = "l1", title = "One", position = "a1")
        repo.listFocusCardsHandler = { _, _, _ -> Page(items = listOf(fc)) }
        controller.loadFocusCards(null)
        withTimeout(2_000) {
            while (!controller.state.value.focusCardsLoaded) delay(10)
        }
        assertEquals(null, controller.state.value.focusCardsError)
        assertEquals(listOf("c1"), controller.state.value.focusCards.map { it.id })

        // Load-more error preserves loaded list and shows error toast.
        repo.listFocusCardsHandler = { _, cursor, _ ->
            if (cursor == null) Page(items = listOf(fc), nextCursor = "1", hasMore = true)
            else throw KntException("internal_error", "boom")
        }
        controller.loadFocusCards(null, loadMore = false)
        withTimeout(2_000) { while (!controller.state.value.focusCardsHasMore) delay(10) }
        controller.loadFocusCards(null, loadMore = true)
        withTimeout(2_000) {
            while (controller.state.value.focusCardsLoadingMore || controller.state.value.toast?.isError != true) delay(10)
        }
        assertEquals(listOf("c1"), controller.state.value.focusCards.map { it.id })
        assertEquals(UiMessage.Error("internal_error"), controller.state.value.toast?.message)
        assertEquals(null, controller.state.value.focusCardsError)

        controller.close()
    }

    @Test
    fun crossDeviceArchiveAndRestoreOnNonActiveBoardRefreshesActiveReminders() = runBlocking {
        val trigger = UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() - 5)
        val boardBReminder = reminder("r-b2", "c-b2", trigger)
        val detail = BoardDetail(
            board = board(),
            lanes = listOf(lane("l1", "a1")),
        )
        val repo = FakeRepo(detail, listOf(boardBReminder))
        val hooks = RecordingHooks()
        val cache = InMemoryWorkspaceCache()
        val controller = BoardController(
            repo,
            hooks,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            dueTickMs = 10_000,
            cache = cache,
        )
        controller.bindSession("u1", "u@example.test")
        awaitBoard(controller)
        withTimeout(2_000) { while (controller.state.value.reminders.none { it.id == "r-b2" }) delay(10) }

        repo.activeReminders = emptyList()
        repo.eventsFlow.emit(SseMessage.Event(boardId = "b2", entity = "card", entityId = "c-b2", op = "upsert", rev = 5))
        withTimeout(3_000) {
            while (controller.state.value.reminders.any { it.id == "r-b2" } ||
                controller.state.value.dueReminders.any { it.id == "r-b2" }
            ) {
                delay(10)
            }
        }
        assertTrue(hooks.lastSyncedReminders.none { it.id == "r-b2" })
        assertTrue(cache.loadReminders("u1").orEmpty().none { it.id == "r-b2" })

        repo.activeReminders = listOf(boardBReminder)
        repo.eventsFlow.emit(SseMessage.Event(boardId = "b2", entity = "card", entityId = "c-b2", op = "upsert", rev = 6))
        withTimeout(3_000) { while (controller.state.value.reminders.none { it.id == "r-b2" }) delay(10) }
        assertTrue(controller.state.value.dueReminders.any { it.id == "r-b2" })
        assertTrue(hooks.lastSyncedReminders.any { it.id == "r-b2" })
        assertTrue(cache.loadReminders("u1").orEmpty().any { it.id == "r-b2" })
        controller.close()
    }
}
