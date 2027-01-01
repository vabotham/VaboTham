package com.vabotham.shared.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vabotham.core.CardView
import com.vabotham.core.DuplicateCardRequest
import com.vabotham.core.Lane
import com.vabotham.core.Validation
import com.vabotham.shared.resources.*
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.contrastRatio
import org.jetbrains.compose.resources.stringResource
import com.vabotham.shared.ui.theme.KntRadii

internal fun duplicateCardDefaultTitle(
    baseTitle: String,
    isTemplate: Boolean,
    copySuffix: String,
): String {
    if (isTemplate) return baseTitle
    val normalizedSuffix = copySuffix.trim()
    if (normalizedSuffix.isEmpty()) {
        return Validation.utf8Truncate(baseTitle, Validation.MAX_CARD_TITLE_LEN)
    }
    val suffix = " $normalizedSuffix"
    val baseLimit = Validation.MAX_CARD_TITLE_LEN - Validation.utf8ByteLength(suffix)
    if (baseLimit <= 0) {
        return Validation.utf8Truncate(normalizedSuffix, Validation.MAX_CARD_TITLE_LEN)
    }
    val truncatedBase = Validation.utf8Truncate(baseTitle, baseLimit).trimEnd()
    return if (truncatedBase.isEmpty()) normalizedSuffix else "$truncatedBase$suffix"
}

