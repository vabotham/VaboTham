package com.vabotham.shared.data

import com.vabotham.core.AgendaResponse
import com.vabotham.core.Board
import com.vabotham.core.BoardDetail
import com.vabotham.core.CardView
import com.vabotham.core.FocusCardItem
import com.vabotham.core.FocusSession
import com.vabotham.core.FocusStats
import com.vabotham.core.Page
import com.vabotham.core.Reminder
import kotlinx.serialization.Serializable

@Serializable
data class FocusTimerCacheRecord(
    val boardId: String = "",
    val cardId: String = "",
    val cardTitle: String = "",
    val plannedSeconds: Int = 0,
    val remainingSeconds: Int = 0,
    val focusedSeconds: Int = 0,
    val state: String = "Running",
    val startedAtUtc: String = "",
    val savedAtEpochSecs: Long = 0L,
)

/** Per-user offline read-only snapshot cache (wiped on sign-out / account switch). */
interface WorkspaceCache {
    fun saveBoards(userId: String, boards: List<Board>)
    fun loadBoards(userId: String): List<Board>?
    fun saveAgenda(userId: String, agenda: AgendaResponse)
    fun loadAgenda(userId: String): AgendaResponse?
    fun saveBoardDetail(userId: String, detail: BoardDetail)
    fun loadBoardDetail(userId: String, boardId: String): BoardDetail?
    fun saveReminders(userId: String, reminders: List<Reminder>)
    fun loadReminders(userId: String): List<Reminder>?
    fun saveArchivedPage(userId: String, boardId: String, page: Page<CardView>)
    fun loadArchivedPage(userId: String, boardId: String): Page<CardView>?
    fun saveFocusStats(userId: String, boardId: String, rangeDays: Int, stats: FocusStats, heatmapYear: Int? = null)
    fun loadFocusStats(userId: String, boardId: String, rangeDays: Int, heatmapYear: Int? = null): FocusStats?
    fun saveFocusCards(userId: String, boardId: String, cards: List<FocusCardItem>) {}
    fun loadFocusCards(userId: String, boardId: String): List<FocusCardItem>? = null
    fun saveFocusSessions(userId: String, boardId: String, sessions: List<FocusSession>)
    fun loadFocusSessions(userId: String, boardId: String): List<FocusSession>?
    fun savePendingFocusSessions(userId: String, sessions: List<FocusSession>)
    fun loadPendingFocusSessions(userId: String): List<FocusSession>
    fun saveActiveFocusTimer(userId: String, record: FocusTimerCacheRecord?)
    fun loadActiveFocusTimer(userId: String): FocusTimerCacheRecord?
    fun wipeUser(userId: String)
    fun wipeAll()
}

expect fun createWorkspaceCache(): WorkspaceCache

/** Simple in-memory cache used by unit tests and fallback contexts. */
class InMemoryWorkspaceCache : WorkspaceCache {
    private val boards = mutableMapOf<String, List<Board>>()
    private val agendas = mutableMapOf<String, AgendaResponse>()
    private val boardDetails = mutableMapOf<Pair<String, String>, BoardDetail>()
    private val reminders = mutableMapOf<String, List<Reminder>>()
    private val archived = mutableMapOf<Pair<String, String>, Page<CardView>>()
    private data class FocusStatsKey(val userId: String, val boardId: String, val rangeDays: Int, val heatmapYear: Int?)
    private val focusStats = mutableMapOf<FocusStatsKey, FocusStats>()
    private val focusCards = mutableMapOf<Pair<String, String>, List<FocusCardItem>>()
    private val focusSessions = mutableMapOf<Pair<String, String>, List<FocusSession>>()
    private val pendingFocus = mutableMapOf<String, List<FocusSession>>()
    private val activeFocus = mutableMapOf<String, FocusTimerCacheRecord>()

    override fun saveBoards(userId: String, boards: List<Board>) { this.boards[userId] = boards }
    override fun loadBoards(userId: String): List<Board>? = boards[userId]
    override fun saveAgenda(userId: String, agenda: AgendaResponse) { agendas[userId] = agenda }
    override fun loadAgenda(userId: String): AgendaResponse? = agendas[userId]
    override fun saveBoardDetail(userId: String, detail: BoardDetail) {
        boardDetails[userId to detail.board.id] = detail
    }
    override fun loadBoardDetail(userId: String, boardId: String): BoardDetail? = boardDetails[userId to boardId]
    override fun saveReminders(userId: String, reminders: List<Reminder>) { this.reminders[userId] = reminders }
    override fun loadReminders(userId: String): List<Reminder>? = reminders[userId]
    override fun saveArchivedPage(userId: String, boardId: String, page: Page<CardView>) {
        archived[userId to boardId] = page
    }
    override fun loadArchivedPage(userId: String, boardId: String): Page<CardView>? = archived[userId to boardId]
    override fun saveFocusStats(userId: String, boardId: String, rangeDays: Int, stats: FocusStats, heatmapYear: Int?) {
        focusStats[FocusStatsKey(userId, boardId, rangeDays, heatmapYear)] = stats
    }
    override fun loadFocusStats(userId: String, boardId: String, rangeDays: Int, heatmapYear: Int?): FocusStats? =
        focusStats[FocusStatsKey(userId, boardId, rangeDays, heatmapYear)]
    override fun saveFocusCards(userId: String, boardId: String, cards: List<FocusCardItem>) {
        focusCards[userId to boardId] = cards
    }
    override fun loadFocusCards(userId: String, boardId: String): List<FocusCardItem>? =
        focusCards[userId to boardId]
    override fun saveFocusSessions(userId: String, boardId: String, sessions: List<FocusSession>) {
        focusSessions[userId to boardId] = sessions
    }
    override fun loadFocusSessions(userId: String, boardId: String): List<FocusSession>? = focusSessions[userId to boardId]
    override fun savePendingFocusSessions(userId: String, sessions: List<FocusSession>) {
        pendingFocus[userId] = sessions
    }
    override fun loadPendingFocusSessions(userId: String): List<FocusSession> = pendingFocus[userId].orEmpty()
    override fun saveActiveFocusTimer(userId: String, record: FocusTimerCacheRecord?) {
        if (record == null) activeFocus.remove(userId) else activeFocus[userId] = record
    }
    override fun loadActiveFocusTimer(userId: String): FocusTimerCacheRecord? = activeFocus[userId]
    override fun wipeUser(userId: String) {
        boards.remove(userId)
        agendas.remove(userId)
        boardDetails.keys.removeAll { it.first == userId }
        reminders.remove(userId)
        archived.keys.removeAll { it.first == userId }
        focusStats.keys.removeAll { it.userId == userId }
        focusCards.keys.removeAll { it.first == userId }
        focusSessions.keys.removeAll { it.first == userId }
        pendingFocus.remove(userId)
        activeFocus.remove(userId)
    }
    override fun wipeAll() {
        boards.clear(); agendas.clear(); boardDetails.clear(); reminders.clear(); archived.clear()
        focusStats.clear(); focusCards.clear(); focusSessions.clear(); pendingFocus.clear(); activeFocus.clear()
    }
}
