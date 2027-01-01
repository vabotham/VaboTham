package com.vabotham.shared.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.key
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateMapOf
import com.vabotham.shared.ui.theme.KntIcons
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.shared.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import com.vabotham.core.Board
import com.vabotham.core.BoardTemplate
import com.vabotham.core.CardView
import com.vabotham.core.FocusState
import com.vabotham.core.FocusTimerMachine
import com.vabotham.core.Lane
import com.vabotham.core.LaneDeleteMode
import com.vabotham.core.ReminderRepeat
import com.vabotham.core.Tag
import com.vabotham.core.UtcTime
import com.vabotham.core.Validation
import com.vabotham.shared.diagnostics.ClientDiagnostics
import com.vabotham.shared.state.BoardController
import com.vabotham.shared.state.FocusUiSnapshot
import com.vabotham.shared.state.ThemeMode
import com.vabotham.shared.state.WorkspaceViewState
import com.vabotham.shared.ui.components.AccountMenuButton
import com.vabotham.shared.ui.components.ScrollableDropdownContent
import com.vabotham.shared.ui.components.kntHorizontalScrollbar
import com.vabotham.shared.ui.components.kntVerticalScrollbar
import com.vabotham.shared.ui.components.AccentSwatchPicker
import com.vabotham.shared.ui.components.AgendaView
import com.vabotham.shared.ui.components.BadgeDot
import com.vabotham.shared.ui.components.agendaDisplayCount
import com.vabotham.shared.ui.components.agendaHasOverdue
import com.vabotham.shared.ui.components.BoardBackgroundLayer
import com.vabotham.shared.ui.components.BoardFormSheet
import com.vabotham.shared.ui.components.CardDetailSheet
import com.vabotham.shared.ui.components.DuplicateCardDialog
import com.vabotham.shared.ui.components.FeedbackDialog
import com.vabotham.shared.ui.components.FirstRunConsentHost
import com.vabotham.shared.ui.components.TemplatesManagerDialog
import com.vabotham.shared.ui.components.FocusHistoryView
import com.vabotham.shared.ui.components.FocusInsightsView
import com.vabotham.shared.ui.components.FocusRecoveredDialog
import com.vabotham.shared.ui.components.FocusSessionView
import com.vabotham.shared.ui.components.FocusView
import com.vabotham.shared.ui.components.buildFocusCardOptionsFromItems
import com.vabotham.shared.ui.components.InlineErrorRow
import com.vabotham.shared.ui.components.repeatRuleLabel
import com.vabotham.shared.ui.components.reminderDismissLabel
import com.vabotham.shared.ui.components.LanePrefixIcon
import com.vabotham.shared.ui.components.lanePrefixVisible
import com.vabotham.shared.ui.components.KntBrandMark
import com.vabotham.shared.ui.components.LaneFormSheet
import com.vabotham.shared.ui.components.TaskArrivalFeedback
import com.vabotham.shared.ui.components.rememberTaskArrivalVisual
import com.vabotham.shared.ui.components.kntTextFieldColors
import com.vabotham.shared.ui.components.parseHexColor
import com.vabotham.shared.ui.components.formatLocalDateTimeAmPm
import com.vabotham.shared.ui.components.localizedUiMessage
import com.vabotham.shared.ui.theme.KntAccentPresets
import com.vabotham.shared.ui.theme.KntSizes
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.blendOver
import com.vabotham.shared.ui.theme.ensureAccentContrast
import com.vabotham.shared.ui.theme.onAccentColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.vabotham.shared.ui.theme.KntMotion
import com.vabotham.shared.ui.theme.KntRadii

