package com.vabotham.shared.state

import androidx.compose.runtime.Stable

import com.vabotham.core.AgendaCard
import com.vabotham.core.AgendaResponse
import com.vabotham.core.Board
import com.vabotham.core.BoardIcons
import com.vabotham.core.BoardDetail
import com.vabotham.core.BoardPatch
import com.vabotham.core.BoardTemplate
import com.vabotham.core.CardPatch
import com.vabotham.core.CardView
import com.vabotham.core.DuplicateCardRequest
import com.vabotham.core.ChecklistItem
import com.vabotham.core.ChecklistPatch
import com.vabotham.core.FocusCardItem
import com.vabotham.core.FocusSession
import com.vabotham.core.FocusState
import com.vabotham.core.FocusValidation
import com.vabotham.core.FocusStats
import com.vabotham.core.FocusTimerMachine
import com.vabotham.core.KntException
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
import com.vabotham.core.UndoStack
import com.vabotham.core.UtcTime
import com.vabotham.core.UuidV7
import com.vabotham.core.Validation
import com.vabotham.core.BoardChanges
import com.vabotham.core.TelemetryErrorEvent
import com.vabotham.shared.data.BoardRepository
import com.vabotham.shared.data.FocusTimerCacheRecord
import com.vabotham.shared.data.InMemoryWorkspaceCache
import com.vabotham.shared.data.SseMessage
import com.vabotham.shared.data.WorkspaceCache
import com.vabotham.shared.data.createWorkspaceCache
import com.vabotham.shared.diagnostics.ClientDiagnostics
import com.vabotham.core.platformNowMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class WorkspaceViewState { Loading, Empty, Error, Board }

data class ToastMessage(
    val id: Long,
    val message: UiMessage,
    val isError: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
)

data class FocusUiSnapshot(
    val state: FocusState = FocusState.Idle,
    val cardId: String = "",
    val cardTitle: String = "",
    val remainingSeconds: Int = 0,
    val boardId: String = "",
    val plannedSeconds: Int = 0,
    val focusedSeconds: Int = 0,
    val startedAtUtc: String = "",
)

data class PendingCardOpen(
    val boardId: String?,
    val cardId: String,
    val keepAgendaOpen: Boolean = false,
)

