package com.vabotham.shared.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.vabotham.shared.ui.theme.KntIcons
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.vabotham.shared.resources.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import com.vabotham.core.LaneIcons
import com.vabotham.core.Validation
import com.vabotham.shared.ui.theme.KntTheme
import com.vabotham.shared.ui.theme.KntRadii
import com.vabotham.shared.ui.theme.ensureAccentContrast
import com.vabotham.shared.ui.theme.platformEmojiFontFamily

fun builtinLaneIcon(name: String?): DrawableResource = when (name) {
    "inbox" -> KntIcons.Inbox
    "list" -> KntIcons.List
    "rocket" -> KntIcons.RocketLaunch
    "flame" -> KntIcons.LocalFireDepartment
    "clock" -> KntIcons.Schedule
    "target" -> KntIcons.Adjust
    "code" -> KntIcons.Code
    "bug" -> KntIcons.BugReport
    "check-circle" -> KntIcons.CheckCircle
    "star" -> KntIcons.Star
    "flag" -> KntIcons.Flag
    "sparkles" -> KntIcons.AutoAwesome
    "layers" -> KntIcons.Layers
    "book" -> KntIcons.MenuBook
    "lightbulb" -> KntIcons.Lightbulb
    "wrench" -> KntIcons.Build
    "shield" -> KntIcons.Shield
    "heart" -> KntIcons.Favorite
    "play" -> KntIcons.PlayArrow
    "pause" -> KntIcons.Pause
    "ban" -> KntIcons.Block
    "repeat" -> KntIcons.Repeat
    "archive" -> KntIcons.Archive
    "calendar" -> KntIcons.CalendarToday
    else -> KntIcons.Inbox
}

fun lanePrefixVisible(prefixMode: String?): Boolean = prefixMode != "none"

