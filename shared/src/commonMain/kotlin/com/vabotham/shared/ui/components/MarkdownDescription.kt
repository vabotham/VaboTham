package com.vabotham.shared.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.vabotham.shared.ui.theme.KntIcons
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.shared.resources.*
import org.jetbrains.compose.resources.stringResource
import com.vabotham.core.MarkdownEditResult
import com.vabotham.core.MarkdownEdits
import com.vabotham.core.MarkdownLinkTarget
import com.vabotham.shared.platform.LocalPlatformActions
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.KntRadii
import com.vabotham.shared.ui.theme.KntSizes
import com.vabotham.shared.ui.theme.blendOver
import com.vabotham.shared.ui.theme.ensureAccentContrast

/** Default to Preview when an existing description has content or the board is read-only; Write when blank and editable. */
internal fun initialMarkdownPreviewMode(description: String, readOnly: Boolean): Boolean =
    readOnly || description.isNotBlank()

/**
 * Resizable Markdown description editor with formatting toolbar and Preview mode.
 * Markdown is edited as plain source; Preview renders safe Compose spans (no HTML/JS execution)
 * with clickable http(s) links opening the external browser.
 */
@Composable
fun MarkdownDescriptionSection(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    boardAccent: Color,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    cardKey: Any? = null,
    onFinishedEditing: () -> Unit = {},
) {
    val c = KntTheme.colors
    val actions = LocalPlatformActions.current
    val density = LocalDensity.current
    val boldPlaceholder = stringResource(Res.string.ui_bold_text)
    val italicPlaceholder = stringResource(Res.string.ui_italic_text)
    val strikethroughPlaceholder = stringResource(Res.string.markdown_strikethrough_placeholder)
    val codePlaceholder = stringResource(Res.string.markdown_code_placeholder)
    val linkPlaceholder = stringResource(Res.string.markdown_link_placeholder)
    val resizeContentDescription = stringResource(Res.string.markdown_resize_hint)
    val invalidLinkUrlMsg = stringResource(Res.string.ui_enter_a_valid_http_or_https_url)
    val focusRequester = remember { FocusRequester() }
    var pendingFocus by remember { mutableStateOf(false) }
    var hadEditorFocus by remember(cardKey) { mutableStateOf(false) }

    var previewMd by remember(cardKey, readOnly) {
        mutableStateOf(initialMarkdownPreviewMode(value.text, readOnly))
    }

    LaunchedEffect(previewMd, pendingFocus) {
        if (pendingFocus && !previewMd) {
            pendingFocus = false
            focusRequester.requestFocus()
        }
    }

    var headingMenuExpanded by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var linkUrl by remember { mutableStateOf("https://") }
    var linkError by remember { mutableStateOf<String?>(null) }
    var linkSelStart by remember { mutableIntStateOf(0) }
    var linkSelEnd by remember { mutableIntStateOf(0) }
    var linkEditTarget by remember { mutableStateOf<MarkdownLinkTarget.ExistingInlineLink?>(null) }

    // <= 0 means auto-grow up to default cap; positive value is a manual dragged height in dp.
    var manualHeightDp by rememberSaveable { mutableFloatStateOf(-1f) }
    var measuredHeightPx by remember { mutableIntStateOf(0) }

    val minHeightDp = 108f
    val maxHeightDp = 480f
    val manualHeight = manualHeightDp.takeIf { it > 0f }

    fun selectionStart(): Int = minOf(value.selection.start, value.selection.end)
    fun selectionEnd(): Int = maxOf(value.selection.start, value.selection.end)

    fun apply(result: MarkdownEditResult?) {
        if (result == null) return
        onValueChange(
            TextFieldValue(
                text = result.text,
                selection = TextRange(result.selectionStart, result.selectionEnd),
            ),
        )
        pendingFocus = true
    }

    fun openExternalLink(raw: String) {
        val url = MarkdownEdits.normalizeHttpUrl(raw) ?: return
        actions.openLink(url)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Header row with joined Write | Preview segmented toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(Res.string.ui_description), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.textSecondary)
            Spacer(Modifier.weight(1f))
            MarkdownModeToggle(
                previewMd = previewMd,
                readOnly = readOnly,
                accent = boardAccent,
                onSelectPreview = { targetPreview ->
                    if (readOnly && !targetPreview) return@MarkdownModeToggle
                    if (targetPreview && !previewMd) onFinishedEditing()
                    previewMd = targetPreview
                    if (!targetPreview) pendingFocus = true
                },
            )
        }

        if (!previewMd && !readOnly) {
            // Formatting toolbar (horizontal scroll for narrow screens)
            val toolbarScrollState = rememberScrollState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .kntHorizontalScrollbar(toolbarScrollState)
                    .horizontalScroll(toolbarScrollState)
                    .padding(bottom = if (toolbarScrollState.maxValue in 1 until Int.MAX_VALUE) 12.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box {
                    TextButton(
                        onClick = { headingMenuExpanded = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text(
                            text = MarkdownEdits.headingLevelAt(value.text, value.selection.start)?.let {
                                stringResource(Res.string.markdown_heading_short, it)
                            } ?: stringResource(Res.string.ui_body),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textSecondary,
                        )
                        Icon(
                            painter = painterResource(KntIcons.ArrowDropDown),
                            contentDescription = stringResource(Res.string.ui_text_size),
                            tint = c.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = headingMenuExpanded,
                        onDismissRequest = { headingMenuExpanded = false },
                        containerColor = c.surface,
                    ) {
                        ScrollableDropdownContent {
                            listOf(0 to stringResource(Res.string.ui_body), 1 to stringResource(Res.string.ui_heading_1), 2 to stringResource(Res.string.ui_heading_2), 3 to stringResource(Res.string.ui_heading_3))
                                .forEach { (level, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label, color = c.textPrimary, fontSize = 13.sp) },
                                        onClick = {
                                            headingMenuExpanded = false
                                            apply(
                                                MarkdownEdits.heading(
                                                    value.text,
                                                    selectionStart(),
                                                    selectionEnd(),
                                                    level,
                                                ),
                                            )
                                        },
                                    )
                                }
                        }
                    }
                }

                MarkdownToolButton(KntIcons.FormatBold, stringResource(Res.string.ui_bold)) {
                    apply(MarkdownEdits.toggleBold(value.text, selectionStart(), selectionEnd(), boldPlaceholder))
                }
                MarkdownToolButton(KntIcons.FormatItalic, stringResource(Res.string.ui_italic)) {
                    apply(MarkdownEdits.toggleItalic(value.text, selectionStart(), selectionEnd(), italicPlaceholder))
                }
                MarkdownToolButton(KntIcons.StrikethroughS, stringResource(Res.string.ui_strikethrough)) {
                    apply(MarkdownEdits.toggleStrikethrough(value.text, selectionStart(), selectionEnd(), strikethroughPlaceholder))
                }
                MarkdownToolButton(KntIcons.FormatListBulleted, stringResource(Res.string.ui_bulleted_list)) {
                    apply(MarkdownEdits.bulletList(value.text, selectionStart(), selectionEnd()))
                }
                MarkdownToolButton(KntIcons.FormatListNumbered, stringResource(Res.string.ui_numbered_list)) {
                    apply(MarkdownEdits.numberedList(value.text, selectionStart(), selectionEnd()))
                }
                MarkdownToolButton(KntIcons.FormatQuote, stringResource(Res.string.ui_quote)) {
                    apply(MarkdownEdits.quote(value.text, selectionStart(), selectionEnd()))
                }
                MarkdownToolButton(KntIcons.Code, stringResource(Res.string.ui_inline_code)) {
                    apply(MarkdownEdits.toggleInlineCode(value.text, selectionStart(), selectionEnd(), codePlaceholder))
                }
                MarkdownToolButton(KntIcons.Link, stringResource(Res.string.ui_insert_link)) {
                    when (val target = MarkdownEdits.linkTarget(value.text, selectionStart(), selectionEnd())) {
                        MarkdownLinkTarget.Blocked -> Unit
                        MarkdownLinkTarget.NewLink -> {
                            linkEditTarget = null
                            linkSelStart = selectionStart()
                            linkSelEnd = selectionEnd()
                            linkUrl = "https://"
                            linkError = null
                            showLinkDialog = true
                        }
                        is MarkdownLinkTarget.ExistingInlineLink -> {
                            linkEditTarget = target
                            linkUrl = MarkdownEdits.linkDestinationText(value.text, target)
                            linkError = null
                            showLinkDialog = true
                        }
                    }
                }
            }
        }

        // Resizable Write / Preview box (shared manual height)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { measuredHeightPx = it.height },
        ) {
            if (previewMd) {
                val previewHeightModifier = if (manualHeight != null) {
                    Modifier.height(manualHeight.dp)
                } else {
                    Modifier.heightIn(min = minHeightDp.dp, max = 260.dp)
                }
                val previewScrollState = rememberScrollState()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(previewHeightModifier)
                        .clip(RoundedCornerShape(KntRadii.rMd))
                        .background(c.surfaceAlt.copy(alpha = 0.45f))
                        .border(1.dp, c.borderSubtle, RoundedCornerShape(KntRadii.rMd))
                        .pointerInput(readOnly) {
                            if (!readOnly) {
                                detectTapGestures {
                                    previewMd = false
                                    pendingFocus = true
                                }
                            }
                        }
                        .kntVerticalScrollbar(previewScrollState)
                        .verticalScroll(previewScrollState)
                        .padding(12.dp),
                ) {
                    MarkdownPreview(
                        markdown = value.text,
                        linkColor = boardAccent,
                        onOpenLink = ::openExternalLink,
                    )
                }
            } else {
                val fieldHeightModifier = if (manualHeight != null) {
                    Modifier.height(manualHeight.dp)
                } else {
                    Modifier.heightIn(min = minHeightDp.dp)
                }
                OutlinedTextField(
                    value = value,
                    onValueChange = { newValue ->
                        val adjusted = MarkdownEdits.continueListOnNewline(
                            oldText = value.text,
                            oldSelStart = value.selection.start,
                            oldSelEnd = value.selection.end,
                            newText = newValue.text,
                            newSelStart = newValue.selection.start,
                            newSelEnd = newValue.selection.end,
                        )
                        onValueChange(
                            if (adjusted == null) {
                                newValue
                            } else {
                                TextFieldValue(
                                    text = adjusted.text,
                                    selection = TextRange(adjusted.selectionStart, adjusted.selectionEnd),
                                )
                            },
                        )
                    },
                    enabled = !readOnly,
                    placeholder = { Text(stringResource(Res.string.ui_add_details_or_markdown_notes)) },
                    minLines = if (manualHeight == null) 3 else 1,
                    maxLines = if (manualHeight == null) 8 else Int.MAX_VALUE,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(fieldHeightModifier)
                        .focusRequester(focusRequester)
                        .onFocusChanged { focusState ->
                            if (focusState.isFocused) {
                                hadEditorFocus = true
                            } else if (hadEditorFocus) {
                                hadEditorFocus = false
                                onFinishedEditing()
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (readOnly) return@onPreviewKeyEvent false
                            if (event.type == KeyEventType.KeyDown && event.isCtrlPressed) {
                                when (event.key) {
                                    Key.B -> {
                                        apply(MarkdownEdits.toggleBold(value.text, selectionStart(), selectionEnd(), boldPlaceholder))
                                        true
                                    }
                                    Key.I -> {
                                        apply(MarkdownEdits.toggleItalic(value.text, selectionStart(), selectionEnd(), italicPlaceholder))
                                        true
                                    }
                                    else -> false
                                }
                            } else false
                        },
                    shape = RoundedCornerShape(KntRadii.rMd),
                    colors = kntTextFieldColors(boardAccent),
                )
            }

            // Bottom-right drag handle (double-tap resets to auto height)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .size(30.dp)
                    .semantics {
                        contentDescription = resizeContentDescription
                    }
                    .pointerInput(minHeightDp, maxHeightDp) {
                        detectDragGestures(
                            onDragStart = {
                                if (manualHeightDp <= 0f) {
                                    manualHeightDp = (measuredHeightPx / density.density)
                                        .coerceIn(minHeightDp, maxHeightDp)
                                }
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val base = if (manualHeightDp > 0f) {
                                    manualHeightDp
                                } else {
                                    measuredHeightPx / density.density
                                }
                                manualHeightDp = (base + dragAmount.y / density.density)
                                    .coerceIn(minHeightDp, maxHeightDp)
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = { manualHeightDp = -1f })
                    },
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                    val span = size.width
                    val stroke = 1.2.dp.toPx()
                    for (i in 0..2) {
                        val offset = (i + 1) * span / 4f
                        drawLine(
                            color = c.textMuted,
                            start = Offset(size.width - offset, size.height),
                            end = Offset(size.width, size.height - offset),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
        }
    }

    if (showLinkDialog) {
        fun closeLinkDialog() {
            showLinkDialog = false
            linkError = null
            linkEditTarget = null
            pendingFocus = true
        }
        AlertDialog(
            onDismissRequest = { closeLinkDialog() },
            containerColor = c.surface,
            title = { Text(stringResource(Res.string.ui_insert_link), color = c.textPrimary, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = linkUrl,
                        onValueChange = {
                            linkUrl = it
                            linkError = null
                        },
                        label = { Text(stringResource(Res.string.ui_url)) },
                        singleLine = true,
                        isError = linkError != null,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(KntRadii.rMd),
                        colors = kntTextFieldColors(boardAccent, isError = linkError != null),
                    )
                    linkError?.let { InlineErrorRow(it) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val editTarget = linkEditTarget
                    val result = if (editTarget != null) {
                        MarkdownEdits.editLinkDestination(value.text, editTarget, linkUrl)
                    } else {
                        MarkdownEdits.link(
                            value.text,
                            linkSelStart,
                            linkSelEnd,
                            linkUrl,
                            linkPlaceholder,
                        )
                    }
                    if (result == null) {
                        linkError = invalidLinkUrlMsg
                    } else {
                        closeLinkDialog()
                        apply(result)
                    }
                }) {
                    Text(stringResource(Res.string.ui_insert), color = boardAccent)
                }
            },
            dismissButton = {
                TextButton(onClick = { closeLinkDialog() }) {
                    Text(stringResource(Res.string.cancel), color = c.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun MarkdownModeToggle(
    previewMd: Boolean,
    readOnly: Boolean,
    accent: Color,
    onSelectPreview: (Boolean) -> Unit,
) {
    val c = KntTheme.colors
    val selectedBg = accent.copy(alpha = if (c.dark) 0.25f else 0.14f)
    val selectedFg = ensureAccentContrast(accent, blendOver(selectedBg, c.surfaceAlt), 4.5f)
    val writeSelected = !previewMd && !readOnly
    val writeLabel = stringResource(Res.string.ui_write)
    val previewLabel = stringResource(Res.string.ui_preview)
    val writeColor = (if (writeSelected) selectedFg else c.textSecondary).let {
        if (!readOnly) it else it.copy(alpha = 0.45f)
    }
    val previewColor = if (previewMd) selectedFg else c.textSecondary
    val leftHalfShape = RoundedCornerShape(topStart = KntRadii.rPill, bottomStart = KntRadii.rPill)
    val rightHalfShape = RoundedCornerShape(topEnd = KntRadii.rPill, bottomEnd = KntRadii.rPill)

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.heightIn(min = KntSizes.touchTarget),
    ) {
        Surface(
            shape = RoundedCornerShape(KntRadii.rPill),
            color = c.surfaceAlt,
            border = BorderStroke(1.dp, c.border),
            modifier = Modifier.clearAndSetSemantics {},
        ) {
            Row(
                modifier = Modifier
                    .width(IntrinsicSize.Max)
                    .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(min = KntSizes.touchTarget)
                        .heightIn(min = 34.dp)
                        .background(if (writeSelected) selectedBg else Color.Transparent),
                ) {
                    Text(
                        text = writeLabel,
                        color = writeColor,
                        fontSize = 12.sp,
                        fontWeight = if (writeSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(c.border),
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(min = KntSizes.touchTarget)
                        .heightIn(min = 34.dp)
                        .background(if (previewMd) selectedBg else Color.Transparent),
                ) {
                    Text(
                        text = previewLabel,
                        color = previewColor,
                        fontSize = 12.sp,
                        fontWeight = if (previewMd) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
        // Full 48dp touch-target overlay aligned 50/50 over the compact 34dp pill halves.
        Row(
            modifier = Modifier
                .matchParentSize()
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(leftHalfShape)
                    .semantics {
                        role = Role.Tab
                        this.selected = writeSelected
                        this.contentDescription = writeLabel
                    }
                    .clickable(enabled = !readOnly) { onSelectPreview(false) },
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(rightHalfShape)
                    .semantics {
                        role = Role.Tab
                        this.selected = previewMd
                        this.contentDescription = previewLabel
                    }
                    .clickable { onSelectPreview(true) },
            )
        }
    }
}

@Composable
private fun MarkdownToolButton(
    icon: DrawableResource,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val c = KntTheme.colors
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(38.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
            tint = c.textSecondary,
            modifier = Modifier.size(19.dp),
        )
    }
}
