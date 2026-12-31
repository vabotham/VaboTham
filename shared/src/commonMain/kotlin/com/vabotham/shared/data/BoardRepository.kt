package com.vabotham.shared.data

import com.vabotham.core.AgendaResponse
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
import com.vabotham.core.KntException
import com.vabotham.core.Lane
import com.vabotham.core.LaneDeleteMode
import com.vabotham.core.LanePatch
import com.vabotham.core.FocusCardItem
import com.vabotham.core.FocusSession
import com.vabotham.core.FocusStats
import com.vabotham.core.Page
import com.vabotham.core.Reminder
import com.vabotham.core.ReminderKind
import com.vabotham.core.ReminderRepeat
import com.vabotham.core.Tag
import com.vabotham.core.TagPatch
import com.vabotham.core.TelemetryErrorEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Cloud-synchronized workspace API contract backed by the Ktor backend. */
interface BoardRepository {
    val isOffline: StateFlow<Boolean>
    val lastSyncedAt: StateFlow<Long>
    fun observeEvents(): Flow<SseMessage>
    fun clearTokenCache()

    suspend fun listBoards(): List<Board>
    suspend fun getAgenda(
        fromIso: String? = null,
        toIso: String? = null,
        tzOffsetMinutes: Int = 0,
    ): AgendaResponse
    suspend fun createBoard(
        name: String,
        template: BoardTemplate = BoardTemplate.ClassicKanban,
        themeAccent: String? = null,
        includeSampleCards: Boolean = false,
        prefixMode: String = "color",
        iconKind: String? = null,
        iconValue: String? = null,
        backgroundPreset: String = "default",
        description: String = "",
    ): BoardDetail
    suspend fun importTrelloBoard(
        name: String,
        themeAccent: String? = null,
        includeArchived: Boolean = false,
        trelloBoardJson: String,
        prefixMode: String = "color",
        iconKind: String? = null,
        iconValue: String? = null,
        description: String = "",
        backgroundPreset: String = "default",
    ): BoardDetail
    suspend fun getBoard(boardId: String): BoardDetail
    suspend fun getBoardChanges(boardId: String, since: Long): BoardChanges? = null
    suspend fun getCard(cardId: String): CardView? = null
    suspend fun updateBoard(boardId: String, patch: BoardPatch): Board
    suspend fun deleteBoard(boardId: String)
    suspend fun restoreBoard(boardId: String): Board

    suspend fun createLane(
        boardId: String,
        name: String,
        accentColor: String? = null,
        wipLimit: Int? = null,
        isDone: Boolean = false,
        prefixMode: String = "color",
        iconKind: String? = null,
        iconValue: String? = null,
    ): Lane
    suspend fun updateLane(laneId: String, patch: LanePatch): Lane
    suspend fun reorderLane(laneId: String, beforeId: String?, afterId: String?): Lane
    suspend fun deleteLane(laneId: String, mode: LaneDeleteMode, targetLaneId: String? = null)
    suspend fun restoreLane(laneId: String): Lane

    suspend fun listArchivedCards(boardId: String): List<CardView>
    suspend fun listArchivedCardsPage(
        boardId: String,
        cursor: String? = null,
        limit: Int = 100,
    ): Page<CardView> = Page(items = listArchivedCards(boardId))
    suspend fun createCard(laneId: String, title: String, insertTop: Boolean = false, id: String? = null): CardView
    suspend fun updateCard(cardId: String, patch: CardPatch): CardView
    suspend fun duplicateCard(sourceCardId: String, request: DuplicateCardRequest): CardView
    suspend fun moveCard(
        cardId: String,
        targetLaneId: String,
        beforeId: String?,
        afterId: String?,
    ): Card
    suspend fun deleteCard(cardId: String)
    suspend fun restoreCard(cardId: String): Card

    suspend fun createChecklistItem(cardId: String, text: String): ChecklistItem
    suspend fun updateChecklistItem(itemId: String, patch: ChecklistPatch): ChecklistItem
    suspend fun reorderChecklistItem(itemId: String, beforeId: String?, afterId: String?): ChecklistItem
    suspend fun deleteChecklistItem(itemId: String)

    suspend fun listTags(boardId: String): List<Tag>
    suspend fun createTag(boardId: String, name: String, color: String): Tag
    suspend fun updateTag(tagId: String, patch: TagPatch): Tag
    suspend fun deleteTag(tagId: String)

    suspend fun listActiveReminders(): List<Reminder>
    suspend fun listCardReminders(cardId: String): List<Reminder>
    suspend fun createReminder(
        cardId: String,
        kind: ReminderKind,
        triggerAtUtc: String,
        repeatRule: ReminderRepeat = ReminderRepeat.None,
        tzOffsetMinutes: Int = 0,
        repeatAnchorDay: Int? = null,
    ): Reminder
    suspend fun snoozeReminder(reminderId: String, snoozedUntilUtc: String): Reminder
    suspend fun fireReminder(reminderId: String): Reminder
    suspend fun dismissReminder(reminderId: String): Reminder
    suspend fun deleteReminder(reminderId: String)

    // ── Focus cards, sessions, insights, telemetry & feedback ─────
    suspend fun listFocusCards(
        boardId: String? = null,
        cursor: String? = null,
        limit: Int = 200,
    ): Page<FocusCardItem> = Page()
    suspend fun createFocusSession(session: FocusSession): FocusSession = session
    suspend fun listFocusSessions(boardId: String? = null, cursor: String? = null, limit: Int = 50): Page<FocusSession> = Page()
    suspend fun deleteFocusSession(sessionId: String) {}
    suspend fun getFocusStats(
        boardId: String? = null,
        fromUtc: String,
        toUtc: String,
        tzOffsetMinutes: Int,
        heatmapYear: Int? = null,
    ): FocusStats = FocusStats()

    suspend fun sendTelemetryErrors(events: List<TelemetryErrorEvent>) {}
    suspend fun sendFeedback(category: String, message: String, includeDiagnostics: Boolean, diagnostics: String = "") {}
    suspend fun exportData(): String = throw KntException("not_supported", "Export is unavailable.")
    suspend fun deleteAccount() {}
}