data class BoardUiState(
    val userId: String = "",
    val userEmail: String = "",
    val viewState: WorkspaceViewState = WorkspaceViewState.Loading,
    val errorMessage: UiMessage? = null,
    val isOffline: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val boards: List<Board> = emptyList(),
    val activeBoard: Board? = null,
    val lanes: List<Lane> = emptyList(),
    val cards: List<CardView> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val archivedCards: List<CardView> = emptyList(),
    val archivedNextCursor: String? = null,
    val archivedHasMore: Boolean = false,
    val archivedLoading: Boolean = false,
    val archivedLoaded: Boolean = false,
    val reminders: List<Reminder> = emptyList(),
    val dueReminders: List<Reminder> = emptyList(),
    val cardReminders: List<Reminder> = emptyList(),
    val filterQuery: String = "",
    val filterTagIds: Set<String> = emptySet(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isSaving: Boolean = false,
    val isSavingReminder: Boolean = false,
    val inFlightIds: Set<String> = emptySet(),
    val agenda: AgendaResponse? = null,
    val agendaLoading: Boolean = false,
    val agendaLoaded: Boolean = false,
    val agendaError: UiMessage? = null,
    val pendingCardIds: Set<String> = emptySet(),
    val pendingCreateIds: Set<String> = emptySet(),
    val focus: FocusUiSnapshot = FocusUiSnapshot(),
    val toast: ToastMessage? = null,
    val formError: UiMessage? = null,
    val reminderError: UiMessage? = null,
    val tagError: UiMessage? = null,
    val pendingOpenCard: PendingCardOpen? = null,
    val isReadOnly: Boolean = false,
    val syncRev: Long = 0L,
    val focusStats: FocusStats? = null,
    val focusStatsLoading: Boolean = false,
    val focusRangeDays: Int = 7,
    val focusBoardFilterId: String? = null,
    val focusHeatmapYear: Int? = null,
    val focusCards: List<FocusCardItem> = emptyList(),
    val focusCardsCursor: String? = null,
    val focusCardsHasMore: Boolean = false,
    val focusCardsLoading: Boolean = false,
    val focusCardsLoadingMore: Boolean = false,
    val focusCardsLoaded: Boolean = false,
    val focusCardsDirty: Boolean = false,
    val focusCardsError: UiMessage? = null,
    val focusSessions: List<FocusSession> = emptyList(),
    val focusSessionsCursor: String? = null,
    val focusSessionsHasMore: Boolean = false,
    val focusSessionsLoading: Boolean = false,
    val focusSessionsLoaded: Boolean = false,
    val recoveredFocus: FocusTimerCacheRecord? = null,
    val pendingFocusCount: Int = 0,
)

private data class DeletedCardSnapshot(
    val cardId: String,
    val checklists: List<ChecklistItem>,
    val reminders: List<Reminder>,
    val archived: Boolean = false,
)

private data class DeletedLaneSnapshot(
    val laneId: String,
    val mode: LaneDeleteMode,
    val targetLaneId: String?,
    val activeCardIdsInOrder: List<String>,
    val archivedCardIds: List<String>,
    val cards: List<DeletedCardSnapshot>,
)

private fun FocusStats.heatmapOnly(): FocusStats = FocusStats(
    heatmapYear = heatmapYear,
    heatmapDays = heatmapDays,
    activeDays = activeDays,
    currentStreakDays = currentStreakDays,
    maxStreakDays = maxStreakDays,
    totalSessions = totalSessions,
    availableYears = availableYears,
)

/**
 * Cloud-only workspace controller managing live SSE sync, optimistic card moves
 * with per-card rollback safety, compensating Undo/Redo, Google Keep–style reminders,
 * in-flight idempotency locks, and Focus Timer.
 */
@Stable
class BoardController(
    private val repo: BoardRepository,
    private val hooks: PlatformHooks = NoOpPlatformHooks,
    private val scope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default.limitedParallelism(1) + ClientDiagnostics.coroutineExceptionHandler,
    ),
    private val dueTickMs: Long = 5_000L,
    private val cache: WorkspaceCache = createWorkspaceCache(),
) {
    private val lock = StateLock()
    private val undoStack = UndoStack<UiMessage>()
    private val focusMachine = FocusTimerMachine()

    private fun <T> locked(block: () -> T): T = lock.withLock(block)
    private fun currentEpoch(): Long = locked { sessionEpoch }
    private fun isEpochCurrent(epoch: Long): Boolean = locked { epoch == sessionEpoch }

    /** Runs [block] only while [epoch] is still the active session, atomically under the state lock. */
    private fun ifCurrentSession(epoch: Long, block: () -> Unit): Boolean = locked {
        if (epoch != sessionEpoch) {
            false
        } else {
            block()
            true
        }
    }

    private val _state = MutableStateFlow(BoardUiState())
    val state: StateFlow<BoardUiState> = _state.asStateFlow()

    private var sseJob: Job? = null
    private var sseDebounceJob: Job? = null
    private var loadWorkspaceJob: Job? = null
    private var selectBoardJob: Job? = null
    private var agendaDebounceJob: Job? = null
    private var agendaVisible = false
    private var cardRemindersJob: Job? = null
    private var focusTickJob: Job? = null
    private var duePollJob: Job? = null
    private var focusStatsReqGen = 0L
    private var focusCardsReqGen = 0L
    private var focusSessionsReqGen = 0L
    private var reminderRefreshGen = 0L
    private var sessionJob = SupervisorJob(scope.coroutineContext[Job])
    private var sessionScope = CoroutineScope(scope.coroutineContext + sessionJob)
    private var pendingBoardReload: String? = null
    private var pendingBoardsRefresh = false
    private var pendingRemindersRefresh = false
    private var pendingFocusRefresh = false
    private var pendingFocusCardsRefresh = false
    private var pendingAgendaRefresh = false
    private var pendingDelta = false
    private var focusCardsDirtyFlag = false
    private var unfilteredHeatmapStats: FocusStats? = null

    private var sessionEpoch = 0L
    private var mutationSeq = 0L
    private var focusDeadlineElapsedMs = 0L
    private var workspaceGen = 0L
    private var boardGen = 0L
    private var cardRemGen = 0L
    private var agendaReqGen = 0L
    private var toastSeq = 0L
    private var lastLocalMutationMs = 0L
    private var activeUserId: String? = null
    private val cardMoveSeq = mutableMapOf<String, Long>()
    private var moveSeqCounter = 0L
    private data class PendingCardAutoSave(
        val boardId: String,
        val title: String,
        val descriptionMd: String,
        val dueAtUtc: String?,
        val tagIds: List<String>,
        val silentToast: Boolean,
    )
    private val autoSaveRequests = mutableMapOf<String, PendingCardAutoSave>()
    private val autoSaveJobs = mutableMapOf<String, Job>()
    private val notifiedDueKeys = mutableSetOf<String>()
    private val notifiedDueCardKeys = mutableSetOf<String>()
    private var focusPlannedSeconds = 0
    private var focusBoardId = ""
    private var focusStartedAtUtc = ""
    private var focusRecorded = false
    private var lastFocusCachePersistSec = 0L

    init {
        scope.launch {
            repo.isOffline.collect { offline ->
                val hadUser = _state.value.userId.isNotEmpty()
                val wasOffline = _state.value.isOffline
                val offlineNow = offline && hadUser
                _state.update {
                    it.copy(
                        isOffline = offlineNow,
                        isReadOnly = offlineNow,
                    )
                }
                if (hadUser && wasOffline && !offline) {
                    handleOnlineRestored()
                }
            }
        }
        scope.launch {
            repo.lastSyncedAt.collect { ts ->
                _state.update { it.copy(lastSyncedAtMs = ts) }
            }
        }
        scope.launch {
            _state
                .map { st ->
                    if (st.userId.isEmpty() || st.activeBoard == null || st.viewState != WorkspaceViewState.Board) {
                        null
                    } else {
                        BoardCacheSnapshot(
                            userId = st.userId,
                            board = st.activeBoard,
                            boards = st.boards,
                            lanes = st.lanes,
                            tags = st.tags,
                            cards = st.cards,
                            pendingCardIds = st.pendingCardIds,
                            reminders = st.reminders,
                            archivedCards = st.archivedCards,
                            archivedNextCursor = st.archivedNextCursor,
                            archivedHasMore = st.archivedHasMore,
                            archivedLoaded = st.archivedLoaded,
                        )
                    }
                }
                .distinctUntilChanged()
                .collectLatest { snap ->
                    if (snap == null) return@collectLatest
                    delay(250L)
                    cache.saveBoards(snap.userId, snap.boards)
                    if (snap.pendingCardIds.isEmpty()) {
                        cache.saveBoardDetail(
                            snap.userId,
                            BoardDetail(board = snap.board, lanes = snap.lanes, tags = snap.tags, cards = snap.cards),
                        )
                    }
                    cache.saveReminders(snap.userId, snap.reminders)
                    if (snap.archivedLoaded || snap.archivedCards.isNotEmpty()) {
                        cache.saveArchivedPage(
                            snap.userId,
                            snap.board.id,
                            Page(items = snap.archivedCards, nextCursor = snap.archivedNextCursor, hasMore = snap.archivedHasMore),
                        )
                    }
                }
        }
        startDueReminderTicker()
    }

    private fun resetSessionScope() = locked {
        sessionJob.cancel()
        sessionJob = SupervisorJob(scope.coroutineContext[Job])
        sessionScope = CoroutineScope(scope.coroutineContext + sessionJob)
        autoSaveJobs.values.forEach { it.cancel() }
        autoSaveJobs.clear()
        autoSaveRequests.clear()
        pendingBoardReload = null
        pendingBoardsRefresh = false
        pendingRemindersRefresh = false
        pendingFocusRefresh = false
        pendingFocusCardsRefresh = false
        pendingAgendaRefresh = false
        agendaVisible = false
        agendaDebounceJob?.cancel()
        agendaDebounceJob = null
        pendingDelta = false
        focusCardsDirtyFlag = false
        unfilteredHeatmapStats = null
        focusStatsReqGen++
        focusCardsReqGen++
        focusSessionsReqGen++
        reminderRefreshGen++
        agendaReqGen++
    }

    fun close() {
        locked {
            cancelAllJobs()
            sessionJob.cancel()
        }
        scope.cancel()
    }

    private fun cancelAllJobs() {
        sseJob?.cancel()
        sseDebounceJob?.cancel()
        agendaDebounceJob?.cancel()
        loadWorkspaceJob?.cancel()
        selectBoardJob?.cancel()
        cardRemindersJob?.cancel()
        focusTickJob?.cancel()
        duePollJob?.cancel()
    }

    private fun rejectReadOnly(): Boolean {
        if (!_state.value.isReadOnly && !_state.value.isOffline) return false
        showToast(uiMessage(UiMessageKey.OfflineEditingDisabled), isError = true)
        return true
    }

    private fun handleOnlineRestored() {
        if (activeUserId == null) return
        flushPendingFocusSessions()
        val scope = locked { sessionScope }
        scope.launch {
            refreshBoardsSilently()
            syncActiveBoardDeltaOrFallback()
            refreshReminders()
            if (_state.value.focusCardsLoaded) loadFocusCards(_state.value.focusBoardFilterId)
            if (_state.value.focusStats != null) {
                loadFocusStats(_state.value.focusRangeDays)
            }
            if (_state.value.focusSessionsLoaded) loadFocusSessions(loadMore = false)
            loadAgenda(force = true)
            flushClientDiagnostics()
        }
    }

    private fun cacheBoardDetailLocked(detail: BoardDetail) {
        val uid = activeUserId ?: return
        cache.saveBoardDetail(uid, detail)
        cache.saveBoards(uid, _state.value.boards)
    }

    private fun persistActiveFocusTimerLocked(force: Boolean = true) {
        val uid = activeUserId ?: return
        val machineState = focusMachine.state
        if (machineState == FocusState.Idle) {
            cache.saveActiveFocusTimer(uid, null)
            return
        }
        val nowSecs = UtcTime.nowEpochSeconds()
        if (!force && nowSecs == lastFocusCachePersistSec) return
        lastFocusCachePersistSec = nowSecs
        val focused = (focusPlannedSeconds - focusMachine.remainingSeconds).coerceAtLeast(0)
        cache.saveActiveFocusTimer(
            uid,
            FocusTimerCacheRecord(
                boardId = focusBoardId,
                cardId = focusMachine.cardId,
                cardTitle = focusMachine.cardTitle,
                plannedSeconds = focusPlannedSeconds,
                remainingSeconds = focusMachine.remainingSeconds,
                focusedSeconds = focused,
                state = machineState.name,
                startedAtUtc = focusStartedAtUtc,
                savedAtEpochSecs = nowSecs,
            ),
        )
    }

    private fun pendingFocusSessionsLocked(uid: String): MutableList<FocusSession> =
        cache.loadPendingFocusSessions(uid).toMutableList()

    private fun queuePendingFocusSessionLocked(session: FocusSession) {
        val uid = activeUserId ?: return
        val list = pendingFocusSessionsLocked(uid)
        if (list.none { it.id == session.id }) list.add(session)
        cache.savePendingFocusSessions(uid, list)
        _state.update { it.copy(pendingFocusCount = list.size) }
    }

    private fun recordFocusSession(session: FocusSession) {
        val uid = locked { activeUserId } ?: return
        if (_state.value.isOffline || repo.isOffline.value) {
            locked { queuePendingFocusSessionLocked(session) }
            showToast(uiMessage(UiMessageKey.FocusSavedOffline))
            return
        }
        val scope = locked { sessionScope }
        val epoch = currentEpoch()
        scope.launch {
            try {
                val saved = repo.createFocusSession(session)
                if (!isEpochCurrent(epoch)) return@launch
                showToast(uiMessage(UiMessageKey.FocusSaved))
                if (_state.value.focusCardsLoaded) loadFocusCards(_state.value.focusBoardFilterId)
                if (_state.value.focusStats != null) loadFocusStats(_state.value.focusRangeDays)
                if (_state.value.focusSessionsLoaded) loadFocusSessions(loadMore = false)
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                if (!isEpochCurrent(epoch)) return@launch
                if (err is KntException && (err.code == "network" || err.code == "http_0" || _state.value.isOffline)) {
                    locked { queuePendingFocusSessionLocked(session) }
                    showToast(uiMessage(UiMessageKey.FocusSavedOffline))
                } else if (err is KntException && (err.code == "not_found" || err.code == "validation_error" || err.code == "bad_request")) {
                    showToast(err.toUiMessage(), isError = true)
                } else {
                    locked { queuePendingFocusSessionLocked(session) }
                    showToast(uiMessage(UiMessageKey.FocusQueued))
                }
            }
        }
    }

    private fun flushPendingFocusSessions() {
        val uid = locked { activeUserId } ?: return
        val pending = locked { pendingFocusSessionsLocked(uid) }
        if (pending.isEmpty()) return
        val scope = locked { sessionScope }
        val epoch = currentEpoch()
        scope.launch {
            var remaining = pending.toMutableList()
            var changed = false
            for (session in pending) {
                if (!isEpochCurrent(epoch)) return@launch
                try {
                    repo.createFocusSession(session)
                    remaining.removeAll { it.id == session.id }
                    changed = true
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    if (err is KntException && (err.code == "network" || _state.value.isOffline)) {
                        break
                    }
                    if (err is KntException && (err.code == "not_found" || err.code == "validation_error" || err.code == "bad_request")) {
                        remaining.removeAll { it.id == session.id }
                        changed = true
                    }
                }
            }
            if (changed && isEpochCurrent(epoch)) {
                locked {
                    cache.savePendingFocusSessions(uid, remaining)
                    _state.update {
                        it.copy(
                            pendingFocusCount = remaining.size,
                            focusStats = it.focusStats,
                        )
                    }
                }
                if (remaining.size < pending.size) {
                    showToast(uiMessage(UiMessageKey.FocusSessionsSynced, UiArg.Count(pending.size - remaining.size)))
                    if (_state.value.focusCardsLoaded) loadFocusCards(_state.value.focusBoardFilterId)
                    if (_state.value.focusStats != null) {
                        locked { unfilteredHeatmapStats = null }
                        loadFocusStats(_state.value.focusRangeDays)
                    }
                    if (_state.value.focusSessionsLoaded) loadFocusSessions(loadMore = false)
                }
            }
        }
    }

    /** Called by MainActivity when the signed-in Clerk user changes. */
    fun bindSession(userId: String, userEmail: String) = locked {
        if (activeUserId == userId) {
            if (_state.value.userEmail != userEmail) {
                _state.update { it.copy(userEmail = userEmail) }
            }
            return@locked
        }
        val switching = activeUserId != null
        // Cancel old session work and advance the epoch before clearing OS hooks/tokens.
        resetSessionScope()
        sessionEpoch++
        mutationSeq++
        undoStack.clear()
        cardMoveSeq.clear()
        notifiedDueKeys.clear()
        notifiedDueCardKeys.clear()
        sseJob?.cancel()
        sseDebounceJob?.cancel()
        agendaDebounceJob?.cancel()
        loadWorkspaceJob?.cancel()
        selectBoardJob?.cancel()
        cardRemindersJob?.cancel()
        focusTickJob?.cancel()
        duePollJob?.cancel()
        focusDeadlineElapsedMs = 0L
        focusMachine.reset()
        workspaceGen++
        boardGen++
        cardRemGen++
        activeUserId = userId
        if (switching) {
            cache.wipeAll()
            ClientDiagnostics.clearAccountData()
            hooks.onRemindersCleared()
            repo.clearTokenCache()
        }
        ClientDiagnostics.bindUser(userId)
        hooks.onFocusStopped()
        focusPlannedSeconds = 0
        focusBoardId = ""
        focusStartedAtUtc = ""
        focusRecorded = false
        lastFocusCachePersistSec = 0L
        val pendingFocus = cache.loadPendingFocusSessions(userId)
        val recovered = cache.loadActiveFocusTimer(userId)

        _state.update {
            BoardUiState(
                userId = userId,
                userEmail = userEmail,
                viewState = WorkspaceViewState.Loading,
                pendingOpenCard = it.pendingOpenCard,
                recoveredFocus = recovered,
                pendingFocusCount = pendingFocus.size,
            )
        }
        startSseListener()
        startDueReminderTicker()
        loadWorkspace()
        loadAgenda()
    }

    /** Called when Clerk transitions to signed-out state. */
    fun onSignedOut() = locked {
        if (activeUserId == null) return@locked
        activeUserId = null
        resetSessionScope()
        sessionEpoch++
        mutationSeq++
        workspaceGen++
        boardGen++
        cardRemGen++
        undoStack.clear()
        cardMoveSeq.clear()
        notifiedDueKeys.clear()
        notifiedDueCardKeys.clear()
        sseJob?.cancel()
        sseDebounceJob?.cancel()
        agendaDebounceJob?.cancel()
        loadWorkspaceJob?.cancel()
        selectBoardJob?.cancel()
        cardRemindersJob?.cancel()
        focusTickJob?.cancel()
        duePollJob?.cancel()
        focusDeadlineElapsedMs = 0L
        focusStatsReqGen++
        focusMachine.reset()
        hooks.onFocusStopped()
        hooks.onRemindersCleared()
        repo.clearTokenCache()
        cache.wipeAll()
        ClientDiagnostics.clearAccountData()
        focusPlannedSeconds = 0
        focusBoardId = ""
        focusStartedAtUtc = ""
        focusRecorded = false
        lastFocusCachePersistSec = 0L
        _state.value = BoardUiState()
    }

    /** Window/app-focus refresh: resync via delta, boards, reminders, focus queue & stats. */
    fun refreshOnFocus() {
        val scope = locked {
            if (activeUserId == null) return@locked null
            sessionScope
        } ?: return
        scope.launch {
            refreshBoardsSilently()
            syncActiveBoardDeltaOrFallback()
            refreshReminders()
            flushPendingFocusSessions()
            if (_state.value.focusCardsLoaded) loadFocusCards(_state.value.focusBoardFilterId)
            if (_state.value.focusStats != null) loadFocusStats(_state.value.focusRangeDays)
            if (_state.value.focusSessionsLoaded) loadFocusSessions(loadMore = false)
            loadAgenda(force = true)
            flushClientDiagnostics()
        }
    }

    fun requestOpenCard(boardId: String?, cardId: String, keepAgendaOpen: Boolean = false) {
        _state.update { it.copy(pendingOpenCard = PendingCardOpen(boardId, cardId, keepAgendaOpen)) }
    }

    fun consumePendingOpenCard() {
        _state.update { it.copy(pendingOpenCard = null) }
    }

    fun notifyCardNotFound() {
        showToast(UiMessage.Error("not_found"), isError = true)
    }

    private fun startSseListener() = locked {
        sseJob?.cancel()
        sseJob = locked { sessionScope }.launch {
            var sawFirstConnect = false
            repo.observeEvents().collect { msg ->
                when (msg) {
                    SseMessage.Connected -> {
                        if (sawFirstConnect) {
                            // Reconnected after drop: reconcile via delta changes (not full board reload).
                            refreshBoardsSilently()
                            syncActiveBoardDeltaOrFallback()
                            refreshReminders()
                            flushPendingFocusSessions()
                            if (_state.value.focusCardsLoaded) loadFocusCards(_state.value.focusBoardFilterId)
                            if (_state.value.focusStats != null) {
                        locked { unfilteredHeatmapStats = null }
                        loadFocusStats(_state.value.focusRangeDays)
                    }
                            if (_state.value.focusSessionsLoaded) loadFocusSessions(loadMore = false)
                            loadAgenda(force = true)
                        } else {
                            sawFirstConnect = true
                        }
                    }
                    is SseMessage.Event -> {
                        val (activeBoardId, currentRev) = locked {
                            _state.value.activeBoard?.id to _state.value.syncRev
                        }
                        if (msg.boardId == activeBoardId &&
                            msg.rev != null &&
                            msg.rev <= currentRev &&
                            msg.entity != "focus" &&
                            msg.entity != "reminder"
                        ) {
                            return@collect
                        }
                        locked {
                            val activeId = _state.value.activeBoard?.id
                            when {
                                msg.entity == "reminder" -> {
                                    pendingRemindersRefresh = true
                                    pendingAgendaRefresh = true
                                }
                                msg.entity == "focus" -> {
                                    pendingFocusRefresh = true
                                    pendingFocusCardsRefresh = true
                                }
                                msg.entity == "resync" || msg.boardId.isEmpty() -> {
                                    if (activeId != null) pendingBoardReload = activeId
                                    pendingBoardsRefresh = true
                                    pendingRemindersRefresh = true
                                    pendingAgendaRefresh = true
                                    pendingFocusCardsRefresh = true
                                }
                                msg.entity == "board" && msg.op == "resync" -> {
                                    if (activeId != null) pendingBoardReload = activeId
                                    pendingBoardsRefresh = true
                                    pendingRemindersRefresh = true
                                    pendingAgendaRefresh = true
                                    pendingFocusCardsRefresh = true
                                }
                                msg.boardId != activeId -> {
                                    if (msg.entity == "board") pendingBoardsRefresh = true
                                    if (msg.entity == "board" || msg.entity == "lane" || msg.entity == "card" || msg.entity == "tag" || msg.entity == "checklist") {
                                        pendingAgendaRefresh = true
                                        pendingFocusCardsRefresh = true
                                    }
                                    if (msg.entity == "board" || msg.entity == "lane" || msg.entity == "card") {
                                        pendingRemindersRefresh = true
                                    }
                                }
                                msg.entity == "board" -> {
                                    pendingDelta = true
                                    pendingAgendaRefresh = true
                                    pendingFocusCardsRefresh = true
                                    if (msg.op == "delete") pendingRemindersRefresh = true
                                }
                                else -> {
                                    pendingDelta = true
                                    if (msg.entity == "lane" || msg.entity == "card" || msg.entity == "tag" || msg.entity == "checklist") {
                                        pendingAgendaRefresh = true
                                        pendingFocusCardsRefresh = true
                                    }
                                    if ((msg.entity == "lane" || msg.entity == "card") &&
                                        (msg.op == "delete" || msg.op == "resync")
                                    ) {
                                        pendingRemindersRefresh = true
                                    }
                                }
                            }
                            sseDebounceJob?.cancel()
                            sseDebounceJob = locked { sessionScope }.launch {
                                delay(180L)
                                val work = locked {
                                    val r = PendingSseWork(
                                        pendingBoardReload,
                                        pendingDelta,
                                        pendingBoardsRefresh,
                                        pendingRemindersRefresh,
                                        pendingFocusRefresh,
                                        pendingFocusCardsRefresh,
                                        pendingAgendaRefresh,
                                    )
                                    pendingBoardReload = null
                                    pendingDelta = false
                                    pendingBoardsRefresh = false
                                    pendingRemindersRefresh = false
                                    pendingFocusRefresh = false
                                    pendingFocusCardsRefresh = false
                                    pendingAgendaRefresh = false
                                    r
                                }
                                if (work.reloadBoardId != null) {
                                    reloadActiveBoardSilently(work.reloadBoardId)
                                } else if (work.delta) {
                                    syncActiveBoardDeltaOrFallback()
                                }
                                if (work.refreshBoards) refreshBoardsSilently()
                                if (work.refreshReminders) refreshReminders()
                                if (work.focus) {
                                    if (_state.value.focusStats != null) {
                        locked { unfilteredHeatmapStats = null }
                        loadFocusStats(_state.value.focusRangeDays)
                    }
                                    if (_state.value.focusSessionsLoaded) loadFocusSessions(loadMore = false)
                                }
                                if (work.refreshFocusCards) {
                                    if (_state.value.focusCardsLoaded) {
                                        loadFocusCards(_state.value.focusBoardFilterId)
                                    } else {
                                        locked {
                                            focusCardsDirtyFlag = true
                                            _state.update { it.copy(focusCardsDirty = true) }
                                        }
                                    }
                                }
                                if (work.refreshAgenda) loadAgenda(force = true)
                            }
                        }
                    }
                }
            }
        }
    }

    private data class BoardCacheSnapshot(
        val userId: String,
        val board: Board,
        val boards: List<Board>,
        val lanes: List<Lane>,
        val tags: List<Tag>,
        val cards: List<CardView>,
        val pendingCardIds: Set<String>,
        val reminders: List<Reminder>,
        val archivedCards: List<CardView>,
        val archivedNextCursor: String?,
        val archivedHasMore: Boolean,
        val archivedLoaded: Boolean,
    )

    private data class PendingSseWork(
        val reloadBoardId: String?,
        val delta: Boolean,
        val refreshBoards: Boolean,
        val refreshReminders: Boolean,
        val focus: Boolean,
        val refreshFocusCards: Boolean,
        val refreshAgenda: Boolean,
    )

    private suspend fun syncActiveBoardDeltaOrFallback() {
        val boardId = _state.value.activeBoard?.id ?: return
        val epoch = currentEpoch()
        val since = locked { if (_state.value.activeBoard?.id == boardId) _state.value.syncRev else 0L }
        if (since <= 0L) {
            reloadActiveBoardSilently(boardId)
            return
        }
        try {
            val changes = repo.getBoardChanges(boardId, since)
            if (changes == null) {
                reloadActiveBoardSilently(boardId)
                return
            }
            if (!isEpochCurrent(epoch)) return
            if (changes.resyncRequired) {
                reconcileAfterResync(boardId)
            } else {
                applyBoardChanges(epoch, boardId, changes)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            if (err is KntException && err.code == "not_found") {
                reloadActiveBoardSilently(boardId)
            }
        }
    }

    private suspend fun reconcileAfterResync(boardId: String) {
        val epoch = currentEpoch()
        refreshBoardsSilently()
        if (!isEpochCurrent(epoch)) return
        if (locked { _state.value.activeBoard?.id } == boardId) {
            reloadActiveBoardSilently(boardId)
        }
        if (!isEpochCurrent(epoch)) return
        refreshReminders()
        val st = locked { _state.value }
        if (st.archivedLoaded || st.archivedCards.isNotEmpty()) {
            reloadArchivedSilently(boardId)
        }
        if (!isEpochCurrent(epoch)) return
        if (_state.value.focusCardsLoaded) {
            loadFocusCards(_state.value.focusBoardFilterId)
        }
        if (_state.value.focusStats != null) {
            loadFocusStats(_state.value.focusRangeDays)
        }
        if (_state.value.focusSessionsLoaded) {
            loadFocusSessions(loadMore = false)
        }
        flushPendingFocusSessions()
    }

    private fun applyBoardChanges(epoch: Long, boardId: String, changes: BoardChanges) {
        var deletedBoard = false
        var nextBoardId: String? = null
        var refreshRemindersAfterDelta = false
        locked {
            if (epoch != sessionEpoch) return@locked
            val st = _state.value
            if (st.activeBoard?.id != boardId) return@locked
            val changedBoard = changes.board
            if (changedBoard?.deletedAt != null) {
                val boards = st.boards.filterNot { it.id == boardId }
                deletedBoard = true
                nextBoardId = boards.firstOrNull()?.id
                _state.update {
                    it.copy(
                        boards = boards,
                        activeBoard = null,
                        lanes = emptyList(),
                        cards = emptyList(),
                        pendingCardIds = emptySet(),
                        pendingCreateIds = emptySet(),
                        tags = emptyList(),
                        archivedCards = emptyList(),
                        archivedNextCursor = null,
                        archivedHasMore = false,
                        archivedLoading = false,
                        viewState = if (boards.isEmpty()) WorkspaceViewState.Empty else WorkspaceViewState.Loading,
                        syncRev = 0L,
                    )
                }
                activeUserId?.let { uid -> cache.saveBoards(uid, boards) }
                return@locked
            }
            val deleted = changes.deletedIds.toSet()
            var boards = st.boards
            if (changedBoard != null) {
                boards = if (boards.any { it.id == changedBoard.id }) {
                    boards.map { if (it.id == changedBoard.id) changedBoard else it }
                } else {
                    boards + changedBoard
                }
            }
            val archivedByDeltaIds = changes.cards
                .filter { it.card.isArchived }
                .mapTo(HashSet()) { it.card.id }
            val activeIdsBefore = st.cards.mapTo(HashSet()) { it.card.id }
            val archiveStateChanged = archivedByDeltaIds.isNotEmpty() ||
                changes.cards.any { !it.card.isArchived && it.card.id !in activeIdsBefore }
            var lanes = st.lanes.filterNot { it.id in deleted }
            var cards = st.cards.filterNot { it.card.id in deleted }
            var archived = st.archivedCards.filterNot { it.card.id in deleted }
            var tags = st.tags.filterNot { it.id in deleted }
            val reminders = st.reminders.filterNot { it.id in deleted || it.cardId in archivedByDeltaIds }
            val remindersChanged = reminders != st.reminders
            val cardReminders = st.cardReminders.filterNot { it.id in deleted }
            for (lane in changes.lanes) {
                if (lane.id in deleted) continue
                lanes = if (lanes.any { it.id == lane.id }) {
                    lanes.map { if (it.id == lane.id) lane else it }
                } else {
                    lanes + lane
                }
            }
            for (tag in changes.tags) {
                if (tag.id in deleted) continue
                tags = if (tags.any { it.id == tag.id }) {
                    tags.map { if (it.id == tag.id) tag else it }
                } else {
                    tags + tag
                }
            }
            for (cv in changes.cards) {
                val id = cv.card.id
                if (id in deleted) continue
                if (cv.card.isArchived) {
                    cards = cards.filterNot { it.card.id == id }
                    if (st.archivedLoaded || archived.any { it.card.id == id } || archived.isNotEmpty()) {
                        archived = listOf(cv) + archived.filterNot { it.card.id == id }
                    }
                } else {
                    archived = archived.filterNot { it.card.id == id }
                    cards = if (cards.any { it.card.id == id }) {
                        cards.map { if (it.card.id == id) cv else it }
                    } else {
                        cards + cv
                    }
                }
            }
            for (item in changes.checklistItems) {
                if (item.id in deleted) continue
                cards = cards.map { cv ->
                    if (cv.card.id != item.cardId) {
                        cv
                    } else {
                        val nextList = if (cv.checklistItems.any { it.id == item.id }) {
                            cv.checklistItems.map { if (it.id == item.id) item else it }
                        } else {
                            cv.checklistItems + item
                        }
                        cv.copy(checklistItems = nextList.sortedBy { it.position })
                    }
                }
            }
            cards = cards.map { cv ->
                cv.copy(
                    tagIds = cv.tagIds.filterNot { it in deleted },
                    checklistItems = cv.checklistItems.filterNot { it.id in deleted },
                )
            }.filterNot { it.card.laneId in deleted }
            archived = archived.map { cv ->
                cv.copy(
                    tagIds = cv.tagIds.filterNot { it in deleted },
                    checklistItems = cv.checklistItems.filterNot { it.id in deleted },
                )
            }
            val existingById = st.cards.associateBy { it.card.id }
            val invalidPendingIds = st.pendingCardIds.filterTo(HashSet()) { id ->
                id in deleted || id in archivedByDeltaIds || existingById[id]?.card?.laneId in deleted
            }
            val eligiblePendingIds = st.pendingCardIds - invalidPendingIds
            val existingEligible = st.cards.filterNot {
                it.card.id in deleted || it.card.id in archivedByDeltaIds || it.card.laneId in deleted
            }
            cards = mergePendingCards(cards, existingEligible, eligiblePendingIds)
            val sortedLanes = lanes.sortedBy { it.position }
            val sortedCards = cards.sortedBy { it.card.position }
            val sortedTags = tags.sortedBy { it.name.lowercase() }
            val newRev = maxOf(st.syncRev, changes.syncRev)
            val updatedBoard = (changedBoard ?: st.activeBoard).copy(syncRev = newRev)
            _state.update {
                it.copy(
                    boards = boards,
                    activeBoard = updatedBoard,
                    lanes = sortedLanes,
                    cards = sortedCards,
                    pendingCardIds = it.pendingCardIds - invalidPendingIds,
                    pendingCreateIds = it.pendingCreateIds - invalidPendingIds,
                    tags = sortedTags,
                    archivedCards = archived,
                    reminders = reminders,
                    dueReminders = reminders.filter { r -> UtcTime.isReminderDue(r) },
                    cardReminders = cardReminders,
                    filterTagIds = it.filterTagIds - deleted,
                    syncRev = newRev,
                    archivedLoaded = it.archivedLoaded || archived.isNotEmpty(),
                )
            }
            activeUserId?.let { uid ->
                cache.saveBoards(uid, boards)
                if ((st.pendingCardIds - invalidPendingIds).isEmpty()) {
                    cache.saveBoardDetail(
                        uid,
                        BoardDetail(board = updatedBoard, lanes = sortedLanes, tags = sortedTags, cards = sortedCards),
                    )
                }
                if (deleted.isNotEmpty() || remindersChanged) cache.saveReminders(uid, reminders)
                if (st.archivedLoaded || archived.isNotEmpty()) {
                    cache.saveArchivedPage(
                        uid,
                        boardId,
                        Page(items = archived, nextCursor = st.archivedNextCursor, hasMore = st.archivedHasMore),
                    )
                }
            }
            if (remindersChanged) hooks.onRemindersSynced(reminders)
            if (archiveStateChanged) {
                reminderRefreshGen++
                refreshRemindersAfterDelta = true
            }
        }
        if (deletedBoard) {
            loadWorkspace(selectBoardId = nextBoardId)
        } else if (refreshRemindersAfterDelta) {
            refreshReminders()
        }
    }

    private fun startDueReminderTicker() {
        locked {
            duePollJob?.cancel()
            duePollJob = scope.launch {
                while (isActive) {
                    val nowSecs = UtcTime.nowEpochSeconds()
                    val (dueToNotify, cardNotifications) = locked {
                        val st = _state.value
                        val reminders = st.reminders
                        val due = reminders.filter { UtcTime.isReminderDue(it, nowSecs) }
                        _state.update { cur ->
                            if (due == cur.dueReminders) cur else cur.copy(dueReminders = due)
                        }
                        val dueList = ArrayList<Reminder>()
                        for (reminder in due) {
                            val key = reminder.id + ":" + (reminder.snoozedUntil ?: reminder.triggerAt)
                            if (notifiedDueKeys.add(key)) dueList.add(reminder)
                        }
                        dueList to collectDueCardNotificationsLocked(reminders, nowSecs)
                    }
                    dueToNotify.forEach { hooks.onReminderDue(it) }
                    cardNotifications.forEach { (title, cardId, boardId) ->
                        hooks.onCardDue(title, cardId, boardId)
                    }
                    delay(dueTickMs)
                }
            }
        }
    }

    private fun collectDueCardNotificationsLocked(
        reminders: List<Reminder>,
        nowSecs: Long,
    ): List<Triple<String, String, String?>> = locked {
        val st = _state.value
        if (st.cards.isEmpty()) return@locked emptyList()
        val lanesById = st.lanes.associateBy { it.id }
        val out = ArrayList<Triple<String, String, String?>>()
        for (cv in st.cards) {
            if (cv.card.isTemplate) continue
            val dueAt = cv.card.dueAt ?: continue
            val dueSecs = UtcTime.parseUtcEpochSecs(dueAt) ?: continue
            if (dueSecs > nowSecs) continue
            val key = cv.card.id + ":" + dueAt
            if (!notifiedDueCardKeys.add(key)) continue
            if (lanesById[cv.card.laneId]?.isDone == true) continue
            // Suppress stale overdue cards; reminders already cover cards that have one.
            if (nowSecs - dueSecs > 900L) continue
            val hasActiveReminder = reminders.any { r ->
                r.cardId == cv.card.id && r.deletedAt == null && r.dismissedAt == null
            }
            if (!hasActiveReminder) out.add(Triple(cv.card.title, cv.card.id, st.activeBoard?.id))
        }
        out
    }

    private fun markLocalMutation() = locked {
        mutationSeq++
        lastLocalMutationMs = platformNowMillis()
        focusCardsDirtyFlag = true
        syncUndoFlags()
    }

    private fun syncUndoFlags() = locked {
        _state.update {
            it.copy(
                canUndo = undoStack.canUndo,
                canRedo = undoStack.canRedo,
                focusCardsDirty = focusCardsDirtyFlag,
            )
        }
    }

    private fun showToast(
        message: UiMessage,
        isError: Boolean = false,
        canUndo: Boolean = false,
        canRedo: Boolean = false,
    ) {
        val (nextId, scope) = locked { ++toastSeq to sessionScope }
        _state.update { it.copy(toast = ToastMessage(nextId, message, isError, canUndo, canRedo)) }
        scope.launch {
            delay(3_200L)
            _state.update { st -> if (st.toast?.id == nextId) st.copy(toast = null) else st }
        }
    }

    fun dismissToast() = _state.update { it.copy(toast = null) }
    fun clearFormError() = _state.update { it.copy(formError = null, reminderError = null) }
    fun clearReminderError() = _state.update { it.copy(reminderError = null) }
    fun clearTagError() = _state.update { it.copy(tagError = null) }

    private fun withInFlight(key: String, block: suspend (Long) -> Unit) {
        val started: Pair<Long, CoroutineScope>? = locked {
            if (key in _state.value.inFlightIds) {
                null
            } else {
                val epoch = sessionEpoch
                _state.update { it.copy(inFlightIds = it.inFlightIds + key) }
                epoch to sessionScope
            }
        }
        if (started == null) return
        val (epoch, scope) = started
        scope.launch {
            try {
                block(epoch)
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                ifCurrentSession(epoch) {
                    _state.update { it.copy(inFlightIds = it.inFlightIds - key) }
                }
            }
        }
    }

    private fun isCardPending(cardId: String): Boolean = locked { cardId in _state.value.pendingCardIds }

    private fun markCardPending(cardId: String, isCreate: Boolean = false): Boolean = locked {
        if (cardId in _state.value.pendingCardIds) {
            false
        } else {
            _state.update {
                it.copy(
                    pendingCardIds = it.pendingCardIds + cardId,
                    pendingCreateIds = if (isCreate) it.pendingCreateIds + cardId else it.pendingCreateIds,
                )
            }
            true
        }
    }

    private fun clearCardPending(epoch: Long, cardId: String) {
        ifCurrentSession(epoch) {
            _state.update {
                it.copy(
                    pendingCardIds = it.pendingCardIds - cardId,
                    pendingCreateIds = it.pendingCreateIds - cardId,
                )
            }
        }
    }

    /** Keeps in-flight optimistic card create/patch state over refreshed or delta server cards. */
    private fun mergePendingCards(
        incoming: List<CardView>,
        existing: List<CardView>,
        pendingIds: Set<String>,
    ): List<CardView> {
        if (pendingIds.isEmpty()) return incoming
        val existingById = existing.associateBy { it.card.id }
        val incomingIds = incoming.mapTo(HashSet()) { it.card.id }
        val merged = incoming.map { cv ->
            if (cv.card.id in pendingIds) existingById[cv.card.id] ?: cv else cv
        } + pendingIds.mapNotNull { id ->
            if (id in incomingIds) null else existingById[id]
        }
        return merged.sortedBy { it.card.position }
    }

    /** Pending card IDs invalidated by a full board detail reload (missing pending patch, removed lane). */
    private fun pendingCardInvalidIds(
        incomingCards: List<CardView>,
        existingCards: List<CardView>,
        pendingIds: Set<String>,
        pendingCreateIds: Set<String>,
        laneIds: Set<String>,
    ): Set<String> {
        if (pendingIds.isEmpty()) return emptySet()
        val incomingIds = incomingCards.mapTo(HashSet()) { it.card.id }
        val existingById = existingCards.associateBy { it.card.id }
        return pendingIds.filterTo(HashSet()) { id ->
            val existing = existingById[id] ?: return@filterTo true
            existing.card.laneId !in laneIds || (id !in pendingCreateIds && id !in incomingIds)
        }
    }

    /** Best-effort read after a partial optimistic create failure to recover server-committed checklist items. */
    private suspend fun bestEffortGetCard(cardId: String): CardView? = try {
        repo.getCard(cardId)
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        null
    }

    // ── Loading & Refresh ────────────────────────────────────────────────────

    fun loadWorkspace(selectBoardId: String? = null) {
        locked {
            if (activeUserId == null) return@locked
            focusStatsReqGen++
            val epoch = currentEpoch()
            val gen = ++workspaceGen
            selectBoardJob?.cancel()
            boardGen++
            loadWorkspaceJob?.cancel()
            loadWorkspaceJob = locked { sessionScope }.launch {
                locked {
                    if (epoch == sessionEpoch && gen == workspaceGen) {
                        _state.update {
                            it.copy(
                                viewState = WorkspaceViewState.Loading,
                                errorMessage = null,
                                archivedCards = emptyList(),
                                archivedNextCursor = null,
                                archivedHasMore = false,
                                archivedLoading = false,
                                tagError = null,
                            )
                        }
                    }
                }
                try {
                    val boards = repo.listBoards()
                    val targetId = selectBoardId?.takeIf { id -> boards.any { it.id == id } }
                        ?: _state.value.activeBoard?.id?.takeIf { id -> boards.any { it.id == id } }
                        ?: boards.firstOrNull()?.id
                    val detail = targetId?.let { repo.getBoard(it) }
                    var remindersLoaded = true
                    val rems = try {
                        repo.listActiveReminders()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        remindersLoaded = false
                        _state.value.reminders
                    }
                    val current = locked {
                        if (epoch != sessionEpoch || gen != workspaceGen) {
                            false
                        } else {
                            val uid = activeUserId
                            if (detail == null) {
                                _state.update {
                                    it.copy(
                                        boards = boards,
                                        activeBoard = null,
                                        lanes = emptyList(),
                                        cards = emptyList(),
                                        pendingCardIds = emptySet(),
                                        pendingCreateIds = emptySet(),
                                        tags = emptyList(),
                                        archivedCards = emptyList(),
                                        archivedNextCursor = null,
                                        archivedHasMore = false,
                                        archivedLoading = false,
                                        tagError = null,
                                        reminders = rems,
                                        dueReminders = rems.filter { r -> UtcTime.isReminderDue(r) },
                                        viewState = WorkspaceViewState.Empty,
                                        syncRev = 0L,
                                        isOffline = false,
                                        isReadOnly = false,
                                    )
                                }
                                if (uid != null) {
                                    cache.saveBoards(uid, boards)
                                    if (remindersLoaded) cache.saveReminders(uid, rems)
                                }
                            } else {
                                applyBoardDetail(boards, detail, rems)
                                if (uid != null) {
                                    cacheBoardDetailLocked(detail)
                                    if (remindersLoaded) cache.saveReminders(uid, rems)
                                }
                            }
                            // Only reconcile OS alarms when the reminder fetch actually succeeded; a transient
                            // failure must not cancel cached alarms (e.g. Android AlarmManager metadata).
                            if (remindersLoaded) hooks.onRemindersSynced(rems)
                            true
                        }
                    }
                    if (!current) return@launch
                    if (remindersLoaded) flushPendingFocusSessions()
                    flushClientDiagnostics()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    val canUseCache = (err is KntException && (err.code == "network" || err.code == "http_0")) ||
                        repo.isOffline.value
                    val recoveredFromCache = if (canUseCache) {
                        loadCachedWorkspace(epoch, gen, selectBoardId)
                    } else {
                        false
                    }
                    if (canUseCache) {
                        ClientDiagnostics.record("warn", "sync", "offline_cache", "Using cached workspace while offline")
                    } else {
                        ClientDiagnostics.recordThrowable("workspace_load", err)
                    }
                    if (!recoveredFromCache) {
                        locked {
                            if (epoch == sessionEpoch && gen == workspaceGen) {
                                _state.update {
                                    it.copy(
                                        viewState = WorkspaceViewState.Error,
                                        errorMessage = err.toUiMessage(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun loadCachedWorkspace(epoch: Long, gen: Long, selectBoardId: String?): Boolean {
        val uid = locked { activeUserId } ?: return false
        val boards = cache.loadBoards(uid) ?: return false
        val currentActive = locked { _state.value.activeBoard?.id }
        val targetId = selectBoardId?.takeIf { id -> boards.any { it.id == id } }
            ?: currentActive?.takeIf { id -> boards.any { it.id == id } }
            ?: boards.firstOrNull()?.id
        val detail = targetId?.let { cache.loadBoardDetail(uid, it) }
        val rems = cache.loadReminders(uid) ?: locked { _state.value.reminders }
        val archivedPage = targetId?.let { cache.loadArchivedPage(uid, it) }
        val focusCacheKey = _state.value.focusBoardFilterId ?: FOCUS_ALL_CACHE_KEY
        val stats = cache.loadFocusStats(uid, focusCacheKey, _state.value.focusRangeDays, _state.value.focusHeatmapYear)
        val allStatsForHeatmap = if (focusCacheKey == FOCUS_ALL_CACHE_KEY) {
            stats
        } else {
            cache.loadFocusStats(uid, FOCUS_ALL_CACHE_KEY, _state.value.focusRangeDays, _state.value.focusHeatmapYear)
        }
        if (allStatsForHeatmap != null && allStatsForHeatmap.heatmapDays.isNotEmpty()) {
            locked { unfilteredHeatmapStats = allStatsForHeatmap.heatmapOnly() }
        }
        val focusCards = cache.loadFocusCards(uid, focusCacheKey).orEmpty()
        val sessions = cache.loadFocusSessions(uid, focusCacheKey).orEmpty()
        var applied = false
        locked {
            if (epoch != sessionEpoch || gen != workspaceGen) return@locked
            _state.update { st ->
                if (detail == null) {
                    st.copy(
                        boards = boards,
                        activeBoard = null,
                        lanes = emptyList(),
                        cards = emptyList(),
                        pendingCardIds = emptySet(),
                        pendingCreateIds = emptySet(),
                        tags = emptyList(),
                        archivedCards = archivedPage?.items.orEmpty(),
                        archivedNextCursor = archivedPage?.nextCursor,
                        archivedHasMore = archivedPage?.hasMore ?: false,
                        archivedLoading = false,
                        archivedLoaded = archivedPage != null,
                        tagError = null,
                        reminders = rems,
                        dueReminders = rems.filter { r -> UtcTime.isReminderDue(r) },
                        focusStats = stats,
                        focusCards = focusCards,
                        focusSessions = sessions,
                        focusSessionsCursor = null,
                        focusSessionsHasMore = false,
                        focusSessionsLoading = false,
                        viewState = WorkspaceViewState.Empty,
                        syncRev = 0L,
                        isOffline = true,
                        isReadOnly = true,
                        errorMessage = null,
                    )
                } else {
                    st.copy(
                        boards = boards,
                        activeBoard = detail.board,
                        lanes = detail.lanes,
                        cards = detail.cards,
                        pendingCardIds = emptySet(),
                        pendingCreateIds = emptySet(),
                        tags = detail.tags,
                        archivedCards = archivedPage?.items.orEmpty(),
                        archivedNextCursor = archivedPage?.nextCursor,
                        archivedHasMore = archivedPage?.hasMore ?: false,
                        archivedLoading = false,
                        archivedLoaded = archivedPage != null,
                        tagError = null,
                        reminders = rems,
                        dueReminders = rems.filter { r -> UtcTime.isReminderDue(r) },
                        focusStats = stats,
                        focusCards = focusCards,
                        focusSessions = sessions,
                        focusSessionsCursor = null,
                        focusSessionsHasMore = false,
                        focusSessionsLoading = false,
                        viewState = WorkspaceViewState.Board,
                        syncRev = detail.board.syncRev,
                        isOffline = true,
                        isReadOnly = true,
                        errorMessage = null,
                    )
                }
            }
            hooks.onRemindersSynced(rems)
            applied = true
        }
        return applied
    }

    fun selectBoard(boardId: String) {
        locked {
            val uid = activeUserId ?: return@locked
            if (_state.value.isReadOnly || _state.value.isOffline) {
                val detail = cache.loadBoardDetail(uid, boardId)
                if (detail == null) {
                    _state.update {
                        if (it.pendingOpenCard?.boardId == boardId) it.copy(pendingOpenCard = null) else it
                    }
                    showToast(uiMessage(UiMessageKey.BoardNotCached), isError = true)
                    return@locked
                }
                loadWorkspaceJob?.cancel()
                workspaceGen++
                undoStack.clear()
                syncUndoFlags()
                boardGen++
                selectBoardJob?.cancel()
                val rems = cache.loadReminders(uid) ?: _state.value.reminders
                val archivedPage = cache.loadArchivedPage(uid, boardId)
                _state.update {
                    it.copy(
                        activeBoard = detail.board,
                        lanes = detail.lanes,
                        cards = detail.cards,
                        pendingCardIds = emptySet(),
                        pendingCreateIds = emptySet(),
                        tags = detail.tags,
                        archivedCards = archivedPage?.items.orEmpty(),
                        archivedNextCursor = archivedPage?.nextCursor,
                        archivedHasMore = archivedPage?.hasMore ?: false,
                        archivedLoading = false,
                        archivedLoaded = archivedPage != null,
                        reminders = rems,
                        dueReminders = rems.filter { r -> UtcTime.isReminderDue(r) },
                        viewState = WorkspaceViewState.Board,
                        filterTagIds = emptySet(),
                        filterQuery = "",
                        tagError = null,
                        errorMessage = null,
                        syncRev = detail.board.syncRev,
                        isOffline = true,
                        isReadOnly = true,
                        pendingOpenCard = if (it.pendingOpenCard?.boardId != null && it.pendingOpenCard.boardId != boardId) null else it.pendingOpenCard,
                    )
                }
                return@locked
            }
            val epoch = currentEpoch()
            loadWorkspaceJob?.cancel()
            workspaceGen++
            undoStack.clear()
            syncUndoFlags()
            val gen = ++boardGen
            selectBoardJob?.cancel()
            _state.update {
                if (it.pendingOpenCard != null && it.pendingOpenCard.boardId != boardId) it.copy(pendingOpenCard = null) else it
            }
            selectBoardJob = locked { sessionScope }.launch {
                locked {
                    if (epoch == sessionEpoch && gen == boardGen) {
                        _state.update {
                            it.copy(
                                viewState = WorkspaceViewState.Loading,
                                filterTagIds = emptySet(),
                                filterQuery = "",
                                archivedCards = emptyList(),
                                archivedNextCursor = null,
                                archivedHasMore = false,
                                archivedLoading = false,
                                tagError = null,
                            )
                        }
                    }
                }
                try {
                    val detail = repo.getBoard(boardId)
                    val current = locked {
                        if (epoch != sessionEpoch || gen != boardGen) {
                            false
                        } else {
                            applyBoardDetail(_state.value.boards, detail, _state.value.reminders)
                            cacheBoardDetailLocked(detail)
                            val uid = activeUserId
                            if (uid != null) {
                                val archivedPage = cache.loadArchivedPage(uid, boardId)
                                _state.update {
                                    it.copy(
                                        archivedCards = archivedPage?.items.orEmpty(),
                                        archivedNextCursor = archivedPage?.nextCursor,
                                        archivedHasMore = archivedPage?.hasMore ?: false,
                                        archivedLoaded = archivedPage != null,
                                    )
                                }
                            }
                            true
                        }
                    }
                    if (!current) return@launch
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    val canUseCache = (err is KntException && (err.code == "network" || err.code == "http_0")) ||
                        repo.isOffline.value
                    val uid = locked { activeUserId }
                    val cachedDetail = if (canUseCache && uid != null) cache.loadBoardDetail(uid, boardId) else null
                    locked {
                        if (epoch == sessionEpoch && gen == boardGen) {
                            if (cachedDetail != null && uid != null) {
                                val rems = cache.loadReminders(uid) ?: _state.value.reminders
                                val archivedPage = cache.loadArchivedPage(uid, boardId)
                                _state.update {
                                    it.copy(
                                        activeBoard = cachedDetail.board,
                                        lanes = cachedDetail.lanes,
                                        cards = cachedDetail.cards,
                                        pendingCardIds = emptySet(),
                                        pendingCreateIds = emptySet(),
                                        tags = cachedDetail.tags,
                                        archivedCards = archivedPage?.items.orEmpty(),
                                        archivedNextCursor = archivedPage?.nextCursor,
                                        archivedHasMore = archivedPage?.hasMore ?: false,
                                        archivedLoading = false,
                                        archivedLoaded = archivedPage != null,
                                        reminders = rems,
                                        dueReminders = rems.filter { r -> UtcTime.isReminderDue(r) },
                                        viewState = WorkspaceViewState.Board,
                                        syncRev = cachedDetail.board.syncRev,
                                        isOffline = true,
                                        isReadOnly = true,
                                        errorMessage = null,
                                    )
                                }
                            } else {
                                val pending = _state.value.pendingOpenCard
                                val keepAgendaOpen = pending?.keepAgendaOpen == true && pending.boardId == boardId
                                if (keepAgendaOpen && _state.value.activeBoard != null) {
                                    _state.update {
                                        it.copy(
                                            viewState = WorkspaceViewState.Board,
                                            errorMessage = null,
                                            pendingOpenCard = null,
                                        )
                                    }
                                    showToast(err.toUiMessage(), isError = true)
                                } else {
                                    _state.update {
                                        it.copy(
                                            viewState = WorkspaceViewState.Error,
                                            errorMessage = err.toUiMessage(),
                                            pendingOpenCard = if (keepAgendaOpen) null else it.pendingOpenCard,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun applyBoardDetail(boards: List<Board>, detail: BoardDetail, rems: List<Reminder>) {
        _state.update {
            val sameBoard = it.activeBoard?.id == detail.board.id
            val laneIds = detail.lanes.mapTo(HashSet()) { lane -> lane.id }
            val invalidPending = if (sameBoard) {
                pendingCardInvalidIds(detail.cards, it.cards, it.pendingCardIds, it.pendingCreateIds, laneIds)
            } else {
                emptySet()
            }
            val eligiblePending = if (sameBoard) it.pendingCardIds - invalidPending else emptySet()
            val existingEligible = if (sameBoard) it.cards.filter { cv -> cv.card.id in eligiblePending } else emptyList()
            it.copy(
                boards = boards,
                activeBoard = detail.board,
                lanes = detail.lanes,
                cards = if (sameBoard) mergePendingCards(detail.cards, existingEligible, eligiblePending) else detail.cards,
                pendingCardIds = eligiblePending,
                pendingCreateIds = if (sameBoard) it.pendingCreateIds - invalidPending else emptySet(),
                tags = detail.tags,
                archivedCards = emptyList(),
                archivedNextCursor = null,
                archivedHasMore = false,
                archivedLoading = false,
                archivedLoaded = false,
                tagError = null,
                reminders = rems,
                dueReminders = rems.filter { r -> UtcTime.isReminderDue(r) },
                viewState = WorkspaceViewState.Board,
                errorMessage = null,
                syncRev = detail.board.syncRev,
                isOffline = false,
                isReadOnly = false,
            )
        }
    }

    private suspend fun reloadActiveBoardSilently(boardId: String) {
        val epoch = currentEpoch()
        val mutSeq = locked { mutationSeq }
        try {
            val detail = repo.getBoard(boardId)
            val applied = locked {
                if (epoch == sessionEpoch && mutSeq == mutationSeq) {
                    val uid = activeUserId
                    if (uid != null) cacheBoardDetailLocked(detail)
                    _state.update {
                        if (it.activeBoard?.id == boardId) {
                            val boards = it.boards.map { b -> if (b.id == boardId) detail.board else b }
                            val laneIds = detail.lanes.mapTo(HashSet()) { lane -> lane.id }
                            val invalidPending = pendingCardInvalidIds(
                                detail.cards, it.cards, it.pendingCardIds, it.pendingCreateIds, laneIds,
                            )
                            val eligiblePending = it.pendingCardIds - invalidPending
                            val existingEligible = it.cards.filter { cv -> cv.card.id in eligiblePending }
                            it.copy(
                                boards = boards,
                                activeBoard = detail.board,
                                lanes = detail.lanes,
                                cards = mergePendingCards(detail.cards, existingEligible, eligiblePending),
                                pendingCardIds = eligiblePending,
                                pendingCreateIds = it.pendingCreateIds - invalidPending,
                                tags = detail.tags,
                                syncRev = detail.board.syncRev,
                                isOffline = false,
                                isReadOnly = false,
                            )
                        } else {
                            it
                        }
                    }
                    true
                } else {
                    false
                }
            }
            if (!applied) return
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            if (err is KntException && err.code == "not_found") {
                val isStale = locked { epoch == sessionEpoch && _state.value.activeBoard?.id == boardId }
                if (isStale) {
                    val nextId = locked {
                        val boards = _state.value.boards.filterNot { it.id == boardId }
                        activeUserId?.let { uid -> cache.saveBoards(uid, boards) }
                        boards.firstOrNull()?.id
                    }
                    loadWorkspace(selectBoardId = nextId)
                }
            }
        }
    }

    private suspend fun refreshBoardsSilently() {
        val epoch = currentEpoch()
        try {
            val boards = repo.listBoards()
            var reloadMissing = false
            var nextId: String? = null
            locked {
                if (epoch != sessionEpoch) return@locked
                _state.update { it.copy(boards = boards) }
                activeUserId?.let { cache.saveBoards(it, boards) }
                val activeId = _state.value.activeBoard?.id
                if (activeId != null && boards.none { it.id == activeId }) {
                    reloadMissing = true
                    nextId = boards.firstOrNull()?.id
                }
            }
            if (reloadMissing) loadWorkspace(selectBoardId = nextId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    }

    /** Applies the in-app Notifications toggle: stops/reschedules alerts and reattaches active focus notifications. */
    fun onNotificationsConsentChanged(enabled: Boolean) {
        val epoch = currentEpoch()
        val (scope, cachedReminders, activeFocus) = locked {
            if (enabled) {
                notifiedDueKeys.clear()
                notifiedDueCardKeys.clear()
            }
            Triple(
                sessionScope,
                _state.value.reminders,
                if (enabled && focusMachine.state == FocusState.Running) {
                    focusMachine.cardTitle to focusMachine.remainingSeconds
                } else {
                    null
                },
            )
        }
        scope.launch {
            if (!isEpochCurrent(epoch)) return@launch
            hooks.onNotificationConsentChanged(enabled)
            if (!enabled || !isEpochCurrent(epoch)) return@launch
            if (cachedReminders.isNotEmpty()) hooks.onRemindersSynced(cachedReminders)
            if (!isEpochCurrent(epoch)) return@launch
            activeFocus?.let { (title, remaining) -> hooks.onFocusStarted(title, remaining) }
            if (isEpochCurrent(epoch)) refreshReminders()
        }
    }

    fun refreshReminders() {
        val request = locked {
            if (activeUserId == null) return@locked null
            reminderRefreshGen++
            Triple(sessionEpoch, sessionScope, reminderRefreshGen)
        } ?: return
        val (epoch, scope, gen) = request
        scope.launch {
            try {
                val rems = repo.listActiveReminders()
                ifCurrentSession(epoch) {
                    if (gen != reminderRefreshGen) return@ifCurrentSession
                    _state.update {
                        it.copy(
                            reminders = rems,
                            dueReminders = rems.filter { r -> UtcTime.isReminderDue(r) },
                        )
                    }
                    activeUserId?.let { cache.saveReminders(it, rems) }
                    hooks.onRemindersSynced(rems)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            }
        }
    }

    // ── Filter ───────────────────────────────────────────────────────────────

    fun setFilterQuery(q: String) = _state.update { it.copy(filterQuery = q) }

    fun toggleFilterTag(tagId: String) = _state.update { st ->
        val next = if (tagId in st.filterTagIds) st.filterTagIds - tagId else st.filterTagIds + tagId
        st.copy(filterTagIds = next)
    }

    fun clearFilters() = _state.update { it.copy(filterQuery = "", filterTagIds = emptySet()) }

    // ── Undo / Redo ──────────────────────────────────────────────────────────

    fun undo() = withInFlight("undo_redo") { epoch ->
            if (rejectReadOnly()) return@withInFlight
        val entry = locked { if (epoch == sessionEpoch) undoStack.takeUndo() else null }
            ?: return@withInFlight
        try {
            entry.undo()
            ifCurrentSession(epoch) {
                undoStack.completeUndo(entry)
                syncUndoFlags()
                markLocalMutation()
                showToast(uiMessage(UiMessageKey.Undone, UiArg.Message(entry.label)), canRedo = true)
            }
        } catch (ce: CancellationException) {
            ifCurrentSession(epoch) {
                undoStack.restoreUndo(entry)
                syncUndoFlags()
            }
            throw ce
        } catch (err: Throwable) {
            ifCurrentSession(epoch) {
                undoStack.restoreUndo(entry)
                syncUndoFlags()
                showToast(err.toUiMessage(), isError = true)
            }
        }
    }

    fun redo() = withInFlight("undo_redo") { epoch ->
            if (rejectReadOnly()) return@withInFlight
        val entry = locked { if (epoch == sessionEpoch) undoStack.takeRedo() else null }
            ?: return@withInFlight
        try {
            entry.redo()
            ifCurrentSession(epoch) {
                undoStack.completeRedo(entry)
                syncUndoFlags()
                markLocalMutation()
                showToast(uiMessage(UiMessageKey.Redone, UiArg.Message(entry.label)), canUndo = true)
            }
        } catch (ce: CancellationException) {
            ifCurrentSession(epoch) {
                undoStack.restoreRedo(entry)
                syncUndoFlags()
            }
            throw ce
        } catch (err: Throwable) {
            ifCurrentSession(epoch) {
                undoStack.restoreRedo(entry)
                syncUndoFlags()
                showToast(err.toUiMessage(), isError = true)
            }
        }
    }

    // ── Agenda ───────────────────────────────────────────────────────────────

    fun setAgendaVisible(visible: Boolean) {
        locked { agendaVisible = visible }
    }

    private fun scheduleAgendaRefreshIfLoaded() {
        val (epoch, scope, shouldRefresh) = locked {
            Triple(sessionEpoch, sessionScope, agendaVisible && _state.value.agenda != null)
        }
        if (!shouldRefresh) return
        locked {
            agendaDebounceJob?.cancel()
            agendaDebounceJob = scope.launch {
                delay(120L)
                ifCurrentSession(epoch) {
                    val canRefresh = locked { agendaVisible && _state.value.agenda != null }
                    if (canRefresh) {
                        loadAgenda(force = true)
                    }
                }
            }
        }
    }

    fun loadAgenda(force: Boolean = false) {
        val started = locked {
            val uid = activeUserId
            if (uid == null || (!force && _state.value.agendaLoading)) {
                null
            } else {
                agendaDebounceJob?.cancel()
                agendaDebounceJob = null
                val gen = ++agendaReqGen
                Triple(uid, sessionEpoch, sessionScope) to gen
            }
        } ?: return
        val (ctx, gen) = started
        val (uid, epoch, scope) = ctx
        val st = _state.value
        if (st.isOffline || st.isReadOnly) {
            val cached = st.agenda ?: cache.loadAgenda(uid)
            _state.update {
                if (cached != null) {
                    it.copy(
                        agenda = cached,
                        agendaLoading = false,
                        agendaLoaded = true,
                        agendaError = null,
                    )
                } else {
                    it.copy(
                        agenda = null,
                        agendaLoading = false,
                        agendaLoaded = true,
                        agendaError = uiMessage(UiMessageKey.AgendaNotCached),
                    )
                }
            }
            return
        }
        _state.update { it.copy(agendaLoading = true, agendaError = null) }
        scope.launch {
            try {
                val response = repo.getAgenda(
                    fromIso = null,
                    toIso = null,
                    tzOffsetMinutes = UtcTime.currentTzOffsetMinutes(),
                )
                locked {
                    if (epoch == sessionEpoch && gen == agendaReqGen) {
                        cache.saveAgenda(uid, response)
                        _state.update {
                            it.copy(
                                agenda = response,
                                agendaLoading = false,
                                agendaLoaded = true,
                                agendaError = null,
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                locked {
                    if (epoch == sessionEpoch && gen == agendaReqGen) {
                        val fallback = _state.value.agenda ?: cache.loadAgenda(uid)
                        if (fallback != null) {
                            _state.update {
                                it.copy(
                                    agenda = fallback,
                                    agendaLoading = false,
                                    agendaLoaded = true,
                                    agendaError = err.toUiMessage(),
                                )
                            }
                        } else {
                            _state.update {
                                it.copy(
                                    agenda = null,
                                    agendaLoading = false,
                                    agendaLoaded = true,
                                    agendaError = err.toUiMessage(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun startAgendaCardOp(cardId: String): Triple<Long, CoroutineScope, String>? = locked {
        val st = _state.value
        val key = "agenda_card_$cardId"
        if (key in st.inFlightIds || cardId in st.pendingCardIds || cardId in st.pendingCreateIds) {
            null
        } else {
            val epoch = sessionEpoch
            val scope = sessionScope
            _state.update { it.copy(inFlightIds = it.inFlightIds + key) }
            Triple(epoch, scope, key)
        }
    }

    private fun finishAgendaCardOp(epoch: Long, key: String) {
        ifCurrentSession(epoch) {
            _state.update { it.copy(inFlightIds = it.inFlightIds - key) }
        }
    }

    fun rescheduleAgendaCardToToday(agendaCard: AgendaCard) {
        if (rejectReadOnly()) return
        val cardId = agendaCard.card.id
        val previousDue = agendaCard.card.dueAt
        val today = UtcTime.nowLocalDateParts()
        val nowSecs = UtcTime.nowEpochSeconds()
        val fivePmIso = UtcTime.localDateTimeToUtcIso(today, 17, 0)
        val fivePmEpoch = UtcTime.parseUtcEpochSecs(fivePmIso) ?: nowSecs
        val endOfDayIso = UtcTime.localDateTimeToUtcIso(today, 23, 59)
        val endOfDayEpoch = UtcTime.parseUtcEpochSecs(endOfDayIso) ?: nowSecs
        val targetDue = when {
            fivePmEpoch > nowSecs -> fivePmIso
            endOfDayEpoch > nowSecs -> UtcTime.formatUtcIsoEpoch(minOf(nowSecs + 3_600L, endOfDayEpoch))
            else -> endOfDayIso
        }
        val (epoch, scope, key) = startAgendaCardOp(cardId) ?: return
        markLocalMutation()
        _state.update { st ->
            st.copy(
                agenda = st.agenda?.let { a ->
                    a.copy(cards = a.cards.map {
                        if (it.card.id == cardId) it.copy(card = it.card.copy(dueAt = targetDue)) else it
                    })
                },
            )
        }
        scope.launch {
            try {
                val updated = repo.updateCard(cardId, CardPatch(dueAt = PatchOpt.Set(targetDue)))
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    _state.update { st ->
                        st.copy(
                            agenda = st.agenda?.let { a ->
                                a.copy(cards = a.cards.map {
                                    if (it.card.id == cardId) it.copy(card = updated.card) else it
                                })
                            },
                            cards = st.cards.map { cv -> if (cv.card.id == cardId) updated else cv },
                        )
                    }
                    showToast(uiMessage(UiMessageKey.CardSaved))
                    loadAgenda(force = true)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    _state.update { st ->
                        st.copy(
                            agenda = st.agenda?.let { a ->
                                a.copy(cards = a.cards.map {
                                    if (it.card.id == cardId && it.card.dueAt == targetDue) {
                                        it.copy(card = it.card.copy(dueAt = previousDue))
                                    } else {
                                        it
                                    }
                                })
                            },
                        )
                    }
                    showToast(err.toUiMessage(), isError = true)
                }
            } finally {
                finishAgendaCardOp(epoch, key)
            }
        }
    }

    fun moveAgendaCardToDone(agendaCard: AgendaCard, onSettled: (Boolean) -> Unit = {}) {
        val doneLaneId = agendaCard.doneLaneId
        if (doneLaneId == null) {
            onSettled(false)
            return
        }
        if (rejectReadOnly()) {
            onSettled(false)
            return
        }
        val cardId = agendaCard.card.id
        val previousCard = _state.value.agenda?.cards?.firstOrNull { it.card.id == cardId } ?: agendaCard
        val hasActiveReminder = previousCard.reminders.any { it.deletedAt == null && it.dismissedAt == null }
        val (epoch, scope, key) = startAgendaCardOp(cardId) ?: run {
            onSettled(false)
            return
        }
        var settled = false
        fun settle(success: Boolean) {
            if (settled) return
            settled = true
            onSettled(success)
        }
        markLocalMutation()
        if (!hasActiveReminder) {
            _state.update { st ->
                st.copy(
                    agenda = st.agenda?.let { a -> a.copy(cards = a.cards.filterNot { it.card.id == cardId }) },
                )
            }
        }
        scope.launch {
            try {
                val moved = repo.moveCard(cardId, doneLaneId, null, null)
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    _state.update { st ->
                        st.copy(
                            cards = st.cards.map { cv -> if (cv.card.id == cardId) cv.copy(card = moved) else cv }
                                .sortedBy { it.card.position },
                        )
                    }
                    showToast(uiMessage(UiMessageKey.CardMoved))
                    loadAgenda(force = true)
                    settle(true)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    _state.update { st ->
                        val agenda = st.agenda
                        if (agenda == null || agenda.cards.any { it.card.id == cardId }) {
                            st
                        } else {
                            st.copy(
                                agenda = agenda.copy(
                                    cards = (agenda.cards + previousCard).sortedBy { it.card.dueAt.orEmpty() },
                                ),
                            )
                        }
                    }
                    showToast(err.toUiMessage(), isError = true)
                    settle(false)
                }
            } finally {
                finishAgendaCardOp(epoch, key)
                settle(false)
            }
        }
    }

    // ── Boards CRUD ──────────────────────────────────────────────────────────

    fun createBoard(
        name: String,
        template: BoardTemplate,
        themeAccent: String?,
        includeSampleCards: Boolean = false,
        prefixMode: String = "color",
        iconKind: String? = null,
        iconValue: String? = null,
        backgroundPreset: String = "default",
        description: String = "",
        onSuccess: () -> Unit,
    ) {
        if (rejectReadOnly()) return
        if (_state.value.isSaving) return
        val epoch = currentEpoch()
        _state.update { it.copy(isSaving = true, formError = null) }
        locked { sessionScope }.launch {
            try {
                val clean = Validation.nonEmpty("Board name", name, Validation.MAX_NAME_LEN)
                val cleanDesc = Validation.validateBoardDescription(description)
                val prefix = BoardIcons.resolve(prefixMode, iconKind, iconValue)
                val detail = repo.createBoard(clean, template, themeAccent, includeSampleCards, prefix.mode, prefix.iconKind, prefix.iconValue, backgroundPreset, cleanDesc)
                ifCurrentSession(epoch) {
                    boardGen++
                    cardRemGen++
                    undoStack.clear()
                    markLocalMutation()
                    val nextBoards = if (_state.value.boards.any { it.id == detail.board.id }) {
                        _state.value.boards
                    } else {
                        _state.value.boards + detail.board
                    }
                    applyBoardDetail(nextBoards, detail, _state.value.reminders)
                    _state.update {
                        it.copy(
                            isSaving = false,
                            filterQuery = "",
                            filterTagIds = emptySet(),
                            archivedCards = emptyList(),
                            archivedNextCursor = null,
                            archivedHasMore = false,
                            archivedLoading = false,
                            tagError = null,
                        )
                    }
                    showToast(uiMessage(UiMessageKey.BoardCreated, UiArg.Text(detail.board.name)))
                    onSuccess()
                }
            } catch (ce: CancellationException) {
                ifCurrentSession(epoch) { _state.update { it.copy(isSaving = false) } }
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    _state.update { it.copy(isSaving = false, formError = err.toUiMessage()) }
                }
            }
        }
    }

    fun importTrelloBoard(
        name: String,
        themeAccent: String?,
        includeArchived: Boolean,
        trelloBoardJson: String,
        prefixMode: String = "color",
        iconKind: String? = null,
        iconValue: String? = null,
        description: String = "",
        backgroundPreset: String = "default",
        onSuccess: () -> Unit,
    ) {
        if (rejectReadOnly()) return
        if (_state.value.isSaving) return
        val epoch = currentEpoch()
        _state.update { it.copy(isSaving = true, formError = null) }
        locked { sessionScope }.launch {
            try {
                val clean = Validation.nonEmpty("Board name", name, Validation.MAX_NAME_LEN)
                val cleanDesc = Validation.validateBoardDescription(description)
                val prefix = BoardIcons.resolve(prefixMode, iconKind, iconValue)
                val detail = repo.importTrelloBoard(clean, themeAccent, includeArchived, trelloBoardJson, prefix.mode, prefix.iconKind, prefix.iconValue, cleanDesc, backgroundPreset)
                ifCurrentSession(epoch) {
                    boardGen++
                    cardRemGen++
                    undoStack.clear()
                    markLocalMutation()
                    val nextBoards = if (_state.value.boards.any { it.id == detail.board.id }) {
                        _state.value.boards
                    } else {
                        _state.value.boards + detail.board
                    }
                    applyBoardDetail(nextBoards, detail, _state.value.reminders)
                    _state.update {
                        it.copy(
                            isSaving = false,
                            filterQuery = "",
                            filterTagIds = emptySet(),
                            archivedCards = emptyList(),
                            archivedNextCursor = null,
                            archivedHasMore = false,
                            archivedLoading = false,
                            tagError = null,
                        )
                    }
                    refreshReminders()
                    showToast(uiMessage(UiMessageKey.BoardImported, UiArg.Text(detail.board.name)))
                    onSuccess()
                }
            } catch (ce: CancellationException) {
                ifCurrentSession(epoch) { _state.update { it.copy(isSaving = false) } }
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    _state.update { it.copy(isSaving = false, formError = err.toUiMessage()) }
                }
            }
        }
    }

    fun updateBoard(
        boardId: String,
        name: String,
        themeAccent: String?,
        prefixMode: String = "color",
        iconKind: String? = null,
        iconValue: String? = null,
        backgroundPreset: String? = null,
        description: String? = null,
        onSuccess: () -> Unit,
    ) {
        if (rejectReadOnly()) return
        if (_state.value.isSaving) return
        val epoch = currentEpoch()
        _state.update { it.copy(isSaving = true, formError = null) }
        locked { sessionScope }.launch {
            try {
                val clean = Validation.nonEmpty("Board name", name, Validation.MAX_NAME_LEN)
                val cleanDesc = description?.let { Validation.validateBoardDescription(it) }
                val accentOpt = if (themeAccent.isNullOrBlank()) PatchOpt.Clear else PatchOpt.Set(themeAccent)
                val prefix = BoardIcons.resolve(prefixMode, iconKind, iconValue)
                val iconKindOpt = prefix.iconKind?.let { PatchOpt.Set(it) } ?: PatchOpt.Clear
                val iconValueOpt = prefix.iconValue?.let { PatchOpt.Set(it) } ?: PatchOpt.Clear
                val updated = repo.updateBoard(
                    boardId,
                    BoardPatch(
                        name = clean,
                        description = cleanDesc,
                        themeAccent = accentOpt,
                        prefixMode = PatchOpt.Set(prefix.mode),
                        iconKind = iconKindOpt,
                        iconValue = iconValueOpt,
                        backgroundPreset = backgroundPreset,
                    ),
                )
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    _state.update { st ->
                        st.copy(
                            isSaving = false,
                            boards = st.boards.map { if (it.id == updated.id) updated else it },
                            activeBoard = if (st.activeBoard?.id == updated.id) updated else st.activeBoard,
                        )
                    }
                    showToast(uiMessage(UiMessageKey.BoardUpdated))
                    onSuccess()
                }
            } catch (ce: CancellationException) {
                ifCurrentSession(epoch) { _state.update { it.copy(isSaving = false) } }
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    _state.update { it.copy(isSaving = false, formError = err.toUiMessage()) }
                }
            }
        }
    }

    fun deleteBoard(boardId: String, onSuccess: () -> Unit) {
        if (rejectReadOnly()) return
        if (_state.value.isSaving) return
        val epoch = currentEpoch()
        _state.update { it.copy(isSaving = true) }
        val prevBoard = _state.value.boards.firstOrNull { it.id == boardId }
        locked { sessionScope }.launch {
            try {
                repo.deleteBoard(boardId)
                ifCurrentSession(epoch) {
                    undoStack.push(
                        UndoStack.Entry(
                            label = uiMessage(UiMessageKey.UndoDeleteBoard, UiArg.Text(prevBoard?.name.orEmpty())),
                            undo = {
                                repo.restoreBoard(boardId)
                                loadWorkspace(selectBoardId = boardId)
                            },
                            redo = {
                                repo.deleteBoard(boardId)
                                loadWorkspace()
                            },
                        ),
                    )
                    markLocalMutation()
                    val remaining = _state.value.boards.filterNot { it.id == boardId }
                    if (remaining.isEmpty()) {
                        _state.update {
                            it.copy(
                                isSaving = false,
                                boards = emptyList(),
                                activeBoard = null,
                                lanes = emptyList(),
                                cards = emptyList(),
                                pendingCardIds = emptySet(),
                                pendingCreateIds = emptySet(),
                                tags = emptyList(),
                                archivedCards = emptyList(),
                                archivedNextCursor = null,
                                archivedHasMore = false,
                                archivedLoading = false,
                                viewState = WorkspaceViewState.Empty,
                            )
                        }
                    } else {
                        _state.update { it.copy(isSaving = false) }
                        loadWorkspace(selectBoardId = remaining.first().id)
                    }
                    refreshReminders()
                    showToast(uiMessage(UiMessageKey.BoardDeleted), canUndo = true)
                    onSuccess()
                }
            } catch (ce: CancellationException) {
                ifCurrentSession(epoch) { _state.update { it.copy(isSaving = false) } }
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    _state.update { it.copy(isSaving = false) }
                    showToast(err.toUiMessage(), isError = true)
                }
            }
        }
    }

    // ── Lanes CRUD ───────────────────────────────────────────────────────────

    fun createLane(
        name: String,
        accentColor: String?,
        wipLimit: Int?,
        isDone: Boolean = false,
        prefixMode: String = "color",
        iconKind: String? = null,
        iconValue: String? = null,
        showErrorAsToast: Boolean = false,
        onSuccess: (Lane) -> Unit,
    ) {
        if (rejectReadOnly()) return
        val boardId = _state.value.activeBoard?.id ?: return
        if (_state.value.isSaving) return
        val epoch = currentEpoch()
        _state.update { it.copy(isSaving = true, formError = null) }
        locked { sessionScope }.launch {
            try {
                val clean = Validation.nonEmpty("Lane name", name, Validation.MAX_NAME_LEN)
                val lane = repo.createLane(boardId, clean, accentColor, wipLimit, isDone, prefixMode, iconKind, iconValue)
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    _state.update { st ->
                        val next = (st.lanes.filterNot { it.id == lane.id } + lane).sortedBy { it.position }
                        st.copy(isSaving = false, lanes = next)
                    }
                    showToast(uiMessage(UiMessageKey.LaneCreated, UiArg.Text(lane.name)))
                    onSuccess(lane)
                }
            } catch (ce: CancellationException) {
                ifCurrentSession(epoch) { _state.update { it.copy(isSaving = false) } }
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    val uiErr = err.toUiMessage()
                    if (showErrorAsToast) {
                        _state.update { it.copy(isSaving = false) }
                        showToast(uiErr, isError = true)
                    } else {
                        _state.update { it.copy(isSaving = false, formError = uiErr) }
                    }
                }
            }
        }
    }

    fun updateLane(
        laneId: String,
        name: String,
        accentColor: String?,
        wipLimit: Int?,
        isDone: Boolean = false,
        prefixMode: String? = null,
        iconKind: String? = null,
        iconValue: String? = null,
        onSuccess: () -> Unit,
    ) {
        if (rejectReadOnly()) return
        if (_state.value.isSaving) return
        val epoch = currentEpoch()
        _state.update { it.copy(isSaving = true, formError = null) }
        locked { sessionScope }.launch {
            try {
                val clean = Validation.nonEmpty("Lane name", name, Validation.MAX_NAME_LEN)
                val accentOpt = if (accentColor.isNullOrBlank()) PatchOpt.Clear else PatchOpt.Set(accentColor)
                val wipOpt = if (wipLimit == null || wipLimit <= 0) PatchOpt.Clear else PatchOpt.Set(wipLimit)
                val updated = repo.updateLane(
                    laneId,
                    LanePatch(
                        name = clean,
                        accentColor = accentOpt,
                        wipLimit = wipOpt,
                        isDone = isDone,
                        prefixMode = prefixMode?.let { PatchOpt.Set(it) } ?: PatchOpt.Unset,
                        iconKind = if (prefixMode == "icon" && iconKind != null) PatchOpt.Set(iconKind) else PatchOpt.Unset,
                        iconValue = if (prefixMode == "icon" && iconValue != null) PatchOpt.Set(iconValue) else PatchOpt.Unset,
                    ),
                )
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    _state.update { st ->
                        st.copy(isSaving = false, lanes = st.lanes.map { if (it.id == updated.id) updated else it })
                    }
                    showToast(uiMessage(UiMessageKey.LaneUpdated))
                    onSuccess()
                }
            } catch (ce: CancellationException) {
                ifCurrentSession(epoch) { _state.update { it.copy(isSaving = false) } }
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    _state.update { it.copy(isSaving = false, formError = err.toUiMessage()) }
                }
            }
        }
    }

    fun moveLane(laneId: String, moveLeft: Boolean) {
        if (rejectReadOnly()) return
        val lanes = _state.value.lanes.sortedBy { it.position }
        val idx = lanes.indexOfFirst { it.id == laneId }
        if (idx < 0) return
        val target = if (moveLeft) idx - 1 else idx + 1
        if (target !in lanes.indices) return
        val laneName = lanes[idx].name
        val prevBeforeId = lanes.getOrNull(idx - 1)?.id
        val prevAfterId = lanes.getOrNull(idx + 1)?.id
        val beforeId: String?
        val afterId: String?
        if (moveLeft) {
            beforeId = if (idx >= 2) lanes[idx - 2].id else null
            afterId = lanes[idx - 1].id
        } else {
            beforeId = lanes[idx + 1].id
            afterId = if (idx + 2 < lanes.size) lanes[idx + 2].id else null
        }
        val epoch = currentEpoch()
        locked { sessionScope }.launch {
            try {
                val updated = repo.reorderLane(laneId, beforeId, afterId)
                ifCurrentSession(epoch) {
                    undoStack.push(
                        UndoStack.Entry(
                            label = uiMessage(UiMessageKey.UndoMoveLane, UiArg.Text(laneName)),
                            undo = {
                                repo.reorderLane(laneId, prevBeforeId, prevAfterId)
                                _state.value.activeBoard?.id?.let { reloadActiveBoardSilently(it) }
                            },
                            redo = {
                                repo.reorderLane(laneId, beforeId, afterId)
                                _state.value.activeBoard?.id?.let { reloadActiveBoardSilently(it) }
                            },
                        ),
                    )
                    markLocalMutation()
                    _state.update { st ->
                        st.copy(lanes = (st.lanes.filterNot { it.id == updated.id } + updated).sortedBy { it.position })
                    }
                    showToast(uiMessage(UiMessageKey.LaneReordered), canUndo = true)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
            }
        }
    }

    /** Optimistic drag-and-drop lane reorder relative to a target lane (desktop). */
    fun reorderLane(draggedId: String, targetId: String) {
        if (rejectReadOnly()) return
        if (draggedId == targetId) return
        val lanes = _state.value.lanes.sortedBy { it.position }
        val dragIdx = lanes.indexOfFirst { it.id == draggedId }
        val targetIdx = lanes.indexOfFirst { it.id == targetId }
        if (dragIdx < 0 || targetIdx < 0) return
        val movingRight = dragIdx < targetIdx
        val prevBeforeId = lanes.getOrNull(dragIdx - 1)?.id
        val prevAfterId = lanes.getOrNull(dragIdx + 1)?.id
        val laneName = lanes[dragIdx].name
        val beforeId: String?
        val afterId: String?
        if (movingRight) {
            beforeId = targetId
            afterId = if (targetIdx + 1 < lanes.size) lanes[targetIdx + 1].id else null
        } else {
            beforeId = if (targetIdx > 0) lanes[targetIdx - 1].id else null
            afterId = targetId
        }
        val bPos = beforeId?.let { id -> lanes.firstOrNull { it.id == id }?.position }
        val aPos = afterId?.let { id -> lanes.firstOrNull { it.id == id }?.position }
        val optimisticPos = try {
            LexoRank.rankBetween(bPos, aPos)
        } catch (_: Throwable) {
            lanes[dragIdx].position
        }
        val moved = lanes[dragIdx]
        val without = lanes.filterNot { it.id == draggedId }
        val insertAt = if (movingRight) {
            without.indexOfFirst { it.id == targetId } + 1
        } else {
            without.indexOfFirst { it.id == targetId }
        }
        val optimistic = without.toMutableList().apply {
            add(insertAt.coerceIn(0, size), moved.copy(position = optimisticPos))
        }
        _state.update { it.copy(lanes = optimistic) }
        markLocalMutation()
        val epoch = currentEpoch()
        locked { sessionScope }.launch {
            try {
                val updated = repo.reorderLane(draggedId, beforeId, afterId)
                ifCurrentSession(epoch) {
                    undoStack.push(
                        UndoStack.Entry(
                            label = uiMessage(UiMessageKey.UndoReorderLane, UiArg.Text(laneName)),
                            undo = {
                                repo.reorderLane(draggedId, prevBeforeId, prevAfterId)
                                _state.value.activeBoard?.id?.let { reloadActiveBoardSilently(it) }
                            },
                            redo = {
                                repo.reorderLane(draggedId, beforeId, afterId)
                                _state.value.activeBoard?.id?.let { reloadActiveBoardSilently(it) }
                            },
                        ),
                    )
                    markLocalMutation()
                    _state.update { st ->
                        st.copy(lanes = (st.lanes.filterNot { it.id == updated.id } + updated).sortedBy { it.position })
                    }
                    showToast(uiMessage(UiMessageKey.LaneReordered), canUndo = true)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                if (isEpochCurrent(epoch)) {
                    _state.value.activeBoard?.id?.let { reloadActiveBoardSilently(it) }
                    ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
                }
            }
        }
    }

    fun setLaneCollapsed(laneId: String, collapsed: Boolean) {
        if (rejectReadOnly()) return
        val lane = _state.value.lanes.firstOrNull { it.id == laneId } ?: return
        if (_state.value.isSaving) return
        val epoch = currentEpoch()
        locked { sessionScope }.launch {
            try {
                val accent = lane.accentColor
                val accentPatch: PatchOpt<String> =
                    if (accent.isNullOrBlank()) PatchOpt.Clear else PatchOpt.Set(accent)
                val wip = lane.wipLimit
                val wipPatch: PatchOpt<Int> =
                    if (wip == null) PatchOpt.Clear else PatchOpt.Set(wip)
                val updated = repo.updateLane(
                    laneId,
                    LanePatch(
                        name = lane.name,
                        accentColor = accentPatch,
                        wipLimit = wipPatch,
                        isCollapsed = collapsed,
                        isDone = lane.isDone,
                    ),
                )
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    _state.update { st -> st.copy(lanes = st.lanes.map { if (it.id == updated.id) updated else it }) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
            }
        }
    }

    fun deleteLane(laneId: String, mode: LaneDeleteMode, targetLaneId: String?, onSuccess: () -> Unit) {
        if (rejectReadOnly()) return
        val boardId = _state.value.activeBoard?.id ?: return
        if (_state.value.isSaving) return
        val epoch = currentEpoch()
        val laneCards = _state.value.cards
            .filter { it.card.laneId == laneId }
            .sortedBy { it.card.position }
        val activeSnapshots = laneCards.map { captureCardSnapshot(it.card.id) }
        _state.update { it.copy(isSaving = true) }
        locked { sessionScope }.launch {
            try {
                val archivedInLane = fetchAllArchivedCards(boardId)
                    .filter { it.card.laneId == laneId }
                    .sortedBy { it.card.position }
                val archivedSnapshots = archivedInLane.map { cv -> captureArchivedCardSnapshot(cv) }
                val snapshot = DeletedLaneSnapshot(
                    laneId = laneId,
                    mode = mode,
                    targetLaneId = targetLaneId,
                    activeCardIdsInOrder = laneCards.map { it.card.id },
                    archivedCardIds = archivedInLane.map { it.card.id },
                    cards = activeSnapshots + archivedSnapshots,
                )
                repo.deleteLane(laneId, mode, targetLaneId)
                val queued = ifCurrentSession(epoch) {
                    undoStack.push(
                        UndoStack.Entry(
                            label = uiMessage(UiMessageKey.UndoDeleteLane),
                            undo = {
                                repo.restoreLane(snapshot.laneId)
                                if (snapshot.mode == LaneDeleteMode.MoveCardsTo) {
                                    var prevId: String? = null
                                    for (cardId in snapshot.activeCardIdsInOrder) {
                                        repo.moveCard(cardId, snapshot.laneId, prevId, null)
                                        prevId = cardId
                                    }
                                    for (cardId in snapshot.archivedCardIds) {
                                        repo.moveCard(cardId, snapshot.laneId, prevId, null)
                                        prevId = cardId
                                    }
                                } else {
                                    for (card in snapshot.cards) {
                                        restoreCardWithChildren(card, boardId)
                                    }
                                }
                                reloadActiveBoardSilently(boardId)
                                reloadArchivedSilently(boardId)
                                refreshReminders()
                            },
                            redo = {
                                repo.deleteLane(snapshot.laneId, snapshot.mode, snapshot.targetLaneId)
                                reloadActiveBoardSilently(boardId)
                                reloadArchivedSilently(boardId)
                                refreshReminders()
                            },
                        ),
                    )
                    markLocalMutation()
                }
                if (!queued) return@launch
                reloadActiveBoardSilently(boardId)
                reloadArchivedSilently(boardId)
                ifCurrentSession(epoch) {
                    refreshReminders()
                    _state.update { it.copy(isSaving = false) }
                    showToast(uiMessage(UiMessageKey.LaneDeleted), canUndo = true)
                    onSuccess()
                }
            } catch (ce: CancellationException) {
                ifCurrentSession(epoch) { _state.update { it.copy(isSaving = false) } }
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    _state.update { it.copy(isSaving = false) }
                    showToast(err.toUiMessage(), isError = true)
                }
            }
        }
    }

    // ── Cards CRUD & Optimistic Move ─────────────────────────────────────────

    fun createCardFull(
        laneId: String,
        title: String,
        descriptionMd: String,
        dueAtUtc: String?,
        tagIds: List<String>,
        checklistTexts: List<String>,
        insertTop: Boolean = false,
        onSuccess: (CardView) -> Unit = {},
    ): Boolean {
        if (rejectReadOnly()) return false
        if (_state.value.isSaving) return false
        val clean: String
        val cleanDesc: String
        val cleanChecklist: List<String>
        try {
            clean = Validation.nonEmpty("Card title", title, Validation.MAX_CARD_TITLE_LEN)
            cleanDesc = Validation.description(descriptionMd.trim())
            cleanChecklist = checklistTexts.mapNotNull { it.trim().takeIf(String::isNotEmpty) }.map {
                Validation.nonEmpty("Checklist item", it, Validation.MAX_CHECKLIST_LEN)
            }
        } catch (err: Throwable) {
            _state.update { it.copy(formError = err.toUiMessage()) }
            return false
        }
        val snapshot = _state.value
        val boardId = snapshot.activeBoard?.id ?: return false
        if (snapshot.lanes.none { it.id == laneId }) return false
        val epoch = currentEpoch()
        val cardId = UuidV7.generate()
        val nowIso = UtcTime.nowUtcIso()
        val cleanDue = dueAtUtc?.takeIf { it.isNotBlank() }
        val cleanTagIds = tagIds.distinct()
        val checklistRanks = LexoRank.initialRanks(cleanChecklist.size)
        val optimisticItems = cleanChecklist.mapIndexed { idx, text ->
            ChecklistItem(
                id = UuidV7.generate(),
                cardId = cardId,
                text = text,
                isDone = false,
                position = checklistRanks[idx],
                createdAt = nowIso,
                updatedAt = nowIso,
            )
        }
        val laneCards = snapshot.cards.filter { it.card.laneId == laneId }.sortedBy { it.card.position }
        val position = try {
            if (insertTop) LexoRank.rankBetween(null, laneCards.firstOrNull()?.card?.position)
            else LexoRank.rankBetween(laneCards.lastOrNull()?.card?.position, null)
        } catch (_: Throwable) {
            LexoRank.rankBetween(null, null)
        }
        val optimisticView = CardView(
            card = com.vabotham.core.Card(
                id = cardId,
                boardId = boardId,
                laneId = laneId,
                title = clean,
                descriptionMd = cleanDesc,
                position = position,
                dueAt = cleanDue,
                isArchived = false,
                createdAt = nowIso,
                updatedAt = nowIso,
            ),
            tagIds = cleanTagIds,
            checklistItems = optimisticItems,
        )
        if (!markCardPending(cardId, isCreate = true)) return false
        markLocalMutation()
        _state.update { st ->
            st.copy(
                cards = (st.cards.filterNot { it.card.id == cardId } + optimisticView).sortedBy { it.card.position },
                formError = null,
            )
        }
        onSuccess(optimisticView)
        val scope = locked { sessionScope }
        scope.launch {
            var serverCard: CardView? = null
            val savedItems = ArrayList<ChecklistItem>()
            try {
                var cv = repo.createCard(laneId, clean, insertTop, cardId)
                serverCard = cv
                if (cleanDesc.isNotEmpty() || cleanDue != null || cleanTagIds.isNotEmpty()) {
                    cv = repo.updateCard(
                        cardId,
                        CardPatch(
                            descriptionMd = cleanDesc,
                            dueAt = if (cleanDue != null) PatchOpt.Set(cleanDue) else PatchOpt.Unset,
                            tagIds = if (cleanTagIds.isNotEmpty()) cleanTagIds else null,
                        ),
                    )
                    serverCard = cv
                }
                for (text in cleanChecklist) {
                    val item = repo.createChecklistItem(cardId, text)
                    savedItems += item
                    serverCard = cv.copy(checklistItems = savedItems.toList())
                }
                ifCurrentSession(epoch) {
                    val reconciled = serverCard ?: cv
                    markLocalMutation()
                    _state.update { st ->
                        val ownsPending = st.activeBoard?.id == boardId && cardId in st.pendingCardIds
                        st.copy(
                            cards = if (ownsPending) {
                                (st.cards.filterNot { it.card.id == cardId } + reconciled).sortedBy { it.card.position }
                            } else {
                                st.cards
                            },
                            pendingCardIds = st.pendingCardIds - cardId,
                            pendingCreateIds = st.pendingCreateIds - cardId,
                            formError = null,
                        )
                    }
                    showToast(uiMessage(UiMessageKey.CardCreated))
                }
            } catch (ce: CancellationException) {
                clearCardPending(epoch, cardId)
                throw ce
            } catch (err: Throwable) {
                val partial = serverCard
                val fetched = if (partial != null && isEpochCurrent(epoch)) bestEffortGetCard(cardId) else null
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    if (partial != null) {
                        val reconciled = fetched ?: partial.copy(checklistItems = savedItems.toList())
                        _state.update { st ->
                            val ownsPending = st.activeBoard?.id == boardId && cardId in st.pendingCardIds
                            st.copy(
                                cards = if (ownsPending) {
                                    (st.cards.filterNot { it.card.id == cardId } + reconciled).sortedBy { it.card.position }
                                } else {
                                    st.cards
                                },
                                pendingCardIds = st.pendingCardIds - cardId,
                                pendingCreateIds = st.pendingCreateIds - cardId,
                            )
                        }
                        showToast(uiMessage(UiMessageKey.CardCreatedPartial, UiArg.Message(err.toUiMessage())), isError = true)
                    } else {
                        _state.update { st ->
                            val ownsPending = st.activeBoard?.id == boardId && cardId in st.pendingCardIds
                            st.copy(
                                cards = if (ownsPending) st.cards.filterNot { it.card.id == cardId } else st.cards,
                                pendingCardIds = st.pendingCardIds - cardId,
                                pendingCreateIds = st.pendingCreateIds - cardId,
                            )
                        }
                        showToast(err.toUiMessage(), isError = true)
                    }
                }
            }
        }
        return true
    }

    fun updateCard(
        cardId: String,
        title: String,
        descriptionMd: String,
        dueAtUtc: String?,
        tagIds: List<String>,
        onSuccess: () -> Unit = {},
        silentToast: Boolean = false,
    ): Boolean {
        if (rejectReadOnly()) return false
        if (_state.value.isSaving) return false
        val clean: String
        val cleanDesc: String
        try {
            clean = Validation.nonEmpty("Card title", title, Validation.MAX_CARD_TITLE_LEN)
            cleanDesc = Validation.description(descriptionMd)
        } catch (err: Throwable) {
            _state.update { it.copy(formError = err.toUiMessage()) }
            return false
        }
        val snapshot = _state.value
        val boardId = snapshot.activeBoard?.id ?: return false
        val original = snapshot.cards.firstOrNull { it.card.id == cardId } ?: return false
        if (!markCardPending(cardId)) return false
        val epoch = currentEpoch()
        val nowIso = UtcTime.nowUtcIso()
        val cleanDue = dueAtUtc?.takeIf { it.isNotBlank() }
        val cleanTagIds = tagIds.distinct()
        val optimistic = original.copy(
            card = original.card.copy(
                title = clean,
                descriptionMd = cleanDesc,
                dueAt = cleanDue,
                updatedAt = nowIso,
            ),
            tagIds = cleanTagIds,
        )
        markLocalMutation()
        _state.update { st ->
            st.copy(
                cards = st.cards.map { if (it.card.id == cardId) optimistic else it },
                formError = null,
            )
        }
        onSuccess()
        val scope = locked { sessionScope }
        scope.launch {
            try {
                val updated = repo.updateCard(
                    cardId,
                    CardPatch(
                        title = clean,
                        descriptionMd = cleanDesc,
                        dueAt = if (cleanDue == null) PatchOpt.Clear else PatchOpt.Set(cleanDue),
                        tagIds = cleanTagIds,
                    ),
                )
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    _state.update { st ->
                        val ownsPending = st.activeBoard?.id == boardId && cardId in st.pendingCardIds
                        st.copy(
                            cards = if (ownsPending) {
                                st.cards.map { if (it.card.id == cardId) updated else it }.sortedBy { it.card.position }
                            } else {
                                st.cards
                            },
                            pendingCardIds = st.pendingCardIds - cardId,
                            pendingCreateIds = st.pendingCreateIds - cardId,
                            formError = null,
                        )
                    }
                    if (!silentToast) {
                        showToast(uiMessage(UiMessageKey.CardSaved))
                    }
                    scheduleAgendaRefreshIfLoaded()
                }
            } catch (ce: CancellationException) {
                clearCardPending(epoch, cardId)
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    _state.update { st ->
                        val ownsPending = st.activeBoard?.id == boardId && cardId in st.pendingCardIds
                        st.copy(
                            cards = if (ownsPending) {
                                st.cards.map { if (it.card.id == cardId) original else it }
                            } else {
                                st.cards
                            },
                            pendingCardIds = st.pendingCardIds - cardId,
                            pendingCreateIds = st.pendingCreateIds - cardId,
                        )
                    }
                    showToast(err.toUiMessage(), isError = true)
                }
            }
        }
        return true
    }

    /**
     * Auto-saves edits on an existing card without dropping rapid or dismiss-time edits while
     * another mutation on [cardId] is in flight: coalesces the latest validated snapshot per
     * card and flushes it on `sessionScope` once [cardId] leaves `pendingCardIds`.
     */
    fun saveCardAuto(
        cardId: String,
        title: String,
        descriptionMd: String,
        dueAtUtc: String?,
        tagIds: List<String>,
        silentToast: Boolean = true,
    ): Boolean {
        if (rejectReadOnly()) return false
        val clean: String
        val cleanDesc: String
        try {
            clean = Validation.nonEmpty("Card title", title, Validation.MAX_CARD_TITLE_LEN)
            cleanDesc = Validation.description(descriptionMd)
        } catch (err: Throwable) {
            _state.update { it.copy(formError = err.toUiMessage()) }
            return false
        }
        val snapshot = _state.value
        val boardId = snapshot.activeBoard?.id ?: return false
        if (snapshot.cards.none { it.card.id == cardId }) return false
        val cleanDue = dueAtUtc?.takeIf { it.isNotBlank() }
        val cleanTags = tagIds.distinct()
        var runNow = false
        locked {
            val hasActiveAutoJob = autoSaveJobs[cardId]?.isActive == true
            val st = _state.value
            if (!hasActiveAutoJob && !st.isSaving && cardId !in st.pendingCardIds) {
                autoSaveRequests.remove(cardId)
                runNow = true
            } else {
                val prev = autoSaveRequests[cardId]
                autoSaveRequests[cardId] = PendingCardAutoSave(
                    boardId = boardId,
                    title = clean,
                    descriptionMd = cleanDesc,
                    dueAtUtc = cleanDue,
                    tagIds = cleanTags,
                    silentToast = silentToast && (prev?.silentToast != false),
                )
                if (!hasActiveAutoJob) {
                    val epoch = sessionEpoch
                    val runScope = sessionScope
                    autoSaveJobs[cardId] = runScope.launch {
                        flushQueuedCardAutoSaves(epoch, cardId)
                    }
                }
            }
        }
        return if (runNow) {
            updateCard(cardId, clean, cleanDesc, cleanDue, cleanTags, silentToast = silentToast)
        } else {
            true
        }
    }

    private suspend fun flushQueuedCardAutoSaves(epoch: Long, cardId: String) {
        try {
            while (true) {
                val reqBoardId = locked {
                    if (epoch != sessionEpoch) null else autoSaveRequests[cardId]?.boardId
                } ?: break
                _state.first { st ->
                    !isEpochCurrent(epoch) ||
                        st.activeBoard?.id != reqBoardId ||
                        (!st.isSaving && cardId !in st.pendingCardIds)
                }
                val next = locked {
                    if (epoch != sessionEpoch) null else autoSaveRequests.remove(cardId)
                } ?: break
                val st = _state.value
                if (st.activeBoard?.id != next.boardId || st.cards.none { it.card.id == cardId }) {
                    break
                }
                if (st.isOffline || st.isReadOnly) {
                    rejectReadOnly()
                    break
                }
                val dispatched = updateCard(
                    cardId = cardId,
                    title = next.title,
                    descriptionMd = next.descriptionMd,
                    dueAtUtc = next.dueAtUtc,
                    tagIds = next.tagIds,
                    silentToast = next.silentToast,
                )
                if (!dispatched) {
                    val cur = _state.value
                    val race = cur.activeBoard?.id == next.boardId &&
                        !cur.isOffline && !cur.isReadOnly &&
                        cur.cards.any { it.card.id == cardId } &&
                        (cur.isSaving || cardId in cur.pendingCardIds)
                    if (race && isEpochCurrent(epoch)) {
                        locked {
                            if (epoch == sessionEpoch && cardId !in autoSaveRequests) {
                                autoSaveRequests[cardId] = next
                            }
                        }
                        continue
                    }
                    break
                }
            }
        } finally {
            locked {
                if (epoch == sessionEpoch) {
                    autoSaveJobs.remove(cardId)
                    if (cardId in autoSaveRequests && autoSaveJobs[cardId]?.isActive != true) {
                        val runEpoch = sessionEpoch
                        autoSaveJobs[cardId] = sessionScope.launch {
                            flushQueuedCardAutoSaves(runEpoch, cardId)
                        }
                    }
                }
            }
        }
    }

    /** Instant optimistic reorder / lane move with per-card rollback safety. */
    fun moveCard(cardId: String, targetLaneId: String, beforeId: String?, afterId: String?): Boolean {
        if (rejectReadOnly() || isCardPending(cardId)) return false
        val current = _state.value.cards
        val moving = current.firstOrNull { it.card.id == cardId } ?: return false
        val prevLane = moving.card.laneId
        val prevPos = moving.card.position
        val bPos = beforeId?.let { id -> current.firstOrNull { it.card.id == id }?.card?.position }
        val aPos = afterId?.let { id -> current.firstOrNull { it.card.id == id }?.card?.position }
        val optimisticPos = try {
            LexoRank.rankBetween(bPos, aPos)
        } catch (_: Throwable) {
            prevPos
        }
        val seq = locked {
            val s = ++moveSeqCounter
            cardMoveSeq[cardId] = s
            s
        }
        markLocalMutation()

        _state.update { st ->
            val updated = st.cards.map { cv ->
                if (cv.card.id == cardId) cv.copy(card = cv.card.copy(laneId = targetLaneId, position = optimisticPos))
                else cv
            }.sortedBy { it.card.position }
            st.copy(cards = updated)
        }

        val epoch = currentEpoch()
        locked { sessionScope }.launch {
            try {
                val persisted = repo.moveCard(cardId, targetLaneId, beforeId, afterId)
                ifCurrentSession(epoch) {
                    undoStack.push(
                        UndoStack.Entry(
                            label = uiMessage(UiMessageKey.UndoMoveCard, UiArg.Text(moving.card.title)),
                            undo = {
                                val laneCards = _state.value.cards
                                    .filter { it.card.laneId == prevLane && it.card.id != cardId }
                                    .sortedBy { it.card.position }
                                val bId = laneCards.lastOrNull { it.card.position < prevPos }?.card?.id
                                val aId = laneCards.firstOrNull { it.card.position > prevPos }?.card?.id
                                repo.moveCard(cardId, prevLane, bId, aId)
                                _state.value.activeBoard?.id?.let { reloadActiveBoardSilently(it) }
                            },
                            redo = {
                                repo.moveCard(cardId, targetLaneId, beforeId, afterId)
                                _state.value.activeBoard?.id?.let { reloadActiveBoardSilently(it) }
                            },
                        ),
                    )
                    markLocalMutation()
                    if (cardMoveSeq[cardId] == seq) {
                        _state.update { st ->
                            st.copy(
                                cards = st.cards.map { cv ->
                                    if (cv.card.id == cardId) cv.copy(card = persisted) else cv
                                }.sortedBy { it.card.position },
                            )
                        }
                    }
                    if (prevLane != targetLaneId) {
                        val destName = _state.value.lanes.firstOrNull { it.id == targetLaneId }?.name?.takeIf { it.isNotBlank() }
                        showToast(
                            if (destName == null) uiMessage(UiMessageKey.CardMoved)
                            else uiMessage(UiMessageKey.MovedToLane, UiArg.Text(destName)),
                            canUndo = true,
                        )
                    }
                    scheduleAgendaRefreshIfLoaded()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    // Only revert this specific card if no newer move replaced it.
                    if (cardMoveSeq[cardId] == seq) {
                        _state.update { st ->
                            st.copy(
                                cards = st.cards.map { cv ->
                                    if (cv.card.id == cardId) cv.copy(card = cv.card.copy(laneId = prevLane, position = prevPos))
                                    else cv
                                }.sortedBy { it.card.position },
                            )
                        }
                    }
                    showToast(err.toUiMessage(), isError = true)
                }
            }
        }
        return true
    }

    fun setCardArchived(cardId: String, archived: Boolean, onSuccess: () -> Unit = {}) {
        if (rejectReadOnly() || isCardPending(cardId)) return
        withInFlight("card_archive_$cardId") { epoch ->
            try {
                val updated = repo.updateCard(cardId, CardPatch(isArchived = archived))
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    if (archived) {
                        _state.update { st ->
                            st.copy(
                                cards = st.cards.filterNot { it.card.id == cardId },
                                archivedCards = listOf(updated) + st.archivedCards.filterNot { it.card.id == cardId },
                                reminders = st.reminders.filterNot { it.cardId == cardId },
                                dueReminders = st.dueReminders.filterNot { it.cardId == cardId },
                            )
                        }
                        val remainingReminders = _state.value.reminders
                        reminderRefreshGen++
                        activeUserId?.let { cache.saveReminders(it, remainingReminders) }
                        hooks.onRemindersSynced(remainingReminders)
                        showToast(uiMessage(UiMessageKey.CardArchived))
                    } else {
                        _state.update { st ->
                            st.copy(
                                archivedCards = st.archivedCards.filterNot { it.card.id == cardId },
                                cards = (st.cards.filterNot { it.card.id == cardId } + updated).sortedBy { it.card.position },
                            )
                        }
                        showToast(uiMessage(UiMessageKey.CardRestored))
                    }
                    refreshReminders()
                    onSuccess()
                    scheduleAgendaRefreshIfLoaded()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
            }
        }
    }

    fun loadArchivedCards() = loadArchivedCardsPage(reset = true)

    fun loadMoreArchivedCards() = loadArchivedCardsPage(reset = false)

    private fun loadArchivedCardsPage(reset: Boolean) {
        val boardId = _state.value.activeBoard?.id ?: return
        val st = _state.value
        if (!reset && (st.archivedLoading || !st.archivedHasMore)) return
        if (st.isReadOnly || st.isOffline) {
            val uid = locked { activeUserId } ?: return
            val cached = cache.loadArchivedPage(uid, boardId)
            if (reset) {
                _state.update {
                    it.copy(
                        archivedCards = cached?.items.orEmpty(),
                        archivedNextCursor = cached?.nextCursor,
                        archivedHasMore = cached?.hasMore ?: false,
                        archivedLoading = false,
                        archivedLoaded = cached != null,
                    )
                }
                if (cached == null) showToast(uiMessage(UiMessageKey.ArchiveNotCached), isError = true)
            } else {
                showToast(uiMessage(UiMessageKey.CachedArchivePagesOnly), isError = true)
                _state.update { it.copy(archivedLoading = false) }
            }
            return
        }
        val cursor = if (reset) null else st.archivedNextCursor
        if (!reset && cursor.isNullOrBlank()) return
        val epoch = currentEpoch()
        _state.update {
            if (reset) {
                it.copy(
                    archivedCards = emptyList(),
                    archivedNextCursor = null,
                    archivedHasMore = false,
                    archivedLoading = true,
                )
            } else {
                it.copy(archivedLoading = true)
            }
        }
        locked { sessionScope }.launch {
            try {
                val page = repo.listArchivedCardsPage(boardId, cursor, 100)
                var applied = false
                locked {
                    if (epoch == sessionEpoch && _state.value.activeBoard?.id == boardId) {
                        val current = _state.value
                        val merged = if (reset) {
                            page.items
                        } else {
                            (current.archivedCards + page.items).distinctBy { it.card.id }
                        }
                        val hasMore = page.hasMore && !page.nextCursor.isNullOrBlank()
                        _state.update { cur ->
                            cur.copy(
                                archivedCards = merged,
                                archivedNextCursor = page.nextCursor,
                                archivedHasMore = hasMore,
                                archivedLoading = false,
                                archivedLoaded = true,
                            )
                        }
                        activeUserId?.let { uid ->
                            cache.saveArchivedPage(
                                uid,
                                boardId,
                                Page(items = merged, nextCursor = page.nextCursor, hasMore = hasMore),
                            )
                        }
                        applied = true
                    }
                }
                if (!applied) return@launch
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                val canUseCache = (err is KntException && (err.code == "network" || err.code == "http_0")) ||
                    repo.isOffline.value
                if (canUseCache) {
                    val uid = locked { activeUserId }
                    val cached = if (uid != null) cache.loadArchivedPage(uid, boardId) else null
                    ifCurrentSession(epoch) {
                        if (cached != null && reset) {
                            _state.update {
                                it.copy(
                                    archivedCards = cached.items,
                                    archivedNextCursor = cached.nextCursor,
                                    archivedHasMore = cached.hasMore,
                                    archivedLoading = false,
                                    archivedLoaded = true,
                                    isOffline = true,
                                    isReadOnly = true,
                                )
                            }
                            showToast(uiMessage(UiMessageKey.CachedArchiveShown))
                        } else {
                            _state.update { it.copy(archivedLoading = false) }
                            showToast(err.toUiMessage(), isError = true)
                        }
                    }
                } else {
                    ifCurrentSession(epoch) {
                        _state.update { it.copy(archivedLoading = false) }
                        showToast(err.toUiMessage(), isError = true)
                    }
                }
            }
        }
    }

    private suspend fun reloadArchivedSilently(boardId: String) {
        val epoch = currentEpoch()
        try {
            val targetCount = maxOf(_state.value.archivedCards.size, 100)
            val collected = mutableListOf<CardView>()
            var cursor: String? = null
            var hasMore = false
            var nextCursor: String? = null
            var pages = 0
            do {
                val page = repo.listArchivedCardsPage(boardId, cursor, 100)
                collected += page.items
                nextCursor = page.nextCursor
                hasMore = page.hasMore && !nextCursor.isNullOrBlank()
                cursor = nextCursor
                pages++
            } while (hasMore && collected.size < targetCount && pages < 10)
            val collectedDistinct = collected.distinctBy { cv -> cv.card.id }
            val applied = locked {
                if (epoch == sessionEpoch && _state.value.activeBoard?.id == boardId) {
                    _state.update {
                        it.copy(
                            archivedCards = collectedDistinct,
                            archivedNextCursor = nextCursor,
                            archivedHasMore = hasMore,
                            archivedLoading = false,
                            archivedLoaded = true,
                        )
                    }
                    activeUserId?.let { uid ->
                        cache.saveArchivedPage(
                            uid,
                            boardId,
                            Page(items = collectedDistinct, nextCursor = nextCursor, hasMore = hasMore),
                        )
                    }
                    true
                } else {
                    false
                }
            }
            if (!applied) return
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
        }
    }

    private suspend fun fetchAllArchivedCards(boardId: String): List<CardView> {
        val collected = mutableListOf<CardView>()
        var cursor: String? = null
        var pages = 0
        do {
            val page = repo.listArchivedCardsPage(boardId, cursor, 200)
            collected += page.items
            val next = page.nextCursor
            val more = page.hasMore && !next.isNullOrBlank()
            cursor = next
            pages++
        } while (more && pages < 25)
        return collected.distinctBy { it.card.id }
    }

    private fun captureCardSnapshot(cardId: String): DeletedCardSnapshot {
        val cv = _state.value.cards.firstOrNull { it.card.id == cardId }
            ?: _state.value.archivedCards.firstOrNull { it.card.id == cardId }
        val checklists = cv?.checklistItems.orEmpty().sortedBy { it.position }
        val reminders = _state.value.reminders
            .filter { it.cardId == cardId && it.deletedAt == null && it.dismissedAt == null }
            .sortedBy { it.snoozedUntil ?: it.triggerAt }
        return DeletedCardSnapshot(cardId, checklists, reminders, archived = false)
    }

    private suspend fun captureArchivedCardSnapshot(cv: CardView): DeletedCardSnapshot {
        val full = repo.getCard(cv.card.id)
            ?: throw KntException("not_found", "Could not load archived card details.")
        val reminders = repo.listCardReminders(cv.card.id)
            .filter { it.deletedAt == null && it.dismissedAt == null }
            .sortedBy { it.snoozedUntil ?: it.triggerAt }
        return DeletedCardSnapshot(
            cardId = cv.card.id,
            checklists = full.checklistItems.sortedBy { it.position },
            reminders = reminders,
            archived = true,
        )
    }

    private suspend fun restoreCardWithChildren(snapshot: DeletedCardSnapshot, boardId: String) {
        try {
            repo.restoreCard(snapshot.cardId)
        } catch (err: KntException) {
            // Retrying a partially completed undo: the card may already be restored.
            if (err.code != "not_found") throw err
        }
        val cardView = if (snapshot.archived) {
            repo.getCard(snapshot.cardId)
                ?: throw KntException("not_found", "Could not load archived card details.")
        } else {
            try {
                repo.getCard(snapshot.cardId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            } ?: try {
                repo.getBoard(boardId).cards.firstOrNull { it.card.id == snapshot.cardId }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
        }
        if (snapshot.checklists.isNotEmpty()) {
            val remaining = snapshot.checklists.toMutableList()
            cardView?.checklistItems.orEmpty().forEach { existing ->
                val match = remaining.firstOrNull { it.text == existing.text && it.isDone == existing.isDone }
                if (match != null) remaining.remove(match)
            }
            for (ci in remaining) {
                val created = repo.createChecklistItem(snapshot.cardId, ci.text)
                if (ci.isDone) repo.updateChecklistItem(created.id, ChecklistPatch(isDone = true))
            }
        }
        if (snapshot.reminders.isNotEmpty()) {
            val existingReminders = repo.listCardReminders(snapshot.cardId)
            val remaining = snapshot.reminders.toMutableList()
            for (existing in existingReminders) {
                val match = remaining.firstOrNull { r ->
                    r.kind == existing.kind &&
                        (r.snoozedUntil ?: r.triggerAt) == (existing.snoozedUntil ?: existing.triggerAt) &&
                        r.repeatRule == existing.repeatRule
                }
                if (match != null) remaining.remove(match)
            }
            for (r in remaining) {
                val created = repo.createReminder(
                    cardId = snapshot.cardId,
                    kind = r.kind,
                    triggerAtUtc = r.snoozedUntil ?: r.triggerAt,
                    repeatRule = r.repeatRule,
                    tzOffsetMinutes = r.tzOffsetMinutes,
                    repeatAnchorDay = r.repeatAnchorDay,
                )
                hooks.onReminderScheduled(created)
            }
        }
    }

    fun duplicateCard(
        sourceCardId: String,
        request: DuplicateCardRequest,
        onSuccess: (CardView) -> Unit = {},
    ) {
        if (rejectReadOnly()) return
        if (_state.value.isSaving || isCardPending(sourceCardId)) return
        val epoch = currentEpoch()
        val id = request.id ?: UuidV7.generate()
        val finalReq = request.copy(id = id)
        _state.update { it.copy(isSaving = true, formError = null) }
        locked { sessionScope }.launch {
            try {
                val created = repo.duplicateCard(sourceCardId, finalReq)
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    _state.update { st ->
                        val nextCards = if (created.card.boardId == st.activeBoard?.id) {
                            (st.cards.filterNot { it.card.id == created.card.id } + created).sortedBy { it.card.position }
                        } else {
                            st.cards
                        }
                        st.copy(cards = nextCards, isSaving = false, formError = null)
                    }
                    showToast(uiMessage(UiMessageKey.CardCreated))
                    onSuccess(created)
                }
            } catch (ce: CancellationException) {
                ifCurrentSession(epoch) { _state.update { it.copy(isSaving = false) } }
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    _state.update { it.copy(isSaving = false) }
                    showToast(err.toUiMessage(), isError = true)
                }
            }
        }
    }

    fun setCardTemplate(cardId: String, isTemplate: Boolean, onSuccess: () -> Unit = {}) {
        if (rejectReadOnly()) return
        if (_state.value.isSaving || isCardPending(cardId)) return
        val epoch = currentEpoch()
        _state.update { it.copy(isSaving = true) }
        locked { sessionScope }.launch {
            try {
                val updated = repo.updateCard(cardId, CardPatch(isTemplate = isTemplate))
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    _state.update { st ->
                        st.copy(
                            cards = st.cards.map { if (it.card.id == cardId) updated else it },
                            isSaving = false,
                        )
                    }
                    showToast(uiMessage(UiMessageKey.CardSaved))
                    onSuccess()
                    if (isTemplate) refreshReminders()
                    loadAgenda(force = true)
                }
            } catch (ce: CancellationException) {
                ifCurrentSession(epoch) { _state.update { it.copy(isSaving = false) } }
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    _state.update { it.copy(isSaving = false) }
                    showToast(err.toUiMessage(), isError = true)
                }
            }
        }
    }

    fun deleteCard(cardId: String, onSuccess: () -> Unit = {}) {
        if (isCardPending(cardId)) return
        val boardId = _state.value.activeBoard?.id ?: return
        val prev = _state.value.cards.firstOrNull { it.card.id == cardId }
            ?: _state.value.archivedCards.firstOrNull { it.card.id == cardId }
        withInFlight("card_delete_$cardId") { epoch ->
            if (rejectReadOnly()) return@withInFlight
            try {
                val snapshot = if (_state.value.cards.any { it.card.id == cardId }) {
                    captureCardSnapshot(cardId)
                } else {
                    captureArchivedCardSnapshot(prev ?: return@withInFlight)
                }
                repo.deleteCard(cardId)
                ifCurrentSession(epoch) {
                    undoStack.push(
                        UndoStack.Entry(
                            label = uiMessage(UiMessageKey.UndoDeleteCard, UiArg.Text(prev?.card?.title.orEmpty())),
                            undo = {
                                restoreCardWithChildren(snapshot, boardId)
                                reloadActiveBoardSilently(boardId)
                                reloadArchivedSilently(boardId)
                                refreshReminders()
                            },
                            redo = {
                                repo.deleteCard(cardId)
                                reloadActiveBoardSilently(boardId)
                                reloadArchivedSilently(boardId)
                                refreshReminders()
                            },
                        ),
                    )
                    markLocalMutation()
                    _state.update { st ->
                        st.copy(
                            cards = st.cards.filterNot { it.card.id == cardId },
                            archivedCards = st.archivedCards.filterNot { it.card.id == cardId },
                        )
                    }
                    refreshReminders()
                    showToast(uiMessage(UiMessageKey.CardDeleted), canUndo = true)
                    onSuccess()
                    scheduleAgendaRefreshIfLoaded()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
            }
        }
    }

    // ── Checklists ───────────────────────────────────────────────────────────

    fun addChecklistItem(cardId: String, text: String) {
        if (rejectReadOnly() || isCardPending(cardId)) return
        withInFlight("cl_add_$cardId") { epoch ->
        try {
            val clean = Validation.nonEmpty("Checklist item", text, Validation.MAX_CHECKLIST_LEN)
            val item = repo.createChecklistItem(cardId, clean)
            ifCurrentSession(epoch) {
                markLocalMutation()
                _state.update { st ->
                    st.copy(
                        cards = st.cards.map { cv ->
                            if (cv.card.id == cardId && cv.checklistItems.none { it.id == item.id }) {
                                cv.copy(checklistItems = cv.checklistItems + item)
                            } else cv
                        },
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
        }
        }
    }

    fun toggleChecklistItem(cardId: String, itemId: String, isDone: Boolean) {
        if (rejectReadOnly() || isCardPending(cardId)) return
        _state.update { st ->
            st.copy(
                cards = st.cards.map { cv ->
                    if (cv.card.id == cardId) {
                        cv.copy(
                            checklistItems = cv.checklistItems.map { ci ->
                                if (ci.id == itemId) ci.copy(isDone = isDone) else ci
                            },
                        )
                    } else cv
                },
            )
        }
        val epoch = currentEpoch()
        locked { sessionScope }.launch {
            try {
                repo.updateChecklistItem(itemId, ChecklistPatch(isDone = isDone))
                ifCurrentSession(epoch) { markLocalMutation() }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                if (isEpochCurrent(epoch)) {
                    _state.value.activeBoard?.id?.let { reloadActiveBoardSilently(it) }
                    ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
                }
            }
        }
    }

    fun deleteChecklistItem(cardId: String, itemId: String) {
        if (rejectReadOnly() || isCardPending(cardId)) return
        withInFlight("cl_del_$itemId") { epoch ->
        try {
            repo.deleteChecklistItem(itemId)
            ifCurrentSession(epoch) {
                markLocalMutation()
                _state.update { st ->
                    st.copy(
                        cards = st.cards.map { cv ->
                            if (cv.card.id == cardId) {
                                cv.copy(checklistItems = cv.checklistItems.filterNot { it.id == itemId })
                            } else cv
                        },
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
        }
        }
    }

    fun updateChecklistItem(cardId: String, itemId: String, text: String) {
        if (rejectReadOnly() || isCardPending(cardId)) return
        withInFlight("cl_upd_$itemId") { epoch ->
        try {
            val clean = Validation.nonEmpty("Checklist item", text, Validation.MAX_CHECKLIST_LEN)
            val updated = repo.updateChecklistItem(itemId, ChecklistPatch(text = clean))
            ifCurrentSession(epoch) {
                markLocalMutation()
                _state.update { st ->
                    st.copy(
                        cards = st.cards.map { cv ->
                            if (cv.card.id == cardId) {
                                cv.copy(
                                    checklistItems = cv.checklistItems.map { ci ->
                                        if (ci.id == itemId) updated else ci
                                    }.sortedBy { it.position },
                                )
                            } else cv
                        },
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
        }
        }
    }

    fun moveChecklistItem(cardId: String, itemId: String, moveUp: Boolean) {
        if (rejectReadOnly() || isCardPending(cardId)) return
        val card = _state.value.cards.firstOrNull { it.card.id == cardId } ?: return
        val items = card.checklistItems.sortedBy { it.position }
        val idx = items.indexOfFirst { it.id == itemId }
        if (idx < 0) return
        val target = if (moveUp) idx - 1 else idx + 1
        if (target !in items.indices) return
        val beforeId: String?
        val afterId: String?
        if (moveUp) {
            beforeId = if (idx >= 2) items[idx - 2].id else null
            afterId = items[idx - 1].id
        } else {
            beforeId = items[idx + 1].id
            afterId = if (idx + 2 < items.size) items[idx + 2].id else null
        }
        val bPos = beforeId?.let { id -> items.firstOrNull { it.id == id }?.position }
        val aPos = afterId?.let { id -> items.firstOrNull { it.id == id }?.position }
        val optimisticPos = try {
            LexoRank.rankBetween(bPos, aPos)
        } catch (_: Throwable) {
            items[idx].position
        }
        _state.update { st ->
            st.copy(
                cards = st.cards.map { cv ->
                    if (cv.card.id == cardId) {
                        cv.copy(
                            checklistItems = cv.checklistItems
                                .map { ci -> if (ci.id == itemId) ci.copy(position = optimisticPos) else ci }
                                .sortedBy { it.position },
                        )
                    } else cv
                },
            )
        }
        val epoch = currentEpoch()
        locked { sessionScope }.launch {
            try {
                val updated = repo.reorderChecklistItem(itemId, beforeId, afterId)
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    _state.update { st ->
                        st.copy(
                            cards = st.cards.map { cv ->
                                if (cv.card.id == cardId) {
                                    cv.copy(
                                        checklistItems = cv.checklistItems.map { ci ->
                                            if (ci.id == itemId) updated else ci
                                        }.sortedBy { it.position },
                                    )
                                } else cv
                            },
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                if (isEpochCurrent(epoch)) {
                    _state.value.activeBoard?.id?.let { reloadActiveBoardSilently(it) }
                    ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
                }
            }
        }
    }

    // ── Tags ─────────────────────────────────────────────────────────────────

    fun createTag(name: String, color: String, onCreated: (Tag) -> Unit = {}) {
        if (rejectReadOnly()) return
        val boardId = _state.value.activeBoard?.id ?: return
        withInFlight("tag_create") { epoch ->
            try {
                val clean = Validation.nonEmpty("Tag name", name, Validation.MAX_NAME_LEN)
                val tag = repo.createTag(boardId, clean, color)
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    _state.update { st ->
                        val next = (st.tags.filterNot { it.id == tag.id } + tag).sortedBy { it.name.lowercase() }
                        st.copy(tags = next, tagError = null)
                    }
                    onCreated(tag)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    val msg = err.toUiMessage()
                    _state.update { it.copy(tagError = msg) }
                    showToast(msg, isError = true)
                }
            }
        }
    }

    fun deleteTag(tagId: String) = withInFlight("tag_del_$tagId") { epoch ->
            if (rejectReadOnly()) return@withInFlight
        try {
            repo.deleteTag(tagId)
            ifCurrentSession(epoch) {
                markLocalMutation()
                _state.update { st ->
                    st.copy(
                        tags = st.tags.filterNot { it.id == tagId },
                        filterTagIds = st.filterTagIds - tagId,
                        cards = st.cards.map { cv -> cv.copy(tagIds = cv.tagIds.filterNot { it == tagId }) },
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
        }
    }

    // ── Reminders (Google Keep–style One-time + Repeating) ───────────────────

    fun loadCardReminders(cardId: String) {
        locked {
            val gen = ++cardRemGen
            val epoch = sessionEpoch
            cardRemindersJob?.cancel()
            _state.update { it.copy(cardReminders = emptyList()) }
            cardRemindersJob = sessionScope.launch {
                try {
                    val list = repo.listCardReminders(cardId)
                    if (locked { gen == cardRemGen && epoch == sessionEpoch }) {
                        _state.update { it.copy(cardReminders = list) }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    if (locked { gen == cardRemGen && epoch == sessionEpoch }) {
                        _state.update { it.copy(cardReminders = emptyList()) }
                    }
                }
            }
        }
    }

    fun clearCardReminders() = locked {
        cardRemGen++
        cardRemindersJob?.cancel()
        _state.update { it.copy(cardReminders = emptyList()) }
    }

    fun createReminder(
        cardId: String,
        kind: ReminderKind,
        triggerAtUtc: String,
        repeatRule: ReminderRepeat,
        repeatAnchorDay: Int? = null,
        onSuccess: () -> Unit = {},
    ) {
        if (rejectReadOnly() || isCardPending(cardId)) return
        if (_state.value.isSavingReminder) return
        val epoch = currentEpoch()
        _state.update { it.copy(isSavingReminder = true, reminderError = null) }
        locked { sessionScope }.launch {
            try {
                val tzOff = UtcTime.currentTzOffsetMinutes()
                val created = repo.createReminder(cardId, kind, triggerAtUtc, repeatRule, tzOff, repeatAnchorDay)
                ifCurrentSession(epoch) {
                    markLocalMutation()
                    hooks.onReminderScheduled(created)
                    _state.update { st ->
                        val nextRems = (st.reminders.filterNot { it.id == created.id } + created)
                            .sortedBy { it.snoozedUntil ?: it.triggerAt }
                        val nextCardRems = (st.cardReminders.filterNot { it.id == created.id } + created)
                            .sortedBy { it.snoozedUntil ?: it.triggerAt }
                        st.copy(
                            isSavingReminder = false,
                            reminders = nextRems,
                            dueReminders = nextRems.filter { UtcTime.isReminderDue(it) },
                            cardReminders = nextCardRems,
                        )
                    }
                    showToast(
                        if (repeatRule == ReminderRepeat.None) uiMessage(UiMessageKey.ReminderSet)
                        else uiMessage(UiMessageKey.ReminderRepeatingSet, UiArg.RepeatRule(repeatRule)),
                    )
                    onSuccess()
                    loadAgenda(force = true)
                }
            } catch (ce: CancellationException) {
                ifCurrentSession(epoch) { _state.update { it.copy(isSavingReminder = false) } }
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) {
                    val msg = err.toUiMessage()
                    _state.update { it.copy(isSavingReminder = false, reminderError = msg) }
                    showToast(msg, isError = true)
                }
            }
        }
    }

    fun snoozeReminder10m(reminderId: String) = withInFlight("rem_snooze_$reminderId") { epoch ->
            if (rejectReadOnly()) return@withInFlight
        try {
            val until = UtcTime.formatUtcIso(UtcTime.nowEpochSeconds() + 600L)
            val updated = repo.snoozeReminder(reminderId, until)
            ifCurrentSession(epoch) {
                markLocalMutation()
                hooks.onReminderScheduled(updated)
                _state.update { st ->
                    val nextRems = st.reminders.map { if (it.id == updated.id) updated else it }
                        .sortedBy { it.snoozedUntil ?: it.triggerAt }
                    st.copy(
                        reminders = nextRems,
                        dueReminders = nextRems.filter { UtcTime.isReminderDue(it) },
                        cardReminders = st.cardReminders.map { if (it.id == updated.id) updated else it },
                    )
                }
                refreshReminders()
                showToast(uiMessage(UiMessageKey.ReminderSnoozed))
                loadAgenda(force = true)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
        }
    }

    fun dismissReminder(reminderId: String) = withInFlight("rem_dismiss_$reminderId") { epoch ->
            if (rejectReadOnly()) return@withInFlight
        try {
            val updated = repo.dismissReminder(reminderId)
            ifCurrentSession(epoch) {
                markLocalMutation()
                if (updated.dismissedAt == null) {
                    hooks.onReminderScheduled(updated)
                    showToast(uiMessage(UiMessageKey.NextReminderAt, UiArg.Timestamp(updated.triggerAt)))
                } else {
                    hooks.onReminderCancelled(reminderId)
                    showToast(uiMessage(UiMessageKey.ReminderDismissed))
                }
                _state.update { st ->
                    val nextRems = if (updated.dismissedAt != null) {
                        st.reminders.filterNot { it.id == updated.id }
                    } else {
                        st.reminders.map { if (it.id == updated.id) updated else it }
                            .sortedBy { it.snoozedUntil ?: it.triggerAt }
                    }
                    st.copy(
                        reminders = nextRems,
                        dueReminders = nextRems.filter { UtcTime.isReminderDue(it) },
                        cardReminders = if (updated.dismissedAt != null) {
                            st.cardReminders.filterNot { it.id == updated.id }
                        } else {
                            st.cardReminders.map { if (it.id == updated.id) updated else it }
                        },
                    )
                }
                refreshReminders()
                loadAgenda(force = true)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
        }
    }

    fun deleteReminder(reminderId: String) = withInFlight("rem_del_$reminderId") { epoch ->
            if (rejectReadOnly()) return@withInFlight
        try {
            repo.deleteReminder(reminderId)
            ifCurrentSession(epoch) {
                markLocalMutation()
                hooks.onReminderCancelled(reminderId)
                _state.update { st ->
                    val nextRems = st.reminders.filterNot { it.id == reminderId }
                    st.copy(
                        reminders = nextRems,
                        dueReminders = nextRems.filter { UtcTime.isReminderDue(it) },
                        cardReminders = st.cardReminders.filterNot { it.id == reminderId },
                    )
                }
                showToast(uiMessage(UiMessageKey.ReminderDeleted))
                loadAgenda(force = true)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
        }
    }

    // ── Focus Timer (offline-capable; sessions recorded >= 60s) ─────────────

    fun startFocus(cardId: String, cardTitle: String, durationSeconds: Int) {
        if (isCardPending(cardId)) return
        try {
            val (title, remaining, started) = locked {
                focusMachine.start(cardId, cardTitle, durationSeconds)
                focusPlannedSeconds = durationSeconds
                focusBoardId = _state.value.activeBoard?.id.orEmpty()
                focusStartedAtUtc = UtcTime.nowUtcIso()
                focusRecorded = false
                focusDeadlineElapsedMs = platformNowMillis() + focusMachine.remainingSeconds * 1_000L
                pushFocusSnapshot()
                persistActiveFocusTimerLocked(force = true)
                val t = focusMachine.cardTitle
                val r = focusMachine.remainingSeconds
                val s = hooks.onFocusStarted(t, r)
                Triple(t, r, s)
            }
            startFocusTicker()
            showToast(
                if (started) uiMessage(UiMessageKey.FocusStarted, UiArg.Number(durationSeconds / 60))
                else uiMessage(UiMessageKey.FocusStartedInApp),
            )
        } catch (err: Throwable) {
            showToast(err.toUiMessage(), isError = true)
        }
    }

    fun pauseFocus() = locked {
        focusMachine.pause()
        focusDeadlineElapsedMs = 0L
        focusTickJob?.cancel()
        hooks.onFocusStopped()
        persistActiveFocusTimerLocked(force = true)
        pushFocusSnapshot()
    }

    fun resumeFocus() = locked {
        focusMachine.resume()
        if (focusMachine.state == FocusState.Running) {
            focusDeadlineElapsedMs = platformNowMillis() + focusMachine.remainingSeconds * 1_000L
            val started = hooks.onFocusStarted(focusMachine.cardTitle, focusMachine.remainingSeconds)
            if (!started) showToast(uiMessage(UiMessageKey.FocusResumedInApp))
            persistActiveFocusTimerLocked(force = true)
            startFocusTicker()
        }
        pushFocusSnapshot()
    }

    /** Extends an active or paused session without exceeding backend MAX_FOCUS_SECONDS (4h). */
    fun extendFocus(extraSeconds: Int = 300) = locked {
        if (focusMachine.state != FocusState.Running && focusMachine.state != FocusState.Paused) return@locked
        val maxAdd = (Validation.MAX_FOCUS_SECONDS - focusPlannedSeconds).coerceAtLeast(0)
        val allowed = minOf(extraSeconds, maxAdd)
        val added = focusMachine.extend(allowed)
        if (added <= 0) return@locked
        focusPlannedSeconds += added
        if (focusMachine.state == FocusState.Running) {
            focusDeadlineElapsedMs = platformNowMillis() + focusMachine.remainingSeconds * 1_000L
            hooks.onFocusStarted(focusMachine.cardTitle, focusMachine.remainingSeconds)
        }
        persistActiveFocusTimerLocked(force = true)
        pushFocusSnapshot()
    }

    /** Discard/reset the current timer without saving a focus session. */
    fun resetFocus() = locked {
        resetFocusLocked()
    }

    private fun resetFocusLocked() {
        focusTickJob?.cancel()
        focusDeadlineElapsedMs = 0L
        hooks.onFocusStopped()
        focusMachine.reset()
        focusPlannedSeconds = 0
        focusBoardId = ""
        focusStartedAtUtc = ""
        focusRecorded = false
        lastFocusCachePersistSec = 0L
        activeUserId?.let { cache.saveActiveFocusTimer(it, null) }
        pushFocusSnapshot()
    }

    /** Finish & Save: records a stopped (or already completed) session when active focus >= 60s. */
    fun finishFocus() {
        var session: FocusSession? = null
        locked {
            if (focusMachine.state == FocusState.Idle) return@locked
            val focused = (focusPlannedSeconds - focusMachine.remainingSeconds).coerceAtLeast(0)
            if (focusMachine.state == FocusState.Completed || focusRecorded) {
                resetFocusLocked()
                return@locked
            }
            if (focused < FocusValidation.MIN_FOCUSED_SECONDS) {
                resetFocusLocked()
                showToast(uiMessage(UiMessageKey.FocusShortDiscarded))
                return@locked
            }
            val nowIso = UtcTime.nowUtcIso()
            val started = focusStartedAtUtc.ifBlank {
                UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() - focused)
            }
            session = FocusSession(
                id = UuidV7.generate(),
                boardId = focusBoardId.ifBlank { _state.value.activeBoard?.id.orEmpty() },
                cardId = focusMachine.cardId,
                cardTitle = focusMachine.cardTitle,
                startedAt = started,
                endedAt = nowIso,
                plannedSeconds = focusPlannedSeconds,
                focusedSeconds = focused,
                status = "stopped",
                createdAt = nowIso,
            )
            focusRecorded = true
            resetFocusLocked()
        }
        session?.let { recordFocusSession(it) }
    }

    /** Called when Android FocusTimerService reports a completed/notified session. */
    fun completeFocusFromService() {
        var session: FocusSession? = null
        locked {
            if (focusMachine.state == FocusState.Idle) return@locked
            val planned = focusPlannedSeconds
            val focused = maxOf(planned, (planned - focusMachine.remainingSeconds).coerceAtLeast(0))
            val alreadyRecorded = focusRecorded
            val nowIso = UtcTime.nowUtcIso()
            val started = focusStartedAtUtc.ifBlank {
                UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() - focused)
            }
            if (!alreadyRecorded && focused >= FocusValidation.MIN_FOCUSED_SECONDS) {
                session = FocusSession(
                    id = UuidV7.generate(),
                    boardId = focusBoardId.ifBlank { _state.value.activeBoard?.id.orEmpty() },
                    cardId = focusMachine.cardId,
                    cardTitle = focusMachine.cardTitle,
                    startedAt = started,
                    endedAt = nowIso,
                    plannedSeconds = planned,
                    focusedSeconds = focused,
                    status = "completed",
                    createdAt = nowIso,
                )
                focusRecorded = true
            }
            focusMachine.complete()
            resetFocusLocked()
        }
        session?.let { recordFocusSession(it) }
    }

    fun discardRecoveredFocus() = locked {
        activeUserId?.let { cache.saveActiveFocusTimer(it, null) }
        _state.update { it.copy(recoveredFocus = null) }
    }

    fun resumeRecoveredFocus() {
        var resumed = false
        locked {
            val rec = _state.value.recoveredFocus ?: return@locked
            if (rec.cardId.isBlank() || rec.plannedSeconds <= 0) {
                activeUserId?.let { cache.saveActiveFocusTimer(it, null) }
                _state.update { it.copy(recoveredFocus = null) }
                return@locked
            }
            focusMachine.restore(
                cardId = rec.cardId,
                cardTitle = rec.cardTitle,
                remainingSeconds = rec.remainingSeconds,
                state = if (rec.remainingSeconds > 0) FocusState.Running else FocusState.Completed,
            )
            focusPlannedSeconds = rec.plannedSeconds
            focusBoardId = rec.boardId.ifBlank { _state.value.activeBoard?.id.orEmpty() }
            focusStartedAtUtc = rec.startedAtUtc.ifBlank { UtcTime.nowUtcIso() }
            focusRecorded = false
            _state.update { it.copy(recoveredFocus = null) }
            val rem = focusMachine.remainingSeconds
            focusDeadlineElapsedMs = platformNowMillis() + rem * 1_000L
            if (focusMachine.state == FocusState.Running) {
                hooks.onFocusStarted(focusMachine.cardTitle, rem)
                persistActiveFocusTimerLocked(force = true)
                startFocusTicker()
            } else if (focusMachine.state == FocusState.Completed) {
                // Remaining reached zero while app was gone: record if >= 60s.
                val focused = rec.plannedSeconds
                focusRecorded = true
                val nowIso = UtcTime.nowUtcIso()
                val session = FocusSession(
                    id = UuidV7.generate(),
                    boardId = focusBoardId,
                    cardId = rec.cardId,
                    cardTitle = rec.cardTitle,
                    startedAt = focusStartedAtUtc,
                    endedAt = nowIso,
                    plannedSeconds = rec.plannedSeconds,
                    focusedSeconds = focused,
                    status = "completed",
                    createdAt = nowIso,
                )
                activeUserId?.let { cache.saveActiveFocusTimer(it, null) }
                pushFocusSnapshot()
                // recordFocusSession is called after lock release below
                pendingRecoveredCompletion = session
            }
            pushFocusSnapshot()
            resumed = true
        }
        pendingRecoveredCompletion?.let {
            pendingRecoveredCompletion = null
            recordFocusSession(it)
        }
        if (resumed) showToast(uiMessage(UiMessageKey.FocusTimerResumed))
    }

    private var pendingRecoveredCompletion: FocusSession? = null

    fun saveRecoveredFocus() {
        var session: FocusSession? = null
        locked {
            val rec = _state.value.recoveredFocus ?: return@locked
            val focused = rec.focusedSeconds.coerceAtLeast((rec.plannedSeconds - rec.remainingSeconds).coerceAtLeast(0))
            if (focused < FocusValidation.MIN_FOCUSED_SECONDS) {
                showToast(uiMessage(UiMessageKey.FocusShortCannotSave), isError = true)
                return@locked
            }
            val nowIso = UtcTime.nowUtcIso()
            val started = rec.startedAtUtc.ifBlank {
                UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() - focused)
            }
            session = FocusSession(
                id = UuidV7.generate(),
                boardId = rec.boardId.ifBlank { _state.value.activeBoard?.id.orEmpty() },
                cardId = rec.cardId,
                cardTitle = rec.cardTitle,
                startedAt = started,
                endedAt = nowIso,
                plannedSeconds = rec.plannedSeconds,
                focusedSeconds = focused,
                status = "stopped",
                createdAt = nowIso,
            )
            _state.update { it.copy(recoveredFocus = null) }
            activeUserId?.let { cache.saveActiveFocusTimer(it, null) }
        }
        session?.let { recordFocusSession(it) }
    }

    private fun startFocusTicker() = locked {
        focusTickJob?.cancel()
        focusTickJob = sessionScope.launch {
            while (isActive) {
                var completedTitle: String? = null
                var completedSession: FocusSession? = null
                val running = locked {
                    if (focusMachine.state != FocusState.Running) {
                        false
                    } else {
                        val remMs = focusDeadlineElapsedMs - platformNowMillis()
                        val remSecs = ((remMs + 999L) / 1_000L).toInt().coerceAtLeast(0)
                        if (remSecs <= 0) {
                            while (focusMachine.state == FocusState.Running) {
                                focusMachine.tickOneSecond()
                            }
                            val focused = (focusPlannedSeconds - focusMachine.remainingSeconds).coerceAtLeast(0)
                            pushFocusSnapshot()
                            if (!focusRecorded && focused >= FocusValidation.MIN_FOCUSED_SECONDS) {
                                val nowIso = UtcTime.nowUtcIso()
                                val started = focusStartedAtUtc.ifBlank {
                                    UtcTime.formatUtcIsoEpoch(UtcTime.nowEpochSeconds() - focused)
                                }
                                completedSession = FocusSession(
                                    id = UuidV7.generate(),
                                    boardId = focusBoardId.ifBlank { _state.value.activeBoard?.id.orEmpty() },
                                    cardId = focusMachine.cardId,
                                    cardTitle = focusMachine.cardTitle,
                                    startedAt = started,
                                    endedAt = nowIso,
                                    plannedSeconds = focusPlannedSeconds,
                                    focusedSeconds = focused,
                                    status = "completed",
                                    createdAt = nowIso,
                                )
                                focusRecorded = true
                            }
                            completedTitle = focusMachine.cardTitle
                            activeUserId?.let { cache.saveActiveFocusTimer(it, null) }
                            false
                        } else {
                            while (focusMachine.remainingSeconds > remSecs && focusMachine.state == FocusState.Running) {
                                focusMachine.tickOneSecond()
                            }
                            pushFocusSnapshot()
                            persistActiveFocusTimerLocked(force = false)
                            true
                        }
                    }
                }
                if (completedTitle != null) {
                    showToast(uiMessage(UiMessageKey.FocusSessionComplete, UiArg.Text(completedTitle)))
                    hooks.onFocusComplete(completedTitle)
                    completedSession?.let { recordFocusSession(it) }
                    break
                }
                if (!running) break
                delay(1_000L)
            }
        }
    }

    private fun pushFocusSnapshot() = locked {
        val focused = (focusPlannedSeconds - focusMachine.remainingSeconds).coerceAtLeast(0)
        _state.update {
            it.copy(
                focus = FocusUiSnapshot(
                    state = focusMachine.state,
                    cardId = focusMachine.cardId,
                    cardTitle = focusMachine.cardTitle,
                    remainingSeconds = focusMachine.remainingSeconds,
                    boardId = focusBoardId,
                    plannedSeconds = focusPlannedSeconds,
                    focusedSeconds = focused,
                    startedAtUtc = focusStartedAtUtc,
                ),
            )
        }
    }

    // ── Focus insights & history ─────────────────────────────────────────────

    fun setFocusBoardFilter(boardId: String?) {
        val normalized = boardId?.takeIf { it.isNotBlank() }
        locked {
            if (_state.value.focusBoardFilterId == normalized) return@locked
            focusStatsReqGen++
            focusCardsReqGen++
            focusSessionsReqGen++
            focusCardsDirtyFlag = false
            _state.update {
                it.copy(
                    focusBoardFilterId = normalized,
                    focusCards = emptyList(),
                    focusCardsCursor = null,
                    focusCardsHasMore = false,
                    focusCardsLoading = false,
                    focusCardsLoadingMore = false,
                    focusCardsLoaded = false,
                    focusCardsDirty = false,
                    focusCardsError = null,
                    focusSessions = emptyList(),
                    focusSessionsCursor = null,
                    focusSessionsHasMore = false,
                    focusSessionsLoading = false,
                    focusSessionsLoaded = false,
                    focusStats = it.focusStats,
                )
            }
        }
        loadFocusCards(normalized)
        loadFocusStats(_state.value.focusRangeDays)
        loadFocusSessions(loadMore = false)
    }

    fun loadFocusCards(
        boardFilterId: String? = _state.value.focusBoardFilterId,
        loadMore: Boolean = false,
    ) {
        val normalized = boardFilterId?.takeIf { it.isNotBlank() }
        val cacheKey = normalized ?: FOCUS_ALL_CACHE_KEY
        val uid = activeUserId ?: return
        val st = _state.value
        if (loadMore) {
            if (!st.focusCardsHasMore || st.focusCardsLoading || st.focusCardsLoadingMore || st.focusCardsCursor.isNullOrBlank()) {
                return
            }
        }
        val cursor = if (loadMore) st.focusCardsCursor else null
        val epoch = currentEpoch()
        val reqGen = locked {
            if (!loadMore) focusCardsDirtyFlag = false
            ++focusCardsReqGen
        }
        _state.update {
            if (loadMore) {
                it.copy(focusCardsLoadingMore = true)
            } else {
                it.copy(focusCardsLoading = true, focusCardsDirty = false, focusCardsError = null)
            }
        }
        if (st.isReadOnly || st.isOffline) {
            if (!loadMore) {
                val cached = cache.loadFocusCards(uid, cacheKey).orEmpty()
                locked {
                    if (reqGen == focusCardsReqGen && _state.value.focusBoardFilterId == normalized) {
                        _state.update {
                            it.copy(
                                focusCards = cached,
                                focusCardsCursor = null,
                                focusCardsHasMore = false,
                                focusCardsLoading = false,
                                focusCardsLoadingMore = false,
                                focusCardsLoaded = true,
                                focusCardsDirty = focusCardsDirtyFlag,
                                focusCardsError = null,
                            )
                        }
                    }
                }
            } else {
                locked {
                    if (reqGen == focusCardsReqGen && _state.value.focusBoardFilterId == normalized) {
                        _state.update { it.copy(focusCardsLoadingMore = false) }
                    }
                }
            }
            return
        }
        locked { sessionScope }.launch {
            try {
                val page = repo.listFocusCards(normalized, cursor = cursor, limit = 200)
                locked {
                    if (epoch == sessionEpoch && reqGen == focusCardsReqGen && _state.value.focusBoardFilterId == normalized) {
                        val merged = if (loadMore) {
                            (_state.value.focusCards + page.items).distinctBy { it.id }
                        } else {
                            page.items
                        }
                        val hasMore = page.hasMore && !page.nextCursor.isNullOrBlank()
                        cache.saveFocusCards(uid, cacheKey, merged)
                        _state.update {
                            it.copy(
                                focusCards = merged,
                                focusCardsCursor = page.nextCursor,
                                focusCardsHasMore = hasMore,
                                focusCardsLoading = false,
                                focusCardsLoadingMore = false,
                                focusCardsLoaded = true,
                                focusCardsDirty = focusCardsDirtyFlag,
                                focusCardsError = null,
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                val canUseCache = (err is KntException && (err.code == "network" || err.code == "http_0")) ||
                    repo.isOffline.value
                locked {
                    if (epoch == sessionEpoch && reqGen == focusCardsReqGen && _state.value.focusBoardFilterId == normalized) {
                        if (!loadMore && canUseCache) {
                            val cached = cache.loadFocusCards(uid, cacheKey).orEmpty()
                            _state.update {
                                it.copy(
                                    focusCards = cached,
                                    focusCardsCursor = null,
                                    focusCardsHasMore = false,
                                    focusCardsLoading = false,
                                    focusCardsLoadingMore = false,
                                    focusCardsLoaded = true,
                                    focusCardsDirty = focusCardsDirtyFlag,
                                    focusCardsError = null,
                                )
                            }
                        } else if (loadMore) {
                            _state.update { it.copy(focusCardsLoadingMore = false) }
                            showToast(err.toUiMessage(), isError = true)
                        } else {
                            _state.update {
                                it.copy(
                                    focusCardsLoading = false,
                                    focusCardsLoadingMore = false,
                                    focusCardsLoaded = it.focusCardsLoaded,
                                    focusCardsDirty = focusCardsDirtyFlag,
                                    focusCardsError = err.toUiMessage(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun setFocusRangeDays(days: Int) {
        val safe = if (days == 7 || days == 14 || days == 30 || days == 60) days else 7
        _state.update { it.copy(focusRangeDays = safe) }
        loadFocusStats(safe)
    }

    fun setFocusHeatmapYear(year: Int?) {
        val safe = year?.takeIf { it in 1970..3000 }
        if (_state.value.focusHeatmapYear == safe) return
        _state.update { it.copy(focusHeatmapYear = safe) }
        loadFocusStats(_state.value.focusRangeDays, safe)
    }

    fun loadFocusStats(
        rangeDays: Int = _state.value.focusRangeDays,
        heatmapYear: Int? = _state.value.focusHeatmapYear,
    ) {
        val safe = if (rangeDays == 7 || rangeDays == 14 || rangeDays == 30 || rangeDays == 60) rangeDays else 7
        val safeHeatmapYear = heatmapYear?.takeIf { it in 1970..3000 }
        val boardFilter = _state.value.focusBoardFilterId?.takeIf { it.isNotBlank() }
        val cacheKey = boardFilter ?: FOCUS_ALL_CACHE_KEY
        val epoch = currentEpoch()
        val uid = activeUserId ?: return
        val reqGen = locked { ++focusStatsReqGen }
        _state.update { it.copy(focusRangeDays = safe, focusHeatmapYear = safeHeatmapYear, focusStatsLoading = true) }
        val tz = UtcTime.currentTzOffsetMinutes()
        val today = UtcTime.nowLocalDateParts()
        val start = UtcTime.addDaysToLocalDate(today, -(safe - 1))
        val end = UtcTime.addDaysToLocalDate(today, 1)
        // Fixed-offset midnight bounds match the server's single tz_offset_minutes bucketing.
        val offsetSecs = tz * 60L
        val fromUtc = UtcTime.formatUtcIsoEpoch(UtcTime.localDateToUtcMidnightMillis(start) / 1000L - offsetSecs)
        val toUtc = UtcTime.formatUtcIsoEpoch(UtcTime.localDateToUtcMidnightMillis(end) / 1000L - offsetSecs)
        fun statsFallback(cached: FocusStats?, previous: FocusStats?): FocusStats? {
            if (cached != null) return cached
            if (previous == null) return null
            if (previous.heatmapYear == safeHeatmapYear && previous.heatmapDays.isNotEmpty()) {
                return previous.heatmapOnly()
            }
            if (previous.heatmapYear != safeHeatmapYear && previous.from == fromUtc && previous.to == toUtc) {
                return previous.copy(
                    heatmapYear = safeHeatmapYear,
                    heatmapDays = emptyList(),
                    activeDays = 0,
                    currentStreakDays = 0,
                    maxStreakDays = 0,
                    totalSessions = 0,
                )
            }
            return null
        }
        if (_state.value.isReadOnly || _state.value.isOffline) {
            val cached = cache.loadFocusStats(uid, cacheKey, safe, safeHeatmapYear)
            locked {
                if (reqGen == focusStatsReqGen) {
                    _state.update {
                        if (it.focusBoardFilterId == boardFilter &&
                            it.focusRangeDays == safe &&
                            it.focusHeatmapYear == safeHeatmapYear
                        ) {
                            it.copy(
                                focusStats = statsFallback(cached, it.focusStats),
                                focusStatsLoading = false,
                            )
                        } else it
                    }
                }
            }
            return
        }
        locked { sessionScope }.launch {
            try {
                val stats = repo.getFocusStats(boardFilter, fromUtc, toUtc, tz, safeHeatmapYear)
                val existingHeat = locked { unfilteredHeatmapStats }
                val fetchedHeat = if (boardFilter != null && existingHeat == null) {
                    try {
                        repo.getFocusStats(null, fromUtc, toUtc, tz, safeHeatmapYear).heatmapOnly()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                } else {
                    null
                }
                val mergedStats = locked {
                    if (boardFilter == null) {
                        unfilteredHeatmapStats = stats.heatmapOnly()
                        stats
                    } else {
                        val heat = fetchedHeat?.also { unfilteredHeatmapStats = it } ?: unfilteredHeatmapStats
                        if (heat != null) {
                            stats.copy(
                                heatmapYear = heat.heatmapYear,
                                heatmapDays = heat.heatmapDays,
                                activeDays = heat.activeDays,
                                currentStreakDays = heat.currentStreakDays,
                                maxStreakDays = heat.maxStreakDays,
                                totalSessions = heat.totalSessions,
                                availableYears = heat.availableYears,
                            )
                        } else {
                            stats
                        }
                    }
                }
                val applied = locked {
                    if (epoch == sessionEpoch &&
                        reqGen == focusStatsReqGen &&
                        _state.value.focusBoardFilterId == boardFilter &&
                        _state.value.focusRangeDays == safe &&
                        _state.value.focusHeatmapYear == safeHeatmapYear
                    ) {
                        cache.saveFocusStats(uid, cacheKey, safe, mergedStats, safeHeatmapYear)
                        _state.update { it.copy(focusStats = mergedStats, focusStatsLoading = false) }
                        true
                    } else {
                        false
                    }
                }
                if (!applied) return@launch
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                val canUseCache = (err is KntException && (err.code == "network" || err.code == "http_0")) ||
                    repo.isOffline.value
                locked {
                    if (epoch == sessionEpoch &&
                        reqGen == focusStatsReqGen &&
                        _state.value.focusBoardFilterId == boardFilter &&
                        _state.value.focusRangeDays == safe &&
                        _state.value.focusHeatmapYear == safeHeatmapYear
                    ) {
                        if (canUseCache) {
                            val cached = cache.loadFocusStats(uid, cacheKey, safe, safeHeatmapYear)
                            _state.update {
                                it.copy(
                                    focusStats = statsFallback(cached, it.focusStats),
                                    focusStatsLoading = false,
                                )
                            }
                        } else {
                            _state.update { it.copy(focusStatsLoading = false) }
                        }
                    }
                }
            }
        }
    }

    fun loadFocusSessions(loadMore: Boolean = false) {
        val boardFilter = _state.value.focusBoardFilterId?.takeIf { it.isNotBlank() }
        val cacheKey = boardFilter ?: FOCUS_ALL_CACHE_KEY
        val uid = activeUserId ?: return
        val st = _state.value
        if (loadMore && st.focusSessionsLoading) return
        if (loadMore && (st.focusSessionsCursor.isNullOrBlank() || !st.focusSessionsHasMore)) return
        if (st.isReadOnly || st.isOffline) {
            val reqGen = locked { ++focusSessionsReqGen }
            val cached = cache.loadFocusSessions(uid, cacheKey)
            if (!loadMore) {
                locked {
                    if (reqGen == focusSessionsReqGen && _state.value.focusBoardFilterId == boardFilter) {
                        _state.update {
                            it.copy(
                                focusSessions = cached.orEmpty(),
                                focusSessionsCursor = null,
                                focusSessionsHasMore = false,
                                focusSessionsLoading = false,
                                focusSessionsLoaded = true,
                            )
                        }
                    }
                }
            } else {
                showToast(uiMessage(UiMessageKey.CachedFocusHistoryOnly), isError = true)
                _state.update { it.copy(focusSessionsLoading = false) }
            }
            return
        }
        val cursor = if (loadMore) st.focusSessionsCursor else null
        val epoch = currentEpoch()
        val reqGen = locked { ++focusSessionsReqGen }
        _state.update { it.copy(focusSessionsLoading = true) }
        locked { sessionScope }.launch {
            try {
                val page = repo.listFocusSessions(boardFilter, cursor, 20)
                var applied = false
                locked {
                    if (epoch == sessionEpoch && reqGen == focusSessionsReqGen && _state.value.focusBoardFilterId == boardFilter) {
                        val current = _state.value
                        val merged = if (loadMore) {
                            (current.focusSessions + page.items).distinctBy { it.id }
                        } else {
                            page.items
                        }
                        val hasMore = page.hasMore && !page.nextCursor.isNullOrBlank()
                        cache.saveFocusSessions(uid, cacheKey, merged)
                        _state.update {
                            it.copy(
                                focusSessions = merged,
                                focusSessionsCursor = page.nextCursor,
                                focusSessionsHasMore = hasMore,
                                focusSessionsLoading = false,
                                focusSessionsLoaded = true,
                            )
                        }
                        applied = true
                    }
                }
                if (!applied) return@launch
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                val canUseCache = (err is KntException && (err.code == "network" || err.code == "http_0")) ||
                    repo.isOffline.value
                locked {
                    if (epoch == sessionEpoch && reqGen == focusSessionsReqGen && _state.value.focusBoardFilterId == boardFilter) {
                        if (canUseCache && !loadMore) {
                            val cached = cache.loadFocusSessions(uid, cacheKey).orEmpty()
                            _state.update {
                                it.copy(
                                    focusSessions = cached,
                                    focusSessionsCursor = null,
                                    focusSessionsHasMore = false,
                                    focusSessionsLoading = false,
                                    focusSessionsLoaded = true,
                                )
                            }
                        } else {
                            _state.update { it.copy(focusSessionsLoading = false) }
                            if (!canUseCache) showToast(err.toUiMessage(), isError = true)
                        }
                    }
                }
            }
        }
    }

    fun deleteFocusSession(sessionId: String) {
        if (rejectReadOnly()) return
        val cacheKey = _state.value.focusBoardFilterId?.takeIf { it.isNotBlank() } ?: FOCUS_ALL_CACHE_KEY
        val uid = activeUserId ?: return
        val epoch = currentEpoch()
        locked { sessionScope }.launch {
            try {
                repo.deleteFocusSession(sessionId)
                ifCurrentSession(epoch) {
                    val remaining = _state.value.focusSessions.filterNot { it.id == sessionId }
                    cache.saveFocusSessions(uid, cacheKey, remaining)
                    _state.update { it.copy(focusSessions = remaining) }
                    showToast(uiMessage(UiMessageKey.FocusSessionDeleted))
                    if (_state.value.focusCardsLoaded) loadFocusCards(_state.value.focusBoardFilterId)
                    if (_state.value.focusStats != null) {
                        locked { unfilteredHeatmapStats = null }
                        loadFocusStats(_state.value.focusRangeDays)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                ifCurrentSession(epoch) { showToast(err.toUiMessage(), isError = true) }
            }
        }
    }

    companion object {
        const val FOCUS_ALL_CACHE_KEY = "all"
    }

    fun flushClientDiagnostics() {
        val epoch = currentEpoch()
        if (_state.value.isOffline || locked { activeUserId } == null) return
        locked { sessionScope }.launch {
            while (isEpochCurrent(epoch)) {
                val batch = ClientDiagnostics.pendingForUpload(10)
                if (batch.isEmpty()) break
                try {
                    repo.sendTelemetryErrors(batch)
                    ClientDiagnostics.acknowledge(batch)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    if (err is KntException && (err.code == "network" || _state.value.isOffline)) break
                    if (err is KntException && (err.code == "validation_error" || err.code == "bad_request")) {
                        ClientDiagnostics.acknowledge(batch)
                    } else {
                        break
                    }
                }
            }
        }
    }

    /**
     * Submits user feedback and returns null on success or the localized message to show on
     * failure. Offline/failed sends keep the caller's draft open and surface an error toast.
     */
    suspend fun sendFeedback(category: String, message: String, includeDiagnostics: Boolean): UiMessage? {
        if (_state.value.isOffline) {
            return uiMessage(UiMessageKey.FeedbackRequiresConnection)
        }
        val epoch = currentEpoch()
        return try {
            withContext(Dispatchers.Default) {
                val diagnostics = if (includeDiagnostics) ClientDiagnostics.scrubbedSummary() else ""
                repo.sendFeedback(category, message, includeDiagnostics, diagnostics)
            }
            if (!ifCurrentSession(epoch) { showToast(uiMessage(UiMessageKey.FeedbackSent)) }) {
                throw CancellationException("session changed during feedback send")
            }
            null
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            ClientDiagnostics.recordThrowable("feedback_send", err)
            var current = false
            ifCurrentSession(epoch) { current = true }
            if (!current) throw CancellationException("session changed during feedback send")
            err.toUiMessage()
        }
    }

    /** Fetches the account's schema-versioned export JSON; never persists it client-side. */
    suspend fun exportData(): String {
        if (_state.value.isOffline) throw KntException("network", "Offline — cannot reach server.")
        val epoch = currentEpoch()
        val payload = withContext(Dispatchers.Default) { repo.exportData() }
        if (!isEpochCurrent(epoch)) throw CancellationException("session changed during export")
        return payload
    }

    /** Permanently deletes account data via DELETE /me and wipes local caches on success. */
    suspend fun deleteAccount(): UiMessage? {
        if (_state.value.isOffline) {
            return uiMessage(UiMessageKey.OfflineEditingDisabled)
        }
        val epoch = currentEpoch()
        return try {
            withContext(Dispatchers.Default) {
                repo.deleteAccount()
            }
            if (!ifCurrentSession(epoch) { onSignedOut() }) {
                throw CancellationException("session changed during account delete")
            }
            null
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Throwable) {
            ClientDiagnostics.recordThrowable("account_delete", err)
            var current = false
            ifCurrentSession(epoch) { current = true }
            if (!current) throw CancellationException("session changed during account delete")
            err.toUiMessage()
        }
    }
}
