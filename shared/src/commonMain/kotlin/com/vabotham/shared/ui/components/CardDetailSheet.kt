package com.vabotham.shared.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction
import com.vabotham.shared.ui.theme.KntIcons
import org.jetbrains.compose.resources.painterResource
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vabotham.shared.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import com.vabotham.core.CardView
import com.vabotham.core.FocusState
import com.vabotham.core.FocusTimerMachine
import com.vabotham.core.LocalDateParts
import com.vabotham.core.Reminder
import com.vabotham.core.ReminderKind
import com.vabotham.core.ReminderRepeat
import com.vabotham.core.Tag
import com.vabotham.core.UtcTime
import com.vabotham.shared.state.FocusUiSnapshot
import com.vabotham.shared.ui.theme.KntAccentPresets
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.blendOver
import com.vabotham.shared.ui.theme.ensureAccentContrast
import com.vabotham.shared.ui.theme.onAccentColor
import com.vabotham.shared.ui.theme.KntMotion
import com.vabotham.shared.ui.theme.KntRadii
import com.vabotham.shared.ui.theme.KntSizes

/**
 * Full-height Material 3 ModalBottomSheet for both New Card and Edit Card.
 * Strict rules: single-popup 12-hour AM/PM date+time pickers, clean "Due date & time"
 * label (never "(optional)"), unified Reminders popup (Once/Daily/Weekly/Monthly/Yearly),
 * named color swatches, inline validation (DEV-UX0 / DEV-T2 / FEATURE.md).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CardDetailSheet(
    editing: CardView?,
    laneName: String,
    laneAccentHex: String? = null,
    lanePrefixMode: String = "color",
    laneIconKind: String? = null,
    laneIconValue: String? = null,
    tags: List<Tag>,
    cardReminders: List<Reminder>,
    focus: FocusUiSnapshot,
    boardAccent: Color,
    readOnly: Boolean = false,
    focusCardTotalSeconds: Int = 0,
    isSaving: Boolean,
    isSavingReminder: Boolean,
    serverError: String?,
    reminderError: String?,
    onClearError: () -> Unit,
    onCreateCard: (
        title: String,
        descriptionMd: String,
        dueAtUtc: String?,
        tagIds: List<String>,
        checklistTexts: List<String>,
    ) -> Boolean,
    onSaveCard: (
        cardId: String,
        title: String,
        descriptionMd: String,
        dueAtUtc: String?,
        tagIds: List<String>,
        silentToast: Boolean,
    ) -> Boolean,
    onCreateTag: (name: String, colorHex: String, onCreated: (Tag) -> Unit) -> Unit,
    onAddChecklist: (cardId: String, text: String) -> Unit,
    onToggleChecklist: (cardId: String, itemId: String, isDone: Boolean) -> Unit,
    onDeleteChecklist: (cardId: String, itemId: String) -> Unit,
    onRenameChecklist: (cardId: String, itemId: String, text: String) -> Unit = { _, _, _ -> },
    onMoveChecklist: (cardId: String, itemId: String, moveUp: Boolean) -> Unit = { _, _, _ -> },
    tagError: String? = null,
    onClearTagError: () -> Unit = {},
    onClearReminderError: () -> Unit = {},
    onCreateReminder: (cardId: String, triggerAtUtc: String, repeat: ReminderRepeat, kind: ReminderKind, repeatAnchorDay: Int?, onSuccess: () -> Unit) -> Unit,
    onSnoozeReminder: (reminderId: String) -> Unit,
    onDismissReminder: (reminderId: String) -> Unit,
    onDeleteReminder: (reminderId: String) -> Unit,
    onStartFocus: (cardId: String, title: String, secs: Int) -> Unit,
    onOpenFocusTimer: () -> Unit = {},
    onPauseFocus: () -> Unit,
    onResumeFocus: () -> Unit,
    onResetFocus: () -> Unit,
    onToggleArchive: (cardId: String, archive: Boolean) -> Unit,
    onDuplicateCard: ((CardView) -> Unit)? = null,
    onToggleTemplate: ((cardId: String, isTemplate: Boolean) -> Unit)? = null,
    isDoneLane: Boolean = false,
    onCompleteCard: ((cardId: String) -> Unit)? = null,
    onDeleteCard: (cardId: String) -> Unit,
    onDismiss: () -> Unit,
    closeRequestKey: Int = 0,
    sheetVisible: Boolean = true,
    asDrawer: Boolean = false,
) {
    val c = KntTheme.colors
    val reducedMotion = KntTheme.reducedMotion
    val cardTitleEmptyMsg = stringResource(Res.string.ui_card_title_cannot_be_empty)
    val cardKey = editing?.card?.id
    var title by remember(cardKey) { mutableStateOf(editing?.card?.title.orEmpty()) }
    var descValue by remember(cardKey) {
        mutableStateOf(TextFieldValue(editing?.card?.descriptionMd.orEmpty()))
    }
    var dueAtUtc by remember(cardKey) { mutableStateOf(editing?.card?.dueAt) }
    val selectedTagIds = remember(cardKey) {
        mutableStateListOf<String>().apply { addAll(editing?.tagIds.orEmpty()) }
    }
    val draftChecklist = remember(cardKey) { mutableStateListOf<String>() }
    var newChecklistText by remember(cardKey) { mutableStateOf("") }
    var editingChecklistId by remember(cardKey) { mutableStateOf<String?>(null) }
    var editingChecklistText by remember(cardKey) { mutableStateOf("") }
    var showNewTag by remember(cardKey) { mutableStateOf(false) }
    var newTagName by remember(cardKey) { mutableStateOf("") }
    var newTagColor by remember(cardKey) { mutableStateOf(KntAccentPresets[2].hex) }
    var localError by remember(cardKey) { mutableStateOf<String?>(null) }
    var confirmDelete by remember(cardKey) { mutableStateOf(false) }
    var submitLocked by remember(cardKey) { mutableStateOf(false) }
    var dismissing by remember(cardKey) { mutableStateOf(false) }
    var handledCloseRequest by remember(cardKey) { mutableIntStateOf(closeRequestKey) }
    var dirtySeq by remember(cardKey) { mutableIntStateOf(0) }
    var flushedSeq by remember(cardKey) { mutableIntStateOf(0) }
    var editingTitle by remember(cardKey) { mutableStateOf(editing == null) }
    var requestTitleFocus by remember(cardKey) { mutableStateOf(false) }
    var titleHadFocus by remember(cardKey, editingTitle) { mutableStateOf(false) }
    val titleFocusRequester = remember { FocusRequester() }
    LaunchedEffect(editingTitle, requestTitleFocus) {
        if (editingTitle && requestTitleFocus) {
            requestTitleFocus = false
            titleFocusRequester.requestFocus()
        }
    }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !isSaving || it != SheetValue.Hidden },
    )
    val scope = rememberCoroutineScope()
    fun persistExistingCard(silentToast: Boolean = true): Boolean {
        val currentEditing = editing ?: return true
        if (readOnly) return false
        val trimmed = title.trim()
        if (trimmed.isEmpty()) {
            localError = cardTitleEmptyMsg
            return false
        }
        val sameAsPersisted =
            trimmed == currentEditing.card.title &&
                descValue.text == currentEditing.card.descriptionMd &&
                dueAtUtc == currentEditing.card.dueAt &&
                selectedTagIds.toList() == currentEditing.tagIds
        if (sameAsPersisted) {
            flushedSeq = dirtySeq
            return true
        }
        val targetSeq = dirtySeq
        val accepted = onSaveCard(
            currentEditing.card.id,
            trimmed,
            descValue.text,
            dueAtUtc,
            selectedTagIds.toList(),
            silentToast,
        )
        if (accepted) {
            flushedSeq = targetSeq
        }
        return accepted
    }
    fun dismissSheet() {
        if (dismissing || isSaving) return
        if (editing != null && dirtySeq > flushedSeq) {
            persistExistingCard(silentToast = true)
        }
        dismissing = true
        confirmDelete = false
        if (asDrawer) {
            onClearError()
            onDismiss()
        } else {
            scope.launch {
                try {
                    sheetState.hide()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                }
                onClearError()
                onDismiss()
            }
        }
    }

    LaunchedEffect(cardKey, dirtySeq) {
        if (editing != null && dirtySeq > flushedSeq) {
            delay(550)
            persistExistingCard(silentToast = true)
        }
    }

    // Unified Due date & Reminder single-popup modal flags
    var showDuePicker by remember(cardKey) { mutableStateOf(false) }
    var showReminderPicker by remember(cardKey) { mutableStateOf(false) }

    LaunchedEffect(cardKey) { onClearTagError() }
    LaunchedEffect(sheetVisible) {
        if (sheetVisible) {
            dismissing = false
            submitLocked = false
        }
    }
    LaunchedEffect(closeRequestKey, isSaving) {
        if (closeRequestKey != handledCloseRequest && !isSaving && !dismissing) {
            handledCloseRequest = closeRequestKey
            dismissSheet()
        }
    }

    val activeError = localError ?: serverError
    val isNew = editing == null

    val sheetContent: @Composable () -> Unit = {
        val laneAccent = parseHexColor(laneAccentHex, boardAccent)
        val rootModifier = if (asDrawer) Modifier.fillMaxSize() else Modifier.fillMaxWidth().fillMaxHeight()
        val dismissBlock = if (dismissing) {
            Modifier.pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                }
            }
        } else {
            Modifier
        }
        Column(
            modifier = rootModifier.then(dismissBlock),
        ) {
            // Fixed Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (isNew) {
                            Text(
                                text = stringResource(Res.string.ui_new_card_title),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        LaneContextPill(
                            laneName = laneName,
                            laneAccent = laneAccent,
                            prefixMode = lanePrefixMode,
                            iconKind = laneIconKind,
                            iconValue = laneIconValue,
                        )
                        if (editing?.card?.isTemplate == true) {
                            CardTemplateBadge()
                        }
                    }
                    if (!isNew) {
                        if (!isDoneLane && !editing.card.isArchived && !editing.card.isTemplate && onCompleteCard != null) {
                            IconButton(
                                enabled = !isSaving && !readOnly && !dismissing,
                                onClick = { onCompleteCard(editing.card.id) },
                            ) {
                                Icon(
                                    painter = painterResource(KntIcons.RadioButtonUnchecked),
                                    contentDescription = stringResource(Res.string.ui_mark_complete),
                                    tint = c.success,
                                )
                            }
                        } else if (isDoneLane) {
                            Icon(
                                painter = painterResource(KntIcons.CheckCircle),
                                contentDescription = stringResource(Res.string.ui_done),
                                tint = c.success,
                                modifier = Modifier.padding(horizontal = 8.dp).size(20.dp),
                            )
                        }
                        var moreMenuOpen by remember { mutableStateOf(false) }
                        if (onDuplicateCard != null || onToggleTemplate != null) {
                            Box {
                                IconButton(
                                    enabled = !isSaving && !readOnly && !dismissing,
                                    onClick = { moreMenuOpen = true },
                                ) {
                                    Icon(
                                        painter = painterResource(KntIcons.MoreVert),
                                        contentDescription = stringResource(Res.string.ui_actions),
                                        tint = c.textSecondary,
                                    )
                                }
                                DropdownMenu(
                                    expanded = moreMenuOpen,
                                    onDismissRequest = { moreMenuOpen = false },
                                    containerColor = c.surface,
                                ) {
                                    ScrollableDropdownContent {
                                        if (onDuplicateCard != null) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        if (editing.card.isTemplate) stringResource(Res.string.card_use_template_title)
                                                        else stringResource(Res.string.card_duplicate_title),
                                                        color = c.textPrimary,
                                                    )
                                                },
                                                onClick = {
                                                    moreMenuOpen = false
                                                    onDuplicateCard(editing)
                                                },
                                            )
                                        }
                                        if (onToggleTemplate != null) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        if (editing.card.isTemplate) stringResource(Res.string.card_remove_template)
                                                        else stringResource(Res.string.card_save_as_template),
                                                        color = c.textPrimary,
                                                    )
                                                },
                                                onClick = {
                                                    moreMenuOpen = false
                                                    onToggleTemplate(editing.card.id, !editing.card.isTemplate)
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        IconButton(
                            enabled = !isSaving && !readOnly && !dismissing,
                            onClick = { if (!dismissing) onToggleArchive(editing.card.id, !editing.card.isArchived) },
                        ) {
                            Icon(
                                painter = painterResource(if (editing.card.isArchived) KntIcons.Restore else KntIcons.Archive),
                                contentDescription = if (editing.card.isArchived) stringResource(Res.string.ui_unarchive) else stringResource(Res.string.ui_archive),
                                tint = c.textSecondary,
                            )
                        }
                        IconButton(
                            enabled = !isSaving && !readOnly && !dismissing,
                            onClick = { if (!dismissing) confirmDelete = true },
                        ) {
                            Icon(painterResource(KntIcons.DeleteOutline), contentDescription = stringResource(Res.string.ui_delete_card), tint = c.dangerText)
                        }
                    }
                    if (asDrawer) {
                        IconButton(
                            enabled = !isSaving && !submitLocked && !dismissing,
                            onClick = { dismissSheet() },
                        ) {
                            Icon(
                                painterResource(KntIcons.Close),
                                contentDescription = stringResource(Res.string.ui_close),
                                tint = c.textSecondary,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = c.borderSubtle)

            // Independent scroll body
            val bodyScrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .kntVerticalScrollbar(bodyScrollState)
                    .verticalScroll(bodyScrollState)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
            if (readOnly) {
                Surface(
                    shape = RoundedCornerShape(KntRadii.rMd),
                    color = c.warningSoft,
                    border = BorderStroke(1.dp, c.warning.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(Res.string.card_readonly_banner),
                        color = c.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            // Title input + inline validation (click-to-edit on existing cards, traditional box while editing)
            if (isNew || editingTitle) {
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        localError = null
                        onClearError()
                        if (!isNew) dirtySeq++
                    },
                    enabled = !readOnly && !dismissing,
                    label = if (isNew) {
                        { Text(stringResource(Res.string.ui_title)) }
                    } else {
                        null
                    },
                    placeholder = { Text(stringResource(Res.string.ui_what_needs_to_get_done)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (!isNew && persistExistingCard(silentToast = true)) {
                                editingTitle = false
                            }
                        },
                    ),
                    isError = activeError != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(titleFocusRequester)
                        .onPreviewKeyEvent { event ->
                            if (!isNew && event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                                if (persistExistingCard(silentToast = true)) {
                                    editingTitle = false
                                }
                                true
                            } else {
                                false
                            }
                        }
                        .onFocusChanged { focusState ->
                            if (focusState.isFocused) {
                                titleHadFocus = true
                            } else if (titleHadFocus && !isNew) {
                                titleHadFocus = false
                                if (dirtySeq > flushedSeq) {
                                    if (persistExistingCard(silentToast = true)) {
                                        editingTitle = false
                                    }
                                } else if (title.trim().isNotEmpty()) {
                                    editingTitle = false
                                }
                            }
                        },
                    shape = RoundedCornerShape(KntRadii.rMd),
                    colors = kntTextFieldColors(boardAccent, isError = activeError != null),
                )
            } else {
                val titleHoverSource = remember(cardKey) { MutableInteractionSource() }
                val titleHovered by titleHoverSource.collectIsHoveredAsState()
                val showTitleHover = !readOnly && !dismissing && titleHovered
                val hoverFraction by animateFloatAsState(
                    targetValue = if (showTitleHover) 1f else 0f,
                    animationSpec = KntMotion.tweenSpec(reducedMotion = reducedMotion),
                )
                val editTitleLabel = stringResource(Res.string.card_edit_action)
                Surface(
                    shape = RoundedCornerShape(KntRadii.rMd),
                    color = c.surfaceAlt.copy(alpha = 0.72f * hoverFraction),
                    border = BorderStroke(1.dp, c.border.copy(alpha = c.border.alpha * hoverFraction)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = KntSizes.compactTouchTarget)
                        .clip(RoundedCornerShape(KntRadii.rMd))
                        .hoverable(enabled = !readOnly && !dismissing, interactionSource = titleHoverSource)
                        .pointerHoverIcon(if (!readOnly && !dismissing) PointerIcon.Hand else PointerIcon.Default)
                        .clickable(
                            enabled = !readOnly && !dismissing,
                            interactionSource = titleHoverSource,
                            indication = null,
                            role = Role.Button,
                            onClickLabel = editTitleLabel,
                        ) {
                            editingTitle = true
                            requestTitleFocus = true
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = title,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        if (!readOnly) {
                            Icon(
                                painter = painterResource(KntIcons.Edit),
                                contentDescription = null,
                                tint = c.textMuted,
                                modifier = Modifier
                                    .size(16.dp)
                                    .graphicsLayer { alpha = hoverFraction },
                            )
                        }
                    }
                }
            }
            if (activeError != null) InlineErrorRow(activeError)

            // Description (Markdown editor toolbar + resizable Write/Preview box; auto-saves on existing cards)
            MarkdownDescriptionSection(
                value = descValue,
                onValueChange = {
                    descValue = it
                    if (!isNew) dirtySeq++
                },
                boardAccent = boardAccent,
                readOnly = readOnly,
                cardKey = cardKey,
                onFinishedEditing = {
                    if (!isNew && dirtySeq > flushedSeq) {
                        persistExistingCard(silentToast = true)
                    }
                },
            )

            // Checklist
            HorizontalDivider(color = c.borderSubtle)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val items = editing?.checklistItems.orEmpty()
                val doneCount = items.count { it.isDone }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.ui_checklist), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.textSecondary)
                    if (!isNew && items.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "$doneCount/${items.size}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = if (doneCount == items.size) c.successText else c.textMuted,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                if (!isNew && items.isNotEmpty()) {
                    val progress by animateFloatAsState(
                        targetValue = doneCount.toFloat() / items.size.coerceAtLeast(1),
                        animationSpec = KntMotion.tweenSpec(reducedMotion = reducedMotion),
                        label = "cl_progress",
                    )
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(KntRadii.rPill)),
                        color = if (doneCount == items.size) c.success else boardAccent,
                        trackColor = c.surfaceAlt,
                    )
                }
                if (isNew) {
                    draftChecklist.forEachIndexed { idx, text ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("• $text", color = c.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            IconButton(
                                enabled = !dismissing,
                                onClick = {
                                    if (!dismissing && idx in draftChecklist.indices) draftChecklist.removeAt(idx)
                                },
                            ) {
                                Icon(painterResource(KntIcons.Close), contentDescription = stringResource(Res.string.ui_remove), tint = c.textMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                } else {
                    val sortedItems = items.sortedBy { it.position }
                    sortedItems.forEachIndexed { idx, ci ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Checkbox(
                                checked = ci.isDone,
                                enabled = !readOnly && !dismissing,
                                onCheckedChange = { checked -> onToggleChecklist(editing.card.id, ci.id, checked) },
                                colors = CheckboxDefaults.colors(checkedColor = c.success),
                            )
                            if (editingChecklistId == ci.id) {
                                OutlinedTextField(
                                    value = editingChecklistText,
                                    enabled = !readOnly && !dismissing,
                                    onValueChange = { editingChecklistText = it },
                                    singleLine = true,
                                    isError = editingChecklistText.trim().isEmpty(),
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    colors = kntTextFieldColors(boardAccent, isError = editingChecklistText.trim().isEmpty()),
                                )
                                IconButton(
                                    enabled = !readOnly && !dismissing && editingChecklistText.trim().isNotEmpty(),
                                    onClick = {
                                        if (!dismissing) {
                                            val txt = editingChecklistText.trim()
                                            onRenameChecklist(editing.card.id, ci.id, txt)
                                            editingChecklistId = null
                                        }
                                    },
                                ) {
                                    Icon(painterResource(KntIcons.Check), contentDescription = stringResource(Res.string.ui_save_item), tint = c.success, modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    enabled = !dismissing,
                                    onClick = { if (!dismissing) editingChecklistId = null },
                                ) {
                                    Icon(painterResource(KntIcons.Close), contentDescription = stringResource(Res.string.ui_cancel_rename), tint = c.textMuted, modifier = Modifier.size(16.dp))
                                }
                            } else {
                                Text(
                                    text = ci.text,
                                    color = if (ci.isDone) c.textMuted else c.textPrimary,
                                    textDecoration = if (ci.isDone) TextDecoration.LineThrough else TextDecoration.None,
                                    fontSize = 13.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                var checklistMenuOpen by remember(ci.id) { mutableStateOf(false) }
                                Box {
                                    IconButton(
                                        enabled = !readOnly && !dismissing,
                                        onClick = { checklistMenuOpen = true },
                                        modifier = Modifier.size(KntSizes.touchTarget),
                                    ) {
                                        Icon(
                                            painter = painterResource(KntIcons.MoreVert),
                                            contentDescription = stringResource(Res.string.ui_actions),
                                            tint = c.textMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = checklistMenuOpen,
                                        onDismissRequest = { checklistMenuOpen = false },
                                        containerColor = c.surface,
                                    ) {
                                        ScrollableDropdownContent {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(Res.string.ui_rename_item), color = c.textPrimary) },
                                                leadingIcon = { Icon(painterResource(KntIcons.Edit), contentDescription = null, tint = c.textSecondary) },
                                                enabled = !readOnly && !dismissing,
                                                onClick = {
                                                    checklistMenuOpen = false
                                                    editingChecklistId = ci.id
                                                    editingChecklistText = ci.text
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(Res.string.ui_move_item_up), color = c.textPrimary) },
                                                leadingIcon = { Icon(painterResource(KntIcons.ArrowUpward), contentDescription = null, tint = c.textSecondary) },
                                                enabled = !readOnly && !dismissing && idx > 0,
                                                onClick = {
                                                    checklistMenuOpen = false
                                                    onMoveChecklist(editing.card.id, ci.id, true)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(Res.string.ui_move_item_down), color = c.textPrimary) },
                                                leadingIcon = { Icon(painterResource(KntIcons.ArrowDownward), contentDescription = null, tint = c.textSecondary) },
                                                enabled = !readOnly && !dismissing && idx < sortedItems.lastIndex,
                                                onClick = {
                                                    checklistMenuOpen = false
                                                    onMoveChecklist(editing.card.id, ci.id, false)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(Res.string.ui_delete_item), color = c.dangerText) },
                                                leadingIcon = { Icon(painterResource(KntIcons.DeleteOutline), contentDescription = null, tint = c.danger) },
                                                enabled = !readOnly && !dismissing,
                                                onClick = {
                                                    checklistMenuOpen = false
                                                    onDeleteChecklist(editing.card.id, ci.id)
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newChecklistText,
                        onValueChange = { newChecklistText = it },
                        enabled = !readOnly && !dismissing,
                        placeholder = { Text(stringResource(Res.string.ui_add_checklist_item)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(KntRadii.rMd),
                        colors = kntTextFieldColors(boardAccent),
                    )
                    IconButton(
                        enabled = !readOnly && !dismissing,
                        onClick = {
                            val txt = newChecklistText.trim()
                            if (txt.isNotEmpty()) {
                                if (isNew) draftChecklist.add(txt)
                                else onAddChecklist(editing.card.id, txt)
                                newChecklistText = ""
                            }
                        },
                    ) {
                        Icon(painterResource(KntIcons.Add), contentDescription = stringResource(Res.string.ui_add_checklist_item), tint = boardAccent)
                    }
                }
            }

            // Due date & time (clean label — NEVER write "(optional)" per FEATURE.md §6)
            val currentDue = dueAtUtc
            val dueIsOverdue = !isDoneLane && currentDue != null && UtcTime.isOverdue(currentDue)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(Res.string.ui_due_date_and_time),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(0.34f),
                )
                DateTimePickerBox(
                    text = currentDue?.let { formatLocalDateTimeAmPm(it) } ?: stringResource(Res.string.ui_no_due_date),
                    isEmpty = currentDue == null,
                    enabled = !readOnly && !dismissing,
                    modifier = Modifier.weight(0.66f),
                    accentTint = if (dueIsOverdue) c.dangerText else if (isDoneLane && currentDue != null) c.successText else boardAccent,
                    containerColor = if (dueIsOverdue) c.dangerSoft else c.surfaceAlt,
                    borderColor = if (dueIsOverdue) c.danger else c.border,
                    textColor = if (dueIsOverdue) c.dangerText else null,
                    maxLines = 2,
                    onClear = if (currentDue != null) ({
                        dueAtUtc = null
                        if (!isNew) {
                            dirtySeq++
                            persistExistingCard(silentToast = true)
                        }
                    }) else null,
                    clearContentDescription = stringResource(Res.string.ui_clear_due_date),
                    onClick = { showDuePicker = true },
                )
            }

            // Tags
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.ui_tags), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.textSecondary)
                    Spacer(Modifier.weight(1f))
                    TextButton(enabled = !readOnly && !dismissing, onClick = {
                        val next = !showNewTag
                        showNewTag = next
                        if (next) onClearTagError()
                    }) {
                        Icon(painterResource(KntIcons.Add), contentDescription = null, modifier = Modifier.size(16.dp), tint = boardAccent)
                        Spacer(Modifier.width(2.dp))
                        Text(stringResource(Res.string.ui_new_tag), fontSize = 12.sp, color = boardAccent)
                    }
                }
                if (tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        tags.forEach { tag ->
                            val selected = tag.id in selectedTagIds
                            val tagColor = parseHexColor(tag.color, c.accent)
                            Surface(
                                shape = RoundedCornerShape(KntRadii.rPill),
                                color = if (selected) tagColor.copy(alpha = if (c.dark) 0.28f else 0.18f) else c.surfaceAlt,
                                border = BorderStroke(1.dp, if (selected) tagColor else c.border),
                                modifier = Modifier.clickable(enabled = !readOnly && !dismissing) {
                                    if (selected) selectedTagIds.remove(tag.id) else selectedTagIds.add(tag.id)
                                    if (!isNew) {
                                        dirtySeq++
                                        persistExistingCard(silentToast = true)
                                    }
                                },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(Modifier.size(8.dp).clip(CircleShape).background(tagColor))
                                    Text(
                                        tag.name,
                                        color = if (selected) c.textPrimary else c.textSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                    if (selected) {
                                        Icon(painterResource(KntIcons.Check), contentDescription = null, tint = tagColor, modifier = Modifier.size(13.dp))
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Text(stringResource(Res.string.ui_no_tags_yet), color = c.textMuted, fontSize = 12.sp)
                }

                if (showNewTag && !readOnly) {
                    Surface(
                        shape = RoundedCornerShape(KntRadii.rMd),
                        color = c.surfaceAlt,
                        border = BorderStroke(1.dp, c.border),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = newTagName,
                                    enabled = !readOnly && !dismissing,
                                    onValueChange = {
                                        newTagName = it
                                        onClearTagError()
                                    },
                                    placeholder = { Text(stringResource(Res.string.ui_tag_name)) },
                                    singleLine = true,
                                    isError = tagError != null,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    colors = kntTextFieldColors(boardAccent, isError = tagError != null),
                                )
                                Button(
                                    enabled = !isSaving && !readOnly && !dismissing,
                                    onClick = {
                                        val tn = newTagName.trim()
                                        onCreateTag(tn, newTagColor) { created ->
                                            if (created.id !in selectedTagIds) selectedTagIds.add(created.id)
                                            newTagName = ""
                                            showNewTag = false
                                            if (!isNew) {
                                                dirtySeq++
                                                persistExistingCard(silentToast = true)
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = boardAccent, contentColor = onAccentColor(boardAccent)),
                                ) { Text(stringResource(Res.string.ui_add)) }
                            }
                            if (tagError != null) InlineErrorRow(tagError)
                            AccentSwatchPicker(
                                selectedHex = newTagColor,
                                enabled = !readOnly && !dismissing,
                                onSelect = { newTagColor = it ?: KntAccentPresets[2].hex },
                            )
                        }
                    }
                }
            }

            // Unified Reminders & Focus Timer (on saved card)
            if (!isNew) {
                HorizontalDivider(color = c.borderSubtle)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(0.34f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(painterResource(KntIcons.NotificationsActive), contentDescription = null, tint = boardAccent, modifier = Modifier.size(16.dp))
                            Text(
                                stringResource(Res.string.ui_reminders),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        DateTimePickerBox(
                            text = stringResource(Res.string.ui_set_reminder),
                            isEmpty = true,
                            enabled = !readOnly && !dismissing && !isSavingReminder,
                            modifier = Modifier.weight(0.66f),
                            accentTint = boardAccent,
                            maxLines = 1,
                            onClick = {
                                onClearReminderError()
                                showReminderPicker = true
                            },
                        )
                    }
                    if (isSavingReminder) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(KntRadii.rPill)),
                            color = boardAccent,
                            trackColor = c.surfaceAlt,
                        )
                    }

                    // Active reminders list
                    cardReminders.filter { it.deletedAt == null && it.dismissedAt == null }.forEach { r ->
                        val isDue = UtcTime.isReminderDue(r)
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rMd),
                            color = if (isDue) c.accentSoft else c.surfaceAlt,
                            border = BorderStroke(1.dp, if (isDue) boardAccent else c.border),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = formatLocalDateTimeAmPm(r.snoozedUntil ?: r.triggerAt),
                                        color = c.textPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Surface(shape = RoundedCornerShape(KntRadii.rPill), color = boardAccent.copy(alpha = 0.2f)) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            if (r.repeatRule != ReminderRepeat.None) {
                                                Icon(painterResource(KntIcons.Repeat), contentDescription = null, tint = boardAccent, modifier = Modifier.size(12.dp))
                                            }
                                            Text(repeatRuleLabel(r.repeatRule), color = c.accentText, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    IconButton(
                                        enabled = !readOnly && !dismissing,
                                        onClick = { onDeleteReminder(r.id) },
                                        modifier = Modifier.size(KntSizes.compactTouchTarget),
                                    ) {
                                        Icon(painterResource(KntIcons.DeleteOutline), contentDescription = stringResource(Res.string.ui_delete_reminder), tint = c.textMuted, modifier = Modifier.size(16.dp))
                                    }
                                }
                                if (isDue || r.repeatRule != ReminderRepeat.None) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        if (isDue) {
                                            QuickChip(stringResource(Res.string.ui_10_min), enabled = !readOnly && !dismissing) { onSnoozeReminder(r.id) }
                                        }
                                        if (r.repeatRule != ReminderRepeat.None) {
                                            QuickChip(reminderDismissLabel(r.repeatRule), enabled = !readOnly && !dismissing) { onDismissReminder(r.id) }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (reminderError != null) {
                        InlineErrorRow(reminderError)
                    }
                }

                // Focus Timer launcher (dedicated overlay opens from here)
                HorizontalDivider(color = c.borderSubtle)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(Res.string.card_focus_section), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.textSecondary)
                        if (focusCardTotalSeconds > 0) {
                            val hrs = focusCardTotalSeconds / 3600
                            val mins = (focusCardTotalSeconds % 3600) / 60
                            val totalText = if (hrs > 0) stringResource(Res.string.focus_total_hours_minutes, hrs, mins) else stringResource(Res.string.focus_total_minutes, mins)
                            Surface(shape = RoundedCornerShape(KntRadii.rPill), color = c.surfaceAlt, border = BorderStroke(1.dp, c.border)) {
                                Text(
                                    totalText,
                                    color = c.textSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                    val activeForCard = focus.cardId == editing.card.id && focus.state != FocusState.Idle
                    if (activeForCard) {
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rMd),
                            color = c.accentSoft,
                            border = BorderStroke(1.dp, boardAccent.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth().clickable(enabled = !dismissing) {
                                if (!dismissing) {
                                    onOpenFocusTimer()
                                    dismissSheet()
                                }
                            },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    FocusTimerMachine.formatMmSs(focus.remainingSeconds),
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = c.accentText,
                                    fontSize = 15.sp,
                                )
                                Text(stringResource(Res.string.ui_open_focus_timer), color = c.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            }
                        }
                    } else {
                        val focusPresetsScrollState = rememberScrollState()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .kntHorizontalScrollbar(focusPresetsScrollState)
                                .horizontalScroll(focusPresetsScrollState)
                                .padding(bottom = if (focusPresetsScrollState.maxValue in 1 until Int.MAX_VALUE) 12.dp else 0.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(15, 25, 45, 60).forEach { mins ->
                                OutlinedButton(
                                    enabled = !isSaving && !dismissing,
                                    onClick = {
                                        if (!dismissing) {
                                            onStartFocus(editing.card.id, editing.card.title, mins * 60)
                                            dismissSheet()
                                        }
                                    },
                                    border = BorderStroke(1.dp, c.border),
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                ) {
                                    Icon(painterResource(KntIcons.PlayArrow), contentDescription = null, modifier = Modifier.size(16.dp), tint = boardAccent)
                                    Spacer(Modifier.width(3.dp))
                                    Text(stringResource(Res.string.duration_minutes_short, mins), color = c.textPrimary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            if (!isNew) {
                Spacer(Modifier.height(12.dp))
            }
            }

            // Fixed 44dp Footer for New Card only (existing cards auto-save inline)
            if (isNew) {
                HorizontalDivider(color = c.borderSubtle)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { dismissSheet() },
                        enabled = !isSaving && !submitLocked && !dismissing,
                        modifier = Modifier.weight(1f).heightIn(min = KntSizes.button),
                        shape = RoundedCornerShape(KntRadii.button),
                        border = BorderStroke(1.dp, c.border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.textSecondary),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    ) {
                        Text(
                            stringResource(Res.string.cancel),
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )
                    }
                    Button(
                        enabled = !isSaving && !readOnly && !submitLocked && !dismissing,
                        onClick = {
                            val trimmed = title.trim()
                            if (dismissing || isSaving || readOnly) {
                                Unit
                            } else if (trimmed.isEmpty()) {
                                localError = cardTitleEmptyMsg
                            } else if (!submitLocked) {
                                localError = null
                                submitLocked = true
                                val accepted = onCreateCard(
                                    trimmed,
                                    descValue.text,
                                    dueAtUtc,
                                    selectedTagIds.toList(),
                                    draftChecklist.toList(),
                                )
                                if (accepted) {
                                    dismissSheet()
                                } else {
                                    submitLocked = false
                                }
                            }
                        },
                        modifier = Modifier.weight(2f).heightIn(min = KntSizes.button),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = boardAccent,
                            contentColor = onAccentColor(boardAccent),
                            disabledContainerColor = boardAccent.copy(alpha = 0.6f),
                            disabledContentColor = onAccentColor(boardAccent).copy(alpha = 0.85f),
                        ),
                        shape = RoundedCornerShape(KntRadii.button),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = onAccentColor(boardAccent),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(Res.string.ui_creating),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                            )
                        } else {
                            Text(
                                stringResource(Res.string.ui_create_card),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
        }
    }

    if (asDrawer) {
        Surface(
            color = c.surface,
            contentColor = c.textPrimary,
            modifier = Modifier
                .width(500.dp)
                .fillMaxHeight()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            sheetContent()
        }
    } else {
        ModalBottomSheet(
            onDismissRequest = { dismissSheet() },
            sheetState = sheetState,
            shape = KntRadii.bottomSheetShape,
            containerColor = c.surface,
            contentColor = c.textPrimary,
        ) {
            sheetContent()
        }
    }

    // Single unified Date + 12h AM/PM Dropdown Time picker for Due Date
    if (showDuePicker) {
        val parsed = dueAtUtc?.let { UtcTime.utcIsoToLocalParts(it) }
        val initDate = parsed?.let { LocalDateParts(it.year, it.month, it.day) }
            ?: UtcTime.addDaysToLocalDate(UtcTime.nowLocalDateParts(), 1)
        val initHour = parsed?.hour ?: 9
        val initMinute = parsed?.minute ?: 0
        UnifiedDateTimeDialog(
            initialDate = initDate,
            initialHour = initHour,
            initialMinute = initMinute,
            boardAccent = boardAccent,
            confirmEnabled = !dismissing,
            showRepeatOptions = false,
            onDismiss = { showDuePicker = false },
            onConfirm = { date, hour24, minute, _, _ ->
                dueAtUtc = UtcTime.localDateTimeToUtcIso(date, hour24, minute)
                showDuePicker = false
                if (!isNew) {
                    dirtySeq++
                    persistExistingCard(silentToast = true)
                }
            },
        )
    }

    // Single unified Date + 12h AM/PM Dropdown Time + Repeat picker for Reminders
    if (showReminderPicker && editing != null) {
        val (initDate, initHour, initMinute) = remember { defaultReminderDateTimeParts() }
        UnifiedDateTimeDialog(
            initialDate = initDate,
            initialHour = initHour,
            initialMinute = initMinute,
            boardAccent = boardAccent,
            confirmEnabled = !dismissing && !isSavingReminder,
            isSaving = isSavingReminder,
            errorText = reminderError,
            showRepeatOptions = true,
            onDismiss = {
                if (!isSavingReminder) {
                    onClearReminderError()
                    showReminderPicker = false
                }
            },
            onConfirm = { effectiveDate, hour24, minute, rule, anchorDay ->
                val utcIso = UtcTime.localDateTimeToUtcIso(effectiveDate, hour24, minute)
                onCreateReminder(editing.card.id, utcIso, rule, ReminderKind.Custom, anchorDay) {
                    showReminderPicker = false
                }
            },
        )
    }

    if (confirmDelete && editing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = c.surface,
            title = { Text(stringResource(Res.string.ui_delete_card_title), color = c.textPrimary) },
            text = { Text(stringResource(Res.string.delete_card_named_question_message, editing.card.title), color = c.textSecondary) },
            confirmButton = {
                Button(
                    enabled = !dismissing,
                    onClick = {
                        if (!dismissing) {
                            confirmDelete = false
                            onDeleteCard(editing.card.id)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.danger, contentColor = onAccentColor(c.danger)),
                ) { Text(stringResource(Res.string.ui_delete)) }
            },
            dismissButton = {
                TextButton(enabled = !dismissing, onClick = { confirmDelete = false }) { Text(stringResource(Res.string.cancel), color = c.textSecondary) }
            },
        )
    }
}

@Composable
private fun LaneContextPill(
    laneName: String,
    laneAccent: Color,
    prefixMode: String,
    iconKind: String?,
    iconValue: String?,
) {
    val c = KntTheme.colors
    Surface(
        shape = RoundedCornerShape(KntRadii.rPill),
        color = c.surfaceAlt,
        border = BorderStroke(1.dp, c.border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (prefixMode != "none") {
                LanePrefixIcon(
                    prefixMode = prefixMode,
                    iconKind = iconKind,
                    iconValue = iconValue,
                    accentColor = laneAccent,
                    iconSize = 14.dp,
                )
            }
            Text(
                text = laneName,
                color = c.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 240.dp),
            )
        }
    }
}

@Composable
private fun DateTimePickerBox(
    text: String,
    isEmpty: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    accentTint: Color,
    containerColor: Color = KntTheme.colors.surfaceAlt,
    borderColor: Color = KntTheme.colors.border,
    textColor: Color? = null,
    maxLines: Int = 1,
    onClear: (() -> Unit)? = null,
    clearContentDescription: String? = null,
    onClick: () -> Unit,
) {
    val c = KntTheme.colors
    Surface(
        shape = RoundedCornerShape(KntRadii.rMd),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .heightIn(min = KntSizes.compactTouchTarget)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        val hasClear = onClear != null
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = KntSizes.compactTouchTarget)
                .padding(
                    start = 10.dp,
                    end = if (hasClear) 0.dp else 10.dp,
                    top = if (hasClear) 0.dp else 10.dp,
                    bottom = if (hasClear) 0.dp else 10.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                painterResource(KntIcons.CalendarToday),
                contentDescription = null,
                tint = if (isEmpty) c.textMuted else accentTint,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = text,
                color = textColor ?: if (isEmpty) c.textMuted else c.textPrimary,
                fontSize = 13.sp,
                fontWeight = if (isEmpty) FontWeight.Normal else FontWeight.Medium,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (onClear != null) {
                IconButton(
                    enabled = enabled,
                    onClick = onClear,
                    modifier = Modifier.size(KntSizes.compactTouchTarget),
                ) {
                    Icon(
                        painterResource(KntIcons.Close),
                        contentDescription = clearContentDescription,
                        tint = c.textMuted,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickChip(
    label: String,
    enabled: Boolean = true,
    selected: Boolean = false,
    accent: Color = KntTheme.colors.accent,
    onClick: () -> Unit,
) {
    val c = KntTheme.colors
    val selectedBg = accent.copy(alpha = if (c.dark) 0.25f else 0.14f)
    val selectedFg = ensureAccentContrast(accent, blendOver(selectedBg, c.surface), 4.5f)
    Box(
        modifier = Modifier
            .heightIn(min = KntSizes.compactTouchTarget)
            .clip(RoundedCornerShape(KntRadii.rPill))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(KntRadii.rPill),
            color = if (selected) selectedBg else c.surfaceAlt,
            border = BorderStroke(1.dp, if (selected) accent else c.border),
        ) {
            Text(
                text = label,
                color = if (!enabled) c.textMuted.copy(alpha = 0.55f) else if (selected) selectedFg else c.textSecondary,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun TogglePill(
    label: String,
    selected: Boolean,
    accent: Color,
    enabled: Boolean = true,
    minTouchHeight: Dp = 48.dp,
    onClick: () -> Unit,
) {
    val c = KntTheme.colors
    val selectedBg = accent.copy(alpha = if (c.dark) 0.25f else 0.14f)
    val selectedFg = ensureAccentContrast(accent, blendOver(selectedBg, c.surface), 4.5f)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = minTouchHeight)
            .widthIn(min = 48.dp)
            .clip(RoundedCornerShape(KntRadii.rPill))
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Surface(
            shape = RoundedCornerShape(KntRadii.rPill),
            color = if (selected) selectedBg else c.surfaceAlt,
            border = BorderStroke(1.dp, if (selected) accent else c.border),
        ) {
            Text(
                text = label,
                color = (if (selected) selectedFg else c.textSecondary).let { if (enabled) it else it.copy(alpha = 0.5f) },
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun UnifiedDateTimeDialog(
    initialDate: LocalDateParts,
    initialHour: Int,
    initialMinute: Int,
    boardAccent: Color,
    confirmEnabled: Boolean,
    isSaving: Boolean = false,
    errorText: String? = null,
    showRepeatOptions: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (effectiveDate: LocalDateParts, hour24: Int, minute: Int, repeatRule: ReminderRepeat, anchorDay: Int?) -> Unit,
) {
    val c = KntTheme.colors
    val accessibleAccent = ensureAccentContrast(boardAccent, c.surface, 4.5f)
    val onAccent = onAccentColor(boardAccent)
    val controlsEnabled = !isSaving
    val dateState = rememberDatePickerState(
        initialSelectedDateMillis = UtcTime.localDateToUtcMidnightMillis(initialDate),
    )
    val pickedDate = dateState.selectedDateMillis?.let { UtcTime.utcEpochMillisToDateParts(it) } ?: initialDate
    var hour12 by remember { mutableIntStateOf(if (initialHour % 12 == 0) 12 else initialHour % 12) }
    var minute by remember { mutableIntStateOf(initialMinute.coerceIn(0, 59)) }
    var isPm by remember { mutableStateOf(initialHour >= 12) }
    var hourMenuExpanded by remember { mutableStateOf(false) }
    var minuteMenuExpanded by remember { mutableStateOf(false) }
    var repeatRule by remember { mutableStateOf(ReminderRepeat.None) }

    val hour24 = to24Hour(hour12, isPm)
    val (effectiveDate, anchorDay) = if (showRepeatOptions) {
        resolveReminderSchedule(pickedDate, hour24, minute, repeatRule)
    } else {
        pickedDate to null
    }
    val datePickerColors = DatePickerDefaults.colors(
        containerColor = c.surface,
        titleContentColor = c.textSecondary,
        headlineContentColor = c.textPrimary,
        weekdayContentColor = c.textSecondary,
        subheadContentColor = c.textSecondary,
        navigationContentColor = c.textPrimary,
        yearContentColor = c.textPrimary,
        currentYearContentColor = accessibleAccent,
        selectedYearContentColor = onAccent,
        selectedYearContainerColor = boardAccent,
        dayContentColor = c.textPrimary,
        disabledDayContentColor = c.textMuted,
        selectedDayContentColor = onAccent,
        selectedDayContainerColor = boardAccent,
        todayContentColor = accessibleAccent,
        todayDateBorderColor = accessibleAccent,
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(KntRadii.dialog),
            color = c.surface,
            contentColor = c.textPrimary,
            border = BorderStroke(1.dp, c.border),
            modifier = Modifier
                .padding(horizontal = 8.dp, vertical = 16.dp)
                .widthIn(max = 384.dp)
                .fillMaxWidth(),
        ) {
            val dialogScrollState = rememberScrollState()
            Column {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .kntVerticalScrollbar(dialogScrollState)
                        .verticalScroll(dialogScrollState),
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        if (maxWidth < 336.dp) {
                            val calHScroll = rememberScrollState()
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .kntHorizontalScrollbar(calHScroll)
                                    .horizontalScroll(calHScroll),
                            ) {
                                DatePicker(
                                    state = dateState,
                                    title = null,
                                    headline = null,
                                    showModeToggle = false,
                                    colors = datePickerColors,
                                    modifier = Modifier.width(344.dp),
                                )
                            }
                        } else {
                            DatePicker(
                                state = dateState,
                                title = null,
                                headline = null,
                                showModeToggle = false,
                                colors = datePickerColors,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    HorizontalDivider(color = c.borderSubtle)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(Res.string.time_picker_label),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textSecondary,
                                maxLines = 1,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    TimeDropdownField(
                                        items = (1..12).toList(),
                                        selected = hour12,
                                        enabled = controlsEnabled,
                                        expanded = hourMenuExpanded && controlsEnabled,
                                        onExpandedChange = { hourMenuExpanded = it },
                                        onSelect = { hour12 = it },
                                        contentDescription = stringResource(Res.string.ui_hour),
                                        accentColor = boardAccent,
                                    )
                                    Text(
                                        text = ":",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.textSecondary,
                                    )
                                    TimeDropdownField(
                                        items = (0..59).toList(),
                                        selected = minute,
                                        enabled = controlsEnabled,
                                        expanded = minuteMenuExpanded && controlsEnabled,
                                        onExpandedChange = { minuteMenuExpanded = it },
                                        onSelect = { minute = it },
                                        contentDescription = stringResource(Res.string.ui_minute),
                                        accentColor = boardAccent,
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    color = c.surfaceAlt,
                                    border = BorderStroke(1.dp, c.border),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        listOf(
                                            false to stringResource(Res.string.time_am),
                                            true to stringResource(Res.string.time_pm),
                                        ).forEach { (pmValue, label) ->
                                            val active = isPm == pmValue
                                            val activeBg = boardAccent.copy(alpha = if (c.dark) 0.25f else 0.14f)
                                            val activeFg = ensureAccentContrast(boardAccent, blendOver(activeBg, c.surfaceAlt), 4.5f)
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .heightIn(min = KntSizes.compactTouchTarget)
                                                    .background(if (active) activeBg else Color.Transparent)
                                                    .clickable(enabled = controlsEnabled) { isPm = pmValue }
                                                    .semantics {
                                                        role = Role.Tab
                                                        selected = active
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                            ) {
                                                Text(
                                                    text = label,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = (if (active) activeFg else c.textSecondary).let {
                                                        if (controlsEnabled) it else it.copy(alpha = 0.5f)
                                                    },
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (showRepeatOptions) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(Res.string.reminder_repeat_label),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.textSecondary,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    listOf(
                                        ReminderRepeat.None to stringResource(Res.string.repeat_once),
                                        ReminderRepeat.Daily to repeatRuleLabel(ReminderRepeat.Daily),
                                        ReminderRepeat.Weekly to repeatRuleLabel(ReminderRepeat.Weekly),
                                        ReminderRepeat.Monthly to repeatRuleLabel(ReminderRepeat.Monthly),
                                        ReminderRepeat.Yearly to repeatRuleLabel(ReminderRepeat.Yearly),
                                    ).forEach { (rule, label) ->
                                        TogglePill(
                                            label = label,
                                            selected = repeatRule == rule,
                                            accent = boardAccent,
                                            enabled = controlsEnabled,
                                            minTouchHeight = KntSizes.compactTouchTarget,
                                        ) {
                                            repeatRule = rule
                                        }
                                    }
                                }
                            }
                            if (repeatRule != ReminderRepeat.None) {
                                val effectiveIso = UtcTime.formatIsoDate(effectiveDate)
                                val startLabel = formatDayWithWeekday(effectiveIso)
                                val timeLabel = formatLocalTime12(hour24, minute)
                                val effectiveAnchor = anchorDay ?: effectiveDate.day
                                val previewText = when (repeatRule) {
                                    ReminderRepeat.Daily -> stringResource(Res.string.reminder_preview_daily, timeLabel, startLabel)
                                    ReminderRepeat.Weekly -> {
                                        val weekdayLabel = weekdayShortName(effectiveIso) ?: startLabel
                                        stringResource(Res.string.reminder_preview_weekly, weekdayLabel, timeLabel, startLabel)
                                    }
                                    ReminderRepeat.Monthly -> if (effectiveAnchor >= 29) {
                                        stringResource(Res.string.reminder_preview_monthly_clamp, effectiveAnchor, timeLabel, startLabel)
                                    } else {
                                        stringResource(Res.string.reminder_preview_monthly, effectiveAnchor, timeLabel, startLabel)
                                    }
                                    ReminderRepeat.Yearly -> stringResource(
                                        Res.string.reminder_preview_yearly,
                                        formatShortMonthDay(UtcTime.formatIsoDate(pickedDate)),
                                        timeLabel,
                                        startLabel,
                                    )
                                    ReminderRepeat.None -> ""
                                }
                                Text(
                                    text = previewText,
                                    fontSize = 11.sp,
                                    color = c.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (errorText != null) {
                            InlineErrorRow(errorText)
                        }
                    }
                }
                HorizontalDivider(color = c.borderSubtle)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(enabled = confirmEnabled, onClick = onDismiss) {
                        Text(stringResource(Res.string.cancel), color = c.textSecondary)
                    }
                    Button(
                        enabled = confirmEnabled,
                        onClick = { onConfirm(effectiveDate, hour24, minute, repeatRule, anchorDay) },
                        colors = ButtonDefaults.buttonColors(containerColor = boardAccent, contentColor = onAccent),
                        shape = RoundedCornerShape(KntRadii.button),
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = onAccent,
                            )
                        } else {
                            Text(stringResource(Res.string.ui_set), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeDropdownField(
    items: List<Int>,
    selected: Int,
    enabled: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (Int) -> Unit,
    contentDescription: String,
    accentColor: Color,
) {
    val c = KntTheme.colors
    val accessibleAccent = ensureAccentContrast(accentColor, c.surface, 4.5f)
    val menuScrollState = rememberScrollState()
    var scrolledOnOpen by remember(expanded) { mutableStateOf(false) }
    LaunchedEffect(expanded, menuScrollState.maxValue) {
        val maxVal = menuScrollState.maxValue
        if (expanded && !scrolledOnOpen && maxVal in 1 until Int.MAX_VALUE) {
            scrolledOnOpen = true
            val idx = items.indexOf(selected).coerceAtLeast(0)
            val target = ((maxVal.toLong() * idx) / (items.size - 1).coerceAtLeast(1)).toInt()
            menuScrollState.scrollTo(target)
        }
    }
    Box {
        Surface(
            shape = RoundedCornerShape(KntRadii.rMd),
            color = c.surfaceAlt,
            border = BorderStroke(1.dp, if (expanded) accentColor else c.border),
            modifier = Modifier
                .heightIn(min = KntSizes.compactTouchTarget)
                .clip(RoundedCornerShape(KntRadii.rMd))
                .clickable(enabled = enabled) { onExpandedChange(true) }
                .semantics { this.contentDescription = contentDescription },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = selected.toString().padStart(2, '0'),
                    color = if (enabled) c.textPrimary else c.textMuted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                Icon(
                    painterResource(KntIcons.ExpandMore),
                    contentDescription = null,
                    tint = c.textMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            containerColor = c.surface,
            border = BorderStroke(1.dp, c.border),
        ) {
            Box(
                modifier = Modifier
                    .width(84.dp)
                    .heightIn(max = 220.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .kntVerticalScrollbar(menuScrollState)
                        .verticalScroll(menuScrollState)
                        .padding(end = if (menuScrollState.maxValue > 0 && menuScrollState.maxValue < Int.MAX_VALUE) 6.dp else 0.dp),
                ) {
                    items.forEach { value ->
                        val isSelected = value == selected
                        DropdownMenuItem(
                            modifier = Modifier.semantics { this.selected = isSelected },
                            text = {
                                Text(
                                    text = value.toString().padStart(2, '0'),
                                    color = if (isSelected) accessibleAccent else c.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                onSelect(value)
                                onExpandedChange(false)
                            },
                        )
                    }
                }
            }
        }
    }
}

internal fun to24Hour(hour12: Int, isPm: Boolean): Int {
    val h = hour12.coerceIn(1, 12)
    return when {
        !isPm && h == 12 -> 0
        isPm && h == 12 -> 12
        isPm -> h + 12
        else -> h
    }
}

private fun defaultReminderDateTimeParts(): Triple<LocalDateParts, Int, Int> {
    val localNow = UtcTime.utcIsoToLocalParts(UtcTime.nowUtcIso())
    val nowDate = UtcTime.nowLocalDateParts()
    return if (localNow == null) Triple(nowDate, 9, 0)
    else if (localNow.hour >= 23) Triple(UtcTime.addDaysToLocalDate(nowDate, 1), 0, 0)
    else Triple(nowDate, localNow.hour + 1, 0)
}

internal fun resolveReminderSchedule(
    pickedDate: LocalDateParts,
    hour24: Int,
    minute: Int,
    rule: ReminderRepeat,
    nowEpochSeconds: Long = UtcTime.nowEpochSeconds(),
): Pair<LocalDateParts, Int?> {
    if (rule == ReminderRepeat.None) return pickedDate to null
    val anchorDay = if (rule == ReminderRepeat.Monthly || rule == ReminderRepeat.Yearly) pickedDate.day else null
    val effectiveDate = resolveRepeatStartDate(pickedDate, hour24, minute, rule, pickedDate.day, nowEpochSeconds)
    return effectiveDate to anchorDay
}

private fun resolveRepeatStartDate(
    date: LocalDateParts,
    hour: Int,
    minute: Int,
    rule: ReminderRepeat,
    anchorDay: Int = date.day,
    nowSecs: Long = UtcTime.nowEpochSeconds(),
): LocalDateParts {
    var candidate = date
    if (rule == ReminderRepeat.None) return candidate
    val anchor = anchorDay.coerceIn(1, 31)
    var guard = 0
    while (guard < 4096) {
        val candidateIso = UtcTime.localDateTimeToUtcIso(candidate, hour, minute)
        val candidateSecs = UtcTime.parseUtcEpochSecs(candidateIso) ?: return candidate
        if (candidateSecs > nowSecs) return candidate
        val next = UtcTime.advanceLocalDateForRepeat(candidate, rule.dbStr, anchor)
        if (next == candidate) return candidate
        candidate = next
        guard++
    }
    return candidate
}