/** Renders the lane header prefix (0 space is reserved by callers when prefixMode == "none"). */
@Composable
fun LanePrefixIcon(
    prefixMode: String?,
    iconKind: String?,
    iconValue: String?,
    accentColor: Color,
    modifier: Modifier = Modifier,
    iconSize: Dp = 16.dp,
) {
    val c = KntTheme.colors
    when (prefixMode) {
        "none" -> Unit
        "icon" -> {
            if (iconKind == "emoji" && !iconValue.isNullOrBlank()) {
                val emojiFontFamily = remember { platformEmojiFontFamily() }
                Text(
                    text = iconValue,
                    fontSize = if (iconSize >= 16.dp) 16.sp else 13.sp,
                    lineHeight = if (iconSize >= 16.dp) 18.sp else 15.sp,
                    fontFamily = emojiFontFamily,
                    modifier = modifier,
                )
            } else {
                Icon(
                    painter = painterResource(builtinLaneIcon(iconValue)),
                    contentDescription = null,
                    tint = if (iconValue == "check-circle") c.success else accentColor,
                    modifier = modifier.size(iconSize),
                )
            }
        }
        else -> Box(
            modifier = modifier
                .size(if (iconSize >= 16.dp) 9.dp else 8.dp)
                .clip(CircleShape)
                .background(accentColor),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LanePrefixSelector(
    mode: String,
    iconKind: String?,
    iconValue: String?,
    accentColor: Color,
    laneName: String,
    onModeChange: (String) -> Unit,
    onIconChange: (kind: String, value: String) -> Unit,
    enabled: Boolean = true,
) {
    PrefixSelector(
        title = stringResource(Res.string.ui_lane_title_prefix),
        previewPlaceholder = stringResource(Res.string.ui_lane_preview),
        mode = mode,
        iconKind = iconKind,
        iconValue = iconValue,
        accentColor = accentColor,
        previewName = laneName,
        onModeChange = onModeChange,
        onIconChange = onIconChange,
        enabled = enabled,
        allowNone = true,
        allowBuiltinLegacy = true,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrefixSelector(
    title: String,
    previewPlaceholder: String,
    mode: String,
    iconKind: String?,
    iconValue: String?,
    accentColor: Color,
    previewName: String,
    onModeChange: (String) -> Unit,
    onIconChange: (kind: String, value: String) -> Unit,
    enabled: Boolean,
    allowNone: Boolean,
    allowBuiltinLegacy: Boolean,
) {
    val c = KntTheme.colors
    var emojiPickerOpen by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = c.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Surface(
            shape = RoundedCornerShape(KntRadii.rLg),
            color = c.surfaceAlt,
            border = BorderStroke(1.dp, c.border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                val emojiPreviewInvalid = mode == "icon" &&
                    (iconKind == "emoji" || !allowBuiltinLegacy) &&
                    !iconValue.isNullOrBlank() &&
                    !EmojiCatalog.isValidEmoji(iconValue)
                val previewMode = if (emojiPreviewInvalid || (!allowBuiltinLegacy && mode == "icon" && iconValue.isNullOrBlank())) "color" else mode
                if (lanePrefixVisible(previewMode)) {
                    LanePrefixIcon(previewMode, iconKind, iconValue, accentColor)
                    Spacer(Modifier.width(1.dp))
                }
                Text(previewName.trim().ifEmpty { previewPlaceholder }, color = c.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val noneOptions = if (allowNone) {
                listOf(Triple("none", stringResource(Res.string.ui_none), KntIcons.Block))
            } else {
                emptyList()
            }
            val options = noneOptions + listOf(
                Triple("color", stringResource(Res.string.ui_color_dot), KntIcons.Adjust),
                Triple("icon", stringResource(Res.string.ui_emoji), KntIcons.AutoAwesome),
            )
            options.forEach { (value, label, icon) ->
                val selected = if (value == "icon") mode == "icon" && iconKind == "emoji" else mode == value
                Surface(
                    shape = RoundedCornerShape(KntRadii.rPill),
                    color = if (selected) c.accentSoft else c.surfaceAlt,
                    border = BorderStroke(1.dp, if (selected) accentColor else c.border),
                    modifier = Modifier.clickable(enabled = enabled) {
                        if (value == "icon") {
                            onModeChange("icon")
                            if (iconKind != "emoji") onIconChange("emoji", "")
                        } else {
                            onModeChange(value)
                        }
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(painterResource(icon), contentDescription = null, tint = if (selected) accentColor else c.textMuted, modifier = Modifier.size(14.dp))
                        Text(label, color = if (selected) c.textPrimary else c.textSecondary, fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
        if (mode == "none" && allowNone) {
            Text(stringResource(Res.string.lane_prefix_none_hint), color = c.textMuted, fontSize = 11.sp)
        }
        if (mode == "icon") {
            val emojiMode = iconKind == "emoji" || !allowBuiltinLegacy
            if (!emojiMode) {
                Surface(
                    shape = RoundedCornerShape(KntRadii.rMd),
                    color = c.surfaceAlt,
                    border = BorderStroke(1.dp, c.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LanePrefixIcon("icon", iconKind, iconValue, accentColor, iconSize = 18.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(Res.string.ui_legacy_built_in_icon), color = c.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                stringResource(Res.string.lane_legacy_replace_hint),
                                color = c.textMuted,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
            }
            if (emojiMode) {
                val emojiText = iconValue.orEmpty()
                val emojiInvalid = emojiText.isNotBlank() && !EmojiCatalog.isValidEmoji(emojiText)
                val emojiFontFamily = remember { platformEmojiFontFamily() }
                val baseTextStyle = LocalTextStyle.current
                OutlinedTextField(
                    value = emojiText,
                    enabled = enabled,
                    onValueChange = { raw ->
                        if (Validation.utf8ByteLength(raw) <= LaneIcons.MAX_EMOJI_BYTES) {
                            onIconChange("emoji", raw)
                        }
                    },
                    textStyle = if (emojiText.isNotBlank() && !emojiInvalid && emojiFontFamily != null) {
                        baseTextStyle.copy(fontFamily = emojiFontFamily)
                    } else {
                        baseTextStyle
                    },
                    label = { Text(stringResource(Res.string.ui_emoji)) },
                    placeholder = { Text(stringResource(Res.string.ui_pick_or_paste_one_emoji)) },
                    singleLine = true,
                    isError = emojiInvalid,
                    trailingIcon = {
                        TextButton(
                            enabled = enabled,
                            onClick = { emojiPickerOpen = !emojiPickerOpen },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(
                                if (emojiPickerOpen) stringResource(Res.string.ui_hide_emoji_picker) else stringResource(Res.string.ui_browse_emojis),
                                color = accentColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(KntRadii.rMd),
                    colors = kntTextFieldColors(accentColor, isError = emojiInvalid),
                )
                if (emojiText.isBlank()) {
                    Text(stringResource(Res.string.lane_emoji_empty_hint), color = c.textMuted, fontSize = 11.sp)
                } else if (emojiInvalid) {
                    Text(stringResource(Res.string.ui_enter_one_valid_emoji), color = c.dangerText, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            if (emojiPickerOpen) {
                Surface(
                    shape = RoundedCornerShape(KntRadii.rLg),
                    color = c.surface,
                    border = BorderStroke(1.dp, c.border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    EmojiGridPicker(
                        selectedEmoji = if (iconKind == "emoji") iconValue else null,
                        accentColor = accentColor,
                        enabled = enabled,
                        onSelect = { emoji ->
                            onIconChange("emoji", emoji)
                            emojiPickerOpen = false
                        },
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
            }
        }
    }
}

/** Searchable categorized emoji selector shared by board modal popup and lane prefix picker. */
@Composable
internal fun EmojiGridPicker(
    selectedEmoji: String?,
    accentColor: Color,
    enabled: Boolean = true,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = KntTheme.colors
    val emojiFontFamily = remember { platformEmojiFontFamily() }
    var selectedEmojiCategory by remember { mutableIntStateOf(0) }
    var emojiSearch by remember { mutableStateOf("") }
    val emojiGridState = rememberLazyGridState()
    val safeIndex = selectedEmojiCategory.coerceIn(0, EmojiCatalog.categories.lastIndex)
    val category = EmojiCatalog.categories[safeIndex]
    val searchQuery = emojiSearch.trim()
    val shownEmojis = if (searchQuery.isNotEmpty()) EmojiCatalog.search(searchQuery) else category.emojis
    LaunchedEffect(safeIndex, searchQuery) {
        emojiGridState.scrollToItem(0)
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = emojiSearch,
            enabled = enabled,
            onValueChange = { emojiSearch = it },
            placeholder = { Text(stringResource(Res.string.ui_search_emojis_e_g_happy_heart_flag)) },
            leadingIcon = {
                Icon(painterResource(KntIcons.Search), contentDescription = null, modifier = Modifier.size(18.dp))
            },
            trailingIcon = {
                if (emojiSearch.isNotEmpty()) {
                    IconButton(
                        enabled = enabled,
                        onClick = { emojiSearch = "" },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(painterResource(KntIcons.Close), contentDescription = stringResource(Res.string.ui_clear_emoji_search), modifier = Modifier.size(16.dp))
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(KntRadii.rMd),
            colors = kntTextFieldColors(accentColor),
        )
        val catScrollState = rememberScrollState()
        val wheelStepPx = with(LocalDensity.current) { 56.dp.toPx() }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(catScrollState, wheelStepPx) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.type != PointerEventType.Scroll) continue
                            if (catScrollState.maxValue <= 0 || catScrollState.maxValue == Int.MAX_VALUE) continue
                            val change = event.changes.firstOrNull() ?: continue
                            val dy = change.scrollDelta.y
                            if (change.scrollDelta.x != 0f || dy == 0f) continue
                            val deltaPx = dy * wheelStepPx
                            val canScroll = (deltaPx > 0f && catScrollState.canScrollForward) ||
                                (deltaPx < 0f && catScrollState.canScrollBackward)
                            if (canScroll) {
                                catScrollState.dispatchRawDelta(deltaPx)
                                change.consume()
                            }
                        }
                    }
                }
                .kntHorizontalScrollbar(catScrollState)
                .horizontalScroll(catScrollState)
                .padding(bottom = if (catScrollState.maxValue in 1 until Int.MAX_VALUE) 12.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            EmojiCatalog.categories.forEachIndexed { index, cat ->
                val selected = searchQuery.isEmpty() && index == safeIndex
                Surface(
                    shape = RoundedCornerShape(KntRadii.rPill),
                    color = if (selected) c.accentSoft else c.surfaceAlt,
                    border = BorderStroke(1.dp, if (selected) accentColor else c.border),
                    modifier = Modifier.clickable(enabled = enabled) {
                        selectedEmojiCategory = index
                        emojiSearch = ""
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(cat.icon, fontSize = 14.sp, fontFamily = emojiFontFamily)
                        Text(
                            emojiCategoryLabel(cat.id),
                            color = if (selected) c.textPrimary else c.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (searchQuery.isNotEmpty()) {
                    pluralStringResource(Res.plurals.emoji_search_results, shownEmojis.size, shownEmojis.size, searchQuery.take(24))
                } else {
                    stringResource(Res.string.emoji_category_count, emojiCategoryLabel(category.id), category.emojis.size)
                },
                color = c.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(stringResource(Res.string.ui_tap_to_select), color = c.textMuted, fontSize = 10.sp)
        }
        Box(modifier = Modifier.fillMaxWidth().height(248.dp)) {
            if (shownEmojis.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(Res.string.ui_no_emojis_found_try_another_search),
                        color = c.textSecondary,
                        fontSize = 12.sp,
                    )
                }
            } else {
                LazyVerticalGrid(
                    state = emojiGridState,
                    columns = GridCells.Adaptive(minSize = 40.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .kntVerticalScrollbar(emojiGridState)
                        .padding(end = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(shownEmojis, key = { it }) { emoji ->
                        val selected = selectedEmoji == emoji
                        Surface(
                            shape = RoundedCornerShape(KntRadii.rMd),
                            color = if (selected) c.accentSoft else Color.Transparent,
                            border = if (selected) BorderStroke(1.dp, accentColor) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .clickable(enabled = enabled) {
                                    onSelect(emoji)
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(emoji, fontSize = 21.sp, lineHeight = 24.sp, fontFamily = emojiFontFamily)
                            }
                        }
                    }
                }
            }
        }
        Text(
            stringResource(Res.string.emoji_picker_hint),
            color = c.textMuted,
            fontSize = 10.sp,
        )
    }
}

/** Direct emoji picker dialog that auto-applies selection and allows clearing back to accent dot. */
@Composable
fun EmojiPickerDialog(
    selectedEmoji: String?,
    accentColor: Color,
    onSelect: (String) -> Unit,
    onUseColorDot: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = KntTheme.colors
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(KntRadii.rXl),
            color = c.surface,
            border = BorderStroke(1.dp, c.border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(Res.string.ui_choose_emoji),
                        color = c.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            onUseColorDot()
                            onDismiss()
                        },
                    ) {
                        Text(
                            text = stringResource(Res.string.ui_use_color_dot),
                            color = ensureAccentContrast(accentColor, c.surface, 4.5f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                EmojiGridPicker(
                    selectedEmoji = selectedEmoji,
                    accentColor = accentColor,
                    onSelect = { emoji ->
                        onSelect(emoji)
                        onDismiss()
                    },
                )
            }
        }
    }
}