@Composable
fun DuplicateCardDialog(
    source: CardView,
    lanes: List<Lane>,
    boardAccent: Color,
    isSaving: Boolean,
    readOnly: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (DuplicateCardRequest) -> Unit,
) {
    val c = KntTheme.colors
    val copySuffix = stringResource(Res.string.card_copy_suffix)
    val defaultTitle = remember(source.card.id, source.card.isTemplate, copySuffix) {
        duplicateCardDefaultTitle(source.card.title, source.card.isTemplate, copySuffix)
    }
    var title by remember(source.card.id) { mutableStateOf(defaultTitle) }
    var targetLaneId by remember(source.card.id) {
        mutableStateOf(
            source.card.laneId.takeIf { id -> lanes.any { it.id == id } } ?: lanes.firstOrNull()?.id.orEmpty(),
        )
    }
    var laneMenuOpen by remember { mutableStateOf(false) }
    var includeDescription by remember { mutableStateOf(true) }
    var includeTags by remember { mutableStateOf(true) }
    var includeChecklists by remember { mutableStateOf(true) }
    var keepChecklistState by remember { mutableStateOf(false) }
    var titleError by remember { mutableStateOf<String?>(null) }
    val requiredTitle = stringResource(Res.string.ui_card_title_cannot_be_empty)
    val targetLaneName = lanes.firstOrNull { it.id == targetLaneId }?.name.orEmpty()
    val buttonContent = if (contrastRatio(Color.White, boardAccent) >= contrastRatio(Color.Black, boardAccent)) Color.White else Color.Black

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        containerColor = c.surface,
        title = {
            Text(
                if (source.card.isTemplate) stringResource(Res.string.card_use_template_title) else stringResource(Res.string.card_duplicate_title),
                color = c.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = Validation.utf8Truncate(it, Validation.MAX_CARD_TITLE_LEN)
                        titleError = null
                    },
                    singleLine = true,
                    enabled = !isSaving,
                    isError = titleError != null,
                    label = { Text(stringResource(Res.string.ui_title)) },
                    shape = RoundedCornerShape(KntRadii.rMd),
                    colors = kntTextFieldColors(boardAccent, isError = titleError != null),
                    modifier = Modifier.fillMaxWidth(),
                )
                titleError?.let { InlineErrorRow(it) }
                if (lanes.isNotEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { laneMenuOpen = true },
                            enabled = !isSaving,
                            border = BorderStroke(1.dp, c.border),
                            shape = RoundedCornerShape(KntRadii.rMd),
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                        ) {
                            Text(
                                "${stringResource(Res.string.card_destination_lane)}: $targetLaneName",
                                color = c.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        DropdownMenu(
                            expanded = laneMenuOpen,
                            onDismissRequest = { laneMenuOpen = false },
                            containerColor = c.surface,
                        ) {
                            ScrollableDropdownContent {
                                lanes.forEach { lane ->
                                    DropdownMenuItem(
                                        text = { Text(lane.name, color = c.textPrimary) },
                                        onClick = {
                                            targetLaneId = lane.id
                                            laneMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                ToggleRow(stringResource(Res.string.card_include_description), includeDescription, boardAccent, enabled = !isSaving) { includeDescription = it }
                ToggleRow(stringResource(Res.string.card_include_labels), includeTags, boardAccent, enabled = !isSaving) { includeTags = it }
                ToggleRow(stringResource(Res.string.card_include_checklists), includeChecklists, boardAccent, enabled = !isSaving) {
                    includeChecklists = it
                    if (!it) keepChecklistState = false
                }
                if (includeChecklists) {
                    ToggleRow(stringResource(Res.string.card_keep_checklist_state), keepChecklistState, boardAccent, enabled = !isSaving) { keepChecklistState = it }
                }
                Text(
                    stringResource(Res.string.card_duplicate_due_note),
                    color = c.textMuted,
                    fontSize = 11.sp,
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !isSaving && !readOnly && targetLaneId.isNotEmpty(),
                onClick = {
                    val clean = title.trim()
                    if (clean.isEmpty()) {
                        titleError = requiredTitle
                        return@Button
                    }
                    onConfirm(
                        DuplicateCardRequest(
                            title = clean,
                            targetLaneId = targetLaneId,
                            includeDescription = includeDescription,
                            includeTags = includeTags,
                            includeChecklists = includeChecklists,
                            keepChecklistState = keepChecklistState,
                        ),
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = boardAccent, contentColor = buttonContent),
                shape = RoundedCornerShape(KntRadii.rMd),
            ) {
                Text(if (source.card.isTemplate) stringResource(Res.string.card_create_from_template) else stringResource(Res.string.card_duplicate_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSaving) {
                Text(stringResource(Res.string.cancel), color = c.textSecondary)
            }
        },
    )
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    accent: Color,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val c = KntTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled) { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = CheckboxDefaults.colors(checkedColor = accent),
        )
        Text(label, color = if (enabled) c.textPrimary else c.textMuted, fontSize = 13.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
fun TemplatesManagerDialog(
    templates: List<CardView>,
    boardAccent: Color,
    readOnly: Boolean,
    onDismiss: () -> Unit,
    onUseTemplate: (CardView) -> Unit,
    onEditTemplate: (CardView) -> Unit,
) {
    val c = KntTheme.colors
    val buttonContent = if (contrastRatio(Color.White, boardAccent) >= contrastRatio(Color.Black, boardAccent)) Color.White else Color.Black
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = { Text(stringResource(Res.string.card_template_badge), color = c.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                templates.forEach { tpl ->
                    Surface(
                        shape = RoundedCornerShape(KntRadii.rMd),
                        color = c.surfaceAlt,
                        border = BorderStroke(1.dp, c.border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                tpl.card.title,
                                color = c.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { onEditTemplate(tpl) }) {
                                Text(stringResource(Res.string.card_edit_action), color = c.textSecondary, fontSize = 12.sp)
                            }
                            Button(
                                enabled = !readOnly,
                                onClick = { onUseTemplate(tpl) },
                                colors = ButtonDefaults.buttonColors(containerColor = boardAccent, contentColor = buttonContent),
                                shape = RoundedCornerShape(KntRadii.rMd),
                            ) {
                                Text(stringResource(Res.string.card_create_from_template), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.ui_close), color = c.textSecondary)
            }
        },
    )
}

@Composable
fun CardTemplateBadge(modifier: Modifier = Modifier) {
    val c = KntTheme.colors
    Surface(
        shape = RoundedCornerShape(KntRadii.rPill),
        color = c.accentSoft,
        border = BorderStroke(1.dp, c.accent.copy(alpha = 0.45f)),
        modifier = modifier,
    ) {
        Text(
            stringResource(Res.string.card_template_badge),
            color = c.accentText,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
