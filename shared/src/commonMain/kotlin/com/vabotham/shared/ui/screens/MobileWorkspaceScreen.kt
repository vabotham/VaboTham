package com.vabotham.shared.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.vabotham.shared.ui.theme.KntIcons
import org.jetbrains.compose.resources.painterResource
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick as semanticsOnClick
import androidx.compose.ui.semantics.onLongClick as semanticsOnLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.vabotham.shared.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.vabotham.core.Board
import com.vabotham.core.CardView
import com.vabotham.core.FocusState
import com.vabotham.core.FocusTimerMachine
import com.vabotham.core.Lane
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
import com.vabotham.shared.ui.components.ScrollableDropdownContent
import com.vabotham.shared.ui.components.DuplicateCardDialog
import com.vabotham.shared.ui.components.FeedbackDialog
import com.vabotham.shared.ui.components.FirstRunConsentHost
import com.vabotham.shared.ui.components.PlatformBackHandler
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
import com.vabotham.shared.ui.components.formatSyncStatus
import com.vabotham.shared.ui.components.localizedUiMessage
import com.vabotham.shared.ui.theme.KntAccentPresets
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.ensureAccentContrast
import com.vabotham.shared.ui.theme.onAccentColor
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import com.vabotham.shared.ui.theme.KntMotion
import com.vabotham.shared.ui.theme.KntRadii
import com.vabotham.shared.ui.theme.KntSizes
import kotlin.math.roundToInt

