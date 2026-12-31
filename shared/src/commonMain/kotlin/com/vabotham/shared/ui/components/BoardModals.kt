package com.vabotham.shared.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.vabotham.shared.ui.theme.KntIcons
import org.jetbrains.compose.resources.painterResource
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.shared.resources.*
import org.jetbrains.compose.resources.stringResource
import com.vabotham.core.Board
import com.vabotham.core.BoardTemplate
import com.vabotham.core.Lane
import com.vabotham.core.LaneDeleteMode
import com.vabotham.core.LaneIcons
import com.vabotham.core.KntException
import com.vabotham.core.Validation
import com.vabotham.shared.data.TrelloImportParser
import com.vabotham.shared.data.TrelloImportError
import com.vabotham.shared.data.TrelloImportPreview
import com.vabotham.shared.data.TrelloParseResult
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.onAccentColor
import com.vabotham.shared.platform.LocalPlatformActions
import com.vabotham.shared.ui.screens.DesktopRailTooltip
import com.vabotham.shared.ui.theme.KntRadii
import com.vabotham.shared.ui.theme.ensureAccentContrast
import com.vabotham.shared.ui.theme.platformEmojiFontFamily

@Composable
fun kntTextFieldColors(focusAccent: Color, isError: Boolean = false) = KntTheme.colors.let { c ->
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = c.inputBg,
        unfocusedContainerColor = c.inputBg,
        focusedBorderColor = if (isError) c.danger else focusAccent,
        unfocusedBorderColor = if (isError) c.danger else c.border,
        errorBorderColor = c.danger,
        focusedTextColor = c.textPrimary,
        unfocusedTextColor = c.textPrimary,
        focusedPlaceholderColor = c.textMuted,
        unfocusedPlaceholderColor = c.textMuted,
        focusedLabelColor = if (isError) c.danger else focusAccent,
        unfocusedLabelColor = c.textSecondary,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardFormSheet(
    editing: Board?,
    isSaving: Boolean,
    serverError: String?,
    onClearError: () -> Unit,
    onSave: (
        name: String,
        template: BoardTemplate,
        accentHex: String?,
        includeSampleCards: Boolean,
        prefixMode: String,
        iconKind: String?,
        iconValue: String?,
        backgroundPreset: String,
        description: String,
    ) -> Unit,
    onImportTrello: ((
        name: String,
        accentHex: String?,
        includeArchived: Boolean,
        trelloBoardJson: String,
        prefixMode: String,
        iconKind: String?,
        iconValue: String?,
        description: String,
        backgroundPreset: String,
    ) -> Unit)? = null,
    onDelete: ((Board) -> Unit)? = null,
    onDismiss: () -> Unit,
    readOnly: Boolean = false,
) {
    val c = KntTheme.colors
    val actions = LocalPlatformActions.current
    val invalidImportMsg = stringResource(Res.string.board_import_invalid_file)
    val boardNameEmptyMsg = stringResource(Res.string.ui_board_name_cannot_be_empty)
    val boardDescTooLongMsg = stringResource(Res.string.ui_board_description_too_long)
    val chooseColorBgLabel = stringResource(Res.string.ui_choose_color_background)
    val chooseEmojiLabel = stringResource(Res.string.ui_choose_emoji)
    val editKey = editing?.id
    var name by remember(editKey) { mutableStateOf(editing?.name.orEmpty()) }
    var description by remember(editKey) { mutableStateOf(editing?.description.orEmpty()) }
    var createMode by remember(editKey) { mutableStateOf("template") }
    var template by remember(editKey) { mutableStateOf(editing?.template ?: BoardTemplate.ClassicKanban) }
    var fillSampleCards by remember(editKey) { mutableStateOf(false) }
    var includeArchivedImport by remember(editKey) { mutableStateOf(false) }
    var importPreview by remember(editKey) { mutableStateOf<TrelloImportPreview?>(null) }
    var importError by remember(editKey) { mutableStateOf<TrelloImportError?>(null) }
    var importFileMissing by remember(editKey) { mutableStateOf(false) }
    var accentHex by remember(editKey) { mutableStateOf(editing?.themeAccent?.takeIf { it.isNotBlank() }) }
    var prefixMode by remember(editKey) { mutableStateOf(editing?.prefixMode ?: "color") }
    var iconKind by remember(editKey) { mutableStateOf(editing?.iconKind) }
    var iconValue by remember(editKey) { mutableStateOf(editing?.iconValue) }
    var backgroundPreset by remember(editKey) { mutableStateOf(editing?.backgroundPreset ?: "default") }
    var showColorDialog by remember(editKey) { mutableStateOf(false) }
    var showEmojiDialog by remember(editKey) { mutableStateOf(false) }
    var localError by remember(editKey) { mutableStateOf<String?>(null) }
    var descError by remember(editKey) { mutableStateOf<String?>(null) }
    var confirmDelete by remember(editKey) { mutableStateOf(false) }
    val nameFocus = remember(editKey) { FocusRequester() }
    val descFocus = remember(editKey) { FocusRequester() }

    fun handleTrelloFile(fileName: String, bytes: ByteArray) {
        when (val res = TrelloImportParser.parse(fileName, bytes)) {
            is TrelloParseResult.Ok -> {
                importPreview = res.preview
                importError = null
                importFileMissing = false
                name = res.preview.boardName
                description = res.preview.boardDescription
                localError = null
                descError = null
                onClearError()
            }
            is TrelloParseResult.Err -> {
                importPreview = null
                importError = res.error
                importFileMissing = false
            }
        }
    }

    val activeError = localError ?: serverError
    val importErrorText = when {
        importFileMissing -> invalidImportMsg
        else -> importError?.let { localizedTrelloError(it) }
    }
    val previewAccent = parseHexColor(accentHex, c.accent)
    val effectiveEmoji = if (prefixMode == "icon" && iconKind == "emoji" && !iconValue.isNullOrBlank()) iconValue else null
    val effectivePrefixMode = if (effectiveEmoji != null) "icon" else "color"
    val normalizedDesc = description.replace("\r\n", "\n").replace('\r', '\n').trim()
    val previewDesc = normalizedDesc.replace('\n', ' ')
    val descBytes = Validation.utf8ByteLength(normalizedDesc)
    val descOverLimit = descBytes > Validation.MAX_BOARD_DESCRIPTION_LEN

    ModalBottomSheet(
        onDismissRequest = {
            if (!isSaving) {
                onClearError()
                onDismiss()
            }
        },
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { !isSaving || it != SheetValue.Hidden },
        ),
        shape = KntRadii.bottomSheetShape,
        containerColor = c.surface,
        contentColor = c.textPrimary,
    ) {
        val boardScrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .kntVerticalScrollbar(boardScrollState)
                .verticalScroll(boardScrollState)
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = if (editing == null) stringResource(Res.string.ui_new_board_title) else stringResource(Res.string.ui_edit_board_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = c.textPrimary,
            )

            Surface(
                shape = RoundedCornerShape(KntRadii.rLg),
                color = Color.Transparent,
                border = BorderStroke(1.dp, previewAccent.copy(alpha = 0.45f)),
            ) {
                Box(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(KntRadii.rLg))) {
                    BoardBackgroundLayer(
                        presetId = backgroundPreset,
                        boardAccent = previewAccent,
                        modifier = Modifier.matchParentSize(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LanePrefixIcon(effectivePrefixMode, if (effectiveEmoji != null) "emoji" else null, effectiveEmoji, previewAccent, iconSize = 16.dp)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = name.trim().ifEmpty { stringResource(Res.string.ui_board_preview) },
                                color = c.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (previewDesc.isNotEmpty()) {
                                Text(
                                    text = previewDesc,
                                    color = c.textMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PreviewStyleIconButton(
                                tooltip = chooseColorBgLabel,
                                borderColor = previewAccent.copy(alpha = 0.72f),
                                enabled = !readOnly && !isSaving,
                                dimmed = readOnly,
                                onClick = { showColorDialog = true },
                            ) {
                                Icon(
                                    painter = painterResource(KntIcons.Palette),
                                    contentDescription = null,
                                    tint = ensureAccentContrast(previewAccent, c.surface, 3f),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            PreviewStyleIconButton(
                                tooltip = chooseEmojiLabel,
                                borderColor = if (effectiveEmoji != null) previewAccent.copy(alpha = 0.72f) else c.borderStrong,
                                enabled = !readOnly && !isSaving,
                                dimmed = readOnly,
                                onClick = { showEmojiDialog = true },
                            ) {
                                if (effectiveEmoji != null) {
                                    val emojiFontFamily = remember { platformEmojiFontFamily() }
                                    Text(
                                        text = effectiveEmoji,
                                        fontSize = 18.sp,
                                        fontFamily = emojiFontFamily,
                                    )
                                } else {
                                    Icon(
                                        painter = painterResource(KntIcons.StickerAdd),
                                        contentDescription = null,
                                        tint = c.textSecondary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (readOnly) {
                Surface(
                    shape = RoundedCornerShape(KntRadii.rMd),
                    color = c.warningSoft,
                    border = BorderStroke(1.dp, c.warning.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(Res.string.board_readonly_banner),
                        color = c.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            OutlinedTextField(
                value = name,
                enabled = !readOnly,
                onValueChange = {
                    name = it
                    localError = null
                    onClearError()
                },
                label = { Text(stringResource(Res.string.ui_board_name)) },
                placeholder = { Text(stringResource(Res.string.ui_e_g_product_roadmap)) },
                singleLine = true,
                isError = activeError != null,
                modifier = Modifier.fillMaxWidth().focusRequester(nameFocus),
                shape = RoundedCornerShape(KntRadii.rMd),
                colors = kntTextFieldColors(previewAccent, isError = activeError != null),
            )

            if (activeError != null) {
                InlineErrorRow(activeError)
            }

            OutlinedTextField(
                value = description,
                enabled = !readOnly,
                onValueChange = {
                    description = it
                    descError = null
                    onClearError()
                },
                label = { Text(stringResource(Res.string.ui_board_description)) },
                placeholder = { Text(stringResource(Res.string.ui_board_description_placeholder), fontSize = 13.sp) },
                textStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
                minLines = 2,
                maxLines = 4,
                isError = descError != null || descOverLimit,
                supportingText = if (descBytes > 0 || descError != null) {
                    {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                descError?.let { InlineErrorRow(it) }
                            }
                            Text(
                                text = "$descBytes / ${Validation.MAX_BOARD_DESCRIPTION_LEN}",
                                color = if (descOverLimit) c.dangerText else c.textMuted,
                                fontSize = 11.sp,
                            )
                        }
                    }
                } else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 92.dp)
                    .focusRequester(descFocus),
                shape = RoundedCornerShape(KntRadii.rMd),
                colors = kntTextFieldColors(previewAccent, isError = descError != null || descOverLimit),
            )

            if (editing == null) {
                Surface(
                    shape = RoundedCornerShape(KntRadii.rMd),
                    color = c.surfaceAlt,
                    border = BorderStroke(1.dp, c.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf("template" to stringResource(Res.string.ui_from_template), "import" to stringResource(Res.string.ui_import_board)).forEach { (id, label) ->
                            val selected = createMode == id
                            Surface(
                                shape = RoundedCornerShape(KntRadii.rMd),
                                color = if (selected) c.surface else Color.Transparent,
                                border = if (selected) BorderStroke(1.dp, c.border) else null,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(enabled = !readOnly) {
                                        createMode = id
                                        importError = null
                                        importFileMissing = false
                                    },
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        color = if (selected) c.textPrimary else c.textSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }

                if (createMode == "template") {
                    Text(stringResource(Res.string.ui_template), color = c.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val options = listOf(
                            Triple(BoardTemplate.ClassicKanban, stringResource(Res.string.ui_classic_kanban), stringResource(Res.string.ui_to_do_in_progress_done)),
                            Triple(BoardTemplate.WeeklyPlanner, stringResource(Res.string.ui_weekly_planner), stringResource(Res.string.ui_this_week_today_done)),
                            Triple(BoardTemplate.DailyRoutines, stringResource(Res.string.ui_daily_routines), stringResource(Res.string.ui_morning_afternoon_evening_done)),
                            Triple(BoardTemplate.StudyLearning, stringResource(Res.string.ui_study_learning), stringResource(Res.string.ui_to_study_practicing_reviewed)),
                            Triple(BoardTemplate.RetroStartStopContinue, stringResource(Res.string.ui_retrospective), stringResource(Res.string.ui_start_stop_continue)),
                            Triple(BoardTemplate.Blank, stringResource(Res.string.ui_blank), stringResource(Res.string.ui_start_with_no_lanes)),
                        )
                        options.forEach { (tpl, label, desc) ->
                            val selected = template == tpl
                            Surface(
                                shape = RoundedCornerShape(KntRadii.rMd),
                                color = if (selected) previewAccent.copy(alpha = if (c.dark) 0.18f else 0.10f) else c.surfaceAlt,
                                border = BorderStroke(1.dp, if (selected) previewAccent else c.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !readOnly) { template = tpl },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = selected, enabled = !readOnly, onClick = { template = tpl })
                                    Spacer(Modifier.width(6.dp))
                                    Column {
                                        Text(label, color = c.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                        Text(desc, color = c.textMuted, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                    if (template != BoardTemplate.Blank) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(KntRadii.rMd))
                                .clickable(enabled = !readOnly) { fillSampleCards = !fillSampleCards }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = fillSampleCards,
                                enabled = !readOnly,
                                onCheckedChange = { fillSampleCards = it },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = previewAccent,
                                    uncheckedColor = c.borderStrong,
                                    checkmarkColor = onAccentColor(previewAccent),
                                ),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(Res.string.ui_fill_with_sample_cards),
                                color = c.textSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(Res.string.ui_source), color = c.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rPill),
                            color = c.accentSoft,
                            border = BorderStroke(1.dp, c.accent),
                        ) {
                            Text(
                                text = stringResource(Res.string.trello_json_format),
                                color = c.accentText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }

                    val preview = importPreview
                    Surface(
                        shape = RoundedCornerShape(KntRadii.rMd),
                        color = if (importErrorText != null) c.dangerSoft else c.surfaceAlt,
                        border = BorderStroke(
                            1.dp,
                            when {
                                importErrorText != null -> c.danger
                                preview != null -> c.success
                                else -> c.border
                            },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(
                                    painter = painterResource(if (preview != null) KntIcons.CheckCircle else KntIcons.UploadFile),
                                    contentDescription = null,
                                    tint = if (preview != null) c.success else c.textMuted,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = preview?.fileName ?: stringResource(Res.string.board_import_choose_file),
                                    color = if (preview != null) c.textPrimary else c.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = if (preview != null) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedButton(
                                    enabled = !readOnly,
                                    onClick = { actions.pickFile("application/json") { fileName, bytes -> handleTrelloFile(fileName, bytes) } },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(KntRadii.rMd),
                                    border = BorderStroke(1.dp, c.borderStrong),
                                ) {
                                    Text(if (preview != null) stringResource(Res.string.ui_change) else stringResource(Res.string.ui_browse), fontSize = 11.sp, color = c.textPrimary)
                                }
                            }
                            if (preview == null) {
                                Text(
                                    text = stringResource(Res.string.trello_export_hint),
                                    color = c.textMuted,
                                    fontSize = 11.sp,
                                )
                            }
                            if (preview != null) {
                                Text(
                                    text = stringResource(Res.string.trello_preview_summary, preview.lists, preview.openCards, preview.labels, preview.checklistItems),
                                    color = c.textSecondary,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }

                    if (importErrorText != null) {
                        InlineErrorRow(importErrorText)
                    }

                    if (preview != null && preview.archivedCards > 0) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(KntRadii.rMd))
                                .clickable(enabled = !readOnly) { includeArchivedImport = !includeArchivedImport }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = includeArchivedImport,
                                enabled = !readOnly,
                                onCheckedChange = { includeArchivedImport = it },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = previewAccent,
                                    uncheckedColor = c.borderStrong,
                                    checkmarkColor = onAccentColor(previewAccent),
                                ),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(Res.string.trello_include_archived, preview.archivedCards),
                                color = c.textSecondary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (editing != null && onDelete != null) {
                    OutlinedButton(
                        enabled = !isSaving && !readOnly,
                        onClick = { confirmDelete = true },
                        border = BorderStroke(1.dp, c.danger.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.dangerText),
                        shape = RoundedCornerShape(KntRadii.rMd),
                    ) {
                        Icon(painterResource(KntIcons.DeleteOutline), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(Res.string.ui_delete))
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = {
                        onClearError()
                        onDismiss()
                    },
                    enabled = !isSaving,
                ) {
                    Text(stringResource(Res.string.cancel), color = c.textSecondary)
                }
                Button(
                    enabled = !isSaving && !readOnly,
                    onClick = {
                        val trimmed = name.trim()
                        val cleanDesc = description.replace("\r\n", "\n").replace('\r', '\n').trim()
                        val cleanIconValue = effectiveEmoji
                        val cleanIconKind = if (cleanIconValue != null) "emoji" else null
                        val cleanPrefixMode = if (cleanIconValue != null) "icon" else "color"
                        if (editing == null && createMode == "import") {
                            val preview = importPreview
                            if (preview == null) {
                                importFileMissing = true
                            } else if (trimmed.isEmpty()) {
                                localError = boardNameEmptyMsg
                                nameFocus.requestFocus()
                            } else if (Validation.utf8ByteLength(cleanDesc) > Validation.MAX_BOARD_DESCRIPTION_LEN) {
                                descError = boardDescTooLongMsg
                                descFocus.requestFocus()
                            } else {
                                onImportTrello?.invoke(
                                    trimmed,
                                    accentHex,
                                    includeArchivedImport,
                                    preview.leanJson,
                                    cleanPrefixMode,
                                    cleanIconKind,
                                    cleanIconValue,
                                    cleanDesc,
                                    backgroundPreset,
                                )
                            }
                        } else if (trimmed.isEmpty()) {
                            localError = boardNameEmptyMsg
                            nameFocus.requestFocus()
                        } else if (Validation.utf8ByteLength(cleanDesc) > Validation.MAX_BOARD_DESCRIPTION_LEN) {
                            descError = boardDescTooLongMsg
                            descFocus.requestFocus()
                        } else {
                            onSave(
                                trimmed,
                                template,
                                accentHex,
                                editing == null && template != BoardTemplate.Blank && fillSampleCards,
                                cleanPrefixMode,
                                cleanIconKind,
                                cleanIconValue,
                                backgroundPreset,
                                cleanDesc,
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = previewAccent,
                        contentColor = onAccentColor(previewAccent),
                        disabledContainerColor = previewAccent.copy(alpha = 0.6f),
                        disabledContentColor = onAccentColor(previewAccent).copy(alpha = 0.85f),
                    ),
                    shape = RoundedCornerShape(KntRadii.rMd),
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = onAccentColor(previewAccent))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                editing != null -> stringResource(Res.string.ui_saving)
                                createMode == "import" -> stringResource(Res.string.ui_importing)
                                else -> stringResource(Res.string.ui_creating)
                            },
                        )
                    } else {
                        Text(
                            when {
                                editing != null -> stringResource(Res.string.save)
                                createMode == "import" -> stringResource(Res.string.ui_import_board_button)
                                else -> stringResource(Res.string.ui_create_board)
                            },
                        )
                    }
                }
            }
        }
    }

    if (showColorDialog) {
        BoardColorDialog(
            selectedHex = accentHex,
            selectedPreset = backgroundPreset,
            onSelectHex = { accentHex = it },
            onSelectPreset = { backgroundPreset = it },
            onDismiss = { showColorDialog = false },
        )
    }

    if (showEmojiDialog) {
        EmojiPickerDialog(
            selectedEmoji = effectiveEmoji,
            accentColor = previewAccent,
            onSelect = { emoji ->
                prefixMode = "icon"
                iconKind = "emoji"
                iconValue = emoji
            },
            onUseColorDot = {
                prefixMode = "color"
                iconKind = null
                iconValue = null
            },
            onDismiss = { showEmojiDialog = false },
        )
    }

    if (confirmDelete && editing != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = c.surface,
            title = { Text(stringResource(Res.string.delete_named_question, editing.name), color = c.textPrimary) },
            text = { Text(stringResource(Res.string.board_delete_message), color = c.textSecondary) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        onDelete(editing)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.danger, contentColor = onAccentColor(c.danger)),
                ) { Text(stringResource(Res.string.ui_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(Res.string.cancel), color = c.textSecondary) }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LaneFormSheet(
    editing: Lane?,
    otherLanes: List<Lane>,
    boardAccent: Color,
    isSaving: Boolean,
    serverError: String?,
    onClearError: () -> Unit,
    onSave: (
        name: String,
        accentHex: String?,
        wipLimit: Int?,
        isDone: Boolean,
        prefixMode: String,
        iconKind: String?,
        iconValue: String?,
    ) -> Unit,
    onDelete: ((laneId: String, mode: LaneDeleteMode, targetLaneId: String?) -> Unit)? = null,
    onDismiss: () -> Unit,
    readOnly: Boolean = false,
) {
    val c = KntTheme.colors
    val emptyLaneMsg = stringResource(Res.string.ui_lane_name_cannot_be_empty)
    val chooseEmojiMsg = stringResource(Res.string.lane_emoji_required)
    val invalidEmojiMsg = stringResource(Res.string.ui_enter_one_valid_emoji)
    val lanePrefixInvalidMsg = stringResource(Res.string.lane_prefix_invalid)
    val editKey = editing?.id
    var name by remember(editKey) { mutableStateOf(editing?.name.orEmpty()) }
    var accentHex by remember(editKey) { mutableStateOf(editing?.accentColor) }
    var wipLimit by remember(editKey) { mutableIntStateOf(editing?.wipLimit ?: 0) }
    var isDoneLane by remember(editKey) { mutableStateOf(editing?.isDone ?: false) }
    var prefixMode by remember(editKey) { mutableStateOf(editing?.prefixMode ?: "color") }
    var iconKind by remember(editKey) { mutableStateOf(editing?.iconKind) }
    var iconValue by remember(editKey) { mutableStateOf(editing?.iconValue) }
    var localError by remember(editKey) { mutableStateOf<String?>(null) }
    var showDeleteDialog by remember(editKey) { mutableStateOf(false) }
    var deleteMode by remember(editKey) {
        mutableStateOf(if (otherLanes.isNotEmpty()) LaneDeleteMode.MoveCardsTo else LaneDeleteMode.DeleteCards)
    }
    var targetLaneId by remember(editKey) { mutableStateOf(otherLanes.firstOrNull()?.id) }

    // Keep user's selected targetLaneId across SSE refreshes unless that lane disappeared.
    LaunchedEffect(otherLanes) {
        if (otherLanes.isEmpty()) {
            deleteMode = LaneDeleteMode.DeleteCards
            targetLaneId = null
        } else if (targetLaneId == null || otherLanes.none { it.id == targetLaneId }) {
            targetLaneId = otherLanes.first().id
        }
    }

    val activeError = localError ?: serverError

    ModalBottomSheet(
        onDismissRequest = {
            if (!isSaving) {
                onClearError()
                onDismiss()
            }
        },
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { !isSaving || it != SheetValue.Hidden },
        ),
        shape = KntRadii.bottomSheetShape,
        containerColor = c.surface,
        contentColor = c.textPrimary,
    ) {
        val laneFormScrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .kntVerticalScrollbar(laneFormScrollState)
                .verticalScroll(laneFormScrollState)
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = if (editing == null) stringResource(Res.string.ui_new_lane) else stringResource(Res.string.ui_edit_lane_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = c.textPrimary,
            )

            if (readOnly) {
                Surface(
                    shape = RoundedCornerShape(KntRadii.rMd),
                    color = c.warningSoft,
                    border = BorderStroke(1.dp, c.warning.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(Res.string.lane_readonly_banner),
                        color = c.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            OutlinedTextField(
                value = name,
                enabled = !readOnly,
                onValueChange = {
                    name = it
                    localError = null
                    onClearError()
                },
                label = { Text(stringResource(Res.string.ui_lane_name)) },
                placeholder = { Text(stringResource(Res.string.ui_e_g_in_review)) },
                singleLine = true,
                isError = activeError != null,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(KntRadii.rMd),
                colors = kntTextFieldColors(boardAccent, isError = activeError != null),
            )

            if (activeError != null) InlineErrorRow(activeError)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(Res.string.ui_card_limit), color = c.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (wipLimit <= 0) stringResource(Res.string.ui_no_card_limit) else stringResource(Res.string.warn_over_card_limit, wipLimit),
                        color = c.textMuted,
                        fontSize = 12.sp,
                    )
                }
                IconButton(enabled = !readOnly, onClick = { if (wipLimit > 0) wipLimit-- }) {
                    Icon(painterResource(KntIcons.Remove), contentDescription = stringResource(Res.string.ui_decrease_card_limit), tint = c.textSecondary)
                }
                Text(
                    text = if (wipLimit <= 0) "∞" else "$wipLimit",
                    fontWeight = FontWeight.Bold,
                    color = c.textPrimary,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                IconButton(enabled = !readOnly, onClick = { if (wipLimit < 99) wipLimit++ }) {
                    Icon(painterResource(KntIcons.Add), contentDescription = stringResource(Res.string.ui_increase_card_limit), tint = c.textSecondary)
                }
            }

            Text(stringResource(Res.string.ui_lane_accent), color = c.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            AccentSwatchPicker(
                selectedHex = accentHex,
                enabled = !readOnly,
                onSelect = { accentHex = it },
                allowNone = true,
            )

            val previewAccent = parseHexColor(accentHex, boardAccent)
            LanePrefixSelector(
                mode = prefixMode,
                iconKind = iconKind,
                iconValue = iconValue,
                accentColor = previewAccent,
                laneName = name,
                onModeChange = { next ->
                    prefixMode = next
                    if (next == "icon" && iconKind != "emoji") {
                        iconKind = "emoji"
                        iconValue = ""
                    }
                },
                onIconChange = { kind, value ->
                    iconKind = kind
                    iconValue = value
                },
                enabled = !readOnly,
            )

            Surface(
                shape = RoundedCornerShape(KntRadii.rLg),
                color = if (isDoneLane) c.successSoft else c.surfaceAlt,
                border = BorderStroke(1.dp, if (isDoneLane) c.doneCardBorder else c.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !readOnly) { isDoneLane = !isDoneLane }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painterResource(KntIcons.CheckCircle),
                        contentDescription = null,
                        tint = if (isDoneLane) c.success else c.textMuted,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(Res.string.ui_mark_as_done_lane),
                            color = if (isDoneLane) c.successText else c.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            stringResource(Res.string.ui_cards_moved_here_are_marked_done),
                            color = c.textMuted,
                            fontSize = 11.sp,
                        )
                    }
                    Switch(
                        checked = isDoneLane,
                        enabled = !readOnly,
                        onCheckedChange = { isDoneLane = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = onAccentColor(c.success),
                            checkedTrackColor = c.success,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = c.surfaceHover,
                            uncheckedBorderColor = c.borderStrong,
                        ),
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (editing != null && onDelete != null) {
                    OutlinedButton(
                        enabled = !isSaving && !readOnly,
                        onClick = { showDeleteDialog = true },
                        border = BorderStroke(1.dp, c.danger.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.dangerText),
                        shape = RoundedCornerShape(KntRadii.rMd),
                    ) {
                        Icon(painterResource(KntIcons.DeleteOutline), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(Res.string.ui_delete))
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = {
                        onClearError()
                        onDismiss()
                    },
                    enabled = !isSaving,
                ) { Text(stringResource(Res.string.cancel), color = c.textSecondary) }
                Button(
                    enabled = !isSaving && !readOnly,
                    onClick = {
                        val trimmed = name.trim()
                        if (trimmed.isEmpty()) {
                            localError = emptyLaneMsg
                        } else if (prefixMode == "icon" && iconKind == "emoji" && iconValue.isNullOrBlank()) {
                            localError = chooseEmojiMsg
                        } else if (prefixMode == "icon" && iconKind == "emoji" && !EmojiCatalog.isValidEmoji(iconValue.orEmpty())) {
                            localError = invalidEmojiMsg
                        } else {
                            try {
                                val cleanIconValue = if (prefixMode == "icon") iconValue?.trim() else null
                                if (prefixMode == "icon") {
                                    LaneIcons.resolve(prefixMode, iconKind, cleanIconValue)
                                }
                                onSave(
                                    trimmed,
                                    accentHex,
                                    wipLimit.takeIf { it > 0 },
                                    isDoneLane,
                                    prefixMode,
                                    if (prefixMode == "icon") iconKind else null,
                                    cleanIconValue,
                                )
                            } catch (_: KntException) {
                                localError = lanePrefixInvalidMsg
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = boardAccent,
                        contentColor = onAccentColor(boardAccent),
                        disabledContainerColor = boardAccent.copy(alpha = 0.6f),
                        disabledContentColor = onAccentColor(boardAccent).copy(alpha = 0.85f),
                    ),
                    shape = RoundedCornerShape(KntRadii.rMd),
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = onAccentColor(boardAccent))
                        Spacer(Modifier.width(8.dp))
                        Text(if (editing == null) stringResource(Res.string.ui_adding) else stringResource(Res.string.ui_saving))
                    } else {
                        Text(if (editing == null) stringResource(Res.string.ui_add_lane_button) else stringResource(Res.string.save))
                    }
                }
            }
        }
    }

    if (showDeleteDialog && editing != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            containerColor = c.surface,
            title = { Text(stringResource(Res.string.delete_lane_named_question, editing.name), color = c.textPrimary) },
            text = {
                val deleteLaneScrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .heightIn(max = 280.dp)
                        .kntVerticalScrollbar(deleteLaneScrollState)
                        .verticalScroll(deleteLaneScrollState),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (otherLanes.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { deleteMode = LaneDeleteMode.MoveCardsTo },
                        ) {
                            RadioButton(
                                selected = deleteMode == LaneDeleteMode.MoveCardsTo,
                                onClick = { deleteMode = LaneDeleteMode.MoveCardsTo },
                            )
                            Text(stringResource(Res.string.ui_move_cards_to_another_lane), color = c.textPrimary, fontSize = 14.sp)
                        }
                        if (deleteMode == LaneDeleteMode.MoveCardsTo) {
                            otherLanes.forEach { dest ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 24.dp)
                                        .clickable { targetLaneId = dest.id },
                                ) {
                                    RadioButton(selected = targetLaneId == dest.id, onClick = { targetLaneId = dest.id })
                                    Text(dest.name, color = c.textSecondary, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { deleteMode = LaneDeleteMode.DeleteCards },
                    ) {
                        RadioButton(
                            selected = deleteMode == LaneDeleteMode.DeleteCards,
                            onClick = { deleteMode = LaneDeleteMode.DeleteCards },
                        )
                        Text(stringResource(Res.string.ui_delete_lane_and_all_its_cards), color = c.dangerText, fontSize = 14.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        onDelete(editing.id, deleteMode, targetLaneId)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.danger, contentColor = onAccentColor(c.danger)),
                ) { Text(stringResource(Res.string.ui_delete_lane)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text(stringResource(Res.string.cancel), color = c.textSecondary) }
            },
        )
    }
}

@Composable
fun InlineErrorRow(message: String) {
    val c = KntTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(painterResource(KntIcons.ErrorOutline), contentDescription = null, tint = c.danger, modifier = Modifier.size(16.dp))
        Text(message, color = c.dangerText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PreviewStyleIconButton(
    tooltip: String,
    borderColor: Color,
    enabled: Boolean,
    dimmed: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val c = KntTheme.colors
    DesktopRailTooltip(tooltip) {
        Surface(
            shape = RoundedCornerShape(KntRadii.rMd),
            color = c.surface.copy(alpha = 0.94f),
            border = BorderStroke(1.5.dp, borderColor),
            shadowElevation = 2.dp,
            modifier = Modifier
                .size(44.dp)
                .alpha(if (dimmed) 0.55f else 1f)
                .clip(RoundedCornerShape(KntRadii.rMd))
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = tooltip },
        ) {
            Box(contentAlignment = Alignment.Center) {
                content()
            }
        }
    }
}