private data class DesktopCardDrawerSnapshot(
    val editing: CardView?,
    val laneId: String?,
    val laneName: String,
    val laneAccentHex: String?,
    val lanePrefixMode: String,
    val laneIconKind: String?,
    val laneIconValue: String?,
    val focus: FocusUiSnapshot,
    val boardAccent: Color,
    val readOnly: Boolean,
    val focusCardTotalSeconds: Int,
    val isSaving: Boolean,
    val isSavingReminder: Boolean,
    val serverError: String?,
    val reminderError: String?,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopWorkspaceScreen(
    controller: BoardController,
    userEmail: String,
    accountPortalUrl: String,
    appVersion: String,
    isDark: Boolean,
    onToggleTheme: () -> Unit,
    selectedLanguageTag: String?,
    onSelectLanguage: (String?) -> Unit,
    themeMode: ThemeMode,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSignOut: () -> Unit,
    keepInTrayEnabled: Boolean? = null,
    trayAvailable: Boolean = true,
    onToggleKeepInTray: ((Boolean) -> Unit)? = null,
    openAgendaRequest: Int = 0,
) {
    val c = KntTheme.colors
    val reducedMotion = KntTheme.reducedMotion
    val scope = rememberCoroutineScope()
    val st by controller.state.collectAsState()
    val formErrorText = st.formError?.let { localizedUiMessage(it) }
    val reminderErrorText = st.reminderError?.let { localizedUiMessage(it) }
    val tagErrorText = st.tagError?.let { localizedUiMessage(it) }
    val boardAccent = parseHexColor(st.activeBoard?.themeAccent, c.accent)
    val rootFocus = remember { FocusRequester() }
    val workspaceStateHolder = rememberSaveableStateHolder()

    var panelExpanded by remember { mutableStateOf(true) }
    var showBoardSheet by remember { mutableStateOf(false) }
    var editingBoard by remember { mutableStateOf<Board?>(null) }
    var showLaneSheet by remember { mutableStateOf(false) }
    var editingLane by remember { mutableStateOf<Lane?>(null) }
    var showCardSheet by remember { mutableStateOf(false) }
    var showAgenda by remember { mutableStateOf(false) }
    LaunchedEffect(showAgenda) { controller.setAgendaVisible(showAgenda) }
    var cardDrawerCloseRequest by remember { mutableIntStateOf(0) }
    var lastCardDrawerSnapshot by remember { mutableStateOf<DesktopCardDrawerSnapshot?>(null) }
    var editingCardId by remember { mutableStateOf<String?>(null) }
    var newCardLaneId by remember { mutableStateOf<String?>(null) }
    var showSearch by remember { mutableStateOf(false) }
    var showTagDialog by remember { mutableStateOf(false) }
    var showRemindersDialog by remember { mutableStateOf(false) }
    var showArchiveDrawer by remember { mutableStateOf(false) }
    var showQuickSwitcher by remember { mutableStateOf(false) }
    var showMoveCardId by remember { mutableStateOf<String?>(null) }
    var showOverflow by remember { mutableStateOf(false) }
    var showSettingsPage by remember { mutableStateOf(false) }
    var settingsLicensesOpen by remember { mutableStateOf(false) }
    var focusView by remember { mutableStateOf<FocusView?>(null) }
    var focusPreselectCardId by remember { mutableStateOf<String?>(null) }
    var focusPreselectMinutes by remember { mutableStateOf<Int?>(null) }
    var railSection by remember { mutableStateOf(DesktopRailSection.Boards) }
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var duplicateSourceCard by remember { mutableStateOf<CardView?>(null) }
    var showTemplatesMenu by remember { mutableStateOf(false) }
    var pendingCompleteCardId by remember(st.activeBoard?.id) { mutableStateOf<String?>(null) }
    var arrivalSeq by remember(st.activeBoard?.id) { mutableIntStateOf(0) }
    var arrivalFeedback by remember(st.activeBoard?.id) { mutableStateOf<TaskArrivalFeedback?>(null) }

    fun moveTaskWithFeedback(
        cardId: String,
        targetLaneId: String,
        beforeId: String?,
        afterId: String?,
        completed: Boolean = false,
    ) {
        val previousLaneId = st.cards.firstOrNull { it.card.id == cardId }?.card?.laneId
        val accepted = controller.moveCard(cardId, targetLaneId, beforeId, afterId)
        if (accepted && previousLaneId != null && previousLaneId != targetLaneId) {
            arrivalSeq++
            arrivalFeedback = TaskArrivalFeedback(cardId, arrivalSeq, completed)
        }
    }

    LaunchedEffect(arrivalFeedback?.token, reducedMotion) {
        val token = arrivalFeedback?.token ?: return@LaunchedEffect
        delay(if (reducedMotion) 250L else 1_000L)
        if (arrivalFeedback?.token == token) arrivalFeedback = null
    }

    fun completeCard(cardId: String) {
        if (st.isReadOnly) return
        val doneLane = st.lanes.firstOrNull { it.isDone }
        if (doneLane != null) {
            val tailId = st.cards
                .filter { it.card.laneId == doneLane.id && !it.card.isTemplate }
                .maxByOrNull { it.card.position }
                ?.card
                ?.id
            moveTaskWithFeedback(cardId, doneLane.id, tailId, null, completed = true)
        } else {
            pendingCompleteCardId = cardId
        }
    }
    var lastHandledAgendaReq by remember { mutableIntStateOf(openAgendaRequest) }
    LaunchedEffect(openAgendaRequest) {
        if (openAgendaRequest > lastHandledAgendaReq) {
            lastHandledAgendaReq = openAgendaRequest
            railSection = DesktopRailSection.Boards
            focusView = null
            showOverflow = false
            showFeedbackDialog = false
            showQuickSwitcher = false
            showArchiveDrawer = false
            showMoveCardId = null
            showCardSheet = false
            editingCardId = null
            showLaneSheet = false
            showBoardSheet = false
            showTagDialog = false
            showRemindersDialog = false
            showSearch = false
            showTemplatesMenu = false
            duplicateSourceCard = null
            showSettingsPage = false
            settingsLicensesOpen = false
            showAgenda = true
            controller.loadAgenda(force = true)
        }
    }
    val diagnosticsEnabled by ClientDiagnostics.enabled.collectAsState()
    var quickQuery by remember { mutableStateOf("") }
    var quickSelected by remember { mutableStateOf(0) }
    var quickWasOpen by remember { mutableStateOf(false) }
    val quickFocus = remember { FocusRequester() }
    val quickListState = rememberLazyListState()

    val editingCardLive = editingCardId?.let { id -> st.cards.firstOrNull { it.card.id == id } }
    val tagMap = remember(st.tags) { st.tags.associateBy { it.id } }
    val queryLower = st.filterQuery.trim().lowercase()
    val reminderCounts = remember(st.reminders) {
        st.reminders.filter { it.dismissedAt == null && it.deletedAt == null }.groupingBy { it.cardId }.eachCount()
    }

    val dragState = remember { WorkspaceDragState() }
    val boardScrollState = rememberScrollState()
    var boardViewportBounds by remember { mutableStateOf(Rect.Zero) }
    val laneBounds = remember { mutableStateMapOf<String, Rect>() }
    val cardBounds = remember { mutableStateMapOf<String, Rect>() }
    val laneHandleBounds = remember { mutableStateMapOf<String, Rect>() }
    val density = LocalDensity.current
    dragState.cards = st.cards
    dragState.lanes = st.lanes
    dragState.queryLower = queryLower
    dragState.filterTagIds = st.filterTagIds
    dragState.laneBounds = laneBounds
    dragState.cardBounds = cardBounds
    dragState.laneHandleBounds = laneHandleBounds

    fun startCardDrag(cv: CardView, localOffset: Offset) {
        val b = dragState.cardBounds[cv.card.id] ?: Rect.Zero
        val pointerRoot = Offset(b.left + localOffset.x, b.top + localOffset.y)
        dragState.draggingLane = null
        dragState.laneTargetId = null
        dragState.draggingCard = DragCardUi(
            cardId = cv.card.id,
            title = cv.card.title,
            pointerRoot = pointerRoot,
            grabOffset = localOffset,
            widthPx = b.width,
        )
        dragState.cardTarget = computeCardDropTarget(
            pointerRoot, cv.card.id, dragState.cards, dragState.lanes,
            dragState.laneBounds, dragState.cardBounds, dragState.queryLower, dragState.filterTagIds,
        )
    }

    fun updateCardDrag(dragAmount: Offset) {
        val d = dragState.draggingCard ?: return
        val next = d.copy(pointerRoot = d.pointerRoot + dragAmount)
        dragState.draggingCard = next
        dragState.cardTarget = computeCardDropTarget(
            next.pointerRoot, next.cardId, dragState.cards, dragState.lanes,
            dragState.laneBounds, dragState.cardBounds, dragState.queryLower, dragState.filterTagIds,
        )
    }

    fun endCardDrag() {
        val d = dragState.draggingCard
        val target = dragState.cardTarget
        dragState.draggingCard = null
        dragState.cardTarget = null
        if (d != null && target != null) {
            val targetIsDone = dragState.lanes.firstOrNull { it.id == target.laneId }?.isDone == true
            moveTaskWithFeedback(d.cardId, target.laneId, target.beforeId, target.afterId, completed = targetIsDone)
        }
    }

    fun cancelCardDrag() {
        dragState.draggingCard = null
        dragState.cardTarget = null
    }

    LaunchedEffect(dragState.draggingCard != null) {
        if (dragState.draggingCard == null) return@LaunchedEffect
        val edgeZonePx = with(density) { 64.dp.toPx() }
        val baseStepPx = with(density) { 14.dp.toPx() }
        var lastFrameNs = 0L
        var pendingDropRecompute = false
        while (isActive) {
            val frameNs = withFrameNanos { it }
            val frameScale = if (lastFrameNs == 0L) {
                1f
            } else {
                ((frameNs - lastFrameNs) / 16_666_667f).coerceIn(0.25f, 2.5f)
            }
            lastFrameNs = frameNs
            if (pendingDropRecompute) {
                pendingDropRecompute = false
                val current = dragState.draggingCard
                if (current != null) {
                    dragState.cardTarget = computeCardDropTarget(
                        current.pointerRoot, current.cardId, dragState.cards, dragState.lanes,
                        dragState.laneBounds, dragState.cardBounds, dragState.queryLower, dragState.filterTagIds,
                    )
                }
            }
            val dragging = dragState.draggingCard ?: break
            val viewport = boardViewportBounds
            if (viewport.width <= 0f) continue
            val pointer = dragging.pointerRoot
            if (pointer.x !in viewport.left..viewport.right || pointer.y !in viewport.top..viewport.bottom) {
                continue
            }
            val leftDistance = pointer.x - viewport.left
            val rightDistance = viewport.right - pointer.x
            val maxScroll = boardScrollState.maxValue
            val canLeft = boardScrollState.value > 0
            val canRight = maxScroll in 1 until Int.MAX_VALUE && boardScrollState.value < maxScroll
            val delta = when {
                canLeft && leftDistance < edgeZonePx -> -baseStepPx * frameScale * ((edgeZonePx - leftDistance) / edgeZonePx).coerceIn(0f, 1f)
                canRight && rightDistance < edgeZonePx -> baseStepPx * frameScale * ((edgeZonePx - rightDistance) / edgeZonePx).coerceIn(0f, 1f)
                else -> 0f
            }
            if (delta != 0f && !boardScrollState.isScrollInProgress) {
                try {
                    val consumed = boardScrollState.scrollBy(delta)
                    if (consumed != 0f) pendingDropRecompute = true
                } catch (_: CancellationException) {
                    coroutineContext.ensureActive()
                }
            }
        }
    }

    fun startLaneDrag(lane: Lane, localOffset: Offset) {
        val b = dragState.laneHandleBounds[lane.id] ?: Rect.Zero
        val pointerRoot = Offset(b.left + localOffset.x, b.top + localOffset.y)
        dragState.draggingCard = null
        dragState.cardTarget = null
        dragState.draggingLane = DragLaneUi(
            laneId = lane.id,
            name = lane.name,
            pointerRoot = pointerRoot,
            grabOffset = localOffset,
        )
        dragState.laneTargetId = computeLaneDropTarget(
            pointerRoot, lane.id, dragState.lanes, dragState.laneBounds,
        )
    }

    fun updateLaneDrag(dragAmount: Offset) {
        val d = dragState.draggingLane ?: return
        val next = d.copy(pointerRoot = d.pointerRoot + dragAmount)
        dragState.draggingLane = next
        dragState.laneTargetId = computeLaneDropTarget(
            next.pointerRoot, next.laneId, dragState.lanes, dragState.laneBounds,
        )
    }

    fun endLaneDrag() {
        val d = dragState.draggingLane
        val target = dragState.laneTargetId
        dragState.draggingLane = null
        dragState.laneTargetId = null
        if (d != null && target != null) controller.reorderLane(d.laneId, target)
    }

    fun cancelLaneDrag() {
        dragState.draggingLane = null
        dragState.laneTargetId = null
    }

    LaunchedEffect(Unit) { rootFocus.requestFocus() }
    LaunchedEffect(showCardSheet) {
        if (showCardSheet && st.focusStats == null) controller.loadFocusStats()
    }
    LaunchedEffect(focusView, st.focusBoardFilterId, st.focusCardsDirty, st.focusCardsLoading) {
        if (focusView != null) {
            val needsInitialCards = !st.focusCardsLoaded && st.focusCardsError == null
            if ((needsInitialCards || st.focusCardsDirty) && !st.focusCardsLoading) {
                controller.loadFocusCards(st.focusBoardFilterId)
            }
        }
    }
    LaunchedEffect(focusView, st.focusBoardFilterId) {
        if (focusView != null) {
            if (st.focusStats == null && !st.focusStatsLoading) {
                controller.loadFocusStats(st.focusRangeDays)
            }
            if (!st.focusSessionsLoaded && !st.focusSessionsLoading) {
                controller.loadFocusSessions(loadMore = false)
            }
        }
    }
    LaunchedEffect(showQuickSwitcher) {
        if (showQuickSwitcher) {
            quickWasOpen = true
            quickQuery = ""
            quickSelected = 0
            quickFocus.requestFocus()
        } else if (quickWasOpen) {
            quickWasOpen = false
            rootFocus.requestFocus()
        }
    }
    LaunchedEffect(showTagDialog) { if (showTagDialog) controller.clearTagError() }

    LaunchedEffect(showCardSheet, editingCardId, st.cards, st.viewState) {
        if (showCardSheet && st.viewState == WorkspaceViewState.Board && editingCardId != null && st.cards.none { it.card.id == editingCardId }) {
            if (lastCardDrawerSnapshot == null) {
                showCardSheet = false
                editingCardId = null
            } else {
                cardDrawerCloseRequest++
            }
        }
    }

    var requestedPendingKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(st.pendingOpenCard, st.viewState, st.activeBoard?.id, st.cards) {
        val pending = st.pendingOpenCard
        if (pending == null) {
            requestedPendingKey = null
            return@LaunchedEffect
        }
        if (st.viewState != WorkspaceViewState.Board) return@LaunchedEffect
        if (!pending.boardId.isNullOrEmpty() && st.activeBoard?.id != pending.boardId) {
            val reqKey = "${pending.boardId}:${pending.cardId}"
            if (requestedPendingKey == reqKey) return@LaunchedEffect
            if (st.boards.any { it.id == pending.boardId }) {
                requestedPendingKey = reqKey
                controller.selectBoard(pending.boardId)
            } else {
                requestedPendingKey = null
                controller.notifyCardNotFound()
                controller.consumePendingOpenCard()
            }
            return@LaunchedEffect
        }
        requestedPendingKey = null
        val target = st.cards.firstOrNull { it.card.id == pending.cardId }
        if (target != null) {
            if (!pending.keepAgendaOpen) {
                railSection = DesktopRailSection.Boards
                showAgenda = false
            }
            showSettingsPage = false
            settingsLicensesOpen = false
            focusView = null
            showTagDialog = false
            showRemindersDialog = false
            showArchiveDrawer = false
            showQuickSwitcher = false
            showMoveCardId = null
            showLaneSheet = false
            showBoardSheet = false
            showSearch = false
            showFeedbackDialog = false
            showOverflow = false
            editingCardId = target.card.id
            newCardLaneId = target.card.laneId
            controller.clearFormError()
            controller.loadCardReminders(target.card.id)
            showCardSheet = true
        } else {
            controller.notifyCardNotFound()
        }
        controller.consumePendingOpenCard()
    }

    fun openSettings(licensesOpen: Boolean = false) {
        controller.consumePendingOpenCard()
        showOverflow = false
        showFeedbackDialog = false
        showQuickSwitcher = false
        showArchiveDrawer = false
        showMoveCardId = null
        showCardSheet = false
        showAgenda = false
        editingCardId = null
        showLaneSheet = false
        showBoardSheet = false
        showTagDialog = false
        showRemindersDialog = false
        showSearch = false
        settingsLicensesOpen = licensesOpen
        showSettingsPage = true
    }

    fun selectRailSection(section: DesktopRailSection, focusTarget: FocusView? = null) {
        controller.consumePendingOpenCard()
        railSection = section
        showAgenda = false
        showSettingsPage = false
        settingsLicensesOpen = false
        when (section) {
            DesktopRailSection.Boards -> focusView = null
            DesktopRailSection.Focus -> focusView = focusTarget ?: focusView ?: FocusView.Session
        }
    }

    fun closeTopmost(): Boolean {
        if (duplicateSourceCard != null) { duplicateSourceCard = null; return true }
        if (showTemplatesMenu) { showTemplatesMenu = false; return true }
        if (showFeedbackDialog) { showFeedbackDialog = false; return true }
        if (showCardSheet) { cardDrawerCloseRequest++; return true }
        if (showLaneSheet) { showLaneSheet = false; return true }
        if (showBoardSheet) { showBoardSheet = false; return true }
        if (showRemindersDialog) { showRemindersDialog = false; return true }
        if (showTagDialog) { showTagDialog = false; return true }
        if (showMoveCardId != null) { showMoveCardId = null; return true }
        if (showQuickSwitcher) { showQuickSwitcher = false; return true }
        if (showArchiveDrawer) { showArchiveDrawer = false; return true }
        if (showSearch) { showSearch = false; return true }
        if (showSettingsPage) {
            if (settingsLicensesOpen) settingsLicensesOpen = false else showSettingsPage = false
            return true
        }
        return false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val overlayOpen = showCardSheet || showBoardSheet || showLaneSheet || showSearch ||
                    showTagDialog || showRemindersDialog || showArchiveDrawer || showSettingsPage ||
                    showFeedbackDialog || showMoveCardId != null
                when {
                    event.key == Key.Escape -> closeTopmost()
                    event.isCtrlPressed && event.key == Key.K && !overlayOpen -> {
                        showQuickSwitcher = !showQuickSwitcher
                        true
                    }
                    event.isCtrlPressed && event.key == Key.Z && !overlayOpen && !showQuickSwitcher -> {
                        if (event.isShiftPressed) controller.redo() else controller.undo()
                        true
                    }
                    event.isCtrlPressed && event.key == Key.Y && !overlayOpen && !showQuickSwitcher -> {
                        controller.redo()
                        true
                    }
                    event.isCtrlPressed && event.key == Key.F && !overlayOpen && !showQuickSwitcher && !showAgenda -> {
                        showSearch = true
                        true
                    }
                    !event.isCtrlPressed && event.key == Key.N && !overlayOpen && !showQuickSwitcher && !showAgenda -> {
                        val lane = st.lanes.firstOrNull() ?: return@onPreviewKeyEvent false
                        editingCardId = null
                        newCardLaneId = lane.id
                        controller.clearFormError()
                        controller.clearCardReminders()
                        showCardSheet = true
                        true
                    }
                    else -> false
                }
            },
    ) {
        if (!showAgenda && focusView == null && !showSettingsPage) {
            BoardBackgroundLayer(
                presetId = st.activeBoard?.backgroundPreset,
                boardAccent = boardAccent,
            )
        }
        Row(modifier = Modifier.fillMaxSize()) {
            DesktopNavigationRail(
                panelExpanded = panelExpanded,
                onTogglePanel = { panelExpanded = !panelExpanded },
                railSection = railSection,
                showSettingsPage = showSettingsPage,
                onSelectBoards = { selectRailSection(DesktopRailSection.Boards) },
                onSelectFocus = { selectRailSection(DesktopRailSection.Focus) },
                onOpenSettings = { openSettings() },
                focusTimerActive = st.focus.state != FocusState.Idle,
                isOffline = st.isOffline,
                lastSyncedAtMs = st.lastSyncedAtMs,
                boardAccent = c.accent,
            )
            Box(Modifier.width(1.dp).fillMaxHeight().background(c.borderSubtle))
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                Surface(color = c.surface.copy(alpha = 0.94f)) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier
                                    .width(if (panelExpanded) 220.dp else 196.dp)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                KntBrandMark(size = 26.dp)
                                Text(
                                    stringResource(Res.string.app_name),
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = c.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Box(Modifier.width(1.dp).height(24.dp).background(c.borderSubtle))
                            if (showSettingsPage) {
                                Spacer(Modifier.weight(1f))
                            } else {
                            val activeBoard = st.activeBoard
                            if (showAgenda) {
                                Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                                    Text(
                                        stringResource(Res.string.agenda_title),
                                        color = c.textPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            } else if (focusView != null) {
                                Column(modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                                    Text(
                                        when (focusView) {
                                            FocusView.Session -> stringResource(Res.string.focus_nav_session)
                                            FocusView.Insights -> stringResource(Res.string.focus_nav_insights)
                                            FocusView.History -> stringResource(Res.string.focus_nav_history)
                                            null -> ""
                                        },
                                        color = c.textPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            } else if (activeBoard != null) {
                                val headerTip = if (activeBoard.description.isNotBlank()) {
                                    "${activeBoard.name}\n${activeBoard.description}"
                                } else {
                                    activeBoard.name
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                    DesktopRailTooltip(headerTip) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(KntRadii.rMd))
                                                .clickable {
                                                    editingBoard = activeBoard
                                                    controller.clearFormError()
                                                    showBoardSheet = true
                                                }
                                                .padding(horizontal = 6.dp, vertical = 4.dp),
                                        ) {
                                            LanePrefixIcon(
                                                activeBoard.prefixMode,
                                                activeBoard.iconKind,
                                                activeBoard.iconValue,
                                                boardAccent,
                                                iconSize = 16.dp,
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    activeBoard.name,
                                                    color = c.textPrimary,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 16.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (activeBoard.description.isNotBlank()) {
                                                    Text(
                                                        activeBoard.description.replace('\n', ' '),
                                                        color = c.textMuted,
                                                        fontSize = 11.sp,
                                                        lineHeight = 15.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                Spacer(Modifier.weight(1f))
                            }

                            if (focusView == null && !showAgenda) {
                            val boardTemplates = st.cards.filter { it.card.isTemplate }.sortedBy { it.card.position }
                            if (boardTemplates.isNotEmpty()) {
                                TextButton(onClick = { showTemplatesMenu = true }) {
                                    Text(
                                        "${stringResource(Res.string.card_template_badge)} (${boardTemplates.size})",
                                        color = ensureAccentContrast(boardAccent, c.surface, 4.5f),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            IconButton(onClick = { showTagDialog = true }) {
                                Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                                    Icon(
                                        painterResource(KntIcons.Tag),
                                        contentDescription = stringResource(Res.string.ui_filter_by_tags),
                                        tint = if (st.filterTagIds.isNotEmpty()) boardAccent else c.textSecondary,
                                    )
                                    if (st.filterTagIds.isNotEmpty()) {
                                        BadgeDot(
                                            text = if (st.filterTagIds.size > 9) "9+" else "${st.filterTagIds.size}",
                                            bg = boardAccent,
                                            compact = true,
                                            modifier = Modifier.align(Alignment.TopEnd),
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = { showSearch = !showSearch }) {
                                Icon(painterResource(KntIcons.Search), contentDescription = stringResource(Res.string.ui_search_cards), tint = c.textSecondary)
                            }
                            IconButton(onClick = {
                                controller.refreshReminders()
                                showRemindersDialog = true
                            }) {
                                Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(if (st.dueReminders.isNotEmpty()) KntIcons.NotificationsActive else KntIcons.Notifications),
                                        contentDescription = stringResource(Res.string.ui_reminders),
                                        tint = if (st.dueReminders.isNotEmpty()) c.danger else c.textSecondary,
                                    )
                                    val count = st.dueReminders.size.takeIf { it > 0 } ?: st.reminders.size
                                    if (count > 0) {
                                        BadgeDot(
                                            text = if (count > 9) "9+" else "$count",
                                            bg = if (st.dueReminders.isNotEmpty()) c.danger else c.accent,
                                            compact = true,
                                            modifier = Modifier.align(Alignment.TopEnd),
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = {
                                st.activeBoard?.id?.let { controller.loadArchivedCards() }
                                showArchiveDrawer = true
                            }) {
                                Icon(painterResource(KntIcons.Archive), contentDescription = stringResource(Res.string.ui_archived_cards), tint = c.textSecondary)
                            }
                            }
                            IconButton(onClick = onToggleTheme) {
                                Icon(
                                    painterResource(if (isDark) KntIcons.LightMode else KntIcons.DarkMode),
                                    contentDescription = if (isDark) stringResource(Res.string.ui_switch_to_light_mode_lower) else stringResource(Res.string.ui_switch_to_dark_mode_lower),
                                    tint = c.textSecondary,
                                )
                            }


                            if (focusView == null && !showAgenda && st.activeBoard != null) {
                                Box {
                                    IconButton(onClick = { showOverflow = true }) {
                                        Icon(painterResource(KntIcons.MoreVert), contentDescription = stringResource(Res.string.ui_board_actions), tint = c.textSecondary)
                                    }
                                    DropdownMenu(
                                        expanded = showOverflow,
                                        onDismissRequest = { showOverflow = false },
                                        containerColor = c.surface,
                                    ) {
                                        ScrollableDropdownContent {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(Res.string.ui_edit_board), color = c.textPrimary) },
                                                leadingIcon = { Icon(painterResource(KntIcons.Edit), contentDescription = null, tint = c.textSecondary) },
                                                onClick = {
                                                    showOverflow = false
                                                    editingBoard = st.activeBoard
                                                    controller.clearFormError()
                                                    showBoardSheet = true
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(Res.string.ui_add_lane), color = c.textPrimary) },
                                                leadingIcon = { Icon(painterResource(KntIcons.Add), contentDescription = null, tint = c.textSecondary) },
                                                onClick = {
                                                    showOverflow = false
                                                    editingLane = null
                                                    controller.clearFormError()
                                                    showLaneSheet = true
                                                },
                                            )
                                        }
                                    }
                                }
                            }

                            AccountMenuButton(
                                userEmail = userEmail,
                                accountPortalUrl = accountPortalUrl,
                                boardAccent = c.accent,
                                onOpenSettings = { openSettings() },
                                onSignOut = onSignOut,
                            )
                            }
                        }
                        val topBarRuleColor = if (!showAgenda && focusView == null && !showSettingsPage) boardAccent else c.borderSubtle
                        Box(Modifier.fillMaxWidth().height(2.dp).background(topBarRuleColor))
                    }
                }
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (!showSettingsPage) {
                        if (panelExpanded) {
                        Surface(color = c.surface.copy(alpha = 0.96f)) {
                            Column(
                                modifier = Modifier
                                    .width(220.dp)
                                    .fillMaxHeight()
                                    .padding(vertical = 12.dp),
                            ) {
                                when (railSection) {
                                    DesktopRailSection.Boards -> {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                stringResource(Res.string.nav_boards_section),
                                                color = c.textMuted,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 0.8.sp,
                                                modifier = Modifier.weight(1f),
                                            )
                                            IconButton(
                                                onClick = {
                                                    editingBoard = null
                                                    controller.clearFormError()
                                                    showBoardSheet = true
                                                },
                                                modifier = Modifier.size(30.dp),
                                            ) {
                                                Icon(painterResource(KntIcons.Add), contentDescription = stringResource(Res.string.ui_new_board), tint = c.accent)
                                            }
                                        }
                                        val agendaBadge = agendaDisplayCount(st.agenda)
                                        Surface(
                                            shape = RoundedCornerShape(KntRadii.rMd),
                                            color = if (showAgenda) c.accentSoft else Color.Transparent,
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp).clickable {
                                                railSection = DesktopRailSection.Boards
                                                focusView = null
                                                showAgenda = true
                                                controller.loadAgenda(force = true)
                                            },
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.height(44.dp).padding(horizontal = 4.dp),
                                            ) {
                                                Icon(
                                                    painterResource(KntIcons.CalendarToday),
                                                    contentDescription = null,
                                                    tint = if (showAgenda) c.accent else c.textSecondary,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(Modifier.width(9.dp))
                                                Text(
                                                    stringResource(Res.string.agenda_title),
                                                    color = if (showAgenda) c.textPrimary else c.textSecondary,
                                                    fontWeight = if (showAgenda) FontWeight.SemiBold else FontWeight.Medium,
                                                    fontSize = 14.sp,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                if (agendaBadge > 0) {
                                                    val badgeBg = if (agendaHasOverdue(st.agenda)) c.danger else c.accent
                                                    BadgeDot(
                                                        text = if (agendaBadge > 9) "9+" else "$agendaBadge",
                                                        bg = badgeBg,
                                                    )
                                                }
                                            }
                                        }
                                        val boardsNavScrollState = rememberLazyListState()
                                        LazyColumn(
                                            state = boardsNavScrollState,
                                            modifier = Modifier.weight(1f).kntVerticalScrollbar(boardsNavScrollState),
                                            contentPadding = PaddingValues(vertical = 4.dp, horizontal = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            items(st.boards, key = { it.id }) { board ->
                                                val active = !showSettingsPage && !showAgenda && railSection == DesktopRailSection.Boards && focusView == null && board.id == st.activeBoard?.id
                                                val bAccent = parseHexColor(board.themeAccent, c.accent)
                                                val activeFill = blendOver(bAccent.copy(alpha = if (c.dark) 0.18f else 0.11f), c.surface)
                                                val activeBarColor = ensureAccentContrast(bAccent, activeFill, 3f)
                                                val activeTextColor = if (c.dark) Color.White else ensureAccentContrast(bAccent, activeFill, 4.5f)
                                                Surface(
                                                    shape = RoundedCornerShape(KntRadii.rMd),
                                                    color = if (active) activeFill else Color.Transparent,
                                                    modifier = Modifier.fillMaxWidth().clickable {
                                                        selectRailSection(DesktopRailSection.Boards)
                                                        controller.selectBoard(board.id)
                                                    },
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.height(44.dp),
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .width(3.dp)
                                                                .fillMaxHeight(0.62f)
                                                                .clip(RoundedCornerShape(KntRadii.rPill))
                                                                .background(if (active) activeBarColor else Color.Transparent),
                                                        )
                                                        Spacer(Modifier.width(9.dp))
                                                        LanePrefixIcon(
                                                            board.prefixMode,
                                                            board.iconKind,
                                                            board.iconValue,
                                                            bAccent,
                                                            iconSize = 16.dp,
                                                        )
                                                        Spacer(Modifier.width(9.dp))
                                                        Text(
                                                            board.name,
                                                            color = if (active) activeTextColor else c.textSecondary,
                                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                                            fontSize = 14.sp,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                        IconButton(
                                                            onClick = {
                                                                editingBoard = board
                                                                controller.clearFormError()
                                                                showBoardSheet = true
                                                            },
                                                            modifier = Modifier.size(30.dp),
                                                        ) {
                                                            Icon(
                                                                painterResource(KntIcons.Edit),
                                                                contentDescription = stringResource(Res.string.action_edit_named, board.name),
                                                                tint = c.textMuted,
                                                                modifier = Modifier.size(14.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    DesktopRailSection.Focus -> {
                                        Column(
                                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            val selectedSession = !showSettingsPage && focusView == FocusView.Session
                                            val activeTimer = st.focus.state != FocusState.Idle
                                            val sessionBg = if (selectedSession) c.accentSoft else c.surface
                                            val sessionIcon = ensureAccentContrast(c.accent, sessionBg, 3f)
                                            val sessionText = ensureAccentContrast(c.accent, sessionBg, 4.5f)
                                            Surface(
                                                shape = RoundedCornerShape(KntRadii.rMd),
                                                color = if (selectedSession) c.accentSoft else Color.Transparent,
                                                modifier = Modifier.fillMaxWidth().clickable {
                                                    selectRailSection(DesktopRailSection.Focus, FocusView.Session)
                                                },
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.height(44.dp),
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .width(3.dp)
                                                            .fillMaxHeight(0.62f)
                                                            .clip(RoundedCornerShape(KntRadii.rPill))
                                                            .background(if (selectedSession) sessionIcon else Color.Transparent),
                                                    )
                                                    Spacer(Modifier.width(9.dp))
                                                    Icon(painterResource(KntIcons.PlayArrow), contentDescription = null, tint = if (selectedSession) sessionIcon else c.textSecondary, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(9.dp))
                                                    Text(
                                                        stringResource(Res.string.focus_nav_session),
                                                        color = if (selectedSession) c.textPrimary else c.textSecondary,
                                                        fontWeight = if (selectedSession) FontWeight.SemiBold else FontWeight.Medium,
                                                        fontSize = 14.sp,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    if (activeTimer) {
                                                        Text(
                                                            FocusTimerMachine.formatMmSs(st.focus.remainingSeconds),
                                                            color = sessionText,
                                                            fontFamily = FontFamily.Monospace,
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier.padding(end = 8.dp),
                                                        )
                                                    }
                                                }
                                            }
                                            val selectedInsights = !showSettingsPage && focusView == FocusView.Insights
                                            val insightsBg = if (selectedInsights) c.accentSoft else c.surface
                                            val insightsIcon = ensureAccentContrast(c.accent, insightsBg, 3f)
                                            Surface(
                                                shape = RoundedCornerShape(KntRadii.rMd),
                                                color = if (selectedInsights) c.accentSoft else Color.Transparent,
                                                modifier = Modifier.fillMaxWidth().clickable {
                                                    selectRailSection(DesktopRailSection.Focus, FocusView.Insights)
                                                    controller.loadFocusStats(st.focusRangeDays)
                                                    controller.loadFocusSessions(loadMore = false)
                                                },
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.height(44.dp),
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .width(3.dp)
                                                            .fillMaxHeight(0.62f)
                                                            .clip(RoundedCornerShape(KntRadii.rPill))
                                                            .background(if (selectedInsights) insightsIcon else Color.Transparent),
                                                    )
                                                    Spacer(Modifier.width(9.dp))
                                                    Icon(painterResource(KntIcons.BarChart), contentDescription = null, tint = if (selectedInsights) insightsIcon else c.textSecondary, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(9.dp))
                                                    Text(
                                                        stringResource(Res.string.focus_nav_insights),
                                                        color = if (selectedInsights) c.textPrimary else c.textSecondary,
                                                        fontWeight = if (selectedInsights) FontWeight.SemiBold else FontWeight.Medium,
                                                        fontSize = 14.sp,
                                                    )
                                                }
                                            }
                                            val selectedHistory = !showSettingsPage && focusView == FocusView.History
                                            val historyBg = if (selectedHistory) c.accentSoft else c.surface
                                            val historyIcon = ensureAccentContrast(c.accent, historyBg, 3f)
                                            Surface(
                                                shape = RoundedCornerShape(KntRadii.rMd),
                                                color = if (selectedHistory) c.accentSoft else Color.Transparent,
                                                modifier = Modifier.fillMaxWidth().clickable {
                                                    selectRailSection(DesktopRailSection.Focus, FocusView.History)
                                                    controller.loadFocusSessions(loadMore = false)
                                                },
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.height(44.dp),
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .width(3.dp)
                                                            .fillMaxHeight(0.62f)
                                                            .clip(RoundedCornerShape(KntRadii.rPill))
                                                            .background(if (selectedHistory) historyIcon else Color.Transparent),
                                                    )
                                                    Spacer(Modifier.width(9.dp))
                                                    Icon(painterResource(KntIcons.History), contentDescription = null, tint = if (selectedHistory) historyIcon else c.textSecondary, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(9.dp))
                                                    Text(
                                                        stringResource(Res.string.focus_nav_history),
                                                        color = if (selectedHistory) c.textPrimary else c.textSecondary,
                                                        fontWeight = if (selectedHistory) FontWeight.SemiBold else FontWeight.Medium,
                                                        fontSize = 14.sp,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        } else {
                            DesktopCollapsedPanel(
                                railSection = railSection,
                                boards = st.boards,
                                activeBoardId = st.activeBoard?.id,
                                focusView = focusView,
                                focusActive = st.focus.state != FocusState.Idle,
                                boardAccent = c.accent,
                                agendaBadge = agendaDisplayCount(st.agenda),
                                agendaOverdue = agendaHasOverdue(st.agenda),
                                agendaSelected = showAgenda,
                                onOpenAgenda = {
                                    railSection = DesktopRailSection.Boards
                                    focusView = null
                                    showAgenda = true
                                    controller.loadAgenda(force = true)
                                },
                                onNewBoard = {
                                    editingBoard = null
                                    controller.clearFormError()
                                    showBoardSheet = true
                                },
                                onSelectBoard = { board ->
                                    selectRailSection(DesktopRailSection.Boards)
                                    controller.selectBoard(board.id)
                                },
                                onSelectFocus = { target ->
                                    selectRailSection(DesktopRailSection.Focus, target)
                                    if (target == FocusView.Insights) {
                                        controller.loadFocusStats(st.focusRangeDays)
                                    } else if (target == FocusView.History) {
                                        controller.loadFocusSessions(loadMore = false)
                                    }
                                },
                            )
                        }
                    }
                    if (showSettingsPage) {
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    SettingsScreen(
                        appVersion = appVersion,
                        userEmail = userEmail,
                        selectedLanguageTag = selectedLanguageTag,
                        onSelectLanguage = onSelectLanguage,
                        themeMode = themeMode,
                        onSelectThemeMode = onSelectThemeMode,
                        diagnosticsEnabled = diagnosticsEnabled,
                        onToggleDiagnostics = { enabled ->
                            ClientDiagnostics.setEnabled(enabled)
                            if (enabled) controller.flushClientDiagnostics()
                        },
                        accountPortalUrl = accountPortalUrl,
                        showLicenses = settingsLicensesOpen,
                        onShowLicensesChange = { settingsLicensesOpen = it },
                        onSendFeedback = { showFeedbackDialog = true },
                        onSignOut = onSignOut,
                        onExportData = { controller.exportData() },
                        onDeleteAccount = { controller.deleteAccount() },
                        keepInTrayEnabled = keepInTrayEnabled,
                        trayAvailable = trayAvailable,
                        onToggleKeepInTray = onToggleKeepInTray,
                        onNotificationsEnabledChanged = controller::onNotificationsConsentChanged,
                        onBack = {
                            settingsLicensesOpen = false
                            showSettingsPage = false
                        },
                        isOffline = st.isOffline,
                    )
                }
                    } else {
                        workspaceStateHolder.SaveableStateProvider("desktopWorkspace") {
                        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                AnimatedVisibility(
                    visible = showSearch && !showAgenda && st.viewState == WorkspaceViewState.Board,
                    enter = fadeIn(KntMotion.tweenSpec(KntMotion.modalMs, reducedMotion = reducedMotion)) +
                        expandVertically(KntMotion.tweenSpec(KntMotion.modalMs, reducedMotion = reducedMotion)),
                    exit = fadeOut(KntMotion.tweenSpec(KntMotion.modalMs, reducedMotion = reducedMotion)) +
                        shrinkVertically(KntMotion.tweenSpec(KntMotion.modalMs, reducedMotion = reducedMotion)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().background(c.surface).padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = st.filterQuery,
                            onValueChange = controller::setFilterQuery,
                            placeholder = { Text(stringResource(Res.string.ui_search_cards_placeholder)) },
                            singleLine = true,
                            leadingIcon = { Icon(painterResource(KntIcons.Search), contentDescription = null, modifier = Modifier.size(18.dp)) },
                            trailingIcon = {
                                if (st.filterQuery.isNotEmpty() || st.filterTagIds.isNotEmpty()) {
                                    IconButton(onClick = controller::clearFilters) {
                                        Icon(painterResource(KntIcons.Close), contentDescription = stringResource(Res.string.ui_clear_filters), modifier = Modifier.size(16.dp))
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(KntRadii.rMd),
                            colors = kntTextFieldColors(boardAccent),
                        )
                    }
                }

                if (st.isOffline) {
                    Surface(color = c.warningSoft, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(painterResource(KntIcons.WifiOff), contentDescription = null, tint = c.warningText, modifier = Modifier.size(16.dp))
                            Text(
                                stringResource(Res.string.offline_banner),
                                color = c.warningText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { controller.loadWorkspace(st.activeBoard?.id) }) {
                                Text(stringResource(Res.string.ui_retry), color = c.warningText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                val firstDue = st.dueReminders.firstOrNull()
                if (firstDue != null && !showAgenda && focusView == null && !showSettingsPage) {
                    Surface(
                        color = c.accentSoft,
                        border = BorderStroke(1.dp, boardAccent.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .clickable { controller.requestOpenCard(firstDue.boardId, firstDue.cardId) },
                        shape = RoundedCornerShape(KntRadii.rLg),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(painterResource(KntIcons.NotificationsActive), contentDescription = null, tint = boardAccent, modifier = Modifier.size(18.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    firstDue.cardTitle ?: stringResource(Res.string.ui_reminder_due_now),
                                    color = c.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    if (firstDue.repeatRule != ReminderRepeat.None) stringResource(Res.string.reminder_due_now_with_rule, repeatRuleLabel(firstDue.repeatRule))
                                    else stringResource(Res.string.ui_reminder_due_now),
                                    color = c.textSecondary,
                                    fontSize = 11.sp,
                                )
                            }
                            TextButton(onClick = { controller.snoozeReminder10m(firstDue.id) }) {
                                Text(stringResource(Res.string.reminder_snooze_10m), fontSize = 11.sp, color = c.accentText)
                            }
                            Button(
                                onClick = { controller.dismissReminder(firstDue.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = boardAccent, contentColor = onAccentColor(boardAccent)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(KntRadii.rMd),
                            ) {
                                Text(reminderDismissLabel(firstDue.repeatRule), fontSize = 11.sp)
                            }
                        }
                    }
                }

                if (st.focus.state != FocusState.Idle && focusView != FocusView.Session) {
                    val timerPillIconAccent = ensureAccentContrast(c.accent, c.surfaceAlt, 3f)
                    val timerPillTextAccent = ensureAccentContrast(c.accent, c.surfaceAlt, 4.5f)
                    Surface(
                        color = c.surfaceAlt,
                        border = BorderStroke(1.dp, c.accent.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(KntRadii.rPill),
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .fillMaxWidth()
                            .clickable {
                                controller.consumePendingOpenCard()
                                showAgenda = false
                                railSection = DesktopRailSection.Focus
                                focusView = FocusView.Session
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(painterResource(KntIcons.PlayArrow), contentDescription = null, tint = timerPillIconAccent, modifier = Modifier.size(16.dp))
                            Text(
                                FocusTimerMachine.formatMmSs(st.focus.remainingSeconds),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = c.accentText,
                                fontSize = 14.sp,
                            )
                            Text(
                                st.focus.cardTitle,
                                color = c.textPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (st.focus.state == FocusState.Completed) stringResource(Res.string.ui_completed_open) else stringResource(Res.string.ui_open_timer),
                                color = if (st.focus.state == FocusState.Completed) c.successText else timerPillTextAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                val activeFocusView = focusView
                if (showAgenda) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        AgendaView(
                            agenda = st.agenda,
                            loading = st.agendaLoading,
                            error = st.agendaError?.let { localizedUiMessage(it) },
                            boardAccent = c.accent,
                            readOnly = st.isReadOnly,
                            onRetry = { controller.loadAgenda(force = true) },
                            onOpenCard = { boardId, cardId ->
                                controller.requestOpenCard(boardId.takeIf { it.isNotEmpty() }, cardId, keepAgendaOpen = true)
                            },
                            onRescheduleToday = controller::rescheduleAgendaCardToToday,
                            onMoveToDone = { card, onSettled ->
                                scope.launch {
                                    if (!reducedMotion) delay(KntMotion.quickMs.toLong())
                                    controller.moveAgendaCardToDone(card, onSettled)
                                }
                            },
                            onSnoozeReminder = controller::snoozeReminder10m,
                            onDismissReminder = controller::dismissReminder,
                            onBackToBoard = {
                                controller.consumePendingOpenCard()
                                showAgenda = false
                            },
                            openingCard = st.pendingOpenCard?.let { p ->
                                p.keepAgendaOpen && !p.boardId.isNullOrEmpty() && st.activeBoard?.id != p.boardId
                            } == true,
                        )
                    }
                } else if (activeFocusView != null) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        val focusFilteredBoard = st.focusBoardFilterId?.let { id -> st.boards.firstOrNull { it.id == id } }
                        val focusAccent = c.accent
                        when (activeFocusView) {
                            FocusView.Session -> {
                                val options = remember(st.focusCards) {
                                    buildFocusCardOptionsFromItems(st.focusCards)
                                }
                                FocusSessionView(
                                    focus = st.focus,
                                    boardAccent = focusAccent,
                                    cards = options,
                                    focusCardsLoading = st.focusCardsLoading,
                                    focusCardsError = st.focusCardsError,
                                    onRetryCards = { controller.loadFocusCards(st.focusBoardFilterId) },
                                    focusCardsHasMore = st.focusCardsHasMore,
                                    focusCardsLoadingMore = st.focusCardsLoadingMore,
                                    onLoadMoreCards = { controller.loadFocusCards(st.focusBoardFilterId, loadMore = true) },
                                    boards = st.boards,
                                    selectedBoardFilterId = st.focusBoardFilterId,
                                    onSelectBoardFilter = controller::setFocusBoardFilter,
                                    preselectedCardId = focusPreselectCardId,
                                    preselectedMinutes = focusPreselectMinutes,
                                    panelCollapsed = !panelExpanded,
                                    onTogglePanel = { panelExpanded = !panelExpanded },
                                    onStartFocus = { cardId, title, secs ->
                                        focusPreselectCardId = null
                                        focusPreselectMinutes = null
                                        controller.startFocus(cardId, title, secs)
                                    },
                                    onPause = controller::pauseFocus,
                                    onResume = controller::resumeFocus,
                                    onExtend5m = { controller.extendFocus(300) },
                                    onFinish = controller::finishFocus,
                                    onDiscard = controller::resetFocus,
                                    onBackToBoard = { railSection = DesktopRailSection.Boards; focusView = null },
                                )
                            }
                            FocusView.Insights -> FocusInsightsView(
                                stats = st.focusStats,
                                loading = st.focusStatsLoading,
                                rangeDays = st.focusRangeDays,
                                boardAccent = focusAccent,
                                boardName = focusFilteredBoard?.name,
                                boards = st.boards,
                                selectedBoardFilterId = st.focusBoardFilterId,
                                onSelectBoardFilter = controller::setFocusBoardFilter,
                                onSelectRange = controller::setFocusRangeDays,
                                onJumpToCard = { bId, cardId ->
                                    railSection = DesktopRailSection.Boards
                                    focusView = null
                                    controller.requestOpenCard(bId ?: st.activeBoard?.id, cardId)
                                },
                            )
                            FocusView.History -> FocusHistoryView(
                                sessions = st.focusSessions,
                                sessionsLoading = st.focusSessionsLoading,
                                sessionsHasMore = st.focusSessionsHasMore,
                                boardAccent = focusAccent,
                                boardName = focusFilteredBoard?.name,
                                boards = st.boards,
                                selectedBoardFilterId = st.focusBoardFilterId,
                                onSelectBoardFilter = controller::setFocusBoardFilter,
                                readOnly = st.isReadOnly,
                                onLoadMoreSessions = { controller.loadFocusSessions(loadMore = true) },
                                onRepeatSession = { cardId, mins ->
                                    focusPreselectCardId = cardId
                                    focusPreselectMinutes = mins
                                    focusView = FocusView.Session
                                },
                                onDeleteSession = controller::deleteFocusSession,
                            )
                        }
                    }
                } else {
                when (st.viewState) {
                    WorkspaceViewState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = boardAccent)
                    }

                    WorkspaceViewState.Error -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(painterResource(KntIcons.ErrorOutline), contentDescription = null, tint = c.danger, modifier = Modifier.size(44.dp))
                            Text(stringResource(Res.string.ui_could_not_load_workspace), color = c.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text(st.errorMessage?.let { localizedUiMessage(it) }.orEmpty(), color = c.textSecondary, fontSize = 13.sp)
                            Button(
                                onClick = { controller.loadWorkspace() },
                                colors = ButtonDefaults.buttonColors(containerColor = boardAccent, contentColor = onAccentColor(boardAccent)),
                            ) {
                                Icon(painterResource(KntIcons.Refresh), contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(Res.string.ui_retry))
                            }
                        }
                    }

                    WorkspaceViewState.Empty -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            KntBrandMark(size = 52.dp)
                            Text(stringResource(Res.string.ui_welcome_to_vabotham), color = c.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(stringResource(Res.string.empty_workspace_body), color = c.textSecondary, fontSize = 13.sp)
                            Button(
                                onClick = {
                                    editingBoard = null
                                    controller.clearFormError()
                                    showBoardSheet = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = onAccentColor(c.accent)),
                                shape = RoundedCornerShape(KntRadii.rMd),
                            ) {
                                Icon(painterResource(KntIcons.Add), contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(Res.string.ui_create_your_first_board))
                            }
                        }
                    }

                    WorkspaceViewState.Board -> {
                        val sortedLanes = st.lanes.sortedBy { it.position }
                        val canScrollBoardLeft by remember { derivedStateOf { boardScrollState.value > 0 } }
                        val canScrollBoardRight by remember {
                            derivedStateOf {
                                val max = boardScrollState.maxValue
                                max in 1 until Int.MAX_VALUE && boardScrollState.value < max
                            }
                        }
                        val boardContentEdgeMask = if (canScrollBoardLeft || canScrollBoardRight) {
                            Modifier
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    val fadeFraction = (34.dp.toPx() / size.width.coerceAtLeast(1f)).coerceIn(0f, 0.5f)
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            0f to if (canScrollBoardLeft) Color.Transparent else Color.Black,
                                            fadeFraction to Color.Black,
                                            1f - fadeFraction to Color.Black,
                                            1f to if (canScrollBoardRight) Color.Transparent else Color.Black,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                        } else {
                            Modifier
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .onGloballyPositioned { boardViewportBounds = it.boundsInRoot() },
                        ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .kntHorizontalScrollbar(boardScrollState)
                                .then(boardContentEdgeMask)
                                .horizontalScroll(boardScrollState)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            sortedLanes.forEachIndexed { laneIndex, lane ->
                                key(lane.id) {
                                    val lAccent = parseHexColor(lane.accentColor, boardAccent)
                                    val allLaneCards = st.cards
                                        .filter { it.card.laneId == lane.id && !it.card.isTemplate }
                                        .sortedBy { it.card.position }
                                    val laneCards = allLaneCards
                                        .filter { Validation.cardMatchesFilter(it, queryLower, st.filterTagIds) }
                                    val wipLimit = lane.wipLimit
                                    val overWip = wipLimit != null && allLaneCards.size > wipLimit
                                    val isCardDropLane = dragState.cardTarget?.laneId == lane.id && dragState.draggingCard != null
                                    val isLaneDropTarget = dragState.laneTargetId == lane.id && dragState.draggingLane != null
                                    if (lane.isCollapsed) {
                                        Box(
                                            modifier = Modifier
                                                .width(56.dp)
                                                .fillMaxHeight()
                                                .onGloballyPositioned { laneBounds[lane.id] = it.boundsInRoot() },
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(KntRadii.panel),
                                                color = c.laneBg,
                                                border = BorderStroke(1.dp, c.borderSubtle),
                                                modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp).clickable {
                                                    controller.setLaneCollapsed(lane.id, false)
                                                },
                                            ) {
                                                Column(
                                                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    if (lanePrefixVisible(lane.prefixMode)) {
                                                        LanePrefixIcon(lane.prefixMode, lane.iconKind, lane.iconValue, lAccent, iconSize = 14.dp)
                                                    }
                                                    Text(lane.name.take(1).uppercase(), color = c.textPrimary, fontWeight = FontWeight.Bold)
                                                    Text("${allLaneCards.size}", color = c.textMuted, fontSize = 11.sp)
                                                    Icon(painterResource(KntIcons.Menu), contentDescription = stringResource(Res.string.ui_expand_lane), tint = c.textMuted, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .width(300.dp)
                                                .fillMaxHeight()
                                                .onGloballyPositioned { laneBounds[lane.id] = it.boundsInRoot() },
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(KntRadii.panel),
                                                color = if (isCardDropLane && lane.isDone) c.doneCardBg else c.laneBg,
                                                border = BorderStroke(
                                                    if (isCardDropLane || isLaneDropTarget) 1.5.dp else 1.dp,
                                                    when {
                                                        isCardDropLane && lane.isDone -> c.success
                                                        isCardDropLane || isLaneDropTarget -> boardAccent
                                                        lane.isDone -> c.doneCardBorder
                                                        else -> c.borderSubtle
                                                    },
                                                ),
                                                modifier = Modifier.fillMaxWidth().animateContentSize(
                                                    animationSpec = KntMotion.tweenSpec<IntSize>(
                                                        KntMotion.modalMs,
                                                        reducedMotion = reducedMotion,
                                                    ),
                                                ),
                                            ) {
                                                Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(24.dp)
                                                                .onGloballyPositioned { laneHandleBounds[lane.id] = it.boundsInRoot() }
                                                                .pointerInput(lane.id) {
                                                                    detectDragGestures(
                                                                        onDragStart = { offset -> startLaneDrag(lane, offset) },
                                                                        onDrag = { change, dragAmount ->
                                                                            change.consume()
                                                                            updateLaneDrag(dragAmount)
                                                                        },
                                                                        onDragEnd = { endLaneDrag() },
                                                                        onDragCancel = { cancelLaneDrag() },
                                                                    )
                                                                },
                                                            contentAlignment = Alignment.Center,
                                                        ) {
                                                            Icon(
                                                                painterResource(KntIcons.DragIndicator),
                                                                contentDescription = stringResource(Res.string.ui_drag_to_reorder_lane),
                                                                tint = if (isLaneDropTarget) boardAccent else c.textMuted,
                                                                modifier = Modifier.size(16.dp),
                                                            )
                                                        }
                                                        Spacer(Modifier.width(4.dp))
                                                        if (lanePrefixVisible(lane.prefixMode)) {
                                                            LanePrefixIcon(
                                                                lane.prefixMode,
                                                                lane.iconKind,
                                                                lane.iconValue,
                                                                if (lane.isDone) c.success else lAccent,
                                                                iconSize = 16.dp,
                                                            )
                                                            Spacer(Modifier.width(7.dp))
                                                        } else if (lane.isDone) {
                                                            Icon(
                                                                painterResource(KntIcons.CheckCircle),
                                                                contentDescription = stringResource(Res.string.ui_done),
                                                                tint = c.success,
                                                                modifier = Modifier.size(16.dp),
                                                            )
                                                            Spacer(Modifier.width(7.dp))
                                                        }
                                                        Text(
                                                            lane.name,
                                                            color = if (lane.isDone) c.successText else c.textPrimary,
                                                            fontWeight = FontWeight.SemiBold,
                                                            fontSize = 14.sp,
                                                            modifier = Modifier.weight(1f),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        if (lane.isDone && lanePrefixVisible(lane.prefixMode) && lane.iconValue != "check-circle") {
                                                            Icon(
                                                                painterResource(KntIcons.CheckCircle),
                                                                contentDescription = stringResource(Res.string.ui_done),
                                                                tint = c.success,
                                                                modifier = Modifier.padding(end = 6.dp).size(14.dp),
                                                            )
                                                        }
                                                        Surface(
                                                            shape = RoundedCornerShape(KntRadii.rPill),
                                                            color = if (overWip) c.dangerSoft else c.surfaceAlt,
                                                        ) {
                                                            Text(
                                                                wipLimit?.let { "${allLaneCards.size}/$it" } ?: "${allLaneCards.size}",
                                                                fontSize = 10.sp,
                                                                fontFamily = FontFamily.Monospace,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = if (overWip) c.dangerText else c.textMuted,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                            )
                                                        }
                                                        var laneMenuOpen by remember(lane.id) { mutableStateOf(false) }
                                                        Box {
                                                            IconButton(onClick = { laneMenuOpen = true }, modifier = Modifier.size(28.dp)) {
                                                                Icon(
                                                                    painterResource(KntIcons.MoreVert),
                                                                    contentDescription = stringResource(Res.string.ui_lane_options),
                                                                    tint = c.textMuted,
                                                                    modifier = Modifier.size(16.dp),
                                                                )
                                                            }
                                                            DropdownMenu(
                                                                expanded = laneMenuOpen,
                                                                onDismissRequest = { laneMenuOpen = false },
                                                                containerColor = c.surface,
                                                            ) {
                                                                ScrollableDropdownContent {
                                                                    DropdownMenuItem(
                                                                        text = { Text(stringResource(Res.string.ui_edit_lane), color = c.textPrimary) },
                                                                        leadingIcon = { Icon(painterResource(KntIcons.Edit), contentDescription = null, tint = c.textSecondary) },
                                                                        onClick = {
                                                                            laneMenuOpen = false
                                                                            editingLane = lane
                                                                            controller.clearFormError()
                                                                            showLaneSheet = true
                                                                        },
                                                                    )
                                                                    DropdownMenuItem(
                                                                        text = { Text(stringResource(Res.string.ui_move_left), color = c.textPrimary) },
                                                                        enabled = laneIndex > 0,
                                                                        onClick = {
                                                                            laneMenuOpen = false
                                                                            controller.moveLane(lane.id, true)
                                                                        },
                                                                    )
                                                                    DropdownMenuItem(
                                                                        text = { Text(stringResource(Res.string.ui_move_right), color = c.textPrimary) },
                                                                        enabled = laneIndex < sortedLanes.lastIndex,
                                                                        onClick = {
                                                                            laneMenuOpen = false
                                                                            controller.moveLane(lane.id, false)
                                                                        },
                                                                    )
                                                                    DropdownMenuItem(
                                                                        text = { Text(stringResource(Res.string.ui_collapse_lane), color = c.textPrimary) },
                                                                        leadingIcon = { Icon(painterResource(KntIcons.Menu), contentDescription = null, tint = c.textSecondary) },
                                                                        onClick = {
                                                                            laneMenuOpen = false
                                                                            controller.setLaneCollapsed(lane.id, true)
                                                                        },
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                    if (overWip) {
                                                        Text(
                                                            stringResource(Res.string.ui_over_card_limit),
                                                            color = c.dangerText,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                                        )
                                                    }
                                                    if (laneCards.isNotEmpty()) {
                                                        Spacer(Modifier.height(6.dp))
                                                        val laneScrollState = rememberScrollState()
                                                        Column(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .weight(1f, fill = false)
                                                                .kntVerticalScrollbar(laneScrollState)
                                                                .verticalScroll(laneScrollState)
                                                                .padding(end = if (laneScrollState.maxValue > 0 && laneScrollState.maxValue < Int.MAX_VALUE) 8.dp else 0.dp),
                                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                                        ) {
                                                            laneCards.forEach { cv ->
                                                                key(cv.card.id) {
                                                                val showAbove = dragState.draggingCard != null &&
                                                                    dragState.cardTarget?.laneId == lane.id &&
                                                                    dragState.cardTarget?.afterId == cv.card.id
                                                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                                    if (showAbove) {
                                                                        Box(
                                                                            Modifier
                                                                                .fillMaxWidth()
                                                                                .height(3.dp)
                                                                                .clip(RoundedCornerShape(KntRadii.rPill))
                                                                                .background(boardAccent),
                                                                        )
                                                                    }
                                                                    DesktopTaskCard(
                                                                        cv = cv,
                                                                        tagMap = tagMap,
                                                                        reminderCount = reminderCounts[cv.card.id] ?: 0,
                                                                        isDoneLane = lane.isDone,
                                                                        isDragging = dragState.draggingCard?.cardId == cv.card.id,
                                                                        onClick = {
                                                                            editingCardId = cv.card.id
                                                                            newCardLaneId = lane.id
                                                                            controller.clearFormError()
                                                                            controller.loadCardReminders(cv.card.id)
                                                                            showCardSheet = true
                                                                        },
                                                                        onMove = { showMoveCardId = cv.card.id },
                                                                        onComplete = { completeCard(cv.card.id) },
                                                                        readOnly = st.isReadOnly,
                                                                        onDuplicate = { duplicateSourceCard = cv },
                                                                        onArchive = { controller.setCardArchived(cv.card.id, true) },
                                                                        onDelete = { controller.deleteCard(cv.card.id) },
                                                                        onBoundsChanged = { cardBounds[cv.card.id] = it },
                                                                        onDragStart = { offset -> startCardDrag(cv, offset) },
                                                                        onDrag = { amount -> updateCardDrag(amount) },
                                                                        onDragEnd = { endCardDrag() },
                                                                        onDragCancel = { cancelCardDrag() },
                                                                        arrivalToken = if (arrivalFeedback?.cardId == cv.card.id) arrivalFeedback?.token ?: 0 else 0,
                                                                        arrivalCompleted = arrivalFeedback?.cardId == cv.card.id && arrivalFeedback?.completed == true,
                                                                        onArrivalFinished = { token ->
                                                                            if (arrivalFeedback?.token == token) arrivalFeedback = null
                                                                        },
                                                                    )
                                                                }
                                                                }
                                                            }
                                                        }
                                                    }
                                                    val appendLine = dragState.draggingCard != null &&
                                                        dragState.cardTarget?.laneId == lane.id &&
                                                        dragState.cardTarget?.afterId == null
                                                    Spacer(Modifier.height(6.dp))
                                                    if (appendLine) {
                                                        Box(
                                                            Modifier
                                                                .fillMaxWidth()
                                                                .height(3.dp)
                                                                .clip(RoundedCornerShape(KntRadii.rPill))
                                                                .background(boardAccent),
                                                        )
                                                        Spacer(Modifier.height(4.dp))
                                                    }
                                                    OutlinedButton(
                                                        onClick = {
                                                            editingCardId = null
                                                            newCardLaneId = lane.id
                                                            controller.clearFormError()
                                                            controller.clearCardReminders()
                                                            showCardSheet = true
                                                        },
                                                        border = BorderStroke(1.dp, c.border),
                                                        shape = RoundedCornerShape(KntRadii.rMd),
                                                        modifier = Modifier.fillMaxWidth(),
                                                    ) {
                                                        Icon(painterResource(KntIcons.Add), contentDescription = null, modifier = Modifier.size(16.dp), tint = boardAccent)
                                                        Spacer(Modifier.width(4.dp))
                                                        Text(stringResource(Res.string.ui_add_card), color = c.textPrimary, fontSize = 12.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(KntRadii.rLg),
                                color = c.surface.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, c.borderSubtle),
                                modifier = Modifier.width(160.dp).clickable {
                                    editingLane = null
                                    controller.clearFormError()
                                    showLaneSheet = true
                                },
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(painterResource(KntIcons.Add), contentDescription = null, tint = boardAccent, modifier = Modifier.size(18.dp))
                                    Text(stringResource(Res.string.ui_add_lane_button), color = c.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .drawWithContent {
                                    val maxScroll = boardScrollState.maxValue
                                    if (maxScroll > 0 && maxScroll < Int.MAX_VALUE && size.width > 0f) {
                                        val margin = 14.dp.toPx()
                                        val barHeight = 3.dp.toPx()
                                        val trackWidth = (size.width - margin * 2f).coerceAtLeast(1f)
                                        val fraction = boardScrollState.value.toFloat() / maxScroll.toFloat()
                                        val viewportFraction = size.width / (size.width + maxScroll.toFloat())
                                        val thumbWidth = (trackWidth * viewportFraction).coerceAtLeast(44.dp.toPx())
                                        val thumbLeft = margin + (trackWidth - thumbWidth) * fraction.coerceIn(0f, 1f)
                                        val top = size.height - barHeight - 4.dp.toPx()
                                        val radius = CornerRadius(barHeight / 2f, barHeight / 2f)
                                        drawRoundRect(
                                            color = c.borderSubtle.copy(alpha = 0.55f),
                                            topLeft = Offset(margin, top),
                                            size = Size(trackWidth, barHeight),
                                            cornerRadius = radius,
                                        )
                                        drawRoundRect(
                                            color = c.textMuted.copy(alpha = 0.45f),
                                            topLeft = Offset(thumbLeft, top),
                                            size = Size(thumbWidth, barHeight),
                                            cornerRadius = radius,
                                        )
                                    }
                                },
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
                        }

        // Floating drag proxies
        val draggingCard = dragState.draggingCard
        if (draggingCard != null) {
            val x = draggingCard.pointerRoot.x - draggingCard.grabOffset.x
            val y = draggingCard.pointerRoot.y - draggingCard.grabOffset.y
            val proxyWidth = if (draggingCard.widthPx > 0f) {
                with(density) { draggingCard.widthPx.toDp() }
            } else {
                278.dp
            }
            Surface(
                shape = RoundedCornerShape(KntRadii.rLg),
                color = c.cardBg,
                border = BorderStroke(1.dp, boardAccent),
                shadowElevation = 12.dp,
                modifier = Modifier
                    .zIndex(30f)
                    .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                    .width(proxyWidth)
                    .graphicsLayer {
                        rotationZ = 1.5f
                        alpha = 0.96f
                    },
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        draggingCard.title,
                        color = c.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(stringResource(Res.string.ui_drop_in_a_lane), color = c.textMuted, fontSize = 11.sp)
                }
            }
        }
        val draggingLane = dragState.draggingLane
        if (draggingLane != null) {
            val x = draggingLane.pointerRoot.x - draggingLane.grabOffset.x
            val y = draggingLane.pointerRoot.y - draggingLane.grabOffset.y
            Surface(
                shape = RoundedCornerShape(KntRadii.rMd),
                color = c.surface,
                border = BorderStroke(1.dp, boardAccent),
                shadowElevation = 10.dp,
                modifier = Modifier
                    .zIndex(30f)
                    .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                    .widthIn(min = 140.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(painterResource(KntIcons.DragIndicator), contentDescription = null, tint = boardAccent, modifier = Modifier.size(16.dp))
                    Text(draggingLane.name, color = c.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Toast pill
        val toast = st.toast
        if (toast != null) {
            val toastBg = if (toast.isError) c.danger else if (c.dark) Color(0xFF1E2230) else Color(0xFF111827)
            val toastFg = onAccentColor(toastBg)
            val toastActionFg = if (toast.isError) toastFg else Color(0xFFA5B4FC)
            Surface(
                shape = RoundedCornerShape(KntRadii.rPill),
                color = toastBg,
                shadowElevation = 6.dp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        localizedUiMessage(toast.message),
                        color = toastFg,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (toast.canUndo) {
                        Text(
                            stringResource(Res.string.ui_undo),
                            color = toastActionFg,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.clickable {
                                controller.dismissToast()
                                controller.undo()
                            },
                        )
                    }
                    if (toast.canRedo) {
                        Text(
                            stringResource(Res.string.ui_redo),
                            color = toastActionFg,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.clickable {
                                controller.dismissToast()
                                controller.redo()
                            },
                        )
                    }
                    IconButton(onClick = { controller.dismissToast() }, modifier = Modifier.size(24.dp)) {
                        Icon(painterResource(KntIcons.Close), contentDescription = stringResource(Res.string.ui_dismiss), tint = toastFg.copy(alpha = 0.8f), modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        // Archive drawer (340dp right slide-over)
        if (showArchiveDrawer) {
            Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable { showArchiveDrawer = false }) {
                Surface(
                    color = c.surface,
                    modifier = Modifier.align(Alignment.CenterEnd).width(340.dp).fillMaxHeight().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                ) {
                    Column(modifier = Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(Res.string.ui_archived_cards_title), color = c.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                            IconButton(onClick = { showArchiveDrawer = false }) {
                                Icon(painterResource(KntIcons.Close), contentDescription = stringResource(Res.string.ui_close_archive), tint = c.textSecondary)
                            }
                        }
                        if (st.archivedCards.isEmpty() && !st.archivedLoading) {
                            Text(stringResource(Res.string.ui_no_archived_cards_on_this_board), color = c.textMuted, fontSize = 13.sp)
                        } else {
                            val archiveListState = rememberLazyListState()
                            LazyColumn(
                                state = archiveListState,
                                modifier = Modifier.weight(1f).kntVerticalScrollbar(archiveListState),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(st.archivedCards, key = { it.card.id }) { cv ->
                                    Surface(
                                        shape = RoundedCornerShape(KntRadii.rMd),
                                        color = c.surfaceAlt,
                                        border = BorderStroke(1.dp, c.border),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(cv.card.title, color = c.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            IconButton(
                                                enabled = !st.isReadOnly,
                                                onClick = { controller.setCardArchived(cv.card.id, false) },
                                            ) {
                                                Icon(painterResource(KntIcons.Restore), contentDescription = stringResource(Res.string.ui_restore), tint = c.successText)
                                            }
                                            IconButton(
                                                enabled = !st.isReadOnly,
                                                onClick = { controller.deleteCard(cv.card.id) },
                                            ) {
                                                Icon(painterResource(KntIcons.DeleteOutline), contentDescription = stringResource(Res.string.ui_delete), tint = c.dangerText)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (st.archivedHasMore) {
                            OutlinedButton(
                                enabled = !st.archivedLoading,
                                onClick = { controller.loadMoreArchivedCards() },
                                border = BorderStroke(1.dp, c.border),
                                shape = RoundedCornerShape(KntRadii.rMd),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (st.archivedLoading) stringResource(Res.string.ui_loading) else stringResource(Res.string.ui_load_more), color = c.textPrimary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // Quick Switcher (Ctrl+K)
        if (showQuickSwitcher) {
            val q = quickQuery.trim().lowercase()
            val matchingBoards = st.boards.filter { q.isEmpty() || it.name.lowercase().contains(q) }
            val actions: List<Triple<String, DrawableResource, () -> Unit>> = listOf(
                Triple(stringResource(Res.string.ui_new_board), KntIcons.Add) { showQuickSwitcher = false; editingBoard = null; controller.clearFormError(); showBoardSheet = true },
                Triple(stringResource(Res.string.ui_new_card), KntIcons.Add) {
                    showQuickSwitcher = false
                    st.lanes.firstOrNull()?.let { lane ->
                        editingCardId = null; newCardLaneId = lane.id; controller.clearFormError(); controller.clearCardReminders(); showCardSheet = true
                    }
                    Unit
                },
                Triple(stringResource(Res.string.ui_search_cards), KntIcons.Search) { showQuickSwitcher = false; showSearch = true },
                Triple(stringResource(Res.string.ui_filter_by_tags), KntIcons.Tag) { showQuickSwitcher = false; showTagDialog = true },
                Triple(stringResource(Res.string.ui_reminders), KntIcons.Notifications) { showQuickSwitcher = false; controller.refreshReminders(); showRemindersDialog = true },
                Triple(stringResource(Res.string.ui_archived_cards), KntIcons.Archive) { showQuickSwitcher = false; st.activeBoard?.id?.let { controller.loadArchivedCards() }; showArchiveDrawer = true },
                Triple(if (isDark) stringResource(Res.string.ui_light_mode) else stringResource(Res.string.ui_dark_mode), if (isDark) KntIcons.LightMode else KntIcons.DarkMode) { showQuickSwitcher = false; onToggleTheme() },
                Triple(stringResource(Res.string.ui_sign_out), KntIcons.Close) { showQuickSwitcher = false; onSignOut() },
            ).filter { q.isEmpty() || it.first.lowercase().contains(q) }
            val rows = buildList {
                if (matchingBoards.isNotEmpty()) {
                    add(QuickSwitcherRow(label = stringResource(Res.string.nav_boards_section), header = true))
                    matchingBoards.forEachIndexed { index, board ->
                        add(
                            QuickSwitcherRow(
                                label = board.name,
                                board = board,
                                selectableIndex = index,
                                onClick = {
                                    showQuickSwitcher = false
                                    selectRailSection(DesktopRailSection.Boards)
                                    controller.selectBoard(board.id)
                                },
                            ),
                        )
                    }
                }
                if (actions.isNotEmpty()) {
                    add(QuickSwitcherRow(label = stringResource(Res.string.ui_actions), header = true))
                    actions.forEachIndexed { index, (label, icon, action) ->
                        add(
                            QuickSwitcherRow(
                                label = label,
                                icon = icon,
                                selectableIndex = matchingBoards.size + index,
                                onClick = {
                                    showQuickSwitcher = false
                                    action()
                                },
                            ),
                        )
                    }
                }
            }
            val selectableCount = matchingBoards.size + actions.size
            val invokeSelected: () -> Unit = {
                val row = rows.firstOrNull { !it.header && it.selectableIndex == quickSelected }
                if (row != null) row.onClick?.invoke()
            }
            val quickRowKey = rows.joinToString("|") { "${it.label}:${it.selectableIndex}" }
            LaunchedEffect(quickSelected, selectableCount, quickQuery, quickRowKey) {
                if (quickSelected >= selectableCount) quickSelected = (selectableCount - 1).coerceAtLeast(0)
                val rowIndex = rows.indexOfFirst { !it.header && it.selectableIndex == quickSelected }
                if (rowIndex >= 0) {
                    if (reducedMotion) quickListState.scrollToItem(rowIndex) else quickListState.animateScrollToItem(rowIndex)
                }
            }
            Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable { showQuickSwitcher = false }, contentAlignment = Alignment.TopCenter) {
                Surface(
                    color = c.surface,
                    shape = RoundedCornerShape(KntRadii.rLg),
                    border = BorderStroke(1.dp, c.border),
                    modifier = Modifier.padding(top = 80.dp).width(520.dp).clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = quickQuery,
                            onValueChange = {
                                quickQuery = it
                                quickSelected = 0
                            },
                            placeholder = { Text(stringResource(Res.string.ui_jump_to_a_board_or_run_an_action)) },
                            singleLine = true,
                            leadingIcon = { Icon(painterResource(KntIcons.Search), contentDescription = null, modifier = Modifier.size(18.dp)) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(quickFocus)
                                .onPreviewKeyEvent { event ->
                                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (event.key) {
                                        Key.DirectionDown -> {
                                            if (selectableCount > 0) quickSelected = (quickSelected + 1) % selectableCount
                                            true
                                        }
                                        Key.DirectionUp -> {
                                            if (selectableCount > 0) quickSelected = (quickSelected - 1 + selectableCount) % selectableCount
                                            true
                                        }
                                        Key.Enter -> {
                                            invokeSelected()
                                            true
                                        }
                                        Key.Escape -> {
                                            showQuickSwitcher = false
                                            true
                                        }
                                        else -> false
                                    }
                                },
                            shape = RoundedCornerShape(KntRadii.rMd),
                            colors = kntTextFieldColors(boardAccent),
                        )
                        if (rows.isEmpty()) {
                            Text(stringResource(Res.string.ui_no_matching_boards_or_actions), color = c.textMuted, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
                        } else {
                            LazyColumn(
                                state = quickListState,
                                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).kntVerticalScrollbar(quickListState),
                            ) {
                                itemsIndexed(rows) { _, row ->
                                    if (row.header) {
                                        Text(
                                            row.label,
                                            color = c.textMuted,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    } else {
                                        val selected = row.selectableIndex == quickSelected
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(KntRadii.rMd))
                                                .background(if (selected) c.accentSoft else Color.Transparent)
                                                .clickable { row.onClick?.invoke() }
                                                .padding(horizontal = 10.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            if (row.board != null) {
                                                LanePrefixIcon(
                                                    row.board.prefixMode,
                                                    row.board.iconKind,
                                                    row.board.iconValue,
                                                    parseHexColor(row.board.themeAccent, c.accent),
                                                    iconSize = 16.dp,
                                                )
                                            } else if (row.icon != null) {
                                                Icon(painterResource(row.icon), contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(16.dp))
                                            }
                                            Text(row.label, color = c.textPrimary, fontSize = 13.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Move card dialog
        val moving = showMoveCardId?.let { id -> st.cards.firstOrNull { it.card.id == id } }
        if (moving != null) {
            val laneCards = st.cards.filter { it.card.laneId == moving.card.laneId && !it.card.isTemplate }.sortedBy { it.card.position }
            val idx = laneCards.indexOfFirst { it.card.id == moving.card.id }
            AlertDialog(
                onDismissRequest = { showMoveCardId = null },
                containerColor = c.surface,
                title = { Text(stringResource(Res.string.move_card_named, moving.card.title), color = c.textPrimary) },
                text = {
                    val moveScrollState = rememberScrollState()
                    Column(
                        modifier = Modifier.kntVerticalScrollbar(moveScrollState).verticalScroll(moveScrollState),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = idx > 0,
                                onClick = {
                                    val beforeId = if (idx >= 2) laneCards[idx - 2].card.id else null
                                    val afterId = laneCards[idx - 1].card.id
                                    controller.moveCard(moving.card.id, moving.card.laneId, beforeId, afterId)
                                    showMoveCardId = null
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(painterResource(KntIcons.ArrowUpward), contentDescription = null, modifier = Modifier.size(15.dp))
                                Text(stringResource(Res.string.ui_up))
                            }
                            OutlinedButton(
                                enabled = idx >= 0 && idx < laneCards.lastIndex,
                                onClick = {
                                    val beforeId = laneCards[idx + 1].card.id
                                    val afterId = if (idx + 2 < laneCards.size) laneCards[idx + 2].card.id else null
                                    controller.moveCard(moving.card.id, moving.card.laneId, beforeId, afterId)
                                    showMoveCardId = null
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(painterResource(KntIcons.ArrowDownward), contentDescription = null, modifier = Modifier.size(15.dp))
                                Text(stringResource(Res.string.ui_down))
                            }
                        }
                        HorizontalDivider(color = c.borderSubtle)
                        Text(stringResource(Res.string.ui_move_to_lane), color = c.textMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        st.lanes.filterNot { it.id == moving.card.laneId }.forEach { dest ->
                            val tailId = st.cards.filter { it.card.laneId == dest.id && !it.card.isTemplate }.maxByOrNull { it.card.position }?.card?.id
                            Surface(
                                shape = RoundedCornerShape(KntRadii.rMd),
                                color = c.surfaceAlt,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    moveTaskWithFeedback(moving.card.id, dest.id, tailId, null, completed = dest.isDone)
                                    showMoveCardId = null
                                },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(Modifier.size(9.dp).clip(CircleShape).background(parseHexColor(dest.accentColor, boardAccent)))
                                    Spacer(Modifier.width(8.dp))
                                    Text(dest.name, color = c.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                    Icon(painterResource(KntIcons.ArrowForward), contentDescription = null, tint = c.textMuted, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { showMoveCardId = null }) { Text(stringResource(Res.string.ui_close), color = c.textSecondary) } },
            )
        }

        // Tag filter/manage dialog
        if (showTagDialog) {
            var newName by remember { mutableStateOf("") }
            var newColor by remember { mutableStateOf(KntAccentPresets[2].hex) }
            var tagLocalError by remember { mutableStateOf<String?>(null) }
            val emptyTagNameMsg = stringResource(Res.string.ui_tag_name_cannot_be_empty)
            val activeTagError = tagLocalError ?: tagErrorText
            AlertDialog(
                onDismissRequest = { showTagDialog = false },
                containerColor = c.surface,
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.ui_filter_by_tags_title), color = c.textPrimary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (st.filterTagIds.isNotEmpty()) TextButton(onClick = controller::clearFilters) { Text(stringResource(Res.string.ui_clear), color = boardAccent) }
                    }
                },
                text = {
                    val tagDialogScrollState = rememberScrollState()
                    Column(
                        modifier = Modifier.kntVerticalScrollbar(tagDialogScrollState).verticalScroll(tagDialogScrollState),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (st.tags.isEmpty()) {
                            Text(stringResource(Res.string.ui_no_tags_on_this_board_yet), color = c.textMuted, fontSize = 13.sp)
                        } else {
                            st.tags.forEach { tag ->
                                val active = tag.id in st.filterTagIds
                                val tCol = parseHexColor(tag.color, boardAccent)
                                Surface(
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    color = if (active) tCol.copy(alpha = if (c.dark) 0.24f else 0.14f) else c.surfaceAlt,
                                    border = BorderStroke(1.dp, if (active) tCol else c.border),
                                    modifier = Modifier.fillMaxWidth().clickable { controller.toggleFilterTag(tag.id) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(Modifier.size(10.dp).clip(CircleShape).background(tCol))
                                        Spacer(Modifier.width(8.dp))
                                        Text(tag.name, color = c.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                        IconButton(onClick = { controller.deleteTag(tag.id) }, modifier = Modifier.size(28.dp)) {
                                            Icon(painterResource(KntIcons.DeleteOutline), contentDescription = stringResource(Res.string.ui_delete_tag), tint = c.textMuted, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = c.borderSubtle)
                        Text(stringResource(Res.string.ui_create_tag), color = c.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newName,
                                onValueChange = {
                                    newName = it
                                    tagLocalError = null
                                    controller.clearTagError()
                                },
                                placeholder = { Text(stringResource(Res.string.ui_tag_name)) },
                                singleLine = true,
                                isError = activeTagError != null,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(KntRadii.rMd),
                                colors = kntTextFieldColors(boardAccent, isError = activeTagError != null),
                            )
                            Button(
                                onClick = {
                                    val trimmed = newName.trim()
                                    if (trimmed.isEmpty()) {
                                        tagLocalError = emptyTagNameMsg
                                    } else {
                                        tagLocalError = null
                                        controller.createTag(trimmed, newColor) { newName = "" }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = boardAccent, contentColor = onAccentColor(boardAccent)),
                            ) { Text(stringResource(Res.string.ui_add)) }
                        }
                        if (activeTagError != null) InlineErrorRow(activeTagError)
                        AccentSwatchPicker(selectedHex = newColor, onSelect = { newColor = it ?: KntAccentPresets[2].hex })
                    }
                },
                confirmButton = { TextButton(onClick = { showTagDialog = false }) { Text(stringResource(Res.string.ui_done), color = boardAccent) } },
            )
        }

        // Reminders dialog
        if (showRemindersDialog) {
            AlertDialog(
                onDismissRequest = { showRemindersDialog = false },
                containerColor = c.surface,
                title = { Text(stringResource(Res.string.ui_reminders), color = c.textPrimary, fontWeight = FontWeight.Bold) },
                text = {
                    val remDialogScrollState = rememberScrollState()
                    Column(
                        modifier = Modifier.kntVerticalScrollbar(remDialogScrollState).verticalScroll(remDialogScrollState),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (st.reminders.isEmpty()) {
                            Text(stringResource(Res.string.ui_no_active_reminders), color = c.textMuted, fontSize = 13.sp)
                        } else {
                            st.reminders.forEach { r ->
                                val due = UtcTime.isReminderDue(r)
                                Surface(
                                    shape = RoundedCornerShape(KntRadii.rLg),
                                    color = if (due) c.accentSoft else c.surfaceAlt,
                                    border = BorderStroke(1.dp, if (due) boardAccent else c.border),
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                r.cardTitle ?: stringResource(Res.string.ui_task_reminder),
                                                color = c.textPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (due) {
                                                Surface(shape = RoundedCornerShape(KntRadii.rPill), color = c.dangerSoft) {
                                                    Text(
                                                        stringResource(Res.string.ui_due_now),
                                                        color = c.dangerText,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                            IconButton(onClick = { controller.deleteReminder(r.id) }, modifier = Modifier.size(KntSizes.compactTouchTarget)) {
                                                Icon(painterResource(KntIcons.DeleteOutline), contentDescription = stringResource(Res.string.ui_delete_reminder), tint = c.textMuted, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(formatLocalDateTimeAmPm(r.snoozedUntil ?: r.triggerAt), color = c.textSecondary, fontSize = 12.sp)
                                            if (r.repeatRule != ReminderRepeat.None) {
                                                Icon(painterResource(KntIcons.Repeat), contentDescription = null, tint = boardAccent, modifier = Modifier.size(13.dp))
                                            }
                                            Text(repeatRuleLabel(r.repeatRule), color = c.accentText, fontSize = 11.sp)
                                        }
                                        if (due || r.repeatRule != ReminderRepeat.None) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                if (due) {
                                                    TextButton(onClick = { controller.snoozeReminder10m(r.id) }) { Text(stringResource(Res.string.ui_10_min), fontSize = 12.sp) }
                                                }
                                                if (due || r.repeatRule != ReminderRepeat.None) {
                                                    TextButton(onClick = { controller.dismissReminder(r.id) }) {
                                                        Text(reminderDismissLabel(r.repeatRule), fontSize = 12.sp, color = boardAccent)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showRemindersDialog = false }) { Text(stringResource(Res.string.ui_close), color = boardAccent) } },
            )
        }

        // Board / Lane / Card forms (shared sheets)
        if (showBoardSheet) {
            BoardFormSheet(
                editing = editingBoard,
                isSaving = st.isSaving,
                serverError = formErrorText,
                onClearError = controller::clearFormError,
                onSave = { name, tpl, accent, includeSampleCards, prefixMode, iconKind, iconValue, backgroundPreset, description ->
                    val target = editingBoard
                    if (target == null) {
                        controller.createBoard(name, tpl, accent, includeSampleCards, prefixMode, iconKind, iconValue, backgroundPreset, description) { showBoardSheet = false }
                    } else {
                        controller.updateBoard(target.id, name, accent, prefixMode, iconKind, iconValue, backgroundPreset, description) { showBoardSheet = false }
                    }
                },
                onImportTrello = { name, accent, includeArchived, trelloJson, prefixMode, iconKind, iconValue, description, backgroundPreset ->
                    controller.importTrelloBoard(name, accent, includeArchived, trelloJson, prefixMode, iconKind, iconValue, description, backgroundPreset) { showBoardSheet = false }
                },
                onDelete = { b -> controller.deleteBoard(b.id) { showBoardSheet = false } },
                onDismiss = { showBoardSheet = false },
                readOnly = st.isReadOnly,
            )
        }

        if (showLaneSheet) {
            val target = editingLane
            LaneFormSheet(
                editing = target,
                otherLanes = st.lanes.filterNot { it.id == target?.id },
                boardAccent = boardAccent,
                isSaving = st.isSaving,
                serverError = formErrorText,
                onClearError = controller::clearFormError,
                onSave = { name, accent, wip, isDone, prefixMode, iconKind, iconValue ->
                    if (target == null) {
                        controller.createLane(name, accent, wip, isDone, prefixMode, iconKind, iconValue) { showLaneSheet = false }
                    } else {
                        controller.updateLane(target.id, name, accent, wip, isDone, prefixMode, iconKind, iconValue) { showLaneSheet = false }
                    }
                },
                onDelete = { laneId, mode, destId ->
                    controller.deleteLane(laneId, mode, destId) { showLaneSheet = false }
                },
                onDismiss = { showLaneSheet = false },
                readOnly = st.isReadOnly,
            )
        }

        val currentCardDrawerSnapshot = if (showCardSheet && (editingCardId == null || editingCardLive != null)) {
            val laneObj = st.lanes.firstOrNull { it.id == (editingCardLive?.card?.laneId ?: newCardLaneId) }
                ?: st.lanes.firstOrNull()
            DesktopCardDrawerSnapshot(
                editing = editingCardLive,
                laneId = laneObj?.id,
                laneName = laneObj?.name ?: stringResource(Res.string.ui_board),
                laneAccentHex = laneObj?.accentColor,
                lanePrefixMode = laneObj?.prefixMode ?: "color",
                laneIconKind = laneObj?.iconKind,
                laneIconValue = laneObj?.iconValue,
                focus = st.focus,
                boardAccent = boardAccent,
                readOnly = st.isReadOnly,
                focusCardTotalSeconds = st.focusStats?.cards?.firstOrNull { it.cardId == editingCardLive?.card?.id }?.focusedSeconds ?: 0,
                isSaving = st.isSaving,
                isSavingReminder = st.isSavingReminder,
                serverError = formErrorText,
                reminderError = reminderErrorText,
            )
        } else {
            null
        }
        val cardDrawerSnapshot = currentCardDrawerSnapshot ?: lastCardDrawerSnapshot
        SideEffect {
            if (currentCardDrawerSnapshot != null) lastCardDrawerSnapshot = currentCardDrawerSnapshot
        }
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = showCardSheet,
                enter = fadeIn(KntMotion.tweenSpec<Float>(KntMotion.drawerMs, KntMotion.drawerEasing, reducedMotion)),
                exit = fadeOut(KntMotion.tweenSpec<Float>(KntMotion.drawerMs, KntMotion.drawerEasing, reducedMotion)),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color(0x66000000))
                        .clickable(enabled = !st.isSaving) {
                            if (showCardSheet) cardDrawerCloseRequest++
                        },
                )
            }
            AnimatedVisibility(
                visible = showCardSheet,
                enter = slideInHorizontally(
                    animationSpec = KntMotion.tweenSpec<IntOffset>(KntMotion.drawerMs, KntMotion.drawerEasing, reducedMotion),
                    initialOffsetX = { it },
                ) + fadeIn(KntMotion.tweenSpec<Float>(KntMotion.drawerMs, KntMotion.drawerEasing, reducedMotion)),
                exit = slideOutHorizontally(
                    animationSpec = KntMotion.tweenSpec<IntOffset>(KntMotion.drawerMs, KntMotion.drawerEasing, reducedMotion),
                    targetOffsetX = { it },
                ) + fadeOut(KntMotion.tweenSpec<Float>(KntMotion.drawerMs, KntMotion.drawerEasing, reducedMotion)),
                modifier = Modifier.align(Alignment.CenterEnd),
            ) {
                val snapshot = cardDrawerSnapshot
                if (snapshot != null) {
                    CardDetailSheet(
                        editing = snapshot.editing,
                        laneName = snapshot.laneName,
                        laneAccentHex = snapshot.laneAccentHex,
                        lanePrefixMode = snapshot.lanePrefixMode,
                        laneIconKind = snapshot.laneIconKind,
                        laneIconValue = snapshot.laneIconValue,
                        tags = st.tags,
                        cardReminders = st.cardReminders,
                        focus = snapshot.focus,
                        boardAccent = snapshot.boardAccent,
                        readOnly = snapshot.readOnly,
                        focusCardTotalSeconds = snapshot.focusCardTotalSeconds,
                        isSaving = snapshot.isSaving,
                        isSavingReminder = snapshot.isSavingReminder,
                        serverError = snapshot.serverError,
                        reminderError = snapshot.reminderError,
                        onClearError = controller::clearFormError,
                        onCreateCard = { title, desc, due, tags, cl ->
                            val targetLane = snapshot.laneId ?: return@CardDetailSheet false
                            controller.createCardFull(targetLane, title, desc, due, tags, cl)
                        },
                        onSaveCard = { cardId, title, desc, due, tags, silentToast ->
                            controller.saveCardAuto(cardId, title, desc, due, tags, silentToast = silentToast)
                        },
                        onCreateTag = controller::createTag,
                        onAddChecklist = controller::addChecklistItem,
                        onToggleChecklist = controller::toggleChecklistItem,
                        onDeleteChecklist = controller::deleteChecklistItem,
                        onRenameChecklist = controller::updateChecklistItem,
                        onMoveChecklist = controller::moveChecklistItem,
                        tagError = tagErrorText,
                        onClearTagError = controller::clearTagError,
                        onClearReminderError = controller::clearReminderError,
                        onCreateReminder = { cardId, triggerAtUtc, repeat, kind, repeatAnchorDay, onSuccess ->
                            controller.createReminder(cardId, kind, triggerAtUtc, repeat, repeatAnchorDay, onSuccess)
                        },
                        onSnoozeReminder = controller::snoozeReminder10m,
                        onDismissReminder = controller::dismissReminder,
                        onDeleteReminder = controller::deleteReminder,
                        onStartFocus = { cardId, title, secs ->
                            controller.consumePendingOpenCard()
                            controller.startFocus(cardId, title, secs)
                            showAgenda = false
                            railSection = DesktopRailSection.Focus
                            focusView = FocusView.Session
                        },
                        onOpenFocusTimer = {
                            controller.consumePendingOpenCard()
                            showAgenda = false
                            railSection = DesktopRailSection.Focus
                            focusView = FocusView.Session
                        },
                        onPauseFocus = controller::pauseFocus,
                        onResumeFocus = controller::resumeFocus,
                        onResetFocus = controller::resetFocus,
                        onToggleArchive = { cardId, archive ->
                            controller.setCardArchived(cardId, archive) { cardDrawerCloseRequest++ }
                        },
                        onDuplicateCard = { cv ->
                            duplicateSourceCard = cv
                        },
                        onToggleTemplate = { cardId, isTemplate ->
                            controller.setCardTemplate(cardId, isTemplate) { cardDrawerCloseRequest++ }
                        },
                        isDoneLane = st.lanes.firstOrNull { it.id == snapshot.laneId }?.isDone == true,
                        onCompleteCard = { cardId ->
                            completeCard(cardId)
                            cardDrawerCloseRequest++
                        },
                        onDeleteCard = { cardId -> controller.deleteCard(cardId) { cardDrawerCloseRequest++ } },
                        onDismiss = {
                            showCardSheet = false
                            editingCardId = null
                        },
                        closeRequestKey = cardDrawerCloseRequest,
                        sheetVisible = showCardSheet,
                        asDrawer = true,
                    )
                }
            }
        }

        pendingCompleteCardId?.let { cardId ->
            val defaultDoneName = stringResource(Res.string.ui_done)
            AlertDialog(
                onDismissRequest = { pendingCompleteCardId = null },
                containerColor = c.surface,
                title = { Text(stringResource(Res.string.ui_no_done_list_title), color = c.textPrimary) },
                text = { Text(stringResource(Res.string.ui_no_done_list_body), color = c.textSecondary) },
                confirmButton = {
                    Button(
                        enabled = !st.isReadOnly && !st.isSaving,
                        onClick = {
                            pendingCompleteCardId = null
                            controller.createLane(
                                name = defaultDoneName,
                                accentColor = null,
                                wipLimit = null,
                                isDone = true,
                                prefixMode = "icon",
                                iconKind = "builtin",
                                iconValue = "check-circle",
                                showErrorAsToast = true,
                            ) { createdLane ->
                                moveTaskWithFeedback(cardId, createdLane.id, null, null, completed = true)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = c.success, contentColor = onAccentColor(c.success)),
                    ) { Text(stringResource(Res.string.ui_create_done_list)) }
                },
                dismissButton = {
                    TextButton(onClick = { pendingCompleteCardId = null }) {
                        Text(stringResource(Res.string.cancel), color = c.textSecondary)
                    }
                },
            )
        }

        st.recoveredFocus?.let { rec ->
            FocusRecoveredDialog(
                record = rec,
                boardAccent = c.accent,
                onResume = {
                    controller.resumeRecoveredFocus()
                    railSection = DesktopRailSection.Focus
                    focusView = FocusView.Session
                },
                onSaveElapsed = { controller.saveRecoveredFocus() },
                onDiscard = { controller.discardRecoveredFocus() },
            )
        }

        if (showTemplatesMenu) {
            val boardTemplates = st.cards.filter { it.card.isTemplate }.sortedBy { it.card.position }
            TemplatesManagerDialog(
                templates = boardTemplates,
                boardAccent = boardAccent,
                readOnly = st.isReadOnly,
                onDismiss = { showTemplatesMenu = false },
                onUseTemplate = { tpl ->
                    showTemplatesMenu = false
                    duplicateSourceCard = tpl
                },
                onEditTemplate = { tpl ->
                    showTemplatesMenu = false
                    editingCardId = tpl.card.id
                    newCardLaneId = tpl.card.laneId
                    controller.clearFormError()
                    controller.loadCardReminders(tpl.card.id)
                    showCardSheet = true
                },
            )
        }

        duplicateSourceCard?.let { src ->
            DuplicateCardDialog(
                source = src,
                lanes = st.lanes.sortedBy { it.position },
                boardAccent = boardAccent,
                isSaving = st.isSaving,
                readOnly = st.isReadOnly,
                onDismiss = { duplicateSourceCard = null },
                onConfirm = { req ->
                    controller.duplicateCard(src.card.id, req) {
                        duplicateSourceCard = null
                        cardDrawerCloseRequest++
                    }
                },
            )
        }

        if (showFeedbackDialog) {
            FeedbackDialog(
                boardAccent = c.accent,
                isOffline = st.isOffline,
                onDismiss = { showFeedbackDialog = false },
                onSend = { category, message, include -> controller.sendFeedback(category, message, include) },
            )
        }
    }
    FirstRunConsentHost(
        accountKey = st.userId,
        onFlushDiagnostics = controller::flushClientDiagnostics,
        onNotificationsEnabledChanged = controller::onNotificationsConsentChanged,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopTaskCard(
    cv: CardView,
    tagMap: Map<String, Tag>,
    reminderCount: Int,
    isDoneLane: Boolean,
    isDragging: Boolean = false,
    onClick: () -> Unit,
    onMove: () -> Unit,
    onComplete: () -> Unit = {},
    readOnly: Boolean = false,
    onDuplicate: () -> Unit = {},
    onArchive: () -> Unit = {},
    onDelete: () -> Unit = {},
    onBoundsChanged: (Rect) -> Unit,
    onDragStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    arrivalToken: Int = 0,
    arrivalCompleted: Boolean = false,
    onArrivalFinished: (Int) -> Unit = {},
) {
    val c = KntTheme.colors
    val reducedMotion = KntTheme.reducedMotion
    val arrival = rememberTaskArrivalVisual(
        token = arrivalToken,
        completed = arrivalCompleted,
        reducedMotion = reducedMotion,
        onFinished = { onArrivalFinished(arrivalToken) },
    )
    val cardTags = cv.tagIds.mapNotNull { tagMap[it] }
    val clTotal = cv.checklistItems.size
    val clDone = cv.checklistItems.count { it.isDone }
    val dueUtc = cv.card.dueAt
    val overdue = !isDoneLane && UtcTime.isOverdue(dueUtc)
    val hoverSource = remember { MutableInteractionSource() }
    val isHovered by hoverSource.collectIsHoveredAsState()
    Surface(
        shape = RoundedCornerShape(KntRadii.card),
        color = if (isDoneLane) c.doneCardBg else c.cardBg,
        border = BorderStroke(1.dp, if (isDoneLane) c.doneCardBorder else c.border),
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
            .graphicsLayer {
                alpha = arrival.alpha * if (isDragging) 0.35f else 1f
                translationX = arrival.offsetPx
            }
            .hoverable(hoverSource)
            .clickable(onClick = onClick)
            .pointerInput(cv.card.id) {
                detectDragGestures(
                    onDragStart = { offset -> onDragStart(offset) },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount)
                    },
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragCancel() },
                )
            },
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (cardTags.isNotEmpty()) {
                val visibleTags = cardTags.take(3)
                val overflowCount = cardTags.size - visibleTags.size
                FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    visibleTags.forEach { tag ->
                        val tCol = parseHexColor(tag.color, c.accent)
                        Surface(shape = RoundedCornerShape(KntRadii.rPill), color = tCol.copy(alpha = if (c.dark) 0.18f else 0.12f)) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(tCol))
                                Text(
                                    tag.name,
                                    color = c.textPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (overflowCount > 0) {
                        Surface(shape = RoundedCornerShape(KntRadii.rPill), color = c.surfaceAlt) {
                            Text(
                                "+$overflowCount",
                                color = c.textSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isDoneLane) {
                    Icon(
                        painterResource(KntIcons.CheckCircle),
                        contentDescription = stringResource(Res.string.ui_done),
                        tint = c.success,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(16.dp)
                            .graphicsLayer {
                                scaleX = arrival.checkScale
                                scaleY = arrival.checkScale
                                alpha = arrival.checkAlpha
                            },
                    )
                } else if (!readOnly && !cv.card.isTemplate && !cv.card.isArchived) {
                    IconButton(onClick = onComplete, modifier = Modifier.size(28.dp)) {
                        Icon(
                            painterResource(KntIcons.RadioButtonUnchecked),
                            contentDescription = stringResource(Res.string.ui_mark_complete),
                            tint = if (isHovered) c.success else c.textMuted,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Text(
                    cv.card.title,
                    color = c.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                var menuOpen by remember(cv.card.id) { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(24.dp)) {
                        Icon(painterResource(KntIcons.MoreVert), contentDescription = stringResource(Res.string.ui_move_card), tint = c.textMuted, modifier = Modifier.size(15.dp))
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        containerColor = c.surface,
                    ) {
                        ScrollableDropdownContent {
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.ui_move_card), color = c.textPrimary) },
                                leadingIcon = { Icon(painterResource(KntIcons.ArrowForward), contentDescription = null, tint = c.textSecondary) },
                                enabled = !readOnly,
                                onClick = {
                                    menuOpen = false
                                    onMove()
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (cv.card.isTemplate) stringResource(Res.string.card_use_template_title) else stringResource(Res.string.card_duplicate_title),
                                        color = c.textPrimary,
                                    )
                                },
                                leadingIcon = { Icon(painterResource(KntIcons.ContentCopy), contentDescription = null, tint = c.textSecondary) },
                                enabled = !readOnly,
                                onClick = {
                                    menuOpen = false
                                    onDuplicate()
                                },
                            )
                            HorizontalDivider(color = c.borderSubtle)
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.ui_archive), color = c.textPrimary) },
                                leadingIcon = { Icon(painterResource(KntIcons.Archive), contentDescription = null, tint = c.textSecondary) },
                                enabled = !readOnly,
                                onClick = {
                                    menuOpen = false
                                    onArchive()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.ui_delete), color = c.dangerText) },
                                leadingIcon = { Icon(painterResource(KntIcons.DeleteOutline), contentDescription = null, tint = c.danger) },
                                enabled = !readOnly,
                                onClick = {
                                    menuOpen = false
                                    onDelete()
                                },
                            )
                        }
                    }
                }
            }
            if (cv.card.descriptionMd.isNotBlank()) {
                Text(
                    cv.card.descriptionMd.trim(),
                    color = c.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (dueUtc != null || clTotal > 0 || reminderCount > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (dueUtc != null) {
                        Surface(shape = RoundedCornerShape(KntRadii.rSm), color = if (overdue) c.dangerSoft else c.surfaceAlt) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(painterResource(KntIcons.CalendarToday), contentDescription = null, tint = if (overdue) c.dangerText else c.textSecondary, modifier = Modifier.size(11.dp))
                                Text(formatLocalDateTimeAmPm(dueUtc), color = if (overdue) c.dangerText else c.textSecondary, fontSize = 10.sp)
                            }
                        }
                    }
                    if (clTotal > 0) {
                        val allDone = clDone == clTotal
                        Surface(shape = RoundedCornerShape(KntRadii.rSm), color = if (allDone) c.successSoft else c.surfaceAlt) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(painterResource(KntIcons.CheckBox), contentDescription = null, tint = if (allDone) c.successText else c.textSecondary, modifier = Modifier.size(11.dp))
                                Text("$clDone/$clTotal", color = if (allDone) c.successText else c.textSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                    if (reminderCount > 0) {
                        Surface(shape = RoundedCornerShape(KntRadii.rSm), color = c.surfaceAlt) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(painterResource(KntIcons.Notifications), contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(11.dp))
                                Text("$reminderCount", color = c.textSecondary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class DragCardUi(
    val cardId: String,
    val title: String,
    val pointerRoot: Offset,
    val grabOffset: Offset,
    val widthPx: Float,
)

private data class DragLaneUi(
    val laneId: String,
    val name: String,
    val pointerRoot: Offset,
    val grabOffset: Offset,
)

private class WorkspaceDragState {
    var draggingCard by mutableStateOf<DragCardUi?>(null)
    var draggingLane by mutableStateOf<DragLaneUi?>(null)
    var cardTarget by mutableStateOf<CardDropTarget?>(null)
    var laneTargetId by mutableStateOf<String?>(null)
    var cards: List<CardView> = emptyList()
    var lanes: List<Lane> = emptyList()
    var queryLower: String = ""
    var filterTagIds: Set<String> = emptySet()
    var laneBounds: Map<String, Rect> = emptyMap()
    var cardBounds: Map<String, Rect> = emptyMap()
    var laneHandleBounds: Map<String, Rect> = emptyMap()
}

private fun computeCardDropTarget(
    pointer: Offset,
    draggedId: String,
    cards: List<CardView>,
    lanes: List<Lane>,
    laneBounds: Map<String, Rect>,
    cardBounds: Map<String, Rect>,
    queryLower: String,
    filterTagIds: Set<String>,
): CardDropTarget? {
    val lane = lanes.firstOrNull { l ->
        val b = laneBounds[l.id] ?: return@firstOrNull false
        pointer.x >= b.left && pointer.x <= b.right && pointer.y >= b.top && pointer.y <= b.bottom
    } ?: return null
    return computeCardDropTargetInLane(
        laneId = lane.id,
        pointerY = pointer.y,
        draggedId = draggedId,
        cards = cards,
        cardBounds = cardBounds,
        queryLower = queryLower,
        filterTagIds = filterTagIds,
    )
}

private fun computeLaneDropTarget(
    pointer: Offset,
    draggedId: String,
    lanes: List<Lane>,
    laneBounds: Map<String, Rect>,
): String? = lanes.firstOrNull { l ->
    if (l.id == draggedId) return@firstOrNull false
    val b = laneBounds[l.id] ?: return@firstOrNull false
    pointer.x >= b.left && pointer.x <= b.right && pointer.y >= b.top && pointer.y <= b.bottom
}?.id

private data class QuickSwitcherRow(
    val label: String,
    val header: Boolean = false,
    val board: Board? = null,
    val icon: DrawableResource? = null,
    val selectableIndex: Int = -1,
    val onClick: (() -> Unit)? = null,
)


@Composable
private fun DesktopCollapsedPanel(
    railSection: DesktopRailSection,
    boards: List<Board>,
    activeBoardId: String?,
    focusView: FocusView?,
    focusActive: Boolean,
    boardAccent: Color,
    agendaBadge: Int,
    agendaOverdue: Boolean,
    agendaSelected: Boolean,
    onOpenAgenda: () -> Unit,
    onNewBoard: () -> Unit,
    onSelectBoard: (Board) -> Unit,
    onSelectFocus: (FocusView) -> Unit,
) {
    val c = KntTheme.colors
    val newBoardLabel = stringResource(Res.string.ui_new_board)
    val agendaLabel = stringResource(Res.string.agenda_title)
    val focusSessionLabel = stringResource(Res.string.focus_nav_session)
    val focusInsightsLabel = stringResource(Res.string.focus_nav_insights)
    val focusHistoryLabel = stringResource(Res.string.focus_nav_history)
    Surface(color = c.surface.copy(alpha = 0.96f)) {
        Column(
            modifier = Modifier
                .width(56.dp)
                .fillMaxHeight()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when (railSection) {
                DesktopRailSection.Boards -> {
                    DesktopRailTooltip(agendaLabel) {
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rMd),
                            color = if (agendaSelected) c.accentSoft else Color.Transparent,
                            modifier = Modifier
                                .size(40.dp)
                                .clickable { onOpenAgenda() }
                                .semantics { contentDescription = agendaLabel },
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    painterResource(KntIcons.CalendarToday),
                                    contentDescription = null,
                                    tint = if (agendaSelected) ensureAccentContrast(boardAccent, c.accentSoft, 3f) else c.textSecondary,
                                    modifier = Modifier.size(19.dp),
                                )
                                if (agendaBadge > 0) {
                                    BadgeDot(
                                        text = if (agendaBadge > 9) "9+" else "$agendaBadge",
                                        bg = if (agendaOverdue) c.danger else boardAccent,
                                        compact = true,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                    DesktopRailTooltip(newBoardLabel) {
                        IconButton(onClick = onNewBoard, modifier = Modifier.size(40.dp)) {
                            Icon(
                                painterResource(KntIcons.Add),
                                contentDescription = newBoardLabel,
                                tint = boardAccent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    val compactBoardsListState = rememberLazyListState()
                    LazyColumn(
                        state = compactBoardsListState,
                        modifier = Modifier.weight(1f).fillMaxWidth().kntVerticalScrollbar(compactBoardsListState),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        contentPadding = PaddingValues(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(boards, key = { it.id }) { board ->
                            val active = !agendaSelected && focusView == null && board.id == activeBoardId
                            val bAccent = parseHexColor(board.themeAccent, c.accent)
                            val activeFill = blendOver(bAccent.copy(alpha = if (c.dark) 0.18f else 0.11f), c.surface)
                            val activeBorder = bAccent.copy(alpha = if (c.dark) 0.55f else 0.42f)
                            val iconColor = ensureAccentContrast(bAccent, activeFill, 3f)
                            val collapsedTip = if (board.description.isNotBlank()) "${board.name}\n${board.description}" else board.name
                            DesktopRailTooltip(collapsedTip) {
                                Surface(
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    color = if (active) activeFill else Color.Transparent,
                                    border = if (active) BorderStroke(1.dp, activeBorder) else null,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clickable { onSelectBoard(board) }
                                        .semantics { contentDescription = board.name },
                                ) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        LanePrefixIcon(
                                            board.prefixMode,
                                            board.iconKind,
                                            board.iconValue,
                                            if (active) iconColor else bAccent,
                                            iconSize = 18.dp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                DesktopRailSection.Focus -> {
                    val sessionSelected = focusView == FocusView.Session
                    val sessionBg = if (sessionSelected) c.accentSoft else c.surface
                    val sessionIcon = ensureAccentContrast(boardAccent, sessionBg, 3f)
                    val insightsSelected = focusView == FocusView.Insights
                    val insightsBg = if (insightsSelected) c.accentSoft else c.surface
                    val insightsIcon = ensureAccentContrast(boardAccent, insightsBg, 3f)
                    DesktopRailTooltip(focusSessionLabel) {
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rMd),
                            color = if (sessionSelected) c.accentSoft else Color.Transparent,
                            modifier = Modifier
                                .size(40.dp)
                                .clickable { onSelectFocus(FocusView.Session) }
                                .semantics { contentDescription = focusSessionLabel },
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Box {
                                    Icon(
                                        painterResource(KntIcons.PlayArrow),
                                        contentDescription = null,
                                        tint = if (sessionSelected) sessionIcon else c.textSecondary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    if (focusActive) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(ensureAccentContrast(c.success, sessionBg, 3f)),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    DesktopRailTooltip(focusInsightsLabel) {
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rMd),
                            color = if (insightsSelected) c.accentSoft else Color.Transparent,
                            modifier = Modifier
                                .size(40.dp)
                                .clickable { onSelectFocus(FocusView.Insights) }
                                .semantics { contentDescription = focusInsightsLabel },
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    painterResource(KntIcons.BarChart),
                                    contentDescription = null,
                                    tint = if (insightsSelected) insightsIcon else c.textSecondary,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    }
                    val historySelected = focusView == FocusView.History
                    val historyBg = if (historySelected) c.accentSoft else c.surface
                    val historyIcon = ensureAccentContrast(boardAccent, historyBg, 3f)
                    DesktopRailTooltip(focusHistoryLabel) {
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rMd),
                            color = if (historySelected) c.accentSoft else Color.Transparent,
                            modifier = Modifier
                                .size(40.dp)
                                .clickable { onSelectFocus(FocusView.History) }
                                .semantics { contentDescription = focusHistoryLabel },
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    painterResource(KntIcons.History),
                                    contentDescription = null,
                                    tint = if (historySelected) historyIcon else c.textSecondary,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