private data class MobileCardSheetSnapshot(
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

private val MobileDragEdgeZoneDp = 56.dp

private data class MobileCardDragUi(
    val cardId: String,
    val title: String,
    val boardId: String,
    val fromLaneId: String,
    val pointerRoot: Offset,
    val grabOffset: Offset,
    val widthPx: Float,
    val moved: Boolean = false,
)

private class MobileBoardDragState {
    var draggingCard by mutableStateOf<MobileCardDragUi?>(null)
    var pressedCardId by mutableStateOf<String?>(null)
    var cardTarget by mutableStateOf<CardDropTarget?>(null)
    var activeLaneId by mutableStateOf<String?>(null)
    var edgeDirection by mutableStateOf(0)
    var edgeArmed: Boolean = true
    var pageSwitchInProgress: Boolean = false
    var pageSwitchJob: Job? = null
    var pendingPagerLaneId by mutableStateOf<String?>(null)
    var dragDistancePx: Float = 0f
    var rootBounds: Rect = Rect.Zero
    var pagerBounds: Rect = Rect.Zero
    var cards: List<CardView> = emptyList()
    var lanes: List<Lane> = emptyList()
    var queryLower: String = ""
    var filterTagIds: Set<String> = emptySet()
    var cardBounds: Map<String, Rect> = emptyMap()
    var laneListBounds: Map<String, Rect> = emptyMap()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun MobileWorkspaceScreen(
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
    openAgendaRequest: Int = 0,
    openFocusRequest: Int = 0,
    quickAddRequest: Int = 0,
) {
    val c = KntTheme.colors
    val reducedMotion = KntTheme.reducedMotion
    val emptyTagNameMsg = stringResource(Res.string.ui_tag_name_cannot_be_empty)
    val st by controller.state.collectAsState()
    val formErrorText = st.formError?.let { localizedUiMessage(it) }
    val reminderErrorText = st.reminderError?.let { localizedUiMessage(it) }
    val tagErrorText = st.tagError?.let { localizedUiMessage(it) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val workspaceStateHolder = rememberSaveableStateHolder()

    val boardAccent = parseHexColor(st.activeBoard?.themeAccent, c.accent)
    val density = LocalDensity.current
    val dragState = remember { MobileBoardDragState() }
    val dragRootFocus = remember { FocusRequester() }
    val cardBounds = remember { mutableStateMapOf<String, Rect>() }
    val cardBoundsTokens = remember { mutableMapOf<String, Any>() }
    val laneListBounds = remember { mutableStateMapOf<String, Rect>() }
    val queryLower = st.filterQuery.trim().lowercase()
    dragState.cards = st.cards
    dragState.lanes = st.lanes
    dragState.queryLower = queryLower
    dragState.filterTagIds = st.filterTagIds
    dragState.cardBounds = cardBounds
    dragState.laneListBounds = laneListBounds

    // Modal / sheet visibility state
    var showBoardSheet by remember { mutableStateOf(false) }
    var editingBoard by remember { mutableStateOf<Board?>(null) }
    var showLaneSheet by remember { mutableStateOf(false) }
    var editingLane by remember { mutableStateOf<Lane?>(null) }
    var showCardSheet by rememberSaveable { mutableStateOf(false) }
    var cardSheetCloseRequest by remember { mutableIntStateOf(0) }
    var lastCardSheetSnapshot by remember { mutableStateOf<MobileCardSheetSnapshot?>(null) }
    var editingCardId by rememberSaveable { mutableStateOf<String?>(null) }
    var newCardLaneId by rememberSaveable { mutableStateOf<String?>(null) }
    var activePagerLaneId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingFollowLaneId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingFollowFromIdx by rememberSaveable { mutableIntStateOf(-1) }
    var showReorderLanesDialog by rememberSaveable { mutableStateOf(false) }
    var moveSheetCardId by rememberSaveable { mutableStateOf<String?>(null) }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showTagSheet by rememberSaveable { mutableStateOf(false) }
    var showRemindersSheet by rememberSaveable { mutableStateOf(false) }
    var showArchiveSheet by rememberSaveable { mutableStateOf(false) }
    var focusView by rememberSaveable { mutableStateOf<FocusView?>(null) }
    var focusPreselectCardId by rememberSaveable { mutableStateOf<String?>(null) }
    var focusPreselectMinutes by rememberSaveable { mutableStateOf<Int?>(null) }
    var showAgenda by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(showAgenda) { controller.setAgendaVisible(showAgenda) }
    var boardsSectionExpanded by remember { mutableStateOf(true) }
    var focusSectionExpanded by remember { mutableStateOf(true) }
    var showFeedbackDialog by rememberSaveable { mutableStateOf(false) }
    var duplicateSourceCard by remember { mutableStateOf<CardView?>(null) }
    var showTemplatesDialog by remember { mutableStateOf(false) }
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

    fun clearCardDragState() {
        dragState.pageSwitchJob?.cancel()
        dragState.pageSwitchJob = null
        dragState.pageSwitchInProgress = false
        dragState.draggingCard = null
        dragState.cardTarget = null
        dragState.activeLaneId = null
        dragState.edgeDirection = 0
        dragState.edgeArmed = true
        dragState.pressedCardId = null
        dragState.dragDistancePx = 0f
    }

    fun updateCardDragTarget() {
        val dragging = dragState.draggingCard
        val laneId = dragState.activeLaneId
        if (dragging == null || laneId == null) {
            dragState.cardTarget = null
            dragState.edgeDirection = 0
            return
        }
        if (dragState.pageSwitchInProgress) {
            dragState.cardTarget = null
            dragState.edgeDirection = 0
            return
        }
        val bounds = dragState.pagerBounds
        val pointer = dragging.pointerRoot
        val inside = bounds.width > 0f && bounds.containsPointer(pointer)
        dragState.cardTarget = if (inside) {
            computeCardDropTargetInLane(
                laneId = laneId,
                pointerY = pointer.y,
                draggedId = dragging.cardId,
                cards = dragState.cards,
                cardBounds = dragState.cardBounds,
                queryLower = dragState.queryLower,
                filterTagIds = dragState.filterTagIds,
            )
        } else {
            null
        }
        val edgeZonePx = with(density) { MobileDragEdgeZoneDp.toPx() }
        val rawEdge = if (inside) {
            edgeDragDirection(
                pointerX = pointer.x,
                pagerBounds = bounds,
                edgeZonePx = edgeZonePx,
                hasPreviousLane = adjacentLaneId(dragState.lanes, laneId, -1) != null,
                hasNextLane = adjacentLaneId(dragState.lanes, laneId, 1) != null,
            )
        } else {
            0
        }
        if (!inside || rawEdge == 0) dragState.edgeArmed = true
        dragState.edgeDirection = if (dragging.moved && dragState.edgeArmed) rawEdge else 0
    }

    fun startCardDrag(cv: CardView, pointerRoot: Offset, grabOffset: Offset, widthPx: Float) {
        clearCardDragState()
        val edgeZonePx = with(density) { MobileDragEdgeZoneDp.toPx() }
        val bounds = dragState.pagerBounds
        dragState.edgeArmed = bounds.width <= 0f ||
            (pointerRoot.x > bounds.left + edgeZonePx && pointerRoot.x < bounds.right - edgeZonePx)
        dragState.activeLaneId = cv.card.laneId
        dragState.draggingCard = MobileCardDragUi(
            cardId = cv.card.id,
            title = cv.card.title,
            boardId = cv.card.boardId,
            fromLaneId = cv.card.laneId,
            pointerRoot = pointerRoot,
            grabOffset = grabOffset,
            widthPx = widthPx,
        )
        updateCardDragTarget()
    }

    fun updateCardDrag(dragAmount: Offset) {
        val dragging = dragState.draggingCard ?: return
        val nextDistance = dragState.dragDistancePx + dragAmount.getDistance()
        dragState.dragDistancePx = nextDistance
        val moveThresholdPx = with(density) { 4.dp.toPx() }
        dragState.draggingCard = dragging.copy(
            pointerRoot = dragging.pointerRoot + dragAmount,
            moved = dragging.moved || nextDistance >= moveThresholdPx,
        )
        updateCardDragTarget()
    }

    fun endCardDrag() {
        val dragging = dragState.draggingCard
        val target = dragState.cardTarget
        val moved = dragging?.moved == true
        var moveTarget: CardDropTarget? = null
        var completed = false
        if (dragging != null && target != null && moved) {
            val sourceTarget = sourceCardDropTargetInLane(
                laneId = dragging.fromLaneId,
                draggedId = dragging.cardId,
                cards = dragState.cards,
                queryLower = dragState.queryLower,
                filterTagIds = dragState.filterTagIds,
            )
            if (target != sourceTarget) {
                moveTarget = target
                completed = dragState.lanes.firstOrNull { it.id == target.laneId }?.isDone == true
            }
        }
        clearCardDragState()
        if (dragging == null) return
        dragState.pendingPagerLaneId = moveTarget?.laneId ?: dragging.fromLaneId
        val movingTo = moveTarget ?: return
        moveTaskWithFeedback(
            cardId = dragging.cardId,
            targetLaneId = movingTo.laneId,
            beforeId = movingTo.beforeId,
            afterId = movingTo.afterId,
            completed = completed,
        )
    }

    fun cancelCardDrag() {
        val dragging = dragState.draggingCard
        clearCardDragState()
        if (dragging != null) dragState.pendingPagerLaneId = dragging.fromLaneId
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

    PlatformBackHandler(enabled = dragState.draggingCard != null) {
        cancelCardDrag()
    }
    LaunchedEffect(
        st.activeBoard?.id,
        st.viewState,
        st.isReadOnly,
        showAgenda,
        focusView,
        drawerState.isOpen,
        drawerState.targetValue,
    ) {
        val dragging = dragState.draggingCard
        if (dragging != null && (
                st.activeBoard?.id == null || dragging.boardId != st.activeBoard?.id ||
                    st.viewState != WorkspaceViewState.Board || st.isReadOnly ||
                    showAgenda || focusView != null ||
                    drawerState.isOpen || drawerState.targetValue != DrawerValue.Closed
                )
        ) {
            cancelCardDrag()
        }
    }
    LaunchedEffect(dragState.draggingCard?.cardId, st.cards) {
        val draggedId = dragState.draggingCard?.cardId ?: return@LaunchedEffect
        if (st.cards.none { it.card.id == draggedId }) cancelCardDrag()
    }

    var showSettingsPage by rememberSaveable { mutableStateOf(false) }
    var settingsLicensesOpen by rememberSaveable { mutableStateOf(false) }
    var lastHandledAgendaReq by rememberSaveable { mutableIntStateOf(0) }
    var lastHandledFocusReq by rememberSaveable { mutableIntStateOf(0) }
    var lastHandledQuickAddReq by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(openAgendaRequest) {
        if (openAgendaRequest > lastHandledAgendaReq) {
            lastHandledAgendaReq = openAgendaRequest
            drawerState.close()
            showSettingsPage = false
            settingsLicensesOpen = false
            focusView = null
            showCardSheet = false
            showBoardSheet = false
            showLaneSheet = false
            showTagSheet = false
            showRemindersSheet = false
            showArchiveSheet = false
            showSearch = false
            showFeedbackDialog = false
            showTemplatesDialog = false
            duplicateSourceCard = null
            moveSheetCardId = null
            showOverflowMenu = false
            showAgenda = true
            controller.loadAgenda(force = true)
        }
    }
    LaunchedEffect(openFocusRequest) {
        if (openFocusRequest > lastHandledFocusReq) {
            lastHandledFocusReq = openFocusRequest
            controller.consumePendingOpenCard()
            drawerState.close()
            showSettingsPage = false
            settingsLicensesOpen = false
            showAgenda = false
            showCardSheet = false
            showBoardSheet = false
            showLaneSheet = false
            showTagSheet = false
            showRemindersSheet = false
            showArchiveSheet = false
            showSearch = false
            showFeedbackDialog = false
            showTemplatesDialog = false
            duplicateSourceCard = null
            moveSheetCardId = null
            showOverflowMenu = false
            focusView = FocusView.Session
        }
    }
    LaunchedEffect(quickAddRequest, st.lanes, st.viewState) {
        if (quickAddRequest > lastHandledQuickAddReq) {
            if (st.viewState != WorkspaceViewState.Board) return@LaunchedEffect
            val lane = st.lanes.firstOrNull()
            lastHandledQuickAddReq = quickAddRequest
            drawerState.close()
            if (lane == null) return@LaunchedEffect
            showSettingsPage = false
            settingsLicensesOpen = false
            showAgenda = false
            focusView = null
            showBoardSheet = false
            showLaneSheet = false
            showTagSheet = false
            showRemindersSheet = false
            showArchiveSheet = false
            showSearch = false
            showFeedbackDialog = false
            showTemplatesDialog = false
            duplicateSourceCard = null
            moveSheetCardId = null
            showOverflowMenu = false
            editingCardId = null
            newCardLaneId = lane.id
            controller.clearFormError()
            showCardSheet = true
        }
    }
    val diagnosticsEnabled by ClientDiagnostics.enabled.collectAsState()

    // Always resolve live CardView from state so checklist/title/tags update immediately inside the sheet
    val editingCardLive = editingCardId?.let { id -> st.cards.firstOrNull { it.card.id == id } }
    val moveSheetCard = moveSheetCardId?.let { id -> st.cards.firstOrNull { it.card.id == id } }
    val tagMap = remember(st.tags) { st.tags.associateBy { it.id } }

    LaunchedEffect(showTagSheet) { if (showTagSheet) controller.clearTagError() }
    LaunchedEffect(showCardSheet) {
        if (showCardSheet && st.focusStats == null) controller.loadFocusStats()
    }
    LaunchedEffect(st.activeBoard?.id) {
        pendingFollowLaneId = null
        pendingFollowFromIdx = -1
    }
    LaunchedEffect(st.toast?.id) {
        if (st.toast?.isError == true && pendingFollowLaneId != null) {
            pendingFollowLaneId = null
            pendingFollowFromIdx = -1
        }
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

    // Close CardDetailSheet if the edited card was deleted/archived remotely
    LaunchedEffect(showCardSheet, editingCardId, st.cards, st.viewState) {
        if (showCardSheet && st.viewState == WorkspaceViewState.Board && editingCardId != null && st.cards.none { it.card.id == editingCardId }) {
            if (lastCardSheetSnapshot == null) {
                showCardSheet = false
                editingCardId = null
            } else {
                cardSheetCloseRequest++
            }
        }
    }

    // Handle notification tap deep-link to a specific board & card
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
            showSettingsPage = false
            settingsLicensesOpen = false
            if (!pending.keepAgendaOpen) {
                showAgenda = false
            }
            focusView = null
            showBoardSheet = false
            showLaneSheet = false
            moveSheetCardId = null
            showTagSheet = false
            showRemindersSheet = false
            showArchiveSheet = false
            showSearch = false
            showFeedbackDialog = false
            showOverflowMenu = false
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

    val boardDragGestureEnabled = !st.isReadOnly &&
        st.viewState == WorkspaceViewState.Board &&
        st.activeBoard?.id != null &&
        !showSettingsPage &&
        !showAgenda &&
        focusView == null &&
        !drawerState.isOpen &&
        drawerState.currentValue == DrawerValue.Closed &&
        drawerState.targetValue == DrawerValue.Closed
    LaunchedEffect(dragState.draggingCard?.cardId) {
        if (dragState.draggingCard != null) {
            withFrameNanos { }
            dragRootFocus.requestFocus()
        }
    }
    val currentOnCardTap = rememberUpdatedState<(String) -> Unit> { cardId ->
        val target = st.cards.firstOrNull { it.card.id == cardId } ?: return@rememberUpdatedState
        editingCardId = target.card.id
        newCardLaneId = target.card.laneId
        controller.clearFormError()
        controller.loadCardReminders(target.card.id)
        showCardSheet = true
    }
    val currentStartCardDrag = rememberUpdatedState<(String, Offset, Offset, Float) -> Unit> {
            cardId, pointerRoot, grabOffset, widthPx ->
        val target = dragState.cards.firstOrNull { it.card.id == cardId } ?: return@rememberUpdatedState
        startCardDrag(target, pointerRoot, grabOffset, widthPx)
    }
    val currentUpdateCardDrag = rememberUpdatedState<(Offset) -> Unit> { amount -> updateCardDrag(amount) }
    val currentEndCardDrag = rememberUpdatedState<() -> Unit> { endCardDrag() }
    val currentCancelCardDrag = rememberUpdatedState<() -> Unit> { cancelCardDrag() }

    val draggingActive = dragState.draggingCard != null
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { dragState.rootBounds = it.boundsInRoot() }
            .then(
                if (draggingActive) {
                    Modifier.focusRequester(dragRootFocus).focusable()
                } else {
                    Modifier
                },
            )
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    event.key == Key.Escape && dragState.draggingCard != null
                ) {
                    cancelCardDrag()
                    true
                } else {
                    false
                }
            }
            .pointerInput(boardDragGestureEnabled, st.activeBoard?.id) {
                if (!boardDragGestureEnabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                    if (down.isConsumed) return@awaitEachGesture
                    val downRoot = dragState.rootBounds.topLeft + down.position
                    if (!dragState.pagerBounds.containsPointer(downRoot)) return@awaitEachGesture
                    val hitCard = dragState.cards.firstOrNull { cv ->
                        !cv.card.isArchived && !cv.card.isTemplate &&
                            dragState.cardBounds[cv.card.id]?.containsPointer(downRoot) == true &&
                            dragState.laneListBounds[cv.card.laneId]?.containsPointer(downRoot) == true
                    } ?: return@awaitEachGesture
                    val cardId = hitCard.card.id
                    dragState.pressedCardId = cardId
                    try {
                        val longPress = awaitLongPressOrCancellation(down.id)
                        if (longPress == null) {
                            val upEvent = currentEvent
                            val isCleanTap = upEvent.changes.isNotEmpty() &&
                                upEvent.changes.all { it.changedToUpIgnoreConsumed() && !it.isConsumed }
                            if (isCleanTap) {
                                dragState.pressedCardId = null
                                currentOnCardTap.value(cardId)
                            }
                            return@awaitEachGesture
                        }
                        val bounds = dragState.cardBounds[cardId] ?: return@awaitEachGesture
                        dragState.pressedCardId = null
                        val pointerRoot = dragState.rootBounds.topLeft + longPress.position
                        currentStartCardDrag.value(cardId, pointerRoot, pointerRoot - bounds.topLeft, bounds.width)
                        var completed = false
                        try {
                            var pointerId = longPress.id
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == pointerId }
                                    ?: event.changes.firstOrNull { it.pressed }
                                    ?: break
                                if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                                    change.consume()
                                    completed = true
                                    break
                                }
                                val delta = change.positionChange()
                                change.consume()
                                if (delta != Offset.Zero) currentUpdateCardDrag.value(delta)
                                pointerId = change.id
                            }
                        } finally {
                            if (completed) currentEndCardDrag.value() else currentCancelCardDrag.value()
                        }
                    } finally {
                        if (dragState.pressedCardId == cardId) dragState.pressedCardId = null
                    }
                }
            },
    ) {
    if (!showSettingsPage) {
    workspaceStateHolder.SaveableStateProvider("mobileWorkspace") {
    ModalNavigationDrawer(
        drawerState = drawerState,
        modifier = Modifier.fillMaxSize(),
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = c.surface,
                drawerContentColor = c.textPrimary,
                modifier = Modifier.width(292.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(vertical = 16.dp),
                ) {
                    // Brand header
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        KntBrandMark(size = 28.dp)
                        Text(
                            stringResource(Res.string.app_name),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary,
                            letterSpacing = (-0.2).sp,
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    val drawerListState = rememberLazyListState()
                    LazyColumn(
                        state = drawerListState,
                        modifier = Modifier.weight(1f).kntVerticalScrollbar(drawerListState),
                        contentPadding = PaddingValues(vertical = 4.dp, horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(KntRadii.rMd))
                                        .clickable { boardsSectionExpanded = !boardsSectionExpanded }
                                        .padding(vertical = 4.dp),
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
                                    Icon(
                                        painterResource(if (boardsSectionExpanded) KntIcons.ExpandLess else KntIcons.ExpandMore),
                                        contentDescription = if (boardsSectionExpanded) stringResource(Res.string.ui_collapse_boards) else stringResource(Res.string.ui_expand_boards),
                                        tint = c.textMuted,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        editingBoard = null
                                        controller.clearFormError()
                                        showBoardSheet = true
                                        scope.launch { drawerState.close() }
                                    },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(painterResource(KntIcons.Add), contentDescription = stringResource(Res.string.ui_new_board), tint = c.accent)
                                }
                            }
                        }
                        item {
                            val agendaBadge = agendaDisplayCount(st.agenda)
                            Surface(
                                shape = RoundedCornerShape(KntRadii.rMd),
                                color = if (showAgenda) c.accentSoft else Color.Transparent,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    focusView = null
                                    showAgenda = true
                                    controller.loadAgenda(force = true)
                                    scope.launch { drawerState.close() }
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
                                            .background(if (showAgenda) c.accent else Color.Transparent),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Icon(
                                        painterResource(KntIcons.CalendarToday),
                                        contentDescription = null,
                                        tint = if (showAgenda) c.accent else c.textSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(10.dp))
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
                                        Spacer(Modifier.width(8.dp))
                                    }
                                }
                            }
                        }
                        if (boardsSectionExpanded) {
                            itemsIndexed(st.boards, key = { _, b -> b.id }) { _, board ->
                                val active = !showAgenda && focusView == null && board.id == st.activeBoard?.id
                                val bAccent = parseHexColor(board.themeAccent, c.accent)
                                Surface(
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    color = if (active) bAccent.copy(alpha = if (c.dark) 0.18f else 0.11f) else Color.Transparent,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            focusView = null
                                            showAgenda = false
                                            controller.selectBoard(board.id)
                                            scope.launch { drawerState.close() }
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
                                                .background(if (active) bAccent else Color.Transparent),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        LanePrefixIcon(
                                            board.prefixMode,
                                            board.iconKind,
                                            board.iconValue,
                                            bAccent,
                                            iconSize = 16.dp,
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = board.name,
                                            color = if (active) (if (c.dark) Color.White else bAccent) else c.textSecondary,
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
                                                scope.launch { drawerState.close() }
                                            },
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Icon(
                                                painterResource(KntIcons.Edit),
                                                contentDescription = stringResource(Res.string.action_edit_named, board.name),
                                                tint = c.textMuted,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier.height(8.dp)) }
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp)
                                    .clip(RoundedCornerShape(KntRadii.rMd))
                                    .clickable { focusSectionExpanded = !focusSectionExpanded }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    stringResource(Res.string.nav_focus_section),
                                    color = c.textMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    painterResource(if (focusSectionExpanded) KntIcons.ExpandLess else KntIcons.ExpandMore),
                                    contentDescription = if (focusSectionExpanded) stringResource(Res.string.ui_collapse_focus) else stringResource(Res.string.ui_expand_focus),
                                    tint = c.textMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        if (focusSectionExpanded) {
                            item {
                                val selected = !showAgenda && focusView == FocusView.Session
                                val activeTimer = st.focus.state != FocusState.Idle
                                Surface(
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    color = if (selected) c.accentSoft else Color.Transparent,
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        controller.consumePendingOpenCard()
                                        showAgenda = false
                                        focusView = FocusView.Session
                                        scope.launch { drawerState.close() }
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
                                                .background(if (selected) c.accent else Color.Transparent),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Icon(painterResource(KntIcons.PlayArrow), contentDescription = null, tint = if (selected) c.accent else c.textSecondary, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            stringResource(Res.string.focus_nav_session),
                                            color = if (selected) c.textPrimary else c.textSecondary,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            fontSize = 14.sp,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (activeTimer) {
                                            Text(
                                                FocusTimerMachine.formatMmSs(st.focus.remainingSeconds),
                                                color = c.accent,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(end = 10.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            item {
                                val selected = !showAgenda && focusView == FocusView.Insights
                                Surface(
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    color = if (selected) c.accentSoft else Color.Transparent,
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        controller.consumePendingOpenCard()
                                        showAgenda = false
                                        focusView = FocusView.Insights
                                        controller.loadFocusStats(st.focusRangeDays)
                                        controller.loadFocusSessions(loadMore = false)
                                        scope.launch { drawerState.close() }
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
                                                .background(if (selected) c.accent else Color.Transparent),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Icon(painterResource(KntIcons.BarChart), contentDescription = null, tint = if (selected) c.accent else c.textSecondary, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            stringResource(Res.string.focus_nav_insights),
                                            color = if (selected) c.textPrimary else c.textSecondary,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            fontSize = 14.sp,
                                        )
                                    }
                                }
                            }
                            item {
                                val selected = !showAgenda && focusView == FocusView.History
                                Surface(
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    color = if (selected) c.accentSoft else Color.Transparent,
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        controller.consumePendingOpenCard()
                                        showAgenda = false
                                        focusView = FocusView.History
                                        controller.loadFocusSessions(loadMore = false)
                                        scope.launch { drawerState.close() }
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
                                                .background(if (selected) c.accent else Color.Transparent),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Icon(painterResource(KntIcons.History), contentDescription = null, tint = if (selected) c.accent else c.textSecondary, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            stringResource(Res.string.focus_nav_history),
                                            color = if (selected) c.textPrimary else c.textSecondary,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            fontSize = 14.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = c.borderSubtle, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

                    // Sync status footer (account identity lives in the top-bar account menu, not here)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val drawerSyncIcon = when {
                            st.isOffline -> KntIcons.WifiOff
                            st.lastSyncedAtMs <= 0L -> KntIcons.Sync
                            else -> KntIcons.CloudSync
                        }
                        val drawerSyncTint = ensureAccentContrast(
                            when {
                                st.isOffline -> c.warning
                                st.lastSyncedAtMs <= 0L -> c.textSecondary
                                else -> c.success
                            },
                            c.surface,
                            3f,
                        )
                        Icon(
                            painter = painterResource(drawerSyncIcon),
                            contentDescription = null,
                            tint = drawerSyncTint,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = syncStatusLabel(st.isOffline, st.lastSyncedAtMs),
                            color = c.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    HorizontalDivider(color = c.borderSubtle, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(KntRadii.rMd))
                            .clickable {
                                controller.consumePendingOpenCard()
                                scope.launch {
                                    drawerState.snapTo(DrawerValue.Closed)
                                    settingsLicensesOpen = false
                                    showSettingsPage = true
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            painterResource(KntIcons.Settings),
                            contentDescription = null,
                            tint = c.accent,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            stringResource(Res.string.settings_title),
                            color = c.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        },
    ) {
        // Root canvas with subtle board background preset (edge-to-edge behind system bars)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(c.bg),
        ) {
            if (!showAgenda && focusView == null && !showSettingsPage) {
                BoardBackgroundLayer(
                    presetId = st.activeBoard?.backgroundPreset,
                    boardAccent = boardAccent,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding(),
            ) {
                // 56dp Top App Bar with 2dp boardAccent bottom bar
                Surface(color = c.surface.copy(alpha = 0.94f)) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(painterResource(KntIcons.LeftPanelOpen), contentDescription = stringResource(Res.string.nav_boards), tint = c.textPrimary)
                            }
                            val activeBoard = st.activeBoard
                            if (showAgenda) {
                                Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                                    Text(
                                        text = stringResource(Res.string.agenda_title),
                                        color = c.textPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            } else if (focusView != null) {
                                Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp)) {
                                    Text(
                                        text = when (focusView) {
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
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(KntRadii.rMd))
                                        .clickable {
                                            editingBoard = activeBoard
                                            controller.clearFormError()
                                            showBoardSheet = true
                                        }
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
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
                                            text = activeBoard.name,
                                            color = c.textPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 16.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (activeBoard.description.isNotBlank()) {
                                            Text(
                                                text = activeBoard.description.replace('\n', ' '),
                                                color = c.textMuted,
                                                fontSize = 11.sp,
                                                lineHeight = 15.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = stringResource(Res.string.app_name),
                                    color = c.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            // Bell Reminders icon with numeric badge (9+ cap)
                            if (focusView == null && !showAgenda) {
                            IconButton(onClick = {
                                controller.refreshReminders()
                                showRemindersSheet = true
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
                            }

                            // Compact overflow menu keeping the phone top bar uncluttered
                            Box {
                                val hasActiveFilter = focusView == null && !showAgenda && !showSettingsPage &&
                                    (st.filterQuery.isNotEmpty() || st.filterTagIds.isNotEmpty())
                                IconButton(onClick = { showOverflowMenu = true }) {
                                    Box {
                                        Icon(
                                            painterResource(KntIcons.MoreVert),
                                            contentDescription = stringResource(Res.string.ui_board_actions),
                                            tint = if (hasActiveFilter) boardAccent else c.textSecondary,
                                        )
                                        if (hasActiveFilter) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .align(Alignment.TopEnd)
                                                    .clip(CircleShape)
                                                    .background(boardAccent),
                                            )
                                        }
                                    }
                                }
                                DropdownMenu(
                                    expanded = showOverflowMenu,
                                    onDismissRequest = { showOverflowMenu = false },
                                    containerColor = c.surface,
                                ) {
                                    ScrollableDropdownContent {
                                        if (focusView == null && !showAgenda && st.viewState == WorkspaceViewState.Board) {
                                            DropdownMenuItem(
                                                text = { Text(if (showSearch) stringResource(Res.string.ui_hide_search) else stringResource(Res.string.ui_search_cards), color = c.textPrimary) },
                                                leadingIcon = { Icon(painterResource(KntIcons.Search), contentDescription = null, tint = c.textSecondary) },
                                                onClick = {
                                                    showOverflowMenu = false
                                                    showSearch = !showSearch
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        if (st.filterTagIds.isNotEmpty()) stringResource(Res.string.filter_by_tags_count, st.filterTagIds.size)
                                                        else stringResource(Res.string.ui_filter_by_tags),
                                                        color = c.textPrimary,
                                                    )
                                                },
                                                leadingIcon = { Icon(painterResource(KntIcons.Tag), contentDescription = null, tint = if (st.filterTagIds.isNotEmpty()) boardAccent else c.textSecondary) },
                                                onClick = {
                                                    showOverflowMenu = false
                                                    showTagSheet = true
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(Res.string.ui_archived_cards), color = c.textPrimary) },
                                                leadingIcon = { Icon(painterResource(KntIcons.Archive), contentDescription = null, tint = c.textSecondary) },
                                                onClick = {
                                                    showOverflowMenu = false
                                                    controller.loadArchivedCards()
                                                    showArchiveSheet = true
                                                },
                                            )
                                            if (st.lanes.size > 1) {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(Res.string.ui_reorder_lanes), color = c.textPrimary) },
                                                    leadingIcon = { Icon(painterResource(KntIcons.SwapHoriz), contentDescription = null, tint = c.textSecondary) },
                                                    enabled = !st.isReadOnly,
                                                    onClick = {
                                                        showOverflowMenu = false
                                                        showReorderLanesDialog = true
                                                    },
                                                )
                                            }
                                            val boardTemplates = st.cards.filter { it.card.isTemplate }
                                            if (boardTemplates.isNotEmpty()) {
                                                DropdownMenuItem(
                                                    text = { Text("${stringResource(Res.string.card_template_badge)} (${boardTemplates.size})", color = c.textPrimary) },
                                                    leadingIcon = { Icon(painterResource(KntIcons.BookmarkBorder), contentDescription = null, tint = c.textSecondary) },
                                                    onClick = {
                                                        showOverflowMenu = false
                                                        showTemplatesDialog = true
                                                    },
                                                )
                                            }
                                        }
                                        DropdownMenuItem(
                                            text = { Text(if (isDark) stringResource(Res.string.ui_light_mode) else stringResource(Res.string.ui_dark_mode), color = c.textPrimary) },
                                            leadingIcon = {
                                                Icon(
                                                    painterResource(if (isDark) KntIcons.LightMode else KntIcons.DarkMode),
                                                    contentDescription = null,
                                                    tint = c.textSecondary,
                                                )
                                            },
                                            onClick = {
                                                showOverflowMenu = false
                                                onToggleTheme()
                                            },
                                        )
                                    }
                                }
                            }

                            AccountMenuButton(
                                userEmail = userEmail,
                                accountPortalUrl = accountPortalUrl,
                                boardAccent = c.accent,
                                onOpenSettings = {
                                    scope.launch {
                                        drawerState.snapTo(DrawerValue.Closed)
                                        settingsLicensesOpen = false
                                        showSettingsPage = true
                                    }
                                },
                                onSignOut = onSignOut,
                                modifier = Modifier.padding(end = 2.dp),
                            )
                        }
                        val topBarRuleColor = if (!showAgenda && focusView == null && !showSettingsPage) boardAccent else c.borderSubtle
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(topBarRuleColor),
                        )
                    }
                }

                // Expandable search bar
                AnimatedVisibility(
                    visible = showSearch && st.viewState == WorkspaceViewState.Board && focusView == null && !showAgenda,
                    enter = fadeIn(KntMotion.tweenSpec(KntMotion.modalMs, reducedMotion = reducedMotion)) +
                        expandVertically(KntMotion.tweenSpec(KntMotion.modalMs, reducedMotion = reducedMotion)),
                    exit = fadeOut(KntMotion.tweenSpec(KntMotion.modalMs, reducedMotion = reducedMotion)) +
                        shrinkVertically(KntMotion.tweenSpec(KntMotion.modalMs, reducedMotion = reducedMotion)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(c.surface)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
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

                // Offline read-only warning banner with retry action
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
                            TextButton(
                                onClick = { controller.loadWorkspace(st.activeBoard?.id) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            ) {
                                Text(stringResource(Res.string.ui_retry), color = c.warningText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Persistent in-app Due Reminder Banner (FEATURE.md §7)
                val firstDue = st.dueReminders.firstOrNull()
                if (firstDue != null && focusView == null && !showAgenda && !showSettingsPage) {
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
                                    text = firstDue.cardTitle ?: stringResource(Res.string.ui_reminder_due_now),
                                    color = c.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (firstDue.repeatRule != ReminderRepeat.None) stringResource(Res.string.reminder_due_now_with_rule, repeatRuleLabel(firstDue.repeatRule))
                                    else stringResource(Res.string.ui_reminder_due_now),
                                    color = c.textSecondary,
                                    fontSize = 11.sp,
                                )
                            }
                            TextButton(onClick = { controller.snoozeReminder10m(firstDue.id) }) {
                                Text(stringResource(Res.string.reminder_snooze_10m), fontSize = 11.sp, color = c.accentText)
                            }
                            if (st.dueReminders.size > 1) {
                                Text("+${st.dueReminders.size - 1}", color = c.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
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

                // Active Focus Timer pill (tap to reopen dedicated timer view)
                if (st.focus.state != FocusState.Idle && focusView != FocusView.Session) {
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
                                focusView = FocusView.Session
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(painterResource(KntIcons.PlayArrow), contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = FocusTimerMachine.formatMmSs(st.focus.remainingSeconds),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = c.accentText,
                                fontSize = 14.sp,
                            )
                            Text(
                                text = st.focus.cardTitle,
                                color = c.textPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (st.focus.state == FocusState.Completed) stringResource(Res.string.ui_completed_open) else stringResource(Res.string.ui_open_timer),
                                color = if (st.focus.state == FocusState.Completed) c.successText else c.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                // Agenda, Focus workspace or the 4 explicit board states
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
                                    onBackToBoard = { focusView = null },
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
                    WorkspaceViewState.Loading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = boardAccent)
                        }
                    }

                    WorkspaceViewState.Error -> {
                        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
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
                    }

                    WorkspaceViewState.Empty -> {
                        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                KntBrandMark(size = 52.dp)
                                Text(stringResource(Res.string.ui_welcome_to_vabotham), color = c.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    stringResource(Res.string.empty_workspace_body),
                                    color = c.textSecondary,
                                    fontSize = 13.sp,
                                )
                                Spacer(Modifier.height(4.dp))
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
                    }

                    WorkspaceViewState.Board -> {
                        val lanes = st.lanes.sortedBy { it.position }
                        if (lanes.isEmpty()) {
                            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(stringResource(Res.string.ui_no_lanes_on_this_board_yet), color = c.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    Button(
                                        onClick = {
                                            editingLane = null
                                            controller.clearFormError()
                                            showLaneSheet = true
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = boardAccent, contentColor = onAccentColor(boardAccent)),
                                    ) {
                                        Icon(painterResource(KntIcons.Add), contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(Res.string.ui_add_lane_button))
                                    }
                                }
                            }
                        } else {
                            key(st.activeBoard?.id) {
                                val pagerState = rememberPagerState(pageCount = { lanes.size })
                                val dragEdge = dragState.edgeDirection
                                val dragLaneId = dragState.activeLaneId
                                val draggingCardId = dragState.draggingCard?.cardId
                                LaunchedEffect(dragEdge, dragLaneId, draggingCardId, lanes) {
                                    if (dragEdge == 0 || dragLaneId == null || draggingCardId == null) return@LaunchedEffect
                                    val nextLaneId = adjacentLaneId(lanes, dragLaneId, dragEdge) ?: return@LaunchedEffect
                                    val nextIndex = lanes.indexOfFirst { it.id == nextLaneId }
                                    if (nextIndex < 0) return@LaunchedEffect
                                    delay(if (reducedMotion) 120L else 380L)
                                    if (dragState.draggingCard?.cardId != draggingCardId ||
                                        dragState.edgeDirection != dragEdge ||
                                        dragState.activeLaneId != dragLaneId
                                    ) {
                                        return@LaunchedEffect
                                    }
                                    dragState.edgeDirection = 0
                                    dragState.edgeArmed = false
                                    dragState.pageSwitchInProgress = true
                                    val job = scope.launch(start = CoroutineStart.LAZY) {
                                        try {
                                            if (pagerState.currentPage != nextIndex ||
                                                pagerState.currentPageOffsetFraction != 0f
                                            ) {
                                                if (reducedMotion) pagerState.scrollToPage(nextIndex)
                                                else pagerState.animateScrollToPage(nextIndex)
                                            }
                                            withFrameNanos { }
                                            val latest = dragState.draggingCard
                                            if (latest != null && latest.cardId == draggingCardId) {
                                                dragState.cardTarget = if (
                                                    dragState.pagerBounds.containsPointer(latest.pointerRoot)
                                                ) {
                                                    computeCardDropTargetInLane(
                                                        laneId = nextLaneId,
                                                        pointerY = latest.pointerRoot.y,
                                                        draggedId = latest.cardId,
                                                        cards = dragState.cards,
                                                        cardBounds = dragState.cardBounds,
                                                        queryLower = dragState.queryLower,
                                                        filterTagIds = dragState.filterTagIds,
                                                    )
                                                } else {
                                                    null
                                                }
                                                dragState.activeLaneId = nextLaneId
                                            }
                                        } finally {
                                            if (dragState.draggingCard?.cardId == draggingCardId) {
                                                dragState.pageSwitchInProgress = false
                                                dragState.pageSwitchJob = null
                                                updateCardDragTarget()
                                            }
                                        }
                                    }
                                    dragState.pageSwitchJob = job
                                    job.start()
                                }

                                LaunchedEffect(dragState.pendingPagerLaneId, lanes) {
                                    val targetLaneId = dragState.pendingPagerLaneId ?: return@LaunchedEffect
                                    try {
                                        if (dragState.draggingCard == null) {
                                            val targetIndex = lanes.indexOfFirst { it.id == targetLaneId }
                                            if (targetIndex >= 0 &&
                                                (pagerState.currentPage != targetIndex ||
                                                    pagerState.currentPageOffsetFraction != 0f)
                                            ) {
                                                withContext(NonCancellable) {
                                                    pagerState.scrollToPage(targetIndex)
                                                }
                                            }
                                        }
                                    } finally {
                                        if (dragState.pendingPagerLaneId == targetLaneId) {
                                            dragState.pendingPagerLaneId = null
                                        }
                                    }
                                }

                                LaunchedEffect(pagerState.currentPage, lanes) {
                                    activePagerLaneId = lanes.getOrNull(pagerState.currentPage.coerceIn(0, lanes.lastIndex))?.id
                                }
                                val laneOrderKey = lanes.map { it.id }
                                LaunchedEffect(laneOrderKey) {
                                    val followId = pendingFollowLaneId ?: return@LaunchedEffect
                                    val newIdx = lanes.indexOfFirst { it.id == followId }
                                    if (newIdx >= 0 && newIdx != pendingFollowFromIdx) {
                                        pendingFollowLaneId = null
                                        pendingFollowFromIdx = -1
                                        if (newIdx != pagerState.currentPage) {
                                            pagerState.scrollToPage(newIdx)
                                        }
                                    } else if (newIdx < 0) {
                                        pendingFollowLaneId = null
                                        pendingFollowFromIdx = -1
                                    }
                                }

                                // Single list header: swipeable list tabs + current-list actions
                                val currentTabIndex = pagerState.currentPage.coerceIn(0, lanes.lastIndex)
                                val currentLane = lanes[currentTabIndex]
                                val tabListState = rememberLazyListState()
                                LaunchedEffect(pagerState.currentPage, laneOrderKey) {
                                    if (lanes.isEmpty()) return@LaunchedEffect
                                    val target = pagerState.currentPage.coerceIn(0, lanes.lastIndex)
                                    val info = tabListState.layoutInfo
                                    val selectedVisible = info.visibleItemsInfo.any { item ->
                                        item.index == target &&
                                            item.offset >= info.viewportStartOffset &&
                                            item.offset + item.size <= info.viewportEndOffset
                                    }
                                    if (!selectedVisible) {
                                        if (reducedMotion) tabListState.scrollToItem(target)
                                        else tabListState.animateScrollToItem(target)
                                    }
                                }
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().heightIn(min = KntSizes.touchTarget),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        LazyRow(
                                            state = tabListState,
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = KntSizes.touchTarget)
                                                .kntHorizontalScrollbar(tabListState)
                                                .selectableGroup(),
                                            contentPadding = PaddingValues(start = 12.dp, end = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            itemsIndexed(lanes, key = { _, lane -> lane.id }) { idx, lane ->
                                                val count = st.cards.count { it.card.laneId == lane.id && !it.card.isTemplate }
                                                MobileLaneTab(
                                                    lane = lane,
                                                    count = count,
                                                    selected = pagerState.currentPage == idx,
                                                    boardAccent = boardAccent,
                                                    onClick = {
                                                        scope.launch {
                                                            if (reducedMotion) pagerState.scrollToPage(idx) else pagerState.animateScrollToPage(idx)
                                                        }
                                                    },
                                                )
                                            }
                                            item(key = "add_lane") {
                                                Row(
                                                    modifier = Modifier
                                                        .heightIn(min = KntSizes.touchTarget)
                                                        .clip(RoundedCornerShape(KntRadii.rMd))
                                                        .clickable {
                                                            editingLane = null
                                                            controller.clearFormError()
                                                            showLaneSheet = true
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Icon(painterResource(KntIcons.Add), contentDescription = null, modifier = Modifier.size(16.dp), tint = c.textMuted)
                                                    Text(stringResource(Res.string.ui_lane), color = c.textMuted, fontSize = 13.sp)
                                                }
                                            }
                                        }
                                        val laneMenuLabel = stringResource(Res.string.ui_lane_options)
                                        var laneMenuOpen by remember(currentLane.id) { mutableStateOf(false) }
                                        Box(modifier = Modifier.padding(end = 4.dp)) {
                                            IconButton(
                                                onClick = { laneMenuOpen = true },
                                                modifier = Modifier.size(KntSizes.touchTarget),
                                            ) {
                                                Icon(painterResource(KntIcons.MoreVert), contentDescription = "$laneMenuLabel: ${currentLane.name}", tint = c.textMuted, modifier = Modifier.size(16.dp))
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
                                                            editingLane = currentLane
                                                            controller.clearFormError()
                                                            showLaneSheet = true
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(Res.string.ui_move_lane_left), color = c.textPrimary) },
                                                        leadingIcon = { Icon(painterResource(KntIcons.ArrowBack), contentDescription = null, tint = c.textSecondary) },
                                                        enabled = !st.isReadOnly && currentTabIndex > 0,
                                                        onClick = {
                                                            laneMenuOpen = false
                                                            pendingFollowLaneId = currentLane.id
                                                            pendingFollowFromIdx = currentTabIndex
                                                            controller.moveLane(currentLane.id, true)
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(Res.string.ui_move_lane_right), color = c.textPrimary) },
                                                        leadingIcon = { Icon(painterResource(KntIcons.ArrowForward), contentDescription = null, tint = c.textSecondary) },
                                                        enabled = !st.isReadOnly && currentTabIndex < lanes.lastIndex,
                                                        onClick = {
                                                            laneMenuOpen = false
                                                            pendingFollowLaneId = currentLane.id
                                                            pendingFollowFromIdx = currentTabIndex
                                                            controller.moveLane(currentLane.id, false)
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(if (currentLane.isCollapsed) stringResource(Res.string.ui_expand_lane) else stringResource(Res.string.ui_collapse_lane), color = c.textPrimary) },
                                                        leadingIcon = { Icon(painterResource(KntIcons.Menu), contentDescription = null, tint = c.textSecondary) },
                                                        onClick = {
                                                            laneMenuOpen = false
                                                            controller.setLaneCollapsed(currentLane.id, !currentLane.isCollapsed)
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    HorizontalDivider(color = c.borderSubtle)
                                }

                                HorizontalPager(
                                    state = pagerState,
                                    key = { lanes.getOrNull(it)?.id ?: it },
                                    userScrollEnabled = dragState.draggingCard == null,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .onGloballyPositioned { dragState.pagerBounds = it.boundsInRoot() },
                                ) { page ->
                                    val lane = lanes.getOrNull(page) ?: return@HorizontalPager
                                    DisposableEffect(lane.id) {
                                        onDispose { laneListBounds.remove(lane.id) }
                                    }
                                    val lAccent = parseHexColor(lane.accentColor, boardAccent)
                                    val allLaneCards = st.cards
                                        .filter { it.card.laneId == lane.id && !it.card.isTemplate }
                                        .sortedBy { it.card.position }
                                    val laneCards = allLaneCards
                                        .filter { Validation.cardMatchesFilter(it, queryLower, st.filterTagIds) }
                                    val draggingCard = dragState.draggingCard
                                    val isCardDropLane = draggingCard != null && dragState.cardTarget?.laneId == lane.id
                                    val showDropIndicator = isCardDropLane && draggingCard.moved == true
                                    val dropColor = if (lane.isDone) c.success else boardAccent
                                    val dropTint = dropColor.copy(alpha = if (c.dark) 0.10f else 0.07f)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(if (isCardDropLane) dropTint else Color.Transparent)
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                    ) {
                                        if (lane.isCollapsed) {
                                            Surface(
                                                shape = RoundedCornerShape(KntRadii.panel),
                                                color = if (isCardDropLane && lane.isDone) c.doneCardBg else c.laneBg.copy(alpha = 0.72f),
                                                border = BorderStroke(
                                                    if (isCardDropLane) 1.5.dp else 1.dp,
                                                    if (isCardDropLane) dropColor else c.borderSubtle,
                                                ),
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).clickable {
                                                    controller.setLaneCollapsed(lane.id, false)
                                                },
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(20.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    if (lanePrefixVisible(lane.prefixMode)) {
                                                        LanePrefixIcon(lane.prefixMode, lane.iconKind, lane.iconValue, lAccent, iconSize = 14.dp)
                                                    }
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(lane.name, color = c.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                                        Text(pluralStringResource(Res.plurals.cards_tap_expand, allLaneCards.size, allLaneCards.size), color = c.textMuted, fontSize = 12.sp)
                                                    }
                                                    Icon(painterResource(KntIcons.Menu), contentDescription = stringResource(Res.string.ui_expand_lane), tint = c.textMuted, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        } else if (laneCards.isEmpty()) {
                                            Surface(
                                                shape = RoundedCornerShape(KntRadii.panel),
                                                color = if (isCardDropLane && lane.isDone) c.doneCardBg else c.laneBg.copy(alpha = 0.72f),
                                                border = BorderStroke(
                                                    if (isCardDropLane) 1.5.dp else 1.dp,
                                                    if (isCardDropLane) dropColor else c.borderSubtle,
                                                ),
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(24.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    if (showDropIndicator) {
                                                        Text(
                                                            stringResource(Res.string.ui_drop_in_a_lane),
                                                            color = if (lane.isDone) c.successText else boardAccent,
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                        )
                                                    }
                                                    Text(
                                                        if (allLaneCards.isNotEmpty()) stringResource(Res.string.ui_no_cards_match_your_filters) else stringResource(Res.string.empty_lane_cards_named, lane.name),
                                                        color = c.textMuted,
                                                        fontSize = 13.sp,
                                                    )
                                                    OutlinedButton(
                                                        onClick = {
                                                            editingCardId = null
                                                            newCardLaneId = lane.id
                                                            controller.clearFormError()
                                                            controller.clearCardReminders()
                                                            showCardSheet = true
                                                        },
                                                        border = BorderStroke(1.dp, c.border),
                                                    ) {
                                                        Icon(painterResource(KntIcons.Add), contentDescription = null, modifier = Modifier.size(16.dp), tint = boardAccent)
                                                        Spacer(Modifier.width(4.dp))
                                                        Text(stringResource(Res.string.ui_add_card), color = c.textPrimary, fontSize = 12.sp)
                                                    }
                                                }
                                            }
                                        } else {
                                            val laneCardsListState = rememberLazyListState()
                                            LazyColumn(
                                                state = laneCardsListState,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .kntVerticalScrollbar(laneCardsListState)
                                                    .onGloballyPositioned { laneListBounds[lane.id] = it.boundsInRoot() },
                                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                                contentPadding = PaddingValues(bottom = 84.dp),
                                            ) {
                                                itemsIndexed(laneCards, key = { _, cv -> cv.card.id }) { _, cv ->
                                                    val reminderCount = st.reminders.count { it.cardId == cv.card.id && it.dismissedAt == null }
                                                    val target = dragState.cardTarget
                                                    val showAbove = showDropIndicator && target?.afterId == cv.card.id
                                                    val showBelow = showDropIndicator &&
                                                        target?.beforeId == cv.card.id &&
                                                        target.afterId != null &&
                                                        !cardBounds.containsKey(target.afterId)
                                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        if (showAbove) {
                                                            MobileDropIndicator(color = dropColor)
                                                        }
                                                        TaskCard(
                                                            cv = cv,
                                                            tagMap = tagMap,
                                                            reminderCount = reminderCount,
                                                            isDoneLane = lane.isDone,
                                                            onComplete = { completeCard(cv.card.id) },
                                                            onClick = {
                                                                editingCardId = cv.card.id
                                                                newCardLaneId = lane.id
                                                                controller.clearFormError()
                                                                controller.loadCardReminders(cv.card.id)
                                                                showCardSheet = true
                                                            },
                                                            onLongClickOrMove = { moveSheetCardId = cv.card.id },
                                                            readOnly = st.isReadOnly,
                                                            dragEnabled = !st.isReadOnly && !cv.card.isArchived && !cv.card.isTemplate,
                                                            isDragging = draggingCard?.cardId == cv.card.id,
                                                            isPressed = dragState.pressedCardId == cv.card.id,
                                                            onBoundsChanged = { rect, token ->
                                                                cardBounds[cv.card.id] = rect
                                                                cardBoundsTokens[cv.card.id] = token
                                                            },
                                                            onBoundsRemoved = { id, bounds, token ->
                                                                if (cardBoundsTokens[id] === token) {
                                                                    if (cardBounds[id] == bounds) cardBounds.remove(id)
                                                                    cardBoundsTokens.remove(id)
                                                                }
                                                            },
                                                            onDuplicate = { duplicateSourceCard = cv },
                                                            onArchive = { controller.setCardArchived(cv.card.id, true) },
                                                            onDelete = { controller.deleteCard(cv.card.id) },
                                                            arrivalToken = if (arrivalFeedback?.cardId == cv.card.id) arrivalFeedback?.token ?: 0 else 0,
                                                            arrivalCompleted = arrivalFeedback?.cardId == cv.card.id && arrivalFeedback?.completed == true,
                                                            onArrivalFinished = { token ->
                                                                if (arrivalFeedback?.token == token) arrivalFeedback = null
                                                            },
                                                        )
                                                        if (showBelow) {
                                                            MobileDropIndicator(color = dropColor)
                                                        }
                                                    }
                                                }
                                                if (showDropIndicator && dragState.cardTarget?.afterId == null) {
                                                    item(key = "drop_append_${lane.id}") {
                                                        MobileDropIndicator(
                                                            color = dropColor,
                                                            modifier = Modifier.padding(bottom = 2.dp),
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
                }
            }

            // Floating Add Card button on active lane
            if (focusView == null && !showAgenda && st.viewState == WorkspaceViewState.Board && st.lanes.isNotEmpty()) {
                FloatingActionButton(
                    onClick = {
                        editingCardId = null
                        newCardLaneId = activePagerLaneId ?: st.lanes.first().id
                        controller.clearFormError()
                        controller.clearCardReminders()
                        showCardSheet = true
                    },
                    containerColor = boardAccent,
                    contentColor = onAccentColor(boardAccent),
                    shape = RoundedCornerShape(KntRadii.rLg),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 18.dp, bottom = 18.dp),
                ) {
                    Icon(painterResource(KntIcons.Add), contentDescription = stringResource(Res.string.ui_add_card_fab))
                }
            }

            // Floating Undo / Toast Pill (FEATURE.md §7)
            val toast = st.toast
            if (toast != null) {
                val toastBg = if (toast.isError) c.danger else if (c.dark) Color(0xFF1E2230) else Color(0xFF111827)
                val toastFg = onAccentColor(toastBg)
                val toastActionFg = if (toast.isError) toastFg else Color(0xFFA5B4FC)
                Surface(
                    shape = RoundedCornerShape(KntRadii.rPill),
                    color = toastBg,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 22.dp, start = 20.dp, end = 86.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = localizedUiMessage(toast.message),
                            color = toastFg,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (toast.canUndo) {
                            Text(
                                text = stringResource(Res.string.ui_undo),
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
                                text = stringResource(Res.string.ui_redo),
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
        }
    }
    }
    }

    if (showSettingsPage) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(c.bg)
                .safeDrawingPadding(),
        ) {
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
                showLogPath = false,
                includeDesktopOnlyLicenses = false,
                onNotificationsEnabledChanged = controller::onNotificationsConsentChanged,
                onSendFeedback = { showFeedbackDialog = true },
                onSignOut = onSignOut,
                onExportData = { controller.exportData() },
                onDeleteAccount = { controller.deleteAccount() },
                onBack = {
                    settingsLicensesOpen = false
                    showSettingsPage = false
                },
                isOffline = st.isOffline,
                toast = st.toast,
                onDismissToast = controller::dismissToast,
                onUndoToast = controller::undo,
                onRedoToast = controller::redo,
            )
        }
    }
    val draggingCard = dragState.draggingCard
    if (draggingCard != null) {
        val x = draggingCard.pointerRoot.x - draggingCard.grabOffset.x - dragState.rootBounds.left
        val y = draggingCard.pointerRoot.y - draggingCard.grabOffset.y - dragState.rootBounds.top
        val proxyWidth = if (draggingCard.widthPx > 0f) {
            with(density) { draggingCard.widthPx.toDp() }
        } else {
            280.dp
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
                    text = draggingCard.title,
                    color = c.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(Res.string.ui_drop_in_a_lane),
                    color = c.textMuted,
                    fontSize = 11.sp,
                )
            }
        }
    }
    }

    // ── Modals & Bottom Sheets ───────────────────────────────────────────────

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

    val currentCardSheetSnapshot = if (showCardSheet && (editingCardId == null || editingCardLive != null)) {
        val laneObj = st.lanes.firstOrNull { it.id == (editingCardLive?.card?.laneId ?: newCardLaneId) }
            ?: st.lanes.firstOrNull()
        MobileCardSheetSnapshot(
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
    val cardSheetSnapshot = currentCardSheetSnapshot ?: lastCardSheetSnapshot
    SideEffect {
        if (currentCardSheetSnapshot != null) lastCardSheetSnapshot = currentCardSheetSnapshot
    }
    if (showCardSheet && cardSheetSnapshot != null) {
        CardDetailSheet(
            editing = cardSheetSnapshot.editing,
            laneName = cardSheetSnapshot.laneName,
            laneAccentHex = cardSheetSnapshot.laneAccentHex,
            lanePrefixMode = cardSheetSnapshot.lanePrefixMode,
            laneIconKind = cardSheetSnapshot.laneIconKind,
            laneIconValue = cardSheetSnapshot.laneIconValue,
            tags = st.tags,
            cardReminders = st.cardReminders,
            focus = cardSheetSnapshot.focus,
            boardAccent = cardSheetSnapshot.boardAccent,
            readOnly = cardSheetSnapshot.readOnly,
            focusCardTotalSeconds = cardSheetSnapshot.focusCardTotalSeconds,
            isSaving = cardSheetSnapshot.isSaving,
            isSavingReminder = cardSheetSnapshot.isSavingReminder,
            serverError = cardSheetSnapshot.serverError,
            reminderError = cardSheetSnapshot.reminderError,
            onClearError = controller::clearFormError,
            onCreateCard = { title, desc, due, tags, cl ->
                val targetLane = cardSheetSnapshot.laneId ?: return@CardDetailSheet false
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
                focusView = FocusView.Session
            },
            onOpenFocusTimer = {
                controller.consumePendingOpenCard()
                showAgenda = false
                focusView = FocusView.Session
            },
            onPauseFocus = controller::pauseFocus,
            onResumeFocus = controller::resumeFocus,
            onResetFocus = controller::resetFocus,
            onToggleArchive = { cardId, archive ->
                controller.setCardArchived(cardId, archive) { cardSheetCloseRequest++ }
            },
            onDuplicateCard = { cv ->
                duplicateSourceCard = cv
            },
            onToggleTemplate = { cardId, isTemplate ->
                controller.setCardTemplate(cardId, isTemplate) { cardSheetCloseRequest++ }
            },
            isDoneLane = st.lanes.firstOrNull { it.id == cardSheetSnapshot.laneId }?.isDone == true,
            onCompleteCard = { cardId ->
                completeCard(cardId)
                cardSheetCloseRequest++
            },
            onDeleteCard = { cardId ->
                controller.deleteCard(cardId) { cardSheetCloseRequest++ }
            },
            onDismiss = {
                showCardSheet = false
                editingCardId = null
                lastCardSheetSnapshot = null
            },
            closeRequestKey = cardSheetCloseRequest,
        )
    }

    // Move / Reorder Card sheet (mobile-friendly drag replacement)
    moveSheetCard?.let { cv ->
        val laneCards = st.cards.filter { it.card.laneId == cv.card.laneId && !it.card.isTemplate }.sortedBy { it.card.position }
        val idx = laneCards.indexOfFirst { it.card.id == cv.card.id }
        ModalBottomSheet(
            onDismissRequest = { moveSheetCardId = null },
            shape = KntRadii.bottomSheetShape,
            containerColor = c.surface,
        ) {
            val moveSheetScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .kntVerticalScrollbar(moveSheetScrollState)
                    .verticalScroll(moveSheetScrollState)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(Res.string.move_card_named, cv.card.title), color = c.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = idx > 0,
                        onClick = {
                            val beforeId = if (idx >= 2) laneCards[idx - 2].card.id else null
                            val afterId = laneCards[idx - 1].card.id
                            controller.moveCard(cv.card.id, cv.card.laneId, beforeId, afterId)
                            moveSheetCardId = null
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(painterResource(KntIcons.ArrowUpward), contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(Res.string.ui_move_up))
                    }
                    OutlinedButton(
                        enabled = idx >= 0 && idx < laneCards.lastIndex,
                        onClick = {
                            val beforeId = laneCards[idx + 1].card.id
                            val afterId = if (idx + 2 < laneCards.size) laneCards[idx + 2].card.id else null
                            controller.moveCard(cv.card.id, cv.card.laneId, beforeId, afterId)
                            moveSheetCardId = null
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(painterResource(KntIcons.ArrowDownward), contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(Res.string.ui_move_down))
                    }
                }
                HorizontalDivider(color = c.borderSubtle, modifier = Modifier.padding(vertical = 4.dp))
                Text(stringResource(Res.string.ui_move_to_lane_heading), color = c.textMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                st.lanes.filterNot { it.id == cv.card.laneId }.forEach { dest ->
                    val tailId = st.cards.filter { it.card.laneId == dest.id && !it.card.isTemplate }.maxByOrNull { it.card.position }?.card?.id
                    Surface(
                        shape = RoundedCornerShape(KntRadii.rMd),
                        color = if (dest.isDone) c.doneCardBg else c.surfaceAlt,
                        border = if (dest.isDone) BorderStroke(1.dp, c.doneCardBorder) else null,
                        modifier = Modifier.fillMaxWidth().clickable {
                            moveTaskWithFeedback(cv.card.id, dest.id, tailId, null, completed = dest.isDone)
                            moveSheetCardId = null
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (dest.isDone) {
                                Icon(
                                    painterResource(KntIcons.CheckCircle),
                                    contentDescription = null,
                                    tint = c.success,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                            } else {
                                Box(Modifier.size(9.dp).clip(CircleShape).background(parseHexColor(dest.accentColor, boardAccent)))
                                Spacer(Modifier.width(10.dp))
                            }
                            Text(dest.name, color = if (dest.isDone) c.successText else c.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            if (dest.isDone) {
                                Text(
                                    stringResource(Res.string.ui_mark_complete),
                                    color = c.successText,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(end = 6.dp),
                                )
                            }
                            Icon(painterResource(KntIcons.ArrowForward), contentDescription = null, tint = if (dest.isDone) c.success else c.textMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                }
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

    // Tag Filter & Manage Sheet
    if (showTagSheet) {
        var newName by remember { mutableStateOf("") }
        var newColor by remember { mutableStateOf(KntAccentPresets[2].hex) }
        var tagLocalError by remember { mutableStateOf<String?>(null) }
        val activeTagError = tagLocalError ?: tagErrorText
        ModalBottomSheet(
            onDismissRequest = { showTagSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = KntRadii.bottomSheetShape,
            containerColor = c.surface,
        ) {
            val tagSheetScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .kntVerticalScrollbar(tagSheetScrollState)
                    .verticalScroll(tagSheetScrollState)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.ui_filter_by_tags_title), color = c.textPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                    if (st.filterTagIds.isNotEmpty()) {
                        TextButton(onClick = controller::clearFilters) { Text(stringResource(Res.string.ui_clear), color = boardAccent) }
                    }
                }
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
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(tCol))
                                Spacer(Modifier.width(10.dp))
                                Text(tag.name, color = c.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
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
        }
    }

    // Bell Reminders Sheet
    if (showRemindersSheet) {
        ModalBottomSheet(
            onDismissRequest = { showRemindersSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = KntRadii.bottomSheetShape,
            containerColor = c.surface,
        ) {
            val remSheetScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .kntVerticalScrollbar(remSheetScrollState)
                    .verticalScroll(remSheetScrollState)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(Res.string.ui_reminders), color = c.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                if (st.reminders.isEmpty()) {
                    Text(stringResource(Res.string.ui_no_active_reminders), color = c.textMuted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 12.dp))
                } else {
                    st.reminders.forEach { r ->
                        val due = UtcTime.isReminderDue(r)
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rLg),
                            color = if (due) c.accentSoft else c.surfaceAlt,
                            border = BorderStroke(1.dp, if (due) boardAccent else c.border),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        r.cardTitle ?: stringResource(Res.string.ui_task_reminder),
                                        color = c.textPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (due) {
                                        Surface(shape = RoundedCornerShape(KntRadii.rPill), color = c.dangerSoft) {
                                            Text(stringResource(Res.string.ui_due_now), color = c.dangerText, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                                        }
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        formatLocalDateTimeAmPm(r.snoozedUntil ?: r.triggerAt),
                                        color = c.textSecondary,
                                        fontSize = 12.sp,
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                        if (r.repeatRule != ReminderRepeat.None) {
                                            Icon(painterResource(KntIcons.Repeat), contentDescription = null, tint = boardAccent, modifier = Modifier.size(13.dp))
                                        }
                                        Text(repeatRuleLabel(r.repeatRule), color = c.accentText, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (due) {
                                        TextButton(onClick = { controller.snoozeReminder10m(r.id) }) { Text(stringResource(Res.string.ui_10_min), fontSize = 12.sp) }
                                    }
                                    if (due || r.repeatRule != ReminderRepeat.None) {
                                        TextButton(onClick = { controller.dismissReminder(r.id) }) {
                                            Text(reminderDismissLabel(r.repeatRule), fontSize = 12.sp, color = boardAccent)
                                        }
                                    }
                                    Spacer(Modifier.weight(1f))
                                    IconButton(onClick = { controller.deleteReminder(r.id) }, modifier = Modifier.size(KntSizes.compactTouchTarget)) {
                                        Icon(painterResource(KntIcons.DeleteOutline), contentDescription = stringResource(Res.string.ui_delete), tint = c.textMuted, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Archive Sheet
    if (showTemplatesDialog) {
        val boardTemplates = st.cards.filter { it.card.isTemplate }.sortedBy { it.card.position }
        TemplatesManagerDialog(
            templates = boardTemplates,
            boardAccent = boardAccent,
            readOnly = st.isReadOnly,
            onDismiss = { showTemplatesDialog = false },
            onUseTemplate = { tpl ->
                showTemplatesDialog = false
                duplicateSourceCard = tpl
            },
            onEditTemplate = { tpl ->
                showTemplatesDialog = false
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
                    cardSheetCloseRequest++
                }
            },
        )
    }
    if (showArchiveSheet) {
        ModalBottomSheet(
            onDismissRequest = { showArchiveSheet = false },
            shape = KntRadii.bottomSheetShape,
            containerColor = c.surface,
        ) {
            val archiveSheetScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .kntVerticalScrollbar(archiveSheetScrollState)
                    .verticalScroll(archiveSheetScrollState)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(Res.string.ui_archived_cards_title), color = c.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                if (st.archivedCards.isEmpty() && st.archivedLoading) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = boardAccent, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                    }
                } else if (st.archivedCards.isEmpty()) {
                    Text(stringResource(Res.string.ui_no_archived_cards_on_this_board), color = c.textMuted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 12.dp))
                } else {
                    st.archivedCards.forEach { cv ->
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rMd),
                            color = c.surfaceAlt,
                            border = BorderStroke(1.dp, c.border),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(cv.card.title, color = c.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                if (st.archivedHasMore) {
                    OutlinedButton(
                        enabled = !st.archivedLoading,
                        onClick = { controller.loadMoreArchivedCards() },
                        border = BorderStroke(1.dp, c.border),
                        shape = RoundedCornerShape(KntRadii.rMd),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (st.archivedLoading) stringResource(Res.string.ui_loading) else stringResource(Res.string.ui_load_more), color = c.textPrimary, fontSize = 13.sp)
                    }
                }
            }
        }
    }

    st.recoveredFocus?.let { rec ->
        FocusRecoveredDialog(
            record = rec,
            boardAccent = c.accent,
            onResume = {
                controller.resumeRecoveredFocus()
                focusView = FocusView.Session
            },
            onSaveElapsed = { controller.saveRecoveredFocus() },
            onDiscard = { controller.discardRecoveredFocus() },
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

    if (showReorderLanesDialog) {
        val sortedLanes = st.lanes.sortedBy { it.position }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showReorderLanesDialog = false },
            containerColor = c.surface,
            title = { Text(stringResource(Res.string.ui_reorder_lanes), color = c.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                val reorderScrollState = rememberScrollState()
                Column(
                    modifier = Modifier.heightIn(max = 420.dp).kntVerticalScrollbar(reorderScrollState).verticalScroll(reorderScrollState),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    sortedLanes.forEachIndexed { idx, lane ->
                        val lAccent = parseHexColor(lane.accentColor, boardAccent)
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rMd),
                            color = c.surfaceAlt,
                            border = BorderStroke(1.dp, c.borderSubtle),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (lanePrefixVisible(lane.prefixMode)) {
                                    LanePrefixIcon(lane.prefixMode, lane.iconKind, lane.iconValue, lAccent, iconSize = 14.dp)
                                }
                                Text(
                                    lane.name,
                                    color = c.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    enabled = !st.isReadOnly && idx > 0,
                                    onClick = {
                                        pendingFollowLaneId = lane.id
                                        pendingFollowFromIdx = idx
                                        controller.moveLane(lane.id, moveLeft = true)
                                    },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(painterResource(KntIcons.ArrowUpward), contentDescription = stringResource(Res.string.ui_move_lane_left), tint = if (!st.isReadOnly && idx > 0) c.textPrimary else c.textMuted, modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    enabled = !st.isReadOnly && idx < sortedLanes.lastIndex,
                                    onClick = {
                                        pendingFollowLaneId = lane.id
                                        pendingFollowFromIdx = idx
                                        controller.moveLane(lane.id, moveLeft = false)
                                    },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(painterResource(KntIcons.ArrowDownward), contentDescription = stringResource(Res.string.ui_move_lane_right), tint = if (!st.isReadOnly && idx < sortedLanes.lastIndex) c.textPrimary else c.textMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showReorderLanesDialog = false }) {
                    Text(stringResource(Res.string.ui_done), color = boardAccent)
                }
            },
        )
    }
    FirstRunConsentHost(
        accountKey = st.userId,
        onFlushDiagnostics = controller::flushClientDiagnostics,
        onNotificationsEnabledChanged = controller::onNotificationsConsentChanged,
    )
}

@Composable
private fun MobileLaneTab(
    lane: Lane,
    count: Int,
    selected: Boolean,
    boardAccent: Color,
    onClick: () -> Unit,
) {
    val c = KntTheme.colors
    val lAccent = parseHexColor(lane.accentColor, boardAccent)
    val wipLimit = lane.wipLimit
    val overWip = wipLimit != null && count > wipLimit
    val overLimitLabel = stringResource(Res.string.ui_over_card_limit)
    val countText = wipLimit?.let { "$count/$it" } ?: "$count"
    val iconTint = if (lane.isDone) c.success else lAccent
    Column(
        modifier = Modifier
            .heightIn(min = KntSizes.touchTarget)
            .clip(RoundedCornerShape(KntRadii.rMd))
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (lanePrefixVisible(lane.prefixMode)) {
                LanePrefixIcon(lane.prefixMode, lane.iconKind, lane.iconValue, iconTint, iconSize = 14.dp)
            } else if (lane.isDone) {
                Icon(
                    painterResource(KntIcons.CheckCircle),
                    contentDescription = stringResource(Res.string.ui_done),
                    tint = c.success,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = lane.name,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) {
                    if (lane.isDone) c.successText else c.textPrimary
                } else {
                    c.textSecondary
                },
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 128.dp),
            )
            if (lane.isDone && lanePrefixVisible(lane.prefixMode) && lane.iconValue != "check-circle") {
                Icon(
                    painterResource(KntIcons.CheckCircle),
                    contentDescription = stringResource(Res.string.ui_done),
                    tint = c.success,
                    modifier = Modifier.size(12.dp),
                )
            }
            Surface(
                shape = RoundedCornerShape(KntRadii.rPill),
                color = if (overWip) c.dangerSoft else c.surfaceAlt,
            ) {
                Text(
                    text = countText,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = if (overWip) c.dangerText else c.textMuted,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .then(
                            if (overWip) {
                                Modifier.clearAndSetSemantics {
                                    contentDescription = "$overLimitLabel: $countText"
                                }
                            } else {
                                Modifier
                            },
                        ),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .width(28.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(KntRadii.rPill))
                .background(if (selected) boardAccent else Color.Transparent),
        )
    }
}

@Composable
private fun MobileDropIndicator(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(KntRadii.rPill))
            .background(color),
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun TaskCard(
    cv: CardView,
    tagMap: Map<String, Tag>,
    reminderCount: Int,
    isDoneLane: Boolean,
    onClick: () -> Unit,
    onLongClickOrMove: () -> Unit,
    onComplete: () -> Unit = {},
    readOnly: Boolean = false,
    dragEnabled: Boolean = false,
    isDragging: Boolean = false,
    isPressed: Boolean = false,
    onBoundsChanged: (Rect, Any) -> Unit = { _, _ -> },
    onBoundsRemoved: (String, Rect, Any) -> Unit = { _, _, _ -> },
    onDuplicate: () -> Unit = {},
    onArchive: () -> Unit = {},
    onDelete: () -> Unit = {},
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
    var lastBounds by remember(cv.card.id) { mutableStateOf<Rect?>(null) }
    val boundsToken = remember(cv.card.id) { Any() }
    var cardFocused by remember(cv.card.id) { mutableStateOf(false) }
    val currentOnBoundsRemoved by rememberUpdatedState(onBoundsRemoved)
    val moveLabel = stringResource(Res.string.ui_move_card)
    val openLabel = stringResource(Res.string.agenda_open_card)
    DisposableEffect(cv.card.id, boundsToken) {
        onDispose {
            lastBounds?.let { currentOnBoundsRemoved(cv.card.id, it, boundsToken) }
        }
    }

    Surface(
        shape = RoundedCornerShape(KntRadii.card),
        color = if (isDoneLane) c.doneCardBg else c.cardBg,
        border = BorderStroke(
            if (cardFocused) 2.dp else 1.dp,
            when {
                cardFocused -> c.accent
                isDoneLane -> c.doneCardBorder
                else -> c.border
            },
        ),
        shadowElevation = if (isDragging) 8.dp else if (isPressed) 3.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInRoot()
                lastBounds = bounds
                onBoundsChanged(bounds, boundsToken)
            }
            .graphicsLayer {
                alpha = arrival.alpha * if (isDragging) 0.35f else 1f
                translationX = arrival.offsetPx
                val pressScale = if (isPressed) 0.985f else 1f
                scaleX = pressScale
                scaleY = pressScale
            }
            .then(
                if (dragEnabled) {
                    Modifier
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                            semanticsOnClick(label = openLabel) {
                                onClick()
                                true
                            }
                            semanticsOnLongClick(label = moveLabel) {
                                onLongClickOrMove()
                                true
                            }
                        }
                        .onFocusChanged { cardFocused = it.isFocused }
                        .onKeyEvent { event ->
                            if (event.key != Key.Enter && event.key != Key.Spacebar) {
                                false
                            } else when (event.type) {
                                KeyEventType.KeyUp -> {
                                    onClick()
                                    true
                                }
                                KeyEventType.KeyDown -> true
                                else -> false
                            }
                        }
                        .focusable()
                } else {
                    Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClickOrMove)
                },
            ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (cardTags.isNotEmpty()) {
                val visibleTags = cardTags.take(3)
                val overflowCount = cardTags.size - visibleTags.size
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    visibleTags.forEach { tag ->
                        val tCol = parseHexColor(tag.color, c.accent)
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rPill),
                            color = tCol.copy(alpha = if (c.dark) 0.18f else 0.12f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(tCol))
                                Text(
                                    text = tag.name,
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
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rPill),
                            color = c.surfaceAlt,
                        ) {
                            Text(
                                text = "+$overflowCount",
                                color = c.textSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (isDoneLane) {
                    Icon(
                        painterResource(KntIcons.CheckCircle),
                        contentDescription = stringResource(Res.string.ui_done),
                        tint = c.success,
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer {
                                scaleX = arrival.checkScale
                                scaleY = arrival.checkScale
                                alpha = arrival.checkAlpha
                            },
                    )
                } else if (!readOnly && !cv.card.isTemplate && !cv.card.isArchived) {
                    IconButton(onClick = onComplete, modifier = Modifier.size(48.dp)) {
                        Icon(
                            painterResource(KntIcons.RadioButtonUnchecked),
                            contentDescription = stringResource(Res.string.ui_mark_complete),
                            tint = c.success,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Text(
                    text = cv.card.title,
                    color = c.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                var menuOpen by remember(cv.card.id) { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(KntSizes.touchTarget)) {
                        Icon(painterResource(KntIcons.MoreVert), contentDescription = stringResource(Res.string.ui_move_card), tint = c.textMuted, modifier = Modifier.size(16.dp))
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
                                    onLongClickOrMove()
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
                    text = cv.card.descriptionMd.trim(),
                    color = c.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (dueUtc != null || clTotal > 0 || reminderCount > 0) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (dueUtc != null) {
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rSm),
                            color = if (overdue) c.dangerSoft else c.surfaceAlt,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    painterResource(KntIcons.CalendarToday),
                                    contentDescription = null,
                                    tint = if (overdue) c.dangerText else c.textSecondary,
                                    modifier = Modifier.size(11.dp),
                                )
                                Text(
                                    text = formatLocalDateTimeAmPm(dueUtc),
                                    color = if (overdue) c.dangerText else c.textSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                    if (clTotal > 0) {
                        val allDone = clDone == clTotal
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rSm),
                            color = if (allDone) c.successSoft else c.surfaceAlt,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    painterResource(KntIcons.CheckBox),
                                    contentDescription = null,
                                    tint = if (allDone) c.successText else c.textSecondary,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = "$clDone/$clTotal",
                                    color = if (allDone) c.successText else c.textSecondary,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                    if (reminderCount > 0) {
                        Surface(shape = RoundedCornerShape(KntRadii.rSm), color = c.surfaceAlt) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(painterResource(KntIcons.Notifications), contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(11.dp))
                                Text("$reminderCount", color = c.textSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "Synced 3:42 PM" (today) / "Synced Dec 23, 3:42 PM" / "Offline · retrying" / "Syncing…" — 12-hour per DEV-T2. */
@Composable
private fun syncStatusLabel(isOffline: Boolean, lastSyncedAtMs: Long): String {
    if (isOffline) return stringResource(Res.string.ui_offline_retrying)
    if (lastSyncedAtMs <= 0L) return stringResource(Res.string.ui_syncing)
    return formatSyncStatus(lastSyncedAtMs)
}
